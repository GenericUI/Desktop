@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsScrollViewNativeImpl
import com.nexustools.genericui.windows.impl.WindowsSplitPaneNativeImpl
import com.nexustools.genericui.windows.impl.WindowsStyledContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTextNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import platform.windows.GetWindowRect
import platform.windows.HWND
import platform.windows.POINT
import platform.windows.RECT
import platform.windows.ScreenToClient
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * End-to-end Win32 visual transparency regression suite verifying via `PrintWindow` that:
 * - Unstyled containers (`VStack`, `HStack`, `ScrollView`, non-video `LayeredContainer`,
 *   `SplitPane`) and `"Static"` text labels inherit enclosing `Card`, semantic surface,
 *   translucent, and gradient backdrops transparently without painting black `#18181C` or `#000000`
 *   boxes.
 * - `isFullyOccludedByOpaqueChild` never skips parent `Card`/`StyledContainer` paint when covered
 *   by a transparent child container.
 * - Dynamic background changes and reparenting invalidate descendant backdrop caches immediately.
 */

private fun runWithDeadline(timeoutSeconds: Int = 20, block: () -> Unit) {
    val deadline = TimeSource.Monotonic.markNow() + timeoutSeconds.seconds
    runBlocking {
        withTimeout(timeoutSeconds.seconds) {
            block()
        }
    }
    expect(deadline.hasPassedNow()).toBe(false)
}

private inline fun withVisualWindowHost(block: (WindowsNativeFactory) -> Unit) {
    val prevFactory = GenericUI.activeFactory
    val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
    val prevVisualTest = Win32NativeWindowHost.visualTestMode
    val prevThemeMode = Win32NativeWindowHost.forcedThemeMode
    WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
    Win32NativeWindowHost.visualTestMode = true
    try {
        val factory = WindowsNativeFactory()
        GenericUI.initialize(factory)
        Win32StyledWidgetHelper.invalidateAncestorBackgroundCache()
        Win32RetainedControlPaintCache.invalidateAll()
        block(factory)
    } finally {
        Win32NativeWindowHost.closeAllVisualWindows()
        Win32NativeWindowHost.forcedThemeMode = prevThemeMode
        Win32NativeWindowHost.visualTestMode = prevVisualTest
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        Win32StyledWidgetHelper.invalidateAncestorBackgroundCache()
        Win32RetainedControlPaintCache.invalidateAll()
        prevFactory?.let { GenericUI.initialize(it) }
    }
}

private fun mapHwndToHostClientRect(childHwnd: HWND, hostHwnd: HWND): IntArray = memScoped {
    val r = alloc<RECT>()
    expect(GetWindowRect(childHwnd, r.ptr) != 0).toBe(true)
    val tl = alloc<POINT>().apply { x = r.left; y = r.top }
    val br = alloc<POINT>().apply { x = r.right; y = r.bottom }
    ScreenToClient(hostHwnd, tl.ptr)
    ScreenToClient(hostHwnd, br.ptr)
    intArrayOf(tl.x, tl.y, br.x, br.y)
}

private fun samplePixel(shot: ImageBuffer, x: Int, y: Int): RgbaColor {
    val cx = x.coerceIn(0, shot.width - 1)
    val cy = y.coerceIn(0, shot.height - 1)
    val off = (cy * shot.width + cx) * 4
    return RgbaColor(
        r = shot.bytes[off].toInt() and 0xFF,
        g = shot.bytes[off + 1].toInt() and 0xFF,
        b = shot.bytes[off + 2].toInt() and 0xFF,
        a = shot.bytes[off + 3].toInt() and 0xFF
    )
}

private fun expectRgbClose(actual: RgbaColor, expected: RgbaColor, tolerance: Int = 5) {
    val dr = abs(actual.r - expected.r)
    val dg = abs(actual.g - expected.g)
    val db = abs(actual.b - expected.b)
    expect(dr <= tolerance && dg <= tolerance && db <= tolerance).toBe(true)
}

