package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.ThemeStyle
import com.example.service.FloatingSidebarService
import com.example.ui.FloatingKenViewModel
import com.example.ui.components.CompatibilityDecisionDialog
import com.example.ui.components.InAppEdgeSidebarOverlay
import com.example.ui.screens.AppsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ColorTokens
import com.example.ui.theme.FloatingKenTheme

class MainActivity : ComponentActivity() {

    private val viewModel: FloatingKenViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialTab = intent?.getStringExtra(EXTRA_START_TAB)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val snackbarHostState = remember { SnackbarHostState() }
            var isInAppSidebarOpen by rememberSaveable { mutableStateOf(false) }

            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) {
                viewModel.refreshDeviceAndApps()
            }

            // Re-sync overlay service if Floating Mode was active before process kill
            LaunchedEffect(uiState.settings.floatingEnabled) {
                if (uiState.settings.floatingEnabled) {
                    FloatingSidebarService.syncService(context, true)
                }
            }

            LaunchedEffect(uiState.requestOverlayPermissionEvent) {
                if (uiState.requestOverlayPermissionEvent) {
                    viewModel.consumeOverlayPermissionRequest()
                    viewModel.openOverlayPermissionSettings(context)
                }
            }

            LaunchedEffect(uiState.statusMessage) {
                val msg = uiState.statusMessage
                if (!msg.isNullOrBlank()) {
                    snackbarHostState.showSnackbar(msg)
                    viewModel.clearStatusMessage()
                }
            }

            FloatingKenTheme(
                useEspressoVariant = uiState.settings.themeStyle == ThemeStyle.ESPRESSO_BROWN,
            ) {
                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route ?: ROUTE_HOME

                LaunchedEffect(initialTab) {
                    if (initialTab == TAB_APPS) {
                        navController.navigate(ROUTE_APPS) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }

                fun navigateToTab(route: String) {
                    navController.navigate(route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }

                BackHandler(enabled = isInAppSidebarOpen) {
                    isInAppSidebarOpen = false
                }

                val isWideScreen = LocalConfiguration.current.screenWidthDp >= 640

                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            if (!isWideScreen) {
                                FloatingKenBottomBar(
                                    currentRoute = currentRoute,
                                    onSelectRoute = ::navigateToTab,
                                )
                            }
                        },
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                        ) {
                            if (isWideScreen) {
                                FloatingKenNavRail(
                                    currentRoute = currentRoute,
                                    onSelectRoute = ::navigateToTab,
                                )
                            }

                            NavHost(
                                navController = navController,
                                startDestination = ROUTE_HOME,
                                modifier = Modifier.weight(1f),
                            ) {
                                composable(ROUTE_HOME) {
                                    HomeScreen(
                                        uiState = uiState,
                                        getAppIcon = viewModel::getAppIconBitmap,
                                        onToggleFloatingMode = { enabled ->
                                            if (enabled &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                                uiState.compatibilityStatus?.hasNotificationPermission == false
                                            ) {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                            viewModel.toggleFloatingMode(enabled)
                                        },
                                        onGrantOverlayPermission = {
                                            viewModel.openOverlayPermissionSettings(context)
                                        },
                                        onGrantUsageAccess = {
                                            viewModel.openUsageAccessSettings(context)
                                        },
                                        onOpenStayOnTopTool = { mode ->
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                                uiState.compatibilityStatus?.hasNotificationPermission == false
                                            ) {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                            viewModel.launchStayOnTopTool(context, mode)
                                        },
                                        onOpenDeviceSettings = {
                                            viewModel.openInfinixSystemSettings(context)
                                        },
                                        onNavigateToApps = { navigateToTab(ROUTE_APPS) },
                                        onNavigateToSettings = { navigateToTab(ROUTE_SETTINGS) },
                                        onPreviewSidebar = {
                                            isInAppSidebarOpen = true
                                        },
                                        onLaunchApp = { app ->
                                            viewModel.launchApp(context, app)
                                        },
                                    )
                                }

                                composable(ROUTE_APPS) {
                                    AppsScreen(
                                        uiState = uiState,
                                        getAppIcon = viewModel::getAppIconBitmap,
                                        onBack = { navigateToTab(ROUTE_HOME) },
                                        onSearchQueryChange = viewModel::onSearchQueryChanged,
                                        onSelectFilterTab = viewModel::onAppsFilterTabSelected,
                                        onTogglePin = viewModel::togglePinApp,
                                        onLaunchApp = { app -> viewModel.launchApp(context, app) },
                                        onRefreshApps = viewModel::refreshDeviceAndApps,
                                        onToggleAutoRefresh = viewModel::updateAutoRefreshApps,
                                    )
                                }

                                composable(ROUTE_SETTINGS) {
                                    SettingsScreen(
                                        uiState = uiState,
                                        onBack = { navigateToTab(ROUTE_HOME) },
                                        onUpdateThemeStyle = viewModel::updateThemeStyle,
                                        onUpdateSidebarEdge = viewModel::updateSidebarEdge,
                                        onUpdateSidebarStyle = viewModel::updateSidebarStyle,
                                        onUpdateShowHandle = viewModel::updateShowHandle,
                                        onUpdateHandleSize = viewModel::updateHandleSize,
                                        onUpdateHandleOpacity = viewModel::updateHandleOpacity,
                                        onUpdateHandleVerticalBias = viewModel::updateHandleVerticalBias,
                                        onUpdateGestureSensitivity = viewModel::updateGestureSensitivity,
                                        onUpdateAnimationSpeed = viewModel::updateAnimationSpeed,
                                        onUpdateAutoCloseSidebar = viewModel::updateAutoCloseSidebar,
                                        onUpdateDefaultWindowSize = viewModel::updateDefaultWindowSize,
                                        onUpdateCustomWindowSizeRatios = { wRatio, hRatio ->
                                            viewModel.updateCustomWindowSizeRatios(context, wRatio, hRatio)
                                        },
                                        onResetSavedWindowBounds = viewModel::resetSavedWindowBounds,
                                        onUpdateWindowPositionMode = viewModel::updateWindowPositionMode,
                                        onUpdateResizableWindow = viewModel::updateResizableWindow,
                                        onUpdateAlwaysOnTopControl = viewModel::updateAlwaysOnTopControl,
                                        onUpdateShowFloatingDock = viewModel::updateShowFloatingDockOnLaunch,
                                        onUpdateKeepFloatingOnTop = viewModel::updateKeepFloatingWindowOnTop,
                                        onUpdatePreventFullscreenAuto = viewModel::updatePreventFullscreenAutoLaunch,
                                        onUpdateDeveloperFreeformConfirmed = viewModel::updateDeveloperFreeformConfirmed,
                                        onUpdateWindowOpacity = viewModel::updateWindowOpacity,
                                        onOpenOverlaySettings = { viewModel.openOverlayPermissionSettings(context) },
                                        onOpenUsageAccessSettings = { viewModel.openUsageAccessSettings(context) },
                                        onRequestNotificationPermission = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        },
                                        onOpenDeveloperOptions = { viewModel.openDeveloperOptions(context) },
                                        onOpenBatterySettings = { viewModel.openBatteryOptimizationSettings(context) },
                                    )
                                }
                            }
                        }
                    }

                    // Manual Swipe-to-Open Edge Sidebar (in-app interactive gesture; hides its handle when system overlay handle is active)
                    val systemOverlayHandleActive =
                        uiState.settings.floatingEnabled && uiState.compatibilityStatus?.hasOverlayPermission == true
                    InAppEdgeSidebarOverlay(
                        isOpen = isInAppSidebarOpen,
                        showEdgeHandle = !systemOverlayHandleActive,
                        settings = uiState.settings,
                        pinnedApps = uiState.pinnedApps,
                        getAppIcon = viewModel::getAppIconBitmap,
                        onOpenSidebar = { isInAppSidebarOpen = true },
                        onCloseSidebar = { isInAppSidebarOpen = false },
                        onManageApps = { navigateToTab(ROUTE_APPS) },
                        onLaunchApp = { app -> viewModel.launchApp(context, app) },
                        onUnpinApp = { pkg -> viewModel.togglePinApp(pkg) },
                    )

                    // Compatibility Warning Dialog — prevents silent full-screen expansion
                    val decision = uiState.pendingCompatibilityDecision
                    if (decision != null) {
                        CompatibilityDecisionDialog(
                            decision = decision,
                            appIcon = viewModel.getAppIconBitmap(decision.app.packageName),
                            onTryWindowBounds = { viewModel.confirmTryWindowBounds(context, decision) },
                            onConfirmDevFreeform = { viewModel.confirmAlreadyEnabledInDevOptions(context, decision) },
                            onOpenDeveloperOptions = {
                                viewModel.dismissCompatibilityDecision()
                                viewModel.openDeveloperOptions(context)
                            },
                            onLaunchFullscreen = { viewModel.confirmLaunchFullscreen(context, decision) },
                            onDismiss = viewModel::dismissCompatibilityDecision,
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDeviceAndApps()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    companion object {
        const val ROUTE_HOME = "home"
        const val ROUTE_APPS = "apps"
        const val ROUTE_SETTINGS = "settings"

        const val EXTRA_START_TAB = "extra_start_tab"
        const val TAB_APPS = "apps"
    }
}

@Composable
private fun FloatingKenBottomBar(
    currentRoute: String,
    onSelectRoute: (String) -> Unit,
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        windowInsets = WindowInsets.navigationBars,
    ) {
        val navItems = listOf(
            Triple(MainActivity.ROUTE_HOME, stringResource(R.string.nav_home), Icons.Rounded.Home to Icons.Outlined.Home),
            Triple(MainActivity.ROUTE_APPS, stringResource(R.string.nav_apps), Icons.Rounded.Apps to Icons.Outlined.Apps),
            Triple(MainActivity.ROUTE_SETTINGS, stringResource(R.string.nav_settings), Icons.Rounded.Settings to Icons.Outlined.Settings),
        )
        navItems.forEach { (route, label, icons) ->
            val selected = currentRoute == route
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectRoute(route) },
                modifier = Modifier.testTag("bottom_nav_$route"),
                icon = {
                    Icon(
                        imageVector = if (selected) icons.first else icons.second,
                        contentDescription = label,
                    )
                },
                label = { Text(label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.secondary,
                    selectedTextColor = MaterialTheme.colorScheme.secondary,
                    indicatorColor = ColorTokens.SubtleBorder,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun FloatingKenNavRail(
    currentRoute: String,
    onSelectRoute: (String) -> Unit,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        val navItems = listOf(
            Triple(MainActivity.ROUTE_HOME, stringResource(R.string.nav_home), Icons.Rounded.Home to Icons.Outlined.Home),
            Triple(MainActivity.ROUTE_APPS, stringResource(R.string.nav_apps), Icons.Rounded.Apps to Icons.Outlined.Apps),
            Triple(MainActivity.ROUTE_SETTINGS, stringResource(R.string.nav_settings), Icons.Rounded.Settings to Icons.Outlined.Settings),
        )
        navItems.forEach { (route, label, icons) ->
            val selected = currentRoute == route
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectRoute(route) },
                modifier = Modifier.testTag("rail_nav_$route"),
                icon = {
                    Icon(
                        imageVector = if (selected) icons.first else icons.second,
                        contentDescription = label,
                    )
                },
                label = { Text(label) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.secondary,
                    selectedTextColor = MaterialTheme.colorScheme.secondary,
                    indicatorColor = ColorTokens.SubtleBorder,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}
