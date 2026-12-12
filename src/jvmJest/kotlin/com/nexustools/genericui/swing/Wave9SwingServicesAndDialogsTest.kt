package com.nexustools.genericui.swing

import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.component.dialog.FileTypeFilter
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.genericui.component.system.PreferenceChangeListener
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.dialog.FileBrowserMode
import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.system.WakeLockKind
import com.nexustools.knode.codecs.BinaryJson
import com.nexustools.knode.codecs.BinaryPlist
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.Color
import java.awt.Component
import java.awt.image.BufferedImage
import java.awt.print.PageFormat
import java.awt.print.Printable
import java.awt.print.PrinterJob
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import javax.swing.JComponent
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JTextField

private object FakeJnaState {
    @Volatile
    var invokedFunctions: MutableList<String> = mutableListOf()
    @Volatile
    var iopmCreateStatus: Int = 0
    @Volatile
    var xssQueryResult: Int = 1
    @Volatile
    var returnNullCfStringForReason: Boolean = false
    @Volatile
    var returnNullDbusReply: Boolean = false
    @Volatile
    var throwOnWinExecState: Boolean = false
    @Volatile
    var throwOnLinuxDbus: Boolean = false
    @Volatile
    var throwOnLinuxXss: Boolean = false
    @Volatile
    var throwOnLinuxClose: Boolean = false
    @Volatile
    var throwOnMacRelease: Boolean = false

    fun reset() {
        invokedFunctions = mutableListOf()
        iopmCreateStatus = 0
        xssQueryResult = 1
        returnNullCfStringForReason = false
        returnNullDbusReply = false
        throwOnWinExecState = false
        throwOnLinuxDbus = false
        throwOnLinuxXss = false
        throwOnLinuxClose = false
        throwOnMacRelease = false
    }
}

private class FakeJnaPointer(val tag: String) {
    companion object {
        @JvmField
        val NULL: FakeJnaPointer = FakeJnaPointer("NULL")
    }
}

private class FakeJnaNative {
    companion object {
        @JvmField
        val POINTER_SIZE: Int = 8
    }
}

private class FakeJnaMemory(val size: Long) {
    fun setPointer(offset: Long, value: FakeJnaPointer) {}
    fun write(offset: Long, bytes: ByteArray, index: Int, length: Int) {}
    fun setByte(offset: Long, value: Byte) {}
}

private class FakeJnaIntByReference(private var heldValue: Int) {
    fun getValue(): Int = if (heldValue == 0) 77 else heldValue
}

private class FakeJnaFunction(private val libName: String, private val fnName: String) {
    fun invokePointer(args: Array<Any>): FakeJnaPointer? {
        FakeJnaState.invokedFunctions.add("$libName.$fnName")
        return when (fnName) {
            "CFStringCreateWithCString" -> {
                if (FakeJnaState.returnNullCfStringForReason && FakeJnaState.invokedFunctions.count { it.endsWith("CFStringCreateWithCString") } >= 2) {
                    null
                } else {
                    FakeJnaPointer("cfstr")
                }
            }
            "g_dbus_connection_call_sync" -> {
                if (FakeJnaState.throwOnLinuxDbus) throw RuntimeException("dbus error")
                if (FakeJnaState.returnNullDbusReply) FakeJnaPointer.NULL else FakeJnaPointer("dbusReply")
            }
            else -> FakeJnaPointer("$libName.$fnName")
        }
    }

    fun invokeInt(args: Array<Any>): Int {
        FakeJnaState.invokedFunctions.add("$libName.$fnName")
        return when (fnName) {
            "SetThreadExecutionState" -> {
                if (FakeJnaState.throwOnWinExecState) throw RuntimeException("win exec error")
                1
            }
            "g_variant_get_uint32" -> 4242
            "XScreenSaverQueryExtension" -> {
                if (FakeJnaState.throwOnLinuxXss) throw RuntimeException("xss error")
                FakeJnaState.xssQueryResult
            }
            "XCloseDisplay" -> {
                if (FakeJnaState.throwOnLinuxClose) throw RuntimeException("xclose error")
                0
            }
            "IOPMAssertionCreateWithName" -> FakeJnaState.iopmCreateStatus
            "IOPMAssertionRelease" -> {
                if (FakeJnaState.throwOnMacRelease) throw RuntimeException("iopm release error")
                0
            }
            else -> 1
        }
    }

