package com.nexustools.genericui.swing

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.TitleBar
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Component
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.LayoutManager2
import java.awt.event.ComponentEvent
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.nio.file.Files
import javax.swing.JPanel
import javax.swing.SwingUtilities

private fun w6RunEdt(block: () -> Unit) {
    if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
        block()
    } else {
        try {
            SwingUtilities.invokeAndWait { block() }
        } catch (e: InvocationTargetException) {
            throw e.cause ?: e
        }
    }
}

private fun w6DispatchMouse(
    target: Component,
    id: Int,
    x: Int,
    y: Int,
    xOnScreen: Int,
    yOnScreen: Int,
    button: Int = MouseEvent.BUTTON1,
    modifiers: Int = MouseEvent.BUTTON1_DOWN_MASK
) {
    val event = MouseEvent(
        target,
        id,
        System.currentTimeMillis(),
        modifiers,
        x,
        y,
        xOnScreen,
        yOnScreen,
        1,
        false,
        button
    )
    for (l in target.mouseListeners) {
        when (id) {
            MouseEvent.MOUSE_PRESSED -> l.mousePressed(event)
            MouseEvent.MOUSE_RELEASED -> l.mouseReleased(event)
            MouseEvent.MOUSE_EXITED -> l.mouseExited(event)
        }
    }
    for (l in target.mouseMotionListeners) {
        when (id) {
            MouseEvent.MOUSE_MOVED -> l.mouseMoved(event)
            MouseEvent.MOUSE_DRAGGED -> l.mouseDragged(event)
        }
    }
}

