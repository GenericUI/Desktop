package com.nexustools.genericui.swing

import com.nexustools.genericui.component.dock.DockHeaderAction
import com.nexustools.genericui.component.dock.ToolPaletteItem
import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.dock.DockGroupMode
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Rectangle
import java.nio.file.Files
import javax.swing.JFrame
import javax.swing.JScrollPane
import javax.swing.JSplitPane
import javax.swing.Scrollable
import javax.swing.SwingConstants

@JestSuite
val swingWindowDockMenusAndTabsDeepCoverageSuite: JestSuiteNode = jestSuite("SwingWindowDockMenusAndTabsDeepCoverageTest") {

    it("swingWindowAndDialogWindowExerciseChromeLayoutStatesIconsDragSessionsAndScrollable") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val win = SwingWindowImpl()
        val dialog = SwingDialogWindowImpl()
        val tempPng = Files.createTempFile("genericui_win_icon", ".png").toFile()
        try {
            val codec = SwingImageIoCodecImpl()
            val buf = ImageBuffer(4, 4, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
            buf.setPixel(0, 0, RgbaColor.BLUE)
            val pngBytes = codec.encode(buf, ImageEncodeOptions(ImageFormat.PNG))!!
            tempPng.writeBytes(pngBytes)

            win.setWindowIcon(tempPng.absolutePath)
            expect(win.getWindowIconPath()).toEqual(tempPng.absolutePath)
            win.setWindowIcon(null)
            expect(win.getWindowIconPath()).toBeNull()

            // Titlebar discovery
            val titlePanel = SwingContainerImpl().apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
            }
            val flow1 = SwingTextImpl().apply { setText("Main") }
            val flow2 = SwingTextImpl().apply { setText("Footer") }
            val absChild = SwingStyledContainerImpl().apply {
                applyComponentStyle(ComponentStyle().apply {
                    position = CssPosition.ABSOLUTE
                    right = CssLength.px(10)
                    bottom = CssLength.px(10)
                    width = CssLength.px(100)
                    height = CssLength.px(32)
                    zIndex = 20
                })
            }
            win.addChildNative(titlePanel, 0)
            win.addChildNative(flow1, -1)
            win.addChildNative(flow2, -1)
            win.addChildNative(absChild, -1)
            win.addChildNative(flow1, 0) // re-insert at index 0
            expect(win.findOverlayTitleBars().size).toEqual(1)
            win.performWindowLayoutNow()

            win.setAspectRatio(16.0 / 9.0)
            win.setMinWindowSize(Size(320, 200))
            win.setWindowSize(Size(640, 360))
            val resMax = win.handleHostFrameResized(800, 600, 0, 0, 0, 0, JFrame.MAXIMIZED_BOTH)
            expect(resMax).toEqual(Size(800, 600))
            val resMin = win.handleHostFrameResized(800, 600, 0, 0, 0, 0, JFrame.ICONIFIED)
            expect(resMin).toEqual(Size(800, 600))
            val resNorm = win.handleHostFrameResized(900, 600, 8, 30, 8, 8, JFrame.NORMAL)
            expect(resNorm.width > 0).toBe(true)

            win.setAspectRatio(null)
            win.setMinWindowSize(null)
            win.setWindowState(WindowState.FULLSCREEN)
            expect(win.isFullscreen()).toBe(true)
            win.setFullscreen(false, DisplayCutoutMode.DEFAULT)
            expect(win.isFullscreen()).toBe(false)

            // Cursor lock integration via PointerDragManager
            val moveSession = PointerDragManager.startWindowMoveDrag(lockedCursor = CssCursor.MOVE)
            moveSession.dispose()
            val resizeSession = PointerDragManager.startWindowResizeDrag(lockedCursor = CssCursor.SE_RESIZE)
            resizeSession.dispose()

            win.setMenuBarNative(null)
            win.setNavBarNative(null)
            win.setBottomNavigationBarNative(null)

            // SwingDialogWindowImpl footer/body, bounds, presentation style, scrollable body
            dialog.setTitle("Dialog Title")
            expect(dialog.getTitle()).toEqual("Dialog Title")
            dialog.setPresentationStyle(DialogPresentationStyle.SHEET_PULL_DOWN)
            expect(dialog.getPresentationStyle()).toEqual(DialogPresentationStyle.SHEET_PULL_DOWN)
            dialog.setModal(false)
            dialog.setFullscreen(true)
            val bodyChild = SwingTextImpl().apply { setText("Dialog Body") }
            val footerChild = SwingContainerImpl().apply { addClass("modal-footer") }
            dialog.addChildNative(bodyChild, 0)
            dialog.addChildNative(footerChild, -1)
            dialog.setPreferredSize(Size(480, 320))
            dialog.setBounds(50, 60, 500, 340)
            var dialogClosedCount = 0
            dialog.setOnDialogClosed { dialogClosedCount++ }
            dialog.showDialog(win)
            expect(dialog.isVisible()).toBe(true)
            val scrollPane = dialog.nativeWidget.getComponent(0) as JScrollPane
            val scrollable = scrollPane.viewport.view as Scrollable
            expect(scrollable.preferredScrollableViewportSize.width > 0).toBe(true)
            expect(scrollable.getScrollableUnitIncrement(Rectangle(0, 0, 100, 100), SwingConstants.VERTICAL, 1)).toEqual(16)
            expect(scrollable.getScrollableBlockIncrement(Rectangle(0, 0, 100, 140), SwingConstants.VERTICAL, 1) >= 32).toBe(true)
            expect(scrollable.getScrollableBlockIncrement(Rectangle(0, 0, 140, 100), SwingConstants.HORIZONTAL, 1) >= 32).toBe(true)
            expect(scrollable.scrollableTracksViewportWidth).toBe(true)
            expect(scrollable.scrollableTracksViewportHeight).toBe(false)

            dialog.setPreferredSize(null)
            dialog.removeChildNative(footerChild)
            dialog.removeChildNative(bodyChild)
            dialog.clearChildrenNative()
            dialog.closeDialog()
            expect(dialogClosedCount).toEqual(1)
        } finally {
            tempPng.delete()
            dialog.dispose()
            win.dispose()
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }

    it("swingMenusContextMenusPopoversTabsAndTabContainersExerciseAllOperations") {
        // SwingMenuBarImpl, SwingMenuImpl, SwingMenuItemImpl, SwingContextMenuImpl, SwingPopoverImpl
        val menuBar = SwingMenuBarImpl()
        val fileMenu = SwingMenuImpl().apply {
            setLabel("File")
            setIcon("folder")
        }
        expect(fileMenu.getLabel()).toEqual("File")
        expect(fileMenu.getIcon()).toEqual("folder")
        val subMenu = SwingMenuImpl().apply { setLabel("Recent") }
        var itemClicks = 0
        val openItem = SwingMenuItemImpl().apply {
            setLabel("Open")
            setIcon("open")
            setShortcut(KeyShortcut("O", ctrlOrCmd = true))
            setOnClick { itemClicks++ }
        }
        expect(openItem.getIcon()).toEqual("open")
        expect(openItem.getShortcut()).toEqual(KeyShortcut("O", ctrlOrCmd = true))
        val checkItem = SwingMenuItemImpl(checkable = true).apply {
            setLabel("Word Wrap")
            setChecked(true)
        }
        expect(checkItem.isChecked()).toBe(true)
        val radioItem = SwingMenuItemImpl(radio = true).apply { setLabel("UTF-8") }
        val sep = SwingDividerImpl()
        val customMenuComp = SwingTextImpl().apply { setText("Custom") }

        fileMenu.addChildNative(openItem, -1)
        fileMenu.addChildNative(sep, 0)
        fileMenu.addChildNative(subMenu, 1)
        fileMenu.addChildNative(checkItem, -1)
        fileMenu.addChildNative(radioItem, -1)
        fileMenu.addChildNative(customMenuComp, 0)
        expect(fileMenu.getSeparatorCount()).toEqual(1)
        expect(fileMenu.getSubmenus().size).toEqual(1)
        expect(fileMenu.getItemLabels().contains("Open")).toBe(true)
        expect(fileMenu.triggerItemAt(fileMenu.items.indexOf(openItem))).toBe(true)
        expect(fileMenu.triggerItemAt(fileMenu.items.indexOf(sep))).toBe(false)
        expect(itemClicks).toEqual(1)

        fileMenu.removeChildNative(sep)
        fileMenu.removeChildNative(subMenu)
        fileMenu.removeChildNative(customMenuComp)
        fileMenu.clearChildrenNative()
        expect(fileMenu.items.isEmpty()).toBe(true)

        menuBar.addChildNative(fileMenu, -1)
        menuBar.clearChildrenNative()

        // SwingContextMenuImpl
        val ctx = SwingContextMenuImpl()
        val ctxSep = SwingDividerImpl()
        val ctxSub = SwingMenuImpl().apply { setLabel("More") }
        val ctxItem = SwingMenuItemImpl().apply {
            setLabel("Copy")
            setOnClick { itemClicks++ }
        }
        val ctxCustom = SwingTextImpl().apply { setText("Info") }
        ctx.addChildNative(ctxItem, -1)
        ctx.addChildNative(ctxSep, 0)
        ctx.addChildNative(ctxSub, 1)
        ctx.addChildNative(ctxCustom, -1)
        expect(ctx.getSeparatorCount()).toEqual(1)
        expect(ctx.getSubmenus().size).toEqual(1)
        expect(ctx.getItemLabels().contains("Copy")).toBe(true)
        expect(ctx.triggerItemAt(ctx.items.indexOf(ctxItem))).toBe(true)
        expect(ctx.triggerItemAt(ctx.items.indexOf(ctxSep))).toBe(false)
        expect(itemClicks).toEqual(2)
        ctx.showAt(null, 20, 30)
        expect(ctx.lastPopupX).toEqual(20)
        expect(ctx.lastPopupY).toEqual(30)
        expect(ctx.isVisible()).toBe(true)
        ctx.setVisible(false)
        expect(ctx.isVisible()).toBe(false)
        ctx.hide()
        ctx.removeChildNative(ctxSep)
        ctx.removeChildNative(ctxSub)
        ctx.removeChildNative(ctxCustom)
        ctx.clearChildrenNative()
        ctx.dispose()

        // SwingPopoverImpl
        val popover = SwingPopoverImpl()
        popover.setTitle("Help")
        popover.setPlacement(Placement.BOTTOM)
        popover.showAnchored(null, 15, 25)
        popover.hide()
        popover.dispose()

        // SwingTabContainerImpl & SwingTabImpl
        val tabContainer = SwingTabContainerImpl()
        var lastTabSelected = -1
        var closeRequestedIdx = -1
        tabContainer.setOnTabSelected { lastTabSelected = it }
        tabContainer.setOnTabCloseRequested { idx -> closeRequestedIdx = idx; true }

        val tab1 = SwingTabImpl(initialClosable = true)
        tab1.setTabIdNative("t1")
        tab1.setTitleNative("Editor")
        tab1.setIconNative("📝")
        tab1.setIconSizePxNative(18)
        tab1.setIconPlacementNative(TabIconPlacement.TOP)
        tab1.setTintImageToThemeNative(false)
        tab1.setTooltipNative("Edit file")
        tab1.setClosableNative(true)
        tab1.setDirtyNative(true)
        tab1.setPinnedNative(true)
        tab1.setPinnedNative(false)
        tab1.setEditableNative(true)
        tab1.setBadgeNative("2", "bg-primary")
        tab1.setBadgeNative(null, null)
        tab1.setSelectedNative(true)
        var editedTitle = ""
        tab1.setOnTitleEdited { editedTitle = it }
        tab1.beginTitleEdit()
        tab1.titleEditor.text = "Renamed"
        tab1.commitTitleEdit()
        expect(editedTitle).toEqual("Renamed")
        tab1.beginTitleEdit()
        tab1.cancelTitleEdit()
        var tab1Closed = false
        tab1.setOnCloseClicked { tab1Closed = true }
        tab1.closeButton.doClick()
        expect(tab1Closed).toBe(true)

        val customHeader = SwingTextImpl().apply { setText("*") }
        tab1.setCustomHeaderComponentNative(customHeader)
        tab1.setCustomHeaderComponentNative(null)

        val content1 = SwingTextImpl().apply { setText("Page 1") }
        val btnTab = SwingTabImpl().apply { setTitleNative("+") }
        val content2 = SwingTextImpl().apply { setText("Page 2") }
        tabContainer.addTabNative(tab1, content1, -1)
        tabContainer.addTabNative(tab1, content1, -1) // existing tab update path
        tabContainer.addButtonTabNative(btnTab, -1)
        tabContainer.addTabNative("PlainTab", content2, 1)
        tabContainer.setTabTitleNative(1, "PlainRenamed")
        tabContainer.updateTabNative(0, tab1)
        tabContainer.setTabPositionNative(TabPosition.BOTTOM)
        tabContainer.setTabPositionNative(TabPosition.LEFT)
        tabContainer.setTabPositionNative(TabPosition.RIGHT)
        tabContainer.setTabPositionNative(TabPosition.TOP)
        tabContainer.setTabBarStyleNative(TabBarStyle.PILLS)
        tabContainer.setSelectedTabIndex(1, fadeTransition = false)
        expect(tabContainer.getSelectedTabIndex()).toEqual(1)
        tabContainer.removeTabNative(2)
        tabContainer.clearChildrenNative()
        tab1.dispose()
        btnTab.dispose()
        tabContainer.dispose()
    }

    it("swingDockWorkspaceAreaGroupPanelWindowAndToolPaletteCoverAllLayoutsAndActions") {
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val owner = SwingWindowImpl()
        val workspace = SwingDockWorkspaceImpl()
        val dockWindow = SwingDockWindowImpl()
        try {
            workspace.setWindowModeNative("MULTI_PANE")
            val bg = SwingContainerImpl().apply { addClass("dock-workspace-background") }
            val tabs = SwingTabContainerImpl()
            val centralDoc = SwingTextImpl().apply { setText("Canvas") }
            workspace.addChildNative(bg, -1)
            workspace.addChildNative(tabs, -1)
            workspace.setCentralDocumentNative(centralDoc)

            val leftArea = SwingDockAreaImpl().apply { setPosition(DockPosition.LEFT) }
            val rightArea = SwingDockAreaImpl().apply { setPosition(DockPosition.RIGHT) }
            val topArea = SwingDockAreaImpl().apply { setPosition(DockPosition.TOP) }
            val bottomArea = SwingDockAreaImpl().apply { setPosition(DockPosition.BOTTOM) }

            val group = SwingDockGroupImpl()
            val panel1 = SwingDockPanelImpl()
            panel1.setTitle("Layers")
            expect(panel1.getTitle()).toEqual("Layers")
            panel1.setIcon("🗂")
            panel1.setIcon(null)
            panel1.setFloating(true)
            expect(panel1.isFloating()).toBe(true)
            var collapsedChanged = false
            panel1.setOnCollapsedChanged { collapsedChanged = it }
            panel1.setCollapsed(true)
            expect(panel1.isCollapsed()).toBe(true)
            expect(collapsedChanged).toBe(true)
            panel1.setCollapsed(false)

            var actionClicks = 0
            panel1.setHeaderActions(listOf(DockHeaderAction("add", "Add", "Add layer") { actionClicks++ }))
            panel1.headerActionButton("add")?.doClick()
            expect(actionClicks).toEqual(1)
            val panelChild = SwingTextImpl().apply { setText("Layer 1") }
            panel1.addChildNative(panelChild, -1)
            panel1.addChildNative(panelChild, 0)
            panel1.removeChildNative(panelChild)
            panel1.clearChildrenNative()

            val panel2 = SwingDockPanelImpl().apply { setTitle("History") }
            group.addChildNative(panel1, -1)
            group.addChildNative(panel2, -1)
            group.setActivePanelIndex(1)
            expect(group.getActivePanelIndex()).toEqual(1)
            group.setGroupMode(DockGroupMode.HORIZONTAL_SPLIT)
            expect(group.getGroupMode()).toEqual(DockGroupMode.HORIZONTAL_SPLIT)
            group.setGroupMode(DockGroupMode.VERTICAL_SPLIT)
            group.setGroupMode(DockGroupMode.TABBED)

            leftArea.addChildNative(group, -1)
            rightArea.addChildNative(SwingDockPanelImpl().apply { setTitle("Props") }, -1)
            topArea.addChildNative(SwingDockPanelImpl().apply { setTitle("Options") }, -1)
            bottomArea.addChildNative(SwingDockPanelImpl().apply { setTitle("Timeline") }, -1)

            workspace.attachDockAreaNative(DockPosition.LEFT, leftArea)
            workspace.attachDockAreaNative(DockPosition.RIGHT, rightArea)
            workspace.attachDockAreaNative(DockPosition.TOP, topArea)
            workspace.attachDockAreaNative(DockPosition.BOTTOM, bottomArea)
            expect(workspace.getDockAreaComponent(DockPosition.LEFT) === leftArea.nativeWidget).toBe(true)

            workspace.nativeWidget.setSize(900, 600)
            workspace.nativeWidget.doLayout()
            (workspace.nativeWidget.getComponent(0) as? JSplitPane)?.doLayout()

            leftArea.setCollapsed(true)
            expect(leftArea.isCollapsed()).toBe(true)
            leftArea.setCollapsed(false)
            leftArea.removeChildNative(group)
            leftArea.clearChildrenNative()
            group.removeChildNative(panel2)
            group.clearChildrenNative()

            workspace.removeChildNative(tabs)
            workspace.removeChildNative(bg)
            workspace.clearChildrenNative()

            // SwingDockWindowImpl
            dockWindow.setTitle("Floating Inspector")
            dockWindow.setWindowBounds(Rect(20, 30, 260, 200))
            dockWindow.attachToOwnerWindow(owner)
            dockWindow.showDockWindow()
            dockWindow.bringToFront()
            expect(dockWindow.zOrderLayer > 0).toBe(true)
            dockWindow.hideDockWindow()
            dockWindow.setOnDockWindowCloseRequested {}

            // SwingToolPaletteImpl
            val palette = SwingToolPaletteImpl()
            palette.setColumns(3)
            var chosenTool = ""
            var swappedCount = 0
            palette.setOnToolSelected { chosenTool = it }
            palette.setOnColorsSwapped { _, _ -> swappedCount++ }
            palette.setTools(
                listOf(
                    ToolPaletteItem("brush", "Brush", "brush", "Paint"),
                    ToolPaletteItem("eraser", "Eraser", "eraser", "Erase")
                ),
                activeToolId = "brush"
            )
            palette.setActiveToolId("eraser")
            expect(chosenTool).toEqual("eraser")
            palette.toolButtonForId("brush")?.doClick()
            expect(chosenTool).toEqual("brush")
            palette.setActiveToolId(null)
            palette.setForegroundColor(RgbaColor.RED)
            palette.setBackgroundColor(RgbaColor.BLUE)
            palette.swapColorsButton.doClick()
            expect(swappedCount).toEqual(1)
            expect(palette.getForegroundColor()).toEqual(RgbaColor.BLUE)
            expect(palette.getBackgroundColor()).toEqual(RgbaColor.RED)
            palette.dispose()
        } finally {
            dockWindow.dispose()
            workspace.dispose()
            owner.dispose()
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }
}
