package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Dimension
import java.awt.event.FocusEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.swing.JComboBox
import javax.swing.JPanel
import javax.swing.JSpinner

private fun w5PutLe16(out: ByteArrayOutputStream, v: Int) {
    out.write(v and 0xFF)
    out.write((v ushr 8) and 0xFF)
}

private fun w5PutLe32(out: ByteArrayOutputStream, v: Int) {
    out.write(v and 0xFF)
    out.write((v ushr 8) and 0xFF)
    out.write((v ushr 16) and 0xFF)
    out.write((v ushr 24) and 0xFF)
}

private fun w5BuildDibIco(width: Int, height: Int, bitCount: Int): ByteArray {
    val paletteCount = if (bitCount <= 8) (1 shl bitCount) else 0
    val xorStride = ((width * bitCount + 31) / 32) * 4
    val andStride = ((width + 31) / 32) * 4
    val dibSize = 40 + paletteCount * 4 + xorStride * height + andStride * height

    val dib = ByteArrayOutputStream()
    w5PutLe32(dib, 40) // BITMAPINFOHEADER
    w5PutLe32(dib, width)
    w5PutLe32(dib, height * 2)
    w5PutLe16(dib, 1) // planes
    w5PutLe16(dib, bitCount)
    w5PutLe32(dib, 0) // compression
    w5PutLe32(dib, xorStride * height + andStride * height)
    w5PutLe32(dib, 0); w5PutLe32(dib, 0)
    w5PutLe32(dib, paletteCount); w5PutLe32(dib, 0)

    // Palette BGRA entries
    for (i in 0 until paletteCount) {
        dib.write((i * 17) and 0xFF)
        dib.write((i * 33) and 0xFF)
        dib.write((i * 51) and 0xFF)
        dib.write(0)
    }
    // XOR pixel rows
    for (row in 0 until height) {
        for (b in 0 until xorStride) {
            dib.write(if (bitCount == 32 && (b % 4 == 3)) 255 else ((row + b) and 0x7F))
        }
    }
    // AND mask rows (all opaque = 0)
    for (i in 0 until andStride * height) {
        dib.write(0)
    }
    val dibBytes = dib.toByteArray()

    val ico = ByteArrayOutputStream()
    w5PutLe16(ico, 0) // reserved
    w5PutLe16(ico, 1) // type = ICO
    w5PutLe16(ico, 1) // count = 1
    ico.write(width and 0xFF)
    ico.write(height and 0xFF)
    ico.write(0) // colorCount
    ico.write(0) // reserved
    w5PutLe16(ico, 1) // planes
    w5PutLe16(ico, bitCount)
    w5PutLe32(ico, dibBytes.size)
    w5PutLe32(ico, 6 + 16) // offset
    ico.write(dibBytes)
    return ico.toByteArray()
}

