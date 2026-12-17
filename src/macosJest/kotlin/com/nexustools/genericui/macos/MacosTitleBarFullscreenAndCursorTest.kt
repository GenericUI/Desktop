@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.apple.AppleDataBridge
import com.nexustools.genericui.apple.AppleSvgCoreGraphicsRasterizer
import com.nexustools.genericui.apple.style.AppleBackdropFilterController
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.NumberField
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.form.Switch
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.StackConstraint
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.system.DesktopSystemTraySilhouetteTransformer
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.macos.impl.MacosInteractiveLabelField
import com.nexustools.genericui.macos.impl.MacosSwitchLabeledView
import com.nexustools.genericui.macos.impl.MacosTextNativeImpl
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.invoke
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.AppKit.NSAppearanceNameAqua
import platform.AppKit.NSAppearanceNameDarkAqua
import platform.AppKit.NSBitmapImageRep
import platform.AppKit.NSCursor
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeLeftMouseDown
import platform.AppKit.NSEventTypeLeftMouseDragged
import platform.AppKit.NSEventTypeMouseExited
import platform.AppKit.NSEventTypeMouseMoved
import platform.AppKit.NSFloatingWindowLevel
import platform.AppKit.NSImageRep
import platform.AppKit.NSNormalWindowLevel
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSPanel
import platform.AppKit.NSPopUpMenuWindowLevel
import platform.AppKit.NSScreen
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowAbove
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.AppKit.NSSlider
import platform.AppKit.NSSwitch
import platform.AppKit.NSTextField
import platform.AppKit.NSTrackingActiveAlways
import platform.AppKit.NSTrackingActiveInKeyWindow
import platform.AppKit.NSTrackingArea
import platform.AppKit.NSView
import platform.AppKit.NSVisualEffectView
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowCollectionBehaviorFullScreenAuxiliary
import platform.AppKit.NSWindowCollectionBehaviorFullScreenNone
import platform.AppKit.NSWindowCollectionBehaviorFullScreenPrimary
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowStyleMaskFullScreen
import platform.AppKit.NSWindowStyleMaskFullSizeContentView
import platform.AppKit.NSWindowStyleMaskTitled
import platform.AppKit.NSWindowZoomButton
import platform.AppKit.fittingSize
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextGetData
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectNull
import platform.Foundation.NSFileManager
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSNotification
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.NSUUID
import platform.darwin.NSObject
import platform.Foundation.NSUserDefaults
import platform.Foundation.writeToFile
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import platform.objc.class_getMethodImplementation
import platform.objc.object_getClass
import platform.objc.sel_registerName
import kotlin.math.abs
import kotlin.time.TimeSource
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
private inline fun withInteractiveMacosHost(crossinline block: (MacosNativeFactory) -> Unit) {
    val factory = MacosNativeFactory()
    val prevFactory = GenericUI.activeFactory
    val prevApp = Application.current
    val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
    val prevVisual = MacosNativeWindowHost.visualTestMode
    Application.current = null
    MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
    MacosNativeWindowHost.visualTestMode = true
    GenericUI.initialize(factory)
    try {
        runOnMainThreadSync {
            block(factory)
        }
    } finally {
        runOnMainThreadSync {
            MacosNativeWindowHost.closeAllVisualWindows()
            GenericUiThreading.flushAllQueues()
        }
        MacosNativeWindowHost.visualTestMode = prevVisual
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
        Application.current = prevApp
        GenericUI.activeFactory = prevFactory
    }
}
private fun pumpUntil(timeoutMs: Long = 2500L, predicate: () -> Boolean): Boolean {
    val mark = TimeSource.Monotonic.markNow()
    while (true) {
        if (predicate()) return true
        if (mark.elapsedNow().inWholeMilliseconds >= timeoutMs) return false
        MacosNativeWindowHost.pumpVisualWindowEvents(24L)
    }
}

