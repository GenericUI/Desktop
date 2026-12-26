@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.desktop.widget.DesktopSelectNativeImpl
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.windows.Win32ControlMessageRouter
import com.nexustools.genericui.windows.Win32DwmUxThemeBridge
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toLong
import kotlinx.cinterop.wcstr
import platform.windows.CBN_EDITCHANGE
import platform.windows.CBN_SELCHANGE
import platform.windows.CBS_AUTOHSCROLL
import platform.windows.CBS_DROPDOWN
import platform.windows.CBS_DROPDOWNLIST
import platform.windows.CB_ADDSTRING
import platform.windows.CB_GETCURSEL
import platform.windows.CB_RESETCONTENT
import platform.windows.CB_SETITEMHEIGHT
import platform.windows.CB_SETCURSEL
import platform.windows.CreateSolidBrush
import platform.windows.DT_END_ELLIPSIS
import platform.windows.DT_LEFT
import platform.windows.DT_NOPREFIX
import platform.windows.DT_SINGLELINE
import platform.windows.DT_VCENTER
import platform.windows.DeleteObject
import platform.windows.DrawFocusRect
import platform.windows.DrawTextW
import platform.windows.FillRect
import platform.windows.FindWindowExW
import platform.windows.HWND
import platform.windows.IsWindow
import platform.windows.RECT
import platform.windows.SelectObject
import platform.windows.SendMessageW
import platform.windows.SetBkMode
import platform.windows.SetTextColor
import platform.windows.SetWindowPos
import platform.windows.SWP_NOACTIVATE
import platform.windows.SWP_NOMOVE
import platform.windows.SWP_NOZORDER
import platform.windows.TRANSPARENT
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_TABSTOP
import platform.windows.WS_VISIBLE
import platform.windows.WS_VSCROLL
import kotlin.math.max

/**
 * Retained Win32 `"ComboBox"` implementation (`CBS_DROPDOWNLIST` for `Select`, `CBS_DROPDOWN` when
 * [isComboBoxVariant] is `true`), honoring Win32's dropdown height contract (`cy = maxOf(h, 260)` and
 * `CB_SETITEMHEIGHT(-1, h - 6)`).
 */
