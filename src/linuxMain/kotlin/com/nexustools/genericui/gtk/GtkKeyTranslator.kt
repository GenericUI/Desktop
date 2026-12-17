@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.linux.LinuxGlibGioBindings
import kotlinx.cinterop.COpaquePointer

/**
 * Unified GDK4 keyval -> canonical [KeyEvent] translator and GTK4 focused-widget text-input detector.
 */
internal object GtkKeyTranslator {

    fun keyvalToName(
        keyval: UInt,
        rawNameOverride: String? = null,
        unicodeOverride: UInt? = null
    ): String {
        val rawName = rawNameOverride ?: (Gtk4DynamicBindings.gdkKeyvalName(keyval) ?: "")
        return when (rawName) {
            "Return", "KP_Enter", "ISO_Enter" -> "Enter"
            "BackSpace" -> "Backspace"
            "Delete", "KP_Delete" -> "Delete"
            "Home", "KP_Home" -> "Home"
            "End", "KP_End" -> "End"
            "Page_Up", "Prior", "KP_Page_Up", "KP_Prior" -> "PageUp"
            "Page_Down", "Next", "KP_Page_Down", "KP_Next" -> "PageDown"
            "Left", "KP_Left" -> "ArrowLeft"
            "Right", "KP_Right" -> "ArrowRight"
            "Up", "KP_Up" -> "ArrowUp"
            "Down", "KP_Down" -> "ArrowDown"
            "Escape" -> "Escape"
            "Tab", "ISO_Left_Tab", "KP_Tab" -> "Tab"
            "space", "KP_Space" -> " "
            else -> {
                if (rawName.length in 2..3 && (rawName[0] == 'F' || rawName[0] == 'f')) {
                    val fnNum = rawName.substring(1).toIntOrNull()
                    if (fnNum != null && fnNum in 1..24) {
                        return "F$fnNum"
                    }
                }
                when (keyval) {
                    0xFF08u -> "Backspace"
                    0xFF09u, 0xFE20u -> "Tab"
                    0xFF0Du, 0xFF8Du -> "Enter"
                    0xFF1Bu -> "Escape"
                    0x0020u, 0xFF80u -> " "
                    0xFF50u -> "Home"
                    0xFF51u -> "ArrowLeft"
                    0xFF52u -> "ArrowUp"
                    0xFF53u -> "ArrowRight"
                    0xFF54u -> "ArrowDown"
                    0xFF55u -> "PageUp"
                    0xFF56u -> "PageDown"
                    0xFF57u -> "End"
                    0xFFFFu -> "Delete"
                    in 0xFFB0u..0xFFB9u -> ('0'.code + (keyval - 0xFFB0u).toInt()).toChar().toString()
                    in 0xFFBEu..0xFFD5u -> "F${(keyval - 0xFFBDu).toInt()}"
                    else -> {
                        val uni = (unicodeOverride ?: Gtk4DynamicBindings.gdkKeyvalToUnicode(keyval)).toInt()
                        if (uni in 0x20..0x7E) {
                            uni.toChar().toString()
                        } else if (uni >= 0x80) {
                            uni.toChar().toString()
                        } else if (keyval in 0x0020u..0x007Eu) {
                            keyval.toInt().toChar().toString()
                        } else {
                            rawName.ifEmpty { "Key_$keyval" }
                        }
                    }
                }
            }
        }
    }

    fun isWidgetEditableTextInput(widget: COpaquePointer?): Boolean {
        if (widget == null) return false
        val tvType = Gtk4DynamicBindings.gtkTextViewGetType()
        if (tvType != 0uL && LinuxGlibGioBindings.typeCheckInstanceIsA(widget, tvType)) {
            return Gtk4DynamicBindings.gtkTextViewGetEditable(widget)
        }
        val editableType = Gtk4DynamicBindings.gtkEditableGetType()
        if (editableType != 0uL && LinuxGlibGioBindings.typeCheckInstanceIsA(widget, editableType)) {
            return Gtk4DynamicBindings.gtkEditableGetEditable(widget)
        }
        val textType = Gtk4DynamicBindings.gtkTextGetType()
        if (textType != 0uL && LinuxGlibGioBindings.typeCheckInstanceIsA(widget, textType)) {
            return true
        }
        val entryType = Gtk4DynamicBindings.gtkEntryGetType()
        if (entryType != 0uL && LinuxGlibGioBindings.typeCheckInstanceIsA(widget, entryType)) {
            return true
        }
        val searchEntryType = Gtk4DynamicBindings.gtkSearchEntryGetType()
        if (searchEntryType != 0uL && LinuxGlibGioBindings.typeCheckInstanceIsA(widget, searchEntryType)) {
            return true
        }
        val passwordEntryType = Gtk4DynamicBindings.gtkPasswordEntryGetType()
        if (passwordEntryType != 0uL && LinuxGlibGioBindings.typeCheckInstanceIsA(widget, passwordEntryType)) {
            return true
        }
        return false
    }

    fun isWindowFocusTextInput(gtkWindow: COpaquePointer?): Boolean {
        val focused = gtkWindow?.let { Gtk4DynamicBindings.gtkWindowGetFocus(it) } ?: return false
        return isWidgetEditableTextInput(focused)
    }

    fun translate(
        keyval: UInt,
        keycode: UInt,
        state: UInt,
        isTargetTextInput: Boolean,
        isRepeat: Boolean = false,
        rawNameOverride: String? = null,
        unicodeOverride: UInt? = null
    ): KeyEvent {
        val rawName = rawNameOverride ?: (Gtk4DynamicBindings.gdkKeyvalName(keyval) ?: "")
        val keyName = keyvalToName(keyval, rawNameOverride = rawName, unicodeOverride = unicodeOverride)
        return KeyEvent(
            key = keyName,
            code = rawName.ifEmpty { keyName },
            keyCode = keycode.toInt(),
            shiftKey = (state and Gtk4DynamicBindings.GDK_SHIFT_MASK) != 0u,
            ctrlKey = (state and Gtk4DynamicBindings.GDK_CONTROL_MASK) != 0u,
            altKey = (state and Gtk4DynamicBindings.GDK_ALT_MASK) != 0u,
            metaKey = (state and Gtk4DynamicBindings.GDK_SUPER_MASK) != 0u,
            isRepeat = isRepeat,
            isTargetTextInput = isTargetTextInput
        )
    }
}
