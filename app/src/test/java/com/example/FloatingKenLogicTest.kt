package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppFloatingCompatibility
import com.example.data.FloatingKenPreferencesRepository
import com.example.data.FloatingKenSettings
import com.example.data.InstalledAppInfo
import com.example.data.SidebarEdge
import com.example.data.WindowSizePreset
import com.example.floating.FloatingLaunchOutcome
import com.example.floating.FloatingWindowLauncher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FloatingKenLogicTest {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    @Test
    fun preferencesRepository_preventsDuplicates_andPersistsPinnedOrder() = runTest {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tmpFolder.newFile("test_prefs.preferences_pb") },
        )
        val repo = FloatingKenPreferencesRepository(dataStore)

        // Initially empty
        assertEquals(emptyList<String>(), repo.pinnedPackagesFlow.first())

        repo.pinApp("com.app.alpha")
        repo.pinApp("com.app.beta")
        repo.pinApp("com.app.alpha") // duplicate ignored
        assertEquals(listOf("com.app.alpha", "com.app.beta"), repo.pinnedPackagesFlow.first())

        val nowPinned = repo.togglePinApp("com.app.alpha")
        assertFalse(nowPinned)
        assertEquals(listOf("com.app.beta"), repo.pinnedPackagesFlow.first())

        repo.updateSidebarEdge(SidebarEdge.LEFT)
        repo.updateDefaultWindowSize(WindowSizePreset.COMPACT)
        repo.updateKeepFloatingWindowOnTop(false)
        val settings = repo.settingsFlow.first()
        assertEquals(SidebarEdge.LEFT, settings.sidebarEdge)
        assertEquals(WindowSizePreset.COMPACT, settings.defaultWindowSize)
        assertFalse(settings.showFloatingDockOnLaunch)
        assertFalse(settings.keepFloatingWindowOnTop)
    }

    @Test
    fun floatingLauncher_neverSilentlyOpensFullscreen_whenFreeformUnavailable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleApp = InstalledAppInfo(
            packageName = "com.example.notes",
            appName = "Notes",
            activityName = "com.example.notes.MainActivity",
            categoryLabel = "Productivity",
            isSystemApp = false,
            isResizeable = true,
            compatibility = AppFloatingCompatibility.RESIZEABLE_DEVICE_LIMITED,
        )
        val settings = FloatingKenSettings(
            floatingEnabled = true,
            preventFullscreenAutoLaunch = true,
            defaultWindowSize = WindowSizePreset.MEDIUM,
        )

        val outcome = FloatingWindowLauncher.launchApp(context, sampleApp, settings)
        assertTrue(outcome is FloatingLaunchOutcome.NeedsCompatibilityDecision)
        val decision = outcome as FloatingLaunchOutcome.NeedsCompatibilityDecision
        assertTrue(decision.proposedBounds.width() > 200)
        assertTrue(decision.proposedBounds.height() > 200)
    }

    @Test
    fun floatingLauncher_launchesDirectlyInBounds_whenDeveloperFreeformConfirmed() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sampleApp = InstalledAppInfo(
            packageName = context.packageName,
            appName = "Floating Ken Test",
            activityName = MainActivity::class.java.name,
            categoryLabel = "Utility",
            isSystemApp = false,
            isResizeable = true,
            compatibility = AppFloatingCompatibility.FREEFORM_SUPPORTED,
        )
        val settings = FloatingKenSettings(
            floatingEnabled = true,
            preventFullscreenAutoLaunch = true,
            developerFreeformConfirmedByUser = true,
            defaultWindowSize = WindowSizePreset.MEDIUM,
        )

        val outcome = FloatingWindowLauncher.launchApp(context, sampleApp, settings)
        assertTrue(outcome is FloatingLaunchOutcome.LaunchedInFloatingBounds)
    }

    @Test
    fun freeformOptionsBundle_setsWindowingMode5AndBounds() {
        val bounds = android.graphics.Rect(60, 140, 680, 960)
        val bundle = FloatingWindowLauncher.buildFreeformOptionsBundle(bounds, displayId = 0)
        assertEquals(5, bundle.getInt(FloatingWindowLauncher.KEY_LAUNCH_WINDOWING_MODE))
        assertEquals(0, bundle.getInt(FloatingWindowLauncher.KEY_LAUNCH_DISPLAY_ID))
        @Suppress("DEPRECATION")
        val parcelBounds = bundle.getParcelable<android.graphics.Rect>("android:activity.launchBounds")
        assertEquals(bounds, parcelBounds)
    }

    @Test
    fun hideTrampolineIntent_setsNoAnimationExcludeRecentsAndTargetPackage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intentWithPkg = com.example.ui.overlay.HideWindowTrampolineActivity.createIntent(
            context = context,
            underlyingPackage = "com.android.settings",
        )
        assertEquals(
            com.example.ui.overlay.HideWindowTrampolineActivity::class.java.name,
            intentWithPkg.component?.className,
        )
        assertTrue((intentWithPkg.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((intentWithPkg.flags and android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION) != 0)
        assertTrue((intentWithPkg.flags and android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0)
        assertEquals("com.android.settings", intentWithPkg.getStringExtra("extra_underlying_pkg"))

        val intentHomeFallback = com.example.ui.overlay.HideWindowTrampolineActivity.createIntent(
            context = context,
            underlyingPackage = null,
        )
        assertFalse(intentHomeFallback.hasExtra("extra_underlying_pkg"))
    }

    @Test
    fun restoreFreeformToFront_usesReorderToFrontWithoutMultipleTask() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = InstalledAppInfo(
            packageName = context.packageName,
            appName = "Floating Ken Test",
            activityName = MainActivity::class.java.name,
            categoryLabel = "Utility",
            isSystemApp = false,
            isResizeable = true,
            compatibility = AppFloatingCompatibility.FREEFORM_SUPPORTED,
        )
        val outcome = FloatingWindowLauncher.restoreFreeformToFront(context, app, bounds = null)
        assertTrue(outcome is FloatingLaunchOutcome.LaunchedInFloatingBounds)

        val shadowApp = org.robolectric.Shadows.shadowOf(
            context.applicationContext as android.app.Application,
        )
        val startedIntent = shadowApp.nextStartedActivity
        assertEquals(MainActivity::class.java.name, startedIntent.component?.className)
        assertTrue((startedIntent.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((startedIntent.flags and android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT) == 0)
        assertTrue((startedIntent.flags and android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION) != 0)
        assertTrue((startedIntent.flags and android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK) == 0)
    }

    @Test
    fun fullscreenOptionsBundle_setsWindowingMode1AndDisplayId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bundle = FloatingWindowLauncher.buildFullscreenOptionsBundle(context, displayId = 0)
        assertEquals(1, bundle.getInt(FloatingWindowLauncher.KEY_LAUNCH_WINDOWING_MODE))
        assertEquals(0, bundle.getInt(FloatingWindowLauncher.KEY_LAUNCH_DISPLAY_ID))
    }

    @Test
    fun floatingWindowGeometry_moveResizeAndMaximize_enforceScreenMarginsAndMinSizes() {
        val screenW = 720
        val screenH = 1600
        val start = android.graphics.Rect(100, 200, 560, 920) // 460x720

        // Drag-to-move keeps exact size and clamps inside screen bounds
        val movedTopLeft = com.example.floating.FloatingWindowGeometry.moveWindowBy(
            startBounds = start,
            dx = -500,
            dy = -500,
            screenW = screenW,
            screenH = screenH,
            minTopPx = 40,
            minBottomMarginPx = 30,
            sideMarginPx = 12,
            minWidthPx = 280,
            minHeightPx = 300,
        )
        assertEquals(12, movedTopLeft.left)
        assertEquals(40, movedTopLeft.top)
        assertEquals(460, movedTopLeft.width())
        assertEquals(720, movedTopLeft.height())

        // Drag-to-resize respects minimum width/height and grows smoothly when dragged outward
        val shrunkBelowMin = com.example.floating.FloatingWindowGeometry.resizeWindowBy(
            startBounds = start,
            dx = -400,
            dy = -600,
            screenW = screenW,
            screenH = screenH,
            minTopPx = 40,
            minBottomMarginPx = 30,
            sideMarginPx = 12,
            minWidthPx = 280,
            minHeightPx = 300,
        )
        assertEquals(280, shrunkBelowMin.width())
        assertEquals(300, shrunkBelowMin.height())
        assertEquals(start.left, shrunkBelowMin.left)
        assertEquals(start.top, shrunkBelowMin.top)

        val maximized = com.example.floating.FloatingWindowGeometry.computeMaximizeBounds(
            screenW = screenW,
            screenH = screenH,
            minTopPx = 40,
            minBottomMarginPx = 30,
            sideMarginPx = 12,
            minWidthPx = 280,
            minHeightPx = 300,
        )
        assertEquals(12, maximized.left)
        assertEquals(40, maximized.top)
        assertEquals(screenW - 12, maximized.right)
        assertEquals(screenH - 30, maximized.bottom)
    }

    @Test
    fun savedWindowBounds_areRestoredByComputeTargetBounds_whenRememberLastEnabled() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tmpFolder.newFile("bounds_prefs.preferences_pb") },
        )
        val repo = FloatingKenPreferencesRepository(dataStore)
        repo.saveWindowBounds(left = 24, top = 92, width = 260, height = 280)

        val settings = repo.settingsFlow.first()
        val computed = FloatingWindowLauncher.computeTargetBounds(context, settings)
        assertEquals(24, computed.left)
        assertEquals(92, computed.top)
        assertEquals(260, computed.width())
        assertEquals(280, computed.height())
    }

    @Test
    fun browserDetectionAndUrlNormalization_workAccurately() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(FloatingWindowLauncher.isBrowserApp(context, "com.android.chrome"))
        assertTrue(FloatingWindowLauncher.isBrowserApp(context, "com.lemurbrowser.exts"))
        assertFalse(FloatingWindowLauncher.isBrowserApp(context, "com.zhiliaoapp.musically"))

        assertEquals("https://www.google.com", FloatingWindowLauncher.normalizeBrowserInput(""))
        assertEquals("https://github.com", FloatingWindowLauncher.normalizeBrowserInput("github.com"))
        assertEquals("https://youtube.com", FloatingWindowLauncher.normalizeBrowserInput("https://youtube.com"))
        assertEquals(
            "https://www.google.com/search?q=floating+ken",
            FloatingWindowLauncher.normalizeBrowserInput("floating ken"),
        )
    }

    @Test
    fun activeFloatingSession_persistsUrlAndMinimizedState_untilExplicitlyCleared() = runTest {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tmpFolder.newFile("session_prefs.preferences_pb") },
        )
        val repo = FloatingKenPreferencesRepository(dataStore)

        repo.saveActiveFloatingSession(
            packageName = "com.android.chrome",
            appName = "Chrome",
            url = "https://github.com",
            minimized = false,
        )
        var settings = repo.settingsFlow.first()
        assertTrue(settings.activeFloatingSession)
        assertEquals("com.android.chrome", settings.activeFloatingPkg)
        assertEquals("Chrome", settings.activeFloatingAppName)
        assertEquals("https://github.com", settings.activeFloatingUrl)
        assertFalse(settings.activeFloatingMinimized)

        repo.updateActiveFloatingUrl("https://developer.android.com")
        repo.updateActiveFloatingMinimized(true)
        settings = repo.settingsFlow.first()
        assertTrue(settings.activeFloatingSession)
        assertEquals("https://developer.android.com", settings.activeFloatingUrl)
        assertTrue(settings.activeFloatingMinimized)

        repo.clearActiveFloatingSession()
        settings = repo.settingsFlow.first()
        assertFalse(settings.activeFloatingSession)
        assertFalse(settings.activeFloatingMinimized)
    }

    @Test
    fun freeformOptionsBundle_withNullBounds_preservesWindowingMode5WithoutOverwritingBounds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bundle = FloatingWindowLauncher.buildFreeformOptionsBundle(
            bounds = null,
            displayId = 0,
            context = context,
            noAnimation = true,
        )
        assertEquals(5, bundle.getInt(FloatingWindowLauncher.KEY_LAUNCH_WINDOWING_MODE))
        assertFalse(bundle.containsKey("android:activity.launchBounds"))
    }

    @Test
    fun savedPositionAndCustomSize_persistAcrossPresetsAndReopen() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tmpFolder.newFile("custom_pos_size.preferences_pb") },
        )
        val repo = FloatingKenPreferencesRepository(dataStore)

        // User drags window to (42, 120) and resizes to 220x260 (fits 320x470 Robolectric display)
        repo.saveWindowBounds(
            left = 42,
            top = 120,
            width = 220,
            height = 260,
            markCustomSize = true,
            ensureRememberPosition = true,
        )
        var settings = repo.settingsFlow.first()
        assertEquals(WindowSizePreset.CUSTOM, settings.defaultWindowSize)
        var restored = FloatingWindowLauncher.computeTargetBounds(context, settings)
        assertEquals(42, restored.left)
        assertEquals(120, restored.top)
        assertEquals(220, restored.width())
        assertEquals(260, restored.height())

        // Changing custom size via Settings slider keeps saved (left=42, top=120)
        repo.updateCustomWindowSize(widthPx = 250, heightPx = 300)
        settings = repo.settingsFlow.first()
        restored = FloatingWindowLauncher.computeTargetBounds(context, settings)
        assertEquals(42, restored.left)
        assertEquals(120, restored.top)
        assertEquals(250, restored.width())
        assertEquals(300, restored.height())

        // Selecting a preset (LARGE) keeps saved position (42, 120) while clearing custom size
        repo.updateDefaultWindowSize(WindowSizePreset.LARGE)
        settings = repo.settingsFlow.first()
        assertEquals(WindowSizePreset.LARGE, settings.defaultWindowSize)
        assertEquals(42, settings.lastWindowLeftPx)
        assertEquals(120, settings.lastWindowTopPx)
        assertEquals(-1, settings.lastWindowWidthPx)
        assertEquals(-1, settings.lastWindowHeightPx)
    }

    @Test
    fun floatingCalculatorEngine_computesArithmeticAndHandlesErrors() {
        val calc = com.example.floating.FloatingCalculatorEngine()
        calc.onDigit('1')
        calc.onDigit('2')
        calc.onOperator("+")
        calc.onDigit('8')
        calc.onEquals()
        assertEquals("20", calc.displayText)

        calc.onOperator("÷")
        calc.onDigit('0')
        calc.onEquals()
        assertEquals("Error", calc.displayText)

        calc.clearAll()
        assertEquals("0", calc.displayText)
        calc.onDigit('5')
        calc.onDigit('0')
        calc.onPercent()
        assertEquals("0.5", calc.displayText)
    }
}
