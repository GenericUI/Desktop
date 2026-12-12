package com.nexustools.genericui.desktop

import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.desktop.shell.DesktopWindowNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopContainerNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopTabContainerNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopTabNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopTextNativeImpl
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val desktopLayoutAndContainersDeepSuite: JestSuiteNode = jestSuite("DesktopLayoutAndContainersDeepTest") {

    it("desktopContainerLayoutControllerComputesFlexWrapGridGapAndScrollSize") {
        val rootContainer = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div"))
        rootContainer.applyComponentBootstrap(ComponentBootstrap().apply {
            display = DisplayMode.FLEX
            flexDirection = FlexDirection.ROW
            flexWrap = FlexWrap.WRAP
            justifyContent = JustifyContent.BETWEEN
            alignItems = AlignItems.CENTER
        })
        rootContainer.applyComponentStyle(ComponentStyle().apply {
            padding = com.nexustools.genericui.style.css.CssEdgeLengths.all(CssLength.px(10))
            columnGap = CssLength.px(12)
            rowGap = CssLength.px(8)
        })

        val c1 = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(100)
                height = CssLength.px(40)
            })
        }
        val c2 = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(100)
                height = CssLength.px(60)
            })
        }
        val c3 = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(100)
                height = CssLength.px(30)
            })
        }
        val hiddenChild = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            setVisible(false)
            applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(999)
                height = CssLength.px(999)
            })
        }

        val lc = DesktopContainerLayoutController(
            host = rootContainer,
            defaultDisplay = CssDisplay.FLEX,
            defaultFlexDirection = FlexDirection.ROW,
            defaultGapPx = 0,
            defaultPadding = EdgeInsets.ZERO
        )
        listOf(c1, c2, c3, hiddenChild).forEach {
            rootContainer.addChildNative(it, -1)
            lc.addLogicalChild(it, -1)
        }

        val prefWide = lc.measurePreferredSize(600f, 300f)
        expect(prefWide.width >= 300).toBe(true)
        expect(prefWide.height >= 80).toBe(true)

        // Repeated measure with same inputs hits cache cleanly
        val prefWideCached = lc.measurePreferredSize(600f, 300f)
        expect(prefWideCached).toEqual(prefWide)

        // Layout at 240px width wraps c3 onto a second row
        var completedCount = 0
        lc.onLayoutCompleted = { completedCount++ }
        expect(lc.layoutInBounds(240f, 300f)).toBe(true)
        expect(completedCount).toBe(1)
        expect(c1.nativeWidget.bounds.y < c3.nativeWidget.bounds.y).toBe(true)
        expect(c1.nativeWidget.bounds.width).toBe(100)
        expect(c2.nativeWidget.bounds.x > c1.nativeWidget.bounds.x).toBe(true)

        // Second layout with identical dimensions & version short-circuits
        expect(lc.layoutInBounds(240f, 300f)).toBe(false)

        // Grid layout + column span
        val grid = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComputedStyle(
                ComputedStyle(
                    display = CssDisplay.GRID,
                    columnGap = CssLength.px(10),
                    rowGap = CssLength.px(10)
                )
            )
            setAttribute("gridColumns", "2")
        }
        val g1 = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComponentStyle(ComponentStyle().apply { height = CssLength.px(32) })
        }
        val g2 = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComponentStyle(ComponentStyle().apply { height = CssLength.px(48) })
        }
        val gridLc = DesktopContainerLayoutController(grid, defaultDisplay = CssDisplay.GRID)
        grid.addChildNative(g1, -1); gridLc.addLogicalChild(g1, -1)
        grid.addChildNative(g2, -1); gridLc.addLogicalChild(g2, -1)
        expect(gridLc.layoutInBounds(300f, 200f)).toBe(true)
        val scrollSize = gridLc.measureScrollableContentSize(300f)
        expect(scrollSize.height >= 32).toBe(true)
    }

    it("layoutControllerResolvesAbsoluteFixedZOrderAndTransforms") {
        val window = DesktopWindowNativeImpl(DesktopNativeWidget("Test", "window"))
        window.setBounds(Rect(0, 0, 500, 400))

        val midWrapper = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.STATIC
            })
        }
        window.addChildNative(midWrapper, -1)

        val absChild = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.ABSOLUTE
                left = CssLength.px(30)
                top = CssLength.px(40)
                width = CssLength.px(120)
                height = CssLength.px(50)
                zIndex = 20
                transform = CssTransform(
                    listOf(
                        CssTransformOp.Scale(1.5f, 1.5f)
                    )
                )
            })
        }
        val normalChild = DesktopContainerNativeImpl(DesktopNativeWidget("Test", "div")).apply {
            applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(80)
                height = CssLength.px(40)
                zIndex = 2
            })
        }

        val lc = DesktopContainerLayoutController(midWrapper, applyScaleToBounds = true)
        var zOrderUpdates = 0
        var latestZOrder: List<com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl<*>> = emptyList()
        lc.onZOrderUpdated = { ordered ->
            zOrderUpdates++
            latestZOrder = ordered
        }

        midWrapper.addChildNative(absChild, -1); lc.addLogicalChild(absChild, -1)
        midWrapper.addChildNative(normalChild, -1); lc.addLogicalChild(normalChild, -1)

        expect(lc.resolveChildrenSortedByZIndex().map { it.nativeWidget.effectiveZIndex() }).toEqual(listOf(2, 20))
        expect(lc.layoutInBounds(400f, 300f)).toBe(true)
        expect(zOrderUpdates >= 1).toBe(true)
        expect(latestZOrder.last()).toBe(absChild)
        // Scale 1.5x around center expands 120x50 to 180x75
        expect(absChild.nativeWidget.bounds.width).toBe(180)
        expect(absChild.nativeWidget.bounds.height).toBe(75)

        lc.removeLogicalChild(normalChild)
        expect(lc.getLogicalChildren().size).toBe(1)
        lc.clearLogicalChildren()
        expect(lc.getLogicalChildren().size).toBe(0)
    }

    it("desktopTabContainerManagesTabsButtonTabsVisibilityAndSizing") {
        val tabs = DesktopTabContainerNativeImpl(DesktopNativeWidget("Test", "tabcontainer"))
        val t1 = DesktopTabNativeImpl(DesktopNativeWidget("Test", "tab"), initialClosable = true).apply {
            setTabIdNative("t1")
            setTitleNative("Editor")
        }
        val t2 = DesktopTabNativeImpl(DesktopNativeWidget("Test", "tab"), initialClosable = false).apply {
            setTabIdNative("t2")
            setTitleNative("Terminal")
        }
        var addTabClicked = 0
        val btnTab = DesktopTabNativeImpl(DesktopNativeWidget("Test", "tab")).apply {
            setTabIdNative("add")
            setTitleNative("+")
            setOnClick { addTabClicked++ }
        }
        val c1 = DesktopTextNativeImpl(DesktopNativeWidget("Test", "p")).apply { setText("Code") }
        val c2 = DesktopTextNativeImpl(DesktopNativeWidget("Test", "p")).apply { setText("Shell") }

        var selectedFromCallback = -1
        var closeRequestedIdx = -1
        tabs.setOnTabSelected { selectedFromCallback = it }
        tabs.setOnTabCloseRequested { idx ->
            closeRequestedIdx = idx
            true
        }

        tabs.addTabNative(t1, c1, -1)
        tabs.addTabNative(t2, c2, -1)
        tabs.addButtonTabNative(btnTab, -1)

        expect(tabs.getTabTitles()).toEqual(listOf("Editor", "Terminal", "+"))
        expect(tabs.isButtonTab(2)).toBe(true)
        expect(tabs.getSelectedTabIndex()).toBe(0)
        expect(c1.nativeWidget.visible).toBe(true)
        expect(c2.nativeWidget.visible).toBe(false)

        // Selecting button tab fires its click without switching selectedTabIndex away from 0
        tabs.setSelectedTabIndex(2, fadeTransition = false)
        expect(addTabClicked).toBe(1)
        expect(tabs.getSelectedTabIndex()).toBe(0)

        // Selecting content tab 1 switches visibility & fires callback
        tabs.setSelectedTabIndex(1, fadeTransition = true)
        expect(tabs.getActiveTabIndex()).toBe(1)
        expect(selectedFromCallback).toBe(1)
        expect(c1.nativeWidget.visible).toBe(false)
        expect(c2.nativeWidget.visible).toBe(true)
        expect(tabs.getSelectedContentWidget()).toBe(c2.nativeWidget)

        tabs.setTabTitleNative(1, "Console")
        expect(tabs.getTabTitles()[1]).toBe("Console")

        tabs.setTabPositionNative(TabPosition.LEFT)
        expect(tabs.getTabPosition()).toBe(TabPosition.LEFT)
        tabs.setTabBarStyleNative(TabBarStyle.PILLS)
        tabs.setFullWidthTabsNative(true)
        expect(tabs.isFullWidthTabs()).toBe(true)

        tabs.requestCloseTab(0)
        expect(closeRequestedIdx).toBe(0)
        tabs.removeTabNative(0)
        expect(tabs.getTabTitles()).toEqual(listOf("Console", "+"))
    }

    it("desktopStyleEngineModeNativeOverridesCustomAndContainerStackingSetsLayeredMode", timeoutMs = 10_000L) {
        val customParent = DesktopContainerNativeImpl(DesktopNativeWidget("Parent", "div"))
        customParent.setAttribute("data-style-engine", "custom")

        val nativeOverrideChild = DesktopContainerNativeImpl(DesktopNativeWidget("Mid", "div"))
        nativeOverrideChild.setAttribute("data-style-engine", "native")
        val inheritedDescendant = DesktopTextNativeImpl(DesktopNativeWidget("Leaf", "span"))
        val customSibling = DesktopTextNativeImpl(DesktopNativeWidget("Sibling", "span"))

        nativeOverrideChild.addChildNative(inheritedDescendant, -1)
        customParent.addChildNative(nativeOverrideChild, -1)
        customParent.addChildNative(customSibling, -1)

        expect(customParent.isHostedInCustomStyleEngine()).toBe(true)
        expect(customSibling.isHostedInCustomStyleEngine()).toBe(true)
        expect(nativeOverrideChild.isHostedInCustomStyleEngine()).toBe(false)
        expect(inheritedDescendant.isHostedInCustomStyleEngine()).toBe(false)

        val layered = DesktopContainerNativeImpl(DesktopNativeWidget("Layered", "div"))
        layered.setAttribute("data-stacking-mode", "layered")
        expect(layered.nativeWidget.isInsideIsolatedStageSubtree()).toBe(true)
    }
}
