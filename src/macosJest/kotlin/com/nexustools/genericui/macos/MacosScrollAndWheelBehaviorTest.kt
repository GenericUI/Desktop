@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosScrollViewNativeImpl
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSCursor
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeMouseMoved
import platform.AppKit.NSScrollView
import platform.AppKit.NSView
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGEventCreateScrollWheelEvent2
import platform.CoreGraphics.kCGScrollEventUnitPixel
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect
import platform.Foundation.NSThread
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import kotlin.math.abs
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect

private class RecordingCursorView(
    owner: DesktopBaseNativeImpl<*>,
    frameRect: CValue<NSRect>
) : NSView(frameRect) {
    val controller = MacosViewInteractionController(owner, this)
    val recordedRects = mutableListOf<Pair<List<Double>, NSCursor>>()

    override fun isFlipped(): Boolean = true

    override fun resetCursorRects() {
        recordedRects.clear()
        controller.applyCursorRects()
    }

    override fun addCursorRect(rect: CValue<NSRect>, cursor: NSCursor) {
        val coords = rect.useContents { listOf(origin.x, origin.y, size.width, size.height) }
        recordedRects.add(coords to cursor)
        super.addCursorRect(rect, cursor)
    }

    override fun cursorUpdate(event: NSEvent) {
        controller.handleCursorUpdate(event)
    }

    override fun mouseMoved(event: NSEvent) {
        controller.handleMouseMoved(event)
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
private fun createScrollWheelEvent(deltaY: Int): NSEvent {
    val cgEvent = (CGEventCreateScrollWheelEvent2(
            source = null,
            units = kCGScrollEventUnitPixel,
            wheelCount = 1u,
            wheel1 = deltaY,
            wheel2 = 0,
            wheel3 = 0
        )).also { expect(it).toBeNotNull() }!!
    return try {
        NSEvent.eventWithCGEvent(cgEvent).also { expect(it).toBeNotNull() }!!
    } finally {
        CFRelease(cgEvent)
    }
}

@JestSuite
val macosScrollAndWheelBehaviorSuite: JestSuiteNode = jestSuite("MacosScrollAndWheelBehaviorTest") {

    it("scrollViewWithTallNestedVStackExpandsDocumentViewAndConfiguresScrollers") {
        withInteractiveMacosHost { factory ->
                val nestedStack = VStack(gapPx = 8).apply {
                    style.width = CssLength.percent(100f)
                    repeat(6) {
                        addChild(Container().apply {
                            style.width = CssLength.percent(100f)
                            style.height = CssLength.px(44f)
                        })
                    }
                }
                val outerStack = VStack(gapPx = 8).apply {
                    addClass("h-100")
                    style.width = CssLength.percent(100f)
                    repeat(12) {
                        addChild(Container().apply {
                            style.width = CssLength.percent(100f)
                            style.height = CssLength.px(44f)
                        })
                    }
                    addChild(nestedStack)
                }
                val scrollView = ScrollView().apply {
                    addClass("h-100")
                    style.width = CssLength.percent(100f)
                    addChild(outerStack)
                }

                val window = Window(title = "ScrollView Overflow", initialSize = Size(420, 260)).apply {
                    setContent(Container().apply {
                        addClass("w-100", "h-100")
                        addChild(scrollView)
                    })
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val scrollImpl = (scrollView.ensureNativeImpl() as? MacosScrollViewNativeImpl).also { expect(it).toBeNotNull() }!!
                val sv = (scrollImpl.nativeWidget.nsView as? NSScrollView).also { expect(it).toBeNotNull() }!!
                val docView = (sv.documentView).also { expect(it).toBeNotNull() }!!

                val (docW, docH) = docView.frame.useContents { size.width to size.height }
                expect(docH > 260.0).toBe(true)
                expect(docH >= 850.0).toBe(true)
                expect(docW <= 420.5).toBe(true)
                expect(sv.hasVerticalScroller).toBe(true)
                expect(sv.hasHorizontalScroller).toBe(false)

                val nestedImpl = (nestedStack.ensureNativeImpl() as? DesktopBaseNativeImpl<*>).also { expect(it).toBeNotNull() }!!
                expect(nestedImpl.nativeWidget.bounds.height >= 280).toBe(true)

                val nestedPref = (nestedImpl as MacosContainerNativeImpl).measureIntrinsicSize(400f, null)
                expect(nestedPref.height >= 280).toBe(true)

                scrollView.scrollTo(0, 140)
                GenericUiThreading.flushAllQueues()
                val clipOriginY = sv.contentView().bounds.useContents { origin.y }
                expect(abs(clipOriginY - 140.0) <= 1.0).toBe(true)
                expect(scrollImpl.currentScrollY()).toEqual(140)

                window.close()
            }
    }


    it("scrollWheelOnChildViewsBubblesToScrollViewUnlessOnWheelConsumed") {
        withInteractiveMacosHost { factory ->
                val plainContainer = Container().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(120f)
                }
                val styledContainer = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(120f)
                }
                val styledComponent = StyledComponent().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(120f)
                }
                val styledButton = StyledButton("Button").apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(120f)
                }
                val filler = Container().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.px(420f)
                }
                val stack = VStack(gapPx = 8).apply {
                    style.width = CssLength.percent(100f)
                    addChild(plainContainer)
                    addChild(styledContainer)
                    addChild(styledComponent)
                    addChild(styledButton)
                    addChild(filler)
                }
                val scrollView = ScrollView().apply {
                    addClass("h-100")
                    style.width = CssLength.percent(100f)
                    addChild(stack)
                }

                val window = Window(title = "Wheel Bubbling", initialSize = Size(420, 240)).apply {
                    setContent(Container().apply {
                        addClass("w-100", "h-100")
                        addChild(scrollView)
                    })
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val scrollImpl = (scrollView.ensureNativeImpl() as? MacosScrollViewNativeImpl).also { expect(it).toBeNotNull() }!!
                val sv = (scrollImpl.nativeWidget.nsView as? NSScrollView).also { expect(it).toBeNotNull() }!!
                val docView = (sv.documentView).also { expect(it).toBeNotNull() }!!
                val clipView = sv.contentView()

                val plainView = ((plainContainer.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val styledContainerView = ((styledContainer.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val styledComponentView = ((styledComponent.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
                val styledButtonView = ((styledButton.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

                val leafSurfaceHandle = createMacosInteractiveSurfaceHandle("wheel-test-surface")
                val leafSurfaceView = MacosInteractiveSurfaceView(
                    surfaceWidget = leafSurfaceHandle,
                    frameRect = NSMakeRect(0.0, 0.0, 100.0, 40.0)
                )
                docView.addSubview(leafSurfaceView)

                val wheelDownEvent = createScrollWheelEvent(deltaY = -40)
                val childViews = listOf(
                    plainView,
                    styledContainerView,
                    styledComponentView,
                    styledButtonView,
                    leafSurfaceView
                )
                for (childView in childViews) {
                    val prevY = clipView.bounds.useContents { origin.y }
                    childView.scrollWheel(wheelDownEvent)
                    val nextY = clipView.bounds.useContents { origin.y }
                    expect(nextY > prevY).toBe(true)
                }

                var wheelCallbackCount = 0
                plainContainer.onWheel = { wheelCallbackCount++ }
                GenericUiThreading.flushAllQueues()

                val beforeConsumedY = clipView.bounds.useContents { origin.y }
                plainView.scrollWheel(wheelDownEvent)
                GenericUiThreading.flushAllQueues()
                val afterConsumedY = clipView.bounds.useContents { origin.y }

                expect(wheelCallbackCount).toEqual(1)
                expect(kotlin.math.abs((afterConsumedY) - (beforeConsumedY)) <= (1e-3)).toBe(true)

                leafSurfaceView.removeFromSuperview()
                window.close()
            }
    }


    it("undecoratedWindowClipsSubviewCursorRectsAndSkipsUpdatesDuringResize") {
        withInteractiveMacosHost { factory ->
                val fullBleedContent = StyledContainer().apply {
                    style.width = CssLength.percent(100f)
                    style.height = CssLength.percent(100f)
                    style.cursor = CssCursor.POINTER
                }
                val window = Window(title = "Cursor Rect Isolation", initialSize = Size(400, 300)).apply {
                    setUndecorated(true)
                    setContent(fullBleedContent)
                }
                window.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(48L)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                expect(rootView.isUndecoratedChrome).toBe(true)
                expect(rootView.isWindowInFullscreen()).toBe(false)

                val contentImpl = (fullBleedContent.ensureNativeImpl() as? DesktopBaseNativeImpl<*>).also { expect(it).toBeNotNull() }!!
                val probeView = RecordingCursorView(contentImpl, NSMakeRect(0.0, 0.0, 400.0, 300.0))
                rootView.addSubview(probeView)

                probeView.resetCursorRects()
                expect(probeView.recordedRects.size).toEqual(1)
                val (rectCoords, cursor) = probeView.recordedRects.first()
                val edge = MacosNativeWindowHost.UNDECORATED_RESIZE_EDGE_PT
                expect(cursor).toEqual(NSCursor.pointingHandCursor)
                expect(kotlin.math.abs((rectCoords[0]) - (edge)) <= (1e-4)).toBe(true)
                expect(kotlin.math.abs((rectCoords[1]) - (edge)) <= (1e-4)).toBe(true)
                expect(kotlin.math.abs((rectCoords[2]) - (400.0 - 2.0 * edge)) <= (1e-4)).toBe(true)
                expect(kotlin.math.abs((rectCoords[3]) - (300.0 - 2.0 * edge)) <= (1e-4)).toBe(true)

                // Lock cursor via native live resize: subview cursor rects and updates must be skipped.
                val resizeCursor = MacosNativeWindowHost.resolveCursorForResizeEdge(MacosNativeWindowHost.UndecoratedResizeEdge.E).second
                rootView.updateEffectiveCursorForClientPoint(398.0, 150.0, forceCheckCurrent = true)
                expect(rootView.lastAppliedCursor).toEqual(resizeCursor)

                val interiorWinLoc = rootView.convertClientPointToWindow(200.0, 150.0)
                val moveEv = (NSEvent.mouseEventWithType(
                        type = NSEventTypeMouseMoved,
                        location = interiorWinLoc,
                        modifierFlags = 0uL,
                        timestamp = 0.0,
                        windowNumber = rootView.window?.windowNumber ?: 0L,
                        context = null,
                        eventNumber = 0L,
                        clickCount = 0L,
                        pressure = 0f
                    )).also { expect(it).toBeNotNull() }!!

                rootView.isInNativeLiveResize = true
                probeView.resetCursorRects()
                expect(probeView.recordedRects.isEmpty()).toBe(true)
                probeView.cursorUpdate(moveEv)
                probeView.mouseMoved(moveEv)
                expect(rootView.lastAppliedCursor).toEqual(resizeCursor)
                rootView.isInNativeLiveResize = false

                // Lock cursor via custom edge drag: subview cursor rects and updates must also be skipped.
                rootView.activeCustomResizeEdge = MacosNativeWindowHost.UndecoratedResizeEdge.E
                probeView.resetCursorRects()
                expect(probeView.recordedRects.isEmpty()).toBe(true)
                probeView.cursorUpdate(moveEv)
                probeView.mouseMoved(moveEv)
                expect(rootView.lastAppliedCursor).toEqual(resizeCursor)
                rootView.activeCustomResizeEdge = MacosNativeWindowHost.UndecoratedResizeEdge.NONE

                // Outside undecorated chrome, subview receives the full unclipped bounds cursor rect.
                rootView.isUndecoratedChrome = false
                probeView.resetCursorRects()
                expect(probeView.recordedRects.size).toEqual(1)
                val (fullCoords, _) = probeView.recordedRects.first()
                expect(fullCoords).toEqual(listOf(0.0, 0.0, 400.0, 300.0))

                probeView.removeFromSuperview()
                window.close()
            }
    }
}
