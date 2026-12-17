@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSAppearance
import platform.AppKit.NSAppearanceNameAqua
import platform.AppKit.NSAppearanceNameDarkAqua
import platform.AppKit.NSColor
import platform.AppKit.NSGlassEffectView
import platform.AppKit.NSGlassEffectViewStyle
import platform.AppKit.NSGraphicsContext
import platform.AppKit.NSView
import platform.AppKit.NSVisualEffectBlendingMode
import platform.AppKit.NSVisualEffectMaterialTitlebar
import platform.AppKit.NSVisualEffectState
import platform.AppKit.NSVisualEffectView
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextSetFillColorWithColor
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSMakeRect
import platform.Foundation.NSPoint
import platform.Foundation.NSRect
import platform.Foundation.NSSize

private class NonInteractiveUnifiedHeaderGlassView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSGlassEffectView(frameRect) {

    init {
        setWantsLayer(true)
        style = NSGlassEffectViewStyle.NSGlassEffectViewStyleRegular
        cornerRadius = 0.0
    }

    override fun isFlipped(): Boolean = true

    override fun hitTest(point: CValue<NSPoint>): NSView? = null
}

private class MacosUnifiedHeaderForegroundView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSView(frameRect) {

    init {
        setWantsLayer(true)
    }

    override fun isFlipped(): Boolean = true

    override fun hitTest(point: CValue<NSPoint>): NSView? = null

    override fun drawRect(dirtyRect: CValue<NSRect>) {
        val (w, h) = bounds.useContents { size.width to size.height }
        if (w <= 0.0 || h < 2.0) return
        val ctx = NSGraphicsContext.currentContext?.CGContext ?: return
        CGContextSetFillColorWithColor(ctx, NSColor.separatorColor.CGColor)
        CGContextFillRect(ctx, CGRectMake(0.0, h - 1.0, w, 1.0))
    }
}

/**
 * Unified AppKit backdrop view spanning both the native macOS titlebar band (`0 until titleBarInsetTopPx`)
 * and a stacked [MacosNavbarNativeImpl] directly beneath it so there is zero horizontal seam between
 * the titlebar and navbar chrome.
 */
internal class MacosUnifiedHeaderBarView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSView(frameRect) {

    private var darkTheme: Boolean = true
    private var lastChromeDarkTheme: Boolean? = null
    private var lastChromeWidthPx: Int = -1
    private var lastChromeHeightPx: Int = -1

    private val glassEffectView: NonInteractiveUnifiedHeaderGlassView? =
        if (MacosCardNativeImpl.isMacos26GlassSupported()) {
            NonInteractiveUnifiedHeaderGlassView(NSMakeRect(0.0, 0.0, 0.0, 0.0))
        } else {
            null
        }

    internal val glassBackdropView: NSGlassEffectView?
        get() = glassEffectView

    private val visualEffectView: NSVisualEffectView? =
        if (glassEffectView == null) {
            NSVisualEffectView(NSMakeRect(0.0, 0.0, 0.0, 0.0)).apply {
                setMaterial(NSVisualEffectMaterialTitlebar)
                setBlendingMode(NSVisualEffectBlendingMode.NSVisualEffectBlendingModeWithinWindow)
                setState(NSVisualEffectState.NSVisualEffectStateActive)
            }
        } else {
            null
        }

    private val backdropView: NSView
        get() = glassEffectView ?: visualEffectView!!

    private val foregroundView = MacosUnifiedHeaderForegroundView(NSMakeRect(0.0, 0.0, 0.0, 0.0))

    init {
        setWantsLayer(true)
        addSubview(backdropView)
        addSubview(foregroundView)
        applyAppearance()
    }

    override fun isFlipped(): Boolean = true

    override fun hitTest(point: CValue<NSPoint>): NSView? = null

    override fun setFrameSize(newSize: CValue<NSSize>) {
        super.setFrameSize(newSize)
        val (w, h) = newSize.useContents { width to height }
        val r = CGRectMake(0.0, 0.0, w.coerceAtLeast(0.0), h.coerceAtLeast(0.0))
        backdropView.setFrame(r)
        foregroundView.setFrame(r)
        foregroundView.setNeedsDisplay(true)
    }

    fun updateChromeAppearance(darkTheme: Boolean, widthPx: Int, heightPx: Int) {
        val themeChanged = lastChromeDarkTheme != darkTheme
        val sizeChanged = lastChromeWidthPx != widthPx || lastChromeHeightPx != heightPx
        if (!themeChanged && !sizeChanged) return
        lastChromeDarkTheme = darkTheme
        lastChromeWidthPx = widthPx
        lastChromeHeightPx = heightPx
        this.darkTheme = darkTheme
        if (themeChanged) {
            applyAppearance()
        }
        if (sizeChanged) {
            val w = widthPx.coerceAtLeast(0).toDouble()
            val h = heightPx.coerceAtLeast(0).toDouble()
            setFrame(CGRectMake(0.0, 0.0, w, h))
            val inner = CGRectMake(0.0, 0.0, w, h)
            backdropView.setFrame(inner)
            foregroundView.setFrame(inner)
        }
        foregroundView.setNeedsDisplay(true)
    }

    private fun applyAppearance() {
        val appearanceName = if (darkTheme) NSAppearanceNameDarkAqua else NSAppearanceNameAqua
        val appearance = NSAppearance.appearanceNamed(appearanceName)
        setAppearance(appearance)
        backdropView.setAppearance(appearance)
        foregroundView.setAppearance(appearance)
    }
}
