@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopStyledComponentNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.transition.CssTransitionSpec
import kotlinx.cinterop.CValue
import platform.AppKit.NSEvent
import platform.AppKit.NSView
import platform.CoreGraphics.CGPoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect
import platform.QuartzCore.CALayer
import platform.QuartzCore.CATransaction

internal class MacosStyledComponentView(
    private val owner: MacosStyledComponentNativeImpl,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSView(frameRect) {

    val surfaceSupport = MacosSurfaceLayerSupport(this)
    private val interactionController = MacosViewInteractionController(owner, this) { owner.hasWheelListener() }
    val hoverInteractionController: MacosViewInteractionController
        get() = interactionController

    init {
        setWantsLayer(true)
        setAutoresizesSubviews(false)
        setPostsFrameChangedNotifications(false)
        interactionController.onVisualStateChanged = {
            owner.setHoveredState(interactionController.isHovered)
        }
    }

    override fun isFlipped(): Boolean = true

    override fun wantsUpdateLayer(): Boolean = true

    override fun updateLayer() {
        // Surface layers are updated eagerly on visual/state/window-attach passes.
    }

    override fun acceptsFirstMouse(event: NSEvent?): Boolean = true

    override fun mouseDownCanMoveWindow(): Boolean = isWithinOverlayTitleBarNonControlArea(this)

    override fun acceptsFirstResponder(): Boolean = owner.nativeWidget.isEffectivelyFocusable()

    override fun becomeFirstResponder(): Boolean {
        if (!owner.nativeWidget.isEffectivelyFocusable()) return false
        val ok = super.becomeFirstResponder()
        if (ok) {
            MacosFocusSupport.withResponderTransition {
                owner.setFocusedState(true)
            }
        }
        return ok
    }

    override fun resignFirstResponder(): Boolean {
        val ok = super.resignFirstResponder()
        if (ok) {
            MacosFocusSupport.withResponderTransition {
                owner.setFocusedState(false)
            }
        }
        return ok
    }

    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
        if (window != null) {
            owner.syncVisualsOnWindowAttach()
        }
        window?.invalidateCursorRectsForView(this)
    }

    override fun layout() {
        super.layout()
        surfaceSupport.refreshBackdropUnderlayFromLayout()
    }

    override fun hitTest(point: CValue<CGPoint>): NSView? {
        if (isHidden() || alphaValue <= 0.004 || owner.nativeWidget.isSelfPointerEventsNone()) {
            return null
        }
        return super.hitTest(point)
    }

    override fun updateTrackingAreas() {
        super.updateTrackingAreas()
        interactionController.refreshTrackingAreas()
    }

    override fun resetCursorRects() {
        interactionController.applyCursorRects()
    }

    override fun cursorUpdate(event: NSEvent) {
        interactionController.handleCursorUpdate(event)
    }

    override fun mouseDown(event: NSEvent) {
        if (handleOverlayTitleBarMouseDown(this, event)) {
            return
        }
        if (!owner.nativeWidget.enabled || owner.isPointerInteractionDisabled()) return
        owner.setActivePressedState(true)
        interactionController.handleMouseDown(event, buttonIndex = 0)
    }

    override fun mouseDragged(event: NSEvent) {
        interactionController.handleMouseDragged(event, buttonIndex = 0)
    }

    override fun mouseUp(event: NSEvent) {
        owner.setActivePressedState(false)
        interactionController.handleMouseUp(event, buttonIndex = 0)
    }

    override fun rightMouseDown(event: NSEvent) {
        interactionController.handleRightMouseDown(event)
    }

    override fun mouseEntered(event: NSEvent) {
        interactionController.handleMouseEntered(event)
    }

    override fun mouseExited(event: NSEvent) {
        interactionController.handleMouseExited(event)
    }

    override fun mouseMoved(event: NSEvent) {
        interactionController.handleMouseMoved(event)
    }

    override fun scrollWheel(event: NSEvent) {
        if (!interactionController.handleScrollWheel(event)) {
            super.scrollWheel(event)
        }
    }
}

