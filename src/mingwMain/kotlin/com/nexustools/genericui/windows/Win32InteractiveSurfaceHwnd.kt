@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.system.surface.SystemInteractiveSurfaceSpec
import com.nexustools.genericui.system.surface.SystemSurfacePresentationRect
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.windows.BITMAPINFO
import platform.windows.BITMAPINFOHEADER
import platform.windows.BI_RGB
import platform.windows.BLACK_BRUSH
import platform.windows.BitBlt
import platform.windows.COLORONCOLOR
import platform.windows.CreateCompatibleDC
import platform.windows.CreateDIBSection
import platform.windows.CreateSolidBrush
import platform.windows.DIB_RGB_COLORS
import platform.windows.DeleteDC
import platform.windows.DeleteObject
import platform.windows.FillRect
import platform.windows.GA_ROOT
import platform.windows.GetAncestor
import platform.windows.GetClientRect
import platform.windows.GetStockObject
import platform.windows.GdiFlush
import platform.windows.HBITMAP
import platform.windows.HBRUSH
import platform.windows.HDC
import platform.windows.HGDIOBJ
import platform.windows.HWND
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.IsWindowVisible
import platform.windows.MapWindowPoints
import platform.windows.POINT
import platform.windows.RECT
import platform.windows.SRCCOPY
import platform.windows.SelectObject
import platform.windows.SetDIBitsToDevice
import platform.windows.SetStretchBltMode
import platform.windows.StretchDIBits
import platform.windows.STRETCH_HALFTONE
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_VISIBLE
import platform.posix.memcpy
import platform.posix.memset
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Retained child `HWND` (`"GenericUIInteractiveSurfaceW"`) controller for live pixel/hardware surfaces
 * (`DesktopInteractiveSurfaceSpec` — e.g. `:extensions:media` LibVLC video stage, `:extensions:canvas2d`,
 * and `:extensions:canvas3d`).
 *
 * Uses double-buffered 32-bpp top-down DIBs with aspect-ratio letterboxing, zero-copy BGRA pointer
 * sampling, isolated stage swap-count tracking, and synchronous pixel export for translucent
 * `Win32LayeredStageHostHwnd` overlays.
 */
object Win32InteractiveSurfaceHwnd {

    private class SurfaceDibCache(
        var dc: HDC? = null,
        var bmp: HBITMAP? = null,
        var oldBmp: HGDIOBJ? = null,
        var pixels: CPointer<UIntVar>? = null,
        var width: Int = 0,
        var height: Int = 0,
        var lastSwapCount: Long = -1L,
        var needsCpuFlush: Boolean = false
    ) {
        fun release() {
            oldBmp?.let { old -> dc?.let { d -> SelectObject(d, old) } }
            oldBmp = null
            bmp?.let { DeleteObject(it) }
            bmp = null
            dc?.let { DeleteDC(it) }
            dc = null
            pixels = null
            width = 0
            height = 0
            lastSwapCount = -1L
            needsCpuFlush = false
        }
    }

    private val surfaceCachesByHwnd = HashMap<Long, SurfaceDibCache>()
    private val trackedSurfaceHandles = LinkedHashSet<Win32HwndHandle>()
    private var scratchSampleSrcX: IntArray = IntArray(0)
    private var scratchSampleRowInts: IntArray = IntArray(0)
    private var lastSampledSpec: DesktopInteractiveSurfaceSpec? = null
    private var lastSampledSwapCount: Long = -1L
    private var scratchRect: RECT? = null
    private var scratchPoint: POINT? = null

    private fun obtainScratchRect(): RECT =
        scratchRect ?: nativeHeap.alloc<RECT>().also { scratchRect = it }

    private fun obtainScratchPoint(): POINT =
        scratchPoint ?: nativeHeap.alloc<POINT>().also { scratchPoint = it }

    /**
     * Lazily attaches a genuine `"GenericUIInteractiveSurfaceW"` child `HWND` onto a handle whose
     * [DesktopInteractiveSurfaceSpec] was attached by an extension module (e.g. `Canvas2D`, `Video`).
     */
    fun ensureSurfaceChildHwnd(
        handle: Win32HwndHandle,
        owner: DesktopBaseNativeImpl<*>
    ): HWND? {
        if (resolveSpec(handle) == null &&
            handle.attributes["captureBgraPtr"] == null &&
            handle.attributes["captureBgra"] == null &&
            handle.attributes["captureRgba"] == null
        ) {
            return handle.hwnd
        }

        val existing = handle.hwnd
        if (existing != null && IsWindow(existing) != 0) {
            if (handle.actualWin32ClassName != "GenericUIInteractiveSurfaceW") {
                surfaceCachesByHwnd.remove(existing.toLong())?.release()
                Win32ControlMessageRouter.replaceChildHwndInPlace(
                    handle = handle,
                    owner = owner,
                    newWin32ClassName = "GenericUIInteractiveSurfaceW",
                    newDwStyle = WS_CHILD or WS_VISIBLE or WS_CLIPSIBLINGS,
                    installSubclass = false
                )
            }
            trackedSurfaceHandles.add(handle)
            handle.customPaintCallback = { hwnd, hdc, w, h ->
                paintSurfaceToHdc(handle, owner, hwnd, hdc, w, h)
            }
            return handle.hwnd
        }

        val created = Win32ControlMessageRouter.createChildHwnd(
            handle = handle,
            owner = owner,
            win32ClassName = "GenericUIInteractiveSurfaceW",
            dwStyle = WS_CHILD or WS_VISIBLE or WS_CLIPSIBLINGS,
            initialText = "",
            initialWidth = handle.bounds.width.coerceAtLeast(1),
            initialHeight = handle.bounds.height.coerceAtLeast(1),
            installSubclass = false
        )
        handle.customPaintCallback = { hwnd, hdc, w, h ->
            paintSurfaceToHdc(handle, owner, hwnd, hdc, w, h)
        }
        trackedSurfaceHandles.add(handle)
        return created
    }

    fun releaseSurfaceResources(handle: Win32HwndHandle) {
        trackedSurfaceHandles.remove(handle)
        handle.hwnd?.let { hwnd ->
            surfaceCachesByHwnd.remove(hwnd.toLong())?.release()
        }
        surfaceCachesByHwnd.remove(handle.nativePointer)?.release()
    }

