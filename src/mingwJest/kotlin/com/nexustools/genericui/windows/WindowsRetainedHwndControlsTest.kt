@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.windows.impl.WindowsButtonNativeImpl
import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsDropdownNativeImpl
import com.nexustools.genericui.windows.impl.WindowsSelectNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTextInputNativeImpl
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import platform.windows.BN_CLICKED
import platform.windows.CB_GETITEMHEIGHT
import platform.windows.GetClassNameW
import platform.windows.GetParent
import platform.windows.GetWindowRect
import platform.windows.HTTRANSPARENT
import platform.windows.HWND
import platform.windows.RECT
import platform.windows.SendMessageW
import platform.windows.WM_COMMAND
import platform.windows.WM_NCHITTEST
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun readWin32ClassName(hwnd: HWND): String = memScoped {
    val buf = allocArray<UShortVar>(128)
    GetClassNameW(hwnd, buf, 128)
    buf.toKString()
}

@JestSuite
val windowsRetainedHwndControlsSuite: JestSuiteNode = jestSuite("WindowsRetainedHwndControlsTest") {

    it("buttonUsesNativeSystemButtonClassAndSwapsDynamicallyWithBootstrapMode") {

        val prevVisual = Win32NativeWindowHost.visualTestMode
        Win32NativeWindowHost.visualTestMode = true
        val container = WindowsContainerNativeImpl()
        val btn = WindowsButtonNativeImpl()
        try {
            expect(btn.isNativeDefaultButtonMode()).toBe(true)
            expect(btn.nativeWidget.actualWin32ClassName).toEqual("Button")
            val defaultHwnd = (btn.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(defaultHwnd)).toEqual("Button")
            expect(GetParent(defaultHwnd)).toEqual(Win32ControlMessageRouter.getOrCreateParkingHwnd())

            container.addChildNative(btn)
            val containerHwnd = (container.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
            expect(GetParent(defaultHwnd)).toEqual(containerHwnd)

            btn.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
            expect(btn.isNativeDefaultButtonMode()).toBe(false)
            expect(btn.nativeWidget.actualWin32ClassName).toEqual("Button")
            val styledHwnd = (btn.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(styledHwnd)).toEqual("Button")
            expect(GetParent(styledHwnd)).toEqual(containerHwnd)

            btn.applyComponentBootstrap(ComponentBootstrap().apply {
                type = BootstrapType.PRIMARY
                outline = true
            })
            expect(btn.nativeWidget.actualWin32ClassName).toEqual("Button")

            btn.applyComponentBootstrap(ComponentBootstrap().apply {
                type = BootstrapType.NONE
                outline = false
            })
            expect(btn.isNativeDefaultButtonMode()).toBe(true)
            val restoredHwnd = (btn.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(restoredHwnd)).toEqual("Button")
            expect(GetParent(restoredHwnd)).toEqual(containerHwnd)
        } finally {
            btn.dispose()
            container.dispose()
            Win32NativeWindowHost.closeAllVisualWindows()
            Win32NativeWindowHost.visualTestMode = prevVisual
        }

    }


    it("selectComboBoxAppliesDropdownHeightRuleAndItemHeight") {
        memScoped {
                val select = WindowsSelectNativeImpl()
                try {
                    select.setOptions(listOf("alpha" to "Alpha", "beta" to "Beta", "gamma" to "Gamma"))
                    select.setSelectedValue("beta")
                    select.setBounds(Rect(12, 14, 180, 32))

                    val hwnd = (select.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
                    expect(readWin32ClassName(hwnd)).toEqual("ComboBox")
                    val r = alloc<RECT>()
                    expect(SendMessageW(hwnd, 0x0152u /* CB_GETDROPPEDCONTROLRECT */, 0uL, r.ptr.toLong()) != 0L).toBe(true)
                    expect((r.bottom - r.top) >= 260).toBe(true)

                    val itemH = SendMessageW(hwnd, CB_GETITEMHEIGHT.toUInt(), (-1L).toULong(), 0L).toInt()
                    expect(itemH).toEqual(26)
                } finally {
                    select.dispose()
                }
            }
    }


    it("preMountAttachHitTestTransparentOverlayAndSyntheticClickForwardingWork") {

        val prevVisual = Win32NativeWindowHost.visualTestMode
        Win32NativeWindowHost.visualTestMode = true
        val win = WindowsWindowNativeImpl()
        val root = WindowsContainerNativeImpl()
        val btn = WindowsButtonNativeImpl()
        val passThroughOverlay = WindowsContainerNativeImpl()
        try {
            var clickedCount = 0
            btn.setText("Save")
            btn.setTooltipText("Save document")
            btn.setEnabled(true)
            btn.applyComponentStyle(ComponentStyle().apply { opacity = 0.95f })
            btn.setOnClick { clickedCount++ }

            val overlayStyle = ComponentStyle().apply {
                pointerEvents = CssPointerEvents.NONE
            }
            passThroughOverlay.applyComponentStyle(overlayStyle)

            root.addChildNative(btn)
            root.addChildNative(passThroughOverlay)
            win.addChildNative(root)

            win.setWindowSize(Size(400, 300))
            Win32NativeWindowHost.createAndShowWin32Window(win, startHidden = true)
            Win32NativeWindowHost.pumpVisualWindowEvents(16L)

            val hostHwnd = (Win32NativeWindowHost.resolveHwndForWindow(win)).also { expect(it).toBeNotNull() }!!
            val rootHwnd = (root.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
            val btnHwnd = (btn.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
            val overlayHwnd = (passThroughOverlay.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!

            expect(GetParent(rootHwnd)).toEqual(hostHwnd)
            expect(GetParent(btnHwnd)).toEqual(rootHwnd)
            expect(GetParent(overlayHwnd)).toEqual(rootHwnd)

            val topOffset = Win32NativeWindowHost.getMainWindowTitleBarHeight(win)
            root.setBounds(Rect(0, topOffset, 400, (300 - topOffset).coerceAtLeast(100)))
            Win32ControlMessageRouter.applyBounds(root.nativeWidget, root.getBounds())

            val btnRect = Rect(20, 20, 120, 36)
            btn.setBounds(btnRect)
            passThroughOverlay.setBounds(Rect(0, 0, 400, 300))
            Win32ControlMessageRouter.layoutChildrenBatch(rootHwnd, listOf(btn, passThroughOverlay))

            val hitOverlay = SendMessageW(overlayHwnd, WM_NCHITTEST.toUInt(), 0uL, 0L)
            expect(hitOverlay).toEqual(HTTRANSPARENT.toLong())

            Win32NativeWindowHost.simulateMouseClick(
                x = 60,
                y = topOffset + 38,
                targetHwnd = hostHwnd
            )
            Win32NativeWindowHost.pumpVisualWindowEvents(16L)
            expect(clickedCount).toEqual(1)
        } finally {
            Win32NativeWindowHost.closeAllVisualWindows()
            Win32NativeWindowHost.visualTestMode = prevVisual
        }

    }


    it("splitDropdownAndNumericUpDownBuddyWireNatively") {

        val container = WindowsContainerNativeImpl()
        val dropdown = WindowsDropdownNativeImpl()
        val numeric = WindowsTextInputNativeImpl()
        try {
            var primaryFired = 0
            dropdown.setLabel("Actions")
            dropdown.setItems(listOf("open" to "Open", "export" to "Export"))
            dropdown.setAttribute("data-control-variant", "split")
            dropdown.setOnPrimaryAction { primaryFired++ }

            numeric.setAttribute("data-control-variant", "number")
            numeric.setValue("42")

            container.addChildNative(dropdown)
            container.addChildNative(numeric)

            val containerHwnd = (container.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
            val ddHwnd = (dropdown.nativeWidget.hwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(ddHwnd)).toEqual("Button")
            val buddyHwnd = (numeric.nativeWidget.buddyHwnd).also { expect(it).toBeNotNull() }!!
            expect(readWin32ClassName(buddyHwnd)).toEqual("msctls_updown32")

            val wParam = (BN_CLICKED.toLong() shl 16).toULong()
            SendMessageW(containerHwnd, WM_COMMAND.toUInt(), wParam, ddHwnd.toLong())
            expect(primaryFired).toEqual(1)
        } finally {
            dropdown.dispose()
            numeric.dispose()
            container.dispose()
        }

    }
}
