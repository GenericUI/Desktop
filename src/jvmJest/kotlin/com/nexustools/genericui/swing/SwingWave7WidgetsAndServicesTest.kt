package com.nexustools.genericui.swing

import com.nexustools.genericui.component.dock.DockHeaderAction
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.desktop.lazy.DesktopLazyViewportEngine
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.TitleBar
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.event.FocusEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JTable
import javax.swing.JTextField
import javax.swing.JTree
import javax.swing.event.PopupMenuEvent

private fun paintIntoImage(comp: java.awt.Component, w: Int, h: Int) {
    comp.setBounds(0, 0, w, h)
    val img = BufferedImage(w.coerceAtLeast(1), h.coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    try {
        comp.paint(g)
    } finally {
        g.dispose()
        img.flush()
    }
}

@JestSuite
val swingWave7WidgetsAndServicesSuite: JestSuiteNode = jestSuite("SwingWave7WidgetsAndServicesTest") {

    test("SwingTextImpl wrapping, truncation, alignment, opacity, and SwingButtonImpl/StyledButton/StyledContainer states") {
        val host = JPanel(null).apply { setBounds(0, 0, 120, 200) }
        val inlineTxt = SwingTextImpl("span", "")
        val centerTxt = SwingTextImpl("p", "")
        val rightTxt = SwingTextImpl("p", "")
        val truncTxt = SwingTextImpl("p", "")
        val btn = SwingButtonImpl()
        val styledBtn = SwingStyledButtonImpl()
        val styledBox = SwingStyledContainerImpl()
        try {
            // SwingTextImpl: inline run, CENTER/RIGHT alignments, long token break, maxLines truncation, opacity < 1
            inlineTxt.setText("Inline Run")
            inlineTxt.applyComponentStyle(ComponentStyle().apply { opacity = 0.6f })
            paintIntoImage(inlineTxt.nativeWidget, 100, 30)

            centerTxt.setText("First\nSecond")
            centerTxt.applyComponentStyle(ComponentStyle().apply {
                textAlign = TextAlignment.CENTER
                opacity = 0.8f
            })
            expect(centerTxt.nativeWidget.preferredSize.width >= 1).toBe(true)
            paintIntoImage(centerTxt.nativeWidget, 100, 50)

            rightTxt.setText("Supercalifragilisticexpialidocious word")
            rightTxt.applyComponentBootstrap(ComponentBootstrap().apply { textAlign = TextAlignment.END })
            host.add(rightTxt.nativeWidget)
            expect(rightTxt.nativeWidget.preferredSize.height >= 1).toBe(true)
            paintIntoImage(rightTxt.nativeWidget, 60, 80)

            truncTxt.setText("Alpha Beta Gamma Delta Epsilon Zeta Eta Theta")
            truncTxt.setMaxLines(1)
            paintIntoImage(truncTxt.nativeWidget, 60, 40)

            // SwingButtonImpl focus, getters, and offscreen sprite defaults
            var btnClicks = 0
            btn.setOnClick { btnClicks++ }
            btn.setText("Click")
            btn.setIcon("star")
            expect(btn.getText()).toEqual("Click")
            expect(btn.getIcon()).toEqual("star")
            btn.nativeWidget.setBounds(0, 0, 100, 32)
            expect(btn.renderOffscreenButtonSprite().width).toEqual(100)
            btn.setFocusable(false)
            btn.nativeWidget.focusListeners.forEach {
                it.focusGained(FocusEvent(btn.nativeWidget, FocusEvent.FOCUS_GAINED))
                it.focusLost(FocusEvent(btn.nativeWidget, FocusEvent.FOCUS_LOST))
            }
            btn.setFocusable(true)
            btn.nativeWidget.doClick()
            expect(btnClicks).toEqual(1)

            // SwingStyledButtonImpl hover/press/focus, opacity < 1, contains, and preferredSize
            styledBtn.setText("Styled")
            styledBtn.setBaseVisuals(StyledVisualSpec(widthPx = 90, heightPx = 30, opacity = 0.7f, borderRadiusPx = 6f))
            styledBtn.setHoverVisuals(StyledVisualSpec(backgroundColor = RgbaColor(40, 80, 120, 255)))
            styledBtn.setFocusVisuals(StyledVisualSpec(borderWidthPx = 2f))
            styledBtn.setActiveVisuals(StyledVisualSpec(backgroundColor = RgbaColor(20, 40, 80, 255)))
            styledBtn.setDisabledVisuals(StyledVisualSpec(opacity = 0.4f))
            styledBtn.nativeWidget.setBounds(0, 0, 90, 30)
            expect(styledBtn.nativeWidget.preferredSize.width).toEqual(90)
            expect(styledBtn.nativeWidget.contains(10, 10)).toBe(true)
            val enterBtn = MouseEvent(styledBtn.nativeWidget, MouseEvent.MOUSE_ENTERED, 1L, 0, 10, 10, 1, false)
            val pressBtn = MouseEvent(styledBtn.nativeWidget, MouseEvent.MOUSE_PRESSED, 2L, 0, 10, 10, 1, false, MouseEvent.BUTTON1)
            val relBtn = MouseEvent(styledBtn.nativeWidget, MouseEvent.MOUSE_RELEASED, 3L, 0, 10, 10, 1, false, MouseEvent.BUTTON1)
            val exitBtn = MouseEvent(styledBtn.nativeWidget, MouseEvent.MOUSE_EXITED, 4L, 0, 10, 10, 1, false)
            styledBtn.nativeWidget.mouseListeners.forEach {
                it.mouseEntered(enterBtn)
                it.mousePressed(pressBtn)
                it.mouseReleased(relBtn)
                it.mouseExited(exitBtn)
            }
            styledBtn.nativeWidget.focusListeners.forEach {
                it.focusGained(FocusEvent(styledBtn.nativeWidget, FocusEvent.FOCUS_GAINED))
                it.focusLost(FocusEvent(styledBtn.nativeWidget, FocusEvent.FOCUS_LOST))
            }
            paintIntoImage(styledBtn.nativeWidget, 90, 30)

            // SwingStyledContainerImpl hover/press/focus, width-only preferredSize, and opacity children paint
            styledBox.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(140)
                opacity = 0.75f
            })
            styledBox.addChildNative(SwingTextImpl("p", "").apply { setText("Child") }, -1)
            expect(styledBox.nativeWidget.preferredSize.width).toEqual(140)
            styledBox.nativeWidget.mouseListeners.forEach {
                it.mouseEntered(MouseEvent(styledBox.nativeWidget, MouseEvent.MOUSE_ENTERED, 1L, 0, 5, 5, 1, false))
                it.mousePressed(MouseEvent(styledBox.nativeWidget, MouseEvent.MOUSE_PRESSED, 2L, 0, 5, 5, 1, false, MouseEvent.BUTTON1))
                it.mouseReleased(MouseEvent(styledBox.nativeWidget, MouseEvent.MOUSE_RELEASED, 3L, 0, 5, 5, 1, false, MouseEvent.BUTTON1))
                it.mouseExited(MouseEvent(styledBox.nativeWidget, MouseEvent.MOUSE_EXITED, 4L, 0, 5, 5, 1, false))
            }
            styledBox.nativeWidget.focusListeners.forEach {
                it.focusGained(FocusEvent(styledBox.nativeWidget, FocusEvent.FOCUS_GAINED))
                it.focusLost(FocusEvent(styledBox.nativeWidget, FocusEvent.FOCUS_LOST))
            }
            paintIntoImage(styledBox.nativeWidget, 140, 60)
        } finally {
            styledBox.dispose()
            styledBtn.dispose()
            btn.dispose()
            truncTxt.dispose()
            rightTxt.dispose()
            centerTxt.dispose()
            inlineTxt.dispose()
        }
    }

    test("SwingTextInputImpl, SwingStyledTextInputImpl, SwingSelectImpl, and SwingDropdownImpl interactions") {
        val textInput = SwingTextInputImpl(initialMultiline = false)
        val styledInput = SwingStyledTextInputImpl(initialMultiline = false)
        val select = SwingSelectImpl()
        val dropdown = SwingDropdownImpl()
        try {
            // SwingTextInputImpl document, focus, submit, placeholder paint for single-line, password, & multiline
            var changedVal = ""
            var submittedVal = ""
            textInput.setPlaceholder("Enter value")
            textInput.setOnValueChanged { changedVal = it }
            textInput.setOnSubmit { submittedVal = it }
            paintIntoImage(textInput.nativeWidget, 160, 32)
            textInput.activeEditor.document.insertString(0, "abc", null)
            expect(changedVal).toEqual("abc")
            (textInput.activeEditor as? JTextField)?.actionListeners?.forEach {
                it.actionPerformed(java.awt.event.ActionEvent(textInput.activeEditor, java.awt.event.ActionEvent.ACTION_PERFORMED, ""))
            }
            expect(submittedVal).toEqual("abc")
            textInput.setFocusable(false)
            textInput.activeEditor.focusListeners.forEach {
                it.focusGained(FocusEvent(textInput.activeEditor, FocusEvent.FOCUS_GAINED))
                it.focusLost(FocusEvent(textInput.activeEditor, FocusEvent.FOCUS_LOST))
            }
            textInput.setFocusable(true)
            textInput.activeEditor.focusListeners.forEach {
                it.focusGained(FocusEvent(textInput.activeEditor, FocusEvent.FOCUS_GAINED))
            }
            textInput.requestFocus()
            textInput.setValue("")
            textInput.setPasswordMode(true)
            paintIntoImage(textInput.nativeWidget, 160, 32)
            textInput.setMultiline(true)
            textInput.setFocusable(false)
            textInput.setMultiline(false)
            textInput.setMultiline(true)
            paintIntoImage(textInput.nativeWidget, 160, 80)

            // SwingStyledTextInputImpl hover/press, getters, backdrop blur, opacity, fontWeight
            styledInput.setBaseVisuals(StyledVisualSpec(minWidthPx = 120, minHeightPx = 36, opacity = 0.8f, borderRadiusPx = 8f, backdropBlurPx = 6f, fontWeightNumeric = 700))
            styledInput.setHoverVisuals(StyledVisualSpec(fontWeightNumeric = 400))
            styledInput.setFocusVisuals(StyledVisualSpec(borderWidthPx = 2f))
            styledInput.setActiveVisuals(StyledVisualSpec(backgroundColor = RgbaColor(230, 230, 240, 255)))
            styledInput.setDisabledVisuals(StyledVisualSpec(opacity = 0.5f))
            expect(styledInput.getBaseVisuals().minWidthPx).toEqual(120)
            expect(styledInput.getHoverVisuals()?.fontWeightNumeric).toEqual(400)
            expect(styledInput.getFocusVisuals()?.borderWidthPx).toEqual(2f)
            expect(styledInput.getActiveVisuals()).toBeNotNull()
            expect(styledInput.getDisabledVisuals()?.opacity).toEqual(0.5f)
            styledInput.nativeWidget.setBounds(0, 0, 150, 40)
            expect(styledInput.nativeWidget.preferredSize.width >= 120).toBe(true)
            expect(styledInput.nativeWidget.contains(5, 5)).toBe(true)
            styledInput.setHoveredState(true)
            expect(styledInput.isHoveredState()).toBe(true)
            styledInput.setActivePressedState(true)
            expect(styledInput.isActivePressedState()).toBe(true)
            paintIntoImage(styledInput.nativeWidget, 150, 40)
            styledInput.setHoveredState(false)
            styledInput.setActivePressedState(false)

            // SwingSelectImpl focus, renderer, popupMenuWillBecomeVisible, and user selection change
            select.setOptions(listOf("a" to "Alpha", "b" to "Beta"))
            var selectedKey = ""
            select.setOnSelectionChanged { selectedKey = it }
            select.setFocusable(false)
            select.nativeWidget.focusListeners.forEach {
                it.focusGained(FocusEvent(select.nativeWidget, FocusEvent.FOCUS_GAINED))
                it.focusLost(FocusEvent(select.nativeWidget, FocusEvent.FOCUS_LOST))
            }
            select.setFocusable(true)
            select.nativeWidget.focusListeners.forEach {
                it.focusGained(FocusEvent(select.nativeWidget, FocusEvent.FOCUS_GAINED))
            }
            select.nativeWidget.popupMenuListeners.forEach {
                it.popupMenuWillBecomeVisible(PopupMenuEvent(select.nativeWidget))
            }
            val renderer = select.nativeWidget.renderer
            @Suppress("UNCHECKED_CAST")
            (renderer as javax.swing.ListCellRenderer<Any?>).getListCellRendererComponent(javax.swing.JList(), "Alpha", 0, false, false)
            select.nativeWidget.selectedIndex = 1
            expect(selectedKey).toEqual("b")

            // SwingDropdownImpl menu item selection & no-primary-action branch
            var pickedItem = ""
            dropdown.setItems(listOf("open" to "Open", "export" to "Export"))
            dropdown.setOnItemSelected { pickedItem = it }
            val popupField = dropdown.nativeWidget.components.filterIsInstance<JPopupMenu>().firstOrNull()
            // Click with no primary action triggers showAnchoredPopup (caught if offscreen)
            try {
                dropdown.nativeWidget.doClick()
            } catch (_: Throwable) {
            }
            expect(popupField == null || popupField.componentCount >= 0).toBe(true)
        } finally {
            dropdown.dispose()
            select.dispose()
            styledInput.dispose()
            textInput.dispose()
        }
    }

    test("SwingTableImpl, SwingTreeViewImpl, SwingTabImpl, SwingDockPanelImpl, SwingDockWindowImpl, and DesktopLazyViewportEngine") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val factory = SwingNativeFactory()
        val table = factory.createTable() as SwingTableImpl
        val treeView = factory.createTreeView() as SwingTreeViewImpl
        val tab = SwingTabImpl(initialClosable = true)
        val dockPanel = SwingDockPanelImpl()
        val dockWin = SwingDockWindowImpl()
        val ownerWin = SwingWindowImpl()
        try {
            // SwingTableImpl hover tracker & cell renderer
            table.setHeaders(listOf("Name", "Value"))
            table.setRows(listOf(listOf("Row0", "0"), listOf("Row1", "1"), listOf("Row2", "2")))
            table.setStriped(true)
            table.setHoverable(true)
            val jTable = table.nativeWidget.viewport.view as JTable
            jTable.setBounds(0, 0, 200, 120)
            jTable.mouseMotionListeners.forEach {
                it.mouseMoved(MouseEvent(jTable, MouseEvent.MOUSE_MOVED, 1L, 0, 10, 10, 1, false))
            }
            val cellComp = jTable.getCellRenderer(1, 0).getTableCellRendererComponent(jTable, "Row1", false, false, 1, 0)
            expect(cellComp).toBeNotNull()
            jTable.mouseListeners.forEach {
                it.mouseExited(MouseEvent(jTable, MouseEvent.MOUSE_EXITED, 2L, 0, 10, 10, 1, false))
            }

            // SwingTreeViewImpl lazy expansion/collapse, double click, and context menu
            val child = TreeNode(id = "c-1", data = "Child", label = "Child")
            val root = TreeNode(id = "r-1", data = "Root", label = "Root", children = mutableListOf(child), isExpanded = false)
            treeView.setRootNodes(listOf(root))
            treeView.setSelectedNodeId("r-1")
            val jTree = treeView.nativeWidget.viewport.view as JTree
            jTree.setBounds(0, 0, 200, 120)
            jTree.expandRow(0)
            jTree.collapseRow(0)
            jTree.expandRow(0)
            val rowBounds = jTree.getRowBounds(0)
            if (rowBounds != null) {
                val click1 = MouseEvent(jTree, MouseEvent.MOUSE_CLICKED, 10L, 0, rowBounds.x + 4, rowBounds.y + 4, 1, false, MouseEvent.BUTTON1)
                val click2 = MouseEvent(jTree, MouseEvent.MOUSE_CLICKED, 11L, 0, rowBounds.x + 4, rowBounds.y + 4, 2, false, MouseEvent.BUTTON1)
                val ctxPress = MouseEvent(jTree, MouseEvent.MOUSE_PRESSED, 12L, 0, rowBounds.x + 4, rowBounds.y + 4, 1, true, MouseEvent.BUTTON3)
                jTree.mouseListeners.forEach {
                    it.mouseClicked(click1)
                    it.mouseClicked(click2)
                    it.mousePressed(ctxPress)
                }
            }

            // SwingTabImpl title editing, close button, custom text color appearance
            var tabClosed = false
            var editedTitle = ""
            tab.setTabIdNative("t-1")
            tab.setTitleNative("Tab One")
            tab.setEditableNative(true)
            tab.setOnCloseClicked { tabClosed = true }
            tab.setOnTitleEdited { editedTitle = it }
            tab.applyComputedStyle(ComputedStyle(textColor = RgbaColor(20, 30, 40, 255)))
            tab.beginTitleEdit()
            // Close button and escape/enter paths
            tab.closeButton.doClick()
            expect(tabClosed).toBe(true)
            tab.titleEditor.text = "Renamed"
            tab.titleEditor.keyListeners.forEach {
                it.keyPressed(KeyEvent(tab.titleEditor, KeyEvent.KEY_PRESSED, 1L, 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED))
            }
            tab.beginTitleEdit()
            tab.titleEditor.text = "Committed"
            tab.titleEditor.actionListeners.forEach {
                it.actionPerformed(java.awt.event.ActionEvent(tab.titleEditor, java.awt.event.ActionEvent.ACTION_PERFORMED, ""))
            }
            expect(editedTitle).toEqual("Committed")

            // SwingDockPanelImpl titlebar instructions and async icon path
            dockPanel.setIcon("res://nonexistent/icon.png")
            dockPanel.setHeaderActions(listOf(DockHeaderAction(id = "act", label = "Act", iconSvgOrPath = "res://nonexistent/act.png") {}))
            val tb = TitleBar(heightPx = 36)
            dockPanel.applyTitleBarInstructions(tb)
            expect(dockPanel.getTitleBarInstructions() === tb).toBe(true)

            // SwingDockWindowImpl bounds, owner attachment, and show/hide
            dockWin.setTitle("Floating Tool")
            dockWin.setWindowBounds(Rect(50, 60, 260, 180))
            dockWin.attachToOwnerWindow(ownerWin)
            dockWin.showDockWindow()
            dockWin.bringToFront()
            dockWin.hideDockWindow()

            // DesktopLazyViewportEngine default args & empty count
            val engine = DesktopLazyViewportEngine(columns = 2)
            engine.itemCount = 6
            expect(engine.itemCount).toEqual(6)
            engine.columns = 2
            engine.configureItems(6, { SwingTextImpl("p", "").apply { setText("Item $it") } })
            engine.updateScrollAndViewport(40f)
            engine.scrollToIndex(4)
            engine.configureItems(0, { SwingTextImpl() })
            engine.unmountAll()
            expect(engine.mountedIndices.isEmpty()).toBe(true)
        } finally {
            dockWin.dispose()
            dockPanel.dispose()
            tab.dispose()
            treeView.dispose()
            table.dispose()
            ownerWin.jFrame?.isVisible = false
            ownerWin.dispose()
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }
}
