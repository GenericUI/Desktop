package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Color
import java.awt.image.BufferedImage
import javax.swing.ImageIcon
import javax.swing.JButton
import javax.swing.JPanel

@JestSuite
val swingOverflowBackdropTintAndLazySuite: JestSuiteNode = jestSuite("SwingOverflowBackdropTintAndLazyTest") {

    it("swingOverflowScrollSupportPairsAxesComputesGuttersAndScrolls") {
        val owner = SwingContainerImpl()
        val host = owner.nativeWidget
        host.setBounds(0, 0, 120, 100)
        val child = JPanel().apply { setBounds(0, 0, 200, 220) }
        host.add(child)

        val support = owner.overflowScrollSupport
        support.syncOverflowPolicy(OverflowBehavior.VISIBLE, OverflowBehavior.CLIP)
        expect(support.overflowX).toBe(OverflowBehavior.CLIP)
        expect(support.overflowY).toBe(OverflowBehavior.CLIP)

        support.syncOverflowPolicy(OverflowBehavior.VISIBLE, OverflowBehavior.AUTO)
        expect(support.overflowX).toBe(OverflowBehavior.AUTO)
        expect(support.overflowY).toBe(OverflowBehavior.AUTO)

        val (vGutter, hGutter) = support.computeScrollbarGutter(120, 100, 115, 180)
        expect(vGutter > 0).toBe(true)
        // Because vertical bar took width, 115 > (120 - vGutter) triggers horizontal gutter too!
        expect(hGutter > 0).toBe(true)

        var lastScroll = -1 to -1
        support.setOnScrollListener { sx, sy -> lastScroll = sx to sy }
        support.updateLayoutResult(
            hostWidth = 120,
            hostHeight = 100,
            paddingBox = Rect(0, 0, 120, 100),
            contentExtentWidth = 200,
            contentExtentHeight = 220,
            logicalBounds = mapOf(child to Rect(0, 0, 200, 220))
        )
        expect(support.isVerticalBarVisible()).toBe(true)
        expect(support.isHorizontalBarVisible()).toBe(true)

        support.setScrollPosition(40, 50, smooth = false)
        expect(support.scrollX).toBe(40)
        expect(support.scrollY).toBe(50)
        expect(lastScroll).toEqual(40 to 50)
        expect(child.x).toBe(-40)
        expect(child.y).toBe(-50)

        support.scrollToBottom()
        expect(support.scrollY >= 120).toBe(true)

        // Paint with rounded clip & scrollbar chrome
        host.putClientProperty("borderRadiusPx", 10f)
        val canvas = BufferedImage(120, 100, BufferedImage.TYPE_INT_ARGB)
        val g = canvas.createGraphics()
        try {
            support.paintChildrenWithOverflow(g, 1f) { cg, c -> c.paint(cg) }
        } finally {
            g.dispose()
        }

        // Unclipped VISIBLE overflow hit-tests outside host bounds
        support.syncOverflowPolicy(OverflowBehavior.VISIBLE, OverflowBehavior.VISIBLE)
        expect(support.allowsUnclippedOverflow()).toBe(true)
        expect(support.hitTestContains(160, 150, superContains = false)).toBe(true)
    }

    it("hardwareBackdropBlurRendererComputesHaloPaddingAndSoftwareFallback") {
        val filter = CssFilter(
            blur = CssLength.px(10),
            saturate = 1.4f,
            dropShadow = CssShadow(
                offsetX = CssLength.px(4),
                offsetY = CssLength.px(-6),
                blurRadius = CssLength.px(8),
                spreadRadius = CssLength.px(2),
                color = RgbaColor(0, 0, 0, 180)
            )
        )
        val pads = SwingHardwareBackdropBlurRenderer.computeDirectionalHaloPadding(filter)
        expect(pads.size).toBe(4)
        expect(pads[0] >= 15).toBe(true) // left pad includes blur/shadow + positive offsetX
        expect(pads[3] >= 15).toBe(true) // bottom pad includes negative offsetY

        val root = JPanel(null).apply {
            isOpaque = true
            background = Color(200, 40, 40)
            setSize(120, 80)
        }
        val backdrop = JPanel().apply {
            isOpaque = true
            background = Color(40, 180, 90)
            setBounds(0, 0, 120, 80)
        }
        val target = JPanel().apply {
            isOpaque = false
            setBounds(20, 15, 60, 40)
        }
        root.add(target)
        root.add(backdrop)

        val out = BufferedImage(120, 80, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        try {
            SwingHardwareBackdropBlurRenderer.paintBackdrop(
                g = g,
                target = target,
                filter = filter,
                cornerRadiusPx = 8f,
                cornerRadii = CssCornerRadii.px(8f)
            )
            // Zero-size target guard does not throw
            val emptyTarget = JPanel().apply { setBounds(0, 0, 0, 0) }
            root.add(emptyTarget)
            SwingHardwareBackdropBlurRenderer.paintBackdrop(g, emptyTarget, filter, 0f)
        } finally {
            g.dispose()
        }
        val centerPixel = out.getRGB(30, 20)
        expect(((centerPixel ushr 24) and 0xFF) > 0).toBe(true)
    }

    it("controlTintRenderUtilAndTrayImageHelpersProduceValidSpritesAndMenus") {
        val btn = SwingControlTintRenderUtil.createNativeOrTintedButton().apply {
            text = "Confirm"
            setSize(120, 36)
            putClientProperty("bootstrapType", BootstrapType.PRIMARY)
            putClientProperty("opacity", 0.9f)
        }
        val img = BufferedImage(120, 36, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        try {
            btn.paint(g)
        } finally {
            g.dispose()
        }
        expect(btn.getClientProperty("lastTintedSprite")).toBeNotNull()

        // Default NONE mode + opacity skip threshold
        btn.putClientProperty("bootstrapType", BootstrapType.NONE)
        val noneSprite = SwingControlTintRenderUtil.renderButtonOffscreenSprite(
            button = btn,
            width = 100,
            height = 32,
            type = BootstrapType.NONE,
            allowTinted = false
        )
        expect(noneSprite.width).toBe(100)

        // Memory icon async load + theme tint
        val iconBuf = ImageBuffer(8, 8, PixelFormat.RGBA_8888)
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                iconBuf.setPixel(x, y, RgbaColor(20, 20, 20, 255))
            }
        }
        ImageLoader.registerMemoryBuffer("memory://test-icon-8x8", iconBuf)
        var loadedIcon: ImageIcon? = null
        SwingControlTintRenderUtil.loadScaledIconAsync(
            iconSpec = "memory://test-icon-8x8",
            targetSizePx = 16,
            tintToTheme = true,
            tintColor = RgbaColor(255, 255, 255, 255),
            isDarkTheme = true
        ) { loadedIcon = it }
        expect(loadedIcon).toBeNotNull()
        expect(loadedIcon!!.iconWidth).toBe(16)

        // SwingSystemTrayImpl image/menu helpers & disposed guard
        val defaultTrayImg = SwingSystemTrayImpl.createDefaultTrayImage()
        val badged = SwingSystemTrayImpl.renderImageWithBadge(defaultTrayImg, "99+")
        expect(badged.getWidth(null)).toBe(16)
        val silhouette = SwingSystemTrayImpl.convertImageToMacosSilhouette(defaultTrayImg)
        expect(silhouette.getWidth(null)).toBe(16)

        val ctx = SwingContextMenuImpl().apply {
            addChildNative(SwingMenuItemImpl().apply { setLabel("Open") }, -1)
            addChildNative(SwingMenuItemImpl(checkable = true).apply { setLabel("Pin"); setChecked(true) }, -1)
            addChildNative(SwingDividerImpl(), -1)
            addChildNative(SwingMenuImpl().apply { setLabel("Sub") }, -1)
        }
        val awtMenu = SwingSystemTrayImpl.buildAwtPopupMenu(ctx)
        expect(awtMenu).toBeNotNull()
        expect(awtMenu!!.itemCount).toBe(4)

        val tray = SwingSystemTrayImpl()
        tray.dispose()
        var disposedFailure: Throwable? = null
        try {
            tray.setTooltip("After dispose")
        } catch (t: Throwable) {
            disposedFailure = t
        }
        expect(disposedFailure is IllegalStateException).toBe(true)
    }

    it("swingLazyListVirtualizesScrollsAndHandlesRangeChanges") {
        val list = SwingLazyListImpl()
        list.nativeWidget.setBounds(0, 0, 240, 120)
        list.nativeWidget.viewport.setSize(240, 120)
        list.setOrientation(Orientation.VERTICAL)
        list.setEstimatedItemExtent(30f, overscanItems = 1)

        var scrollCallbackCount = 0
        list.setOnViewportScrollChanged { _, _ -> scrollCallbackCount++ }

        var createdIndices = mutableListOf<Int>()
        list.setItemCount(20) { idx ->
            createdIndices.add(idx)
            SwingTextImpl().apply { setText("Row $idx") }
        }
        // Only visible + overscan rows should be materialized (far fewer than 20)
        expect(createdIndices.isNotEmpty()).toBe(true)
        expect(createdIndices.size < 20).toBe(true)

        list.scrollToIndex(12)
        expect(list.nativeWidget.viewport.viewPosition.y > 0).toBe(true)
        list.nativeWidget.viewport.viewPosition = java.awt.Point(0, list.nativeWidget.viewport.viewPosition.y + 30)
        expect(scrollCallbackCount >= 1).toBe(true)

        val beforeChange = createdIndices.size
        list.notifyItemRangeChanged(10, 3)
        expect(createdIndices.size >= beforeChange).toBe(true)

        list.setOrientation(Orientation.HORIZONTAL)
        list.setItemCount(0) { SwingTextImpl() }
        expect(list.nativeWidget.viewport.view != null).toBe(true)
    }
}
