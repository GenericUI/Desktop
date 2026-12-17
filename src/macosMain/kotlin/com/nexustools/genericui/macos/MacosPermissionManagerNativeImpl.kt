@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.system.DesktopPermissionManagerNativeImpl
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.permission.PermissionId
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreLocation.CLAuthorizationStatus
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorized
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusDenied
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLAuthorizationStatusRestricted
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.NSEC_PER_SEC
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time

private class MacosLocationPermissionDelegate(
    private val onAuthorizationChanged: (CLAuthorizationStatus) -> Unit
) : NSObject(), CLLocationManagerDelegateProtocol {

    override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
        onAuthorizationChanged(manager.authorizationStatus)
    }

    @Suppress("DEPRECATION")
    override fun locationManager(manager: CLLocationManager, didChangeAuthorizationStatus: CLAuthorizationStatus) {
        onAuthorizationChanged(didChangeAuthorizationStatus)
    }
}

/**
 * macOS (`:desktop:macos`) implementation of [com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl]
 * querying Darwin `AVCaptureDevice`, `CLLocationManager`, `UNUserNotificationCenter` (guarded by
 * `NSBundle.mainBundle.bundleIdentifier` so unbundled CLI/test processes report denied honestly), and
 * [NSFileManager] home storage access, while honoring explicit [setPermissionOverride] entries.
 */
