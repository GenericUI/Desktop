@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.dock.DesktopDockGroupNativeImpl
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.dock.DockGroupMode
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import com.nexustools.genericui.windows.Win32StyledWidgetHelper
import platform.windows.InvalidateRect

/**
 * Retained Win32 dock panel group (`"GenericUIDockGroupW"`) hosting tabbed or split
 * [WindowsDockPanelNativeImpl] children inside a [WindowsDockAreaNativeImpl].
 */
internal class WindowsDockGroupNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("GenericUIDockGroupW")
) : DesktopDockGroupNativeImpl<Win32HwndHandle>(widget) {

    init {
        layoutController = Win32RetainedControlSupport.initContainer(
            container = this,
            handle = nativeWidget,
            win32ClassName = "GenericUIDockGroupW",
            defaultDisplay = CssDisplay.FLEX,
            defaultFlexDirection = FlexDirection.COLUMN,
            defaultGapPx = 4,
            defaultPadding = EdgeInsets(top = 4, right = 4, bottom = 4, left = 4)
        )
        nativeWidget.customPaintCallback = { hwnd, hdc, w, h ->
            val dark = Win32NativeWindowHost.isEffectivelyDarkTheme()
            Win32StyledWidgetHelper.renderStyledSpecToHdc(
                hwnd = hwnd,
                hdc = hdc,
                width = w,
                height = h,
                spec = StyledVisualSpec(
                    backgroundColor = resolveDockGroupSurfaceBg(dark),
                    borderColor = if (dark) RgbaColor(58, 62, 70) else RgbaColor(218, 222, 228),
                    borderWidthPx = 1f,
                    borderRadiusPx = 4f
                ),
                isDark = dark
            )
        }
        nativeWidget.surfaceBackdropResolver = { dark -> resolveDockGroupSurfaceBg(dark) }
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
    }

    private fun resolveDockGroupSurfaceBg(dark: Boolean): RgbaColor =
        if (dark) RgbaColor(34, 36, 42) else RgbaColor(248, 249, 251)

    override fun setGroupMode(mode: DockGroupMode) {
        super.setGroupMode(mode)
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    private var currentActivePanelIndex: Int = 0

    override fun setActivePanelIndex(index: Int) {
        super.setActivePanelIndex(index)
        currentActivePanelIndex = index
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val visibleChildren = getLogicalChildren().filter { it.isVisible() }
        if (visibleChildren.isEmpty()) return Size(0, 0)
        val pad = 8
        val gap = 4
        var maxW = 0
        var totalH = 0
        if (groupModeState == DockGroupMode.TABS) {
            val activeIdx = currentActivePanelIndex.coerceIn(0, visibleChildren.lastIndex)
            val activeChild = visibleChildren[activeIdx]
            val sz = (activeChild as? com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl<*>)
                ?.measureIntrinsicSize(
                    maxWidth?.let { (it - pad).coerceAtLeast(1f) },
                    maxHeight?.let { (it - pad).coerceAtLeast(1f) }
                )
                ?: Size(activeChild.getBounds().width, activeChild.getBounds().height)
            maxW = sz.width
            totalH = sz.height
        } else {
            for ((idx, child) in visibleChildren.withIndex()) {
                val sz = (child as? com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl<*>)
                    ?.measureIntrinsicSize(
                        maxWidth?.let { (it - pad).coerceAtLeast(1f) },
                        maxHeight?.let { (it - pad).coerceAtLeast(1f) }
                    )
                    ?: Size(child.getBounds().width, child.getBounds().height)
                if (sz.width > maxW) maxW = sz.width
                totalH += sz.height + if (idx > 0) gap else 0
            }
        }
        return Size(maxW + pad, totalH + pad)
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

    override fun onNativeStyleSynced() {
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun dispose() {
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }
}
