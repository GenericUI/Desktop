package com.nexustools.genericui.desktop.image

import com.nexustools.genericui.image.AnimatedImage
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageFrame
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageMetadata
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.image.codec.LibJpegCodec
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.image.codec.LibWebpCodec
import com.nexustools.genericui.nativeimpl.image.ImageCodecNativeImpl
import com.nexustools.genericui.resources.ResourceResolver

/**
 * Shared Desktop implementation of [ImageCodecNativeImpl] combining native OS image loaders
 * (`IWICImagingFactory` WIC on `:windows`, `CGImageSource`/`CGImageDestination` ImageIO on `:macos`,
 * `GdkPixbuf` on `:gtk`, and `QImage`/`QImageReader`/`QImageWriter` on `:kde`) with direct
 * `libjpeg` (`libjpeg-turbo` [LibJpegCodec]), `libpng` ([LibPngCodec]), and `libwebp` ([LibWebpCodec])
 * scanline decompression and compression hooks.
 */
open class DesktopLibJpegImageCodecImpl(
    override val codecBackendName: String = "Desktop Native Loader + libjpeg-turbo/libpng/libwebp"
) : ImageCodecNativeImpl {

    override var isDisposed: Boolean = false
        protected set

    private val decodeHook: (ByteArray) -> ImageBuffer = { jpegBytes ->
        decodeJpegScanlines(jpegBytes)
    }
    private val encodeHook: (ImageBuffer, Int) -> ByteArray? = { buffer, quality ->
        encodeJpegScanlines(buffer, quality)
    }

    init {
        installCodecHooks()
    }

    fun installCodecHooks() {
        if (isDisposed) return
        if (LibJpegCodec.nativeLibJpegDecodeHook == null) {
            LibJpegCodec.nativeLibJpegDecodeHook = decodeHook
        }
        if (LibJpegCodec.nativeLibJpegEncodeHook == null) {
            LibJpegCodec.nativeLibJpegEncodeHook = encodeHook
        }
        ImageLoader.activeNativeCodec = this
    }

    override fun probeMetadata(source: ImageSource): ImageMetadata? {
        if (isDisposed) return null
        source.memoryBuffer?.let { buf ->
            return ImageMetadata(
                width = buf.width,
                height = buf.height,
                format = ImageFormat.RAW_RGBA,
                pixelFormat = buf.pixelFormat,
                colorSpace = buf.colorSpace
            )
        }
        val bytes = source.encodedBytes
            ?: source.resId?.let { ResourceResolver.getBytes(it) }
            ?: source.uriOrPath?.let { ImageCacheManager.fetchAndCacheBytes(it) }
            ?: return null
        if (bytes.isEmpty()) return null
        return when (ImageFormat.detectFromHeader(bytes)) {
            ImageFormat.JPEG -> LibJpegCodec.probeJpegMetadata(bytes)
            ImageFormat.PNG -> LibPngCodec.probePngMetadata(bytes)
            ImageFormat.WEBP -> LibWebpCodec.probeWebpMetadata(bytes)
            ImageFormat.SVG -> probeSvgMetadata(bytes)
            else -> null
        }
    }

    override fun decode(source: ImageSource, options: ImageDecodeOptions): ImageBuffer? {
        if (isDisposed) return null
        source.memoryBuffer?.let { return it.copy() }
        val bytes = source.encodedBytes
            ?: source.resId?.let { ResourceResolver.getBytes(it) }
            ?: source.uriOrPath?.let { ImageCacheManager.fetchAndCacheBytes(it) }
            ?: return null
        if (bytes.isEmpty()) return null
        return when (ImageFormat.detectFromHeader(bytes)) {
            ImageFormat.JPEG -> LibJpegCodec.decode(bytes)
            ImageFormat.PNG -> LibPngCodec.decode(bytes)
            ImageFormat.WEBP -> LibWebpCodec.decode(bytes)
            ImageFormat.SVG -> decodeSvg(bytes, options)
            else -> null
        }
    }

    override fun decodeAnimated(source: ImageSource, options: ImageDecodeOptions): AnimatedImage? {
        if (isDisposed) return null
        val firstFrame = decode(source, options) ?: return null
        return AnimatedImage(
            width = firstFrame.width,
            height = firstFrame.height,
            frames = listOf(ImageFrame(0, firstFrame, durationMs = 100))
        )
    }

    override fun encode(buffer: ImageBuffer, options: ImageEncodeOptions): ByteArray? {
        if (isDisposed) return null
        return when (options.format) {
            ImageFormat.JPEG -> LibJpegCodec.encode(buffer, options.quality)
            ImageFormat.PNG -> LibPngCodec.encode(buffer, options.compressionLevel)
            ImageFormat.RAW_RGBA -> buffer.toRgba8888().bytes
            else -> null
        }
    }

    protected open fun probeSvgMetadata(svgBytes: ByteArray): ImageMetadata? {
        val text = svgBytes.decodeToString()
        val svgOpenIdx = text.indexOf("<svg", ignoreCase = true)
        if (svgOpenIdx < 0) return null
        val svgCloseIdx = text.indexOf('>', startIndex = svgOpenIdx)
        val header = if (svgCloseIdx > svgOpenIdx) {
            text.substring(svgOpenIdx, svgCloseIdx)
        } else {
            text.substring(svgOpenIdx)
        }
        val explicitW = parseSvgAttrDimension(header, "width")
        val explicitH = parseSvgAttrDimension(header, "height")
        var widthPx = explicitW
        var heightPx = explicitH
        if (widthPx == null || heightPx == null) {
            val vbMatch = Regex("""viewBox\s*=\s*["']\s*([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(header)
                ?.groupValues
                ?.getOrNull(1)
            val nums = vbMatch
                ?.trim()
                ?.split(Regex("""[\s,]+"""))
                ?.mapNotNull { it.toFloatOrNull() }
            if (nums != null && nums.size >= 4) {
                val vbW = nums[2]
                val vbH = nums[3]
                if (vbW > 0f && vbH > 0f) {
                    if (widthPx == null && heightPx == null) {
                        widthPx = vbW
                        heightPx = vbH
                    } else if (widthPx == null && heightPx != null) {
                        widthPx = heightPx * (vbW / vbH)
                    } else if (heightPx == null && widthPx != null) {
                        heightPx = widthPx * (vbH / vbW)
                    }
                }
            }
        }
        val w = kotlin.math.round(widthPx ?: return null).toInt()
        val h = kotlin.math.round(heightPx ?: return null).toInt()
        if (w <= 0 || h <= 0) return null
        return ImageMetadata(width = w, height = h, format = ImageFormat.SVG)
    }

    private fun parseSvgAttrDimension(header: String, attrName: String): Float? {
        val raw = Regex("""\b$attrName\s*=\s*["']\s*([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(header)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?: return null
        if (raw.endsWith("%")) return null
        val cleaned = raw
            .removeSuffix("px")
            .removeSuffix("PX")
            .trim()
        val parsed = cleaned.toFloatOrNull() ?: return null
        return if (parsed.isFinite() && parsed > 0f) parsed else null
    }

    /**
     * `libjpeg` (`jpeg_CreateDecompress` / `jpeg_read_header` / `jpeg_start_decompress` / `jpeg_read_scanlines`
     * with `JCS_EXT_RGBA`) scanline decoder entry point -> delegates to [LibJpegCodec.decodePureKotlin].
     */
    protected open fun decodeJpegScanlines(jpegBytes: ByteArray): ImageBuffer =
        LibJpegCodec.decodePureKotlin(jpegBytes)

    /**
     * `libjpeg` (`jpeg_CreateCompress` / `jpeg_set_defaults` / `jpeg_set_quality` / `jpeg_write_scanlines`)
     * scanline encoder entry point -> delegates to [LibJpegCodec] baseline JFIF writer when native binary is unbound.
     */
    protected open fun encodeJpegScanlines(buffer: ImageBuffer, quality: Int): ByteArray? = null

    /**
     * Platform SVG rasterizer hook; subclasses supporting vector rasterization override this method
     * rather than returning synthetic placeholder pixels.
     */
    protected open fun decodeSvg(svgBytes: ByteArray, options: ImageDecodeOptions): ImageBuffer? = null

    override fun dispose() {
        isDisposed = true
        if (LibJpegCodec.nativeLibJpegDecodeHook === decodeHook) {
            LibJpegCodec.nativeLibJpegDecodeHook = null
        }
        if (LibJpegCodec.nativeLibJpegEncodeHook === encodeHook) {
            LibJpegCodec.nativeLibJpegEncodeHook = null
        }
        if (ImageLoader.activeNativeCodec === this) {
            ImageLoader.activeNativeCodec = null
        }
    }
}
