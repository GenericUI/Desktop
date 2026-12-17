@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos.impl

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.desktop.widget.DesktopScrollViewNativeImpl
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.MacosAppKitDispatch
import com.nexustools.genericui.macos.MacosNativeWindowHost
import com.nexustools.genericui.macos.MacosViewHandle
import com.nexustools.genericui.macos.usesNativeControlAlignmentExpansion
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssTransform
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.AppKit.NSScrollView
import platform.AppKit.NSView
import platform.AppKit.NSViewBoundsDidChangeNotification
import platform.Foundation.NSEdgeInsetsMake
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSRect
import platform.Foundation.NSSelectorFromString
import platform.darwin.NSObject
import kotlin.math.abs
import kotlin.math.roundToInt

internal class MacosScrollDocumentView(
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 200.0, 200.0)
) : NSView(frameRect) {
    init {
        setAutoresizesSubviews(false)
    }

    override fun isFlipped(): Boolean = true
}

internal class MacosClipBoundsObserver(
    private val onBoundsChanged: () -> Unit
) : NSObject() {

    val boundsSelector = NSSelectorFromString("onClipViewBoundsChanged:")

    @ObjCAction
    fun onClipViewBoundsChanged(notification: NSNotification) {
        onBoundsChanged()
    }
}

/**
 * macOS AppKit retained [NSScrollView] with a flipped [MacosScrollDocumentView] implementation of
 * [DesktopScrollViewNativeImpl].
 */
