@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.tabs.TabBarStyle
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopTabContainerNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopTabNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.macos.impl.MacosTabNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.StyledVisualSpec
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Job
import platform.AppKit.NSBezelStylePush
import platform.AppKit.NSButton
import platform.AppKit.NSCompositingOperation
import platform.AppKit.NSEvent
import platform.AppKit.NSFont
import platform.AppKit.NSFontWeightMedium
import platform.AppKit.NSFontWeightRegular
import platform.AppKit.NSGlassEffectView
import platform.AppKit.NSGlassEffectViewStyle
import platform.AppKit.NSImage
import platform.AppKit.NSLineBreakByTruncatingTail
import platform.AppKit.NSTextAlignmentCenter
import platform.AppKit.NSTextAlignmentLeft
import platform.AppKit.NSView
import platform.AppKit.drawInRect
import platform.AppKit.size
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect

internal class MacosTabHeaderCellView(
    private val index: Int,
    private val tabImpl: DesktopTabNativeImpl<*>?,
    private val title: String,
    private var isSelected: Boolean,
    private val style: TabBarStyle,
    private var darkTheme: Boolean,
    private val onSelect: (Int) -> Unit,
    private val onClose: (Int) -> Unit,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 120.0, 34.0)
) : NSView(frameRect) {

    private val surface = MacosSurfaceLayerSupport(this)
    private val foregroundView = MacosForegroundDrawView({ drawForeground() })
    private var closeButton: NSButton? = null
    private var asyncIconLoadJob: Job? = null
    private var asyncLoadingSpec: String? = null
    private var asyncLoadedBuffer: ImageBuffer? = null
    private val closeTarget = MacosControlActionTarget {
        tabImpl?.onCloseClickedListener?.invoke() ?: onClose(index)
    }

    init {
        setWantsLayer(true)
        addSubview(foregroundView)
        if (tabImpl?.closableVal == true && !tabImpl.pinnedVal) {
            val cb = NSButton.buttonWithTitle("×", target = closeTarget, action = closeTarget.actionSelector).apply {
                setBordered(false)
                setBezelStyle(NSBezelStylePush)
            }
            closeButton = cb
            addSubview(cb)
        }
        val customView = (tabImpl?.customHeaderImpl as? DesktopBaseNativeImpl<*>)?.let {
            MacosAppKitDispatch.resolveOrCreateChildNsView(it)
        } ?: (tabImpl?.customHeaderImpl?.nativeWidget as? MacosViewHandle)?.ensureNsViewOnMain()
        if (customView != null) {
            if (customView.superview != null) customView.removeFromSuperview()
            addSubview(customView)
        }
        updateSurface()
    }

    override fun isFlipped(): Boolean = true

    override fun setFrame(frame: CValue<NSRect>) {
        super.setFrame(frame)
        layoutParts()
        setNeedsDisplay(true)
    }

    override fun layout() {
        super.layout()
        layoutParts()
    }

    override fun mouseUp(event: NSEvent) {
        onSelect(index)
    }

    private fun layoutParts() {
        val (w, h) = bounds.useContents { size.width to size.height }
        val cb = closeButton
        if (cb != null) {
            val cSize = 18.0
            cb.setFrame(CGRectMake((w - cSize - 6.0).coerceAtLeast(0.0), ((h - cSize) * 0.5).coerceAtLeast(0.0), cSize, cSize))
        }
        val customView = (tabImpl?.customHeaderImpl as? DesktopBaseNativeImpl<*>)?.let {
            MacosAppKitDispatch.resolveOrCreateChildNsView(it)
        } ?: (tabImpl?.customHeaderImpl?.nativeWidget as? MacosViewHandle)?.ensureNsViewOnMain()
        if (customView != null) {
            val rightReserve = if (cb != null) 26.0 else 0.0
            customView.setFrame(CGRectMake(4.0, 2.0, (w - rightReserve - 8.0).coerceAtLeast(0.0), (h - 4.0).coerceAtLeast(0.0)))
        }
        foregroundView.setFrame(bounds)
    }

    fun updateSelectionAndTheme(selected: Boolean, dark: Boolean) {
        if (isSelected == selected && darkTheme == dark) return
        isSelected = selected
        darkTheme = dark
        updateSurface()
    }

    private fun updateSurface() {
        val accent = BootstrapColorPalette.resolveColor(BootstrapType.PRIMARY, darkTheme)
        val bg = when {
            isSelected && style == TabBarStyle.PILLS -> accent
            isSelected -> if (darkTheme) RgbaColor(54, 56, 66, 255) else RgbaColor(255, 255, 255, 255)
            else -> null
        }
        val border = if (isSelected && style != TabBarStyle.PILLS) {
            if (darkTheme) RgbaColor(82, 86, 98, 255) else RgbaColor(200, 204, 214, 255)
        } else null
        surface.applyStyledVisuals(
            spec = StyledVisualSpec(
                backgroundColor = bg,
                borderColor = border,
                borderWidthPx = if (border != null) 1f else 0f,
                borderStyle = if (border != null) CssBorderStyle.SOLID else CssBorderStyle.NONE,
                borderRadiusPx = if (style == TabBarStyle.PILLS) 8f else 6f
            ),
            cornerRadii = null,
            boxShadow = null,
            isFocused = false,
            clipOverflow = true,
            darkTheme = darkTheme,
            effectiveBackdropFilter = null,
            effectiveForegroundFilter = null
        )
        if (tabImpl?.customHeaderImpl == null) {
            foregroundView.syncToHost(this, forceRedraw = true)
        }
        closeButton?.let { cb -> addSubview(cb) }
        setNeedsDisplay(true)
    }

    private fun drawForeground() {
        if (tabImpl?.customHeaderImpl != null) return
        val (w, h) = bounds.useContents { size.width to size.height }
        val fg = when {
            isSelected && style == TabBarStyle.PILLS -> BootstrapColorPalette.resolveForegroundOn(BootstrapType.PRIMARY, darkTheme)
            isSelected && darkTheme -> RgbaColor.WHITE
            isSelected -> RgbaColor(20, 20, 24, 255)
            darkTheme -> RgbaColor(180, 184, 194, 255)
            else -> RgbaColor(80, 84, 94, 255)
        }
        val font = NSFont.systemFontOfSize(12.5, weight = if (isSelected) NSFontWeightMedium else NSFontWeightRegular)
        val displayTitle = if (tabImpl?.dirtyVal == true) "$title •" else title
        val iconRes = tabImpl?.iconResVal
        val iconSpec = tabImpl?.iconVal
        val iconPx = (tabImpl?.iconSizePxVal ?: 16).coerceIn(12, 20)
        val effectiveTint = if (tabImpl?.tintImageToThemeVal != false) fg else null
        val iconImg = when {
            iconRes != null -> MacosAppKitAppearance.resolveNsImage(iconRes, iconPx, tintColor = effectiveTint)
            !iconSpec.isNullOrBlank() -> MacosAppKitAppearance.resolveNsImage(iconSpec, iconPx, tintColor = effectiveTint)
                ?: resolveAsyncTabIconNsImage(iconSpec, iconPx, effectiveTint)
            else -> null
        }
        val textAlignment = if (iconImg != null && tabImpl?.iconPlacementVal != TabIconPlacement.TOP) {
            NSTextAlignmentLeft
        } else {
            NSTextAlignmentCenter
        }
        val attr = MacosAppKitAppearance.buildAttributedString(
            text = displayTitle,
            style = null,
            textColor = fg,
            defaultFont = font,
            alignment = textAlignment,
            applyLineHeight = false,
            lineBreakMode = NSLineBreakByTruncatingTail
        )
        val rightPad = if (closeButton != null) 24.0 else 8.0
        val usableW = (w - rightPad - 8.0).coerceAtLeast(16.0)
        val ts = attr.size().useContents { width to height }
        val iconGap = if (iconImg != null) iconPx.toDouble() + 4.0 else 0.0
        if (iconImg != null && tabImpl?.iconPlacementVal == TabIconPlacement.TOP) {
            val topIconY = 3.0
            val textY = (topIconY + iconPx + 2.0).coerceAtMost((h - ts.second).coerceAtLeast(topIconY))
            iconImg.drawInRect(
                dstSpacePortionRect = CGRectMake(((w - rightPad - iconPx) * 0.5).coerceAtLeast(8.0), topIconY, iconPx.toDouble(), iconPx.toDouble()),
                fromRect = NSMakeRect(0.0, 0.0, 0.0, 0.0),
                operation = NSCompositingOperation.NSCompositingOperationSourceOver,
                fraction = 1.0,
                respectFlipped = true,
                hints = null
            )
            attr.drawInRect(
                CGRectMake(8.0, textY, usableW, ts.second + 2.0)
            )
        } else {
            val textStartX = if (iconImg != null) 8.0 + iconGap else 8.0
            val textDrawW = (usableW - iconGap).coerceAtLeast(0.0)
            if (iconImg != null) {
                iconImg.drawInRect(
                    dstSpacePortionRect = CGRectMake(8.0, ((h - iconPx) * 0.5).coerceAtLeast(2.0), iconPx.toDouble(), iconPx.toDouble()),
                    fromRect = NSMakeRect(0.0, 0.0, 0.0, 0.0),
                    operation = NSCompositingOperation.NSCompositingOperationSourceOver,
                    fraction = 1.0,
                    respectFlipped = true,
                    hints = null
                )
            }
            val textY = if (font.ascender > 0.0 && font.capHeight > 0.0) {
                (h * 0.5) - (font.ascender - font.capHeight * 0.5)
            } else {
                (h - ts.second) * 0.5
            }
            attr.drawInRect(
                CGRectMake(textStartX, textY, textDrawW, maxOf(ts.second + 2.0, h - textY))
            )
        }
    }

    private fun resolveAsyncTabIconNsImage(
        iconSpec: String,
        iconPx: Int,
        tintColor: RgbaColor?
    ): NSImage? {
        val trimmed = iconSpec.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val cached = if (asyncLoadingSpec == trimmed) asyncLoadedBuffer else null
        if (cached != null) {
            val cg = MacosAppKitAppearance.createCgImageFromBuffer(cached, tintColor = tintColor) ?: return null
            return try {
                NSImage(cGImage = cg, size = CGSizeMake(iconPx.toDouble(), iconPx.toDouble()))
            } finally {
                CGImageRelease(cg)
            }
        }
        if (asyncLoadingSpec != trimmed) {
            asyncIconLoadJob?.cancel()
            asyncLoadingSpec = trimmed
            asyncLoadedBuffer = null
            asyncIconLoadJob = ImageLoader.launchLoad(
                source = ImageSource.fromUrl(trimmed),
                options = ImageDecodeOptions(targetWidth = iconPx, targetHeight = iconPx, antialiasing = true),
                onLoaded = { buf ->
                    if (asyncLoadingSpec != trimmed) return@launchLoad
                    asyncLoadedBuffer = buf
                    MacosAppKitDispatch.onMainOrDefer {
                        if (asyncLoadingSpec == trimmed) {
                            foregroundView.syncToHost(this, forceRedraw = true)
                            setNeedsDisplay(true)
                        }
                    }
                },
                onError = {}
            )
        }
        return null
    }

    fun disposeIconLoad() {
        asyncIconLoadJob?.cancel()
        asyncIconLoadJob = null
        asyncLoadedBuffer = null
        asyncLoadingSpec = null
    }
}

