@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.layout.LayoutFactory
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.desktop.image.DesktopImageCodecHooks
import com.nexustools.genericui.desktop.layout.DesktopLayoutFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.system.ClipboardService
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.genericui.system.surface.SystemSurfaceHandleDescriptor
import com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks
import com.nexustools.knode.desktop.windows.Win32DesktopRuntime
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
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.AnimationNativeImpl
import com.nexustools.genericui.nativeimpl.system.DatabaseNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PreferenceStoreNativeImpl
import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.nativeimpl.system.SecureCredentialStoreNativeImpl
import com.nexustools.genericui.nativeimpl.system.UiTimerNativeImpl
import com.nexustools.genericui.nativeimpl.system.UserDirectoryNativeImpl
import com.nexustools.genericui.system.credential.WindowsSecureCredentialStoreNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.threading.UiThreadDispatcherNativeImpl
import com.nexustools.genericui.windows.impl.*

/**
 * Windows (`:windows`) implementation of [NativeFactory] backed by genuine retained Win32
 * ComCtl32 v6 child `HWND` controls (`comctl32.dll`), Direct2D/WIC (`Win32Direct2dBackdropBlurEngine`),
 * layered stage surfaces (`Win32LayeredStageHostHwnd`), and `libjpeg-turbo` ([WindowsWicImageCodecNativeImpl]).
 */
class WindowsNativeFactory : NativeFactory {

    override val backendTarget: BackendTarget = BackendTarget.Windows

    override val backendName: String = "Windows (Win32 / ComCtl32 v6 / Direct2D)"

    override val layoutFactory: LayoutFactory = DesktopLayoutFactory

    override val supportsWindowStatePersistence: Boolean = true

    override val supportsHeadlessWindowMode: Boolean = true

    override val supportsScreenWakeLock: Boolean = true

    override val supportsClipboardService: Boolean = true

    override val supportsSecureCredentialStore: Boolean = true

    override val requiresUiThreadNativePeerLifecycle: Boolean = true

    override fun configureKNodeRuntime(eventLoop: KNodeEventLoop) {
        Win32DesktopRuntime.install(eventLoop = eventLoop, lazyDynamicLoading = false)
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    }

    override fun getPrimaryMonitorBounds(): Rect? = Win32NativeWindowHost.getPrimaryMonitorBounds()

    override fun isWindowRectOnScreen(rect: Rect): Boolean = Win32NativeWindowHost.isWindowRectOnScreen(rect)

    val imageCodec: WindowsWicImageCodecNativeImpl = WindowsWicImageCodecNativeImpl()

    init {
        Win32WinMain.ensureWindowsControlsInitialized()
        DesktopImageCodecHooks.install(backendName)
        ImageLoader.activeNativeCodec = imageCodec
        installSurfaceWidgetHook()
    }

    override fun createApplication(): ApplicationNativeImpl<*> {
        installSurfaceWidgetHook()
        return WindowsApplicationNativeImpl()
    }

    private fun installSurfaceWidgetHook() {
        SystemSurfaceWidgetHooks.createInteractiveSurfaceHandle = { role ->
            val handle = Win32HwndHandle("GenericUIInteractiveSurfaceW").apply {
                attributes["interactiveSurfaceRole"] = role
            }
            SystemSurfaceHandleDescriptor(
                handle = handle,
                apiName = "Win32 HWND / Direct2D"
            )
        }
    }

    override fun createWindow(): WindowNativeImpl<*> = WindowsWindowNativeImpl()

    override fun createMenuBar(): MenuBarNativeImpl<*> = WindowsMenuBarNativeImpl()

    override fun createMenu(): MenuNativeImpl<*> = WindowsMenuNativeImpl()

    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> =
        WindowsMenuItemNativeImpl(checkable = checkable, radio = radio)

    override fun createContextMenu(): ContextMenuNativeImpl<*> = WindowsContextMenuNativeImpl()

    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = WindowsDockWorkspaceNativeImpl()

    override fun createDockArea(): DockAreaNativeImpl<*> = WindowsDockAreaNativeImpl()

    override fun createDockGroup(): DockGroupNativeImpl<*> = WindowsDockGroupNativeImpl()

    override fun createDockPanel(): DockPanelNativeImpl<*> = WindowsDockPanelNativeImpl()

    override fun createDockWindow(): DockWindowNativeImpl<*> = WindowsDockWindowNativeImpl()