    internal fun onSurfaceSourceReset(widget: DesktopNativeWidget) {
        val handle = widget as? Win32HwndHandle ?: return
        handle.hwnd?.let { hwnd ->
            surfaceCachesByHwnd[hwnd.toLong()]?.lastSwapCount = -1L
        }
        surfaceCachesByHwnd[handle.nativePointer]?.lastSwapCount = -1L
        val spec = resolveSpec(handle)
        if ((spec != null && lastSampledSpec === spec) ||
            (handle.interactiveSurfaceSpec != null && lastSampledSpec === handle.interactiveSurfaceSpec)
        ) {
            lastSampledSwapCount = -1L
        }
        if (Win32NativeWindowHost.lastRenderedSurfaceSwapCount > 0L) {
            Win32NativeWindowHost.lastRenderedSurfaceSwapCount = 0L
        }
    }

    /**
     * Computes the aspect-correct presentation rectangle for [handle] mapped into [hostHwnd] client
     * coordinates and syncs it with [Win32NativeWindowHost.updateSurfaceStageRect].
     */
    internal fun syncSurfaceStageRectForHost(handle: Win32HwndHandle, hostHwnd: HWND): Boolean {
        val surfaceHwnd = handle.hwnd ?: return false
        if (IsWindow(surfaceHwnd) == 0 || IsWindow(hostHwnd) == 0) return false
        val spec = resolveSpec(handle) ?: return false
        if (!spec.isActivelyPresenting() && !spec.shouldPaintBlackBackdrop()) return false

        val cw: Int
        val ch: Int
        if (handle.lastAppliedW > 0 && handle.lastAppliedH > 0 && (handle.dwStyle and 0x00B00000L) == 0L) {
            cw = handle.lastAppliedW
            ch = handle.lastAppliedH
        } else {
            val rc = obtainScratchRect()
            if (GetClientRect(surfaceHwnd, rc.ptr) == 0) return false
            cw = (rc.right - rc.left).coerceAtLeast(0)
            ch = (rc.bottom - rc.top).coerceAtLeast(0)
        }
        if (cw <= 0 || ch <= 0) return false

        val relX: Int
        val relY: Int
        val relW: Int
        val relH: Int
        if (fillsContainerDirectly(spec)) {
            relX = 0
            relY = 0
            relW = cw
            relH = ch
        } else {
            val srcW = spec.surfaceWidth().coerceAtLeast(1)
            val srcH = spec.surfaceHeight().coerceAtLeast(1)
            val rect = DesktopInteractiveSurfaceSpec.computePresentationRect(
                cw.toDouble(),
                ch.toDouble(),
                srcW,
                srcH,
                spec
            )
            if (rect.clippedDstW <= 0 || rect.clippedDstH <= 0) return false
            relX = rect.clippedDstX
            relY = rect.clippedDstY
            relW = rect.clippedDstW
            relH = rect.clippedDstH
        }

        val mappedX: Int
        val mappedY: Int
        if (surfaceHwnd == hostHwnd) {
            mappedX = relX
            mappedY = relY
        } else {
            val pt = obtainScratchPoint()
            pt.x = relX
            pt.y = relY
            MapWindowPoints(surfaceHwnd, hostHwnd, pt.ptr, 1u)
            mappedX = pt.x
            mappedY = pt.y
        }
        Win32NativeWindowHost.updateSurfaceStageRect(mappedX, mappedY, relW, relH)
        return true
    }

    internal fun syncTrackedSurfaceRectsForHost(hostHwnd: HWND) {
        if (trackedSurfaceHandles.isEmpty()) return
        for (h in trackedSurfaceHandles) {
            if (h.interactiveSurfaceSpec == null) continue
            val surfHwnd = h.hwnd ?: continue
            if (IsWindow(surfHwnd) != 0 &&
                h.effectiveVisible &&
                IsWindowVisible(surfHwnd) != 0 &&
                GetAncestor(surfHwnd, GA_ROOT.toUInt()) == hostHwnd
            ) {
                syncSurfaceStageRectForHost(h, hostHwnd)
            }
        }
    }

    /**
     * Paints a surface child `HWND`'s latest frame cleanly into [hdc], respecting
     * [DesktopInteractiveSurfaceSpec] presentation geometry and updating VBlank surface swap metrics.
     */
    fun paintSurfaceToHdc(
        handle: Win32HwndHandle,
        owner: DesktopBaseNativeImpl<*>,
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int
    ) {
        if (width <= 0 || height <= 0) return
        val spec = resolveSpec(handle)
        val targetCache = surfaceCachesByHwnd.getOrPut(hwnd.toLong()) { SurfaceDibCache() }

        // Direct 1:1 / fast stretch blit path for full-container interactive surfaces (e.g.
        // ObjectFit.FILL) that avoids allocating/clearing/alpha-fixing an intermediate 8MB DIB on every paint.
        if (spec != null && fillsContainerDirectly(spec)) {
            if (!spec.isActivelyPresenting()) {
                spec.resizeSurface?.invoke(width, height)
            }
            val preSc = spec.swapCount()
            spec.dispatchBeforePresentFrame(preSc, null)
            val finalSc = spec.swapCount()
            val actualSrcW = spec.surfaceWidth().coerceAtLeast(0)
            val actualSrcH = spec.surfaceHeight().coerceAtLeast(0)
            targetCache.lastSwapCount = finalSc
            if (actualSrcW > 0 && actualSrcH > 0) {
                blitSpecPixelsIntoHdc(
                    spec = spec,
                    srcW = actualSrcW,
                    srcH = actualSrcH,
                    srcX = 0,
                    srcY = 0,
                    srcCropW = actualSrcW,
                    srcCropH = actualSrcH,
                    dstDc = hdc,
                    dstX = 0,
                    dstY = 0,
                    dstW = width,
                    dstH = height,
                    fastScale = true
                )
            } else {
                memScoped {
                    val rc = alloc<RECT>()
                    rc.left = 0
                    rc.top = 0
                    rc.right = width
                    rc.bottom = height
                    val bg = spec.resolveBackdropColor()
                    if (bg != null && (bg.r != 0 || bg.g != 0 || bg.b != 0)) {
                        val colorRef = (bg.r and 0xFF) or ((bg.g and 0xFF) shl 8) or ((bg.b and 0xFF) shl 16)
                        val customBrush = CreateSolidBrush(colorRef.toUInt())
                        if (customBrush != null) {
                            FillRect(hdc, rc.ptr, customBrush)
                            DeleteObject(customBrush)
                        }
                    } else {
                        val blackBrush = GetStockObject(BLACK_BRUSH)?.reinterpret<platform.windows.HBRUSH__>()
                        if (blackBrush != null) {
                            FillRect(hdc, rc.ptr, blackBrush)
                        }
                    }
                }
            }
            if (spec.isActivelyPresenting() || spec.shouldPaintBlackBackdrop()) {
                recordStagePlacementForHwnd(hwnd, finalSc, 0, 0, width, height)
            }
            return
        }

        if (spec != null) {
            val ready = ensureStageDibReady(handle, spec, width, height, hdc)
            val srcDc = ready?.dc
            if (srcDc != null) {
                BitBlt(hdc, 0, 0, width, height, srcDc, 0, 0, SRCCOPY)
                return
            }
        }

        val dibPixels = ensureDibForCache(hdc, targetCache, width, height) ?: return
        val dibDc = targetCache.dc ?: return
        fillDibBackdrop(dibDc, width, height, spec)
        GdiFlush()
        BitBlt(hdc, 0, 0, width, height, dibDc, 0, 0, SRCCOPY)
    }

