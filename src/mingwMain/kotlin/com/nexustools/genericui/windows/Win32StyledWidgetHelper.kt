@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.widget.DesktopButtonNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopContainerNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopImageNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopTextNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssResolveContext
import com.nexustools.genericui.style.css.FastBackdropBlurKernel
import com.nexustools.genericui.style.css.GradientStopNormalizer
import com.nexustools.genericui.style.css.NormalizedLinearGradient
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.theme.ThemeConfig
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.cValue
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.windows.AC_SRC_ALPHA
import platform.windows.AC_SRC_OVER
import platform.windows.AlphaBlend
import platform.windows.BITMAPINFO
import platform.windows.BITMAPINFOHEADER
import platform.windows.BI_RGB
import platform.windows.BLENDFUNCTION
import platform.windows.BitBlt
import platform.windows.COLORONCOLOR
import platform.windows.CreateCompatibleDC
import platform.windows.CreateDIBSection
import platform.windows.CreatePen
import platform.windows.CreateSolidBrush
import platform.windows.DIB_RGB_COLORS
import platform.windows.DT_CENTER
import platform.windows.DT_END_ELLIPSIS
import platform.windows.DT_LEFT
import platform.windows.DT_NOPREFIX
import platform.windows.DT_RIGHT
import platform.windows.DT_SINGLELINE
import platform.windows.DT_VCENTER
import platform.windows.DeleteDC
import platform.windows.DeleteObject
import platform.windows.DrawTextW
import platform.windows.FillRect
import platform.windows.GW_HWNDNEXT
import platform.windows.GdiFlush
import platform.windows.GetClientRect
import platform.windows.GetParent
import platform.windows.GetStockObject
import platform.windows.GetWindow
import platform.windows.GetWindowRect
import platform.windows.HBITMAP
import platform.windows.HBRUSH
import platform.windows.HBRUSH__
import platform.windows.HDC
import platform.windows.HFONT
import platform.windows.HGDIOBJ
import platform.windows.HPEN
import platform.windows.HWND
import platform.windows.IntersectClipRect
import platform.windows.IsWindowVisible
import platform.windows.MapWindowPoints
import platform.windows.NULL_BRUSH
import platform.windows.POINT
import platform.windows.PS_INSIDEFRAME
import platform.windows.PS_SOLID
import platform.windows.PrintWindow
import platform.windows.RECT
import platform.windows.RestoreDC
import platform.windows.RoundRect
import platform.windows.SRCCOPY
import platform.windows.SaveDC
import platform.windows.SelectObject
import platform.windows.SetBkMode
import platform.windows.SetStretchBltMode
import platform.windows.SetTextColor
import platform.windows.StretchBlt
import platform.windows.TRANSPARENT
import platform.posix.memcpy
import platform.posix.memset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Shared 32-bpp DIB surface painter for custom retained child `HWND`s
 * (`GenericUIStyledContainerW`, `GenericUIStyledComponentW`, `GenericUIStyledButtonW`,
 * `GenericUISemanticSurfaceW`, `GenericUIBadgeW`, and custom controls) as well as genuine
 * `"Button"` (`WC_BUTTON`) semantic Bootstrap controls via `NM_CUSTOMDRAW`.
 *
 * Supports rounded SDF clipping, borders, box shadows, focus rings, CSS multi-stop linear/radial
 * gradients, all 10 CSS `backdrop-filter` and `filter` operations via
 * [Win32Direct2dBackdropBlurEngine] / [FastBackdropBlurKernel], and ClearType alpha-preserved text.
 */
object Win32StyledWidgetHelper {

    private const val PW_RENDERFULLCONTENT_FLAG: UInt = 2u

    private var reusableSurfaceDc: HDC? = null
    private var reusableSurfaceBmp: HBITMAP? = null
    private var reusableSurfaceOldBmp: HGDIOBJ? = null
    private var reusableSurfacePixels: CPointer<UIntVar>? = null
    private var reusableSurfaceW: Int = 0
    private var reusableSurfaceH: Int = 0

    private var scratchSiblingDc: HDC? = null
    private var scratchSiblingBmp: HBITMAP? = null
    private var scratchSiblingOldBmp: HGDIOBJ? = null
    private var scratchSiblingPixels: CPointer<UIntVar>? = null
    private var scratchSiblingW: Int = 0
    private var scratchSiblingH: Int = 0

    private var backdropCaptureDepth: Int = 0

    private class CachedEffectiveSpec(
        val selfAttrVer: Long,
        val stateBits: Int,
        val spec: StyledVisualSpec
    )

    private class VertGradDibSlot {
        var gradient: LinearGradient? = null
        var width: Int = -1
        var height: Int = -1
        var allOpaque: Boolean = false
        var dc: HDC? = null
        var bmp: HBITMAP? = null
        var oldBmp: HGDIOBJ? = null
        var pixels: CPointer<UIntVar>? = null
        var dibW: Int = 0
        var dibH: Int = 0
    }

    private val vertGradDibSlot0 = VertGradDibSlot()
    private val vertGradDibSlot1 = VertGradDibSlot()
    private var vertGradDibNextSlot: Int = 0

    private const val MAX_CACHED_BRUSHES = 256
    private const val MAX_CACHED_PENS = 256
    private val cachedSolidBrushes = Win32LruGdiCache<UInt, HBRUSH>(MAX_CACHED_BRUSHES) { DeleteObject(it) }
    private val cachedSolidPens = Win32LruGdiCache<Long, HPEN>(MAX_CACHED_PENS) { DeleteObject(it) }
    private val cachedAncestorBgByHwnd = HashMap<Long, RgbaColor>()
    private val cachedBackdropPlanByHwnd = HashMap<Long, Win32AncestorBackdropPlan>()
    private val cachedBackdropChainByHwnd = HashMap<Long, AncestorChainResult>()
    private val cachedAncestorSpecByHwnd = HashMap<Long, StyledVisualSpec>()
    private val cachedStageTextAncestorBgsByHwnd = HashMap<Long, List<RgbaColor>>()
    private val NO_ANCESTOR_SPEC = StyledVisualSpec()
    private val ZERO_CORNER_RADII = ResolvedCornerRadii(0f, 0f, 0f, 0f)
    private val scratchGradientLut = IntArray(256)
    private var cachedVertGrad0: LinearGradient? = null
    private var cachedVertGradW0: Int = -1
    private var cachedVertGradH0: Int = -1
    private var cachedVertGradNorm0: NormalizedLinearGradient? = null
    private val cachedVertGradLut0: IntArray = IntArray(256)
    private var cachedVertGradAllOpaque0: Boolean = false
    private var cachedVertGrad1: LinearGradient? = null
    private var cachedVertGradW1: Int = -1
    private var cachedVertGradH1: Int = -1
    private var cachedVertGradNorm1: NormalizedLinearGradient? = null
    private val cachedVertGradLut1: IntArray = IntArray(256)
    private var cachedVertGradAllOpaque1: Boolean = false
    private var cachedVertGradNextSlot: Int = 0
    private var scratchFillRc: RECT? = null
    private var scratchDimsRc: RECT? = null
    private val cachedInTransparentDwmByHwnd = HashMap<Long, Boolean>()
    private var cachedAncestorBgMutationVer: Long = -1L
    private var cachedAncestorBgEpoch: Long = -1L
    private var cachedAncestorBgIsDark: Boolean = false
    private val cachedEffectiveSpecsByHwnd = HashMap<Long, CachedEffectiveSpec>()
    private var cachedSpecMutationVer: Long = -1L
    private var cachedSpecIsDark: Boolean = false

    internal var ancestorBgCacheEpoch: Long = 0L

    private fun ensureAncestorCacheValid(isDark: Boolean) {
        val epoch = ancestorBgCacheEpoch
        val mutVer = DesktopNativeWidget.globalNonOverlayMutationVersion
        if (cachedAncestorBgEpoch != epoch ||
            cachedAncestorBgMutationVer != mutVer ||
            cachedAncestorBgIsDark != isDark
        ) {
            cachedAncestorBgByHwnd.clear()
            cachedBackdropPlanByHwnd.clear()
            cachedBackdropChainByHwnd.clear()
            cachedAncestorSpecByHwnd.clear()
            cachedStageTextAncestorBgsByHwnd.clear()
            cachedInTransparentDwmByHwnd.clear()
            cachedAncestorBgEpoch = epoch
            cachedAncestorBgMutationVer = mutVer
            cachedAncestorBgIsDark = isDark
        }
    }

    internal fun invalidateSingleHwndBackdropCache(hwnd: HWND?) {
        val key = hwnd?.toLong() ?: return
        cachedAncestorBgByHwnd.remove(key)
        cachedBackdropPlanByHwnd.remove(key)
        cachedBackdropChainByHwnd.remove(key)
        cachedAncestorSpecByHwnd.remove(key)
        cachedStageTextAncestorBgsByHwnd.remove(key)
        cachedInTransparentDwmByHwnd.remove(key)
    }

    internal fun invalidateSubtreeBackdropCache(handle: Win32HwndHandle?) {
        if (handle == null) return
        val hwnd = handle.hwnd
        if (hwnd != null) {
            val key = hwnd.toLong()
            cachedAncestorBgByHwnd.remove(key)
            cachedBackdropPlanByHwnd.remove(key)
            cachedBackdropChainByHwnd.remove(key)
            cachedAncestorSpecByHwnd.remove(key)
            cachedStageTextAncestorBgsByHwnd.remove(key)
            cachedInTransparentDwmByHwnd.remove(key)
            cachedEffectiveSpecsByHwnd.remove(key)
        }
        for (child in handle.children) {
            if (child is Win32HwndHandle) {
                invalidateSubtreeBackdropCache(child)
            }
        }
    }

    internal fun invalidateSubtreeAndDirectSiblingsBackdropCache(
        handle: Win32HwndHandle?,
        parentHwnd: HWND?
    ) {
        invalidateSubtreeBackdropCache(handle)
        if (parentHwnd == null) return
        val parentEntry = Win32ControlMessageRouter.resolveEntry(parentHwnd) ?: return
        for (sib in parentEntry.children) {
            val sibHandle = sib as? Win32HwndHandle ?: continue
            if (sibHandle === handle) continue
            invalidateSingleHwndBackdropCache(sibHandle.hwnd)
        }
    }

    internal fun invalidateAncestorBackgroundCache(hwnd: HWND? = null) {
        if (hwnd == null) {
            ancestorBgCacheEpoch++
            cachedAncestorBgByHwnd.clear()
            cachedBackdropPlanByHwnd.clear()
            cachedBackdropChainByHwnd.clear()
            cachedAncestorSpecByHwnd.clear()
            cachedStageTextAncestorBgsByHwnd.clear()
            cachedInTransparentDwmByHwnd.clear()
            cachedAncestorBgEpoch = -1L
            cachedAncestorBgMutationVer = -1L
            cachedEffectiveSpecsByHwnd.clear()
            cachedSpecMutationVer = -1L
            return
        }
        val key = hwnd.toLong()
        val entry = Win32ControlMessageRouter.resolveEntry(hwnd)
        if (entry == null || entry.children.isNotEmpty()) {
            ancestorBgCacheEpoch++
            cachedAncestorBgByHwnd.clear()
            cachedBackdropPlanByHwnd.clear()
            cachedBackdropChainByHwnd.clear()
            cachedAncestorSpecByHwnd.clear()
            cachedStageTextAncestorBgsByHwnd.clear()
            cachedInTransparentDwmByHwnd.clear()
            cachedAncestorBgEpoch = -1L
            cachedAncestorBgMutationVer = -1L
        } else {
            cachedAncestorBgByHwnd.remove(key)
            cachedBackdropPlanByHwnd.remove(key)
            cachedBackdropChainByHwnd.remove(key)
            cachedAncestorSpecByHwnd.remove(key)
            cachedStageTextAncestorBgsByHwnd.remove(key)
            cachedInTransparentDwmByHwnd.remove(key)
        }
        cachedEffectiveSpecsByHwnd.remove(key)
    }

    private var scratchSurfacePixels = IntArray(0)
    private var scratchCapturePixels = IntArray(0)
    private var scratchStagePixels = IntArray(0)
    private var scratchTextBeforeWords = IntArray(0)
    private var scratchTextAfterWords = IntArray(0)
    private var scratchFilterPixels = IntArray(0)
    private var scratchSibCopyRow = IntArray(0)

    private fun obtainScratchSibCopyRow(needed: Int): IntArray {
        if (scratchSibCopyRow.size < needed) {
            scratchSibCopyRow = IntArray(needed)
        }
        return scratchSibCopyRow
    }

    private fun obtainScratchSurfacePixels(needed: Int): IntArray {
        if (scratchSurfacePixels.size < needed) {
            scratchSurfacePixels = IntArray(needed)
        }
        return scratchSurfacePixels
    }

    private fun obtainScratchCapturePixels(needed: Int): IntArray {
        if (scratchCapturePixels.size < needed) {
            scratchCapturePixels = IntArray(needed)
        }
        return scratchCapturePixels
    }

    private fun obtainScratchStagePixels(needed: Int): IntArray {
        if (scratchStagePixels.size < needed) {
            scratchStagePixels = IntArray(needed)
        }
        return scratchStagePixels
    }

    private fun obtainScratchTextBeforeWords(needed: Int): IntArray {
        if (scratchTextBeforeWords.size < needed) {
            scratchTextBeforeWords = IntArray(needed)
        }
        return scratchTextBeforeWords
    }

    private fun obtainScratchTextAfterWords(needed: Int): IntArray {
        if (scratchTextAfterWords.size < needed) {
            scratchTextAfterWords = IntArray(needed)
        }
        return scratchTextAfterWords
    }

    private fun obtainScratchFilterPixels(needed: Int): IntArray {
        if (scratchFilterPixels.size < needed) {
            scratchFilterPixels = IntArray(needed)
        }
        return scratchFilterPixels
    }

    private fun obtainSolidBrush(color: RgbaColor): HBRUSH? {
        val colorRef = Win32DwmUxThemeBridge.colorRefRgb(color.r, color.g, color.b)
        return obtainSolidBrushRef(colorRef)
    }

    private fun obtainSolidBrushRef(colorRef: UInt): HBRUSH? {
        cachedSolidBrushes.get(colorRef)?.let { return it }
        return CreateSolidBrush(colorRef)?.also {
            cachedSolidBrushes.put(colorRef, it)
        }
    }

    private fun obtainSolidPen(widthPx: Int, color: RgbaColor, insideFrame: Boolean = false): HPEN? {
        val colorRef = Win32DwmUxThemeBridge.colorRefRgb(color.r, color.g, color.b)
        val style = if (insideFrame) PS_INSIDEFRAME else PS_SOLID
        val key = ((style.toLong() and 0xFFL) shl 48) or
            ((widthPx.toLong() and 0xFFFFL) shl 32) or
            colorRef.toLong()
        cachedSolidPens.get(key)?.let { return it }
        return CreatePen(style, widthPx, colorRef)?.also {
            cachedSolidPens.put(key, it)
        }
    }

    /**
     * Paints a custom retained child [Win32HwndHandle] into its `WM_PAINT` [hdc].
     */
    fun paintCustomEntry(
        entry: Win32HwndHandle?,
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int,
        dirtyLeft: Int = 0,
        dirtyTop: Int = 0,
        dirtyRight: Int = width,
        dirtyBottom: Int = height,
        isDarkOverride: Boolean? = null,
        preResolvedSpec: StyledVisualSpec? = null
    ) {
        if (width <= 0 || height <= 0) return
        val isDark = isDarkOverride ?: Win32NativeWindowHost.isEffectivelyDarkTheme()

        if (entry == null || entry.ownerImpl == null) {
            fillSolidParentBackdrop(
                hwnd = hwnd,
                hdc = hdc,
                width = width,
                height = height,
                isDark = isDark,
                dirtyLeft = dirtyLeft,
                dirtyTop = dirtyTop,
                dirtyRight = dirtyRight,
                dirtyBottom = dirtyBottom
            )
            return
        }
        val owner = entry.ownerImpl!!

        val resolvedClass = entry.actualWin32ClassName
        val spec = preResolvedSpec ?: resolveEffectiveVisualSpec(entry, owner, resolvedClass, isDark)
        val resolvedSpec = applyAttributeBackdropOverrides(entry, spec)
        val hasContentSpec = resolvedSpec.hasCustomBackground || resolvedSpec.hasBorder || resolvedSpec.hasBackdropFilter ||
            resolvedSpec.hasFocusRing || (resolvedSpec.boxShadowColor != null) || (resolvedSpec.filter?.hasActiveEffects == true)

        val textLabel: String? = when (owner) {
            is DesktopButtonNativeImpl<*> -> buildButtonLabel(owner)
            is DesktopTextNativeImpl<*> -> if (resolvedClass == "GenericUIBadgeW") owner.getText() else null
            else -> null
        }

        if (!hasContentSpec && textLabel.isNullOrBlank()) {
            fillSolidParentBackdrop(
                hwnd = hwnd,
                hdc = hdc,
                width = width,
                height = height,
                isDark = isDark,
                dirtyLeft = dirtyLeft,
                dirtyTop = dirtyTop,
                dirtyRight = dirtyRight,
                dirtyBottom = dirtyBottom
            )
            return
        }

        val iconBuffer: ImageBuffer? = if (owner is DesktopButtonNativeImpl<*>) {
            resolveChildIconBuffer(entry)
        } else {
            null
        }

        renderStyledSpecToHdc(
            hwnd = hwnd,
            hdc = hdc,
            width = width,
            height = height,
            spec = resolvedSpec,
            isDark = isDark,
            focused = owner.isFocusedState(),
            fontHandle = entry.fontHandle,
            text = textLabel,
            textColorOverride = if (!textLabel.isNullOrBlank()) {
                resolveTextColorForSpec(entry, owner, resolvedSpec, resolvedClass, isDark)
            } else {
                null
            },
            iconBuffer = iconBuffer,
            cornerRadii = resolveCornerRadii(entry, owner, resolvedSpec, width, height),
            dirtyLeft = dirtyLeft,
            dirtyTop = dirtyTop,
            dirtyRight = dirtyRight,
            dirtyBottom = dirtyBottom
        )
    }

    private fun resolveChildIconBuffer(entry: Win32HwndHandle): ImageBuffer? {
        (entry.attributes["iconBuffer"] as? ImageBuffer)?.let { return it }
        for (child in entry.children) {
            val raw = child.attributes["activeRawBuffer"] as? ImageBuffer
            if (raw != null) return raw
            val imgImpl = ((child as? Win32HwndHandle)?.ownerImpl as? DesktopImageNativeImpl<*>)
                ?: (child.attributes["nativeImpl"] as? DesktopImageNativeImpl<*>)
            val loaded = imgImpl?.loadedImageBuffer
            if (loaded != null) return loaded
        }
        return null
    }

    /**
     * Paints a semantic Bootstrap `Button` into its `NM_CUSTOMDRAW` [hdc] when UxTheme cannot
     * natively tint the standard push-button bezel.
     */
    fun paintCustomBootstrapButtonToHdc(
        entry: Win32HwndHandle,
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int,
        owner: DesktopButtonNativeImpl<*>
    ) {
        if (width <= 0 || height <= 0) return
        val isDark = Win32NativeWindowHost.isEffectivelyDarkTheme()
        val spec = resolveEffectiveVisualSpec(entry, owner, "Button", isDark)
        val iconBuffer = resolveChildIconBuffer(entry)
        renderStyledSpecToHdc(
            hwnd = hwnd,
            hdc = hdc,
            width = width,
            height = height,
            spec = spec,
            isDark = isDark,
            focused = owner.isFocusedState(),
            fontHandle = entry.fontHandle,
            text = buildButtonLabel(owner),
            textColorOverride = spec.textColor ?: BootstrapColorPalette.resolveForegroundOn(owner.getStyleSnapshot().type ?: BootstrapType.NONE, isDark),
            iconBuffer = iconBuffer
        )
    }

    /**
     * Resolves the effective [StyledVisualSpec] for custom surface, button, semantic container,
     * and badge child `HWND`s, cached per `HWND` against `(selfAttrMutationVersion, stateBits)`
     * and non-overlay mutation/theme versions.
     */
    fun resolveEffectiveVisualSpec(
        entry: Win32HwndHandle,
        owner: DesktopBaseNativeImpl<*>,
        win32Class: String,
        isDark: Boolean
    ): StyledVisualSpec {
        val ver = DesktopNativeWidget.globalNonOverlayMutationVersion
        if (cachedSpecMutationVer != ver || cachedSpecIsDark != isDark) {
            cachedEffectiveSpecsByHwnd.clear()
            cachedSpecMutationVer = ver
            cachedSpecIsDark = isDark
        }
        val stateBits = (if (owner.isHoveredState()) 1 else 0) or
            (if (owner.isActivePressedState()) 2 else 0) or
            (if (owner.isFocusedState()) 4 else 0) or
            (if (owner.isEnabled()) 8 else 0)
        val hwndKey = entry.hwnd?.toLong()
        if (hwndKey != null) {
            val cached = cachedEffectiveSpecsByHwnd[hwndKey]
            if (cached != null &&
                cached.selfAttrVer == entry.selfVisualAttrVersion &&
                cached.stateBits == stateBits
            ) {
                return cached.spec
            }
        }
        val spec = computeEffectiveVisualSpec(entry, owner, win32Class, isDark)
        if (hwndKey != null) {
            cachedEffectiveSpecsByHwnd[hwndKey] = CachedEffectiveSpec(
                selfAttrVer = entry.selfVisualAttrVersion,
                stateBits = stateBits,
                spec = spec
            )
        }
        return spec
    }

    private fun computeEffectiveVisualSpec(
        entry: Win32HwndHandle,
        owner: DesktopBaseNativeImpl<*>,
        win32Class: String,
        isDark: Boolean
    ): StyledVisualSpec {
        when (win32Class) {
            "Button" -> {
                if (owner is DesktopButtonNativeImpl<*>) {
                    return resolveBootstrapButtonVisualSpec(owner, isDark)
                }
            }
            "GenericUIBadgeW" -> {
                if (owner is DesktopTextNativeImpl<*>) {
                    return resolveBadgeVisualSpec(owner, isDark)
                }
            }
            "GenericUISemanticSurfaceW" -> {
                if (owner is DesktopContainerNativeImpl<*>) {
                    val semantic = owner.resolveSemanticSurfaceSpec(isDark)?.toStyledVisualSpec()
                    val styled = if (owner.acceptsAestheticSkinStyles()) {
                        entry.attributes["styledVisuals"] as? StyledVisualSpec
                            ?: resolveStyledSpecFromOwner(owner)
                    } else {
                        null
                    }
                    if (semantic != null) {
                        return if (styled != null) semantic.mergeWith(styled) else semantic
                    }
                }
            }
        }
        val precomputed = entry.attributes["styledVisuals"] as? StyledVisualSpec
        return precomputed ?: resolveStyledSpecFromOwner(owner)
    }

    /**
     * Builds a Bootstrap pill/button [StyledVisualSpec] for genuine `"Button"` (`WC_BUTTON`) `NM_CUSTOMDRAW` painting.
     */
    fun resolveBootstrapButtonVisualSpec(
        buttonImpl: DesktopButtonNativeImpl<*>,
        isDark: Boolean
    ): StyledVisualSpec {
        val type = buttonImpl.getStyleSnapshot().type ?: BootstrapType.NONE
        val outline = buttonImpl.getStyleSnapshot().outline
        val enabled = buttonImpl.isEnabled()
        val hovered = buttonImpl.isHoveredState()
        val pressed = buttonImpl.isActivePressedState()
        val focused = buttonImpl.isFocusedState()
        val themeConfig = BootstrapColorPalette.activeThemeConfig

        val baseAccent = BootstrapColorPalette.resolveTintOrNull(type, isDark, themeConfig)
            ?: if (isDark) RgbaColor(58, 62, 70) else RgbaColor(233, 236, 239)

        val bgColor: RgbaColor
        val borderColor: RgbaColor?
        val fgColor: RgbaColor
        if (type == BootstrapType.LINK) {
            bgColor = if (pressed) {
                baseAccent.copy(a = (255 * 0.14f).roundToInt())
            } else if (hovered) {
                baseAccent.copy(a = (255 * 0.08f).roundToInt())
            } else {
                RgbaColor.TRANSPARENT
            }
            borderColor = null
            fgColor = baseAccent
        } else if (outline) {
            bgColor = when {
                !enabled -> RgbaColor.TRANSPARENT
                pressed -> baseAccent
                hovered -> baseAccent.copy(a = 230)
                else -> RgbaColor.TRANSPARENT
            }
            borderColor = baseAccent
            fgColor = if (hovered || pressed) {
                BootstrapColorPalette.resolveForegroundOn(type, isDark, themeConfig)
            } else {
                baseAccent
            }
        } else {
            bgColor = when {
                !enabled -> baseAccent.copy(a = 155)
                pressed -> darkenOrLighten(baseAccent, delta = -26)
                hovered -> darkenOrLighten(baseAccent, delta = -14)
                else -> baseAccent
            }
            borderColor = darkenOrLighten(bgColor, delta = -18).copy(a = bgColor.a)
            fgColor = if (type == BootstrapType.NONE) {
                if (isDark) RgbaColor(240, 240, 245) else RgbaColor(33, 37, 41)
            } else {
                BootstrapColorPalette.resolveForegroundOn(type, isDark, themeConfig)
            }
        }

        val baseSpec = StyledVisualSpec(
            backgroundColor = bgColor,
            textColor = fgColor,
            borderColor = borderColor,
            borderWidthPx = if (borderColor != null) 1f else 0f,
            borderStyle = if (borderColor != null) CssBorderStyle.SOLID else CssBorderStyle.NONE,
            borderRadiusPx = 6f,
            focusRingColor = if (focused) baseAccent.copy(a = 128) else null,
            focusRingWidthPx = if (focused) 2f else null
        )
        return if (buttonImpl.acceptsAestheticSkinStyles()) {
            val styledOverride = StyledVisualSpec.fromComponentAndComputed(
                componentStyle = buttonImpl.getComponentStyle(),
                computedStyle = buttonImpl.getComputedStyle(),
                snapshot = null,
                darkTheme = isDark
            )
            baseSpec.mergeWith(styledOverride)
        } else {
            baseSpec
        }
    }

