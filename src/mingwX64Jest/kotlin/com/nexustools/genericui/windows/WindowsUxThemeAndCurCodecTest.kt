@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.SplitDropdownButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.action.ToggleButton
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopButtonNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.theme.SystemThemeDetector
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.windows.BS_AUTOCHECKBOX
import platform.windows.BS_PUSHBUTTON
import platform.windows.BS_SPLITBUTTON
import platform.windows.GWL_STYLE
import platform.windows.GetClassNameW
import platform.windows.GetWindowLongW
import platform.windows.HWND
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun readWin32ClassName(hwnd: HWND): String = memScoped {
    val buf = allocArray<UShortVar>(128)
    GetClassNameW(hwnd, buf, 128)
    buf.toKString()
}

@JestSuite
val windowsUxThemeAndCurCodecSuite: JestSuiteNode = jestSuite("WindowsUxThemeAndCurCodecTest") {

    it("testWindowsCurCodecEncodesImageBufferAndSvgWithExactHotspotAndIdType2") {

        val image = ImageBuffer(24, 24)
        image.fill(RgbaColor.TRANSPARENT)
        image.setPixel(7, 9, RgbaColor(220, 53, 69, 255))

        val imageCursor = CssCustomCursor.fromImageBuffer(
            imageBuffer = image,
            hotspotX = 7,
            hotspotY = 9,
            fallback = CssCursor.CROSSHAIR
        )
        val curBytes = WindowsCurCodec.encodeToCurBytes(imageCursor)
        expect(curBytes).toBeNotNull(); if (curBytes == null) throw AssertionError("Expected curBytes to be non-null")
        expect(WindowsCurCodec.isValidCurBinary(curBytes)).toBe(true)

        expect((curBytes[0].toInt() and 0xFF) or ((curBytes[1].toInt() and 0xFF) shl 8)).toEqual(0)
        expect((curBytes[2].toInt() and 0xFF) or ((curBytes[3].toInt() and 0xFF) shl 8)).toEqual(2)
        expect((curBytes[4].toInt() and 0xFF) or ((curBytes[5].toInt() and 0xFF) shl 8)).toEqual(1)

        expect(WindowsCurCodec.parseCurHotspot(curBytes)).toEqual(7 to 9)
        expect(WindowsCurCodec.parseCurDimensions(curBytes)).toEqual(24 to 24)

        val svgCursor = CssCustomCursor.fromSvg(
            svgMarkup = """<svg viewBox="0 0 32 32"><circle cx="16" cy="16" r="10" fill="#0d6efd"/></svg>""",
            widthPx = 32,
            heightPx = 32,
            hotspotX = 16,
            hotspotY = 16,
            fallback = CssCursor.POINTER
        )
        val svgCurBytes = WindowsCurCodec.encodeToCurBytes(svgCursor)
        expect(svgCurBytes).toBeNotNull(); if (svgCurBytes == null) throw AssertionError("Expected svgCurBytes to be non-null")
        expect(WindowsCurCodec.isValidCurBinary(svgCurBytes)).toBe(true)
        expect(WindowsCurCodec.parseCurHotspot(svgCurBytes)).toEqual(16 to 16)
        expect(WindowsCurCodec.parseCurDimensions(svgCurBytes)).toEqual(32 to 32)

    }


    it("testDesktopBaseNativeImplUserCssClassIsolationHidesBootstrapEnumClasses") {

        GenericUI.initialize(WindowsNativeFactory())
        val window = Window("Test Window")

        val button = Button("Delete Item")
        button.bootstrap.apply {
            type = BootstrapType.DANGER
            width = BootstrapWidth.W_100
            display = DisplayMode.FLEX
            paddingX = SpacingScale.S4
            marginX = SpacingScale.AUTO
        }
        window.addChild(button)
        window.show()

        val impl = button.ensureNativeImpl() as DesktopBaseNativeImpl<*>
        expect(impl.getClasses().isEmpty()).toBe(true)
        expect(impl.getClass()).toEqual("")
        expect(impl.hasClass("btn-danger")).toBe(false)
        expect(impl.hasClass("w-100")).toBe(false)
        expect(impl.hasClass("d-flex")).toBe(false)
        expect(impl.hasClass("px-4")).toBe(false)
        expect(impl.hasClass("mx-auto")).toBe(false)

        val internalEnumClasses = impl.getEnumClasses()
        expect(internalEnumClasses.contains("btn-danger")).toBe(true)
        expect(internalEnumClasses.contains("w-100")).toBe(true)
        expect(internalEnumClasses.contains("d-flex")).toBe(true)
        expect(internalEnumClasses.contains("px-4")).toBe(true)
        expect(internalEnumClasses.contains("mx-auto")).toBe(true)
        expect(impl.resolveBootstrapWidthFraction()).toEqual(1.0f)
        expect(impl.isHorizontalMarginAuto()).toEqual(true to true)
        expect(impl.getEffectivePaddingInsets().left).toEqual(SpacingScale.S4.toPixels())
        expect(impl.getEffectivePaddingInsets().right).toEqual(SpacingScale.S4.toPixels())

        button.addClass("my-custom-action")
        expect(impl.getClasses()).toEqual(setOf("my-custom-action"))
        expect(impl.getClass()).toEqual("my-custom-action")
        expect(impl.hasClass("my-custom-action")).toBe(true)
        expect(impl.hasClass("btn-danger")).toBe(false)
        expect(impl.hasClass("w-100")).toBe(false)

    }


    it("testUnstyledNativeControlVsBootstrapTypeSemanticTintingAndThemeAuto") {

        val prevOverride = SystemThemeDetector.overrideDetectedTheme
        val prevForced = Win32NativeWindowHost.forcedThemeMode
        try {
            val factory = WindowsNativeFactory()
            GenericUI.initialize(factory)
            val window = Window("Test Window")

            val unstyledBtn = Button("System Default")
            window.addChild(unstyledBtn)
            window.show()
            val unstyledImpl = unstyledBtn.ensureNativeImpl() as DesktopButtonNativeImpl<*>
            expect(unstyledImpl.isNativeDefaultButtonMode()).toBe(true)
            val unstyledHwnd = ((unstyledImpl.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(unstyledHwnd)).toEqual("Button")
            expect(GetWindowLongW(unstyledHwnd, GWL_STYLE) and 0x0F).toEqual(BS_PUSHBUTTON)

            val dangerBtn = Button("Danger Action").apply {
                type = BootstrapType.DANGER
            }
            window.addChild(dangerBtn)
            val dangerImpl = dangerBtn.ensureNativeImpl() as DesktopButtonNativeImpl<*>
            expect(dangerImpl.isNativeDefaultButtonMode()).toBe(false)
            val dangerHwnd = ((dangerImpl.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(dangerHwnd)).toEqual("Button")

            val lightSpec = Win32StyledWidgetHelper.resolveBootstrapButtonVisualSpec(dangerImpl, isDark = false)
            val darkSpec = Win32StyledWidgetHelper.resolveBootstrapButtonVisualSpec(dangerImpl, isDark = true)
            expect(lightSpec.backgroundColor).toEqual(BootstrapColorPalette.resolveColor(BootstrapType.DANGER, darkMode = false))
            expect(darkSpec.backgroundColor).toEqual(BootstrapColorPalette.resolveColor(BootstrapType.DANGER, darkMode = true))
            expect(lightSpec.textColor).toEqual(BootstrapColorPalette.resolveForegroundOn(BootstrapType.DANGER))

            // Standard Button ignores inline aesthetic backgroundColor override while StyledButton obeys it
            val customBg = RgbaColor(18, 140, 95)
            dangerBtn.style.apply {
                backgroundColor = customBg
                paddingLeft = CssLength.px(18)
            }
            expect(Win32StyledWidgetHelper.resolveBootstrapButtonVisualSpec(dangerImpl, isDark = false).backgroundColor).toEqual(BootstrapColorPalette.resolveColor(BootstrapType.DANGER, darkMode = false))
            expect(dangerImpl.getEffectivePaddingInsets().left).toEqual(18)

            val styledDangerBtn = StyledButton("Styled Danger").apply {
                type = BootstrapType.DANGER
            }
            window.addChild(styledDangerBtn)
            val styledDangerImpl = styledDangerBtn.ensureNativeImpl() as DesktopBaseNativeImpl<*>
            val styledHandle = styledDangerImpl.nativeWidget as Win32HwndHandle
            expect(readWin32ClassName((styledHandle.hwnd).also { expect(it).toBeNotNull() }!!)).toEqual("GenericUIStyledButtonW")
            styledDangerBtn.style.apply {
                backgroundColor = customBg
                paddingLeft = CssLength.px(18)
            }
            expect(Win32StyledWidgetHelper.resolveEffectiveVisualSpec(
                    styledHandle,
                    styledDangerImpl,
                    "GenericUIStyledButtonW",
                    isDark = false
                ).backgroundColor).toEqual(customBg)
            expect(styledDangerImpl.getEffectivePaddingInsets().left).toEqual(18)

            // Button-only BootstrapType rule: ToggleButton uses genuine "Button" (WC_BUTTON) with NM_CUSTOMDRAW
            // tinting when DANGER is set, while non-Button native controls retain genuine unmodified Win32 / ComCtl32 HWND classes.
            val toggleBtn = ToggleButton("Toggle", selected = true, type = BootstrapType.DANGER)
            val dropdownBtn = DropdownButton("Menu").apply { bootstrap.type = BootstrapType.PRIMARY }
            val splitDropdownBtn = SplitDropdownButton("Split").apply { bootstrap.type = BootstrapType.SUCCESS }
            val progressDanger = ProgressBar(progress = 0.5f).apply { bootstrap.type = BootstrapType.DANGER }
            val checkboxDanger = CheckBox("Check", checked = true).apply { bootstrap.type = BootstrapType.DANGER }
            val sliderDanger = RangeSlider(minValue = 50.0, maxValue = 50.0).apply { bootstrap.type = BootstrapType.DANGER }
            val selectDanger = Select(listOf(SelectOption("a", "A")), "a").apply { bootstrap.type = BootstrapType.DANGER }
            val tabsDanger = TabContainer().apply {
                bootstrap.type = BootstrapType.DANGER
                addTab(Tab(title = "T1"), Text("Body"))
            }
            val scrollDanger = ScrollView().apply { bootstrap.type = BootstrapType.DANGER }
            val textFieldDanger = TextField("Hello").apply { bootstrap.type = BootstrapType.DANGER }
            val containerDanger = Container().apply { bootstrap.type = BootstrapType.DANGER }

            listOf(
                toggleBtn,
                dropdownBtn,
                splitDropdownBtn,
                progressDanger,
                checkboxDanger,
                sliderDanger,
                selectDanger,
                tabsDanger,
                scrollDanger,
                textFieldDanger,
                containerDanger
            ).forEach { window.addChild(it) }

            val toggleImpl = toggleBtn.ensureNativeImpl() as DesktopButtonNativeImpl<*>
            expect(toggleImpl.isNativeDefaultButtonMode()).toBe(false)
            expect(readWin32ClassName(((toggleImpl.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!)).toEqual("Button")

            val ddHwnd = ((dropdownBtn.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(ddHwnd)).toEqual("Button")
            expect(GetWindowLongW(ddHwnd, GWL_STYLE) and 0x0F).toEqual(BS_SPLITBUTTON)

            val splitHwnd = ((splitDropdownBtn.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(splitHwnd)).toEqual("Button")
            expect(GetWindowLongW(splitHwnd, GWL_STYLE) and 0x0F).toEqual(BS_SPLITBUTTON)

            expect(readWin32ClassName(((progressDanger.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!)).toEqual("msctls_progress32")
            val chkHwnd = ((checkboxDanger.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(chkHwnd)).toEqual("Button")
            expect(GetWindowLongW(chkHwnd, GWL_STYLE) and 0x0F).toEqual(BS_AUTOCHECKBOX)
            expect(readWin32ClassName(((sliderDanger.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!)).toEqual("msctls_trackbar32")
            expect(readWin32ClassName(((selectDanger.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!)).toEqual("ComboBox")
            expect(readWin32ClassName(((tabsDanger.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!)).toEqual("SysTabControl32")
            expect(readWin32ClassName(((scrollDanger.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!)).toEqual("GenericUIScrollViewW")
            expect(readWin32ClassName(((textFieldDanger.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd).also { expect(it).toBeNotNull() }!!)).toEqual("Edit")

            // ThemeMode.AUTO detection
            val app = Application(Container("div"))
            app.run(factory)
            val appImpl = app.appNativeImpl as WindowsApplicationNativeImpl
            SystemThemeDetector.overrideDetectedTheme = ThemeMode.DARK
            app.setThemeMode(ThemeMode.AUTO)
            expect(app.getThemeMode()).toEqual(ThemeMode.AUTO)
            expect(app.getResolvedTheme()).toEqual(ThemeMode.DARK)
            expect(appImpl.nativeApplication.attributes["dwmUseImmersiveDarkMode"]).toEqual(true)
            expect(Win32NativeWindowHost.isWindowsSystemDarkTheme()).toBe(true)

            SystemThemeDetector.overrideDetectedTheme = ThemeMode.LIGHT
            app.setThemeMode(ThemeMode.AUTO)
            expect(app.getResolvedTheme()).toEqual(ThemeMode.LIGHT)
            expect(appImpl.nativeApplication.attributes["dwmUseImmersiveDarkMode"]).toEqual(false)
            expect(Win32NativeWindowHost.isWindowsSystemDarkTheme()).toBe(false)
        } finally {
            SystemThemeDetector.overrideDetectedTheme = prevOverride
            Win32NativeWindowHost.forcedThemeMode = prevForced
        }

    }
}
