@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.core.DesktopStageOverlaySpec
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.useContents
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSScreen
import kotlin.math.abs
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val macosStandaloneDialogAndStageSuite: JestSuiteNode = jestSuite("MacosStandaloneDialogAndStageTest") {

    it("standaloneDialogOpensWithoutMainWindowFallbackAndHandlesWillClose") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)

        val mainWindow = Window(title = "Unrelated Visible Main Window", initialSize = Size(640, 400)).apply {
            setContent(Container())
        }
        val standaloneDialog = DialogWindow(title = "Standalone macOS Dialog").apply {
            setContent(Container().apply { addChild(Text("Independent Dialog")) })
            setWindowSize(Size(360, 220))
        }
        try {
            mainWindow.show(factory)

            var closedCount = 0
            standaloneDialog.onCloseHandler = { closedCount++ }
            standaloneDialog.open()

            val dialogImpl = standaloneDialog.ensureNativeImpl() as MacosDialogWindowNativeImpl
            expect(dialogImpl.attachedToMainWindow).toBe(false)
            expect(MacosNativeWindowHost.dialogSessionOwnerKey(dialogImpl)).toBeNull()

            val panel = (MacosNativeWindowHost.dialogSessionNsWindow(dialogImpl)).also { expect(it).toBeNotNull() }!!
            expect(panel.parentWindow).toBeNull()

            val mainScreen = NSScreen.mainScreen ?: (NSScreen.screens.firstOrNull() as? NSScreen)
            if (mainScreen != null) {
                val visibleFrame = mainScreen.visibleFrame
                val screenMidX = visibleFrame.useContents { origin.x + size.width * 0.5 }
                val panelMidX = panel.frame.useContents { origin.x + size.width * 0.5 }
                expect(abs(screenMidX - panelMidX) < 120.0).toBe(true)
            }

            mainWindow.close()
            expect(MacosNativeWindowHost.hasAnyVisiblePresentationWindowForTest()).toBe(true)
            expect(MacosNativeWindowHost.computeProductionActivationPolicy()).toEqual(NSApplicationActivationPolicy.NSApplicationActivationPolicyRegular)
            expect(NSApplication.sharedApplication.activationPolicy()).toEqual(NSApplicationActivationPolicy.NSApplicationActivationPolicyAccessory)

            MacosNativeWindowHost.onNativeWindowWillClose(
                windowKey = dialogImpl.nativeWidget.nativePointer,
                isDialog = true
            )
            GenericUiThreading.flushAllQueues()

            expect(standaloneDialog.isWindowShown).toBe(false)
            expect(MacosNativeWindowHost.hasAnyVisiblePresentationWindowForTest()).toBe(false)
            expect(closedCount).toEqual(1)
        } finally {
            if (standaloneDialog.isWindowShown) {
                standaloneDialog.close()
            }
            if (mainWindow.isWindowShown) {
                mainWindow.close()
            }
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }

    }


    it("stageOverlayHitRegionPrefersOverlayRootWithoutDuplicateClicks") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)

        val window = Window(title = "Stage HitRegion Priority", initialSize = Size(800, 480))
        try {
            var overlayClicks = 0
            var overlayDoubleClicks = 0
            var centerClicks = 0

            val surfaceBox = Container("div", "w-100 h-100")
            val centerZone = Container("div", "center-zone").apply {
                onClick = { centerClicks++ }
            }
            val overlayBox = Container("div", "gui-overlay w-100 h-100").apply {
                setAttribute("data-overlay-root", "true")
                onClick = { overlayClicks++ }
                onDoubleClick = { overlayDoubleClicks++ }
                addChild(centerZone)
            }
            val stageContainer = LayeredContainer().apply {
                addClass("w-100")
                addClass("h-100")
                addFillLayer(surfaceBox, zIndex = 0)
                addFillLayer(overlayBox, zIndex = 10)
            }
            window.setContent(stageContainer)
            window.show(factory)

            val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
            val surfaceNative = surfaceBox.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            val overlayNative = overlayBox.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            val centerNative = centerZone.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            centerNative.attributes[DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE] = DesktopStageOverlaySpec.ROLE_CENTER_ZONE

            DesktopInteractiveSurfaceSpec(
                surfaceWidth = { 800 },
                surfaceHeight = { 480 },
                swapCount = { 1L },
                isActiveStream = { true }
            ).attachTo(surfaceNative)
            DesktopStageOverlaySpec(
                isTargetActive = { true },
                isOverlayVisible = { true }
            ).attachTo(overlayNative)

            MacosNativeWindowHost.flushPendingDisplay()

            val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
            val hitView = rootView.hitTestClientPoint(400.0, 240.0)
            val overlayView = ((overlayNative as MacosViewHandle).nsView).also { expect(it).toBeNotNull() }!!
            expect(hitView).toEqual(overlayView)

            MacosNativeWindowHost.simulateMouseClick(400f, 240f, button = 0, clickCount = 1)
            GenericUiThreading.flushAllQueues()
            expect(overlayClicks).toEqual(1)
            expect(centerClicks).toEqual(0)

            MacosNativeWindowHost.simulateMouseClick(400f, 240f, button = 0, clickCount = 2)
            GenericUiThreading.flushAllQueues()
            expect(overlayDoubleClicks).toEqual(1)
        } finally {
            window.close()
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }

    }


    it("undecoratedStageClickDoubleClickAndDragSlopWorkEndToEnd") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)

        val window = Window(title = "Undecorated Stage Gestures", initialSize = Size(800, 480))
        try {
            var clicks = 0
            var doubleClicks = 0
            val moveEvents = mutableListOf<PointerEvent>()

            val stageSurface = Container("div", "w-100 h-100")
            val centerAction = Button("Play")
            val centerZone = Container("div", "center-zone").apply {
                addChild(centerAction)
            }
            val overlay = Container("div", "gui-overlay w-100 h-100").apply {
                setAttribute("data-overlay-root", "true")
                onClick = { clicks++ }
                onDoubleClick = { doubleClicks++ }
                onPointerMove = { ev -> moveEvents.add(ev) }
                addChild(centerZone)
            }
            val stageHost = LayeredContainer().apply {
                addClass("w-100")
                addClass("h-100")
                addFillLayer(stageSurface, zIndex = 0)
                addFillLayer(overlay, zIndex = 10)
            }
            window.setUndecorated(true)
            window.setContent(stageHost)
            window.show(factory)

            DesktopInteractiveSurfaceSpec(
                surfaceWidth = { 800 },
                surfaceHeight = { 480 },
                swapCount = { 1L },
                isActiveStream = { true }
            ).attachTo(stageSurface.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget)
            val overlayNative = overlay.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            DesktopStageOverlaySpec(
                isTargetActive = { true },
                isOverlayVisible = { true }
            ).attachTo(overlayNative)
            val centerNative = centerZone.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
            centerNative.attributes[DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE] = DesktopStageOverlaySpec.ROLE_CENTER_ZONE

            MacosNativeWindowHost.flushPendingDisplay()

            MacosNativeWindowHost.simulateMouseClick(180f, 160f, button = 0, clickCount = 1)
            expect(clicks).toEqual(1)
            expect(doubleClicks).toEqual(0)

            MacosNativeWindowHost.simulateMouseClick(180f, 160f, button = 0, clickCount = 2)
            expect(clicks).toEqual(1)
            expect(doubleClicks).toEqual(1)

            val moveCountBeforeDrag = moveEvents.size
            MacosNativeWindowHost.simulateMouseDrag(fromX = 180f, fromY = 160f, toX = 210f, toY = 184f, steps = 4)
            val dragMoves = moveEvents.drop(moveCountBeforeDrag)
            expect(dragMoves.any { (it.buttonsMask and 1) != 0 }).toBe(true)
            expect(clicks).toEqual(1)
        } finally {
            window.close()
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }

    }
}
