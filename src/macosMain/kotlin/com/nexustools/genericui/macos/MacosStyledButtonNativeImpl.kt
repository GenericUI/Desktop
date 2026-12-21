@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopStyledButtonNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.ui.GlassSurfaceStyle
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.genericui.style.transition.CssTransitionSpec
import kotlinx.cinterop.CValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSCompositingOperation
import platform.AppKit.NSControl
import platform.AppKit.NSEvent
import platform.AppKit.NSFontAttributeName
import platform.AppKit.NSLineBreakByTruncatingTail
import platform.AppKit.NSTextAlignment
import platform.AppKit.NSTextAlignmentCenter
import platform.AppKit.NSTextAlignmentLeft
import platform.AppKit.NSTextAlignmentRight
import platform.AppKit.NSView
import platform.AppKit.drawInRect
import platform.AppKit.size
import platform.CoreGraphics.CGPoint
import platform.Foundation.NSAttributedString
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect
import platform.Foundation.create
import platform.QuartzCore.CALayer
import platform.QuartzCore.CATransaction
import kotlin.math.ceil
import kotlin.math.roundToInt

internal data class StyledButtonContentLayout(
    val startX: Double,
    val iconY: Double,
    val textX: Double,
    val textY: Double,
    val availW: Double,
    val drawH: Double
)

internal fun computeStyledButtonContentLayout(
    boundsW: Double,
    boundsH: Double,
    padLeft: Double,
    padRight: Double,
    padTop: Double,
    padBottom: Double,
    iconW: Double,
    iconH: Double,
    gap: Double,
    textW: Double,
    textH: Double,
    ascender: Double,
    capHeight: Double,
    alignment: NSTextAlignment
): StyledButtonContentLayout {
    val contentX = if (boundsW > padLeft + padRight) padLeft else 0.0
    val contentW = if (boundsW > padLeft + padRight) (boundsW - padLeft - padRight) else boundsW
    val contentY = if (boundsH > padTop + padBottom) padTop else 0.0
    val contentH = if (boundsH > padTop + padBottom) (boundsH - padTop - padBottom) else boundsH
    val totalW = iconW + gap + textW
    val startX = when (alignment) {
        NSTextAlignmentCenter -> contentX + ((contentW - totalW) * 0.5).coerceAtLeast(0.0)
        NSTextAlignmentRight -> contentX + (contentW - totalW).coerceAtLeast(0.0)
        else -> contentX
    }
    val iconY = contentY + ((contentH - iconH) * 0.5).coerceAtLeast(0.0)
    val textX = startX + iconW + gap
    val textY = if (ascender > 0.0 && capHeight > 0.0) {
        contentY + (contentH * 0.5) - (ascender - capHeight * 0.5)
    } else {
        contentY + (contentH - textH) * 0.5
    }
    val availW = (contentX + contentW - textX).coerceAtLeast(0.0)
    val drawH = maxOf(textH + 2.0, contentY + contentH - textY)
    return StyledButtonContentLayout(
        startX = startX,
        iconY = iconY,
        textX = textX,
        textY = textY,
        availW = availW,
        drawH = drawH
    )
}

