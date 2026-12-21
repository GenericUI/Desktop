@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.enums.ui.GlassSurfaceStyle
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSAppearance
import platform.AppKit.NSAppearanceNameAqua
import platform.AppKit.NSAppearanceNameDarkAqua
import platform.AppKit.NSGlassEffectView
import platform.AppKit.NSGlassEffectViewStyle
import platform.AppKit.NSView
import platform.AppKit.NSVisualEffectBlendingMode
import platform.AppKit.NSVisualEffectMaterialHUDWindow
import platform.AppKit.NSVisualEffectMaterialHeaderView
import platform.AppKit.NSVisualEffectState
import platform.AppKit.NSVisualEffectView
import platform.CoreGraphics.CGPoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect
import kotlin.math.min

private class NonInteractiveGlassBackdropView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSGlassEffectView(frameRect) {

    init {
        setWantsLayer(true)
    }

    override fun isFlipped(): Boolean = true

    override fun hitTest(point: CValue<CGPoint>): NSView? = null
}

private class NonInteractiveVisualEffectBackdropView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSVisualEffectView(frameRect) {

    init {
        setWantsLayer(true)
        setBlendingMode(NSVisualEffectBlendingMode.NSVisualEffectBlendingModeWithinWindow)
        setState(NSVisualEffectState.NSVisualEffectStateActive)
    }

    override fun isFlipped(): Boolean = true

    override fun hitTest(point: CValue<CGPoint>): NSView? = null
}

/**
 * Manages an optional non-interactive `NSGlassEffectView` (macOS 26+) or `NSVisualEffectView`
 * (pre-26 macOS) backdrop subview pinned behind a container or control's foreground children.
 */
