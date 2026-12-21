@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nexustools.genericui.macos.impl

import com.nexustools.genericui.desktop.widget.DesktopTextNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.MacosAppKitAppearance
import com.nexustools.genericui.macos.MacosAppKitDispatch
import com.nexustools.genericui.macos.MacosForegroundDrawView
import com.nexustools.genericui.macos.MacosSurfaceLayerSupport
import com.nexustools.genericui.macos.MacosViewHandle
import com.nexustools.genericui.macos.MacosViewInteractionController
import com.nexustools.genericui.macos.MacosWindowRootView
import com.nexustools.genericui.macos.handleOverlayTitleBarMouseDown
import com.nexustools.genericui.macos.isSameObjcObject
import com.nexustools.genericui.macos.isWithinOverlayTitleBarNonControlArea
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.genericui.system.style.SemanticSurfaceStyleResolver
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSColorSpace
import platform.AppKit.NSEvent
import platform.AppKit.NSLineBreakByTruncatingTail
import platform.AppKit.NSLineBreakByWordWrapping
import platform.AppKit.NSStringDrawingTruncatesLastVisibleLine
import platform.AppKit.NSStringDrawingUsesFontLeading
import platform.AppKit.NSStringDrawingUsesLineFragmentOrigin
import platform.AppKit.NSTextAlignmentCenter
import platform.AppKit.NSTextField
import platform.AppKit.NSView
import platform.AppKit.boundingRectWithSize
import platform.AppKit.drawInRect
import platform.AppKit.drawWithRect
import platform.AppKit.size
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSAttributedString
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect
import platform.Foundation.create
import platform.QuartzCore.CATransaction
import kotlin.math.ceil

