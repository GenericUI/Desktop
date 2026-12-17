@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.desktop.widget.DesktopContainerNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.ui.GlassSurfaceStyle
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.style.transition.CssTransitionSpec
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSView
import platform.Foundation.NSMakeRect
import platform.QuartzCore.CALayer
import kotlin.math.roundToInt

/**
 * macOS AppKit retained [NSView] implementation of [DesktopContainerNativeImpl].
 */
open class MacosContainerNativeImpl(
    nativeWidget: MacosViewHandle,
    classPrefix: String = "container",
    private val containerTagName: String = "div",
    private val bindsContainerViewAsRootNsView: Boolean = true
) : DesktopContainerNativeImpl<MacosViewHandle>(nativeWidget, classPrefix, containerTagName) {

    internal var containerView: MacosContainerView? = null
        private set

    protected val overflowSupport = MacosOverflowScrollSupport(this)

    internal fun hasWheelListener(): Boolean = onWheelListener != null
    private var lastVisualBoundsW: Int = -1
    private var lastVisualBoundsH: Int = -1
    private var inUpdateLayerSync: Boolean = false
    private var isResyncingChildZOrder: Boolean = false
    private var hasActiveSemanticSurface: Boolean = false
    private var lastSemanticSpec: com.nexustools.genericui.system.style.SemanticSurfacePaintSpec? = null
    private var lastSemanticClipOverflow: Boolean = false
    private var lastSyncedChildOrder: List<DesktopBaseNativeImpl<*>> = emptyList()
    private var lastSyncedBackdropCount: Int = -1
    private var lastSyncedBackdropUnderlay: NSView? = null
    private var lastSyncedTintOverlay: NSView? = null
    private var lastSyncedHasInteractiveSurface: Boolean = false
    private var lastSyncedOverflowUsesScroll: Boolean = false
    private var lastSyncedHierarchyVersion: Long = -1L
    private var zOrderSyncedInLayout: Boolean = false
    private var lastSyncedVisualLayer: CALayer? = null
    private var lastSyncedVisualDarkTheme: Boolean? = null
    private var lastSyncedGlassBackdrop: NSView? = null
    private var lastInteractiveSurfaceRef: MacosInteractiveSurfaceView? = null
    private var lastInteractiveSurfaceW: Double = -1.0
    private var lastInteractiveSurfaceH: Double = -1.0
    private val glassBackdropSupport = MacosGlassBackdropSupport(this)
    private val glassUnderlapHelper = MacosGlassUnderlapHelper(this, containerTagName)

    internal fun syncInteractiveSurfaceFrameIfNeeded(surface: MacosInteractiveSurfaceView?, w: Double, h: Double) {
        if (surface == null) {
            lastInteractiveSurfaceRef = null
            lastInteractiveSurfaceW = -1.0
            lastInteractiveSurfaceH = -1.0
            return
        }
        val clampedW = w.coerceAtLeast(0.0)
        val clampedH = h.coerceAtLeast(0.0)
        if (isSameObjcObject(lastInteractiveSurfaceRef, surface) &&
            lastInteractiveSurfaceW == clampedW &&
            lastInteractiveSurfaceH == clampedH
        ) {
            return
        }
        surface.setFrame(NSMakeRect(0.0, 0.0, clampedW, clampedH))
        lastInteractiveSurfaceRef = surface
        lastInteractiveSurfaceW = clampedW
        lastInteractiveSurfaceH = clampedH
    }

    init {
        val lowerTag = containerTagName.lowercase()
        val lowerPrefix = classPrefix.lowercase()
        val defaultDir = when {
            "hstack" in lowerTag -> FlexDirection.ROW
            "vstack" in lowerTag -> FlexDirection.COLUMN
            else -> null
        }
        val layered = "layered" in lowerTag || "layered" in lowerPrefix
        val controller = DesktopContainerLayoutController(
            host = this,
            defaultFlexDirection = defaultDir,
            isLayeredHost = layered
        )
        controller.onZOrderUpdated = { ordered ->
            zOrderSyncedInLayout = true
            syncSubviewsWithOrder(applyGlassUnderlapZOrder(ordered))
        }
        layoutController = controller
        if (bindsContainerViewAsRootNsView) {
            nativeWidget.viewMaterializer = { ensureContainerView() }
            if (MacosAppKitDispatch.isMainThread()) {
                ensureContainerView()
            }
        }
    }

    protected open fun activeHostView(): NSView? = containerView

    internal fun ensureContainerView(): MacosContainerView {
        containerView?.let { existing ->
            if (bindsContainerViewAsRootNsView && nativeWidget.nsView == null) {
                nativeWidget.nsView = existing
            }
            return existing
        }
        val view = MacosContainerView(this)
        containerView = view
        if (bindsContainerViewAsRootNsView) {
            nativeWidget.nsView = view
            view.setHidden(!nativeWidget.visible)
            view.setAlphaValue(nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
            view.setToolTip(nativeWidget.tooltipText)
            syncSemanticSurfaceAppearance()
        }
        syncInteractiveSurfaceAttachment()
        return view
    }

    protected open fun syncMacosContainerAppearance() {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { syncMacosContainerAppearance() }
            return
        }
        val view = ensureContainerView()
        syncSemanticSurfaceAppearance()
        syncInteractiveSurfaceAttachment()
        val ordered = resolveOrderedChildren()
        val backdropCount = view.surfaceSupport.pinnedBackdropSubviews().size
        val glassView = glassBackdropSupport.activeBackdropView()
        val hasInteractive = view.interactiveSurfaceView != null
        val childrenChanged = lastSyncedHasInteractiveSurface != hasInteractive ||
            lastSyncedBackdropCount != backdropCount ||
            !isSameObjcObject(lastSyncedGlassBackdrop, glassView) ||
            ordered.size != lastSyncedChildOrder.size ||
            ordered.indices.any { ordered[it] !== lastSyncedChildOrder[it] }
        if (childrenChanged) {
            syncSubviewsWithOrder(ordered)
        }
    }

    internal open fun syncContainerSurfaceVisuals(
        view: MacosContainerView,
        darkTheme: Boolean,
        clipOverflow: Boolean
    ) {
        val semanticSpec = resolveSemanticSurfaceSpec(darkTheme)
        lastSemanticSpec = semanticSpec
        lastSemanticClipOverflow = clipOverflow
        if (isHostedInCustomStyleEngine()) {
            val effectiveStyle = resolveEffectiveStyle() ?: lastComputedStyle
            val cssSpec = StyledVisualSpec.fromComponentAndComputed(
                componentStyle = getComponentStyle(),
                computedStyle = effectiveStyle,
                snapshot = styleSnapshot,
                darkTheme = darkTheme
            )
            val mergedSpec = if (semanticSpec != null) {
                val baseSpec = semanticSpec.toStyledVisualSpec(includePadding = false)
                cssSpec.copy(
                    backgroundColor = cssSpec.backgroundColor ?: baseSpec.backgroundColor,
                    backgroundGradient = cssSpec.backgroundGradient ?: baseSpec.backgroundGradient,
                    textColor = cssSpec.textColor ?: baseSpec.textColor,
                    borderColor = cssSpec.borderColor ?: baseSpec.borderColor,
                    borderWidthPx = cssSpec.borderWidthPx ?: baseSpec.borderWidthPx,
                    borderStyle = cssSpec.borderStyle ?: baseSpec.borderStyle,
                    borderRadiusPx = cssSpec.borderRadiusPx ?: baseSpec.borderRadiusPx,
                    boxShadowColor = cssSpec.boxShadowColor ?: baseSpec.boxShadowColor,
                    boxShadowBlurPx = cssSpec.boxShadowBlurPx ?: baseSpec.boxShadowBlurPx
                )
            } else {
                cssSpec
            }
            view.surfaceSupport.applyStyledVisuals(
                spec = mergedSpec,
                cornerRadii = effectiveStyle?.borderRadius,
                boxShadow = effectiveStyle?.boxShadow?.shadows?.firstOrNull(),
                isFocused = isFocusedState(),
                clipOverflow = clipOverflow,
                darkTheme = darkTheme,
                effectiveBackdropFilter = (nativeWidget.attributes["backdropFilter"] as? CssFilter)
                    ?: mergedSpec.backdropFilter,
                effectiveForegroundFilter = (nativeWidget.attributes["cssFilter"] as? CssFilter)
                    ?: mergedSpec.filter
            )
            hasActiveSemanticSurface = true
        } else {
            view.surfaceSupport.applySemanticSurface(semanticSpec, clipOverflow = clipOverflow)
            hasActiveSemanticSurface = semanticSpec != null || view.surfaceSupport.hasActiveSurfaceSpec
        }
    }

    protected fun syncSemanticSurfaceAppearance() {
        val view = containerView ?: return
        lastVisualBoundsW = nativeWidget.bounds.width
        lastVisualBoundsH = nativeWidget.bounds.height
        val darkTheme = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        val classTokens = getClassTokensSet()
        val clipOverflow = overflowSupport.clipsOverflow() ||
            "overflow-hidden" in classTokens ||
            "gui-layered-container" in classTokens
        view.isClippingOverflow = clipOverflow
        overflowSupport.syncViewConfiguration(view)
        if (this !is MacosCardNativeImpl) {
            val (bw, bh) = view.bounds.useContents { size.width to size.height }
            val targetW = if (bw > 0.0) bw else nativeWidget.bounds.width.coerceAtLeast(0).toDouble()
            val targetH = if (bh > 0.0) bh else nativeWidget.bounds.height.coerceAtLeast(0).toDouble()
            glassBackdropSupport.syncForHost(view, targetW, targetH)
        }
        syncContainerSurfaceVisuals(view, darkTheme, clipOverflow)
        lastSyncedVisualLayer = view.layer
        lastSyncedVisualDarkTheme = darkTheme
    }

    internal fun syncGlassBackdropFrameOnLayout() {
        if (this is MacosCardNativeImpl) return
        glassBackdropSupport.syncFrame(containerView)
    }

    override fun setGlassSurfaceAppearance(
        style: GlassSurfaceStyle,
        cornerRadiusPx: Float?,
        isFloatingChrome: Boolean
    ) {
        super.setGlassSurfaceAppearance(style, cornerRadiusPx, isFloatingChrome)
        if (this is MacosCardNativeImpl) return
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) syncMacosContainerAppearance()
            }
            return
        }
        syncMacosContainerAppearance()
    }

    override fun onNativeOverflowPolicySynced(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) {
                    overflowSupport.syncOverflowPolicy(containerView, overflowXState, overflowYState)
                    syncSemanticSurfaceAppearance()
                    nativeWidget.requestRetainedRelayout()
                }
            }
            return
        }
        overflowSupport.syncOverflowPolicy(containerView, overflowX, overflowY)
        syncSemanticSurfaceAppearance()
        nativeWidget.requestRetainedRelayout()
    }

    override fun onNativeSetScrollPosition(x: Int, y: Int, smooth: Boolean): Boolean =
        overflowSupport.setScrollPosition(containerView, x, y)

    override fun onNativeLayoutOverflowMetricsUpdated(
        viewportWidth: Int,
        viewportHeight: Int,
        contentWidth: Int,
        contentHeight: Int
    ) {
        overflowSupport.updateOverflowMetrics(containerView, viewportWidth, viewportHeight, contentWidth, contentHeight)
    }

    private fun syncInteractiveSurfaceAttachment() {
        val view = containerView ?: return
        val hasSpec = nativeWidget.interactiveSurfaceSpec != null
        if (hasSpec) {
            val createdNow = view.interactiveSurfaceView == null
            if (createdNow) {
                view.interactiveSurfaceView = MacosInteractiveSurfaceView(this)
            }
            val sv = view.interactiveSurfaceView!!
            view.bounds.useContents {
                sv.setFrame(NSMakeRect(0.0, 0.0, size.width, size.height))
            }
            if (createdNow) {
                MacosNativeWindowHost.stageTopologyVersion++
                syncSubviewsWithOrder(
                    layoutController?.resolveChildrenSortedByZIndex()
                        ?: getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
                )
            }
        } else if (view.interactiveSurfaceView != null) {
            view.interactiveSurfaceView?.let { sv ->
                sv.disposeResources()
                sv.removeFromSuperview()
                view.interactiveSurfaceView = null
            }
            MacosNativeWindowHost.stageTopologyVersion++
        }
    }

    private fun resolveOrderedChildren(): List<DesktopBaseNativeImpl<*>> {
        val base = layoutController?.resolveChildrenSortedByZIndex()
            ?: getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>()
        return applyGlassUnderlapZOrder(base)
    }

    internal fun hasSemanticOrCustomSurface(): Boolean {
        if (this is MacosCardNativeImpl) return true
        if (hasActiveSemanticSurface || lastSemanticSpec != null) return true
        val view = containerView
        if (view != null && view.surfaceSupport.hasActiveSurfaceSpec) return true
        if (isHostedInCustomStyleEngine()) {
            val eff = resolveEffectiveStyle() ?: lastComputedStyle
            if (eff?.backgroundColor != null || eff?.backgroundImage != null || eff?.borderColor != null) return true
        }
        return false
    }

    private fun applyGlassUnderlapZOrder(ordered: List<DesktopBaseNativeImpl<*>>): List<DesktopBaseNativeImpl<*>> =
        glassUnderlapHelper.applyUnderlapZOrder(ordered)

    private fun buildPinnedBackViews(view: MacosContainerView): List<NSView> {
        val backdropPinned = view.surfaceSupport.pinnedBackdropSubviews()
        val glassView = glassBackdropSupport.activeBackdropView()
        val pinnedBack = ArrayList<NSView>(2 + backdropPinned.size)
        glassView?.let { pinnedBack.add(it) }
        view.interactiveSurfaceView?.let { pinnedBack.add(it) }
        pinnedBack.addAll(backdropPinned)
        return pinnedBack
    }

    internal fun syncSurfaceVisualsOnWindowAttach() {
        val view = containerView ?: return
        if (inUpdateLayerSync || isDisposed) return
        val darkTheme = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        if (view.layer != null && isSameObjcObject(view.layer, lastSyncedVisualLayer) && lastSyncedVisualDarkTheme == darkTheme) return
        inUpdateLayerSync = true
        try {
            syncSemanticSurfaceAppearance()
        } finally {
            inUpdateLayerSync = false
        }
    }

    internal fun resyncChildZOrderOnWindowAttach() {
        val view = containerView ?: return
        if (!MacosAppKitDispatch.isMainThread() ||
            isDisposed ||
            isResyncingChildZOrder ||
            view.window == null ||
            MacosAppKitDispatch.isSyncingChildHierarchy(view)
        ) return
        isResyncingChildZOrder = true
        try {
            val curUnderlay = view.surfaceSupport.backdropUnderlayView
            val curTint = view.surfaceSupport.tintOverlayView
            val curBackdropCount = (if (curUnderlay != null) 1 else 0) + (if (curTint != null) 1 else 0)
            val glassView = glassBackdropSupport.activeBackdropView()
            if (view.layer != null &&
                isSameObjcObject(view.layer, lastSyncedVisualLayer) &&
                lastSyncedHierarchyVersion == MacosAppKitDispatch.globalViewReparentOrSwapVersion &&
                lastSyncedOverflowUsesScroll == overflowSupport.usesScrollView() &&
                lastSyncedHasInteractiveSurface == (view.interactiveSurfaceView != null) &&
                lastSyncedBackdropCount == curBackdropCount &&
                isSameObjcObject(lastSyncedBackdropUnderlay, curUnderlay) &&
                isSameObjcObject(lastSyncedTintOverlay, curTint) &&
                isSameObjcObject(lastSyncedGlassBackdrop, glassView)
            ) {
                return
            }
            val ordered = resolveOrderedChildren()
            val backdropPinned = view.surfaceSupport.pinnedBackdropSubviews()
            val hasInteractive = view.interactiveSurfaceView != null
            if (ordered.size <= 1 && backdropPinned.isEmpty() && !hasInteractive && glassView == null && view.subviews.size == ordered.size) {
                return
            }
            val pinnedBack = buildPinnedBackViews(view)
            val childViews = ArrayList<NSView>(ordered.size)
            for (child in ordered) {
                val childView = MacosAppKitDispatch.resolveOrCreateChildNsView(child)
                if (childView != null) childViews.add(childView)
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
            if (!isDisposed && containerView != null) {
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
        val parentView = ensureContainerView()
        val backdropPinned = parentView.surfaceSupport.pinnedBackdropSubviews()
        val glassView = glassBackdropSupport.activeBackdropView()
        val pinnedBack = buildPinnedBackViews(parentView)

        val effectiveOrder = applyGlassUnderlapZOrder(orderedChildren)
        val childViews = ArrayList<NSView>(effectiveOrder.size)
        for (child in effectiveOrder) {
            val childView = MacosAppKitDispatch.resolveOrCreateChildNsView(child)
            if (childView != null) {
                childViews.add(childView)
            }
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
            if (!isDisposed && containerView != null) {
                syncSubviewsWithOrder(resolveOrderedChildren())
            }
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun onChildRemovedNative(childImpl: NativeImpl<*>) {
        super.onChildRemovedNative(childImpl)
        MacosAppKitDispatch.onMainOrDefer {
            lastSyncedChildOrder = emptyList()
            if (!isDisposed && containerView != null) {
                syncSubviewsWithOrder(resolveOrderedChildren())
            }
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun onChildrenClearedNative() {
        super.onChildrenClearedNative()
        MacosAppKitDispatch.onMainOrDefer {
            lastSyncedChildOrder = emptyList()
            if (!isDisposed && containerView != null) {
                syncSubviewsWithOrder(resolveOrderedChildren())
            }
        }
        nativeWidget.requestRetainedRelayout()
    }

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        zOrderSyncedInLayout = false
        val wasRealizedBeforeLayout = containerView != null
        val childrenChangedDuringLayout = glassUnderlapHelper.layoutWithGlassUnderlap(width, height, layoutController)
        if (MacosAppKitDispatch.isMainThread()) {
            val wasRealized = wasRealizedBeforeLayout && containerView != null
            val view = ensureContainerView()
            if (this !is MacosCardNativeImpl) {
                glassBackdropSupport.syncForHost(
                    view,
                    width.toDouble().coerceAtLeast(0.0),
                    height.toDouble().coerceAtLeast(0.0)
                )
            }
            val surfaceAttachmentChanged = (view.interactiveSurfaceView != null) != (nativeWidget.interactiveSurfaceSpec != null)
            if (surfaceAttachmentChanged || childrenChangedDuringLayout || !wasRealized) {
                syncInteractiveSurfaceAttachment()
            }
            val ordered = resolveOrderedChildren()
            val needsChildFrameSync = !wasRealized ||
                surfaceAttachmentChanged ||
                overflowSupport.currentChildOffsetX() != 0 ||
                overflowSupport.currentChildOffsetY() != 0
            if (needsChildFrameSync) {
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
            if (view.interactiveSurfaceView != null) {
                syncInteractiveSurfaceFrameIfNeeded(
                    view.interactiveSurfaceView,
                    width.toDouble(),
                    height.toDouble()
                )
            }
            if (!zOrderSyncedInLayout) {
                val curUnderlay = view.surfaceSupport.backdropUnderlayView
                val curTint = view.surfaceSupport.tintOverlayView
                val curBackdropCount = (if (curUnderlay != null) 1 else 0) + (if (curTint != null) 1 else 0)
                val glassView = glassBackdropSupport.activeBackdropView()
                val curHierarchyVer = MacosAppKitDispatch.globalViewReparentOrSwapVersion
                val curOverflowScroll = overflowSupport.usesScrollView()
                val curHasInteractive = view.interactiveSurfaceView != null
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
                    overflowSupport.syncViewConfiguration(view)
                } else {
                    val pinnedBack = buildPinnedBackViews(view)
                    val expectedChildViews = ArrayList<NSView>(ordered.size)
                    for (child in ordered) {
                        val cv = MacosAppKitDispatch.resolveOrCreateChildNsView(child)
                        if (cv != null) expectedChildViews.add(cv)
                    }
                    val needsOrderSync = !wasRealized ||
                        lastSyncedHasInteractiveSurface != curHasInteractive ||
                        lastSyncedBackdropCount != curBackdropCount ||
                        !isSameObjcObject(lastSyncedBackdropUnderlay, curUnderlay) ||
                        !isSameObjcObject(lastSyncedTintOverlay, curTint) ||
                        !isSameObjcObject(lastSyncedGlassBackdrop, glassView) ||
                        ordered.size != lastSyncedChildOrder.size ||
                        ordered.indices.any { ordered[it] !== lastSyncedChildOrder[it] } ||
                        !overflowSupport.isChildViewHierarchyInSync(view, expectedChildViews, pinnedBack)
                    if (needsOrderSync) {
                        syncSubviewsWithOrder(ordered)
                    } else {
                        lastSyncedHierarchyVersion = curHierarchyVer
                        lastSyncedOverflowUsesScroll = curOverflowScroll
                        overflowSupport.syncViewConfiguration(view)
                    }
                }
            } else {
                overflowSupport.syncViewConfiguration(view)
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
        val view = ensureContainerView()
        if (view.interactiveSurfaceView != null || nativeWidget.interactiveSurfaceSpec != null) {
            syncInteractiveSurfaceAttachment()
        }
        val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
        val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
        MacosAppKitDispatch.applyFrameAndTransform(
            view = view,
            bounds = framed,
            transform = nativeWidget.cssTransform,
            useAlignmentRectExpansion = false,
            knownHandle = nativeWidget
        )
        syncInteractiveSurfaceFrameIfNeeded(
            view.interactiveSurfaceView,
            rect.width.toDouble(),
            rect.height.toDouble()
        )
        if (this !is MacosCardNativeImpl) {
            glassBackdropSupport.syncFrame(view)
        }
        val prevW = lastVisualBoundsW
        val prevH = lastVisualBoundsH
        if (rect.width != prevW || rect.height != prevH) {
            lastVisualBoundsW = rect.width
            lastVisualBoundsH = rect.height
            if (hasActiveSemanticSurface && view.surfaceSupport.hasBoundsDependentVisuals(prevW, prevH, rect.width, rect.height)) {
                syncSemanticSurfaceAppearance()
            }
        }
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            val hostView = activeHostView() ?: return@onMainOrDefer
            val contentView = containerView
            hostView.setHidden(!visible)
            contentView?.surfaceSupport?.syncHostAndSubsurfaceLayerVisibility()
            if (visible && !hostView.isHiddenOrHasHiddenAncestor()) {
                MacosSurfaceLayerSupport.refreshVisibleDescendantsOnReveal(hostView)
            }
            nativeWidget.requestRetainedRelayout()
        }
    }

    override fun onNativeEnabledChanged(enabled: Boolean) {
        syncMacosContainerAppearance()
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        MacosAppKitDispatch.onMainOrDefer {
            activeHostView()?.setAlphaValue(opacity.coerceIn(0f, 1f).toDouble())
        }
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        MacosAppKitDispatch.onMainOrDefer {
            activeHostView()?.setToolTip(tooltip)
        }
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        MacosAppKitDispatch.onMainOrDefer {
            activeHostView()?.let { v ->
                v.window?.invalidateCursorRectsForView(v)
            }
        }
    }

    override fun onNativePointerEventsChanged(pointerEventsNone: Boolean) {
        // Handled dynamically in MacosContainerView.hitTest
    }

    override fun onNativeZIndexChanged(zIndex: Int) {
        (nativeWidget.parentWidget?.attributes?.get("nativeImpl") as? DesktopBaseContainerNativeImpl<*>)
            ?.onChildZIndexInvalidated()
        nativeWidget.requestRetainedRelayout()
    }

    override fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.cssTransform = transform
        MacosAppKitDispatch.onMainOrDefer {
            val view = activeHostView() ?: return@onMainOrDefer
            val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
            val rect = nativeWidget.bounds
            val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
            MacosAppKitDispatch.applyFrameAndTransform(
                view = view,
                bounds = framed,
                transform = transform,
                useAlignmentRectExpansion = false,
                knownHandle = nativeWidget
            )
        }
    }

    override fun onNativeStyleSynced() {
        syncMacosContainerAppearance()
    }

    override fun onThemeChanged() {
        super.onThemeChanged()
        syncMacosContainerAppearance()
        for (child in rawChildImplsSnapshot()) {
            if (!child.isDisposed) {
                child.onThemeChanged()
            }
        }
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        if (name == "class" || name == "role" || name == "componentRole" || name == "tagName" || name == "data-style-engine") {
            syncMacosContainerAppearance()
        }
    }

    override fun applyComponentBootstrap(bootstrap: ComponentBootstrap) {
        super.applyComponentBootstrap(bootstrap)
        syncMacosContainerAppearance()
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super.applyComponentStyle(style)
        syncMacosContainerAppearance()
    }

    override fun applyComputedStyle(style: ComputedStyle) {
        super.applyComputedStyle(style)
        syncMacosContainerAppearance()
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
        val view = containerView
        containerView = null
        lastInteractiveSurfaceRef = null
        lastInteractiveSurfaceW = -1.0
        lastInteractiveSurfaceH = -1.0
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
