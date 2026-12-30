package inc.`fun`.joyride.skydive

import android.view.accessibility.AccessibilityWindowInfo.*
import org.junit.Assert.*
import org.junit.Test

class NavigationPolicyTest {
    @Test fun settingsIsAnAppWindowOnly() {
        assertTrue(navigationAllowed(TYPE_APPLICATION, "com.android.settings", null))
        assertFalse(navigationAllowed(TYPE_SYSTEM, "com.android.settings", null))
        assertFalse(navigationAllowed(TYPE_INPUT_METHOD, "com.android.settings", null))
    }

    @Test fun systemUiNeedsEvidenceOfTheShade() {
        for (type in listOf(TYPE_APPLICATION, TYPE_SYSTEM)) {
            assertFalse(navigationAllowed(type, "com.android.systemui", null))
        }
        assertFalse(navigationAllowed(TYPE_SYSTEM, "example.app", null))
    }

    @Test fun panelIdsMustIdentifyASpecificSystemUiPanel() {
        for (id in listOf("notification_panel", "quick_qs_panel", "shared_notification_container",
                "quick_settings_container", "expanded_qs_scroll_view", "VolumePanel")) {
            assertTrue(isSystemPanelId("com.android.systemui:id/$id"))
            assertFalse(isSystemPanelId("example.app:id/$id"))
        }
        assertFalse(isSystemPanelId(null))
        for (id in listOf("legacy_window_root", "clock", "statusIcons", "notification_dialog", "keyguard_root_view")) {
            assertFalse(isSystemPanelId("com.android.systemui:id/$id"))
        }
    }

    @Test fun permissionAndInstallPromptsRemainExcluded() {
        for (prefix in listOf("com.android", "com.google.android")) {
            assertFalse(navigationAllowed(TYPE_APPLICATION, "$prefix.permissioncontroller", null))
            assertFalse(navigationAllowed(TYPE_APPLICATION, "$prefix.packageinstaller", null))
        }
    }
}
