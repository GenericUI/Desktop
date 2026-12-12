package com.nexustools.genericui.desktop

import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.shell.DesktopWindowNativeImpl
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.window.WindowAspectRatioHelper
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val desktopWindowAspectRatioAndAlwaysOnTopSuite: JestSuiteNode = jestSuite("DesktopWindowAspectRatioAndAlwaysOnTopTest") {

    it("alwaysOnTopTogglesStateAndAttribute") {

        val widget = DesktopNativeWidget("TestToolkit", "TestWindow")
        val impl = DesktopWindowNativeImpl(widget)

        expect(impl.isAlwaysOnTop()).toBe(false)

        impl.setAlwaysOnTop(true)
        expect(impl.isAlwaysOnTop()).toBe(true)
        expect(widget.attributes["alwaysOnTop"]).toEqual(true)

        impl.setAlwaysOnTop(false)
        expect(impl.isAlwaysOnTop()).toBe(false)
        expect(widget.attributes["alwaysOnTop"]).toEqual(false)

    }


    it("aspectRatioClampsNormalWindowSizeAndAllowsUnconstrainedMaximizedAndFullscreen") {

        val widget = DesktopNativeWidget("TestToolkit", "TestWindow")
        val impl = DesktopWindowNativeImpl(widget)
        val sixteenByNine = 16.0 / 9.0

        expect(impl.getAspectRatio()).toBeNull()

        impl.setAspectRatio(sixteenByNine)
        expect(impl.getAspectRatio()).toEqual(sixteenByNine)
        expect(widget.attributes["aspectRatio"]).toEqual(sixteenByNine)

        impl.setWindowSize(Size(1600, 1000))
        expect(impl.getWindowSize()).toEqual(Size(1600, 900))
        expect(WindowAspectRatioHelper.matchesAspectRatio(impl.getWindowSize(), sixteenByNine, tolerancePx = 2)).toBe(true)

        // Respect minWindowSize together with aspect ratio while in NORMAL state
        impl.setMinWindowSize(Size(800, 600))
        impl.setWindowSize(Size(800, 600))
        val minConstrained = impl.getWindowSize()
        expect(minConstrained.width >= 800).toBe(true)
        expect(minConstrained.height >= 600).toBe(true)
        expect(WindowAspectRatioHelper.matchesAspectRatio(minConstrained, sixteenByNine, tolerancePx = 2)).toBe(true)

        // Maximized fills display freely without aspect clamping
        impl.setWindowState(WindowState.MAXIMIZED)
        impl.setWindowSize(Size(1920, 1200))
        expect(impl.getWindowSize()).toEqual(Size(1920, 1200))

        // Fullscreen fills display freely without aspect clamping
        impl.setFullscreen(true)
        impl.setWindowSize(Size(2560, 1600))
        expect(impl.getWindowSize()).toEqual(Size(2560, 1600))

        // Returning to NORMAL restores clamping
        impl.setFullscreen(false)
        impl.setWindowState(WindowState.NORMAL)
        impl.setWindowSize(Size(1920, 1200))
        expect(impl.getWindowSize()).toEqual(Size(1920, 1080))

        // Clearing aspect ratio removes constraint and attribute
        impl.setAspectRatio(null)
        expect(impl.getAspectRatio()).toBeNull()
        expect(widget.attributes["aspectRatio"]).toBeNull()
        impl.setWindowSize(Size(1400, 950))
        expect(impl.getWindowSize()).toEqual(Size(1400, 950))

    }


    it("invalidAspectRatioThrowsIllegalArgument") {

        val impl = DesktopWindowNativeImpl(DesktopNativeWidget("TestToolkit", "TestWindow"))
        var caughtFailure1: Throwable? = null
        try {
            impl.setAspectRatio(0.0)
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is IllegalArgumentException).toBe(true)
        var caughtFailure2: Throwable? = null
        try {
            impl.setAspectRatio(-16.0 / 9.0)
        } catch (t: Throwable) {
            caughtFailure2 = t
        }
        expect(caughtFailure2 is IllegalArgumentException).toBe(true)
        var caughtFailure3: Throwable? = null
        try {
            impl.setAspectRatio(Double.NaN)
        } catch (t: Throwable) {
            caughtFailure3 = t
        }
        expect(caughtFailure3 is IllegalArgumentException).toBe(true)
        var caughtFailure4: Throwable? = null
        try {
            impl.setAspectRatio(Double.POSITIVE_INFINITY)
        } catch (t: Throwable) {
            caughtFailure4 = t
        }
        expect(caughtFailure4 is IllegalArgumentException).toBe(true)

    }
}
