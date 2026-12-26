@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.dock.DesktopDockAreaNativeImpl
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.dock.DockPosition
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import com.nexustools.genericui.windows.Win32StyledWidgetHelper
import platform.windows.InvalidateRect

/**
 * Retained Win32 peripheral dock area (`"GenericUIDockAreaW"`) arranging docked groups cleanly.
 */
internal class WindowsDockAreaNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("GenericUIDockAreaW")
) : DesktopDockAreaNativeImpl<Win32HwndHandle>(widget) {

    init {
        layoutController = Win32RetainedControlSupport.initContainer(
            container = this,
            handle = nativeWidget,
            win32ClassName = "GenericUIDockAreaW",
            defaultDisplay = CssDisplay.FLEX,
            defaultFlexDirection = FlexDirection.COLUMN,
            defaultGapPx = 4
        )
        nativeWidget.customPaintCallback = { hwnd, hdc, w, h ->
            val dark = Win32NativeWindowHost.isEffectivelyDarkTheme()
            Win32StyledWidgetHelper.renderStyledSpecToHdc(
                hwnd = hwnd,
                hdc = hdc,
                width = w,
                height = h,
                spec = StyledVisualSpec(
                    backgroundColor = resolveDockAreaSurfaceBg(dark),
                    borderColor = if (dark) RgbaColor(58, 62, 70) else RgbaColor(218, 222, 228),
                    borderWidthPx = 1f
                ),
                isDark = dark
            )
        }
        nativeWidget.surfaceBackdropResolver = { dark -> resolveDockAreaSurfaceBg(dark) }
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
    }

    private fun resolveDockAreaSurfaceBg(dark: Boolean): RgbaColor =
        if (dark) RgbaColor(30, 32, 38) else RgbaColor(244, 246, 249)

    private var currentPosition: DockPosition = DockPosition.LEFT

    override fun setPosition(position: DockPosition) {
        super.setPosition(position)
        currentPosition = position
        val flex = if (position == DockPosition.TOP || position == DockPosition.BOTTOM) {
            FlexDirection.ROW
        } else {
            FlexDirection.COLUMN
        }
        nativeWidget.attributes["flexDirection"] = flex
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setCollapsed(collapsed: Boolean) {
        super.setCollapsed(collapsed)
        Win32RetainedControlSupport.onVisibilityChanged(nativeWidget, isVisible() && !collapsed)
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        if (collapsedState) return Size(28, 28)
        val visibleChildren = getLogicalChildren().filter { it.isVisible() }
        if (visibleChildren.isEmpty()) return Size(0, 0)
        val gap = 4
        val isHorizontal = (currentPosition == DockPosition.TOP || currentPosition == DockPosition.BOTTOM)
        var totalW = 0
        var totalH = 0
        for ((idx, child) in visibleChildren.withIndex()) {
            val sz = (child as? com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl<*>)
                ?.measureIntrinsicSize(maxWidth, maxHeight)
                ?: Size(child.getBounds().width, child.getBounds().height)
            if (isHorizontal) {
                totalW += sz.width + if (idx > 0) gap else 0
                if (sz.height > totalH) totalH = sz.height
            } else {
                if (sz.width > totalW) totalW = sz.width
                totalH += sz.height + if (idx > 0) gap else 0
            }
        }
        return Size(totalW, totalH)
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        Win32RetainedControlSupport.onContainerChildAdded(this, nativeWidget, childImpl)
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        Win32RetainedControlSupport.onContainerChildRemoved(this, nativeWidget, childImpl)
    }

    override fun onChildrenClearedNative(clearedChildren: List<NativeImpl<*>>) {
        Win32RetainedControlSupport.onContainerChildrenCleared(nativeWidget, clearedChildren)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        Win32RetainedControlSupport.onContainerBoundsChanged(this, nativeWidget, rect)
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        Win32RetainedControlSupport.onVisibilityChanged(nativeWidget, visible && !collapsedState)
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

    override fun onNativeStyleSynced() {
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun dispose() {
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }
}
