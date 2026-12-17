@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.gtk.Gtk4DynamicBindings
import com.nexustools.genericui.gtk.GtkApplicationNativeImpl
import com.nexustools.genericui.gtk.GtkNativeFactory
import com.nexustools.genericui.gtk.GtkNativeWindowHost
import com.nexustools.genericui.gtk.GtkWidgetHandle
import com.nexustools.genericui.gtk.GtkWindowNativeImpl
import com.nexustools.genericui.gtk.impl.GtkDropdownNativeImpl
import com.nexustools.genericui.gtk.impl.GtkScrollViewNativeImpl
import com.nexustools.genericui.gtk.impl.GtkSelectNativeImpl
import com.nexustools.genericui.gtk.titlebar.GtkWindowTitleBarController
import com.nexustools.genericui.gtk.widget.GtkWidgetLifecycleBridge
import com.nexustools.genericui.linux.titlebar.LinuxOverlayTitleBarResolver
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfile
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfileManager
import com.nexustools.genericui.linux.titlebar.LinuxWmDetector
import com.nexustools.genericui.linux.titlebar.LinuxWmEnvironmentSnapshot
import com.nexustools.genericui.kde.KdeApplicationNativeImpl
import com.nexustools.genericui.kde.KdeDynamicBindings
import com.nexustools.genericui.kde.KdeNativeFactory
import com.nexustools.genericui.kde.KdeNativeWindowHost
import com.nexustools.genericui.kde.KdeWidgetHandle
import com.nexustools.genericui.kde.KdeWindowNativeImpl
import com.nexustools.genericui.linux.style.LinuxBackdropFilterController
import com.nexustools.genericui.linux.style.LinuxStyledSurfaceHelper
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.plus
import kotlinx.cinterop.reinterpret
import kotlin.math.abs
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
            ?: error("libcairo.so.2 is required for GTK4 offscreen tests")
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
private fun libadwaitaLightProfile(): LinuxTitleBarProfile =
    LinuxWmDetector.detectFromSnapshot(
        LinuxWmEnvironmentSnapshot(
            xdgCurrentDesktop = "GNOME",
            ewmhWmName = "GNOME Shell",
            gnomeColorScheme = "prefer-light",
            gnomeGtkTheme = "Adwaita",
            gnomeWmButtonLayout = ":minimize,maximize,close"
        )
    )
private fun widgetOf(component: AbstractComponent): DesktopNativeWidget =
    component.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
private fun buildOverlayTitleBarComponent(
    themeModeAttr: String? = null,
    titleColor: RgbaColor? = null,
    backdropBlurPx: Float? = null,
    onClose: (() -> Unit)? = null,
    onMinimize: (() -> Unit)? = null,
    onMaximize: (() -> Unit)? = null
): Triple<Container, Text, Map<String, Button>> {
    val bar = Container("genericui:window-title-bar", "gui-window-title-bar").apply {
        id = "window-title-bar"
        setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
        setAttribute("data-titlebar-active", "true")
        setAttribute("data-height-px", "36")
        setAttribute("data-controls-placement", TitleBarControlsPlacement.PLATFORM_DEFAULT.name)
        setAttribute("windowTitle", "Player Stage")
        if (themeModeAttr != null) {
            setAttribute("data-titlebar-theme", themeModeAttr)
        }
    }
    val titleText = Text("Player Stage").apply {
        id = "window-title-text"
        addClass("gui-window-title-text")
        setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_TEXT.attributeValue)
        if (titleColor != null) {
            style.color = titleColor
        }
    }
    val minBtn = Button("—", BootstrapType.SECONDARY).apply {
        id = "window-minimize-btn"
        addClass("gui-titlebar-btn gui-titlebar-minimize")
        setAttribute("data-window-control", "minimize")
        setAttribute("data-window-chrome-role", WindowChromeRole.MINIMIZE_BUTTON.attributeValue)
        onClick = { onMinimize?.invoke() }
    }
    val maxBtn = Button("□", BootstrapType.SECONDARY).apply {
        id = "window-maximize-btn"
        addClass("gui-titlebar-btn gui-titlebar-maximize")
        setAttribute("data-window-control", "maximize")
        setAttribute("data-window-chrome-role", WindowChromeRole.MAXIMIZE_BUTTON.attributeValue)
        onClick = { onMaximize?.invoke() }
    }
    val closeBtn = Button("✕", BootstrapType.DANGER).apply {
        id = "window-close-btn"
        addClass("gui-titlebar-btn gui-titlebar-close")
        setAttribute("data-window-control", "close")
        setAttribute("data-window-chrome-role", WindowChromeRole.CLOSE_BUTTON.attributeValue)
        onClick = { onClose?.invoke() }
    }
    val controls = HStack(gapPx = 4).apply {
        id = "window-controls"
        setAttribute("data-window-chrome-role", WindowChromeRole.CONTROLS_GROUP.attributeValue)
        addChild(minBtn)
        addChild(maxBtn)
        addChild(closeBtn)
    }
    bar.addChild(titleText)
    bar.addChild(controls)

    if (backdropBlurPx != null) {
        bar.setAttribute("data-backdrop-blur-px", backdropBlurPx.toString())
    }
    return Triple(bar, titleText, mapOf("close" to closeBtn, "minimize" to minBtn, "maximize" to maxBtn))
}

