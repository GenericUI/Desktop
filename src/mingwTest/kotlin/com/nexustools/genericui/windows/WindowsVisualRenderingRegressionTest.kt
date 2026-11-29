@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.system.DesktopConfigDirectoryHelper
import com.nexustools.genericui.desktop.system.resolveNativeExecutableDirectory
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsContextMenuNativeImpl
import com.nexustools.genericui.windows.impl.WindowsImageNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledComponentNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTabContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTabNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTextNativeImpl
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import platform.windows.BITMAP
import platform.windows.DeleteObject
import platform.windows.FW_BOLD
import platform.windows.FW_NORMAL
import platform.windows.GetBitmapBits
import platform.windows.GWL_STYLE
import platform.windows.GetIconInfo
import platform.windows.GetObjectW
import platform.windows.GetWindowLongPtrW
import platform.windows.GetWindowRect
import platform.windows.HFONT
import platform.windows.HFONT__
import platform.windows.HICON
import platform.windows.HICON__
import platform.windows.HWND
import platform.windows.ICONINFO
import platform.windows.ICON_BIG
import platform.windows.ICON_SMALL
import platform.windows.IDI_APPLICATION
import platform.windows.IsWindow
import platform.windows.LOGFONTW
import platform.windows.LoadIconW
import platform.windows.POINT
import platform.windows.RECT
import platform.windows.SS_CENTER
import platform.windows.SS_LEFT
import platform.windows.SS_RIGHT
import platform.windows.SS_TYPEMASK
import platform.windows.ScreenToClient
import platform.windows.SendMessageW
import platform.windows.TPM_LEFTALIGN
import platform.windows.TPM_RIGHTALIGN
import platform.windows.TPM_TOPALIGN
import platform.windows.WM_GETFONT
import platform.windows.WM_GETICON
import platform.windows.WM_LBUTTONDOWN
import platform.windows.WM_LBUTTONUP
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect

/**
 * End-to-end Win32 visual & native-property regression suite verifying:
 * - Bug 1: `ThemeMode.SYSTEM` strips Bootstrap colors on `StyledContainer`/`StyledComponent`
 *   while preserving non-color properties (`borderRadius`, `padding`, explicit CSS borders) and
 *   keeping Bootstrap-specific semantic surfaces (`Card`, `Badge`) enabled.
 * - Bug 2: `Heading(level = 1..6)` resolves distinct semantic `HFONT` heights/weights and
 *   intrinsic measurement reflects semantic heading metrics before/after mount.
 * - Bug 3: `Text` / `Heading` alignment propagates to Win32 `"Static"` `SS_CENTER` / `SS_RIGHT` / `SS_LEFT`
 *   styles dynamically and shifts rendered glyph pixels.
 * - Bug 4: Executable-directory relative assets, `Window.setWindowIcon`, owned `HICON` lifecycle,
 *   and `ImageView` synchronous/local & `data:` decoding work end-to-end.
 */

private fun runWithDeadline(timeoutSeconds: Int = 15, block: () -> Unit) {
    val deadline = TimeSource.Monotonic.markNow() + timeoutSeconds.seconds
    runBlocking {
        withTimeout(timeoutSeconds.seconds) {
            block()
        }
    }
    expect(deadline.hasPassedNow()).toBe(false)
}
private inline fun withVisualWindowHost(block: (WindowsNativeFactory) -> Unit) {
    val prevFactory = GenericUI.activeFactory
    val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
    val prevVisualTest = Win32NativeWindowHost.visualTestMode
    WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
    Win32NativeWindowHost.visualTestMode = true
    try {
        val factory = WindowsNativeFactory()
        GenericUI.initialize(factory)
        block(factory)
    } finally {
        Win32NativeWindowHost.closeAllVisualWindows()
        Win32NativeWindowHost.visualTestMode = prevVisualTest
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        prevFactory?.let { GenericUI.initialize(it) }
    }
}
private fun mapHwndToHostClientRect(childHwnd: HWND, hostHwnd: HWND): IntArray = memScoped {
    val r = alloc<RECT>()
    expect(GetWindowRect(childHwnd, r.ptr) != 0).toBe(true)
    val tl = alloc<POINT>().apply { x = r.left; y = r.top }
    val br = alloc<POINT>().apply { x = r.right; y = r.bottom }
    ScreenToClient(hostHwnd, tl.ptr)
    ScreenToClient(hostHwnd, br.ptr)
    intArrayOf(tl.x, tl.y, br.x, br.y)
}
private fun joinWinPath(dir: String, fileName: String): String =
    if (dir.endsWith('\\') || dir.endsWith('/')) "$dir$fileName" else "$dir\\$fileName"
