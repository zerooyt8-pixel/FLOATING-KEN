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

        val minAllowedW = (screenW * 0.36f).roundToInt().coerceAtLeast(220)
        val maxAllowedW = (screenW * 0.98f).roundToInt().coerceAtLeast(minAllowedW)
        val minAllowedH = (screenH * 0.22f).roundToInt().coerceAtLeast(240)
        val maxAllowedH = (screenH * 0.92f).roundToInt().coerceAtLeast(minAllowedH)

        val widthPx: Int
        val heightPx: Int
        val hasSavedSize = settings.lastWindowWidthPx >= 180 && settings.lastWindowHeightPx >= 200
        val useSavedSize = overridePreset == null &&
            hasSavedSize &&
            (preset == WindowSizePreset.CUSTOM || settings.windowPositionMode == WindowPositionMode.REMEMBER_LAST)
        if (useSavedSize) {
            widthPx = settings.lastWindowWidthPx.coerceIn(minAllowedW, maxAllowedW)
            heightPx = settings.lastWindowHeightPx.coerceIn(minAllowedH, maxAllowedH)
        } else {
            widthPx = (screenW * preset.widthRatio).roundToInt().coerceIn(minAllowedW, maxAllowedW)
            heightPx = (screenH * preset.heightRatio).roundToInt().coerceIn(minAllowedH, maxAllowedH)
        }

        val sideMargin = (screenW * 0.02f).roundToInt().coerceAtLeast(8)
        val minTop = (screenH * 0.04f).roundToInt().coerceAtLeast(48)
        val maxLeft = (screenW - widthPx - sideMargin).coerceAtLeast(sideMargin)
        val maxTop = (screenH - heightPx - 36).coerceAtLeast(minTop)

        val leftPx: Int
        val topPx: Int
        when (settings.windowPositionMode) {
            WindowPositionMode.REMEMBER_LAST -> {
                if (settings.lastWindowLeftPx >= 0 && settings.lastWindowTopPx >= 0) {
                    leftPx = settings.lastWindowLeftPx.coerceIn(sideMargin, maxLeft)
                    topPx = settings.lastWindowTopPx.coerceIn(minTop, maxTop)
                } else {
                    leftPx = (screenW - widthPx) / 2
                    topPx = ((screenH - heightPx) * 0.42f).roundToInt().coerceIn(minTop, maxTop)
                }
            }
            WindowPositionMode.CENTERED -> {
                leftPx = (screenW - widthPx) / 2
                topPx = ((screenH - heightPx) / 2).coerceIn(minTop, maxTop)
            }
            WindowPositionMode.TOP_HALF -> {
                leftPx = (screenW - widthPx) / 2
                topPx = (screenH * 0.08f).roundToInt().coerceIn(minTop, maxTop)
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
            preferPackageLaunchIntent = false,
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
     * Brings an already-launched floating app task back on top in Freeform mode
     * WITHOUT FLAG_ACTIVITY_MULTIPLE_TASK, WITHOUT FLAG_ACTIVITY_REORDER_TO_FRONT,
     * and WITHOUT animation so it moves the existing task cleanly without blinking or reloading.
     */
    fun restoreFreeformToFront(
        context: Context,
        app: InstalledAppInfo,
        bounds: Rect? = null,
    ): FloatingLaunchOutcome {
        val intent = buildLaunchIntent(
            context = context,
            app = app,
            newTaskMultiTask = false,
            preferPackageLaunchIntent = true,
            noAnimation = true,
        ) ?: return FloatingLaunchOutcome.Failed("Could not resolve launcher activity for ${app.appName}.")

        val optionsBundle: Bundle = buildFreeformOptionsBundle(
            bounds = bounds,
            displayId = 0,
            context = context,
            noAnimation = true,
        )
        return runCatching {
            context.startActivity(intent, optionsBundle)
            FloatingLaunchOutcome.LaunchedInFloatingBounds(bounds ?: Rect())
        }.getOrElse { err ->
            FloatingLaunchOutcome.Failed(err.localizedMessage ?: "Unable to restore ${app.appName}.")
        }
    }

    /**
     * Hides or dismisses the active floating window behind the previous app or Home screen when user
     * taps Minus (-) or Close (X), launching the trampoline in explicit fullscreen windowing mode
     * with zero animation so the Freeform task does not flash back.
     */
    fun revealUnderlyingAppOrHome(
        context: Context,
        underlyingPackage: String?,
    ) {
        val trampoline = com.example.ui.overlay.HideWindowTrampolineActivity.createIntent(
            context = context,
            underlyingPackage = underlyingPackage,
        )
        val fullscreenOptions = buildFullscreenOptionsBundle(context)
        runCatching { context.startActivity(trampoline, fullscreenOptions) }
            .onFailure {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                }
                runCatching { context.startActivity(homeIntent, fullscreenOptions) }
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
            preferPackageLaunchIntent = false,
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
        preferPackageLaunchIntent: Boolean = false,
        noAnimation: Boolean = false,
    ): Intent? {
        if (preferPackageLaunchIntent) {
            context.packageManager.getLaunchIntentForPackage(app.packageName)?.let { pkgIntent ->
                pkgIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (newTaskMultiTask) {
                    pkgIntent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                }
                if (noAnimation) {
                    pkgIntent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                }
                return pkgIntent
            }
        }

        val explicit = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(app.packageName, app.activityName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (newTaskMultiTask) {
                addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            if (noAnimation) {
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
        }
        val resolved = context.packageManager.resolveActivity(explicit, 0)
        if (resolved != null) return explicit

        return context.packageManager.getLaunchIntentForPackage(app.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (newTaskMultiTask) {
                addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            if (noAnimation) {
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
        }
    }

    internal fun buildFreeformOptionsBundle(bounds: Rect, displayId: Int = 0): Bundle =
        buildFreeformOptionsBundle(bounds = bounds, displayId = displayId, context = null, noAnimation = false)

    internal fun buildFreeformOptionsBundle(
        bounds: Rect?,
        displayId: Int = 0,
        context: Context? = null,
        noAnimation: Boolean = false,
    ): Bundle {
        val options = if (noAnimation && context != null) {
            ActivityOptions.makeCustomAnimation(context, 0, 0)
        } else {
            ActivityOptions.makeBasic()
        }
        if (bounds != null) {
            options.launchBounds = bounds
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            options.launchDisplayId = displayId
        }
        runCatching {
            val method = ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
            method.invoke(options, WINDOWING_MODE_FREEFORM)
        }
        val bundle = options.toBundle()
        bundle.putInt(KEY_LAUNCH_WINDOWING_MODE, WINDOWING_MODE_FREEFORM)
        bundle.putInt(KEY_LAUNCH_DISPLAY_ID, displayId)
        return bundle
    }

    internal fun buildFullscreenOptionsBundle(context: Context, displayId: Int = 0): Bundle {
        val options = ActivityOptions.makeCustomAnimation(context, 0, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            options.launchDisplayId = displayId
        }
        runCatching {
            val method = ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
            method.invoke(options, WINDOWING_MODE_FULLSCREEN)
        }
        val bundle = options.toBundle()
        bundle.putInt(KEY_LAUNCH_WINDOWING_MODE, WINDOWING_MODE_FULLSCREEN)
        bundle.putInt(KEY_LAUNCH_DISPLAY_ID, displayId)
        return bundle
    }

    private const val WINDOWING_MODE_FULLSCREEN = 1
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

    private val KNOWN_BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "org.chromium.chrome",
        "com.lemurbrowser.exts",
        "com.lemur.browser",
        "org.mozilla.firefox",
        "org.mozilla.fenix",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.brave.browser",
        "com.microsoft.emmx",
        "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android",
        "mark.via.gp",
        "com.kiwibrowser.browser",
        "com.UCMobile.intl",
        "com.yandex.browser",
        "com.vivaldi.browser",
    )

    fun isBrowserApp(context: Context, packageName: String): Boolean {
        val normalized = packageName.lowercase()
        if (normalized in KNOWN_BROWSER_PACKAGES || normalized.contains("lemurbrowser")) {
            return true
        }
        val browseIntent = Intent(
            Intent.ACTION_VIEW,
            android.net.Uri.parse("https://www.google.com"),
        ).addCategory(Intent.CATEGORY_BROWSABLE)
        val browserHandlers = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(browseIntent, 0)
                .mapNotNull { it.activityInfo?.packageName?.lowercase() }
                .toSet()
        }.getOrDefault(emptySet())
        return normalized in browserHandlers
    }

    fun normalizeBrowserInput(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return "https://www.google.com"
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val looksLikeDomain = !trimmed.contains(' ') &&
            trimmed.contains('.') &&
            trimmed.substringAfterLast('.').length >= 2
        if (looksLikeDomain) {
            return "https://$trimmed"
        }
        val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
        return "https://www.google.com/search?q=$encoded"
    }
}
