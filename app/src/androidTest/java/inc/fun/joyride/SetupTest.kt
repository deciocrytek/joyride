package inc.`fun`.joyride

import android.app.Activity
import android.app.Instrumentation
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.media.projection.MediaProjectionManager
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.CharacterStyle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.VideoView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import inc.`fun`.joyride.art.HomeView
import inc.`fun`.joyride.art.GalaxyGuideView
import inc.`fun`.joyride.art.SetupView
import inc.`fun`.joyride.art.WelcomeView
import inc.`fun`.joyride.art.dp
import inc.`fun`.joyride.skydive.SkydiveWindows
import inc.`fun`.joyride.skydive.SkydiveForeground
import java.util.Locale
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test

class SetupTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val setup = context.getSharedPreferences("setup", Context.MODE_PRIVATE)
    private val account = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    // Simulate only the presence of an account. No browser, network, access grant or projection.
    private fun withSetup(welcomed: Boolean, signedIn: Boolean, finished: Boolean = false, body: () -> Unit) {
        assumeFalse(account.contains("session"))
        val saved = setup.all
        try {
            setup.edit().remove("local_ai").putBoolean("welcomed", welcomed).putBoolean("finished", finished).commit()
            if (signedIn) account.edit().putString("session", "test-only").commit()
            body()
        } finally {
            if (account.getString("session", null) == "test-only") account.edit().remove("session").commit()
            val editor = setup.edit()
            for (key in listOf("local_ai", "local_controls", "welcomed", "finished", "widget_offer", SkydiveForeground.SNAPSHOTS)) {
                editor.remove(key)
                (saved[key] as? Boolean)?.let { editor.putBoolean(key, it) }
            }
            editor.commit()
        }
    }

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).descendants())
        }
    }

    private fun MainActivity.controls() = window.decorView.descendants().filter { it.isShown }
    private fun MainActivity.button(name: String) = controls().filterIsInstance<Button>().single { it.text == name }
    private fun ActivityScenario<MainActivity>.awaitText(text: String) {
        val deadline = SystemClock.uptimeMillis() + 4000
        while (SystemClock.uptimeMillis() < deadline) {
            var found = false
            onActivity { a -> found = a.controls().filterIsInstance<TextView>().any { it.text.toString() == text } }
            if (found) return
            SystemClock.sleep(40)
        }
        fail("Never saw $text")
    }

    @Test fun upgradeWithRetiredProviderUsesChatGptSignIn() = withSetup(true, false) {
        setup.edit().putBoolean("local_ai", true).putBoolean("local_controls", true).commit()
        assertEquals("${context.packageName}.WidgetStart", StartWidget.launchIntent(context).component?.className)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                assertEquals(listOf("Sign in with ChatGPT"),
                    a.controls().filterIsInstance<Button>().map { it.text.toString() }.toList())
                assertNull(SkydiveForeground.active)
            }
        }
    }

    @Test fun bottomButtonsAndCaptionBaselinesMatchAcrossPages() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val width = context.dp(412)
            val height = context.dp(860)
            fun ViewGroup.footer(label: String): Rect {
                measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                layout(0, 0, width, height)
                val view = descendants().filterIsInstance<TextView>().single { it.text.toString() == label }
                val lastBaseline = view.baseline + view.layout.getLineBaseline(view.lineCount - 1) -
                    view.layout.getLineBaseline(0)
                return Rect(0, lastBaseline, view.width, view.height).also { offsetDescendantRectToMyCoords(view, it) }
            }
            val welcome = WelcomeView(context, false) {}
            val signIn = SetupView(context, false, {}, {}, {}).apply { show("ChatGPT", "", "Sign in with ChatGPT") }
            val access = SetupView(context, true, {}, {}, {}).apply { show("Apps", "", "Enable app access", true) }
            val home = HomeView(context, {}, {}, {})
            val next = welcome.footer("Next")
            assertEquals(height - context.dp(24), next.bottom)
            assertEquals(next, signIn.footer("Sign in with ChatGPT"))
            assertEquals(next, access.footer("Skip for now"))
            assertEquals(welcome.footer("Drag the blue dot to open the package").top,
                home.footer(context.getString(R.string.home_credit)).top)
        }
    }

    @Test fun galaxyGuideKeepsSettingsAndRetryActionsDistinct() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (profile in AccessGuide.entries.filter { it != AccessGuide.ANDROID }) {
                val config = Configuration(context.resources.configuration).apply { setLocale(Locale.KOREA) }
                val korean = context.createConfigurationContext(config)
                val taps = mutableListOf<String>()
                val view = SetupView(korean, true, {}, { taps.add("access") }, { taps.add("skip") })
                fun press(label: String) {
                    val button = view.descendants().filterIsInstance<Button>().single { it.text == label }
                    assertEquals(View.VISIBLE, button.visibility)
                    assertTrue(button.performClick())
                }
                fun help(retry: Boolean) = view.showAccessHelp(retry, { taps.add("info") }, { taps.add("guide") }, profile)
                view.show("I can use any app you ask me to", "", "Enable app access", canSkip = true)
                assertTrue(view.descendants().none { it is GalaxyGuideView || it is VideoView })
                press("Skip for now")
                press("Enable app access")
                help(false)
                val animation = view.descendants().filterIsInstance<GalaxyGuideView>().single()
                help(false)
                assertSame(animation, view.descendants().filterIsInstance<GalaxyGuideView>().single())
                assertTrue(view.descendants().none { it is VideoView })
                press("Open Accessibility")
                press("Open App info")
                help(true)
                assertTrue(view.descendants().none { it is GalaxyGuideView || it is VideoView })
                assertTrue(view.descendants().filterIsInstance<TextView>().any { "Scroll to Installed apps" in it.text })
                press("Open Accessibility")
                press("Still blocked?")
                help(false)
                press("Open App info")
                assertEquals(1, view.descendants().count { it is GalaxyGuideView })
                assertEquals(listOf("skip", "access", "access", "info", "access", "guide", "info"), taps)
            }
        }
    }

    @Test fun stockGuideStillUsesVideoOnlyForRestrictedSettings() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = SetupView(context, true, {}, {}, {})
            assertTrue(view.descendants().none { it is GalaxyGuideView || it is VideoView })
            view.showAccessHelp(false, {}, {})
            assertEquals(1, view.descendants().count { it is VideoView })
            view.showAccessHelp(true, {}, {})
            assertTrue(view.descendants().none { it is VideoView })
        }
    }

    @Test fun homeCreditLinksOnlyFunIncToItsProfile() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            var opened: Intent? = null
            val host = object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) { opened = intent }
            }
            val credit = HomeView(host, {}, {}, {}).descendants().filterIsInstance<TextView>()
                .single { it.text.toString() == "An experiment by fun.inc\nNot affiliated with OpenAI" }
            val text = credit.text as Spanned
            val link = credit.urls.single()
            assertEquals("fun.inc", text.toString().substring(text.getSpanStart(link), text.getSpanEnd(link)))
            assertTrue(credit.movementMethod is LinkMovementMethod)
            link.onClick(credit)
            assertEquals(Intent.ACTION_VIEW, opened?.action)
            assertEquals("https://x.com/fundotinc", opened?.dataString)
        }
    }

    @Test fun openingThePackageSurvivesRecreationAndRequiresSignIn() = withSetup(false, false) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                val pouch = a.controls().single { it.contentDescription == "Open the foil pouch to meet Joy" }
                assertTrue(pouch.performClick())
            }
            scenario.recreate()
            scenario.awaitText("Hi, I'm Joy.")
            val sentence = "You can ask me to do anything on your phone and I can do it really, really fast."
            scenario.awaitText(sentence)
            scenario.onActivity { a ->
                val text = a.controls().filterIsInstance<TextView>().single { it.text.toString() == sentence }.text as Spanned
                val glow = text.getSpans(0, text.length, CharacterStyle::class.java).single()
                assertEquals(sentence.indexOf("really"), text.getSpanStart(glow))
                assertEquals(sentence.length, text.getSpanEnd(glow))
                a.button("Next").performClick()
                // The sign-in page enters immediately instead of waiting for another GL animation.
                assertTrue(a.button("Sign in with ChatGPT").isShown)
            }
            scenario.awaitText("I'm powered by ChatGPT")
            scenario.awaitText("While in use, Joyride shares microphone and screen input with ChatGPT.")
            scenario.awaitText("Sign in with ChatGPT")
            scenario.onActivity { a ->
                val signIn = a.controls().filterIsInstance<SetupView>().single()
                assertEquals(1, signIn.descendants().filterIsInstance<Button>().count { it.isShown })
                a.controls().single { it.contentDescription == "Back" }.performClick()
                assertTrue(a.button("Next").isShown)
            }
        }
    }

    @Test fun deniedSessionReplacesStartOnHomeAcrossRotation() = withSetup(true, true, true) {
        // Session startup has already sent the activity to the background.
        InstrumentationRegistry.getInstrumentation().runOnMainSync { MainActivity.skydiveDenied() }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun checkHome() = scenario.onActivity { activity ->
                val home = activity.window.decorView.descendants().filterIsInstance<HomeView>().single()
                val texts = home.descendants().filterIsInstance<TextView>().map { it.text.toString() }.toList()
                assertTrue(context.getString(R.string.skydive_access_title) in texts)
                val eligibility = home.descendants().filterIsInstance<TextView>().single {
                    it.text.toString() == context.getString(R.string.skydive_access_detail)
                }
                assertTrue(eligibility.isShown)
                assertTrue(eligibility.movementMethod is LinkMovementMethod)
                assertEquals("https://openai.com/index/meet-skydive/", eligibility.urls.single().url)
                assertTrue(context.getString(R.string.switch_account) in texts)
                assertTrue("Join our Discord" in texts)
                assertFalse("Back to home" in texts)
                assertTrue(home.descendants().none { it is Button && it.text == "Start" && it.parent is View &&
                    (it.parent as View).visibility == View.VISIBLE })
            }
            checkHome()
            scenario.recreate()
            checkHome()
            assertEquals("test-only", account.getString("session", null))
        }
    }

    @Test fun skipPersistsAndStartCanRecoverAccess() = withSetup(true, true) {
        assumeFalse(SkydiveWindows.instance != null)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitText("I can use any app you ask me to")
            scenario.awaitText(context.getString(R.string.enable_controls, context.getString(R.string.controls_name)))
            scenario.onActivity { a ->
                assertTrue(a.controls().none { it is GalaxyGuideView || it is VideoView })
                assertTrue(a.button("Enable app access").isEnabled)
                a.button("Skip for now").performClick()
            }
            scenario.awaitText("Start")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                assertTrue(setup.getBoolean("finished", false))
                assertEquals(listOf("Start"),
                    a.controls().filterIsInstance<Button>().map { it.text.toString() }.toList())
                assertTrue(a.controls().none { it is EditText })
                val start = a.button("Start")
                assertEquals("Start Joyride with voice", start.contentDescription)
                assertTrue(start.isLongClickable)
                start.performClick()
                assertTrue(a.button("Enable app access").isEnabled)
                a.button("Skip for now").performClick()
                assertTrue(a.button("Start").isEnabled)
            }
        }
    }

    @Test fun bothShortcutsOpenTheSameMenuBelowMoreOptions() = withSetup(true, true, true) {
        for (longPress in listOf(false, true)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    val anchor = a.controls().single { it.contentDescription == "More options" }
                    if (longPress) assertTrue(a.button("Start").performLongClick())
                    else assertTrue(anchor.performClick())
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { a ->
                    val list = WindowInspector.getGlobalWindowViews().asSequence()
                        .flatMap { it.descendants() }.filterIsInstance<ListView>().single { it.isShown }
                    val labels = (0 until list.count).map { (list.getItemAtPosition(it) as MenuItem).title }
                    assertEquals(listOf("Add Widget to Home", "Add to Quick Settings",
                        "Digital assistant settings", "Screen sharing", "Benchmark", "Task benchmark", "Replay setup",
                        "Switch account or workspace", "Sign out"), labels)
                    val anchor = a.controls().single { it.contentDescription == "More options" }
                    val buttonPosition = IntArray(2).also(anchor::getLocationOnScreen)
                    val menuPosition = IntArray(2).also(list::getLocationOnScreen)
                    val gap = menuPosition[1] - buttonPosition[1] - anchor.height
                    assertTrue("Gap below the options button was $gap px", gap in 0..a.dp(16))
                    val replay = labels.indexOf("Replay setup")
                    assertTrue(list.performItemClick(list.getChildAt(replay), replay, list.getItemIdAtPosition(replay)))
                    assertFalse("The popup should close immediately", list.isAttachedToWindow)
                }
                scenario.onActivity { a -> assertTrue(a.controls().any { it is WelcomeView }) }
            }
        }
    }

    @Test fun snapshotsRequireExplicitConsentAndCanBeDisabled() = withSetup(true, true, true) {
        val key = SkydiveForeground.SNAPSHOTS
        setup.edit().remove(key).commit()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun choose(action: Int) {
                scenario.onActivity { a -> a.controls().single { it.contentDescription == "More options" }.performClick() }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val list = WindowInspector.getGlobalWindowViews().asSequence()
                        .flatMap { it.descendants() }.filterIsInstance<ListView>().single { it.isShown }
                    val row = (0 until list.count).single { (list.getItemAtPosition(it) as MenuItem).title == "Screen sharing" }
                    list.performItemClick(list.getChildAt(row), row, list.getItemIdAtPosition(row))
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    WindowInspector.getGlobalWindowViews().asSequence().flatMap { it.descendants() }
                        .filterIsInstance<Button>().single { it.isShown && it.text == context.getString(action) }
                        .performClick()
                }
                instrumentation.waitForIdleSync()
            }
            choose(android.R.string.cancel)
            assertFalse(setup.getBoolean(key, false))
            choose(R.string.use_snapshots)
            scenario.recreate()
            assertTrue(setup.getBoolean(key, false))
            choose(R.string.ask_each_time)
            assertFalse(setup.getBoolean(key, false))
        }
    }

    @Test fun widgetOfferAppearsAtMostOnceAndSkipsExistingWidgets() = withSetup(true, true, true) {
        setup.edit().remove("widget_offer").commit()
        val manager = AppWidgetManager.getInstance(context)
        val provider = android.content.ComponentName(context, StartWidget::class.java)
        assertFalse(StartWidget.takeOffer(context, setup))
        StartWidget.sessionCompleted(context)
        assertEquals(manager.isRequestPinAppWidgetSupported && manager.getAppWidgetIds(provider).isEmpty(),
            StartWidget.takeOffer(context, setup))
        StartWidget.sessionCompleted(context)
        assertFalse(StartWidget.takeOffer(context, setup))
    }

    private fun assistantIntent() = Intent(Intent.ACTION_ASSIST)
        .setClassName(context, "${context.packageName}.AssistantStart")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @Test fun assistantIsDiscoverableAndSystemProtected() {
        val query = Intent(Intent.ACTION_ASSIST).setPackage(context.packageName)
        val info = context.packageManager.queryIntentActivities(query, PackageManager.MATCH_DEFAULT_ONLY)
            .single().activityInfo
        assertEquals(assistantIntent().component?.className, info.name)
        assertEquals(AssistantActivity::class.java.name, info.targetActivity)
        assertTrue(info.exported)
        assertEquals("android.permission.STATUS_BAR", info.permission)
        assertNull(info.taskAffinity)
        assertTrue(info.flags and android.content.pm.ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        val theme = context.resources.newTheme().apply { applyStyle(info.themeResource, true) }
        val window = theme.obtainStyledAttributes(intArrayOf(
            android.R.attr.windowIsTranslucent, android.R.attr.windowNoDisplay))
        try {
            assertTrue(window.getBoolean(0, false))
            assertFalse(window.getBoolean(1, false))
        } finally { window.recycle() }
    }

    @Test fun assistantStartsOnceAndCanStartAgainAfterCancellation() = withSetup(true, true, true) {
        assumeFalse(SkydiveWindows.instance != null)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.startActivity(assistantIntent()) }
            scenario.awaitText("Enable app access")
            scenario.onActivity { it.button("Skip for now").performClick() }
            scenario.recreate()
            scenario.awaitText("Start")
            scenario.onActivity { it.startActivity(assistantIntent()) }
            scenario.awaitText("Enable app access")
        }
    }

    // On a configured test device, cancel the system dialog without granting screen access.
    @Test fun configuredAssistantRequestsSharingItselfAndFinishesOnCancel() = withSetup(true, true, true) {
        assumeTrue(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED)
        val driver = InstrumentationRegistry.getInstrumentation()
        driver.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val enabled = android.provider.Settings.Secure.getString(context.contentResolver,
            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val service = android.content.ComponentName(context, SkydiveWindows::class.java)
        assumeTrue(enabled?.split(':')?.any { android.content.ComponentName.unflattenFromString(it) == service } == true)
        setup.edit().remove(SkydiveForeground.SNAPSHOTS).commit()
        val prompt = context.getSystemService(MediaProjectionManager::class.java)!!.createScreenCaptureIntent()
        val monitor = object : Instrumentation.ActivityMonitor() {
            @Volatile var requester: VoiceActivity? = null
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component != prompt.component) return null
                requester = VoiceActivity.visible.value
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val rebindDeadline = SystemClock.uptimeMillis() + 5000
            while (SkydiveWindows.instance == null && SystemClock.uptimeMillis() < rebindDeadline)
                SystemClock.sleep(50)
            // Instrumentation can force-stop an enabled service until the test device rebinds it.
            assumeTrue("Requires Joyride Controls bound to this process", SkydiveWindows.instance != null)
            driver.addMonitor(monitor)
            try {
                scenario.onActivity { it.startActivity(assistantIntent()) }
                val deadline = SystemClock.uptimeMillis() + 5000
                while (monitor.requester?.isDestroyed != true && SystemClock.uptimeMillis() < deadline)
                    SystemClock.sleep(50)
                assertTrue(monitor.requester is AssistantActivity)
                assertTrue(monitor.requester!!.isDestroyed)
                assertEquals(1, monitor.hits)
                assertNull(SkydiveForeground.active)
            } finally { driver.removeMonitor(monitor) }
        }
    }

    @Test fun shortcutFromRecentsDoesNotStart() = withSetup(true, true, true) {
        val history = StartWidget.launchIntent(context).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        ActivityScenario.launch<MainActivity>(history).use { it.awaitText("Start") }
    }

    @Test fun quickSettingsTileIsDiscoverableAndSystemProtected() {
        val query = Intent(TileService.ACTION_QS_TILE).setPackage(context.packageName)
        val service = context.packageManager.queryIntentServices(query, PackageManager.GET_META_DATA).single().serviceInfo
        assertTrue(service.metaData.getBoolean(TileService.META_DATA_TOGGLEABLE_TILE))
        assertEquals(StartTile::class.java.name, service.name)
        assertTrue(service.exported)
        assertEquals(android.Manifest.permission.BIND_QUICK_SETTINGS_TILE, service.permission)
        val start = StartWidget.startIntent(context)
        assertTrue(start.isActivity)
        assertTrue(start.isImmutable)
    }

    @Test fun liveWidgetIsInvisibleAndInertUntilJoyReturns() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val idle = StartWidget.views(context, live = false)
            val live = StartWidget.views(context, live = true)
            val widget = idle.apply(context, FrameLayout(context))
            fun checkIdle() {
                assertEquals(View.VISIBLE, widget.visibility)
                assertEquals("Start Joyride", widget.contentDescription)
                assertTrue(widget.hasOnClickListeners())
            }
            checkIdle()
            live.reapply(context, widget)
            assertEquals(View.INVISIBLE, widget.visibility)
            assertNull(widget.contentDescription)
            assertFalse(widget.hasOnClickListeners())
            assertFalse(widget.performClick())
            idle.reapply(context, widget)
            checkIdle()
        }
    }

    @Test fun widgetRequestsOneCellAndUsesTheSameAccessGate() = withSetup(true, true, true) {
        assumeFalse(SkydiveWindows.instance != null)
        val provider = AppWidgetManager.getInstance(context).installedProviders
            .single { it.provider.packageName == context.packageName }
        assertEquals(context.getString(R.string.app_name), context.applicationInfo.loadLabel(context.packageManager).toString())
        assertEquals("Start Joyride", provider.loadLabel(context.packageManager))
        assertEquals("Start a voice session with Joy.", provider.loadDescription(context).toString())
        assertEquals(1, provider.targetCellWidth)
        assertEquals(1, provider.targetCellHeight)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                val widget = StartWidget.views(a, live = true).apply(a, FrameLayout(a))
                assertFalse(widget.performClick())
                StartWidget.views(a).reapply(a, widget)
                assertTrue(widget.performClick())
            }
            scenario.awaitText("Enable app access")
            scenario.onActivity { it.button("Skip for now").performClick() }
            scenario.recreate()
            scenario.onActivity { assertTrue(it.button("Start").isEnabled) }
        }
    }
}
