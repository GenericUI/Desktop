@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos.impl

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.lazy.DesktopLazyGridNativeImpl
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.MacosAppKitDispatch
import com.nexustools.genericui.macos.MacosNativeWindowHost
import com.nexustools.genericui.macos.MacosViewHandle
import com.nexustools.genericui.macos.usesNativeControlAlignmentExpansion
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssTransform
import kotlinx.cinterop.useContents
import platform.AppKit.NSScrollView
import platform.AppKit.NSView
import platform.AppKit.NSViewBoundsDidChangeNotification
import platform.Foundation.NSEdgeInsetsMake
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSNotificationCenter
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * macOS AppKit virtualized [NSScrollView] implementation of [DesktopLazyGridNativeImpl].
 */
internal class MacosLazyGridNativeImpl(
    nativeWidget: MacosViewHandle
) : DesktopLazyGridNativeImpl<MacosViewHandle>(nativeWidget) {

    var minColumnWidthPx: Int = 0
        private set
    private var scrollView: NSScrollView? = null
    private var documentView: MacosScrollDocumentView? = null
    private var boundsObserver: MacosClipBoundsObserver? = null
    private var isLayingOutGridCells: Boolean = false
    private var explicitScrollContentInsets: EdgeInsets = EdgeInsets.ZERO
    private var autoGlassTopPx: Float = 0f
    private var autoGlassBottomPx: Float = 0f
    private var autoGlassLeftPx: Float = 0f
    private var autoGlassRightPx: Float = 0f
    private var lastAppliedInsetTop: Double = -1.0
    private var lastAppliedInsetLeft: Double = -1.0
    private var lastAppliedInsetBottom: Double = -1.0
    private var lastAppliedInsetRight: Double = -1.0

    init {
        nativeWidget.onViewportRedisplayRequested = {
            MacosNativeWindowHost.requestViewportRedisplay(scrollView)
        }
        nativeWidget.viewMaterializer = { ensureScrollView() }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureScrollView()
        }
    }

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

    private fun ensureScrollView(): NSScrollView {
        scrollView?.let { return it }
        val sv = NSScrollView(frame = NSMakeRect(0.0, 0.0, 360.0, 360.0)).apply {
            setAutomaticallyAdjustsContentInsets(false)
            setHasVerticalScroller(true)
            setHasHorizontalScroller(false)
            setDrawsBackground(false)
            setAutohidesScrollers(true)
        }
        val doc = MacosScrollDocumentView(NSMakeRect(0.0, 0.0, 360.0, 360.0))
        sv.setDocumentView(doc)
        val clipView = sv.contentView()
        clipView.setPostsBoundsChangedNotifications(true)
        val obs = MacosClipBoundsObserver {
            if (isLayingOutGridCells) return@MacosClipBoundsObserver
            val eff = resolveEffectiveScrollInsets()
            val (oy, ch) = clipView.bounds.useContents { origin.y to size.height }
            viewportEngine.scrollOffsetPx = (oy + eff[0]).toFloat().coerceAtLeast(0f)
            viewportEngine.viewportExtentPx = (ch - eff[0] - eff[2]).toFloat().coerceAtLeast(1f)
            rematerializeVisibleWindow()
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

    override fun rematerializeVisibleWindow() {
        super.rematerializeVisibleWindow()
        if (MacosAppKitDispatch.isMainThread()) {
            ensureScrollView()
            layoutGridCells()
        } else {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) {
                    ensureScrollView()
                    layoutGridCells()
                }
            }
        }
    }

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        val newExtent = height.coerceAtLeast(1f)
        if (kotlin.math.abs(newExtent - viewportEngine.viewportExtentPx) > 0.5f ||
            (viewportEngine.totalItemCount > 0 && materializedItems.isEmpty())
        ) {
            viewportEngine.viewportExtentPx = newExtent
            rematerializeVisibleWindow()
        }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureScrollView()
            layoutGridCells(width, height)
        }
    }

    override fun setMinColumnWidthPx(minWidthPx: Int) {
        minColumnWidthPx = minWidthPx.coerceAtLeast(0)
        super.setMinColumnWidthPx(minWidthPx)
        nativeWidget.attributes["minColumnWidthPx"] = minColumnWidthPx
        if (MacosAppKitDispatch.isMainThread()) {
            layoutGridCells()
        }
    }

    fun getMinColumnWidthPx(): Int = minColumnWidthPx

    fun resolveEffectiveColumns(availableWidthPx: Int): Int =
        if (minColumnWidthPx > 0 && availableWidthPx > 0) {
            kotlin.math.max(1, availableWidthPx / minColumnWidthPx)
        } else {
            getColumnCount()
        }

    private fun layoutGridCells(
        viewW: Float = nativeWidget.bounds.width.coerceAtLeast(1).toFloat(),
        viewH: Float = nativeWidget.bounds.height.coerceAtLeast(1).toFloat()
    ) {
        val doc = documentView ?: return
        isLayingOutGridCells = true
        try {
            val cols = resolveEffectiveColumns(viewW.roundToInt()).coerceAtLeast(1)
            viewportEngine.columns = cols
            val cellW = (viewW / cols.toFloat()).roundToInt().coerceAtLeast(24)
            val cellH = viewportEngine.estimatedItemExtentPx.roundToInt().coerceAtLeast(28)
            val orderedPairs = materializedItems.entries.map { it.key to it.value }.sortedBy { it.first }
            val mounted = ArrayList<NSView>(orderedPairs.size)

            for ((idx, itemImpl) in orderedPairs) {
                val base = itemImpl as? DesktopBaseNativeImpl<*> ?: continue
                val row = idx / cols
                val col = idx % cols
                val cx = col * cellW
                val cy = row * cellH
                val childHandle = base.nativeWidget as? MacosViewHandle
                val v = childHandle?.ensureNsViewOnMain()
                base.setBounds(Rect(cx, cy, cellW, cellH))
                if (base is DesktopBaseContainerNativeImpl<*>) {
                    base.layoutChildrenInBounds(cellW.toFloat(), cellH.toFloat())
                }
                if (v != null) {
                    mounted.add(v)
                    MacosAppKitDispatch.applyFrameAndTransform(
                        view = v,
                        bounds = Rect(cx, cy, cellW, cellH),
                        transform = childHandle.cssTransform,
                        useAlignmentRectExpansion = base.usesNativeControlAlignmentExpansion()
                    )
                }
            }
            val eff = resolveEffectiveScrollInsets()
            val minDocW = (viewW.toDouble() - eff[1] - eff[3]).coerceAtLeast(1.0)
            val minDocH = (viewH.toDouble() - eff[0] - eff[2]).coerceAtLeast(1.0)
            val totalH = maxOf(minDocH, (getTotalRowCount() * cellH).toDouble())
            doc.setFrame(NSMakeRect(0.0, 0.0, minDocW, totalH))
            syncAutoGlassInsets()
            MacosAppKitDispatch.syncChildViewHierarchy(doc, mounted, assignSequentialZPositions = false)
            scrollView?.let { sv ->
                sv.tile()
                sv.reflectScrolledClipView(sv.contentView())
            }
        } finally {
            isLayingOutGridCells = false
        }
    }

    override fun scrollToIndex(index: Int) {
        super.scrollToIndex(index)
        val sv = scrollView ?: return
        val eff = resolveEffectiveScrollInsets()
        val minY = -eff[0]
        val targetY = (viewportEngine.scrollOffsetPx.toDouble() - eff[0]).coerceAtLeast(minY)
        val clip = sv.contentView()
        clip.scrollToPoint(NSMakePoint(0.0, targetY))
        sv.reflectScrolledClipView(clip)
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size =
        Size((maxWidth?.toInt() ?: 360).coerceAtLeast(160), (maxHeight?.toInt() ?: 360).coerceAtLeast(120))

    override fun onNativeBoundsChanged(rect: Rect) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) onNativeBoundsChanged(nativeWidget.bounds)
            }
            return
        }
        val sv = ensureScrollView()
        val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
        val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
        MacosAppKitDispatch.applyFrameAndTransform(sv, framed, nativeWidget.cssTransform, useAlignmentRectExpansion = false, knownHandle = nativeWidget)
        val newExtent = rect.height.coerceAtLeast(1).toFloat()
        if (kotlin.math.abs(newExtent - viewportEngine.viewportExtentPx) > 0.5f ||
            (viewportEngine.totalItemCount > 0 && materializedItems.isEmpty())
        ) {
            viewportEngine.viewportExtentPx = newExtent
            rematerializeVisibleWindow()
        }
        layoutGridCells(rect.width.toFloat(), rect.height.toFloat())
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        scrollView?.setHidden(!visible)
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
        val atLogicalTop = viewportEngine.scrollOffsetPx <= 0.5f
        val targetY = when {
            top > 0.0 && abs(curY) < 0.5 && atLogicalTop -> -top
            curY < -top - 0.5 -> -top
            else -> curY
        }
        if (abs(targetY - curY) > 0.25) {
            val prevLayingOut = isLayingOutGridCells
            isLayingOutGridCells = true
            try {
                clip.scrollToPoint(NSMakePoint(curX, targetY))
                sv.reflectScrolledClipView(clip)
            } finally {
                isLayingOutGridCells = prevLayingOut
            }
        }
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