internal class MacosTabContainerView(
    private val owner: MacosTabContainerNativeImpl,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 400.0, 300.0)
) : NSView(frameRect) {

    private class FlippedChildHostView(frameRect: CValue<NSRect>) : NSView(frameRect) {
        override fun isFlipped(): Boolean = true
    }

    private val surfaceSupport = MacosSurfaceLayerSupport(this)
    val stripView: NSView = FlippedChildHostView(NSMakeRect(0.0, 0.0, 400.0, 36.0))
    val contentHostView: NSView = FlippedChildHostView(NSMakeRect(0.0, 36.0, 400.0, 264.0))
    private var stripGlassView: NSGlassEffectView? = null
    internal val glassStripView: NSGlassEffectView?
        get() = stripGlassView

    init {
        setWantsLayer(true)
        setAutoresizesSubviews(false)
        stripView.setWantsLayer(true)
        stripView.setAutoresizesSubviews(false)
        contentHostView.setWantsLayer(true)
        contentHostView.setAutoresizesSubviews(false)
        addSubview(stripView)
        addSubview(contentHostView)
    }

    fun syncGlassStripHost(useGlass: Boolean) {
        if (useGlass) {
            val gv = stripGlassView ?: NSGlassEffectView(frame = NSMakeRect(0.0, 0.0, 400.0, 38.0)).apply {
                style = NSGlassEffectViewStyle.NSGlassEffectViewStyleRegular
                cornerRadius = 12.0
            }.also { stripGlassView = it }
            if (gv.contentView != null) {
                gv.contentView = null
            }
            MacosAppKitDispatch.syncChildViewHierarchy(this, listOf(contentHostView, gv, stripView))
        } else {
            stripGlassView?.let { gv ->
                gv.contentView = null
                gv.removeFromSuperview()
            }
            stripGlassView = null
            MacosAppKitDispatch.syncChildViewHierarchy(this, listOf(stripView, contentHostView))
        }
    }

    fun disposeGlassHost() {
        stripGlassView?.contentView = null
        stripGlassView?.removeFromSuperview()
        stripGlassView = null
    }

    override fun isFlipped(): Boolean = true

    override fun hitTest(point: CValue<CGPoint>): NSView? {
        if (isHidden() || alphaValue <= 0.004) return null
        val hit = super.hitTest(point)
        if (owner.nativeWidget.isSelfPointerEventsNone() && hit === this) return null
        return hit
    }

    fun applyContainerBackdropSurface(darkTheme: Boolean) {
        val spec = StyledVisualSpec(
            backgroundColor = if (darkTheme) RgbaColor(32, 34, 40, 255) else RgbaColor(246, 247, 250, 255),
            borderColor = if (darkTheme) RgbaColor(60, 64, 72, 255) else RgbaColor(218, 222, 230, 255),
            borderWidthPx = 1f,
            borderStyle = CssBorderStyle.SOLID,
            borderRadiusPx = 8f
        )
        surfaceSupport.applyStyledVisuals(
            spec = spec,
            cornerRadii = null,
            boxShadow = null,
            isFocused = false,
            clipOverflow = true,
            darkTheme = darkTheme,
            effectiveBackdropFilter = null,
            effectiveForegroundFilter = null
        )
    }
}

