@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.css.CssTransform
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.readValue
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.useContents
import platform.AppKit.NSView
import platform.AppKit.NSWindowAbove
import platform.AppKit.frameForAlignmentRect
import platform.CoreGraphics.CGAffineTransformMake
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSOrderedAscending
import platform.Foundation.NSOrderedDescending
import platform.Foundation.NSOrderedSame
import platform.Foundation.NSThread
import platform.QuartzCore.CALayer
import platform.QuartzCore.CATransaction
import platform.QuartzCore.CATransform3DConcat
import platform.QuartzCore.CATransform3DIdentity
import platform.QuartzCore.CATransform3DMakeAffineTransform
import platform.QuartzCore.CATransform3DMakeTranslation
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.math.PI

internal class MacosSubviewOrderSpec(
    val pinnedBackViews: List<NSView>,
    val orderedChildViews: List<NSView>
) {
    fun rankFor(view: NSView): Int {
        for (i in pinnedBackViews.indices) {
            if (isSameObjcObject(pinnedBackViews[i], view)) return -10000 + i
        }
        for (i in orderedChildViews.indices) {
            if (isSameObjcObject(orderedChildViews[i], view)) return i
        }
        return 100000
    }
}

internal object MacosAppKitDispatch {

    private val identityTransform3D by lazy { CATransform3DIdentity.readValue() }
    private val syncingHierarchyParents = HashSet<NSView>()
    internal var globalViewHierarchyVersion: Long = 0L
    internal var globalViewReparentOrSwapVersion: Long = 0L

    internal fun isSyncingChildHierarchy(parentView: NSView): Boolean = parentView in syncingHierarchyParents

    fun isMainThread(): Boolean = NSThread.isMainThread

    inline fun onMainOrDefer(crossinline block: () -> Unit) {
        if (NSThread.isMainThread) {
            block()
        } else {
            dispatch_async(dispatch_get_main_queue()) {
                block()
            }
        }
    }

    fun detachViewOnMain(view: NSView?) {
        if (view != null) {
            onMainOrDefer {
                if (view.superview != null) {
                    view.removeFromSuperview()
                    globalViewReparentOrSwapVersion++
                }
            }
        }
    }

    fun resolveOrCreateChildNsView(child: DesktopBaseNativeImpl<*>): NSView? {
        val widget = child.nativeWidget
        if (widget is MacosViewHandle) {
            return widget.ensureNsViewOnMain()
        }
        if (widget.interactiveSurfaceSpec != null) {
            val cached = widget.attributes["macosMountedSurfaceView"] as? MacosInteractiveSurfaceView
            val view = cached ?: if (isMainThread()) {
                MacosInteractiveSurfaceView(surfaceWidget = widget).also { created ->
                    widget.attributes["macosMountedSurfaceView"] = created
                }
            } else {
                null
            }
            if (view != null) {
                view.setHidden(!widget.visible)
                view.setAlphaValue(widget.opacity.coerceIn(0f, 1f).toDouble())
                view.setToolTip(widget.tooltipText)
            }
            return view
        }
        return null
    }

