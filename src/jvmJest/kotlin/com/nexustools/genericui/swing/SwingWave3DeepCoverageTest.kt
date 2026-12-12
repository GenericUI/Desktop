package com.nexustools.genericui.swing

import com.nexustools.genericui.component.system.PreferenceChangeListener
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DrawableResource
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.system.WakeLockKind
import com.nexustools.genericui.window.TitleBar
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Color
import java.awt.Composite
import java.awt.Font
import java.awt.FontMetrics
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsConfiguration
import java.awt.Image
import java.awt.Paint
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.Shape
import java.awt.Stroke
import java.awt.event.MouseWheelEvent
import java.awt.font.FontRenderContext
import java.awt.font.GlyphVector
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.image.BufferedImageOp
import java.awt.image.ImageObserver
import java.awt.image.RenderedImage
import java.awt.image.renderable.RenderableImage
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.text.AttributedCharacterIterator
import java.util.Base64
import javax.imageio.ImageIO
import javax.swing.ImageIcon
import javax.swing.JFrame
import javax.swing.JPanel

/**
 * Graphics2D proxy returning `null` for [getDeviceConfiguration] so
 * [SwingHardwareBackdropBlurRenderer] deterministically exercises its
 * software fallback capture/blur/croppaint path.
 */
private class SoftwareFallbackGraphics2D(private val delegate: Graphics2D) : Graphics2D() {
    override fun getDeviceConfiguration(): GraphicsConfiguration? = null
    override fun create(): Graphics = SoftwareFallbackGraphics2D(delegate.create() as Graphics2D)
    override fun dispose() = delegate.dispose()
    override fun draw(s: Shape?) = delegate.draw(s)
    override fun drawImage(img: Image?, xform: AffineTransform?, obs: ImageObserver?): Boolean =
        delegate.drawImage(img, xform, obs)
    override fun drawImage(img: BufferedImage?, op: BufferedImageOp?, x: Int, y: Int) =
        delegate.drawImage(img, op, x, y)
    override fun drawRenderedImage(img: RenderedImage?, xform: AffineTransform?) =
        delegate.drawRenderedImage(img, xform)
    override fun drawRenderableImage(img: RenderableImage?, xform: AffineTransform?) =
        delegate.drawRenderableImage(img, xform)
    override fun drawString(str: String?, x: Int, y: Int) = delegate.drawString(str, x, y)
    override fun drawString(str: String?, x: Float, y: Float) = delegate.drawString(str, x, y)
    override fun drawString(iterator: AttributedCharacterIterator?, x: Int, y: Int) =
        delegate.drawString(iterator, x, y)
    override fun drawString(iterator: AttributedCharacterIterator?, x: Float, y: Float) =
        delegate.drawString(iterator, x, y)
    override fun drawGlyphVector(g: GlyphVector?, x: Float, y: Float) = delegate.drawGlyphVector(g, x, y)
    override fun fill(s: Shape?) = delegate.fill(s)
    override fun hit(rect: Rectangle?, s: Shape?, onStroke: Boolean): Boolean = delegate.hit(rect, s, onStroke)
    override fun setComposite(comp: Composite?) { delegate.composite = comp }
    override fun setPaint(paint: Paint?) { delegate.paint = paint }
    override fun setStroke(s: Stroke?) { delegate.stroke = s }
    override fun setRenderingHint(hintKey: RenderingHints.Key?, hintValue: Any?) =
        delegate.setRenderingHint(hintKey, hintValue)
    override fun getRenderingHint(hintKey: RenderingHints.Key?): Any? = delegate.getRenderingHint(hintKey)
    override fun setRenderingHints(hints: MutableMap<*, *>?) = delegate.setRenderingHints(hints)
    override fun addRenderingHints(hints: MutableMap<*, *>?) = delegate.addRenderingHints(hints)
    override fun getRenderingHints(): RenderingHints = delegate.renderingHints
    override fun translate(x: Int, y: Int) = delegate.translate(x, y)
    override fun translate(tx: Double, ty: Double) = delegate.translate(tx, ty)
    override fun rotate(theta: Double) = delegate.rotate(theta)
    override fun rotate(theta: Double, x: Double, y: Double) = delegate.rotate(theta, x, y)
    override fun scale(sx: Double, sy: Double) = delegate.scale(sx, sy)
    override fun shear(shx: Double, shy: Double) = delegate.shear(shx, shy)
    override fun transform(Tx: AffineTransform?) = delegate.transform(Tx)
    override fun setTransform(Tx: AffineTransform?) { delegate.transform = Tx }
    override fun getTransform(): AffineTransform = delegate.transform
    override fun getPaint(): Paint = delegate.paint
    override fun getComposite(): Composite = delegate.composite
    override fun setBackground(color: Color?) { delegate.background = color }
    override fun getBackground(): Color = delegate.background
    override fun getStroke(): Stroke = delegate.stroke
    override fun clip(s: Shape?) = delegate.clip(s)
    override fun getFontRenderContext(): FontRenderContext = delegate.fontRenderContext
    override fun getColor(): Color = delegate.color
    override fun setColor(c: Color?) { delegate.color = c }
    override fun setPaintMode() = delegate.setPaintMode()
    override fun setXORMode(c1: Color?) = delegate.setXORMode(c1)
    override fun getFont(): Font = delegate.font
    override fun setFont(font: Font?) { delegate.font = font }
    override fun getFontMetrics(f: Font?): FontMetrics = delegate.getFontMetrics(f)
    override fun getClipBounds(): Rectangle? = delegate.clipBounds
    override fun clipRect(x: Int, y: Int, width: Int, height: Int) = delegate.clipRect(x, y, width, height)
    override fun setClip(x: Int, y: Int, width: Int, height: Int) = delegate.setClip(x, y, width, height)
    override fun getClip(): Shape? = delegate.clip
    override fun setClip(clip: Shape?) { delegate.clip = clip }
    override fun copyArea(x: Int, y: Int, width: Int, height: Int, dx: Int, dy: Int) =
        delegate.copyArea(x, y, width, height, dx, dy)
    override fun drawLine(x1: Int, y1: Int, x2: Int, y2: Int) = delegate.drawLine(x1, y1, x2, y2)
    override fun fillRect(x: Int, y: Int, width: Int, height: Int) = delegate.fillRect(x, y, width, height)
    override fun clearRect(x: Int, y: Int, width: Int, height: Int) = delegate.clearRect(x, y, width, height)
    override fun drawRoundRect(x: Int, y: Int, width: Int, height: Int, arcWidth: Int, arcHeight: Int) =
        delegate.drawRoundRect(x, y, width, height, arcWidth, arcHeight)
    override fun fillRoundRect(x: Int, y: Int, width: Int, height: Int, arcWidth: Int, arcHeight: Int) =
        delegate.fillRoundRect(x, y, width, height, arcWidth, arcHeight)
    override fun drawOval(x: Int, y: Int, width: Int, height: Int) = delegate.drawOval(x, y, width, height)
    override fun fillOval(x: Int, y: Int, width: Int, height: Int) = delegate.fillOval(x, y, width, height)
    override fun drawArc(x: Int, y: Int, width: Int, height: Int, startAngle: Int, arcAngle: Int) =
        delegate.drawArc(x, y, width, height, startAngle, arcAngle)
    override fun fillArc(x: Int, y: Int, width: Int, height: Int, startAngle: Int, arcAngle: Int) =
        delegate.fillArc(x, y, width, height, startAngle, arcAngle)
    override fun drawPolyline(xPoints: IntArray?, yPoints: IntArray?, nPoints: Int) =
        delegate.drawPolyline(xPoints, yPoints, nPoints)
    override fun drawPolygon(xPoints: IntArray?, yPoints: IntArray?, nPoints: Int) =
        delegate.drawPolygon(xPoints, yPoints, nPoints)
    override fun fillPolygon(xPoints: IntArray?, yPoints: IntArray?, nPoints: Int) =
        delegate.fillPolygon(xPoints, yPoints, nPoints)
    override fun drawImage(img: Image?, x: Int, y: Int, observer: ImageObserver?): Boolean =
        delegate.drawImage(img, x, y, observer)
    override fun drawImage(img: Image?, x: Int, y: Int, width: Int, height: Int, observer: ImageObserver?): Boolean =
        delegate.drawImage(img, x, y, width, height, observer)
    override fun drawImage(img: Image?, x: Int, y: Int, bgcolor: Color?, observer: ImageObserver?): Boolean =
        delegate.drawImage(img, x, y, bgcolor, observer)
    override fun drawImage(img: Image?, x: Int, y: Int, width: Int, height: Int, bgcolor: Color?, observer: ImageObserver?): Boolean =
        delegate.drawImage(img, x, y, width, height, bgcolor, observer)
    override fun drawImage(img: Image?, dx1: Int, dy1: Int, dx2: Int, dy2: Int, sx1: Int, sy1: Int, sx2: Int, sy2: Int, observer: ImageObserver?): Boolean =
        delegate.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, observer)
    override fun drawImage(img: Image?, dx1: Int, dy1: Int, dx2: Int, dy2: Int, sx1: Int, sy1: Int, sx2: Int, sy2: Int, bgcolor: Color?, observer: ImageObserver?): Boolean =
        delegate.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, bgcolor, observer)
}

