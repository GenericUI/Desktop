package com.nexustools.genericui.swing

import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.component.dialog.FileTypeFilter
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.dialog.FileBrowserMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.style.theme.ThemeConfig
import com.nexustools.genericui.util.db.DatabaseColumnSpec
import com.nexustools.genericui.util.db.DatabaseColumnType
import com.nexustools.genericui.util.db.DatabaseFilter
import com.nexustools.genericui.util.db.DatabaseQuery
import com.nexustools.genericui.util.db.DatabaseRecord
import com.nexustools.genericui.util.db.DatabaseTableSchema
import com.nexustools.genericui.util.db.DatabaseValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import java.io.File
import java.nio.file.Files

@JestSuite
val swingSystemServicesAndDialogsDeepCoverageSuite: JestSuiteNode = jestSuite("SwingSystemServicesAndDialogsDeepCoverageTest") {

    it("swingDatabaseNativeImplExercisesSchemaCrudAlterTableCountDeleteTablesAndDrop") {
        val db = SwingDatabaseNativeImpl(databaseName = "DeepDb", filePath = ":memory:", version = 2)
        try {
            expect(db.query(DatabaseQuery("missing_tbl")).isEmpty()).toBe(true)
            expect(db.count(DatabaseQuery("missing_tbl"))).toEqual(0L)
            expect(db.deleteWhere(DatabaseQuery("missing_tbl"))).toEqual(0)

            val schema = DatabaseTableSchema(
                tableName = "items",
                primaryKeyColumn = "key",
                columns = listOf(
                    DatabaseColumnSpec("key", DatabaseColumnType.STRING, primaryKey = true, nullable = false),
                    DatabaseColumnSpec("name", DatabaseColumnType.STRING, nullable = true),
                    DatabaseColumnSpec("qty", DatabaseColumnType.INT64, nullable = true),
                    DatabaseColumnSpec("price", DatabaseColumnType.FLOAT64, nullable = true),
                    DatabaseColumnSpec("active", DatabaseColumnType.BOOLEAN, nullable = true),
                    DatabaseColumnSpec("payload", DatabaseColumnType.BLOB, nullable = true)
                )
            )
            expect(db.defineTable(schema)).toBe(true)
            expect(db.putRecord(
                "items",
                DatabaseRecord(
                    key = "k1",
                    values = mapOf(
                        "key" to DatabaseValue.of("k1"),
                        "name" to DatabaseValue.of("Widget"),
                        "qty" to DatabaseValue.of(7L),
                        "price" to DatabaseValue.of(12.5),
                        "active" to DatabaseValue.of(true),
                        "payload" to DatabaseValue.of(byteArrayOf(1, 2, 3))
                    )
                )
            )).toBe(true)

            // Dynamic column expansion + NULL bind
            expect(db.putRecord(
                "items",
                DatabaseRecord(
                    key = "k2",
                    values = mapOf(
                        "key" to DatabaseValue.of("k2"),
                        "name" to DatabaseValue.Null,
                        "extraTag" to DatabaseValue.of("beta")
                    )
                )
            )).toBe(true)

            // Implicit table creation via putRecord without prior defineTable
            expect(db.putRecord(
                "implicit_tbl",
                DatabaseRecord(key = "i1", values = mapOf("title" to DatabaseValue.of("Note")))
            )).toBe(true)

            expect(db.count(DatabaseQuery("items"))).toEqual(2L)
            val rows = db.query(DatabaseQuery("items", filter = DatabaseFilter.eq("key", DatabaseValue.of("k1"))))
            expect(rows.size).toEqual(1)
            expect(rows[0].getString("name")).toEqual("Widget")
            expect(rows[0]["qty"]?.longValue).toEqual(7L)
            expect(rows[0]["price"]?.doubleValue).toEqual(12.5)
            expect(rows[0]["active"]?.booleanValue).toBe(true)
            expect(rows[0]["payload"]?.blobValue?.toByteArray()?.toList()).toEqual(listOf<Byte>(1, 2, 3))

            val allTables = db.tables()
            expect("items" in allTables).toBe(true)
            expect("implicit_tbl" in allTables).toBe(true)

            expect(db.deleteWhere(DatabaseQuery("items", filter = DatabaseFilter.eq("key", DatabaseValue.of("k2"))))).toEqual(1)
            expect(db.count(DatabaseQuery("items"))).toEqual(1L)
            expect(db.dropTable("items")).toBe(true)
            expect(db.dropTable("items")).toBe(false)
        } finally {
            db.dispose()
        }
        expect(db.defineTable(DatabaseTableSchema("after_dispose"))).toBe(false)
        expect(db.tables().isEmpty()).toBe(true)
    }

    it("swingUserDirectoryFileBrowserStandardDialogsAndPermissionsCoverAllBranches") {
        val tempRoot = Files.createTempDirectory("genericui_swing_userdir_test").toFile()
        try {
            val userDir = SwingUserDirectoryNativeImpl(
                appName = "TestApp",
                subdirectory = "sub/dir",
                isCache = true,
                customDirectory = tempRoot
            )
            expect(userDir.usesFileSystemBasePath).toBe(true)
            expect(userDir.ensureDirectoryExists()).toBe(true)
            expect(userDir.writeBytes("a.bin", byteArrayOf(10, 20, 30))).toBe(true)
            expect(userDir.exists("a.bin")).toBe(true)
            expect(userDir.fileSize("a.bin")).toEqual(3L)
            expect(userDir.readBytes("a.bin")?.toList()).toEqual(listOf<Byte>(10, 20, 30))
            expect(userDir.readBytes("missing.bin")).toBeNull()
            expect(userDir.fileSize("missing.bin")).toEqual(0L)
            expect(userDir.listFiles()).toEqual(listOf("a.bin"))
            expect(userDir.totalByteSize()).toEqual(3L)
            expect(userDir.resolveFilePath("a.bin").endsWith("a.bin")).toBe(true)
            expect(userDir.delete("a.bin")).toBe(true)
            expect(userDir.delete("a.bin")).toBe(false)
            expect(userDir.writeBytes("b.bin", byteArrayOf(1, 2))).toBe(true)
            expect(userDir.clearAll()).toEqual(1)
            userDir.dispose()
            expect(userDir.writeBytes("c.bin", byteArrayOf(9))).toBe(false)
            expect(userDir.readBytes("b.bin")).toBeNull()
            expect(userDir.listFiles().isEmpty()).toBe(true)

            expect(SwingUserDirectoryNativeImpl.resolveHostAppCacheDirectory("MyApp").name.isNotEmpty()).toBe(true)
            expect(SwingUserDirectoryNativeImpl.resolveHostAppConfigDirectory("MyApp").name.isNotEmpty()).toBe(true)

            // SwingFileBrowserDialogImpl (headless fails fast; interactive host executes callbacks honestly)
            val headlessBrowser = SwingFileBrowserDialogImpl(object : SwingFileChooserHost {
                override fun canShowDialog(parentFrame: javax.swing.JFrame?): Boolean = false
            })
            val sampleFile = File(tempRoot, "note.txt").apply { writeText("hello") }
            var selected: List<SelectedFile> = emptyList()
            var cancelledCount = 0
            val cb = object : FileBrowserCallback {
                override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {
                    selected = files
                }

                override fun onCancelled() {
                    cancelledCount++
                }
            }
            val filter = FileTypeFilter("Text", listOf("*.txt", "md"))
            var headlessUnsupported = false
            try {
                headlessBrowser.showFileBrowser(
                    parentWindow = null,
                    request = FileBrowserRequest(title = "Headless Save", mode = FileBrowserMode.SAVE_FILE),
                    callback = cb
                )
            } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
                headlessUnsupported = true
            }
            expect(headlessUnsupported).toBe(true)
            headlessBrowser.dispose()

            var nextDialogResult = javax.swing.JFileChooser.APPROVE_OPTION
            var nextSelection: List<File> = listOf(sampleFile, tempRoot)
            val mockHost = object : SwingFileChooserHost {
                override fun canShowDialog(parentFrame: javax.swing.JFrame?): Boolean = true
                override fun showSaveDialog(chooser: javax.swing.JFileChooser, parent: java.awt.Component?): Int = nextDialogResult
                override fun showOpenDialog(chooser: javax.swing.JFileChooser, parent: java.awt.Component?): Int = nextDialogResult
                override fun selectedFiles(chooser: javax.swing.JFileChooser): List<File> = nextSelection
            }
            val browser = SwingFileBrowserDialogImpl(mockHost)
            browser.showFileBrowser(
                parentWindow = null,
                request = FileBrowserRequest(
                    title = "Save Note",
                    mode = FileBrowserMode.SAVE_FILE,
                    initialDirectory = tempRoot.absolutePath,
                    defaultFileName = "note.txt",
                    showHiddenFiles = true,
                    filters = listOf(filter),
                    selectedFilterIndex = 0
                ),
                callback = cb
            )
            expect(selected.size).toEqual(2)
            expect(selected[0].name).toEqual("note.txt")
            expect(selected[0].readText()).toEqual("hello")
            selected[0].writeText("updated")
            expect(sampleFile.readText()).toEqual("updated")
            expect(selected[1].isDirectory).toBe(true)
            expect(selected[1].listChildren().isNotEmpty()).toBe(true)

            nextSelection = emptyList()
            browser.showFileBrowser(
                parentWindow = null,
                request = FileBrowserRequest(title = "Folder", mode = FileBrowserMode.SELECT_FOLDER),
                callback = cb
            )
            nextDialogResult = javax.swing.JFileChooser.CANCEL_OPTION
            browser.showFileBrowser(
                parentWindow = null,
                request = FileBrowserRequest(title = "Cancel", mode = FileBrowserMode.OPEN_SINGLE_FILE),
                callback = cb
            )
            expect(cancelledCount).toEqual(2)
            browser.dispose()

            // SwingStandardDialogsImpl responders & disposal check
            val stdDialogs = SwingStandardDialogsImpl()
            stdDialogs.alertResponder = { _, _, _, _ -> }
            stdDialogs.confirmResponder = { _, _, _, _, _ -> true }
            stdDialogs.promptResponder = { _, _, def, _, _, _ -> def }
            stdDialogs.choiceResponder = { _, _, _, idx -> idx }
            stdDialogs.colorResponder = { _, c -> c }
            stdDialogs.showAlert(null, "T", "M", BootstrapType.SUCCESS, "Done") {}
            var confRes: Boolean? = null
            stdDialogs.showConfirm(null, "T", "M", "Yes", "No", BootstrapType.INFO) { confRes = it }
            expect(confRes).toBe(true)
            var promptRes: String? = null
            stdDialogs.showPrompt(null, "T", "M", "abc", "", "OK", "Cancel") { promptRes = it }
            expect(promptRes).toEqual("abc")
            var choiceRes: Int? = null
            stdDialogs.showChoice(null, "T", "M", listOf("X", "Y"), 1) { choiceRes = it }
            expect(choiceRes).toEqual(1)
            var colorRes: RgbaColor? = null
            stdDialogs.showColorChooser(null, "Pick", RgbaColor.RED) { colorRes = it }
            expect(colorRes).toEqual(RgbaColor.RED)
            stdDialogs.dispose()
            expect(stdDialogs.isDisposed).toBe(true)
            var threwAfterDispose = false
            try {
                stdDialogs.showAlert(null, "T", "M", BootstrapType.INFO, "OK") {}
            } catch (_: IllegalStateException) {
                threwAfterDispose = true
            }
            expect(threwAfterDispose).toBe(true)

            // SwingPermissionManagerImpl
            val perms = SwingPermissionManagerImpl()
            expect(perms.checkPermission(PermissionId.STORAGE_READ)).toEqual(PermissionStatus.GRANTED)
            expect(perms.checkPermission(PermissionId.STORAGE_WRITE)).toEqual(PermissionStatus.GRANTED)
            perms.checkPermission(PermissionId.SYSTEM_TRAY)
            perms.checkPermission(PermissionId("notifications"))

            perms.runtimePermissionHandler = { _, cbPerm -> cbPerm(PermissionStatus.GRANTED) }
            expect(perms.checkPermission(PermissionId("camera"))).toEqual(PermissionStatus.PROMPT_REQUIRED)
            var camStatus: PermissionStatus? = null
            perms.requestPermission(PermissionId("camera")) { camStatus = it }
            expect(camStatus).toEqual(PermissionStatus.GRANTED)
            // Cached hit
            var camCached: PermissionStatus? = null
            perms.requestPermission(PermissionId("camera")) { camCached = it }
            expect(camCached).toEqual(PermissionStatus.GRANTED)

            var unsupportedPerm = false
            try {
                perms.checkPermission(PermissionId("bluetooth_unknown"))
            } catch (_: UnsupportedBackendCapabilityException) {
                unsupportedPerm = true
            }
            expect(unsupportedPerm).toBe(true)
            perms.dispose()
            expect(perms.isDisposed).toBe(true)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    it("swingNativeFactoryLauncherAppTimerNetworkAndDispatcherCoverAllContracts") {
        val prevFactory = GenericUI.activeFactory
        val prevInteractive = SwingApplicationImpl.interactiveSwingGuiEnabled
        val prevThemeOverride = SystemThemeDetector.overrideDetectedTheme
        val prevBackendDetector = SystemThemeDetector.backendDetector
        val prevThemeHook = SystemThemeDetector.onThemeAppliedHook
        val prevDefaultThemeMode = GenericUI.defaultThemeMode
        val prevDefaultThemeConfig = GenericUI.defaultThemeConfig
        val prevAppName = GenericUI.applicationName
        SwingApplicationImpl.interactiveSwingGuiEnabled = false
        val factory = SwingNativeFactory()
        var preparedApp: com.nexustools.genericui.component.shell.IApplication? = null
        try {
            expect(factory.backendTarget).toEqual(BackendTarget.Swing)
            expect(factory.backendName).toEqual("swing")
            expect(factory.supportsScreenWakeLock).toBe(true)
            expect(factory.supportsClipboardService).toBe(true)
            expect(factory.supportsWindowStatePersistence).toBe(true)
            expect(factory.defaultTitleCapabilities.isSupported).toBe(true)
            factory.supportsSystemTray
            factory.getPrimaryMonitorBounds()
            factory.isWindowRectOnScreen(Rect(10, 10, 200, 200))

            val loop = KNodeEventLoop()
            factory.configureKNodeRuntime(loop)

            val created = listOf(
                factory.createMenuBar(),
                factory.createMenu(),
                factory.createMenuItem(checkable = true, radio = false),
                factory.createContextMenu(),
                factory.createDockWorkspace(),
                factory.createDockArea(),
                factory.createDockGroup(),
                factory.createDockPanel(),
                factory.createDockWindow(),
                factory.createToolPalette(),
                factory.createContainer("row"),
                factory.createContainer("card", "div"),
                factory.createStyledContainer("card", "div"),
                factory.createStyledComponent("badge", "span"),
                factory.createBookContainer(),
                factory.createScrollView(),
                factory.createDivider(),
                factory.createText("p", "lead"),
                factory.createMarkdownView(),
                factory.createImage(),
                factory.createTable(),
                factory.createButton("btn"),
                factory.createStyledButton("btn"),
                factory.createDropdown(),
                factory.createTextInput(false),
                factory.createStyledTextInput(true, "form-control"),
                factory.createSelect(),
                factory.createCheckbox(switchStyle = true, radioStyle = false),
                factory.createRangeSlider(),
                factory.createTab(true),
                factory.createTabContainer(),
                factory.createNavbar(),
                factory.createBottomNavigationBar(),
                factory.createProgressBar(),
                factory.createSpinner(),
                factory.createPopover(),
                factory.createDialogWindow(),
                factory.createFileBrowserDialog(),
                factory.createStandardDialogs(),
                factory.createLazyList(),
                factory.createLazyGrid(),
                factory.createTreeView(),
                factory.createUiThreadDispatcher(),
                factory.createUiTimerScheduler(),
                factory.createAnimationScheduler(),
                factory.createPermissionManager(),
                factory.createSystemTray(),
                factory.createScreenWakeLock(),
                factory.createClipboardService(),
                factory.createNetworkMonitor(),
                factory.createResourceResolver()
            )
            expect(created.size).toEqual(51)
            for (item in created) {
                if (item is com.nexustools.genericui.core.Disposable) {
                    item.dispose()
                }
            }

            // SwingApplicationImpl
            val app = factory.createApplication() as SwingApplicationImpl
            expect(app.nativeApplication).toEqual("SwingApplication")
            app.setThemeMode(ThemeMode.DARK)
            expect(app.getThemeMode()).toEqual(ThemeMode.DARK)
            app.setThemeColor("#336699")
            expect(app.getThemeColor()).toEqual("#336699")
            app.setThemeConfig(ThemeConfig(mode = ThemeMode.LIGHT))
            expect(app.getThemeConfig().mode).toEqual(ThemeMode.LIGHT)
            var started = false
            app.runEventLoop { started = true }
            expect(started).toBe(true)
            expect(app.isRunning()).toBe(true)
            app.exitApplication(0)
            expect(app.isRunning()).toBe(false)
            app.dispose()
            expect(app.isDisposed).toBe(true)

            // Static OS / theme parsing helpers on SwingApplicationImpl
            expect(SwingApplicationImpl.isMacOs("Mac OS X")).toBe(true)
            expect(SwingApplicationImpl.isWindowsOs("Windows 11")).toBe(true)
            expect(SwingApplicationImpl.isLinuxOs("Linux")).toBe(true)
            expect(SwingApplicationImpl.resolvePreferredSystemLafClassName("Linux", "javax.swing.plaf.metal.MetalLookAndFeel", "org.gtk.GTKLookAndFeel"))
                .toEqual("org.gtk.GTKLookAndFeel")
            val macDarkBytes = com.nexustools.knode.codecs.BinaryPlist.encode(mapOf("AppleInterfaceStyle" to "Dark"))
            val macLightBytes = com.nexustools.knode.codecs.BinaryPlist.encode(emptyMap<String, Any>())
            expect(SwingApplicationImpl.parseMacOsGlobalPreferencesPlist(macDarkBytes)).toEqual(ThemeMode.DARK)
            expect(SwingApplicationImpl.parseMacOsGlobalPreferencesPlist(macLightBytes)).toEqual(ThemeMode.LIGHT)
            expect(SwingApplicationImpl.parseGtkSettingsIni("gtk-theme-name=Adwaita-dark")).toEqual(ThemeMode.DARK)
            expect(SwingApplicationImpl.parseGtkSettingsIni("gtk-theme-name=Adwaita")).toEqual(ThemeMode.LIGHT)
            expect(SwingApplicationImpl.parseKdeGlobalsTheme("[General]\nColorScheme=BreezeDark\n")).toEqual(ThemeMode.DARK)
            expect(SwingApplicationImpl.parseKdeGlobalsTheme("[General]\nColorScheme=Breeze\n")).toEqual(ThemeMode.LIGHT)

            // SwingUiTimerImpl
            val timer = SwingUiTimerImpl()
            var timeoutHits = 0
            var intervalHits = 0
            val tid1 = timer.setTimeout(50) { timeoutHits++ }
            val tid2 = timer.setInterval(25) { intervalHits++ }
            expect(tid1 > 0 && tid2 > 0).toBe(true)
            timer.advanceTimeBy(60)
            expect(timeoutHits).toEqual(1)
            expect(intervalHits >= 2).toBe(true)
            timer.clearTimer(tid2)
            timer.setTimeout(100) {}
            timer.clearAllTimers()
            timer.dispose()
            expect(timer.setTimeout(10) {}).toEqual(-1)
            expect(timer.setInterval(10) {}).toEqual(-1)

            // SwingNetworkMonitorImpl & SwingUiThreadDispatcherNativeImpl
            var onlineVal = true
            val netChanges = mutableListOf<Boolean>()
            val net = SwingNetworkMonitorImpl(onlineProbe = { onlineVal })
            expect(net.isOnline()).toBe(true)
            net.setOnConnectivityChanged { netChanges.add(it) }
            onlineVal = false
            expect(net.pollConnectivityOnce()).toBe(false)
            expect(netChanges).toEqual(listOf(false))
            net.setOnConnectivityChanged(null)
            net.dispose()

            val dispatcher = SwingUiThreadDispatcherNativeImpl()
            expect(dispatcher.isSplitThreadingEnabled).toBe(true)
            var uiRan = false
            dispatcher.dispatchToUi { uiRan = true }
            dispatcher.flushAllQueues()
            expect(uiRan).toBe(true)
            expect(dispatcher.runOnUiBlocking { 42 }).toEqual(42)

            // SwingLauncher.prepare
            preparedApp = SwingLauncher.prepare(
                descriptor = GenericUiAppDescriptor(appId = "test.swing", appName = "SwingPrep", windowWidth = 800, windowHeight = 600)
            )
            expect(preparedApp!!.backendTarget).toEqual(BackendTarget.Swing)
            preparedApp!!.dispose()
            preparedApp = null
        } finally {
            preparedApp?.dispose()
            com.nexustools.genericui.animation.Animator.cancelAllAnimations()
            com.nexustools.genericui.event.PopupMouseCaptureManager.clear()
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
            if (prevFactory != null) {
                com.nexustools.genericui.threading.GenericUiThreading.onFactoryInitialized(prevFactory)
            }
            SystemThemeDetector.overrideDetectedTheme = prevThemeOverride
            SystemThemeDetector.backendDetector = prevBackendDetector
            SystemThemeDetector.onThemeAppliedHook = prevThemeHook
            GenericUI.defaultThemeMode = prevDefaultThemeMode
            GenericUI.defaultThemeConfig = prevDefaultThemeConfig
            GenericUI.applicationName = prevAppName
            SwingApplicationImpl.interactiveSwingGuiEnabled = prevInteractive
        }
    }
}
