@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssCursorValue
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import platform.windows.CreateCompatibleDC
import platform.windows.DT_CALCRECT
import platform.windows.DT_NOPREFIX
import platform.windows.DT_SINGLELINE
import platform.windows.DT_WORDBREAK
import platform.windows.DrawTextW
import platform.windows.GA_ROOT
import platform.windows.GetActiveWindow
import platform.windows.GetAncestor
import platform.windows.GetDC
import platform.windows.GetFocus
import platform.windows.GetWindowTextLengthW
import platform.windows.GetWindowTextW
import platform.windows.HDC
import platform.windows.HFONT
import platform.windows.HWND
import platform.windows.InvalidateRect
import platform.windows.IsWindow
import platform.windows.IsWindowEnabled
import platform.windows.IsWindowVisible
import platform.windows.RECT
import platform.windows.ReleaseDC
import platform.windows.SelectObject
import platform.windows.SetActiveWindow
import platform.windows.SetFocus
import platform.windows.SetWindowTextW
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPCHILDREN
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_VISIBLE
import kotlin.math.ceil

/**
 * Shared retained child `HWND` lifecycle, layout controller, text measurement, and state-sync
 * helper used uniformly by all `windows/impl/Windows*.kt` widgets (preventing hook duplication).
 */
object Win32RetainedControlSupport {

    private var focusTransitionDepth: Int = 0

    fun <T> withFocusTransition(block: () -> T): T {
        focusTransitionDepth++
        return try {
            block()
        } finally {
            focusTransitionDepth--
        }
    }

    private data class TextMeasureCacheKey(
        val text: String,
        val fontKey: Long,
        val maxContentW: Int
    )

    private data class SingleLineTextMeasureKey(
        val text: String,
        val fontKey: Long
    )

    private val textMeasureCache = HashMap<TextMeasureCacheKey, Size>(256)
    private val singleLineTextMeasureCache = HashMap<SingleLineTextMeasureKey, Size>(1024)
    private var reusableMeasureDc: HDC? = null
    private var scratchMeasureRect: RECT? = null

    fun initContainer(
        container: DesktopBaseContainerNativeImpl<*>,
        handle: Win32HwndHandle,
        win32ClassName: String,
        dwStyle: Int = WS_CHILD or WS_VISIBLE or WS_CLIPCHILDREN or WS_CLIPSIBLINGS,
        defaultDisplay: CssDisplay? = null,
        defaultFlexDirection: FlexDirection? = null,
        defaultGapPx: Int = 0,
        defaultPadding: EdgeInsets = EdgeInsets.ZERO,
        isLayeredHost: Boolean = false
    ): DesktopContainerLayoutController {
        handle.attributes["nativeImpl"] = container
        Win32ControlMessageRouter.createChildHwnd(
            handle = handle,
            owner = container,
            win32ClassName = win32ClassName,
            dwStyle = dwStyle,
            installSubclass = false
        )
        return DesktopContainerLayoutController(
            host = container,
            defaultDisplay = defaultDisplay,
            defaultFlexDirection = defaultFlexDirection,
            defaultGapPx = defaultGapPx,
            defaultPadding = defaultPadding,
            isLayeredHost = isLayeredHost
        ).also { ctrl ->
            ctrl.onZOrderUpdated = { sorted ->
                if (Win32ControlMessageRouter.batchingHostLayoutDepth == 0) {
                    handle.hwnd?.let { parentHwnd ->
                        Win32ControlMessageRouter.layoutChildrenBatch(
                            parentHwnd,
                            sorted,
                            useNoRedrawWithManualInvalidate = true
                        )
                    }
                }
            }
        }
    }

