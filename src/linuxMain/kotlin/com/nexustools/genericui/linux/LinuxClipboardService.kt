@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.system.ClipboardService

/**
 * Native Linux toolkit-backed [ClipboardService] delegating directly to `GdkClipboard` (GTK4)
 * or `QClipboard` (KDE / Qt 6) without external subprocess shell-outs, throwing
 * [UnsupportedBackendCapabilityException] when no toolkit display/clipboard is active.
 */
internal class LinuxClipboardService(
    private val backendDisplayName: String,
    private val isToolkitAvailable: () -> Boolean,
    private val readToolkitText: () -> String?,
    private val writeToolkitText: (String) -> Boolean,
    private val clearToolkitClipboard: () -> Boolean
) : ClipboardService {

    private val lock = LinuxReentrantLock()
    private var disposedState: Boolean = false

    override val isDisposed: Boolean
        get() = lock.withLock { disposedState }

    override fun hasText(): Boolean = !getText().isNullOrEmpty()

    override fun getText(): String? {
        lock.withLock {
            check(!disposedState) { "LinuxClipboardService has been disposed." }
            requireAvailableLocked()
            return readToolkitText()
        }
    }

    override fun setText(text: String) {
        lock.withLock {
            check(!disposedState) { "LinuxClipboardService has been disposed." }
            requireAvailableLocked()
            if (text.isEmpty()) {
                if (!clearToolkitClipboard()) {
                    check(writeToolkitText("")) { "Failed to clear $backendDisplayName clipboard." }
                }
            } else {
                check(writeToolkitText(text)) { "Failed to set $backendDisplayName clipboard text." }
            }
        }
    }

    override fun clear() {
        lock.withLock {
            check(!disposedState) { "LinuxClipboardService has been disposed." }
            requireAvailableLocked()
            if (!clearToolkitClipboard()) {
                check(writeToolkitText("")) { "Failed to clear $backendDisplayName clipboard." }
            }
        }
    }

    override fun dispose() {
        lock.withLock {
            disposedState = true
        }
    }

    private fun requireAvailableLocked() {
        if (!isToolkitAvailable()) {
            throw UnsupportedBackendCapabilityException(
                capability = "clipboardService",
                backendName = backendDisplayName,
                message = "Native $backendDisplayName clipboard requires an active toolkit display session."
            )
        }
    }
}
