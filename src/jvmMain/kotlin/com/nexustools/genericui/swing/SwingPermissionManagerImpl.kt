package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.permission.PermissionId
import java.awt.GraphicsEnvironment
import java.io.File
import java.nio.file.Files
import javax.swing.JOptionPane
import javax.swing.SwingUtilities

internal interface SwingPermissionHost {
    fun isHeadless(): Boolean = GraphicsEnvironment.isHeadless()
    fun isSystemTraySupported(): Boolean = SwingSystemTrayImpl.checkSystemTraySupported()
    fun isReadable(file: File): Boolean = Files.isReadable(file.toPath())
    fun isWritable(file: File): Boolean = Files.isWritable(file.toPath())
    fun isEventDispatchThread(): Boolean = SwingUtilities.isEventDispatchThread()
    fun invokeLater(block: () -> Unit) = SwingUtilities.invokeLater(block)
    fun showConfirmDialog(message: String, title: String): Int =
        JOptionPane.showConfirmDialog(
            null,
            message,
            title,
            JOptionPane.YES_NO_OPTION,
            JOptionPane.QUESTION_MESSAGE
        )
}

private object DefaultSwingPermissionHost : SwingPermissionHost

/**
 * Java Swing / JVM desktop implementation of [PermissionManagerNativeImpl].
 *
 * Queries real desktop/JVM capability state (system tray / notification availability and user storage
 * readability/writability) and delegates runtime approval requests (camera, microphone, location)
 * through [runtimePermissionHandler] or an interactive Swing confirmation dialog rather than blindly
 * approving all permissions.
 */
internal class SwingPermissionManagerImpl internal constructor(
    private val host: SwingPermissionHost
) : PermissionManagerNativeImpl {

    constructor() : this(DefaultSwingPermissionHost)

    @Volatile
    override var isDisposed: Boolean = false
        private set

    private val decisionsLock = Any()
    private val decidedRuntimeStatuses = mutableMapOf<String, PermissionStatus>()

    @Volatile
    var runtimePermissionHandler: ((PermissionId, (PermissionStatus) -> Unit) -> Unit)? = null

    private fun permissionKey(permission: PermissionId): String =
        permission.id.trim().lowercase()

    override fun checkPermission(permission: PermissionId): PermissionStatus {
        check(!isDisposed) { "SwingPermissionManagerImpl has been disposed." }
        val key = permissionKey(permission)
        synchronized(decisionsLock) {
            decidedRuntimeStatuses[key]?.let { return it }
        }
        return when (permission) {
            PermissionId.SYSTEM_TRAY ->
                if (host.isSystemTraySupported()) {
                    PermissionStatus.GRANTED
                } else {
                    PermissionStatus.NOT_APPLICABLE
                }

            PermissionId.STORAGE_READ ->
                if (host.isReadable(resolveStorageRoot())) {
                    PermissionStatus.GRANTED
                } else {
                    PermissionStatus.DENIED
                }

            PermissionId.STORAGE_WRITE ->
                if (host.isWritable(resolveStorageRoot())) {
                    PermissionStatus.GRANTED
                } else {
                    PermissionStatus.DENIED
                }

            else -> when (key) {
                "notifications" ->
                    if (host.isSystemTraySupported()) {
                        PermissionStatus.GRANTED
                    } else {
                        PermissionStatus.NOT_APPLICABLE
                    }

                "camera", "microphone", "location" ->
                    if (host.isHeadless() && runtimePermissionHandler == null) {
                        PermissionStatus.NOT_APPLICABLE
                    } else {
                        PermissionStatus.PROMPT_REQUIRED
                    }

                else -> throw UnsupportedBackendCapabilityException(
                    capability = "permission.${permission.id}",
                    backendName = BackendTarget.Swing.id,
                    message = "Swing backend does not support permission check for '${permission.id}'."
                )
            }
        }
    }

    override fun requestPermission(permission: PermissionId, onResult: (PermissionStatus) -> Unit) {
        check(!isDisposed) { "SwingPermissionManagerImpl has been disposed." }
        val key = permissionKey(permission)
        synchronized(decisionsLock) {
            decidedRuntimeStatuses[key]?.let {
                onResult(it)
                return
            }
        }

        val handler = runtimePermissionHandler
        if (handler != null) {
            handler(permission) { resolved ->
                if (isDisposed) return@handler
                if (resolved != PermissionStatus.PROMPT_REQUIRED) {
                    synchronized(decisionsLock) {
                        if (!isDisposed) {
                            decidedRuntimeStatuses[key] = resolved
                        }
                    }
                }
                onResult(resolved)
            }
            return
        }

        val current = checkPermission(permission)
        if (current == PermissionStatus.GRANTED ||
            current == PermissionStatus.PERMANENTLY_DENIED ||
            current == PermissionStatus.NOT_APPLICABLE
        ) {
            onResult(current)
            return
        }

        if (host.isHeadless()) {
            onResult(PermissionStatus.NOT_APPLICABLE)
            return
        }

        val prompt = {
            if (!isDisposed) {
                val answer = host.showConfirmDialog(
                    "Allow desktop access for ${permission.id.replace('_', ' ')}?",
                    "Permission Request"
                )
                val resolved = when (answer) {
                    JOptionPane.YES_OPTION -> PermissionStatus.GRANTED
                    JOptionPane.NO_OPTION -> PermissionStatus.DENIED
                    else -> PermissionStatus.PROMPT_REQUIRED
                }
                if (resolved != PermissionStatus.PROMPT_REQUIRED) {
                    synchronized(decisionsLock) {
                        if (!isDisposed) {
                            decidedRuntimeStatuses[key] = resolved
                        }
                    }
                }
                if (!isDisposed) {
                    onResult(resolved)
                }
            }
        }
        if (host.isEventDispatchThread()) {
            prompt()
        } else {
            host.invokeLater { prompt() }
        }
    }

    override fun dispose() {
        isDisposed = true
        synchronized(decisionsLock) {
            decidedRuntimeStatuses.clear()
        }
        runtimePermissionHandler = null
    }

    private fun resolveStorageRoot(): File {
        val home = System.getProperty("user.home", ".").trim().ifEmpty { "." }
        return File(home)
    }
}
