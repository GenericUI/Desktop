@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.linux.LinuxResourceResolverImpl
import com.nexustools.genericui.linux.LinuxSqliteDatabaseNativeImpl
import com.nexustools.genericui.linux.LinuxXdgCacheDirectoryImpl
import com.nexustools.genericui.linux.LinuxXdgConfigDirectoryImpl
import com.nexustools.genericui.linux.style.LinuxBackdropFilterController
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.util.CacheDirectory
import com.nexustools.genericui.util.ConfigDirectory
import com.nexustools.genericui.util.db.DatabaseColumnSpec
import com.nexustools.genericui.util.db.DatabaseColumnType
import com.nexustools.genericui.util.db.DatabaseFilter
import com.nexustools.genericui.util.db.DatabaseQuery
import com.nexustools.genericui.util.db.DatabaseRecord
import com.nexustools.genericui.util.db.DatabaseSortDirection
import com.nexustools.genericui.util.db.DatabaseTableSchema
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.io.KNodeWritable
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.getpid
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect

private inline fun <reified T> findWidgetNativeImpl(root: DesktopNativeWidget): T? {
    val queue = ArrayDeque<DesktopNativeWidget>()
    queue.addLast(root)
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        val impl = cur.attributes["nativeImpl"]
        if (impl is T) return impl
        for (child in cur.children) {
            queue.addLast(child)
        }
    }
    return null
}

