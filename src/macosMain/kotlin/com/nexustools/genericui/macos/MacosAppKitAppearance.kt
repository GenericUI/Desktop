@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.apple.AppleImageIoCodecNativeImpl
import com.nexustools.genericui.apple.AppleSvgCoreGraphicsRasterizer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.res.DrawableResource
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssResolveContext
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.AppKit.NSApplication
import platform.AppKit.NSBaselineOffsetAttributeName
import platform.AppKit.NSColor
import platform.AppKit.NSFont
import platform.AppKit.NSFontAttributeName
import platform.AppKit.NSFontManager
import platform.AppKit.NSFontWeightBold
import platform.AppKit.NSFontWeightLight
import platform.AppKit.NSFontWeightMedium
import platform.AppKit.NSFontWeightRegular
import platform.AppKit.NSFontWeightSemibold
import platform.AppKit.NSFontWeightThin
import platform.AppKit.NSForegroundColorAttributeName
import platform.AppKit.NSImage
import platform.AppKit.NSItalicFontMask
import platform.AppKit.NSKernAttributeName
import platform.AppKit.NSLineBreakByWordWrapping
import platform.AppKit.NSLineBreakMode
import platform.AppKit.NSMutableParagraphStyle
import platform.AppKit.NSParagraphStyleAttributeName
import platform.AppKit.NSStrikethroughStyleAttributeName
import platform.AppKit.NSTextAlignment
import platform.AppKit.NSTextAlignmentCenter
import platform.AppKit.NSTextAlignmentLeft
import platform.AppKit.NSTextAlignmentRight
import platform.AppKit.NSUnderlineStyleAttributeName
import platform.AppKit.NSUnderlineStyleSingle
import platform.AppKit.appearance
import platform.AppKit.effectiveAppearance
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGBitmapContextGetData
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGImageRetain
import platform.CoreGraphics.CGSizeMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.Foundation.NSAttributedString
import platform.Foundation.NSData
import platform.Foundation.NSMakeRange
import platform.Foundation.NSMutableAttributedString
import platform.Foundation.NSNumber
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.numberWithDouble
import platform.Foundation.numberWithInteger
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.abs
import kotlin.math.roundToInt

internal object MacosAppKitAppearance {

    private data class DecodedBufferKey(
        val source: String,
        val desiredWidth: Int,
        val desiredHeight: Int,
        val tableId: Int
    )

    private data class NsImageCacheKey(
        val spec: String,
        val desiredPx: Int,
        val tintColor: RgbaColor?,
        val templateIfMonochrome: Boolean,
        val tableId: Int
    )

    private class CachedNsImageEntry(
        val image: NSImage,
        val sourceBuffer: ImageBuffer?
    )

    private class CgImageCacheKey(
        val buffer: ImageBuffer,
        val tintColor: RgbaColor?
    ) {
        override fun equals(other: Any?): Boolean =
            other is CgImageCacheKey && buffer === other.buffer && tintColor == other.tintColor

        override fun hashCode(): Int =
            ((buffer.width * 31 + buffer.height) * 31 + buffer.pixelFormat.ordinal) * 31 + (tintColor?.hashCode() ?: 0)
    }

    private class ImmutableBufferRef(val buffer: ImageBuffer) {
        override fun equals(other: Any?): Boolean = other is ImmutableBufferRef && buffer === other.buffer
        override fun hashCode(): Int = (buffer.width * 31 + buffer.height) * 31 + buffer.bytes.size
    }

    private const val MAX_DECODED_BUFFER_CACHE_SIZE = 256
    private const val MAX_NS_IMAGE_CACHE_SIZE = 512
    private const val MAX_CG_IMAGE_CACHE_SIZE = 256

    private val imageCodec by lazy { AppleImageIoCodecNativeImpl() }
    private val cacheLock = PlatformReentrantLock()
    private val decodedBufferCache = LinkedHashMap<DecodedBufferKey, ImageBuffer>()
    private val immutableDecodedBuffers = HashSet<ImmutableBufferRef>()
    private val nsImageCache = LinkedHashMap<NsImageCacheKey, CachedNsImageEntry>()
    private val cgImageCache = LinkedHashMap<CgImageCacheKey, CGImageRef>()

    fun isDarkTheme(widget: DesktopNativeWidget? = null): Boolean {
        var cur = widget
        while (cur != null) {
            when (cur.cachedThemeOverride) {
                1.toByte() -> return true
                2.toByte() -> return false
            }
            cur = cur.parentWidget
        }
        when (com.nexustools.genericui.component.shell.Application.current?.getResolvedTheme()) {
            com.nexustools.genericui.enums.ui.ThemeMode.DARK -> return true
            com.nexustools.genericui.enums.ui.ThemeMode.LIGHT -> return false
            else -> Unit
        }
        val sharedApp = NSApplication.sharedApplication
        val appearanceName = sharedApp.appearance()?.name ?: sharedApp.effectiveAppearance.name ?: return true
        return appearanceName.contains("Dark", ignoreCase = true)
    }

