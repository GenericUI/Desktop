@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.animation.AnimationSpec
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopStyledComponentNativeImpl
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsDropdownNativeImpl
import com.nexustools.genericui.windows.impl.WindowsRangeSliderNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledButtonNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledComponentNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledContainerNativeImpl
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.windows.GetClassNameW
import platform.windows.GetWindowRect
import platform.windows.HTCLIENT
import platform.windows.HTTOP
import platform.windows.HTTOPRIGHT
import platform.windows.HTTRANSPARENT
import platform.windows.HWND
import platform.windows.RECT
import platform.windows.SendMessageW
import platform.windows.WM_NCHITTEST
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun readWin32ClassName(hwnd: HWND): String = memScoped {
    val buf = allocArray<UShortVar>(128)
    GetClassNameW(hwnd, buf, 128)
    buf.toKString()
}

@JestSuite
val windowsAnimationAndSeekBarSuite: JestSuiteNode = jestSuite("WindowsAnimationAndSeekBarTest") {

    it("testWindowsNativeFactoryProvidesWindowsAnimationSchedulerAndIdleVBlankLifecycle") {

        val factory = WindowsNativeFactory()
        GenericUI.initialize(factory)
        val rawScheduler = factory.createAnimationScheduler()
        expect(rawScheduler is WindowsAnimationNativeImpl).toBe(true)
        val scheduler = rawScheduler as WindowsAnimationNativeImpl
        try {
            val hz = scheduler.getRefreshRateHz()
            expect(hz in 10.0..500.0).toBe(true)

            var watcherTicks = 0
            val watchId = scheduler.watchVBlank { _, _, _ -> watcherTicks++ }
            expect(scheduler.activeVBlankConsumerCount).toEqual(1)
            scheduler.stepFrame(16.0)
            expect(watcherTicks > 0).toBe(true)

            var completed = false
            var lastProgress = -1f
            val animHandle = scheduler.startAnimation(
                spec = AnimationSpec(durationMs = 120, timingFunction = CssTimingFunction.EASE),
                target = null,
                onUpdate = { lastProgress = it },
                onComplete = { cancelled -> if (!cancelled) completed = true }
            )
            expect(scheduler.activeVBlankConsumerCount >= 1).toBe(true)
            scheduler.advanceTimeBy(140.0)
            expect(completed).toBe(true)
            expect(lastProgress).toEqual(1f)

            scheduler.unwatchVBlank(watchId)
            expect(animHandle.isRunning).toBe(false)
            expect(scheduler.activeVBlankConsumerCount).toEqual(0)
        } finally {
            scheduler.dispose()
            expect(scheduler.isDisposed).toBe(true)
        }

    }


    it("testUndecoratedNcHitTestShrinksTopRightResizeBorderOverWindowControls") {

        expect(Win32NativeWindowHost.hitTestUndecoratedRect(
                left = 0, top = 0, right = 800, bottom = 600,
                screenX = 400, screenY = 4,
                resizable = true, isFullscreenOrMaximized = false
            )).toEqual(HTTOP)
        expect(Win32NativeWindowHost.hitTestUndecoratedRect(
                left = 0, top = 0, right = 800, bottom = 600,
                screenX = 796, screenY = 4,
                resizable = true, isFullscreenOrMaximized = false
            )).toEqual(HTTOPRIGHT)

        expect(Win32NativeWindowHost.hitTestUndecoratedRect(
                left = 0, top = 0, right = 800, bottom = 600,
                screenX = 780, screenY = 4,
                resizable = true, isFullscreenOrMaximized = false,
                borderPx = 6, topBorderPx = 2, rightBorderPx = 2
            )).toEqual(HTCLIENT)
        expect(Win32NativeWindowHost.hitTestUndecoratedRect(
                left = 0, top = 0, right = 800, bottom = 600,
                screenX = 799, screenY = 1,
                resizable = true, isFullscreenOrMaximized = false,
                borderPx = 6, topBorderPx = 2, rightBorderPx = 2
            )).toEqual(HTTOPRIGHT)

    }


    it("testWin32StyledSliderStyledComponentZIndexPointerEventsWhileRangeSliderUsesTrackBar") {
        memScoped {
                val prevVisual = Win32NativeWindowHost.visualTestMode
                val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
                val prevFactory = GenericUI.activeFactory
                val prevApp = Application.current
                Win32NativeWindowHost.visualTestMode = true
                WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
                Application.current = null
                val factory = WindowsNativeFactory()
                GenericUI.initialize(factory)

                // 1. Factory creates retained WindowsStyledComponentNativeImpl
                val styledCompImpl = factory.createStyledComponent("seek-bar-preload", "div")
                expect(styledCompImpl is WindowsStyledComponentNativeImpl).toBe(true)
                expect(styledCompImpl is DesktopStyledComponentNativeImpl<*>).toBe(true)

                // 2. Host StyledSlider, StyledComponent, and RangeSlider in a shown Window so Components realize native impls
                val sliderComp = StyledSlider(min = 0.0, max = 100.0, value = 40.0, step = 1.0)
                val progressLeaf = StyledComponent().apply {
                    style.apply {
                        width = CssLength.px(200)
                        height = CssLength.px(4)
                        zIndex = 3
                        pointerEvents = CssPointerEvents.NONE
                        cursor = CssCursor.NONE
                        backgroundColor = RgbaColor(240, 30, 30, 255)
                    }
                }
                val rangeSliderComp = RangeSlider(minValue = 50.0, maxValue = 100.0, min = 0.0, max = 100.0)
                val hostRootComp = Container("div").apply {
                    addChild(sliderComp)
                    addChild(progressLeaf)
                    addChild(rangeSliderComp)
                }
                val hostWindow = Window(title = "Slider & SeekBar Test Host", initialSize = Size(640, 240)).apply {
                    setContent(hostRootComp)
                }

                val trackImpl = WindowsStyledButtonNativeImpl()
                val knobImpl = WindowsStyledButtonNativeImpl()

                try {
                    hostWindow.show(factory)
                    Win32NativeWindowHost.pumpVisualWindowEvents(16L)

                    val sliderRootImpl = sliderComp.ensureNativeImpl()
                    expect(sliderRootImpl is WindowsStyledContainerNativeImpl).toBe(true)
                    val sliderWidget = (sliderRootImpl as DesktopBaseNativeImpl<*>).nativeWidget
                    expect(sliderWidget.children.mapNotNull { it.attributes["nativeImpl"] }.any { it is WindowsStyledComponentNativeImpl }).toBe(true)

                    val hostContainer = hostRootComp.ensureNativeImpl() as WindowsContainerNativeImpl
                    val progressImpl = progressLeaf.ensureNativeImpl() as WindowsStyledComponentNativeImpl
                    val nativeRangeSlider = rangeSliderComp.ensureNativeImpl() as WindowsRangeSliderNativeImpl

                    trackImpl.setAttribute("zIndex", "1")
                    knobImpl.setAttribute("zIndex", "4")

                    hostContainer.addChildNative(trackImpl)
                    hostContainer.addChildNative(knobImpl)

                    val hostHwnd = (hostContainer.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                    val trackHwnd = (trackImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                    val progressHwnd = (progressImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                    val knobHwnd = (knobImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                    val rangeHwnd = (nativeRangeSlider.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!

                    (sliderRootImpl as DesktopBaseNativeImpl<*>).setBounds(Rect(10, 100, 300, 28))
                    trackImpl.setBounds(Rect(40, 48, 400, 4))
                    progressImpl.setBounds(Rect(40, 48, 200, 4))
                    knobImpl.setBounds(Rect(233, 43, 14, 14))
                    nativeRangeSlider.setBounds(Rect(10, 8, 400, 28))
                    Win32ControlMessageRouter.layoutChildrenBatch(
                        hostHwnd,
                        listOf(sliderRootImpl, trackImpl, progressImpl, knobImpl, nativeRangeSlider)
                    )

                    // 3. Direct StyledComponent keeps exact 4px CSS height, cursor: none, and HTTRANSPARENT WM_NCHITTEST
                    val pr = alloc<RECT>()
                    expect(GetWindowRect(progressHwnd, pr.ptr) != 0).toBe(true)
                    expect(pr.bottom - pr.top).toEqual(4)
                    expect(progressImpl.nativeWidget.attributes["cursor"]).toEqual("none")
                    expect(progressImpl.nativeWidget.isSelfPointerEventsNone()).toBe(true)
                    expect(SendMessageW(progressHwnd, WM_NCHITTEST.toUInt(), 0uL, 0L)).toEqual(HTTRANSPARENT.toLong())

                    // 4. ChildWindowFromPointEx skips pointer-events: none zIndex=3 overlay -> hits zIndex=1 track, while zIndex=4 knob wins
                    val hitTrack = Win32ControlMessageRouter.findDeepestHitChildHwnd(hostHwnd, 120, 50)
                    expect(hitTrack).toEqual(trackHwnd)

                    val hitKnob = Win32ControlMessageRouter.findDeepestHitChildHwnd(hostHwnd, 238, 50)
                    expect(hitKnob).toEqual(knobHwnd)

                    // 5. Base GenericUI RangeSlider stays on genuine ComCtl32 TrackBar HWND
                    expect(readWin32ClassName(rangeHwnd)).toEqual("msctls_trackbar32")
                    expect(nativeRangeSlider.nativeWidget.attributes["seekBarLastRenderedMode"]).toBeNull()
                } finally {
                    knobImpl.dispose()
                    trackImpl.dispose()
                    hostWindow.close()
                    Win32NativeWindowHost.closeAllVisualWindows()
                    Win32NativeWindowHost.visualTestMode = prevVisual
                    WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
                    Application.current = prevApp
                    GenericUI.activeFactory = prevFactory
                }
            }
    }


    it("testWin32DropdownRetainsItemsAndDispatchesPopupSelection") {

        val dropdown = WindowsDropdownNativeImpl()
        try {
            val items = listOf("a" to "Audio Track", "s" to "Subtitles")
            dropdown.setItems(items)
            expect(dropdown.getDropdownItems()).toEqual(items)

            var selected: String? = null
            dropdown.setOnItemSelected { selected = it }
            dropdown.notifyDropdownItemSelected("s")
            expect(selected).toEqual("s")
        } finally {
            dropdown.dispose()
        }

    }


    it("testDirect2dBackdropBlurSkipsZeroOpacityAndBlendsHalfOpacity") {

        val w = 80
        val h = 40
        fun makeSplitBuffer(): IntArray = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < w / 2) 0xFFE01010.toInt() else 0xFF1010E0.toInt()
        }
        val filter = CssFilter(blur = CssLength.px(12f))

        val zeroBuf = makeSplitBuffer()
        val expectedZero = makeSplitBuffer()
        expect(Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
                filter = filter,
                argbPixels = zeroBuf,
                bufferWidth = w,
                bufferHeight = h,
                regionX = 4,
                regionY = 4,
                regionWidth = w - 8,
                regionHeight = h - 8,
                cornerRadiusPx = 0f,
                opacity = 0f
            )).toBe(true)
        expect(zeroBuf.contentEquals(expectedZero)).toBe(true)

        val halfBuf = makeSplitBuffer()
        val fullBuf = makeSplitBuffer()
        expect(Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
                filter = filter,
                argbPixels = halfBuf,
                bufferWidth = w,
                bufferHeight = h,
                regionX = 4,
                regionY = 4,
                regionWidth = w - 8,
                regionHeight = h - 8,
                cornerRadiusPx = 0f,
                opacity = 0.5f
            )).toBe(true)
        expect(Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
                filter = filter,
                argbPixels = fullBuf,
                bufferWidth = w,
                bufferHeight = h,
                regionX = 4,
                regionY = 4,
                regionWidth = w - 8,
                regionHeight = h - 8,
                cornerRadiusPx = 0f,
                opacity = 1.0f
            )).toBe(true)
        val seamIdx = (h / 2) * w + (w / 2 - 2)
        expect(fullBuf[seamIdx]).not.toEqual(expectedZero[seamIdx])
        expect(halfBuf[seamIdx]).not.toEqual(expectedZero[seamIdx])
        expect(halfBuf[seamIdx]).not.toEqual(fullBuf[seamIdx])

    }
}
