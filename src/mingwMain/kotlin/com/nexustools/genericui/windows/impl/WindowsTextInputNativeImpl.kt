@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.desktop.widget.DesktopTextInputNativeImpl
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.windows.Win32ControlMessageRouter
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.wcstr
import platform.windows.CreateSolidBrush
import platform.windows.CreateWindowExW
import platform.windows.DTN_DATETIMECHANGE
import platform.windows.DTS_SHORTDATECENTURYFORMAT
import platform.windows.DTS_TIMEFORMAT
import platform.windows.DeleteObject
import platform.windows.DestroyWindow
import platform.windows.DefSubclassProc
import platform.windows.EM_SETCUEBANNER
import platform.windows.EM_SETPASSWORDCHAR
import platform.windows.EM_SETREADONLY
import platform.windows.EN_CHANGE
import platform.windows.ES_AUTOHSCROLL
import platform.windows.ES_AUTOVSCROLL
import platform.windows.ES_MULTILINE
import platform.windows.ES_NUMBER
import platform.windows.ES_PASSWORD
import platform.windows.ES_READONLY
import platform.windows.ES_WANTRETURN
import platform.windows.ExcludeClipRect
import platform.windows.FillRect
import platform.windows.FrameRect
import platform.windows.GDT_VALID
import platform.windows.GetDC
import platform.windows.GetModuleHandleW
import platform.windows.GetTextMetricsW
import platform.windows.GetWindowDC
import platform.windows.GetWindowRect
import platform.windows.HDC
import platform.windows.HDC__
import platform.windows.HFONT__
import platform.windows.HWND
import platform.windows.IsWindow
import platform.windows.NCCALCSIZE_PARAMS
import platform.windows.NMDATETIMECHANGE
import platform.windows.RECT
import platform.windows.RDW_FRAME
import platform.windows.RDW_INVALIDATE
import platform.windows.RedrawWindow
import platform.windows.ReleaseDC
import platform.windows.SWP_FRAMECHANGED
import platform.windows.SWP_NOACTIVATE
import platform.windows.SWP_NOMOVE
import platform.windows.SWP_NOSIZE
import platform.windows.SWP_NOZORDER
import platform.windows.SelectObject
import platform.windows.SendMessageW
import platform.windows.SetWindowPos
import platform.windows.TEXTMETRICW
import platform.windows.UDM_GETPOS32
import platform.windows.UDM_SETBUDDY
import platform.windows.UDM_SETPOS32
import platform.windows.UDM_SETRANGE32
import platform.windows.UDS_ALIGNRIGHT
import platform.windows.UDS_ARROWKEYS
import platform.windows.UDS_SETBUDDYINT
import platform.windows.VK_RETURN
import platform.windows.WM_GETFONT
import platform.windows.WM_KEYDOWN
import platform.windows.WS_BORDER
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_TABSTOP
import platform.windows.WS_VISIBLE
import platform.windows.WS_VSCROLL

/**
 * Retained Win32 ComCtl32 text/input control adapting seamlessly across variants:
 * - Default `TextField` / `SearchField` / `PasswordField`: `"Edit"` (`ES_AUTOHSCROLL`, `ES_PASSWORD`, `EM_SETCUEBANNER`)
 * - `TextArea`: `"Edit"` (`ES_MULTILINE | WS_VSCROLL`)
 * - `NumberField`: `"Edit"` (`ES_NUMBER`) paired with `"msctls_updown32"` buddy spinner (`UDM_SETBUDDY`)
 * - `DatePicker` / `TimePicker`: `"SysDateTimePick32"` (`DTS_SHORTDATECENTURYFORMAT` / `DTS_TIMEFORMAT`)
 * - `ColorPicker`: `"GenericUIColorPickerW"` (`ChooseColorW`)
 */