    fun toNsColor(color: RgbaColor): NSColor =
        NSColor.colorWithRed(
            red = color.r / 255.0,
            green = color.g / 255.0,
            blue = color.b / 255.0,
            alpha = color.a / 255.0
        )

    fun toRgbaColor(color: NSColor): RgbaColor {
        val srgb = color.colorUsingColorSpace(platform.AppKit.NSColorSpace.sRGBColorSpace) ?: color
        val r = (srgb.redComponent * 255.0).roundToInt().coerceIn(0, 255)
        val g = (srgb.greenComponent * 255.0).roundToInt().coerceIn(0, 255)
        val b = (srgb.blueComponent * 255.0).roundToInt().coerceIn(0, 255)
        val a = (srgb.alphaComponent * 255.0).roundToInt().coerceIn(0, 255)
        return RgbaColor(r, g, b, a)
    }

    fun resolveFont(
        style: ComputedStyle?,
        snapshot: BootstrapStyleSnapshot? = null,
        defaultSizePt: Double = 13.0,
        defaultBold: Boolean = false,
        viewportWidthPx: Float = 1280f,
        viewportHeightPx: Float = 800f
    ): NSFont {
        val cssCtx = CssResolveContext(
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx
        )
        val px = style?.fontSize?.resolvePx(cssCtx)?.toDouble()
            ?: when (snapshot?.size) {
                com.nexustools.genericui.enums.bootstrap.BootstrapSize.SM -> 12.0
                com.nexustools.genericui.enums.bootstrap.BootstrapSize.LG -> 16.0
                else -> defaultSizePt
            }
        val numericWeight = style?.fontWeightNumeric
        val bold = defaultBold || (numericWeight != null && numericWeight >= 600)
        val weightFloat = when {
            numericWeight != null && numericWeight >= 700 -> NSFontWeightBold
            numericWeight != null && numericWeight >= 600 -> NSFontWeightSemibold
            numericWeight != null && numericWeight >= 500 -> NSFontWeightMedium
            numericWeight != null && numericWeight <= 200 -> NSFontWeightThin
            numericWeight != null && numericWeight <= 300 -> NSFontWeightLight
            bold -> NSFontWeightSemibold
            else -> NSFontWeightRegular
        }
        val familyName = style?.fontFamily?.resolvedPrimaryName()
        var font = if (!familyName.isNullOrEmpty() &&
            !familyName.equals("system-ui", ignoreCase = true) &&
            !familyName.equals("sans-serif", ignoreCase = true) &&
            !familyName.equals("-apple-system", ignoreCase = true)
        ) {
            if (familyName.equals("monospace", ignoreCase = true) || familyName.equals("ui-monospace", ignoreCase = true)) {
                NSFont.monospacedSystemFontOfSize(px, weight = weightFloat)
            } else {
                NSFont.fontWithName(familyName, size = px) ?: NSFont.systemFontOfSize(px, weight = weightFloat)
            }
        } else {
            NSFont.systemFontOfSize(px, weight = weightFloat)
        }
        if (style?.fontStyle?.cssValue?.equals("italic", ignoreCase = true) == true) {
            font = NSFontManager.sharedFontManager().convertFont(font, toHaveTrait = NSItalicFontMask)
        }
        return font
    }

    fun resolveAlignment(style: ComputedStyle?, defaultAlignment: NSTextAlignment = NSTextAlignmentLeft): NSTextAlignment {
        val align = style?.textAlign?.name?.lowercase() ?: return defaultAlignment
        return when (align) {
            "center" -> NSTextAlignmentCenter
            "right", "end" -> NSTextAlignmentRight
            else -> NSTextAlignmentLeft
        }
    }

