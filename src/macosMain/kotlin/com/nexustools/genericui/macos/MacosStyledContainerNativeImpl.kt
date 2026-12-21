@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.desktop.widget.DesktopStyledContainerNativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.ui.GlassSurfaceStyle
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.transition.CssTransitionSpec
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSColorSpace
import platform.AppKit.NSEvent
import platform.AppKit.NSView
import platform.CoreGraphics.CGPoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect
import platform.QuartzCore.CALayer
import platform.QuartzCore.CATransaction

internal class MacosStyledContainerView(
    private val owner: MacosStyledContainerNativeImpl,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSView(frameRect) {

    val surfaceSupport = MacosSurfaceLayerSupport(this)
    private val interactionController = MacosViewInteractionController(owner, this) { owner.hasWheelListener() }
    val hoverInteractionController: MacosViewInteractionController
        get() = interactionController
    var interactiveSurfaceView: MacosInteractiveSurfaceView? = null
    internal var isClippingOverflow: Boolean = false
    private var lastObservedBackingScale: Double = -1.0
    private var lastObservedColorSpace: NSColorSpace? = null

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

    internal fun resyncChildZOrderIfAttached() {
        owner.resyncChildZOrderOnWindowAttach()
    }

    internal fun invalidateVisualScaleCacheOnHiddenBackingChange() {
        owner.invalidateVisualScaleCache()
    }

    internal fun syncSurfaceVisualsOnDisplayRecovery() {
        if (isHidden() || isHiddenOrHasHiddenAncestor()) {
            owner.invalidateVisualScaleCache()
            return
        }
        owner.syncSurfaceVisualsOnWindowAttach(force = true)
    }

    internal fun syncSurfaceVisualsOnWindowAttachIfVisible(force: Boolean = false) {
        if (isHidden() || isHiddenOrHasHiddenAncestor()) {
            owner.invalidateVisualScaleCache()
            return
        }
        owner.syncSurfaceVisualsOnWindowAttach(force = force)
    }

    override fun viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        val win = window ?: return
        val scale = win.backingScaleFactor.takeIf { it >= 1.0 } ?: 1.0
        val cs = win.colorSpace
        if (lastObservedBackingScale > 0.0 &&
            lastObservedBackingScale == scale &&
            isSameObjcObject(lastObservedColorSpace, cs) &&
            surfaceSupport.isActiveSurfaceHostLayerHealthy()
        ) {
            if (!isHidden() && !isHiddenOrHasHiddenAncestor()) {
                owner.syncSurfaceVisualsOnWindowAttach(force = false)
            }
            return
        }
        lastObservedBackingScale = scale
        lastObservedColorSpace = cs
        surfaceSupport.recoverAfterDisplayOrScaleChange()
        if (isHidden() || isHiddenOrHasHiddenAncestor()) {
            owner.invalidateVisualScaleCache()
        } else {
            owner.syncSurfaceVisualsOnWindowAttach(force = true)
        }
    }

    override fun acceptsFirstMouse(event: NSEvent?): Boolean = true

    override fun mouseDownCanMoveWindow(): Boolean = isWithinOverlayTitleBarNonControlArea(this)

    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        val win = window
        if (win != null && surfaceSupport.activeBackdropFilter != null) {
            surfaceSupport.refreshBackdropUnderlayIfNeeded(force = false)
        }
        if (win != null) {
            owner.syncSurfaceVisualsOnWindowAttach()
            owner.resyncChildZOrderOnWindowAttach()
        }
        if (owner.nativeWidget.attributes["cursor"] != null || owner.nativeWidget.attributes["customCursor"] != null) {
            win?.invalidateCursorRectsForView(this)
        }
    }

    override fun layout() {
        super.layout()
        owner.syncGlassBackdropFrameOnLayout()
        surfaceSupport.refreshBackdropUnderlayFromLayout()
    }

    override fun hitTest(point: CValue<CGPoint>): NSView? {
        if (isHidden() || (alphaValue <= 0.004 && owner.nativeWidget.attributes["pointerEvents"] != "auto")) return null
        val hit = super.hitTest(point)
        if (hit == null) {
            return if (!isClippingOverflow) {
                MacosAppKitDispatch.hitTestOverflowChildren(this, point)
            } else {
                null
            }
        }
        if (hit === this && !isClippingOverflow) {
            MacosAppKitDispatch.hitTestOverflowChildren(this, point)?.let { return it }
        }
        if (owner.nativeWidget.isSelfPointerEventsNone()) {
            if (hit == this || MacosFocusSupport.shouldPassThroughPointerHit(hit, this)) {
                return null
            }
        }
        return hit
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
        interactionController.handleMouseDown(event, buttonIndex = 0)
    }

    override fun mouseDragged(event: NSEvent) {
        interactionController.handleMouseDragged(event, buttonIndex = 0)
    }

    override fun mouseUp(event: NSEvent) {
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
 * macOS AppKit retained [NSView] implementation of [DesktopStyledContainerNativeImpl] supporting
 * gradients, borders, shadows, focus rings, opacity, and all 10 W3C `filter` / `backdrop-filter`
 * operations via [MacosSurfaceLayerSupport].
 */
internal class MacosStyledContainerNativeImpl(
    nativeWidget: MacosViewHandle,
    classPrefix: String = "styled-container",
    tagName: String = "genericui:styled-container"
) : DesktopStyledContainerNativeImpl<MacosViewHandle>(nativeWidget, classPrefix, tagName) {

    private var styledView: MacosStyledContainerView? = null
    private val overflowSupport = MacosOverflowScrollSupport(this)
    private val glassBackdropSupport = MacosGlassBackdropSupport(this)
    private val glassUnderlapHelper = MacosGlassUnderlapHelper(this, tagName)

    internal fun hasWheelListener(): Boolean = onWheelListener != null
    private var lastVisualBoundsX: Int = Int.MIN_VALUE
    private var lastVisualBoundsY: Int = Int.MIN_VALUE
    private var lastVisualBoundsW: Int = -1
    private var lastVisualBoundsH: Int = -1
    private var inUpdateLayerSync: Boolean = false
    private var isResyncingChildZOrder: Boolean = false
    private var lastSyncedChildOrder: List<DesktopBaseNativeImpl<*>> = emptyList()
    private var lastSyncedBackdropCount: Int = -1
    private var lastSyncedBackdropUnderlay: NSView? = null
    private var lastSyncedTintOverlay: NSView? = null
    private var lastSyncedGlassBackdrop: NSView? = null
    private var lastSyncedHasInteractiveSurface: Boolean = false
    private var lastSyncedOverflowUsesScroll: Boolean = false
    private var lastSyncedHierarchyVersion: Long = -1L
    private var zOrderSyncedInLayout: Boolean = false
    private var lastSyncedVisualLayer: CALayer? = null
    private var lastSyncedVisualDarkTheme: Boolean? = null
    private var lastSyncedVisualScale: Double = -1.0

    init {
        val controller = DesktopContainerLayoutController(
            host = this,
            isLayeredHost = "layered" in classPrefix.lowercase() || "layered" in tagName.lowercase()
        )
        controller.onZOrderUpdated = { ordered ->
            zOrderSyncedInLayout = true
            syncSubviewsWithOrder(glassUnderlapHelper.applyUnderlapZOrder(ordered))
        }
        layoutController = controller
        nativeWidget.viewMaterializer = {
            ensureStyledView().also { syncMacosStyledContainerVisuals() }
        }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureStyledView()
            syncMacosStyledContainerVisuals()
        }
    }

    private fun ensureStyledView(): MacosStyledContainerView {
        styledView?.let { existing ->
            if (nativeWidget.nsView == null) nativeWidget.nsView = existing
            return existing
        }
        val view = MacosStyledContainerView(this)
        styledView = view
        nativeWidget.nsView = view
        view.setAlphaValue(nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
        view.setHidden(!nativeWidget.visible)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            view.layer?.hidden = !nativeWidget.visible
        } finally {
            CATransaction.commit()
        }
        view.setToolTip(nativeWidget.tooltipText)
        return view
    }

    private fun syncMacosStyledContainerVisuals(syncChildren: Boolean = true) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { syncMacosStyledContainerVisuals(syncChildren = syncChildren) }
            return
        }
        val view = ensureStyledView()
        lastVisualBoundsX = nativeWidget.bounds.x
        lastVisualBoundsY = nativeWidget.bounds.y
        lastVisualBoundsW = nativeWidget.bounds.width
        lastVisualBoundsH = nativeWidget.bounds.height
        val isDark = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        val resolved = (nativeWidget.attributes["styledContainerVisuals"]
            ?: nativeWidget.attributes["styledVisuals"]) as? StyledVisualSpec
            ?: getStyledVisuals()
        val computed = lastComputedStyle

        val effOpacity = getOpacityInternal().coerceIn(0f, 1f)
        view.setAlphaValue(effOpacity.toDouble())

        val classTokens = getClassTokensSet()
        val clipOverflow = glassBackdropSupport.topUnifiedExtensionPx <= 0.0 && (
            overflowSupport.clipsOverflow() ||
                "overflow-hidden" in classTokens ||
                "gui-layered-container" in classTokens
            )
        view.isClippingOverflow = clipOverflow
        overflowSupport.syncViewConfiguration(view)
        val effBackdrop = nativeWidget.attributes["backdropFilter"] as? CssFilter
        val effForeground = nativeWidget.attributes["cssFilter"] as? CssFilter

        val (bw, bh) = view.bounds.useContents { size.width to size.height }
        val targetW = if (bw > 0.0) bw else nativeWidget.bounds.width.coerceAtLeast(0).toDouble()
        val targetH = if (bh > 0.0) bh else nativeWidget.bounds.height.coerceAtLeast(0).toDouble()
        glassBackdropSupport.syncForHost(view, targetW, targetH)

        view.surfaceSupport.applyStyledVisuals(
            spec = resolved,
            cornerRadii = computed?.borderRadius,
            boxShadow = computed?.boxShadow?.shadows?.firstOrNull(),
            isFocused = isFocusedState(),
            clipOverflow = clipOverflow,
            darkTheme = isDark,
            effectiveBackdropFilter = effBackdrop,
            effectiveForegroundFilter = effForeground
        )
        lastSyncedVisualLayer = view.layer
        lastSyncedVisualDarkTheme = isDark
        lastSyncedVisualScale = view.window?.backingScaleFactor?.coerceAtLeast(1.0) ?: 1.0

        if (syncChildren) {
            val ordered = resolveOrderedChildren()
            val backdropCount = view.surfaceSupport.pinnedBackdropSubviews().size
            val backdropUnderlay = view.surfaceSupport.backdropUnderlayView
            val glassView = glassBackdropSupport.activeBackdropView()
            val hasInteractive = view.interactiveSurfaceView != null
            val childrenChanged = lastSyncedHasInteractiveSurface != hasInteractive ||
                lastSyncedBackdropCount != backdropCount ||
                !isSameObjcObject(lastSyncedBackdropUnderlay, backdropUnderlay) ||
                !isSameObjcObject(lastSyncedGlassBackdrop, glassView) ||
                ordered.size != lastSyncedChildOrder.size ||
                ordered.indices.any { ordered[it] !== lastSyncedChildOrder[it] }
            if (childrenChanged) {
                syncSubviewsWithOrder(ordered)
            }
        }
    }

    internal fun syncGlassBackdropFrameOnLayout() {
        glassBackdropSupport.syncFrame(styledView)
    }

    internal fun setUnifiedTitlebarExtensionPx(extensionPx: Double) {
        val clamped = extensionPx.coerceAtLeast(0.0)
        if (glassBackdropSupport.topUnifiedExtensionPx == clamped) return
        glassBackdropSupport.topUnifiedExtensionPx = clamped
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) syncMacosStyledContainerVisuals(syncChildren = true)
            }
            return
        }
        syncMacosStyledContainerVisuals(syncChildren = true)
    }

    internal fun hasOpaqueSurfaceForGlass(): Boolean {
        if (glassSurfaceStyle != GlassSurfaceStyle.NONE) return true
        if (isHostedInCustomStyleEngine()) {
            val eff = resolveEffectiveStyle() ?: lastComputedStyle
            if (eff?.backgroundColor?.let { it.a > 0 } == true) return true
            if (eff?.backgroundImage?.gradient != null) return true
        }
        val resolved = (nativeWidget.attributes["styledContainerVisuals"]
            ?: nativeWidget.attributes["styledVisuals"]) as? StyledVisualSpec
            ?: getStyledVisuals()
        if (resolved.backgroundColor?.let { it.a > 0 } == true) return true
        if (resolved.backgroundGradient != null) return true
        return false
    }

    override fun setGlassSurfaceAppearance(
        style: GlassSurfaceStyle,
        cornerRadiusPx: Float?,
        isFloatingChrome: Boolean
    ) {
        super.setGlassSurfaceAppearance(style, cornerRadiusPx, isFloatingChrome)
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) syncMacosStyledContainerVisuals(syncChildren = true)
            }
            return
        }
        syncMacosStyledContainerVisuals(syncChildren = true)
    }

    override fun onNativeOverflowPolicySynced(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) {
                    overflowSupport.syncOverflowPolicy(styledView, overflowXState, overflowYState)
                    syncMacosStyledContainerVisuals(syncChildren = true)
                    nativeWidget.requestRetainedRelayout()
                }
            }
            return
        }
        overflowSupport.syncOverflowPolicy(styledView, overflowX, overflowY)
        syncMacosStyledContainerVisuals(syncChildren = true)
        nativeWidget.requestRetainedRelayout()
    }

    override fun onNativeSetScrollPosition(x: Int, y: Int, smooth: Boolean): Boolean =
        overflowSupport.setScrollPosition(styledView, x, y)

    override fun onNativeLayoutOverflowMetricsUpdated(
        viewportWidth: Int,
        viewportHeight: Int,
        contentWidth: Int,
        contentHeight: Int
    ) {
        overflowSupport.updateOverflowMetrics(styledView, viewportWidth, viewportHeight, contentWidth, contentHeight)
    }

    private fun hasBoundsDependentVisualEffects(
        view: MacosStyledContainerView,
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

    private fun resolveOrderedChildren(): List<DesktopBaseNativeImpl<*>> {
        val base = layoutController?.resolveChildrenSortedByZIndex()
            ?: getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
        return glassUnderlapHelper.applyUnderlapZOrder(base)
    }

    private fun buildPinnedBackViews(view: MacosStyledContainerView): List<NSView> {
        val backdropPinned = view.surfaceSupport.pinnedBackdropSubviews()
        val glassView = glassBackdropSupport.activeBackdropView()
        val pinnedBack = ArrayList<NSView>(2 + backdropPinned.size)
        glassView?.let { pinnedBack.add(it) }
        view.interactiveSurfaceView?.let { pinnedBack.add(it) }
        pinnedBack.addAll(backdropPinned)
        return pinnedBack
    }

    internal fun invalidateVisualScaleCache() {
        lastSyncedVisualScale = -1.0
    }

    internal fun syncSurfaceVisualsOnWindowAttach(force: Boolean = false) {
        val view = styledView ?: return
        if (inUpdateLayerSync || isDisposed) return
        val isDark = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        val curScale = view.window?.backingScaleFactor?.coerceAtLeast(1.0) ?: 1.0
        if (!force &&
            view.layer != null &&
            isSameObjcObject(view.layer, lastSyncedVisualLayer) &&
            lastSyncedVisualDarkTheme == isDark &&
            lastSyncedVisualScale == curScale &&
            view.surfaceSupport.isActiveSurfaceHostLayerHealthy()
        ) return
        inUpdateLayerSync = true
        try {
            syncMacosStyledContainerVisuals(syncChildren = false)
        } finally {
            inUpdateLayerSync = false
        }
    }

    internal fun resyncChildZOrderOnWindowAttach() {
        val view = styledView ?: return
        if (!MacosAppKitDispatch.isMainThread() ||
            isDisposed ||
            isResyncingChildZOrder ||
            view.window == null ||
            MacosAppKitDispatch.isSyncingChildHierarchy(view)
        ) return
        isResyncingChildZOrder = true
        try {
            val ordered = resolveOrderedChildren()
            val backdropPinned = view.surfaceSupport.pinnedBackdropSubviews()
            val hasInteractive = view.interactiveSurfaceView != null
            val glassView = glassBackdropSupport.activeBackdropView()
            if (ordered.size <= 1 && backdropPinned.isEmpty() && !hasInteractive && glassView == null && view.subviews.size == ordered.size) {
                return
            }
            val pinnedBack = buildPinnedBackViews(view)
            val childViews = ArrayList<NSView>(ordered.size)
            for (child in ordered) {
                val v = MacosAppKitDispatch.resolveOrCreateChildNsView(child)
                if (v != null) childViews.add(v)
            }
            if (!MacosAppKitDispatch.isChildViewHierarchyInSync(view, childViews, pinnedBack)) {
                syncSubviewsWithOrder(ordered)
            }
        } finally {
            isResyncingChildZOrder = false
        }
    }

    override fun onChildZIndexInvalidated() {
        super.onChildZIndexInvalidated()
        MacosAppKitDispatch.onMainOrDefer {
            lastSyncedChildOrder = emptyList()
            if (!isDisposed && styledView != null) {
                syncSubviewsWithOrder(resolveOrderedChildren())
            }
        }
        nativeWidget.notifyTreeInvalidated(visualOnly = false)
        nativeWidget.requestRetainedRelayout()
    }

    private fun syncSubviewsWithOrder(orderedChildren: List<DesktopBaseNativeImpl<*>>) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) syncSubviewsWithOrder(resolveOrderedChildren())
            }
            return
        }
        val parentView = ensureStyledView()
        val backdropPinned = parentView.surfaceSupport.pinnedBackdropSubviews()
        val glassView = glassBackdropSupport.activeBackdropView()
        val pinnedBack = buildPinnedBackViews(parentView)

        val effectiveOrder = glassUnderlapHelper.applyUnderlapZOrder(orderedChildren)
        val childViews = ArrayList<NSView>(effectiveOrder.size)
        for (child in effectiveOrder) {
            val v = MacosAppKitDispatch.resolveOrCreateChildNsView(child)
            if (v != null) childViews.add(v)
        }
        overflowSupport.syncChildViews(parentView, childViews, pinnedBack)
        lastSyncedChildOrder = effectiveOrder
        lastSyncedBackdropCount = backdropPinned.size
        lastSyncedBackdropUnderlay = parentView.surfaceSupport.backdropUnderlayView
        lastSyncedTintOverlay = parentView.surfaceSupport.tintOverlayView
        lastSyncedGlassBackdrop = glassView
        lastSyncedHasInteractiveSurface = parentView.interactiveSurfaceView != null
        lastSyncedOverflowUsesScroll = overflowSupport.usesScrollView()
        lastSyncedHierarchyVersion = MacosAppKitDispatch.globalViewReparentOrSwapVersion
    }

    override fun onChildAddedNative(childImpl: NativeImpl<*>, index: Int) {
        super.onChildAddedNative(childImpl, index)
        MacosAppKitDispatch.onMainOrDefer {
            lastSyncedChildOrder = emptyList()
            if (!isDisposed && styledView != null) {
                syncSubviewsWithOrder(resolveOrderedChildren())
            }
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        super.onChildRemovedNative(childImpl)
        MacosAppKitDispatch.onMainOrDefer {
            lastSyncedChildOrder = emptyList()
            if (!isDisposed && styledView != null) {
                syncSubviewsWithOrder(resolveOrderedChildren())
            }
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun onChildrenClearedNative() {
        super.onChildrenClearedNative()
        MacosAppKitDispatch.onMainOrDefer {
            lastSyncedChildOrder = emptyList()
            if (!isDisposed && styledView != null) {
                syncSubviewsWithOrder(resolveOrderedChildren())
            }
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        zOrderSyncedInLayout = false
        val wasRealizedBeforeLayout = styledView != null
        val childrenChangedDuringLayout = glassUnderlapHelper.layoutWithGlassUnderlap(width, height, layoutController)
        if (MacosAppKitDispatch.isMainThread()) {
            val wasRealized = wasRealizedBeforeLayout && styledView != null
            val parentView = ensureStyledView()
            glassBackdropSupport.syncForHost(
                parentView,
                width.toDouble().coerceAtLeast(0.0),
                height.toDouble().coerceAtLeast(0.0)
            )
            val ordered = resolveOrderedChildren()
            if (!wasRealized ||
                overflowSupport.currentChildOffsetX() != 0 ||
                overflowSupport.currentChildOffsetY() != 0
            ) {
                for (child in ordered) {
                    val childView = MacosAppKitDispatch.resolveOrCreateChildNsView(child) ?: continue
                    MacosAppKitDispatch.applyFrameAndTransform(
                        view = childView,
                        bounds = overflowSupport.applyChildFrameOffset(child.nativeWidget.bounds),
                        transform = (child.nativeWidget as? MacosViewHandle)?.cssTransform,
                        useAlignmentRectExpansion = child.usesNativeControlAlignmentExpansion(),
                        knownHandle = child.nativeWidget as? MacosViewHandle
                    )
                }
            }
            if (!zOrderSyncedInLayout) {
                val curUnderlay = parentView.surfaceSupport.backdropUnderlayView
                val curTint = parentView.surfaceSupport.tintOverlayView
                val curBackdropCount = (if (curUnderlay != null) 1 else 0) + (if (curTint != null) 1 else 0)
                val glassView = glassBackdropSupport.activeBackdropView()
                val curHierarchyVer = MacosAppKitDispatch.globalViewReparentOrSwapVersion
                val curOverflowScroll = overflowSupport.usesScrollView()
                val curHasInteractive = parentView.interactiveSurfaceView != null
                val fastHierarchyValid = wasRealized &&
                    lastSyncedHierarchyVersion == curHierarchyVer &&
                    lastSyncedOverflowUsesScroll == curOverflowScroll &&
                    lastSyncedHasInteractiveSurface == curHasInteractive &&
                    lastSyncedBackdropCount == curBackdropCount &&
                    isSameObjcObject(lastSyncedBackdropUnderlay, curUnderlay) &&
                    isSameObjcObject(lastSyncedTintOverlay, curTint) &&
                    isSameObjcObject(lastSyncedGlassBackdrop, glassView) &&
                    ordered.size == lastSyncedChildOrder.size &&
                    ordered.indices.all {
                        ordered[it] === lastSyncedChildOrder[it] &&
                            (ordered[it].nativeWidget as? MacosViewHandle)?.nsView != null
                    }
                if (fastHierarchyValid) {
                    overflowSupport.syncViewConfiguration(parentView)
                } else {
                    val pinnedBack = buildPinnedBackViews(parentView)
                    val expectedChildViews = ArrayList<NSView>(ordered.size)
                    for (child in ordered) {
                        val v = MacosAppKitDispatch.resolveOrCreateChildNsView(child)
                        if (v != null) expectedChildViews.add(v)
                    }
                    val needsOrderSync = !wasRealized ||
                        lastSyncedHasInteractiveSurface != curHasInteractive ||
                        lastSyncedBackdropCount != curBackdropCount ||
                        !isSameObjcObject(lastSyncedBackdropUnderlay, curUnderlay) ||
                        !isSameObjcObject(lastSyncedTintOverlay, curTint) ||
                        !isSameObjcObject(lastSyncedGlassBackdrop, glassView) ||
                        ordered.size != lastSyncedChildOrder.size ||
                        ordered.indices.any { ordered[it] !== lastSyncedChildOrder[it] } ||
                        !overflowSupport.isChildViewHierarchyInSync(parentView, expectedChildViews, pinnedBack)
                    if (needsOrderSync) {
                        syncSubviewsWithOrder(ordered)
                    } else {
                        lastSyncedHierarchyVersion = curHierarchyVer
                        lastSyncedOverflowUsesScroll = curOverflowScroll
                        overflowSupport.syncViewConfiguration(parentView)
                    }
                }
            } else {
                overflowSupport.syncViewConfiguration(parentView)
            }
        }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        return layoutController?.measurePreferredSize(maxWidth, maxHeight)
            ?: super.measureIntrinsicSize(maxWidth, maxHeight)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) onNativeBoundsChanged(nativeWidget.bounds)
            }
            return
        }
        val view = ensureStyledView()
        val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
        val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
        MacosAppKitDispatch.applyFrameAndTransform(
            view = view,
            bounds = framed,
            transform = nativeWidget.cssTransform,
            useAlignmentRectExpansion = false,
            knownHandle = nativeWidget
        )
        glassBackdropSupport.syncFrame(view)
        val prevW = lastVisualBoundsW
        val prevH = lastVisualBoundsH
        if (rect.width != prevW || rect.height != prevH) {
            lastVisualBoundsW = rect.width
            lastVisualBoundsH = rect.height
            lastVisualBoundsX = rect.x
            lastVisualBoundsY = rect.y
            if (hasBoundsDependentVisualEffects(view, prevW, prevH, rect.width, rect.height)) {
                syncMacosStyledContainerVisuals(syncChildren = false)
                val curBackdropCount = view.surfaceSupport.pinnedBackdropSubviews().size
                if (!isSameObjcObject(view.surfaceSupport.backdropUnderlayView, lastSyncedBackdropUnderlay) ||
                    curBackdropCount != lastSyncedBackdropCount
                ) {
                    syncSubviewsWithOrder(resolveOrderedChildren())
                }
            }
        } else if (rect.x != lastVisualBoundsX || rect.y != lastVisualBoundsY) {
            lastVisualBoundsX = rect.x
            lastVisualBoundsY = rect.y
            val filter = view.surfaceSupport.activeBackdropFilter
            val hasBackdrop = view.surfaceSupport.pinnedBackdropSubviews().isNotEmpty() ||
                (filter != null && !filter.isNone && filter.hasActiveEffects)
            if (hasBackdrop) {
                view.surfaceSupport.refreshBackdropUnderlayFromLayout()
            }
        }
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            val view = styledView ?: return@onMainOrDefer
            view.setHidden(!visible)
            view.surfaceSupport.syncHostAndSubsurfaceLayerVisibility()
            if (visible && !view.isHiddenOrHasHiddenAncestor()) {
                MacosSurfaceLayerSupport.refreshVisibleDescendantsOnReveal(view)
            }
            nativeWidget.requestRetainedRelayout()
        }
    }

    override fun onNativeEnabledChanged(enabled: Boolean) {
        syncMacosStyledContainerVisuals()
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        MacosAppKitDispatch.onMainOrDefer {
            styledView?.setAlphaValue(opacity.coerceIn(0f, 1f).toDouble())
        }
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            styledView?.setToolTip(tooltip)
        }
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            styledView?.let { v -> v.window?.invalidateCursorRectsForView(v) }
        }
    }

    override fun onNativeZIndexChanged(zIndex: Int) {
        (nativeWidget.parentWidget?.attributes?.get("nativeImpl") as? DesktopBaseContainerNativeImpl<*>)
            ?.onChildZIndexInvalidated()
        nativeWidget.requestRetainedRelayout()
    }

    override fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.cssTransform = transform
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            val view = styledView ?: return@onMainOrDefer
            val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
            val rect = nativeWidget.bounds
            val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
            MacosAppKitDispatch.applyFrameAndTransform(view, framed, nativeWidget.cssTransform, useAlignmentRectExpansion = false, knownHandle = nativeWidget)
        }
    }

    override fun onNativeStyleSynced() {
        syncMacosStyledContainerVisuals()
    }

    override fun onThemeChanged() {
        super.onThemeChanged()
        syncMacosStyledContainerVisuals(syncChildren = false)
        for (child in rawChildImplsSnapshot()) {
            if (!child.isDisposed) {
                child.onThemeChanged()
            }
        }
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        if (name == "backdrop-filter" || name == "backdropFilter") {
            val parsed = CssFilter.parse(value)
            setStyledVisuals(
                getStyledVisuals().copy(
                    backdropBlurPx = parsed?.blur?.resolvePx(),
                    backdropFilter = parsed
                )
            )
        } else if (name == "backdropBlurPx" || name == "data-backdrop-blur-px") {
            val px = value?.trim()?.removeSuffix("px")?.toFloatOrNull()
            val cur = getStyledVisuals()
            val nextBf = cur.backdropFilter?.copy(
                blur = px?.takeIf { it > 0f }?.let { com.nexustools.genericui.style.css.CssLength.px(it) }
            )
            setStyledVisuals(cur.copy(backdropBlurPx = px, backdropFilter = nextBf))
        } else if (name == "filter") {
            val parsed = CssFilter.parse(value)
            setStyledVisuals(getStyledVisuals().copy(filter = parsed))
        } else if (name == "data-style-engine") {
            syncMacosStyledContainerVisuals(syncChildren = true)
        }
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
        val view = styledView
        styledView = null
        glassBackdropSupport.dispose()
        MacosAppKitDispatch.onMainOrDefer {
            overflowSupport.dispose()
            view?.interactiveSurfaceView?.disposeResources()
            view?.surfaceSupport?.clearSurface()
            view?.removeFromSuperview()
        }
        super.dispose()
    }
}
