package com.nexustools.genericui.linux.titlebar

/**
 * 4-way title text alignment matching GTK/GNOME, KWin Breeze, Xfwm4, Muffin, and Marco.
 */
enum class LinuxTitleBarTitleAlignment {
    LEFT,
    CENTER,
    CENTER_FULL_WIDTH,
    RIGHT
}

/**
 * Configurable mouse/scroll action bindings on the window titlebar.
 */
enum class LinuxTitleBarAction {
    NONE,
    TOGGLE_MAXIMIZE,
    TOGGLE_MAXIMIZE_HORIZONTALLY,
    TOGGLE_MAXIMIZE_VERTICALLY,
    TOGGLE_SHADE,
    MINIMIZE,
    LOWER,
    MENU,
    CLOSE
}

/**
 * OS-configured titlebar click/scroll action bindings.
 */
data class LinuxTitleBarActionBindings(
    val doubleClick: LinuxTitleBarAction = LinuxTitleBarAction.TOGGLE_MAXIMIZE,
    val middleClick: LinuxTitleBarAction = LinuxTitleBarAction.LOWER,
    val rightClick: LinuxTitleBarAction = LinuxTitleBarAction.MENU,
    val scrollWheel: LinuxTitleBarAction = LinuxTitleBarAction.NONE,
    val closeOnDoubleClickOnMenu: Boolean = true
)

/**
 * Complete resolved Linux titlebar profile including WM detection result, replicability flag,
 * explicit diagnostic [fallbackReason] when non-replicable, button placement, palette, metrics,
 * typography/scale/RTL settings, action bindings, and optional Xfwm4 pixmap sprites.
 */
data class LinuxTitleBarProfile(
    val wmType: LinuxWmType,
    val themeFamily: LinuxTitleBarThemeFamily,
    val themeName: String,
    val isReplicable: Boolean,
    val fallbackReason: String?,
    val leftButtons: List<LinuxTitleButtonKind>,
    val rightButtons: List<LinuxTitleButtonKind>,
    val palette: LinuxTitleBarPalette,
    val metrics: LinuxTitleBarMetrics,
    val xfwm4Assets: LinuxXfwm4ThemeAssets? = null,
    val titleFontFamily: String? = null,
    val titleFontSizePx: Float = metrics.fontSizePx,
    val titleFontWeight: Int = if (metrics.fontBold) 700 else 400,
    val textScalingFactor: Float = 1f,
    val displayScaleFactor: Float = 1f,
    val titleAlignment: LinuxTitleBarTitleAlignment = if (metrics.centerTitle) {
        LinuxTitleBarTitleAlignment.CENTER
    } else {
        LinuxTitleBarTitleAlignment.LEFT
    },
    val isRtl: Boolean = false,
    val actionBindings: LinuxTitleBarActionBindings = LinuxTitleBarActionBindings(),
    val iconThemeName: String? = null,
    val dialogsUseHeader: Boolean = false,
    val accentKey: String? = null,
    val kdeGlobalsSections: Map<String, Map<String, String>> = emptyMap(),
    val breezeRcSections: Map<String, Map<String, String>> = emptyMap()
)
