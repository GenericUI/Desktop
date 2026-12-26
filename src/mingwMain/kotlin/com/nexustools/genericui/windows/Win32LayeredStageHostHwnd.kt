@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toLong
import platform.windows.BLACK_BRUSH
import platform.windows.CreateSolidBrush
import platform.windows.DeleteObject
import platform.windows.FillRect
import platform.windows.GA_ROOT
import platform.windows.GetAncestor
import platform.windows.GetClientRect
import platform.windows.GetClipBox
import platform.windows.GetParent
import platform.windows.GetStockObject
import platform.windows.HBRUSH__
import platform.windows.HDC
import platform.windows.HWND
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.IsWindowVisible
import platform.windows.MapWindowPoints
import platform.windows.NULLREGION
import platform.windows.POINT
import platform.windows.RECT
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPCHILDREN
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_VISIBLE
import kotlin.math.max
import kotlin.math.min
import kotlin.time.TimeSource

/**
 * Retained child `HWND` host (`"GenericUILayeredStageHostW"`, `WS_CHILD | WS_VISIBLE | WS_CLIPCHILDREN`)
 * backing `LayeredContainer` / isolated stage roots.
 *
 * Composites the `zIndex = 0` interactive stage child `HWND` cleanly beneath translucent and
 * `backdrop-filter` layered child `HWND`s, maintains the live offscreen stage backdrop array for
 * sub-millisecond in-memory `backdrop-filter` sampling, isolates VBlank frame repaints to the stage
 * and translucent children (`surfaceStageOnlyPaints`), and supports full `PrintWindow(..., PW_RENDERFULLCONTENT)`
 * screenshot capture.
 */
object Win32LayeredStageHostHwnd {

    private class StageHostState(
        val hostHandle: Win32HwndHandle,
        val container: DesktopBaseContainerNativeImpl<*>,
        var backdropPixels: IntArray = IntArray(0),
        var backdropW: Int = 0,
        var backdropH: Int = 0,
        var lastSyncedSwapCount: Long = -1L,
        var cachedPrimaryStageSurface: Pair<Win32HwndHandle, DesktopInteractiveSurfaceSpec>? = null,
        var cachedPrimaryStageSurfaceVer: Long = -1L
    )

    private val stageHostsByHwnd = HashMap<Long, StageHostState>()
    private val pendingRelayoutRoots = LinkedHashSet<Win32HwndHandle>()
    private var isFlushingPendingRelayouts: Boolean = false
    private var stageHostRegistryVersion: Long = 0L
    private var cachedEnclosingTreeVer: Long = -1L
    private var cachedEnclosingRegVer: Long = -1L
    private val enclosingStageHostByHwnd = HashMap<Long, Pair<HWND, StageHostState>?>()
    private var scratchRect: RECT? = null
    private var scratchPoint: POINT? = null

    private fun obtainScratchRect(): RECT =
        scratchRect ?: nativeHeap.alloc<RECT>().also { scratchRect = it }

    private fun obtainScratchPoint(): POINT =
        scratchPoint ?: nativeHeap.alloc<POINT>().also { scratchPoint = it }

    /**
     * Registers or updates [handle] as a `"GenericUILayeredStageHostW"` stage host.
     */
    fun registerStageHost(
        handle: Win32HwndHandle,
        container: DesktopBaseContainerNativeImpl<*>
    ) {
        val hwnd = handle.hwnd ?: return
        val key = hwnd.toLong()
        stageHostsByHwnd[key] = StageHostState(hostHandle = handle, container = container)
        stageHostRegistryVersion++
        enclosingStageHostByHwnd.clear()
        handle.customPaintCallback = { h, hdc, w, hgt ->
            paintStageHostBackground(h, hdc, w, hgt)
        }
        if (!handle.isIsolatedStageSubtreeRoot && handle.attributes["data-stacking-mode"] != "layered") {
            val wasLayered = handle.attributes["isLayeredHost"] == true
            if (!wasLayered) {
                handle.attributes["isLayeredHost"] = true
                handle.notifyTreeInvalidated()
                val bounds = container.getBounds()
                if (bounds.width > 0 && bounds.height > 0) {
                    container.layoutChildrenInBounds(bounds.width.toFloat(), bounds.height.toFloat())
                }
            }
        }
    }

    fun unregisterStageHost(hwnd: HWND?) {
        if (hwnd != null) {
            val removed = stageHostsByHwnd.remove(hwnd.toLong())
            if (removed != null) {
                stageHostRegistryVersion++
                enclosingStageHostByHwnd.clear()
                if (pendingRelayoutRoots.remove(removed.hostHandle)) {
                    DesktopNativeWidget.hasPendingOverlayLayout = pendingRelayoutRoots.isNotEmpty()
                }
            }
        }
    }

    internal fun clearAllStageHosts() {
        stageHostsByHwnd.clear()
        stageHostRegistryVersion++
        enclosingStageHostByHwnd.clear()
        pendingRelayoutRoots.clear()
        DesktopNativeWidget.hasPendingOverlayLayout = false
    }

    internal fun invalidateEnclosingStageHostForHwnd(hwnd: HWND?) {
        if (hwnd != null && enclosingStageHostByHwnd.isNotEmpty()) {
            enclosingStageHostByHwnd.remove(hwnd.toLong())
        }
    }

