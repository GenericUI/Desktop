@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosBadgeView
import com.nexustools.genericui.macos.impl.MacosTextNativeImpl
import com.nexustools.genericui.nativeimpl.system.DefaultAnimationNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.system.style.BlinkStyleEngine
import com.nexustools.genericui.system.style.SystemCssAnimationController
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.set
import kotlinx.cinterop.useContents
import platform.AppKit.NSButton
import platform.AppKit.NSCursor
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeLeftMouseDown
import platform.AppKit.NSEventTypeLeftMouseUp
import platform.AppKit.NSEventTypeMouseMoved
import platform.AppKit.NSKernAttributeName
import platform.AppKit.NSParagraphStyle
import platform.AppKit.NSParagraphStyleAttributeName
import platform.AppKit.NSPanel
import platform.AppKit.NSPopUpButton
import platform.AppKit.NSScreen
import platform.AppKit.NSScrollView
import platform.AppKit.NSView
import platform.AppKit.NSVisualEffectView
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowStyleMaskFullScreen
import platform.AppKit.NSWindowZoomButton
import platform.AppKit.NSWorkspace
import platform.AppKit.accessibilityDisplayShouldReduceMotion
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSNotification
import platform.Foundation.NSNumber
import platform.Foundation.NSThread
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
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
private fun pumpUntil(timeoutMs: Long = 2000L, predicate: () -> Boolean): Boolean {
    val mark = TimeSource.Monotonic.markNow()
    while (!predicate() && mark.elapsedNow().inWholeMilliseconds < timeoutMs) {
        MacosNativeWindowHost.pumpVisualWindowEvents(16L)
    }
    return predicate()
}

