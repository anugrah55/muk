package io.github.anugrah55.muk

import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.coroutines.coroutineContext

class Shortcuts(private val service: MukService) {
    private val apps get() = service.hands.apps
    val contacts = Contacts(service)
    private val clock = PhoneClock(service)
    private val settings = mapOf(
        "main" to Settings.ACTION_SETTINGS,
        "display" to Settings.ACTION_DISPLAY_SETTINGS,
        "wifi" to Settings.ACTION_WIFI_SETTINGS,
        "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
        "sound" to Settings.ACTION_SOUND_SETTINGS,
        "network" to Settings.ACTION_WIRELESS_SETTINGS,
        "battery" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
        "apps" to Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS,
        "app_info" to Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        "app_notifications" to Settings.ACTION_APP_NOTIFICATION_SETTINGS,
        "notifications" to if (android.os.Build.VERSION.SDK_INT >= 33) Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS
            else Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS,
        "accessibility" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
        "location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
        "date" to Settings.ACTION_DATE_SETTINGS,
        "storage" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS
    )

    private fun expected(a: Act, target: String?): String? = when (a.tool) {
        "settings" -> "com.android.settings"
        "open_app" -> target
        "youtube" -> "com.google.android.youtube"
        "play_store" -> "com.android.vending"
        "maps" -> "com.google.android.apps.maps"
        "whatsapp" -> "com.whatsapp"
        else -> null
    }

    /** Only count an external launch as successful once its application is foreground. */
    suspend fun reached(a: Act, target: String?): Boolean {
        val pkg = expected(a, target) ?: return a.tool != "open_app"
        val component = if (a.tool == "settings") {
            settings[a["page"]]?.let { Intent(it).resolveActivity(service.packageManager)?.className }
        } else null
        return withTimeoutOrNull(2600) {
            var valid = false
            while (!valid) {
                ensureActive()
                if (service.locked) return@withTimeoutOrNull false
                val stamp = service.changes.value
                val foreground = service.rootInActiveWindow?.packageName?.toString()
                // Samsung Settings forwards this intent to Device Care after resolution.
                if (a.tool == "settings" && a["page"] == "battery" && foreground == DEVICE_CARE) {
                    valid = samsungBattery(service.observer.read().screen)
                } else if (foreground == pkg) {
                    valid = when (a.tool) {
                        "settings" -> pageMatches(service.observer.read().screen, a, component)
                        "youtube", "play_store" -> service.observer.read().screen.elements.any {
                            it.owner == pkg && it.label.contains(a["query"], ignoreCase = true)
                        }
                        else -> true
                    }
                }
                if (!valid) withTimeoutOrNull(240) { service.changes.first { it != stamp } }
            }
            true
        } ?: false
    }

    companion object {
        private const val DEVICE_CARE = "com.samsung.android.lool"
        internal fun samsungBattery(screen: Screen) = screen.app == DEVICE_CARE &&
            screen.elements.take(7).any { it.owner == DEVICE_CARE && it.label.equals("Power saving",true) } &&
            screen.elements.any { it.owner == DEVICE_CARE && it.viewId.endsWith("/power_saving_mode_description") }
    }

    private fun pageMatches(s: Screen, a: Act, component: String?): Boolean {
        if (s.app != "com.android.settings") return false
        val page = a["page"]
        if (page in listOf("app_info", "app_notifications")) {
            return s.elements.any { it.label.contains(a["app"], true) } && (page == "app_info" ||
                s.activity.contains("Notification", true) || s.elements.any { it.label.contains("notifications", true) })
        }
        if (component == s.activity && !s.activity.endsWith("SubSettings")) return true
        val headings = s.elements.take(7).map { Apps.normalize(it.label) }
        if (page == "main") return "settings" in headings
        return headings.any { it.startsWith(page) } || when (page) {
            "display" -> s.elements.any { it.viewId.endsWith("/brightness_seekbar") }
            "network" -> headings.any { it.startsWith("connections") }
            "battery" -> headings.any { it.startsWith("powersaving") }
            "apps" -> headings.any { it.startsWith("manageapps") }
            "notifications" -> headings.any { it.endsWith("notifications") }
            else -> false
        }
    }

