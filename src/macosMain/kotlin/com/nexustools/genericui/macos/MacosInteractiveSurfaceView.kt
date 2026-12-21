@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeVideoDrawable
import com.nexustools.genericui.desktop.core.DesktopNativeVideoHost
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.ui.ObjectFit
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CValue
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.AppKit.NSEvent
import platform.AppKit.NSImage
import platform.AppKit.NSView
import platform.AppKit.NSViewHeightSizable
import platform.AppKit.NSViewWidthSizable
import platform.CoreFoundation.CFDictionaryCreate
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFPropertyListRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.kCFNumberSInt32Type
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorCreateGenericRGB
import platform.CoreGraphics.CGColorRelease
import platform.CoreGraphics.CGColorSpaceCopyPropertyList
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGImageRetain
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.Foundation.CFBridgingRelease
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.dataWithContentsOfFile
import platform.IOSurface.IOSurfaceCreate
import platform.IOSurface.IOSurfaceGetBaseAddress
import platform.IOSurface.IOSurfaceGetBytesPerRow
import platform.IOSurface.IOSurfaceLock
import platform.IOSurface.IOSurfaceRef
import platform.IOSurface.IOSurfaceSetValue
import platform.IOSurface.IOSurfaceUnlock
import platform.IOSurface.kIOSurfaceAllocSize
import platform.IOSurface.kIOSurfaceBytesPerElement
import platform.IOSurface.kIOSurfaceBytesPerRow
import platform.IOSurface.kIOSurfaceColorSpace
import platform.IOSurface.kIOSurfaceHeight
import platform.IOSurface.kIOSurfaceLockReadOnly
import platform.IOSurface.kIOSurfacePixelFormat
import platform.IOSurface.kIOSurfaceWidth
import platform.QuartzCore.CALayer
import platform.QuartzCore.CATransaction
import platform.QuartzCore.kCAGravityResize
import platform.QuartzCore.kCAGravityResizeAspect
import platform.posix.free
import platform.posix.malloc
import platform.posix.memcpy
import kotlin.math.roundToInt

private const val IOSURFACE_PIXEL_FORMAT_BGRA: Int = 0x42475241 // 'BGRA'

private val sharedSrgbColorSpacePropertyList: CFPropertyListRef? by lazy {
    val cs = CGColorSpaceCreateWithName(kCGColorSpaceSRGB) ?: return@lazy null
    try {
        CGColorSpaceCopyPropertyList(cs)
    } finally {
        CGColorSpaceRelease(cs)
    }
}

