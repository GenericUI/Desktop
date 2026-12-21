@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.apple.style.AppleBackdropFilterController
import com.nexustools.genericui.apple.style.AppleStyledSurfaceHelper
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.macos.impl.MacosBadgeView
import com.nexustools.genericui.macos.impl.MacosInteractiveLabelField
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.system.style.SemanticSurfacePaintSpec
import kotlinx.cinterop.CValue
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.toLong
import kotlinx.cinterop.useContents
import platform.AppKit.NSColorSpace
import platform.AppKit.NSControl
import platform.AppKit.NSView
import platform.AppKit.NSVisualEffectBlendingMode
import platform.AppKit.NSVisualEffectMaterialHUDWindow
import platform.AppKit.NSVisualEffectState
import platform.AppKit.NSVisualEffectView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowAbove
import platform.AppKit.NSWindowBelow
import platform.CoreGraphics.CGAffineTransformMakeTranslation
import platform.CoreGraphics.CGAffineTransformScale
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGImageRetain
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreImage.CIColor
import platform.CoreImage.CIImage
import platform.CoreImage.CIRenderTask
import platform.Foundation.CFBridgingRelease
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect
import platform.darwin.NSObject
import platform.IOSurface.IOSurfaceGetHeight
import platform.IOSurface.IOSurfaceGetWidth
import platform.QuartzCore.CAGradientLayer
import platform.QuartzCore.CALayer
import platform.QuartzCore.CAShapeLayer
import platform.QuartzCore.CATransaction
import platform.QuartzCore.kCAGravityResize
import kotlin.math.roundToInt

private class MacosNonInteractiveSurfaceView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0),
    private val onBackingPropertiesChanged: (() -> Unit)? = null
) : NSView(frameRect) {
    private var lastObservedBackingScale: Double = -1.0
    private var lastObservedColorSpace: NSColorSpace? = null

    init {
        setWantsLayer(true)
        layer?.contentsGravity = kCAGravityResize
    }

    override fun isFlipped(): Boolean = true

    override fun wantsUpdateLayer(): Boolean = true

    override fun updateLayer() {}

    override fun hitTest(point: CValue<CGPoint>): NSView? = null

    override fun viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        val win = window ?: return
        val scale = win.backingScaleFactor.takeIf { it >= 1.0 } ?: 1.0
        val cs = win.colorSpace
        if (lastObservedBackingScale <= 0.0) {
            lastObservedBackingScale = scale
            lastObservedColorSpace = cs
            return
        }
        if (lastObservedBackingScale == scale && isSameObjcObject(lastObservedColorSpace, cs)) {
            return
        }
        lastObservedBackingScale = scale
        lastObservedColorSpace = cs
        onBackingPropertiesChanged?.invoke()
    }
}

/**
 * Hardware-composited backdrop blur/filter view powered by public AppKit [NSVisualEffectView]
 * (`NSVisualEffectBlendingModeWithinWindow`, `NSVisualEffectMaterialHUDWindow`) and public CoreImage
 * `CIFilter` ([AppleBackdropFilterController.buildCoreImageFilters]).
 */
internal class MacosGpuBackdropView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0),
    private val onBackingPropertiesChanged: (() -> Unit)? = null
) : NSVisualEffectView(frameRect) {

    private var appliedFilter: CssFilter? = null
    private var lastObservedBackingScale: Double = -1.0
    private var lastObservedColorSpace: NSColorSpace? = null

    init {
        setWantsLayer(true)
        setMaterial(NSVisualEffectMaterialHUDWindow)
        setBlendingMode(NSVisualEffectBlendingMode.NSVisualEffectBlendingModeWithinWindow)
        setState(NSVisualEffectState.NSVisualEffectStateActive)
        setLayerUsesCoreImageFilters(true)
    }

    override fun isFlipped(): Boolean = true

    override fun hitTest(point: CValue<CGPoint>): NSView? = null

    override fun viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        val win = window ?: return
        val scale = win.backingScaleFactor.takeIf { it >= 1.0 } ?: 1.0
        val cs = win.colorSpace
        if (lastObservedBackingScale <= 0.0) {
            lastObservedBackingScale = scale
            lastObservedColorSpace = cs
            return
        }
        if (lastObservedBackingScale == scale && isSameObjcObject(lastObservedColorSpace, cs)) {
            return
        }
        lastObservedBackingScale = scale
        lastObservedColorSpace = cs
        onBackingPropertiesChanged?.invoke()
    }

    fun updateFilterAndGeometry(
        filter: CssFilter,
        cornerRadii: CssCornerRadii?,
        fallbackRadius: Float,
        boundsW: Double,
        boundsH: Double,
        scale: Double
    ) {
        setFrame(CGRectMake(0.0, 0.0, boundsW, boundsH))
        val backdropLayer = layer ?: return
        backdropLayer.hidden = false
        backdropLayer.opacity = 1.0f
        backdropLayer.contentsScale = scale
        AppleStyledSurfaceHelper.applyLayerCornerRadii(
            layer = backdropLayer,
            radii = cornerRadii,
            fallbackUniformPx = fallbackRadius,
            boundsWidth = boundsW,
            boundsHeight = boundsH,
            clipsToBounds = true,
            topLeftIsMinY = true
        )
        if (appliedFilter == filter) return
        appliedFilter = filter

        val nonBlurFilter = filter.copy(blur = null)
        backgroundFilters = if (nonBlurFilter.hasActiveEffects) {
            AppleBackdropFilterController.buildCoreImageFilters(nonBlurFilter)
        } else {
            emptyList<Any>()
        }
    }
}

private class PendingBackdropRender(
    val support: MacosSurfaceLayerSupport,
    val task: CIRenderTask,
    val layer: CALayer,
    val scale: Double,
    val layerContents: Any?
)

internal class MacosSurfaceLayerSupport(private val view: NSView) {

