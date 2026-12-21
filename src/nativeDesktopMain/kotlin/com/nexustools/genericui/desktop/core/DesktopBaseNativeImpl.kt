package com.nexustools.genericui.desktop.core

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.desktop.dock.DesktopDockWindowNativeImpl
import com.nexustools.genericui.desktop.lazy.DesktopLazyGridNativeImpl
import com.nexustools.genericui.desktop.lazy.DesktopLazyListNativeImpl
import com.nexustools.genericui.desktop.shell.DesktopWindowNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopScrollViewNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopStyledComponentNativeImpl
import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.enums.css.*
import com.nexustools.genericui.enums.ui.GlassSurfaceStyle
import com.nexustools.genericui.enums.ui.Orientation
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.*
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.style.mapper.BootstrapClassMapper
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.genericui.style.policy.AestheticStylePolicy
import com.nexustools.genericui.style.transition.CssTransitionSpec
import kotlin.math.roundToInt

/**
 * Shared desktop base implementation of [NativeImpl] supporting dual-mode Bootstrap 5 enum styling,
 * strict user CSS class isolation (`customClasses`), [ComponentStyle], [ComponentBootstrap],
 * [CssCustomCursor], geometry, visibility, and input event callbacks across `:windows`, `:macos`,
 * `:gtk`, and `:kde`.
 */
