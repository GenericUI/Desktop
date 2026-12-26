@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.component.layout.LayoutFactory
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.image.DesktopImageCodecHooks
import com.nexustools.genericui.desktop.layout.DesktopLayoutFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.linux.LinuxBackendRuntimeHooks
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret
import platform.posix.RTLD_NOW
import platform.posix.dlopen
import platform.posix.dlsym
import com.nexustools.genericui.linux.LinuxClipboardService
import com.nexustools.genericui.linux.LinuxGdkPixbufImageCodecNativeImpl
import com.nexustools.genericui.linux.LinuxGioNetworkMonitorNativeImpl
import com.nexustools.genericui.linux.LinuxPermissionManagerNativeImpl
import com.nexustools.genericui.linux.LinuxResourceResolverImpl
import com.nexustools.genericui.linux.LinuxScreenWakeLockNativeImpl
import com.nexustools.genericui.linux.LinuxSqliteDatabaseNativeImpl
import com.nexustools.genericui.linux.LinuxX11WindowHintsBridge
import com.nexustools.genericui.linux.LinuxXdgCacheDirectoryImpl
import com.nexustools.genericui.linux.LinuxXdgConfigDirectoryImpl
import com.nexustools.genericui.linux.LinuxXdgPreferenceStoreImpl
import com.nexustools.genericui.system.ClipboardService
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.genericui.system.surface.SystemSurfaceHandleDescriptor
import com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks
import com.nexustools.knode.desktop.linux.LinuxDesktopRuntime
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfileManager
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.DropdownNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.nativeimpl.content.TableNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockGroupNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockPanelNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWorkspaceNativeImpl
import com.nexustools.genericui.nativeimpl.dock.ToolPaletteNativeImpl
import com.nexustools.genericui.nativeimpl.document.BookContainerNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.ProgressBarNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.SpinnerNativeImpl
import com.nexustools.genericui.nativeimpl.form.CheckboxNativeImpl
import com.nexustools.genericui.nativeimpl.form.RangeSliderNativeImpl
import com.nexustools.genericui.nativeimpl.form.SelectNativeImpl
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.nativeimpl.form.TextInputNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyGridNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyListNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.TreeViewNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.BottomNavigationBarNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.NavbarNativeImpl
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.AnimationNativeImpl
import com.nexustools.genericui.nativeimpl.system.DatabaseNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PreferenceStoreNativeImpl
import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.nativeimpl.system.SecureCredentialStoreNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.system.credential.LinuxSecretSecureCredentialStoreNativeImpl
import com.nexustools.genericui.nativeimpl.system.UiTimerNativeImpl
import com.nexustools.genericui.nativeimpl.system.UserDirectoryNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.threading.UiThreadDispatcherNativeImpl
import com.nexustools.genericui.window.TitleCapabilities

/**
 * KDE Frameworks 6 + Breeze + Qt 6 retained `QWidget` (`linuxMain`) implementation of
 * [NativeFactory] backed by genuine Qt 6 / KF6 widgets, `QPainter`, `KStatusNotifierItem`,
 * `KWindowEffects`, GIO, libcurl, SQLite 3, and POSIX sockets.
 */
class KdeNativeFactory : NativeFactory {

    override val backendTarget: BackendTarget = BackendTarget.Kde

    override val backendName: String =
        "KDE KF6 / Breeze (Qt6 QWidget / QPainter / KStatusNotifierItem / GIO / libcurl / sqlite3)"

    override val defaultTitleCapabilities: TitleCapabilities
        get() = LinuxTitleBarProfileManager.resolveTitleCapabilities()

    override val layoutFactory: LayoutFactory = DesktopLayoutFactory

    override val supportsWindowStatePersistence: Boolean = true

    override val supportsHeadlessWindowMode: Boolean = true

    override val supportsScreenWakeLock: Boolean = true

    override val supportsClipboardService: Boolean = true

    override val supportsSecureCredentialStore: Boolean = true

    override val requiresUiThreadNativePeerLifecycle: Boolean = true

    override fun configureKNodeRuntime(eventLoop: KNodeEventLoop) {
        LinuxDesktopRuntime.install(eventLoop = eventLoop, lazyDynamicLoading = false)
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    }

    override fun getPrimaryMonitorBounds(): Rect? = LinuxX11WindowHintsBridge.getPrimaryScreenBounds()

    val imageCodec: LinuxGdkPixbufImageCodecNativeImpl = LinuxGdkPixbufImageCodecNativeImpl()

    private fun createInteractiveSurfaceDescriptor(role: String): SystemSurfaceHandleDescriptor {
        val handle = KdeInteractiveSurfaceWidget.createCanvas2DWidgetHandle().apply {
            attributes["interactiveSurfaceRole"] = role
        }
        return SystemSurfaceHandleDescriptor(
            handle = handle,
            apiName = "Qt6 QPainter (ARGB32_Premultiplied)"
        )
    }