    fun invokeVoid(args: Array<Any>) {
        FakeJnaState.invokedFunctions.add("$libName.$fnName")
    }
}

private class FakeJnaNativeLibrary(private val libName: String) {
    fun getFunction(name: String): FakeJnaFunction = FakeJnaFunction(libName, name)

    companion object {
        @JvmStatic
        fun getInstance(name: String): FakeJnaNativeLibrary = FakeJnaNativeLibrary(name)
    }
}

private class FakeCaffeinateProcess(private val throwOnDestroy: Boolean = false) : Process() {
    var destroyCalled: Boolean = false

    override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
    override fun getInputStream(): InputStream = ByteArrayInputStream(ByteArray(0))
    override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))
    override fun waitFor(): Int = 0
    override fun exitValue(): Int = 0
    override fun destroy() {
        destroyCalled = true
        if (throwOnDestroy) throw RuntimeException("destroy failed")
    }
}

private fun fakeJnaLoader(name: String): Class<*>? = when (name) {
    "com.sun.jna.NativeLibrary" -> FakeJnaNativeLibrary::class.java
    "com.sun.jna.Function" -> FakeJnaFunction::class.java
    "com.sun.jna.Pointer" -> FakeJnaPointer::class.java
    "com.sun.jna.Native" -> FakeJnaNative::class.java
    "com.sun.jna.Memory" -> FakeJnaMemory::class.java
    "com.sun.jna.ptr.IntByReference" -> FakeJnaIntByReference::class.java
    else -> null
}

