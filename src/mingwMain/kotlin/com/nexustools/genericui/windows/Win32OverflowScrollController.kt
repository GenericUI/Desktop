@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.windows.impl.WindowsContainerNativeImpl
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import platform.windows.GetClientRect
import platform.windows.GetDC
import platform.windows.GetDeviceCaps
import platform.windows.GetModuleHandleW
import platform.windows.GetProcAddress
import platform.windows.HWND
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.LOGPIXELSX
import platform.windows.MK_SHIFT
import platform.windows.RECT
import platform.windows.ReleaseDC
import platform.windows.SB_BOTTOM
import platform.windows.SB_HORZ
import platform.windows.SB_LINEDOWN
import platform.windows.SB_LINEUP
import platform.windows.SB_PAGEDOWN
import platform.windows.SB_PAGEUP
import platform.windows.SB_THUMBPOSITION
import platform.windows.SB_THUMBTRACK
import platform.windows.SB_TOP
import platform.windows.SB_VERT
import platform.windows.SCROLLINFO
import platform.windows.SIF_PAGE
import platform.windows.SIF_POS
import platform.windows.SIF_RANGE
import platform.windows.ShowScrollBar
import platform.windows.SetScrollInfo
import platform.windows.WM_HSCROLL
import platform.windows.WM_MOUSEWHEEL
import platform.windows.WM_VSCROLL
import platform.windows.WS_HSCROLL
import platform.windows.WS_VSCROLL
import platform.windows.WPARAM
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Composable HTML-like overflow & dynamic native scrollbar controller (`WS_VSCROLL`/`WS_HSCROLL`,
 * `ShowScrollBar`, `SetScrollInfo`, `WM_VSCROLL`/`WM_HSCROLL`, `WM_MOUSEWHEEL`/`WM_MOUSEHWHEEL`
 * with parent scroll chaining, and `GetDpiForWindow / 96f` density scale lookup) attached to
 * retained Win32 containers ([WindowsContainerNativeImpl]).
 */