    override fun createToolPalette(): ToolPaletteNativeImpl<*> = WindowsToolPaletteNativeImpl()

    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        createContainer(classPrefix, "div")

    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> {
        val prefixTokens = classPrefix.lowercase().split(' ', '\t', '\n', '\r').filter { it.isNotEmpty() }.toSet()
        val tagLower = tagName.lowercase()
        val impl = when {
            tagLower == "genericui:splitpane" || "split-pane" in prefixTokens ->
                createSplitPane(classPrefix)
            tagLower == "genericui:mdicontainer" || tagLower == "genericui:mdiwindow" ||
                "mdi-container" in prefixTokens || "mdi-window" in prefixTokens ->
                createMdiContainer(classPrefix)
            tagLower == "details" || tagLower == "genericui:accordion" || tagLower == "genericui:accordionitem" ||
                "accordion" in prefixTokens || "collapse" in prefixTokens ->
                createCollapsibleSection(classPrefix)
            tagLower == "genericui:filedropzone" || "file-drop-zone" in prefixTokens || "drop-zone" in prefixTokens ->
                createFilePickerDropZone(classPrefix)
            tagLower == "genericui:drawer" ||
                "offcanvas" in prefixTokens ||
                "side-nav" in prefixTokens ||
                "drawer" in prefixTokens ||
                "navigation-rail" in prefixTokens ||
                "gui-adaptive-navigation-rail" in prefixTokens ->
                createDrawer(classPrefix)
            tagLower == "genericui:statusbar" || "status-bar" in prefixTokens ->
                createStatusBar(classPrefix)
            else -> WindowsContainerNativeImpl(
                widget = Win32HwndHandle("GenericUIContainerW"),
                classPrefix = classPrefix,
                tagName = tagName
            )
        }
        impl.nativeWidget.attributes["nativeImpl"] = impl
        return impl
    }

    internal fun createCollapsibleSection(classPrefix: String = "accordion"): WindowsCollapsibleSectionNativeImpl =
        WindowsCollapsibleSectionNativeImpl(Win32HwndHandle("GenericUICollapsibleSectionW"), classPrefix)

    internal fun createSplitPane(classPrefix: String = "split-pane"): WindowsSplitPaneNativeImpl =
        WindowsSplitPaneNativeImpl(Win32HwndHandle("GenericUISplitPaneW"), classPrefix)

    internal fun createMdiContainer(classPrefix: String = "mdi-container"): WindowsMdiContainerNativeImpl =
        WindowsMdiContainerNativeImpl(Win32HwndHandle("GenericUIMdiContainerW"), classPrefix)

    internal fun createDrawer(classPrefix: String = "offcanvas"): WindowsDrawerNativeImpl =
        WindowsDrawerNativeImpl(Win32HwndHandle("GenericUIDrawerW"), classPrefix)

    internal fun createStatusBar(classPrefix: String = "status-bar"): WindowsStatusBarNativeImpl =
        WindowsStatusBarNativeImpl(Win32HwndHandle("GenericUIStatusBarW"), classPrefix)

    internal fun createToolBar(): WindowsToolBarNativeImpl = WindowsToolBarNativeImpl()

    internal fun createRichTextEditor(): WindowsRichTextEditorNativeImpl = WindowsRichTextEditorNativeImpl()

    internal fun createCodeEditor(): WindowsCodeEditorNativeImpl = WindowsCodeEditorNativeImpl()

    internal fun createColorPicker(): WindowsColorPickerNativeImpl = WindowsColorPickerNativeImpl()

    internal fun createDateTimePicker(): WindowsDateTimePickerNativeImpl = WindowsDateTimePickerNativeImpl()

    internal fun createFilePickerDropZone(classPrefix: String = "file-drop-zone"): WindowsFilePickerDropZoneNativeImpl =
        WindowsFilePickerDropZoneNativeImpl(Win32HwndHandle("GenericUIFileDropZoneW"), classPrefix)

    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        WindowsStyledContainerNativeImpl(Win32HwndHandle("GenericUIStyledContainerW"), classPrefix, tagName)

    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        WindowsStyledComponentNativeImpl(Win32HwndHandle("GenericUIStyledComponentW"), classPrefix, tagName)

    override fun createBookContainer(): BookContainerNativeImpl<*> = WindowsBookContainerNativeImpl()

    override fun createScrollView(): ScrollViewNativeImpl<*> = WindowsScrollViewNativeImpl()

    override fun createScrollView(tagName: String): ScrollViewNativeImpl<*> =
        WindowsScrollViewNativeImpl().also {
            it.nativeWidget.attributes["tagName"] = tagName
        }

    override fun createDivider(): DividerNativeImpl<*> = WindowsDividerNativeImpl()

    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> =
        WindowsTextNativeImpl(Win32HwndHandle("Static"), tagName, classPrefix)

    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = WindowsMarkdownViewNativeImpl()

