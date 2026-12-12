@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.widget.DesktopTextNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.windows.impl.WindowsButtonNativeImpl
import com.nexustools.genericui.windows.impl.WindowsImageNativeImpl
import com.nexustools.genericui.windows.impl.WindowsLazyListNativeImpl
import com.nexustools.genericui.windows.impl.WindowsScrollViewNativeImpl
import kotlinx.cinterop.alloc
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toLong
import platform.windows.BitBlt
import platform.windows.CreateCompatibleBitmap
import platform.windows.CreateCompatibleDC
import platform.windows.DT_CENTER
import platform.windows.DT_LEFT
import platform.windows.DT_NOPREFIX
import platform.windows.DT_RIGHT
import platform.windows.DT_WORDBREAK
import platform.windows.DeleteDC
import platform.windows.DeleteObject
import platform.windows.DrawTextW
import platform.windows.FillRect
import platform.windows.GetClientRect
import platform.windows.GetDCEx
import platform.windows.GetUpdateRect
import platform.windows.HBITMAP
import platform.windows.HDC
import platform.windows.HGDIOBJ
import platform.windows.HWND
import platform.windows.IntersectClipRect
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.IsWindowVisible
import platform.windows.RDW_ALLCHILDREN
import platform.windows.RDW_NOERASE
import platform.windows.RDW_NOINTERNALPAINT
import platform.windows.RDW_VALIDATE
import platform.windows.RECT
import platform.windows.RedrawWindow
import platform.windows.ReleaseDC
import platform.windows.SRCCOPY
import platform.windows.ScrollDC
import platform.windows.SelectClipRgn
import platform.windows.SelectObject
import platform.windows.SendMessageW
import platform.windows.SetBkMode
import platform.windows.SetTextColor
import platform.windows.SetViewportOrgEx
import platform.windows.TRANSPARENT
import platform.windows.ValidateRect
import platform.windows.WS_EX_LAYERED
import platform.windows.WS_VISIBLE
import kotlin.math.abs

/**
 * Single-pass offscreen GDI backbuffer compositor and retained viewport cache for eligible
 * retained `ScrollView` hierarchies.
 *
 * Preserves all genuine parent-child `HWND`s for hit-testing, accessibility, scrolling, and Win32
 * queries, while coalescing eligible child repaints (`GenericUIContainerW`,
 * `GenericUISemanticSurfaceW`, `GenericUIStyledContainerW`, `GenericUIBadgeW`, cached `"Static"`,
 * and `"Button"`) into a retained offscreen `HBITMAP` blitted to `svHwnd` (`DCX_CACHE |
 * DCX_CLIPSIBLINGS`) followed by `ValidateRect` across composited descendants. Supports exact
 * unchanged-frame blits and incremental scroll-strip shifts during drag/wheel scrolling.
 */
object Win32ScrollViewCompositor {

    private const val DCX_CACHE_FLAG: UInt = 0x00000002u
    private const val DCX_CLIPSIBLINGS_FLAG: UInt = 0x00000010u
    private const val BS_TYPEMASK_L: Long = 0x0000000FL
    private const val SS_TYPEMASK_L: Long = 0x0000001FL
    private const val WS_BORDER_L: Long = 0x00800000L
    private const val WS_EX_CLIENTEDGE_L: Long = 0x00000200L
    private val RDW_VALIDATE_ALL_FLAGS: UInt =
        (RDW_VALIDATE or RDW_NOERASE or RDW_NOINTERNALPAINT or RDW_ALLCHILDREN).toUInt()

    private const val OP_INELIGIBLE = -1
    private const val KIND_STD_CACHED = 0
    private const val KIND_BOOTSTRAP_BUTTON = 1
    private const val KIND_CUSTOM_STYLED = 2
    private const val KIND_SKIP_TRANSPARENT = 3
    private const val KIND_STATIC_DIRECT = 4
    private const val KIND_IMAGE = 5

    private class DrawOp {
        var kind: Int = 0
        var handle: Win32HwndHandle? = null
        var hwnd: HWND? = null
        var spec: StyledVisualSpec? = null
        var x: Int = 0
        var y: Int = 0
        var w: Int = 0
        var h: Int = 0
        var clipL: Int = 0
        var clipT: Int = 0
        var clipR: Int = 0
        var clipB: Int = 0
    }

    private var backbufferDc: HDC? = null
    private var backbufferBmp: HBITMAP? = null
    private var backbufferOldBmp: HGDIOBJ? = null
    private var backbufferW: Int = 0
    private var backbufferH: Int = 0

    private var backbufferOwnerHwnd: HWND? = null
    private var backbufferViewW: Int = 0
    private var backbufferViewH: Int = 0
    private var backbufferScrollX: Int = 0
    private var backbufferScrollY: Int = 0
    private var backbufferRingY: Int = 0
    private var backbufferIsDark: Boolean = false
    private var backbufferNonOverlayVer: Long = -1L
    private var backbufferAncestorEpoch: Long = -1L
    private var backbufferContentEpoch: Long = -1L
    private var backbufferOwnerContentVer: Long = -1L
    private var contentEpoch: Long = 0L

    private var stripDc: HDC? = null
    private var stripBmp: HBITMAP? = null
    private var stripOldBmp: HGDIOBJ? = null
    private var stripBufW: Int = 0
    private var stripBufH: Int = 0

    private var compositeDepth: Int = 0
    private var scratchClientRc: RECT? = null
    private var scratchUpdateRc: RECT? = null
    private var scratchScrollUpdateRc: RECT? = null
    private var scratchStaticRc: RECT? = null

    private val drawOps = ArrayList<DrawOp>(128)
    private var drawOpCount: Int = 0
    private var lastResolvedSpec: StyledVisualSpec? = null
    private val validatedHwnds = ArrayList<HWND>(128)
    private var validatedHwndsStale: Boolean = false
    private val scratchShownHandles = ArrayList<Win32HwndHandle>(16)
    private val dirtyLeafHwnds = LinkedHashSet<HWND>()
    private val scratchLeafChain = ArrayList<Win32HwndHandle>(12)
    private var totalVisibleDescendants: Int = 0

    /**
     * Marks retained `ScrollView` composited backbuffers stale after visual/state changes.
     */
    internal fun invalidateBackbufferContent() {
        contentEpoch++
        dirtyLeafHwnds.clear()
        validatedHwndsStale = false
    }

    /**
     * Invalidates retained composited backbuffers only if [hwnd] is the active composited
     * viewport owner or a descendant inside it.
     */
    internal fun invalidateBackbufferForHwnd(hwnd: HWND?) {
        val ownerHwnd = backbufferOwnerHwnd ?: return
        if (hwnd == null) return
        if (hwnd == ownerHwnd) {
            invalidateBackbufferContent()
            return
        }
        var cur: HWND? = Win32ControlMessageRouter.resolveEntry(hwnd)?.parentHwnd
        var hops = 0
        while (cur != null && hops < 32) {
            if (cur == ownerHwnd) {
                invalidateBackbufferContent()
                return
            }
            cur = Win32ControlMessageRouter.resolveEntry(cur)?.parentHwnd
            hops++
        }
    }

    /**
     * Records a leaf child `HWND` visual update so an active [Win32ScrollViewCompositor] ring
     * backbuffer can patch only that leaf rather than discarding the entire viewport cache.
     */
    internal fun invalidateLeafHwnd(hwnd: HWND?) {
        val ownerHwnd = backbufferOwnerHwnd ?: return
        if (hwnd == null) return
        if (hwnd == ownerHwnd) {
            invalidateBackbufferContent()
            return
        }
        val entry = Win32ControlMessageRouter.resolveEntry(hwnd)
        var cur: HWND? = entry?.parentHwnd
        var isDescendant = false
        var hops = 0
        while (cur != null && hops < 32) {
            if (cur == ownerHwnd) {
                isDescendant = true
                break
            }
            cur = Win32ControlMessageRouter.resolveEntry(cur)?.parentHwnd
            hops++
        }
        if (!isDescendant) return
        if (entry == null || entry.children.isNotEmpty() || dirtyLeafHwnds.size >= 32) {
            invalidateBackbufferContent()
            return
        }
        dirtyLeafHwnds.add(hwnd)
    }

