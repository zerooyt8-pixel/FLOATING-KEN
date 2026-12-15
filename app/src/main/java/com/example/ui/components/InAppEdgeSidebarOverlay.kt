package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppFloatingCompatibility
import com.example.data.FloatingKenSettings
import com.example.data.InstalledAppInfo
import com.example.data.SidebarEdge
import com.example.data.SidebarStyle
import com.example.ui.theme.ColorTokens
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InAppEdgeSidebarOverlay(
    isOpen: Boolean,
    showEdgeHandle: Boolean,
    settings: FloatingKenSettings,
    pinnedApps: List<InstalledAppInfo>,
    getAppIcon: (String) -> android.graphics.Bitmap?,
    onOpenSidebar: () -> Unit,
    onCloseSidebar: () -> Unit,
    onManageApps: () -> Unit,
    onLaunchApp: (InstalledAppInfo) -> Unit,
    onUnpinApp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val sensitivityPx = with(density) { settings.gestureSensitivityDp.dp.toPx() }
    val animDuration = settings.animationSpeed.durationMs
    var contextMenuApp by remember(isOpen) { mutableStateOf<InstalledAppInfo?>(null) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val availableHeightPx = with(density) { maxHeight.toPx() }
        val handleHeightPx = with(density) { settings.handleSize.heightDp.dp.toPx() }
        val handleTopOffsetPx = ((availableHeightPx - handleHeightPx) * settings.handleVerticalBias)
            .roundToInt()
            .coerceAtLeast(0)

        if (showEdgeHandle && settings.showHandle && !isOpen) {
            var accumulatedDragX by remember(settings.sidebarEdge) { mutableFloatStateOf(0f) }
            val isLeft = settings.sidebarEdge == SidebarEdge.LEFT

            Box(
                modifier = Modifier
                    .align(if (isLeft) Alignment.TopStart else Alignment.TopEnd)
                    .offset { IntOffset(0, handleTopOffsetPx) }
                    .size(
                        width = settings.handleSize.widthDp.dp,
                        height = settings.handleSize.heightDp.dp,
                    )
                    .systemGestureExclusion()
                    .pointerInput(settings.sidebarEdge, sensitivityPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { accumulatedDragX = 0f },
                            onDragCancel = { accumulatedDragX = 0f },
                            onDragEnd = { accumulatedDragX = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                accumulatedDragX += dragAmount
                                val inward = if (isLeft) accumulatedDragX else -accumulatedDragX
                                if (inward >= sensitivityPx) {
                                    accumulatedDragX = 0f
                                    onOpenSidebar()
                                }
                            },
                        )
                    }
                    .testTag("in_app_edge_handle"),
                contentAlignment = if (isLeft) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = if (isLeft) 2.dp else 0.dp, end = if (isLeft) 0.dp else 2.dp)
                        .width(4.dp)
                        .height((settings.handleSize.heightDp * 0.90f).dp)
                        .alpha(settings.handleOpacity)
                        .clip(CircleShape)
                        .background(Color(0xDDFFFFFF))
                        .border(0.5.dp, Color(0x33000000), CircleShape),
                )
            }
        }

        AnimatedVisibility(
            visible = isOpen,
            enter = fadeIn(tween(animDuration)),
            exit = fadeOut(tween(animDuration)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99060403))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onCloseSidebar,
                    )
                    .testTag("sidebar_scrim"),
            )
        }

        val isLeft = settings.sidebarEdge == SidebarEdge.LEFT
        AnimatedVisibility(
            visible = isOpen,
            modifier = Modifier
                .align(if (isLeft) Alignment.CenterStart else Alignment.CenterEnd)
                .safeDrawingPadding(),
            enter = slideInHorizontally(
                animationSpec = tween(animDuration),
                initialOffsetX = { fullWidth -> if (isLeft) -fullWidth else fullWidth },
            ),
            exit = slideOutHorizontally(
                animationSpec = tween(animDuration),
                targetOffsetX = { fullWidth -> if (isLeft) -fullWidth else fullWidth },
            ),
        ) {
            val isGrid = settings.sidebarStyle == SidebarStyle.MODERN_GLASS && pinnedApps.isNotEmpty()
            val panelWidth = if (isGrid) 220.dp else 268.dp
            val panelShape = if (isLeft) {
                RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
            } else {
                RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
            }

            var closeDragX by remember(settings.sidebarEdge) { mutableFloatStateOf(0f) }

            Surface(
                modifier = Modifier
                    .width(panelWidth)
                    .heightIn(min = 260.dp, max = 560.dp)
                    .pointerInput(settings.sidebarEdge, sensitivityPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { closeDragX = 0f },
                            onDragCancel = { closeDragX = 0f },
                            onDragEnd = { closeDragX = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                closeDragX += dragAmount
                                val outward = if (isLeft) -closeDragX else closeDragX
                                if (outward >= sensitivityPx) {
                                    closeDragX = 0f
                                    onCloseSidebar()
                                }
                            },
                        )
                    }
                    .testTag("sidebar_panel"),
                shape = panelShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, ColorTokens.CopperBorderBright),
                tonalElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.sidebar_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        IconButton(
                            onClick = onCloseSidebar,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .testTag("sidebar_close_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close sidebar",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = ColorTokens.SubtleBorder)

                    val selectedMenuApp = contextMenuApp
                    if (selectedMenuApp != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, ColorTokens.CopperBorderBright, RoundedCornerShape(16.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = selectedMenuApp.appName.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                onClick = {
                                    contextMenuApp = null
                                    if (settings.autoCloseSidebar) onCloseSidebar()
                                    onLaunchApp(selectedMenuApp)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Freeform window", color = MaterialTheme.colorScheme.secondary)
                            }
                            TextButton(
                                onClick = {
                                    contextMenuApp = null
                                    onUnpinApp(selectedMenuApp.packageName)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Unpin", color = MaterialTheme.colorScheme.onSurface)
                            }
                            TextButton(
                                onClick = { contextMenuApp = null },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Back", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else if (pinnedApps.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp, horizontal = 8.dp)
                                .testTag("sidebar_empty_state"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(1.dp, ColorTokens.SubtleBorder, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PushPin,
                                    contentDescription = stringResource(R.string.sidebar_empty_title),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.sidebar_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.sidebar_empty_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(20.dp))
                            Button(
                                onClick = {
                                    onCloseSidebar()
                                    onManageApps()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("sidebar_manage_apps_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GridView,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.manage_apps),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    } else if (isGrid) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                                .testTag("sidebar_pinned_list"),
                            contentPadding = PaddingValues(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(pinnedApps, key = { it.packageName }) { app ->
                                val bmp = getAppIcon(app.packageName)
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, ColorTokens.SubtleBorder, RoundedCornerShape(16.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (settings.autoCloseSidebar) onCloseSidebar()
                                                onLaunchApp(app)
                                            },
                                            onLongClick = { contextMenuApp = app },
                                        )
                                        .padding(horizontal = 6.dp, vertical = 10.dp)
                                        .testTag("sidebar_pinned_item_${app.packageName}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = app.appName,
                                            modifier = Modifier.size(40.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Apps,
                                            contentDescription = app.appName,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(36.dp),
                                        )
                                    }
                                    Text(
                                        text = app.appName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        TextButton(
                            onClick = {
                                onCloseSidebar()
                                onManageApps()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sidebar_footer_manage_apps"),
                        ) {
                            Text(
                                text = stringResource(R.string.manage_apps),
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                                .testTag("sidebar_pinned_list"),
                            contentPadding = PaddingValues(vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(pinnedApps, key = { it.packageName }) { app ->
                                val bmp = getAppIcon(app.packageName)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, ColorTokens.SubtleBorder, RoundedCornerShape(16.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (settings.autoCloseSidebar) onCloseSidebar()
                                                onLaunchApp(app)
                                            },
                                            onLongClick = { contextMenuApp = app },
                                        )
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("sidebar_pinned_item_${app.packageName}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = app.appName,
                                            modifier = Modifier.size(36.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Apps,
                                            contentDescription = app.appName,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(32.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.appName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = when (app.compatibility) {
                                                AppFloatingCompatibility.FREEFORM_SUPPORTED -> "Freeform Ready"
                                                AppFloatingCompatibility.RESIZEABLE_DEVICE_LIMITED -> "Resizeable"
                                                AppFloatingCompatibility.UNRESIZEABLE -> "Standard Only"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = when (app.compatibility) {
                                                AppFloatingCompatibility.FREEFORM_SUPPORTED -> ColorTokens.ReadyEmerald
                                                AppFloatingCompatibility.RESIZEABLE_DEVICE_LIMITED -> ColorTokens.WarningGold
                                                AppFloatingCompatibility.UNRESIZEABLE -> MaterialTheme.colorScheme.error
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        TextButton(
                            onClick = {
                                onCloseSidebar()
                                onManageApps()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sidebar_footer_manage_apps"),
                        ) {
                            Text(
                                text = stringResource(R.string.manage_apps),
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
            }
        }
    }
}