/**
 * macOS AppKit retained tab container implementation of [DesktopTabContainerNativeImpl].
 */
internal class MacosTabContainerNativeImpl(
    nativeWidget: MacosViewHandle
) : DesktopTabContainerNativeImpl<MacosViewHandle>(nativeWidget) {

    private var containerView: MacosTabContainerView? = null
    private var cellViews: List<MacosTabHeaderCellView> = emptyList()
    private var lastLaidOutTabW: Int = -1
    private var lastLaidOutTabH: Int = -1
    private var lastLaidOutTabSelectedIdx: Int = -1
    private var lastLaidOutActiveSubtreeVer: Long = -1L
    private var lastLaidOutParentOverlayTop: Float = -1f
    private var lastLaidOutParentOverlayBottom: Float = -1f
    private var lastLaidOutParentOverlayLeft: Float = -1f
    private var lastLaidOutParentOverlayRight: Float = -1f
    private var lastTabLayoutPos: TabPosition? = null
    private var lastTabLayoutStyle: TabBarStyle? = null
    private var lastTabLayoutFullWidth: Boolean = false
    private var lastTabLayoutGlassOverlay: Boolean? = null
    private var lastTabLayoutCellCount: Int = -1
    private var lastTabLayoutContentCount: Int = -1
    private var lastAppliedTabOffsetX: Int = Int.MIN_VALUE
    private var lastAppliedTabOffsetY: Int = Int.MIN_VALUE
    private var currentOverlayTop: Float = 0f
    private var currentOverlayBottom: Float = 0f
    private var currentOverlayLeft: Float = 0f
    private var currentOverlayRight: Float = 0f

    internal fun activeTabContentImpl(): DesktopBaseNativeImpl<*>? =
        contentImpls.getOrNull(selectedIndexVal) as? DesktopBaseNativeImpl<*>

    private fun shouldUseGlassTabStrip(): Boolean =
        !isHostedInCustomStyleEngine() && MacosCardNativeImpl.isMacos26GlassSupported()

    private fun writeGlassOverlayAttributes(contentImpl: DesktopBaseNativeImpl<*>?) {
        if (contentImpl == null) return
        val cw = contentImpl.nativeWidget
        if (MacosGlassUnderlapHelper.isScrollableChild(contentImpl)) {
            if (cw.cachedGlassOverlayTop != 0f ||
                cw.cachedGlassOverlayBottom != 0f ||
                cw.cachedGlassOverlayLeft != 0f ||
                cw.cachedGlassOverlayRight != 0f
            ) {
                MacosGlassUnderlapHelper.writeGlassOverlayAttributes(contentImpl, 0f, 0f, 0f, 0f)
            }
            MacosGlassUnderlapHelper.setChildScrollAutoInsets(
                scrollImpl = contentImpl,
                autoTop = currentOverlayTop,
                autoBottom = currentOverlayBottom,
                autoLeft = currentOverlayLeft,
                autoRight = currentOverlayRight
            )
        } else {
            MacosGlassUnderlapHelper.writeGlassOverlayAttributes(
                target = contentImpl,
                top = currentOverlayTop,
                bottom = currentOverlayBottom,
                left = currentOverlayLeft,
                right = currentOverlayRight
            )
        }
    }

    private fun updateTabContentOffsetsIfChanged(x: Int, y: Int) {
        if (lastAppliedTabOffsetX != x) {
            nativeWidget.attributes["tabContentOffsetX"] = x
            lastAppliedTabOffsetX = x
        }
        if (lastAppliedTabOffsetY != y) {
            nativeWidget.attributes["tabContentOffsetY"] = y
            lastAppliedTabOffsetY = y
        }
    }

    init {
        nativeWidget.viewMaterializer = {
            ensureContainerView().also { rebuildTabsView() }
        }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureContainerView()
            rebuildTabsView()
        }
    }

    private fun ensureContainerView(): MacosTabContainerView {
        containerView?.let { return it }
        val v = MacosTabContainerView(this)
        containerView = v
        nativeWidget.nsView = v
        v.setHidden(!nativeWidget.visible)
        v.setAlphaValue(nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
        v.setToolTip(nativeWidget.tooltipText)
        return v
    }

    private fun rebuildTabsView() {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { rebuildTabsView() }
            return
        }
        val root = ensureContainerView()
        val darkTheme = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        root.applyContainerBackdropSurface(darkTheme)

        for (old in cellViews) {
            old.disposeIconLoad()
        }
        for (sub in root.stripView.subviews.filterIsInstance<NSView>()) {
            sub.removeFromSuperview()
        }
        val newCells = ArrayList<MacosTabHeaderCellView>(tabImpls.size)
        for (i in tabImpls.indices) {
            (tabImpls[i] as? MacosTabNativeImpl)?.let { tabImpl ->
                tabImpl.onTabUpdatedHook = { rebuildTabsView() }
                tabImpl.onTabSelectedChangedHook = { syncSelectionInPlace() }
            }
            val title = tabTitles.getOrElse(i) { "" }
            val cell = MacosTabHeaderCellView(
                index = i,
                tabImpl = tabImpls[i] as? DesktopTabNativeImpl<*>,
                title = title,
                isSelected = (i == selectedIndexVal && !isButtonTab(i)),
                style = tabBarStyleVal,
                darkTheme = darkTheme,
                onSelect = { idx -> requestSelectTab(idx) },
                onClose = { idx -> requestCloseTab(idx) }
            )
            newCells.add(cell)
            root.stripView.addSubview(cell)
        }
        cellViews = newCells

        val activeContentImpl = contentImpls.getOrNull(selectedIndexVal) as? DesktopBaseNativeImpl<*>
        val activeContent = activeContentImpl?.let { MacosAppKitDispatch.resolveOrCreateChildNsView(it) }
            ?: (getSelectedContentWidget() as? MacosViewHandle)?.ensureNsViewOnMain()
        val hostViews: List<NSView> = if (activeContent != null) listOf(activeContent) else emptyList()
        MacosAppKitDispatch.syncChildViewHierarchy(root.contentHostView, hostViews)
        lastLaidOutTabW = -1
        lastLaidOutTabH = -1
        layoutTabsInCurrentBounds()
    }

    private fun syncSelectionInPlace() {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { syncSelectionInPlace() }
            return
        }
        val root = containerView ?: run {
            rebuildTabsView()
            return
        }
        if (cellViews.size != tabImpls.size) {
            rebuildTabsView()
            return
        }
        val darkTheme = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        for (i in cellViews.indices) {
            cellViews[i].updateSelectionAndTheme(
                selected = (i == selectedIndexVal && !isButtonTab(i)),
                dark = darkTheme
            )
        }
        val activeContentImpl = contentImpls.getOrNull(selectedIndexVal) as? DesktopBaseNativeImpl<*>
        val activeContent = activeContentImpl?.let { MacosAppKitDispatch.resolveOrCreateChildNsView(it) }
            ?: (getSelectedContentWidget() as? MacosViewHandle)?.ensureNsViewOnMain()
        val hostViews: List<NSView> = if (activeContent != null) listOf(activeContent) else emptyList()
        MacosAppKitDispatch.syncChildViewHierarchy(root.contentHostView, hostViews)
        writeGlassOverlayAttributes(activeContentImpl)
        layoutActiveContentInCurrentBounds()
    }

    private fun layoutActiveContentInCurrentBounds() {
        val root = containerView ?: return
        val (cw, ch) = root.contentHostView.bounds.useContents { size.width to size.height }
        val activeIdx = selectedIndexVal
        val activeContentImpl = contentImpls.getOrNull(activeIdx) as? DesktopBaseNativeImpl<*>
        if (activeContentImpl != null) {
            activeContentImpl.setBounds(Rect(0, 0, cw.toInt(), ch.toInt()))
            if (activeContentImpl is com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl<*>) {
                activeContentImpl.layoutChildrenInBounds(cw.toFloat(), ch.toFloat())
            }
            MacosAppKitDispatch.resolveOrCreateChildNsView(activeContentImpl)?.let { cv ->
                MacosAppKitDispatch.applyFrameAndTransform(
                    view = cv,
                    bounds = Rect(0, 0, cw.toInt(), ch.toInt()),
                    transform = (activeContentImpl.nativeWidget as? MacosViewHandle)?.cssTransform,
                    useAlignmentRectExpansion = false,
                    knownHandle = activeContentImpl.nativeWidget as? MacosViewHandle
                )
            }
        }
    }

    private fun layoutTabsInCurrentBounds() {
        val root = containerView ?: return
        val (w, h) = root.bounds.useContents { size.width to size.height }
        if (w <= 0.0 || h <= 0.0) return
        val hw = nativeWidget
        val parentOverlayTop = hw.cachedGlassOverlayTop
        val parentOverlayBottom = hw.cachedGlassOverlayBottom
        val parentOverlayLeft = hw.cachedGlassOverlayLeft
        val parentOverlayRight = hw.cachedGlassOverlayRight
        val intW = w.toInt()
        val intH = h.toInt()
        val useGlassStrip = shouldUseGlassTabStrip()
        val activeContentImpl = activeTabContentImpl()
        val activeSubtreeVer = activeContentImpl?.nativeWidget?.subtreeMutationVersion ?: -1L
        if (intW == lastLaidOutTabW &&
            intH == lastLaidOutTabH &&
            selectedIndexVal == lastLaidOutTabSelectedIdx &&
            tabPositionVal == lastTabLayoutPos &&
            tabBarStyleVal == lastTabLayoutStyle &&
            fullWidthTabsVal == lastTabLayoutFullWidth &&
            useGlassStrip == lastTabLayoutGlassOverlay &&
            cellViews.size == lastTabLayoutCellCount &&
            contentImpls.size == lastTabLayoutContentCount &&
            parentOverlayTop == lastLaidOutParentOverlayTop &&
            parentOverlayBottom == lastLaidOutParentOverlayBottom &&
            parentOverlayLeft == lastLaidOutParentOverlayLeft &&
            parentOverlayRight == lastLaidOutParentOverlayRight
        ) {
            if (activeSubtreeVer != lastLaidOutActiveSubtreeVer) {
                lastLaidOutActiveSubtreeVer = activeSubtreeVer
                writeGlassOverlayAttributes(activeContentImpl)
                layoutActiveContentInCurrentBounds()
            }
            return
        }
        val stripHostNeedsSync = lastTabLayoutGlassOverlay != useGlassStrip
        lastLaidOutTabW = intW
        lastLaidOutTabH = intH
        lastLaidOutTabSelectedIdx = selectedIndexVal
        lastTabLayoutPos = tabPositionVal
        lastTabLayoutStyle = tabBarStyleVal
        lastTabLayoutFullWidth = fullWidthTabsVal
        lastTabLayoutGlassOverlay = useGlassStrip
        lastTabLayoutCellCount = cellViews.size
        lastTabLayoutContentCount = contentImpls.size
        lastLaidOutActiveSubtreeVer = activeSubtreeVer
        lastLaidOutParentOverlayTop = parentOverlayTop
        lastLaidOutParentOverlayBottom = parentOverlayBottom
        lastLaidOutParentOverlayLeft = parentOverlayLeft
        lastLaidOutParentOverlayRight = parentOverlayRight

        if (stripHostNeedsSync) {
            root.syncGlassStripHost(useGlassStrip)
        }
        val stripThickness = if (tabPositionVal == TabPosition.LEFT || tabPositionVal == TabPosition.RIGHT) 140.0 else 38.0
        val stripInt = stripThickness.toInt()
        if (useGlassStrip) {
            root.contentHostView.setFrame(CGRectMake(0.0, 0.0, w, h))
            updateTabContentOffsetsIfChanged(0, 0)
            val sx: Double
            val sy: Double
            val sw: Double
            val sh: Double
            when (tabPositionVal) {
                TabPosition.TOP -> {
                    sx = parentOverlayLeft.toDouble()
                    sy = parentOverlayTop.toDouble()
                    sw = (w - parentOverlayLeft - parentOverlayRight).coerceAtLeast(0.0)
                    sh = stripThickness.coerceAtMost((h - sy).coerceAtLeast(0.0))
                    currentOverlayTop = parentOverlayTop + sh.toFloat()
                    currentOverlayBottom = parentOverlayBottom
                    currentOverlayLeft = parentOverlayLeft
                    currentOverlayRight = parentOverlayRight
                }
                TabPosition.BOTTOM -> {
                    sh = stripThickness.coerceAtMost((h - parentOverlayBottom).coerceAtLeast(0.0))
                    sx = parentOverlayLeft.toDouble()
                    sy = (h - parentOverlayBottom - sh).coerceAtLeast(0.0)
                    sw = (w - parentOverlayLeft - parentOverlayRight).coerceAtLeast(0.0)
                    currentOverlayTop = parentOverlayTop
                    currentOverlayBottom = parentOverlayBottom + sh.toFloat()
                    currentOverlayLeft = parentOverlayLeft
                    currentOverlayRight = parentOverlayRight
                }
                TabPosition.LEFT -> {
                    sw = stripThickness.coerceAtMost((w - parentOverlayLeft).coerceAtLeast(0.0))
                    sx = parentOverlayLeft.toDouble()
                    sy = parentOverlayTop.toDouble()
                    sh = (h - parentOverlayTop - parentOverlayBottom).coerceAtLeast(0.0)
                    currentOverlayTop = parentOverlayTop
                    currentOverlayBottom = parentOverlayBottom
                    currentOverlayLeft = parentOverlayLeft + sw.toFloat()
                    currentOverlayRight = parentOverlayRight
                }
                TabPosition.RIGHT -> {
                    sw = stripThickness.coerceAtMost((w - parentOverlayRight).coerceAtLeast(0.0))
                    sx = (w - parentOverlayRight - sw).coerceAtLeast(0.0)
                    sy = parentOverlayTop.toDouble()
                    sh = (h - parentOverlayTop - parentOverlayBottom).coerceAtLeast(0.0)
                    currentOverlayTop = parentOverlayTop
                    currentOverlayBottom = parentOverlayBottom
                    currentOverlayLeft = parentOverlayLeft
                    currentOverlayRight = parentOverlayRight + sw.toFloat()
                }
            }
            root.glassStripView?.setFrame(CGRectMake(sx, sy, sw, sh))
            root.stripView.setFrame(CGRectMake(sx, sy, sw, sh))
            for (c in contentImpls) {
                writeGlassOverlayAttributes(c as? DesktopBaseNativeImpl<*>)
            }
        } else {
            currentOverlayTop = 0f
            currentOverlayBottom = 0f
            currentOverlayLeft = 0f
            currentOverlayRight = 0f
            for (c in contentImpls) {
                writeGlassOverlayAttributes(c as? DesktopBaseNativeImpl<*>)
            }
            when (tabPositionVal) {
                TabPosition.TOP -> {
                    root.stripView.setFrame(CGRectMake(0.0, 0.0, w, stripThickness.coerceAtMost(h)))
                    root.contentHostView.setFrame(CGRectMake(0.0, stripThickness, w, (h - stripThickness).coerceAtLeast(0.0)))
                    updateTabContentOffsetsIfChanged(0, stripInt)
                }
                TabPosition.BOTTOM -> {
                    val cH = (h - stripThickness).coerceAtLeast(0.0)
                    root.contentHostView.setFrame(CGRectMake(0.0, 0.0, w, cH))
                    root.stripView.setFrame(CGRectMake(0.0, cH, w, stripThickness.coerceAtMost(h)))
                    updateTabContentOffsetsIfChanged(0, 0)
                }
                TabPosition.LEFT -> {
                    root.stripView.setFrame(CGRectMake(0.0, 0.0, stripThickness.coerceAtMost(w), h))
                    root.contentHostView.setFrame(CGRectMake(stripThickness, 0.0, (w - stripThickness).coerceAtLeast(0.0), h))
                    updateTabContentOffsetsIfChanged(stripInt, 0)
                }
                TabPosition.RIGHT -> {
                    val cW = (w - stripThickness).coerceAtLeast(0.0)
                    root.contentHostView.setFrame(CGRectMake(0.0, 0.0, cW, h))
                    root.stripView.setFrame(CGRectMake(cW, 0.0, stripThickness.coerceAtMost(w), h))
                    updateTabContentOffsetsIfChanged(0, 0)
                }
            }
        }

        val stripCells = root.stripView.subviews.filterIsInstance<NSView>()
        val count = stripCells.size.coerceAtLeast(1)
        val verticalTabs = tabPositionVal == TabPosition.LEFT || tabPositionVal == TabPosition.RIGHT
        if (verticalTabs) {
            val rowH = 34.0
            for ((idx, cell) in stripCells.withIndex()) {
                cell.setFrame(CGRectMake(4.0, 4.0 + idx * (rowH + 2.0), (stripThickness - 8.0).coerceAtLeast(0.0), rowH))
            }
        } else {
            val cellW = if (fullWidthTabsVal) {
                (w / count.toDouble()).coerceAtLeast(48.0)
            } else {
                124.0.coerceAtMost((w / count.toDouble()).coerceAtLeast(56.0))
            }
            var cx = 4.0
            for (cell in stripCells) {
                cell.setFrame(CGRectMake(cx, 3.0, (cellW - 4.0).coerceAtLeast(24.0), (stripThickness - 6.0).coerceAtLeast(20.0)))
                cx += cellW
            }
        }

        layoutActiveContentInCurrentBounds()
    }

    override fun layoutChildrenInBounds(width: Float, height: Float) {
        if (MacosAppKitDispatch.isMainThread()) {
            val root = ensureContainerView()
            val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
            MacosAppKitDispatch.applyFrameAndTransform(
                view = root,
                bounds = Rect(nativeWidget.bounds.x, nativeWidget.bounds.y + parentOffY, width.toInt(), height.toInt()),
                transform = nativeWidget.cssTransform,
                useAlignmentRectExpansion = false,
                knownHandle = nativeWidget
            )
            layoutTabsInCurrentBounds()
        }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size =
        measureTabContainerIntrinsicSize(
            stripThicknessPx = 44,
            verticalStripWidthPx = 140,
            maxWidth = maxWidth,
            maxHeight = maxHeight
        )

    override fun addTabNative(tabImpl: TabNativeImpl<*>, contentImpl: NativeImpl<*>, index: Int) {
        super.addTabNative(tabImpl, contentImpl, index)
        rebuildTabsView()
    }

    override fun addButtonTabNative(tabImpl: TabNativeImpl<*>, index: Int) {
        super.addButtonTabNative(tabImpl, index)
        rebuildTabsView()
    }

    override fun addTabNative(title: String, contentImpl: NativeImpl<*>, index: Int) {
        super.addTabNative(title, contentImpl, index)
        rebuildTabsView()
    }

    override fun removeTabNative(index: Int) {
        super.removeTabNative(index)
        rebuildTabsView()
    }

    override fun setTabTitleNative(index: Int, title: String) {
        super.setTabTitleNative(index, title)
        rebuildTabsView()
    }

    override fun setTabPositionNative(position: TabPosition) {
        super.setTabPositionNative(position)
        rebuildTabsView()
    }

    override fun setTabBarStyleNative(style: TabBarStyle) {
        super.setTabBarStyleNative(style)
        rebuildTabsView()
    }

    override fun setFullWidthTabsNative(fullWidth: Boolean) {
        super.setFullWidthTabsNative(fullWidth)
        rebuildTabsView()
    }

    override fun setSelectedTabIndex(index: Int, fadeTransition: Boolean) {
        super.setSelectedTabIndex(index, fadeTransition)
        if (containerView != null && cellViews.size == tabImpls.size) {
            syncSelectionInPlace()
        } else {
            rebuildTabsView()
        }
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        val v = containerView ?: return
        val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
        val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
        MacosAppKitDispatch.applyFrameAndTransform(v, framed, nativeWidget.cssTransform, useAlignmentRectExpansion = false, knownHandle = nativeWidget)
        layoutTabsInCurrentBounds()
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        containerView?.setHidden(!visible)
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        containerView?.setAlphaValue(opacity.coerceIn(0f, 1f).toDouble())
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        containerView?.setToolTip(tooltip)
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        containerView?.let { v -> v.window?.invalidateCursorRectsForView(v) }
    }

    override fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.cssTransform = transform
        val v = containerView ?: return
        val parentOffY = nativeWidget.parentWidget?.contentOffsetY ?: 0
        val rect = nativeWidget.bounds
        val framed = if (parentOffY != 0) Rect(rect.x, rect.y + parentOffY, rect.width, rect.height) else rect
        MacosAppKitDispatch.applyFrameAndTransform(v, framed, transform, useAlignmentRectExpansion = false, knownHandle = nativeWidget)
    }

    override fun onNativeStyleSynced() {
        rebuildTabsView()
    }

    override fun applyComponentBootstrap(bootstrap: ComponentBootstrap) {
        super.applyComponentBootstrap(bootstrap)
        rebuildTabsView()
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super.applyComponentStyle(style)
        rebuildTabsView()
    }

    override fun applyComputedStyle(style: ComputedStyle) {
        super.applyComputedStyle(style)
        rebuildTabsView()
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        if (name == "data-style-engine") {
            lastLaidOutTabW = -1
            rebuildTabsView()
        }
    }

    override fun dispose() {
        val view = containerView
        containerView = null
        lastLaidOutTabW = -1
        lastTabLayoutGlassOverlay = null
        MacosAppKitDispatch.onMainOrDefer {
            view?.disposeGlassHost()
        }
        MacosAppKitDispatch.detachViewOnMain(view)
        super.dispose()
    }
}
