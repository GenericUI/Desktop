@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.usePinned
import platform.AppKit.NSCursor
import platform.AppKit.NSImage
import platform.Foundation.NSData
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeSize
import platform.Foundation.dataWithBytes

/**
 * Translates any [CssCustomCursor] or CSS cursor keyword into a live AppKit [NSCursor]
 * (`NSImage` PNG data + `NSMakePoint(hotspotX, hotspotY)`) for `macosMain`.
 */
object MacosCursorTranslator {

    private const val MAX_CACHE_ENTRIES = 256
    private val cacheLock = KNodePlatformLock()
    private val encodedPngCache = LinkedHashMap<String, ByteArray>()
    private val nativeCursorCache = LinkedHashMap<String, NSCursor>()
    private val hiddenBlankCursor: NSCursor by lazy {
        val pngBytes = encodeToNsImagePngBytes(ImageBuffer(width = 1, height = 1))
        buildNsCursorFromPngBytes(pngBytes, hotSpotX = 0.0, hotSpotY = 0.0)
            ?: NSCursor(image = NSImage(size = NSMakeSize(1.0, 1.0)), hotSpot = NSMakePoint(0.0, 0.0))
    }

    /**
     * Resolves [cursor] into an [ImageBuffer] (rasterizing SVG or decoding PNG if needed) and encodes
     * it to PNG bytes suitable for `[NSImage initWithData:]` + `[NSCursor initWithImage:hotSpot:]`.
     */
    fun encodeToNsImagePngBytes(cursor: CssCustomCursor): ByteArray? {
        val key = buildCacheKey(cursor)
        cacheLock.withLock { encodedPngCache[key] }?.let { return it }
        val buffer = cursor.resolveToImageBuffer() ?: return null
        val pngBytes = LibPngCodec.encode(buffer)
        cacheLock.withLock {
            if (encodedPngCache.size >= MAX_CACHE_ENTRIES && !encodedPngCache.containsKey(key)) {
                encodedPngCache.keys.firstOrNull()?.let { encodedPngCache.remove(it) }
            }
            encodedPngCache[key] = pngBytes
        }
        return pngBytes
    }

    /**
     * Encodes an [ImageBuffer] directly into PNG bytes for `[NSImage initWithData:]`.
     */
    fun encodeToNsImagePngBytes(imageBuffer: ImageBuffer): ByteArray =
        LibPngCodec.encode(imageBuffer)

    /**
     * Constructs and caches a genuine AppKit [NSCursor] backed by `NSImage(data = pngNSData)` and
     * `NSMakePoint(hotspotX, hotspotY)` from [cursor].
     */
    fun toNsCursor(cursor: CssCustomCursor): NSCursor? {
        val key = buildCacheKey(cursor)
        cacheLock.withLock { nativeCursorCache[key] }?.let { return it }
        val pngBytes = encodeToNsImagePngBytes(cursor) ?: return null
        val hotX = cursor.hotspotX.coerceIn(0, (cursor.widthPx - 1).coerceAtLeast(0)).toDouble()
        val hotY = cursor.hotspotY.coerceIn(0, (cursor.heightPx - 1).coerceAtLeast(0)).toDouble()
        val nativeCursor = buildNsCursorFromPngBytes(pngBytes, hotX, hotY) ?: return null
        cacheLock.withLock {
            if (nativeCursorCache.size >= MAX_CACHE_ENTRIES && !nativeCursorCache.containsKey(key)) {
                nativeCursorCache.keys.firstOrNull()?.let { nativeCursorCache.remove(it) }
            }
            nativeCursorCache[key] = nativeCursor
        }
        return nativeCursor
    }

    private fun buildNsCursorFromPngBytes(
        pngBytes: ByteArray,
        hotSpotX: Double,
        hotSpotY: Double
    ): NSCursor? {
        if (pngBytes.isEmpty()) return null
        val nsData = pngBytes.usePinned { pinned ->
            NSData.dataWithBytes(pinned.addressOf(0), pngBytes.size.toULong())
        }
        val nsImage = NSImage(data = nsData)
        return NSCursor(image = nsImage, hotSpot = NSMakePoint(hotSpotX, hotSpotY))
    }

    internal fun isSameCursor(a: NSCursor?, b: NSCursor?): Boolean {
        if (a === b) return true
        if (a == null || b == null) return false
        return a.objcPtr() == b.objcPtr() || a == b
    }

    internal fun isHiddenCursor(cursor: NSCursor?): Boolean = isSameCursor(cursor, hiddenBlankCursor)

    /**
     * Resolves a cache key + AppKit [NSCursor] pair from an optional [CssCustomCursor],
     * CSS `cursor` keyword string, and whether the hovered region is a text input.
     */
    fun resolveCursor(
        rawCss: String?,
        customCursor: CssCustomCursor? = null,
        isTextInput: Boolean = false
    ): Pair<String, NSCursor> {
        if (customCursor != null) {
            val customNative = toNsCursor(customCursor)
            if (customNative != null) {
                return "custom:${buildCacheKey(customCursor)}" to customNative
            }
            return resolveStandardCursor(customCursor.fallback.cssValue, isTextInput)
        }
        return resolveStandardCursor(rawCss, isTextInput)
    }

