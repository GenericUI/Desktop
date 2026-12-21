@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.layout.LayoutBackendTarget
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.desktop.dock.DesktopDockWindowNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.desktop.shell.DesktopWindowNativeImpl
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.geometry.Rect
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.Foundation.NSRect
import platform.QuartzCore.CATransaction

internal class MacosWindowSession(
    val windowKey: Long,
    val nsWindow: NSWindow,
    val rootView: MacosWindowRootView,
    val delegate: MacosWindowDelegate,
    val isDialog: Boolean,
    var windowImpl: MacosWindowNativeImpl? = null,
    var dialogImpl: DesktopDialogWindowNativeImpl<*>? = null,
    var dockWindowImpl: DesktopDockWindowNativeImpl<*>? = null,
    var ownerWindowKey: Long? = null,
    var needsRelayout: Boolean = true,
    var needsRedisplay: Boolean = true,
    var needsStageOnlyRedisplay: Boolean = false,
    var isShown: Boolean = false,
    var isClosing: Boolean = false,
    var activeResizeEdge: MacosNativeWindowHost.UndecoratedResizeEdge = MacosNativeWindowHost.UndecoratedResizeEdge.NONE,
    var resizeStartScreenX: Double = 0.0,
    var resizeStartScreenY: Double = 0.0,
    var resizeStartFrame: CValue<NSRect>? = null,
    var activeFullscreen: Boolean = false,
    var preFullscreenWasUndecorated: Boolean = false,
    var lastLaidOutWidth: Int = -1,
    var lastLaidOutHeight: Int = -1,
    var lastMutationVersion: Long = -1L,
    var isSyncingSize: Boolean = false,
    var lastHoverTargetView: NSView? = null,
    var lastDispatchedFocus: Boolean? = null,
    var lastLeftMouseDownEvent: platform.AppKit.NSEvent? = null
) {
    private var rootLayoutController: DesktopContainerLayoutController? = null
    private var layoutHostRef: DesktopBaseContainerNativeImpl<*>? = null
    private var lastStageTopologyVersion: Long = -1L
    var lastChromeSyncMutationVersion: Long = -1L
    var lastChromeFullscreenElement: Any? = null
    var lastChromeUndecorated: Boolean = false
    var lastChromeActiveFullscreen: Boolean = false
    var lastChromeWindowStyleMask: ULong = 0uL
    var pendingPostTransitionRecovery: Boolean = false
    var pendingHideAfterFullscreenExit: Boolean = false
    var lastOverlayHoverDigest: Long = 0L
    var activeKeyDownDispatchEvent: platform.AppKit.NSEvent? = null
    var activeKeyUpDispatchEvent: platform.AppKit.NSEvent? = null
    var activeWindowResizeDragSession: com.nexustools.genericui.event.PointerDragSession? = null
    var lastRootOrderedViews: List<NSView> = emptyList()
    var lastRootPinnedBack: List<NSView> = emptyList()
    val stageViews = mutableListOf<MacosInteractiveSurfaceView>()
    var titleBarView: MacosTitleBarView? = null
    internal var overlayTrafficLightsView: MacosNativeOverlayTrafficLightsView? = null
    internal var titleBarInsetTopPx: Int = 0
    internal var stageViewCollectCountForTest: Int = 0
    internal var attachedUnifiedNavbar: com.nexustools.genericui.macos.impl.MacosNavbarNativeImpl? = null
    internal var attachedUnifiedGlassContainer: MacosStyledContainerNativeImpl? = null
    private var lastAppliedTitleBarGlassOverlayTop: Float = -1f
    val dirtyViewportScrollViews: MutableList<NSView> = mutableListOf()
    var hasNonViewportRedisplay: Boolean = false
    var lastBackdropLayoutMutationVer: Long = -1L

    fun hostContainer(): DesktopBaseContainerNativeImpl<*>? =
        windowImpl ?: dialogImpl ?: dockWindowImpl

    fun currentClientSize(): Pair<Int, Int> =
        rootView.bounds.useContents {
            size.width.toInt().coerceAtLeast(1) to size.height.toInt().coerceAtLeast(1)
        }

    fun layoutWindowTree(
        force: Boolean = false,
        refreshBackdrops: Boolean = true,
        overrideClientSize: Pair<Int, Int>? = null,
        reconcileHover: Boolean = true
    ) {
        val host = hostContainer() ?: return
        MacosNativeWindowHost.syncUnifiedTitleBarChrome(this)
        val (w, h) = overrideClientSize ?: currentClientSize()
        val mutVer = DesktopNativeWidget.globalLayoutMutationVersion
        if (!force &&
            !needsRelayout &&
            lastLaidOutWidth == w &&
            lastLaidOutHeight == h &&
            lastMutationVersion == mutVer
        ) {
            return
        }

        val viewportSizeChanged = lastLaidOutWidth != w || lastLaidOutHeight != h
        host.nativeWidget.attributes["layoutBackendTarget"] = LayoutBackendTarget.MACOS
        (host.nativeWidget as? MacosViewHandle)?.let { handle ->
            handle.nsWindow = nsWindow
            handle.nsView = rootView
        }

        val fsElement = windowImpl?.getFullscreenElement() as? DesktopBaseNativeImpl<*>
        val pinnedBack = mutableListOf<NSView>()

        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            MacosSurfaceLayerSupport.withLayoutBackdropRefreshSuppressed {
                if (fsElement != null) {
                    if (host.nativeWidget.contentOffsetY != 0) {
                        host.nativeWidget.attributes["contentOffsetY"] = 0
                    }
                    lastAppliedTitleBarGlassOverlayTop = 0f
                    rootView.unifiedHeaderView.setHidden(true)
                    rootView.unifiedHeaderHeightPx = 0.0
                    val fsView = MacosAppKitDispatch.resolveOrCreateChildNsView(fsElement)
                    val orderedViews = if (fsView != null) listOf(fsView) else emptyList()
                    if (needsRootHierarchySync(orderedViews, pinnedBack)) {
                        MacosAppKitDispatch.syncChildViewHierarchy(rootView, orderedViews, pinnedBack)
                        lastRootOrderedViews = orderedViews
                        lastRootPinnedBack = pinnedBack
                    }
                    host.setBounds(Rect(0, 0, w, h))
                    fsElement.setBounds(Rect(0, 0, w, h))
                    if (viewportSizeChanged) {
                        refreshViewportTypographyRecursively(fsElement)
                    }
                    if (fsElement is DesktopBaseContainerNativeImpl<*>) {
                        fsElement.layoutChildrenInBounds(w.toFloat(), h.toFloat())
                    }
                    val drainedOverlayRoots = MacosNativeWindowHost.drainPendingOverlayRelayoutRootsForWindow(nsWindow)
                    for (overlayRoot in drainedOverlayRoots) {
                        if (!overlayRoot.isDisposed && overlayRoot.nativeWidget.visible && overlayRoot.isVisible()) {
                            val b = overlayRoot.nativeWidget.bounds
                            if (b.width > 0 && b.height > 0) {
                                overlayRoot.layoutChildrenInBounds(b.width.toFloat(), b.height.toFloat())
                            }
                        }
                    }
                    layoutDirtyIsolatedOverlaySubtrees(fsElement)
                    if (fsView != null) {
                        MacosAppKitDispatch.applyFrameAndTransform(
                            view = fsView,
                            bounds = Rect(0, 0, w, h),
                            transform = (fsElement.nativeWidget as? MacosViewHandle)?.cssTransform,
                            useAlignmentRectExpansion = false,
                            knownHandle = fsElement.nativeWidget as? MacosViewHandle
                        )
                    }
                    rootView.contentRootView = fsView
                } else {
                    val topInset = titleBarInsetTopPx.coerceAtLeast(0)
                    val underlapTitleBar = topInset > 0 &&
                        attachedUnifiedNavbar == null &&
                        MacosCardNativeImpl.isMacos26GlassSupported() &&
                        !host.isHostedInCustomStyleEngine() &&
                        shouldUnderlapGlassTitleBar(host)
                    val appliedOverlayTop = if (underlapTitleBar) topInset.toFloat() else 0f
                    val overlayTopChanged = appliedOverlayTop != lastAppliedTitleBarGlassOverlayTop
                    lastAppliedTitleBarGlassOverlayTop = appliedOverlayTop

                    val nextOffY = if (underlapTitleBar) 0 else topInset
                    if (host.nativeWidget.contentOffsetY != nextOffY) {
                        host.nativeWidget.attributes["contentOffsetY"] = nextOffY
                    }
                    for (child in host.rawChildImplsSnapshot()) {
                        val childImpl = child as? DesktopBaseNativeImpl<*> ?: continue
                        if (childImpl is DesktopWindowNativeImpl<*> ||
                            childImpl is DesktopDialogWindowNativeImpl<*> ||
                            childImpl is DesktopDockWindowNativeImpl<*>
                        ) {
                            continue
                        }
                        if (MacosGlassUnderlapHelper.isScrollableChild(childImpl)) {
                            if (underlapTitleBar || !childImpl.nativeWidget.cachedAutoGlassInsetTop.isNaN()) {
                                MacosGlassUnderlapHelper.setChildScrollAutoInsets(childImpl, appliedOverlayTop, 0f, 0f, 0f)
                            }
                        } else {
                            if (underlapTitleBar) {
                                if (childImpl.nativeWidget.cachedGlassOverlayTop != appliedOverlayTop) {
                                    childImpl.nativeWidget.attributes["appleGlassOverlayTop"] = appliedOverlayTop
                                }
                            } else if (childImpl.nativeWidget.cachedGlassOverlayTop != 0f) {
                                childImpl.nativeWidget.attributes.remove("appleGlassOverlayTop")
                            }
                        }
                    }

                    val contentH = if (underlapTitleBar) h else (h - topInset).coerceAtLeast(1)
                    val controller = ensureRootLayoutController(host)
                    host.setBounds(Rect(0, 0, w, h))
                    if (viewportSizeChanged) {
                        refreshViewportTypographyRecursively(host)
                    }
                    val didLayout = controller.layoutInBounds(w.toFloat(), contentH.toFloat())
                    if (!didLayout && overlayTopChanged) {
                        for (child in host.rawChildImplsSnapshot()) {
                            val childImpl = child as? DesktopBaseContainerNativeImpl<*> ?: continue
                            val cb = childImpl.nativeWidget.bounds
                            childImpl.layoutChildrenInBounds(cb.width.toFloat(), cb.height.toFloat())
                        }
                    }
                    val drainedOverlayRoots = MacosNativeWindowHost.drainPendingOverlayRelayoutRootsForWindow(nsWindow)
                    for (overlayRoot in drainedOverlayRoots) {
                        if (!overlayRoot.isDisposed && overlayRoot.nativeWidget.visible && overlayRoot.isVisible()) {
                            val b = overlayRoot.nativeWidget.bounds
                            if (b.width > 0 && b.height > 0) {
                                overlayRoot.layoutChildrenInBounds(b.width.toFloat(), b.height.toFloat())
                            }
                        }
                    }
                    layoutDirtyIsolatedOverlaySubtrees(host)

                    val orderedImpls = controller.resolveChildrenSortedByZIndex()
                    val orderedViews = ArrayList<NSView>(orderedImpls.size + 2)
                    for (childImpl in orderedImpls) {
                        if (childImpl is DesktopWindowNativeImpl<*> ||
                            childImpl is DesktopDialogWindowNativeImpl<*> ||
                            childImpl is DesktopDockWindowNativeImpl<*>
                        ) {
                            continue
                        }
                        val childView = MacosAppKitDispatch.resolveOrCreateChildNsView(childImpl)
                        if (childView == null || childView is MacosWindowRootView) continue
                        orderedViews.add(childView)
                        val b = childImpl.nativeWidget.bounds
                        val framed = if (topInset > 0 && !underlapTitleBar) {
                            Rect(b.x, b.y + topInset, b.width, b.height)
                        } else {
                            b
                        }
                        MacosAppKitDispatch.applyFrameAndTransform(
                            view = childView,
                            bounds = framed,
                            transform = (childImpl.nativeWidget as? MacosViewHandle)?.cssTransform,
                            useAlignmentRectExpansion = childImpl.usesNativeControlAlignmentExpansion(),
                            knownHandle = childImpl.nativeWidget as? MacosViewHandle
                        )
                    }
                    val unifiedNav = attachedUnifiedNavbar
                    val unifiedGlass = attachedUnifiedGlassContainer
                    val winForInset = windowImpl
                    val effectiveTopInset = if (titleBarView != null && winForInset != null) {
                        val tbInstructions = winForInset.getTitleBarInstructions()
                        MacosNativeWindowHost.resolveCustomTitleBarHeightPx(winForInset, tbInstructions)
                    } else {
                        topInset
                    }
                    val hasUnifiedNavHeader = unifiedNav != null && effectiveTopInset > 0
                    val hasUnifiedGlassHeader = (unifiedNav != null || unifiedGlass != null) && effectiveTopInset > 0
                    if (hasUnifiedNavHeader) {
                        val navBounds = unifiedNav!!.nativeWidget.bounds
                        val navH = (navBounds.y + navBounds.height).coerceAtLeast(44)
                        val headerH = effectiveTopInset + navH
                        val navDarkTheme = MacosAppKitAppearance.isDarkTheme(unifiedNav.nativeWidget)
                        rootView.unifiedHeaderView.setHidden(false)
                        rootView.unifiedHeaderView.updateChromeAppearance(navDarkTheme, w, headerH)
                        rootView.unifiedHeaderHeightPx = headerH.toDouble()
                        pinnedBack.add(0, rootView.unifiedHeaderView)
                    } else {
                        rootView.unifiedHeaderView.setHidden(true)
                        rootView.unifiedHeaderHeightPx = 0.0
                    }
                    if (unifiedGlass != null && effectiveTopInset > 0) {
                        unifiedGlass.setUnifiedTitlebarExtensionPx(effectiveTopInset.toDouble())
                    }
                    titleBarView?.let { tb ->
                        tb.suppressGlassBackdrop = hasUnifiedGlassHeader
                        val win = windowImpl
                        if (win != null) {
                            val tbInstructions = win.getTitleBarInstructions()
                            val barH = MacosNativeWindowHost.resolveCustomTitleBarHeightPx(win, tbInstructions)
                            if (barH != titleBarInsetTopPx) {
                                titleBarInsetTopPx = barH
                            }
                            tb.setFrame(platform.Foundation.NSMakeRect(0.0, 0.0, w.toDouble(), barH.toDouble()))
                            tb.syncAndLayout(win, nsWindow, w, barH, activeFullscreen || win.isFullscreen())
                        }
                        orderedViews.add(tb)
                    }
                    overlayTrafficLightsView?.let { tl ->
                        if (!activeFullscreen) {
                            val isRtl = rootView.userInterfaceLayoutDirection == platform.AppKit.NSUserInterfaceLayoutDirectionRightToLeft
                            tl.updateLayoutForWindowWidth(w.toDouble(), isRtl)
                            orderedViews.add(tl)
                        }
                    }
                    if (needsRootHierarchySync(orderedViews, pinnedBack)) {
                        MacosAppKitDispatch.syncChildViewHierarchy(rootView, orderedViews, pinnedBack)
                        lastRootOrderedViews = orderedViews
                        lastRootPinnedBack = pinnedBack
                    }
                    rootView.contentRootView = orderedViews.firstOrNull()
                }
            }
        } finally {
            CATransaction.commit()
        }

        if (lastStageTopologyVersion != MacosNativeWindowHost.stageTopologyVersion) {
            collectStageViews(rootView)
        }
        lastLaidOutWidth = w
        lastLaidOutHeight = h
        lastMutationVersion = DesktopNativeWidget.globalLayoutMutationVersion
        needsRelayout = false
        val hostWin = nsWindow as? MacosHostWindow
        val inWindowTransition = nsWindow.inLiveResize ||
            hostWin?.isPerformingNativeZoom == true ||
            hostWin?.isTransitioningFullscreen == true ||
            hostWin?.isAnimatingMaximize == true
        if (!inWindowTransition) {
            if (refreshBackdrops) {
                MacosSurfaceLayerSupport.refreshBackdropViewsForWindow(nsWindow, force = false)
                lastBackdropLayoutMutationVer = DesktopNativeWidget.globalLayoutMutationVersion
            }
            if (reconcileHover) {
                rootView.reconcileHoverAtLastKnownPoint()
            }
        }
    }

    private fun shouldUnderlapGlassTitleBar(root: DesktopBaseNativeImpl<*>): Boolean {
        if (root is MacosTabContainerNativeImpl) {
            val active = root.activeTabContentImpl() ?: return false
            if (!active.isVisible() || !active.nativeWidget.visible) return false
            if (active.isFloatingGlassChrome ||
                active.participatesInGlassUnderscroll ||
                MacosGlassUnderlapHelper.isScrollableChild(active)
            ) {
                return true
            }
            return shouldUnderlapGlassTitleBar(active)
        }
        if (root is DesktopBaseContainerNativeImpl<*>) {
            for (child in root.rawChildImplsSnapshot()) {
                val base = child as? DesktopBaseNativeImpl<*> ?: continue
                if (!base.isVisible() || !base.nativeWidget.visible) continue
                if (base is DesktopWindowNativeImpl<*> ||
                    base is DesktopDialogWindowNativeImpl<*> ||
                    base is DesktopDockWindowNativeImpl<*>
                ) {
                    continue
                }
                if (base.isFloatingGlassChrome ||
                    base.participatesInGlassUnderscroll ||
                    MacosGlassUnderlapHelper.isScrollableChild(base)
                ) {
                    return true
                }
                if (shouldUnderlapGlassTitleBar(base)) {
                    return true
                }
            }
        }
        return false
    }

    private fun needsRootHierarchySync(orderedViews: List<NSView>, pinnedBack: List<NSView>): Boolean {
        val isPinnedSame = pinnedBack.size == lastRootPinnedBack.size &&
            pinnedBack.indices.all { isSameObjcObject(pinnedBack[it], lastRootPinnedBack[it]) }
        return !isPinnedSame ||
            orderedViews.size != lastRootOrderedViews.size ||
            orderedViews.indices.any { !isSameObjcObject(orderedViews[it], lastRootOrderedViews[it]) }
    }

    private fun layoutDirtyIsolatedOverlaySubtrees(root: DesktopBaseNativeImpl<*>) {
        if (root.nativeWidget.isInsideIsolatedStageSubtree()) {
            if (root is DesktopBaseContainerNativeImpl<*> && root.nativeWidget.visible && root.isVisible()) {
                val b = root.nativeWidget.bounds
                if (b.width > 0 && b.height > 0) {
                    root.layoutChildrenInBounds(b.width.toFloat(), b.height.toFloat())
                }
            }
            return
        }
        if (root is DesktopBaseContainerNativeImpl<*>) {
            for (child in root.rawChildImplsSnapshot()) {
                if (child is DesktopBaseNativeImpl<*> && child.nativeWidget.visible && child.isVisible()) {
                    layoutDirtyIsolatedOverlaySubtrees(child)
                }
            }
        }
    }

    private fun refreshViewportTypographyRecursively(root: DesktopBaseNativeImpl<*>) {
        val candidates = DesktopNativeWidget.snapshotViewportDependentWidgets()
        if (candidates.isEmpty()) return
        val rootWidget = root.nativeWidget
        for (widget in candidates) {
            if (widget.disposed) continue
            var cur: DesktopNativeWidget? = widget
            var inSubtree = false
            while (cur != null) {
                if (cur === rootWidget) {
                    inSubtree = true
                    break
                }
                cur = cur.parentWidget
            }
            if (!inSubtree) continue
            val impl = widget.cachedNativeImpl as? DesktopBaseNativeImpl<*> ?: continue
            if (impl is com.nexustools.genericui.macos.impl.MacosTextNativeImpl) {
                if (impl.refreshViewportTypographyIfNeeded()) {
                    widget.bumpSubtreeMutationVersion()
                }
            } else if (impl.hasViewportDependencyCached()) {
                val comp = impl.getComponentStyle()
                val sheet = impl.resolveEffectiveStyle()
                val hasVpBox = comp?.padding?.dependsOnViewport() == true ||
                    comp?.paddingTop?.dependsOnViewport() == true ||
                    comp?.paddingRight?.dependsOnViewport() == true ||
                    comp?.paddingBottom?.dependsOnViewport() == true ||
                    comp?.paddingLeft?.dependsOnViewport() == true ||
                    comp?.margin?.dependsOnViewport() == true ||
                    sheet?.padding?.dependsOnViewport() == true ||
                    sheet?.paddingTop?.dependsOnViewport() == true ||
                    sheet?.paddingRight?.dependsOnViewport() == true ||
                    sheet?.paddingBottom?.dependsOnViewport() == true ||
                    sheet?.paddingLeft?.dependsOnViewport() == true ||
                    sheet?.margin?.dependsOnViewport() == true
                if (hasVpBox) {
                    widget.bumpAttrMutationVersion()
                    widget.bumpSubtreeMutationVersion()
                }
            }
        }
    }

    private fun ensureRootLayoutController(host: DesktopBaseContainerNativeImpl<*>): DesktopContainerLayoutController {
        val controller = rootLayoutController?.takeIf { layoutHostRef === host }
            ?: DesktopContainerLayoutController(
                host = host,
                defaultDisplay = CssDisplay.FLEX,
                defaultFlexDirection = FlexDirection.COLUMN
            ).also {
                layoutHostRef = host
                rootLayoutController = it
            }
        val rawChildren = host.rawChildImplsSnapshot()
        val logicalChildren = controller.getLogicalChildren()
        if (logicalChildren.size != rawChildren.size ||
            logicalChildren.indices.any { logicalChildren[it] !== rawChildren[it] }
        ) {
            controller.clearLogicalChildren()
            for (child in rawChildren) {
                controller.addLogicalChild(child)
            }
        }
        return controller
    }

    private fun collectStageViews(parent: NSView) {
        stageViewCollectCountForTest++
        stageViews.clear()
        fun walk(v: NSView) {
            if (v is MacosInteractiveSurfaceView) {
                stageViews.add(v)
            }
            for (sub in v.subviews) {
                if (sub is NSView) walk(sub)
            }
        }
        walk(parent)
        lastStageTopologyVersion = MacosNativeWindowHost.stageTopologyVersion
        MacosNativeWindowHost.syncHostVBlankWatcher()
    }

    internal fun ensureStageViewsUpToDate(): List<MacosInteractiveSurfaceView> {
        if (lastStageTopologyVersion != MacosNativeWindowHost.stageTopologyVersion) {
            collectStageViews(rootView)
        }
        return stageViews
    }

    fun presentStageSurfaces(forceRefresh: Boolean = false, refreshBackdrops: Boolean = true): Boolean {
        ensureStageViewsUpToDate()
        var updated = false
        for (stage in stageViews) {
            if (stage.presentLatestFrame(forceRefresh = forceRefresh)) {
                updated = true
            }
        }
        if (refreshBackdrops && (updated || forceRefresh)) {
            MacosSurfaceLayerSupport.refreshBackdropForSurfaceFrameIfIntersecting(nsWindow, stageViews)
        }
        return updated
    }
}

internal fun DesktopBaseNativeImpl<*>.usesNativeControlAlignmentExpansion(): Boolean =
    (nativeWidget.attributes["usesAppKitAlignmentRect"] as? Boolean) == true
