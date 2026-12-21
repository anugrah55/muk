package io.github.anugrah55.muk

import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.WindowManager.LayoutParams
import android.widget.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

fun android.content.Context.dp(value: Int): Int = (resources.displayMetrics.density * value).roundToInt()
fun android.content.Context.rounded(fill: Int, radius: Int, line: Int? = null) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    if (line != null) setStroke(dp(1), line)
}

class Consent(private val service: MukService) {
    private var decision: CompletableDeferred<Boolean>? = null
    private var unlockAt = Long.MAX_VALUE
    val waiting get() = decision != null
    var voice: (() -> Unit)? = null

    fun answer(yes: Boolean) {
        if (!yes || now() >= unlockAt) decision?.complete(yes)
    }

    suspend fun request(description: String, sensitive: Boolean = true): Boolean = withContext(Dispatchers.Main.immediate) {
        check(!waiting)
        val pending = CompletableDeferred<Boolean>()
        val wm = service.getSystemService(WindowManager::class.java)
        val spacing = service.dp(18)
        val panel = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(spacing, spacing, spacing, spacing)
            background = service.rounded(Color.BLACK, 22, Color.WHITE)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        fun label(text: String, size: Float, bold: Boolean = false) = TextView(service).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, 0, 0, service.dp(12))
        }
        panel.addView(label(if (sensitive) "Confirm this action" else "Next step", 20f, true))
        val maxHeight = wm.currentWindowMetrics.bounds.height() / 3
        val detail = label(description, 16f)
        val scroll = ScrollView(service).apply { addView(detail) }
        panel.addView(scroll)
        val buttons = LinearLayout(service)
        fun button(title: String, yes: Boolean) = Button(service).apply {
            text = title
            isAllCaps = false
            textSize = 16f
            setTextColor(if (yes) Color.BLACK else Color.WHITE)
            background = service.rounded(if (yes) Color.WHITE else Color.DKGRAY, 14)
            filterTouchesWhenObscured = true
            setOnTouchListener { _, event ->
                val mask = MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED
                yes && (event.flags and mask != 0 || event.pointerCount != 1)
            }
            setOnClickListener { answer(yes) }
            buttons.addView(this, LinearLayout.LayoutParams(0, service.dp(54), 1f))
        }
        button("Cancel", false)
        buttons.addView(Space(service), service.dp(10), 1)
        val accept = button(if (sensitive) "Confirm" else "Continue", true).apply {
            isEnabled = false
            alpha = .4f
        }
        panel.addView(buttons)
        voice?.let { listen ->
            panel.addView(label("Tap to say yes or no", 15f).apply {
                gravity = Gravity.CENTER
                setPadding(0, service.dp(16), 0, 0)
                setOnClickListener { listen() }
            })
        }
        val params = LayoutParams(
            minOf(wm.currentWindowMetrics.bounds.width() - 2 * spacing, service.dp(440)),
            LayoutParams.WRAP_CONTENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        service.pill.keepStopVisible()
        decision = pending
        unlockAt = Long.MAX_VALUE
        try {
            wm.addView(panel, params)
            scroll.post {
                if (scroll.height > maxHeight) {
                    scroll.layoutParams = scroll.layoutParams.apply { height = maxHeight }
                }
            }
            val guard = if (sensitive) 950L else 360L
            unlockAt = now() + guard
            val job = launch {
                delay(guard)
                accept.isEnabled = true
                accept.alpha = 1f
            }
            try { pending.await() } finally { job.cancel() }
        } finally {
            decision = null
            unlockAt = Long.MAX_VALUE
            pending.cancel()
            runCatching { wm.removeViewImmediate(panel) }
        }
    }
}
