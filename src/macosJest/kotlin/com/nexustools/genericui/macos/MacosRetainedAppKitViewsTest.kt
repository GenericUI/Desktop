@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.SplitDropdownButton
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.content.TableCell
import com.nexustools.genericui.component.content.TableColumn
import com.nexustools.genericui.component.content.TableRow
import com.nexustools.genericui.component.dock.DockPanel
import com.nexustools.genericui.component.form.ColorPicker
import com.nexustools.genericui.component.form.ComboBox
import com.nexustools.genericui.component.form.DatePicker
import com.nexustools.genericui.component.form.NumberField
import com.nexustools.genericui.component.form.SearchField
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.styled.StyledSlider
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.component.form.TimePicker
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.component.lazy.TreeView
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosDockPanelView
import com.nexustools.genericui.macos.impl.MacosScrollViewNativeImpl
import com.nexustools.genericui.macos.impl.MacosSplitDropdownView
import com.nexustools.genericui.macos.impl.MacosTextNativeImpl
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.cValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSAppearanceNameAqua
import platform.AppKit.NSBezelStyleGlass
import platform.AppKit.NSButton
import platform.AppKit.alignmentRectForFrame
import platform.AppKit.appearance
import platform.AppKit.NSColor
import platform.AppKit.NSColorWell
import platform.AppKit.NSComboBox
import platform.AppKit.NSDatePicker
import platform.AppKit.NSForegroundColorAttributeName
import platform.AppKit.NSGlassEffectView
import platform.AppKit.NSGlassEffectViewStyle
import platform.AppKit.NSOutlineView
import platform.AppKit.NSPopUpButton
import platform.AppKit.NSScrollView
import platform.AppKit.NSSearchField
import platform.AppKit.NSSecureTextField
import platform.AppKit.NSTableView
import platform.AppKit.NSTextField
import platform.Foundation.NSClassFromString
import platform.Foundation.NSMakePoint
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSThread
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private inline fun runOnMainThreadSync(crossinline block: () -> Unit) {
    if (NSThread.isMainThread) {
        block()
        return
    }
    var failure: Throwable? = null
    dispatch_sync(dispatch_get_main_queue()) {
        try {
            block()
        } catch (t: Throwable) {
            failure = t
        }
    }
    failure?.let { throw it }
}
private inline fun withMacosFactory(crossinline block: (MacosNativeFactory) -> Unit) {
    val factory = MacosNativeFactory()
    val prevFactory = GenericUI.activeFactory
    val prevApp = Application.current
    val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
    val prevVisual = MacosNativeWindowHost.visualTestMode
    Application.current = null
    MacosApplicationNativeImpl.interactiveMacosGuiEnabled = false
    MacosNativeWindowHost.visualTestMode = true
    GenericUI.initialize(factory)
    try {
        runOnMainThreadSync {
            block(factory)
        }
    } finally {
        runOnMainThreadSync {
            MacosNativeWindowHost.closeAllVisualWindows()
            GenericUiThreading.flushAllQueues()
        }
        MacosNativeWindowHost.visualTestMode = prevVisual
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
        Application.current = prevApp
        GenericUI.activeFactory = prevFactory
    }
}
private inline fun withAttachedWindow(
    factory: MacosNativeFactory,
    vararg components: AbstractComponent,
    block: (Window) -> Unit
) {
    val win = Window(title = "Retained AppKit View Host", initialSize = Size(480, 320))
    val root = Container()
    for (c in components) {
        root.addChild(c)
    }
    win.setContent(root)
    win.show(factory)
    try {
        block(win)
    } finally {
        win.close()
        win.dispose()
    }
}

