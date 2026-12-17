@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.useContents
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeKeyDown
import platform.AppKit.NSEventTypeKeyUp
import platform.AppKit.NSEventTypeMouseEntered
import platform.AppKit.NSEventTypeMouseExited
import platform.AppKit.NSScreen
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGEventCreateScrollWheelEvent2
import platform.CoreGraphics.kCGScrollEventUnitPixel
import platform.Foundation.NSMakePoint
import kotlin.math.abs
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val macosStandaloneDialogAndStageSuite: JestSuiteNode = jestSuite("MacosStandaloneDialogAndStageTest") {

    it("standaloneDialogOpensWithoutMainWindowFallbackAndHandlesWillClose") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)

        val mainWindow = Window(title = "Unrelated Visible Main Window", initialSize = Size(640, 400)).apply {
            setContent(Container())
        }
        val standaloneDialog = DialogWindow(title = "Standalone macOS Dialog").apply {
            setContent(Container().apply { addChild(Text("Independent Dialog")) })
            setWindowSize(Size(360, 220))
        }
        try {
            mainWindow.show(factory)

            var closedCount = 0
            standaloneDialog.onCloseHandler = { closedCount++ }
            standaloneDialog.open()

            val dialogImpl = standaloneDialog.ensureNativeImpl() as MacosDialogWindowNativeImpl
            expect(dialogImpl.attachedToMainWindow).toBe(false)
            expect(MacosNativeWindowHost.dialogSessionOwnerKey(dialogImpl)).toBeNull()

            val panel = (MacosNativeWindowHost.dialogSessionNsWindow(dialogImpl)).also { expect(it).toBeNotNull() }!!
            expect(panel.parentWindow).toBeNull()

            val mainScreen = NSScreen.mainScreen ?: (NSScreen.screens.firstOrNull() as? NSScreen)
            if (mainScreen != null) {
                val visibleFrame = mainScreen.visibleFrame
                val screenMidX = visibleFrame.useContents { origin.x + size.width * 0.5 }
                val panelMidX = panel.frame.useContents { origin.x + size.width * 0.5 }
                expect(abs(screenMidX - panelMidX) < 120.0).toBe(true)
            }

            mainWindow.close()
            expect(MacosNativeWindowHost.hasAnyVisiblePresentationWindowForTest()).toBe(true)
            expect(MacosNativeWindowHost.computeProductionActivationPolicy()).toEqual(NSApplicationActivationPolicy.NSApplicationActivationPolicyRegular)
            expect(NSApplication.sharedApplication.activationPolicy()).toEqual(NSApplicationActivationPolicy.NSApplicationActivationPolicyAccessory)

            MacosNativeWindowHost.onNativeWindowWillClose(
                windowKey = dialogImpl.nativeWidget.nativePointer,
                isDialog = true
            )
            GenericUiThreading.flushAllQueues()

            expect(standaloneDialog.isWindowShown).toBe(false)
            expect(MacosNativeWindowHost.hasAnyVisiblePresentationWindowForTest()).toBe(false)
            expect(closedCount).toEqual(1)
        } finally {
            if (standaloneDialog.isWindowShown) {
                standaloneDialog.close()
            }
            if (mainWindow.isWindowShown) {
                mainWindow.close()
            }
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }

    }


    it("stageOverlayHitRegionPrefersOverlayRootWithoutDuplicateClicks") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)

        val window = Window(title = "Stage HitRegion Priority", initialSize = Size(800, 480))
        try {
            var overlayClicks = 0
            var overlayDoubleClicks = 0
            var centerClicks = 0

            val surfaceBox = Container("div", "w-100 h-100")
            val centerZone = Container("div", "center-zone").apply {
                onClick = { centerClicks++ }
            }
            val overlayBox = Container("div", "w-100 h-100").apply {
                onClick = { overlayClicks++ }
                onDoubleClick = { overlayDoubleClicks++ }
                addChild(centerZone)
            }
            val stageContainer = LayeredContainer().apply {
                addClass("w-100")
                addClass("h-100")
                addFillLayer(surfaceBox, zIndex = 0)
                addFillLayer(overlayBox, zIndex = 10)
            }
            window.setContent(stageContainer)
            window.show(factory)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val surfaceNative = surfaceBox.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            val overlayNative = overlayBox.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            val centerNative = centerZone.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            centerNative.attributes["hitTestEmptySpace"] = "pass-through"

            DesktopInteractiveSurfaceSpec(
                surfaceWidth = { 800 },
                surfaceHeight = { 480 },
                swapCount = { 1L },
                isActivelyPresenting = { true }
            ).attachTo(surfaceNative)
            overlayNative.isIsolatedStageSubtreeRoot = true

            MacosNativeWindowHost.flushPendingDisplay()

            val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
            val hitView = rootView.hitTestClientPoint(400.0, 240.0)
            val overlayView = ((overlayNative as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
            expect(hitView).toEqual(overlayView)

            MacosNativeWindowHost.simulateMouseClick(400f, 240f, button = 0, clickCount = 1)
            GenericUiThreading.flushAllQueues()
            expect(overlayClicks).toEqual(1)
            expect(centerClicks).toEqual(0)

            MacosNativeWindowHost.simulateMouseClick(400f, 240f, button = 0, clickCount = 2)
            GenericUiThreading.flushAllQueues()
            expect(overlayDoubleClicks).toEqual(1)
        } finally {
            window.close()
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }

    }


    it("undecoratedStageClickDoubleClickAndDragSlopWorkEndToEnd") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)

        val window = Window(title = "Undecorated Stage Gestures", initialSize = Size(800, 480))
        try {
            var clicks = 0
            var doubleClicks = 0
            val moveEvents = mutableListOf<PointerEvent>()

            val stageSurface = Container("div", "w-100 h-100")
            val centerAction = Button("Play")
            val centerZone = Container("div", "center-zone").apply {
                addChild(centerAction)
            }
            val overlay = Container("div", "w-100 h-100").apply {
                onClick = { clicks++ }
                onDoubleClick = { doubleClicks++ }
                onPointerMove = { ev -> moveEvents.add(ev) }
                addChild(centerZone)
            }
            val stageHost = LayeredContainer().apply {
                addClass("w-100")
                addClass("h-100")
                addFillLayer(stageSurface, zIndex = 0)
                addFillLayer(overlay, zIndex = 10)
            }
            window.setUndecorated(true)
            window.setContent(stageHost)
            window.show(factory)

            DesktopInteractiveSurfaceSpec(
                surfaceWidth = { 800 },
                surfaceHeight = { 480 },
                swapCount = { 1L },
                isActivelyPresenting = { true }
            ).attachTo(stageSurface.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget)
            val overlayNative = overlay.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            overlayNative.isIsolatedStageSubtreeRoot = true
            val centerNative = centerZone.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            centerNative.attributes["hitTestEmptySpace"] = "pass-through"

            MacosNativeWindowHost.flushPendingDisplay()

            MacosNativeWindowHost.simulateMouseClick(180f, 160f, button = 0, clickCount = 1)
            expect(clicks).toEqual(1)
            expect(doubleClicks).toEqual(0)

            MacosNativeWindowHost.simulateMouseClick(180f, 160f, button = 0, clickCount = 2)
            expect(clicks).toEqual(1)
            expect(doubleClicks).toEqual(1)

            val moveCountBeforeDrag = moveEvents.size
            MacosNativeWindowHost.simulateMouseDrag(fromX = 180f, fromY = 160f, toX = 210f, toY = 184f, steps = 4)
            val dragMoves = moveEvents.drop(moveCountBeforeDrag)
            expect(dragMoves.any { (it.buttonsMask and 1) != 0 }).toBe(true)
            expect(clicks).toEqual(1)

            // Passive Label inside centerZone must also bubble pointerDown / pointerMove drags to stage overlay.
            val passiveLabel = Label("Stage Drag Label").apply {
                style.width = CssLength.px(160f)
                style.height = CssLength.px(32f)
            }
            centerZone.addChild(passiveLabel)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.flushPendingDisplay()

            val labelBounds = passiveLabel.getBounds()
            expect(labelBounds.width > 0 && labelBounds.height > 0).toBe(true)
            val lx = (labelBounds.x + labelBounds.width / 2f)
            val ly = (labelBounds.y + labelBounds.height / 2f)
            var downCountBeforeLabelDrag = 0
            var labelDragDownFired = false
            val prevOnDown = overlay.onPointerDown
            overlay.onPointerDown = { ev ->
                downCountBeforeLabelDrag++
                labelDragDownFired = true
                prevOnDown?.invoke(ev)
            }
            val moveCountBeforeLabelDrag = moveEvents.size
            MacosNativeWindowHost.simulateMouseDrag(fromX = lx, fromY = ly, toX = lx + 28f, toY = ly + 18f, steps = 4)
            expect(labelDragDownFired).toBe(true)
            expect(downCountBeforeLabelDrag).toEqual(1)
            val labelDragMoves = moveEvents.drop(moveCountBeforeLabelDrag)
            expect(labelDragMoves.any { (it.buttonsMask and 1) != 0 }).toBe(true)
        } finally {
            window.close()
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }

    }

    it("htmlStyleEventBubblingWorksAcrossNestedMacosViewsWithStopPropagationAndNonBubblingEnterLeave") {
        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)

        val window = Window(title = "macOS Event Bubbling", initialSize = Size(600, 400))
        try {
            val label = Label("Target Label").apply {
                style.width = CssLength.px(180f)
                style.height = CssLength.px(32f)
            }
            val focusLeaf = StyledComponent().apply {
                isFocusable = true
                style.width = CssLength.px(120f)
                style.height = CssLength.px(28f)
            }
            val stack = VStack().apply {
                style.gap = CssLength.px(8f)
                style.width = CssLength.px(260f)
                style.height = CssLength.px(160f)
                style.padding = CssEdgeLengths.px(12f)
                addChild(label)
                addChild(focusLeaf)
            }
            val card = StyledContainer().apply {
                style.width = CssLength.px(360f)
                style.height = CssLength.px(240f)
                style.padding = CssEdgeLengths.px(24f)
                addChild(stack)
            }
            val root = Container().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                style.padding = CssEdgeLengths.px(30f)
                addChild(card)
            }
            window.setContent(root)
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val nsWin = MacosNativeWindowHost.windowSessionForTest(winImpl)?.nsWindow.also { expect(it).toBeNotNull() }!!
            val rootView = (nsWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
            val labelView = ((label.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
            val focusView = ((focusLeaf.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

            val lb = label.getBounds()
            val cx = lb.x + lb.width / 2f
            val cy = lb.y + lb.height / 2f

            val downOrder = mutableListOf<String>()
            val downCoords = mutableListOf<Pair<Float, Float>>()
            val moveOrder = mutableListOf<String>()
            val upOrder = mutableListOf<String>()
            val clickOrder = mutableListOf<String>()
            val dblClickOrder = mutableListOf<String>()
            val ctxOrder = mutableListOf<String>()
            val wheelOrder = mutableListOf<String>()
            val keyDownOrder = mutableListOf<String>()
            val keyUpOrder = mutableListOf<String>()
            val enterOrder = mutableListOf<String>()
            val leaveOrder = mutableListOf<String>()

            var stopAtStack = false

            fun wirePointer(name: String, comp: com.nexustools.genericui.core.AbstractComponent) {
                comp.onPointerDown = { ev ->
                    downOrder.add(name)
                    downCoords.add(ev.x to ev.y)
                    if (stopAtStack && name == "stack") ev.stopPropagation()
                }
                comp.onPointerMove = { ev ->
                    moveOrder.add(name)
                    if (stopAtStack && name == "stack") ev.stopPropagation()
                }
                comp.onPointerUp = { ev ->
                    upOrder.add(name)
                    if (stopAtStack && name == "stack") ev.stopPropagation()
                }
                comp.onClick = { clickOrder.add(name) }
                comp.onDoubleClick = { dblClickOrder.add(name) }
                comp.onContextMenu = { ev ->
                    ctxOrder.add(name)
                    if (stopAtStack && name == "stack") ev.stopPropagation()
                }
                comp.onWheel = { ev ->
                    wheelOrder.add(name)
                    if (stopAtStack && name == "stack") ev.stopPropagation()
                }
                comp.onKeyDown = { ev ->
                    keyDownOrder.add(name)
                    if (stopAtStack && name == "stack") ev.stopPropagation()
                }
                comp.onKeyUp = { ev ->
                    keyUpOrder.add(name)
                    if (stopAtStack && name == "stack") ev.stopPropagation()
                }
                comp.onPointerEnter = { enterOrder.add(name) }
                comp.onPointerLeave = { leaveOrder.add(name) }
            }

            wirePointer("label", label)
            wirePointer("focusLeaf", focusLeaf)
            wirePointer("stack", stack)
            wirePointer("card", card)
            wirePointer("root", root)

            // 1. Click bubbles label -> stack -> card -> root with coordinate translation.
            MacosNativeWindowHost.simulateMouseClick(cx, cy, button = 0, clickCount = 1)
            expect(downOrder).toEqual(listOf("label", "stack", "card", "root"))
            expect(upOrder).toEqual(listOf("label", "stack", "card", "root"))
            expect(clickOrder).toEqual(listOf("label", "stack", "card", "root"))
            expect(downCoords[3].first > downCoords[0].first).toBe(true)
            expect(downCoords[3].second > downCoords[0].second).toBe(true)

            // 2. Double-click bubbles label -> stack -> card -> root.
            MacosNativeWindowHost.simulateMouseClick(cx, cy, button = 0, clickCount = 2)
            expect(dblClickOrder).toEqual(listOf("label", "stack", "card", "root"))

            // 3. Pointer drag bubbles pointermove from label -> stack -> card -> root.
            moveOrder.clear()
            MacosNativeWindowHost.simulateMouseDrag(fromX = cx, fromY = cy, toX = cx + 20f, toY = cy + 6f, steps = 3)
            expect(moveOrder.take(4)).toEqual(listOf("label", "stack", "card", "root"))

            // 4. Context menu bubbles label -> stack -> card -> root.
            MacosNativeWindowHost.simulateMouseClick(cx, cy, button = 2, clickCount = 1)
            expect(ctxOrder).toEqual(listOf("label", "stack", "card", "root"))

            // 5. Wheel bubbles label -> stack -> card -> root.
            val cgWheel = CGEventCreateScrollWheelEvent2(
                source = null,
                units = kCGScrollEventUnitPixel,
                wheelCount = 1u,
                wheel1 = -24,
                wheel2 = 0,
                wheel3 = 0
            )!!
            val wheelEv = try {
                NSEvent.eventWithCGEvent(cgWheel)!!
            } finally {
                CFRelease(cgWheel)
            }
            labelView.scrollWheel(wheelEv)
            GenericUiThreading.flushAllQueues()
            expect(wheelOrder).toEqual(listOf("label", "stack", "card", "root"))

            // 6. KeyDown / KeyUp bubble from focused child -> stack -> card -> root.
            expect(nsWin.makeFirstResponder(focusView)).toBe(true)
            val winPt = rootView.convertClientPointToWindow(cx.toDouble(), cy.toDouble())
            val keyDownEv = NSEvent.keyEventWithType(
                type = NSEventTypeKeyDown,
                location = winPt,
                modifierFlags = 0uL,
                timestamp = 0.0,
                windowNumber = nsWin.windowNumber,
                context = null,
                characters = "k",
                charactersIgnoringModifiers = "k",
                isARepeat = false,
                keyCode = 40u
            )!!
            val keyUpEv = NSEvent.keyEventWithType(
                type = NSEventTypeKeyUp,
                location = winPt,
                modifierFlags = 0uL,
                timestamp = 0.0,
                windowNumber = nsWin.windowNumber,
                context = null,
                characters = "k",
                charactersIgnoringModifiers = "k",
                isARepeat = false,
                keyCode = 40u
            )!!
            rootView.keyDown(keyDownEv)
            rootView.keyUp(keyUpEv)
            GenericUiThreading.flushAllQueues()
            expect(keyDownOrder).toEqual(listOf("focusLeaf", "stack", "card", "root"))
            expect(keyUpOrder).toEqual(listOf("focusLeaf", "stack", "card", "root"))

            // 7. stopPropagation() at stack halts pointerdown, pointermove, pointerup, contextmenu, wheel, keydown, keyup.
            stopAtStack = true
            downOrder.clear()
            moveOrder.clear()
            upOrder.clear()
            ctxOrder.clear()
            wheelOrder.clear()
            keyDownOrder.clear()
            keyUpOrder.clear()

            MacosNativeWindowHost.simulateMouseDrag(fromX = cx, fromY = cy, toX = cx + 16f, toY = cy + 4f, steps = 2)
            expect(downOrder).toEqual(listOf("label", "stack"))
            expect(moveOrder.distinct()).toEqual(listOf("label", "stack"))
            expect(upOrder).toEqual(listOf("label", "stack"))

            MacosNativeWindowHost.simulateMouseClick(cx, cy, button = 2, clickCount = 1)
            expect(ctxOrder).toEqual(listOf("label", "stack"))

            labelView.scrollWheel(wheelEv)
            GenericUiThreading.flushAllQueues()
            expect(wheelOrder).toEqual(listOf("label", "stack"))

            rootView.keyDown(keyDownEv)
            rootView.keyUp(keyUpEv)
            GenericUiThreading.flushAllQueues()
            expect(keyDownOrder).toEqual(listOf("focusLeaf", "stack"))
            expect(keyUpOrder).toEqual(listOf("focusLeaf", "stack"))

            // 8. pointerenter / pointerleave do NOT bubble to ancestors.
            enterOrder.clear()
            leaveOrder.clear()
            val enterEv = NSEvent.enterExitEventWithType(
                type = NSEventTypeMouseEntered,
                location = winPt,
                modifierFlags = 0uL,
                timestamp = 0.0,
                windowNumber = nsWin.windowNumber,
                context = null,
                eventNumber = 0L,
                trackingNumber = 0L,
                userData = null
            )!!
            val exitEv = NSEvent.enterExitEventWithType(
                type = NSEventTypeMouseExited,
                location = winPt,
                modifierFlags = 0uL,
                timestamp = 0.0,
                windowNumber = nsWin.windowNumber,
                context = null,
                eventNumber = 0L,
                trackingNumber = 0L,
                userData = null
            )!!
            labelView.mouseEntered(enterEv)
            labelView.mouseExited(exitEv)
            GenericUiThreading.flushAllQueues()
            expect(enterOrder).toEqual(listOf("label"))
            expect(leaveOrder).toEqual(listOf("label"))
        } finally {
            window.close()
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }
    }

    it("ancestorMouseEnteredAndVisualFocusLossPreserveActiveDescendantHover") {
        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)

        val window = Window(title = "macOS Hover Preservation", initialSize = Size(480, 320))
        try {
            val child = StyledComponent().apply {
                style.width = CssLength.px(160f)
                style.height = CssLength.px(36f)
            }
            val card = StyledContainer().apply {
                style.width = CssLength.px(280f)
                style.height = CssLength.px(160f)
                style.padding = CssEdgeLengths.px(24f)
                addChild(child)
            }
            val root = Container().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                style.padding = CssEdgeLengths.px(24f)
                addChild(card)
            }
            window.setContent(root)
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val session = MacosNativeWindowHost.windowSessionForTest(winImpl).also { expect(it).toBeNotNull() }!!
            val nsWin = session.nsWindow
            val rootView = (nsWin.contentView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
            val cardView = ((card.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

            var childEnterCount = 0
            var childLeaveCount = 0
            var cardLeaveCount = 0
            child.onPointerEnter = { childEnterCount++ }
            child.onPointerLeave = { childLeaveCount++ }
            card.onPointerLeave = { cardLeaveCount++ }

            val cb = child.getBounds()
            val cx = cb.x + cb.width / 2f
            val cy = cb.y + cb.height / 2f
            MacosNativeWindowHost.simulateMouseMove(cx, cy, flushDisplay = false)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(40L)
            expect(childEnterCount).toBe(1)
            expect(childLeaveCount).toBe(0)

            // Ancestor mouseEntered during hover on a descendant must keep the descendant hovered.
            val winPt = rootView.convertClientPointToWindow(cx.toDouble(), cy.toDouble())
            val enterEv = NSEvent.enterExitEventWithType(
                type = NSEventTypeMouseEntered,
                location = winPt,
                modifierFlags = 0uL,
                timestamp = 0.0,
                windowNumber = nsWin.windowNumber,
                context = null,
                eventNumber = 0L,
                trackingNumber = 0L,
                userData = null
            )!!
            cardView.mouseEntered(enterEv)
            GenericUiThreading.flushAllQueues()
            expect(childLeaveCount).toBe(0)
            expect(cardLeaveCount).toBe(0)

            // Focus loss in visualTestMode preserves active simulated hover state.
            MacosNativeWindowHost.onNativeWindowFocusChanged(session.windowKey, isDialog = false, focused = false)
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.pumpVisualWindowEvents(40L)
            expect(childLeaveCount).toBe(0)
            expect(cardLeaveCount).toBe(0)

            // Moving outside card still exits cleanly once.
            MacosNativeWindowHost.simulateMouseMove(4f, 4f, flushDisplay = false)
            GenericUiThreading.flushAllQueues()
            expect(childLeaveCount).toBe(1)
            expect(cardLeaveCount).toBe(1)

            // Clearing hover and last-known coordinates must prevent relayout from resurrecting stale hover.
            MacosNativeWindowHost.simulateMouseMove(cx, cy, flushDisplay = false)
            GenericUiThreading.flushAllQueues()
            expect(childEnterCount).toBe(2)
            expect(childLeaveCount).toBe(1)
            rootView.clearLastKnownClientPoint()
            rootView.clearAllHoveredViews()
            session.lastHoverTargetView = null
            rootView.reconcileHoverAtLastKnownPoint()
            GenericUiThreading.flushAllQueues()
            expect(childEnterCount).toBe(2)
            expect(childLeaveCount).toBe(2)
        } finally {
            window.close()
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }
    }
}