    /**
     * Releases any retained offscreen backbuffer GDI objects (called when closing visual windows).
     */
    fun releaseBackbuffer() {
        WindowsImageNativeImpl.releasePaintCache()
        backbufferOwnerHwnd = null
        backbufferOwnerContentVer = -1L
        backbufferRingY = 0
        dirtyLeafHwnds.clear()
        validatedHwnds.clear()
        validatedHwndsStale = false
        stripDc?.let { dc ->
            stripOldBmp?.let { SelectObject(dc, it) }
            stripOldBmp = null
            stripBmp?.let { DeleteObject(it) }
            stripBmp = null
            DeleteDC(dc)
            stripDc = null
        }
        stripBufW = 0
        stripBufH = 0
        val dc = backbufferDc ?: return
        backbufferOldBmp?.let { SelectObject(dc, it) }
        backbufferOldBmp = null
        backbufferBmp?.let { DeleteObject(it) }
        backbufferBmp = null
        DeleteDC(dc)
        backbufferDc = null
        backbufferW = 0
        backbufferH = 0
    }

    private fun ensureBackbuffer(formatDc: HDC, reqW: Int, reqH: Int): HDC? {
        if (reqW <= 0 || reqH <= 0) return null
        val dc = backbufferDc ?: CreateCompatibleDC(formatDc)?.also { backbufferDc = it } ?: return null
        if (backbufferBmp == null || backbufferW < reqW || backbufferH < reqH) {
            backbufferOwnerHwnd = null
            val allocW = maxOf(reqW, backbufferW)
            val allocH = maxOf(reqH, backbufferH)
            val newBmp = CreateCompatibleBitmap(formatDc, allocW, allocH) ?: return null
            backbufferOldBmp?.let { SelectObject(dc, it) }
            backbufferBmp?.let { DeleteObject(it) }
            backbufferOldBmp = SelectObject(dc, newBmp)
            backbufferBmp = newBmp
            backbufferW = allocW
            backbufferH = allocH
        }
        return dc
    }

    private fun ensureStripBuffer(formatDc: HDC, reqW: Int, reqH: Int): HDC? {
        if (reqW <= 0 || reqH <= 0) return null
        val dc = stripDc ?: CreateCompatibleDC(formatDc)?.also { stripDc = it } ?: return null
        if (stripBmp == null || stripBufW < reqW || stripBufH < reqH) {
            val allocW = maxOf(reqW, stripBufW)
            val allocH = maxOf(reqH, stripBufH)
            val newBmp = CreateCompatibleBitmap(formatDc, allocW, allocH) ?: return null
            stripOldBmp?.let { SelectObject(dc, it) }
            stripBmp?.let { DeleteObject(it) }
            stripOldBmp = SelectObject(dc, newBmp)
            stripBmp = newBmp
            stripBufW = allocW
            stripBufH = allocH
        }
        return dc
    }

    private fun blitRingRectToDc(
        dstDc: HDC,
        srcBbDc: HDC,
        viewH: Int,
        ringY: Int,
        x: Int,
        y: Int,
        w: Int,
        h: Int
    ): Boolean {
        if (w <= 0 || h <= 0) return true
        val physY = (ringY + y) % viewH
        val firstH = minOf(h, viewH - physY)
        if (firstH > 0 && BitBlt(dstDc, x, y, w, firstH, srcBbDc, x, physY, SRCCOPY) == 0) return false
        val remH = h - firstH
        if (remH > 0 && BitBlt(dstDc, x, y + firstH, w, remH, srcBbDc, x, 0, SRCCOPY) == 0) return false
        return true
    }

    private fun copyStripIntoRingBackbuffer(
        bbDc: HDC,
        srcStripDc: HDC,
        viewH: Int,
        ringY: Int,
        stripL: Int,
        stripT: Int,
        stripW: Int,
        stripH: Int
    ) {
        val physY = (ringY + stripT) % viewH
        val firstH = minOf(stripH, viewH - physY)
        if (firstH > 0) {
            BitBlt(bbDc, stripL, physY, stripW, firstH, srcStripDc, 0, 0, SRCCOPY)
        }
        val remH = stripH - firstH
        if (remH > 0) {
            BitBlt(bbDc, stripL, 0, stripW, remH, srcStripDc, 0, firstH, SRCCOPY)
        }
    }

    private fun emitDrawOp(
        kind: Int,
        handle: Win32HwndHandle,
        hwnd: HWND,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        clipL: Int,
        clipT: Int,
        clipR: Int,
        clipB: Int
    ) {
        val op = if (drawOpCount < drawOps.size) {
            drawOps[drawOpCount]
        } else {
            DrawOp().also { drawOps.add(it) }
        }
        op.kind = kind
        op.handle = handle
        op.hwnd = hwnd
        op.spec = lastResolvedSpec
        op.x = x
        op.y = y
        op.w = w
        op.h = h
        op.clipL = clipL
        op.clipT = clipT
        op.clipR = clipR
        op.clipB = clipB
        drawOpCount++
    }

    private fun resolveEligibleOpKind(
        c: Win32HwndHandle,
        cls: String,
        cHwnd: HWND,
        isDark: Boolean
    ): Int {
        lastResolvedSpec = null
        if (c.effectiveOpacity < 0.996f ||
            (c.dwExStyle and WS_EX_LAYERED.toLong()) != 0L ||
            Win32LayeredStageHostHwnd.isStageHostHwnd(cHwnd)
        ) {
            return OP_INELIGIBLE
        }
        if (cls == "GenericUIImageW") {
            val imgOwner = c.ownerImpl as? WindowsImageNativeImpl ?: return OP_INELIGIBLE
            return if (imgOwner.hasActiveCssFilter()) OP_INELIGIBLE else KIND_IMAGE
        }
        if (c.customPaintCallback != null) {
            return OP_INELIGIBLE
        }
        return when (cls) {
            "Static" -> {
                val textOwner = c.ownerImpl as? DesktopTextNativeImpl<*> ?: return OP_INELIGIBLE
                if (Win32ControlMessageRouter.shouldUseTransparentStageCtlColor(cHwnd, c)) {
                    return OP_INELIGIBLE
                }
                if (c.effectiveEnabled &&
                    (c.dwStyle and WS_BORDER_L) == 0L &&
                    (c.dwExStyle and WS_EX_CLIENTEDGE_L) == 0L &&
                    (c.dwStyle and SS_TYPEMASK_L) <= 2L &&
                    !textOwner.getText().contains('&')
                ) {
                    KIND_STATIC_DIRECT
                } else {
                    KIND_STD_CACHED
                }
            }
            "Button" -> {
                val btnOwner = c.ownerImpl as? WindowsButtonNativeImpl ?: return OP_INELIGIBLE
                if ((c.dwStyle and BS_TYPEMASK_L) > 1L) return OP_INELIGIBLE
                if (Win32ControlMessageRouter.shouldUseTransparentStageCtlColor(cHwnd, c)) return OP_INELIGIBLE
                if (btnOwner.isNativeDefaultButtonMode()) {
                    KIND_STD_CACHED
                } else {
                    val spec = Win32StyledWidgetHelper.resolveEffectiveVisualSpec(c, btnOwner, cls, isDark)
                    if (spec.hasBackdropFilter || spec.filter?.hasActiveEffects == true) {
                        OP_INELIGIBLE
                    } else {
                        KIND_BOOTSTRAP_BUTTON
                    }
                }
            }
            "GenericUIContainerW",
            "GenericUISemanticSurfaceW",
            "GenericUIStyledContainerW",
            "GenericUIBadgeW",
            "GenericUIStyledButtonW",
            "GenericUIStyledComponentW" -> {
                val owner = c.ownerImpl ?: return OP_INELIGIBLE
                val spec = Win32StyledWidgetHelper.resolveEffectiveVisualSpec(c, owner, cls, isDark)
                if (spec.hasBackdropFilter || spec.filter?.hasActiveEffects == true) {
                    OP_INELIGIBLE
                } else if (spec.hasCustomBackground ||
                    spec.hasBorder ||
                    spec.hasFocusRing ||
                    spec.boxShadowColor != null ||
                    cls == "GenericUIBadgeW" ||
                    cls == "GenericUIStyledButtonW"
                ) {
                    lastResolvedSpec = spec
                    KIND_CUSTOM_STYLED
                } else {
                    KIND_SKIP_TRANSPARENT
                }
            }
            else -> OP_INELIGIBLE
        }
    }

