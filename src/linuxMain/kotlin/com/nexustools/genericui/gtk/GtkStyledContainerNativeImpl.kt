@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.shell.DesktopWindowNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopStyledContainerNativeImpl
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.gtk.titlebar.GtkTitleBarCanvas
import com.nexustools.genericui.gtk.widget.GtkInteractiveSurfaceWidget
import com.nexustools.genericui.gtk.widget.GtkRetainedContainerSupport
import com.nexustools.genericui.gtk.widget.GtkSurfaceRenderHelper
import com.nexustools.genericui.gtk.widget.GtkWidgetLifecycleBridge
import com.nexustools.genericui.linux.style.LinuxBackdropFilterController
import com.nexustools.genericui.linux.titlebar.LinuxOverlayTitleBarResolver
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarLayoutEngine
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfileManager
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarRenderer
import com.nexustools.genericui.linux.titlebar.LinuxTitleButtonKind
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.window.WindowChromeRole
import kotlinx.cinterop.COpaquePointer

/**
 * Retained GTK4 custom-styled container rendering gradients, CSS borders (solid/dashed/dotted/double),
 * box shadows, all 10 `backdrop-filter` ops via [LinuxBackdropFilterController], and GSK/Cairo
 * foreground filters behind a `GtkCustomLayout` child container (`GtkOverlay`).
 */
