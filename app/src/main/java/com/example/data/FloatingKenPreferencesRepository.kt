package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

val Context.floatingKenDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "floating_ken_preferences"
)

class FloatingKenPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {

    private object Keys {
        val PINNED_PACKAGES_ORDERED = stringPreferencesKey("pinned_packages_ordered")
        val FLOATING_ENABLED = booleanPreferencesKey("floating_enabled")
        val THEME_STYLE = stringPreferencesKey("theme_style")
        val SIDEBAR_EDGE = stringPreferencesKey("sidebar_edge")
        val SIDEBAR_STYLE = stringPreferencesKey("sidebar_style")
        val SHOW_HANDLE = booleanPreferencesKey("show_handle")
        val HANDLE_SIZE = stringPreferencesKey("handle_size")
        val HANDLE_OPACITY = floatPreferencesKey("handle_opacity")
        val HANDLE_VERTICAL_BIAS = floatPreferencesKey("handle_vertical_bias")
        val GESTURE_SENSITIVITY_DP = intPreferencesKey("gesture_sensitivity_dp")
        val ANIMATION_SPEED = stringPreferencesKey("animation_speed")
        val AUTO_CLOSE_SIDEBAR = booleanPreferencesKey("auto_close_sidebar")
        val DEFAULT_WINDOW_SIZE = stringPreferencesKey("default_window_size")
        val WINDOW_POSITION_MODE = stringPreferencesKey("window_position_mode")
        val RESIZABLE_WINDOW_ENABLED = booleanPreferencesKey("resizable_window_enabled")
        val ALWAYS_ON_TOP_CONTROL = booleanPreferencesKey("always_on_top_control")
        val SHOW_DOCK_ON_LAUNCH = booleanPreferencesKey("show_dock_on_launch")
        val KEEP_FLOATING_ON_TOP = booleanPreferencesKey("keep_floating_on_top")
        val PREVENT_FULLSCREEN_AUTO = booleanPreferencesKey("prevent_fullscreen_auto")
        val DEV_FREEFORM_CONFIRMED = booleanPreferencesKey("dev_freeform_confirmed")
        val AUTO_REFRESH_APPS = booleanPreferencesKey("auto_refresh_apps")
        val HIDDEN_TRIGGER_PACKAGES = stringPreferencesKey("hidden_trigger_packages")
        val WINDOW_OPACITY = floatPreferencesKey("window_opacity")
        val LAST_WINDOW_LEFT = intPreferencesKey("last_window_left")
        val LAST_WINDOW_TOP = intPreferencesKey("last_window_top")
        val LAST_WINDOW_WIDTH = intPreferencesKey("last_window_width")
        val LAST_WINDOW_HEIGHT = intPreferencesKey("last_window_height")
        val ACTIVE_FLOATING_SESSION = booleanPreferencesKey("active_floating_session")
        val ACTIVE_FLOATING_PKG = stringPreferencesKey("active_floating_pkg")
        val ACTIVE_FLOATING_APP_NAME = stringPreferencesKey("active_floating_app_name")
        val ACTIVE_FLOATING_URL = stringPreferencesKey("active_floating_url")
        val ACTIVE_FLOATING_MINIMIZED = booleanPreferencesKey("active_floating_minimized")
    }

    private val safePreferences: Flow<Preferences> = dataStore.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    val pinnedPackagesFlow: Flow<List<String>> = safePreferences.map { prefs ->
        decodePinnedPackages(prefs[Keys.PINNED_PACKAGES_ORDERED])
    }

    val hiddenTriggerPackagesFlow: Flow<Set<String>> = safePreferences.map { prefs ->
        decodePinnedPackages(prefs[Keys.HIDDEN_TRIGGER_PACKAGES]).toSet()
    }