    private fun isViewportRootEligible(svHandle: Win32HwndHandle, svHwnd: HWND): Boolean {
        if (svHandle.effectiveOpacity < 0.996f ||
            (svHandle.dwExStyle and WS_EX_LAYERED.toLong()) != 0L ||
            svHandle.customPaintCallback != null
        ) {
            return false
        }
        if (Win32LayeredStageHostHwnd.hasAnyStageHosts() &&
            Win32LayeredStageHostHwnd.isDescendantOfStageHost(svHwnd)
        ) {
            return false
        }
        return true
    }

    private fun checkSubtreeEligibilityOnly(
        parent: DesktopNativeWidget,
        isDark: Boolean
    ): Boolean {
        val children = parent.children
        for (i in children.indices) {
            val c = children[i] as? Win32HwndHandle ?: continue
            if (!c.effectiveVisible || c.effectiveOpacity <= 0.001f) {
                continue
            }
            val cHwnd = c.hwnd ?: return false
            if (IsWindow(cHwnd) == 0) return false
            if (resolveEligibleOpKind(c, c.actualWin32ClassName, cHwnd, isDark) == OP_INELIGIBLE) {
                return false
            }
            totalVisibleDescendants++
            if (c.children.isNotEmpty() && !checkSubtreeEligibilityOnly(c, isDark)) {
                return false
            }
        }
        return true
    }

    /**
     * Returns `true` if [scrollView] and all its active non-culled descendants qualify for
     * single-pass offscreen backbuffer compositing and `SWP_NOREDRAW` scroll repositioning.
     */
    internal fun canUseFastScrollComposite(scrollView: WindowsScrollViewNativeImpl): Boolean {
        val svHwnd = scrollView.nativeWidget.hwnd ?: return false
        if (IsWindow(svHwnd) == 0) return false
        if (!isViewportRootEligible(scrollView.nativeWidget, svHwnd)) return false
        val isDark = Win32NativeWindowHost.isEffectivelyDarkTheme()
        val prevCount = totalVisibleDescendants
        totalVisibleDescendants = 0
        return try {
            checkSubtreeEligibilityOnly(scrollView.nativeWidget, isDark) && totalVisibleDescendants >= 2
        } finally {
            totalVisibleDescendants = prevCount
        }
    }

    private fun collectSubtree(
        parent: DesktopNativeWidget,
        originX: Int,
        originY: Int,
        clipL: Int,
        clipT: Int,
        clipR: Int,
        clipB: Int,
        dl: Int,
        dt: Int,
        dr: Int,
        db: Int,
        isFullViewport: Boolean,
        scrollX: Int,
        scrollY: Int,
        isDirectChildOfScrollView: Boolean,
        isDark: Boolean,
        collectStripOnly: Boolean = false,
        isLazyListHost: Boolean = false,
        svHwnd: HWND? = null
    ): Boolean {
        val children = parent.children
        val count = children.size
        if (count == 0) return true

        var hasCustomZ = false
        for (i in 0 until count) {
            val h = children[i] as? Win32HwndHandle
            if (h != null && h.desiredZIndex != 0) {
                hasCustomZ = true
                break
            }
        }

        val ordered: List<DesktopNativeWidget> = if (!hasCustomZ) {
            children
        } else {
            children.sortedWith(compareBy<DesktopNativeWidget> {
                (it as? Win32HwndHandle)?.desiredZIndex ?: 0
            })
        }

        for (i in ordered.indices) {
            val c = ordered[i] as? Win32HwndHandle ?: continue
            if (!c.effectiveVisible ||
                c.effectiveOpacity <= 0.001f ||
                Win32ControlMessageRouter.isViewportCulled(c)
            ) {
                continue
            }
            if (isLazyListHost &&
                isDirectChildOfScrollView &&
                ((c.dwStyle and WS_VISIBLE.toLong()) == 0L || (svHwnd != null && c.parentHwnd != svHwnd))
            ) {
                continue
            }

            val localX = if (c.lastAppliedX != Int.MIN_VALUE) {
                c.lastAppliedX
            } else if (isDirectChildOfScrollView && !isLazyListHost) {
                c.bounds.x - scrollX
            } else {
                c.bounds.x
            }
            val localY = if (c.lastAppliedY != Int.MIN_VALUE) {
                c.lastAppliedY
            } else if (isDirectChildOfScrollView && !isLazyListHost) {
                c.bounds.y - scrollY
            } else {
                c.bounds.y
            }
            val cw = if (c.lastAppliedW > 0) c.lastAppliedW else c.bounds.width.coerceAtLeast(0)
            val ch = if (c.lastAppliedH > 0) c.lastAppliedH else c.bounds.height.coerceAtLeast(0)
            val cx = originX + localX
            val cy = originY + localY

            val nClipL = maxOf(clipL, cx)
            val nClipT = maxOf(clipT, cy)
            val nClipR = minOf(clipR, cx + cw)
            val nClipB = minOf(clipB, cy + ch)
            val intersectsClip = nClipR > nClipL && nClipB > nClipT && cw > 0 && ch > 0
            if (collectStripOnly && !intersectsClip) {
                continue
            }

            val cHwnd = c.hwnd ?: return false
            if (IsWindow(cHwnd) == 0) return false
            val opKind = resolveEligibleOpKind(c, c.actualWin32ClassName, cHwnd, isDark)
            if (opKind == OP_INELIGIBLE) return false
            totalVisibleDescendants++

            if (!collectStripOnly && (isFullViewport || (cx >= dl && cy >= dt && cx + cw <= dr && cy + ch <= db))) {
                validatedHwnds.add(cHwnd)
            }

            if (intersectsClip) {
                if (opKind != KIND_SKIP_TRANSPARENT) {
                    emitDrawOp(opKind, c, cHwnd, cx, cy, cw, ch, nClipL, nClipT, nClipR, nClipB)
                }
                if (c.children.isNotEmpty()) {
                    if (!collectSubtree(
                            parent = c,
                            originX = cx,
                            originY = cy,
                            clipL = nClipL,
                            clipT = nClipT,
                            clipR = nClipR,
                            clipB = nClipB,
                            dl = dl,
                            dt = dt,
                            dr = dr,
                            db = db,
                            isFullViewport = isFullViewport,
                            scrollX = scrollX,
                            scrollY = scrollY,
                            isDirectChildOfScrollView = false,
                            isDark = isDark,
                            collectStripOnly = collectStripOnly,
                            isLazyListHost = isLazyListHost,
                            svHwnd = svHwnd
                        )
                    ) {
                        return false
                    }
                }
            } else if (!collectStripOnly && isFullViewport && c.children.isNotEmpty()) {
                if (!collectSubtree(
                        parent = c,
                        originX = cx,
                        originY = cy,
                        clipL = 0,
                        clipT = 0,
                        clipR = 0,
                        clipB = 0,
                        dl = dl,
                        dt = dt,
                        dr = dr,
                        db = db,
                        isFullViewport = true,
                        scrollX = scrollX,
                        scrollY = scrollY,
                        isDirectChildOfScrollView = false,
                        isDark = isDark,
                        collectStripOnly = false,
                        isLazyListHost = isLazyListHost,
                        svHwnd = svHwnd
                    )
                ) {
                    return false
                }
            }
        }
        return true
    }

