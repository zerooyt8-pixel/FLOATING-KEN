package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.FloatingKenSettings
import com.example.data.InstalledAppInfo
import com.example.data.SidebarEdge
import kotlin.math.roundToInt

private val ChromeGradient = Brush.verticalGradient(
    colors = listOf(
        Color(0xF71C2028),
        Color(0xF711141A),
        Color(0xF708090C),
    ),
)
private val ChromeInkPrimary = Color(0xFFFFFFFF)
private val ChromeInkMuted = Color(0xFFB3BDCC)
private val ChromeBorderOuter = Color(0xFF707A8A)
private val ChromeBorderInner = Color(0x38FFFFFF)
private val ChromeDivider = Color(0xFF2D3440)
private val ChromeGlowColor = Color(0x66DCE6F5)
private val ChromeChipSurface = Color(0xFF1D222B)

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
                        .shadow(6.dp, CircleShape, ambientColor = ChromeGlowColor, spotColor = ChromeGlowColor)
                        .clip(CircleShape)
                        .background(Color(0xE8E2E8F0))
                        .border(0.75.dp, ChromeBorderOuter, CircleShape),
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
                    .background(Color(0x22000000))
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
                .safeDrawingPadding()
                .padding(horizontal = 10.dp),
            enter = slideInHorizontally(
                animationSpec = tween(animDuration),
                initialOffsetX = { fullWidth -> if (isLeft) -fullWidth else fullWidth },
            ),
            exit = slideOutHorizontally(
                animationSpec = tween(animDuration),
                targetOffsetX = { fullWidth -> if (isLeft) -fullWidth else fullWidth },
            ),
        ) {
            val isCompactRail = pinnedApps.isNotEmpty() && contextMenuApp == null
            val panelWidth = if (isCompactRail) 86.dp else 224.dp
            val panelShape = RoundedCornerShape(28.dp)
            var closeDragX by remember(settings.sidebarEdge) { mutableFloatStateOf(0f) }

            Box(
                modifier = Modifier
                    .width(panelWidth)
                    .heightIn(min = 180.dp, max = 560.dp)
                    .shadow(
                        elevation = 16.dp,
                        shape = panelShape,
                        ambientColor = ChromeGlowColor,
                        spotColor = ChromeGlowColor,
                    )
                    .clip(panelShape)
                    .background(ChromeGradient)
                    .border(1.5.dp, ChromeBorderOuter, panelShape)
                    .padding(1.dp)
                    .border(0.75.dp, ChromeBorderInner, RoundedCornerShape(27.dp))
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
            ) {
                val selectedMenuApp = contextMenuApp
                if (selectedMenuApp != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = selectedMenuApp.appName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = ChromeInkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        HorizontalDivider(color = ChromeDivider)
                        TextButton(
                            onClick = {
                                contextMenuApp = null
                                if (settings.autoCloseSidebar) onCloseSidebar()
                                onLaunchApp(selectedMenuApp)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Open Floating", color = ChromeInkPrimary, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = {
                                contextMenuApp = null
                                onUnpinApp(selectedMenuApp.packageName)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Unpin", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Medium)
                        }
                        TextButton(
                            onClick = { contextMenuApp = null },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Back", color = ChromeInkMuted)
                        }
                    }
                } else if (pinnedApps.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 18.dp)
                            .testTag("sidebar_empty_state"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(ChromeChipSurface)
                                .border(1.dp, ChromeBorderOuter, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = stringResource(R.string.sidebar_empty_title),
                                tint = ChromeInkPrimary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.sidebar_empty_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = ChromeInkPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.sidebar_empty_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = ChromeInkMuted,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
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
                                containerColor = ChromeChipSurface,
                                contentColor = ChromeInkPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GridView,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.manage_apps),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        IconButton(
                            onClick = onCloseSidebar,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(ChromeChipSurface)
                                .border(1.dp, ChromeBorderOuter, CircleShape)
                                .testTag("sidebar_close_button"),
                        ) {
                            Icon(
                                imageVector = if (isLeft) {
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight
                                } else {
                                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft
                                },
                                contentDescription = "Close sidebar",
                                tint = ChromeInkPrimary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                                .testTag("sidebar_pinned_list"),
                            contentPadding = PaddingValues(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            items(pinnedApps, key = { it.packageName }) { app ->
                                val bmp = getAppIcon(app.packageName)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (settings.autoCloseSidebar) onCloseSidebar()
                                                onLaunchApp(app)
                                            },
                                            onLongClick = { contextMenuApp = app },
                                        )
                                        .padding(horizontal = 4.dp, vertical = 5.dp)
                                        .testTag("sidebar_pinned_item_${app.packageName}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = app.appName,
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(12.dp)),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Apps,
                                            contentDescription = app.appName,
                                            tint = ChromeInkPrimary,
                                            modifier = Modifier.size(40.dp),
                                        )
                                    }
                                    Text(
                                        text = app.appName,
                                        fontSize = 11.sp,
                                        lineHeight = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = ChromeInkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        HorizontalDivider(
                            color = ChromeDivider,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                        Spacer(Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = {
                                    onCloseSidebar()
                                    onManageApps()
                                },
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .testTag("sidebar_footer_manage_apps"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.manage_apps),
                                    tint = ChromeInkPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                            IconButton(
                                onClick = onCloseSidebar,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .testTag("sidebar_close_button"),
                            ) {
                                Icon(
                                    imageVector = if (isLeft) {
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight
                                    } else {
                                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft
                                    },
                                    contentDescription = "Close sidebar",
                                    tint = ChromeInkPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
