package com.nexustools.genericui.swing

import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import javax.swing.JEditorPane
import javax.swing.JLabel
import javax.swing.JScrollPane

@JestSuite
val swingWidgetsImagePaintAndLayoutDeepCoverageSuite: JestSuiteNode = jestSuite("SwingWidgetsImagePaintAndLayoutDeepCoverageTest") {

    it("swingImageImplExercisesMemoryBuffersObjectFitsTintingPlaceholdersAndPainting") {
        val img = SwingImageImpl()
        val buf = ImageBuffer(8, 8, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                buf.setPixel(x, y, RgbaColor(40, 120, 220, 255))
            }
        }
        ImageLoader.registerMemoryBuffer("memory://deep-img-8x8", buf)
        ImageLoader.registerMemoryBuffer("memory://deep-placeholder-8x8", buf)

        var loadedCalls = 0
        var errorCalls = 0
        img.setOnLoad { loadedCalls++ }
        img.setOnError { errorCalls++ }
        img.setPlaceholderUrl("memory://deep-placeholder-8x8")
        expect(img.getPlaceholderUrl()).toEqual("memory://deep-placeholder-8x8")
        img.setAntialiasing(false)
        expect(img.isAntialiasing()).toBe(false)
        img.setAntialiasing(true)
        img.setFallbackText("No Image")

        img.setSourceUrl("memory://deep-img-8x8")
        expect(img.isLoading()).toBe(false)
        expect(loadedCalls >= 1).toBe(true)

        img.setTintColor(RgbaColor(255, 60, 60, 255))
        expect(img.getTintColor()).toEqual(RgbaColor(255, 60, 60, 255))
        img.setTintMode(ImageTintMode.SRC_IN)
        expect(img.getTintMode()).toEqual(ImageTintMode.SRC_IN)
        val blur = CssFilter.blur(CssLength.px(2f))
        img.setCssFilter(blur)
        expect(img.getCssFilter()).toEqual(blur)

        img.nativeWidget.setBounds(0, 0, 48, 32)
        val canvas = BufferedImage(48, 32, BufferedImage.TYPE_INT_ARGB)
        for (fit in ObjectFit.entries) {
            img.setObjectFit(fit)
            expect(img.getObjectFit()).toEqual(fit)
            val g = canvas.createGraphics()
            try {
                img.nativeWidget.paint(g)
            } finally {
                g.dispose()
            }
        }

        img.setImageBuffer(null)
        expect(img.getSourceUrl()).toBeNull()
        img.setSourceUrl("   ")
        expect(img.nativeWidget.text).toEqual("No Image")

        img.setPlaceholderUrl("res://drawable/loading")
        img.setSourceUrl("invalid-scheme://does-not-exist")
        img.dispose()
    }

    it("swingBaseNativeImplStyledContainerComponentButtonAndTextInputCoverEventsStylesAndPaint") {
        val root = SwingContainerImpl()
        root.nativeWidget.setBounds(0, 0, 240, 180)
        val bgChild = SwingStyledContainerImpl("card", "div").apply {
            setStyledVisuals(
                StyledVisualSpec(
                    backgroundGradient = LinearGradient(90f, RgbaColor(20, 40, 80, 255), RgbaColor(60, 120, 200, 255)),
                    borderRadiusPx = 10f
                )
            )
            nativeWidget.setBounds(0, 0, 240, 180)
        }
        val blurOverlay = SwingStyledContainerImpl("overlay", "div").apply {
            setAttribute("backdropBlurPx", "6")
            setAttribute("layerZIndex", "5")
            setStyledVisuals(
                StyledVisualSpec(
                    backgroundColor = RgbaColor(255, 255, 255, 90),
                    borderColor = RgbaColor(200, 200, 220, 180),
                    borderWidthPx = 1f,
                    borderStyle = CssBorderStyle.SOLID,
                    borderRadiusPx = 12f,
                    backdropBlurPx = 6f,
                    opacity = 0.85f
                )
            )
            applyComponentStyle(ComponentStyle().apply {
                transform = CssTransform(listOf(CssTransformOp.Scale(1.02f, 1.02f)))
                cursor = CssCursor.POINTER
                visibility = CssVisibility.VISIBLE
                padding = CssEdgeLengths.px(6)
                margin = CssEdgeLengths.px(4)
            })
            nativeWidget.setBounds(20, 20, 160, 100)
        }
        val innerLabel = SwingTextImpl().apply {
            setText("Blurred Backdrop Label")
            setMaxLines(1)
            expect(getMaxLines()).toEqual(1)
            nativeWidget.setBounds(8, 8, 120, 24)
        }
        blurOverlay.addChildNative(innerLabel, -1)
        root.addChildNative(bgChild, -1)
        root.addChildNative(blurOverlay, -1)

        // Paint whole hierarchy onto BufferedImage to exercise SwingHardwareBackdropBlurRenderer + SwingSurfacePaintUtil
        val offscreen = BufferedImage(240, 180, BufferedImage.TYPE_INT_ARGB)
        val g = offscreen.createGraphics()
        try {
            root.nativeWidget.paint(g)
        } finally {
            g.dispose()
        }

        // Static SwingStyledContainerImpl backdrop & paint helpers
        expect(
            SwingStyledContainerImpl.applyBackdropToBufferedImage(
                backing = offscreen,
                x = 20,
                y = 20,
                width = 100,
                height = 60,
                spec = StyledVisualSpec(backdropBlurPx = 4f, borderRadiusPx = 8f)
            )
        ).toBe(true)
        val g2 = offscreen.createGraphics()
        try {
            SwingStyledContainerImpl.paintStyledSurface(
                g = g2,
                width = 80,
                height = 40,
                spec = StyledVisualSpec(backgroundColor = RgbaColor(30, 40, 50, 200), borderRadiusPx = 6f),
                isFocused = true,
                componentOpacity = 0.9f
            )
        } finally {
            g2.dispose()
        }

        // SwingStyledComponentImpl & SwingStyledButtonImpl & SwingStyledTextInputImpl
        val styledComp = SwingStyledComponentImpl().apply {
            setStyledVisuals(StyledVisualSpec(backgroundColor = RgbaColor(10, 20, 30, 255), widthPx = 100, heightPx = 30))
            setHoverVisuals(StyledVisualSpec(backgroundColor = RgbaColor(20, 30, 40, 255)))
            setFocusVisuals(StyledVisualSpec(focusRingColor = RgbaColor.BLUE, focusRingWidthPx = 2f))
            setActiveVisuals(StyledVisualSpec(opacity = 0.8f))
            setDisabledVisuals(StyledVisualSpec(opacity = 0.4f))
            setHoveredState(true)
            setFocusedState(true)
            setActivePressedState(true)
            setEnabled(false)
            setEnabled(true)
            applyComputedStyle(ComputedStyle(opacity = 0.9f, borderRadius = CssCornerRadii.px(6f)))
            applyComponentStyle(ComponentStyle().apply { width = CssLength.px(100) })
            applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
        }
        styledComp.nativeWidget.setBounds(0, 0, 100, 30)
        val gComp = offscreen.createGraphics()
        try {
            styledComp.nativeWidget.paint(gComp)
        } finally {
            gComp.dispose()
        }

        val styledBtn = SwingStyledButtonImpl().apply {
            setText("\uD83D\uDD12")
            setBaseVisuals(StyledVisualSpec(backgroundColor = RgbaColor(20, 30, 40, 255), widthPx = 40, heightPx = 32))
            setHoverVisuals(StyledVisualSpec(opacity = 0.9f))
            setFocusVisuals(StyledVisualSpec(focusRingWidthPx = 2f))
            setActiveVisuals(StyledVisualSpec(opacity = 0.7f))
            setDisabledVisuals(StyledVisualSpec(opacity = 0.4f))
            setHoveredState(true)
            setFocusedState(true)
            setActivePressedState(true)
        }
        styledBtn.nativeWidget.setBounds(0, 0, 40, 32)
        val gBtn = offscreen.createGraphics()
        try {
            styledBtn.nativeWidget.paint(gBtn)
            styledBtn.setText("\u2304")
            styledBtn.nativeWidget.paint(gBtn)
        } finally {
            gBtn.dispose()
        }

        val styledInput = SwingStyledTextInputImpl(initialMultiline = false).apply {
            setLabel("Username")
            expect(getLabel()).toEqual("Username")
            setPlaceholder("Enter name")
            expect(getPlaceholder()).toEqual("Enter name")
            setValue("alice")
            expect(getValue()).toEqual("alice")
            setReadOnly(true)
            setPasswordMode(true)
            setMultiline(true)
            setBaseVisuals(StyledVisualSpec(backgroundColor = RgbaColor.WHITE, textColor = RgbaColor.BLACK, widthPx = 180, heightPx = 60))
            setHoverVisuals(StyledVisualSpec(borderWidthPx = 2f))
            setFocusVisuals(StyledVisualSpec(focusRingColor = RgbaColor.BLUE, focusRingWidthPx = 2f))
            setActiveVisuals(StyledVisualSpec(opacity = 0.95f))
            setDisabledVisuals(StyledVisualSpec(opacity = 0.5f))
            setHoveredState(true)
            setFocusedState(true)
            setActivePressedState(true)
            setEnabled(false)
            setEnabled(true)
            applyComputedStyle(ComputedStyle(opacity = 0.9f))
            applyComponentStyle(ComponentStyle().apply { width = CssLength.px(180) })
            applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.INFO })
        }
        expect(styledInput.getStyledVisuals().widthPx).toEqual(180)

        // SwingBaseNativeImpl pointer/key events, hitTestContains, cursor mapping, focusable subtree
        var clicks = 0
        var dblClicks = 0
        var ptrDowns = 0
        var ptrMoves = 0
        var ptrUps = 0
        var ptrEnters = 0
        var ptrExits = 0
        var wheels = 0
        var keysDown = 0
        var keysUp = 0
        var ctxMenus = 0
        val eventComp = SwingStyledComponentImpl().apply {
            nativeWidget.setBounds(0, 0, 100, 100)
            setTooltipText("Tip")
            expect(getTooltipText()).toEqual("Tip")
            setOnClick { clicks++ }
            setOnDoubleClick { dblClicks++ }
            setOnContextMenu { ctxMenus++ }
            setOnPointerDown { ptrDowns++ }
            setOnPointerMove { ptrMoves++ }
            setOnPointerUp { ptrUps++ }
            setOnPointerEnter { ptrEnters++ }
            setOnPointerLeave { ptrExits++ }
            setOnWheel { wheels++ }
            setOnKeyDown { keysDown++ }
            setOnKeyUp { keysUp++ }
            setPreferredSizeInternal(Size(120, 0))
            setPreferredSizeInternal(null)
            configureNativeTransitions(emptyList())
            expect(supportsNativeTransitions()).toBe(false)
            expect(runNativeTransition("opacity", "0", "1", com.nexustools.genericui.style.transition.CssTransitionSpec.parseList("opacity 100ms").first()) {}).toBe(false)
        }
        com.nexustools.genericui.event.PopupMouseCaptureManager.clear()
        val w = eventComp.nativeWidget
        w.dispatchEvent(MouseEvent(w, MouseEvent.MOUSE_ENTERED, 1L, 0, 10, 10, 0, false))
        w.dispatchEvent(MouseEvent(w, MouseEvent.MOUSE_PRESSED, 2L, 0, 10, 10, 1, false, MouseEvent.BUTTON1))
        w.dispatchEvent(MouseEvent(w, MouseEvent.MOUSE_DRAGGED, 3L, 0, 12, 12, 0, false))
        w.dispatchEvent(MouseEvent(w, MouseEvent.MOUSE_MOVED, 4L, 0, 12, 12, 0, false))
        w.dispatchEvent(MouseEvent(w, MouseEvent.MOUSE_RELEASED, 5L, 0, 12, 12, 1, false, MouseEvent.BUTTON1))
        w.dispatchEvent(MouseEvent(w, MouseEvent.MOUSE_CLICKED, 6L, 0, 12, 12, 1, false, MouseEvent.BUTTON1))
        w.dispatchEvent(MouseEvent(w, MouseEvent.MOUSE_CLICKED, 7L, 0, 12, 12, 2, false, MouseEvent.BUTTON1))
        w.dispatchEvent(MouseEvent(w, MouseEvent.MOUSE_EXITED, 8L, 0, 12, 12, 0, false))
        val wheelEv = MouseWheelEvent(w, MouseEvent.MOUSE_WHEEL, 9L, 0, 10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 1)
        w.dispatchEvent(wheelEv)
        val kp = KeyEvent(w, KeyEvent.KEY_PRESSED, 10L, 0, KeyEvent.VK_A, 'a')
        val kr = KeyEvent(w, KeyEvent.KEY_RELEASED, 11L, 0, KeyEvent.VK_A, 'a')
        w.keyListeners.forEach {
            it.keyPressed(kp)
            it.keyReleased(kr)
        }
        expect(eventComp.performContextMenu(5f, 5f)).toBe(true)
        expect(clicks >= 1).toBe(true)
        expect(dblClicks >= 1).toBe(true)
        expect(ptrDowns >= 1).toBe(true)
        expect(ptrUps >= 1).toBe(true)
        expect(wheels >= 1).toBe(true)
        expect(keysDown >= 1).toBe(true)
        expect(keysUp >= 1).toBe(true)
        expect(ctxMenus >= 1).toBe(true)

        eventComp.applyComponentStyle(ComponentStyle().apply { pointerEvents = CssPointerEvents.NONE })
        expect(eventComp.isPointerEventsDisabledForHitTest()).toBe(true)
        expect(eventComp.hitTestContains(w, 10, 10, true)).toBe(false)
        for (c in listOf(
            CssCursor.NONE, CssCursor.TEXT, CssCursor.CROSSHAIR, CssCursor.MOVE,
            CssCursor.WAIT, CssCursor.N_RESIZE, CssCursor.S_RESIZE, CssCursor.E_RESIZE,
            CssCursor.W_RESIZE, CssCursor.NE_RESIZE, CssCursor.NW_RESIZE, CssCursor.SE_RESIZE, CssCursor.SW_RESIZE
        )) {
            eventComp.setCustomCursorInternal(c)
        }
        eventComp.setFocusable(false)
        eventComp.setFocusable(true)

        root.dispose()
        styledComp.dispose()
        styledBtn.dispose()
        styledInput.dispose()
        eventComp.dispose()
        com.nexustools.genericui.event.PopupMouseCaptureManager.clear()
    }

    it("swingControlsNavigationMarkdownTableTreeScrollAndIntrinsicMeasurerCoverRemainingPaths") {
        // SwingDropdownImpl
        val dropdown = SwingDropdownImpl().apply {
            setLabel("Actions")
            setItems(listOf("new" to "New", "open" to "Open"))
        }
        var selectedDrop = ""
        var primaryActionCount = 0
        dropdown.setOnItemSelected { selectedDrop = it }
        dropdown.setOnPrimaryAction { primaryActionCount++ }
        dropdown.setFocusedState(true)
        expect(dropdown.isFocusedState()).toBe(true)
        dropdown.setFocusedState(false)
        dropdown.nativeWidget.doClick()
        expect(primaryActionCount).toEqual(1)
        expect(dropdown.renderOffscreenButtonSprite(100, 32, true).width).toEqual(100)

        // SwingSelectImpl
        val select = SwingSelectImpl().apply {
            setOptions(listOf("en" to "English", "es" to "Spanish"))
            setSelectedValue("es")
        }
        expect(select.getSelectedValue()).toEqual("es")
        select.setOnSelectionChanged {}
        select.setFocusedState(true)
        select.setFocusedState(false)
        val renderedCell = select.nativeWidget.renderer.getListCellRendererComponent(javax.swing.JList<String>(), "English", 0, false, false)
        expect(renderedCell).toBeNotNull()

        // SwingNavbarImpl & SwingBottomNavigationBarImpl
        val navbar = SwingNavbarImpl().apply {
            setBrandTitle("Studio")
            setBrandIcon("🎨")
            setShowBrand(true)
            addChildNative(SwingButtonImpl().apply { setText("Help") }, 0)
        }
        expect(navbar.getBrandTitle()).toEqual("Studio")
        expect(navbar.getBrandIcon()).toEqual("🎨")
        expect(navbar.getShowBrand()).toBe(true)
        expect(navbar.isBrandVisible()).toBe(true)
        navbar.clearChildrenNative()

        val bottomNav = SwingBottomNavigationBarImpl().apply {
            setItems(listOf(Triple("home", "Home", "🏠"), Triple("files", "Files", null)))
        }
        var navPicked = ""
        bottomNav.setOnItemSelected { navPicked = it }
        bottomNav.buttonForItem("files")?.doClick()
        expect(navPicked).toEqual("files")
        expect(bottomNav.getSelectedItemId()).toEqual("files")

        // SwingCheckboxImpl, SwingRangeSliderImpl, SwingProgressBarImpl, SwingSpinnerImpl
        val check = SwingCheckboxImpl(switchStyle = true).apply {
            setLabel("Enable Sync")
            setOnCheckedChanged {}
            setChecked(true)
            setFocusedState(true)
            setFocusedState(false)
        }
        expect(check.getLabel()).toEqual("Enable Sync")
        expect(check.isChecked()).toBe(true)

        val slider = SwingRangeSliderImpl().apply {
            setRange(0.0, 1.0, 0.05)
            setOnValueChanged {}
            setValue(0.5)
            setFocusedState(true)
            setFocusedState(false)
        }
        expect(slider.getValue()).toEqual(0.5)

        val progress = SwingProgressBarImpl().apply {
            setProgress(0.6f)
            setIndeterminate(true)
            setBusy(true)
            setLabel("60%")
        }
        expect(progress.getProgress()).toEqual(0.6f)
        expect(progress.isIndeterminate()).toBe(true)
        expect(progress.isBusy()).toBe(true)

        val spinner = SwingSpinnerImpl().apply {
            setGrowStyle(true)
            setLabel("Working")
        }

        // SwingMarkdownViewImpl
        val md = SwingMarkdownViewImpl().apply {
            setMarkdown("# Heading\n\n- **Bold** *Italic* ~~Strike~~ `code` [link](https://x.test)\n\n1. First\n> Quote\n---\n```\ncode()\n```")
        }
        expect(md.getMarkdown().contains("# Heading")).toBe(true)
        val html = SwingMarkdownViewImpl.markdownToHtml(md.getMarkdown())
        expect("<h1>" in html && "<b>Bold</b>" in html && "<code>code</code>" in html && "<pre><code>code()\n</code></pre>" in html).toBe(true)

        // SwingTableImpl
        val table = SwingTableImpl().apply {
            setHeaders(listOf("Name", "Value"))
            setRows(listOf(listOf("A", "1"), listOf("B", "2")))
            setStriped(true)
            setHoverable(true)
            setColumnWeights(floatArrayOf(2f, 1f))
        }
        expect(table.getColumnWeights().toList()).toEqual(listOf(2f, 1f))
        expect(table.measurePreferredTableSize(240, 200).width >= 160).toBe(true)

        // SwingTreeViewImpl
        val childNode = TreeNode(id = "c1", data = "Child", label = "Child")
        val rootNode = TreeNode(id = "r1", data = "Root", label = "Root", children = mutableListOf(childNode), isExpanded = true)
        val tree = SwingTreeViewImpl().apply {
            setRootNodes(listOf(rootNode))
            setEstimatedRowHeight(24f, overscanRows = 2)
            updateViewportMetrics(0f, 120f, 0, 1, 0f, 0f, 48f)
            setOnNodeSelected {}
            setOnNodeDoubleClicked {}
            setOnNodeContextMenu { _, _, _ -> }
            setOnViewportScrollChanged { _, _ -> }
            setSelectedNodeId("c1")
            setSelectedNodeId(null)
        }

        // SwingScrollViewImpl & SwingFlexLayoutManager & SwingIntrinsicSizeMeasurer
        val scroll = SwingScrollViewImpl().apply {
            nativeWidget.setBounds(0, 0, 220, 140)
            overflowScrollSupport.syncOverflowPolicy(OverflowBehavior.SCROLL, OverflowBehavior.AUTO)
            addChildNative(SwingTextImpl().apply { setText("Scrollable content that wraps across multiple lines cleanly") }, -1)
        }
        expect(scroll.measurePreferredScrollSize(220, 140).width >= 1).toBe(true)
        scroll.scrollTo(0, 20)
        scroll.scrollToBottom()

        // SwingIntrinsicSizeMeasurer direct coverage for JLabel, JEditorPane, JScrollPane, countWrappedLines
        val lbl = JLabel("Long label text wrapping across multiple lines\nSecond line")
        expect(SwingIntrinsicSizeMeasurer.measureIntrinsicSize(lbl, 80, 200).height > 0).toBe(true)
        expect(SwingIntrinsicSizeMeasurer.measureIntrinsicSize(JEditorPane("text/plain", "hello"), 100, 100).height >= 20).toBe(true)
        expect(SwingIntrinsicSizeMeasurer.measureIntrinsicSize(JScrollPane(JLabel("view")), 100, 100).width >= 1).toBe(true)
        expect(SwingIntrinsicSizeMeasurer.countWrappedLines("alpha beta gamma delta", null, 50)).toEqual(1)
        val fm = lbl.getFontMetrics(lbl.font)
        expect(SwingIntrinsicSizeMeasurer.countWrappedLines("supercalifragilisticexpialidocious word\n", fm, 40) >= 2).toBe(true)

        dropdown.dispose()
        select.dispose()
        navbar.dispose()
        bottomNav.dispose()
        check.dispose()
        slider.dispose()
        progress.dispose()
        spinner.dispose()
        md.dispose()
        table.dispose()
        tree.dispose()
        scroll.dispose()
    }
}
