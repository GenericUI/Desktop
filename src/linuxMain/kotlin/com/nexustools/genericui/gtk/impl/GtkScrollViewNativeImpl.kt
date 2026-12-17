@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk.impl

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.desktop.widget.DesktopScrollViewNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.gtk.Gtk4DynamicBindings
import com.nexustools.genericui.gtk.GtkWidgetHandle
import com.nexustools.genericui.gtk.widget.GtkCustomLayoutManager
import com.nexustools.genericui.gtk.widget.GtkRetainedContainerSupport
import com.nexustools.genericui.gtk.widget.GtkWidgetLifecycleBridge
import com.nexustools.genericui.linux.LinuxGlibGioBindings
import com.nexustools.genericui.style.css.CssTransform
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlin.math.roundToInt

/**
 * Retained GTK4 scrollable container mounting `GtkScrolledWindow` over an inner `GtkCustomLayout`
 * content box and synchronizing native `GtkAdjustment` scroll positions.
 */
internal class GtkScrollViewNativeImpl(
    nativeWidget: GtkWidgetHandle = GtkWidgetHandle("GtkScrolledWindow")
) : DesktopScrollViewNativeImpl<GtkWidgetHandle>(nativeWidget) {

    private var signalRef: StableRef<GtkScrollViewNativeImpl>? = null
    private var vAdjPtr: COpaquePointer? = null
    private var hAdjPtr: COpaquePointer? = null
    private var syncingScroll = false

    init {
        nativeWidget.ownerImpl = this
        layoutController = DesktopContainerLayoutController(
            host = this,
            applyScaleToBounds = false
        )
        nativeWidget.customLayoutController = layoutController
        syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.AUTO)
        nativeWidget.widgetMaterializer = { materializeScrollView() }
    }

    private fun materializeScrollView(): COpaquePointer? {
        nativeWidget.realGtkWidgetPtr?.let { return it }
        if (!Gtk4DynamicBindings.ensureGtkInitialized()) return null

        val sw = Gtk4DynamicBindings.gtkScrolledWindowNew() ?: return null
        val contentBox = Gtk4DynamicBindings.gtkBoxNew(Gtk4DynamicBindings.GTK_ORIENTATION_VERTICAL, 0) ?: return null
        val controller = layoutController ?: return null

        Gtk4DynamicBindings.gtkScrolledWindowSetPolicy(
            sw,
            mapGtkPolicy(overflowXState),
            mapGtkPolicy(overflowYState)
        )
        GtkCustomLayoutManager.attachToContainer(this, contentBox, controller, null)
        Gtk4DynamicBindings.gtkScrolledWindowSetChild(sw, contentBox)

        nativeWidget.scrolledWindowPtr = sw
        nativeWidget.containerLayoutBoxPtr = contentBox

        signalRef?.dispose()
        val ref = StableRef.create(this)
        signalRef = ref

        vAdjPtr = Gtk4DynamicBindings.gtkScrolledWindowGetVadjustment(sw)?.also { vAdj ->
            LinuxGlibGioBindings.signalConnect(vAdj, "value-changed", adjChangedCb.reinterpret(), ref.asCPointer())
        }
        hAdjPtr = Gtk4DynamicBindings.gtkScrolledWindowGetHadjustment(sw)?.also { hAdj ->
            LinuxGlibGioBindings.signalConnect(hAdj, "value-changed", adjChangedCb.reinterpret(), ref.asCPointer())
        }

        GtkWidgetLifecycleBridge.attachControllersAndState(
            impl = this,
            rootPtr = sw,
            focusTargetPtr = sw,
            isTextInput = false,
            dispatchClickOnPrimaryRelease = false,
            attachClickGesture = true
        )

        for (child in getLogicalChildren()) {
            GtkRetainedContainerSupport.attachChildWidgetIfRealized(this, child)
        }
        return sw
    }

    private fun mapGtkPolicy(policy: OverflowBehavior): Int = when (policy) {
        OverflowBehavior.SCROLL -> Gtk4DynamicBindings.GTK_POLICY_ALWAYS
        OverflowBehavior.AUTO -> Gtk4DynamicBindings.GTK_POLICY_AUTOMATIC
        OverflowBehavior.HIDDEN, OverflowBehavior.CLIP, OverflowBehavior.VISIBLE -> Gtk4DynamicBindings.GTK_POLICY_NEVER
    }

    override fun onNativeOverflowPolicySynced(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        nativeWidget.scrolledWindowPtr?.let { sw ->
            Gtk4DynamicBindings.gtkScrolledWindowSetPolicy(sw, mapGtkPolicy(overflowX), mapGtkPolicy(overflowY))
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
        syncingScroll = true
        try {
            hAdjPtr?.let { Gtk4DynamicBindings.gtkAdjustmentSetValue(it, targetX.toDouble()) }
            vAdjPtr?.let { Gtk4DynamicBindings.gtkAdjustmentSetValue(it, targetY.toDouble()) }
        } finally {
            syncingScroll = false
        }
    }

    override fun scrollToBottom() {
        super.scrollToBottom()
        vAdjPtr?.let { adj ->
            val upper = Gtk4DynamicBindings.gtkAdjustmentGetUpper(adj)
            val page = Gtk4DynamicBindings.gtkAdjustmentGetPageSize(adj)
            val target = (upper - page).coerceAtLeast(0.0)
            syncingScroll = true
            try {
                Gtk4DynamicBindings.gtkAdjustmentSetValue(adj, target)
                val targetInt = target.roundToInt()
                updateScrollPositionFromHost(currentScrollX(), targetInt)
                setStoredScrollPosition(currentScrollX(), targetInt, fireListener = true)
            } finally {
                syncingScroll = false
            }
        }
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        GtkRetainedContainerSupport.attachChildWidgetIfRealized(this, childImpl)
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        GtkRetainedContainerSupport.detachChildWidget(this, childImpl)
    }

    override fun onChildrenClearedNative() {
        GtkRetainedContainerSupport.clearChildWidgets(this)
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size =
        Size(maxWidth ?: 300f, maxHeight ?: 240f)

    override fun onNativeBoundsChanged(rect: Rect) = GtkWidgetLifecycleBridge.onBoundsChanged(this, rect)
    override fun onNativeVisibilityChanged(visible: Boolean) = GtkWidgetLifecycleBridge.onVisibilityChanged(this, visible)
    override fun onNativeEnabledChanged(enabled: Boolean) = GtkWidgetLifecycleBridge.onEnabledChanged(this, enabled)
    override fun onNativeOpacityChanged(opacity: Float) = GtkWidgetLifecycleBridge.onOpacityChanged(this, opacity)
    override fun onNativeTooltipChanged(tooltip: String?) = GtkWidgetLifecycleBridge.onTooltipChanged(this, tooltip)
    override fun onNativeCursorChanged(cursor: CssCursorValue?) = GtkWidgetLifecycleBridge.onCursorChanged(this, cursor)
    override fun onNativePointerEventsChanged(pointerEventsNone: Boolean) = GtkWidgetLifecycleBridge.onPointerEventsChanged(this, pointerEventsNone)
    override fun onNativeZIndexChanged(zIndex: Int) = GtkWidgetLifecycleBridge.onZIndexChanged(this, zIndex)
    override fun onNativeTransformChanged(transform: CssTransform?) = GtkWidgetLifecycleBridge.onTransformChanged(this, transform)
    override fun onNativeInputListenersChanged() =
        GtkWidgetLifecycleBridge.onInputListenersChanged(this, onKeyDownListener != null || onKeyUpListener != null)
    override fun onNativeStyleSynced() = GtkWidgetLifecycleBridge.onStyleSynced(this)

    override fun dispose() {
        signalRef?.dispose()
        signalRef = null
        super.dispose()
    }

    companion object {
        private val adjChangedCb = staticCFunction<COpaquePointer?, COpaquePointer?, Unit> { _, userData ->
            val impl = userData?.asStableRef<GtkScrollViewNativeImpl>()?.get() ?: return@staticCFunction
            if (impl.syncingScroll) return@staticCFunction
            val sx = impl.hAdjPtr?.let { Gtk4DynamicBindings.gtkAdjustmentGetValue(it).roundToInt() } ?: impl.currentScrollX()
            val sy = impl.vAdjPtr?.let { Gtk4DynamicBindings.gtkAdjustmentGetValue(it).roundToInt() } ?: impl.currentScrollY()
            impl.updateScrollPositionFromHost(sx, sy)
            impl.setStoredScrollPosition(sx, sy, fireListener = true)
        }
    }
}
