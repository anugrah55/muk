package io.github.anugrah55.muk

import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlinx.coroutines.*

/** The search field filters a transient local directory. Neither Enter nor a voice
 * answer can choose a contact. Selection still goes to the ordinary send gate. */
class RecipientPicker(private val service: MukService) {
    suspend fun choose(index: RecipientIndex, heard: String, alternatives: List<String>): Recipient? =
        withContext(Dispatchers.Main.immediate) {
            val pending = CompletableDeferred<Recipient?>()
            val wm = service.getSystemService(WindowManager::class.java)
            val gap = service.dp(16)
            val width = wm.currentWindowMetrics.bounds.width()
            val panel = LinearLayout(service).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(gap,gap,gap,gap)
                background = service.rounded(Color.BLACK,22,Color.WHITE)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            fun text(value: String, size: Float = 14f) = TextView(service).apply {
                text = value
                textSize = size
                setTextColor(Color.WHITE)
                setPadding(0,0,0,service.dp(6))
            }
            panel.addView(text("Who did you mean?",20f).apply { setTypeface(Typeface.DEFAULT,Typeface.BOLD) })
            panel.addView(text("Choose a contact or correct the name. You’ll review the message before sending."))
            val field = EditText(service).apply {
                setText(heard)
                setTextColor(Color.BLACK)
                setHintTextColor(Color.DKGRAY)
                setSingleLine()
                textSize = 16f
                hint = "Search contacts on this phone"
                setPadding(gap,0,gap,0)
                background = service.rounded(Color.WHITE,14)
                setSelectAllOnFocus(true)
                imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            }
            panel.addView(field, LayoutParams.MATCH_PARENT, service.dp(48))
            val matches = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL }
            val list = object : ScrollView(service) {
                override fun onMeasure(w: Int, h: Int) {
                    val limit = minOf(wm.currentWindowMetrics.bounds.height()/3,View.MeasureSpec.getSize(h))
                    super.onMeasure(w,View.MeasureSpec.makeMeasureSpec(limit,View.MeasureSpec.AT_MOST))
                }
            }
            list.addView(matches)
            panel.addView(list)
            var search: Job? = null
            var version = 0
            fun filter(query: String) {
                val requested = ++version
                search?.cancel()
                matches.removeAllViews()
                search = launch {
                    val choices = withContext(Dispatchers.Default) {
                        index.suggestions(query,if (query == heard) alternatives else emptyList())
                    }
                    if (requested != version || !pending.isActive) return@launch
                    if (choices.isEmpty()) matches.addView(text("No close match. Try the name as saved.").apply {
                        setPadding(0,gap,0,gap)
                    })
                    val unlock = now() + 500L
                    for (candidate in choices) {
                        matches.addView(Button(service).apply {
                            text = candidate.name + "   ·   …" + candidate.number.takeLast(4)
                            textSize = 15f
                            isAllCaps = false
                            gravity = Gravity.START or Gravity.CENTER_VERTICAL
                            setPadding(service.dp(4),service.dp(10),service.dp(4),service.dp(10))
                            setTextColor(Color.WHITE)
                            setBackgroundColor(Color.BLACK)
                            filterTouchesWhenObscured = true
                            setOnTouchListener { _, e ->
                                e.pointerCount != 1 || e.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or
                                    MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0
                            }
                            setOnClickListener {
                                if (requested == version && now() >= unlock && !service.locked) pending.complete(candidate)
                            }
                        },LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT)
                    }
                }
            }
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) { filter(s?.toString().orEmpty()) }
            })
            panel.addView(Button(service).apply {
                text = "Cancel"
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = service.rounded(Color.DKGRAY,14)
                setOnClickListener { pending.complete(null) }
            },LayoutParams.MATCH_PARENT,service.dp(48))
            val params = LayoutParams(minOf(width - gap*2,service.dp(440)),LayoutParams.WRAP_CONTENT,
                LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = service.dp(80)
                softInputMode = LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or LayoutParams.SOFT_INPUT_ADJUST_PAN
            }
            service.pill.status("Waiting for you", "Choose the contact")
            service.pill.keepStopVisible()
            try {
                wm.addView(panel,params)
                filter(heard)
                pending.await()
            } finally {
                pending.cancel()
                search?.cancel()
                runCatching { service.getSystemService(InputMethodManager::class.java)
                    .hideSoftInputFromWindow(field.windowToken,0) }
                runCatching { wm.removeViewImmediate(panel) }
            }
        }
}
