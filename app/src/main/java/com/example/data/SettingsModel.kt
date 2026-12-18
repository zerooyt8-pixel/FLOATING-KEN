package com.example.data

enum class ThemeStyle(val displayName: String) {
    OBSIDIAN_BLACK("Obsidian Black"),
    ESPRESSO_BROWN("Espresso Brown"),
}

enum class SidebarEdge(val displayName: String) {
    LEFT("Left Edge (Swipe →)"),
    RIGHT("Right Edge (Swipe ←)"),
}

enum class SidebarStyle(val displayName: String) {
    MODERN_GLASS("2-Column Grid"),
    COMPACT_PILL("Compact List"),
}

enum class HandleSize(val displayName: String, val heightDp: Int, val widthDp: Int) {
    SMALL("Short", 78, 22),
    MEDIUM("Medium", 116, 24),
    LARGE("Tall", 156, 26),
}

enum class AnimationSpeed(val displayName: String, val durationMs: Int) {
    FAST("Fast", 140),
    NORMAL("Normal", 220),
    SMOOTH("Smooth", 320),
}

enum class WindowSizePreset(val displayName: String, val widthRatio: Float, val heightRatio: Float) {
    COMPACT("Compact", 0.70f, 0.46f),
    MEDIUM("Medium", 0.82f, 0.56f),
    LARGE("Large", 0.92f, 0.68f),
    CUSTOM("Custom", 0.82f, 0.56f),
}

enum class WindowPositionMode(val displayName: String) {
    REMEMBER_LAST("Remember Last Position"),
    CENTERED("Center of Screen"),
    TOP_HALF("Upper Half"),
}

data class FloatingKenSettings(
    val floatingEnabled: Boolean = false,
    val themeStyle: ThemeStyle = ThemeStyle.OBSIDIAN_BLACK,
    val sidebarEdge: SidebarEdge = SidebarEdge.RIGHT,
    val sidebarStyle: SidebarStyle = SidebarStyle.MODERN_GLASS,
    val showHandle: Boolean = true,
    val handleSize: HandleSize = HandleSize.MEDIUM,
    val handleOpacity: Float = 0.65f,
    val handleVerticalBias: Float = 0.46f,
    val gestureSensitivityDp: Int = 20,
    val animationSpeed: AnimationSpeed = AnimationSpeed.NORMAL,
    val autoCloseSidebar: Boolean = true,
    val defaultWindowSize: WindowSizePreset = WindowSizePreset.MEDIUM,
    val windowPositionMode: WindowPositionMode = WindowPositionMode.REMEMBER_LAST,
    val resizableWindowEnabled: Boolean = true,
    val alwaysOnTopControlEnabled: Boolean = true,
    val showFloatingDockOnLaunch: Boolean = false,
    val keepFloatingWindowOnTop: Boolean = true,
    val preventFullscreenAutoLaunch: Boolean = true,
    val developerFreeformConfirmedByUser: Boolean = false,
    val autoRefreshApps: Boolean = true,
    val windowOpacity: Float = 0.96f,
    val lastWindowLeftPx: Int = -1,
    val lastWindowTopPx: Int = -1,
    val lastWindowWidthPx: Int = -1,
    val lastWindowHeightPx: Int = -1,
    val activeFloatingSession: Boolean = false,
    val activeFloatingPkg: String = "",
    val activeFloatingAppName: String = "",
    val activeFloatingUrl: String = "https://www.google.com",
    val activeFloatingMinimized: Boolean = false,
)
