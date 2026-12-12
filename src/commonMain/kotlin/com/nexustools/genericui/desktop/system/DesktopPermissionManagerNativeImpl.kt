package com.nexustools.genericui.desktop.system

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.permission.PermissionId

/**
 * Shared desktop base implementation of [PermissionManagerNativeImpl].
 *
 * Subclasses query OS permission APIs; explicit [permissionStates] entries can override statuses
 * for tests without falling back to blind hardcoded approvals.
 */
open class DesktopPermissionManagerNativeImpl(
    val backendToolkit: String = "Desktop"
) : PermissionManagerNativeImpl {

    override var isDisposed: Boolean = false
        protected set

    protected val permissionStates: MutableMap<PermissionId, PermissionStatus> = mutableMapOf()

    fun setPermissionOverride(permission: PermissionId, status: PermissionStatus?) {
        if (status == null) {
            permissionStates.remove(permission)
        } else {
            permissionStates[permission] = status
        }
    }

    override fun checkPermission(permission: PermissionId): PermissionStatus {
        check(!isDisposed) { "$backendToolkit permission manager has been disposed." }
        return permissionStates[permission]
            ?: throw UnsupportedBackendCapabilityException(
                capability = "permissions",
                backendName = backendToolkit,
                message = "$backendToolkit permission checking for ${permission.id} requires a platform OS implementation."
            )
    }

    override fun requestPermission(permission: PermissionId, onResult: (PermissionStatus) -> Unit) {
        check(!isDisposed) { "$backendToolkit permission manager has been disposed." }
        val configured = permissionStates[permission]
            ?: throw UnsupportedBackendCapabilityException(
                capability = "permissions",
                backendName = backendToolkit,
                message = "$backendToolkit permission request for ${permission.id} requires a platform OS implementation."
            )
        onResult(configured)
    }

    override fun dispose() {
        isDisposed = true
        permissionStates.clear()
    }
}