internal class WindowsTextInputNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("Edit"),
    multiline: Boolean = false
) : DesktopTextInputNativeImpl<Win32HwndHandle>(widget, multiline) {

    private var updating: Boolean = false
    private var inFrameChangedSync: Boolean = false

    init {
        nativeWidget.attributes["nativeImpl"] = this
        createControlForActiveVariant(replaceExisting = false)
    }

    private fun resolveVariantKind(): String {
        val v = resolveControlVariant()?.lowercase()
        val inputType = (nativeWidget.attributes["inputType"] as? String)?.lowercase()
        return when {
            v == "color" || inputType == "color" -> "color"
            v == "time" || inputType == "time" -> "time"
            v == "date" || inputType == "date" || inputType == "datetime-local" -> "date"
            v == "number" || inputType == "number" -> "number"
            multilineState || v == "textarea" -> "textarea"
            passwordModeState || v == "password" || inputType == "password" -> "password"
            else -> "text"
        }
    }

    private fun createControlForActiveVariant(replaceExisting: Boolean) {
        val kind = resolveVariantKind()
        if (replaceExisting) {
            nativeWidget.buddyHwnd?.let { oldBuddy ->
                Win32ControlMessageRouter.unregisterEntryHwnd(oldBuddy)
                if (IsWindow(oldBuddy) != 0) DestroyWindow(oldBuddy)
                nativeWidget.buddyHwnd = null
            }
            nativeWidget.customPaintCallback = null
            setOnClick(null)
        }

        val win32Class: String
        val style: Int
        val installSub: Boolean
        val isEdit: Boolean
        when (kind) {
            "color" -> {
                win32Class = "GenericUIColorPickerW"
                style = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_CLIPSIBLINGS
                installSub = false
                isEdit = false
            }
            "date", "time" -> {
                win32Class = "SysDateTimePick32"
                style = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_CLIPSIBLINGS or
                    if (kind == "time") DTS_TIMEFORMAT else DTS_SHORTDATECENTURYFORMAT
                installSub = true
                isEdit = false
            }
            "textarea" -> {
                win32Class = "Edit"
                style = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_BORDER or WS_VSCROLL or
                    WS_CLIPSIBLINGS or ES_MULTILINE or ES_AUTOVSCROLL or ES_WANTRETURN or
                    (if (readOnlyState) ES_READONLY else 0)
                installSub = true
                isEdit = true
            }
            "number" -> {
                win32Class = "Edit"
                style = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_BORDER or
                    WS_CLIPSIBLINGS or ES_AUTOHSCROLL or ES_NUMBER or
                    (if (readOnlyState) ES_READONLY else 0)
                installSub = true
                isEdit = true
            }
            "password" -> {
                win32Class = "Edit"
                style = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_BORDER or
                    WS_CLIPSIBLINGS or ES_AUTOHSCROLL or ES_PASSWORD or
                    (if (readOnlyState) ES_READONLY else 0)
                installSub = true
                isEdit = true
            }
            else -> {
                win32Class = "Edit"
                style = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_BORDER or
                    WS_CLIPSIBLINGS or ES_AUTOHSCROLL or
                    (if (readOnlyState) ES_READONLY else 0)
                installSub = true
                isEdit = true
            }
        }

        val initialWin32Text = when {
            !isEdit -> ""
            kind == "textarea" -> normalizeToWin32Multiline(textValue)
            else -> textValue
        }
        val hwnd = if (replaceExisting) {
            Win32ControlMessageRouter.replaceChildHwndInPlace(
                handle = nativeWidget,
                owner = this,
                newWin32ClassName = win32Class,
                newDwStyle = style,
                initialText = initialWin32Text,
                installSubclass = installSub,
                isNativeEditTarget = isEdit
            )
        } else {
            Win32ControlMessageRouter.createChildHwnd(
                handle = nativeWidget,
                owner = this,
                win32ClassName = win32Class,
                dwStyle = style,
                initialText = initialWin32Text,
                initialWidth = 180,
                initialHeight = if (kind == "textarea") 96 else 30,
                installSubclass = installSub,
                isNativeEditTarget = isEdit
            )
        }

        if (kind == "number") {
            val parentForBuddy = nativeWidget.parentHwnd ?: Win32ControlMessageRouter.getOrCreateParkingHwnd()
            val hInst = GetModuleHandleW(null)
            val buddy = CreateWindowExW(
                0u,
                "msctls_updown32",
                null,
                (WS_CHILD or WS_VISIBLE or WS_CLIPSIBLINGS or UDS_SETBUDDYINT or UDS_ALIGNRIGHT or UDS_ARROWKEYS).toUInt(),
                0,
                0,
                18,
                30,
                parentForBuddy,
                null,
                hInst,
                null
            )
            if (buddy != null) {
                nativeWidget.buddyHwnd = buddy
                SendMessageW(buddy, UDM_SETBUDDY.toUInt(), hwnd.toLong().toULong(), 0L)
                SendMessageW(buddy, UDM_SETRANGE32.toUInt(), Int.MIN_VALUE.toLong().toULong(), Int.MAX_VALUE.toLong())
                val num = textValue.toIntOrNull() ?: 0
                SendMessageW(buddy, UDM_SETPOS32.toUInt(), 0uL, num.toLong())
            }
        }

        wireVariantCallbacks(kind)
        if (kind == "date" || kind == "time") {
            WindowsDateTimePickerNativeImpl.applyDateTextToControl(hwnd, textValue, kind == "time")
        } else if (isEdit) {
            applyCueBanner()
            if (kind == "password") {
                SendMessageW(hwnd, EM_SETPASSWORDCHAR.toUInt(), 0x25CFuL, 0L)
            }
        }
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
        if (isEdit && kind != "textarea") {
            applySingleLineEditMargins(hwnd)
            triggerFrameChanged(hwnd)
        }
    }

    private fun wireVariantCallbacks(kind: String) {
        when (kind) {
            "color" -> {
                nativeWidget.customPaintCallback = { h, hdc, w, hgt ->
                    WindowsColorPickerNativeImpl.paintColorSwatchControl(h, hdc, w, hgt, textValue, nativeWidget)
                }
                setOnClick {
                    val chosen = WindowsColorPickerNativeImpl.openWin32ChooseColor(
                        nativeWidget.hwnd ?: Win32NativeWindowHost.activeHwnd,
                        textValue
                    )
                    if (chosen != null && chosen != textValue) {
                        setValue(chosen)
                        onValueChangedListener?.invoke(chosen)
                    }
                }
            }
            "date", "time" -> {
                nativeWidget.onNotifyCallback = { code, nmhdrPtr ->
                    if (!updating && code == DTN_DATETIMECHANGE.toUInt()) {
                        val info = nmhdrPtr.reinterpret<NMDATETIMECHANGE>().pointed
                        if (info.dwFlags == GDT_VALID.toUInt()) {
                            val formatted = WindowsDateTimePickerNativeImpl.formatSystemTime(info.st, kind == "time")
                            if (textValue != formatted) {
                                textValue = formatted
                                nativeWidget.attributes["value"] = formatted
                                onValueChangedListener?.invoke(formatted)
                            }
                        }
                        0L
                    } else {
                        null
                    }
                }
            }
            else -> {
                nativeWidget.onCommandCallback = { notifyCode, _, _ ->
                    if (!updating && notifyCode == EN_CHANGE) {
                        val raw = Win32RetainedControlSupport.readWindowText(nativeWidget.hwnd)
                        val cur = if (resolveVariantKind() == "textarea") {
                            normalizeFromWin32Multiline(raw)
                        } else {
                            raw
                        }
                        if (textValue != cur) {
                            textValue = cur
                            nativeWidget.attributes["value"] = cur
                            onValueChangedListener?.invoke(cur)
                        }
                    }
                }
                nativeWidget.customMessageCallback = { hwnd, msg, wParam, lParam ->
                    val msgInt = msg.toInt()
                    val isSingleLineEdit = !multilineState && resolveVariantKind() != "textarea"
                    if (isSingleLineEdit && msgInt == WM_KEYDOWN && (wParam and 0xFFFFuL).toInt() == VK_RETURN) {
                        onSubmitListener?.invoke(textValue)
                        0L
                    } else if (isSingleLineEdit && msgInt == WM_NCCALCSIZE_MSG && lParam != 0L) {
                        val rcPtr = if (wParam != 0uL) {
                            lParam.toCPointer<NCCALCSIZE_PARAMS>()?.pointed?.rgrc
                        } else {
                            lParam.toCPointer<RECT>()
                        }
                        if (rcPtr != null) {
                            val rc = rcPtr.pointed
                            val border = BORDER_INSET_PX
                            val windowH = (rc.bottom - rc.top).coerceAtLeast(0)
                            val (topPad, bottomPad) = computeSingleLineEditVerticalPads(hwnd, windowH)
                            rc.left += border
                            rc.right = (rc.right - border).coerceAtLeast(rc.left)
                            rc.top += border + topPad
                            rc.bottom = (rc.bottom - border - bottomPad).coerceAtLeast(rc.top)
                            0L
                        } else {
                            null
                        }
                    } else if (isSingleLineEdit && msgInt == WM_NCPAINT_MSG) {
                        paintSingleLineEditNonClient(hwnd)
                        0L
                    } else if (isSingleLineEdit && (msgInt == WM_SETFONT_MSG || msgInt == WM_THEMECHANGED_MSG)) {
                        val res = DefSubclassProc(hwnd, msg, wParam, lParam)
                        if (!inFrameChangedSync) {
                            inFrameChangedSync = true
                            try {
                                applySingleLineEditMargins(hwnd)
                                triggerFrameChanged(hwnd)
                                RedrawWindow(hwnd, null, null, (RDW_FRAME or RDW_INVALIDATE).toUInt())
                            } finally {
                                inFrameChangedSync = false
                            }
                        }
                        res
                    } else if (isSingleLineEdit && msgInt == WM_PRINT_MSG && (lParam and PRF_NONCLIENT_FLAG) != 0L) {
                        val res = DefSubclassProc(hwnd, msg, wParam, lParam)
                        val targetHdc = wParam.toLong().toCPointer<HDC__>()
                        if (targetHdc != null) {
                            paintSingleLineEditNonClientToDc(hwnd, targetHdc)
                        }
                        res
                    } else {
                        null
                    }
                }
            }
        }
    }

    private fun applyCueBanner() {
        val hwnd = nativeWidget.hwnd ?: return
        if (nativeWidget.actualWin32ClassName != "Edit") return
        memScoped {
            SendMessageW(hwnd, EM_SETCUEBANNER.toUInt(), 1uL, placeholderText.wcstr.ptr.toLong())
        }
    }

    private fun applySingleLineEditMargins(hwnd: HWND) {
        if (multilineState || nativeWidget.actualWin32ClassName != "Edit" || IsWindow(hwnd) == 0) return
        val padding = getEffectivePaddingInsets()
        val leftPx = if (padding.left > 0) padding.left else EDIT_MARGIN_LEFT_PX
        val rightPx = if (padding.right > 0) padding.right else EDIT_MARGIN_RIGHT_PX
        val margins = (rightPx shl 16) or (leftPx and 0xFFFF)
        SendMessageW(
            hwnd,
            EM_SETMARGINS_MSG,
            (EC_LEFTMARGIN_FLAG or EC_RIGHTMARGIN_FLAG).toULong(),
            margins.toLong()
        )
    }

    private fun triggerFrameChanged(hwnd: HWND) {
        if (IsWindow(hwnd) == 0) return
        SetWindowPos(
            hwnd,
            null,
            0,
            0,
            0,
            0,
            (SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED).toUInt()
        )
    }

    private fun measureSingleLineFontHeight(hwnd: HWND): Int {
        val hdc = GetDC(hwnd) ?: return 16
        return try {
            val activeFont = nativeWidget.fontHandle
                ?: SendMessageW(hwnd, WM_GETFONT.toUInt(), 0uL, 0L).takeIf { it != 0L }?.toCPointer<HFONT__>()
            val prevFont = activeFont?.let { SelectObject(hdc, it) }
            val lineH = memScoped {
                val tm = alloc<TEXTMETRICW>()
                if (GetTextMetricsW(hdc, tm.ptr) != 0) tm.tmHeight else 16
            }
            if (prevFont != null) {
                SelectObject(hdc, prevFont)
            }
            lineH.coerceAtLeast(10)
        } finally {
            ReleaseDC(hwnd, hdc)
        }
    }

    private fun computeSingleLineEditVerticalPads(hwnd: HWND, windowH: Int): Pair<Int, Int> {
        val lineH = measureSingleLineFontHeight(hwnd)
        val availH = (windowH - BORDER_INSET_PX * 2).coerceAtLeast(0)
        val topPad = ((availH - lineH + 1) / 2).coerceAtLeast(0)
        val bottomPad = (availH - lineH - topPad).coerceAtLeast(0)
        return topPad to bottomPad
    }

    private fun paintSingleLineEditNonClient(hwnd: HWND) {
        val hdc = GetWindowDC(hwnd) ?: return
        try {
            paintSingleLineEditNonClientToDc(hwnd, hdc)
        } finally {
            ReleaseDC(hwnd, hdc)
        }
    }

    private fun paintSingleLineEditNonClientToDc(hwnd: HWND, hdc: HDC) {
        memScoped {
            val wRc = alloc<RECT>()
            if (GetWindowRect(hwnd, wRc.ptr) == 0) return
            val w = (wRc.right - wRc.left).coerceAtLeast(0)
            val h = (wRc.bottom - wRc.top).coerceAtLeast(0)
            if (w == 0 || h == 0) return

            val border = BORDER_INSET_PX
            val (topPad, bottomPad) = computeSingleLineEditVerticalPads(hwnd, h)

            val fullRc = alloc<RECT>()
            fullRc.left = 0
            fullRc.top = 0
            fullRc.right = w
            fullRc.bottom = h

            val dark = Win32NativeWindowHost.isEffectivelyDarkTheme()
            val bgRef = if (nativeWidget.hasCustomColors && !nativeWidget.isTransparentCtlColor) {
                nativeWidget.bgColorRef
            } else if (dark) {
                colorRefRgb(34, 34, 40)
            } else {
                colorRefRgb(255, 255, 255)
            }
            val borderRef = if (dark) colorRefRgb(78, 78, 90) else colorRefRgb(190, 194, 202)

            // Exclude the inset client rect so we only paint the border & vertical padding band.
            ExcludeClipRect(
                hdc,
                border,
                border + topPad,
                (w - border).coerceAtLeast(border),
                (h - border - bottomPad).coerceAtLeast(border + topPad)
            )
            val bgBrush = CreateSolidBrush(bgRef)
            if (bgBrush != null) {
                FillRect(hdc, fullRc.ptr, bgBrush)
                DeleteObject(bgBrush)
            }
            val borderBrush = CreateSolidBrush(borderRef)
            if (borderBrush != null) {
                FrameRect(hdc, fullRc.ptr, borderBrush)
                DeleteObject(borderBrush)
            }
        }
    }

    override fun onVariantChanged(variant: String?) {
        if (nativeWidget.hwnd == null) return
        createControlForActiveVariant(replaceExisting = true)
    }

    override fun setValue(value: String) {
        super.setValue(value)
        updating = true
        try {
            val hwnd = nativeWidget.hwnd
            when (resolveVariantKind()) {
                "date" -> WindowsDateTimePickerNativeImpl.applyDateTextToControl(hwnd, value, false)
                "time" -> WindowsDateTimePickerNativeImpl.applyDateTextToControl(hwnd, value, true)
                "color" -> hwnd?.let { platform.windows.InvalidateRect(it, null, 0) }
                "number" -> {
                    Win32RetainedControlSupport.setWindowTextIfChanged(hwnd, value)
                    nativeWidget.buddyHwnd?.let { b ->
                        value.toIntOrNull()?.let { SendMessageW(b, UDM_SETPOS32.toUInt(), 0uL, it.toLong()) }
                    }
                }
                "textarea" -> Win32RetainedControlSupport.setWindowTextIfChanged(hwnd, normalizeToWin32Multiline(value))
                else -> Win32RetainedControlSupport.setWindowTextIfChanged(hwnd, value)
            }
        } finally {
            updating = false
        }
    }

    private fun normalizeToWin32Multiline(value: String): String =
        value.replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\r\n")

    private fun normalizeFromWin32Multiline(value: String): String =
        value.replace("\r\n", "\n").replace("\r", "\n")

    override fun setPlaceholder(placeholder: String) {
        super.setPlaceholder(placeholder)
        applyCueBanner()
    }

    override fun setReadOnly(readOnly: Boolean) {
        super.setReadOnly(readOnly)
        if (nativeWidget.actualWin32ClassName == "Edit") {
            nativeWidget.hwnd?.let { SendMessageW(it, EM_SETREADONLY.toUInt(), if (readOnly) 1uL else 0uL, 0L) }
        }
    }

    override fun setPasswordMode(password: Boolean) {
        val prev = passwordModeState
        super.setPasswordMode(password)
        if (prev != password && nativeWidget.hwnd != null) {
            if (nativeWidget.actualWin32ClassName == "Edit") {
                SendMessageW(
                    nativeWidget.hwnd,
                    EM_SETPASSWORDCHAR.toUInt(),
                    if (password) 0x25CFuL else 0uL,
                    0L
                )
                nativeWidget.hwnd?.let { platform.windows.InvalidateRect(it, null, 0) }
            }
        }
    }

    override fun setMultiline(multiline: Boolean) {
        val prev = multilineState
        super.setMultiline(multiline)
        if (prev != multiline && nativeWidget.hwnd != null) {
            createControlForActiveVariant(replaceExisting = true)
        }
    }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        InputFocusManager.setEditableInputFocused(focused && nativeWidget.isNativeEditTarget, this)
        Win32RetainedControlSupport.syncOsFocusIfNeeded(this, nativeWidget.hwnd, focused)
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size =
        when (resolveVariantKind()) {
            "textarea" -> Size(260, 88)
            "color" -> Size(104, 32)
            "date", "time" -> Size(156, 32)
            else -> Size(180, 32)
        }

    override fun onNativeBoundsChanged(rect: Rect) {
        Win32RetainedControlSupport.onLeafBoundsChanged(nativeWidget, rect)
        val hwnd = nativeWidget.hwnd
        if (hwnd != null && !multilineState && resolveVariantKind() != "textarea") {
            applySingleLineEditMargins(hwnd)
            triggerFrameChanged(hwnd)
        }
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
        val hwnd = nativeWidget.hwnd
        if (hwnd != null && !multilineState && resolveVariantKind() != "textarea") {
            applySingleLineEditMargins(hwnd)
            triggerFrameChanged(hwnd)
        }
    }

    override fun dispose() {
        InputFocusManager.setEditableInputFocused(false, this)
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }

    private fun colorRefRgb(r: Int, g: Int, b: Int): UInt =
        (r.coerceIn(0, 255) or (g.coerceIn(0, 255) shl 8) or (b.coerceIn(0, 255) shl 16)).toUInt()

    private companion object {
        private const val EM_SETMARGINS_MSG: UInt = 0x00D3u
        private const val EC_LEFTMARGIN_FLAG: Int = 0x0001
        private const val EC_RIGHTMARGIN_FLAG: Int = 0x0002
        private const val EDIT_MARGIN_LEFT_PX: Int = 8
        private const val EDIT_MARGIN_RIGHT_PX: Int = 6
        private const val BORDER_INSET_PX: Int = 1
        private const val WM_SETFONT_MSG: Int = 0x0030
        private const val WM_NCCALCSIZE_MSG: Int = 0x0083
        private const val WM_NCPAINT_MSG: Int = 0x0085
        private const val WM_PRINT_MSG: Int = 0x0317
        private const val WM_THEMECHANGED_MSG: Int = 0x031A
        private const val PRF_NONCLIENT_FLAG: Long = 0x00000002L
    }
}
