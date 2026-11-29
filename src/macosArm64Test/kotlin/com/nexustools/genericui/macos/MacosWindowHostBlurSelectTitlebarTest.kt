@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.animation.AnimationSpec
import com.nexustools.genericui.apple.style.AppleBackdropFilterController
import com.nexustools.genericui.component.action.SplitDropdownButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.core.DesktopStageOverlaySpec
import com.nexustools.genericui.desktop.widget.DesktopStyledComponentNativeImpl
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosSplitDropdownView
import com.nexustools.genericui.macos.impl.MacosTabNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.window.TitleBar
import kotlinx.cinterop.useContents
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSFloatingWindowLevel
import platform.AppKit.NSPanel
import platform.AppKit.NSScrollView
import platform.AppKit.NSSlider
import platform.AppKit.NSTitlebarSeparatorStyle
import platform.AppKit.NSView
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowStyleMaskClosable
import platform.AppKit.NSWindowStyleMaskMiniaturizable
import platform.AppKit.NSWindowStyleMaskResizable
import platform.AppKit.NSWindowStyleMaskTitled
import platform.AppKit.NSWindowTitleHidden
import platform.AppKit.NSWindowTitleVisible
import platform.AppKit.NSWindowZoomButton
import platform.CoreFoundation.CFRunLoopRunInMode
import platform.CoreFoundation.kCFRunLoopDefaultMode
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSThread
import platform.QuartzCore.CACurrentMediaTime
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import kotlin.math.roundToInt
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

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
private inline fun withCleanMacosTestEnvironment(
    interactiveGui: Boolean = true,
    crossinline block: (MacosNativeFactory) -> Unit
) {
    val prevFactory = GenericUI.activeFactory
    val prevApp = Application.current
    val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
    val prevVisual = MacosNativeWindowHost.visualTestMode

    Application.current = null
    MacosApplicationNativeImpl.interactiveMacosGuiEnabled = interactiveGui
    MacosNativeWindowHost.visualTestMode = true
    val factory = MacosNativeFactory()
    GenericUI.initialize(factory)
    try {
        block(factory)
    } finally {
        MacosNativeWindowHost.closeAllVisualWindows()
        GenericUiThreading.flushAllQueues()
        MacosNativeWindowHost.visualTestMode = prevVisual
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
        Application.current = prevApp
        GenericUI.activeFactory = prevFactory
    }
}
private fun centerInRoot(root: NSView, target: NSView): Pair<Double, Double> {
    val pt = target.bounds.useContents {
        root.convertPoint(
            NSMakePoint(origin.x + size.width * 0.5, origin.y + size.height * 0.5),
            fromView = target
        )
    }
    return pt.useContents { x to y }
}

