package io.github.anugrah55.muk

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

class Snapshot(val screen: Screen, val nodes: Map<Int, AccessibilityNodeInfo>) {
    fun node(id: Int?) = nodes[id]
}

class Observer(private val service: AccessibilityService) {
    @Volatile private var lastWindow = "" to ""
    private val mutex = Mutex()

    fun windowChanged(pkg: String, name: String) {
        if (pkg != service.packageName && name.contains('.') && !name.startsWith("android.widget.")) {
            lastWindow = pkg to name
        }
    }

    // Binder traversal never blocks volume-down or the overlay on the main thread.
    suspend fun read(): Snapshot = withContext(Dispatchers.IO) {
        mutex.withLock { inspect() }
    }

    private fun password(input: Int): Boolean {
        val variation = input and InputType.TYPE_MASK_VARIATION
        return when (input and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            else -> false
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun inspect(): Snapshot {
        val bounds = service.getSystemService(android.view.WindowManager::class.java)
            .currentWindowMetrics.bounds
        if (service.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
            return Snapshot(Screen("", "", emptyList(), bounds.width(), bounds.height(), true), emptyMap())
        }
        val out = mutableListOf<Element>()
        val refs = mutableMapOf<Int, AccessibilityNodeInfo>()
        val foreground = service.rootInActiveWindow
        val blocked = foreground?.packageName?.toString() == service.packageName
        val surfaces = service.windows.filter {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION ||
                it.type == AccessibilityWindowInfo.TYPE_SYSTEM && (it.isActive || it.isFocused)
        }.sortedByDescending { it.isActive }
        val roots = if (blocked) emptyList() else
            (listOfNotNull(foreground) + surfaces.mapNotNull { it.root }).distinctBy { it.windowId }
                .filter { it.packageName != null && it.packageName.toString() != service.packageName }
        val app = roots.firstOrNull()?.packageName?.toString().orEmpty()
        val activity = lastWindow.takeIf { it.first == app }?.second
            ?: surfaces.firstOrNull { it.isActive }?.title?.toString()?.let { "window " + Redact.safe(it).take(100) }.orEmpty()
        var visited = 0
        var privateWindow = blocked
        var complete = true

        suspend fun walk(n: AccessibilityNodeInfo, depth: Int, parent: String) {
            coroutineContext.ensureActive()
            if (depth > 55 || visited++ > 1500 || out.size >= 300) { complete = false; return }
            if (n.packageName?.toString() == service.packageName) return
            val area = Rect().also(n::getBoundsInScreen)
            val visible = n.isVisibleToUser && area.intersect(bounds) && !area.isEmpty
            val viewId = n.viewIdResourceName.orEmpty()
            val masked = n.isPassword || password(n.inputType)
            val title = if (masked) "" else listOf(n.text, n.contentDescription, n.hintText, n.stateDescription)
                .mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }.distinct().joinToString(" · ")
            val secret = masked || Redact.privateText(title) ||
                n.isEditable && Guard.secretField(viewId + " " + title + " " + parent)
            val label = if (secret) "[private]" else Redact.safe(title).take(260)
            val range = n.rangeInfo?.let { Range(it.min, it.max, it.current) }
            val interactive = n.isClickable || n.isLongClickable || n.isEditable ||
                n.isScrollable || n.isCheckable || range != null
            if (visible && secret) privateWindow = true
            if (visible && title.length > 260 || n.childCount > 250) complete = false
            val start = out.size
            if (visible && (interactive || label.isNotBlank())) {
                val id = start + 1
                refs[id] = n
                out += Element(
                    id, n.className?.toString()?.substringAfterLast('.') ?: "View", label, viewId,
                    Box(area.left, area.top, area.right, area.bottom), n.isClickable || n.isLongClickable,
                    n.isEditable, n.isScrollable, if (n.isCheckable) n.isChecked else null,
                    n.isFocused, range, n.isEnabled, secret, parent.take(200), n.packageName?.toString() ?: app,
                    n.windowId
                )
            }
            val childContext = if (interactive) "$label $viewId".trim() else parent
            val firstChild = out.size
            for (i in 0 until n.childCount.coerceAtMost(250)) {
                if (visited > 1500 || out.size >= 300) { complete = false; break }
                n.getChild(i)?.let { walk(it, depth + 1, childContext) }
            }
            // A tappable row often owns a separate TextView carrying the actual verb.
            if (firstChild > start && interactive && firstChild < out.size && !n.isScrollable) {
                val children = out.subList(firstChild, out.size).take(12)
                val details = children.map { it.label + " " + it.viewId }.joinToString(" ").take(500)
                val rowLabel = children.map { it.label }.filter { it.isNotBlank() }.distinct().joinToString(" ").take(160)
                out[start] = out[start].copy(
                    label = label.ifBlank { rowLabel }, context = "$parent $details".trim()
                )
                for (i in firstChild until out.size) {
                    out[i] = out[i].copy(context = (out[i].context + " " + details).take(600))
                }
            }
        }

        for (root in roots) walk(root, 0, "")
        if (app == "com.android.settings") {
            val personal = Regex("(?i)(samsung|google|mi|oneplus) account")
            out.replaceAll { e ->
                if (personal.containsMatchIn(e.context + " " + e.label))
                    e.copy(label = "Account", context = "Account")
                else e
            }
        }
        return Snapshot(Screen(app, activity, out, bounds.width(), bounds.height(), privateWindow, complete), refs)
    }
}
