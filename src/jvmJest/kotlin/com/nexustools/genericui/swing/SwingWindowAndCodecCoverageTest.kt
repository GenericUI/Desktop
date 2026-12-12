package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@JestSuite
val swingWindowAndCodecCoverageSuite: JestSuiteNode = jestSuite("SwingWindowAndCodecCoverageTest") {

    it("swingWindowImplExercisesChromeLayoutStatesOwnershipAndLifecycle") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val win = SwingWindowImpl()
        val toolWin = SwingWindowImpl()
        val dockWin = SwingDockWindowImpl()
        val dialogWin = SwingDialogWindowImpl()
        try {
            win.setTitle("Workspace")
            expect(win.getTitle()).toBe("Workspace")

            win.setWindowPosition(120, 80)
            expect(win.hasExplicitWindowPosition()).toBe(true)
            expect(win.getWindowPosition().x).toBe(120f)
            expect(win.getWindowPosition().y).toBe(80f)

            var movedEvents = 0
            var resizeConfigs = mutableListOf<WindowConfiguration>()
            var stateEvents = mutableListOf<WindowState>()
            var focusEvents = mutableListOf<Boolean>()
            win.setOnWindowMoved { _, _ -> movedEvents++ }
            win.setOnWindowResize { resizeConfigs.add(it) }
            win.setOnWindowStateChanged { stateEvents.add(it) }
            win.setOnWindowFocusChanged { focusEvents.add(it) }

            win.setMinWindowSize(Size(400, 300))
            expect(win.getMinWindowSize()).toEqual(Size(400, 300))
            win.setWindowSize(Size(200, 150))
            expect(win.getWindowSize().width >= 400).toBe(true)
            expect(win.getWindowSize().height >= 300).toBe(true)

            win.setAspectRatio(16.0 / 9.0)
            expect(win.getAspectRatio()).toEqual(16.0 / 9.0)
            val clamped = win.handleHostFrameResized(
                outerWidth = 960,
                outerHeight = 700,
                insetsLeft = 8,
                insetsTop = 30,
                insetsRight = 8,
                insetsBottom = 8,
                extendedState = 0
            )
            expect(clamped.width > 0 && clamped.height > 0).toBe(true)

            win.setAlwaysOnTop(true)
            expect(win.isAlwaysOnTop()).toBe(true)
            win.setUndecorated(true)
            expect(win.isUndecorated()).toBe(true)

            val tb = TitleBar(showMinimizeButton = false, showMaximizeButton = true, showCloseButton = true)
            win.applyTitleBarInstructions(tb)
            expect(win.nativeWidget.getClientProperty("minimizable")).toBe("false")
            expect(win.getTitleCapabilities().isSupported).toBe(true)

            val menuBar = SwingMenuBarImpl()
            val navBar = SwingNavbarImpl().apply { setBrandTitle("App") }
            val bottomNav = SwingBottomNavigationBarImpl().apply {
                setItems(listOf(Triple("home", "Home", null), Triple("logs", "Logs", null)))
            }
            win.setMenuBarNative(menuBar)
            win.setNavBarNative(navBar)
            win.setBottomNavigationBarNative(bottomNav)

            val flow1 = SwingTextImpl().apply { setText("Header") }
            val flow2 = SwingTextImpl().apply { setText("Body") }
            val overlay = SwingContainerImpl().apply {
                nativeWidget.putClientProperty("layerSizingMode", "FILL")
            }
            val absFloat = SwingContainerImpl().apply {
                applyComponentStyle(ComponentStyle().apply {
                    position = com.nexustools.genericui.enums.css.CssPosition.ABSOLUTE
                    left = CssLength.px(12)
                    top = CssLength.px(14)
                    width = CssLength.px(80)
                    height = CssLength.px(30)
                    zIndex = 50
                })
            }
            win.addChildNative(flow1, -1)
            win.addChildNative(flow2, -1)
            win.addChildNative(overlay, -1)
            win.addChildNative(absFloat, -1)
            win.performWindowLayoutNow()
            expect(win.getBounds()).toEqual(Rect(0, 0, win.getWindowSize().width, win.getWindowSize().height))

            // Memory icon resolution
            val iconBuf = ImageBuffer(8, 8, PixelFormat.RGBA_8888)
            ImageLoader.registerMemoryBuffer("memory://win-icon-8x8", iconBuf)
            win.setWindowIcon("memory://win-icon-8x8")
            expect(win.getWindowIconPath()).toBe("memory://win-icon-8x8")
            expect(win.nativeWidget.getClientProperty("windowIconLoaded")).toBe(true)

            // Owned tool/dock/dialog windows + bringToFront cascade
            toolWin.configureAsToolModalWindow(win, showInTaskbar = false, minimizable = false, alwaysOnTopOfOwner = true)
            dockWin.attachToOwnerWindow(win)
            win.registerOwnedDockWindow(dockWin)
            win.registerOwnedDialogWindow(dialogWin)
            win.bringToFront()
            expect(win.zOrderLayer > 0).toBe(true)

            // Window state transitions & fullscreen element
            win.setWindowState(WindowState.MAXIMIZED)
            expect(win.getWindowState()).toBe(WindowState.MAXIMIZED)
            win.setWindowState(WindowState.MINIMIZED)
            expect(win.getWindowState()).toBe(WindowState.MINIMIZED)
            win.setWindowState(WindowState.NORMAL)
            expect(win.getWindowState()).toBe(WindowState.NORMAL)
            win.setFullscreenElement(flow1, DisplayCutoutMode.SHORT_EDGES)
            expect(win.isFullscreen()).toBe(true)
            expect(win.getFullscreenElement()).toBe(flow1)
            win.setFullscreenElement(null, DisplayCutoutMode.DEFAULT)
            expect(win.isFullscreen()).toBe(false)

            win.showWindow()
            expect(focusEvents.contains(true)).toBe(true)

            // Close veto vs allow
            var closeAllowed = false
            win.setOnWindowCloseRequested { closeAllowed }
            win.closeWindow()
            expect(win.isDisposed).toBe(false)
            closeAllowed = true
            win.closeWindow()

            win.removeChildNative(flow2)
            win.clearChildrenNative()
            win.unregisterOwnedDockWindow(dockWin)
            win.unregisterOwnedDialogWindow(dialogWin)
            expect(resizeConfigs.isNotEmpty()).toBe(true)
            expect(stateEvents.isNotEmpty()).toBe(true)
        } finally {
            toolWin.dispose()
            dockWin.dispose()
            dialogWin.dispose()
            win.dispose()
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }

    it("swingImageIoCodecDecodesEncodesSvgAndMultiBppIcoAndProbesMetadata") {
        val codec = SwingImageIoCodecImpl()
        expect(codec.codecBackendName).toBe("swing-javax-imageio")

        // 1. Encode/decode PNG & JPEG, reject unsupported BMP encoding
        val sample = ImageBuffer(4, 4, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
        for (y in 0 until 4) {
            for (x in 0 until 4) {
                sample.setPixel(x, y, RgbaColor(200, 80, 40, 255))
            }
        }
        val pngBytes = codec.encode(sample, ImageEncodeOptions(ImageFormat.PNG))
        expect(pngBytes != null && pngBytes.isNotEmpty()).toBe(true)
        val jpgBytes = codec.encode(sample, ImageEncodeOptions(ImageFormat.JPEG))
        expect(jpgBytes != null && jpgBytes.isNotEmpty()).toBe(true)
        expect(codec.encode(sample, ImageEncodeOptions(ImageFormat.BMP))).toBeNull()

        val decodedPng = codec.decode(ImageSource.fromBytes(pngBytes!!, ImageFormat.PNG), ImageDecodeOptions())
        expect(decodedPng?.width).toBe(4)
        expect(decodedPng?.height).toBe(4)

        // 2. Comprehensive SVG rasterization & metadata probe
        val svgText = """
            <?xml version="1.0" encoding="UTF-8"?>
            <svg xmlns="http://www.w3.org/2000/svg" width="32px" height="32px" viewBox="0 0 32 32" fill="#2563eb" stroke="black" stroke-width="1">
              <g opacity="0.9">
                <rect x="1" y="1" width="10" height="8" rx="2" ry="2" fill="#f00" stroke="rgb(10, 20, 30)" stroke-linecap="round" stroke-linejoin="round"/>
                <rect x="14" y="1" width="6" height="6" fill="rgba(0, 128, 255, 0.5)" stroke="none"/>
                <circle cx="8" cy="20" r="4" fill="green" stroke="yellow" stroke-linecap="square" stroke-linejoin="bevel"/>
                <ellipse cx="22" cy="20" rx="5" ry="3" fill="orange" stroke="gray"/>
                <line x1="2" y1="28" x2="30" y2="28" stroke="#11223344"/>
                <polygon points="16,4 20,12 12,12" fill="white" stroke="currentColor"/>
                <polyline points="2,14 6,16 10,14" stroke="blue"/>
                <path fill-rule="evenodd" d="M 4 4 L 8 4 h 2 v 2 C 12 6 14 8 14 10 s 2 2 2 4 Q 14 18 12 18 t -4 0 A 4 3 15 0 1 4 14 z"/>
              </g>
            </svg>
        """.trimIndent()
        val svgBytes = svgText.encodeToByteArray()
        expect(codec.probeMetadata(ImageSource.fromResource("   "))).toBeNull()

        val svgMeta = codec.probeMetadata(ImageSource.fromBytes(svgBytes, ImageFormat.SVG))
        expect(svgMeta?.width).toBe(32)
        expect(svgMeta?.height).toBe(32)
        val decodedSvg = codec.decode(ImageSource.fromUrl(svgText), ImageDecodeOptions(targetWidth = 24, targetHeight = 24))
            ?: codec.decode(ImageSource.fromBytes(svgBytes, ImageFormat.SVG), ImageDecodeOptions(targetWidth = 24, targetHeight = 24))
        expect(decodedSvg?.width).toBe(24)
        expect(decodedSvg?.height).toBe(24)

        // 3. ICO decoding: 32bpp DIB, 24bpp DIB, 8bpp DIB, 4bpp DIB, 1bpp DIB, and embedded PNG entry
        fun buildIcoWithDib(width: Int, height: Int, bitCount: Int, paletteEntries: Int, xorBytes: ByteArray, andBytes: ByteArray): ByteArray {
            val dibSize = 40 + paletteEntries * 4 + xorBytes.size + andBytes.size
            val total = 6 + 16 + dibSize
            val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
            bb.putShort(0); bb.putShort(1); bb.putShort(1) // ICONDIR
            bb.put(width.toByte()); bb.put(height.toByte()); bb.put(0); bb.put(0)
            bb.putShort(1); bb.putShort(bitCount.toShort())
            bb.putInt(dibSize); bb.putInt(22)
            // BITMAPINFOHEADER
            bb.putInt(40); bb.putInt(width); bb.putInt(height * 2)
            bb.putShort(1); bb.putShort(bitCount.toShort())
            bb.putInt(0); bb.putInt(xorBytes.size); bb.putInt(0); bb.putInt(0); bb.putInt(paletteEntries); bb.putInt(0)
            for (p in 0 until paletteEntries) {
                bb.put(if (p == 0) 0 else 255.toByte())
                bb.put(if (p == 1) 200.toByte() else 0)
                bb.put(if (p == 2) 150.toByte() else 50)
                bb.put(0)
            }
            bb.put(xorBytes)
            bb.put(andBytes)
            return bb.array()
        }

        val ico32 = buildIcoWithDib(2, 2, 32, 0, ByteArray(2 * 4 * 2) { 0x7F.toByte() }, ByteArray(4 * 2))
        val ico24 = buildIcoWithDib(2, 2, 24, 0, ByteArray(8 * 2) { 0x40.toByte() }, ByteArray(4 * 2))
        val ico8 = buildIcoWithDib(2, 2, 8, 256, ByteArray(4 * 2) { 1 }, ByteArray(4 * 2))
        val ico4 = buildIcoWithDib(2, 2, 4, 16, ByteArray(4 * 2) { 0x10 }, ByteArray(4 * 2))
        val ico1 = buildIcoWithDib(2, 2, 1, 2, ByteArray(4 * 2) { 0x80.toByte() }, ByteArray(4 * 2))
        for (ico in listOf(ico32, ico24, ico8, ico4, ico1)) {
            val meta = codec.probeMetadata(ImageSource.fromBytes(ico, ImageFormat.ICO))
            expect(meta?.width).toBe(2)
            val decoded = codec.decode(ImageSource.fromBytes(ico, ImageFormat.ICO), ImageDecodeOptions())
            expect(decoded?.width).toBe(2)
            expect(decoded?.height).toBe(2)
        }

        // Embedded PNG inside ICO
        val pngIcoOut = ByteArrayOutputStream()
        val hdr = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
        hdr.putShort(0); hdr.putShort(1); hdr.putShort(1)
        hdr.put(4); hdr.put(4); hdr.put(0); hdr.put(0); hdr.putShort(1); hdr.putShort(32)
        hdr.putInt(pngBytes.size); hdr.putInt(22)
        pngIcoOut.write(hdr.array())
        pngIcoOut.write(pngBytes)
        val decodedPngIco = codec.decode(ImageSource.fromBytes(pngIcoOut.toByteArray(), ImageFormat.ICO), ImageDecodeOptions(targetWidth = 4))
        expect(decodedPngIco?.width).toBe(4)

        // Malformed bytes return null gracefully
        expect(codec.decode(ImageSource.fromBytes(byteArrayOf(1, 2, 3), ImageFormat.UNKNOWN), ImageDecodeOptions())).toBeNull()
    }

    it("swingBookContainerAndLazyGridExerciseLayoutPrintingAndVirtualization") {
        val book = SwingBookContainerImpl()
        book.setPageSize(PrintPageSize.LETTER, PrintPageOrientation.LANDSCAPE, 15f)
        book.setDocumentTitle("Annual Report")
        val sheet1 = object : PrecompiledStyleSheet {
            override val name: String = "BookTheme"
            override val styleSheet: CssStyleSheet = CssStyleSheet()
            override val rawCss: String = ""
        }
        book.addStyleSheet(sheet1)
        expect(book.getBookStyleSheets().size).toBe(1)
        book.addStyleSheet(sheet1) // replaces same normalized path
        expect(book.getBookStyleSheets().size).toBe(1)
        expect(book.printBook("Annual Report", PrintPageSize.A4, PrintPageOrientation.PORTRAIT, 10f)).toBe(true)
        book.removeStyleSheet(sheet1)
        expect(book.getBookStyleSheets().isEmpty()).toBe(true)
        book.addStyleSheet(sheet1)
        book.clearStyleSheets()
        expect(book.getBookStyleSheets().isEmpty()).toBe(true)
        book.dispose()

        val grid = SwingLazyGridImpl()
        grid.nativeWidget.setBounds(0, 0, 360, 200)
        grid.nativeWidget.viewport.setSize(360, 200)
        grid.setColumns(3)
        grid.setMinColumnWidthPx(100)
        expect(grid.getMinColumnWidthPx()).toBe(100)
        expect(grid.resolveEffectiveColumns(360)).toBe(3)
        grid.setEstimatedRowExtent(60f, overscanRows = 1)
        var gridScrollEvents = 0
        grid.setOnViewportScrollChanged { _, _ -> gridScrollEvents++ }
        val builtCells = mutableListOf<Int>()
        grid.setItemCount(30) { idx ->
            builtCells.add(idx)
            SwingTextImpl().apply { setText("Item $idx") }
        }
        expect(builtCells.isNotEmpty()).toBe(true)
        expect(builtCells.size < 30).toBe(true)
        grid.scrollToIndex(15)
        expect(grid.nativeWidget.viewport.viewPosition.y > 0).toBe(true)
        grid.nativeWidget.viewport.viewPosition = java.awt.Point(0, grid.nativeWidget.viewport.viewPosition.y + 60)
        expect(gridScrollEvents >= 1).toBe(true)
        grid.setItemCount(0) { SwingTextImpl() }
        grid.dispose()
    }
}