    private suspend fun page(a: Act): Boolean {
        val intent = Intent(settings[a["page"]] ?: return false).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        when (a["page"]) {
            "app_info", "app_notifications" -> {
                val pkg = apps.find(a["app"]) ?: return false
                if (a["page"] == "app_info") intent.data = Uri.fromParts("package", pkg, null)
                else intent.putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            }
        }
        return apps.launch(intent)
    }

    private fun view(pkg: String, url: String) = apps.launch(
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg).apply {
            // Some app tasks otherwise resume an old tab while silently dropping the new query.
            if (pkg == "com.google.android.youtube" || pkg == "com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    )

    suspend fun execute(a: Act, recipient: Recipient?, previewAlarm: Boolean = false): Boolean {
        coroutineContext.ensureActive()
        val query = Uri.encode(a["query"])
        return when (a.tool) {
            "settings" -> page(a)
            "alarm" -> clock.alarm(a, previewAlarm)
            "timer" -> apps.launch(Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, a.num("seconds"))
                .putExtra(AlarmClock.EXTRA_MESSAGE, a["label"].ifBlank { ".muk" })
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
            "youtube" -> view("com.google.android.youtube", "https://www.youtube.com/results?search_query=$query")
            "play_store" -> view("com.android.vending", "market://search?q=$query&c=apps")
            "maps" -> view("com.google.android.apps.maps", "geo:0,0?q=$query")
            "dial" -> apps.launch(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", a["number"], null)))
            "whatsapp" -> recipient != null && sendApproved(recipient, a["message"])
            else -> false
        }
    }

    /** One explicit confirmation covers one exact recipient, draft and send. No coordinate or retry path. */
    private suspend fun sendApproved(to: Recipient, message: String): Boolean {
        val pkg = "com.whatsapp"
        if (!view(pkg, "https://wa.me/" + to.number.drop(1) + "?text=" + Uri.encode(message))) return false
        return withTimeoutOrNull(5500) {
            var fired = false
            while (!fired) {
                ensureActive()
                if (service.locked) return@withTimeoutOrNull false
                val stamp = service.changes.value
                val state = service.observer.read()
                val s = state.screen
                if (s.app == pkg && !s.hasSecret) {
                    val title = s.elements.singleOrNull {
                        it.viewId == "$pkg:id/conversation_contact_name" && it.label.equals(to.name, true)
                    }
                    val field = s.elements.singleOrNull { it.viewId == "$pkg:id/entry" && it.editable }
                    val send = s.elements.singleOrNull {
                        it.viewId == "$pkg:id/send" && it.enabled && it.clickable &&
                            it.label.equals("Send", true)
                    }
                    if (title != null && field != null && send != null &&
                        title.window == field.window && field.window == send.window) {
                        val draft = state.node(field.id) ?: return@withTimeoutOrNull false
                        val button = state.node(send.id) ?: return@withTimeoutOrNull false
                        val header = state.node(title.id) ?: return@withTimeoutOrNull false
                        if (!draft.refresh() || draft.text?.toString() != message ||
                            !header.refresh() || !header.text?.toString().equals(to.name, true) ||
                            !button.refresh() || !button.isEnabled || !button.isClickable) return@withTimeoutOrNull false
                        ensureActive()
                        if (service.locked || service.rootInActiveWindow?.packageName?.toString() != pkg)
                            return@withTimeoutOrNull false
                        // Never retry this action. Delivery cannot be inferred from a click result.
                        fired = button.performAction(AccessibilityAction.ACTION_CLICK.id)
                        if (!fired) return@withTimeoutOrNull false
                        service.visuals.mark(send.bounds.x, send.bounds.y)
                    }
                }
                if (!fired) withTimeoutOrNull(350) { service.changes.first { it != stamp } }
            }
            true
        } ?: false
    }
}