    internal fun removePendingRelayoutHandle(handle: Win32HwndHandle) {
        if (pendingRelayoutRoots.remove(handle)) {
            DesktopNativeWidget.hasPendingOverlayLayout = pendingRelayoutRoots.isNotEmpty()
        }
    }

    fun isStageHostHwnd(hwnd: HWND?): Boolean =
        hwnd != null && stageHostsByHwnd.containsKey(hwnd.toLong())

    internal fun hasAnyStageHosts(): Boolean = stageHostsByHwnd.isNotEmpty()

    internal fun isDescendantOfStageHost(hwnd: HWND): Boolean {
        if (stageHostsByHwnd.isEmpty()) return false
        return findEnclosingStageHostForChild(hwnd) != null
    }

    internal fun hasActiveInteractiveStageAncestor(childHwnd: HWND): Boolean {
        if (stageHostsByHwnd.isEmpty()) return false
        val enclosing = findEnclosingStageHostForChild(childHwnd) ?: return false
        val hostHwnd = enclosing.first
        val hostState = enclosing.second
        if (findPrimaryStageSurface(hostState) == null) return false
        return !hasInterveningOpaqueAncestor(childHwnd, hostHwnd)
    }

    private fun hasInterveningOpaqueAncestor(childHwnd: HWND, hostHwnd: HWND): Boolean {
        var cur: HWND? = GetParent(childHwnd)
        var hops = 0
        while (cur != null && cur != hostHwnd && hops < 64) {
            val handle = Win32ControlMessageRouter.resolveEntry(cur)
            val owner = handle?.ownerImpl
            val bg = owner?.getEffectiveBackgroundColor()
            if (bg != null && bg.a >= 255) {
                return true
            }
            cur = GetParent(cur)
            hops++
        }
        return false
    }

    /**
     * Detects behaviorally (zero class/ID/text hardcoding) whether [container] is a layered stage
     * container (`OverlayHostBox` / `LayeredContainer` hosting an interactive stage surface plus
     * overlay layers).
     */
    fun isLayeredStageContainer(container: DesktopBaseContainerNativeImpl<*>): Boolean {
        if (container is com.nexustools.genericui.windows.impl.WindowsLazyListNativeImpl ||
            container is com.nexustools.genericui.windows.impl.WindowsTabContainerNativeImpl
        ) {
            return false
        }
        val w = container.nativeWidget
        val handle = w as? Win32HwndHandle
        if (handle != null &&
            handle.cachedIsLayeredStageSubtreeVer == handle.subtreeMutationVersion &&
            handle.cachedIsLayeredStageSelfAttrVer == handle.selfAttrMutationVersion
        ) {
            return handle.cachedIsLayeredStageResult
        }
        val attrs = w.attributes
        val result = if (attrs["isLayeredHost"] == true || attrs["data-stacking-mode"] == "layered") {
            true
        } else {
            // Normal flex flow containers (e.g. VStack/HStack) with a Canvas2D sibling
            // should NOT be promoted to an overlay stage host that stacks siblings on top of each other.
            val display = attrs["display"]?.toString()?.lowercase()
            val flexDir = attrs["flexDirection"]?.toString()?.lowercase()
            val isNormalFlowStack = (display == "flex" || display == null) &&
                (flexDir == "row" || flexDir == "column" || flexDir == "row-reverse" || flexDir == "column-reverse")
            if (isNormalFlowStack && attrs["isOverlayHost"] != true) {
                false
            } else {
                var hasStage = false
                var hasOtherChild = false
                for (child in container.getLogicalChildren()) {
                    val base = child as? DesktopBaseNativeImpl<*> ?: continue
                    val cw = base.nativeWidget
                    if (cw.interactiveSurfaceSpec != null) {
                        hasStage = true
                    } else {
                        hasOtherChild = true
                    }
                    if (hasStage && hasOtherChild) break
                }
                hasStage && hasOtherChild
            }
        }
        if (handle != null) {
            handle.cachedIsLayeredStageResult = result
            handle.cachedIsLayeredStageSubtreeVer = handle.subtreeMutationVersion
            handle.cachedIsLayeredStageSelfAttrVer = handle.selfAttrMutationVersion
        }
        return result
    }

    private fun hasInteractiveStageChild(container: DesktopBaseContainerNativeImpl<*>): Boolean {
        for (child in container.getLogicalChildren()) {
            val base = child as? DesktopBaseNativeImpl<*> ?: continue
            if (base.nativeWidget.interactiveSurfaceSpec != null) {
                return true
            }
        }
        return false
    }