internal class MacosGlassBackdropSupport(
    private val owner: DesktopBaseNativeImpl<MacosViewHandle>
) {
    private var glassBackdropView: NonInteractiveGlassBackdropView? = null
    private var visualEffectBackdropView: NonInteractiveVisualEffectBackdropView? = null
    internal var topUnifiedExtensionPx: Double = 0.0

    fun activeBackdropView(): NSView? = glassBackdropView ?: visualEffectBackdropView

    fun resolveEffectiveCornerRadius(width: Double, height: Double): Double {
        val raw = owner.glassSurfaceCornerRadiusPx ?: return 0.0
        val positive = raw.toDouble().coerceAtLeast(0.0)
        if (width <= 0.0 || height <= 0.0) {
            return if (raw >= 999f) 0.0 else positive
        }
        val maxHalf = min(width, height) * 0.5
        return if (raw >= 999f) maxHalf else min(positive, maxHalf)
    }

    fun syncForHost(hostView: NSView?, width: Double, height: Double): Boolean {
        val style = owner.glassSurfaceStyle
        val shouldHostGlass = style != GlassSurfaceStyle.NONE &&
            !owner.isHostedInCustomStyleEngine()
        if (!shouldHostGlass) {
            return clearBackdrop()
        }
        val safeW = width.coerceAtLeast(0.0)
        val safeH = height.coerceAtLeast(0.0)
        val ext = topUnifiedExtensionPx.coerceAtLeast(0.0)
        val radius = resolveEffectiveCornerRadius(safeW, safeH + ext)
        val darkTheme = MacosAppKitAppearance.isDarkTheme(owner.nativeWidget)
        val appearanceName = if (darkTheme) NSAppearanceNameDarkAqua else NSAppearanceNameAqua
        val appearance = NSAppearance.appearanceNamed(appearanceName)
        if (ext > 0.0) {
            hostView?.layer?.masksToBounds = false
        }

        if (MacosCardNativeImpl.isMacos26GlassSupported()) {
            var changed = false
            visualEffectBackdropView?.let { old ->
                old.removeFromSuperview()
                visualEffectBackdropView = null
                changed = true
            }
            val gv = glassBackdropView ?: NonInteractiveGlassBackdropView(
                NSMakeRect(0.0, -ext, safeW, safeH + ext)
            ).also {
                glassBackdropView = it
                changed = true
            }
            gv.style = when (style) {
                GlassSurfaceStyle.CLEAR -> NSGlassEffectViewStyle.NSGlassEffectViewStyleClear
                GlassSurfaceStyle.SUBTLE,
                GlassSurfaceStyle.REGULAR,
                GlassSurfaceStyle.NONE -> NSGlassEffectViewStyle.NSGlassEffectViewStyleRegular
            }
            gv.cornerRadius = radius
            gv.setAlphaValue(if (style == GlassSurfaceStyle.SUBTLE) 0.85 else 1.0)
            gv.setAppearance(appearance)
            gv.setFrame(NSMakeRect(0.0, -ext, safeW, safeH + ext))
            if (hostView != null && !isSameObjcObject(gv.superview, hostView)) {
                changed = true
            }
            return changed
        } else {
            var changed = false
            glassBackdropView?.let { old ->
                old.contentView = null
                old.removeFromSuperview()
                glassBackdropView = null
                changed = true
            }
            val vev = visualEffectBackdropView ?: NonInteractiveVisualEffectBackdropView(
                NSMakeRect(0.0, -ext, safeW, safeH + ext)
            ).also {
                visualEffectBackdropView = it
                changed = true
            }
            vev.setMaterial(
                when (style) {
                    GlassSurfaceStyle.SUBTLE -> NSVisualEffectMaterialHeaderView
                    GlassSurfaceStyle.CLEAR,
                    GlassSurfaceStyle.REGULAR,
                    GlassSurfaceStyle.NONE -> NSVisualEffectMaterialHUDWindow
                }
            )
            vev.setAlphaValue(
                when (style) {
                    GlassSurfaceStyle.CLEAR -> 0.82
                    GlassSurfaceStyle.SUBTLE -> 0.90
                    else -> 1.0
                }
            )
            vev.setAppearance(appearance)
            vev.setFrame(NSMakeRect(0.0, -ext, safeW, safeH + ext))
            vev.layer?.let { layer ->
                layer.cornerRadius = radius
                layer.masksToBounds = radius > 0.0
            }
            if (hostView != null && !isSameObjcObject(vev.superview, hostView)) {
                changed = true
            }
            return changed
        }
    }

    fun syncFrame(hostView: NSView?) {
        val active = activeBackdropView() ?: return
        val w: Double
        val h: Double
        if (hostView != null) {
            val dims = hostView.bounds.useContents { size.width to size.height }
            w = dims.first.coerceAtLeast(0.0)
            h = dims.second.coerceAtLeast(0.0)
        } else {
            w = owner.nativeWidget.bounds.width.coerceAtLeast(0).toDouble()
            h = owner.nativeWidget.bounds.height.coerceAtLeast(0).toDouble()
        }
        val ext = topUnifiedExtensionPx.coerceAtLeast(0.0)
        if (ext > 0.0) {
            hostView?.layer?.masksToBounds = false
        }
        active.setFrame(NSMakeRect(0.0, -ext, w, h + ext))
        val radius = resolveEffectiveCornerRadius(w, h + ext)
        glassBackdropView?.let { it.cornerRadius = radius }
        visualEffectBackdropView?.layer?.let { layer ->
            layer.cornerRadius = radius
            layer.masksToBounds = radius > 0.0
        }
    }

    fun clearBackdrop(): Boolean {
        var changed = false
        glassBackdropView?.let { gv ->
            gv.contentView = null
            gv.removeFromSuperview()
            glassBackdropView = null
            changed = true
        }
        visualEffectBackdropView?.let { vev ->
            vev.removeFromSuperview()
            visualEffectBackdropView = null
            changed = true
        }
        return changed
    }

    fun dispose() {
        val gv = glassBackdropView
        val vev = visualEffectBackdropView
        glassBackdropView = null
        visualEffectBackdropView = null
        MacosAppKitDispatch.onMainOrDefer {
            gv?.contentView = null
            gv?.removeFromSuperview()
            vev?.removeFromSuperview()
        }
    }
}
