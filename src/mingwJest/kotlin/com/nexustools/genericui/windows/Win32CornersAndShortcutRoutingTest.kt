@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.event.KeyShortcutBinding
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.windows.impl.WindowsStyledTextInputNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTextInputNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import platform.windows.SendMessageW
import platform.windows.VK_BACK
import platform.windows.VK_DELETE
import platform.windows.VK_DOWN
import platform.windows.VK_END
import platform.windows.VK_ESCAPE
import platform.windows.VK_F1
import platform.windows.VK_F11
import platform.windows.VK_F12
import platform.windows.VK_HOME
import platform.windows.VK_LEFT
import platform.windows.VK_NEXT
import platform.windows.VK_OEM_COMMA
import platform.windows.VK_PRIOR
import platform.windows.VK_RETURN
import platform.windows.VK_RIGHT
import platform.windows.VK_SPACE
import platform.windows.VK_TAB
import platform.windows.VK_UP
import platform.windows.WM_MENUCHAR
import platform.windows.WM_SYSCHAR
import platform.windows.WM_SYSKEYDOWN

private inline fun withVisualWin32Host(block: (WindowsNativeFactory) -> Unit) {
    val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
    val prevVisualTest = Win32NativeWindowHost.visualTestMode
    val prevFactory = GenericUI.activeFactory
    WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
    Win32NativeWindowHost.visualTestMode = true
    val factory = WindowsNativeFactory()
    try {
        GenericUI.initialize(factory)
        block(factory)
    } finally {
        InputFocusManager.reset()
        Win32NativeWindowHost.closeAllVisualWindows()
        Win32NativeWindowHost.visualTestMode = prevVisualTest
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        GenericUI.activeFactory = prevFactory
    }
}