    /**
     * Paints the base stage host client background (`0xFF000000` when hosting an interactive/video
     * stage child, or resolved container/ancestor backdrop otherwise), ensuring
     * [StageHostState.backdropPixels] holds an up-to-date `zIndex = 0` stage frame for any child
     * overlays using `backdrop-filter`.
     */
    fun paintStageHostBackground(hwnd: HWND, hdc: HDC, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val clipRc = obtainScratchRect()
        if (GetClipBox(hdc, clipRc.ptr) == NULLREGION) return
        val dl = clipRc.left.coerceIn(0, width)
        val dt = clipRc.top.coerceIn(0, height)
        val dr = clipRc.right.coerceIn(dl, width)
        val db = clipRc.bottom.coerceIn(dt, height)
        if (dr <= dl || db <= dt) return

        val isDark = Win32NativeWindowHost.isEffectivelyDarkTheme()
        val state = stageHostsByHwnd[hwnd.toLong()]
        if (state == null) {
            Win32StyledWidgetHelper.fillSolidParentBackdrop(
                hwnd = hwnd,
                hdc = hdc,
                width = width,
                height = height,
                isDark = isDark,
                dirtyLeft = dl,
                dirtyTop = dt,
                dirtyRight = dr,
                dirtyBottom = db
            )
            return
        }

        // Sync stage presentation rect metadata cleanly without allocating/copying full backdrop
        // arrays; translucent/blurred child overlays sample only their own sub-rectangle on paint.
        syncStagePlacementMetadata(state, width, height)

        val explicitBg = state.container.getEffectiveBackgroundColor()
        val bgColor = when {
            explicitBg != null && explicitBg.a > 0 -> {
                if (explicitBg.a >= 255) {
                    explicitBg
                } else {
                    Win32StyledWidgetHelper.renderStyledSpecToHdc(
                        hwnd = hwnd,
                        hdc = hdc,
                        width = width,
                        height = height,
                        spec = StyledVisualSpec(backgroundColor = explicitBg),
                        isDark = isDark,
                        dirtyLeft = dl,
                        dirtyTop = dt,
                        dirtyRight = dr,
                        dirtyBottom = db
                    )
                    return
                }
            }
            findPrimaryStageSurface(state) != null -> RgbaColor(0, 0, 0)
            else -> {
                Win32StyledWidgetHelper.fillSolidParentBackdrop(
                    hwnd = hwnd,
                    hdc = hdc,
                    width = width,
                    height = height,
                    isDark = isDark,
                    dirtyLeft = dl,
                    dirtyTop = dt,
                    dirtyRight = dr,
                    dirtyBottom = db
                )
                return
            }
        }
        val isBlack = bgColor.r == 0 && bgColor.g == 0 && bgColor.b == 0
        val brush = if (isBlack) {
            GetStockObject(BLACK_BRUSH)?.reinterpret<HBRUSH__>()
        } else {
            CreateSolidBrush(Win32DwmUxThemeBridge.colorRefRgb(bgColor.r, bgColor.g, bgColor.b))
        }
        if (brush != null) {
            try {
                val rc = obtainScratchRect()
                rc.left = dl
                rc.top = dt
                rc.right = dr
                rc.bottom = db
                FillRect(hdc, rc.ptr, brush)
            } finally {
                if (!isBlack) {
                    DeleteObject(brush)
                }
            }
        }
    }

    /**
     * Called when the stage surface child `HWND` advances a video/canvas frame. Synchronizes
     * [StageHostState.backdropPixels] and invalidates ONLY the stage child `HWND` plus translucent /
     * blurred overlay descendants (`surfaceStageOnlyPaints`), leaving unrelated siblings untouched.
     */
    fun notifyStageSurfaceFrameAdvanced(hostHwnd: HWND) {
        val state = stageHostsByHwnd[hostHwnd.toLong()] ?: return
        if (IsWindow(hostHwnd) == 0) return

        val startMark = TimeSource.Monotonic.markNow()
        val rectW: Int
        val rectH: Int
        val hostWApplied = state.hostHandle.lastAppliedW
        val hostHApplied = state.hostHandle.lastAppliedH
        if (hostWApplied > 0 && hostHApplied > 0 && (state.hostHandle.dwStyle and 0x00B00000L) == 0L) {
            rectW = hostWApplied
            rectH = hostHApplied
        } else {
            val r = obtainScratchRect()
            GetClientRect(hostHwnd, r.ptr)
            rectW = (r.right - r.left).coerceAtLeast(0)
            rectH = (r.bottom - r.top).coerceAtLeast(0)
        }
        if (rectW > 0 && rectH > 0) {
            syncStagePlacementMetadata(state, rectW, rectH)
        }

        // Invalidate stage surface HWNDs and translucent / blurred overlay child HWNDs
        invalidateStageAndTranslucentOverlays(state.container)
        val elapsedUs = startMark.elapsedNow().inWholeMicroseconds
        Win32NativeWindowHost.recordFramePaintDurationUs(elapsedUs, stageOnly = true)
    }