private fun expectRgbDistinct(actual: RgbaColor, forbidden: RgbaColor, minDelta: Int = 6) {
    val maxDiff = maxOf(
        abs(actual.r - forbidden.r),
        abs(actual.g - forbidden.g),
        abs(actual.b - forbidden.b)
    )
    expect(maxDiff >= minDelta).toBe(true)
}

@JestSuite
val windowsContainerTransparencyRegressionSuite: JestSuiteNode = jestSuite("WindowsContainerTransparencyRegressionTest") {

    it("cardInnerContainersAndLabelsInheritCardSurfaceInDarkAndLightMode") {
        runWithDeadline {
            withVisualWindowHost { factory ->
                for (isDark in listOf(true, false)) {
                    Win32NativeWindowHost.forcedThemeMode = if (isDark) ThemeMode.DARK else ThemeMode.LIGHT
                    Win32StyledWidgetHelper.invalidateAncestorBackgroundCache()
                    Win32RetainedControlPaintCache.invalidateAll()

                    val outerCard = Card(type = BootstrapType.NONE).apply {
                        style.padding = CssEdgeLengths.all(CssLength.px(16f))
                        style.width = CssLength.px(440f)
                        style.height = CssLength.px(360f)
                    }
                    val innerVStack = VStack(gapPx = 10).apply {
                        style.padding = CssEdgeLengths.all(CssLength.px(12f))
                        style.width = CssLength(100f, CssUnit.PERCENT)
                        style.height = CssLength.px(320f)
                    }
                    val innerHStack = HStack(gapPx = 8).apply {
                        style.width = CssLength(100f, CssUnit.PERCENT)
                        style.height = CssLength.px(48f)
                    }
                    val outerLabel = Text("Outer Card Label").apply {
                        style.width = CssLength.px(140f)
                        style.height = CssLength.px(28f)
                    }
                    val scrollView = ScrollView().apply {
                        style.width = CssLength(100f, CssUnit.PERCENT)
                        style.height = CssLength.px(190f)
                    }
                    val scrollContent = VStack(gapPx = 10).apply {
                        style.width = CssLength(100f, CssUnit.PERCENT)
                    }
                    val nestedCard = Card(type = BootstrapType.PRIMARY).apply {
                        style.padding = CssEdgeLengths.all(CssLength.px(14f))
                        style.width = CssLength(100f, CssUnit.PERCENT)
                        style.height = CssLength.px(110f)
                    }
                    val nestedVStack = VStack(gapPx = 6).apply {
                        style.width = CssLength(100f, CssUnit.PERCENT)
                        style.height = CssLength.px(78f)
                    }
                    val nestedLabel = Text("Nested Scroll Label").apply {
                        style.width = CssLength.px(160f)
                        style.height = CssLength.px(26f)
                    }

                    innerHStack.addChild(outerLabel)
                    nestedVStack.addChild(nestedLabel)
                    nestedCard.addChild(nestedVStack)
                    scrollContent.addChild(nestedCard)
                    scrollView.addChild(scrollContent)
                    innerVStack.addChild(innerHStack)
                    innerVStack.addChild(scrollView)
                    outerCard.addChild(innerVStack)

                    val root = VStack(gapPx = 0).apply {
                        style.padding = CssEdgeLengths.all(CssLength.px(12f))
                        addChild(outerCard)
                    }

                    val window = Window(title = "Card Transparency", initialSize = Size(480, 420))
                    window.setContent(root)
                    window.show(factory)
                    Win32NativeWindowHost.pumpVisualWindowEvents(32L)

                    val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                    val hostHwnd = Win32NativeWindowHost.resolveHwndForWindow(winImpl).also { expect(it).toBeNotNull() }!!
                    val outerCardImpl = outerCard.ensureNativeImpl() as WindowsContainerNativeImpl
                    val outerCardBg = outerCardImpl.resolveSemanticSurfaceSpec(isDark)?.backgroundColor
                        .also { expect(it).toBeNotNull() }!!
                    val nestedCardImpl = nestedCard.ensureNativeImpl() as WindowsContainerNativeImpl
                    val nestedCardBg = nestedCardImpl.resolveSemanticSurfaceSpec(isDark)?.backgroundColor
                        .also { expect(it).toBeNotNull() }!!
                    val windowBg = Win32NativeWindowHost.resolveWindowBackdropColor(hostHwnd, isDark)

                    expectRgbDistinct(outerCardBg, windowBg, minDelta = 4)

                    val shot = Win32NativeWindowHost.captureWindowScreenshot(winImpl, 480, 420)
                        .also { expect(it).toBeNotNull() }!!

                    val hStackHwnd = (innerHStack.ensureNativeImpl() as DesktopBaseNativeImpl<*>).let {
                        (it.nativeWidget as Win32HwndHandle).hwnd
                    }.also { expect(it).toBeNotNull() }!!
                    val hStackRc = mapHwndToHostClientRect(hStackHwnd, hostHwnd)
                    // Empty right region of HStack inside outerCard must match outerCard surface
                    val hStackEmptyPx = samplePixel(shot, hStackRc[2] - 16, (hStackRc[1] + hStackRc[3]) / 2)
                    expectRgbClose(hStackEmptyPx, outerCardBg, tolerance = 5)
                    expectRgbDistinct(hStackEmptyPx, windowBg, minDelta = 4)
                    expectRgbDistinct(hStackEmptyPx, RgbaColor(0, 0, 0), minDelta = 10)

                    // Top-left background pixel of Static label inside HStack
                    val labelHwnd = (outerLabel.ensureNativeImpl() as WindowsTextNativeImpl).nativeWidget.hwnd
                        .also { expect(it).toBeNotNull() }!!
                    val labelRc = mapHwndToHostClientRect(labelHwnd, hostHwnd)
                    val labelCornerPx = samplePixel(shot, labelRc[0] + 1, labelRc[1] + 1)
                    expectRgbClose(labelCornerPx, outerCardBg, tolerance = 5)

                    // Empty region of ScrollView below nestedCard must inherit outerCard surface
                    val svHwnd = (scrollView.ensureNativeImpl() as WindowsScrollViewNativeImpl).nativeWidget.hwnd
                        .also { expect(it).toBeNotNull() }!!
                    val svRc = mapHwndToHostClientRect(svHwnd, hostHwnd)
                    val svBottomEmptyPx = samplePixel(shot, (svRc[0] + svRc[2]) / 2, svRc[3] - 12)
                    expectRgbClose(svBottomEmptyPx, outerCardBg, tolerance = 5)

                    // Empty right interior of nestedVStack & Static label corner inside nestedCard inside ScrollView
                    val nestedVsHwnd = (nestedVStack.ensureNativeImpl() as DesktopBaseNativeImpl<*>).let {
                        (it.nativeWidget as Win32HwndHandle).hwnd
                    }.also { expect(it).toBeNotNull() }!!
                    val nestedVsRc = mapHwndToHostClientRect(nestedVsHwnd, hostHwnd)
                    val nestedVsPx = samplePixel(shot, nestedVsRc[2] - 14, nestedVsRc[3] - 12)
                    expectRgbClose(nestedVsPx, nestedCardBg, tolerance = 5)

                    val nestedLabelHwnd = (nestedLabel.ensureNativeImpl() as WindowsTextNativeImpl).nativeWidget.hwnd
                        .also { expect(it).toBeNotNull() }!!
                    val nestedLabelRc = mapHwndToHostClientRect(nestedLabelHwnd, hostHwnd)
                    val nestedLabelCornerPx = samplePixel(shot, nestedLabelRc[0] + 1, nestedLabelRc[1] + 1)
                    expectRgbClose(nestedLabelCornerPx, nestedCardBg, tolerance = 5)

                    Win32NativeWindowHost.closeAllVisualWindows()
                }
            }
        }
    }

    it("translucentAncestorCompositesSrcOverForTransparentChildren") {
        runWithDeadline {
            withVisualWindowHost { factory ->
                Win32NativeWindowHost.forcedThemeMode = ThemeMode.DARK
                val base = StyledContainer().apply {
                    style.backgroundColor = RgbaColor(220, 80, 40, 255)
                    style.padding = CssEdgeLengths.all(CssLength.px(20f))
                    style.width = CssLength.px(360f)
                    style.height = CssLength.px(220f)
                }
                val translucentPanel = StyledContainer().apply {
                    style.backgroundColor = RgbaColor(20, 120, 220, 128)
                    style.padding = CssEdgeLengths.all(CssLength.px(16f))
                    style.width = CssLength.px(300f)
                    style.height = CssLength.px(160f)
                }
                val innerVStack = VStack(gapPx = 8).apply {
                    style.width = CssLength(100f, CssUnit.PERCENT)
                    style.height = CssLength.px(120f)
                }
                val label = Text("Blended Label").apply {
                    style.width = CssLength.px(130f)
                    style.height = CssLength.px(26f)
                }
                innerVStack.addChild(label)
                translucentPanel.addChild(innerVStack)
                base.addChild(translucentPanel)

                val window = Window(title = "Translucent Ancestor", initialSize = Size(400, 260))
                window.setContent(base)
                window.show(factory)
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                val hostHwnd = Win32NativeWindowHost.resolveHwndForWindow(winImpl).also { expect(it).toBeNotNull() }!!
                val shot = Win32NativeWindowHost.captureWindowScreenshot(winImpl, 400, 260)
                    .also { expect(it).toBeNotNull() }!!

                val expectedBlended = RgbaColor(
                    r = (20 * 128 + 220 * 127 + 127) / 255,
                    g = (120 * 128 + 80 * 127 + 127) / 255,
                    b = (220 * 128 + 40 * 127 + 127) / 255
                )

                val vsHwnd = (innerVStack.ensureNativeImpl() as WindowsContainerNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val vsRc = mapHwndToHostClientRect(vsHwnd, hostHwnd)
                val emptyVsPx = samplePixel(shot, vsRc[2] - 18, vsRc[3] - 18)
                expectRgbClose(emptyVsPx, expectedBlended, tolerance = 5)

                val labelHwnd = (label.ensureNativeImpl() as WindowsTextNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val labelRc = mapHwndToHostClientRect(labelHwnd, hostHwnd)
                val labelCornerPx = samplePixel(shot, labelRc[0] + 1, labelRc[1] + 1)
                expectRgbClose(labelCornerPx, expectedBlended, tolerance = 5)
            }
        }
    }

    it("gradientAncestorShowsThroughTransparentContainerAndLabel") {
        runWithDeadline {
            withVisualWindowHost { factory ->
                Win32NativeWindowHost.forcedThemeMode = ThemeMode.DARK
                val gradientParent = StyledContainer().apply {
                    style.backgroundImage = CssBackgroundImage.fromGradient(
                        LinearGradient(
                            90f,
                            RgbaColor(235, 30, 30, 255),
                            RgbaColor(30, 30, 235, 255)
                        )
                    )
                    style.padding = CssEdgeLengths.all(CssLength.px(16f))
                    style.width = CssLength.px(360f)
                    style.height = CssLength.px(160f)
                }
                val innerVStack = VStack(gapPx = 8).apply {
                    style.width = CssLength(100f, CssUnit.PERCENT)
                    style.height = CssLength.px(120f)
                }
                val gradientText = Text("Grad").apply {
                    style.width = CssLength.px(280f)
                    style.height = CssLength.px(28f)
                }
                innerVStack.addChild(gradientText)
                gradientParent.addChild(innerVStack)

                val window = Window(title = "Gradient Passthrough", initialSize = Size(400, 200))
                window.setContent(gradientParent)
                window.show(factory)
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                val hostHwnd = Win32NativeWindowHost.resolveHwndForWindow(winImpl).also { expect(it).toBeNotNull() }!!
                val shot = Win32NativeWindowHost.captureWindowScreenshot(winImpl, 400, 200)
                    .also { expect(it).toBeNotNull() }!!

                val vsHwnd = (innerVStack.ensureNativeImpl() as WindowsContainerNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val vsRc = mapHwndToHostClientRect(vsHwnd, hostHwnd)
                val sampleY = vsRc[3] - 20
                val leftPx = samplePixel(shot, vsRc[0] + 12, sampleY)
                val rightPx = samplePixel(shot, vsRc[2] - 12, sampleY)
                expect(leftPx.r > 150 && leftPx.b < 110).toBe(true)
                expect(rightPx.b > 150 && rightPx.r < 110).toBe(true)
                expect((leftPx.r - rightPx.r) > 80 && (rightPx.b - leftPx.b) > 80).toBe(true)

                val labelHwnd = (gradientText.ensureNativeImpl() as WindowsTextNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val labelRc = mapHwndToHostClientRect(labelHwnd, hostHwnd)
                val labelRightPx = samplePixel(shot, labelRc[2] - 10, labelRc[1] + 2)
                expect(labelRightPx.b > 140 && labelRightPx.r < 120).toBe(true)
            }
        }
    }

    it("zeroPaddingRoundedCardIsNotOccludedByTransparentChild") {
        runWithDeadline {
            withVisualWindowHost { factory ->
                Win32NativeWindowHost.forcedThemeMode = ThemeMode.DARK
                val cardBg = RgbaColor(55, 65, 95, 255)
                val roundedCard = StyledContainer().apply {
                    style.backgroundColor = cardBg
                    style.borderRadius = CssCornerRadii.px(16f)
                    style.borderWidth = CssEdgeLengths.all(CssLength.px(2f))
                    style.borderColor = RgbaColor(80, 180, 255, 255)
                    style.padding = CssEdgeLengths.all(CssLength.px(0f))
                    style.width = CssLength.px(220f)
                    style.height = CssLength.px(140f)
                }
                val fullChildVStack = VStack(gapPx = 0).apply {
                    style.width = CssLength(100f, CssUnit.PERCENT)
                    style.height = CssLength(100f, CssUnit.PERCENT)
                }
                roundedCard.addChild(fullChildVStack)

                val outerHost = VStack(gapPx = 0).apply {
                    style.padding = CssEdgeLengths.all(CssLength.px(20f))
                    addChild(roundedCard)
                }

                val window = Window(title = "Zero Padding Occlusion", initialSize = Size(300, 220))
                window.setContent(outerHost)
                window.show(factory)
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                val hostHwnd = Win32NativeWindowHost.resolveHwndForWindow(winImpl).also { expect(it).toBeNotNull() }!!
                val windowBg = Win32NativeWindowHost.resolveWindowBackdropColor(hostHwnd, isDark = true)
                val shot = Win32NativeWindowHost.captureWindowScreenshot(winImpl, 300, 220)
                    .also { expect(it).toBeNotNull() }!!

                val cardHwnd = (roundedCard.ensureNativeImpl() as WindowsStyledContainerNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val cardRc = mapHwndToHostClientRect(cardHwnd, hostHwnd)

                val centerPx = samplePixel(shot, (cardRc[0] + cardRc[2]) / 2, (cardRc[1] + cardRc[3]) / 2)
                expectRgbClose(centerPx, cardBg, tolerance = 4)

                // Top-left corner pixel (0,0) outside the 16px rounded radius must retain window backdrop
                val outerCornerPx = samplePixel(shot, cardRc[0] + 1, cardRc[1] + 1)
                expectRgbClose(outerCornerPx, windowBg, tolerance = 6)
                expectRgbDistinct(outerCornerPx, cardBg, minDelta = 15)
            }
        }
    }

    it("dynamicCardColorMutationAndReparentingInvalidateDescendantBackdropCache") {
        runWithDeadline {
            withVisualWindowHost { factory ->
                Win32NativeWindowHost.forcedThemeMode = ThemeMode.DARK
                val initialColor = RgbaColor(160, 40, 40, 255)
                val updatedColor = RgbaColor(40, 155, 70, 255)
                val reparentColor = RgbaColor(35, 95, 195, 255)

                val mutCard = StyledContainer().apply {
                    style.backgroundColor = initialColor
                    style.padding = CssEdgeLengths.all(CssLength.px(14f))
                    style.width = CssLength.px(220f)
                    style.height = CssLength.px(120f)
                }
                val mutVStack = VStack(gapPx = 6).apply {
                    style.width = CssLength(100f, CssUnit.PERCENT)
                    style.height = CssLength.px(88f)
                }
                val mutLabel = Text("Dynamic").apply {
                    style.width = CssLength.px(100f)
                    style.height = CssLength.px(24f)
                }
                mutVStack.addChild(mutLabel)
                mutCard.addChild(mutVStack)

                val destCard = StyledContainer().apply {
                    style.backgroundColor = reparentColor
                    style.padding = CssEdgeLengths.all(CssLength.px(14f))
                    style.width = CssLength.px(220f)
                    style.height = CssLength.px(120f)
                }
                val movableVStack = VStack(gapPx = 6).apply {
                    style.width = CssLength.px(180f)
                    style.height = CssLength.px(80f)
                }
                val movableLabel = Text("Movable").apply {
                    style.width = CssLength.px(100f)
                    style.height = CssLength.px(24f)
                }
                movableVStack.addChild(movableLabel)

                val root = VStack(gapPx = 12).apply {
                    style.padding = CssEdgeLengths.all(CssLength.px(12f))
                    addChild(mutCard)
                    addChild(destCard)
                    addChild(movableVStack)
                }

                val window = Window(title = "Cache Invalidation", initialSize = Size(320, 420))
                window.setContent(root)
                window.show(factory)
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                val hostHwnd = Win32NativeWindowHost.resolveHwndForWindow(winImpl).also { expect(it).toBeNotNull() }!!

                val shotBefore = Win32NativeWindowHost.captureWindowScreenshot(winImpl, 320, 420)
                    .also { expect(it).toBeNotNull() }!!
                val mutVsHwnd = (mutVStack.ensureNativeImpl() as WindowsContainerNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val mutVsRc1 = mapHwndToHostClientRect(mutVsHwnd, hostHwnd)
                expectRgbClose(samplePixel(shotBefore, mutVsRc1[2] - 14, mutVsRc1[3] - 12), initialColor, tolerance = 5)

                // Mutate mutCard background color and move movableVStack from root into destCard
                mutCard.style.backgroundColor = updatedColor
                root.removeChild(movableVStack)
                destCard.addChild(movableVStack)
                Win32NativeWindowHost.pumpVisualWindowEvents(32L)

                val shotAfter = Win32NativeWindowHost.captureWindowScreenshot(winImpl, 320, 420)
                    .also { expect(it).toBeNotNull() }!!
                val mutVsRc2 = mapHwndToHostClientRect(mutVsHwnd, hostHwnd)
                expectRgbClose(samplePixel(shotAfter, mutVsRc2[2] - 14, mutVsRc2[3] - 12), updatedColor, tolerance = 5)

                val mutLabelHwnd = (mutLabel.ensureNativeImpl() as WindowsTextNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val mutLabelRc2 = mapHwndToHostClientRect(mutLabelHwnd, hostHwnd)
                expectRgbClose(samplePixel(shotAfter, mutLabelRc2[0] + 1, mutLabelRc2[1] + 1), updatedColor, tolerance = 5)

                val movableVsHwnd = (movableVStack.ensureNativeImpl() as WindowsContainerNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val movableRc = mapHwndToHostClientRect(movableVsHwnd, hostHwnd)
                expectRgbClose(samplePixel(shotAfter, movableRc[2] - 14, movableRc[3] - 12), reparentColor, tolerance = 5)

                val movableLabelHwnd = (movableLabel.ensureNativeImpl() as WindowsTextNativeImpl).nativeWidget.hwnd
                    .also { expect(it).toBeNotNull() }!!
                val movableLabelRc = mapHwndToHostClientRect(movableLabelHwnd, hostHwnd)
                expectRgbClose(samplePixel(shotAfter, movableLabelRc[0] + 1, movableLabelRc[1] + 1), reparentColor, tolerance = 5)
            }
        }
    }

    it("nonVideoLayeredContainerAndSplitPaneInheritCardBackdrop") {
        runWithDeadline {
            withVisualWindowHost { factory ->
                Win32NativeWindowHost.forcedThemeMode = ThemeMode.DARK
                val cardBg = RgbaColor(65, 82, 112, 255)
                val card = StyledContainer().apply {
                    style.backgroundColor = cardBg
                    style.padding = CssEdgeLengths.all(CssLength.px(12f))
                    style.width = CssLength.px(300f)
                    style.height = CssLength.px(220f)
                }
                val layered = LayeredContainer().apply {
                    style.width = CssLength(100f, CssUnit.PERCENT)
                    style.height = CssLength.px(90f)
                }
                val layeredInner = VStack(gapPx = 4).apply {
                    style.width = CssLength(100f, CssUnit.PERCENT)
                    style.height = CssLength.px(80f)
                }
                layered.addLayer(layeredInner)
                card.addChild(layered)

                val window = Window(title = "Layered & SplitPane", initialSize = Size(340, 260))
                window.setContent(card)
                window.show(factory)

                // Mount a native WindowsSplitPaneNativeImpl alongside inside the card via native peer
                val cardImpl = card.ensureNativeImpl() as WindowsStyledContainerNativeImpl
                val splitImpl = WindowsSplitPaneNativeImpl()
                cardImpl.addChildNative(splitImpl)
                splitImpl.setBounds(Rect(12, 112, 276, 88))
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                val winImpl = window.ensureNativeImpl() as WindowsWindowNativeImpl
                val hostHwnd = Win32NativeWindowHost.resolveHwndForWindow(winImpl).also { expect(it).toBeNotNull() }!!
                val shot = Win32NativeWindowHost.captureWindowScreenshot(winImpl, 340, 260)
                    .also { expect(it).toBeNotNull() }!!

                val layeredHwnd = (layered.ensureNativeImpl() as DesktopBaseNativeImpl<*>).let {
                    (it.nativeWidget as Win32HwndHandle).hwnd
                }.also { expect(it).toBeNotNull() }!!
                val layeredRc = mapHwndToHostClientRect(layeredHwnd, hostHwnd)
                val layeredPx = samplePixel(shot, (layeredRc[0] + layeredRc[2]) / 2, (layeredRc[1] + layeredRc[3]) / 2)
                expectRgbClose(layeredPx, cardBg, tolerance = 5)
                expectRgbDistinct(layeredPx, RgbaColor(0, 0, 0), minDelta = 15)

                val splitHwnd = splitImpl.nativeWidget.hwnd.also { expect(it).toBeNotNull() }!!
                val splitRc = mapHwndToHostClientRect(splitHwnd, hostHwnd)
                // Left pane interior (well left of the centered 6px divider) must match cardBg, not (28, 30, 35)
                val splitPanePx = samplePixel(shot, splitRc[0] + 40, (splitRc[1] + splitRc[3]) / 2)
                expectRgbClose(splitPanePx, cardBg, tolerance = 5)
                expectRgbDistinct(splitPanePx, RgbaColor(28, 30, 35), minDelta = 15)
            }
        }
    }
}
