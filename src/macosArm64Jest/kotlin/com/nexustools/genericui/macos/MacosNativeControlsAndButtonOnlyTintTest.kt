@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.DropdownButton
import com.nexustools.genericui.component.action.IconButton
import com.nexustools.genericui.component.action.SplitDropdownButton
import com.nexustools.genericui.component.action.ToggleButton
import com.nexustools.genericui.component.content.Table
import com.nexustools.genericui.component.content.TableCell
import com.nexustools.genericui.component.content.TableColumn
import com.nexustools.genericui.component.content.TableRow
import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.feedback.Spinner
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.ComboBox
import com.nexustools.genericui.component.form.NumberField
import com.nexustools.genericui.component.form.RadioButton
import com.nexustools.genericui.component.form.RangeSlider
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.SelectOption
import com.nexustools.genericui.component.form.Slider
import com.nexustools.genericui.component.form.Switch
import com.nexustools.genericui.component.form.TextArea
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.MdiContainer
import com.nexustools.genericui.component.shell.MdiWindow
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.CollapsiblePanel
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.widget.DesktopScrollViewNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.macos.impl.MacosSplitDropdownView
import com.nexustools.genericui.macos.impl.MacosSwitchLabeledView
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.cValue
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.AppKit.NSAppearance
import platform.AppKit.NSAppearanceNameAqua
import platform.AppKit.NSAppearanceNameDarkAqua
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSBezelStyleGlass
import platform.AppKit.NSButton
import platform.AppKit.NSComboBox
import platform.AppKit.NSGraphicsContext
import platform.AppKit.NSPopUpButton
import platform.AppKit.NSProgressIndicator
import platform.AppKit.NSProgressIndicatorStyleBar
import platform.AppKit.NSProgressIndicatorStyleSpinning
import platform.AppKit.NSScrollView
import platform.AppKit.NSScroller
import platform.AppKit.NSScrollerStyleLegacy
import platform.AppKit.NSScrollerStyleOverlay
import platform.AppKit.NSSlider
import platform.AppKit.NSSwitch
import platform.AppKit.NSTableView
import platform.AppKit.NSTextField
import platform.AppKit.NSTextView
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.AppKit.appearance
import platform.AppKit.setAppearance
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextGetData
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.Foundation.NSClassFromString
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSNumber
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSThread
import platform.Foundation.valueForKey
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect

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
private fun imageBufferToArgb(buffer: ImageBuffer): IntArray {
    val count = buffer.width * buffer.height
    val out = IntArray(count)
    val bytes = buffer.bytes
    val bpp = when (buffer.pixelFormat) {
        PixelFormat.RGBA_8888, PixelFormat.BGRA_8888 -> 4
        else -> 4
    }
    for (i in 0 until count) {
        val base = i * bpp
        val r = bytes[base].toInt() and 0xFF
        val g = bytes[base + 1].toInt() and 0xFF
        val b = bytes[base + 2].toInt() and 0xFF
        val a = bytes[base + 3].toInt() and 0xFF
        out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
    }
    return out
}
private fun captureNsViewArgb(
    view: NSView,
    width: Int,
    height: Int,
    darkMode: Boolean,
    afterLayout: (() -> Unit)? = null
): IntArray {
    val app = NSApplication.sharedApplication
    val prevAppearance = app.appearance()
    app.setAppearance(
        NSAppearance.appearanceNamed(if (darkMode) NSAppearanceNameDarkAqua else NSAppearanceNameAqua)
    )
    val win = NSWindow(
        contentRect = NSMakeRect(0.0, 0.0, width.toDouble(), height.toDouble()),
        styleMask = NSWindowStyleMaskBorderless,
        backing = NSBackingStoreBuffered,
        defer = false
    )
    win.setReleasedWhenClosed(false)
    val hostView = NSView(NSMakeRect(0.0, 0.0, width.toDouble(), height.toDouble()))
    view.setFrame(NSMakeRect(0.0, 0.0, width.toDouble(), height.toDouble()))
    hostView.addSubview(view)
    win.setContentView(hostView)
    win.appearance = NSAppearance.appearanceNamed(if (darkMode) NSAppearanceNameDarkAqua else NSAppearanceNameAqua)
    hostView.layoutSubtreeIfNeeded()
    afterLayout?.invoke()
    if (view is NSScroller) {
        view.checkSpaceForParts()
        view.setNeedsDisplay(true)
    }
    if (view is NSScrollView) {
        view.tile()
        view.verticalScroller?.let { vs ->
            vs.checkSpaceForParts()
            vs.setNeedsDisplay(true)
        }
    }
    hostView.layoutSubtreeIfNeeded()
    return try {
        val rect = NSMakeRect(0.0, 0.0, width.toDouble(), height.toDouble())
        val rep = hostView.bitmapImageRepForCachingDisplayInRect(rect)
            ?: error("bitmapImageRepForCachingDisplayInRect returned null")
        hostView.cacheDisplayInRect(rect, toBitmapImageRep = rep)
        val cg = rep.CGImage ?: error("CGImage null for NSBitmapImageRep")
        val cs = CGColorSpaceCreateDeviceRGB() ?: error("CGColorSpaceCreateDeviceRGB returned null")
        val ctx = CGBitmapContextCreate(
            data = null,
            width = width.convert(),
            height = height.convert(),
            bitsPerComponent = 8.convert(),
            bytesPerRow = (width * 4).convert(),
            space = cs,
            bitmapInfo = kCGBitmapByteOrder32Big or CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value
        ) ?: error("CGBitmapContextCreate returned null")
        CGColorSpaceRelease(cs)
        try {
            CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), cg)
            val rootH = hostView.bounds.useContents { size.height }
            val rootFlipped = hostView.isFlipped()
            fun compositeScrollers(v: NSView) {
                if (v.isHidden() || v.alphaValue <= 0.004) return
                val scroller = v as? NSScroller
                if (scroller != null && scroller.isEnabled() && scroller.knobProportion > 0.0 && scroller.knobProportion < 1.0) {
                    val rInRoot = scroller.convertRect(scroller.bounds, toView = hostView)
                    val (rx, ry, rh) = rInRoot.useContents { Triple(origin.x, origin.y, size.height) }
                    val topDownY = if (rootFlipped) ry else (rootH - ry - rh)
                    CGContextSaveGState(ctx)
                    CGContextTranslateCTM(ctx, rx, height.toDouble() - topDownY)
                    CGContextScaleCTM(ctx, 1.0, -1.0)
                    NSGraphicsContext.saveGraphicsState()
                    NSGraphicsContext.setCurrentContext(
                        NSGraphicsContext.graphicsContextWithCGContext(ctx, flipped = scroller.isFlipped())
                    )
                    val parentSv = scroller.superview as? NSScrollView
                    scroller.effectiveAppearance.performAsCurrentDrawingAppearance {
                        if (scroller.scrollerStyle == NSScrollerStyleLegacy && parentSv?.drawsBackground != false) {
                            scroller.drawKnobSlotInRect(scroller.bounds, highlight = false)
                        }
                        scroller.drawKnob()
                    }
                    NSGraphicsContext.restoreGraphicsState()
                    CGContextRestoreGState(ctx)
                    return
                }
                for (sub in v.subviews.filterIsInstance<NSView>()) {
                    compositeScrollers(sub)
                }
            }
            compositeScrollers(hostView)
            val ptr = CGBitmapContextGetData(ctx)?.reinterpret<ByteVar>() ?: error("CGBitmapContextGetData null")
            val rgba = ByteArray(width * height * 4)
            rgba.usePinned { pinned ->
                platform.posix.memcpy(pinned.addressOf(0), ptr, rgba.size.toULong())
            }
            val out = IntArray(width * height)
            for (i in out.indices) {
                val b = i shl 2
                val a = rgba[b + 3].toInt() and 0xFF
                if (a == 0) continue
                val rr = rgba[b].toInt() and 0xFF
                val gg = rgba[b + 1].toInt() and 0xFF
                val bb = rgba[b + 2].toInt() and 0xFF
                val r = if (a < 255) ((rr * 255) / a).coerceIn(0, 255) else rr
                val g = if (a < 255) ((gg * 255) / a).coerceIn(0, 255) else gg
                val bl = if (a < 255) ((bb * 255) / a).coerceIn(0, 255) else bb
                out[i] = (a shl 24) or (r shl 16) or (g shl 8) or bl
            }
            out
        } finally {
            CGContextRelease(ctx)
        }
    } finally {
        view.removeFromSuperview()
        win.close()
        app.setAppearance(prevAppearance)
    }
}
private fun countOpaque(
    pixels: IntArray,
    width: Int,
    xRange: IntRange = 0 until width,
    yRange: IntRange = 0 until (pixels.size / width)
): Int {
    var count = 0
    for (y in yRange) {
        val row = y * width
        for (x in xRange) {
            if (((pixels[row + x] ushr 24) and 0xFF) > 0) count++
        }
    }
    return count
}
private fun countDifferingPixels(
    a: IntArray,
    b: IntArray,
    width: Int,
    xRange: IntRange = 0 until width,
    yRange: IntRange = 0 until (a.size / width)
): Int {
    var diffs = 0
    for (y in yRange) {
        val row = y * width
        for (x in xRange) {
            if (a[row + x] != b[row + x]) diffs++
        }
    }
    return diffs
}
private fun verticalAlphaCentroid(
    pixels: IntArray,
    width: Int,
    xRange: IntRange,
    yRange: IntRange
): Double {
    var weightedY = 0.0
    var totalAlpha = 0.0
    for (y in yRange) {
        val row = y * width
        for (x in xRange) {
            val a = (pixels[row + x] ushr 24) and 0xFF
            if (a > 0) {
                weightedY += y * a
                totalAlpha += a
            }
        }
    }
    return if (totalAlpha > 0.0) weightedY / totalAlpha else -1.0
}
private fun verticalKnobDeviationCentroid(
    pixels: IntArray,
    width: Int,
    xRange: IntRange,
    yRange: IntRange,
    refY: Int = (yRange.first + yRange.last) / 2
): Double {
    var weightedY = 0.0
    var totalWeight = 0.0
    for (x in xRange) {
        val ref = pixels[refY * width + x]
        val refA = (ref ushr 24) and 0xFF
        val refR = (ref ushr 16) and 0xFF
        val refG = (ref ushr 8) and 0xFF
        val refB = ref and 0xFF
        for (y in yRange) {
            val p = pixels[y * width + x]
            val a = (p ushr 24) and 0xFF
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            val d = kotlin.math.abs(a - refA) + kotlin.math.abs(r - refR) +
                kotlin.math.abs(g - refG) + kotlin.math.abs(b - refB)
            if (d > 12) {
                weightedY += y * d.toDouble()
                totalWeight += d.toDouble()
            }
        }
    }
    return if (totalWeight > 0.0) weightedY / totalWeight else -1.0
}
private fun countRedDominantPixels(pixels: IntArray): Int {
    var count = 0
    for (argb in pixels) {
        val a = (argb ushr 24) and 0xFF
        if (a < 32) continue
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        if (r - g >= 60 && r - b >= 60) count++
    }
    return count
}
private inline fun withMacosBackend(crossinline block: (MacosNativeFactory) -> Unit) {
    val prevFactory = GenericUI.activeFactory
    val prevApp = Application.current
    val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
    val prevVisual = MacosNativeWindowHost.visualTestMode
    val prevAppearance = NSApplication.sharedApplication.appearance()

    Application.current = null
    MacosApplicationNativeImpl.interactiveMacosGuiEnabled = false
    MacosNativeWindowHost.visualTestMode = true
    val factory = MacosNativeFactory()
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
        NSApplication.sharedApplication.setAppearance(prevAppearance)
        MacosNativeWindowHost.visualTestMode = prevVisual
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
        Application.current = prevApp
        GenericUI.activeFactory = prevFactory
    }
}
private fun captureSingleComponentArgb(
    factory: MacosNativeFactory,
    comp: AbstractComponent,
    width: Int,
    height: Int,
    darkMode: Boolean = false,
    inspect: ((MacosViewHandle) -> Unit)? = null
): Pair<IntArray, MacosViewHandle> {
    val app = NSApplication.sharedApplication
    val prevAppAppearance = app.appearance()
    app.setAppearance(
        NSAppearance.appearanceNamed(if (darkMode) NSAppearanceNameDarkAqua else NSAppearanceNameAqua)
    )
    MacosNativeWindowHost.syncThemeAppearance(if (darkMode) ThemeMode.DARK else ThemeMode.LIGHT)

    val wLen = CssLength.px(width)
    val hLen = CssLength.px(height)
    comp.style.apply {
        this.width = wLen
        this.height = hLen
    }
    val window = Window(title = "Control Capture", initialSize = Size(width, height))
    window.addChild(comp)
    window.show(factory)
    return try {
        val winImpl = window.nativeImpl as MacosWindowNativeImpl
        winImpl.nativeWidget.attributes["darkTheme"] = darkMode
        val handle = comp.ensureNativeImpl()!!.nativeWidget as MacosViewHandle
        handle.attributes["darkTheme"] = darkMode
        val shot = MacosNativeWindowHost.captureWindowScreenshot(winImpl, width, height)
        expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
        inspect?.invoke(handle)
        imageBufferToArgb(shot) to handle
    } finally {
        window.removeChild(comp)
        window.close()
        window.dispose()
        app.setAppearance(prevAppAppearance)
    }
}