open class DesktopBaseNativeImpl<out W : DesktopNativeWidget>(
    override val nativeWidget: W,
    override val componentClassPrefix: String = ""
) : NativeImpl<W> {

    protected var styleSnapshot: BootstrapStyleSnapshot =
        BootstrapStyleSnapshot(componentPrefix = componentClassPrefix)

    private var cachedClassTokens: Set<String>? = null
    private var cachedClassString: String? = null

    protected var lastComputedStyle: ComputedStyle? = null
    protected var lastComponentStyle: ComponentStyle? = null
    protected var lastBootstrap: ComponentBootstrap? = null
    protected var customCursorState: CssCursorValue? = null
    private var cachedEffectiveBase: ComputedStyle? = null
    private var cachedEffectiveHovered: Boolean = false
    private var cachedEffectiveFocused: Boolean = false
    private var cachedEffectiveActive: Boolean = false
    private var cachedEffectiveEnabled: Boolean = true
    private var cachedEffectiveResult: ComputedStyle? = null
    private var backgroundGradientState: Gradient? = null
    private var backgroundColorState: RgbaColor? = null

    private var hoveredState: Boolean = false
    private var focusedState: Boolean = false
    private var activePressedState: Boolean = false
    private var focusableState: Boolean = true
    private var explicitPadding: EdgeInsets? = null
    private var explicitMargin: EdgeInsets? = null
    private var cachedCustomStyleEngineTreeVer: Long = -1L
    private var cachedCustomStyleEngineVer: Long = -1L
    private var cachedCustomStyleEngineValue: Boolean = false

    var antialiasing: Boolean = true
        set(value) {
            field = value
            nativeWidget.attributes["antialiasing"] = value
        }

    protected var onClickListener: (() -> Unit)? = null
    internal var bubblesClickEventsState: Boolean = true
    protected var onDoubleClickListener: (() -> Unit)? = null
    protected var onContextMenuListener: ((PointerEvent) -> Unit)? = null
    protected var onPointerDownListener: ((PointerEvent) -> Unit)? = null
    protected var onPointerMoveListener: ((PointerEvent) -> Unit)? = null
    protected var onPointerUpListener: ((PointerEvent) -> Unit)? = null
    protected var onPointerEnterListener: ((PointerEvent) -> Unit)? = null
    protected var onPointerLeaveListener: ((PointerEvent) -> Unit)? = null
    protected var onWheelListener: ((WheelEvent) -> Unit)? = null
    internal fun hasWheelListenerAttached(): Boolean = onWheelListener != null
    protected var onKeyDownListener: ((KeyEvent) -> Unit)? = null
    protected var onKeyUpListener: ((KeyEvent) -> Unit)? = null

    private class CompStyleNonBoxSnapshot {
        var backgroundColor: RgbaColor? = null
        var backgroundImage: CssBackgroundImage? = null
        var color: RgbaColor? = null
        var accentColor: RgbaColor? = null
        var opacity: Float? = null
        var display: CssDisplay? = null
        var visibility: CssVisibility? = null
        var position: CssPosition? = null
        var minWidth: CssLength? = null
        var minHeight: CssLength? = null
        var maxWidth: CssLength? = null
        var maxHeight: CssLength? = null
        var margin: CssEdgeLengths? = null
        var marginTop: CssLength? = null
        var marginRight: CssLength? = null
        var marginBottom: CssLength? = null
        var marginLeft: CssLength? = null
        var padding: CssEdgeLengths? = null
        var paddingTop: CssLength? = null
        var paddingRight: CssLength? = null
        var paddingBottom: CssLength? = null
        var paddingLeft: CssLength? = null
        var borderWidth: CssEdgeLengths? = null
        var borderStyle: CssBorderStyle? = null
        var borderColor: RgbaColor? = null
        var borderRadius: CssCornerRadii? = null
        var boxShadow: CssShadowList? = null
        var textShadow: CssShadowList? = null
        var fontSize: CssLength? = null
        var fontWeight: FontWeight? = null
        var fontWeightNumeric: Int? = null
        var flexDirection: FlexDirection? = null
        var flexWrap: FlexWrap? = null
        var justifyContent: JustifyContent? = null
        var alignItems: AlignItems? = null
        var alignSelf: AlignSelf? = null
        var flexGrow: Float? = null
        var flexShrink: Float? = null
        var flexBasis: CssLength? = null
        var order: Int? = null
        var gap: CssLength? = null
        var rowGap: CssLength? = null
        var columnGap: CssLength? = null
        var overflow: OverflowBehavior? = null
        var overflowX: OverflowBehavior? = null
        var overflowY: OverflowBehavior? = null
        var cursor: CssCursorValue? = null
        var pointerEvents: CssPointerEvents? = null
        var aspectRatio: CssAspectRatio? = null
        var zIndex: Int? = null
        var transform: CssTransform? = null
        var filter: CssFilter? = null
        var backdropFilter: CssFilter? = null

        fun capture(style: ComponentStyle, low: Long, high: Long) {
            if ((low and BIT_BG_COLOR) != 0L) backgroundColor = style.backgroundColor
            if ((low and BIT_BG_IMAGE) != 0L) backgroundImage = style.backgroundImage
            if ((low and BIT_COLOR) != 0L) color = style.color
            if ((low and BIT_ACCENT_COLOR) != 0L) accentColor = style.accentColor
            if ((low and BIT_OPACITY) != 0L) opacity = style.opacity
            if ((low and BIT_DISPLAY) != 0L) display = style.display
            if ((low and BIT_VISIBILITY) != 0L) visibility = style.visibility
            if ((low and BIT_POSITION) != 0L) position = style.position
            if ((low and BIT_MIN_WIDTH) != 0L) minWidth = style.minWidth
            if ((low and BIT_MIN_HEIGHT) != 0L) minHeight = style.minHeight
            if ((low and BIT_MAX_WIDTH) != 0L) maxWidth = style.maxWidth
            if ((low and BIT_MAX_HEIGHT) != 0L) maxHeight = style.maxHeight
            if ((low and BIT_MARGIN) != 0L) margin = style.margin
            if ((low and BIT_MARGIN_TOP) != 0L) marginTop = style.marginTop
            if ((low and BIT_MARGIN_RIGHT) != 0L) marginRight = style.marginRight
            if ((low and BIT_MARGIN_BOTTOM) != 0L) marginBottom = style.marginBottom
            if ((low and BIT_MARGIN_LEFT) != 0L) marginLeft = style.marginLeft
            if ((low and BIT_PADDING) != 0L) padding = style.padding
            if ((low and BIT_PADDING_TOP) != 0L) paddingTop = style.paddingTop
            if ((low and BIT_PADDING_RIGHT) != 0L) paddingRight = style.paddingRight
            if ((low and BIT_PADDING_BOTTOM) != 0L) paddingBottom = style.paddingBottom
            if ((low and BIT_PADDING_LEFT) != 0L) paddingLeft = style.paddingLeft
            if ((low and BIT_BORDER_WIDTH) != 0L) borderWidth = style.borderWidth
            if ((low and BIT_BORDER_STYLE) != 0L) borderStyle = style.borderStyle
            if ((low and BIT_BORDER_COLOR) != 0L) borderColor = style.borderColor
            if ((low and BIT_BORDER_RADIUS) != 0L) borderRadius = style.borderRadius
            if ((low and BIT_BOX_SHADOW) != 0L) boxShadow = style.boxShadow
            if ((low and BIT_TEXT_SHADOW) != 0L) textShadow = style.textShadow
            if ((low and BIT_FONT_SIZE) != 0L) fontSize = style.fontSize
            if ((low and BIT_FONT_WEIGHT) != 0L) {
                fontWeight = style.fontWeight
                fontWeightNumeric = style.fontWeightNumeric
            }
            if ((low and BIT_FLEX_DIRECTION) != 0L) flexDirection = style.flexDirection
            if ((low and BIT_FLEX_WRAP) != 0L) flexWrap = style.flexWrap
            if ((low and BIT_JUSTIFY_CONTENT) != 0L) justifyContent = style.justifyContent
            if ((low and BIT_ALIGN_ITEMS) != 0L) alignItems = style.alignItems
            if ((low and BIT_ALIGN_SELF) != 0L) alignSelf = style.alignSelf
            if ((low and BIT_FLEX_GROW) != 0L) flexGrow = style.flexGrow
            if ((low and BIT_FLEX_SHRINK) != 0L) flexShrink = style.flexShrink
            if ((low and BIT_FLEX_BASIS) != 0L) flexBasis = style.flexBasis
            if ((low and BIT_ORDER) != 0L) order = style.order

            if ((high and BIT_GAP) != 0L) gap = style.gap
            if ((high and BIT_ROW_GAP) != 0L) rowGap = style.rowGap
            if ((high and BIT_COLUMN_GAP) != 0L) columnGap = style.columnGap
            if ((high and BIT_OVERFLOW) != 0L) overflow = style.overflow
            if ((high and BIT_OVERFLOW_X) != 0L) overflowX = style.overflowX
            if ((high and BIT_OVERFLOW_Y) != 0L) overflowY = style.overflowY
            if ((high and BIT_CURSOR) != 0L) cursor = style.cursor
            if ((high and BIT_POINTER_EVENTS) != 0L) pointerEvents = style.pointerEvents
            if ((high and BIT_ASPECT_RATIO) != 0L) aspectRatio = style.aspectRatio
            if ((high and BIT_Z_INDEX) != 0L) zIndex = style.zIndex
            if ((high and BIT_TRANSFORM) != 0L) transform = style.transform
            if ((high and BIT_FILTER) != 0L) filter = style.filter
            if ((high and BIT_BACKDROP_FILTER) != 0L) backdropFilter = style.backdropFilter
        }

        fun matches(style: ComponentStyle, low: Long, high: Long): Boolean {
            if ((low and BIT_BG_COLOR) != 0L && backgroundColor != style.backgroundColor) return false
            if ((low and BIT_BG_IMAGE) != 0L && backgroundImage != style.backgroundImage) return false
            if ((low and BIT_COLOR) != 0L && color != style.color) return false
            if ((low and BIT_ACCENT_COLOR) != 0L && accentColor != style.accentColor) return false
            if ((low and BIT_OPACITY) != 0L && opacity != style.opacity) return false
            if ((low and BIT_DISPLAY) != 0L && display != style.display) return false
            if ((low and BIT_VISIBILITY) != 0L && visibility != style.visibility) return false
            if ((low and BIT_POSITION) != 0L && position != style.position) return false
            if ((low and BIT_MIN_WIDTH) != 0L && minWidth != style.minWidth) return false
            if ((low and BIT_MIN_HEIGHT) != 0L && minHeight != style.minHeight) return false
            if ((low and BIT_MAX_WIDTH) != 0L && maxWidth != style.maxWidth) return false
            if ((low and BIT_MAX_HEIGHT) != 0L && maxHeight != style.maxHeight) return false
            if ((low and BIT_MARGIN) != 0L && margin != style.margin) return false
            if ((low and BIT_MARGIN_TOP) != 0L && marginTop != style.marginTop) return false
            if ((low and BIT_MARGIN_RIGHT) != 0L && marginRight != style.marginRight) return false
            if ((low and BIT_MARGIN_BOTTOM) != 0L && marginBottom != style.marginBottom) return false
            if ((low and BIT_MARGIN_LEFT) != 0L && marginLeft != style.marginLeft) return false
            if ((low and BIT_PADDING) != 0L && padding != style.padding) return false
            if ((low and BIT_PADDING_TOP) != 0L && paddingTop != style.paddingTop) return false
            if ((low and BIT_PADDING_RIGHT) != 0L && paddingRight != style.paddingRight) return false
            if ((low and BIT_PADDING_BOTTOM) != 0L && paddingBottom != style.paddingBottom) return false
            if ((low and BIT_PADDING_LEFT) != 0L && paddingLeft != style.paddingLeft) return false
            if ((low and BIT_BORDER_WIDTH) != 0L && borderWidth != style.borderWidth) return false
            if ((low and BIT_BORDER_STYLE) != 0L && borderStyle != style.borderStyle) return false
            if ((low and BIT_BORDER_COLOR) != 0L && borderColor != style.borderColor) return false
            if ((low and BIT_BORDER_RADIUS) != 0L && borderRadius != style.borderRadius) return false
            if ((low and BIT_BOX_SHADOW) != 0L && boxShadow != style.boxShadow) return false
            if ((low and BIT_TEXT_SHADOW) != 0L && textShadow != style.textShadow) return false
            if ((low and BIT_FONT_SIZE) != 0L && fontSize != style.fontSize) return false
            if ((low and BIT_FONT_WEIGHT) != 0L && (fontWeight != style.fontWeight || fontWeightNumeric != style.fontWeightNumeric)) return false
            if ((low and BIT_FLEX_DIRECTION) != 0L && flexDirection != style.flexDirection) return false
            if ((low and BIT_FLEX_WRAP) != 0L && flexWrap != style.flexWrap) return false
            if ((low and BIT_JUSTIFY_CONTENT) != 0L && justifyContent != style.justifyContent) return false
            if ((low and BIT_ALIGN_ITEMS) != 0L && alignItems != style.alignItems) return false
            if ((low and BIT_ALIGN_SELF) != 0L && alignSelf != style.alignSelf) return false
            if ((low and BIT_FLEX_GROW) != 0L && flexGrow != style.flexGrow) return false
            if ((low and BIT_FLEX_SHRINK) != 0L && flexShrink != style.flexShrink) return false
            if ((low and BIT_FLEX_BASIS) != 0L && flexBasis != style.flexBasis) return false
            if ((low and BIT_ORDER) != 0L && order != style.order) return false

            if ((high and BIT_GAP) != 0L && gap != style.gap) return false
            if ((high and BIT_ROW_GAP) != 0L && rowGap != style.rowGap) return false
            if ((high and BIT_COLUMN_GAP) != 0L && columnGap != style.columnGap) return false
            if ((high and BIT_OVERFLOW) != 0L && overflow != style.overflow) return false
            if ((high and BIT_OVERFLOW_X) != 0L && overflowX != style.overflowX) return false
            if ((high and BIT_OVERFLOW_Y) != 0L && overflowY != style.overflowY) return false
            if ((high and BIT_CURSOR) != 0L && cursor != style.cursor) return false
            if ((high and BIT_POINTER_EVENTS) != 0L && pointerEvents != style.pointerEvents) return false
            if ((high and BIT_ASPECT_RATIO) != 0L && aspectRatio != style.aspectRatio) return false
            if ((high and BIT_Z_INDEX) != 0L && zIndex != style.zIndex) return false
            if ((high and BIT_TRANSFORM) != 0L && transform != style.transform) return false
            if ((high and BIT_FILTER) != 0L && filter != style.filter) return false
            if ((high and BIT_BACKDROP_FILTER) != 0L && backdropFilter != style.backdropFilter) return false
            return true
        }
    }

    private var batchAttachDepth: Int = 0
    private var batchStyleDirty: Boolean = false
    private var baseInitialized: Boolean = false
    private var lastDispatchedCursor: CssCursorValue? = null
    private var lastPointerEventsNone: Boolean = false
    private var lastEffectiveZIndex: Int = 0
    private var lastResolvedTransform: CssTransform? = null
    private var resolvedTransformInitialized: Boolean = false
    internal var layoutComputedStyleVersion: Long = 0L
    internal var structuralLayoutComputedStyleVersion: Long = 0L
    internal var structuralCompStyleVersion: Long = 0L
    private var cachedVpDep: Boolean = false
    private var cachedVpDepCompVer: Long = -1L
    private var cachedVpDepLayoutVer: Long = -1L
    private var cachedVpDepAttrVer: Long = -1L
    private var hasSyncedCompStyleOnce: Boolean = false
    private var lastCompNonBoxLow: Long = 0L
    private var lastCompNonBoxHigh: Long = 0L
    private var lastCompNonBoxExt: Long = 0L
    private var lastCompImpLow: Long = 0L
    private var lastCompImpHigh: Long = 0L
    private var lastCompImpExt: Long = 0L
    private var compStyleNonBoxSnapshot: CompStyleNonBoxSnapshot? = null
    private var cachedBootstrapColorTag: String? = null
    private var cachedBootstrapColorPrefix: String? = null
    private var cachedBootstrapColorAllowed: Boolean = false

    init {
        nativeWidget.attributes["nativeImpl"] = this
        nativeWidget.attributes["antialiasing"] = antialiasing
        syncStyleToNativeWidget()
        baseInitialized = true
    }

    // -------------------------------------------------------------------------
    // Retained Native Widget Lifecycle Hooks
    // -------------------------------------------------------------------------

    protected open fun onNativeBoundsChanged(rect: Rect) {
        nativeWidget.onUnhandledBoundsChanged(rect)
    }

    protected open fun onNativeVisibilityChanged(visible: Boolean) {
        nativeWidget.onUnhandledVisibilityChanged(visible)
    }

    protected open fun onNativeEnabledChanged(enabled: Boolean) {}

    protected open fun onNativeFocusableChanged(focusable: Boolean) {}

    protected open fun onNativeOpacityChanged(opacity: Float) {
        nativeWidget.onUnhandledOpacityChanged(opacity)
    }

    protected open fun onNativeTooltipChanged(tooltip: String?) {}

    protected open fun onNativeCursorChanged(cursor: CssCursorValue?) {}

    protected open fun onNativePointerEventsChanged(pointerEventsNone: Boolean) {}

    protected open fun onNativeZIndexChanged(zIndex: Int) {}

    protected open fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.onUnhandledTransformChanged(transform)
    }

    protected open fun onNativeStyleSynced() {}

    protected open fun onNativeInputListenersChanged() {}

    open val participatesInGlassUnderscroll: Boolean
        get() = false

    open fun onAutoGlassContentInsetsChanged(
        topPx: Float,
        bottomPx: Float,
        leftPx: Float,
        rightPx: Float
    ) {}

    val glassSurfaceStyle: GlassSurfaceStyle
        get() = nativeWidget.glassSurfaceStyle

    val glassSurfaceCornerRadiusPx: Float?
        get() = nativeWidget.glassSurfaceCornerRadiusPx

    val isFloatingGlassChrome: Boolean
        get() = nativeWidget.isFloatingGlassChrome

    override fun setGlassSurfaceAppearance(
        style: GlassSurfaceStyle,
        cornerRadiusPx: Float?,
        isFloatingChrome: Boolean
    ) {
        val floatingChanged = nativeWidget.isFloatingGlassChrome != isFloatingChrome
        nativeWidget.glassSurfaceStyle = style
        nativeWidget.glassSurfaceCornerRadiusPx = cornerRadiusPx
        nativeWidget.isFloatingGlassChrome = isFloatingChrome
        if (floatingChanged) {
            nativeWidget.bumpAttrMutationVersion()
            nativeWidget.notifyTreeInvalidated(visualOnly = false)
        }
    }

    fun notifyHostThemeChanged() {
        onNativeStyleSynced()
    }

    open fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        nativeWidget.preferredSize?.let { pref ->
            if (pref.width > 0 || pref.height > 0) {
                return pref
            }
        }
        val refW = maxWidth ?: nativeWidget.bounds.width.toFloat()
        val refH = maxHeight ?: nativeWidget.bounds.height.toFloat()
        val styleW = (nativeWidget.attributes["styleWidth"] as? CssLength)?.resolvePx(refW)?.roundToInt()
            ?: lastComponentStyle?.width?.resolvePx(refW)?.roundToInt()
        val styleH = (nativeWidget.attributes["styleHeight"] as? CssLength)?.resolvePx(refH)?.roundToInt()
            ?: lastComponentStyle?.height?.resolvePx(refH)?.roundToInt()
        val pad = getEffectivePaddingInsets(refW, refH)
        val bounds = nativeWidget.bounds
        val w = styleW ?: if (bounds.width > 0) bounds.width else (pad.left + pad.right)
        val h = styleH ?: if (bounds.height > 0) bounds.height else (pad.top + pad.bottom)
        return Size(w.coerceAtLeast(0), h.coerceAtLeast(0))
    }

    protected open fun onSyncStyledDelegateAfterBaseStyleUpdate() {}

    protected fun notifyStyleSyncedIfReady() {
        if (baseInitialized) {
            onNativeStyleSynced()
        }
    }

    protected fun syncPointerEventsAndZIndexHooks() {
        if (!baseInitialized) {
            lastPointerEventsNone = nativeWidget.isSelfPointerEventsNone()
            lastEffectiveZIndex = nativeWidget.effectiveZIndex()
            return
        }
        val peNone = nativeWidget.isSelfPointerEventsNone()
        if (lastPointerEventsNone != peNone) {
            lastPointerEventsNone = peNone
            onNativePointerEventsChanged(peNone)
        }
        val zIdx = nativeWidget.effectiveZIndex()
        if (lastEffectiveZIndex != zIdx) {
            lastEffectiveZIndex = zIdx
            (nativeWidget.parentWidget?.attributes?.get("nativeImpl") as? DesktopBaseContainerNativeImpl<*>)
                ?.onChildZIndexInvalidated()
            onNativeZIndexChanged(zIdx)
        }
    }

    internal fun setOpacityInternal(opacity: Float, notifyTree: Boolean = true) {
        applyResolvedOpacity(opacity, notifyTree = notifyTree)
    }

    internal fun notifyAttachedToParentContainer() {
        val zIdx = nativeWidget.effectiveZIndex()
        lastEffectiveZIndex = zIdx
        if (zIdx != 0) {
            onNativeZIndexChanged(zIdx)
        }
    }

    protected fun applyResolvedOpacity(opacity: Float, notifyTree: Boolean = false) {
        val clamped = opacity.coerceIn(0f, 1f)
        val changed = nativeWidget.opacity != clamped
        nativeWidget.opacity = clamped
        nativeWidget.attributes["opacity"] = clamped
        if (changed) {
            if (baseInitialized) {
                onNativeOpacityChanged(clamped)
            }
            if (notifyTree) {
                if (batchAttachDepth > 0) {
                    batchStyleDirty = true
                } else {
                    nativeWidget.notifyTreeInvalidated(visualOnly = true)
                }
            }
        }
    }

    protected fun applyCursor(cursor: CssCursorValue?, fallbackCssString: String? = null) {
        when (cursor) {
            is CssCustomCursor -> {
                nativeWidget.attributes["customCursor"] = cursor
                nativeWidget.attributes["cursor"] = cursor.fallback.cssValue
            }
            is CssCursor -> {
                nativeWidget.attributes.remove("customCursor")
                nativeWidget.attributes["cursor"] = cursor.cssValue
            }
            null -> {
                nativeWidget.attributes.remove("customCursor")
                if (fallbackCssString != null) {
                    nativeWidget.attributes["cursor"] = fallbackCssString
                } else {
                    nativeWidget.attributes.remove("cursor")
                }
            }
            else -> {
                nativeWidget.attributes.remove("customCursor")
                if (fallbackCssString != null) {
                    nativeWidget.attributes["cursor"] = fallbackCssString
                } else {
                    nativeWidget.attributes.remove("cursor")
                }
            }
        }
        if (lastDispatchedCursor != cursor) {
            lastDispatchedCursor = cursor
            if (baseInitialized) {
                onNativeCursorChanged(cursor)
            }
        }
    }

    override fun beginBatchAttach() {
        batchAttachDepth++
    }

    override fun endBatchAttach() {
        if (batchAttachDepth > 0) {
            batchAttachDepth--
            if (batchAttachDepth == 0 && batchStyleDirty) {
                batchStyleDirty = false
                syncStyleToNativeWidget()
                nativeWidget.notifyTreeInvalidated()
            }
        }
    }

    protected fun notifyTreeInvalidated() {
        if (batchAttachDepth > 0) {
            batchStyleDirty = true
            return
        }
        nativeWidget.notifyTreeInvalidated()
    }

    fun hasClickListener(): Boolean = onClickListener != null

    fun hasPrimaryPointerPressOrClickListener(): Boolean =
        onClickListener != null ||
            onDoubleClickListener != null ||
            onPointerDownListener != null ||
            onPointerUpListener != null

    fun hasContextMenuListener(): Boolean = onContextMenuListener != null

    fun hasPointerListeners(): Boolean =
        onPointerDownListener != null ||
            onPointerMoveListener != null ||
            onPointerUpListener != null ||
            onPointerEnterListener != null ||
            onPointerLeaveListener != null

    fun hasAnyInputListener(): Boolean =
        onClickListener != null ||
            onDoubleClickListener != null ||
            onContextMenuListener != null ||
            onPointerDownListener != null ||
            onPointerMoveListener != null ||
            onPointerUpListener != null ||
            onPointerEnterListener != null ||
            onPointerLeaveListener != null ||
            onWheelListener != null ||
            onKeyDownListener != null ||
            onKeyUpListener != null

    fun isPointerInteractionDisabled(): Boolean {
        if (nativeWidget.isSelfPointerEventsNone()) return true
        var cur: DesktopNativeWidget? = nativeWidget.parentWidget
        while (cur != null) {
            if (cur.isSubtreeHitTestBlocked()) return true
            cur = cur.parentWidget
        }
        return false
    }

    override fun setBubblesClickEvents(bubbles: Boolean) {
        bubblesClickEventsState = bubbles
    }

    open fun dispatchClick() {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            if (DesktopNativeWidget.interceptPopupClick(Float.NaN, Float.NaN, nativeWidget)) return
            onClickListener?.invoke()
        }
    }

    override fun setAttribute(name: String, value: String?) {
        if ((name.equals("backdrop-filter", ignoreCase = true) || name.equals("-webkit-backdrop-filter", ignoreCase = true)) &&
            !acceptsAestheticSkinStyles()
        ) {
            return
        }
        val prevValue = nativeWidget.attributes[name]
        if (value == null) {
            nativeWidget.attributes.remove(name)
        } else {
            nativeWidget.attributes[name] = value
        }
        if (name == "class" || name == "bootstrapClass") {
            if (batchAttachDepth > 0) {
                batchStyleDirty = true
            } else {
                nativeWidget.rebuildClassTokensCache(componentClassPrefix)
                syncBootstrapClassesAndStyles()
                nativeWidget.notifyTreeInvalidated()
            }
        } else {
            if (name == "pointerEvents" || name == "zIndex") {
                syncPointerEventsAndZIndexHooks()
            } else if (name == "data-style-engine") {
                syncBootstrapClassesAndStyles()
            }
            if (prevValue != value && !DesktopNativeWidget.isPureMetadataAttribute(name)) {
                notifyTreeInvalidated()
            }
        }
    }

    fun dispatchPointerDown(event: PointerEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            if (DesktopNativeWidget.interceptPopupPointerDown(event.x, event.y, nativeWidget)) return
            onPointerDownListener?.invoke(event)
        }
    }

    fun dispatchPointerMove(event: PointerEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onPointerMoveListener?.invoke(event)
        }
    }

    fun dispatchPointerUp(event: PointerEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            if (DesktopNativeWidget.interceptPopupPointerUp(event.x, event.y, nativeWidget)) return
            onPointerUpListener?.invoke(event)
        }
    }

    fun dispatchPointerEnter(event: PointerEvent = PointerEvent()) {
        if (!nativeWidget.enabled || isPointerInteractionDisabled()) return
        setHoveredState(true)
        onPointerEnterListener?.invoke(event)
    }

    fun dispatchPointerLeave(event: PointerEvent = PointerEvent()) {
        setHoveredState(false)
        onPointerLeaveListener?.invoke(event)
    }

    internal fun hasPointerMoveListener(): Boolean = onPointerMoveListener != null
    internal fun hasPointerEnterListener(): Boolean = onPointerEnterListener != null
    internal fun hasPointerLeaveListener(): Boolean = onPointerLeaveListener != null

    fun dispatchDoubleClick() {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onDoubleClickListener?.invoke()
        }
    }

    fun dispatchContextMenu(event: PointerEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onContextMenuListener?.invoke(event)
        }
    }

    fun performContextMenu(x: Float = 0f, y: Float = 0f): Boolean {
        val listener = onContextMenuListener ?: return false
        listener(PointerEvent(x = x, y = y, button = 2))
        return true
    }

    fun dispatchWheel(event: WheelEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onWheelListener?.invoke(event)
        }
    }

    open fun dispatchKeyDown(event: KeyEvent) {
        if (nativeWidget.enabled) {
            onKeyDownListener?.invoke(event)
        }
    }

    open fun dispatchKeyUp(event: KeyEvent) {
        if (nativeWidget.enabled) {
            onKeyUpListener?.invoke(event)
        }
    }

    internal fun invokeDirectPointerDown(event: PointerEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onPointerDownListener?.invoke(event)
        }
    }

    internal fun invokeDirectPointerMove(event: PointerEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onPointerMoveListener?.invoke(event)
        }
    }

    internal fun invokeDirectPointerUp(event: PointerEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onPointerUpListener?.invoke(event)
        }
    }

    internal fun invokeDirectClick() {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onClickListener?.invoke()
        }
    }

    internal fun invokeDirectDoubleClick() {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onDoubleClickListener?.invoke()
        }
    }

    internal fun invokeDirectContextMenu(event: PointerEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onContextMenuListener?.invoke(event)
        }
    }

    internal fun invokeDirectWheel(event: WheelEvent) {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            onWheelListener?.invoke(event)
        }
    }

    internal fun invokeDirectKeyDown(event: KeyEvent) {
        if (nativeWidget.enabled) {
            onKeyDownListener?.invoke(event)
        }
    }

    internal fun invokeDirectKeyUp(event: KeyEvent) {
        if (nativeWidget.enabled) {
            onKeyUpListener?.invoke(event)
        }
    }

    override val isDisposed: Boolean
        get() = nativeWidget.disposed

    override fun dispose() {
        DesktopNativeWidget.setViewportDependentWidget(nativeWidget, false)
        nativeWidget.disposed = true
        nativeWidget.clearChildWidgets()
    }

    protected open fun syncStyleToNativeWidget() {
        cachedClassTokens = null
        cachedClassString = null
        val userClassString = styleSnapshot.customClasses.joinToString(" ")
        val enumClassSet = BootstrapClassMapper.toEnumClassSet(styleSnapshot)
        nativeWidget.attributes["bootstrapClass"] = userClassString
        nativeWidget.attributes["enumClasses"] = enumClassSet
        nativeWidget.attributes["styleSnapshot"] = styleSnapshot
        if (styleSnapshot.display == DisplayMode.NONE) {
            if (nativeWidget.visible) {
                nativeWidget.visible = false
                if (baseInitialized) {
                    onNativeVisibilityChanged(false)
                }
            }
        } else if (styleSnapshot.visibility == BootstrapVisibility.INVISIBLE) {
            nativeWidget.attributes["visibilityHidden"] = true
        } else {
            nativeWidget.attributes.remove("visibilityHidden")
        }
        nativeWidget.rebuildClassTokensCache(componentClassPrefix)
        syncBootstrapClassesAndStyles()
    }

    protected open fun syncBootstrapClassesAndStyles() {
        val tokens = nativeWidget.cachedAllClassTokens

        // Sync padding and margin from explicit, StyledVisualSpec, ComponentStyle, ComputedStyle, or Bootstrap snapshot/tokens
        syncResolvedBoxSpacing(tokens)

        // Sync gap / row-gap / column-gap
        val gapPx = lastComponentStyle?.gap?.resolvePx()?.roundToInt()
            ?: styleSnapshot.gap?.toPixels()?.coerceAtLeast(0)
            ?: spacingTokenPx(tokens, TOKENS_GAP)
            ?: spacingTokenPx(tokens, TOKENS_G)
        if (gapPx != null) {
            nativeWidget.attributes["gapPx"] = gapPx
        }
        val rowGapPx = lastComponentStyle?.rowGap?.resolvePx()?.roundToInt()
            ?: styleSnapshot.rowGap?.toPixels()?.coerceAtLeast(0)
            ?: spacingTokenPx(tokens, TOKENS_ROW_GAP)
            ?: spacingTokenPx(tokens, TOKENS_GY)
        if (rowGapPx != null) {
            nativeWidget.attributes["rowGapPx"] = rowGapPx
        }
        val colGapPx = lastComponentStyle?.columnGap?.resolvePx()?.roundToInt()
            ?: styleSnapshot.columnGap?.toPixels()?.coerceAtLeast(0)
            ?: spacingTokenPx(tokens, TOKENS_COLUMN_GAP)
            ?: spacingTokenPx(tokens, TOKENS_GX)
        if (colGapPx != null) {
            nativeWidget.attributes["columnGapPx"] = colGapPx
        }

        // Sync display / flex properties
        when {
            styleSnapshot.display == DisplayMode.NONE || "d-none" in tokens -> {
                nativeWidget.attributes["display"] = "none"
                if (nativeWidget.visible) {
                    nativeWidget.visible = false
                    if (baseInitialized) {
                        onNativeVisibilityChanged(false)
                    }
                }
            }
            styleSnapshot.display == DisplayMode.FLEX || "d-flex" in tokens -> {
                nativeWidget.attributes["display"] = "flex"
            }
            styleSnapshot.display == DisplayMode.INLINE_FLEX || "d-inline-flex" in tokens -> {
                nativeWidget.attributes["display"] = "inline-flex"
            }
        }
        when {
            styleSnapshot.flexDirection == FlexDirection.COLUMN || "flex-column" in tokens ->
                nativeWidget.attributes["flexDirection"] = "column"
            styleSnapshot.flexDirection == FlexDirection.ROW || "flex-row" in tokens ->
                nativeWidget.attributes["flexDirection"] = "row"
            styleSnapshot.flexDirection == FlexDirection.COLUMN_REVERSE || "flex-column-reverse" in tokens ->
                nativeWidget.attributes["flexDirection"] = "column-reverse"
            styleSnapshot.flexDirection == FlexDirection.ROW_REVERSE || "flex-row-reverse" in tokens ->
                nativeWidget.attributes["flexDirection"] = "row-reverse"
        }
        when {
            styleSnapshot.flexWrap == FlexWrap.WRAP || "flex-wrap" in tokens ->
                nativeWidget.attributes["flexWrap"] = "wrap"
            styleSnapshot.flexWrap == FlexWrap.NOWRAP || "flex-nowrap" in tokens ->
                nativeWidget.attributes["flexWrap"] = "nowrap"
        }
        when {
            styleSnapshot.justifyContent == JustifyContent.BETWEEN || "justify-content-between" in tokens ->
                nativeWidget.attributes["justifyContent"] = "space-between"
            styleSnapshot.justifyContent == JustifyContent.CENTER || "justify-content-center" in tokens ->
                nativeWidget.attributes["justifyContent"] = "center"
            styleSnapshot.justifyContent == JustifyContent.END || "justify-content-end" in tokens ->
                nativeWidget.attributes["justifyContent"] = "flex-end"
            styleSnapshot.justifyContent == JustifyContent.START || "justify-content-start" in tokens ->
                nativeWidget.attributes["justifyContent"] = "flex-start"
            styleSnapshot.justifyContent == JustifyContent.AROUND || "justify-content-around" in tokens ->
                nativeWidget.attributes["justifyContent"] = "space-around"
            styleSnapshot.justifyContent == JustifyContent.EVENLY || "justify-content-evenly" in tokens ->
                nativeWidget.attributes["justifyContent"] = "space-evenly"
        }
        when {
            styleSnapshot.alignItems == AlignItems.CENTER || "align-items-center" in tokens ->
                nativeWidget.attributes["alignItems"] = "center"
            styleSnapshot.alignItems == AlignItems.START || "align-items-start" in tokens ->
                nativeWidget.attributes["alignItems"] = "flex-start"
            styleSnapshot.alignItems == AlignItems.END || "align-items-end" in tokens ->
                nativeWidget.attributes["alignItems"] = "flex-end"
            styleSnapshot.alignItems == AlignItems.STRETCH || "align-items-stretch" in tokens ->
                nativeWidget.attributes["alignItems"] = "stretch"
            styleSnapshot.alignItems == AlignItems.BASELINE || "align-items-baseline" in tokens ->
                nativeWidget.attributes["alignItems"] = "baseline"
        }
        when {
            styleSnapshot.flexGrow == BootstrapFlexGrow.GROW_1 || styleSnapshot.flexFill || "flex-grow-1" in tokens || "flex-fill" in tokens ->
                nativeWidget.attributes["flexGrow"] = 1f
            styleSnapshot.flexGrow == BootstrapFlexGrow.GROW_0 || "flex-grow-0" in tokens ->
                nativeWidget.attributes["flexGrow"] = 0f
        }
        when {
            styleSnapshot.flexShrink == BootstrapFlexShrink.SHRINK_0 || "flex-shrink-0" in tokens ->
                nativeWidget.attributes["flexShrink"] = 0f
            styleSnapshot.flexShrink == BootstrapFlexShrink.SHRINK_1 || "flex-shrink-1" in tokens ->
                nativeWidget.attributes["flexShrink"] = 1f
        }

        // Sync width / height fractions
        resolveBootstrapWidthFraction()?.let { frac ->
            if ("styleWidth" !in nativeWidget.attributes) {
                nativeWidget.attributes["widthFraction"] = frac
            }
        }
        resolveBootstrapHeightFraction()?.let { frac ->
            if ("styleHeight" !in nativeWidget.attributes) {
                nativeWidget.attributes["heightFraction"] = frac
            }
        }

        // Sync position and overflow
        syncResolvedLayoutAndInteractionAttributes()
        when {
            styleSnapshot.overflow == OverflowBehavior.HIDDEN || "overflow-hidden" in tokens ->
                nativeWidget.attributes["overflow"] = "hidden"
            styleSnapshot.overflow == OverflowBehavior.AUTO || "overflow-auto" in tokens ->
                nativeWidget.attributes["overflow"] = "auto"
            styleSnapshot.overflow == OverflowBehavior.SCROLL || "overflow-scroll" in tokens ->
                nativeWidget.attributes["overflow"] = "scroll"
        }

        // Sync aspect ratio
        val ratio = lastComponentStyle?.aspectRatio?.numericRatio ?: styleSnapshot.aspectRatio?.numericRatio ?: when {
            "ratio-16x9" in tokens -> 16f / 9f
            "ratio-4x3" in tokens -> 4f / 3f
            "ratio-1x1" in tokens -> 1f
            "ratio-21x9" in tokens -> 21f / 9f
            else -> null
        }
        if (ratio != null && ratio > 0f) {
            nativeWidget.attributes["aspectRatio"] = ratio.toString()
        }

        if (!acceptsAestheticSkinStyles()) {
            nativeWidget.attributes.remove("backdropFilter")
            nativeWidget.attributes.remove("backdropBlurPx")
        }
        onSyncStyledDelegateAfterBaseStyleUpdate()
        notifyStyleSyncedIfReady()
    }

    protected open fun onStyleChanged() {
        if (batchAttachDepth > 0) {
            batchStyleDirty = true
            return
        }
        syncStyleToNativeWidget()
        nativeWidget.notifyTreeInvalidated()
    }

    open fun requestRepaintNative() {
        onStyleChanged()
    }

    /**
     * Returns all class tokens (both enum-mapped classes and custom user classes) for internal layout/painter inspection.
     */
    fun getClassTokensSet(): Set<String> {
        cachedClassTokens?.let { return it }
        val computed = BootstrapClassMapper.toClassTokens(styleSnapshot)
        cachedClassTokens = computed
        return computed
    }

    fun getStyleSnapshot(): BootstrapStyleSnapshot = styleSnapshot

    fun getEnumClasses(): Set<String> = BootstrapClassMapper.toEnumClassSet(styleSnapshot)

    // -------------------------------------------------------------------------
    // User CSS Class Isolation (strictly customClasses only)
    // -------------------------------------------------------------------------

    override fun setClass(className: String) {
        val tokens = className.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }.toSet()
        if (tokens == styleSnapshot.customClasses) return
        styleSnapshot = styleSnapshot.copy(customClasses = tokens)
        onStyleChanged()
    }

    override fun getClass(): String =
        styleSnapshot.customClasses.joinToString(" ")

    override fun getClasses(): Set<String> =
        styleSnapshot.customClasses.toSet()

    private fun isPotentialLayoutUtilityClass(token: String): Boolean {
        for (exact in LAYOUT_UTILITY_EXACT_TOKENS) {
            if (token.equals(exact, ignoreCase = true)) return true
        }
        for (prefix in LAYOUT_UTILITY_PREFIXES) {
            if (token.startsWith(prefix, ignoreCase = true)) return true
        }
        return false
    }

    private fun applyNonLayoutClassUpdate(updated: Set<String>) {
        val prevLayoutAttrVer = nativeWidget.selfAttrMutationVersion
        val prevVisible = nativeWidget.visible
        val prevPad = nativeWidget.padding
        val prevMargin = nativeWidget.margin
        styleSnapshot = styleSnapshot.copy(customClasses = updated)
        cachedClassTokens = null
        cachedClassString = null
        nativeWidget.putQuietVisualAttr("bootstrapClass", styleSnapshot.customClasses.joinToString(" "))
        nativeWidget.attributes["styleSnapshot"] = styleSnapshot
        nativeWidget.rebuildClassTokensCache(componentClassPrefix, bumpLayoutVersion = false)
        onSyncStyledDelegateAfterBaseStyleUpdate()
        notifyStyleSyncedIfReady()
        val layoutChanged = nativeWidget.selfAttrMutationVersion != prevLayoutAttrVer ||
            nativeWidget.visible != prevVisible ||
            nativeWidget.padding != prevPad ||
            nativeWidget.margin != prevMargin
        nativeWidget.notifyTreeInvalidated(visualOnly = !layoutChanged)
    }

    override fun addClass(className: String) {
        val tokens = className.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return
        val updated = LinkedHashSet(styleSnapshot.customClasses)
        if (!updated.addAll(tokens)) return
        if (batchAttachDepth == 0 && !tokens.any { isPotentialLayoutUtilityClass(it) }) {
            applyNonLayoutClassUpdate(updated)
            return
        }
        styleSnapshot = styleSnapshot.copy(customClasses = updated)
        onStyleChanged()
    }

    override fun removeClass(className: String) {
        val tokens = className.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return
        val updated = LinkedHashSet(styleSnapshot.customClasses)
        if (!updated.removeAll(tokens.toSet())) return
        if (batchAttachDepth == 0 && !tokens.any { isPotentialLayoutUtilityClass(it) }) {
            applyNonLayoutClassUpdate(updated)
            return
        }
        styleSnapshot = styleSnapshot.copy(customClasses = updated)
        onStyleChanged()
    }

    override fun hasClass(className: String): Boolean {
        val tokens = className.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        return styleSnapshot.customClasses.containsAll(tokens)
    }

    // -------------------------------------------------------------------------
    // ComponentStyle, ComponentBootstrap & Custom Cursor
    // -------------------------------------------------------------------------

    private fun putOrRemoveAttrChanged(key: String, value: Any?): Boolean {
        val attrs = nativeWidget.attributes
        if (value != null) {
            if (attrs.containsKey(key) && attrs[key] == value) return false
            attrs[key] = value
            return true
        } else {
            if (!attrs.containsKey(key)) return false
            attrs.remove(key)
            return true
        }
    }

    private fun updateBoxOffsetAttributes(comp: ComponentStyle?, sheet: ComputedStyle?): Boolean {
        var changed = false
        if (putOrRemoveAttrChanged("styleWidth", comp?.width ?: sheet?.width)) changed = true
        if (putOrRemoveAttrChanged("styleHeight", comp?.height ?: sheet?.height)) changed = true
        if (putOrRemoveAttrChanged("styleTop", comp?.top ?: sheet?.top)) changed = true
        if (putOrRemoveAttrChanged("styleRight", comp?.right ?: sheet?.right)) changed = true
        if (putOrRemoveAttrChanged("styleBottom", comp?.bottom ?: sheet?.bottom)) changed = true
        if (putOrRemoveAttrChanged("styleLeft", comp?.left ?: sheet?.left)) changed = true
        if (putOrRemoveAttrChanged("top", sheet?.top ?: comp?.top)) changed = true
        if (putOrRemoveAttrChanged("left", sheet?.left ?: comp?.left)) changed = true
        return changed
    }

    private fun recordSyncedCompStyle(style: ComponentStyle) {
        val nonBoxLow = style.activeBitmaskLowValue and BOX_OFFSET_LOW_MASK.inv()
        val nonBoxHigh = style.activeBitmaskHighValue
        val nonBoxExt = style.activeBitmaskExtValue
        hasSyncedCompStyleOnce = true
        lastCompNonBoxLow = nonBoxLow
        lastCompNonBoxHigh = nonBoxHigh
        lastCompNonBoxExt = nonBoxExt
        lastCompImpLow = style.importantBitmaskLowValue
        lastCompImpHigh = style.importantBitmaskHighValue
        lastCompImpExt = style.importantBitmaskExtValue
        if (nonBoxLow == 0L && nonBoxHigh == 0L && nonBoxExt == 0L) {
            compStyleNonBoxSnapshot = null
        } else if (nonBoxExt == 0L &&
            (nonBoxLow and TRACKED_NON_BOX_LOW_MASK.inv()) == 0L &&
            (nonBoxHigh and TRACKED_NON_BOX_HIGH_MASK.inv()) == 0L
        ) {
            val snap = compStyleNonBoxSnapshot ?: CompStyleNonBoxSnapshot().also { compStyleNonBoxSnapshot = it }
            snap.capture(style, nonBoxLow, nonBoxHigh)
        } else {
            compStyleNonBoxSnapshot = null
        }
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        val attrs = nativeWidget.attributes
        if (batchAttachDepth == 0 && hasSyncedCompStyleOnce) {
            val nonBoxLow = style.activeBitmaskLowValue and BOX_OFFSET_LOW_MASK.inv()
            val nonBoxHigh = style.activeBitmaskHighValue
            val nonBoxExt = style.activeBitmaskExtValue
            if (nonBoxLow == lastCompNonBoxLow &&
                nonBoxHigh == lastCompNonBoxHigh &&
                nonBoxExt == lastCompNonBoxExt &&
                style.importantBitmaskLowValue == lastCompImpLow &&
                style.importantBitmaskHighValue == lastCompImpHigh &&
                style.importantBitmaskExtValue == lastCompImpExt
            ) {
                val noNonBoxProps = nonBoxLow == 0L && nonBoxHigh == 0L && nonBoxExt == 0L
                val trackedMatch = !noNonBoxProps &&
                    nonBoxExt == 0L &&
                    (nonBoxLow and TRACKED_NON_BOX_LOW_MASK.inv()) == 0L &&
                    (nonBoxHigh and TRACKED_NON_BOX_HIGH_MASK.inv()) == 0L &&
                    compStyleNonBoxSnapshot?.matches(style, nonBoxLow, nonBoxHigh) == true
                if (noNonBoxProps || trackedMatch) {
                    lastComponentStyle = style
                    nativeWidget.putQuietVisualAttr("componentStyle", style)
                    syncViewportDependencyRegistration()
                    val hadStyleW = attrs.containsKey("styleWidth")
                    val hadStyleH = attrs.containsKey("styleHeight")
                    val anyBoxChanged = updateBoxOffsetAttributes(style, lastComputedStyle)
                    if (hadStyleW && !attrs.containsKey("styleWidth")) {
                        val frac = resolveBootstrapWidthFraction()
                        if (putOrRemoveAttrChanged("widthFraction", frac)) {
                            // widthFraction synced
                        }
                    }
                    if (hadStyleH && !attrs.containsKey("styleHeight")) {
                        val frac = resolveBootstrapHeightFraction()
                        if (putOrRemoveAttrChanged("heightFraction", frac)) {
                            // heightFraction synced
                        }
                    }
                    if (anyBoxChanged) {
                        nativeWidget.notifyTreeInvalidated(visualOnly = false)
                    }
                    return
                }
            }
        }
        val prevPadding = nativeWidget.padding
        val prevMargin = nativeWidget.margin
        val prevWidth = attrs["styleWidth"]
        val prevHeight = attrs["styleHeight"]
        val prevMinW = attrs["styleMinWidth"]
        val prevMinH = attrs["styleMinHeight"]
        val prevMaxW = attrs["styleMaxWidth"]
        val prevMaxH = attrs["styleMaxHeight"]
        val prevTop = attrs["styleTop"]
        val prevRight = attrs["styleRight"]
        val prevBottom = attrs["styleBottom"]
        val prevLeft = attrs["styleLeft"]
        val prevPos = attrs["position"]
        val prevFlexGrow = attrs["flexGrow"]
        val prevFlexShrink = attrs["flexShrink"]
        val prevFlexBasis = attrs["flexBasis"]
        val prevGap = attrs["gapPx"]
        val prevRowGap = attrs["rowGapPx"]
        val prevColGap = attrs["columnGapPx"]
        val prevOverflow = attrs["overflow"]
        val prevOverflowX = attrs["overflowX"]
        val prevOverflowY = attrs["overflowY"]
        val prevZ = attrs["zIndex"]
        val prevTransform = attrs["transform"]
        val prevAspect = attrs["aspectRatio"]
        val prevDisplay = attrs["display"]
        val prevVisHidden = attrs["visibilityHidden"]
        val prevFontSize = attrs["fontSizePx"]
        val prevFontWeight = attrs["fontWeight"]
        val prevBorderWidth = attrs["borderWidthPx"]

        lastComponentStyle = style
        structuralCompStyleVersion++
        nativeWidget.attributes["componentStyle"] = style
        syncViewportDependencyRegistration()

        if (acceptsAestheticSkinStyles()) {
            backgroundColorState = style.backgroundColor
            if (style.backgroundColor != null) {
                nativeWidget.attributes["backgroundColor"] = style.backgroundColor
            } else {
                nativeWidget.attributes.remove("backgroundColor")
            }

            style.backgroundImage?.gradient?.let {
                backgroundGradientState = it
                nativeWidget.attributes["backgroundGradient"] = it
            }
        } else {
            backgroundColorState = null
            nativeWidget.attributes.remove("backgroundColor")
            backgroundGradientState = null
            nativeWidget.attributes.remove("backgroundGradient")
        }

        if (acceptsTypographyStyles()) {
            if (style.color != null) {
                nativeWidget.attributes["textColor"] = style.color
            } else {
                nativeWidget.attributes.remove("textColor")
            }
            val (vpW, vpH) = resolveViewportSizePx()
            val vpCtx = CssResolveContext(viewportWidthPx = vpW, viewportHeightPx = vpH)
            val resolvedFontSizePx = style.fontSize?.resolvePx(vpCtx)
            if (resolvedFontSizePx != null) {
                nativeWidget.attributes["fontSizePx"] = resolvedFontSizePx
            } else {
                nativeWidget.attributes.remove("fontSizePx")
            }
            val resolvedFontWeight = style.fontWeight ?: styleSnapshot.fontWeight
            if (resolvedFontWeight != null) {
                nativeWidget.attributes["fontWeight"] = resolvedFontWeight.name
            } else {
                nativeWidget.attributes.remove("fontWeight")
            }
        } else {
            nativeWidget.attributes.remove("textColor")
            nativeWidget.attributes.remove("fontSizePx")
            nativeWidget.attributes.remove("fontWeight")
        }

        if (acceptsAestheticSkinStyles()) {
            if (style.accentColor != null) {
                nativeWidget.attributes["accentColor"] = style.accentColor
            } else {
                nativeWidget.attributes.remove("accentColor")
            }

            if (style.borderColor != null) {
                nativeWidget.attributes["borderColor"] = style.borderColor
            } else {
                nativeWidget.attributes.remove("borderColor")
            }

            val (vpW, vpH) = resolveViewportSizePx()
            val vpCtx = CssResolveContext(viewportWidthPx = vpW, viewportHeightPx = vpH)
            val radiusPx = style.borderRadius?.topLeft?.resolvePx(vpCtx)
            if (radiusPx != null) {
                nativeWidget.attributes["borderRadiusPx"] = radiusPx
            } else {
                nativeWidget.attributes.remove("borderRadiusPx")
            }

            val fgFilter = style.filter ?: lastComputedStyle?.filter
            if (fgFilter != null && !fgFilter.isNone) {
                nativeWidget.attributes["cssFilter"] = fgFilter
            } else {
                nativeWidget.attributes.remove("cssFilter")
            }
        } else {
            nativeWidget.attributes.remove("accentColor")
            nativeWidget.attributes.remove("borderColor")
            nativeWidget.attributes.remove("borderRadiusPx")
            nativeWidget.attributes.remove("cssFilter")
        }

        if (style.opacity != null) {
            applyResolvedOpacity(style.opacity!!, notifyTree = false)
        }

        if (style.cursor != null) {
            setCustomCursorInternal(style.cursor)
        }

        val compVisHidden = lastComponentStyle?.visibility == CssVisibility.HIDDEN ||
            lastComponentStyle?.visibility == CssVisibility.COLLAPSE ||
            lastComputedStyle?.visibility == CssVisibility.HIDDEN ||
            lastComputedStyle?.visibility == CssVisibility.COLLAPSE ||
            styleSnapshot.visibility == BootstrapVisibility.INVISIBLE
        if (compVisHidden) {
            nativeWidget.attributes["visibilityHidden"] = true
        } else {
            nativeWidget.attributes.remove("visibilityHidden")
        }

        if (batchAttachDepth > 0) {
            syncResolvedLayoutAndInteractionAttributes()
            recordSyncedCompStyle(style)
            batchStyleDirty = true
        } else {
            syncBootstrapClassesAndStyles()
            recordSyncedCompStyle(style)
            val layoutChanged = prevPadding != nativeWidget.padding ||
                prevMargin != nativeWidget.margin ||
                prevWidth != attrs["styleWidth"] ||
                prevHeight != attrs["styleHeight"] ||
                prevMinW != attrs["styleMinWidth"] ||
                prevMinH != attrs["styleMinHeight"] ||
                prevMaxW != attrs["styleMaxWidth"] ||
                prevMaxH != attrs["styleMaxHeight"] ||
                prevTop != attrs["styleTop"] ||
                prevRight != attrs["styleRight"] ||
                prevBottom != attrs["styleBottom"] ||
                prevLeft != attrs["styleLeft"] ||
                prevPos != attrs["position"] ||
                prevFlexGrow != attrs["flexGrow"] ||
                prevFlexShrink != attrs["flexShrink"] ||
                prevFlexBasis != attrs["flexBasis"] ||
                prevGap != attrs["gapPx"] ||
                prevRowGap != attrs["rowGapPx"] ||
                prevColGap != attrs["columnGapPx"] ||
                prevOverflow != attrs["overflow"] ||
                prevOverflowX != attrs["overflowX"] ||
                prevOverflowY != attrs["overflowY"] ||
                prevZ != attrs["zIndex"] ||
                prevTransform != attrs["transform"] ||
                prevAspect != attrs["aspectRatio"] ||
                prevDisplay != attrs["display"] ||
                prevVisHidden != attrs["visibilityHidden"] ||
                prevFontSize != attrs["fontSizePx"] ||
                prevFontWeight != attrs["fontWeight"] ||
                prevBorderWidth != attrs["borderWidthPx"]
            nativeWidget.notifyTreeInvalidated(visualOnly = !layoutChanged)
        }
    }

    private fun syncResolvedLayoutAndInteractionAttributes() {
        val tokens = nativeWidget.cachedAllClassTokens
        val comp = lastComponentStyle
        val sheet = lastComputedStyle

        fun putOrRemove(key: String, value: Any?) {
            if (value != null) {
                nativeWidget.attributes[key] = value
            } else {
                nativeWidget.attributes.remove(key)
            }
        }

        putOrRemove("styleWidth", comp?.width ?: sheet?.width)
        putOrRemove("styleHeight", comp?.height ?: sheet?.height)
        putOrRemove("styleMinWidth", comp?.minWidth ?: sheet?.minWidth)
        putOrRemove("styleMinHeight", comp?.minHeight ?: sheet?.minHeight)
        putOrRemove("styleMaxWidth", comp?.maxWidth ?: sheet?.maxWidth)
        putOrRemove("styleMaxHeight", comp?.maxHeight ?: sheet?.maxHeight)
        putOrRemove("flexGrow", comp?.flexGrow ?: sheet?.flexGrow ?: nativeWidget.attributes["flexGrow"])
        putOrRemove("flexShrink", comp?.flexShrink ?: sheet?.flexShrink ?: nativeWidget.attributes["flexShrink"])
        putOrRemove("flexBasis", comp?.flexBasis ?: sheet?.flexBasis)

        val resolvedTop = comp?.top ?: sheet?.top
        val resolvedRight = comp?.right ?: sheet?.right
        val resolvedBottom = comp?.bottom ?: sheet?.bottom
        val resolvedLeft = comp?.left ?: sheet?.left
        putOrRemove("styleTop", resolvedTop)
        putOrRemove("styleRight", resolvedRight)
        putOrRemove("styleBottom", resolvedBottom)
        putOrRemove("styleLeft", resolvedLeft)
        putOrRemove("top", sheet?.top ?: comp?.top)
        putOrRemove("left", sheet?.left ?: comp?.left)

        comp?.aspectRatio?.let { nativeWidget.attributes["aspectRatio"] = it }

        val resolvedPosition = comp?.position?.cssValue
            ?: sheet?.position?.cssValue
            ?: when {
                styleSnapshot.position == PositionMode.ABSOLUTE || "position-absolute" in tokens -> "absolute"
                styleSnapshot.position == PositionMode.RELATIVE || "position-relative" in tokens -> "relative"
                styleSnapshot.position == PositionMode.FIXED || "position-fixed" in tokens -> "fixed"
                styleSnapshot.position == PositionMode.STICKY || "position-sticky" in tokens -> "sticky"
                else -> null
            }
        if (resolvedPosition != null && resolvedPosition != "static") {
            nativeWidget.attributes["position"] = resolvedPosition
        } else {
            nativeWidget.attributes.remove("position")
        }

        val resolvedOverflow = comp?.overflow?.name?.lowercase()
            ?: sheet?.overflow?.name?.lowercase()
            ?: when {
                styleSnapshot.overflow == OverflowBehavior.HIDDEN || "overflow-hidden" in tokens -> "hidden"
                styleSnapshot.overflow == OverflowBehavior.CLIP -> "clip"
                styleSnapshot.overflow == OverflowBehavior.AUTO || "overflow-auto" in tokens -> "auto"
                styleSnapshot.overflow == OverflowBehavior.SCROLL || "overflow-scroll" in tokens -> "scroll"
                styleSnapshot.overflow == OverflowBehavior.VISIBLE -> "visible"
                else -> null
            }
        val resolvedOverflowX = comp?.overflowX?.name?.lowercase()
            ?: sheet?.overflowX?.name?.lowercase()
        val resolvedOverflowY = comp?.overflowY?.name?.lowercase()
            ?: sheet?.overflowY?.name?.lowercase()
        putOrRemove("overflow", resolvedOverflow)
        putOrRemove("overflowX", resolvedOverflowX)
        putOrRemove("overflowY", resolvedOverflowY)

        val prevZIndexAttr = nativeWidget.attributes["zIndex"]
        val resolvedZIndex = comp?.zIndex ?: sheet?.zIndex
        putOrRemove("zIndex", resolvedZIndex)
        if (prevZIndexAttr != nativeWidget.attributes["zIndex"]) {
            nativeWidget.bumpAttrMutationVersion()
        }

        val resolvedTransform = (comp?.transform ?: sheet?.transform)?.takeIf { !it.isIdentity }
        nativeWidget.attributes.remove("transform2D")
        if (resolvedTransform != null) {
            nativeWidget.attributes["transform"] = resolvedTransform
        } else {
            nativeWidget.attributes.remove("transform")
        }
        setResolvedTransform(resolvedTransform)

        syncPointerEventsAndCursorOnly()
    }

    private fun syncPointerEventsAndCursorOnly() {
        val tokens = nativeWidget.cachedAllClassTokens
        val comp = lastComponentStyle
        val sheet = lastComputedStyle
        val prevPointerEventsAttr = nativeWidget.attributes["pointerEvents"]
        val prevCursorAttr = nativeWidget.attributes["cursor"]
        val prevCustomCursorAttr = nativeWidget.attributes["customCursor"]

        val sheetPeImportant = sheet != null &&
            sheet.isImportant(CssProperty.POINTER_EVENTS) &&
            (sheet.hasProperty(CssProperty.POINTER_EVENTS) || !sheet.pointerEventsEnabled)
        val compPeImportant = comp?.pointerEvents != null && comp.isImportant(CssProperty.POINTER_EVENTS)
        val resolvedPointerEvents = when {
            sheetPeImportant && !compPeImportant -> if (sheet!!.pointerEventsEnabled) "auto" else "none"
            comp?.pointerEvents == CssPointerEvents.NONE -> "none"
            comp?.pointerEvents == CssPointerEvents.AUTO -> "auto"
            sheet != null && (sheet.hasProperty(CssProperty.POINTER_EVENTS) || !sheet.pointerEventsEnabled) ->
                if (sheet.pointerEventsEnabled) "auto" else "none"
            styleSnapshot.pointerEvents == BootstrapPointerEvents.NONE || "pe-none" in tokens -> "none"
            styleSnapshot.pointerEvents == BootstrapPointerEvents.AUTO || "pe-auto" in tokens -> "auto"
            else -> null
        }
        if (resolvedPointerEvents != null) {
            nativeWidget.attributes["pointerEvents"] = resolvedPointerEvents
        } else {
            nativeWidget.attributes.remove("pointerEvents")
        }
        syncPointerEventsAndZIndexHooks()

        val resolvedCursor: CssCursorValue? = customCursorState
            ?: comp?.cursor
            ?: sheet?.cursor
        applyCursor(cursor = resolvedCursor, fallbackCssString = null)
        if (nativeWidget.bounds.width > 0 && nativeWidget.bounds.height > 0 && (
                nativeWidget.attributes["cursor"] != prevCursorAttr ||
                    nativeWidget.attributes["customCursor"] != prevCustomCursorAttr ||
                    nativeWidget.attributes["pointerEvents"] != prevPointerEventsAttr
                )
        ) {
            DesktopNativeWidget.onCursorUpdated?.invoke()
        }
    }

    fun getComponentStyle(): ComponentStyle? = lastComponentStyle

    override fun applyComponentBootstrap(bootstrap: ComponentBootstrap) {
        lastBootstrap = bootstrap
        val next = bootstrap.applyToSnapshot(styleSnapshot)
        if (next == styleSnapshot) return
        styleSnapshot = next
        onStyleChanged()
    }

    fun getComponentBootstrap(): ComponentBootstrap? = lastBootstrap

    fun setCustomCursorInternal(cursor: CssCursorValue?) {
        if (customCursorState == cursor) return
        customCursorState = cursor
        syncResolvedLayoutAndInteractionAttributes()
    }

    fun getCustomCursor(): CssCursorValue? =
        customCursorState ?: lastComponentStyle?.cursor ?: lastComputedStyle?.cursor

    // -------------------------------------------------------------------------
    // Geometry, Visibility & Layout Resolution Helpers
    // -------------------------------------------------------------------------

    override fun setVisible(visible: Boolean) {
        if (nativeWidget.visible != visible) {
            nativeWidget.visible = visible
            onNativeVisibilityChanged(visible)
            nativeWidget.notifyTreeInvalidated()
        }
    }

    override fun isVisible(): Boolean = nativeWidget.visible

    override fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            hoveredState = false
            focusedState = false
            activePressedState = false
            nativeWidget.attributes["hovered"] = false
            nativeWidget.attributes["focused"] = false
            nativeWidget.attributes["activePressed"] = false
        }
        if (nativeWidget.enabled != enabled) {
            nativeWidget.enabled = enabled
            onNativeEnabledChanged(enabled)
            nativeWidget.notifyTreeInvalidated()
        }
    }

    override fun isEnabled(): Boolean = nativeWidget.enabled

    override fun setFocusable(focusable: Boolean) {
        val changed = focusableState != focusable || nativeWidget.focusable != focusable
        focusableState = focusable
        nativeWidget.focusable = focusable
        if (!focusable) {
            setFocusedState(false)
        }
        if (changed) {
            onNativeFocusableChanged(focusable)
            nativeWidget.onEffectiveFocusableChanged(focusable)
            nativeWidget.notifyTreeInvalidated(visualOnly = true)
        }
    }

    override fun isFocusable(): Boolean = focusableState

    fun getOpacityInternal(): Float = nativeWidget.opacity

    override fun setTooltipText(tooltip: String?) {
        if (nativeWidget.tooltipText != tooltip) {
            nativeWidget.tooltipText = tooltip
            onNativeTooltipChanged(tooltip)
        }
    }

    override fun getTooltipText(): String? = nativeWidget.tooltipText

    open fun setBounds(rect: Rect) {
        if (nativeWidget.bounds != rect) {
            nativeWidget.bounds = rect
            onNativeBoundsChanged(rect)
        }
    }

    open fun setResolvedTransform(transform: CssTransform?) {
        val normalized = transform?.takeIf { !it.isIdentity }
        if (resolvedTransformInitialized && lastResolvedTransform == normalized) {
            return
        }
        resolvedTransformInitialized = true
        if (normalized != null) {
            nativeWidget.attributes["resolvedTransform"] = normalized
        } else {
            nativeWidget.attributes.remove("resolvedTransform")
        }
        if (lastResolvedTransform != normalized) {
            lastResolvedTransform = normalized
            if (baseInitialized) {
                onNativeTransformChanged(normalized)
            }
        }
    }

    open fun setPreferredSizeInternal(size: Size?) {
        val prevSize = nativeWidget.preferredSize
        nativeWidget.preferredSize = size
        val nextBounds = if (size != null) {
            Rect(nativeWidget.bounds.x, nativeWidget.bounds.y, size.width, size.height)
        } else {
            nativeWidget.bounds
        }
        val boundsChanged = nextBounds != nativeWidget.bounds
        if (boundsChanged) {
            nativeWidget.bounds = nextBounds
            onNativeBoundsChanged(nextBounds)
        }
        if (prevSize != size || boundsChanged) {
            notifyTreeInvalidated()
        }
    }

    override fun getBounds(): Rect {
        if (DesktopNativeWidget.hasPendingOverlayLayout) {
            DesktopNativeWidget.onFlushPendingOverlayLayout?.invoke()
        }
        val hitTestWidget = DesktopNativeWidget.activePopupHitTestWidget
        if (hitTestWidget != null) {
            if (nativeWidget.containsNativeWidget(hitTestWidget)) {
                return Rect(DesktopNativeWidget.activePopupHitTestX, DesktopNativeWidget.activePopupHitTestY, 1, 1)
            }
            if (nativeWidget.bounds.width <= 0 || nativeWidget.bounds.height <= 0) {
                return Rect(DesktopNativeWidget.activePopupHitTestX + 100000, DesktopNativeWidget.activePopupHitTestY + 100000, 0, 0)
            }
        }
        val local = nativeWidget.bounds
        if (nativeWidget.isWindowRootHostFlag) {
            return local
        }
        var wx = local.x
        var wy = local.y
        var anc: DesktopNativeWidget? = nativeWidget.parentWidget
        while (anc != null) {
            if (anc.isWindowRootHostFlag) {
                wx += (anc.attributes["contentOffsetX"] as? Int) ?: 0
                wy += anc.contentOffsetY
                break
            }
            val ancImpl = anc.cachedNativeImpl
            wx += anc.bounds.x + ((anc.attributes["tabContentOffsetX"] as? Int) ?: 0)
            wy += anc.bounds.y + ((anc.attributes["tabContentOffsetY"] as? Int) ?: 0)
            when (ancImpl) {
                is DesktopScrollViewNativeImpl<*> -> {
                    wx -= ancImpl.currentScrollX()
                    wy -= ancImpl.currentScrollY()
                }
                is DesktopLazyListNativeImpl<*> -> {
                    val scrollPx = ancImpl.viewportEngine.scrollOffsetPx.roundToInt()
                    if ((anc.attributes["orientation"] as? Orientation) == Orientation.HORIZONTAL) {
                        wx -= scrollPx
                    } else {
                        wy -= scrollPx
                    }
                }
                is DesktopLazyGridNativeImpl<*> -> {
                    wy -= ancImpl.viewportEngine.scrollOffsetPx.roundToInt()
                }
            }
            anc = anc.parentWidget
        }
        return Rect(wx, wy, local.width, local.height)
    }

    open fun setPaddingInternal(padding: EdgeInsets) {
        val nextExplicit = if (padding == EdgeInsets.ZERO) null else padding
        val changed = explicitPadding != nextExplicit || nativeWidget.padding != padding
        explicitPadding = nextExplicit
        if (nextExplicit != null) {
            nativeWidget.padding = nextExplicit
        } else {
            syncBootstrapClassesAndStyles()
        }
        if (changed) {
            notifyTreeInvalidated()
        }
    }

    open fun setMarginInternal(margin: EdgeInsets) {
        val nextExplicit = if (margin == EdgeInsets.ZERO) null else margin
        val changed = explicitMargin != nextExplicit || nativeWidget.margin != margin
        explicitMargin = nextExplicit
        if (nextExplicit != null) {
            nativeWidget.margin = nextExplicit
        } else {
            syncBootstrapClassesAndStyles()
        }
        if (changed) {
            notifyTreeInvalidated()
        }
    }

    /**
     * Resolves the enclosing window or root host viewport dimensions packed into a single [Long]
     * (`(width shl 32) or (height and 0xFFFFFFFFL)`), falling back to `1280x800` when unmounted.
     */
    internal fun resolveViewportSizePacked(): Long {
        var cur: DesktopNativeWidget? = nativeWidget
        var lastValidW = 0
        var lastValidH = 0
        while (cur != null) {
            val bw = cur.bounds.width
            val bh = cur.bounds.height
            if (bw > 0 && bh > 0) {
                lastValidW = bw
                lastValidH = bh
                if (cur.isWindowRootHostFlag) {
                    return (bw.toLong() shl 32) or (bh.toLong() and 0xFFFFFFFFL)
                }
            }
            cur = cur.parentWidget
        }
        if (lastValidW > 0 && lastValidH > 0) {
            return (lastValidW.toLong() shl 32) or (lastValidH.toLong() and 0xFFFFFFFFL)
        }
        return (1280L shl 32) or 800L
    }

    /**
     * Resolves the enclosing window or root host viewport dimensions in logical pixels, falling back
     * to `1280x800` when the widget is unmounted or unmeasured.
     */
    fun resolveViewportSizePx(): Pair<Float, Float> {
        val packed = resolveViewportSizePacked()
        return ((packed ushr 32).toInt().toFloat()) to ((packed and 0xFFFFFFFFL).toInt().toFloat())
    }

    private fun isViewportSpacingLen(len: CssLength?): Boolean =
        len != null && (len.dependsOnViewport() || len.unit == CssUnit.PERCENT)

    private fun hasViewportBoxEdges(
        shorthand: CssEdgeLengths?,
        top: CssLength?,
        right: CssLength?,
        bottom: CssLength?,
        left: CssLength?
    ): Boolean =
        shorthand?.dependsOnViewport() == true ||
            top?.dependsOnViewport() == true ||
            right?.dependsOnViewport() == true ||
            bottom?.dependsOnViewport() == true ||
            left?.dependsOnViewport() == true

    private fun hasViewportSpacingEdges(edges: CssEdgeLengths?): Boolean =
        edges != null && (
            isViewportSpacingLen(edges.top) ||
                isViewportSpacingLen(edges.right) ||
                isViewportSpacingLen(edges.bottom) ||
                isViewportSpacingLen(edges.left)
            )

    private fun hasViewportRelativeSpacing(compStyle: ComponentStyle?, computed: ComputedStyle?): Boolean {
        if (compStyle != null && (
                hasViewportSpacingEdges(compStyle.margin) ||
                    isViewportSpacingLen(compStyle.marginTop) ||
                    isViewportSpacingLen(compStyle.marginRight) ||
                    isViewportSpacingLen(compStyle.marginBottom) ||
                    isViewportSpacingLen(compStyle.marginLeft) ||
                    hasViewportSpacingEdges(compStyle.padding) ||
                    isViewportSpacingLen(compStyle.paddingTop) ||
                    isViewportSpacingLen(compStyle.paddingRight) ||
                    isViewportSpacingLen(compStyle.paddingBottom) ||
                    isViewportSpacingLen(compStyle.paddingLeft) ||
                    isViewportSpacingLen(compStyle.gap) ||
                    isViewportSpacingLen(compStyle.rowGap) ||
                    isViewportSpacingLen(compStyle.columnGap)
                )
        ) {
            return true
        }
        if (computed != null && (
                hasViewportSpacingEdges(computed.margin) ||
                    isViewportSpacingLen(computed.marginTop) ||
                    isViewportSpacingLen(computed.marginRight) ||
                    isViewportSpacingLen(computed.marginBottom) ||
                    isViewportSpacingLen(computed.marginLeft) ||
                    hasViewportSpacingEdges(computed.padding) ||
                    isViewportSpacingLen(computed.paddingTop) ||
                    isViewportSpacingLen(computed.paddingRight) ||
                    isViewportSpacingLen(computed.paddingBottom) ||
                    isViewportSpacingLen(computed.paddingLeft) ||
                    isViewportSpacingLen(computed.gap) ||
                    isViewportSpacingLen(computed.rowGap) ||
                    isViewportSpacingLen(computed.columnGap)
                )
        ) {
            return true
        }
        return false
    }

    private fun hasViewportRelativeTypography(compStyle: ComponentStyle?, computed: ComputedStyle?): Boolean =
        compStyle?.fontSize?.dependsOnViewport() == true ||
            compStyle?.lineHeight?.dependsOnViewport() == true ||
            computed?.fontSize?.dependsOnViewport() == true ||
            computed?.lineHeight?.dependsOnViewport() == true

    private fun hasViewportRelativeDimensions(compStyle: ComponentStyle?, computed: ComputedStyle?): Boolean =
        (compStyle != null && (
            compStyle.width?.dependsOnViewport() == true ||
                compStyle.minWidth?.dependsOnViewport() == true ||
                compStyle.maxWidth?.dependsOnViewport() == true ||
                compStyle.height?.dependsOnViewport() == true ||
                compStyle.minHeight?.dependsOnViewport() == true ||
                compStyle.maxHeight?.dependsOnViewport() == true ||
                compStyle.flexBasis?.dependsOnViewport() == true ||
                compStyle.top?.dependsOnViewport() == true ||
                compStyle.right?.dependsOnViewport() == true ||
                compStyle.bottom?.dependsOnViewport() == true ||
                compStyle.left?.dependsOnViewport() == true ||
                compStyle.borderWidth?.dependsOnViewport() == true ||
                compStyle.borderTopWidth?.dependsOnViewport() == true ||
                compStyle.borderRightWidth?.dependsOnViewport() == true ||
                compStyle.borderBottomWidth?.dependsOnViewport() == true ||
                compStyle.borderLeftWidth?.dependsOnViewport() == true
            )) || (computed != null && (
            computed.width?.dependsOnViewport() == true ||
                computed.minWidth?.dependsOnViewport() == true ||
                computed.maxWidth?.dependsOnViewport() == true ||
                computed.height?.dependsOnViewport() == true ||
                computed.minHeight?.dependsOnViewport() == true ||
                computed.maxHeight?.dependsOnViewport() == true ||
                computed.flexBasis?.dependsOnViewport() == true ||
                computed.top?.dependsOnViewport() == true ||
                computed.right?.dependsOnViewport() == true ||
                computed.bottom?.dependsOnViewport() == true ||
                computed.left?.dependsOnViewport() == true ||
                computed.borderWidth?.dependsOnViewport() == true ||
                computed.borderTopWidth?.dependsOnViewport() == true ||
                computed.borderRightWidth?.dependsOnViewport() == true ||
                computed.borderBottomWidth?.dependsOnViewport() == true ||
                computed.borderLeftWidth?.dependsOnViewport() == true
            ))

    internal fun hasViewportDependencyCached(): Boolean {
        val compVer = structuralCompStyleVersion
        val layoutVer = layoutComputedStyleVersion
        val attrVer = nativeWidget.selfAttrMutationVersion
        if (cachedVpDepCompVer == compVer &&
            cachedVpDepLayoutVer == layoutVer &&
            cachedVpDepAttrVer == attrVer
        ) {
            return cachedVpDep
        }
        val compStyle = getComponentStyle()
        val computed = resolveEffectiveStyle()
        val result = hasViewportRelativeSpacing(compStyle, computed) ||
            hasViewportRelativeTypography(compStyle, computed) ||
            hasViewportRelativeDimensions(compStyle, computed)
        cachedVpDep = result
        cachedVpDepCompVer = compVer
        cachedVpDepLayoutVer = layoutVer
        cachedVpDepAttrVer = attrVer
        return result
    }

    internal fun syncViewportDependencyRegistration() {
        val dep = !isDisposed && hasViewportDependencyCached()
        DesktopNativeWidget.setViewportDependentWidget(nativeWidget, dep)
    }

    fun getEffectivePaddingInsets(
        referenceWidthPx: Float = nativeWidget.bounds.width.toFloat(),
        referenceHeightPx: Float = nativeWidget.bounds.height.toFloat()
    ): EdgeInsets {
        explicitPadding?.let { return it }

        val compStyle = lastComponentStyle
        val sheetStyle = lastComputedStyle
        val hasViewportPad = (compStyle != null && hasViewportBoxEdges(
            compStyle.padding,
            compStyle.paddingTop,
            compStyle.paddingRight,
            compStyle.paddingBottom,
            compStyle.paddingLeft
        )) || (sheetStyle != null && hasViewportBoxEdges(
            sheetStyle.padding,
            sheetStyle.paddingTop,
            sheetStyle.paddingRight,
            sheetStyle.paddingBottom,
            sheetStyle.paddingLeft
        ))
        if (!hasViewportPad && nativeWidget.padding != EdgeInsets.ZERO) return nativeWidget.padding

        val allPx = styleSnapshot.paddingAll?.toPixels()?.coerceAtLeast(0) ?: 0
        val xPx = styleSnapshot.paddingX?.toPixels()?.coerceAtLeast(0) ?: allPx
        val yPx = styleSnapshot.paddingY?.toPixels()?.coerceAtLeast(0) ?: allPx
        val snapTopPx = styleSnapshot.paddingTop?.toPixels()?.coerceAtLeast(0) ?: yPx
        val snapBottomPx = styleSnapshot.paddingBottom?.toPixels()?.coerceAtLeast(0) ?: yPx
        val snapLeftPx = styleSnapshot.paddingStart?.toPixels()?.coerceAtLeast(0) ?: xPx
        val snapRightPx = styleSnapshot.paddingEnd?.toPixels()?.coerceAtLeast(0) ?: xPx

        if (compStyle != null || sheetStyle != null) {
            val (vpW, vpH) = resolveViewportSizePx()
            val horizCtx = CssResolveContext(
                referenceBasisPx = referenceWidthPx,
                viewportWidthPx = vpW,
                viewportHeightPx = vpH
            )
            val vertCtx = CssResolveContext(
                referenceBasisPx = referenceHeightPx,
                viewportWidthPx = vpW,
                viewportHeightPx = vpH
            )
            val compBase = compStyle?.padding?.toEdgeInsets(horizCtx, referenceWidthPx, referenceHeightPx)
            val sheetBase = sheetStyle?.padding?.toEdgeInsets(horizCtx, referenceWidthPx, referenceHeightPx)
            val top = compStyle?.paddingTop?.resolvePx(vertCtx)?.roundToInt()
                ?: compBase?.top
                ?: sheetStyle?.paddingTop?.resolvePx(vertCtx)?.roundToInt()
                ?: sheetBase?.top
                ?: snapTopPx
            val right = compStyle?.paddingRight?.resolvePx(horizCtx)?.roundToInt()
                ?: compBase?.right
                ?: sheetStyle?.paddingRight?.resolvePx(horizCtx)?.roundToInt()
                ?: sheetBase?.right
                ?: snapRightPx
            val bottom = compStyle?.paddingBottom?.resolvePx(vertCtx)?.roundToInt()
                ?: compBase?.bottom
                ?: sheetStyle?.paddingBottom?.resolvePx(vertCtx)?.roundToInt()
                ?: sheetBase?.bottom
                ?: snapBottomPx
            val left = compStyle?.paddingLeft?.resolvePx(horizCtx)?.roundToInt()
                ?: compBase?.left
                ?: sheetStyle?.paddingLeft?.resolvePx(horizCtx)?.roundToInt()
                ?: sheetBase?.left
                ?: snapLeftPx
            if (top != 0 || right != 0 || bottom != 0 || left != 0) {
                return EdgeInsets(top = top, right = right, bottom = bottom, left = left)
            }
        }
        if (nativeWidget.padding != EdgeInsets.ZERO) return nativeWidget.padding
        return EdgeInsets(top = snapTopPx, right = snapRightPx, bottom = snapBottomPx, left = snapLeftPx)
    }

    fun getEffectiveMarginInsets(
        referenceWidthPx: Float = nativeWidget.bounds.width.toFloat(),
        referenceHeightPx: Float = nativeWidget.bounds.height.toFloat()
    ): EdgeInsets {
        explicitMargin?.let { return it }

        val compStyle = lastComponentStyle
        val sheetStyle = lastComputedStyle
        val hasViewportMargin = (compStyle != null && hasViewportBoxEdges(
            compStyle.margin,
            compStyle.marginTop,
            compStyle.marginRight,
            compStyle.marginBottom,
            compStyle.marginLeft
        )) || (sheetStyle != null && hasViewportBoxEdges(
            sheetStyle.margin,
            sheetStyle.marginTop,
            sheetStyle.marginRight,
            sheetStyle.marginBottom,
            sheetStyle.marginLeft
        ))
        if (!hasViewportMargin && nativeWidget.margin != EdgeInsets.ZERO) return nativeWidget.margin

        val allPx = styleSnapshot.marginAll?.toPixels()?.coerceAtLeast(0) ?: 0
        val xPx = styleSnapshot.marginX?.toPixels()?.coerceAtLeast(0) ?: allPx
        val yPx = styleSnapshot.marginY?.toPixels()?.coerceAtLeast(0) ?: allPx
        val snapTopPx = styleSnapshot.marginTop?.toPixels()?.coerceAtLeast(0) ?: yPx
        val snapBottomPx = styleSnapshot.marginBottom?.toPixels()?.coerceAtLeast(0) ?: yPx
        val snapLeftPx = styleSnapshot.marginStart?.toPixels()?.coerceAtLeast(0) ?: xPx
        val snapRightPx = styleSnapshot.marginEnd?.toPixels()?.coerceAtLeast(0) ?: xPx

        if (compStyle != null || sheetStyle != null) {
            val (vpW, vpH) = resolveViewportSizePx()
            val horizCtx = CssResolveContext(
                referenceBasisPx = referenceWidthPx,
                viewportWidthPx = vpW,
                viewportHeightPx = vpH
            )
            val vertCtx = CssResolveContext(
                referenceBasisPx = referenceHeightPx,
                viewportWidthPx = vpW,
                viewportHeightPx = vpH
            )
            val compBase = compStyle?.margin?.toEdgeInsets(horizCtx, referenceWidthPx, referenceHeightPx)
            val sheetBase = sheetStyle?.margin?.toEdgeInsets(horizCtx, referenceWidthPx, referenceHeightPx)
            val top = compStyle?.marginTop?.resolvePx(vertCtx)?.roundToInt()
                ?: compBase?.top
                ?: sheetStyle?.marginTop?.resolvePx(vertCtx)?.roundToInt()
                ?: sheetBase?.top
                ?: snapTopPx
            val right = compStyle?.marginRight?.resolvePx(horizCtx)?.roundToInt()
                ?: compBase?.right
                ?: sheetStyle?.marginRight?.resolvePx(horizCtx)?.roundToInt()
                ?: sheetBase?.right
                ?: snapRightPx
            val bottom = compStyle?.marginBottom?.resolvePx(vertCtx)?.roundToInt()
                ?: compBase?.bottom
                ?: sheetStyle?.marginBottom?.resolvePx(vertCtx)?.roundToInt()
                ?: sheetBase?.bottom
                ?: snapBottomPx
            val left = compStyle?.marginLeft?.resolvePx(horizCtx)?.roundToInt()
                ?: compBase?.left
                ?: sheetStyle?.marginLeft?.resolvePx(horizCtx)?.roundToInt()
                ?: sheetBase?.left
                ?: snapLeftPx
            if (top != 0 || right != 0 || bottom != 0 || left != 0) {
                return EdgeInsets(top = top, right = right, bottom = bottom, left = left)
            }
        }
        if (nativeWidget.margin != EdgeInsets.ZERO) return nativeWidget.margin
        return EdgeInsets(top = snapTopPx, right = snapRightPx, bottom = snapBottomPx, left = snapLeftPx)
    }

    fun isHorizontalMarginAuto(): Pair<Boolean, Boolean> {
        val startScale = styleSnapshot.marginStart ?: styleSnapshot.marginX ?: styleSnapshot.marginAll
        val endScale = styleSnapshot.marginEnd ?: styleSnapshot.marginX ?: styleSnapshot.marginAll
        val leftAuto = startScale == SpacingScale.AUTO ||
            lastComponentStyle?.marginLeft?.isAuto == true ||
            lastComponentStyle?.margin?.left?.isAuto == true
        val rightAuto = endScale == SpacingScale.AUTO ||
            lastComponentStyle?.marginRight?.isAuto == true ||
            lastComponentStyle?.margin?.right?.isAuto == true
        return leftAuto to rightAuto
    }

    fun resolveBootstrapWidthFraction(): Float? {
        styleSnapshot.width?.fraction?.let { return it }
        if ("w-100" in styleSnapshot.customClasses) return 1.0f
        if ("w-75" in styleSnapshot.customClasses) return 0.75f
        if ("w-50" in styleSnapshot.customClasses) return 0.50f
        if ("w-25" in styleSnapshot.customClasses) return 0.25f
        val styleWidth = lastComponentStyle?.width
        if (styleWidth != null && styleWidth.unit == CssUnit.PERCENT) {
            return (styleWidth.value / 100f).coerceIn(0f, 1f)
        }
        return null
    }

    fun resolveBootstrapHeightFraction(): Float? {
        styleSnapshot.height?.fraction?.let { return it }
        if ("h-100" in styleSnapshot.customClasses) return 1.0f
        if ("h-75" in styleSnapshot.customClasses) return 0.75f
        if ("h-50" in styleSnapshot.customClasses) return 0.50f
        if ("h-25" in styleSnapshot.customClasses) return 0.25f
        val styleHeight = lastComponentStyle?.height
        if (styleHeight != null && styleHeight.unit == CssUnit.PERCENT) {
            return (styleHeight.value / 100f).coerceIn(0f, 1f)
        }
        return null
    }

    override fun applyComputedStyle(style: ComputedStyle) {
        val prevStyle = lastComputedStyle
        if (prevStyle != null && prevStyle == style) return
        if (prevStyle != null &&
            !hasComputedVisualDifference(prevStyle, style) &&
            !hasComputedStructuralLayoutDifference(prevStyle, style)
        ) {
            val boxOffsetChanged = hasComputedBoxOffsetDifference(prevStyle, style)
            if (boxOffsetChanged) {
                layoutComputedStyleVersion++
            }
            lastComputedStyle = style
            nativeWidget.putQuietVisualAttr("computedStyle", style)
            syncViewportDependencyRegistration()
            if (prevStyle.transitions != style.transitions ||
                prevStyle.transitionProperties != style.transitionProperties ||
                prevStyle.transitionDurations != style.transitionDurations ||
                prevStyle.transitionTimingFunctions != style.transitionTimingFunctions ||
                prevStyle.transitionDelays != style.transitionDelays
            ) {
                val effTransitions = style.resolveEffectiveTransitions()
                if (effTransitions.isNotEmpty()) nativeWidget.attributes["transition"] = effTransitions
                else nativeWidget.attributes.remove("transition")
            }
            if (prevStyle.pointerEventsEnabled != style.pointerEventsEnabled ||
                prevStyle.pointerEvents != style.pointerEvents ||
                prevStyle.cursor != style.cursor ||
                prevStyle.isImportant(CssProperty.POINTER_EVENTS) != style.isImportant(CssProperty.POINTER_EVENTS) ||
                prevStyle.hasProperty(CssProperty.POINTER_EVENTS) != style.hasProperty(CssProperty.POINTER_EVENTS)
            ) {
                syncPointerEventsAndCursorOnly()
            }
            if (boxOffsetChanged) {
                val anyBoxAttrChanged = updateBoxOffsetAttributes(lastComponentStyle, style)
                if (batchAttachDepth > 0) {
                    batchStyleDirty = true
                } else if (anyBoxAttrChanged) {
                    nativeWidget.notifyTreeInvalidated(visualOnly = false)
                }
            }
            return
        }
        val structuralChanged = prevStyle == null || hasComputedStructuralLayoutDifference(prevStyle, style)
        val layoutChanged = structuralChanged || hasComputedBoxOffsetDifference(prevStyle!!, style)
        if (structuralChanged) {
            structuralLayoutComputedStyleVersion++
        }
        if (layoutChanged) {
            layoutComputedStyleVersion++
        }
        lastComputedStyle = style
        if (acceptsAestheticSkinStyles()) {
            style.backgroundColor?.let { nativeWidget.attributes["backgroundColor"] = it }
                ?: run { if (lastComponentStyle?.backgroundColor == null) nativeWidget.attributes.remove("backgroundColor") }
            style.backgroundImage?.gradient?.let {
                backgroundGradientState = it
                nativeWidget.attributes["backgroundGradient"] = it
            }
        } else {
            backgroundColorState = null
            nativeWidget.attributes.remove("backgroundColor")
            backgroundGradientState = null
            nativeWidget.attributes.remove("backgroundGradient")
        }
        if (acceptsTypographyStyles()) {
            style.textColor?.let { nativeWidget.attributes["textColor"] = it }
            val (vpW, vpH) = resolveViewportSizePx()
            val vpCtx = CssResolveContext(viewportWidthPx = vpW, viewportHeightPx = vpH)
            val resolvedFontSizePx = lastComponentStyle?.fontSize?.resolvePx(vpCtx) ?: style.fontSize?.resolvePx(vpCtx)
            if (resolvedFontSizePx != null) {
                nativeWidget.attributes["fontSizePx"] = resolvedFontSizePx
            } else {
                nativeWidget.attributes.remove("fontSizePx")
            }
            val resolvedWeight = lastComponentStyle?.fontWeight?.name
                ?: styleSnapshot.fontWeight?.name
                ?: style.fontWeightNumeric
            if (resolvedWeight != null) {
                nativeWidget.attributes["fontWeight"] = resolvedWeight
            } else {
                nativeWidget.attributes.remove("fontWeight")
            }
        } else {
            nativeWidget.attributes.remove("textColor")
            nativeWidget.attributes.remove("fontSizePx")
            nativeWidget.attributes.remove("fontWeight")
        }
        if (acceptsAestheticSkinStyles()) {
            style.accentColor?.let { nativeWidget.attributes["accentColor"] = it }
        } else {
            nativeWidget.attributes.remove("accentColor")
        }
        val resolvedOp = (lastComponentStyle?.opacity ?: style.opacity).coerceIn(0f, 1f)
        applyResolvedOpacity(resolvedOp, notifyTree = false)
        val effTransitions = style.resolveEffectiveTransitions()
        if (effTransitions.isNotEmpty()) nativeWidget.attributes["transition"] = effTransitions else nativeWidget.attributes.remove("transition")
        if (acceptsAestheticSkinStyles()) {
            val bgImgUrl = style.backgroundImage?.urlOrPath
            if (bgImgUrl != null) nativeWidget.attributes["backgroundImageUrl"] = bgImgUrl else nativeWidget.attributes.remove("backgroundImageUrl")
            if (style.boxShadow != null) nativeWidget.attributes["boxShadow"] = style.boxShadow else nativeWidget.attributes.remove("boxShadow")
        } else {
            nativeWidget.attributes.remove("backgroundImageUrl")
            nativeWidget.attributes.remove("boxShadow")
        }
        if (acceptsTypographyStyles()) {
            if (style.textShadow != null) nativeWidget.attributes["textShadow"] = style.textShadow else nativeWidget.attributes.remove("textShadow")
        } else {
            nativeWidget.attributes.remove("textShadow")
        }
        if (!acceptsAestheticSkinStyles()) {
            nativeWidget.attributes.remove("backdropFilter")
            nativeWidget.attributes.remove("backdropBlurPx")
            nativeWidget.attributes.remove("cssFilter")
        } else {
            val bf = lastComponentStyle?.backdropFilter ?: style.backdropFilter
            if (bf != null && !bf.isNone) {
                nativeWidget.attributes["backdropFilter"] = bf
                val (vpW, vpH) = resolveViewportSizePx()
                val vpCtx = CssResolveContext(viewportWidthPx = vpW, viewportHeightPx = vpH)
                bf.blur?.resolvePx(vpCtx)?.takeIf { it > 0f }?.let {
                    nativeWidget.attributes["backdropBlurPx"] = it
                } ?: nativeWidget.attributes.remove("backdropBlurPx")
            } else {
                nativeWidget.attributes.remove("backdropFilter")
                nativeWidget.attributes.remove("backdropBlurPx")
            }
            val computedFgFilter = lastComponentStyle?.filter ?: style.filter
            if (computedFgFilter != null && !computedFgFilter.isNone) {
                nativeWidget.attributes["cssFilter"] = computedFgFilter
            } else {
                nativeWidget.attributes.remove("cssFilter")
            }
        }
        if (style.visibility == CssVisibility.HIDDEN || style.visibility == CssVisibility.COLLAPSE) {
            nativeWidget.attributes["visibilityHidden"] = true
        } else if (lastComponentStyle?.visibility != CssVisibility.HIDDEN &&
            lastComponentStyle?.visibility != CssVisibility.COLLAPSE &&
            styleSnapshot.visibility != BootstrapVisibility.INVISIBLE
        ) {
            nativeWidget.attributes.remove("visibilityHidden")
        }
        nativeWidget.attributes["computedStyle"] = style
        if (layoutChanged) {
            if (prevStyle == null ||
                prevStyle.padding != style.padding ||
                prevStyle.paddingTop != style.paddingTop ||
                prevStyle.paddingRight != style.paddingRight ||
                prevStyle.paddingBottom != style.paddingBottom ||
                prevStyle.paddingLeft != style.paddingLeft ||
                prevStyle.margin != style.margin ||
                prevStyle.marginTop != style.marginTop ||
                prevStyle.marginRight != style.marginRight ||
                prevStyle.marginBottom != style.marginBottom ||
                prevStyle.marginLeft != style.marginLeft
            ) {
                syncResolvedBoxSpacing(nativeWidget.cachedAllClassTokens)
            }
            syncResolvedLayoutAndInteractionAttributes()
        } else {
            syncPointerEventsAndCursorOnly()
        }
        onSyncStyledDelegateAfterBaseStyleUpdate()
        notifyStyleSyncedIfReady()
        if (batchAttachDepth > 0) {
            batchStyleDirty = true
        } else {
            nativeWidget.notifyTreeInvalidated(visualOnly = !layoutChanged)
        }
    }

    private fun hasComputedBoxOffsetDifference(a: ComputedStyle, b: ComputedStyle): Boolean =
        a.width != b.width ||
            a.height != b.height ||
            a.top != b.top ||
            a.right != b.right ||
            a.bottom != b.bottom ||
            a.left != b.left

    private fun hasComputedVisualDifference(a: ComputedStyle, b: ComputedStyle): Boolean =
        a.backgroundColor != b.backgroundColor ||
            a.textColor != b.textColor ||
            a.borderColor != b.borderColor ||
            a.borderTopColor != b.borderTopColor ||
            a.borderRightColor != b.borderRightColor ||
            a.borderBottomColor != b.borderBottomColor ||
            a.borderLeftColor != b.borderLeftColor ||
            a.accentColor != b.accentColor ||
            a.outlineColor != b.outlineColor ||
            a.focusRingColor != b.focusRingColor ||
            a.focusRingWidth != b.focusRingWidth ||
            a.backgroundImage != b.backgroundImage ||
            a.backgroundRepeat != b.backgroundRepeat ||
            a.backgroundAttachment != b.backgroundAttachment ||
            a.backgroundPosition != b.backgroundPosition ||
            a.backgroundSize != b.backgroundSize ||
            a.backgroundClip != b.backgroundClip ||
            a.backgroundOrigin != b.backgroundOrigin ||
            a.borderRadius != b.borderRadius ||
            a.borderTopStyle != b.borderTopStyle ||
            a.borderRightStyle != b.borderRightStyle ||
            a.borderBottomStyle != b.borderBottomStyle ||
            a.borderLeftStyle != b.borderLeftStyle ||
            a.outlineWidth != b.outlineWidth ||
            a.outlineStyle != b.outlineStyle ||
            a.outlineOffset != b.outlineOffset ||
            a.textAlign != b.textAlign ||
            a.textDecoration != b.textDecoration ||
            a.textTransform != b.textTransform ||
            a.textOverflow != b.textOverflow ||
            a.verticalAlign != b.verticalAlign ||
            a.textIndent != b.textIndent ||
            a.opacity != b.opacity ||
            a.filter != b.filter ||
            a.backdropFilter != b.backdropFilter ||
            a.boxShadow != b.boxShadow ||
            a.textShadow != b.textShadow ||
            a.transformOrigin != b.transformOrigin ||
            a.animations != b.animations ||
            a.animationNames != b.animationNames ||
            a.animationDurations != b.animationDurations ||
            a.animationTimingFunctions != b.animationTimingFunctions ||
            a.animationDelays != b.animationDelays ||
            a.animationIterationCounts != b.animationIterationCounts ||
            a.animationDirections != b.animationDirections ||
            a.animationFillModes != b.animationFillModes ||
            a.animationPlayStates != b.animationPlayStates ||
            a.userSelect != b.userSelect ||
            a.objectFit != b.objectFit ||
            a.listStyleType != b.listStyleType ||
            a.content != b.content ||
            a.borderCollapse != b.borderCollapse ||
            a.borderSpacing != b.borderSpacing ||
            a.customProperties != b.customProperties ||
            a.hoverStyle != b.hoverStyle ||
            a.focusStyle != b.focusStyle ||
            a.activeStyle != b.activeStyle ||
            a.disabledStyle != b.disabledStyle ||
            a.checkedStyle != b.checkedStyle ||
            a.beforeStyle != b.beforeStyle ||
            a.afterStyle != b.afterStyle

    private fun hasComputedStructuralLayoutDifference(a: ComputedStyle, b: ComputedStyle): Boolean {
        return a.display != b.display ||
            a.visibility != b.visibility ||
            a.position != b.position ||
            a.overflow != b.overflow ||
            a.overflowX != b.overflowX ||
            a.overflowY != b.overflowY ||
            a.flexDirection != b.flexDirection ||
            a.flexWrap != b.flexWrap ||
            a.justifyContent != b.justifyContent ||
            a.alignItems != b.alignItems ||
            a.alignSelf != b.alignSelf ||
            a.alignContent != b.alignContent ||
            a.flexGrow != b.flexGrow ||
            a.flexShrink != b.flexShrink ||
            a.flexBasis != b.flexBasis ||
            a.order != b.order ||
            a.gap != b.gap ||
            a.rowGap != b.rowGap ||
            a.columnGap != b.columnGap ||
            a.minWidth != b.minWidth ||
            a.minHeight != b.minHeight ||
            a.maxWidth != b.maxWidth ||
            a.maxHeight != b.maxHeight ||
            a.aspectRatio != b.aspectRatio ||
            a.zIndex != b.zIndex ||
            a.transform != b.transform ||
            a.boxSizing != b.boxSizing ||
            a.padding != b.padding ||
            a.paddingTop != b.paddingTop ||
            a.paddingRight != b.paddingRight ||
            a.paddingBottom != b.paddingBottom ||
            a.paddingLeft != b.paddingLeft ||
            a.margin != b.margin ||
            a.marginTop != b.marginTop ||
            a.marginRight != b.marginRight ||
            a.marginBottom != b.marginBottom ||
            a.marginLeft != b.marginLeft ||
            a.borderWidth != b.borderWidth ||
            a.borderTopWidth != b.borderTopWidth ||
            a.borderRightWidth != b.borderRightWidth ||
            a.borderBottomWidth != b.borderBottomWidth ||
            a.borderLeftWidth != b.borderLeftWidth ||
            a.borderStyle != b.borderStyle ||
            a.fontSize != b.fontSize ||
            a.fontFamily != b.fontFamily ||
            a.fontWeight != b.fontWeight ||
            a.fontWeightNumeric != b.fontWeightNumeric ||
            a.fontStyle != b.fontStyle ||
            a.lineHeight != b.lineHeight ||
            a.letterSpacing != b.letterSpacing ||
            a.whiteSpace != b.whiteSpace ||
            a.wordBreak != b.wordBreak ||
            a.floatSide != b.floatSide ||
            a.clearSide != b.clearSide ||
            a.gridTemplateColumns != b.gridTemplateColumns ||
            a.gridTemplateRows != b.gridTemplateRows ||
            a.gridTemplateAreas != b.gridTemplateAreas ||
            a.gridArea != b.gridArea ||
            a.gridColumn != b.gridColumn ||
            a.gridColumnStart != b.gridColumnStart ||
            a.gridColumnEnd != b.gridColumnEnd ||
            a.gridRow != b.gridRow ||
            a.gridRowStart != b.gridRowStart ||
            a.gridRowEnd != b.gridRowEnd ||
            a.gridAutoFlow != b.gridAutoFlow ||
            a.gridAutoRows != b.gridAutoRows ||
            a.gridAutoColumns != b.gridAutoColumns ||
            a.justifyItems != b.justifyItems ||
            a.justifySelf != b.justifySelf
    }

    private fun syncResolvedBoxSpacing(tokens: Set<String>) {
        val styledPad = (nativeWidget.attributes["styledButtonVisuals"] as? com.nexustools.genericui.style.css.StyledVisualSpec)?.padding
            ?: (nativeWidget.attributes["styledComponentVisuals"] as? com.nexustools.genericui.style.css.StyledVisualSpec)?.padding
            ?: (nativeWidget.attributes["styledContainerVisuals"] as? com.nexustools.genericui.style.css.StyledVisualSpec)?.padding
            ?: (nativeWidget.attributes["styledTextInputVisuals"] as? com.nexustools.genericui.style.css.StyledVisualSpec)?.padding
        val resolvedPad = explicitPadding ?: styledPad ?: run {
            val pAll = styleSnapshot.paddingAll?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_P)
            val pX = styleSnapshot.paddingX?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_PX) ?: pAll
            val pY = styleSnapshot.paddingY?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_PY) ?: pAll
            val pTop = styleSnapshot.paddingTop?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_PT) ?: pY ?: 0
            val pBottom = styleSnapshot.paddingBottom?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_PB) ?: pY ?: 0
            val pLeft = styleSnapshot.paddingStart?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_PS) ?: pX ?: 0
            val pRight = styleSnapshot.paddingEnd?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_PE) ?: pX ?: 0
            val comp = lastComponentStyle
            val sheet = lastComputedStyle
            if (comp != null || sheet != null) {
                val refW = nativeWidget.bounds.width.toFloat()
                val refH = nativeWidget.bounds.height.toFloat()
                val (vpW, vpH) = resolveViewportSizePx()
                val horizCtx = CssResolveContext(referenceBasisPx = refW, viewportWidthPx = vpW, viewportHeightPx = vpH)
                val vertCtx = CssResolveContext(referenceBasisPx = refH, viewportWidthPx = vpW, viewportHeightPx = vpH)
                val compBase = comp?.padding?.toEdgeInsets(horizCtx, refW, refH)
                val sheetBase = sheet?.padding?.toEdgeInsets(horizCtx, refW, refH)
                EdgeInsets(
                    top = comp?.paddingTop?.resolvePx(vertCtx)?.roundToInt()
                        ?: compBase?.top
                        ?: sheet?.paddingTop?.resolvePx(vertCtx)?.roundToInt()
                        ?: sheetBase?.top
                        ?: pTop,
                    right = comp?.paddingRight?.resolvePx(horizCtx)?.roundToInt()
                        ?: compBase?.right
                        ?: sheet?.paddingRight?.resolvePx(horizCtx)?.roundToInt()
                        ?: sheetBase?.right
                        ?: pRight,
                    bottom = comp?.paddingBottom?.resolvePx(vertCtx)?.roundToInt()
                        ?: compBase?.bottom
                        ?: sheet?.paddingBottom?.resolvePx(vertCtx)?.roundToInt()
                        ?: sheetBase?.bottom
                        ?: pBottom,
                    left = comp?.paddingLeft?.resolvePx(horizCtx)?.roundToInt()
                        ?: compBase?.left
                        ?: sheet?.paddingLeft?.resolvePx(horizCtx)?.roundToInt()
                        ?: sheetBase?.left
                        ?: pLeft
                )
            } else {
                EdgeInsets(top = pTop, right = pRight, bottom = pBottom, left = pLeft)
            }
        }
        nativeWidget.padding = resolvedPad

        val resolvedMargin = explicitMargin ?: run {
            val mAll = styleSnapshot.marginAll?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_M)
            val mX = styleSnapshot.marginX?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_MX) ?: mAll
            val mY = styleSnapshot.marginY?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_MY) ?: mAll
            val mTop = styleSnapshot.marginTop?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_MT) ?: mY ?: 0
            val mBottom = styleSnapshot.marginBottom?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_MB) ?: mY ?: 0
            val mLeft = styleSnapshot.marginStart?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_MS) ?: mX ?: 0
            val mRight = styleSnapshot.marginEnd?.toPixels()?.coerceAtLeast(0) ?: spacingTokenPx(tokens, TOKENS_ME) ?: mX ?: 0
            val comp = lastComponentStyle
            val sheet = lastComputedStyle
            if (comp != null || sheet != null) {
                val refW = nativeWidget.bounds.width.toFloat()
                val refH = nativeWidget.bounds.height.toFloat()
                val (vpW, vpH) = resolveViewportSizePx()
                val horizCtx = CssResolveContext(referenceBasisPx = refW, viewportWidthPx = vpW, viewportHeightPx = vpH)
                val vertCtx = CssResolveContext(referenceBasisPx = refH, viewportWidthPx = vpW, viewportHeightPx = vpH)
                val compBase = comp?.margin?.toEdgeInsets(horizCtx, refW, refH)
                val sheetBase = sheet?.margin?.toEdgeInsets(horizCtx, refW, refH)
                EdgeInsets(
                    top = comp?.marginTop?.resolvePx(vertCtx)?.roundToInt()
                        ?: compBase?.top
                        ?: sheet?.marginTop?.resolvePx(vertCtx)?.roundToInt()
                        ?: sheetBase?.top
                        ?: mTop,
                    right = comp?.marginRight?.resolvePx(horizCtx)?.roundToInt()
                        ?: compBase?.right
                        ?: sheet?.marginRight?.resolvePx(horizCtx)?.roundToInt()
                        ?: sheetBase?.right
                        ?: mRight,
                    bottom = comp?.marginBottom?.resolvePx(vertCtx)?.roundToInt()
                        ?: compBase?.bottom
                        ?: sheet?.marginBottom?.resolvePx(vertCtx)?.roundToInt()
                        ?: sheetBase?.bottom
                        ?: mBottom,
                    left = comp?.marginLeft?.resolvePx(horizCtx)?.roundToInt()
                        ?: compBase?.left
                        ?: sheet?.marginLeft?.resolvePx(horizCtx)?.roundToInt()
                        ?: sheetBase?.left
                        ?: mLeft
                )
            } else {
                EdgeInsets(top = mTop, right = mRight, bottom = mBottom, left = mLeft)
            }
        }
        nativeWidget.margin = resolvedMargin
    }

    open fun acceptsAestheticSkinStyles(): Boolean {
        if (isHostedInCustomStyleEngine()) return true
        if (this is DesktopStyledComponentNativeImpl<*>) return true
        val role = nativeWidget.attributes["componentRole"] as? String ?: ""
        return role == "styled-button" ||
            role == "styled-component" ||
            role == "styled-container" ||
            role == "styled-text-input" ||
            nativeWidget.attributes.containsKey("styledButtonVisuals") ||
            nativeWidget.attributes.containsKey("styledComponentVisuals") ||
            nativeWidget.attributes.containsKey("styledContainerVisuals") ||
            nativeWidget.attributes.containsKey("styledTextInputVisuals")
    }

    open fun acceptsTypographyStyles(): Boolean {
        if (acceptsAestheticSkinStyles()) return true
        val cls = nativeWidget.nativeClassName.lowercase()
        val role = (nativeWidget.attributes["componentRole"] as? String ?: "").lowercase()
        return cls in TYPOGRAPHY_WIDGET_CLASSES || role in TYPOGRAPHY_WIDGET_ROLES
    }

    open fun isHostedInCustomStyleEngine(): Boolean {
        val treeVer = DesktopNativeWidget.globalTreeMutationVersion
        val styleEngineVer = DesktopNativeWidget.globalStyleEngineMutationVersion
        if (cachedCustomStyleEngineTreeVer == treeVer && cachedCustomStyleEngineVer == styleEngineVer) {
            return cachedCustomStyleEngineValue
        }
        var result = false
        var cur: DesktopNativeWidget? = nativeWidget
        while (cur != null) {
            when (cur.cachedStyleEngineMode) {
                1.toByte() -> {
                    result = true
                    break
                }
                2.toByte() -> {
                    result = false
                    break
                }
            }
            cur = cur.parentWidget
        }
        cachedCustomStyleEngineTreeVer = treeVer
        cachedCustomStyleEngineVer = styleEngineVer
        cachedCustomStyleEngineValue = result
        return result
    }

    open fun acceptsBootstrapSemanticColors(): Boolean {
        if (isHostedInCustomStyleEngine()) return true
        if (this is ButtonNativeImpl<*>) return true
        val tagName = (nativeWidget.attributes["tagName"] as? String)
            ?: (nativeWidget.attributes["data-genericui-tag"] as? String)
            ?: nativeWidget.nativeClassName
        if (cachedBootstrapColorTag == tagName && cachedBootstrapColorPrefix == componentClassPrefix) {
            return cachedBootstrapColorAllowed
        }
        val allowed = AestheticStylePolicy.isBootstrapSpecificNonControlTagOrPrefix(tagName, componentClassPrefix) ||
            AestheticStylePolicy.isStandardButtonTagOrPrefix(tagName, componentClassPrefix)
        cachedBootstrapColorTag = tagName
        cachedBootstrapColorPrefix = componentClassPrefix
        cachedBootstrapColorAllowed = allowed
        return allowed
    }

    open fun setBackgroundGradientInternal(gradient: Gradient?) {
        if (backgroundGradientState != gradient || nativeWidget.attributes["backgroundGradient"] != gradient) {
            backgroundGradientState = gradient
            nativeWidget.attributes["backgroundGradient"] = gradient
            notifyTreeInvalidated()
        }
    }

    open fun getBackgroundGradientInternal(): Gradient? =
        backgroundGradientState
            ?: lastComponentStyle?.backgroundImage?.gradient
            ?: lastComputedStyle?.backgroundImage?.gradient

    override fun setHoveredState(hovered: Boolean) {
        val effective = hovered && nativeWidget.enabled
        if (hoveredState == effective) return
        hoveredState = effective
        nativeWidget.attributes["hovered"] = effective
    }

    override fun isHoveredState(): Boolean = hoveredState

    override fun setFocusedState(focused: Boolean) {
        val effective = focused && nativeWidget.enabled && focusableState && nativeWidget.isEffectivelyFocusable()
        if (focusedState == effective) return
        focusedState = effective
        nativeWidget.attributes["focused"] = effective
    }

    override fun isFocusedState(): Boolean = focusedState

    override fun setActivePressedState(active: Boolean) {
        val effective = active && nativeWidget.enabled
        if (activePressedState == effective) return
        activePressedState = effective
        nativeWidget.attributes["activePressed"] = effective
    }

    override fun isActivePressedState(): Boolean = activePressedState

    fun getComputedStyle(): ComputedStyle? = lastComputedStyle

    fun resolveEffectiveStyle(): ComputedStyle? {
        val base = lastComputedStyle ?: return null
        val hov = hoveredState
        val foc = focusedState
        val act = activePressedState
        val ena = nativeWidget.enabled
        if (base === cachedEffectiveBase &&
            hov == cachedEffectiveHovered &&
            foc == cachedEffectiveFocused &&
            act == cachedEffectiveActive &&
            ena == cachedEffectiveEnabled
        ) {
            return cachedEffectiveResult
        }
        val resolved = base.resolveForState(
            hovered = hov,
            focused = foc,
            active = act,
            enabled = ena
        )
        cachedEffectiveBase = base
        cachedEffectiveHovered = hov
        cachedEffectiveFocused = foc
        cachedEffectiveActive = act
        cachedEffectiveEnabled = ena
        cachedEffectiveResult = resolved
        return resolved
    }

    fun resolveSemanticBootstrapColor(darkTheme: Boolean = false): RgbaColor? {
        if (!acceptsBootstrapSemanticColors()) return null
        val semanticType = styleSnapshot.type?.takeIf { it.isSemantic }
            ?: styleSnapshot.backgroundType?.takeIf { it.isSemantic }
            ?: return null
        return BootstrapColorPalette.resolveColor(semanticType, darkTheme)
    }

    fun resolveSemanticBootstrapForeground(darkTheme: Boolean = false): RgbaColor? {
        if (!acceptsBootstrapSemanticColors()) return null
        styleSnapshot.textColorType?.takeIf { it.isSemantic }?.let {
            return BootstrapColorPalette.resolveColor(it, darkTheme)
        }
        val semanticType = styleSnapshot.type?.takeIf { it.isSemantic } ?: return null
        return if (styleSnapshot.outline) {
            BootstrapColorPalette.resolveColor(semanticType, darkTheme)
        } else {
            BootstrapColorPalette.resolveForegroundOn(semanticType, darkTheme)
        }
    }

    fun getEffectiveAccentColor(darkTheme: Boolean = false): RgbaColor? =
        if (acceptsAestheticSkinStyles()) {
            lastComponentStyle?.accentColor
                ?: resolveEffectiveStyle()?.accentColor
                ?: getEffectiveBackgroundColor()
                ?: resolveSemanticBootstrapColor(darkTheme)
        } else {
            resolveSemanticBootstrapColor(darkTheme)
        }

    fun getEffectiveBackgroundColor(): RgbaColor? =
        if (!acceptsAestheticSkinStyles()) {
            null
        } else {
            backgroundColorState
                ?: lastComponentStyle?.backgroundColor
                ?: resolveEffectiveStyle()?.backgroundColor
        }

    fun getEffectiveTextColor(): RgbaColor? =
        if (!acceptsTypographyStyles()) {
            null
        } else {
            lastComponentStyle?.color
                ?: resolveEffectiveStyle()?.textColor
                ?: lastComputedStyle?.textColor
        }

    fun getEffectiveBackgroundGradient(): Gradient? =
        if (!acceptsAestheticSkinStyles()) {
            null
        } else {
            resolveEffectiveStyle()?.backgroundImage?.gradient
                ?: lastComponentStyle?.backgroundImage?.gradient
                ?: backgroundGradientState
        }

    override fun supportsNativeTransitions(): Boolean = false

    override fun configureNativeTransitions(specs: List<CssTransitionSpec>) {
        nativeWidget.attributes["nativeTransitionSpecs"] = specs
    }

    override fun runNativeTransition(
        property: String,
        fromValue: String?,
        toValue: String,
        spec: CssTransitionSpec,
        onComplete: () -> Unit
    ): Boolean = false

    override fun setOnClick(listener: (() -> Unit)?) {
        onClickListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnDoubleClick(listener: (() -> Unit)?) {
        onDoubleClickListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {
        onContextMenuListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {
        onPointerDownListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {
        onPointerMoveListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {
        onPointerUpListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnPointerEnter(listener: ((PointerEvent) -> Unit)?) {
        onPointerEnterListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnPointerLeave(listener: ((PointerEvent) -> Unit)?) {
        onPointerLeaveListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {
        onWheelListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {
        onKeyDownListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {
        onKeyUpListener = listener
        if (baseInitialized) onNativeInputListenersChanged()
    }

    override fun setOnBeforeTargetFramePresent(listener: ((frameSwapCount: Long, timestampMs: Double?) -> Unit)?) {
        if (listener != null) {
            nativeWidget.attributes["onBeforeTargetFramePresent"] = listener
        } else {
            nativeWidget.attributes.remove("onBeforeTargetFramePresent")
        }
    }

    companion object {
        private val BIT_BG_COLOR = 1L shl CssProperty.BACKGROUND_COLOR.ordinal
        private val BIT_BG_IMAGE = 1L shl CssProperty.BACKGROUND_IMAGE.ordinal
        private val BIT_COLOR = 1L shl CssProperty.COLOR.ordinal
        private val BIT_ACCENT_COLOR = 1L shl CssProperty.ACCENT_COLOR.ordinal
        private val BIT_OPACITY = 1L shl CssProperty.OPACITY.ordinal
        private val BIT_DISPLAY = 1L shl CssProperty.DISPLAY.ordinal
        private val BIT_VISIBILITY = 1L shl CssProperty.VISIBILITY.ordinal
        private val BIT_POSITION = 1L shl CssProperty.POSITION.ordinal
        private val BIT_MIN_WIDTH = 1L shl CssProperty.MIN_WIDTH.ordinal
        private val BIT_MIN_HEIGHT = 1L shl CssProperty.MIN_HEIGHT.ordinal
        private val BIT_MAX_WIDTH = 1L shl CssProperty.MAX_WIDTH.ordinal
        private val BIT_MAX_HEIGHT = 1L shl CssProperty.MAX_HEIGHT.ordinal
        private val BIT_MARGIN = 1L shl CssProperty.MARGIN.ordinal
        private val BIT_MARGIN_TOP = 1L shl CssProperty.MARGIN_TOP.ordinal
        private val BIT_MARGIN_RIGHT = 1L shl CssProperty.MARGIN_RIGHT.ordinal
        private val BIT_MARGIN_BOTTOM = 1L shl CssProperty.MARGIN_BOTTOM.ordinal
        private val BIT_MARGIN_LEFT = 1L shl CssProperty.MARGIN_LEFT.ordinal
        private val BIT_PADDING = 1L shl CssProperty.PADDING.ordinal
        private val BIT_PADDING_TOP = 1L shl CssProperty.PADDING_TOP.ordinal
        private val BIT_PADDING_RIGHT = 1L shl CssProperty.PADDING_RIGHT.ordinal
        private val BIT_PADDING_BOTTOM = 1L shl CssProperty.PADDING_BOTTOM.ordinal
        private val BIT_PADDING_LEFT = 1L shl CssProperty.PADDING_LEFT.ordinal
        private val BIT_BORDER_WIDTH = 1L shl CssProperty.BORDER_WIDTH.ordinal
        private val BIT_BORDER_STYLE = 1L shl CssProperty.BORDER_STYLE.ordinal
        private val BIT_BORDER_COLOR = 1L shl CssProperty.BORDER_COLOR.ordinal
        private val BIT_BORDER_RADIUS = 1L shl CssProperty.BORDER_RADIUS.ordinal
        private val BIT_BOX_SHADOW = 1L shl CssProperty.BOX_SHADOW.ordinal
        private val BIT_TEXT_SHADOW = 1L shl CssProperty.TEXT_SHADOW.ordinal
        private val BIT_FONT_SIZE = 1L shl CssProperty.FONT_SIZE.ordinal
        private val BIT_FONT_WEIGHT = 1L shl CssProperty.FONT_WEIGHT.ordinal
        private val BIT_FLEX_DIRECTION = 1L shl CssProperty.FLEX_DIRECTION.ordinal
        private val BIT_FLEX_WRAP = 1L shl CssProperty.FLEX_WRAP.ordinal
        private val BIT_JUSTIFY_CONTENT = 1L shl CssProperty.JUSTIFY_CONTENT.ordinal
        private val BIT_ALIGN_ITEMS = 1L shl CssProperty.ALIGN_ITEMS.ordinal
        private val BIT_ALIGN_SELF = 1L shl CssProperty.ALIGN_SELF.ordinal
        private val BIT_FLEX_GROW = 1L shl CssProperty.FLEX_GROW.ordinal
        private val BIT_FLEX_SHRINK = 1L shl CssProperty.FLEX_SHRINK.ordinal
        private val BIT_FLEX_BASIS = 1L shl CssProperty.FLEX_BASIS.ordinal
        private val BIT_ORDER = 1L shl CssProperty.ORDER.ordinal

        private val BIT_GAP = 1L shl (CssProperty.GAP.ordinal - 64)
        private val BIT_ROW_GAP = 1L shl (CssProperty.ROW_GAP.ordinal - 64)
        private val BIT_COLUMN_GAP = 1L shl (CssProperty.COLUMN_GAP.ordinal - 64)
        private val BIT_OVERFLOW = 1L shl (CssProperty.OVERFLOW.ordinal - 64)
        private val BIT_OVERFLOW_X = 1L shl (CssProperty.OVERFLOW_X.ordinal - 64)
        private val BIT_OVERFLOW_Y = 1L shl (CssProperty.OVERFLOW_Y.ordinal - 64)
        private val BIT_CURSOR = 1L shl (CssProperty.CURSOR.ordinal - 64)
        private val BIT_POINTER_EVENTS = 1L shl (CssProperty.POINTER_EVENTS.ordinal - 64)
        private val BIT_ASPECT_RATIO = 1L shl (CssProperty.ASPECT_RATIO.ordinal - 64)
        private val BIT_Z_INDEX = 1L shl (CssProperty.Z_INDEX.ordinal - 64)
        private val BIT_TRANSFORM = 1L shl (CssProperty.TRANSFORM.ordinal - 64)
        private val BIT_FILTER = 1L shl (CssProperty.FILTER.ordinal - 64)
        private val BIT_BACKDROP_FILTER = 1L shl (CssProperty.BACKDROP_FILTER.ordinal - 64)

        private val BOX_OFFSET_LOW_MASK: Long =
            (1L shl CssProperty.TOP.ordinal) or
                (1L shl CssProperty.RIGHT.ordinal) or
                (1L shl CssProperty.BOTTOM.ordinal) or
                (1L shl CssProperty.LEFT.ordinal) or
                (1L shl CssProperty.WIDTH.ordinal) or
                (1L shl CssProperty.HEIGHT.ordinal)

        private val TRACKED_NON_BOX_LOW_MASK: Long =
            BIT_BG_COLOR or BIT_BG_IMAGE or BIT_COLOR or BIT_ACCENT_COLOR or BIT_OPACITY or
                BIT_DISPLAY or BIT_VISIBILITY or BIT_POSITION or
                BIT_MIN_WIDTH or BIT_MIN_HEIGHT or BIT_MAX_WIDTH or BIT_MAX_HEIGHT or
                BIT_MARGIN or BIT_MARGIN_TOP or BIT_MARGIN_RIGHT or BIT_MARGIN_BOTTOM or BIT_MARGIN_LEFT or
                BIT_PADDING or BIT_PADDING_TOP or BIT_PADDING_RIGHT or BIT_PADDING_BOTTOM or BIT_PADDING_LEFT or
                BIT_BORDER_WIDTH or BIT_BORDER_STYLE or BIT_BORDER_COLOR or BIT_BORDER_RADIUS or
                BIT_BOX_SHADOW or BIT_TEXT_SHADOW or BIT_FONT_SIZE or BIT_FONT_WEIGHT or
                BIT_FLEX_DIRECTION or BIT_FLEX_WRAP or BIT_JUSTIFY_CONTENT or BIT_ALIGN_ITEMS or
                BIT_ALIGN_SELF or BIT_FLEX_GROW or BIT_FLEX_SHRINK or BIT_FLEX_BASIS or BIT_ORDER

        private val TRACKED_NON_BOX_HIGH_MASK: Long =
            BIT_GAP or BIT_ROW_GAP or BIT_COLUMN_GAP or
                BIT_OVERFLOW or BIT_OVERFLOW_X or BIT_OVERFLOW_Y or
                BIT_CURSOR or BIT_POINTER_EVENTS or BIT_ASPECT_RATIO or
                BIT_Z_INDEX or BIT_TRANSFORM or BIT_FILTER or BIT_BACKDROP_FILTER

        private val WHITESPACE_REGEX = Regex("\\s+")
        private val SPACING_SCALE_PX = intArrayOf(0, 4, 8, 16, 24, 48)
        private fun spacingTokens(prefix: String): Array<String> = Array(6) { "$prefix-$it" }
        private val TOKENS_P = spacingTokens("p")
        private val TOKENS_PX = spacingTokens("px")
        private val TOKENS_PY = spacingTokens("py")
        private val TOKENS_PT = spacingTokens("pt")
        private val TOKENS_PB = spacingTokens("pb")
        private val TOKENS_PS = spacingTokens("ps")
        private val TOKENS_PE = spacingTokens("pe")
        private val TOKENS_M = spacingTokens("m")
        private val TOKENS_MX = spacingTokens("mx")
        private val TOKENS_MY = spacingTokens("my")
        private val TOKENS_MT = spacingTokens("mt")
        private val TOKENS_MB = spacingTokens("mb")
        private val TOKENS_MS = spacingTokens("ms")
        private val TOKENS_ME = spacingTokens("me")
        private val TOKENS_GAP = spacingTokens("gap")
        private val TOKENS_G = spacingTokens("g")
        private val TOKENS_ROW_GAP = spacingTokens("row-gap")
        private val TOKENS_GY = spacingTokens("gy")
        private val TOKENS_COLUMN_GAP = spacingTokens("column-gap")
        private val TOKENS_GX = spacingTokens("gx")

        private val LAYOUT_UTILITY_EXACT_TOKENS = arrayOf(
            "row", "col", "card", "alert", "badge", "small", "lead", "clearfix",
            "visible", "invisible", "visually-hidden", "border", "modal", "container",
            "nav", "tabs", "h1", "h2", "h3", "h4", "h5", "h6",
            "btn", "form-control", "form-select", "input-group"
        )
        private val LAYOUT_UTILITY_PREFIXES = arrayOf(
            "d-", "flex-", "justify-content-", "align-", "order-",
            "gap-", "g-", "gx-", "gy-",
            "p-", "px-", "py-", "pt-", "pb-", "ps-", "pe-",
            "m-", "mx-", "my-", "mt-", "mb-", "ms-", "me-",
            "w-", "h-", "mw-", "mh-", "min-vw-", "min-vh-", "vw-", "vh-",
            "col-", "row-cols-", "offset-",
            "position-", "top-", "bottom-", "start-", "end-", "translate-",
            "overflow-", "ratio", "float-",
            "text-nowrap", "text-wrap", "text-break", "text-truncate",
            "fs-", "fw-", "lh-", "display-",
            "border-", "btn-", "form-", "input-", "card-", "alert-",
            "nav-", "tab-", "modal-", "gui-layer-", "container-", "fragment"
        )

        private fun spacingTokenPx(tokens: Set<String>, candidates: Array<String>): Int? {
            if (tokens.isEmpty()) return null
            for (scale in 0..5) {
                if (candidates[scale] in tokens) return SPACING_SCALE_PX[scale]
            }
            return null
        }

        private val TYPOGRAPHY_WIDGET_CLASSES = setOf(
            "label",
            "text",
            "heading",
            "badge",
            "blockquote",
            "codeblock",
            "code",
            "markdown",
            "markdownview"
        )
        private val TYPOGRAPHY_WIDGET_ROLES = setOf(
            "label",
            "text",
            "heading",
            "badge",
            "blockquote",
            "code-block",
            "markdown-view"
        )
    }
}