    fun onContainerChildAdded(
        container: DesktopBaseContainerNativeImpl<*>,
        handle: Win32HwndHandle,
        childImpl: NativeImpl<*>,
        ensureStageUpgrade: Boolean = false
    ) {
        val parentHwnd = handle.hwnd ?: return
        val base = childImpl as? DesktopBaseNativeImpl<*> ?: return
        val childHandle = base.nativeWidget as? Win32HwndHandle ?: return

        if (ensureStageUpgrade &&
            handle.actualWin32ClassName != "GenericUILayeredStageHostW" &&
            Win32LayeredStageHostHwnd.isLayeredStageContainer(container)
        ) {
            Win32ControlMessageRouter.replaceChildHwndInPlace(
                handle = handle,
                owner = container,
                newWin32ClassName = "GenericUILayeredStageHostW",
                newDwStyle = WS_CHILD or WS_VISIBLE or WS_CLIPCHILDREN or WS_CLIPSIBLINGS,
                installSubclass = false
            )
            Win32LayeredStageHostHwnd.registerStageHost(handle, container)
        }

        val currentHostHwnd = handle.hwnd ?: parentHwnd
        childHandle.desiredZIndex = base.nativeWidget.effectiveZIndex()
        Win32InteractiveSurfaceHwnd.ensureSurfaceChildHwnd(childHandle, base)
        val canBatchNow = handle.lastAppliedW > 0 &&
            handle.lastAppliedH > 0 &&
            Win32ControlMessageRouter.batchingHostLayoutDepth == 0
        Win32ControlMessageRouter.attachChildHwnd(
            child = childHandle,
            parentHwnd = currentHostHwnd,
            deferShowForLayout = canBatchNow
        )
        if (canBatchNow) {
            Win32ControlMessageRouter.batchingHostLayoutDepth++
            try {
                container.layoutChildrenInBounds(handle.lastAppliedW.toFloat(), handle.lastAppliedH.toFloat())
            } finally {
                Win32ControlMessageRouter.batchingHostLayoutDepth--
            }
            val sorted = container.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
            Win32ControlMessageRouter.layoutChildrenBatch(
                parentHwnd = currentHostHwnd,
                children = sorted,
                offsetX = -container.getScrollX(),
                offsetY = -container.getScrollY(),
                recursive = true,
                useNoRedrawWithManualInvalidate = true
            )
        } else {
            if (handle.lastAppliedW > 0 && handle.lastAppliedH > 0) {
                container.layoutChildrenInBounds(handle.lastAppliedW.toFloat(), handle.lastAppliedH.toFloat())
            }
            InvalidateRect(currentHostHwnd, null, 0)
        }
        Win32NativeWindowHost.requestCoalescedNonOverlayLayoutSync()
    }

    fun onContainerChildRemoved(
        container: DesktopBaseContainerNativeImpl<*>,
        handle: Win32HwndHandle,
        childImpl: NativeImpl<*>
    ) {
        val childHandle = childImpl.nativeWidget as? Win32HwndHandle
        if (childHandle != null) {
            Win32ControlMessageRouter.detachChildHwnd(
                child = childHandle,
                parkToHiddenHost = true,
                suppressRedraw = true
            )
        }
        if (handle.lastAppliedW > 0 && handle.lastAppliedH > 0) {
            val canBatchNow = Win32ControlMessageRouter.batchingHostLayoutDepth == 0
            if (canBatchNow) {
                Win32ControlMessageRouter.batchingHostLayoutDepth++
                try {
                    container.layoutChildrenInBounds(handle.lastAppliedW.toFloat(), handle.lastAppliedH.toFloat())
                } finally {
                    Win32ControlMessageRouter.batchingHostLayoutDepth--
                }
                handle.hwnd?.let { parentHwnd ->
                    val sorted = container.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
                    Win32ControlMessageRouter.layoutChildrenBatch(
                        parentHwnd = parentHwnd,
                        children = sorted,
                        offsetX = -container.getScrollX(),
                        offsetY = -container.getScrollY(),
                        recursive = true,
                        useNoRedrawWithManualInvalidate = true
                    )
                }
            } else {
                container.layoutChildrenInBounds(handle.lastAppliedW.toFloat(), handle.lastAppliedH.toFloat())
            }
        }
        handle.hwnd?.let { InvalidateRect(it, null, 0) }
        Win32NativeWindowHost.requestCoalescedNonOverlayLayoutSync()
    }

    fun onContainerChildrenCleared(
        handle: Win32HwndHandle,
        clearedChildren: List<NativeImpl<*>>
    ) {
        for (child in clearedChildren) {
            val childHandle = child.nativeWidget as? Win32HwndHandle ?: continue
            Win32ControlMessageRouter.detachChildHwnd(
                child = childHandle,
                parkToHiddenHost = true,
                suppressRedraw = true
            )
        }
        handle.hwnd?.let { InvalidateRect(it, null, 0) }
        Win32NativeWindowHost.requestCoalescedNonOverlayLayoutSync()
    }

    fun onContainerBoundsChanged(
        container: DesktopBaseContainerNativeImpl<*>,
        handle: Win32HwndHandle,
        rect: Rect
    ) {
        if (Win32ControlMessageRouter.batchingHostLayoutDepth > 0) return
        Win32ControlMessageRouter.applyBounds(handle, rect)
        if (rect.width > 0 && rect.height > 0) {
            container.layoutChildrenInBounds(rect.width.toFloat(), rect.height.toFloat())
        }
    }

    fun onLeafBoundsChanged(handle: Win32HwndHandle, rect: Rect) {
        if (Win32ControlMessageRouter.batchingHostLayoutDepth > 0) return
        Win32ControlMessageRouter.applyBounds(handle, rect)
    }

    fun onVisibilityChanged(handle: Win32HwndHandle, visible: Boolean) {
        Win32ControlMessageRouter.applyVisibility(handle, visible)
    }

