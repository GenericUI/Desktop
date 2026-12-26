@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk

import com.nexustools.genericui.component.layout.LayoutFactory
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.linux.LinuxClipboardService
import com.nexustools.genericui.linux.LinuxScreenWakeLockNativeImpl
import com.nexustools.genericui.linux.LinuxX11WindowHintsBridge
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.image.DesktopImageCodecHooks
import com.nexustools.genericui.desktop.layout.DesktopLayoutFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.linux.LinuxBackendRuntimeHooks
import com.nexustools.genericui.system.ClipboardService
import com.nexustools.genericui.system.surface.SystemSurfaceHandleDescriptor
import com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret
import platform.posix.RTLD_NOW
import platform.posix.dlopen
import platform.posix.dlsym
import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.nativeimpl.system.SecureCredentialStoreNativeImpl
import com.nexustools.genericui.system.credential.LinuxSecretSecureCredentialStoreNativeImpl
import com.nexustools.genericui.gtk.impl.GtkBookContainerNativeImpl
import com.nexustools.genericui.gtk.impl.GtkBottomNavigationBarNativeImpl
import com.nexustools.genericui.gtk.impl.GtkCheckboxNativeImpl
import com.nexustools.genericui.gtk.impl.GtkContextMenuNativeImpl
import com.nexustools.genericui.gtk.impl.GtkDividerNativeImpl
import com.nexustools.genericui.gtk.impl.GtkDockAreaNativeImpl
import com.nexustools.genericui.gtk.impl.GtkDockGroupNativeImpl
import com.nexustools.genericui.gtk.impl.GtkDockPanelNativeImpl
import com.nexustools.genericui.gtk.impl.GtkDockWorkspaceNativeImpl
import com.nexustools.genericui.gtk.impl.GtkDropdownNativeImpl
import com.nexustools.genericui.gtk.impl.GtkImageNativeImpl
import com.nexustools.genericui.gtk.impl.GtkLazyGridNativeImpl
import com.nexustools.genericui.gtk.impl.GtkLazyListNativeImpl
import com.nexustools.genericui.gtk.impl.GtkMarkdownViewNativeImpl
import com.nexustools.genericui.gtk.impl.GtkMenuBarNativeImpl
import com.nexustools.genericui.gtk.impl.GtkMenuItemNativeImpl
import com.nexustools.genericui.gtk.impl.GtkMenuNativeImpl
import com.nexustools.genericui.gtk.impl.GtkNavbarNativeImpl
import com.nexustools.genericui.gtk.impl.GtkPopoverNativeImpl
import com.nexustools.genericui.gtk.impl.GtkProgressBarNativeImpl
import com.nexustools.genericui.gtk.impl.GtkRangeSliderNativeImpl
import com.nexustools.genericui.gtk.impl.GtkScrollViewNativeImpl
import com.nexustools.genericui.gtk.impl.GtkSelectNativeImpl
import com.nexustools.genericui.gtk.impl.GtkSpinnerNativeImpl
import com.nexustools.genericui.gtk.impl.GtkStyledTextInputNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTabNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTableNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTextInputNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTextNativeImpl
import com.nexustools.genericui.gtk.impl.GtkToolPaletteNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTreeViewNativeImpl
import com.nexustools.genericui.gtk.widget.GtkRetainedContainerSupport
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfileManager
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.linux.LinuxGdkPixbufImageCodecNativeImpl
import com.nexustools.genericui.linux.LinuxGioNetworkMonitorNativeImpl
import com.nexustools.genericui.linux.LinuxPermissionManagerNativeImpl
import com.nexustools.genericui.linux.LinuxResourceResolverImpl
import com.nexustools.genericui.linux.LinuxSqliteDatabaseNativeImpl
import com.nexustools.genericui.linux.LinuxXdgCacheDirectoryImpl
import com.nexustools.genericui.linux.LinuxXdgConfigDirectoryImpl
import com.nexustools.genericui.linux.LinuxXdgPreferenceStoreImpl
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.desktop.linux.LinuxDesktopRuntime
import com.nexustools.knode.loop.KNodeEventLoop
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
import com.nexustools.genericui.nativeimpl.system.AnimationNativeImpl
import com.nexustools.genericui.nativeimpl.system.DatabaseNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PreferenceStoreNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.system.UiTimerNativeImpl
import com.nexustools.genericui.nativeimpl.system.UserDirectoryNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.threading.UiThreadDispatcherNativeImpl

