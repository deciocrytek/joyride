package inc.`fun`.joyride

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import inc.`fun`.joyride.skydive.SkydiveForeground
import inc.`fun`.joyride.skydive.SkydiveWindows
import kotlinx.coroutines.flow.MutableStateFlow

/** The full app and the translucent assistant use the same permission and service launch path. */
abstract class VoiceActivity(private val fromAssistant: Boolean) : ComponentActivity() {
    companion object {
        internal val visible = MutableStateFlow<VoiceActivity?>(null)
    }

    protected val login by lazy { ChatLogin(applicationContext) }
    protected val setup by lazy { getSharedPreferences("setup", MODE_PRIVATE) }
    protected val live get() = SkydiveForeground.active != null
    protected val locked get() = getSystemService(KeyguardManager::class.java)!!.isKeyguardLocked
    protected val controls by lazy { ComponentName(this, SkydiveWindows::class.java) }
    private val connected get() = SkydiveWindows.instance != null
    // Android may still be rebinding an enabled service after an app update.
    protected val controlsEnabled get(): Boolean {
        if (connected) return true
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return enabled?.split(':')?.any { ComponentName.unflattenFromString(it) == controls } == true
    }

    protected var pendingStart = false
    private val controlsWait = ControlsWait()
    protected val waitingForControls get() = controlsWait.deadline != 0L
    private val main = Handler(Looper.getMainLooper())
    private val reconnectTimeout = Runnable { refresh() }

    internal abstract fun refresh()
    protected abstract fun controlsRequired()
    protected abstract fun voiceStartFinished(error: String?)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        pendingStart = state?.getBoolean("pendingStart") == true
        controlsWait.deadline = state?.getLong("controlsDeadline") ?: 0L
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("pendingStart", pendingStart)
        out.putLong("controlsDeadline", controlsWait.deadline)
    }

    override fun onResume() {
        super.onResume()
        visible.value = this
        refresh()
    }

    override fun onPause() {
        main.removeCallbacks(reconnectTimeout)
        visible.compareAndSet(this, null)
        super.onPause()
    }

    protected fun startVoice() {
        pendingStart = true
        controlsWait.begin(SystemClock.uptimeMillis())
        if (visible.value === this) refresh()
    }

    protected fun cancelStart() {
        pendingStart = false
        controlsWait.deadline = 0L
        main.removeCallbacks(reconnectTimeout)
    }

    protected fun advanceStart() {
        if (!waitingForControls || visible.value !== this || isFinishing) return
        main.removeCallbacks(reconnectTimeout)
        when (controlsWait.advance(SystemClock.uptimeMillis(), connected, controlsEnabled)) {
            ControlsWait.Result.ENABLE -> controlsRequired()
            ControlsWait.Result.WAIT -> main.postAtTime(reconnectTimeout, controlsWait.deadline)
            ControlsWait.Result.READY -> {
                if (locked || live || !login.signedIn) return complete()
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    share()
                else microphone.launch(Manifest.permission.RECORD_AUDIO)
            }
            ControlsWait.Result.TIMEOUT -> complete(getString(R.string.controls_timeout))
            ControlsWait.Result.IDLE -> Unit
        }
    }

    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (pendingStart) {
            if (granted) share() else complete(getString(R.string.microphone_required))
        }
    }

    private val screen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (pendingStart) {
            val data = result.data
            if (result.resultCode == RESULT_OK && data != null) beginSharing(data) else complete()
        }
    }

    private fun share() {
        if (setup.getBoolean(SkydiveForeground.SNAPSHOTS, false)) {
            if (SkydiveWindows.instance?.canTakeSnapshots != true)
                return complete(getString(R.string.snapshot_unavailable, getString(R.string.controls_name)))
            return beginSharing(null)
        }
        val manager = getSystemService(MediaProjectionManager::class.java)!!
        val prompt = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        screen.launch(prompt)
    }

    private fun beginSharing(projection: Intent?) {
        if (!login.signedIn || live || locked || isFinishing) return complete()
        if (!connected) return complete(getString(R.string.controls_timeout))
        val service = Intent(this, SkydiveForeground::class.java)
            .putExtra("task", "").putExtra(SkydiveForeground.FROM_ASSISTANT, fromAssistant)
        if (projection == null) service.action = SkydiveForeground.SNAPSHOTS
        else service.putExtra("projection", projection)
        try {
            startForegroundService(service)
        } catch (_: ForegroundServiceStartNotAllowedException) {
            return complete(getString(R.string.start_again))
        } catch (_: SecurityException) {
            return complete(getString(R.string.start_again))
        }
        complete()
    }

    private fun complete(error: String? = null) {
        cancelStart()
        voiceStartFinished(error)
    }
}