    private var kdeScaleLookupResolved = false
    private var fnQWidgetScreen: CPointer<CFunction<(COpaquePointer) -> COpaquePointer?>>? = null
    private var fnQGuiPrimaryScreen: CPointer<CFunction<() -> COpaquePointer?>>? = null
    private var fnQScreenDevicePixelRatio: CPointer<CFunction<(COpaquePointer) -> Double>>? = null

    private fun resolveKdeDevicePixelRatio(widget: DesktopNativeWidget): Float {
        val handle = widget as? KdeWidgetHandle ?: return 1.0f
        val ptr = handle.qWidgetPtr ?: return 1.0f
        if (!kdeScaleLookupResolved) {
            kdeScaleLookupResolved = true
            val widgetsLib = dlopen("libQt6Widgets.so.6", RTLD_NOW) ?: dlopen("libQt6Widgets.so", RTLD_NOW)
            val guiLib = dlopen("libQt6Gui.so.6", RTLD_NOW) ?: dlopen("libQt6Gui.so", RTLD_NOW)
            if (widgetsLib != null) {
                fnQWidgetScreen = dlsym(widgetsLib, "_ZNK7QWidget6screenEv")?.reinterpret()
            }
            if (guiLib != null) {
                fnQGuiPrimaryScreen = dlsym(guiLib, "_ZN15QGuiApplication13primaryScreenEv")?.reinterpret()
                fnQScreenDevicePixelRatio = dlsym(guiLib, "_ZNK7QScreen16devicePixelRatioEv")?.reinterpret()
            }
        }
        val screen = fnQWidgetScreen?.invoke(ptr) ?: fnQGuiPrimaryScreen?.invoke()
        if (screen != null) {
            val dpr = fnQScreenDevicePixelRatio?.invoke(screen) ?: 1.0
            if (dpr.isFinite() && dpr > 0.0) return dpr.toFloat()
        }
        return 1.0f
    }

    private fun installLinuxRuntimeHooks() {
        LinuxBackendRuntimeHooks.isInteractiveGuiActive = {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        }
        LinuxBackendRuntimeHooks.resolveDevicePixelRatio = { widget ->
            resolveKdeDevicePixelRatio(widget)
        }
    }

    init {
        configureKNodeRuntime(KNodeEventLoop.default)
        DesktopImageCodecHooks.install(backendName)
        ImageLoader.activeNativeCodec = imageCodec
        SystemSurfaceWidgetHooks.createInteractiveSurfaceHandle = { role ->
            createInteractiveSurfaceDescriptor(role)
        }
        installLinuxRuntimeHooks()
    }

    override fun createApplication(): ApplicationNativeImpl<*> {
        SystemSurfaceWidgetHooks.createInteractiveSurfaceHandle = { role ->
            createInteractiveSurfaceDescriptor(role)
        }
        installLinuxRuntimeHooks()
        return KdeApplicationNativeImpl()
    }

    override fun createWindow(): WindowNativeImpl<*> = KdeWindowNativeImpl()

    override fun createMenuBar(): MenuBarNativeImpl<*> = KdeMenuBarNativeImpl()

    override fun createMenu(): MenuNativeImpl<*> = KdeMenuNativeImpl()

    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> =
        KdeMenuItemNativeImpl(checkable = checkable, radio = radio)

    override fun createContextMenu(): ContextMenuNativeImpl<*> = KdeContextMenuNativeImpl()

    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = KdeDockWorkspaceNativeImpl()

    override fun createDockArea(): DockAreaNativeImpl<*> = KdeDockAreaNativeImpl()

    override fun createDockGroup(): DockGroupNativeImpl<*> = KdeDockGroupNativeImpl()

    override fun createDockPanel(): DockPanelNativeImpl<*> = KdeDockPanelNativeImpl()

    override fun createDockWindow(): DockWindowNativeImpl<*> = KdeDockWindowNativeImpl()

    override fun createToolPalette(): ToolPaletteNativeImpl<*> = KdeToolPaletteNativeImpl()

    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        createContainer(classPrefix, "div")

    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> =
        KdeContainerNativeImpl(
            nativeWidget = KdeWidgetHandle("QWidget_Container"),
            classPrefix = classPrefix,
            tagName = tagName
        )

    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        KdeStyledContainerNativeImpl(
            nativeWidget = KdeWidgetHandle("KdeStyledContainerWidget"),
            classPrefix = classPrefix,
            tagName = tagName
        )

    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        KdeStyledComponentNativeImpl(
            nativeWidget = KdeWidgetHandle("KdeStyledComponentWidget"),
            classPrefix = classPrefix,
            tagName = tagName
        )

    override fun createBookContainer(): BookContainerNativeImpl<*> = KdeBookContainerNativeImpl()

    override fun createScrollView(): ScrollViewNativeImpl<*> = KdeScrollViewNativeImpl()

    override fun createDivider(): DividerNativeImpl<*> = KdeDividerNativeImpl()

    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> =
        KdeTextNativeImpl(tagName = tagName, classPrefix = classPrefix)

    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = KdeMarkdownViewNativeImpl()

    override fun createImage(): ImageNativeImpl<*> = KdeImageNativeImpl()

    override fun createTable(): TableNativeImpl<*> = KdeTableNativeImpl()

