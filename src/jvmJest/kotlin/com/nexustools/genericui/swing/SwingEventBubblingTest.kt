package com.nexustools.genericui.swing

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.PopupMouseCaptureManager
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent as AwtKeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import javax.swing.SwingUtilities

private fun runSwingEdtAware(block: () -> Unit) {
    if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
        block()
    } else {
        try {
            SwingUtilities.invokeAndWait { block() }
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw e.cause ?: e
        }
    }
}

@JestSuite
val swingEventBubblingSuite: JestSuiteNode = jestSuite("SwingEventBubblingTest") {

    it("bubblesPointerMouseWheelAndKeyEventsWithTranslatedCoordinates") {
        runSwingEdtAware {
            val prevFactory = GenericUI.activeFactory
            val prevApp = Application.current
            val factory = SwingNativeFactory()
            Application.current = null
            GenericUI.initialize(factory)
            InputFocusManager.reset()
            PopupMouseCaptureManager.clear()

            val win = Window("SwingBubbling1", initialSize = Size(500, 400))
            try {
                val grandparent = Container()
                val parent = StyledContainer()
                val child = Container()
                parent.addChild(child)
                grandparent.addChild(parent)
                win.setContent(grandparent)
                win.show(factory)

                val gpImpl = grandparent.ensureNativeImpl() as SwingBaseNativeImpl
                val pImpl = parent.ensureNativeImpl() as SwingBaseNativeImpl
                val cImpl = child.ensureNativeImpl() as SwingBaseNativeImpl

                gpImpl.nativeWidget.setBounds(0, 0, 500, 400)
                pImpl.nativeWidget.setBounds(20, 30, 300, 200)
                cImpl.nativeWidget.setBounds(50, 40, 100, 50)

                val order = mutableListOf<String>()
                val downCoords = mutableListOf<Pair<Float, Float>>()
                val moveCoords = mutableListOf<Pair<Float, Float>>()
                val upCoords = mutableListOf<Pair<Float, Float>>()
                val wheelCoords = mutableListOf<Pair<Float, Float>>()

                child.onPointerDown = { ev -> order.add("c:down"); downCoords.add(ev.x to ev.y) }
                parent.onPointerDown = { ev -> order.add("p:down"); downCoords.add(ev.x to ev.y) }
                grandparent.onPointerDown = { ev -> order.add("g:down"); downCoords.add(ev.x to ev.y) }

                child.onPointerMove = { ev -> order.add("c:move"); moveCoords.add(ev.x to ev.y) }
                parent.onPointerMove = { ev -> order.add("p:move"); moveCoords.add(ev.x to ev.y) }
                grandparent.onPointerMove = { ev -> order.add("g:move"); moveCoords.add(ev.x to ev.y) }

                child.onPointerUp = { ev -> order.add("c:up"); upCoords.add(ev.x to ev.y) }
                parent.onPointerUp = { ev -> order.add("p:up"); upCoords.add(ev.x to ev.y) }
                grandparent.onPointerUp = { ev -> order.add("g:up"); upCoords.add(ev.x to ev.y) }

                child.onClick = { order.add("c:click") }
                parent.onClick = { order.add("p:click") }
                grandparent.onClick = { order.add("g:click") }

                child.onDoubleClick = { order.add("c:dblclick") }
                parent.onDoubleClick = { order.add("p:dblclick") }
                grandparent.onDoubleClick = { order.add("g:dblclick") }

                child.onContextMenu = { order.add("c:ctx") }
                parent.onContextMenu = { order.add("p:ctx") }
                grandparent.onContextMenu = { order.add("g:ctx") }

                child.onWheel = { ev -> order.add("c:wheel"); wheelCoords.add(ev.x to ev.y) }
                parent.onWheel = { ev -> order.add("p:wheel"); wheelCoords.add(ev.x to ev.y) }
                grandparent.onWheel = { ev -> order.add("g:wheel"); wheelCoords.add(ev.x to ev.y) }

                child.onKeyDown = { order.add("c:keydown") }
                parent.onKeyDown = { order.add("p:keydown") }
                grandparent.onKeyDown = { order.add("g:keydown") }

                child.onKeyUp = { order.add("c:keyup") }
                parent.onKeyUp = { order.add("p:keyup") }
                grandparent.onKeyUp = { order.add("g:keyup") }

                val cComp = cImpl.nativeWidget
                val now = System.currentTimeMillis()
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_PRESSED, now, MouseEvent.BUTTON1_DOWN_MASK, 10, 15, 1, false, MouseEvent.BUTTON1))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_MOVED, now + 5, 0, 12, 18, 0, false, MouseEvent.NOBUTTON))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_DRAGGED, now + 8, MouseEvent.BUTTON1_DOWN_MASK, 14, 20, 0, false, MouseEvent.NOBUTTON))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_RELEASED, now + 10, 0, 10, 15, 1, false, MouseEvent.BUTTON1))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_CLICKED, now + 20, 0, 10, 15, 1, false, MouseEvent.BUTTON1))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_CLICKED, now + 40, 0, 10, 15, 2, false, MouseEvent.BUTTON1))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_PRESSED, now + 60, MouseEvent.BUTTON3_DOWN_MASK, 10, 15, 1, true, MouseEvent.BUTTON3))
                cComp.dispatchEvent(
                    MouseWheelEvent(
                        cComp,
                        MouseEvent.MOUSE_WHEEL,
                        now + 70,
                        0,
                        10,
                        15,
                        0,
                        false,
                        MouseWheelEvent.WHEEL_UNIT_SCROLL,
                        3,
                        1
                    )
                )
                val kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager()
                kfm.redispatchEvent(cComp, AwtKeyEvent(cComp, AwtKeyEvent.KEY_PRESSED, now + 80, 0, AwtKeyEvent.VK_A, 'a'))
                kfm.redispatchEvent(cComp, AwtKeyEvent(cComp, AwtKeyEvent.KEY_RELEASED, now + 90, 0, AwtKeyEvent.VK_A, 'a'))
                GenericUiThreading.flushAllQueues()

                expect(order).toEqual(
                    listOf(
                        "c:down", "p:down", "g:down",
                        "c:move", "p:move", "g:move",
                        "c:move", "p:move", "g:move",
                        "c:up", "p:up", "g:up",
                        "c:click", "p:click", "g:click",
                        "c:dblclick", "p:dblclick", "g:dblclick",
                        "c:down", "p:down", "g:down",
                        "c:ctx", "p:ctx", "g:ctx",
                        "c:wheel", "p:wheel", "g:wheel",
                        "c:keydown", "p:keydown", "g:keydown",
                        "c:keyup", "p:keyup", "g:keyup"
                    )
                )

                // (10, 15) in child -> (60, 55) in parent -> (80, 85) in grandparent
                expect(downCoords.take(3)).toEqual(listOf(10f to 15f, 60f to 55f, 80f to 85f))
                expect(moveCoords.take(3)).toEqual(listOf(12f to 18f, 62f to 58f, 82f to 88f))
                expect(upCoords).toEqual(listOf(10f to 15f, 60f to 55f, 80f to 85f))
                expect(wheelCoords).toEqual(listOf(10f to 15f, 60f to 55f, 80f to 85f))
            } finally {
                win.close()
                PopupMouseCaptureManager.clear()
                Application.current = prevApp
                GenericUI.activeFactory = prevFactory
            }
        }
    }

    it("stopPropagationHaltsBubblingAndPointerEnterLeaveDoNotBubble") {
        runSwingEdtAware {
            val prevFactory = GenericUI.activeFactory
            val prevApp = Application.current
            val factory = SwingNativeFactory()
            Application.current = null
            GenericUI.initialize(factory)
            InputFocusManager.reset()
            PopupMouseCaptureManager.clear()

            val win = Window("SwingBubbling2", initialSize = Size(400, 300))
            try {
                val grandparent = Container()
                val parent = Container()
                val child = Button("Action")
                parent.addChild(child)
                grandparent.addChild(parent)
                win.setContent(grandparent)
                win.show(factory)

                val gpImpl = grandparent.ensureNativeImpl() as SwingBaseNativeImpl
                val pImpl = parent.ensureNativeImpl() as SwingBaseNativeImpl
                val cImpl = child.ensureNativeImpl() as SwingButtonImpl

                gpImpl.nativeWidget.setBounds(0, 0, 400, 300)
                pImpl.nativeWidget.setBounds(10, 10, 200, 100)
                cImpl.nativeWidget.setBounds(10, 10, 100, 40)

                val log = mutableListOf<String>()
                child.onPointerDown = { ev ->
                    log.add("c:down:stop")
                    ev.stopPropagation()
                }
                parent.onPointerDown = { log.add("p:down") }
                grandparent.onPointerDown = { log.add("g:down") }

                child.onWheel = { log.add("c:wheel") }
                parent.onWheel = { ev ->
                    log.add("p:wheel:stop")
                    ev.stopPropagation()
                }
                grandparent.onWheel = { log.add("g:wheel") }

                child.onKeyDown = { ev ->
                    log.add("c:key:stop")
                    ev.stopPropagation()
                }
                parent.onKeyDown = { log.add("p:key") }
                grandparent.onKeyDown = { log.add("g:key") }

                child.onPointerEnter = { log.add("c:enter") }
                parent.onPointerEnter = { log.add("p:enter") }
                child.onPointerLeave = { log.add("c:leave") }
                parent.onPointerLeave = { log.add("p:leave") }

                child.onClick = { log.add("c:click") }
                parent.onClick = { log.add("p:click") }

                val cComp = cImpl.nativeWidget
                val now = System.currentTimeMillis()
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_PRESSED, now, MouseEvent.BUTTON1_DOWN_MASK, 10, 10, 1, false, MouseEvent.BUTTON1))
                cComp.dispatchEvent(
                    MouseWheelEvent(
                        cComp,
                        MouseEvent.MOUSE_WHEEL,
                        now + 10,
                        0,
                        10,
                        10,
                        0,
                        false,
                        MouseWheelEvent.WHEEL_UNIT_SCROLL,
                        2,
                        1
                    )
                )
                KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(
                    cComp,
                    AwtKeyEvent(cComp, AwtKeyEvent.KEY_PRESSED, now + 20, 0, AwtKeyEvent.VK_SPACE, ' ')
                )
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_ENTERED, now + 30, 0, 10, 10, 0, false, MouseEvent.NOBUTTON))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_EXITED, now + 40, 0, 10, 10, 0, false, MouseEvent.NOBUTTON))
                GenericUiThreading.flushAllQueues()

                expect(log).toEqual(
                    listOf(
                        "c:down:stop",
                        "c:wheel",
                        "p:wheel:stop",
                        "c:key:stop",
                        "c:enter",
                        "c:leave"
                    )
                )

                // Verify JButton press + release + MOUSE_CLICKED fires child and parent click once each without double-firing
                log.clear()
                child.onPointerDown = null
                parent.onPointerDown = null
                grandparent.onPointerDown = null
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_PRESSED, now + 50, MouseEvent.BUTTON1_DOWN_MASK, 10, 10, 1, false, MouseEvent.BUTTON1))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_RELEASED, now + 52, 0, 10, 10, 1, false, MouseEvent.BUTTON1))
                cComp.dispatchEvent(MouseEvent(cComp, MouseEvent.MOUSE_CLICKED, now + 53, 0, 10, 10, 1, false, MouseEvent.BUTTON1))
                GenericUiThreading.flushAllQueues()

                expect(log).toEqual(listOf("c:click", "p:click"))
            } finally {
                win.close()
                PopupMouseCaptureManager.clear()
                Application.current = prevApp
                GenericUI.activeFactory = prevFactory
            }
        }
    }
}
