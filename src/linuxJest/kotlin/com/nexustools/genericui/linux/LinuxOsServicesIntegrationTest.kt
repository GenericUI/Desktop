@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.component.dialog.FileTypeFilter
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.desktop.system.DesktopConfigDirectoryHelper
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.dialog.FileBrowserMode
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.gtk.GtkFileBrowserDialogNativeImpl
import com.nexustools.genericui.gtk.GtkLauncher
import com.nexustools.genericui.gtk.GtkNativeFactory
import com.nexustools.genericui.gtk.GtkStandardDialogsNativeImpl
import com.nexustools.genericui.gtk.GtkSystemTrayNativeImpl
import com.nexustools.genericui.gtk.GtkUiTimerNativeImpl
import com.nexustools.genericui.linux.LinuxCurlBindings
import com.nexustools.genericui.linux.LinuxGdkPixbufBindings
import com.nexustools.genericui.linux.LinuxGdkPixbufImageCodecNativeImpl
import com.nexustools.genericui.linux.LinuxGioNetworkMonitorNativeImpl
import com.nexustools.genericui.linux.LinuxGlibGioBindings
import com.nexustools.genericui.linux.LinuxOpenSslBindings
import com.nexustools.genericui.linux.LinuxSqliteDatabaseNativeImpl
import com.nexustools.genericui.linux.LinuxXdgPreferenceStoreImpl
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import platform.posix.getpid
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val linuxOsServicesIntegrationSuite: JestSuiteNode = jestSuite("LinuxOsServicesIntegrationTest") {

    it("testLinuxXdgPreferenceStoreBsonPersistence") {

        val appName = "GenericUiLinuxPrefTest_${getpid()}"
        val store1 = LinuxXdgPreferenceStoreImpl(appName)
        try {
            store1.clear()
            store1.writeValue("theme", BinaryValue.ofString("dark"))
            store1.writeValue("count", BinaryValue.ofInt(42))
            store1.writeValue("enabled", BinaryValue.ofBoolean(true))
            val specialKeys = listOf("window:pos", "path/to/key", "100%raw", ".hidden", "CON", "~", "")
            for (k in specialKeys) {
                store1.writeValue(k, BinaryValue.ofString("linux_$k"))
            }
            expect(store1.flush()).toBe(true)
            expect(DesktopConfigDirectoryHelper.fileExists("${store1.configDirectory}/.preference_keys")).toBe(false)
            expect(DesktopConfigDirectoryHelper.fileExists("${store1.configDirectory}/.user_dir_manifest")).toBe(false)

            val store2 = LinuxXdgPreferenceStoreImpl(appName)
            try {
                expect(store2.readValue("theme")?.stringValue).toEqual("dark")
                expect(store2.readValue("count")?.asInt()).toEqual(42)
                expect(store2.readValue("enabled")?.asBoolean()).toEqual(true)
                expect(store2.contains("theme")).toBe(true)
                expect(store2.keys()).toEqual(setOf("theme", "count", "enabled") + specialKeys)
                for (k in specialKeys) {
                    expect(store2.contains(k)).toBe(true)
                    expect(store2.readValue(k)?.stringValue).toEqual("linux_$k")
                }
            } finally {
                store2.clear()
                store2.dispose()
            }
        } finally {
            store1.clear()
            store1.dispose()
        }

    }


    it("testLinuxGdkPixbufImageCodecPngJpegAndWebpRoundTrip") {

        val codec = LinuxGdkPixbufImageCodecNativeImpl()
        try {
            val w = 4
            val h = 4
            val rgba = ByteArray(w * h * 4)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val idx = (y * w + x) * 4
                    rgba[idx] = if ((x + y) % 2 == 0) 0xFF.toByte() else 0x20.toByte()
                    rgba[idx + 1] = 0x80.toByte()
                    rgba[idx + 2] = 0x40.toByte()
                    rgba[idx + 3] = 0xFF.toByte()
                }
            }
            val buffer = ImageBuffer(w, h, PixelFormat.RGBA_8888, ImageColorSpace.SRGB, rgba)

            for (format in listOf(ImageFormat.PNG, ImageFormat.JPEG, ImageFormat.WEBP)) {
                val encoded = codec.encode(buffer, ImageEncodeOptions(format = format, quality = 90))
                expect(encoded).toBeNotNull(); if (encoded == null) throw AssertionError("Expected encoded to be non-null")
                expect(encoded.isNotEmpty()).toBe(true)

                val source = ImageSource.fromBytes(encoded, format)
                val meta = codec.probeMetadata(source)
                expect(meta).toBeNotNull(); if (meta == null) throw AssertionError("Expected meta to be non-null")
                expect(meta.width).toEqual(w)
                expect(meta.height).toEqual(h)

                val decoded = codec.decode(source, ImageDecodeOptions())
                expect(decoded).toBeNotNull(); if (decoded == null) throw AssertionError("Expected decoded to be non-null")
                expect(decoded.width).toEqual(w)
                expect(decoded.height).toEqual(h)
            }
        } finally {
            codec.dispose()
        }

    }


    it("testLinuxSharedLibraryBindingsAndGioNetworkMonitor") {

        expect(LinuxGlibGioBindings.ensureLoaded()).toBe(true)
        expect(LinuxOpenSslBindings.ensureLoaded()).toBe(true)
        expect(LinuxCurlBindings.ensureLoaded()).toBe(true)
        expect(LinuxGdkPixbufBindings.ensureLoaded()).toBe(true)

        val memDb = LinuxSqliteDatabaseNativeImpl("MemProbe", ":memory:", 1)
        memDb.dispose()

        val monitor = LinuxGioNetworkMonitorNativeImpl()
        try {
            monitor.setOnConnectivityChanged { _ -> }
            // Just validate live query executes without error on host/container network stack.
            monitor.isOnline()
        } finally {
            monitor.dispose()
        }

    }


    it("testGtkDialogsSystemTrayTimersAndLauncherPrepare") {

        val tray = GtkSystemTrayNativeImpl()
        expect(tray.isSupported).toBe(true)
        tray.setIcon("/usr/share/icons/hicolor/scalable/apps/app.svg")
        tray.setTooltip("GenericUI Tray")
        tray.setBadgeText("3")
        tray.setOnTrayIconClicked {}
        expect(tray.tooltipText).toEqual("GenericUI Tray")
        expect(tray.badgeText).toEqual("3")
        tray.dispose()

        val fileDlg = GtkFileBrowserDialogNativeImpl()
        fileDlg.simulatedSelectedPaths = listOf("/tmp/sample_linux.txt")
        var pickedFiles: List<SelectedFile> = emptyList()
        fileDlg.showFileBrowser(
            parentWindow = null,
            request = FileBrowserRequest(
                mode = FileBrowserMode.OPEN_SINGLE_FILE,
                title = "Open File",
                filters = listOf(FileTypeFilter("Text Files", listOf("txt")))
            ),
            callback = object : FileBrowserCallback {
                override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {
                    pickedFiles = files
                }

                override fun onCancelled() {}
            }
        )
        expect(fileDlg.gtkEntryPoint).toEqual("gtk_file_dialog_open")
        expect(pickedFiles.map { it.pathOrUri }).toEqual(listOf("/tmp/sample_linux.txt"))

        val stdDlgs = GtkStandardDialogsNativeImpl()
        var caughtFailure1: Throwable? = null
        try {
            stdDlgs.showAlert(null, "Notice", "Headless check", BootstrapType.INFO, "OK") {}
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is UnsupportedBackendCapabilityException).toBe(true)

        val timer = GtkUiTimerNativeImpl()
        val id = timer.setTimeout(50) {}
        expect(id > 0).toBe(true)
        timer.clearTimer(id)
        timer.dispose()

        val factory = GtkNativeFactory()
        val app = GtkLauncher.prepare(
            descriptor = GenericUiAppDescriptor(appId = "org.nexustools.gtk.test", appName = "GtkPrepareTest")
        )
        expect(factory.backendName).toEqual("GTK4 (Libadwaita / Cairo / PangoCairo / GIO / libcurl / sqlite3)")
        app.dispose()

    }

    it("linuxClipboardWakeLockSurfaceHooksAndWindowInputHooksWorkOnGtkAndKde", timeoutMs = 10_000L) {
        val gtkFactory = GtkNativeFactory()
        val kdeFactory = com.nexustools.genericui.kde.KdeNativeFactory()
        expect(gtkFactory.unwrapHostFactory() === gtkFactory).toBe(true)
        expect(kdeFactory.unwrapHostFactory() === kdeFactory).toBe(true)
        expect(gtkFactory.supportsScreenWakeLock).toBe(true)
        expect(gtkFactory.supportsClipboardService).toBe(true)
        expect(kdeFactory.supportsScreenWakeLock).toBe(true)
        expect(kdeFactory.supportsClipboardService).toBe(true)

        val surfaceDesc = com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks
            .createInteractiveSurfaceHandle?.invoke("video-stage")
        expect(surfaceDesc).toBeNotNull()

        val clipboard = kdeFactory.createClipboardService()
        clipboard.setText("Linux Wayland/X11 Buffer")
        expect(clipboard.getText()).toEqual("Linux Wayland/X11 Buffer")
        clipboard.clear()
        expect(clipboard.getText()).toBeNull()
        clipboard.dispose()

        val wakeLock = gtkFactory.createScreenWakeLock()
        wakeLock.acquire("Linux Session", com.nexustools.genericui.system.WakeLockKind.SCREEN_BRIGHT)
        // Without a running D-Bus ScreenSaver/SessionManager service in headless CI, acquire fails closed (false).
        val heldAfterScreenAcquire = wakeLock.isHeld
        wakeLock.acquire("Linux Background", com.nexustools.genericui.system.WakeLockKind.PARTIAL_CPU)
        if (!heldAfterScreenAcquire) {
            expect(wakeLock.isHeld).toBe(false)
        }
        wakeLock.release()
        expect(wakeLock.isHeld).toBe(false)
        expect(wakeLock.isDisposed).toBe(false)
        wakeLock.dispose()
        expect(wakeLock.isDisposed).toBe(true)

        val gtkWin = gtkFactory.createWindow() as com.nexustools.genericui.gtk.GtkWindowNativeImpl
        val kdeWin = kdeFactory.createWindow() as com.nexustools.genericui.kde.KdeWindowNativeImpl
        val seenKeys = mutableListOf<String>()
        var localDown = 0
        gtkWin.setOnKeyDown { localDown++ }
        kdeWin.setOnKeyDown { localDown++ }
        val reg = com.nexustools.genericui.system.input.WindowInputHooks.addGlobalKeyInterceptor { ev ->
            seenKeys.add(ev.key)
            true
        }
        try {
            gtkWin.dispatchKeyDown(com.nexustools.genericui.event.KeyEvent(key = "MediaPlayPause", keyCode = 179))
            kdeWin.dispatchKeyDown(com.nexustools.genericui.event.KeyEvent(key = "Space", keyCode = 32))
            expect(seenKeys).toEqual(listOf("MediaPlayPause", "Space"))
            expect(localDown).toEqual(0)
        } finally {
            reg.dispose()
            gtkWin.closeWindow()
            kdeWin.closeWindow()
        }
    }

    it("linuxResourceResolverParsesEmbeddedKeysAndExcludesUrisAndDrivePaths") {
        val resolver = LinuxResourceResolverImpl()
        try {
            expect(resolver.parseEmbeddedResourceKey("app:icon_svg")).toEqual("app" to "icon_svg")
            expect(resolver.parseEmbeddedResourceKey("res://icon_svg")).toEqual("app" to "icon_svg")
            expect(resolver.parseEmbeddedResourceKey("genericui:drawable_loading_svg")).toEqual("genericui" to "drawable_loading_svg")
            expect(resolver.parseEmbeddedResourceKey("C:\\foo\\icon.png")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("file:///usr/share/icon.svg")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("http://example.com/icon.svg")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("https://example.com/icon.svg")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("data:image/svg+xml,<svg/>")).toBeNull()
            expect(resolver.parseEmbeddedResourceKey("blob:https://example.com/1")).toBeNull()
        } finally {
            resolver.dispose()
        }
    }
}
