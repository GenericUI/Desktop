package com.nexustools.genericui.swing

import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import java.awt.Color
import java.awt.Rectangle
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.swing.JScrollPane
import javax.swing.JSplitPane
import javax.swing.UIManager
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingComprehensiveLayoutAndThemeSuite: JestSuiteNode = jestSuite("SwingComprehensiveLayoutAndThemeTest") {

    it("eagerSystemLafInitializesAppearanceDetectsOsThemesAndPreservesButtonDefaults") {

        val factory = SwingNativeFactory()
        expect(factory).toBeNotNull(); if (factory == null) throw AssertionError("Expected factory to be non-null")

        if (SwingApplicationImpl.isMacOs()) {
            expect(System.getProperty("apple.awt.application.appearance")).toEqual("system")
        }

        expect(SwingApplicationImpl.resolvePreferredSystemLafClassName(
                osName = "Linux",
                systemLafClassName = "javax.swing.plaf.metal.MetalLookAndFeel",
                gtkLafClassName = "org.gtk.GTKLookAndFeel"
            )).toEqual("org.gtk.GTKLookAndFeel")
        val macDarkPlist = com.nexustools.knode.codecs.BinaryPlist.encode(mapOf("AppleInterfaceStyle" to "Dark"))
        val macLightPlist = com.nexustools.knode.codecs.BinaryPlist.encode(mapOf("AppleLanguages" to listOf("en")))
        expect(SwingApplicationImpl.parseMacOsGlobalPreferencesPlist(macDarkPlist)).toEqual(ThemeMode.DARK)
        expect(SwingApplicationImpl.parseMacOsGlobalPreferencesPlist(macLightPlist)).toEqual(ThemeMode.LIGHT)
        expect(SwingApplicationImpl.parseGtkSettingsIni("[Settings]\ngtk-application-prefer-dark-theme=1\n")).toEqual(ThemeMode.DARK)
        expect(SwingApplicationImpl.parseGtkSettingsIni("[Settings]\ngtk-application-prefer-dark-theme=false\n")).toEqual(ThemeMode.LIGHT)
        expect(SwingApplicationImpl.parseKdeGlobalsTheme("[General]\nColorScheme=BreezeDark\n")).toEqual(ThemeMode.DARK)

        val pristineButtonBg = UIManager.getLookAndFeelDefaults()["Button.background"] ?: UIManager.get("Button.background")
        SwingApplicationImpl.applySwingThemeDefaults(isDark = true)
        val darkButtonBg = UIManager.get("Button.background")
        val darkPanelBg = UIManager.getColor("Panel.background")
        expect(darkButtonBg).toEqual(pristineButtonBg)
        expect(darkPanelBg.red < 80 && darkPanelBg.green < 80 && darkPanelBg.blue < 80).toBe(true)

        SwingApplicationImpl.applySwingThemeDefaults(isDark = false)
        expect(UIManager.get("Button.background")).toEqual(pristineButtonBg)
        val lightLabelFg = UIManager.getColor("Label.foreground")
        expect(lightLabelFg.red < 80).toBe(true)

    }


    it("flexboxAbsoluteAndSingleAxisZeroCollapsePreventionWorkCorrectly") {

        val row = SwingContainerImpl("container").apply {
            applyComponentBootstrap(ComponentBootstrap().apply {
                display = DisplayMode.FLEX
                flexDirection = FlexDirection.ROW
                alignItems = AlignItems.CENTER
            })
            applyComponentStyle(ComponentStyle().apply {
                padding = CssEdgeLengths.px(8f)
            })
            setAttribute("gapPx", "10")
        }

        val leftBtn = SwingButtonImpl().apply {
            setText("Left")
            applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(100) // single-axis fixed width, auto height -> must NOT collapse height to 0
            })
        }
        val spacer = SwingContainerImpl("spacer").apply {
            setAttribute("spacerFill", "true")
            setAttribute("spacerWeight", "1")
        }
        val rightLbl = SwingTextImpl("span", "").apply {
            setText("Right")
            applyComponentStyle(ComponentStyle().apply {
                height = CssLength.px(34) // single-axis fixed height, auto width -> must NOT collapse width to 0
            })
        }

        row.addChildNative(leftBtn, -1)
        row.addChildNative(spacer, -1)
        row.addChildNative(rightLbl, -1)

        row.nativeWidget.setBounds(0, 0, 420, 100)
        SwingFlexLayoutManager.layoutTreeNow(row.nativeWidget)

        expect(row.nativeWidget.isOpaque).toBe(false)
        expect(leftBtn.nativeWidget.width).toEqual(100)
        expect(leftBtn.nativeWidget.height > 0).toBe(true)
        expect(rightLbl.nativeWidget.height).toEqual(34)
        expect(rightLbl.nativeWidget.width > 0).toBe(true)
        expect(leftBtn.nativeWidget.x).toEqual(8)
        expect(spacer.nativeWidget.width > 100).toBe(true)
        expect(rightLbl.nativeWidget.x).toEqual(420 - 8 - rightLbl.nativeWidget.width)

        // Absolute positioning & z-index ordering
        val relHost = SwingContainerImpl("mdi-desktop-surface", "genericui:mdidesktop").apply {
            applyComponentStyle(ComponentStyle().apply { position = CssPosition.RELATIVE })
        }
        val lowerBox = SwingContainerImpl("mdi-window", "genericui:mdiwindow").apply {
            applyComponentStyle(
                ComponentStyle().apply {
                    position = CssPosition.ABSOLUTE
                    left = CssLength.px(20)
                    top = CssLength.px(24)
                    width = CssLength.px(180)
                    height = CssLength.px(120)
                    zIndex = 10
                }
            )
        }
        val upperBox = SwingContainerImpl("mdi-window", "genericui:mdiwindow").apply {
            applyComponentStyle(
                ComponentStyle().apply {
                    position = CssPosition.ABSOLUTE
                    left = CssLength.px(60)
                    top = CssLength.px(50)
                    width = CssLength.px(200)
                    height = CssLength.px(140)
                    zIndex = 20
                }
            )
        }
        relHost.addChildNative(lowerBox, -1)
        relHost.addChildNative(upperBox, -1)
        relHost.nativeWidget.setBounds(0, 0, 500, 320)
        SwingFlexLayoutManager.layoutTreeNow(relHost.nativeWidget)

        expect(lowerBox.nativeWidget.bounds).toEqual(Rectangle(20, 24, 180, 120))
        expect(upperBox.nativeWidget.bounds).toEqual(Rectangle(60, 50, 200, 140))
        expect(relHost.nativeWidget.getComponent(0) === upperBox.nativeWidget).toBe(true)

    }


    it("layeredContainerStacksFillAndFloatingLayersOverFullBoundsInZOrder") {

        val factory = SwingNativeFactory()
        val layered = SwingContainerImpl("gui-layered-container", "genericui:layered-container")

        val baseCanvas = SwingContainerImpl("canvas-layer").apply {
            setAttribute("layerSizingMode", "FILL")
            setAttribute("layerZIndex", "0")
        }
        val hud = SwingContainerImpl("hud-layer").apply {
            addClass("gui-layer-float")
            setAttribute("layerSizingMode", "FLOAT")
            setAttribute("layerAlignment", "BOTTOM_END")
            setAttribute("layerOffsetXPx", "-14")
            setAttribute("layerOffsetYPx", "-10")
            setAttribute("layerZIndex", "5")
            applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(120)
                height = CssLength.px(36)
            })
        }
        layered.addChildNative(hud, -1)
        layered.addChildNative(baseCanvas, -1)

        layered.nativeWidget.setBounds(0, 0, 480, 300)
        SwingFlexLayoutManager.layoutTreeNow(layered.nativeWidget)

        expect(baseCanvas.nativeWidget.bounds).toEqual(Rectangle(0, 0, 480, 300))
        expect(hud.nativeWidget.bounds).toEqual(Rectangle(480 - 120 - 14, 300 - 36 - 10, 120, 36))
        expect(layered.nativeWidget.getComponent(0) === hud.nativeWidget).toBe(true)

        val prevFactory = GenericUI.activeFactory
        GenericUI.initialize(factory)
        val testWindow = com.nexustools.genericui.component.shell.Window("LayeredContainerTest").apply {
            setWindowSize(com.nexustools.genericui.geometry.Size(400, 240))
        }
        var winImplRef: SwingWindowImpl? = null
        try {
            val componentLayered = LayeredContainer()
            componentLayered.style.width = CssLength.px(400)
            componentLayered.style.height = CssLength.px(240)
            val card = Card("Summary Card")
            componentLayered.addChild(card)
            testWindow.setContent(componentLayered)
            testWindow.show(factory)
            val winImpl = testWindow.ensureNativeImpl() as SwingWindowImpl
            winImplRef = winImpl
            val layeredComp = componentLayered.ensureNativeImpl() as SwingContainerImpl
            val cardComp = card.ensureNativeImpl() as SwingContainerImpl
            expect(layeredComp).toBeNotNull(); if (layeredComp == null) throw AssertionError("Expected layeredComp to be non-null")
            expect(cardComp).toBeNotNull(); if (cardComp == null) throw AssertionError("Expected cardComp to be non-null")
            expect(layeredComp.nativeWidget.width).toEqual(400)
            expect(layeredComp.nativeWidget.height).toEqual(240)
            expect(cardComp.nativeWidget.width).toEqual(400)
            expect(cardComp.nativeWidget.height).toEqual(240)

            val offscreen = BufferedImage(400, 240, BufferedImage.TYPE_INT_ARGB)
            val g2 = offscreen.createGraphics()
            try {
                g2.color = Color.MAGENTA
                g2.fillRect(0, 0, 400, 240)
                winImpl.nativeWidget.paint(g2)
            } finally {
                g2.dispose()
            }
            val uniqueColors = HashSet<Int>()
            for (y in 0 until 240 step 2) {
                for (x in 0 until 400 step 2) {
                    uniqueColors.add(offscreen.getRGB(x, y))
                }
            }
            expect(uniqueColors.size > 1).toBe(true)
        } finally {
            testWindow.close()
            testWindow.dispose()
            expect(winImplRef?.jFrame?.isDisplayable == true).toBe(false)
            GenericUI.activeFactory = prevFactory
        }

    }


    it("tableWrapsJTableInsideJScrollPaneWithHeaderAndColumnWeights") {

        val tableImpl = SwingTableImpl()
        tableImpl.setHeaders(listOf("ID", "Description", "Status"))
        tableImpl.setRows(
            listOf(
                listOf("1", "Render Pipeline", "OK"),
                listOf("2", "System Theme", "OK")
            )
        )
        tableImpl.setColumnWeights(floatArrayOf(1f, 4f, 2f))
        tableImpl.setStriped(true)
        tableImpl.setHoverable(true)

        expect(tableImpl.nativeWidget is JScrollPane).toBe(true)
        expect(tableImpl.nativeWidget.viewport.view === tableImpl.table).toBe(true)
        expect(tableImpl.table.tableHeader).toBeNotNull()

        tableImpl.nativeWidget.setBounds(0, 0, 490, 220)
        SwingFlexLayoutManager.layoutTreeNow(tableImpl.nativeWidget)
        val w0 = tableImpl.table.columnModel.getColumn(0).preferredWidth
        val w1 = tableImpl.table.columnModel.getColumn(1).preferredWidth
        expect(w1 > w0).toBe(true)

    }


    it("headlessWindowLayoutPassScrollDialogDockAndOffscreenCaptureRenderNonZeroWidgets") {

        val win = SwingWindowImpl()
        try {
            win.setWindowSize(Size(520, 380))

            val rootVStack = SwingContainerImpl("vstack").apply {
                applyComponentBootstrap(ComponentBootstrap().apply {
                    display = DisplayMode.FLEX
                    flexDirection = FlexDirection.COLUMN
                })
                applyComponentStyle(ComponentStyle().apply {
                    padding = CssEdgeLengths.px(16f)
                })
                setAttribute("gapPx", "10")
            }
            val heading = SwingTextImpl("h2", "h2").apply {
                setText("Section Overview")
            }
            val bodyParagraph = SwingTextImpl("p", "").apply {
                setText("This is a very long multi-line descriptive paragraph that should wrap cleanly inside the card width without clipping when laid out in headless mode.")
            }
            val badge = SwingTextImpl("span", "badge rounded-pill").apply {
                applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
                setText("NEW")
            }
            val card = SwingContainerImpl("card", "genericui:card").apply {
                addChildNative(heading, -1)
                addChildNative(bodyParagraph, -1)
                addChildNative(badge, -1)
            }
            val alert = SwingContainerImpl("alert", "genericui:alert").apply {
                applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.WARNING })
                addChildNative(SwingTextImpl("p", "").apply { setText("Attention required") }, -1)
            }
            val markdown = SwingMarkdownViewImpl().apply {
                setMarkdown("# Notes\n\n- First **bold** item\n- Second `inline` item")
            }

            rootVStack.addChildNative(card, -1)
            rootVStack.addChildNative(alert, -1)
            rootVStack.addChildNative(markdown, -1)

            win.addChildNative(rootVStack, -1)
            win.showWindow()

            expect(rootVStack.nativeWidget.width).toEqual(520)
            expect(rootVStack.nativeWidget.height).toEqual(380)
            expect(card.nativeWidget.width > 400 && card.nativeWidget.height > 60).toBe(true)
            expect(alert.nativeWidget.height >= 30).toBe(true)
            expect(heading.nativeWidget.font.size2D > bodyParagraph.nativeWidget.font.size2D).toBe(true)
            val singleLineParagraphH = SwingTextImpl("p", "").apply { setText("Short") }
                .measureWrappedSize(card.nativeWidget.width.coerceAtLeast(120)).height.coerceAtLeast(14)
            expect(bodyParagraph.nativeWidget.height >= singleLineParagraphH * 2).toBe(true)
            val markdownHtml = markdown.nativeWidget.getClientProperty("renderedHtml") as? String ?: markdown.nativeWidget.text
            expect(markdownHtml.contains("<h1>Notes</h1>") && markdownHtml.contains("<b>bold</b>")).toBe(true)

            val offscreen = BufferedImage(520, 380, BufferedImage.TYPE_INT_ARGB)
            val g2 = offscreen.createGraphics()
            try {
                win.nativeWidget.paint(g2)
            } finally {
                g2.dispose()
            }
            val bgRgb = offscreen.getRGB(4, 4)
            val alertRgb = offscreen.getRGB(alert.nativeWidget.x + 12, alert.nativeWidget.y + 12)
            expect(bgRgb != alertRgb).toBe(true)
        } finally {
            win.closeWindow()
            win.dispose()
        }

        // Verify DockWorkspace proportional split & non-collapsed area
        val ws = SwingDockWorkspaceImpl()
        val area = SwingDockAreaImpl().apply { setPosition(DockPosition.LEFT) }
        val center = SwingContainerImpl("center")
        ws.attachDockAreaNative(DockPosition.LEFT, area)
        ws.setCentralDocumentNative(center)
        ws.nativeWidget.setBounds(0, 0, 800, 500)
        SwingFlexLayoutManager.layoutTreeNow(ws.nativeWidget)
        val split = ws.nativeWidget.getComponent(0) as JSplitPane
        expect(split.dividerLocation > 80).toBe(true)

        // Verify DialogWindow supports multiple stacked children cleanly
        val dlg = SwingDialogWindowImpl()
        try {
            val firstLine = SwingTextImpl("p", "").apply { setText("First line") }
            val secondLine = SwingTextImpl("p", "").apply { setText("Second line") }
            dlg.addChildNative(firstLine, -1)
            dlg.addChildNative(secondLine, -1)
            dlg.setBounds(100, 100, 400, 260)
            expect(secondLine.nativeWidget.y > firstLine.nativeWidget.y).toBe(true)
        } finally {
            dlg.dispose()
        }

    }


    it("consumedMouseEventsDoNotTriggerNativeClickAndOverlayHostRootDescendsToTitleBar") {

        val btn = SwingButtonImpl()
        var clicks = 0
        btn.setOnClick { clicks++ }
        val now = System.currentTimeMillis()
        val consumedEvent = MouseEvent(btn.nativeWidget, MouseEvent.MOUSE_CLICKED, now, 0, 10, 10, 1, false, MouseEvent.BUTTON1).apply {
            consume()
        }
        btn.nativeWidget.dispatchEvent(consumedEvent)
        expect(clicks).toEqual(0)

        val unconsumedEvent = MouseEvent(btn.nativeWidget, MouseEvent.MOUSE_CLICKED, now + 5, 0, 10, 10, 1, false, MouseEvent.BUTTON1)
        btn.nativeWidget.dispatchEvent(unconsumedEvent)
        expect(clicks).toEqual(1)

        val win = SwingWindowImpl()
        try {
            val overlayHost = SwingContainerImpl("gui-layered-container", "genericui:layered-container").apply {
                setAttribute("data-stacking-mode", "layered")
                setAttribute("data-surface-theme", "auto")
            }
            val overlay = SwingContainerImpl("gui-layered-layer").apply {
                setAttribute("data-layer-sizing-mode", "FILL")
                setAttribute("layerSizingMode", "FILL")
            }
            val titleBar = SwingStyledContainerImpl("custom-titlebar", "div").apply {
                setAttribute("data-window-chrome-role", com.nexustools.genericui.window.WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-surface-theme", "dark")
                setAttribute("id", "custom-titlebar")
            }
            val closeBtn = SwingButtonImpl().apply {
                setAttribute("data-window-chrome-role", com.nexustools.genericui.window.WindowChromeRole.CLOSE_BUTTON.attributeValue)
                setAttribute("id", "titlebar-close")
            }
            titleBar.addChildNative(closeBtn, -1)
            overlay.addChildNative(titleBar, -1)
            overlayHost.addChildNative(overlay, -1)
            win.addChildNative(overlayHost, -1)

            val discovered = win.findOverlayTitleBars()
            expect(discovered.size).toEqual(1)
            expect(discovered.first() === titleBar.nativeWidget).toBe(true)
            expect(SwingSurfacePaintUtil.isDarkThemeForComponent(titleBar.nativeWidget)).toBe(true)
            expect(titleBar.nativeWidget.getClientProperty("data-surface-theme")).toEqual("dark")
            expect(closeBtn.nativeWidget.getClientProperty("data-window-chrome-role"))
                .toEqual(com.nexustools.genericui.window.WindowChromeRole.CLOSE_BUTTON.attributeValue)
            expect(closeBtn.nativeWidget.getClientProperty("id")).toEqual("titlebar-close")
        } finally {
            win.closeWindow()
            win.dispose()
        }

    }
}
