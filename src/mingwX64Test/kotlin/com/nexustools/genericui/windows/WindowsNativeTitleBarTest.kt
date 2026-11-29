@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.dock.PanelWindow
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopScrollViewNativeImpl
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.windows.impl.WindowsScrollViewNativeImpl
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import platform.windows.GetClientRect
import platform.windows.GetScrollInfo
import platform.windows.GetWindowLongW
import platform.windows.GWL_STYLE
import platform.windows.HTCAPTION
import platform.windows.HTCLIENT
import platform.windows.HTCLOSE
import platform.windows.HTMAXBUTTON
import platform.windows.HTMINBUTTON
import platform.windows.HTSYSMENU
import platform.windows.HWND
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.IsWindowVisible
import platform.windows.MapWindowPoints
import platform.windows.POINT
import platform.windows.RDW_ALLCHILDREN
import platform.windows.RDW_INVALIDATE
import platform.windows.RDW_UPDATENOW
import platform.windows.RECT
import platform.windows.RedrawWindow
import platform.windows.SB_LINEDOWN
import platform.windows.SB_LINEUP
import platform.windows.SB_PAGEDOWN
import platform.windows.SB_VERT
import platform.windows.SCROLLINFO
import platform.windows.SIF_PAGE
import platform.windows.SIF_POS
import platform.windows.SIF_RANGE
import platform.windows.SendMessageW
import platform.windows.UpdateWindow
import platform.windows.WM_NCLBUTTONDOWN
import platform.windows.WM_NCLBUTTONUP
import platform.windows.WM_NCMOUSELEAVE
import platform.windows.WM_NCMOUSEMOVE
import platform.windows.WM_VSCROLL
import platform.windows.WS_VSCROLL
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val windowsNativeTitleBarSuite: JestSuiteNode = jestSuite("WindowsNativeTitleBarTest") {

    it("testVisualStyleGenerationDetectionAcrossAllWindowsVersions") {

        expect(Win32DwmUxThemeBridge.detectVisualStyleGeneration(
                forceMajor = 10,
                forceMinor = 0,
                forceBuild = 22631,
                dwmEnabled = true,
                uxThemeActive = true
            )).toEqual(Win32VisualStyleGeneration.WIN11_MICA_FLUENT)
        expect(Win32DwmUxThemeBridge.detectVisualStyleGeneration(
                forceMajor = 10,
                forceMinor = 0,
                forceBuild = 19045,
                dwmEnabled = true,
                uxThemeActive = true
            )).toEqual(Win32VisualStyleGeneration.WIN10_FLUENT)
        expect(Win32DwmUxThemeBridge.detectVisualStyleGeneration(
                forceMajor = 6,
                forceMinor = 3,
                forceBuild = 9600,
                dwmEnabled = true,
                uxThemeActive = true
            )).toEqual(Win32VisualStyleGeneration.WIN8_AERO)
        expect(Win32DwmUxThemeBridge.detectVisualStyleGeneration(
                forceMajor = 6,
                forceMinor = 1,
                forceBuild = 7601,
                dwmEnabled = true,
                uxThemeActive = true
            )).toEqual(Win32VisualStyleGeneration.VISTA_7_AERO_GLASS)
        expect(Win32DwmUxThemeBridge.detectVisualStyleGeneration(
                forceMajor = 6,
                forceMinor = 1,
                forceBuild = 7601,
                dwmEnabled = false,
                uxThemeActive = true
            )).toEqual(Win32VisualStyleGeneration.UXTHEME_BASIC)
        expect(Win32DwmUxThemeBridge.detectVisualStyleGeneration(
                forceMajor = 6,
                forceMinor = 1,
                forceBuild = 7601,
                dwmEnabled = false,
                uxThemeActive = false
            )).toEqual(Win32VisualStyleGeneration.WIN32_CLASSIC)

    }


    it("testTitleBarKindDistinguishesStandardWindowAndToolWindow") {

        val standard = Win32TitleBarKind.STANDARD_WINDOW
        val tool = Win32TitleBarKind.TOOL_WINDOW
        val dialog = Win32TitleBarKind.DIALOG_WINDOW
        val dockedHeader = Win32TitleBarKind.DOCKED_PANEL_HEADER

        expect(standard.usesSmallCaptionMetrics).toBe(false)
        expect(standard.allowMinimizeMaximizeButtons).toBe(true)
        expect(standard.defaultShowWindowIcon).toBe(true)
        expect(standard.defaultShowMinimizeButton).toBe(true)
        expect(standard.defaultShowMaximizeButton).toBe(true)
        expect(standard.defaultShowCloseButton).toBe(true)
        expect(standard.defaultCaptionButtonWidthPx).toEqual(46)
        expect(standard.defaultGlyphSizePx).toEqual(10)
        expect(standard.uxThemeCaptionPartId).toEqual(Win32DwmUxThemeBridge.WP_CAPTION)
        expect(standard.uxThemeCloseButtonPartId).toEqual(Win32DwmUxThemeBridge.WP_CLOSEBUTTON)
        expect(standard.win11CornerPreference).toEqual(Win32DwmUxThemeBridge.DWMWCP_ROUND)
        expect(standard.win11BackdropType).toEqual(Win32DwmUxThemeBridge.DWMSBT_MAINWINDOW)

        expect(tool.usesSmallCaptionMetrics).toBe(true)
        expect(tool.allowMinimizeMaximizeButtons).toBe(false)
        expect(tool.defaultShowWindowIcon).toBe(false)
        expect(tool.defaultShowMinimizeButton).toBe(false)
        expect(tool.defaultShowMaximizeButton).toBe(false)
        expect(tool.defaultShowCloseButton).toBe(true)
        expect(tool.defaultCaptionButtonWidthPx).toEqual(28)
        expect(tool.defaultGlyphSizePx).toEqual(8)
        expect(tool.uxThemeCaptionPartId).toEqual(Win32DwmUxThemeBridge.WP_SMALLCAPTION)
        expect(tool.uxThemeCloseButtonPartId).toEqual(Win32DwmUxThemeBridge.WP_SMALLCLOSEBUTTON)
        expect(tool.win11CornerPreference).toEqual(Win32DwmUxThemeBridge.DWMWCP_ROUNDSMALL)
        expect(tool.win11BackdropType).toEqual(Win32DwmUxThemeBridge.DWMSBT_TRANSIENTWINDOW)

        expect(tool.defaultFallbackHeightPx < standard.defaultFallbackHeightPx).toBe(true)
        expect(dialog.allowMinimizeMaximizeButtons).toBe(false)
        expect(dockedHeader.defaultShowCloseButton).toBe(false)

    }


    it("testPanelWindowAndDockWindowUseToolTitleBarKindWithSharedComponentEmbedding") {

        val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = false
        try {
            GenericUI.initialize(WindowsNativeFactory())

            val mainWindow = Window(title = "Main App Window")
            val mainBackBtn = Button(text = "← Back")
            mainWindow.setTitleBar(TitleBar(customTitleBar = true).addLeading(mainBackBtn))
            mainWindow.show()
            val mainImpl = mainWindow.ensureNativeImpl() as WindowsWindowNativeImpl
            expect(mainImpl.titleBarKind).toEqual(Win32TitleBarKind.STANDARD_WINDOW)
            expect(mainImpl.getTitleBarInstructions()?.leadingComponents?.size).toEqual(1)

            val panelWindow = PanelWindow(title = "Layers Tool Panel", ownerWindow = mainWindow)
            val panelActionBtn = Button(text = "+ Layer")
            panelWindow.setTitleBar(TitleBar(customTitleBar = true).addTrailing(panelActionBtn))
            panelWindow.show()
            val panelImpl = panelWindow.ensureNativeImpl() as WindowsWindowNativeImpl
            expect(panelImpl.isToolModalWindow).toBe(true)
            expect(panelImpl.titleBarKind).toEqual(Win32TitleBarKind.TOOL_WINDOW)
            expect(panelImpl.getTitleBarInstructions()?.showMinimizeButton).toEqual(false)
            expect(panelImpl.getTitleBarInstructions()?.showMaximizeButton).toEqual(false)
            expect(panelImpl.getTitleBarInstructions()?.showWindowIcon).toEqual(false)
            expect(panelImpl.getTitleBarInstructions()?.trailingComponents?.size).toEqual(1)
            expect((panelImpl.nativeWidget.dwExStyle and Win32HwndHandle.WS_EX_TOOLWINDOW) != 0L).toBe(true)
            expect(panelImpl.nativeWidget.dwStyle and Win32HwndHandle.WS_MINIMIZEBOX).toEqual(0L)
            expect(panelImpl.nativeWidget.dwStyle and Win32HwndHandle.WS_MAXIMIZEBOX).toEqual(0L)

            val dockWindowImpl = WindowsDockWindowNativeImpl()
            dockWindowImpl.applyTitleBarInstructions(TitleBar().addLeading(Button(text = "Dock Action")))
            expect(dockWindowImpl.titleBarKind).toEqual(Win32TitleBarKind.TOOL_WINDOW)
            expect(dockWindowImpl.getTitleBarInstructions()?.leadingComponents?.size).toEqual(1)
            expect(dockWindowImpl.getTitleBarInstructions()?.showMinimizeButton).toEqual(false)
            expect(dockWindowImpl.getTitleBarInstructions()?.showMaximizeButton).toEqual(false)
        } finally {
            WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        }

    }


    it("testPaletteResolutionAcrossThemesAndAccentLuminance") {

        val win11Dark = Win32DwmUxThemeBridge.resolveTitleBarPalette(
            hwnd = null,
            isWindowActive = true,
            kind = Win32TitleBarKind.STANDARD_WINDOW,
            generation = Win32VisualStyleGeneration.WIN11_MICA_FLUENT,
            isDark = true,
            colorPrevalence = false,
            accentColorRef = null
        )
        expect(win11Dark.isDark).toBe(true)
        expect(win11Dark.captionBgColor).toEqual(Win32DwmUxThemeBridge.colorRefRgb(32, 32, 32))
        expect(win11Dark.captionTextColor).toEqual(Win32DwmUxThemeBridge.colorRefRgb(255, 255, 255))
        expect(win11Dark.captionButtonWidthPx).toEqual(46)

        val win11ToolLight = Win32DwmUxThemeBridge.resolveTitleBarPalette(
            hwnd = null,
            isWindowActive = true,
            isToolWindow = true,
            kind = Win32TitleBarKind.TOOL_WINDOW,
            generation = Win32VisualStyleGeneration.WIN11_MICA_FLUENT,
            isDark = false,
            colorPrevalence = false,
            accentColorRef = null
        )
        expect(win11ToolLight.isDark).toBe(false)
        expect(win11ToolLight.captionBgColor).toEqual(Win32DwmUxThemeBridge.colorRefRgb(243, 243, 243))
        expect(win11ToolLight.captionButtonWidthPx).toEqual(28)

        // Bright yellow accent with ColorPrevalence -> dark text for contrast
        val brightAccent = Win32DwmUxThemeBridge.colorRefRgb(250, 235, 60)
        val accentedLight = Win32DwmUxThemeBridge.resolveTitleBarPalette(
            hwnd = null,
            isWindowActive = true,
            kind = Win32TitleBarKind.STANDARD_WINDOW,
            generation = Win32VisualStyleGeneration.WIN10_FLUENT,
            isDark = true,
            colorPrevalence = true,
            accentColorRef = brightAccent
        )
        expect(accentedLight.hasAccentColorOnTitleBar).toBe(true)
        expect(accentedLight.captionBgColor).toEqual(brightAccent)
        expect(accentedLight.captionTextColor).toEqual(Win32DwmUxThemeBridge.colorRefRgb(0, 0, 0))

        // Vista/7 Aero Glass -> transparent DWM backdrop + Aero text glow
        val aeroGlass = Win32DwmUxThemeBridge.resolveTitleBarPalette(
            hwnd = null,
            isWindowActive = true,
            kind = Win32TitleBarKind.STANDARD_WINDOW,
            generation = Win32VisualStyleGeneration.VISTA_7_AERO_GLASS
        )
        expect(aeroGlass.useTransparentDwmBackdrop).toBe(true)
        expect(aeroGlass.drawAeroTextGlow).toBe(true)
        expect(aeroGlass.dwmDrawsCaptionButtons).toBe(true)

    }


    it("testHitTestingStandardWindowVsToolWindowAndEmbeddedComponents") {

        val winW = 800

        // Standard Window (34px height, 46px buttons: Minimize, Maximize, Close + left icon)
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = 14,
                cy = 16,
                windowWidth = winW,
                titleBarHeight = 34,
                kind = Win32TitleBarKind.STANDARD_WINDOW
            )).toEqual(HTSYSMENU)
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = winW - 10,
                cy = 16,
                windowWidth = winW,
                titleBarHeight = 34,
                kind = Win32TitleBarKind.STANDARD_WINDOW
            )).toEqual(HTCLOSE)
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = winW - 60,
                cy = 16,
                windowWidth = winW,
                titleBarHeight = 34,
                kind = Win32TitleBarKind.STANDARD_WINDOW
            )).toEqual(HTMAXBUTTON)
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = winW - 110,
                cy = 16,
                windowWidth = winW,
                titleBarHeight = 34,
                kind = Win32TitleBarKind.STANDARD_WINDOW
            )).toEqual(HTMINBUTTON)
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = 60,
                cy = 16,
                windowWidth = winW,
                titleBarHeight = 34,
                kind = Win32TitleBarKind.STANDARD_WINDOW,
                hasInteractiveComponentAtPoint = true
            )).toEqual(HTCLIENT)

        // Tool Window (26px height, 28px close button only, no icon, no minimize/maximize)
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = 14,
                cy = 12,
                windowWidth = 400,
                titleBarHeight = 26,
                kind = Win32TitleBarKind.TOOL_WINDOW
            )).toEqual(HTCAPTION)
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = 400 - 10,
                cy = 12,
                windowWidth = 400,
                titleBarHeight = 26,
                kind = Win32TitleBarKind.TOOL_WINDOW
            )).toEqual(HTCLOSE)
        // Area to the left of the 28px tool close button is HTCAPTION (not HTMAXBUTTON/HTMINBUTTON!)
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = 400 - 40,
                cy = 12,
                windowWidth = 400,
                titleBarHeight = 26,
                kind = Win32TitleBarKind.TOOL_WINDOW
            )).toEqual(HTCAPTION)
        // Embedded component in tool titlebar returns HTCLIENT
        expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                cx = 400 - 50,
                cy = 12,
                windowWidth = 400,
                titleBarHeight = 26,
                kind = Win32TitleBarKind.TOOL_WINDOW,
                hasInteractiveComponentAtPoint = true
            )).toEqual(HTCLIENT)

    }


    it("testClassTokenCacheAndInteractiveCardPageScrollbarHoverDragAndWheel") {

        val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
        val prevVisualTest = Win32NativeWindowHost.visualTestMode
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
        Win32NativeWindowHost.visualTestMode = true
        try {
            val factory = WindowsNativeFactory()
            GenericUI.initialize(factory)

            val rootContainer = Container("div", "w-100 h-100")
            val scrollView = ScrollView().apply { addClass("overflow-auto w-100 h-100") }
            val pageHost = Container("div", "page-host")
            val activePage = Container("div", "asset-page")
            val outerCard = Card().apply { addClass("card") }
            val cardBody = Container("div", "card-body")
            cardBody.addChild(Heading("Asset Manager", level = 1))
            cardBody.addChild(Heading("Select an asset category to view or edit", level = 5))

            for (i in 1..45) {
                val innerCard = Card().apply { addClass("card") }
                val innerBody = Container("div", "card-body")
                innerBody.addChild(Heading("Asset Category $i", level = 5))
                innerBody.addChild(Text("Description for asset category $i"))
                innerBody.addChild(Button("Open"))
                innerCard.addChild(innerBody)
                cardBody.addChild(innerCard)
            }

            outerCard.addChild(cardBody)
            activePage.addChild(outerCard)
            pageHost.addChild(activePage)
            scrollView.addChild(pageHost)
            rootContainer.addChild(scrollView)

            val mainWindow = Window(title = "Asset Page Scrollbar Test")
            mainWindow.setContent(rootContainer)
            mainWindow.show(factory)
            Win32NativeWindowHost.pumpVisualWindowEvents(24L)

            val rootImpl = rootContainer.ensureNativeImpl() as DesktopBaseNativeImpl<*>
            val firstTokenSet = rootImpl.getClassTokensSet()
            val secondTokenSet = rootImpl.getClassTokensSet()
            expect(secondTokenSet === firstTokenSet).toBe(true)
            expect(rootImpl.hasClass("w-100")).toBe(true)
            expect(rootImpl.hasClass("non-existent-class")).toBe(false)

            val hwnd = Win32NativeWindowHost.activeHwnd
            expect(hwnd).toBeNotNull(); if (hwnd == null) throw AssertionError("Expected activeHwnd to be non-null")
            val scrollViewImpl = scrollView.ensureNativeImpl() as WindowsScrollViewNativeImpl
            val svHwnd = scrollViewImpl.nativeWidget.hwnd
            expect(svHwnd).toBeNotNull(); if (svHwnd == null) throw AssertionError("Expected svHwnd to be non-null")
            expect((GetWindowLongW(svHwnd, GWL_STYLE) and WS_VSCROLL) != 0).toBe(true)

            fun queryScrollInfo(targetHwnd: HWND): Triple<Int, Int, Int> = memScoped {
                val si = alloc<SCROLLINFO>()
                si.cbSize = sizeOf<SCROLLINFO>().toUInt()
                si.fMask = (SIF_RANGE or SIF_PAGE or SIF_POS).toUInt()
                GetScrollInfo(targetHwnd, SB_VERT, si.ptr)
                Triple(si.nMax, si.nPage.toInt(), si.nPos)
            }

            val (maxRange, pageSize, initialPos) = queryScrollInfo(svHwnd)
            val maxScroll = (maxRange + 1 - pageSize).coerceAtLeast(0)
            expect(maxScroll > 0).toBe(true)
            expect(initialPos).toEqual(0)
            expect(scrollViewImpl.currentScrollY()).toEqual(0)

            val svBounds = scrollViewImpl.nativeWidget.bounds
            val svCenterX = svBounds.x + svBounds.width / 2
            val svCenterY = svBounds.y + svBounds.height / 2

            // 1. Hover over the retained child HWND hierarchy inside ScrollView
            val hoveredTarget = Win32ControlMessageRouter.findDeepestHitChildHwnd(hwnd, svCenterX, svCenterY)
            expect(hoveredTarget != hwnd).toBe(true)
            Win32NativeWindowHost.simulateMouseMove(svCenterX, svCenterY, hwnd)

            // 2. Native WM_VSCROLL paging -> updates ScrollView offset and Win32 SCROLLINFO.nPos
            SendMessageW(svHwnd, WM_VSCROLL.toUInt(), SB_PAGEDOWN.toULong(), 0L)
            Win32NativeWindowHost.pumpVisualWindowEvents(16L)
            val scrolledPos = scrollViewImpl.currentScrollY()
            expect(scrolledPos > 0).toBe(true)
            val (_, _, win32PosAfterPage) = queryScrollInfo(svHwnd)
            expect(win32PosAfterPage).toEqual(scrolledPos)

            // 3. Mouse wheel down -> scrollY increases further via WM_MOUSEWHEEL bubbling
            Win32NativeWindowHost.handleMouseWheelAt(hwnd, svCenterX, svCenterY, -120)
            Win32NativeWindowHost.pumpVisualWindowEvents(16L)
            val afterWheelScrollY = scrollViewImpl.currentScrollY()
            expect(afterWheelScrollY > scrolledPos).toBe(true)

            // 4. Programmatic scrollView.scrollTo(0, 0) -> resets scrollY and Win32 SCROLLINFO.nPos to 0
            scrollView.scrollTo(0, 0)
            RedrawWindow(hwnd, null, null, (RDW_INVALIDATE or RDW_UPDATENOW or RDW_ALLCHILDREN).toUInt())
            expect(scrollViewImpl.currentScrollY()).toEqual(0)
            expect(queryScrollInfo(svHwnd).third).toEqual(0)
        } finally {
            Win32NativeWindowHost.closeAllVisualWindows()
            Win32NativeWindowHost.visualTestMode = prevVisualTest
            WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        }

    }


    it("testAssetPanelRenderingAndInteractionLagBenchmark") {

        val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
        val prevVisualTest = Win32NativeWindowHost.visualTestMode
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
        Win32NativeWindowHost.visualTestMode = true
        try {
            val factory = WindowsNativeFactory()
            GenericUI.initialize(factory)

            // Build the full DCApp AssetManager hierarchy:
            // rootContainer -> ScrollView -> page-host -> Fragment -> pageRoot (.container.page.page-asset)
            // -> outerCard (.card) -> cardBody (.card-body) -> Row (.row) -> 60 Col (.col-12.col-md-6.col-lg-4)
            // -> innerCard (.card) -> innerBody (.card-body) -> Heading, Text, Button
            val rootContainer = Container("div", "dcapp-root w-100 h-100")
            val scrollView = ScrollView().apply { addClass("overflow-auto w-100 h-100") }
            val pageHost = Container("div", "page-host")
            val assetFragmentWrapper = Container("div", "fragment")
            val pageRoot = Container("div", "container page page-asset mb-2")
            val outerCard = Card().apply { addClass("card mt-2 mb-2") }
            val cardBody = Container("div", "card-body flex-fill d-flex flex-column text-center")
            cardBody.addChild(Heading("Asset Manager", level = 1))
            cardBody.addChild(
                Heading(
                    "Here you can manage your own asset, as well as search for and view asset created by others",
                    level = 5
                )
            )

            val gridRow = Container("div", "row")
            for (i in 1..60) {
                val col = Container("div", "col-12 col-md-6 col-lg-4 d-flex flex-column")
                val innerCard = Card().apply { addClass("card flex-fill mb-3") }
                val innerBody = Container("div", "card-body d-flex flex-column")
                innerBody.addChild(Heading("Asset Category $i", level = 5))
                innerBody.addChild(
                    Text("Edit the structure, properties, and references of Asset Category $i here")
                )
                innerBody.addChild(Container("div", "flex-grow-1"))
                innerBody.addChild(Button("View/Edit Category $i"))
                innerCard.addChild(innerBody)
                col.addChild(innerCard)
                gridRow.addChild(col)
            }
            cardBody.addChild(gridRow)
            outerCard.addChild(cardBody)
            pageRoot.addChild(outerCard)
            assetFragmentWrapper.addChild(pageRoot)
            pageHost.addChild(assetFragmentWrapper)
            scrollView.addChild(pageHost)
            rootContainer.addChild(scrollView)

            val mainWindow = Window(title = "Asset Manager ~ DC App")
            mainWindow.setContent(rootContainer)
            mainWindow.show(factory)
            Win32NativeWindowHost.pumpVisualWindowEvents(24L)

            val hwnd = Win32NativeWindowHost.activeHwnd
            expect(hwnd).toBeNotNull(); if (hwnd == null) throw AssertionError("Expected activeHwnd to be non-null")
            val scrollViewImpl = scrollView.ensureNativeImpl() as WindowsScrollViewNativeImpl
            val svHwnd = scrollViewImpl.nativeWidget.hwnd
            expect(svHwnd).toBeNotNull(); if (svHwnd == null) throw AssertionError("Expected svHwnd to be non-null")

            // Warm-up frames
            repeat(3) {
                RedrawWindow(hwnd, null, null, (RDW_INVALIDATE or RDW_UPDATENOW or RDW_ALLCHILDREN).toUInt())
            }

            val maxScroll = memScoped {
                val si = alloc<SCROLLINFO>()
                si.cbSize = sizeOf<SCROLLINFO>().toUInt()
                si.fMask = (SIF_RANGE or SIF_PAGE or SIF_POS).toUInt()
                GetScrollInfo(svHwnd, SB_VERT, si.ptr)
                (si.nMax + 1 - si.nPage.toInt()).coerceAtLeast(0)
            }
            expect(maxScroll > 0).toBe(true)

            val clock = kotlin.time.TimeSource.Monotonic

            // 1. Benchmark 30 full retained window repaints
            val paintTimesMs = DoubleArray(30)
            for (i in paintTimesMs.indices) {
                val mark = clock.markNow()
                RedrawWindow(hwnd, null, null, (RDW_INVALIDATE or RDW_UPDATENOW or RDW_ALLCHILDREN).toUInt())
                paintTimesMs[i] = mark.elapsedNow().inWholeMicroseconds / 1000.0
            }

            // 2. Benchmark 60 mouse-move hover sweeps across retained cards, buttons, and viewport
            val hoverTimesMs = DoubleArray(60)
            for (i in hoverTimesMs.indices) {
                val mx = 120 + (i * 17) % 980
                val my = 110 + (i * 23) % 580
                val mark = clock.markNow()
                Win32NativeWindowHost.simulateMouseMove(mx, my, hwnd)
                UpdateWindow(hwnd)
                hoverTimesMs[i] = mark.elapsedNow().inWholeMicroseconds / 1000.0
            }

            // 3. Benchmark 40 continuous retained scrollbar scroll steps via WM_VSCROLL
            val dragTimesMs = DoubleArray(40)
            for (i in dragTimesMs.indices) {
                val scrollCmd = if (i < 20) SB_LINEDOWN else SB_LINEUP
                val mark = clock.markNow()
                SendMessageW(svHwnd, WM_VSCROLL.toUInt(), scrollCmd.toULong(), 0L)
                UpdateWindow(hwnd)
                dragTimesMs[i] = mark.elapsedNow().inWholeMicroseconds / 1000.0
            }

            // 4. Benchmark 30 mouse wheel scroll steps
            val svBounds = scrollViewImpl.nativeWidget.bounds
            val svCenterX = (svBounds.x + svBounds.width / 2).coerceAtLeast(10)
            val svCenterY = (svBounds.y + svBounds.height / 2).coerceAtLeast(10)
            val wheelTimesMs = DoubleArray(30)
            for (i in wheelTimesMs.indices) {
                val delta = if (i < 15) -120 else 120
                val mark = clock.markNow()
                Win32NativeWindowHost.handleMouseWheelAt(hwnd, svCenterX, svCenterY, delta)
                wheelTimesMs[i] = mark.elapsedNow().inWholeMicroseconds / 1000.0
            }

            fun percentile95(samples: DoubleArray): Double {
                val sorted = samples.sortedArray()
                val idx = ((sorted.size - 1) * 0.95).toInt().coerceIn(0, sorted.lastIndex)
                return sorted[idx]
            }

            val avgPaintMs = paintTimesMs.average()
            val p95PaintMs = percentile95(paintTimesMs)
            val avgHoverMs = hoverTimesMs.average()
            val p95HoverMs = percentile95(hoverTimesMs)
            val avgDragMs = dragTimesMs.average()
            val p95DragMs = percentile95(dragTimesMs)
            val avgWheelMs = wheelTimesMs.average()
            val p95WheelMs = percentile95(wheelTimesMs)

            println(
                "[AssetPanelLagBenchmark] " +
                    "paint(avg=${avgPaintMs}ms, p95=${p95PaintMs}ms) | " +
                    "hover(avg=${avgHoverMs}ms, p95=${p95HoverMs}ms) | " +
                    "drag(avg=${avgDragMs}ms, p95=${p95DragMs}ms) | " +
                    "wheel(avg=${avgWheelMs}ms, p95=${p95WheelMs}ms)"
            )

            expect(avgPaintMs < 2.5).toBe(true)
            expect(avgHoverMs < 1.0).toBe(true)
            expect(avgDragMs < 2.5).toBe(true)
            expect(avgWheelMs < 2.5).toBe(true)
        } finally {
            Win32NativeWindowHost.closeAllVisualWindows()
            Win32NativeWindowHost.visualTestMode = prevVisualTest
            WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        }

    }


    it("testDialogWindowCreatesSeparateAttachedNativeWindowInsteadOfOverlay") {

        val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = false
        try {
            val factory = WindowsNativeFactory()
            GenericUI.initialize(factory)

            val mainWindow = Window(title = "Main Studio")
            mainWindow.setContent(Container("div", "w-100 h-100"))
            mainWindow.show(factory)
            val mainImpl = mainWindow.ensureNativeImpl() as WindowsWindowNativeImpl

            val dialog = DialogWindow(title = "Preferences", modal = true)
            dialog.setWindowSize(com.nexustools.genericui.geometry.Size(480, 320))
            dialog.open(mainWindow)

            expect(dialog.isWindowShown).toBe(true)
            expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(true)
            expect(mainWindow.childWindows.contains(dialog)).toBe(true)

            @Suppress("UNCHECKED_CAST")
            val dialogImpl = dialog.ensureNativeImpl() as DesktopDialogWindowNativeImpl<Win32HwndHandle>
            expect(dialogImpl.nativeWidget.attributes["isSeparateNativeWindow"]).toEqual(true)
            expect(dialogImpl.nativeWidget.attributes["inWindowOverlay"]).toEqual(false)
            expect(dialogImpl.nativeWidget.attributes["attachedToMainWindow"]).toEqual(true)
            expect((dialogImpl.nativeWidget.dwExStyle and Win32HwndHandle.WS_EX_DLGMODALFRAME) != 0L).toBe(true)

            mainWindow.bringToFront()
            expect(dialogImpl.zOrderLayer > mainImpl.zOrderLayer).toBe(true)

            dialog.close()
            expect(dialog.isWindowShown).toBe(false)
            expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(false)
        } finally {
            WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        }

    }


    it("testWin32DialogBackdropDismissPopupMouseCaptureAndTextInputFocusTracking") {

        val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = false
        com.nexustools.genericui.event.PopupMouseCaptureManager.clear()
        com.nexustools.genericui.event.InputFocusManager.reset()
        try {
            val factory = WindowsNativeFactory()
            GenericUI.initialize(factory)
            GenericUI.activeFactory = factory

            val mainWindow = Window(title = "Main Window")
            val root = Container("div", "w-100 h-100")

            var underlyingClicks = 0
            val underlyingButton = Button("Play").apply {
                onClick = { underlyingClicks++ }
            }

            var popupChildClicks = 0
            val popupPanel = Container("div", "settings-panel").apply {
                hookMouseWhenPopupVisible = true
                isVisible = false
            }
            val popupChildButton = Button("1080p").apply {
                onClick = { popupChildClicks++ }
            }
            popupPanel.addChild(popupChildButton)

            val searchInput = com.nexustools.genericui.component.form.TextField(placeholder = "Search")
            root.addChild(underlyingButton)
            root.addChild(popupPanel)
            root.addChild(searchInput)
            mainWindow.addChild(root)
            mainWindow.setContent(root)
            mainWindow.show(factory)

            val rootImpl = root.ensureNativeImpl() as DesktopBaseNativeImpl<*>
            val underlyingImpl = underlyingButton.ensureNativeImpl() as DesktopBaseNativeImpl<*>
            val searchImpl = searchInput.ensureNativeImpl() as com.nexustools.genericui.desktop.widget.DesktopTextInputNativeImpl<*>

            // 1. Popup Mouse Capture & Outside-Click Swallow
            popupPanel.isVisible = true
            expect(com.nexustools.genericui.event.PopupMouseCaptureManager.hasActivePopup).toBe(true)
            val popupChildImpl = popupChildButton.ensureNativeImpl() as DesktopBaseNativeImpl<*>

            // Clicking a child button inside the popup executes its click handler and keeps the popup open
            popupChildImpl.dispatchClick()
            expect(popupChildClicks).toEqual(1)
            expect(popupPanel.isVisible).toBe(true)

            // Clicking the underlying button outside the popup swallows the click and dismisses the popup
            val outsidePt = com.nexustools.genericui.event.PointerEvent(x = 200f, y = 200f)
            underlyingImpl.dispatchPointerDown(outsidePt)
            underlyingImpl.dispatchPointerUp(outsidePt)
            underlyingImpl.dispatchClick()
            expect(underlyingClicks).toEqual(0)
            expect(popupPanel.isVisible).toBe(false)
            expect(com.nexustools.genericui.event.PopupMouseCaptureManager.hasActivePopup).toBe(false)

            // Subsequent click on the underlying button now fires normally
            underlyingImpl.dispatchClick()
            expect(underlyingClicks).toEqual(1)

            // 2. Modal Dialog Backdrop Dismiss
            val dialog = DialogWindow(title = "Details", modal = true)
            dialog.open(mainWindow)
            expect(dialog.isWindowShown).toBe(true)

            @Suppress("UNCHECKED_CAST")
            val dialogImpl = dialog.ensureNativeImpl() as DesktopDialogWindowNativeImpl<Win32HwndHandle>
            expect(dialogImpl.isBackdropDismissAllowed()).toBe(true)
            dialogImpl.dismissOnBackdropClick()
            expect(dialog.isWindowShown).toBe(false)

            // 3. TextInput Focus & Window Shortcut Suppression
            var shortcutHits = 0
            root.onKeyDown = { shortcutHits++ }

            searchImpl.setFocusedState(true)
            expect(com.nexustools.genericui.event.InputFocusManager.isTypingInTextInput).toBe(true)
            rootImpl.dispatchKeyDown(com.nexustools.genericui.event.KeyEvent(key = " ", code = "Space"))
            expect(shortcutHits).toEqual(0)

            searchImpl.setFocusedState(false)
            expect(com.nexustools.genericui.event.InputFocusManager.isTypingInTextInput).toBe(false)
            rootImpl.dispatchKeyDown(com.nexustools.genericui.event.KeyEvent(key = " ", code = "Space"))
            expect(shortcutHits).toEqual(1)
        } finally {
            com.nexustools.genericui.event.PopupMouseCaptureManager.clear()
            com.nexustools.genericui.event.InputFocusManager.reset()
            WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        }

    }


    it("testDwmExtendTopMarginCollapsesToOnePixelOnSolidWin10And11TitleBars") {

        val win11Palette = Win32DwmUxThemeBridge.resolveTitleBarPalette(
            hwnd = null,
            generation = Win32VisualStyleGeneration.WIN11_MICA_FLUENT,
            isDark = true,
            colorPrevalence = false
        )
        expect(win11Palette.useTransparentDwmBackdrop).toBe(false)
        expect(win11Palette.dwmDrawsCaptionButtons).toBe(false)
        expect(Win32DwmUxThemeBridge.resolveEffectiveExtendTopMarginPx(40, win11Palette)).toEqual(1)
        expect(Win32DwmUxThemeBridge.resolveEffectiveExtendTopMarginPx(0, win11Palette)).toEqual(0)

        val win10Palette = Win32DwmUxThemeBridge.resolveTitleBarPalette(
            hwnd = null,
            generation = Win32VisualStyleGeneration.WIN10_FLUENT,
            isDark = false,
            colorPrevalence = false
        )
        expect(Win32DwmUxThemeBridge.resolveEffectiveExtendTopMarginPx(40, win10Palette)).toEqual(1)

        val aeroGlassPalette = Win32DwmUxThemeBridge.resolveTitleBarPalette(
            hwnd = null,
            generation = Win32VisualStyleGeneration.VISTA_7_AERO_GLASS,
            isDark = false,
            colorPrevalence = false
        )
        expect(aeroGlassPalette.useTransparentDwmBackdrop).toBe(true)
        expect(aeroGlassPalette.dwmDrawsCaptionButtons).toBe(true)
        expect(Win32DwmUxThemeBridge.resolveEffectiveExtendTopMarginPx(40, aeroGlassPalette)).toEqual(40)

    }


    it("testCustomCaptionButtonsEatNcHoverAndDragOffCancelOnLiveHwnd") {

        val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
        val prevVisualTest = Win32NativeWindowHost.visualTestMode
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
        Win32NativeWindowHost.visualTestMode = true
        try {
            val factory = WindowsNativeFactory()
            GenericUI.initialize(factory)

            val mainWindow = Window(title = "NC Caption Test")
            mainWindow.setWindowSize(com.nexustools.genericui.geometry.Size(480, 320))
            mainWindow.setTitleBar(
                TitleBar(
                    customTitleBar = true,
                    showWindowIcon = false,
                    showMinimizeButton = true,
                    showMaximizeButton = true,
                    showCloseButton = true,
                    heightPx = 40
                )
            )
            mainWindow.setContent(Container("div", "w-100 h-100"))
            mainWindow.show(factory)
            Win32NativeWindowHost.pumpVisualWindowEvents(24L)

            val mainImpl = mainWindow.ensureNativeImpl() as WindowsWindowNativeImpl
            val hwnd = (Win32NativeWindowHost.resolveHwndForWindow(mainImpl)).also { expect(it).toBeNotNull() }!!
            expect(IsWindow(hwnd) != 0).toBe(true)
            expect(Win32ControlMessageRouter.batchingHostLayoutDepth).toEqual(0)

            // Icon disabled -> icon hit-test must yield HTCAPTION instead of HTSYSMENU
            expect(Win32NativeTitleBarRenderer.hitTestLocalCoordinates(
                    cx = 16,
                    cy = 16,
                    windowWidth = 480,
                    titleBarHeight = 40,
                    showWindowIcon = false
                )).toEqual(HTCAPTION)
            expect(Win32NativeTitleBarRenderer.isPointInCaptionButtonOrIcon(hwnd, 16, 16)).toBe(false)
            expect(Win32NativeTitleBarRenderer.isPointInCaptionButtonOrIcon(hwnd, 468, 16)).toBe(true)

            val dwmButtons = Win32NativeTitleBarRenderer.doesDwmDrawCaptionButtons(hwnd)
            if (!dwmButtons) {
                val moveRes = Win32NativeWindowHost.handleHostWndProc(hwnd, WM_NCMOUSEMOVE.toUInt(), HTCLOSE.toULong(), 0L)
                expect(moveRes).toEqual(0L)
                expect(Win32NativeTitleBarRenderer.getHoveredNcButton(hwnd)).toEqual(HTCLOSE)

                val leaveRes = Win32NativeWindowHost.handleHostWndProc(hwnd, WM_NCMOUSELEAVE.toUInt(), 0uL, 0L)
                expect(leaveRes).toEqual(0L)
                expect(Win32NativeTitleBarRenderer.getHoveredNcButton(hwnd)).toEqual(0)
            }

            // Press close, drag off to HTCAPTION, release -> must cancel safely without closing window
            val downRes = Win32NativeWindowHost.handleHostWndProc(hwnd, WM_NCLBUTTONDOWN.toUInt(), HTCLOSE.toULong(), 0L)
            expect(downRes).toEqual(0L)
            expect(Win32NativeTitleBarRenderer.getPressedNcButton(hwnd)).toEqual(HTCLOSE)

            val dragOffUpRes = Win32NativeWindowHost.handleHostWndProc(hwnd, WM_NCLBUTTONUP.toUInt(), HTCAPTION.toULong(), 0L)
            expect(dragOffUpRes).toEqual(0L)
            expect(Win32NativeTitleBarRenderer.getPressedNcButton(hwnd)).toEqual(0)
            expect(IsWindow(hwnd) != 0 && IsWindowVisible(hwnd) != 0).toBe(true)
        } finally {
            Win32NativeWindowHost.closeAllVisualWindows()
            Win32NativeWindowHost.visualTestMode = prevVisualTest
            WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        }

    }
}
