package com.nexustools.genericui.swing

import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.SplitDropdownButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.feedback.Alert
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapPointerEvents
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.theme.ThemeColorSet
import com.nexustools.genericui.style.theme.ThemeConfig
import java.awt.Dimension
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingSystemThemeAndControlTintSuite: JestSuiteNode = jestSuite("SwingSystemThemeAndControlTintTest") {
    afterEach {

        com.nexustools.genericui.component.shell.Application.current?.setThemeConfig(ThemeConfig.DEFAULT)
        GenericUI.defaultThemeConfig = ThemeConfig.DEFAULT

    }


    it("buttonRendersNativeWhenBootstrapTypeIsNoneAndTintedOffscreenSpriteWhenTyped") {

        com.nexustools.genericui.component.shell.Application.current?.dispose()
        val btn = SwingButtonImpl()
        btn.setText("Save")
        btn.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.NONE })
        expect(btn.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)
        expect(btn.nativeWidget.isContentAreaFilled).toBe(true)
        expect(btn.nativeWidget.isBorderPainted).toBe(true)

        val customPrimary = RgbaColor(210, 45, 95, 255)
        val app = SwingApplicationImpl()
        val customTheme = ThemeConfig(
            lightColors = ThemeColorSet(primary = customPrimary),
            darkColors = ThemeColorSet(primary = customPrimary)
        )
        app.setThemeConfig(customTheme)
        expect(app.getThemeConfig()).toEqual(customTheme)

        btn.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
        expect(btn.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.PRIMARY)

        val sprite = btn.renderOffscreenButtonSprite(width = 120, height = 36, includeTextOverlay = false)
        expect(sprite.width).toEqual(120)
        expect(sprite.height).toEqual(36)

        val centerArgb = sprite.getRGB(60, 18)
        val r = (centerArgb ushr 16) and 0xFF
        val b = centerArgb and 0xFF
        expect(r > 140 && b > 40).toBe(true)

    }


    it("standardControlsIgnoreAestheticAndTypographyComponentStyleOverridesWhileStyledHonorsThem") {

        val style = ComponentStyle().apply {
            backgroundColor = RgbaColor(255, 0, 0, 255)
            color = RgbaColor(0, 255, 0, 255)
            borderColor = RgbaColor(0, 0, 255, 255)
            borderWidth = CssEdgeLengths.all(CssLength.px(4f))
            borderRadius = CssCornerRadii.px(12f)
            fontFamily = CssFontFamily.named("Monospace")
            fontSize = CssLength.px(24f)
            fontWeight = FontWeight.BOLD
            fontStyle = CssFontStyle.ITALIC
        }

        val stdBtn = SwingButtonImpl()
        stdBtn.applyComponentStyle(style)
        expect(stdBtn.nativeWidget.getClientProperty("backgroundColor")).toBeNull()
        expect(stdBtn.nativeWidget.getClientProperty("borderRadiusPx")).toBeNull()
        expect(stdBtn.nativeWidget.getClientProperty("fontSizePx")).toBeNull()

        val stdContainer = SwingContainerImpl()
        stdContainer.applyComponentStyle(style)
        expect(stdContainer.nativeWidget.getClientProperty("backgroundColor")).toBeNull()
        expect(stdContainer.nativeWidget.getClientProperty("borderRadiusPx")).toBeNull()

        val styledBtn = SwingStyledButtonImpl()
        styledBtn.applyComponentStyle(style)
        expect(styledBtn.nativeWidget.getClientProperty("backgroundColor")).toEqual(RgbaColor(255, 0, 0, 255))
        expect(styledBtn.nativeWidget.getClientProperty("borderRadiusPx")).toEqual(12f)

        val styledContainer = SwingStyledContainerImpl()
        styledContainer.applyComponentStyle(style)
        expect(styledContainer.nativeWidget.getClientProperty("backgroundColor")).toEqual(RgbaColor(255, 0, 0, 255))
        expect(styledContainer.nativeWidget.getClientProperty("borderRadiusPx")).toEqual(12f)

    }


    it("textAndMarkdownViewHonorTypographyAndBootstrapStyles") {

        val text = SwingTextImpl()
        text.setText("hello world")
        val typoStyle = ComponentStyle().apply {
            color = RgbaColor(20, 120, 220, 255)
            fontFamily = CssFontFamily.named("Serif")
            fontSize = CssLength.px(20f)
            fontWeight = FontWeight.BOLD
            fontStyle = CssFontStyle.ITALIC
            textAlign = TextAlignment.CENTER
            textDecoration = CssTextDecoration.UNDERLINE
            textTransform = TextTransform.UPPERCASE
            letterSpacing = CssLength.px(2f)
            lineHeight = CssLength.px(24f)
        }
        text.applyComponentStyle(typoStyle)
        expect(text.getText()).toEqual("HELLO WORLD")
        expect(text.nativeWidget.foreground.red).toEqual(20)
        expect(text.nativeWidget.foreground.green).toEqual(120)
        expect(text.nativeWidget.foreground.blue).toEqual(220)
        expect(text.nativeWidget.getClientProperty("fontSizePx")?.toString()).toEqual("20.0")

        val md = SwingMarkdownViewImpl()
        md.setMarkdown("markdown title")
        md.applyComponentStyle(typoStyle)
        md.applyComponentBootstrap(ComponentBootstrap().apply { textAlignment = TextAlignment.CENTER })
        expect(md.nativeWidget.text.contains("MARKDOWN TITLE")).toBe(true)
        expect(md.nativeWidget.font.size).toEqual(20)
        val renderedHtml = md.nativeWidget.getClientProperty("renderedHtml")?.toString().orEmpty()
        expect(renderedHtml.contains("font-size: 20px")).toBe(true)
        expect(renderedHtml.contains("text-align: center")).toBe(true)

    }


    it("tableColumnWeightsAndLazyGridMinColumnWidthAreHonored") {

        val table = SwingTableImpl()
        table.setHeaders(listOf("ID", "Name", "Status"))
        table.setColumnWeights(floatArrayOf(1f, 3f, 2f))
        expect(table.getColumnWeights()).toEqual(floatArrayOf(1f, 3f, 2f))
        val col0W = table.table.columnModel.getColumn(0).preferredWidth
        val col1W = table.table.columnModel.getColumn(1).preferredWidth
        expect(col1W > col0W).toBe(true)

        val grid = SwingLazyGridImpl()
        grid.setColumns(4)
        grid.setMinColumnWidthPx(150)
        expect(grid.getMinColumnWidthPx()).toEqual(150)
        expect(grid.resolveEffectiveColumns(availableWidthPx = 340)).toEqual(2)
        expect(grid.resolveEffectiveColumns(availableWidthPx = 800)).toEqual(4)

    }


    it("strictBootstrapTypePolicyPermitsButtonsAndNonControlsOnlyWhileStyledControlsIgnoreBootstrapType") {

        com.nexustools.genericui.component.shell.Application.current?.dispose()
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        val customPrimary = RgbaColor(210, 45, 95, 255)
        val app = SwingApplicationImpl()
        try {
            app.setThemeConfig(
                ThemeConfig(
                    lightColors = ThemeColorSet(primary = customPrimary),
                    darkColors = ThemeColorSet(primary = customPrimary)
                )
            )

            // Buttons & StyledButton DO reflect BootstrapType
            val button = SwingButtonImpl()
            button.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
            expect(button.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.PRIMARY)

            val styledBtn = SwingStyledButtonImpl()
            styledBtn.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
            expect(styledBtn.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.PRIMARY)

            val badge = Badge("New", type = BootstrapType.DANGER)
            val alert = Alert("Notice", type = BootstrapType.WARNING)
            val card = Card(title = "Card", type = BootstrapType.PRIMARY)
            val dropdown = DropdownButton("Menu").apply { bootstrap.type = BootstrapType.PRIMARY }
            val split = SplitDropdownButton("Split").apply { bootstrap.type = BootstrapType.DANGER }
            val pb = ProgressBar(progress = 0.5f).apply { bootstrap.type = BootstrapType.DANGER }
            val styledComp = StyledComponent().apply { bootstrap.type = BootstrapType.DANGER }
            val composite = object : Composite() {}.apply { bootstrap.type = BootstrapType.DANGER }
            val slider = StyledSlider().apply { bootstrap.type = BootstrapType.DANGER }

            val host = VStack().apply {
                addChild(badge)
                addChild(alert)
                addChild(card)
                addChild(dropdown)
                addChild(split)
                addChild(pb)
                addChild(styledComp)
                addChild(composite)
                addChild(slider)
            }
            val window = Window("Policy").apply { setContent(host) }
            window.show(factory)

            // Non-control Bootstrap components (Badge, Alert, Card) DO reflect BootstrapType
            val badgeImpl = badge.ensureNativeImpl() as SwingBaseNativeImpl
            expect(badgeImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.DANGER)

            val alertImpl = alert.ensureNativeImpl() as SwingBaseNativeImpl
            expect(alertImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.WARNING)

            val cardImpl = card.ensureNativeImpl() as SwingContainerImpl
            expect(cardImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.PRIMARY)
            // Non-styled Card ignores arbitrary aesthetic CSS outside Alien, using SemanticSurfaceStyleResolver
            val customCssBg = RgbaColor(10, 230, 30, 255)
            cardImpl.applyComponentStyle(
                ComponentStyle().apply {
                    backgroundColor = customCssBg
                    borderColor = RgbaColor(230, 220, 10, 255)
                }
            )
            expect(SwingSurfacePaintUtil.resolveImplicitStyleSpec(cardImpl, isDark = false)).toBeNull()
            val resolvedCardSpec = SwingSurfacePaintUtil.resolveEffectiveSurfaceSpec(
                nativeImpl = cardImpl,
                tagName = cardImpl.componentTagName,
                classPrefix = cardImpl.componentClassPrefix,
                classes = cardImpl.getClasses(),
                explicitSpec = null,
                isDark = false
            )
            expect(resolvedCardSpec?.backgroundColor).toEqual(customPrimary)

            // Inside custom style engine subtree (Alien), Card honors full CSS overrides
            cardImpl.setAttribute("data-style-engine", "custom")
            cardImpl.applyComponentStyle(ComponentStyle().apply { backgroundColor = customCssBg })
            expect(SwingSurfacePaintUtil.resolveImplicitStyleSpec(cardImpl, isDark = false)?.backgroundColor)
                .toEqual(customCssBg)
            cardImpl.setAttribute("data-style-engine", null)

            // Non-styled Badge ignores arbitrary aesthetic CSS outside Alien
            badgeImpl.applyComponentStyle(
                ComponentStyle().apply {
                    backgroundColor = customCssBg
                    color = RgbaColor(1, 2, 3, 255)
                }
            )
            expect(SwingSurfacePaintUtil.resolveImplicitStyleSpec(badgeImpl, isDark = false)).toBeNull()
            expect(badgeImpl.nativeWidget.background).not.toEqual(java.awt.Color(customCssBg.r, customCssBg.g, customCssBg.b, customCssBg.a))

            // DropdownButton & SplitDropdownButton MUST ignore BootstrapType on Swing
            val dropdownImpl = dropdown.ensureNativeImpl() as SwingDropdownImpl
            expect(dropdownImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)
            expect(dropdownImpl.nativeWidget.getClientProperty("useSystemControlAppearance")).toEqual("true")
            val sprite = dropdownImpl.renderOffscreenButtonSprite(width = 120, height = 36, includeTextOverlay = false)
            val centerArgb = sprite.getRGB(60, 18)
            val spriteRgb = RgbaColor((centerArgb ushr 16) and 0xFF, (centerArgb ushr 8) and 0xFF, centerArgb and 0xFF, 255)
            expect(spriteRgb).not.toEqual(customPrimary)

            val splitImpl = split.ensureNativeImpl() as SwingBaseNativeImpl
            expect(splitImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)

            // ProgressBar & other non-Button controls + generic StyledComponent/StyledContainer/Composite/StyledSlider MUST ignore BootstrapType
            val pbImpl = pb.ensureNativeImpl() as SwingProgressBarImpl
            expect(pbImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)
            expect(pbImpl.nativeWidget.getClientProperty("useSystemControlAppearance")).toEqual("true")

            val styledContainer = SwingStyledContainerImpl()
            styledContainer.applyComponentBootstrap(ComponentBootstrap().apply {
                type = BootstrapType.DANGER
                backgroundType = BootstrapType.SUCCESS
            })
            expect(styledContainer.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)
            expect(styledContainer.getStyledVisuals().backgroundColor).toBeNull()

            val styledCompImpl = styledComp.ensureNativeImpl() as SwingStyledComponentImpl
            expect(styledCompImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)
            expect(styledCompImpl.resolveCurrentVisuals().backgroundColor).toBeNull()

            val compositeImpl = composite.ensureNativeImpl() as SwingStyledContainerImpl
            expect(compositeImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)
            expect(compositeImpl.getStyledVisuals().backgroundColor).toBeNull()

            val sliderImpl = slider.ensureNativeImpl() as SwingStyledContainerImpl
            expect(sliderImpl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)
            expect(sliderImpl.getStyledVisuals().backgroundColor).toBeNull()

            window.dispose()

            val nonButtonControls = listOf<SwingBaseNativeImpl>(
                SwingDropdownImpl(),
                SwingSpinnerImpl(),
                SwingScrollViewImpl(),
                SwingTabContainerImpl(),
                SwingCheckboxImpl(),
                SwingRangeSliderImpl(),
                SwingSelectImpl(),
                SwingTextInputImpl(),
                SwingStyledTextInputImpl(),
                SwingContainerImpl(),
                SwingStyledContainerImpl(),
                SwingStyledComponentImpl()
            )
            val typedBootstrap = ComponentBootstrap().apply {
                type = BootstrapType.DANGER
                backgroundType = BootstrapType.WARNING
            }
            for (ctrl in nonButtonControls) {
                ctrl.applyComponentBootstrap(typedBootstrap)
                expect(ctrl.nativeWidget.getClientProperty("bootstrapType")).toEqual(BootstrapType.NONE)
            }
        } finally {
            app.dispose()
            if (prevFactory != null) GenericUI.initialize(prevFactory)
        }

    }


    it("swingStyledComponentInteractiveStatesProximalRelativeAbsoluteSignedTransformZIndexAndPointerEventsPassThrough") {

        com.nexustools.genericui.component.shell.Application.current?.dispose()
        val app = SwingApplicationImpl()
        try {
            val comp = StyledComponent()
            val scImpl = SwingNativeFactory().createStyledComponent("styled-component", "genericui:styled-component") as SwingStyledComponentImpl
            expect(comp).toBeNotNull(); if (comp == null) throw AssertionError("Expected comp to be non-null")
            scImpl.setStyledVisuals(
                StyledVisualSpec(
                    backgroundColor = RgbaColor(20, 40, 60, 255),
                    borderRadiusPx = 8f,
                    opacity = 0.85f
                )
            )
            scImpl.setHoverVisuals(StyledVisualSpec(backgroundColor = RgbaColor(30, 70, 110, 255)))
            scImpl.setFocusVisuals(StyledVisualSpec(focusRingColor = RgbaColor(0, 160, 255, 255), focusRingWidthPx = 2f))
            scImpl.setActiveVisuals(StyledVisualSpec(backgroundColor = RgbaColor(10, 20, 30, 255)))
            scImpl.setDisabledVisuals(StyledVisualSpec(backgroundColor = RgbaColor(120, 120, 120, 255)))
            expect(scImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(20, 40, 60, 255))

            scImpl.setHoveredState(true)
            expect(scImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(30, 70, 110, 255))
            scImpl.setActivePressedState(true)
            expect(scImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(10, 20, 30, 255))
            scImpl.setEnabled(false)
            expect(scImpl.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(120, 120, 120, 255))

            scImpl.setCustomCursorInternal(CssCursor.NONE)
            expect(scImpl.nativeWidget.cursor).toBeNotNull()

            // Proximal position: relative ancestor for nested position: static intermediate container + signed transform + zIndex + pointer-events: none
            val relativeAncestor = SwingContainerImpl()
            relativeAncestor.applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.RELATIVE
                width = CssLength.px(400)
                height = CssLength.px(300)
            })
            relativeAncestor.nativeWidget.setBounds(0, 0, 400, 300)

            val staticMiddle = SwingContainerImpl()
            staticMiddle.applyComponentStyle(ComponentStyle().apply {
                margin = CssEdgeLengths(top = CssLength.px(50f), left = CssLength.px(20f), right = CssLength.px(0f), bottom = CssLength.px(0f))
                width = CssLength.px(300f)
                height = CssLength.px(200f)
            })

            val absChild = SwingStyledComponentImpl()
            absChild.applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.ABSOLUTE
                top = CssLength.px(20f)
                right = CssLength.px(10f)
                zIndex = 25
                width = CssLength.px(80f)
                height = CssLength.px(30f)
                transform = CssTransform(
                    listOf(
                        CssTransformOp.Translate(CssLength.px(-10f), CssLength.px(-5f)),
                        CssTransformOp.Scale(1.25f)
                    )
                )
            })
            absChild.applyComponentBootstrap(ComponentBootstrap().apply { pointerEvents = BootstrapPointerEvents.NONE })

            val siblingLowerZ = SwingStyledComponentImpl()
            siblingLowerZ.applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.ABSOLUTE
                top = CssLength.px(20f)
                right = CssLength.px(10f)
                zIndex = 5
                width = CssLength.px(80f)
                height = CssLength.px(30f)
            })

            staticMiddle.addChildNative(siblingLowerZ, -1)
            staticMiddle.addChildNative(absChild, -1)
            relativeAncestor.addChildNative(staticMiddle, -1)

            relativeAncestor.nativeWidget.size = Dimension(400, 300)
            SwingFlexLayoutManager.layoutTreeNow(relativeAncestor.nativeWidget)

            // In relativeAncestor (400x300): right: 10px -> x = 400 - 10 - 80 = 310; top: 20px -> y = 20;
            // signed translate(-10, -5) -> (300, 15) in relativeAncestor.
            // staticMiddle is at (20, 50) inside relativeAncestor -> absChild local bounds = (280, -35, 80, 30)!
            expect(absChild.nativeWidget.x).toEqual(280)
            expect(absChild.nativeWidget.y).toEqual(-35)
            expect(absChild.nativeWidget.width).toEqual(80)
            expect(absChild.nativeWidget.height).toEqual(30)

            // Higher z-index (25 > 5) must be at Swing component index 0 (painted last / hit-tested first)
            expect(staticMiddle.nativeWidget.getComponentZOrder(absChild.nativeWidget)).toEqual(0)
            expect(staticMiddle.nativeWidget.getComponentZOrder(siblingLowerZ.nativeWidget)).toEqual(1)

            // pointer-events: none must make Swing contains() return false so lower z-order catches clicks
            expect(absChild.nativeWidget.contains(10, 10)).toBe(false)
            expect(siblingLowerZ.nativeWidget.contains(10, 10)).toBe(true)

            // Direct Window child with position: absolute & transform: translateX(-50%) is laid out accurately (not forced to 0,0,w,h)
            val win = SwingWindowImpl()
            val winAbs = SwingStyledComponentImpl()
            winAbs.applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.ABSOLUTE
                top = CssLength.px(20f)
                left = CssLength.percent(50f)
                width = CssLength.px(100f)
                height = CssLength.px(40f)
                transform = CssTransform(listOf(CssTransformOp.Translate(CssLength.percent(-50f))))
            })
            win.setWindowSize(Size(800, 600))
            win.addChildNative(winAbs, -1)
            val centerHost = winAbs.nativeWidget.parent!!
            centerHost.setSize(800, 600)
            centerHost.doLayout()
            expect(winAbs.nativeWidget.x).toEqual(350)
            expect(winAbs.nativeWidget.y).toEqual(20)
            expect(winAbs.nativeWidget.width).toEqual(100)
            expect(winAbs.nativeWidget.height).toEqual(40)
            win.dispose()
        } finally {
            app.dispose()
        }

    }
}
