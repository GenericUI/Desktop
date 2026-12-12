package com.nexustools.genericui.windows

import com.nexustools.genericui.style.color.RgbaColor

/**
 * Resolved Win32 ancestor backdrop strategy for a retained child `HWND`.
 *
 * - [solidColor]: Exact opaque/alpha-composited color of the enclosing ancestor chain (or window/titlebar).
 * - [hasGradientOrBackdropFilter]: `true` when any ancestor uses a CSS gradient or `backdrop-filter`.
 * - [hasOverlappingSibling]: `true` when a visible non-empty lower-Z sibling overlaps this `HWND`.
 * - [intersectsAncestorCornerOrBorder]: `true` when this child's rect overlaps a solid ancestor's
 *   border band or rounded-corner cutout region.
 */
internal data class Win32AncestorBackdropPlan(
    val solidColor: RgbaColor,
    val hasGradientOrBackdropFilter: Boolean,
    val hasOverlappingSibling: Boolean,
    val intersectsAncestorCornerOrBorder: Boolean
) {
    /**
     * `true` when the underlying ancestor/sibling surface is non-uniform (gradient, `backdrop-filter`,
     * or overlapping sibling), so rounded opaque controls, cached `"Static"` bitmaps, and `ScrollView`
     * incremental strip scrolling cannot assume a single solid surface color.
     */
    val hasNonSolidSurfaceBackdrop: Boolean
        get() = hasGradientOrBackdropFilter || hasOverlappingSibling

    /**
     * `true` when a transparent child/region must composite ancestor layers / sibling pixels rather
     * than filling a flat [solidColor].
     */
    val needsCompositedBackdrop: Boolean
        get() = hasGradientOrBackdropFilter || hasOverlappingSibling || intersectsAncestorCornerOrBorder
}
