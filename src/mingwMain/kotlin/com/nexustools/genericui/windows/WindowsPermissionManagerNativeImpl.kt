@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.system.DesktopPermissionManagerNativeImpl
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.model.KNodeFsConstants
import com.nexustools.knode.modules.fs.KNodeFs
import com.nexustools.knode.modules.os.KNodeOs
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import platform.windows.ERROR_SUCCESS
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HKEY
import platform.windows.HKEYVar
import platform.windows.HKEY_CURRENT_USER
import platform.windows.HKEY_LOCAL_MACHINE
import platform.windows.IDYES
import platform.windows.KEY_READ
import platform.windows.LoadLibraryW
import platform.windows.MB_ICONQUESTION
import platform.windows.MB_YESNO
import platform.windows.MessageBoxW
import platform.windows.REG_SZ

/**
 * Windows (`:desktop:windows`) implementation of [com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl]
 * querying Windows CapabilityAccessManager ConsentStore registry keys (`HKCU`/`HKLM`) via
 * `advapi32.dll` (`RegOpenKeyExW` / `RegQueryValueExW` / `RegCloseKey`) and host storage access via
 * [KNodeFs], while honoring explicit [setPermissionOverride] entries and optional [runtimePermissionHandler].
 */
class WindowsPermissionManagerNativeImpl : DesktopPermissionManagerNativeImpl(
    backendToolkit = "Windows CapabilityAccessManager"
) {
    var runtimePermissionHandler: ((PermissionId, (PermissionStatus) -> Unit) -> Unit)? = null

    override fun checkPermission(permission: PermissionId): PermissionStatus {
        check(!isDisposed) { "$backendToolkit permission manager has been disposed." }
        permissionStates[permission]?.let { return it }

        return when (permission.id) {
            PermissionId.SYSTEM_TRAY.id -> PermissionStatus.GRANTED
            "camera" -> queryConsentStore("webcam")
            "microphone" -> queryConsentStore("microphone")
            "location" -> queryConsentStore("location")
            "notifications" -> queryConsentStore("userNotificationListener")
            PermissionId.STORAGE_READ.id -> checkStoragePermission(KNodeFsConstants.R_OK)
            PermissionId.STORAGE_WRITE.id -> checkStoragePermission(KNodeFsConstants.W_OK)
            else -> throw UnsupportedBackendCapabilityException(
                capability = "permission.${permission.id}",
                backendName = "Windows",
                message = "Unsupported permission ID '${permission.id}' on Windows backend."
            )
        }
    }

    override fun requestPermission(permission: PermissionId, onResult: (PermissionStatus) -> Unit) {
        check(!isDisposed) { "$backendToolkit permission manager has been disposed." }
        permissionStates[permission]?.let {
            onResult(it)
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

        val handler = runtimePermissionHandler
        if (handler != null) {
            handler(permission) { resolved ->
                permissionStates[permission] = resolved
                onResult(resolved)
            }
            return
        }

        if (WindowsApplicationNativeImpl.interactiveWin32GuiEnabled) {
            val label = permission.id.lowercase().replace('_', ' ')
            val choice = MessageBoxW(
                null,
                "Allow this application to access $label?",
                "Permission Request",
                (MB_YESNO or MB_ICONQUESTION).convert()
            )
            val resolved = if (choice == IDYES) {
                PermissionStatus.GRANTED
            } else {
                PermissionStatus.DENIED
            }
            permissionStates[permission] = resolved
            onResult(resolved)
            return
        }

        onResult(current)
    }

    override fun dispose() {
        runtimePermissionHandler = null
        super.dispose()
    }

    private fun checkStoragePermission(mode: Int): PermissionStatus {
        val broad = queryConsentStoreRaw("broadFileSystemAccess")
        if (broad?.equals("Deny", ignoreCase = true) == true) {
            return PermissionStatus.DENIED
        }
        val targetPath = KNodeOs.homedir().trim().ifEmpty { "." }
        return try {
            KNodeFs.accessSync(targetPath, mode)
            PermissionStatus.GRANTED
        } catch (_: Throwable) {
            PermissionStatus.DENIED
        }
    }

    private fun queryConsentStore(capability: String): PermissionStatus =
        mapConsentStoreValue(queryConsentStoreRaw(capability))

    private fun queryConsentStoreRaw(capability: String): String? {
        val subKey = "$CONSENT_STORE_PREFIX\\$capability"
        return queryRegistryString(HKEY_CURRENT_USER, subKey, VALUE_NAME)
            ?: queryRegistryString(HKEY_LOCAL_MACHINE, subKey, VALUE_NAME)
    }

    private fun queryRegistryString(
        rootKey: HKEY?,
        subKey: String,
        valueName: String
    ): String? {
        val openFn = fnRegOpenKeyExW ?: return null
        val queryFn = fnRegQueryValueExW ?: return null
        val closeFn = fnRegCloseKey ?: return null

        return memScoped {
            val hKeyVar = alloc<HKEYVar>()
            val openRc = openFn(rootKey, subKey.wcstr.ptr, 0u, KEY_READ.convert(), hKeyVar.ptr)
            if (openRc != ERROR_SUCCESS) {
                return@memScoped null
            }
            val openedKey = hKeyVar.value ?: return@memScoped null
            try {
                val typeVar = alloc<UIntVar>()
                val sizeVar = alloc<UIntVar>()
                sizeVar.value = 512u
                var buf = ByteArray(sizeVar.value.toInt())
                var queryRc = buf.usePinned { pinned ->
                    queryFn(
                        openedKey,
                        valueName.wcstr.ptr,
                        null,
                        typeVar.ptr,
                        pinned.addressOf(0).reinterpret(),
                        sizeVar.ptr
                    )
                }
                if (queryRc == ERROR_MORE_DATA && sizeVar.value in 2u..65_536u) {
                    buf = ByteArray(sizeVar.value.toInt())
                    queryRc = buf.usePinned { pinned ->
                        queryFn(
                            openedKey,
                            valueName.wcstr.ptr,
                            null,
                            typeVar.ptr,
                            pinned.addressOf(0).reinterpret(),
                            sizeVar.ptr
                        )
                    }
                }
                if (queryRc != ERROR_SUCCESS || typeVar.value != REG_SZ.convert<UInt>()) {
                    return@memScoped null
                }
                val byteLen = sizeVar.value.toInt().coerceIn(0, buf.size)
                decodeUtf16LeZ(buf, byteLen)
            } finally {
                closeFn(openedKey)
            }
        }
    }

    internal companion object {
        private const val CONSENT_STORE_PREFIX =
            "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\CapabilityAccessManager\\ConsentStore"
        private const val VALUE_NAME = "Value"
        private const val ERROR_MORE_DATA = 234

        internal fun mapConsentStoreValue(rawValue: String?): PermissionStatus =
            when (rawValue?.trim()?.lowercase()) {
                "allow" -> PermissionStatus.GRANTED
                "deny" -> PermissionStatus.DENIED
                else -> PermissionStatus.PROMPT_REQUIRED
            }

        private fun decodeUtf16LeZ(bytes: ByteArray, lengthBytes: Int): String {
            val charCount = lengthBytes / 2
            if (charCount <= 0) return ""
            val sb = StringBuilder(charCount)
            for (i in 0 until charCount) {
                val lo = bytes[i * 2].toInt() and 0xFF
                val hi = bytes[i * 2 + 1].toInt() and 0xFF
                val ch = ((hi shl 8) or lo).toChar()
                if (ch == '\u0000') break
                sb.append(ch)
            }
            return sb.toString()
        }

        private val advapi32Module by lazy {
            GetModuleHandleW("advapi32.dll") ?: LoadLibraryW("advapi32.dll")
        }

        private val fnRegOpenKeyExW: CPointer<
            CFunction<(HKEY?, CPointer<UShortVar>?, UInt, UInt, CPointer<HKEYVar>?) -> Int>
        >? by lazy {
            advapi32Module?.let { mod ->
                GetProcAddress(mod, "RegOpenKeyExW")?.reinterpret()
            }
        }

        private val fnRegQueryValueExW: CPointer<
            CFunction<(HKEY?, CPointer<UShortVar>?, CPointer<UIntVar>?, CPointer<UIntVar>?, CPointer<UByteVar>?, CPointer<UIntVar>?) -> Int>
        >? by lazy {
            advapi32Module?.let { mod ->
                GetProcAddress(mod, "RegQueryValueExW")?.reinterpret()
            }
        }

        private val fnRegCloseKey: CPointer<
            CFunction<(HKEY?) -> Int>
        >? by lazy {
            advapi32Module?.let { mod ->
                GetProcAddress(mod, "RegCloseKey")?.reinterpret()
            }
        }
    }
}