    /**
     * Synchronizes [parentView]'s `subviews` to match [orderedChildViews] preceded by any
     * [pinnedBackViews] (e.g. a backdrop `NSVisualEffectView` or background surface view).
     *
     * Retained views remain mounted without calling `removeFromSuperview()`, preserving
     * `NSWindow.firstResponder` across Z-order sorts.
     */
    fun syncChildViewHierarchy(
        parentView: NSView,
        orderedChildViews: List<NSView>,
        pinnedBackViews: List<NSView> = emptyList(),
        assignSequentialZPositions: Boolean = true
    ) {
        if (!isMainThread()) {
            onMainOrDefer { syncChildViewHierarchy(parentView, orderedChildViews, pinnedBackViews, assignSequentialZPositions) }
            return
        }
        if (!syncingHierarchyParents.add(parentView)) return
        var hierarchyMutated = false
        var stoleFromOtherParent = false
        try {
            parentView.setWantsLayer(true)
            val currentSubviews = parentView.subviews.filterIsInstance<NSView>()
            val keepSet = ArrayList<NSView>(pinnedBackViews.size + orderedChildViews.size).apply {
                addAll(pinnedBackViews)
                addAll(orderedChildViews)
            }

            for (existing in currentSubviews) {
                if (keepSet.none { isSameObjcObject(it, existing as? NSObject) }) {
                    existing.removeFromSuperview()
                    hierarchyMutated = true
                }
            }

            for (pinned in pinnedBackViews) {
                pinned.setWantsLayer(true)
                if (!isSameObjcObject(pinned.superview, parentView)) {
                    if (pinned.superview != null) {
                        stoleFromOtherParent = true
                        pinned.removeFromSuperview()
                    }
                    parentView.addSubview(pinned)
                    hierarchyMutated = true
                }
            }
            for (child in orderedChildViews) {
                child.setWantsLayer(true)
                if (!isSameObjcObject(child.superview, parentView)) {
                    if (child.superview != null) {
                        stoleFromOtherParent = true
                        child.removeFromSuperview()
                    }
                    parentView.addSubview(child)
                    MacosFocusSupport.syncHandleFocusableOnAttach(child)
                    hierarchyMutated = true
                }
            }

            if (assignSequentialZPositions || pinnedBackViews.isNotEmpty()) {
                val updatedSubviews = parentView.subviews
                var orderMatches = updatedSubviews.size == keepSet.size
                if (orderMatches) {
                    for (i in keepSet.indices) {
                        if (!isSameObjcObject(updatedSubviews[i] as? NSObject, keepSet[i])) {
                            orderMatches = false
                            break
                        }
                    }
                }
                if (!orderMatches || !areManagedSublayersOrdered(parentView, pinnedBackViews, orderedChildViews)) {
                    val spec = MacosSubviewOrderSpec(pinnedBackViews, orderedChildViews)
                    val specRef = StableRef.create(spec)
                    try {
                        parentView.sortSubviewsUsingFunction(
                            compare = staticCFunction { viewA, viewB, ctx ->
                                if (ctx == null || viewA == null || viewB == null) {
                                    NSOrderedSame
                                } else {
                                    val order = ctx.asStableRef<MacosSubviewOrderSpec>().get()
                                    val rankA = order.rankFor(viewA)
                                    val rankB = order.rankFor(viewB)
                                    when {
                                        rankA < rankB -> NSOrderedAscending
                                        rankA > rankB -> NSOrderedDescending
                                        else -> NSOrderedSame
                                    }
                                }
                            },
                            context = specRef.asCPointer()
                        )
                        hierarchyMutated = true
                    } finally {
                        specRef.dispose()
                    }
                }

                var anyZDiffers = false
                for (i in pinnedBackViews.indices) {
                    val layer = pinnedBackViews[i].layer
                    if (layer == null || layer.zPosition != (-1000 + i).toDouble()) {
                        anyZDiffers = true
                        break
                    }
                }
                if (!anyZDiffers) {
                    for (i in orderedChildViews.indices) {
                        val layer = orderedChildViews[i].layer
                        if (layer == null || layer.zPosition != i.toDouble()) {
                            anyZDiffers = true
                            break
                        }
                    }
                }
                if (anyZDiffers) {
                    hierarchyMutated = true
                    CATransaction.begin()
                    CATransaction.setDisableActions(true)
                    try {
                        for (i in pinnedBackViews.indices) {
                            val pinned = pinnedBackViews[i]
                            pinned.setWantsLayer(true)
                            pinned.layer?.zPosition = (-1000 + i).toDouble()
                        }
                        for (i in orderedChildViews.indices) {
                            val child = orderedChildViews[i]
                            child.setWantsLayer(true)
                            child.layer?.zPosition = i.toDouble()
                        }
                    } finally {
                        CATransaction.commit()
                    }
                }
            }
        } finally {
            if (hierarchyMutated) {
                globalViewHierarchyVersion++
            }
            if (stoleFromOtherParent) {
                globalViewReparentOrSwapVersion++
            }
            syncingHierarchyParents.remove(parentView)
        }
    }

    private fun areManagedSublayersOrdered(
        parentView: NSView,
        pinnedBackViews: List<NSView>,
        orderedChildViews: List<NSView>
    ): Boolean {
        val totalCount = pinnedBackViews.size + orderedChildViews.size
        if (totalCount <= 1) return true
        val sublayers = parentView.layer?.sublayers ?: return false
        var targetIdx = 0
        fun viewAt(idx: Int): NSView =
            if (idx < pinnedBackViews.size) pinnedBackViews[idx] else orderedChildViews[idx - pinnedBackViews.size]
        var targetLayer = viewAt(0).layer ?: return false
        for (sub in sublayers) {
            if (isSameObjcObject(sub as? NSObject, targetLayer)) {
                targetIdx++
                if (targetIdx == totalCount) return true
                targetLayer = viewAt(targetIdx).layer ?: return false
            }
        }
        return false
    }

