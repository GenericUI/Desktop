@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.window.OverlayTitleBarChromeState
import com.nexustools.genericui.window.WindowChromePreference
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.useContents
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

    it("preserves underlying MacosContainerView hover when hovering over overlay traffic light buttons") {
        val win = MacosHostWindow(
            contentRect = NSMakeRect(0.0, 0.0, 640.0, 360.0),
            styleMask = NSWindowStyleMaskBorderless or
                NSWindowStyleMaskClosable or
                NSWindowStyleMaskMiniaturizable or
                NSWindowStyleMaskResizable,
            backing = NSBackingStoreBuffered,
            defer = false
        )
        val rootView = MacosWindowRootView(windowKey = 2L, frameRect = NSMakeRect(0.0, 0.0, 640.0, 360.0))
        win.contentView = rootView

        var leaveCount = 0
        val containerImpl = MacosContainerNativeImpl(MacosViewHandle("NSView"))
        val containerView = MacosContainerView(containerImpl, NSMakeRect(0.0, 0.0, 640.0, 360.0))
        containerImpl.setOnPointerLeave {
            leaveCount++
        }
        rootView.addSubview(containerView)

        val tl = MacosNativeOverlayTrafficLightsView(win)
        rootView.addSubview(tl)
        tl.applyChromeState(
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

        try {
            expect(rootView.isDescendantOfOverlayTrafficLights(tl)).toBe(true)
            expect(rootView.isDescendantOfOverlayTrafficLights(tl.closeButton)).toBe(true)
            expect(rootView.isDescendantOfOverlayTrafficLights(tl.minimizeButton)).toBe(true)
            expect(rootView.isDescendantOfOverlayTrafficLights(tl.zoomButton)).toBe(true)

            // Hover over empty area of the container first
            rootView.reconcileHoverForClientPoint(200.0, 120.0, event = null)
            expect(containerView.hoverInteractionController.isHovered).toBe(true)

            // Move directly onto closeButton, minimizeButton, zoomButton
            val buttons = listOfNotNull(tl.closeButton, tl.minimizeButton, tl.zoomButton)
            for (btn in buttons) {
                val (bx, by) = btn.frame.useContents {
                    (origin.x + size.width / 2.0) to (origin.y + size.height / 2.0)
                }
                rootView.reconcileHoverForClientPoint(bx, by, event = null)
                expect(containerView.hoverInteractionController.isHovered).toBe(true)
            }
            expect(leaveCount).toBe(0)
        } finally {
            tl.dispose()
            containerImpl.dispose()
            win.close()
        }
    }

    it("does not re-attach traffic lights or churn tracking areas across repeated syncOverlayTitleBarChrome calls") {
        val impl = MacosWindowNativeImpl()
        impl.setWindowChromePreference(WindowChromePreference.CUSTOM_OVERLAY_CHROME)
        val winKey = impl.nativeWidget.nativePointer
        val state = OverlayTitleBarChromeState(
            visible = true,
            alpha = 1f,
            transitionDurationMs = 0,
            heightPx = 28,
            showClose = true,
            showMinimize = true,
            showMaximize = true,
            titleText = "Overlay",
            isFullscreen = false
        )
        try {
            MacosNativeWindowHost.syncOverlayTitleBarChrome(impl, state)
            val session = MacosNativeWindowHost.sessionsForTest()[winKey]
            val tl = session?.overlayTrafficLightsView
            if (session != null && tl != null) {
                expect(isSameObjcObject(tl.superview, session.rootView)).toBe(true)
                val areaBefore = tl.currentGroupTrackingArea
                val genBefore = tl.currentFadeGeneration
                repeat(20) {
                    MacosNativeWindowHost.syncOverlayTitleBarChrome(impl, state)
                }
                expect(isSameObjcObject(tl.superview, session.rootView)).toBe(true)
                expect(tl.currentGroupTrackingArea === areaBefore).toBe(true)
                expect(tl.currentFadeGeneration).toBe(genBefore)
            }
        } finally {
            impl.dispose()
        }
    }

    it("keeps in-flight fade generation stable across repeated applyChromeState calls to the same target") {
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
            val baseGen = view.currentFadeGeneration
            view.applyChromeState(
                state = OverlayTitleBarChromeState(
                    visible = true,
                    alpha = 1f,
                    transitionDurationMs = 220,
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
            val inFlightGen = view.currentFadeGeneration
            expect(inFlightGen > baseGen).toBe(true)

            // Repeat with transitionDurationMs = 0 and transitionDurationMs = 220 to the same target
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
            expect(view.currentFadeGeneration).toBe(inFlightGen)

            view.applyChromeState(
                state = OverlayTitleBarChromeState(
                    visible = true,
                    alpha = 1f,
                    transitionDurationMs = 220,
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
            expect(view.currentFadeGeneration).toBe(inFlightGen)
        } finally {
            view.dispose()
            win.close()
        }
    }

    it("does not clear hovered views during reconcileHoverAtLastKnownPoint while auxiliary popover window is visible") {
        val win = MacosHostWindow(
            contentRect = NSMakeRect(0.0, 0.0, 640.0, 360.0),
            styleMask = NSWindowStyleMaskBorderless or
                NSWindowStyleMaskClosable or
                NSWindowStyleMaskMiniaturizable or
                NSWindowStyleMaskResizable,
            backing = NSBackingStoreBuffered,
            defer = false
        )
        val rootView = MacosWindowRootView(windowKey = 3L, frameRect = NSMakeRect(0.0, 0.0, 640.0, 360.0))
        win.contentView = rootView

        var leaveCount = 0
        val containerImpl = MacosContainerNativeImpl(MacosViewHandle("NSView"))
        val containerView = MacosContainerView(containerImpl, NSMakeRect(0.0, 0.0, 640.0, 360.0))
        containerImpl.setOnPointerLeave {
            leaveCount++
        }
        rootView.addSubview(containerView)

        val childWin = MacosHostWindow(
            contentRect = NSMakeRect(10.0, 10.0, 180.0, 120.0),
            styleMask = NSWindowStyleMaskBorderless,
            backing = NSBackingStoreBuffered,
            defer = false
        )
        try {
            win.orderFront(null)
            rootView.reconcileHoverForClientPoint(100.0, 100.0, event = null)
            expect(containerView.hoverInteractionController.isHovered).toBe(true)

            win.addChildWindow(childWin, ordered = platform.AppKit.NSWindowAbove)
            childWin.orderFront(null)
            expect(hasActiveAuxiliaryPopoverWindow(win)).toBe(true)

            rootView.reconcileHoverAtLastKnownPoint()
            expect(containerView.hoverInteractionController.isHovered).toBe(true)
            expect(leaveCount).toBe(0)

            childWin.orderOut(null)
            win.removeChildWindow(childWin)
        } finally {
            childWin.close()
            containerImpl.dispose()
            win.close()
        }
    }

    it("performClose closes borderless host windows instead of being an AppKit no-op") {
        val plainWin = MacosHostWindow(
            contentRect = NSMakeRect(0.0, 0.0, 320.0, 200.0),
            styleMask = NSWindowStyleMaskBorderless or NSWindowStyleMaskClosable,
            backing = NSBackingStoreBuffered,
            defer = false,
            isUndecoratedHostWindow = true
        )
        plainWin.releasedWhenClosed = false
        plainWin.orderFront(null)
        plainWin.performClose(null)
        expect(plainWin.isVisible()).toBe(false)

        val impl = MacosWindowNativeImpl()
        impl.setWindowChromePreference(WindowChromePreference.CUSTOM_OVERLAY_CHROME)
        val win = impl.nativeWidget as? MacosHostWindow
        expect(win != null).toBe(true)
        if (win != null) {
            win.releasedWhenClosed = false
            win.orderFront(null)
            win.performClose(null)
            expect(win.isVisible()).toBe(false)
        }
        impl.dispose()
    }
}