@JestSuite
val macosRetainedAppKitViewsSuite: JestSuiteNode = jestSuite("MacosRetainedAppKitViewsTest") {

    it("buttonSwapsBetweenGenuineNsButtonAndBootstrapControl") {
        withMacosFactory { factory ->
                val root = Container()
                val button = Button("Save")
                root.addChild(button)
                val win = Window(title = "Button Swap", initialSize = Size(320, 120))
                win.setContent(root)
                win.show(factory)
                try {
                    val btnImpl = button.ensureNativeImpl() as MacosButtonNativeImpl
                    val btnHandle = btnImpl.nativeWidget
                    expect(btnImpl.isNativeDefaultButtonMode()).toBe(true)
                    expect(btnHandle.nsView is NSButton).toBe(true)
                    val rootView = (root.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                    expect(btnHandle.nsView!!.superview).toEqual(rootView)

                    button.bootstrap.type = BootstrapType.PRIMARY
                    expect(btnImpl.isNativeDefaultButtonMode()).toBe(false)
                    val primaryBtn = btnHandle.nsView as? NSButton
                    expect(primaryBtn).toBeNotNull(); if (primaryBtn == null) throw AssertionError("Expected primaryBtn to be non-null")
                    expect(primaryBtn.bezelColor).toBeNotNull()
                    expect(primaryBtn.superview).toEqual(rootView)

                    button.bootstrap.type = BootstrapType.NONE
                    button.outline = false
                    expect(btnImpl.isNativeDefaultButtonMode()).toBe(true)
                    val resetBtn = btnHandle.nsView as? NSButton
                    expect(resetBtn).toBeNotNull(); if (resetBtn == null) throw AssertionError("Expected resetBtn to be non-null")
                    expect(resetBtn.bezelColor).toBeNull()
                    expect(resetBtn.contentTintColor).toBeNull()
                    expect(resetBtn.superview).toEqual(rootView)
                } finally {
                    win.close()
                    win.dispose()
                }
            }
    }


    it("dropdownMountsNsPopUpButtonAndSplitDropdownFiresPrimaryAction") {
        withMacosFactory { factory ->
                val dropdown = DropdownButton("Actions")
                dropdown.setItems(listOf("open" to "Open", "save" to "Save"))

                var primaryClicks = 0
                val split = SplitDropdownButton("Build") { primaryClicks++ }
                split.setItems(listOf("clean" to "Clean Build"))

                withAttachedWindow(factory, dropdown, split) {
                    val dropHandle = dropdown.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
                    val pop = (dropHandle.nsView as? NSPopUpButton).also { expect(it).toBeNotNull() }!!
                    expect(pop.pullsDown).toBe(true)

                    val splitHandle = split.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
                    val splitView = (splitHandle.nsView as? MacosSplitDropdownView).also { expect(it).toBeNotNull() }!!
                    splitView.primaryButton.performClick(null)
                    expect(primaryClicks).toEqual(1)
                }
            }
    }


    it("selectSwapsBetweenNsPopUpButtonAndNsComboBox") {
        withMacosFactory { factory ->
                val select = Select()
                select.setOptions(listOf(SelectOption("a", "Alpha"), SelectOption("b", "Beta")))
                val combo = ComboBox()
                combo.setOptions(listOf(SelectOption("1", "One"), SelectOption("2", "Two")))

                withAttachedWindow(factory, select, combo) {
                    val handle = select.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
                    expect(handle.nsView is NSPopUpButton).toBe(true)

                    select.setAttribute("data-control-variant", "combobox")
                    expect(handle.nsView is NSComboBox).toBe(true)

                    val comboHandle = combo.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
                    expect(comboHandle.nsView is NSComboBox).toBe(true)
                }
            }
    }


    it("formInputVariantsMountAppropriateAppKitControls") {
        withMacosFactory { factory ->
                val datePicker = DatePicker()
                val timePicker = TimePicker()
                val colorPicker = ColorPicker()
                val searchField = SearchField()
                val numberField = NumberField()
                val passwordField = TextField(passwordMode = true)
                val multilineField = TextField(multilineMode = true)
                val textField = TextField()

                withAttachedWindow(
                    factory,
                    datePicker,
                    timePicker,
                    colorPicker,
                    searchField,
                    numberField,
                    passwordField,
                    multilineField,
                    textField
                ) {
                    expect((datePicker.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSDatePicker).toBe(true)
                    expect((timePicker.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSDatePicker).toBe(true)
                    expect((colorPicker.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSColorWell).toBe(true)
                    expect((searchField.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSSearchField).toBe(true)
                    expect((numberField.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).toBeNotNull()
                    expect((passwordField.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSSecureTextField).toBe(true)
                    expect((multilineField.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSScrollView).toBe(true)
                    expect((textField.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSTextField).toBe(true)
                }
            }
    }


    it("semanticContainersResolveSurfacesWhilePlainContainersStayTransparent") {
        withMacosFactory { factory ->
                val plain = HStack()
                val cardNone = Card().apply {
                    style.backgroundColor = RgbaColor(230, 10, 20, 255)
                    style.borderColor = RgbaColor(10, 230, 20, 255)
                }
                val card = Card().apply {
                    bootstrap.type = BootstrapType.INFO
                    style.backgroundColor = RgbaColor(230, 10, 20, 255)
                }
                val badgeText = Text("NEW", paragraph = false, classPrefix = "badge bg-primary rounded-pill")
                val badgeComponent = Badge("BETA", type = BootstrapType.INFO, pill = true)

                withAttachedWindow(factory, plain, cardNone, card, badgeText, badgeComponent) {
                    val plainImpl = plain.ensureNativeImpl() as MacosContainerNativeImpl
                    expect(plainImpl.resolveSemanticSurfaceSpec(darkTheme = true)).toBeNull()
                    val plainView = (plainImpl.nativeWidget as MacosViewHandle).nsView as MacosContainerView
                    expect(plainView.surfaceSupport.activeSurfaceSpec.backgroundColor).toBeNull()

                    val cardNoneImpl = cardNone.ensureNativeImpl() as MacosContainerNativeImpl
                    val cardImpl = card.ensureNativeImpl() as MacosContainerNativeImpl
                    expect(cardImpl.resolveSemanticSurfaceSpec(darkTheme = true)).toBeNotNull()
                    val isMacos26Glass = NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
                        cValue<NSOperatingSystemVersion> {
                            majorVersion = 26
                            minorVersion = 0
                            patchVersion = 0
                        }
                    ) && NSClassFromString("NSGlassEffectView") != null
                    if (isMacos26Glass) {
                        val noneGlass = (cardNoneImpl.nativeWidget as MacosViewHandle).nsView as? NSGlassEffectView
                        expect(noneGlass).toBeNotNull()
                        expect(noneGlass?.style).toEqual(NSGlassEffectViewStyle.NSGlassEffectViewStyleRegular)
                        expect(noneGlass?.cornerRadius).toEqual(12.0)
                        expect(noneGlass?.tintColor).toBeNull()

                        val infoGlass = (cardImpl.nativeWidget as MacosViewHandle).nsView as? NSGlassEffectView
                        expect(infoGlass).toBeNotNull()
                        expect(infoGlass?.style).toEqual(NSGlassEffectViewStyle.NSGlassEffectViewStyleRegular)
                        expect(infoGlass?.cornerRadius).toEqual(12.0)
                        expect(infoGlass?.tintColor).toBeNotNull()

                        // Inside custom style engine subtree (Alien), Card yields to full CSS skinning
                        card.setAttribute("data-style-engine", "custom")
                        val customView = (cardImpl.nativeWidget as MacosViewHandle).nsView as? MacosContainerView
                        expect(customView).toBeNotNull()
                        expect(customView?.surfaceSupport?.activeSurfaceSpec?.backgroundColor)
                            .toEqual(RgbaColor(230, 10, 20, 255))
                    }

                    val badgeTextImpl = badgeText.ensureNativeImpl() as MacosTextNativeImpl
                    expect(badgeTextImpl.isBadgeRole()).toBe(true)
                    expect((badgeTextImpl.nativeWidget as MacosViewHandle).nsView is com.nexustools.genericui.macos.impl.MacosBadgeView).toBe(true)

                    val badgeCompImpl = badgeComponent.ensureNativeImpl() as MacosTextNativeImpl
                    expect(badgeCompImpl.isBadgeRole()).toBe(true)
                    expect((badgeCompImpl.nativeWidget as MacosViewHandle).nsView is com.nexustools.genericui.macos.impl.MacosBadgeView).toBe(true)
                }
            }
    }


    it("pointerEventsNoneOverlayPassesClicksToChildAndRendersScreenshot") {
        withMacosFactory { factory ->
                MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
                val window = Window(title = "Retained AppKit", initialSize = Size(400, 260))

                var childClicks = 0
                val rootLayer = LayeredContainer()
                val backdropBg = StyledContainer().apply {
                    style.backgroundColor = RgbaColor(45, 95, 210, 255)
                }
                val glassOverlay = StyledContainer().apply {
                    style.apply {
                        pointerEvents = com.nexustools.genericui.enums.css.CssPointerEvents.NONE
                        backgroundColor = RgbaColor(20, 24, 34, 140)
                        borderColor = RgbaColor(255, 255, 255, 90)
                        borderWidth = com.nexustools.genericui.style.css.CssEdgeLengths.all(CssLength.px(1f))
                        borderRadius = com.nexustools.genericui.style.css.CssCornerRadii.px(12f)
                        backdropFilter = CssFilter(
                            blur = CssLength.px(6f),
                            saturate = 1.4f,
                            brightness = 1.1f
                        )
                    }
                }
                val innerButton = StyledButton("Tap").apply {
                    style.width = CssLength.px(120f)
                    style.height = CssLength.px(44f)
                    onClick = { childClicks++ }
                }
                glassOverlay.addChild(innerButton)
                rootLayer.addFillLayer(backdropBg, zIndex = 0)
                rootLayer.addLayer(
                    glassOverlay,
                    LayerConstraint.fill(zIndex = 10, passThroughPointerEvents = true)
                )

                window.setContent(rootLayer)
                window.show(factory)

                val winImpl = window.ensureNativeImpl() as MacosWindowNativeImpl
                MacosNativeWindowHost.flushPendingDisplay()

                val rootView = ((winImpl.nativeWidget as MacosViewHandle).nsView as? MacosWindowRootView).also { expect(it).toBeNotNull() }!!
                // Click on the glassOverlay empty area -> must NOT match glassOverlay directly because pointerEventsEnabled = false.
                val glassView = (glassOverlay.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                val hitOnEmptyGlass = rootView.hitTestClientPoint(340.0, 210.0)
                expect(hitOnEmptyGlass).not.toEqual(glassView)

                // Child StyledButton inside pointer-events: none container MUST still be clickable!
                val btnView = (innerButton.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                val btnCenterInRoot = btnView.bounds.useContents {
                    rootView.convertPoint(
                        NSMakePoint(origin.x + size.width * 0.5, origin.y + size.height * 0.5),
                        fromView = btnView
                    )
                }
                val (hitX, hitY) = btnCenterInRoot.useContents { x to y }
                val hitOnChild = rootView.hitTestClientPoint(hitX, hitY)
                expect(hitOnChild).toEqual(btnView)
                MacosNativeWindowHost.simulateMouseClick(hitX.toFloat(), hitY.toFloat())
                GenericUiThreading.flushAllQueues()
                expect(childClicks).toEqual(1)

                val screenshot = MacosNativeWindowHost.captureWindowScreenshot(winImpl, 400, 260)
                expect(screenshot).toBeNotNull(); if (screenshot == null) throw AssertionError("Expected screenshot to be non-null")
                expect(screenshot.width).toEqual(400)
                expect(screenshot.height).toEqual(260)
            }
    }


    it("lazyListTableTreeViewTabContainerDockPanelAndPopoverMountGenuineAppKitViews") {
        withMacosFactory { factory ->
                val lazy = LazyList()
                val table = Table().apply {
                    setColumns(listOf(TableColumn("name", "Name"), TableColumn("role", "Role")))
                    setRows(
                        listOf(
                            TableRow("r1", listOf(TableCell("Ada"), TableCell("Engineer"))),
                            TableRow("r2", listOf(TableCell("Grace"), TableCell("Admiral")))
                        )
                    )
                }
                val tree = TreeView<String>().apply {
                    setRootNodes(listOf(TreeNode("r1", "Root", children = mutableListOf(TreeNode("c1", "Child")))))
                }
                val tabs = TabContainer().apply {
                    addTab(Tab("Overview"), Text("Overview body"))
                    addTab(Tab("Settings"), Text("Settings body"))
                }
                val dockPanel = DockPanel("inspector", "Inspector")
                val anchor = Button("Anchor")
                val popover = Popover(title = "Details").apply {
                    addChild(Text("Hello Popover"))
                }

                withAttachedWindow(factory, lazy, table, tree, tabs, dockPanel, anchor) {
                    val lazyScroll = (lazy.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? NSScrollView
                    expect(lazyScroll).toBeNotNull(); if (lazyScroll == null) throw AssertionError("Expected lazyScroll to be non-null")

                    val tableScroll = (table.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? NSScrollView
                    expect(tableScroll).toBeNotNull(); if (tableScroll == null) throw AssertionError("Expected tableScroll to be non-null")
                    expect(tableScroll.documentView is NSTableView).toBe(true)

                    val treeScroll = (tree.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? NSScrollView
                    expect(treeScroll).toBeNotNull(); if (treeScroll == null) throw AssertionError("Expected treeScroll to be non-null")
                    expect(treeScroll.documentView is NSOutlineView).toBe(true)

                    val tabsView = (tabs.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView
                    expect(tabsView).toBeNotNull(); if (tabsView == null) throw AssertionError("Expected tabsView to be non-null")
                    expect(tabsView.subviews.size >= 2).toBe(true)

                    val dockView = (dockPanel.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? MacosDockPanelView
                    expect(dockView).toBeNotNull(); if (dockView == null) throw AssertionError("Expected dockView to be non-null")
                    expect(dockView.titleField.stringValue).toEqual("Inspector")

                    anchor.ensureNativeImpl()
                    popover.showAnchored(anchor)
                    expect(popover.isVisible).toBe(true)
                    popover.hide()
                    expect(popover.isVisible).toBe(false)
                }
            }
    }


    it("windowShouldCloseRespectsVetoAndNeverDoubleClosesOrCrashesOffMainThread") {
        withMacosFactory { factory ->
                MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
                val rootVeto = Container().apply { addChild(Text("Veto Test")) }
                val winVeto = Window(title = "Veto Window", initialSize = Size(320, 200))
                var allowClose = false
                winVeto.setOnWindowCloseRequested { allowClose }
                winVeto.setContent(rootVeto)
                winVeto.show(factory)

                val implVeto = winVeto.ensureNativeImpl() as MacosWindowNativeImpl
                val keyVeto = implVeto.nativeWidget.nativePointer
                expect(MacosNativeWindowHost.onNativeWindowShouldClose(keyVeto, isDialog = false)).toBe(false)
                expect(implVeto.isDisposed).toBe(false)
                expect(MacosNativeWindowHost.activeNsWindow).toBeNotNull()

                allowClose = true
                expect(MacosNativeWindowHost.onNativeWindowShouldClose(keyVeto, isDialog = false)).toBe(false)
                expect(implVeto.isDisposed).toBe(true)

                // Repeated close or off-main-thread syncWindowSize / view dispose must safely defer without throwing or trapping
                val root2 = Container().apply {
                    val childBtn = Button("Child")
                    addChild(childBtn)
                }
                val win2 = Window(title = "OffMain Dispose", initialSize = Size(360, 220))
                win2.setContent(root2)
                win2.show(factory)
                val impl2 = win2.ensureNativeImpl() as MacosWindowNativeImpl

                val group = platform.darwin.dispatch_group_create()
                val bgQueue = platform.darwin.dispatch_get_global_queue(0L, 0uL)
                platform.darwin.dispatch_group_async(group, bgQueue) {
                    impl2.setWindowSize(Size(420, 260))
                    root2.dispose()
                    win2.dispose()
                }
                val mark = kotlin.time.TimeSource.Monotonic.markNow()
                while (platform.darwin.dispatch_group_wait(group, platform.darwin.DISPATCH_TIME_NOW) != 0L &&
                    mark.elapsedNow().inWholeMilliseconds < 2000L
                ) {
                    MacosNativeWindowHost.pumpVisualWindowEvents(16L)
                }
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                expect(impl2.isDisposed).toBe(true)
            }
    }


    it("autoSizedPaddedStyledContainerMeasuresWithoutChromeDoubleCounting") {
        withMacosFactory { factory ->
                MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
                val innerBox = StyledContainer().apply {
                    style.width = CssLength.px(32f)
                    style.height = CssLength.px(32f)
                }
                val pill = StyledContainer().apply {
                    style.display = com.nexustools.genericui.enums.css.CssDisplay.INLINE_FLEX
                    style.flexDirection = com.nexustools.genericui.enums.bootstrap.FlexDirection.ROW
                    style.height = CssLength.px(40f)
                    style.padding = com.nexustools.genericui.style.css.CssEdgeLengths(
                        top = CssLength.px(3f),
                        right = CssLength.px(4f),
                        bottom = CssLength.px(3f),
                        left = CssLength.px(4f)
                    )
                    style.borderWidth = com.nexustools.genericui.style.css.CssEdgeLengths.all(CssLength.px(1f))
                    addChild(innerBox)
                }
                val sibling = StyledContainer().apply {
                    style.width = CssLength.px(60f)
                    style.height = CssLength.px(40f)
                }
                val row = HStack(gapPx = 8).apply {
                    addChild(pill)
                    addChild(sibling)
                }
                val root = Container().apply { addChild(row) }
                val win = Window(title = "Chrome Measure", initialSize = Size(320, 120))
                win.setContent(root)
                win.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(64L)

                val pillBounds = pill.getBounds()
                val siblingBounds = sibling.getBounds()
                expect(pillBounds.width).toEqual(42)
                expect(pillBounds.height).toEqual(40)
                expect(siblingBounds.x).toEqual(pillBounds.right + 8)
                win.dispose()
            }
    }


    it("childZIndexOrdersSubviewsAndCoreAnimationLayers") {
        withMacosFactory { factory ->
                MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
                val track = StyledContainer().apply {
                    style.position = com.nexustools.genericui.enums.css.CssPosition.ABSOLUTE
                    style.left = CssLength.px(0f)
                    style.top = CssLength.px(0f)
                    style.width = CssLength.px(100f)
                    style.height = CssLength.px(10f)
                    style.zIndex = 1
                }
                val progress = StyledContainer().apply {
                    style.position = com.nexustools.genericui.enums.css.CssPosition.ABSOLUTE
                    style.left = CssLength.px(0f)
                    style.top = CssLength.px(0f)
                    style.width = CssLength.px(40f)
                    style.height = CssLength.px(10f)
                    style.zIndex = 3
                }
                val knob = StyledContainer().apply {
                    style.position = com.nexustools.genericui.enums.css.CssPosition.ABSOLUTE
                    style.left = CssLength.px(35f)
                    style.top = CssLength.px(0f)
                    style.width = CssLength.px(10f)
                    style.height = CssLength.px(10f)
                    style.zIndex = 4
                }
                // Appended last intentionally (mirroring SeekBar.preloadSegment) with z-index=2
                val preload = StyledContainer().apply {
                    style.position = com.nexustools.genericui.enums.css.CssPosition.ABSOLUTE
                    style.left = CssLength.px(0f)
                    style.top = CssLength.px(0f)
                    style.width = CssLength.px(80f)
                    style.height = CssLength.px(10f)
                    style.zIndex = 2
                }
                val sliderHost = StyledContainer().apply {
                    style.position = com.nexustools.genericui.enums.css.CssPosition.RELATIVE
                    style.width = CssLength.px(100f)
                    style.height = CssLength.px(10f)
                    addChild(track)
                    addChild(progress)
                    addChild(knob)
                    addChild(preload)
                }
                val root = Container().apply { addChild(sliderHost) }
                val win = Window(title = "ZIndex Order", initialSize = Size(180, 80))
                win.setContent(root)
                win.show(factory)
                MacosNativeWindowHost.pumpVisualWindowEvents(64L)

                val hostView = (sliderHost.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                val trackView = (track.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                val preloadView = (preload.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                val progressView = (progress.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
                val knobView = (knob.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!

                val subviews = hostView.subviews
                val idxTrack = subviews.indexOf(trackView)
                val idxPreload = subviews.indexOf(preloadView)
                val idxProgress = subviews.indexOf(progressView)
                val idxKnob = subviews.indexOf(knobView)
                expect(idxTrack in 0 until idxPreload && idxPreload < idxProgress && idxProgress < idxKnob).toBe(true)
                expect((trackView.layer?.zPosition ?: -999.0) < (preloadView.layer?.zPosition ?: -999.0) &&
                        (preloadView.layer?.zPosition ?: -999.0) < (progressView.layer?.zPosition ?: -999.0) &&
                        (progressView.layer?.zPosition ?: -999.0) < (knobView.layer?.zPosition ?: -999.0)).toBe(true)
                win.dispose()
            }
    }


    it("styledSliderKnobDragsViaPointerDragManagerAndUsesPointerCursor") {
        withMacosFactory { factory ->
                MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
                val slider = StyledSlider(min = 0.0, max = 100.0, value = 100.0, step = 1.0)
                val css = CssStyleSheet.parse(
                    """
                    .styled-slider {
                        position: relative;
                        width: 200px;
                        height: 24px;
                        cursor: pointer;
                    }
                    .styled-slider-track {
                        position: absolute;
                        top: 50%;
                        left: 0;
                        right: 0;
                        height: 4px;
                        transform: translate(0, -50%);
                        z-index: 1;
                        cursor: pointer;
                    }
                    .styled-slider-progress {
                        position: absolute;
                        top: 50%;
                        left: 0;
                        height: 4px;
                        transform: translate(0, -50%);
                        pointer-events: none;
                        z-index: 3;
                    }
                    .styled-slider-knob {
                        position: absolute;
                        top: 50%;
                        width: 14px;
                        height: 14px;
                        transform: translate(-50%, -50%);
                        z-index: 4;
                        cursor: pointer;
                    }
                    """.trimIndent()
                )
                val root = Container().apply {
                    style.padding = com.nexustools.genericui.style.css.CssEdgeLengths.px(24f)
                    addChild(slider)
                }
                val win = Window(title = "StyledSlider Knob Drag", initialSize = Size(300, 100))
                win.setContent(root)
                win.show(factory)
                root.applyStyleSheet(css)
                MacosNativeWindowHost.pumpVisualWindowEvents(64L)
                GenericUiThreading.flushAllQueues()

                val sliderImpl = slider.ensureNativeImpl() as MacosStyledContainerNativeImpl
                val sliderBounds = slider.getBounds()
                expect(sliderBounds.width).toEqual(200)
                expect(sliderImpl.nativeWidget.attributes["cursor"]).toEqual("pointer")

                val knobHandle = sliderImpl.nativeWidget.children[2] as MacosViewHandle
                val knobView = knobHandle.nsView as? MacosStyledButtonControl
                expect(knobView).toBeNotNull(); if (knobView == null) throw AssertionError("Expected knobView to be non-null")
                expect(knobHandle.attributes["cursor"]).toEqual("pointer")
                expect(MacosCursorTranslator.resolveCursor(knobHandle.attributes["cursor"] as? String)).toEqual("pointer" to platform.AppKit.NSCursor.pointingHandCursor)

                val rootView = MacosNativeWindowHost.activeNsWindow!!.contentView as MacosWindowRootView
                // At 100%, the right half of knobButton overflows sliderBounds.right — hitTest MUST still hit knobView!
                val knobRightEdgeX = sliderBounds.right + 4.0
                val knobMidY = sliderBounds.y + sliderBounds.height / 2.0
                val hitRight = rootView.hitTestClientPoint(knobRightEdgeX, knobMidY)
                expect(
                    isSameObjcObject(hitRight, knobView) ||
                        isSameObjcObject(hitRight, knobView.foregroundView) ||
                        isSameObjcObject(hitRight?.superview, knobView)
                ).toBe(true)

                // Drag knob from 100% left by 100px -> ~50% via PointerDragManager
                MacosNativeWindowHost.simulateMouseDrag(
                    fromX = (sliderBounds.right + 3).toFloat(),
                    fromY = knobMidY.toFloat(),
                    toX = (sliderBounds.right + 3 - 100).toFloat(),
                    toY = knobMidY.toFloat(),
                    steps = 5
                )
                GenericUiThreading.flushAllQueues()
                expect(slider.value in 44.0..56.0).toBe(true)
                expect(slider.isScrubbing).toBe(false)
                expect(PointerDragManager.isDragging).toBe(false)

                // Move to 0%, verify overflowing left edge hits knobView and drags smoothly back to ~50%
                slider.value = 0.0
                GenericUiThreading.flushAllQueues()
                MacosNativeWindowHost.pumpVisualWindowEvents(32L)
                val knobLeftEdgeX = sliderBounds.x - 4.0
                val hitLeft = rootView.hitTestClientPoint(knobLeftEdgeX, knobMidY)
                expect(
                    isSameObjcObject(hitLeft, knobView) ||
                        isSameObjcObject(hitLeft, knobView.foregroundView) ||
                        isSameObjcObject(hitLeft?.superview, knobView)
                ).toBe(true)

                MacosNativeWindowHost.simulateMouseDrag(
                    fromX = (sliderBounds.x - 3).toFloat(),
                    fromY = knobMidY.toFloat(),
                    toX = (sliderBounds.x - 3 + 100).toFloat(),
                    toY = knobMidY.toFloat(),
                    steps = 5
                )
                GenericUiThreading.flushAllQueues()
                expect(slider.value in 44.0..56.0).toBe(true)
                expect(slider.isScrubbing).toBe(false)
                expect(PointerDragManager.isDragging).toBe(false)
                win.dispose()
            }
    }

    it("macos26LiquidGlassScrollUnderlapLayersScrollViewUnderFloatingGlassButtonAndTabBar") {
        val isMacos26OrLater = NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
            cValue<NSOperatingSystemVersion> {
                majorVersion = 26
                minorVersion = 0
                patchVersion = 0
            }
        ) && NSClassFromString("NSGlassEffectView") != null
        if (!isMacos26OrLater) return@it

        withMacosFactory { factory ->
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
            val scrollContent = VStack(gapPx = 8).apply {
                for (i in 1..20) {
                    addChild(Text("Row $i").apply {
                        style.height = CssLength.px(32f)
                    })
                }
            }
            val scrollView = ScrollView().apply {
                style.flexGrow = 1f
                addChild(scrollContent)
            }
            val logOutButton = Button("LOG OUT")
            val pageVStack = VStack().apply {
                style.height = CssLength.percent(100f)
                addChild(scrollView)
                addChild(logOutButton)
            }
            val tabs = TabContainer(tabPosition = TabPosition.BOTTOM).apply {
                style.width = CssLength.percent(100f)
                style.flexGrow = 1f
                addTab(Tab(title = "Account"), pageVStack)
            }
            val rootHost = VStack().apply {
                style.width = CssLength.percent(100f)
                style.height = CssLength.percent(100f)
                addChild(tabs, 1f)
            }
            val win = Window(title = "Liquid Glass Scroll Underlap", initialSize = Size(360, 480))
            win.setContent(rootHost)
            win.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(64L)
            GenericUiThreading.flushAllQueues()

            val tabImpl = tabs.ensureNativeImpl() as MacosTabContainerNativeImpl
            val tabView = (tabImpl.nativeWidget as MacosViewHandle).nsView as MacosTabContainerView
            val glassStrip = tabView.glassStripView
            expect(glassStrip).toBeNotNull()
            expect(glassStrip!!.style).toBe(NSGlassEffectViewStyle.NSGlassEffectViewStyleRegular)

            val tabBounds = tabView.bounds.useContents { size.width to size.height }
            val hostHeight = tabView.contentHostView.frame.useContents { size.height }
            expect(hostHeight).toBe(tabBounds.second)

            val tabSubviews = tabView.subviews
            val idxHost = tabSubviews.indexOf(tabView.contentHostView)
            val idxStrip = tabSubviews.indexOf(glassStrip)
            expect(idxHost >= 0 && idxStrip > idxHost).toBe(true)

            val vstackImpl = pageVStack.ensureNativeImpl() as MacosContainerNativeImpl
            val vstackView = vstackImpl.containerView!!
            val vstackH = vstackView.bounds.useContents { size.height }

            val scrollImpl = scrollView.ensureNativeImpl() as MacosScrollViewNativeImpl
            val sv = scrollImpl.nativeWidget.nsView as NSScrollView
            val btnImpl = logOutButton.ensureNativeImpl() as MacosButtonNativeImpl
            val btnView = btnImpl.nativeWidget.nsView as NSButton

            expect(btnView.bezelStyle).toBe(NSBezelStyleGlass)
            val svFrameBottom = sv.frame.useContents { origin.y + size.height }
            val btnHeight = btnView.alignmentRectForFrame(btnView.frame).useContents { size.height }
            val btnTop = btnView.alignmentRectForFrame(btnView.frame).useContents { origin.y }
            val stripHeight = glassStrip.frame.useContents { size.height }

            expect(svFrameBottom >= vstackH - 1.0).toBe(true)
            expect(svFrameBottom > btnTop).toBe(true)

            val vstackSubviews = vstackView.subviews
            val idxSv = vstackSubviews.indexOf(sv)
            val idxBtn = vstackSubviews.indexOf(btnView)
            expect(idxSv >= 0 && idxBtn > idxSv).toBe(true)

            expect(sv.automaticallyAdjustsContentInsets()).toBe(false)
            val insetBottom = sv.contentInsets.useContents { bottom }
            val scrollerBottom = sv.scrollerInsets.useContents { bottom }
            expect(insetBottom >= btnHeight + stripHeight - 1.0).toBe(true)
            expect(scrollerBottom >= btnHeight + stripHeight - 1.0).toBe(true)
            expect(sv.hasVerticalScroller()).toBe(true)

            val hit = btnView.alignmentRectForFrame(btnView.frame).useContents {
                vstackView.hitTest(NSMakePoint(origin.x + size.width * 0.5, origin.y + size.height * 0.5))
            }
            expect(hit != null && (hit === btnView || hit.isDescendantOf(btnView))).toBe(true)
            win.dispose()
        }
    }

    it("darkModeFilledSemanticButtonResolvesDarkForegroundAndSetsAquaAppearanceWhenLightFilled") {
        withMacosFactory { factory ->
            val root = Container()
            val darkFillBtn = Button("Dark Fill").apply {
                bootstrap.type = BootstrapType.DARK
            }
            val primaryFillBtn = Button("Primary Fill").apply {
                bootstrap.type = BootstrapType.PRIMARY
            }
            val outlineBtn = Button("Outline").apply {
                bootstrap.type = BootstrapType.DARK
                outline = true
            }
            root.addChild(darkFillBtn)
            root.addChild(primaryFillBtn)
            root.addChild(outlineBtn)

            val win = Window(title = "Dark Mode Filled Button", initialSize = Size(360, 160))
            win.setContent(root)
            win.show(factory)
            val rootHandle = root.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
            rootHandle.attributes["darkTheme"] = true
            root.onThemeChanged()
            try {
                val darkBtnImpl = darkFillBtn.ensureNativeImpl() as MacosButtonNativeImpl
                val darkNsBtn = darkBtnImpl.nativeWidget.nsView as NSButton
                val expectedDarkFg = BootstrapColorPalette.resolveForegroundOn(BootstrapType.DARK, darkMode = true)
                expect(expectedDarkFg.r < 80 && expectedDarkFg.g < 80 && expectedDarkFg.b < 80).toBe(true)

                val tintColor = darkNsBtn.contentTintColor
                expect(tintColor).toBeNotNull()
                val actualTint = MacosAppKitAppearance.toRgbaColor(tintColor!!)
                expect(actualTint.r < 80 && actualTint.g < 80 && actualTint.b < 80).toBe(true)

                val attrFg = darkNsBtn.attributedTitle
                    .attributesAtIndex(0uL, effectiveRange = null)[NSForegroundColorAttributeName] as? NSColor
                expect(attrFg).toBeNotNull()
                val actualAttrFg = MacosAppKitAppearance.toRgbaColor(attrFg!!)
                expect(actualAttrFg.r < 80 && actualAttrFg.g < 80 && actualAttrFg.b < 80).toBe(true)

                if (darkNsBtn.bezelStyle == NSBezelStyleGlass) {
                    expect(darkNsBtn.appearance()?.name).toEqual(NSAppearanceNameAqua)
                }

                val primaryNsBtn = (primaryFillBtn.ensureNativeImpl() as MacosButtonNativeImpl).nativeWidget.nsView as NSButton
                val expectedPrimaryFg = BootstrapColorPalette.resolveForegroundOn(BootstrapType.PRIMARY, darkMode = true)
                expect(MacosAppKitAppearance.toRgbaColor(primaryNsBtn.contentTintColor!!)).toEqual(expectedPrimaryFg)
                expect(primaryNsBtn.appearance()).toBeNull()

                val outlineNsBtn = (outlineBtn.ensureNativeImpl() as MacosButtonNativeImpl).nativeWidget.nsView as NSButton
                expect(outlineNsBtn.appearance()).toBeNull()

                darkFillBtn.bootstrap.type = BootstrapType.NONE
                expect(darkNsBtn.appearance()).toBeNull()
                expect(darkNsBtn.contentTintColor).toBeNull()
            } finally {
                win.close()
                win.dispose()
            }
        }
    }
}
