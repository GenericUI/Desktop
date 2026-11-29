@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.form.styled.StyledTextArea
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.Spacer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopStyledTextInputNativeImpl
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomPropertyValue
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.windows.impl.WindowsButtonNativeImpl
import com.nexustools.genericui.windows.impl.WindowsCheckboxNativeImpl
import com.nexustools.genericui.windows.impl.WindowsRangeSliderNativeImpl
import com.nexustools.genericui.windows.impl.WindowsSelectNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledButtonNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledTextInputNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTextInputNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTextNativeImpl
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.windows.ClientToScreen
import platform.windows.ES_MULTILINE
import platform.windows.GetClassNameW
import platform.windows.GetFocus
import platform.windows.GetWindowLongW
import platform.windows.GWL_STYLE
import platform.windows.HTCAPTION
import platform.windows.HTCLIENT
import platform.windows.HTTRANSPARENT
import platform.windows.HWND
import platform.windows.MK_LBUTTON
import platform.windows.POINT
import platform.windows.SendMessageW
import platform.windows.VK_RETURN
import platform.windows.WM_KEYDOWN
import platform.windows.WM_LBUTTONDOWN
import platform.windows.WM_LBUTTONUP
import platform.windows.WM_NCHITTEST
import platform.windows.WS_BORDER
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private inline fun withVisualHost(block: (WindowsNativeFactory) -> Unit) {
    val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
    val prevVisualTest = Win32NativeWindowHost.visualTestMode
    WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
    Win32NativeWindowHost.visualTestMode = true
    Win32NativeWindowHost.closeAllVisualWindows()
    try {
        val factory = WindowsNativeFactory()
        GenericUI.initialize(factory)
        block(factory)
    } finally {
        Win32NativeWindowHost.closeAllVisualWindows()
        Win32NativeWindowHost.visualTestBannerText = null
        Win32NativeWindowHost.visualTestMode = prevVisualTest
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
    }
}
private fun readWin32ClassName(hwnd: HWND): String = memScoped {
    val buf = allocArray<UShortVar>(128)
    GetClassNameW(hwnd, buf, 128)
    buf.toKString()
}
private fun screenHitLParamForChildCenter(hostHwnd: HWND, childHandle: Win32HwndHandle): Long {
    val bounds = childHandle.bounds
    val cx = bounds.x + bounds.width / 2
    val cy = bounds.y + bounds.height / 2
    return screenHitLParamForClientPoint(hostHwnd, cx, cy)
}
private fun screenHitLParamForClientPoint(hostHwnd: HWND, clientX: Int, clientY: Int): Long = memScoped {
    val pt = alloc<POINT>()
    pt.x = clientX
    pt.y = clientY
    ClientToScreen(hostHwnd, pt.ptr)
    (((pt.y and 0xFFFF).toLong()) shl 16) or (pt.x and 0xFFFF).toLong()
}