    /**
     * Copies live stage backdrop pixels into [dstArgb] (`capW x capH`) for any descendant child `HWND`
     * at [relX, relY] inside that child's coordinate space. Returns `true` when [childHwnd] sits
     * under a registered stage host and backdrop pixels were populated.
     */
    private fun findEnclosingStageHostForChild(childHwnd: HWND): Pair<HWND, StageHostState>? {
        if (stageHostsByHwnd.isEmpty()) return null
        val treeVer = DesktopNativeWidget.globalTreeMutationVersion
        val regVer = stageHostRegistryVersion
        if (cachedEnclosingTreeVer != treeVer || cachedEnclosingRegVer != regVer) {
            enclosingStageHostByHwnd.clear()
            cachedEnclosingTreeVer = treeVer
            cachedEnclosingRegVer = regVer
        }
        val childKey = childHwnd.toLong()
        if (enclosingStageHostByHwnd.containsKey(childKey)) {
            val cached = enclosingStageHostByHwnd[childKey]
            if (cached == null || IsWindow(cached.first) != 0) {
                return cached
            }
        }
        var firstFound: Pair<HWND, StageHostState>? = null
        var ancestor: HWND? = GetParent(childHwnd)
        var hops = 0
        while (ancestor != null && hops < 64) {
            val found = stageHostsByHwnd[ancestor.toLong()]
            if (found != null) {
                if (findPrimaryStageSurface(found) != null) {
                    val resolved = ancestor to found
                    enclosingStageHostByHwnd[childKey] = resolved
                    return resolved
                }
                if (firstFound == null) {
                    firstFound = ancestor to found
                }
            }
            ancestor = GetParent(ancestor)
            hops++
        }
        enclosingStageHostByHwnd[childKey] = firstFound
        return firstFound
    }

    internal fun tryBlitBackdropToHdc(
        childHwnd: HWND,
        hdc: HDC,
        relX: Int,
        relY: Int,
        capW: Int,
        capH: Int,
        dstX: Int = relX,
        dstY: Int = relY
    ): Boolean {
        if (stageHostsByHwnd.isEmpty() || capW <= 0 || capH <= 0) return false
        val enclosing = findEnclosingStageHostForChild(childHwnd) ?: return false
        val hostHwnd = enclosing.first
        val hostState = enclosing.second
        val stagePair = findPrimaryStageSurface(hostState) ?: return false
        if (hasInterveningOpaqueAncestor(childHwnd, hostHwnd)) return false

        val surfaceHandle = stagePair.first
        val surfaceHwnd = surfaceHandle.hwnd?.takeIf { IsWindow(it) != 0 }
        val refHwnd = surfaceHwnd ?: hostHwnd
        val refW: Int
        val refH: Int
        if (surfaceHwnd != null &&
            surfaceHandle.lastAppliedW > 0 &&
            surfaceHandle.lastAppliedH > 0 &&
            (surfaceHandle.dwStyle and 0x00B00000L) == 0L
        ) {
            refW = surfaceHandle.lastAppliedW
            refH = surfaceHandle.lastAppliedH
        } else {
            val r = obtainScratchRect()
            if (GetClientRect(refHwnd, r.ptr) == 0) return false
            refW = (r.right - r.left).coerceAtLeast(0)
            refH = (r.bottom - r.top).coerceAtLeast(0)
        }
        if (refW <= 0 || refH <= 0) return false

        val pt = obtainScratchPoint()
        pt.x = relX
        pt.y = relY
        MapWindowPoints(childHwnd, refHwnd, pt.ptr, 1u)
        val ox = pt.x
        val oy = pt.y
        return Win32InteractiveSurfaceHwnd.tryBlitStageSubRectToHdc(
            handle = surfaceHandle,
            spec = stagePair.second,
            stageW = refW,
            stageH = refH,
            ox = ox,
            oy = oy,
            cw = capW,
            ch = capH,
            dstHdc = hdc,
            dstX = dstX,
            dstY = dstY
        )
    }

