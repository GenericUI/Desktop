package com.nexustools.genericui.windows

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val windowsPermissionManagerSuite: JestSuiteNode = jestSuite("WindowsPermissionManagerTest") {

    it("windowsNativeFactoryCreatesWindowsPermissionManagerAndMapsConsentStoreValues") {
        expect(WindowsPermissionManagerNativeImpl.mapConsentStoreValue("Allow")).toEqual(PermissionStatus.GRANTED)
        expect(WindowsPermissionManagerNativeImpl.mapConsentStoreValue("Deny")).toEqual(PermissionStatus.DENIED)
        expect(WindowsPermissionManagerNativeImpl.mapConsentStoreValue("Prompt")).toEqual(PermissionStatus.PROMPT_REQUIRED)
        expect(WindowsPermissionManagerNativeImpl.mapConsentStoreValue(null)).toEqual(PermissionStatus.PROMPT_REQUIRED)

        val factory = WindowsNativeFactory()
        val mgr = factory.createPermissionManager()
        expect(mgr is WindowsPermissionManagerNativeImpl).toBe(true)
        val winMgr = mgr as WindowsPermissionManagerNativeImpl

        val cameraPerm = PermissionId("camera")
        val micPerm = PermissionId("microphone")
        expect(winMgr.checkPermission(PermissionId.SYSTEM_TRAY)).toEqual(PermissionStatus.GRANTED)

        val camStatus = winMgr.checkPermission(cameraPerm)
        expect(
            camStatus == PermissionStatus.GRANTED ||
                camStatus == PermissionStatus.DENIED ||
                camStatus == PermissionStatus.PROMPT_REQUIRED
        ).toBe(true)

        val micStatus = winMgr.checkPermission(micPerm)
        expect(
            micStatus == PermissionStatus.GRANTED ||
                micStatus == PermissionStatus.DENIED ||
                micStatus == PermissionStatus.PROMPT_REQUIRED
        ).toBe(true)

        winMgr.setPermissionOverride(cameraPerm, PermissionStatus.DENIED)
        expect(winMgr.checkPermission(cameraPerm)).toEqual(PermissionStatus.DENIED)
        var requested: PermissionStatus? = null
        winMgr.requestPermission(cameraPerm) { requested = it }
        expect(requested).toEqual(PermissionStatus.DENIED)

        winMgr.dispose()
        expect(winMgr.isDisposed).toBe(true)
    }

    it("windowsFactoryCapabilitiesClipboardWakeLockAndSurfaceHandleWork", timeoutMs = 10_000L) {
        val factory = WindowsNativeFactory()
        expect(factory.backendName).toEqual("Windows (Win32 / ComCtl32 v6 / Direct2D)")
        expect(factory.unwrapHostFactory() === factory).toBe(true)
        expect(factory.supportsScreenWakeLock).toBe(true)
        expect(factory.supportsClipboardService).toBe(true)

        val surfaceDesc = com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks
            .createInteractiveSurfaceHandle?.invoke("stage")
        expect(surfaceDesc).toBeNotNull()
        expect(surfaceDesc!!.handle is Win32HwndHandle).toBe(true)

        val clipboard = factory.createClipboardService()
        clipboard.setText("Win32 Unicode Clipboard")
        expect(clipboard.getText()).toEqual("Win32 Unicode Clipboard")
        clipboard.clear()
        expect(clipboard.getText()).toBeNull()
        clipboard.dispose()
        expect(clipboard.isDisposed).toBe(true)

        val wakeLock = factory.createScreenWakeLock()
        wakeLock.acquire("Win32 Display Lock", com.nexustools.genericui.system.WakeLockKind.SCREEN_BRIGHT)
        expect(wakeLock.isHeld).toBe(true)
        wakeLock.acquire("Win32 CPU Lock", com.nexustools.genericui.system.WakeLockKind.PARTIAL_CPU)
        expect(wakeLock.isHeld).toBe(true)
        wakeLock.release()
        expect(wakeLock.isHeld).toBe(false)
        wakeLock.dispose()
        expect(wakeLock.isDisposed).toBe(true)
    }
}