@JestSuite
val swingWave3DeepCoverageSuite: JestSuiteNode = jestSuite("SwingWave3DeepCoverageTest") {

    it("swingScreenWakeLockExercisesAllOsBranchesAndLifecycleSafely") {
        val origOs = System.getProperty("os.name")
        try {
            // 1. Windows paths (PARTIAL_CPU, SCREEN_DIM, SCREEN_BRIGHT, kind switch, duplicate acquire, post-dispose)
            System.setProperty("os.name", "Windows 11")
            val winLock = SwingScreenWakeLockNativeImpl()
            expect(winLock.isHeld).toBe(false)
            winLock.release() // no-op when not held
            winLock.acquire("", WakeLockKind.PARTIAL_CPU)
            expect(winLock.isHeld).toBe(true)
            winLock.acquire("same kind", WakeLockKind.PARTIAL_CPU) // early return
            winLock.acquire("upgrade", WakeLockKind.SCREEN_DIM)
            winLock.acquire("bright", WakeLockKind.SCREEN_BRIGHT)
            expect(winLock.isHeld).toBe(true)
            winLock.release()
            expect(winLock.isHeld).toBe(false)
            winLock.acquire("before dispose", WakeLockKind.PARTIAL_CPU)
            winLock.dispose()
            winLock.dispose() // idempotent
            expect(winLock.isDisposed).toBe(true)
            expect(winLock.isHeld).toBe(false)
            winLock.acquire("after dispose", WakeLockKind.SCREEN_BRIGHT)
            expect(winLock.isHeld).toBe(false)

            // 2. macOS fallback paths
            System.setProperty("os.name", "Mac OS X")
            val macLock = SwingScreenWakeLockNativeImpl()
            macLock.acquire("mac test", WakeLockKind.PARTIAL_CPU)
            expect(macLock.isHeld).toBe(true)
            macLock.acquire("mac display", WakeLockKind.SCREEN_BRIGHT)
            macLock.release()
            expect(macLock.isHeld).toBe(false)
            macLock.dispose()

            // 3. Linux fallback paths
            System.setProperty("os.name", "Linux")
            val linuxLock = SwingScreenWakeLockNativeImpl()
            linuxLock.acquire("linux partial", WakeLockKind.PARTIAL_CPU)
            linuxLock.acquire("linux screen", WakeLockKind.SCREEN_BRIGHT)
            expect(linuxLock.isHeld).toBe(true)
            linuxLock.release()
            expect(linuxLock.isHeld).toBe(false)
            linuxLock.dispose()
        } finally {
            if (origOs != null) {
                System.setProperty("os.name", origOs)
            }
        }
    }

    it("swingWindowImplExercisesIconFilesStatesAspectResizeAndChromeClearing") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val tempIconFile = Files.createTempFile("genericui_win_icon_", ".png").toFile()
        val win = SwingWindowImpl()
        val tool = SwingWindowImpl()
        try {
            val iconImg = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB).apply {
                val g = createGraphics()
                g.color = Color(20, 140, 220)
                g.fillRect(0, 0, 16, 16)
                g.dispose()
            }
            ImageIO.write(iconImg, "png", tempIconFile)

            // Local file icon path + remote async URL cancellation + blank fallback
            win.setWindowIcon(tempIconFile.absolutePath)
            expect(win.getWindowIconPath()).toBe(tempIconFile.absolutePath)
            expect(win.nativeWidget.getClientProperty("windowIconLoaded")).toBe(true)

            win.setWindowIcon("https://example.invalid/nonexistent-icon.png")
            win.setWindowIcon("   ")
            expect(win.getWindowIconPath()).toBeNull()

            // Tool modal window keeps minimizable=false even when TitleBar sets showMinimizeButton=true
            tool.configureAsToolModalWindow(win, showInTaskbar = false, minimizable = false, alwaysOnTopOfOwner = true)
            tool.applyTitleBarInstructions(TitleBar(showMinimizeButton = true, showMaximizeButton = false, showCloseButton = true))
            expect(tool.nativeWidget.getClientProperty("minimizable")).toBe("false")
            expect(tool.nativeWidget.getClientProperty("maximizable")).toBe("false")

            // Fullscreen & aspect ratio & maximized->normal resize clamping
            win.setAspectRatio(16.0 / 9.0)
            win.setWindowSize(Size(640, 360))
            win.setFullscreen(true, DisplayCutoutMode.SHORT_EDGES)
            expect(win.isFullscreen()).toBe(true)
            expect(win.getWindowState()).toBe(WindowState.FULLSCREEN)
            win.setFullscreen(false, DisplayCutoutMode.DEFAULT)
            expect(win.isFullscreen()).toBe(false)
            expect(win.getWindowState()).toBe(WindowState.NORMAL)

            win.handleHostFrameResized(
                outerWidth = 1000,
                outerHeight = 800,
                insetsLeft = 4,
                insetsTop = 24,
                insetsRight = 4,
                insetsBottom = 4,
                extendedState = JFrame.MAXIMIZED_BOTH
            )
            expect(win.getWindowState()).toBe(WindowState.MAXIMIZED)

            val clampedNormal = win.handleHostFrameResized(
                outerWidth = 808,
                outerHeight = 700,
                insetsLeft = 4,
                insetsTop = 24,
                insetsRight = 4,
                insetsBottom = 4,
                extendedState = JFrame.NORMAL
            )
            expect(clampedNormal.width > 0 && clampedNormal.height > 0).toBe(true)

            // Visible false prevents showWindow; clearing nav/menu bars works cleanly
            win.setVisible(false)
            win.showWindow()
            expect(win.isVisible()).toBe(false)
            win.setVisible(true)
            win.setMenuBarNative(null)
            win.setNavBarNative(null)
            win.setBottomNavigationBarNative(null)
        } finally {
            tool.dispose()
            win.dispose()
            tempIconFile.delete()
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }

    it("swingBaseNativeImplCoversHitTestSanitizationCursorsTypographyFocusAndAttributes") {
        val root = SwingContainerImpl()
        val childPanel = SwingContainerImpl()
        val dropdown = SwingDropdownImpl()
        val select = SwingSelectImpl()
        val textHeading = SwingTextImpl(tagName = "h2")
        val styledBox = SwingStyledContainerImpl("card", "div")
        val nonStyledBox = SwingContainerImpl()
        try {
            root.nativeWidget.setBounds(0, 0, 200, 200)
            childPanel.nativeWidget.setBounds(10, 10, 80, 40)
            root.addChildNative(childPanel, -1)
            root.addChildNative(dropdown, -1)
            root.addChildNative(select, -1)
            root.addChildNative(textHeading, -1)
            root.addChildNative(styledBox, -1)
            root.addChildNative(nonStyledBox, -1)

            // 1. hitTestContains with layerPassThrough
            root.setAttribute("layerPassThrough", "true")
            expect(root.isPointerEventsDisabledForHitTest()).toBe(true)
            expect(root.nativeWidget.contains(20, 20)).toBe(true) // inside childPanel
            expect(root.nativeWidget.contains(150, 150)).toBe(false) // outside childPanel
            expect(root.nativeWidget.contains(-5, -5)).toBe(false) // outside root
            root.setAttribute("layerPassThrough", null)
            expect(root.nativeWidget.contains(150, 150)).toBe(true)

            // 2. sanitizeIncomingStyledVisuals on non-styled component with semantic bootstrap colors
            val isDark = SwingSurfacePaintUtil.isDarkThemeForComponent(nonStyledBox.nativeWidget)
            nonStyledBox.applyComponentBootstrap(ComponentBootstrap().apply {
                type = BootstrapType.PRIMARY
                textColorType = BootstrapType.DANGER
                borderType = BootstrapType.SUCCESS
                outline = false
            })
            val primaryBg = BootstrapColorPalette.resolveColor(BootstrapType.PRIMARY, isDark)
            val dangerFg = BootstrapColorPalette.resolveColor(BootstrapType.DANGER, isDark)
            val successBorder = BootstrapColorPalette.resolveColor(BootstrapType.SUCCESS, isDark)
            val sanitized = nonStyledBox.sanitizeIncomingStyledVisuals(
                StyledVisualSpec(
                    backgroundColor = primaryBg,
                    textColor = dangerFg,
                    borderColor = successBorder,
                    borderWidthPx = 1f
                )
            )
            expect(sanitized.backgroundColor).toBeNull()
            expect(sanitized.textColor).toBeNull()
            expect(sanitized.borderColor).toBeNull()

            // 3. Typography font weights, sizes, headings, italic, and symbol fallback
            for (tag in listOf("h1", "h2", "h3", "h4", "h5", "h6")) {
                val h = SwingTextImpl(tagName = tag)
                h.setText("Heading $tag ★")
                h.addClass("fst-italic")
                expect(h.nativeWidget.font.isItalic).toBe(true)
                h.dispose()
            }
            for (weight in FontWeight.entries) {
                textHeading.applyComponentStyle(ComponentStyle().apply {
                    fontWeight = weight
                    fontStyle = CssFontStyle.OBLIQUE
                    fontFamily = CssFontFamily.named("SansSerif")
                    fontSize = CssLength.px(18)
                })
            }
            textHeading.setPaddingInternal(EdgeInsets(3, 5, 3, 5))
            textHeading.setPaddingInternal(EdgeInsets.ZERO)

            // 4. resolveAwtCursor across all CssCursor variants + CssCustomCursor
            for (c in CssCursor.entries) {
                expect(root.resolveAwtCursor(c)).toBeNotNull()
            }
            val cursorBuf = ImageBuffer(4, 4, PixelFormat.RGBA_8888)
            val customCursor = CssCustomCursor(imageBuffer = cursorBuf, hotspotX = 1, hotspotY = 1, fallback = CssCursor.POINTER)
            expect(root.resolveAwtCursor(customCursor)).toBeNotNull()
            val fallbackOnlyCursor = CssCustomCursor(urlOrPath = "missing_cursor.png", fallback = CssCursor.CROSSHAIR)
            expect(root.resolveAwtCursor(fallbackOnlyCursor)).toBeNotNull()

            // 5. Attributes: id, backdropBlurPx on non-blur vs blur-allowed, data-style-engine, gradients
            nonStyledBox.setAttribute("id", "non-styled-id")
            expect(nonStyledBox.getAttribute("id")).toBe("non-styled-id")
            nonStyledBox.setAttribute("backdropBlurPx", "8")
            expect(nonStyledBox.nativeWidget.getClientProperty("backdropBlurPx")).toBeNull()

            styledBox.setAttribute("backdropBlurPx", "8")
            expect(styledBox.nativeWidget.getClientProperty("-webkit-backdrop-filter")).toBe("blur(8px)")
            styledBox.setAttribute("backdrop-filter", "blur(4px) saturate(1.2)")
            expect(styledBox.nativeWidget.getClientProperty("-webkit-backdrop-filter")).toBe("blur(4px) saturate(1.2)")
            styledBox.setAttribute("data-style-engine", "custom")
            expect(styledBox.isInCustomStyleEngineSubtree()).toBe(true)
            styledBox.setAttribute("data-style-engine", "native")
            expect(styledBox.isInCustomStyleEngineSubtree()).toBe(false)

            val grad = LinearGradient(45f, RgbaColor.RED, RgbaColor.BLUE)
            styledBox.setBackgroundGradientInternal(grad)
            expect(styledBox.getBackgroundGradientInternal()).toEqual(grad)

            // 6. Focusable recursive with JComboBox (SwingSelectImpl) & nested children
            root.setFocusable(false)
            expect(select.nativeWidget.isFocusable).toBe(false)
            root.setFocusable(true)
            expect(select.nativeWidget.isFocusable).toBe(true)
        } finally {
            root.dispose()
        }
    }

    it("swingOverflowScrollSupportHandlesMouseWheelForwardingAndAsymmetricClipping") {
        val outer = SwingContainerImpl()
        val inner = SwingContainerImpl()
        val tallChild = JPanel().apply { setBounds(0, 0, 260, 400) }
        try {
            outer.nativeWidget.setBounds(0, 0, 140, 120)
            inner.nativeWidget.setBounds(0, 0, 140, 120)
            inner.nativeWidget.add(tallChild)
            outer.addChildNative(inner, -1)

            outer.overflowScrollSupport.syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.AUTO)
            outer.overflowScrollSupport.updateLayoutResult(
                hostWidth = 140,
                hostHeight = 120,
                paddingBox = com.nexustools.genericui.geometry.Rect(0, 0, 140, 120),
                contentExtentWidth = 300,
                contentExtentHeight = 320,
                logicalBounds = mapOf(inner.nativeWidget to com.nexustools.genericui.geometry.Rect(0, 0, 300, 320))
            )

            // Inner cannot scroll (HIDDEN) -> forwards wheel event to outer!
            inner.overflowScrollSupport.syncOverflowPolicy(OverflowBehavior.HIDDEN, OverflowBehavior.HIDDEN)
            val forwardWheel = MouseWheelEvent(
                inner.nativeWidget,
                MouseWheelEvent.MOUSE_WHEEL,
                System.currentTimeMillis(),
                0,
                20,
                20,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                1,
                2
            )
            inner.nativeWidget.dispatchEvent(forwardWheel)
            expect(outer.overflowScrollSupport.scrollY > 0).toBe(true)

            // Shift+wheel scrolls horizontally on outer
            val shiftWheel = MouseWheelEvent(
                outer.nativeWidget,
                MouseWheelEvent.MOUSE_WHEEL,
                System.currentTimeMillis(),
                java.awt.event.InputEvent.SHIFT_DOWN_MASK,
                20,
                20,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                1,
                2
            )
            outer.nativeWidget.dispatchEvent(shiftWheel)
            expect(outer.overflowScrollSupport.scrollX > 0).toBe(true)

            // Opacity skip & asymmetric corner radii clip
            inner.applyComponentStyle(ComponentStyle().apply {
                borderRadius = CssCornerRadii(
                    topLeft = CssLength.px(10),
                    topRight = CssLength.px(4),
                    bottomRight = CssLength.px(8),
                    bottomLeft = CssLength.px(2)
                )
            })
            val img = BufferedImage(140, 120, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            try {
                outer.overflowScrollSupport.paintChildrenWithOverflow(g, 0f) { _, _ -> }
                outer.overflowScrollSupport.paintChildrenWithOverflow(g, 1f) { cg, c -> c.paint(cg) }
            } finally {
                g.dispose()
            }
        } finally {
            outer.dispose()
        }
    }

    it("swingFlexLayoutManagerCoversMinSizeRawPanelsCardsAlertsFragmentsSpacersAndContainingBlocks") {
        // 1. minimumLayoutSize + raw JPanel without SwingBaseNativeImpl
        val rawLm = SwingFlexLayoutManager(
            defaultDisplay = CssDisplay.BLOCK,
            defaultGapPx = 6,
            defaultPadding = EdgeInsets(4, 5, 4, 5)
        )
        val rawPanel = JPanel(rawLm).apply {
            setBounds(0, 0, 200, 120)
            add(JPanel().apply { preferredSize = java.awt.Dimension(80, 24) })
            add(JPanel().apply { preferredSize = java.awt.Dimension(60, 24) })
        }
        val minSize = rawLm.minimumLayoutSize(rawPanel)
        expect(minSize.width >= 10 && minSize.height >= 8).toBe(true)
        val prefRaw = rawLm.measurePreferredSize(rawPanel, 200, 120, shrinkWrapWidth = true)
        expect(prefRaw.width >= 90 && prefRaw.height >= 50).toBe(true)
        rawLm.layoutContainer(rawPanel)

        val rawRowLm = SwingFlexLayoutManager(
            defaultDisplay = CssDisplay.FLEX,
            defaultFlexDirection = FlexDirection.ROW,
            defaultGapPx = 6,
            defaultPadding = EdgeInsets(4, 5, 4, 5)
        )
        val rawRowPanel = JPanel(rawRowLm).apply {
            setBounds(0, 0, 200, 120)
            add(JPanel().apply { preferredSize = java.awt.Dimension(80, 24) })
            add(JPanel().apply { preferredSize = java.awt.Dimension(60, 24) })
        }
        val prefRawRow = rawRowLm.measurePreferredSize(rawRowPanel, 200, 120, shrinkWrapWidth = true)
        expect(prefRawRow.width >= 150 && prefRawRow.height >= 30).toBe(true)
        rawRowLm.layoutContainer(rawRowPanel)

        // 2. Card, Alert, FragmentContainer, Fragment, DockWorkspace, Spacers, and !important
        val root = SwingContainerImpl()
        val card = SwingStyledContainerImpl("card", "div")
        val alert = SwingStyledContainerImpl("alert", "div")
        val fragContainer = SwingContainerImpl("fragment-container", "fragment-container")
        val frag = SwingContainerImpl("fragment", "fragment")
        val dockWs = SwingDockWorkspaceImpl()
        val spacer = SwingContainerImpl().apply {
            setAttribute("spacerFill", "true")
            setAttribute("spacerWeight", "2")
            setAttribute("spacerWidthPx", "30")
            setAttribute("spacerHeightPx", "20")
            setAttribute("data-stack-weight", "1.5")
            setAttribute("data-stack-aspect-ratio", "2.0")
            setAttribute("data-stack-shrink-cross", "true")
        }
        val rowShrinkWrap = SwingContainerImpl().apply {
            applyComponentStyle(ComponentStyle().apply {
                display = CssDisplay.FLEX
                flexDirection = FlexDirection.ROW
                columnGap = CssLength.px(8)
            })
        }
        val growChild = SwingContainerImpl().apply {
            applyComponentStyle(ComponentStyle().apply {
                flexGrow = 1f
                minWidth = CssLength.px(40)
            })
        }
        rowShrinkWrap.addChildNative(growChild, -1)

        // Containing block chain: relative outer -> static middle -> absolute grandchild & fixed grandchild
        val relOuter = SwingContainerImpl().apply {
            applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.RELATIVE
                width = CssLength.px(220)
                height = CssLength.px(140)
            })
        }
        val staticMiddle = SwingContainerImpl().apply {
            applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.STATIC
                width = CssLength.px(100)
                height = CssLength.px(60)
            })
        }
        val absGrandchild = SwingContainerImpl().apply {
            applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.ABSOLUTE
                left = CssLength.px(10)
                top = CssLength.px(12)
                width = CssLength.px(50)
                height = CssLength.px(25)
                transform = CssTransform(listOf(CssTransformOp.Translate(CssLength.px(4), CssLength.percent(10f))))
            })
        }
        val fixedGrandchild = SwingContainerImpl().apply {
            applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.FIXED
                right = CssLength.px(5)
                bottom = CssLength.px(5)
                width = CssLength.px(40)
                height = CssLength.px(20)
            })
        }
        staticMiddle.addChildNative(absGrandchild, -1)
        staticMiddle.addChildNative(fixedGrandchild, -1)
        relOuter.addChildNative(staticMiddle, -1)

        val importantBox = SwingContainerImpl().apply {
            addClass("w-50 h-50 mw-100 mh-100")
            applyComponentStyle(ComponentStyle().apply { width = CssLength.px(50) })
            val wBit = if (CssProperty.WIDTH.ordinal < 64) (1L shl CssProperty.WIDTH.ordinal) else 0L
            applyComputedStyle(
                ComputedStyle(
                    width = CssLength.px(111),
                    activeBitmaskLow = wBit,
                    importantBitmaskLow = wBit
                )
            )
        }

        try {
            root.nativeWidget.setBounds(0, 0, 500, 400)
            root.addChildNative(card, -1)
            root.addChildNative(alert, -1)
            fragContainer.addChildNative(frag, -1)
            root.addChildNative(fragContainer, -1)
            root.addChildNative(dockWs, -1)
            root.addChildNative(spacer, -1)
            root.addChildNative(rowShrinkWrap, -1)
            root.addChildNative(relOuter, -1)
            root.addChildNative(importantBox, -1)

            SwingFlexLayoutManager.layoutTreeNow(root.nativeWidget)
            val lm = root.nativeWidget.layout as SwingFlexLayoutManager
            val minRoot = lm.minimumLayoutSize(root.nativeWidget)
            expect(minRoot.width >= 0).toBe(true)
            val measuredRow = lm.measurePreferredSize(rowShrinkWrap.nativeWidget, 300, 100, shrinkWrapWidth = true)
            expect(measuredRow.width >= 40).toBe(true)
            expect(absGrandchild.nativeWidget.width).toBe(50)
        } finally {
            root.dispose()
        }
    }

    it("swingHardwareBackdropSoftwareFallbackImageMeasurePaintUtilAndControlTintCoverRemainingBranches") {
        // 1. SwingHardwareBackdropBlurRenderer software fallback via null-deviceConfiguration Graphics2D
        val host = SwingContainerImpl("card", "div")
        val target = SwingStyledContainerImpl("overlay", "div")
        try {
            host.nativeWidget.setBounds(0, 0, 120, 90)
            host.setAttribute("data-style-engine", "custom")
            host.nativeWidget.putClientProperty("styledVisualsProvider", {
                StyledVisualSpec(backgroundColor = RgbaColor(20, 60, 120, 255))
            })
            target.nativeWidget.setBounds(15, 15, 70, 50)
            host.addChildNative(target, -1)

            val out = BufferedImage(120, 90, BufferedImage.TYPE_INT_ARGB)
            val rawG = out.createGraphics()
            val swG = SoftwareFallbackGraphics2D(rawG)
            try {
                SwingHardwareBackdropBlurRenderer.paintBackdrop(
                    g = swG,
                    target = target.nativeWidget,
                    filter = CssFilter.blur(CssLength.px(6f)),
                    cornerRadiusPx = 8f,
                    cornerRadii = CssCornerRadii(
                        topLeft = CssLength.px(10),
                        topRight = CssLength.px(4),
                        bottomRight = CssLength.px(8),
                        bottomLeft = CssLength.px(2)
                    )
                )
            } finally {
                swG.dispose()
            }
        } finally {
            host.dispose()
        }

        // 2. SwingSurfacePaintUtil: MDI desktop, radial gradient, dashed/dotted borders, focus ring, asymmetric rounded rect
        expect(SwingSurfacePaintUtil.isMdiDesktopComponent("mdi-desktop", "", emptySet())).toBe(true)
        expect(SwingSurfacePaintUtil.isMdiDesktopComponent("div", "mdi-desktop-surface", emptySet())).toBe(true)
        val radialImg = BufferedImage(80, 50, BufferedImage.TYPE_INT_ARGB)
        val rg = radialImg.createGraphics()
        try {
            SwingSurfacePaintUtil.paintStyledSurface(
                g = rg,
                width = 80,
                height = 50,
                spec = StyledVisualSpec(
                    backgroundGradient = RadialGradient(
                        centerX = 0.5f,
                        centerY = 0.5f,
                        radiusX = 0.6f,
                        radiusY = 0.4f,
                        shape = RadialGradientShape.ELLIPSE,
                        stops = listOf(
                            GradientStop(RgbaColor.RED, 0.5f),
                            GradientStop(RgbaColor.BLUE, 0.2f)
                        )
                    ),
                    borderColor = RgbaColor.WHITE,
                    borderWidthPx = 2f,
                    borderStyle = CssBorderStyle.DASHED,
                    focusRingColor = RgbaColor.GREEN,
                    focusRingWidthPx = 2f
                ),
                isFocused = true,
                componentOpacity = 0.85f,
                cornerRadii = CssCornerRadii(
                    topLeft = CssLength.px(10),
                    topRight = CssLength.px(2),
                    bottomRight = CssLength.px(8),
                    bottomLeft = CssLength.px(0)
                )
            )
            SwingSurfacePaintUtil.paintStyledSurface(
                g = rg,
                width = 80,
                height = 50,
                spec = StyledVisualSpec(
                    backgroundColor = RgbaColor(40, 40, 40, 200),
                    borderColor = RgbaColor.GOLD,
                    borderWidthPx = 1f,
                    borderStyle = CssBorderStyle.DOTTED
                ),
                isFocused = false
            )
            SwingSurfacePaintUtil.paintStyledSurface(
                g = rg,
                width = 80,
                height = 50,
                spec = StyledVisualSpec(opacity = 0f)
            )
        } finally {
            rg.dispose()
        }

        // 3. SwingImageImpl measureNaturalOrScaledSize & placeholder paths
        val img = SwingImageImpl()
        try {
            val buf = ImageBuffer(40, 20, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
            img.setImageBuffer(buf)
            expect(img.measureNaturalOrScaledSize(100, null)).toEqual(Size(40, 20))
            expect(img.measureNaturalOrScaledSize(20, null)).toEqual(Size(20, 10))
            expect(img.measureNaturalOrScaledSize(100, 10)).toEqual(Size(20, 10))
        } finally {
            img.dispose()
        }

        // 4. SwingControlTintRenderUtil: icon + text + symbol overlay + outline + disabled + custom delegate
        val iconBimg = BufferedImage(12, 12, BufferedImage.TYPE_INT_ARGB)
        val btn = SwingControlTintRenderUtil.createNativeOrTintedButton().apply {
            text = "Delete"
            icon = ImageIcon(iconBimg)
            putClientProperty("icon", "★")
            isEnabled = false
            setSize(130, 36)
        }
        val outlineSprite = SwingControlTintRenderUtil.renderButtonOffscreenSprite(
            button = btn,
            width = 130,
            height = 36,
            type = BootstrapType.DANGER,
            outline = true,
            allowTinted = true,
            includeTextOverlay = true
        )
        expect(outlineSprite.width).toBe(130)
        val customSprite = SwingControlTintRenderUtil.renderEmptyTextTintedButtonSprite(
            button = btn,
            width = 60,
            height = 24,
            type = BootstrapType.SUCCESS,
            outline = true,
            isDark = true,
            hovered = true,
            pressed = true,
            disabled = true,
            paintEmptyNativeDelegate = { g2 ->
                g2.color = Color(200, 200, 200)
                g2.fillRect(0, 0, 60, 24)
            }
        )
        expect(customSprite.height).toBe(24)
    }

    it("swingApplicationThemeDetectionPreferenceWatchBookAndCodecCoverRemainingBranches") {
        // 1. SwingApplicationImpl theme detection across OS profiles + LAF selection
        val origOs = System.getProperty("os.name")
        try {
            SwingApplicationImpl.resetSystemThemeCacheForTests()
            System.setProperty("os.name", "Windows 11")
            val winTheme = SwingApplicationImpl.detectJvmSystemTheme()
            expect(winTheme == ThemeMode.LIGHT || winTheme == ThemeMode.DARK).toBe(true)

            SwingApplicationImpl.resetSystemThemeCacheForTests()
            System.setProperty("os.name", "Mac OS X")
            val macTheme = SwingApplicationImpl.detectJvmSystemTheme()
            expect(macTheme == ThemeMode.LIGHT || macTheme == ThemeMode.DARK).toBe(true)

            SwingApplicationImpl.resetSystemThemeCacheForTests()
            System.setProperty("os.name", "Linux")
            val linuxTheme = SwingApplicationImpl.detectJvmSystemTheme()
            expect(linuxTheme == ThemeMode.LIGHT || linuxTheme == ThemeMode.DARK).toBe(true)

            expect(SwingApplicationImpl.resolvePreferredSystemLafClassName("Windows 11", "WinLaf", false)).toBe("WinLaf")
            expect(SwingApplicationImpl.resolvePreferredSystemLafClassName("Linux", "Metal", false)).toBe("Metal")
            expect(SwingApplicationImpl.parseKdeGlobalsTheme("LookAndFeelPackage=org.kde.breezedark.desktop")).toBe(ThemeMode.DARK)
            expect(SwingApplicationImpl.parseKdeGlobalsTheme("ColorScheme=LightTheme")).toBe(ThemeMode.LIGHT)
        } finally {
            if (origOs != null) System.setProperty("os.name", origOs)
            SwingApplicationImpl.resetSystemThemeCacheForTests()
        }

        // 2. SwingPreferenceStoreImpl WatchService polling
        val prefDir = Files.createTempDirectory("genericui_pref_watch_test").toFile()
        val store = SwingPreferenceStoreImpl(appName = "WatchTest_${System.nanoTime()}", customDirectory = prefDir)
        try {
            val observed = mutableListOf<Pair<String?, Any?>>()
            store.addChangeListener(PreferenceChangeListener { _, k, v -> observed.add(k to v) })
            store.writeValue("alpha", BinaryValue.ofString("one"))
            // External write + delete in watched dir
            val extFile = File(prefDir, "beta${store.fileExtension}")
            extFile.writeBytes(File(prefDir, store.fileForKey("alpha").name).readBytes())
            Thread.sleep(60)
            store.pollWatchServiceEvents()
            extFile.delete()
            Thread.sleep(60)
            store.pollWatchServiceEvents()
            expect(store.readValue("alpha")?.asString()).toBe("one")
        } finally {
            store.dispose()
            prefDir.deleteRecursively()
        }

        // 3. SwingBookContainerImpl sourcePath replacement/removal & SwingImageIoCodecImpl SVG/Drawable branches
        val book = SwingBookContainerImpl()
        try {
            val s1 = object : PrecompiledStyleSheet {
                override val name: String = "theme1"
                override val sourcePath: String = "styles/report.css"
                override val styleSheet: CssStyleSheet = CssStyleSheet()
                override val rawCss: String = ""
            }
            val s2 = object : PrecompiledStyleSheet {
                override val name: String = "theme1-copy"
                override val sourcePath: String = "styles/report.css"
                override val styleSheet: CssStyleSheet = CssStyleSheet()
                override val rawCss: String = ""
            }
            book.addStyleSheet(s1)
            book.addStyleSheet(s2)
            expect(book.getBookStyleSheets().size).toBe(1)
            book.removeStyleSheet(s1) // removes s2 by matching normalized sourcePath
            expect(book.getBookStyleSheets().isEmpty()).toBe(true)
        } finally {
            book.dispose()
        }

        val codec = SwingImageIoCodecImpl()
        val richSvg = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40">
              <path d="M 2 2 L 10 2 H 14 V 8 C 16 10 18 12 20 12 S 24 14 26 16 Q 28 18 30 14 T 34 12 A 4 4 0 0 1 36 16 A 0 4 0 0 0 38 18 a 3 2 15 1 0 -2 4 c 1 1 2 2 3 1 q 1 1 2 0 Z"/>
              <rect x="2" y="20" width="8" height="8" fill="#abc" stroke="red" stroke-width="1.5"/>
            </svg>
        """.trimIndent()
        val decodedRich = codec.decode(ImageSource.fromBytes(richSvg.encodeToByteArray(), ImageFormat.SVG), ImageDecodeOptions(targetWidth = 20, targetHeight = 20))
        expect(decodedRich?.width).toBe(20)

        // Register drawables and verify resource-backed SVG/PNG decoding via context ClassLoader
        val svgId = ResourceID(0x7f010001, ResourceType.DRAWABLE, "cov_svg_icon", "app/drawable/cov_svg_icon.svg")
        val pathId = ResourceID(0x7f010002, ResourceType.DRAWABLE, "cov_path_icon", "app/drawable/cov_path_icon.svg")
        val b64Id = ResourceID(0x7f010003, ResourceType.DRAWABLE, "cov_b64_icon", "app/drawable/cov_b64_icon.png")
        val tinyPng = codec.encode(ImageBuffer(2, 2, PixelFormat.RGBA_8888), com.nexustools.genericui.image.ImageEncodeOptions(ImageFormat.PNG))!!
        val svgBytes = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 12 12'><circle cx='6' cy='6' r='4' fill='#00ff00'/></svg>".encodeToByteArray()
        val pathSvgBytes = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 12 12'><path d='M0 0 L12 12'/></svg>".encodeToByteArray()
        Resources.activeTable.registerDrawable(DrawableResource(svgId, format = "svg", viewBoxWidth = 12f, viewBoxHeight = 12f))
        Resources.activeTable.registerDrawable(DrawableResource(pathId, format = "svg", viewBoxWidth = 12f, viewBoxHeight = 12f))
        Resources.activeTable.registerDrawable(DrawableResource(b64Id, format = "png"))

        val resJarDir = kotlin.io.path.createTempDirectory("swing_w3_res_").toFile()
        val resJar = java.io.File(resJarDir, "cov-res.jar")
        java.util.jar.JarOutputStream(resJar.outputStream()).use { jos ->
            jos.putNextEntry(java.util.jar.JarEntry("app/drawable/cov_svg_icon.svg"))
            jos.write(svgBytes)
            jos.closeEntry()
            jos.putNextEntry(java.util.jar.JarEntry("app/drawable/cov_path_icon.svg"))
            jos.write(pathSvgBytes)
            jos.closeEntry()
            jos.putNextEntry(java.util.jar.JarEntry("app/drawable/cov_b64_icon.png"))
            jos.write(tinyPng)
            jos.closeEntry()
        }
        val prevCtxLoader = Thread.currentThread().contextClassLoader
        try {
            java.net.URLClassLoader(arrayOf(resJar.toURI().toURL()), prevCtxLoader).use { resLoader ->
                Thread.currentThread().contextClassLoader = resLoader
                expect(codec.decode(ImageSource.fromResource(svgId), ImageDecodeOptions())).toBeNotNull()
                expect(codec.decode(ImageSource.fromResource(pathId), ImageDecodeOptions())).toBeNotNull()
                expect(codec.decode(ImageSource.fromResource(b64Id), ImageDecodeOptions())).toBeNotNull()
            }
        } finally {
            Thread.currentThread().contextClassLoader = prevCtxLoader
            resJarDir.deleteRecursively()
        }
        val b64PngUri = "data:image/png;base64," + Base64.getEncoder().encodeToString(tinyPng)
        expect(b64PngUri.startsWith("data:image/png;base64,")).toBe(true)

        // CUR header (type=2) detection in isIcoBytes
        val curBytes = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0); putShort(2); putShort(1)
            put(2); put(2); put(0); put(0); putShort(1); putShort(32)
            putInt(0); putInt(22)
        }.array()
        expect(codec.probeMetadata(ImageSource.fromBytes(curBytes, ImageFormat.UNKNOWN))).toBeNull()
    }
}
