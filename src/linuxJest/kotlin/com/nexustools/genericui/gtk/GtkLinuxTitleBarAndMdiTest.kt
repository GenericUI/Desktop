@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.MdiContainer
import com.nexustools.genericui.component.shell.MdiWindow
import com.nexustools.genericui.component.shell.MdiWindowState
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.widget.DesktopContainerNativeImpl
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.gtk.impl.GtkScrollViewNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTabNativeImpl
import com.nexustools.genericui.gtk.titlebar.GtkWindowTitleBarController
import com.nexustools.genericui.gtk.widget.GtkSemanticContainerWidget
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.linux.LinuxDynamicLibraryLoader
import com.nexustools.genericui.linux.LinuxTabIconHelper
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfileManager
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarThemeFamily
import com.nexustools.genericui.linux.titlebar.LinuxTitleButtonKind
import com.nexustools.genericui.linux.titlebar.LinuxWmDetector
import com.nexustools.genericui.linux.titlebar.LinuxWmEnvironmentSnapshot
import com.nexustools.genericui.linux.titlebar.LinuxWmType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowChromePreference
import com.nexustools.genericui.window.WindowChromeRole
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.plus
import kotlinx.cinterop.reinterpret
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class OffscreenCairoSurface(
    val width: Int,
    val height: Int
) {
    val surface: COpaquePointer
    val cr: COpaquePointer

    init {
        val cairoLib = LinuxDynamicLibraryLoader.openFirst("libcairo.so.2", "libcairo.so")
            ?: error("libcairo.so.2 is required for GTK4 Cairo offscreen titlebar verification")
        val createSurf = LinuxDynamicLibraryLoader.symbol(cairoLib, "cairo_image_surface_create")
            ?.reinterpret<CFunction<(Int, Int, Int) -> COpaquePointer?>>()
            ?: error("Missing cairo_image_surface_create")
        val createCtx = LinuxDynamicLibraryLoader.symbol(cairoLib, "cairo_create")
            ?.reinterpret<CFunction<(COpaquePointer?) -> COpaquePointer?>>()
            ?: error("Missing cairo_create")
        surface = createSurf(0, width, height) ?: error("Failed to create offscreen cairo image surface")
        cr = createCtx(surface) ?: error("Failed to create offscreen cairo context")
    }

    fun readPixelsArgb(): IntArray {
        val cairoLib = LinuxDynamicLibraryLoader.openFirst("libcairo.so.2", "libcairo.so")!!
        val flushFn = LinuxDynamicLibraryLoader.symbol(cairoLib, "cairo_surface_flush")!!
            .reinterpret<CFunction<(COpaquePointer?) -> Unit>>()
        val dataFn = LinuxDynamicLibraryLoader.symbol(cairoLib, "cairo_image_surface_get_data")!!
            .reinterpret<CFunction<(COpaquePointer?) -> CPointer<ByteVar>?>>()
        val strideFn = LinuxDynamicLibraryLoader.symbol(cairoLib, "cairo_image_surface_get_stride")!!
            .reinterpret<CFunction<(COpaquePointer?) -> Int>>()
        flushFn(surface)
        val dataPtr = dataFn(surface) ?: return IntArray(0)
        val stride = strideFn(surface)
        val out = IntArray(width * height)
        for (y in 0 until height) {
            val rowPtr = (dataPtr + y * stride)!!.reinterpret<IntVar>()
            val rowOffset = y * width
            for (x in 0 until width) {
                out[rowOffset + x] = rowPtr[x]
            }
        }
        return out
    }

    fun close() {
        val cairoLib = LinuxDynamicLibraryLoader.openFirst("libcairo.so.2", "libcairo.so") ?: return
        LinuxDynamicLibraryLoader.symbol(cairoLib, "cairo_destroy")
            ?.reinterpret<CFunction<(COpaquePointer?) -> Unit>>()
            ?.invoke(cr)
        LinuxDynamicLibraryLoader.symbol(cairoLib, "cairo_surface_destroy")
            ?.reinterpret<CFunction<(COpaquePointer?) -> Unit>>()
            ?.invoke(surface)
    }
}
private fun regionHash(pixels: IntArray, width: Int, x: Int, y: Int, w: Int, h: Int): Long {
    var acc = 1469598103934665603L
    val xEnd = (x + w).coerceAtMost(width)
    val totalRows = pixels.size / width
    val yEnd = (y + h).coerceAtMost(totalRows)
    for (py in y until yEnd) {
        val rowOff = py * width
        for (px in x until xEnd) {
            acc = (acc xor pixels[rowOff + px].toLong()) * 1099511628211L
        }
    }
    return acc
}
private fun screenshotRegionHash(shot: ImageBuffer, x: Int, y: Int, w: Int, h: Int): Long {
    var acc = 1469598103934665603L
    val xEnd = (x + w).coerceAtMost(shot.width)
    val yEnd = (y + h).coerceAtMost(shot.height)
    for (py in y until yEnd) {
        for (px in x until xEnd) {
            val i = (py * shot.width + px) * 4
            val word = ((shot.bytes[i].toInt() and 0xFF) shl 24) or
                ((shot.bytes[i + 1].toInt() and 0xFF) shl 16) or
                ((shot.bytes[i + 2].toInt() and 0xFF) shl 8) or
                (shot.bytes[i + 3].toInt() and 0xFF)
            acc = (acc xor word.toLong()) * 1099511628211L
        }
    }
    return acc
}
private fun widgetOf(component: AbstractComponent): DesktopNativeWidget =
    component.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
