package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.FloatingKenApp
import com.example.data.AnimationSpeed
import com.example.data.FloatingKenSettings
import com.example.data.HandleSize
import com.example.data.InstalledAppInfo
import com.example.data.SidebarEdge
import com.example.data.SidebarStyle
import com.example.data.ThemeStyle
import com.example.data.WindowPositionMode
import com.example.data.WindowSizePreset
import com.example.floating.DeviceCompatibilityInspector
import com.example.floating.DeviceCompatibilityStatus
import com.example.floating.FloatingLaunchOutcome
import com.example.floating.FloatingWindowLauncher
import com.example.service.FloatingSidebarService
import com.example.service.FloatingToolMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppsFilterTab {
    ALL_APPS,
    PINNED_APPS,
}

data class FloatingKenUiState(
    val settings: FloatingKenSettings = FloatingKenSettings(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val pinnedApps: List<InstalledAppInfo> = emptyList(),
    val pinnedPackageNames: Set<String> = emptySet(),
    val searchQuery: String = "",
    val appsFilterTab: AppsFilterTab = AppsFilterTab.ALL_APPS,
    val isRefreshingApps: Boolean = false,
    val compatibilityStatus: DeviceCompatibilityStatus? = null,
    val pendingCompatibilityDecision: FloatingLaunchOutcome.NeedsCompatibilityDecision? = null,
    val statusMessage: String? = null,
    val requestOverlayPermissionEvent: Boolean = false,
) {
    val displayedApps: List<InstalledAppInfo>
        get() {
            val base = when (appsFilterTab) {
                AppsFilterTab.ALL_APPS -> installedApps
                AppsFilterTab.PINNED_APPS -> pinnedApps
            }
            val q = searchQuery.trim()
            if (q.isEmpty()) return base
            return base.filter {
                it.appName.contains(q, ignoreCase = true) ||
                    it.packageName.contains(q, ignoreCase = true) ||
                    it.categoryLabel.contains(q, ignoreCase = true)
            }
        }
}

class FloatingKenViewModel(application: Application) : AndroidViewModel(application) {

    private val appInstance = application as FloatingKenApp
    private val prefsRepo = appInstance.preferencesRepository
    private val appsRepo = appInstance.installedAppsRepository

    private val searchQuery = MutableStateFlow("")
    private val appsFilterTab = MutableStateFlow(AppsFilterTab.ALL_APPS)
    private val compatibilityStatus = MutableStateFlow(DeviceCompatibilityInspector.inspect(application))
    private val pendingDecision = MutableStateFlow<FloatingLaunchOutcome.NeedsCompatibilityDecision?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val requestOverlayEvent = MutableStateFlow(false)

    private data class UiMeta(
        val query: String,
        val filterTab: AppsFilterTab,
        val compat: DeviceCompatibilityStatus,
        val decision: FloatingLaunchOutcome.NeedsCompatibilityDecision?,
        val message: String?,
        val requestOverlay: Boolean,
    )

    private val uiMetaFlow = combine(
        searchQuery,
        appsFilterTab,
        compatibilityStatus,
        pendingDecision,
        statusMessage,
    ) { q, tab, compat, dec, msg ->
        UiMeta(
            query = q,
            filterTab = tab,
            compat = compat,
            decision = dec,
            message = msg,
            requestOverlay = requestOverlayEvent.value,
        )
    }.combine(requestOverlayEvent) { meta, reqOverlay ->
        meta.copy(requestOverlay = reqOverlay)
    }

    val uiState: StateFlow<FloatingKenUiState> = combine(
        prefsRepo.settingsFlow,
        prefsRepo.pinnedPackagesFlow,
        appsRepo.installedApps,
        appsRepo.isRefreshing,
        uiMetaFlow,
    ) { settings, pinnedOrder, installed, refreshing, meta ->
        val appMap = installed.associateBy { it.packageName }
        val pinnedResolved = pinnedOrder.mapNotNull { appMap[it] }
        FloatingKenUiState(
            settings = settings,
            installedApps = installed,
            pinnedApps = pinnedResolved,
            pinnedPackageNames = pinnedOrder.toSet(),
            searchQuery = meta.query,
            appsFilterTab = meta.filterTab,
            isRefreshingApps = refreshing,
            compatibilityStatus = meta.compat,
            pendingCompatibilityDecision = meta.decision,
            statusMessage = meta.message,
            requestOverlayPermissionEvent = meta.requestOverlay,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FloatingKenUiState(
            compatibilityStatus = DeviceCompatibilityInspector.inspect(application),
        ),
    )

    fun refreshDeviceAndApps() {
        val status = DeviceCompatibilityInspector.inspect(appInstance)
        compatibilityStatus.value = status
        appsRepo.refreshInstalledApps(status.isFreeformCapable)
    }

    fun getAppIconBitmap(packageName: String): Bitmap? = appsRepo.getAppIconBitmap(packageName)

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun onAppsFilterTabSelected(tab: AppsFilterTab) {
        appsFilterTab.value = tab
    }

    fun togglePinApp(packageName: String) {
        viewModelScope.launch {
            prefsRepo.togglePinApp(packageName)
        }
    }

    fun toggleFloatingMode(enabled: Boolean) {
        val compat = DeviceCompatibilityInspector.inspect(appInstance)
        compatibilityStatus.value = compat
        if (enabled && !compat.hasOverlayPermission) {
            requestOverlayEvent.value = true
            statusMessage.value = "Grant 'Display over other apps' so the Floating Ken edge sidebar can appear over apps."
            return
        }
        viewModelScope.launch {
            prefsRepo.setFloatingEnabled(enabled)
            FloatingSidebarService.syncService(appInstance, enabled)
        }
    }

    fun consumeOverlayPermissionRequest() {
        requestOverlayEvent.value = false
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openDeveloperOptions(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openUsageAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
    }

    fun openInfinixSystemSettings(context: Context) {
        val candidates = listOf(
            Intent().setClassName("com.transsion.smartpanel", "com.transsion.smartpanel.ui.SmartPanelSettingsActivity"),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return
        }
    }

    fun launchStayOnTopTool(
        context: Context,
        mode: FloatingToolMode,
        customTitle: String? = null,
    ) {
        val compat = DeviceCompatibilityInspector.inspect(appInstance)
        compatibilityStatus.value = compat
        if (!compat.hasOverlayPermission) {
            requestOverlayEvent.value = true
            statusMessage.value = "Grant 'Display over other apps' so the Stay-On-Top floating window can appear above all apps."
            return
        }
        viewModelScope.launch {
            val current = uiState.value.settings
            if (!current.floatingEnabled) {
                prefsRepo.setFloatingEnabled(true)
                FloatingSidebarService.syncService(appInstance, true)
            }
            FloatingSidebarService.openFloatingTool(
                context = appInstance,
                mode = mode,
                customTitle = customTitle,
                url = current.activeFloatingUrl,
            )
        }
    }

    fun launchApp(context: Context, app: InstalledAppInfo) {
        val settings = uiState.value.settings
        when (val outcome = FloatingWindowLauncher.launchApp(context, app, settings)) {
            is FloatingLaunchOutcome.LaunchedInFloatingBounds -> {
                if (settings.floatingEnabled && Settings.canDrawOverlays(context)) {
                    FloatingSidebarService.showController(
                        context = context,
                        packageName = app.packageName,
                        appName = app.appName,
                        activityName = app.activityName,
                    )
                }
            }
            is FloatingLaunchOutcome.NeedsCompatibilityDecision -> {
                pendingDecision.value = outcome
            }
            is FloatingLaunchOutcome.LaunchedNormalFullscreen -> Unit
            is FloatingLaunchOutcome.Failed -> {
                statusMessage.value = outcome.message
            }
        }
    }

    fun confirmTryWindowBounds(context: Context, decision: FloatingLaunchOutcome.NeedsCompatibilityDecision) {
        pendingDecision.value = null
        val settings = uiState.value.settings
        val result = FloatingWindowLauncher.launchWithFreeformBounds(context, decision.app, decision.proposedBounds)
        when (result) {
            is FloatingLaunchOutcome.LaunchedInFloatingBounds -> {
                if (settings.floatingEnabled && Settings.canDrawOverlays(context)) {
                    FloatingSidebarService.showController(
                        context = context,
                        packageName = decision.app.packageName,
                        appName = decision.app.appName,
                        activityName = decision.app.activityName,
                    )
                }
            }
            is FloatingLaunchOutcome.Failed -> {
                statusMessage.value = result.message
            }
            else -> Unit
        }
    }

    fun confirmAlreadyEnabledInDevOptions(
        context: Context,
        decision: FloatingLaunchOutcome.NeedsCompatibilityDecision,
    ) {
        viewModelScope.launch {
            prefsRepo.updateDeveloperFreeformConfirmed(true)
        }
        confirmTryWindowBounds(context, decision)
    }

    fun confirmLaunchFullscreen(context: Context, decision: FloatingLaunchOutcome.NeedsCompatibilityDecision) {
        pendingDecision.value = null
        val result = FloatingWindowLauncher.launchNormalFullscreen(context, decision.app)
        if (result is FloatingLaunchOutcome.Failed) {
            statusMessage.value = result.message
        }
    }

    fun dismissCompatibilityDecision() {
        pendingDecision.value = null
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    fun updateThemeStyle(style: ThemeStyle) = viewModelScope.launch { prefsRepo.updateThemeStyle(style) }
    fun updateSidebarEdge(edge: SidebarEdge) = viewModelScope.launch { prefsRepo.updateSidebarEdge(edge) }
    fun updateSidebarStyle(style: SidebarStyle) = viewModelScope.launch { prefsRepo.updateSidebarStyle(style) }
    fun updateShowHandle(show: Boolean) = viewModelScope.launch { prefsRepo.updateShowHandle(show) }
    fun updateHandleSize(size: HandleSize) = viewModelScope.launch { prefsRepo.updateHandleSize(size) }
    fun updateHandleOpacity(opacity: Float) = viewModelScope.launch { prefsRepo.updateHandleOpacity(opacity) }
    fun updateHandleVerticalBias(bias: Float) = viewModelScope.launch { prefsRepo.updateHandleVerticalBias(bias) }
    fun updateGestureSensitivity(dp: Int) = viewModelScope.launch { prefsRepo.updateGestureSensitivity(dp) }
    fun updateAnimationSpeed(speed: AnimationSpeed) = viewModelScope.launch { prefsRepo.updateAnimationSpeed(speed) }
    fun updateAutoCloseSidebar(autoClose: Boolean) = viewModelScope.launch { prefsRepo.updateAutoCloseSidebar(autoClose) }
    fun updateDefaultWindowSize(preset: WindowSizePreset) = viewModelScope.launch { prefsRepo.updateDefaultWindowSize(preset) }
    fun updateWindowPositionMode(mode: WindowPositionMode) = viewModelScope.launch { prefsRepo.updateWindowPositionMode(mode) }
    fun updateResizableWindow(enabled: Boolean) = viewModelScope.launch { prefsRepo.updateResizableWindow(enabled) }
    fun updateAlwaysOnTopControl(enabled: Boolean) = viewModelScope.launch { prefsRepo.updateAlwaysOnTopControl(enabled) }
    fun updateShowFloatingDockOnLaunch(show: Boolean) = viewModelScope.launch { prefsRepo.updateShowFloatingDockOnLaunch(show) }
    fun updateKeepFloatingWindowOnTop(keepOnTop: Boolean) = viewModelScope.launch { prefsRepo.updateKeepFloatingWindowOnTop(keepOnTop) }
    fun updatePreventFullscreenAutoLaunch(prevent: Boolean) = viewModelScope.launch { prefsRepo.updatePreventFullscreenAutoLaunch(prevent) }
    fun updateDeveloperFreeformConfirmed(confirmed: Boolean) = viewModelScope.launch { prefsRepo.updateDeveloperFreeformConfirmed(confirmed) }
    fun updateWindowOpacity(opacity: Float) = viewModelScope.launch { prefsRepo.updateWindowOpacity(opacity) }

    fun updateCustomWindowSizeRatios(context: Context, widthRatio: Float, heightRatio: Float) {
        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(context)
        val widthPx = (screenW * widthRatio.coerceIn(0.40f, 0.96f)).toInt()
        val heightPx = (screenH * heightRatio.coerceIn(0.26f, 0.88f)).toInt()
        viewModelScope.launch {
            prefsRepo.updateCustomWindowSize(widthPx = widthPx, heightPx = heightPx)
        }
    }

    fun resetSavedWindowBounds() = viewModelScope.launch {
        prefsRepo.resetWindowBounds()
        statusMessage.value = "Floating window position & size reset to default."
    }

    fun updateAutoRefreshApps(enabled: Boolean) {
        appsRepo.setAutoRefreshEnabled(enabled)
        viewModelScope.launch { prefsRepo.updateAutoRefreshApps(enabled) }
    }
}