    fun tryCopyBackdropForChild(
        childHwnd: HWND,
        relX: Int,
        relY: Int,
        capW: Int,
        capH: Int,
        dstArgb: IntArray,
        fixOpaqueAlpha: Boolean = true
    ): Boolean {
        if (stageHostsByHwnd.isEmpty() || capW <= 0 || capH <= 0 || dstArgb.size < capW * capH) return false
        val enclosing = findEnclosingStageHostForChild(childHwnd) ?: return false
        val hostHwnd = enclosing.first
        val hostState = enclosing.second

        val stagePair = findPrimaryStageSurface(hostState) ?: return false
        if (hasInterveningOpaqueAncestor(childHwnd, hostHwnd)) return false
        run {
            val surfaceHandle = stagePair.first
            val surfaceHwnd = surfaceHandle.hwnd?.takeIf { IsWindow(it) != 0 }
            val refHwnd = surfaceHwnd ?: hostHwnd
            val refW: Int
            val refH: Int
            if (surfaceHwnd != null &&
                surfaceHandle.lastAppliedW > 0 &&
                surfaceHandle.lastAppliedH > 0 &&
                (surfaceHandle.dwStyle and 0x00B00000L) == 0L
            ) {
                refW = surfaceHandle.lastAppliedW
                refH = surfaceHandle.lastAppliedH
            } else {
                val r = obtainScratchRect()
                if (GetClientRect(refHwnd, r.ptr) == 0) return false
                refW = (r.right - r.left).coerceAtLeast(0)
                refH = (r.bottom - r.top).coerceAtLeast(0)
            }
            if (refW <= 0 || refH <= 0) return false

            val pt = obtainScratchPoint()
            pt.x = relX
            pt.y = relY
            MapWindowPoints(childHwnd, refHwnd, pt.ptr, 1u)
            val ox = pt.x
            val oy = pt.y
            if (Win32InteractiveSurfaceHwnd.tryCopyStageSubRectToArgb(
                    handle = surfaceHandle,
                    spec = stagePair.second,
                    stageW = refW,
                    stageH = refH,
                    ox = ox,
                    oy = oy,
                    cw = capW,
                    ch = capH,
                    dstArgb = dstArgb,
                    fixOpaqueAlpha = fixOpaqueAlpha
                )
            ) {
                return true
            }
            if (Win32InteractiveSurfaceHwnd.sampleSpecSubRectIntoArgb(
                    spec = stagePair.second,
                    stageW = refW,
                    stageH = refH,
                    ox = ox,
                    oy = oy,
                    capW = capW,
                    capH = capH,
                    dstArgb = dstArgb
                )
            ) {
                return true
            }
            val hostRc = obtainScratchRect()
            if (GetClientRect(hostHwnd, hostRc.ptr) == 0) return false
            val hostW = (hostRc.right - hostRc.left).coerceAtLeast(0)
            val hostH = (hostRc.bottom - hostRc.top).coerceAtLeast(0)
            if (hostW <= 0 || hostH <= 0) return false
            if (hostState.backdropW != hostW || hostState.backdropH != hostH || hostState.backdropPixels.isEmpty()) {
                refreshBackdropForState(hostState, hostW, hostH, null)
            }
            val hox: Int
            val hoy: Int
            if (refHwnd == hostHwnd) {
                hox = ox
                hoy = oy
            } else {
                val hostPt = obtainScratchPoint()
                hostPt.x = relX
                hostPt.y = relY
                MapWindowPoints(childHwnd, hostHwnd, hostPt.ptr, 1u)
                hox = hostPt.x
                hoy = hostPt.y
            }
            val bw = hostState.backdropW
            val bh = hostState.backdropH
            val buf = hostState.backdropPixels
            if (bw <= 0 || bh <= 0 || buf.size < bw * bh) return false

            val maxX = bw - 1
            val maxY = bh - 1
            for (py in 0 until capH) {
                val sy = (hoy + py).coerceIn(0, maxY)
                val srcRow = sy * bw
                val dstRow = py * capW
                for (px in 0 until capW) {
                    val sx = (hox + px).coerceIn(0, maxX)
                    dstArgb[dstRow + px] = buf[srcRow + sx]
                }
            }
            return true
        }
    }

    /**
     * Refreshes stage placement metadata (and optionally invalidates translucent overlays) prior to
     * `PrintWindow` screenshot capture or tree invalidation.
     */
    fun refreshAllStageBackdropsSynchronously(forceInvalidate: Boolean = true) {
        if (DesktopNativeWidget.hasPendingOverlayLayout) {
            flushPendingRelayouts()
        }
        for (state in stageHostsByHwnd.values) {
            val hwnd = state.hostHandle.hwnd ?: continue
            if (IsWindow(hwnd) == 0 || IsWindowVisible(hwnd) == 0) continue
            val r = obtainScratchRect()
            GetClientRect(hwnd, r.ptr)
            val w = (r.right - r.left).coerceAtLeast(0)
            val h = (r.bottom - r.top).coerceAtLeast(0)
            if (w > 0 && h > 0) {
                syncStagePlacementMetadata(state, w, h)
                if (forceInvalidate) {
                    invalidateStageAndTranslucentOverlays(state.container)
                }
            }
        }
    }

    private fun findEnclosingStageHost(handle: Win32HwndHandle): Pair<HWND, StageHostState>? {
        val hwnd = handle.hwnd ?: return null
        if (IsWindow(hwnd) == 0) return null
        var cur: HWND? = if (stageHostsByHwnd.containsKey(hwnd.toLong())) hwnd else GetParent(hwnd)
        var hops = 0
        while (cur != null && hops < 64) {
            val state = stageHostsByHwnd[cur.toLong()]
            if (state != null && IsWindow(cur) != 0) {
                return cur to state
            }
            cur = GetParent(cur)
            hops++
        }
        return null
    }

    private fun resolveMinimalRelayoutRoot(
        handle: Win32HwndHandle,
        foundState: StageHostState
    ): Win32HwndHandle {
        var probe: DesktopNativeWidget? = handle
        while (probe != null && probe !== foundState.hostHandle) {
            if (probe.effectivePosition() == "absolute") {
                var cb: DesktopNativeWidget? = probe.parentWidget
                while (cb != null && cb !== foundState.hostHandle) {
                    val cbHandle = cb as? Win32HwndHandle
                    val cbHwnd = cbHandle?.hwnd
                    if (cbHandle != null &&
                        cbHwnd != null &&
                        IsWindow(cbHwnd) != 0 &&
                        (cbHandle.attributes["isLayeredHost"] == true || cbHandle.effectivePosition() != "static")
                    ) {
                        val cbContainer = cbHandle.ownerImpl as? DesktopBaseContainerNativeImpl<*>
                        if (cbContainer != null && cbHandle.lastAppliedW > 0 && cbHandle.lastAppliedH > 0) {
                            return cbHandle
                        }
                    }
                    cb = cb.parentWidget
                }
                break
            }
            probe = probe.parentWidget
        }
        return foundState.hostHandle
    }

