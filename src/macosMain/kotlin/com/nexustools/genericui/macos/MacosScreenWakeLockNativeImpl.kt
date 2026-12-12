@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.system.WakeLockKind
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Foundation.NSActivityIdleDisplaySleepDisabled
import platform.Foundation.NSActivityIdleSystemSleepDisabled
import platform.Foundation.NSActivityUserInitiated
import platform.Foundation.NSProcessInfo
import platform.Foundation.beginActivityWithOptions
import platform.Foundation.endActivity
import platform.IOKit.IOPMAssertionCreateWithName
import platform.IOKit.IOPMAssertionRelease
import platform.IOKit.kIOPMAssertionLevelOn
import platform.darwin.NSObjectProtocol
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock

/**
 * macOS (`:desktop:macos`) [ScreenWakeLockNativeImpl] backed by `IOKit`
 * (`IOPMAssertionCreateWithName` / `IOPMAssertionRelease`) and AppKit/Foundation
 * [NSProcessInfo.beginActivityWithOptions].
 */
internal class MacosScreenWakeLockNativeImpl : ScreenWakeLockNativeImpl {

    private val mutex: CPointer<pthread_mutex_t> = nativeHeap.alloc<pthread_mutex_t>().also {
        pthread_mutex_init(it.ptr, null)
    }.ptr

    private var displayAssertionId: UInt = 0u
    private var systemAssertionId: UInt = 0u
    private var processActivityToken: NSObjectProtocol? = null
    private var heldState: Boolean = false
    private var activeKind: WakeLockKind? = null
    private var disposedState: Boolean = false

    override val isHeld: Boolean
        get() = withMutex { !disposedState && heldState }

    override val isDisposed: Boolean
        get() = withMutex { disposedState }

    override fun acquire(reason: String, kind: WakeLockKind) {
        withMutex {
            if (disposedState) return
            if (heldState && activeKind == kind) return
            if (heldState) {
                releaseAssertionsLocked()
            }
            val safeReason = reason.ifBlank { "GenericUI Active Session" }
            val requireDisplay = kind != WakeLockKind.PARTIAL_CPU
            if (requireDisplay && displayAssertionId == 0u) {
                displayAssertionId = createAssertion("PreventUserIdleDisplaySleep", safeReason)
            }
            if (systemAssertionId == 0u) {
                systemAssertionId = createAssertion("PreventUserIdleSystemSleep", safeReason)
            }
            if (processActivityToken == null) {
                val baseOptions = NSActivityIdleSystemSleepDisabled or NSActivityUserInitiated
                val options = if (requireDisplay) baseOptions or NSActivityIdleDisplaySleepDisabled else baseOptions
                processActivityToken = NSProcessInfo.processInfo.beginActivityWithOptions(options, reason = safeReason)
            }
            activeKind = kind
            heldState = (displayAssertionId != 0u || systemAssertionId != 0u || processActivityToken != null)
        }
    }

    override fun release() {
        withMutex {
            if (!heldState) return
            releaseAssertionsLocked()
            activeKind = null
            heldState = false
        }
    }

    override fun dispose() {
        withMutex {
            if (disposedState) return
            disposedState = true
            releaseAssertionsLocked()
            activeKind = null
            heldState = false
        }
    }

    private fun releaseAssertionsLocked() {
        val dispId = displayAssertionId
        displayAssertionId = 0u
        if (dispId != 0u) {
            IOPMAssertionRelease(dispId)
        }
        val sysId = systemAssertionId
        systemAssertionId = 0u
        if (sysId != 0u) {
            IOPMAssertionRelease(sysId)
        }
        val token = processActivityToken
        processActivityToken = null
        if (token != null) {
            NSProcessInfo.processInfo.endActivity(token)
        }
    }

    private fun createAssertion(typeString: String, reason: String): UInt = memScoped {
        val typeCf = CFStringCreateWithCString(null, typeString, kCFStringEncodingUTF8) ?: return 0u
        val reasonCf = CFStringCreateWithCString(null, reason, kCFStringEncodingUTF8)
        if (reasonCf == null) {
            CFRelease(typeCf)
            return 0u
        }
        try {
            val assertionVar = alloc<UIntVar>()
            assertionVar.value = 0u
            val kr = IOPMAssertionCreateWithName(
                typeCf,
                kIOPMAssertionLevelOn.toUInt(),
                reasonCf,
                assertionVar.ptr
            )
            if (kr == 0) assertionVar.value else 0u
        } finally {
            CFRelease(reasonCf)
            CFRelease(typeCf)
        }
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
