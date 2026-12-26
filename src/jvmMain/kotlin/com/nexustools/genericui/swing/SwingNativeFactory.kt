package com.nexustools.genericui.swing

import com.nexustools.genericui.component.layout.LayoutFactory
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.desktop.layout.DesktopLayoutFactory
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.system.ClipboardService
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.genericui.window.MainWindowSavedState
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.desktop.jvm.JvmDesktopRuntime
import com.nexustools.knode.jvm.KNodeJvmRuntime
import com.nexustools.knode.loop.KNodeEventLoop
import java.awt.AWTError
import java.awt.GraphicsEnvironment
import java.awt.HeadlessException
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.DropdownNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.nativeimpl.content.TableNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.dock.*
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
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl
import com.nexustools.genericui.nativeimpl.shell.*
import com.nexustools.genericui.nativeimpl.system.*
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.threading.UiThreadDispatcherNativeImpl

/**
 * Java Swing (`javax.swing.*` + Java2D + `ImageIO`) implementation of [NativeFactory].
 *
 * Uses `JFileChooser` with `FILES_ONLY` and `DIRECTORIES_ONLY` folder mode ([SwingFileBrowserDialogImpl]),
 * `JScrollPane` viewport listeners for true lazy loading/unloading ([SwingLazyListImpl], [SwingLazyGridImpl],
 * [SwingTreeViewImpl]), and `javax.imageio.ImageIO` ([SwingImageIoCodecImpl]) for [ImageLoader].
 */
class SwingNativeFactory : NativeFactory {
    override val backendTarget: com.nexustools.genericui.enums.system.BackendTarget =
        com.nexustools.genericui.enums.system.BackendTarget.Swing
    override val backendName: String = "swing"
    override val defaultTitleCapabilities: TitleCapabilities
        get() = SwingWindowImpl.DEFAULT_TITLE_CAPABILITIES
    override val supportsSystemTray: Boolean
        get() = SwingSystemTrayImpl.checkSystemTraySupported()
    override val supportsScreenWakeLock: Boolean = true
    override val supportsClipboardService: Boolean = true
    override val layoutFactory: LayoutFactory = DesktopLayoutFactory

    override val supportsWindowStatePersistence: Boolean = true

    override val supportsHeadlessWindowMode: Boolean = true

    override val requiresUiThreadNativePeerLifecycle: Boolean = true

    override fun configureKNodeRuntime(eventLoop: KNodeEventLoop) {
        KNodeJvmRuntime.install(eventLoop = eventLoop, lazyDynamicLoading = false)
        JvmDesktopRuntime.install(eventLoop = eventLoop, lazyDynamicLoading = false)
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    }

    override fun getPrimaryMonitorBounds(): Rect? {
        if (GraphicsEnvironment.isHeadless()) return null
        return try {
            val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
            val bounds = ge.defaultScreenDevice.defaultConfiguration.bounds
            if (bounds.width > 0 && bounds.height > 0) {
                Rect(bounds.x, bounds.y, bounds.width, bounds.height)
            } else {
                null
            }
        } catch (ex: HeadlessException) {
            null
        } catch (err: AWTError) {
            System.err.println("SwingNativeFactory: failed reading primary monitor bounds: ${err.message}")
            null
        }
    }

    override fun isWindowRectOnScreen(rect: Rect): Boolean {
        if (GraphicsEnvironment.isHeadless()) return true
        return try {
            val devices = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
            if (devices.isEmpty()) return true
            for (dev in devices) {
                val b = dev.defaultConfiguration.bounds
                if (b.width > 0 && b.height > 0 &&
                    MainWindowSavedState.intersectsVisibleArea(rect, Rect(b.x, b.y, b.width, b.height))
                ) {
                    return true
                }
            }
            false
        } catch (ex: HeadlessException) {
            true
        } catch (err: AWTError) {
            System.err.println("SwingNativeFactory: failed enumerating screen devices: ${err.message}")
            true
        }
    }

    init {
        SwingApplicationImpl.ensureSystemLookAndFeelAndThemeInitialized()
        ImageLoader.activeNativeCodec = SwingImageIoCodecImpl()
    }

    // Shell & Window
    override fun createApplication(): ApplicationNativeImpl<*> = SwingApplicationImpl()
    override fun createWindow(): WindowNativeImpl<*> = SwingWindowImpl()
    override fun createMenuBar(): MenuBarNativeImpl<*> = SwingMenuBarImpl()
    override fun createMenu(): MenuNativeImpl<*> = SwingMenuImpl()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = SwingMenuItemImpl(checkable, radio)
    override fun createContextMenu(): ContextMenuNativeImpl<*> = SwingContextMenuImpl()

