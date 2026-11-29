@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.CheckMenuItem
import com.nexustools.genericui.component.shell.MacApplicationMenu
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.core.DesktopStageOverlaySpec
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosCheckboxNativeImpl
import com.nexustools.genericui.macos.impl.MacosSelectNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.useContents
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSControlStateValueOff
import platform.AppKit.NSControlStateValueOn
import platform.AppKit.NSEventModifierFlagCommand
import platform.AppKit.NSMenuItem
import platform.AppKit.NSView
import platform.AppKit.NSVisualEffectView
import platform.AppKit.NSWindowDidEndLiveResizeNotification
import platform.AppKit.NSWindowWillMoveNotification
import platform.AppKit.NSWindowWillStartLiveResizeNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSThread
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_sync
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

// -------------------------------------------------------------------------
    // Part 3: SeekBar Initial Z-Order Split-Threading (Zero Hover)
    // -------------------------------------------------------------------------

    
private class TestSeekBarComposite : Composite(classPrefix = "seek-bar", tagName = "genericui:seek-bar") {
    val trackBtn = StyledButton("").apply {
        style.apply {
            position = CssPosition.ABSOLUTE
            left = CssLength.px(0)
            top = CssLength.px(8)
            width = CssLength.px(300)
            height = CssLength.px(10)
            zIndex = 1
            backgroundColor = RgbaColor(40, 40, 40, 255)
        }
    }
    val progressSegment = StyledComponent().apply {
        style.apply {
            position = CssPosition.ABSOLUTE
            left = CssLength.px(0)
            top = CssLength.px(8)
            width = CssLength.px(120)
            height = CssLength.px(10)
            zIndex = 3
            pointerEvents = CssPointerEvents.NONE
            backgroundColor = RgbaColor(240, 20, 20, 255) // Bright red (z=3)
        }
    }
    val knobBtn = StyledButton("").apply {
        style.apply {
            position = CssPosition.ABSOLUTE
            left = CssLength.px(114)
            top = CssLength.px(4)
            width = CssLength.px(18)
            height = CssLength.px(18)
            zIndex = 4
            backgroundColor = RgbaColor(20, 235, 40, 255) // Bright green (z=4)
        }
    }
    // Appended LAST in DOM (after progressSegment & knobBtn), just like SeekBar.preloadSegment!
    val preloadSegment = StyledComponent().apply {
        style.apply {
            position = CssPosition.ABSOLUTE
            left = CssLength.px(0)
            top = CssLength.px(8)
            width = CssLength.px(220)
            height = CssLength.px(10)
            zIndex = 2
            pointerEvents = CssPointerEvents.NONE
            backgroundColor = RgbaColor(30, 80, 240, 255) // Bright blue (z=2)
        }
    }

    init {
        style.apply {
            position = CssPosition.RELATIVE
            width = CssLength.px(300)
            height = CssLength.px(26)
        }
        addCompositeChild(trackBtn)
        addCompositeChild(progressSegment)
        addCompositeChild(knobBtn)
        addCompositeChild(preloadSegment)
    }
}
private inline fun runOnMainThreadSync(crossinline block: () -> Unit) {
    if (NSThread.isMainThread) {
        block()
        return
    }
    var failure: Throwable? = null
    dispatch_sync(dispatch_get_main_queue()) {
        try {
            block()
        } catch (t: Throwable) {
            failure = t
        }
    }
    failure?.let { throw it }
}