    fun onEnabledChanged(handle: Win32HwndHandle, enabled: Boolean) {
        Win32ControlMessageRouter.applyEnabled(handle, enabled)
    }

    fun onOpacityChanged(handle: Win32HwndHandle, opacity: Float) {
        Win32ControlMessageRouter.applyOpacity(handle, opacity)
    }

    fun onTooltipChanged(handle: Win32HwndHandle, tooltip: String?) {
        Win32ControlMessageRouter.applyTooltip(handle, tooltip)
    }

    fun onCursorChanged(handle: Win32HwndHandle, cursor: CssCursorValue?) {
        Win32ControlMessageRouter.applyCursor(handle, cursor)
    }

    fun onPointerEventsChanged(handle: Win32HwndHandle, pointerEventsNone: Boolean) {
        Win32ControlMessageRouter.applyPointerEventsNone(handle, pointerEventsNone)
    }

    /**
     * Transfers real Win32 OS keyboard focus (`SetFocus`) onto [targetHwnd] when [owner] transitions
     * to focused (for example via `Label.target` click or `AbstractComponent.isFocused = true`),
     * activating its owning top-level host window within the UI thread if needed and skipping parked HWNDs.
     */
    fun syncOsFocusIfNeeded(
        owner: DesktopBaseNativeImpl<*>,
        targetHwnd: HWND?,
        focusedRequested: Boolean
    ) {
        if (focusTransitionDepth > 0) return
        val hwnd = targetHwnd ?: return
        if (!focusedRequested) {
            if (IsWindow(hwnd) != 0 && GetFocus() == hwnd) {
                val rootHwnd = GetAncestor(hwnd, GA_ROOT.toUInt())
                val parking = Win32ControlMessageRouter.getOrCreateParkingHwnd()
                withFocusTransition {
                    if (rootHwnd != null &&
                        rootHwnd != hwnd &&
                        rootHwnd != parking &&
                        IsWindow(rootHwnd) != 0 &&
                        IsWindowVisible(rootHwnd) != 0
                    ) {
                        SetFocus(rootHwnd)
                    } else {
                        SetFocus(null)
                    }
                }
            }
            return
        }
        if (!owner.isFocusedState() || !owner.isEnabled() || !owner.isFocusable()) return
        if (IsWindow(hwnd) == 0 || IsWindowEnabled(hwnd) == 0 || IsWindowVisible(hwnd) == 0) return
        if (GetFocus() == hwnd) return
        val rootHwnd = GetAncestor(hwnd, GA_ROOT.toUInt())
        val parking = Win32ControlMessageRouter.getOrCreateParkingHwnd()
        withFocusTransition {
            if (rootHwnd != null && rootHwnd != parking && IsWindow(rootHwnd) != 0 && IsWindowVisible(rootHwnd) != 0) {
                if (GetActiveWindow() != rootHwnd) {
                    SetActiveWindow(rootHwnd)
                }
            }
            SetFocus(hwnd)
        }
    }

    fun onZIndexChanged(handle: Win32HwndHandle, zIndex: Int) {
        Win32ControlMessageRouter.applyZIndex(handle, zIndex)
        val parentContainer = handle.parentWidget?.attributes?.get("nativeImpl") as? DesktopBaseContainerNativeImpl<*>
        parentContainer?.onChildZIndexInvalidated()
        val parentHandle = handle.parentWidget as? Win32HwndHandle
        val parentHwnd = parentHandle?.hwnd ?: handle.parentHwnd
        if (parentContainer != null && parentHandle != null && parentHwnd != null &&
            parentHandle.lastAppliedW > 0 && parentHandle.lastAppliedH > 0
        ) {
            Win32ControlMessageRouter.layoutChildrenBatch(
                parentHwnd,
                parentContainer.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
            )
            InvalidateRect(parentHwnd, null, 0)
        }
        Win32NativeWindowHost.requestCoalescedNonOverlayLayoutSync()
    }

    fun onStyleSynced(
        owner: DesktopBaseNativeImpl<*>,
        handle: Win32HwndHandle,
        defaultTransparentBg: Boolean = true
    ) {
        if (handle.hwnd == null) return
        Win32ControlMessageRouter.syncTypographyAndColors(handle, owner, defaultTransparentBg)
    }

    fun handleStyledAttributeUpdate(handle: Win32HwndHandle, name: String) {
        if (name.equals("backdrop-filter", ignoreCase = true) ||
            name.equals("-webkit-backdrop-filter", ignoreCase = true) ||
            name.equals("backdropFilter", ignoreCase = true) ||
            name.equals("backdropBlurPx", ignoreCase = true)
        ) {
            handle.hwnd?.let { InvalidateRect(it, null, 0) }
        }
    }

    fun onDispose(handle: Win32HwndHandle) {
        Win32InteractiveSurfaceHwnd.releaseSurfaceResources(handle)
        handle.hwnd?.let { Win32LayeredStageHostHwnd.unregisterStageHost(it) }
        Win32ControlMessageRouter.destroyHandle(handle)
    }

