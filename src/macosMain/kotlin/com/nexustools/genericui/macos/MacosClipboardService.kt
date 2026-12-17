@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.system.ClipboardService
import com.nexustools.knode.runtime.KNodePlatformLock
import platform.AppKit.NSPasteboard
import platform.AppKit.NSPasteboardTypeString

/**
 * macOS AppKit (`NSPasteboard.generalPasteboard`) implementation of [ClipboardService].
 */
internal class MacosClipboardService : ClipboardService {

    private val lock = KNodePlatformLock()

    private var fallbackBuffer: String? = null
    private var disposedState: Boolean = false

    override val isDisposed: Boolean
        get() = lock.withLock { disposedState }

    override fun getText(): String? = lock.withLock {
        check(!disposedState) { "MacosClipboardService has been disposed." }
        val pb = NSPasteboard.generalPasteboard
        pb.stringForType(NSPasteboardTypeString) ?: fallbackBuffer
    }

    override fun setText(text: String) = lock.withLock {
        check(!disposedState) { "MacosClipboardService has been disposed." }
        fallbackBuffer = text
        val pb = NSPasteboard.generalPasteboard
        pb.clearContents()
        pb.setString(text, forType = NSPasteboardTypeString)
        Unit
    }

    override fun clear() = lock.withLock {
        check(!disposedState) { "MacosClipboardService has been disposed." }
        fallbackBuffer = null
        NSPasteboard.generalPasteboard.clearContents()
        Unit
    }

    override fun dispose() = lock.withLock {
        disposedState = true
        fallbackBuffer = null
    }
}