@JestSuite
val swingWave6WindowDeepSuite: JestSuiteNode = jestSuite("SwingWave6WindowDeepTest") {

    test("SwingWindowImpl undecorated edge resize, drag move, protected controls, and cursor lock") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        try {
            w6RunEdt {
                val win = SwingWindowImpl()
                val dragHeader = SwingContainerImpl("drag-header")
                val titleRegion = SwingContainerImpl("title-region")
                val closeBtn = SwingButtonImpl()
                val protectedCtrl = SwingContainerImpl("protected-ctrl")
                val clickChild = SwingContainerImpl("click-child")
                try {
                    val frame = win.jFrame
                    fun placeAbs(impl: SwingBaseNativeImpl, lx: Int, ly: Int, lw: Int, lh: Int) {
                        impl.applyComponentStyle(ComponentStyle().apply {
                            position = CssPosition.ABSOLUTE
                            left = CssLength.px(lx)
                            top = CssLength.px(ly)
                            width = CssLength.px(lw)
                            height = CssLength.px(lh)
                        })
                    }
                    dragHeader.setAttribute("data-window-drag-region", "true")
                    titleRegion.setAttribute("data-window-chrome-role", "title-bar")
                    protectedCtrl.setAttribute("data-window-chrome-role", com.nexustools.genericui.window.WindowChromeRole.CLOSE_BUTTON.attributeValue)
                    clickChild.setOnClick { }
                    closeBtn.setText("X")

                    placeAbs(dragHeader, 10, 10, 100, 24)
                    placeAbs(titleRegion, 120, 10, 100, 24)
                    placeAbs(protectedCtrl, 230, 10, 40, 24)
                    placeAbs(clickChild, 280, 10, 50, 24)
                    placeAbs(closeBtn, 340, 10, 40, 24)

                    win.addChildNative(dragHeader, -1)
                    win.addChildNative(titleRegion, -1)
                    win.addChildNative(protectedCtrl, -1)
                    win.addChildNative(clickChild, -1)
                    win.addChildNative(closeBtn, -1)

                    win.setUndecorated(true)
                    win.setWindowPosition(100, 100)
                    win.setMinWindowSize(Size(220, 160))
                    win.setWindowSize(Size(400, 300))
                    win.setAspectRatio(4.0 / 3.0)

                    val movedEvents = mutableListOf<Pair<Int, Int>>()
                    val resizedConfigs = mutableListOf<Pair<Int, Int>>()
                    win.setOnWindowMoved { x, y -> movedEvents.add(x to y) }
                    win.setOnWindowResize { cfg -> resizedConfigs.add(cfg.widthPx to cfg.heightPx) }

                    if (frame != null && !GraphicsEnvironment.isHeadless()) {
                        frame.setBounds(100, 100, 400, 300)
                        frame.isVisible = true
                        try {
                            // Hover all 8 edges/corners + interior + exit
                        val hoverCoords = listOf(
                            101 to 101, // NW
                            499 to 101, // NE
                            101 to 399, // SW
                            499 to 399, // SE
                            101 to 250, // W
                            499 to 250, // E
                            250 to 101, // N
                            250 to 399, // S
                            250 to 250  // interior -> resets cursor
                        )
                        for ((sx, sy) in hoverCoords) {
                            w6DispatchMouse(
                                win.nativeWidget,
                                MouseEvent.MOUSE_MOVED,
                                sx - 100,
                                sy - 100,
                                sx,
                                sy,
                                button = MouseEvent.NOBUTTON,
                                modifiers = 0
                            )
                        }
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_EXITED, 0, 0, 100, 100, MouseEvent.NOBUTTON, 0)

                        // Protected interactive targets prevent resize/drag start
                        for (protectedTarget in listOf(closeBtn.nativeWidget, protectedCtrl.nativeWidget, clickChild.nativeWidget)) {
                            w6DispatchMouse(
                                win.nativeWidget,
                                MouseEvent.MOUSE_PRESSED,
                                protectedTarget.x + 4,
                                protectedTarget.y + 4,
                                100 + protectedTarget.x + 4,
                                100 + protectedTarget.y + 4
                            )
                            w6DispatchMouse(
                                win.nativeWidget,
                                MouseEvent.MOUSE_RELEASED,
                                protectedTarget.x + 4,
                                protectedTarget.y + 4,
                                100 + protectedTarget.x + 4,
                                100 + protectedTarget.y + 4
                            )
                        }

                        // Horizontal-only edge resize (LEFT) with aspect ratio + min-size clamp
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, 1, 150, 101, 250)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, -40, 150, 60, 250)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, 300, 150, 400, 250)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, 300, 150, 400, 250)

                        // Vertical-only edge resize (TOP)
                        frame.setBounds(100, 100, 400, 300)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, 200, 1, 300, 101)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, 200, -30, 300, 70)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, 200, -30, 300, 70)

                        // Corner resize (BOTTOM-RIGHT)
                        frame.setBounds(100, 100, 400, 300)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, 398, 298, 498, 398)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, 440, 330, 540, 430)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, 440, 330, 540, 430)

                        // Window drag move via interior / drag-region
                        frame.setBounds(100, 100, 400, 300)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, 180, 180, 280, 280)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, 210, 205, 310, 305)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, 210, 205, 310, 305)
                        expect(movedEvents.isNotEmpty()).toBe(true)

                        // Drag via data-window-drag-region child (x=25, y=20 is inside dragHeader at 10,10..110,34)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, 25, 20, 125, 120)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, 35, 30, 135, 130)
                        w6DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, 35, 30, 135, 130)

                        // Consumed MOUSE_RELEASED clears active drag session
                        val dragSess = PointerDragManager.startWindowMoveDrag(lockedCursor = CssCursor.MOVE)
                        val consumedEv = MouseEvent(win.nativeWidget, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, 50, 50, 1, false, MouseEvent.BUTTON1)
                        consumedEv.consume()
                        for (l in win.nativeWidget.mouseListeners) {
                            l.mouseReleased(consumedEv)
                        }
                            dragSess.dispose()
                        } finally {
                            frame.isVisible = false
                        }
                    }
                    expect(resizedConfigs.isNotEmpty()).toBe(true)
                } finally {
                    PointerDragManager.activeSession?.dispose()
                    closeBtn.dispose()
                    clickChild.dispose()
                    protectedCtrl.dispose()
                    titleRegion.dispose()
                    dragHeader.dispose()
                    win.dispose()
                }
            }
        } finally {
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }

    test("SwingWindowImpl icon loading, center layout manager, JFrame listeners, chrome bars, and fullscreen element") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val tempDir = Files.createTempDirectory("w6_win_icon").toFile()
        try {
            ImageCacheManager.clearCache()
            val iconBuf = ImageBuffer(8, 8, PixelFormat.RGBA_8888).apply {
                fill(RgbaColor(40, 160, 240, 255))
            }
            val pngBytes = LibPngCodec.encode(iconBuf, 6)
            val iconFile = File(tempDir, "app_icon.png").apply { writeBytes(pngBytes) }

            w6RunEdt {
                val owner = SwingWindowImpl()
                val childA = SwingContainerImpl("center-a")
                val childB = SwingContainerImpl("center-b")
                val menuBar = SwingMenuBarImpl()
                val navBar = SwingNavbarImpl()
                val bottomNav = SwingBottomNavigationBarImpl()
                val fsTarget = SwingContainerImpl("fs-target")
                val dockWin = SwingDockWindowImpl()
                try {
                    // Window icon sync file, remote URL hook, missing res://, and null reset
                    owner.setWindowIcon(iconFile.absolutePath)
                    expect(owner.getWindowIconPath()).toBe(iconFile.absolutePath)
                    expect(owner.nativeWidget.getClientProperty("windowIconLoaded")).toBe(true)

                    ImageCacheManager.putInCache("https://w6.icon/logo.png", pngBytes, iconBuf)
                    owner.setWindowIcon("https://w6.icon/logo.png")
                    owner.setWindowIcon("res://missing_w6_icon.png")
                    owner.setWindowIcon(null)
                    expect(owner.getWindowIconPath()).toBeNull()

                    // Titlebar, menubar, navbar, bottom navigation bar
                    val tb = TitleBar(showMinimizeButton = false, showMaximizeButton = true, showCloseButton = true)
                    owner.applyTitleBarInstructions(tb)
                    expect(owner.nativeWidget.getClientProperty("minimizable")).toBe("false")
                    owner.setMenuBarNative(menuBar)
                    owner.setNavBarNative(navBar)
                    owner.setNavBarNative(null)
                    owner.setBottomNavigationBarNative(bottomNav)
                    owner.setBottomNavigationBarNative(null)

                    // CenterWindowContentLayoutManager & clearChildrenNative fallback
                    val hiddenPane = JPanel().apply { isVisible = false }
                    val centerHost = owner.nativeWidget.getComponent(0) as java.awt.Container
                    centerHost.add(hiddenPane)
                    centerHost.add(childA.nativeWidget)
                    val lm = centerHost.layout as LayoutManager2
                    lm.addLayoutComponent("tag", childA.nativeWidget)
                    expect(lm.getLayoutAlignmentX(centerHost)).toBe(0.5f)
                    expect(lm.getLayoutAlignmentY(centerHost)).toBe(0.0f)
                    expect(lm.maximumLayoutSize(centerHost).width > 0).toBe(true)
                    expect(lm.minimumLayoutSize(centerHost).width).toBe(1)
                    expect(lm.preferredLayoutSize(centerHost).width > 0).toBe(true)

                    owner.addChildNative(childB, 0)
                    owner.clearChildrenNative()

                    // Fullscreen element & minWindowSize clamping up
                    owner.setWindowSize(Size(300, 200))
                    owner.setMinWindowSize(Size(500, 350))
                    expect(owner.getWindowSize().width >= 500).toBe(true)

                    owner.setFullscreenElement(fsTarget, DisplayCutoutMode.SHORT_EDGES)
                    expect(owner.isFullscreen()).toBe(true)
                    expect(owner.getFullscreenElement()).toBe(fsTarget)
                    owner.setFullscreenElement(null, DisplayCutoutMode.DEFAULT)
                    expect(owner.isFullscreen()).toBe(false)

                    // Owned dock window registration & bringToFront
                    dockWin.attachToOwnerWindow(owner)
                    dockWin.showDockWindow()
                    owner.bringToFront()

                    // Direct JFrame listener callbacks (WindowStateListener, WindowListener, ComponentListener)
                    val frame = owner.jFrame
                    if (frame != null) {
                        owner.setAlwaysOnTop(true)
                        owner.setUndecorated(true)
                        owner.setAspectRatio(16.0 / 9.0)

                        for (wl in frame.windowStateListeners) {
                            wl.windowStateChanged(WindowEvent(frame, WindowEvent.WINDOW_STATE_CHANGED, Frame.NORMAL, Frame.MAXIMIZED_BOTH))
                            wl.windowStateChanged(WindowEvent(frame, WindowEvent.WINDOW_STATE_CHANGED, Frame.MAXIMIZED_BOTH, Frame.NORMAL))
                            wl.windowStateChanged(WindowEvent(frame, WindowEvent.WINDOW_STATE_CHANGED, Frame.NORMAL, Frame.ICONIFIED))
                            wl.windowStateChanged(WindowEvent(frame, WindowEvent.WINDOW_STATE_CHANGED, Frame.ICONIFIED, Frame.NORMAL))
                        }
                        for (wl in frame.windowListeners) {
                            wl.windowIconified(WindowEvent(frame, WindowEvent.WINDOW_ICONIFIED))
                            wl.windowDeiconified(WindowEvent(frame, WindowEvent.WINDOW_DEICONIFIED))
                            wl.windowActivated(WindowEvent(frame, WindowEvent.WINDOW_ACTIVATED))
                        }
                        for (cl in frame.componentListeners) {
                            cl.componentMoved(ComponentEvent(frame, ComponentEvent.COMPONENT_MOVED))
                            cl.componentResized(ComponentEvent(frame, ComponentEvent.COMPONENT_RESIZED))
                        }
                    }
                } finally {
                    dockWin.dispose()
                    fsTarget.dispose()
                    bottomNav.dispose()
                    navBar.dispose()
                    menuBar.dispose()
                    childB.dispose()
                    childA.dispose()
                    owner.dispose()
                }
            }
        } finally {
            ImageCacheManager.clearCache()
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
            tempDir.deleteRecursively()
        }
    }
}