    internal fun scheduleCoalescedRelayout(handle: Win32HwndHandle): Boolean {
        val enclosing = findEnclosingStageHost(handle) ?: return false
        if (Win32ControlMessageRouter.batchingHostLayoutDepth > 0 || isFlushingPendingRelayouts) {
            return true
        }
        val root = resolveMinimalRelayoutRoot(handle, enclosing.second)
        pendingRelayoutRoots.add(root)
        DesktopNativeWidget.hasPendingOverlayLayout = true
        return true
    }

    internal fun flushPendingRelayouts() {
        if (!DesktopNativeWidget.hasPendingOverlayLayout || isFlushingPendingRelayouts) return
        if (!GenericUiThreading.isOnUiThread()) return
        if (pendingRelayoutRoots.isEmpty()) {
            DesktopNativeWidget.hasPendingOverlayLayout = false
            return
        }
        val snapshot = ArrayList(pendingRelayoutRoots)
        pendingRelayoutRoots.clear()
        DesktopNativeWidget.hasPendingOverlayLayout = false

        isFlushingPendingRelayouts = true
        try {
            val rootSet: HashSet<DesktopNativeWidget>? = if (snapshot.size > 1) {
                HashSet<DesktopNativeWidget>(snapshot.size * 2).apply { addAll(snapshot) }
            } else {
                null
            }
            for (rootHandle in snapshot) {
                if (rootSet != null) {
                    var anc: DesktopNativeWidget? = rootHandle.parentWidget
                    var coveredByAncestor = false
                    while (anc != null) {
                        if (anc in rootSet) {
                            coveredByAncestor = true
                            break
                        }
                        anc = anc.parentWidget
                    }
                    if (coveredByAncestor) continue
                }
                val rootHwnd = rootHandle.hwnd ?: continue
                if (IsWindow(rootHwnd) == 0) continue
                val stageState = stageHostsByHwnd[rootHwnd.toLong()]
                if (stageState == null) {
                    val cbContainer = rootHandle.ownerImpl as? DesktopBaseContainerNativeImpl<*> ?: continue
                    val cbW = rootHandle.lastAppliedW
                    val cbH = rootHandle.lastAppliedH
                    if (cbW > 0 && cbH > 0) {
                        Win32ControlMessageRouter.batchingHostLayoutDepth++
                        try {
                            cbContainer.layoutChildrenInBounds(cbW.toFloat(), cbH.toFloat())
                        } finally {
                            Win32ControlMessageRouter.batchingHostLayoutDepth--
                        }
                        val cbChildren = cbContainer.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
                        Win32ControlMessageRouter.layoutChildrenBatch(
                            rootHwnd,
                            cbChildren,
                            useNoRedrawWithManualInvalidate = true
                        )
                    }
                } else {
                    val r = obtainScratchRect()
                    GetClientRect(rootHwnd, r.ptr)
                    val w = (r.right - r.left).coerceAtLeast(0)
                    val h = (r.bottom - r.top).coerceAtLeast(0)
                    if (w > 0 && h > 0) {
                        Win32ControlMessageRouter.batchingHostLayoutDepth++
                        try {
                            stageState.container.layoutChildrenInBounds(w.toFloat(), h.toFloat())
                        } finally {
                            Win32ControlMessageRouter.batchingHostLayoutDepth--
                        }
                        val children = stageState.container.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
                        Win32ControlMessageRouter.layoutChildrenBatch(
                            rootHwnd,
                            children,
                            useNoRedrawWithManualInvalidate = true
                        )
                        syncStagePlacementMetadata(stageState, w, h)
                    }
                }
            }
        } finally {
            isFlushingPendingRelayouts = false
        }
    }

    internal fun relayoutEnclosingStageHost(handle: Win32HwndHandle): Boolean {
        val enclosing = findEnclosingStageHost(handle) ?: return false
        val foundHostHwnd = enclosing.first
        val foundState = enclosing.second
        val root = resolveMinimalRelayoutRoot(handle, foundState)
        val rootHwnd = root.hwnd
        if (root !== foundState.hostHandle && rootHwnd != null && IsWindow(rootHwnd) != 0) {
            val cbContainer = root.ownerImpl as? DesktopBaseContainerNativeImpl<*>
            val cbW = root.lastAppliedW
            val cbH = root.lastAppliedH
            if (cbContainer != null && cbW > 0 && cbH > 0) {
                Win32ControlMessageRouter.batchingHostLayoutDepth++
                try {
                    cbContainer.layoutChildrenInBounds(cbW.toFloat(), cbH.toFloat())
                } finally {
                    Win32ControlMessageRouter.batchingHostLayoutDepth--
                }
                val cbChildren = cbContainer.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
                Win32ControlMessageRouter.layoutChildrenBatch(
                    rootHwnd,
                    cbChildren,
                    useNoRedrawWithManualInvalidate = true
                )
                return true
            }
        }

        val hostRect = obtainScratchRect()
        GetClientRect(foundHostHwnd, hostRect.ptr)
        val w = (hostRect.right - hostRect.left).coerceAtLeast(0)
        val h = (hostRect.bottom - hostRect.top).coerceAtLeast(0)
        if (w > 0 && h > 0) {
            Win32ControlMessageRouter.batchingHostLayoutDepth++
            try {
                foundState.container.layoutChildrenInBounds(w.toFloat(), h.toFloat())
            } finally {
                Win32ControlMessageRouter.batchingHostLayoutDepth--
            }
            val children = foundState.container.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
            Win32ControlMessageRouter.layoutChildrenBatch(
                foundHostHwnd,
                children,
                useNoRedrawWithManualInvalidate = true
            )
            syncStagePlacementMetadata(foundState, w, h)
        }
        return true
    }

