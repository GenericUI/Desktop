@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.core.DesktopStageOverlaySpec
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopSelectNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsScrollViewNativeImpl
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import platform.windows.GWL_STYLE
import platform.windows.GetClassNameW
import platform.windows.GetClientRect
import platform.windows.GetWindowLongW
import platform.windows.GetWindowRect
import platform.windows.HTBOTTOM
import platform.windows.HTBOTTOMLEFT
import platform.windows.HTBOTTOMRIGHT
import platform.windows.HTCLIENT
import platform.windows.HTLEFT
import platform.windows.HTRIGHT
import platform.windows.HTTOP
import platform.windows.HTTOPLEFT
import platform.windows.HTTOPRIGHT
import platform.windows.HWND
import platform.windows.IDC_SIZENESW
import platform.windows.IDC_SIZENS
import platform.windows.IDC_SIZENWSE
import platform.windows.IDC_SIZEWE
import platform.windows.MapWindowPoints
import platform.windows.POINT
import platform.windows.RECT
import platform.windows.SendMessageW
import platform.windows.WMSZ_BOTTOMRIGHT
import platform.windows.WMSZ_LEFT
import platform.windows.WS_MAXIMIZEBOX
import platform.windows.WS_MINIMIZEBOX
import platform.windows.WS_POPUP
import platform.windows.WS_SYSMENU
import platform.windows.WS_THICKFRAME
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun readWin32ClassName(hwnd: HWND): String = memScoped {
    val buf = allocArray<UShortVar>(128)
    GetClassNameW(hwnd, buf, 128)
    buf.toKString()
}
private fun childCenterInHost(childHwnd: HWND, hostHwnd: HWND): Pair<Int, Int> = memScoped {
    val rc = alloc<RECT>()
    GetClientRect(childHwnd, rc.ptr)
    val pt = alloc<POINT>()
    pt.x = ((rc.right - rc.left) / 2).coerceAtLeast(1)
    pt.y = ((rc.bottom - rc.top) / 2).coerceAtLeast(1)
    MapWindowPoints(childHwnd, hostHwnd, pt.ptr, 1u)
    pt.x to pt.y
}
private fun withVisualHost(block: (WindowsNativeFactory) -> Unit) {
    val prevVisualTest = Win32NativeWindowHost.visualTestMode
    val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
    val prevFactory = GenericUI.activeFactory
    val prevApp = Application.current
    val prevThemeOverride = SystemThemeDetector.overrideDetectedTheme
    Win32NativeWindowHost.visualTestMode = true
    WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
    Application.current = null
    val factory = WindowsNativeFactory()
    try {
        GenericUI.initialize(factory)
        block(factory)
    } finally {
        for (dialog in DesktopDialogWindowNativeImpl.activeDialogs.toList()) {
            dialog.closeDialog()
        }
        Win32NativeWindowHost.closeAllVisualWindows()
        SystemThemeDetector.overrideDetectedTheme = prevThemeOverride
        Win32NativeWindowHost.visualTestMode = prevVisualTest
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        Application.current = prevApp
        GenericUI.activeFactory = prevFactory
    }
}

