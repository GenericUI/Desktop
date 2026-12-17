package com.nexustools.genericui.swing

import com.nexustools.genericui.event.KeyEvent
import java.awt.Component
import java.awt.event.InputEvent
import java.awt.event.KeyEvent as AwtKeyEvent
import javax.swing.text.JTextComponent

/**
 * Translates AWT/Swing [AwtKeyEvent] instances into canonical GenericUI [KeyEvent] payloads.
 */
internal object SwingKeyTranslator {

    fun isEditableTextInputComponent(comp: Component?): Boolean =
        comp is JTextComponent && comp.isEditable

    fun mapKeyName(e: AwtKeyEvent): String {
        val code = e.keyCode
        val hasCtrlOrAltOrMeta = e.isControlDown || e.isAltDown || e.isMetaDown
        val printableChar = e.keyChar.takeIf { it != AwtKeyEvent.CHAR_UNDEFINED && !it.isISOControl() }
        return when (code) {
            AwtKeyEvent.VK_ENTER -> "Enter"
            AwtKeyEvent.VK_TAB -> "Tab"
            AwtKeyEvent.VK_SPACE -> " "
            AwtKeyEvent.VK_BACK_SPACE -> "Backspace"
            AwtKeyEvent.VK_ESCAPE -> "Escape"
            AwtKeyEvent.VK_DELETE -> "Delete"
            AwtKeyEvent.VK_HOME -> "Home"
            AwtKeyEvent.VK_END -> "End"
            AwtKeyEvent.VK_PAGE_UP -> "PageUp"
            AwtKeyEvent.VK_PAGE_DOWN -> "PageDown"
            AwtKeyEvent.VK_LEFT, AwtKeyEvent.VK_KP_LEFT -> "ArrowLeft"
            AwtKeyEvent.VK_RIGHT, AwtKeyEvent.VK_KP_RIGHT -> "ArrowRight"
            AwtKeyEvent.VK_UP, AwtKeyEvent.VK_KP_UP -> "ArrowUp"
            AwtKeyEvent.VK_DOWN, AwtKeyEvent.VK_KP_DOWN -> "ArrowDown"
            in AwtKeyEvent.VK_F1..AwtKeyEvent.VK_F12 -> "F${code - AwtKeyEvent.VK_F1 + 1}"
            in AwtKeyEvent.VK_F13..AwtKeyEvent.VK_F24 -> "F${code - AwtKeyEvent.VK_F13 + 13}"
            in AwtKeyEvent.VK_A..AwtKeyEvent.VK_Z -> {
                val base = ('a'.code + (code - AwtKeyEvent.VK_A)).toChar()
                if (e.isShiftDown) base.uppercaseChar().toString() else base.toString()
            }
            in AwtKeyEvent.VK_0..AwtKeyEvent.VK_9 -> {
                if (!hasCtrlOrAltOrMeta && printableChar != null) {
                    printableChar.toString()
                } else {
                    ('0'.code + (code - AwtKeyEvent.VK_0)).toChar().toString()
                }
            }
            in AwtKeyEvent.VK_NUMPAD0..AwtKeyEvent.VK_NUMPAD9 ->
                ('0'.code + (code - AwtKeyEvent.VK_NUMPAD0)).toChar().toString()
            AwtKeyEvent.VK_COMMA -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else ","
            AwtKeyEvent.VK_PERIOD -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "."
            AwtKeyEvent.VK_SLASH -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "/"
            AwtKeyEvent.VK_BACK_SLASH -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "\\"
            AwtKeyEvent.VK_SEMICOLON -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else ";"
            AwtKeyEvent.VK_EQUALS -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "="
            AwtKeyEvent.VK_MINUS -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "-"
            AwtKeyEvent.VK_OPEN_BRACKET -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "["
            AwtKeyEvent.VK_CLOSE_BRACKET -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "]"
            AwtKeyEvent.VK_QUOTE -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "'"
            AwtKeyEvent.VK_BACK_QUOTE -> if (!hasCtrlOrAltOrMeta && printableChar != null) printableChar.toString() else "`"
            AwtKeyEvent.VK_PLUS, AwtKeyEvent.VK_ADD -> "+"
            AwtKeyEvent.VK_SUBTRACT -> "-"
            AwtKeyEvent.VK_MULTIPLY -> "*"
            AwtKeyEvent.VK_DIVIDE -> "/"
            AwtKeyEvent.VK_DECIMAL -> "."
            AwtKeyEvent.VK_SHIFT -> "Shift"
            AwtKeyEvent.VK_CONTROL -> "Control"
            AwtKeyEvent.VK_ALT -> "Alt"
            AwtKeyEvent.VK_META -> "Meta"
            else -> {
                val raw = printableChar?.toString() ?: AwtKeyEvent.getKeyText(code)
                KeyEvent.normalizeKeyName(raw).ifEmpty { "Unidentified" }
            }
        }
    }

    fun toKeyEvent(
        e: AwtKeyEvent,
        isRepeat: Boolean = false,
        isTargetTextInput: Boolean = isEditableTextInputComponent(e.component)
    ): KeyEvent {
        val keyStr = mapKeyName(e)
        val mods = e.modifiersEx
        return KeyEvent(
            key = keyStr,
            code = keyStr,
            keyCode = e.keyCode,
            shiftKey = (mods and InputEvent.SHIFT_DOWN_MASK) != 0 || e.isShiftDown,
            ctrlKey = (mods and InputEvent.CTRL_DOWN_MASK) != 0 || e.isControlDown,
            altKey = (mods and InputEvent.ALT_DOWN_MASK) != 0 || e.isAltDown,
            metaKey = (mods and InputEvent.META_DOWN_MASK) != 0 || e.isMetaDown,
            isRepeat = isRepeat,
            isTargetTextInput = isTargetTextInput
        )
    }
}