@JestSuite
val windowsStyledTextInputAndLabelTargetSuite: JestSuiteNode = jestSuite("WindowsStyledTextInputAndLabelTargetTest") {

    it("testFactoryCreatesSinglelineAndMultilineStyledTextInputsWithMatchedEditHwnd") {
        withVisualHost { factory ->
                val rawSingleImpl = factory.createStyledTextInput(multiline = false, classPrefix = "styled-textfield")
                val rawMultiImpl = factory.createStyledTextInput(multiline = true, classPrefix = "styled-textarea")

                expect(rawSingleImpl is WindowsStyledTextInputNativeImpl).toBe(true)
                expect(rawSingleImpl is DesktopStyledTextInputNativeImpl<*>).toBe(true)
                expect(rawMultiImpl is WindowsStyledTextInputNativeImpl).toBe(true)
                val singleImpl = rawSingleImpl as WindowsStyledTextInputNativeImpl
                val multiImpl = rawMultiImpl as WindowsStyledTextInputNativeImpl

                val singleOuterHwnd = (singleImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                val singleEditHwnd = (singleImpl.editHandle.hwnd).also { expect(it).toBeNotNull() }!!
                val multiEditHwnd = (multiImpl.editHandle.hwnd).also { expect(it).toBeNotNull() }!!

                expect(readWin32ClassName(singleOuterHwnd)).toEqual("GenericUIStyledTextInputW")
                expect(readWin32ClassName(singleEditHwnd)).toEqual("Edit")
                expect(readWin32ClassName(multiEditHwnd)).toEqual("Edit")

                val singleEditStyle = GetWindowLongW(singleEditHwnd, GWL_STYLE)
                val multiEditStyle = GetWindowLongW(multiEditHwnd, GWL_STYLE)
                expect(singleEditStyle and WS_BORDER).toEqual(0)
                expect(singleEditStyle and ES_MULTILINE).toEqual(0)
                expect((multiEditStyle and ES_MULTILINE) != 0).toBe(true)

                val pillBase = StyledVisualSpec(
                    backgroundColor = RgbaColor(24, 30, 44, 255),
                    textColor = RgbaColor(240, 244, 255, 255),
                    placeholderColor = RgbaColor(148, 163, 184, 255),
                    borderColor = RgbaColor(72, 108, 168, 255),
                    borderWidthPx = 2f,
                    borderStyle = CssBorderStyle.SOLID,
                    borderRadiusPx = 18f,
                    padding = EdgeInsets(6, 14, 6, 14),
                    fontFamily = "Segoe UI",
                    fontSizePx = 15f,
                    fontWeightNumeric = 600
                )
                val hoverSpec = StyledVisualSpec(borderColor = RgbaColor(112, 162, 240, 255))
                val focusSpec = StyledVisualSpec(
                    borderColor = RgbaColor(64, 156, 255, 255),
                    focusRingColor = RgbaColor(64, 156, 255, 160),
                    focusRingWidthPx = 3f
                )

                singleImpl.setBaseVisuals(pillBase)
                singleImpl.setHoverVisuals(hoverSpec)
                singleImpl.setFocusVisuals(focusSpec)
                singleImpl.setPlaceholder("Type URL or search...")
                singleImpl.setBounds(com.nexustools.genericui.geometry.Rect(0, 0, 280, 38))

                expect(singleImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(24, 30, 44, 255))
                expect(singleImpl.getPlaceholder()).toEqual("Type URL or search...")

                val expectedBgRef = Win32DwmUxThemeBridge.colorRefRgb(24, 30, 44)
                val expectedFgRef = Win32DwmUxThemeBridge.colorRefRgb(240, 244, 255)
                expect(singleImpl.editHandle.bgColorRef).toEqual(expectedBgRef)
                expect(singleImpl.editHandle.fgColorRef).toEqual(expectedFgRef)

                val editBounds = singleImpl.editHandle.bounds
                expect(editBounds.x >= 14).toBe(true)
                expect(editBounds.width in 100..(280 - 28)).toBe(true)
                expect(editBounds.y > 0 && editBounds.y + editBounds.height < 38).toBe(true)

                singleImpl.setHoveredState(true)
                expect(singleImpl.resolveCurrentVisuals().borderColor).toEqual(RgbaColor(112, 162, 240, 255))

                singleImpl.setFocusedState(true)
                expect(singleImpl.resolveCurrentVisuals().borderColor).toEqual(RgbaColor(64, 156, 255, 255))
                expect(singleImpl.resolveCurrentVisuals().focusRingWidthPx).toEqual(3f)

                var submittedValue: String? = null
                singleImpl.setOnSubmit { submittedValue = it }
                singleImpl.setValue("https://example.org")
                expect(Win32RetainedControlSupport.readWindowText(singleEditHwnd)).toEqual("https://example.org")

                SendMessageW(singleEditHwnd, WM_KEYDOWN.toUInt(), VK_RETURN.toULong(), 0L)
                expect(submittedValue).toEqual("https://example.org")
            }
    }


    it("testLabelTargetClickAndControlFocusTransferToRealWin32Hwnds") {
        withVisualHost { factory ->
                val styledField = StyledTextField(value = "", placeholder = "Enter email").apply {
                    style.apply {
                        backgroundColor = RgbaColor(28, 32, 42, 255)
                        color = RgbaColor(242, 244, 248, 255)
                        setCustomProperty("--placeholder-color", CssCustomPropertyValue.Color(RgbaColor(150, 160, 175, 255)))
                        borderColor = RgbaColor(80, 110, 160, 255)
                        borderWidth = CssEdgeLengths.all(CssLength.px(1f))
                        borderRadius = CssCornerRadii.px(16f)
                        width = CssLength.px(240)
                        height = CssLength.px(36)
                    }
                }
                val emailLabel = Label(text = "Email:", target = styledField).apply {
                    style.width = CssLength.px(80)
                    style.height = CssLength.px(24)
                }
                val styledArea = StyledTextArea(value = "", placeholder = "Notes").apply {
                    style.apply {
                        backgroundColor = RgbaColor(28, 32, 42, 255)
                        borderRadius = CssCornerRadii.px(12f)
                        width = CssLength.px(240)
                        height = CssLength.px(72)
                    }
                }
                val plainField = TextField(value = "", placeholder = "Plain").apply {
                    style.width = CssLength.px(200)
                    style.height = CssLength.px(30)
                }
                val plainBtn = Button("Submit").apply { style.width = CssLength.px(100); style.height = CssLength.px(30) }
                val styledBtn = StyledButton("Styled").apply { style.width = CssLength.px(100); style.height = CssLength.px(30) }
                val selectBox = Select(
                    options = listOf(SelectOption("a", "Alpha"), SelectOption("b", "Beta")),
                    selectedValue = "a"
                ).apply {
                    style.width = CssLength.px(120)
                    style.height = CssLength.px(30)
                }
                val checkBox = CheckBox("Agree").apply { style.width = CssLength.px(120); style.height = CssLength.px(24) }
                val slider = RangeSlider(minValue = 50.0, maxValue = 50.0, min = 0.0, max = 100.0).apply {
                    style.width = CssLength.px(160)
                    style.height = CssLength.px(28)
                }

                val root = VStack(gapPx = 8).apply {
                    addChild(emailLabel)
                    addChild(styledField)
                    addChild(styledArea)
                    addChild(plainField)
                    addChild(plainBtn)
                    addChild(styledBtn)
                    addChild(selectBox)
                    addChild(checkBox)
                    addChild(slider)
                }
                val window = Window(title = "Focus Transfer Test", initialSize = Size(480, 480)).also {
                    it.setContent(root)
                    it.show(factory)
                }
                Win32NativeWindowHost.pumpVisualWindowEvents(20L)

                val labelImpl = emailLabel.ensureNativeImpl() as WindowsTextNativeImpl
                val styledImpl = styledField.ensureNativeImpl() as WindowsStyledTextInputNativeImpl
                val areaImpl = styledArea.ensureNativeImpl() as WindowsStyledTextInputNativeImpl
                val plainInputImpl = plainField.ensureNativeImpl() as WindowsTextInputNativeImpl
                val btnImpl = plainBtn.ensureNativeImpl() as WindowsButtonNativeImpl
                val styledBtnImpl = styledBtn.ensureNativeImpl() as WindowsStyledButtonNativeImpl
                val selectImpl = selectBox.ensureNativeImpl() as WindowsSelectNativeImpl
                val checkImpl = checkBox.ensureNativeImpl() as WindowsCheckboxNativeImpl
                val sliderImpl = slider.ensureNativeImpl() as WindowsRangeSliderNativeImpl

                val labelHwnd = (labelImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                val styledEditHwnd = (styledImpl.editHandle.hwnd).also { expect(it).toBeNotNull() }!!

                // Click on the Static Label HWND (WM_LBUTTONDOWN -> WM_LBUTTONUP) must invoke Label.target focus
                expect(styledField.isFocused).toBe(false)
                SendMessageW(labelHwnd, WM_LBUTTONDOWN.toUInt(), MK_LBUTTON.toULong(), 0L)
                SendMessageW(labelHwnd, WM_LBUTTONUP.toUInt(), 0uL, 0L)
                expect(styledField.isFocused).toBe(true)
                expect(GetFocus()).toEqual(styledEditHwnd)

                // Clicking directly on outer rounded pill HWND moves focus to inner Edit HWND
                styledField.isFocused = false
                plainBtn.isFocused = true
                val outerHwnd = (styledImpl.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                SendMessageW(outerHwnd, WM_LBUTTONDOWN.toUInt(), MK_LBUTTON.toULong(), 0L)
                SendMessageW(outerHwnd, WM_LBUTTONUP.toUInt(), 0uL, 0L)
                expect(GetFocus()).toEqual(styledEditHwnd)

                // All interactive Win32 controls transfer OS focus when setFocusedState(true) is invoked
                areaImpl.setFocusedState(true)
                expect(GetFocus()).toEqual(areaImpl.editHandle.hwnd)

                plainInputImpl.setFocusedState(true)
                expect(GetFocus()).toEqual(plainInputImpl.nativeWidget.hwnd)

                btnImpl.setFocusedState(true)
                expect(GetFocus()).toEqual(btnImpl.nativeWidget.hwnd)

                styledBtnImpl.setFocusedState(true)
                expect(GetFocus()).toEqual(styledBtnImpl.nativeWidget.hwnd)

                selectImpl.setFocusedState(true)
                expect(GetFocus()).toEqual(selectImpl.nativeWidget.hwnd)

                checkImpl.setFocusedState(true)
                expect(GetFocus()).toEqual(checkImpl.nativeWidget.hwnd)

                sliderImpl.setFocusedState(true)
                expect(GetFocus()).toEqual(sliderImpl.nativeWidget.hwnd)

                // Touch `window` cleanly so compiler keeps local ref alive through assertions
                expect(window.nativeImpl).toBeNotNull()
            }
    }


    it("testChromiumTitleBarStripMountingHitTestingAndConcaveFilletGeometry") {
        withVisualHost { factory ->
                val activeTabCard = StyledContainer(tagName = "div", classPrefix = "gui-tab-item").apply {
                    addClass("gui-tab-item", "gui-tab-item--active", "gui-tab-item--chromium")
                    style.backgroundColor = RgbaColor(41, 42, 45, 255)
                    style.borderColor = RgbaColor(60, 64, 67, 255)
                    style.borderWidth = CssEdgeLengths.all(CssLength.px(1f))
                    style.borderRadius = CssCornerRadii.px(10f, 10f, 0f, 0f)
                    style.width = CssLength.px(156)
                    style.height = CssLength.px(34)
                    setOnClick {}
                    addChild(Text("Example").apply { style.width = CssLength.px(88); style.height = CssLength.px(20) })
                    addChild(Button("×").apply { style.width = CssLength.px(22); style.height = CssLength.px(22) })
                }
                val newTabBtn = Button("+").apply {
                    addClass("gui-tab-strip-new-tab")
                    style.width = CssLength.px(28)
                    style.height = CssLength.px(26)
                }
                val searchTabBtn = Button("⌄").apply {
                    addClass("gui-tab-strip-search")
                    style.width = CssLength.px(28)
                    style.height = CssLength.px(26)
                }
                val dragSpacer = Spacer().apply {
                    addClass("gui-tab-strip-spacer")
                    style.height = CssLength.px(28)
                    style.flexGrow = 1f
                }
                val tabStrip = HStack(gapPx = 4).apply {
                    addClass("gui-tab-strip", "gui-tab-strip--titlebar")
                    style.alignItems = AlignItems.END
                    style.height = CssLength.px(36f)
                    addChild(searchTabBtn)
                    addChild(activeTabCard)
                    addChild(newTabBtn)
                    addChild(dragSpacer)
                }
                val trailingHelpBtn = Button("?").apply { style.width = CssLength.px(28); style.height = CssLength.px(26) }

                val titleBar = TitleBar(
                    customTitleBar = true,
                    showWindowTitle = false,
                    showWindowIcon = true
                )
                    .addLeading(tabStrip)
                    .addTrailing(trailingHelpBtn)

                val window = Window(title = "Browser Chrome", initialSize = Size(960, 620)).also {
                    it.setTitleBar(titleBar)
                    it.setContent(VStack())
                    it.show(factory)
                }
                Win32NativeWindowHost.pumpVisualWindowEvents(20L)
                val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                val hostHwnd = (Win32NativeWindowHost.resolveHwndForWindow(winImpl)).also { expect(it).toBeNotNull() }!!
                val titleBarH = Win32NativeWindowHost.getMainWindowTitleBarHeight(winImpl)
                expect(titleBarH >= 32).toBe(true)

                val stripImpl = tabStrip.ensureNativeImpl() as DesktopBaseNativeImpl<*>
                val stripBounds = stripImpl.getBounds()
                expect(stripBounds.width > 500).toBe(true)
                expect(stripBounds.y + stripBounds.height).toEqual(titleBarH)

                val trailingImpl = trailingHelpBtn.ensureNativeImpl() as DesktopBaseNativeImpl<*>
                val trailingBounds = trailingImpl.getBounds()
                expect(trailingBounds.width in 28..64).toBe(true)
                expect(stripBounds.x + stripBounds.width <= trailingBounds.x).toBe(true)

                // Hit-testing on children inside titlebar tab strip
                val activeTabHandle = activeTabCard.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                val newTabHandle = newTabBtn.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                val searchTabHandle = searchTabBtn.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle
                val spacerHandle = dragSpacer.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle

                expect(Win32NativeWindowHost.isInteractiveTitleBarChildWidget(activeTabHandle)).toBe(true)
                expect(Win32NativeWindowHost.isInteractiveTitleBarChildWidget(newTabHandle)).toBe(true)
                expect(Win32NativeWindowHost.isInteractiveTitleBarChildWidget(searchTabHandle)).toBe(true)
                expect(Win32NativeWindowHost.isInteractiveTitleBarChildWidget(spacerHandle)).toBe(false)

                // Verify host WM_NCHITTEST returns HTCLIENT over interactive tab/buttons and HTCAPTION over drag spacer
                val activeTabBounds = activeTabHandle.bounds
                expect(activeTabBounds.width >= 80 && activeTabBounds.height >= 20).toBe(true)
                val tabHitLParam = screenHitLParamForClientPoint(
                    hostHwnd,
                    stripBounds.x + activeTabBounds.x + (activeTabBounds.width / 2).coerceAtLeast(16),
                    stripBounds.y + activeTabBounds.y + (activeTabBounds.height / 2).coerceIn(8, 20)
                )
                expect(SendMessageW(hostHwnd, WM_NCHITTEST.toUInt(), 0uL, tabHitLParam)).toEqual(HTCLIENT.toLong())

                val newTabBounds = newTabHandle.bounds
                val plusHitLParam = screenHitLParamForClientPoint(
                    hostHwnd,
                    stripBounds.x + newTabBounds.x + newTabBounds.width / 2,
                    stripBounds.y + newTabBounds.y + newTabBounds.height / 2
                )
                expect(SendMessageW(hostHwnd, WM_NCHITTEST.toUInt(), 0uL, plusHitLParam)).toEqual(HTCLIENT.toLong())

                val spacerBounds = spacerHandle.bounds
                val spacerHitLParam = screenHitLParamForClientPoint(
                    hostHwnd,
                    stripBounds.x + spacerBounds.x + spacerBounds.width / 2,
                    stripBounds.y + spacerBounds.y + (spacerBounds.height / 2).coerceAtLeast(10)
                )
                val spacerHwnd = (spacerHandle.hwnd).also { expect(it).toBeNotNull() }!!
                val spacerScreenX = (spacerHitLParam and 0xFFFFL).toShort().toInt()
                val spacerScreenY = ((spacerHitLParam shr 16) and 0xFFFFL).toShort().toInt()
                expect(Win32NativeWindowHost.childHwndNcHitTest(spacerHwnd, spacerScreenX, spacerScreenY)).toEqual(HTTRANSPARENT.toLong())
                expect(SendMessageW(hostHwnd, WM_NCHITTEST.toUInt(), 0uL, spacerHitLParam)).toEqual(HTCAPTION.toLong())

                // Verify active Chromium tab per-corner radii + bottom concave fillet ear SDF
                val activeContainerImpl = activeTabCard.ensureNativeImpl() as WindowsStyledContainerNativeImpl
                val spec = Win32StyledWidgetHelper.resolveEffectiveVisualSpec(
                    entry = activeTabHandle,
                    owner = activeContainerImpl,
                    win32Class = activeTabHandle.actualWin32ClassName,
                    isDark = true
                )
                val radii = Win32StyledWidgetHelper.resolveCornerRadii(
                    entry = activeTabHandle,
                    owner = activeContainerImpl,
                    spec = spec,
                    width = 156,
                    height = 34
                )
                expect(radii.topLeft).toEqual(10f)
                expect(radii.topRight).toEqual(10f)
                expect(radii.bottomRight).toEqual(0f)
                expect(radii.bottomLeft).toEqual(0f)
                expect(radii.chromiumFilletEarPx > 0f).toBe(true)
                expect(radii.skipBottomBorder).toBe(true)

                val notchOutsideSd = Win32StyledWidgetHelper.chromiumActiveTabSignedDistance(
                    px = 1f,
                    py = 34f - radii.chromiumFilletEarPx + 1f,
                    width = 156f,
                    height = 34f,
                    radii = radii
                )
                val earTipInsideSd = Win32StyledWidgetHelper.chromiumActiveTabSignedDistance(
                    px = radii.chromiumFilletEarPx - 0.5f,
                    py = 33.5f,
                    width = 156f,
                    height = 34f,
                    radii = radii
                )
                expect(notchOutsideSd > 0f).toBe(true)
                expect(earTipInsideSd < 0f).toBe(true)
            }
    }
}
