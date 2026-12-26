@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk

import com.nexustools.genericui.desktop.widget.DesktopStyledButtonNativeImpl
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.gtk.widget.GtkRetainedContainerSupport
import com.nexustools.genericui.gtk.widget.GtkSurfaceRenderHelper
import com.nexustools.genericui.gtk.widget.GtkWidgetLifecycleBridge
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.linux.LinuxTabIconHelper
import com.nexustools.genericui.linux.style.LinuxBackdropFilterController
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.COpaquePointer
import kotlinx.coroutines.Job
import kotlin.math.ceil
import kotlin.math.max

/**
 * Retained GTK4 styled button (`GtkDrawingArea` with focus/hover/press/disabled visual states,
 * multi-stop gradients, borders, box-shadows, 10-op `backdrop-filter`, foreground `CssFilter`,
 * and centered Pango typography).
 */
internal open class GtkStyledButtonNativeImpl(
    nativeWidget: GtkWidgetHandle = GtkWidgetHandle("GtkDrawingArea_StyledButton"),
    classPrefix: String = "styled-btn"
) : DesktopStyledButtonNativeImpl<GtkWidgetHandle>(nativeWidget, classPrefix) {

    private var tintImageToThemeVal: Boolean = true
    private var decodedIconBuffer: ImageBuffer? = null
    private var activeIconLoadJob: Job? = null
    private var iconLoadGeneration: Int = 0
    private var lastIconKey: String? = null

    init {
        nativeWidget.ownerImpl = this
        nativeWidget.attributes["useSystemControlAppearance"] = "false"
        nativeWidget.hasCustomSurfaceBackground = true
        nativeWidget.onDrawSurfaceCairo = { cr, width, height -> paintStyledButton(cr, width, height) }
        nativeWidget.widgetMaterializer = { materializeStyledButton() }
    }

    private fun materializeStyledButton(): COpaquePointer? {
        nativeWidget.realGtkWidgetPtr?.let { return it }
        if (!Gtk4DynamicBindings.ensureGtkInitialized()) return null
        val da = GtkWidgetLifecycleBridge.createDrawingSurfaceForPainter(nativeWidget) { cr, w, h ->
            paintStyledButton(cr, w, h)
        } ?: return null
        Gtk4DynamicBindings.gtkWidgetSetFocusable(da, true)
        GtkWidgetLifecycleBridge.attachControllersAndState(
            impl = this,
            rootPtr = da,
            focusTargetPtr = da,
            isTextInput = false,
            dispatchClickOnPrimaryRelease = true,
            attachClickGesture = true
        )
        return da
    }

    private fun resolvedFontSizePx(
        visuals: com.nexustools.genericui.style.css.StyledVisualSpec,
        computed: com.nexustools.genericui.style.css.ComputedStyle?
    ): Float = visuals.fontSizePx?.takeIf { it > 0f }
        ?: computed?.fontSize?.resolvePx()?.takeIf { it > 0f }
        ?: (nativeWidget.attributes["fontSizePx"] as? Float)?.takeIf { it > 0f }
        ?: 14f

    private fun paintStyledButton(cr: COpaquePointer, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val dark = GtkRetainedContainerSupport.resolveDarkTheme()
        val visuals = resolveCurrentVisuals()
        val computed = getComputedStyle()
        val paintOpacity = if (nativeWidget.realGtkWidgetPtr != null) 1f else (visuals.opacity ?: getOpacityInternal())
        GtkSurfaceRenderHelper.paintStyledWidgetSurface(
            impl = this,
            cr = cr,
            width = width,
            height = height,
            visuals = visuals,
            cornerRadii = computed?.borderRadius,
            opacity = paintOpacity,
            focused = isFocusedState(),
            darkTheme = dark
        )

        val icon = getIcon()?.trim()?.takeIf { it.isNotEmpty() }
        val text = getText()
        val hasImageSpec = getIconResource() != null || (icon != null && LinuxTabIconHelper.looksLikeImageOrVectorSpec(icon))
        val display = if (!hasImageSpec && icon != null) {
            if (text.isNotEmpty()) "$icon $text" else icon
        } else {
            text
        }
        val fg = visuals.textColor ?: if (dark) RgbaColor.WHITE else RgbaColor(20, 22, 26, 255)
        val rawIconBuf = if (hasImageSpec) decodedIconBuffer else null
        val iconSz = 16
        val gap = if (rawIconBuf != null && display.isNotEmpty()) 6.0 else 0.0
        val fontSize = resolvedFontSizePx(visuals, computed)
        val textW = if (display.isNotEmpty()) {
            GtkSurfaceRenderHelper.measureTextSize(
                text = display,
                fontSizePx = fontSize,
                fontWeight = Gtk4DynamicBindings.PANGO_WEIGHT_SEMIBOLD
            ).first.toDouble()
        } else 0.0
        val iconW = if (rawIconBuf != null) iconSz.toDouble() else 0.0
        val totalContentW = iconW + gap + textW
        val contentStartX = ((width - totalContentW) * 0.5).coerceAtLeast(6.0)
        if (rawIconBuf != null) {
            val prepared = LinuxTabIconHelper.prepareTabIconBuffer(
                raw = rawIconBuf,
                sizePx = iconSz,
                tintToTheme = tintImageToThemeVal,
                isDark = dark,
                customTint = fg
            )
            val premulBgra = LinuxTabIconHelper.toPremulBgraBytes(prepared)
            val words = IntArray(prepared.width * prepared.height)
            for (i in words.indices) {
                val o = i * 4
                words[i] = (premulBgra[o].toInt() and 0xFF) or
                    ((premulBgra[o + 1].toInt() and 0xFF) shl 8) or
                    ((premulBgra[o + 2].toInt() and 0xFF) shl 16) or
                    ((premulBgra[o + 3].toInt() and 0xFF) shl 24)
            }
            val iconSurface = GtkSurfaceRenderHelper.premulBgraWordsToCairoSurface(words, prepared.width, prepared.height)
            if (iconSurface != null) {
                val iconY = ((height - prepared.height) * 0.5).coerceAtLeast(1.0)
                Gtk4DynamicBindings.cairoSave(cr)
                Gtk4DynamicBindings.cairoSetSourceSurface(cr, iconSurface, contentStartX, iconY)
                Gtk4DynamicBindings.cairoPaint(cr)
                Gtk4DynamicBindings.cairoRestore(cr)
                Gtk4DynamicBindings.cairoSurfaceDestroy(iconSurface)
            }
        }
        if (display.isNotEmpty()) {
            val isShortIcon = rawIconBuf == null && display.length <= 2
            val horizPad = if (isShortIcon) 1.0 else 6.0
            val textX = if (rawIconBuf != null) contentStartX + iconW + gap else horizPad
            val textWidthAvail = if (rawIconBuf != null) (width - textX - 6.0).coerceAtLeast(1.0) else (width - horizPad * 2.0).coerceAtLeast(1.0)
            val align = if (rawIconBuf != null) Gtk4DynamicBindings.PANGO_ALIGN_LEFT else Gtk4DynamicBindings.PANGO_ALIGN_CENTER
            GtkSurfaceRenderHelper.drawPangoText(
                cr = cr,
                text = display,
                x = textX,
                y = 0.0,
                width = textWidthAvail,
                height = height.toDouble(),
                color = fg,
                fontSizePx = fontSize,
                fontWeight = Gtk4DynamicBindings.PANGO_WEIGHT_SEMIBOLD,
                align = align,
                singleLine = true,
                ellipsize = !isShortIcon,
                opacity = paintOpacity
            )
        }
    }

    private fun reloadStyledButtonIcon() {
        val resId = getIconResource()
        val icon = getIcon()?.trim().orEmpty()
        if (resId == null && (icon.isEmpty() || !LinuxTabIconHelper.looksLikeImageOrVectorSpec(icon))) {
            activeIconLoadJob?.cancel()
            activeIconLoadJob = null
            decodedIconBuffer = null
            lastIconKey = null
            nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
            return
        }
        val key = if (resId != null) "res:${resId.id}@16" else "str:$icon@16"
        if (lastIconKey == key && decodedIconBuffer != null) {
            nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
            return
        }
        activeIconLoadJob?.cancel()
        activeIconLoadJob = null
        val gen = ++iconLoadGeneration
        decodedIconBuffer = null
        lastIconKey = key
        val onLoaded: (ImageBuffer) -> Unit = { buf ->
            if (gen == iconLoadGeneration) {
                decodedIconBuffer = buf
                GenericUiThreading.runOnUi {
                    if (gen == iconLoadGeneration && !isDisposed) {
                        nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
                    }
                }
            }
        }
        activeIconLoadJob = if (resId != null) {
            LinuxTabIconHelper.launchLoadTabIconResource(resId, 16, onLoaded = onLoaded)
        } else {
            LinuxTabIconHelper.launchLoadTabIcon(icon, 16, onLoaded = onLoaded)
        }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val visuals = resolveCurrentVisuals()
        val icon = getIcon()?.trim()?.takeIf { it.isNotEmpty() }
        val text = getText()
        val hasImageSpec = getIconResource() != null || (icon != null && LinuxTabIconHelper.looksLikeImageOrVectorSpec(icon))
        val display = if (!hasImageSpec && icon != null) {
            if (text.isNotEmpty()) "$icon $text" else icon
        } else {
            text
        }.ifEmpty { " " }
        val fontSize = resolvedFontSizePx(visuals, getComputedStyle())
        val (tw, th) = GtkSurfaceRenderHelper.measureTextSize(
            text = display,
            fontSizePx = fontSize,
            fontWeight = Gtk4DynamicBindings.PANGO_WEIGHT_SEMIBOLD
        )
        val iconExtra = if (hasImageSpec) 20 else 0
        val prefW = visuals.widthPx ?: max(visuals.minWidthPx ?: 44, tw + iconExtra + 24)
        val prefH = visuals.heightPx ?: max(visuals.minHeightPx ?: 34, th + 12)
        return Size(prefW, prefH)
    }

    override fun setText(text: String) {
        super.setText(text)
        nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
    }

    override fun setIcon(icon: String?) {
        super.setIcon(icon)
        reloadStyledButtonIcon()
    }

    override fun setIconResource(resId: ResourceID?) {
        super.setIconResource(resId)
        reloadStyledButtonIcon()
    }

    override fun setTintImageToTheme(tintToTheme: Boolean) {
        tintImageToThemeVal = tintToTheme
        nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        GtkWidgetLifecycleBridge.handleStyledBackdropAttribute(this, name, value)
    }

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

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        GtkWidgetLifecycleBridge.syncNativeFocus(this, isFocusedState())
    }

    override fun dispose() {
        activeIconLoadJob?.cancel()
        activeIconLoadJob = null
        decodedIconBuffer = null
        super.dispose()
    }
}
