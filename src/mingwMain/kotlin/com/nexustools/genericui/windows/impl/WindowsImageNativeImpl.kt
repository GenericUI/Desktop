@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.desktop.system.DesktopConfigDirectoryHelper
import com.nexustools.genericui.desktop.widget.DesktopImageNativeImpl
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.windows.Win32ControlMessageRouter
import com.nexustools.genericui.windows.Win32Direct2dBackdropBlurEngine
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import com.nexustools.genericui.windows.Win32ScrollViewCompositor
import com.nexustools.genericui.windows.Win32StyledWidgetHelper
import com.nexustools.genericui.windows.WindowsWicImageCodecNativeImpl
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cValue
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import platform.windows.AC_SRC_ALPHA
import platform.windows.AC_SRC_OVER
import platform.windows.AlphaBlend
import platform.windows.BI_RGB
import platform.windows.BITMAPINFO
import platform.windows.BITMAPINFOHEADER
import platform.windows.BLENDFUNCTION
import platform.windows.BitBlt
import platform.windows.CreateCompatibleDC
import platform.windows.CreateDIBSection
import platform.windows.DIB_RGB_COLORS
import platform.windows.DeleteDC
import platform.windows.DeleteObject
import platform.windows.GdiFlush
import platform.windows.HBITMAP
import platform.windows.HDC
import platform.windows.HWND
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.SRCCOPY
import platform.windows.SelectObject
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_VISIBLE
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Retained Win32 `"GenericUIImageW"` control rendering decoded [ImageBuffer]s with `ObjectFit`,
 * tinting (`SRC_IN`, `MULTIPLY`, `MONOCOLOR_AUTO_THEME`), WIC/DataURL/Resource decoding, and all
 * 10 CSS `filter` ops cleanly onto double-buffered 32-bpp DIBs.
 */