private fun buildValid32BitIcoBytes(size: Int, r: Int, g: Int, b: Int): ByteArray {
    val xorBytesSize = size * size * 4
    val andStride = ((size + 31) / 32) * 4
    val andBytesSize = andStride * size
    val bmpDataSize = 40 + xorBytesSize + andBytesSize
    val totalSize = 22 + bmpDataSize
    val out = ByteArray(totalSize)

    fun writeU16(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    fun writeI32(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
        out[off + 2] = ((v ushr 16) and 0xFF).toByte()
        out[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    // ICONDIR
    writeU16(0, 0)
    writeU16(2, 1) // ICON
    writeU16(4, 1) // 1 image
    // ICONDIRENTRY
    out[6] = size.toByte()
    out[7] = size.toByte()
    out[8] = 0
    out[9] = 0
    writeU16(10, 1) // wPlanes
    writeU16(12, 32) // wBitCount
    writeI32(14, bmpDataSize)
    writeI32(18, 22)
    // BITMAPINFOHEADER
    writeI32(22, 40)
    writeI32(26, size)
    writeI32(30, size * 2) // doubled height (XOR + AND)
    writeU16(34, 1)
    writeU16(36, 32)
    writeI32(38, 0) // BI_RGB
    writeI32(42, xorBytesSize)
    // XOR BGRA pixels
    var p = 62
    repeat(size * size) {
        out[p++] = b.toByte()
        out[p++] = g.toByte()
        out[p++] = r.toByte()
        out[p++] = 0xFF.toByte()
    }
    return out
}
private fun buildSolidPngBytes(width: Int, height: Int, r: Int, g: Int, b: Int): ByteArray {
    val pixels = ByteArray(width * height * 4)
    for (i in 0 until width * height) {
        val off = i * 4
        pixels[off] = r.toByte()
        pixels[off + 1] = g.toByte()
        pixels[off + 2] = b.toByte()
        pixels[off + 3] = 0xFF.toByte()
    }
    val buf = ImageBuffer(width = width, height = height, bytes = pixels)
    return (WindowsWicImageCodecNativeImpl().encode(buf, ImageEncodeOptions(format = ImageFormat.PNG))).also { expect(it).toBeNotNull() }!!
}
private fun readFontMetrics(hFont: HFONT): Pair<Int, Int> = memScoped {
    val lf = alloc<LOGFONTW>()
    val copied = GetObjectW(hFont, sizeOf<LOGFONTW>().toInt(), lf.ptr)
    expect(copied > 0).toBe(true)
    abs(lf.lfHeight) to lf.lfWeight
}
private fun assertColorIconValid(hIcon: HICON?, label: String) {
    val icon = (hIcon).also { expect(it).toBeNotNull() }!!
    memScoped {
        val info = alloc<ICONINFO>()
        expect(GetIconInfo(icon, info.ptr) != 0).toBe(true)
        try {
            val colorBmp = (info.hbmColor).also { expect(it).toBeNotNull() }!!
            val bm = alloc<BITMAP>()
            expect(GetObjectW(colorBmp, sizeOf<BITMAP>().toInt(), bm.ptr) > 0).toBe(true)
            expect(bm.bmWidth > 0 && bm.bmHeight > 0).toBe(true)
        } finally {
            info.hbmColor?.let { DeleteObject(it) }
            info.hbmMask?.let { DeleteObject(it) }
        }
    }
}

@JestSuite
val windowsVisualRenderingRegressionSuite: JestSuiteNode = jestSuite("WindowsVisualRenderingRegressionTest") {

    it("styledContainerStripsBootstrapColorsInSystemModePreservesCssBorderAndCardAllowsSemanticBorder") {
        runWithDeadline {
                    withVisualWindowHost { factory ->
                        val backdrop = StyledContainer().apply {
                            style.backgroundColor = RgbaColor(246, 247, 250, 255)
                            style.padding = CssEdgeLengths.all(CssLength.px(16))
                        }
                        val styledBox = StyledContainer().apply {
                            bootstrap.type = BootstrapType.DANGER
                            bootstrap.borderRadius = BorderRadiusStyle.LARGE
                            bootstrap.padding = SpacingScale.THREE
                        }
                        val styledLeaf = StyledComponent().apply {
                            bootstrap.type = BootstrapType.WARNING
                            bootstrap.borderRadius = BorderRadiusStyle.LARGE
                        }
                        val primaryCard = Card(title = "Card Title", type = BootstrapType.PRIMARY)
                        val badgeStyledContainer = WindowsStyledContainerNativeImpl(
                            classPrefix = "card",
                            tagName = "genericui:card"
                        )
                        val badgeStyledLeaf = WindowsStyledComponentNativeImpl(
                            classPrefix = "badge",
                            tagName = "badge"
                        )
                        val root = VStack(gapPx = 12).apply {
                            addChild(styledBox)
                            addChild(styledLeaf)
                            addChild(primaryCard)
                        }
                        backdrop.addChild(root)

                        val window = Window(title = "Bug1 Aesthetic Policy Test", initialSize = Size(320, 260))
                        window.setContent(backdrop)
                        window.show(factory)

                        val boxImplBefore = styledBox.ensureNativeImpl() as WindowsStyledContainerNativeImpl
                        expect(boxImplBefore.acceptsBootstrapSemanticColors()).toBe(false)
                        val preBorderVisuals = boxImplBefore.getStyledVisuals()
                        expect(preBorderVisuals.backgroundColor).toBeNull()
                        expect(preBorderVisuals.borderColor).toBeNull()
                        expect(preBorderVisuals.borderRadiusPx).toEqual(8f)
                        expect(preBorderVisuals.padding?.top).toEqual(16)

                        val leafImpl = styledLeaf.ensureNativeImpl() as WindowsStyledComponentNativeImpl
                        expect(leafImpl.acceptsBootstrapSemanticColors()).toBe(false)
                        expect(leafImpl.getStyledVisuals().backgroundColor).toBeNull()
                        expect(leafImpl.getStyledVisuals().borderRadiusPx).toEqual(8f)

                        expect(badgeStyledContainer.acceptsBootstrapSemanticColors()).toBe(true)
                        expect(badgeStyledLeaf.acceptsBootstrapSemanticColors()).toBe(true)
                        badgeStyledContainer.dispose()
                        badgeStyledLeaf.dispose()

                        // Apply explicit CSS border on StyledContainer while BootstrapType.DANGER stays set
                        styledBox.style.apply {
                            borderWidth = CssEdgeLengths.all(CssLength.px(3f))
                            borderColor = RgbaColor(20, 120, 220, 255)
                            borderRadius = CssCornerRadii.px(8f)
                            width = CssLength.px(180f)
                            height = CssLength.px(90f)
                        }

                        Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                        val postBorderVisuals = boxImplBefore.getStyledVisuals()
                        expect(postBorderVisuals.borderColor).toEqual(RgbaColor(20, 120, 220, 255))
                        expect(postBorderVisuals.borderWidthPx).toEqual(3f)
                        expect(postBorderVisuals.borderRadiusPx).toEqual(8f)
                        expect(postBorderVisuals.backgroundColor).toBeNull()

                        val cardImpl = primaryCard.ensureNativeImpl() as WindowsContainerNativeImpl
                        val cardSurface = cardImpl.resolveSemanticSurfaceSpec(darkTheme = Win32NativeWindowHost.isEffectivelyDarkTheme())
                        expect(cardSurface).toBeNotNull(); if (cardSurface == null) throw AssertionError("Expected cardSurface to be non-null")
                        expect(cardSurface.borderColor).toBeNotNull()
                        expect((cardSurface.borderWidthPx ?: 0f) >= 1f).toBe(true)

                        val hostHwnd = (Win32NativeWindowHost.resolveHwndForWindow(window.ensureNativeImpl() as WindowsWindowNativeImpl)).also { expect(it).toBeNotNull() }!!
                        val boxHwnd = (boxImplBefore.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                        val boxRect = mapHwndToHostClientRect(boxHwnd, hostHwnd)
                        val shot = (Win32NativeWindowHost.captureWindowScreenshot(window.ensureNativeImpl() as WindowsWindowNativeImpl, 320, 260)).also { expect(it).toBeNotNull() }!!

                        val midX = ((boxRect[0] + boxRect[2]) / 2).coerceIn(1, shot.width - 2)
                        val midY = ((boxRect[1] + boxRect[3]) / 2).coerceIn(1, shot.height - 2)
                        val centerPx = (midY * shot.width + midX) * 4
                        val cR = shot.bytes[centerPx].toInt() and 0xFF
                        val cG = shot.bytes[centerPx + 1].toInt() and 0xFF
                        val cB = shot.bytes[centerPx + 2].toInt() and 0xFF
                        expect(cR > cG + 60 && cR > cB + 60).toBe(false)

                        var blueBorderHits = 0
                        for (dy in 0..5) {
                            val sy = (boxRect[1] + dy).coerceIn(0, shot.height - 1)
                            val off = (sy * shot.width + midX) * 4
                            val pr = shot.bytes[off].toInt() and 0xFF
                            val pg = shot.bytes[off + 1].toInt() and 0xFF
                            val pb = shot.bytes[off + 2].toInt() and 0xFF
                            if (pb > pr + 60 && pb > pg + 20) {
                                blueBorderHits++
                            }
                        }
                        expect(blueBorderHits > 0).toBe(true)
                    }
                }
    }


    it("headingsResolveDistinctH1ToH6Win32FontsAndIntrinsicMetrics") {
        runWithDeadline {
                withVisualWindowHost { factory ->
                    val h1 = Heading("Sample Title", level = 1)
                    val h2 = Heading("Sample Title", level = 2)
                    val h3 = Heading("Sample Title", level = 3)
                    val h4 = Heading("Sample Title", level = 4)
                    val h5 = Heading("Sample Title", level = 5)
                    val h6 = Heading("Sample Title", level = 6)
                    val body = Text("Sample Title")

                    val headings = listOf(h1, h2, h3, h4, h5, h6)
                    val root = VStack(gapPx = 4).apply {
                        headings.forEach { addChild(it) }
                        addChild(body)
                    }

                    val window = Window(title = "Bug2 Heading Typography", initialSize = Size(480, 420))
                    window.setContent(root)
                    window.show(factory)

                    // Verify intrinsic sizing uses resolveUiFontForImpl before full visual layout pump
                    val h1PreSize = (h1.ensureNativeImpl() as WindowsTextNativeImpl)
                        .measureIntrinsicSize(null, null)
                    val bodyPreSize = (body.ensureNativeImpl() as WindowsTextNativeImpl)
                        .measureIntrinsicSize(null, null)
                    expect(h1PreSize.height > bodyPreSize.height && h1PreSize.width > bodyPreSize.width).toBe(true)

                    Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                    val heights = mutableListOf<Int>()
                    val expectedPx = listOf(32, 26, 22, 18, 16, 14)
                    for ((idx, heading) in headings.withIndex()) {
                        val impl = heading.ensureNativeImpl() as WindowsTextNativeImpl
                        val hwnd = (impl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                        val fontPtr = SendMessageW(hwnd, WM_GETFONT.toUInt(), 0uL, 0L)
                        expect(fontPtr != 0L).toBe(true)
                        val hFont = (fontPtr.toCPointer<HFONT__>()).also { expect(it).toBeNotNull() }!!
                        val (heightPx, weight) = readFontMetrics(hFont)
                        expect(heightPx).toEqual(expectedPx[idx])
                        expect(weight).toEqual(FW_BOLD)
                        heights.add(heightPx)
                    }
                    for (i in 0 until heights.lastIndex) {
                        expect(heights[i] > heights[i + 1]).toBe(true)
                    }

                    val bodyImpl = body.ensureNativeImpl() as WindowsTextNativeImpl
                    val bodyHwnd = (bodyImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                    val bodyFontPtr = SendMessageW(bodyHwnd, WM_GETFONT.toUInt(), 0uL, 0L)
                    expect(bodyFontPtr != 0L).toBe(true)
                    val (bodyHeightPx, bodyWeight) = readFontMetrics((bodyFontPtr.toCPointer<HFONT__>()).also { expect(it).toBeNotNull() }!!)
                    expect(bodyHeightPx).toEqual(13)
                    expect(bodyWeight).toEqual(FW_NORMAL)

                    val h1Measured = (h1.ensureNativeImpl() as WindowsTextNativeImpl).measureIntrinsicSize(null, null)
                    val h4Measured = (h4.ensureNativeImpl() as WindowsTextNativeImpl).measureIntrinsicSize(null, null)
                    val bodyMeasured = bodyImpl.measureIntrinsicSize(null, null)
                    expect(h1Measured.height > h4Measured.height && h4Measured.height > bodyMeasured.height).toBe(true)
                }
            }
    }


    it("textAndHeadingAlignmentAppliesWin32StaticStylesAndShiftsRenderedInk") {
        runWithDeadline {
                withVisualWindowHost { factory ->
                    val container = StyledContainer().apply {
                        style.backgroundColor = RgbaColor(255, 255, 255, 255)
                        style.padding = CssEdgeLengths.all(CssLength.px(12))
                    }
                    val startText = Text("III").apply {
                        bootstrap.textAlignment = TextAlignment.START
                        style.color = RgbaColor(0, 0, 0, 255)
                        style.width = CssLength.px(360f)
                        style.height = CssLength.px(28f)
                    }
                    val centerText = Text("III").apply {
                        bootstrap.textAlignment = TextAlignment.CENTER
                        style.color = RgbaColor(0, 0, 0, 255)
                        style.width = CssLength.px(360f)
                        style.height = CssLength.px(28f)
                    }
                    val endText = Text("III").apply {
                        bootstrap.textAlignment = TextAlignment.END
                        style.color = RgbaColor(0, 0, 0, 255)
                        style.width = CssLength.px(360f)
                        style.height = CssLength.px(28f)
                    }
                    val dynamicHeading = Heading("HDR", level = 3).apply {
                        style.width = CssLength.px(360f)
                        style.height = CssLength.px(32f)
                    }

                    val root = VStack(gapPx = 8).apply {
                        addChild(startText)
                        addChild(centerText)
                        addChild(endText)
                        addChild(dynamicHeading)
                    }
                    container.addChild(root)

                    val window = Window(title = "Bug3 Static Alignment Test", initialSize = Size(400, 220))
                    window.setContent(container)
                    window.show(factory)
                    Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                    val startImpl = startText.ensureNativeImpl() as WindowsTextNativeImpl
                    val centerImpl = centerText.ensureNativeImpl() as WindowsTextNativeImpl
                    val endImpl = endText.ensureNativeImpl() as WindowsTextNativeImpl
                    val headingImpl = dynamicHeading.ensureNativeImpl() as WindowsTextNativeImpl

                    expect(GetWindowLongPtrW((startImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!, GWL_STYLE).toInt() and SS_TYPEMASK).toEqual(SS_LEFT)
                    expect(GetWindowLongPtrW((centerImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!, GWL_STYLE).toInt() and SS_TYPEMASK).toEqual(SS_CENTER)
                    expect(GetWindowLongPtrW((endImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!, GWL_STYLE).toInt() and SS_TYPEMASK).toEqual(SS_RIGHT)
                    expect(centerImpl.nativeWidget.dwStyle.toInt() and SS_TYPEMASK).toEqual(SS_CENTER)
                    expect(endImpl.nativeWidget.dwStyle.toInt() and SS_TYPEMASK).toEqual(SS_RIGHT)

                    // Dynamic alignment switches on live Static HWND via both enum & ComputedStyle
                    dynamicHeading.bootstrap.textAlignment = TextAlignment.CENTER
                    Win32NativeWindowHost.pumpVisualWindowEvents(12L)
                    expect(GetWindowLongPtrW((headingImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!, GWL_STYLE).toInt() and SS_TYPEMASK).toEqual(SS_CENTER)
                    headingImpl.applyComputedStyle(ComputedStyle(textAlign = TextAlignment.END))
                    Win32NativeWindowHost.pumpVisualWindowEvents(12L)
                    expect(GetWindowLongPtrW((headingImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!, GWL_STYLE).toInt() and SS_TYPEMASK).toEqual(SS_RIGHT)
                    expect(headingImpl.nativeWidget.dwStyle.toInt() and SS_TYPEMASK).toEqual(SS_RIGHT)

                    // Verify actual rendered ink centroid shifts across START < CENTER < END
                    expect(startImpl.nativeWidget.bounds.width >= 300).toBe(true)
                    val hostHwnd = (Win32NativeWindowHost.resolveHwndForWindow(window.ensureNativeImpl() as WindowsWindowNativeImpl)).also { expect(it).toBeNotNull() }!!
                    val shot = (Win32NativeWindowHost.captureWindowScreenshot(window.ensureNativeImpl() as WindowsWindowNativeImpl, 400, 220)).also { expect(it).toBeNotNull() }!!

                    fun computeDarkInkCentroidX(impl: WindowsTextNativeImpl, label: String): Double {
                        val rect = mapHwndToHostClientRect((impl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!, hostHwnd)
                        var sumX = 0.0
                        var count = 0
                        val left = rect[0].coerceIn(0, shot.width - 1)
                        val top = rect[1].coerceIn(0, shot.height - 1)
                        val right = rect[2].coerceIn(left, shot.width)
                        val bottom = rect[3].coerceIn(top, shot.height)
                        for (y in top until bottom) {
                            for (x in left until right) {
                                val off = (y * shot.width + x) * 4
                                val r = shot.bytes[off].toInt() and 0xFF
                                val g = shot.bytes[off + 1].toInt() and 0xFF
                                val b = shot.bytes[off + 2].toInt() and 0xFF
                                if (r < 140 && g < 140 && b < 140) {
                                    sumX += (x - left).toDouble()
                                    count++
                                }
                            }
                        }
                        expect(count > 0).toBe(true)
                        return sumX / count
                    }

                    val startCentroidX = computeDarkInkCentroidX(startImpl, "START")
                    val centerCentroidX = computeDarkInkCentroidX(centerImpl, "CENTER")
                    val endCentroidX = computeDarkInkCentroidX(endImpl, "END")
                    expect(startCentroidX + 40.0 < centerCentroidX && centerCentroidX + 40.0 < endCentroidX).toBe(true)
                }
            }
    }


    it("exeDirAssetsWindowIconOwnershipAndImageViewDecoding") {
        runWithDeadline {
                withVisualWindowHost { factory ->
                    val exeDir = (resolveNativeExecutableDirectory()).also { expect(it).toBeNotNull() }!!
                    val icoName = "__genericui_bug4_icon_a.ico"
                    val pngIconName = "__genericui_bug4_icon_b.png"
                    val imgName = "__genericui_bug4_image.png"
                    val icoPath = joinWinPath(exeDir, icoName)
                    val pngIconPath = joinWinPath(exeDir, pngIconName)
                    val imgPath = joinWinPath(exeDir, imgName)

                    val icoBytes = buildValid32BitIcoBytes(16, r = 220, g = 45, b = 30)
                    val pngIconBytes = buildSolidPngBytes(32, 32, r = 30, g = 110, b = 235)
                    val imgPngBytes = buildSolidPngBytes(24, 24, r = 24, g = 216, b = 56)

                    try {
                        expect(DesktopConfigDirectoryHelper.writeBytesToFile(icoPath, icoBytes)).toBe(true)
                        expect(DesktopConfigDirectoryHelper.writeBytesToFile(pngIconPath, pngIconBytes)).toBe(true)
                        expect(DesktopConfigDirectoryHelper.writeBytesToFile(imgPath, imgPngBytes)).toBe(true)

                        val resolvedImgPath = DesktopConfigDirectoryHelper.resolveLocalAssetFilePath("$imgName?v=2#frag")
                        expect(resolvedImgPath).toBeNotNull(); if (resolvedImgPath == null) throw AssertionError("Expected resolvedImgPath to be non-null")
                        expect(DesktopConfigDirectoryHelper.readResourceOrLocalFile("$imgName?cache=1")).toBeNotNull()

                        val dataUriPng = DataUrlCodec.encodeBytes(imgPngBytes, "image/png")
                        val exeImageView = ImageView(sourceUrl = imgName).apply {
                            style.width = CssLength.px(24f)
                            style.height = CssLength.px(24f)
                        }
                        val dataUriImageView = ImageView(sourceUrl = dataUriPng).apply {
                            style.width = CssLength.px(24f)
                            style.height = CssLength.px(24f)
                        }

                        val content = StyledContainer().apply {
                            style.backgroundColor = RgbaColor(240, 242, 246, 255)
                            style.padding = CssEdgeLengths.all(CssLength.px(16))
                            addChild(
                                VStack(gapPx = 10).apply {
                                    addChild(exeImageView)
                                    addChild(dataUriImageView)
                                }
                            )
                        }

                        val window = Window(title = "Bug4 Assets & Icon Test", initialSize = Size(320, 220))
                        window.setContent(content)
                        window.setWindowIcon(icoName)
                        window.show(factory)
                        Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                        val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                        val hwnd = (Win32NativeWindowHost.resolveHwndForWindow(winImpl)).also { expect(it).toBeNotNull() }!!
                        expect(IsWindow(hwnd) != 0).toBe(true)
                        val defaultSysIcon = LoadIconW(null, IDI_APPLICATION)
                        expect(Win32NativeWindowHost.appIconBig).not.toEqual(defaultSysIcon)
                        expect(Win32NativeWindowHost.appIconSmall).not.toEqual(defaultSysIcon)

                        val bigIcon1Ptr = SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_BIG.toULong(), 0L)
                        val smallIcon1Ptr = SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_SMALL.toULong(), 0L)
                        expect(bigIcon1Ptr != 0L && smallIcon1Ptr != 0L).toBe(true)
                        val bigIcon1 = bigIcon1Ptr.toCPointer<HICON__>()
                        val smallIcon1 = smallIcon1Ptr.toCPointer<HICON__>()
                        expect(bigIcon1).not.toEqual(defaultSysIcon)
                        expect(smallIcon1).not.toEqual(defaultSysIcon)
                        assertColorIconValid(bigIcon1, "Initial .ico ICON_BIG")
                        assertColorIconValid(smallIcon1, "Initial .ico ICON_SMALL")

                        // Dynamically swap window icon to exe-dir PNG and confirm distinct live HICON handles
                        window.setWindowIcon(pngIconName)
                        Win32NativeWindowHost.pumpVisualWindowEvents(20L)
                        val bigIcon2Ptr = SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_BIG.toULong(), 0L)
                        val smallIcon2Ptr = SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_SMALL.toULong(), 0L)
                        expect(bigIcon2Ptr != 0L && smallIcon2Ptr != 0L).toBe(true)
                        val bigIcon2 = bigIcon2Ptr.toCPointer<HICON__>()
                        val smallIcon2 = smallIcon2Ptr.toCPointer<HICON__>()
                        expect(bigIcon2).not.toEqual(defaultSysIcon)
                        expect(bigIcon2).not.toEqual(bigIcon1)
                        expect(smallIcon2).not.toEqual(smallIcon1)
                        assertColorIconValid(bigIcon2, "Updated .png ICON_BIG")
                        assertColorIconValid(smallIcon2, "Updated .png ICON_SMALL")

                        // Verify ImageView synchronous decoding & rendering for both exe-dir PNG and data: URI
                        val exeImgImpl = exeImageView.ensureNativeImpl() as WindowsImageNativeImpl
                        val dataImgImpl = dataUriImageView.ensureNativeImpl() as WindowsImageNativeImpl
                        val exeBuf = (exeImgImpl.loadedImageBuffer).also { expect(it).toBeNotNull() }!!
                        expect(exeBuf.width).toEqual(24)
                        expect(exeBuf.height).toEqual(24)
                        expect(exeImgImpl.measureIntrinsicSize(null, null)).toEqual(Size(24, 24))
                        expect(exeImgImpl.nativeWidget.attributes["imageBuffer"]).toBeNotNull()

                        val dataBuf = (dataImgImpl.loadedImageBuffer).also { expect(it).toBeNotNull() }!!
                        expect(dataBuf.width).toEqual(24)
                        expect(dataBuf.height).toEqual(24)

                        val imgRect = mapHwndToHostClientRect((exeImgImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!, hwnd)
                        val shot = (Win32NativeWindowHost.captureWindowScreenshot(winImpl, 320, 220)).also { expect(it).toBeNotNull() }!!
                        val sampleX = ((imgRect[0] + imgRect[2]) / 2).coerceIn(0, shot.width - 1)
                        val sampleY = ((imgRect[1] + imgRect[3]) / 2).coerceIn(0, shot.height - 1)
                        val pxOff = (sampleY * shot.width + sampleX) * 4
                        val pr = shot.bytes[pxOff].toInt() and 0xFF
                        val pg = shot.bytes[pxOff + 1].toInt() and 0xFF
                        val pb = shot.bytes[pxOff + 2].toInt() and 0xFF
                        expect(pg > pr + 80 && pg > pb + 80).toBe(true)
                    } finally {
                        DesktopConfigDirectoryHelper.deleteFile(icoPath)
                        DesktopConfigDirectoryHelper.deleteFile(pngIconPath)
                        DesktopConfigDirectoryHelper.deleteFile(imgPath)
                    }
                }
            }
    }


    it("svgRasterizerHandlesBrowserGlobeLinearGradientsRoundedRectEllipsePolygonAndLine") {
        runWithDeadline {
                val browserGlobeSvg = """
                    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256">
                      <defs>
                        <linearGradient id="browser-bg" x1="0" y1="0" x2="256" y2="256" gradientUnits="userSpaceOnUse">
                          <stop offset="0%" stop-color="#1F2937"/>
                          <stop offset="100%" stop-color="#0F172A"/>
                        </linearGradient>
                        <linearGradient id="ring-outer" x1="28" y1="28" x2="228" y2="228" gradientUnits="userSpaceOnUse">
                          <stop offset="0%" stop-color="#4285F4"/>
                          <stop offset="35%" stop-color="#EA4335"/>
                          <stop offset="70%" stop-color="#FBBC05"/>
                          <stop offset="100%" stop-color="#34A853"/>
                        </linearGradient>
                        <linearGradient id="core-blue" x1="88" y1="88" x2="168" y2="168" gradientUnits="userSpaceOnUse">
                          <stop offset="0%" stop-color="#60A5FA"/>
                          <stop offset="100%" stop-color="#2563EB"/>
                        </linearGradient>
                      </defs>
                      <rect x="16" y="16" width="224" height="224" rx="48" fill="url(#browser-bg)" stroke="url(#ring-outer)" stroke-width="8"/>
                      <circle cx="128" cy="128" r="78" fill="none" stroke="url(#ring-outer)" stroke-width="14"/>
                      <ellipse cx="128" cy="128" rx="42" ry="78" fill="none" stroke="#93C5FD" stroke-width="5" stroke-opacity="0.65"/>
                      <line x1="50" y1="128" x2="206" y2="128" stroke="#93C5FD" stroke-width="5" stroke-opacity="0.65"/>
                      <circle cx="128" cy="128" r="34" fill="url(#core-blue)" stroke="#F8FAFC" stroke-width="6"/>
                      <polygon points="128,68 140,120 128,112 116,120" fill="#FBBF24"/>
                    </svg>
                """.trimIndent()

                val rasterized = (Win32SvgIconRasterizer.rasterize(browserGlobeSvg, 48, 48)).also { expect(it).toBeNotNull() }!!
                expect(rasterized.width).toEqual(48)
                expect(rasterized.height).toEqual(48)
                expect(rasterized.getPixel(0, 0).a).toEqual(0)

                // Interior dark slate gradient background (x~10, y~10 -> ~53,53 in 256 space)
                val bgPx = rasterized.getPixel(10, 10)
                expect(bgPx.a >= 250 && bgPx.b > bgPx.r).toBe(true)

                // Core blue center gradient pixel (24, 24)
                val centerPx = rasterized.getPixel(24, 24)
                expect(centerPx.a >= 250 && centerPx.b > 180).toBe(true)

                // Compass needle gold polygon tip around y = 18 (96 in 256 space), x = 24 (128 in 256 space)
                val needlePx = rasterized.getPixel(24, 18)
                expect(needlePx.r > 200 && needlePx.g > 150 && needlePx.b < 100).toBe(true)
            }
    }


    it("windowsCurCodecProducesNonEmptyAndMaskHIcon") {
        runWithDeadline {
                val img = ImageBuffer(32, 32)
                for (y in 8 until 24) {
                    for (x in 8 until 24) {
                        img.setPixel(x, y, RgbaColor(66, 133, 244, 255))
                    }
                }
                val hIcon = (WindowsCurCodec.createHIconFromImage(img)).also { expect(it).toBeNotNull() }!!
                try {
                    assertColorIconValid(hIcon, "WindowsCurCodec HICON")
                    memScoped {
                        val info = alloc<ICONINFO>()
                        expect(GetIconInfo(hIcon, info.ptr) != 0).toBe(true)
                        val maskBmp = info.hbmMask
                        try {
                            expect(maskBmp).toBeNotNull(); if (maskBmp == null) throw AssertionError("Expected maskBmp to be non-null")
                            val bm = alloc<BITMAP>()
                            expect(GetObjectW(maskBmp, sizeOf<BITMAP>().toInt(), bm.ptr) > 0).toBe(true)
                            val maskBytes = ByteArray(bm.bmWidthBytes * bm.bmHeight)
                            maskBytes.usePinned { pinned ->
                                expect(GetBitmapBits(maskBmp, maskBytes.size, pinned.addressOf(0)) > 0).toBe(true)
                            }
                            // Transparent pixel (0, 0) must have AND mask bit = 1 (0x80 set in byte 0)
                            expect((maskBytes[0].toInt() and 0x80) != 0).toBe(true)
                            // Opaque pixel (16, 16) must have AND mask bit = 0
                            val opaqueBit = maskBytes[16 * bm.bmWidthBytes + (16 ushr 3)].toInt() and (0x80 ushr (16 and 7))
                            expect(opaqueBit).toEqual(0)
                        } finally {
                            info.hbmColor?.let { DeleteObject(it) }
                            info.hbmMask?.let { DeleteObject(it) }
                        }
                    }
                } finally {
                    platform.windows.DestroyIcon(hIcon)
                }
            }
    }


    it("contextMenuPlacementAlignsRightNearWindowOrMonitorEdge") {
        runWithDeadline {
                val mid = WindowsContextMenuNativeImpl.computePopupMenuPlacement(
                    screenX = 400,
                    screenY = 120,
                    clientRightScreen = 1200,
                    monitorWorkRight = 1920
                )
                expect(mid.alignFlags).toEqual(TPM_LEFTALIGN or TPM_TOPALIGN)
                expect(mid.trackX).toEqual(400)

                val rightBtnMenu = WindowsContextMenuNativeImpl.computePopupMenuPlacement(
                    screenX = 1164,
                    screenY = 72,
                    clientRightScreen = 1200,
                    monitorWorkRight = 1920,
                    anchorWidth = 32,
                    anchorScreenRight = 1196,
                    anchorLocalX = 0
                )
                expect(rightBtnMenu.alignFlags).toEqual(TPM_RIGHTALIGN or TPM_TOPALIGN)
                expect(rightBtnMenu.trackX).toEqual(1196)

                val monitorEdgeMenu = WindowsContextMenuNativeImpl.computePopupMenuPlacement(
                    screenX = 1850,
                    screenY = 200,
                    clientRightScreen = 2200,
                    monitorWorkRight = 1920
                )
                expect(monitorEdgeMenu.alignFlags).toEqual(TPM_RIGHTALIGN or TPM_TOPALIGN)
            }
    }


    it("tabAndTabContainerRenderFaviconsAndClickableCloseButtons") {
        runWithDeadline {
                val svgFavicon = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 16 16\"><circle cx=\"8\" cy=\"8\" r=\"6\" fill=\"#EF4444\"/></svg>"
                val dataUri = DataUrlCodec.encodeBytes(svgFavicon.encodeToByteArray(), "image/svg+xml")

                val decodedViaCodec = WindowsWicImageCodecNativeImpl().decode(
                    com.nexustools.genericui.image.ImageSource.fromBytes(svgFavicon.encodeToByteArray(), ImageFormat.SVG),
                    ImageDecodeOptions(targetWidth = 16, targetHeight = 16)
                )
                expect(decodedViaCodec).toBeNotNull(); if (decodedViaCodec == null) throw AssertionError("Expected decodedViaCodec to be non-null")

                withVisualWindowHost { factory ->
                    var standaloneCloses = 0
                    val standaloneTab = Tab(
                        title = "Standalone",
                        icon = dataUri,
                        closable = true,
                        onCloseRequested = { standaloneCloses++; true }
                    )

                    var closedTabId: String? = null
                    val tabHome = Tab(title = "Home", icon = dataUri, closable = true)
                    val tabDocs = Tab(title = "Docs", icon = dataUri, closable = true)
                    val docsTabId = tabDocs.tabId
                    val tabs = TabContainer().apply {
                        addTab(tabHome, Text("Home Body"))
                        addTab(tabDocs, Text("Docs Body"))
                        onTabCloseRequested = { entry ->
                            closedTabId = entry.id
                            true
                        }
                    }

                    val root = VStack(gapPx = 8).apply {
                        style.padding = CssEdgeLengths.all(CssLength.px(10))
                        addChild(standaloneTab)
                        addChild(tabs)
                    }
                    val window = Window(title = "Tabs & Favicons", initialSize = Size(480, 320))
                    window.setContent(root)
                    window.show(factory)
                    Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                    val standaloneImpl = standaloneTab.ensureNativeImpl() as WindowsTabNativeImpl
                    expect(standaloneImpl.decodedIconBuffer).toBeNotNull()

                    val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                    val hostHwnd = (Win32NativeWindowHost.resolveHwndForWindow(winImpl)).also { expect(it).toBeNotNull() }!!
                    expect(Win32ControlMessageRouter.batchingHostLayoutDepth).toEqual(0)

                    // Test standalone Tab close button hit-test & click
                    val tabHwnd = (standaloneImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                    val closeRc = (standaloneImpl.currentCloseButtonRect()).also { expect(it).toBeNotNull() }!!
                    val cx = closeRc.x + closeRc.width / 2
                    val cy = closeRc.y + closeRc.height / 2
                    expect(standaloneImpl.isPointInCloseButton(cx, cy)).toBe(true)
                    val lParamClose = ((cy and 0xFFFF) shl 16 or (cx and 0xFFFF)).toLong()
                    SendMessageW(tabHwnd, WM_LBUTTONDOWN.toUInt(), 1uL, lParamClose)
                    SendMessageW(tabHwnd, WM_LBUTTONUP.toUInt(), 0uL, lParamClose)
                    expect(standaloneCloses).toEqual(1)

                    // Test SysTabControl32 TCS_OWNERDRAWFIXED + clickable close button on tab 1 without switching away from tab 0
                    val tcImpl = tabs.ensureNativeImpl() as WindowsTabContainerNativeImpl
                    val tcHwnd = (tcImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                    val tcStyle = GetWindowLongPtrW(tcHwnd, GWL_STYLE).toLong()
                    expect((tcStyle and 0x2000L) != 0L).toBe(true)

                    val tcItemRc = memScoped {
                        val r = alloc<RECT>()
                        expect(SendMessageW(tcHwnd, 0x130Au /* TCM_GETITEMRECT */, 1uL, r.ptr.toLong()) != 0L).toBe(true)
                        intArrayOf(r.left, r.top, r.right, r.bottom)
                    }
                    val tab1Impl = tabDocs.ensureNativeImpl() as WindowsTabNativeImpl
                    val closeRect1 = (WindowsTabContainerNativeImpl.closeButtonRectForTabBounds(
                            left = tcItemRc[0],
                            top = tcItemRc[1],
                            right = tcItemRc[2],
                            bottom = tcItemRc[3],
                            hasIcon = tab1Impl.decodedIconBuffer != null,
                            iconSizePx = tab1Impl.iconSizePxVal,
                            closable = true
                        )).also { expect(it).toBeNotNull() }!!
                    val c1x = closeRect1.x + closeRect1.width / 2
                    val c1y = closeRect1.y + closeRect1.height / 2
                    expect(tcImpl.hitTestTabCloseButtonAt(tcHwnd, c1x, c1y)).toEqual(1)
                    val lParamTabClose = ((c1y and 0xFFFF) shl 16 or (c1x and 0xFFFF)).toLong()
                    SendMessageW(tcHwnd, WM_LBUTTONDOWN.toUInt(), 1uL, lParamTabClose)
                    SendMessageW(tcHwnd, WM_LBUTTONUP.toUInt(), 0uL, lParamTabClose)
                    expect(closedTabId).toEqual(docsTabId)
                    expect(tabs.selectedIndex).toEqual(0)
                    expect(tabs.entries.size).toEqual(1)
                    expect(IsWindow(hostHwnd) != 0).toBe(true)
                }
            }
    }
}
