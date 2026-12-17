@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.res.DrawableResource
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceType
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import platform.windows.BITMAP
import platform.windows.DeleteObject
import platform.windows.DestroyIcon
import platform.windows.GetIconInfo
import platform.windows.GetObjectW
import platform.windows.HICON
import platform.windows.ICONINFO
import platform.windows.IDI_APPLICATION
import platform.windows.IsWindow
import platform.windows.LoadIconW
import platform.windows.MSG
import platform.windows.PM_REMOVE
import platform.windows.PeekMessageW
import platform.windows.SendMessageW
import platform.windows.WM_QUIT
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect

private fun runWithDeadline(timeoutSeconds: Int = 10, block: () -> Unit) {
    val deadline = TimeSource.Monotonic.markNow() + timeoutSeconds.seconds
    runBlocking {
        withTimeout(timeoutSeconds.seconds) {
            block()
        }
    }
    expect(deadline.hasPassedNow()).toBe(false)
}
private fun assertValidColorBitmapHIcon(hIcon: HICON?, label: String) {
    val nonNullIcon = (hIcon).also { expect(it).toBeNotNull() }!!
    memScoped {
        val info = alloc<ICONINFO>()
        expect(GetIconInfo(nonNullIcon, info.ptr) != 0).toBe(true)
        try {
            val colorBmp = (info.hbmColor).also { expect(it).toBeNotNull() }!!
            val bm = alloc<BITMAP>()
            val copied = GetObjectW(colorBmp, sizeOf<BITMAP>().toInt(), bm.ptr)
            expect(copied > 0).toBe(true)
            expect(bm.bmWidth > 0 && bm.bmHeight > 0).toBe(true)
        } finally {
            info.hbmColor?.let { DeleteObject(it) }
            info.hbmMask?.let { DeleteObject(it) }
        }
    }
}

