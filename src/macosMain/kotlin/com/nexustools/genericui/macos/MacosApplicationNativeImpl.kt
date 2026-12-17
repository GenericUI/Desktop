@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.shell.DesktopApplicationNativeImpl
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.toKString
import platform.Foundation.NSDistributedNotificationCenter
import platform.Foundation.NSUserDefaults
import platform.posix.getenv

/**
 * macOS AppKit `NSApplication` native implementation (`:desktop:macos`).
 */
class MacosApplicationNativeImpl :
    DesktopApplicationNativeImpl<MacosViewHandle>(
        nativeApplication = MacosViewHandle(objcClassName = "NSApplication")
    ) {

    init {
        installMacosThemeDetector()
    }

    override fun detectSystemThemeMode(): ThemeMode =
        SystemThemeDetector.overrideDetectedTheme?.takeIf { !it.isAuto } ?: detectMacosSystemTheme()

    override fun setThemeMode(mode: ThemeMode) {
        super.setThemeMode(mode)
        installMacosThemeDetector()
        val effective = SystemThemeDetector.resolveTheme(mode)
        nativeWidget.attributes["effectiveThemeMode"] = effective
        nativeWidget.attributes["nsAppearance"] = when (mode) {
            ThemeMode.DARK -> "NSAppearanceNameDarkAqua"
            ThemeMode.LIGHT -> "NSAppearanceNameAqua"
            ThemeMode.AUTO -> if (effective == ThemeMode.DARK) {
                "NSAppearanceNameDarkAqua"
            } else {
                "NSAppearanceNameAqua"
            }
        }
        if (interactiveMacosGuiEnabled) {
            MacosNativeWindowHost.syncThemeAppearance(mode)
        }
    }

    override fun setSystemApplicationMenu(menuImpl: MenuNativeImpl<*>?, appTitle: String?) {
        nativeWidget.attributes["applicationMenu"] = menuImpl
        MacosNativeWindowHost.syncSystemApplicationMenu(menuImpl, appTitle)
    }

    override fun onNativeRun() {
        nativeWidget.attributes["nsAppRunning"] = true
    }

    override fun runEventLoop(onStarted: () -> Unit) {
        if (interactiveMacosGuiEnabled) {
            MacosNativeWindowHost.prepareEventLoop()
        }
        super.runEventLoop(onStarted)
        if (interactiveMacosGuiEnabled && running) {
            MacosNativeWindowHost.runEventLoop()
        }
    }

    override fun onNativeExit(exitCode: Int) {
        nativeWidget.attributes["nsAppRunning"] = false
        nativeWidget.attributes["nsAppTerminateCode"] = exitCode
        MacosSystemTrayNativeImpl.disposeAll()
        if (interactiveMacosGuiEnabled) {
            MacosNativeWindowHost.terminateEventLoop()
        }
    }

    companion object {
        /**
         * Enabled by [MacosLauncher.launch] when running an interactive AppKit desktop session.
         * Remains `false` during headless unit tests so tests stay deterministic and non-blocking.
         */
        @kotlin.concurrent.Volatile
        var interactiveMacosGuiEnabled: Boolean = false

        /**
         * Optional hook invoked when `NSApplication` receives an `NSEventTypeSystemDefined` event
         * (e.g. `subtype == 8` hardware media keys).
         */
        @kotlin.concurrent.Volatile
        var systemDefinedEventHook: ((subtype: Int, data1: Int) -> Boolean)? = null

        private val themeCacheLock = KNodePlatformLock()

        @kotlin.concurrent.Volatile
        private var cachedDefaultsThemeMode: ThemeMode? = null

        @kotlin.concurrent.Volatile
        private var themeObserverInstalled: Boolean = false
        private var themeObserverToken: Any? = null

        internal fun invalidateCachedSystemTheme() {
            cachedDefaultsThemeMode = null
        }

        fun detectMacosSystemTheme(): ThemeMode {
            if (interactiveMacosGuiEnabled) {
                cachedDefaultsThemeMode?.let { return it }
                return themeCacheLock.withLock {
                    cachedDefaultsThemeMode?.let { return@withLock it }
                    if (!themeObserverInstalled) {
                        themeObserverToken = NSDistributedNotificationCenter.defaultCenter().addObserverForName(
                            name = "AppleInterfaceThemeChangedNotification",
                            `object` = null,
                            queue = null
                        ) { _ ->
                            cachedDefaultsThemeMode = null
                        }
                        themeObserverInstalled = true
                    }
                    val appleStyle = getenv("APPLE_INTERFACE_STYLE")?.toKString()?.trim()
                        ?: getenv("AppleInterfaceStyle")?.toKString()?.trim()
                    val resolved = if (appleStyle != null) {
                        if (appleStyle.equals("Dark", ignoreCase = true)) ThemeMode.DARK else ThemeMode.LIGHT
                    } else {
                        val defaultsStyle = NSUserDefaults.standardUserDefaults
                            .stringForKey("AppleInterfaceStyle")
                            ?.trim()
                        if (defaultsStyle != null && defaultsStyle.equals("Dark", ignoreCase = true)) {
                            ThemeMode.DARK
                        } else {
                            ThemeMode.LIGHT
                        }
                    }
                    cachedDefaultsThemeMode = resolved
                    resolved
                }
            }
            val appleStyle = getenv("APPLE_INTERFACE_STYLE")?.toKString()?.trim()
                ?: getenv("AppleInterfaceStyle")?.toKString()?.trim()
            if (appleStyle != null) {
                return if (appleStyle.equals("Dark", ignoreCase = true)) ThemeMode.DARK else ThemeMode.LIGHT
            }
            return ThemeMode.LIGHT
        }

        fun installMacosThemeDetector() {
            SystemThemeDetector.backendDetector = { detectMacosSystemTheme() }
        }
    }
}
