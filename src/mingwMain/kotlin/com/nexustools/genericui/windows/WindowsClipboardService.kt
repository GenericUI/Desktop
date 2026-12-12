@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.system.ClipboardService
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.usePinned
import platform.posix.memcpy
import platform.windows.CF_UNICODETEXT
import platform.windows.CRITICAL_SECTION
import platform.windows.CloseClipboard
import platform.windows.EmptyClipboard
import platform.windows.EnterCriticalSection
import platform.windows.GMEM_MOVEABLE
import platform.windows.GetClipboardData
import platform.windows.GlobalAlloc
import platform.windows.GlobalFree
import platform.windows.GlobalLock
import platform.windows.GlobalUnlock
import platform.windows.InitializeCriticalSection
import platform.windows.LeaveCriticalSection
import platform.windows.OpenClipboard
import platform.windows.SetClipboardData
import platform.windows.Sleep

/**
 * Win32 clipboard implementation of [ClipboardService] backed by `CF_UNICODETEXT`.
 * Maintains an in-memory fallback buffer when the desktop station clipboard cannot be opened
 * (for example, in non-interactive CI runners or while another process holds the clipboard lock).
 */
internal class WindowsClipboardService : ClipboardService {

    private val lockPtr: CPointer<CRITICAL_SECTION> = nativeHeap.alloc<CRITICAL_SECTION>().also {
        InitializeCriticalSection(it.ptr)
    }.ptr

    private var fallbackBuffer: String? = null
    private var lastWriteSyncedToWin32: Boolean = true
    private var disposedState: Boolean = false

    override val isDisposed: Boolean
        get() = withLock { disposedState }

    override fun getText(): String? = withLock {
        check(!disposedState) { "WindowsClipboardService has been disposed." }
        if (!tryOpenClipboard()) {
            return@withLock fallbackBuffer
        }
        try {
            val handle = GetClipboardData(CF_UNICODETEXT.convert())
            if (handle == null) {
                return@withLock if (lastWriteSyncedToWin32) null else fallbackBuffer
            }
            val locked = GlobalLock(handle)
                ?: return@withLock if (lastWriteSyncedToWin32) null else fallbackBuffer
            try {
                val utf16Ptr: CPointer<UShortVar> = locked.reinterpret()
                utf16Ptr.toKStringFromUtf16()
            } finally {
                GlobalUnlock(handle)
            }
        } finally {
            CloseClipboard()
        }
    }

    override fun setText(text: String) = withLock {
        check(!disposedState) { "WindowsClipboardService has been disposed." }
        fallbackBuffer = text
        lastWriteSyncedToWin32 = tryWriteWin32Clipboard(text)
    }

    override fun clear() = withLock {
        check(!disposedState) { "WindowsClipboardService has been disposed." }
        fallbackBuffer = null
        if (!tryOpenClipboard()) {
            lastWriteSyncedToWin32 = false
            return@withLock
        }
        try {
            lastWriteSyncedToWin32 = EmptyClipboard() != 0
        } finally {
            CloseClipboard()
        }
    }

    override fun dispose() = withLock {
        disposedState = true
        fallbackBuffer = null
        lastWriteSyncedToWin32 = false
    }

    private fun tryWriteWin32Clipboard(text: String): Boolean {
        if (!tryOpenClipboard()) return false
        try {
            if (EmptyClipboard() == 0) return false
            val utf16 = CharArray(text.length + 1)
            for (i in text.indices) {
                utf16[i] = text[i]
            }
            utf16[text.length] = '\u0000'
            val byteCount = utf16.size * 2
            val hGlobal = GlobalAlloc(GMEM_MOVEABLE.toUInt(), byteCount.toULong()) ?: return false
            val locked = GlobalLock(hGlobal)
            if (locked == null) {
                GlobalFree(hGlobal)
                return false
            }
            utf16.usePinned { pinned ->
                memcpy(locked, pinned.addressOf(0), byteCount.toULong())
            }
            GlobalUnlock(hGlobal)
            if (SetClipboardData(CF_UNICODETEXT.convert(), hGlobal) == null) {
                GlobalFree(hGlobal)
                return false
            }
            return true
        } finally {
            CloseClipboard()
        }
    }

    private fun tryOpenClipboard(): Boolean {
        repeat(5) { attempt ->
            if (OpenClipboard(null) != 0) return true
            if (attempt < 4) {
                Sleep(2u)
            }
        }
        return false
    }

    private inline fun <T> withLock(block: () -> T): T {
        EnterCriticalSection(lockPtr)
        try {
            return block()
        } finally {
            LeaveCriticalSection(lockPtr)
        }
    }
}