    private fun syncStagePlacementMetadata(
        state: StageHostState,
        width: Int,
        height: Int
    ) {
        val stagePair = findPrimaryStageSurface(state) ?: return
        val (surfaceHandle, spec) = stagePair
        val sc = spec.swapCount()
        state.lastSyncedSwapCount = sc
        if (spec.isActivelyPresenting() || spec.shouldPaintBlackBackdrop()) {
            val hostHwnd = state.hostHandle.hwnd
            val ancestorRoot = hostHwnd?.let { GetAncestor(it, GA_ROOT.toUInt()) }
                ?.takeIf { IsWindow(it) != 0 && it != Win32ControlMessageRouter.getOrCreateParkingHwnd() }
            val topWindow = Win32NativeWindowHost.activeHwnd
            val rootHost = ancestorRoot ?: (if (topWindow != null && IsWindow(topWindow) != 0) topWindow else hostHwnd)
            val synced = if (rootHost != null) {
                Win32InteractiveSurfaceHwnd.syncSurfaceStageRectForHost(surfaceHandle, rootHost)
            } else {
                false
            }
            if (synced) {
                Win32NativeWindowHost.lastRenderedSurfaceSwapCount = sc
            } else {
                val pres = DesktopInteractiveSurfaceSpec.computePresentationRect(
                    width.toDouble(),
                    height.toDouble(),
                    spec.surfaceWidth().coerceAtLeast(1),
                    spec.surfaceHeight().coerceAtLeast(1),
                    spec
                )
                if (pres.clippedDstW > 0 && pres.clippedDstH > 0) {
                    val mappedOrigin = if (hostHwnd != null && rootHost != null && hostHwnd != rootHost) {
                        memScoped {
                            val pt = alloc<POINT>()
                            pt.x = pres.clippedDstX
                            pt.y = pres.clippedDstY
                            MapWindowPoints(hostHwnd, rootHost, pt.ptr, 1u)
                            pt.x to pt.y
                        }
                    } else {
                        pres.clippedDstX to pres.clippedDstY
                    }
                    Win32NativeWindowHost.recordSurfaceStageSwap(
                        sc,
                        mappedOrigin.first,
                        mappedOrigin.second,
                        mappedOrigin.first + pres.clippedDstW,
                        mappedOrigin.second + pres.clippedDstH
                    )
                    Win32NativeWindowHost.updateSurfaceStageRect(
                        mappedOrigin.first,
                        mappedOrigin.second,
                        pres.clippedDstW,
                        pres.clippedDstH
                    )
                }
            }
        }
    }

    private fun refreshBackdropForState(
        state: StageHostState,
        width: Int,
        height: Int,
        refDc: HDC?
    ) {
        val needed = width * height
        if (state.backdropPixels.size < needed) {
            state.backdropPixels = IntArray(needed)
        }
        state.backdropW = width
        state.backdropH = height

        val stagePair = findPrimaryStageSurface(state)
        if (stagePair != null) {
            val (surfaceHandle, spec) = stagePair
            Win32InteractiveSurfaceHwnd.renderSpecIntoArgbBuffer(
                handle = surfaceHandle,
                spec = spec,
                dstArgb = state.backdropPixels,
                dstW = width,
                dstH = height,
                refDc = refDc
            )
            val sc = spec.swapCount()
            state.lastSyncedSwapCount = sc
            if (spec.isActivelyPresenting() || spec.shouldPaintBlackBackdrop()) {
                val hostHwnd = state.hostHandle.hwnd
                val ancestorRoot = hostHwnd?.let { GetAncestor(it, GA_ROOT.toUInt()) }
                    ?.takeIf { IsWindow(it) != 0 && it != Win32ControlMessageRouter.getOrCreateParkingHwnd() }
                val topWindow = Win32NativeWindowHost.activeHwnd
                val rootHost = ancestorRoot ?: (if (topWindow != null && IsWindow(topWindow) != 0) topWindow else hostHwnd)
                val synced = if (rootHost != null) {
                    Win32InteractiveSurfaceHwnd.syncSurfaceStageRectForHost(surfaceHandle, rootHost)
                } else {
                    false
                }
                if (synced) {
                    Win32NativeWindowHost.lastRenderedSurfaceSwapCount = sc
                } else {
                    val pres = DesktopInteractiveSurfaceSpec.computePresentationRect(
                        width.toDouble(),
                        height.toDouble(),
                        spec.surfaceWidth().coerceAtLeast(1),
                        spec.surfaceHeight().coerceAtLeast(1),
                        spec
                    )
                    if (pres.clippedDstW > 0 && pres.clippedDstH > 0) {
                        val mappedOrigin = if (hostHwnd != null && rootHost != null && hostHwnd != rootHost) {
                            memScoped {
                                val pt = alloc<POINT>()
                                pt.x = pres.clippedDstX
                                pt.y = pres.clippedDstY
                                MapWindowPoints(hostHwnd, rootHost, pt.ptr, 1u)
                                pt.x to pt.y
                            }
                        } else {
                            pres.clippedDstX to pres.clippedDstY
                        }
                        Win32NativeWindowHost.recordSurfaceStageSwap(
                            sc,
                            mappedOrigin.first,
                            mappedOrigin.second,
                            mappedOrigin.first + pres.clippedDstW,
                            mappedOrigin.second + pres.clippedDstH
                        )
                        Win32NativeWindowHost.updateSurfaceStageRect(
                            mappedOrigin.first,
                            mappedOrigin.second,
                            pres.clippedDstW,
                            pres.clippedDstH
                        )
                    }
                }
            }
        } else {
            val bg = state.container.getEffectiveBackgroundColor()
                ?: com.nexustools.genericui.style.color.RgbaColor(0, 0, 0)
            val fill = (0xFF shl 24) or (bg.r shl 16) or (bg.g shl 8) or bg.b
            state.backdropPixels.fill(fill, 0, needed)
        }
    }

