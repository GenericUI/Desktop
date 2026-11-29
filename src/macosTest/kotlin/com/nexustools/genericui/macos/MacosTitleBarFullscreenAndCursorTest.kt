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
import com.nexustools.genericui.desktop.core.DesktopStageOverlaySpec
import com.nexustools.genericui.desktop.system.DesktopSystemTraySilhouetteTransformer
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.macos.impl.MacosInteractiveLabelField
import com.nexustools.genericui.macos.impl.MacosSwitchLabeledView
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
import platform.AppKit.NSSlider
import platform.AppKit.NSSwitch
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
import platform.Foundation.NSNotification
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.NSUUID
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
    while (!predicate() && mark.elapsedNow().inWholeMilliseconds < timeoutMs) {
        MacosNativeWindowHost.pumpVisualWindowEvents(24L)
    }
    return predicate()
}
private fun supportsCompositedCornerCapture(hostWin: MacosHostWindow): Boolean {
    val sel = sel_registerName("_cgImageScreenShotIncludingShadow:clipRect:visualEffectViewWithDesktopBleedOnly:spaceID:")
        ?: return false
    return hostWin.respondsToSelector(sel)
}
private fun captureWindowCompositedAlphaCorners(hostWin: MacosHostWindow): List<Int>? {
    val sel = sel_registerName("_cgImageScreenShotIncludingShadow:clipRect:visualEffectViewWithDesktopBleedOnly:spaceID:")
        ?: return null
    if (!hostWin.respondsToSelector(sel)) return null
    val cls = object_getClass(hostWin) ?: return null
    val imp = class_getMethodImplementation(cls, sel) ?: return null
    val fn = imp.reinterpret<
        CFunction<(COpaquePointer?, COpaquePointer?, Boolean, kotlinx.cinterop.CValue<CGRect>, Boolean, ULong) -> CGImageRef?>
    >()
    val winPtr = kotlinx.cinterop.interpretCPointer<kotlinx.cinterop.CPointed>(hostWin.objcPtr()) ?: return null
    val cgImg = fn(winPtr, sel.reinterpret(), false, CGRectNull.readValue(), false, 0uL) ?: return null
    val iw = CGImageGetWidth(cgImg).toInt()
    val ih = CGImageGetHeight(cgImg).toInt()
    if (iw <= 2 || ih <= 2) return null
    val colorSpace = CGColorSpaceCreateDeviceRGB()
    val bitmapInfo = CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value
    val ctx = CGBitmapContextCreate(
        data = null,
        width = iw.toULong(),
        height = ih.toULong(),
        bitsPerComponent = 8uL,
        bytesPerRow = (iw * 4).toULong(),
        space = colorSpace,
        bitmapInfo = bitmapInfo
    )
    CGColorSpaceRelease(colorSpace)
    if (ctx == null) return null
    return try {
        CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, iw.toDouble(), ih.toDouble()), cgImg)
        val dataPtr = CGBitmapContextGetData(ctx)?.reinterpret<ByteVar>() ?: return null
        val total = iw * ih * 4
        val bytes = ByteArray(total)
        bytes.usePinned { pinned ->
            platform.posix.memcpy(pinned.addressOf(0), dataPtr, total.toULong())
        }
        fun alphaAt(x: Int, y: Int): Int = bytes[(y * iw + x) * 4 + 3].toInt() and 0xFF
        listOf(
            alphaAt(0, 0),
            alphaAt(iw - 1, 0),
            alphaAt(0, ih - 1),
            alphaAt(iw - 1, ih - 1)
        )
    } finally {
        CGContextRelease(ctx)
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
                        setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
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
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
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
                    backgroundColor = RgbaColor(255, 95, 87, 255)
                    borderColor = RgbaColor(224, 68, 62, 255)
                    textColor = RgbaColor(77, 0, 0, 230)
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
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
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


    it("nativeOverlayTitleBarUsesTitledFullSizeContentViewSyncsContainerAndZoomsWithoutAspectClamp") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    setAttribute("data-native-titlebar-controls", "true")
                    setAttribute("data-titlebar-active", "true")
                    setAttribute("data-titlebar-show-close", "true")
                    setAttribute("data-titlebar-show-minimize", "true")
                    setAttribute("data-titlebar-show-maximize", "true")
                    setAttribute("data-titlebar-show-title", "true")
                    setAttribute("data-titlebar-title", "Native Overlay Bar")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(32f)
                }
                val overlayRoot = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    addChild(titleBar)
                }
                val window = Window(title = "Native Overlay Bar", initialSize = Size(800, 450)).apply {
                    setUndecorated(true)
                    setAspectRatio(16, 9)
                    setContent(overlayRoot)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                expect(winImpl.getTitleCapabilities().usesNativeOverlayTitleBarControls).toBe(true)

                val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                expect(hostWin.isNativeOverlayTitleBarHostWindow).toBe(true)
                expect(hostWin.isUndecoratedHostWindow).toBe(false)
                expect(rootView.isUndecoratedChrome).toBe(false)
                expect((hostWin.styleMask and NSWindowStyleMaskTitled) != 0UL).toBe(true)
                expect((hostWin.styleMask and NSWindowStyleMaskFullSizeContentView) != 0UL).toBe(true)
                expect((hostWin.collectionBehavior and NSWindowCollectionBehaviorFullScreenPrimary) != 0UL).toBe(true)

                val closeBtn = (hostWin.standardWindowButton(NSWindowCloseButton)).also { expect(it).toBeNotNull() }!!
                val minBtn = (hostWin.standardWindowButton(NSWindowMiniaturizeButton)).also { expect(it).toBeNotNull() }!!
                val zoomBtn = (hostWin.standardWindowButton(NSWindowZoomButton)).also { expect(it).toBeNotNull() }!!
                expect(closeBtn.isHidden()).toBe(false)
                expect(minBtn.isHidden()).toBe(false)
                expect(zoomBtn.isHidden()).toBe(false)

                val tbContainer = (hostWin.titlebarContainerView()).also { expect(it).toBeNotNull() }!!
                expect(tbContainer.isHidden()).toBe(false)
                expect(kotlin.math.abs((tbContainer.alphaValue) - (1.0)) <= (1e-4)).toBe(true)

                // Hiding via opacity = 0f hides NSTitlebarContainerView so pointer moves hit contentView.
                overlayRoot.opacity = 0f
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(tbContainer.isHidden()).toBe(true)
                expect(kotlin.math.abs((tbContainer.alphaValue) - (0.0)) <= (1e-4)).toBe(true)

                // Restoring opacity restores NSTitlebarContainerView.
                overlayRoot.opacity = 1f
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(tbContainer.isHidden()).toBe(false)
                expect(kotlin.math.abs((tbContainer.alphaValue) - (1.0)) <= (1e-4)).toBe(true)

                // Hiding via isVisible = false also hides NSTitlebarContainerView while keeping native titlebar styleMask.
                overlayRoot.isVisible = false
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(hostWin.isNativeOverlayTitleBarHostWindow).toBe(true)
                expect((hostWin.styleMask and NSWindowStyleMaskTitled) != 0UL).toBe(true)
                expect(tbContainer.isHidden()).toBe(true)
                expect(kotlin.math.abs((tbContainer.alphaValue) - (0.0)) <= (1e-4)).toBe(true)

                overlayRoot.isVisible = true
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(tbContainer.isHidden()).toBe(false)
                expect(kotlin.math.abs((tbContainer.alphaValue) - (1.0)) <= (1e-4)).toBe(true)

                // Native performZoom clears 16:9 aspect ratio to maximize across visibleFrame and restores on unzoom.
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


    it("nativeOverlayTitleBarRendersSquareCornersWhenUndecoratedAndRoundedWhenDecorated") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    setAttribute("data-native-titlebar-controls", "true")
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
                val undecoratedWin = Window(title = "Square Native Overlay", initialSize = Size(480, 300)).apply {
                    setUndecorated(true)
                    setContent(content)
                }
                undecoratedWin.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(60L)

                val undecHost = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                expect(undecHost.isNativeOverlayTitleBarHostWindow).toBe(true)
                expect(undecHost.usesSquareWindowCorners).toBe(true)
                expect((undecHost.styleMask and NSWindowStyleMaskTitled) != 0UL).toBe(true)
                expect((undecHost.styleMask and NSWindowStyleMaskFullSizeContentView) != 0UL).toBe(true)
                expect((undecHost.standardWindowButton(NSWindowCloseButton)).also { expect(it).toBeNotNull() }!!.isHidden()).toBe(false)
                expect((undecHost.standardWindowButton(NSWindowMiniaturizeButton)).also { expect(it).toBeNotNull() }!!.isHidden()).toBe(false)
                expect((undecHost.standardWindowButton(NSWindowZoomButton)).also { expect(it).toBeNotNull() }!!.isHidden()).toBe(false)

                if (supportsCompositedCornerCapture(undecHost)) {
                    var lastUndecAlphas: List<Int>? = null
                    val undecOpaque = pumpUntil(timeoutMs = 1500L) {
                        val alphas = captureWindowCompositedAlphaCorners(undecHost)
                        lastUndecAlphas = alphas
                        alphas == listOf(255, 255, 255, 255)
                    }
                    expect(undecOpaque).toBe(true)
                }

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
                if (supportsCompositedCornerCapture(decHost)) {
                    var lastDecAlphas: List<Int>? = null
                    val decRounded = pumpUntil(timeoutMs = 1500L) {
                        val alphas = captureWindowCompositedAlphaCorners(decHost)
                        lastDecAlphas = alphas
                        alphas != null && alphas.firstOrNull() == 0
                    }
                    expect(decRounded).toBe(true)
                }

                decoratedWin.close()
                undecoratedWin.close()
            }
    }


    it("nativeOverlayTitleBarRetainsControlsSquareCornersAndUnpinsHoverAcrossFullscreenExitAndMouseExit") {
        withInteractiveMacosHost { factory ->
                var pointerLeaveCount = 0
                val titleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    setAttribute("data-native-titlebar-controls", "true")
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    setAttribute("data-titlebar-show-close", "true")
                    setAttribute("data-titlebar-show-minimize", "true")
                    setAttribute("data-titlebar-show-maximize", "true")
                    setAttribute("data-titlebar-show-title", "true")
                    setAttribute("data-titlebar-title", "Receiver HUD")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(28f)
                    onPointerLeave = { pointerLeaveCount++ }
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
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                // 1. Hovering inside top 28px bar pins hover; exiting window clears pin immediately.
                rootView.onWindowMouseMoved?.invoke(100.0, 10.0)
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(true)

                val leaveCountBeforeExit = pointerLeaveCount
                val exitEv = (NSEvent.enterExitEventWithType(
                        type = NSEventTypeMouseExited,
                        location = rootView.convertClientPointToWindow(100.0, -4.0),
                        modifierFlags = 0uL,
                        timestamp = 2.0,
                        windowNumber = hostWin.windowNumber,
                        context = null,
                        eventNumber = 20L,
                        trackingNumber = 0L,
                        userData = null
                    )).also { expect(it).toBeNotNull() }!!
                rootView.mouseExited(exitEv)
                GenericUiThreading.flushAllQueues()
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(false)
                expect(pointerLeaveCount > leaveCountBeforeExit).toBe(true)

                // 2. Pin hover again, then enter fullscreen via requestElementFullscreen + AppKit delegate callbacks.
                rootView.onWindowMouseMoved?.invoke(100.0, 10.0)
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(true)
                val leaveBeforeFs = pointerLeaveCount

                winImpl.setFullscreenElement(overlayRoot.ensureNativeImpl(), DisplayCutoutMode.SHORT_EDGES)
                expect(winImpl.getFullscreenElement()).toBeNotNull()
                titleBar.setAttribute("data-titlebar-active", "false")
                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = true)
                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
                GenericUiThreading.flushAllQueues()
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(false)
                expect(pointerLeaveCount > leaveBeforeFs).toBe(true)

                // 3. Exit fullscreen while data-titlebar-active is still 'false' initially, then flip back to 'true'.
                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)

                expect(winImpl.getFullscreenElement()).toBeNull()
                expect(hostWin.isNativeOverlayTitleBarHostWindow).toBe(true)
                expect((hostWin.styleMask and NSWindowStyleMaskTitled) != 0UL).toBe(true)
                expect(hostWin.usesSquareWindowCorners).toBe(true)

                titleBar.setAttribute("data-titlebar-active", "true")
                MacosNativeWindowHost.pumpVisualWindowEvents(60L)

                val closeBtn = (hostWin.standardWindowButton(NSWindowCloseButton)).also { expect(it).toBeNotNull() }!!
                val minBtn = (hostWin.standardWindowButton(NSWindowMiniaturizeButton)).also { expect(it).toBeNotNull() }!!
                val zoomBtn = (hostWin.standardWindowButton(NSWindowZoomButton)).also { expect(it).toBeNotNull() }!!
                val tbContainer = (hostWin.titlebarContainerView()).also { expect(it).toBeNotNull() }!!
                expect(closeBtn.isHidden()).toBe(false)
                expect(minBtn.isHidden()).toBe(false)
                expect(zoomBtn.isHidden()).toBe(false)
                expect(tbContainer.isHidden()).toBe(false)
                expect(kotlin.math.abs((tbContainer.alphaValue) - (1.0)) <= (1e-4)).toBe(true)
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(false)

                window.close()
            }
    }


    it("hiddenFadedOverlayChildrenDoNotInstallCursorRectsAndChromeSyncDetectsHideTransition") {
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
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    setAttribute("data-native-titlebar-controls", "true")
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    setAttribute("data-titlebar-show-close", "true")
                    setAttribute("data-titlebar-show-minimize", "true")
                    setAttribute("data-titlebar-show-maximize", "true")
                    setAttribute("data-titlebar-show-title", "true")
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
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                // While overlay HUD is visible, moving over button resolves pointing hand cursor.
                val btnBounds = actionBtn.getBounds()
                val bx = btnBounds.x + btnBounds.width * 0.5f
                val by = btnBounds.y + btnBounds.height * 0.5f
                MacosNativeWindowHost.simulateMouseMove(bx, by)
                expect(MacosCursorTranslator.isSameCursor(NSCursor.pointingHandCursor, NSCursor.currentCursor)).toBe(true)

                // Fade overlay HUD out via opacity = 0f (without setHidden(true)) and hide titlebar.
                overlayHud.style.opacity = 0f
                (overlayHud.ensureNativeImpl() as MacosStyledContainerNativeImpl).setOpacityInternal(0f)
                titleBar.style.opacity = 0f
                (titleBar.ensureNativeImpl() as MacosStyledContainerNativeImpl).setOpacityInternal(0f)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                rootView.resetCursorRects()
                MacosNativeWindowHost.simulateMouseMove(bx, by)
                expect(MacosCursorTranslator.isHiddenCursor(NSCursor.currentCursor)).toBe(true)

                // Verify syncNativeOverlayTitleBarChrome detects visible->hidden transition and no-ops when unchanged.
                expect(hostWin.syncNativeOverlayTitleBarChrome(
                        visible = true,
                        alpha = 1.0,
                        showClose = true,
                        showMinimize = true,
                        showMaximize = true,
                        showTitle = true,
                        titleText = "Cursor Hide Test"
                    )).toBe(false)
                expect(hostWin.syncNativeOverlayTitleBarChrome(
                        visible = false,
                        alpha = 0.0,
                        showClose = true,
                        showMinimize = true,
                        showMaximize = true,
                        showTitle = true,
                        titleText = "Cursor Hide Test"
                    )).toBe(true)
                expect(hostWin.syncNativeOverlayTitleBarChrome(
                        visible = false,
                        alpha = 0.0,
                        showClose = true,
                        showMinimize = true,
                        showMaximize = true,
                        showTitle = true,
                        titleText = "Cursor Hide Test"
                    )).toBe(false)

                window.close()
            }
    }


    it("outOfBandTitleBarHoverPinReconcilesOnMouseExitAndNormalChildWindowDoesNotPin") {
        withInteractiveMacosHost { factory ->
                var pointerLeaveCount = 0
                val titleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    setAttribute("data-native-titlebar-controls", "true")
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(28f)
                    onPointerLeave = {
                        setAttribute("data-native-titlebar-hover-pinned", "false")
                        pointerLeaveCount++
                    }
                }
                val root = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    addChild(titleBar)
                }
                val window = Window(title = "Reconcile Hover Pin", initialSize = Size(640, 360)).apply {
                    setUndecorated(true)
                    setContent(root)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                // Simulate out-of-band tracking-area hover pin on titleBar while session.nativeTitleBarHoverPinned is false.
                titleBar.setAttribute("data-native-titlebar-hover-pinned", "true")
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(false)

                val exitEv = (NSEvent.enterExitEventWithType(
                        type = NSEventTypeMouseExited,
                        location = rootView.convertClientPointToWindow(100.0, -4.0),
                        modifierFlags = 0uL,
                        timestamp = 2.0,
                        windowNumber = hostWin.windowNumber,
                        context = null,
                        eventNumber = 21L,
                        trackingNumber = 0L,
                        userData = null
                    )).also { expect(it).toBeNotNull() }!!
                rootView.mouseExited(exitEv)
                GenericUiThreading.flushAllQueues()
                expect(pointerLeaveCount >= 1).toBe(true)
                expect(titleBar.getAttribute("data-native-titlebar-hover-pinned")).toEqual("false")

                // Verify non-popup child window only blocks when pointer is inside its frame (or level >= NSPopUpMenuWindowLevel).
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

                window.close()
            }
    }


    it("nativeZoomAndLiveResizeDeferOsResizeCallbackWithoutFightingAspectRatio") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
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


    it("nativeOverlayTitleBarHoverPinIsNotRepinnedDuringFullscreenTransition") {
        withInteractiveMacosHost { factory ->
                val titleBar = StyledContainer().apply {
                    setAttribute(DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE, DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR)
                    setAttribute("data-native-titlebar-controls", "true")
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
                val window = Window(title = "Fullscreen Transition Hover Guard", initialSize = Size(800, 450)).apply {
                    setUndecorated(true)
                    setAspectRatio(16, 9)
                    setContent(overlayRoot)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(60L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val key = winImpl.nativeWidget.nativePointer
                val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!

                rootView.onWindowMouseMoved?.invoke(100.0, 10.0)
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(true)

                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = true)
                expect(hostWin.isTransitioningFullscreen).toBe(true)
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(false)

                rootView.onWindowMouseMoved?.invoke(100.0, 10.0)
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(false)

                MacosNativeWindowHost.syncAllNativeOverlayTitleBars()
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(false)

                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = true)
                expect(hostWin.isTransitioningFullscreen).toBe(false)
                expect(MacosNativeWindowHost.isNativeTitleBarHoverPinned(hostWin)).toBe(false)

                MacosNativeWindowHost.onNativeWindowFullscreenWillChange(key, isDialog = false, enteringFullscreen = false)
                MacosNativeWindowHost.onNativeWindowFullscreenChanged(key, isDialog = false, fullscreen = false)
                window.close()
            }
    }
}