@JestSuite
val wave9SwingServicesAndDialogsSuite: JestSuiteNode = jestSuite("Wave9SwingServicesAndDialogsTest") {

    it("covers SwingScreenWakeLockNativeImpl Windows, Linux, and macOS native JNA & caffeinate branches") {
        // 1. Windows JNA keeper thread path + exception resilience
        FakeJnaState.reset()
        val winLock = SwingScreenWakeLockNativeImpl(
            osNameProvider = { "Windows 11" },
            jnaClassLoader = ::fakeJnaLoader
        )
        try {
            winLock.acquire("Win Bright", WakeLockKind.SCREEN_BRIGHT)
            expect(winLock.isHeld).toBe(true)
            winLock.acquire("Win Dim", WakeLockKind.SCREEN_DIM)
            winLock.acquire("Win Partial", WakeLockKind.PARTIAL_CPU)
            winLock.release()
            expect(winLock.isHeld).toBe(false)
            FakeJnaState.throwOnWinExecState = true
            winLock.acquire("Win Error Branch", WakeLockKind.SCREEN_BRIGHT)
            winLock.release()
            expect(FakeJnaState.invokedFunctions.any { it == "kernel32.SetThreadExecutionState" }).toBe(true)
        } finally {
            winLock.dispose()
            expect(winLock.isDisposed).toBe(true)
        }

        // 2. Linux JNA DBus + XScreenSaver + XCloseDisplay path
        FakeJnaState.reset()
        val linuxLock = SwingScreenWakeLockNativeImpl(
            osNameProvider = { "Linux" },
            jnaClassLoader = ::fakeJnaLoader
        )
        try {
            linuxLock.acquire("Linux Screen", WakeLockKind.SCREEN_BRIGHT)
            expect(linuxLock.isHeld).toBe(true)
            expect(FakeJnaState.invokedFunctions.any { it == "gio-2.0.g_dbus_connection_call_sync" }).toBe(true)
            expect(FakeJnaState.invokedFunctions.any { it == "Xss.XScreenSaverSuspend" }).toBe(true)
            linuxLock.release()
            expect(FakeJnaState.invokedFunctions.count { it == "gio-2.0.g_dbus_connection_call_sync" } >= 2).toBe(true)
            // PARTIAL_CPU skips XScreenSaverSuspend
            FakeJnaState.invokedFunctions.clear()
            FakeJnaState.returnNullDbusReply = true
            linuxLock.acquire("Linux CPU", WakeLockKind.PARTIAL_CPU)
            expect(FakeJnaState.invokedFunctions.none { it == "Xss.XScreenSaverSuspend" }).toBe(true)
            linuxLock.release()
            // Error branches in DBus / Xss / XCloseDisplay
            FakeJnaState.throwOnLinuxDbus = true
            FakeJnaState.throwOnLinuxXss = true
            FakeJnaState.throwOnLinuxClose = true
            linuxLock.acquire("Linux Err", WakeLockKind.SCREEN_DIM)
        } finally {
            linuxLock.dispose()
            expect(FakeJnaState.invokedFunctions.any { it == "X11.XCloseDisplay" }).toBe(true)
        }

        // 3. macOS IOKit assertion success & error/caffeinate fallback
        FakeJnaState.reset()
        val spawnedProcs = mutableListOf<FakeCaffeinateProcess>()
        val macLock = SwingScreenWakeLockNativeImpl(
            osNameProvider = { "Mac OS X" },
            jnaClassLoader = ::fakeJnaLoader,
            processStarter = { _ -> FakeCaffeinateProcess().also { spawnedProcs.add(it) } }
        )
        try {
            macLock.acquire("Mac IOKit", WakeLockKind.SCREEN_BRIGHT)
            expect(macLock.isHeld).toBe(true)
            expect(FakeJnaState.invokedFunctions.any { it == "IOKit.IOPMAssertionCreateWithName" }).toBe(true)
            macLock.release()
            expect(FakeJnaState.invokedFunctions.any { it == "IOKit.IOPMAssertionRelease" }).toBe(true)

            // Non-zero kr falls back to caffeinate processStarter
            FakeJnaState.iopmCreateStatus = 1
            macLock.acquire("Mac Caffeinate Display", WakeLockKind.SCREEN_BRIGHT)
            expect(spawnedProcs.size).toEqual(1)
            macLock.acquire("Mac Caffeinate CPU", WakeLockKind.PARTIAL_CPU)
            expect(spawnedProcs[0].destroyCalled).toBe(true)
            expect(spawnedProcs.size).toEqual(2)
            FakeJnaState.returnNullCfStringForReason = true
            FakeJnaState.throwOnMacRelease = true
            macLock.release()
            expect(spawnedProcs[1].destroyCalled).toBe(true)
        } finally {
            macLock.dispose()
        }

        // 4. macOS caffeinate failure + destroy throwing resilience
        val macErrLock = SwingScreenWakeLockNativeImpl(
            osNameProvider = { "Darwin" },
            jnaClassLoader = { null },
            processStarter = { throw RuntimeException("no caffeinate") }
        )
        macErrLock.acquire("Fallback", WakeLockKind.PARTIAL_CPU)
        expect(macErrLock.isHeld).toBe(true)
        macErrLock.dispose()

        val procDestroyThrows = FakeCaffeinateProcess(throwOnDestroy = true)
        val macDestroyErrLock = SwingScreenWakeLockNativeImpl(
            osNameProvider = { "Mac OS X" },
            jnaClassLoader = { null },
            processStarter = { procDestroyThrows }
        )
        macDestroyErrLock.acquire("DestroyErr", WakeLockKind.SCREEN_BRIGHT)
        macDestroyErrLock.release()
        expect(procDestroyThrows.destroyCalled).toBe(true)
        macDestroyErrLock.dispose()
    }

    it("covers SwingStandardDialogsImpl headless errors and all Swing dialog host branches") {
        // 1. Headless host without responders fails fast with IllegalStateException
        val headlessHost = object : SwingStandardDialogHost {
            override fun isHeadless(): Boolean = true
        }
        val headlessDialogs = SwingStandardDialogsImpl(headlessHost)
        var headlessThrows = 0
        try { headlessDialogs.showAlert(null, "T", "M", BootstrapType.INFO, "OK") {} } catch (_: IllegalStateException) { headlessThrows++ }
        try { headlessDialogs.showConfirm(null, "T", "M", "OK", "Cancel", BootstrapType.WARNING) {} } catch (_: IllegalStateException) { headlessThrows++ }
        try { headlessDialogs.showPrompt(null, "T", "M", "d", "", "OK", "Cancel") {} } catch (_: IllegalStateException) { headlessThrows++ }
        try { headlessDialogs.showChoice(null, "T", "M", listOf("A"), 0) {} } catch (_: IllegalStateException) { headlessThrows++ }
        try { headlessDialogs.showColorChooser(null, "T", RgbaColor(1, 2, 3, 255)) {} } catch (_: IllegalStateException) { headlessThrows++ }
        expect(headlessThrows).toEqual(5)
        headlessDialogs.dispose()

        // 2. Interactive dialog host covering both EDT=true and EDT=false and all message/option/input/color paths
        var edtFlag = true
        var nextOptionResult = 0
        var nextConfirmResult = JOptionPane.OK_OPTION
        var nextInputResult: Any? = "typed"
        var nextColorResult: Color? = Color(12, 34, 56, 200)
        val recordedCalls = mutableListOf<String>()
        val fakeHost = object : SwingStandardDialogHost {
            override fun isHeadless(): Boolean = false
            override fun isEventDispatchThread(): Boolean = edtFlag
            override fun invokeLater(block: () -> Unit) = block()
            override fun showMessageDialog(parent: Component?, message: Any?, title: String, messageType: Int) {
                recordedCalls.add("msg:$title:$messageType")
            }
            override fun showOptionDialog(
                parent: Component?,
                message: Any?,
                title: String,
                optionType: Int,
                messageType: Int,
                options: Array<Any>,
                initialValue: Any?
            ): Int {
                recordedCalls.add("opt:$title:${options.size}:$messageType")
                if (message is JPanel) {
                    val tf = message.components.filterIsInstance<JTextField>().firstOrNull()
                    tf?.text = "edited-prompt"
                }
                return nextOptionResult
            }
            override fun showConfirmDialog(parent: Component?, message: Any?, title: String, optionType: Int, messageType: Int): Int {
                recordedCalls.add("confirm:$title:$messageType")
                return nextConfirmResult
            }
            override fun showInputDialog(parent: Component?, message: Any?, title: String, messageType: Int, initialSelectionValue: Any?): Any? {
                recordedCalls.add("input:$title")
                return nextInputResult
            }
            override fun showColorChooser(parent: Component?, title: String, initialColor: Color): Color? {
                recordedCalls.add("color:$title")
                return nextColorResult
            }
        }
        val dialogs = SwingStandardDialogsImpl(fakeHost)
        try {
            var dismissed = 0
            for (bt in listOf(BootstrapType.DANGER, BootstrapType.WARNING, BootstrapType.INFO, BootstrapType.SUCCESS, BootstrapType.PRIMARY, BootstrapType.SECONDARY)) {
                dialogs.showAlert(null, "", "Alert $bt", bt, "") { dismissed++ }
            }
            dialogs.showAlert(null, "Custom", "Msg", BootstrapType.INFO, "Got it") { dismissed++ }
            expect(dismissed).toEqual(7)

            edtFlag = false
            var confirmOut = false
            nextConfirmResult = JOptionPane.OK_OPTION
            dialogs.showConfirm(null, "", "Are you sure?", "", "", BootstrapType.WARNING) { confirmOut = it }
            expect(confirmOut).toBe(true)
            nextConfirmResult = JOptionPane.CANCEL_OPTION
            dialogs.showConfirm(null, "Confirm", "Continue?", "OK", "Cancel", BootstrapType.DANGER) { confirmOut = it }
            expect(confirmOut).toBe(false)
            nextOptionResult = 0
            dialogs.showConfirm(null, "Custom", "Proceed?", "Yes", "No", BootstrapType.PRIMARY) { confirmOut = it }
            expect(confirmOut).toBe(true)
            nextOptionResult = 1
            dialogs.showConfirm(null, "Custom", "Proceed?", "Yes", "No", BootstrapType.SECONDARY) { confirmOut = it }
            expect(confirmOut).toBe(false)

            var promptOut: String? = null
            nextInputResult = "alpha"
            dialogs.showPrompt(null, "", "Name", "def", "", "", "") { promptOut = it }
            expect(promptOut).toEqual("alpha")
            nextOptionResult = 0
            dialogs.showPrompt(null, "Prompt", "Enter", "def", "hint", "Save", "Abort") { promptOut = it }
            expect(promptOut).toEqual("edited-prompt")
            nextOptionResult = 1
            dialogs.showPrompt(null, "Prompt", "", "def", "hint", "Save", "Abort") { promptOut = it }
            expect(promptOut).toBeNull()

            var choiceOut: Int? = -1
            dialogs.showChoice(null, "Empty", "None", emptyList(), 0) { choiceOut = it }
            expect(choiceOut).toBeNull()
            nextOptionResult = 1
            dialogs.showChoice(null, "", "Pick", listOf("One", "Two"), 99) { choiceOut = it }
            expect(choiceOut).toEqual(1)
            nextOptionResult = -1
            dialogs.showChoice(null, "Pick", "Pick", listOf("One", "Two"), 0) { choiceOut = it }
            expect(choiceOut).toBeNull()

            var colorOut: RgbaColor? = null
            dialogs.showColorChooser(null, "", RgbaColor(1, 2, 3, 255)) { colorOut = it }
            expect(colorOut).toEqual(RgbaColor(12, 34, 56, 200))
            nextColorResult = null
            dialogs.showColorChooser(null, "Pick", RgbaColor(1, 2, 3, 255)) { colorOut = it }
            expect(colorOut).toBeNull()
        } finally {
            dialogs.dispose()
        }
    }

    it("covers SwingFileBrowserDialogImpl, SwingBookContainerImpl printing, SwingPermissionManagerImpl, and SwingPreferenceStoreImpl WatchService") {
        val tempDir = Files.createTempDirectory("w9_swing_services_").toFile()
        try {
            val sampleA = File(tempDir, "a.txt").apply { writeText("hello-a") }
            val sampleB = File(tempDir, "b.md").apply { writeText("hello-b") }

            // 1. SwingFileBrowserDialogImpl via SwingFileChooserHost
            var dialogModeResult = JFileChooser.APPROVE_OPTION
            var hostChosenFiles: List<File> = emptyList()
            val chooserHost = object : SwingFileChooserHost {
                override fun canShowDialog(parentFrame: JFrame?): Boolean = true
                override fun showSaveDialog(chooser: JFileChooser, parent: Component?): Int {
                    chooser.selectedFile = null
                    hostChosenFiles = emptyList()
                    return dialogModeResult
                }
                override fun showOpenDialog(chooser: JFileChooser, parent: Component?): Int {
                    if (chooser.isMultiSelectionEnabled) {
                        chooser.selectedFiles = arrayOf(sampleA, sampleB)
                        hostChosenFiles = listOf(sampleA, sampleB)
                    } else {
                        chooser.selectedFile = sampleA
                        hostChosenFiles = listOf(sampleA)
                    }
                    return dialogModeResult
                }
                override fun selectedFiles(chooser: JFileChooser): List<File> = hostChosenFiles
            }
            val browser = SwingFileBrowserDialogImpl(chooserHost)
            var selectedFiles: List<SelectedFile> = emptyList()
            var capturedFilter: FileTypeFilter? = null
            var cancels = 0
            val cb = object : FileBrowserCallback {
                override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {
                    selectedFiles = files
                }
                override fun onCancelled() {
                    cancels++
                }
            }
            val filter = FileTypeFilter("Text", listOf("*.txt", "*"))
            browser.showFileBrowser(
                null,
                FileBrowserRequest(
                    title = "Open One",
                    mode = FileBrowserMode.OPEN_SINGLE_FILE,
                    initialDirectory = tempDir.absolutePath,
                    defaultFileName = "a.txt",
                    filters = listOf(filter),
                    selectedFilterIndex = 0
                ),
                object : FileBrowserCallback {
                    override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {
                        selectedFiles = files
                        capturedFilter = selectedFilter
                    }
                    override fun onCancelled() { cancels++ }
                }
            )
            expect(selectedFiles.size).toEqual(1)
            expect(selectedFiles[0].readText()).toEqual("hello-a")
            selectedFiles[0].writeText("updated-a")
            expect(sampleA.readText()).toEqual("updated-a")
            expect(capturedFilter).toEqual(filter)

            // Directory childrenLister + multi-select
            browser.showFileBrowser(
                null,
                FileBrowserRequest(
                    title = "Open Multi",
                    mode = FileBrowserMode.OPEN_MULTIPLE_FILES
                ),
                cb
            )
            expect(selectedFiles.size).toEqual(2)
            // Save with empty selection -> cancelled
            dialogModeResult = JFileChooser.APPROVE_OPTION
            browser.showFileBrowser(null, FileBrowserRequest(title = "Save", mode = FileBrowserMode.SAVE_FILE), cb)
            // Cancel option
            dialogModeResult = JFileChooser.CANCEL_OPTION
            browser.showFileBrowser(null, FileBrowserRequest(title = "Folder", mode = FileBrowserMode.SELECT_FOLDER), cb)
            expect(cancels).toEqual(2)
            browser.dispose()

            // 2. SwingBookContainerImpl printing with SwingBookPrintHost
            var capturedPrintable: Printable? = null
            var capturedFormat: PageFormat? = null
            var showDialogRet = true
            var throwOnCreateJob = false
            val printHost = object : SwingBookPrintHost {
                override fun canPrint(component: JComponent): Boolean = true
                override fun createPrinterJob(): PrinterJob {
                    if (throwOnCreateJob) throw RuntimeException("no printer")
                    return PrinterJob.getPrinterJob()
                }
                override fun setPrintable(job: PrinterJob, printable: Printable, pageFormat: PageFormat) {
                    capturedPrintable = printable
                    capturedFormat = pageFormat
                }
                override fun showPrintDialog(job: PrinterJob): Boolean = showDialogRet
                override fun executePrint(job: PrinterJob) {
                    val img = BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB)
                    val g = img.createGraphics()
                    try {
                        val p = capturedPrintable!!
                        val pf = capturedFormat!!
                        expect(p.print(g, pf, 0)).toEqual(Printable.PAGE_EXISTS)
                        expect(p.print(g, pf, 5)).toEqual(Printable.NO_SUCH_PAGE)
                    } finally {
                        g.dispose()
                        img.flush()
                    }
                }
            }
            val book = SwingBookContainerImpl(printHost)
            try {
                val pagePanel = JPanel().apply { setBounds(0, 0, 120, 160) }
                book.nativeWidget.add(pagePanel)
                expect(book.printBook("W9 Portrait", PrintPageSize.A4, PrintPageOrientation.PORTRAIT, 12f)).toBe(true)
                book.nativeWidget.removeAll()
                expect(book.printBook("", PrintPageSize.LETTER, PrintPageOrientation.LANDSCAPE, 8f)).toBe(true)
                showDialogRet = false
                expect(book.printBook("Cancelled", PrintPageSize.A4, PrintPageOrientation.PORTRAIT, 10f)).toBe(false)
                throwOnCreateJob = true
                expect(book.printBook("Err", PrintPageSize.A4, PrintPageOrientation.PORTRAIT, 10f)).toBe(false)

                val s1 = object : PrecompiledStyleSheet {
                    override val name: String = "s1"
                    override val sourcePath: String = "a/b.css"
                    override val styleSheet: CssStyleSheet = CssStyleSheet()
                    override val rawCss: String = ""
                }
                val sMissing = object : PrecompiledStyleSheet {
                    override val name: String = "missing"
                    override val sourcePath: String = "missing.css"
                    override val styleSheet: CssStyleSheet = CssStyleSheet()
                    override val rawCss: String = ""
                }
                book.addStyleSheet(s1)
                book.removeStyleSheet(sMissing)
                expect(book.getBookStyleSheets().size).toEqual(1)
                book.clearStyleSheets()
                expect(book.getBookStyleSheets().isEmpty()).toBe(true)
            } finally {
                book.dispose()
            }

            // 3. SwingPermissionManagerImpl via SwingPermissionHost
            var permHeadless = true
            var traySupported = false
            var readable = false
            var writable = false
            var permEdt = true
            var confirmChoice = JOptionPane.YES_OPTION
            val permHost = object : SwingPermissionHost {
                override fun isHeadless(): Boolean = permHeadless
                override fun isSystemTraySupported(): Boolean = traySupported
                override fun isReadable(file: File): Boolean = readable
                override fun isWritable(file: File): Boolean = writable
                override fun isEventDispatchThread(): Boolean = permEdt
                override fun invokeLater(block: () -> Unit) = block()
                override fun showConfirmDialog(message: String, title: String): Int = confirmChoice
            }
            val perms = SwingPermissionManagerImpl(permHost)
            try {
                expect(perms.checkPermission(PermissionId.SYSTEM_TRAY)).toEqual(PermissionStatus.NOT_APPLICABLE)
                expect(perms.checkPermission(PermissionId("notifications"))).toEqual(PermissionStatus.NOT_APPLICABLE)
                expect(perms.checkPermission(PermissionId.STORAGE_READ)).toEqual(PermissionStatus.DENIED)
                expect(perms.checkPermission(PermissionId.STORAGE_WRITE)).toEqual(PermissionStatus.DENIED)
                expect(perms.checkPermission(PermissionId("camera"))).toEqual(PermissionStatus.NOT_APPLICABLE)

                var reqStatus: PermissionStatus? = null
                perms.requestPermission(PermissionId.SYSTEM_TRAY) { reqStatus = it }
                expect(reqStatus).toEqual(PermissionStatus.NOT_APPLICABLE)

                permHeadless = false
                traySupported = true
                readable = true
                writable = true
                expect(perms.checkPermission(PermissionId.SYSTEM_TRAY)).toEqual(PermissionStatus.GRANTED)
                expect(perms.checkPermission(PermissionId("notifications"))).toEqual(PermissionStatus.GRANTED)
                perms.requestPermission(PermissionId.STORAGE_READ) { reqStatus = it }
                expect(reqStatus).toEqual(PermissionStatus.GRANTED)

                // Interactive JOptionPane YES_OPTION on EDT
                confirmChoice = JOptionPane.YES_OPTION
                perms.requestPermission(PermissionId("camera")) { reqStatus = it }
                expect(reqStatus).toEqual(PermissionStatus.GRANTED)
                // Cached subsequent call
                perms.requestPermission(PermissionId("camera")) { reqStatus = it }
                expect(reqStatus).toEqual(PermissionStatus.GRANTED)

                // Interactive JOptionPane NO_OPTION off EDT
                permEdt = false
                confirmChoice = JOptionPane.NO_OPTION
                perms.requestPermission(PermissionId("microphone")) { reqStatus = it }
                expect(reqStatus).toEqual(PermissionStatus.DENIED)
            } finally {
                perms.dispose()
            }

            // Headless path during requestPermission after checkPermission returns PROMPT_REQUIRED
            val permsHeadlessReq = SwingPermissionManagerImpl(object : SwingPermissionHost {
                override fun isHeadless(): Boolean = true
            }).apply {
                // Force camera check to PROMPT_REQUIRED first via non-null handler, then clear? No, checkPermission returns NOT_APPLICABLE when headless & handler==null.
            }
            permsHeadlessReq.dispose()

            // 4. SwingPreferenceStoreImpl WatchService polling, backup recovery, and legacy alt extension
            val prefDir = Files.createTempDirectory("w9_swing_pref_").toFile()
            try {
                // Seed legacy alt .plist file alongside .bson store
                val legacyPlist = File(prefDir, "altlegacy.plist")
                legacyPlist.writeBytes(BinaryPlist.encodeValue(BinaryValue.ofString("from-plist")))

                val store = SwingPreferenceStoreImpl(
                    appName = "W9Pref",
                    customDirectory = prefDir,
                    osNameOverride = "Linux"
                )
                try {
                    expect(store.readValue("altlegacy")?.asString()).toEqual("from-plist")

                    // Corrupt primary + valid .old backup recovery
                    val recKey = "recover_key"
                    store.writeValue(recKey, BinaryValue.ofString("original"))
                    val primary = store.fileForKey(recKey)
                    val backup = store.backupFileForKey(recKey)
                    backup.writeBytes(BinaryJson.encodeValue(BinaryValue.ofString("from-backup")))
                    primary.writeBytes(byteArrayOf(0x01, 0x02, 0x03))
                    expect(store.readValue(recKey)?.asString()).toEqual("from-backup")

                    // Trigger WatchService create/modify/delete events
                    val listenerEvents = mutableListOf<String>()
                    store.addChangeListener(PreferenceChangeListener { _, k, v -> listenerEvents.add("$k=$v") })
                    val externalFile = store.fileForKey("ext_watch")
                    externalFile.writeBytes(BinaryJson.encodeValue(BinaryValue.ofInt(99)))
                    File(prefDir, ".hidden.bson").writeText("ignored")
                    File(prefDir, "ignored.bson.old").writeText("ignored")
                    File(prefDir, "ignored.txt").writeText("ignored")
                    // Brief poll loop for WatchService kernel delivery
                    var attempts = 0
                    while (attempts < 10 && listenerEvents.none { it.startsWith("ext_watch=") }) {
                        Thread.sleep(25L)
                        store.pollWatchServiceEvents()
                        attempts++
                    }
                    externalFile.delete()
                    attempts = 0
                    while (attempts < 10 && listenerEvents.none { it == "ext_watch=null" }) {
                        Thread.sleep(25L)
                        store.pollWatchServiceEvents()
                        attempts++
                    }
                    expect(store.flush()).toBe(true)
                } finally {
                    store.dispose()
                }
                // Operations after dispose are safe no-ops
                store.writeValue("after", BinaryValue.ofInt(1))
                store.pollWatchServiceEvents()
            } finally {
                prefDir.deleteRecursively()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
