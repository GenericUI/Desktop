@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.gtk.impl.GtkCheckboxNativeImpl
import com.nexustools.genericui.gtk.impl.GtkDropdownNativeImpl
import com.nexustools.genericui.gtk.impl.GtkLazyGridNativeImpl
import com.nexustools.genericui.gtk.impl.GtkMarkdownViewNativeImpl
import com.nexustools.genericui.gtk.impl.GtkProgressBarNativeImpl
import com.nexustools.genericui.gtk.impl.GtkRangeSliderNativeImpl
import com.nexustools.genericui.gtk.impl.GtkSelectNativeImpl
import com.nexustools.genericui.gtk.impl.GtkSpinnerNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTabNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTableNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTextInputNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTextNativeImpl
import com.nexustools.genericui.gtk.widget.GtkSurfacePaintSpec
import com.nexustools.genericui.gtk.widget.GtkSurfaceRenderHelper
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.linux.style.LinuxBackdropFilterController
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.linux.LinuxGlibGioBindings
import com.nexustools.genericui.linux.LinuxResourceResolverImpl
import com.nexustools.genericui.linux.LinuxSqliteDatabaseNativeImpl
import com.nexustools.genericui.linux.LinuxXdgCacheDirectoryImpl
import com.nexustools.genericui.linux.LinuxXdgConfigDirectoryImpl
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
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
import platform.posix.getenv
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
val gtkAsyncIoDatabaseAndNetworkingSuite: JestSuiteNode = jestSuite("GtkAsyncIoDatabaseAndNetworkingTest") {

    it("testGtkUserDirectoryAndResourceStream") {

        val factory = GtkNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.activeFactory = factory

            val configDirImpl = factory.createConfigDirectory("GtkTestSuiteApp_${getpid()}", "ui")
            val cacheDirImpl = factory.createCacheDirectory("GtkTestSuiteApp_${getpid()}", "thumbnails")
            expect(configDirImpl is LinuxXdgConfigDirectoryImpl).toBe(true)
            expect(cacheDirImpl is LinuxXdgCacheDirectoryImpl).toBe(true)

            val configDir = ConfigDirectory(
                appName = "GtkTestSuiteApp_${getpid()}",
                subdirectory = "ui",
                factory = factory
            )
            val cacheDir = CacheDirectory(
                appName = "GtkTestSuiteApp_${getpid()}",
                subdirectory = "thumbnails",
                factory = factory
            )
            expect(configDir.write("layout.json", KNodeBuffer.from("{\"dock\":true}"))).toBe(true)
            expect(configDir.readTextAsync("layout.json")).toEqual("{\"dock\":true}")

            val rawResId = ResourceID(0x7f070111, ResourceType.RAW, "gtk_css", "raw/gtk_style.css")
            Resources.activeTable.registerString(rawResId, "window { background: #1e1e2e; }")
            val resolver = factory.createResourceResolver()
            expect(resolver is LinuxResourceResolverImpl).toBe(true)
            val resStream = Resources.openStream(rawResId)
            expect(resStream).toBeNotNull(); if (resStream == null) throw AssertionError("Expected resStream to be non-null")
            expect(resStream is KNodeReadable).toBe(true)
            expect(resStream.readAll().await().toString(KNodeBufferEncoding.UTF8)).toEqual("window { background: #1e1e2e; }")
            resStream.close().await()

            configDir.clear()
            cacheDir.clear()
            configDir.dispose()
            cacheDir.dispose()
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testGtkDatabaseSqliteTransactionsAndStreams") {

        val factory = GtkNativeFactory()
        val dbPath = "/tmp/genericui_gtk_sqlite_${getpid()}.db"
        platform.posix.unlink(dbPath)

        val db = factory.createDatabase("GtkCatalog", dbPath, 2)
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
                DatabaseRecord("w1").withString("name", "GtkHeaderBar").withLong("priority", 10L)
            )).toBe(true)
        expect(db.putRecord(
                "widgets",
                DatabaseRecord("w2").withString("name", "GtkDrawingArea").withLong("priority", 20L)
            )).toBe(true)

        val query = DatabaseQuery.from("widgets")
            .where(DatabaseFilter.gte("priority", 10L))
            .orderBy("priority", DatabaseSortDirection.DESCENDING)
        val rows = db.query(query)
        expect(rows.size).toEqual(2)
        expect(rows.first().key).toEqual("w2")
        expect(rows.first().getString("name")).toEqual("GtkDrawingArea")

        val writable: KNodeWritable = db.openWritable("blobs", "icon")
        writable.write(byteArrayOf(9, 8, 7))
        writable.end().await()

        val readable: KNodeReadable? = db.openReadable("blobs", "icon")
        expect(readable).toBeNotNull(); if (readable == null) throw AssertionError("Expected readable to be non-null")
        expect(readable.readAll().await().toByteArray().toList()).toEqual(listOf<Byte>(9, 8, 7))
        readable.close().await()
        db.dispose()

        // Reopen the SQLite database file from disk to verify real libsqlite3.so.0 persistence.
        val reopened = factory.createDatabase("GtkCatalog", dbPath, 2)
        val persisted = reopened.getRecord("widgets", "w1")
        expect(persisted).toBeNotNull(); if (persisted == null) throw AssertionError("Expected persisted to be non-null")
        expect(persisted.getString("name")).toEqual("GtkHeaderBar")
        reopened.dispose()

        platform.posix.unlink(dbPath)
        platform.posix.unlink("$dbPath-wal")
        platform.posix.unlink("$dbPath-shm")

    }


    it("testGtkAttachedNativeDialogWindowLifecycleAndZOrder") {

        val factory = GtkNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)
            val mainWindow = Window(title = "GTK Main Window")
            mainWindow.setContent(Container())
            mainWindow.show(factory)
            val mainImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(mainImpl).toBeNotNull(); if (mainImpl == null) throw AssertionError("Expected mainImpl to be non-null")

            val dialog = DialogWindow(title = "GTK Preferences", modal = true)
            dialog.setContent(Container())
            dialog.setWindowSize(Size(440, 300))
            dialog.open(mainWindow)

            expect(dialog.isWindowShown).toBe(true)
            expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(true)
            val dialogImpl = DesktopDialogWindowNativeImpl.activeDialogs.lastOrNull() as? GtkDialogWindowNativeImpl
            expect(dialogImpl).toBeNotNull(); if (dialogImpl == null) throw AssertionError("Expected dialogImpl to be non-null")
            expect(dialogImpl.isSeparateNativeWindow).toBe(true)
            expect(dialogImpl.inWindowOverlay).toBe(false)
            expect(dialogImpl.attachedToMainWindow).toBe(true)
            expect(dialogImpl.nativeWidget.attributes["isSeparateNativeWindow"]).toEqual(true)
            expect(dialogImpl.nativeWidget.attributes["inWindowOverlay"]).toEqual(false)
            expect(dialogImpl.nativeWidget.attributes["attachedToMainWindow"]).toEqual(true)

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


    it("testGtkPerComponentNativeImplsRetainedWidgetsAndSkinBoundaries") {

        val factory = GtkNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)

            val buttonImpl = factory.createButton() as GtkButtonNativeImpl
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
            expect(buttonImpl.nativeWidget.activeGtkClassName).toEqual("GtkButton")
            expect(buttonImpl.nativeWidget.attributes.containsKey("backgroundColor")).toBe(false)
            expect(buttonImpl.nativeWidget.attributes.containsKey("textColor")).toBe(false)
            expect(buttonImpl.nativeWidget.attributes["useSystemControlAppearance"]).toEqual("true")

            buttonImpl.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
            expect(buttonImpl.isNativeDefaultButtonMode()).toBe(false)
            expect(buttonImpl.nativeWidget.activeGtkClassName).toEqual("GtkButton")
            expect(buttonImpl.nativeWidget.attributes["useSystemControlAppearance"]).toEqual("false")
            val primaryPtr = (buttonImpl.nativeWidget.ensureLiveWidgetPtr()).also { expect(it).toBeNotNull() }!!
            expect(Gtk4DynamicBindings.gtkWidgetHasCssClass(primaryPtr, "gui-btn-primary")).toBe(true)
            expect(Gtk4DynamicBindings.gtkWidgetHasCssClass(primaryPtr, "suggested-action")).toBe(true)

            val textImpl = factory.createText() as GtkTextNativeImpl
            textImpl.setText("Hello GTK4")
            textImpl.applyComponentStyle(
                ComponentStyle().apply {
                    color = RgbaColor(0x11, 0x22, 0x33)
                    fontSize = CssLength(18f)
                    fontWeight = FontWeight.BOLD
                }
            )
            expect(textImpl.nativeWidget.activeGtkClassName).toEqual("GtkLabel")
            expect(textImpl.nativeWidget.attributes["textColor"]).toEqual(RgbaColor(0x11, 0x22, 0x33))
            expect(textImpl.nativeWidget.attributes["fontSizePx"]).toEqual(18f)
            expect(textImpl.nativeWidget.attributes["fontWeight"]).toEqual("BOLD")

            val markdownImpl = factory.createMarkdownView() as GtkMarkdownViewNativeImpl
            markdownImpl.setMarkdown("# Heading")
            markdownImpl.applyComponentStyle(ComponentStyle().apply { color = RgbaColor(0x22, 0x44, 0x66) })
            expect(markdownImpl.nativeWidget.attributes["textColor"]).toEqual(RgbaColor(0x22, 0x44, 0x66))

            val textInputImpl = factory.createTextInput() as GtkTextInputNativeImpl
            textInputImpl.setValue("alice")
            textInputImpl.setPlaceholder("User")
            textInputImpl.setLabel("Username")
            expect(textInputImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(textInputImpl.nativeWidget.activeGtkClassName).toEqual("GtkEntry")
            expect(textInputImpl.getLabel()).toEqual("Username")

            val checkboxImpl = factory.createCheckbox() as GtkCheckboxNativeImpl
            expect(checkboxImpl.acceptsAestheticSkinStyles()).toBe(false)
            checkboxImpl.setLabel("Agree")
            checkboxImpl.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
            expect(checkboxImpl.nativeWidget.activeGtkClassName).toEqual("GtkCheckButton")
            expect(checkboxImpl.nativeWidget.attributes["bootstrapTintColor"]).toEqual(null)

            val selectImpl = factory.createSelect() as GtkSelectNativeImpl
            expect(selectImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(selectImpl.nativeWidget.activeGtkClassName).toEqual("GtkDropDown")

            val dropdownImpl = factory.createDropdown() as GtkDropdownNativeImpl
            expect(dropdownImpl.acceptsAestheticSkinStyles()).toBe(false)
            expect(dropdownImpl.nativeWidget.activeGtkClassName).toEqual("GtkMenuButton")

            val sliderImpl = factory.createRangeSlider() as GtkRangeSliderNativeImpl
            expect(sliderImpl.acceptsAestheticSkinStyles()).toBe(false)

            val progressImpl = factory.createProgressBar() as GtkProgressBarNativeImpl
            expect(progressImpl.acceptsAestheticSkinStyles()).toBe(false)
            progressImpl.setProgress(0.6f)
            progressImpl.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
            expect(progressImpl.nativeWidget.attributes["bootstrapTintColor"]).toEqual(null)

            val spinnerImpl = factory.createSpinner() as GtkSpinnerNativeImpl
            expect(spinnerImpl.acceptsAestheticSkinStyles()).toBe(false)

            val containerImpl = factory.createContainer() as GtkContainerNativeImpl
            expect(containerImpl.acceptsAestheticSkinStyles()).toBe(false)

            val layeredImpl = factory.createContainer("gui-layered-container", "genericui:layered-container") as GtkContainerNativeImpl
            expect(layeredImpl.nativeWidget.activeGtkClassName).toEqual("GtkOverlay")

            val tabContainerImpl = factory.createTabContainer() as GtkTabContainerNativeImpl
            expect(tabContainerImpl.acceptsAestheticSkinStyles()).toBe(false)

            val tabImpl = factory.createTab() as GtkTabNativeImpl
            expect(tabImpl.acceptsAestheticSkinStyles()).toBe(false)

            val tableImpl = factory.createTable() as GtkTableNativeImpl
            tableImpl.setColumnWeights(floatArrayOf(2f, 1f, 1f))
            expect(tableImpl.getColumnWeights()).toEqual(listOf(2f, 1f, 1f))

            val lazyGridImpl = factory.createLazyGrid() as GtkLazyGridNativeImpl
            lazyGridImpl.setColumns(4)
            lazyGridImpl.setMinColumnWidthPx(180)
            expect(lazyGridImpl.getMinColumnWidthPx()).toEqual(180)
            expect(lazyGridImpl.resolveEffectiveColumns(760)).toEqual(4)
            expect(lazyGridImpl.resolveEffectiveColumns(400)).toEqual(2)
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testGenuineGtkButtonVsBootstrapButtonWidgetAndLiveModeSwap") {

        val factory = GtkNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)
            val btn = factory.createButton() as GtkButtonNativeImpl
            btn.setText("Execute")
            btn.setIcon("★")
            btn.setEnabled(false)
            btn.setBounds(Rect(12, 24, 140, 36))

            // Plain un-tinted button defaults cleanly to genuine GtkButton
            expect(btn.isNativeDefaultButtonMode()).toBe(true)
            expect(btn.nativeWidget.activeGtkClassName).toEqual("GtkButton")
            expect(btn.nativeWidget.attributes["useSystemControlAppearance"]).toEqual("true")

            // Bootstrap type styles genuine GtkButton natively via Libadwaita/GTK CSS classes
            btn.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.SUCCESS })
            expect(btn.isNativeDefaultButtonMode()).toBe(false)
            expect(btn.nativeWidget.activeGtkClassName).toEqual("GtkButton")
            expect(btn.nativeWidget.attributes["useSystemControlAppearance"]).toEqual("false")
            expect(btn.getText()).toEqual("Execute")
            expect(btn.getIcon()).toEqual("★")
            expect(btn.isEnabled()).toBe(false)
            expect(btn.getBounds()).toEqual(Rect(12, 24, 140, 36))

            // Outline mode also keeps genuine GtkButton with gui-btn-outline CSS class
            btn.applyComponentBootstrap(ComponentBootstrap().apply {
                type = null
                outline = true
            })
            expect(btn.nativeWidget.activeGtkClassName).toEqual("GtkButton")

            // Reverting back to default clears semantic styling on genuine GtkButton
            btn.applyComponentBootstrap(ComponentBootstrap().apply {
                type = null
                outline = false
            })
            expect(btn.isNativeDefaultButtonMode()).toBe(true)
            expect(btn.nativeWidget.activeGtkClassName).toEqual("GtkButton")
            expect(btn.getText()).toEqual("Execute")
            expect(btn.getIcon()).toEqual("★")
            expect(btn.isEnabled()).toBe(false)
            expect(btn.getBounds()).toEqual(Rect(12, 24, 140, 36))
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testAllTenBackdropFilterOperationsInGtkSurfaceRenderHelper") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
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

        val combinedFilter = CssFilter(
            blur = CssLength.px(3f),
            brightness = 1.15f,
            contrast = 1.2f,
            grayscale = 0.2f,
            hueRotate = CssLength.deg(45f),
            invert = 0.1f,
            opacity = 0.85f,
            saturate = 1.3f,
            sepia = 0.15f,
            dropShadow = CssShadow.px(1f, 2f, 3f, color = RgbaColor(10, 20, 30, 160))
        )
        val surface = Gtk4DynamicBindings.cairoImageSurfaceCreate(width, height)
        expect(surface).toBeNotNull(); if (surface == null) throw AssertionError("Expected surface to be non-null")
        val cr = Gtk4DynamicBindings.cairoCreate(surface)
        expect(cr).toBeNotNull(); if (cr == null) throw AssertionError("Expected cr to be non-null")
        try {
            GtkSurfaceRenderHelper.paintSurface(
                cr = cr,
                width = width,
                height = height,
                spec = GtkSurfacePaintSpec(
                    backgroundColor = RgbaColor(255, 255, 255, 70),
                    fallbackRadiusPx = 10f,
                    backdropFilter = combinedFilter
                ),
                behindBgraCapture = { _, _, _, _ ->
                    GtkSurfaceRenderHelper.PaddedBgraCapture(
                        pixels = makePatternBuffer(),
                        bufferWidth = width,
                        bufferHeight = height,
                        regionX = 0,
                        regionY = 0
                    )
                }
            )
            Gtk4DynamicBindings.cairoDestroy(cr)
            val resultWords = GtkSurfaceRenderHelper.cairoSurfaceToPremulBgraWords(surface, width, height)
            expect(resultWords.any { ((it ushr 24) and 0xFF) > 0 }).toBe(true)
            expect(resultWords.contentEquals(baseline)).toBe(false)
        } finally {
            Gtk4DynamicBindings.cairoSurfaceDestroy(surface)
        }

    }


    it("testHeadlessWindowScreenshotCapturesStyledRetainedHierarchy") {

        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)
        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val factory = GtkNativeFactory()
        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = false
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
                addChild(Text("Frosted Overlay"))
            }
            val nativeBtn = Button(text = "Native OK")
            val bootstrapBtn = Button(text = "Delete", type = BootstrapType.DANGER)

            val root = VStack().apply {
                addChild(heroCard)
                addChild(glassOverlay)
                addChild(nativeBtn)
                addChild(bootstrapBtn)
            }
            val window = Window(title = "Headless Screenshot").apply {
                setWindowSize(Size(360, 260))
                setContent(root)
            }
            window.show(factory)

            val winImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(winImpl).toBeNotNull(); if (winImpl == null) throw AssertionError("Expected winImpl to be non-null")
            val shot = GtkNativeWindowHost.captureWindowScreenshot(winImpl, 360, 260)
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
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testGtkInteractiveWindowRetainedRenderUnderDisplayOrOffscreen") {

        expect(LinuxGlibGioBindings.ensureLoaded()).toBe(true)
        expect(Gtk4DynamicBindings.ensureLibrariesLoaded()).toBe(true)

        val hasDisplay = getenv("DISPLAY")?.toKString()?.isNotBlank() == true ||
            getenv("WAYLAND_DISPLAY")?.toKString()?.isNotBlank() == true
        if (!hasDisplay) {
            return@it
        }

        val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
        val prevVisualTest = GtkNativeWindowHost.visualTestMode
        val prevFactory = GenericUI.activeFactory
        val factory = GtkNativeFactory()
        try {
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = true
            GtkNativeWindowHost.visualTestMode = true
            GenericUI.initialize(factory)

            val labelField = TextField(value = "gtk4@example.org", label = "LabelField")
            val primaryBtn = Button(text = "Submit", type = BootstrapType.PRIMARY)
            val check = CheckBox(label = "Enable GTK4", checked = true)

            val root = Container()
            root.addChild(Text("GTK4 Retained Widget Window Test"))
            root.addChild(labelField)
            root.addChild(primaryBtn)
            root.addChild(check)

            val window = Window(title = "GTK4 Xvfb Test Window")
            window.setWindowSize(Size(640, 480))
            window.setContent(root)
            window.show(factory)

            GtkNativeWindowHost.runEventLoop()

            val windowImpl = GtkWindowNativeImpl.activeWindows.lastOrNull()
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            val session = GtkNativeWindowHost.sessionForWindow(windowImpl)
            expect(session).toBeNotNull(); if (session == null) throw AssertionError("Expected session to be non-null")
            expect(session.rootVBox).toBeNotNull()
            expect(session.contentLayoutBox).toBeNotNull()
            expect(session.paintedFrameCount >= 1).toBe(true)
            expect(session.lastPaintedWidth > 0).toBe(true)
            expect(session.lastPaintedHeight > 0).toBe(true)
            val realizedField = findWidgetNativeImpl<GtkTextInputNativeImpl>(windowImpl.nativeWidget)
            expect(realizedField?.getLabel()).toEqual("LabelField")

            val shot = GtkNativeWindowHost.captureWindowScreenshot(windowImpl, 640, 480)
            expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
            expect(shot.width).toEqual(640)
            expect(shot.height).toEqual(480)

            window.close()
        } finally {
            GtkNativeWindowHost.terminateEventLoop()
            GtkNativeWindowHost.visualTestMode = prevVisualTest
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }
}
