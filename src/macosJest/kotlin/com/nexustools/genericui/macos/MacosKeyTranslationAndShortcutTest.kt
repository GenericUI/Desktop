@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.SystemApplicationMenu
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.MarkdownView
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.event.KeyShortcutBinding
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosTextInputNativeImpl
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import platform.AppKit.NSButton
import platform.AppKit.NSEvent
import platform.AppKit.NSEventModifierFlagCommand
import platform.AppKit.NSEventModifierFlagControl
import platform.AppKit.NSEventModifierFlagFunction
import platform.AppKit.NSEventModifierFlagOption
import platform.AppKit.NSEventModifierFlagShift
import platform.AppKit.NSEventTypeKeyDown
import platform.AppKit.NSScrollView
import platform.AppKit.NSTextField
import platform.AppKit.NSTextView
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSThread
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync

private inline fun runOnMainSyncForKeyTest(crossinline block: () -> Unit) {
    if (NSThread.isMainThread) {
        block()
        return
    }
    var failure: Throwable? = null
    dispatch_sync(dispatch_get_main_queue()) {
        try {
            block()
        } catch (t: Throwable) {
            failure = t
        }
    }
    failure?.let { throw it }
}

private inline fun withInteractiveMacosKeyHost(crossinline block: (MacosNativeFactory) -> Unit) {
    runOnMainSyncForKeyTest {
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        val factory = MacosNativeFactory()
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)
        InputFocusManager.reset()
        try {
            block(factory)
        } finally {
            GenericUiThreading.flushAllQueues()
            MacosNativeWindowHost.closeAllVisualWindows()
            InputFocusManager.reset()
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }
    }
}

private fun makeKeyDownEvent(
    keyCode: UShort,
    chars: String = "",
    charsIgnoringModifiers: String = chars,
    modifiers: ULong = 0uL,
    windowNumber: Long = 0L,
    isRepeat: Boolean = false
): NSEvent = NSEvent.keyEventWithType(
    type = NSEventTypeKeyDown,
    location = NSMakePoint(0.0, 0.0),
    modifierFlags = modifiers,
    timestamp = 1.0,
    windowNumber = windowNumber,
    context = null,
    characters = chars,
    charactersIgnoringModifiers = charsIgnoringModifiers,
    isARepeat = isRepeat,
    keyCode = keyCode
)!!

