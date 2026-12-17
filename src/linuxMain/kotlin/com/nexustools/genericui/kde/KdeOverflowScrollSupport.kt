@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.Rect
import kotlinx.cinterop.COpaquePointer
import kotlin.math.max

/**
 * Shared KDE Qt 6 container overflow & scrolling helper managing lazy inner `QScrollArea`
 * wrapping for `OverflowBehavior.AUTO` / `SCROLL` (mapping to `Qt::ScrollBarAsNeeded` /
 * `AlwaysOn` / `AlwaysOff`), `QAbstractSlider::valueChanged(int)` scroll sync, programmatic
 * `HIDDEN` viewport offset, and `CLIP` / `VISIBLE` scroll rejection.
 */
class KdeOverflowScrollSupport(
    private val owner: DesktopBaseContainerNativeImpl<KdeWidgetHandle>
) {
    private var overflowX: OverflowBehavior = OverflowBehavior.HIDDEN
    private var overflowY: OverflowBehavior = OverflowBehavior.HIDDEN
    private var viewportW: Int = 0
    private var viewportH: Int = 0
    private var contentW: Int = 0
    private var contentH: Int = 0
    private var scrollX: Int = 0
    private var scrollY: Int = 0

    private var scrollAreaPtr: COpaquePointer? = null
    private var viewportContentHandle: KdeWidgetHandle? = null
    private var suppressSignal: Boolean = false

    fun usesScrollArea(): Boolean =
        overflowX == OverflowBehavior.AUTO ||
            overflowX == OverflowBehavior.SCROLL ||
            overflowY == OverflowBehavior.AUTO ||
            overflowY == OverflowBehavior.SCROLL

    fun currentChildParentHandle(): KdeWidgetHandle =
        viewportContentHandle ?: owner.nativeWidget

    fun currentChildOffsetX(): Int = if (usesScrollArea()) 0 else scrollX

    fun currentChildOffsetY(): Int = if (usesScrollArea()) 0 else scrollY

    fun syncOverflowPolicy(nextX: OverflowBehavior, nextY: OverflowBehavior) {
        overflowX = nextX
        overflowY = nextY
        if (nextX == OverflowBehavior.CLIP || nextX == OverflowBehavior.VISIBLE) scrollX = 0
        if (nextY == OverflowBehavior.CLIP || nextY == OverflowBehavior.VISIBLE) scrollY = 0
        owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
        syncNativeContainers()
    }

    fun updateOverflowMetrics(viewW: Int, viewH: Int, nextContentW: Int, nextContentH: Int) {
        viewportW = viewW.coerceAtLeast(0)
        viewportH = viewH.coerceAtLeast(0)
        contentW = max(viewportW, nextContentW.coerceAtLeast(0))
        contentH = max(viewportH, nextContentH.coerceAtLeast(0))

        val maxX = max(0, contentW - viewportW)
        val maxY = max(0, contentH - viewportH)
        val nextX = if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) 0 else scrollX.coerceIn(0, maxX)
        val nextY = if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) 0 else scrollY.coerceIn(0, maxY)
        if (nextX != scrollX || nextY != scrollY) {
            scrollX = nextX
            scrollY = nextY
            owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
        }
        syncNativeContainers()
        if (!usesScrollArea()) {
            applyHiddenScrollOffsetsToChildren()
        }
    }

    fun setScrollPosition(x: Int, y: Int): Boolean {
        val maxX = max(0, contentW - viewportW)
        val maxY = max(0, contentH - viewportH)
        val targetX = if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) 0 else x.coerceIn(0, maxX)
        val targetY = if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) 0 else y.coerceIn(0, maxY)
        val changed = targetX != scrollX || targetY != scrollY
        scrollX = targetX
        scrollY = targetY
        if (changed) {
            owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
        }
        val sa = scrollAreaPtr
        if (sa != null && !owner.nativeWidget.kdeDestroyed && KdeVTableBridge.isPeerAlive(sa)) {
            suppressSignal = true
            try {
                KdeDynamicBindings.setScrollAreaOffsets(sa, scrollX, scrollY)
            } finally {
                suppressSignal = false
            }
        } else if (changed) {
            applyHiddenScrollOffsetsToChildren()
        }
        return true
    }

    fun applyChildFrameOffset(bounds: Rect): Rect =
        if (!usesScrollArea() && (scrollX != 0 || scrollY != 0)) {
            Rect(bounds.x - scrollX, bounds.y - scrollY, bounds.width, bounds.height)
        } else {
            bounds
        }

    fun applyHiddenScrollOffsetsToChildren() {
        if (usesScrollArea()) return
        for (child in owner.getLogicalChildren()) {
            val base = child as? DesktopBaseNativeImpl<*> ?: continue
            val ch = base.nativeWidget as? KdeWidgetHandle ?: continue
            val shifted = applyChildFrameOffset(base.getBounds())
            ch.applyBoundsToNative(shifted)
        }
    }

    fun syncResize(widthPx: Int, heightPx: Int) {
        val sa = scrollAreaPtr ?: return
        if (owner.nativeWidget.kdeDestroyed || !KdeVTableBridge.isPeerAlive(sa)) return
        KdeDynamicBindings.setWidgetGeometry(sa, 0, 0, widthPx.coerceAtLeast(0), heightPx.coerceAtLeast(0))
        viewportContentHandle?.let { vp ->
            val cw = max(widthPx.coerceAtLeast(1), contentW)
            val ch = max(heightPx.coerceAtLeast(1), contentH)
            vp.applyBoundsToNative(Rect(0, 0, cw, ch))
            vp.qWidgetPtr?.let { KdeDynamicBindings.resizeWidget(it, cw, ch) }
        }
    }

    fun dispose() {
        val sa = scrollAreaPtr
        scrollAreaPtr = null
        viewportContentHandle = null
        if (sa != null && KdeVTableBridge.isPeerAlive(sa)) {
            KdeVTableBridge.destroyObject(sa)
        }
    }

    private fun syncNativeContainers() {
        val hostPtr = owner.nativeWidget.qWidgetPtr ?: return
        if (owner.nativeWidget.kdeDestroyed || !KdeVTableBridge.isPeerAlive(hostPtr)) return

        if (usesScrollArea()) {
            val sa = ensureScrollArea(hostPtr) ?: return
            val vw = (viewportW.takeIf { it > 0 } ?: owner.nativeWidget.bounds.width).coerceAtLeast(0)
            val vh = (viewportH.takeIf { it > 0 } ?: owner.nativeWidget.bounds.height).coerceAtLeast(0)
            KdeDynamicBindings.setWidgetGeometry(sa, 0, 0, vw, vh)
            KdeDynamicBindings.scrollAreaSetScrollBarPolicies(sa, mapQtPolicy(overflowX), mapQtPolicy(overflowY))
            viewportContentHandle?.let { vp ->
                val cw = max(vw.coerceAtLeast(1), contentW)
                val ch = max(vh.coerceAtLeast(1), contentH)
                vp.applyBoundsToNative(Rect(0, 0, cw, ch))
                vp.qWidgetPtr?.let { KdeDynamicBindings.resizeWidget(it, cw, ch) }
            }
            suppressSignal = true
            try {
                KdeDynamicBindings.setScrollAreaOffsets(sa, scrollX, scrollY)
            } finally {
                suppressSignal = false
            }
        } else {
            teardownScrollArea()
        }
    }

    private fun ensureScrollArea(hostPtr: COpaquePointer): COpaquePointer? {
        scrollAreaPtr?.let { return it }
        val sa = KdeDynamicBindings.createQScrollArea(hostPtr)
        KdeVTableBridge.attachWidgetHooks(sa, KdeVTableBridge.HOOK_LIFECYCLE) {
            addOnNativeDestroyed {
                if (scrollAreaPtr === sa) {
                    scrollAreaPtr = null
                    viewportContentHandle = null
                }
            }
        }
        val contentPtr = KdeDynamicBindings.createQWidget(null, 0)
        val vpHandle = KdeWidgetHandle("QWidget_ScrollViewportContent", contentPtr)
        KdeVTableBridge.attachWidgetHooks(contentPtr, KdeVTableBridge.HOOK_LIFECYCLE) {
            addOnNativeDestroyed {
                if (vpHandle.qWidgetPtr === contentPtr) {
                    vpHandle.qWidgetPtr = null
                    vpHandle.desiredParentPtr = null
                    vpHandle.kdeDestroyed = true
                }
            }
        }
        KdeDynamicBindings.configureScrollArea(sa, contentPtr, mapQtPolicy(overflowX), mapQtPolicy(overflowY))
        KdeDynamicBindings.setWidgetVisible(contentPtr, true)
        KdeDynamicBindings.setWidgetVisible(sa, true)

        scrollAreaPtr = sa
        viewportContentHandle = vpHandle

        for (child in owner.getLogicalChildren()) {
            (child.nativeWidget as? KdeWidgetHandle)?.syncChildParentAndVisibility(vpHandle)
        }

        KdeDynamicBindings.scrollAreaHBar(sa)?.let { hBar ->
            KdeVTableBridge.connectSignal(hBar, "valueChanged(int)") { args ->
                if (suppressSignal) return@connectSignal
                val nextX = KdeVTableBridge.readSignalArgInt(args, 1)
                    ?: KdeDynamicBindings.getSliderValue(hBar)
                val clampedX = if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) 0 else nextX.coerceAtLeast(0)
                scrollX = clampedX
                owner.setStoredScrollPosition(clampedX, scrollY, fireListener = true)
            }
        }
        KdeDynamicBindings.scrollAreaVBar(sa)?.let { vBar ->
            KdeVTableBridge.connectSignal(vBar, "valueChanged(int)") { args ->
                if (suppressSignal) return@connectSignal
                val nextY = KdeVTableBridge.readSignalArgInt(args, 1)
                    ?: KdeDynamicBindings.getSliderValue(vBar)
                val clampedY = if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) 0 else nextY.coerceAtLeast(0)
                scrollY = clampedY
                owner.setStoredScrollPosition(scrollX, clampedY, fireListener = true)
            }
        }
        return sa
    }

    private fun teardownScrollArea() {
        val sa = scrollAreaPtr ?: return
        scrollAreaPtr = null
        viewportContentHandle = null
        for (child in owner.getLogicalChildren()) {
            (child.nativeWidget as? KdeWidgetHandle)?.syncChildParentAndVisibility(owner.nativeWidget)
        }
        if (KdeVTableBridge.isPeerAlive(sa)) {
            KdeVTableBridge.destroyObject(sa)
        }
    }

    private fun mapQtPolicy(policy: OverflowBehavior): Int = when (policy) {
        OverflowBehavior.SCROLL -> KdeDynamicBindings.SCROLLBAR_ALWAYS_ON
        OverflowBehavior.AUTO -> KdeDynamicBindings.SCROLLBAR_AS_NEEDED
        OverflowBehavior.HIDDEN, OverflowBehavior.CLIP, OverflowBehavior.VISIBLE -> KdeDynamicBindings.SCROLLBAR_ALWAYS_OFF
    }
}
