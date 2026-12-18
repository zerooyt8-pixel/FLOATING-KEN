package com.example.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.view.ViewCompat
import com.example.FloatingKenApp
import com.example.MainActivity
import com.example.R
import com.example.data.FloatingKenSettings
import com.example.data.InstalledAppInfo
import com.example.data.SidebarEdge
import com.example.floating.FloatingLaunchOutcome
import com.example.floating.FloatingWindowLauncher
import com.example.ui.overlay.CompatibilityPromptActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class FloatingSidebarService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var appInstance: FloatingKenApp

    private val overlayUiContext: Context by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                val defaultDisplay = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
                val displayCtx = if (defaultDisplay != null) createDisplayContext(defaultDisplay) else this
                val winCtx = displayCtx.createWindowContext(overlayWindowType, null)
                ContextThemeWrapper(winCtx, R.style.Theme_FloatingKen)
            }.getOrElse {
                ContextThemeWrapper(this, R.style.Theme_FloatingKen)
            }
        } else {
            ContextThemeWrapper(this, R.style.Theme_FloatingKen)
        }
    }

    private var edgeHandleView: View? = null
    private var edgeHandleParams: WindowManager.LayoutParams? = null

    private var sidebarRootView: FrameLayout? = null
    private var sidebarPanelView: LinearLayout? = null
    private var sidebarListContainer: LinearLayout? = null
    private var sidebarFooterContainer: LinearLayout? = null
    private var isSidebarOpen = false
    private var isHandleTemporarilyHidden = false
    private var stayOnTopHost: StayOnTopWindowHost? = null

    private var currentSettings: FloatingKenSettings = FloatingKenSettings()
    private var currentPinnedApps: List<InstalledAppInfo> = emptyList()

    private val overlayWindowType: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    override fun onCreate() {
        super.onCreate()
        appInstance = application as FloatingKenApp
        windowManager = (overlayUiContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
            ?: (getSystemService(Context.WINDOW_SERVICE) as WindowManager)

        createNotificationChannel()
        startForegroundSafely()
        stayOnTopHost = StayOnTopWindowHost(
            context = overlayUiContext,
            windowManager = windowManager,
            overlayWindowType = overlayWindowType,
            onBoundsCommitted = { bounds, markCustom ->
                serviceScope.launch {
                    appInstance.preferencesRepository.saveWindowBounds(
                        left = bounds.left,
                        top = bounds.top,
                        width = bounds.width(),
                        height = bounds.height(),
                        markCustomSize = markCustom,
                        ensureRememberPosition = true,
                    )
                }
            },
            onPresetSelected = { preset, bounds ->
                serviceScope.launch {
                    appInstance.preferencesRepository.updateDefaultWindowSize(preset)
                    appInstance.preferencesRepository.saveWindowBounds(
                        left = bounds.left,
                        top = bounds.top,
                        width = bounds.width(),
                        height = bounds.height(),
                        markCustomSize = false,
                        ensureRememberPosition = true,
                    )
                }
            },
            onUrlChanged = { url ->
                serviceScope.launch {
                    appInstance.preferencesRepository.updateActiveFloatingUrl(url)
                }
            },
            onMinimizedChanged = { minimized ->
                serviceScope.launch {
                    appInstance.preferencesRepository.updateActiveFloatingMinimized(minimized)
                }
            },
            onClosed = {
                serviceScope.launch {
                    appInstance.preferencesRepository.clearActiveFloatingSession()
                }
            },
        )

        serviceScope.launch {
            combine(
                appInstance.preferencesRepository.settingsFlow,
                appInstance.preferencesRepository.pinnedPackagesFlow,
                appInstance.installedAppsRepository.installedApps,
            ) { settings, pinnedPackages, installedApps ->
                val byPkg = installedApps.associateBy { it.packageName }
                val pinnedResolved = pinnedPackages.mapNotNull { byPkg[it] }
                Triple(settings, pinnedResolved, installedApps)
            }.collect { (settings, pinnedResolved, _) ->
                currentSettings = settings
                currentPinnedApps = pinnedResolved

                if (!Settings.canDrawOverlays(this@FloatingSidebarService)) {
                    removeAllOverlaysSafely()
                    appInstance.preferencesRepository.setFloatingEnabled(false)
                    stopSelf()
                    return@collect
                }

                if (!settings.floatingEnabled) {
                    removeAllOverlaysSafely()
                    stopSelf()
                    return@collect
                }

                syncEdgeHandleOverlay(settings)
                stayOnTopHost?.applySettings(settings)
                if (isSidebarOpen) {
                    populateSidebarApps()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                removeAllOverlaysSafely()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_HIDE_HANDLE -> {
                isHandleTemporarilyHidden = !isHandleTemporarilyHidden
                syncEdgeHandleOverlay(currentSettings)
                updateNotification()
            }
            ACTION_SHOW_SIDEBAR -> {
                if (Settings.canDrawOverlays(this)) {
                    openSidebar()
                }
            }
            ACTION_OPEN_FLOATING_TOOL -> {
                if (Settings.canDrawOverlays(this)) {
                    val modeName = intent.getStringExtra(EXTRA_TOOL_MODE) ?: FloatingToolMode.BROWSER.name
                    val mode = runCatching { FloatingToolMode.valueOf(modeName) }
                        .getOrDefault(FloatingToolMode.BROWSER)
                    val title = intent.getStringExtra(EXTRA_TOOL_TITLE)
                    val url = intent.getStringExtra(EXTRA_TOOL_URL) ?: currentSettings.activeFloatingUrl
                    openStayOnTopTool(mode, title, url)
                }
            }
            ACTION_CLOSE_FLOATING_TOOL -> {
                stayOnTopHost?.close()
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // MainActivity removed from Recents: keep edge handle active over other apps
        if (currentSettings.floatingEnabled && Settings.canDrawOverlays(this)) {
            startForegroundSafely()
            syncEdgeHandleOverlay(currentSettings)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        // Only tear down in-memory views here; DO NOT clear DataStore session so OS restarts restore it
        removeAllOverlaysSafely()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafely() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggleHideIntent = Intent(this, FloatingSidebarService::class.java).apply {
            action = ACTION_TOGGLE_HIDE_HANDLE
        }
        val pendingToggleHide = PendingIntent.getService(
            this,
            2,
            toggleHideIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openSidebarIntent = Intent(this, FloatingSidebarService::class.java).apply {
            action = ACTION_SHOW_SIDEBAR
        }
        val pendingSidebar = PendingIntent.getService(
            this,
            3,
            openSidebarIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, FloatingSidebarService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val pendingStop = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_fk_pin)
            .setContentTitle(
                if (isHandleTemporarilyHidden) "Floating Ken Handle Hidden"
                else getString(R.string.notif_service_title),
            )
            .setContentText(
                if (isHandleTemporarilyHidden) "Tap Show Handle or Open Panel anytime."
                else getString(R.string.notif_service_text),
            )
            .setContentIntent(pendingOpen)
            .addAction(R.drawable.ic_fk_apps, "Open Panel", pendingSidebar)
            .addAction(
                R.drawable.ic_fk_minimize,
                if (isHandleTemporarilyHidden) "Show Handle" else "Hide Handle",
                pendingToggleHide,
            )
            .addAction(R.drawable.ic_fk_close, "Turn Off", pendingStop)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun syncEdgeHandleOverlay(settings: FloatingKenSettings) {
        if (!Settings.canDrawOverlays(this) ||
            !settings.showHandle ||
            !settings.floatingEnabled ||
            isHandleTemporarilyHidden
        ) {
            removeEdgeHandle()
            return
        }

        val (_, screenH) = FloatingWindowLauncher.getDisplayDimensions(this)
        val handleWidthPx = dpToPx(settings.handleSize.widthDp)
        val handleHeightPx = dpToPx(settings.handleSize.heightDp)
        val targetY = ((screenH - handleHeightPx) * settings.handleVerticalBias).roundToInt()
            .coerceIn(dpToPx(48), (screenH - handleHeightPx - dpToPx(48)).coerceAtLeast(dpToPx(48)))
        val gravity = if (settings.sidebarEdge == SidebarEdge.LEFT) {
            Gravity.START or Gravity.TOP
        } else {
            Gravity.END or Gravity.TOP
        }

        val existing = edgeHandleView
        val existingParams = edgeHandleParams
        if (existing != null && existingParams != null) {
            existingParams.width = handleWidthPx
            existingParams.height = handleHeightPx
            existingParams.gravity = gravity
            existingParams.y = targetY
            existing.alpha = settings.handleOpacity
            styleEdgeHandleView(existing, settings)
            runCatching { windowManager.updateViewLayout(existing, existingParams) }
            updateEdgeGestureExclusion(existing, handleWidthPx, handleHeightPx)
            return
        }

        val container = FrameLayout(this).apply {
            alpha = settings.handleOpacity
            addOnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
                val w = (right - left).coerceAtLeast(1)
                val h = (bottom - top).coerceAtLeast(1)
                updateEdgeGestureExclusion(v, w, h)
            }
        }
        styleEdgeHandleView(container, settings)

        val params = WindowManager.LayoutParams(
            handleWidthPx,
            handleHeightPx,
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            x = 0
            y = targetY
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var initialY = 0
        var swipeTriggered = false
        var verticalRepositioning = false
        var downTimeMs = 0L

        container.setOnTouchListener { view, event ->
            val sensitivityPx = dpToPx(currentSettings.gestureSensitivityDp).toFloat()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    initialY = params.y
                    swipeTriggered = false
                    verticalRepositioning = false
                    downTimeMs = System.currentTimeMillis()
                    view.animate().alpha(0.95f).scaleX(1.35f).setDuration(80).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (swipeTriggered) return@setOnTouchListener true
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    val inwardDx = if (currentSettings.sidebarEdge == SidebarEdge.LEFT) dx else -dx
                    val elapsed = System.currentTimeMillis() - downTimeMs

                    if (!verticalRepositioning && inwardDx > sensitivityPx && abs(dx) >= abs(dy) * 0.75f) {
                        swipeTriggered = true
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        view.animate().alpha(currentSettings.handleOpacity).scaleX(1f).setDuration(100).start()
                        openSidebar()
                        return@setOnTouchListener true
                    } else if (elapsed > 320 && abs(dy) > touchSlop * 2.2f && abs(dy) > abs(dx) * 1.6f) {
                        verticalRepositioning = true
                    }

                    if (verticalRepositioning) {
                        val (_, curH) = FloatingWindowLauncher.getDisplayDimensions(this)
                        val maxY = (curH - params.height - dpToPx(32)).coerceAtLeast(dpToPx(32))
                        params.y = (initialY + dy.roundToInt()).coerceIn(dpToPx(32), maxY)
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().alpha(currentSettings.handleOpacity).scaleX(1f).setDuration(120).start()
                    if (verticalRepositioning) {
                        val (_, curH) = FloatingWindowLauncher.getDisplayDimensions(this)
                        val span = (curH - params.height).coerceAtLeast(1)
                        val newBias = (params.y.toFloat() / span.toFloat()).coerceIn(0.15f, 0.85f)
                        serviceScope.launch {
                            appInstance.preferencesRepository.updateHandleVerticalBias(newBias)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(container, params)
            edgeHandleView = container
            edgeHandleParams = params
            updateEdgeGestureExclusion(container, handleWidthPx, handleHeightPx)
        }
    }

    private fun updateEdgeGestureExclusion(view: View, widthPx: Int, heightPx: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ViewCompat.setSystemGestureExclusionRects(
                view,
                listOf(Rect(0, 0, widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1))),
            )
        }
    }

    private fun styleEdgeHandleView(view: View, settings: FloatingKenSettings) {
        if (view !is FrameLayout) return
        view.removeAllViews()
        view.setBackgroundColor(Color.TRANSPARENT)

        // Sleek silver-white metallic swipe line flush against the screen edge
        val lineWidthPx = dpToPx(4).coerceAtLeast(3)
        val lineHeightPx = dpToPx((settings.handleSize.heightDp * 0.90f).roundToInt())
        val lineView = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#E8EEF7"),
                    Color.parseColor("#B5C0D0"),
                    Color.parseColor("#E8EEF7"),
                ),
            ).apply {
                cornerRadius = dpToPx(6).toFloat()
                setStroke(1, Color.parseColor("#AA3A4250"))
            }
        }
        val lineGravity = if (settings.sidebarEdge == SidebarEdge.LEFT) {
            Gravity.START or Gravity.CENTER_VERTICAL
        } else {
            Gravity.END or Gravity.CENTER_VERTICAL
        }
        val lp = FrameLayout.LayoutParams(lineWidthPx, lineHeightPx, lineGravity).apply {
            val edgeMargin = dpToPx(2)
            if (settings.sidebarEdge == SidebarEdge.LEFT) {
                leftMargin = edgeMargin
            } else {
                rightMargin = edgeMargin
            }
        }
        view.addView(lineView, lp)
    }

    /**
     * Black Chrome / Dark Silver compact Edge Panel matching user's reference layout.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun openSidebar() {
        if (isSidebarOpen || !Settings.canDrawOverlays(this)) return
        isSidebarOpen = true

        val settings = currentSettings
        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(this)
        val panelWidthPx = if (currentPinnedApps.isNotEmpty()) {
            dpToPx(86)
        } else {
            dpToPx(240).coerceAtMost((screenW * 0.72f).roundToInt())
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#2A000000"))
            alpha = 0f
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = createBlackChromePanelDrawable(dpToPx(28).toFloat())
            setPadding(dpToPx(6), dpToPx(12), dpToPx(6), dpToPx(10))
            applySilverGlowShadow(this, dpToPx(14).toFloat())
        }

        val contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val maxScrollHeightPx = (screenH * 0.58f).roundToInt().coerceAtLeast(dpToPx(220))
        val scrollView = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val cappedHeightSpec = MeasureSpec.makeMeasureSpec(maxScrollHeightPx, MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, cappedHeightSpec)
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(contentContainer)
        }
        panel.addView(
            scrollView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        val footerContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        panel.addView(footerContainer)

        val panelGravity = if (settings.sidebarEdge == SidebarEdge.LEFT) {
            Gravity.START or Gravity.CENTER_VERTICAL
        } else {
            Gravity.END or Gravity.CENTER_VERTICAL
        }
        val edgeInset = dpToPx(10)
        val panelLayoutParams = FrameLayout.LayoutParams(
            panelWidthPx,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            panelGravity,
        ).apply {
            topMargin = dpToPx(36)
            bottomMargin = dpToPx(36)
            if (settings.sidebarEdge == SidebarEdge.LEFT) {
                leftMargin = edgeInset
            } else {
                rightMargin = edgeInset
            }
        }
        root.addView(panel, panelLayoutParams)

        root.setOnClickListener { closeSidebar() }
        panel.setOnClickListener { /* Consume clicks inside panel */ }

        var swipeStartX = 0f
        var swipeStartY = 0f
        panel.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    swipeStartX = ev.rawX
                    swipeStartY = ev.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - swipeStartX
                    val dy = ev.rawY - swipeStartY
                    val outwardDx = if (currentSettings.sidebarEdge == SidebarEdge.LEFT) -dx else dx
                    if (outwardDx > dpToPx(currentSettings.gestureSensitivityDp) && abs(dx) > abs(dy) * 1.2f) {
                        closeSidebar()
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }

        val rootParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        )

        sidebarRootView = root
        sidebarPanelView = panel
        sidebarListContainer = contentContainer
        sidebarFooterContainer = footerContainer

        populateSidebarApps()

        val startOffset = if (settings.sidebarEdge == SidebarEdge.LEFT) {
            -(panelWidthPx + edgeInset).toFloat()
        } else {
            (panelWidthPx + edgeInset).toFloat()
        }
        panel.translationX = startOffset

        runCatching {
            windowManager.addView(root, rootParams)
            val animDuration = settings.animationSpeed.durationMs.toLong()
            root.animate().alpha(1f).setDuration(animDuration).start()
            panel.animate()
                .translationX(0f)
                .setDuration(animDuration)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }.onFailure {
            sidebarRootView = null
            sidebarPanelView = null
            sidebarListContainer = null
            sidebarFooterContainer = null
            isSidebarOpen = false
        }
    }

    private fun updateSidebarPanelWidth(targetWidthDp: Int) {
        val root = sidebarRootView ?: return
        val panel = sidebarPanelView ?: return
        val (screenW, _) = FloatingWindowLauncher.getDisplayDimensions(this)
        val lp = panel.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.width = dpToPx(targetWidthDp).coerceAtMost((screenW * 0.72f).roundToInt())
        panel.layoutParams = lp
        runCatching { root.requestLayout() }
    }

    private fun populateSidebarApps() {
        val container = sidebarListContainer ?: return
        val footer = sidebarFooterContainer ?: return
        container.removeAllViews()
        footer.removeAllViews()

        val pinned = currentPinnedApps
        if (pinned.isEmpty()) {
            updateSidebarPanelWidth(240)
            buildStayOnTopQuickRow(container, compactVertical = false)
            val emptyBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(14))
            }

            val iconCircle = FrameLayout(this).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(
                        Color.parseColor("#FF252A34"),
                        Color.parseColor("#FF14181F"),
                    ),
                ).apply {
                    shape = GradientDrawable.OVAL
                    setStroke(dpToPx(1).coerceAtLeast(2), Color.parseColor("#FF6E7889"))
                }
            }
            val pinImg = ImageView(this).apply {
                setImageResource(R.drawable.ic_fk_pin)
                setColorFilter(Color.WHITE)
                contentDescription = getString(R.string.sidebar_empty_title)
            }
            iconCircle.addView(
                pinImg,
                FrameLayout.LayoutParams(dpToPx(26), dpToPx(26), Gravity.CENTER),
            )
            emptyBox.addView(iconCircle, LinearLayout.LayoutParams(dpToPx(60), dpToPx(60)))

            val title = TextView(this).apply {
                text = getString(R.string.sidebar_empty_title)
                setTextColor(Color.WHITE)
                textSize = 15.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dpToPx(14), 0, dpToPx(4))
            }
            emptyBox.addView(title)

            val subtitle = TextView(this).apply {
                text = getString(R.string.sidebar_empty_desc)
                setTextColor(Color.parseColor("#FFB2BCCB"))
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(dpToPx(4), 0, dpToPx(4), dpToPx(16))
            }
            emptyBox.addView(subtitle)

            val manageBtn = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = createDarkChromeButtonDrawable(dpToPx(14).toFloat())
                setPadding(dpToPx(16), dpToPx(10), dpToPx(16), dpToPx(10))
                setOnClickListener {
                    closeSidebar()
                    openAppsManager()
                }
            }
            val appsIcon = ImageView(this).apply {
                setImageResource(R.drawable.ic_fk_add_chrome)
                setColorFilter(Color.WHITE)
                contentDescription = null
            }
            val btnLabel = TextView(this).apply {
                text = getString(R.string.manage_apps)
                setTextColor(Color.WHITE)
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dpToPx(8), 0, 0, 0)
            }
            manageBtn.addView(appsIcon, LinearLayout.LayoutParams(dpToPx(18), dpToPx(18)))
            manageBtn.addView(btnLabel)
            emptyBox.addView(manageBtn)

            container.addView(emptyBox)
            buildEdgePanelFooter(footer, includeManagePlus = false)
            return
        }

        updateSidebarPanelWidth(86)
        buildStayOnTopQuickRow(container, compactVertical = true)

        // Single-column clean vertical app icons + crisp white labels in Black Chrome rail
        for (app in pinned) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = GradientDrawable().apply {
                    cornerRadius = dpToPx(18).toFloat()
                    setColor(Color.TRANSPARENT)
                }
                setPadding(dpToPx(4), dpToPx(8), dpToPx(4), dpToPx(8))
                setOnClickListener { handleAppLaunchFromOverlay(app) }
                setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    showQuickActionMenuForApp(app)
                    true
                }
            }

            val iconBmp = appInstance.installedAppsRepository.getAppIconBitmap(app.packageName)
            val iconView = ImageView(this).apply {
                if (iconBmp != null) setImageBitmap(iconBmp) else setImageResource(R.drawable.ic_fk_apps)
                contentDescription = app.appName
            }
            val nameTv = TextView(this).apply {
                text = app.appName
                setTextColor(Color.WHITE)
                textSize = 11.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(dpToPx(2), dpToPx(5), dpToPx(2), 0)
            }

            item.addView(iconView, LinearLayout.LayoutParams(dpToPx(44), dpToPx(44)))
            item.addView(
                nameTv,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )

            container.addView(
                item,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = dpToPx(2)
                },
            )
        }

        buildEdgePanelFooter(footer, includeManagePlus = true)
    }

    private fun buildEdgePanelFooter(footer: LinearLayout, includeManagePlus: Boolean) {
        val divider = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF2E3542"))
        }
        footer.addView(
            divider,
            LinearLayout.LayoutParams(dpToPx(44), dpToPx(1)).apply {
                topMargin = dpToPx(4)
                bottomMargin = dpToPx(6)
            },
        )

        if (includeManagePlus) {
            val managePlusBtn = ImageView(this).apply {
                setImageResource(R.drawable.ic_fk_add_chrome)
                setColorFilter(Color.WHITE)
                contentDescription = getString(R.string.manage_apps)
                setPadding(dpToPx(10), dpToPx(8), dpToPx(10), dpToPx(8))
                background = createDarkChromeButtonDrawable(dpToPx(14).toFloat())
                setOnClickListener {
                    closeSidebar()
                    openAppsManager()
                }
            }
            footer.addView(
                managePlusBtn,
                LinearLayout.LayoutParams(dpToPx(48), dpToPx(34)).apply {
                    bottomMargin = dpToPx(4)
                },
            )
        }

        val collapseIconRes = if (currentSettings.sidebarEdge == SidebarEdge.LEFT) {
            R.drawable.ic_fk_chevron_right
        } else {
            R.drawable.ic_fk_chevron_left
        }
        val collapseBtn = ImageView(this).apply {
            setImageResource(collapseIconRes)
            setColorFilter(Color.WHITE)
            contentDescription = "Collapse edge panel"
            setPadding(dpToPx(10), dpToPx(8), dpToPx(10), dpToPx(8))
            setOnClickListener { closeSidebar() }
        }
        footer.addView(collapseBtn, LinearLayout.LayoutParams(dpToPx(48), dpToPx(40)))
    }

    private fun showQuickActionMenuForApp(app: InstalledAppInfo) {
        val container = sidebarListContainer ?: return
        val footer = sidebarFooterContainer ?: return
        container.removeAllViews()
        footer.removeAllViews()
        updateSidebarPanelWidth(226)

        val menuCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#FF20252E"),
                    Color.parseColor("#FF12151B"),
                ),
            ).apply {
                cornerRadius = dpToPx(20).toFloat()
                setStroke(dpToPx(1), Color.parseColor("#FF646E7E"))
            }
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
        }

        val header = TextView(this).apply {
            text = app.appName
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, dpToPx(8))
        }
        menuCard.addView(header)

        val sep = View(this).apply { setBackgroundColor(Color.parseColor("#FF2E3542")) }
        menuCard.addView(sep, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1)))

        fun addMenuItem(label: String, highlight: Boolean = false, onClick: () -> Unit) {
            val item = TextView(this).apply {
                text = label
                setTextColor(if (highlight) Color.WHITE else Color.parseColor("#FFC6CFD9"))
                textSize = 13.5f
                typeface = if (highlight) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setPadding(dpToPx(4), dpToPx(10), dpToPx(4), dpToPx(10))
                setOnClickListener { onClick() }
            }
            menuCard.addView(item)
        }

        addMenuItem("Open Floating Window", highlight = true) {
            removeSidebarImmediate()
            launchNativeFreeformApp(app)
        }
        addMenuItem("Open Fullscreen") {
            removeSidebarImmediate()
            FloatingWindowLauncher.launchNormalFullscreen(this, app)
        }
        addMenuItem("App Info") {
            closeSidebar()
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${app.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
        }
        addMenuItem("Unpin App") {
            serviceScope.launch {
                appInstance.preferencesRepository.unpinApp(app.packageName)
            }
        }
        addMenuItem("Back") {
            populateSidebarApps()
        }

        container.addView(menuCard)
        buildEdgePanelFooter(footer, includeManagePlus = false)
    }

    private fun openAppsManager() {
        val intent = Intent(this@FloatingSidebarService, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_START_TAB, MainActivity.TAB_APPS)
        }
        startActivity(intent)
    }

    private fun handleAppLaunchFromOverlay(app: InstalledAppInfo) {
        if (currentSettings.autoCloseSidebar) {
            removeSidebarImmediate()
        }
        launchNativeFreeformApp(app)
    }

    private fun openStayOnTopTool(
        mode: FloatingToolMode,
        customTitle: String? = null,
        url: String = currentSettings.activeFloatingUrl,
    ) {
        val host = stayOnTopHost ?: return
        val effectiveTitle = customTitle?.takeIf { it.isNotBlank() } ?: mode.title
        host.open(
            mode = mode,
            settings = currentSettings,
            customTitle = effectiveTitle,
            initialUrl = url,
            startMinimized = false,
        )
        serviceScope.launch {
            appInstance.preferencesRepository.saveActiveFloatingSession(
                packageName = "tool:${mode.name}",
                appName = effectiveTitle,
                url = url,
                minimized = false,
            )
        }
    }

    private fun buildStayOnTopQuickRow(container: LinearLayout, compactVertical: Boolean) {
        val sectionLabel = TextView(this).apply {
            text = if (compactVertical) "PIN TOP" else "Stay-On-Top (Infinix)"
            setTextColor(Color.parseColor("#FFB4C0D2"))
            textSize = if (compactVertical) 9.5f else 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dpToPx(2), 0, dpToPx(6))
        }
        container.addView(sectionLabel)

        val tools = listOf(
            Triple("Web", FloatingToolMode.BROWSER, R.drawable.ic_fk_web_refresh),
            Triple("Notes", FloatingToolMode.NOTES, R.drawable.ic_fk_pin),
            Triple("Calc", FloatingToolMode.CALCULATOR, R.drawable.ic_fk_apps),
        )

        val row = LinearLayout(this).apply {
            orientation = if (compactVertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dpToPx(2), 0, dpToPx(2), dpToPx(4))
        }

        tools.forEach { (label, mode, iconRes) ->
            val btn = LinearLayout(this).apply {
                orientation = if (compactVertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = createDarkChromeButtonDrawable(dpToPx(12).toFloat())
                setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6))
                setOnClickListener {
                    if (currentSettings.autoCloseSidebar) {
                        removeSidebarImmediate()
                    }
                    openStayOnTopTool(mode)
                }
            }
            val icon = ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(Color.WHITE)
                contentDescription = mode.title
            }
            val tv = TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                if (!compactVertical) setPadding(dpToPx(5), 0, 0, 0) else setPadding(0, dpToPx(3), 0, 0)
            }
            btn.addView(icon, LinearLayout.LayoutParams(dpToPx(16), dpToPx(16)))
            btn.addView(tv)

            val lp = if (compactVertical) {
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dpToPx(5)
                }
            } else {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = dpToPx(3)
                    rightMargin = dpToPx(3)
                }
            }
            row.addView(btn, lp)
        }
        container.addView(row)

        val divider = View(this).apply {
            setBackgroundColor(Color.parseColor("#FF2E3542"))
        }
        container.addView(
            divider,
            LinearLayout.LayoutParams(
                if (compactVertical) dpToPx(44) else LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(1),
            ).apply {
                topMargin = dpToPx(4)
                bottomMargin = dpToPx(6)
            },
        )
    }

    private fun launchNativeFreeformApp(app: InstalledAppInfo) {
        when (val outcome = FloatingWindowLauncher.launchApp(this, app, currentSettings)) {
            is FloatingLaunchOutcome.LaunchedInFloatingBounds -> Unit
            is FloatingLaunchOutcome.NeedsCompatibilityDecision -> {
                val promptIntent = CompatibilityPromptActivity.createIntent(
                    context = this,
                    app = outcome.app,
                    bounds = outcome.proposedBounds,
                    reason = outcome.reason,
                )
                startActivity(promptIntent)
            }
            is FloatingLaunchOutcome.LaunchedNormalFullscreen -> Unit
            is FloatingLaunchOutcome.Failed -> {
                Toast.makeText(this, outcome.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun closeSidebar() {
        val root = sidebarRootView ?: run {
            isSidebarOpen = false
            return
        }
        val panel = sidebarPanelView
        val offset = if (currentSettings.sidebarEdge == SidebarEdge.LEFT) {
            -(panel?.width ?: dpToPx(120)).toFloat() - dpToPx(16)
        } else {
            (panel?.width ?: dpToPx(120)).toFloat() + dpToPx(16)
        }
        val animDuration = currentSettings.animationSpeed.durationMs.toLong()
        root.animate().alpha(0f).setDuration(animDuration).start()
        if (panel != null) {
            panel.animate()
                .translationX(offset)
                .setDuration(animDuration)
                .withEndAction { removeSidebarImmediate() }
                .start()
        } else {
            removeSidebarImmediate()
        }
    }

    private fun removeSidebarImmediate() {
        sidebarRootView?.let { runCatching { windowManager.removeView(it) } }
        sidebarRootView = null
        sidebarPanelView = null
        sidebarListContainer = null
        sidebarFooterContainer = null
        isSidebarOpen = false
    }



    private fun createBlackChromePanelDrawable(cornerRadiusPx: Float): LayerDrawable {
        val outerGlow = GradientDrawable().apply {
            cornerRadius = cornerRadiusPx + dpToPx(1)
            setColor(Color.TRANSPARENT)
            setStroke(dpToPx(2), Color.parseColor("#4CE2E8F0"))
        }
        val chromeBody = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#F71C2028"),
                Color.parseColor("#F711141A"),
                Color.parseColor("#F708090C"),
            ),
        ).apply {
            cornerRadius = cornerRadiusPx
            setStroke(dpToPx(1).coerceAtLeast(2), Color.parseColor("#FF6E7889"))
        }
        val innerRim = GradientDrawable().apply {
            cornerRadius = (cornerRadiusPx - dpToPx(1)).coerceAtLeast(0f)
            setColor(Color.TRANSPARENT)
            setStroke(1, Color.parseColor("#38FFFFFF"))
        }
        return LayerDrawable(arrayOf(outerGlow, chromeBody, innerRim)).apply {
            val inset1 = dpToPx(1)
            setLayerInset(1, inset1, inset1, inset1, inset1)
            setLayerInset(2, inset1 * 2, inset1 * 2, inset1 * 2, inset1 * 2)
        }
    }

    private fun createDarkChromeButtonDrawable(cornerRadiusPx: Float): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor("#FF2B313D"),
                Color.parseColor("#FF181C24"),
            ),
        ).apply {
            cornerRadius = cornerRadiusPx
            setStroke(dpToPx(1).coerceAtLeast(1), Color.parseColor("#FF646E7E"))
        }
    }

    private fun applySilverGlowShadow(view: View, elevationPx: Float) {
        view.elevation = elevationPx
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.outlineAmbientShadowColor = Color.parseColor("#88D8E2F0")
            view.outlineSpotShadowColor = Color.parseColor("#CCFFFFFF")
        }
    }

    private fun removeEdgeHandle() {
        edgeHandleView?.let { runCatching { windowManager.removeView(it) } }
        edgeHandleView = null
        edgeHandleParams = null
    }

    private fun removeAllOverlaysSafely() {
        stayOnTopHost?.destroyWithoutCallback()
        removeEdgeHandle()
        removeSidebarImmediate()
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val CHANNEL_ID = "floating_ken_overlay"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_START_OR_SYNC = "com.example.floatingken.START_SYNC"
        const val ACTION_STOP_SERVICE = "com.example.floatingken.STOP"
        const val ACTION_SHOW_SIDEBAR = "com.example.floatingken.SHOW_SIDEBAR"
        const val ACTION_TOGGLE_HIDE_HANDLE = "com.example.floatingken.TOGGLE_HIDE_HANDLE"
        const val ACTION_OPEN_FLOATING_TOOL = "com.example.floatingken.OPEN_FLOATING_TOOL"
        const val ACTION_CLOSE_FLOATING_TOOL = "com.example.floatingken.CLOSE_FLOATING_TOOL"

        const val EXTRA_TOOL_MODE = "extra_tool_mode"
        const val EXTRA_TOOL_TITLE = "extra_tool_title"
        const val EXTRA_TOOL_URL = "extra_tool_url"

        fun syncService(context: Context, shouldRun: Boolean) {
            if (!shouldRun || !Settings.canDrawOverlays(context)) {
                context.stopService(Intent(context, FloatingSidebarService::class.java))
                return
            }
            val intent = Intent(context, FloatingSidebarService::class.java).apply {
                action = ACTION_START_OR_SYNC
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun openSidebarNow(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingSidebarService::class.java).apply {
                action = ACTION_SHOW_SIDEBAR
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun openFloatingTool(
            context: Context,
            mode: FloatingToolMode,
            customTitle: String? = null,
            url: String? = null,
        ) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingSidebarService::class.java).apply {
                action = ACTION_OPEN_FLOATING_TOOL
                putExtra(EXTRA_TOOL_MODE, mode.name)
                if (!customTitle.isNullOrBlank()) putExtra(EXTRA_TOOL_TITLE, customTitle)
                if (!url.isNullOrBlank()) putExtra(EXTRA_TOOL_URL, url)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        @Suppress("UNUSED_PARAMETER")
        fun showController(
            context: Context,
            packageName: String,
            appName: String,
            activityName: String,
        ) {
            // Native Freeform window controls are managed directly by Android OS without background relaunch loops.
        }
    }
}