    private fun hasAnyDirtyDirectChild(svHandle: DesktopNativeWidget): Boolean {
        val children = svHandle.children
        for (i in children.indices) {
            val c = children[i] as? Win32HwndHandle ?: continue
            if (!c.effectiveVisible ||
                c.effectiveOpacity <= 0.001f ||
                Win32ControlMessageRouter.isViewportCulled(c)
            ) {
                continue
            }
            val ch = c.hwnd ?: continue
            if (GetUpdateRect(ch, null, 0) != 0) return true
        }
        return false
    }

    private fun validateCollectedHwnds(checkIsWindow: Boolean) {
        for (i in validatedHwnds.indices) {
            val h = validatedHwnds[i]
            if (!checkIsWindow || IsWindow(h) != 0) {
                ValidateRect(h, null)
            }
        }
    }

    private fun paintStaticDirectToDc(
        opHandle: Win32HwndHandle,
        targetDc: HDC,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        clipL: Int,
        clipT: Int,
        clipR: Int,
        clipB: Int,
        isDark: Boolean,
        fillTransparentBgRef: UInt? = null
    ) {
        val textOwner = opHandle.ownerImpl as? DesktopTextNativeImpl<*> ?: return
        val text = textOwner.getText()
        if (w <= 0 || h <= 0 || clipR <= clipL || clipB <= clipT) return
        SelectClipRgn(targetDc, null)
        IntersectClipRect(targetDc, clipL, clipT, clipR, clipB)
        try {
            val rc = scratchStaticRc ?: nativeHeap.alloc<RECT>().also { scratchStaticRc = it }
            rc.left = x
            rc.top = y
            rc.right = x + w
            rc.bottom = y + h
            if (!opHandle.isTransparentCtlColor) {
                Win32ControlMessageRouter.obtainCachedSolidBrush(opHandle.bgColorRef)?.let { brush ->
                    FillRect(targetDc, rc.ptr, brush)
                }
            } else if (fillTransparentBgRef != null) {
                Win32ControlMessageRouter.obtainCachedSolidBrush(fillTransparentBgRef)?.let { brush ->
                    FillRect(targetDc, rc.ptr, brush)
                }
            }
            if (text.isNotEmpty()) {
                val fgRef = if (opHandle.hasCustomColors) {
                    opHandle.fgColorRef
                } else if (isDark) {
                    Win32DwmUxThemeBridge.colorRefRgb(242, 242, 245)
                } else {
                    Win32DwmUxThemeBridge.colorRefRgb(20, 20, 24)
                }
                val alignFlag = when ((opHandle.dwStyle and SS_TYPEMASK_L).toInt()) {
                    1 -> DT_CENTER
                    2 -> DT_RIGHT
                    else -> DT_LEFT
                }
                val oldFont = opHandle.fontHandle?.let { SelectObject(targetDc, it) }
                val prevBk = SetBkMode(targetDc, TRANSPARENT)
                val prevColor = SetTextColor(targetDc, fgRef)
                try {
                    DrawTextW(targetDc, text, -1, rc.ptr, (alignFlag or DT_WORDBREAK or DT_NOPREFIX).toUInt())
                } finally {
                    if (prevColor != 0xFFFFFFFFu) SetTextColor(targetDc, prevColor)
                    if (prevBk != 0) SetBkMode(targetDc, prevBk)
                    if (oldFont != null) SelectObject(targetDc, oldFont)
                }
            }
        } finally {
            SelectClipRgn(targetDc, null)
        }
    }

    private fun renderOpsIntoBackbuffer(
        svHwnd: HWND,
        svHandle: Win32HwndHandle,
        svHasCustomPaint: Boolean,
        compDc: HDC,
        bbDc: HDC,
        viewW: Int,
        viewH: Int,
        dirtyL: Int,
        dirtyT: Int,
        dirtyR: Int,
        dirtyB: Int,
        isDark: Boolean,
        dstOffX: Int = 0,
        dstOffY: Int = 0
    ): Boolean {
        if (svHasCustomPaint) {
            if (dstOffX != 0 || dstOffY != 0) {
                SelectClipRgn(bbDc, null)
                IntersectClipRect(bbDc, dirtyL + dstOffX, dirtyT + dstOffY, dirtyR + dstOffX, dirtyB + dstOffY)
                SetViewportOrgEx(bbDc, dstOffX, dstOffY, null)
                try {
                    Win32StyledWidgetHelper.paintCustomEntry(
                        entry = svHandle,
                        hwnd = svHwnd,
                        hdc = bbDc,
                        width = viewW,
                        height = viewH,
                        dirtyLeft = dirtyL,
                        dirtyTop = dirtyT,
                        dirtyRight = dirtyR,
                        dirtyBottom = dirtyB
                    )
                } finally {
                    SetViewportOrgEx(bbDc, 0, 0, null)
                    SelectClipRgn(bbDc, null)
                }
            } else {
                Win32StyledWidgetHelper.paintCustomEntry(
                    entry = svHandle,
                    hwnd = svHwnd,
                    hdc = bbDc,
                    width = viewW,
                    height = viewH,
                    dirtyLeft = dirtyL,
                    dirtyTop = dirtyT,
                    dirtyRight = dirtyR,
                    dirtyBottom = dirtyB
                )
            }
        } else {
            val fillW = if (dstOffX != 0) dirtyR + dstOffX else viewW
            val fillH = if (dstOffY != 0) dirtyB + dstOffY else viewH
            Win32StyledWidgetHelper.fillSolidParentBackdrop(
                hwnd = svHwnd,
                hdc = bbDc,
                width = fillW,
                height = fillH,
                isDark = isDark,
                dirtyLeft = dirtyL + dstOffX,
                dirtyTop = dirtyT + dstOffY,
                dirtyRight = dirtyR + dstOffX,
                dirtyBottom = dirtyB + dstOffY
            )
        }

        for (i in 0 until drawOpCount) {
            val op = drawOps[i]
            val opHandle = op.handle ?: continue
            val opHwnd = op.hwnd ?: continue
            when (op.kind) {
                KIND_STD_CACHED -> {
                    val isTransparentStatic = opHandle.actualWin32ClassName == "Static" && opHandle.isTransparentCtlColor
                    val staticPlan = if (isTransparentStatic) {
                        Win32StyledWidgetHelper.resolveAncestorBackdropPlan(opHwnd, isDark)
                    } else {
                        null
                    }
                    if (staticPlan != null && staticPlan.hasNonSolidSurfaceBackdrop) {
                        SelectClipRgn(bbDc, null)
                        IntersectClipRect(bbDc, op.clipL + dstOffX, op.clipT + dstOffY, op.clipR + dstOffX, op.clipB + dstOffY)
                        SetViewportOrgEx(bbDc, op.x + dstOffX, op.y + dstOffY, null)
                        val prevPass = Win32ControlMessageRouter.compositorTransparentStaticPass
                        Win32ControlMessageRouter.compositorTransparentStaticPass = true
                        try {
                            SendMessageW(opHwnd, 0x0318u /* WM_PRINTCLIENT */, bbDc.toLong().toULong(), 0x00000004L /* PRF_CLIENT */)
                        } finally {
                            Win32ControlMessageRouter.compositorTransparentStaticPass = prevPass
                            SetViewportOrgEx(bbDc, 0, 0, null)
                            SelectClipRgn(bbDc, null)
                        }
                    } else {
                        val ok = Win32RetainedControlPaintCache.paintCachedStandardControlToDc(
                            hwnd = opHwnd,
                            entry = opHandle,
                            targetDc = bbDc,
                            formatDc = compDc,
                            dstX = op.x + dstOffX,
                            dstY = op.y + dstOffY,
                            clipLeft = op.clipL + dstOffX,
                            clipTop = op.clipT + dstOffY,
                            clipRight = op.clipR + dstOffX,
                            clipBottom = op.clipB + dstOffY,
                            isDark = isDark,
                            isTransparentStage = false,
                            knownSolidBackdrop = isTransparentStatic,
                            knownSolidBgColor = staticPlan?.solidColor
                        )
                        if (!ok) return false
                    }
                }
                KIND_BOOTSTRAP_BUTTON -> {
                    val btnOwner = opHandle.ownerImpl as? WindowsButtonNativeImpl ?: return false
                    SelectClipRgn(bbDc, null)
                    IntersectClipRect(bbDc, op.clipL + dstOffX, op.clipT + dstOffY, op.clipR + dstOffX, op.clipB + dstOffY)
                    SetViewportOrgEx(bbDc, op.x + dstOffX, op.y + dstOffY, null)
                    try {
                        Win32StyledWidgetHelper.paintCustomBootstrapButtonToHdc(
                            entry = opHandle,
                            hwnd = opHwnd,
                            hdc = bbDc,
                            width = op.w,
                            height = op.h,
                            owner = btnOwner
                        )
                    } finally {
                        SetViewportOrgEx(bbDc, 0, 0, null)
                        SelectClipRgn(bbDc, null)
                    }
                }
                KIND_CUSTOM_STYLED -> {
                    SelectClipRgn(bbDc, null)
                    IntersectClipRect(bbDc, op.clipL + dstOffX, op.clipT + dstOffY, op.clipR + dstOffX, op.clipB + dstOffY)
                    SetViewportOrgEx(bbDc, op.x + dstOffX, op.y + dstOffY, null)
                    try {
                        Win32StyledWidgetHelper.paintCustomEntry(
                            entry = opHandle,
                            hwnd = opHwnd,
                            hdc = bbDc,
                            width = op.w,
                            height = op.h,
                            dirtyLeft = (op.clipL - op.x).coerceIn(0, op.w),
                            dirtyTop = (op.clipT - op.y).coerceIn(0, op.h),
                            dirtyRight = (op.clipR - op.x).coerceIn(0, op.w),
                            dirtyBottom = (op.clipB - op.y).coerceIn(0, op.h),
                            isDarkOverride = isDark,
                            preResolvedSpec = op.spec
                        )
                    } finally {
                        SetViewportOrgEx(bbDc, 0, 0, null)
                        SelectClipRgn(bbDc, null)
                    }
                }
                KIND_STATIC_DIRECT -> {
                    paintStaticDirectToDc(
                        opHandle = opHandle,
                        targetDc = bbDc,
                        x = op.x + dstOffX,
                        y = op.y + dstOffY,
                        w = op.w,
                        h = op.h,
                        clipL = op.clipL + dstOffX,
                        clipT = op.clipT + dstOffY,
                        clipR = op.clipR + dstOffX,
                        clipB = op.clipB + dstOffY,
                        isDark = isDark,
                        fillTransparentBgRef = null
                    )
                }
                KIND_IMAGE -> {
                    val imgOwner = opHandle.ownerImpl as? WindowsImageNativeImpl ?: return false
                    SelectClipRgn(bbDc, null)
                    IntersectClipRect(bbDc, op.clipL + dstOffX, op.clipT + dstOffY, op.clipR + dstOffX, op.clipB + dstOffY)
                    SetViewportOrgEx(bbDc, op.x + dstOffX, op.y + dstOffY, null)
                    try {
                        imgOwner.paintImageToDc(
                            hwnd = opHwnd,
                            hdc = bbDc,
                            width = op.w,
                            height = op.h,
                            isDark = isDark,
                            targetHasBackdrop = true
                        )
                    } finally {
                        SetViewportOrgEx(bbDc, 0, 0, null)
                        SelectClipRgn(bbDc, null)
                    }
                }
            }
        }
        return true
    }

