package inc.`fun`.joyride

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.os.Binder
import android.os.IBinder
import inc.`fun`.joyride.skydive.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.webrtc.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** Bound only for the live phase. No started service or token survives leaving the test. */
class BenchmarkProjection : Service() {
    inner class Connection : Binder() {
        fun promote() {
            val manager = getSystemService(NotificationManager::class.java)!!
            manager.createNotificationChannel(NotificationChannel("benchmark", "Benchmark", NotificationManager.IMPORTANCE_LOW))
            val note = Notification.Builder(this@BenchmarkProjection, "benchmark")
                .setSmallIcon(R.drawable.notification_cursor)
                .setContentTitle("Joyride benchmark")
                .setContentText("Measuring screen sharing on this device")
                .setOngoing(true).build()
            startForeground(2, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        }
    }

    override fun onBind(intent: Intent) = Connection()
    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}

internal suspend fun <T> Context.withProjection(block: suspend () -> T): T {
    val connected = CompletableDeferred<BenchmarkProjection.Connection>()
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            connected.complete(service as BenchmarkProjection.Connection)
        }
        override fun onServiceDisconnected(name: ComponentName) {}
    }
    check(bindService(Intent(this, BenchmarkProjection::class.java), connection, Context.BIND_AUTO_CREATE))
    try {
        withTimeout(5000) { connected.await() }.promote()
        return block()
    } finally {
        unbindService(connection)
    }
}

/** Encode locally, without a second peer, decoder, audio, transport or frame storage. */
internal class BenchmarkCapture(private val context: Context, private val size: Pair<Int, Int>) {
    val captured = AtomicLong()
    val encoded = AtomicLong()
    val bytes = AtomicLong()

    suspend fun run(permission: Intent?, access: SkydiveWindows, measure: suspend () -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { worker ->
            withContext(worker) {
                SkydivePeer.initialize(context)
                val egl = EglBase.create()
                try {
                    encode(egl.eglBaseContext, permission, access, measure)
                } finally { egl.release() }
            }
        }
    }

    private suspend fun encode(egl: EglBase.Context, permission: Intent?, access: SkydiveWindows,
                               measure: suspend () -> Unit) {
        val failed = CompletableDeferred<String>()
        val factory = SkydiveVideo(egl, { 0L }, { _, _, _, _ -> }) { failed.complete("Encoding failed") }
        val encoder = factory.supportedCodecs.firstOrNull()?.let { factory.createEncoder(it) }
            ?: error("This phone has no compatible hardware H.264 encoder.")
        val (w, h) = size
        val settings = VideoEncoder.Settings(Runtime.getRuntime().availableProcessors(), w, h,
            SkydiveVideo.MAX_BITRATE / 1000, SkydiveVideo.MAX_FPS, 1, false, VideoEncoder.Capabilities(false))
        val frames = Channel<VideoFrame>(Channel.CONFLATED, onUndeliveredElement = { it.release() })
        val sink = object : CapturerObserver {
            override fun onCapturerStarted(success: Boolean) {
                if (!success) failed.complete("Screen capture could not start.")
            }
            override fun onCapturerStopped() {}
            override fun onFrameCaptured(frame: VideoFrame) {
                captured.incrementAndGet()
                frame.retain()
                if (!frames.trySend(frame).isSuccess) frame.release()
            }
        }
        try {
            check(encoder.initEncode(settings) { image, _ ->
                bytes.addAndGet(image.buffer.remaining().toLong())
                encoded.incrementAndGet()
            } == VideoCodecStatus.OK) { "The hardware encoder could not start." }
            coroutineScope {
                val monitor = launch { error(failed.await()) }
                val consumer = launch {
                    val key = VideoEncoder.EncodeInfo(arrayOf(EncodedImage.FrameType.VideoFrameKey))
                    val delta = VideoEncoder.EncodeInfo(arrayOf(EncodedImage.FrameType.VideoFrameDelta))
                    val interval = 1_000_000_000L / SkydiveVideo.MAX_FPS
                    var next = 0L
                    for (frame in frames) try {
                        // ScreenCapturerAndroid can deliver the full display refresh rate.
                        val time = frame.timestampNs
                        if (time + interval / 4 < next) continue
                        val status = encoder.encode(frame, if (next == 0L) key else delta)
                        check(status == VideoCodecStatus.OK || status == VideoCodecStatus.NO_OUTPUT) {
                            "The hardware encoder stopped ($status)."
                        }
                        next = maxOf(next, time - interval / 4) + interval
                    } finally { frame.release() }
                }
                try {
                    if (permission != null) {
                        val helper = checkNotNull(SurfaceTextureHelper.create("Benchmark-screen", egl))
                        val capturer = ScreenCapturerAndroid(permission, object : MediaProjection.Callback() {
                            override fun onStop() { failed.complete("Screen sharing stopped.") }
                        })
                        try {
                            capturer.initialize(helper, context, sink)
                            capturer.startCapture(w, h, SkydiveVideo.MAX_FPS)
                            measure()
                        } finally {
                            runCatching { capturer.stopCapture() }
                            capturer.dispose()
                            helper.dispose()
                        }
                    } else {
                        val snapshots = ScreenSnapshots(access, { 0L }) {
                            check(SkydiveWindows.instance === access && SkydiveForeground.active == null) {
                                "Joyride Controls disconnected or a session started."
                            }
                            true
                        }
                        val stream = launch { snapshots.stream(sink) { size } }
                        try { measure() } finally { stream.cancel() }
                    }
                } finally {
                    monitor.cancel()
                    consumer.cancel()
                }
            }
        } finally {
            frames.cancel()
            encoder.release()
        }
    }
}