internal class WindowsImageNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("GenericUIImageW")
) : DesktopImageNativeImpl<Win32HwndHandle>(widget) {

    companion object {
        private const val MAX_SCALED_IMAGE_CACHE: Int = 64

        private data class CachedScaledImageKey(
            val bufHash: Int,
            val bufW: Int,
            val bufH: Int,
            val dstW: Int,
            val dstH: Int,
            val fit: ObjectFit,
            val tintMode: ImageTintMode,
            val tintArgb: Int,
            val isDark: Boolean
        )

        private class CachedScaledImageEntry(
            val bufRef: ImageBuffer,
            val bitmap: HBITMAP,
            val allOpaque: Boolean
        )

        private val fallbackCodec: WindowsWicImageCodecNativeImpl by lazy {
            WindowsWicImageCodecNativeImpl()
        }
        private var sharedImageMemDc: HDC? = null
        private val scaledImageCache = LinkedHashMap<CachedScaledImageKey, CachedScaledImageEntry>()

        internal fun releasePaintCache() {
            for (entry in scaledImageCache.values) {
                DeleteObject(entry.bitmap)
            }
            scaledImageCache.clear()
            sharedImageMemDc?.let { DeleteDC(it) }
            sharedImageMemDc = null
        }
    }

    init {
        nativeWidget.attributes["nativeImpl"] = this
        Win32ControlMessageRouter.createChildHwnd(
            handle = nativeWidget,
            owner = this,
            win32ClassName = "GenericUIImageW",
            dwStyle = WS_CHILD or WS_VISIBLE or WS_CLIPSIBLINGS,
            initialWidth = 64,
            initialHeight = 64,
            installSubclass = false
        )
        nativeWidget.customPaintCallback = { hwnd, hdc, w, h -> paintImageControl(hwnd, hdc, w, h) }
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = true)
    }

    override fun setSourceUrl(url: String?) {
        super.setSourceUrl(url)
        val trimmed = url?.trim()
        val gen = loadGeneration
        if (!trimmed.isNullOrEmpty() && loadedImageBuffer == null) {
            val decoded = tryDecodeSynchronously(trimmed)
            if (decoded != null) {
                if (gen == loadGeneration) {
                    notifyAsyncLoadSucceeded(decoded)
                }
                return
            }
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                markLoading(true)
                val decodeOpts = ImageDecodeOptions(
                    preferredPixelFormat = PixelFormat.RGBA_8888,
                    antialiasing = antialiasingState
                )
                activeLoadJob = ImageLoader.launchLoad(
                    source = ImageSource.fromUrl(trimmed),
                    options = decodeOpts,
                    onLoaded = { buf ->
                        GenericUiThreading.runOnUi {
                            if (gen == loadGeneration) {
                                notifyAsyncLoadSucceeded(buf)
                            }
                        }
                    },
                    onError = {
                        GenericUiThreading.runOnUi {
                            if (gen == loadGeneration) {
                                notifyAsyncLoadFailed()
                            }
                        }
                    }
                )
            }
        }
        nativeWidget.hwnd?.let { hwnd ->
            if (IsWindow(hwnd) != 0) {
                InvalidateRect(hwnd, null, 0)
                Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
            }
        }
    }

    override fun setSourceResource(resId: ResourceID?) {
        super.setSourceResource(resId)
        val gen = loadGeneration
        if (resId != null && loadedImageBuffer == null) {
            val options = ImageDecodeOptions(
                preferredPixelFormat = PixelFormat.RGBA_8888,
                antialiasing = antialiasingState
            )
            val bytes = ResourceResolver.getBytes(resId)?.takeIf { it.isNotEmpty() }
                ?: sourceUrlState?.let {
                    DesktopConfigDirectoryHelper.readResourceOrLocalFile(it)
                        ?: Win32NativeWindowHost.resolveGenericUiIconBytes(it)
                }
            val decoded = if (bytes != null && bytes.isNotEmpty()) {
                decodeWithActiveOrFallback(
                    ImageSource.fromBytes(bytes, ImageFormat.detectFromHeader(bytes)),
                    options
                )
            } else {
                decodeWithActiveOrFallback(ImageSource.fromResource(resId), options)
            }
            if (decoded != null) {
                if (gen == loadGeneration) {
                    notifyAsyncLoadSucceeded(decoded)
                }
                return
            }
        }
        nativeWidget.hwnd?.let { hwnd ->
            if (IsWindow(hwnd) != 0) {
                InvalidateRect(hwnd, null, 0)
                Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
            }
        }
    }

    override fun notifyAsyncLoadSucceeded(buffer: ImageBuffer?) {
        super.notifyAsyncLoadSucceeded(buffer)
        nativeWidget.hwnd?.let { hwnd ->
            if (IsWindow(hwnd) != 0) {
                InvalidateRect(hwnd, null, 0)
                Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
            }
        }
    }

    override fun notifyAsyncLoadFailed() {
        super.notifyAsyncLoadFailed()
        nativeWidget.hwnd?.let { hwnd ->
            if (IsWindow(hwnd) != 0) {
                InvalidateRect(hwnd, null, 0)
                Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
            }
        }
    }

    override fun setImageBuffer(buffer: ImageBuffer?) {
        super.setImageBuffer(buffer)
        nativeWidget.hwnd?.let { hwnd ->
            if (IsWindow(hwnd) != 0) {
                InvalidateRect(hwnd, null, 0)
                Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
            }
        }
    }

    override fun setTintColor(color: RgbaColor?) {
        super.setTintColor(color)
        nativeWidget.hwnd?.let { hwnd ->
            InvalidateRect(hwnd, null, 0)
            Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
        }
    }

    override fun setTintMode(mode: ImageTintMode) {
        super.setTintMode(mode)
        nativeWidget.hwnd?.let { hwnd ->
            InvalidateRect(hwnd, null, 0)
            Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
        }
    }

    override fun setObjectFit(fit: ObjectFit) {
        super.setObjectFit(fit)
        nativeWidget.hwnd?.let { hwnd ->
            InvalidateRect(hwnd, null, 0)
            Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
        }
    }

    override fun setCssFilter(filter: com.nexustools.genericui.style.css.CssFilter?) {
        super.setCssFilter(filter)
        nativeWidget.hwnd?.let { hwnd ->
            InvalidateRect(hwnd, null, 0)
            Win32ScrollViewCompositor.invalidateLeafHwnd(hwnd)
        }
    }

    private fun decodeWithActiveOrFallback(source: ImageSource, options: ImageDecodeOptions): ImageBuffer? {
        val active = ImageLoader.activeNativeCodec
        return active?.decode(source, options)
            ?: if (active !is WindowsWicImageCodecNativeImpl) {
                fallbackCodec.decode(source, options)
            } else {
                null
            }
    }

    private fun tryDecodeSynchronously(url: String): ImageBuffer? {
        val options = ImageDecodeOptions(
            preferredPixelFormat = PixelFormat.RGBA_8888,
            antialiasing = antialiasingState
        )
        if (url.startsWith("memory://", ignoreCase = true)) {
            ImageLoader.resolveMemoryBuffer(url)?.let { return it }
        }
        ImageLoader.getWeakImageReference(url)?.let { return it }
        ImageCacheManager.getMemoryCached(url)?.let { return it }

        return when {
            url.startsWith("data:", ignoreCase = true) -> {
                val bytes = DataUrlCodec.decodeBytes(url) ?: return null
                decodeWithActiveOrFallback(
                    ImageSource.fromBytes(bytes, ImageFormat.detectFromHeader(bytes)),
                    options
                )
            }
            url.startsWith("res://", ignoreCase = true) || url.startsWith("drawable/", ignoreCase = true) -> {
                val bytes = DesktopConfigDirectoryHelper.readResourceOrLocalFile(url)
                    ?: Win32NativeWindowHost.resolveGenericUiIconBytes(url)
                    ?: return null
                decodeWithActiveOrFallback(
                    ImageSource.fromBytes(bytes, ImageFormat.detectFromHeader(bytes)),
                    options
                )
            }
            !url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true) -> {
                val resolvedPath = DesktopConfigDirectoryHelper.resolveLocalAssetFilePath(url)
                if (resolvedPath != null) {
                    val fileBytes = DesktopConfigDirectoryHelper.readBytesFromFile(resolvedPath)
                    if (fileBytes != null && fileBytes.isNotEmpty()) {
                        return decodeWithActiveOrFallback(
                            ImageSource.fromBytes(fileBytes, ImageFormat.detectFromHeader(fileBytes)),
                            options
                        )
                    }
                    decodeWithActiveOrFallback(ImageSource.fromFile(resolvedPath), options)
                } else {
                    decodeWithActiveOrFallback(
                        ImageSource.fromFile(url.removePrefix("file:///").removePrefix("file://")),
                        options
                    )
                }
            }
            else -> null
        }
    }

    internal fun hasActiveCssFilter(): Boolean = cssFilterState?.hasActiveEffects == true

    private fun obtainOrCreateScaledImageEntry(
        buf: ImageBuffer,
        width: Int,
        height: Int,
        effTintMode: ImageTintMode,
        tintColState: RgbaColor?,
        isDark: Boolean
    ): CachedScaledImageEntry? {
        val tintArgb = tintColState?.let { (it.a shl 24) or (it.r shl 16) or (it.g shl 8) or it.b } ?: 0
        val key = CachedScaledImageKey(
            bufHash = buf.hashCode(),
            bufW = buf.width,
            bufH = buf.height,
            dstW = width,
            dstH = height,
            fit = objectFitState,
            tintMode = effTintMode,
            tintArgb = tintArgb,
            isDark = isDark
        )
        val existing = scaledImageCache[key]
        if (existing != null && existing.bufRef === buf) {
            return existing
        }

        val rgba = buf.asRgba8888()
        val srcW = rgba.width
        val srcH = rgba.height
        val srcBytes = rgba.bytes
        val drawRect = computeFitRect(width, height, srcW, srcH, objectFitState)
        val dx0 = drawRect[0].coerceIn(0, width)
        val dy0 = drawRect[1].coerceIn(0, height)
        val dx1 = (drawRect[0] + drawRect[2]).coerceIn(dx0, width)
        val dy1 = (drawRect[1] + drawRect[3]).coerceIn(dy0, height)
        val dw = drawRect[2].coerceAtLeast(1)
        val dh = drawRect[3].coerceAtLeast(1)

        val resolvedTintCol = tintColState
            ?: if (effTintMode == ImageTintMode.MONOCOLOR_AUTO_THEME && isMonoColorRgba(srcBytes, srcW, srcH)) {
                if (isDark) RgbaColor(222, 226, 230) else RgbaColor(33, 37, 41)
            } else {
                null
            }

        val scaledPixels = IntArray(width * height)
        var allOpaque = (dx0 == 0 && dy0 == 0 && dx1 == width && dy1 == height)
        for (py in dy0 until dy1) {
            val v = (py - drawRect[1]).toFloat() / dh.toFloat()
            val sy = (v * srcH).toInt().coerceIn(0, srcH - 1)
            val dstRow = py * width
            val srcRow = sy * srcW * 4
            for (px in dx0 until dx1) {
                val u = (px - drawRect[0]).toFloat() / dw.toFloat()
                val sx = (u * srcW).toInt().coerceIn(0, srcW - 1)
                val sOff = srcRow + sx * 4
                var sr = srcBytes[sOff].toInt() and 0xFF
                var sg = srcBytes[sOff + 1].toInt() and 0xFF
                var sb = srcBytes[sOff + 2].toInt() and 0xFF
                var sa = srcBytes[sOff + 3].toInt() and 0xFF
                if (sa <= 0) {
                    allOpaque = false
                    continue
                }
                if (resolvedTintCol != null) {
                    when (effTintMode) {
                        ImageTintMode.SRC_IN, ImageTintMode.MONOCOLOR_AUTO_THEME -> {
                            sr = resolvedTintCol.r; sg = resolvedTintCol.g; sb = resolvedTintCol.b
                            sa = (sa * resolvedTintCol.a + 127) / 255
                        }
                        ImageTintMode.MULTIPLY -> {
                            sr = (sr * resolvedTintCol.r + 127) / 255
                            sg = (sg * resolvedTintCol.g + 127) / 255
                            sb = (sb * resolvedTintCol.b + 127) / 255
                            sa = (sa * resolvedTintCol.a + 127) / 255
                        }
                        ImageTintMode.NONE -> Unit
                    }
                    if (sa <= 0) {
                        allOpaque = false
                        continue
                    }
                }
                val idx = dstRow + px
                if (sa >= 255) {
                    scaledPixels[idx] = (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
                } else {
                    allOpaque = false
                    val preR = (sr * sa + 127) / 255
                    val preG = (sg * sa + 127) / 255
                    val preB = (sb * sa + 127) / 255
                    scaledPixels[idx] = (sa shl 24) or (preR shl 16) or (preG shl 8) or preB
                }
            }
        }

        val hbmp = memScoped {
            val bmi = alloc<BITMAPINFO>()
            bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
            bmi.bmiHeader.biWidth = width
            bmi.bmiHeader.biHeight = -height
            bmi.bmiHeader.biPlanes = 1u
            bmi.bmiHeader.biBitCount = 32u
            bmi.bmiHeader.biCompression = BI_RGB.toUInt()
            val bitsPtrVar = alloc<COpaquePointerVar>()
            val bmp = CreateDIBSection(null, bmi.ptr, DIB_RGB_COLORS.toUInt(), bitsPtrVar.ptr, null, 0u)
            val bitsPtr = bitsPtrVar.value
            if (bmp == null || bitsPtr == null) {
                if (bmp != null) DeleteObject(bmp)
                return@memScoped null
            }
            scaledPixels.usePinned { pinned ->
                memcpy(bitsPtr, pinned.addressOf(0), (width * height * 4).toULong())
            }
            GdiFlush()
            bmp
        } ?: return null

        scaledImageCache.remove(key)?.let { stale ->
            DeleteObject(stale.bitmap)
        }
        while (scaledImageCache.size >= MAX_SCALED_IMAGE_CACHE) {
            val iter = scaledImageCache.entries.iterator()
            if (!iter.hasNext()) break
            val oldest = iter.next()
            iter.remove()
            DeleteObject(oldest.value.bitmap)
        }
        val created = CachedScaledImageEntry(bufRef = buf, bitmap = hbmp, allOpaque = allOpaque)
        scaledImageCache[key] = created
        return created
    }

    internal fun paintImageToDc(
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int,
        isDark: Boolean,
        targetHasBackdrop: Boolean
    ) {
        if (width <= 0 || height <= 0) return
        val buf = loadedImageBuffer
        if (buf == null || buf.width <= 0 || buf.height <= 0) {
            if (!targetHasBackdrop) {
                if (Win32StyledWidgetHelper.hasNonSolidSurfaceBackdrop(hwnd, isDark)) {
                    paintImageControlSoftware(hwnd, hdc, width, height, isDark)
                } else {
                    Win32StyledWidgetHelper.fillSolidParentBackdrop(hwnd, hdc, width, height, isDark)
                }
            }
            return
        }
        if (cssFilterState?.hasActiveEffects == true || width > 512 || height > 512) {
            paintImageControlSoftware(hwnd, hdc, width, height, isDark)
            return
        }
        val entry = obtainOrCreateScaledImageEntry(buf, width, height, tintModeState, tintColorState, isDark)
        val memDc = if (entry != null) {
            sharedImageMemDc ?: CreateCompatibleDC(null)?.also { sharedImageMemDc = it }
        } else {
            null
        }
        if (entry == null || memDc == null) {
            paintImageControlSoftware(hwnd, hdc, width, height, isDark)
            return
        }
        if (!targetHasBackdrop && !entry.allOpaque) {
            if (Win32StyledWidgetHelper.hasNonSolidSurfaceBackdrop(hwnd, isDark)) {
                paintImageControlSoftware(hwnd, hdc, width, height, isDark)
                return
            }
            Win32StyledWidgetHelper.fillSolidParentBackdrop(hwnd, hdc, width, height, isDark)
        }
        val oldBmp = SelectObject(memDc, entry.bitmap)
        try {
            if (entry.allOpaque) {
                BitBlt(hdc, 0, 0, width, height, memDc, 0, 0, SRCCOPY)
            } else {
                AlphaBlend(
                    hdc,
                    0,
                    0,
                    width,
                    height,
                    memDc,
                    0,
                    0,
                    width,
                    height,
                    cValue<BLENDFUNCTION> {
                        BlendOp = AC_SRC_OVER.toUByte()
                        BlendFlags = 0u
                        SourceConstantAlpha = 255u
                        AlphaFormat = AC_SRC_ALPHA.toUByte()
                    }
                )
            }
        } finally {
            SelectObject(memDc, oldBmp)
        }
    }

    private fun paintImageControl(hwnd: HWND, hdc: HDC, width: Int, height: Int) {
        paintImageToDc(
            hwnd = hwnd,
            hdc = hdc,
            width = width,
            height = height,
            isDark = Win32NativeWindowHost.isEffectivelyDarkTheme(),
            targetHasBackdrop = false
        )
    }

    private fun paintImageControlSoftware(hwnd: HWND, hdc: HDC, width: Int, height: Int, isDark: Boolean) {
        val dstPixels = IntArray(width * height)
        Win32StyledWidgetHelper.captureBackdropIntoBuffer(hwnd, 0, 0, width, height, dstPixels, isDark)

        val buf = loadedImageBuffer
        if (buf == null || buf.width <= 0 || buf.height <= 0) {
            Win32StyledWidgetHelper.blitArgbArrayToHdc(hdc, width, height, dstPixels, premultiplied = false)
            return
        }

        val rgba = buf.asRgba8888()
        val srcW = rgba.width
        val srcH = rgba.height
        val srcBytes = rgba.bytes

        val drawRect = computeFitRect(width, height, srcW, srcH, objectFitState)
        val dx0 = drawRect[0].coerceIn(0, width)
        val dy0 = drawRect[1].coerceIn(0, height)
        val dx1 = (drawRect[0] + drawRect[2]).coerceIn(dx0, width)
        val dy1 = (drawRect[1] + drawRect[3]).coerceIn(dy0, height)
        val dw = drawRect[2].coerceAtLeast(1)
        val dh = drawRect[3].coerceAtLeast(1)

        val effTintMode = tintModeState
        val tintCol = tintColorState
            ?: if (effTintMode == ImageTintMode.MONOCOLOR_AUTO_THEME && isMonoColorRgba(srcBytes, srcW, srcH)) {
                if (isDark) RgbaColor(222, 226, 230) else RgbaColor(33, 37, 41)
            } else {
                null
            }

        for (py in dy0 until dy1) {
            val v = (py - drawRect[1]).toFloat() / dh.toFloat()
            val sy = (v * srcH).toInt().coerceIn(0, srcH - 1)
            val dstRow = py * width
            val srcRow = sy * srcW * 4
            for (px in dx0 until dx1) {
                val u = (px - drawRect[0]).toFloat() / dw.toFloat()
                val sx = (u * srcW).toInt().coerceIn(0, srcW - 1)
                val sOff = srcRow + sx * 4
                var sr = srcBytes[sOff].toInt() and 0xFF
                var sg = srcBytes[sOff + 1].toInt() and 0xFF
                var sb = srcBytes[sOff + 2].toInt() and 0xFF
                var sa = srcBytes[sOff + 3].toInt() and 0xFF
                if (sa <= 0) continue

                if (tintCol != null) {
                    when (effTintMode) {
                        ImageTintMode.SRC_IN, ImageTintMode.MONOCOLOR_AUTO_THEME -> {
                            sr = tintCol.r; sg = tintCol.g; sb = tintCol.b
                            sa = (sa * tintCol.a + 127) / 255
                        }
                        ImageTintMode.MULTIPLY -> {
                            sr = (sr * tintCol.r + 127) / 255
                            sg = (sg * tintCol.g + 127) / 255
                            sb = (sb * tintCol.b + 127) / 255
                            sa = (sa * tintCol.a + 127) / 255
                        }
                        ImageTintMode.NONE -> Unit
                    }
                }
                val idx = dstRow + px
                if (sa >= 255) {
                    dstPixels[idx] = (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
                } else {
                    val dst = dstPixels[idx]
                    val dr = (dst ushr 16) and 0xFF
                    val dg = (dst ushr 8) and 0xFF
                    val db = dst and 0xFF
                    val invA = 255 - sa
                    val outR = (sr * sa + dr * invA + 127) / 255
                    val outG = (sg * sa + dg * invA + 127) / 255
                    val outB = (sb * sa + db * invA + 127) / 255
                    dstPixels[idx] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
                }
            }
        }

        val filter = cssFilterState
        if (filter != null && filter.hasActiveEffects) {
            Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
                filter = filter,
                argbPixels = dstPixels,
                bufferWidth = width,
                bufferHeight = height,
                regionX = 0,
                regionY = 0,
                regionWidth = width,
                regionHeight = height
            )
        }
        Win32StyledWidgetHelper.blitArgbArrayToHdc(hdc, width, height, dstPixels, premultiplied = false)
    }

    private fun isMonoColorRgba(bytes: ByteArray, w: Int, h: Int): Boolean {
        var refR = -1
        var refG = -1
        var refB = -1
        val limit = min(bytes.size, w * h * 4)
        var i = 0
        while (i + 3 < limit) {
            val a = bytes[i + 3].toInt() and 0xFF
            if (a > 24) {
                val r = bytes[i].toInt() and 0xFF
                val g = bytes[i + 1].toInt() and 0xFF
                val b = bytes[i + 2].toInt() and 0xFF
                if (refR < 0) {
                    refR = r; refG = g; refB = b
                } else if (kotlin.math.abs(r - refR) > 24 || kotlin.math.abs(g - refG) > 24 || kotlin.math.abs(b - refB) > 24) {
                    return false
                }
            }
            i += 4
        }
        return refR >= 0
    }

    private fun computeFitRect(cw: Int, ch: Int, sw: Int, sh: Int, fit: ObjectFit): IntArray {
        if (fit == ObjectFit.FILL || sw <= 0 || sh <= 0) {
            return intArrayOf(0, 0, cw, ch)
        }
        if (fit == ObjectFit.NONE) {
            return intArrayOf((cw - sw) / 2, (ch - sh) / 2, sw, sh)
        }
        val scaleX = cw.toFloat() / sw.toFloat()
        val scaleY = ch.toFloat() / sh.toFloat()
        val scale = when (fit) {
            ObjectFit.COVER -> max(scaleX, scaleY)
            ObjectFit.SCALE_DOWN -> min(1f, min(scaleX, scaleY))
            else -> min(scaleX, scaleY)
        }
        val dw = (sw * scale).roundToInt().coerceAtLeast(1)
        val dh = (sh * scale).roundToInt().coerceAtLeast(1)
        return intArrayOf((cw - dw) / 2, (ch - dh) / 2, dw, dh)
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val buf = loadedImageBuffer
        if (buf != null && buf.width > 0 && buf.height > 0) {
            return Size(buf.width, buf.height)
        }
        return Size(32, 32)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        Win32RetainedControlSupport.onLeafBoundsChanged(nativeWidget, rect)
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        Win32RetainedControlSupport.onVisibilityChanged(nativeWidget, visible)
    }

    override fun onNativeEnabledChanged(enabled: Boolean) {
        Win32RetainedControlSupport.onEnabledChanged(nativeWidget, enabled)
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        Win32RetainedControlSupport.onOpacityChanged(nativeWidget, opacity)
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        Win32RetainedControlSupport.onTooltipChanged(nativeWidget, tooltip)
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        Win32RetainedControlSupport.onCursorChanged(nativeWidget, cursor)
    }

    override fun onNativePointerEventsChanged(pointerEventsNone: Boolean) {
        Win32RetainedControlSupport.onPointerEventsChanged(nativeWidget, pointerEventsNone)
    }

    override fun onNativeZIndexChanged(zIndex: Int) {
        Win32RetainedControlSupport.onZIndexChanged(nativeWidget, zIndex)
    }

    override fun onNativeStyleSynced() {
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = true)
    }

    override fun dispose() {
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }
}