/**
 * macOS AppKit retained [NSView] implementation of [DesktopStyledComponentNativeImpl].
 */
internal class MacosStyledComponentNativeImpl(
    nativeWidget: MacosViewHandle,
    classPrefix: String = "styled-component",
    tagName: String = "genericui:styled-component"
) : DesktopStyledComponentNativeImpl<MacosViewHandle>(nativeWidget, classPrefix, tagName) {

    private var componentView: MacosStyledComponentView? = null

    internal fun hasWheelListener(): Boolean = onWheelListener != null
    private var lastVisualBoundsW: Int = -1
    private var lastVisualBoundsH: Int = -1
    private var inUpdateLayerSync: Boolean = false
    private var lastSyncedVisualLayer: CALayer? = null
    private var lastSyncedVisualDarkTheme: Boolean? = null

    internal fun syncVisualsOnWindowAttach() {
        val view = componentView ?: return
        if (inUpdateLayerSync || isDisposed) return
        val isDark = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        if (view.layer != null && isSameObjcObject(view.layer, lastSyncedVisualLayer) && lastSyncedVisualDarkTheme == isDark) return
        inUpdateLayerSync = true
        try {
            syncMacosStyledComponentVisuals()
        } finally {
            inUpdateLayerSync = false
        }
    }

    init {
        nativeWidget.viewMaterializer = {
            ensureComponentView().also { syncMacosStyledComponentVisuals() }
        }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureComponentView()
            syncMacosStyledComponentVisuals()
        }
    }

    private fun ensureComponentView(): MacosStyledComponentView {
        componentView?.let { existing ->
            if (nativeWidget.nsView == null) nativeWidget.nsView = existing
            return existing
        }
        val view = MacosStyledComponentView(this)
        componentView = view
        nativeWidget.nsView = view
        view.setHidden(!nativeWidget.visible)
        view.setToolTip(nativeWidget.tooltipText)
        return view
    }

    private fun syncMacosStyledComponentVisuals() {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { syncMacosStyledComponentVisuals() }
            return
        }
        val view = ensureComponentView()
        lastVisualBoundsW = nativeWidget.bounds.width
        lastVisualBoundsH = nativeWidget.bounds.height
        val isDark = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        val resolved = resolveCurrentVisuals()
        val computed = lastComputedStyle

        val effOpacity = getOpacityInternal().coerceIn(0f, 1f)
        view.setAlphaValue(effOpacity.toDouble())

        val clipOverflow = computed?.overflowX == OverflowBehavior.HIDDEN ||
            computed?.overflowY == OverflowBehavior.HIDDEN ||
            computed?.overflow == OverflowBehavior.HIDDEN ||
            computed?.overflowX == OverflowBehavior.CLIP ||
            computed?.overflowY == OverflowBehavior.CLIP ||
            computed?.overflow == OverflowBehavior.CLIP

        view.surfaceSupport.applyStyledVisuals(
            spec = resolved,
            cornerRadii = computed?.borderRadius,
            boxShadow = computed?.boxShadow?.shadows?.firstOrNull(),
            isFocused = isFocusedState(),
            clipOverflow = clipOverflow,
            darkTheme = isDark,
            effectiveBackdropFilter = nativeWidget.attributes["backdropFilter"] as? CssFilter,
            effectiveForegroundFilter = nativeWidget.attributes["cssFilter"] as? CssFilter
        )
        lastSyncedVisualLayer = view.layer
        lastSyncedVisualDarkTheme = isDark
        val pinned = view.surfaceSupport.pinnedBackdropSubviews()
        if (pinned.isNotEmpty() || view.subviews.isNotEmpty()) {
            MacosAppKitDispatch.syncChildViewHierarchy(
                parentView = view,
                orderedChildViews = emptyList(),
                pinnedBackViews = pinned
            )
        }
    }

    private fun hasBoundsDependentVisualEffects(
        view: MacosStyledComponentView,
        prevW: Int,
        prevH: Int,
        newW: Int,
        newH: Int
    ): Boolean {
        val effBackdrop = nativeWidget.attributes["backdropFilter"] as? CssFilter
        if (effBackdrop != null && !effBackdrop.isNone && effBackdrop.hasActiveEffects) return true
        val effForeground = nativeWidget.attributes["cssFilter"] as? CssFilter
        if (effForeground != null && !effForeground.isNone && effForeground.hasActiveEffects) return true
        if (isFocusedState()) return true
        return view.surfaceSupport.hasBoundsDependentVisuals(prevW, prevH, newW, newH)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) onNativeBoundsChanged(nativeWidget.bounds)
            }
            return
        }
        val view = ensureComponentView()
        MacosAppKitDispatch.applyFrameAndTransform(
            view = view,
            bounds = rect,
            transform = nativeWidget.cssTransform,
            useAlignmentRectExpansion = false,
            knownHandle = nativeWidget
        )
        val prevW = lastVisualBoundsW
        val prevH = lastVisualBoundsH
        if (rect.width != prevW || rect.height != prevH) {
            lastVisualBoundsW = rect.width
            lastVisualBoundsH = rect.height
            if (hasBoundsDependentVisualEffects(view, prevW, prevH, rect.width, rect.height)) {
                syncMacosStyledComponentVisuals()
            }
        }
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            val view = componentView ?: return@onMainOrDefer
            view.setHidden(!visible)
            view.surfaceSupport.syncHostAndSubsurfaceLayerVisibility()
            if (visible && !view.isHiddenOrHasHiddenAncestor()) {
                view.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
            }
            nativeWidget.requestRetainedRelayout()
        }
    }

    override fun onNativeEnabledChanged(enabled: Boolean) {
        syncMacosStyledComponentVisuals()
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        MacosAppKitDispatch.onMainOrDefer {
            componentView?.setAlphaValue(opacity.coerceIn(0f, 1f).toDouble())
        }
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        componentView?.setToolTip(tooltip)
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        componentView?.let { v -> v.window?.invalidateCursorRectsForView(v) }
    }

    override fun onNativeZIndexChanged(zIndex: Int) {
        (nativeWidget.parentWidget?.attributes?.get("nativeImpl") as? DesktopBaseContainerNativeImpl<*>)
            ?.onChildZIndexInvalidated()
        nativeWidget.requestRetainedRelayout()
    }

    override fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.cssTransform = transform
        val view = componentView ?: return
        MacosAppKitDispatch.applyFrameAndTransform(view, nativeWidget.bounds, transform, useAlignmentRectExpansion = false)
    }

    override fun onNativeStyleSynced() {
        syncMacosStyledComponentVisuals()
    }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        MacosFocusSupport.syncViewFirstResponder(
            targetView = componentView,
            focused = isFocusedState(),
            effectivelyFocusable = nativeWidget.isEffectivelyFocusable(),
            enabled = nativeWidget.enabled
        )
        syncMacosStyledComponentVisuals()
    }

    override fun runNativeTransition(
        property: String,
        fromValue: String?,
        toValue: String,
        spec: CssTransitionSpec,
        onComplete: () -> Unit
    ): Boolean {
        val handled = super.runNativeTransition(property, fromValue, toValue, spec, onComplete)
        if (handled) return true
        if (property.equals("opacity", ignoreCase = true) && spec.durationMs <= 0f) {
            val fromAlpha = (fromValue?.toFloatOrNull() ?: getOpacityInternal()).coerceIn(0f, 1f)
            val targetAlpha = (toValue.toFloatOrNull() ?: getOpacityInternal()).coerceIn(0f, 1f)
            nativeWidget.attributes["transitionFromOpacity"] = fromAlpha
            nativeWidget.attributes["transitionToOpacity"] = targetAlpha
            setOpacityInternal(targetAlpha)
            onComplete()
            return true
        }
        return false
    }

    override fun dispose() {
        val view = componentView
        componentView = null
        MacosAppKitDispatch.onMainOrDefer {
            view?.surfaceSupport?.clearSurface()
            view?.removeFromSuperview()
        }
        super.dispose()
    }
}