/**
 * GTK 4 + Libadwaita (`linuxMain`) implementation of [NativeFactory] backed by real shared libraries:
 * `libgtk-4.so.1`, `libadwaita-1.so.0`, `libcairo.so.2`, `libpangocairo-1.0.so.0`, `libglib-2.0.so.0`,
 * `libgio-2.0.so.0`, `libgdk_pixbuf-2.0.so.0`, `libwebp.so.7`, `libsqlite3.so.0`, `libcurl.so.4`,
 * and OpenSSL `libssl.so.3` / POSIX sockets.
 */
class GtkNativeFactory : NativeFactory {

    override val backendTarget: BackendTarget = BackendTarget.Gtk

    override val backendName: String = "GTK4 (Libadwaita / Cairo / PangoCairo / GIO / libcurl / sqlite3)"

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

    override fun getPrimaryMonitorBounds(): Rect? =
        Gtk4DynamicBindings.getPrimaryMonitorBounds() ?: LinuxX11WindowHintsBridge.getPrimaryScreenBounds()

    val imageCodec: LinuxGdkPixbufImageCodecNativeImpl = LinuxGdkPixbufImageCodecNativeImpl()

    private fun createInteractiveSurfaceDescriptor(role: String): SystemSurfaceHandleDescriptor {
        val handle = GtkWidgetHandle("GtkDrawingArea").apply {
            attributes["interactiveSurfaceRole"] = role
        }
        handle.onDrawSurfaceCairo = { cr, w, h ->
            com.nexustools.genericui.gtk.widget.GtkInteractiveSurfaceWidget.paintInteractiveSurface(handle, cr, w, h)
        }
        handle.widgetMaterializer = {
            val da = com.nexustools.genericui.gtk.widget.GtkWidgetLifecycleBridge.createDrawingSurfaceForPainter(handle) { cr, w, h ->
                com.nexustools.genericui.gtk.widget.GtkInteractiveSurfaceWidget.paintInteractiveSurface(handle, cr, w, h)
            }
            val impl = (handle.ownerImpl ?: handle.attributes["nativeImpl"]) as? com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl<GtkWidgetHandle>
            if (da != null && impl != null) {
                com.nexustools.genericui.gtk.widget.GtkWidgetLifecycleBridge.attachControllersAndState(
                    impl = impl,
                    rootPtr = da,
                    focusTargetPtr = da,
                    isTextInput = false,
                    dispatchClickOnPrimaryRelease = true,
                    attachClickGesture = true
                )
            }
            da
        }
        return SystemSurfaceHandleDescriptor(
            handle = handle,
            apiName = "Cairo 2D (cairo_t) + Pango"
        )
    }

    private var gtkScaleLookupResolved = false
    private var fnGtkWidgetGetScaleFactor: CPointer<CFunction<(COpaquePointer) -> Int>>? = null

    private fun resolveGtkDevicePixelRatio(widget: DesktopNativeWidget): Float {
        val handle = widget as? GtkWidgetHandle ?: return 1.0f
        val ptr = handle.realGtkWidgetPtr ?: return 1.0f
        if (!gtkScaleLookupResolved) {
            gtkScaleLookupResolved = true
            val lib = dlopen("libgtk-4.so.1", RTLD_NOW) ?: dlopen("libgtk-4.so", RTLD_NOW)
            if (lib != null) {
                fnGtkWidgetGetScaleFactor = dlsym(lib, "gtk_widget_get_scale_factor")?.reinterpret()
            }
        }
        val scale = fnGtkWidgetGetScaleFactor?.invoke(ptr) ?: 1
        return if (scale > 0) scale.toFloat() else 1.0f
    }

