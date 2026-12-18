package com.example.floating

import android.graphics.Rect
import com.example.data.WindowSizePreset
import kotlin.math.roundToInt

/**
 * Pure geometry calculations for Drag-to-Move, Drag-to-Resize, Maximize/Restore,
 * and screen-edge clamping of the White Chrome / Silver Floating Window.
 */
object FloatingWindowGeometry {

    fun clampWindowBounds(
        rect: Rect,
        screenW: Int,
        screenH: Int,
        minTopPx: Int,
        minBottomMarginPx: Int,
        sideMarginPx: Int,
        minWidthPx: Int,
        minHeightPx: Int,
    ): Rect {
        val safeW = screenW.coerceAtLeast(minWidthPx + sideMarginPx * 2)
        val safeH = screenH.coerceAtLeast(minTopPx + minBottomMarginPx + minHeightPx)

        val maxWidth = (safeW - sideMarginPx * 2).coerceAtLeast(minWidthPx)
        val maxHeight = (safeH - minTopPx - minBottomMarginPx).coerceAtLeast(minHeightPx)

        val width = rect.width().coerceIn(minWidthPx, maxWidth)
        val height = rect.height().coerceIn(minHeightPx, maxHeight)

        val maxLeft = (safeW - sideMarginPx - width).coerceAtLeast(sideMarginPx)
        val maxTop = (safeH - minBottomMarginPx - height).coerceAtLeast(minTopPx)

        val left = rect.left.coerceIn(sideMarginPx, maxLeft)
        val top = rect.top.coerceIn(minTopPx, maxTop)

        return Rect(left, top, left + width, top + height)
    }

    fun moveWindowBy(
        startBounds: Rect,
        dx: Int,
        dy: Int,
        screenW: Int,
        screenH: Int,
        minTopPx: Int,
        minBottomMarginPx: Int,
        sideMarginPx: Int,
        minWidthPx: Int,
        minHeightPx: Int,
    ): Rect {
        val width = startBounds.width().coerceAtLeast(minWidthPx)
        val height = startBounds.height().coerceAtLeast(minHeightPx)
        val moved = Rect(
            startBounds.left + dx,
            startBounds.top + dy,
            startBounds.left + dx + width,
            startBounds.top + dy + height,
        )
        return clampWindowBounds(
            rect = moved,
            screenW = screenW,
            screenH = screenH,
            minTopPx = minTopPx,
            minBottomMarginPx = minBottomMarginPx,
            sideMarginPx = sideMarginPx,
            minWidthPx = minWidthPx,
            minHeightPx = minHeightPx,
        )
    }

    fun resizeWindowBy(
        startBounds: Rect,
        dx: Int,
        dy: Int,
        screenW: Int,
        screenH: Int,
        minTopPx: Int,
        minBottomMarginPx: Int,
        sideMarginPx: Int,
        minWidthPx: Int,
        minHeightPx: Int,
    ): Rect {
        val maxAllowedW = (screenW - sideMarginPx - startBounds.left).coerceAtLeast(minWidthPx)
        val maxAllowedH = (screenH - minBottomMarginPx - startBounds.top).coerceAtLeast(minHeightPx)

        val newWidth = (startBounds.width() + dx).coerceIn(minWidthPx, maxAllowedW)
        val newHeight = (startBounds.height() + dy).coerceIn(minHeightPx, maxAllowedH)

        return clampWindowBounds(
            rect = Rect(
                startBounds.left,
                startBounds.top,
                startBounds.left + newWidth,
                startBounds.top + newHeight,
            ),
            screenW = screenW,
            screenH = screenH,
            minTopPx = minTopPx,
            minBottomMarginPx = minBottomMarginPx,
            sideMarginPx = sideMarginPx,
            minWidthPx = minWidthPx,
            minHeightPx = minHeightPx,
        )
    }

    fun computeMaximizeBounds(
        screenW: Int,
        screenH: Int,
        minTopPx: Int,
        minBottomMarginPx: Int,
        sideMarginPx: Int,
        minWidthPx: Int,
        minHeightPx: Int,
    ): Rect {
        val target = Rect(
            sideMarginPx,
            minTopPx,
            (screenW - sideMarginPx).coerceAtLeast(sideMarginPx + minWidthPx),
            (screenH - minBottomMarginPx).coerceAtLeast(minTopPx + minHeightPx),
        )
        return clampWindowBounds(
            rect = target,
            screenW = screenW,
            screenH = screenH,
            minTopPx = minTopPx,
            minBottomMarginPx = minBottomMarginPx,
            sideMarginPx = sideMarginPx,
            minWidthPx = minWidthPx,
            minHeightPx = minHeightPx,
        )
    }

    fun computePresetBounds(
        preset: WindowSizePreset,
        anchorCenterX: Int,
        anchorCenterY: Int,
        screenW: Int,
        screenH: Int,
        minTopPx: Int,
        minBottomMarginPx: Int,
        sideMarginPx: Int,
        minWidthPx: Int,
        minHeightPx: Int,
    ): Rect {
        val w = (screenW * preset.widthRatio).roundToInt().coerceAtLeast(minWidthPx)
        val h = (screenH * preset.heightRatio).roundToInt().coerceAtLeast(minHeightPx)
        val left = anchorCenterX - (w / 2)
        val top = anchorCenterY - (h / 2)
        return clampWindowBounds(
            rect = Rect(left, top, left + w, top + h),
            screenW = screenW,
            screenH = screenH,
            minTopPx = minTopPx,
            minBottomMarginPx = minBottomMarginPx,
            sideMarginPx = sideMarginPx,
            minWidthPx = minWidthPx,
            minHeightPx = minHeightPx,
        )
    }
}
