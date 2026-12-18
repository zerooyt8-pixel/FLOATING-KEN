package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AnimationSpeed
import com.example.data.HandleSize
import com.example.data.SidebarEdge
import com.example.data.SidebarStyle
import com.example.data.ThemeStyle
import com.example.data.WindowPositionMode
import com.example.data.WindowSizePreset
import com.example.floating.FloatingWindowLauncher
import com.example.ui.FloatingKenUiState
import com.example.ui.theme.ColorTokens
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    uiState: FloatingKenUiState,
    onBack: () -> Unit,
    onUpdateThemeStyle: (ThemeStyle) -> Unit,
    onUpdateSidebarEdge: (SidebarEdge) -> Unit,
    onUpdateSidebarStyle: (SidebarStyle) -> Unit,
    onUpdateShowHandle: (Boolean) -> Unit,
    onUpdateHandleSize: (HandleSize) -> Unit,
    onUpdateHandleOpacity: (Float) -> Unit,
    onUpdateHandleVerticalBias: (Float) -> Unit,
    onUpdateGestureSensitivity: (Int) -> Unit,
    onUpdateAnimationSpeed: (AnimationSpeed) -> Unit,
    onUpdateAutoCloseSidebar: (Boolean) -> Unit,
    onUpdateDefaultWindowSize: (WindowSizePreset) -> Unit,
    onUpdateCustomWindowSizeRatios: (Float, Float) -> Unit,
    onResetSavedWindowBounds: () -> Unit,
    onUpdateWindowPositionMode: (WindowPositionMode) -> Unit,
    onUpdateResizableWindow: (Boolean) -> Unit,
    onUpdateAlwaysOnTopControl: (Boolean) -> Unit,
    onUpdateShowFloatingDock: (Boolean) -> Unit,
    onUpdateKeepFloatingOnTop: (Boolean) -> Unit,
    onUpdatePreventFullscreenAuto: (Boolean) -> Unit,
    onUpdateDeveloperFreeformConfirmed: (Boolean) -> Unit,
    onUpdateWindowOpacity: (Float) -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenUsageAccessSettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = uiState.settings
    val compat = uiState.compatibilityStatus

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Text(
                        text = stringResource(R.string.nav_settings),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }

            // Brand Identity Header Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, ColorTokens.CopperBorderBright),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_fk_emblem),
                            contentDescription = stringResource(R.string.app_name),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(14.dp)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${stringResource(R.string.app_version_label)} • ${stringResource(R.string.app_tagline)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
            }

            // Section 1: Appearance
            item { SectionHeading("Appearance") }
            item {
                SettingsGroupCard {
                    ChipSelectorRow(
                        icon = Icons.Outlined.Palette,
                        title = "Theme Palette",
                        options = ThemeStyle.entries,
                        selected = settings.themeStyle,
                        labelOf = { it.displayName },
                        onSelect = onUpdateThemeStyle,
                    )
                    ChipSelectorRow(
                        icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                        title = "Sidebar Style",
                        options = SidebarStyle.entries,
                        selected = settings.sidebarStyle,
                        labelOf = { it.displayName },
                        onSelect = onUpdateSidebarStyle,
                    )
                    ChipSelectorRow(
                        icon = Icons.Outlined.AspectRatio,
                        title = "Handle Size",
                        options = HandleSize.entries,
                        selected = settings.handleSize,
                        labelOf = { it.displayName },
                        onSelect = onUpdateHandleSize,
                    )
                    SliderSettingRow(
                        title = "Handle Visibility (White Line)",
                        valueLabel = "${(settings.handleOpacity * 100).roundToInt()}%",
                        value = settings.handleOpacity,
                        valueRange = 0.15f..1.0f,
                        onValueChange = onUpdateHandleOpacity,
                    )
                }
            }

            // Section 2: Sidebar
            item { SectionHeading("Sidebar") }
            item {
                SettingsGroupCard {
                    SwitchSettingRow(
                        icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                        title = "Show Edge Handle",
                        subtitle = "Keep manual swipe tab visible on screen edge",
                        checked = settings.showHandle,
                        onCheckedChange = onUpdateShowHandle,
                        testTag = "setting_show_handle_switch",
                    )
                    ChipSelectorRow(
                        icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                        title = "Edge Position",
                        options = SidebarEdge.entries,
                        selected = settings.sidebarEdge,
                        labelOf = { it.displayName },
                        onSelect = onUpdateSidebarEdge,
                    )
                    SliderSettingRow(
                        title = "Handle Vertical Offset",
                        valueLabel = "${(settings.handleVerticalBias * 100).roundToInt()}%",
                        value = settings.handleVerticalBias,
                        valueRange = 0.15f..0.85f,
                        onValueChange = onUpdateHandleVerticalBias,
                    )
                    SliderSettingRow(
                        title = "Gesture Sensitivity",
                        valueLabel = "${settings.gestureSensitivityDp} dp",
                        value = settings.gestureSensitivityDp.toFloat(),
                        valueRange = 12f..64f,
                        onValueChange = { onUpdateGestureSensitivity(it.roundToInt()) },
                    )
                    ChipSelectorRow(
                        icon = Icons.Outlined.Speed,
                        title = "Animation Speed",
                        options = AnimationSpeed.entries,
                        selected = settings.animationSpeed,
                        labelOf = { it.displayName },
                        onSelect = onUpdateAnimationSpeed,
                    )
                    SwitchSettingRow(
                        icon = Icons.Outlined.TouchApp,
                        title = "Auto-Close Sidebar",
                        subtitle = "Close drawer immediately after selecting a pinned app",
                        checked = settings.autoCloseSidebar,
                        onCheckedChange = onUpdateAutoCloseSidebar,
                        testTag = "setting_auto_close_switch",
                    )
                }
            }

            // Section 3: Floating Windows
            item { SectionHeading("Floating Windows") }
            item {
                val context = LocalContext.current
                val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(context)
                val currentWidthRatio = if (settings.lastWindowWidthPx >= 180 && screenW > 0) {
                    (settings.lastWindowWidthPx.toFloat() / screenW.toFloat()).coerceIn(0.40f, 0.96f)
                } else {
                    settings.defaultWindowSize.widthRatio.coerceIn(0.40f, 0.96f)
                }
                val currentHeightRatio = if (settings.lastWindowHeightPx >= 200 && screenH > 0) {
                    (settings.lastWindowHeightPx.toFloat() / screenH.toFloat()).coerceIn(0.26f, 0.88f)
                } else {
                    settings.defaultWindowSize.heightRatio.coerceIn(0.26f, 0.88f)
                }

                SettingsGroupCard {
                    ChipSelectorRow(
                        icon = Icons.Outlined.AspectRatio,
                        title = "Default Window Size",
                        options = WindowSizePreset.entries,
                        selected = settings.defaultWindowSize,
                        labelOf = { it.displayName },
                        onSelect = onUpdateDefaultWindowSize,
                    )
                    SliderSettingRow(
                        title = "Floating Window Width",
                        valueLabel = "${(currentWidthRatio * 100).roundToInt()}%",
                        value = currentWidthRatio,
                        valueRange = 0.40f..0.95f,
                        onValueChange = { newW ->
                            onUpdateCustomWindowSizeRatios(newW, currentHeightRatio)
                        },
                    )
                    SliderSettingRow(
                        title = "Floating Window Height",
                        valueLabel = "${(currentHeightRatio * 100).roundToInt()}%",
                        value = currentHeightRatio,
                        valueRange = 0.26f..0.88f,
                        onValueChange = { newH ->
                            onUpdateCustomWindowSizeRatios(currentWidthRatio, newH)
                        },
                    )
                    SliderSettingRow(
                        title = "Floating Window Opacity",
                        valueLabel = "${(settings.windowOpacity * 100).roundToInt()}%",
                        value = settings.windowOpacity,
                        valueRange = 0.45f..1.0f,
                        onValueChange = onUpdateWindowOpacity,
                    )
                    ChipSelectorRow(
                        icon = Icons.Outlined.Layers,
                        title = "Window Position Behavior",
                        options = WindowPositionMode.entries,
                        selected = settings.windowPositionMode,
                        labelOf = { it.displayName },
                        onSelect = onUpdateWindowPositionMode,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val savedText = if (settings.lastWindowLeftPx >= 0 && settings.lastWindowTopPx >= 0) {
                            "Saved spot: (${settings.lastWindowLeftPx}, ${settings.lastWindowTopPx})"
                        } else {
                            "Drag floating window to auto-save spot & size"
                        }
                        Text(
                            text = savedText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onResetSavedWindowBounds,
                            modifier = Modifier.testTag("reset_window_bounds_button"),
                        ) {
                            Text(
                                text = "Reset",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                    SwitchSettingRow(
                        icon = Icons.Outlined.Security,
                        title = "Prevent Full-Screen Auto-Launch",
                        subtitle = "Warn & ask before opening full-screen if freeform is unavailable",
                        checked = settings.preventFullscreenAutoLaunch,
                        onCheckedChange = onUpdatePreventFullscreenAuto,
                        testTag = "setting_prevent_fullscreen_switch",
                    )
                    SwitchSettingRow(
                        icon = Icons.Outlined.DeveloperMode,
                        title = "Developer Freeform Enabled",
                        subtitle = "Confirm 'Enable freeform windows' is ON in Developer Options to launch directly in window bounds",
                        checked = settings.developerFreeformConfirmedByUser || (compat?.isFreeformCapable == true),
                        onCheckedChange = onUpdateDeveloperFreeformConfirmed,
                        testTag = "setting_dev_freeform_confirmed_switch",
                    )
                }
            }

            // Section 4: System & Compatibility
            item { SectionHeading("System & Diagnostics") }
            item {
                SettingsGroupCard {
                    SystemStatusRow(
                        icon = Icons.Outlined.Layers,
                        title = "Overlay Permission",
                        statusText = if (compat?.hasOverlayPermission == true) "Granted" else "Tap to Grant",
                        isReady = compat?.hasOverlayPermission == true,
                        onClick = onOpenOverlaySettings,
                        testTag = "system_overlay_status",
                    )
                    SystemStatusRow(
                        icon = Icons.Outlined.DeveloperMode,
                        title = "Android ${compat?.androidVersionRelease ?: "13"} Freeform Support",
                        statusText = when {
                            compat?.isFreeformCapable == true -> "Detected Active"
                            settings.developerFreeformConfirmedByUser -> "User-Confirmed (Tap to Open Dev Options)"
                            else -> "Tap to Open Developer Options"
                        },
                        isReady = compat?.isFreeformCapable == true || settings.developerFreeformConfirmedByUser,
                        onClick = onOpenDeveloperOptions,
                        testTag = "system_freeform_status",
                    )
                    SystemStatusRow(
                        icon = Icons.Outlined.Notifications,
                        title = "Service Notification (Android 13)",
                        statusText = if (compat?.hasNotificationPermission == true) "Allowed" else "Tap to Allow",
                        isReady = compat?.hasNotificationPermission == true,
                        onClick = onRequestNotificationPermission,
                        testTag = "system_notification_status",
                    )
                    SystemStatusRow(
                        icon = Icons.Outlined.BatterySaver,
                        title = "Battery Optimization",
                        statusText = if (compat?.isBatteryOptimizationIgnored == true) "Unrestricted" else "Standard (Tap to Adjust)",
                        isReady = compat?.isBatteryOptimizationIgnored == true,
                        onClick = onOpenBatterySettings,
                        testTag = "system_battery_status",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Accessibility Service: Not Required",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            text = "Floating Ken uses standard Android Overlay + ActivityOptions bounds without requesting Accessibility permission, protecting your privacy and minimizing battery drain on Infinix XOS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, ColorTokens.SubtleBorder),
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            content()
        }
    }
}

@Composable
private fun SwitchSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Composable
private fun <T> ChipSelectorRow(
    icon: ImageVector,
    title: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onSelect(option) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = labelOf(option),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun SliderSettingRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.secondary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
        )
    }
}

@Composable
private fun SystemStatusRow(
    icon: ImageVector,
    title: String,
    statusText: String,
    isReady: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (isReady) ColorTokens.ReadyEmerald else ColorTokens.WarningGold,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isReady) ColorTokens.ReadyEmerald else ColorTokens.WarningGold,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
