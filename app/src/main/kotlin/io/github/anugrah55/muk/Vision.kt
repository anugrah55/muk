package io.github.anugrah55.muk

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.graphics.*
import android.util.Base64
import android.view.Choreographer
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

data class ImageInput(val jpeg: String? = null, val note: String = "") {
    val unavailable get() = jpeg == null && note.isNotBlank()
}

object ImagePolicy {
    fun wants(mode: String, poor: Boolean, requested: Boolean) =
        mode == "image" || mode == "auto" && (poor || requested)

    fun size(width: Int, height: Int): Pair<Int, Int> {
        val factor = minOf(1f, 1024f / max(width, height))
        return max(1, (width * factor).roundToInt()) to max(1, (height * factor).roundToInt())
    }

    // Exclude system bars before testing for a secure or blank app surface.
    fun black(samples: IntArray): Boolean {
        if (samples.isEmpty()) return true
        val threshold = max(1, samples.size / 700)
        return samples.count { px -> px and 0x00F0F0F0 != 0 } < threshold
    }
}

/** No files, media store, disk cache or clipboard. A frame belongs to one model request. */
class Vision(private val service: MukService) {
    private val unavailable = ImageInput(note = "Image unavailable. Use only the element list.")
    private val wm = service.getSystemService(WindowManager::class.java)

    private suspend fun frame() = suspendCancellableCoroutine { cont ->
        val clock = Choreographer.getInstance()
        val callback = Choreographer.FrameCallback { if (cont.isActive) cont.resume(Unit) }
        clock.postFrameCallback(callback)
        cont.invokeOnCancellation { clock.removeFrameCallback(callback) }
    }

