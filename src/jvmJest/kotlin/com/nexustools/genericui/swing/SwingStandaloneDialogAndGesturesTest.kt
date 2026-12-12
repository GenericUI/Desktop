package com.nexustools.genericui.swing

import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.geometry.Size
import java.awt.GraphicsEnvironment
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent
import javax.swing.JComponent
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun runEdtAware(block: () -> Unit) {
    if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
        block()
    } else {
        SwingUtilities.invokeAndWait { block() }
    }
}

@JestSuite
val swingStandaloneDialogAndGesturesSuite: JestSuiteNode = jestSuite("SwingStandaloneDialogAndGesturesTest") {

    it("standaloneDialogOpensWithoutOwnerAndPropagatesCloseCallback") {

        runEdtAware {
            val factory = SwingNativeFactory()
            val prevFactory = GenericUI.activeFactory
            val prevApp = Application.current
            Application.current = null
            GenericUI.initialize(factory)
            val dialog = DialogWindow(title = "Standalone Settings")
            try {
                dialog.setContent(Container().apply { addChild(Text("Standalone Body")) })
                dialog.setWindowSize(Size(360, 220))
                var closeCount = 0
                dialog.onCloseHandler = { closeCount++ }

                dialog.open()

                expect(dialog.isWindowShown).toBe(true)
                val dialogImpl = dialog.ensureNativeImpl() as SwingDialogWindowImpl
                expect(dialogImpl.ownerWindow).toBeNull()
                expect(dialogImpl.nativeWidget.getClientProperty("attachedToMainWindow")).toEqual(false)
                expect(dialogImpl.nativeWidget.rootPane.getClientProperty("attachedToMainWindow")).toEqual(false)
                expect(dialogImpl.nativeWidget.rootPane.getClientProperty("isSeparateNativeWindow")).toEqual(true)

                dialogImpl.setTitle("Renamed Standalone")
                expect(dialogImpl.getTitle()).toEqual("Renamed Standalone")
                dialogImpl.setPreferredSizeInternal(Size(400, 260))
                dialogImpl.setBounds(40, 50, 400, 260)
                dialogImpl.bringToFront()

                val jDialog = dialogImpl.jDialog
                if (jDialog != null) {
                    expect(jDialog.owner).toBeNull()
                    expect(jDialog.defaultCloseOperation).toEqual(WindowConstants.DO_NOTHING_ON_CLOSE)
                    jDialog.dispatchEvent(WindowEvent(jDialog, WindowEvent.WINDOW_CLOSING))
                } else {
                    dialog.close()
                }

                expect(dialog.isWindowShown).toBe(false)
                expect(dialogImpl.isVisible()).toBe(false)
                expect(dialogImpl.jDialog).toBeNull()
                expect(closeCount).toEqual(1)

                dialogImpl.closeDialog()
                expect(closeCount).toEqual(1)
            } finally {
                if (dialog.isWindowShown) {
                    dialog.close()
                }
                Application.current = prevApp
                GenericUI.activeFactory = prevFactory
            }
        }

    }


    it("hiddenOwnerDialogDoesNotAttachToInvisibleOwnerAndPropagatesCloseError") {

        runEdtAware {
            val factory = SwingNativeFactory()
            val prevFactory = GenericUI.activeFactory
            val prevApp = Application.current
            Application.current = null
            GenericUI.initialize(factory)
            val hiddenOwner = Window(title = "Hidden Owner").apply {
                setContent(Container())
                hide()
            }
            val dialog = DialogWindow(title = "Owned By Hidden")
            try {
                hiddenOwner.show(factory)
                expect(hiddenOwner.isVisible).toBe(false)

                dialog.setContent(Container())
                dialog.open(hiddenOwner)

                val dialogImpl = dialog.ensureNativeImpl() as SwingDialogWindowImpl
                val jDialog = dialogImpl.jDialog
                if (jDialog != null) {
                    expect(jDialog.owner).toBeNull()
                }

                dialogImpl.setOnDialogClosed {
                    throw IllegalStateException("Deterministic close error propagation")
                }
                var caughtFailure1: Throwable? = null
                try {
                    dialogImpl.closeDialog()
                } catch (t: Throwable) {
                    caughtFailure1 = t
                }
                expect(caughtFailure1 is IllegalStateException).toBe(true)
                expect(dialogImpl.isVisible()).toBe(false)
            } finally {
                val impl = dialog.nativeImpl as? SwingDialogWindowImpl
                impl?.setOnDialogClosed(null)
                if (dialog.isWindowShown) {
                    dialog.close()
                }
                hiddenOwner.close()
                Application.current = prevApp
                GenericUI.activeFactory = prevFactory
            }
        }

    }


    it("swingContainerDispatchesDoubleClickAndDraggedPointerMove") {

        runEdtAware {
            val factory = SwingNativeFactory()
            val prevFactory = GenericUI.activeFactory
            GenericUI.initialize(factory)
            val host = Window("Swing Gesture Host")
            try {
                val container = Container()
                host.setContent(container)
                host.show(factory)
                var clicks = 0
                var doubleClicks = 0
                val movedEvents = mutableListOf<PointerEvent>()
                container.onClick = { clicks++ }
                container.onDoubleClick = { doubleClicks++ }
                container.onPointerMove = { movedEvents.add(it) }

                val impl = container.ensureNativeImpl() as SwingBaseNativeImpl
                val comp = impl.nativeWidget
                comp.setBounds(0, 0, 400, 300)

                val now = System.currentTimeMillis()
                comp.dispatchEvent(MouseEvent(comp, MouseEvent.MOUSE_PRESSED, now, MouseEvent.BUTTON1_DOWN_MASK, 100, 80, 1, false, MouseEvent.BUTTON1))
                comp.dispatchEvent(MouseEvent(comp, MouseEvent.MOUSE_DRAGGED, now + 10, MouseEvent.BUTTON1_DOWN_MASK, 124, 96, 1, false, MouseEvent.BUTTON1))
                comp.dispatchEvent(MouseEvent(comp, MouseEvent.MOUSE_RELEASED, now + 20, 0, 124, 96, 1, false, MouseEvent.BUTTON1))
                comp.dispatchEvent(MouseEvent(comp, MouseEvent.MOUSE_CLICKED, now + 30, 0, 124, 96, 2, false, MouseEvent.BUTTON1))

                expect(clicks).toEqual(0)
                expect(doubleClicks).toEqual(1)
                expect(movedEvents.isNotEmpty()).toBe(true)
                expect(movedEvents.last().x).toEqual(124f)
                expect(movedEvents.last().y).toEqual(96f)
            } finally {
                if (host.isWindowShown) {
                    host.close()
                }
                GenericUI.activeFactory = prevFactory
            }
        }

    }
}
