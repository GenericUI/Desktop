@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.system.ClipboardService
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.toLong
import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeString
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import kotlinx.cinterop.alloc
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr

/**
 * macOS AppKit (`NSPasteboard.generalPasteboard`) implementation of [ClipboardService].
 */
internal class MacosClipboardService : ClipboardService {

    private val mutex: CPointer<pthread_mutex_t> = nativeHeap.alloc<pthread_mutex_t>().also {
        pthread_mutex_init(it.ptr, null)
    }.ptr

    private var fallbackBuffer: String? = null
    private var disposedState: Boolean = false

    override val isDisposed: Boolean
        get() = withMutex { disposedState }

    override fun getText(): String? = withMutex {
        check(!disposedState) { "MacosClipboardService has been disposed." }
        val pb = NSPasteboard.generalPasteboard
        pb.stringForType(NSPasteboardTypeString) ?: fallbackBuffer
    }

    override fun setText(text: String) = withMutex {
        check(!disposedState) { "MacosClipboardService has been disposed." }
        fallbackBuffer = text
        val pb = NSPasteboard.generalPasteboard
        pb.clearContents()
        pb.setString(text, forType = NSPasteboardTypeString)
        Unit
    }

    override fun clear() = withMutex {
        check(!disposedState) { "MacosClipboardService has been disposed." }
        fallbackBuffer = null
        NSPasteboard.generalPasteboard.clearContents()
        Unit
    }

    override fun dispose() = withMutex {
        disposedState = true
        fallbackBuffer = null
    }

    private inline fun <T> withMutex(block: () -> T): T {
        pthread_mutex_lock(mutex)
        try {
            return block()
        } finally {
            pthread_mutex_unlock(mutex)
        }
    }
}