    override fun createImage(): ImageNativeImpl<*> = WindowsImageNativeImpl()

    override fun createTable(): TableNativeImpl<*> = WindowsTableNativeImpl()

    override fun createButton(classPrefix: String): ButtonNativeImpl<*> =
        WindowsButtonNativeImpl(Win32HwndHandle("Button"), classPrefix)

    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        WindowsStyledButtonNativeImpl(Win32HwndHandle("GenericUIStyledButtonW"), classPrefix)

    override fun createDropdown(): DropdownNativeImpl<*> = WindowsDropdownNativeImpl()

    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> =
        WindowsTextInputNativeImpl(Win32HwndHandle("Edit"), multiline)

    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> =
        WindowsStyledTextInputNativeImpl(
            widget = Win32HwndHandle("GenericUIStyledTextInputW"),
            multiline = multiline,
            classPrefix = classPrefix
        )

    override fun createSelect(editable: Boolean): SelectNativeImpl<*> = WindowsSelectNativeImpl().apply {
        if (editable) {
            setAttribute("data-control-variant", "combobox")
            setAttribute("data-allow-custom-input", "true")
        }
    }

    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> =
        WindowsCheckboxNativeImpl(
            widget = Win32HwndHandle(if (switchStyle) "GenericUISwitchW" else "Button"),
            switchStyle = switchStyle,
            radioStyle = radioStyle
        )

    override fun createRangeSlider(): RangeSliderNativeImpl<*> = WindowsRangeSliderNativeImpl()

    override fun createTab(closable: Boolean): TabNativeImpl<*> =
        WindowsTabNativeImpl(closable = closable)

    override fun createTabContainer(): TabContainerNativeImpl<*> = WindowsTabContainerNativeImpl()

    override fun createNavbar(): NavbarNativeImpl<*> = WindowsToolBarNativeImpl()

    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> =
        WindowsBottomNavigationBarNativeImpl()

    override fun createProgressBar(): ProgressBarNativeImpl<*> = WindowsProgressBarNativeImpl()

    override fun createSpinner(): SpinnerNativeImpl<*> = WindowsSpinnerNativeImpl()

    override fun createPopover(): PopoverNativeImpl<*> = WindowsPopoverNativeImpl()

    override fun createDialogWindow(): DialogWindowNativeImpl<*> = WindowsDialogWindowNativeImpl()

    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl =
        WindowsFileBrowserDialogNativeImpl()

    override fun createStandardDialogs(): StandardDialogsNativeImpl =
        WindowsStandardDialogsNativeImpl()

    override fun createLazyList(): LazyListNativeImpl<*> = WindowsLazyListNativeImpl()

    override fun createLazyGrid(): LazyGridNativeImpl<*> = WindowsLazyGridNativeImpl()

    override fun createTreeView(): TreeViewNativeImpl<*> = WindowsTreeViewNativeImpl()

    override fun createUiThreadDispatcher(): UiThreadDispatcherNativeImpl =
        WindowsUiThreadDispatcherNativeImpl()

    override fun createUiTimerScheduler(): UiTimerNativeImpl =
        WindowsUiTimerNativeImpl()

    override fun createAnimationScheduler(): AnimationNativeImpl =
        WindowsAnimationNativeImpl()

    override fun createPermissionManager(): PermissionManagerNativeImpl =
        WindowsPermissionManagerNativeImpl()

    override fun createScreenWakeLock(): ScreenWakeLockNativeImpl =
        WindowsScreenWakeLockNativeImpl()

    override fun createClipboardService(): ClipboardService =
        WindowsClipboardService()

    override fun createSecureCredentialStore(serviceName: String): SecureCredentialStoreNativeImpl =
        WindowsSecureCredentialStoreNativeImpl(serviceName)

    override fun createSystemTray(): SystemTrayNativeImpl = WindowsSystemTrayNativeImpl()

    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = WindowsNetworkMonitorNativeImpl()

    override fun createPreferenceStore(appName: String): PreferenceStoreNativeImpl =
        WindowsPreferenceStoreImpl(appName)

    override fun createConfigDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl =
        WindowsConfigDirectoryImpl(appName, subdirectory)

    override fun createCacheDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl =
        WindowsCacheDirectoryImpl(appName, subdirectory)

    override fun createDatabase(databaseName: String, filePath: String?, version: Int): DatabaseNativeImpl =
        WindowsDatabaseNativeImpl(
            databaseName = databaseName,
            filePath = filePath ?: "$databaseName.db",
            version = version
        )

    override fun createResourceResolver(): ResourceResolverNativeImpl =
        WindowsResourceResolverImpl()
}
