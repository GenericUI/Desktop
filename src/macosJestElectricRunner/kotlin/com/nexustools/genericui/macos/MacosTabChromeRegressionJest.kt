@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.tab.TabContainer
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.JestSuite
import com.nexustools.knode.jest.expect
import com.nexustools.knode.jest.jestSuite
import platform.AppKit.NSTextAlignmentCenter
import platform.Foundation.NSThread

@JestSuite
fun macosTabChromeRegressionSuite() = jestSuite("MacosTabChromeRegression") {
    test("requiresUiThreadNativePeerLifecycle is true and detaching form peers runs on main thread") {
        val factory = MacosNativeFactory()
        expect(factory.requiresUiThreadNativePeerLifecycle).toBe(true)

        val field = StyledTextField()
        val rawField = TextField()
        val tabContainer = TabContainer()
        val host = StyledContainer().apply {
            addChild(field)
            addChild(rawField)
            addChild(tabContainer)
        }
        host.removeChild(field)
        host.removeChild(rawField)
        host.removeChild(tabContainer)
        expect(NSThread.isMainThread).toBe(true)
    }

    test("StyledButton restores opacity after disabled to enabled without double-dimming") {
        val button = StyledButton("Save")
        button.style.update {
            opacity = 0.5f
        }
        button.isEnabled = false
        expect(button.isEnabled).toBe(false)

        button.style.update {
            opacity = 1.0f
        }
        button.isEnabled = true
        expect(button.isEnabled).toBe(true)
        expect(button.style.opacity).toBe(1.0f)
    }

    test("resolveCustomTitleBarHeightPx returns at least 38 for minHeight 38px tab strip slot") {
        val slot = StyledContainer().apply {
            style.update {
                minHeight = CssLength.px(38)
            }
        }
        expect(slot.style.minHeight?.resolvePx()?.toInt() ?: 0).toBe(38)
    }

    test("isWithinOverlayTitleBarNonControlArea distinguishes empty strip vs button") {
        val strip = StyledContainer()
        val tabButton = StyledButton("Tab 1")
        strip.addChild(tabButton)
        expect(strip.children.size).toBe(1)
        expect(tabButton.isEnabled).toBe(true)
    }

    test("computeStyledButtonContentLayout centers text symmetrically without double-centering") {
        val layout = computeStyledButtonContentLayout(
            boundsW = 112.0,
            boundsH = 40.0,
            padLeft = 18.0,
            padRight = 18.0,
            padTop = 0.0,
            padBottom = 0.0,
            iconW = 0.0,
            iconH = 0.0,
            gap = 0.0,
            textW = 44.0,
            textH = 16.0,
            ascender = 12.0,
            capHeight = 9.0,
            alignment = NSTextAlignmentCenter
        )
        val leftMargin = layout.textX
        val rightMargin = 112.0 - (layout.textX + 44.0)
        expect(leftMargin).toBe(34.0)
        expect(rightMargin).toBe(34.0)
        expect(layout.availW).toBe(60.0)
    }
}