    fun setWindowTextIfChanged(hwnd: HWND?, text: String) {
        if (hwnd == null || IsWindow(hwnd) == 0) return
        if (readWindowText(hwnd) != text) {
            SetWindowTextW(hwnd, text)
        }
    }

    fun readWindowText(hwnd: HWND?): String {
        if (hwnd == null || IsWindow(hwnd) == 0) return ""
        val len = GetWindowTextLengthW(hwnd)
        if (len <= 0) return ""
        return memScoped {
            val buf = allocArray<UShortVar>(len + 2)
            GetWindowTextW(hwnd, buf, len + 1)
            buf.toKString()
        }
    }

    private fun measureRawTextSize(
        text: String,
        fontHandle: HFONT?,
        maxContentW: Int
    ): Size {
        val measureDc = reusableMeasureDc ?: CreateCompatibleDC(null)?.also { reusableMeasureDc = it }
        val hdc = measureDc ?: GetDC(null) ?: return Size(text.length * 8, 20)
        return try {
            val oldFont = if (fontHandle != null) SelectObject(hdc, fontHandle) else null
            try {
                val rc = scratchMeasureRect ?: nativeHeap.alloc<RECT>().also { scratchMeasureRect = it }
                rc.left = 0
                rc.top = 0
                rc.right = maxContentW
                rc.bottom = 0
                val flags = if (maxContentW > 0) {
                    DT_CALCRECT or DT_WORDBREAK or DT_NOPREFIX
                } else {
                    DT_CALCRECT or DT_SINGLELINE or DT_NOPREFIX
                }
                DrawTextW(hdc, text, -1, rc.ptr, flags.toUInt())
                Size(
                    (rc.right - rc.left).coerceAtLeast(0),
                    (rc.bottom - rc.top).coerceAtLeast(0)
                )
            } finally {
                if (oldFont != null) SelectObject(hdc, oldFont)
            }
        } finally {
            if (hdc !== reusableMeasureDc) {
                ReleaseDC(null, hdc)
            }
        }
    }

    fun measureTextSize(
        text: String,
        fontHandle: HFONT?,
        maxWidthPx: Float? = null,
        extraW: Int = 0,
        extraH: Int = 0,
        minW: Int = 0,
        minH: Int = 0
    ): Size {
        if (text.isEmpty()) return Size(minW.coerceAtLeast(extraW), minH.coerceAtLeast(extraH))
        val maxContentW = if (maxWidthPx != null && maxWidthPx > extraW) {
            ceil(maxWidthPx - extraW).toInt().coerceAtLeast(16)
        } else {
            0
        }
        val fontKey = fontHandle?.toLong() ?: 0L
        if (maxContentW == 0) {
            val singleKey = SingleLineTextMeasureKey(text, fontKey)
            val cachedSingle = singleLineTextMeasureCache[singleKey]
            val rawSingle = if (cachedSingle != null) {
                cachedSingle
            } else {
                val measured = measureRawTextSize(text, fontHandle, 0)
                if (singleLineTextMeasureCache.size >= 2048) {
                    singleLineTextMeasureCache.clear()
                }
                singleLineTextMeasureCache[singleKey] = measured
                measured
            }
            return Size(
                (rawSingle.width + extraW).coerceAtLeast(minW),
                (rawSingle.height + extraH).coerceAtLeast(minH)
            )
        }
        val cacheKey = TextMeasureCacheKey(text, fontKey, maxContentW)
        textMeasureCache[cacheKey]?.let { cached ->
            return Size(
                (cached.width + extraW).coerceAtLeast(minW),
                (cached.height + extraH).coerceAtLeast(minH)
            )
        }
        if (!text.contains('\n')) {
            val singleKey = SingleLineTextMeasureKey(text, fontKey)
            val naturalSize = singleLineTextMeasureCache[singleKey] ?: measureRawTextSize(text, fontHandle, 0).also {
                if (singleLineTextMeasureCache.size >= 2048) {
                    singleLineTextMeasureCache.clear()
                }
                singleLineTextMeasureCache[singleKey] = it
            }
            if (naturalSize.width <= maxContentW) {
                return Size(
                    (naturalSize.width + extraW).coerceAtLeast(minW),
                    (naturalSize.height + extraH).coerceAtLeast(minH)
                )
            }
        }
        val rawSize = measureRawTextSize(text, fontHandle, maxContentW)
        if (textMeasureCache.size >= 2048) {
            textMeasureCache.clear()
        }
        textMeasureCache[cacheKey] = rawSize
        return Size(
            (rawSize.width + extraW).coerceAtLeast(minW),
            (rawSize.height + extraH).coerceAtLeast(minH)
        )
    }
}
