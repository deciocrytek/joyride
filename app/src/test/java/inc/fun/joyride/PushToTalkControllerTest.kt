package inc.`fun`.joyride.skydive

import inc.`fun`.joyride.skydive.PushToTalkController.Mode
import org.junit.Assert.*
import org.junit.Test

class PushToTalkControllerTest {
    private val modes = mutableListOf<Mode>()
    private val mutes = mutableListOf<Boolean>()
    private val controller = PushToTalkController(
        onModeChanged = { modes.add(it) },
        onMuteChanged = { mutes.add(it) }
    )

    @Test fun startsUnmutedAndQuickTapTogglesMute() {
        assertEquals(Mode.UNMUTED, controller.mode)
        assertFalse(controller.baseMuted)

        controller.onDown()
        controller.onUp()
        assertEquals(Mode.MUTED, controller.mode)
        assertTrue(controller.baseMuted)
        assertEquals(listOf(true), mutes)

        controller.onDown()
        controller.onUp()
        assertEquals(Mode.UNMUTED, controller.mode)
        assertFalse(controller.baseMuted)
        assertEquals(listOf(true, false), mutes)
    }

    @Test fun holdWhileMutedActsAsPushToTalk() {
        controller.onDown()
        controller.onUp() // mute
        modes.clear()
        mutes.clear()

        controller.onDown()
        assertTrue(controller.onHoldElapsed())
        assertEquals(Mode.HOLD_TALK, controller.mode)
        assertTrue(controller.baseMuted)
        assertEquals(listOf(false), mutes)

        controller.onUp()
        assertEquals(Mode.MUTED, controller.mode)
        assertTrue(controller.baseMuted)
        assertEquals(listOf(Mode.HOLD_TALK, Mode.MUTED), modes)
        assertEquals(listOf(false, true), mutes)
    }

    @Test fun holdWhileUnmutedActsAsPushToMute() {
        controller.onDown()
        assertTrue(controller.onHoldElapsed())
        assertEquals(Mode.HOLD_MUTE, controller.mode)
        assertFalse(controller.baseMuted)
        assertEquals(listOf(true), mutes)

        controller.onUp()
        assertEquals(Mode.UNMUTED, controller.mode)
        assertFalse(controller.baseMuted)
        assertEquals(listOf(Mode.HOLD_MUTE, Mode.UNMUTED), modes)
        assertEquals(listOf(true, false), mutes)
    }

    @Test fun dragNeverTogglesAndHoldLocksOutDrag() {
        // Immediate drag before hold engages never mutes and blocks hold from firing
        controller.onDown()
        assertTrue(controller.onDragStart())
        assertFalse(controller.onHoldElapsed())
        controller.onUp()
        assertEquals(Mode.UNMUTED, controller.mode)
        assertTrue(mutes.isEmpty())

        // Once Push-to-Mute or Push-to-Talk engages, thumb movement cannot hijack it into a drag
        controller.onDown()
        assertTrue(controller.onHoldElapsed())
        assertEquals(Mode.HOLD_MUTE, controller.mode)
        assertFalse(controller.onDragStart())
        assertEquals(Mode.HOLD_MUTE, controller.mode)
        controller.onUp()
        assertEquals(Mode.UNMUTED, controller.mode)
        assertEquals(listOf(true, false), mutes)
    }

    @Test fun cancelRestoresBaseStateAndExternalSyncRespectsHold() {
        controller.setExternalMute(true)
        assertEquals(Mode.MUTED, controller.mode)
        assertEquals(listOf(true), mutes)

        controller.onDown()
        assertTrue(controller.onHoldElapsed())
        assertEquals(Mode.HOLD_TALK, controller.mode)
        controller.onCancel()
        assertEquals(Mode.MUTED, controller.mode)
        assertEquals(listOf(true, false, true), mutes)
    }

    @Test fun orbPlacementClampsSnapsAndRestoresAcrossRotation() {
        val portrait = OrbPlacement.Bounds(left = 0, top = 80, right = 1080, bottom = 2280)
        val size = 180

        val clamped = OrbPlacement.clamp(-40, 5000, size, portrait)
        assertEquals(0 to 2100, clamped)

        val rightSnap = OrbPlacement.snapToEdge(700, 1080, size, portrait)
        assertTrue(rightSnap.onRightEdge)
        assertEquals(900, rightSnap.x)
        assertEquals(1080, rightSnap.y)

        val leftSnap = OrbPlacement.snapToEdge(100, 580, size, portrait)
        assertFalse(leftSnap.onRightEdge)
        assertEquals(0, leftSnap.x)

        val landscape = OrbPlacement.Bounds(left = 80, top = 40, right = 2280, bottom = 1040)
        val restored = OrbPlacement.restore(rightSnap.onRightEdge, rightSnap.yFraction, size, landscape)
        assertEquals(2100, restored.first)
        assertTrue(restored.second in 40..860)
    }
}
