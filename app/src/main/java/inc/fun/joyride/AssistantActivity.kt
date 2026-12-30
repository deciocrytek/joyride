package inc.`fun`.joyride

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import inc.`fun`.joyride.skydive.SkydiveForeground

/** Keep the previous app underneath the system permission dialogs, then give it focus back. */
class AssistantActivity : VoiceActivity(fromAssistant = true) {
    private companion object {
        // System UI can deliver two assist intents for one held key.
        const val REPEAT_MS = 350L
        var lastToggle = -REPEAT_MS
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (intent.action != Intent.ACTION_ASSIST ||
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return finish()

        // A restored permission request may finish, but must never toggle a session again.
        if (state != null) {
            if (!pendingStart || locked || live) finish()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastToggle < REPEAT_MS) return finish()
        val session = SkydiveForeground.active
        if (session != null) {
            lastToggle = now
            session.end()
            return finish()
        }
        if (locked) return finish()
        if (!setup.getBoolean("welcomed", false) || !login.signedIn ||
            !setup.getBoolean("finished", false) || MainActivity.needsAccount) {
            startActivity(Intent(this, MainActivity::class.java))
            return finish()
        }
        if (controlsEnabled) lastToggle = now
        startVoice()
    }

    override fun refresh() = advanceStart()

    override fun controlsRequired() {
        // The existing setup flow can guide the user through enabling Joyride Controls.
        startActivity(StartWidget.launchIntent(this))
        finish()
    }

    override fun voiceStartFinished(error: String?) {
        if (error != null) Toast.makeText(this, error, Toast.LENGTH_LONG).show()
        finish()
    }
}