    fun buildAttributedString(
        text: String,
        style: ComputedStyle?,
        textColor: RgbaColor?,
        defaultFont: NSFont,
        alignment: NSTextAlignment = NSTextAlignmentLeft,
        underline: Boolean = false,
        strikethrough: Boolean = false,
        applyLineHeight: Boolean = true,
        applyHalfLeadingBaselineOffset: Boolean = true,
        lineBreakMode: NSLineBreakMode = NSLineBreakByWordWrapping,
        viewportWidthPx: Float = 1280f,
        viewportHeightPx: Float = 800f
    ): NSAttributedString {
        val cssCtx = CssResolveContext(
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx
        )
        val attrs = mutableMapOf<Any?, Any?>()
        attrs[NSFontAttributeName] = defaultFont
        if (textColor != null) {
            attrs[NSForegroundColorAttributeName] = toNsColor(textColor)
        }
        val deco = style?.textDecoration?.cssValue?.lowercase().orEmpty()
        if (underline || "underline" in deco) {
            attrs[NSUnderlineStyleAttributeName] = NSNumber.numberWithInteger(NSUnderlineStyleSingle.toLong())
        }
        if (strikethrough || "line-through" in deco) {
            attrs[NSStrikethroughStyleAttributeName] = NSNumber.numberWithInteger(NSUnderlineStyleSingle.toLong())
        }
        val fontSizePx = style?.fontSize?.resolvePx(cssCtx) ?: defaultFont.pointSize.toFloat()
        val pStyle = NSMutableParagraphStyle()
        pStyle.setAlignment(alignment)
        pStyle.setLineBreakMode(lineBreakMode)
        if (applyLineHeight) {
            style?.lineHeight?.resolveLineHeightPx(
                CssResolveContext(
                    referenceBasisPx = fontSizePx,
                    parentFontSizePx = fontSizePx,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx
                )
            )?.let { lh ->
                if (lh > 0f) {
                    pStyle.setMinimumLineHeight(lh.toDouble())
                    pStyle.setMaximumLineHeight(lh.toDouble())
                    if (applyHalfLeadingBaselineOffset) {
                        val naturalLineHeight = defaultFont.ascender - defaultFont.descender + defaultFont.leading
                        val extraLeading = lh.toDouble() - naturalLineHeight
                        if (extraLeading > 0.0) {
                            attrs[NSBaselineOffsetAttributeName] = NSNumber.numberWithDouble(extraLeading * 0.5)
                        }
                    }
                }
            }
        }
        attrs[NSParagraphStyleAttributeName] = pStyle
        val attrString = NSMutableAttributedString.create(string = text, attributes = attrs)
        val kernPx = style?.letterSpacing?.resolvePx(referencePx = fontSizePx, parentFontSizePx = fontSizePx)
        if (kernPx != null && kernPx != 0f && text.length > 1) {
            attrString.setAttributes(
                attrs + (NSKernAttributeName to NSNumber.numberWithDouble(kernPx.toDouble())),
                range = NSMakeRange(0uL, (text.length - 1).toULong())
            )
        }
        return attrString
    }

    /**
     * Converts any supported [ImageBuffer] into a retained `+1` CoreGraphics [CGImageRef]
     * using premultiplied big-endian RGBA (`kCGBitmapByteOrder32Big`). Caller must release
     * the returned image via `CGImageRelease`.
     */
    fun createCgImageFromBuffer(
        buffer: ImageBuffer,
        tintColor: RgbaColor? = null
    ): CGImageRef? {
        val w = buffer.width
        val h = buffer.height
        if (w <= 0 || h <= 0) return null

        val isImmutable = cacheLock.withLock { ImmutableBufferRef(buffer) in immutableDecodedBuffers }
        val cgKey = if (isImmutable) CgImageCacheKey(buffer, tintColor) else null
        if (cgKey != null) {
            cacheLock.withLock {
                val cached = cgImageCache[cgKey]
                if (cached != null) {
                    cgImageCache.remove(cgKey)
                    cgImageCache[cgKey] = cached
                    return CGImageRetain(cached)
                }
            }
        }

        val colorSpace = CGColorSpaceCreateDeviceRGB() ?: return null
        val bitmapInfo = kCGBitmapByteOrder32Big or CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value
        val ctx = CGBitmapContextCreate(
            data = null,
            width = w.toULong(),
            height = h.toULong(),
            bitsPerComponent = 8uL,
            bytesPerRow = (w * 4).toULong(),
            space = colorSpace,
            bitmapInfo = bitmapInfo
        )
        CGColorSpaceRelease(colorSpace)
        ctx ?: return null

        val created = try {
            val rawPtr = CGBitmapContextGetData(ctx)?.reinterpret<ByteVar>() ?: return null
            writeBufferAsPremulRgba(buffer, rawPtr, tintColor)
            CGBitmapContextCreateImage(ctx)
        } finally {
            CGContextRelease(ctx)
        }
        if (created != null && cgKey != null) {
            cacheLock.withLock {
                val evicted = if (cgImageCache.size >= MAX_CG_IMAGE_CACHE_SIZE) {
                    val firstKey = cgImageCache.keys.firstOrNull()
                    if (firstKey != null) cgImageCache.remove(firstKey) else null
                } else {
                    null
                }
                cgImageCache.remove(cgKey)?.let { CGImageRelease(it) }
                cgImageCache[cgKey] = CGImageRetain(created)!!
                if (evicted != null) CGImageRelease(evicted)
            }
        }
        return created
    }