    // Dockable Panel System (GIMP / Photoshop Studio)
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = SwingDockWorkspaceImpl()
    override fun createDockArea(): DockAreaNativeImpl<*> = SwingDockAreaImpl()
    override fun createDockGroup(): DockGroupNativeImpl<*> = SwingDockGroupImpl()
    override fun createDockPanel(): DockPanelNativeImpl<*> = SwingDockPanelImpl()
    override fun createDockWindow(): DockWindowNativeImpl<*> = SwingDockWindowImpl()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = SwingToolPaletteImpl()

    // Layout & Printable Book Documents
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = SwingContainerImpl(classPrefix)
    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> =
        SwingContainerImpl(classPrefix, tagName)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        SwingStyledContainerImpl(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        SwingStyledComponentImpl(classPrefix, tagName)
    override fun createBookContainer(): BookContainerNativeImpl<*> = SwingBookContainerImpl()
    override fun createScrollView(): ScrollViewNativeImpl<*> = SwingScrollViewImpl()
    override fun createDivider(): DividerNativeImpl<*> = SwingDividerImpl()

    // Typography & Content
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = SwingTextImpl(tagName, classPrefix)
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = SwingMarkdownViewImpl()
    override fun createImage(): ImageNativeImpl<*> = SwingImageImpl()
    override fun createTable(): TableNativeImpl<*> = SwingTableImpl()

    // Action & Form
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = SwingButtonImpl(classPrefix)
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = SwingStyledButtonImpl(classPrefix)
    override fun createDropdown(): DropdownNativeImpl<*> = SwingDropdownImpl()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = SwingTextInputImpl(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> =
        SwingStyledTextInputImpl(multiline, classPrefix)
    override fun createSelect(editable: Boolean): SelectNativeImpl<*> = SwingSelectImpl(editable = editable)
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = SwingCheckboxImpl(switchStyle, radioStyle)
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = SwingRangeSliderImpl()

    // Surface, Tabs, Navigation, Feedback & Overlay
    override fun createTab(closable: Boolean): TabNativeImpl<*> = SwingTabImpl(closable)
    override fun createTabContainer(): TabContainerNativeImpl<*> = SwingTabContainerImpl()
    override fun createNavbar(): NavbarNativeImpl<*> = SwingNavbarImpl()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = SwingBottomNavigationBarImpl()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = SwingProgressBarImpl()
    override fun createSpinner(): SpinnerNativeImpl<*> = SwingSpinnerImpl()
    override fun createPopover(): PopoverNativeImpl<*> = SwingPopoverImpl()

    // Dialogs & Native File/Folder Browser
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = SwingDialogWindowImpl()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = SwingFileBrowserDialogImpl()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = SwingStandardDialogsImpl()

    // Lazy Virtualized Lists, Grids & Trees
    override fun createLazyList(): LazyListNativeImpl<*> = SwingLazyListImpl()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = SwingLazyGridImpl()
    override fun createTreeView(): TreeViewNativeImpl<*> = SwingTreeViewImpl()

    // System Services
    override fun createUiThreadDispatcher(): UiThreadDispatcherNativeImpl = SwingUiThreadDispatcherNativeImpl()
    override fun createUiTimerScheduler(): UiTimerNativeImpl = SwingUiTimerImpl()
    override fun createAnimationScheduler(): AnimationNativeImpl = SwingAnimationNativeImpl()
    override fun createPermissionManager(): PermissionManagerNativeImpl = SwingPermissionManagerImpl()
    override fun createSystemTray(): SystemTrayNativeImpl = SwingSystemTrayImpl()
    override fun createScreenWakeLock(): ScreenWakeLockNativeImpl = SwingScreenWakeLockNativeImpl()
    override fun createClipboardService(): ClipboardService = SwingClipboardService()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = SwingNetworkMonitorImpl()
    override fun createPreferenceStore(appName: String): PreferenceStoreNativeImpl = SwingPreferenceStoreImpl(appName)
    override fun createConfigDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl =
        SwingUserDirectoryNativeImpl(appName = appName, subdirectory = subdirectory, isCache = false)
    override fun createCacheDirectory(appName: String, subdirectory: String): UserDirectoryNativeImpl =
        SwingUserDirectoryNativeImpl(appName = appName, subdirectory = subdirectory, isCache = true)
    override fun createDatabase(
        databaseName: String,
        filePath: String?,
        version: Int
    ): DatabaseNativeImpl = SwingDatabaseNativeImpl(
        databaseName = databaseName,
        filePath = filePath ?: "$databaseName.db",
        version = version
    )
    override fun createResourceResolver(): com.nexustools.genericui.resources.ResourceResolverNativeImpl =
        SwingResourceResolverImpl()
}