    private fun patchDirtyLeafHwndsIntoRing(
        svHandle: Win32HwndHandle,
        compDc: HDC,
        bbDc: HDC,
        viewW: Int,
        viewH: Int,
        ringY: Int,
        curScrollX: Int,
        curScrollY: Int,
        isDark: Boolean,
        blitToCompDc: Boolean
    ): Boolean {
        if (dirtyLeafHwnds.isEmpty()) return true
        val isLazyListHost = svHandle.ownerImpl is WindowsLazyListNativeImpl
        for (dirtyHwnd in dirtyLeafHwnds) {
            val entry = Win32ControlMessageRouter.resolveEntry(dirtyHwnd) ?: continue
            if (!entry.effectiveVisible ||
                entry.effectiveOpacity <= 0.001f ||
                Win32ControlMessageRouter.isViewportCulled(entry) ||
                IsWindow(dirtyHwnd) == 0
            ) {
                continue
            }

            scratchLeafChain.clear()
            var cur: Win32HwndHandle? = entry
            var hops = 0
            var reachedSv = false
            var invisibleAncestor = false
            while (cur != null && hops < 32) {
                if (cur === svHandle) {
                    reachedSv = true
                    break
                }
                if (!cur.effectiveVisible ||
                    cur.effectiveOpacity <= 0.001f ||
                    Win32ControlMessageRouter.isViewportCulled(cur)
                ) {
                    invisibleAncestor = true
                    break
                }
                scratchLeafChain.add(cur)
                cur = (cur.parentWidget as? Win32HwndHandle)
                    ?: cur.parentHwnd?.let { Win32ControlMessageRouter.resolveEntry(it) }
                hops++
            }
            if (!reachedSv || invisibleAncestor || scratchLeafChain.isEmpty()) continue

            var originX = 0
            var originY = 0
            var clipL = 0
            var clipT = 0
            var clipR = viewW
            var clipB = viewH
            var vx = 0
            var vy = 0
            var vw = 0
            var vh = 0
            val topIdx = scratchLeafChain.lastIndex
            for (idx in topIdx downTo 0) {
                val node = scratchLeafChain[idx]
                val isDirect = idx == topIdx
                val localX = if (node.lastAppliedX != Int.MIN_VALUE) {
                    node.lastAppliedX
                } else if (isDirect && !isLazyListHost) {
                    node.bounds.x - curScrollX
                } else {
                    node.bounds.x
                }
                val localY = if (node.lastAppliedY != Int.MIN_VALUE) {
                    node.lastAppliedY
                } else if (isDirect && !isLazyListHost) {
                    node.bounds.y - curScrollY
                } else {
                    node.bounds.y
                }
                val nw = if (node.lastAppliedW > 0) node.lastAppliedW else node.bounds.width.coerceAtLeast(0)
                val nh = if (node.lastAppliedH > 0) node.lastAppliedH else node.bounds.height.coerceAtLeast(0)
                vx = originX + localX
                vy = originY + localY
                vw = nw
                vh = nh
                clipL = maxOf(clipL, vx)
                clipT = maxOf(clipT, vy)
                clipR = minOf(clipR, vx + nw)
                clipB = minOf(clipB, vy + nh)
                originX = vx
                originY = vy
            }
            if (clipR <= clipL || clipB <= clipT || vw <= 0 || vh <= 0) continue

            val opKind = resolveEligibleOpKind(entry, entry.actualWin32ClassName, dirtyHwnd, isDark)
            if (opKind == OP_INELIGIBLE || opKind == KIND_IMAGE) return false
            if (opKind == KIND_SKIP_TRANSPARENT) continue

            val cw = clipR - clipL
            val ch = clipB - clipT
            if (opKind == KIND_STATIC_DIRECT) {
                var bgRef: UInt? = null
                if (entry.isTransparentCtlColor) {
                    val plan = Win32StyledWidgetHelper.resolveAncestorBackdropPlan(dirtyHwnd, isDark)
                    if (plan.hasNonSolidSurfaceBackdrop) return false
                    bgRef = Win32DwmUxThemeBridge.colorRefRgb(plan.solidColor.r, plan.solidColor.g, plan.solidColor.b)
                }
                val sDc = ensureStripBuffer(compDc, cw, ch) ?: return false
                paintStaticDirectToDc(
                    opHandle = entry,
                    targetDc = sDc,
                    x = vx - clipL,
                    y = vy - clipT,
                    w = vw,
                    h = vh,
                    clipL = 0,
                    clipT = 0,
                    clipR = cw,
                    clipB = ch,
                    isDark = isDark,
                    fillTransparentBgRef = bgRef
                )
                copyStripIntoRingBackbuffer(bbDc, sDc, viewH, ringY, clipL, clipT, cw, ch)
                if (blitToCompDc && BitBlt(compDc, clipL, clipT, cw, ch, sDc, 0, 0, SRCCOPY) == 0) {
                    return false
                }
            } else if (opKind == KIND_STD_CACHED) {
                val isTransparentStatic = entry.actualWin32ClassName == "Static" && entry.isTransparentCtlColor
                val staticPlan = if (isTransparentStatic) {
                    Win32StyledWidgetHelper.resolveAncestorBackdropPlan(dirtyHwnd, isDark)
                } else {
                    null
                }
                if (staticPlan != null && staticPlan.hasNonSolidSurfaceBackdrop) return false
                val physT = (ringY + clipT) % viewH
                if (physT + ch <= viewH) {
                    val ok = Win32RetainedControlPaintCache.paintCachedStandardControlToDc(
                        hwnd = dirtyHwnd,
                        entry = entry,
                        targetDc = bbDc,
                        formatDc = compDc,
                        dstX = vx,
                        dstY = vy + (physT - clipT),
                        clipLeft = clipL,
                        clipTop = physT,
                        clipRight = clipR,
                        clipBottom = physT + ch,
                        isDark = isDark,
                        isTransparentStage = false,
                        knownSolidBackdrop = isTransparentStatic,
                        knownSolidBgColor = staticPlan?.solidColor
                    )
                    if (!ok) return false
                } else {
                    val sDc = ensureStripBuffer(compDc, cw, ch) ?: return false
                    val ok = Win32RetainedControlPaintCache.paintCachedStandardControlToDc(
                        hwnd = dirtyHwnd,
                        entry = entry,
                        targetDc = sDc,
                        formatDc = compDc,
                        dstX = vx - clipL,
                        dstY = vy - clipT,
                        clipLeft = 0,
                        clipTop = 0,
                        clipRight = cw,
                        clipBottom = ch,
                        isDark = isDark,
                        isTransparentStage = false,
                        knownSolidBackdrop = isTransparentStatic,
                        knownSolidBgColor = staticPlan?.solidColor
                    )
                    if (!ok) return false
                    copyStripIntoRingBackbuffer(bbDc, sDc, viewH, ringY, clipL, clipT, cw, ch)
                }
                if (blitToCompDc && !blitRingRectToDc(compDc, bbDc, viewH, ringY, clipL, clipT, cw, ch)) {
                    return false
                }
            } else {
                val resolvedSpec = lastResolvedSpec
                val sDc = ensureStripBuffer(compDc, cw, ch) ?: return false
                SelectClipRgn(sDc, null)
                IntersectClipRect(sDc, 0, 0, cw, ch)
                SetViewportOrgEx(sDc, vx - clipL, vy - clipT, null)
                try {
                    if (opKind == KIND_BOOTSTRAP_BUTTON) {
                        val btnOwner = entry.ownerImpl as? WindowsButtonNativeImpl ?: return false
                        Win32StyledWidgetHelper.paintCustomBootstrapButtonToHdc(
                            entry = entry,
                            hwnd = dirtyHwnd,
                            hdc = sDc,
                            width = vw,
                            height = vh,
                            owner = btnOwner
                        )
                    } else {
                        Win32StyledWidgetHelper.paintCustomEntry(
                            entry = entry,
                            hwnd = dirtyHwnd,
                            hdc = sDc,
                            width = vw,
                            height = vh,
                            dirtyLeft = (clipL - vx).coerceIn(0, vw),
                            dirtyTop = (clipT - vy).coerceIn(0, vh),
                            dirtyRight = (clipR - vx).coerceIn(0, vw),
                            dirtyBottom = (clipB - vy).coerceIn(0, vh),
                            isDarkOverride = isDark,
                            preResolvedSpec = resolvedSpec
                        )
                    }
                } finally {
                    SetViewportOrgEx(sDc, 0, 0, null)
                    SelectClipRgn(sDc, null)
                }
                copyStripIntoRingBackbuffer(bbDc, sDc, viewH, ringY, clipL, clipT, cw, ch)
                if (blitToCompDc && BitBlt(compDc, clipL, clipT, cw, ch, sDc, 0, 0, SRCCOPY) == 0) {
                    return false
                }
            }
            ValidateRect(dirtyHwnd, null)
        }
        dirtyLeafHwnds.clear()
        return true
    }

