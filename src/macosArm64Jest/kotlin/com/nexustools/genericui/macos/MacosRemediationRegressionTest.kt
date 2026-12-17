@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.image.DesktopLibJpegImageCodecImpl
import com.nexustools.genericui.desktop.system.DesktopConfigDirectoryHelper
import com.nexustools.genericui.desktop.system.DesktopUserDirectoryNativeImpl
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.codec.LibJpegCodec
import com.nexustools.genericui.macos.impl.MacosTextInputNativeImpl
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.system.WakeLockKind
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CancellationException
import platform.AppKit.NSBackingStoreBuffered
import platform.AppKit.NSVisualEffectBlendingMode
import platform.AppKit.NSVisualEffectMaterialHUDWindow
import platform.AppKit.NSVisualEffectView
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowStyleMaskClosable
import platform.AppKit.NSWindowStyleMaskFullSizeContentView
import platform.AppKit.NSWindowStyleMaskMiniaturizable
import platform.AppKit.NSWindowStyleMaskResizable
import platform.AppKit.NSWindowStyleMaskTitled
import platform.AppKit.NSWindowTitleHidden
import platform.AppKit.NSWindowTitleVisible
import platform.Foundation.NSFileManager
import platform.Foundation.NSMakeRect
import platform.Foundation.NSThread
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync

private inline fun runOnMainSyncForRemediation(crossinline block: () -> Unit) {
    if (NSThread.isMainThread) {
        block()
        return
    }
    var failure: Throwable? = null
    dispatch_sync(dispatch_get_main_queue()) {
        try {
            block()
        } catch (t: Throwable) {
            failure = t
        }
    }
    failure?.let { throw it }
}