@JestSuite
val windowsTrayIconAndSvgDecodeSuite: JestSuiteNode = jestSuite("WindowsTrayIconAndSvgDecodeTest") {

    it("wicCodecDecodesSvgToNonEmptyImageBuffer") {
        runWithDeadline {
                val prevCodec = ImageLoader.activeNativeCodec
                val svg = """
                    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32" width="32" height="32">
                      <rect x="2" y="2" width="28" height="28" fill="#1E88E5"/>
                      <circle cx="16" cy="16" r="8" fill="#FFC107" stroke="#FF5722" stroke-width="2"/>
                      <path d="M6 26 L26 6" stroke="#FFFFFF" stroke-width="2"/>
                    </svg>
                """.trimIndent()
                val svgBytes = svg.encodeToByteArray()

                try {
                    val codec = WindowsWicImageCodecNativeImpl()
                    val metadata = codec.probeMetadata(ImageSource.fromBytes(svgBytes, ImageFormat.SVG))
                    expect(metadata).toBeNotNull(); if (metadata == null) throw AssertionError("Expected metadata to be non-null")
                    expect(metadata.format).toEqual(ImageFormat.SVG)
                    expect(metadata.width).toEqual(32)
                    expect(metadata.height).toEqual(32)

                    val buffer = codec.decode(
                        ImageSource.fromBytes(svgBytes, ImageFormat.SVG),
                        ImageDecodeOptions(targetWidth = 32, targetHeight = 32)
                    )
                    expect(buffer).toBeNotNull(); if (buffer == null) throw AssertionError("Expected buffer to be non-null")
                    expect(buffer.width).toEqual(32)
                    expect(buffer.height).toEqual(32)
                    expect(buffer.isFullyTransparent()).toBe(false)

                    var opaquePixelCount = 0
                    for (y in 0 until buffer.height) {
                        for (x in 0 until buffer.width) {
                            if (buffer.getPixel(x, y).a > 0) {
                                opaquePixelCount++
                            }
                        }
                    }
                    expect(opaquePixelCount > 200).toBe(true)

                    val rectPixel = buffer.getPixel(4, 4)
                    expect(rectPixel.r).toEqual(0x1E)
                    expect(rectPixel.g).toEqual(0x88)
                    expect(rectPixel.b).toEqual(0xE5)
                    expect(rectPixel.a).toEqual(255)

                    val circlePixel = buffer.getPixel(13, 13)
                    expect(circlePixel.r).toEqual(0xFF)
                    expect(circlePixel.g).toEqual(0xC1)
                    expect(circlePixel.b).toEqual(0x07)
                    expect(circlePixel.a).toEqual(255)

                    val pathPixel = buffer.getPixel(16, 16)
                    expect(pathPixel.r).toEqual(255)
                    expect(pathPixel.g).toEqual(255)
                    expect(pathPixel.b).toEqual(255)
                    expect(pathPixel.a).toEqual(255)
                } finally {
                    ImageLoader.activeNativeCodec = prevCodec
                }
            }
    }


    it("systemTrayResolvesSvgDrawableResourceIntoDistinctHIcon") {
        runWithDeadline {
                val prevCodec = ImageLoader.activeNativeCodec
                val appIconId = ResourceID(0x7f010001, ResourceType.DRAWABLE, "icon", "app/icon.svg")
                val customIconId = ResourceID(0x7f010099, ResourceType.DRAWABLE, "tray_custom_svg", "app/drawable/tray_custom_svg.svg")
                val prevAppDrawable = Resources.activeTable.getDrawable(appIconId)
                val prevCustomDrawable = Resources.activeTable.getDrawable(customIconId)

                val appSvg = """
                    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 48 48" width="48" height="48">
                      <rect x="4" y="4" width="40" height="40" fill="#009688"/>
                      <circle cx="24" cy="24" r="12" fill="#FF7043"/>
                    </svg>
                """.trimIndent()
                val customSvg = """
                    <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32" width="32" height="32">
                      <circle cx="16" cy="16" r="13" fill="#7E57C2" stroke="#FFFFFF" stroke-width="2"/>
                      <path d="M10 16 L15 21 L23 11" stroke="#FFFFFF" stroke-width="2.5"/>
                    </svg>
                """.trimIndent()

                val prevFactory = GenericUI.activeFactory
                var tray: WindowsSystemTrayNativeImpl? = null
                var appHIcon: HICON? = null
                var ownsAppHIcon = false
                var customHIcon: HICON? = null
                var ownsCustomHIcon = false

                try {
                    val customBytes = mapOf(
                        appIconId.id to appSvg.encodeToByteArray(),
                        customIconId.id to customSvg.encodeToByteArray()
                    )
                    GenericUI.activeFactory = object : NativeFactory by WindowsNativeFactory() {
                        override fun createResourceResolver(): ResourceResolverNativeImpl =
                            object : WindowsResourceResolverImpl() {
                                override fun resolveBytes(resId: ResourceID): ByteArray? =
                                    customBytes[resId.id] ?: super.resolveBytes(resId)
                            }
                    }
                    Resources.activeTable.registerDrawable(
                        DrawableResource(
                            resId = appIconId,
                            format = "svg",
                            viewBoxWidth = 48f,
                            viewBoxHeight = 48f
                        )
                    )
                    Resources.activeTable.registerDrawable(
                        DrawableResource(
                            resId = customIconId,
                            format = "svg",
                            viewBoxWidth = 32f,
                            viewBoxHeight = 32f
                        )
                    )

                    tray = WindowsSystemTrayNativeImpl()
                    val defaultSystemIcon = LoadIconW(null, IDI_APPLICATION)

                    val resolvedApp = tray.resolveTrayHIconForTesting("res://app/icon")
                    appHIcon = resolvedApp.first
                    ownsAppHIcon = resolvedApp.second
                    assertValidColorBitmapHIcon(appHIcon, "res://app/icon")
                    expect(appHIcon).not.toEqual(defaultSystemIcon)

                    val resolvedCustom = tray.resolveTrayHIconForTesting("res://${customIconId.canonicalStem}")
                    customHIcon = resolvedCustom.first
                    ownsCustomHIcon = resolvedCustom.second
                    expect(ownsCustomHIcon).toBe(true)
                    assertValidColorBitmapHIcon(customHIcon, customIconId.canonicalRelativePath)
                    expect(customHIcon).not.toEqual(defaultSystemIcon)
                    expect(customHIcon).not.toEqual(appHIcon)
                } finally {
                    if (ownsAppHIcon && appHIcon != null) {
                        DestroyIcon(appHIcon)
                    }
                    if (ownsCustomHIcon && customHIcon != null) {
                        DestroyIcon(customHIcon)
                    }
                    tray?.dispose()
                    if (prevAppDrawable != null) {
                        Resources.activeTable.registerDrawable(prevAppDrawable)
                    }
                    if (prevCustomDrawable != null) {
                        Resources.activeTable.registerDrawable(prevCustomDrawable)
                    }
                    GenericUI.activeFactory = prevFactory
                    ImageLoader.activeNativeCodec = prevCodec
                }
            }
    }


    it("headlessTrayLoopHandlesTaskbarCreatedMessage") {
        runWithDeadline {
                val prevVisual = Win32NativeWindowHost.visualTestMode
                Win32NativeWindowHost.visualTestMode = true
                try {
                    val hwnd = WindowsHeadlessTrayLoop.ensureTrayMessageHwnd()
                    expect(hwnd).toBeNotNull(); if (hwnd == null) throw AssertionError("Expected hwnd to be non-null")
                    expect(IsWindow(hwnd) != 0).toBe(true)
                    expect(WindowsHeadlessTrayLoop.isTrayMessageHwnd(hwnd)).toBe(true)

                    val taskbarCreatedMsg = Win32NativeWindowHost.WM_TASKBARCREATED
                    expect(taskbarCreatedMsg != 0u).toBe(true)

                    val result = SendMessageW(hwnd, taskbarCreatedMsg, 0uL, 0L)
                    expect(result).toEqual(0L)
                    expect(WindowsSystemTrayNativeImpl.handleRetryTimer(hwnd, 1)).toBe(false)
                } finally {
                    WindowsHeadlessTrayLoop.destroyTrayMessageHwnd()
                    memScoped {
                        val msg = alloc<MSG>()
                        PeekMessageW(msg.ptr, null, WM_QUIT.toUInt(), WM_QUIT.toUInt(), PM_REMOVE.toUInt())
                    }
                    Win32NativeWindowHost.visualTestMode = prevVisual
                }
            }
    }

    it("parseEmbeddedResourceKeyAndTrayResolutionHandleAppKeysAndExcludeDrivePaths") {
        runWithDeadline {
            val resolver = WindowsResourceResolverImpl()
            try {
                expect(resolver.parseEmbeddedResourceKey("C:\\foo\\icon.png")).toBeNull()
                expect(resolver.parseEmbeddedResourceKey("D:/assets/tray.svg")).toBeNull()
                expect(resolver.parseEmbeddedResourceKey("file:///C:/foo/icon.png")).toBeNull()
                expect(resolver.parseEmbeddedResourceKey("http://example.com/icon.png")).toBeNull()
                expect(resolver.parseEmbeddedResourceKey("https://example.com/icon.png")).toBeNull()
                expect(resolver.parseEmbeddedResourceKey("data:image/png;base64,AAA")).toBeNull()
                expect(resolver.parseEmbeddedResourceKey("blob:https://example.com/1")).toBeNull()
                expect(resolver.parseEmbeddedResourceKey("app:icon_svg")).toEqual("app" to "icon_svg")
                expect(resolver.parseEmbeddedResourceKey("res://icon_svg")).toEqual("app" to "icon_svg")
                expect(resolver.parseEmbeddedResourceKey("genericui:drawable_loading_svg")).toEqual("genericui" to "drawable_loading_svg")
            } finally {
                resolver.dispose()
            }

            val svgBytes = """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32" width="32" height="32">
                  <rect x="4" y="4" width="24" height="24" fill="#1E88E5"/>
                  <circle cx="16" cy="16" r="6" fill="#FFFFFF"/>
                </svg>
            """.trimIndent().encodeToByteArray()

            val prevFactory = GenericUI.activeFactory
            val prevCodec = ImageLoader.activeNativeCodec
            var tray: WindowsSystemTrayNativeImpl? = null
            var appIcon: HICON? = null
            var ownsAppIcon = false
            var resIcon: HICON? = null
            var ownsResIcon = false
            try {
                GenericUI.activeFactory = object : NativeFactory by WindowsNativeFactory() {
                    override fun createResourceResolver(): ResourceResolverNativeImpl =
                        object : WindowsResourceResolverImpl() {
                            override fun lookupEmbeddedResourceBytes(group: String, key: String): ByteArray? =
                                if (group == "app" && key == "icon_svg") svgBytes else null
                        }
                }
                tray = WindowsSystemTrayNativeImpl()
                val defaultSystemIcon = LoadIconW(null, IDI_APPLICATION)

                val resolvedApp = tray.resolveTrayHIconForTesting("app:icon_svg")
                appIcon = resolvedApp.first
                ownsAppIcon = resolvedApp.second
                expect(ownsAppIcon).toBe(true)
                assertValidColorBitmapHIcon(appIcon, "app:icon_svg")
                expect(appIcon).not.toEqual(defaultSystemIcon)

                val resolvedRes = tray.resolveTrayHIconForTesting("res://icon_svg")
                resIcon = resolvedRes.first
                ownsResIcon = resolvedRes.second
                expect(ownsResIcon).toBe(true)
                assertValidColorBitmapHIcon(resIcon, "res://icon_svg")
                expect(resIcon).not.toEqual(defaultSystemIcon)
            } finally {
                if (ownsAppIcon && appIcon != null) DestroyIcon(appIcon)
                if (ownsResIcon && resIcon != null) DestroyIcon(resIcon)
                tray?.dispose()
                GenericUI.activeFactory = prevFactory
                ImageLoader.activeNativeCodec = prevCodec
            }
        }
    }
}