@JestSuite
val win32UndecoratedWindowTitleBarAndDialogSuite: JestSuiteNode = jestSuite("Win32UndecoratedWindowTitleBarAndDialogTest") {

    it("undecoratedResizableWindowIncludesMinimizeMaximizeAndSysMenuStyles") {
        withVisualHost { factory ->
                val win = Window(title = "Undecorated Host", initialSize = Size(640, 400)).apply {
                    setUndecorated(true)
                    setContent(Container("div"))
                }
                win.show(factory)
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)
                val winImpl = win.ensureNativeImpl() as WindowsWindowNativeImpl
                val expectedMask = Win32HwndHandle.WS_POPUP or
                    Win32HwndHandle.WS_THICKFRAME or
                    Win32HwndHandle.WS_MINIMIZEBOX or
                    Win32HwndHandle.WS_MAXIMIZEBOX or
                    Win32HwndHandle.WS_SYSMENU
                expect(winImpl.nativeWidget.dwStyle and expectedMask).toEqual(expectedMask)

                val hwnd = (Win32NativeWindowHost.activeHwnd).also { expect(it).toBeNotNull() }!!
                val liveStyle = GetWindowLongW(hwnd, GWL_STYLE)
                expect((liveStyle and WS_POPUP.toInt()) != 0).toBe(true)
                expect((liveStyle and WS_THICKFRAME) != 0).toBe(true)
                expect((liveStyle and WS_MINIMIZEBOX) != 0).toBe(true)
                expect((liveStyle and WS_MAXIMIZEBOX) != 0).toBe(true)
                expect((liveStyle and WS_SYSMENU) != 0).toBe(true)
                win.close()
            }
    }


    it("overlayTitleBarCaptionButtonsBindOwnChildHwndsAndDoNotTriggerSystemMove") {
        withVisualHost { factory ->
                var closeClicks = 0
                var minClicks = 0
                var maxClicks = 0
                var systemMoveCount = 0

                val closeBtn = Button("").apply {
                    id = "overlay-window-close-btn"
                    style.width = CssLength.px(44f)
                    style.height = CssLength.px(30f)
                    onClick = { closeClicks++ }
                }
                val minBtn = Button("").apply {
                    id = "overlay-window-minimize-btn"
                    style.width = CssLength.px(44f)
                    style.height = CssLength.px(30f)
                    onClick = { minClicks++ }
                }
                val maxBtn = Button("").apply {
                    id = "overlay-window-maximize-btn"
                    style.width = CssLength.px(44f)
                    style.height = CssLength.px(30f)
                    onClick = { maxClicks++ }
                }
                val titleText = Text("Custom Title").apply {
                    id = "overlay-window-title-text"
                    style.width = CssLength.px(220f)
                    style.height = CssLength.px(30f)
                }
                val titleBar = Container("div", "gui-overlay-window-title-bar").apply {
                    style.display = CssDisplay.FLEX
                    style.flexDirection = FlexDirection.ROW
                    style.height = CssLength.px(34f)
                    onPointerDown = { systemMoveCount++ }
                    addChild(titleText)
                    addChild(minBtn)
                    addChild(maxBtn)
                    addChild(closeBtn)
                }
                val topBar = Container("div")
                val centerZone = Container("div")
                val surface = Container("div", "w-100 h-100")
                val overlay = Container("div", "gui-overlay w-100 h-100").apply {
                    addChild(titleBar)
                    addChild(topBar)
                    addChild(centerZone)
                }
                val hostRoot = Container("div", "w-100 h-100").apply {
                    addChild(overlay)
                }
                val stageStack = Container("div", "gui-layered-container w-100 h-100").apply {
                    addChild(surface)
                    addChild(hostRoot)
                }

                val win = Window(title = "Overlay Buttons Window", initialSize = Size(640, 360)).apply {
                    setUndecorated(true)
                    setContent(Container("div", "w-100 h-100").apply { addChild(stageStack) })
                }
                win.show(factory)

                val surfaceW = surface.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                DesktopInteractiveSurfaceSpec(surfaceWidth = { 640 }, surfaceHeight = { 360 }, swapCount = { 1L }).attachTo(surfaceW)
                val hostRootW = hostRoot.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                hostRootW.attributes["data-overlay-host-root"] = "true"
                val overlayW = overlay.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                DesktopStageOverlaySpec(isTargetActive = { true }, isOverlayVisible = { true }).attachTo(overlayW)
                val tbW = titleBar.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                tbW.attributes[DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE] = DesktopStageOverlaySpec.ROLE_WINDOW_TITLE_BAR
                tbW.attributes["data-height-px"] = "34"
                (topBar.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget)
                    .attributes[DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE] = DesktopStageOverlaySpec.ROLE_TOP_BAR
                (centerZone.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget)
                    .attributes[DesktopStageOverlaySpec.ATTR_OVERLAY_ROLE] = DesktopStageOverlaySpec.ROLE_CENTER_ZONE

                val closeW = closeBtn.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                closeW.attributes["data-window-control"] = "close"
                val minW = minBtn.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                minW.attributes["data-window-control"] = "minimize"
                val maxW = maxBtn.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                maxW.attributes["data-window-control"] = "maximize"

                val hwnd = (Win32NativeWindowHost.activeHwnd).also { expect(it).toBeNotNull() }!!
                Win32NativeWindowHost.layoutAndSyncWindowChildren(hwnd)
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                val closeHwnd = (closeW.hwnd).also { expect(it).toBeNotNull() }!!
                val minHwnd = (minW.hwnd).also { expect(it).toBeNotNull() }!!
                val maxHwnd = (maxW.hwnd).also { expect(it).toBeNotNull() }!!
                val tbHwnd = (tbW.hwnd).also { expect(it).toBeNotNull() }!!
                expect(closeW.bounds.width > 0 && closeW.bounds.height > 0).toBe(true)
                expect(maxW.bounds.width > 0 && maxW.bounds.height > 0).toBe(true)
                expect(minW.bounds.width > 0 && minW.bounds.height > 0).toBe(true)
                expect(tbW.bounds.height).toEqual(34)

                fun clickAt(cx: Int, cy: Int) {
                    Win32NativeWindowHost.simulateMouseClick(cx, cy, hwnd)
                    GenericUiThreading.flushAllQueues()
                }

                val closePt = childCenterInHost(closeHwnd, hwnd)
                clickAt(closePt.first, closePt.second)
                expect(closeClicks).toEqual(1)
                expect(systemMoveCount).toEqual(0)

                val maxPt = childCenterInHost(maxHwnd, hwnd)
                clickAt(maxPt.first, maxPt.second)
                expect(maxClicks).toEqual(1)
                expect(systemMoveCount).toEqual(0)

                val minPt = childCenterInHost(minHwnd, hwnd)
                clickAt(minPt.first, minPt.second)
                expect(minClicks).toEqual(1)
                expect(systemMoveCount).toEqual(0)

                // Click open drag region of title bar: dispatches pointerDown on titleBar without clicking close
                val dragPt = memScoped {
                    val pt = alloc<POINT>()
                    pt.x = tbW.bounds.width - 12
                    pt.y = tbW.bounds.height / 2
                    MapWindowPoints(tbHwnd, hwnd, pt.ptr, 1u)
                    pt.x to pt.y
                }
                clickAt(dragPt.first, dragPt.second)
                expect(systemMoveCount).toEqual(1)
                expect(closeClicks).toEqual(1)

                win.close()
            }
    }


    it("nativeTitleBarPaletteAndStyledSurfaceTextColorRespectLightAndDarkThemes") {
        withVisualHost { factory ->
                SystemThemeDetector.overrideDetectedTheme = ThemeMode.LIGHT

                val darkPalette = Win32DwmUxThemeBridge.resolveTitleBarPalette(isDark = true)
                val lightPalette = Win32DwmUxThemeBridge.resolveTitleBarPalette(isDark = false)
                expect(lightPalette.captionTextColor).not.toEqual(darkPalette.captionTextColor)
                expect(lightPalette.captionBgColor).not.toEqual(darkPalette.captionBgColor)

                val overlayTb = StyledContainer().apply {
                    style.backgroundColor = RgbaColor(18, 20, 26, 255)
                }
                val titleText = Text("Overlay Caption").apply {
                    id = "overlay-window-title-text"
                    style.color = RgbaColor(242, 245, 250, 255)
                }
                overlayTb.addChild(titleText)

                val hostWin = Window(title = "Palette Host", initialSize = Size(320, 160)).apply {
                    setContent(Container("div", "w-100 h-100").apply { addChild(overlayTb) })
                }
                hostWin.show(factory)

                val tbImpl = overlayTb.ensureNativeImpl() as DesktopBaseNativeImpl<*>
                val spec = Win32StyledWidgetHelper.resolveEffectiveVisualSpec(
                    tbImpl.nativeWidget as Win32HwndHandle,
                    tbImpl,
                    "GenericUIStyledContainerW",
                    isDark = false
                )
                expect(spec.backgroundColor).toEqual(RgbaColor(18, 20, 26, 255))
                val lblImpl = titleText.ensureNativeImpl() as DesktopBaseNativeImpl<*>
                expect(lblImpl.getEffectiveTextColor()).toEqual(RgbaColor(242, 245, 250, 255))
                hostWin.close()
            }
    }


    it("layeredStageContainerUpgradesToWin32LayeredStageHostHwndWhenSpecAttached") {
        withVisualHost { factory ->
                val stageContainer = Container("div", "w-100 h-100")
                val surface = Container("div", "w-100 h-100")
                val hostWrapper = Container("div", "w-100 h-100")
                val activeOverlay = Container("div", "w-100 h-100")
                hostWrapper.addChild(activeOverlay)
                stageContainer.addChild(surface)
                stageContainer.addChild(hostWrapper)

                val win = Window(title = "Layered Stage Upgrade Test", initialSize = Size(480, 320)).apply {
                    setContent(Container("div", "w-100 h-100").apply { addChild(stageContainer) })
                }
                win.show(factory)

                val surfaceW = surface.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                DesktopInteractiveSurfaceSpec(surfaceWidth = { 640 }, surfaceHeight = { 360 }, swapCount = { 1L }).attachTo(surfaceW)
                val hostW = hostWrapper.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                hostW.attributes["data-overlay-host-root"] = "true"
                val overlayW = activeOverlay.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                DesktopStageOverlaySpec(isTargetActive = { true }, isOverlayVisible = { true }).attachTo(overlayW)

                val stageContainerImpl = stageContainer.ensureNativeImpl() as WindowsContainerNativeImpl
                expect(Win32LayeredStageHostHwnd.isLayeredStageContainer(stageContainerImpl)).toBe(true)

                val hostHwnd = (Win32NativeWindowHost.activeHwnd).also { expect(it).toBeNotNull() }!!
                Win32NativeWindowHost.layoutAndSyncWindowChildren(hostHwnd)
                Win32NativeWindowHost.pumpVisualWindowEvents(16L)

                val stageContainerHwnd = (stageContainerImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                expect(readWin32ClassName(stageContainerHwnd)).toEqual("GenericUILayeredStageHostW")
                expect(Win32LayeredStageHostHwnd.isStageHostHwnd(stageContainerHwnd)).toBe(true)
                val surfaceHwnd = (surfaceW.hwnd).also { expect(it).toBeNotNull() }!!
                expect(readWin32ClassName(surfaceHwnd)).toEqual("GenericUIInteractiveSurfaceW")
                win.close()
            }
    }


    it("undecoratedResizeHitTestCursorsMinSizeAndAspectRatioEnforced") {
        memScoped {
                val l = 100
                val t = 100
                val r = 500
                val b = 400
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, l + 2, t + 2, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTTOPLEFT)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, r - 2, t + 2, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTTOPRIGHT)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, l + 2, b - 2, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTBOTTOMLEFT)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, r - 2, b - 2, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTBOTTOMRIGHT)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, l + 2, 250, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTLEFT)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, r - 2, 250, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTRIGHT)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, 300, t + 2, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTTOP)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, 300, b - 2, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTBOTTOM)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, 300, 250, resizable = true, isFullscreenOrMaximized = false)).toEqual(HTCLIENT)
                expect(Win32NativeWindowHost.hitTestUndecoratedRect(l, t, r, b, l + 2, t + 2, resizable = false, isFullscreenOrMaximized = false)).toEqual(HTCLIENT)

                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTLEFT)).toEqual(IDC_SIZEWE)
                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTRIGHT)).toEqual(IDC_SIZEWE)
                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTTOP)).toEqual(IDC_SIZENS)
                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTBOTTOM)).toEqual(IDC_SIZENS)
                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTTOPLEFT)).toEqual(IDC_SIZENWSE)
                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTBOTTOMRIGHT)).toEqual(IDC_SIZENWSE)
                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTTOPRIGHT)).toEqual(IDC_SIZENESW)
                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTBOTTOMLEFT)).toEqual(IDC_SIZENESW)
                expect(Win32NativeWindowHost.resolveResizeCursorForNcHitTest(HTCLIENT)).toBeNull()

                val undecImpl = WindowsWindowNativeImpl().apply {
                    setUndecorated(true)
                    setMinWindowSize(Size(360, 240))
                }
                expect(Win32NativeWindowHost.resolveMinWindowTrackSize(undecImpl)).toEqual(360 to 240)

                val dragRect = alloc<RECT>().apply {
                    left = 400
                    top = 150
                    right = 600
                    bottom = 300
                }
                Win32NativeWindowHost.adjustRectForMinSize(dragRect, WMSZ_LEFT, 360, 240)
                expect(dragRect.right).toEqual(600)
                expect(dragRect.left).toEqual(240)
                expect(dragRect.bottom).toEqual(390)

                val ratioRect = alloc<RECT>().apply {
                    left = 100
                    top = 100
                    right = 420
                    bottom = 350
                }
                Win32NativeWindowHost.adjustRectForAspectRatio(
                    rect = ratioRect,
                    edge = WMSZ_BOTTOMRIGHT,
                    frameW = 0,
                    frameH = 0,
                    currentClientW = 640,
                    currentClientH = 360,
                    minTrackW = 320,
                    minTrackH = 180,
                    aspectRatio = 16.0 / 9.0
                )
                val w = ratioRect.right - ratioRect.left
                val h = ratioRect.bottom - ratioRect.top
                expect(w >= 320 && h >= 180).toBe(true)
                expect(kotlin.math.abs((w.toDouble() / h.toDouble()) - (16.0 / 9.0)) < 0.03).toBe(true)
            }
    }


    it("standaloneDialogScrollViewMouseWheelScrollsAndSelectAnchorsAtControlBottomLeft") {
        withVisualHost { _ ->
                val scrollView = ScrollView()
                val selectControl = Select(
                    options = listOf(SelectOption("one", "One"), SelectOption("two", "Two")),
                    selectedValue = "one"
                )
                scrollView.addChild(selectControl)
                for (idx in 0 until 24) {
                    scrollView.addChild(Text("Dialog scroll item line #$idx for wheel test"))
                }

                val dialog = DialogWindow(title = "Scrollable Standalone Dialog").apply {
                    setWindowSize(Size(420, 260))
                    setContent(Container("div", "w-100 h-100").apply { addChild(scrollView) })
                }
                dialog.open()
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                val dialogImpl = dialog.ensureNativeImpl() as DesktopDialogWindowNativeImpl<*>
                val dHwnd = (Win32NativeWindowHost.dialogHwnds[dialogImpl]).also { expect(it).toBeNotNull() }!!
                Win32NativeWindowHost.layoutAndSyncWindowChildren(dHwnd)

                val svImpl = scrollView.ensureNativeImpl() as WindowsScrollViewNativeImpl
                val svHwnd = (svImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                expect(readWin32ClassName(svHwnd)).toEqual("GenericUIScrollViewW")
                val svCenter = childCenterInHost(svHwnd, dHwnd)
                val scrollBefore = svImpl.currentScrollY()
                Win32NativeWindowHost.handleMouseWheelAt(dHwnd, svCenter.first, svCenter.second, -120)
                expect(svImpl.currentScrollY() > scrollBefore).toBe(true)

                val selectImpl = selectControl.ensureNativeImpl() as DesktopSelectNativeImpl<*>
                val selectHandle = selectImpl.nativeWidget as Win32HwndHandle
                val comboHwnd = (selectHandle.hwnd).also { expect(it).toBeNotNull() }!!
                expect(readWin32ClassName(comboHwnd)).toEqual("ComboBox")
                val sb = selectImpl.nativeWidget.bounds
                expect(sb.width > 0 && sb.height > 0).toBe(true)
                val comboRect = memScoped {
                    val r = alloc<RECT>()
                    expect(SendMessageW(comboHwnd, 0x0152u /* CB_GETDROPPEDCONTROLRECT */, 0uL, r.ptr.toLong()) != 0L).toBe(true)
                    r.bottom - r.top
                }
                expect(comboRect >= 260).toBe(true)

                val clickX = (sb.x + sb.width * 0.7f).toInt()
                val clickY = (sb.y + sb.height * 0.5f).toInt()
                val (anchorX, anchorY) = Win32NativeWindowHost.resolveSelectPopupClientAnchor(sb, clickX, clickY)
                expect(anchorX).toEqual(sb.x)
                expect(anchorY).toEqual(sb.y + sb.height)

                val syntheticAnchor = Win32NativeWindowHost.resolveSelectPopupClientAnchor(
                    Rect(24, 68, 180, 28),
                    clickX = 140,
                    clickY = 80
                )
                expect(syntheticAnchor).toEqual(24 to 96)

                dialog.close()
            }
    }
}