@JestSuite
val kdeAsyncIoDatabaseAndNetworkingSuite: JestSuiteNode = jestSuite("KdeAsyncIoDatabaseAndNetworkingTest") {

    it("testKdeUserDirectoryAndResourceStream") {

        val factory = KdeNativeFactory()
        expect(factory.backendTarget).toEqual(BackendTarget.Kde)
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.activeFactory = factory

            val configDirImpl = factory.createConfigDirectory("KdeTestSuiteApp_${getpid()}", "ui")
            val cacheDirImpl = factory.createCacheDirectory("KdeTestSuiteApp_${getpid()}", "thumbnails")
            expect(configDirImpl is LinuxXdgConfigDirectoryImpl).toBe(true)
            expect(cacheDirImpl is LinuxXdgCacheDirectoryImpl).toBe(true)

            val configDir = ConfigDirectory(
                appName = "KdeTestSuiteApp_${getpid()}",
                subdirectory = "ui",
                factory = factory
            )
            val cacheDir = CacheDirectory(
                appName = "KdeTestSuiteApp_${getpid()}",
                subdirectory = "thumbnails",
                factory = factory
            )
            expect(configDir.write("layout.json", KNodeBuffer.from("{\"dock\":true}"))).toBe(true)
            expect(configDir.readTextAsync("layout.json")).toEqual("{\"dock\":true}")

            val rawResId = ResourceID(0x7f070222, ResourceType.RAW, "kde_qss", "raw/kde_style.txt")
            Resources.activeTable.registerRawText(rawResId, "QWidget { color: #eff0f1; }")
            val resolver = factory.createResourceResolver()
            expect(resolver is LinuxResourceResolverImpl).toBe(true)
            val resStream = Resources.openStream(rawResId)
            expect(resStream).toBeNotNull(); if (resStream == null) throw AssertionError("Expected resStream to be non-null")
            expect(resStream is KNodeReadable).toBe(true)
            expect(resStream.readAll().await().toString(KNodeBufferEncoding.UTF8)).toEqual("QWidget { color: #eff0f1; }")
            resStream.close().await()

            configDir.clear()
            cacheDir.clear()
            configDir.dispose()
            cacheDir.dispose()
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testKdeDatabaseSqliteTransactionsAndStreams") {

        val factory = KdeNativeFactory()
        val dbPath = "/tmp/genericui_kde_sqlite_${getpid()}.db"
        platform.posix.unlink(dbPath)

        val db = factory.createDatabase("KdeCatalog", dbPath, 2)
        expect(db is LinuxSqliteDatabaseNativeImpl).toBe(true)

        val schema = DatabaseTableSchema(
            tableName = "widgets",
            primaryKeyColumn = "key",
            columns = listOf(
                DatabaseColumnSpec("key", DatabaseColumnType.STRING, primaryKey = true),
                DatabaseColumnSpec("name", DatabaseColumnType.STRING, nullable = false, indexed = true),
                DatabaseColumnSpec("priority", DatabaseColumnType.INT64, nullable = false, indexed = true)
            )
        )
        expect(db.defineTable(schema)).toBe(true)
        expect(db.putRecord(
                "widgets",
                DatabaseRecord("w1").withString("name", "KStatusNotifierItem").withLong("priority", 10L)
            )).toBe(true)
        expect(db.putRecord(
                "widgets",
                DatabaseRecord("w2").withString("name", "KBusyIndicatorWidget").withLong("priority", 20L)
            )).toBe(true)

        val query = DatabaseQuery.from("widgets")
            .where(DatabaseFilter.gte("priority", 10L))
            .orderBy("priority", DatabaseSortDirection.DESCENDING)
        val rows = db.query(query)
        expect(rows.size).toEqual(2)
        expect(rows.first().key).toEqual("w2")
        expect(rows.first().getString("name")).toEqual("KBusyIndicatorWidget")

        val writable: KNodeWritable = db.openWritable("blobs", "icon")
        writable.write(byteArrayOf(4, 5, 6))
        writable.end().await()

        val readable: KNodeReadable? = db.openReadable("blobs", "icon")
        expect(readable).toBeNotNull(); if (readable == null) throw AssertionError("Expected readable to be non-null")
        expect(readable.readAll().await().toByteArray().toList()).toEqual(listOf<Byte>(4, 5, 6))
        readable.close().await()
        db.dispose()

        val reopened = factory.createDatabase("KdeCatalog", dbPath, 2)
        val persisted = reopened.getRecord("widgets", "w1")
        expect(persisted).toBeNotNull(); if (persisted == null) throw AssertionError("Expected persisted to be non-null")
        expect(persisted.getString("name")).toEqual("KStatusNotifierItem")
        reopened.dispose()

        platform.posix.unlink(dbPath)
        platform.posix.unlink("$dbPath-wal")
        platform.posix.unlink("$dbPath-shm")

    }


    it("testKdeAttachedNativeDialogWindowLifecycleAndZOrder") {

        val factory = KdeNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)
            val mainWindow = Window(title = "KDE Main Window")
            mainWindow.setContent(Container())
            mainWindow.show(factory)
            val mainImpl = KdeWindowNativeImpl.activeWindows.lastOrNull()
            expect(mainImpl).toBeNotNull(); if (mainImpl == null) throw AssertionError("Expected mainImpl to be non-null")

            val dialog = DialogWindow(title = "KDE Preferences", modal = true)
            dialog.setContent(Container())
            dialog.setWindowSize(Size(440, 300))
            dialog.open(mainWindow)

            expect(dialog.isWindowShown).toBe(true)
            expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(true)
            val dialogImpl = DesktopDialogWindowNativeImpl.activeDialogs.lastOrNull() as? KdeDialogWindowNativeImpl
            expect(dialogImpl).toBeNotNull(); if (dialogImpl == null) throw AssertionError("Expected dialogImpl to be non-null")
            expect(dialogImpl.isModal).toBe(true)
            expect(dialogImpl.isSeparateNativeWindow).toBe(true)
            expect(dialogImpl.inWindowOverlay).toBe(false)
            expect(dialogImpl.attachedToMainWindow).toBe(true)
            expect(dialogImpl.nativeWidget.activeKdeWidgetType).toEqual("QDialog")
            expect(dialogImpl.nativeWidget.qWidgetPtr).toBeNotNull()

            mainWindow.bringToFront()
            expect(dialogImpl.zOrderLayer > mainImpl.zOrderLayer).toBe(true)

            dialog.close()
            mainWindow.close()
            expect(dialog.isWindowShown).toBe(false)
            expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(false)
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testKdePerComponentNativeImplsRetainedWidgetsAndSkinBoundaries") {

        val factory = KdeNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)

            val buttonImpl = factory.createButton() as KdeButtonNativeImpl
            buttonImpl.setText("Save")
            buttonImpl.applyComponentStyle(
                ComponentStyle().apply {
                    backgroundColor = RgbaColor(255, 0, 0)
                    color = RgbaColor(0, 255, 0)
                    fontSize = CssLength(24f)
                }
            )
            expect(buttonImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(buttonImpl.isNativeDefaultButtonMode()).toBe(true)
            expect(buttonImpl.nativeWidget.activeKdeWidgetType).toEqual("QPushButton")
            expect(buttonImpl.nativeWidget.attributes.containsKey("backgroundColor")).toBe(false)
            expect(buttonImpl.nativeWidget.attributes.containsKey("textColor")).toBe(false)
            expect(buttonImpl.nativeWidget.attributes["useSystemControlAppearance"]).toEqual("true")

            buttonImpl.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
            expect(buttonImpl.isNativeDefaultButtonMode()).toBe(false)
            expect(buttonImpl.nativeWidget.activeKdeWidgetType).toEqual("QPushButton")
            expect(buttonImpl.nativeWidget.attributes["useSystemControlAppearance"]).toEqual("false")

            val textImpl = factory.createText() as KdeTextNativeImpl
            textImpl.setText("Hello KDE KF6")
            textImpl.applyComponentStyle(
                ComponentStyle().apply {
                    color = RgbaColor(0x11, 0x22, 0x33)
                    fontSize = CssLength(18f)
                    fontWeight = FontWeight.BOLD
                }
            )
            expect(textImpl.nativeWidget.activeKdeWidgetType).toEqual("QLabel")

            val badgeImpl = factory.createText("span", "badge") as KdeTextNativeImpl
            badgeImpl.setAttribute("role", "badge")
            badgeImpl.setText("99+")
            expect(badgeImpl.nativeWidget.activeKdeWidgetType).toEqual("KdeBadgeWidget")

            val markdownImpl = factory.createMarkdownView() as KdeMarkdownViewNativeImpl
            markdownImpl.setMarkdown("# Breeze Markdown")
            markdownImpl.applyComponentStyle(ComponentStyle().apply { color = RgbaColor(0x22, 0x44, 0x66) })
            expect(markdownImpl.nativeWidget.qWidgetPtr).toBeNotNull()

            val textInputImpl = factory.createTextInput() as KdeTextInputNativeImpl
            textInputImpl.setValue("alice")
            textInputImpl.setPlaceholder("User")
            textInputImpl.setLabel("Username")
            expect(textInputImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(textInputImpl.nativeWidget.activeKdeWidgetType).toEqual("QLineEdit")
            expect(textInputImpl.getLabel()).toEqual("Username")

            val dateImpl = factory.createTextInput() as KdeTextInputNativeImpl
            dateImpl.setAttribute("data-control-variant", "date")
            expect(dateImpl.nativeWidget.activeKdeWidgetType == "KDateComboBox" ||
                    dateImpl.nativeWidget.activeKdeWidgetType == "QDateEdit").toBe(true)

            val timeImpl = factory.createTextInput() as KdeTextInputNativeImpl
            timeImpl.setAttribute("data-control-variant", "time")
            expect(timeImpl.nativeWidget.activeKdeWidgetType == "KTimeComboBox" ||
                    timeImpl.nativeWidget.activeKdeWidgetType == "QTimeEdit").toBe(true)

            val colorImpl = factory.createTextInput() as KdeTextInputNativeImpl
            colorImpl.setAttribute("data-control-variant", "color")
            expect(colorImpl.nativeWidget.activeKdeWidgetType == "KColorButton" ||
                    colorImpl.nativeWidget.activeKdeWidgetType == "QPushButton_ColorPicker").toBe(true)

            val numberImpl = factory.createTextInput() as KdeTextInputNativeImpl
            numberImpl.setAttribute("data-control-variant", "number")
            expect(numberImpl.nativeWidget.activeKdeWidgetType).toEqual("QDoubleSpinBox")

            val checkboxImpl = factory.createCheckbox() as KdeCheckboxNativeImpl
            expect(checkboxImpl.acceptsAestheticSkinStyles()).toBe(false)
            checkboxImpl.setLabel("Agree")
            expect(checkboxImpl.nativeWidget.activeKdeWidgetType).toEqual("QCheckBox")

            val switchImpl = factory.createCheckbox(switchStyle = true) as KdeCheckboxNativeImpl
            expect(switchImpl.nativeWidget.activeKdeWidgetType).toEqual("KdeSwitchWidget")

            val radioImpl = factory.createCheckbox(switchStyle = false, radioStyle = true) as KdeCheckboxNativeImpl
            expect(radioImpl.nativeWidget.activeKdeWidgetType).toEqual("QRadioButton")

            val selectImpl = factory.createSelect() as KdeSelectNativeImpl
            expect(selectImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(selectImpl.nativeWidget.activeKdeWidgetType).toEqual("QComboBox")

            val dropdownImpl = factory.createDropdown() as KdeDropdownNativeImpl
            expect(dropdownImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(dropdownImpl.nativeWidget.activeKdeWidgetType.contains("ToolButton")).toBe(true)

            val sliderImpl = factory.createRangeSlider() as KdeRangeSliderNativeImpl
            expect(sliderImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(sliderImpl.nativeWidget.activeKdeWidgetType).toEqual("QSlider")

            val progressImpl = factory.createProgressBar() as KdeProgressBarNativeImpl
            expect(progressImpl.acceptsAestheticSkinStyles()).toBe(false)
            progressImpl.setProgress(0.6f)
            expect(progressImpl.nativeWidget.activeKdeWidgetType).toEqual("QProgressBar")

            val spinnerImpl = factory.createSpinner() as KdeSpinnerNativeImpl
            expect(spinnerImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(spinnerImpl.nativeWidget.activeKdeWidgetType).not.toEqual("QProgressIndicator")
            expect(spinnerImpl.nativeWidget.activeKdeWidgetType == "KBusyIndicatorWidget" ||
                    spinnerImpl.nativeWidget.activeKdeWidgetType == "QProgressBar_IndeterminateFallback").toBe(true)

            val containerImpl = factory.createContainer() as KdeContainerNativeImpl
            expect(containerImpl.acceptsAestheticSkinStyles()).toBe(false)

            val layeredImpl = factory.createContainer("gui-layered-container", "genericui:layered-container") as KdeContainerNativeImpl
            expect(layeredImpl.nativeWidget.activeKdeWidgetType).toEqual("QWidget_LayeredContainer")

            val tabContainerImpl = factory.createTabContainer() as KdeTabContainerNativeImpl
            expect(tabContainerImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(tabContainerImpl.supportsNativeFadeTransition).toBe(false)

            val tabImpl = factory.createTab() as KdeTabNativeImpl
            expect(tabImpl.acceptsAestheticSkinStyles()).toBe(false)

            val trayImpl = factory.createSystemTray() as KdeSystemTrayNativeImpl
            expect(trayImpl.isSupported).toBe(true)
            trayImpl.dispose()

            val tableImpl = factory.createTable() as KdeTableNativeImpl
            tableImpl.setHeaders(listOf("Col A", "Col B"))
            tableImpl.setRows(listOf(listOf("One", "Two")))
            expect(tableImpl.nativeWidget.activeKdeWidgetType).toEqual("QTableWidget")

            val lazyGridImpl = factory.createLazyGrid() as KdeLazyGridNativeImpl
            lazyGridImpl.setColumns(4)
            lazyGridImpl.setMinColumnWidthPx(180)
            expect(lazyGridImpl.getMinColumnWidthPx()).toEqual(180)
            expect(lazyGridImpl.resolveEffectiveColumns(760)).toEqual(4)
            expect(lazyGridImpl.resolveEffectiveColumns(400)).toEqual(2)
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testGenuineQPushButtonVsBootstrapButtonWidgetAndLiveModeSwap") {

        val factory = KdeNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)
            val btn = factory.createButton() as KdeButtonNativeImpl
            btn.setText("Execute")
            btn.setIcon("★")
            btn.setEnabled(false)
            btn.setBounds(Rect(12, 24, 140, 36))

            expect(btn.isNativeDefaultButtonMode()).toBe(true)
            expect(btn.nativeWidget.activeKdeWidgetType).toEqual("QPushButton")
            expect(btn.nativeWidget.attributes["useSystemControlAppearance"]).toEqual("true")
            val originalQWidgetPtr = btn.nativeWidget.qWidgetPtr
            expect(originalQWidgetPtr).toBeNotNull(); if (originalQWidgetPtr == null) throw AssertionError("Expected originalQWidgetPtr to be non-null")

            btn.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.SUCCESS })
            expect(btn.isNativeDefaultButtonMode()).toBe(false)
            expect(btn.nativeWidget.activeKdeWidgetType).toEqual("QPushButton")
            expect(btn.nativeWidget.attributes["useSystemControlAppearance"]).toEqual("false")
            expect(btn.getText()).toEqual("Execute")
            expect(btn.getIcon()).toEqual("★")
            expect(btn.isEnabled()).toBe(false)
            expect(btn.getBounds()).toEqual(Rect(12, 24, 140, 36))

            btn.applyComponentBootstrap(ComponentBootstrap().apply {
                type = null
                outline = true
            })
            expect(btn.nativeWidget.activeKdeWidgetType).toEqual("QPushButton")

            btn.applyComponentBootstrap(ComponentBootstrap().apply {
                type = null
                outline = false
            })
            expect(btn.isNativeDefaultButtonMode()).toBe(true)
            expect(btn.nativeWidget.activeKdeWidgetType).toEqual("QPushButton")
            expect(btn.getText()).toEqual("Execute")
            expect(btn.getIcon()).toEqual("★")
            expect(btn.isEnabled()).toBe(false)
            expect(btn.getBounds()).toEqual(Rect(12, 24, 140, 36))
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testAllTenBackdropFilterOperationsInKdeAndScreenshotCapture") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val width = 48
        val height = 48

        fun makePatternBuffer(): IntArray = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            if (x !in 6 until width - 6 || y !in 6 until height - 6) {
                0
            } else {
                val r = if (x < width / 2) 220 else 30
                val g = if (y < height / 2) 190 else 45
                val b = if ((x + y) % 2 == 0) 210 else 60
                (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val ops = listOf(
            "blur" to CssFilter(blur = CssLength.px(4f)),
            "brightness" to CssFilter(brightness = 1.45f),
            "contrast" to CssFilter(contrast = 1.6f),
            "grayscale" to CssFilter(grayscale = 1f),
            "hue-rotate" to CssFilter(hueRotate = CssLength.deg(120f)),
            "invert" to CssFilter(invert = 1f),
            "opacity" to CssFilter(opacity = 0.45f),
            "saturate" to CssFilter(saturate = 2.2f),
            "sepia" to CssFilter(sepia = 1f),
            "drop-shadow" to CssFilter(dropShadow = CssShadow.px(2f, 2f, 3f, color = RgbaColor(0, 0, 0, 180)))
        )

        val baseline = makePatternBuffer()
        for ((name, filter) in ops) {
            expect(LinuxBackdropFilterController.shared.hasActiveEffects(filter)).toBe(true)
            val words = makePatternBuffer()
            LinuxBackdropFilterController.shared.applyToPremulBgraBuffer(
                filter = filter,
                pixels = words,
                strideWords = width,
                bufferWidth = width,
                bufferHeight = height,
                regionX = 0,
                regionY = 0,
                regionWidth = width,
                regionHeight = height
            )
            expect(words.contentEquals(baseline)).toBe(false)
        }

    }


    it("testHeadlessWindowScreenshotCapturesStyledRetainedHierarchyInKde") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val factory = KdeNativeFactory()
        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            GenericUI.initialize(factory)

            val heroCard = StyledComponent().apply {
                style.apply {
                    width = CssLength.px(300f)
                    height = CssLength.px(70f)
                    backgroundColor = RgbaColor(24, 110, 220, 255)
                    borderRadius = com.nexustools.genericui.style.css.CssCornerRadii.px(12f)
                }
            }
            val glassOverlay = StyledContainer().apply {
                style.apply {
                    width = CssLength.px(280f)
                    height = CssLength.px(44f)
                    backgroundColor = RgbaColor(255, 255, 255, 96)
                    borderRadius = com.nexustools.genericui.style.css.CssCornerRadii.px(8f)
                    backdropFilter = CssFilter(blur = CssLength.px(4f), saturate = 1.25f)
                }
                addChild(Text("Frosted KDE Overlay"))
            }
            val nativeBtn = Button(text = "Native OK")
            val bootstrapBtn = Button(text = "Delete", type = BootstrapType.DANGER)

            val root = VStack().apply {
                addChild(heroCard)
                addChild(glassOverlay)
                addChild(nativeBtn)
                addChild(bootstrapBtn)
            }
            val window = Window(title = "KDE Headless Screenshot").apply {
                setWindowSize(Size(360, 260))
                setContent(root)
            }
            window.show(factory)

            val winImpl = KdeWindowNativeImpl.activeWindows.lastOrNull()
            expect(winImpl).toBeNotNull(); if (winImpl == null) throw AssertionError("Expected winImpl to be non-null")
            val shot = KdeNativeWindowHost.captureWindowScreenshot(winImpl, 360, 260)
            expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
            expect(shot.width).toEqual(360)
            expect(shot.height).toEqual(260)
            expect(shot.pixelFormat).toEqual(PixelFormat.RGBA_8888)

            val distinctRgbColors = HashSet<Int>()
            for (y in 0 until shot.height step 4) {
                for (x in 0 until shot.width step 4) {
                    val idx = (y * shot.width + x) * 4
                    val key = ((shot.bytes[idx].toInt() and 0xFF) shl 16) or
                        ((shot.bytes[idx + 1].toInt() and 0xFF) shl 8) or
                        (shot.bytes[idx + 2].toInt() and 0xFF)
                    distinctRgbColors.add(key)
                }
            }
            expect(distinctRgbColors.size > 4).toBe(true)
            window.close()
        } finally {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testKdeInteractiveWindowRetainedRenderUnderOffscreenOrDisplay") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevVisualTest = KdeNativeWindowHost.visualTestMode
        val prevFactory = GenericUI.activeFactory
        val factory = KdeNativeFactory()
        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = true
            KdeNativeWindowHost.visualTestMode = true
            GenericUI.initialize(factory)

            val labelField = TextField(value = "kde@example.org", label = "LabelField")
            val primaryBtn = Button(text = "Submit", type = BootstrapType.PRIMARY)
            val check = CheckBox(label = "Enable KF6", checked = true)

            val root = Container()
            root.addChild(Text("KDE Retained Widget Window Test"))
            root.addChild(labelField)
            root.addChild(primaryBtn)
            root.addChild(check)

            val window = Window(title = "KDE Qt6 Offscreen Test Window")
            window.setWindowSize(Size(640, 480))
            window.setContent(root)
            window.show(factory)

            KdeNativeWindowHost.pumpEvents(maxIterations = 6, sleepMsPerStep = 2)

            val windowImpl = KdeWindowNativeImpl.activeWindows.lastOrNull()
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            val session = KdeNativeWindowHost.sessionForWindow(windowImpl)
            expect(session).toBeNotNull(); if (session == null) throw AssertionError("Expected session to be non-null")
            expect(session.shown).toBe(true)
            val realizedField = findWidgetNativeImpl<KdeTextInputNativeImpl>(windowImpl.nativeWidget)
            expect(realizedField?.getLabel()).toEqual("LabelField")

            val shot = KdeNativeWindowHost.captureWindowScreenshot(windowImpl, 640, 480)
            expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
            expect(shot.width).toEqual(640)
            expect(shot.height).toEqual(480)

            window.close()
        } finally {
            KdeNativeWindowHost.visualTestMode = prevVisualTest
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }
}
