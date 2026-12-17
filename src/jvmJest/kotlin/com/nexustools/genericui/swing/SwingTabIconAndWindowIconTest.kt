package com.nexustools.genericui.swing

import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.tabs.CloseableTab
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.res.DrawableResource
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.DefaultResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import java.awt.Color
import java.awt.image.BufferedImage
import java.util.Base64
import javax.swing.ImageIcon
import javax.swing.SwingUtilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun build2x2MultiColorDibIcoBytes(): ByteArray {
    val out = ByteArray(6 + 16 + 40 + 16 + 8)
    // ICONDIR: reserved=0, type=1, count=1
    out[2] = 1
    out[4] = 1
    // ICONDIRENTRY (bytes 6..21): 2x2, 32bpp, bytesInRes=64, offset=22
    out[6] = 2
    out[7] = 2
    out[10] = 1
    out[12] = 32
    out[14] = 64
    out[18] = 22
    // BITMAPINFOHEADER at 22: biSize=40, w=2, h=4 (XOR+AND), planes=1, bpp=32
    out[22] = 40
    out[26] = 2
    out[30] = 4
    out[34] = 1
    out[36] = 32
    // Bottom-up 32bpp BGRA pixels at 62 (row y=1 first, then y=0):
    // y=1, x=0: Blue (0, 0, 255, 255) -> B, G, R, A
    out[62] = 0xFF.toByte(); out[63] = 0; out[64] = 0; out[65] = 0xFF.toByte()
    // y=1, x=1: Yellow (255, 255, 0, 255) -> B=0, G=255, R=255, A=255
    out[66] = 0; out[67] = 0xFF.toByte(); out[68] = 0xFF.toByte(); out[69] = 0xFF.toByte()
    // y=0, x=0: Red (255, 0, 0, 255) -> B=0, G=0, R=255, A=255
    out[70] = 0; out[71] = 0; out[72] = 0xFF.toByte(); out[73] = 0xFF.toByte()
    // y=0, x=1: Green (0, 255, 0, 255) -> B=0, G=255, R=0, A=255
    out[74] = 0; out[75] = 0xFF.toByte(); out[76] = 0; out[77] = 0xFF.toByte()
    return out
}
private fun awaitEdtAndCondition(timeoutMs: Long = 3000L, predicate: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        SwingUtilities.invokeAndWait {}
        if (predicate()) return
        Thread.sleep(15)
    }
    SwingUtilities.invokeAndWait {}
}

