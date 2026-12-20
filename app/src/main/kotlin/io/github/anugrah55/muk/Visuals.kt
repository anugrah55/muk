package io.github.anugrah55.muk

import android.graphics.*
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Touch-transparent, separate from the movable command pill. */
class Visuals(private val service: MukService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var job: Job? = null
    private var view: View? = null
    private var guidePackage: String? = null
    fun windowChanged(pkg: String) {
        val previous = guidePackage ?: return
        if (pkg.isNotEmpty() && pkg != previous) clear()
    }
    private val density = service.resources.displayMetrics.density

    fun mark(x: Int, y: Int, startX: Int = x, startY: Int = y) {
        show(350) { canvas, p ->
            for (color in intArrayOf(Color.BLACK, Color.WHITE)) {
                p.color = color
                p.style = Paint.Style.STROKE
                p.strokeWidth = (if (color == Color.BLACK) 5f else 2f) * density
                p.strokeCap = Paint.Cap.ROUND
                if (startX != x || startY != y) {
                    canvas.drawLine(startX.toFloat(), startY.toFloat(), x.toFloat(), y.toFloat(), p)
                }
                canvas.drawCircle(x.toFloat(), y.toFloat(), 13 * density, p)
            }
        }
    }

    fun highlight(bounds: Box, note: String, pkg: String) {
        show(9000) { canvas, p ->
            val d = density
            val r = RectF(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
            r.inset(-3 * d, -3 * d)
            p.style = Paint.Style.STROKE
            p.color = Color.BLACK
            p.strokeWidth = 6 * d
            canvas.drawRoundRect(r, 10 * d, 10 * d, p)
            p.color = Color.WHITE
            p.strokeWidth = 2.5f * d
            canvas.drawRoundRect(r, 10 * d, 10 * d, p)
            p.style = Paint.Style.FILL
            p.textSize = 15 * d
            val lines = mutableListOf<String>()
            for (word in note.trim().split(' ')) {
                val current = lines.lastOrNull()
                val combined = (current.orEmpty() + " " + word).trim()
                if (current == null || p.measureText(combined) > canvas.width - 64*d) lines.add(word)
                else lines[lines.lastIndex] = combined
            }
            val height = (lines.size.coerceAtMost(4) * 21 + 24) * d
            val top = if (r.bottom + height + 60*d < canvas.height) r.bottom + 9*d
                else (r.top - 9*d - height).coerceAtLeast(28*d)
            val card = RectF(16*d, top, canvas.width - 16*d, top + height)
            p.color = Color.BLACK
            canvas.drawRoundRect(card, 12*d, 12*d, p)
            p.color = Color.WHITE
            p.style = Paint.Style.STROKE
            p.strokeWidth = d
            canvas.drawRoundRect(card, 12*d, 12*d, p)
            val markerX = r.centerX().coerceIn(card.left + 16*d, card.right - 16*d)
            val edge = if (card.top >= r.bottom) card.top else card.bottom
            val sign = if (card.top >= r.bottom) -1 else 1
            val pointer = Path().apply {
                moveTo(markerX - 7*d, edge)
                lineTo(markerX, edge + sign * 7*d)
                lineTo(markerX + 7*d, edge)
                close()
            }
            p.style = Paint.Style.FILL
            canvas.drawPath(pointer, p)
            lines.take(4).forEachIndexed { i, text -> canvas.drawText(text, 30*d, top + (28+i*21)*d, p) }
        }
        guidePackage = pkg
    }

    private fun show(duration: Long, draw: (Canvas, Paint) -> Unit) {
        clear()
        val target = object : View(service) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: Canvas) = draw(canvas, paint)
        }
        target.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val params = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        wm.addView(target, params)
        view = target
        job = service.scope.launch { delay(duration); clear() }
    }

    fun clear() {
        guidePackage = null
        job?.cancel()
        job = null
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }
}
