@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import com.nexustools.genericui.windows.impl.WindowsTextInputNativeImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.toLong
import platform.windows.EN_CHANGE
import platform.windows.SendMessageW
import platform.windows.SetWindowTextW
import platform.windows.WM_COMMAND

@JestSuite
val windowsTextAreaNewlineSuite: JestSuiteNode = jestSuite("WindowsTextAreaNewlineTest") {

    it("normalizes LF and CR to CRLF on Win32 Edit textarea writes and back to LF on EN_CHANGE reads") {
        val container = WindowsContainerNativeImpl()
        val textArea = WindowsTextInputNativeImpl(multiline = true)
        try {
            container.addChildNative(textArea)
            val containerHwnd = container.nativeWidget.hwnd.also { expect(it).toBeNotNull() }!!
            val editHwnd = textArea.nativeWidget.hwnd.also { expect(it).toBeNotNull() }!!

            val changes = mutableListOf<String>()
            textArea.setOnValueChanged { updated -> changes += updated }

            // Writing LF / mixed line endings normalizes to CRLF in Win32 HWND while preserving LF in getValue()
            textArea.setValue("line1\nline2\r\nline3\rline4")
            expect(textArea.getValue()).toEqual("line1\nline2\r\nline3\rline4")
            expect(Win32RetainedControlSupport.readWindowText(editHwnd)).toEqual("line1\r\nline2\r\nline3\r\nline4")

            // Simulated EN_CHANGE with identical content does not emit duplicate change events
            val enChangeWParam = ((EN_CHANGE.toLong() shl 16)).toULong()
            changes.clear()
            textArea.setValue("alpha\nbeta")
            expect(Win32RetainedControlSupport.readWindowText(editHwnd)).toEqual("alpha\r\nbeta")
            expect(changes).toEqual(listOf("alpha\nbeta"))
            SendMessageW(containerHwnd, WM_COMMAND.toUInt(), enChangeWParam, editHwnd.toLong())
            expect(changes.size).toEqual(1)

            // User edit in Win32 Edit HWND produces CRLF -> normalized back to LF on EN_CHANGE
            SetWindowTextW(editHwnd, "first\r\nsecond\r\nthird")
            SendMessageW(containerHwnd, WM_COMMAND.toUInt(), enChangeWParam, editHwnd.toLong())
            expect(textArea.getValue()).toEqual("first\nsecond\nthird")
            expect(changes.last()).toEqual("first\nsecond\nthird")
        } finally {
            textArea.dispose()
            container.dispose()
        }
    }
}
