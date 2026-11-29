@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.core.DesktopStageOverlaySpec
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import platform.windows.GWL_STYLE
import platform.windows.GetClientRect
import platform.windows.GetWindowLongW
import platform.windows.GetWindowPlacement
import platform.windows.GetWindowRect
import platform.windows.HWND
import platform.windows.InvalidateRect
import platform.windows.IsZoomed
import platform.windows.RECT
import platform.windows.SW_MAXIMIZE
import platform.windows.ShowWindow
import platform.windows.VK_ESCAPE
import platform.windows.WINDOWPLACEMENT
import platform.windows.WS_CAPTION
import platform.windows.WS_POPUP
import platform.windows.WS_THICKFRAME
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect

/**
 * Reproduces "fullscreen does not exit properly — the layout stays fullscreen stuck inside the window frame"
 * on the Win32 backend.
 *
 * Scene: a window whose content is `[sidebar(Library button), videoStack(stage + overlay)]`. The video stack is
 * put into element fullscreen (`AbstractComponent.requestFullscreen()` → `Window.requestElementFullscreen()` →
 * `WindowsWindowNativeImpl.setFullscreenElement()` → `Win32NativeWindowHost.setWindowFullscreen()`), then exited
 * via the component API and via the host `Escape` key handler.
 */

private class FullscreenScene(
    val window: Window,
    val stack: Container,
    val libraryButtonWidget: DesktopNativeWidget,
    val fullscreenButtonWidget: DesktopNativeWidget,
    val fullscreenEvents: MutableList<Boolean>
)
private inline fun withVisualHost(block: (WindowsNativeFactory) -> Unit) {
    val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
    val prevVisualTest = Win32NativeWindowHost.visualTestMode
    WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
    Win32NativeWindowHost.visualTestMode = true
    try {
        val factory = WindowsNativeFactory()
        GenericUI.initialize(factory)
        block(factory)
    } finally {
        Win32NativeWindowHost.closeAllVisualWindows()
        Win32NativeWindowHost.visualTestMode = prevVisualTest
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
    }
}
private fun buildScene(factory: WindowsNativeFactory, useApplicationMainWindow: Boolean): FullscreenScene {
    val root = Container("div", "d-flex flex-column w-100 h-100")
    val sidebar = Container("div", "sidebar")
    val libraryButton = Button("Library")
    sidebar.addChild(libraryButton)
    val stack = Container("div", "video-stack w-100")
    val stage = Container("div", "video-stage")
    val overlay = Container("div", "video-overlay")
    val topHud = Container("div", "top-hud")
    val transportBar = Container("div", "transport-bar")
    val controlsRow = Container("div", "d-flex flex-row")
    val playButton = Button("Play")
    val fullscreenButton = Button("Fullscreen").apply {
        onClick = { stack.toggleFullscreen() }
    }
    controlsRow.addChild(playButton)
    controlsRow.addChild(fullscreenButton)
    transportBar.addChild(controlsRow)
    overlay.addChild(topHud)
    overlay.addChild(transportBar)
    stack.addChild(stage)
    stack.addChild(overlay)
    root.addChild(sidebar)
    root.addChild(stack)

    val window = if (useApplicationMainWindow) {
        Application(root, title = "Fullscreen Exit Test").apply {
            persistMainWindowState = false
        }.mainWindow
    } else {
        Window(title = "Fullscreen Exit Test (secondary)").also { it.setContent(root) }
    }
    window.show(factory)

    val stageWidget = stage.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
    DesktopInteractiveSurfaceSpec(
        surfaceWidth = { 640 },
        surfaceHeight = { 360 },
        swapCount = { 0L },
        defaultAspectRatio = 16f / 9f
    ).attachTo(stageWidget)
    DesktopStageOverlaySpec().attachTo(overlay.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget)

    val events = mutableListOf<Boolean>()
    stack.onFullscreenChanged = { events.add(it) }

    Win32NativeWindowHost.pumpVisualWindowEvents(32L)
    return FullscreenScene(
        window = window,
        stack = stack,
        libraryButtonWidget = libraryButton.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget,
        fullscreenButtonWidget = fullscreenButton.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget,
        fullscreenEvents = events
    )
}
private fun activeHwnd(): HWND {
    val hwnd = Win32NativeWindowHost.activeHwnd
    expect(hwnd).toBeNotNull(); if (hwnd == null) throw AssertionError("Expected hwnd to be non-null")
    return hwnd
}
private fun forceFullClientPaint(hwnd: HWND) {
    InvalidateRect(hwnd, null, 0)
    Win32NativeWindowHost.paintWindow(hwnd)
}
private fun clientSize(hwnd: HWND): Pair<Int, Int> = memScoped {
    val r = alloc<RECT>()
    GetClientRect(hwnd, r.ptr)
    (r.right - r.left) to (r.bottom - r.top)
}
private fun windowRect(hwnd: HWND): List<Int> = memScoped {
    val r = alloc<RECT>()
    GetWindowRect(hwnd, r.ptr)
    listOf(r.left, r.top, r.right, r.bottom)
}
private fun normalPlacementRect(hwnd: HWND): List<Int> = memScoped {
    val wp = alloc<WINDOWPLACEMENT>()
    wp.length = sizeOf<WINDOWPLACEMENT>().toUInt()
    GetWindowPlacement(hwnd, wp.ptr)
    listOf(wp.rcNormalPosition.left, wp.rcNormalPosition.top, wp.rcNormalPosition.right, wp.rcNormalPosition.bottom)
}
private fun hasHitRegionFor(widget: DesktopNativeWidget): Boolean {
    val hwnd = Win32NativeWindowHost.activeHwnd ?: return false
    val childHwnd = (widget as? Win32HwndHandle)?.hwnd ?: return false
    if (platform.windows.IsWindow(childHwnd) == 0 || platform.windows.IsWindowVisible(childHwnd) == 0) return false
    if (platform.windows.GetParent(childHwnd) == Win32ControlMessageRouter.getOrCreateParkingHwnd()) return false
    if (widget.bounds.width <= 0 || widget.bounds.height <= 0) return false
    val pt = memScoped {
        val c = alloc<RECT>()
        GetClientRect(childHwnd, c.ptr)
        val p = alloc<platform.windows.POINT>()
        p.x = ((c.right - c.left) / 2).coerceAtLeast(1)
        p.y = ((c.bottom - c.top) / 2).coerceAtLeast(1)
        platform.windows.MapWindowPoints(childHwnd, hwnd, p.ptr, 1u)
        p.x to p.y
    }
    return Win32ControlMessageRouter.findDeepestHitChildHwnd(hwnd, pt.first, pt.second) == childHwnd
}
private fun enterFullscreenAndVerify(scene: FullscreenScene, hwnd: HWND) {
    scene.stack.requestFullscreen()
    Win32NativeWindowHost.pumpVisualWindowEvents(48L)
    forceFullClientPaint(hwnd)
    expect(scene.stack.isFullscreen()).toBe(true)
    expect(scene.window.isFullscreen()).toBe(true)
    val style = GetWindowLongW(hwnd, GWL_STYLE)
    expect(style and WS_POPUP.toInt() != 0).toBe(true)
    val (fsW, fsH) = clientSize(hwnd)
    val vr = Win32NativeWindowHost.lastRenderedVideoStageRect.toList()
    expect(vr[0] == 0 && vr[1] == 0 && vr[2] == fsW && vr[3] >= fsH).toBe(true)
}
private fun assertFullLayoutRepaintedAfterExit(scene: FullscreenScene, hwnd: HWND, exitLabel: String) {
    val (clientW, clientH) = clientSize(hwnd)
    Win32NativeWindowHost.resetFrameMetrics()
    forceFullClientPaint(hwnd)
    val metrics = Win32NativeWindowHost.getFrameMetricsSnapshot()
    val vr = Win32NativeWindowHost.lastRenderedVideoStageRect.toList()
    expect(metrics.videoStageOnlyPaints).toEqual(0)
    expect(metrics.fullWindowPaints).toEqual(1)
    expect(vr[2] <= clientW && vr[3] <= clientH && !(vr[0] == 0 && vr[1] == 0 && vr[2] == clientW && vr[3] >= clientH)).toBe(true)
    expect(hasHitRegionFor(scene.libraryButtonWidget)).toBe(true)
}

