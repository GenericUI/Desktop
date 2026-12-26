@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk.widget

import com.nexustools.genericui.desktop.widget.DesktopTextNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.gtk.Gtk4DynamicBindings
import com.nexustools.genericui.gtk.GtkWidgetHandle
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import kotlinx.cinterop.COpaquePointer
import kotlin.math.ceil
import kotlin.math.max

/**
 * Custom retained `GtkDrawingArea` widget rendering crisp Bootstrap `Badge` pills / rounded tags
 * when `DesktopTextNativeImpl.isBadgeRole()` holds.
 */
internal object GtkBadgeWidget {

    fun paintBadge(
        impl: DesktopTextNativeImpl<GtkWidgetHandle>,
        cr: COpaquePointer,
        width: Int,
        height: Int
    ) {
        if (width <= 0 || height <= 0) return
        val dark = GtkRetainedContainerSupport.resolveDarkTheme()
        val handle = impl.nativeWidget
        val computed = impl.getComputedStyle()
        val allowAesthetics = impl.acceptsAestheticSkinStyles()
        val pill = "rounded-pill" in handle.cachedAllClassTokens || "rounded-pill" in handle.gtkCssClasses

        val fallbackBg = impl.resolveSemanticBootstrapColor(dark)
            ?: BootstrapColorPalette.resolveColor(BootstrapType.SECONDARY, dark)
        val bg = (if (allowAesthetics) impl.getEffectiveBackgroundColor() else null) ?: fallbackBg
        val fg = (if (allowAesthetics) impl.getEffectiveTextColor() else null)
            ?: impl.resolveSemanticBootstrapForeground(dark)
            ?: RgbaColor.WHITE

        val radius = if (pill) {
            height * 0.5f
        } else {
            (if (allowAesthetics) computed?.borderRadius?.topLeft?.resolvePx() else null) ?: 6f
        }
        val paintOpacity = if (handle.realGtkWidgetPtr != null) 1f else impl.getOpacityInternal()
        val spec = GtkSurfacePaintSpec(
            backgroundColor = bg,
            borderColor = if (allowAesthetics) computed?.borderColor else null,
            borderWidthPx = if (allowAesthetics) computed?.borderWidth?.top?.resolvePx() ?: 0f else 0f,
            fallbackRadiusPx = radius,
            opacity = paintOpacity,
            darkTheme = dark
        )
        GtkSurfaceRenderHelper.paintSurface(cr, width, height, spec)

        val text = impl.getText()
        if (text.isNotEmpty()) {
            val fontSize = (if (impl.acceptsTypographyStyles()) computed?.fontSize?.resolvePx() else null)
                ?.takeIf { it > 0f }
                ?: 11.5f
            GtkSurfaceRenderHelper.drawPangoText(
                cr = cr,
                text = text,
                x = 4.0,
                y = 0.0,
                width = (width - 8.0).coerceAtLeast(1.0),
                height = height.toDouble(),
                color = fg,
                fontSizePx = fontSize,
                fontWeight = Gtk4DynamicBindings.PANGO_WEIGHT_SEMIBOLD,
                align = Gtk4DynamicBindings.PANGO_ALIGN_CENTER,
                singleLine = true,
                opacity = paintOpacity
            )
        }
    }

    fun measureBadgeSize(text: String, fontSizePx: Float = 11.5f): Pair<Float, Float> {
        val (tw, th) = GtkSurfaceRenderHelper.measureTextSize(
            text = text.ifEmpty { "0" },
            fontSizePx = fontSizePx,
            fontWeight = Gtk4DynamicBindings.PANGO_WEIGHT_SEMIBOLD
        )
        val w = max(22f, ceil(tw + 14f))
        val h = max(18f, ceil(th + 6f))
        return w to h
    }
}
