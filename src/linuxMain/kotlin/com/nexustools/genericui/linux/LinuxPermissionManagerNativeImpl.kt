@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.desktop.system.DesktopPermissionManagerNativeImpl
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.permission.PermissionId
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.toKString
import platform.posix.F_OK
import platform.posix.R_OK
import platform.posix.W_OK
import platform.posix.access
import platform.posix.getenv

/**
 * Linux (`:desktop:gtk` / `:desktop:kde`) implementation of [com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl]
 * inspecting XDG Desktop Portal (`org.freedesktop.impl.portal.PermissionStore`), DBus session
 * services (`org.freedesktop.Notifications`, `org.freedesktop.portal.Desktop`), Flatpak/Snap sandbox
 * environment flags, and POSIX storage access (`R_OK` / `W_OK`), while honoring explicit
 * [setPermissionOverride] entries.
 */
internal class LinuxPermissionManagerNativeImpl(
    private val backendName: String = BackendTarget.Gtk.id
) : DesktopPermissionManagerNativeImpl(
    backendToolkit = "XDG Desktop Portal PermissionStore"
) {
    private val lock = LinuxReentrantLock()
    private var sessionBus: COpaquePointer? = null

    var runtimePermissionHandler: ((PermissionId, (PermissionStatus) -> Unit) -> Unit)? = null

    override fun checkPermission(permission: PermissionId): PermissionStatus {
        lock.withLock {
            check(!isDisposed) { "$backendToolkit permission manager has been disposed." }
            permissionStates[permission]?.let { return it }
        }

        return when (permission) {
            PermissionId.SYSTEM_TRAY -> checkSystemTrayStatus()
            PermissionId.STORAGE_READ -> checkPosixStorageAccess(R_OK)
            PermissionId.STORAGE_WRITE -> checkPosixStorageAccess(W_OK)
            else -> when (permission.id.lowercase()) {
                "notifications" -> checkPortalOrDbusNotificationStatus()
                "camera" -> checkPortalPermission(table = "devices", id = "camera")
                "microphone" -> checkPortalPermission(table = "devices", id = "microphone")
                "location" -> checkPortalPermission(table = "location", id = "location")
                else -> throw UnsupportedBackendCapabilityException(
                    capability = "permission.${permission.id}",
                    backendName = backendName,
                    message = "$backendToolkit does not support permission check for '${permission.id}'."
                )
            }
        }
    }

    override fun requestPermission(permission: PermissionId, onResult: (PermissionStatus) -> Unit) {
        val override = lock.withLock {
            check(!isDisposed) { "$backendToolkit permission manager has been disposed." }
            permissionStates[permission]
        }
        if (override != null) {
            onResult(override)
            return
        }

        val handler = runtimePermissionHandler
        if (handler != null) {
            handler(permission) { resolved ->
                lock.withLock {
                    if (!isDisposed) {
                        permissionStates[permission] = resolved
                    }
                }
                onResult(resolved)
            }
            return
        }

        onResult(checkPermission(permission))
    }

    override fun dispose() {
        runtimePermissionHandler = null
        val bus = lock.withLock {
            val existing = sessionBus
            sessionBus = null
            super.dispose()
            existing
        }
        if (bus != null) {
            LinuxGlibGioBindings.objectUnref(bus)
        }
    }

    private fun checkSystemTrayStatus(): PermissionStatus {
        val hasDisplay = !envString("DISPLAY").isNullOrBlank() || !envString("WAYLAND_DISPLAY").isNullOrBlank()
        val hasDbus = hasSessionBusEnvironment()
        return if (hasDisplay || hasDbus) {
            PermissionStatus.GRANTED
        } else {
            PermissionStatus.NOT_APPLICABLE
        }
    }

    private fun checkPosixStorageAccess(mode: Int): PermissionStatus {
        val home = envString("HOME")?.takeIf { it.isNotBlank() } ?: "."
        return if (access(home, mode) == 0) {
            PermissionStatus.GRANTED
        } else {
            PermissionStatus.DENIED
        }
    }

    private fun checkPortalOrDbusNotificationStatus(): PermissionStatus {
        queryPortalPermissionStore(table = "notifications", id = "notification")?.let { return it }
        val bus = ensureSessionBus()
        if (bus != null) {
            if (dbusNameHasOwner(bus, "org.freedesktop.Notifications") == true) {
                return PermissionStatus.GRANTED
            }
            if (dbusNameHasOwner(bus, "org.freedesktop.portal.Desktop") == true) {
                return PermissionStatus.PROMPT_REQUIRED
            }
        }
        return PermissionStatus.NOT_APPLICABLE
    }

    private fun checkPortalPermission(table: String, id: String): PermissionStatus {
        queryPortalPermissionStore(table = table, id = id)?.let { return it }
        val bus = ensureSessionBus()
        if (bus != null && dbusNameHasOwner(bus, "org.freedesktop.portal.Desktop") == true) {
            return PermissionStatus.PROMPT_REQUIRED
        }
        val sandboxed = !envString("FLATPAK_ID").isNullOrBlank() || !envString("SNAP").isNullOrBlank()
        return if (sandboxed) PermissionStatus.PROMPT_REQUIRED else PermissionStatus.NOT_APPLICABLE
    }

    private fun queryPortalPermissionStore(table: String, id: String): PermissionStatus? {
        val bus = ensureSessionBus() ?: return null
        val tableVar = LinuxGlibGioBindings.variantNewString(table) ?: return null
        val idVar = LinuxGlibGioBindings.variantNewString(id) ?: run {
            LinuxGlibGioBindings.variantUnref(tableVar)
            return null
        }
        val params = LinuxGlibGioBindings.variantNewTuple(listOf(tableVar, idVar)) ?: run {
            LinuxGlibGioBindings.variantUnref(tableVar)
            LinuxGlibGioBindings.variantUnref(idVar)
            return null
        }
        val (reply, err) = LinuxGlibGioBindings.dbusCallSyncWithError(
            connection = bus,
            busName = PORTAL_PERMISSION_BUS_NAME,
            objectPath = PORTAL_PERMISSION_OBJECT_PATH,
            interfaceName = PORTAL_PERMISSION_INTERFACE,
            methodName = "Lookup",
            parameters = params,
            timeoutMs = 1500
        )
        if (err != null || reply == null) {
            LinuxGlibGioBindings.variantUnref(reply)
            return null
        }
        return try {
            val permissionsDict = LinuxGlibGioBindings.variantGetChildValue(reply, 0)
            try {
                parsePermissionStoreDictionary(permissionsDict)
            } finally {
                LinuxGlibGioBindings.variantUnref(permissionsDict)
            }
        } finally {
            LinuxGlibGioBindings.variantUnref(reply)
        }
    }

    private fun parsePermissionStoreDictionary(dictVariant: COpaquePointer?): PermissionStatus? {
        if (dictVariant == null) return null
        val entryCount = LinuxGlibGioBindings.variantNChildren(dictVariant)
        if (entryCount <= 0) return null
        val appIdHint = envString("FLATPAK_ID")?.takeIf { it.isNotBlank() }

        var fallbackStatus: PermissionStatus? = null
        for (i in 0 until entryCount) {
            val entry = LinuxGlibGioBindings.variantGetChildValue(dictVariant, i) ?: continue
            try {
                val keyVar = LinuxGlibGioBindings.variantGetChildValue(entry, 0)
                val valArrayVar = LinuxGlibGioBindings.variantGetChildValue(entry, 1)
                try {
                    val key = LinuxGlibGioBindings.variantGetString(keyVar).orEmpty()
                    val firstPerm = if (valArrayVar != null && LinuxGlibGioBindings.variantNChildren(valArrayVar) > 0) {
                        val firstElem = LinuxGlibGioBindings.variantGetChildValue(valArrayVar, 0)
                        try {
                            LinuxGlibGioBindings.variantGetString(firstElem)
                        } finally {
                            LinuxGlibGioBindings.variantUnref(firstElem)
                        }
                    } else {
                        null
                    }
                    val mapped = mapPortalPermissionToken(firstPerm)
                    if (mapped != null) {
                        if (appIdHint != null && key == appIdHint) {
                            return mapped
                        }
                        if (key.isEmpty() || fallbackStatus == null) {
                            fallbackStatus = mapped
                        }
                    }
                } finally {
                    LinuxGlibGioBindings.variantUnref(keyVar)
                    LinuxGlibGioBindings.variantUnref(valArrayVar)
                }
            } finally {
                LinuxGlibGioBindings.variantUnref(entry)
            }
        }
        return fallbackStatus
    }

    private fun dbusNameHasOwner(bus: COpaquePointer, busName: String): Boolean? {
        val nameVar = LinuxGlibGioBindings.variantNewString(busName) ?: return null
        val params = LinuxGlibGioBindings.variantNewTuple(listOf(nameVar)) ?: run {
            LinuxGlibGioBindings.variantUnref(nameVar)
            return null
        }
        val (reply, err) = LinuxGlibGioBindings.dbusCallSyncWithError(
            connection = bus,
            busName = "org.freedesktop.DBus",
            objectPath = "/org/freedesktop/DBus",
            interfaceName = "org.freedesktop.DBus",
            methodName = "NameHasOwner",
            parameters = params,
            timeoutMs = 1000
        )
        if (err != null || reply == null) {
            LinuxGlibGioBindings.variantUnref(reply)
            return null
        }
        return try {
            val child = LinuxGlibGioBindings.variantGetChildValue(reply, 0)
            try {
                if (child != null) LinuxGlibGioBindings.variantGetBoolean(child) else null
            } finally {
                LinuxGlibGioBindings.variantUnref(child)
            }
        } finally {
            LinuxGlibGioBindings.variantUnref(reply)
        }
    }

    private fun ensureSessionBus(): COpaquePointer? {
        if (!hasSessionBusEnvironment()) return null
        lock.withLock {
            if (isDisposed) return null
            sessionBus?.let { return it }
        }
        val bus = LinuxGlibGioBindings.busGetSessionSync() ?: return null
        lock.withLock {
            if (isDisposed) {
                LinuxGlibGioBindings.objectUnref(bus)
                return null
            }
            val existing = sessionBus
            if (existing != null) {
                LinuxGlibGioBindings.objectUnref(bus)
                return existing
            }
            sessionBus = bus
            return bus
        }
    }

    private fun hasSessionBusEnvironment(): Boolean {
        if (!envString("DBUS_SESSION_BUS_ADDRESS").isNullOrBlank()) return true
        val runtimeDir = envString("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() } ?: return false
        val socketPath = "${runtimeDir.trimEnd('/')}/bus"
        return access(socketPath, F_OK) == 0
    }

    private fun envString(name: String): String? = getenv(name)?.toKString()

    internal companion object {
        private const val PORTAL_PERMISSION_BUS_NAME = "org.freedesktop.impl.portal.PermissionStore"
        private const val PORTAL_PERMISSION_OBJECT_PATH = "/org/freedesktop/impl/portal/PermissionStore"
        private const val PORTAL_PERMISSION_INTERFACE = "org.freedesktop.impl.portal.PermissionStore"

        internal fun mapPortalPermissionToken(token: String?): PermissionStatus? =
            when (token?.trim()?.lowercase()) {
                "yes" -> PermissionStatus.GRANTED
                "no" -> PermissionStatus.DENIED
                "ask" -> PermissionStatus.PROMPT_REQUIRED
                else -> null
            }
    }
}
