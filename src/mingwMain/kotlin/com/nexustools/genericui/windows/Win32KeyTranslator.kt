@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import platform.windows.GetClassNameW
import platform.windows.GetKeyState
import platform.windows.HWND
import platform.windows.IsWindow
import platform.windows.LPARAM
import platform.windows.VK_CONTROL
import platform.windows.VK_LWIN
import platform.windows.VK_MENU
import platform.windows.VK_RWIN
import platform.windows.VK_SHIFT

/**
 * Unified Win32 virtual-key (`VK_*`) -> canonical [KeyEvent] translator, text-input HWND
 * classifier, and `WM_SYSCHAR`/`WM_MENUCHAR` beep suppressor for consumed `WM_SYSKEYDOWN` shortcuts.
 */
internal object Win32KeyTranslator {

    private val lock = KNodePlatformLock()
    private val suppressedSysCharHwnds = HashSet<Long>(8)
    private val suppressedMenuCharHwnds = HashSet<Long>(8)

    fun virtualKeyToName(vk: Int): String = when (vk) {
        0x08 -> "Backspace"
        0x09 -> "Tab"
        0x0D -> "Enter"
        0x10 -> "Shift"
        0x11 -> "Control"
        0x12 -> "Alt"
        0x13 -> "Pause"
        0x14 -> "CapsLock"
        0x1B -> "Escape"
        0x20 -> " "
        0x21 -> "PageUp"
        0x22 -> "PageDown"
        0x23 -> "End"
        0x24 -> "Home"
        0x25 -> "ArrowLeft"
        0x26 -> "ArrowUp"
        0x27 -> "ArrowRight"
        0x28 -> "ArrowDown"
        0x2D -> "Insert"
        0x2E -> "Delete"
        0x5B, 0x5C -> "Meta"
        in 0x30..0x39 -> vk.toChar().toString()
        in 0x41..0x5A -> vk.toChar().lowercase()
        in 0x60..0x69 -> ('0'.code + (vk - 0x60)).toChar().toString()
        0x6A -> "*"
        0x6B -> "+"
        0x6D -> "-"
        0x6E -> "."
        0x6F -> "/"
        in 0x70..0x87 -> "F${vk - 0x6F}"
        0xBA -> ";"
        0xBB -> "="
        0xBC -> ","
        0xBD -> "-"
        0xBE -> "."
        0xBF -> "/"
        0xC0 -> "`"
        0xDB -> "["
        0xDC -> "\\"
        0xDD -> "]"
        0xDE -> "'"
        else -> "Key$vk"
    }

    fun virtualKeyToCode(vk: Int, keyName: String = virtualKeyToName(vk)): String = when (vk) {
        in 0x30..0x39 -> "Digit${vk.toChar()}"
        in 0x41..0x5A -> "Key${vk.toChar().uppercaseChar()}"
        0x20 -> "Space"
        else -> keyName
    }

    fun isHwndTextInput(hwnd: HWND?): Boolean {
        if (hwnd == null || IsWindow(hwnd) == 0) return false
        if (Win32ControlMessageRouter.resolveEntry(hwnd)?.isNativeEditTarget == true) {
            return true
        }
        val className = memScoped {
            val buf = allocArray<UShortVar>(64)
            val len = GetClassNameW(hwnd, buf, 64)
            if (len > 0) buf.toKString() else ""
        }
        return className.equals("Edit", ignoreCase = true) ||
            className.equals("RichEdit20W", ignoreCase = true) ||
            className.equals("RICHEDIT50W", ignoreCase = true) ||
            className.equals("RichEditD2DPT", ignoreCase = true)
    }

    private fun isVkDown(vk: Int): Boolean = (GetKeyState(vk).toInt() and 0x8000) != 0

    fun translate(
        vk: Int,
        lParam: LPARAM = 0L,
        isTargetTextInput: Boolean = false,
        isKeyDown: Boolean = true,
        shiftDownOverride: Boolean? = null,
        ctrlDownOverride: Boolean? = null,
        altDownOverride: Boolean? = null,
        metaDownOverride: Boolean? = null
    ): KeyEvent {
        val keyName = virtualKeyToName(vk)
        val lParamLong = lParam.toLong()
        val shiftKey = shiftDownOverride ?: isVkDown(VK_SHIFT)
        val ctrlKey = ctrlDownOverride ?: isVkDown(VK_CONTROL)
        val altKey = altDownOverride ?: (isVkDown(VK_MENU) || (lParamLong and 0x20000000L) != 0L)
        val metaKey = metaDownOverride ?: (isVkDown(VK_LWIN) || isVkDown(VK_RWIN))
        val isRepeat = isKeyDown && (lParamLong and 0x40000000L) != 0L
        return KeyEvent(
            key = keyName,
            code = virtualKeyToCode(vk, keyName),
            keyCode = vk,
            shiftKey = shiftKey,
            ctrlKey = ctrlKey,
            altKey = altKey,
            metaKey = metaKey,
            isRepeat = isRepeat,
            isTargetTextInput = isTargetTextInput
        )
    }

    fun markSuppressedSysChar(hwnd: HWND?, rootHwnd: HWND? = null) {
        lock.withLock {
            hwnd?.let {
                val h = it.toLong()
                suppressedSysCharHwnds.add(h)
                suppressedMenuCharHwnds.add(h)
            }
            rootHwnd?.let {
                suppressedMenuCharHwnds.add(it.toLong())
            }
        }
    }

    fun consumeSuppressedSysChar(hwnd: HWND?): Boolean {
        val h = hwnd?.toLong() ?: return false
        return lock.withLock {
            suppressedSysCharHwnds.remove(h)
        }
    }

    fun consumeSuppressedMenuChar(hwnd: HWND?): Boolean {
        val h = hwnd?.toLong() ?: return false
        return lock.withLock {
            suppressedMenuCharHwnds.remove(h)
        }
    }

    fun clearSuppressedSysChar(hwnd: HWND?, rootHwnd: HWND? = null) {
        lock.withLock {
            hwnd?.let {
                val h = it.toLong()
                suppressedSysCharHwnds.remove(h)
                suppressedMenuCharHwnds.remove(h)
            }
            rootHwnd?.let {
                suppressedMenuCharHwnds.remove(it.toLong())
            }
        }
    }
}