@JestSuite
val macosWindowFixesAndDialogCancelSuite: JestSuiteNode = jestSuite("MacosWindowFixesAndDialogCancelTest") {

    it("smoothMaximizeAnimationDefersAspectRatioUntilCompletionAndSurvivesRapidToggle") {
        withInteractiveMacosHost { factory ->
                val window = Window(title = "Smooth Maximize", initialSize = Size(800, 450)).apply {
                    setUndecorated(true)
                    setAspectRatio(16, 9)
                    setContent(Container())
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val reduceMotion = NSWorkspace.sharedWorkspace.accessibilityDisplayShouldReduceMotion

                // 1. Maximize
                hostWin.toggleMaximizeOrRestore()
                if (!reduceMotion) {
                    expect(hostWin.isAnimatingMaximize).toBe(true)
                }
                expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isAnimatingMaximize && window.getWindowState() == WindowState.MAXIMIZED }).toBe(true)
                expect(hostWin.isUndecoratedMaximized).toBe(true)
                val targetScreen = hostWin.screen ?: NSScreen.mainScreen ?: (NSScreen.screens.firstOrNull() as? NSScreen)
                if (targetScreen != null) {
                    val vis = targetScreen.visibleFrame.useContents { size.width to size.height }
                    val maxSize = hostWin.frame.useContents { size.width to size.height }
                    expect(kotlin.math.abs((maxSize.first) - (vis.first)) <= (2.0)).toBe(true)
                    expect(kotlin.math.abs((maxSize.second) - (vis.second)) <= (2.0)).toBe(true)
                }

                // 2. Restore: contentAspectRatio must remain cleared until completion handler fires.
                hostWin.toggleMaximizeOrRestore()
                if (!reduceMotion) {
                    expect(hostWin.isAnimatingMaximize).toBe(true)
                    val midAspect = hostWin.contentAspectRatio.useContents { width to height }
                    expect(kotlin.math.abs((midAspect.first) - (0.0)) <= (1e-6)).toBe(true)
                    expect(kotlin.math.abs((midAspect.second) - (0.0)) <= (1e-6)).toBe(true)
                }
                expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isAnimatingMaximize && window.getWindowState() == WindowState.NORMAL }).toBe(true)
                val restoredSize = hostWin.frame.useContents { size.width to size.height }
                expect(kotlin.math.abs((restoredSize.first) - (800.0)) <= (2.0)).toBe(true)
                expect(kotlin.math.abs((restoredSize.second) - (450.0)) <= (2.0)).toBe(true)
                val restoredAspect = hostWin.contentAspectRatio.useContents {
                    if (height > 0.0) width / height else 0.0
                }
                expect(abs(restoredAspect - (16.0 / 9.0)) < 0.02).toBe(true)

                // 3. Rapid re-toggle mid-animation preserves preZoomFrame and preZoomAspectRatio.
                hostWin.toggleMaximizeOrRestore()
                MacosNativeWindowHost.pumpVisualWindowEvents(40L)
                hostWin.toggleMaximizeOrRestore()
                MacosNativeWindowHost.pumpVisualWindowEvents(40L)
                hostWin.toggleMaximizeOrRestore()
                expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isAnimatingMaximize && window.getWindowState() == WindowState.MAXIMIZED }).toBe(true)
                hostWin.toggleMaximizeOrRestore()
                expect(pumpUntil(timeoutMs = 1500L) { !hostWin.isAnimatingMaximize && window.getWindowState() == WindowState.NORMAL }).toBe(true)
                val finalSize = hostWin.frame.useContents { size.width to size.height }
                expect(kotlin.math.abs((finalSize.first) - (800.0)) <= (2.0)).toBe(true)
                expect(kotlin.math.abs((finalSize.second) - (450.0)) <= (2.0)).toBe(true)
                val finalAspect = hostWin.contentAspectRatio.useContents {
                    if (height > 0.0) width / height else 0.0
                }
                expect(abs(finalAspect - (16.0 / 9.0)) < 0.02).toBe(true)

                window.close()
            }
    }


    it("badgeHonorsCssColorsAppliesKernWithoutTrailingAdvanceAndCentersTextOptically") {
        withInteractiveMacosHost { factory ->
                val font = MacosAppKitAppearance.resolveFont(null, defaultSizePt = 11.0, defaultBold = true)
                val styledWithKernAndLineHeight = ComputedStyle(
                    fontSize = CssLength.px(11f),
                    lineHeight = CssLength.px(1f),
                    letterSpacing = CssLength.px(1.5f)
                )

                // applyLineHeight = false must not clamp paragraph line height to 1px, and NSKernAttributeName
                // must only cover 0 until (length - 1) so the final character has zero trailing advance.
                val attrStr = MacosAppKitAppearance.buildAttributedString(
                    text = "5.1",
                    style = styledWithKernAndLineHeight,
                    textColor = RgbaColor.WHITE,
                    defaultFont = font,
                    applyLineHeight = false
                )
                val pStyle = attrStr.attributesAtIndex(0uL, effectiveRange = null)[NSParagraphStyleAttributeName] as? NSParagraphStyle
                expect(pStyle).toBeNotNull(); if (pStyle == null) throw AssertionError("Expected pStyle to be non-null")
                expect(kotlin.math.abs((pStyle.minimumLineHeight) - (0.0)) <= (1e-6)).toBe(true)
                expect(kotlin.math.abs((pStyle.maximumLineHeight) - (0.0)) <= (1e-6)).toBe(true)

                val kernFirst = attrStr.attributesAtIndex(0uL, effectiveRange = null)[NSKernAttributeName] as? NSNumber
                val kernLast = attrStr.attributesAtIndex(2uL, effectiveRange = null)[NSKernAttributeName] as? NSNumber
                expect(kernFirst).toBeNotNull(); if (kernFirst == null) throw AssertionError("Expected kernFirst to be non-null")
                expect(kotlin.math.abs((kernFirst.doubleValue) - (1.5)) <= (1e-4)).toBe(true)
                expect(kernLast).toBeNull()

                // Single-character string must never carry NSKernAttributeName.
                val singleAttr = MacosAppKitAppearance.buildAttributedString(
                    text = "5",
                    style = styledWithKernAndLineHeight,
                    textColor = RgbaColor.WHITE,
                    defaultFont = font,
                    applyLineHeight = false
                )
                expect(singleAttr.attributesAtIndex(0uL, effectiveRange = null)[NSKernAttributeName]).toBeNull()

                // Live Badge("5.1") honoring explicit CSS background, border, textColor, and optical cap-height centering.
                val badgeBg = RgbaColor(28, 32, 42, 230)
                val badgeBorder = RgbaColor(255, 255, 255, 160)
                val badge = Badge("5.1", type = BootstrapType.SECONDARY, pill = true).apply {
                    setAttribute("data-style-engine", "custom")
                    style.width = CssLength.px(44f)
                    style.height = CssLength.px(22f)
                }
                val host = Container().apply { addChild(badge) }
                val window = Window(title = "Badge Visuals", initialSize = Size(160, 80)).apply {
                    setContent(host)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val badgeImpl = (badge.ensureNativeImpl() as? MacosTextNativeImpl).also { expect(it).toBeNotNull() }!!
                badgeImpl.applyComputedStyle(
                    ComputedStyle(
                        backgroundColor = badgeBg,
                        borderColor = badgeBorder,
                        borderWidth = CssEdgeLengths.px(1f),
                        borderStyle = CssBorderStyle.SOLID,
                        borderRadius = CssCornerRadii.px(11f),
                        textColor = RgbaColor.WHITE,
                        fontSize = CssLength.px(11f),
                        fontWeightNumeric = 700,
                        lineHeight = CssLength.px(1f),
                        letterSpacing = CssLength.px(0.5f)
                    )
                )
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val badgeView = ((badgeImpl.nativeWidget as? MacosViewHandle)?.nsView as? MacosBadgeView).also { expect(it).toBeNotNull() }!!
                val activeSpec = badgeView.surfaceSupport.activeSurfaceSpec
                expect(activeSpec.backgroundColor).toEqual(badgeBg)
                expect(activeSpec.borderColor).toEqual(badgeBorder)
                expect(activeSpec.borderWidthPx).toEqual(1f)
                expect(activeSpec.borderStyle).toEqual(CssBorderStyle.SOLID)
                expect(activeSpec.textColor).toEqual(RgbaColor.WHITE)

                val shot = (MacosNativeWindowHost.captureWindowScreenshot(
                        window.ensureNativeImpl() as MacosWindowNativeImpl,
                        160,
                        80
                    )).also { expect(it).toBeNotNull() }!!
                val b = badge.getBounds()
                var topBandWhite = 0
                var centerBandWhite = 0
                var bottomBandWhite = 0
                for (py in b.y until (b.y + b.height)) {
                    for (px in (b.x + 6) until (b.x + b.width - 6)) {
                        val off = (py * shot.width + px) * 4
                        val r = shot.bytes[off].toInt() and 0xFF
                        val g = shot.bytes[off + 1].toInt() and 0xFF
                        val bl = shot.bytes[off + 2].toInt() and 0xFF
                        if (r > 210 && g > 210 && bl > 210) {
                            val relY = py - b.y
                            when {
                                relY < 4 -> topBandWhite++
                                relY in 6..15 -> centerBandWhite++
                                relY > b.height - 4 -> bottomBandWhite++
                            }
                        }
                    }
                }
                expect(centerBandWhite > 0).toBe(true)
                expect(centerBandWhite > topBandWhite && centerBandWhite > bottomBandWhite).toBe(true)

                window.close()
            }
    }


    it("undecoratedEightEdgeResizeHitTestAspectMathAndCursorLockWork") {
        withInteractiveMacosHost { factory ->
                // 1. Edge & corner band detection math (8pt edges, 14pt corners, 2pt over controls).
                expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(6.0, 200.0, 800.0, 450.0, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.W)
                expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(794.0, 200.0, 800.0, 450.0, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.E)
                expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(12.0, 4.0, 800.0, 450.0, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.NW)
                expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(788.0, 445.0, 800.0, 450.0, isWindowControlHit = false)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.SE)
                expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(5.0, 5.0, 800.0, 450.0, isWindowControlHit = true)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.NONE)
                expect(MacosNativeWindowHost.detectUndecoratedResizeEdge(1.5, 1.5, 800.0, 450.0, isWindowControlHit = true)).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.NW)

                // 2. All 8 edges under 16:9 aspect ratio preserve ratio and anchor opposite edge/corner.
                val start = NSMakeRect(100.0, 100.0, 800.0, 450.0)
                val ratio = 16.0 / 9.0
                val nFrame = MacosNativeWindowHost.computeResizedWindowFrame(
                    start, MacosNativeWindowHost.UndecoratedResizeEdge.N, deltaScreenX = 0.0, deltaScreenY = 90.0, aspectRatio = ratio
                )
                nFrame.useContents {
                    expect(kotlin.math.abs((size.width) - (960.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (540.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((origin.y) - (100.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((origin.x) - (20.0)) <= (0.5)).toBe(true)
                }
                val sFrame = MacosNativeWindowHost.computeResizedWindowFrame(
                    start, MacosNativeWindowHost.UndecoratedResizeEdge.S, deltaScreenX = 0.0, deltaScreenY = -90.0, aspectRatio = ratio
                )
                sFrame.useContents {
                    expect(kotlin.math.abs((size.width) - (960.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (540.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((origin.y + size.height) - (550.0)) <= (0.5)).toBe(true)
                }
                val eFrame = MacosNativeWindowHost.computeResizedWindowFrame(
                    start, MacosNativeWindowHost.UndecoratedResizeEdge.E, deltaScreenX = 160.0, deltaScreenY = 0.0, aspectRatio = ratio
                )
                eFrame.useContents {
                    expect(kotlin.math.abs((size.width) - (960.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (540.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((origin.x) - (100.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((origin.y + size.height) - (550.0)) <= (0.5)).toBe(true)
                }
                val wFrame = MacosNativeWindowHost.computeResizedWindowFrame(
                    start, MacosNativeWindowHost.UndecoratedResizeEdge.W, deltaScreenX = -160.0, deltaScreenY = 0.0, aspectRatio = ratio
                )
                wFrame.useContents {
                    expect(kotlin.math.abs((size.width) - (960.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (540.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((origin.x + size.width) - (900.0)) <= (0.5)).toBe(true)
                    expect(kotlin.math.abs((origin.y + size.height) - (550.0)) <= (0.5)).toBe(true)
                }
                for (cornerEdge in listOf(
                    MacosNativeWindowHost.UndecoratedResizeEdge.NE,
                    MacosNativeWindowHost.UndecoratedResizeEdge.NW,
                    MacosNativeWindowHost.UndecoratedResizeEdge.SE,
                    MacosNativeWindowHost.UndecoratedResizeEdge.SW
                )) {
                    val dx = if (cornerEdge.right) 160.0 else -160.0
                    val dy = if (cornerEdge.top) 45.0 else -45.0
                    val cFrame = MacosNativeWindowHost.computeResizedWindowFrame(
                        start, cornerEdge, deltaScreenX = dx, deltaScreenY = dy, aspectRatio = ratio
                    )
                    cFrame.useContents {
                        expect(kotlin.math.abs((ratio) - (size.width / size.height)) <= (0.01)).toBe(true)
                        if (cornerEdge.left) expect(kotlin.math.abs((origin.x + size.width) - (900.0)) <= (0.5)).toBe(true) else expect(kotlin.math.abs((origin.x) - (100.0)) <= (0.5)).toBe(true)
                        if (cornerEdge.bottom) expect(kotlin.math.abs((origin.y + size.height) - (550.0)) <= (0.5)).toBe(true) else expect(kotlin.math.abs((origin.y) - (100.0)) <= (0.5)).toBe(true)
                    }
                }

                // 3. Full-bleed subviews & titlebar yield edge hitTest and preserve locked cursor during resize.
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(44f)
                    style.cursor = CssCursor.POINTER
                }
                val body = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    style.cursor = CssCursor.POINTER
                }
                val window = Window(title = "Edge HitTest & Cursor Lock", initialSize = Size(640, 360)).apply {
                    setUndecorated(true)
                    setContent(Container().apply {
                        addChild(titleBar)
                        addChild(body)
                    })
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val rootView = (hostWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                val delegate = (hostWin.delegate as? MacosWindowDelegate).also { expect(it).toBeNotNull() }!!
                val bodyView = ((body.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

                // Root view captures edge/corner hits directly over full-bleed subviews.
                expect(rootView.hitTestClientPoint(4.0, 4.0)).toEqual(rootView)
                expect(rootView.hitTestClientPoint(320.0, 4.0)).toEqual(rootView)
                expect(rootView.hitTestClientPoint(636.0, 180.0)).toEqual(rootView)

                // Edge mouseDown locks activeCustomResizeEdge and lockedResizeCursor.
                val winLocEdge = rootView.convertClientPointToWindow(636.0, 180.0)
                val downEv = (NSEvent.mouseEventWithType(
                        type = NSEventTypeLeftMouseDown,
                        location = winLocEdge,
                        modifierFlags = 0uL,
                        timestamp = 0.0,
                        windowNumber = hostWin.windowNumber,
                        context = null,
                        eventNumber = 0L,
                        clickCount = 1L,
                        pressure = 1f
                    )).also { expect(it).toBeNotNull() }!!
                rootView.mouseDown(downEv)
                val expectedEastCursor = MacosNativeWindowHost.resolveCursorForResizeEdge(MacosNativeWindowHost.UndecoratedResizeEdge.E).second
                expect(rootView.activeCustomResizeEdge).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.E)
                expect(rootView.lockedResizeCursor).toEqual(expectedEastCursor)

                // Subview cursorUpdate and root mouseMoved over POINTER body must NOT overwrite lockedResizeCursor.
                val innerMoveEv = (NSEvent.mouseEventWithType(
                        type = NSEventTypeMouseMoved,
                        location = rootView.convertClientPointToWindow(320.0, 200.0),
                        modifierFlags = 0uL,
                        timestamp = 1.0,
                        windowNumber = hostWin.windowNumber,
                        context = null,
                        eventNumber = 0L,
                        clickCount = 0L,
                        pressure = 0f
                    )).also { expect(it).toBeNotNull() }!!
                bodyView.cursorUpdate(innerMoveEv)
                expect(NSCursor.currentCursor).toEqual(expectedEastCursor)
                rootView.mouseMoved(innerMoveEv)
                expect(NSCursor.currentCursor).toEqual(expectedEastCursor)

                val upEv = (NSEvent.mouseEventWithType(
                        type = NSEventTypeLeftMouseUp,
                        location = winLocEdge,
                        modifierFlags = 0uL,
                        timestamp = 2.0,
                        windowNumber = hostWin.windowNumber,
                        context = null,
                        eventNumber = 0L,
                        clickCount = 1L,
                        pressure = 0f
                    )).also { expect(it).toBeNotNull() }!!
                rootView.mouseUp(upEv)
                expect(rootView.activeCustomResizeEdge).toEqual(MacosNativeWindowHost.UndecoratedResizeEdge.NONE)
                expect(rootView.lockedResizeCursor).toBeNull()

                // Native live-resize delegate hooks toggle isInNativeLiveResize cleanly.
                val notif = NSNotification(name = "LiveResize", `object` = hostWin, userInfo = null)
                delegate.windowWillStartLiveResize(notif)
                expect(rootView.isInNativeLiveResize).toBe(true)
                delegate.windowDidEndLiveResize(notif)
                expect(rootView.isInNativeLiveResize).toBe(false)

                window.close()
            }
    }


    it("dialogWindowCancelButtonClosesNativePanelAndClearsParentAndSession") {
        withInteractiveMacosHost { factory ->
                val ownerWindow = Window(title = "Owner", initialSize = Size(640, 400)).apply {
                    setContent(Container())
                }
                ownerWindow.show(factory)

                val cancelBtn = Button("Cancel")
                val dialog = DialogWindow(title = "Settings").apply {
                    setWindowSize(Size(420, 260))
                    setContent(
                        HStack(gapPx = 8).apply {
                            addChild(cancelBtn)
                        }
                    )
                }
                cancelBtn.onClick = {
                    dialog.close()
                }

                dialog.open(ownerWindow)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val dialogImpl = dialog.ensureNativeImpl() as MacosDialogWindowNativeImpl
                val panel = (MacosNativeWindowHost.dialogSessionNsWindow(dialogImpl)).also { expect(it).toBeNotNull() }!!
                expect(panel.isVisible()).toBe(true)
                expect(dialog.isWindowShown).toBe(true)
                expect(panel.parentWindow).toBeNotNull()

                val btnView = ((cancelBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? NSButton).also { expect(it).toBeNotNull() }!!
                btnView.performClick(null)

                expect(pumpUntil(timeoutMs = 1500L) {
                        !panel.isVisible() && !dialog.isWindowShown && MacosNativeWindowHost.dialogSessionNsWindow(dialogImpl) == null
                    }).toBe(true)
                expect(panel.isVisible()).toBe(false)
                expect(dialog.isWindowShown).toBe(false)
                expect(dialog.isVisible).toBe(false)
                expect(MacosNativeWindowHost.dialogSessionNsWindow(dialogImpl)).toBeNull()
                expect(panel.parentWindow).toBeNull()
                expect((dialogImpl.nativeWidget as MacosViewHandle).nsWindow).toBeNull()
                expect((dialogImpl.nativeWidget as MacosViewHandle).nsView).toBeNull()

                ownerWindow.close()
            }
    }


    it("topLeftDesktopCoordinatesRoundTripAndFullscreenDoesNotShiftWindowDownward") {
        withInteractiveMacosHost { factory ->
                // Pure coordinate conversion round-trip anchored to primary screen top.
                val cocoaRect = MacosNativeWindowHost.desktopTopLeftRectToCocoaRect(120, 80, 800.0, 450.0)
                val roundTrip = MacosNativeWindowHost.cocoaFrameToDesktopTopLeft(cocoaRect)
                expect(roundTrip.first).toEqual(120)
                expect(roundTrip.second).toEqual(80)

                val window = Window(title = "TopLeft RoundTrip", initialSize = Size(640, 360)).apply {
                    setUndecorated(true)
                    setWindowPosition(140, 90)
                    setContent(Container())
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                val winImpl = (window.ensureNativeImpl() as? MacosWindowNativeImpl).also { expect(it).toBeNotNull() }!!
                val delegate = (hostWin.delegate as? MacosWindowDelegate).also { expect(it).toBeNotNull() }!!
                val initialPos = MacosNativeWindowHost.cocoaFrameToDesktopTopLeft(hostWin.frame)
                expect(initialPos.first).toEqual(140)
                expect(initialPos.second).toEqual(90)
                expect(winImpl.getWindowPosition().x.toInt()).toEqual(140)
                expect(winImpl.getWindowPosition().y.toInt()).toEqual(90)

                // Simulated windowDidMove during fullscreen transition must NOT clobber saved top-left position.
                hostWin.markFullscreenTransitionWillChange()
                hostWin.setFrameTopLeftPoint(MacosNativeWindowHost.desktopTopLeftToCocoaTopLeft(0, 0))
                val notif = NSNotification(name = "DidMove", `object` = hostWin, userInfo = null)
                delegate.windowDidMove(notif)
                expect(winImpl.getWindowPosition().y.toInt()).toEqual(90)
                hostWin.onFullscreenTransitionFinished(succeeded = false, inFullscreenNow = false)

                // Restore explicit position, then exercise real fullscreen enter & exit if available.
                window.setWindowPosition(140, 90)
                hostWin.toggleFullScreen(null)
                expect(pumpUntil(timeoutMs = 2500L) { !hostWin.isTransitioningFullscreen }).toBe(true)
                if ((hostWin.styleMask and NSWindowStyleMaskFullScreen) != 0UL) {
                    hostWin.toggleFullScreen(null)
                    expect(pumpUntil(timeoutMs = 2500L) {
                            !hostWin.isTransitioningFullscreen && (hostWin.styleMask and NSWindowStyleMaskFullScreen) == 0UL
                        }).toBe(true)
                    MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                }

                val afterPos = MacosNativeWindowHost.cocoaFrameToDesktopTopLeft(hostWin.frame)
                expect(abs(afterPos.first - 140) <= 2).toBe(true)
                expect(abs(afterPos.second - 90) <= 2).toBe(true)

                window.close()
            }
    }


    it("translucentOverlayTitlebarScalesVisualEffectAlphaWhileOpaqueStaysUnchanged") {
        withInteractiveMacosHost { factory ->
                val blurFilter = CssFilter(blur = CssLength.px(18f))
                val translucentTitleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    style.width = CssLength.px(240f)
                    style.height = CssLength.px(32f)
                    style.backgroundColor = RgbaColor(20, 20, 24, 94)
                    style.backdropFilter = blurFilter
                }
                val higherOpacityTitleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    style.width = CssLength.px(240f)
                    style.height = CssLength.px(32f)
                    style.backgroundColor = RgbaColor(16, 18, 24, 173)
                    style.backdropFilter = blurFilter
                }
                val uncoloredTitleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    style.width = CssLength.px(240f)
                    style.height = CssLength.px(32f)
                    style.backdropFilter = blurFilter
                }
                val window = Window(title = "Vibrancy Alpha", initialSize = Size(320, 140)).apply {
                    setContent(Container().apply {
                        addChild(translucentTitleBar)
                        addChild(higherOpacityTitleBar)
                        addChild(uncoloredTitleBar)
                    })
                }
                window.show(factory)
                MacosNativeWindowHost.syncThemeAppearance(ThemeMode.DARK)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val transView = ((translucentTitleBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
                val higherView = ((higherOpacityTitleBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!
                val uncoloredView = ((uncoloredTitleBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosStyledContainerView).also { expect(it).toBeNotNull() }!!

                expect(transView.subviews.none { it is NSVisualEffectView }).toBe(true)
                expect(higherView.subviews.none { it is NSVisualEffectView }).toBe(true)
                expect(uncoloredView.subviews.none { it is NSVisualEffectView }).toBe(true)

                expect(transView.surfaceSupport.backdropUnderlayView).toBeNotNull()
                expect(higherView.surfaceSupport.backdropUnderlayView).toBeNotNull()
                expect(uncoloredView.surfaceSupport.backdropUnderlayView).toBeNotNull()

                expect(transView.surfaceSupport.tintOverlayView).toBeNotNull()
                expect(higherView.surfaceSupport.tintOverlayView).toBeNotNull()
                expect(uncoloredView.surfaceSupport.tintOverlayView).toBeNotNull()

                expect(transView.surfaceSupport.activeSurfaceSpec.backgroundColor).toEqual(RgbaColor(20, 20, 24, 94))
                expect(higherView.surfaceSupport.activeSurfaceSpec.backgroundColor).toEqual(RgbaColor(16, 18, 24, 173))
                expect(uncoloredView.surfaceSupport.activeSurfaceSpec.backgroundColor).toBeNull()

                window.close()
            }
    }


    it("presentationRectComputesContainPillarboxLetterboxCoverFillAndLegacyDefaults") {

        // 16:9 in 16:10 (1512x945) under CONTAIN -> top/bottom letterbox bars
        val letterbox = DesktopInteractiveSurfaceSpec.computePresentationRect(
            containerW = 1512.0,
            containerH = 945.0,
            srcW = 1920,
            srcH = 1080,
            aspectRatio = 16f / 9f,
            fitMode = ObjectFit.CONTAIN
        )
        expect(kotlin.math.abs((letterbox.dstX) - (0.0)) <= (1e-4)).toBe(true)
        expect(kotlin.math.abs((letterbox.dstY) - (47.25)) <= (0.05)).toBe(true)
        expect(kotlin.math.abs((letterbox.dstW) - (1512.0)) <= (1e-4)).toBe(true)
        expect(kotlin.math.abs((letterbox.dstH) - (850.5)) <= (0.05)).toBe(true)
        expect(letterbox.srcX).toEqual(0)
        expect(letterbox.srcY).toEqual(0)
        expect(letterbox.srcW).toEqual(1920)
        expect(letterbox.srcH).toEqual(1080)
        expect(letterbox.clippedDstX).toEqual(0)
        expect(letterbox.clippedDstY).toEqual(47)
        expect(letterbox.clippedDstW).toEqual(1512)
        expect(letterbox.clippedDstH).toEqual(851)

        // 16:9 in 21:9 (2560x1080) under CONTAIN -> left/right pillarbox bars
        val pillarbox = DesktopInteractiveSurfaceSpec.computePresentationRect(
            containerW = 2560.0,
            containerH = 1080.0,
            srcW = 1920,
            srcH = 1080,
            aspectRatio = 16f / 9f,
            fitMode = ObjectFit.CONTAIN
        )
        expect(kotlin.math.abs((pillarbox.dstX) - (320.0)) <= (0.05)).toBe(true)
        expect(kotlin.math.abs((pillarbox.dstY) - (0.0)) <= (1e-4)).toBe(true)
        expect(kotlin.math.abs((pillarbox.dstW) - (1920.0)) <= (0.05)).toBe(true)
        expect(kotlin.math.abs((pillarbox.dstH) - (1080.0)) <= (1e-4)).toBe(true)
        expect(pillarbox.clippedDstX).toEqual(320)
        expect(pillarbox.clippedDstY).toEqual(0)
        expect(pillarbox.clippedDstW).toEqual(1920)
        expect(pillarbox.clippedDstH).toEqual(1080)

        // 4:3 contentAspectRatio override on 1920x1080 buffer in 1512x945 under CONTAIN -> pillarbox
        val anamorphicSpec = DesktopInteractiveSurfaceSpec(
            surfaceWidth = { 1920 },
            surfaceHeight = { 1080 },
            swapCount = { 1L },
            contentFitMode = { ObjectFit.CONTAIN },
            contentAspectRatio = { 4f / 3f }
        )
        val anamorphic = DesktopInteractiveSurfaceSpec.computePresentationRect(
            containerW = 1512.0,
            containerH = 945.0,
            srcW = 1920,
            srcH = 1080,
            spec = anamorphicSpec
        )
        expect(kotlin.math.abs((anamorphic.dstX) - (126.0)) <= (0.05)).toBe(true)
        expect(kotlin.math.abs((anamorphic.dstY) - (0.0)) <= (1e-4)).toBe(true)
        expect(kotlin.math.abs((anamorphic.dstW) - (1260.0)) <= (0.05)).toBe(true)
        expect(kotlin.math.abs((anamorphic.dstH) - (945.0)) <= (1e-4)).toBe(true)

        // COVER overflow in 1512x945 for 16:9 -> horizontal overflow + cropped srcX/srcW
        val cover = DesktopInteractiveSurfaceSpec.computePresentationRect(
            containerW = 1512.0,
            containerH = 945.0,
            srcW = 1920,
            srcH = 1080,
            aspectRatio = 16f / 9f,
            fitMode = ObjectFit.COVER
        )
        expect(kotlin.math.abs((cover.dstX) - (-84.0)) <= (0.05)).toBe(true)
        expect(kotlin.math.abs((cover.dstY) - (0.0)) <= (1e-4)).toBe(true)
        expect(kotlin.math.abs((cover.dstW) - (1680.0)) <= (0.05)).toBe(true)
        expect(kotlin.math.abs((cover.dstH) - (945.0)) <= (1e-4)).toBe(true)
        expect(cover.clippedDstX).toEqual(0)
        expect(cover.clippedDstY).toEqual(0)
        expect(cover.clippedDstW).toEqual(1512)
        expect(cover.clippedDstH).toEqual(945)
        expect(cover.srcX).toEqual(96)
        expect(cover.srcY).toEqual(0)
        expect(cover.srcW).toEqual(1728)
        expect(cover.srcH).toEqual(1080)

        // FILL stretches to full bounds
        val fill = DesktopInteractiveSurfaceSpec.computePresentationRect(
            containerW = 1512.0,
            containerH = 945.0,
            srcW = 1920,
            srcH = 1080,
            aspectRatio = 16f / 9f,
            fitMode = ObjectFit.FILL
        )
        expect(kotlin.math.abs((fill.dstX) - (0.0)) <= (1e-4)).toBe(true)
        expect(kotlin.math.abs((fill.dstY) - (0.0)) <= (1e-4)).toBe(true)
        expect(kotlin.math.abs((fill.dstW) - (1512.0)) <= (1e-4)).toBe(true)
        expect(kotlin.math.abs((fill.dstH) - (945.0)) <= (1e-4)).toBe(true)
        expect(fill.srcX).toEqual(0)
        expect(fill.srcY).toEqual(0)
        expect(fill.srcW).toEqual(1920)
        expect(fill.srcH).toEqual(1080)

        // Legacy Canvas3D spec (preferHardwareStretchBlit = true, defaultAspectRatio = null) -> FILL
        val canvas3dSpec = DesktopInteractiveSurfaceSpec(
            surfaceWidth = { 800 },
            surfaceHeight = { 600 },
            swapCount = { 1L },
            preferHardwareStretchBlit = true,
            defaultAspectRatio = null
        )
        expect(canvas3dSpec.resolveContentFitMode()).toEqual(ObjectFit.FILL)
        expect(canvas3dSpec.shouldPaintBlackBackdrop()).toBe(false)

        // Legacy WindowsOverlayFlickerTest spec (preferHardwareStretchBlit = true, defaultAspectRatio = 16/9) -> CONTAIN
        val legacyVideoSpec = DesktopInteractiveSurfaceSpec(
            surfaceWidth = { 1920 },
            surfaceHeight = { 1080 },
            swapCount = { 1L },
            preferHardwareStretchBlit = true,
            suppressDefaultBorder = true,
            defaultAspectRatio = 16f / 9f
        )
        expect(legacyVideoSpec.resolveContentFitMode()).toEqual(ObjectFit.CONTAIN)
        expect(legacyVideoSpec.shouldPaintBlackBackdrop()).toBe(true)

    }


    it("macosInteractiveSurfacePaintsLetterboxPillarboxAndUpdatesFitModeWhilePaused") {
        withInteractiveMacosHost { factory ->
                val srcW = 320
                val srcH = 180
                // Solid bright blue in BGRA (B=255, G=140, R=20, A=255)
                val frameBgra = ByteArray(srcW * srcH * 4)
                for (i in 0 until (srcW * srcH)) {
                    val off = i * 4
                    frameBgra[off] = 255.toByte()
                    frameBgra[off + 1] = 140.toByte()
                    frameBgra[off + 2] = 20.toByte()
                    frameBgra[off + 3] = 255.toByte()
                }

                var fitMode = ObjectFit.CONTAIN
                var aspectOverride: Float? = 16f / 9f
                val swap = 1L

                val stageContainer = Container().apply {
                    style.apply {
                        width = CssLength.PERCENT_100
                        height = CssLength.PERCENT_100
                    }
                }
                val window = Window(title = "Video Presentation", initialSize = Size(800, 500)).apply {
                    setUndecorated(true)
                    setContent(stageContainer)
                }
                window.show(factory)
                try {
                    MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                    val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                    val stageNative = stageContainer.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
                    DesktopInteractiveSurfaceSpec(
                        surfaceWidth = { srcW },
                        surfaceHeight = { srcH },
                        swapCount = { swap },
                        captureBgra = { frameBgra },
                        suppressDefaultBorder = true,
                        contentFitMode = { fitMode },
                        contentAspectRatio = { aspectOverride }
                    ).attachTo(stageNative)

                    val shotContain = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, 800, 500)).also { expect(it).toBeNotNull() }!!
                val surfaceView = ((stageNative as MacosViewHandle).nsView
                        ?.subviews
                        ?.filterIsInstance<MacosInteractiveSurfaceView>()
                        ?.firstOrNull()).also { expect(it).toBeNotNull() }!!

                surfaceView.currentSurfaceContentLayerFrame().useContents {
                    expect(kotlin.math.abs((origin.x) - (0.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((origin.y) - (25.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.width) - (800.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (450.0)) <= (0.1)).toBe(true)
                }

                fun pixelRgb(bytes: ByteArray, width: Int, x: Int, y: Int): Triple<Int, Int, Int> {
                    val off = (y * width + x) * 4
                    return Triple(
                        bytes[off].toInt() and 0xFF,
                        bytes[off + 1].toInt() and 0xFF,
                        bytes[off + 2].toInt() and 0xFF
                    )
                }

                val topBar = pixelRgb(shotContain.bytes, shotContain.width, 400, 5)
                val bottomBar = pixelRgb(shotContain.bytes, shotContain.width, 400, 495)
                val centerContain = pixelRgb(shotContain.bytes, shotContain.width, 400, 250)
                expect(topBar).toEqual(Triple(0, 0, 0))
                expect(bottomBar).toEqual(Triple(0, 0, 0))
                expect(centerContain.first in 0..40 && centerContain.second in 120..160 && centerContain.third >= 235).toBe(true)

                // Resize to ultrawide 1000x400 -> left/right pillarbox black bars
                window.setWindowSize(Size(1000, 400))
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                val shotPillar = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, 1000, 400)).also { expect(it).toBeNotNull() }!!
                surfaceView.currentSurfaceContentLayerFrame().useContents {
                    expect(kotlin.math.abs((origin.x) - (144.44)) <= (0.2)).toBe(true)
                    expect(kotlin.math.abs((origin.y) - (0.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.width) - (711.11)) <= (0.2)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (400.0)) <= (0.1)).toBe(true)
                }
                val leftBar = pixelRgb(shotPillar.bytes, shotPillar.width, 5, 200)
                val rightBar = pixelRgb(shotPillar.bytes, shotPillar.width, 995, 200)
                val centerPillar = pixelRgb(shotPillar.bytes, shotPillar.width, 500, 200)
                expect(leftBar).toEqual(Triple(0, 0, 0))
                expect(rightBar).toEqual(Triple(0, 0, 0))
                expect(centerPillar.first in 0..40 && centerPillar.second in 120..160 && centerPillar.third >= 235).toBe(true)

                // Toggle fitMode to COVER and FILL while paused (swapCount unchanged) and verify immediate layer frame updates
                fitMode = ObjectFit.COVER
                expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(false)
                surfaceView.currentSurfaceContentLayerFrame().useContents {
                    expect(kotlin.math.abs((origin.x) - (0.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((origin.y) - (-81.25)) <= (0.2)).toBe(true)
                    expect(kotlin.math.abs((size.width) - (1000.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (562.5)) <= (0.2)).toBe(true)
                }
                val shotCover = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, 1000, 400)).also { expect(it).toBeNotNull() }!!
                val coverCorner = pixelRgb(shotCover.bytes, shotCover.width, 5, 5)
                expect(coverCorner.first in 0..40 && coverCorner.second in 120..160 && coverCorner.third >= 235).toBe(true)

                fitMode = ObjectFit.FILL
                expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(false)
                surfaceView.currentSurfaceContentLayerFrame().useContents {
                    expect(kotlin.math.abs((origin.x) - (0.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((origin.y) - (0.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.width) - (1000.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (400.0)) <= (0.1)).toBe(true)
                }

                // Update contentAspectRatio while paused -> immediate CONTAIN re-layout
                fitMode = ObjectFit.CONTAIN
                aspectOverride = 4f / 3f
                expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(false)
                surfaceView.currentSurfaceContentLayerFrame().useContents {
                    expect(kotlin.math.abs((origin.x) - (233.33)) <= (0.2)).toBe(true)
                    expect(kotlin.math.abs((origin.y) - (0.0)) <= (0.1)).toBe(true)
                    expect(kotlin.math.abs((size.width) - (533.33)) <= (0.2)).toBe(true)
                    expect(kotlin.math.abs((size.height) - (400.0)) <= (0.1)).toBe(true)
                }

                } finally {
                    window.close()
                }
            }
    }


    it("macosInteractiveSurfaceUsesIoSurfaceWithoutPerFrameCgImageAndSkipsRedundantStageRedrawCapture") {
        withInteractiveMacosHost { factory ->
                val srcW = 64
                val srcH = 36
                val byteSize = srcW * srcH * 4
                val rawPtr = nativeHeap.allocArray<ByteVar>(byteSize)
                var swap = 0L
                var acquireCalls = 0

                val stageContainer = Container().apply {
                    style.apply {
                        width = CssLength.PERCENT_100
                        height = CssLength.PERCENT_100
                    }
                }
                val window = Window(title = "IOSurface Video Path", initialSize = Size(320, 180)).apply {
                    setUndecorated(true)
                    setContent(stageContainer)
                }
                try {
                    // Fill BGRA with 0 alpha to verify ignoreAlpha forces opaque alpha=0xFF in IOSurface
                    for (i in 0 until (srcW * srcH)) {
                        val off = i * 4
                        rawPtr[off] = 240.toByte()     // B
                        rawPtr[off + 1] = 100.toByte() // G
                        rawPtr[off + 2] = 30.toByte()  // R
                        rawPtr[off + 3] = 0.toByte()   // A
                    }

                    window.show(factory)
                    MacosNativeWindowHost.pumpVisualWindowEvents(24L)

                    val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                    val stageNative = stageContainer.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
                    DesktopInteractiveSurfaceSpec(
                        surfaceWidth = { srcW },
                        surfaceHeight = { srcH },
                        swapCount = { swap },
                        acquireBgraPtr = {
                            if (swap <= 0L) {
                                Pair(null, 0)
                            } else {
                                acquireCalls++
                                rawPtr to byteSize
                            }
                        },
                        suppressDefaultBorder = true,
                        contentFitMode = { ObjectFit.CONTAIN },
                        contentAspectRatio = { 16f / 9f }
                    ).attachTo(stageNative)
                    DesktopNativeWidget.globalLayoutMutationVersion++
                    MacosNativeWindowHost.invalidateAllWindows(stageOnly = false)
                    MacosNativeWindowHost.forceSynchronousPaint(stageOnly = false)
                    MacosNativeWindowHost.pumpVisualWindowEvents(24L)

                    val surfaceView = ((stageNative as MacosViewHandle).nsView
                            ?.subviews
                            ?.filterIsInstance<MacosInteractiveSurfaceView>()
                            ?.firstOrNull()).also { expect(it).toBeNotNull() }!!

                    // Initial upload + advance across multiple swaps to exercise ring reuse
                    swap = 1L
                    expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(true)
                    expect(surfaceView.activeSlotUsesIoSurface).toBe(true)
                    expect(surfaceView.cgImageBuildCount).toEqual(0)

                    for (nextSwap in 2L..7L) {
                        swap = nextSwap
                        expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(true)
                    }
                    expect(acquireCalls).toEqual(7)
                    expect(surfaceView.ringAllocationCount).toEqual(3)
                    expect(surfaceView.ringSlotReuseCount >= 4).toBe(true)
                    expect(surfaceView.cgImageBuildCount).toEqual(0)

                    // Steady-state calls at unchanged swapCount and bounds must skip both capture and CATransaction bounds sync
                    val commitsBeforeSteady = surfaceView.layerBoundsSyncCommitCount
                    repeat(5) {
                        expect(surfaceView.presentLatestFrame(forceRefresh = false)).toBe(false)
                    }
                    expect(acquireCalls).toEqual(7)
                    expect(surfaceView.layerBoundsSyncCommitCount).toEqual(commitsBeforeSteady)

                    // requestStageRedraw() (triggered by HUD progress ticks) must NOT re-capture unchanged swapCount
                    MacosNativeWindowHost.requestStageRedraw()
                    MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                    expect(acquireCalls).toEqual(7)

                    // Lazy CGImage snapshot path (used by screenshots) must render opaque blue pixels from the active IOSurface
                    val lazyCg = (surfaceView.currentCgImage()).also { expect(it).toBeNotNull() }!!
                    expect(platform.CoreGraphics.CGImageGetWidth(lazyCg)).toEqual(srcW.toULong())
                    expect(surfaceView.cgImageBuildCount).toEqual(1)

                    val shot = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, 320, 180)).also { expect(it).toBeNotNull() }!!
                    val off = (90 * shot.width + 160) * 4
                    val r = shot.bytes[off].toInt() and 0xFF
                    val g = shot.bytes[off + 1].toInt() and 0xFF
                    val b = shot.bytes[off + 2].toInt() and 0xFF
                    val a = shot.bytes[off + 3].toInt() and 0xFF
                    expect(r in 15..55 && g in 80..120 && b >= 220 && a == 255).toBe(true)
                } finally {
                    window.close()
                    nativeHeap.free(rawPtr)
                }
            }
    }


    it("overlayFadeOutWithFollowUpCursorClassNeverFlickersAlphaOrNativeTitlebarToZero") {
        withInteractiveMacosHost { factory ->
                val scheduler = object : DefaultAnimationNativeImpl() {}
                val prevScheduler = Animator.customScheduler
                SystemCssAnimationController.clear()
                Animator.customScheduler = scheduler
                BlinkStyleEngine.ensureInstalled()
                SystemCssAnimationController.ensureInstalled()

                val sheet = CssStyleSheet.parse(
                    """
                    @keyframes overlayFadeOut {
                        0% { opacity: 1; }
                        100% { opacity: 0; }
                    }
                    @keyframes overlayFadeIn {
                        0% { opacity: 0; }
                        100% { opacity: 1; }
                    }
                    .overlay-fading-root {
                        opacity: 1;
                        animation: overlayFadeIn 200ms ease-out forwards;
                    }
                    .overlay-fading-root.hidden {
                        opacity: 0;
                        pointer-events: none;
                        animation: overlayFadeOut 200ms ease-in forwards;
                    }
                    .overlay-fading-root.hidden.hud-cursor-hidden {
                        cursor: none;
                    }
                    """.trimIndent()
                )

                val titleLabel = Text("Overlay Title").apply {
                    id = "overlay-titlebar-title"
                }
                val closeTrafficBtn = StyledContainer().apply {
                    id = "overlay-traffic-close"
                    setAttribute("data-window-chrome-role", WindowChromeRole.CLOSE_BUTTON.attributeValue)
                    style.width = CssLength.px(12f)
                    style.height = CssLength.px(12f)
                }
                val controlsGroup = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.CONTROLS_GROUP.attributeValue)
                    addChild(closeTrafficBtn)
                }
                val titleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-native-titlebar-controls", "false")
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.px(480f)
                    style.height = CssLength.px(32f)
                    addChild(controlsGroup)
                    addChild(titleLabel)
                }
                val overlayRoot = StyledContainer("overlay-fading-root").apply {
                    addClass("overlay-fading-root")
                    addChild(titleBar)
                }
                val window = Window(title = "Overlay Fade Stability", initialSize = Size(480, 270)).apply {
                    setUndecorated(true)
                    setContent(Container().apply { addChild(overlayRoot) })
                }

                try {
                    window.show(factory)
                    MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                    val hostWin = (MacosNativeWindowHost.activeNsWindow as? MacosHostWindow).also { expect(it).toBeNotNull() }!!
                    expect(hostWin.styleMask).toEqual(UNDECORATED_WINDOWED_STYLE_MASK)
                    val overlayView = ((overlayRoot.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                    val titleBarView = ((titleBar.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                    val titleLabelView = ((titleLabel.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                    val trafficCloseView = ((closeTrafficBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

                    fun effectiveOpacity(view: NSView): Double {
                        var alpha = 1.0
                        var cur: NSView? = view
                        while (cur != null) {
                            if (cur.isHidden()) return 0.0
                            alpha *= cur.alphaValue.coerceIn(0.0, 1.0)
                            if (cur === overlayView) break
                            cur = cur.superview
                        }
                        return alpha
                    }

                    sheet.applyToTree(overlayRoot)
                    Animator.advanceTimeBy(250.0)
                    MacosNativeWindowHost.pumpVisualWindowEvents(32L)

                    expect(kotlin.math.abs((overlayView.alphaValue) - (1.0)) <= (1e-3)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(titleBarView)) - (1.0)) <= (1e-3)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(titleLabelView)) - (1.0)) <= (1e-3)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(trafficCloseView)) - (1.0)) <= (1e-3)).toBe(true)

                    // Trigger fade-out + immediate follow-up cursor-hidden class mutation at t=0
                    overlayRoot.addClass("hidden")
                    expect(kotlin.math.abs((overlayRoot.animatedOpacity) - (1f)) <= (0.001f)).toBe(true)
                    MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                    expect(kotlin.math.abs((overlayView.alphaValue) - (1.0)) <= (1e-3)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(titleLabelView)) - (1.0)) <= (1e-3)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(trafficCloseView)) - (1.0)) <= (1e-3)).toBe(true)

                    overlayRoot.addClass("hud-cursor-hidden")
                    expect(kotlin.math.abs((overlayRoot.animatedOpacity) - (1f)) <= (0.001f)).toBe(true)
                    MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                    expect(kotlin.math.abs((overlayView.alphaValue) - (1.0)) <= (1e-3)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(titleLabelView)) - (1.0)) <= (1e-3)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(trafficCloseView)) - (1.0)) <= (1e-3)).toBe(true)

                    // Advance mid-fade: titleLabel and traffic lights inside .overlay-fading-root interpolate smoothly in lockstep
                    Animator.advanceTimeBy(100.0)
                    MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                    val midAlpha = overlayView.alphaValue
                    expect(midAlpha in 0.1..0.9).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(titleBarView)) - (midAlpha)) <= (0.05)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(titleLabelView)) - (midAlpha)) <= (0.05)).toBe(true)
                    expect(kotlin.math.abs((effectiveOpacity(trafficCloseView)) - (midAlpha)) <= (0.05)).toBe(true)

                    overlayRoot.removeClass("hud-cursor-hidden")
                    MacosNativeWindowHost.pumpVisualWindowEvents(24L)
                    expect(kotlin.math.abs((overlayView.alphaValue) - (midAlpha)) <= (0.02)).toBe(true)

                    // Complete fade-out
                    Animator.advanceTimeBy(150.0)
                    MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                    expect(kotlin.math.abs((overlayView.alphaValue) - (0.0)) <= (1e-3)).toBe(true)
                    expect(effectiveOpacity(titleBarView) <= 0.01).toBe(true)
                    expect(effectiveOpacity(titleLabelView) <= 0.01).toBe(true)
                    expect(effectiveOpacity(trafficCloseView) <= 0.01).toBe(true)
                } finally {
                    window.close()
                    SystemCssAnimationController.clear()
                    Animator.cancelAllAnimations()
                    Animator.customScheduler = prevScheduler
                    scheduler.dispose()
                }
            }
    }


    it("ownedFragmentDialogRendersInOwnPanelWithoutStealingRootViewOrVBlankLag") {
        withInteractiveMacosHost { factory ->
                val frameBytes = ByteArray(320 * 180 * 4)
                val stageContainer = Container("stage-surface", "w-100 h-100")
                val ownerTitleBar = StyledContainer().apply {
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-native-titlebar-controls", "true")
                    setAttribute("data-titlebar-enabled", "true")
                    setAttribute("data-titlebar-active", "true")
                    style.width = CssLength.px(960f)
                    style.height = CssLength.px(32f)
                }
                val ownerOverlayRoot = StyledContainer("owner-overlay").apply {
                    addChild(ownerTitleBar)
                }
                val ownerRoot = Container("owner-root", "w-100 h-100").apply {
                    addChild(stageContainer)
                    addChild(ownerOverlayRoot)
                }
                val ownerWindow = Window(title = "Owner Stage Window", initialSize = Size(960, 600)).apply {
                    setUndecorated(true)
                    setContent(ownerRoot)
                }

                val scrollSelect = Select(
                    options = listOf(
                        SelectOption("auto", "Automatic"),
                        SelectOption("manual", "Manual")
                    ),
                    selectedValue = "auto"
                )
                val infoText = Text("Receiver configuration details")
                val scrollInner = VStack(gapPx = 8).apply {
                    addClass("w-100")
                    addChild(scrollSelect)
                    addChild(infoText)
                }
                val scrollView = ScrollView().apply {
                    addClass("w-100")
                    addChild(scrollInner)
                }
                val cancelBtn = Button("Cancel")
                val saveBtn = Button("Save")
                val footer = HStack(gapPx = 8).apply {
                    addClass("w-100")
                    addChild(cancelBtn)
                    addChild(saveBtn)
                }
                val fragmentRootStack = VStack(gapPx = 12).apply {
                    addClass("w-100")
                    addClass("h-100")
                    addChild(scrollView, weight = 1f)
                    addChild(footer)
                }
                val settingsFragment = Fragment().apply {
                    addClass("w-100")
                    addClass("h-100")
                    addChild(fragmentRootStack)
                }
                val fragmentContainer = FragmentContainer().apply {
                    addClass("w-100")
                    addClass("h-100")
                }
                val dialog = DialogWindow(title = "Receiver Settings").apply {
                    setWindowSize(Size(640, 560))
                    setMinWindowSize(Size(480, 420))
                    setContent(fragmentContainer)
                }
                fragmentContainer.setFragment(settingsFragment)

                fun containsViewRecursively(root: NSView, target: NSView): Boolean {
                    if (root === target) return true
                    for (sub in root.subviews) {
                        val child = sub as? NSView ?: continue
                        if (containsViewRecursively(child, target)) return true
                    }
                    return false
                }

                try {
                    ownerWindow.show(factory)
                    val stageNative = stageContainer.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
                    DesktopInteractiveSurfaceSpec(
                        surfaceWidth = { 320 },
                        surfaceHeight = { 180 },
                        swapCount = { 1L },
                        captureBgra = { frameBytes },
                        suppressDefaultBorder = true
                    ).attachTo(stageNative)
                    DesktopNativeWidget.globalLayoutMutationVersion++
                    MacosNativeWindowHost.invalidateAllWindows(stageOnly = false)
                    MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                    dialog.open(ownerWindow)

                    val ownerWinImpl = ownerWindow.ensureNativeImpl() as MacosWindowNativeImpl
                    val dialogImpl = dialog.ensureNativeImpl() as MacosDialogWindowNativeImpl
                    val ownerSession = (MacosNativeWindowHost.windowSessionForTest(ownerWinImpl)).also { expect(it).toBeNotNull() }!!
                    val dialogSession = (MacosNativeWindowHost.dialogSessionForTest(dialogImpl)).also { expect(it).toBeNotNull() }!!
                    val panel = (dialogSession.nsWindow as? NSPanel).also { expect(it).toBeNotNull() }!!
                    val ownerNsWin = ownerSession.nsWindow

                    fun verifyDialogPanelHierarchyAndBounds(phase: String) {
                        expect(ownerWinImpl.rawChildImplsSnapshot().none { it === dialogImpl }).toBe(true)
                        expect(panel.contentView == dialogSession.rootView).toBe(true)
                        expect(dialogSession.rootView.window == panel).toBe(true)
                        expect(dialogSession.titleBarInsetTopPx).toEqual(0)
                        expect(dialogSession.rootView.subviews.isNotEmpty()).toBe(true)

                        val scrollNsView = ((scrollView.ensureNativeImpl()?.nativeWidget as? MacosViewHandle)?.nsView as? NSScrollView).also { expect(it).toBeNotNull() }!!
                        val selectNsView = ((scrollSelect.ensureNativeImpl()?.nativeWidget as? MacosViewHandle)?.nsView as? NSPopUpButton).also { expect(it).toBeNotNull() }!!
                        val cancelNsView = ((cancelBtn.ensureNativeImpl()?.nativeWidget as? MacosViewHandle)?.nsView as? NSButton).also { expect(it).toBeNotNull() }!!
                        val saveNsView = ((saveBtn.ensureNativeImpl()?.nativeWidget as? MacosViewHandle)?.nsView as? NSButton).also { expect(it).toBeNotNull() }!!

                        for (descView in listOf<NSView>(scrollNsView, selectNsView, cancelNsView, saveNsView)) {
                            expect(descView.window == panel).toBe(true)
                            expect(descView.window == ownerNsWin).toBe(false)
                            descView.bounds.useContents {
                                expect(size.width > 0.0 && size.height > 0.0).toBe(true)
                            }
                        }

                        expect(containsViewRecursively(ownerSession.rootView, dialogSession.rootView)).toBe(false)
                        for (descView in listOf<NSView>(scrollNsView, selectNsView, cancelNsView, saveNsView)) {
                            expect(containsViewRecursively(ownerSession.rootView, descView)).toBe(false)
                        }

                        panel.contentMinSize.useContents {
                            expect(width >= 480.0).toBe(true)
                            expect(height >= 420.0).toBe(true)
                        }
                    }

                    verifyDialogPanelHierarchyAndBounds("immediate")
                    MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                    verifyDialogPanelHierarchyAndBounds("afterPump")

                    MacosNativeWindowHost.resetFrameMetrics()
                    val collectsBefore = dialogSession.stageViewCollectCountForTest
                    repeat(10) {
                        MacosNativeWindowHost.onAnimatorVBlankTick()
                    }
                    MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                    expect(dialogSession.stageViewCollectCountForTest).toEqual(collectsBefore)
                    expect(panel.contentView == dialogSession.rootView).toBe(true)
                    expect(dialogSession.rootView.window == panel).toBe(true)
                    expect(MacosNativeWindowHost.getFrameMetricsSnapshot().fullWindowPaints <= 2L).toBe(true)

                    dialog.setWindowSize(Size(720, 600))
                    MacosNativeWindowHost.pumpVisualWindowEvents(48L)
                    expect(dialogSession.currentClientSize()).toEqual(720 to 600)
                } finally {
                    if (dialog.isWindowShown) {
                        dialog.close()
                    }
                    if (ownerWindow.isWindowShown) {
                        ownerWindow.close()
                    }
                }
            }
    }
}