    /**
     * Builds a semantic Bootstrap pill badge [StyledVisualSpec] for `"GenericUIBadgeW"`.
     */
    fun resolveBadgeVisualSpec(
        textImpl: DesktopTextNativeImpl<*>,
        isDark: Boolean
    ): StyledVisualSpec {
        val type = textImpl.getStyleSnapshot().backgroundType ?: textImpl.getStyleSnapshot().type ?: BootstrapType.SECONDARY
        val bg = BootstrapColorPalette.resolveTintOrNull(type, isDark)
            ?: if (isDark) RgbaColor(73, 80, 87) else RgbaColor(108, 117, 125)
        val fg = BootstrapColorPalette.resolveForegroundOn(type, isDark)
        val baseSpec = StyledVisualSpec(
            backgroundColor = bg,
            textColor = fg,
            borderRadiusPx = 12f
        )
        return if (textImpl.acceptsAestheticSkinStyles()) {
            baseSpec.mergeWith(resolveStyledSpecFromOwner(textImpl))
        } else {
            baseSpec
        }
    }

    /**
     * Renders a full [StyledVisualSpec] (backdrop blur + all 10 `backdrop-filter` ops, box shadow,
     * background gradient/color, rounded SDF clipping, borders, focus ring, optional ClearType text,
     * and all 10 foreground `filter` ops) into a double-buffered 32-bpp DIB and blits cleanly to [hdc].
     */
    internal data class ResolvedCornerRadii(
        val topLeft: Float,
        val topRight: Float,
        val bottomRight: Float,
        val bottomLeft: Float,
        val chromiumFilletEarPx: Float = 0f,
        val skipBottomBorder: Boolean = false
    ) {
        val isUniform: Boolean
            get() = abs(topLeft - topRight) <= 0.1f &&
                abs(topRight - bottomRight) <= 0.1f &&
                abs(bottomRight - bottomLeft) <= 0.1f &&
                chromiumFilletEarPx <= 0.1f

        val maxRadius: Float
            get() = max(max(topLeft, topRight), max(bottomRight, bottomLeft))
    }

    internal fun resolveCornerRadii(
        entry: Win32HwndHandle?,
        owner: DesktopBaseNativeImpl<*>?,
        spec: StyledVisualSpec,
        width: Int,
        height: Int
    ): ResolvedCornerRadii {
        val maxCap = (min(width, height) * 0.5f).coerceAtLeast(0f)
        val baseFallback = (spec.borderRadiusPx ?: 0f).coerceIn(0f, maxCap)
        if (owner == null) {
            return if (baseFallback <= 0f) ZERO_CORNER_RADII else ResolvedCornerRadii(baseFallback, baseFallback, baseFallback, baseFallback)
        }
        val compR = owner.getComponentStyle()?.borderRadius
        val computedStyle = owner.getComputedStyle()
        if (compR == null &&
            computedStyle?.borderRadius == null &&
            computedStyle?.hoverStyle?.borderRadius == null &&
            computedStyle?.focusStyle?.borderRadius == null &&
            computedStyle?.activeStyle?.borderRadius == null &&
            computedStyle?.disabledStyle?.borderRadius == null &&
            entry?.hasChromiumTabFilletAttr != true
        ) {
            val tokens = entry?.cachedAllClassTokens
            val maybeTab = tokens != null &&
                ("gui-tab-item--active" in tokens || "genericui-tabbed-chip" in tokens)
            if (!maybeTab) {
                return if (baseFallback <= 0f) ZERO_CORNER_RADII else ResolvedCornerRadii(baseFallback, baseFallback, baseFallback, baseFallback)
            }
        }
        val eff = owner.resolveEffectiveStyle()
        val activeState = when {
            !owner.isEnabled() -> eff?.disabledStyle
            owner.isActivePressedState() -> eff?.activeStyle
            owner.isFocusedState() -> eff?.focusStyle
            owner.isHoveredState() -> eff?.hoverStyle
            else -> null
        }
        val refMin = min(width, height).toFloat().coerceAtLeast(1f)

        fun resolveCorner(explicitStatePx: Float?, stateRadiiLen: com.nexustools.genericui.style.css.CssLength?, effPx: Float?, effLen: com.nexustools.genericui.style.css.CssLength?, compLen: com.nexustools.genericui.style.css.CssLength?): Float? {
            if (explicitStatePx != null) return explicitStatePx.coerceIn(0f, maxCap)
            if (stateRadiiLen != null) {
                val px = if (stateRadiiLen.unit == CssUnit.PERCENT) stateRadiiLen.value * 0.01f * refMin else stateRadiiLen.resolvePx()
                if (px != null) return px.coerceIn(0f, maxCap)
            }
            if (effPx != null) return effPx.coerceIn(0f, maxCap)
            if (effLen != null) {
                val px = if (effLen.unit == CssUnit.PERCENT) effLen.value * 0.01f * refMin else effLen.resolvePx()
                if (px != null) return px.coerceIn(0f, maxCap)
            }
            if (compLen != null) {
                val px = if (compLen.unit == CssUnit.PERCENT) compLen.value * 0.01f * refMin else compLen.resolvePx()
                if (px != null) return px.coerceIn(0f, maxCap)
            }
            return null
        }

        val stateR = activeState?.borderRadius
        val effR = eff?.borderRadius
        var tl = resolveCorner(null, stateR?.topLeft, null, effR?.topLeft, compR?.topLeft) ?: baseFallback
        var tr = resolveCorner(null, stateR?.topRight, null, effR?.topRight, compR?.topRight) ?: baseFallback
        var br = resolveCorner(null, stateR?.bottomRight, null, effR?.bottomRight, compR?.bottomRight) ?: baseFallback
        var bl = resolveCorner(null, stateR?.bottomLeft, null, effR?.bottomLeft, compR?.bottomLeft) ?: baseFallback

        val isRawAllSame = abs(tl - tr) <= 0.1f && abs(tr - br) <= 0.1f && abs(br - bl) <= 0.1f
        if (isRawAllSame && spec.borderRadiusPx != null && abs(tl - baseFallback) > 0.1f) {
            tl = baseFallback
            tr = baseFallback
            br = baseFallback
            bl = baseFallback
        }

        val tokens = entry?.cachedAllClassTokens.orEmpty()
        val isChromiumTabFlag = ("gui-tab-item--active" in tokens && ("gui-tab-item--chromium" in tokens || "gui-tab-item" in tokens)) ||
            ("genericui-tabbed-chip" in tokens && "active" in tokens) ||
            entry?.hasChromiumTabFilletAttr == true
        if (isChromiumTabFlag && "gui-tab-item--chromium" in tokens && tl <= 0.5f && tr <= 0.5f && br <= 0.5f && bl <= 0.5f) {
            tl = 8f.coerceAtMost(maxCap)
            tr = 8f.coerceAtMost(maxCap)
        }
        val topRoundedBottomSquare = (tl > 0.5f || tr > 0.5f) && br <= 0.5f && bl <= 0.5f
        val earPx = if (isChromiumTabFlag && topRoundedBottomSquare && width >= 28 && height >= 16) {
            val maxAllowedEar = ((width - tl - tr - 6f) * 0.5f).coerceAtLeast(0f)
            min(max(tl, tr), min(8f, min(height * 0.35f, maxAllowedEar))).coerceAtLeast(0f)
        } else {
            0f
        }
        return ResolvedCornerRadii(
            topLeft = tl,
            topRight = tr,
            bottomRight = br,
            bottomLeft = bl,
            chromiumFilletEarPx = earPx,
            skipBottomBorder = earPx > 0.5f
        )
    }

    internal fun renderStyledSpecToHdc(
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int,
        spec: StyledVisualSpec,
        isDark: Boolean,
        focused: Boolean = false,
        fontHandle: HFONT? = null,
        text: String? = null,
        textColorOverride: RgbaColor? = null,
        alignLeft: Boolean = false,
        iconBuffer: ImageBuffer? = null,
        cornerRadii: ResolvedCornerRadii? = null,
        dirtyLeft: Int = 0,
        dirtyTop: Int = 0,
        dirtyRight: Int = width,
        dirtyBottom: Int = height
    ) {
        if (width <= 0 || height <= 0) return

        val resolvedRadii = cornerRadii ?: run {
            val u = (spec.borderRadiusPx ?: 0f).coerceIn(0f, min(width, height) * 0.5f)
            ResolvedCornerRadii(u, u, u, u)
        }

        val backdropFilter = CssFilter.backdropBlurOrFilter(spec.backdropBlurPx, spec.backdropFilter)
        val hasBackdrop = backdropFilter != null && backdropFilter.hasActiveEffects

        if (resolvedRadii.isUniform &&
            tryRenderFastGdiStyledSpec(
                hwnd = hwnd,
                hdc = hdc,
                width = width,
                height = height,
                spec = spec,
                isDark = isDark,
                hasBackdrop = hasBackdrop,
                focused = focused,
                fontHandle = fontHandle,
                text = text,
                textColorOverride = textColorOverride,
                alignLeft = alignLeft,
                iconBuffer = iconBuffer,
                dirtyLeft = dirtyLeft,
                dirtyTop = dirtyTop,
                dirtyRight = dirtyRight,
                dirtyBottom = dirtyBottom
            )
        ) {
            return
        }

        if (resolvedRadii.isUniform &&
            tryRenderFastDirtyVerticalGradient(
                hwnd = hwnd,
                hdc = hdc,
                width = width,
                height = height,
                spec = spec,
                isDark = isDark,
                hasBackdrop = hasBackdrop,
                focused = focused,
                text = text,
                iconBuffer = iconBuffer,
                dirtyLeft = dirtyLeft,
                dirtyTop = dirtyTop,
                dirtyRight = dirtyRight,
                dirtyBottom = dirtyBottom
            )
        ) {
            return
        }

        val surfacePixels = obtainScratchSurfacePixels(width * height)
        val radiusPx = resolvedRadii.maxRadius.coerceIn(0f, min(width, height) * 0.5f)
        val bgColor = spec.backgroundColor
        val isTranslucentBg = (bgColor?.a ?: 0) in 1..254
        val isOpaqueFlatCard = !hasBackdrop &&
            resolvedRadii.isUniform &&
            bgColor != null && bgColor.a >= 255 &&
            radiusPx <= 0.5f &&
            spec.backgroundGradient == null &&
            (spec.boxShadowColor == null || (spec.boxShadowBlurPx ?: 0f) <= 0f)
        val hasBoxShadow = resolvedRadii.chromiumFilletEarPx <= 0.5f &&
            spec.boxShadowColor != null &&
            spec.boxShadowColor!!.a > 0 &&
            (spec.boxShadowBlurPx ?: 0f) > 0f
        val stageCopyFixAlpha = hasBoxShadow ||
            spec.filter?.hasActiveEffects == true ||
            !resolvedRadii.isUniform ||
            spec.backgroundGradient != null ||
            spec.borderStyle == CssBorderStyle.DASHED ||
            spec.borderStyle == CssBorderStyle.DOTTED
        var backdropGuaranteedOpaque = isOpaqueFlatCard

        // 1. Capture live backdrop via PrintWindow ONLY for backdrop-filter or truly translucent overlays.
        //    Opaque rounded cards / gradients pre-fill from stage host (if present) or resolveAncestorBackgroundColor.
        if (hasBackdrop) {
            val pad = computeFilterPadPx(backdropFilter)
            val capW = width + pad * 2
            val capH = height + pad * 2
            val capPixels = obtainScratchCapturePixels(capW * capH)
            captureBackdropIntoBuffer(hwnd, -pad, -pad, capW, capH, capPixels, isDark)
            Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
                filter = backdropFilter!!,
                argbPixels = capPixels,
                bufferWidth = capW,
                bufferHeight = capH,
                regionX = pad,
                regionY = pad,
                regionWidth = width,
                regionHeight = height,
                cornerRadiusPx = radiusPx,
                opacity = 1f,
                backdropKnownOpaque = true
            )
            for (py in 0 until height) {
                val srcOff = (py + pad) * capW + pad
                capPixels.copyInto(surfacePixels, py * width, srcOff, srcOff + width)
            }
            backdropGuaranteedOpaque = true
        } else if (isTranslucentBg) {
            captureBackdropIntoBuffer(hwnd, 0, 0, width, height, surfacePixels, isDark, fixOpaqueAlpha = stageCopyFixAlpha)
            backdropGuaranteedOpaque = true
        } else if (!isOpaqueFlatCard) {
            val isFullyOpaqueBg = bgColor != null && bgColor.a >= 255 &&
                spec.backgroundGradient == null &&
                (spec.boxShadowColor == null || (spec.boxShadowBlurPx ?: 0f) <= 0f)
            val copiedStage = backdropCaptureDepth == 0 &&
                Win32LayeredStageHostHwnd.hasAnyStageHosts() &&
                Win32LayeredStageHostHwnd.tryCopyBackdropForChild(
                    hwnd, 0, 0, width, height, surfacePixels, fixOpaqueAlpha = stageCopyFixAlpha
                )
            if (!copiedStage) {
                val plan = if (backdropCaptureDepth == 0) resolveAncestorBackdropPlan(hwnd, isDark) else null
                val needsCap = !isFullyOpaqueBg && plan != null && (plan.hasNonSolidSurfaceBackdrop || ((bgColor == null || bgColor.a <= 0) && plan.needsCompositedBackdrop))
                if (needsCap && plan != null) {
                    captureBackdropIntoBuffer(
                        hwnd = hwnd,
                        relX = 0,
                        relY = 0,
                        capW = width,
                        capH = height,
                        dstArgb = surfacePixels,
                        isDark = isDark,
                        includeLowerZSiblings = plan.hasOverlappingSibling,
                        fixOpaqueAlpha = stageCopyFixAlpha
                    )
                    backdropGuaranteedOpaque = true
                } else {
                    val fallbackBg = plan?.solidColor ?: resolveAncestorBackgroundColor(hwnd, isDark)
                    val fallbackWord = (0xFF shl 24) or (fallbackBg.r shl 16) or (fallbackBg.g shl 8) or fallbackBg.b
                    surfacePixels.fill(fallbackWord, 0, width * height)
                    backdropGuaranteedOpaque = true
                }
            } else {
                backdropGuaranteedOpaque = true
            }
        }

        // 2. Subtle outer box shadow inset / border allowance
        val shadowColor = spec.boxShadowColor
        val shadowBlur = (spec.boxShadowBlurPx ?: 0f).coerceAtLeast(0f)
        if (resolvedRadii.chromiumFilletEarPx <= 0.5f && shadowColor != null && shadowColor.a > 0 && shadowBlur > 0f) {
            drawSoftInnerOuterElevationRim(surfacePixels, width, height, radiusPx, shadowColor)
        }

        // 3. Background gradient or solid fill inside rounded SDF mask
        val gradient = spec.backgroundGradient
        if (gradient != null) {
            if (resolvedRadii.isUniform) {
                fillRoundedGradientArgb(surfacePixels, width, height, gradient, radiusPx)
            } else {
                fillPerCornerRoundedGradientArgb(surfacePixels, width, height, gradient, resolvedRadii)
            }
        } else if (bgColor != null && bgColor.a > 0) {
            if (resolvedRadii.isUniform) {
                fillRoundedSolidArgb(surfacePixels, width, height, bgColor, radiusPx, assumeDstOpaque = backdropGuaranteedOpaque)
            } else {
                fillPerCornerRoundedSolidArgb(surfacePixels, width, height, bgColor, resolvedRadii)
            }
        }

        // 4. Rounded SDF border
        val borderW = (spec.borderWidthPx ?: 0f).coerceAtLeast(0f)
        val borderColor = spec.borderColor
        if (borderW > 0f && borderColor != null && borderColor.a > 0 &&
            spec.borderStyle != CssBorderStyle.NONE && spec.borderStyle != CssBorderStyle.HIDDEN
        ) {
            if (resolvedRadii.isUniform) {
                strokeRoundedBorderArgb(
                    pixels = surfacePixels,
                    width = width,
                    height = height,
                    borderColor = borderColor,
                    borderWidthPx = borderW,
                    radiusPx = radiusPx,
                    style = spec.borderStyle ?: CssBorderStyle.SOLID,
                    assumeDstOpaque = backdropGuaranteedOpaque
                )
            } else {
                strokePerCornerRoundedBorderArgb(
                    pixels = surfacePixels,
                    width = width,
                    height = height,
                    borderColor = borderColor,
                    borderWidthPx = borderW,
                    radii = resolvedRadii,
                    style = spec.borderStyle ?: CssBorderStyle.SOLID
                )
            }
        }

        // 5. Focus ring
        val ringW = (spec.focusRingWidthPx ?: 0f).coerceAtLeast(0f)
        val ringColor = spec.focusRingColor
        if (focused && ringW > 0f && ringColor != null && ringColor.a > 0) {
            if (resolvedRadii.isUniform) {
                strokeRoundedBorderArgb(
                    pixels = surfacePixels,
                    width = width,
                    height = height,
                    borderColor = ringColor,
                    borderWidthPx = ringW,
                    radiusPx = radiusPx,
                    style = CssBorderStyle.SOLID,
                    assumeDstOpaque = backdropGuaranteedOpaque
                )
            } else {
                strokePerCornerRoundedBorderArgb(
                    pixels = surfacePixels,
                    width = width,
                    height = height,
                    borderColor = ringColor,
                    borderWidthPx = ringW,
                    radii = resolvedRadii,
                    style = CssBorderStyle.SOLID
                )
            }
        }

        // 5.5. Composite optional child ImageBuffer icon (pure SrcOver alpha blend, never opaque box)
        if (iconBuffer != null && iconBuffer.width > 0 && iconBuffer.height > 0 && iconBuffer.bytes.size >= iconBuffer.width * iconBuffer.height * 4) {
            compositeCenteredRgbaIcon(surfacePixels, width, height, iconBuffer, assumeDstOpaque = backdropGuaranteedOpaque)
        }

        val fgFilter = spec.filter
        if (text.isNullOrBlank() && (fgFilter == null || !fgFilter.hasActiveEffects)) {
            blitArgbArrayToHdc(
                hdc = hdc,
                width = width,
                height = height,
                argbPixels = surfacePixels,
                premultiplied = backdropGuaranteedOpaque
            )
            return
        }

