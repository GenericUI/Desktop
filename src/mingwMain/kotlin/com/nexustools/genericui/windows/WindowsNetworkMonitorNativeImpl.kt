@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.system.DesktopNetworkMonitorNativeImpl
import com.nexustools.knode.exception.KNodeSystemException
import com.nexustools.knode.modules.os.KNodeOs
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.value
import platform.windows.CloseHandle
import platform.windows.CreateEventW
import platform.windows.GetCurrentThreadId
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HANDLE
import platform.windows.HANDLEVar
import platform.windows.INFINITE
import platform.windows.LoadLibraryW
import platform.windows.NO_ERROR
import platform.windows.QueueUserWorkItem
import platform.windows.ResetEvent
import platform.windows.SetEvent
import platform.windows.WT_EXECUTEDEFAULT
import platform.windows.WaitForSingleObject

/**
 * Windows network connectivity monitor backed by [KNodeOs.networkInterfaces] (`iphlpapi.dll`
 * `GetAdaptersAddresses` via typed cinterop) and `NotifyIpInterfaceChange` / `CancelMibChangeNotify2`.
 */
internal class WindowsNetworkMonitorNativeImpl : DesktopNetworkMonitorNativeImpl(
    backendToolkit = "Windows iphlpapi GetAdaptersAddresses / NotifyIpInterfaceChange"
) {
    private val lock = KNodePlatformLock()
    private var notificationHandle: HANDLE? = null
    private var callbackContextRef: StableRef<CallbackContext>? = null

    init {
        onlineState = queryLiveConnectivity() ?: true
    }

    override fun isOnline(): Boolean {
        check(!isDisposed) { "$backendToolkit network monitor has been disposed." }
        val live = queryLiveConnectivity()
        if (live != null) {
            lock.withLock { onlineState = live }
            return live
        }
        return lock.withLock { onlineState } ?: true
    }

    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {
        super.setOnConnectivityChanged(listener)
        if (isDisposed) return
        if (listener != null) {
            ensureIpChangeNotificationRegistered()
        } else {
            unregisterIpChangeNotification()
        }
    }

    internal fun handleNativeInterfaceChange() {
        if (isDisposed) return
        val live = queryLiveConnectivity() ?: return
        val listenerToNotify = lock.withLock {
            if (isDisposed || onlineState == live) {
                null
            } else {
                onlineState = live
                onConnectivityChangedListener
            }
        }
        listenerToNotify?.invoke(live)
    }

    override fun dispose() {
        unregisterIpChangeNotification()
        super.dispose()
    }

    private fun queryLiveConnectivity(): Boolean? =
        try {
            KNodeOs.networkInterfaces().values.any { entries ->
                entries.any { !it.internal }
            }
        } catch (_: KNodeSystemException) {
            null
        }

    private fun ensureIpChangeNotificationRegistered() {
        val fnNotify = fnNotifyIpInterfaceChange ?: return
        lock.withLock {
            if (notificationHandle != null || isDisposed) return@withLock
            val ctx = CallbackContext(this)
            val ref = StableRef.create(ctx)
            val ok = memScoped {
                val hVar = alloc<HANDLEVar>()
                val status = fnNotify(
                    AF_UNSPEC_U.toUShort(),
                    staticCFunction(::win32IpInterfaceChangedTrampoline),
                    ref.asCPointer(),
                    0.toUByte(),
                    hVar.ptr
                )
                if (status == NO_ERROR) {
                    notificationHandle = hVar.value
                    callbackContextRef = ref
                    true
                } else {
                    false
                }
            }
            if (!ok) {
                ctx.closeEvent()
                ref.dispose()
            }
        }
    }

    private fun unregisterIpChangeNotification() {
        val (handle, ref) = lock.withLock {
            val h = notificationHandle
            val r = callbackContextRef
            notificationHandle = null
            callbackContextRef = null
            h to r
        }
        if (ref == null) {
            if (handle != null) {
                fnCancelMibChangeNotify2?.invoke(handle)
            }
            return
        }
        val ctx = ref.get()
        val onCallbackThread = ctx.markCancelledAndCheckCurrentThread()
        if (onCallbackThread) {
            // CancelMibChangeNotify2 and awaiting in-flight drain cannot run synchronously on the
            // callback thread itself; hand off cancellation + drain + StableRef disposal to a worker.
            val work = DeferredCancelWork(handle, ref)
            val workRef = StableRef.create(work)
            if (QueueUserWorkItem(
                    staticCFunction(::win32DeferredCancelWorkerProc),
                    workRef.asCPointer(),
                    WT_EXECUTEDEFAULT.toUInt()
                ) == 0
            ) {
                // Keep callbackContextRef alive (cancelled, targetMonitor == null) to avoid UAF.
                workRef.dispose()
            }
            return
        }
        cancelAwaitAndDisposeRef(handle, ref)
    }

    internal class CallbackContext(monitor: WindowsNetworkMonitorNativeImpl) {
        private val stateLock = KNodePlatformLock()
        private var targetMonitor: WindowsNetworkMonitorNativeImpl? = monitor
        private var cancelled: Boolean = false
        private var inFlightCount: Int = 0
        private val activeThreadIds = HashSet<UInt>()
        private var drainedEvent: HANDLE? = CreateEventW(null, 1, 1, null as String?)

        fun invokeCallback() {
            val tid = GetCurrentThreadId()
            val monitor = stateLock.withLock {
                if (cancelled) return
                val m = targetMonitor ?: return
                inFlightCount++
                activeThreadIds.add(tid)
                drainedEvent?.let { ResetEvent(it) }
                m
            }
            try {
                monitor.handleNativeInterfaceChange()
            } finally {
                stateLock.withLock {
                    activeThreadIds.remove(tid)
                    inFlightCount--
                    if (inFlightCount == 0) {
                        drainedEvent?.let { SetEvent(it) }
                    }
                }
            }
        }

        fun markCancelledAndCheckCurrentThread(): Boolean {
            val tid = GetCurrentThreadId()
            return stateLock.withLock {
                cancelled = true
                targetMonitor = null
                tid in activeThreadIds
            }
        }

        fun awaitInFlightAndClose(): Boolean {
            val (ev, needWait) = stateLock.withLock {
                drainedEvent to (inFlightCount > 0)
            }
            if (needWait && ev != null) {
                WaitForSingleObject(ev, INFINITE)
            }
            val stillInFlight = stateLock.withLock { inFlightCount > 0 }
            if (!stillInFlight) {
                closeEvent()
            }
            return !stillInFlight
        }

        fun closeEvent() {
            val ev = stateLock.withLock {
                val e = drainedEvent
                drainedEvent = null
                e
            }
            if (ev != null) {
                CloseHandle(ev)
            }
        }
    }

    internal class DeferredCancelWork(
        val handle: HANDLE?,
        val contextRef: StableRef<CallbackContext>
    )

    internal companion object {
        private const val AF_UNSPEC_U = 0u
        private const val ERROR_CALL_NOT_IMPLEMENTED = 120

        private val iphlpapiModule by lazy {
            GetModuleHandleW("iphlpapi.dll") ?: LoadLibraryW("iphlpapi.dll")
        }

        private val fnNotifyIpInterfaceChange: CPointer<
            CFunction<(UShort, COpaquePointer?, COpaquePointer?, UByte, CPointer<HANDLEVar>) -> Int>
        >? by lazy {
            iphlpapiModule?.let { mod ->
                GetProcAddress(mod, "NotifyIpInterfaceChange")?.reinterpret()
            }
        }

        private val fnCancelMibChangeNotify2: CPointer<
            CFunction<(HANDLE?) -> Int>
        >? by lazy {
            iphlpapiModule?.let { mod ->
                GetProcAddress(mod, "CancelMibChangeNotify2")?.reinterpret()
            }
        }

        internal fun cancelAwaitAndDisposeRef(
            handle: HANDLE?,
            ref: StableRef<CallbackContext>
        ) {
            val ctx = ref.get()
            val cancelOk = if (handle != null) {
                val cancelFn = fnCancelMibChangeNotify2
                if (cancelFn != null) {
                    cancelFn.invoke(handle) == NO_ERROR
                } else {
                    false
                }
            } else {
                true
            }
            val drained = ctx.awaitInFlightAndClose()
            if (cancelOk && drained) {
                ref.dispose()
            }
        }
    }
}

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun win32IpInterfaceChangedTrampoline(
    callerContext: COpaquePointer?,
    row: COpaquePointer?,
    notificationType: Int
) {
    val ptr = callerContext ?: return
    ptr.asStableRef<WindowsNetworkMonitorNativeImpl.CallbackContext>().get().invokeCallback()
}

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun win32DeferredCancelWorkerProc(param: COpaquePointer?): UInt {
    val workRef = param?.asStableRef<WindowsNetworkMonitorNativeImpl.DeferredCancelWork>() ?: return 0u
    val work = workRef.get()
    workRef.dispose()
    WindowsNetworkMonitorNativeImpl.cancelAwaitAndDisposeRef(work.handle, work.contextRef)
    return 0u
}
