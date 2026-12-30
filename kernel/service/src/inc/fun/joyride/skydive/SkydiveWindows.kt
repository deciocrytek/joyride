package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Rect
import android.os.PowerManager
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.accessibility.*
import android.view.inputmethod.EditorInfo
import inc.`fun`.joyride.MainActivity
import inc.`fun`.joyride.StartWidget

class SkydiveWindows : AccessibilityService() {
    companion object {
        var instance: SkydiveWindows? = null
            private set
    }
    internal val canTakeSnapshots: Boolean
        get() = ((serviceInfo?.capabilities ?: 0) and
            android.accessibilityservice.AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT) != 0

    override fun onServiceConnected() {
        instance = this
        // Restore Joy if Android killed the previous process before the session could end.
        StartWidget.refresh(this)
        MainActivity.update()
    }
    override fun onUnbind(intent: Intent): Boolean {
        dismissEndAlert()
        binding = null
        instance = null
        SkydiveForeground.active?.end()
        MainActivity.update()
        return super.onUnbind(intent)
    }
    override fun onInterrupt() { SkydiveForeground.active?.end() }
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val active = SkydiveForeground.active ?: return
        if (event.eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START && !active.isIgnoringOverlayTouch) {
            active.interruptInput()
        }
        active.observe()
    }

    // Inspect only the narrow System UI window at the top of the default display.
    // Notification icons can be anonymous ImageViews. Measure visible leaves, not
    // their containers, which often span the entire available row.
    internal fun statusBarOccupiedStart(width: Int, height: Int, rtl: Boolean): Int? {
        val bounds = Rect()
        return try {
            val bar = windows.firstOrNull { window ->
                window.getBoundsInScreen(bounds)
                window.displayId == 0 && window.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                    bounds.top == 0 && bounds.bottom in 1..height && bounds.width() == width
            } ?: return null
            val root = bar.root ?: return null
            if (root.packageName != "com.android.systemui") return null
            val pending = ArrayDeque<AccessibilityNodeInfo>()
            pending.add(root)
            var end = 0
            var remaining = 64
            while (pending.isNotEmpty()) {
                val node = pending.removeFirst()
                node.getBoundsInScreen(bounds)
                val start = if (rtl) width - bounds.right else bounds.left
                if (bounds.isEmpty || bounds.bottom <= 0 || bounds.top >= height || start >= width / 2) continue
                if (node.childCount == 0 && node.isVisibleToUser) {
                    end = maxOf(end, if (rtl) width - bounds.left else bounds.right)
                }
                if (node.childCount > remaining) return null
                remaining -= node.childCount
                for (i in 0 until node.childCount) node.getChild(i)?.let(pending::addLast)
            }
            end.takeIf { it > 0 }
        } catch (_: RuntimeException) {
            // The window can disappear during rotation or a System UI transition.
            null
        }
    }

    // The non-interactive pill outlives the foreground session.
    private var endAlert: View? = null

    internal fun dismissEndAlert() {
        val banner = endAlert ?: return
        endAlert = null
        if (banner.parent != null) getSystemService(WindowManager::class.java)?.removeViewImmediate(banner)
    }

    internal fun keepEndPill(pill: View, durationMs: Long) {
        dismissEndAlert()
        endAlert = pill
        pill.postDelayed({ if (endAlert === pill) dismissEndAlert() }, durationMs)
    }

    // Some editors offer an Android input connection without exposing a view tree.
    // A new input session retires old pictures, even for two fields in the same window.
    class Binding(val window: Int, val app: String) {
        fun matches(id: Int, pkg: String?, type: Int) =
            window == id && app.isNotBlank() && app == pkg &&
                type and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT && !SkydiveEditor.sensitive(type)
    }
    private var binding: Binding? = null

    internal fun clearBinding() { binding = null }

    override fun onCreateInputMethod() = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            super.onStartInput(attribute, restarting)
            val active = SkydiveForeground.active ?: return
            val window = windows.firstOrNull { it.isFocused }
            binding = if (window != null && window.isActive && attribute.packageName != null)
                Binding(window.id, attribute.packageName) else null
            active.observe()
        }
        override fun onFinishInput() {
            super.onFinishInput()
            binding = null
            SkydiveForeground.active?.observe()
        }
    }

    data class Target(val id: Int, val app: String, val keyboard: Int?, val editor: AccessibilityNodeInfo?,
                      val input: Binding? = null)
    fun target(): Target? {
        if (instance !== this || getSystemService(KeyguardManager::class.java)!!.isKeyguardLocked ||
            !getSystemService(PowerManager::class.java)!!.isInteractive) return null
        val all = windows
        val focused = all.firstOrNull { it.isFocused } ?: return null
        if (focused.displayId != 0) return null
        if (binding?.window != focused.id) binding = null
        val root = focused.root
        // A system window must identify itself through its tree, never a stale editor binding.
        if (focused.type != AccessibilityWindowInfo.TYPE_APPLICATION && root == null) return null
        val input = if (root == null) {
            val bound = binding ?: return null
            val ime = inputMethod ?: return null
            val info = ime.currentInputEditorInfo ?: return null
            if (!focused.isActive || !ime.currentInputStarted || ime.currentInputConnection == null ||
                !bound.matches(focused.id, info.packageName, info.inputType)) return null
            bound
        } else null
        val pkg = root?.packageName?.toString() ?: input?.app ?: return null
        if (pkg == packageName || !navigationAllowed(focused.type, pkg, root)) return null
        val field = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (field != null && (field.isPassword || SkydiveEditor.sensitive(field.inputType))) return null
        return Target(focused.id, pkg, all.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.id,
            field?.takeIf { it.isEditable }, input)
    }
}

// Match specific panel contents because System UI also owns confirmation dialogs.
private val systemPanelIds = listOf(
    "notification_stack_scroller", "qs_panel", "quick_settings_panel",
    "notification_panel", "quick_qs_panel", "quick_settings_container",
    "shared_notification_container", "expanded_qs_scroll_view",
    "volume_panel_expand_view_contents"
).map { "com.android.systemui:id/$it" }

internal fun isSystemPanelId(id: String?) =
    id == "com.android.systemui:id/VolumePanel" || id in systemPanelIds

private fun AccessibilityNodeInfo.isNavigationPanel(): Boolean {
    if (systemPanelIds.any { findAccessibilityNodeInfosByViewId(it).isNotEmpty() })
        return true

    // Android's ID search can miss virtual nodes, including the Compose volume panel.
    // Look only near the root so unrelated dialogs never require a full tree walk.
    val pending = ArrayDeque<AccessibilityNodeInfo>()
    pending.add(this)
    var remaining = 24
    while (pending.isNotEmpty()) {
        val node = pending.removeFirst()
        if (isSystemPanelId(node.viewIdResourceName)) return true
        for (i in 0 until minOf(node.childCount, remaining)) {
            remaining--
            node.getChild(i)?.let(pending::addLast)
        }
    }
    return false
}

internal fun navigationAllowed(type: Int, pkg: String, root: AccessibilityNodeInfo?): Boolean {
    if (type != AccessibilityWindowInfo.TYPE_APPLICATION && type != AccessibilityWindowInfo.TYPE_SYSTEM) return false
    return when (pkg) {
        "com.android.systemui" -> root?.isNavigationPanel() == true
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.packageinstaller", "com.google.android.packageinstaller" -> false
        else -> type == AccessibilityWindowInfo.TYPE_APPLICATION
    }
}
