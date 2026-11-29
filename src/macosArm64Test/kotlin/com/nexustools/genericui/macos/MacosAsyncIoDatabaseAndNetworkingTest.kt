@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.apple.AppleDatabaseNativeImpl
import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.impl.MacosCheckboxNativeImpl
import com.nexustools.genericui.macos.impl.MacosDropdownNativeImpl
import com.nexustools.genericui.macos.impl.MacosLazyGridNativeImpl
import com.nexustools.genericui.macos.impl.MacosMarkdownViewNativeImpl
import com.nexustools.genericui.macos.impl.MacosProgressBarNativeImpl
import com.nexustools.genericui.macos.impl.MacosRangeSliderNativeImpl
import com.nexustools.genericui.macos.impl.MacosSelectNativeImpl
import com.nexustools.genericui.macos.impl.MacosSpinnerNativeImpl
import com.nexustools.genericui.macos.impl.MacosTabNativeImpl
import com.nexustools.genericui.macos.impl.MacosTableNativeImpl
import com.nexustools.genericui.macos.impl.MacosTextInputNativeImpl
import com.nexustools.genericui.macos.impl.MacosTextNativeImpl
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.util.CacheDirectory
import com.nexustools.genericui.util.ConfigDirectory
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.io.KNodeWritable
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSButton
import platform.AppKit.NSTextField
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextGetData
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.Foundation.NSMakeRect
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect
private fun captureRetainedViewRgbaBytes(view: NSView, width: Int, height: Int): ByteArray {
    NSApplication.sharedApplication
    val win = NSWindow(
        contentRect = NSMakeRect(0.0, 0.0, width.toDouble(), height.toDouble()),
        styleMask = NSWindowStyleMaskBorderless,
        backing = NSBackingStoreBuffered,
        defer = false
    )
    win.setReleasedWhenClosed(false)
    val host = NSView(frame = NSMakeRect(0.0, 0.0, width.toDouble(), height.toDouble()))
    view.setFrame(NSMakeRect(0.0, 0.0, width.toDouble(), height.toDouble()))
    host.addSubview(view)
    win.setContentView(host)
    host.layoutSubtreeIfNeeded()
    return try {
        val rect = NSMakeRect(0.0, 0.0, width.toDouble(), height.toDouble())
        val rep = (host.bitmapImageRepForCachingDisplayInRect(rect)).also { expect(it).toBeNotNull() }!!
        host.cacheDisplayInRect(rect, toBitmapImageRep = rep)
        val cg = (rep.CGImage).also { expect(it).toBeNotNull() }!!
        val cs = (CGColorSpaceCreateDeviceRGB()).also { expect(it).toBeNotNull() }!!
        val ctx = (CGBitmapContextCreate(
                data = null,
                width = width.convert(),
                height = height.convert(),
                bitsPerComponent = 8.convert(),
                bytesPerRow = (width * 4).convert(),
                space = cs,
                bitmapInfo = kCGBitmapByteOrder32Big or CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value
            )).also { expect(it).toBeNotNull() }!!
        CGColorSpaceRelease(cs)
        try {
            CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), cg)
            val ptr = (CGBitmapContextGetData(ctx)).also { expect(it).toBeNotNull() }!!.reinterpret<ByteVar>()
            val out = ByteArray(width * height * 4)
            out.usePinned { pinned ->
                platform.posix.memcpy(pinned.addressOf(0), ptr, out.size.toULong())
            }
            out
        } finally {
            CGContextRelease(ctx)
        }
    } finally {
        view.removeFromSuperview()
        win.close()
    }
}