private fun createBgraIoSurface(width: Int, height: Int, alignedRowBytes: Int): IOSurfaceRef? {
    if (width <= 0 || height <= 0 || alignedRowBytes <= 0) return null
    val allocSize = (alignedRowBytes.toLong() * height.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    val props: CFDictionaryRef = memScoped {
        val keys = allocArray<COpaquePointerVar>(6)
        val vals = allocArray<COpaquePointerVar>(6)
        val vWidth = alloc<IntVar>().apply { value = width }
        val vHeight = alloc<IntVar>().apply { value = height }
        val vBpe = alloc<IntVar>().apply { value = 4 }
        val vBpr = alloc<IntVar>().apply { value = alignedRowBytes }
        val vSize = alloc<IntVar>().apply { value = allocSize }
        val vFmt = alloc<IntVar>().apply { value = IOSURFACE_PIXEL_FORMAT_BGRA }

        val nWidth = CFNumberCreate(null, kCFNumberSInt32Type, vWidth.ptr)
        val nHeight = CFNumberCreate(null, kCFNumberSInt32Type, vHeight.ptr)
        val nBpe = CFNumberCreate(null, kCFNumberSInt32Type, vBpe.ptr)
        val nBpr = CFNumberCreate(null, kCFNumberSInt32Type, vBpr.ptr)
        val nSize = CFNumberCreate(null, kCFNumberSInt32Type, vSize.ptr)
        val nFmt = CFNumberCreate(null, kCFNumberSInt32Type, vFmt.ptr)
        try {
            if (nWidth == null || nHeight == null || nBpe == null || nBpr == null || nSize == null || nFmt == null) {
                return@memScoped null
            }
            keys[0] = kIOSurfaceWidth
            vals[0] = nWidth
            keys[1] = kIOSurfaceHeight
            vals[1] = nHeight
            keys[2] = kIOSurfaceBytesPerElement
            vals[2] = nBpe
            keys[3] = kIOSurfaceBytesPerRow
            vals[3] = nBpr
            keys[4] = kIOSurfaceAllocSize
            vals[4] = nSize
            keys[5] = kIOSurfacePixelFormat
            vals[5] = nFmt
            CFDictionaryCreate(
                null,
                keys,
                vals,
                6L,
                kCFTypeDictionaryKeyCallBacks.ptr,
                kCFTypeDictionaryValueCallBacks.ptr
            )
        } finally {
            nWidth?.let { CFRelease(it) }
            nHeight?.let { CFRelease(it) }
            nBpe?.let { CFRelease(it) }
            nBpr?.let { CFRelease(it) }
            nSize?.let { CFRelease(it) }
            nFmt?.let { CFRelease(it) }
        }
    } ?: return null

    return try {
        val created = IOSurfaceCreate(props) ?: return null
        val csKey = kIOSurfaceColorSpace
        val csPlist = sharedSrgbColorSpacePropertyList
        if (csKey != null && csPlist != null) {
            IOSurfaceSetValue(created, csKey, csPlist)
        }
        created
    } finally {
        CFRelease(props)
    }
}

internal class MacosInteractiveSurfaceView(
    val surfaceWidget: DesktopNativeWidget,
    private val containerOwner: DesktopBaseContainerNativeImpl<*>? = null,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSView(frameRect) {

    constructor(
        owner: DesktopBaseContainerNativeImpl<*>,
        frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
    ) : this(owner.nativeWidget, owner, frameRect)

    private var cachedInteractionController: MacosViewInteractionController? = null
    private var lastNotifiedSurfaceW: Int = 0
    private var lastNotifiedSurfaceH: Int = 0
    private var embeddedVideoView: NSView? = null
    private var nativeVideoActiveHint: Boolean = false
    private var viewDisposedForVideo: Boolean = false
    private var lastDrawablePxW: Int = -1
    private var lastDrawablePxH: Int = -1
    private var onDrawableChangedListener: ((DesktopNativeVideoDrawable?) -> Unit)? = null
    private var onDrawableResizedListener: ((widthPx: Int, heightPx: Int) -> Unit)? = null
    private var onBeforeDisposeListener: (() -> Unit)? = null
    internal var nativeSnapshotProvider: ((String) -> Boolean)? = null
    internal var suppressEmbeddedSubviewTracking: Boolean = false
    val hoverInteractionController: MacosViewInteractionController?
        get() = resolveLeafInteractionController()

    private fun resolveLeafInteractionController(): MacosViewInteractionController? {
        if (containerOwner != null) return null
        cachedInteractionController?.let { return it }
        val impl = surfaceWidget.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*> ?: return null
        val hasWheel: () -> Boolean = {
            when (impl) {
                is MacosContainerNativeImpl -> impl.hasWheelListener()
                is MacosStyledContainerNativeImpl -> impl.hasWheelListener()
                is MacosStyledComponentNativeImpl -> impl.hasWheelListener()
                is MacosStyledButtonNativeImpl -> impl.hasWheelListener()
                else -> false
            }
        }
        return MacosViewInteractionController(impl, this, hasWheel).also { cachedInteractionController = it }
    }

    private class RingSlot {
        var ioSurface: IOSurfaceRef? = null
        var surfaceObj: Any? = null
        var bytesPerRow: Int = 0
        var nativeBuffer: COpaquePointer? = null
        var capacityBytes: Int = 0
        var width: Int = 0
        var height: Int = 0
        var ignoreAlpha: Boolean = false
        var hasValidFrame: Boolean = false
        var cgImage: CGImageRef? = null

        fun ensureSurface(reqW: Int, reqH: Int): Boolean {
            if (reqW <= 0 || reqH <= 0) return false
            if (ioSurface != null && width == reqW && height == reqH) {
                return false
            }
            val alignedRowBytes = ((reqW * 4 + 15) / 16) * 16
            if (ioSurface == null && nativeBuffer != null && capacityBytes >= alignedRowBytes * reqH && width == reqW && height == reqH) {
                return false
            }
            releaseImage()
            surfaceObj = null
            ioSurface?.let { CFRelease(it) }
            ioSurface = null
            bytesPerRow = 0
            hasValidFrame = false

            val created = createBgraIoSurface(reqW, reqH, alignedRowBytes)
            if (created != null) {
                nativeBuffer?.let { free(it) }
                nativeBuffer = null
                capacityBytes = 0
                ioSurface = created
                surfaceObj = CFBridgingRelease(CFRetain(created))
                bytesPerRow = IOSurfaceGetBytesPerRow(created).toInt().coerceAtLeast(alignedRowBytes)
                width = reqW
                height = reqH
                return true
            }

            // Defensive CPU fallback only if IOSurfaceCreate fails
            val reqBytes = reqW * reqH * 4
            if (nativeBuffer == null || capacityBytes < reqBytes) {
                nativeBuffer?.let { free(it) }
                val allocated = malloc(reqBytes.toULong())
                nativeBuffer = allocated
                capacityBytes = if (allocated != null) reqBytes else 0
            }
            bytesPerRow = reqW * 4
            width = reqW
            height = reqH
            return nativeBuffer != null
        }

        fun hasContent(): Boolean = (ioSurface != null && hasValidFrame) || cgImage != null

        fun releaseImage() {
            cgImage?.let { CGImageRelease(it) }
            cgImage = null
        }

        fun dispose() {
            releaseImage()
            surfaceObj = null
            ioSurface?.let { CFRelease(it) }
            ioSurface = null
            nativeBuffer?.let { free(it) }
            nativeBuffer = null
            bytesPerRow = 0
            capacityBytes = 0
            width = 0
            height = 0
            ignoreAlpha = false
            hasValidFrame = false
        }
    }

    private val ringSlots = Array(3) { RingSlot() }
    private var ringCursor: Int = 0
    private var lastPresentedSwapCount: Long = -1L
    private var appliedBackdropLayerState: Long = 0L
    private val surfaceContentLayer = CALayer()
    private var lastLayoutHostLayerPtr: Long = 0L
    private var lastLayoutBoundsW: Double = -1.0
    private var lastLayoutBoundsH: Double = -1.0
    private var lastLayoutSrcW: Int = -1
    private var lastLayoutSrcH: Int = -1
    private var lastLayoutHasSpec: Boolean = false
    private var lastLayoutFitMode: ObjectFit? = null
    private var lastLayoutAspectRatio: Float = Float.NaN
    internal var ringAllocationCount: Int = 0
        private set
    internal var ringSlotReuseCount: Int = 0
        private set
    internal var cgImageBuildCount: Int = 0
        private set
    internal var layerBoundsSyncCommitCount: Int = 0
        private set

    internal val ringSlotCount: Int
        get() = ringSlots.size

    internal val activeRingSlotIndex: Int
        get() = ringCursor

    internal val activePresentedSwapCount: Long
        get() = lastPresentedSwapCount

    internal val activeSlotUsesIoSurface: Boolean
        get() = ringSlots.getOrNull(ringCursor)?.ioSurface != null

    internal fun ringSlotPointerAddress(index: Int): Long =
        ringSlots.getOrNull(index)?.let { slot ->
            slot.ioSurface?.rawValue?.toLong() ?: slot.nativeBuffer?.rawValue?.toLong()
        } ?: 0L

    internal val videoHost: DesktopNativeVideoHost = object : DesktopNativeVideoHost {
        override val hasNativeEmbeddedSurface: Boolean
            get() = this@MacosInteractiveSurfaceView.hasNativeEmbeddedSurface

        override fun currentDrawable(): DesktopNativeVideoDrawable? =
            this@MacosInteractiveSurfaceView.currentDrawable()

        override fun currentDrawableSizePx(): Pair<Int, Int> =
            this@MacosInteractiveSurfaceView.currentDrawableSizePx()

        override fun setOnDrawableChanged(listener: ((DesktopNativeVideoDrawable?) -> Unit)?) {
            onDrawableChangedListener = listener
        }

        override fun setOnDrawableResized(listener: ((widthPx: Int, heightPx: Int) -> Unit)?) {
            onDrawableResizedListener = listener
        }

        override fun setOnBeforeDispose(listener: (() -> Unit)?) {
            onBeforeDisposeListener = listener
        }

        override fun setNativeVideoActive(active: Boolean) {
            this@MacosInteractiveSurfaceView.setNativeVideoActive(active)
        }

        override fun setNativeSnapshotProvider(provider: ((outputPngPath: String) -> Boolean)?) {
            nativeSnapshotProvider = provider
        }
    }

    init {
        setWantsLayer(true)
        layer?.masksToBounds = true
        surfaceContentLayer.geometryFlipped = true
        surfaceContentLayer.contentsGravity = kCAGravityResizeAspect
        surfaceContentLayer.frame = bounds
        layer?.insertSublayer(surfaceContentLayer, atIndex = 0u)
        surfaceWidget.nativeVideoHost = videoHost
        syncStageBackdropColor()
        syncSurfaceContentLayerBounds()
    }

    val hasNativeEmbeddedSurface: Boolean
        get() = embeddedVideoView != null || nativeVideoActiveHint

    fun currentDrawable(): DesktopNativeVideoDrawable? {
        if (viewDisposedForVideo || surfaceWidget.disposed) return null
        return DesktopNativeVideoDrawable.MacosNsView(this.objcPtr().toLong())
    }

    fun currentDrawableSizePx(): Pair<Int, Int> {
        val scale = (window?.backingScaleFactor ?: 1.0).coerceAtLeast(1.0)
        return bounds.useContents {
            (size.width * scale).roundToInt().coerceAtLeast(0) to
                (size.height * scale).roundToInt().coerceAtLeast(0)
        }
    }

    fun setNativeVideoActive(active: Boolean) {
        MacosAppKitDispatch.onMainOrDefer {
            if (nativeVideoActiveHint == active) return@onMainOrDefer
            nativeVideoActiveHint = active
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            try {
                surfaceContentLayer.hidden = hasNativeEmbeddedSurface
                if (active) {
                    surfaceContentLayer.contents = null
                }
            } finally {
                CATransaction.commit()
            }
            MacosNativeWindowHost.syncHostVBlankWatcher()
            window?.let { MacosSurfaceLayerSupport.refreshBackdropViewsForWindow(it, force = true) }
        }
    }

    internal fun notifyBeforeDispose() {
        if (viewDisposedForVideo) return
        viewDisposedForVideo = true
        onBeforeDisposeListener?.invoke()
    }

    internal fun captureNativeSnapshotCgImage(): CGImageRef? {
        val provider = nativeSnapshotProvider ?: return null
        if (!hasNativeEmbeddedSurface) return null
        val tmpPath = "${NSTemporaryDirectory()}/genericui-vlc-snap-${NSUUID.UUID().UUIDString}.png"
        return try {
            if (!provider.invoke(tmpPath)) return null
            val data = NSData.dataWithContentsOfFile(tmpPath) ?: return null
            val image = NSImage(data = data)
            val cg = image.CGImageForProposedRect(null, context = null, hints = null)
            cg?.let { CGImageRetain(it) }
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tmpPath, error = null)
        }
    }

    override fun didAddSubview(subview: NSView) {
        super.didAddSubview(subview)
        if (suppressEmbeddedSubviewTracking) return
        embeddedVideoView = subview
        subview.setFrame(bounds)
        subview.setAutoresizingMask(NSViewWidthSizable or NSViewHeightSizable)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            surfaceContentLayer.hidden = true
        } finally {
            CATransaction.commit()
        }
        MacosNativeWindowHost.syncHostVBlankWatcher()
        window?.let { MacosSurfaceLayerSupport.refreshBackdropViewsForWindow(it, force = true) }
    }

    override fun willRemoveSubview(subview: NSView) {
        super.willRemoveSubview(subview)
        if (suppressEmbeddedSubviewTracking) return
        if (isSameObjcObject(subview, embeddedVideoView)) {
            embeddedVideoView = null
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            try {
                surfaceContentLayer.hidden = nativeVideoActiveHint
            } finally {
                CATransaction.commit()
            }
            MacosNativeWindowHost.syncHostVBlankWatcher()
            window?.let { MacosSurfaceLayerSupport.refreshBackdropViewsForWindow(it, force = true) }
        }
    }

    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        MacosNativeWindowHost.stageTopologyVersion++
        val win = window
        if (win != null) {
            embeddedVideoView?.setFrame(bounds)
            val (pxW, pxH) = currentDrawableSizePx()
            if (pxW > 0 && pxH > 0 && (pxW != lastDrawablePxW || pxH != lastDrawablePxH)) {
                lastDrawablePxW = pxW
                lastDrawablePxH = pxH
                onDrawableResizedListener?.invoke(pxW, pxH)
            }
            onDrawableChangedListener?.invoke(currentDrawable())
            MacosNativeWindowHost.syncHostVBlankWatcher()
            if (hasNativeEmbeddedSurface) {
                MacosSurfaceLayerSupport.refreshBackdropViewsForWindow(win, force = true)
            }
        } else {
            MacosNativeWindowHost.syncHostVBlankWatcher()
        }
    }

    internal fun currentSurfaceContentLayerFrame(): CValue<NSRect> = surfaceContentLayer.frame

    internal fun currentPresentedIoSurfaceAndFrame(): Pair<IOSurfaceRef, CValue<CGRect>>? {
        val slot = ringSlots.getOrNull(ringCursor) ?: return null
        val surface = slot.ioSurface ?: return null
        if (!slot.hasValidFrame || slot.width <= 0 || slot.height <= 0) return null
        return surface to surfaceContentLayer.frame
    }

    private fun syncSurfaceContentLayerBounds() {
        val hostLayer = layer ?: return
        val hostLayerPtr = hostLayer.objcPtr().toLong()
        val superlayerMatches = surfaceContentLayer.superlayer?.objcPtr()?.toLong() == hostLayerPtr
        val (boundsW, boundsH) = bounds.useContents { size.width to size.height }
        val spec = currentSpec()
        val hasSpec = spec != null && boundsW > 0.0 && boundsH > 0.0
        val srcW = if (hasSpec) spec!!.surfaceWidth().coerceAtLeast(1) else 0
        val srcH = if (hasSpec) spec!!.surfaceHeight().coerceAtLeast(1) else 0
        val fitMode = if (hasSpec) spec!!.resolveContentFitMode() else null
        val aspectRatio = if (hasSpec) spec!!.resolveContentAspectRatio(srcW, srcH) else Float.NaN
        if (superlayerMatches &&
            lastLayoutHostLayerPtr == hostLayerPtr &&
            lastLayoutBoundsW == boundsW &&
            lastLayoutBoundsH == boundsH &&
            lastLayoutHasSpec == hasSpec &&
            (!hasSpec || (
                lastLayoutSrcW == srcW &&
                    lastLayoutSrcH == srcH &&
                    lastLayoutFitMode == fitMode &&
                    lastLayoutAspectRatio == aspectRatio
                ))
        ) {
            return
        }

        hostLayer.masksToBounds = true
        if (!superlayerMatches) {
            hostLayer.insertSublayer(surfaceContentLayer, atIndex = 0u)
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            surfaceContentLayer.geometryFlipped = true
            if (hasSpec) {
                val rect = DesktopInteractiveSurfaceSpec.computePresentationRect(
                    containerW = boundsW,
                    containerH = boundsH,
                    srcW = srcW,
                    srcH = srcH,
                    aspectRatio = aspectRatio,
                    fitMode = fitMode!!
                )
                surfaceContentLayer.contentsGravity = kCAGravityResize
                surfaceContentLayer.frame = CGRectMake(rect.dstX, rect.dstY, rect.dstW, rect.dstH)
            } else {
                surfaceContentLayer.contentsGravity = kCAGravityResizeAspect
                surfaceContentLayer.frame = bounds
            }
        } finally {
            CATransaction.commit()
        }
        lastLayoutHostLayerPtr = hostLayerPtr
        lastLayoutBoundsW = boundsW
        lastLayoutBoundsH = boundsH
        lastLayoutHasSpec = hasSpec
        lastLayoutSrcW = srcW
        lastLayoutSrcH = srcH
        lastLayoutFitMode = fitMode
        lastLayoutAspectRatio = aspectRatio
        layerBoundsSyncCommitCount++
    }

    internal fun syncStageBackdropColor() {
        val resolvedBg = currentSpec()?.resolveBackdropColor()
        if (resolvedBg == null) {
            appliedBackdropLayerState = 0L
            return
        }
        val hostLayer = layer ?: return
        val hostLayerPtr = hostLayer.objcPtr().toLong()
        val colorKey = ((resolvedBg.a.toLong() and 0xFFL) shl 24) or
            ((resolvedBg.r.toLong() and 0xFFL) shl 16) or
            ((resolvedBg.g.toLong() and 0xFFL) shl 8) or
            (resolvedBg.b.toLong() and 0xFFL)
        val stateKey = hostLayerPtr xor (colorKey shl 4)
        if (appliedBackdropLayerState == stateKey && hostLayer.backgroundColor != null) {
            return
        }
        hostLayer.masksToBounds = true
        val bg = CGColorCreateGenericRGB(
            resolvedBg.r / 255.0,
            resolvedBg.g / 255.0,
            resolvedBg.b / 255.0,
            resolvedBg.a / 255.0
        )
        if (bg != null) {
            try {
                hostLayer.backgroundColor = bg
                appliedBackdropLayerState = stateKey
            } finally {
                CGColorRelease(bg)
            }
        }
    }

    override fun isFlipped(): Boolean = true

    override fun acceptsFirstMouse(event: NSEvent?): Boolean = true

    override fun mouseDownCanMoveWindow(): Boolean = isWithinOverlayTitleBarNonControlArea(this)

    override fun hitTest(point: CValue<CGPoint>): NSView? {
        if (containerOwner != null) {
            // Container parent routes pointer interactions; surface view itself does not swallow sibling overlays.
            return null
        }
        if (isHidden() || alphaValue <= 0.004 || surfaceWidget.isSelfPointerEventsNone()) return null
        val ptInSelf = superview?.let { convertPoint(point, fromView = it) } ?: point
        val inside = ptInSelf.useContents {
            bounds.useContents {
                x >= origin.x && y >= origin.y && x <= origin.x + size.width && y <= origin.y + size.height
            }
        }
        return if (inside) this else null
    }

    override fun setFrame(frame: CValue<NSRect>) {
        super.setFrame(frame)
        embeddedVideoView?.setFrame(bounds)
        syncSurfaceContentLayerBounds()
        syncStageBackdropColor()
        val (fw, fh) = bounds.useContents { size.width.roundToInt() to size.height.roundToInt() }
        if (fw > 0 && fh > 0 && (fw != lastNotifiedSurfaceW || fh != lastNotifiedSurfaceH)) {
            lastNotifiedSurfaceW = fw
            lastNotifiedSurfaceH = fh
            currentSpec()?.resizeSurface?.invoke(fw, fh)
        }
        val (pxW, pxH) = currentDrawableSizePx()
        if (pxW > 0 && pxH > 0 && (pxW != lastDrawablePxW || pxH != lastDrawablePxH)) {
            lastDrawablePxW = pxW
            lastDrawablePxH = pxH
            onDrawableResizedListener?.invoke(pxW, pxH)
        }
    }

    override fun layout() {
        super.layout()
        embeddedVideoView?.setFrame(bounds)
        syncSurfaceContentLayerBounds()
    }

    override fun updateTrackingAreas() {
        super.updateTrackingAreas()
        resolveLeafInteractionController()?.refreshTrackingAreas()
    }

    override fun resetCursorRects() {
        resolveLeafInteractionController()?.applyCursorRects()
    }

    override fun cursorUpdate(event: NSEvent) {
        resolveLeafInteractionController()?.handleCursorUpdate(event) ?: super.cursorUpdate(event)
    }

    override fun mouseDown(event: NSEvent) {
        if (handleOverlayTitleBarMouseDown(this, event)) {
            return
        }
        resolveLeafInteractionController()?.handleMouseDown(event, buttonIndex = 0) ?: super.mouseDown(event)
    }

    override fun mouseDragged(event: NSEvent) {
        resolveLeafInteractionController()?.handleMouseDragged(event, buttonIndex = 0) ?: super.mouseDragged(event)
    }

    override fun mouseUp(event: NSEvent) {
        resolveLeafInteractionController()?.handleMouseUp(event, buttonIndex = 0) ?: super.mouseUp(event)
    }

    override fun rightMouseDown(event: NSEvent) {
        resolveLeafInteractionController()?.handleRightMouseDown(event) ?: super.rightMouseDown(event)
    }

    override fun mouseEntered(event: NSEvent) {
        resolveLeafInteractionController()?.handleMouseEntered(event) ?: super.mouseEntered(event)
    }

    override fun mouseExited(event: NSEvent) {
        resolveLeafInteractionController()?.handleMouseExited(event) ?: super.mouseExited(event)
    }

    override fun mouseMoved(event: NSEvent) {
        resolveLeafInteractionController()?.handleMouseMoved(event) ?: super.mouseMoved(event)
    }

    override fun scrollWheel(event: NSEvent) {
        if (resolveLeafInteractionController()?.handleScrollWheel(event) != true) {
            super.scrollWheel(event)
        }
    }

    fun currentSpec(): DesktopInteractiveSurfaceSpec? = surfaceWidget.interactiveSurfaceSpec

    fun currentCgImage(): CGImageRef? {
        val slot = ringSlots.getOrNull(ringCursor) ?: return null
        slot.cgImage?.let { return it }
        val surface = slot.ioSurface ?: return null
        if (!slot.hasValidFrame || slot.width <= 0 || slot.height <= 0) return null
        IOSurfaceLock(surface, kIOSurfaceLockReadOnly, null)
        return try {
            val base = IOSurfaceGetBaseAddress(surface) ?: return null
            buildSlotCgImage(
                slot = slot,
                bufferPtr = base,
                width = slot.width,
                height = slot.height,
                strideBytes = slot.bytesPerRow,
                isBgra = true,
                ignoreAlpha = slot.ignoreAlpha
            )
        } finally {
            IOSurfaceUnlock(surface, kIOSurfaceLockReadOnly, null)
        }
    }

    fun currentSwapCount(): Long = currentSpec()?.swapCount?.invoke() ?: -1L

    fun hasNewFramePending(): Boolean {
        if (hasNativeEmbeddedSurface) return false
        val spec = currentSpec() ?: return false
        val swap = spec.swapCount.invoke()
        return swap > 0L && swap != lastPresentedSwapCount
    }

    fun presentLatestFrame(forceRefresh: Boolean = false, timestampMs: Double? = null): Boolean {
        val spec = surfaceWidget.interactiveSurfaceSpec ?: return false
        syncStageBackdropColor()
        if (hasNativeEmbeddedSurface) {
            return false
        }
        syncSurfaceContentLayerBounds()
        val swap = spec.swapCount.invoke()
        spec.dispatchBeforePresentFrame(swap, timestampMs)

        val srcW = spec.surfaceWidth.invoke()
        val srcH = spec.surfaceHeight.invoke()
        if (srcW <= 0 || srcH <= 0) {
            return false
        }

        if (swap == 0L || swap < lastPresentedSwapCount) {
            lastPresentedSwapCount = -1L
        }
        if (!forceRefresh && swap == lastPresentedSwapCount && ringSlots[ringCursor].hasContent()) {
            return false
        }

        var nextContents: Any? = null
        var nextOpaque = false
        val ptrResult = spec.acquireBgraPtr?.invoke()
        if (ptrResult != null && ptrResult.first != null && ptrResult.second >= srcW * 4) {
            val srcPtr = ptrResult.first as? COpaquePointer
            val srcStride = DesktopInteractiveSurfaceSpec.resolveBgraRowStrideBytes(srcW, srcH, ptrResult.second)
            if (srcPtr != null) {
                nextContents = uploadPremulPtrToSlot(srcPtr, srcStride, srcW, srcH, isBgra = true, ignoreAlpha = true)
                nextOpaque = nextContents != null
            }
        }
        if (nextContents == null) {
            val bgraBytes = spec.captureBgra?.invoke()
            if (bgraBytes != null && bgraBytes.size >= srcW * srcH * 4) {
                nextContents = uploadByteArrayToSlot(bgraBytes, srcW, srcH, isBgra = true)
            } else {
                val rgbaBytes = spec.captureRgba?.invoke()
                if (rgbaBytes != null && rgbaBytes.size >= srcW * srcH * 4) {
                    nextContents = uploadByteArrayToSlot(rgbaBytes, srcW, srcH, isBgra = false)
                }
            }
        }

        if (nextContents != null) {
            lastPresentedSwapCount = swap
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            try {
                surfaceContentLayer.opaque = nextOpaque
                surfaceContentLayer.contents = nextContents
            } finally {
                CATransaction.commit()
            }
            return true
        }
        return false
    }

    private fun copyBgraRowsToBuffer(
        srcBytes: kotlinx.cinterop.CPointer<ByteVar>,
        srcStrideBytes: Int,
        dstBytes: kotlinx.cinterop.CPointer<ByteVar>,
        dstStrideBytes: Int,
        width: Int,
        height: Int,
        ignoreAlpha: Boolean
    ) {
        val copyRowBytes = width * 4
        if (!ignoreAlpha) {
            if (srcStrideBytes == dstStrideBytes && srcStrideBytes == copyRowBytes) {
                memcpy(dstBytes, srcBytes, (copyRowBytes.toLong() * height.toLong()).toULong())
            } else {
                for (row in 0 until height) {
                    memcpy(
                        dstBytes.plus(row * dstStrideBytes),
                        srcBytes.plus(row * srcStrideBytes),
                        copyRowBytes.toULong()
                    )
                }
            }
            return
        }

        // Fast sample check: if LibVLC / source already wrote 0xFF alpha, use vectorized memcpy
        val midOff = (height / 2) * srcStrideBytes + (width / 2) * 4 + 3
        val endOff = (height - 1) * srcStrideBytes + (width - 1) * 4 + 3
        val opaqueByte = 0xFF.toByte()
        if (srcBytes[3] == opaqueByte && srcBytes[midOff] == opaqueByte && srcBytes[endOff] == opaqueByte) {
            if (srcStrideBytes == dstStrideBytes && srcStrideBytes == copyRowBytes) {
                memcpy(dstBytes, srcBytes, (copyRowBytes.toLong() * height.toLong()).toULong())
            } else {
                for (row in 0 until height) {
                    memcpy(
                        dstBytes.plus(row * dstStrideBytes),
                        srcBytes.plus(row * srcStrideBytes),
                        copyRowBytes.toULong()
                    )
                }
            }
            return
        }

        // Fused 64-bit copy setting alpha byte to 0xFF across pairs of pixels
        val pairs = width / 2
        val hasTail = (width and 1) != 0
        val tailOffsetBytes = (width - 1) * 4
        val alphaMask64 = 0xFF000000_FF000000uL
        val alphaMask32 = 0xFF000000u
        for (row in 0 until height) {
            val sRow = srcBytes.plus(row * srcStrideBytes)!!
            val dRow = dstBytes.plus(row * dstStrideBytes)!!
            if (((sRow.rawValue.toLong() or dRow.rawValue.toLong()) and 7L) == 0L) {
                val s64 = sRow.reinterpret<ULongVar>()
                val d64 = dRow.reinterpret<ULongVar>()
                for (i in 0 until pairs) {
                    d64[i] = s64[i] or alphaMask64
                }
                if (hasTail) {
                    val s32 = sRow.plus(tailOffsetBytes)!!.reinterpret<UIntVar>()
                    val d32 = dRow.plus(tailOffsetBytes)!!.reinterpret<UIntVar>()
                    d32[0] = s32[0] or alphaMask32
                }
            } else {
                memcpy(dRow, sRow, copyRowBytes.toULong())
                if ((dRow.rawValue.toLong() and 3L) == 0L) {
                    val d32 = dRow.reinterpret<UIntVar>()
                    for (x in 0 until width) {
                        d32[x] = d32[x] or alphaMask32
                    }
                } else {
                    for (x in 0 until width) {
                        dRow[x * 4 + 3] = opaqueByte
                    }
                }
            }
        }
    }

    private fun copyRgbaRowsAsBgra(
        srcBytes: kotlinx.cinterop.CPointer<ByteVar>,
        dstBytes: kotlinx.cinterop.CPointer<ByteVar>,
        dstStrideBytes: Int,
        width: Int,
        height: Int
    ) {
        val srcStrideBytes = width * 4
        for (row in 0 until height) {
            val sRow = srcBytes.plus(row * srcStrideBytes)!!
            val dRow = dstBytes.plus(row * dstStrideBytes)!!
            for (x in 0 until width) {
                val p = x * 4
                dRow[p] = sRow[p + 2]
                dRow[p + 1] = sRow[p + 1]
                dRow[p + 2] = sRow[p]
                dRow[p + 3] = sRow[p + 3]
            }
        }
    }

    private fun uploadPremulPtrToSlot(
        srcPtr: COpaquePointer,
        srcStrideBytes: Int,
        width: Int,
        height: Int,
        isBgra: Boolean,
        ignoreAlpha: Boolean = false
    ): Any? {
        val nextIdx = (ringCursor + 1) % ringSlots.size
        val slot = ringSlots[nextIdx]
        val allocated = slot.ensureSurface(width, height)
        if (allocated) {
            ringAllocationCount++
        } else {
            ringSlotReuseCount++
        }
        val srcBytes = srcPtr.reinterpret<ByteVar>()

        val surface = slot.ioSurface
        if (surface != null) {
            IOSurfaceLock(surface, 0u, null)
            try {
                val base = IOSurfaceGetBaseAddress(surface) ?: return null
                val dstBytes = base.reinterpret<ByteVar>()
                if (isBgra) {
                    copyBgraRowsToBuffer(
                        srcBytes = srcBytes,
                        srcStrideBytes = srcStrideBytes,
                        dstBytes = dstBytes,
                        dstStrideBytes = slot.bytesPerRow,
                        width = width,
                        height = height,
                        ignoreAlpha = ignoreAlpha
                    )
                } else {
                    copyRgbaRowsAsBgra(
                        srcBytes = srcBytes,
                        dstBytes = dstBytes,
                        dstStrideBytes = slot.bytesPerRow,
                        width = width,
                        height = height
                    )
                }
            } finally {
                IOSurfaceUnlock(surface, 0u, null)
            }
            slot.releaseImage()
            slot.ignoreAlpha = ignoreAlpha
            slot.hasValidFrame = true
            ringCursor = nextIdx
            return slot.surfaceObj
        }

        val dstBuf = slot.nativeBuffer ?: return null
        val dstStride = width * 4
        val dstBytes = dstBuf.reinterpret<ByteVar>()
        if (isBgra) {
            copyBgraRowsToBuffer(
                srcBytes = srcBytes,
                srcStrideBytes = srcStrideBytes,
                dstBytes = dstBytes,
                dstStrideBytes = dstStride,
                width = width,
                height = height,
                ignoreAlpha = ignoreAlpha
            )
        } else {
            copyRgbaRowsAsBgra(srcBytes, dstBytes, dstStride, width, height)
        }
        val cgImage = buildSlotCgImage(slot, dstBuf, width, height, dstStride, isBgra = true, ignoreAlpha = ignoreAlpha)
        if (cgImage != null) {
            slot.ignoreAlpha = ignoreAlpha
            slot.hasValidFrame = true
            ringCursor = nextIdx
            return CFBridgingRelease(CGImageRetain(cgImage))
        }
        return null
    }

    private fun uploadByteArrayToSlot(
        bytes: ByteArray,
        width: Int,
        height: Int,
        isBgra: Boolean
    ): Any? {
        val nextIdx = (ringCursor + 1) % ringSlots.size
        val slot = ringSlots[nextIdx]
        val allocated = slot.ensureSurface(width, height)
        if (allocated) {
            ringAllocationCount++
        } else {
            ringSlotReuseCount++
        }
        val srcStride = width * 4

        val surface = slot.ioSurface
        if (surface != null) {
            IOSurfaceLock(surface, 0u, null)
            try {
                val base = IOSurfaceGetBaseAddress(surface) ?: return null
                val dstBytes = base.reinterpret<ByteVar>()
                bytes.usePinned { pinned ->
                    val srcBytes = pinned.addressOf(0)
                    if (isBgra) {
                        copyBgraRowsToBuffer(
                            srcBytes = srcBytes,
                            srcStrideBytes = srcStride,
                            dstBytes = dstBytes,
                            dstStrideBytes = slot.bytesPerRow,
                            width = width,
                            height = height,
                            ignoreAlpha = false
                        )
                    } else {
                        copyRgbaRowsAsBgra(
                            srcBytes = srcBytes,
                            dstBytes = dstBytes,
                            dstStrideBytes = slot.bytesPerRow,
                            width = width,
                            height = height
                        )
                    }
                }
            } finally {
                IOSurfaceUnlock(surface, 0u, null)
            }
            slot.releaseImage()
            slot.ignoreAlpha = false
            slot.hasValidFrame = true
            ringCursor = nextIdx
            return slot.surfaceObj
        }

        val dstBuf = slot.nativeBuffer ?: return null
        val byteSize = srcStride * height
        bytes.usePinned { pinned ->
            memcpy(dstBuf, pinned.addressOf(0), byteSize.toULong())
        }
        val cgImage = buildSlotCgImage(slot, dstBuf, width, height, srcStride, isBgra, ignoreAlpha = false)
        if (cgImage != null) {
            slot.ignoreAlpha = false
            slot.hasValidFrame = true
            ringCursor = nextIdx
            return CFBridgingRelease(CGImageRetain(cgImage))
        }
        return null
    }

    private fun buildSlotCgImage(
        slot: RingSlot,
        bufferPtr: COpaquePointer,
        width: Int,
        height: Int,
        strideBytes: Int,
        isBgra: Boolean,
        ignoreAlpha: Boolean = false
    ): CGImageRef? {
        val colorSpace = CGColorSpaceCreateWithName(kCGColorSpaceSRGB) ?: CGColorSpaceCreateDeviceRGB() ?: return null
        val bitmapInfo = when {
            isBgra && ignoreAlpha -> kCGBitmapByteOrder32Little or CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst.value
            isBgra -> kCGBitmapByteOrder32Little or CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value
            else -> kCGBitmapByteOrder32Big or CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value
        }
        val ctx = CGBitmapContextCreate(
            data = bufferPtr,
            width = width.toULong(),
            height = height.toULong(),
            bitsPerComponent = 8uL,
            bytesPerRow = strideBytes.toULong(),
            space = colorSpace,
            bitmapInfo = bitmapInfo
        )
        CGColorSpaceRelease(colorSpace)
        ctx ?: return null
        return try {
            val img = CGBitmapContextCreateImage(ctx) ?: return null
            cgImageBuildCount++
            slot.releaseImage()
            slot.width = width
            slot.height = height
            slot.cgImage = img
            img
        } finally {
            CGContextRelease(ctx)
        }
    }

    fun disposeResources() {
        notifyBeforeDispose()
        nativeVideoActiveHint = false
        embeddedVideoView = null
        nativeSnapshotProvider = null
        onDrawableChangedListener = null
        onDrawableResizedListener = null
        onBeforeDisposeListener = null
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            surfaceContentLayer.contents = null
        } finally {
            CATransaction.commit()
        }
        appliedBackdropLayerState = 0L
        lastLayoutHostLayerPtr = 0L
        for (slot in ringSlots) {
            slot.dispose()
        }
    }
}

