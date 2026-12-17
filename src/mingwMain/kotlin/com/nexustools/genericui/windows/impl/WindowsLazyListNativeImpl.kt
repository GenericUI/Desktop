@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.lazy.DesktopLazyListNativeImpl
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.windows.Win32ControlMessageRouter
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32InteractiveSurfaceHwnd
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import platform.windows.GetClientRect
import platform.windows.GetScrollInfo
import platform.windows.GetSystemMetrics
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.RECT
import platform.windows.RedrawWindow
import platform.windows.SB_HORZ
import platform.windows.SB_LINEDOWN
import platform.windows.SB_LINEUP
import platform.windows.SB_PAGEDOWN
import platform.windows.SB_PAGEUP
import platform.windows.SB_THUMBPOSITION
import platform.windows.SB_THUMBTRACK
import platform.windows.SB_VERT
import platform.windows.SCROLLINFO
import platform.windows.SIF_PAGE
import platform.windows.SIF_POS
import platform.windows.SIF_RANGE
import platform.windows.SIF_TRACKPOS
import platform.windows.SM_CXVSCROLL
import platform.windows.SWP_NOACTIVATE
import platform.windows.SWP_NOMOVE
import platform.windows.SWP_NOSIZE
import platform.windows.SWP_NOZORDER
import platform.windows.SetScrollInfo
import platform.windows.SetWindowPos
import platform.windows.WM_HSCROLL
import platform.windows.WM_MOUSEWHEEL
import platform.windows.WM_VSCROLL
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPCHILDREN
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_VISIBLE
import platform.windows.WS_VSCROLL
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Retained Win32 virtualized `LazyList` / `LazyColumn` viewport (`"GenericUIScrollViewW"`),
 * mounting materialized recycled item child `HWND`s directly inside a native scrolling viewport.
 */
