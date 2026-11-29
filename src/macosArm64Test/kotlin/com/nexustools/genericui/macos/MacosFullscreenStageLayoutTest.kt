@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.core.DesktopStageOverlaySpec
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.useContents
import platform.AppKit.NSView
import kotlin.math.roundToInt
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun nsViewFrameAsRect(view: NSView): Rect = view.frame.useContents {
    Rect(
        x = origin.x.roundToInt(),
        y = origin.y.roundToInt(),
        width = size.width.roundToInt(),
        height = size.height.roundToInt()
    )
}

@JestSuite
val macosFullscreenStageLayoutSuite: JestSuiteNode = jestSuite("MacosFullscreenStageLayoutTest") {

    it("fullscreenFragmentStageFillsEntireViewportInsteadOfHalfWindow") {

        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode

        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = false
        MacosNativeWindowHost.visualTestMode = true

        val factory = MacosNativeFactory()
        GenericUI.initialize(factory)
        val window = Window(title = "Receiver Test", initialSize = Size(1280, 720))

        try {
            val surfaceBox = Container().apply {
                addClass("w-100")
                addClass("h-100")
                style.apply {
                    width = CssLength.PERCENT_100
                    height = CssLength.PERCENT_100
                    backgroundColor = RgbaColor.BLACK
                }
            }
            val overlayBox = Container().apply {
                addClass("gui-overlay")
                setAttribute("data-overlay-root", "true")
                addClass("w-100")
                addClass("h-100")
                style.apply {
                    width = CssLength.PERCENT_100
                    height = CssLength.PERCENT_100
                }
            }
            val stageContainer = LayeredContainer().apply {
                addClass("genericui-video-overlay-host")
                setAttribute("data-overlay-host", "true")
                setAttribute("borderRadiusPx", "0")
                addClass("w-100")
                addClass("h-100")
                style.apply {
                    width = CssLength.PERCENT_100
                    height = CssLength.PERCENT_100
                    backgroundColor = RgbaColor.BLACK
                }
                addFillLayer(surfaceBox, zIndex = 0)
                addFillLayer(overlayBox, zIndex = 10)
            }
            val fragment = Fragment().apply {
                addClass("w-100")
                addClass("h-100")
                style.apply {
                    width = CssLength.PERCENT_100
                    height = CssLength.PERCENT_100
                    backgroundColor = RgbaColor.BLACK
                }
                addChild(stageContainer)
            }

            window.setFragment(fragment)
            window.setFullscreen(true)
            window.show(factory)

            val winImpl = window.nativeImpl as MacosWindowNativeImpl
            val fragmentContainer = (window.fragmentContainer).also { expect(it).toBeNotNull() }!!
            val fragmentContainerNative = fragmentContainer.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget
            val surfaceNative = surfaceBox.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget
            val overlayNative = overlayBox.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget
            val stageNative = stageContainer.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget
            val fragmentNative = fragment.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget

            DesktopInteractiveSurfaceSpec(
                surfaceWidth = { 1920 },
                surfaceHeight = { 1080 },
                swapCount = { 1L },
                isActiveStream = { true }
            ).attachTo(surfaceNative)

            DesktopStageOverlaySpec(
                isTargetActive = { true },
                isOverlayVisible = { true }
            ).attachTo(overlayNative)

            val fsElem = winImpl.getFullscreenElement()?.nativeWidget as? DesktopNativeWidget
            expect(fsElem).toBeNotNull(); if (fsElem == null) throw AssertionError("Expected fsElem to be non-null")
            expect(fsElem === fragmentContainerNative).toBe(true)

            val fsW = 1920
            val fsH = 1200
            val expectedViewport = Rect(0, 0, fsW, fsH)
            val screenshot = MacosNativeWindowHost.captureWindowScreenshot(winImpl, fsW, fsH)
            expect(screenshot).toBeNotNull(); if (screenshot == null) throw AssertionError("Expected screenshot to be non-null")
            expect(screenshot.width).toEqual(fsW)
            expect(screenshot.height).toEqual(fsH)

            expect(fragmentContainerNative.bounds).toEqual(expectedViewport)
            expect(fragmentNative.bounds).toEqual(expectedViewport)
            expect(stageNative.bounds).toEqual(expectedViewport)
            expect(surfaceNative.bounds).toEqual(expectedViewport)
            expect(overlayNative.bounds).toEqual(expectedViewport)

            val fragmentContainerView = ((fragmentContainerNative as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
            val fragmentView = ((fragmentNative as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
            val stageView = ((stageNative as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
            val surfaceView = ((surfaceNative as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
            val overlayView = ((overlayNative as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!

            expect(fragmentView.superview).toEqual(fragmentContainerView)
            expect(stageView.superview).toEqual(fragmentView)
            expect(surfaceView.superview).toEqual(stageView)
            expect(overlayView.superview).toEqual(stageView)
            expect(nsViewFrameAsRect(fragmentView)).toEqual(expectedViewport)
            expect(nsViewFrameAsRect(stageView)).toEqual(expectedViewport)
            expect(nsViewFrameAsRect(surfaceView)).toEqual(expectedViewport)
            expect(nsViewFrameAsRect(overlayView)).toEqual(expectedViewport)
            expect(surfaceView.subviews.any { it is MacosInteractiveSurfaceView }).toBe(true)
        } finally {
            window.dispose()
            MacosNativeWindowHost.closeAllVisualWindows()
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }

    }
}