@JestSuite
val swingTabIconAndWindowIconSuite: JestSuiteNode = jestSuite("SwingTabIconAndWindowIconTest") {
    afterEach {

        GenericUI.activeFactory = null

    }


    it("swingTabPreservesFullColorIcoAndDataFaviconsWhenUntintedAndTintsMonochromeSvg") {

        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)

        val icoBytes = build2x2MultiColorDibIcoBytes()
        val decodedIco = SwingImageIoCodecImpl().decode(ImageSource.fromBytes(icoBytes), ImageDecodeOptions())
        expect(decodedIco).toBeNotNull(); if (decodedIco == null) throw AssertionError("Expected decodedIco to be non-null")
        expect(decodedIco.width).toEqual(2)
        expect(decodedIco.height).toEqual(2)
        expect(decodedIco.getPixel(0, 0)).toEqual(RgbaColor(255, 0, 0, 1f))
        expect(decodedIco.getPixel(1, 0)).toEqual(RgbaColor(0, 255, 0, 1f))

        val icoDataUri = "data:image/x-icon;base64,${Base64.getEncoder().encodeToString(icoBytes)}"
        val fullColorTab = SwingTabImpl(initialClosable = false).apply {
            setTitleNative("Example")
            setIconSizePxNative(16)
            setTintImageToThemeNative(false)
            setIconNative(icoDataUri)
        }

        awaitEdtAndCondition { fullColorTab.iconLabel.icon != null }
        val fullIcon = (fullColorTab.iconLabel.icon as? ImageIcon).also { expect(it).toBeNotNull() }!!
        val fullImg = fullIcon.image as BufferedImage
        expect(fullImg.width).toEqual(16)
        expect(fullImg.height).toEqual(16)

        val topLeft = Color(fullImg.getRGB(1, 1), true)
        val topRight = Color(fullImg.getRGB(14, 1), true)
        val bottomLeft = Color(fullImg.getRGB(1, 14), true)
        expect(topLeft.red > 180 && topLeft.blue < 80).toBe(true)
        expect(topRight.green > 180 && topRight.red < 80).toBe(true)
        expect(bottomLeft.blue > 180 && bottomLeft.red < 80).toBe(true)

        // Monochrome SVG icon with tintImageToTheme=true must be recolored to tab foreground color
        val blackSvg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 16 16\"><rect x=\"2\" y=\"2\" width=\"12\" height=\"12\" fill=\"#000000\"/></svg>"
        val tintedTab = SwingTabImpl(initialClosable = false).apply {
            titleLabel.foreground = Color(12, 130, 240)
            setTitleNative("Vector")
            setIconSizePxNative(16)
            setTintImageToThemeNative(true)
            setIconNative(blackSvg)
        }
        awaitEdtAndCondition { tintedTab.iconLabel.icon != null }
        val tintedIcon = (tintedTab.iconLabel.icon as? ImageIcon).also { expect(it).toBeNotNull() }!!
        val tintedImg = tintedIcon.image as BufferedImage
        val center = Color(tintedImg.getRGB(8, 8), true)
        expect(center.red).toEqual(12)
        expect(center.green).toEqual(130)
        expect(center.blue).toEqual(240)

        fullColorTab.dispose()
        tintedTab.dispose()

    }


    it("swingTabDynamicClosableTogglesBeforeAndAfterAttachAndPinnedHidesCloseButton") {

        val factory = SwingNativeFactory()
        val prevFactory = GenericUI.activeFactory
        GenericUI.initialize(factory)

        val testWindow = Window("SwingTabClosableTest").apply {
            setWindowSize(com.nexustools.genericui.geometry.Size(480, 240))
        }
        val container = TabContainer()
        val preClosableTab = Tab(title = "Pre")
        val postClosableTab = Tab(title = "Post")
        val closeableTab = CloseableTab(title = "Doc", isCloseable = true)

        var closeCount = 0
        closeableTab.onClosed = { closeCount++ }

        try {
            val rootBox = com.nexustools.genericui.component.layout.Container().apply {
                addChild(container)
            }
            testWindow.setContent(rootBox)
            testWindow.show(factory)
            container.ensureNativeImpl()

            container.addTab(preClosableTab, Text("PreBody"))
            val preImpl = (preClosableTab.nativeImpl as? SwingTabImpl).also { expect(it).toBeNotNull() }!!
            expect(preImpl.closeButton.isVisible).toBe(false)

            // Toggle closable AFTER attach
            preImpl.setClosableNative(true)
            expect(preImpl.closeButton.isVisible).toBe(true)

            // Pin hides closeButton; unpin restores
            preImpl.setPinnedNative(true)
            expect(preImpl.closeButton.isVisible).toBe(false)
            preImpl.setPinnedNative(false)
            expect(preImpl.closeButton.isVisible).toBe(true)

            // Toggle closable BEFORE attach on SwingTabImpl directly
            val standaloneImpl = SwingTabImpl(initialClosable = false)
            standaloneImpl.setClosableNative(true)
            expect(standaloneImpl.closeButton.isVisible).toBe(true)
            val swingContainer = (container.nativeImpl as? SwingTabContainerImpl).also { expect(it).toBeNotNull() }!!
            swingContainer.addTabNative(standaloneImpl, SwingTextImpl().apply { setText("Body") }, -1)
            expect(standaloneImpl.closeButton.isVisible).toBe(true)

            // CloseableTab click invokes onClosed
            container.addTab(closeableTab, Text("DocBody"))
            container.addTab(postClosableTab, Text("PostBody"))
            val closeImpl = (closeableTab.nativeImpl as? SwingTabImpl).also { expect(it).toBeNotNull() }!!
            expect(closeImpl.closeButton.isVisible).toBe(true)
            closeImpl.closeButton.doClick()
            expect(closeCount).toEqual(1)
        } finally {
            testWindow.close()
            testWindow.dispose()
            GenericUI.activeFactory = prevFactory
        }

    }


    it("swingWindowSetWindowIconDecodesPngAndSvgAndPopulatesClientState") {

        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)

        val buf = ImageBuffer(4, 4, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
        for (y in 0 until 4) {
            for (x in 0 until 4) {
                buf.setPixel(x, y, RgbaColor(40, 120, 240, 1f))
            }
        }
        val pngBytes = LibPngCodec.encode(buf)
        val pngDataUrl = "data:image/png;base64,${Base64.getEncoder().encodeToString(pngBytes)}"

        val winImpl = SwingWindowImpl()
        try {
            expect(winImpl.supportsCustomTitleBar).toBe(false)
            expect(winImpl.getTitleCapabilities().supportsWindowIcon).toBe(true)

            winImpl.setWindowIcon(pngDataUrl)
            expect(winImpl.getWindowIconPath()).toEqual(pngDataUrl)
            expect(winImpl.nativeWidget.getClientProperty("windowIcon")).toEqual(pngDataUrl)
            expect(winImpl.nativeWidget.getClientProperty("windowIconLoaded")).toEqual(true)

            val svgSpec = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 16 16\"><circle cx=\"8\" cy=\"8\" r=\"6\" fill=\"#e11d48\"/></svg>"
            winImpl.setWindowIcon(svgSpec)
            expect(winImpl.getWindowIconPath()).toEqual(svgSpec)
            expect(winImpl.nativeWidget.getClientProperty("windowIconLoaded")).toEqual(true)

            // Clearing reverts client property back to defaultWindowIconPath
            winImpl.setWindowIcon(null)
            expect(winImpl.nativeWidget.getClientProperty("windowIcon")).not.toEqual(svgSpec)
            expect(winImpl.nativeWidget.getClientProperty("windowIcon")).toEqual(winImpl.defaultWindowIconPath)
        } finally {
            winImpl.dispose()
        }

    }

    it("swingSystemTrayDecodesEmbeddedSvgResAndGroupKeysAt144Px") {
        expect(SwingSystemTrayImpl.parseEmbeddedResourceKey("C:\\foo\\icon.png")).toBeNull()
        expect(SwingSystemTrayImpl.parseEmbeddedResourceKey("file:///tmp/a.svg")).toBeNull()
        expect(SwingSystemTrayImpl.parseEmbeddedResourceKey("app:icon_svg")).toEqual("app" to "icon_svg")
        expect(SwingSystemTrayImpl.parseEmbeddedResourceKey("res://icon_svg")).toEqual("app" to "icon_svg")

        val prevFactory = GenericUI.activeFactory
        val prevCodec = ImageLoader.activeNativeCodec
        val iconId = ResourceID(0x7f010088, ResourceType.DRAWABLE, "icon_svg", "app/icon.svg")
        val prevDrawable = Resources.activeTable.getDrawable(iconId)
        val svgText = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
              <circle cx="12" cy="12" r="10" fill="#2563EB"/>
            </svg>
        """.trimIndent()
        val svgBytes = svgText.encodeToByteArray()

        try {
            GenericUI.activeFactory = object : NativeFactory by SwingNativeFactory() {
                override fun createResourceResolver(): ResourceResolverNativeImpl =
                    object : DefaultResourceResolverNativeImpl() {
                        override fun resolveBytes(resId: ResourceID): ByteArray? =
                            if (resId.id == iconId.id) svgBytes else super.resolveBytes(resId)
                    }
            }
            ImageLoader.activeNativeCodec = SwingImageIoCodecImpl()
            Resources.activeTable.registerDrawable(
                DrawableResource(resId = iconId, format = "svg", viewBoxWidth = 24f, viewBoxHeight = 24f)
            )

            val inlineImg = SwingSystemTrayImpl.loadTrayImage(svgText) as? BufferedImage
            expect(inlineImg).toBeNotNull(); if (inlineImg == null) throw AssertionError("Expected inline SVG BufferedImage")
            expect(inlineImg.width).toEqual(144)
            expect(inlineImg.height).toEqual(144)
            val centerInline = Color(inlineImg.getRGB(72, 72), true)
            expect(centerInline.blue > 180 && centerInline.alpha > 200).toBe(true)

            val appKeyImg = SwingSystemTrayImpl.loadTrayImage("app:icon_svg") as? BufferedImage
            expect(appKeyImg).toBeNotNull(); if (appKeyImg == null) throw AssertionError("Expected app:icon_svg BufferedImage")
            expect(appKeyImg.width).toEqual(144)
            expect(appKeyImg.height).toEqual(144)

            val resKeyImg = SwingSystemTrayImpl.loadTrayImage("res://icon_svg") as? BufferedImage
            expect(resKeyImg).toBeNotNull(); if (resKeyImg == null) throw AssertionError("Expected res://icon_svg BufferedImage")
            expect(resKeyImg.width).toEqual(144)
            expect(resKeyImg.height).toEqual(144)
        } finally {
            if (prevDrawable != null) {
                Resources.activeTable.registerDrawable(prevDrawable)
            }
            GenericUI.activeFactory = prevFactory
            ImageLoader.activeNativeCodec = prevCodec
        }
    }
}
