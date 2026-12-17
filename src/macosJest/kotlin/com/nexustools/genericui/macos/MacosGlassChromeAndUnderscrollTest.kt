@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.lazy.LazyGrid
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.navigation.Navbar
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.bootstrap.BootstrapHeight
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.ui.GlassSurfaceStyle
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosLazyGridNativeImpl
import com.nexustools.genericui.macos.impl.MacosLazyListNativeImpl
import com.nexustools.genericui.macos.impl.MacosScrollViewNativeImpl
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.policy.StyleEngineMode
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.window.TitleBar
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.useContents
import platform.AppKit.NSGlassEffectView
import platform.AppKit.NSGlassEffectViewStyle
import platform.AppKit.NSScrollView
import platform.AppKit.NSView
import platform.AppKit.NSWindowStyleMaskFullSizeContentView
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSThread
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync

private inline fun runOnMainSync(crossinline block: () -> Unit) {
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

private inline fun withMacosGlassTestHost(crossinline block: (MacosNativeFactory) -> Unit) {
    val factory = MacosNativeFactory()
    val prevFactory = GenericUI.activeFactory
    val prevApp = Application.current
    val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
    val prevVisual = MacosNativeWindowHost.visualTestMode
    Application.current = null
    MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
    MacosNativeWindowHost.visualTestMode = true
    GenericUI.initialize(factory)
    try {
        runOnMainSync {
            block(factory)
        }
    } finally {
        runOnMainSync {
            MacosNativeWindowHost.closeAllVisualWindows()
            GenericUiThreading.flushAllQueues()
        }
        MacosNativeWindowHost.visualTestMode = prevVisual
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
        Application.current = prevApp
        GenericUI.activeFactory = prevFactory
    }
}

private class TestUnderscrollView(
    frameRect: kotlinx.cinterop.CValue<platform.Foundation.NSRect> = NSMakeRect(0.0, 0.0, 100.0, 100.0)
) : NSView(frameRect) {
    override fun isFlipped(): Boolean = true
}

private class TestUnderscrollNativeImpl(
    nativeWidget: MacosViewHandle
) : DesktopBaseNativeImpl<MacosViewHandle>(nativeWidget, "custom-underscroll") {

    var lastTopPx: Float = -1f
    var lastBottomPx: Float = -1f
    var lastLeftPx: Float = -1f
    var lastRightPx: Float = -1f
    var callbackCount: Int = 0
    private val view = TestUnderscrollView()

    init {
        nativeWidget.nsView = view
        nativeWidget.viewMaterializer = { view }
    }

    override val participatesInGlassUnderscroll: Boolean
        get() = true

    override fun onAutoGlassContentInsetsChanged(
        topPx: Float,
        bottomPx: Float,
        leftPx: Float,
        rightPx: Float
    ) {
        lastTopPx = topPx
        lastBottomPx = bottomPx
        lastLeftPx = leftPx
        lastRightPx = rightPx
        callbackCount++
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        MacosAppKitDispatch.applyFrameAndTransform(
            view = view,
            bounds = rect,
            transform = nativeWidget.cssTransform,
            useAlignmentRectExpansion = false,
            knownHandle = nativeWidget
        )
    }
}

private class TestUnderscrollComponent : AbstractComponent() {
    var createdImpl: TestUnderscrollNativeImpl? = null
        private set

    init {
        htmlTag = "genericui:custom-underscroll"
    }

    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> =
        TestUnderscrollNativeImpl(MacosViewHandle("TestUnderscrollView")).also {
            createdImpl = it
        }
}

@JestSuite
val macosGlassChromeAndUnderscrollSuite: JestSuiteNode = jestSuite("MacosGlassChromeAndUnderscrollTest") {

    it("setGlassSurfaceAppearanceCreatesNsGlassEffectViewAndRespectsStyleEngineCustom") {
        if (!MacosCardNativeImpl.isMacos26GlassSupported()) return@it

        withMacosGlassTestHost { factory ->
            val childLabel = Text("Glass Chrome Label")
            val containerBar = Container().apply {
                style.width = CssLength.px(240)
                style.height = CssLength.px(44)
                glassSurfaceStyle = GlassSurfaceStyle.REGULAR
                glassSurfaceCornerRadiusPx = 999f
                isFloatingGlassChrome = true
                addChild(childLabel)
            }

            val styledBar = StyledContainer().apply {
                style.width = CssLength.px(200)
                style.height = CssLength.px(40)
                glassSurfaceStyle = GlassSurfaceStyle.CLEAR
                glassSurfaceCornerRadiusPx = 10f
                isFloatingGlassChrome = true
                addChild(Text("Styled Glass"))
            }

            val pillBtn = StyledButton("Switch").apply {
                style.width = CssLength.px(44)
                style.height = CssLength.px(44)
                glassSurfaceStyle = GlassSurfaceStyle.REGULAR
                glassSurfaceCornerRadiusPx = 999f
                isFloatingGlassChrome = true
            }

            val root = VStack().apply {
                addChild(containerBar)
                addChild(styledBar)
                addChild(pillBtn)
            }
            val win = Window(title = "Glass Backdrop Test", initialSize = Size(480, 320))
            win.setContent(root)
            win.show(factory)
            GenericUiThreading.flushAllQueues()

            val containerImpl = containerBar.ensureNativeImpl() as MacosContainerNativeImpl
            val containerNsView = containerImpl.containerView!!
            val containerGlass = containerNsView.subviews.filterIsInstance<NSGlassEffectView>().firstOrNull()
            expect(containerGlass).toBeNotNull()
            expect(containerGlass!!.style).toEqual(NSGlassEffectViewStyle.NSGlassEffectViewStyleRegular)
            expect(containerGlass.cornerRadius).toEqual(22.0)
            expect(containerImpl.isFloatingGlassChrome).toBe(true)

            val labelNsView = (childLabel.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
            val idxGlass = containerNsView.subviews.indexOf(containerGlass)
            val idxLabel = containerNsView.subviews.indexOf(labelNsView)
            expect(idxGlass >= 0 && idxLabel > idxGlass).toBe(true)

            // Non-interactive glass backdrop must never steal hitTest
            val hitOnBar = containerNsView.hitTest(NSMakePoint(10.0, 10.0))
            expect(hitOnBar == null || hitOnBar !== containerGlass).toBe(true)

            val styledImpl = styledBar.ensureNativeImpl() as MacosStyledContainerNativeImpl
            val styledNsView = (styledImpl.nativeWidget as MacosViewHandle).nsView as MacosStyledContainerView
            val styledGlass = styledNsView.subviews.filterIsInstance<NSGlassEffectView>().firstOrNull()
            expect(styledGlass).toBeNotNull()
            expect(styledGlass!!.style).toEqual(NSGlassEffectViewStyle.NSGlassEffectViewStyleClear)
            expect(styledGlass.cornerRadius).toEqual(10.0)

            val btnImpl = pillBtn.ensureNativeImpl() as MacosStyledButtonNativeImpl
            val btnNsView = (btnImpl.nativeWidget as MacosViewHandle).nsView as MacosStyledButtonControl
            val btnGlass = btnNsView.subviews.filterIsInstance<NSGlassEffectView>().firstOrNull()
            expect(btnGlass).toBeNotNull()
            expect(btnGlass!!.cornerRadius).toEqual(22.0)

            // StyleEngineMode.CUSTOM removes NSGlassEffectView
            containerBar.styleEngineMode = StyleEngineMode.CUSTOM
            styledBar.styleEngineMode = StyleEngineMode.CUSTOM
            GenericUiThreading.flushAllQueues()
            expect(containerNsView.subviews.filterIsInstance<NSGlassEffectView>().isEmpty()).toBe(true)
            expect(styledNsView.subviews.filterIsInstance<NSGlassEffectView>().isEmpty()).toBe(true)

            // Restoring NATIVE re-creates NSGlassEffectView, and NONE removes it cleanly
            containerBar.styleEngineMode = StyleEngineMode.NATIVE
            GenericUiThreading.flushAllQueues()
            expect(containerNsView.subviews.filterIsInstance<NSGlassEffectView>().size).toEqual(1)
            containerBar.glassSurfaceStyle = GlassSurfaceStyle.NONE
            GenericUiThreading.flushAllQueues()
            expect(containerNsView.subviews.filterIsInstance<NSGlassEffectView>().isEmpty()).toBe(true)

            win.dispose()
        }
    }

    it("layeredStagePropagatesGlassOverlayToScrollViewCustomUnderscrollAndNonScrollingPages") {
        if (!MacosCardNativeImpl.isMacos26GlassSupported()) return@it

        withMacosGlassTestHost { factory ->
            val floatingHeader = StyledContainer().apply {
                bootstrap.width = BootstrapWidth.W_100
                style.height = CssLength.px(44)
                glassSurfaceStyle = GlassSurfaceStyle.REGULAR
                isFloatingGlassChrome = true
                addChild(Text("Floating Header"))
            }

            val scroll = ScrollView().apply {
                bootstrap.width = BootstrapWidth.W_100
                style.flexGrow = 1f
                addChild(Container().apply {
                    bootstrap.width = BootstrapWidth.W_100
                    style.height = CssLength.px(900)
                })
            }
            val scrollPage = VStack().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(scroll, 1f)
            }

            val customUnderscroll = TestUnderscrollComponent().apply {
                bootstrap.width = BootstrapWidth.W_100
                style.flexGrow = 1f
            }
            val customPage = VStack().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(customUnderscroll, 1f)
            }

            val stageContainer = LayeredContainer("div", "fragment-stage").apply {
                bootstrap.width = BootstrapWidth.W_100
                style.flexGrow = 1f
                addFillLayer(scrollPage)
            }

            val outerColumn = VStack().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(floatingHeader)
                addChild(stageContainer, 1f)
            }

            val nonScrollLabel = Text("Static Non-Scrolling Top Item")
            val nonScrollingTabPage = VStack().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(nonScrollLabel)
            }
            val topTabs = TabContainer(tabPosition = TabPosition.TOP).apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addTab(Tab(tabId = "stage", title = "Stage"), outerColumn)
                addTab(Tab(tabId = "static", title = "Static"), nonScrollingTabPage)
            }

            val rootHost = VStack().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(topTabs)
            }
            val win = Window(title = "Layered Underscroll Test", initialSize = Size(480, 420))
            win.setContent(rootHost)
            win.show(factory)
            GenericUiThreading.flushAllQueues()

            val tabImpl = topTabs.ensureNativeImpl() as MacosTabContainerNativeImpl
            tabImpl.layoutChildrenInBounds(480f, 420f)
            GenericUiThreading.flushAllQueues()

            val scrollImpl = scroll.ensureNativeImpl() as MacosScrollViewNativeImpl
            val sv = scrollImpl.nativeWidget.nsView as NSScrollView
            val outerColImpl = outerColumn.ensureNativeImpl() as DesktopBaseNativeImpl<*>
            val tabStripTop = (outerColImpl.nativeWidget.attributes["appleGlassOverlayTop"] as? Number)?.toFloat() ?: 0f
            expect(tabStripTop).toBeGreaterThan(0f)

            val autoTop = (scrollImpl.nativeWidget.attributes["appleAutoGlassInsetTop"] as? Number)?.toFloat() ?: 0f
            expect(autoTop).toBeGreaterThanOrEqual(tabStripTop + 44f - 1f)
            expect(sv.contentInsets.useContents { top }).toBeGreaterThanOrEqual(tabStripTop + 44.0 - 1.0)
            expect(scrollImpl.nativeWidget.bounds.y).toEqual(0)

            // Switch stage fill layer to custom participatesInGlassUnderscroll component
            stageContainer.clearLayers()
            stageContainer.addFillLayer(customPage)
            MacosNativeWindowHost.windowSessionForTest(win.nativeImpl as MacosWindowNativeImpl)!!.layoutWindowTree(force = true)
            GenericUiThreading.flushAllQueues()

            val customImpl = customUnderscroll.createdImpl
            expect(customImpl).toBeNotNull()
            expect(customImpl!!.callbackCount).toBeGreaterThan(0)
            expect(customImpl.lastTopPx).toBeGreaterThanOrEqual(tabStripTop + 44f - 1f)

            // Switch TabContainer to non-scrolling page: flow child must be offset clear of glass tab strip
            topTabs.selectedIndex = 1
            MacosNativeWindowHost.windowSessionForTest(win.nativeImpl as MacosWindowNativeImpl)!!.layoutWindowTree(force = true)
            GenericUiThreading.flushAllQueues()
            val labelBounds = (nonScrollLabel.ensureNativeImpl() as DesktopBaseNativeImpl<*>).nativeWidget.bounds
            expect(labelBounds.y).toBeGreaterThanOrEqual(tabStripTop.toInt() - 1)

            win.dispose()
        }
    }

    it("windowTitleBarUnderlapAndLazyListLazyGridComposeExplicitAndAutoInsets") {
        if (!MacosCardNativeImpl.isMacos26GlassSupported()) return@it

        withMacosGlassTestHost { factory ->
            val list = LazyList(estimatedItemExtentPx = 50f).apply {
                bootstrap.width = BootstrapWidth.W_100
                style.flexGrow = 1f
                scrollContentInsets = EdgeInsets(top = 12, right = 4, bottom = 8, left = 4)
                setItems(25, onLoadItem = { idx -> Text("Row $idx") })
            }
            val listRoot = VStack().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(list, 1f)
            }
            val tbBtn = Button("Action")
            val tb = TitleBar(heightPx = 36).apply {
                addTrailing(tbBtn)
            }
            val win = Window(title = "TitleBar Underlap List", initialSize = Size(480, 400))
            win.setTitleBar(tb)
            win.setContent(listRoot)
            win.show(factory)
            GenericUiThreading.flushAllQueues()

            val winImpl = win.nativeImpl as MacosWindowNativeImpl
            val session = MacosNativeWindowHost.windowSessionForTest(winImpl)
            expect(session).toBeNotNull()
            val titleBarView = session!!.titleBarView
            expect(titleBarView).toBeNotNull()
            expect(titleBarView!!.glassBackdropView).toBeNotNull()
            expect(session.rootView.unifiedHeaderView.glassBackdropView).toBeNotNull()

            // TitleBar preserves interactive hitTest on embedded controls
            val tbBtnView = (tbBtn.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
            val tbBtnHit = tbBtnView.frame.useContents {
                titleBarView.hitTest(NSMakePoint(origin.x + size.width * 0.5, origin.y + size.height * 0.5))
            }
            expect(tbBtnHit != null && (tbBtnHit === tbBtnView || tbBtnHit.isDescendantOf(tbBtnView))).toBe(true)

            val topInset = session.titleBarInsetTopPx
            expect(topInset >= 36).toBe(true)

            // Root container bleeds full-height edge-to-edge under TitleBar
            val rootNsView = (listRoot.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
            expect(rootNsView.frame.useContents { origin.y }).toEqual(0.0)
            expect(rootNsView.frame.useContents { size.height }).toEqual(400.0)

            val listImpl = list.ensureNativeImpl() as MacosLazyListNativeImpl
            val listSv = listImpl.nativeWidget.nsView as NSScrollView
            expect(listSv.automaticallyAdjustsContentInsets()).toBe(false)
            expect(listImpl.getScrollContentInsets()).toEqual(EdgeInsets(top = 12, right = 4, bottom = 8, left = 4))
            val expectedTop = 12.0 + topInset.toDouble()
            expect(listSv.contentInsets.useContents { top }).toEqual(expectedTop)
            expect(listSv.contentInsets.useContents { bottom }).toEqual(8.0)
            expect(listSv.contentInsets.useContents { left }).toEqual(4.0)
            expect(listSv.contentInsets.useContents { right }).toEqual(4.0)
            expect(listSv.scrollerInsets.useContents { top }).toEqual(expectedTop)

            // Initial clip origin starts at -effectiveTop so item 0 sits clear below glass TitleBar
            expect(listSv.contentView().bounds.useContents { origin.y }).toEqual(-expectedTop)

            // scrollToIndex accounts for effectiveTop
            listImpl.scrollToIndex(5)
            val expectedScrollY = listImpl.viewportEngine.scrollOffsetPx.toDouble() - expectedTop
            expect(listSv.contentView().bounds.useContents { origin.y }).toEqual(expectedScrollY)
            win.dispose()

            // Verify LazyGrid composed insets + initial clip origin + scrollToIndex
            val grid = LazyGrid(columns = 2, estimatedRowHeightPx = 60f).apply {
                bootstrap.width = BootstrapWidth.W_100
                style.flexGrow = 1f
                scrollContentInsets = EdgeInsets(top = 10, right = 2, bottom = 6, left = 2)
                setItems(20, onLoadItem = { idx -> Text("Cell $idx") })
            }
            val gridRoot = VStack().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(grid, 1f)
            }
            val gridWin = Window(title = "TitleBar Underlap Grid", initialSize = Size(480, 400))
            gridWin.setTitleBar(TitleBar(heightPx = 36))
            gridWin.setContent(gridRoot)
            gridWin.show(factory)
            GenericUiThreading.flushAllQueues()

            val gridWinImpl = gridWin.nativeImpl as MacosWindowNativeImpl
            val gridSession = MacosNativeWindowHost.windowSessionForTest(gridWinImpl)!!
            val gridImpl = grid.ensureNativeImpl() as MacosLazyGridNativeImpl
            val gridSv = gridImpl.nativeWidget.nsView as NSScrollView
            val expectedGridTop = 10.0 + gridSession.titleBarInsetTopPx.toDouble()
            expect(gridSv.automaticallyAdjustsContentInsets()).toBe(false)
            expect(gridSv.contentInsets.useContents { top }).toEqual(expectedGridTop)
            expect(gridSv.scrollerInsets.useContents { top }).toEqual(expectedGridTop)
            expect(gridSv.contentView().bounds.useContents { origin.y }).toEqual(-expectedGridTop)

            gridImpl.scrollToIndex(6)
            val expectedGridScrollY = gridImpl.viewportEngine.scrollOffsetPx.toDouble() - expectedGridTop
            expect(gridSv.contentView().bounds.useContents { origin.y }).toEqual(expectedGridScrollY)
            gridWin.dispose()

            // Plain non-scrollable, non-glass window keeps non-underlap offset below TitleBar
            val plainContent = Container().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(Text("Plain Non-Scroll"))
            }
            val plainWin = Window(title = "Plain TitleBar Window", initialSize = Size(480, 300))
            plainWin.setTitleBar(TitleBar(heightPx = 36))
            plainWin.setContent(plainContent)
            plainWin.show(factory)
            GenericUiThreading.flushAllQueues()

            val plainWinImpl = plainWin.nativeImpl as MacosWindowNativeImpl
            val plainSession = MacosNativeWindowHost.windowSessionForTest(plainWinImpl)!!
            val plainNsView = (plainContent.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!
            expect(plainNsView.frame.useContents { origin.y }).toEqual(plainSession.titleBarInsetTopPx.toDouble())
            plainWin.dispose()
        }
    }

    it("seamlessStackedNavbarWithDescendantLazyListRetainsFullSizeMaskAndBehindUnifiedHeader") {
        withMacosGlassTestHost { factory ->
            val topNavbar = Navbar().apply {
                bootstrap.width = BootstrapWidth.W_100
                style.height = CssLength.px(48)
                addChild(Text("Top Nav"))
            }
            val list = LazyList(estimatedItemExtentPx = 44f).apply {
                bootstrap.width = BootstrapWidth.W_100
                style.flexGrow = 1f
                setItems(40, onLoadItem = { idx -> Text("Row $idx") })
            }
            val root = VStack().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(topNavbar)
                addChild(list, 1f)
            }
            val win = Window(title = "Seamless Navbar + LazyList", initialSize = Size(640, 480))
            win.setContent(root)
            win.show(factory)
            GenericUiThreading.flushAllQueues()

            val winImpl = win.nativeImpl as MacosWindowNativeImpl
            val session = MacosNativeWindowHost.windowSessionForTest(winImpl)!!
            val navImpl = topNavbar.ensureNativeImpl() as DesktopBaseNativeImpl<*>
            val rootNsView = (root.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView!!

            repeat(3) {
                DesktopNativeWidget.globalLayoutMutationVersion++
                session.layoutWindowTree(force = true)
                GenericUiThreading.flushAllQueues()

                expect((session.nsWindow.styleMask and NSWindowStyleMaskFullSizeContentView) != 0uL).toBe(true)
                expect(winImpl.nativeWidget.attributes["hasSeamlessStackedNavbar"]).toBe(true)
                expect(session.titleBarInsetTopPx > 0).toBe(true)
                expect(winImpl.nativeWidget.attributes["contentOffsetY"]).toBe(session.titleBarInsetTopPx)
                expect(navImpl.nativeWidget.bounds.y).toBe(0)
                expect(session.rootView.unifiedHeaderView.isHidden()).toBe(false)
                val headerIdx = session.rootView.subviews.indexOf(session.rootView.unifiedHeaderView)
                val rootIdx = session.rootView.subviews.indexOf(rootNsView)
                expect(headerIdx >= 0 && headerIdx < rootIdx).toBe(true)
            }

            win.dispose()
        }
    }
}
