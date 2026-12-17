package com.nexustools.genericui.desktop.core

import com.nexustools.genericui.core.AbstractContainerNativeImpl
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.transition.ContainerAnimationFrameState
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.math.max

/**
 * Shared desktop base implementation of [AbstractContainerNativeImpl] managing native child widget
 * attachment, insertion, removal, clearing, HTML-like overflow/scroll state, and retained layout
 * controller delegation.
 */
open class DesktopBaseContainerNativeImpl<out W : DesktopNativeWidget>(
    nativeWidget: W,
    componentClassPrefix: String = ""
) : DesktopBaseNativeImpl<W>(nativeWidget, componentClassPrefix), AbstractContainerNativeImpl<W> {

    @kotlin.concurrent.Volatile
    protected var childImpls: List<NativeImpl<*>> = emptyList()
        private set
    private val childImplsLock = KNodePlatformLock()
    protected var layoutController: DesktopContainerLayoutController? = null

    protected var overflowXState: OverflowBehavior = OverflowBehavior.HIDDEN
        private set
    protected var overflowYState: OverflowBehavior = OverflowBehavior.HIDDEN
        private set
    private var overflowPolicyInitialized: Boolean = false
    private var overflowMetricsInitialized: Boolean = false
    protected var overflowViewportWidth: Int = 0
        private set
    protected var overflowViewportHeight: Int = 0
        private set
    protected var overflowScrollX: Int = 0
        private set
    protected var overflowScrollY: Int = 0
        private set
    protected var overflowScrollWidth: Int = 0
        private set
    protected var overflowScrollHeight: Int = 0
        private set
    protected var onScrollListenerState: ((scrollX: Int, scrollY: Int) -> Unit)? = null
        private set

    private inline fun <T> withChildImplsLock(block: () -> T): T =
        childImplsLock.withLock(block)

    protected open fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {}

    protected open fun onChildRemovedNative(childImpl: NativeImpl<*>) {}

    protected open fun onChildrenClearedNative() {}

    protected open fun onChildrenClearedNative(clearedChildren: List<NativeImpl<*>>) {
        onChildrenClearedNative()
    }

    internal fun rawChildImplsSnapshot(): List<NativeImpl<*>> = childImpls

    internal fun hasLayoutController(): Boolean = layoutController != null

    fun getLogicalChildren(): List<NativeImpl<*>> =
        layoutController?.getLogicalChildren() ?: childImpls

    open fun onChildZIndexInvalidated() {
        layoutController?.invalidateZOrder()
    }

    open fun layoutChildrenInBounds(width: Float, height: Float) {
        layoutController?.layoutInBounds(width, height)
    }

    internal fun measureHeightAndLayoutForWidth(width: Int, minHeight: Int): Int {
        val ctrl = layoutController
        if (ctrl != null) {
            return ctrl.measureHeightAndLayoutForWidth(width, minHeight)
        }
        val h = measureIntrinsicSize(width.toFloat(), null).height.coerceAtLeast(minHeight)
        layoutChildrenInBounds(width.toFloat(), h.toFloat())
        return h
    }

    internal fun canRelayoutAbsoluteDescendantsOnly(): Boolean =
        layoutController?.canRelayoutAbsoluteDescendantsOnly() == true

    internal fun currentFullLayoutEpoch(): Long =
        layoutController?.currentFullLayoutEpoch() ?: 0L

    protected open fun defaultOverflowBehavior(): OverflowBehavior = OverflowBehavior.HIDDEN

    private fun coercePairedOverflowAxis(axis: OverflowBehavior, other: OverflowBehavior): OverflowBehavior {
        if (axis != OverflowBehavior.VISIBLE) return axis
        return when (other) {
            OverflowBehavior.CLIP -> OverflowBehavior.CLIP
            OverflowBehavior.AUTO, OverflowBehavior.SCROLL, OverflowBehavior.HIDDEN -> OverflowBehavior.AUTO
            OverflowBehavior.VISIBLE -> OverflowBehavior.VISIBLE
        }
    }

    private fun overflowAttrName(behavior: OverflowBehavior): String = when (behavior) {
        OverflowBehavior.VISIBLE -> "visible"
        OverflowBehavior.HIDDEN -> "hidden"
        OverflowBehavior.CLIP -> "clip"
        OverflowBehavior.SCROLL -> "scroll"
        OverflowBehavior.AUTO -> "auto"
    }

    private fun syncOverflowPolicyFromStyles() {
        val defaultOv = defaultOverflowBehavior()
        val comp = lastComponentStyle
        val compX = comp?.overflowX ?: comp?.overflow
        val compY = comp?.overflowY ?: comp?.overflow
        val bootOv = lastBootstrap?.overflow ?: getStyleSnapshot().overflow
        val sheet = lastComputedStyle
        val sheetX = sheet?.overflowX ?: sheet?.overflow
        val sheetY = sheet?.overflowY ?: sheet?.overflow
        val rawX = compX ?: bootOv ?: sheetX ?: defaultOv
        val rawY = compY ?: bootOv ?: sheetY ?: defaultOv
        syncOverflowPolicy(
            coercePairedOverflowAxis(rawX, rawY),
            coercePairedOverflowAxis(rawY, rawX)
        )
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super<DesktopBaseNativeImpl>.applyComponentStyle(style)
        syncOverflowPolicyFromStyles()
    }

    override fun applyComponentBootstrap(bootstrap: ComponentBootstrap) {
        super<DesktopBaseNativeImpl>.applyComponentBootstrap(bootstrap)
        syncOverflowPolicyFromStyles()
    }

    override fun applyComputedStyle(style: ComputedStyle) {
        super.applyComputedStyle(style)
        syncOverflowPolicyFromStyles()
    }

    protected open fun onNativeOverflowPolicySynced(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {}

    protected open fun onNativeSetScrollPosition(x: Int, y: Int, smooth: Boolean): Boolean = false

    protected open fun onNativeLayoutOverflowMetricsUpdated(
        viewportWidth: Int,
        viewportHeight: Int,
        contentWidth: Int,
        contentHeight: Int
    ) {}

    override fun syncOverflowPolicy(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        if (overflowPolicyInitialized && overflowXState == overflowX && overflowYState == overflowY) {
            return
        }
        overflowPolicyInitialized = true
        overflowXState = overflowX
        overflowYState = overflowY
        nativeWidget.attributes["overflowX"] = overflowAttrName(overflowX)
        nativeWidget.attributes["overflowY"] = overflowAttrName(overflowY)
        var nextX = overflowScrollX
        var nextY = overflowScrollY
        if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) nextX = 0
        if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) nextY = 0
        if (nextX != overflowScrollX || nextY != overflowScrollY) {
            setStoredScrollPosition(nextX, nextY, fireListener = true)
        }
        onNativeOverflowPolicySynced(overflowX, overflowY)
    }

    override fun setScrollPosition(x: Int, y: Int, smooth: Boolean) {
        if (onNativeSetScrollPosition(x, y, smooth)) return
        val maxX = max(0, overflowScrollWidth - overflowViewportWidth)
        val maxY = max(0, overflowScrollHeight - overflowViewportHeight)
        val nextX = if (overflowXState == OverflowBehavior.CLIP || overflowXState == OverflowBehavior.VISIBLE) {
            0
        } else {
            x.coerceIn(0, maxX)
        }
        val nextY = if (overflowYState == OverflowBehavior.CLIP || overflowYState == OverflowBehavior.VISIBLE) {
            0
        } else {
            y.coerceIn(0, maxY)
        }
        setStoredScrollPosition(nextX, nextY, fireListener = true)
    }

    override fun getScrollX(): Int = overflowScrollX

    override fun getScrollY(): Int = overflowScrollY

    override fun getScrollWidth(): Int = max(overflowViewportWidth, overflowScrollWidth)

    override fun getScrollHeight(): Int = max(overflowViewportHeight, overflowScrollHeight)

    override fun setOnScroll(listener: ((scrollX: Int, scrollY: Int) -> Unit)?) {
        onScrollListenerState = listener
    }

    fun updateOverflowLayoutMetrics(
        viewportWidth: Int,
        viewportHeight: Int,
        contentWidth: Int,
        contentHeight: Int
    ) {
        val safeVw = viewportWidth.coerceAtLeast(0)
        val safeVh = viewportHeight.coerceAtLeast(0)
        val safeCw = max(safeVw, contentWidth.coerceAtLeast(0))
        val safeCh = max(safeVh, contentHeight.coerceAtLeast(0))
        if (overflowMetricsInitialized &&
            overflowViewportWidth == safeVw &&
            overflowViewportHeight == safeVh &&
            overflowScrollWidth == safeCw &&
            overflowScrollHeight == safeCh
        ) {
            return
        }
        val firstInit = !overflowMetricsInitialized
        val scrollWChanged = firstInit || overflowScrollWidth != safeCw
        val scrollHChanged = firstInit || overflowScrollHeight != safeCh
        overflowMetricsInitialized = true
        overflowViewportWidth = safeVw
        overflowViewportHeight = safeVh
        overflowScrollWidth = safeCw
        overflowScrollHeight = safeCh
        if (scrollWChanged) {
            nativeWidget.attributes["scrollWidth"] = safeCw
        }
        if (scrollHChanged) {
            nativeWidget.attributes["scrollHeight"] = safeCh
        }

        val maxX = max(0, safeCw - safeVw)
        val maxY = max(0, safeCh - safeVh)
        val clampedX = if (overflowXState == OverflowBehavior.CLIP || overflowXState == OverflowBehavior.VISIBLE) {
            0
        } else {
            overflowScrollX.coerceIn(0, maxX)
        }
        val clampedY = if (overflowYState == OverflowBehavior.CLIP || overflowYState == OverflowBehavior.VISIBLE) {
            0
        } else {
            overflowScrollY.coerceIn(0, maxY)
        }
        if (clampedX != overflowScrollX || clampedY != overflowScrollY) {
            setStoredScrollPosition(clampedX, clampedY, fireListener = true)
        }
        onNativeLayoutOverflowMetricsUpdated(safeVw, safeVh, safeCw, safeCh)
    }

    internal fun setStoredScrollPosition(x: Int, y: Int, fireListener: Boolean) {
        val clampedX = x.coerceAtLeast(0)
        val clampedY = y.coerceAtLeast(0)
        val changed = clampedX != overflowScrollX || clampedY != overflowScrollY
        overflowScrollX = clampedX
        overflowScrollY = clampedY
        nativeWidget.attributes["scrollX"] = clampedX
        nativeWidget.attributes["scrollY"] = clampedY
        if (changed && fireListener) {
            onScrollListenerState?.invoke(clampedX, clampedY)
        }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        layoutController?.let { controller ->
            return controller.measurePreferredSize(maxWidth, maxHeight)
        }
        return super.measureIntrinsicSize(maxWidth, maxHeight)
    }

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {
        val insertIndex = withChildImplsLock {
            val current = childImpls
            val next = ArrayList<NativeImpl<*>>(current.size + 1)
            for (item in current) {
                if (item !== childImpl) {
                    next.add(item)
                }
            }
            val targetIdx = if (index < 0 || index >= next.size) next.size else index
            next.add(targetIdx, childImpl)
            childImpls = next
            targetIdx
        }
        val childWidget = childImpl.nativeWidget
        if (childWidget is DesktopNativeWidget) {
            nativeWidget.addChildWidget(childWidget, insertIndex)
            if (childImpl is DesktopBaseNativeImpl<*>) {
                childImpl.notifyAttachedToParentContainer()
            }
            if (childWidget.effectiveZIndex() != 0) {
                layoutController?.invalidateZOrder()
            }
        }
        layoutController?.addLogicalChild(childImpl, insertIndex)
        onChildAddedNative(childImpl, insertIndex)
    }

    override fun removeChildNative(childImpl: NativeImpl<*>) {
        withChildImplsLock {
            val current = childImpls
            if (current.any { it === childImpl }) {
                val next = ArrayList<NativeImpl<*>>(current.size)
                for (item in current) {
                    if (item !== childImpl) {
                        next.add(item)
                    }
                }
                childImpls = next
            }
        }
        val childWidget = childImpl.nativeWidget
        if (childWidget is DesktopNativeWidget) {
            nativeWidget.removeChildWidget(childWidget)
        }
        layoutController?.removeLogicalChild(childImpl)
        onChildRemovedNative(childImpl)
    }

    override fun clearChildrenNative() {
        val cleared = withChildImplsLock {
            val prev = childImpls.toList()
            childImpls = emptyList()
            prev
        }
        nativeWidget.clearChildWidgets()
        layoutController?.clearLogicalChildren()
        onChildrenClearedNative(cleared)
    }

    override fun enableHardwareLayerCache(enabled: Boolean) {
        nativeWidget.attributes["hardwareLayerCached"] = enabled
    }

    override fun presentAnimatedBuffer(buffer: ImageBuffer, frameState: ContainerAnimationFrameState) {
        nativeWidget.attributes["animatedBuffer"] = buffer
        nativeWidget.attributes["animatedFrameState"] = frameState
        applyResolvedOpacity(frameState.opacity, notifyTree = false)
    }

    override fun releaseAnimatedBuffer() {
        nativeWidget.attributes.remove("animatedBuffer")
        nativeWidget.attributes.remove("animatedFrameState")
    }
}