    private fun isLikelyMonochromeBuffer(buffer: ImageBuffer): Boolean {
        if (buffer.pixelFormat == PixelFormat.GRAY_8 || buffer.pixelFormat == PixelFormat.GRAY_ALPHA_88) {
            return true
        }
        if (buffer.pixelFormat != PixelFormat.RGBA_8888 && buffer.pixelFormat != PixelFormat.BGRA_8888) {
            return false
        }
        val bytes = buffer.bytes
        val pxCount = buffer.width * buffer.height
        val step = maxOf(1, pxCount / 256)
        var opaqueSamples = 0
        var refR = -1
        var refG = -1
        var refB = -1
        var uniformOrGrayCount = 0
        var i = 0
        while (i < pxCount) {
            val o = i * 4
            if (o + 3 >= bytes.size) break
            val a = bytes[o + 3].toInt() and 0xFF
            if (a >= 16) {
                opaqueSamples++
                val c0 = bytes[o].toInt() and 0xFF
                val c1 = bytes[o + 1].toInt() and 0xFF
                val c2 = bytes[o + 2].toInt() and 0xFF
                if (refR < 0) {
                    refR = c0; refG = c1; refB = c2
                }
                val isGray = maxOf(abs(c0 - c1), abs(c1 - c2), abs(c0 - c2)) <= 20
                val matchesRefHue = maxOf(abs(c0 - refR), abs(c1 - refG), abs(c2 - refB)) <= 28
                if (isGray || matchesRefHue) {
                    uniformOrGrayCount++
                }
            }
            i += step
        }
        return opaqueSamples > 0 && uniformOrGrayCount * 10 >= opaqueSamples * 9
    }

