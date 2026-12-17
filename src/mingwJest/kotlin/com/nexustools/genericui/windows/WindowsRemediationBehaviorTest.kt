@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.windows.impl.WindowsCollapsibleSectionNativeImpl
import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsDateTimePickerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsDrawerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsSplitPaneNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStatusBarNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTextInputNativeImpl
import com.nexustools.genericui.windows.impl.WindowsToolBarNativeImpl
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.modules.os.KNodeOs
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.posix.getpid
import platform.windows.DTS_SHORTDATECENTURYFORMAT
import platform.windows.DTS_TIMEFORMAT
import platform.windows.GWL_STYLE
import platform.windows.GetClassNameW
import platform.windows.GetWindowLongPtrW
import platform.windows.HWND
import kotlin.time.TimeSource

private fun readWin32WindowClass(hwnd: HWND): String = memScoped {
    val buf = allocArray<UShortVar>(128)
    GetClassNameW(hwnd, buf, 128)
    buf.toKString()
}

@JestSuite
val windowsRemediationBehaviorSuite: JestSuiteNode = jestSuite("WindowsRemediationBehaviorTest") {

    it("networkMonitorUsesTypedKNodeOsInterfacesAndUnregistersWithoutUaf") {
        val factory = WindowsNativeFactory()
        val monitor = factory.createNetworkMonitor()
        expect(monitor is WindowsNetworkMonitorNativeImpl).toBe(true)
        val winMonitor = monitor as WindowsNetworkMonitorNativeImpl

        try {
            val expectedOnline = KNodeOs.networkInterfaces().values.any { entries ->
                entries.any { !it.internal }
            }
            expect(winMonitor.isOnline()).toEqual(expectedOnline)

            repeat(3) {
                winMonitor.setOnConnectivityChanged { _ -> }
                winMonitor.handleNativeInterfaceChange()
                winMonitor.setOnConnectivityChanged(null)
            }
        } finally {
            winMonitor.dispose()
        }

        expect(winMonitor.isDisposed).toBe(true)
        var threwAfterDispose = false
        try {
            winMonitor.isOnline()
        } catch (_: IllegalStateException) {
            threwAfterDispose = true
        }
        expect(threwAfterDispose).toBe(true)
        // Idempotent second dispose after unregister
        winMonitor.dispose()
    }

    it("win32LruGdiCacheBoundsSizePromotesOnGetAndRespectsCanEvict") {
        val evicted = mutableListOf<Int>()
        val cache = Win32LruGdiCache<String, Int>(maxEntries = 3) { evicted.add(it) }

        cache.put("a", 1)
        cache.put("b", 2)
        cache.put("c", 3)
        expect(cache.size).toEqual(3)

        // Promote "a" to MRU so "b" becomes LRU
        expect(cache.get("a")).toEqual(1)

        // Inserting "d" evicts "b" (2), keeping "a", "c", "d"
        cache.put("d", 4)
        expect(evicted).toEqual(listOf(2))
        expect(cache.get("b")).toBeNull()
        expect(cache.get("a")).toEqual(1)

        // When oldest entries are pinned (canEvict returns false), only evictable entry is dropped
        cache.put("e", 5) { it != 3 }
        expect(evicted).toEqual(listOf(2, 4))
        expect(cache.get("c")).toEqual(3)

        cache.clear()
        expect(cache.size).toEqual(0)
        expect(evicted.contains(1) && evicted.contains(3) && evicted.contains(5)).toBe(true)
    }

    it("dwmUxThemeBridgeResolvesLiveOsSurfaceColorsAndDividerRefForLightAndDark") {
        Win32DwmUxThemeBridge.clearCachedHwndState(null)
        val light = Win32DwmUxThemeBridge.resolveChromeSurfaceColors(hwnd = null, dark = false)
        val dark = Win32DwmUxThemeBridge.resolveChromeSurfaceColors(hwnd = null, dark = true)

        expect(light.background.a).toEqual(255)
        expect(dark.background.a).toEqual(255)
        expect(light.background).not.toEqual(dark.background)
        expect(light.text).not.toEqual(light.background)
        expect(dark.text).not.toEqual(dark.background)

        val lightDiv = Win32DwmUxThemeBridge.resolveDividerColorRef(hwnd = null, dark = false)
        val darkDiv = Win32DwmUxThemeBridge.resolveDividerColorRef(hwnd = null, dark = true)
        expect(lightDiv <= 0x00FFFFFFu).toBe(true)
        expect(darkDiv <= 0x00FFFFFFu).toBe(true)
        expect(lightDiv).not.toEqual(darkDiv)
    }

    it("curCodecAndSvgRasterizerAndPreferenceStoreWorkUnderKNodePlatformLock") {
        WindowsCurCodec.clearCursorCache()
        val buf = ImageBuffer(8, 8, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
        buf.fill(com.nexustools.genericui.style.color.RgbaColor(0x22, 0x88, 0xEE, 0xFF))
        val cursor = CssCustomCursor(imageBuffer = buf, hotspotX = 2, hotspotY = 3, widthPx = 8, heightPx = 8)
        val curBytes = WindowsCurCodec.encodeToCurBytes(cursor)
        expect(curBytes).toBeNotNull()
        expect(WindowsCurCodec.isValidCurBinary(curBytes!!)).toBe(true)
        expect(WindowsCurCodec.parseCurHotspot(curBytes)).toEqual(2 to 3)
        expect(WindowsCurCodec.parseCurDimensions(curBytes)).toEqual(8 to 8)

        val h1 = WindowsCurCodec.createWin32Cursor(cursor)
        val h2 = WindowsCurCodec.createWin32Cursor(cursor)
        expect(h1).toBeNotNull()
        expect(h2).toEqual(h1)
        WindowsCurCodec.clearCursorCache()

        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16"><rect x="1" y="1" width="14" height="14" fill="#336699"/></svg>"""
        val r1 = Win32SvgIconRasterizer.rasterize(svg, 16, 16)
        val r2 = Win32SvgIconRasterizer.rasterize(svg, 16, 16)
        expect(r1).toBeNotNull()
        expect(r2).toBeNotNull()
        expect(r1 !== r2).toBe(true)
        expect(r1!!.getPixel(8, 8)).toEqual(r2!!.getPixel(8, 8))

        val store = WindowsPreferenceStoreImpl("GenericUiRemediationPref_${getpid()}")
        try {
            store.clear()
            var observedKey: String? = null
            store.addChangeListener { _, k, _ -> observedKey = k }
            store.writeValue("alpha", BinaryValue.ofString("ok"))
            expect(observedKey).toEqual("alpha")
            expect(store.readValue("alpha")?.asString()).toEqual("ok")
            expect(store.keys().contains("alpha")).toBe(true)
            store.clear()
        } finally {
            store.dispose()
        }
    }

    it("textInputAndDateTimePickerIgnorePlaceholderHeuristicsAndUseTypedVariants") {
        val textInput = WindowsTextInputNativeImpl()
        val dtp = WindowsDateTimePickerNativeImpl()
        try {
            textInput.setPlaceholder("HH:MM")
            expect(textInput.nativeWidget.actualWin32ClassName).toEqual("Edit")
            expect(readWin32WindowClass(textInput.nativeWidget.hwnd!!)).toEqual("Edit")

            textInput.setPlaceholder("YYYY-MM-DD")
            expect(textInput.nativeWidget.actualWin32ClassName).toEqual("Edit")

            textInput.setAttribute("data-control-variant", "date")
            expect(textInput.nativeWidget.actualWin32ClassName).toEqual("SysDateTimePick32")
            expect(readWin32WindowClass(textInput.nativeWidget.hwnd!!)).toEqual("SysDateTimePick32")

            textInput.setAttribute("data-control-variant", "color")
            expect(textInput.nativeWidget.actualWin32ClassName).toEqual("GenericUIColorPickerW")

            // DateTimePicker must NOT flip to DTS_TIMEFORMAT from placeholderText == "HH:MM" alone
            dtp.setPlaceholder("HH:MM")
            val formatMask = 0x000F
            val styleBefore = GetWindowLongPtrW(dtp.nativeWidget.hwnd!!, GWL_STYLE).toInt()
            expect(styleBefore and formatMask).toEqual(DTS_SHORTDATECENTURYFORMAT)

            dtp.setAttribute("data-control-variant", "time")
            val styleAfter = GetWindowLongPtrW(dtp.nativeWidget.hwnd!!, GWL_STYLE).toInt()
            expect(styleAfter and formatMask).toEqual(DTS_TIMEFORMAT)
        } finally {
            textInput.dispose()
            dtp.dispose()
        }
    }

    it("nativeFactoryUsesExactContainerTokensAndDrawerRecognizesNavigationRail") {
        val factory = WindowsNativeFactory()
        val plain = factory.createContainer("my-collapse-wrapper", "div")
        val accordion = factory.createContainer("accordion", "genericui:accordion")
        val drawer = factory.createContainer("offcanvas", "genericui:drawer")
        val rail = WindowsDrawerNativeImpl()
        val statusBar = factory.createContainer("status-bar", "genericui:statusbar")
        val splitPane = factory.createContainer("split-pane", "genericui:splitpane")
        val toolBar = WindowsToolBarNativeImpl()
        try {
            expect(plain is WindowsContainerNativeImpl).toBe(true)
            expect(accordion is WindowsCollapsibleSectionNativeImpl).toBe(true)
            expect(drawer is WindowsDrawerNativeImpl).toBe(true)
            expect(statusBar is WindowsStatusBarNativeImpl).toBe(true)
            expect(splitPane is WindowsSplitPaneNativeImpl).toBe(true)

            expect(rail.measureIntrinsicSize(null, null).width).toEqual(260)
            rail.addClass("gui-adaptive-navigation-rail")
            expect(rail.measureIntrinsicSize(null, null).width).toEqual(72)

            val tbLight = toolBar.nativeWidget.surfaceBackdropResolver?.invoke(false)
            val tbDark = toolBar.nativeWidget.surfaceBackdropResolver?.invoke(true)
            expect(tbLight).toBeNotNull()
            expect(tbDark).toBeNotNull()
            expect(tbLight).not.toEqual(tbDark)

            val sb = statusBar as WindowsStatusBarNativeImpl
            val sbLight = sb.nativeWidget.surfaceBackdropResolver?.invoke(false)
            val sbDark = sb.nativeWidget.surfaceBackdropResolver?.invoke(true)
            expect(sbLight).toBeNotNull()
            expect(sbDark).toBeNotNull()
            expect(sbLight).not.toEqual(sbDark)
        } finally {
            plain.dispose()
            accordion.dispose()
            drawer.dispose()
            rail.dispose()
            statusBar.dispose()
            splitPane.dispose()
            toolBar.dispose()
        }
    }

    it("permissionManagerAndSystemTrayBehaveHonestlyAndSupportMultipleTrayInstances") {
        val mgr = WindowsPermissionManagerNativeImpl()
        val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
        try {
            val readPerm = mgr.checkPermission(PermissionId.STORAGE_READ)
            val writePerm = mgr.checkPermission(PermissionId.STORAGE_WRITE)
            expect(readPerm == PermissionStatus.GRANTED || readPerm == PermissionStatus.DENIED).toBe(true)
            expect(writePerm == PermissionStatus.GRANTED || writePerm == PermissionStatus.DENIED).toBe(true)

            // Even with interactiveWin32GuiEnabled = true, requestPermission without runtimePermissionHandler
            // must NOT fabricate an OS ConsentStore grant via MessageBoxW.
            WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
            val camId = PermissionId("camera")
            val camCurrent = mgr.checkPermission(camId)
            var requestedStatus: PermissionStatus? = null
            mgr.requestPermission(camId) { requestedStatus = it }
            expect(requestedStatus).toEqual(camCurrent)
        } finally {
            WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
            mgr.dispose()
        }

        val tray1 = WindowsSystemTrayNativeImpl()
        val tray2 = WindowsSystemTrayNativeImpl()
        try {
            expect(tray1.trayIconUid).not.toEqual(tray2.trayIconUid)
            expect(WindowsSystemTrayNativeImpl.hasActiveTray()).toBe(true)
            tray1.dispose()
            expect(WindowsSystemTrayNativeImpl.hasActiveTray()).toBe(true)
            tray2.dispose()
            expect(WindowsSystemTrayNativeImpl.hasActiveTray()).toBe(false)
        } finally {
            if (!tray1.isDisposed) tray1.dispose()
            if (!tray2.isDisposed) tray2.dispose()
        }
    }

    it("pumpVisualWindowEventsDrainsUiDispatcherBoundedByDeadline") {
        var ran = false
        val dispatcher = WindowsUiThreadDispatcherNativeImpl.activeDispatcher
            ?: WindowsUiThreadDispatcherNativeImpl()
        WindowsUiThreadDispatcherNativeImpl.attachCurrentThreadAsUiThreadIfUnset()
        dispatcher.dispatchToUi { ran = true }
        val start = TimeSource.Monotonic.markNow()
        Win32NativeWindowHost.pumpVisualWindowEvents(durationMs = 20L, dispatchVBlank = false)
        expect(ran).toBe(true)
        expect(start.elapsedNow().inWholeMilliseconds < 1000L).toBe(true)
    }
}