@JestSuite
val win32CornersAndShortcutRoutingSuite: JestSuiteNode = jestSuite("Win32CornersAndShortcutRoutingTest") {

    afterEach {
        InputFocusManager.reset()
    }

    it("resolvesAndCachesDoNotRoundCornerPreferenceOnInitUndecoratedSyncAndFullscreenExit") {
        expect(Win32DwmUxThemeBridge.resolveCornerPreference(Win32TitleBarKind.STANDARD_WINDOW, doNotRound = true))
            .toEqual(Win32DwmUxThemeBridge.DWMWCP_DONOTROUND)
        expect(Win32DwmUxThemeBridge.resolveCornerPreference(Win32TitleBarKind.STANDARD_WINDOW, doNotRound = false))
            .toEqual(Win32DwmUxThemeBridge.DWMWCP_ROUND)
        expect(Win32DwmUxThemeBridge.resolveCornerPreference(Win32TitleBarKind.TOOL_WINDOW, doNotRound = true))
            .toEqual(Win32DwmUxThemeBridge.DWMWCP_DONOTROUND)
        expect(Win32DwmUxThemeBridge.resolveCornerPreference(Win32TitleBarKind.TOOL_WINDOW, doNotRound = false))
            .toEqual(Win32DwmUxThemeBridge.DWMWCP_ROUNDSMALL)

        withVisualWin32Host { factory ->
            val win = Window(title = "Win32 Square Corners", initialSize = Size(480, 320)).apply {
                setUndecorated(true)
                setContent(Container("div"))
            }
            win.show(factory)
            val winImpl = win.nativeImpl as WindowsWindowNativeImpl
            val hwnd = Win32NativeWindowHost.resolveHwndForWindow(winImpl).also { expect(it).toBeNotNull() }!!

            // Undecorated / PiP windows apply doNotRound = true on initial show
            expect(Win32DwmUxThemeBridge.lastAppliedDoNotRound(hwnd)).toEqual(true)

            // applyWindowCornerPreference updates the cached state consistently
            Win32DwmUxThemeBridge.applyWindowCornerPreference(hwnd, doNotRound = false)
            expect(Win32DwmUxThemeBridge.lastAppliedDoNotRound(hwnd)).toEqual(false)
            Win32DwmUxThemeBridge.applyWindowCornerPreference(hwnd, doNotRound = true)
            expect(Win32DwmUxThemeBridge.lastAppliedDoNotRound(hwnd)).toEqual(true)

            // Fullscreen enter & exit restores doNotRound = true for undecorated windows
            win.setFullscreen(true)
            Win32NativeWindowHost.pumpVisualWindowEvents(24L)
            win.setFullscreen(false)
            Win32NativeWindowHost.pumpVisualWindowEvents(24L)
            expect(Win32DwmUxThemeBridge.lastAppliedDoNotRound(hwnd)).toEqual(true)

            // Toggling undecorated off -> on syncs corner preference accordingly
            win.setUndecorated(false)
            expect(Win32DwmUxThemeBridge.lastAppliedDoNotRound(hwnd)).toEqual(false)
            win.setUndecorated(true)
            expect(Win32DwmUxThemeBridge.lastAppliedDoNotRound(hwnd)).toEqual(true)

            win.close()
        }
    }

    it("win32KeyTranslatorMapsFunctionNavigationOemModifiersAndRepeat") {
        expect(Win32KeyTranslator.virtualKeyToName(VK_F1)).toEqual("F1")
        expect(Win32KeyTranslator.virtualKeyToName(VK_F11)).toEqual("F11")
        expect(Win32KeyTranslator.virtualKeyToName(VK_F12)).toEqual("F12")
        expect(Win32KeyTranslator.virtualKeyToName(VK_LEFT)).toEqual("ArrowLeft")
        expect(Win32KeyTranslator.virtualKeyToName(VK_RIGHT)).toEqual("ArrowRight")
        expect(Win32KeyTranslator.virtualKeyToName(VK_UP)).toEqual("ArrowUp")
        expect(Win32KeyTranslator.virtualKeyToName(VK_DOWN)).toEqual("ArrowDown")
        expect(Win32KeyTranslator.virtualKeyToName(VK_RETURN)).toEqual("Enter")
        expect(Win32KeyTranslator.virtualKeyToName(VK_ESCAPE)).toEqual("Escape")
        expect(Win32KeyTranslator.virtualKeyToName(VK_BACK)).toEqual("Backspace")
        expect(Win32KeyTranslator.virtualKeyToName(VK_DELETE)).toEqual("Delete")
        expect(Win32KeyTranslator.virtualKeyToName(VK_HOME)).toEqual("Home")
        expect(Win32KeyTranslator.virtualKeyToName(VK_END)).toEqual("End")
        expect(Win32KeyTranslator.virtualKeyToName(VK_PRIOR)).toEqual("PageUp")
        expect(Win32KeyTranslator.virtualKeyToName(VK_NEXT)).toEqual("PageDown")
        expect(Win32KeyTranslator.virtualKeyToName(VK_TAB)).toEqual("Tab")
        expect(Win32KeyTranslator.virtualKeyToName(VK_SPACE)).toEqual(" ")
        expect(Win32KeyTranslator.virtualKeyToName(0x46 /* F */)).toEqual("f")
        expect(Win32KeyTranslator.virtualKeyToName(0x39 /* 9 */)).toEqual("9")
        expect(Win32KeyTranslator.virtualKeyToName(VK_OEM_COMMA)).toEqual(",")

        // WM_SYSKEYDOWN Alt+Enter context bit (bit 29) + repeat bit (bit 30)
        val altEnterEv = Win32KeyTranslator.translate(
            vk = VK_RETURN,
            lParam = (1L shl 29),
            isTargetTextInput = false,
            isKeyDown = true,
            shiftDownOverride = false,
            ctrlDownOverride = false,
            metaDownOverride = false
        )
        expect(altEnterEv.key).toEqual("Enter")
        expect(altEnterEv.altKey).toBe(true)
        expect(altEnterEv.isRepeat).toBe(false)

        val repeatArrow = Win32KeyTranslator.translate(
            vk = VK_LEFT,
            lParam = (1L shl 30),
            isTargetTextInput = true,
            isKeyDown = true,
            shiftDownOverride = false,
            ctrlDownOverride = true,
            altDownOverride = false,
            metaDownOverride = false
        )
        expect(repeatArrow.key).toEqual("ArrowLeft")
        expect(repeatArrow.ctrlKey).toBe(true)
        expect(repeatArrow.isRepeat).toBe(true)
        expect(repeatArrow.isTargetTextInput).toBe(true)
    }

    it("routesWmSysKeyDownAltEnterAndF11WithMenuBeepAndTextInputSuppression") {
        withVisualWin32Host { factory ->
            val root = Container("div")
            val fieldA = TextField()
            val fieldB = TextField()
            root.addChild(fieldA)
            root.addChild(fieldB)

            val win = Window(title = "Win32 Shortcut Routing", initialSize = Size(640, 420)).apply {
                setContent(root)
            }
            var spaceCount = 0
            win.shortcuts.register(
                KeyShortcutBinding(
                    id = "win-space-play",
                    shortcut = KeyShortcut.bare(" "),
                    allowInTextInput = false
                ) {
                    spaceCount++
                    true
                }
            )
            win.show(factory)
            val winImpl = win.nativeImpl as WindowsWindowNativeImpl
            val hwnd = Win32NativeWindowHost.resolveHwndForWindow(winImpl).also { expect(it).toBeNotNull() }!!

            // Alt+Enter via WM_SYSKEYDOWN enters fullscreen, returns 0L, and suppresses WM_SYSCHAR/WM_MENUCHAR beep
            val sysKeyResult = SendMessageW(hwnd, WM_SYSKEYDOWN.toUInt(), VK_RETURN.toULong(), 1L shl 29)
            GenericUiThreading.flushAllQueues()
            expect(sysKeyResult).toEqual(0L)
            expect(win.isFullscreen()).toBe(true)
            expect(SendMessageW(hwnd, WM_SYSCHAR.toUInt(), VK_RETURN.toULong(), 1L shl 29)).toEqual(0L)
            expect(SendMessageW(hwnd, WM_MENUCHAR.toUInt(), 0uL, 0L)).toEqual(1L shl 16)

            // F11 exits fullscreen
            expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_F11)).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(win.isFullscreen()).toBe(false)

            // Space shortcut fires when no text input is focused
            expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_SPACE)).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(spaceCount).toEqual(1)

            // Focusing TextField suppresses !allowInTextInput shortcuts while allowing F11
            val implA = fieldA.ensureNativeImpl() as WindowsTextInputNativeImpl
            val implB = fieldB.ensureNativeImpl() as WindowsTextInputNativeImpl
            implA.setFocusedState(true)
            expect(InputFocusManager.isTypingInTextInput).toBe(true)
            expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_SPACE)).toBe(false)
            expect(spaceCount).toEqual(1)
            expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_F11)).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(win.isFullscreen()).toBe(true)
            expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_ESCAPE)).toBe(false) // blocked while typing in text input
            expect(win.isFullscreen()).toBe(true)

            // Token isolation: focusing Field B then blurring Field A keeps typing lock active
            implB.setFocusedState(true)
            implA.setFocusedState(false)
            expect(InputFocusManager.isTypingInTextInput).toBe(true)
            expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_SPACE)).toBe(false)

            // Disposing/blurring Field B restores shortcut dispatch and Escape fullscreen exit
            implB.setFocusedState(false)
            expect(InputFocusManager.isTypingInTextInput).toBe(false)
            expect(Win32NativeWindowHost.handleKeyDown(hwnd, VK_ESCAPE)).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(win.isFullscreen()).toBe(false)

            // Styled text input also tracks token-based focus cleanly
            val styledInput = WindowsStyledTextInputNativeImpl()
            try {
                styledInput.setFocusedState(true)
                expect(InputFocusManager.isTypingInTextInput).toBe(true)
            } finally {
                styledInput.dispose()
            }
            expect(InputFocusManager.isTypingInTextInput).toBe(false)

            win.close()
        }
    }
}
