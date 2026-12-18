package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.data.FloatingKenSettings
import com.example.data.SidebarEdge
import com.example.data.WindowSizePreset
import com.example.floating.FloatingWindowGeometry
import com.example.floating.FloatingWindowLauncher
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * True TYPE_APPLICATION_OVERLAY Black Chrome Floating Window host.
 * Stays pinned above ALL apps and the Home screen on Infinix Smart 8 (Android 13),
 * supports drag-to-move, drag-to-resize, S/M/L presets, minimize (-) to edge pill,
 * and instant permanent close (X) with zero blinking or auto-reopen.
 */
class StayOnTopWindowHost(
    private val context: Context,
    private val windowManager: WindowManager,
    private val overlayWindowType: Int,
    private val onBoundsCommitted: (bounds: Rect, markCustomSize: Boolean) -> Unit,
    private val onPresetSelected: (WindowSizePreset, Rect) -> Unit,
    private val onUrlChanged: (String) -> Unit,
    private val onMinimizedChanged: (Boolean) -> Unit,
    private val onClosed: () -> Unit,
) {
    private var rootView: FrameLayout? = null
    private var rootParams: WindowManager.LayoutParams? = null
    private var miniBubbleView: LinearLayout? = null
    private var miniBubbleParams: WindowManager.LayoutParams? = null

    private var titleView: TextView? = null
    private var sizePresetBtn: TextView? = null
    private var maximizeBtn: ImageView? = null
    private var bodyContainer: FrameLayout? = null
    private var activeWebView: WebView? = null
    private var focusedTargetView: View? = null

    private var currentMode: FloatingToolMode = FloatingToolMode.BROWSER
    private var currentTitle: String = FloatingToolMode.BROWSER.title
    private var currentSettings: FloatingKenSettings = FloatingKenSettings()
    private var currentBounds: Rect = Rect()
    private var preMaximizeBounds: Rect? = null
    private var isMaximized: Boolean = false
    private var isMinimized: Boolean = false
    private var isKeyboardFocusable: Boolean = false

    val isShowing: Boolean
        get() = rootView != null || miniBubbleView != null

    fun open(
        mode: FloatingToolMode,
        settings: FloatingKenSettings,
        customTitle: String? = null,
        initialUrl: String = settings.activeFloatingUrl,
        startMinimized: Boolean = false,
    ) {
        currentSettings = settings
        currentMode = mode
        currentTitle = customTitle?.takeIf { it.isNotBlank() } ?: mode.title

        if (rootView != null) {
            // Update content cleanly without losing existing window position & size
            applySettings(settings, allowResizeFromSettings = false)
            if (isMinimized) {
                restoreFromMinimized()
            }
            attachToolContent(mode, initialUrl)
            titleView?.text = currentTitle
            return
        }

        val initialBounds = FloatingWindowLauncher.computeTargetBounds(context, settings)
        currentBounds = Rect(initialBounds)
        preMaximizeBounds = null
        isMaximized = false
        isMinimized = false
        isKeyboardFocusable = false

        buildWindowShell(settings, initialBounds)
        attachToolContent(mode, initialUrl)

        val shell = rootView ?: return
        val params = rootParams ?: return
        val added = runCatching {
            windowManager.addView(shell, params)
            true
        }.getOrDefault(false)

        if (!added) {
            cleanupViewsOnly()
            return
        }

        if (startMinimized) {
            minimizeToBubble()
        }
    }

    fun applySettings(settings: FloatingKenSettings, allowResizeFromSettings: Boolean = true) {
        val prevSettings = currentSettings
        currentSettings = settings
        val root = rootView ?: return
        val params = rootParams ?: return

        root.alpha = settings.windowOpacity.coerceIn(0.45f, 1.0f)
        updateSizePresetBadge(settings.defaultWindowSize)

        val presetChanged = prevSettings.defaultWindowSize != settings.defaultWindowSize
        val savedSizeChanged = prevSettings.lastWindowWidthPx != settings.lastWindowWidthPx ||
            prevSettings.lastWindowHeightPx != settings.lastWindowHeightPx

        if (allowResizeFromSettings && !isMaximized && (presetChanged || savedSizeChanged)) {
            val targetBounds = FloatingWindowLauncher.computeTargetBounds(context, settings)
            // Keep current dragged (left, top) if window is open unless position mode isn't REMEMBER_LAST
            val keepLeft = if (currentBounds.width() > 0 && settings.lastWindowLeftPx >= 0) {
                currentBounds.left
            } else {
                targetBounds.left
            }
            val keepTop = if (currentBounds.height() > 0 && settings.lastWindowTopPx >= 0) {
                currentBounds.top
            } else {
                targetBounds.top
            }
            val resized = clampBounds(
                Rect(
                    keepLeft,
                    keepTop,
                    keepLeft + targetBounds.width(),
                    keepTop + targetBounds.height(),
                ),
            )
            currentBounds = resized
            params.x = resized.left
            params.y = resized.top
            params.width = resized.width()
            params.height = resized.height()
            if (root.parent != null) {
                runCatching { windowManager.updateViewLayout(root, params) }
            }
        }
    }

    fun close() {
        releaseKeyboardFocus()
        cleanupViewsOnly()
        onClosed()
    }

    fun destroyWithoutCallback() {
        releaseKeyboardFocus()
        cleanupViewsOnly()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildWindowShell(settings: FloatingKenSettings, initialBounds: Rect) {
        val cornerRadiusPx = dp(18).toFloat()

        val root = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK &&
                    event.action == KeyEvent.ACTION_UP &&
                    isKeyboardFocusable
                ) {
                    val web = activeWebView
                    if (currentMode == FloatingToolMode.BROWSER && web != null && web.canGoBack()) {
                        web.goBack()
                    } else {
                        releaseKeyboardFocus()
                    }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            alpha = settings.windowOpacity.coerceIn(0.45f, 1.0f)
            background = createWindowFrameDrawable(cornerRadiusPx)
            elevation = dp(16).toFloat()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                outlineAmbientShadowColor = Color.parseColor("#88D8E2F0")
                outlineSpotShadowColor = Color.parseColor("#CCFFFFFF")
            }
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && isKeyboardFocusable) {
                    releaseKeyboardFocus()
                }
                false
            }
        }

        val layoutColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }

        // Top Black Chrome Header Bar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(8), dp(6))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#FF212630"),
                    Color.parseColor("#FF141820"),
                ),
            ).apply {
                cornerRadii = floatArrayOf(
                    cornerRadiusPx, cornerRadiusPx,
                    cornerRadiusPx, cornerRadiusPx,
                    0f, 0f,
                    0f, 0f,
                )
            }
        }

        val titleTv = TextView(context).apply {
            text = currentTitle
            setTextColor(Color.WHITE)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = titleTv

        val dragPill = View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(Color.parseColor("#FF8E9BB0"))
            }
        }

        val sizeBtn = TextView(context).apply {
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFE2E8F0"))
            gravity = Gravity.CENTER
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = createHeaderBtnDrawable()
            setOnClickListener {
                releaseKeyboardFocus()
                cycleWindowSizePreset()
            }
        }
        sizePresetBtn = sizeBtn
        updateSizePresetBadge(settings.defaultWindowSize)

        fun headerIconBtn(drawableRes: Int, desc: String, onClick: () -> Unit): ImageView {
            return ImageView(context).apply {
                setImageResource(drawableRes)
                setColorFilter(Color.WHITE)
                contentDescription = desc
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = createHeaderBtnDrawable()
                setOnClickListener { onClick() }
            }
        }

        val minBtn = headerIconBtn(R.drawable.ic_fk_win_minimize, "Minimize window") {
            releaseKeyboardFocus()
            minimizeToBubble()
        }
        val maxBtn = headerIconBtn(R.drawable.ic_fk_win_maximize, "Maximize or restore") {
            releaseKeyboardFocus()
            toggleMaximize()
        }
        maximizeBtn = maxBtn

        val closeBtn = headerIconBtn(R.drawable.ic_fk_win_close, "Close window") {
            close()
        }

        header.addView(titleTv)
        header.addView(
            dragPill,
            LinearLayout.LayoutParams(dp(34), dp(4)).apply {
                leftMargin = dp(4)
                rightMargin = dp(8)
            },
        )
        header.addView(
            sizeBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(26),
            ).apply { rightMargin = dp(4) },
        )
        header.addView(minBtn, LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(4) })
        header.addView(maxBtn, LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(4) })
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(26), dp(26)))

        val divider = View(context).apply {
            setBackgroundColor(Color.parseColor("#FF333B4A"))
        }

        val bodyFrame = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#FF0F1319"))
            clipChildren = true
            clipToPadding = true
        }
        bodyContainer = bodyFrame

        layoutColumn.addView(
            header,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        layoutColumn.addView(
            divider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)),
        )
        layoutColumn.addView(
            bodyFrame,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )

        root.addView(layoutColumn)

        // Bottom-right resize grip overlay
        val resizeHandle = ImageView(context).apply {
            setImageResource(R.drawable.ic_fk_resize_corner)
            setColorFilter(Color.parseColor("#FFD2DBE8"))
            contentDescription = "Drag to resize floating window"
            setPadding(dp(8), dp(8), dp(5), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#AA131720"))
            }
        }
        root.addView(
            resizeHandle,
            FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END),
        )

        val params = WindowManager.LayoutParams(
            initialBounds.width(),
            initialBounds.height(),
            overlayWindowType,
            passiveFlags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialBounds.left
            y = initialBounds.top
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }

        wireHeaderMoveGesture(header, root, params)
        wireCornerResizeGesture(resizeHandle, root, params)

        rootView = root
        rootParams = params
    }

    private fun attachToolContent(mode: FloatingToolMode, initialUrl: String) {
        val body = bodyContainer ?: return
        destroyWebViewSafely()
        body.removeAllViews()

        when (mode) {
            FloatingToolMode.BROWSER -> {
                val views = StayOnTopToolContentBuilder.buildBrowserView(
                    context = context,
                    initialUrl = initialUrl,
                    onRequestKeyboardFocus = { target, showIme -> requestKeyboardFocus(target, showIme) },
                    onReleaseKeyboardFocus = { releaseKeyboardFocus() },
                    onUrlChanged = onUrlChanged,
                )
                activeWebView = views.webView
                body.addView(views.root)
            }
            FloatingToolMode.NOTES -> {
                val notesView = StayOnTopToolContentBuilder.buildNotesView(
                    context = context,
                    onRequestKeyboardFocus = { target, showIme -> requestKeyboardFocus(target, showIme) },
                    onReleaseKeyboardFocus = { releaseKeyboardFocus() },
                )
                body.addView(notesView)
            }
            FloatingToolMode.CALCULATOR -> {
                val calcView = StayOnTopToolContentBuilder.buildCalculatorView(context)
                body.addView(calcView)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun wireHeaderMoveGesture(
        header: View,
        root: FrameLayout,
        params: WindowManager.LayoutParams,
    ) {
        var downRawX = 0f
        var downRawY = 0f
        var startBounds = Rect()
        var moved = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop

        header.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    releaseKeyboardFocus()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startBounds = Rect(currentBounds)
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).roundToInt()
                    val dy = (event.rawY - downRawY).roundToInt()
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) {
                        moved = true
                        if (isMaximized) {
                            isMaximized = false
                            maximizeBtn?.setImageResource(R.drawable.ic_fk_win_maximize)
                        }
                    }
                    if (moved) {
                        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(context)
                        val next = FloatingWindowGeometry.moveWindowBy(
                            startBounds = startBounds,
                            dx = dx,
                            dy = dy,
                            screenW = screenW,
                            screenH = screenH,
                            minTopPx = minTopMarginPx(screenH),
                            minBottomMarginPx = dp(12),
                            sideMarginPx = dp(4),
                            minWidthPx = minWidthPx(screenW),
                            minHeightPx = minHeightPx(screenH),
                        )
                        currentBounds = next
                        params.x = next.left
                        params.y = next.top
                        params.width = next.width()
                        params.height = next.height()
                        runCatching { windowManager.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved && !isMaximized) {
                        onBoundsCommitted(Rect(currentBounds), false)
                    }
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun wireCornerResizeGesture(
        resizeHandle: View,
        root: FrameLayout,
        params: WindowManager.LayoutParams,
    ) {
        var downRawX = 0f
        var downRawY = 0f
        var startBounds = Rect()
        var resized = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop

        resizeHandle.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    releaseKeyboardFocus()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startBounds = Rect(currentBounds)
                    resized = false
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).roundToInt()
                    val dy = (event.rawY - downRawY).roundToInt()
                    if (!resized && (abs(dx) > slop || abs(dy) > slop)) {
                        resized = true
                        isMaximized = false
                        maximizeBtn?.setImageResource(R.drawable.ic_fk_win_maximize)
                    }
                    if (resized) {
                        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(context)
                        val next = FloatingWindowGeometry.resizeWindowBy(
                            startBounds = startBounds,
                            dx = dx,
                            dy = dy,
                            screenW = screenW,
                            screenH = screenH,
                            minTopPx = minTopMarginPx(screenH),
                            minBottomMarginPx = dp(12),
                            sideMarginPx = dp(4),
                            minWidthPx = minWidthPx(screenW),
                            minHeightPx = minHeightPx(screenH),
                        )
                        currentBounds = next
                        params.x = next.left
                        params.y = next.top
                        params.width = next.width()
                        params.height = next.height()
                        runCatching { windowManager.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (resized) {
                        updateSizePresetBadge(WindowSizePreset.CUSTOM)
                        onBoundsCommitted(Rect(currentBounds), true)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun cycleWindowSizePreset() {
        val nextPreset = when (currentSettings.defaultWindowSize) {
            WindowSizePreset.COMPACT -> WindowSizePreset.MEDIUM
            WindowSizePreset.MEDIUM -> WindowSizePreset.LARGE
            WindowSizePreset.LARGE, WindowSizePreset.CUSTOM -> WindowSizePreset.COMPACT
        }
        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(context)
        val anchorCenterX = currentBounds.centerX()
        val anchorCenterY = currentBounds.centerY()
        val nextBounds = FloatingWindowGeometry.computePresetBounds(
            preset = nextPreset,
            anchorCenterX = anchorCenterX,
            anchorCenterY = anchorCenterY,
            screenW = screenW,
            screenH = screenH,
            minTopPx = minTopMarginPx(screenH),
            minBottomMarginPx = dp(12),
            sideMarginPx = dp(4),
            minWidthPx = minWidthPx(screenW),
            minHeightPx = minHeightPx(screenH),
        )
        isMaximized = false
        maximizeBtn?.setImageResource(R.drawable.ic_fk_win_maximize)
        currentBounds = nextBounds
        applyBoundsToRoot(nextBounds)
        updateSizePresetBadge(nextPreset)
        onPresetSelected(nextPreset, Rect(nextBounds))
    }

    private fun toggleMaximize() {
        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(context)
        if (!isMaximized) {
            preMaximizeBounds = Rect(currentBounds)
            val maxBounds = FloatingWindowGeometry.computeMaximizeBounds(
                screenW = screenW,
                screenH = screenH,
                minTopPx = minTopMarginPx(screenH),
                minBottomMarginPx = dp(24),
                sideMarginPx = dp(8),
                minWidthPx = minWidthPx(screenW),
                minHeightPx = minHeightPx(screenH),
            )
            currentBounds = maxBounds
            isMaximized = true
            maximizeBtn?.setImageResource(R.drawable.ic_fk_win_restore)
            applyBoundsToRoot(maxBounds)
        } else {
            val restored = clampBounds(preMaximizeBounds ?: currentBounds)
            currentBounds = restored
            isMaximized = false
            maximizeBtn?.setImageResource(R.drawable.ic_fk_win_maximize)
            applyBoundsToRoot(restored)
        }
    }

    private fun applyBoundsToRoot(bounds: Rect) {
        val root = rootView ?: return
        val params = rootParams ?: return
        params.x = bounds.left
        params.y = bounds.top
        params.width = bounds.width()
        params.height = bounds.height()
        if (root.parent != null) {
            runCatching { windowManager.updateViewLayout(root, params) }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun minimizeToBubble() {
        val root = rootView ?: return
        if (isMinimized) return
        isMinimized = true
        root.visibility = View.GONE
        onMinimizedChanged(true)

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = createWindowFrameDrawable(dp(20).toFloat())
            elevation = dp(12).toFloat()
        }
        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_fk_pin)
            setColorFilter(Color.WHITE)
            contentDescription = "Restore floating window"
        }
        val label = TextView(context).apply {
            text = when (currentMode) {
                FloatingToolMode.BROWSER -> "Web"
                FloatingToolMode.NOTES -> "Notes"
                FloatingToolMode.CALCULATOR -> "Calc"
            }
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), 0, dp(2), 0)
        }
        pill.addView(icon, LinearLayout.LayoutParams(dp(16), dp(16)))
        pill.addView(label)

        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(context)
        val snapLeft = currentSettings.sidebarEdge == SidebarEdge.LEFT
        val pillW = dp(86)
        val pillH = dp(38)
        val startX = if (snapLeft) dp(8) else (screenW - pillW - dp(8)).coerceAtLeast(dp(8))
        val startY = currentBounds.top.coerceIn(minTopMarginPx(screenH), (screenH - pillH - dp(24)).coerceAtLeast(dp(48)))

        val bubbleParams = WindowManager.LayoutParams(
            pillW,
            pillH,
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }

        var downX = 0f
        var downY = 0f
        var startBX = 0
        var startBY = 0
        var dragging = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop

        pill.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startBX = bubbleParams.x
                    startBY = bubbleParams.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).roundToInt()
                    val dy = (event.rawY - downY).roundToInt()
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val (curW, curH) = FloatingWindowLauncher.getDisplayDimensions(context)
                        bubbleParams.x = (startBX + dx).coerceIn(dp(4), (curW - pillW - dp(4)).coerceAtLeast(dp(4)))
                        bubbleParams.y = (startBY + dy).coerceIn(minTopMarginPx(curH), (curH - pillH - dp(20)).coerceAtLeast(dp(48)))
                        runCatching { windowManager.updateViewLayout(pill, bubbleParams) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        restoreFromMinimized()
                    } else {
                        val (curW, _) = FloatingWindowLauncher.getDisplayDimensions(context)
                        val snapToLeft = bubbleParams.x + (pillW / 2) < (curW / 2)
                        bubbleParams.x = if (snapToLeft) dp(8) else (curW - pillW - dp(8)).coerceAtLeast(dp(8))
                        runCatching { windowManager.updateViewLayout(pill, bubbleParams) }
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(pill, bubbleParams)
            miniBubbleView = pill
            miniBubbleParams = bubbleParams
        }
    }

    private fun restoreFromMinimized() {
        isMinimized = false
        miniBubbleView?.let { if (it.parent != null) runCatching { windowManager.removeView(it) } }
        miniBubbleView = null
        miniBubbleParams = null
        rootView?.visibility = View.VISIBLE
        onMinimizedChanged(false)
    }

    private fun requestKeyboardFocus(target: View, showIme: Boolean) {
        val root = rootView ?: return
        val params = rootParams ?: return
        focusedTargetView = target
        if (!isKeyboardFocusable) {
            isKeyboardFocusable = true
            params.flags = focusableFlags()
            if (root.parent != null) {
                runCatching { windowManager.updateViewLayout(root, params) }
            }
        }
        target.post {
            target.requestFocus()
            if (showIme) {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun releaseKeyboardFocus() {
        val root = rootView
        val params = rootParams
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val tokenView = focusedTargetView ?: root
        if (tokenView != null) {
            imm?.hideSoftInputFromWindow(tokenView.windowToken, 0)
            tokenView.clearFocus()
        }
        focusedTargetView = null
        if (isKeyboardFocusable && root != null && params != null) {
            isKeyboardFocusable = false
            params.flags = passiveFlags()
            if (root.parent != null) {
                runCatching { windowManager.updateViewLayout(root, params) }
            }
        }
    }

    private fun passiveFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun focusableFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

    private fun updateSizePresetBadge(preset: WindowSizePreset) {
        sizePresetBtn?.text = when (preset) {
            WindowSizePreset.COMPACT -> "S"
            WindowSizePreset.MEDIUM -> "M"
            WindowSizePreset.LARGE -> "L"
            WindowSizePreset.CUSTOM -> "Custom"
        }
    }

    private fun clampBounds(bounds: Rect): Rect {
        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(context)
        return FloatingWindowGeometry.clampWindowBounds(
            rect = bounds,
            screenW = screenW,
            screenH = screenH,
            minTopPx = minTopMarginPx(screenH),
            minBottomMarginPx = dp(12),
            sideMarginPx = dp(4),
            minWidthPx = minWidthPx(screenW),
            minHeightPx = minHeightPx(screenH),
        )
    }

    private fun minTopMarginPx(screenH: Int): Int =
        (screenH * 0.04f).roundToInt().coerceAtLeast(dp(24))

    private fun minWidthPx(screenW: Int): Int =
        (screenW * 0.36f).roundToInt().coerceAtLeast(dp(200))

    private fun minHeightPx(screenH: Int): Int =
        (screenH * 0.22f).roundToInt().coerceAtLeast(dp(220))

    private fun destroyWebViewSafely() {
        activeWebView?.let { web ->
            runCatching {
                web.stopLoading()
                web.loadUrl("about:blank")
                web.clearHistory()
                web.removeAllViews()
                web.destroy()
            }
        }
        activeWebView = null
    }

    private fun cleanupViewsOnly() {
        destroyWebViewSafely()
        miniBubbleView?.let { if (it.parent != null) runCatching { windowManager.removeView(it) } }
        miniBubbleView = null
        miniBubbleParams = null
        rootView?.let { if (it.parent != null) runCatching { windowManager.removeView(it) } }
        rootView = null
        rootParams = null
        bodyContainer = null
        titleView = null
        sizePresetBtn = null
        maximizeBtn = null
        isMaximized = false
        isMinimized = false
        isKeyboardFocusable = false
    }

    private fun createWindowFrameDrawable(cornerRadiusPx: Float): LayerDrawable {
        val outerGlow = GradientDrawable().apply {
            cornerRadius = cornerRadiusPx + dp(1)
            setColor(Color.TRANSPARENT)
            setStroke(dp(2), Color.parseColor("#54E2E8F0"))
        }
        val chromeBody = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#FA1B2029"),
                Color.parseColor("#FA0E1117"),
            ),
        ).apply {
            cornerRadius = cornerRadiusPx
            setStroke(dp(1).coerceAtLeast(2), Color.parseColor("#FF7A8598"))
        }
        return LayerDrawable(arrayOf(outerGlow, chromeBody)).apply {
            val inset = dp(1)
            setLayerInset(1, inset, inset, inset, inset)
        }
    }

    private fun createHeaderBtnDrawable(): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor("#FF242A36"))
            setStroke(1, Color.parseColor("#FF586375"))
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()
}