        // 6. Optional text overlay + foreground CSS filter (all 10 ops) + final BitBlt
        val dib = ensureSurfaceDib(hdc, width, height) ?: return
        val dibStride = reusableSurfaceW
        val dibDc = reusableSurfaceDc ?: return
        val total = width * height
        if (!backdropGuaranteedOpaque) {
            for (i in 0 until total) {
                val argb = surfacePixels[i]
                val a = (argb ushr 24) and 0xFF
                if (a < 255) {
                    surfacePixels[i] = if (a <= 0) {
                        0
                    } else {
                        val r = (((argb ushr 16) and 0xFF) * a + 127) / 255
                        val g = (((argb ushr 8) and 0xFF) * a + 127) / 255
                        val b = ((argb and 0xFF) * a + 127) / 255
                        (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }
        surfacePixels.usePinned { pinned ->
            val srcPtr = pinned.addressOf(0)
            if (dibStride == width) {
                memcpy(dib, srcPtr, (total * 4).toULong())
            } else {
                val rowBytes = (width * 4).toULong()
                for (py in 0 until height) {
                    memcpy(dib + py * dibStride, srcPtr + py * width, rowBytes)
                }
            }
        }

        if (!text.isNullOrBlank()) {
            val textCol = textColorOverride ?: spec.textColor
                ?: if (isDark) RgbaColor(242, 242, 245) else RgbaColor(20, 20, 24)
            drawTextIntoPremulSurfaceDib(
                dibDc = dibDc,
                pixelsPtr = dib,
                stride = dibStride,
                width = width,
                height = height,
                text = text,
                textColor = textCol,
                fontHandle = fontHandle,
                alignLeft = alignLeft
            )
        }

        if (fgFilter != null && fgFilter.hasActiveEffects) {
            GdiFlush()
            val argbForFilter = obtainScratchFilterPixels(total)
            argbForFilter.usePinned { fPin ->
                val fPtr = fPin.addressOf(0)
                if (dibStride == width) {
                    memcpy(fPtr, dib, (total * 4).toULong())
                } else {
                    val rowBytes = (width * 4).toULong()
                    for (py in 0 until height) {
                        memcpy(fPtr + py * width, dib + py * dibStride, rowBytes)
                    }
                }
            }
            for (i in 0 until total) {
                val p = argbForFilter[i]
                val a = (p ushr 24) and 0xFF
                if (a in 1..254) {
                    val r = (((p ushr 16) and 0xFF) * 255 + a / 2) / a
                    val g = (((p ushr 8) and 0xFF) * 255 + a / 2) / a
                    val b = ((p and 0xFF) * 255 + a / 2) / a
                    argbForFilter[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            Win32Direct2dBackdropBlurEngine.applyBackdropToArgbArray(
                filter = fgFilter,
                argbPixels = argbForFilter,
                bufferWidth = width,
                bufferHeight = height,
                regionX = 0,
                regionY = 0,
                regionWidth = width,
                regionHeight = height,
                cornerRadiusPx = radiusPx,
                opacity = 1f
            )
            for (i in 0 until total) {
                val argb = argbForFilter[i]
                val a = (argb ushr 24) and 0xFF
                if (a < 255) {
                    argbForFilter[i] = if (a <= 0) {
                        0
                    } else {
                        val r = (((argb ushr 16) and 0xFF) * a + 127) / 255
                        val g = (((argb ushr 8) and 0xFF) * a + 127) / 255
                        val b = ((argb and 0xFF) * a + 127) / 255
                        (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
            argbForFilter.usePinned { fPin ->
                val fPtr = fPin.addressOf(0)
                if (dibStride == width) {
                    memcpy(dib, fPtr, (total * 4).toULong())
                } else {
                    val rowBytes = (width * 4).toULong()
                    for (py in 0 until height) {
                        memcpy(dib + py * dibStride, fPtr + py * width, rowBytes)
                    }
                }
            }
        }

        BitBlt(hdc, 0, 0, width, height, dibDc, 0, 0, SRCCOPY)
    }

    private fun tryRenderFastDirtyVerticalGradient(
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int,
        spec: StyledVisualSpec,
        isDark: Boolean,
        hasBackdrop: Boolean,
        focused: Boolean,
        text: String?,
        iconBuffer: ImageBuffer?,
        dirtyLeft: Int,
        dirtyTop: Int,
        dirtyRight: Int,
        dirtyBottom: Int
    ): Boolean {
        if (hasBackdrop) return false
        if (spec.filter?.hasActiveEffects == true) return false
        if (!text.isNullOrBlank()) return false
        if (iconBuffer != null) return false
        if (focused) return false
        if ((spec.borderRadiusPx ?: 0f) > 0.5f) return false
        val shadowColor = spec.boxShadowColor
        val shadowBlur = (spec.boxShadowBlurPx ?: 0f).coerceAtLeast(0f)
        if (shadowColor != null && shadowColor.a > 0 && shadowBlur > 0f) return false
        val borderW = (spec.borderWidthPx ?: 0f).coerceAtLeast(0f)
        val borderColor = spec.borderColor
        if (borderW > 0f && borderColor != null && borderColor.a > 0 &&
            spec.borderStyle != CssBorderStyle.NONE && spec.borderStyle != CssBorderStyle.HIDDEN
        ) {
            return false
        }
        val gradient = spec.backgroundGradient as? LinearGradient ?: return false
        val norm: NormalizedLinearGradient
        val lut: IntArray
        val lutAllOpaque: Boolean
        val slot0Norm = cachedVertGradNorm0
        val slot1Norm = cachedVertGradNorm1
        if (slot0Norm != null &&
            cachedVertGradW0 == width &&
            cachedVertGradH0 == height &&
            (cachedVertGrad0 === gradient || cachedVertGrad0 == gradient)
        ) {
            norm = slot0Norm
            lut = cachedVertGradLut0
            lutAllOpaque = cachedVertGradAllOpaque0
        } else if (slot1Norm != null &&
            cachedVertGradW1 == width &&
            cachedVertGradH1 == height &&
            (cachedVertGrad1 === gradient || cachedVertGrad1 == gradient)
        ) {
            norm = slot1Norm
            lut = cachedVertGradLut1
            lutAllOpaque = cachedVertGradAllOpaque1
        } else {
            val computedNorm = GradientStopNormalizer.normalizeLinear(gradient, width.toFloat(), height.toFloat())
            if (abs(computedNorm.x2 - computedNorm.x1) >= 1e-4f) return false
            norm = computedNorm
            if (cachedVertGradNextSlot == 0) {
                lut = cachedVertGradLut0
                lutAllOpaque = populateGradientLut(norm.positions, norm.colors, lut)
                cachedVertGrad0 = gradient
                cachedVertGradW0 = width
                cachedVertGradH0 = height
                cachedVertGradNorm0 = norm
                cachedVertGradAllOpaque0 = lutAllOpaque
                cachedVertGradNextSlot = 1
            } else {
                lut = cachedVertGradLut1
                lutAllOpaque = populateGradientLut(norm.positions, norm.colors, lut)
                cachedVertGrad1 = gradient
                cachedVertGradW1 = width
                cachedVertGradH1 = height
                cachedVertGradNorm1 = norm
                cachedVertGradAllOpaque1 = lutAllOpaque
                cachedVertGradNextSlot = 0
            }
        }

        val dl = dirtyLeft.coerceIn(0, width)
        val dt = dirtyTop.coerceIn(0, height)
        val dr = dirtyRight.coerceIn(dl, width)
        val db = dirtyBottom.coerceIn(dt, height)
        val cw = dr - dl
        val ch = db - dt
        if (cw <= 0 || ch <= 0) return true

        val dyLine = norm.y2 - norm.y1
        val invLenSq = 1f / (dyLine * dyLine).coerceAtLeast(1e-4f)

        if (backdropCaptureDepth == 0 &&
            !isInTransparentDwmTitleBar(hwnd, isDark) &&
            width >= 1 &&
            height in 1..1024
        ) {
            var matchedSlot: VertGradDibSlot? = when {
                vertGradDibSlot0.dc != null &&
                    vertGradDibSlot0.pixels != null &&
                    vertGradDibSlot0.height == height &&
                    (vertGradDibSlot0.gradient === gradient || vertGradDibSlot0.gradient == gradient) -> vertGradDibSlot0
                vertGradDibSlot1.dc != null &&
                    vertGradDibSlot1.pixels != null &&
                    vertGradDibSlot1.height == height &&
                    (vertGradDibSlot1.gradient === gradient || vertGradDibSlot1.gradient == gradient) -> vertGradDibSlot1
                else -> null
            }
            if (matchedSlot == null) {
                val slot = if (vertGradDibNextSlot == 0) {
                    vertGradDibNextSlot = 1
                    vertGradDibSlot0
                } else {
                    vertGradDibNextSlot = 0
                    vertGradDibSlot1
                }
                val slotPixels = ensureVertGradDib(slot, hdc, 1, height)
                if (slotPixels != null) {
                    val slotStride = slot.dibW
                    val colBuf = obtainScratchSurfacePixels(height)
                    colBuf.usePinned { colPin ->
                        val colPtr = colPin.addressOf(0)
                        for (py in 0 until height) {
                            val tRaw = (py + 0.5f - norm.y1) * dyLine * invLenSq
                            val t = if (tRaw <= 0f) 0f else if (tRaw >= 1f) 1f else tRaw
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            colBuf[py] = when {
                                ca <= 0 -> 0
                                ca >= 255 -> word
                                else -> {
                                    val r = (((word ushr 16) and 0xFF) * ca + 127) / 255
                                    val g = (((word ushr 8) and 0xFF) * ca + 127) / 255
                                    val b = ((word and 0xFF) * ca + 127) / 255
                                    (ca shl 24) or (r shl 16) or (g shl 8) or b
                                }
                            }
                        }
                        if (slotStride == 1) {
                            memcpy(slotPixels, colPtr, (height * 4).toULong())
                        } else {
                            for (py in 0 until height) {
                                memcpy(slotPixels + py * slotStride, colPtr + py, 4uL)
                            }
                        }
                    }
                    slot.gradient = gradient
                    slot.width = 1
                    slot.height = height
                    slot.allOpaque = lutAllOpaque
                    matchedSlot = slot
                }
            }
            if (matchedSlot != null && matchedSlot.dc != null) {
                val slotDc = matchedSlot.dc!!
                if (matchedSlot.allOpaque) {
                    SetStretchBltMode(hdc, COLORONCOLOR)
                    StretchBlt(hdc, dl, dt, cw, ch, slotDc, 0, dt, 1, ch, SRCCOPY)
                    return true
                }
                val dib = ensureSurfaceDib(hdc, cw, ch)
                val dibDc = reusableSurfaceDc
                if (dib != null && dibDc != null) {
                    var backdropReady = Win32LayeredStageHostHwnd.hasAnyStageHosts() &&
                        Win32LayeredStageHostHwnd.tryBlitBackdropToHdc(hwnd, dibDc, dl, dt, cw, ch, dstX = 0, dstY = 0)
                    if (!backdropReady) {
                        val plan = resolveAncestorBackdropPlan(hwnd, isDark)
                        if (plan.hasNonSolidSurfaceBackdrop || plan.needsCompositedBackdrop) {
                            return false
                        }
                        val brush = obtainSolidBrush(plan.solidColor)
                        if (brush != null) {
                            val rc = scratchFillRc ?: nativeHeap.alloc<RECT>().also { scratchFillRc = it }
                            rc.left = 0
                            rc.top = 0
                            rc.right = cw
                            rc.bottom = ch
                            FillRect(dibDc, rc.ptr, brush)
                            backdropReady = true
                        }
                    }
                    if (backdropReady) {
                        AlphaBlend(
                            dibDc,
                            0,
                            0,
                            cw,
                            ch,
                            slotDc,
                            0,
                            dt,
                            1,
                            ch,
                            cValue<BLENDFUNCTION> {
                                BlendOp = AC_SRC_OVER.toUByte()
                                BlendFlags = 0u
                                SourceConstantAlpha = 255u
                                AlphaFormat = AC_SRC_ALPHA.toUByte()
                            }
                        )
                        BitBlt(hdc, dl, dt, cw, ch, dibDc, 0, 0, SRCCOPY)
                        return true
                    }
                }
            }
        }

        val subPixels = obtainScratchSurfacePixels(cw * ch)

        if (!lutAllOpaque) {
            val copiedStage = backdropCaptureDepth == 0 &&
                Win32LayeredStageHostHwnd.hasAnyStageHosts() &&
                Win32LayeredStageHostHwnd.tryCopyBackdropForChild(hwnd, dl, dt, cw, ch, subPixels, fixOpaqueAlpha = false)
            if (!copiedStage) {
                val plan = if (backdropCaptureDepth == 0) resolveAncestorBackdropPlan(hwnd, isDark) else null
                if (plan != null && (plan.hasNonSolidSurfaceBackdrop || plan.needsCompositedBackdrop)) {
                    return false
                }
                val fallbackBg = plan?.solidColor ?: resolveAncestorBackgroundColor(hwnd, isDark)
                val fallbackWord = (0xFF shl 24) or (fallbackBg.r shl 16) or (fallbackBg.g shl 8) or fallbackBg.b
                subPixels.fill(fallbackWord, 0, cw * ch)
            }
        }

        for (row in 0 until ch) {
            val py = dt + row
            val tRaw = (py + 0.5f - norm.y1) * dyLine * invLenSq
            val t = if (tRaw <= 0f) 0f else if (tRaw >= 1f) 1f else tRaw
            val word = lut[(t * 255f + 0.5f).toInt()]
            val ca = (word ushr 24) and 0xFF
            val rowOff = row * cw
            if (ca >= 255) {
                subPixels.fill(word, rowOff, rowOff + cw)
            } else if (ca > 0) {
                blendRowStraightOverArgb(
                    subPixels,
                    rowOff,
                    rowOff + cw,
                    (word ushr 16) and 0xFF,
                    (word ushr 8) and 0xFF,
                    word and 0xFF,
                    ca,
                    assumeDstOpaque = true
                )
            }
        }

        blitArgbArrayToHdc(hdc, cw, ch, subPixels, premultiplied = true, dstX = dl, dstY = dt)
        return true
    }

    /**
     * Native Win32 GDI fast path for opaque/transparent solid-background and rounded cards/containers
     * outside video stage hosts, avoiding software pixel-buffer allocation and DIB copies.
     */
    private fun tryRenderFastGdiStyledSpec(
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int,
        spec: StyledVisualSpec,
        isDark: Boolean,
        hasBackdrop: Boolean,
        focused: Boolean,
        fontHandle: HFONT? = null,
        text: String? = null,
        textColorOverride: RgbaColor? = null,
        alignLeft: Boolean = false,
        iconBuffer: ImageBuffer? = null,
        dirtyLeft: Int = 0,
        dirtyTop: Int = 0,
        dirtyRight: Int = width,
        dirtyBottom: Int = height
    ): Boolean {
        if (hasBackdrop) return false
        if (spec.backgroundGradient != null) return false
        if (spec.filter?.hasActiveEffects == true) return false
        if (iconBuffer != null) return false
        if (focused) return false

        val dl = dirtyLeft.coerceIn(0, width)
        val dt = dirtyTop.coerceIn(0, height)
        val dr = dirtyRight.coerceIn(dl, width)
        val db = dirtyBottom.coerceIn(dt, height)
        if (dr <= dl || db <= dt) return true

        val hasText = !text.isNullOrBlank()
        val resolvedTextCol = if (hasText) {
            (textColorOverride ?: spec.textColor ?: if (isDark) RgbaColor(242, 242, 245) else RgbaColor(20, 20, 24)).also {
                if (it.a < 255) return false
            }
        } else {
            null
        }

        val bgColor = spec.backgroundColor
        val bgOpaque = bgColor != null && bgColor.a >= 255
        val bgTransparent = bgColor == null || bgColor.a <= 0
        if (!bgOpaque && !bgTransparent) return false

        val shadowColor = spec.boxShadowColor
        val shadowBlur = (spec.boxShadowBlurPx ?: 0f).coerceAtLeast(0f)
        val hasBlockingShadow = shadowColor != null &&
            shadowColor.a > 0 &&
            shadowBlur > 0f &&
            !(bgOpaque && shadowBlur <= 4.5f && shadowColor.a <= 80)
        if (hasBlockingShadow) return false

        val borderW = (spec.borderWidthPx ?: 0f).coerceAtLeast(0f)
        val borderColor = spec.borderColor
        val hasVisibleBorder = borderW > 0f &&
            borderColor != null &&
            borderColor.a > 0 &&
            spec.borderStyle != CssBorderStyle.NONE &&
            spec.borderStyle != CssBorderStyle.HIDDEN
        if (hasVisibleBorder && spec.borderStyle != null && spec.borderStyle != CssBorderStyle.SOLID) {
            return false
        }

        if (isInTransparentDwmTitleBar(hwnd, isDark)) {
            return false
        }

        val inStageHost = Win32LayeredStageHostHwnd.hasAnyStageHosts() && Win32LayeredStageHostHwnd.hasActiveInteractiveStageAncestor(hwnd)
        if (inStageHost) {
            if (bgTransparent && !hasVisibleBorder && !hasText) {
                return Win32LayeredStageHostHwnd.tryBlitBackdropToHdc(hwnd, hdc, dl, dt, dr - dl, db - dt)
            }
            val stageRadiusPx = (spec.borderRadiusPx ?: 0f).coerceIn(0f, min(width, height) * 0.5f)
            if (!(bgOpaque && stageRadiusPx <= 0.5f && !hasText)) {
                return false
            }
        }

        val radiusPx = (spec.borderRadiusPx ?: 0f).coerceIn(0f, min(width, height) * 0.5f)
        val cornerSpan = min(ceil(radiusPx).toInt() + 2, (min(width, height) + 1) / 2).coerceAtLeast(1)
        val inStraightVerticalMiddle = radiusPx > 0.5f &&
            !hasText &&
            dt >= cornerSpan &&
            db <= height - cornerSpan
        if (bgTransparent) {
            if (resolveAncestorBackdropPlan(hwnd, isDark).needsCompositedBackdrop) {
                return false
            }
        } else if (radiusPx > 0.5f && !inStraightVerticalMiddle) {
            if (hasNonSolidSurfaceBackdrop(hwnd, isDark)) {
                return false
            }
        }

        val canUseRectPath = radiusPx <= 0.5f || (bgTransparent && !hasVisibleBorder) || (bgOpaque && inStraightVerticalMiddle)
        if (hasVisibleBorder && borderColor!!.a < 255 && !bgOpaque) {
            return false
        }

        val fillColor = if (bgOpaque) bgColor!! else resolveAncestorBackgroundColor(hwnd, isDark)
        val effectiveBorderColor: RgbaColor? = if (hasVisibleBorder) {
            val bc = borderColor!!
            if (bc.a >= 255) {
                bc
            } else if (fillColor.a >= 255) {
                val a = bc.a
                val invA = 255 - a
                val br = ((bc.r * a + fillColor.r * invA + 127) / 255).coerceIn(0, 255)
                val bg = ((bc.g * a + fillColor.g * invA + 127) / 255).coerceIn(0, 255)
                val bb = ((bc.b * a + fillColor.b * invA + 127) / 255).coerceIn(0, 255)
                RgbaColor(br, bg, bb, 255)
            } else {
                return false
            }
        } else {
            null
        }
        val effectiveBorderRef: UInt? = effectiveBorderColor?.let {
            Win32DwmUxThemeBridge.colorRefRgb(it.r, it.g, it.b)
        }
        val fillBrush = obtainSolidBrush(fillColor) ?: return false

        if (canUseRectPath) {
            val borderBrush = if (effectiveBorderRef != null) obtainSolidBrushRef(effectiveBorderRef) ?: return false else null
            val rc = scratchFillRc ?: nativeHeap.alloc<RECT>().also { scratchFillRc = it }
            if (borderBrush == null) {
                rc.left = dl
                rc.top = dt
                rc.right = dr
                rc.bottom = db
                FillRect(hdc, rc.ptr, fillBrush)
            } else {
                val bw = borderW.roundToInt().coerceIn(1, max(1, min(width, height) / 2))
                val intL = max(dl, bw)
                val intT = if (inStraightVerticalMiddle) dt else max(dt, bw)
                val intR = min(dr, width - bw)
                val intB = if (inStraightVerticalMiddle) db else min(db, height - bw)
                if (intR > intL && intB > intT) {
                    rc.left = intL
                    rc.top = intT
                    rc.right = intR
                    rc.bottom = intB
                    FillRect(hdc, rc.ptr, fillBrush)
                }
                if (!inStraightVerticalMiddle) {
                    // Top border strip
                    if (dt < bw) {
                        rc.left = dl
                        rc.top = dt
                        rc.right = dr
                        rc.bottom = min(db, bw)
                        FillRect(hdc, rc.ptr, borderBrush)
                    }
                    // Bottom border strip
                    if (height > bw && db > height - bw) {
                        rc.left = dl
                        rc.top = max(dt, height - bw)
                        rc.right = dr
                        rc.bottom = db
                        FillRect(hdc, rc.ptr, borderBrush)
                    }
                }
                // Left & right border strips
                val midTop = if (inStraightVerticalMiddle) dt else max(dt, bw)
                val midBottom = if (inStraightVerticalMiddle) db else min(db, height - bw).coerceAtLeast(midTop)
                if (midBottom > midTop) {
                    if (dl < bw) {
                        rc.left = dl
                        rc.top = midTop
                        rc.right = min(dr, bw)
                        rc.bottom = midBottom
                        FillRect(hdc, rc.ptr, borderBrush)
                    }
                    if (width > bw && dr > width - bw) {
                        rc.left = max(dl, width - bw)
                        rc.top = midTop
                        rc.right = dr
                        rc.bottom = midBottom
                        FillRect(hdc, rc.ptr, borderBrush)
                    }
                }
            }
        } else {
            val cornerBrush = if (bgOpaque) {
                obtainSolidBrush(resolveAncestorBackgroundColor(hwnd, isDark)) ?: return false
            } else {
                fillBrush
            }
            val bw = if (hasVisibleBorder) {
                borderW.roundToInt().coerceIn(1, max(1, min(width, height) / 2))
            } else {
                1
            }
            val penColor = if (hasVisibleBorder) effectiveBorderColor!! else fillColor
            val pen = obtainSolidPen(bw, penColor, insideFrame = hasVisibleBorder && bw > 1) ?: return false
            val diam = (radiusPx * 2f).roundToInt().coerceIn(2, min(width, height).coerceAtLeast(2))

            val rc = scratchFillRc ?: nativeHeap.alloc<RECT>().also { scratchFillRc = it }
            if (dt < cornerSpan) {
                if (dl < cornerSpan) {
                    rc.left = 0
                    rc.top = 0
                    rc.right = cornerSpan
                    rc.bottom = cornerSpan
                    FillRect(hdc, rc.ptr, cornerBrush)
                }
                if (dr > width - cornerSpan) {
                    rc.left = (width - cornerSpan).coerceAtLeast(0)
                    rc.top = 0
                    rc.right = width
                    rc.bottom = cornerSpan
                    FillRect(hdc, rc.ptr, cornerBrush)
                }
            }
            if (db > height - cornerSpan) {
                if (dl < cornerSpan) {
                    rc.left = 0
                    rc.top = (height - cornerSpan).coerceAtLeast(0)
                    rc.right = cornerSpan
                    rc.bottom = height
                    FillRect(hdc, rc.ptr, cornerBrush)
                }
                if (dr > width - cornerSpan) {
                    rc.left = (width - cornerSpan).coerceAtLeast(0)
                    rc.top = (height - cornerSpan).coerceAtLeast(0)
                    rc.right = width
                    rc.bottom = height
                    FillRect(hdc, rc.ptr, cornerBrush)
                }
            }

            val oldBrush = SelectObject(hdc, fillBrush)
            val oldPen = SelectObject(hdc, pen)
            try {
                RoundRect(hdc, 0, 0, width, height, diam, diam)
            } finally {
                if (oldPen != null) SelectObject(hdc, oldPen)
                if (oldBrush != null) SelectObject(hdc, oldBrush)
            }
        }

        if (hasText) {
            val textCol = resolvedTextCol!!
            val oldFont = if (fontHandle != null) SelectObject(hdc, fontHandle) else null
            val prevBk = SetBkMode(hdc, TRANSPARENT)
            val prevTextCol = SetTextColor(hdc, Win32DwmUxThemeBridge.colorRefRgb(textCol.r, textCol.g, textCol.b))
            try {
                memScoped {
                    val textRc = alloc<RECT>()
                    val padX = if (alignLeft) 8 else 4
                    textRc.left = padX
                    textRc.top = 0
                    textRc.right = (width - padX).coerceAtLeast(padX)
                    textRc.bottom = height
                    val alignFlag = if (alignLeft) DT_LEFT else DT_CENTER
                    val flags = (DT_SINGLELINE or DT_VCENTER or alignFlag or DT_END_ELLIPSIS or DT_NOPREFIX).toUInt()
                    DrawTextW(hdc, text!!, -1, textRc.ptr, flags)
                }
            } finally {
                if (prevTextCol != 0xFFFFFFFFu) SetTextColor(hdc, prevTextCol)
                if (prevBk != 0) SetBkMode(hdc, prevBk)
                if (oldFont != null) SelectObject(hdc, oldFont)
            }
        }
        return true
    }

    /**
     * Blits a premultiplied/straight ARGB array cleanly to [hdc] using our shared double-buffered DIB.
     */
    fun blitArgbArrayToHdc(
        hdc: HDC,
        width: Int,
        height: Int,
        argbPixels: IntArray,
        premultiplied: Boolean = false,
        dstX: Int = 0,
        dstY: Int = 0
    ) {
        if (width <= 0 || height <= 0 || argbPixels.size < width * height) return
        val total = width * height
        val srcArray = if (premultiplied) {
            argbPixels
        } else {
            var hasTranslucent = false
            for (i in 0 until total) {
                if ((argbPixels[i] ushr 24) != 0xFF) {
                    hasTranslucent = true
                    break
                }
            }
            if (!hasTranslucent) {
                argbPixels
            } else {
                val tmp = obtainScratchFilterPixels(total)
                for (i in 0 until total) {
                    val argb = argbPixels[i]
                    val a = (argb ushr 24) and 0xFF
                    tmp[i] = when {
                        a >= 255 -> argb
                        a <= 0 -> 0
                        else -> {
                            val r = (((argb ushr 16) and 0xFF) * a + 127) / 255
                            val g = (((argb ushr 8) and 0xFF) * a + 127) / 255
                            val b = ((argb and 0xFF) * a + 127) / 255
                            (a shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                }
                tmp
            }
        }
        val dib = ensureSurfaceDib(hdc, width, height) ?: return
        val dibStride = reusableSurfaceW
        val dibDc = reusableSurfaceDc ?: return
        srcArray.usePinned { pinned ->
            val srcPtr = pinned.addressOf(0)
            if (dibStride == width) {
                memcpy(dib, srcPtr, (total * 4).toULong())
            } else {
                val rowBytes = (width * 4).toULong()
                for (py in 0 until height) {
                    memcpy(dib + py * dibStride, srcPtr + py * width, rowBytes)
                }
            }
        }
        BitBlt(hdc, dstX, dstY, width, height, dibDc, 0, 0, SRCCOPY)
    }

    private class AncestorPaintLayer(
        val ancHwnd: HWND,
        val ancW: Int,
        val ancH: Int,
        val spec: StyledVisualSpec,
        val radii: ResolvedCornerRadii,
        val effOpacity: Float,
        val offX: Int,
        val offY: Int,
        val approxSolid: RgbaColor?
    )

    private class AncestorChainResult(
        val baseColor: RgbaColor,
        val solidColor: RgbaColor,
        val hasGradientOrBackdropFilter: Boolean,
        val hasOverlappingSibling: Boolean,
        val intersectsAncestorCornerOrBorder: Boolean,
        val layers: List<AncestorPaintLayer>
    )

    private fun srcOverRgba(fg: RgbaColor, bg: RgbaColor): RgbaColor {
        val a = fg.a.coerceIn(0, 255)
        if (a >= 255) return fg.copy(a = 255)
        if (a <= 0) return bg
        val invA = 255 - a
        return RgbaColor(
            r = ((fg.r * a + bg.r * invA + 127) / 255).coerceIn(0, 255),
            g = ((fg.g * a + bg.g * invA + 127) / 255).coerceIn(0, 255),
            b = ((fg.b * a + bg.b * invA + 127) / 255).coerceIn(0, 255),
            a = 255
        )
    }

    private fun resolveEffectiveAncestorSpec(
        entry: Win32HwndHandle?,
        isDark: Boolean
    ): StyledVisualSpec? {
        if (entry == null) return null
        val owner = entry.ownerImpl
        val canCache = owner == null ||
            (!owner.isHoveredState() && !owner.isActivePressedState() && !owner.isFocusedState())
        val key = entry.hwnd?.toLong()
        if (canCache && key != null) {
            cachedAncestorSpecByHwnd[key]?.let { cached ->
                return if (cached === NO_ANCESTOR_SPEC) null else cached
            }
        }
        val attrs = entry.attributes
        val hasStyledOrBackdropAttrs = !(attrs.isEmpty() || (attrs.size == 1 && attrs.containsKey("nativeImpl"))) &&
            (attrs["styledVisuals"] != null ||
                attrs["backdrop-filter"] != null ||
                attrs["-webkit-backdrop-filter"] != null ||
                attrs["backdropFilter"] != null ||
                attrs["backdropBlurPx"] != null)
        val result: StyledVisualSpec? = if (entry.surfaceBackdropResolver == null &&
            (entry.actualWin32ClassName == "GenericUIContainerW" || entry.actualWin32ClassName == "GenericUIScrollViewW") &&
            !hasStyledOrBackdropAttrs &&
            owner != null &&
            owner.getEffectiveBackgroundColor() == null &&
            owner.getEffectiveBackgroundGradient() == null &&
            owner.resolveEffectiveStyle().let { eff -> eff == null || (eff.borderWidth == null && eff.backdropFilter == null) }
        ) {
            null
        } else {
            val raw = if (owner != null) {
                applyAttributeBackdropOverrides(entry, resolveEffectiveVisualSpec(entry, owner, entry.actualWin32ClassName, isDark))
            } else {
                null
            }
            val customBg = entry.surfaceBackdropResolver?.invoke(isDark)
            when {
                raw != null && customBg != null && (raw.backgroundColor == null || raw.backgroundColor.a == 0) ->
                    raw.copy(backgroundColor = customBg)
                raw != null -> raw
                customBg != null -> StyledVisualSpec(backgroundColor = customBg)
                else -> null
            }
        }
        if (canCache && key != null) {
            cachedAncestorSpecByHwnd[key] = result ?: NO_ANCESTOR_SPEC
        }
        return result
    }

    private fun sampleApproxGradientColor(gradient: Gradient, w: Float, h: Float): RgbaColor? = when (gradient) {
        is LinearGradient -> {
            val norm = GradientStopNormalizer.normalizeLinear(gradient, w.coerceAtLeast(1f), h.coerceAtLeast(1f))
            sampleStops(norm.positions, norm.colors, 0.5f)
        }
        is RadialGradient -> {
            val norm = GradientStopNormalizer.normalizeRadial(gradient, w.coerceAtLeast(1f), h.coerceAtLeast(1f))
            sampleStops(norm.positions, norm.colors, 0.5f)
        }
        else -> null
    }

    private fun hasOverlappingLowerZSibling(hwnd: HWND, isDark: Boolean): Boolean {
        val childEntry = Win32ControlMessageRouter.resolveEntry(hwnd)
        val parentHwnd = childEntry?.parentHwnd
        val parentWidget = childEntry?.parentWidget as? Win32HwndHandle
        if (parentHwnd != null && parentWidget != null && parentWidget.hwnd == parentHwnd && parentWidget.children.size <= 1) {
            return false
        }
        val canUseApplied = childEntry != null &&
            parentHwnd != null &&
            childEntry.lastAppliedX != Int.MIN_VALUE &&
            childEntry.lastAppliedW > 0 &&
            childEntry.lastAppliedH > 0
        val cL: Int
        val cT: Int
        val cR: Int
        val cB: Int
        if (canUseApplied && childEntry != null) {
            cL = childEntry.lastAppliedX
            cT = childEntry.lastAppliedY
            cR = cL + childEntry.lastAppliedW
            cB = cT + childEntry.lastAppliedH
            if (parentWidget != null &&
                parentWidget.hwnd == parentHwnd &&
                parentWidget.actualWin32ClassName.startsWith("GenericUI")
            ) {
                val siblings = parentWidget.children
                val childIdx = siblings.indexOf(childEntry)
                if (childIdx >= 0) {
                    val childZ = childEntry.desiredZIndex
                    var canPureKotlin = true
                    for (idx in siblings.indices) {
                        if (idx == childIdx) continue
                        val s = siblings[idx] as? Win32HwndHandle
                        if (s == null) {
                            canPureKotlin = false
                            break
                        }
                        if (s.parentHwnd != parentHwnd) continue
                        val sz = s.desiredZIndex
                        if (sz < childZ || (sz == childZ && idx < childIdx)) {
                            if (!s.effectiveVisible ||
                                s.effectiveOpacity <= 0.001f ||
                                Win32ControlMessageRouter.isViewportCulled(s)
                            ) {
                                continue
                            }
                            if (s.lastAppliedX == Int.MIN_VALUE || s.buddyHwnd != null) {
                                canPureKotlin = false
                                break
                            }
                            if (s.lastAppliedW <= 0 || s.lastAppliedH <= 0) {
                                continue
                            }
                            val sL = s.lastAppliedX
                            val sT = s.lastAppliedY
                            val sR = sL + s.lastAppliedW
                            val sB = sT + s.lastAppliedH
                            if (min(cR, sR) > max(cL, sL) &&
                                min(cB, sB) > max(cT, sT) &&
                                !isTransparentEmptySibling(s, isDark)
                            ) {
                                return true
                            }
                        }
                    }
                    if (canPureKotlin) return false
                }
            }
        } else {
            val childBox = memScoped {
                val wr = alloc<RECT>()
                if (GetWindowRect(hwnd, wr.ptr) == 0) return false
                intArrayOf(wr.left, wr.top, wr.right, wr.bottom)
            }
            cL = childBox[0]
            cT = childBox[1]
            cR = childBox[2]
            cB = childBox[3]
            if (cR <= cL || cB <= cT) return false
        }

        var sib = GetWindow(hwnd, GW_HWNDNEXT.toUInt())
        while (sib != null) {
            val sibEntry = Win32ControlMessageRouter.resolveEntry(sib)
            if (sibEntry != null) {
                if (!sibEntry.effectiveVisible ||
                    sibEntry.effectiveOpacity <= 0.001f ||
                    Win32ControlMessageRouter.isViewportCulled(sibEntry)
                ) {
                    sib = GetWindow(sib, GW_HWNDNEXT.toUInt())
                    continue
                }
                if (canUseApplied &&
                    sibEntry.parentHwnd == parentHwnd &&
                    sibEntry.lastAppliedX != Int.MIN_VALUE
                ) {
                    if (sibEntry.lastAppliedW <= 0 || sibEntry.lastAppliedH <= 0) {
                        sib = GetWindow(sib, GW_HWNDNEXT.toUInt())
                        continue
                    }
                    val sL = sibEntry.lastAppliedX
                    val sT = sibEntry.lastAppliedY
                    val sR = sL + sibEntry.lastAppliedW
                    val sB = sT + sibEntry.lastAppliedH
                    if (min(cR, sR) > max(cL, sL) &&
                        min(cB, sB) > max(cT, sT) &&
                        !isTransparentEmptySibling(sibEntry, isDark)
                    ) {
                        return true
                    }
                    sib = GetWindow(sib, GW_HWNDNEXT.toUInt())
                    continue
                }
            }
            if (IsWindowVisible(sib) != 0) {
                val sibBox = memScoped {
                    val wr = alloc<RECT>()
                    if (GetWindowRect(sib, wr.ptr) != 0) {
                        intArrayOf(wr.left, wr.top, wr.right, wr.bottom)
                    } else {
                        null
                    }
                }
                if (sibBox != null) {
                    val cmpL: Int
                    val cmpT: Int
                    val cmpR: Int
                    val cmpB: Int
                    if (canUseApplied) {
                        // Fall back to GetWindowRect for child if sibling couldn't use local coords
                        val childWr = memScoped {
                            val wr = alloc<RECT>()
                            if (GetWindowRect(hwnd, wr.ptr) != 0) {
                                intArrayOf(wr.left, wr.top, wr.right, wr.bottom)
                            } else {
                                null
                            }
                        } ?: return false
                        cmpL = childWr[0]; cmpT = childWr[1]; cmpR = childWr[2]; cmpB = childWr[3]
                    } else {
                        cmpL = cL; cmpT = cT; cmpR = cR; cmpB = cB
                    }
                    if (min(cmpR, sibBox[2]) > max(cmpL, sibBox[0]) &&
                        min(cmpB, sibBox[3]) > max(cmpT, sibBox[1]) &&
                        !isTransparentEmptySibling(sibEntry, isDark)
                    ) {
                        return true
                    }
                }
            }
            sib = GetWindow(sib, GW_HWNDNEXT.toUInt())
        }
        return false
    }

    private fun rectIntersectsBorder(
        rx0: Int,
        ry0: Int,
        rx1: Int,
        ry1: Int,
        ancW: Int,
        ancH: Int,
        borderBandPx: Int
    ): Boolean {
        if (borderBandPx <= 0 || rx1 <= rx0 || ry1 <= ry0 || ancW <= 0 || ancH <= 0) return false
        return rx0 < borderBandPx || ry0 < borderBandPx || rx1 > ancW - borderBandPx || ry1 > ancH - borderBandPx
    }

    private fun rectIntersectsCorner(
        rx0: Int,
        ry0: Int,
        rx1: Int,
        ry1: Int,
        ancW: Int,
        ancH: Int,
        radii: ResolvedCornerRadii
    ): Boolean {
        if (rx1 <= rx0 || ry1 <= ry0 || ancW <= 0 || ancH <= 0) return false
        val tl = ceil(radii.topLeft).toInt()
        if (tl > 0 && rx0 < tl && ry0 < tl) return true
        val tr = ceil(radii.topRight).toInt()
        if (tr > 0 && rx1 > ancW - tr && ry0 < tr) return true
        val br = ceil(radii.bottomRight).toInt()
        if (br > 0 && rx1 > ancW - br && ry1 > ancH - br) return true
        val bl = ceil(radii.bottomLeft).toInt()
        if (bl > 0 && rx0 < bl && ry1 > ancH - bl) return true
        return false
    }

    private fun hasAnyVisibleChildHwnd(parent: Win32HwndHandle): Boolean {
        val parentHwnd = parent.hwnd
        for (child in parent.children) {
            val ch = child as? Win32HwndHandle ?: continue
            if (parentHwnd != null && ch.parentHwnd != null && ch.parentHwnd != parentHwnd) continue
            if (ch.effectiveVisible &&
                ch.effectiveOpacity > 0.001f &&
                !Win32ControlMessageRouter.isViewportCulled(ch) &&
                (ch.lastAppliedX == Int.MIN_VALUE || (ch.lastAppliedW > 0 && ch.lastAppliedH > 0))
            ) {
                return true
            }
        }
        return false
    }

    private fun isTransparentEmptySibling(sibEntry: Win32HwndHandle?, isDark: Boolean): Boolean {
        if (sibEntry == null) return false
        if (sibEntry.customPaintCallback != null || hasAnyVisibleChildHwnd(sibEntry)) return false
        val cls = sibEntry.actualWin32ClassName
        if (cls == "GenericUIContainerW" ||
            cls == "GenericUIScrollViewW" ||
            cls == "GenericUIBookContainerW" ||
            cls == "GenericUIStyledContainerW" ||
            cls == "GenericUISemanticSurfaceW"
        ) {
            val spec = resolveEffectiveAncestorSpec(sibEntry, isDark)
            if (spec == null ||
                (!spec.hasCustomBackground &&
                    !spec.hasBorder &&
                    !spec.hasBackdropFilter &&
                    spec.boxShadowColor == null)
            ) {
                return true
            }
        }
        return false
    }

    private fun collectAncestorBackdropChain(hwnd: HWND, isDark: Boolean): AncestorChainResult {
        val childEntry = Win32ControlMessageRouter.resolveEntry(hwnd)
        var childW = if (childEntry != null && childEntry.lastAppliedW > 0 && (childEntry.dwStyle and 0x00B00000L) == 0L) {
            childEntry.lastAppliedW
        } else {
            -1
        }
        var childH = if (childEntry != null && childEntry.lastAppliedH > 0 && (childEntry.dwStyle and 0x00B00000L) == 0L) {
            childEntry.lastAppliedH
        } else {
            -1
        }
        if (childW < 0 || childH < 0) {
            val rc = scratchDimsRc ?: nativeHeap.alloc<RECT>().also { scratchDimsRc = it }
            if (GetClientRect(hwnd, rc.ptr) != 0) {
                if (childW < 0) childW = (rc.right - rc.left).coerceAtLeast(0).takeIf { it > 0 } ?: (childEntry?.lastAppliedW ?: 0).coerceAtLeast(0)
                if (childH < 0) childH = (rc.bottom - rc.top).coerceAtLeast(0).takeIf { it > 0 } ?: (childEntry?.lastAppliedH ?: 0).coerceAtLeast(0)
            } else {
                if (childW < 0) childW = (childEntry?.lastAppliedW ?: 0).coerceAtLeast(0)
                if (childH < 0) childH = (childEntry?.lastAppliedH ?: 0).coerceAtLeast(0)
            }
        }
        var layers: ArrayList<AncestorPaintLayer>? = null
        var baseColor = Win32NativeWindowHost.resolveWindowBackdropColor(null, isDark)
        var hasGradientOrBackdrop = false
        var intersectsCornerOrBorder = false

        var accX = 0
        var accY = 0
        var exactLocal = childEntry != null &&
            childEntry.lastAppliedX != Int.MIN_VALUE &&
            childEntry.parentHwnd != null &&
            (childEntry.dwStyle and 0x00800000L /* WS_BORDER */) == 0L
        if (exactLocal && childEntry != null) {
            accX = childEntry.lastAppliedX
            accY = childEntry.lastAppliedY
        }

        var cur: HWND? = childEntry?.parentHwnd ?: GetParent(hwnd)
        var hops = 0
        while (cur != null && hops < 64) {
            val entry = Win32ControlMessageRouter.resolveEntry(cur)
            val owner = entry?.ownerImpl
            val spec = resolveEffectiveAncestorSpec(entry, isDark)
            val effOpacity = (entry?.effectiveOpacity ?: 1f).coerceIn(0f, 1f)

            if (spec != null && effOpacity > 0.001f) {
                val bg = spec.backgroundColor
                val gradient = spec.backgroundGradient
                val hasFill = gradient != null || (bg != null && bg.a > 0)
                val borderW = (spec.borderWidthPx ?: 0f).coerceAtLeast(0f)
                val borderCol = spec.borderColor
                val hasVisibleBorder = borderW > 0f &&
                    borderCol != null &&
                    borderCol.a > 0 &&
                    spec.borderStyle != CssBorderStyle.NONE &&
                    spec.borderStyle != CssBorderStyle.HIDDEN
                val hasBackdropFilter = spec.hasBackdropFilter

                if (hasFill || hasVisibleBorder || hasBackdropFilter) {
                    var ancW = if (entry != null && entry.lastAppliedW > 0 && (entry.dwStyle and 0x00B00000L) == 0L) {
                        entry.lastAppliedW
                    } else {
                        -1
                    }
                    var ancH = if (entry != null && entry.lastAppliedH > 0 && (entry.dwStyle and 0x00B00000L) == 0L) {
                        entry.lastAppliedH
                    } else {
                        -1
                    }
                    if (ancW < 0 || ancH < 0) {
                        val rc = scratchDimsRc ?: nativeHeap.alloc<RECT>().also { scratchDimsRc = it }
                        if (GetClientRect(cur, rc.ptr) != 0) {
                            if (ancW < 0) ancW = (rc.right - rc.left).coerceAtLeast(0).takeIf { it > 0 } ?: (entry?.lastAppliedW ?: 0).coerceAtLeast(0)
                            if (ancH < 0) ancH = (rc.bottom - rc.top).coerceAtLeast(0).takeIf { it > 0 } ?: (entry?.lastAppliedH ?: 0).coerceAtLeast(0)
                        } else {
                            if (ancW < 0) ancW = (entry?.lastAppliedW ?: 0).coerceAtLeast(0)
                            if (ancH < 0) ancH = (entry?.lastAppliedH ?: 0).coerceAtLeast(0)
                        }
                    }
                    val radii = if (ancW > 0 && ancH > 0) {
                        resolveCornerRadii(entry, owner, spec, ancW, ancH)
                    } else {
                        ZERO_CORNER_RADII
                    }
                    val offX: Int
                    val offY: Int
                    if (exactLocal && entry != null && (entry.dwStyle and 0x00800000L) == 0L) {
                        offX = accX
                        offY = accY
                    } else {
                        var mappedX = 0
                        var mappedY = 0
                        memScoped {
                            val pt = alloc<POINT>()
                            pt.x = 0
                            pt.y = 0
                            MapWindowPoints(hwnd, cur, pt.ptr, 1u)
                            mappedX = pt.x
                            mappedY = pt.y
                        }
                        offX = mappedX
                        offY = mappedY
                    }
                    val borderBandPx = if (hasVisibleBorder) ceil(borderW + 0.5f).toInt() else 0
                    val rx1 = offX + childW
                    val ry1 = offY + childH
                    val intersectsCorner = rectIntersectsCorner(offX, offY, rx1, ry1, ancW, ancH, radii)
                    val intersectsBorder = rectIntersectsBorder(offX, offY, rx1, ry1, ancW, ancH, borderBandPx)
                    val intersectsEdgeBand = intersectsCorner || intersectsBorder
                    val childInsideAnc = offX >= 0 && offY >= 0 && rx1 <= ancW && ry1 <= ancH

                    if (gradient != null || hasBackdropFilter) {
                        hasGradientOrBackdrop = true
                    }
                    if (intersectsEdgeBand) {
                        intersectsCornerOrBorder = true
                    }

                    val approxRaw = when {
                        gradient != null -> sampleApproxGradientColor(gradient, ancW.toFloat(), ancH.toFloat())
                        bg != null && bg.a > 0 -> bg
                        else -> null
                    }
                    val approxEffA = if (approxRaw != null) {
                        (approxRaw.a * effOpacity).roundToInt().coerceIn(0, 255)
                    } else {
                        0
                    }

                    val isSolidOpaqueFill = gradient == null && !hasBackdropFilter && bg != null && approxEffA >= 255
                    val borderIsOpaqueOrAbsent = !hasVisibleBorder || ((borderCol!!.a * effOpacity).roundToInt() >= 255)
                    if (isSolidOpaqueFill && childInsideAnc && !intersectsCorner && (!intersectsBorder || borderIsOpaqueOrAbsent)) {
                        val opaqueBg = bg!!.copy(a = 255)
                        if (intersectsBorder) {
                            (layers ?: ArrayList<AncestorPaintLayer>(4).also { layers = it }).add(
                                AncestorPaintLayer(
                                    ancHwnd = cur,
                                    ancW = ancW,
                                    ancH = ancH,
                                    spec = spec,
                                    radii = radii,
                                    effOpacity = effOpacity,
                                    offX = offX,
                                    offY = offY,
                                    approxSolid = opaqueBg
                                )
                            )
                        }
                        baseColor = opaqueBg
                        break
                    }

                    val approxSolid = if (approxRaw != null && approxEffA > 0) approxRaw.copy(a = approxEffA) else null
                    (layers ?: ArrayList<AncestorPaintLayer>(4).also { layers = it }).add(
                        AncestorPaintLayer(
                            ancHwnd = cur,
                            ancW = ancW,
                            ancH = ancH,
                            spec = spec,
                            radii = radii,
                            effOpacity = effOpacity,
                            offX = offX,
                            offY = offY,
                            approxSolid = approxSolid
                        )
                    )
                }
            }

            val nextParent = entry?.parentHwnd ?: GetParent(cur)
            if (nextParent == null) {
                var resolvedTop = false
                val hostWin = Win32NativeWindowHost.resolveWindowForHwnd(cur)
                if (hostWin != null && Win32NativeWindowHost.hasCustomTitleBarForWindow(hostWin, cur)) {
                    val tbH = Win32NativeWindowHost.getMainWindowTitleBarHeight(hostWin)
                    val relTop = memScoped {
                        val pt = alloc<POINT>()
                        pt.x = 0
                        pt.y = 0
                        MapWindowPoints(hwnd, cur, pt.ptr, 1u)
                        pt.y
                    }
                    if (relTop in 0 until tbH) {
                        val pal = Win32DwmUxThemeBridge.resolveTitleBarPalette(
                            hwnd = cur,
                            isToolWindow = hostWin.isToolModalWindow,
                            kind = hostWin.titleBarKind,
                            isDark = isDark
                        )
                        if (!pal.useTransparentDwmBackdrop) {
                            val cr = pal.captionBgColor.toInt()
                            baseColor = RgbaColor(cr and 0xFF, (cr ushr 8) and 0xFF, (cr ushr 16) and 0xFF, 255)
                            resolvedTop = true
                        }
                    }
                }
                if (!resolvedTop) {
                    baseColor = Win32NativeWindowHost.resolveWindowBackdropColor(cur, isDark)
                }
                break
            }
            if (exactLocal) {
                if (entry != null &&
                    entry.lastAppliedX != Int.MIN_VALUE &&
                    entry.parentHwnd == nextParent &&
                    (entry.dwStyle and 0x00800000L /* WS_BORDER */) == 0L
                ) {
                    accX += entry.lastAppliedX
                    accY += entry.lastAppliedY
                } else {
                    exactLocal = false
                }
            }
            cur = nextParent
            hops++
        }

        var solid = baseColor
        val collectedLayers = layers
        if (collectedLayers != null) {
            for (idx in collectedLayers.indices.reversed()) {
                val approx = collectedLayers[idx].approxSolid ?: continue
                solid = srcOverRgba(approx, solid)
            }
        }

        val hasOverlappingSibling = backdropCaptureDepth == 0 && hasOverlappingLowerZSibling(hwnd, isDark)

        return AncestorChainResult(
            baseColor = baseColor,
            solidColor = solid,
            hasGradientOrBackdropFilter = hasGradientOrBackdrop,
            hasOverlappingSibling = hasOverlappingSibling,
            intersectsAncestorCornerOrBorder = intersectsCornerOrBorder,
            layers = collectedLayers ?: emptyList()
        )
    }

    private fun compositeAncestorLayerArgb(
        dstArgb: IntArray,
        capW: Int,
        capH: Int,
        startAncX: Int,
        startAncY: Int,
        layer: AncestorPaintLayer
    ) {
        val ancW = layer.ancW
        val ancH = layer.ancH
        if (ancW <= 0 || ancH <= 0) return

        val spec = layer.spec
        val radii = layer.radii
        val effOpacity = layer.effOpacity
        val ancWf = ancW.toFloat()
        val ancHf = ancH.toFloat()
        val hw = ancWf * 0.5f
        val hh = ancHf * 0.5f
        val uniform = radii.isUniform
        val rx = radii.maxRadius.coerceIn(0f, min(hw, hh))
        val checkCorner = !uniform || rx > 0.5f

        val gradient = spec.backgroundGradient
        val bgColor = spec.backgroundColor
        val hasSolidFill = gradient == null && bgColor != null && bgColor.a > 0

        val linearNorm = if (gradient is LinearGradient) GradientStopNormalizer.normalizeLinear(gradient, ancWf, ancHf) else null
        val radialNorm = if (gradient is RadialGradient) GradientStopNormalizer.normalizeRadial(gradient, ancWf, ancHf) else null
        val linDx = if (linearNorm != null) linearNorm.x2 - linearNorm.x1 else 0f
        val linDy = if (linearNorm != null) linearNorm.y2 - linearNorm.y1 else 0f
        val linInvLenSq = 1f / (linDx * linDx + linDy * linDy).coerceAtLeast(1e-4f)
        val radInvRx = if (radialNorm != null) 1f / radialNorm.radiusX.coerceAtLeast(1f) else 1f
        val radInvRy = if (radialNorm != null) 1f / radialNorm.radiusY.coerceAtLeast(1f) else 1f

        val borderW = (spec.borderWidthPx ?: 0f).coerceAtLeast(0f)
        val borderColor = spec.borderColor
        val hasVisibleBorder = borderW > 0f &&
            borderColor != null &&
            borderColor.a > 0 &&
            spec.borderStyle != CssBorderStyle.NONE &&
            spec.borderStyle != CssBorderStyle.HIDDEN

        val edgeSpan = ceil(rx + borderW + 2f).toInt()
        val canFlatInterior = uniform &&
            radii.chromiumFilletEarPx <= 0.5f &&
            linearNorm == null &&
            radialNorm == null &&
            ancW > edgeSpan * 2
        val flatSolidAlpha = if (hasSolidFill && bgColor != null) {
            (bgColor.a * effOpacity).roundToInt().coerceIn(0, 255)
        } else {
            0
        }
        val flatSolidWord = if (hasSolidFill && bgColor != null && flatSolidAlpha >= 255) {
            (0xFF shl 24) or (bgColor.r shl 16) or (bgColor.g shl 8) or bgColor.b
        } else {
            0
        }

        fun paintPixel(px: Int, py: Int, rowOff: Int, ay: Float, dyBox: Float) {
            val axInt = startAncX + px
            if (axInt < 0 || axInt >= ancW) return
            val ax = axInt + 0.5f

            val sd = if (!checkCorner) {
                max(abs(ax - hw) - hw, abs(ay - hh) - hh)
            } else if (uniform) {
                val dxBox = abs(ax - hw) - (hw - rx)
                roundedRectSignedDistance(dxBox, dyBox, rx)
            } else {
                chromiumActiveTabSignedDistance(ax, ay, ancWf, ancHf, radii)
            }

            val cov = (0.5f - sd).coerceIn(0f, 1f)
            val idx = rowOff + px
            if (cov > 0f) {
                val fc = when {
                    linearNorm != null -> {
                        val t = (((ax - linearNorm.x1) * linDx + (ay - linearNorm.y1) * linDy) * linInvLenSq).coerceIn(0f, 1f)
                        sampleStops(linearNorm.positions, linearNorm.colors, t)
                    }
                    radialNorm != null -> {
                        val nx = (ax - radialNorm.cx) * radInvRx
                        val ny = (ay - radialNorm.cy) * radInvRy
                        val t = sqrt(nx * nx + ny * ny).coerceIn(0f, 1f)
                        sampleStops(radialNorm.positions, radialNorm.colors, t)
                    }
                    hasSolidFill -> bgColor
                    else -> null
                }
                if (fc != null && fc.a > 0) {
                    val effA = (fc.a * effOpacity * cov).roundToInt().coerceIn(0, 255)
                    if (effA > 0) {
                        dstArgb[idx] = blendStraightOverArgb(fc.r, fc.g, fc.b, effA, dstArgb[idx])
                    }
                }
            }

            if (hasVisibleBorder && borderColor != null) {
                val outerCov = cov
                val innerCov = (sd + borderW + 0.5f).coerceIn(0f, 1f)
                val strokeCov = min(outerCov, innerCov)
                if (strokeCov > 0f) {
                    val bA = (borderColor.a * effOpacity * strokeCov).roundToInt().coerceIn(0, 255)
                    if (bA > 0) {
                        dstArgb[idx] = blendStraightOverArgb(borderColor.r, borderColor.g, borderColor.b, bA, dstArgb[idx])
                    }
                }
            }
        }

        for (py in 0 until capH) {
            val ayInt = startAncY + py
            if (ayInt < 0 || ayInt >= ancH) continue
            val ay = ayInt + 0.5f
            val dyBox = if (uniform && rx > 0.5f) abs(ay - hh) - (hh - rx) else 0f
            val rowOff = py * capW

            if (canFlatInterior && ayInt >= edgeSpan && ayInt < ancH - edgeSpan) {
                val intPxStart = max(0, edgeSpan - startAncX)
                val intPxEnd = min(capW, ancW - edgeSpan - startAncX)
                if (intPxStart < intPxEnd) {
                    for (px in 0 until intPxStart) {
                        paintPixel(px, py, rowOff, ay, dyBox)
                    }
                    if (flatSolidAlpha >= 255) {
                        dstArgb.fill(flatSolidWord, rowOff + intPxStart, rowOff + intPxEnd)
                    } else if (flatSolidAlpha > 0 && bgColor != null) {
                        for (px in intPxStart until intPxEnd) {
                            val idx = rowOff + px
                            dstArgb[idx] = blendStraightOverArgb(bgColor.r, bgColor.g, bgColor.b, flatSolidAlpha, dstArgb[idx])
                        }
                    }
                    for (px in intPxEnd until capW) {
                        paintPixel(px, py, rowOff, ay, dyBox)
                    }
                    continue
                }
            }

            for (px in 0 until capW) {
                paintPixel(px, py, rowOff, ay, dyBox)
            }
        }
    }

    /**
     * Captures the real backdrop behind [hwnd] at local region `[relX .. relX + capW, relY .. relY + capH]`:
     * 1. Fast path if hosted under [Win32LayeredStageHostHwnd] (samples live `zIndex = 0` stage pixels).
     * 2. Otherwise initializes from ancestor surfaces (including gradients, translucent layers, and
     *    rounded corner clips mapped into ancestor coordinates) and composites any visible lower-Z
     *    sibling `HWND`s in back-to-front order via `PrintWindow(..., PW_RENDERFULLCONTENT)`.
     */
    fun captureBackdropIntoBuffer(
        hwnd: HWND,
        relX: Int,
        relY: Int,
        capW: Int,
        capH: Int,
        dstArgb: IntArray,
        isDark: Boolean,
        includeLowerZSiblings: Boolean = true,
        fixOpaqueAlpha: Boolean = true
    ) {
        if (capW <= 0 || capH <= 0 || dstArgb.size < capW * capH) return

        // 1. Check LayeredContainer stage host fast-path first (zero recursion, real stage pixels)
        if (Win32LayeredStageHostHwnd.tryCopyBackdropForChild(hwnd, relX, relY, capW, capH, dstArgb, fixOpaqueAlpha = fixOpaqueAlpha)) {
            return
        }

        val chain = resolveAncestorBackdropChain(hwnd, isDark)
        val base = chain.baseColor
        val baseWord = (0xFF shl 24) or (base.r shl 16) or (base.g shl 8) or base.b
        dstArgb.fill(baseWord, 0, capW * capH)

        for (idx in chain.layers.indices.reversed()) {
            val layer = chain.layers[idx]
            compositeAncestorLayerArgb(
                dstArgb = dstArgb,
                capW = capW,
                capH = capH,
                startAncX = layer.offX + relX,
                startAncY = layer.offY + relY,
                layer = layer
            )
        }

        if (!includeLowerZSiblings || backdropCaptureDepth > 0) return
        val parent = GetParent(hwnd) ?: return

        backdropCaptureDepth++
        try {
            val capOriginParent = memScoped {
                val pt = alloc<POINT>()
                pt.x = relX
                pt.y = relY
                MapWindowPoints(hwnd, parent, pt.ptr, 1u)
                pt.x to pt.y
            }
            val capLeft = capOriginParent.first
            val capTop = capOriginParent.second
            val capRight = capLeft + capW
            val capBottom = capTop + capH

            // Collect siblings below hwnd in Z-order (GW_HWNDNEXT walks top->bottom in Win32 Z-order)
            val behindSiblings = ArrayList<HWND>()
            var cur = GetWindow(hwnd, GW_HWNDNEXT.toUInt())
            while (cur != null) {
                if (IsWindowVisible(cur) != 0) {
                    behindSiblings.add(cur)
                }
                cur = GetWindow(cur, GW_HWNDNEXT.toUInt())
            }
            if (behindSiblings.isEmpty()) return

            for (idx in behindSiblings.indices.reversed()) {
                val sib = behindSiblings[idx]
                val sibBox = memScoped {
                    val wr = alloc<RECT>()
                    GetWindowRect(sib, wr.ptr)
                    val pts = alloc<POINT>()
                    pts.x = wr.left
                    pts.y = wr.top
                    MapWindowPoints(null, parent, pts.ptr, 1u)
                    val sw = (wr.right - wr.left).coerceAtLeast(0)
                    val sh = (wr.bottom - wr.top).coerceAtLeast(0)
                    intArrayOf(pts.x, pts.y, pts.x + sw, pts.y + sh, sw, sh)
                }
                val sL = sibBox[0]
                val sT = sibBox[1]
                val sR = sibBox[2]
                val sB = sibBox[3]
                val sW = sibBox[4]
                val sH = sibBox[5]
                if (sW <= 0 || sH <= 0) continue
                val iL = max(capLeft, sL)
                val iT = max(capTop, sT)
                val iR = min(capRight, sR)
                val iB = min(capBottom, sB)
                if (iR <= iL || iB <= iT) continue

                val sibEntry = Win32ControlMessageRouter.resolveEntry(sib)
                if (isTransparentEmptySibling(sibEntry, isDark)) {
                    continue
                }

                val sibPixels = captureWindowPixelsIntoScratch(sib, sW, sH) ?: continue
                val sibStride = scratchSiblingW
                val copyW = iR - iL
                val rowBuf = obtainScratchSibCopyRow(copyW)
                val rowBytes = (copyW * 4).toULong()
                val srcXStart = iL - sL
                rowBuf.usePinned { rowPin ->
                    val rowPtr = rowPin.addressOf(0)
                    for (py in iT until iB) {
                        val srcRow = (py - sT) * sibStride
                        val dstRow = (py - capTop) * capW
                        memcpy(rowPtr, sibPixels + srcRow + srcXStart, rowBytes)
                        val dstBase = dstRow + (iL - capLeft)
                        for (dx in 0 until copyW) {
                            val src = rowBuf[dx]
                            val dstIdx = dstBase + dx
                            val sa = (src ushr 24) and 0xFF
                            if (sa >= 255) {
                                dstArgb[dstIdx] = src
                            } else if (sa > 0) {
                                // Scratch DIB from PrintWindow uses RGB directly (treat as opaque when alpha=0 or blend)
                                dstArgb[dstIdx] = blendPremulWordOver(src, dstArgb[dstIdx])
                            }
                        }
                    }
                }
            }
        } finally {
            backdropCaptureDepth--
        }
    }

    private fun compositeCenteredRgbaIcon(
        dstArgb: IntArray,
        dstW: Int,
        dstH: Int,
        icon: ImageBuffer,
        assumeDstOpaque: Boolean = false
    ) {
        val iw = icon.width
        val ih = icon.height
        val bytes = icon.bytes
        val ox = (dstW - iw) / 2
        val oy = (dstH - ih) / 2
        val syStart = max(0, -oy)
        val syEnd = min(ih, dstH - oy)
        val sxStart = max(0, -ox)
        val sxEnd = min(iw, dstW - ox)
        if (syStart >= syEnd || sxStart >= sxEnd) return
        for (sy in syStart until syEnd) {
            val dstRow = (oy + sy) * dstW
            val srcRow = sy * iw
            for (sx in sxStart until sxEnd) {
                val off = (srcRow + sx) * 4
                val sa = bytes[off + 3].toInt() and 0xFF
                if (sa <= 0) continue
                val sr = bytes[off].toInt() and 0xFF
                val sg = bytes[off + 1].toInt() and 0xFF
                val sb = bytes[off + 2].toInt() and 0xFF
                val idx = dstRow + ox + sx
                if (sa >= 255) {
                    dstArgb[idx] = (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
                } else {
                    val dstWord = dstArgb[idx]
                    if (assumeDstOpaque || (dstWord ushr 24) == 0xFF) {
                        val invA = 255 - sa
                        val rb = ((sr shl 16) or sb) * sa + (dstWord and 0x00FF00FF) * invA + 0x00800080
                        val rbOut = ((rb + ((rb ushr 8) and 0x00FF00FF)) ushr 8) and 0x00FF00FF
                        val g = sg * sa + ((dstWord ushr 8) and 0xFF) * invA + 128
                        val gOut = (g + (g ushr 8)) and 0xFF00
                        dstArgb[idx] = (0xFF shl 24) or rbOut or gOut
                    } else {
                        dstArgb[idx] = blendStraightOverArgb(sr, sg, sb, sa, dstWord)
                    }
                }
            }
        }
    }

    internal fun paintStageOverlayTextBackdrop(
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int,
        isDark: Boolean
    ): Boolean {
        if (width <= 0 || height <= 0) return false
        ensureAncestorCacheValid(isDark)
        val hwndKey = hwnd.toLong()
        val ancestorBgs = cachedStageTextAncestorBgsByHwnd[hwndKey] ?: run {
            val collected = ArrayList<RgbaColor>(4)
            var cur: HWND? = GetParent(hwnd)
            var hops = 0
            while (cur != null && hops < 16) {
                val entry = Win32ControlMessageRouter.resolveEntry(cur)
                if (entry?.actualWin32ClassName == "GenericUILayeredStageHostW" ||
                    Win32LayeredStageHostHwnd.isStageHostHwnd(cur)
                ) {
                    break
                }
                val bg = resolveEffectiveAncestorSpec(entry, isDark)?.backgroundColor
                if (bg != null && bg.a > 0) {
                    val effOpacity = (entry?.effectiveOpacity ?: 1f).coerceIn(0f, 1f)
                    val effA = (bg.a * effOpacity).roundToInt().coerceIn(0, 255)
                    if (effA > 0) {
                        collected.add(bg.copy(a = effA))
                        if (effA >= 255) break
                    }
                }
                cur = GetParent(cur)
                hops++
            }
            val frozen: List<RgbaColor> = if (collected.isEmpty()) emptyList() else collected
            cachedStageTextAncestorBgsByHwnd[hwndKey] = frozen
            frozen
        }
        if (ancestorBgs.isEmpty() &&
            Win32LayeredStageHostHwnd.tryBlitBackdropToHdc(hwnd, hdc, 0, 0, width, height)
        ) {
            return true
        }
        val total = width * height
        val pixels = obtainScratchStagePixels(total)
        if (!Win32LayeredStageHostHwnd.tryCopyBackdropForChild(hwnd, 0, 0, width, height, pixels, fixOpaqueAlpha = false)) {
            return false
        }
        for (idx in ancestorBgs.indices.reversed()) {
            val bg = ancestorBgs[idx]
            if (bg.a >= 255) {
                val solidWord = (0xFF shl 24) or (bg.r shl 16) or (bg.g shl 8) or bg.b
                pixels.fill(solidWord, 0, total)
            } else {
                blendRowStraightOverArgb(pixels, 0, total, bg.r, bg.g, bg.b, bg.a, assumeDstOpaque = true)
            }
        }
        blitArgbArrayToHdc(hdc, width, height, pixels, premultiplied = true)
        return true
    }

    private fun tryPaintSolidGdiAncestorBackdrop(
        hwnd: HWND,
        hdc: HDC,
        chain: AncestorChainResult,
        isDark: Boolean,
        dl: Int,
        dt: Int,
        dr: Int,
        db: Int
    ): Boolean {
        if (chain.hasGradientOrBackdropFilter || chain.hasOverlappingSibling) return false
        if (isInTransparentDwmTitleBar(hwnd, isDark)) return false
        for (idx in chain.layers.indices) {
            val layer = chain.layers[idx]
            if (layer.effOpacity < 0.996f) return false
            if (!layer.radii.isUniform) return false
            val spec = layer.spec
            if (spec.backgroundGradient != null || spec.hasBackdropFilter) return false
            val bg = spec.backgroundColor
            if (bg != null && bg.a in 1..254) return false
            val borderW = (spec.borderWidthPx ?: 0f).coerceAtLeast(0f)
            val borderCol = spec.borderColor
            val hasVisibleBorder = borderW > 0f &&
                borderCol != null &&
                borderCol.a > 0 &&
                spec.borderStyle != CssBorderStyle.NONE &&
                spec.borderStyle != CssBorderStyle.HIDDEN
            if (hasVisibleBorder) {
                if ((spec.borderStyle != null && spec.borderStyle != CssBorderStyle.SOLID) ||
                    borderCol!!.a < 255
                ) {
                    return false
                }
            }
        }
        for (idx in chain.layers.indices) {
            val layer = chain.layers[idx]
            val bg = layer.spec.backgroundColor
            if (bg != null && bg.a >= 255 && layer.ancW > 0 && layer.ancH > 0) {
                val lx0 = -layer.offX
                val ly0 = -layer.offY
                val lx1 = lx0 + layer.ancW
                val ly1 = ly0 + layer.ancH
                val borderW = (layer.spec.borderWidthPx ?: 0f).coerceAtLeast(0f)
                val borderCol = layer.spec.borderColor
                val hasVisibleBorder = borderW > 0f &&
                    borderCol != null &&
                    borderCol.a > 0 &&
                    layer.spec.borderStyle != CssBorderStyle.NONE &&
                    layer.spec.borderStyle != CssBorderStyle.HIDDEN
                val radiusPx = layer.radii.maxRadius.coerceIn(0f, min(layer.ancW, layer.ancH) * 0.5f)
                val edgeBand = max(
                    if (hasVisibleBorder) ceil(borderW + 0.5f).toInt() else 0,
                    if (radiusPx > 0.5f) ceil(radiusPx).toInt() + 1 else 0
                )
                if (dl >= lx0 + edgeBand &&
                    dt >= ly0 + edgeBand &&
                    dr <= lx1 - edgeBand &&
                    db <= ly1 - edgeBand
                ) {
                    val interiorBrush = obtainSolidBrush(bg) ?: return false
                    memScoped {
                        val dirtyRc = alloc<RECT>()
                        dirtyRc.left = dl
                        dirtyRc.top = dt
                        dirtyRc.right = dr
                        dirtyRc.bottom = db
                        FillRect(hdc, dirtyRc.ptr, interiorBrush)
                    }
                    return true
                }
            }
        }
        val baseBrush = obtainSolidBrush(chain.baseColor) ?: return false
        val savedDc = SaveDC(hdc)
        return try {
            IntersectClipRect(hdc, dl, dt, dr, db)
            memScoped {
                val dirtyRc = alloc<RECT>()
                dirtyRc.left = dl
                dirtyRc.top = dt
                dirtyRc.right = dr
                dirtyRc.bottom = db
                FillRect(hdc, dirtyRc.ptr, baseBrush)

                val stripRc = alloc<RECT>()
                for (idx in chain.layers.indices.reversed()) {
                    val layer = chain.layers[idx]
                    val ancW = layer.ancW
                    val ancH = layer.ancH
                    if (ancW <= 0 || ancH <= 0) continue
                    val lx0 = -layer.offX
                    val ly0 = -layer.offY
                    val lx1 = lx0 + ancW
                    val ly1 = ly0 + ancH
                    if (lx1 <= dl || lx0 >= dr || ly1 <= dt || ly0 >= db) continue

                    val spec = layer.spec
                    val bg = spec.backgroundColor
                    val hasOpaqueFill = bg != null && bg.a >= 255
                    val borderW = (spec.borderWidthPx ?: 0f).coerceAtLeast(0f)
                    val borderCol = spec.borderColor
                    val hasVisibleBorder = borderW > 0f &&
                        borderCol != null &&
                        borderCol.a > 0 &&
                        spec.borderStyle != CssBorderStyle.NONE &&
                        spec.borderStyle != CssBorderStyle.HIDDEN
                    if (!hasOpaqueFill && !hasVisibleBorder) continue

                    val radiusPx = layer.radii.maxRadius.coerceIn(0f, min(ancW, ancH) * 0.5f)
                    if (hasOpaqueFill) {
                        val edgeBand = max(
                            if (hasVisibleBorder) ceil(borderW + 0.5f).toInt() else 0,
                            if (radiusPx > 0.5f) ceil(radiusPx).toInt() + 1 else 0
                        )
                        if (dl >= lx0 + edgeBand &&
                            dt >= ly0 + edgeBand &&
                            dr <= lx1 - edgeBand &&
                            db <= ly1 - edgeBand
                        ) {
                            val interiorBrush = obtainSolidBrush(bg!!) ?: return false
                            FillRect(hdc, dirtyRc.ptr, interiorBrush)
                            continue
                        }
                    }

                    val cornerSpan = min(ceil(radiusPx).toInt() + 2, (min(ancW, ancH) + 1) / 2).coerceAtLeast(1)
                    val inStraightMiddle = radiusPx > 0.5f &&
                        hasOpaqueFill &&
                        dt >= ly0 + cornerSpan &&
                        db <= ly1 - cornerSpan

                    if (radiusPx <= 0.5f || inStraightMiddle) {
                        val bw = if (hasVisibleBorder) borderW.roundToInt().coerceIn(1, max(1, min(ancW, ancH) / 2)) else 0
                        if (hasOpaqueFill) {
                            val fillBrush = obtainSolidBrush(bg!!) ?: return false
                            stripRc.left = max(dl, lx0 + if (inStraightMiddle) bw else 0)
                            stripRc.top = max(dt, ly0)
                            stripRc.right = min(dr, lx1 - if (inStraightMiddle) bw else 0)
                            stripRc.bottom = min(db, ly1)
                            if (stripRc.right > stripRc.left && stripRc.bottom > stripRc.top) {
                                FillRect(hdc, stripRc.ptr, fillBrush)
                            }
                        }
                        if (hasVisibleBorder) {
                            val borderBrush = obtainSolidBrush(borderCol!!) ?: return false
                            val il = max(dl, lx0)
                            val ir = min(dr, lx1)
                            if (!inStraightMiddle && ir > il) {
                                val topT = max(dt, ly0)
                                val topB = min(db, ly0 + bw)
                                if (topB > topT) {
                                    stripRc.left = il; stripRc.top = topT; stripRc.right = ir; stripRc.bottom = topB
                                    FillRect(hdc, stripRc.ptr, borderBrush)
                                }
                                val botT = max(dt, ly1 - bw)
                                val botB = min(db, ly1)
                                if (botB > botT && ancH > bw) {
                                    stripRc.left = il; stripRc.top = botT; stripRc.right = ir; stripRc.bottom = botB
                                    FillRect(hdc, stripRc.ptr, borderBrush)
                                }
                            }
                            val midT = if (inStraightMiddle) dt else max(dt, ly0 + bw)
                            val midB = if (inStraightMiddle) db else min(db, ly1 - bw)
                            if (midB > midT) {
                                val leftL = max(dl, lx0)
                                val leftR = min(dr, lx0 + bw)
                                if (leftR > leftL) {
                                    stripRc.left = leftL; stripRc.top = midT; stripRc.right = leftR; stripRc.bottom = midB
                                    FillRect(hdc, stripRc.ptr, borderBrush)
                                }
                                val rightL = max(dl, lx1 - bw)
                                val rightR = min(dr, lx1)
                                if (rightR > rightL && ancW > bw) {
                                    stripRc.left = rightL; stripRc.top = midT; stripRc.right = rightR; stripRc.bottom = midB
                                    FillRect(hdc, stripRc.ptr, borderBrush)
                                }
                            }
                        }
                    } else {
                        val fillBrush = if (hasOpaqueFill) {
                            obtainSolidBrush(bg!!) ?: return false
                        } else {
                            GetStockObject(NULL_BRUSH)?.reinterpret<HBRUSH__>() ?: return false
                        }
                        val bw = if (hasVisibleBorder) borderW.roundToInt().coerceIn(1, max(1, min(ancW, ancH) / 2)) else 1
                        val penColor = if (hasVisibleBorder) borderCol!! else bg!!
                        val pen = obtainSolidPen(bw, penColor, insideFrame = hasVisibleBorder && bw > 1) ?: return false
                        val diam = (radiusPx * 2f).roundToInt().coerceIn(2, min(ancW, ancH).coerceAtLeast(2))
                        val oldBrush = SelectObject(hdc, fillBrush)
                        val oldPen = SelectObject(hdc, pen)
                        try {
                            RoundRect(hdc, lx0, ly0, lx1, ly1, diam, diam)
                        } finally {
                            if (oldPen != null) SelectObject(hdc, oldPen)
                            if (oldBrush != null) SelectObject(hdc, oldBrush)
                        }
                    }
                }
            }
            true
        } finally {
            if (savedDc != 0) RestoreDC(hdc, savedDc)
        }
    }

    fun fillSolidParentBackdrop(
        hwnd: HWND,
        hdc: HDC,
        width: Int,
        height: Int,
        isDark: Boolean,
        dirtyLeft: Int = 0,
        dirtyTop: Int = 0,
        dirtyRight: Int = width,
        dirtyBottom: Int = height
    ) {
        if (width <= 0 || height <= 0) return
        val dl = dirtyLeft.coerceIn(0, width)
        val dt = dirtyTop.coerceIn(0, height)
        val dr = dirtyRight.coerceIn(dl, width)
        val db = dirtyBottom.coerceIn(dt, height)
        if (dr <= dl || db <= dt) return
        if (backdropCaptureDepth == 0 && Win32LayeredStageHostHwnd.hasAnyStageHosts()) {
            val cw = dr - dl
            val ch = db - dt
            if (Win32LayeredStageHostHwnd.tryBlitBackdropToHdc(hwnd, hdc, dl, dt, cw, ch)) {
                return
            }
            val stagePixels = obtainScratchStagePixels(cw * ch)
            if (Win32LayeredStageHostHwnd.tryCopyBackdropForChild(hwnd, dl, dt, cw, ch, stagePixels)) {
                blitArgbArrayToHdc(hdc, cw, ch, stagePixels, premultiplied = true, dstX = dl, dstY = dt)
                return
            }
        }
        val plan = resolveAncestorBackdropPlan(hwnd, isDark)
        if (backdropCaptureDepth == 0 && plan.needsCompositedBackdrop) {
            val chain = resolveAncestorBackdropChain(hwnd, isDark)
            if (tryPaintSolidGdiAncestorBackdrop(hwnd, hdc, chain, isDark, dl, dt, dr, db)) {
                return
            }
            val cw = dr - dl
            val ch = db - dt
            val compPixels = obtainScratchStagePixels(cw * ch)
            captureBackdropIntoBuffer(
                hwnd = hwnd,
                relX = dl,
                relY = dt,
                capW = cw,
                capH = ch,
                dstArgb = compPixels,
                isDark = isDark,
                includeLowerZSiblings = plan.hasOverlappingSibling
            )
            blitArgbArrayToHdc(hdc, cw, ch, compPixels, premultiplied = false, dstX = dl, dstY = dt)
            return
        }
        val inTransparentDwm = isInTransparentDwmTitleBar(hwnd, isDark)
        val bg = plan.solidColor
        val brush = if (!inTransparentDwm) obtainSolidBrush(bg) else null
        if (brush != null) {
            val rc = scratchFillRc ?: nativeHeap.alloc<RECT>().also { scratchFillRc = it }
            rc.left = dl
            rc.top = dt
            rc.right = dr
            rc.bottom = db
            FillRect(hdc, rc.ptr, brush)
            return
        }
        // In transparent DWM titlebars (Vista/7 Aero glass / Win8), avoid GDI FillRect (alpha=0)
        // and write explicit alpha via 32-bpp DIB so DWM doesn't double-expose child backgrounds.
        val word = ((0xFF shl 24) or (bg.r shl 16) or (bg.g shl 8) or bg.b).toUInt()
        val dib = ensureSurfaceDib(hdc, width, height) ?: return
        val dibStride = reusableSurfaceW
        val dibDc = reusableSurfaceDc ?: return
        for (py in dt until db) {
            val rowOff = py * dibStride
            for (px in dl until dr) {
                dib[rowOff + px] = word
            }
        }
        GdiFlush()
        BitBlt(hdc, dl, dt, dr - dl, db - dt, dibDc, dl, dt, SRCCOPY)
    }

    internal fun resolveEffectiveEditBackdropColor(
        hwnd: HWND,
        spec: StyledVisualSpec,
        isDark: Boolean
    ): RgbaColor {
        val parentBg = resolveAncestorBackgroundColor(hwnd, isDark)
        val gradient = spec.backgroundGradient
        val sampleColor: RgbaColor? = when (gradient) {
            is LinearGradient -> {
                val norm = GradientStopNormalizer.normalizeLinear(gradient, 100f, 32f)
                sampleStops(norm.positions, norm.colors, 0.5f)
            }
            is RadialGradient -> {
                val norm = GradientStopNormalizer.normalizeRadial(gradient, 100f, 32f)
                sampleStops(norm.positions, norm.colors, 0.5f)
            }
            else -> spec.backgroundColor
        }
        val fg = sampleColor ?: return if (isDark) RgbaColor(34, 34, 40) else RgbaColor(255, 255, 255)
        if (fg.a >= 255) return fg
        if (fg.a <= 0) return parentBg
        val invA = 255 - fg.a
        return RgbaColor(
            r = ((fg.r * fg.a + parentBg.r * invA + 127) / 255).coerceIn(0, 255),
            g = ((fg.g * fg.a + parentBg.g * invA + 127) / 255).coerceIn(0, 255),
            b = ((fg.b * fg.a + parentBg.b * invA + 127) / 255).coerceIn(0, 255),
            a = 255
        )
    }

    internal fun isInTransparentDwmTitleBar(hwnd: HWND, isDark: Boolean): Boolean {
        val gen = Win32DwmUxThemeBridge.detectVisualStyleGeneration()
        if (gen != Win32VisualStyleGeneration.VISTA_7_AERO_GLASS &&
            gen != Win32VisualStyleGeneration.WIN8_AERO
        ) {
            return false
        }
        ensureAncestorCacheValid(isDark)
        val key = hwnd.toLong()
        cachedInTransparentDwmByHwnd[key]?.let { return it }

        var cur: HWND? = GetParent(hwnd)
        var inTransparent = false
        while (cur != null) {
            val nextParent = GetParent(cur)
            if (nextParent == null) {
                val hostWin = Win32NativeWindowHost.resolveWindowForHwnd(cur)
                if (hostWin != null && Win32NativeWindowHost.hasCustomTitleBarForWindow(hostWin, cur)) {
                    val tbH = Win32NativeWindowHost.getMainWindowTitleBarHeight(hostWin)
                    val relTop = memScoped {
                        val pt = alloc<POINT>()
                        pt.x = 0
                        pt.y = 0
                        MapWindowPoints(hwnd, cur, pt.ptr, 1u)
                        pt.y
                    }
                    if (relTop in 0 until tbH) {
                        val pal = Win32DwmUxThemeBridge.resolveTitleBarPalette(
                            hwnd = cur,
                            isToolWindow = hostWin.isToolModalWindow,
                            kind = hostWin.titleBarKind,
                            isDark = isDark
                        )
                        inTransparent = pal.useTransparentDwmBackdrop
                    }
                }
            }
            cur = nextParent
        }
        cachedInTransparentDwmByHwnd[key] = inTransparent
        return inTransparent
    }

    private fun resolveAncestorBackdropChain(hwnd: HWND, isDark: Boolean): AncestorChainResult {
        ensureAncestorCacheValid(isDark)
        val key = hwnd.toLong()
        cachedBackdropChainByHwnd[key]?.let { return it }

        val chain = collectAncestorBackdropChain(hwnd, isDark)
        cachedBackdropChainByHwnd[key] = chain
        if (!cachedBackdropPlanByHwnd.containsKey(key)) {
            val plan = Win32AncestorBackdropPlan(
                solidColor = chain.solidColor,
                hasGradientOrBackdropFilter = chain.hasGradientOrBackdropFilter,
                hasOverlappingSibling = chain.hasOverlappingSibling,
                intersectsAncestorCornerOrBorder = chain.intersectsAncestorCornerOrBorder
            )
            cachedBackdropPlanByHwnd[key] = plan
            cachedAncestorBgByHwnd[key] = plan.solidColor
        }
        return chain
    }

    internal fun resolveAncestorBackdropPlan(hwnd: HWND, isDark: Boolean): Win32AncestorBackdropPlan {
        ensureAncestorCacheValid(isDark)
        val key = hwnd.toLong()
        cachedBackdropPlanByHwnd[key]?.let { return it }

        val chain = resolveAncestorBackdropChain(hwnd, isDark)
        return cachedBackdropPlanByHwnd[key] ?: Win32AncestorBackdropPlan(
            solidColor = chain.solidColor,
            hasGradientOrBackdropFilter = chain.hasGradientOrBackdropFilter,
            hasOverlappingSibling = chain.hasOverlappingSibling,
            intersectsAncestorCornerOrBorder = chain.intersectsAncestorCornerOrBorder
        ).also {
            cachedBackdropPlanByHwnd[key] = it
            cachedAncestorBgByHwnd[key] = it.solidColor
        }
    }

    internal fun resolveAncestorBackgroundColor(hwnd: HWND, isDark: Boolean): RgbaColor {
        ensureAncestorCacheValid(isDark)
        val key = hwnd.toLong()
        cachedAncestorBgByHwnd[key]?.let { return it }
        return resolveAncestorBackdropPlan(hwnd, isDark).solidColor
    }

    internal fun hasNonSolidSurfaceBackdrop(hwnd: HWND, isDark: Boolean): Boolean =
        resolveAncestorBackdropPlan(hwnd, isDark).hasNonSolidSurfaceBackdrop

    internal fun hasNonSolidAncestorBackdrop(hwnd: HWND, isDark: Boolean): Boolean =
        resolveAncestorBackdropPlan(hwnd, isDark).needsCompositedBackdrop

    internal fun resolveStyledSpecFromOwner(owner: DesktopBaseNativeImpl<*>): StyledVisualSpec {
        val eff = owner.resolveEffectiveStyle()
        if (!owner.acceptsAestheticSkinStyles()) {
            return StyledVisualSpec(
                textColor = if (owner.acceptsTypographyStyles()) owner.getEffectiveTextColor() else null,
                opacity = eff?.opacity
            )
        }
        val needsCtx = eff != null &&
            (eff.borderWidth?.top != null || eff.borderRadius?.topLeft != null || eff.focusRingWidth != null)
        val ctx = if (needsCtx) {
            CssResolveContext(
                densityScale = Win32OverflowScrollController.resolveDensityScale(
                    (owner.nativeWidget as? Win32HwndHandle)?.hwnd
                )
            )
        } else {
            null
        }
        return StyledVisualSpec(
            backgroundColor = owner.getEffectiveBackgroundColor(),
            backgroundGradient = owner.getEffectiveBackgroundGradient(),
            textColor = owner.getEffectiveTextColor(),
            borderColor = eff?.borderColor,
            borderWidthPx = if (ctx != null) eff?.borderWidth?.top?.resolvePx(ctx) else null,
            borderRadiusPx = if (ctx != null) eff?.borderRadius?.topLeft?.resolvePx(ctx) else null,
            opacity = eff?.opacity,
            focusRingColor = eff?.focusRingColor,
            focusRingWidthPx = if (ctx != null) eff?.focusRingWidth?.resolvePx(ctx) else null,
            backdropFilter = eff?.backdropFilter,
            filter = eff?.filter
        )
    }

    private fun resolveTextColorForSpec(
        entry: Win32HwndHandle,
        owner: DesktopBaseNativeImpl<*>,
        spec: StyledVisualSpec,
        resolvedClass: String,
        isDark: Boolean
    ): RgbaColor? {
        if (spec.textColor != null) return spec.textColor
        if (resolvedClass == "Button" && owner is DesktopButtonNativeImpl<*>) {
            val t = owner.getStyleSnapshot().type ?: BootstrapType.NONE
            return BootstrapColorPalette.resolveForegroundOn(t, isDark)
        }
        return owner.getEffectiveTextColor()
    }

    internal fun computeButtonDisplayLabel(button: DesktopButtonNativeImpl<*>): String {
        val text = button.getText()
        if (button.getIconResource() != null) return text
        val icon = button.getIcon()?.trim()
        return when {
            !icon.isNullOrBlank() && icon.length <= 2 && text.isBlank() -> icon
            !icon.isNullOrBlank() && icon.length <= 2 -> "$icon $text"
            else -> text
        }
    }

    private fun buildButtonLabel(button: DesktopButtonNativeImpl<*>): String =
        computeButtonDisplayLabel(button)

    private fun drawTextIntoPremulSurfaceDib(
        dibDc: HDC,
        pixelsPtr: CPointer<UIntVar>,
        stride: Int,
        width: Int,
        height: Int,
        text: String,
        textColor: RgbaColor,
        fontHandle: HFONT?,
        alignLeft: Boolean
    ) {
        val count = width * height
        if (count <= 0) return
        // Snapshot current pixels before GDI DrawTextW writes opaque RGB values with alpha=0
        val beforeWords = obtainScratchTextBeforeWords(count)
        val afterWords = obtainScratchTextAfterWords(count)
        beforeWords.usePinned { beforePin ->
            val beforePtr = beforePin.addressOf(0)
            afterWords.usePinned { afterPin ->
                val afterPtr = afterPin.addressOf(0)
                if (stride == width) {
                    memcpy(beforePtr, pixelsPtr, (count * 4).toULong())
                } else {
                    val rowBytes = (width * 4).toULong()
                    for (py in 0 until height) {
                        memcpy(beforePtr + py * width, pixelsPtr + py * stride, rowBytes)
                    }
                }
                for (i in 0 until count) {
                    // Ensure alpha byte sentinel = 0xFF temporarily so we detect GDI rasterized texels cleanly
                    afterWords[i] = (beforeWords[i] and 0x00FFFFFF) or 0xFF000000.toInt()
                }
                if (stride == width) {
                    memcpy(pixelsPtr, afterPtr, (count * 4).toULong())
                } else {
                    val rowBytes = (width * 4).toULong()
                    for (py in 0 until height) {
                        memcpy(pixelsPtr + py * stride, afterPtr + py * width, rowBytes)
                    }
                }
            }
        }

        val oldFont = if (fontHandle != null) SelectObject(dibDc, fontHandle) else null
        val prevBk = SetBkMode(dibDc, TRANSPARENT)
        val colorRef = (textColor.r or (textColor.g shl 8) or (textColor.b shl 16)).toUInt()
        SetTextColor(dibDc, colorRef)
        memScoped {
            val rc = alloc<RECT>()
            rc.left = if (alignLeft) 8 else 4
            rc.top = 0
            rc.right = (width - if (alignLeft) 8 else 4).coerceAtLeast(rc.left + 1)
            rc.bottom = height
            val alignFlag = if (alignLeft) DT_LEFT else DT_CENTER
            val flags = (DT_SINGLELINE or DT_VCENTER or alignFlag or DT_END_ELLIPSIS or DT_NOPREFIX).toUInt()
            DrawTextW(dibDc, text, -1, rc.ptr, flags)
        }
        if (prevBk != 0) SetBkMode(dibDc, prevBk)
        if (oldFont != null) SelectObject(dibDc, oldFont)
        GdiFlush()

        afterWords.usePinned { afterPin ->
            val afterPtr = afterPin.addressOf(0)
            if (stride == width) {
                memcpy(afterPtr, pixelsPtr, (count * 4).toULong())
            } else {
                val rowBytes = (width * 4).toULong()
                for (py in 0 until height) {
                    memcpy(afterPtr + py * width, pixelsPtr + py * stride, rowBytes)
                }
            }
            for (i in 0 until count) {
                val drawn = afterWords[i]
                val gdiAlphaByte = (drawn ushr 24) and 0xFF
                val orig = beforeWords[i]
                if (gdiAlphaByte == 0xFF) {
                    // Pixel untouched by GDI DrawTextW -> restore exact premul RGBA
                    afterWords[i] = orig
                } else {
                    // GDI cleared alpha byte on touched texels -> extract final premul RGB safely
                    val origA = (orig ushr 24) and 0xFF
                    val dr = (drawn ushr 16) and 0xFF
                    val dg = (drawn ushr 8) and 0xFF
                    val db = drawn and 0xFF
                    val outA = max(origA, textColor.a).coerceIn(0, 255)
                    afterWords[i] = (outA shl 24) or (dr shl 16) or (dg shl 8) or db
                }
            }
            if (stride == width) {
                memcpy(pixelsPtr, afterPtr, (count * 4).toULong())
            } else {
                val rowBytes = (width * 4).toULong()
                for (py in 0 until height) {
                    memcpy(pixelsPtr + py * stride, afterPtr + py * width, rowBytes)
                }
            }
        }
    }

    private fun fillRoundedSolidArgb(
        pixels: IntArray,
        w: Int,
        h: Int,
        color: RgbaColor,
        radiusPx: Float,
        assumeDstOpaque: Boolean = false
    ) {
        val sr = color.r
        val sg = color.g
        val sb = color.b
        val sa = color.a
        if (sa <= 0 || w <= 0 || h <= 0) return

        val solidWord = (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
        val checkR = radiusPx > 0.5f
        if (!checkR) {
            blendRowStraightOverArgb(pixels, 0, w * h, sr, sg, sb, sa, assumeDstOpaque)
            return
        }

        val hw = w * 0.5f
        val hh = h * 0.5f
        val rx = radiusPx.coerceIn(0f, min(hw, hh))
        val cornerSpan = min(ceil(rx + 1.5f).toInt(), (min(w, h) + 1) / 2)
        val halfH = (h + 1) / 2
        val topEndY = min(cornerSpan, halfH)
        val bottomStartY = max(topEndY, h - topEndY)
        val halfX = (w + 1) / 2
        val limitX = min(cornerSpan + 1, halfX)

        val outerR = rx + 0.5f
        val outerRSq = outerR * outerR
        val innerR = rx - 0.5f
        val innerRSq = if (innerR > 0f) innerR * innerR else -1f
        val centerXEdge = hw - rx
        val centerYEdge = hh - rx

        for (py in topEndY until bottomStartY) {
            val rowOff = py * w
            blendRowStraightOverArgb(pixels, rowOff, rowOff + w, sr, sg, sb, sa, assumeDstOpaque)
        }

        for (py in 0 until topEndY) {
            val mirrorPy = h - 1 - py
            val hasMirrorY = mirrorPy != py && mirrorPy >= bottomStartY
            val topRowOff = py * w
            val botRowOff = mirrorPy * w
            val dy = (hh - (py + 0.5f)) - centerYEdge
            if (dy <= 0f) {
                blendRowStraightOverArgb(pixels, topRowOff, topRowOff + w, sr, sg, sb, sa, assumeDstOpaque)
                if (hasMirrorY) {
                    blendRowStraightOverArgb(pixels, botRowOff, botRowOff + w, sr, sg, sb, sa, assumeDstOpaque)
                }
                continue
            }
            for (px in 0 until limitX) {
                val dx = (hw - (px + 0.5f)) - centerXEdge
                if (dx <= 0f) {
                    val spanEnd = w - px
                    blendRowStraightOverArgb(pixels, topRowOff + px, topRowOff + spanEnd, sr, sg, sb, sa, assumeDstOpaque)
                    if (hasMirrorY) {
                        blendRowStraightOverArgb(pixels, botRowOff + px, botRowOff + spanEnd, sr, sg, sb, sa, assumeDstOpaque)
                    }
                    break
                }
                val distSq = dx * dx + dy * dy
                if (distSq >= outerRSq) continue
                if (innerRSq >= 0f && distSq <= innerRSq) {
                    val spanEnd = w - px
                    blendRowStraightOverArgb(pixels, topRowOff + px, topRowOff + spanEnd, sr, sg, sb, sa, assumeDstOpaque)
                    if (hasMirrorY) {
                        blendRowStraightOverArgb(pixels, botRowOff + px, botRowOff + spanEnd, sr, sg, sb, sa, assumeDstOpaque)
                    }
                    break
                }
                val cov = (outerR - sqrt(distSq)).coerceIn(0f, 1f)
                val effA = (sa * cov).roundToInt().coerceIn(0, 255)
                if (effA <= 0) continue
                val mirrorPx = w - 1 - px
                val hasMirrorX = mirrorPx != px
                if (effA >= 255) {
                    pixels[topRowOff + px] = solidWord
                    if (hasMirrorX) pixels[topRowOff + mirrorPx] = solidWord
                    if (hasMirrorY) {
                        pixels[botRowOff + px] = solidWord
                        if (hasMirrorX) pixels[botRowOff + mirrorPx] = solidWord
                    }
                } else {
                    pixels[topRowOff + px] = blendStraightOverArgb(sr, sg, sb, effA, pixels[topRowOff + px])
                    if (hasMirrorX) {
                        pixels[topRowOff + mirrorPx] = blendStraightOverArgb(sr, sg, sb, effA, pixels[topRowOff + mirrorPx])
                    }
                    if (hasMirrorY) {
                        pixels[botRowOff + px] = blendStraightOverArgb(sr, sg, sb, effA, pixels[botRowOff + px])
                        if (hasMirrorX) {
                            pixels[botRowOff + mirrorPx] = blendStraightOverArgb(sr, sg, sb, effA, pixels[botRowOff + mirrorPx])
                        }
                    }
                }
            }
        }
    }

    private fun populateGradientLut(positions: FloatArray, colors: Array<RgbaColor>, lut: IntArray): Boolean {
        var allOpaque = true
        if (colors.isEmpty()) {
            lut.fill(0)
            return false
        }
        if (colors.size == 1) {
            val c = colors[0]
            val a = c.a.coerceIn(0, 255)
            lut.fill((a shl 24) or (c.r shl 16) or (c.g shl 8) or c.b)
            return a >= 255
        }
        val lastIdx = colors.size - 1
        var seg = 0
        for (i in 0 until 256) {
            val t = i / 255f
            while (seg < lastIdx - 1 && t > positions[seg + 1]) {
                seg++
            }
            val p0 = positions[seg]
            val p1 = positions[seg + 1]
            val c0 = colors[seg]
            val c1 = colors[seg + 1]
            val word = when {
                t <= p0 -> {
                    val a = c0.a.coerceIn(0, 255)
                    if (a < 255) allOpaque = false
                    (a shl 24) or (c0.r shl 16) or (c0.g shl 8) or c0.b
                }
                t >= p1 -> {
                    val a = c1.a.coerceIn(0, 255)
                    if (a < 255) allOpaque = false
                    (a shl 24) or (c1.r shl 16) or (c1.g shl 8) or c1.b
                }
                else -> {
                    val span = (p1 - p0).coerceAtLeast(1e-4f)
                    val f = ((t - p0) / span).coerceIn(0f, 1f)
                    val r = (c0.r + (c1.r - c0.r) * f).roundToInt().coerceIn(0, 255)
                    val g = (c0.g + (c1.g - c0.g) * f).roundToInt().coerceIn(0, 255)
                    val b = (c0.b + (c1.b - c0.b) * f).roundToInt().coerceIn(0, 255)
                    val a = (c0.a + (c1.a - c0.a) * f).roundToInt().coerceIn(0, 255)
                    if (a < 255) allOpaque = false
                    (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            lut[i] = word
        }
        return allOpaque
    }

    private fun fillRoundedGradientArgb(
        pixels: IntArray,
        w: Int,
        h: Int,
        gradient: Gradient,
        radiusPx: Float
    ) {
        val checkR = radiusPx > 0.5f
        val hw = w * 0.5f
        val hh = h * 0.5f
        val rx = radiusPx.coerceIn(0f, min(hw, hh))
        val cornerSpan = if (checkR) ceil(rx + 1.5f).toInt() else 0
        val topEndY = min(cornerSpan, h)
        val bottomStartY = max(topEndY, h - cornerSpan)
        val centerLeftX = min(cornerSpan, w)
        val centerRightX = max(centerLeftX, w - cornerSpan)
        val lut = scratchGradientLut

        when (gradient) {
            is LinearGradient -> {
                val norm = GradientStopNormalizer.normalizeLinear(gradient, w.toFloat(), h.toFloat())
                val lutAllOpaque = populateGradientLut(norm.positions, norm.colors, lut)
                val dxLine = norm.x2 - norm.x1
                val dyLine = norm.y2 - norm.y1
                val lenSq = (dxLine * dxLine + dyLine * dyLine).coerceAtLeast(1e-4f)
                val invLenSq = 1f / lenSq
                val isVertical = abs(dxLine) < 1e-4f
                val dxStep = dxLine * invLenSq
                for (py in 0 until h) {
                    val rowOff = py * w
                    val dyBox = if (checkR) abs(py + 0.5f - hh) - (hh - rx) else 0f
                    val gy = py + 0.5f - norm.y1
                    val baseT = ((0.5f - norm.x1) * dxLine + gy * dyLine) * invLenSq
                    val isMiddleRow = !checkR || (py in topEndY until bottomStartY)

                    if (isVertical) {
                        val word = lut[(baseT * 255f + 0.5f).toInt().coerceIn(0, 255)]
                        val ca = (word ushr 24) and 0xFF
                        if (ca <= 0) continue
                        val cr = (word ushr 16) and 0xFF
                        val cg = (word ushr 8) and 0xFF
                        val cb = word and 0xFF
                        if (isMiddleRow) {
                            blendRowStraightOverArgb(pixels, rowOff, rowOff + w, cr, cg, cb, ca)
                            continue
                        }
                        for (px in 0 until centerLeftX) {
                            val dxBox = abs(px + 0.5f - hw) - (hw - rx)
                            val cov = (0.5f - roundedRectSignedDistance(dxBox, dyBox, rx)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val effA = (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA <= 0) continue
                            val idx = rowOff + px
                            pixels[idx] = if (effA >= 255) word else blendStraightOverArgb(cr, cg, cb, effA, pixels[idx])
                        }
                        if (centerRightX > centerLeftX) {
                            blendRowStraightOverArgb(pixels, rowOff + centerLeftX, rowOff + centerRightX, cr, cg, cb, ca)
                        }
                        for (px in centerRightX until w) {
                            val dxBox = abs(px + 0.5f - hw) - (hw - rx)
                            val cov = (0.5f - roundedRectSignedDistance(dxBox, dyBox, rx)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val effA = (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA <= 0) continue
                            val idx = rowOff + px
                            pixels[idx] = if (effA >= 255) word else blendStraightOverArgb(cr, cg, cb, effA, pixels[idx])
                        }
                    } else if (isMiddleRow) {
                        for (px in 0 until w) {
                            val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            if (lutAllOpaque || ca >= 255) {
                                pixels[rowOff + px] = word
                            } else if (ca > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, ca, pixels[rowOff + px])
                            }
                        }
                    } else {
                        for (px in 0 until centerLeftX) {
                            val dxBox = abs(px + 0.5f - hw) - (hw - rx)
                            val cov = (0.5f - roundedRectSignedDistance(dxBox, dyBox, rx)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            val effA = if (cov >= 1f) ca else (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA >= 255) {
                                pixels[rowOff + px] = word
                            } else if (effA > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, effA, pixels[rowOff + px])
                            }
                        }
                        for (px in centerLeftX until centerRightX) {
                            val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            if (lutAllOpaque || ca >= 255) {
                                pixels[rowOff + px] = word
                            } else if (ca > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, ca, pixels[rowOff + px])
                            }
                        }
                        for (px in centerRightX until w) {
                            val dxBox = abs(px + 0.5f - hw) - (hw - rx)
                            val cov = (0.5f - roundedRectSignedDistance(dxBox, dyBox, rx)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            val effA = if (cov >= 1f) ca else (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA >= 255) {
                                pixels[rowOff + px] = word
                            } else if (effA > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, effA, pixels[rowOff + px])
                            }
                        }
                    }
                }
            }

            is RadialGradient -> {
                val norm = GradientStopNormalizer.normalizeRadial(gradient, w.toFloat(), h.toFloat())
                val lutAllOpaque = populateGradientLut(norm.positions, norm.colors, lut)
                val invRx = 1f / norm.radiusX.coerceAtLeast(1f)
                val invRy = 1f / norm.radiusY.coerceAtLeast(1f)
                for (py in 0 until h) {
                    val rowOff = py * w
                    val dyBox = if (checkR) abs(py + 0.5f - hh) - (hh - rx) else 0f
                    val ny = (py + 0.5f - norm.cy) * invRy
                    val nySq = ny * ny
                    val isMiddleRow = !checkR || (py in topEndY until bottomStartY)
                    if (isMiddleRow) {
                        for (px in 0 until w) {
                            val nx = (px + 0.5f - norm.cx) * invRx
                            val t = sqrt(nx * nx + nySq).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            if (lutAllOpaque || ca >= 255) {
                                pixels[rowOff + px] = word
                            } else if (ca > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, ca, pixels[rowOff + px])
                            }
                        }
                    } else {
                        for (px in 0 until centerLeftX) {
                            val dxBox = abs(px + 0.5f - hw) - (hw - rx)
                            val cov = (0.5f - roundedRectSignedDistance(dxBox, dyBox, rx)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val nx = (px + 0.5f - norm.cx) * invRx
                            val t = sqrt(nx * nx + nySq).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            val effA = if (cov >= 1f) ca else (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA >= 255) {
                                pixels[rowOff + px] = word
                            } else if (effA > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, effA, pixels[rowOff + px])
                            }
                        }
                        for (px in centerLeftX until centerRightX) {
                            val nx = (px + 0.5f - norm.cx) * invRx
                            val t = sqrt(nx * nx + nySq).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            if (lutAllOpaque || ca >= 255) {
                                pixels[rowOff + px] = word
                            } else if (ca > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, ca, pixels[rowOff + px])
                            }
                        }
                        for (px in centerRightX until w) {
                            val dxBox = abs(px + 0.5f - hw) - (hw - rx)
                            val cov = (0.5f - roundedRectSignedDistance(dxBox, dyBox, rx)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val nx = (px + 0.5f - norm.cx) * invRx
                            val t = sqrt(nx * nx + nySq).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            val effA = if (cov >= 1f) ca else (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA >= 255) {
                                pixels[rowOff + px] = word
                            } else if (effA > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, effA, pixels[rowOff + px])
                            }
                        }
                    }
                }
            }

            else -> Unit
        }
    }

    private fun strokeRoundedBorderArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        borderColor: RgbaColor,
        borderWidthPx: Float,
        radiusPx: Float,
        style: CssBorderStyle,
        assumeDstOpaque: Boolean = false
    ) {
        if (width <= 0 || height <= 0 || borderColor.a <= 0) return
        val hw = width * 0.5f
        val hh = height * 0.5f
        val rx = radiusPx.coerceIn(0f, min(hw, hh))
        val bw = borderWidthPx.coerceIn(0.5f, min(hw, hh))
        val bColorR = borderColor.r
        val bColorG = borderColor.g
        val bColorB = borderColor.b
        val bColorA = borderColor.a
        val halfDash = if (style == CssBorderStyle.DASHED) 6 else if (style == CssBorderStyle.DOTTED) 2 else 0
        val borderSpanY = ceil(rx + bw + 2f).toInt()
        val edgeBandX = ceil(bw + 2f).toInt()
        val leftEndX = min(edgeBandX, width)
        val rightStartX = max(leftEndX, width - edgeBandX)
        val leftCornerEndX = min(borderSpanY, width)
        val rightCornerStartX = max(leftCornerEndX, width - borderSpanY)
        val topEdgeEndY = min(edgeBandX, height)
        val outerBorderR = rx + 0.5f
        val outerBorderRSq = outerBorderR * outerBorderR
        val innerBorderR = (rx - bw - 0.5f).coerceAtLeast(0f)
        val innerBorderRSq = if (innerBorderR > 0f) innerBorderR * innerBorderR else -1f

        val leftEdgeAlpha = IntArray(leftEndX)
        for (px in 0 until leftEndX) {
            val sdEdge = abs(px + 0.5f - hw) - hw
            val o = 0.5f - sdEdge
            val outerCov = if (o <= 0f) 0f else if (o >= 1f) 1f else o
            val iCovRaw = sdEdge + bw + 0.5f
            val innerCov = if (iCovRaw <= 0f) 0f else if (iCovRaw >= 1f) 1f else iCovRaw
            val strokeCov = if (outerCov < innerCov) outerCov else innerCov
            if (strokeCov > 0f) {
                val effA = (bColorA * strokeCov).roundToInt()
                leftEdgeAlpha[px] = if (effA >= 255) 255 else if (effA > 0) effA else 0
            }
        }
        val rightEdgeCount = width - rightStartX
        val rightEdgeAlpha = IntArray(rightEdgeCount)
        for (i in 0 until rightEdgeCount) {
            val px = rightStartX + i
            val sdEdge = abs(px + 0.5f - hw) - hw
            val o = 0.5f - sdEdge
            val outerCov = if (o <= 0f) 0f else if (o >= 1f) 1f else o
            val iCovRaw = sdEdge + bw + 0.5f
            val innerCov = if (iCovRaw <= 0f) 0f else if (iCovRaw >= 1f) 1f else iCovRaw
            val strokeCov = if (outerCov < innerCov) outerCov else innerCov
            if (strokeCov > 0f) {
                val effA = (bColorA * strokeCov).roundToInt()
                rightEdgeAlpha[i] = if (effA >= 255) 255 else if (effA > 0) effA else 0
            }
        }

        if (halfDash == 0) {
            val halfH = (height + 1) / 2
            val loopTopEndY = min(borderSpanY, halfH)
            val nonCornerStartY = loopTopEndY
            val nonCornerEndY = max(nonCornerStartY, height - loopTopEndY)
            val halfW = (width + 1) / 2
            val loopCornerEndX = min(borderSpanY, halfW)

            for (py in 0 until loopTopEndY) {
                val topRowOff = py * width
                val botPy = height - 1 - py
                val hasBotMirror = botPy != py
                val botRowOff = botPy * width
                val dy = abs(py + 0.5f - hh) - (hh - rx)

                for (px in 0 until loopCornerEndX) {
                    val dx = abs(px + 0.5f - hw) - (hw - rx)
                    if (dx > 0f && dy > 0f) {
                        val distSq = dx * dx + dy * dy
                        if (distSq >= outerBorderRSq || (innerBorderRSq > 0f && distSq <= innerBorderRSq)) continue
                    }
                    val sd = roundedRectSignedDistance(dx, dy, rx)
                    val o = 0.5f - sd
                    val outerCov = if (o <= 0f) 0f else if (o >= 1f) 1f else o
                    if (outerCov <= 0f) continue
                    val iCovRaw = sd + bw + 0.5f
                    val innerCov = if (iCovRaw <= 0f) 0f else if (iCovRaw >= 1f) 1f else iCovRaw
                    val strokeCov = if (outerCov < innerCov) outerCov else innerCov
                    if (strokeCov <= 0f) continue
                    val effARaw = (bColorA * strokeCov).roundToInt()
                    val effA = if (effARaw >= 255) 255 else if (effARaw <= 0) continue else effARaw

                    val mirrorPx = width - 1 - px
                    val hasMirrorX = mirrorPx != px
                    if (assumeDstOpaque) {
                        pixels[topRowOff + px] = blendStraightOverOpaqueArgb(bColorR, bColorG, bColorB, effA, pixels[topRowOff + px])
                        if (hasMirrorX) {
                            pixels[topRowOff + mirrorPx] = blendStraightOverOpaqueArgb(bColorR, bColorG, bColorB, effA, pixels[topRowOff + mirrorPx])
                        }
                        if (hasBotMirror) {
                            pixels[botRowOff + px] = blendStraightOverOpaqueArgb(bColorR, bColorG, bColorB, effA, pixels[botRowOff + px])
                            if (hasMirrorX) {
                                pixels[botRowOff + mirrorPx] = blendStraightOverOpaqueArgb(bColorR, bColorG, bColorB, effA, pixels[botRowOff + mirrorPx])
                            }
                        }
                    } else {
                        pixels[topRowOff + px] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[topRowOff + px])
                        if (hasMirrorX) {
                            pixels[topRowOff + mirrorPx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[topRowOff + mirrorPx])
                        }
                        if (hasBotMirror) {
                            pixels[botRowOff + px] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[botRowOff + px])
                            if (hasMirrorX) {
                                pixels[botRowOff + mirrorPx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[botRowOff + mirrorPx])
                            }
                        }
                    }
                }

                if (rightCornerStartX > leftCornerEndX && py < topEdgeEndY) {
                    val sdFlat = dy - rx
                    val o = 0.5f - sdFlat
                    val outerCov = if (o <= 0f) 0f else if (o >= 1f) 1f else o
                    val iCovRaw = sdFlat + bw + 0.5f
                    val innerCov = if (iCovRaw <= 0f) 0f else if (iCovRaw >= 1f) 1f else iCovRaw
                    val strokeCov = if (outerCov < innerCov) outerCov else innerCov
                    if (strokeCov > 0f) {
                        val effARaw = (bColorA * strokeCov).roundToInt()
                        val effA = if (effARaw >= 255) 255 else effARaw
                        if (effA > 0) {
                            blendRowStraightOverArgb(
                                pixels = pixels,
                                startIdx = topRowOff + leftCornerEndX,
                                endIdx = topRowOff + rightCornerStartX,
                                sr = bColorR,
                                sg = bColorG,
                                sb = bColorB,
                                sa = effA,
                                assumeDstOpaque = assumeDstOpaque
                            )
                            if (hasBotMirror) {
                                blendRowStraightOverArgb(
                                    pixels = pixels,
                                    startIdx = botRowOff + leftCornerEndX,
                                    endIdx = botRowOff + rightCornerStartX,
                                    sr = bColorR,
                                    sg = bColorG,
                                    sb = bColorB,
                                    sa = effA,
                                    assumeDstOpaque = assumeDstOpaque
                                )
                            }
                        }
                    }
                }
            }

            if (assumeDstOpaque) {
                for (py in nonCornerStartY until nonCornerEndY) {
                    val rowOff = py * width
                    for (px in 0 until leftEndX) {
                        val effA = leftEdgeAlpha[px]
                        if (effA <= 0) continue
                        val idx = rowOff + px
                        pixels[idx] = blendStraightOverOpaqueArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                    }
                    for (i in 0 until rightEdgeCount) {
                        val effA = rightEdgeAlpha[i]
                        if (effA <= 0) continue
                        val idx = rowOff + rightStartX + i
                        pixels[idx] = blendStraightOverOpaqueArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                    }
                }
            } else {
                for (py in nonCornerStartY until nonCornerEndY) {
                    val rowOff = py * width
                    for (px in 0 until leftEndX) {
                        val effA = leftEdgeAlpha[px]
                        if (effA <= 0) continue
                        val idx = rowOff + px
                        pixels[idx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                    }
                    for (i in 0 until rightEdgeCount) {
                        val effA = rightEdgeAlpha[i]
                        if (effA <= 0) continue
                        val idx = rowOff + rightStartX + i
                        pixels[idx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                    }
                }
            }
            return
        }

        val topEndY = min(borderSpanY, height)
        val bottomStartY = max(topEndY, height - borderSpanY)
        val bottomEdgeStartY = max(topEdgeEndY, height - edgeBandX)

        for (py in 0 until height) {
            val rowOff = py * width
            val dy = abs(py + 0.5f - hh) - (hh - rx)
            val isCornerRow = py < topEndY || py >= bottomStartY
            if (isCornerRow) {
                for (px in 0 until leftCornerEndX) {
                    if ((((px + py) / halfDash) and 1) != 0) continue
                    val dx = abs(px + 0.5f - hw) - (hw - rx)
                    if (dx > 0f && dy > 0f) {
                        val distSq = dx * dx + dy * dy
                        if (distSq >= outerBorderRSq || (innerBorderRSq > 0f && distSq <= innerBorderRSq)) continue
                    }
                    val sd = roundedRectSignedDistance(dx, dy, rx)
                    val outerCov = (0.5f - sd).coerceIn(0f, 1f)
                    val innerCov = (sd + bw + 0.5f).coerceIn(0f, 1f)
                    val strokeCov = min(outerCov, innerCov)
                    if (strokeCov <= 0f) continue
                    val effA = (bColorA * strokeCov).roundToInt().coerceIn(0, 255)
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                }
                if (rightCornerStartX > leftCornerEndX && (py < topEdgeEndY || py >= bottomEdgeStartY)) {
                    val sdFlat = dy - rx
                    val outerCov = (0.5f - sdFlat).coerceIn(0f, 1f)
                    val innerCov = (sdFlat + bw + 0.5f).coerceIn(0f, 1f)
                    val strokeCov = min(outerCov, innerCov)
                    if (strokeCov > 0f) {
                        val effA = (bColorA * strokeCov).roundToInt().coerceIn(0, 255)
                        if (effA > 0) {
                            for (px in leftCornerEndX until rightCornerStartX) {
                                if ((((px + py) / halfDash) and 1) != 0) continue
                                val idx = rowOff + px
                                pixels[idx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                            }
                        }
                    }
                }
                for (px in rightCornerStartX until width) {
                    if ((((px + py) / halfDash) and 1) != 0) continue
                    val dx = abs(px + 0.5f - hw) - (hw - rx)
                    if (dx > 0f && dy > 0f) {
                        val distSq = dx * dx + dy * dy
                        if (distSq >= outerBorderRSq || (innerBorderRSq > 0f && distSq <= innerBorderRSq)) continue
                    }
                    val sd = roundedRectSignedDistance(dx, dy, rx)
                    val outerCov = (0.5f - sd).coerceIn(0f, 1f)
                    val innerCov = (sd + bw + 0.5f).coerceIn(0f, 1f)
                    val strokeCov = min(outerCov, innerCov)
                    if (strokeCov <= 0f) continue
                    val effA = (bColorA * strokeCov).roundToInt().coerceIn(0, 255)
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                }
            } else {
                for (px in 0 until leftEndX) {
                    if ((((px + py) / halfDash) and 1) != 0) continue
                    val effA = leftEdgeAlpha[px]
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                }
                for (i in 0 until rightEdgeCount) {
                    val px = rightStartX + i
                    if ((((px + py) / halfDash) and 1) != 0) continue
                    val effA = rightEdgeAlpha[i]
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = blendStraightOverArgb(bColorR, bColorG, bColorB, effA, pixels[idx])
                }
            }
        }
    }

    private fun drawSoftInnerOuterElevationRim(
        pixels: IntArray,
        w: Int,
        h: Int,
        radiusPx: Float,
        shadowColor: RgbaColor
    ) {
        val hw = w * 0.5f
        val hh = h * 0.5f
        val rx = radiusPx.coerceIn(0f, min(hw, hh))
        val rimSpanY = ceil(rx + 4f).toInt()
        val topEndY = min(rimSpanY, h)
        val bottomStartY = max(topEndY, h - rimSpanY)
        val leftEndX = min(4, w)
        val rightStartX = max(leftEndX, w - 4)
        val leftCornerEndX = min(rimSpanY, w)
        val rightCornerStartX = max(leftCornerEndX, w - rimSpanY)
        val topEdgeEndY = min(4, h)
        val bottomEdgeStartY = max(topEdgeEndY, h - 4)
        for (py in 0 until h) {
            val rowOff = py * w
            val dy = abs(py + 0.5f - hh) - (hh - rx)
            if (py < topEndY || py >= bottomStartY) {
                for (px in 0 until leftCornerEndX) {
                    val dx = abs(px + 0.5f - hw) - (hw - rx)
                    val sd = roundedRectSignedDistance(dx, dy, rx)
                    if (sd > -1.5f && sd < 2.5f) {
                        val alpha = (shadowColor.a * 0.35f * (1f - abs(sd) / 2.5f)).roundToInt().coerceIn(0, 120)
                        if (alpha > 0) {
                            val idx = rowOff + px
                            pixels[idx] = blendStraightOverArgb(shadowColor.r, shadowColor.g, shadowColor.b, alpha, pixels[idx])
                        }
                    }
                }
                if (rightCornerStartX > leftCornerEndX && (py < topEdgeEndY || py >= bottomEdgeStartY)) {
                    val sdFlat = dy - rx
                    if (sdFlat > -1.5f && sdFlat < 2.5f) {
                        val alpha = (shadowColor.a * 0.35f * (1f - abs(sdFlat) / 2.5f)).roundToInt().coerceIn(0, 120)
                        if (alpha > 0) {
                            blendRowStraightOverArgb(
                                pixels = pixels,
                                startIdx = rowOff + leftCornerEndX,
                                endIdx = rowOff + rightCornerStartX,
                                sr = shadowColor.r,
                                sg = shadowColor.g,
                                sb = shadowColor.b,
                                sa = alpha
                            )
                        }
                    }
                }
                for (px in rightCornerStartX until w) {
                    val dx = abs(px + 0.5f - hw) - (hw - rx)
                    val sd = roundedRectSignedDistance(dx, dy, rx)
                    if (sd > -1.5f && sd < 2.5f) {
                        val alpha = (shadowColor.a * 0.35f * (1f - abs(sd) / 2.5f)).roundToInt().coerceIn(0, 120)
                        if (alpha > 0) {
                            val idx = rowOff + px
                            pixels[idx] = blendStraightOverArgb(shadowColor.r, shadowColor.g, shadowColor.b, alpha, pixels[idx])
                        }
                    }
                }
            } else {
                for (px in 0 until leftEndX) {
                    val dx = abs(px + 0.5f - hw) - (hw - rx)
                    val sd = roundedRectSignedDistance(dx, dy, rx)
                    if (sd > -1.5f && sd < 2.5f) {
                        val alpha = (shadowColor.a * 0.35f * (1f - abs(sd) / 2.5f)).roundToInt().coerceIn(0, 120)
                        if (alpha > 0) {
                            val idx = rowOff + px
                            pixels[idx] = blendStraightOverArgb(shadowColor.r, shadowColor.g, shadowColor.b, alpha, pixels[idx])
                        }
                    }
                }
                for (px in rightStartX until w) {
                    val dx = abs(px + 0.5f - hw) - (hw - rx)
                    val sd = roundedRectSignedDistance(dx, dy, rx)
                    if (sd > -1.5f && sd < 2.5f) {
                        val alpha = (shadowColor.a * 0.35f * (1f - abs(sd) / 2.5f)).roundToInt().coerceIn(0, 120)
                        if (alpha > 0) {
                            val idx = rowOff + px
                            pixels[idx] = blendStraightOverArgb(shadowColor.r, shadowColor.g, shadowColor.b, alpha, pixels[idx])
                        }
                    }
                }
            }
        }
    }

    internal fun chromiumActiveTabSignedDistance(
        px: Float,
        py: Float,
        width: Float,
        height: Float,
        radii: ResolvedCornerRadii
    ): Float {
        val earR = radii.chromiumFilletEarPx
        if (earR > 0.5f && width > earR * 2f + 2f) {
            val earTopY = height - earR
            if (py >= earTopY) {
                if (px < earR) {
                    val dxC = px
                    val dyC = py - earTopY
                    val dCenter = sqrt(dxC * dxC + dyC * dyC)
                    return max(earR - dCenter, max(-px, py - height))
                }
                if (px > width - earR) {
                    val dxC = width - px
                    val dyC = py - earTopY
                    val dCenter = sqrt(dxC * dxC + dyC * dyC)
                    return max(earR - dCenter, max(px - width, py - height))
                }
            }
            val innerW = (width - earR * 2f).coerceAtLeast(1f)
            val hw = innerW * 0.5f
            val hh = height * 0.5f
            val relX = px - earR - hw
            val relY = py - hh
            val cornerR = if (relX > 0f) {
                if (relY > 0f) radii.bottomRight else radii.topRight
            } else {
                if (relY > 0f) radii.bottomLeft else radii.topLeft
            }.coerceIn(0f, min(hw, hh))
            return roundedRectSignedDistance(abs(relX) - (hw - cornerR), abs(relY) - (hh - cornerR), cornerR)
        }
        val hw = width * 0.5f
        val hh = height * 0.5f
        val relX = px - hw
        val relY = py - hh
        val cornerR = if (relX > 0f) {
            if (relY > 0f) radii.bottomRight else radii.topRight
        } else {
            if (relY > 0f) radii.bottomLeft else radii.topLeft
        }.coerceIn(0f, min(hw, hh))
        return roundedRectSignedDistance(abs(relX) - (hw - cornerR), abs(relY) - (hh - cornerR), cornerR)
    }

    private fun fillPerCornerRoundedSolidArgb(
        pixels: IntArray,
        w: Int,
        h: Int,
        color: RgbaColor,
        radii: ResolvedCornerRadii
    ) {
        val sa = color.a
        if (sa <= 0) return
        val solidWord = (0xFF shl 24) or (color.r shl 16) or (color.g shl 8) or color.b
        val wf = w.toFloat()
        val hf = h.toFloat()
        val hasEar = radii.chromiumFilletEarPx > 0.5f
        val topSpan = ceil(max(radii.topLeft, radii.topRight) + 1.5f).toInt().coerceIn(0, h)
        val bottomStart = max(topSpan, h - ceil(max(radii.bottomLeft, radii.bottomRight) + 1.5f).toInt())
        val leftSpan = ceil(max(radii.topLeft, radii.bottomLeft) + 1.5f).toInt().coerceIn(0, w)
        val rightStart = max(leftSpan, w - ceil(max(radii.topRight, radii.bottomRight) + 1.5f).toInt())

        for (py in 0 until h) {
            val rowOff = py * w
            if (!hasEar && py in topSpan until bottomStart) {
                blendRowStraightOverArgb(pixels, rowOff, rowOff + w, color.r, color.g, color.b, sa)
                continue
            }
            val y = py + 0.5f
            if (!hasEar) {
                for (px in 0 until leftSpan) {
                    val sd = chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)
                    val cov = (0.5f - sd).coerceIn(0f, 1f)
                    if (cov <= 0f) continue
                    val effA = (sa * cov).roundToInt().coerceIn(0, 255)
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = if (effA >= 255) solidWord else blendStraightOverArgb(color.r, color.g, color.b, effA, pixels[idx])
                }
                if (rightStart > leftSpan) {
                    blendRowStraightOverArgb(pixels, rowOff + leftSpan, rowOff + rightStart, color.r, color.g, color.b, sa)
                }
                for (px in rightStart until w) {
                    val sd = chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)
                    val cov = (0.5f - sd).coerceIn(0f, 1f)
                    if (cov <= 0f) continue
                    val effA = (sa * cov).roundToInt().coerceIn(0, 255)
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = if (effA >= 255) solidWord else blendStraightOverArgb(color.r, color.g, color.b, effA, pixels[idx])
                }
            } else {
                for (px in 0 until w) {
                    val sd = chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)
                    val cov = (0.5f - sd).coerceIn(0f, 1f)
                    if (cov <= 0f) continue
                    val effA = (sa * cov).roundToInt().coerceIn(0, 255)
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = if (effA >= 255) solidWord else blendStraightOverArgb(color.r, color.g, color.b, effA, pixels[idx])
                }
            }
        }
    }

    private fun fillPerCornerRoundedGradientArgb(
        pixels: IntArray,
        w: Int,
        h: Int,
        gradient: Gradient,
        radii: ResolvedCornerRadii
    ) {
        val wf = w.toFloat()
        val hf = h.toFloat()
        val lut = scratchGradientLut
        val hasEar = radii.chromiumFilletEarPx > 0.5f
        val topSpan = ceil(max(radii.topLeft, radii.topRight) + 1.5f).toInt().coerceIn(0, h)
        val bottomStart = max(topSpan, h - ceil(max(radii.bottomLeft, radii.bottomRight) + 1.5f).toInt())
        val leftSpan = ceil(max(radii.topLeft, radii.bottomLeft) + 1.5f).toInt().coerceIn(0, w)
        val rightStart = max(leftSpan, w - ceil(max(radii.topRight, radii.bottomRight) + 1.5f).toInt())

        when (gradient) {
            is LinearGradient -> {
                val norm = GradientStopNormalizer.normalizeLinear(gradient, wf, hf)
                val lutAllOpaque = populateGradientLut(norm.positions, norm.colors, lut)
                val dxLine = norm.x2 - norm.x1
                val dyLine = norm.y2 - norm.y1
                val invLenSq = 1f / (dxLine * dxLine + dyLine * dyLine).coerceAtLeast(1e-4f)
                val isVertical = abs(dxLine) < 1e-4f
                val dxStep = dxLine * invLenSq
                for (py in 0 until h) {
                    val rowOff = py * w
                    val y = py + 0.5f
                    val gy = y - norm.y1
                    val baseT = ((0.5f - norm.x1) * dxLine + gy * dyLine) * invLenSq
                    val isMiddleRow = !hasEar && (py in topSpan until bottomStart)
                    if (isMiddleRow) {
                        if (isVertical) {
                            val word = lut[(baseT * 255f + 0.5f).toInt().coerceIn(0, 255)]
                            val ca = (word ushr 24) and 0xFF
                            if (ca > 0) {
                                blendRowStraightOverArgb(
                                    pixels,
                                    rowOff,
                                    rowOff + w,
                                    (word ushr 16) and 0xFF,
                                    (word ushr 8) and 0xFF,
                                    word and 0xFF,
                                    ca
                                )
                            }
                        } else {
                            for (px in 0 until w) {
                                val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                                val word = lut[(t * 255f + 0.5f).toInt()]
                                val ca = (word ushr 24) and 0xFF
                                if (lutAllOpaque || ca >= 255) {
                                    pixels[rowOff + px] = word
                                } else if (ca > 0) {
                                    val cr = (word ushr 16) and 0xFF
                                    val cg = (word ushr 8) and 0xFF
                                    val cb = word and 0xFF
                                    pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, ca, pixels[rowOff + px])
                                }
                            }
                        }
                    } else if (!hasEar) {
                        for (px in 0 until leftSpan) {
                            val cov = (0.5f - chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            val effA = if (cov >= 1f) ca else (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA >= 255) {
                                pixels[rowOff + px] = word
                            } else if (effA > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, effA, pixels[rowOff + px])
                            }
                        }
                        if (isVertical && rightStart > leftSpan) {
                            val word = lut[(baseT * 255f + 0.5f).toInt().coerceIn(0, 255)]
                            val ca = (word ushr 24) and 0xFF
                            if (ca > 0) {
                                blendRowStraightOverArgb(
                                    pixels,
                                    rowOff + leftSpan,
                                    rowOff + rightStart,
                                    (word ushr 16) and 0xFF,
                                    (word ushr 8) and 0xFF,
                                    word and 0xFF,
                                    ca
                                )
                            }
                        } else {
                            for (px in leftSpan until rightStart) {
                                val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                                val word = lut[(t * 255f + 0.5f).toInt()]
                                val ca = (word ushr 24) and 0xFF
                                if (lutAllOpaque || ca >= 255) {
                                    pixels[rowOff + px] = word
                                } else if (ca > 0) {
                                    val cr = (word ushr 16) and 0xFF
                                    val cg = (word ushr 8) and 0xFF
                                    val cb = word and 0xFF
                                    pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, ca, pixels[rowOff + px])
                                }
                            }
                        }
                        for (px in rightStart until w) {
                            val cov = (0.5f - chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            val effA = if (cov >= 1f) ca else (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA >= 255) {
                                pixels[rowOff + px] = word
                            } else if (effA > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, effA, pixels[rowOff + px])
                            }
                        }
                    } else {
                        for (px in 0 until w) {
                            val x = px + 0.5f
                            val cov = (0.5f - chromiumActiveTabSignedDistance(x, y, wf, hf, radii)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val t = (baseT + px * dxStep).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            val effA = if (cov >= 1f) ca else (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA >= 255) {
                                pixels[rowOff + px] = word
                            } else if (effA > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, effA, pixels[rowOff + px])
                            }
                        }
                    }
                }
            }
            is RadialGradient -> {
                val norm = GradientStopNormalizer.normalizeRadial(gradient, wf, hf)
                val lutAllOpaque = populateGradientLut(norm.positions, norm.colors, lut)
                val invRx = 1f / norm.radiusX.coerceAtLeast(1f)
                val invRy = 1f / norm.radiusY.coerceAtLeast(1f)
                for (py in 0 until h) {
                    val rowOff = py * w
                    val y = py + 0.5f
                    val ny = (y - norm.cy) * invRy
                    val nySq = ny * ny
                    val isMiddleRow = !hasEar && (py in topSpan until bottomStart)
                    if (isMiddleRow) {
                        for (px in 0 until w) {
                            val nx = (px + 0.5f - norm.cx) * invRx
                            val t = sqrt(nx * nx + nySq).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            if (lutAllOpaque || ca >= 255) {
                                pixels[rowOff + px] = word
                            } else if (ca > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, ca, pixels[rowOff + px])
                            }
                        }
                    } else {
                        for (px in 0 until w) {
                            val x = px + 0.5f
                            val cov = (0.5f - chromiumActiveTabSignedDistance(x, y, wf, hf, radii)).coerceIn(0f, 1f)
                            if (cov <= 0f) continue
                            val nx = (x - norm.cx) * invRx
                            val t = sqrt(nx * nx + nySq).coerceIn(0f, 1f)
                            val word = lut[(t * 255f + 0.5f).toInt()]
                            val ca = (word ushr 24) and 0xFF
                            val effA = if (cov >= 1f) ca else (ca * cov).roundToInt().coerceIn(0, 255)
                            if (effA >= 255) {
                                pixels[rowOff + px] = word
                            } else if (effA > 0) {
                                val cr = (word ushr 16) and 0xFF
                                val cg = (word ushr 8) and 0xFF
                                val cb = word and 0xFF
                                pixels[rowOff + px] = blendStraightOverArgb(cr, cg, cb, effA, pixels[rowOff + px])
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    private fun strokePerCornerRoundedBorderArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        borderColor: RgbaColor,
        borderWidthPx: Float,
        radii: ResolvedCornerRadii,
        style: CssBorderStyle
    ) {
        val bw = borderWidthPx.coerceIn(0.5f, min(width, height) * 0.5f)
        val halfDash = if (style == CssBorderStyle.DASHED) 6 else if (style == CssBorderStyle.DOTTED) 2 else 0
        val wf = width.toFloat()
        val hf = height.toFloat()
        val hasEar = radii.chromiumFilletEarPx > 0.5f
        val topBorderSpan = ceil(max(radii.topLeft, radii.topRight) + bw + 2f).toInt().coerceIn(0, height)
        val bottomBorderStart = max(topBorderSpan, height - ceil(max(radii.bottomLeft, radii.bottomRight) + bw + 2f).toInt())
        val edgeBandX = ceil(bw + 2f).toInt()
        val leftEndX = min(edgeBandX, width)
        val rightStartX = max(leftEndX, width - edgeBandX)
        val bottomCutoffY = if (radii.skipBottomBorder) height - ceil(bw).toInt() else height
        for (py in 0 until height) {
            if (radii.skipBottomBorder && py >= bottomCutoffY) {
                val rowOff = py * width
                val earSpan = ceil(radii.chromiumFilletEarPx + bw + 2f).toInt()
                val y = py + 0.5f
                for (px in 0 until min(earSpan, width)) {
                    if (halfDash > 0 && (((px + py) / halfDash) and 1) != 0) continue
                    val sd = chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)
                    val strokeCov = min((0.5f - sd).coerceIn(0f, 1f), (sd + bw + 0.5f).coerceIn(0f, 1f))
                    val effA = (borderColor.a * strokeCov).roundToInt().coerceIn(0, 255)
                    if (effA > 0) {
                        pixels[rowOff + px] = blendStraightOverArgb(borderColor.r, borderColor.g, borderColor.b, effA, pixels[rowOff + px])
                    }
                }
                for (px in max(earSpan, width - earSpan) until width) {
                    if (halfDash > 0 && (((px + py) / halfDash) and 1) != 0) continue
                    val sd = chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)
                    val strokeCov = min((0.5f - sd).coerceIn(0f, 1f), (sd + bw + 0.5f).coerceIn(0f, 1f))
                    val effA = (borderColor.a * strokeCov).roundToInt().coerceIn(0, 255)
                    if (effA > 0) {
                        pixels[rowOff + px] = blendStraightOverArgb(borderColor.r, borderColor.g, borderColor.b, effA, pixels[rowOff + px])
                    }
                }
                continue
            }
            val rowOff = py * width
            val y = py + 0.5f
            if (!hasEar && py in topBorderSpan until bottomBorderStart) {
                for (px in 0 until leftEndX) {
                    if (halfDash > 0 && (((px + py) / halfDash) and 1) != 0) continue
                    val sd = chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)
                    val outerCov = (0.5f - sd).coerceIn(0f, 1f)
                    val innerCov = (sd + bw + 0.5f).coerceIn(0f, 1f)
                    val strokeCov = min(outerCov, innerCov)
                    if (strokeCov <= 0f) continue
                    val effA = (borderColor.a * strokeCov).roundToInt().coerceIn(0, 255)
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = blendStraightOverArgb(borderColor.r, borderColor.g, borderColor.b, effA, pixels[idx])
                }
                for (px in rightStartX until width) {
                    if (halfDash > 0 && (((px + py) / halfDash) and 1) != 0) continue
                    val sd = chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)
                    val outerCov = (0.5f - sd).coerceIn(0f, 1f)
                    val innerCov = (sd + bw + 0.5f).coerceIn(0f, 1f)
                    val strokeCov = min(outerCov, innerCov)
                    if (strokeCov <= 0f) continue
                    val effA = (borderColor.a * strokeCov).roundToInt().coerceIn(0, 255)
                    if (effA <= 0) continue
                    val idx = rowOff + px
                    pixels[idx] = blendStraightOverArgb(borderColor.r, borderColor.g, borderColor.b, effA, pixels[idx])
                }
                continue
            }
            for (px in 0 until width) {
                if (halfDash > 0 && (((px + py) / halfDash) and 1) != 0) continue
                val sd = chromiumActiveTabSignedDistance(px + 0.5f, y, wf, hf, radii)
                val outerCov = (0.5f - sd).coerceIn(0f, 1f)
                val innerCov = (sd + bw + 0.5f).coerceIn(0f, 1f)
                val strokeCov = min(outerCov, innerCov)
                if (strokeCov <= 0f) continue
                val effA = (borderColor.a * strokeCov).roundToInt().coerceIn(0, 255)
                if (effA <= 0) continue
                val idx = rowOff + px
                pixels[idx] = blendStraightOverArgb(borderColor.r, borderColor.g, borderColor.b, effA, pixels[idx])
            }
        }
    }

    private fun roundedRectSignedDistance(dx: Float, dy: Float, radius: Float): Float {
        val qx = max(dx, 0f)
        val qy = max(dy, 0f)
        return sqrt(qx * qx + qy * qy) + min(max(dx, dy), 0f) - radius
    }

    private fun sampleStops(positions: FloatArray, colors: Array<RgbaColor>, t: Float): RgbaColor {
        if (colors.isEmpty()) return RgbaColor.TRANSPARENT
        if (colors.size == 1 || t <= positions.first()) return colors.first()
        if (t >= positions.last()) return colors.last()
        for (i in 0 until colors.size - 1) {
            val p0 = positions[i]
            val p1 = positions[i + 1]
            if (t <= p1) {
                val span = (p1 - p0).coerceAtLeast(1e-4f)
                val f = ((t - p0) / span).coerceIn(0f, 1f)
                val c0 = colors[i]
                val c1 = colors[i + 1]
                return RgbaColor(
                    r = (c0.r + (c1.r - c0.r) * f).roundToInt().coerceIn(0, 255),
                    g = (c0.g + (c1.g - c0.g) * f).roundToInt().coerceIn(0, 255),
                    b = (c0.b + (c1.b - c0.b) * f).roundToInt().coerceIn(0, 255),
                    a = (c0.a + (c1.a - c0.a) * f).roundToInt().coerceIn(0, 255)
                )
            }
        }
        return colors.last()
    }

    private fun blendRowStraightOverArgb(
        pixels: IntArray,
        startIdx: Int,
        endIdx: Int,
        sr: Int,
        sg: Int,
        sb: Int,
        sa: Int,
        assumeDstOpaque: Boolean = false
    ) {
        if (sa <= 0 || startIdx >= endIdx) return
        if (sa >= 255) {
            pixels.fill((0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb, startIdx, endIdx)
            return
        }
        val invA = 255 - sa
        val srcRb = ((sr shl 16) or sb) * sa + 0x00800080
        val srcG = sg * sa + 128
        if (assumeDstOpaque) {
            if (sr == 0 && sg == 0 && sb == 0) {
                val scale = invA + (invA ushr 7)
                for (idx in startIdx until endIdx) {
                    val dst = pixels[idx]
                    val rbOut = (((dst and 0x00FF00FF) * scale) ushr 8) and 0x00FF00FF
                    val gOut = (((dst and 0x0000FF00) * scale) ushr 8) and 0x0000FF00
                    pixels[idx] = 0xFF000000.toInt() or rbOut or gOut
                }
                return
            }
            for (idx in startIdx until endIdx) {
                val dst = pixels[idx]
                val rb = srcRb + (dst and 0x00FF00FF) * invA
                val rbOut = ((rb + ((rb ushr 8) and 0x00FF00FF)) ushr 8) and 0x00FF00FF
                val g = srcG + ((dst ushr 8) and 0xFF) * invA
                val gOut = (g + (g ushr 8)) and 0xFF00
                pixels[idx] = (0xFF shl 24) or rbOut or gOut
            }
            return
        }
        for (idx in startIdx until endIdx) {
            val dst = pixels[idx]
            if ((dst ushr 24) == 0xFF) {
                val rb = srcRb + (dst and 0x00FF00FF) * invA
                val rbOut = ((rb + ((rb ushr 8) and 0x00FF00FF)) ushr 8) and 0x00FF00FF
                val g = srcG + ((dst ushr 8) and 0xFF) * invA
                val gOut = (g + (g ushr 8)) and 0xFF00
                pixels[idx] = (0xFF shl 24) or rbOut or gOut
            } else {
                pixels[idx] = blendStraightOverArgb(sr, sg, sb, sa, dst)
            }
        }
    }

    private fun blendStraightOverOpaqueArgb(sr: Int, sg: Int, sb: Int, sa: Int, dstWord: Int): Int {
        if (sa >= 255) return (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
        if (sa <= 0) return dstWord
        val invA = 255 - sa
        val rb = ((sr shl 16) or sb) * sa + (dstWord and 0x00FF00FF) * invA + 0x00800080
        val rbOut = ((rb + ((rb ushr 8) and 0x00FF00FF)) ushr 8) and 0x00FF00FF
        val g = sg * sa + ((dstWord ushr 8) and 0xFF) * invA + 128
        val gOut = (g + (g ushr 8)) and 0xFF00
        return (0xFF shl 24) or rbOut or gOut
    }

    private fun blendStraightOverArgb(sr: Int, sg: Int, sb: Int, sa: Int, dstWord: Int): Int {
        if (sa >= 255) return (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
        if (sa <= 0) return dstWord
        val da = (dstWord ushr 24) and 0xFF
        if (da == 255) {
            val invA = 255 - sa
            val rb = ((sr shl 16) or sb) * sa + (dstWord and 0x00FF00FF) * invA + 0x00800080
            val rbOut = ((rb + ((rb ushr 8) and 0x00FF00FF)) ushr 8) and 0x00FF00FF
            val g = sg * sa + ((dstWord ushr 8) and 0xFF) * invA + 128
            val gOut = (g + (g ushr 8)) and 0xFF00
            return (0xFF shl 24) or rbOut or gOut
        }
        val dr = (dstWord ushr 16) and 0xFF
        val dg = (dstWord ushr 8) and 0xFF
        val db = dstWord and 0xFF
        val invA = 255 - sa
        val outA = (sa + (da * invA + 127) / 255).coerceIn(0, 255)
        val outR = (sr * sa + dr * da * invA / 255 + 127) / 255
        val outG = (sg * sa + dg * da * invA / 255 + 127) / 255
        val outB = (sb * sa + db * da * invA / 255 + 127) / 255
        return (outA.coerceIn(0, 255) shl 24) or
            (outR.coerceIn(0, 255) shl 16) or
            (outG.coerceIn(0, 255) shl 8) or
            outB.coerceIn(0, 255)
    }

    private fun blendPremulWordOver(srcPremul: Int, dstArgb: Int): Int {
        val sa = (srcPremul ushr 24) and 0xFF
        if (sa >= 255) return srcPremul
        if (sa <= 0) return dstArgb
        val sr = (srcPremul ushr 16) and 0xFF
        val sg = (srcPremul ushr 8) and 0xFF
        val sb = srcPremul and 0xFF
        val dr = (dstArgb ushr 16) and 0xFF
        val dg = (dstArgb ushr 8) and 0xFF
        val db = dstArgb and 0xFF
        val invA = 255 - sa
        val outR = (sr + (dr * invA + 127) / 255).coerceIn(0, 255)
        val outG = (sg + (dg * invA + 127) / 255).coerceIn(0, 255)
        val outB = (sb + (db * invA + 127) / 255).coerceIn(0, 255)
        return (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
    }

    private fun darkenOrLighten(c: RgbaColor, delta: Int): RgbaColor = RgbaColor(
        r = (c.r + delta).coerceIn(0, 255),
        g = (c.g + delta).coerceIn(0, 255),
        b = (c.b + delta).coerceIn(0, 255),
        a = c.a
    )

    private fun applyAttributeBackdropOverrides(entry: Win32HwndHandle, spec: StyledVisualSpec): StyledVisualSpec {
        if (!entry.hasBackdropOverrideAttr) return spec
        val attrs = entry.attributes
        if (attrs.isEmpty() || (attrs.size == 1 && attrs.containsKey("nativeImpl"))) return spec
        val attrFilterRaw = (attrs["backdrop-filter"] as? String)
            ?: (attrs["-webkit-backdrop-filter"] as? String)
            ?: (attrs["backdropFilter"] as? String)
        val attrFilter = attrFilterRaw?.let { CssFilter.parse(it) }
        val attrBlurPx = (attrs["backdropBlurPx"] as? String)?.toFloatOrNull()
        if (attrFilter == null && attrBlurPx == null) return spec
        return spec.copy(
            backdropFilter = attrFilter ?: spec.backdropFilter,
            backdropBlurPx = attrBlurPx ?: spec.backdropBlurPx
        )
    }

    private fun computeFilterPadPx(filter: CssFilter?): Int =
        Win32Direct2dBackdropBlurEngine.computeFilterPadPx(filter)

    private fun ensureVertGradDib(slot: VertGradDibSlot, refDc: HDC, w: Int, h: Int): CPointer<UIntVar>? {
        if (slot.dc != null && slot.pixels != null && slot.dibW >= w && slot.dibH >= h) {
            return slot.pixels
        }
        val allocW = max(w, slot.dibW)
        val allocH = max(h, slot.dibH)
        slot.oldBmp?.let { old -> slot.dc?.let { dc -> SelectObject(dc, old) } }
        slot.oldBmp = null
        slot.bmp?.let { DeleteObject(it) }
        slot.bmp = null
        slot.pixels = null
        slot.gradient = null

        val dc = slot.dc ?: CreateCompatibleDC(refDc)?.also { slot.dc = it } ?: return null
        return memScoped {
            val bmi = alloc<BITMAPINFO>()
            bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
            bmi.bmiHeader.biWidth = allocW
            bmi.bmiHeader.biHeight = -allocH
            bmi.bmiHeader.biPlanes = 1u
            bmi.bmiHeader.biBitCount = 32u
            bmi.bmiHeader.biCompression = BI_RGB.toUInt()
            val bitsPtrVar = alloc<COpaquePointerVar>()
            val bmp = CreateDIBSection(dc, bmi.ptr, DIB_RGB_COLORS.toUInt(), bitsPtrVar.ptr, null, 0u)
            val pixels = bitsPtrVar.value?.reinterpret<UIntVar>()
            if (bmp == null || pixels == null) {
                if (bmp != null) DeleteObject(bmp)
                slot.dibW = 0
                slot.dibH = 0
                return@memScoped null
            }
            slot.oldBmp = SelectObject(dc, bmp)
            slot.bmp = bmp
            slot.pixels = pixels
            slot.dibW = allocW
            slot.dibH = allocH
            pixels
        }
    }

    private fun ensureSurfaceDib(refDc: HDC, w: Int, h: Int): CPointer<UIntVar>? {
        if (reusableSurfaceDc != null && reusableSurfacePixels != null &&
            reusableSurfaceW >= w && reusableSurfaceH >= h
        ) {
            return reusableSurfacePixels
        }
        val allocW = max(w, reusableSurfaceW)
        val allocH = max(h, reusableSurfaceH)
        reusableSurfaceOldBmp?.let { old -> reusableSurfaceDc?.let { dc -> SelectObject(dc, old) } }
        reusableSurfaceOldBmp = null
        reusableSurfaceBmp?.let { DeleteObject(it) }
        reusableSurfaceBmp = null
        reusableSurfacePixels = null

        val dc = reusableSurfaceDc ?: CreateCompatibleDC(refDc)?.also { reusableSurfaceDc = it } ?: return null
        return memScoped {
            val bmi = alloc<BITMAPINFO>()
            bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
            bmi.bmiHeader.biWidth = allocW
            bmi.bmiHeader.biHeight = -allocH
            bmi.bmiHeader.biPlanes = 1u
            bmi.bmiHeader.biBitCount = 32u
            bmi.bmiHeader.biCompression = BI_RGB.toUInt()
            val bitsPtrVar = alloc<COpaquePointerVar>()
            val bmp = CreateDIBSection(dc, bmi.ptr, DIB_RGB_COLORS.toUInt(), bitsPtrVar.ptr, null, 0u)
            val pixels = bitsPtrVar.value?.reinterpret<UIntVar>()
            if (bmp == null || pixels == null) {
                if (bmp != null) DeleteObject(bmp)
                reusableSurfaceW = 0
                reusableSurfaceH = 0
                return@memScoped null
            }
            reusableSurfaceOldBmp = SelectObject(dc, bmp)
            reusableSurfaceBmp = bmp
            reusableSurfacePixels = pixels
            reusableSurfaceW = allocW
            reusableSurfaceH = allocH
            pixels
        }
    }

    private fun captureWindowPixelsIntoScratch(hwnd: HWND, w: Int, h: Int): CPointer<UIntVar>? {
        if (w <= 0 || h <= 0) return null
        if (scratchSiblingDc == null || scratchSiblingPixels == null || scratchSiblingW < w || scratchSiblingH < h) {
            scratchSiblingOldBmp?.let { old -> scratchSiblingDc?.let { dc -> SelectObject(dc, old) } }
            scratchSiblingOldBmp = null
            scratchSiblingBmp?.let { DeleteObject(it) }
            scratchSiblingBmp = null
            scratchSiblingPixels = null
            val dc = scratchSiblingDc ?: CreateCompatibleDC(null)?.also { scratchSiblingDc = it } ?: return null
            val ok = memScoped {
                val bmi = alloc<BITMAPINFO>()
                bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
                bmi.bmiHeader.biWidth = w
                bmi.bmiHeader.biHeight = -h
                bmi.bmiHeader.biPlanes = 1u
                bmi.bmiHeader.biBitCount = 32u
                bmi.bmiHeader.biCompression = BI_RGB.toUInt()
                val bitsPtrVar = alloc<COpaquePointerVar>()
                val bmp = CreateDIBSection(dc, bmi.ptr, DIB_RGB_COLORS.toUInt(), bitsPtrVar.ptr, null, 0u)
                val pixels = bitsPtrVar.value?.reinterpret<UIntVar>()
                if (bmp == null || pixels == null) {
                    if (bmp != null) DeleteObject(bmp)
                    false
                } else {
                    scratchSiblingOldBmp = SelectObject(dc, bmp)
                    scratchSiblingBmp = bmp
                    scratchSiblingPixels = pixels
                    scratchSiblingW = w
                    scratchSiblingH = h
                    true
                }
            }
            if (!ok) return null
        }
        val dc = scratchSiblingDc ?: return null
        val pixels = scratchSiblingPixels ?: return null
        val count = scratchSiblingW * h
        memset(pixels, 0, (count * 4).toULong())
        PrintWindow(hwnd, dc, PW_RENDERFULLCONTENT_FLAG)
        GdiFlush()
        return pixels
    }
}