internal class MacosStyledButtonControl(
    private val owner: MacosStyledButtonNativeImpl,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 96.0, 34.0)
) : NSControl(frameRect) {

    val surfaceSupport = MacosSurfaceLayerSupport(this)
    private val interactionController = MacosViewInteractionController(owner, this) { owner.hasWheelListener() }
    val hoverInteractionController: MacosViewInteractionController
        get() = interactionController
    val foregroundView = MacosForegroundDrawView({ drawForeground() })

    init {
        setWantsLayer(true)
        addSubview(foregroundView)
        interactionController.onVisualStateChanged = {
            owner.setHoveredState(interactionController.isHovered)
        }
    }

    override fun setFrame(frame: CValue<NSRect>) {
        super.setFrame(frame)
        foregroundView.syncToHost(this)
    }

    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
        if (window != null) {
            owner.syncVisualsOnWindowAttach()
        }
        if (owner.nativeWidget.attributes["cursor"] != null || owner.nativeWidget.attributes["customCursor"] != null) {
            window?.invalidateCursorRectsForView(this)
        }
    }

    override fun layout() {
        super.layout()
        owner.syncGlassBackdropFrameOnLayout()
        surfaceSupport.refreshBackdropUnderlayFromLayout()
        foregroundView.syncToHost(this)
    }

    override fun isFlipped(): Boolean = true

    override fun wantsUpdateLayer(): Boolean = true

    override fun updateLayer() {
        // Surface layers are updated eagerly on visual/state/window-attach passes;
        // mutating subviews or calling setNeedsDisplay inside updateLayer() re-dirties Core Animation.
    }

    override fun acceptsFirstMouse(event: NSEvent?): Boolean = true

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

    private fun drawForeground() {
        val text = owner.getText()
        val iconRes = owner.getIconResource()
        val iconSpec = owner.getIcon()
        val resolved = owner.resolveCurrentVisuals()
        val darkTheme = MacosAppKitAppearance.isDarkTheme(owner.nativeWidget)
        var textColor = resolved.textColor ?: if (darkTheme) RgbaColor.WHITE else RgbaColor(24, 24, 27, 255)
        if (!owner.nativeWidget.enabled && owner.getOpacityInternal() >= 0.99f) {
            textColor = textColor.copy(a = (textColor.a * 0.55f).roundToInt().coerceIn(0, 255))
        }

        val font = MacosAppKitAppearance.resolveFont(
            style = owner.lastComputedStyleSnapshot(),
            snapshot = owner.currentStyleSnapshot,
            defaultSizePt = 13.0,
            defaultBold = false
        )
        val attrStr = MacosAppKitAppearance.buildAttributedString(
            text = text,
            style = owner.lastComputedStyleSnapshot(),
            textColor = textColor,
            defaultFont = font,
            alignment = NSTextAlignmentLeft,
            applyLineHeight = false,
            lineBreakMode = NSLineBreakByTruncatingTail
        )

        val (bw, bh) = bounds.useContents { size.width to size.height }
        val iconPx = when (owner.currentStyleSnapshot.size) {
            BootstrapSize.SM -> 14
            BootstrapSize.LG -> 18
            else -> 16
        }
        val iconImg = when {
            iconRes != null -> MacosAppKitAppearance.resolveNsImage(iconRes, desiredPx = iconPx, tintColor = textColor)
            !iconSpec.isNullOrBlank() -> MacosAppKitAppearance.resolveNsImage(iconSpec, desiredPx = iconPx, tintColor = textColor)
            else -> null
        }

        val textSize = if (text.isNotEmpty()) attrStr.size().useContents { width to height } else 0.0 to 0.0
        val gap = if (iconImg != null && text.isNotEmpty()) 6.0 else 0.0
        val iconW = if (iconImg != null) iconPx.toDouble() else 0.0
        val pad = resolved.padding
        val contentLayout = computeStyledButtonContentLayout(
            boundsW = bw,
            boundsH = bh,
            padLeft = pad?.left?.toDouble() ?: 0.0,
            padRight = pad?.right?.toDouble() ?: 0.0,
            padTop = pad?.top?.toDouble() ?: 0.0,
            padBottom = pad?.bottom?.toDouble() ?: 0.0,
            iconW = iconW,
            iconH = iconPx.toDouble(),
            gap = gap,
            textW = textSize.first,
            textH = textSize.second,
            ascender = font.ascender,
            capHeight = font.capHeight,
            alignment = MacosAppKitAppearance.resolveAlignment(owner.lastComputedStyleSnapshot(), NSTextAlignmentCenter)
        )

        if (iconImg != null) {
            iconImg.drawInRect(
                dstSpacePortionRect = NSMakeRect(contentLayout.startX, contentLayout.iconY, iconPx.toDouble(), iconPx.toDouble()),
                fromRect = NSMakeRect(0.0, 0.0, 0.0, 0.0),
                operation = NSCompositingOperation.NSCompositingOperationSourceOver,
                fraction = 1.0,
                respectFlipped = true,
                hints = null
            )
        }
        if (text.isNotEmpty()) {
            attrStr.drawInRect(
                NSMakeRect(contentLayout.textX, contentLayout.textY, contentLayout.availW, contentLayout.drawH)
            )
        }
    }
}

/**
 * macOS AppKit retained [NSControl] implementation of [DesktopStyledButtonNativeImpl].
 */