    internal companion object {
        private val EMPTY_SURFACE_SPEC: StyledVisualSpec = StyledVisualSpec()
        private var isCapturingBackdrop: Boolean = false
        private var suppressLayoutBackdropRefreshDepth: Int = 0
        private var backdropBatchDepth: Int = 0
        private val pendingBackdropRenders = ArrayList<PendingBackdropRender>()
        private val activeBackdropSupports = LinkedHashSet<MacosSurfaceLayerSupport>()

        internal inline fun <T> withLayoutBackdropRefreshSuppressed(block: () -> T): T {
            suppressLayoutBackdropRefreshDepth++
            return try {
                block()
            } finally {
                suppressLayoutBackdropRefreshDepth--
            }
        }

        internal fun beginBackdropRenderBatch() {
            backdropBatchDepth++
        }

        internal fun endBackdropRenderBatch() {
            backdropBatchDepth--
            if (backdropBatchDepth == 0 && pendingBackdropRenders.isNotEmpty()) {
                flushPendingBackdropRenders()
            }
        }

        internal inline fun <T> withBatchedBackdropRenders(block: () -> T): T {
            beginBackdropRenderBatch()
            return try {
                block()
            } finally {
                endBackdropRenderBatch()
            }
        }

        private fun flushPendingBackdropRenders() {
            val batch = pendingBackdropRenders.toList()
            pendingBackdropRenders.clear()
            for (item in batch) {
                item.task.waitUntilCompletedAndReturnError(null)
            }
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            try {
                for (item in batch) {
                    item.support.hasPendingBatchedContents = false
                    item.layer.contentsScale = item.scale
                    item.layer.contents = item.layerContents
                }
            } finally {
                CATransaction.commit()
            }
        }

        internal var onActiveBackdropViewsChanged: (() -> Unit)? = null
        internal var stageViewsProvider: ((NSWindow) -> List<MacosInteractiveSurfaceView>?)? = null

        internal fun isEffectivelyHiddenOrTransparent(v: NSView): Boolean {
            var cur: NSView? = v
            while (cur != null) {
                if (cur.isHidden() || cur.alphaValue <= 0.004) return true
                cur = cur.superview
            }
            return false
        }

        internal fun hasActiveBackdropsForWindow(window: NSWindow): Boolean =
            activeBackdropSupports.any { isSameNsWindow(it.view.window, window) }

        internal fun hasActiveBackdropViewsInWindow(window: NSWindow): Boolean =
            activeBackdropSupports.any { support ->
                isSameNsWindow(support.view.window, window) &&
                    !isEffectivelyHiddenOrTransparent(support.view) &&
                    support.backdropUnderlayView != null &&
                    support.activeBackdropFilter?.let { !it.isNone && it.hasActiveEffects } == true
            }

        internal fun refreshBackdropForSurfaceFrameIfIntersecting(
            window: NSWindow,
            stageViews: List<MacosInteractiveSurfaceView>
        ) {
            if (isCapturingBackdrop || activeBackdropSupports.isEmpty() || stageViews.isEmpty()) return
            val contentView = window.contentView ?: return
            val activeList = activeBackdropSupports.filter { support ->
                isSameNsWindow(support.view.window, window) &&
                    !isEffectivelyHiddenOrTransparent(support.view) &&
                    support.backdropUnderlayView != null &&
                    support.activeBackdropFilter?.let { !it.isNone && it.hasActiveEffects } == true
            }
            if (activeList.isEmpty()) return

            withBatchedBackdropRenders {
                for (support in activeList) {
                    if (support.backdropUnderlayView is MacosGpuBackdropView) continue
                    val filter = support.activeBackdropFilter ?: continue
                    val (bw, bh) = support.view.bounds.useContents { size.width to size.height }
                    if (bw <= 0.0 || bh <= 0.0) continue
                    val padPt = AppleBackdropFilterController.computeBackdropPaddingPt(filter)
                    val viewRect = support.view.convertRect(support.view.bounds, toView = contentView)
                    val (vx0, vy0, vx1, vy1) = viewRect.useContents {
                        doubleArrayOf(
                            origin.x - padPt,
                            origin.y - padPt,
                            origin.x + size.width + padPt,
                            origin.y + size.height + padPt
                        )
                    }
                    var intersectsStage = false
                    for (stage in stageViews) {
                        if (!isSameNsWindow(stage.window, window) || stage.isHidden()) continue
                        if (stage.hasNativeEmbeddedSurface) continue
                        if (stage.currentPresentedIoSurfaceAndFrame() == null && stage.currentCgImage() == null) continue
                        if (!isPaintedBeforeTarget(stage, support.view, contentView)) continue
                        val stageRect = stage.convertRect(stage.bounds, toView = contentView)
                        val (sx0, sy0, sx1, sy1) = stageRect.useContents {
                            doubleArrayOf(origin.x, origin.y, origin.x + size.width, origin.y + size.height)
                        }
                        if (sx0 < vx1 && sx1 > vx0 && sy0 < vy1 && sy1 > vy0) {
                            intersectsStage = true
                            break
                        }
                    }
                    if (intersectsStage) {
                        support.refreshBackdropUnderlayIfNeeded(force = true, knownStageViews = stageViews)
                    }
                }
            }
        }

        internal fun refreshBackdropViewsForWindow(
            window: NSWindow,
            force: Boolean = true,
            onlyIntersectingViews: List<NSView>? = null
        ) {
            if (isCapturingBackdrop || activeBackdropSupports.isEmpty()) return
            if (!force && onlyIntersectingViews != null && onlyIntersectingViews.isEmpty()) return
            val activeList = activeBackdropSupports.filter { support ->
                isSameNsWindow(support.view.window, window) &&
                    !isEffectivelyHiddenOrTransparent(support.view) &&
                    support.backdropUnderlayView != null &&
                    support.activeBackdropFilter?.let { !it.isNone && it.hasActiveEffects } == true &&
                    (force || support.backdropUnderlayView !is MacosGpuBackdropView || support.underlayNeedsPostResizeRefresh)
            }
            if (activeList.isEmpty()) return
            val knownStages = stageViewsProvider?.invoke(window)
            if (force || onlyIntersectingViews == null) {
                withBatchedBackdropRenders {
                    for (support in activeList) {
                        support.refreshBackdropUnderlayIfNeeded(force = force, knownStageViews = knownStages)
                    }
                }
                return
            }
            val contentView = window.contentView ?: return
            val scopedViews = ArrayList<Pair<NSView, DoubleArray>>(onlyIntersectingViews.size)
            for (scrolled in onlyIntersectingViews) {
                if (!isSameNsWindow(scrolled.window, window) || isEffectivelyHiddenOrTransparent(scrolled)) continue
                val r = scrolled.convertRect(scrolled.bounds, toView = contentView)
                val coords = r.useContents {
                    doubleArrayOf(origin.x, origin.y, origin.x + size.width, origin.y + size.height)
                }
                if (coords[2] > coords[0] && coords[3] > coords[1]) {
                    scopedViews.add(scrolled to coords)
                }
            }
            if (scopedViews.isEmpty()) return
            withBatchedBackdropRenders {
                for (support in activeList) {
                    val filter = support.activeBackdropFilter ?: continue
                    val padPt = AppleBackdropFilterController.computeBackdropPaddingPt(filter)
                    val sRect = support.view.convertRect(support.view.bounds, toView = contentView)
                    val (sx0, sy0, sx1, sy1) = sRect.useContents {
                        doubleArrayOf(
                            origin.x - padPt,
                            origin.y - padPt,
                            origin.x + size.width + padPt,
                            origin.y + size.height + padPt
                        )
                    }
                    var intersects = false
                    for ((scrolled, sc) in scopedViews) {
                        if (sc[0] < sx1 && sc[2] > sx0 && sc[1] < sy1 && sc[3] > sy0 &&
                            isPaintedBeforeTarget(scrolled, support.view, contentView)
                        ) {
                            intersects = true
                            break
                        }
                    }
                    if (intersects) {
                        support.refreshBackdropUnderlayIfNeeded(force = false, knownStageViews = knownStages)
                    }
                }
            }
        }

        internal fun unregisterSupportsForWindow(window: NSWindow) {
            if (activeBackdropSupports.isEmpty()) return
            var removed = false
            val iter = activeBackdropSupports.iterator()
            while (iter.hasNext()) {
                val supportWin = iter.next().view.window
                if (supportWin == null || isSameNsWindow(supportWin, window)) {
                    iter.remove()
                    removed = true
                }
            }
            if (removed) {
                onActiveBackdropViewsChanged?.invoke()
            }
        }

        internal fun pruneDetachedSupports() {
            if (activeBackdropSupports.isEmpty()) return
            var removed = false
            val iter = activeBackdropSupports.iterator()
            while (iter.hasNext()) {
                if (iter.next().view.window == null) {
                    iter.remove()
                    removed = true
                }
            }
            if (removed) {
                onActiveBackdropViewsChanged?.invoke()
            }
        }

        internal fun recoverSurfaceAndBackdropAfterDisplayChange(window: NSWindow) {
            val activeList = activeBackdropSupports.filter { support ->
                isSameNsWindow(support.view.window, window)
            }
            for (support in activeList) {
                support.recoverAfterDisplayOrScaleChange()
            }
            fun walkStyledViews(v: NSView) {
                val viewHidden = v.isHidden()
                if (v is MacosStyledContainerView) {
                    v.surfaceSupport.recoverAfterDisplayOrScaleChange()
                    if (viewHidden) {
                        v.invalidateVisualScaleCacheOnHiddenBackingChange()
                        return
                    }
                    v.syncSurfaceVisualsOnDisplayRecovery()
                } else if (v is MacosStyledButtonControl) {
                    v.surfaceSupport.recoverAfterDisplayOrScaleChange()
                    if (!viewHidden && !v.isHiddenOrHasHiddenAncestor()) {
                        v.foregroundView.syncToHost(v, forceRedraw = true)
                    }
                    return
                } else if (v is MacosStyledComponentView) {
                    v.surfaceSupport.recoverAfterDisplayOrScaleChange()
                    return
                } else if (v is MacosInteractiveLabelField) {
                    v.recoverAfterDisplayOrScaleChange()
                    return
                } else if (v is MacosBadgeView) {
                    v.recoverAfterDisplayOrScaleChange()
                    return
                } else if (v is NSControl) {
                    return
                } else if (viewHidden) {
                    return
                }
                for (sub in v.subviews) {
                    if (sub is NSView) walkStyledViews(sub)
                }
            }
            window.contentView?.let { walkStyledViews(it) }
        }

        internal fun refreshVisibleDescendantsOnReveal(root: NSView) {
            fun walkRevealed(v: NSView) {
                if (!isSameObjcObject(v, root) && v.isHidden()) return
                if (v is MacosStyledContainerView) {
                    v.surfaceSupport.syncHostAndSubsurfaceLayerVisibility()
                    v.syncSurfaceVisualsOnWindowAttachIfVisible(force = false)
                    v.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
                } else if (v is MacosContainerView) {
                    v.surfaceSupport.syncHostAndSubsurfaceLayerVisibility()
                    v.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
                } else if (v is MacosStyledComponentView) {
                    v.surfaceSupport.syncHostAndSubsurfaceLayerVisibility()
                    v.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
                    return
                } else if (v is MacosStyledButtonControl) {
                    v.surfaceSupport.syncHostAndSubsurfaceLayerVisibility()
                    v.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
                    v.foregroundView.syncToHost(v, forceRedraw = true)
                    return
                } else if (v is MacosInteractiveLabelField) {
                    v.recoverAfterDisplayOrScaleChange()
                    return
                } else if (v is MacosBadgeView) {
                    v.recoverAfterDisplayOrScaleChange()
                    return
                } else if (v is NSControl) {
                    return
                }
                for (sub in v.subviews) {
                    if (sub is NSView) walkRevealed(sub)
                }
            }
            if (!root.isHiddenOrHasHiddenAncestor()) {
                walkRevealed(root)
            }
        }

        internal fun areWindowBackdropsHealthy(window: NSWindow): Boolean {
            for (support in activeBackdropSupports) {
                if (!isSameNsWindow(support.view.window, window)) continue
                if (isEffectivelyHiddenOrTransparent(support.view)) continue
                val filter = support.activeBackdropFilter ?: continue
                if (filter.isNone || !filter.hasActiveEffects) continue
                val (bw, bh) = support.view.bounds.useContents { size.width to size.height }
                if (bw <= 0.0 || bh <= 0.0) continue
                if (!support.isActiveSurfaceHostLayerHealthy()) return false
                val ul = support.backdropUnderlayView ?: return false
                if (!isSameObjcObject(ul.superview, support.view) || ul.layer?.hidden == true) return false
                if (ul !is MacosGpuBackdropView && ul.layer?.contents == null) return false
            }
            return true
        }

        private fun isPaintedBeforeTarget(candidate: NSView, target: NSView, root: NSView): Boolean {
            if (isSameObjcObject(candidate, target)) return false
            val targetPath = ArrayList<NSView>()
            var t: NSView? = target
            while (t != null) {
                targetPath.add(t)
                if (isSameObjcObject(t, root)) break
                t = t.superview
            }
            var cur: NSView? = candidate
            var prev: NSView? = null
            while (cur != null) {
                val idxInTarget = targetPath.indexOfFirst { isSameObjcObject(it, cur) }
                if (idxInTarget >= 0) {
                    if (isSameObjcObject(cur, candidate)) return true // candidate is an ancestor of target
                    if (isSameObjcObject(cur, target)) return false   // candidate is a descendant of target
                    val candChild = prev ?: return false
                    val targChild = targetPath[idxInTarget - 1]
                    if (isSameObjcObject(candChild, targChild)) return false
                    val candZ = candChild.layer?.zPosition ?: 0.0
                    val targZ = targChild.layer?.zPosition ?: 0.0
                    if (candZ != targZ) return candZ < targZ
                    val subs = cur.subviews
                    val candIdx = subs.indexOfFirst { isSameObjcObject(it as? NSObject, candChild) }
                    val targIdx = subs.indexOfFirst { isSameObjcObject(it as? NSObject, targChild) }
                    return candIdx < targIdx
                }
                if (isSameObjcObject(cur, root)) break
                prev = cur
                cur = cur.superview
            }
            return false
        }
    }

    private var surfaceFillLayer: CALayer? = null
    private var gradientLayer: CAGradientLayer? = null
    private var borderLayer: CAShapeLayer? = null
    private var bottomBorderLayer: CALayer? = null
    private var concaveFilletLayer: CAShapeLayer? = null
    private var focusRingLayer: CAShapeLayer? = null
    private var activeSurfaceHostLayer: CALayer? = null
    private var lastUnderlayCaptureW: Double = -1.0
    private var lastUnderlayCaptureH: Double = -1.0
    private var lastUnderlayPosX: Double = Double.NaN
    private var lastUnderlayPosY: Double = Double.NaN
    private var lastUnderlayFilter: CssFilter? = null
    private var lastUnderlayScale: Double = -1.0
    private var lastUnderlayTreeMutationVer: Long = -1L
    private var underlayNeedsPostResizeRefresh: Boolean = false
    private var lastUnderlayFullyCoveredByStage: Boolean = false
    private var lastUnderlayStageDigest: Long = 0L
    private var lastUnderlayInterDigest: Long = 0L
    private var cachedOpaqueInterValid: Boolean = false
    private var cachedOpaqueInterDigest: Long = 0L