    val settingsFlow: Flow<FloatingKenSettings> = safePreferences.map { prefs ->
        FloatingKenSettings(
            floatingEnabled = prefs[Keys.FLOATING_ENABLED] ?: false,
            themeStyle = enumValueOrDefault(prefs[Keys.THEME_STYLE], ThemeStyle.OBSIDIAN_BLACK),
            sidebarEdge = enumValueOrDefault(prefs[Keys.SIDEBAR_EDGE], SidebarEdge.RIGHT),
            sidebarStyle = enumValueOrDefault(prefs[Keys.SIDEBAR_STYLE], SidebarStyle.MODERN_GLASS),
            showHandle = prefs[Keys.SHOW_HANDLE] ?: true,
            handleSize = enumValueOrDefault(prefs[Keys.HANDLE_SIZE], HandleSize.MEDIUM),
            handleOpacity = (prefs[Keys.HANDLE_OPACITY] ?: 0.65f).coerceIn(0.15f, 1.0f),
            handleVerticalBias = (prefs[Keys.HANDLE_VERTICAL_BIAS] ?: 0.46f).coerceIn(0.15f, 0.85f),
            gestureSensitivityDp = (prefs[Keys.GESTURE_SENSITIVITY_DP] ?: 20).coerceIn(12, 64),
            animationSpeed = enumValueOrDefault(prefs[Keys.ANIMATION_SPEED], AnimationSpeed.NORMAL),
            autoCloseSidebar = prefs[Keys.AUTO_CLOSE_SIDEBAR] ?: true,
            defaultWindowSize = enumValueOrDefault(prefs[Keys.DEFAULT_WINDOW_SIZE], WindowSizePreset.MEDIUM),
            windowPositionMode = enumValueOrDefault(prefs[Keys.WINDOW_POSITION_MODE], WindowPositionMode.REMEMBER_LAST),
            resizableWindowEnabled = prefs[Keys.RESIZABLE_WINDOW_ENABLED] ?: true,
            alwaysOnTopControlEnabled = prefs[Keys.ALWAYS_ON_TOP_CONTROL] ?: true,
            showFloatingDockOnLaunch = prefs[Keys.SHOW_DOCK_ON_LAUNCH] ?: false,
            keepFloatingWindowOnTop = prefs[Keys.KEEP_FLOATING_ON_TOP] ?: true,
            preventFullscreenAutoLaunch = prefs[Keys.PREVENT_FULLSCREEN_AUTO] ?: true,
            developerFreeformConfirmedByUser = prefs[Keys.DEV_FREEFORM_CONFIRMED] ?: false,
            autoRefreshApps = prefs[Keys.AUTO_REFRESH_APPS] ?: true,
            windowOpacity = (prefs[Keys.WINDOW_OPACITY] ?: 0.96f).coerceIn(0.45f, 1.0f),
            lastWindowLeftPx = prefs[Keys.LAST_WINDOW_LEFT] ?: -1,
            lastWindowTopPx = prefs[Keys.LAST_WINDOW_TOP] ?: -1,
            lastWindowWidthPx = prefs[Keys.LAST_WINDOW_WIDTH] ?: -1,
            lastWindowHeightPx = prefs[Keys.LAST_WINDOW_HEIGHT] ?: -1,
            activeFloatingSession = prefs[Keys.ACTIVE_FLOATING_SESSION] ?: false,
            activeFloatingPkg = prefs[Keys.ACTIVE_FLOATING_PKG] ?: "",
            activeFloatingAppName = prefs[Keys.ACTIVE_FLOATING_APP_NAME] ?: "",
            activeFloatingUrl = prefs[Keys.ACTIVE_FLOATING_URL] ?: "https://www.google.com",
            activeFloatingMinimized = prefs[Keys.ACTIVE_FLOATING_MINIMIZED] ?: false,
        )
    }