    private fun writeBufferAsPremulRgba(
        buffer: ImageBuffer,
        dst: kotlinx.cinterop.CPointer<ByteVar>,
        tintColor: RgbaColor?
    ) {
        val src = buffer.bytes
        val pxCount = buffer.width * buffer.height
        if (pxCount <= 0) return
        val out = ByteArray(pxCount * 4)

        if (tintColor != null) {
            val tintR = tintColor.r
            val tintG = tintColor.g
            val tintB = tintColor.b
            val tintA = tintColor.a
            when (buffer.pixelFormat) {
                PixelFormat.RGBA_8888, PixelFormat.BGRA_8888 -> {
                    for (i in 0 until pxCount) {
                        val o = i * 4
                        val rawA = if (o + 3 < src.size) src[o + 3].toInt() and 0xFF else 255
                        val a = (rawA * tintA + 127) / 255
                        out[o] = (if (a == 255) tintR else (tintR * a + 127) / 255).toByte()
                        out[o + 1] = (if (a == 255) tintG else (tintG * a + 127) / 255).toByte()
                        out[o + 2] = (if (a == 255) tintB else (tintB * a + 127) / 255).toByte()
                        out[o + 3] = a.toByte()
                    }
                }
                PixelFormat.RGB_888, PixelFormat.GRAY_8 -> {
                    val pr = if (tintA == 255) tintR else (tintR * tintA + 127) / 255
                    val pg = if (tintA == 255) tintG else (tintG * tintA + 127) / 255
                    val pb = if (tintA == 255) tintB else (tintB * tintA + 127) / 255
                    val prB = pr.toByte()
                    val pgB = pg.toByte()
                    val pbB = pb.toByte()
                    val aB = tintA.toByte()
                    for (i in 0 until pxCount) {
                        val dstOff = i * 4
                        out[dstOff] = prB
                        out[dstOff + 1] = pgB
                        out[dstOff + 2] = pbB
                        out[dstOff + 3] = aB
                    }
                }
                PixelFormat.GRAY_ALPHA_88 -> {
                    for (i in 0 until pxCount) {
                        val o = i * 2
                        val rawA = if (o + 1 < src.size) src[o + 1].toInt() and 0xFF else 255
                        val a = (rawA * tintA + 127) / 255
                        val dstOff = i * 4
                        out[dstOff] = (if (a == 255) tintR else (tintR * a + 127) / 255).toByte()
                        out[dstOff + 1] = (if (a == 255) tintG else (tintG * a + 127) / 255).toByte()
                        out[dstOff + 2] = (if (a == 255) tintB else (tintB * a + 127) / 255).toByte()
                        out[dstOff + 3] = a.toByte()
                    }
                }
                PixelFormat.RGBA_F16, PixelFormat.RGBA_F32 -> {
                    val a = (0 * tintA + 127) / 255
                    if (a != 0) {
                        val prB = ((tintR * a + 127) / 255).toByte()
                        val pgB = ((tintG * a + 127) / 255).toByte()
                        val pbB = ((tintB * a + 127) / 255).toByte()
                        val aB = a.toByte()
                        for (i in 0 until pxCount) {
                            val dstOff = i * 4
                            out[dstOff] = prB
                            out[dstOff + 1] = pgB
                            out[dstOff + 2] = pbB
                            out[dstOff + 3] = aB
                        }
                    }
                }
            }
        } else {
            when (buffer.pixelFormat) {
                PixelFormat.RGBA_8888 -> {
                    for (i in 0 until pxCount) {
                        val o = i * 4
                        if (o + 3 < src.size) {
                            val a = src[o + 3].toInt() and 0xFF
                            if (a == 255) {
                                out[o] = src[o]
                                out[o + 1] = src[o + 1]
                                out[o + 2] = src[o + 2]
                                out[o + 3] = (-1).toByte()
                            } else if (a > 0) {
                                val r = src[o].toInt() and 0xFF
                                val g = src[o + 1].toInt() and 0xFF
                                val b = src[o + 2].toInt() and 0xFF
                                out[o] = ((r * a + 127) / 255).toByte()
                                out[o + 1] = ((g * a + 127) / 255).toByte()
                                out[o + 2] = ((b * a + 127) / 255).toByte()
                                out[o + 3] = a.toByte()
                            }
                        } else {
                            out[o + 3] = (-1).toByte()
                        }
                    }
                }
                PixelFormat.BGRA_8888 -> {
                    for (i in 0 until pxCount) {
                        val o = i * 4
                        if (o + 3 < src.size) {
                            val a = src[o + 3].toInt() and 0xFF
                            if (a == 255) {
                                out[o] = src[o + 2]
                                out[o + 1] = src[o + 1]
                                out[o + 2] = src[o]
                                out[o + 3] = (-1).toByte()
                            } else if (a > 0) {
                                val b = src[o].toInt() and 0xFF
                                val g = src[o + 1].toInt() and 0xFF
                                val r = src[o + 2].toInt() and 0xFF
                                out[o] = ((r * a + 127) / 255).toByte()
                                out[o + 1] = ((g * a + 127) / 255).toByte()
                                out[o + 2] = ((b * a + 127) / 255).toByte()
                                out[o + 3] = a.toByte()
                            }
                        } else {
                            out[o + 3] = (-1).toByte()
                        }
                    }
                }
                PixelFormat.RGB_888 -> {
                    for (i in 0 until pxCount) {
                        val o = i * 3
                        val dstOff = i * 4
                        if (o + 2 < src.size) {
                            out[dstOff] = src[o]
                            out[dstOff + 1] = src[o + 1]
                            out[dstOff + 2] = src[o + 2]
                        }
                        out[dstOff + 3] = (-1).toByte()
                    }
                }
                PixelFormat.GRAY_8 -> {
                    for (i in 0 until pxCount) {
                        val vB = if (i < src.size) src[i] else 0
                        val dstOff = i * 4
                        out[dstOff] = vB
                        out[dstOff + 1] = vB
                        out[dstOff + 2] = vB
                        out[dstOff + 3] = (-1).toByte()
                    }
                }
                PixelFormat.GRAY_ALPHA_88 -> {
                    for (i in 0 until pxCount) {
                        val o = i * 2
                        val dstOff = i * 4
                        if (o + 1 < src.size) {
                            val v = src[o].toInt() and 0xFF
                            val a = src[o + 1].toInt() and 0xFF
                            val pv = (if (a == 255) v else (v * a + 127) / 255).toByte()
                            out[dstOff] = pv
                            out[dstOff + 1] = pv
                            out[dstOff + 2] = pv
                            out[dstOff + 3] = a.toByte()
                        } else {
                            out[dstOff + 3] = (-1).toByte()
                        }
                    }
                }
                PixelFormat.RGBA_F16, PixelFormat.RGBA_F32 -> {
                    // Fallback black transparent when non-8bit buffer reaches CG raster (`out` already zeroed)
                }
            }
        }

        out.usePinned { pinned ->
            platform.posix.memcpy(dst, pinned.addressOf(0), out.size.toULong())
        }
    }

