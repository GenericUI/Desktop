@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.event.KeyEvent
import platform.AppKit.NSEvent
import platform.AppKit.NSEventModifierFlagCommand
import platform.AppKit.NSEventModifierFlagControl
import platform.AppKit.NSEventModifierFlagFunction
import platform.AppKit.NSEventModifierFlagOption
import platform.AppKit.NSEventModifierFlagShift
import platform.AppKit.NSResponder
import platform.AppKit.NSTextField
import platform.AppKit.NSTextView

/**
 * Translates macOS AppKit [NSEvent] key events into canonical GenericUI [KeyEvent]s and detects
 * editable AppKit text responders (`NSTextView`, `NSTextField` field editors).
 */
internal object MacosKeyTranslator {

    fun isEditableTextResponder(responder: NSResponder?): Boolean = when (responder) {
        is NSTextView -> responder.isEditable()
        is NSTextField -> responder.isEditable()
        else -> false
    }

    /**
     * AppKit automatically sets [NSEventModifierFlagFunction] on dedicated function/navigation keys
     * (`F1`–`F20`, arrows, `Home`, `End`, `PageUp`, `PageDown`, `ForwardDelete`). Excluding those
     * inherent key codes keeps `KeyShortcut.bare("ArrowLeft")` / `KeyShortcut.bare("F11")` matching
     * while preserving `fnKey = true` for `Fn+F` and other `Fn`-modified character shortcuts.
     */
    fun isInherentFunctionKeyCode(keyCode: Int): Boolean = when (keyCode) {
        64, 79, 80, 90,
        96, 97, 98, 99, 100, 101, 103, 105, 106, 107, 109, 111, 113,
        115, 116, 117, 118, 119, 120, 121, 122,
        123, 124, 125, 126 -> true
        else -> false
    }

    fun mapKeyName(
        keyCode: Int,
        charactersIgnoringModifiers: String?,
        characters: String?
    ): String = when (keyCode) {
        36, 76 -> "Enter"
        48 -> "Tab"
        49 -> " "
        51 -> "Backspace"
        53 -> "Escape"
        64 -> "F17"
        79 -> "F18"
        80 -> "F19"
        90 -> "F20"
        96 -> "F5"
        97 -> "F6"
        98 -> "F7"
        99 -> "F3"
        100 -> "F8"
        101 -> "F9"
        103 -> "F11"
        105 -> "F13"
        106 -> "F16"
        107 -> "F14"
        109 -> "F10"
        111 -> "F12"
        113 -> "F15"
        115 -> "Home"
        116 -> "PageUp"
        117 -> "Delete"
        118 -> "F4"
        119 -> "End"
        120 -> "F2"
        121 -> "PageDown"
        122 -> "F1"
        123 -> "ArrowLeft"
        124 -> "ArrowRight"
        125 -> "ArrowDown"
        126 -> "ArrowUp"
        else -> {
            val raw = charactersIgnoringModifiers?.takeIf { it.isNotEmpty() }
                ?: characters?.takeIf { it.isNotEmpty() }
                ?: ""
            val recovered = if (raw.length == 1 && raw[0].code in 1..26) {
                ('a'.code + raw[0].code - 1).toChar().toString()
            } else {
                raw
            }
            KeyEvent.normalizeKeyName(recovered).ifEmpty { "Unidentified" }
        }
    }

    fun toKeyEvent(event: NSEvent, isTargetTextInput: Boolean = false): KeyEvent {
        val code = event.keyCode.toInt()
        val keyStr = mapKeyName(
            keyCode = code,
            charactersIgnoringModifiers = event.charactersIgnoringModifiers,
            characters = event.characters
        )
        val mod = event.modifierFlags
        val hasFnFlag = (mod and NSEventModifierFlagFunction) != 0uL
        return KeyEvent(
            key = keyStr,
            code = keyStr,
            keyCode = code,
            shiftKey = (mod and NSEventModifierFlagShift) != 0uL,
            ctrlKey = (mod and NSEventModifierFlagControl) != 0uL,
            altKey = (mod and NSEventModifierFlagOption) != 0uL,
            metaKey = (mod and NSEventModifierFlagCommand) != 0uL,
            isRepeat = event.isARepeat(),
            isTargetTextInput = isTargetTextInput,
            fnKey = hasFnFlag && !isInherentFunctionKeyCode(code)
        )
    }
}
