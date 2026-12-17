package com.nexustools.genericui.swing

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.AbstractContainerNativeImpl
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.style.theme.ThemeConfig
import com.nexustools.genericui.window.IWindow
import com.nexustools.knode.codecs.BinaryPlist
import java.awt.AWTError
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.GraphicsEnvironment
import java.awt.HeadlessException
import java.awt.Toolkit
import java.awt.Window
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.locks.ReentrantLock
import javax.swing.SwingUtilities
import javax.swing.UIManager
import javax.swing.UnsupportedLookAndFeelException
import kotlin.concurrent.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * Java Swing [ApplicationNativeImpl] (`:desktop:swing`).
 */
class SwingApplicationImpl : ApplicationNativeImpl<String> {
    override val nativeApplication: String = "SwingApplication"
    private var themeMode: ThemeMode = ThemeMode.AUTO
    private var themeColorHex: String? = null
    private var themeConfig: ThemeConfig = BootstrapColorPalette.activeThemeConfig
    private val windows = mutableListOf<IWindow>()
    private var running: Boolean = false
    private var disposed: Boolean = false

    init {
        ensureSystemLookAndFeelAndThemeInitialized()
    }

    override val isDisposed: Boolean
        get() = disposed

    override fun detectSystemThemeMode(): ThemeMode =
        SystemThemeDetector.overrideDetectedTheme?.takeIf { !it.isAuto } ?: detectJvmSystemTheme()

    override fun setThemeMode(mode: ThemeMode) {
        themeMode = mode
        installSwingThemeDetector()
        val effective = SystemThemeDetector.resolveTheme(mode)
        val isDark = effective == ThemeMode.DARK
        applySwingThemeDefaults(isDark, themeConfig)
        refreshRegisteredWindows()
    }

    override fun getThemeMode(): ThemeMode = themeMode

    override fun setThemeColor(colorHex: String?) {
        themeColorHex = colorHex
        refreshRegisteredWindows()
    }

    override fun getThemeColor(): String? = themeColorHex

    override fun setThemeConfig(config: ThemeConfig) {
        themeConfig = config
        GenericUI.defaultThemeConfig = config
        if (config.mode != ThemeMode.AUTO) {
            themeMode = config.mode
        }
        val effective = SystemThemeDetector.resolveTheme(themeMode)
        val isDark = effective == ThemeMode.DARK
        applySwingThemeDefaults(isDark, config)
        refreshRegisteredWindows()
    }

    override fun getThemeConfig(): ThemeConfig = themeConfig

    fun registerWindow(window: IWindow) {
        if (!windows.contains(window)) windows.add(window)
    }

    fun unregisterWindow(window: IWindow) {
        windows.remove(window)
    }

    fun getWindows(): List<IWindow> = windows.toList()

    private fun refreshRegisteredWindows() {
        val visited = Collections.newSetFromMap(IdentityHashMap<Component, Boolean>())
        fun refreshIfUnseen(comp: Component?) {
            if (comp != null && visited.add(comp)) {
                refreshWindowComponentTree(comp)
            }
        }
        for (win in windows.toList()) {
            val native = (win as? com.nexustools.genericui.core.AbstractComponent)?.nativeImpl
            refreshIfUnseen(native?.nativeWidget as? Component)
            refreshIfUnseen((native as? SwingWindowImpl)?.getMenuBarComponent())
        }
        val mainWin = Application.current?.mainWindow
        if (mainWin != null) {
            refreshIfUnseen(mainWin.nativeImpl?.nativeWidget as? Component)
            refreshIfUnseen((mainWin.nativeImpl as? SwingWindowImpl)?.getMenuBarComponent())
        }
        for (winImpl in snapshotTrackedWindows()) {
            if (winImpl.isDisposed) continue
            refreshIfUnseen(winImpl.jFrame ?: winImpl.nativeWidget)
            refreshIfUnseen(winImpl.nativeWidget)
            refreshIfUnseen(winImpl.getMenuBarComponent())
        }
    }

    override fun runEventLoop(onStarted: () -> Unit) {
        running = true
        onStarted()
        if (interactiveSwingGuiEnabled &&
            !GraphicsEnvironment.isHeadless() &&
            windows.isEmpty() &&
            SwingSystemTrayImpl.hasActiveTray()
        ) {
            headlessLoopLock.withLock {
                while (running && !disposed && windows.isEmpty() && SwingSystemTrayImpl.hasActiveTray()) {
                    headlessLoopCondition.await()
                }
            }
        }
    }