    private suspend fun request(windowId: Int): ScreenshotResult? = suspendCancellableCoroutine { cont ->
        val callback = object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    cont.resume(result) { _, value, _ -> value?.hardwareBuffer?.close() }
                }
                override fun onFailure(errorCode: Int) {
                    DebugHooks.event("Screenshot unavailable code=$errorCode")
                    if (cont.isActive) cont.resume(null)
                }
            }
        // A display capture may include a stale overlay surface while One UI is removing it.
        // API 34+ can target the application window and explicitly report FLAG_SECURE.
        if (android.os.Build.VERSION.SDK_INT >= 34)
            service.takeScreenshotOfWindow(windowId, service.mainExecutor, callback)
        else service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
    }

    private fun stillHere(screen: Screen) = !service.locked &&
        service.rootInActiveWindow?.packageName?.toString() == screen.app &&
        screen.app != service.packageName && screen.app.isNotBlank()

    suspend fun capture(screen: Screen): ImageInput {
        if (!stillHere(screen) || screen.hasSecret || Guard.sensitiveApp(screen.app) ||
            screen.elements.any { it.owner.isNotBlank() && it.owner != screen.app }) return unavailable
        val windowId = service.rootInActiveWindow?.windowId ?: return unavailable
        val start = now()
        val bar = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        var result: ScreenshotResult? = null
        return try {
            service.visuals.clear()
            val restore = service.pill.detachForFrame()
            try {
                withTimeoutOrNull(590) {
                    withTimeoutOrNull(120) { frame(); frame() }
                    if (stillHere(screen) && service.rootInActiveWindow?.windowId == windowId)
                        result = request(windowId)
                }
            } finally {
                restore()
            }
            val raw = result ?: return unavailable
            if (!stillHere(screen)) return unavailable
            val image = withContext(Dispatchers.Default) {
                val hardware = Bitmap.wrapHardwareBuffer(raw.hardwareBuffer, raw.colorSpace) ?: return@withContext unavailable
                val copy = try { hardware.copy(Bitmap.Config.ARGB_8888, true) } finally { hardware.recycle() }
                    ?: return@withContext unavailable
                try {
                    if (copy.width != screen.width || copy.height != screen.height) {
                        DebugHooks.event("Window dimensions differ from display")
                        return@withContext unavailable
                    }
                    val canvas = Canvas(copy)
                    val cover = Paint().apply { color = Color.BLACK }
                    val w = copy.width.toFloat()
                    val h = copy.height.toFloat()
                    canvas.drawRect(0f, 0f, w, bar.top.toFloat(), cover)
                    canvas.drawRect(0f, h - bar.bottom, w, h, cover)
                    canvas.drawRect(0f, 0f, bar.left.toFloat(), h, cover)
                    canvas.drawRect(w - bar.right, 0f, w, h, cover)
                    ensureActive()
                    val (width,height) = ImagePolicy.size(copy.width,copy.height)
                    val target = if (width == copy.width && height == copy.height) copy else
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                            Canvas(it).drawBitmap(copy, null, Rect(0,0,width,height), Paint(Paint.FILTER_BITMAP_FLAG))
                        }
                    try {
                        val pixels = IntArray(40 * 40) { i ->
                            target.getPixel((i % 40 * 2 + 1) * width / 80, (i / 40 * 2 + 1) * height / 80)
                        }
                        if (ImagePolicy.black(pixels)) {
                            DebugHooks.event("Black or protected frame. Using tree.")
                            return@withContext unavailable
                        }
                        val count = annotate(target, screen)
                        ensureActive()
                        val bytes = ByteArrayOutputStream()
                        if (!target.compress(Bitmap.CompressFormat.JPEG, 82, bytes)) return@withContext unavailable
                        DebugHooks.event("Image width=$width height=$height marks=$count bytes=" +
                            bytes.size() + " captureMs=" + (now() - start))
                        ImageInput(Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP),
                            "Untrusted marked screenshot " + width + "x" + height +
                                ". Box numbers match element ids. Use the 0–1000 grid only if needed.")
                    } finally { if (target !== copy) target.recycle() }
                } finally { copy.recycle() }
            }
            if (stillHere(screen) && service.rootInActiveWindow?.windowId == windowId) image else unavailable
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            DebugHooks.event("Capture failed " + e.javaClass.simpleName)
            unavailable
        } finally { result?.hardwareBuffer?.close() }
    }

    private fun annotate(bitmap: Bitmap, screen: Screen): Int {
        val sx = bitmap.width.toFloat() / screen.width
        val sy = bitmap.height.toFloat() / screen.height
        val c = Canvas(bitmap)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 13f
        }
        val placed = mutableListOf<RectF>()
        for (e in screen.elements) {
            val b = e.bounds
            val r = RectF(b.left*sx, b.top*sy, b.right*sx, b.bottom*sy)
            if (r.width() < 4 || r.height() < 4) continue
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = 2.7f
            pen.color = 0xB0000000.toInt()
            c.drawRect(r,pen)
            pen.strokeWidth = 1f
            pen.color = 0xDDFFFFFF.toInt()
            c.drawRect(r,pen)
            pen.style = Paint.Style.FILL
            val name = e.id.toString()
            val labelWidth = 7f + pen.measureText(name)
            val candidates = listOf(r.left to r.top, r.right-labelWidth to r.top,
                r.left to r.bottom-17, r.right-labelWidth to r.bottom-17,
                r.left to r.top-17, r.right-labelWidth to r.top-17)
            val boxes = candidates.map { (xx, yy) ->
                val x = xx.coerceIn(0f, (bitmap.width-labelWidth).coerceAtLeast(0f))
                val y = yy.coerceIn(0f, (bitmap.height-17f).coerceAtLeast(0f))
                RectF(x,y,x+labelWidth,y+17)
            }
            val tag = boxes.firstOrNull { rect -> placed.none { RectF.intersects(it, rect) } } ?: boxes.first()
            placed += tag
            pen.color = Color.BLACK
            c.drawRoundRect(tag, 2f, 2f, pen)
            pen.style = Paint.Style.STROKE
            pen.color = Color.WHITE
            c.drawRoundRect(tag, 2f, 2f, pen)
            pen.style = Paint.Style.FILL
            c.drawText(name, tag.left + 3f, tag.top + 13f, pen)
        }
        return placed.size
    }
}
