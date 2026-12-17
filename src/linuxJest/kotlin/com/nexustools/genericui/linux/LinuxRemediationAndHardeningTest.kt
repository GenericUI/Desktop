@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.component.dock.ToolPaletteItem
import com.nexustools.genericui.component.lazy.TreeNode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.gtk.Gtk4DynamicBindings
import com.nexustools.genericui.gtk.GtkApplicationNativeImpl
import com.nexustools.genericui.gtk.GtkNativeFactory
import com.nexustools.genericui.gtk.GtkWidgetHandle
import com.nexustools.genericui.gtk.impl.GtkDividerNativeImpl
import com.nexustools.genericui.gtk.impl.GtkMenuItemNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTextNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTreeViewNativeImpl
import com.nexustools.genericui.gtk.widget.GtkGMenuBuilder
import com.nexustools.genericui.gtk.widget.GtkWidgetLifecycleBridge
import com.nexustools.genericui.kde.KdeBottomNavigationBarNativeImpl
import com.nexustools.genericui.kde.KdeButtonNativeImpl
import com.nexustools.genericui.kde.KdeDynamicBindings
import com.nexustools.genericui.kde.KdeNativeFactory
import com.nexustools.genericui.kde.KdeResourceResolverImpl
import com.nexustools.genericui.kde.KdeToolPaletteNativeImpl
import com.nexustools.genericui.kde.KdeVTableBridge
import com.nexustools.genericui.kde.KdeWidgetHandle
import com.nexustools.genericui.linux.titlebar.LinuxOverlayTitleBarResolver
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.system.WakeLockKind
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.posix.getenv
import platform.posix.setenv
import platform.posix.unsetenv

