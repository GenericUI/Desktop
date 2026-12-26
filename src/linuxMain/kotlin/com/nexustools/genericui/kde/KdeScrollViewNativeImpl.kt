@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopScrollViewNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssTransform
import kotlinx.cinterop.COpaquePointer
import kotlin.math.roundToInt

/**
 * Retained KDE scroll viewport backed by Qt 6 **`QScrollArea`**, hosting child `QWidget`s inside
 * its internal viewport content widget and syncing scroll offsets and scrollbar ranges cleanly.
 */
internal open class KdeScrollViewNativeImpl(
    nativeWidget: KdeWidgetHandle = KdeWidgetHandle("QScrollArea")
) : DesktopScrollViewNativeImpl<KdeWidgetHandle>(nativeWidget) {

    private var viewportContentHandle: KdeWidgetHandle? = null
    private var suppressScrollSignal = false

    init {
        KdeDynamicBindings.ensureQApplication()
        val saPtr = KdeDynamicBindings.createQScrollArea(null)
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
        viewportContentHandle = vpHandle
        KdeDynamicBindings.configureScrollArea(saPtr, contentPtr)
        KdeDynamicBindings.setWidgetVisible(contentPtr, true)

        nativeWidget.attachToQWidget(saPtr, "QScrollArea", customPainted = false)
        KdePainterSupport.attachStandardInputHooks(saPtr, this, KdeVTableBridge.HOOK_RESIZE, dispatchLeftClickOnRelease = false)
        syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.AUTO)

        KdeDynamicBindings.scrollAreaHBar(saPtr)?.let { hBar ->
            KdeVTableBridge.connectSignal(hBar, "valueChanged(int)") { args ->
                if (suppressScrollSignal) return@connectSignal
                val nx = KdeVTableBridge.readSignalArgInt(args, 1) ?: KdeDynamicBindings.getSliderValue(hBar)
                val clampedX = if (overflowXState == OverflowBehavior.CLIP || overflowXState == OverflowBehavior.VISIBLE) 0 else nx.coerceAtLeast(0)
                updateScrollPositionFromHost(clampedX, scrollY)
                setStoredScrollPosition(clampedX, scrollY, fireListener = true)
            }
        }
        KdeDynamicBindings.scrollAreaVBar(saPtr)?.let { vBar ->
            KdeVTableBridge.connectSignal(vBar, "valueChanged(int)") { args ->
                if (suppressScrollSignal) return@connectSignal
                val ny = KdeVTableBridge.readSignalArgInt(args, 1) ?: KdeDynamicBindings.getSliderValue(vBar)
                val clampedY = if (overflowYState == OverflowBehavior.CLIP || overflowYState == OverflowBehavior.VISIBLE) 0 else ny.coerceAtLeast(0)
                updateScrollPositionFromHost(scrollX, clampedY)
                setStoredScrollPosition(scrollX, clampedY, fireListener = true)
            }
        }

        KdeVTableBridge.attachWidgetHooks(saPtr, KdeVTableBridge.HOOK_RESIZE) {
            onResize = { _, w, h ->
                layoutChildrenInBounds(w.toFloat(), h.toFloat())
            }
        }
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        super.onChildAddedNative(childImpl, index)
        (childImpl.nativeWidget as? KdeWidgetHandle)?.syncChildParentAndVisibility(viewportContentHandle)
        val b = nativeWidget.bounds
        layoutChildrenInBounds(b.width.coerceAtLeast(100).toFloat(), b.height.coerceAtLeast(100).toFloat())
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        (childImpl.nativeWidget as? KdeWidgetHandle)?.syncChildParentAndVisibility(null)
        super.onChildRemovedNative(childImpl)
    }

    override fun onChildrenClearedNative() {
        for (c in childImpls) (c.nativeWidget as? KdeWidgetHandle)?.syncChildParentAndVisibility(null)
        super.onChildrenClearedNative()
    }

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        val vp = viewportContentHandle ?: return
        val contentW = width.coerceAtLeast(1f)
        var maxContentH = height.coerceAtLeast(1f)
        var maxContentW = contentW

        for (child in childImpls) {
            if (child is DesktopBaseNativeImpl<*>) {
                val pref = child.measureIntrinsicSize(contentW, null)
                val cw = pref.width.toFloat().coerceAtLeast(contentW)
                val ch = maxOf(pref.height.toFloat(), height.coerceAtLeast(1f))
                child.setBounds(Rect(0f, 0f, cw, ch))
                if (child is com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl<*>) {
                    child.layoutChildrenInBounds(cw, ch)
                }
                maxContentW = maxOf(maxContentW, cw)
                maxContentH = maxOf(maxContentH, ch)
            }
        }
        vp.applyBoundsToNative(Rect(0f, 0f, maxContentW, maxContentH))
        vp.qWidgetPtr?.let { ptr ->
            KdeDynamicBindings.resizeWidget(ptr, maxContentW.roundToInt(), maxContentH.roundToInt())
        }
        syncScrollBarsFromState()
    }

    private fun syncScrollBarsFromState() {
        val saPtr = nativeWidget.qWidgetPtr ?: return
        if (nativeWidget.kdeDestroyed) return
        suppressScrollSignal = true
        try {
            KdeDynamicBindings.setScrollAreaOffsets(saPtr, scrollX.coerceAtLeast(0), scrollY.coerceAtLeast(0))
        } finally {
            suppressScrollSignal = false
        }
    }

    private fun mapQtPolicy(policy: OverflowBehavior): Int = when (policy) {
        OverflowBehavior.SCROLL -> KdeDynamicBindings.SCROLLBAR_ALWAYS_ON
        OverflowBehavior.AUTO -> KdeDynamicBindings.SCROLLBAR_AS_NEEDED
        OverflowBehavior.HIDDEN, OverflowBehavior.CLIP, OverflowBehavior.VISIBLE -> KdeDynamicBindings.SCROLLBAR_ALWAYS_OFF
    }

    override fun onNativeOverflowPolicySynced(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        val saPtr = nativeWidget.qWidgetPtr
        if (saPtr != null && !nativeWidget.kdeDestroyed) {
            KdeDynamicBindings.scrollAreaSetScrollBarPolicies(saPtr, mapQtPolicy(overflowX), mapQtPolicy(overflowY))
        }
        val nextX = if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) 0 else scrollX
        val nextY = if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) 0 else scrollY
        if (nextX != scrollX || nextY != scrollY) {
            scrollTo(nextX, nextY)
        }
    }

    override fun onNativeSetScrollPosition(x: Int, y: Int, smooth: Boolean): Boolean {
        scrollTo(x, y)
        return true
    }

    override fun scrollTo(x: Int, y: Int) {
        val targetX = if (overflowXState == OverflowBehavior.CLIP || overflowXState == OverflowBehavior.VISIBLE) 0 else x.coerceAtLeast(0)
        val targetY = if (overflowYState == OverflowBehavior.CLIP || overflowYState == OverflowBehavior.VISIBLE) 0 else y.coerceAtLeast(0)
        super.scrollTo(targetX, targetY)
        setStoredScrollPosition(targetX, targetY, fireListener = true)
        syncScrollBarsFromState()
    }

    override fun scrollToBottom() {
        val saPtr = nativeWidget.qWidgetPtr
        val contentH = viewportContentHandle?.bounds?.height ?: 0
        val viewH = nativeWidget.bounds.height
        val maxScroll = (contentH - viewH).coerceAtLeast(0)
        scrollTo(scrollX, maxScroll)
        if (saPtr != null) KdeDynamicBindings.setScrollAreaOffsets(saPtr, scrollX, maxScroll)
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val w = maxWidth ?: 300f
        val h = maxHeight ?: 240f
        return Size(w, h)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        nativeWidget.applyBoundsToNative(rect)
        layoutChildrenInBounds(rect.width.toFloat(), rect.height.toFloat())
    }

    override fun onNativeVisibilityChanged(visible: Boolean) { nativeWidget.syncVisibilityToNative(visible) }
    override fun onNativeEnabledChanged(enabled: Boolean) { nativeWidget.qWidgetPtr?.let { KdeDynamicBindings.setWidgetEnabled(it, enabled) } }
    override fun onNativeTooltipChanged(tooltip: String?) {
        KdePainterSupport.applyCommonWidgetProperties(nativeWidget, customCursorState, nativeWidget.isSelfPointerEventsNone(), tooltip, getOpacityInternal())
    }
    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        KdePainterSupport.applyCommonWidgetProperties(nativeWidget, cursor, nativeWidget.isSelfPointerEventsNone(), nativeWidget.tooltipText, getOpacityInternal())
    }
    override fun onNativePointerEventsChanged(pointerEventsNone: Boolean) {
        KdePainterSupport.applyCommonWidgetProperties(nativeWidget, customCursorState, pointerEventsNone, nativeWidget.tooltipText, getOpacityInternal())
    }
    override fun onNativeTransformChanged(transform: CssTransform?) { nativeWidget.requestRepaint() }

    override fun dispose() {
        viewportContentHandle = null
        nativeWidget.destroyQWidget()
        super.dispose()
    }
}