    private fun resolveStandardCursor(rawCss: String?, isTextInput: Boolean): Pair<String, NSCursor> {
        val normalized = rawCss?.lowercase()?.trim()
        return when (normalized) {
            "pointer", "hand" -> "pointer" to NSCursor.pointingHandCursor
            "text", "ibeam" -> "ibeam" to NSCursor.IBeamCursor
            "crosshair" -> "crosshair" to NSCursor.crosshairCursor
            "col-resize", "ew-resize" -> "ew-resize" to NSCursor.resizeLeftRightCursor
            "row-resize", "ns-resize" -> "ns-resize" to NSCursor.resizeUpDownCursor
            "grab" -> "grab" to NSCursor.openHandCursor
            "grabbing" -> "grabbing" to NSCursor.closedHandCursor
            "not-allowed", "no-drop" -> "not-allowed" to NSCursor.operationNotAllowedCursor
            "none" -> "none" to hiddenBlankCursor
            else -> if (isTextInput) {
                "ibeam" to NSCursor.IBeamCursor
            } else {
                "arrow" to NSCursor.arrowCursor
            }
        }
    }

    /**
     * Applies [cursor] to [viewHandle], storing the resolved `NSImage` PNG payload and
     * `NSMakePoint(hotspotX, hotspotY)` attributes for AppKit `resetCursorRects` / `cursorUpdate:`.
     */
    fun applyToViewHandle(viewHandle: MacosViewHandle, cursor: CssCustomCursor?): Boolean {
        if (cursor == null) {
            viewHandle.attributes.remove("nsCursorPngBytes")
            viewHandle.attributes.remove("nsCursorHotspotX")
            viewHandle.attributes.remove("nsCursorHotspotY")
            viewHandle.attributes.remove("nsCursorWidth")
            viewHandle.attributes.remove("nsCursorHeight")
            viewHandle.attributes.remove("nsCursorFallback")
            viewHandle.attributes.remove("nsCursorNative")
            return false
        }
        val pngBytes = encodeToNsImagePngBytes(cursor) ?: return false
        val nativeCursor = toNsCursor(cursor)
        val hotX = cursor.hotspotX.coerceIn(0, (cursor.widthPx - 1).coerceAtLeast(0))
        val hotY = cursor.hotspotY.coerceIn(0, (cursor.heightPx - 1).coerceAtLeast(0))
        viewHandle.attributes["nsCursorPngBytes"] = pngBytes
        viewHandle.attributes["nsCursorHotspotX"] = hotX
        viewHandle.attributes["nsCursorHotspotY"] = hotY
        viewHandle.attributes["nsCursorWidth"] = cursor.widthPx
        viewHandle.attributes["nsCursorHeight"] = cursor.heightPx
        viewHandle.attributes["nsCursorFallback"] = cursor.fallback.cssValue
        if (nativeCursor != null) {
            viewHandle.attributes["nsCursorNative"] = nativeCursor
        } else {
            viewHandle.attributes.remove("nsCursorNative")
        }
        return true
    }

    fun clearCache() = cacheLock.withLock {
        encodedPngCache.clear()
        nativeCursorCache.clear()
    }

    private fun fnv1a64String(text: String): Long {
        var hash = -0x340d631b7bdddcdbL
        for (i in 0 until text.length) {
            hash = (hash xor text[i].code.toLong()) * 0x100000001b3L
        }
        return hash
    }

    private fun fnv1a64ImageBuffer(buf: ImageBuffer): Long {
        var hash = -0x340d631b7bdddcdbL
        hash = (hash xor buf.width.toLong()) * 0x100000001b3L
        hash = (hash xor buf.height.toLong()) * 0x100000001b3L
        hash = (hash xor buf.pixelFormat.ordinal.toLong()) * 0x100000001b3L
        val bytes = buf.bytes
        hash = (hash xor bytes.size.toLong()) * 0x100000001b3L
        for (i in bytes.indices) {
            hash = (hash xor (bytes[i].toInt() and 0xFF).toLong()) * 0x100000001b3L
        }
        return hash
    }

    internal fun buildCacheKey(cursor: CssCustomCursor): String = buildString {
        append(cursor.resourceId?.id ?: -1)
        append(':')
        val svg = cursor.svgMarkup
        append(svg?.length ?: 0)
        append(':')
        append(if (svg != null) fnv1a64String(svg).toULong().toString(16) else "0")
        append(':')
        val buf = cursor.imageBuffer
        append(buf?.bytes?.size ?: 0)
        append(':')
        append(if (buf != null) fnv1a64ImageBuffer(buf).toULong().toString(16) else "0")
        append(':')
        append(cursor.widthPx)
        append('x')
        append(cursor.heightPx)
        append('@')
        append(cursor.hotspotX)
        append(',')
        append(cursor.hotspotY)
    }
}
