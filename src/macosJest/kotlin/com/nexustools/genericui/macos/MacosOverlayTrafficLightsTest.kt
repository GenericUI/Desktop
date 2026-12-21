@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.window.OverlayTitleBarChromeState
import com.nexustools.genericui.window.WindowChromePreference
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.AppKit.NSWindowStyleMaskClosable
import platform.AppKit.NSWindowStyleMaskMiniaturizable
import platform.AppKit.NSWindowStyleMaskResizable
import platform.AppKit.NSWindowStyleMaskTitled
import platform.Foundation.NSMakeRect

@JestSuite
val macosOverlayTrafficLightsSuite: JestSuiteNode = jestSuite("MacosOverlayTrafficLights") {
    it("uses borderless square styleMask for CUSTOM_OVERLAY_CHROME windows") {
        val impl = MacosWindowNativeImpl()
        impl.setWindowChromePreference(WindowChromePreference.CUSTOM_OVERLAY_CHROME)
        val mask = impl.nativeWidget.styleMask
        expect((mask and MacosViewHandle.NSWindowStyleMaskTitled) == 0L).toBe(true)
        expect((mask and MacosViewHandle.NSWindowStyleMaskClosable) != 0L).toBe(true)
        expect((mask and MacosViewHandle.NSWindowStyleMaskResizable) != 0L).toBe(true)
        impl.dispose()
    }

    it("hosts genuine standardWindowButtons, preserves system zoom trackingAreas, and handles fade and fullscreen hide") {
        val win = MacosHostWindow(
            contentRect = NSMakeRect(0.0, 0.0, 640.0, 360.0),
            styleMask = NSWindowStyleMaskBorderless or
                NSWindowStyleMaskClosable or
                NSWindowStyleMaskMiniaturizable or
                NSWindowStyleMaskResizable,
            backing = NSBackingStoreBuffered,
            defer = false
        )
        val view = MacosNativeOverlayTrafficLightsView(win)
        win.contentView?.addSubview(view)
        try {
            // Genuine standard buttons created
            expect(view.closeButton != null).toBe(true)
            expect(view.minimizeButton != null).toBe(true)
            expect(view.zoomButton != null).toBe(true)

            // zoomButton native tracking areas preserved untouched so the system zoom popover works natively
            expect(view.zoomButton!!.trackingAreas.isNotEmpty()).toBe(true)

            // Regular overlay: all 3 visible
            view.applyChromeState(
                state = OverlayTitleBarChromeState(
                    visible = true,
                    alpha = 1f,
                    transitionDurationMs = 0,
                    heightPx = 28,
                    showClose = true,
                    showMinimize = true,
                    showMaximize = true,
                    titleText = "Overlay",
                    isFullscreen = false
                ),
                windowWidth = 640.0,
                isRtl = false
            )
            expect(view.isHidden()).toBe(false)
            expect(view.closeButton!!.isHidden()).toBe(false)
            expect(view.minimizeButton!!.isHidden()).toBe(false)
            expect(view.zoomButton!!.isHidden()).toBe(false)
            expect(view.zoomButton!!.trackingAreas.isNotEmpty()).toBe(true)

            // PiP mode: close only
            view.applyChromeState(
                state = OverlayTitleBarChromeState(
                    visible = true,
                    alpha = 1f,
                    transitionDurationMs = 0,
                    heightPx = 28,
                    showClose = true,
                    showMinimize = false,
                    showMaximize = false,
                    titleText = "PiP",
                    isFullscreen = false
                ),
                windowWidth = 320.0,
                isRtl = false
            )
            expect(view.closeButton!!.isHidden()).toBe(false)
            expect(view.minimizeButton!!.isHidden()).toBe(true)
            expect(view.zoomButton!!.isHidden()).toBe(true)

            // Hidden when visible = false / alpha = 0
            view.applyChromeState(
                state = OverlayTitleBarChromeState(
                    visible = false,
                    alpha = 0f,
                    transitionDurationMs = 0,
                    heightPx = 28,
                    showClose = true,
                    showMinimize = true,
                    showMaximize = true,
                    titleText = "Overlay",
                    isFullscreen = false
                ),
                windowWidth = 640.0,
                isRtl = false
            )
            expect(view.isHidden()).toBe(true)

            // Hidden in fullscreen even when visible = true
            view.applyChromeState(
                state = OverlayTitleBarChromeState(
                    visible = true,
                    alpha = 1f,
                    transitionDurationMs = 0,
                    heightPx = 28,
                    showClose = true,
                    showMinimize = true,
                    showMaximize = true,
                    titleText = "Overlay",
                    isFullscreen = true
                ),
                windowWidth = 640.0,
                isRtl = false
            )
            expect(view.isHidden()).toBe(true)

            // Repeated identical applyChromeState is a no-op (does not churn fadeGeneration)
            val genBefore = view.currentFadeGeneration
            view.applyChromeState(
                state = OverlayTitleBarChromeState(
                    visible = true,
                    alpha = 1f,
                    transitionDurationMs = 0,
                    heightPx = 28,
                    showClose = true,
                    showMinimize = true,
                    showMaximize = true,
                    titleText = "Overlay",
                    isFullscreen = true
                ),
                windowWidth = 640.0,
                isRtl = false
            )
            expect(view.currentFadeGeneration).toBe(genBefore)

            // Repeated updateTrackingAreas() on same window preserves groupTrackingArea
            val areaBefore = view.currentGroupTrackingArea
            view.updateTrackingAreas()
            expect(view.currentGroupTrackingArea === areaBefore).toBe(true)

            // MacosWindowRootView treats MacosNativeOverlayTrafficLightsView as a window control
            val rootView = MacosWindowRootView(windowKey = 1L, frameRect = NSMakeRect(0.0, 0.0, 640.0, 360.0))
            expect(rootView.isWindowControlHitViewInternal(view)).toBe(true)

            // hasActiveAuxiliaryPopoverWindow detects visible attached child window
            expect(hasActiveAuxiliaryPopoverWindow(win)).toBe(false)
            val childWin = MacosHostWindow(
                contentRect = NSMakeRect(10.0, 10.0, 180.0, 120.0),
                styleMask = NSWindowStyleMaskBorderless,
                backing = NSBackingStoreBuffered,
                defer = false
            )
            try {
                win.addChildWindow(childWin, ordered = platform.AppKit.NSWindowAbove)
                childWin.orderFront(null)
                expect(hasActiveAuxiliaryPopoverWindow(win)).toBe(true)
                childWin.orderOut(null)
                win.removeChildWindow(childWin)
                expect(hasActiveAuxiliaryPopoverWindow(win)).toBe(false)
            } finally {
                childWin.close()
            }
        } finally {
            view.dispose()
            win.close()
        }
    }
}
