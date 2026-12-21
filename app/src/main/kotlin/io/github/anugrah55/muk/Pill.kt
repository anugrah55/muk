package io.github.anugrah55.muk

import android.annotation.SuppressLint
import android.graphics.*
import android.text.TextUtils
import android.view.*
import android.view.WindowManager.LayoutParams
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlinx.coroutines.*
import kotlin.math.abs

class Pill(private val service: MukService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val prefs = service.muk.prefs
    private val d = service::dp
    private val defaultFlags = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL
    private val params = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
        LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, defaultFlags, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
        x = prefs.getInt("pillX", d(16))
        y = prefs.getInt("pillY", d(65))
        softInputMode = LayoutParams.SOFT_INPUT_ADJUST_PAN
        title = ".muk"
        windowAnimations = 0
    }
    private val row = LinearLayout(service).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(d(6), d(6), d(6), d(6))
        background = service.rounded(Color.BLACK, 30, Color.rgb(92,92,92))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        elevation = d(5).toFloat()
    }
    private var attached = false
    private var editing = false
    val editingTask get() = attached && (editing || shown == "reading")
    private var positionSaved = false
    private var idleTimer: Job? = null
    private var title: TextView? = null
    private var detail: TextView? = null
    private var shown = ""
    private val area get() = wm.currentWindowMetrics.bounds
    private fun txt(value: String, bold: Boolean = false) = TextView(service).apply {
        text = value
        textSize = if (bold) 14f else 12f
        setTextColor(if (bold) Color.WHITE else Color.LTGRAY)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        ellipsize = TextUtils.TruncateAt.END
        isSingleLine = true
    }

    private fun icon(resource: Int, label: String, white: Boolean = false, click: () -> Unit) {
        row.addView(ImageButton(service).apply {
            setImageResource(resource)
            setColorFilter(if (white) Color.BLACK else Color.WHITE)
            contentDescription = label
            background = service.rounded(if (white) Color.WHITE else Color.TRANSPARENT, 24)
            setOnClickListener { click() }
        }, d(44), d(44))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun drag(view: View, click: () -> Unit) {
        var startX = 0f
        var startY = 0f
        var x = 0
        var y = 0
        var moving = false
        view.setOnClickListener { click() }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX
                    startY = e.rawY
                    x = params.x
                    y = params.y
                    moving = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - startX
                    val dy = e.rawY - startY
                    if (abs(dx) + abs(dy) > d(7)) moving = true
                    if (moving) move(x + dx.toInt(), y + dy.toInt())
                }
                MotionEvent.ACTION_UP -> if (!moving) v.performClick() else {
                    positionSaved = true
                    prefs.edit().putInt("pillX", params.x).putInt("pillY", params.y).apply()
                }
            }
            true
        }
    }

    private fun move(x: Int, y: Int) {
        params.x = x.coerceIn(0, (area.width() - row.width).coerceAtLeast(0))
        params.y = y.coerceIn(0, (area.height() - row.height - d(60)).coerceAtLeast(0))
        if (attached) wm.updateViewLayout(row, params)
    }

    private fun reset(kind: String, focus: Boolean = false) {
        idleTimer?.cancel()
        shown = kind
        editing = focus
        row.removeAllViews()
        row.visibility = View.VISIBLE
        params.flags = if (focus) LayoutParams.FLAG_NOT_TOUCH_MODAL else defaultFlags
        params.width = if (kind == "idle") LayoutParams.WRAP_CONTENT else minOf(d(355), area.width() - d(24))
    }

    private fun show() {
        if (service.locked) return
        if (!attached) { wm.addView(row, params); attached = true }
        else wm.updateViewLayout(row, params)
        row.post { if (attached) move(params.x, params.y) }
    }

    fun restoreAfterUnlock() {
        if (!attached && !service.running && !service.consent.waiting) idle()
    }

    fun keepGuideClear(bounds: Box) {
        if (!attached) return
        row.post {
            if (attached && shown in setOf("idle", "result", "active")) {
                positionSaved = false
                move(params.x, if (bounds.y < area.height()/2) area.height()-d(178) else d(18))
            }
        }
    }

    fun idle() {
        if (!prefs.getBoolean("ready", false) || !prefs.getBoolean("pill", true) ||
            service.locked || service.muk.foreground || service.muk.providers.active().isEmpty()) {
            remove()
            return
        }
        if (shown == "idle" && attached) return
        reset("idle")
        if (!positionSaved) {
            params.x = prefs.getInt("pillX", d(16))
            params.y = prefs.getInt("pillY", d(65))
        }
        val logo = ImageView(service).apply {
            setImageResource(R.drawable.muk_mark)
            contentDescription = "Start .muk"
        }
        row.addView(logo, d(32), d(32))
        (logo.layoutParams as LinearLayout.LayoutParams).apply { leftMargin = d(8); rightMargin = d(3) }
        drag(logo) { service.startPreferred() }
        icon(R.drawable.ic_voice, "Speak") { service.listen() }
        icon(R.drawable.ic_type, "Type") { input() }
        drag(row) { service.startPreferred() }
        show()
    }

    fun input(initial: String = "", fromSpeech: Boolean = false) {
        if (service.running || service.locked) return
        if (!fromSpeech) prefs.edit().putBoolean("preferVoice", false).apply()
        reset("input", true)
        val field = EditText(service).apply {
            hint = "What should I do?"
            setHintTextColor(Color.LTGRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            isSingleLine = true
            background = null
            highlightColor = Color.argb(90,255,255,255)
            textCursorDrawable = service.rounded(Color.WHITE,1).apply { setSize(d(2),d(18)) }
            setText(initial)
            setSelection(length())
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        fun close() {
            service.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
            remove()
        }
        fun send() {
            val task = field.text.toString().trim()
            if (task.isBlank()) return
            close()
            service.begin(RunOptions(task), fromInput = true)
        }
        icon(R.drawable.ic_voice, "Speak") { close(); service.listen() }
        row.addView(field, LinearLayout.LayoutParams(0,d(47),1f))
        field.setOnEditorActionListener { _, id, event ->
            if (id == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
                send()
                true
            } else false
        }
        icon(R.drawable.ic_arrow, "Run", true) { send() }
        icon(R.drawable.ic_stop, "Close") { close(); idle() }
        show()
        field.requestFocus()
        field.viewTreeObserver.addOnWindowFocusChangeListener { focused ->
            if (focused && attached && editing) {
                field.requestFocus()
                field.post { service.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }
            }
        }
    }

    private fun dismiss() {
        service.voice.silence()
        idle()
    }

    /** Keep the full response available until dismissed. Only the compact preview times out. */
    private fun expand(state: String, caption: String) {
        if (service.running || service.locked) return
        reset("reading")
        val heading = txt(state, true).apply {
            textSize = 16f
            setPadding(0, 0, 0, d(10))
        }
        drag(heading) { dismiss() }
        val scroll = object : ScrollView(service) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val limit = minOf(area.height() / 2, View.MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(TextView(service).apply {
            text = caption
            setTextColor(Color.WHITE)
            textSize = 16f
            setLineSpacing(d(3).toFloat(), 1f)
        })
        row.addView(LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(15), d(13), d(10), d(15))
            addView(heading)
            addView(scroll)
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        icon(R.drawable.ic_stop, "Dismiss", true) { dismiss() }
        show()
    }

    fun readAnswer(caption: String) = expand("Last result",caption)

    fun status(state: String, caption: String, finished: Boolean = false) {
        val longAnswer = finished && (caption.length > 100 || caption.count { it == '\n' } >= 3)
        if (shown != "active" || finished) {
            reset(if (finished) "result" else "active")
            val group = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d(14), d(5), d(6), d(5))
                title = txt(state, true).also { addView(it) }
                detail = txt(caption).also {
                    if (finished) { it.isSingleLine = false; it.maxLines = 6 }
                    addView(it)
                }
            }
            row.addView(group, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            drag(group) {
                if (longAnswer) expand(state, caption)
                else if (finished) dismiss()
                else service.editSpeech()
            }
            if (finished) {
                icon(R.drawable.ic_type, "New task") { input() }
                icon(R.drawable.ic_stop, "Dismiss", true) { dismiss() }
            } else icon(R.drawable.ic_stop, "Stop", true) { service.stop("pill") }
            show()
        }
        title?.text = if (longAnswer) "$state · Tap to read" else state
        if (!finished) {
            val choices = caption.startsWith("Which dish at ") && caption.contains('\n')
            detail?.isSingleLine = !choices
            detail?.maxLines = if (choices) 8 else 1
        }
        detail?.text = caption
        detail?.visibility = if (caption.isBlank()) View.GONE else View.VISIBLE
        if (finished) idleTimer = service.scope.launch {
            delay(if (caption.length > 80) 15000 else 5500)
            idle()
        }
    }

    /** Keep Stop clear of contact selection and confirmation windows. Restore the
     * user's saved position when this run returns to idle. */
    fun keepStopVisible() {
        if (!attached || shown != "active") return
        positionSaved = false
        move(params.x, 0)
    }

    fun avoid(x: Int, y: Int) {
        if (!attached) return
        val location = IntArray(2)
        row.getLocationOnScreen(location)
        if (x in location[0]-d(6)..location[0]+row.width+d(6) &&
            y in location[1]-d(6)..location[1]+row.height+d(6)) {
            positionSaved = false
            move(params.x, if (y < area.height()/2) area.height()-d(178) else d(18))
        }
    }

    // On One UI changing View.visibility can leave the previous surface in the captured frame.
    // Detach it and restore only the same presentation. Stop or a lock can supersede it.
    fun detachForFrame(): () -> Unit {
        if (!attached) return {}
        val presentation = shown
        wm.removeViewImmediate(row)
        attached = false
        return {
            if (!attached && presentation == shown && !service.locked && service.scope.isActive) show()
        }
    }
    fun remove() {
        idleTimer?.cancel()
        if (attached) runCatching { wm.removeViewImmediate(row) }
        attached = false
        editing = false
        shown = ""
    }
}