    fun isChildViewHierarchyInSync(
        parentView: NSView,
        orderedChildViews: List<NSView>,
        pinnedBackViews: List<NSView> = emptyList()
    ): Boolean {
        if (!parentView.wantsLayer || parentView.layer == null) return false
        val subs = parentView.subviews
        if (subs.size != pinnedBackViews.size + orderedChildViews.size) return false
        for (i in pinnedBackViews.indices) {
            val pinned = pinnedBackViews[i]
            if (!isSameObjcObject(subs[i] as? NSObject, pinned)) return false
            if (!pinned.wantsLayer) return false
            val layer = pinned.layer ?: return false
            if (layer.zPosition != (-1000 + i).toDouble()) return false
        }
        val offset = pinnedBackViews.size
        for (i in orderedChildViews.indices) {
            val child = orderedChildViews[i]
            if (!isSameObjcObject(subs[offset + i] as? NSObject, child)) return false
            if (!child.wantsLayer) return false
            val layer = child.layer ?: return false
            if (layer.zPosition != i.toDouble()) return false
        }
        return areManagedSublayersOrdered(parentView, pinnedBackViews, orderedChildViews)
    }

    /**
     * Dynamically swaps a mounted [NSView] inside its parent container while preserving layout bounds,
     * Z-order placement, and active window responder focus.
     */
    fun swapMountedView(
        handle: MacosViewHandle,
        oldView: NSView?,
        newView: NSView,
        owner: DesktopBaseNativeImpl<*>
    ) {
        if (!isMainThread()) {
            onMainOrDefer { swapMountedView(handle, oldView, newView, owner) }
            return
        }
        if (isSameObjcObject(oldView, newView)) {
            handle.nsView = newView
            return
        }
        val parent = oldView?.superview
        val wasFocused = isSameObjcObject(oldView?.window?.firstResponder, oldView)
        val bounds = owner.nativeWidget.bounds

        handle.nsView = newView
        newView.setWantsLayer(true)
        newView.setHidden(!owner.nativeWidget.visible)
        newView.setAlphaValue(owner.nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
        newView.setToolTip(owner.nativeWidget.tooltipText)

        if (parent != null && !isSameObjcObject(parent, newView) && oldView != null) {
            if (!isSameObjcObject(newView.superview, parent)) {
                parent.addSubview(newView, positioned = NSWindowAbove, relativeTo = oldView)
            }
            oldView.layer?.zPosition?.let { prevZ ->
                CATransaction.begin()
                CATransaction.setDisableActions(true)
                try {
                    newView.layer?.zPosition = prevZ
                } finally {
                    CATransaction.commit()
                }
            }
            oldView.removeFromSuperview()
            globalViewHierarchyVersion++
            globalViewReparentOrSwapVersion++
        } else {
            if (oldView != null) {
                oldView.removeFromSuperview()
                globalViewHierarchyVersion++
                globalViewReparentOrSwapVersion++
            }
        }

        handle.lastAppliedFrameView = null
        handle.lastAppliedFrameBounds = null
        handle.lastAppliedFrameTransform = null
        handle.hasNonIdentityLayerTransform = false

        applyFrameAndTransform(
            view = newView,
            bounds = bounds,
            transform = handle.cssTransform,
            useAlignmentRectExpansion = false
        )

        if (wasFocused) {
            newView.window?.makeFirstResponder(newView)
        }
    }

    /**
     * Resets `layer.transform` before applying [bounds] into the AppKit frame
     * (so `NSView.hitTest:`, `convertRect:`, and `cacheDisplayInRect` match visual bounds —
     * `DesktopContainerLayoutController` / `BrowserLayoutEngine` already fold 2D translations
     * into `bounds`), expands standard AppKit control alignment frames when
     * [useAlignmentRectExpansion] is true, and applies centered 2D rotation/scale via
     * `CALayer.transform`.
     */
    fun applyFrameAndTransform(
        view: NSView,
        bounds: Rect,
        transform: CssTransform?,
        useAlignmentRectExpansion: Boolean,
        knownHandle: MacosViewHandle? = null
    ) {
        if (!isMainThread()) {
            onMainOrDefer {
                applyFrameAndTransform(view, bounds, transform, useAlignmentRectExpansion, knownHandle)
            }
            return
        }
        val handle = knownHandle ?: MacosFocusSupport.directHandleForView(view)
        if (handle != null &&
            isSameObjcObject(handle.lastAppliedFrameView, view) &&
            handle.lastAppliedFrameBounds == bounds &&
            handle.lastAppliedFrameTransform == transform &&
            handle.lastAppliedFrameAlignExpand == useAlignmentRectExpansion
        ) {
            return
        }

        val w = bounds.width.coerceAtLeast(0).toDouble()
        val h = bounds.height.coerceAtLeast(0).toDouble()
        val affine = if (transform != null && !transform.isIdentity && w > 0.0 && h > 0.0) {
            transform.toAffineMatrix2D(w.toFloat(), h.toFloat())
        } else {
            null
        }
        val hasLayerTransform = affine != null &&
            (affine.a != 1f || affine.b != 0f || affine.c != 0f || affine.d != 1f)

        if (handle?.hasNonIdentityLayerTransform == true || (handle == null && transform != null && !hasLayerTransform)) {
            view.layer?.let { layer ->
                layer.transform = identityTransform3D
            }
        }

        val frameUnchangedFast = handle != null &&
            isSameObjcObject(handle.lastAppliedFrameView, view) &&
            handle.lastAppliedFrameBounds == bounds &&
            handle.lastAppliedFrameAlignExpand == useAlignmentRectExpansion

        if (!frameUnchangedFast) {
            val layoutRect = CGRectMake(
                bounds.x.toDouble(),
                bounds.y.toDouble(),
                w,
                h
            )
            if (!useAlignmentRectExpansion) {
                view.setFrame(layoutRect)
            } else {
                val targetFrame = if (w > 0.0 && h > 0.0) {
                    view.frameForAlignmentRect(layoutRect)
                } else {
                    layoutRect
                }
                if (handle != null) {
                    view.setFrame(targetFrame)
                } else {
                    var curX = 0.0
                    var curY = 0.0
                    var curW = 0.0
                    var curH = 0.0
                    view.frame.useContents {
                        curX = origin.x
                        curY = origin.y
                        curW = size.width
                        curH = size.height
                    }
                    val frameChanged = targetFrame.useContents {
                        kotlin.math.abs(curX - origin.x) > 0.5 ||
                            kotlin.math.abs(curY - origin.y) > 0.5 ||
                            kotlin.math.abs(curW - size.width) > 0.5 ||
                            kotlin.math.abs(curH - size.height) > 0.5
                    }
                    if (frameChanged) {
                        view.setFrame(targetFrame)
                    }
                }
            }
        }

        if (hasLayerTransform && affine != null) {
            view.setWantsLayer(true)
            val layer = view.layer
            if (layer != null) {
                val ax = layer.anchorPoint.useContents { x }
                val ay = layer.anchorPoint.useContents { y }
                val cx = (0.5 - ax) * w
                val cy = (0.5 - ay) * h

                val t1 = CATransform3DMakeTranslation(cx, cy, 0.0)
                val core = CATransform3DMakeAffineTransform(
                    CGAffineTransformMake(
                        affine.a.toDouble(),
                        affine.b.toDouble(),
                        affine.c.toDouble(),
                        affine.d.toDouble(),
                        0.0,
                        0.0
                    )
                )
                val t2 = CATransform3DMakeTranslation(-cx, -cy, 0.0)
                layer.transform = CATransform3DConcat(CATransform3DConcat(t2, core), t1)
            }
        }

        if (handle != null) {
            handle.lastAppliedFrameView = view
            handle.lastAppliedFrameBounds = bounds
            handle.lastAppliedFrameTransform = transform
            handle.lastAppliedFrameAlignExpand = useAlignmentRectExpansion
            handle.hasNonIdentityLayerTransform = hasLayerTransform
        }
    }

    fun hitTestOverflowChildren(view: NSView, pointInSuperview: kotlinx.cinterop.CValue<platform.CoreGraphics.CGPoint>): NSView? {
        val sv = view.superview ?: return null
        val localPt = view.convertPoint(pointInSuperview, fromView = sv)
        val subs = view.subviews
        for (i in subs.indices.reversed()) {
            val child = subs[i] as? NSView ?: continue
            val childHit = child.hitTest(localPt)
            if (childHit != null) return childHit
        }
        return null
    }
}