    fun resolveNsImage(
        spec: String?,
        desiredPx: Int = 20,
        tintColor: RgbaColor? = null,
        templateIfMonochrome: Boolean = false
    ): NSImage? {
        if (spec.isNullOrBlank()) return null
        val trimmed = spec.trim()
        val isMemory = trimmed.startsWith("memory://", ignoreCase = true)
        val tableId = if (isMemory) 0 else Resources.activeTable.hashCode()
        val cacheKey = NsImageCacheKey(
            spec = trimmed,
            desiredPx = desiredPx,
            tintColor = tintColor,
            templateIfMonochrome = templateIfMonochrome,
            tableId = tableId
        )

        val memBuf = if (isMemory) ImageLoader.resolveMemoryBuffer(trimmed) else null
        cacheLock.withLock {
            val cached = nsImageCache[cacheKey]
            if (cached != null && (!isMemory || cached.sourceBuffer === memBuf)) {
                nsImageCache.remove(cacheKey)
                nsImageCache[cacheKey] = cached
                return cached.image
            }
        }

        val buffer = if (isMemory) memBuf else decodeSourceToImageBuffer(trimmed, desiredPx, desiredPx)
        var resolvedImg: NSImage? = buffer?.let {
            bufferToNsImage(it, desiredPx, tintColor, templateIfMonochrome)
        }
        if (resolvedImg == null) {
            val sfName = trimmed.removePrefix("sf://").removePrefix("symbol://")
            if (!trimmed.contains('/') && !trimmed.contains('<')) {
                val sfImg = NSImage.imageWithSystemSymbolName(sfName, accessibilityDescription = null)
                if (sfImg != null) {
                    if (templateIfMonochrome) sfImg.setTemplate(true)
                    resolvedImg = sfImg
                }
            }
        }
        if (resolvedImg != null) {
            cacheLock.withLock {
                nsImageCache.remove(cacheKey)
                nsImageCache[cacheKey] = CachedNsImageEntry(resolvedImg, if (isMemory) buffer else null)
                if (nsImageCache.size > MAX_NS_IMAGE_CACHE_SIZE) {
                    nsImageCache.keys.firstOrNull()?.let { nsImageCache.remove(it) }
                }
            }
        }
        return resolvedImg
    }

    fun resolveNsImage(
        resId: ResourceID?,
        desiredPx: Int = 20,
        tintColor: RgbaColor? = null,
        templateIfMonochrome: Boolean = false
    ): NSImage? {
        if (resId == null) return null
        val tableId = Resources.activeTable.hashCode()
        val cacheKey = NsImageCacheKey(
            spec = "resId:${resId.id}:${resId.canonicalRelativePath}",
            desiredPx = desiredPx,
            tintColor = tintColor,
            templateIfMonochrome = templateIfMonochrome,
            tableId = tableId
        )
        cacheLock.withLock {
            val cached = nsImageCache[cacheKey]
            if (cached != null) {
                nsImageCache.remove(cacheKey)
                nsImageCache[cacheKey] = cached
                return cached.image
            }
        }
        val buffer = decodeResourceToImageBuffer(
            resId = resId,
            options = ImageDecodeOptions(
                targetWidth = desiredPx,
                targetHeight = desiredPx,
                preferredPixelFormat = PixelFormat.RGBA_8888,
                antialiasing = true
            )
        )
        val resolvedImg = buffer?.let {
            bufferToNsImage(it, desiredPx, tintColor, templateIfMonochrome)
        } ?: return null
        cacheLock.withLock {
            nsImageCache.remove(cacheKey)
            nsImageCache[cacheKey] = CachedNsImageEntry(resolvedImg, null)
            if (nsImageCache.size > MAX_NS_IMAGE_CACHE_SIZE) {
                nsImageCache.keys.firstOrNull()?.let { nsImageCache.remove(it) }
            }
        }
        return resolvedImg
    }

    internal fun toMonochromeAlphaMask(buffer: ImageBuffer): ImageBuffer {
        val rgba = buffer.asRgba8888()
        val src = rgba.bytes
        val out = ByteArray(src.size)
        var i = 0
        while (i + 3 < src.size) {
            val a = src[i + 3].toInt() and 0xFF
            out[i] = 0
            out[i + 1] = 0
            out[i + 2] = 0
            out[i + 3] = a.toByte()
            i += 4
        }
        return ImageBuffer(rgba.width, rgba.height, PixelFormat.RGBA_8888, rgba.colorSpace, out)
    }

