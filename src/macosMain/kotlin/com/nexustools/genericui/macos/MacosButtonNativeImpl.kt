@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopEventBubbler
import com.nexustools.genericui.desktop.widget.DesktopButtonNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.mapper.BootstrapStyleSnapshot
import com.nexustools.genericui.style.theme.ThemeConfig
import com.nexustools.genericui.style.transition.CssTransitionSpec
import kotlinx.cinterop.cValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSAppearance
import platform.AppKit.NSAppearanceNameAqua
import platform.AppKit.NSBezelStyleFlexiblePush
import platform.AppKit.NSBezelStyleGlass
import platform.AppKit.NSBezelStylePush
import platform.AppKit.NSButton
import platform.AppKit.NSButtonTypeMomentaryPushIn
import platform.AppKit.NSControlSizeLarge
import platform.AppKit.NSControlSizeRegular
import platform.AppKit.NSControlSizeSmall
import platform.AppKit.NSFont
import platform.AppKit.NSImageLeading
import platform.AppKit.NSImageOnly
import platform.AppKit.NSLineBreakByTruncatingTail
import platform.AppKit.NSNoImage
import platform.AppKit.NSTextAlignmentCenter
import platform.AppKit.alignmentRectForFrame
import platform.AppKit.fittingSize
import platform.AppKit.setAppearance
import platform.Foundation.NSMakeRect
import platform.Foundation.NSNumber
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSSelectorFromString
import platform.Foundation.numberWithInteger
import platform.Foundation.setValue
import kotlin.math.ceil

/**
 * macOS AppKit retained implementation of [DesktopButtonNativeImpl] wrapping a genuine [NSButton].
 *
 * - Default mode (`BootstrapType.NONE` and `!outline`) leaves the native `NSButton` unmodified.
 * - Semantic modes use native AppKit button styling (`bezelColor` and `hasDestructiveAction` for
 *   filled buttons, and borderless `showsBorderOnlyWhileMouseInside` + `contentTintColor` for
 *   outline and link variants) with template `NSImage` tinting.
 */
