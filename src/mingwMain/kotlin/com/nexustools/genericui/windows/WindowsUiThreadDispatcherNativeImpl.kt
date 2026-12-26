@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.threading.DesktopNativeUiThreadDispatcherImpl
import com.nexustools.genericui.threading.GenericUiThreading
import platform.windows.CloseHandle
import platform.windows.CreateEventW
import platform.windows.GetCurrentThreadId
import platform.windows.INFINITE
import platform.windows.IsWindow
import platform.windows.PostMessageW
import platform.windows.PostThreadMessageW
import platform.windows.SetEvent
import platform.windows.WaitForSingleObject
import kotlin.concurrent.AtomicInt

/**
 * Windows (`mingwMain`) implementation of [com.nexustools.genericui.threading.UiThreadDispatcherNativeImpl]
 * separating Win32 message-loop (`HWND` / Direct2D) UI updates from the Logic/event-handler thread
 * and posting `WM_APP_UI_DISPATCH` wakeups to the live Win32 message loop thread.
 */
class WindowsUiThreadDispatcherNativeImpl : DesktopNativeUiThreadDispatcherImpl(
    backendToolkit = "Win32 PostMessageW / UI Queue"
) {
    init {
        activeDispatcher = this
        attachCurrentThreadAsUiThreadIfUnset()
    }

    internal fun isPhysicallyOnUiThread(): Boolean {
        val tid = registeredUiThreadId.value
        return tid != 0 && GetCurrentThreadId().toInt() == tid
    }

    override fun isOnUiThread(): Boolean {
        if (!isPhysicallyOnUiThread()) {
            return false
        }
        return super.isOnUiThread()
    }

    override fun <T> runOnUiBlocking(block: () -> T): T {
        if (!WindowsApplicationNativeImpl.interactiveWin32GuiEnabled ||
            registeredUiThreadId.value == 0 ||
            isPhysicallyOnUiThread()
        ) {
            return super.runOnUiBlocking(block)
        }
        val doneEvent = CreateEventW(null, 1, 0, null as String?)
            ?: throw IllegalStateException("Win32 CreateEventW failed in WindowsUiThreadDispatcherNativeImpl.runOnUiBlocking")
        var value: Any? = null
        var failure: Throwable? = null
        dispatchToUi {
            try {
                value = block()
            } catch (t: Throwable) {
                failure = t
            } finally {
                SetEvent(doneEvent)
            }
        }
        try {
            WaitForSingleObject(doneEvent, INFINITE)
        } finally {
            CloseHandle(doneEvent)
        }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    override fun onUiTaskQueuedFromLogic() {
        if (!WindowsApplicationNativeImpl.interactiveWin32GuiEnabled) return
        val targetHwnd = Win32NativeWindowHost.resolveTimerHostHwnd()
        if (targetHwnd != null && IsWindow(targetHwnd) != 0) {
            PostMessageW(targetHwnd, Win32NativeWindowHost.WM_APP_UI_DISPATCH, 0uL, 0L)
        }
        val threadId = registeredUiThreadId.value
        if (threadId != 0 && GetCurrentThreadId().toInt() != threadId) {
            PostThreadMessageW(threadId.toUInt(), Win32NativeWindowHost.WM_APP_UI_DISPATCH, 0uL, 0L)
        }
    }

    companion object {
        private val registeredUiThreadId = AtomicInt(0)
        internal var activeDispatcher: WindowsUiThreadDispatcherNativeImpl? = null

        fun getRegisteredUiThreadId(): Int = registeredUiThreadId.value

        fun attachCurrentThreadAsUiThread() {
            registeredUiThreadId.value = GetCurrentThreadId().toInt()
            activeDispatcher?.bindCurrentThreadAsUiThread()
        }

        fun attachCurrentThreadAsUiThreadIfUnset() {
            registeredUiThreadId.compareAndSet(0, GetCurrentThreadId().toInt())
            activeDispatcher?.bindCurrentThreadAsUiThreadIfUnset()
        }

        internal fun clearUiThreadBinding() {
            registeredUiThreadId.value = 0
            activeDispatcher?.clearBoundUiThread()
        }

        fun drainPendingUiQueue(): Int {
            val dispatcher = activeDispatcher
            if (dispatcher != null) {
                return dispatcher.drainUiQueue()
            }
            GenericUiThreading.flushAllQueues()
            return 0
        }
    }
}