internal class WindowsLazyListNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("GenericUIScrollViewW")
) : DesktopLazyListNativeImpl<Win32HwndHandle>(widget) {

    private class RowLayoutCache(
        val width: Int,
        val subtreeVer: Long,
        val attrVer: Long,
        val measuredH: Int
    )

    private var isLayingOutChildrenBounds: Boolean = false
    private var isLayingOutItems: Boolean = false
    private var isRematerializing: Boolean = false
    private var pendingLayoutInScrollScope: Boolean = false
    private var isUpdatingScrollBar: Boolean = false
    private var lastDispatchedLayoutExtentPx: Float = -1f
    private var lastScrollMax: Int = -1
    private var lastScrollPage: Int = -1
    private var lastScrollPos: Int = -1
    private val cachedRowLayoutByHandle = HashMap<Long, RowLayoutCache>()
    private var layoutVisibleEpoch: Int = 0
    private var pendingVacatedInvalidate: Boolean = false
    private var pendingScrollBarFrameInvalidate: Boolean = false
    private var inWmSizeCallback: Boolean = false
    private var pendingScopeViewportW: Int = -1
    private var pendingScopeViewportH: Int = -1
    private var compositorEpoch: Long = 0L

    internal fun currentScrollX(): Int =
        if (orientationState == Orientation.HORIZONTAL) viewportEngine.scrollOffsetPx.roundToInt() else 0

    internal fun currentScrollY(): Int =
        if (orientationState == Orientation.VERTICAL) viewportEngine.scrollOffsetPx.roundToInt() else 0

    internal fun compositorContentVersion(): Long = compositorEpoch

    init {
        layoutController = Win32RetainedControlSupport.initContainer(
            container = this,
            handle = nativeWidget,
            win32ClassName = "GenericUIScrollViewW",
            dwStyle = WS_CHILD or WS_VISIBLE or WS_CLIPCHILDREN or WS_CLIPSIBLINGS or WS_VSCROLL
        )
        nativeWidget.onScrollCallback = { msg, wParam, _ ->
            handleScrollMessage(msg.toInt(), wParam)
        }
        nativeWidget.customMessageCallback = { _, msg, wParam, _ ->
            if (msg.toInt() == WM_MOUSEWHEEL) {
                val delta = ((wParam.toLong() ushr 16).toShort().toInt()) / 120f
                val viewExtent = resolveViewportExtent().coerceAtLeast(1f)
                val effectiveContentExtent = maxOf(viewportEngine.totalContentExtentPx, totalContentExtentPx)
                val maxScroll = max(0f, effectiveContentExtent - viewExtent)
                val nextOffset = (viewportEngine.scrollOffsetPx - delta * 72f).coerceIn(0f, maxScroll)
                val epochBefore = layoutVisibleEpoch
                dispatchHostViewportScroll(nextOffset, viewExtent)
                if (layoutVisibleEpoch == epochBefore) {
                    syncScrollBar(deferRedraw = true)
                    layoutVisibleItemHwnds()
                }
                0L
            } else {
                null
            }
        }
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = true)
    }

    private fun resolveViewportDims(widthOverride: Int? = null, heightOverride: Int? = null): Pair<Int, Int> {
        val fallbackW = widthOverride ?: nativeWidget.bounds.width.takeIf { it > 0 } ?: nativeWidget.lastAppliedW
        val fallbackH = heightOverride ?: nativeWidget.bounds.height.takeIf { it > 0 } ?: nativeWidget.lastAppliedH
        val hwnd = nativeWidget.hwnd
        if (hwnd != null && IsWindow(hwnd) != 0) {
            val rc = obtainScratchClientRect()
            if (GetClientRect(hwnd, rc.ptr) != 0) {
                val cw = rc.right - rc.left
                val ch = rc.bottom - rc.top
                if (cw > 0 && ch > 0 && (fallbackW <= 0 || fallbackH <= 0 ||
                        (abs(fallbackW - cw) <= 24 && abs(fallbackH - ch) <= 24))
                ) {
                    return cw to ch
                }
            }
        }
        val adjustedW = if (!inWmSizeCallback &&
            orientationState == Orientation.VERTICAL &&
            fallbackW > 0 &&
            (nativeWidget.dwStyle and Win32HwndHandle.WS_VSCROLL_STYLE.toLong()) != 0L
        ) {
            val vsw = obtainVScrollBarWidthPx()
            if (fallbackW > vsw) (fallbackW - vsw).coerceAtLeast(1) else fallbackW
        } else {
            fallbackW
        }
        return adjustedW to fallbackH
    }

    private fun hideOffscreenRowHwnd(itemHandle: Win32HwndHandle) {
        if ((itemHandle.dwStyle and WS_VISIBLE.toLong()) != 0L) {
            val rowHwnd = itemHandle.hwnd
            if (rowHwnd != null && IsWindow(rowHwnd) != 0) {
                SetWindowPos(
                    rowHwnd,
                    null,
                    0,
                    0,
                    0,
                    0,
                    (SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_NOOWNERZORDER_FLAG or
                        SWP_HIDEWINDOW_FLAG or SWP_NOREDRAW_FLAG or SWP_NOSENDCHANGING_FLAG).toUInt()
                )
            }
            Win32ControlMessageRouter.syncCachedVisibleBit(itemHandle, false)
            pendingVacatedInvalidate = true
        }
    }

    internal fun onWmSize(clientW: Int, clientH: Int) {
        inWmSizeCallback = true
        try {
            layoutChildrenInBounds(clientW.toFloat(), clientH.toFloat())
        } finally {
            inWmSizeCallback = false
        }
    }

    private fun resolveViewportExtent(): Float {
        val (w, h) = resolveViewportDims()
        return (if (orientationState == Orientation.HORIZONTAL) w.coerceAtLeast(1) else h.coerceAtLeast(1)).toFloat()
    }

    private fun handleScrollMessage(msgInt: Int, wParam: ULong) {
        val hwnd = nativeWidget.hwnd ?: return
        val bar = if (msgInt == WM_HSCROLL) SB_HORZ else SB_VERT
        val code = (wParam and 0xFFFFuL).toInt()
        val viewExtent = resolveViewportExtent().coerceAtLeast(1f)
        val effectiveContentExtent = maxOf(viewportEngine.totalContentExtentPx, totalContentExtentPx)
        val maxScroll = max(0f, effectiveContentExtent - viewExtent)
        var pos = viewportEngine.scrollOffsetPx

        when (code) {
            SB_LINEUP -> pos -= 32f
            SB_LINEDOWN -> pos += 32f
            SB_PAGEUP -> pos -= (viewExtent * 0.85f).coerceAtLeast(32f)
            SB_PAGEDOWN -> pos += (viewExtent * 0.85f).coerceAtLeast(32f)
            SB_THUMBTRACK, SB_THUMBPOSITION -> {
                pos = memScoped {
                    val si = alloc<SCROLLINFO>()
                    si.cbSize = sizeOf<SCROLLINFO>().toUInt()
                    si.fMask = SIF_TRACKPOS.toUInt()
                    GetScrollInfo(hwnd, bar, si.ptr)
                    si.nTrackPos.toFloat()
                }
            }
        }
        val clamped = pos.coerceIn(0f, maxScroll)
        val epochBefore = layoutVisibleEpoch
        dispatchHostViewportScroll(clamped, viewExtent)
        if (layoutVisibleEpoch == epochBefore) {
            syncScrollBar(deferRedraw = true)
            layoutVisibleItemHwnds()
        }
    }

    private fun syncScrollBar(deferRedraw: Boolean = false) {
        val hwnd = nativeWidget.hwnd ?: return
        if (isUpdatingScrollBar || IsWindow(hwnd) == 0) return
        val viewExtent = resolveViewportExtent().roundToInt().coerceAtLeast(1)
        val totalExtent = max(viewportEngine.totalContentExtentPx.roundToInt(), totalContentExtentPx.roundToInt())
        val nMax = max(totalExtent - 1, 0)
        val nPage = viewExtent
        val nPos = viewportEngine.scrollOffsetPx.roundToInt().coerceIn(0, max(0, totalExtent - viewExtent))
        val rangeChanged = nMax != lastScrollMax || nPage != lastScrollPage
        if (!rangeChanged && nPos == lastScrollPos) return
        val bar = if (orientationState == Orientation.HORIZONTAL) SB_HORZ else SB_VERT
        isUpdatingScrollBar = true
        lastScrollMax = nMax
        lastScrollPage = nPage
        lastScrollPos = nPos
        try {
            val si = scratchScrollInfo ?: nativeHeap.alloc<SCROLLINFO>().also { scratchScrollInfo = it }
            si.cbSize = sizeOf<SCROLLINFO>().toUInt()
            if (rangeChanged) {
                si.fMask = (SIF_RANGE or SIF_PAGE or SIF_POS or SIF_DISABLENOSCROLL_MASK).toUInt()
                si.nMin = 0
                si.nMax = nMax
                si.nPage = nPage.toUInt()
            } else {
                si.fMask = SIF_POS.toUInt()
            }
            si.nPos = nPos
            SetScrollInfo(hwnd, bar, si.ptr, if (deferRedraw) 0 else 1)
            if (deferRedraw) {
                pendingScrollBarFrameInvalidate = true
            }
        } finally {
            isUpdatingScrollBar = false
        }
    }

    private fun layoutVisibleItemHwnds(widthOverride: Int? = null, heightOverride: Int? = null) {
        if (isLayingOutItems) return
        val hwnd = nativeWidget.hwnd ?: return
        val (w, h) = resolveViewportDims(widthOverride, heightOverride)
        if (w <= 0 || h <= 0) return

        isLayingOutItems = true
        layoutVisibleEpoch++
        try {
            val ext = viewportEngine.estimatedItemExtentPx.roundToInt().coerceAtLeast(24)
            val scrollPx = viewportEngine.scrollOffsetPx.roundToInt()
            val snapshot = materializedItemsSnapshot()
            if (snapshot.isNotEmpty()) {
                val ordered = snapshot.entries.sortedBy { it.key }
                var cursor = ordered.first().key * ext
                var prevIdx = ordered.first().key
                val visibleChildren = ArrayList<DesktopBaseNativeImpl<*>>(ordered.size)
                var anyRowBoundsChanged = false
                Win32ControlMessageRouter.batchingHostLayoutDepth++
                try {
                    for ((idx, item) in ordered) {
                        val base = item as? DesktopBaseNativeImpl<*> ?: continue
                        val itemHandle = base.nativeWidget as? Win32HwndHandle ?: continue
                        if (idx > prevIdx + 1) {
                            cursor += (idx - prevIdx - 1) * ext
                        }
                        prevIdx = idx
                        val rect = if (orientationState == Orientation.HORIZONTAL) {
                            if (itemHandle.parentHwnd != hwnd) {
                                Win32ControlMessageRouter.attachChildHwnd(itemHandle, hwnd, deferShowForLayout = true)
                            }
                            val pref = base.measureIntrinsicSize(null, h.toFloat())
                            val cw = pref.width.coerceAtLeast(ext)
                            val r = Rect(cursor - scrollPx, 0, cw, h)
                            cursor += cw
                            base.setBounds(r)
                            if (base is DesktopBaseContainerNativeImpl<*>) {
                                base.layoutChildrenInBounds(r.width.toFloat(), r.height.toFloat())
                            }
                            r
                        } else {
                            val rowTop = cursor - scrollPx
                            val cached = cachedRowLayoutByHandle[itemHandle.nativePointer]
                            if (rowTop >= h) {
                                val ch = cached?.measuredH ?: ext
                                base.setBounds(Rect(0, rowTop, w, ch))
                                cursor += ch
                                hideOffscreenRowHwnd(itemHandle)
                                continue
                            }
                            if (cached != null && rowTop + cached.measuredH <= 0) {
                                val ch = cached.measuredH
                                base.setBounds(Rect(0, rowTop, w, ch))
                                cursor += ch
                                hideOffscreenRowHwnd(itemHandle)
                                continue
                            }
                            val canReuse = cached != null &&
                                cached.width == w &&
                                cached.subtreeVer == itemHandle.subtreeMutationVersion &&
                                cached.attrVer == itemHandle.subtreeAttrMutationVersion &&
                                itemHandle.bounds.width == w &&
                                itemHandle.bounds.height == cached.measuredH
                            val ch = if (canReuse) {
                                val cachedH = cached!!.measuredH
                                base.setBounds(Rect(0, rowTop, w, cachedH))
                                cachedH
                            } else {
                                val measuredH = if (base is DesktopBaseContainerNativeImpl<*>) {
                                    base.measureHeightAndLayoutForWidth(w, ext)
                                } else {
                                    base.measureIntrinsicSize(w.toFloat(), null).height.coerceAtLeast(ext)
                                }
                                base.setBounds(Rect(0, rowTop, w, measuredH))
                                cachedRowLayoutByHandle[itemHandle.nativePointer] = RowLayoutCache(
                                    width = w,
                                    subtreeVer = itemHandle.subtreeMutationVersion,
                                    attrVer = itemHandle.subtreeAttrMutationVersion,
                                    measuredH = measuredH
                                )
                                measuredH
                            }
                            cursor += ch
                            if (rowTop + ch <= 0) {
                                hideOffscreenRowHwnd(itemHandle)
                                continue
                            }
                            if (itemHandle.parentHwnd != hwnd) {
                                Win32ControlMessageRouter.attachChildHwnd(itemHandle, hwnd, deferShowForLayout = true)
                            }
                            Rect(0, rowTop, w, ch)
                        }
                        if (itemHandle.lastAppliedX != rect.x ||
                            itemHandle.lastAppliedY != rect.y ||
                            itemHandle.lastAppliedW != rect.width ||
                            itemHandle.lastAppliedH != rect.height ||
                            (itemHandle.dwStyle and WS_VISIBLE.toLong()) == 0L
                        ) {
                            anyRowBoundsChanged = true
                        }
                        visibleChildren.add(base)
                    }
                } finally {
                    Win32ControlMessageRouter.batchingHostLayoutDepth--
                }
                val hadVacated = pendingVacatedInvalidate
                pendingVacatedInvalidate = false
                if (anyRowBoundsChanged || hadVacated) {
                    compositorEpoch++
                }
                val needsFrameInvalidate = pendingScrollBarFrameInvalidate
                pendingScrollBarFrameInvalidate = false
                if (visibleChildren.isNotEmpty()) {
                    Win32ControlMessageRouter.layoutChildrenBatch(
                        hwnd,
                        visibleChildren,
                        recursive = true,
                        useNoRedrawWithManualInvalidate = true,
                        skipZOrderSync = true,
                        includeFrameInvalidate = needsFrameInvalidate
                    )
                    if (hadVacated && !anyRowBoundsChanged && !needsFrameInvalidate) {
                        InvalidateRect(hwnd, null, 0)
                    }
                } else if (hadVacated || needsFrameInvalidate) {
                    if (needsFrameInvalidate) {
                        RedrawWindow(hwnd, null, null, (RDW_FRAME_FLAG or RDW_INVALIDATE_FLAG).toUInt())
                    } else {
                        InvalidateRect(hwnd, null, 0)
                    }
                }
            } else {
                val logical = getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
                if (logical.isNotEmpty()) {
                    var offset = leadingSpacerPx.roundToInt() - scrollPx
                    val visibleChildren = ArrayList<DesktopBaseNativeImpl<*>>(logical.size)
                    var anyRowBoundsChanged = false
                    Win32ControlMessageRouter.batchingHostLayoutDepth++
                    try {
                        for (base in logical) {
                            val itemHandle = base.nativeWidget as? Win32HwndHandle ?: continue
                            val rect = if (orientationState == Orientation.HORIZONTAL) {
                                if (itemHandle.parentHwnd != hwnd) {
                                    Win32ControlMessageRouter.attachChildHwnd(itemHandle, hwnd, deferShowForLayout = true)
                                }
                                val pref = base.measureIntrinsicSize(null, h.toFloat())
                                val cw = pref.width.coerceAtLeast(ext)
                                val r = Rect(offset, 0, cw, h)
                                offset += cw
                                base.setBounds(r)
                                if (base is DesktopBaseContainerNativeImpl<*>) {
                                    base.layoutChildrenInBounds(r.width.toFloat(), r.height.toFloat())
                                }
                                r
                            } else {
                                val rowTop = offset
                                val cached = cachedRowLayoutByHandle[itemHandle.nativePointer]
                                if (rowTop >= h) {
                                    val ch = cached?.measuredH ?: ext
                                    base.setBounds(Rect(0, rowTop, w, ch))
                                    offset += ch
                                    hideOffscreenRowHwnd(itemHandle)
                                    continue
                                }
                                if (cached != null && rowTop + cached.measuredH <= 0) {
                                    val ch = cached.measuredH
                                    base.setBounds(Rect(0, rowTop, w, ch))
                                    offset += ch
                                    hideOffscreenRowHwnd(itemHandle)
                                    continue
                                }
                                val canReuse = cached != null &&
                                    cached.width == w &&
                                    cached.subtreeVer == itemHandle.subtreeMutationVersion &&
                                    cached.attrVer == itemHandle.subtreeAttrMutationVersion &&
                                    itemHandle.bounds.width == w &&
                                    itemHandle.bounds.height == cached.measuredH
                                val ch = if (canReuse) {
                                    val cachedH = cached!!.measuredH
                                    base.setBounds(Rect(0, rowTop, w, cachedH))
                                    cachedH
                                } else {
                                    val measuredH = if (base is DesktopBaseContainerNativeImpl<*>) {
                                        base.measureHeightAndLayoutForWidth(w, ext)
                                    } else {
                                        base.measureIntrinsicSize(w.toFloat(), null).height.coerceAtLeast(ext)
                                    }
                                    base.setBounds(Rect(0, rowTop, w, measuredH))
                                    cachedRowLayoutByHandle[itemHandle.nativePointer] = RowLayoutCache(
                                        width = w,
                                        subtreeVer = itemHandle.subtreeMutationVersion,
                                        attrVer = itemHandle.subtreeAttrMutationVersion,
                                        measuredH = measuredH
                                    )
                                    measuredH
                                }
                                offset += ch
                                if (rowTop + ch <= 0) {
                                    hideOffscreenRowHwnd(itemHandle)
                                    continue
                                }
                                if (itemHandle.parentHwnd != hwnd) {
                                    Win32ControlMessageRouter.attachChildHwnd(itemHandle, hwnd, deferShowForLayout = true)
                                }
                                Rect(0, rowTop, w, ch)
                            }
                            if (itemHandle.lastAppliedX != rect.x ||
                                itemHandle.lastAppliedY != rect.y ||
                                itemHandle.lastAppliedW != rect.width ||
                                itemHandle.lastAppliedH != rect.height ||
                                (itemHandle.dwStyle and WS_VISIBLE.toLong()) == 0L
                            ) {
                                anyRowBoundsChanged = true
                            }
                            visibleChildren.add(base)
                        }
                    } finally {
                        Win32ControlMessageRouter.batchingHostLayoutDepth--
                    }
                    val hadVacated = pendingVacatedInvalidate
                    pendingVacatedInvalidate = false
                    if (anyRowBoundsChanged || hadVacated) {
                        compositorEpoch++
                    }
                    val needsFrameInvalidate = pendingScrollBarFrameInvalidate
                    pendingScrollBarFrameInvalidate = false
                    if (visibleChildren.isNotEmpty()) {
                        Win32ControlMessageRouter.layoutChildrenBatch(
                            hwnd,
                            visibleChildren,
                            recursive = true,
                            useNoRedrawWithManualInvalidate = true,
                            skipZOrderSync = true,
                            includeFrameInvalidate = needsFrameInvalidate
                        )
                        if (hadVacated && !anyRowBoundsChanged && !needsFrameInvalidate) {
                            InvalidateRect(hwnd, null, 0)
                        }
                    } else if (hadVacated || needsFrameInvalidate) {
                        if (needsFrameInvalidate) {
                            RedrawWindow(hwnd, null, null, (RDW_FRAME_FLAG or RDW_INVALIDATE_FLAG).toUInt())
                        } else {
                            InvalidateRect(hwnd, null, 0)
                        }
                    }
                } else if (pendingVacatedInvalidate || pendingScrollBarFrameInvalidate) {
                    val needsFrameInvalidate = pendingScrollBarFrameInvalidate
                    pendingVacatedInvalidate = false
                    pendingScrollBarFrameInvalidate = false
                    if (needsFrameInvalidate) {
                        RedrawWindow(hwnd, null, null, (RDW_FRAME_FLAG or RDW_INVALIDATE_FLAG).toUInt())
                    } else {
                        InvalidateRect(hwnd, null, 0)
                    }
                }
            }
        } finally {
            isLayingOutItems = false
        }
    }

    private fun shouldSuppressLayoutSync(): Boolean =
        isLayingOutChildrenBounds ||
            isLayingOutItems ||
            isRematerializing ||
            DesktopNativeWidget.activeViewportScrollScopeCount.value > 0

    private fun dispatchLayoutViewportExtentIfNeeded(ext: Float) {
        if (abs(ext - lastDispatchedLayoutExtentPx) > 0.5f ||
            (viewportEngine.itemCount > 0 && materializedItemsSnapshot().isEmpty() && getLogicalChildren().isEmpty())
        ) {
            lastDispatchedLayoutExtentPx = ext
            dispatchLayoutViewportExtent(ext)
        }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val w = (maxWidth?.roundToInt() ?: 320).coerceAtLeast(1)
        val h = (maxHeight?.roundToInt() ?: 240).coerceAtLeast(1)
        return Size(w, h)
    }

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        if (isLayingOutChildrenBounds || isUpdatingScrollBar) return
        if (width <= 0f || height <= 0f) return
        val targetW = width.roundToInt()
        val targetH = height.roundToInt()
        if (!inWmSizeCallback &&
            Win32ControlMessageRouter.batchingHostLayoutDepth > 0 &&
            nativeWidget.hwnd != null &&
            IsWindow(nativeWidget.hwnd) != 0 &&
            !Win32ControlMessageRouter.isViewportCulled(nativeWidget) &&
            (nativeWidget.lastAppliedW != targetW || nativeWidget.lastAppliedH != targetH)
        ) {
            return
        }
        isLayingOutChildrenBounds = true
        try {
            val (vw, vh) = resolveViewportDims(targetW, targetH)
            val ext = (if (orientationState == Orientation.HORIZONTAL) vw else vh).coerceAtLeast(1).toFloat()
            val epochBefore = layoutVisibleEpoch
            pendingScopeViewportW = vw
            pendingScopeViewportH = vh
            try {
                dispatchLayoutViewportExtentIfNeeded(ext)
            } finally {
                pendingScopeViewportW = -1
                pendingScopeViewportH = -1
            }
            if (layoutVisibleEpoch == epochBefore) {
                syncScrollBar(deferRedraw = Win32ControlMessageRouter.batchingHostLayoutDepth > 0)
                layoutVisibleItemHwnds(vw, vh)
            }
        } finally {
            isLayingOutChildrenBounds = false
        }
    }

    override fun updateViewportMetrics(
        scrollOffsetPx: Float,
        viewportExtentPx: Float,
        firstActiveIndex: Int,
        lastActiveIndex: Int,
        leadingSpacerPx: Float,
        trailingSpacerPx: Float,
        totalContentExtentPx: Float
    ) {
        super.updateViewportMetrics(
            scrollOffsetPx,
            viewportExtentPx,
            firstActiveIndex,
            lastActiveIndex,
            leadingSpacerPx,
            trailingSpacerPx,
            totalContentExtentPx
        )
        if (viewportScrollScopeDepth > 0) {
            pendingLayoutInScrollScope = true
            return
        }
        syncScrollBar()
        beginViewportScrollScope()
        try {
            layoutVisibleItemHwnds()
        } finally {
            endViewportScrollScope()
        }
    }

    override fun rematerializeVisibleWindow() {
        isRematerializing = true
        val deferredByOuterScope = viewportScrollScopeDepth > 0
        beginViewportScrollScope()
        try {
            super.rematerializeVisibleWindow()
            val hostHwnd = nativeWidget.hwnd
            if (hostHwnd != null) {
                for (item in materializedItemsSnapshot().values) {
                    val base = item as? DesktopBaseNativeImpl<*> ?: continue
                    val h = base.nativeWidget as? Win32HwndHandle ?: continue
                    if (h.parentHwnd != hostHwnd) {
                        Win32ControlMessageRouter.attachChildHwnd(h, hostHwnd, deferShowForLayout = true)
                    }
                }
            }
            if (deferredByOuterScope) {
                pendingLayoutInScrollScope = true
            } else {
                syncScrollBar()
                layoutVisibleItemHwnds()
            }
        } finally {
            endViewportScrollScope()
            isRematerializing = false
        }
    }

    override fun endViewportScrollScope() {
        if (viewportScrollScopeDepth == 1 && pendingLayoutInScrollScope) {
            pendingLayoutInScrollScope = false
            val wOverride = pendingScopeViewportW.takeIf { it > 0 }
            val hOverride = pendingScopeViewportH.takeIf { it > 0 }
            syncScrollBar(deferRedraw = true)
            layoutVisibleItemHwnds(wOverride, hOverride)
        }
        super.endViewportScrollScope()
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        compositorEpoch++
        if (shouldSuppressLayoutSync()) {
            val parentHwnd = nativeWidget.hwnd
            val base = childImpl as? DesktopBaseNativeImpl<*>
            val childHandle = base?.nativeWidget as? Win32HwndHandle
            if (parentHwnd != null && childHandle != null) {
                Win32InteractiveSurfaceHwnd.ensureSurfaceChildHwnd(childHandle, base)
                Win32ControlMessageRouter.attachChildHwnd(childHandle, parentHwnd, deferShowForLayout = true)
            }
        } else {
            Win32RetainedControlSupport.onContainerChildAdded(this, nativeWidget, childImpl)
        }
        if (shouldSuppressLayoutSync()) return
        val (w, h) = resolveViewportDims()
        if (w > 0 && h > 0) {
            syncScrollBar()
            layoutVisibleItemHwnds(w, h)
        }
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        compositorEpoch++
        val childHandle = childImpl.nativeWidget as? Win32HwndHandle
        val inScrollScope = shouldSuppressLayoutSync()
        if (childHandle != null) {
            Win32ControlMessageRouter.detachChildHwnd(
                child = childHandle,
                parkToHiddenHost = !inScrollScope,
                suppressRedraw = inScrollScope
            )
            if (inScrollScope) {
                pendingVacatedInvalidate = true
            }
        }
        if (inScrollScope) return
        val (w, h) = resolveViewportDims()
        if (w > 0 && h > 0) {
            syncScrollBar()
            layoutVisibleItemHwnds(w, h)
        }
        if (!shouldSuppressLayoutSync()) {
            Win32NativeWindowHost.requestCoalescedNonOverlayLayoutSync()
        }
    }

    override fun onChildrenClearedNative(clearedChildren: List<NativeImpl<*>>) {
        compositorEpoch++
        cachedRowLayoutByHandle.clear()
        if (shouldSuppressLayoutSync()) {
            for (child in clearedChildren) {
                val childHandle = child.nativeWidget as? Win32HwndHandle ?: continue
                Win32ControlMessageRouter.detachChildHwnd(childHandle)
            }
            nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
        } else {
            Win32RetainedControlSupport.onContainerChildrenCleared(nativeWidget, clearedChildren)
        }
        syncScrollBar()
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        if (Win32ControlMessageRouter.batchingHostLayoutDepth > 0) return
        Win32ControlMessageRouter.applyBounds(nativeWidget, rect)
        if (rect.width > 0 && rect.height > 0) {
            val (vw, vh) = resolveViewportDims(rect.width, rect.height)
            val ext = (if (orientationState == Orientation.HORIZONTAL) vw else vh).coerceAtLeast(1).toFloat()
            dispatchLayoutViewportExtentIfNeeded(ext)
            syncScrollBar()
            layoutVisibleItemHwnds(vw, vh)
        }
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
        compositorEpoch++
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = true)
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun dispose() {
        cachedRowLayoutByHandle.clear()
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }

    private companion object {
        private const val SIF_DISABLENOSCROLL_MASK: Int = 0x0008
        private const val RDW_INVALIDATE_FLAG: Int = 0x0001
        private const val RDW_FRAME_FLAG: Int = 0x0400
        private const val SWP_NOREDRAW_FLAG: Int = 0x0008
        private const val SWP_HIDEWINDOW_FLAG: Int = 0x0080
        private const val SWP_NOOWNERZORDER_FLAG: Int = 0x0200
        private const val SWP_NOSENDCHANGING_FLAG: Int = 0x0400
        private var cachedVScrollBarWidthPx: Int = -1
        private var scratchClientRect: RECT? = null
        private var scratchScrollInfo: SCROLLINFO? = null

        private fun obtainVScrollBarWidthPx(): Int {
            if (cachedVScrollBarWidthPx <= 0) {
                cachedVScrollBarWidthPx = GetSystemMetrics(SM_CXVSCROLL).coerceAtLeast(17)
            }
            return cachedVScrollBarWidthPx
        }

        private fun obtainScratchClientRect(): RECT =
            scratchClientRect ?: nativeHeap.alloc<RECT>().also { scratchClientRect = it }
    }
}
