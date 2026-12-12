package com.nexustools.genericui.swing

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Color
import java.awt.Component
import java.awt.GraphicsEnvironment
import java.awt.event.ComponentEvent
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import java.beans.PropertyChangeEvent
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JEditorPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.SwingUtilities

private fun w7RunEdt(block: () -> Unit) {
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

private fun w7DispatchMouse(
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
val swingWave7WindowAndLayoutSuite: JestSuiteNode = jestSuite("SwingWave7WindowAndLayoutTest") {

    test("SwingWindowImpl icon loading, frame events, drag target, startSystemMove, and SwingDialogWindowImpl edges") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val prevCodec = ImageLoader.activeNativeCodec
        val tempDir = Files.createTempDirectory("gui-w7-win-").toFile()
        val tempPng = File(tempDir, "win-icon.png")
        try {
            val img = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB).apply {
                val g = createGraphics()
                g.color = Color.CYAN
                g.fillRect(0, 0, 16, 16)
                g.dispose()
            }
            ImageIO.write(img, "png", tempPng)

            w7RunEdt {
                val win = SwingWindowImpl()
                val ownerWin = SwingWindowImpl()
                val dialog = SwingDialogWindowImpl()
                val dragHeader = SwingContainerImpl("drag-header")
                val childBtn = SwingButtonImpl()
                try {
                    ImageLoader.activeNativeCodec = null
                    win.setWindowIcon(tempPng.absolutePath)
                    win.setWindowIcon("res://missing/wave7-icon.png")

                    dragHeader.setAttribute("data-window-drag-region", "true")
                    dragHeader.applyComponentStyle(ComponentStyle().apply {
                        position = CssPosition.ABSOLUTE
                        left = CssLength.px(0)
                        top = CssLength.px(0)
                        width = CssLength.px(200)
                        height = CssLength.px(32)
                    })
                    win.addChildNative(dragHeader, -1)
                    win.setUndecorated(true)
                    win.setWindowSize(Size(360, 260))
                    win.setWindowPosition(80, 90)

                    var movedCount = 0
                    win.setOnWindowMoved { _, _ -> movedCount++ }

                    val frame = win.jFrame
                    if (frame != null && !GraphicsEnvironment.isHeadless()) {
                        frame.setBounds(80, 90, 360, 260)
                        frame.isVisible = true
                        try {
                            val resizeEv = ComponentEvent(frame, ComponentEvent.COMPONENT_RESIZED)
                            val moveEv = ComponentEvent(frame, ComponentEvent.COMPONENT_MOVED)
                            frame.setLocation(120, 130)
                            frame.componentListeners.forEach {
                                it.componentResized(resizeEv)
                                it.componentMoved(moveEv)
                            }
                            expect(movedCount >= 1).toBe(true)

                            win.configureAsToolModalWindow(
                                ownerWindow = ownerWin,
                                showInTaskbar = false,
                                minimizable = false,
                                alwaysOnTopOfOwner = true
                            )
                            val deiconEv = WindowEvent(frame, WindowEvent.WINDOW_DEICONIFIED)
                            frame.windowListeners.forEach { it.windowDeiconified(deiconEv) }

                            // Dispatch mouse press directly on dragHeader.nativeWidget to hit isWindowDragTarget
                            w7DispatchMouse(dragHeader.nativeWidget, MouseEvent.MOUSE_PRESSED, 10, 10, 130, 140)
                            w7DispatchMouse(dragHeader.nativeWidget, MouseEvent.MOUSE_RELEASED, 10, 10, 130, 140)

                            win.startSystemMove()
                            w7DispatchMouse(win.nativeWidget, MouseEvent.MOUSE_RELEASED, 10, 10, 130, 140)
                        } finally {
                            frame.isVisible = false
                        }
                    }

                    // SwingDialogWindowImpl re-add same child, setPreferredSize, and setBounds with zero-sized bodyPanel
                    dialog.addChildNative(childBtn, -1)
                    dialog.addChildNative(childBtn, 0)
                    dialog.setPreferredSize(Size(300, 220))
                    dialog.setBounds(10, 20, 320, 240)
                    dialog.showDialog(win)
                    dialog.closeDialog()
                } finally {
                    dialog.closeDialog()
                    dialog.dispose()
                    win.jFrame?.isVisible = false
                    win.dispose()
                    ownerWin.jFrame?.isVisible = false
                    ownerWin.dispose()
                }
            }
        } finally {
            ImageLoader.activeNativeCodec = prevCodec
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
            tempDir.deleteRecursively()
        }
    }

    test("SwingApplicationImpl, SwingBaseNativeImpl, SwingFlexLayoutManager, SwingOverflowScrollSupport, SwingPreferenceStoreImpl, and SwingAnimationNativeImpl") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val origOs = System.getProperty("os.name")
        val tempDir = Files.createTempDirectory("gui-w7-store-").toFile()
        val app = SwingApplicationImpl()
        val swingFactory = SwingNativeFactory()
        GenericUI.initialize(swingFactory)
        val win = Window(title = "Wave7", initialSize = Size(300, 220))
        val anim = SwingAnimationNativeImpl()
        try {
            win.addChild(Container())
            win.show()
            // SwingApplicationImpl theme detection & window registry
            expect(app.detectSystemThemeMode()).toBeNotNull()
            expect(SwingApplicationImpl.isWindowsOs("Windows 11")).toBe(true)
            expect(SwingApplicationImpl.isLinuxOs("Linux")).toBe(true)
            expect(SwingApplicationImpl.isMacOs("macOS")).toBe(true)
            expect(SwingApplicationImpl.parseWindowsAppsUseLightThemeOutput("AppsUseLightTheme REG_DWORD 1")).toEqual(ThemeMode.LIGHT)
            expect(SwingApplicationImpl.parseKdeGlobalsTheme("LookAndFeelPackage=org.kde.breezelight.desktop")).toEqual(ThemeMode.LIGHT)
            expect(SwingApplicationImpl.parseKdeGlobalsTheme("LookAndFeelPackage=org.kde.breeze.desktop")).toBeNull()
            expect(SwingApplicationImpl.parseKdeGlobalsTheme("ColorScheme=BreezeDark")).toEqual(ThemeMode.DARK)

            SwingApplicationImpl.resetSystemThemeCacheForTests()
            System.setProperty("os.name", "Linux")
            expect(SwingApplicationImpl.detectJvmSystemTheme()).toBeNotNull()
            if (origOs != null) System.setProperty("os.name", origOs)

            app.registerWindow(win)
            expect(app.getWindows().size).toEqual(1)
            app.setThemeMode(ThemeMode.DARK)
            app.setThemeMode(ThemeMode.LIGHT)
            app.unregisterWindow(win)
            expect(app.getWindows().isEmpty()).toBe(true)

            // SwingBaseNativeImpl typography weights, contextMenu, logicalBounds, focusable, gradient
            val styled = SwingStyledContainerImpl("div", "card")
            expect(styled.getBounds()).toEqual(Rect(0, 0, 200, 40))
            for (fw in listOf(
                FontWeight.LIGHTER,
                FontWeight.LIGHT,
                FontWeight.NORMAL,
                FontWeight.MEDIUM,
                FontWeight.SEMIBOLD,
                FontWeight.BOLD,
                FontWeight.BOLDER
            )) {
                styled.applyComponentStyle(ComponentStyle().apply {
                    fontWeight = fw
                    width = CssLength.percent(100f)
                    height = CssLength.percent(100f)
                })
            }
            styled.applyComputedStyle(ComputedStyle(textColor = RgbaColor(10, 20, 30, 200)))
            expect(styled.performContextMenu()).toBe(false)
            var ctxPos: Pair<Float, Float>? = null
            styled.setOnContextMenu { pe -> ctxPos = pe.x to pe.y }
            expect(styled.performContextMenu(14f, 18f)).toBe(true)
            expect(ctxPos).toEqual(14f to 18f)
            styled.setFocusable(false)
            styled.setFocusable(false)
            styled.dispose()

            // SwingFlexLayoutManager HStack measurePreferredSize with flexGrow + percent width & JScrollPane/JEditorPane measurers
            val rowPanel = SwingContainerImpl("div", "hstack")
            rowPanel.addClass("d-flex flex-row w-100 h-100")
            val flexChild = SwingContainerImpl("div", "box")
            flexChild.addClass("w-50 h-50")
            flexChild.applyComponentStyle(ComponentStyle().apply {
                flexGrow = 1f
                width = CssLength.percent(50f)
                minWidth = CssLength.px(20)
                marginLeft = CssLength.px(4)
                marginRight = CssLength.px(4)
            })
            rowPanel.addChildNative(flexChild, -1)
            val emptyScrollPane = JScrollPane()
            rowPanel.nativeWidget.add(emptyScrollPane)
            val editorPane = JEditorPane().apply {
                text = "Sample editor text"
                setSize(120, 40)
            }
            rowPanel.nativeWidget.add(editorPane)
            val lm = rowPanel.nativeWidget.layout as SwingFlexLayoutManager
            val prefDim = lm.measurePreferredSize(rowPanel.nativeWidget, 200, 100, shrinkWrapWidth = true)
            expect(prefDim.width >= 1).toBe(true)
            expect(prefDim.height >= 1).toBe(true)
            rowPanel.nativeWidget.setBounds(0, 0, 200, 100)
            SwingFlexLayoutManager.layoutTreeNow(rowPanel.nativeWidget)

            // SwingOverflowScrollSupport non-SwingLayoutPanel host, VISIBLE hitTest, and rounded clip collapse
            val plainHost = JPanel(null)
            plainHost.setSize(120, 80)
            val overflowContainer = SwingContainerImpl("div", "ov")
            val plainSupport = SwingOverflowScrollSupport(
                owner = overflowContainer,
                hostPanel = plainHost
            )
            plainSupport.syncOverflowPolicy(OverflowBehavior.SCROLL, OverflowBehavior.SCROLL)
            val childPanel = JPanel().apply { setBounds(10, 10, 220, 180) }
            plainHost.add(childPanel)
            plainSupport.updateLayoutResult(
                hostWidth = 120,
                hostHeight = 80,
                paddingBox = Rect(12, 12, 96, 56),
                contentExtentWidth = 240,
                contentExtentHeight = 200,
                logicalBounds = mapOf(childPanel to Rect(10, 10, 220, 180))
            )
            plainHost.removeAll()
            plainSupport.updateLayoutResult(
                hostWidth = 120,
                hostHeight = 80,
                paddingBox = Rect(12, 12, 96, 56),
                contentExtentWidth = 240,
                contentExtentHeight = 200,
                logicalBounds = emptyMap()
            )
            plainSupport.syncOverflowPolicy(OverflowBehavior.VISIBLE, OverflowBehavior.VISIBLE)
            plainHost.add(childPanel)
            expect(plainSupport.hitTestContains(150, 120, superContains = false)).toBe(true)
            expect(plainSupport.hitTestContains(500, 500, superContains = false)).toBe(false)

            // Paint rounded clip collapse (borderRadius < padding)
            overflowContainer.setPaddingInternal(com.nexustools.genericui.geometry.EdgeInsets(20, 20, 20, 20))
            overflowContainer.nativeWidget.putClientProperty("borderRadiusPx", 4f)
            overflowContainer.nativeWidget.setSize(100, 80)
            val paintImg = BufferedImage(100, 80, BufferedImage.TYPE_INT_ARGB)
            val pg = paintImg.createGraphics()
            try {
                overflowContainer.nativeWidget.paint(pg)
            } finally {
                pg.dispose()
            }
            overflowContainer.dispose()
            rowPanel.dispose()

            // SwingPreferenceStoreImpl static helpers & watch service polling
            expect(SwingPreferenceStoreImpl.sanitizeKey("user/theme:mode").isNotEmpty()).toBe(true)
            val winDir = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(
                appName = "Wave7App",
                osNameOverride = "Windows 11",
                envProvider = { null },
                userHomeProvider = { tempDir.absolutePath }
            )
            expect(winDir.path.contains("Wave7App")).toBe(true)
            val macDir = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(
                appName = "Wave7App",
                osNameOverride = "Mac OS X",
                envProvider = { null },
                userHomeProvider = { tempDir.absolutePath }
            )
            expect(macDir.path.contains("Wave7App")).toBe(true)

            val store = SwingPreferenceStoreImpl(appName = "wave7-store", customDirectory = tempDir)
            try {
                store.writeValue("k1", BinaryValue.ofString("v1"))
                store.pollWatchServiceEvents()
                store.remove("k1")
                store.pollWatchServiceEvents()
            } finally {
                store.dispose()
            }

            // SwingAnimationNativeImpl window tracking, promotion, & VBlank pacer thread start/stop
            val swingWin = SwingWindowImpl()
            try {
                val comp: Component = swingWin.jFrame ?: swingWin.nativeWidget
                anim.registerWindow(comp)
                expect(anim.getTrackedWindowCount() >= 1).toBe(true)
                expect(anim.isFrameTickInFlight).toBe(false)
                val watcherId = anim.watchVBlank { _, _, _ -> }
                Thread.sleep(30)
                anim.registerWindow(comp)
                swingWin.jFrame?.let { f ->
                    val actEv = WindowEvent(f, WindowEvent.WINDOW_ACTIVATED)
                    val deiconEv = WindowEvent(f, WindowEvent.WINDOW_DEICONIFIED)
                    val focusEv = WindowEvent(f, WindowEvent.WINDOW_GAINED_FOCUS)
                    f.windowListeners.forEach {
                        it.windowActivated(actEv)
                        it.windowDeiconified(deiconEv)
                    }
                    f.windowFocusListeners.forEach {
                        it.windowGainedFocus(focusEv)
                        it.windowLostFocus(focusEv)
                    }
                    val gcEvt = PropertyChangeEvent(f, "graphicsConfiguration", null, f.graphicsConfiguration)
                    f.getPropertyChangeListeners("graphicsConfiguration").forEach { it.propertyChange(gcEvt) }
                }
                anim.unwatchVBlank(watcherId)
                anim.unregisterWindow(comp)
            } finally {
                swingWin.jFrame?.isVisible = false
                swingWin.dispose()
            }
        } finally {
            if (origOs != null) System.setProperty("os.name", origOs)
            anim.dispose()
            (win.nativeImpl as? SwingWindowImpl)?.jFrame?.isVisible = false
            win.close()
            win.dispose()
            app.dispose()
            GenericUI.activeFactory = null
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
            tempDir.deleteRecursively()
        }
    }
}
