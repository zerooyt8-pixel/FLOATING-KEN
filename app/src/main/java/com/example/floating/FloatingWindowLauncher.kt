package com.example.floating

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.WindowManager
import com.example.data.FloatingKenSettings
import com.example.data.InstalledAppInfo
import com.example.data.WindowPositionMode
import com.example.data.WindowSizePreset
import kotlin.math.roundToInt

sealed interface FloatingLaunchOutcome {
    data class LaunchedInFloatingBounds(val bounds: Rect) : FloatingLaunchOutcome
    data object LaunchedNormalFullscreen : FloatingLaunchOutcome
    data class NeedsCompatibilityDecision(
        val app: InstalledAppInfo,
        val proposedBounds: Rect,
        val reason: String,
    ) : FloatingLaunchOutcome
    data class Failed(val message: String) : FloatingLaunchOutcome
}

object FloatingWindowLauncher {

    fun computeTargetBounds(
        context: Context,
        settings: FloatingKenSettings,
        overridePreset: WindowSizePreset? = null,
    ): Rect {
        val (screenW, screenH) = getDisplayDimensions(context)
        val preset = overridePreset ?: settings.defaultWindowSize

        val widthPx: Int
        val heightPx: Int
        if (preset == WindowSizePreset.CUSTOM &&
            settings.lastWindowWidthPx > 200 &&
            settings.lastWindowHeightPx > 240
        ) {
            widthPx = settings.lastWindowWidthPx.coerceIn((screenW * 0.45f).roundToInt(), (screenW * 0.96f).roundToInt())
            heightPx = settings.lastWindowHeightPx.coerceIn((screenH * 0.30f).roundToInt(), (screenH * 0.85f).roundToInt())
        } else {
            widthPx = (screenW * preset.widthRatio).roundToInt().coerceAtLeast(320)
            heightPx = (screenH * preset.heightRatio).roundToInt().coerceAtLeast(360)
        }

        val maxLeft = (screenW - widthPx).coerceAtLeast(0)
        val maxTop = (screenH - heightPx).coerceAtLeast(0)

        val leftPx: Int
        val topPx: Int
        when (settings.windowPositionMode) {
            WindowPositionMode.REMEMBER_LAST -> {
                if (settings.lastWindowLeftPx >= 0 && settings.lastWindowTopPx >= 0) {
                    leftPx = settings.lastWindowLeftPx.coerceIn(0, maxLeft)
                    topPx = settings.lastWindowTopPx.coerceIn(48, maxTop.coerceAtLeast(48))
                } else {
                    leftPx = (screenW - widthPx) / 2
                    topPx = ((screenH - heightPx) * 0.38f).roundToInt()
                }
            }
            WindowPositionMode.CENTERED -> {
                leftPx = (screenW - widthPx) / 2
                topPx = (screenH - heightPx) / 2
            }
            WindowPositionMode.TOP_HALF -> {
                leftPx = (screenW - widthPx) / 2
                topPx = (screenH * 0.12f).roundToInt().coerceIn(110, maxTop.coerceAtLeast(110))
            }
        }

        return Rect(leftPx, topPx, leftPx + widthPx, topPx + heightPx)
    }

    fun launchApp(
        context: Context,
        app: InstalledAppInfo,
        settings: FloatingKenSettings,
    ): FloatingLaunchOutcome {
        val bounds = computeTargetBounds(context, settings)
        val deviceCompat = DeviceCompatibilityInspector.inspect(context)

        if (!settings.floatingEnabled) {
            return if (settings.preventFullscreenAutoLaunch) {
                FloatingLaunchOutcome.NeedsCompatibilityDecision(
                    app = app,
                    proposedBounds = bounds,
                    reason = "Floating Window mode is currently switched OFF. Enable Floating Mode or confirm below if you want to open ${app.appName} normally in full-screen.",
                )
            } else {
                launchNormalFullscreen(context, app)
            }
        }

        val effectiveFreeformReady = deviceCompat.isFreeformCapable || settings.developerFreeformConfirmedByUser
        val effectiveResizeable = app.isResizeable || deviceCompat.isForceResizableEnabled

        if (!effectiveFreeformReady || !effectiveResizeable) {
            val detailReason = buildString {
                if (!effectiveFreeformReady) {
                    append("Native Freeform is not detected yet on ${deviceCompat.manufacturer} ${deviceCompat.model}. If you already turned on 'Enable freeform windows' in Developer Options, tap 'Already Enabled in Dev Options' below; otherwise open Developer Options to turn it on. ")
                }
                if (!effectiveResizeable) {
                    append("${app.appName} declares itself non-resizeable (enable 'Force activities to be resizeable' in Developer Options if needed). ")
                }
                append("Floating Ken will not open full-screen unless you choose it.")
            }
            if (settings.preventFullscreenAutoLaunch) {
                return FloatingLaunchOutcome.NeedsCompatibilityDecision(
                    app = app,
                    proposedBounds = bounds,
                    reason = detailReason,
                )
            }
        }

        return launchWithFreeformBounds(context, app, bounds)
    }