@JestSuite
val macosNativeControlsAndButtonOnlyTintSuite: JestSuiteNode = jestSuite("MacosNativeControlsAndButtonOnlyTintTest") {

    it("testProgressBarUsesGenuineNsProgressIndicatorAndIgnoresBootstrapType") {
        withMacosBackend { factory ->
                val pNone = ProgressBar(progress = 0.25f, indeterminate = false).apply { bootstrap.type = BootstrapType.NONE }
                val pDanger = ProgressBar(progress = 0.25f, indeterminate = false).apply { bootstrap.type = BootstrapType.DANGER }
                val pHigh = ProgressBar(progress = 0.85f, indeterminate = false).apply { bootstrap.type = BootstrapType.PRIMARY }
                val pIndet = ProgressBar(progress = 0f, indeterminate = true).apply { bootstrap.type = BootstrapType.SUCCESS }

                val w = 200
                val h = 20
                val (noneLight, hNone) = captureSingleComponentArgb(factory, pNone, w, h, darkMode = false)
                val (dangerLight, hDanger) = captureSingleComponentArgb(factory, pDanger, w, h, darkMode = false)
                val (highLight, hHigh) = captureSingleComponentArgb(factory, pHigh, w, h, darkMode = false)
                val (indetLight, hIndet) = captureSingleComponentArgb(factory, pIndet, w, h, darkMode = false)
                val (noneDark, _) = captureSingleComponentArgb(factory, ProgressBar(progress = 0.25f, indeterminate = false), w, h, darkMode = true)

                for (hnd in listOf(hNone, hDanger, hHigh, hIndet)) {
                    val indicator = hnd.nsView as? NSProgressIndicator
                    expect(indicator).toBeNotNull(); if (indicator == null) throw AssertionError("Expected indicator to be non-null")
                    expect(indicator.style).toEqual(NSProgressIndicatorStyleBar)
                }
                expect((hNone.nsView as NSProgressIndicator).isIndeterminate()).toBe(false)
                expect(kotlin.math.abs(((hNone.nsView as NSProgressIndicator).doubleValue) - (0.25)) <= (0.01)).toBe(true)
                expect(kotlin.math.abs(((hHigh.nsView as NSProgressIndicator).doubleValue) - (0.85)) <= (0.01)).toBe(true)
                expect((hIndet.nsView as NSProgressIndicator).isIndeterminate()).toBe(true)

                expect(countOpaque(noneLight, w) > 0).toBe(true)
                expect(countOpaque(indetLight, w) > 0).toBe(true)
                expect(countDifferingPixels(noneLight, dangerLight, w)).toEqual(0)
                expect(countDifferingPixels(noneLight, highLight, w, xRange = (w / 2) until w) > 0).toBe(true)
                expect(countDifferingPixels(noneLight, noneDark, w) > 0).toBe(true)
            }
    }


    it("testGenuineNsScrollerInScrollViewLazyListTableAndMdiContainer") {
        withMacosBackend { factory ->
                val w = 360
                val h = 180

                fun captureScrollerStrip(style: platform.AppKit.NSScrollerStyle, scrollAtBottom: Boolean, darkMode: Boolean): IntArray {
                    val svW = 120
                    val sv = NSScrollView(frame = NSMakeRect(0.0, 0.0, svW.toDouble(), h.toDouble())).apply {
                        setHasVerticalScroller(true)
                        setAutohidesScrollers(false)
                        setDrawsBackground(false)
                        setScrollerStyle(style)
                        val doc = com.nexustools.genericui.macos.impl.MacosScrollDocumentView(
                            frameRect = NSMakeRect(0.0, 0.0, svW.toDouble(), (h * 5).toDouble())
                        )
                        documentView = doc
                    }
                    val full = captureNsViewArgb(sv, svW, h, darkMode = darkMode) {
                        sv.tile()
                        val clip = sv.contentView()
                        val docH = (h * 5).toDouble()
                        val clipH = clip.bounds.useContents { size.height }.coerceAtLeast(h.toDouble())
                        val targetY = if (scrollAtBottom) (docH - clipH).coerceAtLeast(0.0) else 0.0
                        clip.scrollToPoint(NSMakePoint(0.0, targetY))
                        sv.reflectScrolledClipView(clip)
                        sv.verticalScroller?.let { vs ->
                            vs.setEnabled(true)
                            vs.checkSpaceForParts()
                            vs.setNeedsDisplay(true)
                        }
                    }
                    val strip = IntArray(15 * h)
                    val xStart = svW - 15
                    for (y in 0 until h) {
                        for (x in 0 until 15) {
                            strip[y * 15 + x] = full[y * svW + xStart + x]
                        }
                    }
                    return strip
                }

                val legacyTop = captureScrollerStrip(NSScrollerStyleLegacy, scrollAtBottom = false, darkMode = false)
                val legacyBottom = captureScrollerStrip(NSScrollerStyleLegacy, scrollAtBottom = true, darkMode = false)
                expect(countDifferingPixels(legacyTop, legacyBottom, 15) > 0).toBe(true)
                expect(verticalAlphaCentroid(legacyBottom, 15, 0 until 15, 0 until h) >
                        verticalAlphaCentroid(legacyTop, 15, 0 until 15, 0 until h) + 40.0).toBe(true)

                val overlayTop = captureScrollerStrip(NSScrollerStyleOverlay, scrollAtBottom = false, darkMode = true)
                val overlayBottom = captureScrollerStrip(NSScrollerStyleOverlay, scrollAtBottom = true, darkMode = true)
                if (countOpaque(overlayTop, 15) > 0 && countOpaque(overlayBottom, 15) > 0) {
                    expect(verticalAlphaCentroid(overlayBottom, 15, 0 until 15, 0 until h) >
                            verticalAlphaCentroid(overlayTop, 15, 0 until 15, 0 until h) + 40.0).toBe(true)
                }

                // Retained NSScrollView verification across ScrollView, LazyList, Table, and MdiWindow.contentScroll
                val scrollView = ScrollView().apply {
                    bootstrap.type = BootstrapType.DANGER
                    for (i in 0 until 24) {
                        addChild(Label("ScrollView row $i"))
                    }
                }
                val lazyList = LazyList(estimatedItemExtentPx = 44f).apply {
                    bootstrap.type = BootstrapType.DANGER
                    setItems(24, onLoadItem = { idx -> Label("Lazy item $idx") })
                }
                val table = Table().apply {
                    bootstrap.type = BootstrapType.DANGER
                    setColumns(listOf(TableColumn("colA", "Name"), TableColumn("colB", "Status")))
                    setRows((0 until 24).map { r ->
                        TableRow("r$r", listOf(TableCell("Row $r"), TableCell("Active")))
                    })
                }
                val mdi = MdiContainer(showWindowToolbar = false, showTaskbar = false).apply {
                    autoTileInitialWindows = false
                }
                val mdiWin1 = MdiWindow("win1", "Doc 1", initialBounds = Rect(0, 0, w - 24, 140)).apply {
                    for (i in 0 until 20) {
                        contentContainer.addChild(Label("MDI body row $i"))
                    }
                }
                mdi.addWindow(mdiWin1)

                val scrollerKnobX = (w - 15).coerceAtLeast(0) until w

                fun verifyWidgetScrollsAndMovesNsScroller(
                    targetComp: AbstractComponent,
                    yStart: Int,
                    inspectMounted: ((MacosViewHandle) -> Unit)? = null
                ) {
                    val prevParent = targetComp.parent as? AbstractContainer
                    val prevIndex = prevParent?.children?.indexOf(targetComp) ?: -1
                    targetComp.style.apply {
                        width = CssLength.px(w)
                        height = CssLength.px(h)
                    }
                    val hostWin = Window(title = "Scroll Capture", initialSize = Size(w, h))
                    hostWin.addChild(targetComp)
                    hostWin.show(factory)
                    try {
                        val winImpl = hostWin.nativeImpl as MacosWindowNativeImpl
                        val nativeImpl = targetComp.ensureNativeImpl()!!
                        val handle = nativeImpl.nativeWidget as MacosViewHandle
                        val sv = (handle.nsView as? NSScrollView).also { expect(it).toBeNotNull() }!!
                        sv.setAutohidesScrollers(false)
                        sv.setScrollerStyle(NSScrollerStyleLegacy)
                        expect(sv.hasVerticalScroller).toBe(true)

                        val topShot = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, w, h)).also { expect(it).toBeNotNull() }!!
                        val topPx = imageBufferToArgb(topShot)

                        if (nativeImpl is DesktopScrollViewNativeImpl<*>) {
                            nativeImpl.scrollTo(0, 800)
                        } else {
                            val clip = sv.contentView()
                            val docH = sv.documentView?.frame?.useContents { size.height } ?: 0.0
                            val clipH = clip.bounds.useContents { size.height }
                            val targetY = (docH - clipH).coerceIn(0.0, 800.0)
                            clip.scrollToPoint(NSMakePoint(0.0, targetY))
                            sv.reflectScrolledClipView(clip)
                        }

                        val scrolledOriginY = sv.contentView().bounds.useContents { origin.y }
                        expect(scrolledOriginY > 0.0).toBe(true)

                        val botShot = (MacosNativeWindowHost.captureWindowScreenshot(winImpl, w, h)).also { expect(it).toBeNotNull() }!!
                        val botPx = imageBufferToArgb(botShot)
                        expect(countDifferingPixels(topPx, botPx, w) > 0).toBe(true)

                        val yScan = (yStart + 2) until (h - 2)
                        val topCentroid = verticalKnobDeviationCentroid(topPx, w, scrollerKnobX, yScan, refY = yScan.last)
                        val botCentroid = verticalKnobDeviationCentroid(botPx, w, scrollerKnobX, yScan, refY = yScan.first)
                        expect(topCentroid > 0.0 && botCentroid > topCentroid + 15.0).toBe(true)
                        inspectMounted?.invoke(handle)
                    } finally {
                        hostWin.removeChild(targetComp)
                        if (prevParent != null) {
                            if (prevIndex in 0..prevParent.children.size) {
                                prevParent.addChild(targetComp, prevIndex)
                            } else {
                                prevParent.addChild(targetComp)
                            }
                        }
                        hostWin.dispose()
                    }
                }

                var tableDocIsTableView = false
                verifyWidgetScrollsAndMovesNsScroller(scrollView, yStart = 0)
                verifyWidgetScrollsAndMovesNsScroller(lazyList, yStart = 0)
                verifyWidgetScrollsAndMovesNsScroller(table, yStart = 30) { tableHandle ->
                    tableDocIsTableView = ((tableHandle.nsView as NSScrollView).documentView is NSTableView)
                }
                verifyWidgetScrollsAndMovesNsScroller(mdiWin1.contentScroll, yStart = 0)

                val mdiHost = Window(title = "MDI Desktop Check", initialSize = Size(w, h))
                mdiHost.addChild(mdi)
                mdiHost.show(factory)
                try {
                    val mdiWinImpl = mdiHost.nativeImpl as MacosWindowNativeImpl
                    MacosNativeWindowHost.captureWindowScreenshot(mdiWinImpl, w, h)
                    expect(tableDocIsTableView).toBe(true)
                    val mdiDeskView = (mdi.desktopSurface.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView
                    expect(mdiDeskView is MacosContainerView).toBe(true)
                } finally {
                    mdiHost.dispose()
                }
            }
    }


    it("testTabContainerAndTabIgnoreBootstrapTypeAndReflectSelectedTab") {
        withMacosBackend { factory ->
                val tcDanger = TabContainer().apply {
                    bootstrap.type = BootstrapType.DANGER
                    bootstrap.backgroundType = BootstrapType.DANGER
                }
                val t1 = Tab(title = "General").apply { bootstrap.type = BootstrapType.DANGER }
                val t2 = Tab(title = "Network").apply { bootstrap.type = BootstrapType.SUCCESS }
                val t3 = Tab(title = "Privacy").apply { bootstrap.type = BootstrapType.WARNING }
                tcDanger.addTab(t1, Label("General panel"))
                tcDanger.addTab(t2, Label("Network panel"))
                tcDanger.addTab(t3, Label("Privacy panel"))

                val tcNone = TabContainer()
                tcNone.addTab(Tab(title = "General"), Label("General panel"))
                tcNone.addTab(Tab(title = "Network"), Label("Network panel"))
                tcNone.addTab(Tab(title = "Privacy"), Label("Privacy panel"))

                val w = 360
                val h = 80
                val (dangerPx, _) = captureSingleComponentArgb(factory, tcDanger, w, h, darkMode = false) { dangerHandle ->
                    val tabsView = (dangerHandle.nsView as? MacosTabContainerView).also { expect(it).toBeNotNull() }!!
                    expect(tabsView.stripView.subviews.size).toEqual(3)
                }
                val (nonePx, _) = captureSingleComponentArgb(factory, tcNone, w, h, darkMode = false)

                expect(countOpaque(dangerPx, w, yRange = 0 until 38) > 0).toBe(true)
                expect(countDifferingPixels(dangerPx, nonePx, w)).toEqual(0)

                // Switch selection on a mounted TabContainer window and confirm pixels change in both deselected & newly selected segments
                tcDanger.style.apply {
                    width = CssLength.px(w)
                    height = CssLength.px(h)
                }
                val win = Window(title = "Tab Switch Capture", initialSize = Size(w, h))
                win.addChild(tcDanger)
                win.show(factory)
                try {
                    val winImpl = win.nativeImpl as MacosWindowNativeImpl
                    val firstPx = imageBufferToArgb((MacosNativeWindowHost.captureWindowScreenshot(winImpl, w, h)).also { expect(it).toBeNotNull() }!!)
                    tcDanger.selectedIndex = 2
                    val tab3Px = imageBufferToArgb((MacosNativeWindowHost.captureWindowScreenshot(winImpl, w, h)).also { expect(it).toBeNotNull() }!!)
                    expect(countDifferingPixels(firstPx, tab3Px, w, xRange = 0 until (w / 3), yRange = 0 until 38) > 0).toBe(true)
                    expect(countDifferingPixels(firstPx, tab3Px, w, xRange = (2 * w / 3) until w, yRange = 0 until 38) > 0).toBe(true)
                } finally {
                    win.dispose()
                }
            }
    }


    it("testStandardNonButtonControlsIgnoreBootstrapTypeAndNeverTint") {
        withMacosBackend { factory ->
                val checkNone = CheckBox("Agree", checked = true)
                val checkDanger = CheckBox("Agree", checked = true).apply { bootstrap.type = BootstrapType.DANGER }
                val radioNone = RadioButton("opt", "Option A", checked = true)
                val radioDanger = RadioButton("opt", "Option A", checked = true).apply { bootstrap.type = BootstrapType.DANGER }
                val switchNone = Switch("Wi-Fi", checked = true)
                val switchDanger = Switch("Wi-Fi", checked = true).apply { bootstrap.type = BootstrapType.DANGER }
                val sliderNone = Slider(value = 25.0, min = 0.0, max = 100.0)
                val sliderDanger = Slider(value = 25.0, min = 0.0, max = 100.0).apply { bootstrap.type = BootstrapType.DANGER }
                val sliderHigh = Slider(value = 80.0, min = 0.0, max = 100.0).apply { bootstrap.type = BootstrapType.DANGER }
                val rangeDanger = RangeSlider(minValue = 30.0, maxValue = 70.0).apply { bootstrap.type = BootstrapType.DANGER }
                val selectNone = Select(listOf(SelectOption("a", "Alpha"), SelectOption("b", "Beta")))
                val selectDanger = Select(listOf(SelectOption("a", "Alpha"), SelectOption("b", "Beta"))).apply {
                    bootstrap.type = BootstrapType.DANGER
                }
                val comboDanger = ComboBox(listOf(SelectOption("x", "Combo"))).apply {
                    bootstrap.type = BootstrapType.DANGER
                }
                val textDanger = TextField(value = "hello").apply { bootstrap.type = BootstrapType.DANGER }
                val numDanger = NumberField(numericValue = 42.0).apply { bootstrap.type = BootstrapType.DANGER }
                val textAreaDanger = TextArea(value = "notes").apply { bootstrap.type = BootstrapType.DANGER }
                val spinnerDanger = Spinner(label = "").apply { bootstrap.type = BootstrapType.DANGER }
                val collapsibleNone = CollapsiblePanel(title = "Advanced", expanded = true)
                val collapsibleDanger = CollapsiblePanel(title = "Advanced", expanded = true).apply {
                    bootstrap.type = BootstrapType.DANGER
                }
                val containerDanger = Container().apply {
                    bootstrap.type = BootstrapType.DANGER
                    bootstrap.backgroundType = BootstrapType.DANGER
                }

                // Standard Container with BootstrapType must NOT render a tinted/opaque box
                val (containerPx, _) = captureSingleComponentArgb(factory, containerDanger, 160, 60) { containerHandle ->
                    expect(containerHandle.nsView is MacosContainerView).toBe(true)
                }
                expect(countOpaque(containerPx, 160)).toEqual(0)

                // Verify mounted AppKit classes inside an attached Window
                val inspectWin = Window(title = "Non-Button Classes", initialSize = Size(320, 420))
                val inspectHost = Container().apply {
                    addChild(checkDanger)
                    addChild(radioDanger)
                    addChild(switchDanger)
                    addChild(sliderDanger)
                    addChild(rangeDanger)
                    addChild(selectDanger)
                    addChild(comboDanger)
                    addChild(textDanger)
                    addChild(numDanger)
                    addChild(textAreaDanger)
                    addChild(spinnerDanger)
                    addChild(collapsibleDanger)
                }
                inspectWin.setContent(inspectHost)
                inspectWin.show(factory)
                try {
                    expect((checkDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSButton).toBe(true)
                    expect((radioDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSButton).toBe(true)
                    val switchView = (switchDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView
                    expect(switchView is NSSwitch || switchView is MacosSwitchLabeledView).toBe(true)
                    expect((sliderDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSSlider).toBe(true)
                    expect((rangeDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSSlider).toBe(true)
                    expect((selectDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSPopUpButton).toBe(true)
                    expect((comboDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSComboBox).toBe(true)
                    expect((textDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSTextField).toBe(true)
                    expect((numDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView).toBeNotNull()
                    val taScroll = (textAreaDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? NSScrollView
                    expect(taScroll).toBeNotNull(); if (taScroll == null) throw AssertionError("Expected taScroll to be non-null")
                    expect(taScroll.documentView is NSTextView).toBe(true)
                    val spView = (spinnerDanger.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? NSProgressIndicator
                    expect(spView).toBeNotNull(); if (spView == null) throw AssertionError("Expected spView to be non-null")
                    expect(spView.style).toEqual(NSProgressIndicatorStyleSpinning)
                    expect((collapsibleDanger.headerButton.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView is NSButton).toBe(true)
                } finally {
                    inspectHost.clearChildren()
                    inspectWin.close()
                    inspectWin.dispose()
                }

                // Compare identical pixels between NONE and DANGER across non-button native AppKit controls
                fun assertPairIdentical(a: AbstractComponent, b: AbstractComponent, width: Int = 180, height: Int = 32) {
                    val (pxA, _) = captureSingleComponentArgb(factory, a, width, height)
                    val (pxB, _) = captureSingleComponentArgb(factory, b, width, height)
                    expect(countOpaque(pxA, width) > 0).toBe(true)
                    expect(countDifferingPixels(pxA, pxB, width)).toEqual(0)
                }

                assertPairIdentical(checkNone, checkDanger)
                assertPairIdentical(radioNone, radioDanger)
                assertPairIdentical(switchNone, switchDanger)
                assertPairIdentical(sliderNone, sliderDanger, width = 200, height = 28)
                assertPairIdentical(selectNone, selectDanger, width = 180, height = 30)
                assertPairIdentical(collapsibleNone, collapsibleDanger, width = 200, height = 44)

                // Slider 25 vs 80 moves AppKit knob/fill visibly
                val (sLowPx, _) = captureSingleComponentArgb(factory, sliderNone, 200, 28)
                val (sHighPx, _) = captureSingleComponentArgb(factory, sliderHigh, 200, 28)
                expect(countDifferingPixels(sLowPx, sHighPx, 200) > 20).toBe(true)
            }
    }


    it("testButtonsOnlyRetainAppKitNsButtonAndBootstrapTintControl") {
        withMacosBackend { factory ->
                val btnNative = Button("Save", type = BootstrapType.NONE)
                val btnDanger = Button("Delete", type = BootstrapType.DANGER)
                val btnPrimary = Button("Apply", type = BootstrapType.PRIMARY)
                val iconDanger = IconButton(icon = "+", type = BootstrapType.DANGER).apply { outline = false }
                val toggleSelected = ToggleButton("Bold", selected = true, type = BootstrapType.DANGER)
                val dropdownDanger = DropdownButton(label = "Actions").apply { bootstrap.type = BootstrapType.DANGER }
                val splitDanger = SplitDropdownButton(label = "Export").apply { bootstrap.type = BootstrapType.DANGER }

                val w = 120
                val h = 36
                val isMacos26Plus = NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
                    cValue<NSOperatingSystemVersion> {
                        majorVersion = 26
                        minorVersion = 0
                        patchVersion = 0
                    }
                )
                val selTintProminence = NSSelectorFromString("setTintProminence:")

                val (nativePx, _) = captureSingleComponentArgb(factory, btnNative, w, h) { nativeHandle ->
                    expect((btnNative.ensureNativeImpl() as MacosButtonNativeImpl).isNativeDefaultButtonMode()).toBe(true)
                    val nativeNsBtn = (nativeHandle.nsView as? NSButton).also { expect(it).toBeNotNull() }!!
                    expect(nativeNsBtn.isBordered()).toBe(true)
                    expect(nativeNsBtn.bezelColor == null && nativeNsBtn.contentTintColor == null).toBe(true)
                    if (isMacos26Plus && nativeNsBtn.respondsToSelector(selTintProminence)) {
                        expect(nativeNsBtn.bezelStyle).toEqual(NSBezelStyleGlass)
                        expect((nativeNsBtn.valueForKey("tintProminence") as? NSNumber)?.integerValue).toEqual(0L)
                    }
                }
                expect(countOpaque(nativePx, w) > 0).toBe(true)

                for (btn in listOf(btnDanger, iconDanger, toggleSelected)) {
                    captureSingleComponentArgb(factory, btn, w, h) { tintedHandle ->
                        val impl = btn.ensureNativeImpl() as MacosButtonNativeImpl
                        expect(impl.isNativeDefaultButtonMode()).toBe(false)
                        val nsBtn = (tintedHandle.nsView as? NSButton).also { expect(it).toBeNotNull() }!!
                        expect(nsBtn.isBordered()).toBe(true)
                        val bezel = (nsBtn.bezelColor).also { expect(it).toBeNotNull() }!!
                        val bezelRgba = MacosAppKitAppearance.toRgbaColor(bezel)
                        expect(bezelRgba.r - bezelRgba.g >= 60 && bezelRgba.r - bezelRgba.b >= 60).toBe(true)
                        expect(nsBtn.hasDestructiveAction()).toBe(true)
                        if (isMacos26Plus && nsBtn.respondsToSelector(selTintProminence)) {
                            expect(nsBtn.bezelStyle).toEqual(NSBezelStyleGlass)
                            expect((nsBtn.valueForKey("tintProminence") as? NSNumber)?.integerValue).toEqual(2L)
                        }
                    }
                }

                // PRIMARY sets a distinct blue-dominant native bezelColor on NSButton
                captureSingleComponentArgb(factory, btnPrimary, w, h) { primaryHandle ->
                    val primaryNsBtn = (primaryHandle.nsView as? NSButton).also { expect(it).toBeNotNull() }!!
                    val primaryBezel = (primaryNsBtn.bezelColor).also { expect(it).toBeNotNull() }!!
                    val primaryBezelRgba = MacosAppKitAppearance.toRgbaColor(primaryBezel)
                    expect(primaryBezelRgba.b - primaryBezelRgba.r >= 60).toBe(true)
                    expect(primaryNsBtn.hasDestructiveAction()).toBe(false)
                    if (isMacos26Plus && primaryNsBtn.respondsToSelector(selTintProminence)) {
                        expect(primaryNsBtn.bezelStyle).toEqual(NSBezelStyleGlass)
                        expect((primaryNsBtn.valueForKey("tintProminence") as? NSNumber)?.integerValue).toEqual(2L)
                    }
                }

                // Outline uses NSBezelStyleGlass + contentTintColor + tintProminence=3 on macOS 26+ (borderless fallback pre-26);
                // LINK remains borderless with contentTintColor.
                val btnOutlineDanger = Button("Outline", type = BootstrapType.DANGER).apply { outline = true }
                val btnOutlinePrimary = Button("Outline", type = BootstrapType.PRIMARY).apply { outline = true }
                val (outlineDangerPx, _) = captureSingleComponentArgb(factory, btnOutlineDanger, w, h) { outlineHandle ->
                    val outlineNsBtn = (outlineHandle.nsView as? NSButton).also { expect(it).toBeNotNull() }!!
                    if (isMacos26Plus && outlineNsBtn.respondsToSelector(selTintProminence)) {
                        expect(outlineNsBtn.bezelStyle).toEqual(NSBezelStyleGlass)
                        expect(outlineNsBtn.isBordered()).toBe(true)
                        expect(outlineNsBtn.showsBorderOnlyWhileMouseInside()).toBe(false)
                        expect(outlineNsBtn.bezelColor).toBeNull()
                        expect((outlineNsBtn.valueForKey("tintProminence") as? NSNumber)?.integerValue).toEqual(3L)
                    } else {
                        expect(outlineNsBtn.isBordered()).toBe(false)
                        expect(outlineNsBtn.showsBorderOnlyWhileMouseInside()).toBe(true)
                    }
                    val tintColor = (outlineNsBtn.contentTintColor).also { expect(it).toBeNotNull() }!!
                    val tintRgba = MacosAppKitAppearance.toRgbaColor(tintColor)
                    expect(tintRgba.r - tintRgba.g >= 60 && tintRgba.r - tintRgba.b >= 60).toBe(true)
                }
                val (outlinePrimaryPx, _) = captureSingleComponentArgb(factory, btnOutlinePrimary, w, h)
                expect(countRedDominantPixels(outlineDangerPx) > 20).toBe(true)
                expect(countDifferingPixels(outlineDangerPx, outlinePrimaryPx, w) > 20).toBe(true)
                expect(countDifferingPixels(nativePx, outlineDangerPx, w) > 20).toBe(true)

                val btnLink = Button("Docs", type = BootstrapType.LINK)
                captureSingleComponentArgb(factory, btnLink, w, h) { linkHandle ->
                    val linkNsBtn = (linkHandle.nsView as? NSButton).also { expect(it).toBeNotNull() }!!
                    expect(linkNsBtn.isBordered()).toBe(false)
                    expect(linkNsBtn.bezelColor).toBeNull()
                    expect(linkNsBtn.contentTintColor).toBeNotNull()
                }

                // Non-styled Button ignores unsupported CSS aesthetic overrides outside custom style engine
                val btnCssIgnored = Button("Save", type = BootstrapType.NONE).apply {
                    style.backgroundColor = com.nexustools.genericui.style.color.RgbaColor(220, 20, 40, 255)
                    style.borderColor = com.nexustools.genericui.style.color.RgbaColor(0, 220, 40, 255)
                    style.borderWidth = com.nexustools.genericui.style.css.CssEdgeLengths.all(CssLength.px(3f))
                }
                val (cssIgnoredPx, _) = captureSingleComponentArgb(factory, btnCssIgnored, w, h) { cssIgnoredHandle ->
                    val cssIgnoredNsBtn = (cssIgnoredHandle.nsView as? NSButton).also { expect(it).toBeNotNull() }!!
                    expect(cssIgnoredNsBtn.bezelColor).toBeNull()
                }
                expect(countRedDominantPixels(cssIgnoredPx)).toEqual(0)
                expect(countDifferingPixels(nativePx, cssIgnoredPx, w)).toEqual(0)

                // DropdownButton & SplitDropdownButton must remain native AppKit popups and ignore BootstrapType.DANGER
                val (dropPx, _) = captureSingleComponentArgb(factory, dropdownDanger, w, h) { dropHandle ->
                    expect(dropHandle.nsView is NSPopUpButton).toBe(true)
                }
                expect(countRedDominantPixels(dropPx)).toEqual(0)

                val (splitPx, _) = captureSingleComponentArgb(factory, splitDanger, 160, h) { splitHandle ->
                    expect(splitHandle.nsView is MacosSplitDropdownView).toBe(true)
                }
                expect(countRedDominantPixels(splitPx)).toEqual(0)
            }
    }
}