internal class MacosPermissionManagerNativeImpl : DesktopPermissionManagerNativeImpl(
    backendToolkit = "macOS TCC / AVCaptureDevice"
) {
    var runtimePermissionHandler: ((PermissionId, (PermissionStatus) -> Unit) -> Unit)? = null
    private var activeLocationManager: CLLocationManager? = null
    private var activeLocationDelegate: MacosLocationPermissionDelegate? = null

    override fun checkPermission(permission: PermissionId): PermissionStatus {
        check(!isDisposed) { "$backendToolkit permission manager has been disposed." }
        permissionStates[permission]?.let { return it }

        return when (permission) {
            PermissionId.SYSTEM_TRAY -> PermissionStatus.GRANTED
            PermissionId.STORAGE_READ -> {
                val home = NSHomeDirectory()
                if (NSFileManager.defaultManager.isReadableFileAtPath(home)) {
                    PermissionStatus.GRANTED
                } else {
                    PermissionStatus.DENIED
                }
            }
            PermissionId.STORAGE_WRITE -> {
                val home = NSHomeDirectory()
                if (NSFileManager.defaultManager.isWritableFileAtPath(home)) {
                    PermissionStatus.GRANTED
                } else {
                    PermissionStatus.DENIED
                }
            }
            else -> when (permission.id.lowercase()) {
                "camera" -> mapAvStatus(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo))
                "microphone" -> mapAvStatus(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeAudio))
                "location" -> mapLocationStatus(CLLocationManager.authorizationStatus())
                "notifications" -> queryNotificationStatusSynchronously()
                else -> throw UnsupportedBackendCapabilityException(
                    capability = "permission.${permission.id}",
                    backendName = BackendTarget.MacOS.id,
                    message = "$backendToolkit does not support permission check for '${permission.id}'."
                )
            }
        }
    }

    override fun requestPermission(permission: PermissionId, onResult: (PermissionStatus) -> Unit) {
        check(!isDisposed) { "$backendToolkit permission manager has been disposed." }
        permissionStates[permission]?.let {
            onResult(it)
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

        when (permission) {
            PermissionId.SYSTEM_TRAY,
            PermissionId.STORAGE_READ,
            PermissionId.STORAGE_WRITE -> onResult(checkPermission(permission))

            else -> when (permission.id.lowercase()) {
                "camera" -> {
                    val current = checkPermission(permission)
                    if (current != PermissionStatus.PROMPT_REQUIRED) {
                        onResult(current)
                        return
                    }
                    if (!hasUsageDescription("NSCameraUsageDescription")) {
                        onResult(PermissionStatus.DENIED)
                        return
                    }
                    AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                        val status = if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED
                        dispatch_async(dispatch_get_main_queue()) { onResult(status) }
                    }
                }

                "microphone" -> {
                    val current = checkPermission(permission)
                    if (current != PermissionStatus.PROMPT_REQUIRED) {
                        onResult(current)
                        return
                    }
                    if (!hasUsageDescription("NSMicrophoneUsageDescription")) {
                        onResult(PermissionStatus.DENIED)
                        return
                    }
                    AVCaptureDevice.requestAccessForMediaType(AVMediaTypeAudio) { granted ->
                        val status = if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED
                        dispatch_async(dispatch_get_main_queue()) { onResult(status) }
                    }
                }

                "location" -> {
                    val current = checkPermission(permission)
                    if (current != PermissionStatus.PROMPT_REQUIRED) {
                        onResult(current)
                        return
                    }
                    val hasLocUsage = hasUsageDescription("NSLocationWhenInUseUsageDescription") ||
                        hasUsageDescription("NSLocationUsageDescription")
                    if (!hasLocUsage || !MacosApplicationNativeImpl.interactiveMacosGuiEnabled) {
                        onResult(PermissionStatus.DENIED)
                        return
                    }
                    val mgr = CLLocationManager()
                    val delegate = MacosLocationPermissionDelegate { rawStatus ->
                        val resolved = mapLocationStatus(rawStatus)
                        if (resolved != PermissionStatus.PROMPT_REQUIRED) {
                            activeLocationManager?.delegate = null
                            activeLocationManager = null
                            activeLocationDelegate = null
                            dispatch_async(dispatch_get_main_queue()) { onResult(resolved) }
                        }
                    }
                    activeLocationManager = mgr
                    activeLocationDelegate = delegate
                    mgr.delegate = delegate
                    mgr.requestWhenInUseAuthorization()
                }

                "notifications" -> {
                    if (!hasBundleIdentifier()) {
                        onResult(PermissionStatus.DENIED)
                        return
                    }
                    val opts = UNAuthorizationOptionAlert or UNAuthorizationOptionBadge or UNAuthorizationOptionSound
                    UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(opts) { granted, _ ->
                        val status = if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED
                        dispatch_async(dispatch_get_main_queue()) { onResult(status) }
                    }
                }

                else -> throw UnsupportedBackendCapabilityException(
                    capability = "permission.${permission.id}",
                    backendName = BackendTarget.MacOS.id,
                    message = "$backendToolkit does not support permission request for '${permission.id}'."
                )
            }
        }
    }

    override fun dispose() {
        runtimePermissionHandler = null
        activeLocationManager?.delegate = null
        activeLocationManager = null
        activeLocationDelegate = null
        super.dispose()
    }

    private fun hasBundleIdentifier(): Boolean =
        !NSBundle.mainBundle.bundleIdentifier.isNullOrBlank()

    private fun hasUsageDescription(infoKey: String): Boolean =
        hasBundleIdentifier() && NSBundle.mainBundle.objectForInfoDictionaryKey(infoKey) != null

    private fun queryNotificationStatusSynchronously(): PermissionStatus {
        if (!hasBundleIdentifier()) {
            return PermissionStatus.DENIED
        }
        val sem = dispatch_semaphore_create(0)
        var resolved = PermissionStatus.DENIED
        UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { settings ->
            if (settings != null) {
                resolved = when (settings.authorizationStatus) {
                    UNAuthorizationStatusAuthorized,
                    UNAuthorizationStatusProvisional -> PermissionStatus.GRANTED
                    UNAuthorizationStatusDenied -> PermissionStatus.PERMANENTLY_DENIED
                    else -> PermissionStatus.PROMPT_REQUIRED
                }
            }
            dispatch_semaphore_signal(sem)
        }
        val waited = dispatch_semaphore_wait(sem, dispatch_time(DISPATCH_TIME_NOW, 2L * NSEC_PER_SEC.toLong()))
        return if (waited == 0L) resolved else PermissionStatus.DENIED
    }

    private fun mapAvStatus(status: Long): PermissionStatus = when (status) {
        AVAuthorizationStatusAuthorized -> PermissionStatus.GRANTED
        AVAuthorizationStatusDenied -> PermissionStatus.PERMANENTLY_DENIED
        AVAuthorizationStatusRestricted -> PermissionStatus.DENIED
        AVAuthorizationStatusNotDetermined -> PermissionStatus.PROMPT_REQUIRED
        else -> PermissionStatus.PROMPT_REQUIRED
    }

    private fun mapLocationStatus(status: Int): PermissionStatus = when (status) {
        kCLAuthorizationStatusAuthorizedAlways,
        kCLAuthorizationStatusAuthorized -> PermissionStatus.GRANTED
        kCLAuthorizationStatusDenied -> PermissionStatus.PERMANENTLY_DENIED
        kCLAuthorizationStatusRestricted -> PermissionStatus.DENIED
        kCLAuthorizationStatusNotDetermined -> PermissionStatus.PROMPT_REQUIRED
        else -> PermissionStatus.PROMPT_REQUIRED
    }
}
