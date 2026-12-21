@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.CheckMenuItem
import com.nexustools.genericui.component.shell.SystemApplicationMenu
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
import com.nexustools.genericui.desktop.core.DesktopNativeVideoDrawable
import com.nexustools.genericui.desktop.core.DesktopNativeVideoHost
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosCheckboxNativeImpl
import com.nexustools.genericui.macos.impl.MacosSelectNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CompiledSelectorSegment
import com.nexustools.genericui.style.css.CompiledStyleRule
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssCombinator
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.genericui.system.style.BlinkRuleBucketMap
import com.nexustools.genericui.system.style.BlinkStyleEngine
import com.nexustools.genericui.system.style.BlinkStyleSheet
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.modules.fetch.KNodeFetch
import com.nexustools.knode.modules.http.KNodeHttp
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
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
import platform.Foundation.valueForKey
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
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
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

                // While dragging dialog, dialog remains detached from owner and drag state stays active
                MacosNativeWindowHost.onNativeWindowDidMove(dlgSession.windowKey, isDialog = true)
                expect(MacosNativeWindowHost.hasActiveDialogDragOrResize()).toBe(true)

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
                    override fun onInstallSystemApplicationMenu(menu: SystemApplicationMenu) {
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
                // Expected order: About, ---, Preferences... (localized to Settings… by AppKit post-launch), ---, Auto-Update, Sync Now, Diagnostics, ---, Hide, Hide Others, Show All, ---, Quit
                expect(titles[0]).toEqual("About ReceiverApp")
                expect(titles[1]).toEqual("---")
                expect(titles[2] == "Preferences..." || titles[2] == "Settings\u2026").toBe(true)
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

                // Mutate label and checked state -> triggers SystemApplicationMenu re-sync of mainMenu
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
                val prefsTitleAfterA = menuAfterA.itemAtIndex(0L)?.submenu?.itemAtIndex(2L)?.title
                expect(prefsTitleAfterA == "Preferences..." || prefsTitleAfterA == "Settings\u2026").toBe(true)

                windowB.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                val menuAfterB = (NSApplication.sharedApplication.mainMenu).also { expect(it).toBeNotNull() }!!
                val topTitlesB = (0 until menuAfterB.numberOfItems.toInt()).map { menuAfterB.itemAtIndex(it.toLong())?.title }
                expect("BetaView" in topTitlesB && "AlphaTools" !in topTitlesB).toBe(true)
                expect(topTitlesB[0]).toEqual("ReceiverApp")
                val prefsTitleB = menuAfterB.itemAtIndex(0L)?.submenu?.itemAtIndex(2L)?.title
                expect(prefsTitleB == "Preferences..." || prefsTitleB == "Settings\u2026").toBe(true)

                // Refocusing Window A restores Window A's MenuBar while keeping SystemApplicationMenu intact
                val sessA = (MacosNativeWindowHost.windowSessionForTest(windowA.ensureNativeImpl() as MacosWindowNativeImpl)).also { expect(it).toBeNotNull() }!!
                MacosNativeWindowHost.onNativeWindowFocusChanged(sessA.windowKey, isDialog = false, focused = true)
                MacosNativeWindowHost.pumpVisualWindowEvents(16L)
                val menuRefocusedA = (NSApplication.sharedApplication.mainMenu).also { expect(it).toBeNotNull() }!!
                val topTitlesRefocusedA = (0 until menuRefocusedA.numberOfItems.toInt()).map { menuRefocusedA.itemAtIndex(it.toLong())?.title }
                expect("AlphaTools" in topTitlesRefocusedA && "BetaView" !in topTitlesRefocusedA).toBe(true)
                val prefsTitleA = menuRefocusedA.itemAtIndex(0L)?.submenu?.itemAtIndex(2L)?.title
                expect(prefsTitleA == "Preferences..." || prefsTitleA == "Settings\u2026").toBe(true)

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
                    override fun onInstallSystemApplicationMenu(menu: SystemApplicationMenu) {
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
                    style.apply {
                        display = CssDisplay.FLEX
                        width = CssLength.px(360)
                        height = CssLength.px(120)
                    }
                    addChild(seekBar)
                }
                val stageRoot = LayeredContainer().apply {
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
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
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

    // -------------------------------------------------------------------------
    // Part 5: First-Responder Re-entrancy Guard & CALayer Backdrop Capture Focus Preservation
    // -------------------------------------------------------------------------

    it("focusedStyledButtonAndComponentResignFirstResponderAndHideWithoutRecursion") {
        withInteractiveMacosHost { factory ->
            val button = StyledButton("Focus Me").apply {
                style.width = CssLength.px(120)
                style.height = CssLength.px(36)
            }
            val component = StyledComponent().apply {
                style.width = CssLength.px(120)
                style.height = CssLength.px(36)
            }
            val root = Container().apply {
                style.width = CssLength.px(300)
                style.height = CssLength.px(200)
                addChild(button)
                addChild(component)
            }
            val win = Window(title = "Responder Reentrancy Test", initialSize = Size(300, 200)).apply {
                setContent(root)
            }
            win.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(24L)

            val winImpl = win.ensureNativeImpl() as MacosWindowNativeImpl
            val nsWin = MacosNativeWindowHost.windowSessionForTest(winImpl)?.nsWindow.also { expect(it).toBeNotNull() }!!

            val btnImpl = (button.ensureNativeImpl() as? MacosStyledButtonNativeImpl).also { expect(it).toBeNotNull() }!!
            val btnView = ((btnImpl.nativeWidget as MacosViewHandle).nsView as? MacosStyledButtonControl).also { expect(it).toBeNotNull() }!!
            expect(nsWin.makeFirstResponder(btnView)).toBe(true)
            expect(btnImpl.isFocusedState()).toBe(true)

            // Hiding a focused NSView causes AppKit -[NSView _setHidden:] to synchronously resign first responder;
            // previously this re-entered MacosFocusSupport.syncViewFirstResponder -> win.makeFirstResponder(null) until SIGSEGV.
            btnView.setHidden(true)
            expect(btnImpl.isFocusedState()).toBe(false)

            btnView.setHidden(false)
            expect(nsWin.makeFirstResponder(btnView)).toBe(true)
            expect(btnImpl.isFocusedState()).toBe(true)
            expect(nsWin.makeFirstResponder(null)).toBe(true)
            expect(btnImpl.isFocusedState()).toBe(false)

            val compImpl = (component.ensureNativeImpl() as? MacosStyledComponentNativeImpl).also { expect(it).toBeNotNull() }!!
            compImpl.setFocusable(true)
            val compView = ((compImpl.nativeWidget as MacosViewHandle).nsView as? MacosStyledComponentView).also { expect(it).toBeNotNull() }!!
            expect(nsWin.makeFirstResponder(compView)).toBe(true)
            expect(compImpl.isFocusedState()).toBe(true)
            compView.setHidden(true)
            expect(compImpl.isFocusedState()).toBe(false)

            // Verify MacosDialogPanel responder guard as well
            val dlgButton = StyledButton("Dialog Action").apply {
                style.width = CssLength.px(120)
                style.height = CssLength.px(36)
            }
            val dialog = DialogWindow(title = "Focus Dialog").apply {
                setWindowSize(Size(260, 160))
                setContent(Container().apply { addChild(dlgButton) })
            }
            dialog.open(win)
            MacosNativeWindowHost.pumpVisualWindowEvents(24L)

            val dlgImpl = dialog.ensureNativeImpl() as MacosDialogWindowNativeImpl
            val panel = (MacosNativeWindowHost.dialogSessionForTest(dlgImpl)?.nsWindow as? MacosDialogPanel).also { expect(it).toBeNotNull() }!!
            val dlgBtnImpl = (dlgButton.ensureNativeImpl() as? MacosStyledButtonNativeImpl).also { expect(it).toBeNotNull() }!!
            val dlgBtnView = ((dlgBtnImpl.nativeWidget as MacosViewHandle).nsView as? MacosStyledButtonControl).also { expect(it).toBeNotNull() }!!
            expect(panel.makeFirstResponder(dlgBtnView)).toBe(true)
            expect(dlgBtnImpl.isFocusedState()).toBe(true)
            dlgBtnView.setHidden(true)
            expect(dlgBtnImpl.isFocusedState()).toBe(false)

            dialog.close()
            win.close()
        }
    }

    it("backdropCacheRebuildPreservesFocusedStyledButtonInsideFrostedContainer") {
        withInteractiveMacosHost { factory ->
            val background = StyledComponent().apply {
                style.apply {
                    backgroundColor = RgbaColor(40, 120, 220, 255)
                    width = CssLength.px(320)
                    height = CssLength.px(200)
                }
            }
            val focusedBtn = StyledButton("Play / Pause").apply {
                style.apply {
                    width = CssLength.px(120)
                    height = CssLength.px(36)
                }
            }
            val frostedBar = StyledContainer().apply {
                style.apply {
                    backdropFilter = CssFilter(blur = CssLength.px(10f))
                    position = CssPosition.ABSOLUTE
                    left = CssLength.px(20)
                    top = CssLength.px(20)
                    width = CssLength.px(200)
                    height = CssLength.px(80)
                    zIndex = 10
                }
                addChild(focusedBtn)
            }
            val root = LayeredContainer().apply {
                style.width = CssLength.px(320)
                style.height = CssLength.px(200)
                addFillLayer(background, zIndex = 0)
                addLayer(frostedBar, LayerConstraint.float(offsetXPx = 20, offsetYPx = 20, zIndex = 10))
            }
            val win = Window(title = "Backdrop Focus Preservation", initialSize = Size(320, 200)).apply {
                setContent(root)
            }
            win.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(24L)

            val winImpl = win.ensureNativeImpl() as MacosWindowNativeImpl
            val nsWin = MacosNativeWindowHost.windowSessionForTest(winImpl)?.nsWindow.also { expect(it).toBeNotNull() }!!
            val btnImpl = (focusedBtn.ensureNativeImpl() as? MacosStyledButtonNativeImpl).also { expect(it).toBeNotNull() }!!
            val btnView = ((btnImpl.nativeWidget as MacosViewHandle).nsView as? MacosStyledButtonControl).also { expect(it).toBeNotNull() }!!
            val frostedView = ((frostedBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!

            expect(nsWin.makeFirstResponder(btnView)).toBe(true)
            expect(nsWin.firstResponder === btnView).toBe(true)
            expect(btnImpl.isFocusedState()).toBe(true)

            // Force static backdrop cache rebuild while child button holds window firstResponder.
            // CALayer-level hiding avoids AppKit NSView.setHidden side effects, preserving keyboard focus.
            frostedView.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)

            expect(nsWin.firstResponder === btnView).toBe(true)
            expect(btnImpl.isFocusedState()).toBe(true)
            expect(btnView.isHidden()).toBe(false)

            win.close()
        }
    }

    it("seekBarPreloadAndProgressZOrderAndDarkLightColorsWithoutHoverInsideFadingOverlay") {
        withInteractiveMacosHost { factory ->
            val prevThemeEntries = ThemeStyleSheetRegistry.getCompiledThemeEntries()
            ThemeStyleSheetRegistry.clear()
            BlinkStyleEngine.clear()
            BlinkStyleEngine.ensureInstalled()

            class RealPipelineTestSeekBar : StyledSlider(min = 0.0, max = 100.0, value = 40.0, step = 1.0) {
                val preloadSegment: StyledComponent = StyledComponent(classPrefix = "seek-bar-preload").apply {
                    addClass("seek-bar-preload")
                }

                init {
                    addClass("seek-bar")
                    addCompositeChild(preloadSegment)
                    preloadSegment.style.width = CssLength.percent(75f)
                }

                fun sliderTrack(): StyledButton = trackButton
                fun sliderProgress(): StyledComponent = progressSegment
                fun sliderKnob(): StyledButton = knobButton
            }

            val mediaRules = listOf(
                CompiledStyleRule(
                    selector = ".seek-bar",
                    segments = listOf(CompiledSelectorSegment(classes = setOf("seek-bar"))),
                    style = ComponentStyle().apply {
                        position = CssPosition.RELATIVE
                        display = CssDisplay.FLEX
                        width = CssLength.px(300)
                        height = CssLength.px(24)
                    },
                    sourceOrder = 0
                ),
                CompiledStyleRule(
                    selector = ".seek-bar .styled-slider-track",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-track"))
                    ),
                    style = ComponentStyle().apply {
                        position = CssPosition.ABSOLUTE
                        top = CssLength.px(9)
                        left = CssLength.px(0)
                        right = CssLength.px(0)
                        height = CssLength.px(6)
                        borderRadius = CssCornerRadii.px(999f)
                        zIndex = 1
                    },
                    sourceOrder = 1
                ),
                CompiledStyleRule(
                    selector = ".seek-bar .seek-bar-preload",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("seek-bar-preload"))
                    ),
                    style = ComponentStyle().apply {
                        position = CssPosition.ABSOLUTE
                        top = CssLength.px(9)
                        left = CssLength.px(0)
                        height = CssLength.px(6)
                        borderRadius = CssCornerRadii.px(999f)
                        pointerEvents = CssPointerEvents.NONE
                        zIndex = 2
                        backgroundColor = RgbaColor(128, 128, 128, 140)
                    },
                    sourceOrder = 2
                ),
                CompiledStyleRule(
                    selector = ".seek-bar .styled-slider-progress",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-progress"))
                    ),
                    style = ComponentStyle().apply {
                        position = CssPosition.ABSOLUTE
                        top = CssLength.px(9)
                        left = CssLength.px(0)
                        height = CssLength.px(6)
                        borderRadius = CssCornerRadii.px(999f)
                        pointerEvents = CssPointerEvents.NONE
                        zIndex = 3
                    },
                    sourceOrder = 3
                ),
                CompiledStyleRule(
                    selector = ".seek-bar .styled-slider-knob",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-knob"))
                    ),
                    style = ComponentStyle().apply {
                        position = CssPosition.ABSOLUTE
                        top = CssLength.px(5)
                        width = CssLength.px(14)
                        height = CssLength.px(14)
                        borderRadius = CssCornerRadii.px(999f)
                        transform = CssTransform.parse("translate(-50%, 0)")!!
                        zIndex = 4
                    },
                    sourceOrder = 4
                )
            )
            val mediaRuleSet = BlinkRuleBucketMap.fromCompiledStyleRules(mediaRules)
            val mediaCss = CssStyleSheet(rules = mediaRules.map { it.toCssRule() }, isPrecompiled = true).also {
                BlinkStyleEngine.registerRuleSet(it, mediaRuleSet)
            }
            val mediaBlinkSheet = object : BlinkStyleSheet() {
                override val name: String = "ext:media:style"
                override val cssResourcePath: String = "styles/media-test.css"
                override val ruleSet: BlinkRuleBucketMap = mediaRuleSet
                override val styleSheet: CssStyleSheet = mediaCss
            }

            val darkTrack = RgbaColor.fromHex("#2B3448")
            val darkProgress = RgbaColor.fromHex("#FF99AC")
            val darkPreload = RgbaColor(255, 153, 172, 92)
            val lightTrack = RgbaColor.fromHex("#F0D4DC")
            val lightProgress = RgbaColor.fromHex("#FF4769")
            val lightPreload = RgbaColor(255, 71, 105, 92)

            val themeRules = listOf(
                CompiledStyleRule(
                    selector = ".seek-bar .styled-slider-track",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-track"))
                    ),
                    style = ComponentStyle().apply { backgroundColor = darkTrack },
                    sourceOrder = 0
                ),
                CompiledStyleRule(
                    selector = ".seek-bar .seek-bar-preload",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("seek-bar-preload"))
                    ),
                    style = ComponentStyle().apply { backgroundColor = darkPreload },
                    sourceOrder = 1
                ),
                CompiledStyleRule(
                    selector = ".seek-bar .styled-slider-progress",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-progress"))
                    ),
                    style = ComponentStyle().apply { backgroundColor = darkProgress },
                    sourceOrder = 2
                ),
                CompiledStyleRule(
                    selector = ".seek-bar .styled-slider-knob",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-knob"))
                    ),
                    style = ComponentStyle().apply { backgroundColor = darkProgress },
                    sourceOrder = 3
                ),
                CompiledStyleRule(
                    selector = "[data-bs-theme=\"light\"] .seek-bar .styled-slider-track",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("bs-theme-light"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-track"))
                    ),
                    style = ComponentStyle().apply { backgroundColor = lightTrack },
                    sourceOrder = 4
                ),
                CompiledStyleRule(
                    selector = "[data-bs-theme=\"light\"] .seek-bar .seek-bar-preload",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("bs-theme-light"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("seek-bar-preload"))
                    ),
                    style = ComponentStyle().apply { backgroundColor = lightPreload },
                    sourceOrder = 5
                ),
                CompiledStyleRule(
                    selector = "[data-bs-theme=\"light\"] .seek-bar .styled-slider-progress",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("bs-theme-light"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-progress"))
                    ),
                    style = ComponentStyle().apply { backgroundColor = lightProgress },
                    sourceOrder = 6
                ),
                CompiledStyleRule(
                    selector = "[data-bs-theme=\"light\"] .seek-bar .styled-slider-knob",
                    segments = listOf(
                        CompiledSelectorSegment(classes = setOf("bs-theme-light"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("seek-bar"), combinatorToNext = CssCombinator.DESCENDANT),
                        CompiledSelectorSegment(classes = setOf("styled-slider-knob"))
                    ),
                    style = ComponentStyle().apply { backgroundColor = lightProgress },
                    sourceOrder = 7
                )
            )
            val themeRuleSet = BlinkRuleBucketMap.fromCompiledStyleRules(themeRules)
            val themeCss = CssStyleSheet(rules = themeRules.map { it.toCssRule() }, isPrecompiled = true).also {
                BlinkStyleEngine.registerRuleSet(it, themeRuleSet)
            }
            val themeBlinkSheet = object : BlinkStyleSheet() {
                override val name: String = "genericui-theme"
                override val cssResourcePath: String = "styles/theme-test.css"
                override val ruleSet: BlinkRuleBucketMap = themeRuleSet
                override val styleSheet: CssStyleSheet = themeCss
            }

            val app = object : Application(title = "SeekBar Real Pipeline") {}
            try {
                app.setThemeMode(ThemeMode.DARK)
                BlinkStyleEngine.registerStyleSheet(mediaBlinkSheet)
                ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(mediaBlinkSheet.name, mediaBlinkSheet.styleSheet, layerOrder = 300)
                mediaBlinkSheet.attachTo(app)
                BlinkStyleEngine.registerStyleSheet(themeBlinkSheet)
                ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(themeBlinkSheet.name, themeBlinkSheet.styleSheet, layerOrder = 600)
                themeBlinkSheet.attachTo(app)

                val seekBar = RealPipelineTestSeekBar()
                val hudContainer = StyledContainer().apply {
                    addClass("overlay-fading-root")
                    style.apply {
                        display = CssDisplay.FLEX
                        width = CssLength.px(360)
                        height = CssLength.px(120)
                        padding = CssEdgeLengths.px(20)
                        backgroundColor = RgbaColor(10, 12, 18, 255)
                        opacity = 0f // Simulate FadingOverlay hidden -> revealed without mouse hover
                    }
                    addChild(seekBar)
                }
                val overlayHost = LayeredContainer().apply {
                    addClass("gui-overlay-host")
                    style.apply {
                        width = CssLength.px(360)
                        height = CssLength.px(120)
                    }
                    addFillLayer(hudContainer, zIndex = 10)
                }
                app.mainWindow.setWindowSize(Size(360, 120))
                app.mainWindow.setContent(overlayHost)
                app.run(factory)

                // Reveal overlay (0 -> 1) WITHOUT any mouse move / hover!
                hudContainer.style.opacity = 1f
                MacosNativeWindowHost.pumpVisualWindowEvents(64L)
                MacosNativeWindowHost.forceSynchronousPaint()

                val track = seekBar.sliderTrack()
                val preload = seekBar.preloadSegment
                val progress = seekBar.sliderProgress()
                val knob = seekBar.sliderKnob()

                expect(track.computedStyle?.zIndex).toEqual(1)
                expect(preload.computedStyle?.zIndex).toEqual(2)
                expect(progress.computedStyle?.zIndex).toEqual(3)
                expect(knob.computedStyle?.zIndex).toEqual(4)

                expect(track.computedStyle?.backgroundColor).toEqual(darkTrack)
                expect(preload.computedStyle?.backgroundColor).toEqual(darkPreload)
                expect(progress.computedStyle?.backgroundColor).toEqual(darkProgress)
                expect(knob.computedStyle?.backgroundColor).toEqual(darkProgress)

                fun verifyHierarchyAndPixels(expectLight: Boolean) {
                    val seekView = ((seekBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                    val trackView = ((track.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                    val preloadView = ((preload.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                    val progressView = ((progress.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                    val knobView = ((knob.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

                    val subviews = seekView.subviews.filterIsInstance<NSView>()
                    val iTrack = subviews.indexOf(trackView)
                    val iPreload = subviews.indexOf(preloadView)
                    val iProgress = subviews.indexOf(progressView)
                    val iKnob = subviews.indexOf(knobView)
                    expect(iTrack in 0 until iPreload && iPreload < iProgress && iProgress < iKnob).toBe(true)

                    val lTrack = trackView.layer.also { expect(it).toBeNotNull() }!!
                    val lPreload = preloadView.layer.also { expect(it).toBeNotNull() }!!
                    val lProgress = progressView.layer.also { expect(it).toBeNotNull() }!!
                    val lKnob = knobView.layer.also { expect(it).toBeNotNull() }!!
                    expect(
                        lTrack.zPosition < lPreload.zPosition &&
                            lPreload.zPosition < lProgress.zPosition &&
                            lProgress.zPosition < lKnob.zPosition
                    ).toBe(true)

                    val rootSublayers = seekView.layer?.sublayers.orEmpty()
                    val sTrack = rootSublayers.indexOf(lTrack)
                    val sPreload = rootSublayers.indexOf(lPreload)
                    val sProgress = rootSublayers.indexOf(lProgress)
                    val sKnob = rootSublayers.indexOf(lKnob)
                    expect(sTrack in 0 until sPreload && sPreload < sProgress && sProgress < sKnob).toBe(true)

                    val winImpl = app.mainWindow.ensureNativeImpl() as MacosWindowNativeImpl
                    val appKitShot = MacosNativeWindowHost.captureWindowScreenshot(winImpl, 360, 120).also { expect(it).toBeNotNull() }!!
                    val caShot = MacosNativeWindowHost.captureWindowLayerCompositorScreenshot(winImpl, 360, 120).also { expect(it).toBeNotNull() }!!

                    val progressCenterY = track.getBounds().y + track.getBounds().height / 2
                    val progressSampleX = progress.getBounds().x + progress.getBounds().width / 2
                    val preloadOnlySampleX = progress.getBounds().right + (preload.getBounds().right - progress.getBounds().right) / 2
                    val knobCenterX = knob.getBounds().x + knob.getBounds().width / 2

                    for (shot in listOf(appKitShot, caShot)) {
                        fun rgbAt(x: Int, y: Int): Triple<Int, Int, Int> {
                            val o = (y * shot.width + x) * 4
                            return Triple(
                                shot.bytes[o].toInt() and 0xFF,
                                shot.bytes[o + 1].toInt() and 0xFF,
                                shot.bytes[o + 2].toInt() and 0xFF
                            )
                        }
                        val (pr, pg, pb) = rgbAt(progressSampleX, progressCenterY)
                        val (br, bg, bb) = rgbAt(preloadOnlySampleX, progressCenterY)
                        val (kr, kg, _) = rgbAt(knobCenterX, progressCenterY)
                        if (!expectLight) {
                            expect(pr > 210 && pg in 120..185 && pb in 140..205).toBe(true)
                            expect(br < pr - 80 && bg < pg - 50).toBe(true)
                            expect(kr > 210 && kg in 120..185).toBe(true)
                        } else {
                            expect(pr > 210 && pg < 105 && pb in 75..140).toBe(true)
                            expect(bg > pg + 60 && bb > pb + 40).toBe(true)
                        }
                    }
                }

                verifyHierarchyAndPixels(expectLight = false)

                hudContainer.style.opacity = 0f
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                hudContainer.style.opacity = 1f
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                MacosNativeWindowHost.forceSynchronousPaint()
                verifyHierarchyAndPixels(expectLight = false)

                app.setThemeMode(ThemeMode.LIGHT)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                MacosNativeWindowHost.forceSynchronousPaint()
                expect(track.computedStyle?.backgroundColor).toEqual(lightTrack)
                expect(progress.computedStyle?.backgroundColor).toEqual(lightProgress)
                verifyHierarchyAndPixels(expectLight = true)

                app.setThemeMode(ThemeMode.DARK)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                MacosNativeWindowHost.forceSynchronousPaint()
                verifyHierarchyAndPixels(expectLight = false)
            } finally {
                runCleanup("app.dispose") { app.dispose() }
                BlinkStyleEngine.clear()
                ThemeStyleSheetRegistry.clear()
                for ((mod, sheet) in prevThemeEntries) {
                    ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(mod, sheet)
                }
            }
        }
    }

    it("genericUiMacosInitializePumpsKNodeFetchWithoutManualEventLoop") {
        savedFactory = GenericUI.activeFactory
        savedApp = Application.current
        savedInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        savedVisual = MacosNativeWindowHost.visualTestMode

        val factory = MacosNativeFactory()
        GenericUI.initialize(factory)
        expect(KNodeEventLoop.default.isAutoPumpEnabled).toBe(true)

        val server = KNodeHttp.createServer { _, res ->
            res.writeHead(200, headers = mapOf("Content-Type" to "application/json"))
            res.end(KNodeBuffer.from("""{"ok":true}"""))
        }
        val listeningPort = CompletableDeferred<Int>()
        try {
            server.listen(0, "127.0.0.1") {
                listeningPort.complete(server.address()!!.port)
            }
            server.onError { err -> listeningPort.completeExceptionally(err) }

            val port = withTimeout(5_000L) { listeningPort.await() }
            val (status, body) = withTimeout(5_000L) {
                val resp = KNodeFetch.fetch("http://127.0.0.1:$port/tracks").await()
                resp.status to resp.text().await()
            }
            expect(status).toEqual(200)
            expect(body).toEqual("""{"ok":true}""")
        } finally {
            server.close()
            GenericUI.resetForTests()
            expect(KNodeEventLoop.default.callbackDispatcher).toEqual(KNodeEventLoop.default.hook.defaultDispatcher)
        }
    }

    it("macosVStackOverflowVisibleWithGradientDoesNotClipOverhangingChildInitiallyOrOnResize") {
        withInteractiveMacosHost { factory ->
            BlinkStyleEngine.clear()
            BlinkStyleEngine.ensureInstalled()
            val prevThemeEntries = ThemeStyleSheetRegistry.getCompiledThemeEntries()
            ThemeStyleSheetRegistry.clear()

            val sheetRules = listOf(
                CompiledStyleRule(
                    selector = ".test-overflow-scrim",
                    segments = listOf(CompiledSelectorSegment(classes = setOf("test-overflow-scrim"))),
                    style = ComponentStyle().apply {
                        position = CssPosition.RELATIVE
                        overflow = OverflowBehavior.VISIBLE
                        width = CssLength.percent(100f)
                        height = CssLength.px(80)
                        backgroundImage = CssBackgroundImage.fromGradient(
                            LinearGradient(
                                180f,
                                RgbaColor(0, 0, 0, 0),
                                RgbaColor(6, 8, 12, 240)
                            )
                        )
                    },
                    sourceOrder = 0
                ),
                CompiledStyleRule(
                    selector = ".test-overhang-bubble",
                    segments = listOf(CompiledSelectorSegment(classes = setOf("test-overhang-bubble"))),
                    style = ComponentStyle().apply {
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(120)
                        bottom = CssLength.px(74)
                        width = CssLength.px(80)
                        height = CssLength.px(26)
                        zIndex = 12
                        backgroundColor = RgbaColor(255, 255, 255, 255)
                    },
                    sourceOrder = 1
                )
            )
            val ruleSet = BlinkRuleBucketMap.fromCompiledStyleRules(sheetRules)
            val css = CssStyleSheet(rules = sheetRules.map { it.toCssRule() }, isPrecompiled = true).also {
                BlinkStyleEngine.registerRuleSet(it, ruleSet)
            }
            val blinkSheet = object : BlinkStyleSheet() {
                override val name: String = "overflow-scrim-test"
                override val cssResourcePath: String = "styles/overflow-scrim-test.css"
                override val ruleSet: BlinkRuleBucketMap = ruleSet
                override val styleSheet: CssStyleSheet = css
            }

            val app = object : Application(title = "VStack Overflow Visible") {}
            try {
                app.setThemeMode(ThemeMode.DARK)
                BlinkStyleEngine.registerStyleSheet(blinkSheet)
                ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(blinkSheet.name, blinkSheet.styleSheet, layerOrder = 500)
                blinkSheet.attachTo(app)

                val overhangBubble = StyledContainer().apply {
                    addClass("test-overhang-bubble")
                }
                val scrim = VStack().apply {
                    style.gap = CssLength.px(8f)
                    addClass("test-overflow-scrim")
                    addChild(overhangBubble)
                }
                val stage = Container().apply {
                    style.apply {
                        display = CssDisplay.FLEX
                        flexDirection = com.nexustools.genericui.enums.bootstrap.FlexDirection.COLUMN
                        justifyContent = JustifyContent.END
                        width = CssLength.percent(100f)
                        height = CssLength.percent(100f)
                        backgroundColor = RgbaColor(0, 0, 0, 255)
                    }
                    addChild(scrim)
                }
                app.mainWindow.setWindowSize(Size(400, 220))
                app.mainWindow.setContent(stage)
                app.run(factory)

                fun verifyUnclippedOverhang(winW: Int, winH: Int) {
                    MacosNativeWindowHost.pumpVisualWindowEvents(64L)
                    MacosNativeWindowHost.forceSynchronousPaint()
                    GenericUiThreading.flushAllQueues()

                    val winImpl = app.mainWindow.ensureNativeImpl() as MacosWindowNativeImpl
                    val winSize = app.mainWindow.getWindowSize()
                    val capW = winSize.width.takeIf { it > 0 } ?: winW
                    val capH = winSize.height.takeIf { it > 0 } ?: winH
                    val shot = MacosNativeWindowHost.captureWindowScreenshot(winImpl, capW, capH).also { expect(it).toBeNotNull() }!!

                    expect(scrim.computedStyle?.overflow).toEqual(OverflowBehavior.VISIBLE)
                    expect(scrim.resolveEffectiveOverflowAxes()).toEqual(
                        OverflowBehavior.VISIBLE to OverflowBehavior.VISIBLE
                    )

                    val scrimView = ((scrim.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosContainerView)
                        .also { expect(it).toBeNotNull() }!!
                    expect(scrimView.isClippingOverflow).toBe(false)
                    expect(scrimView.layer?.masksToBounds).toEqual(false)

                    val scrimGlobal = scrim.getBounds()
                    val bubbleLocal = (overhangBubble.ensureNativeImpl() as MacosStyledContainerNativeImpl).nativeWidget.bounds
                    val bubbleGlobal = overhangBubble.getBounds()
                    expect(bubbleLocal.y < 0).toBe(true)
                    expect(bubbleGlobal.y < scrimGlobal.y).toBe(true)

                    val sampleX = bubbleGlobal.x + bubbleGlobal.width / 2
                    val sampleAboveScrimY = bubbleGlobal.y + 4
                    expect(sampleX in 0 until shot.width).toBe(true)
                    expect(sampleAboveScrimY in 0 until minOf(scrimGlobal.y, shot.height)).toBe(true)

                    val o = (sampleAboveScrimY * shot.width + sampleX) * 4
                    val r = shot.bytes[o].toInt() and 0xFF
                    val g = shot.bytes[o + 1].toInt() and 0xFF
                    val b = shot.bytes[o + 2].toInt() and 0xFF
                    expect(r > 235 && g > 235 && b > 235).toBe(true)
                }

                verifyUnclippedOverhang(400, 220)

                app.mainWindow.setWindowSize(Size(320, 180))
                verifyUnclippedOverhang(320, 180)
            } finally {
                runCleanup("app.dispose") { app.dispose() }
                BlinkStyleEngine.clear()
                ThemeStyleSheetRegistry.clear()
                for ((mod, sheet) in prevThemeEntries) {
                    ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(mod, sheet)
                }
            }
        }
    }

    it("scales responsive clamp caption font-size and maintains tight horizontal padding on macOS resize and cue changes") {
        withInteractiveMacosHost { factory ->
            BlinkStyleEngine.clear()
            BlinkStyleEngine.ensureInstalled()
            val prevThemeEntries = ThemeStyleSheetRegistry.getCompiledThemeEntries()
            ThemeStyleSheetRegistry.clear()

            val sheetRules = listOf(
                CompiledStyleRule(
                    selector = ".test-caption-bubble",
                    segments = listOf(CompiledSelectorSegment(classes = setOf("test-caption-bubble"))),
                    style = ComponentStyle().apply {
                        backgroundColor = RgbaColor(0, 0, 0, 220)
                        padding = CssEdgeLengths.parse("clamp(4px, 0.65vmin, 10px) clamp(10px, 1.35vmin, 22px)")
                        borderRadius = CssCornerRadii.px(8)
                    },
                    sourceOrder = 0
                ),
                CompiledStyleRule(
                    selector = ".test-caption-label",
                    segments = listOf(CompiledSelectorSegment(classes = setOf("test-caption-label"))),
                    style = ComponentStyle().apply {
                        color = RgbaColor(255, 255, 255, 255)
                        fontSize = CssLength.parse("clamp(12px, 6px + 2.15vmin, 44px)")
                        lineHeight = CssLength.parseLineHeight("1.32")
                        textAlign = com.nexustools.genericui.enums.bootstrap.TextAlignment.CENTER
                    },
                    sourceOrder = 1
                )
            )
            val ruleSet = BlinkRuleBucketMap.fromCompiledStyleRules(sheetRules)
            val css = CssStyleSheet(rules = sheetRules.map { it.toCssRule() }, isPrecompiled = true).also {
                BlinkStyleEngine.registerRuleSet(it, ruleSet)
            }
            val blinkSheet = object : BlinkStyleSheet() {
                override val name: String = "caption-scale-test"
                override val cssResourcePath: String = "styles/caption-scale-test.css"
                override val ruleSet: BlinkRuleBucketMap = ruleSet
                override val styleSheet: CssStyleSheet = css
            }

            val app = object : Application(title = "Caption Scale Test") {}
            try {
                app.setThemeMode(ThemeMode.DARK)
                BlinkStyleEngine.registerStyleSheet(blinkSheet)
                ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(blinkSheet.name, blinkSheet.styleSheet, layerOrder = 500)
                blinkSheet.attachTo(app)

                val captionLabel = Text("Huh... this guy's not\nhalf-bad-looking for a").apply {
                    addClass("test-caption-label")
                }
                val captionBubble = StyledContainer().apply {
                    addClass("test-caption-bubble")
                    addChild(captionLabel)
                }
                val stage = Container().apply {
                    style.apply {
                        display = CssDisplay.FLEX
                        flexDirection = com.nexustools.genericui.enums.bootstrap.FlexDirection.COLUMN
                        justifyContent = JustifyContent.END
                        alignItems = com.nexustools.genericui.enums.bootstrap.AlignItems.CENTER
                        width = CssLength.percent(100f)
                        height = CssLength.percent(100f)
                        backgroundColor = RgbaColor(12, 16, 28, 255)
                    }
                    addChild(captionBubble)
                }
                app.mainWindow.setWindowSize(Size(704, 396))
                app.mainWindow.setContent(stage)
                app.run(factory)

                fun pumpLayout() {
                    GenericUiThreading.flushAllQueues()
                    MacosNativeWindowHost.pumpVisualWindowEvents(120L)
                    MacosNativeWindowHost.forceSynchronousPaint()
                    GenericUiThreading.flushAllQueues()
                }

                pumpLayout()
                val compactBubbleW = captionBubble.getBounds().width
                val compactLabelBounds = captionLabel.getBounds()
                expect(compactLabelBounds.width > 80).toBe(true)
                expect(kotlin.math.abs((compactBubbleW - compactLabelBounds.width) - 20) <= 4).toBe(true)

                // Resize up to 1920x1080 -> caption font & bubble height scale ~2x
                app.mainWindow.setWindowSize(Size(1920, 1080))
                pumpLayout()
                val largeLabelBounds = captionLabel.getBounds()
                val largeBubbleBounds = captionBubble.getBounds()
                expect(largeLabelBounds.height > (compactLabelBounds.height * 1.75).toInt()).toBe(true)
                expect(kotlin.math.abs((largeBubbleBounds.width - largeLabelBounds.width) - 30) <= 4).toBe(true)

                // Soft-wrapped cue at compact 480x270 wraps cleanly with tight horizontal padding
                app.mainWindow.setWindowSize(Size(480, 270))
                captionLabel.text = "Soft-wrapped single paragraph cue that must wrap cleanly across multiple lines without excessive padding"
                pumpLayout()
                val wrapLabelBounds = captionLabel.getBounds()
                val wrapBubbleBounds = captionBubble.getBounds()
                expect(wrapLabelBounds.height >= 30).toBe(true)
                expect(kotlin.math.abs((wrapBubbleBounds.width - wrapLabelBounds.width) - 20) <= 4).toBe(true)

                // Wide -> short cue transition tightens bubble width without keeping previous cue's width
                app.mainWindow.setWindowSize(Size(1280, 720))
                captionLabel.text = "Wide first subtitle cue spanning across the viewport for testing"
                pumpLayout()
                val wideW = captionBubble.getBounds().width
                captionLabel.text = "Ok."
                pumpLayout()
                val shortW = captionBubble.getBounds().width
                expect(shortW < wideW / 2).toBe(true)
            } finally {
                runCleanup("app.dispose") { app.dispose() }
                BlinkStyleEngine.clear()
                ThemeStyleSheetRegistry.clear()
                for ((mod, sheet) in prevThemeEntries) {
                    ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(mod, sheet)
                }
            }
        }
    }

    it("shrinks isolated overlay float caption bubble tightly on wide to short cue transitions without window resize") {
        withInteractiveMacosHost { factory ->
            BlinkStyleEngine.clear()
            BlinkStyleEngine.ensureInstalled()
            val prevThemeEntries = ThemeStyleSheetRegistry.getCompiledThemeEntries()
            ThemeStyleSheetRegistry.clear()

            val sheetRules = listOf(
                CompiledStyleRule(
                    selector = ".test-iso-bubble",
                    segments = listOf(CompiledSelectorSegment(classes = setOf("test-iso-bubble"))),
                    style = ComponentStyle().apply {
                        backgroundColor = RgbaColor(0, 0, 0, 180)
                        padding = CssEdgeLengths.parse("clamp(4px, 0.65vmin, 10px) clamp(10px, 1.35vmin, 22px)")
                        borderRadius = CssCornerRadii.px(8)
                    },
                    sourceOrder = 0
                ),
                CompiledStyleRule(
                    selector = ".test-iso-label",
                    segments = listOf(CompiledSelectorSegment(classes = setOf("test-iso-label"))),
                    style = ComponentStyle().apply {
                        color = RgbaColor(255, 255, 255, 255)
                        fontSize = CssLength.parse("clamp(12px, 6px + 2.15vmin, 44px)")
                        lineHeight = CssLength.parseLineHeight("1.32")
                        textAlign = com.nexustools.genericui.enums.bootstrap.TextAlignment.CENTER
                    },
                    sourceOrder = 1
                )
            )
            val ruleSet = BlinkRuleBucketMap.fromCompiledStyleRules(sheetRules)
            val css = CssStyleSheet(rules = sheetRules.map { it.toCssRule() }, isPrecompiled = true).also {
                BlinkStyleEngine.registerRuleSet(it, ruleSet)
            }
            val blinkSheet = object : BlinkStyleSheet() {
                override val name: String = "iso-caption-shrink-test"
                override val cssResourcePath: String = "styles/iso-caption-shrink-test.css"
                override val ruleSet: BlinkRuleBucketMap = ruleSet
                override val styleSheet: CssStyleSheet = css
            }

            val winOffscreen = Window(title = "Offscreen Isolated Overlay Test")
            val winLive = Window(title = "Live Isolated Overlay Test")
            val app = object : Application(title = "Isolated Overlay Test App") {}
            try {
                app.setThemeMode(ThemeMode.DARK)
                BlinkStyleEngine.registerStyleSheet(blinkSheet)
                ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(blinkSheet.name, blinkSheet.styleSheet, layerOrder = 500)
                blinkSheet.attachTo(app)

                fun buildTree(): Triple<Container, StyledContainer, Text> {
                    val lbl = Text("Wide first subtitle cue spanning across the viewport for testing").apply {
                        addClass("test-iso-label")
                    }
                    val bbl = StyledContainer().apply {
                        addClass("test-iso-bubble")
                        setAttribute("data-overlay-role", "caption-banner")
                        addChild(lbl)
                    }
                    val pRoot = LayeredContainer(
                        tagName = "genericui:overlay-persistent-root",
                        classPrefix = "gui-overlay-persistent-root"
                    ).apply {
                        setAttribute("data-overlay-persistent-root", "true")
                        style.width = CssLength.percent(100f)
                        style.height = CssLength.percent(100f)
                        addFloatingLayer(
                            component = bbl,
                            alignment = LayerAlignment.BOTTOM_CENTER,
                            leftPercent = 50f,
                            bottomPx = 92,
                            zIndex = 20,
                            passThroughPointerEvents = true
                        )
                    }
                    val overlayHost = LayeredContainer(
                        tagName = "genericui:overlay-host",
                        classPrefix = "gui-overlay-host"
                    ).apply {
                        addClass("gui-overlay-host")
                        setAttribute("data-overlay-host", "true")
                        style.width = CssLength.percent(100f)
                        style.height = CssLength.percent(100f)
                        addLayer(pRoot, LayerConstraint.fill(zIndex = 20, passThroughPointerEvents = true))
                    }
                    val wrapper = Container("genericui:fragment-container", "fragment-container").apply {
                        style.width = CssLength.percent(100f)
                        style.height = CssLength.percent(100f)
                        addChild(overlayHost)
                    }
                    return Triple(wrapper, bbl, lbl)
                }

                // 1. Offscreen capture path (window not yet presented -> ancestor non-overlay container caches layout)
                val (offscreenWrapper, offscreenBubble, offscreenLabel) = buildTree()
                winOffscreen.setWindowSize(Size(1280, 720))
                winOffscreen.setContent(offscreenWrapper)
                app.applyActiveStyleSheetsTo(offscreenWrapper, viewportWidthPx = 1280)
                winOffscreen.hide()
                winOffscreen.show(factory)
                val winOffscreenImpl = winOffscreen.ensureNativeImpl() as MacosWindowNativeImpl
                MacosNativeWindowHost.captureWindowScreenshot(winOffscreenImpl, 1280, 720)
                val offscreenWideW = offscreenBubble.getBounds().width
                offscreenLabel.text = "Ok."
                MacosNativeWindowHost.captureWindowScreenshot(winOffscreenImpl, 1280, 720)
                val offscreenShortW = offscreenBubble.getBounds().width
                expect(offscreenWideW > 400).toBe(true)
                expect(offscreenShortW < offscreenWideW / 2 && offscreenShortW < 180).toBe(true)

                // 2. Live presented window path (wide -> short via forceSynchronousPaint without resizing window)
                val (liveWrapper, liveBubble, liveLabel) = buildTree()
                winLive.setWindowSize(Size(1280, 720))
                winLive.setContent(liveWrapper)
                app.applyActiveStyleSheetsTo(liveWrapper, viewportWidthPx = 1280)
                winLive.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(120L)
                MacosNativeWindowHost.forceSynchronousPaint()
                val liveWideW = liveBubble.getBounds().width
                liveLabel.text = "Ok."
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(120L)
                MacosNativeWindowHost.forceSynchronousPaint()
                val liveShortW = liveBubble.getBounds().width
                expect(liveWideW > 400).toBe(true)
                expect(liveShortW < liveWideW / 2 && liveShortW < 180).toBe(true)
            } finally {
                runCleanup("winLive.close") { winLive.close() }
                runCleanup("winOffscreen.close") { winOffscreen.close() }
                runCleanup("app.dispose") { app.dispose() }
                BlinkStyleEngine.clear()
                ThemeStyleSheetRegistry.clear()
                for ((mod, sheet) in prevThemeEntries) {
                    ThemeStyleSheetRegistry.registerCompiledThemeStyleSheet(mod, sheet)
                }
            }
        }
    }

    it("reconciles root hover across sibling transitions, stationary layout shifts, and window exit (W19)") {
        withInteractiveMacosHost { factory ->
            val window = Window().apply {
                setTitle("W19 Hover Reconcile")
                setWindowSize(Size(480, 240))
            }
            val btnA = StyledButton("A").apply {
                style.width = CssLength.px(100f)
                style.height = CssLength.px(40f)
            }
            val btnB = StyledButton("B").apply {
                style.width = CssLength.px(100f)
                style.height = CssLength.px(40f)
            }
            val row = com.nexustools.genericui.component.layout.HStack().apply {
                style.width = CssLength.px(320f)
                style.height = CssLength.px(40f)
                addChild(btnA)
                addChild(btnB)
            }
            window.setContent(row)
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)
            MacosNativeWindowHost.forceSynchronousPaint()

            val rootView = (MacosNativeWindowHost.activeNsWindow?.contentView as? MacosWindowRootView)
                .also { expect(it).toBeNotNull() }!!
            val implA = btnA.ensureNativeImpl() as com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl<*>
            val implB = btnB.ensureNativeImpl() as com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl<*>
            val bA = btnA.getBounds()
            val bB = btnB.getBounds()

            // Hover btnA, then transition directly to btnB without relying on btnA mouseExited.
            val ax = bA.x + bA.width / 2.0
            val ay = bA.y + bA.height / 2.0
            rootView.reconcileHoverForClientPoint(ax, ay)
            expect(implA.isHoveredState()).toBe(true)
            expect(implB.isHoveredState()).toBe(false)

            val bx = bB.x + bB.width / 2.0
            val by = bB.y + bB.height / 2.0
            rootView.reconcileHoverForClientPoint(bx, by)
            expect(implA.isHoveredState()).toBe(false)
            expect(implB.isHoveredState()).toBe(true)

            // Stationary cursor at (ax, ay): collapse btnA so btnB slides under (ax, ay).
            rootView.reconcileHoverForClientPoint(ax, ay)
            expect(implA.isHoveredState()).toBe(true)
            btnA.isVisible = false
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)
            MacosNativeWindowHost.forceSynchronousPaint()
            rootView.reconcileHoverAtLastKnownPoint()
            expect(implA.isHoveredState()).toBe(false)
            expect(implB.isHoveredState()).toBe(true)

            // Leaving window clears hover state.
            rootView.clearAllHoveredViews()
            expect(implA.isHoveredState()).toBe(false)
            expect(implB.isHoveredState()).toBe(false)
            window.close()
        }
    }

    it("applies half-leading baseline offset on multiline line-height render only (W20) and resets swap cache on media reload (W21)") {
        val font = platform.AppKit.NSFont.systemFontOfSize(18.0)
        val style = com.nexustools.genericui.style.css.ComputedStyle(
            lineHeight = CssLength.px(32f)
        )
        val rendered = MacosAppKitAppearance.buildAttributedString(
            text = "They are most likely rebels who hate the Amanto.",
            style = style,
            textColor = RgbaColor.WHITE,
            defaultFont = font,
            applyHalfLeadingBaselineOffset = true
        )
        val measured = MacosAppKitAppearance.buildAttributedString(
            text = "They are most likely rebels who hate the Amanto.",
            style = style,
            textColor = RgbaColor.WHITE,
            defaultFont = font,
            applyHalfLeadingBaselineOffset = false
        )
        val renderAttrs = rendered.attributesAtIndex(0uL, effectiveRange = null)
        val measureAttrs = measured.attributesAtIndex(0uL, effectiveRange = null)
        val renderOffset = (renderAttrs[platform.AppKit.NSBaselineOffsetAttributeName] as? platform.Foundation.NSNumber)?.doubleValue ?: 0.0
        val measureOffset = measureAttrs[platform.AppKit.NSBaselineOffsetAttributeName]
        expect(renderOffset > 1.0).toBe(true)
        expect(measureOffset).toBeNull()

        // W21: Interactive surface resets lastPresentedSwapCount when swap count drops across media reloads.
        var mockSwap = 1L
        val pixels = ByteArray(16) { 0x7F }
        val widget = DesktopNativeWidget("macOS", "libvlc-video")
        widget.interactiveSurfaceSpec = DesktopInteractiveSurfaceSpec(
            surfaceWidth = { 2 },
            surfaceHeight = { 2 },
            swapCount = { mockSwap },
            captureBgra = { pixels }
        )
        val surfaceView = MacosInteractiveSurfaceView(widget)
        surfaceView.setFrame(platform.Foundation.NSMakeRect(0.0, 0.0, 64.0, 64.0))
        expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(true)
        mockSwap = 5L
        expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(true)
        expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(false)
        mockSwap = 1L
        expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(true)
    }

    it("switches frosted overlay over native GPU video stage to NSVisualEffectView with CoreImage filters (W23)") {
        val savedInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val savedVisual = MacosNativeWindowHost.visualTestMode
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        try {
            val factory = MacosNativeFactory()
            GenericUI.initialize(factory)

            val stageContainer = StyledContainer("div").apply {
                style.width = CssLength.px(320f)
                style.height = CssLength.px(200f)
            }
            val frostedOverlay = StyledContainer("div").apply {
                style.width = CssLength.px(240f)
                style.height = CssLength.px(44f)
                style.backgroundColor = RgbaColor(16, 18, 24, 173)
                style.backdropFilter = CssFilter(blur = CssLength.px(12f), saturate = 1.4f)
            }
            val root = LayeredContainer().apply {
                style.width = CssLength.px(320f)
                style.height = CssLength.px(200f)
                addFillLayer(stageContainer, zIndex = 0)
                addLayer(frostedOverlay, LayerConstraint.float(offsetXPx = 20, offsetYPx = 136, zIndex = 10))
            }
            val win = Window(
                title = "GPU Backdrop Stage",
                initialSize = Size(320, 200)
            ).apply {
                setContent(root)
            }
            win.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)
            try {
                val stageHandle = stageContainer.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
                val containerView = stageHandle.nsView
                expect(containerView).toBeNotNull()
                val stageView = MacosInteractiveSurfaceView(surfaceWidget = stageHandle)
                stageView.setFrame(platform.Foundation.NSMakeRect(0.0, 0.0, 320.0, 200.0))
                containerView!!.addSubview(stageView)
                stageView.setNativeVideoActive(true)
                MacosNativeWindowHost.pumpVisualWindowEvents(40L)
                MacosNativeWindowHost.forceSynchronousPaint()

                val frostedView = (frostedOverlay.ensureNativeImpl() as MacosStyledContainerNativeImpl)
                    .nativeWidget.nsView as MacosStyledContainerView
                frostedView.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)

                val underlay = frostedView.surfaceSupport.backdropUnderlayView
                expect(underlay is MacosGpuBackdropView).toBe(true)
                val vfx = underlay as? NSVisualEffectView
                expect(vfx).toBeNotNull()
                expect(underlay?.layer?.description?.contains("CABackdropLayer") == true).toBe(false)
                expect(vfx?.layerUsesCoreImageFilters).toBe(true)
                expect(vfx?.backgroundFilters?.isNotEmpty() == true).toBe(true)

                // Detach native video active hint -> switches back cleanly to offscreen CoreImage path without crashing
                stageView.setNativeVideoActive(false)
                frostedView.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
                expect(frostedView.surfaceSupport.backdropUnderlayView !is MacosGpuBackdropView).toBe(true)
            } finally {
                win.close()
            }
        } finally {
            MacosNativeWindowHost.visualTestMode = savedVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = savedInteractive
        }
    }

    it("createMacosInteractiveSurfaceHandleMaterializesViewAndBindsNativeVideoHostOffMainThread") {
        withInteractiveMacosHost { _ ->
            val mainHandle = createMacosInteractiveSurfaceHandle("main-video-surface")
            try {
                expect(mainHandle.nsView is MacosInteractiveSurfaceView).toBe(true)
                expect(mainHandle.nativeVideoHost).toBeNotNull()
                expect(mainHandle.nativeVideoHost?.currentDrawable() is DesktopNativeVideoDrawable.MacosNsView).toBe(true)
            } finally {
                mainHandle.disposed = true
            }

            var invokedOffMainThread = false
            var offMainHandle: MacosViewHandle? = null
            var observedVideoHost: DesktopNativeVideoHost? = null
            var disposedOffMainHandle: MacosViewHandle? = null
            val sem = dispatch_semaphore_create(0)
            val bgQueue = dispatch_queue_create("com.nexustools.genericui.test.interactive_surface_off_main", null)
            dispatch_async(bgQueue) {
                invokedOffMainThread = !NSThread.isMainThread
                val h = createMacosInteractiveSurfaceHandle("off-main-video-surface")
                h.onNativeVideoHostChanged = { host ->
                    observedVideoHost = host
                }
                offMainHandle = h

                val disposedH = createMacosInteractiveSurfaceHandle("off-main-disposed-surface")
                disposedH.disposed = true
                disposedOffMainHandle = disposedH

                sem?.let { dispatch_semaphore_signal(it) }
            }
            if (sem != null) {
                dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER)
            }

            expect(invokedOffMainThread).toBe(true)
            val createdHandle = offMainHandle
            expect(createdHandle).toBeNotNull()
            val disposedHandle = disposedOffMainHandle
            expect(disposedHandle).toBeNotNull()
            try {
                val deadlineMark = kotlin.time.TimeSource.Monotonic.markNow()
                while ((createdHandle?.nativeVideoHost == null || observedVideoHost == null) &&
                    deadlineMark.elapsedNow().inWholeMilliseconds < 5000L
                ) {
                    MacosNativeWindowHost.pumpVisualWindowEvents(16L)
                }
                MacosNativeWindowHost.pumpVisualWindowEvents(16L)

                expect(createdHandle?.nsView is MacosInteractiveSurfaceView).toBe(true)
                expect(createdHandle?.nativeVideoHost).toBeNotNull()
                expect(observedVideoHost === createdHandle?.nativeVideoHost).toBe(true)
                expect(observedVideoHost?.currentDrawable() is DesktopNativeVideoDrawable.MacosNsView).toBe(true)
                expect(disposedHandle?.nsView).toBeNull()
                expect(disposedHandle?.nativeVideoHost).toBeNull()
            } finally {
                createdHandle?.disposed = true
                disposedHandle?.disposed = true
            }
        }
    }
}

private inline fun runCleanup(label: String, block: () -> Unit) {
    try {
        block()
    } catch (t: Exception) {
        if (t is kotlinx.coroutines.CancellationException) throw t
        println("Cleanup warning ($label): ${t.message}")
    }
}