internal class MacosBadgeView(
    private val owner: MacosTextNativeImpl,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 44.0, 20.0)
) : NSView(frameRect) {

    val surfaceSupport = MacosSurfaceLayerSupport(this)
    private val interactionController = MacosViewInteractionController(owner, this) { owner.hasWheelListener() }
    val hoverInteractionController: MacosViewInteractionController
        get() = interactionController
    private var badgeForegroundColor: RgbaColor = RgbaColor.WHITE
    private val foregroundView = MacosForegroundDrawView({ drawForeground() })
    private var lastObservedBackingScale: Double = -1.0
    private var lastObservedColorSpace: NSColorSpace? = null

    init {
        setWantsLayer(true)
        setPostsFrameChangedNotifications(false)
        addSubview(foregroundView)
    }

    override fun isFlipped(): Boolean = true

    override fun acceptsFirstMouse(event: NSEvent?): Boolean = true

    override fun mouseDownCanMoveWindow(): Boolean = isWithinOverlayTitleBarNonControlArea(this)

    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        if (window != null && surfaceSupport.activeBackdropFilter != null) {
            surfaceSupport.refreshBackdropUnderlayIfNeeded(force = false)
        }
    }

    override fun hitTest(point: CValue<CGPoint>): NSView? {
        if (isHidden() || alphaValue <= 0.004 || owner.nativeWidget.isSelfPointerEventsNone()) return null
        val ptInSelf = superview?.let { convertPoint(point, fromView = it) } ?: point
        val inside = ptInSelf.useContents {
            bounds.useContents {
                x >= origin.x && y >= origin.y && x <= origin.x + size.width && y <= origin.y + size.height
            }
        }
        return if (inside) this else null
    }

    override fun setFrame(frame: CValue<NSRect>) {
        super.setFrame(frame)
        foregroundView.syncToHost(this)
    }

    override fun layout() {
        super.layout()
        surfaceSupport.refreshBackdropUnderlayFromLayout()
        foregroundView.syncToHost(this)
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
            return
        }
        lastObservedBackingScale = scale
        lastObservedColorSpace = cs
        recoverAfterDisplayOrScaleChange()
    }

    internal fun recoverAfterDisplayOrScaleChange() {
        surfaceSupport.recoverAfterDisplayOrScaleChange()
        if (isHidden() || isHiddenOrHasHiddenAncestor()) {
            layer?.let { if (!it.hidden) it.hidden = true }
            return
        }
        syncBadge()
        foregroundView.syncToHost(this, forceRedraw = true)
    }

    override fun updateTrackingAreas() {
        super.updateTrackingAreas()
        if (window?.contentView is MacosWindowRootView) {
            interactionController.clearTrackingArea()
        } else {
            interactionController.refreshTrackingAreas()
        }
    }

    override fun resetCursorRects() {
        interactionController.applyCursorRects()
    }

    override fun mouseDown(event: NSEvent) {
        if (handleOverlayTitleBarMouseDown(this, event)) return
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

    override fun cursorUpdate(event: NSEvent) {
        interactionController.handleCursorUpdate(event)
    }

    private fun drawForeground() {
        val text = owner.getText()
        if (text.isEmpty()) return
        val (bw, bh) = bounds.useContents { size.width to size.height }
        if (bw <= 0.0 || bh <= 0.0) return
        val allowCss = owner.isHostedInCustomStyleEngine()
        val effectiveStyle = if (allowCss) (owner.resolveEffectiveStyle() ?: owner.lastComputedStyleSnapshot()) else null
        val snapshotForFont = if (allowCss) owner.currentStyleSnapshot else null
        val packedVp = owner.resolveViewportSizePacked()
        val vpW = (packedVp ushr 32).toInt().toFloat()
        val vpH = (packedVp and 0xFFFFFFFFL).toInt().toFloat()
        val font = MacosAppKitAppearance.resolveFont(
            effectiveStyle,
            snapshotForFont,
            11.0,
            defaultBold = true,
            viewportWidthPx = vpW,
            viewportHeightPx = vpH
        )
        val attrStr = MacosAppKitAppearance.buildAttributedString(
            text = text,
            style = effectiveStyle,
            textColor = badgeForegroundColor,
            defaultFont = font,
            alignment = NSTextAlignmentCenter,
            applyLineHeight = false,
            viewportWidthPx = vpW,
            viewportHeightPx = vpH
        )
        val textSize = attrStr.size().useContents { width to height }
        val ascender = font.ascender
        val capHeight = font.capHeight
        val textY = if (ascender > 0.0 && capHeight > 0.0) {
            (bh * 0.5) - (ascender - capHeight * 0.5)
        } else {
            (bh - textSize.second) * 0.5
        }
        val drawH = maxOf(textSize.second + 2.0, bh - textY)
        attrStr.drawInRect(NSMakeRect(0.0, textY, bw, drawH))
    }

    fun syncBadge() {
        val darkTheme = MacosAppKitAppearance.isDarkTheme(owner.nativeWidget)
        val tokens = LinkedHashSet<String>().apply {
            addAll(owner.nativeWidget.cachedAllClassTokens)
            add("badge")
        }
        val allowAestheticCss = owner.isHostedInCustomStyleEngine()
        val effectiveStyle = owner.resolveEffectiveStyle() ?: owner.lastComputedStyleSnapshot()
        val cssSpec = if (allowAestheticCss) {
            StyledVisualSpec.fromComponentAndComputed(
                componentStyle = owner.getComponentStyle(),
                computedStyle = effectiveStyle,
                snapshot = null,
                darkTheme = darkTheme
            )
        } else {
            null
        }
        val spec = SemanticSurfaceStyleResolver.resolveForTagAndClasses(
            tagName = "span",
            classTokens = tokens,
            snapshot = owner.currentStyleSnapshot,
            darkTheme = darkTheme
        )
        val (bw, bh) = bounds.useContents { size.width to size.height }
        val pill = "rounded-pill" in tokens || "badge-pill" in tokens
        val radiusPx = if (pill && bh > 0.0) {
            (bh * 0.5).toFloat()
        } else {
            cssSpec?.borderRadiusPx ?: spec?.borderRadiusPx ?: 5f
        }
        val fallbackType = owner.currentStyleSnapshot.backgroundType
            ?: owner.currentStyleSnapshot.type
            ?: BootstrapType.SECONDARY
        val bg = cssSpec?.backgroundColor
            ?: spec?.backgroundColor
            ?: BootstrapColorPalette.resolveColor(fallbackType, darkTheme)
        val fg = cssSpec?.textColor
            ?: spec?.textColor
            ?: BootstrapColorPalette.resolveForegroundOn(fallbackType, darkTheme)
        val borderColor = cssSpec?.borderColor ?: spec?.borderColor
        val borderWidthPx = cssSpec?.borderWidthPx ?: spec?.borderWidthPx ?: 0f
        val borderStyle = cssSpec?.borderStyle
            ?: spec?.borderStyle
            ?: if (borderWidthPx > 0f && borderColor != null) CssBorderStyle.SOLID else CssBorderStyle.NONE

        surfaceSupport.applyStyledVisuals(
            spec = StyledVisualSpec(
                backgroundColor = bg,
                borderColor = borderColor,
                borderWidthPx = borderWidthPx,
                borderStyle = borderStyle,
                borderRadiusPx = radiusPx,
                textColor = fg
            ),
            cornerRadii = if (!allowAestheticCss || pill) null else effectiveStyle?.borderRadius,
            boxShadow = null,
            isFocused = false,
            clipOverflow = true,
            darkTheme = darkTheme,
            effectiveBackdropFilter = null,
            effectiveForegroundFilter = null
        )

        badgeForegroundColor = fg
        MacosAppKitDispatch.syncChildViewHierarchy(
            parentView = this,
            orderedChildViews = listOf(foregroundView),
            pinnedBackViews = surfaceSupport.pinnedBackdropSubviews()
        )
        foregroundView.syncToHost(this, forceRedraw = true)
    }
}

