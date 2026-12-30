package inc.`fun`.joyride.skydive

import android.graphics.*
import android.view.DisplayCutout
import android.view.RoundedCorner
import android.view.WindowInsets
import androidx.test.platform.app.InstrumentationRegistry
import inc.`fun`.joyride.art.dp
import org.junit.Assert.*
import org.junit.Test

class SharingBadgeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun fitsBesideClockAndAvoidsWideNotch() {
        instrumentation.runOnMainSync {
            val badge = SharingBadge(context)
            val w = context.dp(390)
            val bar = context.dp(48)
            val builder = WindowInsets.Builder()
                .setInsetsIgnoringVisibility(WindowInsets.Type.statusBars(), Insets.of(0, bar, 0, 0))
                .setRoundedCorner(RoundedCorner.POSITION_TOP_LEFT,
                    RoundedCorner(RoundedCorner.POSITION_TOP_LEFT, context.dp(60), context.dp(60), context.dp(60)))
            val normal = badge.placement(builder.build(), w, context.dp(60))
            assertEquals(context.dp(72), normal.marginStart)
            assertEquals(context.dp(38), normal.width)
            assertTrue(normal.topMargin > 0 && normal.topMargin + normal.height < bar)

            val hole = Rect(context.dp(170), 0, context.dp(220), bar)
            val camera = DisplayCutout(Insets.of(0, bar, 0, 0), null, hole, null, null)
            val beside = badge.placement(builder.setDisplayCutout(camera).build(), w, context.dp(60))
            assertEquals(normal.marginStart, beside.marginStart)
            assertTrue(beside.marginStart + beside.width < hole.left)
            assertTrue(beside.topMargin + beside.height < bar)

            val side = Rect(context.dp(60), 0, context.dp(92), bar)
            val offset = DisplayCutout(Insets.of(0, bar, 0, 0), null, side, null, null)
            val shifted = badge.placement(builder.setDisplayCutout(offset).build(), w, context.dp(60))
            assertEquals(side.right + context.dp(6), shifted.marginStart)
            assertTrue(shifted.topMargin + shifted.height < bar)

            val notch = Rect(context.dp(100), 0, context.dp(290), bar)
            val cutout = DisplayCutout(Insets.of(0, bar, 0, 0), null, notch, null, null)
            val wide = badge.placement(builder.setDisplayCutout(cutout).build(), w, context.dp(60))
            assertTrue(wide.topMargin > notch.bottom)
        }
    }

    @Test fun followsIconsAndReturnsWhenTheyClear() {
        instrumentation.runOnMainSync {
            val badge = SharingBadge(context)
            val width = context.dp(390)
            val bar = context.dp(48)
            val hole = Rect(context.dp(170), 0, context.dp(220), bar)
            val insets = WindowInsets.Builder()
                .setInsetsIgnoringVisibility(WindowInsets.Type.statusBars(), Insets.of(0, bar, 0, 0))
                .setDisplayCutout(DisplayCutout(Insets.of(0, bar, 0, 0), null, hole, null, null))
                .build()
            fun fit(end: Int?) = badge.placement(insets, width, end?.let { context.dp(it) })
            val empty = fit(60)
            val icons = fit(106)
            assertEquals(context.dp(106) + context.dp(6), icons.marginStart)
            assertEquals(empty.topMargin, icons.topMargin)
            assertTrue(icons.marginStart + icons.width < hole.left)
            assertTrue(fit(140).topMargin > bar)
            assertTrue(fit(null).topMargin > bar)
            assertEquals(icons.marginStart, fit(106).marginStart)
            assertEquals(empty.marginStart, fit(60).marginStart)
            badge.layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
            assertEquals(icons.marginStart, fit(106).marginStart)
            assertTrue(fit(140).topMargin > bar)
        }
    }

    @Test fun capsuleKeepsMintLightAndWhitePointerWithoutAnimation() {
        instrumentation.runOnMainSync {
            val badge = SharingBadge(context)
            badge.layout(0, 0, 380, 210)
            val image = Bitmap.createBitmap(380, 210, Bitmap.Config.ARGB_8888)
            badge.draw(Canvas(image))
            assertEquals(0, Color.alpha(image.getPixel(1, 1)))
            assertTrue(Color.alpha(image.getPixel(220, 105)) in 1..254)
            assertEquals(Color.WHITE, image.getPixel(110, 80))
            assertEquals(0xfff3f8ff.toInt(), image.getPixel(190, 8))
            assertEquals(0xff52fcdb.toInt(), image.getPixel(310, 105))
            assertEquals(0xffb5fded.toInt(), image.getPixel(278, 105))
            assertFalse(badge.isForceDarkAllowed)
            val next = Bitmap.createBitmap(380, 210, Bitmap.Config.ARGB_8888)
            badge.draw(Canvas(next))
            assertTrue(image.sameAs(next))
            next.recycle()
            assertFalse(badge.isClickable)
            assertFalse(badge.isFocusable)
            image.recycle()
        }
    }
}
