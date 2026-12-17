package com.nexustools.genericui.macos

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val macosPermissionManagerSuite: JestSuiteNode = jestSuite("MacosPermissionManagerTest") {

    it("macosNativeFactoryCreatesMacosPermissionManagerWithoutCrashingHeadlessCli") {
        val factory = MacosNativeFactory()
        val mgr = factory.createPermissionManager()
        expect(mgr is MacosPermissionManagerNativeImpl).toBe(true)
        val macMgr = mgr as MacosPermissionManagerNativeImpl

        expect(macMgr.checkPermission(PermissionId.SYSTEM_TRAY)).toEqual(PermissionStatus.GRANTED)
        expect(macMgr.checkPermission(PermissionId.STORAGE_READ)).toEqual(PermissionStatus.GRANTED)

        val notifStatus = macMgr.checkPermission(PermissionId("notifications"))
        expect(
            notifStatus == PermissionStatus.GRANTED ||
                notifStatus == PermissionStatus.DENIED ||
                notifStatus == PermissionStatus.PERMANENTLY_DENIED ||
                notifStatus == PermissionStatus.PROMPT_REQUIRED
        ).toBe(true)

        val micPerm = PermissionId("microphone")
        macMgr.setPermissionOverride(micPerm, PermissionStatus.DENIED)
        expect(macMgr.checkPermission(micPerm)).toEqual(PermissionStatus.DENIED)
        var requested: PermissionStatus? = null
        macMgr.requestPermission(micPerm) { requested = it }
        expect(requested).toEqual(PermissionStatus.DENIED)

        macMgr.dispose()
        expect(macMgr.isDisposed).toBe(true)
    }

    it("macosFactoryCapabilitiesClipboardWakeLockAndSurfaceHandleWork", timeoutMs = 10_000L) {
        val factory = MacosNativeFactory()
        expect(factory.backendName).toEqual("macOS (AppKit / CoreGraphics)")
        expect(factory.unwrapHostFactory() === factory).toBe(true)
        expect(factory.supportsSystemApplicationMenu).toBe(true)
        expect(factory.supportsScreenWakeLock).toBe(true)
        expect(factory.supportsClipboardService).toBe(true)

        val surfaceDesc = com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks
            .createInteractiveSurfaceHandle?.invoke("stage")
        expect(surfaceDesc).toBeNotNull()
        expect(surfaceDesc!!.handle is MacosViewHandle).toBe(true)

        val clipboard = factory.createClipboardService()
        clipboard.setText("macOS General Pasteboard")
        expect(clipboard.getText()).toEqual("macOS General Pasteboard")
        clipboard.clear()
        expect(clipboard.getText()).toBeNull()
        clipboard.dispose()
        expect(clipboard.isDisposed).toBe(true)

        val wakeLock = factory.createScreenWakeLock()
        wakeLock.acquire("macOS Display Lock", com.nexustools.genericui.system.WakeLockKind.SCREEN_BRIGHT)
        expect(wakeLock.isHeld).toBe(true)
        wakeLock.acquire("macOS CPU Lock", com.nexustools.genericui.system.WakeLockKind.PARTIAL_CPU)
        expect(wakeLock.isHeld).toBe(true)
        wakeLock.release()
        expect(wakeLock.isHeld).toBe(false)
        wakeLock.dispose()
        expect(wakeLock.isDisposed).toBe(true)
    }
}
