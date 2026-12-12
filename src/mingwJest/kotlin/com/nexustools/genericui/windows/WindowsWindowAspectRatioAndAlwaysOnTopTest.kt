@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.window.WindowAspectRatioHelper
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toLong
import platform.windows.GetClientRect
import platform.windows.GetWindowLongW
import platform.windows.GetWindowRect
import platform.windows.GWL_EXSTYLE
import platform.windows.RECT
import platform.windows.SendMessageW
import platform.windows.WMSZ_BOTTOM
import platform.windows.WMSZ_BOTTOMRIGHT
import platform.windows.WMSZ_RIGHT
import platform.windows.WMSZ_TOPLEFT
import platform.windows.WM_SIZING
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val windowsWindowAspectRatioAndAlwaysOnTopSuite: JestSuiteNode = jestSuite("WindowsWindowAspectRatioAndAlwaysOnTopTest") {

    it("alwaysOnTopUpdatesExStyleAndStateModel") {

        val impl = WindowsWindowNativeImpl()
        expect(impl.isAlwaysOnTop()).toBe(false)
        expect(impl.nativeWidget.dwExStyle and Win32HwndHandle.WS_EX_TOPMOST).toEqual(0L)

        impl.setAlwaysOnTop(true)
        expect(impl.isAlwaysOnTop()).toBe(true)
        expect((impl.nativeWidget.dwExStyle and Win32HwndHandle.WS_EX_TOPMOST) != 0L).toBe(true)
        expect(impl.nativeWidget.attributes["alwaysOnTop"]).toEqual(true)

        impl.setAlwaysOnTop(false)
        expect(impl.isAlwaysOnTop()).toBe(false)
        expect(impl.nativeWidget.dwExStyle and Win32HwndHandle.WS_EX_TOPMOST).toEqual(0L)
        expect(impl.nativeWidget.attributes["alwaysOnTop"]).toEqual(false)

    }


    it("syncHostWindowStateAndSizeEnforcesNormalAspectRatioAndAllowsUnconstrainedMaximizedAndFullscreen") {

        val impl = WindowsWindowNativeImpl()
        val sixteenByNine = 16.0 / 9.0

        expect(impl.getAspectRatio()).toBeNull()
        impl.setAspectRatio(sixteenByNine)
        expect(impl.getAspectRatio()).toEqual(sixteenByNine)

        impl.setWindowSize(Size(1600, 1000))
        expect(impl.getWindowSize()).toEqual(Size(1600, 900))

        // Maximized keeps full work-area bounds unconstrained
        impl.syncHostWindowStateAndSize(
            widthPx = 1920,
            heightPx = 1200,
            fullscreenNow = false,
            zoomedNow = true,
            iconicNow = false
        )
        expect(impl.getWindowState()).toEqual(WindowState.MAXIMIZED)
        expect(impl.getWindowSize()).toEqual(Size(1920, 1200))

        // Fullscreen keeps full monitor bounds unconstrained
        impl.syncHostWindowStateAndSize(
            widthPx = 2560,
            heightPx = 1600,
            fullscreenNow = true,
            zoomedNow = false,
            iconicNow = false
        )
        expect(impl.getWindowState()).toEqual(WindowState.FULLSCREEN)
        expect(impl.isFullscreen()).toBe(true)
        expect(impl.getWindowSize()).toEqual(Size(2560, 1600))

        // Restoring to NORMAL re-applies 16:9 constraint
        impl.syncHostWindowStateAndSize(
            widthPx = 1280,
            heightPx = 900,
            fullscreenNow = false,
            zoomedNow = false,
            iconicNow = false
        )
        expect(impl.getWindowState()).toEqual(WindowState.NORMAL)
        expect(impl.isFullscreen()).toBe(false)
        expect(impl.getWindowSize()).toEqual(Size(1280, 720))

        impl.setAspectRatio(null)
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

    }


    it("adjustRectForAspectRatioRespectsNonClientChromeDraggedEdgesAndMinTrack") {
        memScoped {
                val frameW = 16
                val frameH = 39
                val ratio = 16.0 / 9.0
                val rect = alloc<RECT>()

                // Right-edge drag keeps left & top anchored and adjusts height to 16:9 client area
                rect.left = 100
                rect.top = 100
                rect.right = 100 + 1600 + frameW
                rect.bottom = 100 + 1000 + frameH
                Win32NativeWindowHost.adjustRectForAspectRatio(
                    rect = rect,
                    edge = WMSZ_RIGHT,
                    frameW = frameW,
                    frameH = frameH,
                    currentClientW = 1280,
                    currentClientH = 720,
                    minTrackW = 320 + frameW,
                    minTrackH = 180 + frameH,
                    aspectRatio = ratio
                )
                expect(rect.left).toEqual(100)
                expect(rect.top).toEqual(100)
                expect((rect.right - rect.left) - frameW).toEqual(1600)
                expect((rect.bottom - rect.top) - frameH).toEqual(900)

                // Bottom-edge drag preserves height and adjusts width to 16:9 client area
                rect.left = 100
                rect.top = 100
                rect.right = 100 + 1000 + frameW
                rect.bottom = 100 + 900 + frameH
                Win32NativeWindowHost.adjustRectForAspectRatio(
                    rect = rect,
                    edge = WMSZ_BOTTOM,
                    frameW = frameW,
                    frameH = frameH,
                    currentClientW = 1280,
                    currentClientH = 720,
                    minTrackW = 320 + frameW,
                    minTrackH = 180 + frameH,
                    aspectRatio = ratio
                )
                expect((rect.right - rect.left) - frameW).toEqual(1600)
                expect((rect.bottom - rect.top) - frameH).toEqual(900)

                // Top-left corner drag anchors right & bottom and enforces minimum track size
                rect.left = 1500
                rect.top = 1100
                rect.right = 1716
                rect.bottom = 1239
                Win32NativeWindowHost.adjustRectForAspectRatio(
                    rect = rect,
                    edge = WMSZ_TOPLEFT,
                    frameW = frameW,
                    frameH = frameH,
                    currentClientW = 1280,
                    currentClientH = 720,
                    minTrackW = 640 + frameW,
                    minTrackH = 360 + frameH,
                    aspectRatio = ratio
                )
                expect(rect.right).toEqual(1716)
                expect(rect.bottom).toEqual(1239)
                val clientSize = Size((rect.right - rect.left) - frameW, (rect.bottom - rect.top) - frameH)
                expect(clientSize.width >= 640).toBe(true)
                expect(clientSize.height >= 360).toBe(true)
                expect(WindowAspectRatioHelper.matchesAspectRatio(clientSize, ratio, tolerancePx = 2)).toBe(true)
            }
    }


    it("liveWin32HostWindowAppliesTopmostExStyleAndEnforcesWmSizingAspectRatio") {
        memScoped {
                val prevVisualTest = Win32NativeWindowHost.visualTestMode
                Win32NativeWindowHost.visualTestMode = true
                try {
                    val impl = WindowsWindowNativeImpl()
                    impl.setAlwaysOnTop(true)
                    impl.setAspectRatio(16.0 / 9.0)
                    impl.setWindowSize(Size(1280, 720))

                    Win32NativeWindowHost.createAndShowWin32Window(impl, startHidden = true)
                    Win32NativeWindowHost.pumpVisualWindowEvents(32L)

                    val hwnd = Win32NativeWindowHost.activeHwnd
                    if (hwnd != null) {
                        expect((GetWindowLongW(hwnd, GWL_EXSTYLE) and platform.windows.WS_EX_TOPMOST) != 0).toBe(true)

                        impl.setAlwaysOnTop(false)
                        Win32NativeWindowHost.pumpVisualWindowEvents(32L)
                        expect(GetWindowLongW(hwnd, GWL_EXSTYLE) and platform.windows.WS_EX_TOPMOST).toEqual(0)

                        val winRect = alloc<RECT>()
                        val clientRect = alloc<RECT>()
                        expect(GetWindowRect(hwnd, winRect.ptr) != 0).toBe(true)
                        expect(GetClientRect(hwnd, clientRect.ptr) != 0).toBe(true)
                        val frameW = ((winRect.right - winRect.left) - (clientRect.right - clientRect.left)).coerceAtLeast(0)
                        val frameH = ((winRect.bottom - winRect.top) - (clientRect.bottom - clientRect.top)).coerceAtLeast(0)

                        val dragRect = alloc<RECT>()
                        dragRect.left = 100
                        dragRect.top = 100
                        dragRect.right = 100 + 1600 + frameW
                        dragRect.bottom = 100 + 1200 + frameH

                        val sizingResult = SendMessageW(
                            hwnd,
                            WM_SIZING.toUInt(),
                            WMSZ_BOTTOMRIGHT.toULong(),
                            dragRect.ptr.toLong()
                        ).toLong()
                        expect(sizingResult).toEqual(1L)

                        val clampedClient = Size(
                            (dragRect.right - dragRect.left) - frameW,
                            (dragRect.bottom - dragRect.top) - frameH
                        )
                        expect(WindowAspectRatioHelper.matchesAspectRatio(clampedClient, 16.0 / 9.0, tolerancePx = 2)).toBe(true)

                        // While fullscreen, WM_SIZING must not impose windowed aspect clamping
                        Win32NativeWindowHost.setWindowFullscreen(impl, true, null)
                        dragRect.left = 0
                        dragRect.top = 0
                        dragRect.right = 1920 + frameW
                        dragRect.bottom = 1200 + frameH
                        SendMessageW(
                            hwnd,
                            WM_SIZING.toUInt(),
                            WMSZ_BOTTOMRIGHT.toULong(),
                            dragRect.ptr.toLong()
                        )
                        expect(dragRect.right - dragRect.left).toEqual(1920 + frameW)
                        expect(dragRect.bottom - dragRect.top).toEqual(1200 + frameH)
                    }
                } finally {
                    Win32NativeWindowHost.closeAllVisualWindows()
                    Win32NativeWindowHost.visualTestMode = prevVisualTest
                }
            }
    }
}