internal class MacosScrollViewNativeImpl(
    nativeWidget: MacosViewHandle
) : DesktopScrollViewNativeImpl<MacosViewHandle>(nativeWidget) {

    private var scrollView: NSScrollView? = null
    private var documentView: MacosScrollDocumentView? = null
    private var boundsObserver: MacosClipBoundsObserver? = null
    private var hadVerticalOverflow: Boolean = false
    private var explicitScrollContentInsets: EdgeInsets = EdgeInsets.ZERO
    private var autoGlassTopPx: Float = 0f
    private var autoGlassBottomPx: Float = 0f
    private var autoGlassLeftPx: Float = 0f
    private var autoGlassRightPx: Float = 0f
    private var lastAppliedInsetTop: Double = -1.0
    private var lastAppliedInsetLeft: Double = -1.0
    private var lastAppliedInsetBottom: Double = -1.0
    private var lastAppliedInsetRight: Double = -1.0

    override val participatesInGlassUnderscroll: Boolean
        get() = true

    override fun onAutoGlassContentInsetsChanged(
        topPx: Float,
        bottomPx: Float,
        leftPx: Float,
        rightPx: Float
    ) {
        autoGlassTopPx = topPx.coerceAtLeast(0f)
        autoGlassBottomPx = bottomPx.coerceAtLeast(0f)
        autoGlassLeftPx = leftPx.coerceAtLeast(0f)
        autoGlassRightPx = rightPx.coerceAtLeast(0f)
        if (MacosAppKitDispatch.isMainThread()) {
            syncAutoGlassInsets()
        } else {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) syncAutoGlassInsets()
            }
        }
    }

    override fun setScrollContentInsets(insets: EdgeInsets) {
        val sanitized = EdgeInsets(
            top = insets.top.coerceAtLeast(0),
            right = insets.right.coerceAtLeast(0),
            bottom = insets.bottom.coerceAtLeast(0),
            left = insets.left.coerceAtLeast(0)
        )
        if (explicitScrollContentInsets == sanitized) return
        explicitScrollContentInsets = sanitized
        nativeWidget.attributes["scrollContentInsets"] = sanitized
        if (MacosAppKitDispatch.isMainThread()) {
            syncAutoGlassInsets()
        } else {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) syncAutoGlassInsets()
            }
        }
    }

    override fun getScrollContentInsets(): EdgeInsets = explicitScrollContentInsets

    init {
        val controller = DesktopContainerLayoutController(
            host = this,
            defaultFlexDirection = FlexDirection.COLUMN
        )
        controller.onZOrderUpdated = { ordered ->
            syncDocumentSubviews(ordered)
        }
        layoutController = controller
        syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.AUTO)
        nativeWidget.onViewportRedisplayRequested = {
            MacosNativeWindowHost.requestViewportRedisplay(scrollView)
        }
        nativeWidget.viewMaterializer = { ensureScrollView() }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureScrollView()
        }
    }

    private fun ensureScrollView(): NSScrollView {
        scrollView?.let { return it }
        val sv = NSScrollView(frame = NSMakeRect(0.0, 0.0, 240.0, 240.0)).apply {
            setAutomaticallyAdjustsContentInsets(false)
            setHasVerticalScroller(true)
            setHasHorizontalScroller(false)
            setDrawsBackground(false)
            setAutohidesScrollers(true)
        }
        val doc = MacosScrollDocumentView(NSMakeRect(0.0, 0.0, 240.0, 240.0))
        sv.setDocumentView(doc)
        val clipView = sv.contentView()
        clipView.setPostsBoundsChangedNotifications(true)

        val obs = MacosClipBoundsObserver {
            val (cx, cy) = clipView.bounds.useContents {
                origin.x.roundToInt() to origin.y.roundToInt()
            }
            val nextX = if (overflowXState == OverflowBehavior.CLIP || overflowXState == OverflowBehavior.VISIBLE) 0 else cx
            val nextY = if (overflowYState == OverflowBehavior.CLIP || overflowYState == OverflowBehavior.VISIBLE) 0 else cy
            updateScrollPositionFromHost(nextX, nextY)
            setStoredScrollPosition(nextX, nextY, fireListener = true)
        }
        NSNotificationCenter.defaultCenter.addObserver(
            observer = obs,
            selector = obs.boundsSelector,
            name = NSViewBoundsDidChangeNotification,
            `object` = clipView
        )
        scrollView = sv
        documentView = doc
        boundsObserver = obs
        lastAppliedInsetTop = -1.0
        nativeWidget.nsView = sv
        sv.setHidden(!nativeWidget.visible)
        sv.setAlphaValue(nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
        sv.setToolTip(nativeWidget.tooltipText)
        syncAutoGlassInsets()
        return sv
    }

    private fun syncDocumentSubviews(orderedChildren: List<DesktopBaseNativeImpl<*>>) {
        val doc = documentView ?: run {
            ensureScrollView()
            documentView ?: return
        }
        val childViews = ArrayList<NSView>(orderedChildren.size)
        for (child in orderedChildren) {
            val v = (child.nativeWidget as? MacosViewHandle)?.ensureNsViewOnMain()
            if (v != null) childViews.add(v)
        }
        MacosAppKitDispatch.syncChildViewHierarchy(doc, childViews)
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        super.onChildAddedNative(childImpl, index)
        if (MacosAppKitDispatch.isMainThread()) {
            syncDocumentSubviews(getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>())
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        super.onChildRemovedNative(childImpl)
        if (MacosAppKitDispatch.isMainThread()) {
            syncDocumentSubviews(getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>())
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun onChildrenClearedNative() {
        super.onChildrenClearedNative()
        if (MacosAppKitDispatch.isMainThread()) {
            syncDocumentSubviews(emptyList())
        }
        nativeWidget.requestRetainedRelayout()
    }

    private fun resolveRealizedContentWidth(sv: NSScrollView?, fallbackWidth: Float): Float {
        if (sv != null) {
            val frameW = sv.frame.useContents { size.width }
            val contentSizeW = sv.contentSize.useContents { this.width }
            if (contentSizeW > 0.0 && abs(frameW - fallbackWidth.toDouble()) <= 1.0) {
                return contentSizeW.toFloat().coerceAtLeast(1f)
            }
        }
        return fallbackWidth.coerceAtLeast(1f)
    }

    private fun layoutDocumentChildren(contentW: Float, viewportHeight: Float): Pair<Double, Double> {
        val pref = layoutController?.measureScrollableContentSize(contentW)
            ?: layoutController?.measurePreferredSize(contentW, null)
        val layoutH = maxOf(viewportHeight, pref?.height?.toFloat() ?: viewportHeight)
        layoutController?.layoutInBounds(contentW, layoutH)
        val ordered = layoutController?.resolveChildrenSortedByZIndex()
            ?: getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
        val scrollPad = getEffectivePaddingInsets(contentW, layoutH)
        var maxRight = contentW.toDouble().coerceAtLeast(1.0)
        var contentBottom = (scrollPad.top + scrollPad.bottom).toDouble().coerceAtLeast(1.0)
        for (child in ordered) {
            if (child.isVisible() && child.nativeWidget.visible) {
                val b = child.nativeWidget.bounds
                val m = child.nativeWidget.margin
                maxRight = maxOf(maxRight, (b.right + m.right + scrollPad.right).toDouble())
                contentBottom = maxOf(contentBottom, (b.bottom + m.bottom + scrollPad.bottom).toDouble())
            }
            val childHandle = child.nativeWidget as? MacosViewHandle ?: continue
            val v = childHandle.ensureNsViewOnMain() ?: continue
            MacosAppKitDispatch.applyFrameAndTransform(
                view = v,
                bounds = child.nativeWidget.bounds,
                transform = childHandle.cssTransform,
                useAlignmentRectExpansion = child.usesNativeControlAlignmentExpansion()
            )
        }
        syncDocumentSubviews(ordered)
        return maxRight to contentBottom
    }

    private fun resolveEffectiveScrollInsets(): DoubleArray {
        val w = nativeWidget
        val autoTop = (w.cachedAutoGlassInsetTop.let { if (it.isNaN()) autoGlassTopPx.toDouble() else it.toDouble() }).coerceAtLeast(0.0)
        val autoLeft = (w.cachedAutoGlassInsetLeft.let { if (it.isNaN()) autoGlassLeftPx.toDouble() else it.toDouble() }).coerceAtLeast(0.0)
        val autoBottom = (w.cachedAutoGlassInsetBottom.let { if (it.isNaN()) autoGlassBottomPx.toDouble() else it.toDouble() }).coerceAtLeast(0.0)
        val autoRight = (w.cachedAutoGlassInsetRight.let { if (it.isNaN()) autoGlassRightPx.toDouble() else it.toDouble() }).coerceAtLeast(0.0)
        return doubleArrayOf(
            explicitScrollContentInsets.top.toDouble() + autoTop,
            explicitScrollContentInsets.left.toDouble() + autoLeft,
            explicitScrollContentInsets.bottom.toDouble() + autoBottom,
            explicitScrollContentInsets.right.toDouble() + autoRight
        )
    }

    internal fun syncAutoGlassInsets() {
        val sv = scrollView ?: return
        val eff = resolveEffectiveScrollInsets()
        val top = eff[0]
        val left = eff[1]
        val bottom = eff[2]
        val right = eff[3]
        val insetsChanged = top != lastAppliedInsetTop ||
            left != lastAppliedInsetLeft ||
            bottom != lastAppliedInsetBottom ||
            right != lastAppliedInsetRight
        if (!insetsChanged && top == 0.0 && left == 0.0 && bottom == 0.0 && right == 0.0) {
            return
        }
        if (insetsChanged) {
            lastAppliedInsetTop = top
            lastAppliedInsetLeft = left
            lastAppliedInsetBottom = bottom
            lastAppliedInsetRight = right
            sv.setAutomaticallyAdjustsContentInsets(false)
            val insets = NSEdgeInsetsMake(top, left, bottom, right)
            sv.setContentInsets(insets)
            sv.setScrollerInsets(insets)
        }
        val clip = sv.contentView()
        val (curX, curY) = clip.bounds.useContents { origin.x to origin.y }
        val targetX = when {
            left > 0.0 && abs(curX) < 0.5 && scrollX == 0 -> -left
            curX < -left - 0.5 -> -left
            else -> curX
        }
        val targetY = when {
            top > 0.0 && abs(curY) < 0.5 && scrollY == 0 -> -top
            curY < -top - 0.5 -> -top
            else -> curY
        }
        if (abs(targetX - curX) > 0.25 || abs(targetY - curY) > 0.25) {
            clip.scrollToPoint(NSMakePoint(targetX, targetY))
            sv.reflectScrolledClipView(clip)
        }
    }

    private fun applyScrollerAndDocumentState(
        sv: NSScrollView,
        contentW: Float,
        viewportHeight: Float,
        maxRight: Double,
        maxBottom: Double
    ): Pair<Boolean, Boolean> {
        syncAutoGlassInsets()
        val eff = resolveEffectiveScrollInsets()
        val effTop = eff[0]
        val effLeft = eff[1]
        val effBottom = eff[2]
        val effRight = eff[3]
        val allowVerticalScroll = overflowYState != OverflowBehavior.HIDDEN &&
            overflowYState != OverflowBehavior.VISIBLE &&
            overflowYState != OverflowBehavior.CLIP
        val allowHorizontalScroll = overflowXState != OverflowBehavior.HIDDEN &&
            overflowXState != OverflowBehavior.VISIBLE &&
            overflowXState != OverflowBehavior.CLIP

        val vertOverflow = (maxBottom + effTop + effBottom) > viewportHeight.toDouble() + 0.5
        val horzOverflow = (maxRight + effLeft + effRight) > contentW.toDouble() + 0.5
        val hasVertical = when (overflowYState) {
            OverflowBehavior.SCROLL -> true
            OverflowBehavior.HIDDEN, OverflowBehavior.CLIP, OverflowBehavior.VISIBLE -> false
            OverflowBehavior.AUTO -> vertOverflow
        }
        val hasHorizontal = when (overflowXState) {
            OverflowBehavior.SCROLL -> true
            OverflowBehavior.HIDDEN, OverflowBehavior.CLIP, OverflowBehavior.VISIBLE -> false
            OverflowBehavior.AUTO -> horzOverflow
        }

        val minDocW = (contentW.toDouble() - effLeft - effRight).coerceAtLeast(1.0)
        val minDocH = (viewportHeight.toDouble() - effTop - effBottom).coerceAtLeast(1.0)
        sv.setHasVerticalScroller(hasVertical)
        sv.setHasHorizontalScroller(hasHorizontal)
        documentView?.setFrame(
            NSMakeRect(
                0.0,
                0.0,
                if (allowHorizontalScroll) maxOf(maxRight, minDocW) else minDocW,
                if (allowVerticalScroll) maxOf(maxBottom, minDocH) else viewportHeight.toDouble().coerceAtLeast(1.0)
            )
        )
        sv.tile()
        return hasVertical to vertOverflow
    }

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        if (!MacosAppKitDispatch.isMainThread()) {
            val fallbackW = width.coerceAtLeast(1f)
            val pref = layoutController?.measureScrollableContentSize(fallbackW)
                ?: layoutController?.measurePreferredSize(fallbackW, null)
            val layoutH = maxOf(height, pref?.height?.toFloat() ?: height)
            layoutController?.layoutInBounds(fallbackW, layoutH)
            return
        }
        val sv = ensureScrollView()
        var contentW = resolveRealizedContentWidth(sv, width)
        var (maxRight, maxBottom) = layoutDocumentChildren(contentW, height)
        var (hasVertical, vertOverflow) = applyScrollerAndDocumentState(sv, contentW, height, maxRight, maxBottom)

        // If toggling scrollers changed the realized content width (e.g., legacy scroller mode),
        // re-layout once at the updated content width so horizontal overflow stays accurate.
        val postTileW = sv.contentSize.useContents { this.width }.toFloat()
        if (postTileW > 0f && abs(postTileW - contentW) > 0.5f && abs(sv.frame.useContents { size.width } - width.toDouble()) <= 1.0) {
            contentW = postTileW.coerceAtLeast(1f)
            val updated = layoutDocumentChildren(contentW, height)
            maxRight = updated.first
            maxBottom = updated.second
            val applied = applyScrollerAndDocumentState(sv, contentW, height, maxRight, maxBottom)
            hasVertical = applied.first
            vertOverflow = applied.second
        }

        sv.reflectScrolledClipView(sv.contentView())
        val activeVertOverflow = hasVertical && vertOverflow
        if (activeVertOverflow && !hadVerticalOverflow) {
            sv.flashScrollers()
        }
        hadVerticalOverflow = activeVertOverflow
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        return layoutController?.measurePreferredSize(maxWidth, maxHeight)
            ?: super.measureIntrinsicSize(maxWidth, maxHeight)
    }

    override fun onNativeOverflowPolicySynced(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE ||
            overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE
        ) {
            scrollTo(
                if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) 0 else scrollX,
                if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) 0 else scrollY
            )
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun onNativeSetScrollPosition(x: Int, y: Int, smooth: Boolean): Boolean {
        scrollTo(x, y)
        return true
    }

    override fun scrollTo(x: Int, y: Int) {
        val targetX = if (overflowXState == OverflowBehavior.CLIP || overflowXState == OverflowBehavior.VISIBLE) 0 else x
        val targetY = if (overflowYState == OverflowBehavior.CLIP || overflowYState == OverflowBehavior.VISIBLE) 0 else y
        super.scrollTo(targetX, targetY)
        val sv = scrollView
        val doc = documentView
        if (sv == null || doc == null) {
            setStoredScrollPosition(targetX.coerceAtLeast(0), targetY.coerceAtLeast(0), fireListener = true)
            return
        }
        val (dw, dh) = doc.frame.useContents { size.width to size.height }
        val clip = sv.contentView()
        val (cw, ch) = clip.bounds.useContents { size.width to size.height }
        val eff = resolveEffectiveScrollInsets()
        val effTop = eff[0]
        val effLeft = eff[1]
        val effBottom = eff[2]
        val effRight = eff[3]
        val minX = -effLeft
        val minY = -effTop
        val maxX = (dw - cw + effRight).coerceAtLeast(minX)
        val maxY = (dh - ch + effBottom).coerceAtLeast(minY)
        val clampedX = targetX.toDouble().coerceIn(minX, maxX)
        val clampedY = targetY.toDouble().coerceIn(minY, maxY)
        clip.scrollToPoint(NSMakePoint(clampedX, clampedY))
        sv.reflectScrolledClipView(clip)
        setStoredScrollPosition(clampedX.roundToInt(), clampedY.roundToInt(), fireListener = true)
    }

    override fun scrollToBottom() {
        super.scrollToBottom()
        val sv = scrollView ?: return
        val doc = documentView ?: return
        val dh = doc.frame.useContents { size.height }
        val clip = sv.contentView()
        val ch = clip.bounds.useContents { size.height }
        val eff = resolveEffectiveScrollInsets()
        val targetY = (dh - ch + eff[2]).coerceAtLeast(-eff[0])
        clip.scrollToPoint(NSMakePoint(scrollX.toDouble().coerceAtLeast(-eff[1]), targetY))
        sv.reflectScrolledClipView(clip)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) onNativeBoundsChanged(nativeWidget.bounds)
            }
            return
        }
        val sv = ensureScrollView()
        syncAutoGlassInsets()
        val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
        val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
        MacosAppKitDispatch.applyFrameAndTransform(sv, framed, nativeWidget.cssTransform, useAlignmentRectExpansion = false, knownHandle = nativeWidget)
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        scrollView?.setHidden(!visible)
        nativeWidget.requestRetainedRelayout()
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        scrollView?.setAlphaValue(opacity.coerceIn(0f, 1f).toDouble())
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        scrollView?.setToolTip(tooltip)
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        scrollView?.let { v -> v.window?.invalidateCursorRectsForView(v) }
    }

    override fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.cssTransform = transform
        val sv = scrollView ?: return
        val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
        val rect = nativeWidget.bounds
        val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
        MacosAppKitDispatch.applyFrameAndTransform(sv, framed, transform, useAlignmentRectExpansion = false, knownHandle = nativeWidget)
    }

    override fun dispose() {
        val obs = boundsObserver
        val sv = scrollView
        boundsObserver = null
        scrollView = null
        documentView = null
        lastAppliedInsetTop = -1.0
        MacosAppKitDispatch.onMainOrDefer {
            obs?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
            sv?.removeFromSuperview()
        }
        super.dispose()
    }
}