internal fun createMacosInteractiveSurfaceHandle(role: String): MacosViewHandle {
    val handle = MacosViewHandle("NSView_InteractiveSurface_$role")
    handle.viewMaterializer = {
        val existing = handle.nsView as? MacosInteractiveSurfaceView
        if (existing != null) {
            existing
        } else {
            val view = MacosInteractiveSurfaceView(surfaceWidget = handle)
            handle.nsView = view
            view.setHidden(!handle.visible)
            view.setAlphaValue(handle.opacity.coerceIn(0f, 1f).toDouble())
            view.setToolTip(handle.tooltipText)
            val b = handle.bounds
            if (b.width > 0 || b.height > 0) {
                MacosAppKitDispatch.applyFrameAndTransform(
                    view = view,
                    bounds = b,
                    transform = handle.cssTransform,
                    useAlignmentRectExpansion = false
                )
            }
            view.presentLatestFrame(forceRefresh = true)
            view
        }
    }
    if (MacosAppKitDispatch.isMainThread()) {
        handle.ensureNsViewOnMain()
    } else {
        MacosAppKitDispatch.onMainOrDefer {
            handle.ensureNsViewOnMain()
        }
    }
    return handle
}

private fun kotlinx.cinterop.CPointer<ByteVar>.plus(offset: Int): kotlinx.cinterop.CPointer<ByteVar>? =
    kotlinx.cinterop.interpretCPointer(this.rawValue + offset.toLong())
