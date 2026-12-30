package inc.`fun`.joyride.skydive

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.webrtc.PeerConnectionFactory
import org.webrtc.VideoFrame

class SnapshotTest {
    @Test fun rotatedFramesKeepTheirColorsAndIndependentStorage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
        val converter = SnapshotConverter()
        fun frame(color: Int, w: Int, h: Int): VideoFrame {
            val image = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888)
            image.eraseColor(color)
            return try { converter.convert(image, w, h) } finally { image.recycle() }
        }
        val red = frame(Color.RED, 54, 120)
        val blue = frame(Color.BLUE, 120, 54)
        try {
            assertEquals(54, red.rotatedWidth)
            assertEquals(54, blue.rotatedHeight)
            assertTrue((red.buffer as VideoFrame.I420Buffer).dataV.get(0).toInt() and 255 > 220)
            assertTrue((blue.buffer as VideoFrame.I420Buffer).dataU.get(0).toInt() and 255 > 220)
        } finally { red.release(); blue.release() }
    }
}
