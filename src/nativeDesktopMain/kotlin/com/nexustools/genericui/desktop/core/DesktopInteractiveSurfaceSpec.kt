package com.nexustools.genericui.desktop.core

import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.system.surface.SystemInteractiveSurfaceSpec
import com.nexustools.genericui.system.surface.SystemSurfacePresentationRect

/**
 * Generic pixel/hardware surface descriptor attached to a [DesktopNativeWidget] by surface-providing
 * modules so desktop backends can composite and scale live surfaces cleanly in alignment with
 * [SystemInteractiveSurfaceSpec].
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
    val isActivelyPresenting: () -> Boolean = { false },
    val onBeforePresentFrame: ((frameSwapCount: Long, timestampMs: Double?) -> Unit)? = null,
    val preferredFrameRateHz: (() -> Double?)? = null,
    val contentFitMode: (() -> ObjectFit)? = null,
    val contentAspectRatio: (() -> Float?)? = null,
    val backdropColor: RgbaColor? = null,
    val paintOpaqueBackdrop: Boolean = false
) {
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

    fun resolveBackdropColor(): RgbaColor? = when {
        backdropColor != null && backdropColor.a > 0 ->
            if (paintOpaqueBackdrop && backdropColor.a < 255) backdropColor.copy(a = 255) else backdropColor
        paintOpaqueBackdrop || (backdropColor == null && (suppressDefaultBorder || defaultAspectRatio != null || contentAspectRatio != null)) ->
            RgbaColor.BLACK
        else -> null
    }

    fun shouldPaintBlackBackdrop(): Boolean =
        paintOpaqueBackdrop || resolveBackdropColor() != null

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
        isActivelyPresenting = isActivelyPresenting,
        onBeforePresentFrame = onBeforePresentFrame,
        preferredFrameRateHz = preferredFrameRateHz,
        contentFitMode = contentFitMode,
        contentAspectRatio = contentAspectRatio,
        backdropColor = backdropColor,
        paintOpaqueBackdrop = paintOpaqueBackdrop
    )

    fun attachTo(widget: DesktopNativeWidget) {
        widget.interactiveSurfaceSpec = this
        widget.isIsolatedStageSubtreeRoot = true
        val sys = toSystemSpec()
        widget.suppressSystemSpecAutoSync = true
        try {
            sys.populateAttributes(widget.attributes)
        } finally {
            widget.suppressSystemSpecAutoSync = false
        }
        widget.attributes["onBeforePresentFrame"] = { sc: Long, ts: Double? -> dispatchBeforePresentFrame(sc, ts) }
        widget.notifyTreeInvalidated(visualOnly = false)
    }

    companion object {
        fun fromSystemSpec(spec: SystemInteractiveSurfaceSpec): DesktopInteractiveSurfaceSpec =
            DesktopInteractiveSurfaceSpec(
                surfaceWidth = spec.surfaceWidth,
                surfaceHeight = spec.surfaceHeight,
                swapCount = spec.swapCount,
                acquireBgraPtr = spec.acquireBgraPtr,
                captureBgra = spec.captureBgra,
                captureRgba = spec.captureRgba,
                resizeSurface = spec.resizeSurface,
                preferHardwareStretchBlit = spec.preferHardwareStretchBlit,
                suppressDefaultBorder = spec.suppressDefaultBorder,
                defaultAspectRatio = spec.defaultAspectRatio,
                isActivelyPresenting = spec.isActivelyPresenting,
                onBeforePresentFrame = spec.onBeforePresentFrame,
                preferredFrameRateHz = spec.preferredFrameRateHz,
                contentFitMode = spec.contentFitMode,
                contentAspectRatio = spec.contentAspectRatio,
                backdropColor = spec.backdropColor,
                paintOpaqueBackdrop = spec.paintOpaqueBackdrop
            )

        fun computePresentationRect(
            containerW: Double,
            containerH: Double,
            srcW: Int,
            srcH: Int,
            spec: DesktopInteractiveSurfaceSpec
        ): SystemSurfacePresentationRect =
            SystemInteractiveSurfaceSpec.computePresentationRect(
                containerW = containerW,
                containerH = containerH,
                srcW = srcW,
                srcH = srcH,
                spec = spec.toSystemSpec()
            )

        fun computePresentationRect(
            containerW: Double,
            containerH: Double,
            srcW: Int,
            srcH: Int,
            aspectRatio: Float,
            fitMode: ObjectFit
        ): SystemSurfacePresentationRect =
            SystemInteractiveSurfaceSpec.computePresentationRect(
                containerW = containerW,
                containerH = containerH,
                srcW = srcW,
                srcH = srcH,
                aspectRatio = aspectRatio,
                fitMode = fitMode
            )

        fun resolveBgraRowStrideBytes(width: Int, height: Int, reportedSizeOrStride: Int): Int =
            SystemInteractiveSurfaceSpec.resolveBgraRowStrideBytes(width, height, reportedSizeOrStride)
    }
}
