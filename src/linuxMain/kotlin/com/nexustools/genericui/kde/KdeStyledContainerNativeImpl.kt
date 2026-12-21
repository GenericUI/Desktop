@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.desktop.shell.DesktopWindowNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopStyledContainerNativeImpl
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.theme.ThemeMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.linux.titlebar.LinuxOverlayTitleBarResolver
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarLayoutEngine
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfileManager
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarRenderer
import com.nexustools.genericui.linux.titlebar.LinuxTitleButtonKind
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.theme.SystemThemeDetector
import com.nexustools.genericui.window.WindowChromeRole
import kotlinx.cinterop.COpaquePointer
import kotlin.math.roundToInt

/**
 * Retained KDE custom-painted container (`KdeStyledContainerWidget`) rendering multi-stop CSS
 * gradients, rounded corners, CSS borders (solid/dashed/dotted/double), box shadows, focus rings,
 * and real preceding-sibling `QWidget::render` + 10-op `backdrop-filter` via
 * [LinuxBackdropFilterController].
 */
internal open class KdeStyledContainerNativeImpl(
    nativeWidget: KdeWidgetHandle = KdeWidgetHandle("KdeStyledContainerWidget"),
    classPrefix: String = "styled-container",
    tagName: String = "div"
) : DesktopStyledContainerNativeImpl<KdeWidgetHandle>(nativeWidget, classPrefix, tagName) {

    private val overflowSupport = KdeOverflowScrollSupport(this)

    init {
        KdeDynamicBindings.ensureQApplication()
        nativeWidget.attributes["tagName"] = tagName
        nativeWidget.attributes["useSystemControlAppearance"] = "false"
        val isLayered = tagName.equals("genericui:layered", ignoreCase = true) ||
            tagName.equals("genericui:layered-container", ignoreCase = true) ||
            classPrefix.contains("layered", ignoreCase = true) ||
            nativeWidget.cachedAllClassTokens.any {
                it.equals("layered", ignoreCase = true) ||
                    it.equals("layered-container", ignoreCase = true) ||
                    it.equals("gui-layered-container", ignoreCase = true)
            }

        val ptr = KdeDynamicBindings.createQWidget(null, 0)
        nativeWidget.attachToQWidget(ptr, "KdeStyledContainerWidget", customPainted = true)
        KdeDynamicBindings.setWidgetAttribute(ptr, KdeDynamicBindings.WA_HOVER, true)

        layoutController = DesktopContainerLayoutController(
            host = this,
            defaultDisplay = if (isLayered) CssDisplay.BLOCK else null,
            defaultFlexDirection = if (isLayered) null else FlexDirection.COLUMN,
            isLayeredHost = isLayered,
            applyScaleToBounds = false
        )

        KdePainterSupport.attachStandardInputHooks(
            widgetPtr = ptr,
            impl = this,
            hookMask = KdeVTableBridge.HOOK_PAINT or KdeVTableBridge.HOOK_RESIZE,
            dispatchLeftClickOnRelease = true,
            onPaint = { wPtr, painter, w, h -> paintStyledContainer(wPtr, painter, w, h) },
            onHoverChanged = { h -> setHoveredState(h); nativeWidget.requestRepaint() },
            onPressedChanged = { p -> setActivePressedState(p); nativeWidget.requestRepaint() }
        )
        KdeVTableBridge.attachWidgetHooks(ptr, KdeVTableBridge.HOOK_INPUT) {
            onFocusIn = { _ -> setFocusedState(true); nativeWidget.requestRepaint() }
            onFocusOut = { _ -> setFocusedState(false); nativeWidget.requestRepaint() }
        }
    }

    private fun resolveCurrentVisuals(): com.nexustools.genericui.style.css.StyledVisualSpec {
        var effective = getStyledVisuals()
        val computed = getComputedStyle()
        if (!isEnabled()) {
            val dis = computed?.disabledStyle?.let { com.nexustools.genericui.style.css.StyledVisualSpec.fromComputedStyle(it) }
            return effective.mergeWith(dis)
        }
        if (isHoveredState()) {
            val hov = computed?.hoverStyle?.let { com.nexustools.genericui.style.css.StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(hov)
        }
        if (isFocusedState()) {
            val foc = computed?.focusStyle?.let { com.nexustools.genericui.style.css.StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(foc)
        }
        if (isActivePressedState()) {
            val act = computed?.activeStyle?.let { com.nexustools.genericui.style.css.StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(act)
        }
        return effective
    }

    internal fun isOverlayWindowTitleBarRole(): Boolean =
        (nativeWidget.attributes["data-window-chrome-role"] as? String)
            ?.trim()
            ?.lowercase() == WindowChromeRole.TITLE_BAR.attributeValue

    internal fun findAncestorWindowImpl(): DesktopWindowNativeImpl<*>? {
        var cur: DesktopNativeWidget? = nativeWidget.parentWidget
        while (cur != null) {
            val impl = cur.attributes["nativeImpl"]
            if (impl is DesktopWindowNativeImpl<*>) return impl
            cur = cur.parentWidget
        }
        return null
    }

    internal fun shouldCollapseOverlayTitleBar(): Boolean {
        if (!isOverlayWindowTitleBarRole()) return false
        if (nativeWidget.attributes["data-titlebar-active"]?.toString()?.equals("false", ignoreCase = true) == true) {
            return true
        }
        val profile = LinuxTitleBarProfileManager.currentProfile()
        if (!profile.isReplicable) return true
        return findAncestorWindowImpl()?.isFullscreen() == true
    }

    internal fun hitTestTitleBarButton(localX: Float, localY: Float): LinuxTitleButtonKind? {
        if (!isOverlayWindowTitleBarRole() || shouldCollapseOverlayTitleBar()) return null
        val profile = LinuxTitleBarProfileManager.currentProfile()
        val w = nativeWidget.bounds.width.coerceAtLeast(1)
        val h = nativeWidget.bounds.height.coerceAtLeast(1)
        val layout = LinuxTitleBarLayoutEngine.computeLayout(profile, Rect(0, 0, w, h), isCompact = true)
        return LinuxTitleBarLayoutEngine.hitTestButton(layout, localX, localY)?.kind
    }

    private fun paintStyledContainer(widgetPtr: COpaquePointer, painter: COpaquePointer, w: Int, h: Int) {
        if (isOverlayWindowTitleBarRole()) {
            if (shouldCollapseOverlayTitleBar() || w <= 0 || h <= 0) return
            val winImpl = findAncestorWindowImpl()
            val dark = SystemThemeDetector.resolveTheme(ThemeMode.AUTO) == ThemeMode.DARK
            val baseProfile = LinuxTitleBarProfileManager.currentProfile()
            val isMaximized = winImpl?.getWindowState() == WindowState.MAXIMIZED
            val isFocused = winImpl?.isFocusedState() ?: true
            val titleLabel = LinuxOverlayTitleBarResolver.findTitleLabelWidget(nativeWidget)
            val appearance = LinuxOverlayTitleBarResolver.resolveAppearance(
                windowTitleBar = nativeWidget,
                titleLabelWidget = titleLabel,
                effectiveProfile = baseProfile,
                contextIsDark = dark,
                isUndecoratedWindow = winImpl?.isUndecorated() ?: false,
                isMaximized = isMaximized
            )
            val layout = LinuxTitleBarLayoutEngine.computeLayout(
                profile = appearance.profile,
                barBounds = Rect(0, 0, w, h),
                isCompact = true
            )
            val canvas = KdeTitleBarCanvas(painter)
            LinuxTitleBarRenderer.render(
                canvas = canvas,
                profile = appearance.profile,
                layout = layout,
                title = winImpl?.getTitleInternal() ?: "",
                isActiveWindow = isFocused,
                isMaximized = isMaximized
            )
            return
        }
        if (nativeWidget.interactiveSurfaceSpec != null) {
            if (KdeInteractiveSurfaceWidget.paintInteractiveSurface(nativeWidget, painter, w, h)) {
                return
            }
        }
        val visuals = resolveCurrentVisuals()
        val computed = getComputedStyle()
        val backdrop = KdePainterSupport.resolveWidgetBackdropFilter(nativeWidget, visuals)
        val grad = visuals.backgroundGradient ?: (nativeWidget.attributes["backgroundGradient"] as? Gradient)

        KdePainterSupport.paintStyledSurface(
            widgetPtr = widgetPtr,
            painterPtr = painter,
            widthPx = w,
            heightPx = h,
            spec = visuals,
            radii = computed?.borderRadius,
            gradientOverride = grad,
            backdropFilterOverride = backdrop,
            focused = isFocusedState(),
            opacity = visuals.opacity ?: getOpacityInternal(),
            isPressed = isActivePressedState(),
            isHovered = isHoveredState()
        )
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        KdePainterSupport.handleStyledBackdropAttribute(this, name, value)
    }

    override fun setHoveredState(hovered: Boolean) {
        val prev = isHoveredState()
        super.setHoveredState(hovered)
        if (prev != isHoveredState()) {
            syncResolvedVisualsToWidget(visualOnly = true)
            nativeWidget.requestRepaint()
        }
    }

    override fun setFocusedState(focused: Boolean) {
        val prev = isFocusedState()
        super.setFocusedState(focused)
        if (prev != isFocusedState()) {
            syncResolvedVisualsToWidget(visualOnly = true)
            nativeWidget.requestRepaint()
        }
    }

    override fun setActivePressedState(active: Boolean) {
        val prev = isActivePressedState()
        super.setActivePressedState(active)
        if (prev != isActivePressedState()) {
            syncResolvedVisualsToWidget(visualOnly = true)
            nativeWidget.requestRepaint()
        }
    }

    override fun setEnabled(enabled: Boolean) {
        val prev = isEnabled()
        super.setEnabled(enabled)
        if (prev != isEnabled()) {
            syncResolvedVisualsToWidget(visualOnly = true)
            nativeWidget.requestRepaint()
        }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size =
        layoutController?.measurePreferredSize(maxWidth, maxHeight) ?: super.measureIntrinsicSize(maxWidth, maxHeight)

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        super.layoutChildrenInBounds(width, height)
        if (overflowSupport.usesScrollArea()) {
            overflowSupport.syncResize(width.roundToInt(), height.roundToInt())
        } else {
            overflowSupport.applyHiddenScrollOffsetsToChildren()
        }
        KdePainterSupport.restackChildrenByZOrder(childImpls)
    }

    override fun onNativeOverflowPolicySynced(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        overflowSupport.syncOverflowPolicy(overflowX, overflowY)
    }

    override fun onNativeSetScrollPosition(x: Int, y: Int, smooth: Boolean): Boolean =
        overflowSupport.setScrollPosition(x, y)

    override fun onNativeLayoutOverflowMetricsUpdated(
        viewportWidth: Int,
        viewportHeight: Int,
        contentWidth: Int,
        contentHeight: Int
    ) {
        overflowSupport.updateOverflowMetrics(viewportWidth, viewportHeight, contentWidth, contentHeight)
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        super.onChildAddedNative(childImpl, index)
        (childImpl.nativeWidget as? KdeWidgetHandle)?.syncChildParentAndVisibility(overflowSupport.currentChildParentHandle())
        val b = nativeWidget.bounds
        if (b.width > 0 && b.height > 0) layoutChildrenInBounds(b.width.toFloat(), b.height.toFloat())
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        (childImpl.nativeWidget as? KdeWidgetHandle)?.syncChildParentAndVisibility(null)
        super.onChildRemovedNative(childImpl)
    }

    override fun onChildrenClearedNative() {
        for (c in childImpls) (c.nativeWidget as? KdeWidgetHandle)?.syncChildParentAndVisibility(null)
        super.onChildrenClearedNative()
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        nativeWidget.applyBoundsToNative(rect)
        overflowSupport.syncResize(rect.width, rect.height)
        layoutChildrenInBounds(rect.width.toFloat(), rect.height.toFloat())
        nativeWidget.requestRepaint()
    }

    override fun onNativeVisibilityChanged(visible: Boolean) { nativeWidget.syncVisibilityToNative(visible) }
    override fun onNativeEnabledChanged(enabled: Boolean) { nativeWidget.qWidgetPtr?.let { KdeDynamicBindings.setWidgetEnabled(it, enabled) } }
    override fun onNativeOpacityChanged(opacity: Float) { nativeWidget.requestRepaint() }
    override fun onNativeTooltipChanged(tooltip: String?) {
        KdePainterSupport.applyCommonWidgetProperties(nativeWidget, customCursorState, nativeWidget.isSelfPointerEventsNone(), tooltip, getOpacityInternal())
    }
    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        KdePainterSupport.applyCommonWidgetProperties(nativeWidget, cursor, nativeWidget.isSelfPointerEventsNone(), nativeWidget.tooltipText, getOpacityInternal())
    }
    override fun onNativePointerEventsChanged(pointerEventsNone: Boolean) {
        KdePainterSupport.applyCommonWidgetProperties(nativeWidget, customCursorState, pointerEventsNone, nativeWidget.tooltipText, getOpacityInternal())
    }
    override fun onNativeTransformChanged(transform: CssTransform?) { nativeWidget.requestRepaint() }
    override fun onNativeZIndexChanged(zIndex: Int) { KdePainterSupport.restackParentByZOrder(nativeWidget) }
    override fun onNativeStyleSynced() { nativeWidget.requestRepaint() }
    override fun requestRepaintNative() { nativeWidget.requestRepaint() }

    override fun dispose() {
        overflowSupport.dispose()
        nativeWidget.destroyQWidget()
        super.dispose()
    }
}
