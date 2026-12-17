@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.res.DrawableResource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.window.MainWindowSavedState
import com.nexustools.genericui.window.WindowAspectRatioHelper
import com.nexustools.genericui.window.WindowConfiguration
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskClosable
import platform.AppKit.NSWindowStyleMaskFullSizeContentView
import platform.AppKit.NSWindowStyleMaskMiniaturizable
import platform.AppKit.NSWindowStyleMaskResizable
import platform.AppKit.NSWindowStyleMaskTitled
import platform.Foundation.NSMakeRect
import platform.Foundation.NSMakeSize
import platform.Foundation.NSSize
import platform.objc.class_getMethodImplementation
import platform.objc.object_getClass
import platform.objc.sel_registerName
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val macosWindowAspectRatioAlwaysOnTopAndDockIconSuite: JestSuiteNode = jestSuite("MacosWindowAspectRatioAlwaysOnTopAndDockIconTest") {
    var savedAppleIconExplicitFlag: Boolean = false

    beforeEach {

        savedAppleIconExplicitFlag = GenericUI.appleIconExplicitlyProvided

    }

    afterEach {

        GenericUI.appleIconExplicitlyProvided = savedAppleIconExplicitFlag

    }


    it("alwaysOnTopTogglesWindowLevelAttributesAndToolModalPrecedence") {

        val impl = MacosWindowNativeImpl()
        expect(impl.isAlwaysOnTop()).toBe(false)

        impl.setAlwaysOnTop(true)
        expect(impl.isAlwaysOnTop()).toBe(true)
        expect(impl.nativeWidget.attributes["alwaysOnTop"]).toEqual(true)
        expect(impl.nativeWidget.attributes["level"]).toEqual("NSFloatingWindowLevel")

        impl.setAlwaysOnTop(false)
        expect(impl.isAlwaysOnTop()).toBe(false)
        expect(impl.nativeWidget.attributes["alwaysOnTop"]).toEqual(false)
        expect(impl.nativeWidget.attributes["level"]).toEqual("NSNormalWindowLevel")

        // Tool-modal owned floating window preserves floating level while alwaysOnTopOfOwner is true
        val owner = MacosWindowNativeImpl()
        impl.configureAsToolModalWindow(
            ownerWindow = owner,
            showInTaskbar = false,
            minimizable = false,
            alwaysOnTopOfOwner = true
        )
        expect(impl.nativeWidget.attributes["level"]).toEqual("NSFloatingWindowLevel")
        impl.setAlwaysOnTop(false)
        expect(impl.nativeWidget.attributes["level"]).toEqual("NSFloatingWindowLevel")

    }


    it("aspectRatioEnforcesNormalSizeAndAllowsUnconstrainedZoomedAndFullscreen") {

        val impl = MacosWindowNativeImpl()
        val sixteenByNine = 16.0 / 9.0

        expect(impl.getAspectRatio()).toBeNull()
        impl.setAspectRatio(sixteenByNine)
        expect(impl.getAspectRatio()).toEqual(sixteenByNine)
        expect(impl.nativeWidget.attributes["aspectRatio"]).toEqual(sixteenByNine)

        impl.setWindowSize(Size(1600, 1000))
        expect(impl.getWindowSize()).toEqual(Size(1600, 900))
        expect(WindowAspectRatioHelper.matchesAspectRatio(impl.getWindowSize(), sixteenByNine, tolerancePx = 2)).toBe(true)

        // Native zoom (maximized) reports unrestricted full work-area bounds
        impl.notifyHostResizedFromOs(widthPx = 1920, heightPx = 1175, fullscreenNow = false, maximizedNow = true)
        expect(impl.getWindowState()).toEqual(WindowState.MAXIMIZED)
        expect(impl.getWindowSize()).toEqual(Size(1920, 1175))

        // Native fullscreen reports unrestricted display bounds
        impl.notifyHostResizedFromOs(widthPx = 2560, heightPx = 1600, fullscreenNow = true, maximizedNow = false)
        expect(impl.getWindowState()).toEqual(WindowState.FULLSCREEN)
        expect(impl.isFullscreen()).toBe(true)
        expect(impl.getWindowSize()).toEqual(Size(2560, 1600))

        // Returning to NORMAL restores 16:9 aspect enforcement on subsequent setWindowSize calls
        impl.notifyHostResizedFromOs(widthPx = 1400, heightPx = 900, fullscreenNow = false, maximizedNow = false)
        expect(impl.getWindowState()).toEqual(WindowState.NORMAL)
        expect(impl.isFullscreen()).toBe(false)
        impl.setWindowSize(Size(1280, 900))
        expect(impl.getWindowSize()).toEqual(Size(1280, 720))

        impl.setAspectRatio(null)
        expect(impl.getAspectRatio()).toBeNull()
        impl.setWindowSize(Size(1111, 777))
        expect(impl.getWindowSize()).toEqual(Size(1111, 777))

    }


    it("runtimeDockIconWrapsGenericIconWithWhiteSquircleOnlyWhenAppleIconNotExplicit") {

        val size = 64
        val solidBlue = ByteArray(size * size * 4)
        for (i in 0 until size * size) {
            val base = i * 4
            solidBlue[base] = 0x10.toByte()
            solidBlue[base + 1] = 0x55.toByte()
            solidBlue[base + 2] = 0xFF.toByte()
            solidBlue[base + 3] = 0xFF.toByte()
        }
        val sourceBuffer = ImageBuffer(
            width = size,
            height = size,
            pixelFormat = PixelFormat.RGBA_8888,
            colorSpace = ImageColorSpace.SRGB,
            bytes = solidBlue
        )

        // Generic fallback icon -> composed >= 512x512 white squircle tile with transparent corners
        GenericUI.appleIconExplicitlyProvided = false
        expect(MacosNativeWindowHost.isAlreadyWrappedAppleSquircleIcon(sourceBuffer)).toBe(false)
        val composed = MacosNativeWindowHost.composeRuntimeDockIconBuffer(sourceBuffer)
        expect(composed.width).toEqual(512)
        expect(composed.height).toEqual(512)
        expect(composed.pixelFormat).toEqual(PixelFormat.RGBA_8888)
        expect(MacosNativeWindowHost.isAlreadyWrappedAppleSquircleIcon(composed)).toBe(true)

        val cornerAlpha = composed.bytes[3].toInt() and 0xFF
        expect(cornerAlpha).toEqual(0)

        val cx = composed.width / 2
        val cy = composed.height / 2
        val centerIdx = (cy * composed.width + cx) * 4
        val centerR = composed.bytes[centerIdx].toInt() and 0xFF
        val centerB = composed.bytes[centerIdx + 2].toInt() and 0xFF
        val centerA = composed.bytes[centerIdx + 3].toInt() and 0xFF
        expect(centerA == 255 && centerB > centerR).toBe(true)

        val borderStartY = (composed.height * 0.11).toInt()
        val borderEndY = (composed.height * 0.18).toInt()
        val hasWhiteTileBorder = (borderStartY..borderEndY).any { y ->
            val idx = (y * composed.width + cx) * 4
            val r = composed.bytes[idx].toInt() and 0xFF
            val g = composed.bytes[idx + 1].toInt() and 0xFF
            val b = composed.bytes[idx + 2].toInt() and 0xFF
            val a = composed.bytes[idx + 3].toInt() and 0xFF
            r >= 240 && g >= 240 && b >= 240 && a >= 240
        }
        expect(hasWhiteTileBorder).toBe(true)

        // Explicit appleIcon -> returned unwrapped with full-bleed blue corner untouched
        GenericUI.appleIconExplicitlyProvided = true
        val explicitUnwrapped = MacosNativeWindowHost.composeRuntimeDockIconBuffer(sourceBuffer)
        expect(explicitUnwrapped.width).toEqual(64)
        expect(explicitUnwrapped.height).toEqual(64)
        expect(explicitUnwrapped.bytes[3].toInt() and 0xFF).toEqual(0xFF)
        expect(explicitUnwrapped.bytes[2].toInt() and 0xFF).toEqual(0xFF)

    }


    it("svgFallbackDrawableDecodesAndTilesViaCoreGraphicsRasterizer") {

        val svgBytes = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><rect width="64" height="64" fill="#1E88E5"/></svg>""".encodeToByteArray()
        val resId = ResourceID(id = 0x7F010099, type = ResourceType.DRAWABLE, name = "icon", relativePath = "drawable/icon.svg")
        val prevFactory = GenericUI.activeFactory
        GenericUI.activeFactory = object : NativeFactory by MacosNativeFactory() {
            override fun createResourceResolver(): ResourceResolverNativeImpl =
                object : MacosResourceResolverImpl() {
                    override fun resolveBytes(resId: ResourceID): ByteArray? =
                        if (resId.id == 0x7F010099) svgBytes else super.resolveBytes(resId)
                }
        }
        try {
            val drawable = DrawableResource(resId = resId, format = "svg")
            val decoded = MacosNativeWindowHost.decodeDrawableToBuffer(drawable)
            expect(decoded).toBeNotNull(); if (decoded == null) throw AssertionError("Expected decoded to be non-null")
            expect(decoded.width >= 64 && decoded.height >= 64).toBe(true)

            GenericUI.appleIconExplicitlyProvided = false
            val composed = MacosNativeWindowHost.composeRuntimeDockIconBuffer(decoded)
            expect(composed.width >= 256 && composed.height >= 256).toBe(true)
            expect(composed.bytes[3].toInt() and 0xFF).toEqual(0)
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("svgCompactLeadingDotPathTokensRasterizeWithoutHanging") {

        val svgBytes = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" fill="#FFFFFF"><path d="M4 4a.5.5 0 0 1 1 0v3.248l6.267-3.636c.54-.313 1.232.066 1.232.696v7.384c0 .63-.692 1.01-1.232.697L5 8.753V12a.5.5 0 0 1-1 0z"/></svg>""".encodeToByteArray()
        val resId = ResourceID(id = 0x7F01009A, type = ResourceType.DRAWABLE, name = "ic_prev_dot", relativePath = "drawable/ic_prev_dot.svg")
        val prevFactory = GenericUI.activeFactory
        GenericUI.activeFactory = object : NativeFactory by MacosNativeFactory() {
            override fun createResourceResolver(): ResourceResolverNativeImpl =
                object : MacosResourceResolverImpl() {
                    override fun resolveBytes(resId: ResourceID): ByteArray? =
                        if (resId.id == 0x7F01009A) svgBytes else super.resolveBytes(resId)
                }
        }
        try {
            val drawable = DrawableResource(resId = resId, format = "svg")
            val decoded = MacosNativeWindowHost.decodeDrawableToBuffer(drawable)
            expect(decoded).toBeNotNull(); if (decoded == null) throw AssertionError("Expected decoded to be non-null")
            expect(decoded.width >= 16 && decoded.height >= 16).toBe(true)
            var nonTransparentPixels = 0
            var i = 3
            while (i < decoded.bytes.size) {
                if ((decoded.bytes[i].toInt() and 0xFF) > 0) {
                    nonTransparentPixels++
                }
                i += 4
            }
            expect(nonTransparentPixels > 10).toBe(true)
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("invalidAspectRatioThrowsIllegalArgument") {

        val impl = MacosWindowNativeImpl()
        var caughtFailure1: Throwable? = null
        try {
            impl.setAspectRatio(0.0)
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is IllegalArgumentException).toBe(true)
        var caughtFailure2: Throwable? = null
        try {
            impl.setAspectRatio(-4.0 / 3.0)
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

    }


    it("hiddenInitialWindowNeverReceivesVisibleTrueOnNativeAttach") {

        val baseFactory = MacosNativeFactory()
        val setVisibleCalls = mutableListOf<Boolean>()
        val recordingWindowImpl = object : WindowNativeImpl<DesktopNativeWidget> by (baseFactory.createWindow() as MacosWindowNativeImpl) {
            override fun setVisible(visible: Boolean) {
                setVisibleCalls.add(visible)
            }
        }
        val factory = object : NativeFactory by baseFactory {
            override fun createWindow(): WindowNativeImpl<*> = recordingWindowImpl
        }

        val window = Window(title = "Hidden Receiver", initialSize = Size(960, 540))
        window.setContent(Container())
        window.hide()
        expect(setVisibleCalls.isEmpty()).toBe(true)

        window.show(factory)

        expect(setVisibleCalls.contains(true)).toBe(false)
        expect(window.isVisible).toBe(false)
        window.close()

    }


    it("applicationExitGuardsAgainstRecursiveWindowCloseAndExitApplication") {

        val baseFactory = MacosNativeFactory()
        var closeCalls = 0
        var exitCalls = 0
        lateinit var testApp: Application

        val baseWin = baseFactory.createWindow() as MacosWindowNativeImpl
        val recWin = object : WindowNativeImpl<DesktopNativeWidget> by baseWin {
            override fun closeWindow() {
                closeCalls++
                baseWin.closeWindow()
                testApp.exit(0)
            }
        }
        val baseAppImpl = baseFactory.createApplication() as MacosApplicationNativeImpl
        val recAppImpl = object : ApplicationNativeImpl<MacosViewHandle> by baseAppImpl {
            override fun runEventLoop(onStarted: () -> Unit) {
                onStarted()
            }

            override fun exitApplication(exitCode: Int) {
                exitCalls++
            }
        }
        val factory = object : NativeFactory by baseFactory {
            override fun createWindow(): WindowNativeImpl<*> = recWin
            override fun createApplication(): ApplicationNativeImpl<*> = recAppImpl
        }

        val prevCurrent = Application.current
        testApp = object : Application() {
            override fun onApplicationStarted() {
                mainWindow.hide()
            }
        }
        try {
            testApp.run(factory)
            testApp.exit(0)
            expect(closeCalls).toEqual(1)
            expect(exitCalls).toEqual(1)
        } finally {
            Application.current = prevCurrent
        }

    }


    it("fullscreenExitRestoresLastWindowedNormalSizeAndAspectClampConverges") {

        val baseFactory = MacosNativeFactory()
        val winImpl = MacosWindowNativeImpl()
        val setWindowSizeHistory = mutableListOf<Size>()
        val wrappedWinImpl = object : WindowNativeImpl<DesktopNativeWidget> by winImpl {
            private var resizeCb: ((WindowConfiguration) -> Unit)? = null
            var simulateRejectOversizedTo: Size? = null

            override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {
                resizeCb = listener
                winImpl.setOnWindowResize(listener)
            }

            override fun setWindowSize(size: Size) {
                setWindowSizeHistory.add(size)
                winImpl.setWindowSize(size)
                val rejectSize = simulateRejectOversizedTo
                if (rejectSize != null && size != rejectSize) {
                    resizeCb?.invoke(
                        WindowConfiguration(
                            widthPx = rejectSize.width,
                            heightPx = rejectSize.height,
                            windowState = WindowState.NORMAL,
                            isFullscreen = false
                        )
                    )
                }
            }

            fun fireResize(w: Int, h: Int, fs: Boolean) {
                winImpl.notifyHostResizedFromOs(w, h, fullscreenNow = fs, maximizedNow = false)
            }
        }
        val factory = object : NativeFactory by baseFactory {
            override fun createWindow(): WindowNativeImpl<*> = wrappedWinImpl
        }

        val window = Window(title = "Receiver", initialSize = Size(960, 540))
        window.setContent(Container())
        window.setAspectRatio(16, 9)
        window.setMinWindowSize(Size(640, 360))
        window.show(factory)

        setWindowSizeHistory.clear()
        wrappedWinImpl.fireResize(1440, 900, fs = true)
        expect(window.isFullscreen()).toBe(true)

        // Exiting fullscreen restores saved 960x540 normal size even if OS reports 1440x875 first
        wrappedWinImpl.fireResize(1440, 875, fs = false)
        expect(window.isFullscreen()).toBe(false)
        expect(window.getWindowState()).toEqual(WindowState.NORMAL)
        expect(window.getWindowSize()).toEqual(Size(960, 540))

        // Simulate OS rejecting an enlarged clamp request by echoing back 1440x875: must converge without looping
        setWindowSizeHistory.clear()
        wrappedWinImpl.simulateRejectOversizedTo = Size(1440, 875)
        wrappedWinImpl.fireResize(1440, 875, fs = false)
        expect(setWindowSizeHistory.size <= 1).toBe(true)

        window.close()

    }


    it("clearWindowContentAspectRatioUsesResizeIncrementsAndPreventsNaNOnFullscreenExit") {

        val styleMask = NSWindowStyleMaskTitled or
            NSWindowStyleMaskClosable or
            NSWindowStyleMaskMiniaturizable or
            NSWindowStyleMaskResizable or
            NSWindowStyleMaskFullSizeContentView
        val nsWindow = NSWindow(
            contentRect = NSMakeRect(0.0, 0.0, 1280.0, 720.0),
            styleMask = styleMask,
            backing = NSBackingStoreBuffered,
            defer = false
        )
        nsWindow.releasedWhenClosed = false
        nsWindow.contentAspectRatio = NSMakeSize(16.0 / 9.0, 1.0)

        MacosNativeWindowHost.clearWindowContentAspectRatio(nsWindow)

        var incW = 0.0
        var incH = 0.0
        nsWindow.contentResizeIncrements.useContents {
            incW = width
            incH = height
        }
        expect(kotlin.math.abs((incW) - (1.0)) <= (1e-6)).toBe(true)
        expect(kotlin.math.abs((incH) - (1.0)) <= (1e-6)).toBe(true)

        var aspectW = -1.0
        var aspectH = -1.0
        nsWindow.contentAspectRatio.useContents {
            aspectW = width
            aspectH = height
        }
        expect(kotlin.math.abs((aspectW) - (0.0)) <= (1e-6)).toBe(true)
        expect(kotlin.math.abs((aspectH) - (0.0)) <= (1e-6)).toBe(true)

        val validSizeSel = sel_registerName("_validSize:force:")
        val nsWindowClass = object_getClass(nsWindow)
        val rawImp = class_getMethodImplementation(nsWindowClass, validSizeSel)
        expect(rawImp).toBeNotNull(); if (rawImp == null) throw AssertionError("Expected rawImp to be non-null")
        val validSizeFn = rawImp.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, CPointer<NSSize>, Boolean) -> Unit>>()
        val winPtr = interpretCPointer<CPointed>(nsWindow.objcPtr())

        memScoped {
            val sizeArg = alloc<NSSize>()
            sizeArg.width = 1280.0
            sizeArg.height = 748.0
            validSizeFn(winPtr, validSizeSel, sizeArg.ptr, false)
            expect(sizeArg.width.isFinite() && !sizeArg.width.isNaN()).toBe(true)
            expect(sizeArg.height.isFinite() && !sizeArg.height.isNaN()).toBe(true)
            expect(kotlin.math.abs((sizeArg.width) - (1280.0)) <= (1e-6)).toBe(true)
            expect(kotlin.math.abs((sizeArg.height) - (748.0)) <= (1e-6)).toBe(true)

            nsWindow.setFrame(NSMakeRect(100.0, 100.0, sizeArg.width, sizeArg.height), display = false)
            var frameW = 0.0
            var frameH = 0.0
            nsWindow.frame.useContents {
                frameW = size.width
                frameH = size.height
            }
            expect(frameW.isFinite() && frameH.isFinite() && frameW > 0.0 && frameH > 0.0).toBe(true)

            // Re-applying 16:9 ratio clamps (1000, 700) to (1000, 562)
            nsWindow.contentAspectRatio = NSMakeSize(16.0 / 9.0, 1.0)
            sizeArg.width = 1000.0
            sizeArg.height = 700.0
            validSizeFn(winPtr, validSizeSel, sizeArg.ptr, false)
            expect(kotlin.math.abs((sizeArg.width) - (1000.0)) <= (1e-6)).toBe(true)
            expect(kotlin.math.abs((sizeArg.height) - (562.0)) <= (2.0)).toBe(true)
        }

    }


    it("mainWindowDefaultsToTwoThirdsPrimaryMonitorCenteredAndRecoversOffscreenSavedPosition") {

        val baseFactory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevCurrent = Application.current
        try {
            val bounds1080p = Rect(0, 0, 1920, 1080)
            val factory1080p = object : NativeFactory by baseFactory {
                override fun getPrimaryMonitorBounds(): Rect = bounds1080p
                override fun isWindowRectOnScreen(rect: Rect): Boolean =
                    MainWindowSavedState.intersectsVisibleArea(rect, bounds1080p)
            }
            GenericUI.initialize(factory1080p)

            val store = PreferenceStore("macos_two_thirds_default_${kotlin.random.Random.nextInt()}").apply {
                clear()
                flush()
            }
            val app1 = object : Application() {
                init {
                    mainWindow.setContent(Container())
                }

                override fun getPreferenceStore(): PreferenceStore = store
            }
            app1.mainWindow.show(factory1080p)
            expect(app1.mainWindow.isFullscreen()).toBe(false)
            expect(app1.mainWindow.windowBounds).toEqual(Rect(320, 180, 1280, 720))

            // User moves off-screen / saves an off-screen position, then restarts -> re-centers cleanly
            store.putValue(
                MainWindowSavedState.PREF_KEY,
                MainWindowSavedState(
                    x = -5000,
                    y = -5000,
                    width = 960,
                    height = 540,
                    fullscreen = false,
                    windowState = WindowState.NORMAL
                ).toBinaryValue()
            )
            store.flush()
            app1.dispose()

            val app2 = object : Application() {
                init {
                    mainWindow.setContent(Container())
                }

                override fun getPreferenceStore(): PreferenceStore = store
            }
            app2.mainWindow.show(factory1080p)
            expect(app2.mainWindow.isFullscreen()).toBe(false)
            expect(app2.mainWindow.windowBounds).toEqual(Rect(480, 270, 960, 540))
            app2.dispose()

            // Aspect ratio 16:9 with 1920x1200 primary monitor clamps 2/3 (1280x800) to 1280x720 centered
            val bounds1200p = Rect(0, 0, 1920, 1200)
            val factory1200p = object : NativeFactory by baseFactory {
                override fun getPrimaryMonitorBounds(): Rect = bounds1200p
                override fun isWindowRectOnScreen(rect: Rect): Boolean =
                    MainWindowSavedState.intersectsVisibleArea(rect, bounds1200p)
            }
            val store2 = PreferenceStore("macos_two_thirds_aspect_${kotlin.random.Random.nextInt()}").apply {
                clear()
                flush()
            }
            val app3 = object : Application() {
                init {
                    mainWindow.setAspectRatio(16, 9)
                    mainWindow.setMinWindowSize(Size(640, 360))
                    mainWindow.setContent(Container())
                }

                override fun getPreferenceStore(): PreferenceStore = store2
            }
            app3.mainWindow.show(factory1200p)
            expect(app3.mainWindow.windowBounds).toEqual(Rect(320, 240, 1280, 720))
            app3.dispose()

            // Backend reporting supportsWindowStatePersistence=false ignores saved state & monitor bounds
            val nonWindowedFactory = object : NativeFactory by factory1080p {
                override val supportsWindowStatePersistence: Boolean = false
            }
            GenericUI.initialize(nonWindowedFactory)
            val app4 = object : Application() {
                init {
                    mainWindow.setContent(Container())
                }

                override fun getPreferenceStore(): PreferenceStore = store
            }
            app4.mainWindow.show(nonWindowedFactory)
            expect(app4.mainWindow.getWindowSize()).toEqual(Size(1280, 800))
            app4.dispose()
        } finally {
            Application.current = prevCurrent
            GenericUI.activeFactory = prevFactory
        }

    }


    it("macosWindowPositionAndRapidFullscreenHideShowPreserveState") {

        val baseFactory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevCurrent = Application.current
        try {
            val factory = object : NativeFactory by baseFactory {
                override fun getPrimaryMonitorBounds(): Rect = Rect(0, 0, 1920, 1080)
            }
            GenericUI.initialize(factory)

            val store = PreferenceStore("macos_rapid_fs_hide_show_${kotlin.random.Random.nextInt()}").apply {
                clear()
                flush()
            }
            val app = object : Application() {
                init {
                    defaultMainWindowFullscreen = true
                    mainWindow.setMinWindowSize(Size(640, 360))
                    mainWindow.setAspectRatio(16, 9)
                    mainWindow.setContent(Container())
                    mainWindow.hide()
                }

                override fun getPreferenceStore(): PreferenceStore = store
            }

            // Hidden before first cast -> not fullscreen yet
            app.mainWindow.show(factory)
            expect(app.mainWindow.isVisible).toBe(false)
            expect(app.mainWindow.isFullscreen()).toBe(false)

            // Cast 1 shows window -> enters default fullscreen
            app.mainWindow.show()
            expect(app.mainWindow.isVisible).toBe(true)
            expect(app.mainWindow.isFullscreen()).toBe(true)

            // Rapid hide (simulating OS tearing down fullscreen while hidden) + Cast 2 show
            app.mainWindow.hide()
            expect(app.mainWindow.isVisible).toBe(false)
            val impl = app.mainWindow.nativeImpl as MacosWindowNativeImpl
            impl.notifyHostResizedFromOs(widthPx = 1280, heightPx = 720, fullscreenNow = false, maximizedNow = false)
            expect(app.mainWindow.isFullscreen()).toBe(true)

            app.mainWindow.setAspectRatio(16, 9)
            app.mainWindow.show()
            expect(app.mainWindow.isVisible).toBe(true)
            expect(app.mainWindow.isFullscreen()).toBe(true)

            // Exit fullscreen -> move & resize -> persist across hide/show and native move notification
            app.mainWindow.setFullscreen(false)
            expect(app.mainWindow.isFullscreen()).toBe(false)
            impl.notifyHostMovedFromOs(160, 120)
            app.mainWindow.setWindowSize(Size(1024, 576))
            app.mainWindow.hide()
            app.mainWindow.show()

            expect(app.mainWindow.isFullscreen()).toBe(false)
            expect(app.mainWindow.windowBounds).toEqual(Rect(160, 120, 1024, 576))
            val saved = MainWindowSavedState.fromBinaryValue(store.getValue(MainWindowSavedState.PREF_KEY))
            expect(saved).toBeNotNull(); if (saved == null) throw AssertionError("Expected saved to be non-null")
            expect(saved.fullscreen).toBe(false)
            expect(saved.toBounds()).toEqual(Rect(160, 120, 1024, 576))
            app.dispose()
        } finally {
            Application.current = prevCurrent
            GenericUI.activeFactory = prevFactory
        }

    }
}
