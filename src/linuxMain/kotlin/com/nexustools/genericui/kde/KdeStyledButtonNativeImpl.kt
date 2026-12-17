@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.desktop.widget.DesktopStyledButtonNativeImpl
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import kotlinx.cinterop.COpaquePointer

/**
 * Retained KDE custom-styled button (`KdeStyledButtonWidget`) with hover/press/focus/disabled state
 * visuals, rounded backgrounds, gradients, borders, 10-op `backdrop-filter`, and centered typography.
 */
internal open class KdeStyledButtonNativeImpl(
    nativeWidget: KdeWidgetHandle = KdeWidgetHandle("KdeStyledButtonWidget"),
    classPrefix: String = "styled-btn"
) : DesktopStyledButtonNativeImpl<KdeWidgetHandle>(nativeWidget, classPrefix) {

    private var hovered = false
    private var pressed = false
    private var focused = false

    init {
        KdeDynamicBindings.ensureQApplication()
        nativeWidget.attributes["useSystemControlAppearance"] = "false"
        val ptr = KdeDynamicBindings.createQWidget(null, 0)
        nativeWidget.attachToQWidget(ptr, "KdeStyledButtonWidget", customPainted = true)
        KdeDynamicBindings.setWidgetAttribute(ptr, KdeDynamicBindings.WA_HOVER, true)
        KdeDynamicBindings.setWidgetFocusPolicy(ptr, KdeDynamicBindings.FOCUS_STRONG_FOCUS)

        KdePainterSupport.attachStandardInputHooks(
            widgetPtr = ptr,
            impl = this,
            hookMask = KdeVTableBridge.HOOK_PAINT or KdeVTableBridge.HOOK_RESIZE or KdeVTableBridge.HOOK_SIZE_HINT,
            dispatchLeftClickOnRelease = true,
            onPaint = { wPtr, painter, w, h -> paintStyledButton(wPtr, painter, w, h) },
            onSizeHint = { _ ->
                val sz = measureIntrinsicSize(null, null)
                sz.width.toInt().coerceAtLeast(32) to sz.height.toInt().coerceAtLeast(24)
            },
            onHoverChanged = { h -> hovered = h; setHoveredState(h); nativeWidget.requestRepaint() },
            onPressedChanged = { p -> pressed = p; setActivePressedState(p); nativeWidget.requestRepaint() }
        )
        KdeVTableBridge.attachWidgetHooks(ptr, KdeVTableBridge.HOOK_INPUT) {
            onFocusIn = { _ -> setFocusedState(true) }
            onFocusOut = { _ -> setFocusedState(false) }
        }
    }

    private fun paintStyledButton(widgetPtr: COpaquePointer, painter: COpaquePointer, w: Int, h: Int) {
        val visuals = resolveCurrentVisuals()
        val computed = getComputedStyle()
        val backdrop = KdePainterSupport.resolveWidgetBackdropFilter(nativeWidget, visuals)
        val grad = visuals.backgroundGradient ?: (nativeWidget.attributes["backgroundGradient"] as? Gradient)

        KdePainterSupport.paintStyledSurface(
            widgetPtr = widgetPtr,
            painterPtr = painter,
            widthPx = w,
            heightPx = h,
            spec = visuals,
            radii = computed?.borderRadius,
            gradientOverride = grad,
            backdropFilterOverride = backdrop,
            focused = focused,
            opacity = visuals.opacity ?: getOpacityInternal(),
            isPressed = pressed,
            isHovered = hovered
        )

        val label = getText()
        if (label.isNotEmpty()) {
            val textColor = visuals.textColor ?: getEffectiveTextColor() ?: RgbaColor(0x23, 0x26, 0x29)
            val fontSize = computed?.fontSize?.resolvePx() ?: (nativeWidget.attributes["fontSizePx"] as? Number)?.toFloat() ?: 14f
            val bold = (computed?.fontWeightNumeric ?: 400) >= 600
            KdeDynamicBindings.painterDrawText(
                p = painter,
                text = label,
                x = 0.0,
                y = 0.0,
                w = w.toDouble(),
                h = h.toDouble(),
                color = textColor,
                fontSizePx = fontSize,
                fontWeight = if (bold) 700 else 400,
                fontFamily = computed?.fontFamily?.resolvedPrimaryName(),
                alignmentFlags = KdeDynamicBindings.ALIGN_CENTER
            )
        }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        nativeWidget.preferredSize?.let { pref ->
            if (pref.width > 0 || pref.height > 0) return pref
        }
        val label = getText()
        if (label.isEmpty()) {
            return Size(44f, 34f)
        }
        val fontSize = lastComputedStyle?.fontSize?.resolvePx() ?: (nativeWidget.attributes["fontSizePx"] as? Number)?.toFloat() ?: 14f
        val measured = KdeDynamicBindings.measureTextSize(label, fontSize)
        return Size(
            (measured.first + 24.0).toFloat().coerceAtLeast(44f),
            (measured.second + 14.0).toFloat().coerceAtLeast(34f)
        )
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        KdePainterSupport.handleStyledBackdropAttribute(this, name, value)
    }

    override fun onNativeBoundsChanged(rect: Rect) { nativeWidget.applyBoundsToNative(rect); nativeWidget.requestRepaint() }
    override fun onNativeVisibilityChanged(visible: Boolean) { nativeWidget.syncVisibilityToNative(visible) }
    override fun onNativeEnabledChanged(enabled: Boolean) { nativeWidget.qWidgetPtr?.let { KdeDynamicBindings.setWidgetEnabled(it, enabled) } }
    override fun onNativeOpacityChanged(opacity: Float) { nativeWidget.requestRepaint() }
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
    override fun onNativeZIndexChanged(zIndex: Int) { KdePainterSupport.restackParentByZOrder(nativeWidget) }
    override fun onNativeStyleSynced() { nativeWidget.requestRepaint() }
    override fun requestRepaintNative() { nativeWidget.requestRepaint() }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        this.focused = isFocusedState()
        KdePainterSupport.syncWidgetFocus(this, this.focused)
        nativeWidget.requestRepaint()
    }

    override fun dispose() {
        nativeWidget.destroyQWidget()
        super.dispose()
    }
}
