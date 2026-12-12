package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import javax.swing.SwingUtilities

private fun w4RunEdtAware(block: () -> Unit) {
    if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
        block()
    } else {
        SwingUtilities.invokeAndWait { block() }
    }
}

@JestSuite
val swingWave4WindowAndDialogsSuite: JestSuiteNode = jestSuite("SwingWave4WindowAndDialogsTest") {

    test("SwingWindowImpl chrome bars, fullscreen element, icons, states, showWindow, and startSystemMove") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        try {
            w4RunEdtAware {
                val impl = SwingWindowImpl()
                try {
                    val menuBar = SwingMenuBarImpl()
                    val navBar = SwingNavbarImpl()
                    val bottomNav = SwingBottomNavigationBarImpl()
                    val fsChild = SwingContainerImpl("fs-panel")
                    val resizeEvents = mutableListOf<WindowConfiguration>()
                    val stateEvents = mutableListOf<WindowState>()

                    impl.setOnWindowResize { resizeEvents.add(it) }
                    impl.setOnWindowStateChanged { stateEvents.add(it) }

                    impl.setTitle("Wave4 Swing Window")
                    expect(impl.getTitle()).toBe("Wave4 Swing Window")

                    impl.applyTitleBarInstructions(
                        TitleBar(
                            showWindowTitle = true,
                            showMinimizeButton = false,
                            showMaximizeButton = true,
                            showCloseButton = true
                        )
                    )
                    expect(impl.nativeWidget.getClientProperty("minimizable")).toEqual("false")
                    expect(impl.nativeWidget.getClientProperty("maximizable")).toEqual("true")
                    expect(impl.nativeWidget.getClientProperty("closable")).toEqual("true")

                    impl.setMenuBarNative(menuBar)
                    impl.setNavBarNative(navBar)
                    impl.setBottomNavigationBarNative(bottomNav)
                    expect(impl.jFrame?.jMenuBar === menuBar.nativeWidget).toBe(true)

                    // setWindowIcon with memory:// image buffer + null reset
                    val iconBuf = ImageBuffer(16, 16, PixelFormat.RGBA_8888).apply {
                        setPixel(4, 4, RgbaColor(30, 140, 220, 255))
                    }
                    val memUri = "memory://w4_win_icon_16"
                    ImageLoader.registerMemoryBuffer(memUri, iconBuf)
                    impl.setWindowIcon(memUri)
                    expect(impl.getWindowIconPath()).toBe(memUri)
                    impl.setWindowIcon(null)
                    expect(impl.getWindowIconPath()).toBeNull()

                    // Invisible showWindow early return vs visible showWindow in NORMAL / FULLSCREEN
                    impl.setVisible(false)
                    impl.showWindow()
                    impl.setVisible(true)
                    impl.setMinWindowSize(Size(320, 240))
                    impl.setWindowPosition(40, 50)
                    impl.setWindowSize(Size(640, 480))
                    impl.showWindow()
                    expect(impl.getWindowSize()).toEqual(Size(640, 480))

                    impl.setFullscreenElement(fsChild, DisplayCutoutMode.SHORT_EDGES)
                    expect(impl.getFullscreenElement() === fsChild).toBe(true)
                    expect(impl.isFullscreen()).toBe(true)
                    impl.setFullscreenElement(null, DisplayCutoutMode.DEFAULT)
                    expect(impl.getFullscreenElement()).toBeNull()
                    expect(impl.isFullscreen()).toBe(false)

                    // Window state transitions & host resize callbacks
                    impl.setWindowState(WindowState.MINIMIZED)
                    expect(impl.getWindowState()).toEqual(WindowState.MINIMIZED)
                    impl.setWindowState(WindowState.MAXIMIZED)
                    expect(impl.getWindowState()).toEqual(WindowState.MAXIMIZED)
                    impl.setWindowState(WindowState.NORMAL)
                    expect(impl.getWindowState()).toEqual(WindowState.NORMAL)
                    impl.setWindowState(WindowState.FULLSCREEN)
                    expect(impl.isFullscreen()).toBe(true)
                    impl.setWindowState(WindowState.NORMAL)
                    expect(impl.isFullscreen()).toBe(false)

                    impl.handleHostFrameResized(
                        outerWidth = 720,
                        outerHeight = 540,
                        insetsLeft = 4,
                        insetsTop = 24,
                        insetsRight = 4,
                        insetsBottom = 4,
                        extendedState = JFrame.NORMAL
                    )
                    expect(resizeEvents.isNotEmpty()).toBe(true)
                    expect(stateEvents.contains(WindowState.MINIMIZED)).toBe(true)

                    impl.setUndecorated(true)
                    impl.startSystemMove()
                    impl.setNavBarNative(null)
                    impl.setBottomNavigationBarNative(null)
                    impl.setMenuBarNative(null)
                    menuBar.dispose()
                    navBar.dispose()
                    bottomNav.dispose()
                    fsChild.dispose()
                } finally {
                    ImageLoader.evictFromCache("memory://w4_win_icon_16")
                    impl.closeWindow()
                }
            }
        } finally {
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }

    test("SwingDialogWindowImpl and SwingDockWindowImpl lifecycle, bounds, owner attachment, and disposal") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        try {
            w4RunEdtAware {
                val ownerWin = SwingWindowImpl()
                val dialog = SwingDialogWindowImpl()
                val dockWin = SwingDockWindowImpl()
                try {
                    val content = SwingTextImpl("span", "dialog-msg").apply { setText("Dialog Body") }
                    dialog.setTitle("Wave4 Dialog")
                    dialog.setModal(true)
                    dialog.setPresentationStyle(DialogPresentationStyle.MODAL_CENTERED)
                    dialog.setPreferredSize(Size(360, 220))
                    dialog.setBounds(50, 60, 400, 260)
                    dialog.addChildNative(content, 0)
                    var closedCount = 0
                    dialog.setOnDialogClosed { closedCount++ }
                    dialog.showDialog(ownerWin)
                    expect(ownerWin.ownedDialogWindows.contains(dialog)).toBe(true)
                    dialog.bringToFront()
                    dialog.closeDialog()
                    expect(closedCount).toBe(1)
                    expect(ownerWin.ownedDialogWindows.contains(dialog)).toBe(false)

                    // Re-show without owner and then dispose directly
                    dialog.showDialog(null)
                    dialog.dispose()
                    content.dispose()

                    // SwingDockWindowImpl
                    expect(dockWin.isToolModalWindow).toBe(true)
                    expect(dockWin.hasTaskbarEntry).toBe(false)
                    expect(dockWin.isMinimizable).toBe(false)
                    expect(dockWin.isAlwaysOnTopOfOwner).toBe(true)

                    dockWin.setTitle("Tool Dock")
                    dockWin.setWindowBounds(Rect(80, 90, 260, 180))
                    var dockCloseRequested = 0
                    dockWin.setOnDockWindowCloseRequested { dockCloseRequested++ }
                    dockWin.attachToOwnerWindow(ownerWin)
                    expect(dockWin.ownerWindow === ownerWin).toBe(true)
                    dockWin.showDockWindow()
                    dockWin.bringToFront()
                    expect(dockWin.zOrderLayer > 0).toBe(true)
                    dockWin.attachToOwnerWindow(null)
                    dockWin.hideDockWindow()
                    dockWin.dispose()
                } finally {
                    dialog.dispose()
                    dockWin.dispose()
                    ownerWin.closeWindow()
                }
            }
        } finally {
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }

    test("SwingStandardDialogsImpl responders and headless fail-fast guards") {
        val dlg = SwingStandardDialogsImpl()
        try {
            // Test all responder paths with varied BootstrapType and custom labels
            var alertTitle = ""
            dlg.alertResponder = { title, _, _, ok -> alertTitle = "$title:$ok" }
            dlg.confirmResponder = { _, _, ok, cancel, type -> type == BootstrapType.WARNING && ok == "Proceed" && cancel == "Abort" }
            dlg.promptResponder = { _, _, def, ph, _, _ -> "$def|$ph" }
            dlg.choiceResponder = { _, _, opts, sel -> if (sel in opts.indices) sel else null }
            dlg.colorResponder = { _, init -> init }

            var alertDismissed = 0
            dlg.showAlert(null, "Warn", "Check input", BootstrapType.DANGER, "Ack") { alertDismissed++ }
            expect(alertTitle).toBe("Warn:Ack")
            expect(alertDismissed).toBe(1)

            var confOut: Boolean? = null
            dlg.showConfirm(null, "Confirm", "Continue?", "Proceed", "Abort", BootstrapType.WARNING) { confOut = it }
            expect(confOut).toBe(true)

            var promptOut: String? = null
            dlg.showPrompt(null, "Name", "Enter:", "Alice", "Type here", "Save", "Back") { promptOut = it }
            expect(promptOut).toBe("Alice|Type here")

            var choiceOut: Int? = null
            dlg.showChoice(null, "Pick", "One:", listOf("A", "B", "C"), 2) { choiceOut = it }
            expect(choiceOut).toBe(2)

            var colorOut: RgbaColor? = null
            dlg.showColorChooser(null, "Accent", RgbaColor(10, 20, 30, 255)) { colorOut = it }
            expect(colorOut).toEqual(RgbaColor(10, 20, 30, 255))

            dlg.resetTestResponders()

            // Only invoke un-responded paths when headless so non-headless CI/local runs never block on modal JOptionPane!
            if (GraphicsEnvironment.isHeadless()) {
                var throwsCount = 0
                try { dlg.showAlert(null, "T", "M", BootstrapType.INFO, "OK") {} } catch (_: IllegalStateException) { throwsCount++ }
                try { dlg.showConfirm(null, "T", "M", "OK", "Cancel", BootstrapType.PRIMARY) {} } catch (_: IllegalStateException) { throwsCount++ }
                try { dlg.showPrompt(null, "T", "M", "d", "", "OK", "Cancel") {} } catch (_: IllegalStateException) { throwsCount++ }
                try { dlg.showChoice(null, "T", "M", listOf("A"), 0) {} } catch (_: IllegalStateException) { throwsCount++ }
                try { dlg.showColorChooser(null, "T", RgbaColor.BLACK) {} } catch (_: IllegalStateException) { throwsCount++ }
                expect(throwsCount).toBe(5)
            }
        } finally {
            dlg.dispose()
        }
    }
}