    override fun createButton(classPrefix: String): ButtonNativeImpl<*> =
        KdeButtonNativeImpl(classPrefix = classPrefix)

    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        KdeStyledButtonNativeImpl(classPrefix = classPrefix)

    override fun createDropdown(): DropdownNativeImpl<*> = KdeDropdownNativeImpl()

    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> =
        KdeTextInputNativeImpl(
            nativeWidget = KdeWidgetHandle(if (multiline) "QPlainTextEdit" else "QLineEdit"),
            multiline = multiline
        )

    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> =
        KdeStyledTextInputNativeImpl(
            nativeWidget = KdeWidgetHandle(if (multiline) "KdeStyledTextArea" else "KdeStyledTextField"),
            multiline = multiline,
            classPrefix = classPrefix
        )

    override fun createSelect(editable: Boolean): SelectNativeImpl<*> = KdeSelectNativeImpl().apply {
        if (editable) {
            setAttribute("data-control-variant", "combobox")
            setAttribute("data-allow-custom-input", "true")
        }
    }

    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> =
        KdeCheckboxNativeImpl(switchStyle = switchStyle, radioStyle = radioStyle)

    override fun createRangeSlider(): RangeSliderNativeImpl<*> = KdeRangeSliderNativeImpl()

    override fun createTab(closable: Boolean): TabNativeImpl<*> = KdeTabNativeImpl(closable = closable)

    override fun createTabContainer(): TabContainerNativeImpl<*> = KdeTabContainerNativeImpl()

    override fun createNavbar(): NavbarNativeImpl<*> = KdeNavbarNativeImpl()

    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> =
        KdeBottomNavigationBarNativeImpl()

    override fun createProgressBar(): ProgressBarNativeImpl<*> = KdeProgressBarNativeImpl()

    override fun createSpinner(): SpinnerNativeImpl<*> = KdeSpinnerNativeImpl()

    override fun createPopover(): PopoverNativeImpl<*> = KdePopoverNativeImpl()

    override fun createDialogWindow(): DialogWindowNativeImpl<*> {
        if (KdeApplicationNativeImpl.interactiveKdeGuiEnabled) {
            KdeNativeWindowHost.prepareEventLoop()
        }
        return KdeDialogWindowNativeImpl()
    }

    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = KdeFileBrowserDialogNativeImpl()

    override fun createStandardDialogs(): StandardDialogsNativeImpl = KdeStandardDialogsNativeImpl()

    override fun createLazyList(): LazyListNativeImpl<*> = KdeLazyListNativeImpl()

    override fun createLazyGrid(): LazyGridNativeImpl<*> = KdeLazyGridNativeImpl()

    override fun createTreeView(): TreeViewNativeImpl<*> = KdeTreeViewNativeImpl()

    override fun createUiThreadDispatcher(): UiThreadDispatcherNativeImpl =
        KdeUiThreadDispatcherNativeImpl(
            isSplitDispatchActive = { KdeApplicationNativeImpl.interactiveKdeGuiEnabled },
            onUiDrainComplete = { KdeNativeWindowHost.requestRedraw() }
        )

    override fun createUiTimerScheduler(): UiTimerNativeImpl = KdeUiTimerNativeImpl()

    override fun createAnimationScheduler(): AnimationNativeImpl = KdeAnimationNativeImpl()

    override fun createPermissionManager(): PermissionManagerNativeImpl =
        LinuxPermissionManagerNativeImpl(backendTarget.id)

    override fun createSystemTray(): SystemTrayNativeImpl = KdeSystemTrayNativeImpl()

    override fun createScreenWakeLock(): ScreenWakeLockNativeImpl = LinuxScreenWakeLockNativeImpl()

    override fun createClipboardService(): ClipboardService = LinuxClipboardService(
        backendDisplayName = backendTarget.displayName,
        isToolkitAvailable = { KdeDynamicBindings.hasQClipboard() },
        readToolkitText = { KdeDynamicBindings.getQClipboardText() },
        writeToolkitText = { text -> KdeDynamicBindings.setQClipboardText(text) },
        clearToolkitClipboard = { KdeDynamicBindings.clearQClipboard() }
    )

    override fun createSecureCredentialStore(serviceName: String): SecureCredentialStoreNativeImpl =
        LinuxSecretSecureCredentialStoreNativeImpl(serviceName)

    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = LinuxGioNetworkMonitorNativeImpl()

    override fun createPreferenceStore(appName: String): PreferenceStoreNativeImpl =
        LinuxXdgPreferenceStoreImpl(appName)

    override fun createConfigDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl =
        LinuxXdgConfigDirectoryImpl(appName, subdirectory)

    override fun createCacheDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl =
        LinuxXdgCacheDirectoryImpl(appName, subdirectory)

    override fun createDatabase(
        databaseName: String,
        filePath: String?,
        version: Int
    ): DatabaseNativeImpl = LinuxSqliteDatabaseNativeImpl(
        databaseName = databaseName,
        filePath = filePath ?: "$databaseName.db",
        version = version
    )

    override fun createResourceResolver(): ResourceResolverNativeImpl = KdeResourceResolverImpl()
}
