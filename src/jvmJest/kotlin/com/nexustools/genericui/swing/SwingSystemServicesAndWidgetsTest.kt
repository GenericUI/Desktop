package com.nexustools.genericui.swing

import com.nexustools.genericui.component.dock.DockHeaderAction
import com.nexustools.genericui.component.dock.ToolPaletteItem
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.dock.DockGroupMode
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import java.awt.CheckboxMenuItem
import java.awt.GraphicsEnvironment
import java.awt.Menu
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent
import java.awt.image.BufferedImage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JPasswordField
import javax.swing.JSplitPane
import javax.swing.JTextArea
import javax.swing.JTextField
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingSystemServicesAndWidgetsSuite: JestSuiteNode = jestSuite("SwingSystemServicesAndWidgetsTest") {

    it("standardDialogsUseTestRespondersAndFailFastInHeadlessMode") {

        val dialogs = SwingStandardDialogsImpl()
        if (GraphicsEnvironment.isHeadless()) {
            var caughtFailure1: Throwable? = null
            try {
                dialogs.showAlert(null, "Warn", "Headless check", BootstrapType.WARNING, "OK") {}
            } catch (t: Throwable) {
                caughtFailure1 = t
            }
            expect(caughtFailure1 is IllegalStateException).toBe(true)
            var caughtFailure2: Throwable? = null
            try {
                dialogs.showConfirm(null, "Confirm", "Proceed?", "Yes", "No", BootstrapType.PRIMARY) {}
            } catch (t: Throwable) {
                caughtFailure2 = t
            }
            expect(caughtFailure2 is IllegalStateException).toBe(true)
        }

        var alertCalled = false
        var confirmResult: Boolean? = null
        var promptResult: String? = null
        var choiceResult: Int? = null
        var colorResult: RgbaColor? = null

        dialogs.alertResponder = { _, _, _, _ -> alertCalled = true }
        dialogs.confirmResponder = { _, _, _, _, _ -> false }
        dialogs.promptResponder = { _, _, _, _, _, _ -> "typed-value" }
        dialogs.choiceResponder = { _, _, opts, _ -> opts.lastIndex }
        dialogs.colorResponder = { _, _ -> RgbaColor(12, 34, 56, 200) }

        dialogs.showAlert(null, "Hi", "Msg", BootstrapType.INFO, "OK") {}
        dialogs.showConfirm(null, "Q", "Body", "OK", "Cancel", BootstrapType.DANGER) { confirmResult = it }
        dialogs.showPrompt(null, "P", "Enter:", "def", "hint", "OK", "Cancel") { promptResult = it }
        dialogs.showChoice(null, "C", "Pick", listOf("A", "B", "C"), 0) { choiceResult = it }
        dialogs.showColorChooser(null, "Color", RgbaColor(0, 0, 0, 255)) { colorResult = it }

        expect(alertCalled).toBe(true)
        expect(confirmResult).toEqual(false)
        expect(promptResult).toEqual("typed-value")
        expect(choiceResult).toEqual(2)
        expect(colorResult).toEqual(RgbaColor(12, 34, 56, 200))
        dialogs.dispose()

    }


    it("systemTrayValidatesSupportBuildsAwtMenuAndBadge") {

        val tray = SwingSystemTrayImpl()

        expect(tray.isSupported).toEqual(SwingSystemTrayImpl.checkSystemTraySupported())
        if (!tray.isSupported) {
            var caughtFailure3: Throwable? = null
            try {
                tray.setIcon("icon.png")
            } catch (t: Throwable) {
                caughtFailure3 = t
            }
            expect(caughtFailure3 is SystemTrayUnsupportedException).toBe(true)
            var caughtFailure4: Throwable? = null
            try {
                tray.setTooltip("GenericUI")
            } catch (t: Throwable) {
                caughtFailure4 = t
            }
            expect(caughtFailure4 is SystemTrayUnsupportedException).toBe(true)
            var caughtFailure5: Throwable? = null
            try {
                tray.setBadgeText("3")
            } catch (t: Throwable) {
                caughtFailure5 = t
            }
            expect(caughtFailure5 is SystemTrayUnsupportedException).toBe(true)
            var caughtFailure6: Throwable? = null
            try {
                tray.setContextMenu(SwingContextMenuImpl())
            } catch (t: Throwable) {
                caughtFailure6 = t
            }
            expect(caughtFailure6 is SystemTrayUnsupportedException).toBe(true)
            var caughtFailure7: Throwable? = null
            try {
                tray.setOnTrayIconClicked {}
            } catch (t: Throwable) {
                caughtFailure7 = t
            }
            expect(caughtFailure7 is SystemTrayUnsupportedException).toBe(true)
        }

        val ctxMenu = SwingContextMenuImpl()
        var openClicked = 0
        val openItem = SwingMenuItemImpl().apply {
            setLabel("Open")
            setOnClick { openClicked++ }
        }
        val toggleItem = SwingMenuItemImpl(checkable = true).apply {
            setLabel("Auto Sync")
            setChecked(true)
        }
        val subMenu = SwingMenuImpl().apply { setLabel("More") }
        subMenu.addChildNative(SwingMenuItemImpl().apply { setLabel("About") }, -1)

        ctxMenu.addChildNative(openItem, -1)
        ctxMenu.addChildNative(SwingDividerImpl(), -1)
        ctxMenu.addChildNative(toggleItem, -1)
        ctxMenu.addChildNative(subMenu, -1)

        val awtMenu = (SwingSystemTrayImpl.buildAwtPopupMenu(ctxMenu)).also { expect(it).toBeNotNull() }!!
        expect(awtMenu.itemCount).toEqual(4)
        expect(awtMenu.getItem(0).label).toEqual("Open")
        expect(awtMenu.getItem(2) is CheckboxMenuItem).toBe(true)
        expect((awtMenu.getItem(2) as CheckboxMenuItem).state).toBe(true)
        expect(awtMenu.getItem(3) is Menu).toBe(true)
        expect((awtMenu.getItem(3) as Menu).itemCount).toEqual(1)

        awtMenu.getItem(0).actionListeners.forEach {
            it.actionPerformed(java.awt.event.ActionEvent(awtMenu.getItem(0), 0, "Open"))
        }
        expect(openClicked).toEqual(1)

        val baseImg = SwingSystemTrayImpl.createDefaultTrayImage()
        val badged = SwingSystemTrayImpl.renderImageWithBadge(baseImg, "9") as BufferedImage
        val bottomRightPixel = badged.getRGB(badged.width - 2, badged.height - 2)
        expect(((bottomRightPixel ushr 24) and 0xFF) > 0).toBe(true)

        tray.dispose()

    }


    it("networkMonitorChecksOnDemandAndPermissionManagerChecksRealState") {

        val onlineState = AtomicBoolean(true)
        val transitions = mutableListOf<Boolean>()
        val monitor = SwingNetworkMonitorImpl { onlineState.get() }
        expect(monitor.isOnline()).toBe(true)
        monitor.setOnConnectivityChanged { online ->
            transitions.add(online)
        }
        onlineState.set(false)
        expect(monitor.pollConnectivityOnce()).toBe(false)
        onlineState.set(true)
        expect(monitor.isOnline()).toBe(true)
        expect(transitions).toEqual(listOf(false, true))
        monitor.dispose()
        expect(monitor.isDisposed).toBe(true)
        expect(monitor.pollConnectivityOnce()).toBe(false)
        expect(monitor.isOnline()).toBe(false)

        val perms = SwingPermissionManagerImpl()
        val expectedTrayPerm = if (SwingSystemTrayImpl.checkSystemTraySupported()) {
            PermissionStatus.GRANTED
        } else {
            PermissionStatus.NOT_APPLICABLE
        }
        val notificationsPerm = PermissionId("notifications")
        val cameraPerm = PermissionId("camera")
        expect(perms.checkPermission(notificationsPerm)).toEqual(expectedTrayPerm)
        expect(perms.checkPermission(PermissionId.SYSTEM_TRAY)).toEqual(expectedTrayPerm)
        expect(perms.checkPermission(PermissionId.STORAGE_READ)).toEqual(PermissionStatus.GRANTED)

        var requestedResult: PermissionStatus? = null
        perms.runtimePermissionHandler = { _, reply -> reply(PermissionStatus.DENIED) }
        expect(perms.checkPermission(cameraPerm)).toEqual(PermissionStatus.PROMPT_REQUIRED)
        perms.requestPermission(cameraPerm) { requestedResult = it }
        expect(requestedResult).toEqual(PermissionStatus.DENIED)
        expect(perms.checkPermission(cameraPerm)).toEqual(PermissionStatus.DENIED)
        perms.dispose()

    }


    it("rangeSliderAndTextInputWireRealSwingListenersAndModes") {

        val sliderImpl = SwingRangeSliderImpl()
        val sliderEvents = mutableListOf<Double>()
        sliderImpl.setRange(10.0, 50.0, 2.0)
        expect(sliderImpl.nativeWidget.minimum).toEqual(10)
        expect(sliderImpl.nativeWidget.maximum).toEqual(50)
        sliderImpl.setOnValueChanged { sliderEvents.add(it) }
        sliderImpl.nativeWidget.value = 26
        expect(kotlin.math.abs((sliderImpl.getValue()) - (26.0)) <= (0.001)).toBe(true)
        expect(sliderEvents).toEqual(listOf(26.0))

        sliderImpl.setRange(0.0, 1.0, 0.05)
        sliderImpl.setValue(0.5)
        expect(kotlin.math.abs((sliderImpl.getValue()) - (0.5)) <= (0.01)).toBe(true)

        val textImpl = SwingTextInputImpl()
        val textEvents = mutableListOf<String>()
        textImpl.setOnValueChanged { textEvents.add(it) }
        textImpl.setLabel("Username")
        textImpl.setPlaceholder("Enter handle")
        expect(textImpl.getLabel()).toEqual("Username")
        expect(textImpl.getPlaceholder()).toEqual("Enter handle")

        expect(textImpl.activeEditor is JTextField).toBe(true)
        textImpl.activeEditor.document.insertString(0, "alice", null)
        expect(textImpl.getValue()).toEqual("alice")
        expect(textEvents).toEqual(listOf("alice"))

        textImpl.setPasswordMode(true)
        expect(textImpl.activeEditor is JPasswordField).toBe(true)
        expect(textImpl.getValue()).toEqual("alice")

        textImpl.setMultiline(true)
        expect(textImpl.activeEditor is JTextArea).toBe(true)
        expect(textImpl.getValue()).toEqual("alice")
        textImpl.activeEditor.document.insertString(5, "\nbob", null)
        expect(textImpl.getValue()).toEqual("alice\nbob")
        expect(textEvents.last() == "alice\nbob").toBe(true)
        textImpl.setFocusedState(true)
        expect(textImpl.isFocusedState()).toBe(true)
        textImpl.setFocusedState(false)

    }


    it("treeViewNavbarBottomNavToolPaletteDockingAndTabsWorkEndToEnd") {

        val childNode = TreeNode<String>(id = "child-1", label = "Child One")
        val rootNode = TreeNode<String>(
            id = "root-1",
            label = "Root One",
            isExpanded = true,
            children = mutableListOf(childNode)
        )
        val treeImpl = SwingTreeViewImpl()
        var selectedNodeId: String? = null
        var doubleClickedNodeId: String? = null
        var contextNodeId: String? = null
        treeImpl.setOnNodeSelected { selectedNodeId = it.id }
        treeImpl.setOnNodeDoubleClicked { doubleClickedNodeId = it.id }
        treeImpl.setOnNodeContextMenu { n, _, _ -> contextNodeId = n.id }
        treeImpl.setRootNodes(listOf(rootNode))
        treeImpl.tree.setBounds(0, 0, 320, 200)
        treeImpl.tree.doLayout()

        val rowBounds = (treeImpl.tree.getRowBounds(1)).also { expect(it).toBeNotNull() }!!
        val clickX = rowBounds.x + 12
        val clickY = rowBounds.y + rowBounds.height / 2
        val singleClick = MouseEvent(treeImpl.tree, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, clickX, clickY, 1, false, MouseEvent.BUTTON1)
        val doubleClick = MouseEvent(treeImpl.tree, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, clickX, clickY, 2, false, MouseEvent.BUTTON1)
        val popupClick = MouseEvent(treeImpl.tree, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, clickX, clickY, 1, true, MouseEvent.BUTTON3)
        treeImpl.tree.mouseListeners.forEach {
            it.mouseClicked(singleClick)
            it.mouseClicked(doubleClick)
            it.mousePressed(popupClick)
        }
        expect(selectedNodeId).toEqual("child-1")
        expect(doubleClickedNodeId).toEqual("child-1")
        expect(contextNodeId).toEqual("child-1")
        treeImpl.updateViewportMetrics(
            scrollOffsetPx = 0f,
            viewportHeightPx = 200f,
            firstActiveIndex = 0,
            lastActiveIndex = 1,
            leadingSpacerPx = 0f,
            trailingSpacerPx = 0f,
            totalContentExtentPx = 56f
        )
        expect(treeImpl.nativeWidget.getClientProperty("totalContentExtentPx")).toEqual(56f)

        val navbar = SwingNavbarImpl()
        navbar.setBrandTitle("Studio")
        navbar.setShowBrand(true)
        expect(navbar.isBrandVisible()).toBe(true)
        val navBtn = SwingButtonImpl().apply { setText("File") }
        navbar.addChildNative(navBtn, -1)
        expect(navbar.nativeWidget.componentCount).toEqual(2)

        val bottomNav = SwingBottomNavigationBarImpl()
        var pickedNavId: String? = null
        bottomNav.setOnItemSelected { pickedNavId = it }
        bottomNav.setItems(listOf(Triple("home", "Home", null), Triple("settings", "Settings", null)))
        expect(bottomNav.getSelectedItemId()).toEqual("home")
        bottomNav.buttonForItem("settings").also { expect(it).toBeNotNull() }!!.doClick()
        expect(pickedNavId).toEqual("settings")

        val palette = SwingToolPaletteImpl()
        var selectedTool: String? = null
        var swappedPair: Pair<RgbaColor, RgbaColor>? = null
        palette.setColumns(2)
        palette.setTools(
            listOf(
                ToolPaletteItem(id = "brush", name = "Brush", iconSvgOrPath = ""),
                ToolPaletteItem(id = "pen", name = "Pen", iconSvgOrPath = "")
            ),
            activeToolId = "brush"
        )
        palette.setForegroundColor(RgbaColor(20, 40, 60, 255))
        palette.setBackgroundColor(RgbaColor(200, 210, 220, 255))
        palette.setOnToolSelected { selectedTool = it }
        palette.setOnColorsSwapped { fg, bg -> swappedPair = fg to bg }
        palette.toolButtonForId("pen").also { expect(it).toBeNotNull() }!!.doClick()
        expect(selectedTool).toEqual("pen")
        palette.swapColorsButton.doClick()
        expect(swappedPair).toEqual(RgbaColor(200, 210, 220, 255) to RgbaColor(20, 40, 60, 255))

        val workspace = SwingDockWorkspaceImpl()
        val leftArea = SwingDockAreaImpl().apply { setPosition(DockPosition.LEFT) }
        expect(leftArea.getDockPosition()).toEqual(DockPosition.LEFT)
        val dockGroup = SwingDockGroupImpl()
        val dockPanel = SwingDockPanelImpl()
        var actionClicks = 0
        dockPanel.setTitle("Layers")
        dockPanel.setHeaderActions(listOf(DockHeaderAction(id = "add", label = "+") { actionClicks++ }))
        dockPanel.addChildNative(SwingTextImpl(), -1)
        dockPanel.headerActionButton("add").also { expect(it).toBeNotNull() }!!.doClick()
        expect(actionClicks).toEqual(1)
        dockPanel.setCollapsed(true)
        expect(dockPanel.contentPanel.isVisible).toBe(false)

        dockGroup.addChildNative(dockPanel, -1)
        expect(dockGroup.tabbedPane.getTitleAt(0)).toEqual("Layers")
        dockGroup.setGroupMode(DockGroupMode.VERTICAL_SPLIT)
        expect(dockGroup.getGroupMode()).toEqual(DockGroupMode.VERTICAL_SPLIT)

        leftArea.addChildNative(dockGroup, -1)
        workspace.setCentralDocumentNative(SwingContainerImpl())
        workspace.attachDockAreaNative(DockPosition.LEFT, leftArea)
        val workspacePanel = workspace.nativeWidget as JPanel
        expect(workspacePanel.getComponent(0) is JSplitPane).toBe(true)

        val dockWin = SwingDockWindowImpl()
        var dockCloseCalled = false
        dockWin.setTitle("Inspector")
        dockWin.setWindowBounds(Rect(20, 30, 300, 200))
        dockWin.setOnDockWindowCloseRequested { dockCloseCalled = true }
        val closeEvent = if (!GraphicsEnvironment.isHeadless()) {
            WindowEvent(javax.swing.JDialog(), WindowEvent.WINDOW_CLOSING)
        } else {
            null
        }
        dockWin.windowClosingListener.windowClosing(closeEvent)
        expect(dockCloseCalled).toBe(true)
        dockWin.dispose()

        val tab = SwingTabImpl(initialClosable = true)
        var closeClicked = false
        var editedTitle: String? = null
        tab.setTitleNative("main.kt")
        tab.setDirtyNative(true)
        expect(tab.dirtyLabel.isVisible).toBe(true)
        tab.setEditableNative(true)
        tab.setOnCloseClicked { closeClicked = true }
        tab.setOnTitleEdited { editedTitle = it }
        tab.beginTitleEdit()
        expect(tab.titleEditor.isVisible).toBe(true)
        tab.titleEditor.text = "renamed.kt"
        tab.commitTitleEdit()
        expect(editedTitle).toEqual("renamed.kt")
        expect(tab.titleVal).toEqual("renamed.kt")
        tab.closeButton.doClick()
        expect(closeClicked).toBe(true)
        tab.dispose()

    }


    it("swingImageSupportsTintRecoloringPlaceholderAndAlphaCodecRoundTrip") {

        val imgImpl = SwingImageImpl()
        val buf = ImageBuffer(2, 2, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
        for (y in 0 until 2) {
            for (x in 0 until 2) {
                buf.setPixel(x, y, RgbaColor(200, 200, 200, 255))
            }
        }
        imgImpl.setImageBuffer(buf)
        imgImpl.setTintColor(RgbaColor(255, 0, 0, 255))
        imgImpl.setTintMode(ImageTintMode.SRC_IN)
        val tinted = (imgImpl.renderedBuffer).also { expect(it).toBeNotNull() }!!
        expect(tinted.getPixel(0, 0).r).toEqual(255)
        expect(tinted.getPixel(0, 0).g).toEqual(0)
        expect(tinted.getPixel(0, 0).b).toEqual(0)

        imgImpl.setSourceUrl("https://example.invalid/nonexistent.png")
        expect(imgImpl.isLoading()).toBe(true)
        expect((imgImpl.nativeWidget as JLabel).icon).toBeNotNull()
        expect(imgImpl.renderedBuffer).toBeNull()
        imgImpl.dispose()

        val codec = SwingImageIoCodecImpl()
        val pngInput = ImageBuffer(2, 1, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
        pngInput.setPixel(0, 0, RgbaColor(100, 150, 200, 128))
        pngInput.setPixel(1, 0, RgbaColor(10, 20, 30, 255))
        val encoded = (codec.encode(pngInput, ImageEncodeOptions(format = ImageFormat.PNG))).also { expect(it).toBeNotNull() }!!
        val decoded = (codec.decode(ImageSource.fromBytes(encoded), ImageDecodeOptions())).also { expect(it).toBeNotNull() }!!
        expect(decoded.getPixel(0, 0).a).toEqual(128)
        expect(decoded.getPixel(1, 0).a).toEqual(255)
        codec.dispose()

    }


    it("swingStyledContainerAndStyledButtonApplyBackdropBlurFromAncestorRoot") {

        val parent = JPanel(null)
        parent.setBounds(0, 0, 200, 100)
        parent.isOpaque = false

        val splitPanel = object : JPanel() {
            override fun paintComponent(g: java.awt.Graphics) {
                g.color = java.awt.Color.RED
                g.fillRect(0, 0, width / 2, height)
                g.color = java.awt.Color.BLUE
                g.fillRect(width / 2, 0, width - width / 2, height)
            }
        }
        splitPanel.setBounds(0, 0, 200, 100)

        val glassImpl = SwingStyledContainerImpl()
        glassImpl.setStyledVisuals(
            com.nexustools.genericui.style.css.StyledVisualSpec(
                backgroundColor = RgbaColor(0, 0, 0, 0),
                backdropBlurPx = 6f,
                backdropFilter = com.nexustools.genericui.style.css.CssFilter.blur(
                    com.nexustools.genericui.style.css.CssLength.px(6)
                )
            )
        )
        glassImpl.nativeWidget.setBounds(0, 0, 200, 100)

        // In Swing Container.paintChildren loops componentCount-1 downTo 0, so index 1 paints before index 0
        parent.add(glassImpl.nativeWidget)
        parent.add(splitPanel)

        expect(glassImpl.nativeWidget.getClientProperty("backdropBlurPx")).toEqual(6f)
        val bmp = java.awt.image.BufferedImage(200, 100, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val g2 = bmp.createGraphics()
        parent.paint(g2)
        g2.dispose()

        val seamRgb = bmp.getRGB(99, 50)
        val redCh = (seamRgb ushr 16) and 0xFF
        val blueCh = seamRgb and 0xFF
        expect(blueCh > 20).toBe(true)
        expect(redCh < 245).toBe(true)

        val btnRoot = JPanel(null).apply {
            setBounds(0, 0, 200, 100)
            isOpaque = false
        }
        val nestedWrapper = JPanel(null).apply {
            setBounds(0, 0, 200, 100)
            isOpaque = false
        }
        val btnImpl = SwingStyledButtonImpl()
        btnImpl.setBaseVisuals(
            com.nexustools.genericui.style.css.StyledVisualSpec(
                backgroundColor = RgbaColor(0, 0, 0, 0),
                borderWidthPx = 0f,
                backdropBlurPx = 8f,
                backdropFilter = com.nexustools.genericui.style.css.CssFilter.blur(
                    com.nexustools.genericui.style.css.CssLength.px(8)
                )
            )
        )
        btnImpl.nativeWidget.setBounds(0, 0, 200, 100)
        val resolvedBtn = btnImpl.resolveCurrentVisuals()
        expect(resolvedBtn.backdropBlurPx).toEqual(8f)
        expect(resolvedBtn.backdropFilter).toBeNotNull()
        expect(btnImpl.nativeWidget.getClientProperty("backdropBlurPx")).toEqual(8f)

        nestedWrapper.add(btnImpl.nativeWidget)
        btnRoot.add(nestedWrapper)
        btnRoot.add(splitPanel)

        val btnBmp = java.awt.image.BufferedImage(200, 100, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val bg2 = btnBmp.createGraphics()
        btnRoot.paint(bg2)
        bg2.dispose()
        val btnSeamRgb = btnBmp.getRGB(99, 50)
        val btnR = (btnSeamRgb ushr 16) and 0xFF
        val btnB = btnSeamRgb and 0xFF
        expect(btnB > 20).toBe(true)
        expect(btnR < 245).toBe(true)

        glassImpl.dispose()
        btnImpl.dispose()

    }

    it("swingFactoryServicesStyleEngineOverrideAndGlobalKeyDispatchWorkCleanly", timeoutMs = 10_000L) {
        val factory = SwingNativeFactory()
        expect(factory.backendTarget).toEqual(com.nexustools.genericui.enums.system.BackendTarget.Swing)
        expect(factory.unwrapHostFactory() === factory).toBe(true)
        expect(factory.supportsScreenWakeLock).toBe(true)
        expect(factory.supportsClipboardService).toBe(true)

        val wakeLock = factory.createScreenWakeLock()
        expect(wakeLock.isHeld).toBe(false)
        wakeLock.acquire("Swing Test", com.nexustools.genericui.system.WakeLockKind.SCREEN_BRIGHT)
        expect(wakeLock.isHeld).toBe(true)
        wakeLock.release()
        expect(wakeLock.isHeld).toBe(false)
        wakeLock.dispose()
        expect(wakeLock.isDisposed).toBe(true)

        val clipboard = factory.createClipboardService()
        clipboard.setText("GenericUI Swing Clipboard")
        expect(clipboard.getText()).toEqual("GenericUI Swing Clipboard")
        clipboard.clear()
        expect(clipboard.getText()).toBeNull()
        clipboard.dispose()
        expect(clipboard.isDisposed).toBe(true)

        val customRoot = SwingContainerImpl("custom-root", "div").apply {
            setAttribute("data-style-engine", "custom")
        }
        val nativeBoundary = SwingContainerImpl("native-boundary", "div").apply {
            setAttribute("data-style-engine", "native")
        }
        val innerButton = SwingButtonImpl()
        val outerButton = SwingButtonImpl()
        nativeBoundary.addChildNative(innerButton, -1)
        customRoot.addChildNative(nativeBoundary, -1)
        customRoot.addChildNative(outerButton, -1)

        expect(outerButton.isInCustomStyleEngineSubtree()).toBe(true)
        expect(innerButton.isInCustomStyleEngineSubtree()).toBe(false)

        var interceptedKey: String? = null
        val reg = com.nexustools.genericui.system.input.WindowInputHooks.addGlobalKeyInterceptor { ev ->
            interceptedKey = ev.key
            ev.key == "F9"
        }
        try {
            var localClicks = 0
            outerButton.setOnKeyDown { localClicks++ }
            val keyEv = java.awt.event.KeyEvent(
                outerButton.nativeWidget,
                java.awt.event.KeyEvent.KEY_PRESSED,
                System.currentTimeMillis(),
                0,
                java.awt.event.KeyEvent.VK_F9,
                java.awt.event.KeyEvent.CHAR_UNDEFINED
            )
            outerButton.nativeWidget.keyListeners.forEach { it.keyPressed(keyEv) }
            expect(interceptedKey).toEqual("F9")
            expect(localClicks).toEqual(0)
        } finally {
            reg.dispose()
        }
        customRoot.dispose()
    }
}