internal class MacosInteractiveLabelField(
    private val owner: MacosTextNativeImpl,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 120.0, 20.0)
) : NSTextField(frameRect) {

    private val interactionController = MacosViewInteractionController(owner, this) { owner.hasWheelListener() }
    val hoverInteractionController: MacosViewInteractionController
        get() = interactionController

    private var renderedAttributedString: NSAttributedString? = null
    internal var singleLineDraw: Boolean = false
    internal var maxLinesDraw: Int = 0

    init {
        setWantsLayer(true)
        setEditable(false)
        setSelectable(false)
        setBezeled(false)
        setDrawsBackground(false)
        setPostsFrameChangedNotifications(false)
        super.setStringValue("")
    }

    override fun isFlipped(): Boolean = true

    override fun wantsUpdateLayer(): Boolean = false

    override fun attributedStringValue(): NSAttributedString = renderedAttributedString ?: NSAttributedString()

    override fun setAttributedStringValue(attributedStringValue: NSAttributedString) {
        renderedAttributedString = attributedStringValue
        // Keep the AppKit field cell empty so macOS 26/27 never spawns a private
        // NSTextFieldSimpleLabel / ContentLayer whose backing store renders 0px in CALayer captures
        // and can blank across Space/fullscreen/display transitions.
        if (super.stringValue().isNotEmpty()) {
            super.setStringValue("")
        }
        setNeedsDisplay(true)
    }

    override fun stringValue(): String = renderedAttributedString?.string ?: ""

    override fun setStringValue(stringValue: String) {
        renderedAttributedString = NSAttributedString.create(string = stringValue)
        if (super.stringValue().isNotEmpty()) {
            super.setStringValue("")
        }
        setNeedsDisplay(true)
    }

    override fun accessibilityValue(): String? = renderedAttributedString?.string ?: ""

    override fun drawRect(dirtyRect: CValue<NSRect>) {
        if (isHidden() || isHiddenOrHasHiddenAncestor()) return
        val attr = renderedAttributedString ?: return
        if (attr.string.isEmpty()) return
        val (bw, bh) = bounds.useContents { size.width to size.height }
        if (bw <= 0.0 || bh <= 0.0) return
        val drawW = (bw - 4.0).coerceAtLeast(0.0)
        var options = NSStringDrawingUsesLineFragmentOrigin or NSStringDrawingUsesFontLeading
        if (singleLineDraw || maxLinesDraw > 0) {
            options = options or NSStringDrawingTruncatesLastVisibleLine
        }
        val textY = if (singleLineDraw) {
            val lineH = attr.size().useContents { height }
            if (bh > lineH + 1.0) (bh - lineH) * 0.5 else 0.0
        } else {
            0.0
        }
        val drawRect = NSMakeRect(2.0, textY, drawW, (bh - textY).coerceAtLeast(0.0))
        attr.drawWithRect(drawRect, options = options, context = null)
    }

    override fun setFrame(frame: CValue<NSRect>) {
        super.setFrame(frame)
        val scale = window?.backingScaleFactor?.takeIf { it >= 1.0 } ?: 1.0
        val hiddenNow = isHidden()
        layer?.let { l ->
            if (l.hidden != hiddenNow) {
                l.hidden = hiddenNow
            }
            l.contentsScale = scale
        }
        if (!hiddenNow && !isHiddenOrHasHiddenAncestor()) {
            setNeedsDisplay(true)
        }
    }

    private var lastObservedBackingScale: Double = -1.0
    private var lastObservedColorSpace: NSColorSpace? = null

    private fun shouldSyncLayerForBackingChange(): Boolean {
        val win = window ?: return false
        val scale = win.backingScaleFactor.takeIf { it >= 1.0 } ?: 1.0
        val cs = win.colorSpace
        val hiddenNow = isHidden()
        val l = layer
        val layerConsistent = l != null &&
            l.hidden == hiddenNow &&
            l.contentsScale == scale &&
            (hiddenNow || alphaValue < 0.999 || l.opacity >= 0.999f)
        if (lastObservedBackingScale == scale && isSameObjcObject(lastObservedColorSpace, cs) && layerConsistent) {
            return false
        }
        lastObservedBackingScale = scale
        lastObservedColorSpace = cs
        return true
    }

    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        if (shouldSyncLayerForBackingChange()) {
            recoverAfterDisplayOrScaleChange()
        }
    }

    override fun viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        if (shouldSyncLayerForBackingChange()) {
            recoverAfterDisplayOrScaleChange()
        }
    }

    internal fun recoverAfterDisplayOrScaleChange() {
        val scale = window?.backingScaleFactor?.takeIf { it >= 1.0 } ?: 1.0
        val hiddenNow = isHidden()
        layer?.let { l ->
            if (l.hidden != hiddenNow) {
                l.hidden = hiddenNow
            }
            if (!hiddenNow && alphaValue >= 0.999 && l.opacity < 0.999f) {
                l.opacity = 1.0f
            }
            l.contentsScale = scale
        }
        if (!hiddenNow && !isHiddenOrHasHiddenAncestor()) {
            setNeedsDisplay(true)
        }
    }

    override fun hitTest(point: CValue<CGPoint>): NSView? {
        if (isHidden() || alphaValue <= 0.004 || owner.nativeWidget.isSelfPointerEventsNone()) return null
        val ptInSelf = superview?.let { convertPoint(point, fromView = it) } ?: point
        val inside = ptInSelf.useContents {
            bounds.useContents {
                x >= origin.x && y >= origin.y && x <= origin.x + size.width && y <= origin.y + size.height
            }
        }
        return if (inside) this else null
    }

    override fun acceptsFirstMouse(event: NSEvent?): Boolean = true

    override fun mouseDownCanMoveWindow(): Boolean = isWithinOverlayTitleBarNonControlArea(this)

    override fun updateTrackingAreas() {
        super.updateTrackingAreas()
        if (window?.contentView is MacosWindowRootView) {
            interactionController.clearTrackingArea()
        } else {
            interactionController.refreshTrackingAreas()
        }
    }

    override fun resetCursorRects() {
        val customCursor = interactionController.resolveCssCursor()
        if (customCursor != null) {
            interactionController.applyCursorRects()
        } else if (owner.hasClickListener() || owner.isLinkTag()) {
            addCursorRect(bounds, cursor = platform.AppKit.NSCursor.pointingHandCursor)
        }
    }

    override fun cursorUpdate(event: NSEvent) {
        interactionController.handleCursorUpdate(event)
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

    override fun scrollWheel(event: NSEvent) {
        if (!interactionController.handleScrollWheel(event)) {
            super.scrollWheel(event)
        }
    }
}