class Win32OverflowScrollController(
    private val owner: DesktopBaseContainerNativeImpl<Win32HwndHandle>
) {
    private var overflowX: OverflowBehavior = OverflowBehavior.HIDDEN
    private var overflowY: OverflowBehavior = OverflowBehavior.HIDDEN
    private var viewportW: Int = 0
    private var viewportH: Int = 0
    private var contentW: Int = 0
    private var contentH: Int = 0
    private var scrollX: Int = 0
    private var scrollY: Int = 0

    private var shownVert: Boolean = false
    private var shownHorz: Boolean = false
    private var isUpdatingBars: Boolean = false

    private var lastVertMax: Int = -1
    private var lastVertPage: Int = -1
    private var lastVertPos: Int = -1
    private var lastVertDisabled: Boolean = false
    private var lastHorzMax: Int = -1
    private var lastHorzPage: Int = -1
    private var lastHorzPos: Int = -1
    private var lastHorzDisabled: Boolean = false

    fun currentOverflowX(): OverflowBehavior = overflowX

    fun currentOverflowY(): OverflowBehavior = overflowY

    fun clipsOverflowX(): Boolean = overflowX != OverflowBehavior.VISIBLE

    fun clipsOverflowY(): Boolean = overflowY != OverflowBehavior.VISIBLE

    fun clipsOverflow(): Boolean = clipsOverflowX() || clipsOverflowY()

    fun currentScrollX(): Int = scrollX

    fun currentScrollY(): Int = scrollY

    fun syncOverflowPolicy(nextX: OverflowBehavior, nextY: OverflowBehavior) {
        overflowX = nextX
        overflowY = nextY
        var changedScroll = false
        if (nextX == OverflowBehavior.CLIP || nextX == OverflowBehavior.VISIBLE) {
            if (scrollX != 0) {
                scrollX = 0
                changedScroll = true
            }
        }
        if (nextY == OverflowBehavior.CLIP || nextY == OverflowBehavior.VISIBLE) {
            if (scrollY != 0) {
                scrollY = 0
                changedScroll = true
            }
        }
        val hwnd = owner.nativeWidget.hwnd
        val view = resolveViewportSize(hwnd)
        syncScrollBars(hwnd, view.width, view.height)
        if (changedScroll) {
            owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
            relayoutChildrenOffset(hwnd)
        }
    }

    fun updateOverflowMetrics(viewW: Int, viewH: Int, nextContentW: Int, nextContentH: Int) {
        if (!showsScrollbarPolicy(overflowX) &&
            !showsScrollbarPolicy(overflowY) &&
            !shownVert &&
            !shownHorz &&
            scrollX == 0 &&
            scrollY == 0 &&
            (owner.nativeWidget.dwStyle and (WS_VSCROLL.toLong() or WS_HSCROLL.toLong())) == 0L
        ) {
            viewportW = viewW.coerceAtLeast(0)
            viewportH = viewH.coerceAtLeast(0)
            contentW = max(viewportW, nextContentW.coerceAtLeast(0))
            contentH = max(viewportH, nextContentH.coerceAtLeast(0))
            return
        }
        val hwnd = owner.nativeWidget.hwnd
        val client = if (Win32ControlMessageRouter.batchingHostLayoutDepth > 0 && viewW > 0 && viewH > 0) {
            Size(viewW, viewH)
        } else {
            resolveViewportSize(hwnd, fallbackW = viewW, fallbackH = viewH)
        }
        viewportW = client.width
        viewportH = client.height
        contentW = max(viewportW, nextContentW.coerceAtLeast(0))
        contentH = max(viewportH, nextContentH.coerceAtLeast(0))

        val maxX = maxScrollX()
        val maxY = maxScrollY()
        val nextX = if (canStoreScrollOffset(overflowX)) scrollX.coerceIn(0, maxX) else 0
        val nextY = if (canStoreScrollOffset(overflowY)) scrollY.coerceIn(0, maxY) else 0
        val scrollChanged = nextX != scrollX || nextY != scrollY
        scrollX = nextX
        scrollY = nextY
        syncScrollBars(hwnd, viewportW, viewportH)
        if (scrollChanged) {
            owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
            relayoutChildrenOffset(hwnd)
        }
    }

    fun setScrollPosition(x: Int, y: Int): Boolean {
        val hwnd = owner.nativeWidget.hwnd
        val view = resolveViewportSize(hwnd)
        viewportW = view.width
        viewportH = view.height
        val targetX = if (overflowX == OverflowBehavior.CLIP || overflowX == OverflowBehavior.VISIBLE) {
            0
        } else {
            x.coerceIn(0, maxScrollX())
        }
        val targetY = if (overflowY == OverflowBehavior.CLIP || overflowY == OverflowBehavior.VISIBLE) {
            0
        } else {
            y.coerceIn(0, maxScrollY())
        }
        val changed = targetX != scrollX || targetY != scrollY
        scrollX = targetX
        scrollY = targetY
        syncScrollBars(hwnd, viewportW, viewportH)
        if (changed) {
            owner.setStoredScrollPosition(scrollX, scrollY, fireListener = true)
            relayoutChildrenOffset(hwnd)
        }
        return true
    }

    fun handleScrollMessage(msgInt: Int, wParam: WPARAM) {
        val hwnd = owner.nativeWidget.hwnd ?: return
        if (IsWindow(hwnd) == 0) return
        val isHorz = msgInt == WM_HSCROLL
        val axisPolicy = if (isHorz) overflowX else overflowY
        if (!showsScrollbarPolicy(axisPolicy)) return

        val view = resolveViewportSize(hwnd)
        viewportW = view.width
        viewportH = view.height
        val bar = if (isHorz) SB_HORZ else SB_VERT
        val code = (wParam and 0xFFFFuL).toInt()
        val viewExtent = if (isHorz) viewportW else viewportH
        val maxScroll = if (isHorz) maxScrollX() else maxScrollY()
        val lineStep = (32f * resolveDensityScale(hwnd)).roundToInt().coerceAtLeast(16)
        var pos = if (isHorz) scrollX else scrollY

        when (code) {
            SB_LINEUP -> pos -= lineStep
            SB_LINEDOWN -> pos += lineStep
            SB_PAGEUP -> pos -= (viewExtent * 0.85f).roundToInt().coerceAtLeast(lineStep)
            SB_PAGEDOWN -> pos += (viewExtent * 0.85f).roundToInt().coerceAtLeast(lineStep)
            SB_TOP -> pos = 0
            SB_BOTTOM -> pos = maxScroll
            SB_THUMBTRACK, SB_THUMBPOSITION -> {
                val si = scratchScrollInfo ?: nativeHeap.alloc<SCROLLINFO>().also { scratchScrollInfo = it }
                si.cbSize = sizeOf<SCROLLINFO>().toUInt()
                si.fMask = SIF_TRACKPOS_FLAG.toUInt()
                platform.windows.GetScrollInfo(hwnd, bar, si.ptr)
                pos = si.nTrackPos
            }
        }
        pos = pos.coerceIn(0, maxScroll)
        if (isHorz) {
            setScrollPosition(pos, scrollY)
        } else {
            setScrollPosition(scrollX, pos)
        }
    }

    /**
     * Handles `WM_MOUSEWHEEL` / `WM_MOUSEHWHEEL`. Returns `true` if this container actually
     * scrolled (consuming the event), or `false` to allow wheel chaining to ancestor containers.
     */
    fun handleWheelMessage(hwnd: HWND, msgInt: Int, wParam: WPARAM): Boolean {
        val view = resolveViewportSize(hwnd)
        viewportW = view.width
        viewportH = view.height
        val deltaUnits = ((wParam.toLong() ushr 16).toShort().toInt()) / 120f
        if (deltaUnits == 0f) return false
        val keys = (wParam.toLong() and 0xFFFFL).toInt()
        val stepPx = (deltaUnits * 48f * resolveDensityScale(hwnd)).roundToInt()
        if (stepPx == 0) return false

        val isHorzWheel = msgInt == WM_MOUSEHWHEEL_MSG || ((keys and MK_SHIFT) != 0)
        if (isHorzWheel) {
            if (!allowsUserWheelScroll(overflowX)) return false
            val maxX = maxScrollX()
            if (maxX <= 0) return false
            val signedDelta = if (msgInt == WM_MOUSEHWHEEL_MSG) stepPx else -stepPx
            val nextX = (scrollX + signedDelta).coerceIn(0, maxX)
            if (nextX == scrollX) return false
            setScrollPosition(nextX, scrollY)
            return true
        } else {
            if (!allowsUserWheelScroll(overflowY)) return false
            val maxY = maxScrollY()
            if (maxY <= 0) return false
            val nextY = (scrollY - stepPx).coerceIn(0, maxY)
            if (nextY == scrollY) return false
            setScrollPosition(scrollX, nextY)
            return true
        }
    }

    private fun syncScrollBars(hwnd: HWND?, viewW: Int, viewH: Int) {
        if (hwnd == null || IsWindow(hwnd) == 0 || isUpdatingBars) return
        val needV = shouldShowScrollbar(overflowY, contentH, viewH)
        val needH = shouldShowScrollbar(overflowX, contentW, viewW)

        isUpdatingBars = true
        try {
            if (needV != shownVert ||
                ((owner.nativeWidget.dwStyle and WS_VSCROLL.toLong()) != 0L) != needV
            ) {
                shownVert = needV
                ShowScrollBar(hwnd, SB_VERT, if (needV) 1 else 0)
                if (needV) {
                    owner.nativeWidget.dwStyle = owner.nativeWidget.dwStyle or WS_VSCROLL.toLong()
                } else {
                    owner.nativeWidget.dwStyle = owner.nativeWidget.dwStyle and WS_VSCROLL.toLong().inv()
                    lastVertMax = -1
                }
            }
            if (needH != shownHorz ||
                ((owner.nativeWidget.dwStyle and WS_HSCROLL.toLong()) != 0L) != needH
            ) {
                shownHorz = needH
                ShowScrollBar(hwnd, SB_HORZ, if (needH) 1 else 0)
                if (needH) {
                    owner.nativeWidget.dwStyle = owner.nativeWidget.dwStyle or WS_HSCROLL.toLong()
                } else {
                    owner.nativeWidget.dwStyle = owner.nativeWidget.dwStyle and WS_HSCROLL.toLong().inv()
                    lastHorzMax = -1
                }
            }

            val si = scratchScrollInfo ?: nativeHeap.alloc<SCROLLINFO>().also { scratchScrollInfo = it }
            val fRedraw = if (Win32ControlMessageRouter.batchingHostLayoutDepth > 0) 0 else 1
            if (needV) {
                val vMax = max(contentH - 1, 0)
                val vPage = viewH.coerceAtLeast(1)
                val vPos = scrollY.coerceIn(0, max(0, contentH - viewH))
                val vDisabled = overflowY == OverflowBehavior.SCROLL && contentH <= viewH
                if (vMax != lastVertMax || vPage != lastVertPage || vPos != lastVertPos || vDisabled != lastVertDisabled) {
                    lastVertMax = vMax
                    lastVertPage = vPage
                    lastVertPos = vPos
                    lastVertDisabled = vDisabled
                    si.cbSize = sizeOf<SCROLLINFO>().toUInt()
                    si.fMask = (SIF_RANGE or SIF_PAGE or SIF_POS or if (vDisabled) SIF_DISABLENOSCROLL_FLAG else 0).toUInt()
                    si.nMin = 0
                    si.nMax = vMax
                    si.nPage = vPage.toUInt()
                    si.nPos = vPos
                    SetScrollInfo(hwnd, SB_VERT, si.ptr, fRedraw)
                }
            }
            if (needH) {
                val hMax = max(contentW - 1, 0)
                val hPage = viewW.coerceAtLeast(1)
                val hPos = scrollX.coerceIn(0, max(0, contentW - viewW))
                val hDisabled = overflowX == OverflowBehavior.SCROLL && contentW <= viewW
                if (hMax != lastHorzMax || hPage != lastHorzPage || hPos != lastHorzPos || hDisabled != lastHorzDisabled) {
                    lastHorzMax = hMax
                    lastHorzPage = hPage
                    lastHorzPos = hPos
                    lastHorzDisabled = hDisabled
                    si.cbSize = sizeOf<SCROLLINFO>().toUInt()
                    si.fMask = (SIF_RANGE or SIF_PAGE or SIF_POS or if (hDisabled) SIF_DISABLENOSCROLL_FLAG else 0).toUInt()
                    si.nMin = 0
                    si.nMax = hMax
                    si.nPage = hPage.toUInt()
                    si.nPos = hPos
                    SetScrollInfo(hwnd, SB_HORZ, si.ptr, fRedraw)
                }
            }
        } finally {
            isUpdatingBars = false
        }
    }

    private fun relayoutChildrenOffset(hwnd: HWND?) {
        if (hwnd == null || IsWindow(hwnd) == 0) return
        val children = owner.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
        if (children.isNotEmpty()) {
            Win32ControlMessageRouter.layoutChildrenBatch(
                parentHwnd = hwnd,
                children = children,
                offsetX = -scrollX,
                offsetY = -scrollY,
                recursive = false
            )
        }
        InvalidateRect(hwnd, null, 0)
    }

    private fun resolveViewportSize(hwnd: HWND?, fallbackW: Int = -1, fallbackH: Int = -1): Size {
        if (hwnd != null && IsWindow(hwnd) != 0) {
            val rc = scratchRect ?: nativeHeap.alloc<RECT>().also { scratchRect = it }
            if (GetClientRect(hwnd, rc.ptr) != 0) {
                val cw = rc.right - rc.left
                val ch = rc.bottom - rc.top
                if (cw > 0 || ch > 0) {
                    return Size(cw.coerceAtLeast(0), ch.coerceAtLeast(0))
                }
            }
        }
        val w = if (fallbackW > 0) fallbackW else owner.nativeWidget.bounds.width.coerceAtLeast(0)
        val h = if (fallbackH > 0) fallbackH else owner.nativeWidget.bounds.height.coerceAtLeast(0)
        return Size(w, h)
    }

    private fun maxScrollX(): Int = max(0, contentW - viewportW)

    private fun maxScrollY(): Int = max(0, contentH - viewportH)

    private fun shouldShowScrollbar(policy: OverflowBehavior, contentExtent: Int, viewExtent: Int): Boolean = when (policy) {
        OverflowBehavior.SCROLL -> true
        OverflowBehavior.AUTO -> contentExtent > viewExtent && viewExtent > 0
        OverflowBehavior.HIDDEN, OverflowBehavior.CLIP, OverflowBehavior.VISIBLE -> false
    }

    private fun showsScrollbarPolicy(policy: OverflowBehavior): Boolean =
        policy == OverflowBehavior.AUTO || policy == OverflowBehavior.SCROLL

    private fun allowsUserWheelScroll(policy: OverflowBehavior): Boolean =
        policy == OverflowBehavior.AUTO || policy == OverflowBehavior.SCROLL

    private fun canStoreScrollOffset(policy: OverflowBehavior): Boolean =
        policy != OverflowBehavior.CLIP && policy != OverflowBehavior.VISIBLE

    companion object {
        const val WM_MOUSEHWHEEL_MSG: Int = 0x020E
        private const val SIF_DISABLENOSCROLL_FLAG: Int = 0x0008
        private const val SIF_TRACKPOS_FLAG: Int = 0x0010

        private var scratchRect: RECT? = null
        private var scratchScrollInfo: SCROLLINFO? = null
        private var resolvedGetDpiForWindowProc: CPointer<CFunction<(HWND?) -> UInt>>? = null
        private var didLookupGetDpiForWindow: Boolean = false

        fun resolveDensityScale(hwnd: HWND?): Float {
            if (!didLookupGetDpiForWindow) {
                didLookupGetDpiForWindow = true
                val user32 = GetModuleHandleW("user32.dll")
                if (user32 != null) {
                    resolvedGetDpiForWindowProc = GetProcAddress(user32, "GetDpiForWindow")
                        ?.reinterpret<CFunction<(HWND?) -> UInt>>()
                }
            }
            if (hwnd != null && IsWindow(hwnd) != 0) {
                val proc = resolvedGetDpiForWindowProc
                if (proc != null) {
                    val dpi = proc.invoke(hwnd).toInt()
                    if (dpi > 0) return dpi.toFloat() / 96f
                }
                val dc = GetDC(hwnd)
                if (dc != null) {
                    try {
                        val px = GetDeviceCaps(dc, LOGPIXELSX)
                        if (px > 0) return px.toFloat() / 96f
                    } finally {
                        ReleaseDC(hwnd, dc)
                    }
                }
            }
            val screenDc = GetDC(null)
            if (screenDc != null) {
                try {
                    val px = GetDeviceCaps(screenDc, LOGPIXELSX)
                    if (px > 0) return px.toFloat() / 96f
                } finally {
                    ReleaseDC(null, screenDc)
                }
            }
            return 1f
        }
    }
}