    private fun fillDibBackdrop(
        dibDc: HDC,
        width: Int,
        height: Int,
        spec: DesktopInteractiveSurfaceSpec?
    ) {
        val resolvedBg = spec?.resolveBackdropColor()
        memScoped {
            val rc = alloc<RECT>()
            rc.left = 0
            rc.top = 0
            rc.right = width
            rc.bottom = height
            if (resolvedBg != null && (resolvedBg.r != 0 || resolvedBg.g != 0 || resolvedBg.b != 0)) {
                val colorRef = (resolvedBg.r and 0xFF) or ((resolvedBg.g and 0xFF) shl 8) or ((resolvedBg.b and 0xFF) shl 16)
                val customBrush = CreateSolidBrush(colorRef.toUInt())
                if (customBrush != null) {
                    FillRect(dibDc, rc.ptr, customBrush)
                    DeleteObject(customBrush)
                }
            } else {
                val blackBrush = GetStockObject(BLACK_BRUSH)?.reinterpret<platform.windows.HBRUSH__>()
                if (blackBrush != null) {
                    FillRect(dibDc, rc.ptr, blackBrush)
                }
            }
        }
    }

    private fun fillDibMarginStrips(
        dibDc: HDC,
        width: Int,
        height: Int,
        clipL: Int,
        clipT: Int,
        clipR: Int,
        clipB: Int,
        spec: DesktopInteractiveSurfaceSpec?
    ) {
        if (clipL <= 0 && clipT <= 0 && clipR >= width && clipB >= height) return
        val clampedT = clipT.coerceIn(0, height)
        val clampedB = clipB.coerceIn(clampedT, height)
        val clampedL = clipL.coerceIn(0, width)
        val clampedR = clipR.coerceIn(clampedL, width)
        val resolvedBg = spec?.resolveBackdropColor()
        val isCustom = resolvedBg != null && (resolvedBg.r != 0 || resolvedBg.g != 0 || resolvedBg.b != 0)
        val customBrush: HBRUSH? = if (isCustom) {
            val colorRef = (resolvedBg!!.r and 0xFF) or ((resolvedBg.g and 0xFF) shl 8) or ((resolvedBg.b and 0xFF) shl 16)
            CreateSolidBrush(colorRef.toUInt())
        } else {
            null
        }
        val brush: HBRUSH = customBrush
            ?: GetStockObject(BLACK_BRUSH)?.reinterpret<platform.windows.HBRUSH__>()
            ?: return
        try {
            memScoped {
                val rc = alloc<RECT>()
                if (clampedT > 0) {
                    rc.left = 0; rc.top = 0; rc.right = width; rc.bottom = clampedT
                    FillRect(dibDc, rc.ptr, brush)
                }
                if (clampedB < height) {
                    rc.left = 0; rc.top = clampedB; rc.right = width; rc.bottom = height
                    FillRect(dibDc, rc.ptr, brush)
                }
                if (clampedB > clampedT) {
                    if (clampedL > 0) {
                        rc.left = 0; rc.top = clampedT; rc.right = clampedL; rc.bottom = clampedB
                        FillRect(dibDc, rc.ptr, brush)
                    }
                    if (clampedR < width) {
                        rc.left = clampedR; rc.top = clampedT; rc.right = width; rc.bottom = clampedB
                        FillRect(dibDc, rc.ptr, brush)
                    }
                }
            }
        } finally {
            if (customBrush != null) {
                DeleteObject(customBrush)
            }
        }
    }

    private fun presentSpecToStageDib(
        spec: DesktopInteractiveSurfaceSpec,
        cache: SurfaceDibCache,
        containerW: Int,
        containerH: Int
    ): PresentedFrame? {
        val dibDc = cache.dc ?: return null
        val fillsDirect = fillsContainerDirectly(spec)
        val srcW = spec.surfaceWidth().coerceAtLeast(1)
        val srcH = spec.surfaceHeight().coerceAtLeast(1)
        val initialRect = if (fillsDirect) {
            null
        } else {
            DesktopInteractiveSurfaceSpec.computePresentationRect(
                containerW.toDouble(),
                containerH.toDouble(),
                srcW,
                srcH,
                spec
            )
        }
        if (initialRect != null && (initialRect.clippedDstW <= 0 || initialRect.clippedDstH <= 0)) {
            return null
        }

        val activelyPresenting = spec.isActivelyPresenting()
        if (!activelyPresenting) {
            val resizeW = initialRect?.dstW?.roundToInt()?.coerceAtLeast(1) ?: containerW
            val resizeH = initialRect?.dstH?.roundToInt()?.coerceAtLeast(1) ?: containerH
            spec.resizeSurface?.invoke(resizeW, resizeH)
        }

        val preSc = spec.swapCount()
        spec.dispatchBeforePresentFrame(preSc, null)
        val finalSc = spec.swapCount()

        val actualSrcW = spec.surfaceWidth().coerceAtLeast(0)
        val actualSrcH = spec.surfaceHeight().coerceAtLeast(0)
        val actualRect = if (fillsDirect) {
            SystemSurfacePresentationRect(
                dstX = 0.0,
                dstY = 0.0,
                dstW = containerW.toDouble(),
                dstH = containerH.toDouble(),
                srcX = 0,
                srcY = 0,
                srcW = actualSrcW.coerceAtLeast(1),
                srcH = actualSrcH.coerceAtLeast(1),
                clippedDstX = 0,
                clippedDstY = 0,
                clippedDstW = containerW,
                clippedDstH = containerH
            )
        } else if (initialRect != null && (actualSrcW <= 0 || actualSrcH <= 0 || (actualSrcW == srcW && actualSrcH == srcH))) {
            initialRect
        } else {
            DesktopInteractiveSurfaceSpec.computePresentationRect(
                containerW.toDouble(),
                containerH.toDouble(),
                actualSrcW.coerceAtLeast(1),
                actualSrcH.coerceAtLeast(1),
                spec
            )
        }

        var blitted = false
        val hasSrc = actualSrcW > 0 && actualSrcH > 0 && actualRect.clippedDstW > 0 && actualRect.clippedDstH > 0
        val fastScale = spec.preferHardwareStretchBlit || activelyPresenting
        if (hasSrc) {
            fillDibMarginStrips(
                dibDc = dibDc,
                width = containerW,
                height = containerH,
                clipL = actualRect.clippedDstX,
                clipT = actualRect.clippedDstY,
                clipR = actualRect.clippedDstX + actualRect.clippedDstW,
                clipB = actualRect.clippedDstY + actualRect.clippedDstH,
                spec = spec
            )
            blitSpecPixelsIntoHdc(
                spec = spec,
                srcW = actualSrcW,
                srcH = actualSrcH,
                srcX = actualRect.srcX,
                srcY = actualRect.srcY,
                srcCropW = actualRect.srcW,
                srcCropH = actualRect.srcH,
                dstDc = dibDc,
                dstX = actualRect.clippedDstX,
                dstY = actualRect.clippedDstY,
                dstW = actualRect.clippedDstW,
                dstH = actualRect.clippedDstH,
                fastScale = fastScale
            )
            cache.needsCpuFlush = true
            blitted = true
        } else {
            fillDibBackdrop(dibDc, containerW, containerH, spec)
            cache.needsCpuFlush = true
        }
        return PresentedFrame(actualRect, finalSc, blitted)
    }