/**
 * macOS AppKit retained [NSTextField] / [MacosBadgeView] implementation of [DesktopTextNativeImpl].
 */
internal class MacosTextNativeImpl(
    nativeWidget: MacosViewHandle,
    tagName: String = "span",
    classPrefix: String = ""
) : DesktopTextNativeImpl<MacosViewHandle>(nativeWidget, tagName, classPrefix) {

    internal fun hasWheelListener(): Boolean = onWheelListener != null

    private var labelView: MacosInteractiveLabelField? = null
    private var badgeView: MacosBadgeView? = null
    private var cachedMeasureText: String? = null
    private var cachedMeasureIsBadge: Boolean = false
    private var cachedMeasureMaxLines: Int? = null
    private var cachedMeasureComputed: ComputedStyle? = null
    private var cachedMeasureSnapshot: BootstrapStyleSnapshot? = null
    private var cachedSingleLineSize: Size? = null
    private var cachedWrappedAvailW: Int = -1
    private var cachedWrappedSize: Size? = null
    private var cachedWrappedAvailW2: Int = -1
    private var cachedWrappedSize2: Size? = null
    private var cachedMeasureViewportW: Float = -1f
    private var cachedMeasureViewportH: Float = -1f
    private var lastPreferredMaxLayoutWidth: Double = Double.NaN
    private var lastSyncedLabelText: String? = null
    private var lastSyncedLabelSingleLine: Boolean = false
    private var lastSyncedLabelMaxLines: Long = -1L
    private var lastSyncedLabelColor: RgbaColor? = null
    private var lastSyncedLabelDarkTheme: Boolean = false
    private var lastSyncedLabelComputedStyle: ComputedStyle? = null
    private var lastSyncedLabelSnapshot: BootstrapStyleSnapshot? = null
    private var lastSyncedLabelComponentColor: RgbaColor? = null
    private var lastSyncedLabelIsLink: Boolean = false
    private var lastSyncedViewportW: Float = -1f
    private var lastSyncedViewportH: Float = -1f
    private var lastBadgeBoundsW: Int = -1
    private var lastBadgeBoundsH: Int = -1

    private companion object {
        val BOLD_HEADING_TAGS: Set<String> = setOf("h1", "h2", "h3", "h4", "strong", "b")
    }

    init {
        nativeWidget.viewMaterializer = {
            if (labelView == null && badgeView == null) {
                mountActiveView(isInitial = true)
            }
            labelView ?: badgeView
        }
        if (MacosAppKitDispatch.isMainThread()) {
            mountActiveView(isInitial = true)
        }
    }

    internal val currentStyleSnapshot: BootstrapStyleSnapshot
        get() = styleSnapshot

    internal fun lastComputedStyleSnapshot() = lastComputedStyle

    internal fun isLinkTag(): Boolean =
        tagName.equals("a", ignoreCase = true) ||
            (nativeWidget.attributes["tagName"] as? String)?.equals("a", ignoreCase = true) == true

    private fun mountActiveView(isInitial: Boolean) {
        val wantBadge = isBadgeRole()
        val oldView = labelView ?: badgeView
        if (!isInitial && ((wantBadge && badgeView != null) || (!wantBadge && labelView != null))) {
            syncActiveView()
            return
        }

        val nextView: NSView = if (wantBadge) {
            val bv = MacosBadgeView(this)
            badgeView = bv
            labelView = null
            lastBadgeBoundsW = -1
            lastBadgeBoundsH = -1
            bv
        } else {
            val lf = MacosInteractiveLabelField(this)
            labelView = lf
            badgeView = null
            lastPreferredMaxLayoutWidth = Double.NaN
            lastSyncedLabelText = null
            lastSyncedLabelColor = null
            lastSyncedLabelComputedStyle = null
            lastSyncedLabelSnapshot = null
            lastSyncedLabelComponentColor = null
            lf
        }

        if (isInitial || oldView == null) {
            nativeWidget.nsView = nextView
        } else {
            MacosAppKitDispatch.swapMountedView(nativeWidget, oldView, nextView, this)
        }
        val b = nativeWidget.bounds
        if (b.width > 0 || b.height > 0) {
            MacosAppKitDispatch.applyFrameAndTransform(
                nextView,
                b,
                nativeWidget.cssTransform,
                useAlignmentRectExpansion = false,
                knownHandle = nativeWidget
            )
        }
        syncActiveView()
    }

    private fun typographyEquals(a: ComputedStyle?, b: ComputedStyle?): Boolean {
        if (a === b) return true
        if (a == null || b == null) return false
        return a.fontSize == b.fontSize &&
            a.fontWeightNumeric == b.fontWeightNumeric &&
            a.fontFamily == b.fontFamily &&
            a.fontStyle == b.fontStyle &&
            a.lineHeight == b.lineHeight &&
            a.whiteSpace == b.whiteSpace &&
            a.textAlign == b.textAlign &&
            a.textDecoration == b.textDecoration &&
            a.padding == b.padding &&
            a.paddingTop == b.paddingTop &&
            a.paddingRight == b.paddingRight &&
            a.paddingBottom == b.paddingBottom &&
            a.paddingLeft == b.paddingLeft &&
            a.letterSpacing == b.letterSpacing &&
            a.textShadow == b.textShadow
    }

    private fun typographyDependsOnViewport(): Boolean =
        lastComponentStyle?.fontSize?.dependsOnViewport() == true ||
            lastComponentStyle?.lineHeight?.dependsOnViewport() == true ||
            lastComputedStyle?.fontSize?.dependsOnViewport() == true ||
            lastComputedStyle?.lineHeight?.dependsOnViewport() == true ||
            resolveEffectiveStyle()?.fontSize?.dependsOnViewport() == true ||
            resolveEffectiveStyle()?.lineHeight?.dependsOnViewport() == true

    internal fun refreshViewportTypographyIfNeeded(): Boolean {
        if (!typographyDependsOnViewport()) return false
        val packedVp = resolveViewportSizePacked()
        val vpW = (packedVp ushr 32).toInt().toFloat()
        val vpH = (packedVp and 0xFFFFFFFFL).toInt().toFloat()
        val measureStale = cachedMeasureViewportW != vpW || cachedMeasureViewportH != vpH
        val syncStale = lastSyncedViewportW != vpW || lastSyncedViewportH != vpH
        if (!measureStale && !syncStale) return false
        invalidateMeasureCache()
        lastPreferredMaxLayoutWidth = Double.NaN
        nativeWidget.bumpAttrMutationVersion()
        syncActiveView()
        return true
    }

    private fun invalidateMeasureCache() {
        cachedSingleLineSize = null
        cachedWrappedSize = null
        cachedWrappedAvailW = -1
        cachedWrappedSize2 = null
        cachedWrappedAvailW2 = -1
        cachedMeasureViewportW = -1f
        cachedMeasureViewportH = -1f
    }

    private fun syncViewportTypographyViewIfStale(vpDepends: Boolean, vpW: Float, vpH: Float) {
        if (!vpDepends) return
        if (labelView == null && badgeView == null) return
        if (lastSyncedViewportW == vpW && lastSyncedViewportH == vpH) return
        if (MacosAppKitDispatch.isMainThread()) {
            syncActiveView()
        } else {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) syncActiveView()
            }
        }
    }

    private fun syncActiveView() {
        val wantBadge = isBadgeRole()
        val packedVp = resolveViewportSizePacked()
        val vpW = (packedVp ushr 32).toInt().toFloat()
        val vpH = (packedVp and 0xFFFFFFFFL).toInt().toFloat()
        val vpDepends = typographyDependsOnViewport()
        if (cachedMeasureText != textContent ||
            cachedMeasureIsBadge != wantBadge ||
            cachedMeasureMaxLines != maxLinesLimit ||
            !typographyEquals(lastComputedStyle, cachedMeasureComputed) ||
            styleSnapshot != cachedMeasureSnapshot ||
            (vpDepends && (cachedMeasureViewportW != vpW || cachedMeasureViewportH != vpH))
        ) {
            invalidateMeasureCache()
        }
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { syncActiveView() }
            return
        }
        if ((labelView == null && badgeView == null) ||
            (wantBadge && badgeView == null) ||
            (!wantBadge && labelView == null)
        ) {
            mountActiveView(isInitial = (labelView == null && badgeView == null))
            return
        }

        badgeView?.let { bv ->
            bv.setHidden(!nativeWidget.visible)
            bv.setAlphaValue(nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
            bv.setToolTip(nativeWidget.tooltipText)
            bv.syncBadge()
            lastSyncedViewportW = vpW
            lastSyncedViewportH = vpH
        }

        labelView?.let { lf ->
            val singleLine = isSingleLineMode()
            val desiredPrefMaxW = if (!singleLine && nativeWidget.bounds.width > 0) {
                nativeWidget.bounds.width.toDouble()
            } else {
                0.0
            }
            if (lastPreferredMaxLayoutWidth != desiredPrefMaxW) {
                lf.setPreferredMaxLayoutWidth(desiredPrefMaxW)
                lastPreferredMaxLayoutWidth = desiredPrefMaxW
            }

            val darkTheme = MacosAppKitAppearance.isDarkTheme(nativeWidget)
            val isLink = isLinkTag()
            val effectiveStyle = resolveEffectiveStyle()
            val compColor = lastComponentStyle?.color
            val explicitColor = compColor
                ?: effectiveStyle?.textColor
                ?: lastComputedStyle?.textColor
                ?: styleSnapshot.textColorType?.takeIf { it != BootstrapType.NONE }?.let {
                    BootstrapColorPalette.resolveColor(it, darkTheme)
                }
                ?: resolveBootstrapTextUtilityColor(darkTheme)
            val textColor = explicitColor ?: when {
                isLink -> RgbaColor(10, 132, 255, 255)
                darkTheme -> RgbaColor(235, 235, 240, 255)
                else -> RgbaColor(24, 24, 27, 255)
            }
            val desiredMaxLines = (maxLinesLimit ?: if (singleLine) 1 else 0).toLong()
            val desiredMaxLinesInt = desiredMaxLines.toInt()
            val drawFlagsChanged = lf.singleLineDraw != singleLine || lf.maxLinesDraw != desiredMaxLinesInt
            lf.singleLineDraw = singleLine
            lf.maxLinesDraw = desiredMaxLinesInt

            val needsAttributedSync = drawFlagsChanged ||
                lastSyncedLabelText != textContent ||
                lastSyncedLabelSingleLine != singleLine ||
                lastSyncedLabelMaxLines != desiredMaxLines ||
                lastSyncedLabelColor != textColor ||
                lastSyncedLabelDarkTheme != darkTheme ||
                !typographyEquals(lastSyncedLabelComputedStyle, lastComputedStyle) ||
                lastSyncedLabelSnapshot != styleSnapshot ||
                lastSyncedLabelComponentColor != compColor ||
                lastSyncedLabelIsLink != isLink ||
                (vpDepends && (lastSyncedViewportW != vpW || lastSyncedViewportH != vpH))

            if (needsAttributedSync) {
                val defaultSize = when (tagName.lowercase()) {
                    "h1" -> 28.0
                    "h2" -> 22.0
                    "h3" -> 18.0
                    "h4" -> 16.0
                    "small" -> 11.0
                    else -> 13.0
                }
                val defaultBold = tagName.lowercase() in BOLD_HEADING_TAGS
                val font = MacosAppKitAppearance.resolveFont(
                    lastComputedStyle,
                    styleSnapshot,
                    defaultSize,
                    defaultBold,
                    viewportWidthPx = vpW,
                    viewportHeightPx = vpH
                )
                lf.setUsesSingleLineMode(singleLine)
                val lineBreakMode = if (singleLine) NSLineBreakByTruncatingTail else NSLineBreakByWordWrapping
                lf.setLineBreakMode(lineBreakMode)
                lf.setMaximumNumberOfLines(desiredMaxLines)
                lf.setAttributedStringValue(
                    MacosAppKitAppearance.buildAttributedString(
                        text = textContent,
                        style = lastComputedStyle,
                        textColor = textColor,
                        defaultFont = font,
                        alignment = MacosAppKitAppearance.resolveAlignment(lastComputedStyle),
                        underline = isLink,
                        applyHalfLeadingBaselineOffset = !singleLine,
                        lineBreakMode = lineBreakMode,
                        viewportWidthPx = vpW,
                        viewportHeightPx = vpH
                    )
                )
                lf.setNeedsDisplay(true)
                lastSyncedLabelText = textContent
                lastSyncedLabelSingleLine = singleLine
                lastSyncedLabelMaxLines = desiredMaxLines
                lastSyncedLabelColor = textColor
                lastSyncedLabelDarkTheme = darkTheme
                lastSyncedLabelComputedStyle = lastComputedStyle
                lastSyncedLabelSnapshot = styleSnapshot
                lastSyncedLabelComponentColor = compColor
                lastSyncedLabelIsLink = isLink
                lastSyncedViewportW = vpW
                lastSyncedViewportH = vpH
            }
            lf.setHidden(!nativeWidget.visible)
            lf.setAlphaValue(nativeWidget.opacity.coerceIn(0f, 1f).toDouble())
            lf.setToolTip(nativeWidget.tooltipText)
        }
    }

    private fun isNoWrap(): Boolean {
        val ws = lastComponentStyle?.whiteSpace ?: resolveEffectiveStyle()?.whiteSpace ?: lastComputedStyle?.whiteSpace
        if (ws == CssWhiteSpace.NOWRAP) return true
        val tokens = nativeWidget.cachedAllClassTokens
        return "text-nowrap" in tokens || "text-truncate" in tokens
    }

    internal fun isSingleLineMode(): Boolean = (maxLinesLimit == 1) || isNoWrap()

    internal fun isHeightIndependentAtWidth(availWidthPx: Int): Boolean {
        if (typographyDependsOnViewport()) {
            val packedVp = resolveViewportSizePacked()
        val vpW = (packedVp ushr 32).toInt().toFloat()
        val vpH = (packedVp and 0xFFFFFFFFL).toInt().toFloat()
            if (cachedMeasureViewportW != vpW || cachedMeasureViewportH != vpH) {
                return false
            }
        }
        if (isBadgeRole() || isSingleLineMode()) return true
        val single = cachedSingleLineSize ?: return false
        return availWidthPx > 0 &&
            textContent == cachedMeasureText &&
            typographyEquals(lastComputedStyle, cachedMeasureComputed) &&
            styleSnapshot == cachedMeasureSnapshot &&
            single.width <= availWidthPx
    }

    private fun resolveBootstrapTextUtilityColor(darkTheme: Boolean): RgbaColor? {
        val tokens = nativeWidget.cachedAllClassTokens
        return when {
            "text-white" in tokens -> RgbaColor.WHITE
            "text-white-50" in tokens -> RgbaColor(255, 255, 255, 128)
            "text-black-50" in tokens -> RgbaColor(0, 0, 0, 128)
            "text-light" in tokens -> BootstrapColorPalette.resolveColor(BootstrapType.LIGHT, darkTheme)
            "text-dark" in tokens -> BootstrapColorPalette.resolveColor(BootstrapType.DARK, darkTheme)
            "text-info" in tokens -> BootstrapColorPalette.resolveColor(BootstrapType.INFO, darkTheme)
            "text-primary" in tokens -> BootstrapColorPalette.resolveColor(BootstrapType.PRIMARY, darkTheme)
            "text-secondary" in tokens -> BootstrapColorPalette.resolveColor(BootstrapType.SECONDARY, darkTheme)
            "text-success" in tokens -> BootstrapColorPalette.resolveColor(BootstrapType.SUCCESS, darkTheme)
            "text-warning" in tokens -> BootstrapColorPalette.resolveColor(BootstrapType.WARNING, darkTheme)
            "text-danger" in tokens -> BootstrapColorPalette.resolveColor(BootstrapType.DANGER, darkTheme)
            "text-muted" in tokens -> if (darkTheme) RgbaColor(173, 181, 189, 255) else RgbaColor(108, 117, 125, 255)
            else -> null
        }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val isBadge = isBadgeRole()
        val allowWrap = !isBadge && !isNoWrap() && (maxLinesLimit == null || (maxLinesLimit ?: 0) > 1)
        val availW = if (allowWrap) maxWidth?.toDouble()?.takeIf { it > 0.0 } else null
        val availWInt = availW?.toInt()
        val packedVp = resolveViewportSizePacked()
        val vpW = (packedVp ushr 32).toInt().toFloat()
        val vpH = (packedVp and 0xFFFFFFFFL).toInt().toFloat()
        val vpDepends = typographyDependsOnViewport()
        syncViewportTypographyViewIfStale(vpDepends, vpW, vpH)
        val keyMatches = textContent == cachedMeasureText &&
            isBadge == cachedMeasureIsBadge &&
            maxLinesLimit == cachedMeasureMaxLines &&
            typographyEquals(lastComputedStyle, cachedMeasureComputed) &&
            styleSnapshot == cachedMeasureSnapshot &&
            (!vpDepends || (cachedMeasureViewportW == vpW && cachedMeasureViewportH == vpH))
        if (keyMatches) {
            val singleCached = cachedSingleLineSize
            if (singleCached != null && (isBadge || !allowWrap || availWInt == null || singleCached.width <= availWInt)) {
                return singleCached
            }
            val wrappedCached = cachedWrappedSize
            if (wrappedCached != null && availWInt != null && cachedWrappedAvailW == availWInt) {
                return wrappedCached
            }
            val wrappedCached2 = cachedWrappedSize2
            if (wrappedCached2 != null && availWInt != null && cachedWrappedAvailW2 == availWInt) {
                return wrappedCached2
            }
        } else {
            cachedMeasureText = textContent
            cachedMeasureIsBadge = isBadge
            cachedMeasureMaxLines = maxLinesLimit
            cachedMeasureComputed = lastComputedStyle
            cachedMeasureSnapshot = styleSnapshot
            cachedMeasureViewportW = vpW
            cachedMeasureViewportH = vpH
            cachedSingleLineSize = null
            cachedWrappedSize = null
            cachedWrappedAvailW = -1
            cachedWrappedSize2 = null
            cachedWrappedAvailW2 = -1
        }

        if (isBadge) {
            val allowCss = isHostedInCustomStyleEngine()
            val badgeStyle = if (allowCss) lastComputedStyle else null
            val badgeSnapshot = if (allowCss) styleSnapshot else null
            val font = MacosAppKitAppearance.resolveFont(
                badgeStyle,
                badgeSnapshot,
                11.0,
                defaultBold = true,
                viewportWidthPx = vpW,
                viewportHeightPx = vpH
            )
            val attr = MacosAppKitAppearance.buildAttributedString(
                text = textContent,
                style = badgeStyle,
                textColor = RgbaColor.WHITE,
                defaultFont = font,
                applyLineHeight = false,
                viewportWidthPx = vpW,
                viewportHeightPx = vpH
            )
            val (tw, th) = attr.size().useContents { ceil(width).toInt() to ceil(height).toInt() }
            val pad = getEffectivePaddingInsets(
                referenceWidthPx = maxWidth ?: nativeWidget.bounds.width.toFloat(),
                referenceHeightPx = maxHeight ?: nativeWidget.bounds.height.toFloat()
            )
            val padX = maxOf(18, pad.left + pad.right + 6)
            val padY = maxOf(6, pad.top + pad.bottom)
            return Size((tw + padX).coerceAtLeast(24), (th + padY).coerceAtLeast(18)).also {
                cachedSingleLineSize = it
            }
        }
        val defaultSize = when (tagName.lowercase()) {
            "h1" -> 28.0
            "h2" -> 22.0
            "h3" -> 18.0
            "h4" -> 16.0
            "small" -> 11.0
            else -> 13.0
        }
        val defaultBold = tagName.lowercase() in BOLD_HEADING_TAGS
        val font = MacosAppKitAppearance.resolveFont(
            lastComputedStyle,
            styleSnapshot,
            defaultSize,
            defaultBold,
            viewportWidthPx = vpW,
            viewportHeightPx = vpH
        )
        val attr = MacosAppKitAppearance.buildAttributedString(
            text = if (textContent.isEmpty()) " " else textContent,
            style = lastComputedStyle,
            textColor = RgbaColor.WHITE,
            defaultFont = font,
            alignment = MacosAppKitAppearance.resolveAlignment(lastComputedStyle),
            underline = isLinkTag(),
            applyHalfLeadingBaselineOffset = false,
            lineBreakMode = if (!allowWrap) NSLineBreakByTruncatingTail else NSLineBreakByWordWrapping,
            viewportWidthPx = vpW,
            viewportHeightPx = vpH
        )
        val (rawW, rawH) = attr.size().useContents { width to height }
        val singleW = if (textContent.isEmpty()) 0 else (ceil(rawW).toInt() + 8)
        val singleH = ceil(rawH).toInt().coerceAtLeast(16)
        val hasExplicitNewline = '\n' in textContent
        val naturalSize = if (hasExplicitNewline && textContent.isNotEmpty()) {
            val unboundedRect = attr.boundingRectWithSize(
                CGSizeMake(100000.0, 10000.0),
                options = NSStringDrawingUsesLineFragmentOrigin or NSStringDrawingUsesFontLeading,
                context = null
            )
            var (nw, nh) = unboundedRect.useContents {
                (ceil(size.width).toInt() + 8) to (ceil(size.height).toInt() + 2).coerceAtLeast(singleH)
            }
            val limit = maxLinesLimit
            if (limit != null && limit > 1) {
                nh = nh.coerceAtMost(singleH * limit)
            }
            Size(nw.coerceAtLeast(0), nh)
        } else {
            Size(singleW, singleH)
        }
        cachedSingleLineSize = naturalSize
        if (allowWrap && availW != null && textContent.isNotEmpty() && naturalSize.width > availW) {
            val wrapConstraintW = (availW - 8.0).coerceAtLeast(1.0)
            val wrapped = attr.boundingRectWithSize(
                CGSizeMake(wrapConstraintW, 10000.0),
                options = NSStringDrawingUsesLineFragmentOrigin or NSStringDrawingUsesFontLeading,
                context = null
            )
            var (ww, wh) = wrapped.useContents {
                (ceil(size.width).toInt() + 8).coerceAtMost(availW.toInt().coerceAtLeast(1)) to
                    (ceil(size.height).toInt() + 2).coerceAtLeast(singleH)
            }
            val limit = maxLinesLimit
            if (limit != null && limit > 1) {
                wh = wh.coerceAtMost(singleH * limit)
            }
            return Size(ww.coerceAtLeast(0), wh).also {
                if (cachedWrappedAvailW != availWInt && cachedWrappedSize != null) {
                    cachedWrappedAvailW2 = cachedWrappedAvailW
                    cachedWrappedSize2 = cachedWrappedSize
                }
                cachedWrappedAvailW = availWInt!!
                cachedWrappedSize = it
            }
        }
        return naturalSize
    }

    override fun setText(text: String) {
        if (!MacosAppKitDispatch.isMainThread()) {
            super.setText(text)
            MacosAppKitDispatch.onMainOrDefer {
                if (isDisposed) return@onMainOrDefer
                invalidateMeasureCache()
                lastPreferredMaxLayoutWidth = Double.NaN
                syncActiveView()
            }
            return
        }
        invalidateMeasureCache()
        lastPreferredMaxLayoutWidth = Double.NaN
        super.setText(text)
        syncActiveView()
    }

    override fun setMaxLines(maxLines: Int?) {
        if (!MacosAppKitDispatch.isMainThread()) {
            super.setMaxLines(maxLines)
            MacosAppKitDispatch.onMainOrDefer {
                if (isDisposed) return@onMainOrDefer
                invalidateMeasureCache()
                syncActiveView()
            }
            return
        }
        invalidateMeasureCache()
        super.setMaxLines(maxLines)
        syncActiveView()
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) onNativeBoundsChanged(nativeWidget.bounds)
            }
            return
        }
        if (labelView == null && badgeView == null) {
            mountActiveView(isInitial = true)
        }
        val v = (labelView ?: badgeView) ?: return
        if (typographyDependsOnViewport()) {
            val packedVp = resolveViewportSizePacked()
        val vpW = (packedVp ushr 32).toInt().toFloat()
        val vpH = (packedVp and 0xFFFFFFFFL).toInt().toFloat()
            syncViewportTypographyViewIfStale(true, vpW, vpH)
        }
        labelView?.let { lf ->
            val desiredPrefMaxW = if (!isSingleLineMode() && rect.width > 0) {
                rect.width.toDouble()
            } else {
                0.0
            }
            if (lastPreferredMaxLayoutWidth != desiredPrefMaxW) {
                lf.setPreferredMaxLayoutWidth(desiredPrefMaxW)
                lastPreferredMaxLayoutWidth = desiredPrefMaxW
            }
        }
        MacosAppKitDispatch.applyFrameAndTransform(
            v,
            rect,
            nativeWidget.cssTransform,
            useAlignmentRectExpansion = false,
            knownHandle = nativeWidget
        )
        badgeView?.let { bv ->
            if (rect.width != lastBadgeBoundsW || rect.height != lastBadgeBoundsH) {
                lastBadgeBoundsW = rect.width
                lastBadgeBoundsH = rect.height
                bv.syncBadge()
            }
        }
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            val view = (labelView ?: badgeView) ?: return@onMainOrDefer
            view.setHidden(!visible)
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            try {
                view.layer?.let { l ->
                    if (l.hidden == visible) l.hidden = !visible
                }
            } finally {
                CATransaction.commit()
            }
            if (visible && !view.isHiddenOrHasHiddenAncestor()) {
                labelView?.recoverAfterDisplayOrScaleChange()
                badgeView?.recoverAfterDisplayOrScaleChange()
                view.displayIfNeeded()
            }
        }
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            (labelView ?: badgeView)?.setAlphaValue(opacity.coerceIn(0f, 1f).toDouble())
        }
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            (labelView ?: badgeView)?.setToolTip(tooltip)
        }
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            (labelView ?: badgeView)?.let { v -> v.window?.invalidateCursorRectsForView(v) }
        }
    }

    override fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.cssTransform = transform
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            val v = (labelView ?: badgeView) ?: return@onMainOrDefer
            MacosAppKitDispatch.applyFrameAndTransform(
                v,
                nativeWidget.bounds,
                nativeWidget.cssTransform,
                useAlignmentRectExpansion = false,
                knownHandle = nativeWidget
            )
        }
    }

    override fun onNativeStyleSynced() {
        syncActiveView()
    }

    override fun dispose() {
        val lv = labelView
        val bv = badgeView
        labelView = null
        badgeView = null
        MacosAppKitDispatch.onMainOrDefer {
            lv?.removeFromSuperview()
            bv?.surfaceSupport?.clearSurface()
            bv?.removeFromSuperview()
        }
        super.dispose()
    }
}
