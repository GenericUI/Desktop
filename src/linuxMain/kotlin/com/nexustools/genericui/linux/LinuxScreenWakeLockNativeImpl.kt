@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.system.WakeLockKind
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.toKString
import platform.posix.F_OK
import platform.posix.access
import platform.posix.getenv

/**
 * Linux (`:desktop:gtk` / `:desktop:kde`) [ScreenWakeLockNativeImpl] inhibiting screen blanking
 * and idle suspend over session DBus via [LinuxGlibGioBindings] (`org.freedesktop.ScreenSaver`,
 * `org.freedesktop.portal.Inhibit`, and `org.gnome.SessionManager`).
 */
internal class LinuxScreenWakeLockNativeImpl : ScreenWakeLockNativeImpl {

    private val lock = LinuxReentrantLock()
    private var sessionBus: COpaquePointer? = null
    private var fdoCookie: UInt = 0u
    private var fdoPath: String = "/org/freedesktop/ScreenSaver"
    private var gnomeCookie: UInt = 0u
    private var heldState: Boolean = false
    private var activeKind: WakeLockKind? = null
    private var disposedState: Boolean = false

    override val isHeld: Boolean
        get() = lock.withLock { !disposedState && heldState }

    override val isDisposed: Boolean
        get() = lock.withLock { disposedState }

    override fun acquire(reason: String, kind: WakeLockKind) {
        lock.withLock {
            if (disposedState) return
            if (heldState && activeKind == kind) return
            if (heldState) {
                releaseDbusInhibitsLocked()
            }
            val safeReason = reason.ifBlank { "GenericUI Active Session" }
            val bus = ensureSessionBusLocked()
            if (bus != null) {
                if (kind != WakeLockKind.PARTIAL_CPU) {
                    acquireFdoScreenSaverLocked(bus, safeReason)
                }
                acquireGnomeSessionLocked(bus, safeReason, kind)
            }
            val acquired = fdoCookie != 0u || gnomeCookie != 0u
            activeKind = if (acquired) kind else null
            heldState = acquired
        }
    }

    override fun release() {
        lock.withLock {
            if (!heldState) return
            releaseDbusInhibitsLocked()
            activeKind = null
            heldState = false
        }
    }

    override fun dispose() {
        val busToFree = lock.withLock {
            if (disposedState) return
            disposedState = true
            releaseDbusInhibitsLocked()
            activeKind = null
            heldState = false
            val b = sessionBus
            sessionBus = null
            b
        }
        if (busToFree != null) {
            LinuxGlibGioBindings.objectUnref(busToFree)
        }
    }

    private fun acquireFdoScreenSaverLocked(bus: COpaquePointer, reason: String) {
        if (fdoCookie != 0u) return
        for (objPath in listOf("/org/freedesktop/ScreenSaver", "/ScreenSaver")) {
            val appVar = LinuxGlibGioBindings.variantNewString(APP_NAME) ?: return
            val reasonVar = LinuxGlibGioBindings.variantNewString(reason) ?: run {
                LinuxGlibGioBindings.variantUnref(appVar)
                return
            }
            val params = LinuxGlibGioBindings.variantNewTuple(listOf(appVar, reasonVar)) ?: run {
                LinuxGlibGioBindings.variantUnref(appVar)
                LinuxGlibGioBindings.variantUnref(reasonVar)
                return
            }
            val (reply, err) = LinuxGlibGioBindings.dbusCallSyncWithError(
                connection = bus,
                busName = "org.freedesktop.ScreenSaver",
                objectPath = objPath,
                interfaceName = "org.freedesktop.ScreenSaver",
                methodName = "Inhibit",
                parameters = params,
                timeoutMs = 1500
            )
            if (err == null && reply != null) {
                try {
                    val child = LinuxGlibGioBindings.variantGetChildValue(reply, 0)
                    try {
                        val cookie = if (child != null) LinuxGlibGioBindings.variantGetUint32(child) else 0u
                        if (cookie != 0u) {
                            fdoCookie = cookie
                            fdoPath = objPath
                            return
                        }
                    } finally {
                        LinuxGlibGioBindings.variantUnref(child)
                    }
                } finally {
                    LinuxGlibGioBindings.variantUnref(reply)
                }
            } else {
                LinuxGlibGioBindings.variantUnref(reply)
            }
        }
    }