    private fun ensureStageDibReady(
        handle: Win32HwndHandle,
        spec: DesktopInteractiveSurfaceSpec,
        width: Int,
        height: Int,
        refDc: HDC?
    ): SurfaceDibCache? {
        if (width <= 0 || height <= 0) return null
        val cacheKey = handle.hwnd?.toLong() ?: handle.nativePointer
        val targetCache = surfaceCachesByHwnd.getOrPut(cacheKey) { SurfaceDibCache() }
        val sc = spec.swapCount()
        if (sc == 0L && targetCache.lastSwapCount > 0L) {
            targetCache.lastSwapCount = -1L
        }
        if (sc > 0L &&
            targetCache.dc != null &&
            targetCache.pixels != null &&
            targetCache.width == width &&
            targetCache.height == height &&
            targetCache.lastSwapCount == sc
        ) {
            return targetCache
        }
        ensureDibForCache(refDc, targetCache, width, height) ?: return null
        val presented = presentSpecToStageDib(spec, targetCache, width, height)
        if (presented != null) {
            targetCache.lastSwapCount = presented.swapCount
            val hwnd = handle.hwnd
            if (hwnd != null && (spec.isActivelyPresenting() || spec.shouldPaintBlackBackdrop())) {
                val actualRect = presented.rect
                recordStagePlacementForHwnd(
                    hwnd = hwnd,
                    swapCount = presented.swapCount,
                    vx = actualRect.clippedDstX,
                    vy = actualRect.clippedDstY,
                    vw = actualRect.clippedDstW,
                    vh = actualRect.clippedDstH
                )
            }
        }
        return targetCache
    }

    internal fun tryCopyStageSubRectToArgb(
        handle: Win32HwndHandle,
        spec: DesktopInteractiveSurfaceSpec,
        stageW: Int,
        stageH: Int,
        ox: Int,
        oy: Int,
        cw: Int,
        ch: Int,
        dstArgb: IntArray,
        fixOpaqueAlpha: Boolean = true
    ): Boolean {
        if (stageW <= 0 || stageH <= 0 || cw <= 0 || ch <= 0 || dstArgb.size < cw * ch || fillsContainerDirectly(spec)) {
            return false
        }
        val ready = ensureStageDibReady(handle, spec, stageW, stageH, null) ?: return false
        if (ready.needsCpuFlush) {
            GdiFlush()
            ready.needsCpuFlush = false
        }
        val srcPixels = ready.pixels ?: return false
        val stride = ready.width
        val readyH = ready.height
        if (stride <= 0 || readyH <= 0) return false
        if (ox >= 0 && oy >= 0 && ox + cw <= stride && oy + ch <= readyH) {
            dstArgb.usePinned { dstPin ->
                val dstPtr = dstPin.addressOf(0)
                if (ox == 0 && cw == stride) {
                    memcpy(dstPtr, srcPixels + oy * stride, (cw * ch * 4).toULong())
                } else {
                    val rowBytes = (cw * 4).toULong()
                    for (py in 0 until ch) {
                        memcpy(dstPtr + py * cw, srcPixels + ((oy + py) * stride + ox), rowBytes)
                    }
                }
            }
        } else {
            val maxSrcX = (minOf(stageW, stride) - 1).coerceAtLeast(0)
            val maxSrcY = (minOf(stageH, readyH) - 1).coerceAtLeast(0)
            val validX0 = maxOf(0, -ox).coerceAtMost(cw)
            val validX1 = minOf(cw, maxSrcX + 1 - ox).coerceAtLeast(validX0)
            val copySpan = validX1 - validX0
            val copyBytes = (copySpan * 4).toULong()
            val srcStartX = (ox + validX0).coerceIn(0, maxSrcX)
            val clampedEdgeX = ox.coerceIn(0, maxSrcX)
            dstArgb.usePinned { dstPin ->
                val dstPtr = dstPin.addressOf(0)
                for (py in 0 until ch) {
                    val sy = (oy + py).coerceIn(0, maxSrcY)
                    val dstRow = py * cw
                    val srcRow = sy * stride
                    if (copySpan > 0) {
                        memcpy(dstPtr + (dstRow + validX0), srcPixels + (srcRow + srcStartX), copyBytes)
                        if (validX0 > 0) {
                            val leftWord = dstArgb[dstRow + validX0]
                            dstArgb.fill(leftWord, dstRow, dstRow + validX0)
                        }
                        if (validX1 < cw) {
                            val rightWord = dstArgb[dstRow + validX1 - 1]
                            dstArgb.fill(rightWord, dstRow + validX1, dstRow + cw)
                        }
                    } else {
                        memcpy(dstPtr + dstRow, srcPixels + (srcRow + clampedEdgeX), 4uL)
                        val edgeWord = dstArgb[dstRow]
                        dstArgb.fill(edgeWord, dstRow, dstRow + cw)
                    }
                }
            }
        }
        if (fixOpaqueAlpha) {
            val total = cw * ch
            for (i in 0 until total) {
                dstArgb[i] = dstArgb[i] or 0xFF000000.toInt()
            }
        }
        return true
    }