    /**
     * Attempts to service `WM_PAINT` for [scrollView] (`[svHwnd]`) from the retained offscreen
     * backbuffer via unchanged-frame blit, incremental scroll-strip shift + paint, or full viewport
     * compositing. Returns `true` if handled (with [svHwnd] and composited descendants validated),
     * or `false` cleanly to fall back to per-`HWND` Win32 painting.
     */
    internal fun tryCompositeScrollViewPaint(
        scrollView: WindowsScrollViewNativeImpl,
        svHwnd: HWND
    ): Boolean = tryCompositeViewportPaint(
        owner = scrollView,
        svHandle = scrollView.nativeWidget,
        svHwnd = svHwnd,
        curScrollX = scrollView.currentScrollX(),
        curScrollY = scrollView.currentScrollY(),
        isLazyListHost = false,
        ownerContentVer = 0L,
        drainShownFn = { scrollView.drainPendingShownHandles(it) }
    )

    /**
     * Attempts to service `WM_PAINT` for [lazyList] (`[lvHwnd]`) from the retained offscreen
     * backbuffer via unchanged-frame blit or single-pass viewport compositing.
     */
    internal fun tryCompositeLazyListPaint(
        lazyList: WindowsLazyListNativeImpl,
        lvHwnd: HWND
    ): Boolean = tryCompositeViewportPaint(
        owner = lazyList,
        svHandle = lazyList.nativeWidget,
        svHwnd = lvHwnd,
        curScrollX = lazyList.currentScrollX(),
        curScrollY = lazyList.currentScrollY(),
        isLazyListHost = true,
        ownerContentVer = lazyList.compositorContentVersion(),
        drainShownFn = null
    )