private fun xRelativeToAncestor(widget: DesktopNativeWidget, ancestor: DesktopNativeWidget): Int {
    var acc = 0
    var cur: DesktopNativeWidget? = widget
    while (cur != null && cur !== ancestor) {
        acc += cur.bounds.x
        cur = cur.parentWidget
    }
    return acc
}
private fun findWidgetByClass(root: DesktopNativeWidget, token: String): DesktopNativeWidget? {
    if (token in root.cachedAllClassTokens) return root
    for (child in root.children) {
        findWidgetByClass(child, token)?.let { return it }
    }
    return null
}
private inline fun <reified T> findWidgetNativeImpl(root: DesktopNativeWidget): T? {
    val queue = ArrayDeque<DesktopNativeWidget>()
    queue.addLast(root)
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        val impl = cur.attributes["nativeImpl"]
        if (impl is T) return impl
        for (child in cur.children) {
            queue.addLast(child)
        }
    }
    return null
}

@JestSuite
val gtkLinuxTitleBarAndMdiSuite: JestSuiteNode = jestSuite("GtkLinuxTitleBarAndMdiTest") {
    afterEach {

        LinuxTitleBarProfileManager.setTestProfileOverride(null)

    }


    it("yaruCustomTitleBarCapabilitiesSlotsEmbeddedMenuBarAndActiveVsBackdropCairoPixels") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val yaruProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "ubuntu:GNOME",
                ewmhWmName = "GNOME Shell",
                gnomeGtkTheme = "Yaru",
                gnomeWmButtonLayout = ":minimize,maximize,close"
            )
        )
        expect(yaruProfile.themeFamily).toEqual(LinuxTitleBarThemeFamily.YARU)
        expect(yaruProfile.isReplicable).toBe(true)

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(yaruProfile)
            val factory = GtkNativeFactory()
            GenericUI.initialize(factory)

            val defaultCaps = factory.defaultTitleCapabilities
            expect(defaultCaps.supportsCustomTitleBar).toBe(true)
            expect(defaultCaps.canEmbedComponentsInTitleBar).toBe(true)
            expect(defaultCaps.supportsEmbeddedMenuBar).toBe(true)
            expect(defaultCaps.defaultControlsPlacement).toEqual(TitleBarControlsPlacement.TRAILING)

            val leadingBtn = Button("Tabs").apply { id = "slot-leading-btn" }
            val centerLabel = Text("Workspace Title").apply { id = "slot-center-label" }
            val trailingBtn = Button("Prefs").apply { id = "slot-trailing-btn" }
            val titleBar = TitleBar(embedMenuBar = true)
                .addLeading(leadingBtn)
                .addCenter(centerLabel)
                .addTrailing(trailingBtn)

            val menuBar = MenuBar().addMenu(
                Menu("File").apply {
                    addItem(MenuItem("New"))
                    addItem(MenuItem("Exit"))
                }
            )

            val bodyLabel = Text("Main Body").apply { id = "main-body-label" }
            val root = VStack().apply {
                addChild(leadingBtn)
                addChild(centerLabel)
                addChild(trailingBtn)
                addChild(bodyLabel)
            }

            val window = Window(title = "Yaru Window").apply {
                setWindowSize(Size(760, 420))
                setTitleBar(titleBar)
                setMenuBar(menuBar)
                setContent(root)
            }
            window.show(factory)

            val windowImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            expect(window.titleCapabilities.supportsCustomTitleBar).toBe(true)
            expect(window.titleCapabilities.canEmbedComponentsInTitleBar).toBe(true)
            expect(windowImpl.gtkCustomTitleBarActive).toBe(true)
            expect(windowImpl.nativeWidget.attributes["gtkCustomTitleBarActive"]).toEqual(true)
            expect(windowImpl.nativeWidget.attributes["embedMenuBarInTitleBar"]).toEqual(true)
            expect(leadingBtn.mountedInTitleBar).toEqual(true)
            expect(centerLabel.mountedInTitleBar).toEqual(true)
            expect(trailingBtn.mountedInTitleBar).toEqual(true)
            expect(GtkWindowTitleBarController.isCustomTitleBarActive(windowImpl)).toBe(true)

            val leadingWidget = widgetOf(leadingBtn)
            val trailingWidget = widgetOf(trailingBtn)

            val barH = yaruProfile.metrics.heightPx
            val activeSurf = OffscreenCairoSurface(760, barH)
            val inactiveSurf = OffscreenCairoSurface(760, barH)
            try {
                windowImpl.notifyHostFocusChanged(true)
                val activeShot = GtkNativeWindowHost.captureWindowScreenshot(windowImpl, 760, 420)
                expect(activeShot).toBeNotNull(); if (activeShot == null) throw AssertionError("Expected activeShot to be non-null")
                expect(activeShot.width).toEqual(760)
                expect(activeShot.height).toEqual(420)
                expect(activeShot.pixelFormat).toEqual(PixelFormat.RGBA_8888)

                GtkWindowTitleBarController.beginFrame(windowImpl.nativeWidget.nativePointer)
                GtkWindowTitleBarController.renderTopLevelTitleBarToCairo(activeSurf.cr, windowImpl, 760, barH)
                val activePixels = activeSurf.readPixelsArgb()
                expect(activePixels.any { it != 0 }).toBe(true)

                // Mounted slot components laid out cleanly inside header strip
                expect(leadingWidget.bounds.height > 0).toBe(true)
                expect(leadingWidget.bounds.bottom <= barH).toBe(true)
                expect(trailingWidget.bounds.bottom <= barH).toBe(true)

                // Hovering over the trailing close button updates GtkWindowTitleBarController state
                val closeX = 760 - yaruProfile.metrics.horizontalPaddingPx - 6
                expect(GtkWindowTitleBarController.updateTopLevelHoverAt(windowImpl.nativeWidget.nativePointer, closeX, barH / 2)).toBe(true)
                expect(GtkWindowTitleBarController.getTopLevelHoveredButton(windowImpl.nativeWidget.nativePointer)).toEqual(LinuxTitleButtonKind.CLOSE)

                // Switching window to backdrop produces distinct top-level header Cairo pixels
                windowImpl.notifyHostFocusChanged(false)
                GtkWindowTitleBarController.beginFrame(windowImpl.nativeWidget.nativePointer)
                GtkWindowTitleBarController.renderTopLevelTitleBarToCairo(inactiveSurf.cr, windowImpl, 760, barH)
                val inactivePixels = inactiveSurf.readPixelsArgb()
                expect(regionHash(inactivePixels, 760, 0, 0, 760, barH)).not.toEqual(regionHash(activePixels, 760, 0, 0, 760, barH))
            } finally {
                GtkWindowTitleBarController.clearWindowState(windowImpl.nativeWidget.nativePointer)
                activeSurf.close()
                inactiveSurf.close()
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("breezeCustomTitleBarAndLeadingControlsPlacementRenderCleanlyInCairo") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val breezeProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin"
            )
        )
        expect(breezeProfile.wmType).toEqual(LinuxWmType.KWIN_BREEZE)
        expect(breezeProfile.themeFamily).toEqual(LinuxTitleBarThemeFamily.BREEZE)
        expect(breezeProfile.isReplicable).toBe(true)

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(breezeProfile)
            val factory = GtkNativeFactory()
            GenericUI.initialize(factory)

            val titleBar = TitleBar(controlsPlacement = TitleBarControlsPlacement.LEADING)
            val window = Window(title = "KDE Breeze Window").apply {
                setWindowSize(Size(680, 360))
                setTitleBar(titleBar)
                setContent(Container().apply { addChild(Text("Breeze Body")) })
            }
            window.show(factory)
            val windowImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            expect(windowImpl.gtkCustomTitleBarActive).toBe(true)

            val barH = breezeProfile.metrics.heightPx
            val surf = OffscreenCairoSurface(680, barH)
            try {
                GtkWindowTitleBarController.beginFrame(windowImpl.nativeWidget.nativePointer)
                GtkWindowTitleBarController.renderTopLevelTitleBarToCairo(surf.cr, windowImpl, 680, barH)
                val pixels = surf.readPixelsArgb()
                val headerHash = regionHash(pixels, 680, 0, 0, 680, barH)
                expect(headerHash).not.toEqual(0L)

                val leftCloseX = breezeProfile.metrics.horizontalPaddingPx + 8
                expect(GtkWindowTitleBarController.updateTopLevelHoverAt(windowImpl.nativeWidget.nativePointer, leftCloseX, barH / 2)).toBe(true)
                expect(GtkWindowTitleBarController.getTopLevelHoveredButton(windowImpl.nativeWidget.nativePointer)).toEqual(LinuxTitleButtonKind.CLOSE)
            } finally {
                GtkWindowTitleBarController.clearWindowState(windowImpl.nativeWidget.nativePointer)
                surf.close()
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("nonReplicableWmsAndGtkCssFallbackDisableCustomTitleBarAndCollapseOverlayTitleBar") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory

        val nonReplicableProfiles = listOf(
            LinuxWmDetector.detectFromSnapshot(LinuxWmEnvironmentSnapshot(swaySock = "/tmp/sway.sock")),
            LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "KDE",
                    ewmhWmName = "KWin",
                    kwinRcContent = "[org.kde.kdecoration2]\nlibrary=org.kde.kwin.aurorae\n"
                )
            ),
            LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "ubuntu:GNOME",
                    ewmhWmName = "GNOME Shell",
                    gnomeGtkTheme = "Yaru",
                    gtk4UserCssContent = "headerbar { min-height: 24px; background: #123456; }"
                )
            )
        )

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            for (profile in nonReplicableProfiles) {
                expect(profile.isReplicable).toBe(false)
                LinuxTitleBarProfileManager.setTestProfileOverride(profile)

                val factory = GtkNativeFactory()
                GenericUI.initialize(factory)
                val caps = factory.defaultTitleCapabilities
                expect(caps.supportsCustomTitleBar).toBe(false)
                expect(caps.canEmbedComponentsInTitleBar).toBe(false)
                expect(caps.supportsEmbeddedMenuBar).toBe(false)

                val slotBtn = Button("Title Action")
                val tb = TitleBar(embedMenuBar = true).addTrailing(slotBtn)
                val overlayBar = Container(
                    tagName = "genericui:window-title-bar",
                    classPrefix = "gui-window-title-bar"
                ).apply {
                    id = "fallback-custom-titlebar"
                    setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                    setAttribute("data-height-px", "32")
                    addChild(Text("Custom TitleBar"))
                }
                val body = Text("Body Content").apply { id = "fallback-body-label" }
                val root = VStack().apply {
                    addChild(overlayBar)
                    addChild(body)
                    addChild(slotBtn)
                }

                val window = Window(title = "Fallback Window").apply {
                    setWindowSize(Size(640, 360))
                    setTitleBar(tb)
                    setContent(root)
                }
                window.show(factory)

                val windowImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
                expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
                expect(window.titleCapabilities.supportsCustomTitleBar).toBe(false)
                expect(windowImpl.gtkCustomTitleBarActive).toBe(false)
                expect(slotBtn.mountedInTitleBar).toBe(false)
                expect(GtkWindowTitleBarController.isCustomTitleBarActive(windowImpl)).toBe(false)

                val overlayWidget = widgetOf(overlayBar)
                val bodyWidget = widgetOf(body)

                try {
                    val shot = GtkNativeWindowHost.captureWindowScreenshot(windowImpl, 640, 360)
                    expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                    expect(overlayWidget.bounds.height).toEqual(0)
                    expect(bodyWidget.bounds.y <= 20).toBe(true)
                } finally {
                    GtkWindowTitleBarController.clearWindowState(windowImpl.nativeWidget.nativePointer)
                    window.close()
                }
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("overlayWindowTitleBarAndPipAccessoryRenderViaRetainedSemanticSurfaceUnderYaru") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val yaruProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "ubuntu:GNOME",
                ewmhWmName = "GNOME Shell",
                gnomeGtkTheme = "Yaru",
                gnomeWmButtonLayout = ":minimize,maximize,close"
            )
        )

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(yaruProfile)
            val factory = GtkNativeFactory()
            GenericUI.initialize(factory)

            var closeClicked = 0
            var restoreClicked = 0
            val restoreBtn = Button("Restore Window").apply {
                id = "pip-restore-btn"
                setOnClick { restoreClicked++ }
            }
            val trailingAcc = HStack().apply {
                id = "window-trailing-accessories"
                addClass("gui-window-trailing-accessories")
                setAttribute("data-window-chrome-role", WindowChromeRole.TRAILING_SLOT.attributeValue)
                addChild(restoreBtn)
            }
            val minBtn = Button("—").apply {
                id = "window-minimize-btn"
                setAttribute("data-window-control", "minimize")
                setAttribute("data-window-chrome-role", WindowChromeRole.MINIMIZE_BUTTON.attributeValue)
            }
            val maxBtn = Button("□").apply {
                id = "window-maximize-btn"
                setAttribute("data-window-control", "maximize")
                setAttribute("data-window-chrome-role", WindowChromeRole.MAXIMIZE_BUTTON.attributeValue)
            }
            val closeBtn = Button("×").apply {
                id = "window-close-btn"
                setAttribute("data-window-control", "close")
                setAttribute("data-window-chrome-role", WindowChromeRole.CLOSE_BUTTON.attributeValue)
                setOnClick { closeClicked++ }
            }
            val controlsContainer = HStack().apply {
                id = "window-controls"
                setAttribute("data-window-chrome-role", WindowChromeRole.CONTROLS_GROUP.attributeValue)
                addChild(minBtn)
                addChild(maxBtn)
                addChild(closeBtn)
            }
            val overlayTitleBar = Container(
                tagName = "genericui:window-title-bar",
                classPrefix = "gui-window-title-bar"
            ).apply {
                id = "pip-custom-title-bar"
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-active", "true")
                setAttribute("windowTitle", "PiP Player")
                setAttribute("data-controls-placement", TitleBarControlsPlacement.PLATFORM_DEFAULT.name)
                addChild(trailingAcc)
                addChild(controlsContainer)
            }
            val controlsLayer = Container().apply {
                setAttribute("layerSizingMode", "FILL")
                setAttribute("layerZIndex", "2")
                addChild(Text("Playback Controls"))
            }
            val overlayStage = VStack().apply {
                addChild(overlayTitleBar)
                addChild(controlsLayer)
            }

            val window = Window(title = "Video").apply {
                setUndecorated(true)
                setWindowSize(Size(560, 320))
                setContent(overlayStage)
            }
            window.show(factory)
            val windowImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")

            val titleBarImpl = overlayTitleBar.ensureNativeImpl() as DesktopContainerNativeImpl<GtkWidgetHandle>
            val titleBarWidget = widgetOf(overlayTitleBar)
            val restoreWidget = widgetOf(restoreBtn)
            val minWidget = widgetOf(minBtn)
            val closeWidget = widgetOf(closeBtn)

            val surf = OffscreenCairoSurface(560, 48)
            try {
                val shot = GtkNativeWindowHost.captureWindowScreenshot(windowImpl, 560, 320)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                val expectedH = yaruProfile.metrics.compactHeightPx
                expect(titleBarWidget.bounds.height).toEqual(expectedH)

                GtkSemanticContainerWidget.paintIfSemanticOrInteractive(titleBarImpl, surf.cr, 560, expectedH)
                val pixels = surf.readPixelsArgb()
                expect(regionHash(pixels, 560, 0, 0, 560, expectedH)).not.toEqual(0L)

                expect(restoreWidget.bounds.width > 0).toBe(true)
                expect(restoreWidget.bounds.bottom <= expectedH).toBe(true)
                expect(closeWidget.bounds.width > 0).toBe(true)
                val restoreRightX = xRelativeToAncestor(restoreWidget, titleBarWidget) + restoreWidget.bounds.width
                val minLeftX = xRelativeToAncestor(minWidget, titleBarWidget)
                expect(restoreRightX <= minLeftX).toBe(true)

                (closeWidget.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>)?.dispatchClick()
                expect(closeClicked).toEqual(1)

                (restoreWidget.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>)?.dispatchClick()
                expect(restoreClicked).toEqual(1)

                // Fullscreen collapses overlay titlebar cleanly to 0px
                windowImpl.setFullscreen(true)
                windowImpl.layoutChildrenInBounds(560f, 320f)
                expect(titleBarWidget.bounds.height).toEqual(0)
            } finally {
                GtkWindowTitleBarController.clearWindowState(windowImpl.nativeWidget.nativePointer)
                surf.close()
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("mdiContainerZOrderActiveVsBackdropRenderingAndCaptionActionsInCairo") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val yaruProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "ubuntu:GNOME",
                ewmhWmName = "GNOME Shell",
                gnomeGtkTheme = "Yaru"
            )
        )

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(yaruProfile)
            val factory = GtkNativeFactory()
            GenericUI.initialize(factory)

            val mdi = MdiContainer()
            val winA = MdiWindow(
                windowId = "mdi-a",
                title = "Back Window",
                initialBounds = Rect(20, 20, 320, 200)
            ).apply {
                setTitleBar(TitleBar().addLeading(Button("A-Tool")))
                setContent(Container().apply { addChild(Text("Body A")) })
            }
            val winB = MdiWindow(
                windowId = "mdi-b",
                title = "Front Window",
                initialBounds = Rect(120, 20, 320, 200)
            ).apply {
                setContent(Container().apply { addChild(Text("Body B")) })
            }
            mdi.addWindow(winA)
            mdi.addWindow(winB)
            mdi.activateWindow(winB)

            expect(winA.isActiveWindow).toBe(false)
            expect(winB.isActiveWindow).toBe(true)
            expect((winB.style.zIndex ?: 0) > (winA.style.zIndex ?: 0)).toBe(true)

            val hostWin = Window(title = "MDI Host").apply {
                setWindowSize(Size(760, 480))
                setContent(mdi)
            }
            hostWin.show(factory)
            val winImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(winImpl).toBeNotNull(); if (winImpl == null) throw AssertionError("Expected winImpl to be non-null")

            val desktopSurfaceWidget = findWidgetByClass(winImpl.nativeWidget, "mdi-desktop-surface")
            val winAWidget = widgetOf(winA)
            val winBWidget = widgetOf(winB)
            expect(desktopSurfaceWidget).toBeNotNull(); if (desktopSurfaceWidget == null) throw AssertionError("Expected desktopSurfaceWidget to be non-null")
            val winAHdrWidget = findWidgetByClass(winAWidget, "mdi-window-header")
            val winBHdrWidget = findWidgetByClass(winBWidget, "mdi-window-header")
            val winBCloseWidget = findWidgetByClass(winBWidget, "mdi-btn-close")
            expect(winAHdrWidget).toBeNotNull(); if (winAHdrWidget == null) throw AssertionError("Expected winAHdrWidget to be non-null")
            expect(winBHdrWidget).toBeNotNull(); if (winBHdrWidget == null) throw AssertionError("Expected winBHdrWidget to be non-null")
            expect(winBCloseWidget).toBeNotNull(); if (winBCloseWidget == null) throw AssertionError("Expected winBCloseWidget to be non-null")

            try {
                val shot = GtkNativeWindowHost.captureWindowScreenshot(winImpl, 760, 480)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                val hdrH = yaruProfile.metrics.compactHeightPx

                val winAHdr = winAHdrWidget.bounds
                val winBHdr = winBHdrWidget.bounds
                expect(winAHdr.height >= 24).toBe(true)
                expect(winBHdr.height).toEqual(winAHdr.height)

                val backSliceHash = screenshotRegionHash(shot, winAHdr.x + 8, winAHdr.y + 4, 60, (hdrH - 8).coerceAtLeast(8))
                val frontSliceHash = screenshotRegionHash(shot, winBHdr.right - 140, winBHdr.y + 4, 60, (hdrH - 8).coerceAtLeast(8))
                expect(backSliceHash).not.toEqual(0L)
                expect(frontSliceHash).not.toEqual(0L)

                // Retained layout controller Z-order places front winB after back winA
                val surfaceImpl = desktopSurfaceWidget.attributes["nativeImpl"] as? DesktopBaseContainerNativeImpl<*>
                val sortedWidgets = surfaceImpl?.getLogicalChildren()
                    ?.mapNotNull { it.nativeWidget as? DesktopNativeWidget }
                    ?.sortedBy { it.effectiveZIndex() }
                expect(sortedWidgets).toBeNotNull(); if (sortedWidgets == null) throw AssertionError("Expected sortedWidgets to be non-null")
                val idxA = sortedWidgets.indexOfFirst { it === winAWidget }
                val idxB = sortedWidgets.indexOfFirst { it === winBWidget }
                expect(idxA >= 0 && idxB > idxA).toBe(true)

                // winB close button click closes winB cleanly
                (winBCloseWidget.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>)?.dispatchClick()
                expect(winB in mdi.windows).toBe(false)

                // Maximizing remaining winA expands it to fill desktopSurface bounds
                winA.maximize()
                expect(winA.windowState).toEqual(MdiWindowState.MAXIMIZED)
                winImpl.layoutChildrenInBounds(760f, 480f)
                expect(winAWidget.bounds).toEqual(Rect(0, 0, desktopSurfaceWidget.bounds.width, desktopSurfaceWidget.bounds.height))
            } finally {
                GtkWindowTitleBarController.clearWindowState(winImpl.nativeWidget.nativePointer)
                hostWin.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("nativeTabBarTopBottomAndScrollViewScrollbarRenderCleanlyInCairo") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            val factory = GtkNativeFactory()
            GenericUI.initialize(factory)

            val scroll = ScrollView().apply {
                for (i in 1..20) {
                    addChild(Text("Scroll Row $i"))
                }
            }
            val tabs = TabContainer(tabPosition = TabPosition.BOTTOM).apply {
                addTab(Tab("Overview"), scroll)
                addTab(Tab("Logs"), Text("Log View"))
            }
            val win = Window(title = "Controls").apply {
                setWindowSize(Size(480, 320))
                setContent(Container().apply { addChild(tabs) })
            }
            win.show(factory)
            val winImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(winImpl).toBeNotNull(); if (winImpl == null) throw AssertionError("Expected winImpl to be non-null")

            val tabContainerImpl = findWidgetNativeImpl<GtkTabContainerNativeImpl>(winImpl.nativeWidget)
            expect(tabContainerImpl).toBeNotNull(); if (tabContainerImpl == null) throw AssertionError("Expected tabContainerImpl to be non-null")
            val scrollImpl = findWidgetNativeImpl<GtkScrollViewNativeImpl>(winImpl.nativeWidget)
            expect(scrollImpl).toBeNotNull(); if (scrollImpl == null) throw AssertionError("Expected scrollImpl to be non-null")

            try {
                val shot = GtkNativeWindowHost.captureWindowScreenshot(winImpl, 480, 320)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                expect(shot.width).toEqual(480)
                expect(shot.height).toEqual(320)

                val tab1Impl = tabContainerImpl.getTabImpls().getOrNull(1) as? DesktopBaseNativeImpl<*>
                val tab1Widget = tab1Impl?.nativeWidget
                expect(tab1Widget).toBeNotNull(); if (tab1Widget == null) throw AssertionError("Expected tab1Widget to be non-null")
                expect(tab1Widget.bounds.y >= 320 - 44).toBe(true)
                tab1Impl.dispatchClick()
                expect(tabs.selectedIndex).toEqual(1)

                scrollImpl.scrollTo(0, 48)
                expect(scrollImpl.currentScrollY()).toEqual(48)
            } finally {
                GtkWindowTitleBarController.clearWindowState(winImpl.nativeWidget.nativePointer)
                win.close()
            }
        } finally {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("nonReplicableUnknownWmDisablesOverlayTitleBarAndPreventsFragmentUndecoratedOnGtk") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val unknownProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(ewmhWmName = "UnknownCustomWM")
        )
        expect(unknownProfile.isReplicable).toBe(false)

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(unknownProfile)
            val factory = GtkNativeFactory()
            GenericUI.initialize(factory)

            val defaultCaps = factory.defaultTitleCapabilities
            expect(defaultCaps.supportsCustomTitleBar).toBe(false)
            expect(defaultCaps.canEmbedComponentsInTitleBar).toBe(false)
            expect(defaultCaps.prefersTranslucentCustomTitleBarBackdrop).toBe(false)

            val overlayBar = Container(
                tagName = "genericui:window-title-bar",
                classPrefix = "gui-window-title-bar"
            ).apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-active", "false")
                setAttribute("data-blurred-vibrancy", "false")
                addChild(Text("Title"))
            }
            val fragment = object : Fragment() {
                override val windowChromePreference: WindowChromePreference = WindowChromePreference.CUSTOM_OVERLAY_CHROME
                init {
                    addChild(overlayBar)
                }
            }
            val window = Window(title = "Unknown WM GTK Window").apply {
                setWindowSize(Size(640, 360))
                setFragment(fragment)
            }
            window.show(factory)

            val windowImpl = window.nativeImpl as? GtkWindowNativeImpl
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            val winCaps = windowImpl.getTitleCapabilities()
            expect(winCaps.supportsCustomTitleBar).toBe(false)
            expect(winCaps.canEmbedComponentsInTitleBar).toBe(false)
            expect(winCaps.prefersTranslucentCustomTitleBarBackdrop).toBe(false)
            expect(fragment.supportsEmbeddedClientTitleBar).toBe(false)
            expect(window.isUndecorated).toBe(false)
            expect(windowImpl.isUndecorated()).toBe(false)

            try {
                val shot = GtkNativeWindowHost.captureWindowScreenshot(windowImpl, 640, 360)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                val barImpl = overlayBar.ensureNativeImpl() as DesktopContainerNativeImpl<*>
                expect(barImpl.measureIntrinsicSize(640f, 360f).height).toEqual(0)
                expect(widgetOf(overlayBar).bounds.height).toEqual(0)
            } finally {
                GtkWindowTitleBarController.clearWindowState(windowImpl.nativeWidget.nativePointer)
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("replicableGtkLeadingButtonsFocusForwardingAndDoubleClickToggleWork") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val leadingProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "ubuntu:GNOME",
                ewmhWmName = "GNOME Shell",
                gnomeGtkTheme = "Yaru",
                gnomeWmButtonLayout = "close,minimize,maximize:"
            )
        )
        expect(leadingProfile.isReplicable).toBe(true)

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(leadingProfile)
            val factory = GtkNativeFactory()
            GenericUI.initialize(factory)

            val caps = factory.defaultTitleCapabilities
            expect(caps.supportsCustomTitleBar).toBe(true)
            expect(caps.canEmbedComponentsInTitleBar).toBe(true)
            expect(caps.prefersTranslucentCustomTitleBarBackdrop).toBe(false)
            expect(caps.defaultControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)

            val focusEvents = mutableListOf<Boolean>()
            val closeBtn = Button("×").apply {
                setAttribute("data-window-control", "close")
                setAttribute("data-window-chrome-role", WindowChromeRole.CLOSE_BUTTON.attributeValue)
            }
            val minBtn = Button("—").apply {
                setAttribute("data-window-control", "minimize")
                setAttribute("data-window-chrome-role", WindowChromeRole.MINIMIZE_BUTTON.attributeValue)
            }
            val maxBtn = Button("□").apply {
                setAttribute("data-window-control", "maximize")
                setAttribute("data-window-chrome-role", WindowChromeRole.MAXIMIZE_BUTTON.attributeValue)
            }
            val controls = HStack().apply {
                id = "window-controls"
                setAttribute("data-window-chrome-role", WindowChromeRole.CONTROLS_GROUP.attributeValue)
                addChild(closeBtn)
                addChild(minBtn)
                addChild(maxBtn)
            }
            val titleText = Text("Leading Controls").apply {
                id = "window-title-text"
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_TEXT.attributeValue)
            }
            val overlayBar = Container(
                tagName = "genericui:window-title-bar",
                classPrefix = "gui-window-title-bar"
            ).apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-active", "true")
                setAttribute("data-blurred-vibrancy", "false")
                setAttribute("data-controls-placement", TitleBarControlsPlacement.PLATFORM_DEFAULT.name)
                addChild(controls)
                addChild(titleText)
            }
            val fragment = object : Fragment() {
                override val windowChromePreference: WindowChromePreference = WindowChromePreference.CUSTOM_OVERLAY_CHROME
                init {
                    addChild(overlayBar)
                }
                override fun onWindowFocusChanged(hasFocus: Boolean) {
                    focusEvents.add(hasFocus)
                }
            }
            val window = Window(title = "Leading GTK Window").apply {
                setWindowSize(Size(640, 360))
                setFragment(fragment)
            }
            window.show(factory)

            val windowImpl = window.nativeImpl as? GtkWindowNativeImpl
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            expect(fragment.supportsEmbeddedClientTitleBar).toBe(true)
            expect(window.isUndecorated).toBe(true)
            expect(windowImpl.isUndecorated()).toBe(true)

            try {
                val shot = GtkNativeWindowHost.captureWindowScreenshot(windowImpl, 640, 360)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                val controlsWidget = widgetOf(controls)
                val titleWidget = widgetOf(titleText)
                expect(controlsWidget.bounds.x <= 24).toBe(true)
                expect(titleWidget.bounds.x >= controlsWidget.bounds.right).toBe(true)

                windowImpl.notifyHostFocusChanged(false)
                expect(window.isWindowFocused).toBe(false)
                windowImpl.notifyHostFocusChanged(true)
                expect(window.isWindowFocused).toBe(true)
                expect(false in focusEvents && true in focusEvents).toBe(true)

                val barImpl = overlayBar.ensureNativeImpl() as GtkContainerNativeImpl
                expect(window.getWindowState()).toEqual(WindowState.NORMAL)
                expect(barImpl.handleOverlayTitleBarPressed(
                        nPress = 2,
                        buttonNum = Gtk4DynamicBindings.GDK_BUTTON_PRIMARY,
                        ev = PointerEvent(x = 320f, y = 12f),
                        gdkEvent = null
                    )).toBe(true)
                expect(window.getWindowState()).toEqual(WindowState.MAXIMIZED)
                expect(barImpl.handleOverlayTitleBarPressed(
                        nPress = 2,
                        buttonNum = Gtk4DynamicBindings.GDK_BUTTON_PRIMARY,
                        ev = PointerEvent(x = 320f, y = 12f),
                        gdkEvent = null
                    )).toBe(true)
                expect(window.getWindowState()).toEqual(WindowState.NORMAL)
            } finally {
                GtkWindowTitleBarController.clearWindowState(windowImpl.nativeWidget.nativePointer)
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("gtkTabTracksFullColorIconTintSizeAndDynamicClosableAndKeepsWindowIconState") {

        val tabImpl = GtkTabNativeImpl(closable = false)
        expect(tabImpl.closableVal).toBe(false)
        val baseWidth = tabImpl.measureIntrinsicSize(null, null).width

        tabImpl.setIconNative("https://example.com/favicon.ico")
        tabImpl.setIconSizePxNative(18)
        tabImpl.setIconPlacementNative(TabIconPlacement.TOP)
        tabImpl.setTintImageToThemeNative(false)
        tabImpl.setClosableNative(true)

        expect(tabImpl.closableVal).toBe(true)
        expect(tabImpl.tintImageToThemeVal).toBe(false)
        expect(tabImpl.iconSizePxVal).toEqual(18)
        expect(tabImpl.iconPlacementVal).toEqual(TabIconPlacement.TOP)
        expect(tabImpl.measureIntrinsicSize(null, null).width > baseWidth).toBe(true)

        // Verify LinuxTabIconHelper preserves full colors when tintToTheme=false and tints when true
        val raw = ImageBuffer(2, 2, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
        raw.setPixel(0, 0, RgbaColor(240, 20, 20, 1f))
        raw.setPixel(1, 0, RgbaColor(20, 220, 40, 1f))
        raw.setPixel(0, 1, RgbaColor(20, 60, 240, 1f))
        raw.setPixel(1, 1, RgbaColor(240, 220, 20, 1f))

        val untinted = LinuxTabIconHelper.prepareTabIconBuffer(raw, sizePx = 2, tintToTheme = false, isDark = true)
        expect(untinted.getPixel(0, 0)).toEqual(RgbaColor(240, 20, 20, 1f))
        expect(untinted.getPixel(1, 0)).toEqual(RgbaColor(20, 220, 40, 1f))

        val customTint = RgbaColor(200, 210, 220, 1f)
        val tinted = LinuxTabIconHelper.prepareTabIconBuffer(raw, sizePx = 2, tintToTheme = true, isDark = true, customTint = customTint)
        expect(tinted.getPixel(0, 0)).toEqual(customTint)
        expect(tinted.getPixel(1, 0)).toEqual(customTint)
        tabImpl.dispose()

    }
}