internal class WindowsSelectNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("ComboBox")
) : DesktopSelectNativeImpl<Win32HwndHandle>(widget) {

    private var updatingControl: Boolean = false

    init {
        nativeWidget.attributes["nativeImpl"] = this
        Win32ControlMessageRouter.createChildHwnd(
            handle = nativeWidget,
            owner = this,
            win32ClassName = "ComboBox",
            dwStyle = resolveComboStyle(),
            initialText = "",
            initialWidth = 140,
            initialHeight = 260,
            installSubclass = true,
            isNativeEditTarget = isComboBoxVariant()
        )
        wireCommands()
        syncOptionsToComboBox()
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
        syncComboBoxThemeAndDropdownWidth()
    }

    override fun acceptsBootstrapSemanticColors(): Boolean = false

    private fun measureMaxOptionWidthPx(extraW: Int): Int {
        var maxW = 96
        for ((_, label) in optionsList) {
            val measured = Win32RetainedControlSupport.measureTextSize(
                text = label,
                fontHandle = nativeWidget.fontHandle,
                extraW = extraW,
                extraH = 12,
                minW = 96,
                minH = 30
            )
            maxW = max(maxW, measured.width)
        }
        return maxW
    }

    private fun syncDroppedWidth(hwnd: HWND, minWidth: Int = nativeWidget.bounds.width) {
        if (IsWindow(hwnd) == 0) return
        val desiredDropW = maxOf(minWidth, measureMaxOptionWidthPx(extraW = 56))
        SendMessageW(hwnd, CB_SETDROPPEDWIDTH_MSG, desiredDropW.toULong(), 0L)
        val activeH = nativeWidget.bounds.height.takeIf { it > 6 } ?: nativeWidget.lastAppliedH.takeIf { it > 6 }
        if (activeH != null) {
            val layoutH = activeH.coerceAtLeast(24)
            val w = nativeWidget.bounds.width.takeIf { it > 0 } ?: nativeWidget.lastAppliedW.coerceAtLeast(1)
            SetWindowPos(
                hwnd,
                null,
                0,
                0,
                w.coerceAtLeast(1),
                maxOf(layoutH, 260),
                (SWP_NOMOVE or SWP_NOZORDER or SWP_NOACTIVATE).toUInt()
            )
            SendMessageW(hwnd, CB_SETITEMHEIGHT.toUInt(), (-1L).toULong(), (layoutH - 6).coerceAtLeast(16).toLong())
        }
    }

    private fun syncComboBoxThemeAndDropdownWidth() {
        val hwnd = nativeWidget.hwnd ?: return
        if (IsWindow(hwnd) == 0) return
        val dark = Win32NativeWindowHost.isEffectivelyDarkTheme()
        Win32DwmUxThemeBridge.setControlWindowTheme(
            hwnd = hwnd,
            isDark = dark,
            subAppOverride = if (dark) "DarkMode_CFD" else "Explorer"
        )
        syncDroppedWidth(hwnd)
    }

    private fun resolveComboStyle(): Int {
        val base = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_VSCROLL or WS_CLIPSIBLINGS or CBS_NOINTEGRALHEIGHT_STYLE
        return if (isComboBoxVariant()) {
            base or CBS_DROPDOWN or CBS_AUTOHSCROLL
        } else {
            base or CBS_DROPDOWNLIST or CBS_OWNERDRAWFIXED_STYLE or CBS_HASSTRINGS_STYLE
        }
    }

    private fun applyEditableMarginsIfPresent(hwnd: HWND) {
        if (!isComboBoxVariant() || IsWindow(hwnd) == 0) return
        val editHwnd = FindWindowExW(hwnd, null, "Edit", null) ?: return
        if (IsWindow(editHwnd) == 0) return
        val margins = (EDIT_MARGIN_RIGHT_PX shl 16) or (EDIT_MARGIN_LEFT_PX and 0xFFFF)
        SendMessageW(
            editHwnd,
            EM_SETMARGINS_MSG,
            (EC_LEFTMARGIN_FLAG or EC_RIGHTMARGIN_FLAG).toULong(),
            margins.toLong()
        )
    }

    private fun wireCommands() {
        nativeWidget.onCommandCallback = { notifyCode, _, _ ->
            if (!updatingControl) {
                val hwnd = nativeWidget.hwnd
                if (hwnd != null) {
                    if (notifyCode == CBN_SELCHANGE) {
                        val idx = SendMessageW(hwnd, CB_GETCURSEL.toUInt(), 0uL, 0L).toInt()
                        if (idx in optionsList.indices) {
                            notifyUserSelectionChanged(optionsList[idx].first)
                        }
                    } else if (notifyCode == CBN_EDITCHANGE && isComboBoxVariant()) {
                        val typed = Win32RetainedControlSupport.readWindowText(hwnd)
                        notifyUserSelectionChanged(typed)
                    }
                }
            }
        }
        if (isComboBoxVariant()) {
            nativeWidget.onMeasureItemCallback = null
            nativeWidget.onDrawItemCallback = null
            nativeWidget.hwnd?.let { applyEditableMarginsIfPresent(it) }
            return
        }
        nativeWidget.onMeasureItemCallback = { misPtr ->
            val mis = misPtr.pointed
            val activeH = nativeWidget.bounds.height.takeIf { it > 6 } ?: nativeWidget.lastAppliedH.takeIf { it > 6 }
            val layoutH = (activeH ?: 32).coerceAtLeast(24)
            mis.itemHeight = if (mis.itemID == UInt.MAX_VALUE) {
                (layoutH - 6).coerceAtLeast(16).toUInt()
            } else {
                DROPDOWN_ROW_HEIGHT_PX.toUInt()
            }
            1L
        }
        nativeWidget.onDrawItemCallback = { disPtr ->
            val dis = disPtr.pointed
            val hdc = dis.hDC
            if (hdc != null) {
                val isDark = Win32NativeWindowHost.isEffectivelyDarkTheme()
                val isSelected = (dis.itemState and ODS_SELECTED_FLAG) != 0u
                val isFocus = (dis.itemState and ODS_FOCUS_FLAG) != 0u
                val isComboEdit = (dis.itemState and ODS_COMBOBOXEDIT_FLAG) != 0u
                val isDisabled = (dis.itemState and ODS_DISABLED_FLAG) != 0u || !nativeWidget.effectiveEnabled

                val bgRef = when {
                    isSelected && !isComboEdit -> if (isDark) colorRefRgb(47, 94, 158) else colorRefRgb(0, 120, 212)
                    isDark -> colorRefRgb(42, 42, 48)
                    else -> colorRefRgb(255, 255, 255)
                }
                val fgRef = when {
                    isDisabled -> if (isDark) colorRefRgb(120, 120, 128) else colorRefRgb(150, 150, 158)
                    isSelected && !isComboEdit -> colorRefRgb(255, 255, 255)
                    nativeWidget.hasCustomColors -> nativeWidget.fgColorRef
                    isDark -> colorRefRgb(242, 242, 245)
                    else -> colorRefRgb(20, 20, 24)
                }

                val bgBrush = CreateSolidBrush(bgRef)
                if (bgBrush != null) {
                    FillRect(hdc, dis.rcItem.ptr, bgBrush)
                    DeleteObject(bgBrush)
                }

                val itemIdx = dis.itemID.toInt()
                val text = if (itemIdx in optionsList.indices) optionsList[itemIdx].second else ""
                if (text.isNotEmpty()) {
                    val prevFont = nativeWidget.fontHandle?.let { SelectObject(hdc, it) }
                    SetBkMode(hdc, TRANSPARENT)
                    SetTextColor(hdc, fgRef)
                    memScoped {
                        val textRc = alloc<RECT>()
                        textRc.left = dis.rcItem.left + ITEM_TEXT_PAD_X_PX
                        textRc.top = dis.rcItem.top
                        textRc.right = (dis.rcItem.right - ITEM_TEXT_PAD_X_PX).coerceAtLeast(textRc.left)
                        textRc.bottom = dis.rcItem.bottom
                        val drawFlags = (DT_SINGLELINE or DT_VCENTER or DT_LEFT or DT_END_ELLIPSIS or DT_NOPREFIX).toUInt()
                        DrawTextW(hdc, text, text.length, textRc.ptr, drawFlags)
                    }
                    if (prevFont != null) {
                        SelectObject(hdc, prevFont)
                    }
                }

                if (isFocus && !isDisabled) {
                    DrawFocusRect(hdc, dis.rcItem.ptr)
                }
            }
            1L
        }
    }

    private fun syncOptionsToComboBox() {
        val hwnd = nativeWidget.hwnd ?: return
        updatingControl = true
        try {
            SendMessageW(hwnd, CB_RESETCONTENT.toUInt(), 0uL, 0L)
            for ((_, label) in optionsList) {
                memScoped {
                    SendMessageW(hwnd, CB_ADDSTRING.toUInt(), 0uL, label.wcstr.ptr.toLong())
                }
            }
            syncSelectionToComboBox()
            syncDroppedWidth(hwnd)
        } finally {
            updatingControl = false
        }
    }

    private fun syncSelectionToComboBox() {
        val hwnd = nativeWidget.hwnd ?: return
        updatingControl = true
        try {
            val sel = selectedVal
            val matchIdx = if (sel != null) optionsList.indexOfFirst { it.first == sel } else -1
            SendMessageW(hwnd, CB_SETCURSEL.toUInt(), matchIdx.toLong().toULong(), 0L)
            if (isComboBoxVariant() && matchIdx < 0 && sel != null) {
                Win32RetainedControlSupport.setWindowTextIfChanged(hwnd, sel)
            }
        } finally {
            updatingControl = false
        }
    }

    override fun onVariantChanged(variant: String?) {
        if (nativeWidget.hwnd == null) return
        val isCombo = isComboBoxVariant()
        Win32ControlMessageRouter.replaceChildHwndInPlace(
            handle = nativeWidget,
            owner = this,
            newWin32ClassName = "ComboBox",
            newDwStyle = resolveComboStyle(),
            initialText = if (isCombo) (selectedVal ?: "") else "",
            installSubclass = true,
            isNativeEditTarget = isCombo
        )
        wireCommands()
        syncOptionsToComboBox()
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
        syncComboBoxThemeAndDropdownWidth()
    }

    override fun setOptions(options: List<Pair<String, String>>) {
        super.setOptions(options)
        syncOptionsToComboBox()
    }

    override fun setSelectedValue(value: String?) {
        super.setSelectedValue(value)
        syncSelectionToComboBox()
    }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        InputFocusManager.setEditableInputFocused(focused && isComboBoxVariant(), this)
        Win32RetainedControlSupport.syncOsFocusIfNeeded(this, nativeWidget.hwnd, focused)
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size =
        Size(measureMaxOptionWidthPx(extraW = 48), 32)

    override fun onNativeBoundsChanged(rect: Rect) {
        Win32RetainedControlSupport.onLeafBoundsChanged(nativeWidget, rect)
        val hwnd = nativeWidget.hwnd ?: return
        syncDroppedWidth(hwnd, rect.width)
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
        syncComboBoxThemeAndDropdownWidth()
    }

    override fun dispose() {
        InputFocusManager.setEditableInputFocused(false, this)
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }

    private fun colorRefRgb(r: Int, g: Int, b: Int): UInt =
        (r.coerceIn(0, 255) or (g.coerceIn(0, 255) shl 8) or (b.coerceIn(0, 255) shl 16)).toUInt()

    private companion object {
        private const val CB_SETDROPPEDWIDTH_MSG: UInt = 0x0160u
        private const val CBS_NOINTEGRALHEIGHT_STYLE: Int = 0x0400
        private const val CBS_OWNERDRAWFIXED_STYLE: Int = 0x0010
        private const val CBS_HASSTRINGS_STYLE: Int = 0x0200
        private const val EM_SETMARGINS_MSG: UInt = 0x00D3u
        private const val EC_LEFTMARGIN_FLAG: Int = 0x0001
        private const val EC_RIGHTMARGIN_FLAG: Int = 0x0002
        private const val EDIT_MARGIN_LEFT_PX: Int = 8
        private const val EDIT_MARGIN_RIGHT_PX: Int = 6
        private const val ITEM_TEXT_PAD_X_PX: Int = 8
        private const val DROPDOWN_ROW_HEIGHT_PX: Int = 28
        private const val ODS_SELECTED_FLAG: UInt = 0x0001u
        private const val ODS_DISABLED_FLAG: UInt = 0x0004u
        private const val ODS_FOCUS_FLAG: UInt = 0x0010u
        private const val ODS_COMBOBOXEDIT_FLAG: UInt = 0x1000u
    }
}