    internal fun tryBlitStageSubRectToHdc(
        handle: Win32HwndHandle,
        spec: DesktopInteractiveSurfaceSpec,
        stageW: Int,
        stageH: Int,
        ox: Int,
        oy: Int,
        cw: Int,
        ch: Int,
        dstHdc: HDC,
        dstX: Int,
        dstY: Int
    ): Boolean {
        if (stageW <= 0 || stageH <= 0 || cw <= 0 || ch <= 0 || fillsContainerDirectly(spec)) {
            return false
        }
        if (ox < 0 || oy < 0 || ox + cw > stageW || oy + ch > stageH) {
            return false
        }
        val ready = ensureStageDibReady(handle, spec, stageW, stageH, dstHdc) ?: return false
        val srcDc = ready.dc ?: return false
        BitBlt(dstHdc, dstX, dstY, cw, ch, srcDc, ox, oy, SRCCOPY)
        return true
    }

    private fun recordStagePlacementForHwnd(
        hwnd: HWND,
        swapCount: Long,
        vx: Int,
        vy: Int,
        vw: Int,
        vh: Int
    ) {
        val rootAncestor = GetAncestor(hwnd, GA_ROOT.toUInt())
            ?.takeIf { IsWindow(it) != 0 && it != Win32ControlMessageRouter.getOrCreateParkingHwnd() }
        val topWindow = rootAncestor ?: Win32NativeWindowHost.activeHwnd
        val mx: Int
        val my: Int
        if (topWindow != null && IsWindow(topWindow) != 0) {
            val pt = obtainScratchPoint()
            pt.x = vx
            pt.y = vy
            MapWindowPoints(hwnd, topWindow, pt.ptr, 1u)
            mx = pt.x
            my = pt.y
        } else {
            mx = vx
            my = vy
        }
        Win32NativeWindowHost.recordSurfaceStageSwap(
            swapCount,
            mx,
            my,
            mx + vw,
            my + vh
        )
        if (vw > 0 && vh > 0) {
            Win32NativeWindowHost.updateSurfaceStageRect(mx, my, vw, vh)
        }
    }