    fun launchWithFreeformBounds(
        context: Context,
        app: InstalledAppInfo,
        bounds: Rect,
    ): FloatingLaunchOutcome {
        val intent = buildLaunchIntent(
            context = context,
            app = app,
            newTaskMultiTask = true,
            reorderToFront = false,
        ) ?: return FloatingLaunchOutcome.Failed("Could not resolve launcher activity for ${app.appName}.")

        val optionsBundle: Bundle = buildFreeformOptionsBundle(bounds)
        return runCatching {
            context.startActivity(intent, optionsBundle)
            FloatingLaunchOutcome.LaunchedInFloatingBounds(bounds)
        }.getOrElse { err ->
            FloatingLaunchOutcome.Failed(err.localizedMessage ?: "Unable to launch ${app.appName} in window bounds.")
        }
    }

    /**
     * Brings an already-launched floating app task back on top in its Freeform window bounds
     * WITHOUT FLAG_ACTIVITY_MULTIPLE_TASK so existing state/tabs stay intact.
     */
    fun restoreFreeformToFront(
        context: Context,
        app: InstalledAppInfo,
        bounds: Rect,
    ): FloatingLaunchOutcome {
        val intent = buildLaunchIntent(
            context = context,
            app = app,
            newTaskMultiTask = false,
            reorderToFront = true,
        ) ?: return FloatingLaunchOutcome.Failed("Could not resolve launcher activity for ${app.appName}.")

        val optionsBundle: Bundle = buildFreeformOptionsBundle(bounds)
        return runCatching {
            context.startActivity(intent, optionsBundle)
            FloatingLaunchOutcome.LaunchedInFloatingBounds(bounds)
        }.getOrElse { err ->
            FloatingLaunchOutcome.Failed(err.localizedMessage ?: "Unable to restore ${app.appName}.")
        }
    }

    /**
     * Hides the active floating window behind the previous app or Home screen when user taps Minus (-),
     * leaving the side-edge floating bubble ready to restore anytime.
     */
    fun revealUnderlyingAppOrHome(
        context: Context,
        underlyingPackage: String?,
    ) {
        val trampoline = com.example.ui.overlay.HideWindowTrampolineActivity.createIntent(
            context = context,
            underlyingPackage = underlyingPackage,
        )
        runCatching { context.startActivity(trampoline) }
            .onFailure {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(homeIntent) }
            }
    }

    fun resolveLauncherPackages(context: Context): Set<String> {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(homeIntent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun launchNormalFullscreen(
        context: Context,
        app: InstalledAppInfo,
    ): FloatingLaunchOutcome {
        val intent = buildLaunchIntent(
            context = context,
            app = app,
            newTaskMultiTask = false,
            reorderToFront = false,
        ) ?: return FloatingLaunchOutcome.Failed("Could not resolve launcher activity for ${app.appName}.")
        return runCatching {
            context.startActivity(intent)
            FloatingLaunchOutcome.LaunchedNormalFullscreen
        }.getOrElse { err ->
            FloatingLaunchOutcome.Failed(err.localizedMessage ?: "Unable to launch ${app.appName}.")
        }
    }

    private fun buildLaunchIntent(
        context: Context,
        app: InstalledAppInfo,
        newTaskMultiTask: Boolean,
        reorderToFront: Boolean,
    ): Intent? {
        val explicit = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(app.packageName, app.activityName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (newTaskMultiTask) {
                addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            if (reorderToFront) {
                addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
        }
        val resolved = context.packageManager.resolveActivity(explicit, 0)
        if (resolved != null) return explicit

        return context.packageManager.getLaunchIntentForPackage(app.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (newTaskMultiTask) {
                addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            if (reorderToFront) {
                addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
        }
    }

    internal fun buildFreeformOptionsBundle(bounds: Rect, displayId: Int = 0): Bundle {
        val options = ActivityOptions.makeBasic()
        options.launchBounds = bounds
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            options.launchDisplayId = displayId
        }
        // Try official/hidden setter if permitted, AND write the exact AOSP ActivityOptions bundle keys
        // directly so Android 10-14 system_server honors WINDOWING_MODE_FREEFORM (5) even when
        // targetSdk >= 30 restricts reflective access to @SystemApi/@hide setters.
        runCatching {
            val method = ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
            method.invoke(options, WINDOWING_MODE_FREEFORM)
        }
        val bundle = options.toBundle()
        bundle.putInt(KEY_LAUNCH_WINDOWING_MODE, WINDOWING_MODE_FREEFORM)
        bundle.putInt(KEY_LAUNCH_DISPLAY_ID, displayId)
        return bundle
    }

    private const val WINDOWING_MODE_FREEFORM = 5
    internal const val KEY_LAUNCH_WINDOWING_MODE = "android.activity.windowingMode"
    internal const val KEY_LAUNCH_DISPLAY_ID = "android.activity.launchDisplayId"

    fun getDisplayDimensions(context: Context): Pair<Int, Int> {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
            val b = metrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }
}
