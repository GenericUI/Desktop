package com.nexustools.genericui.linux

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.gtk.GtkNativeFactory
import com.nexustools.genericui.kde.KdeNativeFactory
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val linuxPermissionManagerSuite: JestSuiteNode = jestSuite("LinuxPermissionManagerTest") {

    it("gtkAndKdeFactoriesCreateLinuxPermissionManagerAndMapPortalTokens") {
        expect(LinuxPermissionManagerNativeImpl.mapPortalPermissionToken("yes")).toEqual(PermissionStatus.GRANTED)
        expect(LinuxPermissionManagerNativeImpl.mapPortalPermissionToken("no")).toEqual(PermissionStatus.DENIED)
        expect(LinuxPermissionManagerNativeImpl.mapPortalPermissionToken("ask")).toEqual(PermissionStatus.PROMPT_REQUIRED)
        expect(LinuxPermissionManagerNativeImpl.mapPortalPermissionToken(null)).toBeNull()

        val gtkMgr = GtkNativeFactory().createPermissionManager()
        val kdeMgr = KdeNativeFactory().createPermissionManager()
        expect(gtkMgr is LinuxPermissionManagerNativeImpl).toBe(true)
        expect(kdeMgr is LinuxPermissionManagerNativeImpl).toBe(true)

        val linuxMgr = gtkMgr as LinuxPermissionManagerNativeImpl
        expect(linuxMgr.checkPermission(PermissionId.STORAGE_READ)).toEqual(PermissionStatus.GRANTED)

        val camStatus = linuxMgr.checkPermission(PermissionId("camera"))
        expect(
            camStatus == PermissionStatus.GRANTED ||
                camStatus == PermissionStatus.DENIED ||
                camStatus == PermissionStatus.PROMPT_REQUIRED ||
                camStatus == PermissionStatus.NOT_APPLICABLE
        ).toBe(true)

        val locPerm = PermissionId("location")
        linuxMgr.setPermissionOverride(locPerm, PermissionStatus.DENIED)
        expect(linuxMgr.checkPermission(locPerm)).toEqual(PermissionStatus.DENIED)
        var requested: PermissionStatus? = null
        linuxMgr.requestPermission(locPerm) { requested = it }
        expect(requested).toEqual(PermissionStatus.DENIED)

        gtkMgr.dispose()
        kdeMgr.dispose()
        expect(gtkMgr.isDisposed).toBe(true)
        expect(kdeMgr.isDisposed).toBe(true)
    }
}
