package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Display
import kotlinx.coroutines.*
import org.webrtc.CapturerObserver
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.YuvHelper
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One outstanding image at a time. No screenshots are written to storage. */
internal class ScreenSnapshots(
    private val service: SkydiveWindows,
    private val generation: () -> Long,
    private val canCapture: (Long) -> Boolean
) {
    private val converter = SnapshotConverter()

    suspend fun stream(sink: CapturerObserver, size: () -> Pair<Int, Int>) {
        val cadence = SnapshotCadence()
        sink.onCapturerStarted(true)
        try {
            while (currentCoroutineContext().isActive) {
                cadence.started = SystemClock.elapsedRealtime()
                val epoch = generation()
                if (epoch >= 0) withTimeout(5_000) {
                    val result = capture(epoch, cadence) ?: return@withTimeout
                    cadence.success()
                    result.hardwareBuffer.use { buffer ->
                        if (generation() != epoch) return@use
                        val image = checkNotNull(Bitmap.wrapHardwareBuffer(buffer, result.colorSpace))
                        try {
                            val (width, height) = size()
                            if ((image.width > image.height) != (width > height)) return@use
                            val frame = converter.convert(image, width, height)
                            try {
                                if (isActive && generation() == epoch) sink.onFrameCaptured(frame)
                            } finally { frame.release() }
                        } finally { image.recycle() }
                    }
                }
                delay(cadence.waitMs(SystemClock.elapsedRealtime()))
            }
        } finally { sink.onCapturerStopped() }
    }

    private suspend fun capture(epoch: Long, cadence: SnapshotCadence): ScreenshotResult? = suspendCancellableCoroutine { request ->
        service.mainExecutor.execute {
            if (!request.isActive) return@execute
            if (!canCapture(epoch)) {
                request.resume(null)
                return@execute
            }
            try {
                // Measure from the actual request, after any main-thread queueing.
                cadence.started = SystemClock.elapsedRealtime()
                service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            request.resume(result) { _, late, _ -> late.hardwareBuffer.close() }
                        }
                        override fun onFailure(errorCode: Int) {
                            when (errorCode) {
                                AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> {
                                    cadence.throttled()
                                    request.resume(null)
                                }
                                AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> request.resume(null)
                                else -> request.resumeWithException(IllegalStateException("Screenshot error $errorCode"))
                            }
                        }
                    })
            } catch (e: RuntimeException) { request.resumeWithException(e) }
        }
    }

}

// 2.90 FPS with a small margin above Android's 333 ms minimum.
internal class SnapshotCadence {
    private val targetMs = 345L
    private var interval = targetMs
    var started = 0L
    fun waitMs(now: Long) = maxOf(50L, interval - (now - started))
    fun throttled() { interval = minOf(1200L, interval + 200L) }
    fun success() { interval = maxOf(targetMs, interval - 25L) }
}

internal class SnapshotConverter {
    private var pixels = ByteBuffer.allocateDirect(0)

    // Android ARGB_8888 is RGBA in memory on ARM, called ABGR by libyuv.
    internal fun convert(image: Bitmap, width: Int, height: Int): VideoFrame {
        val scaled = Bitmap.createScaledBitmap(image, width, height, true)
        try {
            val bitmap = checkNotNull(scaled.copy(Bitmap.Config.ARGB_8888, false))
            try {
                if (pixels.capacity() < bitmap.byteCount) pixels = ByteBuffer.allocateDirect(bitmap.byteCount)
                pixels.clear()
                bitmap.copyPixelsToBuffer(pixels)
                pixels.flip()
                val yuv = JavaI420Buffer.allocate(width, height)
                try {
                    YuvHelper.ABGRToI420(pixels, bitmap.rowBytes, yuv.dataY, yuv.strideY,
                        yuv.dataU, yuv.strideU, yuv.dataV, yuv.strideV, width, height)
                    return VideoFrame(yuv, 0, System.nanoTime())
                } catch (e: Throwable) { yuv.release(); throw e }
            } finally { bitmap.recycle() }
        } finally { if (scaled !== image) scaled.recycle() }
    }
}
