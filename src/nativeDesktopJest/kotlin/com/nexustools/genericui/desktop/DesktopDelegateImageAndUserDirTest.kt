package com.nexustools.genericui.desktop

import com.nexustools.genericui.component.layout.LayoutBackendTarget
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.style.DesktopStyledWidgetDelegate
import com.nexustools.genericui.desktop.system.DesktopUserDirectoryNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopImageNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopStyledComponentNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.getenv
import platform.posix.getpid

@OptIn(ExperimentalForeignApi::class)
@JestSuite
val desktopDelegateImageAndUserDirSuite: JestSuiteNode = jestSuite("DesktopDelegateImageAndUserDirTest") {

    it("desktopUserDirectoryCrudRenameSanitizationAndDisposal") {
        val suffix = getpid().toString()
        val rawTemp = getenv("TEMP")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: getenv("TMP")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: getenv("TMPDIR")?.toKString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: "/tmp"
        val sep = if (rawTemp.contains('\\')) '\\' else '/'
        val baseDir = "${rawTemp.trimEnd('\\', '/')}${sep}genericui_user_dir_$suffix"
        val userDir = DesktopUserDirectoryNativeImpl(
            appName = "GenericUiTest",
            subdirectory = "exports",
            baseDirectoryPath = baseDir,
            fileSeparator = sep
        )

        expect(userDir.usesFileSystemBasePath).toBe(true)
        expect(userDir.ensureDirectoryExists()).toBe(true)
        userDir.clearAll()

        val resolved = userDir.resolveFilePath("nested/../hello.bin")
        expect(resolved.contains("..")).toBe(false)

        val payload = byteArrayOf(1, 2, 3, 4, 5)
        expect(userDir.writeBytes("sample.bin", payload)).toBe(true)
        expect(userDir.exists("sample.bin")).toBe(true)
        expect(userDir.fileSize("sample.bin")).toBe(5L)
        expect(userDir.readBytes("sample.bin")?.toList()).toEqual(payload.toList())

        expect(userDir.rename("sample.bin", "renamed.bin")).toBe(true)
        expect(userDir.exists("sample.bin")).toBe(false)
        expect(userDir.exists("renamed.bin")).toBe(true)

        expect(userDir.writeBytes("second.txt", "abc".encodeToByteArray())).toBe(true)
        val files = userDir.listFiles()
        expect(files).toEqual(listOf("renamed.bin", "second.txt"))
        expect(userDir.totalByteSize()).toBe(8L)

        expect(userDir.delete("renamed.bin")).toBe(true)
        expect(userDir.exists("renamed.bin")).toBe(false)
        expect(userDir.clearAll() >= 1).toBe(true)
        expect(userDir.listFiles()).toEqual(emptyList<String>())

        userDir.dispose()
        expect(userDir.isDisposed).toBe(true)
        expect(userDir.writeBytes("after.txt", byteArrayOf(9))).toBe(false)
        expect(userDir.readBytes("after.txt")).toBeNull()
        expect(userDir.exists("after.txt")).toBe(false)
    }

    it("desktopStyledWidgetDelegateResolvesPseudoStatesFiltersAndOpacity") {
        val comp = DesktopStyledComponentNativeImpl(DesktopNativeWidget("Test", "genericui:styled-component"))
        var syncedOpacity = -1f
        var styleSyncCount = 0
        val delegate = DesktopStyledWidgetDelegate(
            owner = comp,
            visualsAttributeKey = "testVisuals",
            allowsBootstrapTypeTint = false,
            backendTarget = LayoutBackendTarget.WINDOWS,
            onOpacitySynced = { syncedOpacity = it },
            onStyleSynced = { styleSyncCount++ }
        )

        val base = StyledVisualSpec(
            backgroundColor = RgbaColor(20, 30, 40, 255),
            borderColor = RgbaColor(80, 90, 100, 255),
            borderWidthPx = 2f,
            borderStyle = CssBorderStyle.SOLID,
            opacity = 0.85f,
            padding = EdgeInsets.all(6),
            backdropFilter = CssFilter(blur = CssLength.px(12)),
            filter = CssFilter(brightness = 1.2f)
        )
        val hover = StyledVisualSpec(backgroundColor = RgbaColor(60, 70, 80, 255))
        val focus = StyledVisualSpec(focusRingColor = RgbaColor.GOLD, focusRingWidthPx = 2f)
        val active = StyledVisualSpec(backgroundColor = RgbaColor(100, 110, 120, 255))
        val disabled = StyledVisualSpec(backgroundColor = RgbaColor(5, 5, 5, 255))

        delegate.setBaseVisuals(base)
        delegate.setHoverVisuals(hover)
        delegate.setFocusVisuals(focus)
        delegate.setActiveVisuals(active)
        delegate.setDisabledVisuals(disabled)

        expect(delegate.getBaseVisuals()).toEqual(base)
        expect(delegate.getHoverVisuals()).toEqual(hover)
        expect(delegate.getFocusVisuals()).toEqual(focus)
        expect(delegate.getActiveVisuals()).toEqual(active)
        expect(delegate.getDisabledVisuals()).toEqual(disabled)
        expect(syncedOpacity).toBe(0.85f)
        expect(comp.nativeWidget.padding).toEqual(EdgeInsets.all(6))
        expect(comp.nativeWidget.attributes["backdropBlurPx"]).toBe(12f)
        expect(comp.nativeWidget.attributes["cssFilter"]).toBeNotNull()
        expect(styleSyncCount > 0).toBe(true)

        // BootstrapType tint is sanitized away when allowsBootstrapTypeTint = false
        comp.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.DANGER })
        comp.setHoveredState(true)
        expect(delegate.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(60, 70, 80, 255))

        comp.setActivePressedState(true)
        expect(delegate.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(100, 110, 120, 255))

        comp.setEnabled(false)
        expect(delegate.resolveCurrentVisuals().backgroundColor).toEqual(RgbaColor(5, 5, 5, 255))
    }

    it("desktopImageNativeImplManagesMemoryBuffersAsyncHooksAndFilters") {
        val img = DesktopImageNativeImpl(DesktopNativeWidget("Test", "img"))
        expect(img.isAntialiasing()).toBe(true)
        expect(img.getPlaceholderUrl()).toBe("res://drawable/loading")

        var loads = 0
        var errors = 0
        img.setOnLoad { loads++ }
        img.setOnError { errors++ }

        val buf = ImageBuffer(4, 4, PixelFormat.RGBA_8888)
        img.setImageBuffer(buf)
        expect(img.loadedImageBuffer).toBe(buf)
        expect(img.getSourceUrl()?.startsWith("memory://")).toBe(true)
        expect(loads).toBe(1)

        val memUrl = img.getSourceUrl()
        img.setImageBuffer(null)
        expect(img.loadedImageBuffer).toBeNull()
        expect(img.getSourceUrl()).toBeNull()

        img.setSourceUrl(memUrl)
        expect(img.loadedImageBuffer).toBe(buf)
        expect(loads).toBe(2)

        img.markLoading(true)
        expect(img.isLoading()).toBe(true)
        img.notifyAsyncLoadFailed()
        expect(img.isLoading()).toBe(false)
        expect(errors).toBe(1)

        img.notifyAsyncLoadSucceeded(buf)
        expect(img.loadedImageBuffer).toBe(buf)
        expect(loads).toBe(3)

        img.setFallbackText("Missing")
        img.setObjectFit(ObjectFit.COVER)
        expect(img.getObjectFit()).toBe(ObjectFit.COVER)
        img.setTintColor(RgbaColor.RED)
        expect(img.getTintColor()).toBe(RgbaColor.RED)
        img.setTintMode(ImageTintMode.SRC_IN)
        expect(img.getTintMode()).toBe(ImageTintMode.SRC_IN)
        val filter = CssFilter(grayscale = 0.5f)
        img.setCssFilter(filter)
        expect(img.getCssFilter()).toEqual(filter)
        img.setCssFilter(null)
        expect(img.getCssFilter()).toBeNull()

        img.setAttribute("placeholder", "res://drawable/empty")
        expect(img.getPlaceholderUrl()).toBe("res://drawable/empty")

        img.dispose()
        expect(img.loadedImageBuffer).toBeNull()
    }
}
