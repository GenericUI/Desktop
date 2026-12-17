@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.Rect
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.AppKit.NSEvent
import platform.AppKit.NSScrollView
import platform.AppKit.NSView
import platform.AppKit.NSViewBoundsDidChangeNotification
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSRect
import platform.Foundation.NSSelectorFromString
import platform.darwin.NSObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private class MacosOverflowDocumentView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSView(frameRect) {
    init {
        setAutoresizesSubviews(false)
    }

    override fun isFlipped(): Boolean = true
}

private class MacosOverflowClipObserver(
    private val onChanged: () -> Unit
) : NSObject() {
    val selector = NSSelectorFromString("onOverflowClipBoundsChanged:")

    @ObjCAction
    fun onOverflowClipBoundsChanged(notification: NSNotification) {
        onChanged()
    }
}

private class MacosOverflowScrollView(
    private val support: MacosOverflowScrollSupport,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSScrollView(frameRect) {

    override fun scrollWheel(event: NSEvent) {
        val dx = event.scrollingDeltaX
        val dy = event.scrollingDeltaY
        val clip = contentView()
        val (curX, curY, viewW, viewH) = clip.bounds.useContents {
            doubleArrayOf(origin.x, origin.y, size.width, size.height)
        }
        val docFrame = documentView?.frame
        val docW = docFrame?.useContents { size.width } ?: viewW
        val docH = docFrame?.useContents { size.height } ?: viewH
        val maxX = max(0.0, docW - viewW)
        val maxY = max(0.0, docH - viewH)

        val canVert = support.allowsUserScrollY() && maxY > 0.5 && (
            (dy > 0.0 && curY > 0.5) || (dy < 0.0 && curY < maxY - 0.5)
        )
        val canHorz = support.allowsUserScrollX() && maxX > 0.5 && (
            (dx > 0.0 && curX > 0.5) || (dx < 0.0 && curX < maxX - 0.5)
        )
        if (!canVert && !canHorz) {
            nextResponder?.scrollWheel(event)
            return
        }
        super.scrollWheel(event)
    }
}

/**
 * Shared macOS AppKit container overflow & scrolling delegate supporting HTML-like
 * `VISIBLE` / `HIDDEN` / `CLIP` / `SCROLL` / `AUTO` overflow policies, lazy inner `NSScrollView`
 * wrapping for `AUTO`/`SCROLL`, `layer.masksToBounds` clipping for `HIDDEN`/`CLIP`, and wheel chaining.
 */
class MacosOverflowScrollSupport(
    private val owner: DesktopBaseContainerNativeImpl<MacosViewHandle>
) {
    private var overflowX: OverflowBehavior = OverflowBehavior.HIDDEN
    private var overflowY: OverflowBehavior = OverflowBehavior.HIDDEN
    private var viewportW: Int = 0
    private var viewportH: Int = 0
    private var contentW: Int = 0
    private var contentH: Int = 0
    private var scrollX: Int = 0
    private var scrollY: Int = 0

    private var scrollView: MacosOverflowScrollView? = null
    private var documentView: MacosOverflowDocumentView? = null
    private var boundsObserver: MacosOverflowClipObserver? = null
    private var suppressClipSync: Boolean = false
    private var lastConfiguredHostView: NSView? = null
    private var lastConfiguredClip: Boolean? = null
    private var lastSvRef: NSScrollView? = null
    private var lastSvViewW: Double = -1.0
    private var lastSvViewH: Double = -1.0
    private var lastSvDocW: Double = -1.0
    private var lastSvDocH: Double = -1.0
    private var lastSvNeedV: Boolean? = null
    private var lastSvNeedH: Boolean? = null
    private var lastSvAutohide: Boolean? = null
    private var scrollDirty: Boolean = true

    private fun resetScrollViewCache() {
        lastSvRef = null
        lastSvViewW = -1.0
        lastSvViewH = -1.0
        lastSvDocW = -1.0
        lastSvDocH = -1.0
        lastSvNeedV = null
        lastSvNeedH = null
        lastSvAutohide = null
        scrollDirty = true
    }

    fun clipsOverflow(): Boolean =
        overflowX != OverflowBehavior.VISIBLE || overflowY != OverflowBehavior.VISIBLE

    fun usesScrollView(): Boolean =
        overflowX == OverflowBehavior.AUTO ||
            overflowX == OverflowBehavior.SCROLL ||
            overflowY == OverflowBehavior.AUTO ||
            overflowY == OverflowBehavior.SCROLL

    internal fun allowsUserScrollX(): Boolean =
        overflowX == OverflowBehavior.AUTO || overflowX == OverflowBehavior.SCROLL

    internal fun allowsUserScrollY(): Boolean =
        overflowY == OverflowBehavior.AUTO || overflowY == OverflowBehavior.SCROLL

    fun currentChildOffsetX(): Int = if (usesScrollView()) 0 else scrollX

    fun currentChildOffsetY(): Int = if (usesScrollView()) 0 else scrollY

    fun syncOverflowPolicy(
        hostView: NSView?,
        nextX: OverflowBehavior,
        nextY: OverflowBehavior
    ) {
        overflowX = nextX
        overflowY = nextY
        if (nextX == OverflowBehavior.CLIP || nextX == OverflowBehavior.VISIBLE) {
            if (scrollX != 0) scrollDirty = true
            scrollX = 0
        }
        if (nextY == OverflowBehavior.CLIP || nextY == OverflowBehavior.VISIBLE) {
            if (scrollY != 0) scrollDirty = true
            scrollY = 0
        }
        owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
        if (hostView != null && MacosAppKitDispatch.isMainThread()) {
            syncViewConfiguration(hostView)
        }
    }

    fun updateOverflowMetrics(
        hostView: NSView?,
        viewW: Int,
        viewH: Int,
        nextContentW: Int,
        nextContentH: Int
    ) {
        val nextViewportW = viewW.coerceAtLeast(0)
        val nextViewportH = viewH.coerceAtLeast(0)
        val nextCappedW = max(nextViewportW, nextContentW.coerceAtLeast(0))
        val nextCappedH = max(nextViewportH, nextContentH.coerceAtLeast(0))
        val unchanged = viewportW == nextViewportW &&
            viewportH == nextViewportH &&
            contentW == nextCappedW &&
            contentH == nextCappedH
        if (unchanged &&
            !scrollDirty &&
            (hostView == null ||
                (!usesScrollView() &&
                    scrollView == null &&
                    isSameObjcObject(lastConfiguredHostView, hostView) &&
                    lastConfiguredClip == clipsOverflow()) ||
                (usesScrollView() &&
                    scrollView != null &&
                    isSameObjcObject(lastSvRef, scrollView)))
        ) {
            return
        }
        viewportW = nextViewportW
        viewportH = nextViewportH
        contentW = nextCappedW
        contentH = nextCappedH

        val maxX = max(0, contentW - viewportW)
        val maxY = max(0, contentH - viewportH)
        val nextX = if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) 0 else scrollX.coerceIn(0, maxX)
        val nextY = if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) 0 else scrollY.coerceIn(0, maxY)
        if (nextX != scrollX || nextY != scrollY) {
            scrollX = nextX
            scrollY = nextY
            scrollDirty = true
            owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
        }
        if (hostView != null && MacosAppKitDispatch.isMainThread()) {
            syncViewConfiguration(hostView)
        }
    }

    fun setScrollPosition(hostView: NSView?, x: Int, y: Int): Boolean {
        val maxX = max(0, contentW - viewportW)
        val maxY = max(0, contentH - viewportH)
        val targetX = if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) 0 else x.coerceIn(0, maxX)
        val targetY = if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) 0 else y.coerceIn(0, maxY)
        val changed = targetX != scrollX || targetY != scrollY
        scrollX = targetX
        scrollY = targetY
        if (changed) {
            scrollDirty = true
            owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
        }
        if (hostView != null && MacosAppKitDispatch.isMainThread()) {
            val sv = scrollView
            if (sv != null && usesScrollView()) {
                val clip = sv.contentView()
                suppressClipSync = true
                try {
                    clip.scrollToPoint(NSMakePoint(scrollX.toDouble(), scrollY.toDouble()))
                    sv.reflectScrolledClipView(clip)
                } finally {
                    suppressClipSync = false
                }
            } else if (changed) {
                reapplyHostChildFrames(hostView)
            }
        }
        return true
    }

    fun syncViewConfiguration(hostView: NSView) {
        val clip = clipsOverflow()
        if (!usesScrollView() &&
            scrollView == null &&
            isSameObjcObject(lastConfiguredHostView, hostView) &&
            lastConfiguredClip == clip
        ) {
            return
        }
        hostView.setWantsLayer(true)
        val layer = hostView.layer
        layer?.masksToBounds = clip

        if (usesScrollView()) {
            lastConfiguredHostView = null
            lastConfiguredClip = null
            val sv = ensureScrollView(hostView)
            val doc = documentView ?: return
            val (bw, bh) = hostView.bounds.useContents { size.width to size.height }
            val vw = if (bw > 0.0) bw else viewportW.toDouble().coerceAtLeast(0.0)
            val vh = if (bh > 0.0) bh else viewportH.toDouble().coerceAtLeast(0.0)
            val svSame = isSameObjcObject(lastSvRef, sv)
            var scrollerConfigChanged = !svSame
            var geometryChanged = !svSame

            val svFrameMatches = svSame && sv.frame.useContents {
                abs(origin.x) < 0.01 &&
                    abs(origin.y) < 0.01 &&
                    abs(size.width - vw) < 0.01 &&
                    abs(size.height - vh) < 0.01
            }
            if (!svFrameMatches) {
                sv.setFrame(NSMakeRect(0.0, 0.0, vw, vh))
                lastSvViewW = vw
                lastSvViewH = vh
                geometryChanged = true
            } else if (!svSame || vw != lastSvViewW || vh != lastSvViewH) {
                lastSvViewW = vw
                lastSvViewH = vh
            }

            val needV = overflowY == OverflowBehavior.SCROLL || (overflowY == OverflowBehavior.AUTO && contentH > vh + 0.5)
            val needH = overflowX == OverflowBehavior.SCROLL || (overflowX == OverflowBehavior.AUTO && contentW > vw + 0.5)
            val autohide = overflowX != OverflowBehavior.SCROLL && overflowY != OverflowBehavior.SCROLL
            if (!svSame || lastSvNeedV != needV) {
                sv.setHasVerticalScroller(needV)
                lastSvNeedV = needV
                scrollerConfigChanged = true
            }
            if (!svSame || lastSvNeedH != needH) {
                sv.setHasHorizontalScroller(needH)
                lastSvNeedH = needH
                scrollerConfigChanged = true
            }
            if (!svSame || lastSvAutohide != autohide) {
                sv.setAutohidesScrollers(autohide)
                lastSvAutohide = autohide
                scrollerConfigChanged = true
            }
            val docW = max(vw, contentW.toDouble())
            val docH = max(vh, contentH.toDouble())
            val docFrameMatches = svSame && doc.frame.useContents {
                abs(origin.x) < 0.01 &&
                    abs(origin.y) < 0.01 &&
                    abs(size.width - docW) < 0.01 &&
                    abs(size.height - docH) < 0.01
            }
            if (!docFrameMatches) {
                doc.setFrame(NSMakeRect(0.0, 0.0, docW, docH))
                lastSvDocW = docW
                lastSvDocH = docH
                geometryChanged = true
            } else if (!svSame || docW != lastSvDocW || docH != lastSvDocH) {
                lastSvDocW = docW
                lastSvDocH = docH
            }
            if (scrollerConfigChanged) {
                sv.tile()
            }
            if (geometryChanged || scrollerConfigChanged || scrollDirty) {
                val clipView = sv.contentView()
                val (curX, curY) = clipView.bounds.useContents { origin.x to origin.y }
                if (abs(curX - scrollX.toDouble()) > 0.5 || abs(curY - scrollY.toDouble()) > 0.5) {
                    suppressClipSync = true
                    try {
                        clipView.scrollToPoint(NSMakePoint(scrollX.toDouble(), scrollY.toDouble()))
                    } finally {
                        suppressClipSync = false
                    }
                }
                sv.reflectScrolledClipView(clipView)
                scrollDirty = false
            }
            lastSvRef = sv
        } else {
            teardownScrollView(hostView)
            if (layer != null) {
                lastConfiguredHostView = hostView
                lastConfiguredClip = clip
            } else {
                lastConfiguredHostView = null
                lastConfiguredClip = null
            }
        }
    }

    fun syncChildViews(
        hostView: NSView,
        childViews: List<NSView>,
        pinnedBackViews: List<NSView>
    ) {
        if (usesScrollView()) {
            val sv = ensureScrollView(hostView)
            val doc = documentView ?: return
            MacosAppKitDispatch.syncChildViewHierarchy(hostView, listOf(sv), pinnedBackViews)
            MacosAppKitDispatch.syncChildViewHierarchy(doc, childViews)
            syncViewConfiguration(hostView)
        } else {
            teardownScrollView(hostView)
            MacosAppKitDispatch.syncChildViewHierarchy(hostView, childViews, pinnedBackViews)
        }
    }

    fun isChildViewHierarchyInSync(
        hostView: NSView,
        childViews: List<NSView>,
        pinnedBackViews: List<NSView>
    ): Boolean {
        return if (usesScrollView()) {
            val sv = scrollView ?: return false
            val doc = documentView ?: return false
            MacosAppKitDispatch.isChildViewHierarchyInSync(hostView, listOf(sv), pinnedBackViews) &&
                MacosAppKitDispatch.isChildViewHierarchyInSync(doc, childViews)
        } else {
            if (scrollView != null) return false
            MacosAppKitDispatch.isChildViewHierarchyInSync(hostView, childViews, pinnedBackViews)
        }
    }

    fun applyChildFrameOffset(bounds: Rect): Rect =
        if (!usesScrollView() && (scrollX != 0 || scrollY != 0)) {
            Rect(bounds.x - scrollX, bounds.y - scrollY, bounds.width, bounds.height)
        } else {
            bounds
        }

    fun dispose() {
        lastConfiguredHostView = null
        lastConfiguredClip = null
        resetScrollViewCache()
        val obs = boundsObserver
        val sv = scrollView
        boundsObserver = null
        scrollView = null
        documentView = null
        obs?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        sv?.removeFromSuperview()
    }

    private fun ensureScrollView(hostView: NSView): MacosOverflowScrollView {
        scrollView?.let { return it }
        val sv = MacosOverflowScrollView(this, hostView.bounds).apply {
            setAutomaticallyAdjustsContentInsets(false)
            setDrawsBackground(false)
            setWantsLayer(true)
        }
        val doc = MacosOverflowDocumentView(hostView.bounds)
        sv.setDocumentView(doc)
        val clip = sv.contentView()
        clip.setPostsBoundsChangedNotifications(true)
        val obs = MacosOverflowClipObserver {
            if (suppressClipSync) return@MacosOverflowClipObserver
            val (cx, cy) = clip.bounds.useContents {
                origin.x.roundToInt() to origin.y.roundToInt()
            }
            val nextX = if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) 0 else cx.coerceAtLeast(0)
            val nextY = if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) 0 else cy.coerceAtLeast(0)
            scrollX = nextX
            scrollY = nextY
            owner.setStoredScrollPosition(nextX, nextY, fireListener = true)
        }
        NSNotificationCenter.defaultCenter.addObserver(
            observer = obs,
            selector = obs.selector,
            name = NSViewBoundsDidChangeNotification,
            `object` = clip
        )
        scrollView = sv
        documentView = doc
        boundsObserver = obs
        resetScrollViewCache()
        return sv
    }

    private fun teardownScrollView(hostView: NSView) {
        val sv = scrollView ?: return
        lastConfiguredHostView = null
        lastConfiguredClip = null
        resetScrollViewCache()
        val doc = documentView
        val obs = boundsObserver
        scrollView = null
        documentView = null
        boundsObserver = null
        obs?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        if (doc != null) {
            for (sub in doc.subviews.toList()) {
                val v = sub as? NSView ?: continue
                v.removeFromSuperview()
                hostView.addSubview(v)
            }
        }
        sv.removeFromSuperview()
    }

    private fun reapplyHostChildFrames(hostView: NSView) {
        val children = owner.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
        for (child in children) {
            val childView = MacosAppKitDispatch.resolveOrCreateChildNsView(child) ?: continue
            MacosAppKitDispatch.applyFrameAndTransform(
                view = childView,
                bounds = applyChildFrameOffset(child.nativeWidget.bounds),
                transform = (child.nativeWidget as? MacosViewHandle)?.cssTransform,
                useAlignmentRectExpansion = child.usesNativeControlAlignmentExpansion(),
                knownHandle = child.nativeWidget as? MacosViewHandle
            )
        }
    }
}
