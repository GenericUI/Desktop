package com.nexustools.genericui.swing

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.PopupMouseCaptureManager
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.AnimatedImage
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageMetadata
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.image.ImageCodecNativeImpl
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Color
import java.awt.Component
import java.awt.GraphicsEnvironment
import java.awt.event.ComponentEvent
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities

private fun w9RunEdt(block: () -> Unit) {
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

private fun w9FireMouse(
    target: Component,
    id: Int,
    x: Int,
    y: Int,
    xOnScreen: Int,
    yOnScreen: Int,
    button: Int = MouseEvent.BUTTON1,
    modifiers: Int = MouseEvent.BUTTON1_DOWN_MASK,
    consume: Boolean = false
) {
    val ev = MouseEvent(target, id, System.currentTimeMillis(), modifiers, x, y, xOnScreen, yOnScreen, 1, false, button)
    if (consume) ev.consume()
    for (l in target.mouseListeners) {
        when (id) {
            MouseEvent.MOUSE_PRESSED -> l.mousePressed(ev)
            MouseEvent.MOUSE_RELEASED -> l.mouseReleased(ev)
            MouseEvent.MOUSE_EXITED -> l.mouseExited(ev)
            MouseEvent.MOUSE_CLICKED -> l.mouseClicked(ev)
        }
    }
    for (l in target.mouseMotionListeners) {
        when (id) {
            MouseEvent.MOUSE_MOVED -> l.mouseMoved(ev)
            MouseEvent.MOUSE_DRAGGED -> l.mouseDragged(ev)
        }
    }
}

@JestSuite
val wave9SwingWindowAndLayoutSuite: JestSuiteNode = jestSuite("Wave9SwingWindowAndLayoutTest") {

    it("covers SwingWindowImpl undecorated edges, resize/move, interactive display states, icon fallbacks, and fullscreen element") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        val prevCodec = ImageLoader.activeNativeCodec
        val tempDir = Files.createTempDirectory("w9_win_icon_").toFile()
        val iconFile = File(tempDir, "w9-icon.png")
        try {
            val iconImg = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB).apply {
                val g = createGraphics()
                g.color = Color.MAGENTA
                g.fillRect(0, 0, 16, 16)
                g.dispose()
            }
            ImageIO.write(iconImg, "png", iconFile)

            w9RunEdt {
                val win = SwingWindowImpl()
                val owner = SwingWindowImpl()
                val fsChild = SwingContainerImpl("fs-child")
                val btnChild = SwingButtonImpl().apply { setText("Close") }
                try {
                    // Codec returning null forces fallback to local file ImageIO.read
                    ImageLoader.activeNativeCodec = object : ImageCodecNativeImpl {
                        override val codecBackendName: String = "Wave9NullCodec"
                        override var isDisposed: Boolean = false
                        override fun probeMetadata(source: ImageSource): ImageMetadata? = null
                        override fun decode(source: ImageSource, options: ImageDecodeOptions): ImageBuffer? = null
                        override fun decodeAnimated(source: ImageSource, options: ImageDecodeOptions): AnimatedImage? = null
                        override fun encode(buffer: ImageBuffer, options: ImageEncodeOptions): ByteArray? = null
                        override fun dispose() { isDisposed = true }
                    }
                    win.setWindowIcon(iconFile.absolutePath)
                    expect(win.getWindowIconPath()).toEqual(iconFile.absolutePath)
                    win.setWindowIcon("https://example.invalid/icon.png")
                    win.setWindowIcon(null)
                    expect(win.getWindowIconPath()).toBeNull()

                    win.setTitle("Wave9 Window")
                    expect(win.getTitle()).toEqual("Wave9 Window")
                    win.setMinWindowSize(Size(220, 140))
                    expect(win.getMinWindowSize()).toEqual(Size(220, 140))
                    win.setAspectRatio(16.0 / 9.0)
                    expect(win.getAspectRatio()).toEqual(16.0 / 9.0)
                    win.setWindowPosition(40, 50)
                    expect(win.hasExplicitWindowPosition()).toBe(true)
                    expect(win.getWindowPosition().x).toEqual(40f)
                    expect(win.getWindowPosition().y).toEqual(50f)

                    win.configureAsToolModalWindow(owner, showInTaskbar = false, minimizable = false, alwaysOnTopOfOwner = true)
                    expect(win.ownerWindow === owner).toBe(true)

                    win.setFullscreenElement(fsChild)
                    expect(win.getFullscreenElement() === fsChild).toBe(true)
                    win.setFullscreenElement(null)
                    expect(win.getFullscreenElement()).toBeNull()

                    if (!GraphicsEnvironment.isHeadless() && win.jFrame != null) {
                        val frame = win.jFrame!!
                        SwingApplicationImpl.interactiveSwingGuiEnabled = true
                        try {
                            // 1. Show in NORMAL state, test undecorated + displayable re-creation + resize/move edges
                            win.setVisible(true)
                            win.setWindowSize(Size(360, 240))
                            win.showWindow()
                            expect(frame.isVisible).toBe(true)

                            win.setUndecorated(true)
                            expect(win.isUndecorated()).toBe(true)
                            win.addChildNative(btnChild, -1)
                            btnChild.nativeWidget.setBounds(40, 40, 80, 28)

                            val fx = frame.x
                            val fy = frame.y
                            val fw = frame.width
                            val fh = frame.height

                            // Move across all 8 edge zones + interior + protected control + exit
                            val edgePoints = listOf(
                                1 to 1,                 // NW
                                fw - 2 to 1,            // NE
                                1 to fh - 2,            // SW
                                fw - 2 to fh - 2,       // SE
                                1 to fh / 2,            // W
                                fw - 2 to fh / 2,       // E
                                fw / 2 to 1,            // N
                                fw / 2 to fh - 2,       // S
                                fw / 2 to fh / 2        // interior
                            )
                            for ((px, py) in edgePoints) {
                                w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_MOVED, px, py, fx + px, fy + py, button = 0, modifiers = 0)
                            }
                            w9FireMouse(btnChild.nativeWidget, MouseEvent.MOUSE_MOVED, 5, 5, fx + 45, fy + 45, button = 0, modifiers = 0)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_EXITED, 0, 0, fx, fy, button = 0, modifiers = 0)

                            // Horizontal-only edge resize (E), Vertical-only edge resize (S), Diagonal (SE) with aspect ratio
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, fw - 2, fh / 2, fx + fw - 2, fy + fh / 2)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, fw + 30, fh / 2, fx + fw + 30, fy + fh / 2)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, fw + 30, fh / 2, fx + fw + 30, fy + fh / 2)

                            val fx2 = frame.x; val fy2 = frame.y; val fw2 = frame.width; val fh2 = frame.height
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, fw2 / 2, fh2 - 2, fx2 + fw2 / 2, fy2 + fh2 - 2)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, fw2 / 2, fh2 + 24, fx2 + fw2 / 2, fy2 + fh2 + 24)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, fw2 / 2, fh2 + 24, fx2 + fw2 / 2, fy2 + fh2 + 24)

                            val fx3 = frame.x; val fy3 = frame.y; val fw3 = frame.width; val fh3 = frame.height
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, fw3 - 2, fh3 - 2, fx3 + fw3 - 2, fy3 + fh3 - 2)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, 10, 10, fx3 + 10, fy3 + 10)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, 10, 10, fx3 + 10, fy3 + 10)

                            // Interior drag move + consumed MOUSE_RELEASED
                            val fx4 = frame.x; val fy4 = frame.y; val fw4 = frame.width; val fh4 = frame.height
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_PRESSED, fw4 / 2, fh4 / 2, fx4 + fw4 / 2, fy4 + fh4 / 2)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_DRAGGED, fw4 / 2 + 12, fh4 / 2 + 8, fx4 + fw4 / 2 + 12, fy4 + fh4 / 2 + 8)
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, fw4 / 2 + 12, fh4 / 2 + 8, fx4 + fw4 / 2 + 12, fy4 + fh4 / 2 + 8, consume = true)

                            // Window states while interactive display is enabled
                            win.setWindowState(WindowState.MAXIMIZED)
                            expect(win.getWindowState()).toBeNotNull()
                            win.setWindowState(WindowState.MINIMIZED)
                            win.setWindowState(WindowState.FULLSCREEN)
                            expect(win.isFullscreen()).toBe(true)
                            win.setWindowState(WindowState.NORMAL)
                            win.setFullscreen(true)
                            win.showWindow()
                            win.setFullscreen(false)
                            win.setUndecorated(false)
                            win.setVisible(false)
                            // MOUSE_RELEASED while frame not visible
                            w9FireMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, 5, 5, fx4 + 5, fy4 + 5)
                        } finally {
                            frame.isVisible = false
                            SwingApplicationImpl.interactiveSwingGuiEnabled = false
                        }
                    }

                    // Window state changes & resize clamping in non-interactive mode
                    win.setWindowState(WindowState.FULLSCREEN)
                    win.setWindowState(WindowState.MINIMIZED)
                    win.setWindowState(WindowState.MAXIMIZED)
                    win.setWindowState(WindowState.NORMAL)
                    win.handleHostFrameResized(400, 300, 8, 24, 8, 8, JFrame.MAXIMIZED_BOTH)
                    win.handleHostFrameResized(400, 300, 8, 24, 8, 8, JFrame.ICONIFIED)
                    win.handleHostFrameResized(400, 300, 8, 24, 8, 8, JFrame.NORMAL)
                } finally {
                    btnChild.dispose()
                    fsChild.dispose()
                    win.jFrame?.isVisible = false
                    win.dispose()
                    owner.jFrame?.isVisible = false
                    owner.dispose()
                }
            }
        } finally {
            ImageLoader.activeNativeCodec = prevCodec
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
            tempDir.deleteRecursively()
        }
    }

    it("covers SwingFlexLayoutManager shrink-wrap flexGrow, containing blocks, re-entrant measurement, and SwingBaseNativeImpl edges") {
        // 1. Shrink-wrap flex row with flexGrow > 0 and no w-100 on root (hits lines 170-212)
        val flexRow = SwingContainerImpl("div", "flex-row")
        flexRow.applyComponentStyle(ComponentStyle().apply {
            display = CssDisplay.FLEX
            gap = CssLength.px(8)
        })
        val growChild = SwingContainerImpl("div", "grow-box")
        growChild.applyComponentStyle(ComponentStyle().apply {
            flexGrow = 1f
            width = CssLength.px(50)
            minWidth = CssLength.px(30)
            marginLeft = CssLength.px(4)
            marginRight = CssLength.px(6)
        })
        val fixedChild = SwingContainerImpl("div", "fixed-box")
        fixedChild.applyComponentStyle(ComponentStyle().apply {
            width = CssLength.px(40)
            height = CssLength.px(25)
        })
        flexRow.addChildNative(growChild, -1)
        flexRow.addChildNative(fixedChild, -1)
        val lm = flexRow.nativeWidget.layout as SwingFlexLayoutManager
        val shrinkPref = lm.measurePreferredSize(flexRow.nativeWidget, 300, 120, shrinkWrapWidth = true)
        expect(shrinkPref.width >= 1).toBe(true)

        // 2. Positioned containing-block lookup & computePositionedChildBox
        val outerAbs = SwingContainerImpl("div", "outer")
        outerAbs.applyComponentStyle(ComponentStyle().apply {
            position = CssPosition.RELATIVE
            width = CssLength.px(300)
            height = CssLength.px(200)
        })
        val midStatic = SwingContainerImpl("div", "mid")
        val absChild = SwingContainerImpl("div", "abs")
        absChild.applyComponentStyle(ComponentStyle().apply {
            position = CssPosition.ABSOLUTE
            left = CssLength.px(12)
            top = CssLength.px(14)
            width = CssLength.px(60)
            height = CssLength.px(30)
        })
        val fixedPosChild = SwingContainerImpl("div", "fixed")
        fixedPosChild.applyComponentStyle(ComponentStyle().apply {
            position = CssPosition.FIXED
            right = CssLength.px(8)
            bottom = CssLength.px(8)
            width = CssLength.px(40)
            height = CssLength.px(20)
        })
        val stickyChild = SwingContainerImpl("div", "sticky")
        stickyChild.applyComponentBootstrap(ComponentBootstrap().apply {
            position = PositionMode.STICKY
        })
        midStatic.addChildNative(absChild, -1)
        midStatic.addChildNative(fixedPosChild, -1)
        midStatic.addChildNative(stickyChild, -1)
        outerAbs.addChildNative(midStatic, -1)
        outerAbs.nativeWidget.setBounds(0, 0, 300, 200)
        SwingFlexLayoutManager.layoutTreeNow(outerAbs.nativeWidget)
        val computedAbs = SwingFlexLayoutManager.computePositionedChildBox(midStatic.nativeWidget, absChild.nativeWidget, 300, 200)
        expect(computedAbs).toBeNotNull()

        // 3. Re-entrant measurePreferredSize guard via custom Container subclass calling measurePreferredSize during getPreferredSize
        val reentrantHost = JPanel(SwingFlexLayoutManager())
        val selfMeasuringChild = object : JPanel() {
            override fun getPreferredSize(): java.awt.Dimension {
                return (reentrantHost.layout as SwingFlexLayoutManager).measurePreferredSize(reentrantHost, 120, 80, shrinkWrapWidth = true)
            }
        }
        reentrantHost.add(selfMeasuringChild)
        val reentrantPref = (reentrantHost.layout as SwingFlexLayoutManager).measurePreferredSize(reentrantHost, 120, 80, shrinkWrapWidth = true)
        expect(reentrantPref.width >= 1).toBe(true)

        // 4. SwingIntrinsicSizeMeasurer empty JLabel branch
        val emptyLbl = JLabel("")
        val emptyLblSize = SwingIntrinsicSizeMeasurer.measureIntrinsicSize(emptyLbl, 100, 40)
        expect(emptyLblSize.height >= 16).toBe(true)

        // 5. SwingBaseNativeImpl: disabled/consumed mouse events, FontWeight without numericWeight, Custom cursor, PopupMouseCaptureManager
        val baseComp = SwingStyledContainerImpl("div", "w9-base")
        var clickCount = 0
        baseComp.setOnClick { clickCount++ }
        baseComp.setEnabled(false)
        w9FireMouse(baseComp.nativeWidget, MouseEvent.MOUSE_PRESSED, 5, 5, 5, 5)
        w9FireMouse(baseComp.nativeWidget, MouseEvent.MOUSE_RELEASED, 5, 5, 5, 5)
        w9FireMouse(baseComp.nativeWidget, MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5)
        expect(clickCount).toEqual(0)

        baseComp.setEnabled(true)
        baseComp.applyComponentStyle(ComponentStyle().apply {
            backgroundImage = CssBackgroundImage.fromGradient(
                LinearGradient(0f, RgbaColor(255, 0, 0, 255), RgbaColor(0, 255, 0, 255))
            )
        })
        expect(baseComp.getBackgroundGradientInternal()).toBeNotNull()

        // Custom cursor with valid 2x2 ImageBuffer & missing URL fallback
        val validCursorImg = ImageBuffer(2, 2, PixelFormat.RGBA_8888)
        expect(baseComp.resolveAwtCursor(CssCustomCursor(imageBuffer = validCursorImg, hotspotX = 1, hotspotY = 1, fallback = CssCursor.POINTER))).toBeNotNull()
        expect(baseComp.resolveAwtCursor(CssCustomCursor(urlOrPath = "missing_w9_cursor.png", fallback = CssCursor.CROSSHAIR))).toBeNotNull()

        // PopupMouseCaptureManager intercept path
        val dummyPopup = SwingPopoverImpl()
        PopupMouseCaptureManager.registerNativePopup(
            nativePopup = dummyPopup,
            hitTester = { _, _, _ -> false },
            onDismiss = {}
        )
        try {
            w9FireMouse(baseComp.nativeWidget, MouseEvent.MOUSE_PRESSED, 10, 10, 10, 10)
            w9FireMouse(baseComp.nativeWidget, MouseEvent.MOUSE_RELEASED, 10, 10, 10, 10)
            w9FireMouse(baseComp.nativeWidget, MouseEvent.MOUSE_CLICKED, 10, 10, 10, 10)
        } finally {
            PopupMouseCaptureManager.unregisterNativePopup(dummyPopup)
            PopupMouseCaptureManager.clear()
            dummyPopup.dispose()
        }

        // Preserve native chrome with null foreground button
        val nullFgBtn = JButton("Native").apply { foreground = null }
        val btnWrapper = object : SwingBaseNativeImpl(nullFgBtn, "button") {}
        btnWrapper.applyComponentBootstrap(ComponentBootstrap().apply { display = DisplayMode.BLOCK })
        btnWrapper.dispose()

        baseComp.dispose()
        outerAbs.dispose()
        flexRow.dispose()
    }
}