@JestSuite
val macosWindowHostBlurSelectTitlebarSuite: JestSuiteNode = jestSuite("MacosWindowHostBlurSelectTitlebarTest") {

    it("testDialogPopupAnchorButtonInScrolled640x560DialogWindowSplitDropdownAndBoundsHook") {

        val anchorNearTop = Rect(x = 40, y = 24, width = 180, height = 32)
        val topPt = MacosMenuBarBridge.computeSelectPopupScreenPoint(
            anchorBounds = anchorNearTop,
            contentOriginInScreenX = 300.0,
            contentOriginInScreenY = 200.0,
            canvasHeight = 560.0
        )
        expect(kotlin.math.abs((topPt.first) - (340.0)) <= (0.01)).toBe(true)
        expect(kotlin.math.abs((topPt.second) - (704.0)) <= (0.01)).toBe(true)

        runOnMainThreadSync {
            NSApplication.sharedApplication
            val panel = NSPanel(
                contentRect = NSMakeRect(240.0, 180.0, 640.0, 560.0),
                styleMask = NSWindowStyleMaskTitled or NSWindowStyleMaskClosable or NSWindowStyleMaskResizable,
                backing = NSBackingStoreBuffered,
                defer = false
            )
            panel.releasedWhenClosed = false
            val rootContent = MacosWindowRootView(windowKey = 9101L, frameRect = NSMakeRect(0.0, 0.0, 640.0, 560.0))
            panel.contentView = rootContent
            try {
                val scrolledAnchor = Rect(x = 56, y = 342, width = 224, height = 34)
                val selectBtn = MacosMenuBarBridge.createSelectPopupAnchorButton(
                    options = listOf("opt1" to "First Option", "opt2" to "Second Option", "opt3" to "Third Option"),
                    selectedValue = "opt2",
                    anchorBounds = scrolledAnchor,
                    onSelected = {}
                )
                expect(selectBtn.pullsDown).toBe(false)
                expect(selectBtn.indexOfSelectedItem.toLong()).toEqual(1L)
                expect(kotlin.math.abs((selectBtn.menu?.minimumWidth ?: 0.0) - (224.0)) <= (0.1)).toBe(true)
                selectBtn.frame.useContents {
                    expect(kotlin.math.abs((origin.x) - (56.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((origin.y) - (342.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.width) - (224.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (34.0)) <= (0.1)).toBe(true)
                }
                rootContent.addSubview(selectBtn)
                expect(selectBtn.window).toEqual(panel)
                expect(selectBtn.superview).toEqual(rootContent)
                selectBtn.removeFromSuperview()

                val dropdownBtn = MacosMenuBarBridge.createDropdownPopupAnchorButton(
                    items = listOf("a" to "Action A", "b" to "Action B"),
                    anchorBounds = scrolledAnchor,
                    onItemSelected = {}
                )
                expect(dropdownBtn.pullsDown).toBe(true)
                expect(kotlin.math.abs((dropdownBtn.menu?.minimumWidth ?: 0.0) - (224.0)) <= (0.1)).toBe(true)
                val ddMenu = dropdownBtn.menu
                expect(ddMenu).toBeNotNull(); if (ddMenu == null) throw AssertionError("Expected ddMenu to be non-null")
                expect(ddMenu.numberOfItems.toLong()).toEqual(3L)
                expect(ddMenu.itemAtIndex(0)?.title).toEqual("")
                expect(ddMenu.itemAtIndex(1)?.title).toEqual("Action A")
                expect(ddMenu.itemAtIndex(2)?.title).toEqual("Action B")
                rootContent.addSubview(dropdownBtn)
                expect(dropdownBtn.window).toEqual(panel)
                dropdownBtn.removeFromSuperview()

                val prevBoundsHook = MacosDialogWindowNativeImpl.onBoundsChangedHook
                val dlg = MacosDialogWindowNativeImpl()
                var hookCalls = 0
                try {
                    MacosDialogWindowNativeImpl.onBoundsChangedHook = { changedDlg ->
                        if (changedDlg === dlg) hookCalls++
                    }
                    dlg.setBounds(10, 20, 640, 560)
                    dlg.setPreferredSizeInternal(Size(680, 580))
                    expect(hookCalls).toEqual(2)
                } finally {
                    MacosDialogWindowNativeImpl.onBoundsChangedHook = prevBoundsHook
                    dlg.dispose()
                }
            } finally {
                panel.orderOut(null)
            }
        }

        // SplitDropdownButton mounts distinct retained NSButton primary + NSPopUpButton menu subviews
        withCleanMacosTestEnvironment(interactiveGui = true) { factory ->
            var primaryClicks = 0
            val splitBtn = SplitDropdownButton("Quick Build") {
                primaryClicks++
            }.apply {
                setItems(listOf("dev" to "Development", "prod" to "Production"))
                style.apply {
                    width = CssLength.px(160)
                    height = CssLength.px(32)
                }
            }
            val win = Window(title = "Split Dropdown", initialSize = Size(300, 80))
            win.addChild(splitBtn)
            win.show(factory)
            try {
                MacosNativeWindowHost.flushPendingDisplay()
                val winHandle = win.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
                val rootView = (winHandle.nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                val splitView = ((splitBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosSplitDropdownView).also { expect(it).toBeNotNull() }!!
                expect(splitView.primaryButton.superview).toEqual(splitView)
                expect(splitView.menuButton.superview).toEqual(splitView)
                expect(splitView.primaryButton == splitView.menuButton).toBe(false)
                expect(splitView.menuButton.pullsDown).toBe(true)
                expect(splitView.menuButton.numberOfItems.toLong()).toEqual(3L)

                val (px, py) = centerInRoot(rootView, splitView.primaryButton)
                val (mx, my) = centerInRoot(rootView, splitView.menuButton)
                assertEquals<platform.AppKit.NSView?>(splitView.primaryButton, rootView.hitTestClientPoint(px, py))
                assertEquals<platform.AppKit.NSView?>(splitView.menuButton, rootView.hitTestClientPoint(mx, my))

                MacosNativeWindowHost.simulateMouseClick(px.toFloat(), py.toFloat())
                GenericUiThreading.flushAllQueues()
                expect(primaryClicks).toEqual(1)
            } finally {
                win.dispose()
            }
        }

    }


    it("testRetainedInteractiveSurface3SlotRingBufferReusesBuffersAcrossFrames") {
        withCleanMacosTestEnvironment(interactiveGui = false) { factory ->
                val stageContainer = Container().apply {
                    style.apply {
                        width = CssLength.px(120)
                        height = CssLength.px(90)
                    }
                }
                val win = Window(title = "Ring Surface Test", initialSize = Size(120, 90))
                win.addChild(stageContainer)
                win.show(factory)
                try {
                    val winImpl = win.nativeImpl as MacosWindowNativeImpl
                    val containerImpl = stageContainer.ensureNativeImpl() as MacosContainerNativeImpl
                    val stageNative = containerImpl.nativeWidget

                    var currentSwap = 7L
                    var captureCalls = 0
                    val frameBytes = ByteArray(16 * 12 * 4) { 0x7F }
                    DesktopInteractiveSurfaceSpec(
                        surfaceWidth = { 16 },
                        surfaceHeight = { 12 },
                        swapCount = { currentSwap },
                        captureBgra = {
                            captureCalls++
                            frameBytes
                        }
                    ).attachTo(stageNative)

                    // Trigger retained mount + initial frame presentation
                    val shot1 = MacosNativeWindowHost.captureWindowScreenshot(winImpl, 120, 90)
                    expect(shot1).toBeNotNull(); if (shot1 == null) throw AssertionError("Expected shot1 to be non-null")
                    val surfaceView = (stageNative as MacosViewHandle).nsView
                        ?.subviews
                        ?.filterIsInstance<MacosInteractiveSurfaceView>()
                        ?.firstOrNull()
                    expect(surfaceView).toBeNotNull(); if (surfaceView == null) throw AssertionError("Expected surfaceView to be non-null")
                    expect(surfaceView.ringSlotCount).toEqual(3)
                    expect(captureCalls).toEqual(1)
                    expect(surfaceView.activePresentedSwapCount).toEqual(7L)

                    // Repeated draws at identical swapCount must skip duplicate captures
                    for (pass in 0 until 5) {
                        surfaceView.presentLatestFrame(forceRefresh = false)
                    }
                    expect(captureCalls).toEqual(1)

                    // Advancing swapCount captures new frames cleanly across the 3-slot native-heap ring
                    val seenSlots = mutableListOf<Int>()
                    for (nextSwap in 8L..14L) {
                        currentSwap = nextSwap
                        expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(true)
                        seenSlots.add(surfaceView.activeRingSlotIndex)
                    }
                    expect(captureCalls).toEqual(8)
                    expect(seenSlots).toEqual(listOf(2, 0, 1, 2, 0, 1, 2))

                    val slotPtrs = (0 until surfaceView.ringSlotCount).map { surfaceView.ringSlotPointerAddress(it) }
                    expect(slotPtrs.all { it != 0L }).toBe(true)
                    expect(slotPtrs.toSet().size).toEqual(3)
                    expect(surfaceView.ringAllocationCount).toEqual(3)
                    expect(surfaceView.ringSlotReuseCount >= 5).toBe(true)

                    // Exercise retained NSScrollView clip scrolling smoothly across 45 steps
                    val scroller = NSScrollView(frame = NSMakeRect(0.0, 0.0, 200.0, 180.0)).apply {
                        setHasVerticalScroller(true)
                        setDocumentView(NSView(frame = NSMakeRect(0.0, 0.0, 200.0, 1200.0)))
                    }
                    val clip = scroller.contentView()
                    for (step in 0 until 45) {
                        val targetY = step * (1020.0 / 44.0)
                        clip.scrollToPoint(NSMakePoint(0.0, targetY))
                        scroller.reflectScrolledClipView(clip)
                    }
                    expect(clip.bounds.useContents { origin.y } > 900.0).toBe(true)
                } finally {
                    win.dispose()
                }
            }
    }


    it("testFindStageOverlayInSubtreeDescendsPastOverlayHostRoot") {
        withCleanMacosTestEnvironment(interactiveGui = true) { factory ->
                val stageContainer = LayeredContainer().apply {
                    setAttribute("data-overlay-host", "true")
                }
                val videoSurface = Container().apply {
                    style.apply {
                        width = CssLength.PERCENT_100
                        height = CssLength.PERCENT_100
                    }
                }
                val overlayHostWrapper = LayeredContainer().apply {
                    setAttribute("data-overlay-host-root", "true")
                    addClass("gui-overlay-host-root")
                    addClass("gui-overlay")
                    style.pointerEvents = CssPointerEvents.NONE
                }
                val activeOverlay = Container().apply {
                    setAttribute("data-overlay-root", "true")
                    addClass("gui-overlay")
                    style.apply {
                        pointerEvents = CssPointerEvents.NONE
                        width = CssLength.PERCENT_100
                        height = CssLength.PERCENT_100
                    }
                }
                var btnClicks = 0
                val overlayActionBtn = StyledButton("Overlay Action").apply {
                    style.apply {
                        width = CssLength.px(140)
                        height = CssLength.px(36)
                    }
                    onClick = { btnClicks++ }
                }
                activeOverlay.addChild(overlayActionBtn)
                overlayHostWrapper.addFillLayer(activeOverlay, zIndex = 5, passThroughPointerEvents = true)
                stageContainer.addFillLayer(videoSurface, zIndex = 0)
                stageContainer.addFillLayer(overlayHostWrapper, zIndex = 10, passThroughPointerEvents = true)

                val win = Window(title = "Overlay Subtree Hit Test", initialSize = Size(400, 240))
                win.setContent(stageContainer)
                win.show(factory)
                try {
                    MacosNativeWindowHost.flushPendingDisplay()
                    val rootView = ((win.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                    val wrapperView = (overlayHostWrapper.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                    val actionView = (overlayActionBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!

                    // Wrapper with data-overlay-host-root must NOT swallow hits on empty regions
                    val emptyHit = rootView.hitTestClientPoint(350.0, 200.0)
                    expect(emptyHit == wrapperView).toBe(false)

                    // Interactive child inside active data-overlay-root must resolve through NSView tree
                    val (bx, by) = centerInRoot(rootView, actionView)
                    val buttonHit = rootView.hitTestClientPoint(bx, by)
                    expect(buttonHit).toEqual(actionView)

                    MacosNativeWindowHost.simulateMouseClick(bx.toFloat(), by.toFloat())
                    GenericUiThreading.flushAllQueues()
                    expect(btnClicks).toEqual(1)

                    // Removing active overlay leaves wrapper pass-through without hitting removed child
                    overlayHostWrapper.removeLayer(activeOverlay)
                    MacosNativeWindowHost.flushPendingDisplay()
                    val afterRemovalHit = rootView.hitTestClientPoint(bx, by)
                    expect(afterRemovalHit == actionView).toBe(false)
                } finally {
                    win.dispose()
                }
            }
    }


    it("testOverlayWindowTitleBarControlsRoutingAndDarkThemeContrast") {
        withCleanMacosTestEnvironment(interactiveGui = true) { factory ->
                var closeClicked = 0
                var minimizeClicked = 0
                var maximizeClicked = 0

                val windowTitleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    setAttribute("data-titlebar-theme", "dark")
                    setAttribute("windowTitle", "Player Stage")
                    backgroundColor = RgbaColor(20, 22, 28, 255)
                    style.apply {
                        display = CssDisplay.FLEX
                        flexDirection = FlexDirection.ROW
                        alignItems = AlignItems.CENTER
                        setGap(CssLength.px(8))
                        setPaddingLeft(CssLength.px(10))
                        width = CssLength.px(480)
                        height = CssLength.px(34)
                    }
                }
                val closeBtn = StyledButton("x").apply {
                    setAttribute("data-window-control", "close")
                    id = "overlay-window-close-btn"
                    backgroundColor = RgbaColor(220, 60, 60, 255)
                    style.apply { width = CssLength.px(20); height = CssLength.px(20) }
                    onClick = { closeClicked++ }
                }
                val minBtn = StyledButton("-").apply {
                    setAttribute("data-window-control", "minimize")
                    id = "overlay-window-minimize-btn"
                    backgroundColor = RgbaColor(220, 170, 50, 255)
                    style.apply { width = CssLength.px(20); height = CssLength.px(20) }
                    onClick = { minimizeClicked++ }
                }
                val maxBtn = StyledButton("+").apply {
                    setAttribute("data-window-control", "maximize")
                    id = "overlay-window-maximize-btn"
                    backgroundColor = RgbaColor(60, 185, 85, 255)
                    style.apply { width = CssLength.px(20); height = CssLength.px(20) }
                    onClick = { maximizeClicked++ }
                }
                val titleText = Text("Player Stage").apply {
                    style.color = RgbaColor(245, 247, 250, 255)
                }
                windowTitleBar.addChild(closeBtn)
                windowTitleBar.addChild(minBtn)
                windowTitleBar.addChild(maxBtn)
                windowTitleBar.addChild(titleText)

                val win = Window(title = "Player Stage", initialSize = Size(480, 64))
                win.addChild(windowTitleBar)
                win.show(factory)
                try {
                    MacosNativeWindowHost.flushPendingDisplay()
                    val winImpl = win.nativeImpl as MacosWindowNativeImpl
                    val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                    val barView = (windowTitleBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                    val closeView = (closeBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                    val minView = (minBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                    val maxView = (maxBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!

                    val (cx, cy) = centerInRoot(rootView, closeView)
                    val (mnX, mnY) = centerInRoot(rootView, minView)
                    val (mxX, mxY) = centerInRoot(rootView, maxView)

                    expect(rootView.hitTestClientPoint(cx, cy)).toEqual(closeView)
                    expect(rootView.hitTestClientPoint(mnX, mnY)).toEqual(minView)
                    expect(rootView.hitTestClientPoint(mxX, mxY)).toEqual(maxView)

                    // Empty right area of bar hits barView and does not trigger control buttons
                    val emptyBarHit = rootView.hitTestClientPoint(420.0, 17.0)
                    expect(emptyBarHit).toEqual(barView)

                    MacosNativeWindowHost.simulateMouseClick(cx.toFloat(), cy.toFloat())
                    MacosNativeWindowHost.simulateMouseClick(mnX.toFloat(), mnY.toFloat())
                    MacosNativeWindowHost.simulateMouseClick(mxX.toFloat(), mxY.toFloat())
                    MacosNativeWindowHost.simulateMouseClick(420f, 17f)
                    GenericUiThreading.flushAllQueues()

                    expect(closeClicked).toEqual(1)
                    expect(minimizeClicked).toEqual(1)
                    expect(maximizeClicked).toEqual(1)

                    // Verify dark titlebar renders dark background at empty spot and legible bright text pixels over title
                    val shot = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, 480, 64)).also { expect(it).toBeNotNull() }!!
                    val bgIdx = (17 * shot.width + 420) * 4
                    val bgR = shot.bytes[bgIdx].toInt() and 0xFF
                    val bgG = shot.bytes[bgIdx + 1].toInt() and 0xFF
                    val bgB = shot.bytes[bgIdx + 2].toInt() and 0xFF
                    expect(bgR < 50 && bgG < 50 && bgB < 50).toBe(true)

                    val titleView = (titleText.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                    val titleRect = titleView.convertRect(titleView.bounds, toView = rootView)
                    val tx0 = titleRect.useContents { origin.x.roundToInt() }.coerceIn(0, shot.width - 1)
                    val ty0 = titleRect.useContents { origin.y.roundToInt() }.coerceIn(0, shot.height - 1)
                    val tx1 = titleRect.useContents { (origin.x + size.width).roundToInt() }.coerceIn(tx0 + 1, shot.width)
                    val ty1 = titleRect.useContents { (origin.y + size.height).roundToInt() }.coerceIn(ty0 + 1, shot.height)
                    var brightTextPixels = 0
                    for (y in ty0 until ty1) {
                        for (x in tx0 until tx1) {
                            val o = (y * shot.width + x) * 4
                            val r = shot.bytes[o].toInt() and 0xFF
                            val g = shot.bytes[o + 1].toInt() and 0xFF
                            val b = shot.bytes[o + 2].toInt() and 0xFF
                            if (r > 180 && g > 180 && b > 180) brightTextPixels++
                        }
                    }
                    expect(brightTextPixels > 20).toBe(true)
                } finally {
                    win.dispose()
                }
            }
    }


    it("testUndecoratedHostWindowSharpCornersMiniaturizeAndDeminiaturizeRestoration") {
        withCleanMacosTestEnvironment(interactiveGui = true) { factory ->
                runOnMainThreadSync {
                    val win = Window(title = "Undecorated Sharp Host", initialSize = Size(640, 400)).apply {
                        setUndecorated(true)
                        setAlwaysOnTop(true)
                        setAspectRatio(16.0 / 9.0)
                    }
                    win.addChild(Container())
                    win.show(factory)
                    try {
                        val winImpl = win.nativeImpl as MacosWindowNativeImpl
                        val handle = winImpl.nativeWidget as MacosViewHandle
                        val hostWin = (handle.nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                        val rootView = (handle.nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                        val windowKey = handle.nativePointer

                        // Sharp 0px rectangular corners: NO NSWindowStyleMaskTitled
                        expect(hostWin.styleMask and NSWindowStyleMaskTitled).toEqual(0UL)
                        expect(hostWin.hasShadow).toBe(true)
                        expect(hostWin.styleMask and (NSWindowStyleMaskClosable or NSWindowStyleMaskMiniaturizable or NSWindowStyleMaskResizable)).toEqual(NSWindowStyleMaskClosable or NSWindowStyleMaskMiniaturizable or NSWindowStyleMaskResizable)
                        expect(hostWin.titleVisibility).toEqual(NSWindowTitleHidden)
                        expect(hostWin.movableByWindowBackground).toBe(false)
                        expect(rootView.mouseDownCanMoveWindow()).toBe(false)

                        // Transient promotion + hidden button enabled=true + alwaysOnTop lowering on miniaturize()
                        hostWin.level = NSFloatingWindowLevel
                        hostWin.orderFront(null)
                        hostWin.miniaturize(null)
                        expect(hostWin.styleMask and UNDECORATED_TRANSITION_STYLE_MASK).toEqual(UNDECORATED_TRANSITION_STYLE_MASK)
                        val minBtn = hostWin.standardWindowButton(NSWindowMiniaturizeButton)
                        expect(minBtn).toBeNotNull(); if (minBtn == null) throw AssertionError("Expected minBtn to be non-null")
                        expect(minBtn.enabled).toBe(true)
                        expect(kotlin.math.abs((minBtn.alphaValue) - (1.0)) <= (0.001)).toBe(true)
                        expect(minBtn.hidden).toBe(true)

                        val deadline = CACurrentMediaTime() + 0.5
                        while (!hostWin.miniaturized && CACurrentMediaTime() < deadline) {
                            CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.02, false)
                        }
                        if (hostWin.miniaturized) {
                            hostWin.deminiaturize(null)
                            val restoreDeadline = CACurrentMediaTime() + 0.5
                            while (hostWin.miniaturized && CACurrentMediaTime() < restoreDeadline) {
                                CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.02, false)
                            }
                        }

                        // Invoke delegate deminiaturize path cleanly and verify full state restoration
                        MacosNativeWindowHost.onNativeWindowMiniaturized(windowKey, isDialog = false, miniaturized = false)
                        expect(hostWin.styleMask and NSWindowStyleMaskTitled).toEqual(0UL)
                        expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                        expect(hostWin.level).toEqual(NSFloatingWindowLevel)
                        expect(winImpl.getWindowState()).toEqual(WindowState.NORMAL)
                        hostWin.contentAspectRatio.useContents {
                            expect(kotlin.math.abs((width / height) - (16.0 / 9.0)) <= (0.01)).toBe(true)
                        }
                    } finally {
                        win.close()
                        win.dispose()
                    }
                }
            }
    }


    it("testFullscreenHoverTrafficLightsNoExitFlashAndSpacesExitRestore") {
        withCleanMacosTestEnvironment(interactiveGui = true) { factory ->
                runOnMainThreadSync {
                    val win = Window(title = "Spaces Fullscreen Stage", initialSize = Size(800, 500)).apply {
                        setUndecorated(true)
                    }
                    win.addChild(Container())
                    win.show(factory)
                    try {
                        val winImpl = win.nativeImpl as MacosWindowNativeImpl
                        val handle = winImpl.nativeWidget as MacosViewHandle
                        val hostWin = (handle.nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                        val windowKey = handle.nativePointer

                        // 1. Preparing fullscreen promotes titlebar hover chrome BEFORE AppKit builds NSToolbarFullScreenWindow
                        // so the centered title lays out to the right of all 3 visible traffic lights (Close, disabled Minimize, Zoom).
                        MacosNativeWindowHost.onNativeWindowFullscreenWillChange(windowKey, isDialog = false, enteringFullscreen = true)
                        expect(hostWin.styleMask and NSWindowStyleMaskTitled).not.toEqual(0UL)
                        expect(hostWin.titlebarAppearsTransparent).toBe(false)
                        expect(hostWin.titleVisibility).toEqual(NSWindowTitleVisible)
                        expect(hostWin.standardWindowButton(NSWindowCloseButton)?.hidden == false).toBe(true)
                        expect(hostWin.standardWindowButton(NSWindowMiniaturizeButton)?.hidden == false).toBe(true)
                        expect(hostWin.standardWindowButton(NSWindowMiniaturizeButton)?.enabled ?: true).toBe(false)
                        expect(hostWin.standardWindowButton(NSWindowZoomButton)?.hidden == false).toBe(true)

                        // 2. Did enter fullscreen keeps red Close + disabled Minimize + green Zoom in slide-down menu bar
                        MacosNativeWindowHost.onNativeWindowFullscreenChanged(windowKey, isDialog = false, fullscreen = true)
                        expect(hostWin.title).toEqual("Spaces Fullscreen Stage")
                        expect(hostWin.titlebarAppearsTransparent).toBe(false)
                        expect(hostWin.titleVisibility).toEqual(NSWindowTitleVisible)
                        expect(hostWin.titlebarSeparatorStyle).toEqual(NSTitlebarSeparatorStyle.NSTitlebarSeparatorStyleAutomatic)
                        val closeBtn = hostWin.standardWindowButton(NSWindowCloseButton)
                        val minBtn = hostWin.standardWindowButton(NSWindowMiniaturizeButton)
                        val zoomBtn = hostWin.standardWindowButton(NSWindowZoomButton)
                        expect(closeBtn).toBeNotNull(); if (closeBtn == null) throw AssertionError("Expected closeBtn to be non-null")
                        expect(minBtn).toBeNotNull(); if (minBtn == null) throw AssertionError("Expected minBtn to be non-null")
                        expect(zoomBtn).toBeNotNull(); if (zoomBtn == null) throw AssertionError("Expected zoomBtn to be non-null")
                        expect(closeBtn.hidden).toBe(false)
                        expect(closeBtn.enabled).toBe(true)
                        expect(minBtn.hidden).toBe(false)
                        expect(minBtn.enabled).toBe(false)
                        expect(zoomBtn.hidden).toBe(false)
                        expect(zoomBtn.enabled).toBe(true)

                        // 3. Will exit fullscreen immediately hides traffic lights & makes titlebar transparent BEFORE exit snapshot
                        MacosNativeWindowHost.onNativeWindowFullscreenWillChange(windowKey, isDialog = false, enteringFullscreen = false)
                        expect(hostWin.titlebarAppearsTransparent).toBe(true)
                        expect(hostWin.titleVisibility).toEqual(NSWindowTitleHidden)
                        expect(hostWin.titlebarSeparatorStyle).toEqual(NSTitlebarSeparatorStyle.NSTitlebarSeparatorStyleNone)
                        expect(hostWin.standardWindowButton(NSWindowCloseButton)?.hidden == true).toBe(true)
                        expect(hostWin.standardWindowButton(NSWindowMiniaturizeButton)?.hidden == true).toBe(true)
                        expect(hostWin.standardWindowButton(NSWindowZoomButton)?.hidden == true).toBe(true)

                        // 4. Did exit (and failed-to-enter) strips NSWindowStyleMaskTitled back to UNDECORATED_WINDOWED_STYLE_MASK
                        MacosNativeWindowHost.onNativeWindowFullscreenFailed(windowKey, isDialog = false)
                        expect(hostWin.styleMask and NSWindowStyleMaskTitled).toEqual(0UL)
                        hostWin.styleMask = UNDECORATED_TRANSITION_STYLE_MASK
                        MacosNativeWindowHost.onNativeWindowFullscreenChanged(windowKey, isDialog = false, fullscreen = false)
                        expect(hostWin.styleMask and NSWindowStyleMaskTitled).toEqual(0UL)
                        expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                    } finally {
                        win.close()
                        win.dispose()
                    }
                }
            }
    }


    it("testUndecorated8EdgeResizeDetectionCursorsControlClearanceAndAspectGeometry") {

        val w = 800.0
        val h = 500.0
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(2.0, 2.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.NW)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(400.0, 3.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.N)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(797.0, 2.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.NE)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(2.0, 250.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.W)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(796.0, 250.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.E)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(3.0, 497.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.SW)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(400.0, 497.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.S)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(797.0, 497.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.SE)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(400.0, 250.0, w, h, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.NONE)

        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(780.0, 4.0, w, h, isWindowControlHit = true)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.NONE)
        expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(780.0, 1.0, w, h, isWindowControlHit = true)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.N)

        for (edge in MacosNativeWindowHost.UndecoratedResizeEdge.entries) {
            val (key, cursor) = MacosNativeWindowHost.resolveCursorForResizeEdge(edge)
            expect(key.startsWith("resize:")).toBe(true)
            expect(cursor).toBeNotNull(); if (cursor == null) throw AssertionError("Expected cursor to be non-null")
        }

        val start = NSMakeRect(200.0, 200.0, 800.0, 450.0)
        MacosNativeWindowHost.computeResizedWindowFrame(
            startFrame = start,
            edge = MacosNativeWindowHost.UndecoratedResizeEdge.N,
            deltaScreenX = 0.0,
            deltaScreenY = 50.0,
            minSize = Size(320, 180),
            maxSize = Size(1600, 900)
        ).useContents {
            expect(kotlin.math.abs((origin.y) - (200.0)) <= (0.1)).toBe(true)
            expect(kotlin.math.abs((size.height) - (500.0)) <= (0.1)).toBe(true)
        }
        MacosNativeWindowHost.computeResizedWindowFrame(
            startFrame = start,
            edge = MacosNativeWindowHost.UndecoratedResizeEdge.S,
            deltaScreenX = 0.0,
            deltaScreenY = -50.0,
            minSize = Size(320, 180)
        ).useContents {
            expect(kotlin.math.abs((origin.y) - (150.0)) <= (0.1)).toBe(true)
            expect(kotlin.math.abs((size.height) - (500.0)) <= (0.1)).toBe(true)
            expect(kotlin.math.abs((origin.y + size.height) - (650.0)) <= (0.1)).toBe(true)
        }
        MacosNativeWindowHost.computeResizedWindowFrame(
            startFrame = start,
            edge = MacosNativeWindowHost.UndecoratedResizeEdge.W,
            deltaScreenX = -160.0,
            deltaScreenY = 0.0,
            minSize = Size(320, 180),
            maxSize = Size(1280, 720),
            aspectRatio = 16.0 / 9.0
        ).useContents {
            expect(kotlin.math.abs((size.width) - (960.0)) <= (1.0)).toBe(true)
            expect(kotlin.math.abs((size.height) - (540.0)) <= (1.0)).toBe(true)
            expect(kotlin.math.abs((origin.x + size.width) - (1000.0)) <= (1.0)).toBe(true)
        }
        MacosNativeWindowHost.computeResizedWindowFrame(
            startFrame = start,
            edge = MacosNativeWindowHost.UndecoratedResizeEdge.NW,
            deltaScreenX = 700.0,
            deltaScreenY = -400.0,
            minSize = Size(320, 200)
        ).useContents {
            expect(kotlin.math.abs((size.width) - (320.0)) <= (0.1)).toBe(true)
            expect(kotlin.math.abs((size.height) - (200.0)) <= (0.1)).toBe(true)
            expect(kotlin.math.abs((origin.x + size.width) - (1000.0)) <= (0.1)).toBe(true)
            expect(kotlin.math.abs((origin.y) - (200.0)) <= (0.1)).toBe(true)
        }

    }


    it("testStyledSliderProximalRelativeZIndexPointerEventsAndBaseSlider4KCap") {
        withCleanMacosTestEnvironment(interactiveGui = true) { factory ->
                // 1. StyledSlider must mount strictly via general StyledContainer + StyledComponent + StyledButton
                val styledWindow = Window(title = "StyledSlider Test", initialSize = Size(800, 120))
                val styledSlider = StyledSlider(min = 0.0, max = 100.0, value = 50.0, step = 1.0).apply {
                    style.width = CssLength.px(400)
                    style.height = CssLength.px(28)
                }
                val sliderContainer = Container().apply {
                    style.width = CssLength.px(800)
                    style.height = CssLength.px(120)
                    addChild(styledSlider)
                }
                styledWindow.addChild(sliderContainer)
                styledWindow.show(factory)
                try {
                    MacosNativeWindowHost.flushPendingDisplay()
                    val sliderImpl = styledSlider.ensureNativeImpl()
                    expect(sliderImpl is MacosStyledContainerNativeImpl).toBe(true)
                    val sliderWidget = (sliderImpl as DesktopBaseNativeImpl<*>).nativeWidget
                    val leafTypes = sliderWidget.children.mapNotNull { it.attributes["nativeImpl"] }
                    expect(leafTypes.any { it is DesktopStyledComponentNativeImpl<*> }).toBe(true)
                    val sliderView = ((sliderWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
                    expect(sliderView.subviews.any { it is MacosStyledComponentView }).toBe(true)
                } finally {
                    styledWindow.close()
                    styledWindow.dispose()
                }

                // 2. General proximal position: relative ancestor, static wrapper bypass, 4px height,
                //    signed % CssTransform, 50% circular border-radius, z-index paint/hit ordering, pointer-events: none, & cursor: none
                val layoutWindow = Window(title = "Proximal Relative Layout", initialSize = Size(800, 120))
                val viewportRoot = Container().apply {
                    style.position = CssPosition.STATIC
                    style.width = CssLength.px(800)
                    style.height = CssLength.px(120)
                }
                val relAncestor = Container().apply {
                    style.position = CssPosition.RELATIVE
                    style.marginLeft = CssLength.px(100)
                    style.marginTop = CssLength.px(20)
                    style.width = CssLength.px(400)
                    style.height = CssLength.px(60)
                    style.cursor = CssCursor.POINTER
                }
                val staticMiddle = Container().apply {
                    style.position = CssPosition.STATIC
                    style.width = CssLength.px(400)
                    style.height = CssLength.px(60)
                }
                var trackClicks = 0
                var knobClicks = 0
                val trackBtn = StyledButton(text = "").apply {
                    onClick = { trackClicks++ }
                    style.apply {
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(0)
                        top = CssLength.percent(50f)
                        width = CssLength.px(400)
                        height = CssLength.px(4)
                        transform = CssTransform.parse("translate(0px, -50%)")!!
                        zIndex = 1
                        backgroundColor = RgbaColor(40, 40, 40, 255)
                    }
                }
                val progressLeaf = StyledComponent().apply {
                    style.apply {
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(0)
                        top = CssLength.percent(50f)
                        width = CssLength.px(200)
                        height = CssLength.px(4)
                        transform = CssTransform.parse("translate(0px, -50%)")!!
                        zIndex = 3
                        pointerEvents = CssPointerEvents.NONE
                        cursor = CssCursor.NONE
                        backgroundColor = RgbaColor(240, 30, 30, 255)
                    }
                }
                val knobBtn = StyledButton(text = "").apply {
                    onClick = { knobClicks++ }
                    style.apply {
                        position = CssPosition.ABSOLUTE
                        left = CssLength.percent(50f)
                        top = CssLength.percent(50f)
                        width = CssLength.px(14)
                        height = CssLength.px(14)
                        borderRadius = CssCornerRadii.percent(50)
                        transform = CssTransform.parse("translate(-50%, -50%)")!!
                        zIndex = 4
                        backgroundColor = RgbaColor(255, 255, 255, 255)
                    }
                }
                staticMiddle.addChild(knobBtn)
                staticMiddle.addChild(progressLeaf)
                staticMiddle.addChild(trackBtn)
                relAncestor.addChild(staticMiddle)
                viewportRoot.addChild(relAncestor)
                layoutWindow.addChild(viewportRoot)

                layoutWindow.show(factory)
                try {
                    val winImpl = layoutWindow.nativeImpl as MacosWindowNativeImpl
                    MacosNativeWindowHost.flushPendingDisplay()
                    val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                    val trackWidget = (trackBtn.ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget as MacosViewHandle
                    val progressWidget = (progressLeaf.ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget as MacosViewHandle
                    val knobWidget = (knobBtn.ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget as MacosViewHandle

                    val trackView = (trackWidget.nsView).also { expect(it).toBeNotNull() }!!
                    val progressView = (progressWidget.nsView).also { expect(it).toBeNotNull() }!!
                    val knobView = (knobWidget.nsView).also { expect(it).toBeNotNull() }!!

                    val trackInRoot = trackView.convertRect(trackView.bounds, toView = rootView)
                    trackInRoot.useContents {
                        expect(kotlin.math.abs((origin.x) - (100.0)) <= (1.0)).toBe(true)
                        expect(kotlin.math.abs((origin.x + size.width) - (500.0)) <= (1.0)).toBe(true)
                        expect(kotlin.math.abs((size.height) - (4.0)) <= (0.5)).toBe(true)
                        expect(kotlin.math.abs((origin.y) - (48.0)) <= (1.0)).toBe(true)
                    }

                    val ptInStatic = rootView.convertPoint(NSMakePoint(150.0, 50.0), toView = progressView.superview!!)
                    expect(progressView.hitTest(ptInStatic)).toBeNull()
                    expect(progressWidget.attributes["cursor"]).toEqual("none")

                    // Click through pointer-events: none progressLeaf (z-index: 3) -> must hit trackView (z-index: 1)
                    val hitThroughProgress = rootView.hitTestClientPoint(150.0, 50.0)
                    expect(hitThroughProgress).toEqual(trackView)
                    MacosNativeWindowHost.simulateMouseClick(150f, 50f)
                    GenericUiThreading.flushAllQueues()
                    expect(trackClicks).toEqual(1)

                    // Verify progressLeaf painted red pixels visually at (150, 50) over trackBtn
                    val shot = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, 800, 120)).also { expect(it).toBeNotNull() }!!
                    val off = (50 * shot.width + 150) * 4
                    val pxR = shot.bytes[off].toInt() and 0xFF
                    val pxG = shot.bytes[off + 1].toInt() and 0xFF
                    expect(pxR > 200 && pxG < 80).toBe(true)

                    // Circular knob (z-index: 4) at centered (293..307, 43..57) must win hit-test over DOM order
                    val knobInRoot = knobView.convertRect(knobView.bounds, toView = rootView)
                    expect(knobWidget.effectiveZIndex()).toEqual(4)
                    knobInRoot.useContents {
                        expect(size.width in 13.0..15.0 && size.height in 13.0..15.0).toBe(true)
                        expect(kotlin.math.abs((origin.x) - (293.0)) <= (1.0)).toBe(true)
                        expect(kotlin.math.abs((origin.y) - (43.0)) <= (1.0)).toBe(true)
                    }
                    expect(rootView.hitTestClientPoint(300.0, 50.0)).toEqual(knobView)
                    MacosNativeWindowHost.simulateMouseClick(300f, 50f)
                    GenericUiThreading.flushAllQueues()
                    expect(knobClicks).toEqual(1)
                } finally {
                    layoutWindow.close()
                    layoutWindow.dispose()
                }

                // 3. Base RangeSlider supports up to 4K width & natural AppKit NSSlider height
                val rangeWin = Window(title = "4K Slider", initialSize = Size(3840, 48))
                val baseRange = RangeSlider(minValue = 25.0, maxValue = 75.0, min = 0.0, max = 100.0).apply {
                    style.apply {
                        width = CssLength.px(3840)
                        height = CssLength.px(22)
                    }
                }
                rangeWin.addChild(baseRange)
                rangeWin.show(factory)
                try {
                    val rangeImpl = baseRange.ensureNativeImpl()!!
                    val winImpl = rangeWin.nativeImpl as MacosWindowNativeImpl
                    MacosNativeWindowHost.captureWindowScreenshot(winImpl, 3840, 48)
                    val sliderView = (rangeImpl.nativeWidget as MacosViewHandle).nsView as? NSSlider
                    expect(sliderView).toBeNotNull(); if (sliderView == null) throw AssertionError("Expected sliderView to be non-null")
                    val rangeBaseImpl = rangeImpl as DesktopBaseNativeImpl<*>
                    expect(rangeBaseImpl.nativeWidget.bounds.width).toEqual(3840)
                    val intrinsic = rangeBaseImpl.measureIntrinsicSize(null, null)
                    expect(intrinsic.height in 16..24).toBe(true)
                } finally {
                    rangeWin.close()
                    rangeWin.dispose()
                }

                expect(MacosTabContainerNativeImpl(MacosViewHandle("NSTabView")).supportsNativeFadeTransition).toBe(false)
            }
    }


    it("testRetina2560x96BackdropBlurPerformanceOpacityAndLiveCapture") {
        withCleanMacosTestEnvironment(interactiveGui = false) { factory ->
                // 1. Live retained StyledContainer backdrop-filter screenshot capture over sharp red/blue split
                val backdropWindow = Window(title = "Backdrop Blur Capture", initialSize = Size(640, 60))
                val layerRoot = LayeredContainer()
                val splitBackdrop = Container().apply {
                    style.apply {
                        display = CssDisplay.FLEX
                        flexDirection = FlexDirection.ROW
                        width = CssLength.px(640)
                        height = CssLength.px(60)
                    }
                    addChild(StyledContainer().apply {
                        backgroundColor = RgbaColor(230, 30, 30, 255)
                        style.apply {
                            width = CssLength.px(320)
                            height = CssLength.px(60)
                        }
                    })
                    addChild(StyledContainer().apply {
                        style.apply {
                            backgroundColor = RgbaColor(30, 30, 230, 255)
                            width = CssLength.px(320)
                            height = CssLength.px(60)
                        }
                    })
                }
                val blurGlass = StyledContainer().apply {
                    style.apply {
                        borderRadius = CssCornerRadii.px(10f)
                        backdropFilter = CssFilter(blur = CssLength.px(14f))
                        width = CssLength.px(640)
                        height = CssLength.px(48)
                    }
                }
                layerRoot.addFillLayer(splitBackdrop, zIndex = 0)
                layerRoot.addLayer(blurGlass, LayerConstraint.float(offsetXPx = 0, offsetYPx = 0, zIndex = 5))
                backdropWindow.setContent(layerRoot)
                backdropWindow.show(factory)
                try {
                    val winImpl = backdropWindow.nativeImpl as MacosWindowNativeImpl
                    val shot = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, 640, 60)).also { expect(it).toBeNotNull() }!!
                    val seamOff = (24 * shot.width + 320) * 4
                    val r = shot.bytes[seamOff].toInt() and 0xFF
                    val b = shot.bytes[seamOff + 2].toInt() and 0xFF
                    val a = shot.bytes[seamOff + 3].toInt() and 0xFF
                    expect(a == 255 && r in 60..200 && b in 60..200).toBe(true)
                } finally {
                    backdropWindow.dispose()
                }

                // 2. Retina 2560x96 (1280x48 @2x) AppleBackdropFilterController benchmark & opacity blending accuracy
                val retinaW = 2560
                val retinaH = 120
                val pixels = IntArray(retinaW * retinaH)
                val filter = CssFilter(blur = CssLength.px(14f))

                fun fillSharpRedBlue() {
                    val half = retinaW / 2
                    val redPremul = (0xFF shl 24) or (230 shl 16) or (30 shl 8) or 30
                    val bluePremul = (0xFF shl 24) or (30 shl 16) or (30 shl 8) or 230
                    for (y in 0 until retinaH) {
                        val row = y * retinaW
                        for (x in 0 until half) pixels[row + x] = redPremul
                        for (x in half until retinaW) pixels[row + x] = bluePremul
                    }
                }

                fillSharpRedBlue()
                expect(AppleBackdropFilterController.applyBackdropToPremulBgraRegion(
                        filter = filter,
                        pixels = pixels,
                        strideWords = retinaW,
                        bufferWidth = retinaW,
                        bufferHeight = retinaH,
                        regionX = 0,
                        regionY = 0,
                        regionWidth = retinaW,
                        regionHeight = 96,
                        cornerRadiusPx = 10f,
                        componentOpacity = 1.0f
                    )).toBe(true)
                val seamPx = pixels[48 * retinaW + 1280]
                val seamA = (seamPx ushr 24) and 0xFF
                val seamR = (seamPx ushr 16) and 0xFF
                val seamB = seamPx and 0xFF
                expect(seamA == 255 && seamR in 70..190 && seamB in 70..190).toBe(true)

                fillSharpRedBlue()
                expect(AppleBackdropFilterController.applyBackdropToPremulBgraRegion(
                        filter = filter,
                        pixels = pixels,
                        strideWords = retinaW,
                        bufferWidth = retinaW,
                        bufferHeight = retinaH,
                        regionX = 0,
                        regionY = 0,
                        regionWidth = retinaW,
                        regionHeight = 96,
                        cornerRadiusPx = 10f,
                        componentOpacity = 0.5f
                    )).toBe(true)
                val halfLeft = pixels[48 * retinaW + 1272]
                val halfR = (halfLeft ushr 16) and 0xFF
                val halfB = halfLeft and 0xFF
                expect(halfR > halfB).toBe(true)

                // Benchmark 10 steady-state Retina 2560x96 backdrop blur passes
                val startSec = CACurrentMediaTime()
                for (i in 0 until 10) {
                    AppleBackdropFilterController.applyBackdropToPremulBgraRegion(
                        filter = filter,
                        pixels = pixels,
                        strideWords = retinaW,
                        bufferWidth = retinaW,
                        bufferHeight = retinaH,
                        regionX = 0,
                        regionY = 0,
                        regionWidth = retinaW,
                        regionHeight = 96,
                        cornerRadiusPx = 10f,
                        componentOpacity = if (i % 2 == 0) 1.0f else 0.5f
                    )
                }
                val perCallMs = ((CACurrentMediaTime() - startSec) * 1000.0) / 10.0
                expect(perCallMs < 2.0).toBe(true)
            }
    }


    it("testMacosAnimationNativeImplNsAnimationDisplayLinkAndNonSnappingHudOpacity") {
        withCleanMacosTestEnvironment(interactiveGui = true) { factory ->
                runOnMainThreadSync {
                    val scheduler = factory.createAnimationScheduler() as MacosAnimationNativeImpl
                    try {
                        val hz = scheduler.getRefreshRateHz()
                        expect(hz in 24.0..240.0).toBe(true)

                        val progressSamples = mutableListOf<Float>()
                        var completed = false
                        var completionCancelled: Boolean? = null
                        val animHandle = scheduler.startAnimation(
                            spec = AnimationSpec(durationMs = 80, delayMs = 0, timingFunction = CssTimingFunction.EASE_OUT),
                            target = null,
                            onUpdate = { p -> progressSamples.add(p) },
                            onComplete = { c ->
                                completed = true
                                completionCancelled = c
                            }
                        )
                        val endWait = CACurrentMediaTime() + 1.0
                        while (!completed && CACurrentMediaTime() < endWait) {
                            CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.01, false)
                        }
                        expect(completed).toBe(true)
                        expect(completionCancelled).toEqual(false)
                        expect(animHandle.isRunning).toBe(false)
                        expect(scheduler.activeNsAnimationCount).toEqual(0)
                        expect(progressSamples.size >= 2).toBe(true)
                        expect(kotlin.math.abs((progressSamples.last()) - (1f)) <= (0.02f)).toBe(true)

                        var cancelledCallback: Boolean? = null
                        val cancelHandle = scheduler.startAnimation(
                            spec = AnimationSpec(durationMs = 400, delayMs = 0, timingFunction = CssTimingFunction.LINEAR),
                            target = null,
                            onUpdate = {},
                            onComplete = { c -> cancelledCallback = c }
                        )
                        expect(cancelHandle.isRunning).toBe(true)
                        cancelHandle.cancel()
                        expect(cancelledCallback).toEqual(true)
                        expect(cancelHandle.isRunning).toBe(false)
                        expect(scheduler.activeNsAnimationCount).toEqual(0)

                        expect(scheduler.isDisplayLinkActive).toBe(false)
                        var vblankOnMainThread = false
                        var vblankTicks = 0
                        val watchId = scheduler.watchVBlank { _, _, _ ->
                            vblankTicks++
                            if (NSThread.isMainThread) {
                                vblankOnMainThread = true
                            }
                        }
                        expect(scheduler.isDisplayLinkActive).toBe(true)
                        val vblankDeadline = CACurrentMediaTime() + 0.5
                        while (vblankTicks == 0 && CACurrentMediaTime() < vblankDeadline) {
                            CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.01, false)
                        }
                        expect(vblankTicks >= 1).toBe(true)
                        expect(vblankOnMainThread).toBe(true)
                        scheduler.unwatchVBlank(watchId)
                        expect(scheduler.isDisplayLinkActive).toBe(false)
                        MacosNativeWindowHost.syncHostVBlankWatcher()
                    } finally {
                        scheduler.dispose()
                    }
                }

                // 4. Retained AppKit HUD controls-layer opacity stays interactive mid-fade even when isOverlayVisible == false
                runOnMainThreadSync {
                    val stageContainer = LayeredContainer().apply {
                        setAttribute("data-overlay-host", "true")
                    }
                    val overlayRoot = LayeredContainer().apply {
                        setAttribute("data-overlay-root", "true")
                    }
                    val controlsLayer = Container().apply {
                        setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_CONTROLS_LAYER)
                        opacity = 0.45f
                        style.apply { width = CssLength.px(320); height = CssLength.px(180) }
                    }
                    val bottomBar = Container().apply {
                        setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_BOTTOM_BAR)
                        style.apply { width = CssLength.px(320); height = CssLength.px(44) }
                    }
                    var playClicks = 0
                    val playBtn = StyledButton("Play").apply {
                        style.apply { width = CssLength.px(80); height = CssLength.px(32) }
                        onClick = { playClicks++ }
                    }
                    bottomBar.addChild(playBtn)
                    controlsLayer.addChild(bottomBar)
                    overlayRoot.addFillLayer(controlsLayer, zIndex = 1)
                    stageContainer.addFillLayer(overlayRoot, zIndex = 5)

                    val hudWin = Window(title = "HUD Fade Opacity", initialSize = Size(320, 180))
                    hudWin.setContent(stageContainer)
                    hudWin.show(factory)
                    try {
                        val overlayNative = overlayRoot.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
                        DesktopStageOverlaySpec(isOverlayVisible = { false }).attachTo(overlayNative)
                        MacosNativeWindowHost.flushPendingDisplay()
                        val rootView = ((hudWin.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                        val controlsView = (controlsLayer.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                        val playView = (playBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!

                        expect(kotlin.math.abs((controlsView.alphaValue) - (0.45)) <= (0.01)).toBe(true)
                        val (px, py) = centerInRoot(rootView, playView)
                        expect(rootView.hitTestClientPoint(px, py)).toEqual(playView)
                        MacosNativeWindowHost.simulateMouseClick(px.toFloat(), py.toFloat())
                        GenericUiThreading.flushAllQueues()
                        expect(playClicks).toEqual(1)

                        // Once fade completes to 0f, AppKit alphaValue <= 0.004 drops hit interception
                        controlsLayer.opacity = 0f
                        GenericUiThreading.flushAllQueues()
                        expect(kotlin.math.abs((controlsView.alphaValue) - (0.0)) <= (0.01)).toBe(true)
                        val ptInOverlayRoot = rootView.convertPoint(NSMakePoint(px, py), toView = controlsView.superview!!)
                        expect(controlsView.hitTest(ptInOverlayRoot)).toBeNull()
                        expect(rootView.hitTestClientPoint(px, py) != playView).toBe(true)
                    } finally {
                        hudWin.close()
                        hudWin.dispose()
                    }
                }
            }
    }


    it("macosTitleBarShowWindowIconAndNonTintedTabIconPreserved") {

        val factory = MacosNativeFactory()
        GenericUI.initialize(factory)

        runOnMainThreadSync {
            val win = Window(title = "No Titlebar Icon", initialSize = Size(480, 300))
            win.setTitleBar(TitleBar(customTitleBar = true, showWindowIcon = false))
            win.show(factory)
            try {
                val winImpl = win.nativeImpl as MacosWindowNativeImpl
                expect(winImpl.nativeWidget.attributes["showWindowIcon"]).toEqual(false)
                val nsWin = MacosNativeWindowHost.windowSessionForTest(winImpl)?.nsWindow
                nsWin?.standardWindowButton(platform.AppKit.NSWindowDocumentIconButton)?.let { docBtn ->
                    expect(docBtn.isHidden()).toBe(true)
                }
            } finally {
                win.close()
                win.dispose()
            }
        }

        val tabImpl = MacosTabNativeImpl(MacosViewHandle("Tab"), initialClosable = false)
        tabImpl.setTintImageToThemeNative(false)
        tabImpl.setClosableNative(true)
        expect(tabImpl.tintImageToThemeVal).toBe(false)
        expect(tabImpl.closableVal).toBe(true)
        tabImpl.dispose()

    }
}
