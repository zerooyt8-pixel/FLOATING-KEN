package com.example.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppFloatingCompatibility {
    FREEFORM_SUPPORTED,
    RESIZEABLE_DEVICE_LIMITED,
    UNRESIZEABLE,
}

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val activityName: String,
    val categoryLabel: String,
    val isSystemApp: Boolean,
    val isResizeable: Boolean,
    val compatibility: AppFloatingCompatibility,
)

class InstalledAppsRepository(
    private val context: Context,
    private val preferencesRepository: FloatingKenPreferencesRepository,
) {
    private val packageManager: PackageManager = context.packageManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // Bounded icon cache sized for low-RAM devices (max ~2.5 MB for 64 96x96 bitmaps)
    private val iconCache = object : LruCache<String, Bitmap>(64) {}

    private var receiverRegistered = false
    private var autoRefreshEnabled = true

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (!autoRefreshEnabled) return
            val pkg = intent?.data?.schemeSpecificPart
            if (!pkg.isNullOrBlank()) {
                iconCache.remove(pkg)
            }
            refreshInstalledApps()
        }
    }

    fun startWatchingPackages() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                packageChangeReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    fun stopWatchingPackages() {
        if (!receiverRegistered) return
        runCatching {
            context.unregisterReceiver(packageChangeReceiver)
        }
        receiverRegistered = false
    }

    fun setAutoRefreshEnabled(enabled: Boolean) {
        autoRefreshEnabled = enabled
    }

    fun refreshInstalledApps(deviceFreeformCapable: Boolean = isDeviceFreeformCapable()) {
        scope.launch {
            _isRefreshing.value = true
            try {
                val loaded = queryLaunchableApps(deviceFreeformCapable)
                _installedApps.value = loaded
                val installedSet = loaded.mapTo(HashSet(loaded.size)) { it.packageName }
                if (installedSet.isNotEmpty()) {
                    preferencesRepository.retainInstalledPackages(installedSet)
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    suspend fun refreshNowSync(deviceFreeformCapable: Boolean = isDeviceFreeformCapable()): List<InstalledAppInfo> {
        return withContext(Dispatchers.IO) {
            _isRefreshing.value = true
            try {
                val loaded = queryLaunchableApps(deviceFreeformCapable)
                _installedApps.value = loaded
                loaded
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun getAppIconBitmap(packageName: String): Bitmap? {
        iconCache.get(packageName)?.let { return it }
        val drawable = runCatching { packageManager.getApplicationIcon(packageName) }.getOrNull()
            ?: return null
        val bmp = drawableToCompactBitmap(drawable, sizePx = 96)
        iconCache.put(packageName, bmp)
        return bmp
    }

    private fun queryLaunchableApps(deviceFreeformCapable: Boolean): List<InstalledAppInfo> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                launcherIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(launcherIntent, 0)
        }

        val selfPackage = context.packageName
        val seenPackages = HashSet<String>(resolved.size)
        val result = ArrayList<InstalledAppInfo>(resolved.size)

        for (info in resolved) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg == selfPackage || !seenPackages.add(pkg)) continue

            val appInfo = activityInfo.applicationInfo
            val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
                .ifEmpty { pkg }

            val isResizeable = isActivityResizeable(activityInfo, appInfo)
            val compatibility = when {
                !isResizeable -> AppFloatingCompatibility.UNRESIZEABLE
                deviceFreeformCapable -> AppFloatingCompatibility.FREEFORM_SUPPORTED
                else -> AppFloatingCompatibility.RESIZEABLE_DEVICE_LIMITED
            }

            result.add(
                InstalledAppInfo(
                    packageName = pkg,
                    appName = label,
                    activityName = activityInfo.name,
                    categoryLabel = resolveCategoryLabel(appInfo),
                    isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    isResizeable = isResizeable,
                    compatibility = compatibility,
                )
            )
        }

        result.sortBy { it.appName.lowercase() }
        return result
    }

    private fun isDeviceFreeformCapable(): Boolean {
        val feature = packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        val devSetting = runCatching {
            android.provider.Settings.Global.getInt(
                context.contentResolver,
                "enable_freeform_support",
                0,
            ) == 1
        }.getOrDefault(false)
        return feature || devSetting
    }

    private fun isActivityResizeable(activityInfo: ActivityInfo, appInfo: ApplicationInfo): Boolean {
        val forceResizable = runCatching {
            android.provider.Settings.Global.getInt(context.contentResolver, "force_resizable_activities", 0) == 1 ||
                android.provider.Settings.Global.getInt(context.contentResolver, "enable_non_resizable_multi_window", 0) == 1
        }.getOrDefault(false)
        if (forceResizable) return true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // On Android 12+, apps are multi-window eligible unless explicitly opted out or non-resizeable
            return try {
                val resizeModeField = ActivityInfo::class.java.getField("resizeMode")
                val mode = resizeModeField.getInt(activityInfo)
                // RESIZE_MODE_UNRESIZEABLE == 0
                mode != 0
            } catch (_: Throwable) {
                (appInfo.flags and ApplicationInfo.FLAG_SUPPORTS_SCREEN_DENSITIES) != 0 || true
            }
        }
        return true
    }

    private fun resolveCategoryLabel(appInfo: ApplicationInfo): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return "Application"
        return when (appInfo.category) {
            ApplicationInfo.CATEGORY_GAME -> "Game"
            ApplicationInfo.CATEGORY_AUDIO -> "Music & Audio"
            ApplicationInfo.CATEGORY_VIDEO -> "Video & Media"
            ApplicationInfo.CATEGORY_IMAGE -> "Photography"
            ApplicationInfo.CATEGORY_SOCIAL -> "Social"
            ApplicationInfo.CATEGORY_NEWS -> "News & Reading"
            ApplicationInfo.CATEGORY_MAPS -> "Maps & Travel"
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity"
            else -> "Utility"
        }
    }

    private fun drawableToCompactBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val existing = drawable.bitmap
            if (existing.width <= sizePx && existing.height <= sizePx) {
                return existing
            }
            return Bitmap.createScaledBitmap(existing, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