internal class MacosStyledButtonNativeImpl(
    nativeWidget: MacosViewHandle,
    classPrefix: String = "styled-btn"
) : DesktopStyledButtonNativeImpl<MacosViewHandle>(nativeWidget, classPrefix) {

    private var buttonControl: MacosStyledButtonControl? = null
    private val glassBackdropSupport = MacosGlassBackdropSupport(this)

    internal fun hasWheelListener(): Boolean = onWheelListener != null
    private var lastVisualBoundsW: Int = -1
    private var lastVisualBoundsH: Int = -1
    private var inUpdateLayerSync: Boolean = false
    private var lastSyncedVisualLayer: CALayer? = null
    private var lastSyncedVisualDarkTheme: Boolean? = null
    private var lastSyncedBackdropCount: Int = -1
    private var lastSyncedGlassBackdrop: NSView? = null

    internal fun syncVisualsOnWindowAttach() {
        val ctrl = buttonControl ?: return
        if (inUpdateLayerSync || isDisposed) return
        val isDark = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        if (ctrl.layer != null && isSameObjcObject(ctrl.layer, lastSyncedVisualLayer) && lastSyncedVisualDarkTheme == isDark) return
        inUpdateLayerSync = true
        try {
            syncMacosStyledButtonVisuals()
        } finally {
            inUpdateLayerSync = false
        }
    }
    private var cachedMeasureText: String? = null
    private var cachedMeasureIcon: String? = null
    private var cachedMeasureIconResId: Int? = null
    private var cachedMeasureComputed: ComputedStyle? = null
    private var cachedMeasureSnapshot: com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot? = null
    private var cachedMeasureWidthPx: Int? = null
    private var cachedMeasureHeightPx: Int? = null
    private var cachedMeasureMinWidthPx: Int? = null
    private var cachedMeasureMinHeightPx: Int? = null
    private var cachedMeasurePadding: com.nexustools.genericui.geometry.EdgeInsets? = null
    private var cachedMeasureSize: Size? = null

    init {
        nativeWidget.viewMaterializer = {
            ensureButtonControl().also { syncMacosStyledButtonVisuals() }
        }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureButtonControl()
            syncMacosStyledButtonVisuals()
        }
    }

    internal val currentStyleSnapshot: BootstrapStyleSnapshot
        get() = styleSnapshot

    internal fun lastComputedStyleSnapshot(): ComputedStyle? = lastComputedStyle

    private fun ensureButtonControl(): MacosStyledButtonControl {
        buttonControl?.let { existing ->
            if (nativeWidget.nsView == null) nativeWidget.nsView = existing
            return existing
        }
        val ctrl = MacosStyledButtonControl(this)
        buttonControl = ctrl
        nativeWidget.nsView = ctrl
        ctrl.setEnabled(nativeWidget.enabled)
        ctrl.setHidden(!nativeWidget.visible)
        ctrl.setToolTip(nativeWidget.tooltipText)
        return ctrl
    }

    private fun syncMacosStyledButtonVisuals() {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { syncMacosStyledButtonVisuals() }
            return
        }
        val ctrl = ensureButtonControl()
        lastVisualBoundsW = nativeWidget.bounds.width
        lastVisualBoundsH = nativeWidget.bounds.height
        val isDark = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        val resolved = resolveCurrentVisuals()
        val computed = lastComputedStyle

        ctrl.setEnabled(nativeWidget.enabled)
        ctrl.setAlphaValue(getOpacityInternal().coerceIn(0f, 1f).toDouble())

        val (bw, bh) = ctrl.bounds.useContents { size.width to size.height }
        val targetW = if (bw > 0.0) bw else nativeWidget.bounds.width.coerceAtLeast(0).toDouble()
        val targetH = if (bh > 0.0) bh else nativeWidget.bounds.height.coerceAtLeast(0).toDouble()
        glassBackdropSupport.syncForHost(ctrl, targetW, targetH)

        ctrl.surfaceSupport.applyStyledVisuals(
            spec = resolved,
            cornerRadii = computed?.borderRadius,
            boxShadow = computed?.boxShadow?.shadows?.firstOrNull(),
            isFocused = isFocusedState(),
            clipOverflow = false,
            darkTheme = isDark,
            effectiveBackdropFilter = nativeWidget.attributes["backdropFilter"] as? CssFilter,
            effectiveForegroundFilter = nativeWidget.attributes["cssFilter"] as? CssFilter
        )
        lastSyncedVisualLayer = ctrl.layer
        lastSyncedVisualDarkTheme = isDark
        val surfacePinned = ctrl.surfaceSupport.pinnedBackdropSubviews()
        val glassView = glassBackdropSupport.activeBackdropView()
        val pinned = ArrayList<NSView>(1 + surfacePinned.size)
        glassView?.let { pinned.add(it) }
        pinned.addAll(surfacePinned)
        val fgViews = listOf(ctrl.foregroundView)
        if (pinned.size != lastSyncedBackdropCount ||
            !isSameObjcObject(lastSyncedGlassBackdrop, glassView) ||
            !MacosAppKitDispatch.isChildViewHierarchyInSync(ctrl, fgViews, pinned)
        ) {
            MacosAppKitDispatch.syncChildViewHierarchy(
                parentView = ctrl,
                orderedChildViews = fgViews,
                pinnedBackViews = pinned
            )
            lastSyncedBackdropCount = pinned.size
            lastSyncedGlassBackdrop = glassView
        }
        ctrl.foregroundView.syncToHost(ctrl, forceRedraw = true)
        ctrl.setNeedsDisplay(true)
    }

    internal fun syncGlassBackdropFrameOnLayout() {
        glassBackdropSupport.syncFrame(buttonControl)
    }

    override fun setGlassSurfaceAppearance(
        style: GlassSurfaceStyle,
        cornerRadiusPx: Float?,
        isFloatingChrome: Boolean
    ) {
        super.setGlassSurfaceAppearance(style, cornerRadiusPx, isFloatingChrome)
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer {
                if (!isDisposed) syncMacosStyledButtonVisuals()
            }
            return
        }
        syncMacosStyledButtonVisuals()
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val text = getText()
        val icon = getIcon()
        val iconResId = getIconResource()?.id
        val resolved = resolveCurrentVisuals()
        val cached = cachedMeasureSize
        if (cached != null &&
            cachedMeasureText == text &&
            cachedMeasureIcon == icon &&
            cachedMeasureIconResId == iconResId &&
            cachedMeasureComputed === lastComputedStyle &&
            cachedMeasureSnapshot == styleSnapshot &&
            cachedMeasureWidthPx == resolved.widthPx &&
            cachedMeasureHeightPx == resolved.heightPx &&
            cachedMeasureMinWidthPx == resolved.minWidthPx &&
            cachedMeasureMinHeightPx == resolved.minHeightPx &&
            cachedMeasurePadding == resolved.padding
        ) {
            return cached
        }
        val explicitW = resolved.widthPx?.coerceAtLeast(resolved.minWidthPx ?: 0)
        val explicitH = resolved.heightPx?.coerceAtLeast(resolved.minHeightPx ?: 0)
        val hasIcon = iconResId != null || !icon.isNullOrBlank()
        val pad = resolved.padding ?: getEffectivePaddingInsets(
            referenceWidthPx = maxWidth ?: nativeWidget.bounds.width.toFloat(),
            referenceHeightPx = maxHeight ?: nativeWidget.bounds.height.toFloat()
        )
        val measured = if (explicitW != null && explicitH != null) {
            Size(explicitW, explicitH)
        } else if (text.isEmpty() && !hasIcon) {
            Size(
                explicitW ?: (pad.left + pad.right).coerceAtLeast(resolved.minWidthPx ?: 0),
                explicitH ?: (pad.top + pad.bottom).coerceAtLeast(resolved.minHeightPx ?: 0)
            )
        } else {
            val font = MacosAppKitAppearance.resolveFont(lastComputedStyle, styleSnapshot, 13.0, false)
            val textW = if (text.isNotEmpty()) {
                val attrs = mapOf<Any?, Any?>(NSFontAttributeName to font)
                NSAttributedString.create(text, attrs).size().useContents { ceil(width).toInt() }
            } else {
                0
            }
            val iconW = if (hasIcon) 20 else 0
            val padX = if (resolved.padding != null) (pad.left + pad.right) else (pad.left + pad.right).coerceAtLeast(16)
            val padY = if (resolved.padding != null) (pad.top + pad.bottom) else (pad.top + pad.bottom).coerceAtLeast(10)
            Size(
                explicitW ?: (textW + iconW + padX).coerceAtLeast(resolved.minWidthPx ?: 36),
                explicitH ?: (18 + padY).coerceAtLeast(resolved.minHeightPx ?: 28)
            )
        }
        cachedMeasureText = text
        cachedMeasureIcon = icon
        cachedMeasureIconResId = iconResId
        cachedMeasureComputed = lastComputedStyle
        cachedMeasureSnapshot = styleSnapshot
        cachedMeasureWidthPx = resolved.widthPx
        cachedMeasureHeightPx = resolved.heightPx
        cachedMeasureMinWidthPx = resolved.minWidthPx
        cachedMeasureMinHeightPx = resolved.minHeightPx
        cachedMeasurePadding = resolved.padding
        cachedMeasureSize = measured
        return measured
    }

    private fun hasBoundsDependentVisualEffects(
        ctrl: MacosStyledButtonControl,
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
        return ctrl.surfaceSupport.hasBoundsDependentVisuals(prevW, prevH, newW, newH)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { onNativeBoundsChanged(nativeWidget.bounds) }
            return
        }
        val ctrl = ensureButtonControl()
        MacosAppKitDispatch.applyFrameAndTransform(
            ctrl,
            rect,
            nativeWidget.cssTransform,
            useAlignmentRectExpansion = false,
            knownHandle = nativeWidget
        )
        val prevW = lastVisualBoundsW
        val prevH = lastVisualBoundsH
        if (rect.width != prevW || rect.height != prevH) {
            lastVisualBoundsW = rect.width
            lastVisualBoundsH = rect.height
            glassBackdropSupport.syncFrame(ctrl)
            if (hasBoundsDependentVisualEffects(ctrl, prevW, prevH, rect.width, rect.height)) {
                syncMacosStyledButtonVisuals()
            } else {
                ctrl.foregroundView.syncToHost(ctrl, forceRedraw = true)
            }
        }
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        MacosAppKitDispatch.onMainOrDefer {
            if (isDisposed) return@onMainOrDefer
            val ctrl = buttonControl ?: return@onMainOrDefer
            ctrl.setHidden(!visible)
            ctrl.surfaceSupport.syncHostAndSubsurfaceLayerVisibility()
            if (visible && !ctrl.isHiddenOrHasHiddenAncestor()) {
                ctrl.surfaceSupport.refreshBackdropUnderlayIfNeeded(force = true)
                ctrl.foregroundView.syncToHost(ctrl, forceRedraw = true)
            }
        }
    }

    override fun onNativeEnabledChanged(enabled: Boolean) {
        syncMacosStyledButtonVisuals()
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        MacosAppKitDispatch.onMainOrDefer {
            buttonControl?.setAlphaValue(opacity.coerceIn(0f, 1f).toDouble())
        }
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        buttonControl?.setToolTip(tooltip)
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        buttonControl?.let { v -> v.window?.invalidateCursorRectsForView(v) }
    }

    override fun onNativeZIndexChanged(zIndex: Int) {
        (nativeWidget.parentWidget?.attributes?.get("nativeImpl") as? DesktopBaseContainerNativeImpl<*>)
            ?.onChildZIndexInvalidated()
        nativeWidget.requestRetainedRelayout()
    }

    override fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.cssTransform = transform
        val ctrl = buttonControl ?: return
        MacosAppKitDispatch.applyFrameAndTransform(
            ctrl,
            nativeWidget.bounds,
            transform,
            useAlignmentRectExpansion = false,
            knownHandle = nativeWidget
        )
    }

    override fun onNativeStyleSynced() {
        cachedMeasureSize = null
        syncMacosStyledButtonVisuals()
    }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        MacosFocusSupport.syncViewFirstResponder(
            targetView = buttonControl,
            focused = isFocusedState(),
            effectivelyFocusable = nativeWidget.isEffectivelyFocusable(),
            enabled = nativeWidget.enabled
        )
        syncMacosStyledButtonVisuals()
    }

    override fun setText(text: String) {
        super.setText(text)
        cachedMeasureSize = null
        syncMacosStyledButtonVisuals()
    }

    override fun setIcon(icon: String?) {
        super.setIcon(icon)
        cachedMeasureSize = null
        syncMacosStyledButtonVisuals()
    }

    override fun setIconResource(resId: ResourceID?) {
        super.setIconResource(resId)
        cachedMeasureSize = null
        syncMacosStyledButtonVisuals()
    }

    override fun setAttribute(name: String, value: String?) {
        super.setAttribute(name, value)
        if (name == "backdrop-filter" || name == "backdropFilter") {
            val parsed = CssFilter.parse(value)
            setBaseVisuals(
                getBaseVisuals().copy(
                    backdropBlurPx = parsed?.blur?.resolvePx(),
                    backdropFilter = parsed
                )
            )
        } else if (name == "backdropBlurPx" || name == "data-backdrop-blur-px") {
            val px = value?.trim()?.removeSuffix("px")?.toFloatOrNull()
            val cur = getBaseVisuals()
            val nextBf = cur.backdropFilter?.copy(
                blur = px?.takeIf { it > 0f }?.let { com.nexustools.genericui.style.css.CssLength.px(it) }
            )
            setBaseVisuals(cur.copy(backdropBlurPx = px, backdropFilter = nextBf))
        } else if (name == "filter") {
            val parsed = CssFilter.parse(value)
            setBaseVisuals(getBaseVisuals().copy(filter = parsed))
        } else if (name == "data-style-engine") {
            syncMacosStyledButtonVisuals()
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
        val ctrl = buttonControl
        buttonControl = null
        glassBackdropSupport.dispose()
        MacosAppKitDispatch.onMainOrDefer {
            ctrl?.surfaceSupport?.clearSurface()
            ctrl?.removeFromSuperview()
        }
        super.dispose()
    }
}