    private fun tryCompositeViewportPaint(
        owner: DesktopBaseContainerNativeImpl<Win32HwndHandle>,
        svHandle: Win32HwndHandle,
        svHwnd: HWND,
        curScrollX: Int,
        curScrollY: Int,
        isLazyListHost: Boolean,
        ownerContentVer: Long,
        drainShownFn: ((ArrayList<Win32HwndHandle>) -> Boolean)?
    ): Boolean {
        if (compositeDepth > 0 || IsWindow(svHwnd) == 0 || IsWindowVisible(svHwnd) == 0) return false
        if (!isViewportRootEligible(svHandle, svHwnd)) return false

        val clientRc = scratchClientRc ?: nativeHeap.alloc<RECT>().also { scratchClientRc = it }
        val updateRc = scratchUpdateRc ?: nativeHeap.alloc<RECT>().also { scratchUpdateRc = it }
        if (GetClientRect(svHwnd, clientRc.ptr) == 0) return false
        val viewW = clientRc.right - clientRc.left
        val viewH = clientRc.bottom - clientRc.top
        if (viewW <= 0 || viewH <= 0) return false

        if (GetUpdateRect(svHwnd, updateRc.ptr, 0) == 0) return false
        val dl = updateRc.left.coerceIn(0, viewW)
        val dt = updateRc.top.coerceIn(0, viewH)
        val dr = updateRc.right.coerceIn(dl, viewW)
        val db = updateRc.bottom.coerceIn(dt, viewH)
        if (dr <= dl || db <= dt) {
            ValidateRect(svHwnd, null)
            return true
        }

        val isDark = Win32NativeWindowHost.isEffectivelyDarkTheme()
        val svSpec = Win32StyledWidgetHelper.resolveEffectiveVisualSpec(
            entry = svHandle,
            owner = owner,
            win32Class = svHandle.actualWin32ClassName,
            isDark = isDark
        )
        if (svSpec.hasBackdropFilter || svSpec.filter?.hasActiveEffects == true) return false
        val svHasCustomPaint = svSpec.hasCustomBackground ||
            svSpec.hasBorder ||
            svSpec.hasFocusRing ||
            svSpec.boxShadowColor != null

        val curNonOverlayVer = DesktopNativeWidget.globalNonOverlayMutationVersion
        val curAncestorEpoch = Win32StyledWidgetHelper.ancestorBgCacheEpoch
        val curContentEpoch = contentEpoch
        val isFullViewport = (dl == 0 && dt == 0 && dr == viewW && db == viewH)

        val baseBackbufferMatches = backbufferDc != null &&
            backbufferBmp != null &&
            backbufferOwnerHwnd == svHwnd &&
            backbufferViewW == viewW &&
            backbufferViewH == viewH &&
            backbufferIsDark == isDark &&
            backbufferNonOverlayVer == curNonOverlayVer &&
            backbufferAncestorEpoch == curAncestorEpoch &&
            backbufferContentEpoch == curContentEpoch &&
            backbufferOwnerContentVer == ownerContentVer

        // Fast Path A: exact retained backbuffer hit (unchanged frame / RedrawWindow benchmark)
        if (baseBackbufferMatches && backbufferScrollX == curScrollX && backbufferScrollY == curScrollY) {
            var handledFastA = false
            compositeDepth++
            try {
                val bbDc = backbufferDc
                val compDc = if (bbDc != null) {
                    GetDCEx(svHwnd, null, DCX_CACHE_FLAG or DCX_CLIPSIBLINGS_FLAG)
                } else {
                    null
                }
                if (bbDc != null && compDc != null) {
                    val ok = try {
                        val patched = if (dirtyLeafHwnds.isNotEmpty()) {
                            patchDirtyLeafHwndsIntoRing(
                                svHandle = svHandle,
                                compDc = compDc,
                                bbDc = bbDc,
                                viewW = viewW,
                                viewH = viewH,
                                ringY = backbufferRingY,
                                curScrollX = curScrollX,
                                curScrollY = curScrollY,
                                isDark = isDark,
                                blitToCompDc = false
                            )
                        } else {
                            true
                        }
                        if (patched) {
                            blitRingRectToDc(compDc, bbDc, viewH, backbufferRingY, dl, dt, dr - dl, db - dt)
                        } else {
                            backbufferOwnerHwnd = null
                            dirtyLeafHwnds.clear()
                            false
                        }
                    } finally {
                        ReleaseDC(svHwnd, compDc)
                    }
                    if (ok) {
                        ValidateRect(svHwnd, null)
                        if (isFullViewport) {
                            if (!validatedHwndsStale) {
                                RedrawWindow(svHwnd, null, null, RDW_VALIDATE_ALL_FLAGS)
                            } else {
                                RedrawWindow(svHwnd, null, null, RDW_VALIDATE_ALL_FLAGS)
                            }
                        }
                        handledFastA = true
                    }
                }
            } finally {
                compositeDepth--
            }
            if (handledFastA) return true
        }

        // Fast Path B: incremental vertical (O(1) ring buffer + strip) or horizontal scroll shift
        val svCompositedBackdrop = Win32StyledWidgetHelper.hasNonSolidSurfaceBackdrop(svHwnd, isDark) ||
            svSpec.backgroundGradient != null
        val canShiftVert = !isLazyListHost &&
            baseBackbufferMatches &&
            !svCompositedBackdrop &&
            isFullViewport &&
            backbufferScrollX == curScrollX &&
            curScrollY != backbufferScrollY &&
            abs(curScrollY - backbufferScrollY) < viewH
        val canShiftHorz = !isLazyListHost &&
            !canShiftVert &&
            !svCompositedBackdrop &&
            backbufferRingY == 0 &&
            baseBackbufferMatches &&
            isFullViewport &&
            backbufferScrollY == curScrollY &&
            curScrollX != backbufferScrollX &&
            abs(curScrollX - backbufferScrollX) < viewW

        if (canShiftVert || canShiftHorz) {
            val dy = curScrollY - backbufferScrollY
            val dx = curScrollX - backbufferScrollX
            val stripL: Int
            val stripT: Int
            val stripR: Int
            val stripB: Int
            if (canShiftVert) {
                if (dy > 0) {
                    stripL = 0
                    stripT = viewH - dy
                    stripR = viewW
                    stripB = viewH
                } else {
                    stripL = 0
                    stripT = 0
                    stripR = viewW
                    stripB = -dy
                }
            } else {
                if (dx > 0) {
                    stripL = viewW - dx
                    stripT = 0
                    stripR = viewW
                    stripB = viewH
                } else {
                    stripL = 0
                    stripT = 0
                    stripR = -dx
                    stripB = viewH
                }
            }

            val dirtyDirectChild = hasAnyDirtyDirectChild(svHandle)
            val collectStripOnly = !dirtyDirectChild
            scratchShownHandles.clear()
            val hasShown = drainShownFn?.invoke(scratchShownHandles) == true
            drawOpCount = 0
            if (!collectStripOnly) {
                validatedHwnds.clear()
            }
            totalVisibleDescendants = 0
            val collectedOk = collectSubtree(
                parent = svHandle,
                originX = 0,
                originY = 0,
                clipL = stripL,
                clipT = stripT,
                clipR = stripR,
                clipB = stripB,
                dl = 0,
                dt = 0,
                dr = viewW,
                db = viewH,
                isFullViewport = true,
                scrollX = curScrollX,
                scrollY = curScrollY,
                isDirectChildOfScrollView = true,
                isDark = isDark,
                collectStripOnly = collectStripOnly,
                isLazyListHost = isLazyListHost,
                svHwnd = svHwnd
            )
            if (!collectedOk || (!collectStripOnly && totalVisibleDescendants < 2)) {
                scratchShownHandles.clear()
                backbufferOwnerHwnd = null
                dirtyLeafHwnds.clear()
                return false
            }

            compositeDepth++
            try {
                ValidateRect(svHwnd, null)
                val compDc = GetDCEx(svHwnd, null, DCX_CACHE_FLAG or DCX_CLIPSIBLINGS_FLAG) ?: run {
                    scratchShownHandles.clear()
                    return false
                }
                var updatedRingY = backbufferRingY
                val rendered = try {
                    val bbDc = backbufferDc ?: run {
                        backbufferOwnerHwnd = null
                        dirtyLeafHwnds.clear()
                        return false
                    }
                    val shiftedOk = if (canShiftVert) {
                        val nextRingY = ((backbufferRingY + dy) % viewH + viewH) % viewH
                        val stripW = stripR - stripL
                        val stripH = stripB - stripT
                        val sDc = ensureStripBuffer(compDc, stripW, stripH) ?: run {
                            backbufferOwnerHwnd = null
                            dirtyLeafHwnds.clear()
                            return false
                        }
                        if (!renderOpsIntoBackbuffer(
                                svHwnd = svHwnd,
                                svHandle = svHandle,
                                svHasCustomPaint = svHasCustomPaint,
                                compDc = compDc,
                                bbDc = sDc,
                                viewW = viewW,
                                viewH = viewH,
                                dirtyL = stripL,
                                dirtyT = stripT,
                                dirtyR = stripR,
                                dirtyB = stripB,
                                isDark = isDark,
                                dstOffX = -stripL,
                                dstOffY = -stripT
                            )
                        ) {
                            backbufferOwnerHwnd = null
                            dirtyLeafHwnds.clear()
                            return false
                        }
                        copyStripIntoRingBackbuffer(bbDc, sDc, viewH, nextRingY, stripL, stripT, stripW, stripH)
                        updatedRingY = nextRingY
                        val scrollUpdRc = scratchScrollUpdateRc ?: nativeHeap.alloc<RECT>().also { scratchScrollUpdateRc = it }
                        val scrolledOk = ScrollDC(compDc, 0, -dy, null, null, null, scrollUpdRc.ptr) != 0
                        if (scrolledOk) {
                            val ul = scrollUpdRc.left.coerceIn(0, viewW)
                            val ut = scrollUpdRc.top.coerceIn(0, viewH)
                            val ur = scrollUpdRc.right.coerceIn(ul, viewW)
                            val ub = scrollUpdRc.bottom.coerceIn(ut, viewH)
                            if (ur <= ul || ub <= ut || (ul >= stripL && ut >= stripT && ur <= stripR && ub <= stripB)) {
                                BitBlt(compDc, stripL, stripT, stripW, stripH, sDc, 0, 0, SRCCOPY) != 0
                            } else {
                                val bl = minOf(stripL, ul)
                                val bt = minOf(stripT, ut)
                                val br = maxOf(stripR, ur)
                                val bb = maxOf(stripB, ub)
                                blitRingRectToDc(compDc, bbDc, viewH, nextRingY, bl, bt, br - bl, bb - bt)
                            }
                        } else {
                            blitRingRectToDc(compDc, bbDc, viewH, nextRingY, 0, 0, viewW, viewH)
                        }
                    } else {
                        if (dx > 0) {
                            BitBlt(bbDc, 0, 0, viewW - dx, viewH, bbDc, dx, 0, SRCCOPY)
                        } else {
                            BitBlt(bbDc, -dx, 0, viewW + dx, viewH, bbDc, 0, 0, SRCCOPY)
                        }
                        if (!renderOpsIntoBackbuffer(
                                svHwnd = svHwnd,
                                svHandle = svHandle,
                                svHasCustomPaint = svHasCustomPaint,
                                compDc = compDc,
                                bbDc = bbDc,
                                viewW = viewW,
                                viewH = viewH,
                                dirtyL = stripL,
                                dirtyT = stripT,
                                dirtyR = stripR,
                                dirtyB = stripB,
                                isDark = isDark
                            )
                        ) {
                            backbufferOwnerHwnd = null
                            dirtyLeafHwnds.clear()
                            return false
                        }
                        val scrollUpdRc = scratchScrollUpdateRc ?: nativeHeap.alloc<RECT>().also { scratchScrollUpdateRc = it }
                        val scrolledOk = ScrollDC(compDc, -dx, 0, null, null, null, scrollUpdRc.ptr) != 0
                        if (scrolledOk) {
                            val ul = scrollUpdRc.left.coerceIn(0, viewW)
                            val ut = scrollUpdRc.top.coerceIn(0, viewH)
                            val ur = scrollUpdRc.right.coerceIn(ul, viewW)
                            val ub = scrollUpdRc.bottom.coerceIn(ut, viewH)
                            val bl = if (ur > ul) minOf(stripL, ul) else stripL
                            val bt = if (ub > ut) minOf(stripT, ut) else stripT
                            val br = if (ur > ul) maxOf(stripR, ur) else stripR
                            val bb = if (ub > ut) maxOf(stripB, ub) else stripB
                            if (br > bl && bb > bt) {
                                BitBlt(compDc, bl, bt, br - bl, bb - bt, bbDc, bl, bt, SRCCOPY) != 0
                            } else {
                                true
                            }
                        } else {
                            BitBlt(compDc, 0, 0, viewW, viewH, bbDc, 0, 0, SRCCOPY) != 0
                        }
                    }
                    if (shiftedOk && dirtyLeafHwnds.isNotEmpty()) {
                        if (!patchDirtyLeafHwndsIntoRing(
                                svHandle = svHandle,
                                compDc = compDc,
                                bbDc = bbDc,
                                viewW = viewW,
                                viewH = viewH,
                                ringY = updatedRingY,
                                curScrollX = curScrollX,
                                curScrollY = curScrollY,
                                isDark = isDark,
                                blitToCompDc = true
                            )
                        ) {
                            dirtyLeafHwnds.clear()
                            false
                        } else {
                            true
                        }
                    } else {
                        shiftedOk
                    }
                } finally {
                    ReleaseDC(svHwnd, compDc)
                }
                if (!rendered) {
                    InvalidateRect(svHwnd, null, 0)
                    scratchShownHandles.clear()
                    backbufferOwnerHwnd = null
                    return false
                }
                backbufferScrollX = curScrollX
                backbufferScrollY = curScrollY
                backbufferOwnerContentVer = ownerContentVer
                backbufferRingY = updatedRingY
                if (dirtyDirectChild || hasShown) {
                    RedrawWindow(svHwnd, null, null, RDW_VALIDATE_ALL_FLAGS)
                    validatedHwndsStale = true
                }
                ValidateRect(svHwnd, null)
                scratchShownHandles.clear()
                return true
            } finally {
                compositeDepth--
            }
        }

        // Normal full or partial viewport composite path
        if (isFullViewport && drainShownFn != null) {
            scratchShownHandles.clear()
            drainShownFn.invoke(scratchShownHandles)
            scratchShownHandles.clear()
        }
        drawOpCount = 0
        validatedHwnds.clear()
        totalVisibleDescendants = 0
        if (!collectSubtree(
                parent = svHandle,
                originX = 0,
                originY = 0,
                clipL = dl,
                clipT = dt,
                clipR = dr,
                clipB = db,
                dl = dl,
                dt = dt,
                dr = dr,
                db = db,
                isFullViewport = isFullViewport,
                scrollX = curScrollX,
                scrollY = curScrollY,
                isDirectChildOfScrollView = true,
                isDark = isDark,
                collectStripOnly = false,
                isLazyListHost = isLazyListHost,
                svHwnd = svHwnd
            ) || totalVisibleDescendants < 2
        ) {
            return false
        }

        compositeDepth++
        try {
            val compDc = GetDCEx(svHwnd, null, DCX_CACHE_FLAG or DCX_CLIPSIBLINGS_FLAG) ?: return false
            val rendered = try {
                backbufferOwnerHwnd = null
                backbufferRingY = 0
                val bbDc = ensureBackbuffer(compDc, viewW, viewH) ?: return false
                if (!renderOpsIntoBackbuffer(
                        svHwnd = svHwnd,
                        svHandle = svHandle,
                        svHasCustomPaint = svHasCustomPaint,
                        compDc = compDc,
                        bbDc = bbDc,
                        viewW = viewW,
                        viewH = viewH,
                        dirtyL = dl,
                        dirtyT = dt,
                        dirtyR = dr,
                        dirtyB = db,
                        isDark = isDark
                    )
                ) {
                    return false
                }
                BitBlt(compDc, dl, dt, dr - dl, db - dt, bbDc, dl, dt, SRCCOPY) != 0
            } finally {
                ReleaseDC(svHwnd, compDc)
            }
            if (!rendered) return false

            if (isFullViewport) {
                backbufferOwnerHwnd = svHwnd
                backbufferViewW = viewW
                backbufferViewH = viewH
                backbufferScrollX = curScrollX
                backbufferScrollY = curScrollY
                backbufferIsDark = isDark
                backbufferNonOverlayVer = curNonOverlayVer
                backbufferAncestorEpoch = curAncestorEpoch
                backbufferContentEpoch = curContentEpoch
                backbufferOwnerContentVer = ownerContentVer
                dirtyLeafHwnds.clear()
                validatedHwndsStale = false
                ValidateRect(svHwnd, null)
                RedrawWindow(svHwnd, null, null, RDW_VALIDATE_ALL_FLAGS)
            } else {
                ValidateRect(svHwnd, null)
                validateCollectedHwnds(checkIsWindow = false)
            }
            return true
        } finally {
            compositeDepth--
        }
    }
}