@JestSuite
val macosTitleBarFullscreenAndCursorSuite: JestSuiteNode = jestSuite("MacosTitleBarFullscreenAndCursorTest") {

    it("undecoratedAlwaysOnTopAspectRatioToggleFullScreenEntersAndExitsWithoutCrash") {
        withInteractiveMacosHost { factory ->
                val window = Window(title = "Fullscreen Safety", initialSize = Size(960, 540)).apply {
                    setUndecorated(true)
                    setAlwaysOnTop(true)
                    setAspectRatio(16, 9)
                    setContent(Container())
                }
                window.show(factory)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                expect(hostWin.isUndecoratedHostWindow).toBe(true)
                expect(hostWin.level).toEqual(NSFloatingWindowLevel)
                expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                val initialRatio = hostWin.contentAspectRatio.useContents {
                    if (height > 0.0) width / height else 0.0
                }
                expect(abs(initialRatio - (16.0 / 9.0)) < 0.02).toBe(true)

                val initialSize = hostWin.frame.useContents { size.width to size.height }

                // Invoke real AppKit toggleFullScreen: on undecorated + alwaysOnTop + 16:9 window.
                hostWin.toggleFullScreen(null)

                expect(hostWin.isTransitioningFullscreen).toBe(true)
                expect(hostWin.level).toEqual(NSNormalWindowLevel)
                val clearedRatio = hostWin.contentAspectRatio.useContents { width to height }
                expect(kotlin.math.abs((clearedRatio.first) - (0.0)) <= (1e-6)).toBe(true)
                expect(kotlin.math.abs((clearedRatio.second) - (0.0)) <= (1e-6)).toBe(true)
                expect(hostWin.styleMask).toEqual(UNDECORATED_TRANSITION_STYLE_MASK)
                expect((hostWin.collectionBehavior and NSWindowCollectionBehaviorFullScreenPrimary) != 0UL).toBe(true)
                expect(hostWin.collectionBehavior and NSWindowCollectionBehaviorFullScreenAuxiliary).toEqual(0UL)
                expect(hostWin.collectionBehavior and NSWindowCollectionBehaviorFullScreenNone).toEqual(0UL)

                // Re-entrant call during active transition must safely no-op without crashing.
                hostWin.toggleFullScreen(null)
                expect(hostWin.isTransitioningFullscreen).toBe(true)

                expect(pumpUntil(timeoutMs = 2500L) { !hostWin.isTransitioningFullscreen }).toBe(true)

                if ((hostWin.styleMask and NSWindowStyleMaskFullScreen) != 0UL) {
                    expect(winImpl.isFullscreen()).toBe(true)
                    val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                    expect(rootView.isUndecoratedChrome).toBe(false)
                    expect(rootView.isWindowInFullscreen()).toBe(true)
                    val closeBtn = hostWin.standardWindowButton(platform.AppKit.NSWindowCloseButton)
                    val minBtn = hostWin.standardWindowButton(platform.AppKit.NSWindowMiniaturizeButton)
                    val zoomBtn = hostWin.standardWindowButton(platform.AppKit.NSWindowZoomButton)
                    if (closeBtn != null && minBtn != null && zoomBtn != null) {
                        expect(closeBtn.isHidden()).toBe(false)
                        expect(minBtn.isHidden()).toBe(false)
                        expect(zoomBtn.isHidden()).toBe(false)
                        expect(closeBtn.isEnabled()).toBe(true)
                        expect(minBtn.isEnabled()).toBe(false)
                        expect(zoomBtn.isEnabled()).toBe(true)
                    }
                    hostWin.toggleFullScreen(null)
                    expect(pumpUntil(timeoutMs = 2500L) {
                            !hostWin.isTransitioningFullscreen && (hostWin.styleMask and NSWindowStyleMaskFullScreen) == 0UL
                        }).toBe(true)
                    expect(winImpl.isFullscreen()).toBe(false)
                }

                // After exit (or clean transition rejection), windowed chrome, level, aspect ratio, and frame are restored.
                expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                expect(hostWin.level).toEqual(NSFloatingWindowLevel)
                val restoredRatio = hostWin.contentAspectRatio.useContents {
                    if (height > 0.0) width / height else 0.0
                }
                expect(abs(restoredRatio - (16.0 / 9.0)) < 0.02).toBe(true)
                val restoredSize = hostWin.frame.useContents { size.width to size.height }
                expect(abs(restoredSize.first - initialSize.first) <= 2.0 && abs(restoredSize.second - initialSize.second) <= 2.0).toBe(true)

                // Closing the window must mark isClosingWindow and guard any subsequent toggleFullScreen: call.
                window.close()
                expect(hostWin.isClosingWindow).toBe(true)
                hostWin.toggleFullScreen(null)
                expect(hostWin.isTransitioningFullscreen).toBe(false)
            }
    }


    it("undecoratedMaximizeRestoreTitleBarDoubleClickAndFocusNotificationsWork") {
        withInteractiveMacosHost { factory ->
                val defaults = NSUserDefaults.standardUserDefaults
                val hadPrevAction = defaults.objectForKey("AppleActionOnDoubleClick")
                try {
                    val titleBar = StyledContainer().apply {
                        setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                        setAttribute("data-titlebar-active", "true")
                        style.width = CssLength.percent(100f)
                        style.height = CssLength.px(32f)
                    }
                    val centerSlot = HStack().apply {
                        style.width = CssLength.percent(100f)
                        style.height = CssLength.px(32f)
                        addChild(Text("Double Click Bar"))
                    }
                    titleBar.addChild(centerSlot)
                    val root = Container().apply { addChild(titleBar) }

                    val focusEvents = mutableListOf<Boolean>()
                    val window = Window(title = "Undecorated Max", initialSize = Size(800, 450)).apply {
                        setUndecorated(true)
                        setAspectRatio(16, 9)
                        setOnWindowFocusChanged { focused -> focusEvents.add(focused) }
                        setContent(root)
                    }
                    window.show(factory)
                    MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                    val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                    val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                    val delegate = (hostWin.delegate as? MacosWindowDelegate).also { expect(it).toBeNotNull() }!!

                    val initFrameSize = hostWin.frame.useContents { size.width to size.height }
                    expect(kotlin.math.abs((initFrameSize.first) - (800.0)) <= (2.0)).toBe(true)
                    expect(kotlin.math.abs((initFrameSize.second) - (450.0)) <= (2.0)).toBe(true)

                    // Real maximize on undecorated window fits screen.visibleFrame and suspends 16:9 clamp.
                    hostWin.toggleMaximizeOrRestore()
                    expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isAnimatingMaximize && window.getWindowState() == WindowState.MAXIMIZED }).toBe(true)
                    expect(hostWin.isZoomed()).toBe(true)
                    expect(hostWin.isUndecoratedMaximized).toBe(true)
                    expect(window.getWindowState()).toEqual(WindowState.MAXIMIZED)
                    val aspectWhileMax = hostWin.contentAspectRatio.useContents { width to height }
                    expect(kotlin.math.abs((aspectWhileMax.first) - (0.0)) <= (1e-6)).toBe(true)
                    expect(kotlin.math.abs((aspectWhileMax.second) - (0.0)) <= (1e-6)).toBe(true)

                    val targetScreen = hostWin.screen ?: NSScreen.mainScreen ?: (NSScreen.screens.firstOrNull() as? NSScreen)
                    if (targetScreen != null) {
                        val vis = targetScreen.visibleFrame.useContents { size.width to size.height }
                        val maxSize = hostWin.frame.useContents { size.width to size.height }
                        expect(kotlin.math.abs((maxSize.first) - (vis.first)) <= (2.0)).toBe(true)
                        expect(kotlin.math.abs((maxSize.second) - (vis.second)) <= (2.0)).toBe(true)
                    }

                    // Real restore returns to preZoomFrame and restores 16:9 aspect ratio.
                    hostWin.toggleMaximizeOrRestore()
                    expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isAnimatingMaximize && window.getWindowState() == WindowState.NORMAL }).toBe(true)
                    expect(hostWin.isZoomed()).toBe(false)
                    expect(hostWin.isUndecoratedMaximized).toBe(false)
                    expect(window.getWindowState()).toEqual(WindowState.NORMAL)
                    val restoredSize = hostWin.frame.useContents { size.width to size.height }
                    expect(kotlin.math.abs((restoredSize.first) - (800.0)) <= (2.0)).toBe(true)
                    expect(kotlin.math.abs((restoredSize.second) - (450.0)) <= (2.0)).toBe(true)
                    val restoredAspect = hostWin.contentAspectRatio.useContents {
                        if (height > 0.0) width / height else 0.0
                    }
                    expect(abs(restoredAspect - (16.0 / 9.0)) < 0.02).toBe(true)

                    // Simulate double-click on centerSlot inside titlebar with AppleActionOnDoubleClick = "Maximize".
                    defaults.setObject("Maximize", forKey = "AppleActionOnDoubleClick")
                    val centerBounds = centerSlot.getBounds()
                    val clickX = (centerBounds.x + centerBounds.width * 0.5f)
                    val clickY = (centerBounds.y + centerBounds.height * 0.5f)
                    MacosNativeWindowHost.simulateMouseClick(clickX, clickY, button = 0, clickCount = 2)
                    expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isAnimatingMaximize && window.getWindowState() == WindowState.MAXIMIZED }).toBe(true)
                    expect(window.getWindowState()).toEqual(WindowState.MAXIMIZED)

                    MacosNativeWindowHost.simulateMouseClick(clickX, clickY, button = 0, clickCount = 2)
                    expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isAnimatingMaximize && window.getWindowState() == WindowState.NORMAL }).toBe(true)
                    expect(window.getWindowState()).toEqual(WindowState.NORMAL)

                    // AppleActionOnDoubleClick = "None" must no-op.
                    defaults.setObject("None", forKey = "AppleActionOnDoubleClick")
                    MacosNativeWindowHost.simulateMouseClick(clickX, clickY, button = 0, clickCount = 2)
                    expect(window.getWindowState()).toEqual(WindowState.NORMAL)

                    // AppleActionOnDoubleClick = "Minimize" must miniaturize.
                    defaults.setObject("Minimize", forKey = "AppleActionOnDoubleClick")
                    hostWin.handleTitleBarDoubleClick()
                    expect(pumpUntil(timeoutMs = 1500L) { hostWin.miniaturized }).toBe(true)
                    hostWin.deminiaturize(null)
                    pumpUntil(timeoutMs = 1500L) { !hostWin.miniaturized }
                    MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                    // Focus notifications from windowDidBecomeKey/Main & windowDidResignKey/Main deduplicate cleanly.
                    focusEvents.clear()
                    val notif = NSNotification(name = "TestFocus", `object` = hostWin, userInfo = null)
                    delegate.windowDidResignKey(notif)
                    delegate.windowDidResignMain(notif)
                    delegate.windowDidBecomeMain(notif)
                    delegate.windowDidBecomeKey(notif)
                    expect(focusEvents).toEqual(listOf(false, true))
                    expect(winImpl.getWindowState()).toEqual(WindowState.NORMAL)

                    window.close()
                } finally {
                    if (hadPrevAction != null) {
                        defaults.setObject(hadPrevAction, forKey = "AppleActionOnDoubleClick")
                    } else {
                        defaults.removeObjectForKey("AppleActionOnDoubleClick")
                    }
                }
            }
    }


    it("isWithinOverlayTitleBarNonControlAreaDistinguishesBarSlotsLabelsAndControls") {
        withInteractiveMacosHost { factory ->
                val closeBtn = StyledButton("×").apply {
                    setAttribute("data-window-control", "close")
                    style.width = CssLength.px(12f)
                    style.height = CssLength.px(12f)
                }
                val minBtn = StyledButton("–").apply {
                    setAttribute("data-window-control", "minimize")
                    style.width = CssLength.px(12f)
                    style.height = CssLength.px(12f)
                }
                val maxBtn = StyledButton("+").apply {
                    setAttribute("data-window-control", "maximize")
                    style.width = CssLength.px(12f)
                    style.height = CssLength.px(12f)
                }
                val controlsContainer = HStack(gapPx = 8).apply {
                    addChild(closeBtn)
                    addChild(minBtn)
                    addChild(maxBtn)
                }
                val accessoryBtn = Button("Action")
                val interactiveAccessory = StyledContainer().apply {
                    style.width = CssLength.px(20f)
                    style.height = CssLength.px(20f)
                    onClick = {}
                }
                val leadingSlot = HStack(gapPx = 8).apply {
                    addChild(controlsContainer)
                    addChild(interactiveAccessory)
                }
                val titleLabel = Text("Sample Video Title")
                val centerSlot = HStack().apply {
                    addChild(titleLabel)
                }
                val trailingSlot = HStack().apply {
                    addChild(accessoryBtn)
                }
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(32f)
                    addChild(leadingSlot)
                    addChild(centerSlot)
                    addChild(trailingSlot)
                }
                val window = Window(title = "Titlebar HitTest", initialSize = Size(640, 240)).apply {
                    setUndecorated(true)
                    setContent(Container().apply { addChild(titleBar) })
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val barView = ((titleBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val centerView = ((centerSlot.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val leadingView = ((leadingSlot.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val trailingView = ((trailingSlot.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val labelView = ((titleLabel.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosInteractiveLabelField).also { expect(it).toBeNotNull() }!!
                val closeView = ((closeBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val minView = ((minBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val maxView = ((maxBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val nativeBtnView = ((accessoryBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val interactiveAccView = ((interactiveAccessory.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

                expect(isWithinOverlayTitleBarNonControlArea(barView)).toBe(true)
                expect(isWithinOverlayTitleBarNonControlArea(centerView)).toBe(true)
                expect(isWithinOverlayTitleBarNonControlArea(leadingView)).toBe(true)
                expect(isWithinOverlayTitleBarNonControlArea(trailingView)).toBe(true)
                expect(isWithinOverlayTitleBarNonControlArea(labelView)).toBe(true)

                expect(barView.mouseDownCanMoveWindow()).toBe(true)
                expect(centerView.mouseDownCanMoveWindow()).toBe(true)
                expect(labelView.mouseDownCanMoveWindow()).toBe(true)

                expect(isWithinOverlayTitleBarNonControlArea(closeView)).toBe(false)
                expect(isWithinOverlayTitleBarNonControlArea(minView)).toBe(false)
                expect(isWithinOverlayTitleBarNonControlArea(maxView)).toBe(false)
                expect(isWithinOverlayTitleBarNonControlArea(nativeBtnView)).toBe(false)
                expect(isWithinOverlayTitleBarNonControlArea(interactiveAccView)).toBe(false)

                // Deactivating titlebar disables dragging across bar, slots, and titleLabel.
                titleBar.setAttribute("data-titlebar-active", "false")
                expect(isWithinOverlayTitleBarNonControlArea(barView)).toBe(false)
                expect(isWithinOverlayTitleBarNonControlArea(centerView)).toBe(false)
                expect(isWithinOverlayTitleBarNonControlArea(labelView)).toBe(false)
                expect(centerView.mouseDownCanMoveWindow()).toBe(false)

                window.close()
            }
    }


    it("compactStyledButtonHonorsExplicitDimensionsAndDrawsTrafficLightGlyphsWithoutClipping") {
        withInteractiveMacosHost { factory ->
                val closeBtn = StyledButton("×").apply {
                    style.width = CssLength.px(12f)
                    style.height = CssLength.px(12f)
                    style.padding = CssEdgeLengths.px(0f)
                    style.borderWidth = com.nexustools.genericui.style.css.CssEdgeLengths.all(CssLength.px(1f))
                    style.borderRadius = com.nexustools.genericui.style.css.CssCornerRadii.px(6f)
                    style.fontSize = CssLength.px(9f)
                    style.backgroundColor = RgbaColor(255, 95, 87, 255)
                    style.borderColor = RgbaColor(224, 68, 62, 255)
                    style.color = RgbaColor(77, 0, 0, 230)
                }
                val window = Window(title = "Compact Button", initialSize = Size(200, 120)).apply {
                    setContent(Container().apply { addChild(closeBtn) })
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val btnImpl = closeBtn.ensureNativeImpl() as MacosStyledButtonNativeImpl
                expect(btnImpl.measureIntrinsicSize(null, null)).toEqual(Size(12, 12))
                val bounds = closeBtn.getBounds()
                expect(bounds.width).toEqual(12)
                expect(bounds.height).toEqual(12)

                val screenshot = MacosNativeWindowHost.captureWindowScreenshot(
                    window.ensureNativeImpl() as MacosWindowNativeImpl,
                    200,
                    120
                )
                expect(screenshot).toBeNotNull(); if (screenshot == null) throw AssertionError("Expected screenshot to be non-null")
                // Verify dark glyph pixels were drawn centered inside the 12x12 coral circle (not clipped to zero).
                var darkGlyphPixels = 0
                for (py in 3..8) {
                    for (px in 3..8) {
                        val off = (py * screenshot.width + px) * 4
                        val r = screenshot.bytes[off].toInt() and 0xFF
                        val g = screenshot.bytes[off + 1].toInt() and 0xFF
                        if (r < 190 && g < 60) {
                            darkGlyphPixels++
                        }
                    }
                }
                expect(darkGlyphPixels > 0).toBe(true)

                window.close()
            }
    }


    it("liveVisualEffectViewUsesLightweightMaterialAndRespectsThemeAppearance") {
        withInteractiveMacosHost { factory ->
                val blurFilter = CssFilter(blur = CssLength.px(18f))
                expect(AppleBackdropFilterController.requiresFullFilterPipeline(blurFilter)).toBe(false)

                val regularBlurred = StyledContainer().apply {
                    style.width = CssLength.px(240f)
                    style.height = CssLength.px(44f)
                    style.backdropFilter = blurFilter
                }
                val titleBarBlurred = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    style.width = CssLength.px(240f)
                    style.height = CssLength.px(32f)
                    style.backgroundColor = RgbaColor(20, 20, 24, 94)
                    style.backdropFilter = blurFilter
                }
                val root = Container().apply {
                    addChild(titleBarBlurred)
                    addChild(regularBlurred)
                }
                val window = Window(title = "Vibrancy Blur", initialSize = Size(320, 180)).apply {
                    setContent(root)
                }
                window.show(factory)
                MacosNativeWindowHost.syncThemeAppearance(ThemeMode.DARK)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val regView = ((regularBlurred.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
                val barView = ((titleBarBlurred.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!

                expect(regView.subviews.none { it is NSVisualEffectView }).toBe(true)
                expect(barView.subviews.none { it is NSVisualEffectView }).toBe(true)
                expect(regView.surfaceSupport.backdropUnderlayView).toBeNotNull()
                expect(barView.surfaceSupport.backdropUnderlayView).toBeNotNull()
                expect(regView.surfaceSupport.tintOverlayView).toBeNotNull()
                expect(barView.surfaceSupport.tintOverlayView).toBeNotNull()

                MacosNativeWindowHost.syncThemeAppearance(ThemeMode.LIGHT)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                expect(regView.surfaceSupport.backdropUnderlayView).toBeNotNull()
                expect(barView.surfaceSupport.backdropUnderlayView).toBeNotNull()

                window.close()
            }
    }


    it("hoveringPointerButtonInUndecoratedWindowHasZeroCursorFlicker") {
        withInteractiveMacosHost { factory ->
                val ptrBtn = StyledButton("Play").apply {
                    style.width = CssLength.px(100f)
                    style.height = CssLength.px(36f)
                    style.cursor = CssCursor.POINTER
                    onClick = {}
                }
                val innerContainer = StyledContainer().apply {
                    style.padding = CssEdgeLengths.px(40f)
                    addChild(ptrBtn)
                }
                val outerContainer = Container().apply {
                    style.padding = CssEdgeLengths.px(20f)
                    addChild(innerContainer)
                }
                val window = Window(title = "Zero Cursor Flicker", initialSize = Size(480, 320)).apply {
                    setUndecorated(true)
                    setContent(outerContainer)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                expect(rootView.isUndecoratedChrome).toBe(true)

                val outerView = ((outerContainer.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosContainerView).also { expect(it).toBeNotNull() }!!
                val innerView = ((innerContainer.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
                val btnView = ((ptrBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledButtonControl).also { expect(it).toBeNotNull() }!!

                val btnCenter = btnView.bounds.useContents {
                    rootView.convertPoint(
                        NSMakePoint(origin.x + size.width * 0.5, origin.y + size.height * 0.5),
                        fromView = btnView
                    )
                }
                val (bx, by) = btnCenter.useContents { x to y }
                expect(rootView.hitTestClientPoint(bx, by)).toEqual(btnView)

                // 1. Background area resolves arrowCursor.
                val bgCursor = rootView.updateEffectiveCursorForClientPoint(200.0, 220.0)
                expect(bgCursor).toEqual(NSCursor.arrowCursor)
                expect(rootView.lastAppliedCursor).toEqual(NSCursor.arrowCursor)

                // 2. Moving onto pointer button resolves pointingHandCursor.
                MacosNativeWindowHost.simulateMouseMove(bx.toFloat(), by.toFloat())
                expect(rootView.lastAppliedCursor).toEqual(NSCursor.pointingHandCursor)

                // 3. Firing mouseMoved: on rootView and cursorUpdate: on ALL ancestor containers must NOT clobber pointingHandCursor!
                val winLoc = rootView.convertClientPointToWindow(bx, by)
                val moveEv = (NSEvent.mouseEventWithType(
                        type = NSEventTypeMouseMoved,
                        location = winLoc,
                        modifierFlags = 0uL,
                        timestamp = 0.0,
                        windowNumber = rootView.window?.windowNumber ?: 0L,
                        context = null,
                        eventNumber = 0L,
                        clickCount = 0L,
                        pressure = 0f
                    )).also { expect(it).toBeNotNull() }!!
                repeat(5) {
                    rootView.mouseMoved(moveEv)
                    expect(rootView.lastAppliedCursor).toEqual(NSCursor.pointingHandCursor)
                    outerView.cursorUpdate(moveEv)
                    expect(rootView.lastAppliedCursor).toEqual(NSCursor.pointingHandCursor)
                    innerView.cursorUpdate(moveEv)
                    expect(rootView.lastAppliedCursor).toEqual(NSCursor.pointingHandCursor)
                    outerView.mouseEntered(moveEv)
                    expect(rootView.lastAppliedCursor).toEqual(NSCursor.pointingHandCursor)
                    innerView.mouseExited(moveEv)
                    expect(rootView.lastAppliedCursor).toEqual(NSCursor.pointingHandCursor)
                }

                // 4. Left resize border resolves resize cursor, and moving back to plain background restores arrowCursor.
                val leftBorderCursor = rootView.updateEffectiveCursorForClientPoint(2.0, 160.0)
                expect(leftBorderCursor).not.toEqual(NSCursor.arrowCursor)
                expect(leftBorderCursor).toEqual(MacosNativeWindowHost.resolveCursorForResizeEdge(MacosNativeWindowHost.UndecoratedResizeEdge.W).second)

                MacosNativeWindowHost.simulateMouseMove(220f, 240f)
                expect(rootView.lastAppliedCursor).toEqual(NSCursor.arrowCursor)

                window.close()
            }
    }


    it("resolveCursorNoneReturnsCachedTransparentHiddenCursor") {
        runOnMainThreadSync {
                val first = MacosCursorTranslator.resolveCursor("none")
                val second = MacosCursorTranslator.resolveCursor("  NONE ")
                expect(first.first).toEqual("none")
                expect(second.first).toEqual("none")
                expect(!MacosCursorTranslator.isSameCursor(first.second, NSCursor.arrowCursor)).toBe(true)
                expect(MacosCursorTranslator.isHiddenCursor(first.second)).toBe(true)
                expect(MacosCursorTranslator.isSameCursor(first.second, second.second)).toBe(true)
                expect(MacosCursorTranslator.isHiddenCursor(NSCursor.arrowCursor)).toBe(false)
                expect(MacosCursorTranslator.isHiddenCursor(null)).toBe(false)
            }
    }


    it("stationaryPointerUpdatesToHiddenAndRestoresImmediatelyWithoutMouseMove") {
        withInteractiveMacosHost { factory ->
                val css = CssStyleSheet.parse(
                    """
                    .stage-target {
                        width: 100%;
                        height: 100%;
                    }
                    .stage-target.cursor-hidden {
                        cursor: none;
                    }
                    .hud-overlay {
                        width: 100%;
                        height: 100%;
                        cursor: default;
                    }
                    .hud-overlay.overlay-hidden {
                        pointer-events: none;
                    }
                    .pointer-child {
                        width: 120px;
                        height: 40px;
                        cursor: pointer;
                    }
                    """.trimIndent()
                )
                val stageTarget = StyledContainer().apply {
                    addClass("stage-target")
                }
                val overlay = StyledContainer().apply {
                    addClass("hud-overlay")
                }
                val pointerBtn = StyledButton("Play").apply {
                    addClass("pointer-child")
                    onClick = {}
                }
                val rootLayer = LayeredContainer().apply {
                    addFillLayer(stageTarget, zIndex = 0)
                    addFillLayer(overlay, zIndex = 10)
                    addLayer(pointerBtn, LayerConstraint.float(offsetXPx = 20, offsetYPx = 20, zIndex = 5))
                }
                val window = Window(title = "Stationary Cursor Hide", initialSize = Size(480, 320)).apply {
                    setContent(rootLayer)
                }
                window.show(factory)
                rootLayer.applyStyleSheet(css)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                hostWin.forceActiveKeyAppearanceForCapture = true
                val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                // 1. Move mouse once to the center of the window (over visible overlay -> arrowCursor).
                MacosNativeWindowHost.simulateMouseMove(240f, 160f)
                expect(rootView.lastAppliedCursor).toEqual(NSCursor.arrowCursor)
                expect(NSCursor.currentCursor).toEqual(NSCursor.arrowCursor)

                // 2. Hide overlay (pointer-events: none) and apply cursor: none class to stage WITHOUT moving the mouse.
                overlay.addClass("overlay-hidden")
                stageTarget.addClass("cursor-hidden")
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                expect(MacosCursorTranslator.isHiddenCursor(rootView.lastAppliedCursor)).toBe(true)
                expect(MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)).toBe(true)

                // 3. Show overlay / remove cursor-hidden class WITHOUT another mouse move -> cursor restores immediately.
                overlay.removeClass("overlay-hidden")
                stageTarget.removeClass("cursor-hidden")
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                expect(rootView.lastAppliedCursor).toEqual(NSCursor.arrowCursor)
                expect(NSCursor.currentCursor).toEqual(NSCursor.arrowCursor)

                // 4. Stationary pointer over a pointer child when overlay toggles pointer-events: none vs cursor: none.
                val btnView = ((pointerBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val btnCenter = btnView.bounds.useContents {
                    rootView.convertPoint(
                        NSMakePoint(origin.x + size.width * 0.5, origin.y + size.height * 0.5),
                        fromView = btnView
                    )
                }
                val (bx, by) = btnCenter.useContents { x to y }
                overlay.addClass("overlay-hidden")
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(16L)

                MacosNativeWindowHost.simulateMouseMove(bx.toFloat(), by.toFloat())
                expect(rootView.lastAppliedCursor).toEqual(NSCursor.pointingHandCursor)
                expect(NSCursor.currentCursor).toEqual(NSCursor.pointingHandCursor)

                // Cover pointerBtn with overlay set to cursor: none WITHOUT moving the mouse.
                overlay.removeClass("overlay-hidden")
                overlay.style.cursor = CssCursor.NONE
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                expect(MacosCursorTranslator.isHiddenCursor(rootView.lastAppliedCursor)).toBe(true)
                expect(MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)).toBe(true)

                // Make overlay pass-through again WITHOUT moving the mouse -> pointingHandCursor restores immediately.
                overlay.style.cursor = null
                overlay.addClass("overlay-hidden")
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                expect(rootView.lastAppliedCursor).toEqual(NSCursor.pointingHandCursor)
                expect(NSCursor.currentCursor).toEqual(NSCursor.pointingHandCursor)

                // 5. Window resigning key restores arrowCursor if cursor was hidden.
                overlay.removeClass("overlay-hidden")
                overlay.style.cursor = CssCursor.NONE
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)).toBe(true)

                hostWin.forceActiveKeyAppearanceForCapture = false
                val delegate = (hostWin.delegate as? MacosWindowDelegate).also { expect(it).toBeNotNull() }!!
                delegate.windowDidResignKey(NSNotification(name = "TestResignKey", `object` = hostWin, userInfo = null))
                expect(rootView.lastAppliedCursor).toBeNull()
                expect(NSCursor.currentCursor).toEqual(NSCursor.arrowCursor)

                window.close()
            }
    }


    it("seekBarInitialZOrderSubviewsLayersAndRenderedPixelsMatchProgressColorWithoutHover") {
        withInteractiveMacosHost { factory ->
                val css = CssStyleSheet.parse(
                    """
                    .seek-bar {
                        position: relative;
                        width: 300px;
                        height: 24px;
                    }
                    .styled-slider-track {
                        position: absolute;
                        left: 0px;
                        top: 8px;
                        width: 100%;
                        height: 8px;
                        background-color: rgb(45, 45, 55);
                        z-index: 1;
                    }
                    .seek-bar-preload {
                        position: absolute;
                        left: 0px;
                        top: 8px;
                        height: 8px;
                        background-color: rgb(110, 110, 130);
                        pointer-events: none;
                        z-index: 2;
                    }
                    .styled-slider-progress {
                        position: absolute;
                        left: 0px;
                        top: 8px;
                        height: 8px;
                        background-color: rgb(235, 30, 30);
                        pointer-events: none;
                        z-index: 3;
                    }
                    .styled-slider-knob {
                        position: absolute;
                        top: 5px;
                        width: 14px;
                        height: 14px;
                        background-color: rgb(255, 255, 255);
                        z-index: 4;
                    }
                    """.trimIndent()
                )
                class TestSeekBarComposite : StyledSlider(min = 0.0, max = 100.0, value = 0.0, step = 1.0) {
                    val preloadSeg: StyledComponent = StyledComponent(classPrefix = "seek-bar-preload").apply {
                        addClass("seek-bar-preload")
                    }
                    init {
                        addClass("seek-bar")
                        addCompositeChild(preloadSeg)
                    }
                    fun trackPart(): StyledButton = trackButton
                    fun progressPart(): StyledComponent = progressSegment
                    fun knobPart(): StyledButton = knobButton
                }

                val seekBar = TestSeekBarComposite().apply {
                    preloadSeg.style.width = CssLength.percent(80f)
                }
                val overlayContainer = StyledContainer().apply {
                    isVisible = false
                    style.width = CssLength.px(360f)
                    style.height = CssLength.px(80f)
                    addChild(seekBar)
                }
                val window = Window(title = "SeekBar Z-Order", initialSize = Size(360, 80)).apply {
                    setContent(overlayContainer)
                }
                window.show(factory)
                overlayContainer.applyStyleSheet(css)
                seekBar.value = 50.0
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)

                // Show WITHOUT hovering.
                overlayContainer.isVisible = true
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val sliderView = ((seekBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
                val trackView = ((seekBar.trackPart().ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val preloadView = ((seekBar.preloadSeg.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val progressView = ((seekBar.progressPart().ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val knobView = ((seekBar.knobPart().ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

                val subs = sliderView.subviews.filterIsInstance<NSView>()
                val idxTrack = subs.indexOfFirst { it === trackView }
                val idxPreload = subs.indexOfFirst { it === preloadView }
                val idxProgress = subs.indexOfFirst { it === progressView }
                val idxKnob = subs.indexOfFirst { it === knobView }
                expect(idxTrack >= 0 && idxPreload >= 0 && idxProgress >= 0 && idxKnob >= 0).toBe(true)
                expect(idxTrack < idxPreload && idxPreload < idxProgress && idxProgress < idxKnob).toBe(true)

                val zTrack = trackView.layer?.zPosition ?: -999.0
                val zPreload = preloadView.layer?.zPosition ?: -999.0
                val zProgress = progressView.layer?.zPosition ?: -999.0
                val zKnob = knobView.layer?.zPosition ?: -999.0
                expect(zTrack < zPreload && zPreload < zProgress && zProgress < zKnob).toBe(true)

                val shot = (MacosNativeWindowHost.captureWindowScreenshot(
                        window.ensureNativeImpl() as MacosWindowNativeImpl,
                        360,
                        80
                    )).also { expect(it).toBeNotNull() }!!
                val playedX = 75
                val playedY = 12
                val off = (playedY * shot.width + playedX) * 4
                val r = shot.bytes[off].toInt() and 0xFF
                val g = shot.bytes[off + 1].toInt() and 0xFF
                val b = shot.bytes[off + 2].toInt() and 0xFF
                expect(r >= 200 && g <= 55 && b <= 55).toBe(true)

                window.close()
            }
    }


    it("pointerDragManagerLocksCursorAcrossUndecoratedResizeEdgesAndCorners") {
        withInteractiveMacosHost { factory ->
                val dragTarget = StyledContainer().apply {
                    style.width = CssLength.px(200f)
                    style.height = CssLength.px(80f)
                }
                val window = Window(title = "Unified Cursor Lock", initialSize = Size(480, 320)).apply {
                    setUndecorated(true)
                    setContent(Container().apply { addChild(dragTarget) })
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                expect(rootView.isUndecoratedChrome).toBe(true)

                fun sendMoveAndCursorUpdate(clientX: Double, clientY: Double) {
                    val ev = (NSEvent.mouseEventWithType(
                            type = NSEventTypeMouseMoved,
                            location = rootView.convertClientPointToWindow(clientX, clientY),
                            modifierFlags = 0uL,
                            timestamp = 1.0,
                            windowNumber = hostWin.windowNumber,
                            context = null,
                            eventNumber = 0L,
                            clickCount = 0L,
                            pressure = 0f
                        )).also { expect(it).toBeNotNull() }!!
                    rootView.mouseMoved(ev)
                    rootView.cursorUpdate(ev)
                }

                // 1. Window move drag locks cursor to DEFAULT across undecorated 8px edge and corner.
                val moveDrag = PointerDragManager.startWindowMoveDrag(lockedCursor = CssCursor.DEFAULT)
                try {
                    expect(NSCursor.currentCursor).toEqual(NSCursor.arrowCursor)
                    sendMoveAndCursorUpdate(2.0, 160.0)
                    expect(NSCursor.currentCursor).toEqual(NSCursor.arrowCursor)
                    sendMoveAndCursorUpdate(2.0, 2.0)
                    expect(NSCursor.currentCursor).toEqual(NSCursor.arrowCursor)
                } finally {
                    moveDrag.dispose()
                }
                sendMoveAndCursorUpdate(2.0, 160.0)
                expect(NSCursor.currentCursor).toEqual(MacosNativeWindowHost.resolveCursorForResizeEdge(MacosNativeWindowHost.UndecoratedResizeEdge.W).second)

                // 2. Component drag locks cursor to EW_RESIZE across edge, corner, and interior until pointerUp.
                PointerDragManager.startDrag(
                    target = dragTarget,
                    lockedCursor = CssCursor.EW_RESIZE,
                    onDragMove = {},
                    onDragEnd = { _, _ -> }
                )
                try {
                    expect(NSCursor.currentCursor).toEqual(NSCursor.resizeLeftRightCursor)
                    sendMoveAndCursorUpdate(2.0, 160.0)
                    expect(NSCursor.currentCursor).toEqual(NSCursor.resizeLeftRightCursor)
                    sendMoveAndCursorUpdate(2.0, 2.0)
                    expect(NSCursor.currentCursor).toEqual(NSCursor.resizeLeftRightCursor)
                    sendMoveAndCursorUpdate(240.0, 160.0)
                    expect(NSCursor.currentCursor).toEqual(NSCursor.resizeLeftRightCursor)
                } finally {
                    PointerDragManager.notifyGlobalPointerUp()
                }
                sendMoveAndCursorUpdate(2.0, 160.0)
                expect(NSCursor.currentCursor).toEqual(MacosNativeWindowHost.resolveCursorForResizeEdge(MacosNativeWindowHost.UndecoratedResizeEdge.W).second)

                window.close()
            }
    }


    it("undecoratedOverlayTitleBarUsesBorderlessWindowedMaskAndZoomsWithoutAspectClamp") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-native-titlebar-controls", "false")
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    setAttribute("data-titlebar-title", "Overlay Bar")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(32f)
                }
                val overlayRoot = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    addChild(titleBar)
                }
                val window = Window(title = "Overlay Bar", initialSize = Size(800, 450)).apply {
                    setUndecorated(true)
                    setAspectRatio(16, 9)
                    setContent(overlayRoot)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val caps = winImpl.getTitleCapabilities()
                expect(caps.usesNativeClientTitleBarControls).toBe(false)
                expect(caps.prefersTranslucentCustomTitleBarBackdrop).toBe(true)
                expect(caps.supportsCustomTitleBar).toBe(true)

                val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                expect(hostWin.isUndecoratedHostWindow).toBe(true)
                expect(rootView.isUndecoratedChrome).toBe(true)
                expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                expect((hostWin.styleMask and NSWindowStyleMaskTitled) == 0UL).toBe(true)
                expect((hostWin.collectionBehavior and NSWindowCollectionBehaviorFullScreenPrimary) != 0UL).toBe(true)
                expect(hostWin.usesSquareWindowCorners).toBe(true)
                expect(hostWin.contentView?.layer?.cornerRadius).toBe(0.0)

                val closeBtn = hostWin.standardWindowButton(NSWindowCloseButton)
                val minBtn = hostWin.standardWindowButton(NSWindowMiniaturizeButton)
                val zoomBtn = hostWin.standardWindowButton(NSWindowZoomButton)
                closeBtn?.let { expect(it.isHidden()).toBe(true) }
                minBtn?.let { expect(it.isHidden()).toBe(true) }
                zoomBtn?.let { expect(it.isHidden()).toBe(true) }

                // Borderless performZoom clears 16:9 aspect ratio to maximize across visibleFrame and restores on unzoom.
                hostWin.performZoom(null)
                expect(pumpUntil(timeoutMs = 1500L) { hostWin.isZoomed() && window.getWindowState() == WindowState.MAXIMIZED }).toBe(true)
                val zoomedAspect = hostWin.contentAspectRatio.useContents { width to height }
                expect(kotlin.math.abs((zoomedAspect.first) - (0.0)) <= (1e-6)).toBe(true)
                expect(kotlin.math.abs((zoomedAspect.second) - (0.0)) <= (1e-6)).toBe(true)
                val targetScreen = hostWin.screen ?: NSScreen.mainScreen ?: (NSScreen.screens.firstOrNull() as? NSScreen)
                if (targetScreen != null) {
                    val vis = targetScreen.visibleFrame.useContents { size.width to size.height }
                    val maxSize = hostWin.frame.useContents { size.width to size.height }
                    expect(kotlin.math.abs((maxSize.first) - (vis.first)) <= (4.0)).toBe(true)
                    expect(kotlin.math.abs((maxSize.second) - (vis.second)) <= (4.0)).toBe(true)
                }

                hostWin.performZoom(null)
                expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isZoomed() && window.getWindowState() == WindowState.NORMAL }).toBe(true)
                val restoredAspect = hostWin.contentAspectRatio.useContents {
                    if (height > 0.0) width / height else 0.0
                }
                expect(abs(restoredAspect - (16.0 / 9.0)) < 0.02).toBe(true)

                window.close()
            }
    }


    it("schemaSettingsFormSliderExpandsInHStackAndSwitchAnchorsLeftInVStack") {
        withInteractiveMacosHost { factory ->
                val slider = Slider(value = 50.0, min = 0.0, max = 100.0, step = 1.0)
                val numField = NumberField(numericValue = 250.0).apply {
                    style.width = CssLength.px(110f)
                }
                val unitLabel = Label("ms")
                val row = HStack(gapPx = 8).apply {
                    addChild(slider, weight = 1f)
                    addChild(numField)
                    addChild(unitLabel)
                }
                val toggle = Switch(label = "", checked = true).apply {
                    style.alignSelf = AlignSelf.START
                }
                val form = VStack(gapPx = 12).apply {
                    style.width = CssLength.percent(100f)
                    addChild(row)
                    addChild(toggle, StackConstraint(alignSelf = AlignSelf.START, fillCrossAxis = false))
                }
                val window = Window(title = "Schema Settings Form", initialSize = Size(480, 240)).apply {
                    setContent(form)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val sliderBounds = slider.getBounds()
                expect(sliderBounds.width >= 200).toBe(true)
                val nsSlider = ((slider.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? NSSlider).also { expect(it).toBeNotNull() }!!
                val nsSliderWidth = nsSlider.frame.useContents { size.width }
                expect(nsSliderWidth >= 200.0).toBe(true)

                val toggleView = ((toggle.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val nsSwitch = (toggleView as? NSSwitch) ?: (toggleView as? MacosSwitchLabeledView)?.switchControl
                expect(nsSwitch).toBeNotNull(); if (nsSwitch == null) throw AssertionError("Expected nsSwitch to be non-null")
                val naturalFitW = nsSwitch.fittingSize().useContents { width }
                nsSwitch.frame.useContents {
                    expect(origin.x <= 4.0).toBe(true)
                    expect(size.width <= naturalFitW + 12.0 && size.width < 80.0).toBe(true)
                }

                window.close()
            }
    }


    it("systemTrayIconSvgSilhouetteProducesAntialiased1xAnd2xRetinaReps") {
        runOnMainThreadSync {
                val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
                MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
                val svgMarkup = """
                    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
                      <circle cx="12" cy="12" r="9" fill="#2288ff"/>
                    </svg>
                """.trimIndent()
                val tempSvgPath = "${NSTemporaryDirectory().trimEnd('/')}/tray_retina_${NSUUID().UUIDString}.svg"
                val svgBytes = svgMarkup.encodeToByteArray()
                expect(AppleDataBridge.byteArrayToNSData(svgBytes).writeToFile(tempSvgPath, atomically = true)).toBe(true)

                val supersampled = (AppleSvgCoreGraphicsRasterizer.rasterize(
                        svgBytes,
                        ImageDecodeOptions(targetWidth = 144, targetHeight = 144, antialiasing = true)
                    )).also { expect(it).toBeNotNull() }!!
                val silhouette = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(supersampled)
                val buf1x = DesktopSystemTraySilhouetteTransformer.downsampleAreaBox(silhouette, 18, 18)
                val buf2x = DesktopSystemTraySilhouetteTransformer.downsampleAreaBox(silhouette, 36, 36)

                fun countIntermediateAlphaBytes(bytes: ByteArray): Int {
                    var count = 0
                    var i = 3
                    while (i < bytes.size) {
                        val a = bytes[i].toInt() and 0xFF
                        if (a in 1..254) count++
                        i += 4
                    }
                    return count
                }
                expect(countIntermediateAlphaBytes(buf1x.bytes) > 0).toBe(true)
                expect(countIntermediateAlphaBytes(buf2x.bytes) > 0).toBe(true)

                val tray = MacosSystemTrayNativeImpl()
                try {
                    tray.setIcon(tempSvgPath)
                    tray.syncNativeStatusItem()
                    val statusItem = (tray.currentStatusItemForTesting).also { expect(it).toBeNotNull() }!!
                    val trayImg = (statusItem.button?.image).also { expect(it).toBeNotNull() }!!
                    expect(trayImg.isTemplate()).toBe(true)
                    trayImg.size.useContents {
                        expect(kotlin.math.abs((width) - (18.0)) <= (0.1)).toBe(true)
                        expect(kotlin.math.abs((height) - (18.0)) <= (0.1)).toBe(true)
                    }

                    val bitmapReps = trayImg.representations.mapNotNull { it as? NSBitmapImageRep }
                    val rep1x = (bitmapReps.firstOrNull { it.pixelsWide == 18L && it.pixelsHigh == 18L }).also { expect(it).toBeNotNull() }!!
                    val rep2x = (bitmapReps.firstOrNull { it.pixelsWide == 36L && it.pixelsHigh == 36L }).also { expect(it).toBeNotNull() }!!

                    fun hasIntermediateAlpha(rep: NSBitmapImageRep): Boolean {
                        for (y in 0 until rep.pixelsHigh.toInt()) {
                            for (x in 0 until rep.pixelsWide.toInt()) {
                                val a = rep.colorAtX(x.toLong(), y.toLong())?.alphaComponent ?: 0.0
                                if (a > 0.01 && a < 0.99) return true
                            }
                        }
                        return false
                    }
                    expect(hasIntermediateAlpha(rep1x)).toBe(true)
                    expect(hasIntermediateAlpha(rep2x)).toBe(true)
                } finally {
                    tray.dispose()
                    NSFileManager.defaultManager.removeItemAtPath(tempSvgPath, error = null)
                    MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
                }
            }
    }

    it("rasterizes stroke-only svg with fill=\"none\" without filling interior") {
        val svgMarkup = """
            <svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24" fill="none">
              <rect x="3" y="3" width="18" height="18" stroke="currentColor" stroke-width="2"/>
            </svg>
        """.trimIndent()
        val buf = AppleSvgCoreGraphicsRasterizer.rasterize(
            svgMarkup.encodeToByteArray(),
            ImageDecodeOptions(targetWidth = 24, targetHeight = 24, antialiasing = true)
        ).also { expect(it).toBeNotNull() }!!
        fun alphaAt(x: Int, y: Int): Int =
            buf.bytes[((y * buf.width + x) * 4) + 3].toInt() and 0xFF
        expect(buf.width).toEqual(24)
        expect(buf.height).toEqual(24)
        expect(alphaAt(3, 3) > 0).toBe(true)
        expect(alphaAt(3, 12) > 0).toBe(true)
        expect(alphaAt(12, 12)).toEqual(0)
    }


    it("unfocusedWindowTrackingUsesActiveAlwaysAcceptsFirstMouseAndRetainsLeftMouseDownForSystemMove") {
        withInteractiveMacosHost { factory ->
                val interactiveChild = StyledContainer().apply {
                    style.width = CssLength.px(120f)
                    style.height = CssLength.px(60f)
                }
                val plainChild = Container().apply {
                    style.width = CssLength.px(120f)
                    style.height = CssLength.px(40f)
                }
                val leafComp = StyledComponent().apply {
                    style.width = CssLength.px(80f)
                    style.height = CssLength.px(32f)
                }
                val btn = StyledButton("PiP").apply {
                    style.width = CssLength.px(64f)
                    style.height = CssLength.px(28f)
                    onClick = {}
                }
                val rootContainer = Container().apply {
                    addChild(interactiveChild)
                    addChild(plainChild)
                    addChild(leafComp)
                    addChild(btn)
                }
                val window = Window(title = "Unfocused Tracking & Drag", initialSize = Size(420, 260)).apply {
                    setUndecorated(true)
                    setContent(rootContainer)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val winHandle = winImpl.nativeWidget as MacosViewHandle
                val nsWin = (winHandle.nsWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (winHandle.nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                val containerView = ((plainChild.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosContainerView).also { expect(it).toBeNotNull() }!!
                val styledContainerView = ((interactiveChild.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
                val styledCompView = ((leafComp.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledComponentView).also { expect(it).toBeNotNull() }!!
                val buttonView = ((btn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledButtonControl).also { expect(it).toBeNotNull() }!!
                val surfaceView = MacosInteractiveSurfaceView(winHandle)
                val titleBarView = MacosTitleBarView(null)

                // 1. All views accept first mouse so unfocused clicks/drags pass through immediately.
                expect(rootView.acceptsFirstMouse(null)).toBe(true)
                expect(containerView.acceptsFirstMouse(null)).toBe(true)
                expect(styledContainerView.acceptsFirstMouse(null)).toBe(true)
                expect(styledCompView.acceptsFirstMouse(null)).toBe(true)
                expect(buttonView.acceptsFirstMouse(null)).toBe(true)
                expect(surfaceView.acceptsFirstMouse(null)).toBe(true)
                expect(titleBarView.acceptsFirstMouse(null)).toBe(true)

                // 2. Tracking areas use NSTrackingActiveAlways (not NSTrackingActiveInKeyWindow) so unfocused hover wakes overlays.
                for (trackedView in listOf(containerView, styledContainerView, styledCompView, buttonView)) {
                    trackedView.updateTrackingAreas()
                    val areas = trackedView.trackingAreas.mapNotNull { it as? NSTrackingArea }
                    expect(areas.isNotEmpty()).toBe(true)
                    expect(areas.any { (it.options and NSTrackingActiveAlways) != 0uL }).toBe(true)
                    expect(areas.any { (it.options and NSTrackingActiveInKeyWindow) != 0uL }).toBe(false)
                }

                // 3. startSystemMove event resolver falls back to recorded leftMouseDown when currentEvent is drag or null.
                val downEv = (NSEvent.mouseEventWithType(
                        type = NSEventTypeLeftMouseDown,
                        location = NSMakePoint(40.0, 40.0),
                        modifierFlags = 0uL,
                        timestamp = 1.0,
                        windowNumber = nsWin.windowNumber,
                        context = null,
                        eventNumber = 10L,
                        clickCount = 1L,
                        pressure = 1f
                    )).also { expect(it).toBeNotNull() }!!
                val dragEv = (NSEvent.mouseEventWithType(
                        type = NSEventTypeLeftMouseDragged,
                        location = NSMakePoint(56.0, 44.0),
                        modifierFlags = 0uL,
                        timestamp = 1.1,
                        windowNumber = nsWin.windowNumber,
                        context = null,
                        eventNumber = 11L,
                        clickCount = 1L,
                        pressure = 1f
                    )).also { expect(it).toBeNotNull() }!!
                styledContainerView.mouseDown(downEv)
                expect(MacosNativeWindowHost.hasRecordedLeftMouseDownEvent(nsWin)).toBe(true)
                expect(MacosNativeWindowHost.resolveSystemMoveDragEventForWindow(nsWin, currentEvent = null)).toEqual(downEv)
                expect(MacosNativeWindowHost.resolveSystemMoveDragEventForWindow(nsWin, currentEvent = dragEv)).toEqual(downEv)

                styledContainerView.mouseUp(downEv)
                expect(MacosNativeWindowHost.hasRecordedLeftMouseDownEvent(nsWin)).toBe(false)
                expect(MacosNativeWindowHost.resolveSystemMoveDragEventForWindow(nsWin, currentEvent = null)).toBeNull()
                expect(MacosNativeWindowHost.resolveSystemMoveDragEventForWindow(nsWin, currentEvent = dragEv)).toEqual(dragEv)

                window.close()
            }
    }


    it("undecoratedOverlayTitleBarAndPipUseSquareBorderlessCornersWhileDecoratedStaysTitledRounded") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(28f)
                }
                val content = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    style.backgroundColor = RgbaColor(20, 24, 30, 255)
                    addChild(titleBar)
                }
                val undecoratedWin = Window(title = "Square Overlay", initialSize = Size(480, 300)).apply {
                    setUndecorated(true)
                    setContent(content)
                }
                undecoratedWin.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(60L)

                val undecHost = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                expect(undecHost.isUndecoratedHostWindow).toBe(true)
                expect(undecHost.usesSquareWindowCorners).toBe(true)
                expect(undecHost.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                expect((undecHost.styleMask and NSWindowStyleMaskTitled) == 0UL).toBe(true)
                expect(undecHost.contentView?.layer?.cornerRadius).toBe(0.0)

                val pipWin = Window(title = "Square PiP", initialSize = Size(320, 180)).apply {
                    setUndecorated(true)
                    setAlwaysOnTop(true)
                    setContent(StyledContainer().apply {
                        style.width = CssLength.percent(100f)
                        style.height = CssLength.percent(100f)
                        style.backgroundColor = RgbaColor(10, 12, 16, 255)
                    })
                }
                pipWin.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(60L)
                val pipImpl = pipWin.ensureNativeImpl() as MacosWindowNativeImpl
                val pipHost = ((pipImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                expect(pipHost.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                expect((pipHost.styleMask and NSWindowStyleMaskTitled) == 0UL).toBe(true)
                expect(pipHost.usesSquareWindowCorners).toBe(true)

                val decoratedWin = Window(title = "Rounded Decorated", initialSize = Size(420, 260)).apply {
                    setContent(StyledContainer().apply {
                        style.width = CssLength.percent(100f)
                        style.height = CssLength.percent(100f)
                        style.backgroundColor = RgbaColor(20, 24, 30, 255)
                    })
                }
                decoratedWin.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(60L)

                val decImpl = decoratedWin.ensureNativeImpl() as MacosWindowNativeImpl
                val decHost = ((decImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                expect(decHost.usesSquareWindowCorners).toBe(false)
                expect((decHost.styleMask and NSWindowStyleMaskTitled) != 0UL).toBe(true)

                decoratedWin.close()
                pipWin.close()
                undecoratedWin.close()
            }
    }


    it("undecoratedOverlayTitleBarRestoresBorderlessSquareCornersAcrossFullscreenExit") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    setAttribute("data-titlebar-title", "Receiver HUD")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(28f)
                }
                val overlayRoot = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    style.backgroundColor = RgbaColor(18, 20, 24, 255)
                    addChild(titleBar)
                }
                val window = Window(title = "Receiver HUD", initialSize = Size(800, 450)).apply {
                    setUndecorated(true)
                    setAspectRatio(16, 9)
                    setContent(overlayRoot)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(60L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val key = winImpl.nativeWidget.nativePointer
                val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!

                winImpl.setFullscreenElement(overlayRoot.ensureNativeImpl(), DisplayCutoutMode.SHORT_EDGES)
                expect(winImpl.getFullscreenElement()).toBeNotNull()
                titleBar.setAttribute("data-titlebar-active", "false")
                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = true)
                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
                GenericUiThreading.flushAllQueues()
                expect(hostWin.titlebarAppearsTransparent).toBe(false)

                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)

                expect(winImpl.getFullscreenElement()).toBeNull()
                expect(hostWin.isUndecoratedHostWindow).toBe(true)
                expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                expect((hostWin.styleMask and NSWindowStyleMaskTitled) == 0UL).toBe(true)
                expect(hostWin.usesSquareWindowCorners).toBe(true)
                expect(hostWin.contentView?.layer?.cornerRadius).toBe(0.0)
                hostWin.standardWindowButton(NSWindowCloseButton)?.let { expect(it.isHidden()).toBe(true) }

                window.close()
            }
    }


    it("hiddenFadedOverlayChildrenDoNotInstallCursorRects") {
        withInteractiveMacosHost { factory ->
                val actionBtn = StyledButton("Play").apply {
                    id = "play-btn"
                    style.width = CssLength.px(120f)
                    style.height = CssLength.px(44f)
                    style.cursor = CssCursor.POINTER
                }
                val overlayHud = StyledContainer().apply {
                    id = "hud-layer"
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    style.cursor = CssCursor.NONE
                    addChild(actionBtn)
                }
                val stageBackdrop = StyledContainer().apply {
                    id = "stage"
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    style.cursor = CssCursor.NONE
                    style.backgroundColor = RgbaColor(0, 0, 0, 255)
                    addChild(overlayHud)
                }
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    setAttribute("data-titlebar-title", "Cursor Hide Test")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(28f)
                    stageBackdrop.addChild(this)
                }

                val window = Window(title = "Cursor Hide Test", initialSize = Size(480, 300)).apply {
                    setUndecorated(true)
                    setContent(stageBackdrop)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                hostWin.forceActiveKeyAppearanceForCapture = true
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                val btnBounds = actionBtn.getBounds()
                val bx = btnBounds.x + btnBounds.width * 0.5f
                val by = btnBounds.y + btnBounds.height * 0.5f
                MacosNativeWindowHost.simulateMouseMove(bx, by)
                expect(MacosCursorTranslator.isSameCursor(NSCursor.pointingHandCursor, NSCursor.currentCursor)).toBe(true)

                overlayHud.style.opacity = 0f
                (overlayHud.ensureNativeImpl() as MacosStyledContainerNativeImpl).setOpacityInternal(0f)
                titleBar.style.opacity = 0f
                (titleBar.ensureNativeImpl() as MacosStyledContainerNativeImpl).setOpacityInternal(0f)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                rootView.resetCursorRects()
                MacosNativeWindowHost.simulateMouseMove(bx, by)
                expect(MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)).toBe(true)

                hostWin.forceActiveKeyAppearanceForCapture = false
                window.close()
            }
    }


    it("normalChildWindowBlockingCheckUsesPointBoundsAndPopupLevel") {
        withInteractiveMacosHost { factory ->
                val normalChild = NSWindow(
                    contentRect = CGRectMake(1000.0, 1000.0, 120.0, 80.0),
                    styleMask = 0uL,
                    backing = platform.AppKit.NSBackingStoreBuffered,
                    defer = false
                )
                normalChild.level = NSNormalWindowLevel
                normalChild.orderFront(null)
                expect(MacosNativeWindowHost.isBlockingPopupChildWindow(normalChild, NSMakePoint(10.0, 10.0))).toBe(false)
                expect(MacosNativeWindowHost.isBlockingPopupChildWindow(normalChild, NSMakePoint(1050.0, 1040.0))).toBe(true)
                normalChild.level = NSPopUpMenuWindowLevel
                expect(MacosNativeWindowHost.isBlockingPopupChildWindow(normalChild, NSMakePoint(10.0, 10.0))).toBe(true)
                normalChild.orderOut(null)
            }
    }


    it("nativeZoomAndLiveResizeDeferOsResizeCallbackWithoutFightingAspectRatio") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-native-titlebar-controls", "true")
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(28f)
                }
                val root = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    addChild(titleBar)
                }
                var resizeCallbackCount = 0
                val window = Window(title = "Resize Smoothness", initialSize = Size(800, 450)).apply {
                    setUndecorated(true)
                    setAspectRatio(16, 9)
                    setOnWindowResize { resizeCallbackCount++ }
                    setContent(root)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val key = winImpl.nativeWidget.nativePointer
                val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                resizeCallbackCount = 0
                hostWin.isPerformingNativeZoom = true
                hostWin.setFrame(CGRectMake(0.0, 0.0, 1024.0, 620.0), display = false)
                MacosNativeWindowHost.onNativeWindowDidResize(key, isDialog = false)
                expect(resizeCallbackCount).toEqual(0)
                hostWin.isPerformingNativeZoom = false

                resizeCallbackCount = 0
                MacosNativeWindowHost.onNativeWindowLiveResizeChanged(key, active = true)
                expect(rootView.isInNativeLiveResize).toBe(true)
                hostWin.setFrame(CGRectMake(0.0, 0.0, 960.0, 540.0), display = false)
                MacosNativeWindowHost.onNativeWindowDidResize(key, isDialog = false)
                expect(resizeCallbackCount).toEqual(0)

                MacosNativeWindowHost.onNativeWindowLiveResizeChanged(key, active = false)
                expect(rootView.isInNativeLiveResize).toBe(false)
                expect(resizeCallbackCount).toEqual(1)

                window.close()
            }
    }


    it("fullscreenTransitionDoesNotBreakFullscreenFlagOrRestore") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(28f)
                }
                val overlayRoot = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    style.backgroundColor = RgbaColor(18, 20, 24, 255)
                    addChild(titleBar)
                }
                val window = Window(title = "Fullscreen Transition Guard", initialSize = Size(800, 450)).apply {
                    setUndecorated(true)
                    setAspectRatio(16, 9)
                    setContent(overlayRoot)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(60L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val key = winImpl.nativeWidget.nativePointer
                val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!

                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = true)
                expect(hostWin.isTransitioningFullscreen).toBe(true)

                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
                expect(hostWin.isTransitioningFullscreen).toBe(false)
                expect(winImpl.isFullscreen()).toBe(true)

                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
                expect(winImpl.isFullscreen()).toBe(false)
                expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                window.close()
            }
    }

    it("fullscreenAlwaysOnTopDropsToNormalLevelAndCursorLockNeverCapturesHiddenCursor") {
        withInteractiveMacosHost { factory ->
                val stage = StyledContainer("stage").apply {
                    id = "stage"
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    style.backgroundColor = RgbaColor(0, 0, 0, 255)
                }
                val overlayLayer = StyledContainer("overlay-layer").apply {
                    id = "overlay-layer"
                    addClass("overlay-layer")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                }
                val overlayRoot = LayeredContainer().apply {
                    id = "overlay-root"
                    addClass("overlay-root")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    addLayer(overlayLayer, LayerConstraint.fill(zIndex = 10))
                }
                val rootHost = LayeredContainer().apply {
                    id = "root-host"
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    addLayer(stage, LayerConstraint.fill(zIndex = 0))
                    addLayer(overlayRoot, LayerConstraint.fill(zIndex = 10, passThroughPointerEvents = false))
                }
                val sheet = CssStyleSheet.parse(
                    """
                    .overlay-root.gui-overlay-cursor-hidden {
                        cursor: none;
                    }
                    .overlay-layer.hidden {
                        opacity: 0;
                        pointer-events: none;
                        cursor: none;
                    }
                    """.trimIndent()
                )
                val window = Window(title = "Fullscreen AlwaysOnTop & Cursor", initialSize = Size(640, 360)).apply {
                    setUndecorated(true)
                    setAlwaysOnTop(true)
                    setContent(rootHost)
                }
                window.show(factory)
                sheet.applyToTree(rootHost)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val key = winImpl.nativeWidget.nativePointer
                val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                hostWin.forceActiveKeyAppearanceForCapture = true

                // 1. Windowed alwaysOnTop uses NSFloatingWindowLevel; entering fullscreen drops to NSNormalWindowLevel
                //    even when setAlwaysOnTop(true) is re-applied while fullscreen.
                expect(hostWin.level).toEqual(NSFloatingWindowLevel)
                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = true)
                expect(hostWin.level).toEqual(NSNormalWindowLevel)
                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
                expect(hostWin.level).toEqual(NSNormalWindowLevel)
                window.setAlwaysOnTop(true)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(hostWin.level).toEqual(NSNormalWindowLevel)

                // 2. While hidden overlay has pointer-events: none + gui-overlay-cursor-hidden, cursor is hidden,
                //    and applyDragCursorLock(true, null) must NEVER capture hiddenBlankCursor.
                overlayLayer.addClass("hidden")
                overlayRoot.addClass("gui-overlay-cursor-hidden")
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                MacosNativeWindowHost.simulateMouseMove(320f, 180f)
                expect(if (MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)) "hidden-before-lock" else "visible-before-lock")
                    .toEqual("hidden-before-lock")

                rootView.applyDragCursorLock(true, null)
                expect(if (!MacosCursorTranslator.isHiddenCursor(rootView.lockedDragCursor)) "locked-visible" else "locked-hidden")
                    .toEqual("locked-visible")
                expect(if (!MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)) "current-visible-after-lock" else "current-hidden-after-lock")
                    .toEqual("current-visible-after-lock")
                rootView.applyDragCursorLock(false, null)

                // 3. Re-hide cursor first, confirm hidden cursor, THEN wire overlayRoot wake listener
                //    and verify moving over overlayRoot in fullscreen wakes overlay and restores visible cursor.
                overlayRoot.addClass("gui-overlay-cursor-hidden")
                overlayLayer.addClass("hidden")
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                MacosNativeWindowHost.simulateMouseMove(280f, 160f)
                expect(if (MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)) "hidden-before-wake" else "visible-before-wake")
                    .toEqual("hidden-before-wake")

                overlayRoot.onPointerMove = {
                    overlayLayer.removeClass("hidden")
                    overlayRoot.removeClass("gui-overlay-cursor-hidden")
                }
                MacosNativeWindowHost.simulateMouseMove(300f, 160f)
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                expect(overlayLayer.hasClass("hidden")).toBe(false)
                expect(if (!MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)) "visible-after-wake" else "hidden-after-wake")
                    .toEqual("visible-after-wake")

                // 4. Key fullscreen window is NOT occluded by a non-managed system window number,
                //    but IS occluded when another visible managed window is on top.
                val foreignWindowNumber = hostWin.windowNumber + 999999L
                expect(
                    MacosNativeWindowHost.isWindowOccludedAtScreenPoint(
                        hostWin,
                        foreignWindowNumber,
                        platform.Foundation.NSMakePoint(300.0, 160.0)
                    )
                ).toBe(false)

                val secondWindow = Window(title = "Top Managed Window", initialSize = Size(300, 200)).apply {
                    setContent(Container())
                }
                secondWindow.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                val secondWin = ((secondWindow.ensureNativeImpl() as MacosWindowNativeImpl).nativeWidget as MacosViewHandle).nsWindow!!
                expect(
                    MacosNativeWindowHost.isWindowOccludedAtScreenPoint(
                        hostWin,
                        secondWin.windowNumber,
                        platform.Foundation.NSMakePoint(300.0, 160.0)
                    )
                ).toBe(true)
                secondWindow.close()

                // 5. Exiting fullscreen restores NSFloatingWindowLevel for alwaysOnTop = true.
                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(hostWin.level).toEqual(NSFloatingWindowLevel)

                hostWin.forceActiveKeyAppearanceForCapture = false
                window.close()
            }
    }

    it("trackingAreaIdentityPreservedAcrossBoundsChangesAndHoverSurvivesLifecycleTransitions") {
        withInteractiveMacosHost { factory ->
            val hoverBox = StyledContainer().apply {
                style.width = CssLength.px(200f)
                style.height = CssLength.px(80f)
                style.backgroundColor = RgbaColor(40, 80, 140, 255)
            }
            val root = Container().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(hoverBox)
            }
            val window = Window(title = "Tracking Area Stability", initialSize = Size(640, 360)).apply {
                setContent(root)
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val key = winImpl.nativeWidget.nativePointer
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
            val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
            val boxView = ((hoverBox.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

            expect(hostWin.acceptsMouseMovedEvents).toBe(true)
            val initialRootArea = rootView.trackingAreas.firstOrNull().also { expect(it).toBeNotNull() }!!
            val initialBoxArea = boxView.trackingAreas.firstOrNull().also { expect(it).toBeNotNull() }!!

            // Changing view bounds must NOT churn NSTrackingArea instances because NSTrackingInVisibleRect tracks bounds dynamically.
            hoverBox.style.width = CssLength.px(320f)
            hoverBox.style.height = CssLength.px(120f)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(32L)
            rootView.refreshSubtreeTrackingAreas()
            expect(rootView.trackingAreas.size).toEqual(1)
            expect(rootView.trackingAreas.firstOrNull().let { it === initialRootArea || it == initialRootArea }).toBe(true)
            expect(boxView.trackingAreas.size).toEqual(1)
            expect(boxView.trackingAreas.firstOrNull().let { it === initialBoxArea || it == initialBoxArea }).toBe(true)

            // Live resize end keeps acceptsMouseMovedEvents active without churning tracking areas.
            MacosNativeWindowHost.onNativeWindowLiveResizeChanged(key, active = true)
            hostWin.setFrame(CGRectMake(0.0, 0.0, 720.0, 405.0), display = false)
            MacosNativeWindowHost.onNativeWindowLiveResizeChanged(key, active = false)
            expect(hostWin.acceptsMouseMovedEvents).toBe(true)
            expect(rootView.trackingAreas.firstOrNull().let { it === initialRootArea || it == initialRootArea }).toBe(true)
            expect(boxView.trackingAreas.firstOrNull().let { it === initialBoxArea || it == initialBoxArea }).toBe(true)

            // Windowed hide -> show and deminiaturize keep acceptsMouseMovedEvents active.
            hostWin.setAcceptsMouseMovedEvents(false)
            MacosNativeWindowHost.syncWindowVisibility(winImpl, false)
            MacosNativeWindowHost.syncWindowVisibility(winImpl, true)
            expect(hostWin.acceptsMouseMovedEvents).toBe(true)

            hostWin.setAcceptsMouseMovedEvents(false)
            MacosNativeWindowHost.onNativeWindowMiniaturized(key, isDialog = false, miniaturized = true)
            MacosNativeWindowHost.onNativeWindowMiniaturized(key, isDialog = false, miniaturized = false)
            expect(hostWin.acceptsMouseMovedEvents).toBe(true)

            // Child window with ignoresMouseEvents = true must never block hover.
            val childFrame = hostWin.frame.useContents {
                NSMakeRect(origin.x + 20.0, origin.y + 20.0, 180.0, 120.0)
            }
            val childWin = NSWindow(
                contentRect = childFrame,
                styleMask = NSWindowStyleMaskBorderless,
                backing = NSBackingStoreBuffered,
                defer = false
            )
            childWin.setReleasedWhenClosed(false)
            childWin.setAlphaValue(1.0)
            childWin.setIgnoresMouseEvents(true)
            hostWin.addChildWindow(childWin, ordered = NSWindowAbove)
            childWin.orderFront(null)
            val testScreenPt = childFrame.useContents { NSMakePoint(origin.x + 40.0, origin.y + 40.0) }
            expect(MacosNativeWindowHost.isBlockingPopupChildWindow(childWin, testScreenPt)).toBe(false)
            childWin.setIgnoresMouseEvents(false)
            expect(MacosNativeWindowHost.isBlockingPopupChildWindow(childWin, testScreenPt)).toBe(true)

            hostWin.removeChildWindow(childWin)
            childWin.orderOut(null)
            window.close()
        }
    }

    it("handlesDurationalOpacityTransitionsAndImmediateExitFullscreenSync") {
        withInteractiveMacosHost { factory ->
            val titleBar = StyledContainer().apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-enabled", "true")
                setAttribute("data-titlebar-active", "true")
                style.width = CssLength.percent(100f)
                style.height = CssLength.px(32f)
            }
            val root = VStack().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(titleBar)
            }
            val window = Window().apply {
                setTitle("W17 W18 Test")
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val barImpl = titleBar.ensureNativeImpl() as MacosStyledContainerNativeImpl
            val key = winImpl.nativeWidget.nativePointer
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!

            // runNativeTransition returns false for durational opacity so CssTransitionController drives onComplete.
            val spec = com.nexustools.genericui.style.transition.CssTransitionSpec(
                property = com.nexustools.genericui.style.css.CssTransitionProperty.Property(
                    com.nexustools.genericui.style.css.CssProperty.OPACITY
                ),
                duration = CssLength.ms(180f)
            )
            expect(barImpl.runNativeTransition("opacity", "1", "0", spec) {}).toBe(false)

            // Exit-fullscreen willChange clears fullscreen early and restores borderless attributes immediately.
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
            expect(winImpl.isFullscreen()).toBe(true)
            MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
            expect(hostWin.isExitingFullscreen).toBe(true)
            expect(winImpl.isFullscreen()).toBe(false)
            expect(hostWin.titlebarAppearsTransparent).toBe(true)
            hostWin.standardWindowButton(NSWindowCloseButton)?.let { expect(it.isHidden()).toBe(true) }

            // Failed exit rolls back isExitingFullscreen flag cleanly.
            MacosNativeWindowHost.onNativeWindowFullscreenFailed(key, isDialog = false)
            expect(hostWin.isExitingFullscreen).toBe(false)

            window.close()
        }
    }

    it("programmaticFullscreenPreToggleLayoutPreservesBorderlessStyleMask", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val titleBar = StyledContainer().apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-enabled", "true")
                setAttribute("data-titlebar-active", "true")
                style.width = CssLength.percent(100f)
                style.height = CssLength.px(32f)
            }
            val root = VStack().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(titleBar)
            }
            val window = Window(title = "W24 Pre-Toggle Chrome").apply {
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
            expect(hostWin.isUndecoratedHostWindow).toBe(true)
            expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)

            // Simulate Logic-thread programmatic fullscreen state set BEFORE Main-thread toggleFullScreen runs.
            winImpl.notifyHostResizedFromOs(640, 360, fullscreenNow = true)
            winImpl.nativeWidget.hostRelayoutHook?.invoke()
            MacosNativeWindowHost.syncWindowProperties(winImpl)
            MacosNativeWindowHost.forceSynchronousPaint()

            expect(hostWin.isUndecoratedHostWindow).toBe(true)

            winImpl.notifyHostResizedFromOs(640, 360, fullscreenNow = false)
            window.close()
        }
    }

    it("exitFullscreenWillChangeAndDidExitRestoreUndecoratedBorderlessTitleBar", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val titleBar = StyledContainer().apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-enabled", "true")
                setAttribute("data-titlebar-active", "true")
                style.width = CssLength.percent(100f)
                style.height = CssLength.px(32f)
            }
            val root = VStack().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(titleBar)
            }
            val window = Window(title = "W24 Fullscreen Exit TitleBar").apply {
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.onFullscreenChanged = { isFs ->
                GenericUiThreading.runOnUi {
                    titleBar.setAttribute("data-titlebar-active", (!isFs).toString())
                    titleBar.isVisible = !isFs
                }
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val barImpl = titleBar.ensureNativeImpl() as MacosStyledContainerNativeImpl
            val barView = (barImpl.nativeWidget.nsView).also { expect(it).toBeNotNull() }!!
            val key = winImpl.nativeWidget.nativePointer
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!

            // Cycle #1: enter fullscreen, then exit #1 cleanly.
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
            GenericUiThreading.flushAllQueues()

            MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
            expect(titleBar.isVisible).toBe(true)
            expect(barView.isHidden()).toBe(false)
            expect(barImpl.nativeWidget.bounds.height).toEqual(32)

            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(32L)

            expect(hostWin.isUndecoratedHostWindow).toBe(true)
            expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
            expect(titleBar.isVisible).toBe(true)
            expect(barView.isHidden()).toBe(false)
            expect(barView.alphaValue >= 0.99).toBe(true)
            expect(barImpl.nativeWidget.bounds.height).toEqual(32)

            // Cycle #2: enter and exit again and confirm borderless overlay titlebar remains healthy.
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
            MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(32L)
            expect(titleBar.isVisible).toBe(true)
            expect(barView.isHidden()).toBe(false)
            expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)

            window.close()
        }
    }

    it("splitThreadingExitFullscreenDrainsUiQueueSynchronouslyForImmediateTitleBarActivation", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val titleBar = StyledContainer().apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-enabled", "true")
                setAttribute("data-titlebar-active", "true")
                style.width = CssLength.percent(100f)
                style.height = CssLength.px(32f)
            }
            val root = VStack().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(titleBar)
            }
            val window = Window(title = "W24 UI Queue Drain").apply {
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.onFullscreenChanged = { isFs ->
                GenericUiThreading.runOnUi {
                    titleBar.setAttribute("data-titlebar-active", (!isFs).toString())
                    titleBar.isVisible = !isFs
                }
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val barImpl = titleBar.ensureNativeImpl() as MacosStyledContainerNativeImpl
            val barView = (barImpl.nativeWidget.nsView).also { expect(it).toBeNotNull() }!!
            val key = winImpl.nativeWidget.nativePointer

            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
            GenericUiThreading.flushAllQueues()
            expect(titleBar.isVisible).toBe(false)

            // Calling willChange must synchronously drain uiPendingTasks so the titlebar is visible & laid out immediately.
            MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
            expect(titleBar.isVisible).toBe(true)
            expect(titleBar.getAttribute("data-titlebar-active")).toBe("true")
            expect(barView.isHidden()).toBe(false)
            expect(barImpl.nativeWidget.bounds.height).toEqual(32)

            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
            window.close()
        }
    }

    it("wakeAndFocusRecoverySkipsMidFullscreenTransitionAndReplaysAfterCompletion", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val titleBar = StyledContainer().apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-enabled", "true")
                setAttribute("data-titlebar-active", "true")
                style.width = CssLength.percent(100f)
                style.height = CssLength.px(32f)
            }
            val root = VStack().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(titleBar)
            }
            val window = Window(title = "W24 Recovery Guard").apply {
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val key = winImpl.nativeWidget.nativePointer
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!

            hostWin.markFullscreenTransitionWillChange(enteringFullscreen = true)
            expect(hostWin.isTransitioningFullscreen).toBe(true)

            MacosNativeWindowHost.onNativeWindowDisplayOrOcclusionChanged(key, isDialog = false)
            MacosNativeWindowHost.onNativeWindowFocusChanged(key, isDialog = false, focused = true)
            expect(hostWin.isTransitioningFullscreen).toBe(true)

            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
            MacosNativeWindowHost.pumpVisualWindowEvents(32L)
            expect(hostWin.isTransitioningFullscreen).toBe(false)
            expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
            expect(MacosSurfaceLayerSupport.areWindowBackdropsHealthy(hostWin)).toBe(true)

            window.close()
        }
    }

    it("silentToggleFullScreenRejectionReconcilesFullscreenStateSoNextClickWorks", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val window = Window(title = "W24 Rejection Reconciliation").apply {
                setUndecorated(true)
                setAlwaysOnTop(true)
                setAspectRatio(16, 9)
                setWindowSize(Size(640, 360))
                setContent(Container())
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
            expect(hostWin.onFullscreenTransitionFailed).toBeNotNull()

            // Hide window so toggleFullScreen rejects safely and reconciles winImpl back to windowed state.
            hostWin.orderOut(null)
            winImpl.setFullscreen(true)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(32L)
            expect(hostWin.isTransitioningFullscreen).toBe(false)
            expect(winImpl.isFullscreen()).toBe(false)

            // Verify failure hook reconciles even if fullscreenFlag was eagerly latched before toggleFullScreen failed.
            winImpl.notifyHostResizedFromOs(640, 360, fullscreenNow = true)
            expect(winImpl.isFullscreen()).toBe(true)
            hostWin.onFullscreenTransitionFailed?.invoke()
            expect(winImpl.isFullscreen()).toBe(false)

            window.close()
        }
    }

    it("zeroHeightFullscreenTransitionDoesNotChurnGpuBackdropUnderlayToCpu", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val stageContainer = StyledContainer("div").apply {
                style.width = CssLength.px(640f)
                style.height = CssLength.px(360f)
            }
            val barFilter = CssFilter(blur = CssLength.px(22f), saturate = 1.4f)
            val titleBar = StyledContainer().apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-native-titlebar-controls", "true")
                setAttribute("data-titlebar-enabled", "true")
                setAttribute("data-titlebar-active", "true")
                style.width = CssLength.px(640f)
                style.height = CssLength.px(32f)
                style.backgroundColor = RgbaColor(16, 18, 24, 173)
                style.backdropFilter = barFilter
            }

            val root = LayeredContainer().apply {
                style.width = CssLength.px(640f)
                style.height = CssLength.px(360f)
                addFillLayer(stageContainer, zIndex = 0)
                addLayer(titleBar, LayerConstraint.float(offsetXPx = 0, offsetYPx = 0, zIndex = 10))
            }
            val window = Window(title = "W24 GPU Backdrop Stability").apply {
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
            val stageHandle = stageContainer.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
            val containerView = stageHandle.nsView
            expect(containerView).toBeNotNull()
            val stageNsView = MacosInteractiveSurfaceView(surfaceWidget = stageHandle)
            stageNsView.setFrame(NSMakeRect(0.0, 0.0, 640.0, 360.0))
            containerView!!.addSubview(stageNsView)
            MacosNativeWindowHost.stageTopologyVersion++
            stageNsView.setNativeVideoActive(true)
            MacosNativeWindowHost.pumpVisualWindowEvents(40L)
            MacosNativeWindowHost.forceSynchronousPaint()

            val barImpl = titleBar.ensureNativeImpl() as MacosStyledContainerNativeImpl
            val barView = (barImpl.nativeWidget.nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
            MacosSurfaceLayerSupport.refreshBackdropViewsForWindow(hostWin, force = true)
            expect(barView.surfaceSupport.backdropUnderlayView is MacosGpuBackdropView).toBe(true)

            // Collapse titlebar to zero height (simulating fullscreen) — must keep MacosGpuBackdropView without CPU churn.
            titleBar.style.height = CssLength.px(0f)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.forceSynchronousPaint()
            barView.surfaceSupport.applyStyledVisuals(
                spec = barView.surfaceSupport.activeSurfaceSpec,
                cornerRadii = barView.surfaceSupport.activeCornerRadii,
                boxShadow = null,
                isFocused = false,
                clipOverflow = true,
                darkTheme = true,
                effectiveBackdropFilter = barFilter,
                effectiveForegroundFilter = null
            )
            expect(barView.surfaceSupport.backdropUnderlayView is MacosGpuBackdropView).toBe(true)

            // Restore windowed 640x32 geometry — GPU backdrop and health check must hold immediately.
            titleBar.style.height = CssLength.px(32f)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.forceSynchronousPaint()
            MacosSurfaceLayerSupport.refreshBackdropViewsForWindow(hostWin, force = true)
            val ul = barView.surfaceSupport.backdropUnderlayView
            expect(ul is MacosGpuBackdropView).toBe(true)
            ul?.frame?.useContents {
                expect(kotlin.math.abs(size.width - 640.0) < 0.5).toBe(true)
                expect(kotlin.math.abs(size.height - 32.0) < 0.5).toBe(true)
            }
            expect(MacosSurfaceLayerSupport.areWindowBackdropsHealthy(hostWin)).toBe(true)

            stageNsView.setNativeVideoActive(false)
            window.close()
        }
    }

    it("interactiveLabelFieldDrawsDeterministicallyAcrossFullscreenDisplayRecoveryAndLayerCompositor", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val staticLabel = Label("37:16 / 46:20").apply {
                style.fontSize = CssLength.px(13f)
                style.whiteSpace = CssWhiteSpace.NOWRAP
                style.color = RgbaColor.WHITE
                style.margin = CssEdgeLengths.ZERO
            }
            val pill = StyledContainer("div").apply {
                style.width = CssLength.px(160f)
                style.height = CssLength.px(40f)
                style.backgroundColor = RgbaColor(16, 18, 24, 240)
                style.alignItems = AlignItems.CENTER
                style.padding = CssEdgeLengths.symmetric(vertical = CssLength.px(0f), horizontal = CssLength.px(14f))
                addChild(staticLabel)
            }
            val multiLineLabel = Label("Line one caption\nLine two caption").apply {
                style.width = CssLength.px(240f)
                style.fontSize = CssLength.px(15f)
                style.lineHeight = CssLength.px(20f)
                style.color = RgbaColor.WHITE
                style.margin = CssEdgeLengths.ZERO
            }
            val truncateLabel = Label("00:00:00 / 99:59:59 Long Timestamp").apply {
                style.width = CssLength.px(88f)
                style.whiteSpace = CssWhiteSpace.NOWRAP
                style.fontSize = CssLength.px(13f)
                style.color = RgbaColor.WHITE
                style.margin = CssEdgeLengths.ZERO
            }
            val root = VStack().apply {
                style.gap = CssLength.px(8f)
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                style.backgroundColor = RgbaColor(12, 14, 18, 255)
                style.padding = CssEdgeLengths.all(CssLength.px(16f))
                addChild(pill)
                addChild(multiLineLabel)
                addChild(truncateLabel)
            }
            val window = Window(title = "W25 Deterministic Label").apply {
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.show(factory)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(60L)
            MacosNativeWindowHost.forceSynchronousPaint()

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
            val key = winImpl.nativeWidget.nativePointer

            val staticImpl = staticLabel.ensureNativeImpl() as MacosTextNativeImpl
            val staticNsView = staticImpl.nativeWidget.nsView
            expect(staticNsView is NSTextField).toBe(true)
            expect(staticNsView is MacosInteractiveLabelField).toBe(true)
            expect(staticNsView?.subviews.orEmpty().isEmpty()).toBe(true)
            expect(staticNsView?.wantsUpdateLayer()).toBe(false)
            expect((staticNsView as NSTextField).attributedStringValue().string).toBe("37:16 / 46:20")
            expect(staticNsView.accessibilityValue()).toBe("37:16 / 46:20")

            val truncImpl = truncateLabel.ensureNativeImpl() as MacosTextNativeImpl
            val truncField = truncImpl.nativeWidget.nsView as MacosInteractiveLabelField
            expect(truncField.singleLineDraw).toBe(true)
            expect(truncField.subviews.isEmpty()).toBe(true)
            expect(truncateLabel.getBounds().height <= 28).toBe(true)

            fun assertLabelBrightPixels(phase: String, target: Label, minBright: Int = 12) {
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                MacosNativeWindowHost.forceSynchronousPaint()
                val winSize = window.getWindowSize()
                val shotW = winSize.width.takeIf { it > 0 } ?: 640
                val shotH = winSize.height.takeIf { it > 0 } ?: 360
                val wsShot = MacosNativeWindowHost.captureWindowScreenshot(winImpl, shotW, shotH).also { expect(it).toBeNotNull() }!!
                val caShot = MacosNativeWindowHost.captureWindowLayerCompositorScreenshot(winImpl, shotW, shotH).also { expect(it).toBeNotNull() }!!
                val lb = target.getBounds()
                expect(lb.width > 8 && lb.height > 8).toBe(true)

                for ((capName, shot) in listOf("WindowServer" to wsShot, "CALayerCompositor" to caShot)) {
                    var bright = 0
                    val x0 = lb.x.coerceIn(0, shot.width - 1)
                    val x1 = (lb.right - 1).coerceIn(x0, shot.width - 1)
                    val y0 = lb.y.coerceIn(0, shot.height - 1)
                    val y1 = (lb.bottom - 1).coerceIn(y0, shot.height - 1)
                    for (py in y0..y1) {
                        for (px in x0..x1) {
                            val o = (py * shot.width + px) * 4
                            val r = shot.bytes[o].toInt() and 0xFF
                            val g = shot.bytes[o + 1].toInt() and 0xFF
                            val b = shot.bytes[o + 2].toInt() and 0xFF
                            if (r > 180 && g > 180 && b > 180) {
                                bright++
                            }
                        }
                    }
                    if (bright < minBright) {
                        throw AssertionError("$phase ($capName): expected >=$minBright bright glyph px inside $lb, found $bright")
                    }
                }
            }

            assertLabelBrightPixels("Initial static label", staticLabel)
            assertLabelBrightPixels("Initial multi-line label", multiLineLabel)
            assertLabelBrightPixels("Initial truncated single-line label", truncateLabel)

            // Simulate fullscreen enter & recovery
            MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = true)
            window.setWindowSize(Size(900, 540))
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
            MacosSurfaceLayerSupport.recoverSurfaceAndBackdropAfterDisplayChange(hostWin)
            assertLabelBrightPixels("Fullscreen + display recovery", staticLabel)
            assertLabelBrightPixels("Fullscreen multi-line", multiLineLabel)

            // Update text while hidden/transparent, then fade back in (HUD fade cycle)
            staticLabel.style.opacity = 0f
            GenericUiThreading.flushAllQueues()
            staticLabel.text = "1:05:30 / 1:42:20"
            GenericUiThreading.flushAllQueues()
            staticLabel.style.opacity = 1f
            expect((staticNsView as NSTextField).attributedStringValue().string).toBe("1:05:30 / 1:42:20")
            expect(staticNsView.accessibilityValue()).toBe("1:05:30 / 1:42:20")
            assertLabelBrightPixels("After opacity=0 text update + fade in", staticLabel)

            // Simulate fullscreen exit
            MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
            window.setWindowSize(Size(640, 360))
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
            assertLabelBrightPixels("After fullscreen exit", staticLabel)

            window.close()
        }
    }

    it("managedSublayerOrderCheckReturnsTrueWithoutRedundantSortChurn", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val multiParent = StyledContainer("div").apply {
                style.width = CssLength.px(320f)
                style.height = CssLength.px(80f)
                repeat(3) { idx ->
                    addChild(
                        StyledContainer("div").apply {
                            style.width = CssLength.px(60f)
                            style.height = CssLength.px(40f)
                            style.backgroundColor = RgbaColor(40 + idx * 30, 80, 140, 255)
                        }
                    )
                }
            }
            val backdropParent = StyledContainer("div").apply {
                style.width = CssLength.px(320f)
                style.height = CssLength.px(80f)
                style.backgroundColor = RgbaColor(20, 24, 32, 180)
                style.backdropFilter = CssFilter(blur = CssLength.px(12f))
                repeat(2) {
                    addChild(
                        StyledContainer("div").apply {
                            style.width = CssLength.px(80f)
                            style.height = CssLength.px(40f)
                        }
                    )
                }
            }
            val root = VStack().apply {
                style.gap = CssLength.px(8f)
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(multiParent)
                addChild(backdropParent)
            }
            val window = Window(title = "W25 Sublayer Identity").apply {
                setUndecorated(true)
                setWindowSize(Size(400, 240))
                setContent(root)
            }
            window.show(factory)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val multiView = (multiParent.ensureNativeImpl() as MacosStyledContainerNativeImpl).nativeWidget.nsView as MacosStyledContainerView
            val multiChildren = multiParent.children.mapNotNull { (it.ensureNativeImpl() as? DesktopBaseNativeImpl<*>)?.let { impl -> MacosAppKitDispatch.resolveOrCreateChildNsView(impl) } }
            expect(multiChildren.size).toEqual(3)
            expect(MacosAppKitDispatch.isChildViewHierarchyInSync(multiView, multiChildren, emptyList())).toBe(true)

            val firstSublayer = multiView.layer?.sublayers.orEmpty().firstOrNull { sub ->
                isSameObjcObject(sub as? NSObject, multiChildren.first().layer)
            }
            expect(firstSublayer).toBeNotNull()

            val bdView = (backdropParent.ensureNativeImpl() as MacosStyledContainerNativeImpl).nativeWidget.nsView as MacosStyledContainerView
            val bdChildren = backdropParent.children.mapNotNull { (it.ensureNativeImpl() as? DesktopBaseNativeImpl<*>)?.let { impl -> MacosAppKitDispatch.resolveOrCreateChildNsView(impl) } }
            val bdPinned = bdView.surfaceSupport.pinnedBackdropSubviews()
            expect(MacosAppKitDispatch.isChildViewHierarchyInSync(bdView, bdChildren, bdPinned)).toBe(true)

            window.close()
        }
    }

    it("windowRootViewTrackingAndCursorSyncDoNotRecurseIntoLeafAppKitControls", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            var sentinelCalls = 0
            class SentinelPrivateSubview : NSView(NSMakeRect(0.0, 0.0, 16.0, 16.0)) {
                override fun updateTrackingAreas() {
                    sentinelCalls++
                    super.updateTrackingAreas()
                }

                override fun resetCursorRects() {
                    sentinelCalls++
                    super.resetCursorRects()
                }
            }

            val label = Label("Leaf Control").apply {
                style.width = CssLength.px(120f)
                style.height = CssLength.px(24f)
            }
            val stageHolder = StyledContainer("div").apply {
                style.width = CssLength.px(160f)
                style.height = CssLength.px(80f)
            }
            val root = VStack().apply {
                style.gap = CssLength.px(8f)
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(label)
                addChild(stageHolder)
            }
            val window = Window(title = "W25 Leaf Guard").apply {
                setUndecorated(true)
                setWindowSize(Size(320, 200))
                setContent(root)
            }
            window.show(factory)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(32L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val rootView = (winImpl.nativeWidget.nsView as MacosWindowRootView)
            val labelView = (label.ensureNativeImpl() as MacosTextNativeImpl).nativeWidget.nsView!!
            val labelSentinel = SentinelPrivateSubview()
            labelView.addSubview(labelSentinel)

            val stageHandle = stageHolder.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
            val stageView = MacosInteractiveSurfaceView(surfaceWidget = stageHandle).apply {
                setFrame(NSMakeRect(0.0, 0.0, 160.0, 80.0))
            }
            stageHandle.nsView!!.addSubview(stageView)
            val videoSentinel = SentinelPrivateSubview()
            stageView.addSubview(videoSentinel)

            sentinelCalls = 0
            rootView.refreshSubtreeTrackingAreas()
            rootView.resetCursorRects()
            expect(sentinelCalls).toEqual(0)

            window.close()
        }
    }

    it("elementFullscreenUpdatesHostViewportBoundsForDescendantTypography", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val responsiveLabel = Label("Responsive").apply {
                style.fontSize = CssLength.vmin(5f)
            }
            val fsPanel = StyledContainer("div").apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(responsiveLabel)
            }
            val root = VStack().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(fsPanel)
            }
            val window = Window(title = "W25 Element Fullscreen Viewport").apply {
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.show(factory)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(32L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val rootView = winImpl.nativeWidget.nsView as MacosWindowRootView
            val windowedHeight = responsiveLabel.getBounds().height
            winImpl.setFullscreenElement(fsPanel.ensureNativeImpl(), DisplayCutoutMode.SHORT_EDGES)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)
            MacosNativeWindowHost.forceSynchronousPaint()

            val (rootW, rootH) = rootView.bounds.useContents { size.width.toInt() to size.height.toInt() }
            if (rootW <= 640 || rootH <= 360) {
                throw AssertionError("Expected element-fullscreen rootView bounds > 640x360, got ${rootW}x$rootH")
            }
            expect(winImpl.nativeWidget.bounds).toEqual(Rect(0, 0, rootW, rootH))
            expect(fsPanel.getBounds()).toEqual(Rect(0, 0, rootW, rootH))
            val fsHeight = responsiveLabel.getBounds().height
            if (fsHeight <= windowedHeight) {
                throw AssertionError("Expected responsive label height > $windowedHeight under ${rootW}x$rootH, got $fsHeight")
            }

            winImpl.setFullscreenElement(null, DisplayCutoutMode.SHORT_EDGES)
            window.close()
        }
    }

    it("hiddenBackdropStyledContainerDoesNotGhostBlankOnDisplayOrFullscreenRecoveryAndRedrawsOnLogicThreadReveal", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            val bubbleLabel = Label("05:00").apply {
                style.color = RgbaColor.WHITE
                style.fontSize = CssLength.px(13f)
                style.margin = CssEdgeLengths.ZERO
                style.width = CssLength.px(72f)
                style.height = CssLength.px(24f)
            }
            val bubble = StyledContainer("div").apply {
                style.width = CssLength.px(84f)
                style.height = CssLength.px(32f)
                style.backgroundColor = RgbaColor(48, 56, 72, 220)
                style.borderColor = RgbaColor(220, 228, 242, 220)
                style.borderWidth = CssEdgeLengths.all(CssLength.px(2f))
                style.borderRadius = com.nexustools.genericui.style.css.CssCornerRadii.px(10f)
                style.backdropFilter = CssFilter.parse("blur(12px)")
                style.padding = CssEdgeLengths.all(CssLength.px(4f))
                isVisible = false
                addChild(bubbleLabel)
            }
            val backdropBg = StyledContainer("div").apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                style.backgroundColor = RgbaColor(0, 0, 0, 255)
            }
            val root = LayeredContainer().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addLayer(
                    backdropBg,
                    LayerConstraint.fill(zIndex = 0)
                )
                addLayer(
                    bubble,
                    LayerConstraint.float(offsetXPx = 220, offsetYPx = 140, zIndex = 5)
                )
            }
            val window = Window(title = "W26 Hidden Backdrop Ghost Guard").apply {
                setUndecorated(true)
                setWindowSize(Size(640, 360))
                setContent(root)
            }
            window.show(factory)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(60L)
            MacosNativeWindowHost.forceSynchronousPaint()

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
            val key = winImpl.nativeWidget.nativePointer

            fun countRegionPixels(phase: String, checkGhost: Boolean) {
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                MacosNativeWindowHost.forceSynchronousPaint()
                val wsShot = MacosNativeWindowHost.captureWindowScreenshot(winImpl, 640, 360).also { expect(it).toBeNotNull() }!!
                val caShot = MacosNativeWindowHost.captureWindowLayerCompositorScreenshot(winImpl, 640, 360).also { expect(it).toBeNotNull() }!!
                val bb = bubble.getBounds()
                val x0 = (bb.x - 2).coerceIn(0, wsShot.width - 1)
                val x1 = (bb.right + 1).coerceIn(x0, wsShot.width - 1)
                val y0 = (bb.y - 2).coerceIn(0, wsShot.height - 1)
                val y1 = (bb.bottom + 1).coerceIn(y0, wsShot.height - 1)

                for ((capName, shot) in listOf("WindowServer" to wsShot, "CALayerCompositor" to caShot)) {
                    var nonBlack = 0
                    var bright = 0
                    for (py in y0..y1) {
                        for (px in x0..x1) {
                            val o = (py * shot.width + px) * 4
                            val r = shot.bytes[o].toInt() and 0xFF
                            val g = shot.bytes[o + 1].toInt() and 0xFF
                            val b = shot.bytes[o + 2].toInt() and 0xFF
                            if (r > 12 || g > 12 || b > 12) nonBlack++
                            if (r > 180 && g > 180 && b > 180) bright++
                        }
                    }
                    if (checkGhost) {
                        if (nonBlack > 0) {
                            throw AssertionError("$phase [$capName]: expected 0 ghost pixels while bubble is hidden, found $nonBlack in $bb")
                        }
                    } else if (bright < 12) {
                        throw AssertionError("$phase [$capName]: expected >= 12 bright glyph pixels after reveal, found $bright in $bb")
                    }
                }
            }

            // Phase 1: Realize & render visible bubble so backdropUnderlayView, tintOverlayView, and labelView exist.
            bubble.isVisible = true
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(60L)
            val bubbleImpl = (bubble.ensureNativeImpl() as? MacosStyledContainerNativeImpl).also { expect(it).toBeNotNull() }!!
            val bubbleLabelImpl = (bubbleLabel.ensureNativeImpl() as? MacosTextNativeImpl).also { expect(it).toBeNotNull() }!!
            val bubbleView = (bubbleImpl.nativeWidget.nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
            val labelView = (bubbleLabelImpl.nativeWidget.nsView as? MacosInteractiveLabelField).also { expect(it).toBeNotNull() }!!
            countRegionPixels("Initial visible bubble", checkGhost = false)

            // Phase 2: Hide bubble and confirm 0 ghost pixels.
            bubble.isVisible = false
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)
            expect(bubbleView.isHidden()).toBe(true)
            expect(bubbleView.layer?.hidden).toBe(true)
            countRegionPixels("Initial hidden bubble", checkGhost = true)

            // Phase 3: Trigger every recovery path that previously flipped CALayer.hidden = false behind AppKit's back.
            MacosSurfaceLayerSupport.recoverSurfaceAndBackdropAfterDisplayChange(hostWin)
            bubbleView.viewDidChangeBackingProperties()
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)

            expect(bubbleView.isHidden()).toBe(true)
            expect(bubbleView.layer?.hidden).toBe(true)
            if (bubbleView.surfaceSupport.backdropUnderlayView?.layer?.hidden == false) {
                throw AssertionError("Hidden bubble backdropUnderlayView layer must remain hidden after display/fullscreen recovery")
            }
            if (bubbleView.surfaceSupport.tintOverlayView?.layer?.hidden == false) {
                throw AssertionError("Hidden bubble tintOverlayView layer must remain hidden after display/fullscreen recovery")
            }
            countRegionPixels("After display/backing/fullscreen recovery while hidden", checkGhost = true)

            // Phase 4: Reveal bubble + update label text from the Logic Thread, then assert crisp text in both capture pipelines.
            GenericUiThreading.runOnLogic {
                bubbleLabel.text = "12:34"
                bubble.isVisible = true
            }
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(60L)
            expect(bubbleView.isHidden()).toBe(false)
            expect(bubbleView.layer?.hidden).toBe(false)
            expect(labelView.isHidden()).toBe(false)
            expect(labelView.layer?.hidden).toBe(false)
            countRegionPixels("After Logic-Thread reveal + text update", checkGhost = false)

            // Phase 5: Hide again and confirm fullscreen notification keeps it clean with zero ghosts.
            GenericUiThreading.runOnLogic {
                bubble.isVisible = false
            }
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
            expect(bubbleView.isHidden()).toBe(true)
            expect(bubbleView.layer?.hidden).toBe(true)
            countRegionPixels("After re-hide + fullscreen transition", checkGhost = true)

            window.close()
        }
    }

    it("reconcileHoverSuppressedDuringFullscreenTransition", timeoutMs = 15_000L) {
        withInteractiveMacosHost { factory ->
            var enterCount = 0
            val target = StyledContainer("div").apply {
                style.width = CssLength.px(240f)
                style.height = CssLength.px(44f)
                style.backgroundColor = RgbaColor(60, 70, 90, 255)
                onPointerEnter = { enterCount++ }
            }
            val root = VStack().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                style.padding = CssEdgeLengths(
                    top = CssLength.px(80f),
                    right = CssLength.px(40f),
                    bottom = CssLength.px(40f),
                    left = CssLength.px(40f)
                )
                addChild(target)
            }
            val window = Window(title = "W26 Transition Hover Suppression").apply {
                setUndecorated(true)
                setWindowSize(Size(480, 320))
                setContent(root)
            }
            window.show(factory)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val key = winImpl.nativeWidget.nativePointer
            val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
            val rootView = winImpl.nativeWidget.nsView as MacosWindowRootView
            val targetImpl = target.ensureNativeImpl() as MacosStyledContainerNativeImpl
            val tb = target.getBounds()
            val cx = tb.x + tb.width * 0.5
            val cy = tb.y + tb.height * 0.5

            // Keep pointer outside target initially.
            MacosNativeWindowHost.simulateMouseMove(8f, 8f, flushDisplay = false)
            GenericUiThreading.flushAllQueues()
            enterCount = 0

            // During fullscreen transition, both hover reconciliation and simulated mouse move must be suppressed.
            hostWin.markFullscreenTransitionWillChange(enteringFullscreen = true)
            expect(hostWin.isTransitioningFullscreen).toBe(true)
            MacosNativeWindowHost.simulateMouseMove(cx.toFloat(), cy.toFloat(), flushDisplay = false)
            rootView.reconcileHoverAtLastKnownPoint()
            GenericUiThreading.flushAllQueues()
            expect(enterCount).toBe(0)
            expect(targetImpl.isHoveredState()).toBe(false)

            // Once fullscreen transition completes, hover reconciliation applies cleanly.
            MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
            expect(hostWin.isTransitioningFullscreen).toBe(false)
            rootView.reconcileHoverAtLastKnownPoint()
            GenericUiThreading.flushAllQueues()
            expect(enterCount >= 1).toBe(true)
            expect(targetImpl.isHoveredState()).toBe(true)

            window.close()
        }
    }

    it("embeddedAppAndResSvgKeysRasterizeTo18ptTemplateImageWithoutTitleFallback") {
        val resolver = MacosResourceResolverImpl()
        try {
            expect(resolver.parseEmbeddedResourceKey("app:icon_svg")).toEqual("app" to "icon_svg")
            expect(resolver.parseEmbeddedResourceKey("res://icon_svg")).toEqual("app" to "icon_svg")
            expect(resolver.parseEmbeddedResourceKey("genericui:drawable_loading_svg")).toEqual("genericui" to "drawable_loading_svg")
            expect(resolver.parseEmbeddedResourceKey("C:\\foo\\icon.png")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("file:///tmp/icon.svg")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("http://example.com/icon.svg")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("https://example.com/icon.svg")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("data:image/svg+xml,<svg/>")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("blob:https://example.com/1")).toBeNull()
        } finally {
            resolver.dispose()
        }

        val svgBytes = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
              <circle cx="12" cy="12" r="9" fill="#3B82F6"/>
            </svg>
        """.trimIndent().encodeToByteArray()

        // Verify MacosAppKitAppearance monochrome mask preserves antialiased alpha and clears RGB.
        val coloredBuf = com.nexustools.genericui.image.ImageBuffer(
            2, 1, com.nexustools.genericui.image.PixelFormat.RGBA_8888
        ).apply {
            setPixel(0, 0, RgbaColor(59, 130, 246, 128))
            setPixel(1, 0, RgbaColor(0, 0, 0, 0))
        }
        val maskBuf = MacosAppKitAppearance.toMonochromeAlphaMask(coloredBuf)
        expect(maskBuf.getPixel(0, 0)).toEqual(RgbaColor(0, 0, 0, 128))
        expect(maskBuf.getPixel(1, 0)).toEqual(RgbaColor(0, 0, 0, 0))

        runOnMainThreadSync {
            val prevFactory = GenericUI.activeFactory
            val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
            GenericUI.activeFactory = object : NativeFactory by MacosNativeFactory() {
                override fun createResourceResolver(): ResourceResolverNativeImpl =
                    object : MacosResourceResolverImpl() {
                        override fun lookupEmbeddedResourceBytes(group: String, key: String): ByteArray? =
                            if (group == "app" && key == "icon_svg") svgBytes else null
                    }
            }
            val tray = MacosSystemTrayNativeImpl()
            try {
                tray.setTooltip("Episode Caster Radio")

                fun verifyTrayButton(label: String) {
                    tray.syncNativeStatusItem()
                    val statusItem = (tray.currentStatusItemForTesting).also { expect(it).toBeNotNull() }!!
                    val button = (statusItem.button).also { expect(it).toBeNotNull() }!!
                    val img = (button.image).also { expect(it).toBeNotNull() }!!
                    expect(img.isTemplate()).toBe(true)
                    expect(button.title).toEqual("")
                    img.size.useContents {
                        expect(abs(width - 18.0) <= 0.1).toBe(true)
                        expect(abs(height - 18.0) <= 0.1).toBe(true)
                    }
                    val reps = img.representations.mapNotNull { it as? NSBitmapImageRep }
                    val rep1x = (reps.firstOrNull { it.pixelsWide == 18L && it.pixelsHigh == 18L }).also { expect(it).toBeNotNull() }!!
                    val rep2x = (reps.firstOrNull { it.pixelsWide == 36L && it.pixelsHigh == 36L }).also { expect(it).toBeNotNull() }!!
                    val centerColor = rep2x.colorAtX(18L, 18L)
                    expect((centerColor?.alphaComponent ?: 0.0) > 0.9).toBe(true)
                    var hasEdgeAlpha = false
                    for (y in 0 until rep1x.pixelsHigh.toInt()) {
                        for (x in 0 until rep1x.pixelsWide.toInt()) {
                            val a = rep1x.colorAtX(x.toLong(), y.toLong())?.alphaComponent ?: 0.0
                            if (a > 0.01 && a < 0.99) {
                                hasEdgeAlpha = true
                                break
                            }
                        }
                        if (hasEdgeAlpha) break
                    }
                    expect(hasEdgeAlpha).toBe(true)
                }

                tray.setIcon("app:icon_svg")
                verifyTrayButton("app:icon_svg")

                tray.setIcon("res://icon_svg")
                verifyTrayButton("res://icon_svg")

                tray.setMacosIcon("app:icon_svg")
                verifyTrayButton("explicit macosIcon app:icon_svg")
            } finally {
                tray.dispose()
                MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
                GenericUI.activeFactory = prevFactory
            }
        }
    }
}
