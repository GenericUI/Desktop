package com.nexustools.genericui.swing

import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.event.KeyShortcutBinding
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment
import java.awt.event.InputEvent
import java.awt.event.KeyEvent as AwtKeyEvent
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.JTextPane
import javax.swing.SwingUtilities

private fun <T> dispatchOnSwingEdtForShortcutTest(block: () -> T): T {
    if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
        return block()
    }
    var result: Any? = null
    try {
        SwingUtilities.invokeAndWait { result = block() }
    } catch (e: java.lang.reflect.InvocationTargetException) {
        throw e.cause ?: e
    }
    @Suppress("UNCHECKED_CAST")
    return result as T
}

@JestSuite
val swingKeyTranslatorAndShortcutSuite: JestSuiteNode = jestSuite("SwingKeyTranslatorAndShortcutTest") {

    it("translatesSwingVkCodesToCanonicalW3cKeysAndModifiers") {
        val dummy = JPanel()
        val arrowCases = listOf(
            AwtKeyEvent.VK_LEFT to "ArrowLeft",
            AwtKeyEvent.VK_RIGHT to "ArrowRight",
            AwtKeyEvent.VK_UP to "ArrowUp",
            AwtKeyEvent.VK_DOWN to "ArrowDown",
            AwtKeyEvent.VK_ENTER to "Enter",
            AwtKeyEvent.VK_ESCAPE to "Escape",
            AwtKeyEvent.VK_BACK_SPACE to "Backspace",
            AwtKeyEvent.VK_DELETE to "Delete",
            AwtKeyEvent.VK_HOME to "Home",
            AwtKeyEvent.VK_END to "End",
            AwtKeyEvent.VK_PAGE_UP to "PageUp",
            AwtKeyEvent.VK_PAGE_DOWN to "PageDown",
            AwtKeyEvent.VK_TAB to "Tab",
            AwtKeyEvent.VK_SPACE to " "
        )
        for ((vk, expected) in arrowCases) {
            val ev = AwtKeyEvent(dummy, AwtKeyEvent.KEY_PRESSED, 1L, 0, vk, AwtKeyEvent.CHAR_UNDEFINED)
            expect(SwingKeyTranslator.toKeyEvent(ev).key).toEqual(expected)
        }

        for (i in 0..11) {
            val vk = AwtKeyEvent.VK_F1 + i
            val ev = AwtKeyEvent(dummy, AwtKeyEvent.KEY_PRESSED, 1L, 0, vk, AwtKeyEvent.CHAR_UNDEFINED)
            expect(SwingKeyTranslator.toKeyEvent(ev).key).toEqual("F${i + 1}")
        }

        val ctrlCmdF = AwtKeyEvent(
            dummy,
            AwtKeyEvent.KEY_PRESSED,
            1L,
            InputEvent.CTRL_DOWN_MASK or InputEvent.META_DOWN_MASK,
            AwtKeyEvent.VK_F,
            '\u0006'
        )
        val translatedCtrlCmdF = SwingKeyTranslator.toKeyEvent(ctrlCmdF)
        expect(translatedCtrlCmdF.key).toEqual("f")
        expect(translatedCtrlCmdF.ctrlKey).toBe(true)
        expect(translatedCtrlCmdF.metaKey).toBe(true)
        expect(translatedCtrlCmdF.shiftKey).toBe(false)
        expect(translatedCtrlCmdF.altKey).toBe(false)

        val altEnter = AwtKeyEvent(
            dummy,
            AwtKeyEvent.KEY_PRESSED,
            1L,
            InputEvent.ALT_DOWN_MASK,
            AwtKeyEvent.VK_ENTER,
            '\n'
        )
        val translatedAltEnter = SwingKeyTranslator.toKeyEvent(altEnter)
        expect(translatedAltEnter.key).toEqual("Enter")
        expect(translatedAltEnter.altKey).toBe(true)

        val editableField = JTextField()
        val readOnlyPane = JTextPane().apply { isEditable = false }
        expect(SwingKeyTranslator.isEditableTextInputComponent(editableField)).toBe(true)
        expect(SwingKeyTranslator.isEditableTextInputComponent(readOnlyPane)).toBe(false)
        expect(
            SwingKeyTranslator.toKeyEvent(
                AwtKeyEvent(editableField, AwtKeyEvent.KEY_PRESSED, 1L, 0, AwtKeyEvent.VK_K, 'k')
            ).isTargetTextInput
        ).toBe(true)
    }

    it("dispatchesWindowShortcutsConsumesHandledEventsAndRespectsEditableTextInputFocus") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        InputFocusManager.reset()

        var playCalls = 0
        val textField = TextField()
        val markdown = MarkdownView("# Read-only")
        val root = Container().apply {
            addChild(textField)
            addChild(markdown)
        }
        val window = Window("Swing Shortcuts", initialSize = Size(640, 360)).apply {
            setContent(root)
            shortcuts.register(KeyShortcutBinding("play-k", KeyShortcut.bare("k")) {
                playCalls++
                true
            })
        }

        try {
            window.show(factory)
            val winImpl = window.ensureNativeImpl() as SwingWindowImpl
            val rootComp = winImpl.nativeWidget

            // 1. Bare shortcut dispatches and consumes AWT event synchronously; repeat press is suppressed
            val pressK1 = AwtKeyEvent(rootComp, AwtKeyEvent.KEY_PRESSED, 10L, 0, AwtKeyEvent.VK_K, 'k')
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(pressK1) }).toBe(true)
            expect(pressK1.isConsumed).toBe(true)
            expect(playCalls).toEqual(1)

            val repeatK = AwtKeyEvent(rootComp, AwtKeyEvent.KEY_PRESSED, 15L, 0, AwtKeyEvent.VK_K, 'k')
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(repeatK) }).toBe(false)
            expect(playCalls).toEqual(1)

            val releaseK = AwtKeyEvent(rootComp, AwtKeyEvent.KEY_RELEASED, 20L, 0, AwtKeyEvent.VK_K, 'k')
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(releaseK) }).toBe(false)

            // 2. OS fullscreen shortcut toggles fullscreen synchronously and Escape exits fullscreen
            val fsPress = if (window.isApplePlatform) {
                AwtKeyEvent(
                    rootComp,
                    AwtKeyEvent.KEY_PRESSED,
                    30L,
                    InputEvent.CTRL_DOWN_MASK or InputEvent.META_DOWN_MASK,
                    AwtKeyEvent.VK_F,
                    '\u0006'
                )
            } else {
                AwtKeyEvent(rootComp, AwtKeyEvent.KEY_PRESSED, 30L, 0, AwtKeyEvent.VK_F11, AwtKeyEvent.CHAR_UNDEFINED)
            }
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(fsPress) }).toBe(true)
            expect(fsPress.isConsumed).toBe(true)
            expect(window.isFullscreen()).toBe(true)

            val fsRelease = AwtKeyEvent(rootComp, AwtKeyEvent.KEY_RELEASED, 35L, 0, fsPress.keyCode, AwtKeyEvent.CHAR_UNDEFINED)
            dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(fsRelease) }

            val escPress = AwtKeyEvent(rootComp, AwtKeyEvent.KEY_PRESSED, 40L, 0, AwtKeyEvent.VK_ESCAPE, AwtKeyEvent.CHAR_UNDEFINED)
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(escPress) }).toBe(true)
            expect(window.isFullscreen()).toBe(false)
            dispatchOnSwingEdtForShortcutTest {
                winImpl.dispatchAwtShortcutKeyEvent(
                    AwtKeyEvent(rootComp, AwtKeyEvent.KEY_RELEASED, 45L, 0, AwtKeyEvent.VK_ESCAPE, AwtKeyEvent.CHAR_UNDEFINED)
                )
            }

            // 3. Editable SwingTextInputImpl suppresses bare shortcut and uses token-based InputFocusManager
            val textImpl = textField.ensureNativeImpl() as SwingTextInputImpl
            val editorComp = textImpl.activeEditor
            textField.isFocused = true
            val fieldPressK = AwtKeyEvent(editorComp, AwtKeyEvent.KEY_PRESSED, 50L, 0, AwtKeyEvent.VK_K, 'k')
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(fieldPressK) }).toBe(false)
            expect(fieldPressK.isConsumed).toBe(false)
            expect(playCalls).toEqual(1)
            dispatchOnSwingEdtForShortcutTest {
                winImpl.dispatchAwtShortcutKeyEvent(
                    AwtKeyEvent(editorComp, AwtKeyEvent.KEY_RELEASED, 55L, 0, AwtKeyEvent.VK_K, 'k')
                )
            }

            val tokenA = SwingTextInputImpl()
            val tokenB = SwingTextInputImpl()
            InputFocusManager.setEditableInputFocused(true, tokenA)
            InputFocusManager.setEditableInputFocused(true, tokenB)
            tokenA.dispose()
            expect(InputFocusManager.isTypingInTextInput).toBe(true)
            tokenB.dispose()

            textField.isFocused = false
            InputFocusManager.reset()

            // 4. Read-only SwingMarkdownViewImpl does NOT suppress bare shortcuts
            val mdImpl = markdown.ensureNativeImpl() as SwingMarkdownViewImpl
            val mdPressK = AwtKeyEvent(mdImpl.nativeWidget, AwtKeyEvent.KEY_PRESSED, 60L, 0, AwtKeyEvent.VK_K, 'k')
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(mdPressK) }).toBe(true)
            expect(playCalls).toEqual(2)
            dispatchOnSwingEdtForShortcutTest {
                winImpl.dispatchAwtShortcutKeyEvent(
                    AwtKeyEvent(mdImpl.nativeWidget, AwtKeyEvent.KEY_RELEASED, 65L, 0, AwtKeyEvent.VK_K, 'k')
                )
            }

            // 5. Declining inner shortcut action falls through cleanly to outer binding, and unmatched keys return false
            var innerDeclineAttempts = 0
            var outerAcceptCount = 0
            markdown.shortcuts.register(KeyShortcutBinding("inner-decline-j", KeyShortcut.bare("j")) {
                innerDeclineAttempts++
                false
            })
            val outerDisposable = window.shortcuts.register(KeyShortcutBinding("outer-accept-j", KeyShortcut.bare("j")) {
                outerAcceptCount++
                true
            })
            val pressJ = AwtKeyEvent(mdImpl.nativeWidget, AwtKeyEvent.KEY_PRESSED, 70L, 0, AwtKeyEvent.VK_J, 'j')
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(pressJ) }).toBe(true)
            expect(innerDeclineAttempts).toEqual(1)
            expect(outerAcceptCount).toEqual(1)
            dispatchOnSwingEdtForShortcutTest {
                winImpl.dispatchAwtShortcutKeyEvent(
                    AwtKeyEvent(mdImpl.nativeWidget, AwtKeyEvent.KEY_RELEASED, 75L, 0, AwtKeyEvent.VK_J, 'j')
                )
            }

            outerDisposable.dispose()
            val pressJDeclinedAll = AwtKeyEvent(mdImpl.nativeWidget, AwtKeyEvent.KEY_PRESSED, 80L, 0, AwtKeyEvent.VK_J, 'j')
            expect(dispatchOnSwingEdtForShortcutTest { winImpl.dispatchAwtShortcutKeyEvent(pressJDeclinedAll) }).toBe(false)
            expect(pressJDeclinedAll.isConsumed).toBe(false)
            expect(innerDeclineAttempts).toEqual(2)
            expect(outerAcceptCount).toEqual(1)
        } finally {
            window.close()
            InputFocusManager.reset()
            GenericUI.activeFactory = prevFactory
        }
    }
}
