package com.nexustools.genericui.desktop

import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.component.dialog.FileTypeFilter
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.genericui.component.layout.AdaptiveCardLayout
import com.nexustools.genericui.component.layout.HybridColumnLayout
import com.nexustools.genericui.component.layout.HybridLayoutMode
import com.nexustools.genericui.desktop.dialog.DesktopFileBrowserDialogNativeImpl
import com.nexustools.genericui.desktop.dialog.DesktopStandardDialogsNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopAdaptiveCardLayoutImpl
import com.nexustools.genericui.desktop.layout.DesktopHybridColumnLayoutImpl
import com.nexustools.genericui.desktop.layout.DesktopLayoutFactory
import com.nexustools.genericui.desktop.system.DesktopNetworkMonitorNativeImpl
import com.nexustools.genericui.desktop.system.DesktopPermissionManagerNativeImpl
import com.nexustools.genericui.desktop.system.DesktopSystemTrayNativeImpl
import com.nexustools.genericui.desktop.system.DesktopUiTimerNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val desktopCommonBasesAndLayoutSuite: JestSuiteNode = jestSuite("DesktopCommonBasesAndLayoutTest") {

    it("desktopLayoutFactoryCreatesLargeScreenDesktopImpls") {

        val impl = DesktopLayoutFactory.createAdaptiveCardLayout(AdaptiveCardLayout())
        expect(impl is DesktopAdaptiveCardLayoutImpl).toBe(true)

    }


    it("unimplementedDesktopOsServiceBasesFailFastWithoutSilentStubs") {

        val dialogs = DesktopStandardDialogsNativeImpl("TestToolkit")
        var caughtFailure1: Throwable? = null
        try {
            dialogs.showAlert(null, "Title", "Body", BootstrapType.INFO, "OK") {}
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is UnsupportedBackendCapabilityException).toBe(true)
        var caughtFailure2: Throwable? = null
        try {
            dialogs.showConfirm(null, "Title", "Body", "Yes", "No", BootstrapType.WARNING) {}
        } catch (t: Throwable) {
            caughtFailure2 = t
        }
        expect(caughtFailure2 is UnsupportedBackendCapabilityException).toBe(true)
        var caughtFailure3: Throwable? = null
        try {
            dialogs.showColorChooser(null, "Color", RgbaColor(10, 20, 30, 255)) {}
        } catch (t: Throwable) {
            caughtFailure3 = t
        }
        expect(caughtFailure3 is UnsupportedBackendCapabilityException).toBe(true)

        val network = DesktopNetworkMonitorNativeImpl("TestToolkit")
        var caughtFailure4: Throwable? = null
        try {
            network.isOnline()
        } catch (t: Throwable) {
            caughtFailure4 = t
        }
        expect(caughtFailure4 is UnsupportedBackendCapabilityException).toBe(true)
        val changes = mutableListOf<Boolean>()
        network.setOnConnectivityChanged { changes.add(it) }
        network.setSimulatedOnlineState(false)
        expect(network.isOnline()).toBe(false)
        network.setSimulatedOnlineState(true)
        expect(network.isOnline()).toBe(true)
        expect(changes).toEqual(listOf(false, true))

        val permissions = DesktopPermissionManagerNativeImpl("TestToolkit")
        val cameraPerm = PermissionId("camera")
        var caughtFailure6: Throwable? = null
        try {
            permissions.checkPermission(cameraPerm)
        } catch (t: Throwable) {
            caughtFailure6 = t
        }
        expect(caughtFailure6 is UnsupportedBackendCapabilityException).toBe(true)
        permissions.setPermissionOverride(cameraPerm, PermissionStatus.DENIED)
        expect(permissions.checkPermission(cameraPerm)).toEqual(PermissionStatus.DENIED)

        val tray = DesktopSystemTrayNativeImpl()
        expect(tray.isSupported).toBe(false)
        var caughtFailure7: Throwable? = null
        try {
            tray.setTooltip("Test")
        } catch (t: Throwable) {
            caughtFailure7 = t
        }
        expect(caughtFailure7 is SystemTrayUnsupportedException).toBe(true)

    }


    it("fileBrowserBaseFailsWithoutSimulatedPathsAndDispatchesExplicitSelections") {

        val browser = DesktopFileBrowserDialogNativeImpl("TestDialog")
        val req = FileBrowserRequest(title = "Open")
        var selectedNames = emptyList<String>()
        val cb = object : FileBrowserCallback {
            override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {
                selectedNames = files.map { it.name }
            }

            override fun onCancelled() {}
        }
        var caughtFailure8: Throwable? = null
        try {
            browser.showFileBrowser(null, req, cb)
        } catch (t: Throwable) {
            caughtFailure8 = t
        }
        expect(caughtFailure8 is UnsupportedBackendCapabilityException).toBe(true)
        browser.simulatedSelectedPaths = listOf("/tmp/sample.txt")
        browser.showFileBrowser(null, req, cb)
        expect(selectedNames).toEqual(listOf("sample.txt"))

    }


    it("uiTimerSchedulesAndAdvances") {

        val timer = DesktopUiTimerNativeImpl("TestTimer")
        var fired = 0
        timer.setTimeout(50) { fired++ }
        timer.advanceTimeBy(40)
        expect(fired).toEqual(0)
        timer.advanceTimeBy(15)
        expect(fired).toEqual(1)
        timer.dispose()

    }

    it("desktopHybridColumnLayoutUsesIsolatedAndFullscreenModesExplicitly", timeoutMs = 10_000L) {
        val layout = HybridColumnLayout()
        val impl = DesktopHybridColumnLayoutImpl(layout)
        expect(impl.evaluateLayoutMode(1280f, 720f, 1280)).toEqual(HybridLayoutMode.COLUMNS)

        layout.isFullscreen = true
        expect(impl.evaluateLayoutMode(1280f, 720f, 1280)).toEqual(HybridLayoutMode.FULLSCREEN)

        layout.forcedLayoutMode = HybridLayoutMode.ISOLATED
        expect(impl.evaluateLayoutMode(1280f, 720f, 1280)).toEqual(HybridLayoutMode.ISOLATED)
    }
}