    suspend fun pinApp(packageName: String) {
        val clean = packageName.trim()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            val current = decodePinnedPackages(prefs[Keys.PINNED_PACKAGES_ORDERED]).toMutableList()
            if (!current.contains(clean)) {
                current.add(clean)
                prefs[Keys.PINNED_PACKAGES_ORDERED] = encodePinnedPackages(current)
            }
        }
    }

    suspend fun unpinApp(packageName: String) {
        val clean = packageName.trim()
        dataStore.edit { prefs ->
            val current = decodePinnedPackages(prefs[Keys.PINNED_PACKAGES_ORDERED]).toMutableList()
            if (current.remove(clean)) {
                prefs[Keys.PINNED_PACKAGES_ORDERED] = encodePinnedPackages(current)
            }
        }
    }

    suspend fun togglePinApp(packageName: String): Boolean {
        val clean = packageName.trim()
        if (clean.isEmpty()) return false
        var nowPinned = false
        dataStore.edit { prefs ->
            val current = decodePinnedPackages(prefs[Keys.PINNED_PACKAGES_ORDERED]).toMutableList()
            if (current.contains(clean)) {
                current.remove(clean)
                nowPinned = false
            } else {
                current.add(clean)
                nowPinned = true
            }
            prefs[Keys.PINNED_PACKAGES_ORDERED] = encodePinnedPackages(current)
        }
        return nowPinned
    }

    suspend fun retainInstalledPackages(installedPackages: Set<String>) {
        dataStore.edit { prefs ->
            val current = decodePinnedPackages(prefs[Keys.PINNED_PACKAGES_ORDERED])
            val filtered = current.filter { installedPackages.contains(it) }
            if (filtered.size != current.size) {
                prefs[Keys.PINNED_PACKAGES_ORDERED] = encodePinnedPackages(filtered)
            }
        }
    }

    suspend fun setFloatingEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.FLOATING_ENABLED] = enabled }
    }

    suspend fun updateThemeStyle(style: ThemeStyle) {
        dataStore.edit { it[Keys.THEME_STYLE] = style.name }
    }

    suspend fun updateSidebarEdge(edge: SidebarEdge) {
        dataStore.edit { it[Keys.SIDEBAR_EDGE] = edge.name }
    }

    suspend fun updateSidebarStyle(style: SidebarStyle) {
        dataStore.edit { it[Keys.SIDEBAR_STYLE] = style.name }
    }

    suspend fun updateShowHandle(show: Boolean) {
        dataStore.edit { it[Keys.SHOW_HANDLE] = show }
    }

    suspend fun updateHandleSize(size: HandleSize) {
        dataStore.edit { it[Keys.HANDLE_SIZE] = size.name }
    }

    suspend fun updateHandleOpacity(opacity: Float) {
        dataStore.edit { it[Keys.HANDLE_OPACITY] = opacity.coerceIn(0.15f, 1.0f) }
    }

    suspend fun updateHandleVerticalBias(bias: Float) {
        dataStore.edit { it[Keys.HANDLE_VERTICAL_BIAS] = bias.coerceIn(0.15f, 0.85f) }
    }

    suspend fun updateGestureSensitivity(dp: Int) {
        dataStore.edit { it[Keys.GESTURE_SENSITIVITY_DP] = dp.coerceIn(12, 64) }
    }

    suspend fun updateAnimationSpeed(speed: AnimationSpeed) {
        dataStore.edit { it[Keys.ANIMATION_SPEED] = speed.name }
    }

    suspend fun updateAutoCloseSidebar(autoClose: Boolean) {
        dataStore.edit { it[Keys.AUTO_CLOSE_SIDEBAR] = autoClose }
    }

    suspend fun updateDefaultWindowSize(preset: WindowSizePreset) {
        dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_WINDOW_SIZE] = preset.name
            if (preset != WindowSizePreset.CUSTOM) {
                // Apply preset size immediately while keeping saved (left, top) window position
                prefs[Keys.LAST_WINDOW_WIDTH] = -1
                prefs[Keys.LAST_WINDOW_HEIGHT] = -1
            }
        }
    }

    suspend fun updateWindowPositionMode(mode: WindowPositionMode) {
        dataStore.edit { it[Keys.WINDOW_POSITION_MODE] = mode.name }
    }

    suspend fun updateResizableWindow(enabled: Boolean) {
        dataStore.edit { it[Keys.RESIZABLE_WINDOW_ENABLED] = enabled }
    }

    suspend fun updateAlwaysOnTopControl(enabled: Boolean) {
        dataStore.edit { it[Keys.ALWAYS_ON_TOP_CONTROL] = enabled }
    }

    suspend fun updateShowFloatingDockOnLaunch(show: Boolean) {
        dataStore.edit { it[Keys.SHOW_DOCK_ON_LAUNCH] = show }
    }

    suspend fun updateKeepFloatingWindowOnTop(keepOnTop: Boolean) {
        dataStore.edit { it[Keys.KEEP_FLOATING_ON_TOP] = keepOnTop }
    }

    suspend fun toggleHiddenTriggerPackage(packageName: String) {
        val clean = packageName.trim()
        if (clean.isEmpty()) return
        dataStore.edit { prefs ->
            val current = decodePinnedPackages(prefs[Keys.HIDDEN_TRIGGER_PACKAGES]).toMutableList()
            if (current.contains(clean)) current.remove(clean) else current.add(clean)
            prefs[Keys.HIDDEN_TRIGGER_PACKAGES] = encodePinnedPackages(current)
        }
    }

    suspend fun updatePreventFullscreenAutoLaunch(prevent: Boolean) {
        dataStore.edit { it[Keys.PREVENT_FULLSCREEN_AUTO] = prevent }
    }

    suspend fun updateDeveloperFreeformConfirmed(confirmed: Boolean) {
        dataStore.edit { it[Keys.DEV_FREEFORM_CONFIRMED] = confirmed }
    }

    suspend fun updateAutoRefreshApps(autoRefresh: Boolean) {
        dataStore.edit { it[Keys.AUTO_REFRESH_APPS] = autoRefresh }
    }

    suspend fun updateWindowOpacity(opacity: Float) {
        dataStore.edit { it[Keys.WINDOW_OPACITY] = opacity.coerceIn(0.45f, 1.0f) }
    }

    suspend fun saveWindowBounds(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        markCustomSize: Boolean = false,
        ensureRememberPosition: Boolean = false,
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_WINDOW_LEFT] = left
            prefs[Keys.LAST_WINDOW_TOP] = top
            prefs[Keys.LAST_WINDOW_WIDTH] = width
            prefs[Keys.LAST_WINDOW_HEIGHT] = height
            if (markCustomSize) {
                prefs[Keys.DEFAULT_WINDOW_SIZE] = WindowSizePreset.CUSTOM.name
            }
            if (ensureRememberPosition) {
                prefs[Keys.WINDOW_POSITION_MODE] = WindowPositionMode.REMEMBER_LAST.name
            }
        }
    }

    suspend fun updateCustomWindowSize(widthPx: Int, heightPx: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_WINDOW_WIDTH] = widthPx.coerceAtLeast(180)
            prefs[Keys.LAST_WINDOW_HEIGHT] = heightPx.coerceAtLeast(200)
            prefs[Keys.DEFAULT_WINDOW_SIZE] = WindowSizePreset.CUSTOM.name
        }
    }

    suspend fun resetWindowBounds() {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_WINDOW_LEFT] = -1
            prefs[Keys.LAST_WINDOW_TOP] = -1
            prefs[Keys.LAST_WINDOW_WIDTH] = -1
            prefs[Keys.LAST_WINDOW_HEIGHT] = -1
            prefs[Keys.DEFAULT_WINDOW_SIZE] = WindowSizePreset.MEDIUM.name
            prefs[Keys.WINDOW_POSITION_MODE] = WindowPositionMode.REMEMBER_LAST.name
        }
    }

    suspend fun saveActiveFloatingSession(
        packageName: String,
        appName: String,
        url: String,
        minimized: Boolean,
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_FLOATING_SESSION] = true
            prefs[Keys.ACTIVE_FLOATING_PKG] = packageName
            prefs[Keys.ACTIVE_FLOATING_APP_NAME] = appName
            prefs[Keys.ACTIVE_FLOATING_URL] = url
            prefs[Keys.ACTIVE_FLOATING_MINIMIZED] = minimized
        }
    }

    suspend fun updateActiveFloatingUrl(url: String) {
        dataStore.edit { prefs ->
            if (prefs[Keys.ACTIVE_FLOATING_SESSION] == true) {
                prefs[Keys.ACTIVE_FLOATING_URL] = url
            }
        }
    }

    suspend fun updateActiveFloatingMinimized(minimized: Boolean) {
        dataStore.edit { prefs ->
            if (prefs[Keys.ACTIVE_FLOATING_SESSION] == true) {
                prefs[Keys.ACTIVE_FLOATING_MINIMIZED] = minimized
            }
        }
    }

    suspend fun clearActiveFloatingSession() {
        dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_FLOATING_SESSION] = false
            prefs[Keys.ACTIVE_FLOATING_MINIMIZED] = false
        }
    }

    internal fun decodePinnedPackages(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val dedup = LinkedHashSet<String>()
        raw.split('|')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { dedup.add(it) }
        return dedup.toList()
    }

    internal fun encodePinnedPackages(packages: List<String>): String {
        val dedup = LinkedHashSet<String>()
        packages.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { dedup.add(it) }
        return dedup.joinToString("|")
    }

    private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }
}