@JestSuite
val windowsFullscreenExitSuite: JestSuiteNode = jestSuite("WindowsFullscreenExitTest") {

    it("testElementFullscreenExitRestoresWin32WindowStyleRectAndFullscreenState") {
        withVisualHost { factory ->
                val scene = buildScene(factory, useApplicationMainWindow = true)
                val hwnd = activeHwnd()
                forceFullClientPaint(hwnd)
                val preRect = windowRect(hwnd)
                val (preClientW, preClientH) = clientSize(hwnd)
                expect(hasHitRegionFor(scene.libraryButtonWidget)).toBe(true)

                enterFullscreenAndVerify(scene, hwnd)
                expect(Win32NativeWindowHost.activeFullscreenElementWidget).toBeNotNull()

                scene.stack.exitFullscreen()
                Win32NativeWindowHost.pumpVisualWindowEvents(48L)

                val style = GetWindowLongW(hwnd, GWL_STYLE)
                expect(style and WS_POPUP.toInt()).toEqual(0)
                expect(style and WS_CAPTION).toEqual(WS_CAPTION)
                expect(style and WS_THICKFRAME).toEqual(WS_THICKFRAME)
                expect(windowRect(hwnd)).toEqual(preRect)
                expect(clientSize(hwnd)).toEqual(preClientW to preClientH)
                expect(Win32NativeWindowHost.activeFullscreenElementWidget).toBeNull()
                expect(scene.window.isFullscreen()).toBe(false)
                expect(scene.window.fullscreenElement).toBeNull()
                expect(scene.stack.isFullscreen()).toBe(false)
                expect(scene.stack.getAttribute("data-genericui-fullscreen-element")).toBeNull()
                expect(scene.fullscreenEvents).toEqual(listOf(true, false))
            }
    }


    it("testElementFullscreenExitRepaintsFullLayoutInsteadOfStaleFullscreenVideoStage") {
        withVisualHost { factory ->
                val scene = buildScene(factory, useApplicationMainWindow = true)
                val hwnd = activeHwnd()
                forceFullClientPaint(hwnd)
                expect(hasHitRegionFor(scene.libraryButtonWidget)).toBe(true)

                enterFullscreenAndVerify(scene, hwnd)

                scene.stack.exitFullscreen()
                Win32NativeWindowHost.pumpVisualWindowEvents(48L)

                assertFullLayoutRepaintedAfterExit(scene, hwnd, exitLabel = "exitFullscreen()")
            }
    }


    it("testEscapeKeyFullscreenExitRepaintsFullLayoutInsteadOfStaleFullscreenVideoStage") {
        withVisualHost { factory ->
                val scene = buildScene(factory, useApplicationMainWindow = true)
                val hwnd = activeHwnd()
                forceFullClientPaint(hwnd)

                enterFullscreenAndVerify(scene, hwnd)

                expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_ESCAPE)).toBe(true)
                Win32NativeWindowHost.pumpVisualWindowEvents(48L)

                expect(scene.stack.isFullscreen()).toBe(false)
                assertFullLayoutRepaintedAfterExit(scene, hwnd, exitLabel = "Escape")
            }
    }


    it("testEscapeKeyExitClearsCommonFullscreenStateWhenWindowIsNotApplicationMainWindow") {
        withVisualHost { factory ->
                // Application.current.mainWindow is a different (never shown) window; the shown window hosts the fullscreen stack.
                Application(Container("div"), title = "Unrelated main window").apply {
                    persistMainWindowState = false
                }
                val scene = buildScene(factory, useApplicationMainWindow = false)
                val hwnd = activeHwnd()
                forceFullClientPaint(hwnd)

                enterFullscreenAndVerify(scene, hwnd)

                expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_ESCAPE)).toBe(true)
                Win32NativeWindowHost.pumpVisualWindowEvents(48L)

                expect(scene.window.fullscreenElement).toBeNull()
                expect(scene.stack.isFullscreen()).toBe(false)
                expect(scene.fullscreenEvents).toEqual(listOf(true, false))
            }
    }


    it("testMaximizedWindowFullscreenExitRestoresMaximizedStateAndNormalPlacement") {
        withVisualHost { factory ->
                val scene = buildScene(factory, useApplicationMainWindow = true)
                val hwnd = activeHwnd()
                val normalRectBeforeMaximize = normalPlacementRect(hwnd)
                ShowWindow(hwnd, SW_MAXIMIZE)
                Win32NativeWindowHost.pumpVisualWindowEvents(32L)
                expect(IsZoomed(hwnd) != 0).toBe(true)
                val maximizedRect = windowRect(hwnd)

                enterFullscreenAndVerify(scene, hwnd)

                scene.stack.exitFullscreen()
                Win32NativeWindowHost.pumpVisualWindowEvents(48L)

                expect(IsZoomed(hwnd) != 0).toBe(true)
                expect(windowRect(hwnd)).toEqual(maximizedRect)
                expect(normalPlacementRect(hwnd)).toEqual(normalRectBeforeMaximize)
            }
    }


    it("testOverlayFullscreenButtonClickExitRepaintsFullLayoutInsteadOfStaleFullscreenVideoStage") {
        withVisualHost { factory ->
                val scene = buildScene(factory, useApplicationMainWindow = true)
                val hwnd = activeHwnd()
                forceFullClientPaint(hwnd)

                enterFullscreenAndVerify(scene, hwnd)

                val fsBtnHwnd = ((scene.fullscreenButtonWidget as? Win32HwndHandle)?.hwnd).also { expect(it).toBeNotNull() }!!
                expect(platform.windows.IsWindowVisible(fsBtnHwnd) != 0).toBe(true)
                val fsPt = memScoped {
                    val c = alloc<RECT>()
                    GetClientRect(fsBtnHwnd, c.ptr)
                    val p = alloc<platform.windows.POINT>()
                    p.x = ((c.right - c.left) / 2).coerceAtLeast(1)
                    p.y = ((c.bottom - c.top) / 2).coerceAtLeast(1)
                    platform.windows.MapWindowPoints(fsBtnHwnd, hwnd, p.ptr, 1u)
                    p.x to p.y
                }
                Win32NativeWindowHost.simulateMouseClick(fsPt.first, fsPt.second, hwnd)
                Win32NativeWindowHost.pumpVisualWindowEvents(48L)

                expect(scene.stack.isFullscreen()).toBe(false)
                expect(scene.window.isFullscreen()).toBe(false)
                assertFullLayoutRepaintedAfterExit(scene, hwnd, exitLabel = "Overlay Fullscreen Button Click")
            }
    }
}
