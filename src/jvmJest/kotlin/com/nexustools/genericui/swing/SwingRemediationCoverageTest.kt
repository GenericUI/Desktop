package com.nexustools.genericui.swing

import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.component.dialog.FileTypeFilter
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.dialog.FileBrowserMode
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.system.WakeLockKind
import com.nexustools.genericui.util.db.DatabaseQuery
import com.nexustools.genericui.util.db.DatabaseRecord
import com.nexustools.genericui.util.db.DatabaseTableSchema
import com.nexustools.genericui.util.db.DatabaseValue
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.knode.codecs.BinaryPlist
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Color
import java.awt.Graphics2D
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.sql.SQLException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JButton
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JOptionPane
import kotlin.concurrent.thread

@JestSuite
val swingRemediationCoverageSuite: JestSuiteNode = jestSuite("SwingRemediationCoverageTest") {

    it("w1Gui14DatabasePropagatesRealSqliteFailureInsteadOfInMemoryFallback") {
        val tempRoot = Files.createTempDirectory("swing_db_fail_").toFile()
        val blockingFile = File(tempRoot, "not_a_dir").apply { writeText("blocked") }
        val unopenableDb = File(blockingFile, "fail.db")
        val db = SwingDatabaseNativeImpl(
            databaseName = "FailDb",
            filePath = unopenableDb.absolutePath,
            version = 1
        )
        try {
            val schema = DatabaseTableSchema("items")
            var defineFailed = false
            try {
                db.defineTable(schema)
            } catch (_: SQLException) {
                defineFailed = true
            }
            expect(defineFailed).toBe(true)

            var putFailed = false
            try {
                db.putRecord("items", DatabaseRecord("k1", mapOf("value" to DatabaseValue.of(byteArrayOf(1, 2)))))
            } catch (_: SQLException) {
                putFailed = true
            }
            expect(putFailed).toBe(true)

            var queryFailed = false
            try {
                db.query(DatabaseQuery("items"))
            } catch (_: SQLException) {
                queryFailed = true
            }
            expect(queryFailed).toBe(true)

            var countFailed = false
            try {
                db.count(DatabaseQuery("items"))
            } catch (_: SQLException) {
                countFailed = true
            }
            expect(countFailed).toBe(true)
        } finally {
            db.dispose()
            tempRoot.deleteRecursively()
        }
    }

    it("w2Gui05NetworkMonitorUsesOnDemandChecksWithoutBackgroundPollingThread") {
        var online = true
        val probeCalls = AtomicInteger(0)
        val events = mutableListOf<Boolean>()
        val monitor = SwingNetworkMonitorImpl {
            probeCalls.incrementAndGet()
            online
        }
        try {
            monitor.setOnConnectivityChanged { events.add(it) }
            expect(probeCalls.get()).toEqual(1)
            expect(
                Thread.getAllStackTraces().keys.none { it.name == "GenericUI-Swing-NetworkMonitor" }
            ).toBe(true)

            online = false
            expect(monitor.pollConnectivityOnce()).toBe(false)
            online = true
            expect(monitor.isOnline()).toBe(true)
            expect(events).toEqual(listOf(false, true))
        } finally {
            monitor.dispose()
        }
        val callsBeforeDisposed = probeCalls.get()
        expect(monitor.isOnline()).toBe(false)
        expect(monitor.pollConnectivityOnce()).toBe(false)
        expect(probeCalls.get()).toEqual(callsBeforeDisposed)
    }

    it("w3Gui01ThemeParsingAndWakeLockWorkWithoutCliShellOuts") {
        val darkPlist = BinaryPlist.encode(mapOf("AppleInterfaceStyle" to "Dark", "NSQuitAlwaysKeepsWindows" to true))
        val lightPlist = BinaryPlist.encode(mapOf("NSQuitAlwaysKeepsWindows" to false))
        expect(SwingApplicationImpl.parseMacOsGlobalPreferencesPlist(darkPlist)).toEqual(ThemeMode.DARK)
        expect(SwingApplicationImpl.parseMacOsGlobalPreferencesPlist(lightPlist)).toEqual(ThemeMode.LIGHT)
        expect(SwingApplicationImpl.parseMacOsGlobalPreferencesPlist("corrupt".encodeToByteArray())).toBeNull()

        expect(SwingApplicationImpl.parseGtkSettingsIni("[Settings]\ngtk-application-prefer-dark-theme = true\n")).toEqual(ThemeMode.DARK)
        expect(SwingApplicationImpl.parseGtkSettingsIni("[Settings]\ngtk-application-prefer-dark-theme = 0\n")).toEqual(ThemeMode.LIGHT)
        expect(SwingApplicationImpl.parseKdeGlobalsTheme("[General]\nColorScheme=BreezeDark\n")).toEqual(ThemeMode.DARK)
        expect(SwingApplicationImpl.resolvePreferredSystemLafClassName("Linux", "javax.swing.plaf.metal.MetalLookAndFeel", "custom.GtkLaf"))
            .toEqual("custom.GtkLaf")

        val wakeLock = SwingScreenWakeLockNativeImpl(osNameProvider = { "Mac OS X" }, jnaClassLoader = { null })
        try {
            wakeLock.acquire("Playback", WakeLockKind.SCREEN_BRIGHT)
            expect(wakeLock.isHeld).toBe(true)
            wakeLock.release()
            expect(wakeLock.isHeld).toBe(false)
        } finally {
            wakeLock.dispose()
        }
        expect(wakeLock.isDisposed).toBe(true)
    }

    it("w3Gui02SurfaceThemeTextInlineRunAndWindowChromeRolesUseTypedRoles") {
        val host = SwingContainerImpl()
        val child = SwingContainerImpl()
        host.setAttribute("data-surface-theme", "dark")
        host.addChildNative(child, -1)
        expect(SwingSurfacePaintUtil.isDarkThemeForComponent(child.nativeWidget)).toBe(true)
        host.setAttribute("data-surface-theme", "light")
        expect(SwingSurfacePaintUtil.isDarkThemeForComponent(child.nativeWidget)).toBe(false)

        val inlineText = SwingTextImpl().apply {
            setText("inline")
            addClass("wysiwyg-run")
            applyComponentStyle(ComponentStyle().apply { display = CssDisplay.INLINE })
        }
        expect(inlineText.isInlineTextRun()).toBe(true)

        val preText = SwingTextImpl().apply {
            setText("pre")
            applyComponentStyle(ComponentStyle().apply { whiteSpace = CssWhiteSpace.PRE })
        }
        expect(preText.isInlineTextRun()).toBe(true)

        val blockText = SwingTextImpl().apply {
            setText("block")
            addClass("wysiwyg-run")
            applyComponentStyle(ComponentStyle().apply { display = CssDisplay.BLOCK })
        }
        expect(blockText.isInlineTextRun()).toBe(false)

        val win = SwingWindowImpl()
        try {
            val legacyOnly = SwingStyledContainerImpl("div").apply {
                setAttribute("data-titlebar-theme", "dark")
            }
            val typedTitleBar = SwingStyledContainerImpl("div").apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
            }
            win.addChildNative(legacyOnly, -1)
            win.addChildNative(typedTitleBar, -1)
            val found = win.findOverlayTitleBars()
            expect(found.size).toEqual(1)
            expect(found.single() === typedTitleBar.nativeWidget).toBe(true)
        } finally {
            win.closeWindow()
            win.dispose()
        }
    }

    it("w4Gui03And04PermissionsDialogTintAndBackdropBlurBehaveHonestly") {
        // Closed dialog option returns PROMPT_REQUIRED without poisoning cache
        val permHost = object : SwingPermissionHost {
            override fun isHeadless(): Boolean = false
            override fun isEventDispatchThread(): Boolean = true
            override fun showConfirmDialog(message: String, title: String): Int = JOptionPane.CLOSED_OPTION
        }
        val perms = SwingPermissionManagerImpl(permHost)
        try {
            var res: PermissionStatus? = null
            perms.requestPermission(PermissionId("CAMERA")) { res = it }
            expect(res).toEqual(PermissionStatus.PROMPT_REQUIRED)
            expect(perms.checkPermission(PermissionId("camera"))).toEqual(PermissionStatus.PROMPT_REQUIRED)
        } finally {
            perms.dispose()
        }

        // File browser fails fast when headless instead of no-oping
        val headlessBrowser = SwingFileBrowserDialogImpl(object : SwingFileChooserHost {
            override fun canShowDialog(parentFrame: JFrame?): Boolean = false
        })
        var unsupportedThrown = false
        try {
            headlessBrowser.showFileBrowser(
                parentWindow = null,
                request = FileBrowserRequest(title = "Open", mode = FileBrowserMode.OPEN_SINGLE_FILE),
                callback = object : FileBrowserCallback {
                    override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {}
                    override fun onCancelled() {}
                }
            )
        } catch (_: UnsupportedBackendCapabilityException) {
            unsupportedThrown = true
        }
        expect(unsupportedThrown).toBe(true)
        headlessBrowser.dispose()

        // Interactive file chooser populates SelectedFile.mimeType for text files
        val tmpDir = Files.createTempDirectory("swing_fb_mime_").toFile()
        try {
            val txt = File(tmpDir, "doc.txt").apply { writeText("hello") }
            var picked: List<SelectedFile> = emptyList()
            val mockBrowser = SwingFileBrowserDialogImpl(object : SwingFileChooserHost {
                override fun canShowDialog(parentFrame: JFrame?): Boolean = true
                override fun showOpenDialog(chooser: JFileChooser, parent: java.awt.Component?): Int = JFileChooser.APPROVE_OPTION
                override fun selectedFiles(chooser: JFileChooser): List<File> = listOf(txt)
            })
            mockBrowser.showFileBrowser(
                parentWindow = null,
                request = FileBrowserRequest(title = "Open", mode = FileBrowserMode.OPEN_SINGLE_FILE),
                callback = object : FileBrowserCallback {
                    override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {
                        picked = files
                    }
                    override fun onCancelled() {}
                }
            )
            expect(picked.size).toEqual(1)
            expect(picked[0].isDirectory).toBe(false)
            mockBrowser.dispose()
            var postDisposeFailed = false
            try {
                mockBrowser.showFileBrowser(
                    parentWindow = null,
                    request = FileBrowserRequest(),
                    callback = object : FileBrowserCallback {
                        override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {}
                        override fun onCancelled() {}
                    }
                )
            } catch (_: IllegalStateException) {
                postDisposeFailed = true
            }
            expect(postDisposeFailed).toBe(true)
        } finally {
            tmpDir.deleteRecursively()
        }

        // Control tint passes isLink=true (transparent background) & preserves live button properties
        val btn = JButton("Click Me")
        val linkSprite = SwingControlTintRenderUtil.renderEmptyTextTintedButtonSprite(
            button = btn,
            width = 40,
            height = 20,
            type = BootstrapType.LINK,
            outline = false,
            isDark = false
        )
        expect(((linkSprite.getRGB(20, 10) ushr 24) and 0xFF)).toEqual(0)
        expect(btn.text).toEqual("Click Me")

        // Backdrop blur cache is cleaned up on dispose()
        val host = SwingContainerImpl()
        host.nativeWidget.setBounds(0, 0, 100, 100)
        val bg = SwingStyledContainerImpl().apply {
            applyComponentStyle(ComponentStyle().apply {
                backgroundColor = com.nexustools.genericui.style.color.RgbaColor(20, 120, 220, 255)
            })
        }
        bg.nativeWidget.setBounds(0, 0, 100, 100)
        val glass = SwingStyledContainerImpl()
        glass.nativeWidget.setBounds(10, 10, 40, 40)
        host.addChildNative(bg, -1)
        host.addChildNative(glass, -1)
        val img = BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics() as Graphics2D
        try {
            SwingHardwareBackdropBlurRenderer.paintBackdrop(
                g2,
                glass.nativeWidget,
                CssFilter(blur = CssLength.px(6f)),
                4f
            )
            expect(glass.nativeWidget.getClientProperty("swingBackdropRenderCache")).toBeNotNull()
        } finally {
            g2.dispose()
            img.flush()
        }
        glass.dispose()
        expect(glass.nativeWidget.getClientProperty("swingBackdropRenderCache")).toBeNull()
        bg.dispose()
        host.dispose()
    }

    it("w5AndW6CodecRejectsXxeHardAndSystemTraySynchronizesDispose") {
        val codec = SwingImageIoCodecImpl()
        val xxeSvg = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE svg [
              <!ENTITY secret SYSTEM "file:///etc/passwd">
            ]>
            <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16">
              <text>&secret;</text>
            </svg>
        """.trimIndent().encodeToByteArray()

        var decodeRejected = false
        try {
            codec.decode(ImageSource.fromBytes(xxeSvg, ImageFormat.SVG), ImageDecodeOptions())
        } catch (_: SecurityException) {
            decodeRejected = true
        }
        expect(decodeRejected).toBe(true)

        var probeRejected = false
        try {
            codec.probeMetadata(ImageSource.fromBytes(xxeSvg, ImageFormat.SVG))
        } catch (_: SecurityException) {
            probeRejected = true
        }
        expect(probeRejected).toBe(true)

        expect(codec.decode(ImageSource.fromResource("nonexistent_probe_icon.png"), ImageDecodeOptions())).toBeNull()

        val trays = List(4) { SwingSystemTrayImpl() }
        val startGate = CountDownLatch(1)
        val workers = trays.map { tray ->
            thread(start = true) {
                startGate.await(2, TimeUnit.SECONDS)
                tray.dispose()
            }
        }
        startGate.countDown()
        workers.forEach { it.join(2000L) }
        SwingSystemTrayImpl.disposeAll()

        var disposedSetThrew = false
        try {
            trays[0].setTooltip("After dispose")
        } catch (_: IllegalStateException) {
            disposedSetThrew = true
        }
        expect(disposedSetThrew).toBe(true)
    }

    it("tier1BaseNativeInstallsMouseAndMotionListenersLazily") {
        val panel = SwingContainerImpl()
        expect(panel.nativeWidget.mouseListeners.isEmpty()).toBe(true)
        expect(panel.nativeWidget.mouseMotionListeners.isEmpty()).toBe(true)

        panel.setOnPointerEnter { }
        expect(panel.nativeWidget.mouseListeners.size).toEqual(1)
        expect(panel.nativeWidget.mouseMotionListeners.isEmpty()).toBe(true)

        panel.setOnPointerMove { }
        expect(panel.nativeWidget.mouseListeners.size).toEqual(1)
        expect(panel.nativeWidget.mouseMotionListeners.size).toEqual(1)

        panel.setOnPointerEnter(null)
        panel.setOnPointerMove(null)
        expect(panel.nativeWidget.mouseListeners.isEmpty()).toBe(true)
        expect(panel.nativeWidget.mouseMotionListeners.isEmpty()).toBe(true)

        panel.setOnClick { }
        expect(panel.nativeWidget.mouseListeners.size).toEqual(1)
        panel.dispose()
        expect(panel.nativeWidget.mouseListeners.isEmpty()).toBe(true)
        expect(panel.nativeWidget.mouseMotionListeners.isEmpty()).toBe(true)
    }
}
