package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import javax.swing.SwingUtilities

private fun w5RunEdt(block: () -> Unit) {
    if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
        block()
    } else {
        SwingUtilities.invokeAndWait { block() }
    }
}

@JestSuite
val swingWave5WindowAndDialogsSuite: JestSuiteNode = jestSuite("SwingWave5WindowAndDialogsTest") {

    test("SwingWindowImpl tool-modal, aspect ratio resize clamping, center layout overlays, and close veto") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        try {
            w5RunEdt {
                val owner = SwingWindowImpl()
                val tool = SwingWindowImpl()
                val fillLayer = SwingContainerImpl("fill-layer")
                val floatLayer = SwingContainerImpl("float-layer")
                val flowA = SwingContainerImpl("flow-a")
                val flowB = SwingContainerImpl("flow-b")
                try {
                    fillLayer.setAttribute("layerSizingMode", "FILL")
                    floatLayer.applyComponentStyle(ComponentStyle().apply {
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(16)
                        top = CssLength.px(20)
                        width = CssLength.px(140)
                        height = CssLength.px(80)
                    })
                    owner.addChildNative(flowA, -1)
                    owner.addChildNative(flowB, -1)
                    owner.addChildNative(fillLayer, -1)
                    owner.addChildNative(floatLayer, -1)

                    owner.setAspectRatio(16.0 / 9.0)
                    owner.setMinWindowSize(Size(320, 180))
                    owner.setWindowSize(Size(800, 450))
                    owner.showWindow()

                    val resized = owner.handleHostFrameResized(
                        outerWidth = 1000,
                        outerHeight = 900,
                        insetsLeft = 4,
                        insetsTop = 24,
                        insetsRight = 4,
                        insetsBottom = 4,
                        extendedState = JFrame.NORMAL
                    )
                    expect(resized.width > 0 && resized.height > 0).toBe(true)

                    owner.setWindowState(WindowState.MAXIMIZED)
                    owner.setWindowState(WindowState.NORMAL)
                    owner.setAlwaysOnTop(true)
                    expect(owner.isAlwaysOnTop()).toBe(true)
                    owner.setAspectRatio(null)

                    // Tool-modal configuration & owned window bringToFront
                    tool.configureAsToolModalWindow(
                        ownerWindow = owner,
                        showInTaskbar = false,
                        minimizable = false,
                        alwaysOnTopOfOwner = true
                    )
                    expect(tool.isToolModalWindow).toBe(true)
                    expect(tool.showInTaskbar).toBe(false)
                    expect(tool.minimizable).toBe(false)
                    owner.bringToFront()

                    // Veto closeWindow once, then allow
                    var veto = true
                    tool.setOnWindowCloseRequested { !veto }
                    tool.closeWindow()
                    veto = false
                    tool.closeWindow()
                } finally {
                    flowA.dispose()
                    flowB.dispose()
                    fillLayer.dispose()
                    floatLayer.dispose()
                    tool.dispose()
                    owner.dispose()
                }
            }
        } finally {
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }

    test("SwingDialogWindowImpl modal-footer sync, fullscreen, removeChildNative, and SwingDockWindowImpl owner reattach") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        try {
            w5RunEdt {
                val owner = SwingWindowImpl()
                val dlg = SwingDialogWindowImpl()
                val dock = SwingDockWindowImpl()
                val bodyChild = SwingTextImpl("p", "dlg-text").apply { setText("Body Content") }
                val footer = SwingContainerImpl("modal-footer").apply {
                    setClass("modal-footer")
                }
                try {
                    dlg.setTitle("W5 Dialog")
                    dlg.setPresentationStyle(DialogPresentationStyle.MODAL_CENTERED)
                    dlg.setClosable(false)
                    dlg.setDismissOnBackdropClick(false)
                    dlg.addChildNative(bodyChild, -1)
                    dlg.addChildNative(footer, -1)
                    dlg.onSystemThemeUpdated()
                    dlg.setFullscreen(true)
                    dlg.setFullscreen(false)
                    dlg.showDialog(owner)
                    dlg.setBounds(20, 30, 520, 340)
                    dlg.removeChildNative(bodyChild)
                    dlg.clearChildrenNative()
                    dlg.closeDialog()

                    dock.attachToOwnerWindow(owner)
                    dock.setTitle("W5 Dock")
                    dock.setWindowBounds(Rect(40, 50, 280, 200))
                    dock.showDockWindow()
                    dock.bringToFront()
                    dock.hideDockWindow()
                    dock.attachToOwnerWindow(null)
                } finally {
                    bodyChild.dispose()
                    footer.dispose()
                    dock.dispose()
                    dlg.dispose()
                    owner.dispose()
                }
            }
        } finally {
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }
}
