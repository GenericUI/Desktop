package com.nexustools.genericui.swing

import com.nexustools.genericui.component.layout.Box
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Color
import java.awt.image.BufferedImage
import javax.swing.JPanel
import javax.swing.JScrollBar

@JestSuite
val swingContainerOverflowAndScrollSuite: JestSuiteNode = jestSuite("SwingContainerOverflowAndScrollTest") {

    it("defaultHiddenOverflowClipsPixelsAndHitTestingOnContainer") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        val win = Window("OverflowDefaultHidden").apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        try {
            val container = Container().apply {
                style.width = CssLength.px(120)
                style.height = CssLength.px(80)
            }
            val oversizedChild = StyledComponent().apply {
                style.width = CssLength.px(200)
                style.height = CssLength.px(140)
                style.backgroundColor = RgbaColor(230, 30, 30, 255)
            }
            container.addChild(oversizedChild)
            win.setContent(container)
            win.show(factory)

            val containerImpl = container.ensureNativeImpl() as SwingContainerImpl
            val parent = JPanel(null).apply {
                isOpaque = false
                setBounds(0, 0, 260, 200)
                add(containerImpl.nativeWidget)
            }
            containerImpl.nativeWidget.setBounds(0, 0, 120, 80)
            SwingFlexLayoutManager.layoutTreeNow(containerImpl.nativeWidget, forceRootLayout = true)

            expect(container.resolveEffectiveOverflowAxes()).toEqual(OverflowBehavior.HIDDEN to OverflowBehavior.HIDDEN)
            expect(containerImpl.overflowScrollSupport.isVerticalBarVisible()).toBe(false)
            expect(containerImpl.overflowScrollSupport.isHorizontalBarVisible()).toBe(false)
            expect(containerImpl.nativeWidget.components.filterIsInstance<JScrollBar>().none { it.isVisible }).toBe(true)

            val img = BufferedImage(260, 200, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            try {
                g.color = Color.BLUE
                g.fillRect(0, 0, 260, 200)
                parent.paint(g)
            } finally {
                g.dispose()
            }

            val insideRgb = img.getRGB(60, 40)
            expect(((insideRgb ushr 16) and 0xFF) > 200).toBe(true)
            expect((insideRgb and 0xFF) < 40).toBe(true)

            val clippedRightRgb = img.getRGB(160, 40)
            expect((clippedRightRgb and 0xFF) > 200).toBe(true)
            expect(((clippedRightRgb ushr 16) and 0xFF) < 40).toBe(true)

            val clippedBottomRgb = img.getRGB(60, 110)
            expect((clippedBottomRgb and 0xFF) > 200).toBe(true)
            expect(((clippedBottomRgb ushr 16) and 0xFF) < 40).toBe(true)

            expect(containerImpl.nativeWidget.contains(60, 40)).toBe(true)
            expect(containerImpl.nativeWidget.contains(160, 40)).toBe(false)
            expect(containerImpl.nativeWidget.contains(60, 110)).toBe(false)
        } finally {
            win.close()
            win.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("autoOverflowDynamicallyShowsAndHidesScrollbarsOnChildResize") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        val win = Window("OverflowAutoResize").apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        try {
            val vstack = VStack().apply {
                style.width = CssLength.px(160)
                style.height = CssLength.px(100)
                style.overflow = OverflowBehavior.AUTO
            }
            val child = StyledComponent().apply {
                style.width = CssLength.px(80)
                style.height = CssLength.px(40)
                style.flexShrink = 0f
            }
            vstack.addChild(child)
            win.setContent(vstack)
            win.show(factory)

            val vstackImpl = vstack.ensureNativeImpl() as SwingContainerImpl
            val childImpl = child.ensureNativeImpl() as SwingBaseNativeImpl
            vstackImpl.nativeWidget.setBounds(0, 0, 160, 100)
            SwingFlexLayoutManager.layoutTreeNow(vstackImpl.nativeWidget, forceRootLayout = true)

            expect(vstackImpl.overflowScrollSupport.isVerticalBarVisible()).toBe(false)
            expect(vstackImpl.overflowScrollSupport.isHorizontalBarVisible()).toBe(false)
            expect(vstackImpl.nativeWidget.components.filterIsInstance<JScrollBar>().none { it.isVisible }).toBe(true)

            // Grow child beyond container bounds -> scrollbars appear dynamically
            child.style.width = CssLength.px(240)
            child.style.height = CssLength.px(220)
            SwingFlexLayoutManager.layoutTreeNow(vstackImpl.nativeWidget, forceRootLayout = true)

            expect(vstackImpl.overflowScrollSupport.isVerticalBarVisible()).toBe(true)
            expect(vstackImpl.overflowScrollSupport.isHorizontalBarVisible()).toBe(true)
            expect(vstack.scrollWidth >= 240).toBe(true)
            expect(vstack.scrollHeight >= 220).toBe(true)
            expect(vstackImpl.nativeWidget.components.filterIsInstance<JScrollBar>().count { it.isVisible }).toEqual(2)

            vstack.scrollTo(30, 50)
            expect(vstack.scrollX).toEqual(30)
            expect(vstack.scrollY).toEqual(50)
            expect(childImpl.nativeWidget.x).toEqual(-30)
            expect(childImpl.nativeWidget.y).toEqual(-50)

            // Shrink child back within bounds -> scrollbars disappear dynamically and scroll resets
            child.style.width = CssLength.px(80)
            child.style.height = CssLength.px(40)
            SwingFlexLayoutManager.layoutTreeNow(vstackImpl.nativeWidget, forceRootLayout = true)

            expect(vstackImpl.overflowScrollSupport.isVerticalBarVisible()).toBe(false)
            expect(vstackImpl.overflowScrollSupport.isHorizontalBarVisible()).toBe(false)
            expect(vstackImpl.nativeWidget.components.filterIsInstance<JScrollBar>().none { it.isVisible }).toBe(true)
            expect(vstack.scrollX).toEqual(0)
            expect(vstack.scrollY).toEqual(0)
        } finally {
            win.close()
            win.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("scrollOverflowAlwaysShowsScrollbarsEvenWhenContentFits") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        val win = Window("OverflowScrollAlways").apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        try {
            val hstack = HStack().apply {
                style.width = CssLength.px(180)
                style.height = CssLength.px(120)
                style.overflow = OverflowBehavior.SCROLL
            }
            val smallChild = StyledComponent().apply {
                style.width = CssLength.px(40)
                style.height = CssLength.px(30)
            }
            hstack.addChild(smallChild)
            win.setContent(hstack)
            win.show(factory)

            val hstackImpl = hstack.ensureNativeImpl() as SwingContainerImpl
            hstackImpl.nativeWidget.setBounds(0, 0, 180, 120)
            SwingFlexLayoutManager.layoutTreeNow(hstackImpl.nativeWidget, forceRootLayout = true)

            expect(hstackImpl.overflowScrollSupport.isVerticalBarVisible()).toBe(true)
            expect(hstackImpl.overflowScrollSupport.isHorizontalBarVisible()).toBe(true)
            expect(hstackImpl.nativeWidget.components.filterIsInstance<JScrollBar>().count { it.isVisible }).toEqual(2)
        } finally {
            win.close()
            win.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("visibleOverflowAllowsUnclippedPaintingAndHitTestingOnBox") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        val win = Window("OverflowVisible").apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        try {
            val parentBox = Box().apply {
                style.width = CssLength.px(260)
                style.height = CssLength.px(200)
                style.overflow = OverflowBehavior.VISIBLE
            }
            val box = Box().apply {
                style.width = CssLength.px(100)
                style.height = CssLength.px(80)
                style.flexShrink = 0f
                style.overflow = OverflowBehavior.VISIBLE
            }
            val overflowChild = StyledComponent().apply {
                style.width = CssLength.px(180)
                style.height = CssLength.px(130)
                style.flexShrink = 0f
                style.backgroundColor = RgbaColor(20, 200, 40, 255)
            }
            box.addChild(overflowChild)
            parentBox.addChild(box)
            win.setContent(parentBox)
            win.show(factory)

            val parentBoxImpl = parentBox.ensureNativeImpl() as SwingContainerImpl
            val boxImpl = box.ensureNativeImpl() as SwingContainerImpl
            parentBoxImpl.nativeWidget.setBounds(0, 0, 260, 200)
            SwingFlexLayoutManager.layoutTreeNow(parentBoxImpl.nativeWidget, forceRootLayout = true)

            val img = BufferedImage(260, 200, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            try {
                g.color = Color.BLACK
                g.fillRect(0, 0, 260, 200)
                parentBoxImpl.nativeWidget.paint(g)
            } finally {
                g.dispose()
            }

            val outsideRgb = img.getRGB(140, 100)
            expect(((outsideRgb ushr 8) and 0xFF) > 180).toBe(true)
            expect(boxImpl.nativeWidget.contains(140, 100)).toBe(true)

            box.scrollTo(20, 20)
            expect(box.scrollX).toEqual(0)
            expect(box.scrollY).toEqual(0)
        } finally {
            win.close()
            win.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("clipOverflowClipsPixelsAndRejectsScrollToWithoutFiringOnScroll") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        val win = Window("OverflowClip").apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        try {
            var scrollEvents = 0
            val container = Container().apply {
                style.width = CssLength.px(120)
                style.height = CssLength.px(80)
                style.overflow = OverflowBehavior.CLIP
                setOnScroll { _, _ -> scrollEvents++ }
            }
            val oversizedChild = StyledComponent().apply {
                style.width = CssLength.px(240)
                style.height = CssLength.px(200)
                style.backgroundColor = RgbaColor(230, 40, 40, 255)
            }
            container.addChild(oversizedChild)
            win.setContent(container)
            win.show(factory)

            val containerImpl = container.ensureNativeImpl() as SwingContainerImpl
            val parent = JPanel(null).apply {
                isOpaque = false
                setBounds(0, 0, 260, 220)
                add(containerImpl.nativeWidget)
            }
            containerImpl.nativeWidget.setBounds(0, 0, 120, 80)
            SwingFlexLayoutManager.layoutTreeNow(containerImpl.nativeWidget, forceRootLayout = true)

            container.scrollTo(40, 50)
            expect(container.scrollX).toEqual(0)
            expect(container.scrollY).toEqual(0)
            expect(scrollEvents).toEqual(0)
            expect(containerImpl.overflowScrollSupport.isVerticalBarVisible()).toBe(false)
            expect(containerImpl.overflowScrollSupport.isHorizontalBarVisible()).toBe(false)

            val img = BufferedImage(260, 220, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            try {
                g.color = Color.BLUE
                g.fillRect(0, 0, 260, 220)
                parent.paint(g)
            } finally {
                g.dispose()
            }

            val clippedRgb = img.getRGB(160, 40)
            expect((clippedRgb and 0xFF) > 200).toBe(true)
            expect(((clippedRgb ushr 16) and 0xFF) < 40).toBe(true)
        } finally {
            win.close()
            win.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("independentOverflowAxesAndW3CAxisPairingWorkAcrossGenericContainers") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        val win1 = Window("OverflowAxes1").apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        val win2 = Window("OverflowAxes2").apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(240)
        }
        try {
            // HStack: overflowX = SCROLL, overflowY = CLIP -> only horizontal bar + X scroll allowed
            val hstack = HStack().apply {
                style.width = CssLength.px(180)
                style.height = CssLength.px(100)
                style.overflowX = OverflowBehavior.SCROLL
                style.overflowY = OverflowBehavior.CLIP
            }
            val wideTallChild = StyledComponent().apply {
                style.width = CssLength.px(320)
                style.height = CssLength.px(240)
                style.flexShrink = 0f
            }
            hstack.addChild(wideTallChild)
            win1.setContent(hstack)
            win1.show(factory)

            val hstackImpl = hstack.ensureNativeImpl() as SwingContainerImpl
            hstackImpl.nativeWidget.setBounds(0, 0, 180, 100)
            SwingFlexLayoutManager.layoutTreeNow(hstackImpl.nativeWidget, forceRootLayout = true)

            expect(hstackImpl.overflowScrollSupport.isHorizontalBarVisible()).toBe(true)
            expect(hstackImpl.overflowScrollSupport.isVerticalBarVisible()).toBe(false)

            hstack.scrollTo(35, 45)
            expect(hstack.scrollX).toEqual(35)
            expect(hstack.scrollY).toEqual(0)

            // VStack: W3C axis pairing coerces (HIDDEN, VISIBLE) -> (HIDDEN, AUTO)
            val vstack = VStack().apply {
                style.width = CssLength.px(160)
                style.height = CssLength.px(100)
                style.overflowX = OverflowBehavior.HIDDEN
                style.overflowY = OverflowBehavior.VISIBLE
            }
            val tallOnlyChild = StyledComponent().apply {
                style.width = CssLength.px(120)
                style.height = CssLength.px(300)
                style.flexShrink = 0f
            }
            vstack.addChild(tallOnlyChild)
            win2.setContent(vstack)
            win2.show(factory)

            val vstackImpl = vstack.ensureNativeImpl() as SwingContainerImpl
            vstackImpl.nativeWidget.setBounds(0, 0, 160, 100)
            SwingFlexLayoutManager.layoutTreeNow(vstackImpl.nativeWidget, forceRootLayout = true)

            expect(vstack.resolveEffectiveOverflowAxes()).toEqual(OverflowBehavior.HIDDEN to OverflowBehavior.AUTO)
            expect(vstackImpl.overflowScrollSupport.isHorizontalBarVisible()).toBe(false)
            expect(vstackImpl.overflowScrollSupport.isVerticalBarVisible()).toBe(true)
            vstack.scrollTo(20, 40)
            expect(vstack.scrollX).toEqual(0)
            expect(vstack.scrollY).toEqual(40)
        } finally {
            win1.close()
            win1.dispose()
            win2.close()
            win2.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }
    }
}
