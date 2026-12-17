package com.nexustools.genericui.desktop

import com.nexustools.genericui.desktop.core.DesktopEventBubbler
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.widget.DesktopContainerNativeImpl
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.PopupMouseCaptureManager
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val desktopEventBubblerUnitSuite: JestSuiteNode = jestSuite("DesktopEventBubblerUnitTest") {

    afterEach {
        PopupMouseCaptureManager.clear()
    }

    it("bubblesAllNineEventsTranslatesLocalCoordinatesAndSkipsPointerEventsNoneAncestors") {
        val root = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "root"))
        val parent = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "parent"))
        val peNoneMiddle = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "pe-none"))
        val leaf = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "leaf"))

        root.addChildNative(parent, -1)
        parent.addChildNative(peNoneMiddle, -1)
        peNoneMiddle.addChildNative(leaf, -1)

        root.nativeWidget.bounds = Rect(0, 0, 600, 400)
        parent.nativeWidget.bounds = Rect(40, 30, 400, 300)
        peNoneMiddle.nativeWidget.bounds = Rect(25, 20, 260, 180)
        leaf.nativeWidget.bounds = Rect(15, 10, 120, 40)

        peNoneMiddle.applyComponentStyle(ComponentStyle().apply {
            pointerEvents = CssPointerEvents.NONE
        })

        val downLog = mutableListOf<Triple<String, Float, Float>>()
        val downScreenLog = mutableListOf<Pair<Float, Float>>()
        val moveLog = mutableListOf<Triple<String, Float, Float>>()
        val upLog = mutableListOf<Triple<String, Float, Float>>()
        val clickLog = mutableListOf<String>()
        val dblClickLog = mutableListOf<String>()
        val ctxLog = mutableListOf<Triple<String, Float, Float>>()
        val wheelLog = mutableListOf<Triple<String, Float, Float>>()
        val keyDownLog = mutableListOf<String>()
        val keyUpLog = mutableListOf<String>()

        fun wire(name: String, node: DesktopContainerNativeImpl<DesktopNativeWidget>) {
            node.setOnPointerDown { ev ->
                downLog.add(Triple(name, ev.x, ev.y))
                downScreenLog.add(ev.screenX to ev.screenY)
            }
            node.setOnPointerMove { ev -> moveLog.add(Triple(name, ev.x, ev.y)) }
            node.setOnPointerUp { ev -> upLog.add(Triple(name, ev.x, ev.y)) }
            node.setOnClick { clickLog.add(name) }
            node.setOnDoubleClick { dblClickLog.add(name) }
            node.setOnContextMenu { ev -> ctxLog.add(Triple(name, ev.x, ev.y)) }
            node.setOnWheel { ev -> wheelLog.add(Triple(name, ev.x, ev.y)) }
            node.setOnKeyDown { keyDownLog.add(name) }
            node.setOnKeyUp { keyUpLog.add(name) }
        }

        wire("leaf", leaf)
        wire("peNone", peNoneMiddle)
        wire("parent", parent)
        wire("root", root)

        val ptrDown = PointerEvent(x = 7f, y = 5f, screenX = 507f, screenY = 405f, button = 0)
        expect(DesktopEventBubbler.dispatchPointerDown(leaf, ptrDown)).toBe(false)
        expect(downLog).toEqual(
            listOf(
                Triple("leaf", 7f, 5f),
                Triple("parent", 47f, 35f),
                Triple("root", 87f, 65f)
            )
        )
        expect(downScreenLog).toEqual(listOf(507f to 405f, 507f to 405f, 507f to 405f))

        expect(DesktopEventBubbler.dispatchPointerMove(leaf, PointerEvent(x = 8f, y = 6f, screenX = 508f, screenY = 406f))).toBe(false)
        expect(moveLog).toEqual(
            listOf(
                Triple("leaf", 8f, 6f),
                Triple("parent", 48f, 36f),
                Triple("root", 88f, 66f)
            )
        )

        expect(DesktopEventBubbler.dispatchPointerUp(leaf, PointerEvent(x = 9f, y = 4f, screenX = 509f, screenY = 404f))).toBe(false)
        expect(upLog).toEqual(
            listOf(
                Triple("leaf", 9f, 4f),
                Triple("parent", 49f, 34f),
                Triple("root", 89f, 64f)
            )
        )

        DesktopEventBubbler.dispatchClick(leaf)
        expect(clickLog).toEqual(listOf("leaf", "parent", "root"))

        DesktopEventBubbler.dispatchDoubleClick(leaf)
        expect(dblClickLog).toEqual(listOf("leaf", "parent", "root"))

        expect(DesktopEventBubbler.dispatchContextMenu(leaf, PointerEvent(x = 3f, y = 2f, button = 2))).toBe(false)
        expect(ctxLog).toEqual(
            listOf(
                Triple("leaf", 3f, 2f),
                Triple("parent", 43f, 32f),
                Triple("root", 83f, 62f)
            )
        )

        expect(DesktopEventBubbler.dispatchWheel(leaf, WheelEvent(x = 5f, y = 4f, deltaX = 0f, deltaY = -12f))).toBe(false)
        expect(wheelLog).toEqual(
            listOf(
                Triple("leaf", 5f, 4f),
                Triple("parent", 45f, 34f),
                Triple("root", 85f, 64f)
            )
        )

        // Key events still bubble upward across containers that are enabled.
        expect(DesktopEventBubbler.dispatchKeyDown(leaf, KeyEvent(key = "a", code = "KeyA"))).toBe(false)
        expect(keyDownLog).toEqual(listOf("leaf", "peNone", "parent", "root"))

        expect(DesktopEventBubbler.dispatchKeyUp(leaf, KeyEvent(key = "a", code = "KeyA"))).toBe(false)
        expect(keyUpLog).toEqual(listOf("leaf", "peNone", "parent", "root"))

        // DesktopBaseNativeImpl.dispatchClick stays strictly single-target (does not bubble by itself).
        clickLog.clear()
        leaf.dispatchClick()
        expect(clickLog).toEqual(listOf("leaf"))
    }

    it("stopPropagationHaltsAncestorDispatchAndSetsStoppedFlag") {
        val root = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "root"))
        val parent = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "parent"))
        val child = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "child"))
        root.addChildNative(parent, -1)
        parent.addChildNative(child, -1)

        val log = mutableListOf<String>()
        child.setOnPointerDown { log.add("child:down") }
        parent.setOnPointerDown { ev -> log.add("parent:down"); ev.stopPropagation() }
        root.setOnPointerDown { log.add("root:down") }

        child.setOnPointerMove { log.add("child:move") }
        parent.setOnPointerMove { ev -> log.add("parent:move"); ev.stopPropagation() }
        root.setOnPointerMove { log.add("root:move") }

        child.setOnPointerUp { log.add("child:up") }
        parent.setOnPointerUp { ev -> log.add("parent:up"); ev.stopPropagation() }
        root.setOnPointerUp { log.add("root:up") }

        child.setOnContextMenu { log.add("child:ctx") }
        parent.setOnContextMenu { ev -> log.add("parent:ctx"); ev.stopPropagation() }
        root.setOnContextMenu { log.add("root:ctx") }

        child.setOnWheel { log.add("child:wheel") }
        parent.setOnWheel { ev -> log.add("parent:wheel"); ev.stopPropagation() }
        root.setOnWheel { log.add("root:wheel") }

        child.setOnKeyDown { log.add("child:keydown") }
        parent.setOnKeyDown { ev -> log.add("parent:keydown"); ev.stopPropagation() }
        root.setOnKeyDown { log.add("root:keydown") }

        child.setOnKeyUp { log.add("child:keyup") }
        parent.setOnKeyUp { ev -> log.add("parent:keyup"); ev.stopPropagation() }
        root.setOnKeyUp { log.add("root:keyup") }

        val downEv = PointerEvent(x = 4f, y = 4f)
        expect(DesktopEventBubbler.dispatchPointerDown(child, downEv)).toBe(true)
        expect(downEv.isPropagationStopped).toBe(true)

        val moveEv = PointerEvent(x = 5f, y = 5f)
        expect(DesktopEventBubbler.dispatchPointerMove(child, moveEv)).toBe(true)
        expect(moveEv.isPropagationStopped).toBe(true)

        val upEv = PointerEvent(x = 6f, y = 6f)
        expect(DesktopEventBubbler.dispatchPointerUp(child, upEv)).toBe(true)
        expect(upEv.isPropagationStopped).toBe(true)

        val ctxEv = PointerEvent(x = 7f, y = 7f, button = 2)
        expect(DesktopEventBubbler.dispatchContextMenu(child, ctxEv)).toBe(true)
        expect(ctxEv.isPropagationStopped).toBe(true)

        val wheelEv = WheelEvent(x = 2f, y = 3f, deltaX = 0f, deltaY = -10f)
        expect(DesktopEventBubbler.dispatchWheel(child, wheelEv)).toBe(true)
        expect(wheelEv.isPropagationStopped).toBe(true)

        val keyDownEv = KeyEvent(key = "Enter")
        expect(DesktopEventBubbler.dispatchKeyDown(child, keyDownEv)).toBe(true)
        expect(keyDownEv.isPropagationStopped).toBe(true)

        val keyUpEv = KeyEvent(key = "Enter")
        expect(DesktopEventBubbler.dispatchKeyUp(child, keyUpEv)).toBe(true)
        expect(keyUpEv.isPropagationStopped).toBe(true)

        expect(log).toEqual(
            listOf(
                "child:down", "parent:down",
                "child:move", "parent:move",
                "child:up", "parent:up",
                "child:ctx", "parent:ctx",
                "child:wheel", "parent:wheel",
                "child:keydown", "parent:keydown",
                "child:keyup", "parent:keyup"
            )
        )

        // Disabled target suppresses bubbling entirely.
        log.clear()
        child.setEnabled(false)
        DesktopEventBubbler.dispatchPointerDown(child, PointerEvent(x = 1f, y = 1f))
        DesktopEventBubbler.dispatchKeyDown(child, KeyEvent(key = "a"))
        expect(log.isEmpty()).toBe(true)
    }

    it("popupMouseCaptureInterceptsOutsideGestureOnceAndPassesNextClickThrough") {
        val root = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "root"))
        val outsideLeaf = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "outside"))
        val popup = DesktopContainerNativeImpl(DesktopNativeWidget("Unit", "popup"))
        root.addChildNative(outsideLeaf, -1)
        root.addChildNative(popup, -1)

        var dismissCount = 0
        val capturedCalls = mutableListOf<String>()
        outsideLeaf.setOnPointerDown { capturedCalls.add("leaf:down") }
        outsideLeaf.setOnPointerUp { capturedCalls.add("leaf:up") }
        outsideLeaf.setOnClick { capturedCalls.add("leaf:click") }
        root.setOnClick { capturedCalls.add("root:click") }

        val regId = PopupMouseCaptureManager.registerNativePopup(
            nativePopup = popup,
            hitTester = { _, _, targetObj -> targetObj === popup.nativeWidget }
        ) {
            dismissCount++
        }
        try {
            expect(PopupMouseCaptureManager.hasActivePopup).toBe(true)

            // Outside press -> dismisses popup once and swallows down/up/click.
            DesktopEventBubbler.dispatchPointerDown(outsideLeaf, PointerEvent(x = 5f, y = 5f))
            expect(dismissCount).toEqual(1)
            PopupMouseCaptureManager.unregisterById(regId)
            DesktopEventBubbler.dispatchPointerUp(outsideLeaf, PointerEvent(x = 5f, y = 5f))
            DesktopEventBubbler.dispatchClick(outsideLeaf)
            expect(capturedCalls.isEmpty()).toBe(true)

            // Subsequent click after dismissal reaches outsideLeaf -> root normally.
            DesktopEventBubbler.dispatchPointerDown(outsideLeaf, PointerEvent(x = 5f, y = 5f))
            DesktopEventBubbler.dispatchPointerUp(outsideLeaf, PointerEvent(x = 5f, y = 5f))
            DesktopEventBubbler.dispatchClick(outsideLeaf)
            expect(capturedCalls).toEqual(listOf("leaf:down", "leaf:up", "leaf:click", "root:click"))
        } finally {
            PopupMouseCaptureManager.unregisterById(regId)
        }
    }
}