    /**
     * Directly samples only the requested sub-rectangle `(ox, oy, capW x capH)` of [spec] into
     * [dstArgb] (top-down ARGB ints with forced `0xFF` alpha), avoiding full-stage GDI DIB
     * stretch + 2MB buffer copies when compositing small translucent / `backdrop-filter` overlays.
     */
    internal fun sampleSpecSubRectIntoArgb(
        spec: DesktopInteractiveSurfaceSpec,
        stageW: Int,
        stageH: Int,
        ox: Int,
        oy: Int,
        capW: Int,
        capH: Int,
        dstArgb: IntArray
    ): Boolean {
        if (stageW <= 0 || stageH <= 0 || capW <= 0 || capH <= 0 || dstArgb.size < capW * capH) {
            return false
        }
        val sc = spec.swapCount()
        if (sc == 0L || spec !== lastSampledSpec || sc != lastSampledSwapCount) {
            spec.dispatchBeforePresentFrame(sc, null)
            lastSampledSpec = spec
            lastSampledSwapCount = spec.swapCount()
        }
        val resolvedBg = spec.resolveBackdropColor()
        val backdropArgb: Int = if (resolvedBg != null) {
            (0xFF shl 24) or ((resolvedBg.r and 0xFF) shl 16) or ((resolvedBg.g and 0xFF) shl 8) or (resolvedBg.b and 0xFF)
        } else {
            0xFF000000.toInt()
        }
        val srcW = spec.surfaceWidth()
        val srcH = spec.surfaceHeight()
        if (srcW <= 0 || srcH <= 0) {
            dstArgb.fill(backdropArgb, 0, capW * capH)
            return true
        }
        val pres = if (fillsContainerDirectly(spec)) {
            SystemSurfacePresentationRect(
                dstX = 0.0,
                dstY = 0.0,
                dstW = stageW.toDouble(),
                dstH = stageH.toDouble(),
                srcX = 0,
                srcY = 0,
                srcW = srcW,
                srcH = srcH,
                clippedDstX = 0,
                clippedDstY = 0,
                clippedDstW = stageW,
                clippedDstH = stageH
            )
        } else {
            DesktopInteractiveSurfaceSpec.computePresentationRect(
                stageW.toDouble(),
                stageH.toDouble(),
                srcW,
                srcH,
                spec
            )
        }
        if (pres.clippedDstW <= 0 || pres.clippedDstH <= 0) {
            dstArgb.fill(backdropArgb, 0, capW * capH)
            return true
        }

        if (scratchSampleSrcX.size < capW) {
            scratchSampleSrcX = IntArray(capW)
        }
        val srcXMap = scratchSampleSrcX
        val maxStageX = stageW - 1
        val maxStageY = stageH - 1
        val clipLeft = pres.clippedDstX
        val clipRight = clipLeft + pres.clippedDstW
        val clipTop = pres.clippedDstY
        val clipBottom = clipTop + pres.clippedDstH
        for (px in 0 until capW) {
            val hx = (ox + px).coerceIn(0, maxStageX)
            srcXMap[px] = if (hx < clipLeft || hx >= clipRight) {
                -1
            } else {
                (pres.srcX + ((hx - clipLeft).toLong() * pres.srcW / pres.clippedDstW).toInt()).coerceIn(0, srcW - 1)
            }
        }

        val ptrPair = spec.acquireBgraPtr?.invoke()
        val rawPtr = ptrPair?.first
        val ptrStrideBytes = DesktopInteractiveSurfaceSpec.resolveBgraRowStrideBytes(srcW, srcH, ptrPair?.second ?: 0)
        val bytePtr: CPointer<ByteVar>? = when (rawPtr) {
            is CPointer<*> -> rawPtr.reinterpret()
            is Long -> if (rawPtr != 0L) rawPtr.toCPointer() else null
            else -> null
        }

        if (bytePtr != null && ptrStrideBytes >= srcW * 4) {
            sampleBgraPtrRows(
                srcBytes = bytePtr,
                strideBytes = ptrStrideBytes,
                srcW = srcW,
                srcH = srcH,
                pres = pres,
                oy = oy,
                maxStageY = maxStageY,
                clipTop = clipTop,
                clipBottom = clipBottom,
                capW = capW,
                capH = capH,
                srcXMap = srcXMap,
                backdropArgb = backdropArgb,
                dstArgb = dstArgb
            )
            return true
        }

        val bgraBytes = spec.captureBgra?.invoke()
        if (bgraBytes != null && bgraBytes.size >= srcW * srcH * 4) {
            bgraBytes.usePinned { bgraPin ->
                sampleBgraPtrRows(
                    srcBytes = bgraPin.addressOf(0),
                    strideBytes = srcW * 4,
                    srcW = srcW,
                    srcH = srcH,
                    pres = pres,
                    oy = oy,
                    maxStageY = maxStageY,
                    clipTop = clipTop,
                    clipBottom = clipBottom,
                    capW = capW,
                    capH = capH,
                    srcXMap = srcXMap,
                    backdropArgb = backdropArgb,
                    dstArgb = dstArgb
                )
            }
            return true
        }

        val rgbaBytes = spec.captureRgba?.invoke()
        if (rgbaBytes != null && rgbaBytes.size >= srcW * srcH * 4) {
            val rowBytes = srcW * 4
            for (py in 0 until capH) {
                val hy = (oy + py).coerceIn(0, maxStageY)
                val dstRow = py * capW
                if (hy < clipTop || hy >= clipBottom) {
                    dstArgb.fill(backdropArgb, dstRow, dstRow + capW)
                } else {
                    val sy = (pres.srcY + ((hy - clipTop).toLong() * pres.srcH / pres.clippedDstH).toInt()).coerceIn(0, srcH - 1)
                    val srcRowOff = sy * rowBytes
                    for (px in 0 until capW) {
                        val sx = srcXMap[px]
                        if (sx < 0) {
                            dstArgb[dstRow + px] = backdropArgb
                        } else {
                            val off = srcRowOff + (sx shl 2)
                            val r = rgbaBytes[off].toInt() and 0xFF
                            val g = rgbaBytes[off + 1].toInt() and 0xFF
                            val b = rgbaBytes[off + 2].toInt() and 0xFF
                            dstArgb[dstRow + px] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                }
            }
            return true
        }

        return false
    }

    private fun sampleBgraPtrRows(
        srcBytes: CPointer<ByteVar>,
        strideBytes: Int,
        srcW: Int,
        srcH: Int,
        pres: SystemSurfacePresentationRect,
        oy: Int,
        maxStageY: Int,
        clipTop: Int,
        clipBottom: Int,
        capW: Int,
        capH: Int,
        srcXMap: IntArray,
        backdropArgb: Int,
        dstArgb: IntArray
    ) {
        var minSx = srcW
        var maxSx = -1
        for (px in 0 until capW) {
            val sx = srcXMap[px]
            if (sx >= 0) {
                if (sx < minSx) minSx = sx
                if (sx > maxSx) maxSx = sx
            }
        }
        if (minSx > maxSx) {
            dstArgb.fill(backdropArgb, 0, capW * capH)
            return
        }
        val spanPx = maxSx - minSx + 1
        if (scratchSampleRowInts.size < spanPx) {
            scratchSampleRowInts = IntArray(spanPx)
        }
        val rowInts = scratchSampleRowInts
        val spanBytesULong = (spanPx * 4).toULong()
        val minSrcByteOffset = minSx.toLong() * 4L
        var lastCopiedSy = -1
        rowInts.usePinned { rowPin ->
            val rowAddr = rowPin.addressOf(0)
            for (py in 0 until capH) {
                val hy = (oy + py).coerceIn(0, maxStageY)
                val dstRow = py * capW
                if (hy < clipTop || hy >= clipBottom) {
                    dstArgb.fill(backdropArgb, dstRow, dstRow + capW)
                } else {
                    val sy = (pres.srcY + ((hy - clipTop).toLong() * pres.srcH / pres.clippedDstH).toInt()).coerceIn(0, srcH - 1)
                    if (sy != lastCopiedSy) {
                        val srcRowPtr = srcBytes + (sy.toLong() * strideBytes.toLong() + minSrcByteOffset)
                        memcpy(rowAddr, srcRowPtr, spanBytesULong)
                        lastCopiedSy = sy
                    }
                    for (px in 0 until capW) {
                        val sx = srcXMap[px]
                        dstArgb[dstRow + px] = if (sx < 0) backdropArgb else (rowInts[sx - minSx] or 0xFF000000.toInt())
                    }
                }
            }
        }
    }

    /**
     * Renders [spec] directly into an ARGB top-down pixel array `[0 .. dstW * dstH)` (filling letterbox
     * borders with opaque black) for [Win32LayeredStageHostHwnd] backdrop compositing.
     */
    fun renderSpecIntoArgbBuffer(
        handle: Win32HwndHandle,
        spec: DesktopInteractiveSurfaceSpec,
        dstArgb: IntArray,
        dstW: Int,
        dstH: Int,
        refDc: HDC? = null
    ) {
        if (dstW <= 0 || dstH <= 0 || dstArgb.size < dstW * dstH) return
        val cacheKey = handle.hwnd?.toLong() ?: handle.nativePointer
        val cache = surfaceCachesByHwnd.getOrPut(cacheKey) { SurfaceDibCache() }
        val dib = ensureDibForCache(refDc, cache, dstW, dstH) ?: return
        val dibDc = cache.dc ?: return

        val pixelCount = dstW * dstH
        val byteCount = (pixelCount * 4).toULong()
        fillDibBackdrop(dibDc, dstW, dstH, spec)
        val presented = presentSpecToDibDc(handle, spec, dibDc, dstW, dstH)
        if (presented != null) {
            cache.lastSwapCount = presented.swapCount
        }
        GdiFlush()
        dstArgb.usePinned { pinned ->
            memcpy(pinned.addressOf(0), dib, byteCount)
        }
        for (i in 0 until pixelCount) {
            dstArgb[i] = dstArgb[i] or 0xFF000000.toInt()
        }
    }

    private data class PresentedFrame(
        val rect: SystemSurfacePresentationRect,
        val swapCount: Long,
        val blitted: Boolean
    )

    private fun fillsContainerDirectly(spec: DesktopInteractiveSurfaceSpec): Boolean =
        spec.resolveContentFitMode() == ObjectFit.FILL &&
            spec.defaultAspectRatio == null &&
            spec.contentAspectRatio == null

    private fun presentSpecToDibDc(
        handle: Win32HwndHandle,
        spec: DesktopInteractiveSurfaceSpec,
        dibDc: HDC,
        containerW: Int,
        containerH: Int
    ): PresentedFrame? {
        val fillsContainerDirectly = fillsContainerDirectly(spec)
        val srcW = spec.surfaceWidth().coerceAtLeast(1)
        val srcH = spec.surfaceHeight().coerceAtLeast(1)
        val initialRect = if (fillsContainerDirectly) {
            null
        } else {
            DesktopInteractiveSurfaceSpec.computePresentationRect(
                containerW.toDouble(),
                containerH.toDouble(),
                srcW,
                srcH,
                spec
            )
        }
        if (initialRect != null && (initialRect.clippedDstW <= 0 || initialRect.clippedDstH <= 0)) {
            return null
        }

        if (!spec.isActivelyPresenting()) {
            val resizeW = initialRect?.dstW?.roundToInt()?.coerceAtLeast(1) ?: containerW
            val resizeH = initialRect?.dstH?.roundToInt()?.coerceAtLeast(1) ?: containerH
            spec.resizeSurface?.invoke(resizeW, resizeH)
        }

        val preSc = spec.swapCount()
        spec.dispatchBeforePresentFrame(preSc, null)
        val finalSc = spec.swapCount()

        val actualSrcW = spec.surfaceWidth().coerceAtLeast(0)
        val actualSrcH = spec.surfaceHeight().coerceAtLeast(0)
        val actualRect = if (fillsContainerDirectly) {
            SystemSurfacePresentationRect(
                dstX = 0.0,
                dstY = 0.0,
                dstW = containerW.toDouble(),
                dstH = containerH.toDouble(),
                srcX = 0,
                srcY = 0,
                srcW = actualSrcW.coerceAtLeast(1),
                srcH = actualSrcH.coerceAtLeast(1),
                clippedDstX = 0,
                clippedDstY = 0,
                clippedDstW = containerW,
                clippedDstH = containerH
            )
        } else if (initialRect != null && (actualSrcW <= 0 || actualSrcH <= 0 || (actualSrcW == srcW && actualSrcH == srcH))) {
            initialRect
        } else {
            DesktopInteractiveSurfaceSpec.computePresentationRect(
                containerW.toDouble(),
                containerH.toDouble(),
                actualSrcW.coerceAtLeast(1),
                actualSrcH.coerceAtLeast(1),
                spec
            )
        }

        var blitted = false
        if (actualSrcW > 0 && actualSrcH > 0 && actualRect.clippedDstW > 0 && actualRect.clippedDstH > 0) {
            blitSpecPixelsIntoHdc(
                spec = spec,
                srcW = actualSrcW,
                srcH = actualSrcH,
                srcX = actualRect.srcX,
                srcY = actualRect.srcY,
                srcCropW = actualRect.srcW,
                srcCropH = actualRect.srcH,
                dstDc = dibDc,
                dstX = actualRect.clippedDstX,
                dstY = actualRect.clippedDstY,
                dstW = actualRect.clippedDstW,
                dstH = actualRect.clippedDstH,
                fastScale = spec.preferHardwareStretchBlit || spec.isActivelyPresenting()
            )
            blitted = true
        }
        return PresentedFrame(actualRect, finalSc, blitted)
    }

    /**
     * Returns `true` when at least one tracked interactive/video surface `HWND` is mounted.
     */
    internal fun hasAnyTrackedSurfaces(): Boolean = trackedSurfaceHandles.isNotEmpty()

    /**
     * Checks mounted surface `HWND`s and invalidates ONLY those whose `swapCount()` has changed
     * since the last rendered frame (or whose DIB cache has not yet been populated), allowing
     * synchronous `UpdateWindow` repaints to pick up frames decoded on background threads.
     */
    internal fun invalidateSurfacesWithNewSwap(): Boolean {
        var anyInvalidated = false
        val snapshot = trackedSurfaceHandles.toList()
        for (handle in snapshot) {
            if (handle.disposed) {
                releaseSurfaceResources(handle)
                continue
            }
            val hwnd = handle.hwnd ?: continue
            if (IsWindow(hwnd) == 0 || IsWindowVisible(hwnd) == 0) continue
            val spec = resolveSpec(handle) ?: continue
            val sc = spec.swapCount()
            val cache = surfaceCachesByHwnd[hwnd.toLong()]
            if (cache == null || cache.lastSwapCount != sc) {
                anyInvalidated = true
                val parent = handle.parentHwnd
                if (parent != null && Win32LayeredStageHostHwnd.isStageHostHwnd(parent)) {
                    Win32LayeredStageHostHwnd.notifyStageSurfaceFrameAdvanced(parent)
                } else {
                    InvalidateRect(hwnd, null, 0)
                }
            }
        }
        return anyInvalidated
    }

    /**
     * Steps all mounted active interactive/video surface `HWND`s on a VBlank tick, returning `true`
     * when at least one surface swapped and scheduled an isolated stage repaint.
     */
    fun stepVBlankSurfaces(nowMs: Double?): Boolean {
        var anySwapped = false
        val snapshot = trackedSurfaceHandles.toList()
        for (handle in snapshot) {
            if (handle.disposed) {
                releaseSurfaceResources(handle)
                continue
            }
            val hwnd = handle.hwnd ?: continue
            if (IsWindow(hwnd) == 0) continue
            val spec = resolveSpec(handle) ?: continue
            val isActive = spec.isActivelyPresenting()
            val sc = spec.swapCount()
            spec.dispatchBeforePresentFrame(sc, nowMs)
            val newSc = spec.swapCount()
            val cache = surfaceCachesByHwnd[hwnd.toLong()]
            if (isActive || cache == null || cache.lastSwapCount != newSc) {
                anySwapped = true
                val parent = handle.parentHwnd
                if (parent != null && Win32LayeredStageHostHwnd.isStageHostHwnd(parent)) {
                    Win32LayeredStageHostHwnd.notifyStageSurfaceFrameAdvanced(parent)
                } else {
                    InvalidateRect(hwnd, null, 0)
                }
            }
        }
        return anySwapped
    }

    fun resolveSpec(handle: Win32HwndHandle): DesktopInteractiveSurfaceSpec? =
        handle.interactiveSurfaceSpec
            ?: (handle.attributes["interactiveSurfaceSpec"] as? DesktopInteractiveSurfaceSpec)
            ?: (handle.attributes["systemInteractiveSurfaceSpec"] as? SystemInteractiveSurfaceSpec)?.let {
                DesktopInteractiveSurfaceSpec.fromSystemSpec(it)
            }

    private fun blitSpecPixelsIntoHdc(
        spec: DesktopInteractiveSurfaceSpec,
        srcW: Int,
        srcH: Int,
        srcX: Int,
        srcY: Int,
        srcCropW: Int,
        srcCropH: Int,
        dstDc: HDC,
        dstX: Int,
        dstY: Int,
        dstW: Int,
        dstH: Int,
        fastScale: Boolean = false
    ) {
        if (srcCropW <= 0 || srcCropH <= 0 || dstW <= 0 || dstH <= 0) return
        val ptrPair = spec.acquireBgraPtr?.invoke()
        val rawPtr = ptrPair?.first
        val strideBytes = DesktopInteractiveSurfaceSpec.resolveBgraRowStrideBytes(srcW, srcH, ptrPair?.second ?: 0)
        val bytePtr: CPointer<ByteVar>? = when (rawPtr) {
            is CPointer<*> -> rawPtr.reinterpret()
            is Long -> if (rawPtr != 0L) rawPtr.toCPointer() else null
            else -> null
        }

        if (bytePtr != null && strideBytes >= srcW * 4) {
            drawRawBgraPtrToDc(bytePtr, strideBytes, srcW, srcH, srcX, srcY, srcCropW, srcCropH, dstDc, dstX, dstY, dstW, dstH, fastScale)
            return
        }

        val bgraBytes = spec.captureBgra?.invoke()
        if (bgraBytes != null && bgraBytes.size >= srcW * srcH * 4) {
            bgraBytes.usePinned { pinned ->
                drawRawBgraPtrToDc(pinned.addressOf(0), srcW * 4, srcW, srcH, srcX, srcY, srcCropW, srcCropH, dstDc, dstX, dstY, dstW, dstH, fastScale)
            }
            return
        }

        val rgbaBytes = spec.captureRgba?.invoke()
        if (rgbaBytes != null && rgbaBytes.size >= srcW * srcH * 4) {
            val converted = ByteArray(srcW * srcH * 4)
            var idx = 0
            val totalBytes = srcW * srcH * 4
            while (idx + 3 < totalBytes) {
                converted[idx] = rgbaBytes[idx + 2]
                converted[idx + 1] = rgbaBytes[idx + 1]
                converted[idx + 2] = rgbaBytes[idx]
                converted[idx + 3] = rgbaBytes[idx + 3]
                idx += 4
            }
            converted.usePinned { pinned ->
                drawRawBgraPtrToDc(pinned.addressOf(0), srcW * 4, srcW, srcH, srcX, srcY, srcCropW, srcCropH, dstDc, dstX, dstY, dstW, dstH, fastScale)
            }
        }
    }

    private fun drawRawBgraPtrToDc(
        srcBytes: CPointer<ByteVar>,
        strideBytes: Int,
        fullSrcW: Int,
        fullSrcH: Int,
        srcX: Int,
        srcY: Int,
        srcCropW: Int,
        srcCropH: Int,
        dstDc: HDC,
        dstX: Int,
        dstY: Int,
        dstW: Int,
        dstH: Int,
        fastScale: Boolean = false
    ) {
        if (fullSrcW <= 0 || fullSrcH <= 0 || srcCropW <= 0 || srcCropH <= 0 || dstW <= 0 || dstH <= 0) return
        val isDirectOneToOne = srcX == 0 && srcY == 0 && srcCropW == fullSrcW && srcCropH == fullSrcH &&
            dstW == srcCropW && dstH == srcCropH
        memScoped {
            val bmi = alloc<BITMAPINFO>()
            bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
            bmi.bmiHeader.biWidth = strideBytes / 4
            bmi.bmiHeader.biHeight = -fullSrcH
            bmi.bmiHeader.biPlanes = 1u
            bmi.bmiHeader.biBitCount = 32u
            bmi.bmiHeader.biCompression = BI_RGB.toUInt()
            if (isDirectOneToOne) {
                SetDIBitsToDevice(
                    dstDc,
                    dstX,
                    dstY,
                    dstW.toUInt(),
                    dstH.toUInt(),
                    0,
                    0,
                    0u,
                    fullSrcH.toUInt(),
                    srcBytes,
                    bmi.ptr,
                    DIB_RGB_COLORS.toUInt()
                )
            } else {
                SetStretchBltMode(dstDc, if (fastScale) COLORONCOLOR else STRETCH_HALFTONE)
                StretchDIBits(
                    dstDc,
                    dstX,
                    dstY,
                    dstW,
                    dstH,
                    srcX,
                    srcY,
                    srcCropW,
                    srcCropH,
                    srcBytes,
                    bmi.ptr,
                    DIB_RGB_COLORS.toUInt(),
                    SRCCOPY
                )
            }
        }
    }

    private fun ensureDibForCache(
        refDc: HDC?,
        cache: SurfaceDibCache,
        w: Int,
        h: Int
    ): CPointer<UIntVar>? {
        if (cache.dc != null && cache.pixels != null && cache.width == w && cache.height == h) {
            return cache.pixels
        }
        cache.release()
        val dc = CreateCompatibleDC(refDc) ?: return null
        val ok = memScoped {
            val bmi = alloc<BITMAPINFO>()
            bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
            bmi.bmiHeader.biWidth = w
            bmi.bmiHeader.biHeight = -h
            bmi.bmiHeader.biPlanes = 1u
            bmi.bmiHeader.biBitCount = 32u
            bmi.bmiHeader.biCompression = BI_RGB.toUInt()
            val bitsPtrVar = alloc<COpaquePointerVar>()
            val bmp = CreateDIBSection(dc, bmi.ptr, DIB_RGB_COLORS.toUInt(), bitsPtrVar.ptr, null, 0u)
            val pixels = bitsPtrVar.value?.reinterpret<UIntVar>()
            if (bmp == null || pixels == null) {
                if (bmp != null) DeleteObject(bmp)
                false
            } else {
                cache.dc = dc
                cache.oldBmp = SelectObject(dc, bmp)
                cache.bmp = bmp
                cache.pixels = pixels
                cache.width = w
                cache.height = h
                true
            }
        }
        if (!ok) {
            DeleteDC(dc)
            return null
        }
        return cache.pixels
    }
}
