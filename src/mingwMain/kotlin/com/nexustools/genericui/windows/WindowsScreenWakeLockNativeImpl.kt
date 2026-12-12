@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.system.WakeLockKind
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.wcstr
import platform.windows.CRITICAL_SECTION
import platform.windows.CloseHandle
import platform.windows.CreateEventW
import platform.windows.CreateThread
import platform.windows.ES_CONTINUOUS
import platform.windows.ES_DISPLAY_REQUIRED
import platform.windows.ES_SYSTEM_REQUIRED
import platform.windows.EnterCriticalSection
import platform.windows.HANDLE
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.InitializeCriticalSection
import platform.windows.LeaveCriticalSection
import platform.windows.POWER_REQUEST_CONTEXT_SIMPLE_STRING
import platform.windows.POWER_REQUEST_CONTEXT_VERSION
import platform.windows.PowerClearRequest
import platform.windows.PowerCreateRequest
import platform.windows.PowerSetRequest
import platform.windows.REASON_CONTEXT
import platform.windows.SetEvent
import platform.windows.SetThreadExecutionState
import platform.windows.WAIT_TIMEOUT
import platform.windows.WaitForSingleObject
import platform.windows._POWER_REQUEST_TYPE

private val win32DisplayWakeKeeperProc = staticCFunction { param: COpaquePointer? ->
    val stopEvent: HANDLE? = param
    val activeFlags = (ES_CONTINUOUS or ES_DISPLAY_REQUIRED or ES_SYSTEM_REQUIRED).toUInt()
    val resetIdleFlags = (ES_DISPLAY_REQUIRED or ES_SYSTEM_REQUIRED).toUInt()
    SetThreadExecutionState(activeFlags)
    if (stopEvent != null) {
        while (WaitForSingleObject(stopEvent, 30_000u) == WAIT_TIMEOUT.toUInt()) {
            SetThreadExecutionState(activeFlags)
            SetThreadExecutionState(resetIdleFlags)
        }
    }
    SetThreadExecutionState(ES_CONTINUOUS.toUInt())
    0u
}

private val win32SystemWakeKeeperProc = staticCFunction { param: COpaquePointer? ->
    val stopEvent: HANDLE? = param
    val activeFlags = (ES_CONTINUOUS or ES_SYSTEM_REQUIRED).toUInt()
    val resetIdleFlags = ES_SYSTEM_REQUIRED.toUInt()
    SetThreadExecutionState(activeFlags)
    if (stopEvent != null) {
        while (WaitForSingleObject(stopEvent, 30_000u) == WAIT_TIMEOUT.toUInt()) {
            SetThreadExecutionState(activeFlags)
            SetThreadExecutionState(resetIdleFlags)
        }
    }
    SetThreadExecutionState(ES_CONTINUOUS.toUInt())
    0u
}

/**
 * Win32 (`:desktop:mingw`) [ScreenWakeLockNativeImpl] backed by `PowerCreateRequest` /
 * `PowerSetRequest` / `PowerClearRequest` and a background `SetThreadExecutionState` keeper thread.
 */
internal class WindowsScreenWakeLockNativeImpl : ScreenWakeLockNativeImpl {

    private val lockPtr: CPointer<CRITICAL_SECTION> = nativeHeap.alloc<CRITICAL_SECTION>().also {
        InitializeCriticalSection(it.ptr)
    }.ptr

    private var powerRequestHandle: HANDLE? = null
    private var displayRequestActive: Boolean = false
    private var systemRequestActive: Boolean = false
    private var keeperStopEvent: HANDLE? = null
    private var keeperThreadHandle: HANDLE? = null
    private var activeKind: WakeLockKind? = null
    private var disposedState: Boolean = false

    @kotlin.concurrent.Volatile
    private var heldState: Boolean = false

    override val isHeld: Boolean
        get() = withLock { !disposedState && heldState }

    override val isDisposed: Boolean
        get() = withLock { disposedState }

