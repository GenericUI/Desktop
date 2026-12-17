@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.windows.GetClientRect
import platform.windows.HWND
import platform.windows.MapWindowPoints
import platform.windows.POINT
import platform.windows.RECT
import platform.windows.SendMessageW
import platform.windows.WM_KEYDOWN
import platform.windows.WM_KEYUP
import platform.windows.WM_LBUTTONDBLCLK
import platform.windows.WM_MOUSEWHEEL
import platform.windows.WM_RBUTTONDOWN
import platform.windows.WM_RBUTTONUP

private fun withVisualHost(block: (WindowsNativeFactory) -> Unit) {
    val prevVisualTest = Win32NativeWindowHost.visualTestMode
    val prevInteractive = WindowsApplicationNativeImpl.interactiveWin32GuiEnabled
    val prevFactory = GenericUI.activeFactory
    val prevApp = Application.current
    val prevThemeOverride = SystemThemeDetector.overrideDetectedTheme
    Win32NativeWindowHost.visualTestMode = true
    WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = true
    Application.current = null
    val factory = WindowsNativeFactory()
    try {
        GenericUI.initialize(factory)
        block(factory)
    } finally {
        for (dialog in DesktopDialogWindowNativeImpl.activeDialogs.toList()) {
            dialog.closeDialog()
        }
        Win32NativeWindowHost.closeAllVisualWindows()
        SystemThemeDetector.overrideDetectedTheme = prevThemeOverride
        Win32NativeWindowHost.visualTestMode = prevVisualTest
        WindowsApplicationNativeImpl.interactiveWin32GuiEnabled = prevInteractive
        Application.current = prevApp
        GenericUI.activeFactory = prevFactory
    }
}

private fun childCenterInHost(childHwnd: HWND, hostHwnd: HWND): Pair<Int, Int> = memScoped {
    val rc = alloc<RECT>()
    GetClientRect(childHwnd, rc.ptr)
    val pt = alloc<POINT>()
    pt.x = ((rc.right - rc.left) / 2).coerceAtLeast(1)
    pt.y = ((rc.bottom - rc.top) / 2).coerceAtLeast(1)
    MapWindowPoints(childHwnd, hostHwnd, pt.ptr, 1u)
    pt.x to pt.y
}

