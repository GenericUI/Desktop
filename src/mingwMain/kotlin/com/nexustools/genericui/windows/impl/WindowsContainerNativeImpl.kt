@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.widget.DesktopContainerNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssResolveContext
import com.nexustools.genericui.windows.Win32ControlMessageRouter
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32LayeredStageHostHwnd
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.Win32OverflowScrollController
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import platform.windows.WM_MOUSEWHEEL
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPCHILDREN
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_VISIBLE

/**
 * Retained Win32 container implementation (`"GenericUIContainerW"`, `"GenericUISemanticSurfaceW"`,
 * or `"GenericUILayeredStageHostW"` when hosting a layered interactive/video stage + overlays)
 * supporting HTML-like overflow clipping and dynamic `WS_VSCROLL`/`WS_HSCROLL` scrollbars via
 * [Win32OverflowScrollController].
 */
internal class WindowsContainerNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("GenericUIContainerW"),
    classPrefix: String = "container",
    tagName: String = "div"
) : DesktopContainerNativeImpl<Win32HwndHandle>(widget, classPrefix, tagName) {

    internal val overflowController = Win32OverflowScrollController(this)

    init {
        val initialClass = resolveTargetWin32Class()
        layoutController = Win32RetainedControlSupport.initContainer(
            container = this,
            handle = nativeWidget,
            win32ClassName = initialClass
        )
        nativeWidget.onScrollCallback = { msg, wParam, _ ->
            overflowController.handleScrollMessage(msg.toInt(), wParam)
        }
        nativeWidget.customMessageCallback = { hwnd, msg, wParam, _ ->
            val msgInt = msg.toInt()
            if (msgInt == WM_MOUSEWHEEL || msgInt == Win32OverflowScrollController.WM_MOUSEHWHEEL_MSG) {
                if (overflowController.handleWheelMessage(hwnd, msgInt, wParam)) 0L else null
            } else {
                null
            }
        }
        if (initialClass == "GenericUILayeredStageHostW") {
            Win32LayeredStageHostHwnd.registerStageHost(nativeWidget, this)
        }
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = true)
    }

    private fun resolveTargetWin32Class(): String = when {
        Win32LayeredStageHostHwnd.isLayeredStageContainer(this) -> "GenericUILayeredStageHostW"
        resolveSemanticSurfaceSpec(Win32NativeWindowHost.isEffectivelyDarkTheme()) != null ||
            (acceptsAestheticSkinStyles() && (
                getEffectiveBackgroundColor() != null ||
                    getEffectiveBackgroundGradient() != null ||
                    (resolveEffectiveStyle()?.borderWidth?.top?.resolvePx(
                        CssResolveContext(densityScale = Win32OverflowScrollController.resolveDensityScale(nativeWidget.hwnd))
                    ) ?: 0f) > 0f
                )) -> "GenericUISemanticSurfaceW"
        else -> "GenericUIContainerW"
    }

    override fun onNativeOverflowPolicySynced(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        overflowController.syncOverflowPolicy(overflowX, overflowY)
    }

    override fun onNativeSetScrollPosition(x: Int, y: Int, smooth: Boolean): Boolean =
        overflowController.setScrollPosition(x, y)

    override fun onNativeLayoutOverflowMetricsUpdated(
        viewportWidth: Int,
        viewportHeight: Int,
        contentWidth: Int,
        contentHeight: Int
    ) {
        overflowController.updateOverflowMetrics(viewportWidth, viewportHeight, contentWidth, contentHeight)
    }

    private fun syncContainerWindowClassIfNeeded() {
        if (nativeWidget.hwnd == null) return
        val desiredClass = resolveTargetWin32Class()
        if (nativeWidget.actualWin32ClassName == desiredClass) return
        if (nativeWidget.actualWin32ClassName == "GenericUILayeredStageHostW") {
            Win32LayeredStageHostHwnd.unregisterStageHost(nativeWidget.hwnd)
        }
        Win32ControlMessageRouter.replaceChildHwndInPlace(
            handle = nativeWidget,
            owner = this,
            newWin32ClassName = desiredClass,
            newDwStyle = WS_CHILD or WS_VISIBLE or WS_CLIPCHILDREN or WS_CLIPSIBLINGS,
            installSubclass = false
        )
        if (desiredClass == "GenericUILayeredStageHostW") {
            Win32LayeredStageHostHwnd.registerStageHost(nativeWidget, this)
        }
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        Win32RetainedControlSupport.onContainerChildAdded(
            container = this,
            handle = nativeWidget,
            childImpl = childImpl,
            ensureStageUpgrade = true
        )
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        Win32RetainedControlSupport.onContainerChildRemoved(this, nativeWidget, childImpl)
    }

    override fun onChildrenClearedNative(clearedChildren: List<NativeImpl<*>>) {
        Win32RetainedControlSupport.onContainerChildrenCleared(nativeWidget, clearedChildren)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        Win32RetainedControlSupport.onContainerBoundsChanged(this, nativeWidget, rect)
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
        syncContainerWindowClassIfNeeded()
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = true)
    }

    override fun dispose() {
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }
}