    override fun exitApplication(exitCode: Int) {
        running = false
        SwingSystemTrayImpl.disposeAll()
        windows.toList().forEach { it.close() }
        windows.clear()
        wakeHeadlessWaiters()
    }

    fun isRunning(): Boolean = running

    override fun dispose() {
        running = false
        disposed = true
        SwingSystemTrayImpl.disposeAll()
        windows.toList().forEach {
            try {
                it.close()
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                System.err.println("SwingApplicationImpl: failed closing window during dispose: ${ex.message}")
            }
        }
        windows.clear()
        wakeHeadlessWaiters()
    }

    companion object {
        @Volatile
        var interactiveSwingGuiEnabled: Boolean = false

        internal val isInteractiveSwingDisplayEnabled: Boolean
            get() = interactiveSwingGuiEnabled && !GraphicsEnvironment.isHeadless()

        private val headlessLoopLock = ReentrantLock()
        private val headlessLoopCondition = headlessLoopLock.newCondition()
        private val trackedWindowImpls = WeakHashMap<SwingWindowImpl, Boolean>()

        internal fun trackWindowImpl(win: SwingWindowImpl) {
            synchronized(trackedWindowImpls) {
                trackedWindowImpls[win] = java.lang.Boolean.TRUE
            }
        }

        internal fun untrackWindowImpl(win: SwingWindowImpl) {
            synchronized(trackedWindowImpls) {
                trackedWindowImpls.remove(win)
            }
        }

        internal fun snapshotTrackedWindows(): List<SwingWindowImpl> = synchronized(trackedWindowImpls) {
            trackedWindowImpls.keys.toList()
        }

        fun refreshWindowComponentTree(root: Component?) {
            if (root == null) return
            try {
                SwingUtilities.updateComponentTreeUI(root)
            } catch (ex: HeadlessException) {
                System.err.println("SwingApplicationImpl: component UI update skipped in headless environment: ${ex.message}")
            } catch (ex: RuntimeException) {
                System.err.println("SwingApplicationImpl: failed updating component tree UI: ${ex.message}")
            }
            repaintComponentHierarchy(root)
        }

        internal fun wakeHeadlessWaiters() {
            headlessLoopLock.withLock {
                headlessLoopCondition.signalAll()
            }
        }

        private val NATIVE_CONTROL_PRESERVED_KEYS = listOf(
            "Button.background",
            "Button.foreground",
            "Button.border",
            "ToggleButton.background",
            "ToggleButton.foreground",
            "ToggleButton.border",
            "ComboBox.background",
            "ComboBox.foreground",
            "ComboBox.border",
            "ProgressBar.background",
            "ProgressBar.foreground",
            "ProgressBar.border",
            "ScrollBar.background",
            "ScrollBar.thumb",
            "ScrollBar.track",
            "ScrollBar.border"
        )

        private val lookAndFeelLock = Any()

        @Volatile
        private var lookAndFeelInstalled: Boolean = false

        @Volatile
        private var nativeDefaultsCaptured: Boolean = false

        @Volatile
        private var pristineLafPanelBackground: Color? = null

        private val pristineNativeControlDefaults = linkedMapOf<String, Any?>()

        @Volatile
        private var cachedSystemTheme: ThemeMode? = null

        @Volatile
        private var cachedSystemThemeTimestampMs: Long = 0L

        private const val SYSTEM_THEME_CACHE_TTL_MS: Long = 5_000L

        internal fun isMacOs(osName: String = System.getProperty("os.name").orEmpty()): Boolean {
            val lower = osName.lowercase()
            return "mac" in lower || "darwin" in lower
        }

        internal fun isWindowsOs(osName: String = System.getProperty("os.name").orEmpty()): Boolean =
            "win" in osName.lowercase()

        internal fun isLinuxOs(osName: String = System.getProperty("os.name").orEmpty()): Boolean {
            val lower = osName.lowercase()
            return "linux" in lower || "nix" in lower || "nux" in lower || "aix" in lower || "bsd" in lower
        }

        internal fun resolvePreferredSystemLafClassName(
            osName: String,
            systemLafClassName: String?,
            gtkLafClassName: String? = findInstalledGtkLookAndFeelClassName()
        ): String? {
            val trimmed = systemLafClassName?.trim()?.takeIf { it.isNotEmpty() }
            if (isLinuxOs(osName) && !gtkLafClassName.isNullOrBlank()) {
                val isCrossPlatformMetal = trimmed == null ||
                    "MetalLookAndFeel" in trimmed ||
                    "CrossPlatform" in trimmed
                if (isCrossPlatformMetal) {
                    return gtkLafClassName
                }
            }
            return trimmed
        }

        internal fun parseMacOsGlobalPreferencesPlist(bytes: ByteArray): ThemeMode? {
            val root = BinaryPlist.decodeValueOrNull(bytes) ?: return null
            val style = root["AppleInterfaceStyle"]?.asString()?.trim().orEmpty()
            return if (style.contains("dark", ignoreCase = true)) ThemeMode.DARK else ThemeMode.LIGHT
        }

        internal fun parseGtkSettingsIni(content: String?): ThemeMode? {
            if (content.isNullOrBlank()) return null
            var preferDark: Boolean? = null
            var themeNameDark: Boolean? = null
            for (rawLine in content.lineSequence()) {
                val line = rawLine.trim()
                if (line.startsWith("#") || line.startsWith(";") || line.startsWith("[")) continue
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substring(0, eq).trim()
                val value = line.substring(eq + 1).trim().trim('"', '\'')
                if (key.equals("gtk-application-prefer-dark-theme", ignoreCase = true)) {
                    preferDark = value.equals("true", ignoreCase = true) || value == "1"
                } else if (key.equals("gtk-theme-name", ignoreCase = true)) {
                    if (value.contains("dark", ignoreCase = true)) {
                        themeNameDark = true
                    } else if (value.isNotEmpty()) {
                        themeNameDark = false
                    }
                }
            }
            return when {
                preferDark == true || themeNameDark == true -> ThemeMode.DARK
                preferDark == false || themeNameDark == false -> ThemeMode.LIGHT
                else -> null
            }
        }

        internal fun parseKdeGlobalsTheme(content: String?): ThemeMode? {
            if (content.isNullOrBlank()) return null
            for (rawLine in content.lineSequence()) {
                val line = rawLine.trim()
                if (line.startsWith("#") || line.startsWith("[")) continue
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substring(0, eq).trim()
                val value = line.substring(eq + 1).trim()
                if (key.equals("ColorScheme", ignoreCase = true) ||
                    key.equals("LookAndFeelPackage", ignoreCase = true)
                ) {
                    if (value.contains("dark", ignoreCase = true)) {
                        return ThemeMode.DARK
                    }
                    if (value.contains("light", ignoreCase = true) ||
                        value.equals("Breeze", ignoreCase = true)
                    ) {
                        return ThemeMode.LIGHT
                    }
                }
            }
            return null
        }

        internal fun resetSystemThemeCacheForTests() {
            cachedSystemTheme = null
            cachedSystemThemeTimestampMs = 0L
        }

        internal fun findInstalledGtkLookAndFeelClassName(): String? =
            UIManager.getInstalledLookAndFeels()
                .firstOrNull { info ->
                    info.name.contains("GTK", ignoreCase = true) ||
                        info.className.endsWith(".GTKLookAndFeel")
                }
                ?.className

        private fun capturePristineNativeControlDefaults() {
            if (nativeDefaultsCaptured) return
            nativeDefaultsCaptured = true
            val defaults = UIManager.getLookAndFeelDefaults()
            pristineLafPanelBackground = defaults.getColor("Panel.background") ?: UIManager.getColor("Panel.background")
            for (key in NATIVE_CONTROL_PRESERVED_KEYS) {
                pristineNativeControlDefaults[key] = defaults[key] ?: UIManager.get(key)
            }
        }

        private fun restorePristineNativeControlDefaults() {
            if (!nativeDefaultsCaptured) return
            for ((key, value) in pristineNativeControlDefaults) {
                if (value != null) {
                    UIManager.put(key, value)
                }
            }
        }

        private fun detectThemeFromLafDefaults(): ThemeMode? {
            val panelBg = pristineLafPanelBackground ?: return null
            val luma = (0.2126 * panelBg.red + 0.7152 * panelBg.green + 0.0722 * panelBg.blue) / 255.0
            return if (luma < 0.45) ThemeMode.DARK else ThemeMode.LIGHT
        }

        /**
         * Idempotently sets platform appearance properties (including macOS `apple.awt.application.appearance=system`),
         * installs Swing's native System Look-and-Feel (falling back to Linux `GTKLookAndFeel` even when
         * `sun.desktop != "gnome"`), registers the OS theme detector, and applies resolved `ThemeMode.AUTO`
         * defaults before any `JComponent` is constructed.
         */
        fun ensureSystemLookAndFeelAndThemeInitialized() {
            installSystemLookAndFeelOnce()
            installSwingThemeDetector()
            val resolved = SystemThemeDetector.resolveTheme(BootstrapColorPalette.activeThemeConfig.mode)
            applySwingThemeDefaults(
                isDark = resolved == ThemeMode.DARK,
                config = BootstrapColorPalette.activeThemeConfig
            )
        }

        fun installSystemLookAndFeelOnce() {
            synchronized(lookAndFeelLock) {
                if (lookAndFeelInstalled) return
                lookAndFeelInstalled = true
                val osName = System.getProperty("os.name").orEmpty()
                if (isMacOs(osName) && System.getProperty("apple.awt.application.appearance").isNullOrBlank()) {
                    System.setProperty("apple.awt.application.appearance", "system")
                }
                val systemLaf = try {
                    UIManager.getSystemLookAndFeelClassName()
                } catch (ex: SecurityException) {
                    System.err.println("SwingApplicationImpl: system LAF query denied: ${ex.message}")
                    null
                } catch (err: AWTError) {
                    System.err.println("SwingApplicationImpl: toolkit error querying system LAF: ${err.message}")
                    null
                }
                val preferredLaf = resolvePreferredSystemLafClassName(
                    osName = osName,
                    systemLafClassName = systemLaf,
                    gtkLafClassName = if (isLinuxOs(osName)) findInstalledGtkLookAndFeelClassName() else null
                )
                var installed = false
                if (!preferredLaf.isNullOrBlank()) {
                    installed = try {
                        UIManager.setLookAndFeel(preferredLaf)
                        true
                    } catch (ex: UnsupportedLookAndFeelException) {
                        System.err.println("SwingApplicationImpl: unsupported LAF '$preferredLaf': ${ex.message}")
                        false
                    } catch (ex: ClassNotFoundException) {
                        System.err.println("SwingApplicationImpl: LAF class '$preferredLaf' not found: ${ex.message}")
                        false
                    } catch (ex: ReflectiveOperationException) {
                        System.err.println("SwingApplicationImpl: failed instantiating LAF '$preferredLaf': ${ex.message}")
                        false
                    }
                }
                if (!installed && !systemLaf.isNullOrBlank() && systemLaf != preferredLaf) {
                    try {
                        UIManager.setLookAndFeel(systemLaf)
                    } catch (ex: UnsupportedLookAndFeelException) {
                        System.err.println("SwingApplicationImpl: unsupported fallback LAF '$systemLaf': ${ex.message}")
                    } catch (ex: ClassNotFoundException) {
                        System.err.println("SwingApplicationImpl: fallback LAF '$systemLaf' not found: ${ex.message}")
                    } catch (ex: ReflectiveOperationException) {
                        System.err.println("SwingApplicationImpl: failed instantiating fallback LAF '$systemLaf': ${ex.message}")
                    }
                }
                capturePristineNativeControlDefaults()
            }
        }

        fun detectJvmSystemTheme(): ThemeMode {
            val now = System.currentTimeMillis()
            val cached = cachedSystemTheme
            if (cached != null && (now - cachedSystemThemeTimestampMs) < SYSTEM_THEME_CACHE_TTL_MS) {
                return cached
            }
            val osName = System.getProperty("os.name").orEmpty()
            val userHome = System.getProperty("user.home").orEmpty()
            val detected = when {
                isMacOs(osName) -> {
                    val plistMode = if (userHome.isNotEmpty()) {
                        val plistFile = File(userHome, "Library/Preferences/.GlobalPreferences.plist")
                        if (plistFile.isFile) {
                            try {
                                parseMacOsGlobalPreferencesPlist(plistFile.readBytes())
                            } catch (ex: IOException) {
                                System.err.println("SwingApplicationImpl: failed reading macOS preferences plist: ${ex.message}")
                                null
                            } catch (ex: SecurityException) {
                                System.err.println("SwingApplicationImpl: access denied reading macOS preferences plist: ${ex.message}")
                                null
                            }
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                    plistMode ?: detectThemeFromLafDefaults() ?: ThemeMode.LIGHT
                }
                isWindowsOs(osName) -> {
                    val winHighContrast = try {
                        Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on") as? Boolean
                    } catch (err: AWTError) {
                        System.err.println("SwingApplicationImpl: toolkit unavailable checking Windows theme property: ${err.message}")
                        null
                    }
                    if (winHighContrast == true) {
                        ThemeMode.DARK
                    } else {
                        detectThemeFromLafDefaults() ?: ThemeMode.LIGHT
                    }
                }
                else -> {
                    val gtkEnv = System.getenv("GTK_THEME").orEmpty()
                    if (gtkEnv.contains("dark", ignoreCase = true)) {
                        ThemeMode.DARK
                    } else {
                        val xdgConfigHome = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                            ?: if (userHome.isNotEmpty()) File(userHome, ".config").path else ""
                        var configTheme: ThemeMode? = null
                        if (xdgConfigHome.isNotEmpty()) {
                            for (rel in listOf("gtk-4.0/settings.ini", "gtk-3.0/settings.ini")) {
                                val iniFile = File(xdgConfigHome, rel)
                                if (iniFile.isFile) {
                                    configTheme = try {
                                        parseGtkSettingsIni(iniFile.readText())
                                    } catch (ex: IOException) {
                                        System.err.println("SwingApplicationImpl: failed reading GTK settings '${iniFile.path}': ${ex.message}")
                                        null
                                    } catch (ex: SecurityException) {
                                        System.err.println("SwingApplicationImpl: denied reading GTK settings '${iniFile.path}': ${ex.message}")
                                        null
                                    }
                                    if (configTheme != null) break
                                }
                            }
                            if (configTheme == null) {
                                val kdeFile = File(xdgConfigHome, "kdeglobals")
                                if (kdeFile.isFile) {
                                    configTheme = try {
                                        parseKdeGlobalsTheme(kdeFile.readText())
                                    } catch (ex: IOException) {
                                        System.err.println("SwingApplicationImpl: failed reading kdeglobals: ${ex.message}")
                                        null
                                    } catch (ex: SecurityException) {
                                        System.err.println("SwingApplicationImpl: denied reading kdeglobals: ${ex.message}")
                                        null
                                    }
                                }
                            }
                        }
                        configTheme ?: detectThemeFromLafDefaults() ?: ThemeMode.LIGHT
                    }
                }
            }
            cachedSystemTheme = detected
            cachedSystemThemeTimestampMs = now
            return detected
        }

        fun installSwingThemeDetector() {
            SystemThemeDetector.backendDetector = { detectJvmSystemTheme() }
            SystemThemeDetector.onThemeAppliedHook = { _, effective ->
                applySwingThemeDefaults(effective == ThemeMode.DARK, BootstrapColorPalette.activeThemeConfig)
            }
        }

        fun applySwingThemeDefaults(
            isDark: Boolean,
            config: ThemeConfig = BootstrapColorPalette.activeThemeConfig
        ) {
            installSystemLookAndFeelOnce()
            restorePristineNativeControlDefaults()
            val colors = config.resolveEffectiveColors(isDark)
            val textPrimary = colors.onSurface ?: colors.onBackground ?: if (isDark) RgbaColor(235, 235, 240) else RgbaColor(28, 28, 30)
            val background = colors.background ?: if (isDark) RgbaColor(30, 30, 34) else RgbaColor(245, 245, 247)
            UIManager.put("Panel.background", Color(background.r, background.g, background.b))
            UIManager.put("Panel.foreground", Color(textPrimary.r, textPrimary.g, textPrimary.b))
            UIManager.put("Label.foreground", Color(textPrimary.r, textPrimary.g, textPrimary.b))
            UIManager.put("TabbedPane.contentOpaque", java.lang.Boolean.FALSE)
            try {
                val visited = Collections.newSetFromMap(IdentityHashMap<Component, Boolean>())
                for (win in Window.getWindows()) {
                    if (visited.add(win)) {
                        refreshWindowComponentTree(win)
                    }
                }
                for (winImpl in snapshotTrackedWindows()) {
                    if (winImpl.isDisposed) continue
                    if (winImpl.jFrame == null) {
                        val root = winImpl.nativeWidget
                        if (visited.add(root)) {
                            refreshWindowComponentTree(root)
                        }
                    }
                    val menuBarComp = winImpl.getMenuBarComponent()
                    if (menuBarComp != null && visited.add(menuBarComp)) {
                        refreshWindowComponentTree(menuBarComp)
                    }
                }
            } catch (ex: RuntimeException) {
                System.err.println("SwingApplicationImpl: failed refreshing Swing theme across open windows: ${ex.message}")
            }
        }

        private fun repaintComponentHierarchy(component: Component) {
            if (component is javax.swing.JComponent) {
                component.putClientProperty("activeThemeConfig", BootstrapColorPalette.activeThemeConfig)
                val impl = component.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl
                if (impl != null) {
                    impl.refreshThemeAppearance()
                } else if (component is SwingContainerImpl.SwingLayoutPanel) {
                    component.isOpaque = false
                }
            }
            component.repaint()
            if (component is Container) {
                for (child in component.components) {
                    repaintComponentHierarchy(child)
                }
            }
        }
    }
}
