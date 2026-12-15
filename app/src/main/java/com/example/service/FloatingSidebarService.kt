package com.example.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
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
import com.example.data.AppFloatingCompatibility
import com.example.data.FloatingKenSettings
import com.example.data.InstalledAppInfo
import com.example.data.SidebarEdge
import com.example.data.SidebarStyle
import com.example.data.WindowSizePreset
import com.example.floating.DeviceCompatibilityInspector
import com.example.floating.FloatingLaunchOutcome
import com.example.floating.FloatingWindowLauncher
import com.example.ui.overlay.CompatibilityPromptActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

class FloatingSidebarService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var appInstance: FloatingKenApp

    private var edgeHandleView: View? = null
    private var edgeHandleParams: WindowManager.LayoutParams? = null

    private var sidebarRootView: FrameLayout? = null
    private var sidebarPanelView: LinearLayout? = null
    private var sidebarListContainer: LinearLayout? = null
    private var isSidebarOpen = false
    private var isHandleTemporarilyHidden = false

    private var controllerRootView: LinearLayout? = null
    private var controllerParams: WindowManager.LayoutParams? = null
    private var isControllerMinimized = false
    private var isMiniWindowMode = false
    private var isResizeDrawerExpanded = false
    private var isDockedRightEdge = false
    private var lastDockBarX: Int = -1
    private var lastDockBarY: Int = -1
    private var activeAppInfo: InstalledAppInfo? = null
    private var activePreset: WindowSizePreset? = null
    private var activeCustomScale: Float = 1.0f
    private var activeControllerOpacity: Float = 0.96f

    private var keepOnTopWatcherJob: Job? = null
    private var lastUnderlyingAppPackage: String? = null
    private var lastObservedUsageEventTimeMs: Long = 0L
    private var lastReFrontTimeMs: Long = 0L
    private var pendingRestoreNeeded = false
    private var hasShownUsageToastThisSession = false
    private val launcherPackages: Set<String> by lazy {
        FloatingWindowLauncher.resolveLauncherPackages(this)
    }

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
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        createNotificationChannel()
        startForegroundSafely()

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
                activeControllerOpacity = settings.windowOpacity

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
                if (isSidebarOpen) {
                    populateSidebarApps()
                }
                if (controllerRootView != null) {
                    refreshControllerContent()
                    syncKeepOnTopWatcher()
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
            ACTION_SHOW_CONTROLLER -> {
                val pkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
                val name = intent.getStringExtra(EXTRA_APP_NAME).orEmpty()
                val act = intent.getStringExtra(EXTRA_ACTIVITY_NAME).orEmpty()
                if (pkg.isNotBlank() && Settings.canDrawOverlays(this)) {
                    val found = currentPinnedApps.firstOrNull { it.packageName == pkg }
                        ?: appInstance.installedAppsRepository.installedApps.value.firstOrNull { it.packageName == pkg }
                        ?: InstalledAppInfo(
                            packageName = pkg,
                            appName = name.ifBlank { pkg },
                            activityName = act,
                            categoryLabel = "",
                            isSystemApp = false,
                            isResizeable = true,
                            compatibility = AppFloatingCompatibility.RESIZEABLE_DEVICE_LIMITED,
                        )
                    showFloatingController(found)
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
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
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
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
                if (isHandleTemporarilyHidden) "Tap Show Handle or Open Sidebar anytime."
                else getString(R.string.notif_service_text),
            )
            .setContentIntent(pendingOpen)
            .addAction(R.drawable.ic_fk_apps, "Open Sidebar", pendingSidebar)
            .addAction(
                R.drawable.ic_fk_minimize,
                if (isHandleTemporarilyHidden) "Show Handle" else "Hide Handle",
                pendingToggleHide,
            )
            .addAction(R.drawable.ic_fk_close, "Turn Off", pendingStop)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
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
        // Transparent touch capture strip flush on screen edge with slim translucent white line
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

        // Slim vertical translucent white line flush against the screen edge (matches subtle reference line)
        val lineWidthPx = dpToPx(4).coerceAtLeast(3)
        val lineHeightPx = dpToPx((settings.handleSize.heightDp * 0.90f).roundToInt())
        val whiteLine = View(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dpToPx(6).toFloat()
                setColor(Color.parseColor("#DDFFFFFF"))
                setStroke(1, Color.parseColor("#33000000"))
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
        view.addView(whiteLine, lp)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun openSidebar() {
        if (isSidebarOpen || !Settings.canDrawOverlays(this)) return
        isSidebarOpen = true

        val settings = currentSettings
        val (screenW, _) = FloatingWindowLauncher.getDisplayDimensions(this)
        val panelWidthPx = if (settings.sidebarStyle == SidebarStyle.MODERN_GLASS && currentPinnedApps.isNotEmpty()) {
            dpToPx(220).coerceAtMost((screenW * 0.68f).roundToInt())
        } else {
            dpToPx(264).coerceAtMost((screenW * 0.76f).roundToInt())
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#80060403"))
            alpha = 0f
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val panelRadius = dpToPx(24).toFloat()
            val radii = if (settings.sidebarEdge == SidebarEdge.LEFT) {
                floatArrayOf(0f, 0f, panelRadius, panelRadius, panelRadius, panelRadius, 0f, 0f)
            } else {
                floatArrayOf(panelRadius, panelRadius, 0f, 0f, 0f, 0f, panelRadius, panelRadius)
            }
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#F5140E0A"),
                    Color.parseColor("#F50B0806"),
                ),
            ).apply {
                cornerRadii = radii
                setStroke(dpToPx(1), Color.parseColor("#88D98A4E"))
            }
            setPadding(dpToPx(14), dpToPx(18), dpToPx(14), dpToPx(16))
            elevation = dpToPx(14).toFloat()
        }

        // Header Row: "Floating Ken" + Close X
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(4), dpToPx(4), dpToPx(2), dpToPx(10))
        }
        val titleView = TextView(this).apply {
            text = getString(R.string.sidebar_title)
            setTextColor(Color.parseColor("#FFF6EDE5"))
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_fk_close)
            contentDescription = "Close sidebar"
            setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#33D98A4E"))
            }
            setOnClickListener { closeSidebar() }
        }
        headerRow.addView(titleView)
        headerRow.addView(closeButton, LinearLayout.LayoutParams(dpToPx(34), dpToPx(34)))
        panel.addView(headerRow)

        val divider = View(this).apply {
            setBackgroundColor(Color.parseColor("#33D98A4E"))
        }
        panel.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1)))

        val contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(contentContainer)
        }
        panel.addView(
            scrollView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dpToPx(10)
            },
        )

        val panelGravity = if (settings.sidebarEdge == SidebarEdge.LEFT) {
            Gravity.START or Gravity.CENTER_VERTICAL
        } else {
            Gravity.END or Gravity.CENTER_VERTICAL
        }
        val panelLayoutParams = FrameLayout.LayoutParams(
            panelWidthPx,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            panelGravity,
        ).apply {
            topMargin = dpToPx(44)
            bottomMargin = dpToPx(44)
        }
        root.addView(panel, panelLayoutParams)

        // Tap outside panel to close
        root.setOnClickListener { closeSidebar() }
        panel.setOnClickListener { /* Consume clicks inside panel */ }

        // Swipe outward toward edge to close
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

        populateSidebarApps()

        val startOffset = if (settings.sidebarEdge == SidebarEdge.LEFT) -panelWidthPx.toFloat() else panelWidthPx.toFloat()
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
            isSidebarOpen = false
        }
    }

    private fun populateSidebarApps() {
        val container = sidebarListContainer ?: return
        container.removeAllViews()

        val pinned = currentPinnedApps
        if (pinned.isEmpty()) {
            val emptyBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dpToPx(10), dpToPx(44), dpToPx(10), dpToPx(24))
            }

            val iconCircle = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#281C15"))
                    setStroke(dpToPx(1), Color.parseColor("#55D98A4E"))
                }
            }
            val pinImg = ImageView(this).apply {
                setImageResource(R.drawable.ic_fk_pin)
                contentDescription = getString(R.string.sidebar_empty_title)
            }
            iconCircle.addView(
                pinImg,
                FrameLayout.LayoutParams(dpToPx(28), dpToPx(28), Gravity.CENTER),
            )
            emptyBox.addView(iconCircle, LinearLayout.LayoutParams(dpToPx(68), dpToPx(68)))

            val title = TextView(this).apply {
                text = getString(R.string.sidebar_empty_title)
                setTextColor(Color.parseColor("#FFF6EDE5"))
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dpToPx(16), 0, dpToPx(6))
            }
            emptyBox.addView(title)

            val subtitle = TextView(this).apply {
                text = getString(R.string.sidebar_empty_desc)
                setTextColor(Color.parseColor("#FFC5B4A5"))
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dpToPx(6), 0, dpToPx(6), dpToPx(20))
            }
            emptyBox.addView(subtitle)

            val manageBtn = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(
                        Color.parseColor("#FFAA6332"),
                        Color.parseColor("#FFD98A4E"),
                    ),
                ).apply {
                    cornerRadius = dpToPx(16).toFloat()
                }
                setPadding(dpToPx(18), dpToPx(11), dpToPx(18), dpToPx(11))
                setOnClickListener {
                    closeSidebar()
                    val intent = Intent(this@FloatingSidebarService, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_START_TAB, MainActivity.TAB_APPS)
                    }
                    startActivity(intent)
                }
            }
            val appsIcon = ImageView(this).apply {
                setImageResource(R.drawable.ic_fk_apps)
                contentDescription = null
            }
            val btnLabel = TextView(this).apply {
                text = getString(R.string.manage_apps)
                setTextColor(Color.parseColor("#FFF6EDE5"))
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dpToPx(8), 0, 0, 0)
            }
            manageBtn.addView(appsIcon, LinearLayout.LayoutParams(dpToPx(18), dpToPx(18)))
            manageBtn.addView(btnLabel)
            emptyBox.addView(manageBtn)

            container.addView(emptyBox)
            return
        }

        if (currentSettings.sidebarStyle == SidebarStyle.MODERN_GLASS) {
            // 2-Column sleek grid matching the compact swipe dock style with dark-brown/copper theme
            var rowLayout: LinearLayout? = null
            pinned.forEachIndexed { index, app ->
                if (index % 2 == 0) {
                    rowLayout = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply {
                            bottomMargin = dpToPx(10)
                        }
                    }
                    container.addView(rowLayout)
                }

                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = GradientDrawable().apply {
                        cornerRadius = dpToPx(16).toFloat()
                        setColor(Color.parseColor("#FF1E1510"))
                        setStroke(dpToPx(1), Color.parseColor("#33D98A4E"))
                    }
                    setPadding(dpToPx(6), dpToPx(10), dpToPx(6), dpToPx(8))
                    setOnClickListener { handleAppLaunchFromOverlay(app) }
                    setOnLongClickListener {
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
                    setTextColor(Color.parseColor("#FFF6EDE5"))
                    textSize = 11.5f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setPadding(0, dpToPx(6), 0, 0)
                }

                cell.addView(iconView, LinearLayout.LayoutParams(dpToPx(42), dpToPx(42)))
                cell.addView(nameTv)

                val cellLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index % 2 == 0) rightMargin = dpToPx(8)
                }
                rowLayout?.addView(cell, cellLp)
            }
            if (pinned.size % 2 == 1) {
                rowLayout?.addView(
                    View(this),
                    LinearLayout.LayoutParams(0, 1, 1f),
                )
            }
        } else {
            // Compact vertical list
            for (app in pinned) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        cornerRadius = dpToPx(16).toFloat()
                        setColor(Color.parseColor("#FF1E1510"))
                        setStroke(dpToPx(1), Color.parseColor("#38D98A4E"))
                    }
                    setPadding(dpToPx(10), dpToPx(9), dpToPx(10), dpToPx(9))
                    setOnClickListener { handleAppLaunchFromOverlay(app) }
                    setOnLongClickListener {
                        showQuickActionMenuForApp(app)
                        true
                    }
                }

                val iconBmp = appInstance.installedAppsRepository.getAppIconBitmap(app.packageName)
                val iconView = ImageView(this).apply {
                    if (iconBmp != null) setImageBitmap(iconBmp) else setImageResource(R.drawable.ic_fk_apps)
                    contentDescription = app.appName
                }
                row.addView(iconView, LinearLayout.LayoutParams(dpToPx(36), dpToPx(36)))

                val textCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dpToPx(10), 0, dpToPx(6), 0)
                }
                val nameTv = TextView(this).apply {
                    text = app.appName
                    setTextColor(Color.parseColor("#FFF6EDE5"))
                    textSize = 13.5f
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
                textCol.addView(nameTv)
                row.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

                container.addView(
                    row,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        bottomMargin = dpToPx(8)
                    },
                )
            }
        }

        // Bottom quick buttons: Manage Apps + Hide Edge Handle
        val footerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dpToPx(4), 0, 0)
        }
        val manageFooter = TextView(this).apply {
            text = getString(R.string.manage_apps)
            setTextColor(Color.parseColor("#FFF4C584"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dpToPx(12).toFloat()
                setColor(Color.parseColor("#24D98A4E"))
                setStroke(dpToPx(1), Color.parseColor("#55D98A4E"))
            }
            setPadding(dpToPx(10), dpToPx(9), dpToPx(10), dpToPx(9))
            setOnClickListener {
                closeSidebar()
                val intent = Intent(this@FloatingSidebarService, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_START_TAB, MainActivity.TAB_APPS)
                }
                startActivity(intent)
            }
        }
        val hideHandleBtn = TextView(this).apply {
            text = "Hide"
            setTextColor(Color.parseColor("#FFC5B4A5"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dpToPx(12).toFloat()
                setColor(Color.parseColor("#FF1E1510"))
                setStroke(dpToPx(1), Color.parseColor("#44D98A4E"))
            }
            setPadding(dpToPx(10), dpToPx(9), dpToPx(10), dpToPx(9))
            setOnClickListener {
                isHandleTemporarilyHidden = true
                syncEdgeHandleOverlay(currentSettings)
                updateNotification()
                closeSidebar()
                Toast.makeText(
                    this@FloatingSidebarService,
                    "Edge handle hidden. Restore anytime from the notification.",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        footerRow.addView(manageFooter, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dpToPx(6)
        })
        footerRow.addView(hideHandleBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        container.addView(footerRow)
    }

    private fun showQuickActionMenuForApp(app: InstalledAppInfo) {
        val container = sidebarListContainer ?: return
        container.removeAllViews()

        val menuCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dpToPx(18).toFloat()
                setColor(Color.parseColor("#FF1E1510"))
                setStroke(dpToPx(1), Color.parseColor("#88F4C584"))
            }
            setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12))
        }

        val header = TextView(this).apply {
            text = app.appName.uppercase()
            setTextColor(Color.parseColor("#FFF4C584"))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, dpToPx(10))
        }
        menuCard.addView(header)

        fun addMenuItem(label: String, highlight: Boolean = false, onClick: () -> Unit) {
            val item = TextView(this).apply {
                text = label
                setTextColor(if (highlight) Color.parseColor("#FFF4C584") else Color.parseColor("#FFF6EDE5"))
                textSize = 14f
                typeface = if (highlight) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setPadding(dpToPx(6), dpToPx(10), dpToPx(6), dpToPx(10))
                setOnClickListener { onClick() }
            }
            menuCard.addView(item)
        }

        addMenuItem("Freeform window", highlight = true) {
            val bounds = FloatingWindowLauncher.computeTargetBounds(this, currentSettings)
            removeSidebarImmediate()
            val outcome = FloatingWindowLauncher.launchWithFreeformBounds(this, app, bounds)
            if (outcome is FloatingLaunchOutcome.LaunchedInFloatingBounds &&
                currentSettings.showFloatingDockOnLaunch
            ) {
                showFloatingController(app)
            }
        }
        addMenuItem("Show Dock + Freeform") {
            val bounds = FloatingWindowLauncher.computeTargetBounds(this, currentSettings)
            removeSidebarImmediate()
            val outcome = FloatingWindowLauncher.launchWithFreeformBounds(this, app, bounds)
            if (outcome is FloatingLaunchOutcome.LaunchedInFloatingBounds) {
                showFloatingController(app)
            }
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
        addMenuItem("Unpin from Sidebar") {
            serviceScope.launch {
                appInstance.preferencesRepository.unpinApp(app.packageName)
            }
        }
        addMenuItem("Back") {
            populateSidebarApps()
        }

        container.addView(menuCard)
    }

    private fun handleAppLaunchFromOverlay(app: InstalledAppInfo) {
        // Remove full-screen scrim BEFORE launching so Android's Freeform Window gets immediate focus
        if (currentSettings.autoCloseSidebar) {
            removeSidebarImmediate()
        }
        when (val outcome = FloatingWindowLauncher.launchApp(this, app, currentSettings)) {
            is FloatingLaunchOutcome.LaunchedInFloatingBounds -> {
                if (currentSettings.alwaysOnTopControlEnabled && currentSettings.showFloatingDockOnLaunch) {
                    showFloatingController(app)
                }
            }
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
            -(panel?.width ?: dpToPx(240)).toFloat()
        } else {
            (panel?.width ?: dpToPx(240)).toFloat()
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
        isSidebarOpen = false
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showFloatingController(app: InstalledAppInfo) {
        if (!Settings.canDrawOverlays(this)) return
        val isSwitchingApps = activeAppInfo?.packageName != app.packageName
        activeAppInfo = app
        isControllerMinimized = false
        if (isSwitchingApps) {
            isMiniWindowMode = false
        }
        isResizeDrawerExpanded = false
        pendingRestoreNeeded = false
        lastObservedUsageEventTimeMs = System.currentTimeMillis()
        lastReFrontTimeMs = lastObservedUsageEventTimeMs
        isDockedRightEdge = currentSettings.sidebarEdge == SidebarEdge.RIGHT
        if (activePreset == null) activePreset = currentSettings.defaultWindowSize

        if (!hasShownUsageToastThisSession &&
            currentSettings.keepFloatingWindowOnTop &&
            !DeviceCompatibilityInspector.hasUsageStatsPermission(this)
        ) {
            hasShownUsageToastThisSession = true
            Toast.makeText(
                this,
                "Tap 'Stay?' to allow Usage Access so the floating window stays on top across apps & Back.",
                Toast.LENGTH_LONG,
            ).show()
        }

        val targetBounds = computeActiveBounds()
        val (alignedX, alignedY) = computeDockedBarPosition(targetBounds)

        if (controllerRootView != null) {
            controllerParams?.let { params ->
                params.x = if (!isSwitchingApps && lastDockBarX >= 0) lastDockBarX else alignedX
                params.y = if (!isSwitchingApps && lastDockBarY >= dpToPx(56)) lastDockBarY else alignedY
            }
            refreshControllerContent()
            syncKeepOnTopWatcher()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = activeControllerOpacity
            elevation = dpToPx(12).toFloat()
            addOnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
                if (isControllerMinimized) {
                    updateEdgeGestureExclusion(v, (right - left).coerceAtLeast(1), (bottom - top).coerceAtLeast(1))
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ViewCompat.setSystemGestureExclusionRects(v, emptyList())
                }
            }
        }

        lastDockBarX = alignedX
        lastDockBarY = alignedY

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = alignedX
            y = alignedY
        }

        controllerRootView = root
        controllerParams = params
        refreshControllerContent()
        syncKeepOnTopWatcher()

        runCatching {
            windowManager.addView(root, params)
        }.onFailure {
            controllerRootView = null
            controllerParams = null
            stopKeepOnTopWatcher()
        }
    }

    private fun computeDockedBarPosition(targetBounds: Rect): Pair<Int, Int> {
        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(this)
        val estimatedBarW = dpToPx(296)
        val alignedX = if (isMiniWindowMode) {
            targetBounds.left.coerceIn(dpToPx(8), (screenW - estimatedBarW - dpToPx(8)).coerceAtLeast(dpToPx(8)))
        } else {
            (targetBounds.right - estimatedBarW)
                .coerceIn(dpToPx(8), (screenW - estimatedBarW - dpToPx(8)).coerceAtLeast(dpToPx(8)))
        }
        val alignedY = if (isMiniWindowMode) {
            (targetBounds.bottom + dpToPx(6)).coerceIn(dpToPx(56), (screenH - dpToPx(84)).coerceAtLeast(dpToPx(56)))
        } else {
            // Place cleanly right above the floating window, safely below status bar / charging pill
            (targetBounds.top - dpToPx(44)).coerceAtLeast(dpToPx(56))
        }
        return alignedX to alignedY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun refreshControllerContent() {
        val root = controllerRootView ?: return
        val params = controllerParams ?: return
        val app = activeAppInfo ?: return
        root.removeAllViews()
        root.alpha = activeControllerOpacity

        if (isControllerMinimized) {
            val bubbleW = dpToPx(48)
            val bubbleH = dpToPx(56)
            val (screenW, _) = FloatingWindowLauncher.getDisplayDimensions(this)
            params.x = if (isDockedRightEdge) (screenW - bubbleW).coerceAtLeast(0) else 0

            val r = dpToPx(22).toFloat()
            val edgeRadii = if (isDockedRightEdge) {
                floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            } else {
                floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }

            root.background = null
            root.setPadding(0, 0, 0, 0)

            val bubble = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    cornerRadii = edgeRadii
                    setColor(Color.parseColor("#F51A120D"))
                    setStroke(dpToPx(2), Color.parseColor("#FFF4C584"))
                }
            }
            val iconBmp = appInstance.installedAppsRepository.getAppIconBitmap(app.packageName)
            val iconImg = ImageView(this).apply {
                if (iconBmp != null) setImageBitmap(iconBmp) else setImageResource(R.drawable.ic_fk_apps)
                contentDescription = "Restore ${app.appName} floating window"
            }
            bubble.addView(iconImg, FrameLayout.LayoutParams(dpToPx(28), dpToPx(28), Gravity.CENTER))

            attachDragAndTapListener(
                view = bubble,
                params = params,
                snapToEdgeOnRelease = true,
            ) {
                // Tap side-edge hidden bubble -> restore exact floating window back on top
                isControllerMinimized = false
                pendingRestoreNeeded = false
                lastObservedUsageEventTimeMs = System.currentTimeMillis()
                lastReFrontTimeMs = lastObservedUsageEventTimeMs
                val bounds = computeActiveBounds()
                val (defaultX, defaultY) = computeDockedBarPosition(bounds)
                params.x = if (lastDockBarX >= 0) lastDockBarX else defaultX
                params.y = if (lastDockBarY >= dpToPx(56)) lastDockBarY else defaultY
                refreshControllerContent()
                syncKeepOnTopWatcher()
                FloatingWindowLauncher.restoreFreeformToFront(this, app, bounds)
            }

            root.addView(bubble, LinearLayout.LayoutParams(bubbleW, bubbleH))
            runCatching { windowManager.updateViewLayout(root, params) }
            updateEdgeGestureExclusion(root, bubbleW, bubbleH)
            return
        }

        root.background = GradientDrawable().apply {
            cornerRadius = dpToPx(18).toFloat()
            setColor(Color.parseColor("#F5160F0B"))
            setStroke(dpToPx(1), Color.parseColor("#FFD98A4E"))
        }
        root.setPadding(dpToPx(7), dpToPx(6), dpToPx(7), dpToPx(6))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dragGrip = ImageView(this).apply {
            setImageResource(R.drawable.ic_fk_drag)
            contentDescription = "Drag floating controls"
        }
        val iconBmp = appInstance.installedAppsRepository.getAppIconBitmap(app.packageName)
        val appIcon = ImageView(this).apply {
            if (iconBmp != null) setImageBitmap(iconBmp) else setImageResource(R.drawable.ic_fk_apps)
            contentDescription = app.appName
        }
        val appTitle = TextView(this).apply {
            text = app.appName
            setTextColor(Color.parseColor("#FFF6EDE5"))
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dpToPx(4), 0, dpToPx(4), 0)
        }

        val hasUsageAccess = DeviceCompatibilityInspector.hasUsageStatsPermission(this)
        val isStayActive = currentSettings.keepFloatingWindowOnTop && hasUsageAccess
        val stayChip = createMiniChip(
            text = if (isStayActive) "Stay" else "Stay?",
            active = isStayActive,
        ) {
            if (!DeviceCompatibilityInspector.hasUsageStatsPermission(this)) {
                Toast.makeText(
                    this,
                    "Allow Usage Access for Floating Ken so floating windows stay on top when you open other apps.",
                    Toast.LENGTH_LONG,
                ).show()
                runCatching {
                    startActivity(
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            } else {
                val next = !currentSettings.keepFloatingWindowOnTop
                serviceScope.launch {
                    appInstance.preferencesRepository.updateKeepFloatingWindowOnTop(next)
                }
                Toast.makeText(
                    this,
                    if (next) "Stay On Top active" else "Stay On Top paused",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }

        val miniChip = createMiniChip("Mini", isMiniWindowMode) {
            isMiniWindowMode = !isMiniWindowMode
            if (isMiniWindowMode) {
                isResizeDrawerExpanded = false
            }
            val bounds = computeActiveBounds()
            val (barX, barY) = computeDockedBarPosition(bounds)
            params.x = barX
            params.y = barY
            lastDockBarX = barX
            lastDockBarY = barY
            lastReFrontTimeMs = System.currentTimeMillis()
            lastObservedUsageEventTimeMs = lastReFrontTimeMs
            refreshControllerContent()
            FloatingWindowLauncher.restoreFreeformToFront(this, app, bounds)
        }

        val sizeChip = createMiniChip("Size", isResizeDrawerExpanded) {
            isResizeDrawerExpanded = !isResizeDrawerExpanded
            refreshControllerContent()
        }

        // Minus (-) button: Hide floating window behind and tuck app bubble onto the side edge!
        val minimizeBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_fk_minimize)
            contentDescription = "Hide floating app to edge"
            setPadding(dpToPx(6), dpToPx(6), dpToPx(6), dpToPx(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#38D98A4E"))
            }
            setOnClickListener {
                hideFloatingAppToSideEdge(params)
            }
        }
        val closeBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_fk_close)
            contentDescription = "Close floating window session"
            setPadding(dpToPx(6), dpToPx(6), dpToPx(6), dpToPx(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#24FFFFFF"))
            }
            setOnClickListener {
                val bgPkg = lastUnderlyingAppPackage
                removeController()
                FloatingWindowLauncher.revealUnderlyingAppOrHome(this@FloatingSidebarService, bgPkg)
            }
        }

        header.addView(dragGrip, LinearLayout.LayoutParams(dpToPx(14), dpToPx(14)))
        header.addView(appIcon, LinearLayout.LayoutParams(dpToPx(20), dpToPx(20)).apply { leftMargin = dpToPx(3) })
        header.addView(appTitle, LinearLayout.LayoutParams(dpToPx(56), LinearLayout.LayoutParams.WRAP_CONTENT))
        header.addView(stayChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(28)).apply { rightMargin = dpToPx(3) })
        header.addView(miniChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(28)).apply { rightMargin = dpToPx(3) })
        header.addView(sizeChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(28)).apply { rightMargin = dpToPx(4) })
        header.addView(minimizeBtn, LinearLayout.LayoutParams(dpToPx(28), dpToPx(28)))
        header.addView(closeBtn, LinearLayout.LayoutParams(dpToPx(28), dpToPx(28)).apply { leftMargin = dpToPx(3) })
        attachDragAndTapListener(header, params, snapToEdgeOnRelease = false, onTap = null)
        root.addView(header)

        if (isResizeDrawerExpanded) {
            val controlsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dpToPx(6), 0, 0)
            }

            val currentPreset = activePreset ?: currentSettings.defaultWindowSize
            if (currentSettings.resizableWindowEnabled) {
                listOf(
                    "S" to WindowSizePreset.COMPACT,
                    "M" to WindowSizePreset.MEDIUM,
                    "L" to WindowSizePreset.LARGE,
                ).forEach { (label, preset) ->
                    val selected = !isMiniWindowMode && currentPreset == preset
                    val chip = createMiniChip(label, selected) {
                        isMiniWindowMode = false
                        activePreset = preset
                        activeCustomScale = 1.0f
                        reapplyWindowBounds(app)
                        refreshControllerContent()
                    }
                    controlsRow.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(28)).apply {
                        rightMargin = dpToPx(4)
                    })
                }

                val shrinkChip = createMiniChip("-", false) {
                    isMiniWindowMode = false
                    activeCustomScale = (activeCustomScale - 0.1f).coerceIn(0.65f, 1.15f)
                    reapplyWindowBounds(app)
                    refreshControllerContent()
                }
                val growChip = createMiniChip("+", false) {
                    isMiniWindowMode = false
                    activeCustomScale = (activeCustomScale + 0.1f).coerceIn(0.65f, 1.15f)
                    reapplyWindowBounds(app)
                    refreshControllerContent()
                }
                controlsRow.addView(shrinkChip, LinearLayout.LayoutParams(dpToPx(28), dpToPx(28)).apply { rightMargin = dpToPx(4) })
                controlsRow.addView(growChip, LinearLayout.LayoutParams(dpToPx(28), dpToPx(28)).apply { rightMargin = dpToPx(4) })
            }

            val opacityLabel = "${(activeControllerOpacity * 100).roundToInt()}%"
            val opacityChip = createMiniChip(opacityLabel, false) {
                activeControllerOpacity = when {
                    activeControllerOpacity > 0.90f -> 0.80f
                    activeControllerOpacity > 0.72f -> 0.62f
                    else -> 0.96f
                }
                serviceScope.launch {
                    appInstance.preferencesRepository.updateWindowOpacity(activeControllerOpacity)
                }
                refreshControllerContent()
            }
            controlsRow.addView(opacityChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(28)))
            root.addView(controlsRow)
        }

        if (currentPinnedApps.size > 1 && isResizeDrawerExpanded) {
            val switcherScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(0, dpToPx(6), 0, 0)
            }
            val switcherRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            currentPinnedApps.forEach { pinnedApp ->
                val bmp = appInstance.installedAppsRepository.getAppIconBitmap(pinnedApp.packageName)
                val item = ImageView(this).apply {
                    if (bmp != null) setImageBitmap(bmp) else setImageResource(R.drawable.ic_fk_apps)
                    contentDescription = "Switch to ${pinnedApp.appName}"
                    setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                    background = GradientDrawable().apply {
                        cornerRadius = dpToPx(10).toFloat()
                        setColor(if (pinnedApp.packageName == app.packageName) Color.parseColor("#44D98A4E") else Color.parseColor("#22FFFFFF"))
                    }
                    setOnClickListener {
                        activeAppInfo = pinnedApp
                        handleAppLaunchFromOverlay(pinnedApp)
                        refreshControllerContent()
                    }
                }
                switcherRow.addView(item, LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)).apply {
                    rightMargin = dpToPx(6)
                })
            }
            switcherScroll.addView(switcherRow)
            root.addView(switcherScroll, LinearLayout.LayoutParams(dpToPx(230), LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun hideFloatingAppToSideEdge(params: WindowManager.LayoutParams) {
        lastDockBarX = params.x
        lastDockBarY = params.y
        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(this)
        isDockedRightEdge = (params.x + dpToPx(120)) >= (screenW / 2)
        if (params.y < dpToPx(100)) {
            params.y = (screenH * 0.40f).roundToInt()
        }
        pendingRestoreNeeded = false
        isControllerMinimized = true
        isResizeDrawerExpanded = false
        stopKeepOnTopWatcher()
        refreshControllerContent()
        FloatingWindowLauncher.revealUnderlyingAppOrHome(this, lastUnderlyingAppPackage)
    }

    private fun syncKeepOnTopWatcher() {
        val shouldWatch = controllerRootView != null &&
            !isControllerMinimized &&
            currentSettings.floatingEnabled &&
            currentSettings.keepFloatingWindowOnTop &&
            activeAppInfo != null

        if (!shouldWatch) {
            stopKeepOnTopWatcher()
            return
        }
        if (keepOnTopWatcherJob?.isActive == true) return

        keepOnTopWatcherJob = serviceScope.launch {
            while (isActive) {
                delay(250L)
                val floatingApp = activeAppInfo ?: continue
                if (isControllerMinimized || !currentSettings.keepFloatingWindowOnTop) break

                val hasUsage = withContext(Dispatchers.Default) {
                    DeviceCompatibilityInspector.hasUsageStatsPermission(this@FloatingSidebarService)
                }
                if (!hasUsage) continue

                val snapshot = withContext(Dispatchers.Default) {
                    queryUsageSnapshotSince(lastObservedUsageEventTimeMs, floatingApp.packageName)
                }

                if (snapshot != null) {
                    if (snapshot.latestEventTs > lastObservedUsageEventTimeMs) {
                        lastObservedUsageEventTimeMs = snapshot.latestEventTs
                    }

                    val resumedPkg = snapshot.latestResumedPkg
                    if (resumedPkg != null && resumedPkg == packageName) {
                        // User opened Floating Ken itself (or trampoline/compatibility dialog)
                        pendingRestoreNeeded = false
                        continue
                    }

                    if (resumedPkg != null && resumedPkg != floatingApp.packageName) {
                        lastUnderlyingAppPackage = if (resumedPkg in launcherPackages) null else resumedPkg
                    }

                    val isFloatingStillForeground = resumedPkg == floatingApp.packageName
                    val switchedToOtherApp =
                        resumedPkg != null && resumedPkg != floatingApp.packageName
                    val floatingAppExitedByBackOrHome =
                        !isFloatingStillForeground &&
                            snapshot.floatingAppStoppedTs > snapshot.floatingAppResumedTs &&
                            snapshot.floatingAppStoppedTs > lastReFrontTimeMs
                    val floatingAppReturned =
                        isFloatingStillForeground &&
                            snapshot.floatingAppResumedTs >= snapshot.floatingAppStoppedTs

                    if (switchedToOtherApp || floatingAppExitedByBackOrHome) {
                        pendingRestoreNeeded = true
                    } else if (floatingAppReturned) {
                        pendingRestoreNeeded = false
                    }
                }

                if (pendingRestoreNeeded) {
                    val now = System.currentTimeMillis()
                    if (now - lastReFrontTimeMs > 850L) {
                        delay(140L)
                        if (isActive &&
                            !isControllerMinimized &&
                            currentSettings.keepFloatingWindowOnTop &&
                            activeAppInfo?.packageName == floatingApp.packageName
                        ) {
                            pendingRestoreNeeded = false
                            lastReFrontTimeMs = System.currentTimeMillis()
                            lastObservedUsageEventTimeMs = lastReFrontTimeMs
                            val bounds = computeActiveBounds()
                            FloatingWindowLauncher.restoreFreeformToFront(
                                this@FloatingSidebarService,
                                floatingApp,
                                bounds,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun stopKeepOnTopWatcher() {
        pendingRestoreNeeded = false
        keepOnTopWatcherJob?.cancel()
        keepOnTopWatcherJob = null
    }

    private data class UsageWatchSnapshot(
        val latestEventTs: Long,
        val latestResumedPkg: String?,
        val floatingAppResumedTs: Long,
        val floatingAppStoppedTs: Long,
    )

    private fun queryUsageSnapshotSince(
        sinceMs: Long,
        floatingPkg: String,
    ): UsageWatchSnapshot? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val end = System.currentTimeMillis()
        val begin = (if (sinceMs > 0L) sinceMs else end - 900L).coerceAtLeast(end - 2200L)
        val events = runCatching { usm.queryEvents(begin, end) }.getOrNull() ?: return null
        val event = UsageEvents.Event()

        var latestEventTs = sinceMs
        var latestResumedPkg: String? = null
        var floatingResumedTs = 0L
        var floatingStoppedTs = 0L

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.timeStamp <= sinceMs) continue
            val pkg = event.packageName ?: continue
            if (isIgnoredSystemTransientPackage(pkg)) continue

            if (event.timeStamp > latestEventTs) {
                latestEventTs = event.timeStamp
            }

            val isResumed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }

            val isStoppedOrPausedOut = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_STOPPED ||
                    event.eventType == UsageEvents.Event.ACTIVITY_PAUSED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND
            }

            if (isResumed) {
                latestResumedPkg = pkg
                if (pkg == floatingPkg) {
                    floatingResumedTs = event.timeStamp
                }
            } else if (isStoppedOrPausedOut && pkg == floatingPkg) {
                floatingStoppedTs = event.timeStamp
            }
        }

        if (latestEventTs <= sinceMs && latestResumedPkg == null && floatingStoppedTs == 0L) {
            return null
        }
        return UsageWatchSnapshot(
            latestEventTs = latestEventTs,
            latestResumedPkg = latestResumedPkg,
            floatingAppResumedTs = floatingResumedTs,
            floatingAppStoppedTs = floatingStoppedTs,
        )
    }

    private fun isIgnoredSystemTransientPackage(pkg: String): Boolean {
        return pkg == "android" ||
            pkg == "com.android.systemui" ||
            pkg == "com.android.permissioncontroller" ||
            pkg == "com.google.android.permissioncontroller" ||
            pkg == "com.android.packageinstaller" ||
            pkg == "com.google.android.packageinstaller"
    }

    private fun createMiniChip(text: String, active: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(if (active) Color.parseColor("#FF0A0705") else Color.parseColor("#FFF6EDE5"))
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dpToPx(6), 0, dpToPx(6), 0)
            background = GradientDrawable().apply {
                cornerRadius = dpToPx(8).toFloat()
                setColor(if (active) Color.parseColor("#FFF4C584") else Color.parseColor("#FF281C15"))
                setStroke(dpToPx(1), Color.parseColor("#66D98A4E"))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun computeActiveBounds(): Rect {
        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(this)
        if (isMiniWindowMode) {
            val miniW = (screenW * 0.52f).roundToInt().coerceIn(dpToPx(185), (screenW * 0.62f).roundToInt())
            val miniH = (screenH * 0.30f).roundToInt().coerceIn(dpToPx(220), (screenH * 0.42f).roundToInt())
            val miniLeft = if (isDockedRightEdge) {
                (screenW - miniW - dpToPx(10)).coerceAtLeast(dpToPx(8))
            } else {
                dpToPx(10)
            }
            val miniTop = dpToPx(58)
            return Rect(miniLeft, miniTop, miniLeft + miniW, miniTop + miniH)
        }
        val base = FloatingWindowLauncher.computeTargetBounds(
            context = this,
            settings = currentSettings,
            overridePreset = activePreset ?: currentSettings.defaultWindowSize,
        )
        if (abs(activeCustomScale - 1.0f) < 0.02f) return base
        val newW = (base.width() * activeCustomScale).roundToInt().coerceIn(dpToPx(210), (screenW * 0.95f).roundToInt())
        val newH = (base.height() * activeCustomScale).roundToInt().coerceIn(dpToPx(240), (screenH * 0.85f).roundToInt())
        val left = base.left.coerceIn(0, (screenW - newW).coerceAtLeast(0))
        val top = base.top.coerceIn(48, (screenH - newH).coerceAtLeast(48))
        return Rect(left, top, left + newW, top + newH)
    }

    private fun reapplyWindowBounds(app: InstalledAppInfo) {
        val bounds = computeActiveBounds()
        val (barX, barY) = computeDockedBarPosition(bounds)
        controllerParams?.let { params ->
            params.x = barX
            params.y = barY
            lastDockBarX = barX
            lastDockBarY = barY
            controllerRootView?.let { root ->
                runCatching { windowManager.updateViewLayout(root, params) }
            }
        }
        lastReFrontTimeMs = System.currentTimeMillis()
        lastObservedUsageEventTimeMs = lastReFrontTimeMs
        serviceScope.launch {
            appInstance.preferencesRepository.saveWindowBounds(
                left = bounds.left,
                top = bounds.top,
                width = bounds.width(),
                height = bounds.height(),
            )
        }
        FloatingWindowLauncher.restoreFreeformToFront(this, app, bounds)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragAndTapListener(
        view: View,
        params: WindowManager.LayoutParams,
        snapToEdgeOnRelease: Boolean,
        onTap: (() -> Unit)?,
    ) {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        var moved = false

        view.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downRawX).roundToInt()
                    val dy = (ev.rawY - downRawY).roundToInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                        val (screenW, screenH) = FloatingWindowLauncher.getDisplayDimensions(this)
                        params.x = (startX + dx).coerceIn(0, (screenW - dpToPx(48)).coerceAtLeast(0))
                        params.y = (startY + dy).coerceIn(dpToPx(24), (screenH - dpToPx(64)).coerceAtLeast(dpToPx(24)))
                        controllerRootView?.let { root ->
                            runCatching { windowManager.updateViewLayout(root, params) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && onTap != null) {
                        onTap.invoke()
                    } else if (moved) {
                        if (snapToEdgeOnRelease && isControllerMinimized) {
                            val (screenW, _) = FloatingWindowLauncher.getDisplayDimensions(this)
                            isDockedRightEdge = (params.x + dpToPx(24)) >= (screenW / 2)
                            refreshControllerContent()
                        } else if (!isControllerMinimized) {
                            lastDockBarX = params.x
                            lastDockBarY = params.y
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun removeEdgeHandle() {
        edgeHandleView?.let { runCatching { windowManager.removeView(it) } }
        edgeHandleView = null
        edgeHandleParams = null
    }

    private fun removeController() {
        stopKeepOnTopWatcher()
        controllerRootView?.let { runCatching { windowManager.removeView(it) } }
        controllerRootView = null
        controllerParams = null
        isControllerMinimized = false
        isMiniWindowMode = false
        isResizeDrawerExpanded = false
        activeAppInfo = null
    }

    private fun removeAllOverlaysSafely() {
        removeEdgeHandle()
        removeSidebarImmediate()
        removeController()
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val CHANNEL_ID = "floating_ken_overlay"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_START_OR_SYNC = "com.example.floatingken.START_SYNC"
        const val ACTION_STOP_SERVICE = "com.example.floatingken.STOP"
        const val ACTION_SHOW_SIDEBAR = "com.example.floatingken.SHOW_SIDEBAR"
        const val ACTION_SHOW_CONTROLLER = "com.example.floatingken.SHOW_CONTROLLER"
        const val ACTION_TOGGLE_HIDE_HANDLE = "com.example.floatingken.TOGGLE_HIDE_HANDLE"

        private const val EXTRA_PKG = "extra_pkg"
        private const val EXTRA_APP_NAME = "extra_app_name"
        private const val EXTRA_ACTIVITY_NAME = "extra_activity_name"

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

        fun showController(
            context: Context,
            packageName: String,
            appName: String,
            activityName: String,
        ) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingSidebarService::class.java).apply {
                action = ACTION_SHOW_CONTROLLER
                putExtra(EXTRA_PKG, packageName)
                putExtra(EXTRA_APP_NAME, appName)
                putExtra(EXTRA_ACTIVITY_NAME, activityName)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