@JestSuite
val macosRemediationRegressionSuite: JestSuiteNode = jestSuite("MacosRemediationRegressionTest") {

    it("testConfigDirectoryHelperNativeMkdirAndNoDevTreeProbing") {
        val tempRoot = "${NSTemporaryDirectory().trimEnd('/')}/gui_cfg_${NSUUID().UUIDString}"
        val nestedDir = "$tempRoot/a/b/c"
        val fileBlocker = "$tempRoot/regular_file"
        try {
            expect(DesktopConfigDirectoryHelper.ensureDirectoryExists(nestedDir)).toBe(true)
            expect(DesktopConfigDirectoryHelper.writeBytesToFile(fileBlocker, byteArrayOf(1, 2, 3))).toBe(true)
            expect(DesktopConfigDirectoryHelper.ensureDirectoryExists("$fileBlocker/child")).toBe(false)

            // Absolute and file:// URIs resolve real files; dev-tree src/commonMain/resources probing is removed.
            expect(DesktopConfigDirectoryHelper.resolveLocalAssetFilePath(fileBlocker)).toEqual(fileBlocker)
            expect(DesktopConfigDirectoryHelper.resolveLocalAssetFilePath("file://$fileBlocker")).toEqual(fileBlocker)
            expect(DesktopConfigDirectoryHelper.resolveLocalAssetFilePath("com/nexustools/genericui/nonexistent_dev_asset.png")).toBeNull()
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tempRoot, error = null)
        }
    }

    it("testUserDirectoryFailsHonestlyOnUnwritablePathWithoutVolatileMemoryFallback") {
        val tempRoot = "${NSTemporaryDirectory().trimEnd('/')}/gui_udir_${NSUUID().UUIDString}"
        val fileBlocker = "$tempRoot/blocker"
        val blockedBase = "$fileBlocker/sub"
        val validBase = "$tempRoot/valid_store"
        try {
            expect(DesktopConfigDirectoryHelper.ensureDirectoryExists(tempRoot)).toBe(true)
            expect(DesktopConfigDirectoryHelper.writeBytesToFile(fileBlocker, byteArrayOf(9))).toBe(true)

            val unwritable = DesktopUserDirectoryNativeImpl(
                appName = "BlockedApp",
                subdirectory = "prefs",
                baseDirectoryPath = blockedBase,
                fileSeparator = '/'
            )
            try {
                expect(unwritable.ensureDirectoryExists()).toBe(false)
                expect(unwritable.writeBytes("token.dat", byteArrayOf(42, 43))).toBe(false)
                expect(unwritable.exists("token.dat")).toBe(false)
                expect(unwritable.readBytes("token.dat")).toBeNull()
                expect(unwritable.listFiles().isEmpty()).toBe(true)
            } finally {
                unwritable.dispose()
            }

            val writable = DesktopUserDirectoryNativeImpl(
                appName = "ValidApp",
                subdirectory = "prefs",
                baseDirectoryPath = validBase,
                fileSeparator = '/'
            )
            try {
                val payload = byteArrayOf(7, 8, 9, 10)
                expect(writable.writeBytes("cfg.bin", payload)).toBe(true)
                expect(writable.exists("cfg.bin")).toBe(true)
                expect(writable.fileSize("cfg.bin")).toEqual(4L)
                expect(writable.readBytes("cfg.bin")).toEqual(payload)
                expect(writable.rename("cfg.bin", "cfg_renamed.bin")).toBe(true)
                expect(writable.exists("cfg.bin")).toBe(false)
                expect(writable.exists("cfg_renamed.bin")).toBe(true)
                expect(writable.listFiles()).toEqual(listOf("cfg_renamed.bin"))
                expect(writable.delete("cfg_renamed.bin")).toBe(true)
                expect(writable.exists("cfg_renamed.bin")).toBe(false)
            } finally {
                writable.dispose()
                expect(writable.isDisposed).toBe(true)
                expect(writable.writeBytes("after.bin", byteArrayOf(1))).toBe(false)
                expect(writable.readBytes("after.bin")).toBeNull()
            }
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tempRoot, error = null)
        }
    }

    it("testDesktopLibJpegCodecSvgMetadataParsingAndDisposeCleansHooks") {
        val prevActiveCodec = ImageLoader.activeNativeCodec
        val prevDecodeHook = LibJpegCodec.nativeLibJpegDecodeHook
        val prevEncodeHook = LibJpegCodec.nativeLibJpegEncodeHook
        LibJpegCodec.nativeLibJpegDecodeHook = null
        LibJpegCodec.nativeLibJpegEncodeHook = null

        val codec = DesktopLibJpegImageCodecImpl("TestDesktopCodec")
        try {
            expect(LibJpegCodec.nativeLibJpegDecodeHook != null).toBe(true)
            expect(LibJpegCodec.nativeLibJpegEncodeHook != null).toBe(true)

            val sizedSvg = """<svg width="320" height="180" viewBox="0 0 320 180"><rect width="320" height="180"/></svg>"""
            val sizedMeta = codec.probeMetadata(ImageSource.fromBytes(sizedSvg.encodeToByteArray()))
            expect(sizedMeta).toBeNotNull()
            expect(sizedMeta!!.width).toEqual(320)
            expect(sizedMeta.height).toEqual(180)
            expect(sizedMeta.format).toEqual(ImageFormat.SVG)

            val vbSvg = """<svg viewBox="0 0 64 40"></svg>"""
            val vbMeta = codec.probeMetadata(ImageSource.fromBytes(vbSvg.encodeToByteArray()))
            expect(vbMeta).toBeNotNull()
            expect(vbMeta!!.width).toEqual(64)
            expect(vbMeta.height).toEqual(40)

            val dimensionlessSvg = """<svg><rect/></svg>"""
            expect(codec.probeMetadata(ImageSource.fromBytes(dimensionlessSvg.encodeToByteArray()))).toBeNull()

            codec.dispose()
            expect(codec.isDisposed).toBe(true)
            expect(LibJpegCodec.nativeLibJpegDecodeHook).toBeNull()
            expect(LibJpegCodec.nativeLibJpegEncodeHook).toBeNull()
            expect(codec.probeMetadata(ImageSource.fromBytes(sizedSvg.encodeToByteArray()))).toBeNull()
            expect(codec.decode(ImageSource.fromBytes(sizedSvg.encodeToByteArray()), ImageDecodeOptions())).toBeNull()
            expect(codec.encode(ImageBuffer(2, 2), ImageEncodeOptions())).toBeNull()
        } finally {
            if (!codec.isDisposed) codec.dispose()
            LibJpegCodec.nativeLibJpegDecodeHook = prevDecodeHook
            LibJpegCodec.nativeLibJpegEncodeHook = prevEncodeHook
            ImageLoader.activeNativeCodec = prevActiveCodec
        }
    }

    it("testMacosHostWindowPublicCaptureKeyAppearanceAndChrome") {
        runOnMainSyncForRemediation {
            val win = MacosHostWindow(
                contentRect = NSMakeRect(0.0, 0.0, 400.0, 240.0),
                styleMask = UNDECORATED_WINDOWED_STYLE_MASK,
                backing = NSBackingStoreBuffered,
                defer = false,
                isToolModal = false,
                isUndecoratedHostWindow = true
            ).apply {
                setReleasedWhenClosed(false)
            }
            try {
                expect(win.forceActiveKeyAppearanceForCapture).toBe(false)
                win.forceActiveKeyAppearanceForCapture = true
                expect(win.isKeyWindow()).toBe(true)
                expect(win.isMainWindow()).toBe(true)
                win.forceActiveKeyAppearanceForCapture = false

                win.syncSquareWindowCorners(enabled = true, forceRefresh = true)
                expect(win.usesSquareWindowCorners).toBe(true)
                expect((win.styleMask and NSWindowStyleMaskTitled) == 0UL).toBe(true)

                win.applyFullscreenMenuBarHoverChrome(title = "Public Chrome", showWindowIcon = true)
                expect(win.titleVisibility).toEqual(NSWindowTitleVisible)
                expect(win.titlebarAppearsTransparent).toBe(false)
                win.standardWindowButton(NSWindowCloseButton)?.let { closeBtn ->
                    expect(closeBtn.isHidden()).toBe(false)
                }

                win.applyUndecoratedChromeAttributes()
                win.hideStandardWindowButtons()
                expect(win.titleVisibility).toEqual(NSWindowTitleHidden)
                expect(win.titlebarAppearsTransparent).toBe(true)
                win.standardWindowButton(NSWindowCloseButton)?.let { closeBtn ->
                    expect(closeBtn.isHidden()).toBe(true)
                }
            } finally {
                win.close()
            }
        }
    }

    it("testMacosGpuBackdropViewUsesPublicVisualEffectAndCoreImageFilters") {
        runOnMainSyncForRemediation {
            val backdrop = MacosGpuBackdropView(NSMakeRect(0.0, 0.0, 200.0, 60.0))
            expect(backdrop is NSVisualEffectView).toBe(true)
            expect(backdrop.blendingMode).toEqual(NSVisualEffectBlendingMode.NSVisualEffectBlendingModeWithinWindow)
            expect(backdrop.material).toEqual(NSVisualEffectMaterialHUDWindow)
            expect(backdrop.layerUsesCoreImageFilters).toBe(true)

            backdrop.updateFilterAndGeometry(
                filter = CssFilter(blur = CssLength.px(12f), saturate = 1.5f),
                cornerRadii = null,
                fallbackRadius = 8f,
                boundsW = 200.0,
                boundsH = 60.0,
                scale = 2.0
            )
            expect(backdrop.layer?.description?.contains("CABackdropLayer") == true).toBe(false)
            expect(backdrop.backgroundFilters.isNotEmpty()).toBe(true)
        }
    }

    it("testMacosTextInputLazyObjCDelegatesOnlyAllocateActiveVariant") {
        runOnMainSyncForRemediation {
            val single = MacosTextInputNativeImpl(MacosViewHandle("NSTextField"), multiline = false)
            try {
                expect(single.isFieldDelegateInitializedForTest()).toBe(true)
                expect(single.isTextViewDelegateInitializedForTest()).toBe(false)
                expect(single.initializedDelegateCountForTest()).toEqual(2)
            } finally {
                single.dispose()
                expect(single.isTextViewDelegateInitializedForTest()).toBe(false)
                expect(single.initializedDelegateCountForTest()).toEqual(2)
            }

            val multi = MacosTextInputNativeImpl(MacosViewHandle("NSScrollView"), multiline = true)
            try {
                expect(multi.isTextViewDelegateInitializedForTest()).toBe(true)
                expect(multi.isFieldDelegateInitializedForTest()).toBe(false)
                expect(multi.initializedDelegateCountForTest()).toEqual(1)
            } finally {
                multi.dispose()
                expect(multi.isFieldDelegateInitializedForTest()).toBe(false)
                expect(multi.initializedDelegateCountForTest()).toEqual(1)
            }
        }
    }

    it("testMacosCursorTranslator64BitCacheKeyDistinguishesEqualLengthDiffContent") {
        MacosCursorTranslator.clearCache()
        val redSvg = """<svg xmlns="http://www.w3.org/2000/svg" width="16" height="16"><rect width="16" height="16" fill="red"/></svg>"""
        val tanSvg = """<svg xmlns="http://www.w3.org/2000/svg" width="16" height="16"><rect width="16" height="16" fill="tan"/></svg>"""
        expect(redSvg.length).toEqual(tanSvg.length)

        val cursorRed = CssCustomCursor(svgMarkup = redSvg, widthPx = 16, heightPx = 16, hotspotX = 2, hotspotY = 3)
        val cursorTan = CssCustomCursor(svgMarkup = tanSvg, widthPx = 16, heightPx = 16, hotspotX = 2, hotspotY = 3)

        val keyRed = MacosCursorTranslator.buildCacheKey(cursorRed)
        val keyTan = MacosCursorTranslator.buildCacheKey(cursorTan)
        expect(keyRed == keyTan).toBe(false)

        val nsRed = MacosCursorTranslator.toNsCursor(cursorRed)
        val nsTan = MacosCursorTranslator.toNsCursor(cursorTan)
        expect(nsRed).toBeNotNull()
        expect(nsTan).toBeNotNull()
        expect(MacosCursorTranslator.isSameCursor(nsRed, nsTan)).toBe(false)
        MacosCursorTranslator.clearCache()
    }

    it("testMacosNativeWindowHostBoundedFrameMetricsRingBuffer", timeoutMs = 15_000L) {
        val factory = MacosNativeFactory()
        val prevFactory = GenericUI.activeFactory
        val prevApp = Application.current
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val prevVisual = MacosNativeWindowHost.visualTestMode
        Application.current = null
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        GenericUI.initialize(factory)
        try {
            runOnMainSyncForRemediation {
                val win = Window(title = "Bounded Metrics", initialSize = Size(160, 120)).apply {
                    setContent(Container())
                }
                win.show(factory)
                MacosNativeWindowHost.resetFrameMetrics()
                expect(MacosNativeWindowHost.getFrameMetricsSnapshot().sampleCount).toEqual(0)

                try {
                    repeat(270) {
                        MacosNativeWindowHost.invalidateAllWindows(stageOnly = false)
                        MacosNativeWindowHost.forceSynchronousPaint(stageOnly = false)
                    }
                    val snap = MacosNativeWindowHost.getFrameMetricsSnapshot()
                    expect(snap.totalPaints).toEqual(270L)
                    expect(snap.sampleCount).toEqual(256)
                    expect(snap.p50PaintUs >= 1L).toBe(true)
                    expect(snap.p95PaintUs >= snap.p50PaintUs).toBe(true)
                    expect(snap.maxPaintUs >= snap.p95PaintUs).toBe(true)
                } finally {
                    win.close()
                    MacosNativeWindowHost.closeAllVisualWindows()
                    GenericUiThreading.flushAllQueues()
                }
            }
        } finally {
            MacosNativeWindowHost.visualTestMode = prevVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            Application.current = prevApp
            GenericUI.activeFactory = prevFactory
        }
    }

    it("testMacosPermissionManagerFileBrowserClipboardWakeLockAndResourceResolverLifecycle") {
        val mgr = MacosPermissionManagerNativeImpl()
        try {
            // Unbundled test process must report DENIED for notifications rather than stale optimistic status.
            expect(mgr.checkPermission(PermissionId("notifications"))).toEqual(PermissionStatus.DENIED)
            var callbackStatus: PermissionStatus? = null
            mgr.requestPermission(PermissionId("notifications")) { callbackStatus = it }
            expect(callbackStatus).toEqual(PermissionStatus.DENIED)

            var unsupportedThrown = false
            try {
                mgr.checkPermission(PermissionId("unknown_hardware_sensor"))
            } catch (_: UnsupportedBackendCapabilityException) {
                unsupportedThrown = true
            }
            expect(unsupportedThrown).toBe(true)
        } finally {
            mgr.dispose()
        }

        val tempRoot = "${NSTemporaryDirectory().trimEnd('/')}/gui_fb_${NSUUID().UUIDString}"
        val missingFile = "$tempRoot/does_not_exist.txt"
        val validFile = "$tempRoot/sample.txt"
        try {
            DesktopConfigDirectoryHelper.ensureDirectoryExists(tempRoot)
            val missingSelected = MacosFileBrowserDialogNativeImpl.buildMacosSelectedFile(missingFile)
            var readFailed = false
            try {
                missingSelected.readBytes()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                readFailed = true
            }
            expect(readFailed).toBe(true)

            val roundTripFile = MacosFileBrowserDialogNativeImpl.buildMacosSelectedFile(validFile)
            val data = "Hello KNode.fs SelectedFile!".encodeToByteArray()
            roundTripFile.writeBytes(data)
            expect(roundTripFile.readBytes()).toEqual(data)

            val unwriteableTarget = MacosFileBrowserDialogNativeImpl.buildMacosSelectedFile("$validFile/cannot_write_inside_file.txt")
            var writeFailed = false
            try {
                unwriteableTarget.writeBytes(data)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                writeFailed = true
            }
            expect(writeFailed).toBe(true)
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tempRoot, error = null)
        }

        val clipboard = MacosClipboardService()
        clipboard.setText("lock-free-lifecycle")
        expect(clipboard.getText()).toEqual("lock-free-lifecycle")
        clipboard.dispose()
        expect(clipboard.isDisposed).toBe(true)
        var clipboardDisposedError = false
        try {
            clipboard.getText()
        } catch (_: IllegalStateException) {
            clipboardDisposedError = true
        }
        expect(clipboardDisposedError).toBe(true)

        val wakeLock = MacosScreenWakeLockNativeImpl()
        wakeLock.acquire("Test Lock", WakeLockKind.PARTIAL_CPU)
        expect(wakeLock.isHeld).toBe(true)
        wakeLock.dispose()
        expect(wakeLock.isDisposed).toBe(true)
        expect(wakeLock.isHeld).toBe(false)

        val resolver = MacosResourceResolverImpl()
        val missingId = ResourceID(0x7f090001, ResourceType.RAW, "nonexistent_group_xyz", "raw/missing.bin")
        expect(resolver.resolveBytes(missingId)).toBeNull()
        resolver.dispose()
        expect(resolver.isDisposed).toBe(true)
        expect(resolver.resolveBytes(missingId)).toBeNull()
    }
}
