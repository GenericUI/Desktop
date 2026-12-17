@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledContainerNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun buildQuadrantTestPixels(w: Int, h: Int): IntArray {
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
        for (x in 0 until w) {
            pixels[y * w + x] = when {
                x < w / 2 && y < h / 2 -> 0xFFDD3322.toInt()
                x >= w / 2 && y < h / 2 -> 0xFF22AA44.toInt()
                x < w / 2 && y >= h / 2 -> 0xFF2266DD.toInt()
                else -> 0xFFF0D040.toInt()
            }
        }
    }
    return pixels
}

@JestSuite
val windowsBackdropFilterAndScreenshotSuite: JestSuiteNode = jestSuite("WindowsBackdropFilterAndScreenshotTest") {

    it("allTenCssFilterOperationsProduceDistinctValidArgbOutput") {

        val w = 64
        val h = 64
        val baseline = buildQuadrantTestPixels(w, h)

        val standaloneFilters = listOf(
            "blur" to CssFilter(blur = CssLength.px(6f)),
            "brightness" to CssFilter(brightness = 1.6f),
            "contrast" to CssFilter(contrast = 1.8f),
            "grayscale" to CssFilter(grayscale = 1f),
            "hueRotate" to CssFilter(hueRotate = CssLength.deg(90f)),
            "invert" to CssFilter(invert = 1f),
            "saturate" to CssFilter(saturate = 2.2f),
            "sepia" to CssFilter(sepia = 1f),
            "dropShadow" to CssFilter(
                dropShadow = CssShadow.px(
                    offsetX = 4f,
                    offsetY = 4f,
                    blurRadius = 6f,
                    color = RgbaColor(0, 0, 0, 180)
                )
            )
        )

        for ((name, filter) in standaloneFilters) {
            val copy = baseline.copyOf()
            Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
                filter = filter,
                argbPixels = copy,
                bufferWidth = w,
                bufferHeight = h,
                regionX = 8,
                regionY = 8,
                regionWidth = 48,
                regionHeight = 48,
                cornerRadiusPx = 6f,
                opacity = 1f
            )
            val changed = (0 until w * h).any { copy[it] != baseline[it] }
            expect(changed).toBe(true)
            expect(copy[0]).toEqual(baseline[0])
        }

        // Straight-ARGB backdrop opacity blends the filtered backdrop over the opaque backing buffer
        // without punching transparent alpha holes into opaque surfaces.
        val opacityOnlyCopy = baseline.copyOf()
        Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
            filter = CssFilter(opacity = 0.5f),
            argbPixels = opacityOnlyCopy,
            bufferWidth = w,
            bufferHeight = h,
            regionX = 8,
            regionY = 8,
            regionWidth = 48,
            regionHeight = 48,
            cornerRadiusPx = 6f,
            opacity = 1f
        )
        expect((opacityOnlyCopy[16 * w + 16] ushr 24) and 0xFF).toEqual(0xFF)
        expect(opacityOnlyCopy[0]).toEqual(baseline[0])

        val fullBrightCopy = baseline.copyOf()
        Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
            filter = CssFilter(brightness = 1.6f),
            argbPixels = fullBrightCopy,
            bufferWidth = w,
            bufferHeight = h,
            regionX = 8,
            regionY = 8,
            regionWidth = 48,
            regionHeight = 48,
            cornerRadiusPx = 6f,
            opacity = 1f
        )
        val halfOpacityBrightCopy = baseline.copyOf()
        Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
            filter = CssFilter(brightness = 1.6f, opacity = 0.5f),
            argbPixels = halfOpacityBrightCopy,
            bufferWidth = w,
            bufferHeight = h,
            regionX = 8,
            regionY = 8,
            regionWidth = 48,
            regionHeight = 48,
            cornerRadiusPx = 6f,
            opacity = 1f
        )
        expect((0 until w * h).any { halfOpacityBrightCopy[it] != baseline[it] }).toBe(true)
        expect((0 until w * h).any { halfOpacityBrightCopy[it] != fullBrightCopy[it] }).toBe(true)
        expect(halfOpacityBrightCopy[0]).toEqual(baseline[0])

    }


    it("printWindowCapturesStyledRetainedChildHwndsWithBackdropFilter") {

        val prevVisual = Win32NativeWindowHost.visualTestMode
        Win32NativeWindowHost.visualTestMode = true
        val win = WindowsWindowNativeImpl()
        val root = WindowsContainerNativeImpl()
        val backdropCard = WindowsStyledContainerNativeImpl()
        val frostedHud = WindowsStyledContainerNativeImpl()
        try {
            val cardStyle = ComponentStyle().apply {
                backgroundColor = RgbaColor(210, 48, 48, 255)
            }
            backdropCard.applyComponentStyle(cardStyle)

            val hudStyle = ComponentStyle().apply {
                backgroundColor = RgbaColor(255, 255, 255, 165)
                borderColor = RgbaColor(255, 255, 255, 220)
                backdropFilter = CssFilter(blur = CssLength.px(10f), brightness = 1.15f)
            }
            frostedHud.applyComponentStyle(hudStyle)

            root.addChildNative(backdropCard)
            root.addChildNative(frostedHud)
            win.addChildNative(root)

            win.setWindowSize(Size(320, 240))
            root.setBounds(Rect(0, 0, 320, 240))
            backdropCard.setBounds(Rect(20, 20, 280, 200))
            frostedHud.setBounds(Rect(48, 48, 224, 144))

            val capture = Win32NativeWindowHost.captureWindowScreenshot(win, 320, 240)
            expect(capture).toBeNotNull(); if (capture == null) throw AssertionError("Expected capture to be non-null")
            expect(capture.width).toEqual(320)
            expect(capture.height).toEqual(240)
            expect(capture.bytes.size).toEqual(320 * 240 * 4)

            val uniqueRgba = HashSet<Int>()
            for (i in 0 until capture.bytes.size step 4) {
                val packed = ((capture.bytes[i].toInt() and 0xFF) shl 24) or
                    ((capture.bytes[i + 1].toInt() and 0xFF) shl 16) or
                    ((capture.bytes[i + 2].toInt() and 0xFF) shl 8) or
                    (capture.bytes[i + 3].toInt() and 0xFF)
                uniqueRgba.add(packed)
                if (uniqueRgba.size >= 8) break
            }
            expect(uniqueRgba.size).not.toEqual(1)
        } finally {
            Win32NativeWindowHost.closeAllVisualWindows()
            Win32NativeWindowHost.visualTestMode = prevVisual
        }

    }
}
