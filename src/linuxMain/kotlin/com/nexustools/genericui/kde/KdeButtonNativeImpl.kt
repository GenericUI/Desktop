@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.widget.DesktopButtonNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.linux.LinuxTabIconHelper
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.COpaquePointer
import kotlinx.coroutines.Job

/**
 * Retained KDE button always wrapping a genuine **`QPushButton`** rendered natively by the active
 * KDE `Breeze` / `Fusion` `QStyle`:
 * - Default mode (`BootstrapType.NONE` and `!outline`) keeps flat `false` and the application's
 *   default Breeze `QPalette`.
 * - Semantic modes apply native `QPushButton::setFlat` (for outline/link buttons) and native
 *   `QPalette` (`Button`, `ButtonText`) resolved via [BootstrapColorPalette].
 */
internal open class KdeButtonNativeImpl(
    nativeWidget: KdeWidgetHandle = KdeWidgetHandle("QPushButton"),
    classPrefix: String = "btn"
) : DesktopButtonNativeImpl<KdeWidgetHandle>(nativeWidget, classPrefix) {

    private var tintImageToThemeVal: Boolean = true
    private var decodedIconBuffer: ImageBuffer? = null
    private var activeIconLoadJob: Job? = null
    private var iconLoadGeneration: Int = 0
    private var lastIconKey: String? = null

    val isUsingNativeQPushButton: Boolean
        get() = nativeWidget.activeKdeWidgetType == "QPushButton"

    init {
        KdeDynamicBindings.ensureQApplication()
        val ptr = KdeDynamicBindings.createQPushButton(nativeWidget.desiredParentPtr)
        nativeWidget.attachToQWidget(ptr, "QPushButton", customPainted = false)
        KdeVTableBridge.connectSignal(ptr, "clicked(bool)") {
            GenericUiThreading.runOnLogic {
                if (!isEnabled() || isPointerInteractionDisabled()) return@runOnLogic
                dispatchClick()
                var cur: DesktopNativeWidget? = nativeWidget.parentWidget
                while (cur != null) {
                    val curImpl = cur.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
                    curImpl?.invokeDirectClick()
                    cur = cur.parentWidget
                }
            }
        }
        KdePainterSupport.attachStandardInputHooks(
            widgetPtr = ptr,
            impl = this,
            hookMask = KdeVTableBridge.HOOK_RESIZE,
            dispatchLeftClickOnRelease = false
        )
        syncLabelAndStyleToLiveWidget()
    }

    private fun resolveIconSizePx(): Int = when (styleSnapshot.size) {
        BootstrapSize.SMALL -> 14
        BootstrapSize.LARGE -> 18
        else -> 16
    }

    private fun hasVisualIconSpec(): Boolean {
        if (getIconResource() != null) return true
        val icon = getIcon()?.trim().orEmpty()
        return icon.isNotEmpty() && LinuxTabIconHelper.looksLikeImageOrVectorSpec(icon)
    }

    private fun buildDisplayLabel(): String {
        val text = getText()
        if (getIconResource() != null) return text
        val icon = getIcon()?.trim()?.takeIf { it.isNotEmpty() }
        return if (icon != null && !LinuxTabIconHelper.looksLikeImageOrVectorSpec(icon)) {
            if (text.isNotEmpty()) "$icon $text" else icon
        } else {
            text
        }
    }

    private fun isDarkTheme(): Boolean =
        (Application.current?.getResolvedTheme() ?: SystemThemeDetector.resolveTheme(ThemeMode.AUTO)) == ThemeMode.DARK

    private fun applyIconBufferToButton(ptr: COpaquePointer, rawBuf: ImageBuffer) {
        val sz = resolveIconSizePx()
        val isDark = isDarkTheme()
        val bType = styleSnapshot.type?.takeIf { it != BootstrapType.NONE }
            ?: styleSnapshot.backgroundType?.takeIf { it != BootstrapType.NONE }
        val customTint = if (bType != null && !isOutline && bType != BootstrapType.LINK) {
            BootstrapColorPalette.resolveForegroundOn(bType, isDark)
        } else if (bType != null) {
            BootstrapColorPalette.resolveColor(bType, isDark)
        } else {
            null
        }
        val prepared = LinuxTabIconHelper.prepareTabIconBuffer(
            raw = rawBuf,
            sizePx = sz,
            tintToTheme = tintImageToThemeVal,
            isDark = isDark,
            customTint = customTint
        )
        KdeDynamicBindings.setAbstractButtonIconFromBuffer(ptr, prepared, sz)
    }

    private fun syncButtonIcon(ptr: COpaquePointer) {
        val resId = getIconResource()
        val icon = getIcon()?.trim().orEmpty()
        val isImageSpec = resId != null || (icon.isNotEmpty() && LinuxTabIconHelper.looksLikeImageOrVectorSpec(icon))
        if (!isImageSpec) {
            activeIconLoadJob?.cancel()
            activeIconLoadJob = null
            decodedIconBuffer = null
            lastIconKey = null
            KdeDynamicBindings.clearAbstractButtonIcon(ptr)
            return
        }
        val sz = resolveIconSizePx()
        val key = if (resId != null) "res:${resId.id}@$sz" else "str:$icon@$sz"
        val existingBuf = decodedIconBuffer
        if (lastIconKey == key && existingBuf != null) {
            applyIconBufferToButton(ptr, existingBuf)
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
                    if (gen == iconLoadGeneration && !isDisposed && !nativeWidget.kdeDestroyed) {
                        val livePtr = nativeWidget.qWidgetPtr?.takeIf { KdeVTableBridge.isPeerAlive(it) }
                        if (livePtr != null) {
                            applyIconBufferToButton(livePtr, buf)
                            KdeDynamicBindings.updateWidget(livePtr)
                        }
                    }
                }
            }
        }
        activeIconLoadJob = if (resId != null) {
            LinuxTabIconHelper.launchLoadTabIconResource(resId, sz, onLoaded = onLoaded)
        } else {
            LinuxTabIconHelper.launchLoadTabIcon(icon, sz, onLoaded = onLoaded)
        }
    }

    private fun syncLabelAndStyleToLiveWidget() {
        if (isDisposed || nativeWidget.kdeDestroyed) return
        val nativeDefault = isNativeDefaultButtonMode()
        nativeWidget.attributes["useSystemControlAppearance"] = nativeDefault.toString()
        val ptr = nativeWidget.qWidgetPtr?.takeIf { KdeVTableBridge.isPeerAlive(it) } ?: return
        KdeDynamicBindings.setAbstractButtonText(ptr, buildDisplayLabel())

        val bType = styleSnapshot.type?.takeIf { it != BootstrapType.NONE }
            ?: styleSnapshot.backgroundType?.takeIf { it != BootstrapType.NONE }
        val outline = isOutline
        if (nativeDefault || (bType == null && !outline)) {
            KdeDynamicBindings.setPushButtonFlat(ptr, false)
            KdeDynamicBindings.applyWidgetButtonPalette(ptr, buttonBg = null, buttonFg = null)
        } else {
            val isDark = isDarkTheme()
            val effective = bType ?: BootstrapType.SECONDARY
            val accent = BootstrapColorPalette.resolveColor(effective, isDark)
            val onAccent = BootstrapColorPalette.resolveForegroundOn(effective, isDark)
            if (effective == BootstrapType.LINK || outline) {
                val fg = if (effective == BootstrapType.LINK) {
                    BootstrapColorPalette.resolveColor(BootstrapType.PRIMARY, isDark)
                } else {
                    accent
                }
                KdeDynamicBindings.setPushButtonFlat(ptr, true)
                KdeDynamicBindings.applyWidgetButtonPalette(ptr, buttonBg = null, buttonFg = fg)
            } else {
                KdeDynamicBindings.setPushButtonFlat(ptr, false)
                KdeDynamicBindings.applyWidgetButtonPalette(ptr, buttonBg = accent, buttonFg = onAccent)
            }
        }
        syncButtonIcon(ptr)
        KdeDynamicBindings.updateWidget(ptr)
    }

    override fun onButtonModeChanged() {
        syncLabelAndStyleToLiveWidget()
    }

    override fun setText(text: String) {
        super.setText(text)
        syncLabelAndStyleToLiveWidget()
    }

    override fun setIcon(icon: String?) {
        super.setIcon(icon)
        syncLabelAndStyleToLiveWidget()
    }

    override fun setIconResource(resId: ResourceID?) {
        super.setIconResource(resId)
        syncLabelAndStyleToLiveWidget()
    }

    override fun setTintImageToTheme(tintToTheme: Boolean) {
        tintImageToThemeVal = tintToTheme
        syncLabelAndStyleToLiveWidget()
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        nativeWidget.preferredSize?.let { pref ->
            if (pref.width > 0 || pref.height > 0) return pref
        }
        val label = buildDisplayLabel()
        val hasIcon = hasVisualIconSpec()
        val padX = when (styleSnapshot.size) {
            BootstrapSize.SMALL -> 18.0
            BootstrapSize.LARGE -> 30.0
            else -> 24.0
        }
        val padY = when (styleSnapshot.size) {
            BootstrapSize.SMALL -> 10.0
            BootstrapSize.LARGE -> 18.0
            else -> 14.0
        }
        if (label.isEmpty() && !hasIcon) {
            return Size((padX + 12.0).toFloat().coerceAtLeast(36f), (padY + 14.0).toFloat().coerceAtLeast(24f))
        }
        val fontSize = if (acceptsTypographyStyles()) (lastComputedStyle?.fontSize?.resolvePx() ?: 14f) else 14f
        val measured = if (label.isNotEmpty()) KdeDynamicBindings.measureTextSize(label, fontSize) else (0.0 to 0.0)
        val iconPx = if (hasIcon) resolveIconSizePx() else 0
        val iconGap = if (hasIcon && label.isNotEmpty()) 6.0 else 0.0
        return Size(
            (measured.first + iconPx + iconGap + padX).toFloat().coerceAtLeast(36f),
            (maxOf(measured.second, iconPx.toDouble()) + padY).toFloat().coerceAtLeast(24f)
        )
    }

    override fun onNativeBoundsChanged(rect: Rect) { nativeWidget.applyBoundsToNative(rect) }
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
    override fun onNativeStyleSynced() { syncLabelAndStyleToLiveWidget() }
    override fun requestRepaintNative() { nativeWidget.requestRepaint() }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        KdePainterSupport.syncWidgetFocus(this, isFocusedState())
    }

    override fun dispose() {
        activeIconLoadJob?.cancel()
        activeIconLoadJob = null
        decodedIconBuffer = null
        nativeWidget.destroyQWidget()
        super.dispose()
    }
}