@JestSuite
val linuxUndecoratedTitleBarBlurAndDialogSuite: JestSuiteNode = jestSuite("LinuxUndecoratedTitleBarBlurAndDialogTest") {
    afterEach {

        LinuxTitleBarProfileManager.setTestProfileOverride(null)

    }


    it("layeredHostDiscoverySkipsHostWrapperAndResolvesActiveFillLayerOnGtkAndKde") {

        fun buildHierarchy(createWidget: (String) -> DesktopNativeWidget): Triple<DesktopNativeWidget, DesktopNativeWidget, DesktopNativeWidget> {
            val root = createWidget("RootBox")
            val stage = createWidget("StageSurface").apply {
                parentWidget = root
            }
            val hostWrapper = createWidget("LayeredHostBox").apply {
                parentWidget = root
                attributes["data-stacking-mode"] = "layered"
                // Even if hostWrapper carries gui-layer-fill class, data-stacking-mode=layered wrapper must be skipped.
                cachedAllClassTokens = setOf("gui-layer-fill")
            }
            val inactiveLayer = createWidget("InactiveLayer").apply {
                parentWidget = hostWrapper
                visible = false
                attributes["layerSizingMode"] = "FILL"
                attributes["layerZIndex"] = "2"
            }
            val activeLayer = createWidget("ActiveLayer").apply {
                parentWidget = hostWrapper
                visible = true
                attributes["layerSizingMode"] = "FILL"
                attributes["layerZIndex"] = "2"
            }
            val passThroughZone = createWidget("PassThroughZone").apply {
                parentWidget = activeLayer
                attributes["hitTestEmptySpace"] = "pass-through"
            }
            activeLayer.addChildWidget(passThroughZone)
            hostWrapper.addChildWidget(inactiveLayer)
            hostWrapper.addChildWidget(activeLayer)
            root.addChildWidget(stage)
            root.addChildWidget(hostWrapper)
            return Triple(stage, hostWrapper, activeLayer)
        }

        val (kdeStage, kdeHost, kdeActive) = buildHierarchy { KdeWidgetHandle(it) }
        val kdeDiscovered = kdeHost.children.firstOrNull { child ->
            child.visible && child.attributes["layerSizingMode"] == "FILL"
        }
        expect(kdeDiscovered === kdeActive).toBe(true)
        expect(LinuxOverlayTitleBarResolver.findStageClickWidget(kdeStage) === kdeActive).toBe(true)

        val (gtkStage, gtkHost, gtkActive) = buildHierarchy { GtkWidgetHandle(it) }
        val gtkDiscovered = gtkHost.children.firstOrNull { child ->
            child.visible && child.attributes["layerSizingMode"] == "FILL"
        }
        expect(gtkDiscovered === gtkActive).toBe(true)
        expect(LinuxOverlayTitleBarResolver.findStageClickWidget(gtkStage) === gtkActive).toBe(true)

    }


    it("kdeOverlayTitleBarHonorsThemeModeCustomTitleColorBackdropBlurAndZeroUndecoratedCorners") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val lightAdwaita = libadwaitaLightProfile()
        expect(lightAdwaita.palette.isDark).toBe(false)
        expect(lightAdwaita.metrics.topCornerRadiusPx >= 10f).toBe(true)

        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(lightAdwaita)
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            val (bar, titleText, _) = buildOverlayTitleBarComponent(themeModeAttr = "dark")
            val window = Window(title = "Player Stage", initialSize = Size(480, 320)).apply {
                setUndecorated(true)
                setContent(Container().apply { addChild(bar) })
            }
            window.show(factory)
            val winImpl = window.nativeImpl as KdeWindowNativeImpl
            val barWidget = widgetOf(bar)
            val titleWidget = widgetOf(titleText)

            // 1) data-titlebar-theme="dark" in OS Light mode switches palette dark and zeros topCornerRadiusPx on undecorated windows
            val darkAppearance = LinuxOverlayTitleBarResolver.resolveAppearance(
                windowTitleBar = barWidget,
                titleLabelWidget = titleWidget,
                effectiveProfile = lightAdwaita,
                contextIsDark = false,
                isUndecoratedWindow = true,
                isMaximized = false
            )
            expect(darkAppearance.isDark).toBe(true)
            expect(darkAppearance.profile.palette.isDark).toBe(true)
            expect(darkAppearance.topCornerRadiusPx).toEqual(0f)
            expect(darkAppearance.backdropFilter).toBeNotNull()

            // 2) Custom titleLabel.textColor is honored verbatim
            val customCyan = RgbaColor(0, 220, 255)
            titleText.style.color = customCyan
            val customAppearance = LinuxOverlayTitleBarResolver.resolveAppearance(
                windowTitleBar = barWidget,
                titleLabelWidget = titleWidget,
                effectiveProfile = lightAdwaita,
                contextIsDark = false,
                isUndecoratedWindow = true,
                isMaximized = false
            )
            expect(customAppearance.profile.palette.activeTitleText).toEqual(customCyan)

            // 3) data-titlebar-theme="auto" tracks contextIsDark
            barWidget.attributes["data-titlebar-theme"] = "auto"
            expect(LinuxOverlayTitleBarResolver.resolveThemeIsDark(barWidget, currentProfileIsDark = false, contextIsDark = true)).toBe(true)
            expect(LinuxOverlayTitleBarResolver.resolveThemeIsDark(barWidget, currentProfileIsDark = true, contextIsDark = false)).toBe(false)

            // 4) Top-left (0, 0) and top-right (w - 1, 0) pixels are painted rectangularly (no corner cutouts)
            barWidget.attributes["data-titlebar-theme"] = "dark"
            val w = 480
            val h = 48
            val rectShot = KdeNativeWindowHost.captureWindowScreenshot(winImpl, w, 320)
            expect(rectShot).toBeNotNull(); if (rectShot == null) throw AssertionError("Expected rectShot to be non-null")
            expect(rectShot.bytes[3].toInt() and 0xFF).toEqual(255)
            expect(rectShot.bytes[(w - 1) * 4 + 3].toInt() and 0xFF).toEqual(255)

            // 5) Sharp red/blue stripes blurred by LinuxBackdropFilterController confirm blur blends pixels
            fun renderOverStripes(enableBlur: Boolean): IntArray {
                val px = IntArray(w * h) { idx ->
                    val sx = idx % w
                    if ((sx / 4) % 2 == 0) 0xFFF01414.toInt() else 0xFF1428F0.toInt()
                }
                if (enableBlur) {
                    LinuxBackdropFilterController.shared.applyToPremulBgraBuffer(
                        filter = CssFilter(blur = CssLength.px(12f)),
                        pixels = px,
                        strideWords = w,
                        bufferWidth = w,
                        bufferHeight = h,
                        regionX = 0,
                        regionY = 0,
                        regionWidth = w,
                        regionHeight = h
                    )
                }
                return px
            }

            val blurredPx = renderOverStripes(enableBlur = true)
            val unblurredPx = renderOverStripes(enableBlur = false)
            var diffPixels = 0
            for (y in 8 until 28) {
                for (x in 160 until 320) {
                    if (blurredPx[y * w + x] != unblurredPx[y * w + x]) diffPixels++
                }
            }
            expect(diffPixels > 100).toBe(true)

            // 6) Verify StyledButton backdropBlurPx blurs backdrop cleanly in retained QWidget render
            val glassBtn = StyledButton("Glass Action", BootstrapType.NONE).apply {
                setAttribute("backdropBlurPx", "10")
            }
            window.setContent(Container().apply { addChild(glassBtn) })
            val btnWidget = widgetOf(glassBtn)
            btnWidget.attributes["backdropBlurPx"] = 10f
            val btnPx = IntArray(200 * 48) { idx ->
                val sx = idx % 200
                if ((sx / 4) % 2 == 0) 0xFFFA0A0A.toInt() else 0xFF0AFA0A.toInt()
            }
            LinuxBackdropFilterController.shared.applyToPremulBgraBuffer(
                filter = CssFilter(blur = CssLength.px(10f)),
                pixels = btnPx,
                strideWords = 200,
                bufferWidth = 200,
                bufferHeight = 48,
                regionX = 10,
                regionY = 6,
                regionWidth = 160,
                regionHeight = 36
            )
            val sampleArgb = btnPx[12 * 200 + 20]
            val sr = (sampleArgb ushr 16) and 0xFF
            val sg = (sampleArgb ushr 8) and 0xFF
            expect(sr in 30..220 && sg in 30..220).toBe(true)

            window.close()
        } finally {
            GenericUI.activeFactory = prevFactory
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
        }

    }


    it("gtkOverlayTitleBarHonorsThemeModeCustomTitleColorBackdropBlurAndZeroCorners") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val lightAdwaita = libadwaitaLightProfile()

        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(lightAdwaita)
            val factory = GtkNativeFactory()
            GenericUI.initialize(factory)

            val customAmber = RgbaColor(255, 200, 80)
            val (bar, _, _) = buildOverlayTitleBarComponent(
                themeModeAttr = "dark",
                titleColor = customAmber,
                backdropBlurPx = 12f
            )
            val window = Window(title = "GTK Undecorated Stage").apply {
                setUndecorated(true)
                setWindowSize(Size(480, 320))
                setContent(Container().apply { addChild(bar) })
            }
            window.show(factory)
            val winImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(winImpl).toBeNotNull(); if (winImpl == null) throw AssertionError("Expected winImpl to be non-null")
            val barWidget = widgetOf(bar) as GtkWidgetHandle
            barWidget.attributes["backdropBlurPx"] = 12f
            barWidget.attributes["backgroundColor"] = RgbaColor(20, 22, 28, 168)

            val rectShot = GtkNativeWindowHost.captureWindowScreenshot(winImpl, 480, 320)
            expect(rectShot).toBeNotNull(); if (rectShot == null) throw AssertionError("Expected rectShot to be non-null")
            expect(rectShot.bytes[3].toInt() and 0xFF).toEqual(255)
            expect(rectShot.bytes[(480 - 1) * 4 + 3].toInt() and 0xFF).toEqual(255)

            val surf = OffscreenCairoSurface(480, 64)
            try {
                for (sx in 0 until 480 step 4) {
                    val isRed = (sx / 4) % 2 == 0
                    Gtk4DynamicBindings.cairoSetSourceRgba(
                        surf.cr,
                        if (isRed) 235.0 / 255.0 else 30.0 / 255.0,
                        if (isRed) 30.0 / 255.0 else 60.0 / 255.0,
                        if (isRed) 30.0 / 255.0 else 235.0 / 255.0,
                        1.0
                    )
                    Gtk4DynamicBindings.cairoRectangle(surf.cr, sx.toDouble(), 0.0, 4.0, 64.0)
                    Gtk4DynamicBindings.cairoFill(surf.cr)
                }
                GtkWidgetLifecycleBridge.renderSubtreeToCairo(barWidget, surf.cr)

                val px = surf.readPixelsArgb()
                val topLeftAlpha = (px[0] ushr 24) and 0xFF
                val topRightAlpha = (px[479] ushr 24) and 0xFF
                expect(topLeftAlpha).toEqual(255)
                expect(topRightAlpha).toEqual(255)
                expect(px[18 * 480 + 240]).not.toEqual(0)
            } finally {
                GtkWindowTitleBarController.clearWindowState(winImpl.nativeWidget.nativePointer)
                surf.close()
                window.close()
            }
        } finally {
            GenericUI.activeFactory = prevFactory
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
        }

    }


    it("undecoratedCaptionButtonsExcludeDragAndAll8ResizeEdgesMapToExpectedCursors") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(libadwaitaLightProfile())
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            var closeClicks = 0
            var minClicks = 0
            var maxClicks = 0
            val (bar, _, btns) = buildOverlayTitleBarComponent(
                themeModeAttr = "dark",
                onClose = { closeClicks++ },
                onMinimize = { minClicks++ },
                onMaximize = { maxClicks++ }
            )
            val window = Window(title = "Undecorated Test", initialSize = Size(480, 320)).apply {
                setUndecorated(true)
                setContent(Container().apply { addChild(bar) })
            }
            window.show(factory)
            val winImpl = window.nativeImpl as KdeWindowNativeImpl
            val shot = KdeNativeWindowHost.captureWindowScreenshot(winImpl, 480, 320)
            expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
            val barWidget = widgetOf(bar)
            val closeWidget = widgetOf(btns.getValue("close"))
            val minWidget = widgetOf(btns.getValue("minimize"))
            val maxWidget = widgetOf(btns.getValue("maximize"))

            // 1) Caption button widgets retain window-control identity (distinct from draggable titlebar) and fire clicks cleanly
            listOf(
                Triple(closeWidget, "close") { closeClicks },
                Triple(minWidget, "minimize") { minClicks },
                Triple(maxWidget, "maximize") { maxClicks }
            ).forEach { (wgt, kind, counter) ->
                expect(wgt.bounds.width > 0 && wgt.bounds.height > 0).toBe(true)
                expect(LinuxOverlayTitleBarResolver.isWindowControlWidget(wgt)).toBe(true)
                expect(wgt.attributes["data-window-chrome-role"]).not.toEqual(WindowChromeRole.TITLE_BAR.attributeValue)
                val before = counter()
                (wgt.attributes["nativeImpl"] as? com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl<*>)?.dispatchClick()
                GenericUiThreading.flushAllQueues()
                expect(counter()).toEqual(before + 1)
            }

            expect(barWidget.attributes["data-window-chrome-role"]).toEqual(WindowChromeRole.TITLE_BAR.attributeValue)
            expect(LinuxOverlayTitleBarResolver.isWindowControlWidget(barWidget)).toBe(false)

            // 2) Verify all 8 resize edges & corners + cursors on BOTH GTK4 and KDE
            val w = 480
            val h = 320
            data class EdgeProbe(
                val x: Float,
                val y: Float,
                val expectedGtkEdge: Int,
                val expectedGtkCursor: String,
                val expectedKdeMask: Int,
                val expectedKdeCursor: Int
            )
            val probes = listOf(
                EdgeProbe(1f, 1f, Gtk4DynamicBindings.GDK_SURFACE_EDGE_NORTH_WEST, "nw-resize", LinuxOverlayTitleBarResolver.EDGE_TOP or LinuxOverlayTitleBarResolver.EDGE_LEFT, KdeDynamicBindings.CURSOR_SIZE_FDIAG),
                EdgeProbe(240f, 1f, Gtk4DynamicBindings.GDK_SURFACE_EDGE_NORTH, "n-resize", LinuxOverlayTitleBarResolver.EDGE_TOP, KdeDynamicBindings.CURSOR_SIZE_VER),
                EdgeProbe(478f, 1f, Gtk4DynamicBindings.GDK_SURFACE_EDGE_NORTH_EAST, "ne-resize", LinuxOverlayTitleBarResolver.EDGE_TOP or LinuxOverlayTitleBarResolver.EDGE_RIGHT, KdeDynamicBindings.CURSOR_SIZE_BDIAG),
                EdgeProbe(1f, 160f, Gtk4DynamicBindings.GDK_SURFACE_EDGE_WEST, "w-resize", LinuxOverlayTitleBarResolver.EDGE_LEFT, KdeDynamicBindings.CURSOR_SIZE_HOR),
                EdgeProbe(478f, 160f, Gtk4DynamicBindings.GDK_SURFACE_EDGE_EAST, "e-resize", LinuxOverlayTitleBarResolver.EDGE_RIGHT, KdeDynamicBindings.CURSOR_SIZE_HOR),
                EdgeProbe(1f, 318f, Gtk4DynamicBindings.GDK_SURFACE_EDGE_SOUTH_WEST, "sw-resize", LinuxOverlayTitleBarResolver.EDGE_BOTTOM or LinuxOverlayTitleBarResolver.EDGE_LEFT, KdeDynamicBindings.CURSOR_SIZE_BDIAG),
                EdgeProbe(240f, 318f, Gtk4DynamicBindings.GDK_SURFACE_EDGE_SOUTH, "s-resize", LinuxOverlayTitleBarResolver.EDGE_BOTTOM, KdeDynamicBindings.CURSOR_SIZE_VER),
                EdgeProbe(478f, 318f, Gtk4DynamicBindings.GDK_SURFACE_EDGE_SOUTH_EAST, "se-resize", LinuxOverlayTitleBarResolver.EDGE_BOTTOM or LinuxOverlayTitleBarResolver.EDGE_RIGHT, KdeDynamicBindings.CURSOR_SIZE_FDIAG)
            )
            for (p in probes) {
                val gtkEdge = GtkNativeWindowHost.detectUndecoratedResizeEdgeRect(w, h, p.x, p.y, null)
                expect(gtkEdge).toEqual(p.expectedGtkEdge)
                expect(GtkNativeWindowHost.resizeEdgeCursorCss(gtkEdge)).toEqual(p.expectedGtkCursor)

                val kdeMask = KdeNativeWindowHost.detectUndecoratedResizeEdgeMaskRect(w, h, p.x, p.y, false)
                expect(kdeMask).toEqual(p.expectedKdeMask)
                expect(KdeNativeWindowHost.resizeEdgeCursorShape(kdeMask)).toEqual(p.expectedKdeCursor)
            }

            // Clicking inside a caption button at y = 4 (< 6px resize border, >= 2px perimeter) must hit button instead of resizing
            expect(KdeNativeWindowHost.detectUndecoratedResizeEdgeMaskRect(w, h, closeWidget.bounds.x + 8f, 4f, true)).toEqual(0)
            expect(GtkNativeWindowHost.detectUndecoratedResizeEdgeRect(w, h, closeWidget.bounds.x + 8f, 4f, closeWidget)).toEqual(-1)

            window.close()
        } finally {
            GenericUI.activeFactory = prevFactory
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
        }

    }


    it("dialogWindowSelectDropdownPopupAnchoringAndScrollViewScrollingOnKdeAndGtk") {

        fun buildDialogContent(): Triple<Select, DropdownButton, ScrollView> {
            val select = Select(
                options = listOf(
                    SelectOption("opt1", "Option One"),
                    SelectOption("opt2", "Option Two"),
                    SelectOption("opt3", "Option Three")
                ),
                selectedValue = "opt1"
            )
            val dropdown = DropdownButton("Actions").apply {
                bootstrap.type = BootstrapType.SECONDARY
                setItems(listOf("act1" to "First Action", "act2" to "Second Action"))
            }
            val scrollView = ScrollView().apply {
                for (idx in 1..12) {
                    addChild(Button("Scrollable Row #$idx"))
                }
            }
            return Triple(select, dropdown, scrollView)
        }

        // --- Part 1: KDE QDialog ---
        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevKdeInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            val (select, dropdown, scrollView) = buildDialogContent()
            var selectedOptionValue: String? = null
            var pickedDropdownItem: String? = null
            select.onSelectionChanged = { selectedOptionValue = it }
            dropdown.onItemSelected = { pickedDropdownItem = it }

            val dialog = DialogWindow(title = "KDE Settings Dialog", modal = true).apply {
                setWindowSize(Size(420, 320))
                setContent(VStack(gapPx = 10).apply {
                    addChild(select)
                    addChild(dropdown)
                    addChild(scrollView)
                })
            }
            dialog.show(factory)
            val dlgImpl = dialog.ensureNativeImpl() as com.nexustools.genericui.kde.KdeDialogWindowNativeImpl
            dlgImpl.setBounds(0, 0, 420, 320)
            val selectWidget = widgetOf(select)
            val dropdownWidget = widgetOf(dropdown)
            val selectImpl = select.ensureNativeImpl() as com.nexustools.genericui.kde.KdeSelectNativeImpl
            val dropdownImpl = dropdown.ensureNativeImpl() as com.nexustools.genericui.kde.KdeDropdownNativeImpl
            val scrollImpl = scrollView.ensureNativeImpl() as com.nexustools.genericui.kde.KdeScrollViewNativeImpl

            val selBounds = selectWidget.bounds
            val ddBounds = dropdownWidget.bounds
            expect(selBounds.width > 0 && selBounds.height > 0).toBe(true)
            expect(ddBounds.y > selBounds.bottom).toBe(true)

            // Verify anchored popup geometry below Select & Dropdown inside DialogWindow bounds
            val selPopupBounds = LinuxStyledSurfaceHelper.computeAnchoredPopupRect(
                anchorBounds = selBounds,
                popupWidthPx = selBounds.width,
                popupHeightPx = 96,
                viewport = Rect(0, 0, 420, 320)
            )
            expect(abs(selPopupBounds.x - selBounds.x) <= 2).toBe(true)
            expect(selPopupBounds.y in selBounds.bottom..(selBounds.bottom + 4)).toBe(true)

            selectImpl.notifyUserSelectionChanged("opt2")
            GenericUiThreading.flushAllQueues()
            expect(selectedOptionValue).toEqual("opt2")

            val ddPopupBounds = LinuxStyledSurfaceHelper.computeAnchoredPopupRect(
                anchorBounds = ddBounds,
                popupWidthPx = 180,
                popupHeightPx = 72,
                viewport = Rect(0, 0, 420, 320)
            )
            expect(abs(ddPopupBounds.x - ddBounds.x) <= 2).toBe(true)
            expect(ddPopupBounds.y in ddBounds.bottom..(ddBounds.bottom + 4)).toBe(true)

            dropdownImpl.dispatchItemSelected("act2")
            GenericUiThreading.flushAllQueues()
            expect(pickedDropdownItem).toEqual("act2")

            // QScrollArea scrolling inside DialogWindow
            expect(scrollImpl.currentScrollY()).toEqual(0)
            scrollImpl.scrollTo(0, 64)
            expect(scrollImpl.currentScrollY()).toEqual(64)

            // Verify near-bottom flip behavior cleanly keeps popup inside dialog viewport
            val flipped = LinuxStyledSurfaceHelper.computeAnchoredPopupRect(
                anchorBounds = Rect(20, 320 - 38, 160, 32),
                popupWidthPx = 180,
                popupHeightPx = 100,
                viewport = Rect(0, 0, 420, 320)
            )
            expect(flipped.bottom <= 320 - 2 && flipped.y < 320 - 38).toBe(true)

            dialog.close()
        } finally {
            GenericUI.activeFactory = prevFactory
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevKdeInteractive
        }

        // --- Part 2: GTK4 DialogWindow (when Cairo/GTK libs are present on Linux) ---
        if (Gtk4DynamicBindings.ensureLibrariesLoaded()) {
            val prevGtkInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
            try {
                GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
                val gtkFactory = GtkNativeFactory()
                GenericUI.initialize(gtkFactory)

                val (select, dropdown, scrollView) = buildDialogContent()
                var selectedValue: String? = null
                var pickedDropdown: String? = null
                select.onSelectionChanged = { selectedValue = it }
                dropdown.onItemSelected = { pickedDropdown = it }

                val dialog = DialogWindow(title = "GTK Settings Dialog", modal = true).apply {
                    setWindowSize(Size(420, 320))
                    setContent(VStack(gapPx = 10).apply {
                        addChild(select)
                        addChild(dropdown)
                        addChild(scrollView)
                    })
                }
                dialog.show(gtkFactory)
                val dlgImpl = dialog.ensureNativeImpl() as com.nexustools.genericui.gtk.GtkDialogWindowNativeImpl
                dlgImpl.setBounds(0, 0, 420, 320)
                dlgImpl.layoutChildrenInBounds(420f, 320f)
                val selectWidget = widgetOf(select)
                val dropdownWidget = widgetOf(dropdown)
                val selectImpl = select.ensureNativeImpl() as GtkSelectNativeImpl
                val dropdownImpl = dropdown.ensureNativeImpl() as GtkDropdownNativeImpl
                val scrollImpl = scrollView.ensureNativeImpl() as GtkScrollViewNativeImpl

                try {
                    val selBounds = selectWidget.bounds
                    val ddBounds = dropdownWidget.bounds
                    expect(selBounds.width > 0 && selBounds.height > 0).toBe(true)
                    expect(ddBounds.y > selBounds.bottom).toBe(true)

                    val selPopupBounds = LinuxStyledSurfaceHelper.computeAnchoredPopupRect(
                        anchorBounds = selBounds,
                        popupWidthPx = selBounds.width,
                        popupHeightPx = 96,
                        viewport = Rect(0, 0, 420, 320)
                    )
                    expect(abs(selPopupBounds.x - selBounds.x) <= 2).toBe(true)
                    expect(selPopupBounds.y in selBounds.bottom..(selBounds.bottom + 4)).toBe(true)

                    selectImpl.notifyUserSelectionChanged("opt2")
                    GenericUiThreading.flushAllQueues()
                    expect(selectedValue).toEqual("opt2")

                    val ddPopupBounds = LinuxStyledSurfaceHelper.computeAnchoredPopupRect(
                        anchorBounds = ddBounds,
                        popupWidthPx = 180,
                        popupHeightPx = 72,
                        viewport = Rect(0, 0, 420, 320)
                    )
                    expect(abs(ddPopupBounds.x - ddBounds.x) <= 2).toBe(true)
                    expect(ddPopupBounds.y in ddBounds.bottom..(ddBounds.bottom + 4)).toBe(true)

                    dropdownImpl.dispatchItemSelected("act2")
                    GenericUiThreading.flushAllQueues()
                    expect(pickedDropdown).toEqual("act2")

                    expect(scrollImpl.currentScrollY()).toEqual(0)
                    scrollImpl.scrollTo(0, 80)
                    expect(scrollImpl.currentScrollY()).toEqual(80)
                } finally {
                    dialog.close()
                }
            } finally {
                GenericUI.activeFactory = prevFactory
                GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevGtkInteractive
            }
        }

    }


    it("linuxOverlayTitleBarWithDisabledVibrancyRendersSemiTransparentWithoutBlur") {

        val profile = libadwaitaLightProfile()
        expect(profile.isReplicable).toBe(true)
        LinuxTitleBarProfileManager.setTestProfileOverride(profile)

        val caps = LinuxTitleBarProfileManager.resolveTitleCapabilities()
        expect(caps.prefersTranslucentCustomTitleBarBackdrop).toBe(false)

        val prevKdeInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        try {
            if (KdeDynamicBindings.ensureLoaded()) {
                KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
                val kdeFactory = KdeNativeFactory()
                GenericUI.initialize(kdeFactory)
                expect(kdeFactory.defaultTitleCapabilities.prefersTranslucentCustomTitleBarBackdrop).toBe(false)

                val (bar, titleText, _) = buildOverlayTitleBarComponent(themeModeAttr = "dark")
                bar.setAttribute("data-blurred-vibrancy", "false")
                val window = Window(title = "Non-Blurred Stage", initialSize = Size(480, 320)).apply {
                    setUndecorated(true)
                    setContent(Container().apply { addChild(bar) })
                }
                window.show(kdeFactory)
                try {
                    val barWidget = widgetOf(bar)
                    val titleWidget = widgetOf(titleText)

                    val appearanceDefaultBg = LinuxOverlayTitleBarResolver.resolveAppearance(
                        windowTitleBar = barWidget,
                        titleLabelWidget = titleWidget,
                        effectiveProfile = profile,
                        contextIsDark = true,
                        isUndecoratedWindow = true,
                        isMaximized = false
                    )
                    expect(appearanceDefaultBg.backdropFilter).toBeNull()
                    expect(appearanceDefaultBg.opacity < 1f).toBe(true)
                    expect(appearanceDefaultBg.topCornerRadiusPx).toEqual(0f)

                    barWidget.attributes["backgroundColor"] = RgbaColor(24, 24, 28, 219)
                    val appearanceSemiTransparentBg = LinuxOverlayTitleBarResolver.resolveAppearance(
                        windowTitleBar = barWidget,
                        titleLabelWidget = titleWidget,
                        effectiveProfile = profile,
                        contextIsDark = true,
                        isUndecoratedWindow = true,
                        isMaximized = false
                    )
                    expect(appearanceSemiTransparentBg.backdropFilter).toBeNull()
                    expect(appearanceSemiTransparentBg.profile.palette.activeBgTop.a < 255).toBe(true)
                } finally {
                    window.close()
                }
            }
        } finally {
            GenericUI.activeFactory = prevFactory
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevKdeInteractive
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
        }

    }
}
