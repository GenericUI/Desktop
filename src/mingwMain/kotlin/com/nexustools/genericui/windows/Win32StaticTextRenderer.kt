@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.widget.DesktopTextNativeImpl
import kotlinx.cinterop.alloc
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import platform.windows.DT_CENTER
import platform.windows.DT_LEFT
import platform.windows.DT_NOPREFIX
import platform.windows.DT_RIGHT
import platform.windows.DT_SINGLELINE
import platform.windows.DT_VCENTER
import platform.windows.DT_WORDBREAK
import platform.windows.DrawTextW
import platform.windows.FillRect
import platform.windows.HDC
import platform.windows.HWND
import platform.windows.RECT
import platform.windows.SelectObject
import platform.windows.SetBkMode
import platform.windows.SetTextColor
import platform.windows.TRANSPARENT

/**
 * Shared GDI renderer for Win32 `"Static"` text labels that honors effective CSS padding insets,
 * horizontal alignment (`SS_LEFT`/`SS_CENTER`/`SS_RIGHT`), single-line vertical centering, and
 * word-wrapped multi-line layout.
 */
internal object Win32StaticTextRenderer {

    private const val SS_TYPEMASK_L: Long = 0x0000001FL
    private var scratchRc: RECT? = null

    fun paintStaticTextToDc(
        entry: Win32HwndHandle,
        hwnd: HWND,
        hdc: HDC,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        isDark: Boolean,
        fillTransparentBgRef: UInt? = null,
        paintBackground: Boolean = true
    ) {
        val textOwner = entry.ownerImpl as? DesktopTextNativeImpl<*> ?: return
        if (w <= 0 || h <= 0) return

        val rc = scratchRc ?: nativeHeap.alloc<RECT>().also { scratchRc = it }
        if (paintBackground) {
            rc.left = x
            rc.top = y
            rc.right = x + w
            rc.bottom = y + h
            if (!entry.isTransparentCtlColor) {
                Win32ControlMessageRouter.obtainCachedSolidBrush(entry.bgColorRef)?.let { brush ->
                    FillRect(hdc, rc.ptr, brush)
                }
            } else if (fillTransparentBgRef != null) {
                Win32ControlMessageRouter.obtainCachedSolidBrush(fillTransparentBgRef)?.let { brush ->
                    FillRect(hdc, rc.ptr, brush)
                }
            }
        }

        val text = textOwner.getText()
        if (text.isEmpty()) return

        val (vpW, vpH) = textOwner.resolveViewportSizePx()
        val pad = textOwner.getEffectivePaddingInsets(vpW.toFloat(), vpH.toFloat())
        val innerL = (x + pad.left.toInt()).coerceIn(x, x + w)
        val innerT = (y + pad.top.toInt()).coerceIn(y, y + h)
        val innerR = (x + w - pad.right.toInt()).coerceIn(innerL, x + w)
        val innerB = (y + h - pad.bottom.toInt()).coerceIn(innerT, y + h)
        if (innerR <= innerL || innerB <= innerT) return

        val fontHandle = entry.fontHandle ?: Win32ControlMessageRouter.resolveUiFontForImpl(textOwner)
        val fgRef = if (entry.hasCustomColors) {
            entry.fgColorRef
        } else if (isDark) {
            Win32DwmUxThemeBridge.colorRefRgb(242, 242, 245)
        } else {
            Win32DwmUxThemeBridge.colorRefRgb(20, 20, 24)
        }
        val alignFlag = when (entry.dwStyle and SS_TYPEMASK_L) {
            1L -> DT_CENTER
            2L -> DT_RIGHT
            else -> DT_LEFT
        }
        val hasNewline = text.contains('\n')
        val singleLineW = if (!hasNewline) {
            Win32RetainedControlSupport.measureTextSize(
                text = text,
                fontHandle = fontHandle,
                maxWidthPx = null,
                extraW = 0,
                extraH = 0,
                minW = 0,
                minH = 0
            ).width
        } else {
            Int.MAX_VALUE
        }
        val flags = if (!hasNewline && singleLineW <= (innerR - innerL)) {
            (DT_SINGLELINE or DT_VCENTER or alignFlag or DT_NOPREFIX).toUInt()
        } else {
            (alignFlag or DT_WORDBREAK or DT_NOPREFIX).toUInt()
        }

        rc.left = innerL
        rc.top = innerT
        rc.right = innerR
        rc.bottom = innerB

        val oldFont = fontHandle?.let { SelectObject(hdc, it) }
        val prevBk = SetBkMode(hdc, TRANSPARENT)
        val prevColor = SetTextColor(hdc, fgRef)
        try {
            DrawTextW(hdc, text, -1, rc.ptr, flags)
        } finally {
            if (prevColor != 0xFFFFFFFFu) SetTextColor(hdc, prevColor)
            if (prevBk != 0) SetBkMode(hdc, prevBk)
            if (oldFont != null) SelectObject(hdc, oldFont)
        }
    }
}