@JestSuite
val macosKeyTranslationAndShortcutSuite: JestSuiteNode = jestSuite("MacosKeyTranslationAndShortcutTest") {

    it("translatesFullMacosKeyCodeTableIncludingF1ToF12NavigationFnFAndCtrlCmdF") {
        val cases = listOf(
            Triple(122.toUShort(), NSEventModifierFlagFunction, "F1"),
            Triple(120.toUShort(), NSEventModifierFlagFunction, "F2"),
            Triple(99.toUShort(), NSEventModifierFlagFunction, "F3"),
            Triple(118.toUShort(), NSEventModifierFlagFunction, "F4"),
            Triple(96.toUShort(), NSEventModifierFlagFunction, "F5"),
            Triple(97.toUShort(), NSEventModifierFlagFunction, "F6"),
            Triple(98.toUShort(), NSEventModifierFlagFunction, "F7"),
            Triple(100.toUShort(), NSEventModifierFlagFunction, "F8"),
            Triple(101.toUShort(), NSEventModifierFlagFunction, "F9"),
            Triple(109.toUShort(), NSEventModifierFlagFunction, "F10"),
            Triple(103.toUShort(), NSEventModifierFlagFunction, "F11"),
            Triple(111.toUShort(), NSEventModifierFlagFunction, "F12"),
            Triple(117.toUShort(), NSEventModifierFlagFunction, "Delete"),
            Triple(115.toUShort(), NSEventModifierFlagFunction, "Home"),
            Triple(119.toUShort(), NSEventModifierFlagFunction, "End"),
            Triple(116.toUShort(), NSEventModifierFlagFunction, "PageUp"),
            Triple(121.toUShort(), NSEventModifierFlagFunction, "PageDown"),
            Triple(123.toUShort(), NSEventModifierFlagFunction, "ArrowLeft"),
            Triple(124.toUShort(), NSEventModifierFlagFunction, "ArrowRight"),
            Triple(125.toUShort(), NSEventModifierFlagFunction, "ArrowDown"),
            Triple(126.toUShort(), NSEventModifierFlagFunction, "ArrowUp"),
            Triple(36.toUShort(), 0uL, "Enter"),
            Triple(76.toUShort(), 0uL, "Enter"),
            Triple(48.toUShort(), 0uL, "Tab"),
            Triple(49.toUShort(), 0uL, " "),
            Triple(51.toUShort(), 0uL, "Backspace"),
            Triple(53.toUShort(), 0uL, "Escape")
        )
        for ((code, mods, expectedKey) in cases) {
            val ev = makeKeyDownEvent(
                keyCode = code,
                chars = "\uF70E",
                charsIgnoringModifiers = "\uF70E",
                modifiers = mods
            )
            val ke = MacosKeyTranslator.toKeyEvent(ev)
            expect(ke.key).toEqual(expectedKey)
            expect(ke.fnKey).toBe(false)
        }

        // Fn+F preserves fnKey = true and normalized "f" / "F"
        val fnFLower = MacosKeyTranslator.toKeyEvent(
            makeKeyDownEvent(
                keyCode = 3u,
                chars = "f",
                charsIgnoringModifiers = "f",
                modifiers = NSEventModifierFlagFunction
            )
        )
        expect(fnFLower.key).toEqual("f")
        expect(fnFLower.fnKey).toBe(true)
        expect(KeyShortcut.fn("f").matches(fnFLower, isApplePlatform = true)).toBe(true)

        val fnFUpper = MacosKeyTranslator.toKeyEvent(
            makeKeyDownEvent(
                keyCode = 3u,
                chars = "F",
                charsIgnoringModifiers = "F",
                modifiers = NSEventModifierFlagFunction or NSEventModifierFlagShift
            )
        )
        expect(fnFUpper.key).toEqual("F")
        expect(fnFUpper.fnKey).toBe(true)
        expect(fnFUpper.shiftKey).toBe(true)

        // Ctrl+Cmd+F preserves ctrlKey + metaKey and "f"
        val ctrlCmdF = MacosKeyTranslator.toKeyEvent(
            makeKeyDownEvent(
                keyCode = 3u,
                chars = "\u0006",
                charsIgnoringModifiers = "f",
                modifiers = NSEventModifierFlagControl or NSEventModifierFlagCommand
            )
        )
        expect(ctrlCmdF.key).toEqual("f")
        expect(ctrlCmdF.ctrlKey).toBe(true)
        expect(ctrlCmdF.metaKey).toBe(true)
        expect(ctrlCmdF.fnKey).toBe(false)
        expect(KeyShortcut(key = "f", ctrlOrCmd = false, ctrl = true, meta = true).matches(ctrlCmdF, isApplePlatform = true)).toBe(true)

        // ArrowLeft with AppKit's automatic NSEventModifierFlagFunction still matches KeyShortcut.bare("ArrowLeft")
        val arrowLeft = MacosKeyTranslator.toKeyEvent(
            makeKeyDownEvent(keyCode = 123u, modifiers = NSEventModifierFlagFunction)
        )
        expect(KeyShortcut.bare("ArrowLeft").matches(arrowLeft, isApplePlatform = true)).toBe(true)
    }

    it("routesHostWindowKeyDownAndPerformKeyEquivalentWithoutDoubleFiringMenusAndRespectsTextInput") {
        withInteractiveMacosKeyHost { factory ->
            var playToggleCount = 0
            var settingsClickCount = 0

            val app = object : Application(title = "MacKeyTestApp") {
                override fun onInstallSystemApplicationMenu(menu: SystemApplicationMenu) {
                    menu.addItem("Settings", shortcut = KeyShortcut.ctrlCmd(",")) {
                        settingsClickCount++
                    }
                }
            }
            val button = Button("Play")
            val textField = TextField()
            val markdownView = MarkdownView("# Read-only")
            val root = Container().apply {
                addChild(button)
                addChild(textField)
                addChild(markdownView)
            }
            app.setMenuBar(MenuBar().addMenu(Menu("File")))
            app.setContent(root)
            app.mainWindow.shortcuts.register(
                KeyShortcutBinding("play-pause", KeyShortcut.bare("k")) {
                    playToggleCount++
                    true
                }
            )
            app.run(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            val win = app.mainWindow
            val winImpl = win.ensureNativeImpl() as MacosWindowNativeImpl
            val hostWin = ((winImpl.nativeWidget as MacosViewHandle).nsWindow as? MacosHostWindow).also {
                expect(it).toBeNotNull()
            }!!
            val winNum = hostWin.windowNumber

            // 1. When firstResponder == nsWindow, keyDown routes bare shortcut & Fn+F / Ctrl+Cmd+F fullscreen
            hostWin.makeFirstResponder(hostWin)
            hostWin.keyDown(makeKeyDownEvent(keyCode = 40u, chars = "k", windowNumber = winNum))
            GenericUiThreading.flushAllQueues()
            expect(playToggleCount).toEqual(1)

            // 2. When a Button is firstResponder, non-button keys propagate and trigger window shortcuts
            val nsBtn = ((button.ensureNativeImpl()!!.nativeWidget as MacosViewHandle).nsView as? NSButton).also {
                expect(it).toBeNotNull()
            }!!
            hostWin.makeFirstResponder(nsBtn)
            hostWin.keyDown(makeKeyDownEvent(keyCode = 40u, chars = "k", windowNumber = winNum))
            GenericUiThreading.flushAllQueues()
            expect(playToggleCount).toEqual(2)

            // 3. Cmd+, routes through performKeyEquivalent -> MenuItem once (without double-firing NSMenu)
            val cmdComma = makeKeyDownEvent(
                keyCode = 43u,
                chars = ",",
                charsIgnoringModifiers = ",",
                modifiers = NSEventModifierFlagCommand,
                windowNumber = winNum
            )
            expect(hostWin.performKeyEquivalent(cmdComma)).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(settingsClickCount).toEqual(1)

            // 4. Ctrl+Cmd+F and Fn+F route through performKeyEquivalent/keyDown -> Window.dispatchShortcutKeyDown
            //    and consume the event even in Accessory test mode (verified both via return value and non-insertion).
            val ctrlCmdF = makeKeyDownEvent(
                keyCode = 3u,
                chars = "\u0006",
                charsIgnoringModifiers = "f",
                modifiers = NSEventModifierFlagControl or NSEventModifierFlagCommand,
                windowNumber = winNum
            )
            expect(hostWin.performKeyEquivalent(ctrlCmdF)).toBe(true)
            GenericUiThreading.flushAllQueues()

            val fnF = makeKeyDownEvent(
                keyCode = 3u,
                chars = "f",
                charsIgnoringModifiers = "f",
                modifiers = NSEventModifierFlagFunction,
                windowNumber = winNum
            )
            // Verify Fn+F toggles fullscreen state cleanly in Window when hosted without WindowServer Space rejection
            val prevInteractiveFlag = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = false
            try {
                val fsWin = Window(title = "Fullscreen Shortcut State", initialSize = Size(400, 240)).apply {
                    setContent(Container())
                }
                fsWin.show(factory)
                val fsImpl = fsWin.ensureNativeImpl() as MacosWindowNativeImpl
                expect(fsImpl.dispatchShortcutKeyDown(MacosKeyTranslator.toKeyEvent(ctrlCmdF))).toBe(true)
                GenericUiThreading.flushAllQueues()
                expect(fsWin.isFullscreen()).toBe(true)
                expect(fsImpl.dispatchShortcutKeyDown(MacosKeyTranslator.toKeyEvent(fnF))).toBe(true)
                GenericUiThreading.flushAllQueues()
                expect(fsWin.isFullscreen()).toBe(false)
                fsWin.close()
            } finally {
                MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractiveFlag
            }

            // 5. Editable NSTextField / NSTextView suppresses bare shortcuts, while read-only MarkdownView does not
            val textImpl = textField.ensureNativeImpl() as MacosTextInputNativeImpl
            val nsTf = (textImpl.nativeWidget.nsView as? NSTextField).also { expect(it).toBeNotNull() }!!
            expect(MacosKeyTranslator.isEditableTextResponder(nsTf)).toBe(true)
            textField.isFocused = true
            hostWin.makeFirstResponder(nsTf)
            hostWin.keyDown(makeKeyDownEvent(keyCode = 40u, chars = "k", windowNumber = winNum))
            GenericUiThreading.flushAllQueues()
            expect(playToggleCount).toEqual(2)

            // Fn+F is intercepted by MacosHostWindow.sendEvent while editable NSTextField is firstResponder (does not type "f")
            hostWin.sendEvent(fnF)
            GenericUiThreading.flushAllQueues()
            expect(nsTf.stringValue).toEqual("")

            // Token-based InputFocusManager: late blur from field A does not clear focus on field B
            val tokenA = MacosTextInputNativeImpl(MacosViewHandle("NSTextField"))
            val tokenB = MacosTextInputNativeImpl(MacosViewHandle("NSTextField"))
            InputFocusManager.setEditableInputFocused(true, tokenA)
            InputFocusManager.setEditableInputFocused(true, tokenB)
            tokenA.dispose()
            expect(InputFocusManager.isTypingInTextInput).toBe(true)
            tokenB.dispose()

            textField.isFocused = false
            InputFocusManager.reset()

            // Read-only MarkdownView NSTextView is NOT treated as editable text input
            val mdScroll = ((markdownView.ensureNativeImpl()?.nativeWidget as? MacosViewHandle)?.nsView as? NSScrollView).also {
                expect(it).toBeNotNull()
            }!!
            val mdTv = (mdScroll.documentView as? NSTextView).also { expect(it).toBeNotNull() }!!
            expect(MacosKeyTranslator.isEditableTextResponder(mdTv)).toBe(false)
            hostWin.makeFirstResponder(mdTv)
            hostWin.keyDown(makeKeyDownEvent(keyCode = 40u, chars = "k", windowNumber = winNum))
            GenericUiThreading.flushAllQueues()
            expect(playToggleCount).toEqual(3)

            // Unused Option/Command combo returns false from performKeyEquivalent when unmatched
            val optUnused = makeKeyDownEvent(
                keyCode = 40u,
                chars = "˚",
                charsIgnoringModifiers = "k",
                modifiers = NSEventModifierFlagOption,
                windowNumber = winNum
            )
            expect(hostWin.performKeyEquivalent(optUnused)).toBe(false)

            // Keep test frame helper exercised cleanly
            val dummyTv = NSTextView(frame = NSMakeRect(0.0, 0.0, 40.0, 20.0)).apply { setEditable(true) }
            expect(MacosKeyTranslator.isEditableTextResponder(dummyTv)).toBe(true)

            win.close()
            app.dispose()
        }
    }
}