internal open class GtkStyledContainerNativeImpl(
    nativeWidget: GtkWidgetHandle = GtkWidgetHandle("GtkOverlay_StyledContainer"),
    classPrefix: String = "styled-container",
    tagName: String = "div"
) : DesktopStyledContainerNativeImpl<GtkWidgetHandle>(nativeWidget, classPrefix, tagName) {

    init {
        nativeWidget.attributes["tagName"] = tagName
        nativeWidget.attributes["useSystemControlAppearance"] = "false"
        nativeWidget.hasCustomSurfaceBackground = true
        val isLayered = GtkRetainedContainerSupport.isLayeredHostTagOrClass(
            classPrefix = classPrefix,
            tagName = tagName,
            classes = nativeWidget.cachedAllClassTokens
        )
        layoutController = GtkRetainedContainerSupport.initializeContainer(
            host = this,
            isLayeredHost = isLayered,
            useSurfaceOverlay = true,
            surfacePainter = { cr, width, height -> paintStyledContainerSurface(cr, width, height) }
        )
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
        return LinuxTitleBarLayoutEngine.hitTestButton(layout, localX.toInt(), localY.toInt())?.kind
    }

    private fun paintStyledContainerSurface(cr: COpaquePointer, width: Int, height: Int) {
        if (isOverlayWindowTitleBarRole()) {
            if (shouldCollapseOverlayTitleBar() || width <= 0 || height <= 0) return
            val winImpl = findAncestorWindowImpl()
            val dark = GtkRetainedContainerSupport.resolveDarkTheme()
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
                barBounds = Rect(0, 0, width, height),
                isCompact = true
            )
            val canvas = GtkTitleBarCanvas(cr)
            LinuxTitleBarRenderer.render(
                canvas = canvas,
                profile = appearance.profile,
                layout = layout,
                title = winImpl?.getTitle() ?: "",
                isActiveWindow = isFocused,
                isMaximized = isMaximized
            )
            return
        }
        if (nativeWidget.interactiveSurfaceSpec != null) {
            if (GtkInteractiveSurfaceWidget.paintInteractiveSurface(nativeWidget, cr, width, height)) {
                return
            }
        }
        val dark = GtkRetainedContainerSupport.resolveDarkTheme()
        val visuals = resolveCurrentVisuals()
        val computed = getComputedStyle()
        GtkSurfaceRenderHelper.paintStyledWidgetSurface(
            impl = this,
            cr = cr,
            width = width,
            height = height,
            visuals = visuals,
            cornerRadii = computed?.borderRadius,
            opacity = if (nativeWidget.realGtkWidgetPtr != null) 1f else (visuals.opacity ?: getOpacityInternal()),
            focused = isFocusedState(),
            darkTheme = dark
        )
    }

    private fun resolveCurrentVisuals(): StyledVisualSpec {
        var effective = getStyledVisuals()
        val computed = getComputedStyle()
        if (!isEnabled()) {
            val dis = computed?.disabledStyle?.let { StyledVisualSpec.fromComputedStyle(it) }
            return effective.mergeWith(dis)
        }
        if (isHoveredState()) {
            val hov = computed?.hoverStyle?.let { StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(hov)
        }
        if (isFocusedState()) {
            val foc = computed?.focusStyle?.let { StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(foc)
        }
        if (isActivePressedState()) {
            val act = computed?.activeStyle?.let { StyledVisualSpec.fromComputedStyle(it) }
            effective = effective.mergeWith(act)
        }
        return effective
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        GtkWidgetLifecycleBridge.handleStyledBackdropAttribute(this, name, value)
    }

    override fun setHoveredState(hovered: Boolean) {
        val prev = isHoveredState()
        super.setHoveredState(hovered)
        if (prev != isHoveredState()) {
            syncResolvedVisualsToWidget(visualOnly = true)
            nativeWidget.backgroundSurfacePtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
            nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
        }
    }

    override fun setFocusedState(focused: Boolean) {
        val prev = isFocusedState()
        super.setFocusedState(focused)
        if (prev != isFocusedState()) {
            syncResolvedVisualsToWidget(visualOnly = true)
            nativeWidget.backgroundSurfacePtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
            nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
        }
    }

    override fun setActivePressedState(active: Boolean) {
        val prev = isActivePressedState()
        super.setActivePressedState(active)
        if (prev != isActivePressedState()) {
            syncResolvedVisualsToWidget(visualOnly = true)
            nativeWidget.backgroundSurfacePtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
            nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
        }
    }

    override fun setEnabled(enabled: Boolean) {
        val prev = isEnabled()
        super.setEnabled(enabled)
        if (prev != isEnabled()) {
            syncResolvedVisualsToWidget(visualOnly = true)
            nativeWidget.backgroundSurfacePtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
            nativeWidget.realGtkWidgetPtr?.let { Gtk4DynamicBindings.gtkWidgetQueueDraw(it) }
        }
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        GtkRetainedContainerSupport.attachChildWidgetIfRealized(this, childImpl)
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        GtkRetainedContainerSupport.detachChildWidget(this, childImpl)
    }

    override fun onChildrenClearedNative() {
        GtkRetainedContainerSupport.clearChildWidgets(this)
    }

    override fun onNativeBoundsChanged(rect: Rect) = GtkWidgetLifecycleBridge.onBoundsChanged(this, rect)
    override fun onNativeVisibilityChanged(visible: Boolean) = GtkWidgetLifecycleBridge.onVisibilityChanged(this, visible)
    override fun onNativeEnabledChanged(enabled: Boolean) = GtkWidgetLifecycleBridge.onEnabledChanged(this, enabled)
    override fun onNativeOpacityChanged(opacity: Float) = GtkWidgetLifecycleBridge.onOpacityChanged(this, opacity)
    override fun onNativeTooltipChanged(tooltip: String?) = GtkWidgetLifecycleBridge.onTooltipChanged(this, tooltip)
    override fun onNativeCursorChanged(cursor: CssCursorValue?) = GtkWidgetLifecycleBridge.onCursorChanged(this, cursor)
    override fun onNativePointerEventsChanged(pointerEventsNone: Boolean) = GtkWidgetLifecycleBridge.onPointerEventsChanged(this, pointerEventsNone)
    override fun onNativeZIndexChanged(zIndex: Int) = GtkWidgetLifecycleBridge.onZIndexChanged(this, zIndex)
    override fun onNativeTransformChanged(transform: CssTransform?) = GtkWidgetLifecycleBridge.onTransformChanged(this, transform)

    override fun onNativeInputListenersChanged() =
        GtkWidgetLifecycleBridge.onInputListenersChanged(this, onKeyDownListener != null || onKeyUpListener != null)
    override fun onNativeStyleSynced() {
        GtkRetainedContainerSupport.syncOverflowPolicy(this)
        GtkWidgetLifecycleBridge.onStyleSynced(this)
    }
}
