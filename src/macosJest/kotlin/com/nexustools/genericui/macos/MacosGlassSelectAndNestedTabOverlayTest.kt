@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapHeight
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosScrollViewNativeImpl
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val macosGlassSelectAndNestedTabOverlaySuite: JestSuiteNode = jestSuite("MacosGlassSelectAndNestedTabOverlayTest") {

    it("macos26LeadingSelectHeaderAndNestedTabContainerComposeGlassUnderlapOverlays") {
        if (!MacosCardNativeImpl.isMacos26GlassSupported()) return@it

        Application.current?.dispose()
        val prevFactory = GenericUI.activeFactory
        val factory = MacosNativeFactory()
        GenericUI.initialize(factory)

        val win = Window("MacosGlassParityTest")
        try {
            val select = Select(
                options = listOf(
                    SelectOption(value = "all", label = "All"),
                    SelectOption(value = "fav", label = "Favorites")
                ),
                selectedValue = "all"
            )
            val scroll = ScrollView().apply {
                bootstrap.width = BootstrapWidth.W_100
                addChild(Container().apply {
                    bootstrap.width = BootstrapWidth.W_100
                    style.height = CssLength.px(600)
                })
            }
            val innerCol = VStack(SpacingScale.S2).apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(select)
                addChild(scroll, 1f)
            }
            val innerTabs = TabContainer(tabPosition = TabPosition.TOP).apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addTab(Tab(tabId = "inner1", title = "Inner 1"), innerCol)
                addTab(Tab(tabId = "inner2", title = "Inner 2"), Container())
            }
            val outerTabs = TabContainer(tabPosition = TabPosition.BOTTOM).apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addTab(Tab(tabId = "outer1", title = "Outer 1"), innerTabs)
                addTab(Tab(tabId = "outer2", title = "Outer 2"), Container())
            }

            val root = Container().apply {
                bootstrap.width = BootstrapWidth.W_100
                bootstrap.height = BootstrapHeight.H_100
                addChild(outerTabs)
            }
            win.setContent(root)
            win.show(factory)
            val winImpl = win.nativeImpl as MacosWindowNativeImpl
            winImpl.setWindowSize(Size(640, 480))
            GenericUiThreading.flushAllQueues()

            val outerTabImpl = outerTabs.nativeImpl as MacosTabContainerNativeImpl
            val innerTabImpl = innerTabs.nativeImpl as MacosTabContainerNativeImpl
            val innerColImpl = innerCol.nativeImpl as MacosContainerNativeImpl
            val scrollImpl = scroll.nativeImpl as MacosScrollViewNativeImpl

            outerTabImpl.layoutChildrenInBounds(640f, 480f)
            GenericUiThreading.flushAllQueues()

            val outerOverlayBottom = (innerTabImpl.nativeWidget.attributes["appleGlassOverlayBottom"] as? Number)?.toFloat() ?: 0f
            expect(outerOverlayBottom > 0f).toBe(true)

            val composedTop = (innerColImpl.nativeWidget.attributes["appleGlassOverlayTop"] as? Number)?.toFloat() ?: 0f
            val composedBottom = (innerColImpl.nativeWidget.attributes["appleGlassOverlayBottom"] as? Number)?.toFloat() ?: 0f
            expect(composedTop > 0f).toBe(true)
            expect(composedBottom).toEqual(outerOverlayBottom)

            val scrollAutoTop = (scrollImpl.nativeWidget.attributes["appleAutoGlassInsetTop"] as? Number)?.toFloat() ?: 0f
            val scrollAutoBottom = (scrollImpl.nativeWidget.attributes["appleAutoGlassInsetBottom"] as? Number)?.toFloat() ?: 0f
            expect(scrollAutoTop > composedTop).toBe(true)
            expect(scrollAutoBottom).toEqual(outerOverlayBottom)
            expect(scrollImpl.nativeWidget.bounds.y).toEqual(0)
        } finally {
            win.dispose()
            Application.current?.dispose()
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.activeFactory = null
        }
    }
}
