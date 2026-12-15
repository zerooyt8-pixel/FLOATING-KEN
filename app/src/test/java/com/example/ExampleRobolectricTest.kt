package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appName_isFloatingKen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Floating Ken", context.getString(R.string.app_name))
    }

    @Test
    fun homeDashboard_startsWithZeroPinnedApps_andEmptySidebar() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("home_empty_pinned_card"))
        composeRule.onNodeWithTag("home_empty_pinned_card").assertIsDisplayed()
        composeRule.onNodeWithText("No Pinned Apps Yet").assertIsDisplayed()
        composeRule.onNodeWithText("Pin your favorite apps to access them quickly!").assertIsDisplayed()

        // Open sidebar preview manually and verify it is strictly empty (no hardcoded apps)
        composeRule.onNodeWithTag("home_lazy_column")
            .performScrollToNode(hasTestTag("floating_window_card"))
        composeRule.onNodeWithTag("preview_sidebar_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sidebar_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("No Pinned Apps").assertIsDisplayed()
        composeRule.onNodeWithText("Pin some apps to see them here.").assertIsDisplayed()

        // Tap Manage Apps inside empty sidebar -> navigates to Apps screen
        composeRule.onNodeWithTag("sidebar_manage_apps_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_search_field").assertIsDisplayed()
    }

    @Test
    fun installedApps_detectsPackages_pinsAndPreventsSilentFullscreen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowPm = Shadows.shadowOf(context.packageManager)

        val samplePkg = "org.test.samplecalculator"
        val resolveInfo = ResolveInfo().apply {
            nonLocalizedLabel = "Sample Calc"
            activityInfo = ActivityInfo().apply {
                packageName = samplePkg
                name = "org.test.samplecalculator.CalcActivity"
                applicationInfo = ApplicationInfo().apply {
                    packageName = samplePkg
                    name = "Sample Calc"
                }
            }
        }
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        shadowPm.addResolveInfoForIntent(launcherIntent, resolveInfo)

        val app = context.applicationContext as FloatingKenApp
        kotlinx.coroutines.runBlocking {
            app.installedAppsRepository.refreshNowSync(deviceFreeformCapable = false)
        }
        composeRule.waitForIdle()

        // Navigate to Apps tab
        composeRule.onNodeWithTag("bottom_nav_apps").performClick()
        composeRule.waitForIdle()

        // Search and verify detected app appears
        composeRule.onNodeWithTag("apps_search_field").performTextInput("Sample")
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Sample Calc").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Sample Calc").assertIsDisplayed()

        // Pin the app and wait for DataStore persistence to update UI
        composeRule.onNodeWithTag("pin_button_$samplePkg").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Pinned").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify Pinned Apps tab shows it
        composeRule.onNodeWithTag("tab_pinned_apps").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Sample Calc").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Sample Calc").assertIsDisplayed()

        // Tap the app row -> must show Compatibility Warning instead of silently opening full-screen
        composeRule.onNodeWithTag("app_row_$samplePkg").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("dialog_try_bounds_button").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag("dialog_try_bounds_button").fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithTag("dialog_cancel_button").performClick()
        composeRule.waitForIdle()
    }
}