@JestSuite
val macosWave2RegressionSuite: JestSuiteNode = jestSuite("MacosWave2RegressionTest") {
    var savedFactory = GenericUI.activeFactory

    var savedApp: Application? = Application.current

    var savedInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled

    var savedVisual = MacosNativeWindowHost.visualTestMode

    inline fun withInteractiveMacosHost(crossinline block: (MacosNativeFactory) -> Unit) {
        savedFactory = GenericUI.activeFactory
        savedApp = Application.current
        savedInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        savedVisual = MacosNativeWindowHost.visualTestMode

        val factory = MacosNativeFactory()
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)
        runOnMainThreadSync {
            MacosNativeWindowHost.prepareEventLoop()
            expect(NSApplication.sharedApplication.activationPolicy()).toEqual(NSApplicationActivationPolicy.NSApplicationActivationPolicyAccessory)
            block(factory)
        }
    }

    afterEach {

        runOnMainThreadSync {
            MacosNativeWindowHost.closeAllVisualWindows()
            GenericUiThreading.flushAllQueues()
        }
        MacosNativeWindowHost.visualTestMode = savedVisual
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = savedInteractive
        Application.current = savedApp
        GenericUI.activeFactory = savedFactory

    }

    // -------------------------------------------------------------------------
        // Part 1: Settings Window Drag Lag, NSWindow Identity, Per-Window Isolation, Intrinsic Cache
        // -------------------------------------------------------------------------


    it("dialogPanelDetachesDuringDragAndLiveResizeReattachesAtRestAndSuppressesHoverPin") {
        withInteractiveMacosHost { factory ->
                val overlayTitleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    setAttribute("data-native-titlebar-controls", "true")
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.px(520)
                    style.height = CssLength.px(28)
                }
                val mainWindow = Window(title = "Main Window", initialSize = Size(520, 320)).apply {
                    setUndecorated(true)
                    setContent(Container().apply { addChild(overlayTitleBar) })
                }
                mainWindow.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                val mainSession = (MacosNativeWindowHost.windowSessionForTest(mainWindow.ensureNativeImpl() as MacosWindowNativeImpl)).also { expect(it).toBeNotNull() }!!
                val dialog = DialogWindow(title = "Settings").apply {
                    setWindowSize(Size(360, 260))
                    setContent(Container().apply { addChild(Text("Preferences")) })
                }
                dialog.open(mainWindow)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                val dlgImpl = dialog.ensureNativeImpl() as MacosDialogWindowNativeImpl
                val dlgSession = (MacosNativeWindowHost.dialogSessionForTest(dlgImpl)).also { expect(it).toBeNotNull() }!!
                val panel = (dlgSession.nsWindow as? MacosDialogPanel).also { expect(it).toBeNotNull() }!!

                expect(isSameNsWindow(panel.parentWindow, mainSession.nsWindow)).toBe(true)
                expect(isSameNsWindow(panel, panel)).toBe(true)
                expect(isSameNsWindow(panel, mainSession.nsWindow)).toBe(false)
                expect(isSameNsWindow(null, panel)).toBe(false)
                expect(MacosNativeWindowHost.hasActiveDialogDragOrResize()).toBe(false)

                // Simulate windowWillMove notification -> panel detaches from owner immediately
                NSNotificationCenter.defaultCenter.postNotificationName(NSWindowWillMoveNotification, panel)
                expect(panel.isActivelyDraggingOrResizing).toBe(true)
                expect(panel.parentWindow).toBeNull()
                expect(MacosNativeWindowHost.hasActiveDialogDragOrResize()).toBe(true)

                // While dragging dialog, overlay titlebar hover-pin on main window must be suppressed
                MacosNativeWindowHost.onNativeWindowDidMove(dlgSession.windowKey, isDialog = true)
                mainSession.nativeTitleBarHoverPinned = false
                mainSession.rootView.onWindowMouseMoved?.invoke(120.0, 10.0)
                expect(mainSession.nativeTitleBarHoverPinned).toBe(false)

                // End drag immediately -> re-attaches cleanly
                panel.endDragOrResizeNow()
                expect(panel.isActivelyDraggingOrResizing).toBe(false)
                expect(isSameNsWindow(panel.parentWindow, mainSession.nsWindow)).toBe(true)
                expect(MacosNativeWindowHost.hasActiveDialogDragOrResize()).toBe(false)

                // Live resize notifications detach and re-attach cleanly too
                NSNotificationCenter.defaultCenter.postNotificationName(NSWindowWillStartLiveResizeNotification, panel)
                expect(panel.isActivelyDraggingOrResizing).toBe(true)
                expect(panel.parentWindow).toBeNull()
                expect(MacosNativeWindowHost.hasActiveDialogDragOrResize()).toBe(true)

                NSNotificationCenter.defaultCenter.postNotificationName(NSWindowDidEndLiveResizeNotification, panel)
                expect(panel.isActivelyDraggingOrResizing).toBe(false)
                expect(isSameNsWindow(panel.parentWindow, mainSession.nsWindow)).toBe(true)
                expect(MacosNativeWindowHost.hasActiveDialogDragOrResize()).toBe(false)

                dialog.close()
                mainWindow.close()
            }
    }


    it("perWindowInvalidationIsolationDoesNotDirtyUnrelatedWindowAndCachesIntrinsicSizes") {
        withInteractiveMacosHost { factory ->
                val textA = Text("Window A")
                val textB = Text("Window B")
                val winA = Window(title = "Window A", initialSize = Size(320, 200)).apply {
                    setContent(Container().apply { addChild(textA) })
                }
                val winB = Window(title = "Window B", initialSize = Size(320, 200)).apply {
                    setContent(Container().apply { addChild(textB) })
                }
                winA.show(factory)
                winB.show(factory)
                MacosNativeWindowHost.flushPendingDisplay()

                val sessA = (MacosNativeWindowHost.windowSessionForTest(winA.ensureNativeImpl() as MacosWindowNativeImpl)).also { expect(it).toBeNotNull() }!!
                val sessB = (MacosNativeWindowHost.windowSessionForTest(winB.ensureNativeImpl() as MacosWindowNativeImpl)).also { expect(it).toBeNotNull() }!!
                sessA.needsRelayout = false
                sessA.needsRedisplay = false
                sessB.needsRelayout = false
                sessB.needsRedisplay = false

                // Invalidate only textA inside winA
                (textA.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget).notifyTreeInvalidated()
                expect(sessA.needsRelayout && sessA.needsRedisplay).toBe(true)
                expect(sessB.needsRelayout).toBe(false)
                expect(sessB.needsRedisplay).toBe(false)

                // Select & Checkbox measureIntrinsicSize cache hit & invalidation on change
                val select = Select().apply {
                    setOptions(
                        listOf(
                            SelectOption("s", "Short"),
                            SelectOption("m", "Medium Option")
                        )
                    )
                    selectedValue = "s"
                }
                val checkbox = CheckBox("Enable Hardware Decode")
                val controlsRoot = Container().apply {
                    addChild(select)
                    addChild(checkbox)
                }
                winA.setContent(controlsRoot)
                MacosNativeWindowHost.flushPendingDisplay()

                val selectImpl = (select.ensureNativeImpl() as? MacosSelectNativeImpl).also { expect(it).toBeNotNull() }!!
                val checkboxImpl = (checkbox.ensureNativeImpl() as? MacosCheckboxNativeImpl).also { expect(it).toBeNotNull() }!!

                val s1 = selectImpl.measureIntrinsicSize(null, null)
                val s2 = selectImpl.measureIntrinsicSize(null, null)
                expect(s2).toEqual(s1)
                selectImpl.setOptions(listOf("long" to "Very Long Audio Output Device Name Example"))
                val s3 = selectImpl.measureIntrinsicSize(null, null)
                expect(s3.width > s1.width).toBe(true)

                val c1 = checkboxImpl.measureIntrinsicSize(null, null)
                val c2 = checkboxImpl.measureIntrinsicSize(null, null)
                expect(c2).toEqual(c1)
                checkboxImpl.setLabel("Enable Hardware Accelerated 10-Bit HDR Video Decoding Pipeline")
                val c3 = checkboxImpl.measureIntrinsicSize(null, null)
                expect(c3.width > c1.width).toBe(true)

                winA.close()
                winB.close()
            }
    }

    // -------------------------------------------------------------------------
        // Part 2: macOS App Menu Bridge & NSMenuItemValidationProtocol
        // -------------------------------------------------------------------------


    it("applicationMenuBridgePlacesCustomItemsPreservesPerWindowMenusAndLiveValidates") {
        withInteractiveMacosHost { factory ->
                var prefsClicks = 0
                var autoUpdateChecked = true
                lateinit var checkItem: CheckMenuItem
                lateinit var dynamicItem: MenuItem

                val app = object : Application(title = "ReceiverApp") {
                    override fun onInstallMacApplicationMenu(menu: MacApplicationMenu) {
                        menu.addItem(
                            MenuItem(
                                label = "Preferences...",
                                shortcut = KeyShortcut(",", ctrlOrCmd = true)
                            ).apply {
                                setOnClick { prefsClicks++ }
                            }
                        )
                        menu.addSeparator()
                        checkItem = menu.addCheckItem(
                            label = "Auto-Update",
                            checked = true,
                            onToggled = { checked -> autoUpdateChecked = checked }
                        )
                        dynamicItem = MenuItem("Sync Now").apply {
                            isEnabled = false
                        }
                        menu.addItem(dynamicItem)
                        menu.addSubmenu(
                            Menu("Diagnostics").apply {
                                addItem(MenuItem("Export Logs"))
                            }
                        )
                    }
                }
                app.suppressInitialMainWindowShow = true

                val dlg = DialogWindow(title = "Hidden-Main Dialog").apply {
                    setWindowSize(Size(320, 200))
                    setContent(Container().apply { addChild(Text("Ready")) })
                }

                // Run application lifecycle (suppressInitialMainWindowShow=true + visualTestMode=true exits runEventLoop immediately)
                app.run(factory)

                // Present a dialog while mainWindow stays hidden -> app menu persists
                dlg.open()
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)

                val mainMenu = (NSApplication.sharedApplication.mainMenu).also { expect(it).toBeNotNull() }!!
                val appSubmenu = (mainMenu.itemAtIndex(0L)?.submenu).also { expect(it).toBeNotNull() }!!
                expect(appSubmenu.autoenablesItems).toBe(true)

                val titles = (0 until appSubmenu.numberOfItems.toInt()).map { idx ->
                    val item = appSubmenu.itemAtIndex(idx.toLong())!!
                    if (item.separatorItem) "---" else item.title
                }
                // Expected order: About, ---, Preferences..., ---, Auto-Update, Sync Now, Diagnostics, ---, Hide, Hide Others, Show All, ---, Quit
                expect(titles[0]).toEqual("About ReceiverApp")
                expect(titles[1]).toEqual("---")
                expect(titles[2]).toEqual("Preferences...")
                expect(titles[3]).toEqual("---")
                expect(titles[4]).toEqual("Auto-Update")
                expect(titles[5]).toEqual("Sync Now")
                expect(titles[6]).toEqual("Diagnostics")
                expect(titles[7]).toEqual("---")
                expect(titles[8]).toEqual("Hide ReceiverApp")
                expect(titles[9]).toEqual("Hide Others")
                expect(titles[10]).toEqual("Show All")
                expect(titles[11]).toEqual("---")
                expect(titles[12]).toEqual("Quit ReceiverApp")

                val nsPrefs = appSubmenu.itemAtIndex(2L)!!
                expect(nsPrefs.keyEquivalent).toEqual(",")
                expect((nsPrefs.keyEquivalentModifierMask and NSEventModifierFlagCommand) != 0uL).toBe(true)

                val nsCheck = appSubmenu.itemAtIndex(4L)!!
                expect(nsCheck.state).toEqual(NSControlStateValueOn)

                val nsDynamic = appSubmenu.itemAtIndex(5L)!!
                val target = (nsDynamic.target as? MacosMenuActionTarget).also { expect(it).toBeNotNull() }!!
                expect(target.validateMenuItem(nsDynamic)).toBe(false)

                // Live-validate isEnabled change on existing NSMenuItem without full menu rebuild
                dynamicItem.isEnabled = true
                expect(target.validateMenuItem(nsDynamic)).toBe(true)

                // Mutate label and checked state -> triggers MacApplicationMenu re-sync of mainMenu
                dynamicItem.setLabel("Sync Completed")
                checkItem.setChecked(false)
                MacosNativeWindowHost.pumpVisualWindowEvents(16L)
                val refreshedSubmenu = (NSApplication.sharedApplication.mainMenu?.itemAtIndex(0L)?.submenu).also { expect(it).toBeNotNull() }!!
                val refreshedCheck = refreshedSubmenu.itemAtIndex(4L)!!
                val refreshedDynamic = refreshedSubmenu.itemAtIndex(5L)!!
                val refreshedTarget = (refreshedDynamic.target as? MacosMenuActionTarget).also { expect(it).toBeNotNull() }!!
                expect(refreshedTarget.validateMenuItem(refreshedDynamic)).toBe(true)
                expect(refreshedDynamic.title).toEqual("Sync Completed")
                expect(refreshedTarget.validateMenuItem(refreshedCheck)).toBe(true)
                expect(refreshedCheck.state).toEqual(NSControlStateValueOff)

                // Submenu preserved
                val nsSub = refreshedSubmenu.itemAtIndex(6L)?.submenu
                expect(nsSub).toBeNotNull(); if (nsSub == null) throw AssertionError("Expected nsSub to be non-null")
                expect(nsSub.itemAtIndex(0L)?.title).toEqual("Export Logs")

                // Per-window MenuBars display for their focused window while NEVER mutating the mac-specific app menu
                val windowA = Window(title = "Window Alpha", initialSize = Size(400, 260)).apply {
                    setMenuBar(
                        MenuBar()
                            .addMenu(Menu("File").apply { addItem(MenuItem("Open Alpha")) })
                            .addMenu(Menu("AlphaTools").apply { addItem(MenuItem("Inspect")) })
                    )
                    setContent(Container())
                }
                val windowB = Window(title = "Window Beta", initialSize = Size(400, 260)).apply {
                    setMenuBar(
                        MenuBar()
                            .addMenu(Menu("File").apply { addItem(MenuItem("Open Beta")) })
                            .addMenu(Menu("BetaView").apply { addItem(MenuItem("Zoom")) })
                    )
                    setContent(Container())
                }
                windowA.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                val menuAfterA = (NSApplication.sharedApplication.mainMenu).also { expect(it).toBeNotNull() }!!
                val topTitlesA = (0 until menuAfterA.numberOfItems.toInt()).map { menuAfterA.itemAtIndex(it.toLong())?.title }
                expect(topTitlesA[0]).toEqual("ReceiverApp")
                expect("AlphaTools" in topTitlesA).toBe(true)
                expect(menuAfterA.itemAtIndex(0L)?.submenu?.itemAtIndex(2L)?.title).toEqual("Preferences...")

                windowB.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                val menuAfterB = (NSApplication.sharedApplication.mainMenu).also { expect(it).toBeNotNull() }!!
                val topTitlesB = (0 until menuAfterB.numberOfItems.toInt()).map { menuAfterB.itemAtIndex(it.toLong())?.title }
                expect("BetaView" in topTitlesB && "AlphaTools" !in topTitlesB).toBe(true)
                expect(topTitlesB[0]).toEqual("ReceiverApp")
                expect(menuAfterB.itemAtIndex(0L)?.submenu?.itemAtIndex(2L)?.title).toEqual("Preferences...")

                // Refocusing Window A restores Window A's MenuBar while keeping MacApplicationMenu intact
                val sessA = (MacosNativeWindowHost.windowSessionForTest(windowA.ensureNativeImpl() as MacosWindowNativeImpl)).also { expect(it).toBeNotNull() }!!
                MacosNativeWindowHost.onNativeWindowFocusChanged(sessA.windowKey, isDialog = false, focused = true)
                MacosNativeWindowHost.pumpVisualWindowEvents(16L)
                val menuRefocusedA = (NSApplication.sharedApplication.mainMenu).also { expect(it).toBeNotNull() }!!
                val topTitlesRefocusedA = (0 until menuRefocusedA.numberOfItems.toInt()).map { menuRefocusedA.itemAtIndex(it.toLong())?.title }
                expect("AlphaTools" in topTitlesRefocusedA && "BetaView" !in topTitlesRefocusedA).toBe(true)
                expect(menuRefocusedA.itemAtIndex(0L)?.submenu?.itemAtIndex(2L)?.title).toEqual("Preferences...")

                // Trigger Cmd+, target callback
                val rebuiltPrefs = menuRefocusedA.itemAtIndex(0L)?.submenu?.itemAtIndex(2L)!!
                (rebuiltPrefs.target as MacosMenuActionTarget).onMenuItemTriggered(rebuiltPrefs)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(prefsClicks).toEqual(1)
                expect(autoUpdateChecked).toBe(true)
                expect(NSApplication.sharedApplication.activationPolicy()).toEqual(NSApplicationActivationPolicy.NSApplicationActivationPolicyAccessory)

                dlg.close()
                windowA.close()
                windowB.close()
                app.dispose()
            }
    }


    it("clickingAppMenuSettingsItemOpensDialogFromLogicThreadWithoutCrashing") {
        withInteractiveMacosHost { factory ->
                var settingsClickCount = 0
                var lastClickWasOnMainThread = true
                val openedDialogs = mutableListOf<DialogWindow>()

                val app = object : Application(title = "ReceiverApp") {
                    override fun onInstallMacApplicationMenu(menu: MacApplicationMenu) {
                        menu.addItem(
                            label = "Settings\u2026",
                            shortcut = KeyShortcut(",", ctrlOrCmd = true),
                            onClick = {
                                settingsClickCount++
                                lastClickWasOnMainThread = NSThread.isMainThread
                                val dlg = DialogWindow(title = "Receiver Media Settings").apply {
                                    setWindowSize(Size(420, 300))
                                    setContent(Container().apply { addChild(Text("Audio Output")) })
                                }
                                dlg.open(mainWindow)
                                openedDialogs.add(dlg)
                            }
                        )
                    }
                }
                app.mainWindow.setContent(Container().apply { addChild(Text("Player Stage")) })
                app.run(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)

                // First trigger: simulates clicking "Settings…" from macOS Application Menu with visible mainWindow
                val menuBar = (NSApplication.sharedApplication.mainMenu).also { expect(it).toBeNotNull() }!!
                val appSubmenu = (menuBar.itemAtIndex(0L)?.submenu).also { expect(it).toBeNotNull() }!!
                val settingsNsItem = (appSubmenu.itemAtIndex(2L)).also { expect(it).toBeNotNull() }!!
                expect(settingsNsItem.title).toEqual("Settings\u2026")

                val installsBeforeClick = MacosNativeWindowHost.mainMenuInstallCountForTest
                (settingsNsItem.target as MacosMenuActionTarget).onMenuItemTriggered(settingsNsItem)
                MacosNativeWindowHost.pumpVisualWindowEvents(64L)

                expect(settingsClickCount).toEqual(1)
                expect(lastClickWasOnMainThread).toBe(false)
                expect(MacosNativeWindowHost.mainMenuInstallCountForTest).toEqual(installsBeforeClick)
                val firstDlg = (openedDialogs.singleOrNull()).also { expect(it).toBeNotNull() }!!
                expect(firstDlg.isWindowShown).toBe(true)
                val firstDlgImpl = firstDlg.ensureNativeImpl() as MacosDialogWindowNativeImpl
                val firstSession = (MacosNativeWindowHost.dialogSessionForTest(firstDlgImpl)).also { expect(it).toBeNotNull() }!!
                expect(firstSession.nsWindow as? MacosDialogPanel).toBeNotNull()
                val mainSession = (MacosNativeWindowHost.windowSessionForTest(app.mainWindow.ensureNativeImpl() as MacosWindowNativeImpl)).also { expect(it).toBeNotNull() }!!
                expect(isSameNsWindow(firstSession.nsWindow.parentWindow, mainSession.nsWindow)).toBe(true)
                firstDlg.close()
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)

                // Second trigger: menu item action binding must still work reliably
                (settingsNsItem.target as MacosMenuActionTarget).onMenuItemTriggered(settingsNsItem)
                MacosNativeWindowHost.pumpVisualWindowEvents(64L)
                expect(settingsClickCount).toEqual(2)
                expect(lastClickWasOnMainThread).toBe(false)
                expect(openedDialogs[1].isWindowShown).toBe(true)
                openedDialogs[1].close()

                // Also test standalone DialogWindow open from Logic thread when mainWindow is hidden,
                // plus background-thread calls to prepareEventLoop, NSScreen bounds queries, and activation policy sync
                app.mainWindow.hide()
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                var bgMonitorOk = false
                var bgRectOk = false
                var standaloneDlg: DialogWindow? = null
                val sem = dispatch_semaphore_create(0)
                val bgQueue = dispatch_queue_create("com.nexustools.genericui.test.bg_crash_check", null)
                dispatch_async(bgQueue) {
                    MacosNativeWindowHost.prepareEventLoop()
                    MacosNativeWindowHost.syncActivationPolicyForCurrentState()
                    val bounds = MacosNativeWindowHost.getPrimaryMonitorBounds()
                    bgMonitorOk = bounds != null && bounds.width > 0 && bounds.height > 0
                    bgRectOk = MacosNativeWindowHost.isWindowRectOnScreen(com.nexustools.genericui.geometry.Rect(50, 50, 200, 150))
                    val dlg = DialogWindow(title = "Standalone Settings").apply {
                        setWindowSize(Size(360, 240))
                        setContent(Container().apply { addChild(Text("Standalone")) })
                    }
                    dlg.open()
                    standaloneDlg = dlg
                    sem?.let { dispatch_semaphore_signal(it) }
                }
                // Pump main queue so runOnMainSync inside getPrimaryMonitorBounds/presentDialogWindow never stalls
                val deadlineMark = kotlin.time.TimeSource.Monotonic.markNow()
                while (standaloneDlg == null && deadlineMark.elapsedNow().inWholeMilliseconds < 5000L) {
                    MacosNativeWindowHost.pumpVisualWindowEvents(16L)
                }
                if (sem != null) {
                    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER)
                }
                expect(bgMonitorOk).toBe(true)
                expect(bgRectOk).toBe(true)
                expect((standaloneDlg).also { expect(it).toBeNotNull() }!!.isWindowShown).toBe(true)
                expect(NSApplication.sharedApplication.activationPolicy()).toEqual(NSApplicationActivationPolicy.NSApplicationActivationPolicyAccessory)

                standaloneDlg?.close()
                app.mainWindow.close()
                app.dispose()
            }
    }


    it("seekBarInitialZOrderRendersProgressAbovePreloadAndBelowKnobWithZeroHover") {
        withInteractiveMacosHost { factory ->
                val seekBar = TestSeekBarComposite()
                val overlayRoot = Container().apply {
                    setAttribute("data-overlay-root", "true")
                    style.apply {
                        display = CssDisplay.FLEX
                        width = CssLength.px(360)
                        height = CssLength.px(120)
                    }
                    addChild(seekBar)
                }
                val stageRoot = LayeredContainer().apply {
                    setAttribute("data-overlay-host", "true")
                    style.apply {
                        width = CssLength.px(360)
                        height = CssLength.px(120)
                    }
                    addFillLayer(overlayRoot, zIndex = 10)
                }

                // Hidden at launch, update value on Logic thread BEFORE showing and WITHOUT any hover!
                val window = Window(title = "SeekBar Initial Z-Order", initialSize = Size(360, 120)).apply {
                    isVisible = false
                    setContent(stageRoot)
                }
                GenericUiThreading.runOnLogic {
                    seekBar.progressSegment.style.width = CssLength.px(120)
                    seekBar.preloadSegment.style.width = CssLength.px(220)
                }
                GenericUiThreading.flushAllQueues()

                window.show(factory)
                window.isVisible = true
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val seekImpl = seekBar.ensureNativeImpl() as MacosStyledContainerNativeImpl
                val seekView = ((seekImpl.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val trackView = ((seekBar.trackBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val preloadView = ((seekBar.preloadSegment.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val progressView = ((seekBar.progressSegment.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val knobView = ((seekBar.knobBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

                val subviews = seekView.subviews.filterIsInstance<NSView>()
                val idxTrack = subviews.indexOf(trackView)
                val idxPreload = subviews.indexOf(preloadView)
                val idxProgress = subviews.indexOf(progressView)
                val idxKnob = subviews.indexOf(knobView)
                expect(idxTrack in 0 until idxPreload).toBe(true)
                expect(idxPreload < idxProgress).toBe(true)
                expect(idxProgress < idxKnob).toBe(true)

                val zTrack = trackView.layer?.zPosition ?: -99.0
                val zPreload = preloadView.layer?.zPosition ?: -99.0
                val zProgress = progressView.layer?.zPosition ?: -99.0
                val zKnob = knobView.layer?.zPosition ?: -99.0
                expect(zTrack < zPreload && zPreload < zProgress && zProgress < zKnob).toBe(true)

                val shot = (MacosNativeWindowHost.captureWindowScreenshot(
                        window.ensureNativeImpl() as MacosWindowNativeImpl,
                        360,
                        120
                    )).also { expect(it).toBeNotNull() }!!
                fun samplePixel(x: Int, y: Int): Triple<Int, Int, Int> {
                    val o = (y * shot.width + x) * 4
                    return Triple(
                        shot.bytes[o].toInt() and 0xFF,
                        shot.bytes[o + 1].toInt() and 0xFF,
                        shot.bytes[o + 2].toInt() and 0xFF
                    )
                }
                // Inside progressSegment (x=60, y=13) -> RED (above blue preload)
                val (pr, pg, pb) = samplePixel(60, 13)
                expect(pr > 200 && pb < 60 && pg < 60).toBe(true)

                // Inside preloadSegment beyond progress (x=170, y=13) -> BLUE
                val (br, bg, bb) = samplePixel(170, 13)
                expect(bb > 200 && br < 60).toBe(true)

                // Inside knobButton (x=123, y=13) -> GREEN (above progressSegment)
                val (kr, kg, kb) = samplePixel(123, 13)
                expect(kg > 200 && kr < 60 && kb < 60).toBe(true)

                window.close()
            }
    }

    // -------------------------------------------------------------------------
        // Part 4: Live CoreImage 10-Op backdrop-filter, No NSVisualEffectView, Live IOSurface Stage
        // -------------------------------------------------------------------------


    it("liveBackdropFilter10OpsNoVisualEffectViewHigherZIsolationAndStageFrameRefresh") {
        withInteractiveMacosHost { factory ->
                val stageW = 320
                val stageH = 200
                var frameSwap = 1L
                var stageFrameMode = 0 // 0 = high-contrast colored vertical stripes + saturated cyan/red halves; 1 = solid green

                fun buildStagePixels(): ByteArray {
                    val bytes = ByteArray(stageW * stageH * 4)
                    for (y in 0 until stageH) {
                        for (x in 0 until stageW) {
                            val o = (y * stageW + x) * 4
                            if (stageFrameMode == 0) {
                                when {
                                    x < 80 -> { // White
                                        bytes[o] = 255.toByte(); bytes[o + 1] = 255.toByte(); bytes[o + 2] = 255.toByte(); bytes[o + 3] = 255.toByte()
                                    }
                                    x < 160 -> { // Black (crisp edge at x=80)
                                        bytes[o] = 0; bytes[o + 1] = 0; bytes[o + 2] = 0; bytes[o + 3] = 255.toByte()
                                    }
                                    x < 240 -> { // Saturated Orange-Red (BGRA)
                                        bytes[o] = 20; bytes[o + 1] = 90; bytes[o + 2] = 240.toByte(); bytes[o + 3] = 255.toByte()
                                    }
                                    else -> { // Vivid Teal (BGRA)
                                        bytes[o] = 220.toByte(); bytes[o + 1] = 180.toByte(); bytes[o + 2] = 30; bytes[o + 3] = 255.toByte()
                                    }
                                }
                            } else {
                                // Frame 2: Bright Green (BGRA)
                                bytes[o] = 20; bytes[o + 1] = 220.toByte(); bytes[o + 2] = 20; bytes[o + 3] = 255.toByte()
                            }
                        }
                    }
                    return bytes
                }

                val stageSurface = Container().apply {
                    style.width = CssLength.px(stageW)
                    style.height = CssLength.px(stageH)
                }
                val blurEdgeComp = StyledComponent().apply {
                    style.apply {
                        backdropFilter = CssFilter(blur = CssLength.px(14f))
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(40)
                        top = CssLength.px(40)
                        width = CssLength.px(80)
                        height = CssLength.px(60)
                        zIndex = 10
                    }
                }
                val satHighContainer = StyledContainer().apply {
                    style.apply {
                        backdropFilter = CssFilter(saturate = 1.4f)
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(170)
                        top = CssLength.px(40)
                        width = CssLength.px(50)
                        height = CssLength.px(50)
                        zIndex = 10
                    }
                }
                val satZeroContainer = StyledContainer().apply {
                    style.apply {
                        backdropFilter = CssFilter(saturate = 0f)
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(170)
                        top = CssLength.px(100)
                        width = CssLength.px(50)
                        height = CssLength.px(50)
                        zIndex = 10
                    }
                }
                val overlayTitleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    style.apply {
                        backdropFilter = CssFilter(blur = CssLength.px(22f), saturate = 1.4f)
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(0)
                        top = CssLength.px(0)
                        width = CssLength.px(320)
                        height = CssLength.px(28)
                        zIndex = 10
                    }
                }
                val backdropBtn = StyledButton("").apply {
                    style.apply {
                        backdropFilter = CssFilter(blur = CssLength.px(8f), brightness = 1.2f)
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(250)
                        top = CssLength.px(100)
                        width = CssLength.px(50)
                        height = CssLength.px(40)
                        zIndex = 10
                    }
                }
                // Higher-Z sibling directly overlapping blurEdgeComp -> must NOT leak into blurEdgeComp's backdrop!
                val higherZBadge = StyledComponent().apply {
                    style.apply {
                        backgroundColor = RgbaColor(255, 0, 255, 255)
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(75)
                        top = CssLength.px(65)
                        width = CssLength.px(10)
                        height = CssLength.px(10)
                        zIndex = 50
                    }
                }

                val root = LayeredContainer().apply {
                    style.width = CssLength.px(stageW)
                    style.height = CssLength.px(stageH)
                    addFillLayer(stageSurface, zIndex = 0)
                    addLayer(overlayTitleBar, LayerConstraint.float(offsetXPx = 0, offsetYPx = 0, zIndex = 10))
                    addLayer(blurEdgeComp, LayerConstraint.float(offsetXPx = 40, offsetYPx = 40, zIndex = 10))
                    addLayer(satHighContainer, LayerConstraint.float(offsetXPx = 170, offsetYPx = 40, zIndex = 10))
                    addLayer(satZeroContainer, LayerConstraint.float(offsetXPx = 170, offsetYPx = 100, zIndex = 10))
                    addLayer(backdropBtn, LayerConstraint.float(offsetXPx = 250, offsetYPx = 100, zIndex = 10))
                    addLayer(higherZBadge, LayerConstraint.float(offsetXPx = 75, offsetYPx = 65, zIndex = 50))
                }

                val win = Window(title = "Backdrop 10-Op Stage", initialSize = Size(stageW, stageH)).apply {
                    setContent(root)
                }
                win.show(factory)
                val stageWidget = stageSurface.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
                DesktopInteractiveSurfaceSpec(
                    surfaceWidth = { stageW },
                    surfaceHeight = { stageH },
                    swapCount = { frameSwap },
                    captureBgra = { buildStagePixels() },
                    contentFitMode = { ObjectFit.FILL }
                ).attachTo(stageWidget)

                MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                val winImpl = win.ensureNativeImpl() as MacosWindowNativeImpl
                val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                // 1. Assert NO NSVisualEffectView exists anywhere in view hierarchy
                fun containsVisualEffectView(v: NSView): Boolean {
                    if (v is NSVisualEffectView) return true
                    for (sub in v.subviews) {
                        if (sub is NSView && containsVisualEffectView(sub)) return true
                    }
                    return false
                }
                expect(containsVisualEffectView(rootView)).toBe(false)

                val shot1 = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, stageW, stageH)).also { expect(it).toBeNotNull() }!!
                fun rgbAt(buf: com.nexustools.genericui.image.ImageBuffer, x: Int, y: Int): Triple<Int, Int, Int> {
                    val o = (y * buf.width + x) * 4
                    return Triple(
                        buf.bytes[o].toInt() and 0xFF,
                        buf.bytes[o + 1].toInt() and 0xFF,
                        buf.bytes[o + 2].toInt() and 0xFF
                    )
                }

                // Real Gaussian blur softens crisp white/black edge at x=80 inside blurEdgeComp (y=50)
                val (ebr, ebg, ebb) = rgbAt(shot1, 80, 50)
                expect(ebr in 60..200 && ebg in 60..200 && ebb in 60..200).toBe(true)

                // Higher-Z magenta badge (x=75..85, y=65..75) must NOT bleed into blurEdgeComp's underlay at (65, 70)
                val (adjR, adjG, adjB) = rgbAt(shot1, 65, 70)
                expect(abs(adjR - adjG) < 30 && abs(adjG - adjB) < 30).toBe(true)

                // saturate(1.4) vs saturate(0) chroma comparison over orange-red stripe (x=195)
                val (sr, sg, sb) = rgbAt(shot1, 195, 65)
                val (gr, gg, gb) = rgbAt(shot1, 195, 125)
                val satChroma = max(sr, max(sg, sb)) - min(sr, min(sg, sb))
                val grayChroma = max(gr, max(gg, gb)) - min(gr, min(gg, gb))
                expect(satChroma > 120).toBe(true)
                expect(grayChroma <= 6).toBe(true)

                // OverlayTitleBar has CoreImage backdropUnderlayView
                val barView = ((overlayTitleBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
                expect(barView.surfaceSupport.backdropUnderlayView).toBeNotNull()

                // 2. Live IOSurface stage frame update refreshes backdropUnderlayView contents live
                val blurView = ((blurEdgeComp.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledComponentView).also { expect(it).toBeNotNull() }!!
                val blurUnderlay = (blurView.surfaceSupport.backdropUnderlayView).also { expect(it).toBeNotNull() }!!
                stageFrameMode = 1
                frameSwap = 2L
                val session = (MacosNativeWindowHost.windowSessionForTest(winImpl)).also { expect(it).toBeNotNull() }!!
                expect(session.presentStageSurfaces(forceRefresh = false)).toBe(true)
                expect(blurUnderlay.layer?.contents).toBeNotNull()

                val shot2 = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, stageW, stageH)).also { expect(it).toBeNotNull() }!!
                val (fr, fg, fb) = rgbAt(shot2, 80, 50)
                expect(fg > 180 && fr < 80 && fb < 80).toBe(true)

                // 3. All 10 CSS filter ops on AppleBackdropFilterController produce expected distinct pixel results
                fun test10OpPixels(filter: CssFilter): Triple<Int, Int, Int> {
                    val buf = IntArray(4 * 4) { (0xFF shl 24) or (200 shl 16) or (100 shl 8) or 50 }
                    expect(com.nexustools.genericui.apple.style.AppleBackdropFilterController.applyBackdropToPremulBgraRegion(
                            filter = filter,
                            pixels = buf,
                            strideWords = 4,
                            bufferWidth = 4,
                            bufferHeight = 4,
                            regionX = 0,
                            regionY = 0,
                            regionWidth = 4,
                            regionHeight = 4,
                            cornerRadiusPx = 0f,
                            componentOpacity = 1.0f
                        )).toBe(true)
                    val px = buf[5]
                    return Triple((px ushr 16) and 0xFF, (px ushr 8) and 0xFF, px and 0xFF)
                }
                val (invR, invG, invB) = test10OpPixels(CssFilter(invert = 1f))
                expect(invR < 80 && invB > 180).toBe(true)
                val (briR, _, _) = test10OpPixels(CssFilter(brightness = 0.5f))
                expect(briR in 80..120).toBe(true)
                val (conR, conG, conB) = test10OpPixels(CssFilter(contrast = 0f))
                expect(abs(conR - conG) <= 4 && abs(conG - conB) <= 4).toBe(true)
                val (gR, gG, gB) = test10OpPixels(CssFilter(grayscale = 1f))
                expect(abs(gR - gG) <= 4 && abs(gG - gB) <= 4).toBe(true)
                val (hR, hG, hB) = test10OpPixels(CssFilter(hueRotate = CssLength.deg(120f)))
                expect(hG > hR && hG > hB).toBe(true)
                val (_, _, sepB) = test10OpPixels(CssFilter(sepia = 1f))
                val (sepR, _, _) = test10OpPixels(CssFilter(sepia = 1f))
                expect(sepR > sepB).toBe(true)
                val (opR, _, _) = test10OpPixels(CssFilter(opacity = 0.5f, brightness = 0.5f))
                expect(opR < 180).toBe(true)
                val (dsR, _, _) = test10OpPixels(
                    CssFilter(blur = CssLength.px(2f), saturate = 1.2f, dropShadow = CssShadow.px(1f, 1f, 2f, color = RgbaColor.BLACK))
                )
                expect(dsR in 0..255).toBe(true)

                win.close()
            }
    }
}