    internal fun isActiveSurfaceHostLayerHealthy(): Boolean {
        val tint = tintOverlayView
        return if (tint != null) {
            isSameObjcObject(tint.superview, view) &&
                isSameObjcObject(tint.layer, activeSurfaceHostLayer) &&
                tint.layer?.hidden != true
        } else {
            isSameObjcObject(view.layer, activeSurfaceHostLayer)
        }
    }

    internal fun syncHostAndSubsurfaceLayerVisibility() {
        val hiddenNow = view.isHidden()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            view.layer?.let { l ->
                if (l.hidden != hiddenNow) l.hidden = hiddenNow
            }
            backdropUnderlayView?.layer?.let { l ->
                if (l.hidden != hiddenNow) l.hidden = hiddenNow
                if (!hiddenNow && l.opacity < 0.99f) l.opacity = 1.0f
            }
            tintOverlayView?.layer?.let { l ->
                if (l.hidden != hiddenNow) l.hidden = hiddenNow
                if (!hiddenNow && l.opacity < 0.99f) l.opacity = 1.0f
            }
        } finally {
            CATransaction.commit()
        }
    }

    private var isRecoveringDisplayOrScale: Boolean = false

    internal fun recoverAfterDisplayOrScaleChange() {
        if (isRecoveringDisplayOrScale) return
        isRecoveringDisplayOrScale = true
        try {
            releaseStaticCaches()
            outputPool.releaseAll()
            lastUnderlayCaptureW = -1.0
            lastUnderlayCaptureH = -1.0
            lastUnderlayPosX = Double.NaN
            lastUnderlayPosY = Double.NaN
            lastUnderlayScale = -1.0
            lastUnderlayTreeMutationVer = -1L
            val viewHidden = view.isHidden()
            syncHostAndSubsurfaceLayerVisibility()
            val filter = activeBackdropFilter
            if (filter != null && !filter.isNone && filter.hasActiveEffects) {
                backdropUnderlayView?.let { ul ->
                    if (!isSameObjcObject(ul.superview, view)) {
                        if (ul.superview != null) ul.removeFromSuperview()
                        view.addSubview(ul, positioned = NSWindowBelow, relativeTo = null)
                    }
                    ensureTintOverlaySubviewOrder(ul)
                }
                if (!viewHidden && !isEffectivelyHiddenOrTransparent(view)) {
                    refreshBackdropUnderlayIfNeeded(force = true)
                }
            }
        } finally {
            isRecoveringDisplayOrScale = false
        }
    }

    private var cachedStaticBehindCg: CGImageRef? = null
    private var cachedIntermediateCg: CGImageRef? = null
    private var cachedStaticTreeVer: Long = -1L
    private var cachedStaticCapX: Double = Double.NaN
    private var cachedStaticCapY: Double = Double.NaN
    private var cachedStaticCapW: Double = -1.0
    private var cachedStaticCapH: Double = -1.0
    private var cachedStaticScale: Double = -1.0
    private var cachedStaticStageIds: List<Long> = emptyList()

    private val outputPool = AppleBackdropFilterController.IoSurfacePingPongPool()

    internal var backdropUnderlayView: NSView? = null
        private set
    internal var tintOverlayView: NSView? = null
        private set

    var activeBackdropFilter: CssFilter? = null
        private set
    var activeCornerRadii: CssCornerRadii? = null
        private set
    var activeFallbackRadiusPx: Float = 0f
        private set
    var activeSurfaceSpec: StyledVisualSpec = StyledVisualSpec()
        private set
    var hasActiveSurfaceSpec: Boolean = false
        private set
    private var hasPendingBatchedContents: Boolean = false

    internal fun hasBoundsDependentVisuals(
        prevW: Int = -1,
        prevH: Int = -1,
        newW: Int = -1,
        newH: Int = -1
    ): Boolean {
        if (gradientLayer != null ||
            borderLayer != null ||
            focusRingLayer != null ||
            backdropUnderlayView != null ||
            tintOverlayView != null ||
            activeBackdropFilter?.let { !it.isNone && it.hasActiveEffects } == true
        ) {
            return true
        }
        if (view.layer?.shadowPath != null) return true

        val radii = activeCornerRadii
        if (radii != null) {
            if (!radii.isUniform ||
                radii.topLeft.unit == CssUnit.PERCENT ||
                radii.topRight.unit == CssUnit.PERCENT ||
                radii.bottomRight.unit == CssUnit.PERCENT ||
                radii.bottomLeft.unit == CssUnit.PERCENT
            ) {
                return true
            }
            val uniformPx = radii.topLeft.resolvePx() ?: 0f
            if (uniformPx > 0f) {
                val prevMin = minOf(prevW, prevH)
                val newMin = minOf(newW, newH)
                if (prevMin <= 0 || newMin <= 0 || uniformPx * 2f >= prevMin.toFloat() || uniformPx * 2f >= newMin.toFloat()) {
                    return true
                }
            }
        } else {
            val fallbackPx = activeFallbackRadiusPx
            if (fallbackPx > 0f) {
                val prevMin = minOf(prevW, prevH)
                val newMin = minOf(newW, newH)
                if (prevMin <= 0 || newMin <= 0 || fallbackPx * 2f >= prevMin.toFloat() || fallbackPx * 2f >= newMin.toFloat()) {
                    return true
                }
            }
        }
        return false
    }

    internal fun refreshBackdropUnderlayFromLayout() {
        if (suppressLayoutBackdropRefreshDepth > 0) return
        refreshBackdropUnderlayIfNeeded(force = false)
    }

    internal fun hasOwnPaintedSurface(): Boolean =
        gradientLayer != null ||
            borderLayer != null ||
            focusRingLayer != null ||
            backdropUnderlayView != null ||
            tintOverlayView != null ||
            surfaceFillLayer?.backgroundColor != null ||
            view.layer?.backgroundColor != null ||
            (view.layer?.borderWidth ?: 0.0) > 0.0 ||
            view.layer?.contents != null

    internal fun pinnedBackdropSubviews(): List<NSView> {
        val result = ArrayList<NSView>(2)
        backdropUnderlayView?.let { result.add(it) }
        tintOverlayView?.let { result.add(it) }
        return result
    }

    fun applyStyledVisuals(
        spec: StyledVisualSpec,
        cornerRadii: CssCornerRadii?,
        boxShadow: CssShadow?,
        isFocused: Boolean,
        clipOverflow: Boolean,
        darkTheme: Boolean,
        effectiveBackdropFilter: CssFilter?,
        effectiveForegroundFilter: CssFilter?
    ) {
        activeSurfaceSpec = spec
        hasActiveSurfaceSpec = spec != EMPTY_SURFACE_SPEC
        activeBackdropFilter = effectiveBackdropFilter
        activeCornerRadii = cornerRadii
        val fallbackRadius = spec.borderRadiusPx ?: 0f
        activeFallbackRadiusPx = fallbackRadius

        view.setWantsLayer(true)
        val rootLayer = view.layer ?: return

        val (boundsW, boundsH) = view.bounds.useContents { size.width to size.height }
        val hasBackdrop = effectiveBackdropFilter != null &&
            !effectiveBackdropFilter.isNone &&
            effectiveBackdropFilter.hasActiveEffects

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            val hasShadow = (boxShadow != null && !boxShadow.inset && boxShadow.color.a > 0) ||
                ((spec.boxShadowColor?.a ?: 0) > 0 && (spec.boxShadowBlurPx ?: 0f) > 0f)
            val rootClampedRadius = AppleStyledSurfaceHelper.applyLayerCornerRadii(
                layer = rootLayer,
                radii = cornerRadii,
                fallbackUniformPx = fallbackRadius,
                boundsWidth = boundsW,
                boundsHeight = boundsH,
                clipsToBounds = clipOverflow && !hasShadow,
                topLeftIsMinY = true
            )

            // In macOS CALayer shadowOffset, +Y points upward; pass topLeftIsMinY=false to flip CSS +Y downward.
            AppleStyledSurfaceHelper.applyLayerShadow(
                layer = rootLayer,
                shadow = boxShadow,
                fallbackColor = spec.boxShadowColor,
                fallbackBlurPx = spec.boxShadowBlurPx,
                topLeftIsMinY = false
            )

            val targetSurfaceLayer: CALayer
            val targetClampedRadius: Double
            if (hasBackdrop) {
                rootLayer.backgroundColor = null
                rootLayer.borderWidth = 0.0
                rootLayer.borderColor = null
                val tintView = tintOverlayView ?: MacosNonInteractiveSurfaceView(
                    frameRect = CGRectMake(0.0, 0.0, boundsW, boundsH),
                    onBackingPropertiesChanged = { recoverAfterDisplayOrScaleChange() }
                ).also { created ->
                    tintOverlayView = created
                }
                if (!isSameObjcObject(tintView.superview, view)) {
                    if (tintView.superview != null) tintView.removeFromSuperview()
                    view.addSubview(tintView, positioned = NSWindowBelow, relativeTo = null)
                }
                tintView.setFrame(CGRectMake(0.0, 0.0, boundsW, boundsH))
                tintView.setWantsLayer(true)
                val tintLayer = tintView.layer
                if (tintLayer != null) {
                    tintLayer.hidden = view.isHidden()
                    tintLayer.opacity = 1.0f
                    targetClampedRadius = AppleStyledSurfaceHelper.applyLayerCornerRadii(
                        layer = tintLayer,
                        radii = cornerRadii,
                        fallbackUniformPx = fallbackRadius,
                        boundsWidth = boundsW,
                        boundsHeight = boundsH,
                        clipsToBounds = true,
                        topLeftIsMinY = true
                    )
                    targetSurfaceLayer = tintLayer
                } else {
                    targetClampedRadius = rootClampedRadius
                    targetSurfaceLayer = rootLayer
                }
            } else {
                tintOverlayView?.removeFromSuperview()
                tintOverlayView = null
                targetClampedRadius = rootClampedRadius
                targetSurfaceLayer = rootLayer
            }

            if (!isSameObjcObject(activeSurfaceHostLayer, targetSurfaceLayer)) {
                detachSurfaceChromeLayers(activeSurfaceHostLayer)
                activeSurfaceHostLayer = targetSurfaceLayer
            }

            if (spec.backgroundGradient != null) {
                targetSurfaceLayer.backgroundColor = null
                val fillLayer = ensureSurfaceFillLayer(targetSurfaceLayer)
                fillLayer.frame = CGRectMake(0.0, 0.0, boundsW, boundsH)
                AppleStyledSurfaceHelper.applyLayerCornerRadii(
                    layer = fillLayer,
                    radii = cornerRadii,
                    fallbackUniformPx = fallbackRadius,
                    boundsWidth = boundsW,
                    boundsHeight = boundsH,
                    clipsToBounds = true,
                    topLeftIsMinY = true
                )
                fillLayer.backgroundColor = null
                gradientLayer = AppleStyledSurfaceHelper.applyGradientLayer(
                    hostLayer = fillLayer,
                    existingLayer = gradientLayer,
                    gradient = spec.backgroundGradient,
                    boundsWidth = boundsW,
                    boundsHeight = boundsH,
                    cornerRadius = targetClampedRadius,
                    maskedCorners = fillLayer.maskedCorners,
                    topLeftIsMinY = true
                )
            } else {
                gradientLayer?.removeFromSuperlayer()
                gradientLayer = null
                surfaceFillLayer?.removeFromSuperlayer()
                surfaceFillLayer = null
                val bg = spec.backgroundColor
                if (bg != null && bg.a > 0) {
                    AppleStyledSurfaceHelper.withCgColor(bg) { cg ->
                        targetSurfaceLayer.backgroundColor = cg
                    }
                } else {
                    targetSurfaceLayer.backgroundColor = null
                }
            }

            val filletR = spec.concaveBottomFilletRadiusPx.toDouble()
            if (filletR > 0.0 && boundsW > 0.0 && boundsH > 0.0 && spec.backgroundColor != null) {
                val resolvedR = AppleStyledSurfaceHelper.resolveCornerRadiiPx(cornerRadii, fallbackRadius, boundsW, boundsH)
                val path = AppleStyledSurfaceHelper.createConcaveBottomTabPath(
                    width = boundsW,
                    height = boundsH,
                    topLeftR = resolvedR[0],
                    topRightR = resolvedR[1],
                    filletRadius = filletR
                )
                targetSurfaceLayer.backgroundColor = null
                targetSurfaceLayer.masksToBounds = false
                targetSurfaceLayer.superlayer?.masksToBounds = false
                view.superview?.layer?.masksToBounds = false
                val fl = concaveFilletLayer ?: CAShapeLayer().also {
                    it.actions = null
                    targetSurfaceLayer.insertSublayer(it, 0u)
                    concaveFilletLayer = it
                }
                fl.frame = CGRectMake(0.0, 0.0, boundsW, boundsH)
                fl.path = path
                if (path != null) {
                    platform.CoreGraphics.CGPathRelease(path)
                }
                AppleStyledSurfaceHelper.withCgColor(spec.backgroundColor!!) { cg ->
                    fl.fillColor = cg
                }
                fl.strokeColor = null
            } else {
                concaveFilletLayer?.removeFromSuperlayer()
                concaveFilletLayer = null
            }

            val topBorderW = spec.borderWidthPx ?: 0f
            val bottomBorderW = spec.borderBottomWidthPx
            if (bottomBorderW > 0f && topBorderW == 0f) {
                borderLayer?.removeFromSuperlayer()
                borderLayer = null
                bottomBorderLayer = AppleStyledSurfaceHelper.applyBottomBorderLayer(
                    hostLayer = targetSurfaceLayer,
                    existingLayer = bottomBorderLayer,
                    boundsWidth = boundsW,
                    boundsHeight = boundsH,
                    borderColor = spec.borderBottomColor ?: spec.borderColor,
                    borderWidthPx = bottomBorderW
                )
            } else {
                bottomBorderLayer?.removeFromSuperlayer()
                bottomBorderLayer = null
                borderLayer = AppleStyledSurfaceHelper.applyBorderLayer(
                    hostLayer = targetSurfaceLayer,
                    existingBorderLayer = borderLayer,
                    boundsWidth = boundsW,
                    boundsHeight = boundsH,
                    borderColor = spec.borderColor,
                    borderWidthPx = topBorderW,
                    borderStyle = spec.borderStyle,
                    radii = cornerRadii,
                    fallbackUniformPx = fallbackRadius,
                    topLeftIsMinY = true
                )
            }

            focusRingLayer = AppleStyledSurfaceHelper.applyFocusRingLayer(
                hostLayer = targetSurfaceLayer,
                existingRingLayer = focusRingLayer,
                isFocused = isFocused,
                ringColor = spec.focusRingColor,
                ringWidthPx = spec.focusRingWidthPx,
                boundsWidth = boundsW,
                boundsHeight = boundsH,
                radii = cornerRadii,
                fallbackUniformPx = fallbackRadius,
                topLeftIsMinY = true
            )

            syncForegroundFilter(rootLayer, effectiveForegroundFilter)
            syncBackdropFilter(effectiveBackdropFilter, boundsW, boundsH, cornerRadii, fallbackRadius)
        } finally {
            CATransaction.commit()
        }
    }

    fun applySemanticSurface(spec: SemanticSurfacePaintSpec?, clipOverflow: Boolean = false) {
        if (spec == null) {
            clearSurface()
            if (clipOverflow) {
                view.setWantsLayer(true)
            }
            view.layer?.masksToBounds = clipOverflow
            return
        }
        val boxShadow = if (spec.shadowColor != null && (spec.shadowBlurPx ?: 0f) > 0f) {
            CssShadow.px(offsetX = 0f, offsetY = 2f, blurRadius = spec.shadowBlurPx ?: 0f, color = spec.shadowColor!!)
        } else {
            null
        }
        applyStyledVisuals(
            spec = spec.toStyledVisualSpec(includePadding = false),
            cornerRadii = null,
            boxShadow = boxShadow,
            isFocused = false,
            clipOverflow = clipOverflow,
            darkTheme = false,
            effectiveBackdropFilter = null,
            effectiveForegroundFilter = null
        )
    }

    fun clearSurface() {
        activeBackdropFilter = null
        activeSurfaceSpec = StyledVisualSpec()
        hasActiveSurfaceSpec = false
        clearBackdropUnderlayView()
        tintOverlayView?.removeFromSuperview()
        tintOverlayView = null
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            detachSurfaceChromeLayers(activeSurfaceHostLayer)
            activeSurfaceHostLayer = null
            view.layer?.apply {
                backgroundColor = null
                borderWidth = 0.0
                borderColor = null
                filters = null
                backgroundFilters = null
                shadowOpacity = 0f
                shadowRadius = 0.0
                shadowColor = null
            }
            view.setLayerUsesCoreImageFilters(false)
        } finally {
            CATransaction.commit()
        }
    }

    private fun hasNativeEmbeddedStageBehind(
        win: NSWindow,
        contentView: NSView,
        filter: CssFilter,
        knownStageViews: List<MacosInteractiveSurfaceView>?
    ): Boolean {
        if (isSameObjcObject(contentView, view)) return false
        val candidateStages = knownStageViews ?: stageViewsProvider?.invoke(win) ?: collectStageViews(contentView)
        if (candidateStages.none { it.hasNativeEmbeddedSurface && !it.isHidden() && isSameNsWindow(it.window, win) }) {
            return false
        }
        val rectInContent = view.convertRect(view.bounds, toView = contentView)
        val (rx, ry, rw, rh) = rectInContent.useContents {
            doubleArrayOf(origin.x, origin.y, size.width, size.height)
        }
        if (rw <= 0.0 || rh <= 0.0) return false
        val padPt = AppleBackdropFilterController.computeBackdropPaddingPt(filter)
        val capX0 = rx - padPt
        val capY0 = ry - padPt
        val capX1 = rx + rw + padPt
        val capY1 = ry + rh + padPt
        for (stage in candidateStages) {
            if (!isSameNsWindow(stage.window, win) || stage.isHidden()) continue
            if (!stage.hasNativeEmbeddedSurface) continue
            if (!isPaintedBeforeTarget(stage, view, contentView)) continue
            val sRect = stage.convertRect(stage.bounds, toView = contentView)
            val (sx0, sy0, sx1, sy1) = sRect.useContents {
                doubleArrayOf(origin.x, origin.y, origin.x + size.width, origin.y + size.height)
            }
            if (sx0 < capX1 && sx1 > capX0 && sy0 < capY1 && sy1 > capY0) {
                return true
            }
        }
        return false
    }

    private fun ensureBackdropUnderlayView(
        gpuMode: Boolean,
        boundsW: Double,
        boundsH: Double
    ): NSView {
        val current = backdropUnderlayView
        if (gpuMode && current is MacosGpuBackdropView) {
            return current
        }
        if (!gpuMode && current != null && current !is MacosGpuBackdropView) {
            return current
        }
        current?.let { prev ->
            prev.layer?.contents = null
            prev.removeFromSuperview()
        }
        if (gpuMode) {
            releaseStaticCaches()
            outputPool.releaseAll()
        }
        val created: NSView = if (gpuMode) {
            MacosGpuBackdropView(
                frameRect = CGRectMake(0.0, 0.0, boundsW, boundsH),
                onBackingPropertiesChanged = { recoverAfterDisplayOrScaleChange() }
            )
        } else {
            MacosNonInteractiveSurfaceView(
                frameRect = CGRectMake(0.0, 0.0, boundsW, boundsH),
                onBackingPropertiesChanged = { recoverAfterDisplayOrScaleChange() }
            )
        }
        backdropUnderlayView = created
        registerActiveBackdrop()
        view.addSubview(created, positioned = NSWindowBelow, relativeTo = null)
        ensureTintOverlaySubviewOrder(created)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            created.setWantsLayer(true)
            created.layer?.zPosition = -1000.0
            tintOverlayView?.let { tv ->
                tv.setWantsLayer(true)
                tv.layer?.zPosition = -999.0
            }
        } finally {
            CATransaction.commit()
        }
        return created
    }

    internal fun refreshBackdropUnderlayIfNeeded(
        force: Boolean = false,
        knownStageViews: List<MacosInteractiveSurfaceView>? = null
    ) {
        val filter = activeBackdropFilter ?: return
        var underlay = backdropUnderlayView ?: return
        if (filter.isNone || !filter.hasActiveEffects) {
            return
        }
        val (bw, bh) = view.bounds.useContents { size.width to size.height }
        val win = view.window ?: return
        val contentView = win.contentView ?: return
        if (bw <= 0.0 || bh <= 0.0) return
        if (!force && (win.inLiveResize || (win as? MacosHostWindow)?.isPerformingNativeZoom == true)) {
            underlayNeedsPostResizeRefresh = true
            return
        }
        val gpuMode = hasNativeEmbeddedStageBehind(win, contentView, filter, knownStageViews)
        underlay = ensureBackdropUnderlayView(gpuMode, bw, bh)
        val scale = win.backingScaleFactor.coerceAtLeast(1.0)
        val rectInContent = view.convertRect(view.bounds, toView = contentView)
        val (rx, ry) = rectInContent.useContents { origin.x to origin.y }
        if (underlay is MacosGpuBackdropView) {
            underlay.updateFilterAndGeometry(
                filter = filter,
                cornerRadii = activeCornerRadii,
                fallbackRadius = activeFallbackRadiusPx,
                boundsW = bw,
                boundsH = bh,
                scale = scale
            )
            ensureTintOverlaySubviewOrder(underlay)
            lastUnderlayCaptureW = bw
            lastUnderlayCaptureH = bh
            lastUnderlayPosX = rx
            lastUnderlayPosY = ry
            lastUnderlayFilter = filter
            lastUnderlayScale = scale
            underlayNeedsPostResizeRefresh = false
            return
        }
        val treeVer = DesktopNativeWidget.globalTreeMutationVersion
        val tintHealthy = tintOverlayView?.let { isSameObjcObject(it.superview, view) && it.layer?.hidden != true } ?: true
        if (!force &&
            isSameObjcObject(underlay.superview, view) &&
            underlay.layer?.hidden != true &&
            (underlay.layer?.contents != null || hasPendingBatchedContents) &&
            tintHealthy &&
            lastUnderlayScale == scale &&
            lastUnderlayCaptureW == bw &&
            lastUnderlayCaptureH == bh &&
            lastUnderlayPosX == rx &&
            lastUnderlayPosY == ry &&
            lastUnderlayFilter == filter &&
            lastUnderlayTreeMutationVer == treeVer
        ) {
            return
        }
        underlayNeedsPostResizeRefresh = false
        captureBackdropIntoUnderlay(underlay, filter, bw, bh, knownStageViews, force = force)
    }

    internal fun refreshDeferredBackdropUnderlayIfNeeded() {
        if (!underlayNeedsPostResizeRefresh) return
        underlayNeedsPostResizeRefresh = false
        refreshBackdropUnderlayIfNeeded(force = true)
    }

    private fun detachSurfaceChromeLayers(previousHostLayer: CALayer?) {
        gradientLayer?.removeFromSuperlayer()
        gradientLayer = null
        surfaceFillLayer?.removeFromSuperlayer()
        surfaceFillLayer = null
        borderLayer?.removeFromSuperlayer()
        borderLayer = null
        focusRingLayer?.removeFromSuperlayer()
        focusRingLayer = null
        previousHostLayer?.apply {
            backgroundColor = null
            borderWidth = 0.0
            borderColor = null
        }
    }

    private fun registerActiveBackdrop() {
        if (activeBackdropSupports.add(this)) {
            onActiveBackdropViewsChanged?.invoke()
        }
    }

    private fun unregisterActiveBackdrop() {
        if (activeBackdropSupports.remove(this)) {
            onActiveBackdropViewsChanged?.invoke()
        }
    }

    private fun clearBackdropUnderlayView() {
        unregisterActiveBackdrop()
        backdropUnderlayView?.let { ul ->
            ul.layer?.contents = null
            ul.removeFromSuperview()
        }
        backdropUnderlayView = null
        hasPendingBatchedContents = false
        lastUnderlayCaptureW = -1.0
        lastUnderlayCaptureH = -1.0
        lastUnderlayPosX = Double.NaN
        lastUnderlayPosY = Double.NaN
        lastUnderlayFilter = null
        lastUnderlayScale = -1.0
        lastUnderlayTreeMutationVer = -1L
        lastUnderlayFullyCoveredByStage = false
        lastUnderlayStageDigest = 0L
        lastUnderlayInterDigest = 0L
        releaseStaticCaches()
        outputPool.releaseAll()
    }

    private fun ensureSurfaceFillLayer(hostLayer: CALayer): CALayer {
        surfaceFillLayer?.let { existing ->
            if (isSameObjcObject(existing.superlayer, hostLayer)) return existing
            existing.removeFromSuperlayer()
        }
        val created = CALayer()
        hostLayer.insertSublayer(created, atIndex = 0u)
        surfaceFillLayer = created
        return created
    }

    private fun syncForegroundFilter(rootLayer: CALayer, filter: CssFilter?) {
        if (filter == null || filter.isNone || !filter.hasActiveEffects) {
            rootLayer.filters = null
            view.setLayerUsesCoreImageFilters(false)
            return
        }
        view.setLayerUsesCoreImageFilters(true)
        val ciFilters = AppleBackdropFilterController.buildCoreImageFilters(filter)
        rootLayer.filters = ciFilters.ifEmpty { null }
    }

    private fun syncBackdropFilter(
        filter: CssFilter?,
        boundsW: Double,
        boundsH: Double,
        cornerRadii: CssCornerRadii?,
        fallbackRadius: Float
    ) {
        if (filter == null || filter.isNone || !filter.hasActiveEffects) {
            clearBackdropUnderlayView()
            tintOverlayView?.removeFromSuperview()
            tintOverlayView = null
            return
        }

        val (effBoundsW, effBoundsH) = if (boundsW > 0.0 && boundsH > 0.0) {
            boundsW to boundsH
        } else {
            view.bounds.useContents { size.width to size.height }
        }
        if (effBoundsW <= 0.0 || effBoundsH <= 0.0) {
            val existing = backdropUnderlayView
            if (existing != null) {
                existing.setFrame(CGRectMake(0.0, 0.0, effBoundsW.coerceAtLeast(0.0), effBoundsH.coerceAtLeast(0.0)))
                ensureTintOverlaySubviewOrder(existing)
                return
            }
        }
        val win = view.window
        if (suppressLayoutBackdropRefreshDepth > 0) {
            val existing = backdropUnderlayView
            if (existing != null) {
                if (existing is MacosGpuBackdropView) {
                    val scale = (win?.backingScaleFactor ?: 1.0).coerceAtLeast(1.0)
                    existing.updateFilterAndGeometry(
                        filter = filter,
                        cornerRadii = cornerRadii,
                        fallbackRadius = fallbackRadius,
                        boundsW = effBoundsW,
                        boundsH = effBoundsH,
                        scale = scale
                    )
                    ensureTintOverlaySubviewOrder(existing)
                    val contentView = win?.contentView
                    if (win != null && contentView != null) {
                        val rectInContent = view.convertRect(view.bounds, toView = contentView)
                        val (rx, ry) = rectInContent.useContents { origin.x to origin.y }
                        lastUnderlayCaptureW = effBoundsW
                        lastUnderlayCaptureH = effBoundsH
                        lastUnderlayPosX = rx
                        lastUnderlayPosY = ry
                        lastUnderlayFilter = filter
                        lastUnderlayScale = scale
                    }
                    underlayNeedsPostResizeRefresh = false
                } else {
                    existing.setFrame(CGRectMake(0.0, 0.0, effBoundsW, effBoundsH))
                    existing.layer?.let { ulLayer ->
                        ulLayer.hidden = view.isHidden()
                        ulLayer.opacity = 1.0f
                        ulLayer.contentsGravity = kCAGravityResize
                        AppleStyledSurfaceHelper.applyLayerCornerRadii(
                            layer = ulLayer,
                            radii = cornerRadii,
                            fallbackUniformPx = fallbackRadius,
                            boundsWidth = effBoundsW,
                            boundsHeight = effBoundsH,
                            clipsToBounds = true,
                            topLeftIsMinY = true
                        )
                    }
                    if (!isSameObjcObject(existing.superview, view)) {
                        if (existing.superview != null) existing.removeFromSuperview()
                        view.addSubview(existing, positioned = NSWindowBelow, relativeTo = null)
                    }
                    ensureTintOverlaySubviewOrder(existing)
                    underlayNeedsPostResizeRefresh = true
                }
                return
            }
        }
        val contentView = win?.contentView
        val gpuMode = win != null && contentView != null && hasNativeEmbeddedStageBehind(win, contentView, filter, null)
        val underlay = ensureBackdropUnderlayView(gpuMode, effBoundsW, effBoundsH)
        if (underlay is MacosGpuBackdropView) {
            val scale = (win?.backingScaleFactor ?: 1.0).coerceAtLeast(1.0)
            underlay.updateFilterAndGeometry(
                filter = filter,
                cornerRadii = cornerRadii,
                fallbackRadius = fallbackRadius,
                boundsW = effBoundsW,
                boundsH = effBoundsH,
                scale = scale
            )
            ensureTintOverlaySubviewOrder(underlay)
            if (win != null && contentView != null) {
                val rectInContent = view.convertRect(view.bounds, toView = contentView)
                val (rx, ry) = rectInContent.useContents { origin.x to origin.y }
                lastUnderlayCaptureW = effBoundsW
                lastUnderlayCaptureH = effBoundsH
                lastUnderlayPosX = rx
                lastUnderlayPosY = ry
                lastUnderlayFilter = filter
                lastUnderlayScale = scale
            }
            underlayNeedsPostResizeRefresh = false
            return
        }
        underlay.setFrame(CGRectMake(0.0, 0.0, effBoundsW, effBoundsH))
        underlay.layer?.let { ulLayer ->
            ulLayer.hidden = view.isHidden()
            ulLayer.opacity = 1.0f
            ulLayer.contentsGravity = kCAGravityResize
            AppleStyledSurfaceHelper.applyLayerCornerRadii(
                layer = ulLayer,
                radii = cornerRadii,
                fallbackUniformPx = fallbackRadius,
                boundsWidth = effBoundsW,
                boundsHeight = effBoundsH,
                clipsToBounds = true,
                topLeftIsMinY = true
            )
        }
        if (!isSameObjcObject(underlay.superview, view)) {
            if (underlay.superview != null) underlay.removeFromSuperview()
            view.addSubview(underlay, positioned = NSWindowBelow, relativeTo = null)
        }
        ensureTintOverlaySubviewOrder(underlay)
        if (effBoundsW > 0.0 && effBoundsH > 0.0 && win != null && contentView != null) {
            val rectInContent = view.convertRect(view.bounds, toView = contentView)
            val (rx, ry) = rectInContent.useContents { origin.x to origin.y }
            val scale = win.backingScaleFactor.coerceAtLeast(1.0)
            if (underlay.layer?.contents == null ||
                lastUnderlayScale != scale ||
                lastUnderlayCaptureW != effBoundsW ||
                lastUnderlayCaptureH != effBoundsH ||
                lastUnderlayPosX != rx ||
                lastUnderlayPosY != ry ||
                lastUnderlayFilter != filter
            ) {
                if (suppressLayoutBackdropRefreshDepth > 0 ||
                    win.inLiveResize ||
                    (win as? MacosHostWindow)?.isPerformingNativeZoom == true
                ) {
                    underlayNeedsPostResizeRefresh = true
                } else {
                    underlayNeedsPostResizeRefresh = false
                    captureBackdropIntoUnderlay(underlay, filter, effBoundsW, effBoundsH, knownStageViews = null, force = false)
                }
            }
        }
    }

    private fun ensureTintOverlaySubviewOrder(backView: NSView) {
        val tintView = tintOverlayView
        val subs = view.subviews
        if (tintView != null) {
            val backIdx = subs.indexOfFirst { isSameObjcObject(it as? NSObject, backView) }
            val tintIdx = subs.indexOfFirst { isSameObjcObject(it as? NSObject, tintView) }
            if (!isSameObjcObject(tintView.superview, view) || (backIdx >= 0 && tintIdx in 0 until backIdx)) {
                if (tintView.superview != null) tintView.removeFromSuperview()
                if (isSameObjcObject(backView.superview, view)) {
                    view.addSubview(tintView, positioned = NSWindowAbove, relativeTo = backView)
                } else {
                    view.addSubview(tintView, positioned = NSWindowBelow, relativeTo = null)
                }
            }
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            backView.setWantsLayer(true)
            backView.layer?.zPosition = -1000.0
            tintView?.let { tv ->
                tv.setWantsLayer(true)
                tv.layer?.zPosition = -999.0
            }
        } finally {
            CATransaction.commit()
        }
    }

    private fun captureBackdropIntoUnderlay(
        underlay: NSView,
        filter: CssFilter,
        boundsW: Double,
        boundsH: Double,
        knownStageViews: List<MacosInteractiveSurfaceView>?,
        force: Boolean = false
    ) {
        if (isCapturingBackdrop || boundsW <= 0.0 || boundsH <= 0.0 || isEffectivelyHiddenOrTransparent(view)) return
        val win = view.window ?: return
        val contentView = win.contentView ?: return
        if (isSameObjcObject(contentView, view)) return

        val rectInContent = view.convertRect(view.bounds, toView = contentView)
        val (rx, ry, rw, rh) = rectInContent.useContents {
            doubleArrayOf(origin.x, origin.y, size.width, size.height)
        }
        val (cx, cy, cw, ch) = contentView.bounds.useContents {
            doubleArrayOf(origin.x, origin.y, size.width, size.height)
        }
        if (rw <= 0.0 || rh <= 0.0) return

        val padPt = AppleBackdropFilterController.computeBackdropPaddingPt(filter)
        val capX0 = maxOf(cx, rx - padPt)
        val capY0 = maxOf(cy, ry - padPt)
        val capX1 = minOf(cx + cw, rx + rw + padPt)
        val capY1 = minOf(cy + ch, ry + rh + padPt)
        val capW = capX1 - capX0
        val capH = capY1 - capY0
        if (capW <= 0.0 || capH <= 0.0) return

        val backingScale = win.backingScaleFactor.coerceAtLeast(1.0)
        val blurPt = if (filter.hasBlur) (filter.blur?.resolvePx() ?: 0f).toDouble() else 0.0
        val renderScale = if (backingScale > 1.0 && blurPt >= 4.0) 1.0 else backingScale
        val capPxW = (capW * renderScale).roundToInt().coerceAtLeast(1)
        val capPxH = (capH * renderScale).roundToInt().coerceAtLeast(1)

        val candidateStages = knownStageViews ?: stageViewsProvider?.invoke(win) ?: collectStageViews(contentView)
        val behindStages = ArrayList<MacosInteractiveSurfaceView>()
        var fullyCoveredByOpaqueStage = false
        for (stage in candidateStages) {
            if (!isSameNsWindow(stage.window, win) || stage.isHidden()) continue
            if (stage.currentPresentedIoSurfaceAndFrame() == null && stage.currentCgImage() == null) continue
            if (!isPaintedBeforeTarget(stage, view, contentView)) continue
            val sRect = stage.convertRect(stage.bounds, toView = contentView)
            val (sx0, sy0, sx1, sy1) = sRect.useContents {
                doubleArrayOf(origin.x, origin.y, origin.x + size.width, origin.y + size.height)
            }
            if (sx0 < capX1 && sx1 > capX0 && sy0 < capY1 && sy1 > capY0) {
                behindStages.add(stage)
                val spec = stage.currentSpec()
                val resolvedBg = spec?.resolveBackdropColor()
                val isOpaqueBlackStage = (resolvedBg != null && resolvedBg.r == 0 && resolvedBg.g == 0 && resolvedBg.b == 0 && resolvedBg.a >= 255) ||
                    (resolvedBg == null && (stage.hasNativeEmbeddedSurface || stage.surfaceWidget.nativeVideoHost != null || spec?.paintOpaqueBackdrop == true))
                if (isOpaqueBlackStage && sx0 <= capX0 + 0.5 && sy0 <= capY0 + 0.5 && sx1 >= capX1 - 0.5 && sy1 >= capY1 - 0.5) {
                    fullyCoveredByOpaqueStage = true
                }
            }
        }
        if (behindStages.size > 1) {
            behindStages.sortWith { a, b ->
                when {
                    isSameObjcObject(a, b) -> 0
                    isPaintedBeforeTarget(a, b, contentView) -> -1
                    else -> 1
                }
            }
        }

        val treeVer = DesktopNativeWidget.globalTreeMutationVersion
        var stageDigest = 0L
        var interDigest = 0L
        var precollectedInterViews: List<NSView>? = null
        if (fullyCoveredByOpaqueStage) {
            var sHash = 1469598103934665603L
            fun mixS(v: Long) {
                sHash = (sHash xor v) * 1099511628211L
            }
            mixS(behindStages.size.toLong())
            for (stage in behindStages) {
                mixS(stage.surfaceWidget.nativePointer)
                mixS(stage.activePresentedSwapCount)
                mixS(stage.ringSlotPointerAddress(stage.activeRingSlotIndex))
                stage.convertRect(stage.bounds, toView = contentView).useContents {
                    mixS(origin.x.roundToInt().toLong())
                    mixS(origin.y.roundToInt().toLong())
                    mixS(size.width.roundToInt().toLong())
                    mixS(size.height.roundToInt().toLong())
                }
                stage.currentSurfaceContentLayerFrame().useContents {
                    mixS(origin.x.roundToInt().toLong())
                    mixS(origin.y.roundToInt().toLong())
                    mixS(size.width.roundToInt().toLong())
                    mixS(size.height.roundToInt().toLong())
                }
                mixS((stage.currentSpec()?.resolveBackdropColor()?.hashCode() ?: 0).toLong())
            }
            stageDigest = sHash

            val interViews = collectIntermediateOverlappingViews(
                contentView = contentView,
                earliestStage = behindStages.first(),
                targetView = view,
                behindStages = behindStages,
                capX0 = capX0,
                capY0 = capY0,
                capX1 = capX1,
                capY1 = capY1
            )
            precollectedInterViews = interViews
            var iHash = 1469598103934665603L
            fun mixI(v: Long) {
                iHash = (iHash xor v) * 1099511628211L
            }
            mixI(interViews.size.toLong())
            for (iv in interViews) {
                mixI(iv.objcPtr().toLong())
                mixI(if (iv.isHidden()) 1L else 0L)
                mixI((iv.alphaValue * 1000.0).roundToInt().toLong())
                iv.frame.useContents {
                    mixI(origin.x.roundToInt().toLong())
                    mixI(origin.y.roundToInt().toLong())
                    mixI(size.width.roundToInt().toLong())
                    mixI(size.height.roundToInt().toLong())
                }
                MacosFocusSupport.directHandleForView(iv)?.let { h ->
                    mixI(h.subtreeMutationVersion)
                    mixI(h.subtreeAttrMutationVersion)
                }
            }
            interDigest = iHash

            val tintHealthy = tintOverlayView?.let { isSameObjcObject(it.superview, view) && it.layer?.hidden != true } ?: true
            if (!force &&
                lastUnderlayFullyCoveredByStage &&
                isSameObjcObject(underlay.superview, view) &&
                underlay.layer?.hidden != true &&
                (underlay.layer?.contents != null || hasPendingBatchedContents) &&
                tintHealthy &&
                lastUnderlayScale == backingScale &&
                lastUnderlayCaptureW == boundsW &&
                lastUnderlayCaptureH == boundsH &&
                lastUnderlayPosX == rx &&
                lastUnderlayPosY == ry &&
                lastUnderlayFilter == filter &&
                lastUnderlayStageDigest == stageDigest &&
                lastUnderlayInterDigest == interDigest
            ) {
                lastUnderlayTreeMutationVer = treeVer
                underlayNeedsPostResizeRefresh = false
                return
            }
        }

        val stageIds = behindStages.map { it.surfaceWidget.nativePointer }
        val cacheValid = cachedStaticBehindCg != null &&
            cachedStaticTreeVer == treeVer &&
            cachedStaticCapX == capX0 &&
            cachedStaticCapY == capY0 &&
            cachedStaticCapW == capW &&
            cachedStaticCapH == capH &&
            cachedStaticScale == renderScale &&
            cachedStaticStageIds == stageIds

        isCapturingBackdrop = true
        try {
            val capBoundsCi = CGRectMake(0.0, 0.0, capPxW.toDouble(), capPxH.toDouble())
            val capPxHD = capPxH.toDouble()
            var compositeCi: CIImage
            val interCg: CGImageRef?

            if (fullyCoveredByOpaqueStage) {
                val blackColor = CIColor.colorWithRed(0.0, green = 0.0, blue = 0.0, alpha = 1.0)
                compositeCi = CIImage.imageWithColor(blackColor).imageByCroppingToRect(capBoundsCi)
                val interViews = precollectedInterViews ?: emptyList()
                interCg = if (interViews.isEmpty()) {
                    null
                } else if (cachedOpaqueInterValid &&
                    cachedIntermediateCg != null &&
                    cachedOpaqueInterDigest == interDigest &&
                    cachedStaticCapX == capX0 &&
                    cachedStaticCapY == capY0 &&
                    cachedStaticCapW == capW &&
                    cachedStaticCapH == capH &&
                    cachedStaticScale == renderScale
                ) {
                    cachedIntermediateCg
                } else {
                    cachedStaticBehindCg?.let { CGImageRelease(it) }
                    cachedStaticBehindCg = null
                    cachedStaticTreeVer = -1L
                    cachedStaticStageIds = emptyList()
                    cachedIntermediateCg?.let { CGImageRelease(it) }
                    cachedIntermediateCg = null
                    cachedOpaqueInterValid = false
                    renderIntermediateViewsToCgImage(
                        contentView = contentView,
                        views = interViews,
                        capX0 = capX0,
                        capY0 = capY0,
                        capPxW = capPxW,
                        capPxH = capPxH,
                        scale = renderScale
                    )?.also { rendered ->
                        cachedIntermediateCg = rendered
                        cachedOpaqueInterValid = true
                        cachedOpaqueInterDigest = interDigest
                        cachedStaticCapX = capX0
                        cachedStaticCapY = capY0
                        cachedStaticCapW = capW
                        cachedStaticCapH = capH
                        cachedStaticScale = renderScale
                    }
                }
            } else {
                cachedOpaqueInterValid = false
                if (!cacheValid) {
                    rebuildStaticBackdropCaches(
                        contentView = contentView,
                        underlay = underlay,
                        behindStages = behindStages,
                        capX0 = capX0,
                        capY0 = capY0,
                        capW = capW,
                        capH = capH,
                        capPxW = capPxW,
                        capPxH = capPxH,
                        scale = renderScale,
                        treeVer = treeVer,
                        stageIds = stageIds
                    )
                }
                val staticBehindCg = cachedStaticBehindCg ?: return
                compositeCi = CIImage.imageWithCGImage(staticBehindCg)
                interCg = cachedIntermediateCg
            }

            if (behindStages.isNotEmpty()) {
                for (stage in behindStages) {
                    if (!fullyCoveredByOpaqueStage) {
                        val resolvedBg = stage.currentSpec()?.resolveBackdropColor()
                        if (resolvedBg != null) {
                            val bgColor = CIColor.colorWithRed(
                                resolvedBg.r / 255.0,
                                green = resolvedBg.g / 255.0,
                                blue = resolvedBg.b / 255.0,
                                alpha = resolvedBg.a / 255.0
                            )
                            val stageBackdropImg = CIImage.imageWithColor(bgColor)
                            val sRect = stage.convertRect(stage.bounds, toView = contentView)
                            val (sx, sy, sw, sh) = sRect.useContents {
                                doubleArrayOf(origin.x, origin.y, size.width, size.height)
                            }
                            val sCiX = (sx - capX0) * renderScale
                            val sCiY = capPxHD - ((sy - capY0) + sh) * renderScale
                            val sCiW = sw * renderScale
                            val sCiH = sh * renderScale
                            if (sCiW > 0.0 && sCiH > 0.0) {
                                val stageBackdropCi = stageBackdropImg.imageByCroppingToRect(CGRectMake(sCiX, sCiY, sCiW, sCiH))
                                compositeCi = stageBackdropCi.imageByCompositingOverImage(compositeCi)
                            }
                        }
                    }

                    val ioPair = stage.currentPresentedIoSurfaceAndFrame()
                    if (ioPair != null) {
                        val (ioSurf, surfaceFrame) = ioPair
                        compositeCi = compositeTransformedStageImage(
                            baseCi = compositeCi,
                            contentView = contentView,
                            stage = stage,
                            frameInStage = surfaceFrame,
                            srcCi = CIImage.imageWithIOSurface(ioSurf),
                            srcW = IOSurfaceGetWidth(ioSurf).toDouble().coerceAtLeast(1.0),
                            srcH = IOSurfaceGetHeight(ioSurf).toDouble().coerceAtLeast(1.0),
                            capX0 = capX0,
                            capY0 = capY0,
                            capPxHD = capPxHD,
                            scale = renderScale
                        )
                    } else {
                        val cgFallback = stage.currentCgImage()
                        if (cgFallback != null) {
                            compositeCi = compositeTransformedStageImage(
                                baseCi = compositeCi,
                                contentView = contentView,
                                stage = stage,
                                frameInStage = stage.currentSurfaceContentLayerFrame(),
                                srcCi = CIImage.imageWithCGImage(cgFallback),
                                srcW = CGImageGetWidth(cgFallback).toDouble().coerceAtLeast(1.0),
                                srcH = CGImageGetHeight(cgFallback).toDouble().coerceAtLeast(1.0),
                                capX0 = capX0,
                                capY0 = capY0,
                                capPxHD = capPxHD,
                                scale = renderScale
                            )
                        }
                    }
                }
                if (interCg != null) {
                    compositeCi = CIImage.imageWithCGImage(interCg).imageByCompositingOverImage(compositeCi)
                }
                compositeCi = compositeCi.imageByCroppingToRect(capBoundsCi)
            }

            compositeCi = compositeCi.imageByClampingToExtent()
            val viewPxW = (boundsW * renderScale).roundToInt().coerceAtLeast(1)
            val viewPxH = (boundsH * renderScale).roundToInt().coerceAtLeast(1)
            val relLeftPx = (rx - capX0) * renderScale
            val relTopPx = (ry - capY0) * renderScale
            val cropCiRect = CGRectMake(
                relLeftPx,
                capPxHD - (relTopPx + viewPxH.toDouble()),
                viewPxW.toDouble(),
                viewPxH.toDouble()
            )
            val filteredCi = AppleBackdropFilterController.renderFilteredCiImage(
                source = compositeCi,
                filter = filter,
                cropRectPx = cropCiRect,
                scaleFactor = renderScale,
                yPointsUp = true
            )
            val outBounds = CGRectMake(0.0, 0.0, viewPxW.toDouble(), viewPxH.toDouble())
            val outSurface = outputPool.acquire(viewPxW, viewPxH)
            var presented = false
            val ulLayer = underlay.layer
            if (outSurface != null && backdropBatchDepth > 0 && ulLayer != null) {
                val task = AppleBackdropFilterController.startRenderCiImageToIoSurface(filteredCi, outBounds, outSurface)
                if (task != null) {
                    hasPendingBatchedContents = true
                    pendingBackdropRenders.add(
                        PendingBackdropRender(
                            support = this,
                            task = task,
                            layer = ulLayer,
                            scale = renderScale,
                            layerContents = AppleBackdropFilterController.ioSurfaceToLayerContents(outSurface)
                        )
                    )
                    presented = true
                }
            }
            if (!presented && outSurface != null &&
                AppleBackdropFilterController.renderCiImageToIoSurface(filteredCi, outBounds, outSurface)
            ) {
                ulLayer?.let { layer ->
                    CATransaction.begin()
                    CATransaction.setDisableActions(true)
                    try {
                        layer.contentsScale = renderScale
                        layer.contents = AppleBackdropFilterController.ioSurfaceToLayerContents(outSurface)
                    } finally {
                        CATransaction.commit()
                    }
                }
                presented = true
            }
            if (!presented) {
                val filteredCg = AppleBackdropFilterController.renderFilteredCiImageToCgImage(
                    ciImage = filteredCi,
                    cropRectPx = outBounds
                ) ?: return
                try {
                    underlay.layer?.let { ulLayer ->
                        CATransaction.begin()
                        CATransaction.setDisableActions(true)
                        try {
                            ulLayer.contentsScale = renderScale
                            ulLayer.contents = CFBridgingRelease(CGImageRetain(filteredCg))
                        } finally {
                            CATransaction.commit()
                        }
                    }
                } finally {
                    CGImageRelease(filteredCg)
                }
            }
            lastUnderlayCaptureW = boundsW
            lastUnderlayCaptureH = boundsH
            lastUnderlayPosX = rx
            lastUnderlayPosY = ry
            lastUnderlayFilter = filter
            lastUnderlayScale = backingScale
            lastUnderlayTreeMutationVer = treeVer
            lastUnderlayFullyCoveredByStage = fullyCoveredByOpaqueStage
            lastUnderlayStageDigest = if (fullyCoveredByOpaqueStage) stageDigest else 0L
            lastUnderlayInterDigest = if (fullyCoveredByOpaqueStage) interDigest else 0L
        } finally {
            isCapturingBackdrop = false
        }
    }

    private fun rebuildStaticBackdropCaches(
        contentView: NSView,
        underlay: NSView,
        behindStages: List<MacosInteractiveSurfaceView>,
        capX0: Double,
        capY0: Double,
        capW: Double,
        capH: Double,
        capPxW: Int,
        capPxH: Int,
        scale: Double,
        treeVer: Long,
        stageIds: List<Long>
    ) {
        releaseStaticCaches()
        val hiddenLayers = ArrayList<CALayer>()
        val hiddenIntermediateLayers = ArrayList<CALayer>()
        fun tempHideLayer(v: NSView, targetList: MutableList<CALayer> = hiddenLayers) {
            val l = v.layer ?: return
            if (!l.hidden) {
                l.hidden = true
                targetList.add(l)
            }
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            tempHideLayer(view)
            tempHideLayer(underlay)
            // Preceding-paint-order isolation: hide all siblings/branches painted AFTER view.
            var cur: NSView = view
            while (!isSameObjcObject(cur, contentView)) {
                val parent = cur.superview ?: break
                val subs = parent.subviews
                val curIdx = subs.indexOfFirst { isSameObjcObject(it as? NSObject, cur) }
                val curZ = cur.layer?.zPosition ?: 0.0
                for (i in subs.indices) {
                    val sib = subs[i] as? NSView ?: continue
                    if (isSameObjcObject(sib, cur)) continue
                    val sibZ = sib.layer?.zPosition ?: 0.0
                    if (sibZ > curZ || (sibZ == curZ && i > curIdx)) {
                        tempHideLayer(sib)
                    }
                }
                cur = parent
            }
            for (stage in behindStages) {
                tempHideLayer(stage)
            }

            // Collect any non-stage views painted between earliest behindStage and view intersecting capture rect & stage.
            val intermediateViews = if (behindStages.isNotEmpty()) {
                collectIntermediateOverlappingViews(
                    contentView = contentView,
                    earliestStage = behindStages.first(),
                    targetView = view,
                    behindStages = behindStages,
                    capX0 = capX0,
                    capY0 = capY0,
                    capX1 = capX0 + capW,
                    capY1 = capY0 + capH
                )
            } else {
                emptyList()
            }
            for (inter in intermediateViews) {
                tempHideLayer(inter, hiddenIntermediateLayers)
            }

            val staticCg = renderSubtreeToCgImage(
                rootLayerOwner = contentView,
                capX0 = capX0,
                capY0 = capY0,
                capPxW = capPxW,
                capPxH = capPxH,
                scale = scale
            ) ?: return
            cachedStaticBehindCg = staticCg

            if (intermediateViews.isNotEmpty()) {
                for (i in hiddenIntermediateLayers.lastIndex downTo 0) {
                    hiddenIntermediateLayers[i].hidden = false
                }
                hiddenIntermediateLayers.clear()
                cachedIntermediateCg = renderIntermediateViewsToCgImage(
                    contentView = contentView,
                    views = intermediateViews,
                    capX0 = capX0,
                    capY0 = capY0,
                    capPxW = capPxW,
                    capPxH = capPxH,
                    scale = scale
                )
            }

            cachedStaticTreeVer = treeVer
            cachedStaticCapX = capX0
            cachedStaticCapY = capY0
            cachedStaticCapW = capW
            cachedStaticCapH = capH
            cachedStaticScale = scale
            cachedStaticStageIds = stageIds
        } finally {
            for (i in hiddenIntermediateLayers.lastIndex downTo 0) {
                hiddenIntermediateLayers[i].hidden = false
            }
            for (i in hiddenLayers.lastIndex downTo 0) {
                hiddenLayers[i].hidden = false
            }
            CATransaction.commit()
        }
    }

    private fun collectStageViews(root: NSView): List<MacosInteractiveSurfaceView> {
        val result = ArrayList<MacosInteractiveSurfaceView>()
        fun walk(v: NSView) {
            if (v is MacosInteractiveSurfaceView) {
                result.add(v)
            }
            for (sub in v.subviews) {
                if (sub is NSView) walk(sub)
            }
        }
        walk(root)
        return result
    }

    private fun sortedPaintOrderSubviews(parent: NSView): List<NSView> {
        val raw = parent.subviews
        if (raw.isEmpty()) return emptyList()
        if (raw.size == 1) {
            val single = raw[0] as? NSView
            return if (single != null) listOf(single) else emptyList()
        }
        val list = ArrayList<NSView>(raw.size)
        var prevZ = Double.NEGATIVE_INFINITY
        var needsSort = false
        for (item in raw) {
            val sub = item as? NSView ?: continue
            val z = sub.layer?.zPosition ?: 0.0
            if (z < prevZ) {
                needsSort = true
            }
            prevZ = z
            list.add(sub)
        }
        if (needsSort) {
            list.sortBy { it.layer?.zPosition ?: 0.0 }
        }
        return list
    }

    private fun collectIntermediateOverlappingViews(
        contentView: NSView,
        earliestStage: MacosInteractiveSurfaceView,
        targetView: NSView,
        behindStages: List<MacosInteractiveSurfaceView>,
        capX0: Double,
        capY0: Double,
        capX1: Double,
        capY1: Double
    ): List<NSView> {
        val excluded = HashSet<NSView>()
        val targetAncestors = HashSet<NSView>()
        val earliestStageAncestors = HashSet<NSView>()
        var anc: NSView? = targetView
        while (anc != null) {
            excluded.add(anc)
            targetAncestors.add(anc)
            if (isSameObjcObject(anc, contentView)) break
            anc = anc.superview
        }
        var lca: NSView = contentView
        var foundLca = false
        for (stage in behindStages) {
            val isEarliest = isSameObjcObject(stage, earliestStage)
            var sAnc: NSView? = stage
            while (sAnc != null) {
                excluded.add(sAnc)
                if (isEarliest) {
                    earliestStageAncestors.add(sAnc)
                }
                if (!foundLca && isEarliest && sAnc in targetAncestors) {
                    lca = sAnc
                    foundLca = true
                }
                if (isSameObjcObject(sAnc, contentView)) break
                sAnc = sAnc.superview
            }
        }

        val out = ArrayList<NSView>()
        var phase = 0
        fun walk(v: NSView) {
            if (phase == 2) return
            if (isSameObjcObject(v, targetView)) {
                phase = 2
                return
            }
            if (isSameObjcObject(v, earliestStage)) {
                phase = 1
                return
            }
            if (v.isHidden() || v.alphaValue <= 0.004) return
            if (phase == 0) {
                if (v in earliestStageAncestors || v in targetAncestors) {
                    for (sub in sortedPaintOrderSubviews(v)) {
                        if (phase == 2) break
                        walk(sub)
                    }
                }
                return
            }
            if (v !in excluded) {
                val r = v.convertRect(v.bounds, toView = contentView)
                val (vx0, vy0, vx1, vy1) = r.useContents {
                    doubleArrayOf(origin.x, origin.y, origin.x + size.width, origin.y + size.height)
                }
                val intersects = vx0 < capX1 && vx1 > capX0 && vy0 < capY1 && vy1 > capY0
                if (!intersects && v.layer?.masksToBounds == true && v !in targetAncestors) {
                    return
                }
                if (intersects) {
                    val ownSupport = (v as? MacosStyledContainerView)?.surfaceSupport
                        ?: (v as? MacosContainerView)?.surfaceSupport
                    if (ownSupport != null && !ownSupport.hasOwnPaintedSurface() && v.subviews.isNotEmpty()) {
                        for (sub in sortedPaintOrderSubviews(v)) {
                            if (phase == 2) break
                            walk(sub)
                        }
                        return
                    }
                    out.add(v)
                    return
                }
            }
            for (sub in sortedPaintOrderSubviews(v)) {
                if (phase == 2) break
                walk(sub)
            }
        }
        walk(lca)
        return out
    }

    private fun compositeTransformedStageImage(
        baseCi: CIImage,
        contentView: NSView,
        stage: MacosInteractiveSurfaceView,
        frameInStage: CValue<CGRect>,
        srcCi: CIImage,
        srcW: Double,
        srcH: Double,
        capX0: Double,
        capY0: Double,
        capPxHD: Double,
        scale: Double
    ): CIImage {
        val vRect = stage.convertRect(frameInStage, toView = contentView)
        val (vx, vy, vw, vh) = vRect.useContents {
            doubleArrayOf(origin.x, origin.y, size.width, size.height)
        }
        val vCiX = (vx - capX0) * scale
        val vCiY = capPxHD - ((vy - capY0) + vh) * scale
        val vCiW = vw * scale
        val vCiH = vh * scale
        if (vCiW <= 0.0 || vCiH <= 0.0) return baseCi
        val tx = CGAffineTransformScale(
            CGAffineTransformMakeTranslation(vCiX, vCiY),
            vCiW / srcW,
            vCiH / srcH
        )
        return srcCi.imageByApplyingTransform(tx).imageByCompositingOverImage(baseCi)
    }

    private fun createSrgbBgraBitmapContext(widthPx: Int, heightPx: Int): CGContextRef? {
        val colorSpace = CGColorSpaceCreateWithName(kCGColorSpaceSRGB) ?: CGColorSpaceCreateDeviceRGB() ?: return null
        val bitmapInfo = kCGBitmapByteOrder32Little or CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value
        val ctx = CGBitmapContextCreate(
            data = null,
            width = widthPx.toULong(),
            height = heightPx.toULong(),
            bitsPerComponent = 8uL,
            bytesPerRow = (widthPx * 4).toULong(),
            space = colorSpace,
            bitmapInfo = bitmapInfo
        )
        CGColorSpaceRelease(colorSpace)
        return ctx
    }

    private fun renderSubtreeToCgImage(
        rootLayerOwner: NSView,
        capX0: Double,
        capY0: Double,
        capPxW: Int,
        capPxH: Int,
        scale: Double
    ): CGImageRef? {
        val layer = rootLayerOwner.layer ?: return null
        val ctx = createSrgbBgraBitmapContext(capPxW, capPxH) ?: return null
        return try {
            // contentView is flipped (isGeometryFlipped=true); flip CGContext Y so top-of-view aligns with row 0.
            CGContextTranslateCTM(ctx, 0.0, capPxH.toDouble())
            CGContextScaleCTM(ctx, scale, -scale)
            CGContextTranslateCTM(ctx, -capX0, -capY0)
            layer.renderInContext(ctx)
            CGBitmapContextCreateImage(ctx)
        } finally {
            CGContextRelease(ctx)
        }
    }

    private fun renderIntermediateViewsToCgImage(
        contentView: NSView,
        views: List<NSView>,
        capX0: Double,
        capY0: Double,
        capPxW: Int,
        capPxH: Int,
        scale: Double
    ): CGImageRef? {
        val ctx = createSrgbBgraBitmapContext(capPxW, capPxH) ?: return null
        return try {
            for (inter in views) {
                val interLayer = inter.layer ?: continue
                val rectInContent = inter.convertRect(inter.bounds, toView = contentView)
                val (ix, iy) = rectInContent.useContents { origin.x to origin.y }
                CGContextSaveGState(ctx)
                try {
                    CGContextTranslateCTM(ctx, 0.0, capPxH.toDouble())
                    CGContextScaleCTM(ctx, scale, -scale)
                    CGContextTranslateCTM(ctx, ix - capX0, iy - capY0)
                    interLayer.renderInContext(ctx)
                } finally {
                    CGContextRestoreGState(ctx)
                }
            }
            CGBitmapContextCreateImage(ctx)
        } finally {
            CGContextRelease(ctx)
        }
    }

    private fun releaseStaticCaches() {
        cachedStaticBehindCg?.let { CGImageRelease(it) }
        cachedStaticBehindCg = null
        cachedIntermediateCg?.let { CGImageRelease(it) }
        cachedIntermediateCg = null
        cachedStaticTreeVer = -1L
        cachedStaticCapX = Double.NaN
        cachedStaticCapY = Double.NaN
        cachedStaticCapW = -1.0
        cachedStaticCapH = -1.0
        cachedStaticScale = -1.0
        cachedStaticStageIds = emptyList()
        cachedOpaqueInterValid = false
        cachedOpaqueInterDigest = 0L
    }
}

internal class MacosForegroundDrawView(
    private val onDraw: (dirtyRect: CValue<NSRect>) -> Unit,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSView(frameRect) {

    private var lastSyncedW: Double = -1.0
    private var lastSyncedH: Double = -1.0

    init {
        setWantsLayer(true)
    }

    override fun isFlipped(): Boolean = true

    override fun hitTest(point: CValue<CGPoint>): NSView? = null

    override fun drawRect(dirtyRect: CValue<NSRect>) {
        onDraw(dirtyRect)
    }

    fun syncToHost(host: NSView, forceRedraw: Boolean = false) {
        val (bw, bh) = host.bounds.useContents { size.width to size.height }
        val sizeChanged = bw != lastSyncedW || bh != lastSyncedH
        if (sizeChanged) {
            setFrame(host.bounds)
            lastSyncedW = bw
            lastSyncedH = bh
        }
        var reattached = false
        if (!isSameObjcObject(superview, host) || !isSameObjcObject(host.subviews.lastOrNull() as? NSObject, this)) {
            if (superview != null) removeFromSuperview()
            host.addSubview(this)
            reattached = true
        }
        if (forceRedraw || sizeChanged || reattached) {
            setNeedsDisplay(true)
        }
    }
}