    private fun acquireGnomeSessionLocked(bus: COpaquePointer, reason: String, kind: WakeLockKind) {
        if (gnomeCookie != 0u) return
        val flags = when (kind) {
            WakeLockKind.PARTIAL_CPU -> GNOME_INHIBIT_SUSPEND_FLAG
            WakeLockKind.SCREEN_DIM, WakeLockKind.SCREEN_BRIGHT ->
                GNOME_INHIBIT_IDLE_FLAG or GNOME_INHIBIT_SUSPEND_FLAG
        }
        val appVar = LinuxGlibGioBindings.variantNewString(APP_NAME) ?: return
        val xidVar = LinuxGlibGioBindings.variantNewUint32(0u) ?: run {
            LinuxGlibGioBindings.variantUnref(appVar)
            return
        }
        val reasonVar = LinuxGlibGioBindings.variantNewString(reason) ?: run {
            LinuxGlibGioBindings.variantUnref(appVar)
            LinuxGlibGioBindings.variantUnref(xidVar)
            return
        }
        val flagsVar = LinuxGlibGioBindings.variantNewUint32(flags) ?: run {
            LinuxGlibGioBindings.variantUnref(appVar)
            LinuxGlibGioBindings.variantUnref(xidVar)
            LinuxGlibGioBindings.variantUnref(reasonVar)
            return
        }
        val params = LinuxGlibGioBindings.variantNewTuple(listOf(appVar, xidVar, reasonVar, flagsVar)) ?: run {
            LinuxGlibGioBindings.variantUnref(appVar)
            LinuxGlibGioBindings.variantUnref(xidVar)
            LinuxGlibGioBindings.variantUnref(reasonVar)
            LinuxGlibGioBindings.variantUnref(flagsVar)
            return
        }
        val (reply, err) = LinuxGlibGioBindings.dbusCallSyncWithError(
            connection = bus,
            busName = "org.gnome.SessionManager",
            objectPath = "/org/gnome/SessionManager",
            interfaceName = "org.gnome.SessionManager",
            methodName = "Inhibit",
            parameters = params,
            timeoutMs = 1500
        )
        if (err == null && reply != null) {
            try {
                val child = LinuxGlibGioBindings.variantGetChildValue(reply, 0)
                try {
                    val cookie = if (child != null) LinuxGlibGioBindings.variantGetUint32(child) else 0u
                    if (cookie != 0u) {
                        gnomeCookie = cookie
                    }
                } finally {
                    LinuxGlibGioBindings.variantUnref(child)
                }
            } finally {
                LinuxGlibGioBindings.variantUnref(reply)
            }
        } else {
            LinuxGlibGioBindings.variantUnref(reply)
        }
    }

    private fun releaseDbusInhibitsLocked() {
        val bus = sessionBus
        val activeFdo = fdoCookie
        fdoCookie = 0u
        val activeGnome = gnomeCookie
        gnomeCookie = 0u
        if (bus == null) return

        if (activeFdo != 0u) {
            val arg = LinuxGlibGioBindings.variantNewUint32(activeFdo)
            val params = arg?.let { LinuxGlibGioBindings.variantNewTuple(listOf(it)) }
            if (params == null) {
                LinuxGlibGioBindings.variantUnref(arg)
            } else {
                val reply = LinuxGlibGioBindings.dbusCallSync(
                    connection = bus,
                    busName = "org.freedesktop.ScreenSaver",
                    objectPath = fdoPath,
                    interfaceName = "org.freedesktop.ScreenSaver",
                    methodName = "UnInhibit",
                    parameters = params,
                    timeoutMs = 1500
                )
                LinuxGlibGioBindings.variantUnref(reply)
            }
        }
        if (activeGnome != 0u) {
            val arg = LinuxGlibGioBindings.variantNewUint32(activeGnome)
            val params = arg?.let { LinuxGlibGioBindings.variantNewTuple(listOf(it)) }
            if (params == null) {
                LinuxGlibGioBindings.variantUnref(arg)
            } else {
                val reply = LinuxGlibGioBindings.dbusCallSync(
                    connection = bus,
                    busName = "org.gnome.SessionManager",
                    objectPath = "/org/gnome/SessionManager",
                    interfaceName = "org.gnome.SessionManager",
                    methodName = "Uninhibit",
                    parameters = params,
                    timeoutMs = 1500
                )
                LinuxGlibGioBindings.variantUnref(reply)
            }
        }
    }

    private fun ensureSessionBusLocked(): COpaquePointer? {
        sessionBus?.let { return it }
        if (!hasSessionBusEnvironment()) return null
        val bus = LinuxGlibGioBindings.busGetSessionSync() ?: return null
        sessionBus = bus
        return bus
    }

    private fun hasSessionBusEnvironment(): Boolean {
        if (!getenv("DBUS_SESSION_BUS_ADDRESS")?.toKString().isNullOrBlank()) return true
        val runtimeDir = getenv("XDG_RUNTIME_DIR")?.toKString()?.takeIf { it.isNotBlank() } ?: return false
        val busPath = "${runtimeDir.trimEnd('/')}/bus"
        return access(busPath, F_OK) == 0
    }

    private companion object {
        const val APP_NAME: String = "GenericUI"
        const val GNOME_INHIBIT_SUSPEND_FLAG: UInt = 4u
        const val GNOME_INHIBIT_IDLE_FLAG: UInt = 8u
    }
}
