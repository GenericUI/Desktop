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
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.GraphicsEnvironment
import java.awt.Window
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.locks.ReentrantLock
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.concurrent.withLock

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
            try { it.close() } catch (_: Throwable) {}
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
            } catch (_: Throwable) {
            }
            repaintComponentHierarchy(root)
        }

        internal fun wakeHeadlessWaiters() {
            headlessLoopLock.withLock {
                headlessLoopCondition.signalAll()
            }
        }
        private const val GTK_LAF_CLASS: String = "com.sun.java.swing.plaf.gtk.GTKLookAndFeel"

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
            gtkAvailable: Boolean
        ): String? {
            val trimmed = systemLafClassName?.trim()?.takeIf { it.isNotEmpty() }
            if (isLinuxOs(osName) && gtkAvailable) {
                val isCrossPlatformMetal = trimmed == null ||
                    "MetalLookAndFeel" in trimmed ||
                    "CrossPlatform" in trimmed
                if (isCrossPlatformMetal) {
                    return GTK_LAF_CLASS
                }
            }
            return trimmed
        }

        internal fun parseMacOsInterfaceStyleOutput(output: String?): ThemeMode =
            if (output?.trim().orEmpty().contains("dark", ignoreCase = true)) ThemeMode.DARK else ThemeMode.LIGHT

        internal fun parseWindowsAppsUseLightThemeOutput(output: String?): ThemeMode? {
            val text = output?.trim().orEmpty()
            if (text.isEmpty()) return null
            val match = Regex("AppsUseLightTheme\\s+REG_DWORD\\s+(0x[0-9a-fA-F]+|\\d+)", RegexOption.IGNORE_CASE)
                .find(text) ?: return null
            val token = match.groupValues[1].lowercase()
            val value = if (token.startsWith("0x")) {
                token.removePrefix("0x").toIntOrNull(16)
            } else {
                token.toIntOrNull()
            } ?: return null
            return if (value == 0) ThemeMode.DARK else ThemeMode.LIGHT
        }

        internal fun parseGsettingsColorScheme(output: String?): ThemeMode? {
            val lower = output?.trim()?.trim('\'', '"')?.lowercase().orEmpty()
            return when {
                "prefer-dark" in lower || lower == "dark" -> ThemeMode.DARK
                "prefer-light" in lower || lower == "light" -> ThemeMode.LIGHT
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

        private fun isGtkLookAndFeelAvailable(): Boolean {
            if (UIManager.getInstalledLookAndFeels().any { it.className == GTK_LAF_CLASS }) {
                return true
            }
            return try {
                Class.forName(GTK_LAF_CLASS, false, SwingApplicationImpl::class.java.classLoader)
                true
            } catch (_: Throwable) {
                false
            }
        }

        private fun capturePristineNativeControlDefaults() {
            if (nativeDefaultsCaptured) return
            nativeDefaultsCaptured = true
            val defaults = UIManager.getLookAndFeelDefaults()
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

        private fun runProcessStdout(command: List<String>, timeoutMs: Long = 400L): String? = try {
            val proc = ProcessBuilder(command).redirectErrorStream(false).start()
            val finished = proc.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                null
            } else if (proc.exitValue() != 0) {
                null
            } else {
                proc.inputStream.bufferedReader().use { it.readText() }
            }
        } catch (_: Throwable) {
            null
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
                val systemLaf = try { UIManager.getSystemLookAndFeelClassName() } catch (_: Throwable) { null }
                val preferredLaf = resolvePreferredSystemLafClassName(
                    osName = osName,
                    systemLafClassName = systemLaf,
                    gtkAvailable = isLinuxOs(osName) && isGtkLookAndFeelAvailable()
                )
                var installed = false
                if (!preferredLaf.isNullOrBlank()) {
                    installed = try {
                        UIManager.setLookAndFeel(preferredLaf)
                        true
                    } catch (_: Throwable) {
                        false
                    }
                }
                if (!installed && !systemLaf.isNullOrBlank() && systemLaf != preferredLaf) {
                    try { UIManager.setLookAndFeel(systemLaf) } catch (_: Throwable) {}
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
            val detected = try {
                when {
                    isWindowsOs(osName) -> {
                        val output = runProcessStdout(
                            listOf(
                                "reg",
                                "query",
                                "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                                "/v",
                                "AppsUseLightTheme"
                            )
                        )
                        parseWindowsAppsUseLightThemeOutput(output) ?: ThemeMode.LIGHT
                    }
                    isMacOs(osName) -> {
                        val output = runProcessStdout(listOf("defaults", "read", "-g", "AppleInterfaceStyle"))
                        parseMacOsInterfaceStyleOutput(output)
                    }
                    else -> {
                        val colorSchemeOut = runProcessStdout(
                            listOf("gsettings", "get", "org.gnome.desktop.interface", "color-scheme")
                        )
                        val parsedScheme = parseGsettingsColorScheme(colorSchemeOut)
                        if (parsedScheme != null) {
                            parsedScheme
                        } else {
                            val gsettingsGtkOut = runProcessStdout(
                                listOf("gsettings", "get", "org.gnome.desktop.interface", "gtk-theme")
                            )
                            val gtkTheme = System.getenv("GTK_THEME").orEmpty()
                            if (gsettingsGtkOut?.contains("dark", ignoreCase = true) == true ||
                                gtkTheme.contains("dark", ignoreCase = true)
                            ) {
                                ThemeMode.DARK
                            } else {
                                val userHome = System.getProperty("user.home").orEmpty()
                                val kdeTheme = if (userHome.isNotEmpty()) {
                                    val kdeFile = java.io.File(userHome, ".config/kdeglobals")
                                    if (kdeFile.isFile) {
                                        val content = try { kdeFile.readText() } catch (_: Throwable) { null }
                                        parseKdeGlobalsTheme(content)
                                    } else {
                                        null
                                    }
                                } else {
                                    null
                                }
                                kdeTheme ?: ThemeMode.LIGHT
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                ThemeMode.LIGHT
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
            } catch (_: Throwable) {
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