    override fun acquire(reason: String, kind: WakeLockKind) {
        withLock {
            if (disposedState) return
            if (heldState && activeKind == kind) return
            if (heldState) {
                releaseAllLocked()
            }
            val safeReason = reason.ifBlank { "GenericUI Active Session" }
            val requireDisplay = kind != WakeLockKind.PARTIAL_CPU
            acquirePowerRequestLocked(safeReason, requireDisplay)
            startKeeperThreadLocked(requireDisplay)
            activeKind = kind
            heldState = (powerRequestHandle != null || keeperThreadHandle != null)
        }
    }

    override fun release() {
        withLock {
            if (!heldState) return
            releaseAllLocked()
            activeKind = null
            heldState = false
        }
    }

    override fun dispose() {
        withLock {
            if (disposedState) return
            disposedState = true
            releaseAllLocked()
            activeKind = null
            heldState = false
        }
    }

    private fun releaseAllLocked() {
        stopKeeperThreadLocked()
        releasePowerRequestLocked()
    }

    private fun acquirePowerRequestLocked(reason: String, requireDisplay: Boolean) = memScoped {
        if (powerRequestHandle != null) return@memScoped
        val ctx = alloc<REASON_CONTEXT>()
        ctx.Version = POWER_REQUEST_CONTEXT_VERSION.toUInt()
        ctx.Flags = POWER_REQUEST_CONTEXT_SIMPLE_STRING.toUInt()
        ctx.Reason.SimpleReasonString = reason.wcstr.ptr
        val handle = PowerCreateRequest(ctx.ptr)
        if (handle != null && handle != INVALID_HANDLE_VALUE) {
            powerRequestHandle = handle
            displayRequestActive = if (requireDisplay) {
                PowerSetRequest(handle, _POWER_REQUEST_TYPE.PowerRequestDisplayRequired) != 0
            } else {
                false
            }
            systemRequestActive = PowerSetRequest(handle, _POWER_REQUEST_TYPE.PowerRequestSystemRequired) != 0
        }
    }

    private fun releasePowerRequestLocked() {
        val handle = powerRequestHandle ?: return
        powerRequestHandle = null
        if (displayRequestActive) {
            PowerClearRequest(handle, _POWER_REQUEST_TYPE.PowerRequestDisplayRequired)
            displayRequestActive = false
        }
        if (systemRequestActive) {
            PowerClearRequest(handle, _POWER_REQUEST_TYPE.PowerRequestSystemRequired)
            systemRequestActive = false
        }
        CloseHandle(handle)
    }

    private fun startKeeperThreadLocked(requireDisplay: Boolean) {
        if (keeperThreadHandle != null) return
        val fallbackFlags = if (requireDisplay) {
            (ES_DISPLAY_REQUIRED or ES_SYSTEM_REQUIRED).toUInt()
        } else {
            ES_SYSTEM_REQUIRED.toUInt()
        }
        val evt = CreateEventW(null, 1, 0, null as String?)
        if (evt == null || evt == INVALID_HANDLE_VALUE) {
            SetThreadExecutionState(fallbackFlags)
            return
        }
        val proc = if (requireDisplay) win32DisplayWakeKeeperProc else win32SystemWakeKeeperProc
        val thread = CreateThread(null, 0uL, proc, evt, 0u, null)
        if (thread == null || thread == INVALID_HANDLE_VALUE) {
            CloseHandle(evt)
            SetThreadExecutionState(fallbackFlags)
            return
        }
        keeperStopEvent = evt
        keeperThreadHandle = thread
    }

    private fun stopKeeperThreadLocked() {
        val evt = keeperStopEvent
        val thread = keeperThreadHandle
        keeperStopEvent = null
        keeperThreadHandle = null
        if (evt != null) {
            SetEvent(evt)
        }
        if (thread != null) {
            WaitForSingleObject(thread, 2_000u)
            CloseHandle(thread)
        }
        if (evt != null) {
            CloseHandle(evt)
        }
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
