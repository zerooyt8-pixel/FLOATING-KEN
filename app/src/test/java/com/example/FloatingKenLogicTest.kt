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
        assertTrue(settings.showFloatingDockOnLaunch)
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
        val bounds = android.graphics.Rect(20, 120, 380, 560)
        val outcome = FloatingWindowLauncher.restoreFreeformToFront(context, app, bounds)
        assertTrue(outcome is FloatingLaunchOutcome.LaunchedInFloatingBounds)

        val shadowApp = org.robolectric.Shadows.shadowOf(
            context.applicationContext as android.app.Application,
        )
        val startedIntent = shadowApp.nextStartedActivity
        assertEquals(MainActivity::class.java.name, startedIntent.component?.className)
        assertTrue((startedIntent.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((startedIntent.flags and android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT) != 0)
        assertTrue((startedIntent.flags and android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK) == 0)
    }
}