    private fun bufferToNsImage(
        buffer: ImageBuffer,
        desiredPx: Int,
        tintColor: RgbaColor?,
        templateIfMonochrome: Boolean
    ): NSImage? {
        val isTemplate = templateIfMonochrome && tintColor == null && isLikelyMonochromeBuffer(buffer)
        val effectiveBuffer = if (isTemplate) toMonochromeAlphaMask(buffer) else buffer
        val cgImage = createCgImageFromBuffer(effectiveBuffer, tintColor = tintColor) ?: return null
        return try {
            val img = NSImage(cGImage = cgImage, size = CGSizeMake(desiredPx.toDouble(), desiredPx.toDouble()))
            if (isTemplate) {
                img.setTemplate(true)
            }
            img
        } finally {
            CGImageRelease(cgImage)
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun decodeSourceToImageBuffer(
        source: String?,
        desiredWidth: Int? = null,
        desiredHeight: Int? = null
    ): ImageBuffer? {
        if (source.isNullOrBlank()) return null
        val trimmed = source.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return null
        }
        if (trimmed.startsWith("memory://", ignoreCase = true)) {
            return ImageLoader.resolveMemoryBuffer(trimmed)
        }

        val normW = desiredWidth?.takeIf { it > 0 } ?: 0
        val normH = desiredHeight?.takeIf { it > 0 } ?: 0
        val cacheKey = DecodedBufferKey(
            source = trimmed,
            desiredWidth = normW,
            desiredHeight = normH,
            tableId = Resources.activeTable.hashCode()
        )
        cacheLock.withLock {
            val cached = decodedBufferCache[cacheKey]
            if (cached != null) {
                decodedBufferCache.remove(cacheKey)
                decodedBufferCache[cacheKey] = cached
                return cached
            }
        }

        val options = ImageDecodeOptions(
            targetWidth = normW.takeIf { it > 0 },
            targetHeight = normH.takeIf { it > 0 },
            preferredPixelFormat = PixelFormat.RGBA_8888
        )

        val decoded: ImageBuffer? = when {
            trimmed.startsWith("<svg", ignoreCase = true) || trimmed.startsWith("<?xml", ignoreCase = true) -> {
                AppleSvgCoreGraphicsRasterizer.rasterize(trimmed.encodeToByteArray(), options)
            }
            trimmed.startsWith("data:", ignoreCase = true) -> {
                val comma = trimmed.indexOf(',')
                if (comma > 0) {
                    val header = trimmed.substring(0, comma).lowercase()
                    val payload = trimmed.substring(comma + 1)
                    val bytes = if (";base64" in header) {
                        try {
                            Base64.decode(payload)
                        } catch (_: IllegalArgumentException) {
                            return null
                        }
                    } else {
                        decodePercentEncoded(payload).encodeToByteArray()
                    }
                    if ("svg" in header) {
                        AppleSvgCoreGraphicsRasterizer.rasterize(bytes, options)
                    } else {
                        decodeImageBytes(bytes, options)
                    }
                } else {
                    null
                }
            }
            else -> {
                val bytes = resolveResourceOrFileBytes(trimmed) ?: return null
                if (AppleSvgCoreGraphicsRasterizer.probeDimensions(bytes) != null) {
                    AppleSvgCoreGraphicsRasterizer.rasterize(bytes, options)
                } else {
                    decodeImageBytes(bytes, options)
                }
            }
        }
        if (decoded != null) {
            cacheDecodedBuffer(cacheKey, decoded)
        }
        return decoded
    }

    private fun cacheDecodedBuffer(cacheKey: DecodedBufferKey, decoded: ImageBuffer) {
        cacheLock.withLock {
            immutableDecodedBuffers.add(ImmutableBufferRef(decoded))
            decodedBufferCache.remove(cacheKey)
            decodedBufferCache[cacheKey] = decoded
            if (decodedBufferCache.size > MAX_DECODED_BUFFER_CACHE_SIZE) {
                val removedKey = decodedBufferCache.keys.firstOrNull()
                val removedBuf = removedKey?.let { decodedBufferCache.remove(it) }
                if (removedBuf != null && decodedBufferCache.values.none { it === removedBuf }) {
                    immutableDecodedBuffers.remove(ImmutableBufferRef(removedBuf))
                }
            }
        }
    }

    private fun resolveBytesForResource(resId: ResourceID): ByteArray? {
        ResourceResolver.getBytes(resId)?.takeIf { it.isNotEmpty() }?.let { return it }
        val resolver = MacosResourceResolverImpl()
        try {
            resolver.resolveBytes(resId)?.takeIf { it.isNotEmpty() }?.let { return it }
        } finally {
            resolver.dispose()
        }
        resId.relativePath.takeIf { it.isNotBlank() }?.let { rel ->
            resolveResourceOrFileBytes(rel)?.let { return it }
        }
        return resolveResourceOrFileBytes(resId.canonicalRelativePath)
    }

    fun decodeDrawableToBuffer(drawable: DrawableResource): ImageBuffer? =
        decodeResourceToImageBuffer(drawable.resId, ImageDecodeOptions(preferredPixelFormat = PixelFormat.RGBA_8888))

    fun decodeResourceToImageBuffer(
        resId: ResourceID,
        options: ImageDecodeOptions = ImageDecodeOptions(preferredPixelFormat = PixelFormat.RGBA_8888)
    ): ImageBuffer? {
        val normW = options.targetWidth?.takeIf { it > 0 } ?: 0
        val normH = options.targetHeight?.takeIf { it > 0 } ?: 0
        val cacheKey = DecodedBufferKey(
            source = "resId:${resId.id}:${resId.canonicalRelativePath}:${options.preferredPixelFormat.name}:${options.antialiasing}",
            desiredWidth = normW,
            desiredHeight = normH,
            tableId = Resources.activeTable.hashCode()
        )
        cacheLock.withLock {
            val cached = decodedBufferCache[cacheKey]
            if (cached != null) {
                decodedBufferCache.remove(cacheKey)
                decodedBufferCache[cacheKey] = cached
                return cached
            }
        }
        val rawBytes = resolveBytesForResource(resId) ?: return null
        val decoded = if (AppleSvgCoreGraphicsRasterizer.probeDimensions(rawBytes) != null) {
            AppleSvgCoreGraphicsRasterizer.rasterize(rawBytes, options)
        } else {
            decodeImageBytes(rawBytes, options)
        }
        if (decoded != null) {
            cacheDecodedBuffer(cacheKey, decoded)
        }
        return decoded
    }

    private fun resolveResourceOrFileBytes(spec: String): ByteArray? {
        val createdFactoryResolver = GenericUI.activeFactory?.createResourceResolver()
        val resolver = (createdFactoryResolver as? MacosResourceResolverImpl) ?: MacosResourceResolverImpl()
        try {
            resolver.parseEmbeddedResourceKey(spec)?.let { (group, key) ->
                resolver.lookupEmbeddedResourceBytes(group, key)?.takeIf { it.isNotEmpty() }?.let { return it }
            }
            resolver.lookupEmbeddedAppBytes(spec)?.takeIf { it.isNotEmpty() }?.let { return it }
        } finally {
            if (createdFactoryResolver != null && createdFactoryResolver !== resolver) {
                createdFactoryResolver.dispose()
            }
            resolver.dispose()
        }
        if (spec.startsWith("res://", ignoreCase = true) || spec.startsWith("drawable://", ignoreCase = true)) {
            val resId = resolveResourceIdFromUri(spec)
            if (resId != null) {
                ResourceResolver.getBytes(resId)?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        } else {
            Resources.activeTable.findResourceId(ResourceType.DRAWABLE, spec)?.let { resId ->
                ResourceResolver.getBytes(resId)?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        val cleanPath = if (spec.startsWith("file://", ignoreCase = true)) spec.removePrefix("file://") else spec
        NSData.dataWithContentsOfFile(cleanPath)?.let { nsData ->
            val len = nsData.length.toInt()
            val ptr = nsData.bytes
            if (len > 0 && ptr != null) {
                val out = ByteArray(len)
                out.usePinned { pinned ->
                    platform.posix.memcpy(pinned.addressOf(0), ptr, nsData.length)
                }
                return out
            }
        }
        return null
    }

    private fun resolveResourceIdFromUri(uri: String): ResourceID? {
        val clean = uri.trim()
        Resources.activeTable.findResourceId(ResourceType.DRAWABLE, clean)?.let { return it }
        val normalizedRel = clean
            .removePrefix("res://")
            .removePrefix("drawable://")
            .removePrefix("res/")
            .removePrefix("assets/drawable/")
            .removePrefix("drawable/")
            .trimStart('/')
        if (normalizedRel.isNotEmpty()) {
            Resources.activeTable.allDrawables().firstOrNull { d ->
                val rel = d.resId.relativePath.replace('\\', '/').trimStart('/')
                rel.equals(normalizedRel, ignoreCase = true) ||
                    rel.substringAfterLast('/').equals(normalizedRel.substringAfterLast('/'), ignoreCase = true)
            }?.let { return it.resId }
        }
        return null
    }

    private fun decodeImageBytes(bytes: ByteArray, options: ImageDecodeOptions): ImageBuffer? {
        return imageCodec.decode(ImageSource.fromBytes(bytes), options)
    }

    private fun decodePercentEncoded(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '%' && i + 2 < text.length) {
                val hex = text.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    sb.append(hex.toChar())
                    i += 3
                    continue
                }
            }
            sb.append(ch)
            i++
        }
        return sb.toString()
    }
}