@JestSuite
val macosAsyncIoDatabaseAndNetworkingSuite: JestSuiteNode = jestSuite("MacosAsyncIoDatabaseAndNetworkingTest") {

    it("testMacosStreamsDatabaseResourcesAndDirectories") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val tempRoot = "${NSTemporaryDirectory().trimEnd('/')}/macos_suite_${NSUUID().UUIDString}"
        val dbPath = "$tempRoot/macos_catalog.db"
        try {
            GenericUI.activeFactory = factory

            val configDir = ConfigDirectory(appName = "MacosTestSuiteApp", subdirectory = "ui", factory = factory)
            val cacheDir = CacheDirectory(appName = "MacosTestSuiteApp", subdirectory = "thumbnails", factory = factory)
            expect(configDir.write("layout.json", KNodeBuffer.from("{\"dock\":true}"))).toBe(true)
            expect(configDir.readTextAsync("layout.json")).toEqual("{\"dock\":true}")

            val rawResId = ResourceID(0x7f070114, ResourceType.RAW, "macos_plist", "raw/Info.plist")
            Resources.activeTable.registerRawText(rawResId, "<plist/>")
            val resStream = Resources.openStream(rawResId)
            expect(resStream).toBeNotNull(); if (resStream == null) throw AssertionError("Expected resStream to be non-null")
            expect(resStream is KNodeReadable).toBe(true)
            expect(resStream.readAll().await().toString(KNodeBufferEncoding.UTF8)).toEqual("<plist/>")
            resStream.close().await()

            val db = factory.createDatabase("MacosCatalog", dbPath, 1)
            expect(db is AppleDatabaseNativeImpl).toBe(true)
            val dbWritable: KNodeWritable = db.openWritable("blobs", "icon")
            dbWritable.write(byteArrayOf(7, 8, 9))
            dbWritable.end().await()
            val dbReadable: KNodeReadable? = db.openReadable("blobs", "icon")
            expect(dbReadable).toBeNotNull(); if (dbReadable == null) throw AssertionError("Expected dbReadable to be non-null")
            expect(dbReadable.readAll().await().toByteArray().toList()).toEqual(listOf<Byte>(7, 8, 9))
            dbReadable.close().await()
            db.dispose()

            configDir.clear()
            cacheDir.clear()
            configDir.dispose()
            cacheDir.dispose()
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testMacosAttachedNativeDialogWindowLifecycleAndZOrder") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)
            val mainWindow = Window(title = "macOS Main Window")
            mainWindow.setContent(Container())
            mainWindow.show(factory)
            val mainImpl = mainWindow.ensureNativeImpl() as MacosWindowNativeImpl

            val dialog = DialogWindow(title = "macOS Preferences", modal = true)
            dialog.setContent(Container())
            dialog.setWindowSize(Size(440, 300))
            dialog.open(mainWindow)

            expect(dialog.isWindowShown).toBe(true)
            expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(true)
            val dialogImpl = dialog.ensureNativeImpl() as MacosDialogWindowNativeImpl
            expect(dialogImpl.isSeparateNativeWindow).toBe(true)
            expect(dialogImpl.inWindowOverlay).toBe(false)
            expect(dialogImpl.attachedToMainWindow).toBe(true)
            expect(dialogImpl.nativeWidget.attributes["isSeparateNativeWindow"]).toEqual(true)
            expect(dialogImpl.nativeWidget.attributes["inWindowOverlay"]).toEqual(false)
            expect(dialogImpl.nativeWidget.attributes["attachedToMainWindow"]).toEqual(true)

            mainWindow.bringToFront()
            expect(dialogImpl.zOrderLayer > mainImpl.zOrderLayer).toBe(true)

            dialog.close()
            expect(dialog.isWindowShown).toBe(false)
            expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(false)
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testMacosPerComponentNativeImplsAndRetainedAppKitControls") {

        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)

            val buttonImpl = factory.createButton() as MacosButtonNativeImpl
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
            val nativeButtonView = (buttonImpl.nativeWidget.nsView).also { expect(it).toBeNotNull() }!!
            expect(nativeButtonView is NSButton).toBe(true)

            buttonImpl.setBounds(Rect(0, 0, 96, 28))
            val nativePixels = captureRetainedViewRgbaBytes(nativeButtonView, 96, 28)
            expect((3 until nativePixels.size step 4).any { (nativePixels[it].toInt() and 0xFF) > 0 }).toBe(true)

            buttonImpl.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
            expect(buttonImpl.isNativeDefaultButtonMode()).toBe(false)
            val semanticButtonView = (buttonImpl.nativeWidget.nsView).also { expect(it).toBeNotNull() }!! as NSButton
            expect(semanticButtonView.bezelColor).toBeNotNull()

            buttonImpl.setBounds(Rect(0, 0, 96, 28))
            val tintedPixels = captureRetainedViewRgbaBytes(semanticButtonView, 96, 28)
            expect((3 until tintedPixels.size step 4).any { (tintedPixels[it].toInt() and 0xFF) > 0 }).toBe(true)

            val textImpl = factory.createText() as MacosTextNativeImpl
            textImpl.setText("Hello macOS")
            textImpl.applyComponentStyle(
                ComponentStyle().apply {
                    color = RgbaColor(0x11, 0x22, 0x33)
                    fontSize = CssLength(18f)
                    fontWeight = FontWeight.BOLD
                }
            )
            expect(textImpl.nativeWidget.nsView is NSTextField).toBe(true)
            expect(textImpl.nativeWidget.attributes["textColor"]).toEqual(RgbaColor(0x11, 0x22, 0x33))
            expect(textImpl.getComponentStyle()?.fontSize?.resolvePx()).toEqual(18f)
            expect(textImpl.getComponentStyle()?.fontWeight).toEqual(FontWeight.BOLD)

            val markdownImpl = factory.createMarkdownView() as MacosMarkdownViewNativeImpl
            markdownImpl.setMarkdown("# Heading")
            markdownImpl.applyComponentStyle(ComponentStyle().apply { color = RgbaColor(0x22, 0x44, 0x66) })
            expect(markdownImpl.nativeWidget.attributes["textColor"]).toEqual(RgbaColor(0x22, 0x44, 0x66))

            val textInputImpl = factory.createTextInput() as MacosTextInputNativeImpl
            expect(textInputImpl.acceptsAestheticSkinStyles()).toBe(false)

            val checkboxImpl = factory.createCheckbox() as MacosCheckboxNativeImpl
            expect(checkboxImpl.acceptsAestheticSkinStyles()).toBe(false)

            val selectImpl = factory.createSelect() as MacosSelectNativeImpl
            expect(selectImpl.acceptsAestheticSkinStyles()).toBe(false)

            val dropdownImpl = factory.createDropdown() as MacosDropdownNativeImpl
            expect(dropdownImpl.acceptsAestheticSkinStyles()).toBe(false)

            val sliderImpl = factory.createRangeSlider() as MacosRangeSliderNativeImpl
            expect(sliderImpl.acceptsAestheticSkinStyles()).toBe(false)

            val progressImpl = factory.createProgressBar() as MacosProgressBarNativeImpl
            expect(progressImpl.acceptsAestheticSkinStyles()).toBe(false)

            val spinnerImpl = factory.createSpinner() as MacosSpinnerNativeImpl
            expect(spinnerImpl.acceptsAestheticSkinStyles()).toBe(false)

            val containerImpl = factory.createContainer() as MacosContainerNativeImpl
            expect(containerImpl.acceptsAestheticSkinStyles()).toBe(false)

            val tabContainerImpl = factory.createTabContainer() as MacosTabContainerNativeImpl
            expect(tabContainerImpl.acceptsAestheticSkinStyles()).toBe(false)

            val tabImpl = factory.createTab() as MacosTabNativeImpl
            expect(tabImpl.acceptsAestheticSkinStyles()).toBe(false)

            val tableImpl = factory.createTable() as MacosTableNativeImpl
            tableImpl.setColumnWeights(floatArrayOf(2f, 1f, 1f))
            expect(tableImpl.getColumnWeights()).toEqual(listOf(2f, 1f, 1f))

            val lazyGridImpl = factory.createLazyGrid() as MacosLazyGridNativeImpl
            lazyGridImpl.setColumns(4)
            lazyGridImpl.setMinColumnWidthPx(180)
            expect(lazyGridImpl.getMinColumnWidthPx()).toEqual(180)
            expect(lazyGridImpl.resolveEffectiveColumns(760)).toEqual(4)
            expect(lazyGridImpl.resolveEffectiveColumns(400)).toEqual(2)
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }
}