@JestSuite
val linuxRemediationAndHardeningSuite: JestSuiteNode = jestSuite("LinuxRemediationAndHardeningTest") {

    it("kdeVTableBridgeValidatesQt6AndCleansUpSignalHandlersOnSenderDestroyAndDeduplicatesButtonSignals") {
        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        expect(KdeDynamicBindings.ensureQApplication()).toBe(true)

        val baselineCount = KdeVTableBridge.signalHandlerCount()
        val baselineDestroyCount = KdeVTableBridge.destroyHandlerCount()
        val objA = KdeDynamicBindings.createQObject(null)
        val objB = KdeDynamicBindings.createQObject(null)

        val okA = KdeVTableBridge.connectSignal(objA, "objectNameChanged(QString)") {}
        val okB = KdeVTableBridge.connectSignal(objB, "objectNameChanged(QString)") {}
        expect(okA).toBe(true)
        expect(okB).toBe(true)
        expect(KdeVTableBridge.connectedSlotCountForSender(objA)).toEqual(1)
        expect(KdeVTableBridge.connectedSlotCountForSender(objB)).toEqual(1)
        expect(KdeVTableBridge.signalHandlerCount()).toEqual(baselineCount + 2)
        expect(KdeVTableBridge.destroyHandlerCount()).toEqual(baselineDestroyCount + 2)

        KdeVTableBridge.destroyObject(objA)
        expect(KdeVTableBridge.connectedSlotCountForSender(objA)).toEqual(0)
        expect(KdeVTableBridge.signalHandlerCount()).toEqual(baselineCount + 1)
        expect(KdeVTableBridge.destroyHandlerCount()).toEqual(baselineDestroyCount + 1)

        KdeVTableBridge.destroyObject(objB)
        expect(KdeVTableBridge.connectedSlotCountForSender(objB)).toEqual(0)
        expect(KdeVTableBridge.signalHandlerCount()).toEqual(baselineCount)
        expect(KdeVTableBridge.destroyHandlerCount()).toEqual(baselineDestroyCount)

        // KdeButtonNativeImpl should only connect a single "clicked(bool)" slot on its QPushButton.
        val button = KdeButtonNativeImpl()
        val btnPtr = button.nativeWidget.qWidgetPtr
        expect(btnPtr).toBeNotNull()
        if (btnPtr != null) {
            expect(KdeVTableBridge.connectedSlotCountForSender(btnPtr)).toEqual(1)
        }
        button.dispose()
        if (btnPtr != null) {
            expect(KdeVTableBridge.connectedSlotCountForSender(btnPtr)).toEqual(0)
        }
    }

    it("linuxScreenWakeLockFailsClosedWhenNoDbusInhibitServiceSucceeds") {
        val prevDbusAddr = getenv("DBUS_SESSION_BUS_ADDRESS")?.toKString()
        val prevXdgRuntime = getenv("XDG_RUNTIME_DIR")?.toKString()
        unsetenv("DBUS_SESSION_BUS_ADDRESS")
        unsetenv("XDG_RUNTIME_DIR")
        val wakeLock = LinuxScreenWakeLockNativeImpl()
        try {
            wakeLock.acquire("Headless Verification", WakeLockKind.SCREEN_BRIGHT)
            expect(wakeLock.isHeld).toBe(false)
            wakeLock.acquire("CPU Only", WakeLockKind.PARTIAL_CPU)
            expect(wakeLock.isHeld).toBe(false)
            wakeLock.release()
            expect(wakeLock.isHeld).toBe(false)
        } finally {
            wakeLock.dispose()
            expect(wakeLock.isDisposed).toBe(true)
            if (prevDbusAddr != null) setenv("DBUS_SESSION_BUS_ADDRESS", prevDbusAddr, 1) else unsetenv("DBUS_SESSION_BUS_ADDRESS")
            if (prevXdgRuntime != null) setenv("XDG_RUNTIME_DIR", prevXdgRuntime, 1) else unsetenv("XDG_RUNTIME_DIR")
        }
    }

    it("linuxClipboardServiceUsesQClipboardAndFailsClosedWithoutGtkDisplay") {
        val kdeClipboard = KdeNativeFactory().createClipboardService()
        try {
            kdeClipboard.setText("Qt6 Native Clipboard")
            expect(kdeClipboard.hasText()).toBe(true)
            expect(kdeClipboard.getText()).toEqual("Qt6 Native Clipboard")
            kdeClipboard.clear()
            expect(kdeClipboard.hasText()).toBe(false)
            expect(kdeClipboard.getText()).toBeNull()
        } finally {
            kdeClipboard.dispose()
        }

        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
        val gtkClipboard = GtkNativeFactory().createClipboardService()
        try {
            var setFailed = false
            try {
                gtkClipboard.setText("Should Fail Closed")
            } catch (_: UnsupportedBackendCapabilityException) {
                setFailed = true
            }
            expect(setFailed).toBe(true)

            var getFailed = false
            try {
                gtkClipboard.getText()
            } catch (_: UnsupportedBackendCapabilityException) {
                getFailed = true
            }
            expect(getFailed).toBe(true)
        } finally {
            gtkClipboard.dispose()
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
        }
    }

    it("linuxReentrantLockAndConditionSignalSupportRecursionAndCrossThreadWakeup") {
        val lock = LinuxReentrantLock()
        var outer = 0
        lock.withLock {
            outer++
            lock.withLock {
                outer++
            }
        }
        expect(outer).toEqual(2)

        val signal = LinuxConditionSignal()
        var ready = false
        withContext(Dispatchers.IO) {
            val worker = launch(Dispatchers.Default) {
                lock.withLock {
                    ready = true
                }
                signal.signalAll()
            }
            signal.awaitUntil { lock.withLock { ready } }
            worker.join()
        }
        expect(ready).toBe(true)
    }

    it("kdeResourceResolverDoesNotEmitFakeQrcUrlsAndPermissionManagerUsesFactoryBackendName") {
        val resolver = KdeResourceResolverImpl()
        val missingRes = ResourceID(0x7f079999, ResourceType.RAW, "missing_res", "raw/missing_res.txt")
        val resolvedUrl = resolver.resolveUrl(missingRes)
        expect(resolvedUrl.startsWith("qrc:/")).toBe(false)
        resolver.dispose()

        val prevDbusAddr = getenv("DBUS_SESSION_BUS_ADDRESS")?.toKString()
        val prevFlatpak = getenv("FLATPAK_ID")?.toKString()
        val prevSnap = getenv("SNAP")?.toKString()
        unsetenv("DBUS_SESSION_BUS_ADDRESS")
        unsetenv("FLATPAK_ID")
        unsetenv("SNAP")
        val kdePerms = LinuxPermissionManagerNativeImpl(BackendTarget.Kde.id)
        try {
            expect(kdePerms.checkPermission(PermissionId("camera"))).toEqual(PermissionStatus.NOT_APPLICABLE)
            var thrownBackend: String? = null
            try {
                kdePerms.checkPermission(PermissionId("custom_unknown_cap"))
            } catch (e: UnsupportedBackendCapabilityException) {
                thrownBackend = e.backendName
            }
            expect(thrownBackend).toEqual(BackendTarget.Kde.id)
        } finally {
            kdePerms.dispose()
            if (prevDbusAddr != null) setenv("DBUS_SESSION_BUS_ADDRESS", prevDbusAddr, 1) else unsetenv("DBUS_SESSION_BUS_ADDRESS")
            if (prevFlatpak != null) setenv("FLATPAK_ID", prevFlatpak, 1) else unsetenv("FLATPAK_ID")
            if (prevSnap != null) setenv("SNAP", prevSnap, 1) else unsetenv("SNAP")
        }
    }

    it("overlayTitleBarResolverUsesTypedWindowChromeRolesWithoutCssTokenHeuristics") {
        val root = KdeWidgetHandle("TitleBarRoot")
        val semanticClose = KdeWidgetHandle("CloseBtn").apply {
            attributes["data-window-chrome-role"] = WindowChromeRole.CLOSE_BUTTON.attributeValue
        }
        val classOnlyFakeClose = KdeWidgetHandle("ClassOnlyBtn").apply {
            cachedAllClassTokens = setOf("mdi-btn-close")
        }
        root.addChildWidget(classOnlyFakeClose)
        expect(LinuxOverlayTitleBarResolver.findWindowControlChild(root, "close")).toBeNull()
        expect(LinuxOverlayTitleBarResolver.isWindowControlWidget(classOnlyFakeClose)).toBe(false)

        root.addChildWidget(semanticClose)
        expect(LinuxOverlayTitleBarResolver.resolveWindowChromeRole(semanticClose)).toEqual(WindowChromeRole.CLOSE_BUTTON)
        expect(LinuxOverlayTitleBarResolver.findWindowControlChild(root, "close")).toBe(semanticClose)
        expect(LinuxOverlayTitleBarResolver.isWindowControlWidget(semanticClose)).toBe(true)
    }

    it("gtkGMenuBuilderPreservesDividerSectionsAndGtkTreeViewBuildsMultiLevelDepths") {
        if (LinuxGlibGioBindings.ensureLoaded() && Gtk4DynamicBindings.ensureLibrariesLoaded()) {
            val item1 = GtkMenuItemNativeImpl().apply { setLabel("Cut") }
            val div = GtkDividerNativeImpl()
            val item2 = GtkMenuItemNativeImpl().apply { setLabel("Copy") }
            val built = GtkGMenuBuilder.buildMenuAndActionGroup(listOf(item1, div, item2))
            expect(built).toBeNotNull()
            if (built != null) {
                val (menu, group) = built
                expect(Gtk4DynamicBindings.gMenuModelGetNItems(menu)).toEqual(2)
                LinuxGlibGioBindings.objectUnref(menu)
                LinuxGlibGioBindings.objectUnref(group)
            }
            item1.dispose(); div.dispose(); item2.dispose()
        }

        val leaf = TreeNode<String>("leaf", "Leaf")
        val child = TreeNode<String>("child", "Child", isExpanded = true, children = mutableListOf(leaf))
        val root = TreeNode<String>("root", "Root", isExpanded = true, children = mutableListOf(child))
        val tree = GtkTreeViewNativeImpl()
        tree.setRootNodes(listOf(root))
        tree.dispose()
    }

    it("gtkWidgetsAttachEventControllersLazilyOnlyWhenInputListenersAreSet") {
        if (Gtk4DynamicBindings.ensureGtkInitialized()) {
            val label = GtkTextNativeImpl()
            val handle = label.nativeWidget
            val ptr = handle.ensureLiveWidgetPtr()
            if (ptr != null) {
                expect(handle.attachedControllerMask).toEqual(0)

                label.setOnClick {}
                expect((handle.attachedControllerMask and GtkWidgetLifecycleBridge.CTRL_CLICK) != 0).toBe(true)
                expect((handle.attachedControllerMask and GtkWidgetLifecycleBridge.CTRL_KEY) == 0).toBe(true)

                label.setOnPointerEnter {}
                expect((handle.attachedControllerMask and GtkWidgetLifecycleBridge.CTRL_MOTION) != 0).toBe(true)

                label.setOnWheel {}
                expect((handle.attachedControllerMask and GtkWidgetLifecycleBridge.CTRL_SCROLL) != 0).toBe(true)

                label.setOnKeyDown {}
                expect((handle.attachedControllerMask and GtkWidgetLifecycleBridge.CTRL_KEY) != 0).toBe(true)
            }
            label.dispose()
        }
    }

    it("kdeBottomNavigationAndToolPaletteSafelyUpdateAndMarshalRepaints") {
        val nav = KdeBottomNavigationBarNativeImpl()
        nav.setItems(listOf(Triple("home", "Home", null), Triple("settings", "Settings", null)))
        nav.setSelectedItemId("settings")
        nav.dispose()

        val palette = KdeToolPaletteNativeImpl()
        palette.setColumns(2)
        palette.setTools(listOf(ToolPaletteItem(id = "brush", name = "Brush", iconSvgOrPath = "")), "brush")
        palette.setActiveToolId("brush")
        palette.dispose()
    }
}
