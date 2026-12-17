@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.desktop.widget.DesktopStyledButtonNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.windows.Win32ControlMessageRouter
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import com.nexustools.genericui.windows.Win32StyledWidgetHelper
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_TABSTOP
import platform.windows.WS_VISIBLE

/**
 * Retained Win32 CSS-styled button (`"GenericUIStyledButtonW"`).
 */
internal class WindowsStyledButtonNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("GenericUIStyledButtonW"),
    classPrefix: String = "styled-btn"
) : DesktopStyledButtonNativeImpl<Win32HwndHandle>(widget, classPrefix) {

    private var tintImageToThemeVal: Boolean = true

    init {
        nativeWidget.attributes["nativeImpl"] = this
        Win32ControlMessageRouter.createChildHwnd(
            handle = nativeWidget,
            owner = this,
            win32ClassName = "GenericUIStyledButtonW",
            dwStyle = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_CLIPSIBLINGS,
            initialText = computeDisplayLabel(),
            initialWidth = 96,
            initialHeight = 32,
            installSubclass = false
        )
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
    }

    private fun resolveIconSizePx(): Int = when (styleSnapshot.size) {
        BootstrapSize.SMALL -> 14
        BootstrapSize.LARGE -> 18
        else -> 16
    }

    private fun computeDisplayLabel(): String =
        Win32StyledWidgetHelper.computeButtonDisplayLabel(this)

    private fun syncStyledButtonIconBuffer() {
        val visuals = resolveCurrentVisuals()
        val buf = WindowsButtonNativeImpl.decodeButtonIconBuffer(
            resId = getIconResource(),
            iconSpec = getIcon(),
            targetSizePx = resolveIconSizePx(),
            tintToTheme = tintImageToThemeVal,
            tintColor = visuals.textColor
        )
        if (buf != null) {
            nativeWidget.attributes["iconBuffer"] = buf
        } else {
            nativeWidget.attributes.remove("iconBuffer")
        }
    }

    override fun setText(text: String) {
        super.setText(text)
        Win32RetainedControlSupport.setWindowTextIfChanged(nativeWidget.hwnd, computeDisplayLabel())
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setIcon(icon: String?) {
        super.setIcon(icon)
        Win32RetainedControlSupport.setWindowTextIfChanged(nativeWidget.hwnd, computeDisplayLabel())
        syncStyledButtonIconBuffer()
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setIconResource(resId: ResourceID?) {
        super.setIconResource(resId)
        Win32RetainedControlSupport.setWindowTextIfChanged(nativeWidget.hwnd, computeDisplayLabel())
        syncStyledButtonIconBuffer()
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setTintImageToTheme(tintToTheme: Boolean) {
        tintImageToThemeVal = tintToTheme
        syncStyledButtonIconBuffer()
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        Win32RetainedControlSupport.syncOsFocusIfNeeded(this, nativeWidget.hwnd, focused)
        nativeWidget.hwnd?.let { if (IsWindow(it) != 0) InvalidateRect(it, null, 0) }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val label = computeDisplayLabel()
        val hasIcon = getIconResource() != null || nativeWidget.attributes["iconBuffer"] != null
        val iconExtra = if (hasIcon) resolveIconSizePx() + (if (label.isNotEmpty()) 6 else 0) else 0
        return Win32RetainedControlSupport.measureTextSize(
            text = label,
            fontHandle = nativeWidget.fontHandle,
            maxWidthPx = maxWidth,
            extraW = 28 + iconExtra,
            extraH = 14,
            minW = if (label.isEmpty() && hasIcon) 32 else 40,
            minH = 28
        )
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        Win32RetainedControlSupport.onLeafBoundsChanged(nativeWidget, rect)
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        Win32RetainedControlSupport.onVisibilityChanged(nativeWidget, visible)
    }

    override fun onNativeEnabledChanged(enabled: Boolean) {
        Win32RetainedControlSupport.onEnabledChanged(nativeWidget, enabled)
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        Win32RetainedControlSupport.onOpacityChanged(nativeWidget, opacity)
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        Win32RetainedControlSupport.onTooltipChanged(nativeWidget, tooltip)
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        Win32RetainedControlSupport.onCursorChanged(nativeWidget, cursor)
    }

    override fun onNativePointerEventsChanged(pointerEventsNone: Boolean) {
        Win32RetainedControlSupport.onPointerEventsChanged(nativeWidget, pointerEventsNone)
    }

    override fun onNativeZIndexChanged(zIndex: Int) {
        Win32RetainedControlSupport.onZIndexChanged(nativeWidget, zIndex)
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        Win32RetainedControlSupport.handleStyledAttributeUpdate(nativeWidget, name)
    }

    override fun onNativeStyleSynced() {
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
    }

    override fun dispose() {
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }
}