    private fun findPrimaryStageSurface(
        state: StageHostState
    ): Pair<Win32HwndHandle, DesktopInteractiveSurfaceSpec>? {
        val ver = state.container.nativeWidget.subtreeMutationVersion
        if (state.cachedPrimaryStageSurfaceVer == ver) {
            return state.cachedPrimaryStageSurface
        }
        val found = findPrimaryStageSurface(state.container)
        state.cachedPrimaryStageSurface = found
        state.cachedPrimaryStageSurfaceVer = ver
        return found
    }

    private fun findPrimaryStageSurface(
        container: DesktopBaseContainerNativeImpl<*>
    ): Pair<Win32HwndHandle, DesktopInteractiveSurfaceSpec>? {
        for (child in container.getLogicalChildren()) {
            val base = child as? DesktopBaseNativeImpl<*> ?: continue
            val h = base.nativeWidget as? Win32HwndHandle ?: continue
            val spec = Win32InteractiveSurfaceHwnd.resolveSpec(h)
            if (spec != null) {
                return h to spec
            }
            if (base is DesktopBaseContainerNativeImpl<*>) {
                val nested = findPrimaryStageSurface(base)
                if (nested != null) return nested
            }
        }
        return null
    }

    private fun invalidateStageAndTranslucentOverlays(node: DesktopBaseNativeImpl<*>) {
        val handle = node.nativeWidget as? Win32HwndHandle
        if (handle != null && (!handle.effectiveVisible || handle.effectiveOpacity <= 0.001f)) {
            return
        }
        val hwnd = handle?.hwnd
        val isMountedVisible = handle != null && hwnd != null && if (handle.parentHwnd != null) {
            handle.effectiveVisible &&
                handle.effectiveOpacity > 0.001f &&
                !Win32ControlMessageRouter.isViewportCulled(handle)
        } else {
            IsWindow(hwnd) != 0 && IsWindowVisible(hwnd) != 0
        }
        if (handle != null && hwnd != null && isMountedVisible) {
            val spec = Win32InteractiveSurfaceHwnd.resolveSpec(handle)
            val visual = handle.cachedStyledVisuals as? StyledVisualSpec
            val isTranslucent = visual?.hasBackdropFilter == true ||
                (visual?.backgroundColor?.a ?: 255) < 250 ||
                handle.hasBackdropOverrideAttr ||
                (handle.actualWin32ClassName == "Static" && handle.isTransparentCtlColor)
            var coveredByClipChild = false
            if (spec == null &&
                node is DesktopBaseContainerNativeImpl<*> &&
                (handle.dwStyle and WS_CLIPCHILDREN.toLong()) != 0L &&
                (handle.dwStyle and 0x00B00000L) == 0L &&
                handle.lastAppliedW > 0 &&
                handle.lastAppliedH > 0
            ) {
                val pw = handle.lastAppliedW
                val ph = handle.lastAppliedH
                for (child in handle.children) {
                    val ch = child as? Win32HwndHandle ?: continue
                    if (ch.hwnd != null &&
                        ch.parentHwnd == hwnd &&
                        ch.effectiveVisible &&
                        ch.effectiveOpacity > 0.001f &&
                        !Win32ControlMessageRouter.isViewportCulled(ch) &&
                        ch.lastAppliedX <= 0 &&
                        ch.lastAppliedY <= 0 &&
                        ch.lastAppliedW >= pw &&
                        ch.lastAppliedH >= ph
                    ) {
                        coveredByClipChild = true
                        break
                    }
                }
            }
            if ((spec != null || isTranslucent) && !coveredByClipChild) {
                InvalidateRect(hwnd, null, 0)
            }
        }
        if (node is DesktopBaseContainerNativeImpl<*>) {
            for (child in node.getLogicalChildren()) {
                val base = child as? DesktopBaseNativeImpl<*> ?: continue
                invalidateStageAndTranslucentOverlays(base)
            }
        }
    }
}
