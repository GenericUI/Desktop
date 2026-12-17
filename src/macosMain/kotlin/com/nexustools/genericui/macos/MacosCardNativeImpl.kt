@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import kotlin.math.abs
import kotlinx.cinterop.cValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSColor
import platform.AppKit.NSGlassEffectView
import platform.AppKit.NSGlassEffectViewStyle
import platform.AppKit.NSView
import platform.Foundation.NSClassFromString
import platform.Foundation.NSMakeRect
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo

/**
 * macOS AppKit implementation of `Card` (`genericui:card` / `classPrefix == "card"`).
 *
 * On macOS 26+ (when not inside a custom style engine subtree), backs the card with native
 * [NSGlassEffectView] (`NSGlassEffectViewStyleRegular`, `cornerRadius = 12.0`, `tintColor`
 * resolved strictly from semantic `BootstrapType`), ignoring unsupported CSS aesthetics.
 * Pre-macOS 26 falls back to [com.nexustools.genericui.system.style.SemanticSurfaceStyleResolver].
 */
internal class MacosCardNativeImpl(
    nativeWidget: MacosViewHandle,
    classPrefix: String = "card",
    tagName: String = "genericui:card"
) : MacosContainerNativeImpl(
    nativeWidget = nativeWidget,
    classPrefix = classPrefix,
    containerTagName = tagName,
    bindsContainerViewAsRootNsView = false
) {

    private var glassView: NSGlassEffectView? = null
    private var lastAppliedGlassConfigured: Boolean = false
    private var lastAppliedGlassTintRgba: RgbaColor? = null
    private var lastAppliedGlassTintSet: Boolean = false
    private var lastAppliedGlassContentW: Double = -1.0
    private var lastAppliedGlassContentH: Double = -1.0

    init {
        nativeWidget.viewMaterializer = { ensureCardHostView() }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureCardHostView()
        }
    }

    override fun activeHostView(): NSView? = glassView ?: containerView

    private fun shouldUseNativeGlass(): Boolean =
        !isHostedInCustomStyleEngine() && isMacos26GlassSupported()

    private fun resolveCardGlassTintRgba(darkTheme: Boolean): RgbaColor? {
        val semanticType = styleSnapshot.backgroundType?.takeIf { it.isSemantic }
            ?: styleSnapshot.type?.takeIf { it.isSemantic }
        return semanticType?.let {
            BootstrapColorPalette.resolveColor(it, darkTheme)
        }
    }

    private fun resetGlassTracking() {
        lastAppliedGlassConfigured = false
        lastAppliedGlassTintRgba = null
        lastAppliedGlassTintSet = false
        lastAppliedGlassContentW = -1.0
        lastAppliedGlassContentH = -1.0
    }

    private fun syncGlassPropertiesIfNeeded(gv: NSGlassEffectView, darkTheme: Boolean) {
        if (!lastAppliedGlassConfigured) {
            gv.style = NSGlassEffectViewStyle.NSGlassEffectViewStyleRegular
            gv.cornerRadius = CARD_GLASS_CORNER_RADIUS_PT
            lastAppliedGlassConfigured = true
        }
        val nextRgba = resolveCardGlassTintRgba(darkTheme)
        if (!lastAppliedGlassTintSet || nextRgba != lastAppliedGlassTintRgba) {
            gv.tintColor = nextRgba?.let { MacosAppKitAppearance.toNsColor(it) }
            lastAppliedGlassTintRgba = nextRgba
            lastAppliedGlassTintSet = true
        }
    }

    private fun syncGlassContentFrameIfNeeded(content: MacosContainerView, targetW: Double, targetH: Double) {
        if (targetW != lastAppliedGlassContentW || targetH != lastAppliedGlassContentH) {
            val frameMatches = content.frame.useContents {
                abs(origin.x) < 0.01 &&
                    abs(origin.y) < 0.01 &&
                    abs(size.width - targetW) < 0.01 &&
                    abs(size.height - targetH) < 0.01
            }
            if (!frameMatches) {
                content.setFrame(NSMakeRect(0.0, 0.0, targetW, targetH))
            }
            lastAppliedGlassContentW = targetW
            lastAppliedGlassContentH = targetH
        }
    }

    private fun syncGlassFrameAndContent(gv: NSGlassEffectView, content: MacosContainerView) {
        val (w, h) = gv.bounds.useContents { size.width to size.height }
        val targetW = if (w > 0.0) w else nativeWidget.bounds.width.coerceAtLeast(0).toDouble()
        val targetH = if (h > 0.0) h else nativeWidget.bounds.height.coerceAtLeast(0).toDouble()
        if (!isSameObjcObject(gv.contentView, content)) {
            content.removeFromSuperview()
            gv.contentView = content
            lastAppliedGlassContentW = -1.0
            lastAppliedGlassContentH = -1.0
        }
        syncGlassContentFrameIfNeeded(content, targetW, targetH)
    }

    private fun ensureCardHostView(): NSView {
        val content = ensureContainerView()
        val darkTheme = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        if (shouldUseNativeGlass()) {
            val existingGlass = glassView
            val gv = existingGlass ?: NSGlassEffectView(
                NSMakeRect(
                    0.0,
                    0.0,
                    nativeWidget.bounds.width.coerceAtLeast(0).toDouble(),
                    nativeWidget.bounds.height.coerceAtLeast(0).toDouble()
                )
            ).also { created ->
                glassView = created
                resetGlassTracking()
            }
            syncGlassPropertiesIfNeeded(gv, darkTheme)
            gv.setHidden(!nativeWidget.visible)
            gv.setAlphaValue(nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
            gv.setToolTip(nativeWidget.tooltipText)
            syncGlassFrameAndContent(gv, content)
            val prevMounted = nativeWidget.nsView
            if (prevMounted != null && !isSameObjcObject(prevMounted, gv)) {
                MacosAppKitDispatch.swapMountedView(nativeWidget, prevMounted, gv, this)
            } else {
                nativeWidget.nsView = gv
            }
            syncSemanticSurfaceAppearance()
            return gv
        }

        val prevGlass = glassView
        if (prevGlass != null) {
            prevGlass.contentView = null
            glassView = null
            resetGlassTracking()
            if (isSameObjcObject(nativeWidget.nsView, prevGlass)) {
                MacosAppKitDispatch.swapMountedView(nativeWidget, prevGlass, content, this)
            } else {
                prevGlass.removeFromSuperview()
            }
        }
        if (nativeWidget.nsView == null) {
            nativeWidget.nsView = content
        }
        content.setHidden(!nativeWidget.visible)
        content.setAlphaValue(nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
        content.setToolTip(nativeWidget.tooltipText)
        syncSemanticSurfaceAppearance()
        return content
    }

    override fun syncMacosContainerAppearance() {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { syncMacosContainerAppearance() }
            return
        }
        ensureCardHostView()
        super.syncMacosContainerAppearance()
    }

    internal override fun syncContainerSurfaceVisuals(
        view: MacosContainerView,
        darkTheme: Boolean,
        clipOverflow: Boolean
    ) {
        if (shouldUseNativeGlass()) {
            val gv = glassView
            if (gv != null) {
                syncGlassPropertiesIfNeeded(gv, darkTheme)
                syncGlassFrameAndContent(gv, view)
            }
            view.surfaceSupport.clearSurface()
            view.setWantsLayer(true)
            view.layer?.masksToBounds = clipOverflow
            return
        }
        super.syncContainerSurfaceVisuals(view, darkTheme, clipOverflow)
    }

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        if (MacosAppKitDispatch.isMainThread()) {
            val gv = glassView
            val content = containerView
            if (gv != null && content != null) {
                syncGlassContentFrameIfNeeded(
                    content = content,
                    targetW = width.toDouble().coerceAtLeast(0.0),
                    targetH = height.toDouble().coerceAtLeast(0.0)
                )
            }
        }
        super.layoutChildrenInBounds(width, height)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) onNativeBoundsChanged(nativeWidget.bounds)
            }
            return
        }
        val existingGlass = glassView
        val existingContent = containerView
        val gv: NSGlassEffectView? = if (existingGlass != null && existingContent != null && shouldUseNativeGlass()) {
            existingGlass
        } else {
            ensureCardHostView()
            glassView
        }
        if (gv != null) {
            val content = ensureContainerView()
            val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
            val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
            MacosAppKitDispatch.applyFrameAndTransform(
                view = gv,
                bounds = framed,
                transform = nativeWidget.cssTransform,
                useAlignmentRectExpansion = false,
                knownHandle = nativeWidget
            )
            val w = rect.width.coerceAtLeast(0).toDouble()
            val h = rect.height.coerceAtLeast(0).toDouble()
            syncGlassContentFrameIfNeeded(content, w, h)
            syncInteractiveSurfaceFrameIfNeeded(content.interactiveSurfaceView, w, h)
        } else {
            super.onNativeBoundsChanged(rect)
        }
    }

    override fun dispose() {
        val gv = glassView
        glassView = null
        resetGlassTracking()
        MacosAppKitDispatch.onMainOrDefer {
            gv?.contentView = null
            gv?.removeFromSuperview()
        }
        super.dispose()
    }

    internal companion object {
        const val CARD_GLASS_CORNER_RADIUS_PT: Double = 12.0

        private val macos26GlassSupportedCached: Boolean by lazy {
            NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
                cValue<NSOperatingSystemVersion> {
                    majorVersion = 26
                    minorVersion = 0
                    patchVersion = 0
                }
            ) && NSClassFromString("NSGlassEffectView") != null
        }

        fun isMacos26GlassSupported(): Boolean = macos26GlassSupportedCached
    }
}
