@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.animation.AnimationSpec
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.widget.DesktopStyledComponentNativeImpl
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.gtk.GtkAnimationNativeImpl
import com.nexustools.genericui.gtk.GtkNativeFactory
import com.nexustools.genericui.gtk.GtkNativeWindowHost
import com.nexustools.genericui.gtk.GtkStyledComponentNativeImpl
import com.nexustools.genericui.gtk.GtkStyledContainerNativeImpl
import com.nexustools.genericui.gtk.GtkTabContainerNativeImpl
import com.nexustools.genericui.gtk.GtkWindowNativeImpl
import com.nexustools.genericui.gtk.impl.GtkRangeSliderNativeImpl
import com.nexustools.genericui.linux.titlebar.LinuxOverlayTitleBarResolver
import com.nexustools.genericui.linux.titlebar.LinuxThemePaletteCatalog
import com.nexustools.genericui.kde.KdeAnimationNativeImpl
import com.nexustools.genericui.kde.KdeNativeFactory
import com.nexustools.genericui.kde.KdeNativeWindowHost
import com.nexustools.genericui.kde.KdeRangeSliderNativeImpl
import com.nexustools.genericui.kde.KdeStyledComponentNativeImpl
import com.nexustools.genericui.kde.KdeStyledContainerNativeImpl
import com.nexustools.genericui.kde.KdeTabContainerNativeImpl
import com.nexustools.genericui.kde.KdeWindowNativeImpl
import com.nexustools.genericui.linux.style.LinuxBackdropFilterController
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val linuxAnimationSeekBarAndBlurSuite: JestSuiteNode = jestSuite("LinuxAnimationSeekBarAndBlurTest") {

    it("testGtkAndKdeNativeFactoriesCreateNativeAnimationSchedulersWithCleanIdleLifecycle") {

        val gtkFactory = GtkNativeFactory()
        GenericUI.initialize(gtkFactory)
        val gtkScheduler = gtkFactory.createAnimationScheduler()
        expect(gtkScheduler is GtkAnimationNativeImpl).toBe(true)
        try {
            expect(gtkScheduler.getRefreshRateHz() in 10.0..500.0).toBe(true)
            var ticks = 0
            val watchId = gtkScheduler.watchVBlank { _, _, _ -> ticks++ }
            expect((gtkScheduler as GtkAnimationNativeImpl).activeVBlankConsumerCount).toEqual(1)
            gtkScheduler.stepFrame(16.0)
            expect(ticks > 0).toBe(true)

            var done = false
            val anim = gtkScheduler.startAnimation(
                spec = AnimationSpec(durationMs = 100, timingFunction = CssTimingFunction.EASE),
                target = null,
                onUpdate = {},
                onComplete = { cancelled -> if (!cancelled) done = true }
            )
            gtkScheduler.advanceTimeBy(120.0)
            expect(done).toBe(true)
            gtkScheduler.unwatchVBlank(watchId)
            expect(anim.isRunning).toBe(false)
            expect((gtkScheduler as GtkAnimationNativeImpl).activeVBlankConsumerCount).toEqual(0)
        } finally {
            gtkScheduler.dispose()
            expect(gtkScheduler.isDisposed).toBe(true)
        }

        val kdeFactory = KdeNativeFactory()
        GenericUI.initialize(kdeFactory)
        val kdeScheduler = kdeFactory.createAnimationScheduler()
        expect(kdeScheduler is KdeAnimationNativeImpl).toBe(true)
        try {
            expect(kdeScheduler.getRefreshRateHz() in 10.0..500.0).toBe(true)
            var kdeTicks = 0
            val watchId = kdeScheduler.watchVBlank { _, _, _ -> kdeTicks++ }
            expect((kdeScheduler as KdeAnimationNativeImpl).activeVBlankConsumerCount).toEqual(1)
            kdeScheduler.stepFrame(16.0)
            expect(kdeTicks > 0).toBe(true)
            kdeScheduler.unwatchVBlank(watchId)
            expect((kdeScheduler as KdeAnimationNativeImpl).activeVBlankConsumerCount).toEqual(0)
        } finally {
            kdeScheduler.dispose()
            expect(kdeScheduler.isDisposed).toBe(true)
        }

    }


    it("testLinuxTabContainersDisableNativeFadeTransitionFlag") {

        expect(GtkTabContainerNativeImpl().supportsNativeFadeTransition).toBe(false)
        expect(KdeTabContainerNativeImpl().supportsNativeFadeTransition).toBe(false)

    }


    it("testLinuxOverlayTitleBarResolverDoesNotForceBlurWhenZero") {

        val profile = LinuxThemePaletteCatalog.resolveLibadwaitaProfile(
            isDark = true,
            accentKey = null,
            portalAccent = null,
            buttonLayout = null
        )

        val unsetBar = DesktopNativeWidget("OverlayTitleBar", "div")
        val unsetAppearance = LinuxOverlayTitleBarResolver.resolveAppearance(
            windowTitleBar = unsetBar,
            titleLabelWidget = null,
            effectiveProfile = profile,
            contextIsDark = true,
            isUndecoratedWindow = true,
            isMaximized = false
        )
        expect(unsetAppearance.backdropFilter?.blur).toBeNotNull()

        val zeroBlurBar = DesktopNativeWidget("OverlayTitleBar", "div").apply {
            attributes["backdropBlurPx"] = 0f
        }
        expect(LinuxOverlayTitleBarResolver.resolveBackdropFilter(zeroBlurBar)).toBeNull()
        val zeroAppearance = LinuxOverlayTitleBarResolver.resolveAppearance(
            windowTitleBar = zeroBlurBar,
            titleLabelWidget = null,
            effectiveProfile = profile,
            contextIsDark = true,
            isUndecoratedWindow = true,
            isMaximized = false
        )
        expect(zeroAppearance.backdropFilter).toBeNull()

        val zeroDataAttrBar = DesktopNativeWidget("OverlayTitleBar", "div").apply {
            attributes["data-backdrop-blur-px"] = "0px"
        }
        val zeroDataAppearance = LinuxOverlayTitleBarResolver.resolveAppearance(
            windowTitleBar = zeroDataAttrBar,
            titleLabelWidget = null,
            effectiveProfile = profile,
            contextIsDark = true,
            isUndecoratedWindow = true,
            isMaximized = false
        )
        expect(zeroDataAppearance.backdropFilter).toBeNull()

    }


    it("testGtkAndKdeStyledSliderProximalRelativeZIndexPointerEventsAndWideRangeSlider") {

        val gtkFactory = GtkNativeFactory()
        val kdeFactory = KdeNativeFactory()

        fun windowRectOf(w: DesktopNativeWidget, root: DesktopNativeWidget): Rect {
            var gx = w.bounds.x
            var gy = w.bounds.y
            var p = w.parentWidget
            while (p != null && p !== root) {
                gx += p.bounds.x
                gy += p.bounds.y
                p = p.parentWidget
            }
            return Rect(gx, gy, w.bounds.width, w.bounds.height)
        }

        fun buildProximalScene(): List<Any> {
            val viewportRoot = Container().apply {
                style.position = CssPosition.STATIC
                style.width = CssLength.px(800)
                style.height = CssLength.px(120)
            }
            val relAncestor = Container().apply {
                style.position = CssPosition.RELATIVE
                style.marginLeft = CssLength.px(100)
                style.marginTop = CssLength.px(20)
                style.width = CssLength.px(400)
                style.height = CssLength.px(60)
                style.cursor = CssCursor.POINTER
            }
            val staticMiddle = Container().apply {
                style.position = CssPosition.STATIC
                style.width = CssLength.px(400)
                style.height = CssLength.px(60)
            }
            val trackBtn = StyledButton(text = "").apply {
                onClick = {}
                style.apply {
                    position = CssPosition.ABSOLUTE
                    left = CssLength.px(0)
                    top = CssLength.percent(50f)
                    width = CssLength.px(400)
                    height = CssLength.px(4)
                    transform = CssTransform.parse("translate(0px, -50%)")!!
                    zIndex = 1
                    backgroundColor = RgbaColor(40, 40, 40, 255)
                }
            }
            val progressLeaf = StyledComponent().apply {
                style.apply {
                    position = CssPosition.ABSOLUTE
                    left = CssLength.px(0)
                    top = CssLength.percent(50f)
                    width = CssLength.px(200)
                    height = CssLength.px(4)
                    transform = CssTransform.parse("translate(0px, -50%)")!!
                    zIndex = 3
                    pointerEvents = CssPointerEvents.NONE
                    cursor = CssCursor.NONE
                    backgroundColor = RgbaColor(240, 30, 30, 255)
                }
            }
            val knobBtn = StyledButton(text = "").apply {
                onClick = {}
                style.apply {
                    position = CssPosition.ABSOLUTE
                    left = CssLength.percent(50f)
                    top = CssLength.percent(50f)
                    width = CssLength.px(14)
                    height = CssLength.px(14)
                    borderRadius = CssCornerRadii.percent(50)
                    transform = CssTransform.parse("translate(-50%, -50%)")!!
                    zIndex = 4
                    backgroundColor = RgbaColor(255, 255, 255, 255)
                }
            }
            staticMiddle.addChild(knobBtn)
            staticMiddle.addChild(progressLeaf)
            staticMiddle.addChild(trackBtn)
            relAncestor.addChild(staticMiddle)
            viewportRoot.addChild(relAncestor)
            return listOf(viewportRoot, trackBtn, progressLeaf, knobBtn)
        }

        // --- Part 1: GTK4 StyledComponent + StyledSlider + Proximal Layout + z-index + pointer-events: none ---
        GenericUI.initialize(gtkFactory)
        val gtkStyledComp = gtkFactory.createStyledComponent("styled-leaf", "div")
        expect(gtkStyledComp is GtkStyledComponentNativeImpl).toBe(true)
        expect(gtkStyledComp is DesktopStyledComponentNativeImpl<*>).toBe(true)

        val gtkSlider = StyledSlider(min = 0.0, max = 100.0, value = 25.0, step = 1.0)
        val gtkSliderHost = Window("GTK4 StyledSlider Host", Size(320, 48)).apply { addChild(gtkSlider) }
        try {
            gtkSliderHost.show(gtkFactory)
            expect(gtkSlider.ensureNativeImpl() is GtkStyledContainerNativeImpl).toBe(true)
        } finally {
            gtkSliderHost.close()
        }

        val gtkScene = buildProximalScene()
        val gtkWin = Window("GTK4 Proximal Test", Size(800, 120)).apply {
            addChild(gtkScene[0] as Container)
        }
        try {
            gtkWin.show(gtkFactory)
            val gtkWinImpl = gtkWin.nativeImpl as GtkWindowNativeImpl
            val gtkShot = GtkNativeWindowHost.captureWindowScreenshot(gtkWinImpl, 800, 120)
            expect(gtkShot).toBeNotNull(); if (gtkShot == null) throw AssertionError("Expected gtkShot to be non-null")
            val trW = ((gtkScene[1] as StyledButton).ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget
            val prW = ((gtkScene[2] as StyledComponent).ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget
            val knW = ((gtkScene[3] as StyledButton).ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget
            val trRoot = windowRectOf(trW, gtkWinImpl.nativeWidget)
            val knRoot = windowRectOf(knW, gtkWinImpl.nativeWidget)
            expect(trRoot.x).toEqual(100)
            expect(trRoot.right).toEqual(500)
            expect(trRoot.height).toEqual(4)
            expect(trRoot.y).toEqual(48)
            expect(prW.isSelfPointerEventsNone()).toBe(true)
            expect(prW.attributes["cursor"]).toEqual("none")
            expect(knRoot.x).toEqual(293)
            expect(knRoot.y).toEqual(43)
            val orderedNonPassthrough = listOf(knW, prW, trW)
                .filter { !it.isSelfPointerEventsNone() && windowRectOf(it, gtkWinImpl.nativeWidget).contains(150, 50) }
                .sortedBy { it.effectiveZIndex() }
            expect(orderedNonPassthrough.lastOrNull()).toEqual(trW)
        } finally {
            gtkWin.close()
        }

        // --- Part 2: KDE StyledComponent + StyledSlider + Proximal Layout + z-index + pointer-events: none ---
        GenericUI.initialize(kdeFactory)
        val kdeStyledComp = kdeFactory.createStyledComponent("styled-leaf", "div")
        expect(kdeStyledComp is KdeStyledComponentNativeImpl).toBe(true)
        expect(kdeStyledComp is DesktopStyledComponentNativeImpl<*>).toBe(true)

        val kdeSlider = StyledSlider(min = 0.0, max = 100.0, value = 25.0, step = 1.0)
        val kdeSliderHost = Window("KDE StyledSlider Host", Size(320, 48)).apply { addChild(kdeSlider) }
        try {
            kdeSliderHost.show(kdeFactory)
            expect(kdeSlider.ensureNativeImpl() is KdeStyledContainerNativeImpl).toBe(true)
        } finally {
            kdeSliderHost.close()
        }

        val kdeScene = buildProximalScene()
        val kdeWin = Window("KDE Proximal Test", Size(800, 120)).apply {
            addChild(kdeScene[0] as Container)
        }
        try {
            kdeWin.show(kdeFactory)
            val kdeWinImpl = kdeWin.nativeImpl as KdeWindowNativeImpl
            val shot = KdeNativeWindowHost.captureWindowScreenshot(kdeWinImpl, 800, 120)
            expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
            val trW = ((kdeScene[1] as StyledButton).ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget
            val prW = ((kdeScene[2] as StyledComponent).ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget
            val knW = ((kdeScene[3] as StyledButton).ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget
            val trRoot = windowRectOf(trW, kdeWinImpl.nativeWidget)
            val knRoot = windowRectOf(knW, kdeWinImpl.nativeWidget)
            expect(trRoot.x).toEqual(100)
            expect(trRoot.right).toEqual(500)
            expect(trRoot.height).toEqual(4)
            expect(trRoot.y).toEqual(48)
            expect(prW.isSelfPointerEventsNone()).toBe(true)
            expect(prW.attributes["cursor"]).toEqual("none")
            expect(knRoot.x).toEqual(293)
            expect(knRoot.y).toEqual(43)
            val orderedNonPassthrough = listOf(knW, prW, trW)
                .filter { !it.isSelfPointerEventsNone() && windowRectOf(it, kdeWinImpl.nativeWidget).contains(150, 50) }
                .sortedBy { it.effectiveZIndex() }
            expect(orderedNonPassthrough.lastOrNull()).toEqual(trW)
        } finally {
            kdeWin.close()
        }

        // Wide RangeSlider (> 512 / 1024 px) retains native OS rendering & click-to-seek without SeekBar fast paths
        val gtkWideSlider = gtkFactory.createRangeSlider() as GtkRangeSliderNativeImpl
        gtkWideSlider.setRange(0.0, 100.0, 1.0)
        gtkWideSlider.setValue(0.0)
        gtkWideSlider.setBounds(Rect(0, 0, 1600, 32))
        expect(gtkWideSlider.nativeWidget.activeGtkClassName).toEqual("GtkScale")
        expect(gtkWideSlider.nativeWidget.bounds.width).toEqual(1600)
        expect(gtkWideSlider.nativeWidget.attributes["seekBarLastRenderedMode"]).toBeNull()
        gtkWideSlider.setValue(75.0)
        expect(gtkWideSlider.getValue() > 60.0).toBe(true)

        val kdeWideSlider = kdeFactory.createRangeSlider() as KdeRangeSliderNativeImpl
        kdeWideSlider.setRange(0.0, 100.0, 1.0)
        kdeWideSlider.setValue(0.0)
        kdeWideSlider.setBounds(Rect(0, 0, 1600, 32))
        expect(kdeWideSlider.nativeWidget.activeKdeWidgetType).toEqual("QSlider")
        expect(kdeWideSlider.nativeWidget.bounds.width).toEqual(1600)
        expect(kdeWideSlider.nativeWidget.attributes["seekBarLastRenderedMode"]).toBeNull()
        kdeWideSlider.setValue(75.0)
        expect(kdeWideSlider.getValue() > 60.0).toBe(true)

    }


    it("testKdeBackdropFilterHonorsCurrentOpacityWithoutSnap") {

        val w = 80
        val h = 40
        fun makeSplitBuffer(): IntArray = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFFE01010.toInt() else 0xFF1010E0.toInt()
        }
        val filter = CssFilter(blur = CssLength.px(12f))

        val zeroBuf = makeSplitBuffer()
        val expectedZero = makeSplitBuffer()
        LinuxBackdropFilterController.shared.applyToPremulBgraBuffer(
            filter = filter,
            pixels = zeroBuf,
            strideWords = w,
            bufferWidth = w,
            bufferHeight = h,
            regionX = 4,
            regionY = 4,
            regionWidth = w - 8,
            regionHeight = h - 8,
            cornerRadiusPx = 0f,
            componentOpacity = 0f
        )
        expect(zeroBuf.contentEquals(expectedZero)).toBe(true)

        val halfBuf = makeSplitBuffer()
        LinuxBackdropFilterController.shared.applyToPremulBgraBuffer(
            filter = filter,
            pixels = halfBuf,
            strideWords = w,
            bufferWidth = w,
            bufferHeight = h,
            regionX = 4,
            regionY = 4,
            regionWidth = w - 8,
            regionHeight = h - 8,
            cornerRadiusPx = 0f,
            componentOpacity = 0.5f
        )

        val fullBuf = makeSplitBuffer()
        LinuxBackdropFilterController.shared.applyToPremulBgraBuffer(
            filter = filter,
            pixels = fullBuf,
            strideWords = w,
            bufferWidth = w,
            bufferHeight = h,
            regionX = 4,
            regionY = 4,
            regionWidth = w - 8,
            regionHeight = h - 8,
            cornerRadiusPx = 0f,
            componentOpacity = 1f
        )

        val seamIdx = (h / 2) * w + (w / 2 - 2)
        expect(fullBuf[seamIdx]).not.toEqual(expectedZero[seamIdx])
        expect(halfBuf[seamIdx]).not.toEqual(expectedZero[seamIdx])
        expect(halfBuf[seamIdx]).not.toEqual(fullBuf[seamIdx])

    }
}
