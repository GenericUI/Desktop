package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.window.WindowAspectRatioHelper
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingWindowAspectRatioAndAlwaysOnTopSuite: JestSuiteNode = jestSuite("SwingWindowAspectRatioAndAlwaysOnTopTest") {

    it("alwaysOnTopTogglesFrame") {

        val impl = SwingWindowImpl()
        try {
            expect(impl.isAlwaysOnTop()).toBe(false)
            if (!GraphicsEnvironment.isHeadless()) {
                expect(impl.jFrame?.isAlwaysOnTop == true).toBe(false)
            }

            impl.setAlwaysOnTop(true)
            expect(impl.isAlwaysOnTop()).toBe(true)
            expect(impl.nativeWidget.getClientProperty("alwaysOnTop")).toEqual(true)
            if (!GraphicsEnvironment.isHeadless()) {
                expect(impl.jFrame?.isAlwaysOnTop == true).toBe(true)
            }

            impl.setAlwaysOnTop(false)
            expect(impl.isAlwaysOnTop()).toBe(false)
            expect(impl.nativeWidget.getClientProperty("alwaysOnTop")).toEqual(false)
            if (!GraphicsEnvironment.isHeadless()) {
                expect(impl.jFrame?.isAlwaysOnTop == true).toBe(false)
            }
        } finally {
            impl.closeWindow()
        }

    }


    it("aspectRatioEnforcesClientSizeAccountingForInsetsAndClearsInMaximizedAndFullscreen") {

        val impl = SwingWindowImpl()
        try {
            val sixteenByNine = 16.0 / 9.0
            expect(impl.getAspectRatio()).toBeNull()

            impl.setAspectRatio(sixteenByNine)
            expect(impl.getAspectRatio()).toEqual(sixteenByNine)
            expect(impl.nativeWidget.getClientProperty("aspectRatio")).toEqual(sixteenByNine)

            // Programmatic setWindowSize clamps client size in NORMAL state
            impl.setWindowSize(Size(1600, 1000))
            expect(impl.getWindowSize()).toEqual(Size(1600, 900))

            // Simulate user dragging bottom/height outward beyond 2px tolerance with non-zero frame insets
            val resizedClient = impl.handleHostFrameResized(
                outerWidth = 1600 + 16,
                outerHeight = 1100 + 38,
                insetsLeft = 8,
                insetsTop = 30,
                insetsRight = 8,
                insetsBottom = 8,
                extendedState = JFrame.NORMAL
            )
            expect(WindowAspectRatioHelper.matchesAspectRatio(resizedClient, sixteenByNine, tolerancePx = 2)).toBe(true)
            expect(impl.getWindowSize()).toEqual(resizedClient)

            // Small <= 2px rounding jitter is tolerated without extra resize
            val tolerated = impl.handleHostFrameResized(
                outerWidth = resizedClient.width + 16,
                outerHeight = resizedClient.height + 1 + 38,
                insetsLeft = 8,
                insetsTop = 30,
                insetsRight = 8,
                insetsBottom = 8,
                extendedState = JFrame.NORMAL
            )
            expect(tolerated).toEqual(Size(resizedClient.width, resizedClient.height + 1))

            // Maximized state ignores aspect clamping so window can fill the monitor work area freely
            impl.setWindowState(WindowState.MAXIMIZED)
            val maxClient = impl.handleHostFrameResized(
                outerWidth = 1920 + 16,
                outerHeight = 1200 + 38,
                insetsLeft = 8,
                insetsTop = 30,
                insetsRight = 8,
                insetsBottom = 8,
                extendedState = JFrame.MAXIMIZED_BOTH
            )
            expect(maxClient).toEqual(Size(1920, 1200))
            expect(impl.getWindowState()).toEqual(WindowState.MAXIMIZED)

            // Restoring from MAXIMIZED to NORMAL re-applies 16:9 clamping
            impl.setWindowState(WindowState.NORMAL)
            val restoredClient = impl.handleHostFrameResized(
                outerWidth = 1600 + 16,
                outerHeight = 1000 + 38,
                insetsLeft = 8,
                insetsTop = 30,
                insetsRight = 8,
                insetsBottom = 8,
                extendedState = JFrame.NORMAL
            )
            expect(impl.getWindowState()).toEqual(WindowState.NORMAL)
            expect(WindowAspectRatioHelper.matchesAspectRatio(restoredClient, sixteenByNine, tolerancePx = 2)).toBe(true)

            // Fullscreen leaves display dimensions unconstrained and restores clamping upon exit
            impl.setFullscreen(true)
            impl.setWindowSize(Size(2560, 1600))
            expect(impl.getWindowSize()).toEqual(Size(2560, 1600))

            impl.setFullscreen(false)
            expect(impl.getWindowState()).toEqual(WindowState.NORMAL)
            expect(WindowAspectRatioHelper.matchesAspectRatio(impl.getWindowSize(), sixteenByNine, tolerancePx = 2)).toBe(true)
        } finally {
            impl.closeWindow()
        }

    }


    it("invalidAspectRatioThrowsIllegalArgument") {

        val impl = SwingWindowImpl()
        try {
            var caughtFailure1: Throwable? = null
            try {
                impl.setAspectRatio(0.0)
            } catch (t: Throwable) {
                caughtFailure1 = t
            }
            expect(caughtFailure1 is IllegalArgumentException).toBe(true)
            var caughtFailure2: Throwable? = null
            try {
                impl.setAspectRatio(-1.0)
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
        } finally {
            impl.closeWindow()
        }

    }
}