@JestSuite
val win32EventBubblingSuite: JestSuiteNode = jestSuite("Win32EventBubblingTest") {

    describe("Win32ControlMessageRouter live HWND bubbling") {
        it("bubbles pointerdown, pointerup, click, dblclick, contextmenu, wheel, and key events across Static, Button, and Container HWNDs") {
            withVisualHost { factory ->
                val clickOrder = mutableListOf<String>()
                val downOrder = mutableListOf<String>()
                val upOrder = mutableListOf<String>()
                val dblOrder = mutableListOf<String>()
                val ctxOrder = mutableListOf<String>()
                val wheelOrder = mutableListOf<String>()
                val keyDownOrder = mutableListOf<String>()
                val keyUpOrder = mutableListOf<String>()

                val label = Text("Click Leaf").apply {
                    style.width = CssLength.px(120f)
                    style.height = CssLength.px(32f)
                    onClick = { clickOrder.add("static") }
                    onPointerDown = { downOrder.add("static") }
                    onPointerUp = { upOrder.add("static") }
                    onDoubleClick = { dblOrder.add("static") }
                    onContextMenu = { ctxOrder.add("static") }
                    onWheel = { wheelOrder.add("static") }
                    onKeyDown = { keyDownOrder.add("static") }
                    onKeyUp = { keyUpOrder.add("static") }
                }
                val btn = Button("Native Btn").apply {
                    style.width = CssLength.px(120f)
                    style.height = CssLength.px(32f)
                    onClick = { clickOrder.add("button") }
                }
                val middle = Container("div").apply {
                    style.display = CssDisplay.FLEX
                    style.width = CssLength.px(260f)
                    style.height = CssLength.px(140f)
                    onClick = { clickOrder.add("middle") }
                    onPointerDown = { downOrder.add("middle") }
                    onPointerUp = { upOrder.add("middle") }
                    onDoubleClick = { dblOrder.add("middle") }
                    onContextMenu = { ctxOrder.add("middle") }
                    onWheel = { wheelOrder.add("middle") }
                    onKeyDown = { keyDownOrder.add("middle") }
                    onKeyUp = { keyUpOrder.add("middle") }
                    addChild(label)
                    addChild(btn)
                }
                val parent = Container("div").apply {
                    style.display = CssDisplay.FLEX
                    style.width = CssLength.px(320f)
                    style.height = CssLength.px(200f)
                    onClick = { clickOrder.add("parent") }
                    onPointerDown = { downOrder.add("parent") }
                    onPointerUp = { upOrder.add("parent") }
                    onDoubleClick = { dblOrder.add("parent") }
                    onContextMenu = { ctxOrder.add("parent") }
                    onWheel = { wheelOrder.add("parent") }
                    onKeyDown = { keyDownOrder.add("parent") }
                    onKeyUp = { keyUpOrder.add("parent") }
                    addChild(middle)
                }
                val win = Window(title = "Win32 Event Bubbling", initialSize = Size(360, 240)).apply {
                    setContent(parent)
                }
                win.show(factory)

                val hostHwnd = (Win32NativeWindowHost.activeHwnd).also { expect(it).toBeNotNull() }!!
                Win32NativeWindowHost.layoutAndSyncWindowChildren(hostHwnd)
                Win32NativeWindowHost.pumpVisualWindowEvents(24L)

                val labelHwnd = ((label.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd)
                    .also { expect(it).toBeNotNull() }!!
                val btnHwnd = ((btn.ensureNativeImpl()!!.nativeWidget as Win32HwndHandle).hwnd)
                    .also { expect(it).toBeNotNull() }!!

                val labelPt = childCenterInHost(labelHwnd, hostHwnd)
                Win32NativeWindowHost.simulateMouseClick(labelPt.first, labelPt.second, hostHwnd)
                GenericUiThreading.flushAllQueues()
                expect(downOrder).toEqual(listOf("static", "middle", "parent"))
                expect(upOrder).toEqual(listOf("static", "middle", "parent"))
                expect(clickOrder).toEqual(listOf("static", "middle", "parent"))

                // Button click must fire Button once via BN_CLICKED and still bubble to middle and parent
                clickOrder.clear()
                val btnPt = childCenterInHost(btnHwnd, hostHwnd)
                Win32NativeWindowHost.simulateMouseClick(btnPt.first, btnPt.second, hostHwnd)
                GenericUiThreading.flushAllQueues()
                expect(clickOrder).toEqual(listOf("button", "middle", "parent"))

                // Double click, contextmenu, wheel, keydown/keyup on Static leaf
                SendMessageW(labelHwnd, WM_LBUTTONDBLCLK.toUInt(), 1uL, 0x00050005L)
                expect(dblOrder).toEqual(listOf("static", "middle", "parent"))

                SendMessageW(labelHwnd, WM_RBUTTONDOWN.toUInt(), 2uL, 0x00050005L)
                SendMessageW(labelHwnd, WM_RBUTTONUP.toUInt(), 0uL, 0x00050005L)
                expect(ctxOrder).toEqual(listOf("static", "middle", "parent"))

                SendMessageW(labelHwnd, WM_MOUSEWHEEL.toUInt(), ((-120 and 0xFFFF) shl 16).toULong(), 0L)
                expect(wheelOrder).toEqual(listOf("static", "middle", "parent"))

                SendMessageW(labelHwnd, WM_KEYDOWN.toUInt(), 0x41uL, 0L)
                SendMessageW(labelHwnd, WM_KEYUP.toUInt(), 0x41uL, 0L)
                expect(keyDownOrder).toEqual(listOf("static", "middle", "parent"))
                expect(keyUpOrder).toEqual(listOf("static", "middle", "parent"))

                // Stop propagation on middle halts parent
                downOrder.clear()
                wheelOrder.clear()
                keyDownOrder.clear()
                middle.onPointerDown = { ev -> downOrder.add("middle"); ev.stopPropagation() }
                middle.onWheel = { ev -> wheelOrder.add("middle"); ev.stopPropagation() }
                middle.onKeyDown = { ev -> keyDownOrder.add("middle"); ev.stopPropagation() }

                Win32NativeWindowHost.simulateMouseClick(labelPt.first, labelPt.second, hostHwnd)
                SendMessageW(labelHwnd, WM_MOUSEWHEEL.toUInt(), ((-120 and 0xFFFF) shl 16).toULong(), 0L)
                SendMessageW(labelHwnd, WM_KEYDOWN.toUInt(), 0x41uL, 0L)
                GenericUiThreading.flushAllQueues()

                expect(downOrder).toEqual(listOf("static", "middle"))
                expect(wheelOrder).toEqual(listOf("static", "middle"))
                expect(keyDownOrder).toEqual(listOf("static", "middle"))

                win.close()
            }
        }
    }
}