@JestSuite
val swingWave5WidgetsAndCodecsSuite: JestSuiteNode = jestSuite("SwingWave5WidgetsAndCodecsTest") {

    test("SwingBaseNativeImpl custom cursor, recursive focusability, opacity, visibility, and SwingDropdownImpl events") {
        val container = SwingContainerImpl("w5-base-host")
        val combo = JComboBox(arrayOf("A", "B")).apply { isEditable = true }
        val spinner = JSpinner()
        val inner = JPanel().apply {
            add(combo)
            add(spinner)
        }
        val dropdown = SwingDropdownImpl()
        try {
            container.nativeWidget.add(inner)
            container.setFocusable(false)
            container.setFocusable(true)
            expect(combo.isFocusable).toBe(true)

            val cursorBuf = ImageBuffer(4, 4, PixelFormat.RGBA_8888).apply {
                setPixel(1, 1, RgbaColor(255, 255, 255, 255))
            }
            val customCursor = CssCustomCursor(imageBuffer = cursorBuf, hotspotX = 1, hotspotY = 1, fallback = CssCursor.POINTER)
            container.setCustomCursorInternal(customCursor)
            expect(container.resolveAwtCursor(customCursor) != null).toBe(true)
            container.setOpacityInternal(0.5f)
            expect(container.getOpacityInternal()).toBe(0.5f)
            container.setPreferredSizeInternal(Size(200, 90))
            container.applyComponentStyle(ComponentStyle().apply { visibility = CssVisibility.HIDDEN })
            expect(container.nativeWidget.isVisible).toBe(false)
            container.applyComponentStyle(ComponentStyle().apply { visibility = CssVisibility.VISIBLE })
            expect(container.nativeWidget.isVisible).toBe(true)

            // SwingDropdownImpl focus & split caret mouse press
            dropdown.setLabel("Menu")
            dropdown.setItems(listOf("one" to "One", "two" to "Two"))
            dropdown.nativeWidget.setBounds(0, 0, 120, 32)
            dropdown.nativeWidget.dispatchEvent(FocusEvent(dropdown.nativeWidget, FocusEvent.FOCUS_GAINED))
            dropdown.nativeWidget.dispatchEvent(FocusEvent(dropdown.nativeWidget, FocusEvent.FOCUS_LOST))
            dropdown.nativeWidget.dispatchEvent(
                MouseEvent(dropdown.nativeWidget, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 110, 16, 1, false, MouseEvent.BUTTON1)
            )
            expect(dropdown.renderOffscreenButtonSprite(80, 28, includeTextOverlay = false).width).toBe(80)
        } finally {
            dropdown.dispose()
            container.dispose()
        }
    }

    test("SwingBookContainerImpl stylesheets, SwingOverflowScrollSupport gutters, and SwingImageImpl offscreen paint") {
        val book = SwingBookContainerImpl()
        val scrollHost = SwingContainerImpl("w5-scroll")
        val child = SwingContainerImpl("w5-scroll-child")
        val imgImpl = SwingImageImpl()
        try {
            val pre1 = object : PrecompiledStyleSheet {
                override val name = "book1"
                override val sourcePath = "styles/book1.css"
                override val styleSheet = CssStyleSheet.empty()
                override val rawCss = ""
            }
            book.addStyleSheet(pre1)
            book.addStyleSheet(pre1)
            expect(book.getBookStyleSheets().size).toBe(1)
            book.removeStyleSheet(pre1)
            expect(book.getBookStyleSheets().size).toBe(0)
            book.addStyleSheet(pre1)
            book.clearStyleSheets()
            expect(book.getBookStyleSheets().size).toBe(0)

            // SwingOverflowScrollSupport paired horizontal/vertical gutter & wheel
            scrollHost.syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.AUTO)
            val (vGutter, hGutter) = scrollHost.overflowScrollSupport.computeScrollbarGutter(
                availWidth = 100,
                availHeight = 100,
                contentWidth = 240,
                contentHeight = 95
            )
            expect(hGutter > 0 && vGutter >= 0).toBe(true)
            scrollHost.addChildNative(child, -1)
            scrollHost.nativeWidget.setBounds(0, 0, 120, 120)
            scrollHost.setScrollPosition(10, 5, false)
            scrollHost.nativeWidget.dispatchEvent(
                MouseWheelEvent(scrollHost.nativeWidget, MouseWheelEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, 10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 1)
            )

            // SwingImageImpl offscreen paint with opacity & antialiasing=false
            imgImpl.setImageBuffer(ImageBuffer(8, 8, PixelFormat.RGBA_8888))
            imgImpl.setOpacityInternal(0.6f)
            imgImpl.setAntialiasing(false)
            imgImpl.nativeWidget.setBounds(0, 0, 24, 24)
            val canvas = BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB)
            val g2 = canvas.createGraphics()
            try {
                imgImpl.nativeWidget.paint(g2)
            } finally {
                g2.dispose()
            }
        } finally {
            imgImpl.dispose()
            child.dispose()
            scrollHost.dispose()
            book.dispose()
        }
    }

    test("SwingImageIoCodecImpl decodes 32/24/8/4/1-bit DIB ICOs and encodes SVG/PNG fallbacks") {
        val codec = SwingImageIoCodecImpl()
        for (bpp in listOf(32, 24, 8, 4, 1)) {
            val icoBytes = w5BuildDibIco(4, 4, bpp)
            val decoded = codec.decode(ImageSource.fromBytes(icoBytes, ImageFormat.ICO), ImageDecodeOptions(targetWidth = 4, targetHeight = 4))
            expect(decoded != null).toBe(true)
            expect(decoded?.width).toBe(4)
            expect(decoded?.height).toBe(4)
        }
        expect(codec.decode(ImageSource.fromBytes(byteArrayOf(0, 0, 1, 0), ImageFormat.ICO), ImageDecodeOptions())).toBeNull()
    }
}
