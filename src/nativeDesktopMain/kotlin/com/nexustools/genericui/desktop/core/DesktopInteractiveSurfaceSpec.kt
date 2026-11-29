package com.nexustools.genericui.desktop.core

import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.system.surface.SystemInteractiveSurfaceSpec
import com.nexustools.genericui.system.surface.SystemSurfacePresentationRect

/**
 * Generic pixel/hardware surface descriptor attached to a [DesktopNativeWidget] by surface-providing
 * extensions (`:extensions:media`, `:extensions:canvas2d`, `:extensions:canvas3d`) so desktop backends
 * can composite and scale live surfaces without referencing extension-specific types or tag names.
 */
class DesktopInteractiveSurfaceSpec(
    val surfaceWidth: () -> Int,
    val surfaceHeight: () -> Int,
    val swapCount: () -> Long,
    val acquireBgraPtr: (() -> Pair<Any?, Int>)? = null,
    val captureBgra: (() -> ByteArray)? = null,
    val captureRgba: (() -> ByteArray)? = null,
    val resizeSurface: ((Int, Int) -> Unit)? = null,
    val preferHardwareStretchBlit: Boolean = false,
    val suppressDefaultBorder: Boolean = false,
    val defaultAspectRatio: Float? = null,
    val isActiveStream: () -> Boolean = { false },
    val activeCaptionText: () -> String? = { null },
    val onBeforePresentFrame: ((frameSwapCount: Long, timestampMs: Double?) -> Unit)? = null,
    val preferredFrameRateHz: (() -> Double?)? = null,
    val contentFitMode: (() -> ObjectFit)? = null,
    val contentAspectRatio: (() -> Float?)? = null
) {
    /**
     * Resolved presentation geometry in container coordinates alongside clipped integer
     * destination bounds and matching source crop coordinates.
     */
    data class PresentationRect(
        val dstX: Double,
        val dstY: Double,
        val dstW: Double,
        val dstH: Double,
        val srcX: Int,
        val srcY: Int,
        val srcW: Int,
        val srcH: Int,
        val clippedDstX: Int,
        val clippedDstY: Int,
        val clippedDstW: Int,
        val clippedDstH: Int
    )

    private val beforePresentHooks = mutableListOf<(Long, Double?) -> Unit>()
    private var lastDispatchedBeforePresentSwap: Long = -1L

    fun resolveContentFitMode(): ObjectFit {
        contentFitMode?.invoke()?.let { return it }
        if (defaultAspectRatio != null && defaultAspectRatio.isFinite() && defaultAspectRatio > 0.01f) {
            return ObjectFit.CONTAIN
        }
        return if (preferHardwareStretchBlit) ObjectFit.FILL else ObjectFit.CONTAIN
    }

    fun resolveContentAspectRatio(srcW: Int, srcH: Int): Float {
        val dynamic = contentAspectRatio?.invoke()
        if (dynamic != null && dynamic.isFinite() && dynamic > 0.01f) {
            return dynamic
        }
        if (defaultAspectRatio != null && defaultAspectRatio.isFinite() && defaultAspectRatio > 0.01f) {
            return defaultAspectRatio
        }
        return srcW.coerceAtLeast(1).toFloat() / srcH.coerceAtLeast(1).toFloat()
    }

    fun shouldPaintBlackBackdrop(): Boolean =
        suppressDefaultBorder || defaultAspectRatio != null || contentAspectRatio != null

    fun registerBeforePresentHook(hook: (frameSwapCount: Long, timestampMs: Double?) -> Unit) {
        if (hook !in beforePresentHooks) {
            beforePresentHooks.add(hook)
        }
    }

    fun unregisterBeforePresentHook(hook: (frameSwapCount: Long, timestampMs: Double?) -> Unit) {
        beforePresentHooks.remove(hook)
    }

    fun dispatchBeforePresentFrame(frameSwapCount: Long, timestampMs: Double? = null) {
        if (frameSwapCount < 0L || frameSwapCount == lastDispatchedBeforePresentSwap) return
        lastDispatchedBeforePresentSwap = frameSwapCount
        onBeforePresentFrame?.invoke(frameSwapCount, timestampMs)
        if (beforePresentHooks.isNotEmpty()) {
            for (hook in beforePresentHooks.toList()) {
                hook(frameSwapCount, timestampMs)
            }
        }
    }

    fun toSystemSpec(): SystemInteractiveSurfaceSpec = SystemInteractiveSurfaceSpec(
        surfaceWidth = surfaceWidth,
        surfaceHeight = surfaceHeight,
        swapCount = swapCount,
        acquireBgraPtr = acquireBgraPtr,
        captureBgra = captureBgra,
        captureRgba = captureRgba,
        resizeSurface = resizeSurface,
        preferHardwareStretchBlit = preferHardwareStretchBlit,
        suppressDefaultBorder = suppressDefaultBorder,
        defaultAspectRatio = defaultAspectRatio,
        isActiveStream = isActiveStream,
        activeCaptionText = activeCaptionText,
        onBeforePresentFrame = onBeforePresentFrame,
        preferredFrameRateHz = preferredFrameRateHz,
        contentFitMode = contentFitMode,
        contentAspectRatio = contentAspectRatio
    )

    fun attachTo(widget: DesktopNativeWidget) {
        widget.interactiveSurfaceSpec = this
        widget.isIsolatedStageSubtreeRoot = true
        toSystemSpec().populateAttributes(widget.attributes)
        widget.attributes["onBeforePresentFrame"] = { sc: Long, ts: Double? -> dispatchBeforePresentFrame(sc, ts) }
        widget.notifyTreeInvalidated(visualOnly = false)
    }

    companion object {
        fun computePresentationRect(
            containerW: Double,
            containerH: Double,
            srcW: Int,
            srcH: Int,
            spec: DesktopInteractiveSurfaceSpec
        ): PresentationRect = fromSystemRect(
            SystemInteractiveSurfaceSpec.computePresentationRect(
                containerW = containerW,
                containerH = containerH,
                srcW = srcW,
                srcH = srcH,
                spec = spec.toSystemSpec()
            )
        )

        fun computePresentationRect(
            containerW: Double,
            containerH: Double,
            srcW: Int,
            srcH: Int,
            aspectRatio: Float,
            fitMode: ObjectFit
        ): PresentationRect = fromSystemRect(
            SystemInteractiveSurfaceSpec.computePresentationRect(
                containerW = containerW,
                containerH = containerH,
                srcW = srcW,
                srcH = srcH,
                aspectRatio = aspectRatio,
                fitMode = fitMode
            )
        )

        fun resolveBgraRowStrideBytes(width: Int, height: Int, reportedSizeOrStride: Int): Int =
            SystemInteractiveSurfaceSpec.resolveBgraRowStrideBytes(width, height, reportedSizeOrStride)

        private fun fromSystemRect(rect: SystemSurfacePresentationRect): PresentationRect = PresentationRect(
            dstX = rect.dstX,
            dstY = rect.dstY,
            dstW = rect.dstW,
            dstH = rect.dstH,
            srcX = rect.srcX,
            srcY = rect.srcY,
            srcW = rect.srcW,
            srcH = rect.srcH,
            clippedDstX = rect.clippedDstX,
            clippedDstY = rect.clippedDstY,
            clippedDstW = rect.clippedDstW,
            clippedDstH = rect.clippedDstH
        )
    }
}