    private fun installLinuxRuntimeHooks() {
        LinuxBackendRuntimeHooks.isInteractiveGuiActive = {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        }
        LinuxBackendRuntimeHooks.resolveDevicePixelRatio = { widget ->
            resolveGtkDevicePixelRatio(widget)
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
        return GtkApplicationNativeImpl()
    }

    override fun createWindow(): WindowNativeImpl<*> = GtkWindowNativeImpl()

    override fun createMenuBar(): MenuBarNativeImpl<*> =
        GtkMenuBarNativeImpl(GtkWidgetHandle("GtkPopoverMenuBar"))

    override fun createMenu(): MenuNativeImpl<*> =
        GtkMenuNativeImpl(GtkWidgetHandle("GMenu"))

    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> =
        GtkMenuItemNativeImpl(GtkWidgetHandle("GMenuItem"), checkable, radio)

    override fun createContextMenu(): ContextMenuNativeImpl<*> =
        GtkContextMenuNativeImpl(GtkWidgetHandle("GtkPopoverMenu"))

    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> =
        GtkDockWorkspaceNativeImpl(GtkWidgetHandle("GtkPaned_DockWorkspace"))

    override fun createDockArea(): DockAreaNativeImpl<*> =
        GtkDockAreaNativeImpl(GtkWidgetHandle("GtkBox_DockArea"))

    override fun createDockGroup(): DockGroupNativeImpl<*> =
        GtkDockGroupNativeImpl(GtkWidgetHandle("GtkNotebook_DockGroup"))

    override fun createDockPanel(): DockPanelNativeImpl<*> =
        GtkDockPanelNativeImpl(GtkWidgetHandle("GtkBox_DockPanel"))

    override fun createDockWindow(): DockWindowNativeImpl<*> = GtkDockWindowNativeImpl()

    override fun createToolPalette(): ToolPaletteNativeImpl<*> =
        GtkToolPaletteNativeImpl(GtkWidgetHandle("GtkFlowBox_ToolPalette"))

    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        createContainer(classPrefix, "div")

    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> {
        val isLayered = GtkRetainedContainerSupport.isLayeredHostTagOrClass(classPrefix, tagName, emptySet())
        return GtkContainerNativeImpl(
            nativeWidget = GtkWidgetHandle(if (isLayered) "GtkOverlay" else "GtkBox"),
            classPrefix = classPrefix,
            tagName = tagName
        )
    }

    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        GtkStyledContainerNativeImpl(GtkWidgetHandle("GtkOverlay_StyledContainer"), classPrefix, tagName)

    override fun createStyledComponent(
        classPrefix: String,
        tagName: String
    ): com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl<*> =
        GtkStyledComponentNativeImpl(GtkWidgetHandle("GtkDrawingArea_StyledComponent"), classPrefix, tagName)

    override fun createBookContainer(): BookContainerNativeImpl<*> =
        GtkBookContainerNativeImpl(GtkWidgetHandle("GtkBox_BookPrintPreview"))

    override fun createScrollView(): ScrollViewNativeImpl<*> =
        GtkScrollViewNativeImpl(GtkWidgetHandle("GtkScrolledWindow"))

    override fun createDivider(): DividerNativeImpl<*> =
        GtkDividerNativeImpl(GtkWidgetHandle("GtkSeparator"))

    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> =
        GtkTextNativeImpl(GtkWidgetHandle("GtkLabel"), tagName, classPrefix)

    override fun createMarkdownView(): MarkdownViewNativeImpl<*> =
        GtkMarkdownViewNativeImpl(GtkWidgetHandle("GtkTextView_Markdown"))

    override fun createImage(): ImageNativeImpl<*> =
        GtkImageNativeImpl(GtkWidgetHandle("GtkPicture"))

    override fun createTable(): TableNativeImpl<*> =
        GtkTableNativeImpl(GtkWidgetHandle("GtkColumnView"))

    override fun createButton(classPrefix: String): ButtonNativeImpl<*> =
        GtkButtonNativeImpl(GtkWidgetHandle("GtkButton"), classPrefix)

    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        GtkStyledButtonNativeImpl(GtkWidgetHandle("GtkDrawingArea_StyledButton"), classPrefix)

    override fun createDropdown(): DropdownNativeImpl<*> =
        GtkDropdownNativeImpl(GtkWidgetHandle("GtkMenuButton"))

    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> =
        GtkTextInputNativeImpl(GtkWidgetHandle(if (multiline) "GtkScrolledWindow_GtkTextView" else "GtkEntry"), multiline)

    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> =
        GtkStyledTextInputNativeImpl(
            nativeWidget = GtkWidgetHandle(if (multiline) "GtkOverlay_StyledTextView" else "GtkOverlay_StyledEntry"),
            multiline = multiline,
            classPrefix = classPrefix
        )

    override fun createSelect(editable: Boolean): SelectNativeImpl<*> =
        GtkSelectNativeImpl(GtkWidgetHandle("GtkDropDown")).apply {
            if (editable) {
                setAttribute("data-control-variant", "combobox")
                setAttribute("data-allow-custom-input", "true")
            }
        }

    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> =
        GtkCheckboxNativeImpl(
            GtkWidgetHandle(if (switchStyle) "GtkSwitch" else "GtkCheckButton"),
            switchStyle,
            radioStyle
        )

    override fun createRangeSlider(): RangeSliderNativeImpl<*> =
        GtkRangeSliderNativeImpl(GtkWidgetHandle("GtkScale"))

    override fun createTab(closable: Boolean): TabNativeImpl<*> =
        GtkTabNativeImpl(GtkWidgetHandle(if (closable) "AdwTabPage_Closable" else "AdwTabPage"), closable)

    override fun createTabContainer(): TabContainerNativeImpl<*> =
        GtkTabContainerNativeImpl(GtkWidgetHandle("GtkStack_Tabs"))

    override fun createNavbar(): NavbarNativeImpl<*> =
        GtkNavbarNativeImpl(GtkWidgetHandle("AdwHeaderBar"))

    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> =
        GtkBottomNavigationBarNativeImpl(GtkWidgetHandle("AdwViewSwitcherBar"))

    override fun createProgressBar(): ProgressBarNativeImpl<*> =
        GtkProgressBarNativeImpl(GtkWidgetHandle("GtkProgressBar"))

    override fun createSpinner(): SpinnerNativeImpl<*> =
        GtkSpinnerNativeImpl(GtkWidgetHandle("AdwSpinner"))

    override fun createPopover(): PopoverNativeImpl<*> =
        GtkPopoverNativeImpl(GtkWidgetHandle("GtkPopover"))

    override fun createDialogWindow(): DialogWindowNativeImpl<*> {
        if (GtkApplicationNativeImpl.interactiveGtkGuiEnabled) {
            GtkNativeWindowHost.prepareEventLoop()
        }
        return GtkDialogWindowNativeImpl()
    }

    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl =
        GtkFileBrowserDialogNativeImpl()

    override fun createStandardDialogs(): StandardDialogsNativeImpl =
        GtkStandardDialogsNativeImpl()

    override fun createLazyList(): LazyListNativeImpl<*> =
        GtkLazyListNativeImpl(GtkWidgetHandle("GtkListView"))

    override fun createLazyGrid(): LazyGridNativeImpl<*> =
        GtkLazyGridNativeImpl(GtkWidgetHandle("GtkGridView"))

    override fun createTreeView(): TreeViewNativeImpl<*> =
        GtkTreeViewNativeImpl(GtkWidgetHandle("GtkListView_GtkTreeListModel"))

    override fun createUiThreadDispatcher(): UiThreadDispatcherNativeImpl =
        GtkUiThreadDispatcherNativeImpl(
            isSplitDispatchActive = { GtkApplicationNativeImpl.interactiveGtkGuiEnabled },
            onUiDrainComplete = { GtkNativeWindowHost.requestRedraw() }
        )

    override fun createUiTimerScheduler(): UiTimerNativeImpl =
        GtkUiTimerNativeImpl()

    override fun createAnimationScheduler(): AnimationNativeImpl =
        GtkAnimationNativeImpl()

    override fun createPermissionManager(): PermissionManagerNativeImpl =
        LinuxPermissionManagerNativeImpl(backendTarget.id)

    override fun createSystemTray(): SystemTrayNativeImpl = GtkSystemTrayNativeImpl()

    override fun createScreenWakeLock(): ScreenWakeLockNativeImpl = LinuxScreenWakeLockNativeImpl()

    override fun createClipboardService(): ClipboardService = LinuxClipboardService(
        backendDisplayName = backendTarget.displayName,
        isToolkitAvailable = {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled && Gtk4DynamicBindings.hasActiveClipboardDisplay()
        },
        readToolkitText = { Gtk4DynamicBindings.readDefaultClipboardText() },
        writeToolkitText = { text -> Gtk4DynamicBindings.trySetDefaultClipboardText(text) },
        clearToolkitClipboard = { Gtk4DynamicBindings.clearDefaultClipboard() }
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

    override fun createResourceResolver(): ResourceResolverNativeImpl =
        LinuxResourceResolverImpl()
}