internal class MacosButtonNativeImpl(
    nativeWidget: MacosViewHandle,
    classPrefix: String = "btn"
) : DesktopButtonNativeImpl<MacosViewHandle>(nativeWidget, classPrefix) {

    private val actionTarget = MacosControlActionTarget {
        if (nativeWidget.enabled && !isPointerInteractionDisabled()) {
            DesktopEventBubbler.dispatchClick(this)
        }
    }

    private var nativeButton: NSButton? = null
    private var syncedButtonRef: NSButton? = null
    private var syncedText: String? = null
    private var syncedIcon: String? = null
    private var syncedType: BootstrapType? = null
    private var syncedOutline: Boolean = false
    private var syncedSize: BootstrapSize? = null
    private var syncedEnabled: Boolean = true
    private var syncedVisible: Boolean = true
    private var syncedOpacity: Float = -1f
    private var syncedTooltip: String? = null
    private var syncedDarkTheme: Boolean = false
    private var syncedTallBezel: Boolean = false

    private var cachedIntrinsicButtonRef: NSButton? = null
    private var cachedIntrinsicText: String? = null
    private var cachedIntrinsicIcon: String? = null
    private var cachedIntrinsicType: BootstrapType? = null
    private var cachedIntrinsicOutline: Boolean = false
    private var cachedIntrinsicSizeEnum: BootstrapSize? = null
    private var cachedIntrinsicSnapshot: BootstrapStyleSnapshot? = null
    private var cachedIntrinsicTallBezel: Boolean = false
    private var cachedIntrinsicSize: Size? = null

    init {
        nativeWidget.viewMaterializer = { ensureNativeButton() }
        if (MacosAppKitDispatch.isMainThread()) {
            ensureNativeButton()
        }
    }

    private fun ensureNativeButton(): NSButton {
        nativeButton?.let { existing ->
            if (nativeWidget.nsView == null) nativeWidget.nsView = existing
            return existing
        }
        val btn = NSButton(frame = NSMakeRect(0.0, 0.0, 0.0, 0.0))
        btn.setButtonType(NSButtonTypeMomentaryPushIn)
        btn.setTitle(buttonText)
        btn.setTarget(actionTarget)
        btn.setAction(actionTarget.actionSelector)
        btn.setBezelStyle(if (isMacos26GlassButton(btn)) NSBezelStyleGlass else NSBezelStylePush)
        nativeButton = btn
        nativeWidget.nsView = btn
        syncNativeButtonState(btn)
        return btn
    }

    private fun isMacos26GlassButton(btn: NSButton): Boolean =
        macos26OsSupportedCached && supportsTintProminence(btn)

    internal fun usesGlassBezel(): Boolean {
        if (isHostedInCustomStyleEngine()) return false
        val bType = buttonType?.takeIf { it != BootstrapType.NONE }
        if (bType == BootstrapType.LINK) return false
        val btn = nativeButton
        return if (btn != null) {
            isMacos26GlassButton(btn) && btn.bezelStyle == NSBezelStyleGlass
        } else {
            MacosCardNativeImpl.isMacos26GlassSupported()
        }
    }

    private fun syncNativeButtonState(btn: NSButton, force: Boolean = false) {
        val bType = buttonType?.takeIf { it != BootstrapType.NONE }
        val tallBezel = nativeWidget.bounds.height > 34
        val darkTheme = MacosAppKitAppearance.isDarkTheme(nativeWidget)
        val effOpacity = nativeWidget.opacity.coerceIn(0f, 1f)
        val sizeEnum = styleSnapshot.size
        val tooltip = nativeWidget.tooltipText
        if (!force &&
            syncedButtonRef === btn &&
            syncedText == buttonText &&
            syncedIcon == buttonIcon &&
            syncedType == bType &&
            syncedOutline == isOutline &&
            syncedSize == sizeEnum &&
            syncedEnabled == nativeWidget.enabled &&
            syncedVisible == nativeWidget.visible &&
            syncedOpacity == effOpacity &&
            syncedTooltip == tooltip &&
            syncedDarkTheme == darkTheme &&
            syncedTallBezel == tallBezel
        ) {
            return
        }
        syncedButtonRef = btn
        syncedText = buttonText
        syncedIcon = buttonIcon
        syncedType = bType
        syncedOutline = isOutline
        syncedSize = sizeEnum
        syncedEnabled = nativeWidget.enabled
        syncedVisible = nativeWidget.visible
        syncedOpacity = effOpacity
        syncedTooltip = tooltip
        syncedDarkTheme = darkTheme
        syncedTallBezel = tallBezel

        val hasTintProminence = supportsTintProminence(btn)
        val useGlass = isMacos26GlassButton(btn)
        val isLinkMode = bType == BootstrapType.LINK
        val isOutlineMode = isOutline && !isLinkMode
        val borderlessMode = isLinkMode || (isOutlineMode && !useGlass)
        val useAlignmentRect = !borderlessMode
        nativeWidget.attributes["usesAppKitAlignmentRect"] = useAlignmentRect

        btn.setEnabled(nativeWidget.enabled)
        btn.setHidden(!nativeWidget.visible)
        btn.setAlphaValue(effOpacity.toDouble())
        btn.setToolTip(tooltip)

        val nsSizeEnum = when (sizeEnum) {
            BootstrapSize.SM -> NSControlSizeSmall
            BootstrapSize.LG -> NSControlSizeLarge
            else -> NSControlSizeRegular
        }
        btn.setControlSize(nsSizeEnum)
        btn.setFont(NSFont.systemFontOfSize(NSFont.systemFontSizeForControlSize(nsSizeEnum)))

        if (bType == null && !isOutline) {
            btn.setBordered(true)
            btn.setShowsBorderOnlyWhileMouseInside(false)
            btn.setBezelStyle(
                if (useGlass) NSBezelStyleGlass
                else if (tallBezel) NSBezelStyleFlexiblePush
                else NSBezelStylePush
            )
            btn.setBezelColor(null)
            btn.setContentTintColor(null)
            btn.setHasDestructiveAction(false)
            btn.setAppearance(null)
            if (hasTintProminence) {
                btn.setValue(NSNumber.numberWithInteger(0L), forKey = "tintProminence")
            }
        } else if (!isLinkMode && !isOutline && bType != null) {
            val accent = BootstrapColorPalette.resolveColor(bType, darkTheme)
            val fg = if (darkTheme && useGlass) {
                val effectiveGlassBg = mixRgba(accent, RgbaColor(20, 22, 28), weightB = 0.35f)
                ThemeConfig.wcagContrastForeground(effectiveGlassBg, darkBackdrop = darkTheme)
            } else {
                BootstrapColorPalette.resolveForegroundOn(bType, darkTheme)
            }
            btn.setBordered(true)
            btn.setShowsBorderOnlyWhileMouseInside(false)
            btn.setBezelStyle(
                if (useGlass) NSBezelStyleGlass
                else if (tallBezel) NSBezelStyleFlexiblePush
                else NSBezelStylePush
            )
            btn.setBezelColor(MacosAppKitAppearance.toNsColor(accent))
            btn.setContentTintColor(MacosAppKitAppearance.toNsColor(fg))
            btn.setHasDestructiveAction(bType == BootstrapType.DANGER)
            btn.setAppearance(
                if (useGlass && ThemeConfig.srgbRelativeLuminance(fg) < 0.25) {
                    NSAppearance.appearanceNamed(NSAppearanceNameAqua)
                } else {
                    null
                }
            )
            if (hasTintProminence) {
                btn.setValue(NSNumber.numberWithInteger(2L), forKey = "tintProminence")
            }
        } else if (isOutlineMode) {
            val tintType = bType ?: BootstrapType.SECONDARY
            val tint = BootstrapColorPalette.resolveOutlineForeground(tintType, darkTheme)
            btn.setAppearance(null)
            if (useGlass) {
                btn.setBordered(true)
                btn.setShowsBorderOnlyWhileMouseInside(false)
                btn.setBezelStyle(NSBezelStyleGlass)
                btn.setBezelColor(null)
                btn.setContentTintColor(MacosAppKitAppearance.toNsColor(tint))
                btn.setHasDestructiveAction(bType == BootstrapType.DANGER)
                if (hasTintProminence) {
                    val prominence = if (tintType == BootstrapType.SECONDARY) 0L else 3L
                    btn.setValue(NSNumber.numberWithInteger(prominence), forKey = "tintProminence")
                }
            } else {
                btn.setBordered(false)
                btn.setShowsBorderOnlyWhileMouseInside(true)
                btn.setBezelStyle(if (tallBezel) NSBezelStyleFlexiblePush else NSBezelStylePush)
                btn.setBezelColor(null)
                btn.setContentTintColor(MacosAppKitAppearance.toNsColor(tint))
                btn.setHasDestructiveAction(bType == BootstrapType.DANGER)
                if (hasTintProminence) {
                    btn.setValue(NSNumber.numberWithInteger(0L), forKey = "tintProminence")
                }
            }
        } else {
            val tint = BootstrapColorPalette.resolveColor(BootstrapType.PRIMARY, darkTheme)
            btn.setBordered(false)
            btn.setShowsBorderOnlyWhileMouseInside(false)
            btn.setBezelStyle(if (tallBezel) NSBezelStyleFlexiblePush else NSBezelStylePush)
            btn.setBezelColor(null)
            btn.setContentTintColor(MacosAppKitAppearance.toNsColor(tint))
            btn.setHasDestructiveAction(false)
            btn.setAppearance(null)
            if (hasTintProminence) {
                btn.setValue(NSNumber.numberWithInteger(0L), forKey = "tintProminence")
            }
        }

        val resId = getIconResource()
        val icon = buttonIcon?.takeIf { it.isNotBlank() }
        val img = when {
            resId != null -> MacosAppKitAppearance.resolveNsImage(resId, desiredPx = 16, templateIfMonochrome = true)
            icon != null -> MacosAppKitAppearance.resolveNsImage(icon, desiredPx = 16, templateIfMonochrome = true)
            else -> null
        }
        val resolvedDisplayTitle: String
        if (img != null) {
            resolvedDisplayTitle = buttonText
            btn.setTitle(buttonText)
            btn.setImage(img)
            btn.setImagePosition(if (buttonText.isNotEmpty()) NSImageLeading else NSImageOnly)
        } else {
            resolvedDisplayTitle = when {
                resId == null && icon != null && !icon.startsWith("res://") && !icon.startsWith("drawable://") &&
                    !icon.startsWith("http") && !icon.startsWith("file://") && !icon.contains('/') && !icon.contains(':') ->
                    if (buttonText.isNotEmpty()) "$icon $buttonText" else icon
                else -> buttonText
            }
            btn.setTitle(resolvedDisplayTitle)
            btn.setImage(null)
            btn.setImagePosition(NSNoImage)
        }
        val isFilledSemantic = !isLinkMode && !isOutline && bType != null
        if (resolvedDisplayTitle.isNotEmpty() && (isFilledSemantic || (isOutlineMode && useGlass))) {
            val textColor = if (isFilledSemantic) {
                val accent = BootstrapColorPalette.resolveColor(bType!!, darkTheme)
                if (darkTheme && useGlass) {
                    val effectiveGlassBg = mixRgba(accent, RgbaColor(20, 22, 28), weightB = 0.35f)
                    ThemeConfig.wcagContrastForeground(effectiveGlassBg, darkBackdrop = darkTheme)
                } else {
                    BootstrapColorPalette.resolveForegroundOn(bType, darkTheme)
                }
            } else {
                val tintType = bType ?: BootstrapType.SECONDARY
                BootstrapColorPalette.resolveOutlineForeground(tintType, darkTheme)
            }
            val font = btn.font ?: NSFont.systemFontOfSize(NSFont.systemFontSizeForControlSize(nsSizeEnum))
            btn.setAttributedTitle(
                MacosAppKitAppearance.buildAttributedString(
                    text = resolvedDisplayTitle,
                    style = null,
                    textColor = textColor,
                    defaultFont = font,
                    alignment = NSTextAlignmentCenter,
                    lineBreakMode = NSLineBreakByTruncatingTail
                )
            )
        }
        btn.setLineBreakMode(NSLineBreakByTruncatingTail)
    }

    private fun syncActiveViewState() {
        cachedIntrinsicSize = null
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { syncActiveViewState() }
            return
        }
        syncNativeButtonState(ensureNativeButton())
    }

    override fun onButtonModeChanged() {
        syncActiveViewState()
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val btn = nativeButton
        if (btn != null && MacosAppKitDispatch.isMainThread()) {
            val tallBezel = nativeWidget.bounds.height > 34
            val bType = buttonType?.takeIf { it != BootstrapType.NONE }
            val cached = cachedIntrinsicSize
            if (cached != null &&
                cachedIntrinsicButtonRef === btn &&
                cachedIntrinsicText == buttonText &&
                cachedIntrinsicIcon == buttonIcon &&
                cachedIntrinsicType == bType &&
                cachedIntrinsicOutline == isOutline &&
                cachedIntrinsicSizeEnum == styleSnapshot.size &&
                cachedIntrinsicSnapshot == styleSnapshot &&
                cachedIntrinsicTallBezel == tallBezel
            ) {
                return cached
            }
            syncNativeButtonState(btn)
            val fit = btn.fittingSize()
            val measured = if (btn.isBordered()) {
                val aligned = btn.alignmentRectForFrame(fit.useContents { NSMakeRect(0.0, 0.0, width, height) })
                aligned.useContents {
                    Size(ceil(size.width).toInt().coerceAtLeast(36), ceil(size.height).toInt().coerceAtLeast(24))
                }
            } else {
                fit.useContents {
                    Size((ceil(width).toInt() + 8).coerceAtLeast(28), (ceil(height).toInt() + 4).coerceAtLeast(24))
                }
            }
            cachedIntrinsicButtonRef = btn
            cachedIntrinsicText = buttonText
            cachedIntrinsicIcon = buttonIcon
            cachedIntrinsicType = bType
            cachedIntrinsicOutline = isOutline
            cachedIntrinsicSizeEnum = styleSnapshot.size
            cachedIntrinsicSnapshot = styleSnapshot
            cachedIntrinsicTallBezel = tallBezel
            cachedIntrinsicSize = measured
            return measured
        }
        val baseW = (buttonText.length * 8 + (if (!buttonIcon.isNullOrBlank()) 20 else 0) + 24).coerceAtLeast(48)
        val baseH = when (styleSnapshot.size) {
            BootstrapSize.SM -> 28
            BootstrapSize.LG -> 42
            else -> 34
        }
        return Size(baseW, baseH)
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        if (!MacosAppKitDispatch.isMainThread()) {
            MacosAppKitDispatch.onMainOrDefer { onNativeBoundsChanged(nativeWidget.bounds) }
            return
        }
        val btn = ensureNativeButton()
        val tallBezel = rect.height > 34
        if (tallBezel != syncedTallBezel) {
            syncedTallBezel = tallBezel
            val bType = buttonType?.takeIf { it != BootstrapType.NONE }
            if (!isMacos26GlassButton(btn) || bType == BootstrapType.LINK) {
                btn.setBezelStyle(if (tallBezel) NSBezelStyleFlexiblePush else NSBezelStylePush)
            }
        }
        MacosAppKitDispatch.applyFrameAndTransform(
            view = btn,
            bounds = rect,
            transform = nativeWidget.cssTransform,
            useAlignmentRectExpansion = btn.isBordered(),
            knownHandle = nativeWidget
        )
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        nativeButton?.setHidden(!visible)
    }

    override fun onNativeEnabledChanged(enabled: Boolean) {
        syncActiveViewState()
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        nativeButton?.setAlphaValue(opacity.coerceIn(0f, 1f).toDouble())
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        nativeButton?.setToolTip(tooltip)
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        nativeButton?.let { v ->
            v.window?.invalidateCursorRectsForView(v)
        }
    }

    override fun onNativeTransformChanged(transform: CssTransform?) {
        nativeWidget.cssTransform = transform
        val btn = nativeButton ?: return
        MacosAppKitDispatch.applyFrameAndTransform(
            view = btn,
            bounds = nativeWidget.bounds,
            transform = transform,
            useAlignmentRectExpansion = btn.isBordered(),
            knownHandle = nativeWidget
        )
    }

    override fun onNativeStyleSynced() {
        syncActiveViewState()
    }

    override fun setText(text: String) {
        super.setText(text)
        syncActiveViewState()
    }

    override fun setIcon(icon: String?) {
        super.setIcon(icon)
        syncActiveViewState()
    }

    override fun setIconResource(resId: ResourceID?) {
        super.setIconResource(resId)
        syncActiveViewState()
    }

    override fun applyComponentBootstrap(bootstrap: ComponentBootstrap) {
        super.applyComponentBootstrap(bootstrap)
        syncActiveViewState()
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super.applyComponentStyle(style)
        syncActiveViewState()
    }

    override fun applyComputedStyle(style: ComputedStyle) {
        super.applyComputedStyle(style)
        syncActiveViewState()
    }

    override fun onThemeChanged() {
        super.onThemeChanged()
        syncActiveViewState()
    }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        MacosFocusSupport.syncViewFirstResponder(
            targetView = nativeButton,
            focused = isFocusedState(),
            effectivelyFocusable = nativeWidget.isEffectivelyFocusable(),
            enabled = nativeWidget.enabled
        )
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
        val btn = nativeButton
        nativeButton = null
        MacosAppKitDispatch.detachViewOnMain(btn)
        super.dispose()
    }

    private companion object {
        val SEL_SET_TINT_PROMINENCE = NSSelectorFromString("setTintProminence:")
        var tintProminenceSupportedCached: Boolean? = null

        fun supportsTintProminence(btn: NSButton): Boolean =
            tintProminenceSupportedCached ?: btn.respondsToSelector(SEL_SET_TINT_PROMINENCE).also {
                tintProminenceSupportedCached = it
            }

        fun mixRgba(a: RgbaColor, b: RgbaColor, weightB: Float): RgbaColor {
            val wb = weightB.coerceIn(0f, 1f)
            val wa = 1f - wb
            return RgbaColor(
                r = (a.r * wa + b.r * wb).toInt().coerceIn(0, 255),
                g = (a.g * wa + b.g * wb).toInt().coerceIn(0, 255),
                b = (a.b * wa + b.b * wb).toInt().coerceIn(0, 255),
                a = a.a * wa + b.a * wb
            )
        }

        val macos26OsSupportedCached: Boolean by lazy {
            NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
                cValue<NSOperatingSystemVersion> {
                    majorVersion = 26
                    minorVersion = 0
                    patchVersion = 0
                }
            )
        }
    }
}
