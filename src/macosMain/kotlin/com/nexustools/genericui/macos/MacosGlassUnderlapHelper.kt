@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.macos.impl.MacosLazyGridNativeImpl
import com.nexustools.genericui.macos.impl.MacosLazyListNativeImpl
import com.nexustools.genericui.macos.impl.MacosScrollViewNativeImpl
import com.nexustools.genericui.macos.impl.MacosSelectNativeImpl
import kotlin.math.roundToInt

/**
 * Coordinates macOS 26+ Liquid Glass scroll underlap, floating glass z-order, overlay inset
 * propagation through `LayeredContainer` / column wrappers, and safe non-scrolling flow child
 * offsetting for macOS container implementations.
 */
internal class MacosGlassUnderlapHelper(
    private val host: DesktopBaseContainerNativeImpl<MacosViewHandle>,
    private val tagName: String
) {
    private val lowerTagName: String = tagName.lowercase()
    private val lowerPrefix: String = host.componentClassPrefix.lowercase()
    private val staticIsLayered: Boolean = "layered" in lowerTagName || "layered" in lowerPrefix
    private val staticTagFlexDir: FlexDirection? = when {
        "vstack" in lowerTagName || "vstack" in lowerPrefix -> FlexDirection.COLUMN
        "hstack" in lowerTagName || "hstack" in lowerPrefix -> FlexDirection.ROW
        else -> null
    }
    private val baseFlexBounds = HashMap<DesktopBaseNativeImpl<*>, Rect>()
    private val nonScrollingBaseBounds = HashMap<DesktopBaseNativeImpl<*>, Rect>()
    private var underlapScrollChild: DesktopBaseNativeImpl<*>? = null
    private var underlapFloatingSiblings: List<DesktopBaseNativeImpl<*>> = emptyList()
    private var lastInheritedTop: Float = 0f
    private var lastInheritedBottom: Float = 0f
    private var lastInheritedLeft: Float = 0f
    private var lastInheritedRight: Float = 0f
    private var lastPropagatedAnyOverlay: Boolean = false
    private var cachedNonLayeredEligibleTreeVer: Long = -1L
    private var cachedNonLayeredEligibleAttrVer: Long = -1L
    private var cachedNonLayeredEligibleStyleEngineVer: Long = -1L
    private var cachedNonLayeredEligibleCompStyleVer: Long = -1L
    private var cachedNonLayeredEligibleComputedVer: Long = -1L
    private var cachedNonLayeredEligible: Boolean = false
    private var wasNonScrollingInsetShifted: Boolean = false
    private var lastNonScrollingShiftTop: Int = 0
    private var lastNonScrollingShiftLeft: Int = 0

    private fun isLayeredContainerFast(): Boolean {
        if (staticIsLayered) return true
        val w = host.nativeWidget
        return "gui-layered-container" in w.cachedAllClassTokens || w.cachedIsLayeredAttr
    }

    private fun isNonWrappingColumnContainerFast(): Boolean {
        val attrDir = host.nativeWidget.cachedFlexDirectionAttr
        val dir = attrDir
            ?: host.getComponentStyle()?.flexDirection
            ?: host.resolveEffectiveStyle()?.flexDirection
            ?: host.getComputedStyle()?.flexDirection
            ?: host.getStyleSnapshot().flexDirection
            ?: staticTagFlexDir
            ?: if ("flex-column" in host.nativeWidget.cachedAllClassTokens) FlexDirection.COLUMN else FlexDirection.ROW
        if (dir != FlexDirection.COLUMN && dir != FlexDirection.COLUMN_REVERSE) return false
        val wrap = host.getComponentStyle()?.flexWrap
            ?: host.resolveEffectiveStyle()?.flexWrap
            ?: host.getComputedStyle()?.flexWrap
            ?: host.getStyleSnapshot().flexWrap
            ?: FlexWrap.NOWRAP
        return wrap == FlexWrap.NOWRAP
    }

    private fun computeNonLayeredUnderlapEligibility(): Boolean {
        val children = host.rawChildImplsSnapshot()
        if (children.size < 2) return false
        if (!isNonWrappingColumnContainerFast()) return false
        var visibleCount = 0
        var hasFloatingGlass = false
        var hasFlexibleScrollable = false
        for (raw in children) {
            val child = raw as? DesktopBaseNativeImpl<*> ?: continue
            if (!child.isVisible() || !child.nativeWidget.visible) continue
            visibleCount++
            if (!hasFloatingGlass && isFloatingNativeGlassControl(child)) {
                hasFloatingGlass = true
            }
            if (!hasFlexibleScrollable && isFlexibleScrollableOrWrapper(child)) {
                hasFlexibleScrollable = true
            }
        }
        return visibleCount >= 2 && hasFloatingGlass && hasFlexibleScrollable
    }

    fun applyUnderlapZOrder(ordered: List<DesktopBaseNativeImpl<*>>): List<DesktopBaseNativeImpl<*>> {
        val floating = underlapFloatingSiblings
        if (underlapScrollChild == null || floating.isEmpty()) return ordered
        val back = ArrayList<DesktopBaseNativeImpl<*>>(ordered.size)
        val front = ArrayList<DesktopBaseNativeImpl<*>>(floating.size)
        for (child in ordered) {
            if (floating.any { it === child }) {
                front.add(child)
            } else {
                back.add(child)
            }
        }
        if (front.isEmpty()) return ordered
        return back + front
    }

    fun layoutWithGlassUnderlap(
        width: Float,
        height: Float,
        layoutController: DesktopContainerLayoutController?
    ): Boolean {
        val hw = host.nativeWidget
        val inheritedTop = hw.cachedGlassOverlayTop
        val inheritedBottom = hw.cachedGlassOverlayBottom
        val inheritedLeft = hw.cachedGlassOverlayLeft
        val inheritedRight = hw.cachedGlassOverlayRight

        val overlayChanged = inheritedTop != lastInheritedTop ||
            inheritedBottom != lastInheritedBottom ||
            inheritedLeft != lastInheritedLeft ||
            inheritedRight != lastInheritedRight
        lastInheritedTop = inheritedTop
        lastInheritedBottom = inheritedBottom
        lastInheritedLeft = inheritedLeft
        lastInheritedRight = inheritedRight

        val hasAnyInherited = inheritedTop > 0f || inheritedBottom > 0f || inheritedLeft > 0f || inheritedRight > 0f
        val hasPriorUnderlapState = underlapScrollChild != null ||
            underlapFloatingSiblings.isNotEmpty() ||
            wasNonScrollingInsetShifted
        val glassEnabled = MacosCardNativeImpl.isMacos26GlassSupported() && !host.isHostedInCustomStyleEngine()

        if (!hasAnyInherited && !overlayChanged && !hasPriorUnderlapState) {
            if (!glassEnabled) {
                return layoutController?.layoutInBounds(width, height) ?: true
            }
            if (isLayeredContainerFast()) {
                if (!lastPropagatedAnyOverlay) {
                    return layoutController?.layoutInBounds(width, height) ?: true
                }
            } else {
                val treeVer = hw.subtreeMutationVersion
                val attrVer = hw.subtreeAttrMutationVersion
                val styleEngineVer = DesktopNativeWidget.globalStyleEngineMutationVersion
                val compStyleVer = host.structuralCompStyleVersion
                val computedVer = host.structuralLayoutComputedStyleVersion
                val eligible = if (cachedNonLayeredEligibleTreeVer == treeVer &&
                    cachedNonLayeredEligibleAttrVer == attrVer &&
                    cachedNonLayeredEligibleStyleEngineVer == styleEngineVer &&
                    cachedNonLayeredEligibleCompStyleVer == compStyleVer &&
                    cachedNonLayeredEligibleComputedVer == computedVer
                ) {
                    cachedNonLayeredEligible
                } else {
                    val computed = computeNonLayeredUnderlapEligibility()
                    cachedNonLayeredEligibleTreeVer = treeVer
                    cachedNonLayeredEligibleAttrVer = attrVer
                    cachedNonLayeredEligibleStyleEngineVer = styleEngineVer
                    cachedNonLayeredEligibleCompStyleVer = compStyleVer
                    cachedNonLayeredEligibleComputedVer = computedVer
                    cachedNonLayeredEligible = computed
                    computed
                }
                if (!eligible) {
                    return layoutController?.layoutInBounds(width, height) ?: true
                }
            }
        }

        val logical = host.rawChildImplsSnapshot().filterIsInstance<DesktopBaseNativeImpl<*>>()
        val visChildren = logical.filter { it.isVisible() && it.nativeWidget.visible }

        // 1. LayeredContainer hosts (e.g. TabbedFragment.stageContainer): propagate overlays to fill layers.
        if (isLayeredContainerFast()) {
            clearUnderlapStateIfNeeded(logical, resetBounds = false)
            wasNonScrollingInsetShifted = false
            nonScrollingBaseBounds.clear()
            if (glassEnabled) {
                propagateToLayeredFillLayers(visChildren, inheritedTop, inheritedBottom, inheritedLeft, inheritedRight)
                lastPropagatedAnyOverlay = hasAnyInherited
            } else if (overlayChanged) {
                clearOverlayFromChildren(logical)
                lastPropagatedAnyOverlay = false
            }
            val didLayout = layoutController?.layoutInBounds(width, height) ?: true
            if (!didLayout && overlayChanged && glassEnabled) {
                for (layer in visChildren) {
                    if (!isFillLayerInLayered(layer)) continue
                    if (!isScrollableChild(layer) && layer is DesktopBaseContainerNativeImpl<*>) {
                        val lb = layer.nativeWidget.bounds
                        layer.layoutChildrenInBounds(lb.width.toFloat(), lb.height.toFloat())
                    }
                }
            }
            return didLayout || overlayChanged
        }

        // 2. Non-wrapping column container with single scrollable/wrapper child + floating glass chrome.
        val eligibleContainer = glassEnabled && isNonWrappingColumnContainer(host, tagName)
        val scrollCandidates = if (eligibleContainer) {
            visChildren.withIndex().filter { isFlexibleScrollableOrWrapper(it.value) }
        } else {
            emptyList()
        }

        val matchIdx = if (scrollCandidates.size == 1) scrollCandidates[0].index else -1
        val leading = if (matchIdx >= 0) visChildren.subList(0, matchIdx) else emptyList()
        val trailing = if (matchIdx >= 0) visChildren.subList(matchIdx + 1, visChildren.size) else emptyList()
        val leadingAllGlass = matchIdx >= 0 && leading.all { isFloatingNativeGlassControl(it) }
        val trailingAllGlass = matchIdx >= 0 && trailing.all { isFloatingNativeGlassControl(it) }
        val validChrome = matchIdx >= 0 &&
            (leadingAllGlass || trailingAllGlass) &&
            ((leadingAllGlass && leading.isNotEmpty()) ||
                (trailingAllGlass && trailing.isNotEmpty()) ||
                hasAnyInherited)

        if (validChrome) {
            wasNonScrollingInsetShifted = false
            nonScrollingBaseBounds.clear()
            val containerW = width.roundToInt().coerceAtLeast(1)
            val containerH = height.roundToInt().coerceAtLeast(1)
            val topShift = inheritedTop.roundToInt()
            val bottomShift = inheritedBottom.roundToInt()
            val leftShift = inheritedLeft.roundToInt()
            val rightShift = inheritedRight.roundToInt()
            val scrollTarget = visChildren[matchIdx]

            fun computeFloatingShiftedRect(base: Rect, isLeading: Boolean): Rect {
                val shiftedX = base.x + leftShift
                val maxW = (containerW - rightShift - shiftedX).coerceAtLeast(1)
                val shiftedW = if (leftShift > 0 || rightShift > 0) base.width.coerceAtMost(maxW) else base.width
                val shiftedY = if (isLeading) base.y + topShift else (base.y - bottomShift).coerceAtLeast(0)
                return Rect(shiftedX, shiftedY, shiftedW, base.height)
            }

            fun applyUnderlapAdjustments(
                targetChildren: List<DesktopBaseNativeImpl<*>>?,
                targetRects: Array<Rect?>?
            ): Boolean {
                val applyDirectly = targetChildren == null || targetRects == null
                var anyChanged = false
                val newFloating = ArrayList<DesktopBaseNativeImpl<*>>(leading.size + trailing.size)
                val effectiveRects = HashMap<DesktopBaseNativeImpl<*>, Rect>(leading.size + trailing.size + 1)

                if (applyDirectly) {
                    for (c in logical) {
                        if (c !in baseFlexBounds) {
                            baseFlexBounds[c] = c.nativeWidget.bounds
                        }
                    }
                } else {
                    for (i in targetChildren!!.indices) {
                        val c = targetChildren[i]
                        baseFlexBounds[c] = targetRects!![i] ?: c.nativeWidget.bounds
                    }
                }

                fun updateFloatingChildRect(child: DesktopBaseNativeImpl<*>, targetRect: Rect) {
                    effectiveRects[child] = targetRect
                    if (applyDirectly) {
                        val prev = child.nativeWidget.bounds
                        if (prev != targetRect) {
                            anyChanged = true
                            child.setBounds(targetRect)
                            if (child is DesktopBaseContainerNativeImpl<*>) {
                                child.layoutChildrenInBounds(targetRect.width.toFloat(), targetRect.height.toFloat())
                            }
                        }
                    } else {
                        val idx = targetChildren!!.indexOfFirst { it === child }
                        if (idx >= 0) {
                            targetRects!![idx] = targetRect
                        }
                    }
                }

                if (leadingAllGlass) {
                    for (lead in leading) {
                        val base = baseFlexBounds[lead] ?: lead.nativeWidget.bounds
                        val shifted = computeFloatingShiftedRect(base, isLeading = true)
                        updateFloatingChildRect(lead, shifted)
                        newFloating.add(lead)
                    }
                }
                if (trailingAllGlass) {
                    for (trail in trailing) {
                        val base = baseFlexBounds[trail] ?: trail.nativeWidget.bounds
                        val shifted = computeFloatingShiftedRect(base, isLeading = false)
                        updateFloatingChildRect(trail, shifted)
                        newFloating.add(trail)
                    }
                }

                val sBase = baseFlexBounds[scrollTarget] ?: scrollTarget.nativeWidget.bounds
                val extendTop = leadingAllGlass && (leading.isNotEmpty() || inheritedTop > 0f)
                val extendBottom = trailingAllGlass && (trailing.isNotEmpty() || inheritedBottom > 0f)
                val extendLeft = inheritedLeft > 0f
                val extendRight = inheritedRight > 0f
                val newTop = if (extendTop) minOf(sBase.y, 0) else sBase.y
                val newBottom = if (extendBottom) maxOf(sBase.bottom, containerH) else sBase.bottom
                val newLeft = if (extendLeft) minOf(sBase.x, 0) else sBase.x
                val newRight = if (extendRight) maxOf(sBase.right, containerW) else sBase.right
                val extendedSBounds = Rect(
                    x = newLeft,
                    y = newTop,
                    width = (newRight - newLeft).coerceAtLeast(1),
                    height = (newBottom - newTop).coerceAtLeast(1)
                )

                val autoTop = if (extendTop) {
                    val leadingBottom = leading.maxOfOrNull {
                        val r = effectiveRects[it] ?: baseFlexBounds[it] ?: it.nativeWidget.bounds
                        r.bottom + it.nativeWidget.margin.bottom
                    } ?: newTop
                    maxOf(inheritedTop, (leadingBottom - newTop).toFloat().coerceAtLeast(0f))
                } else {
                    0f
                }
                val autoBottom = if (extendBottom) {
                    val trailingTop = trailing.minOfOrNull {
                        val r = effectiveRects[it] ?: baseFlexBounds[it] ?: it.nativeWidget.bounds
                        r.y - it.nativeWidget.margin.top
                    } ?: newBottom
                    maxOf(inheritedBottom, (newBottom - trailingTop).toFloat().coerceAtLeast(0f))
                } else {
                    0f
                }
                val autoLeft = if (extendLeft) inheritedLeft else 0f
                val autoRight = if (extendRight) inheritedRight else 0f

                val prevOrderChanged = underlapScrollChild !== scrollTarget ||
                    underlapFloatingSiblings.size != newFloating.size ||
                    underlapFloatingSiblings.indices.any { underlapFloatingSiblings[it] !== newFloating[it] }
                underlapScrollChild = scrollTarget
                underlapFloatingSiblings = newFloating

                propagateOverlayToTarget(scrollTarget, autoTop, autoBottom, autoLeft, autoRight)
                if (isScrollableChild(scrollTarget)) {
                    setChildScrollAutoInsets(scrollTarget, autoTop, autoBottom, autoLeft, autoRight)
                }

                if (applyDirectly) {
                    val sBoundsChanged = scrollTarget.nativeWidget.bounds != extendedSBounds
                    if (sBoundsChanged) {
                        scrollTarget.setBounds(extendedSBounds)
                    }
                    if (scrollTarget is DesktopBaseContainerNativeImpl<*> &&
                        (sBoundsChanged || overlayChanged || prevOrderChanged || layoutController == null)
                    ) {
                        scrollTarget.layoutChildrenInBounds(
                            extendedSBounds.width.toFloat(),
                            extendedSBounds.height.toFloat()
                        )
                    }
                    return prevOrderChanged || sBoundsChanged || anyChanged
                } else {
                    val scrollIdx = targetChildren!!.indexOfFirst { it === scrollTarget }
                    if (scrollIdx >= 0) {
                        targetRects!![scrollIdx] = extendedSBounds
                    }
                    return true
                }
            }

            baseFlexBounds.keys.retainAll { it in logical }
            var ranBeforeApply = false
            val didLayout = if (layoutController != null) {
                layoutController.layoutInBounds(width, height) { layoutChildren, rects ->
                    ranBeforeApply = true
                    applyUnderlapAdjustments(layoutChildren, rects)
                }
            } else {
                true
            }
            if (!ranBeforeApply) {
                val directChanged = applyUnderlapAdjustments(null, null)
                return didLayout || overlayChanged || directChanged
            }
            return didLayout || overlayChanged
        }

        // 3. Not in scrollable underlap mode: restore any prior underlap bounds first.
        val hadActiveUnderlap = clearUnderlapStateIfNeeded(logical, resetBounds = true)

        if (hasAnyInherited && glassEnabled) {
            if (visChildren.size == 1 && visChildren[0] is MacosTabContainerNativeImpl) {
                val didLayout = layoutController?.layoutInBounds(width, height) ?: true
                val onlyTab = visChildren[0]
                writeGlassOverlayAttributes(onlyTab, inheritedTop, inheritedBottom, inheritedLeft, inheritedRight)
                if (!didLayout && overlayChanged) {
                    val tb = onlyTab.nativeWidget.bounds
                    (onlyTab as DesktopBaseContainerNativeImpl<*>).layoutChildrenInBounds(tb.width.toFloat(), tb.height.toFloat())
                }
                return didLayout || overlayChanged || hadActiveUnderlap
            }

            if (isNonWrappingRowContainer(host, tagName) &&
                visChildren.any { isFlexibleScrollableOrWrapper(it) }
            ) {
                wasNonScrollingInsetShifted = false
                lastNonScrollingShiftTop = 0
                lastNonScrollingShiftLeft = 0
                nonScrollingBaseBounds.clear()
                for (i in visChildren.indices) {
                    val c = visChildren[i]
                    if (isFlexibleScrollableOrWrapper(c)) {
                        val childLeft = if (i == 0) inheritedLeft else 0f
                        val childRight = if (i == visChildren.lastIndex) inheritedRight else 0f
                        propagateOverlayToTarget(c, inheritedTop, inheritedBottom, childLeft, childRight)
                    } else {
                        clearOverlayFromChildren(listOf(c))
                    }
                }
                lastPropagatedAnyOverlay = true
                val didLayout = layoutController?.layoutInBounds(width, height) ?: true
                if (!didLayout && (overlayChanged || hadActiveUnderlap)) {
                    for (c in visChildren) {
                        if (isFlexibleScrollableOrWrapper(c) &&
                            !isScrollableChild(c) &&
                            c is DesktopBaseContainerNativeImpl<*>
                        ) {
                            val cb = c.nativeWidget.bounds
                            c.layoutChildrenInBounds(cb.width.toFloat(), cb.height.toFloat())
                        }
                    }
                }
                return didLayout || overlayChanged || hadActiveUnderlap
            }

            // Offset non-scrolling flow children clear of inherited glass chrome overlays.
            val topShift = inheritedTop.roundToInt().coerceAtLeast(0)
            val bottomShift = inheritedBottom.roundToInt().coerceAtLeast(0)
            val leftShift = inheritedLeft.roundToInt().coerceAtLeast(0)
            val rightShift = inheritedRight.roundToInt().coerceAtLeast(0)
            val safeW = (width - leftShift - rightShift).coerceAtLeast(1f)
            val safeH = (height - topShift - bottomShift).coerceAtLeast(1f)

            var ranShiftBeforeApply = false
            val didLayout = if (layoutController != null) {
                layoutController.layoutInBounds(safeW, safeH) { layoutChildren, rects ->
                    ranShiftBeforeApply = true
                    nonScrollingBaseBounds.keys.retainAll { it in logical }
                    clearOverlayFromChildren(logical)
                    for (i in layoutChildren.indices) {
                        val c = layoutChildren[i]
                        val base = rects[i] ?: c.nativeWidget.bounds
                        nonScrollingBaseBounds[c] = base
                        if (rects[i] != null) {
                            rects[i] = Rect(base.x + leftShift, base.y + topShift, base.width, base.height)
                        }
                    }
                    wasNonScrollingInsetShifted = true
                    lastNonScrollingShiftTop = topShift
                    lastNonScrollingShiftLeft = leftShift
                }
            } else {
                true
            }
            if (!ranShiftBeforeApply) {
                nonScrollingBaseBounds.keys.retainAll { it in logical }
                for (c in logical) {
                    if (c !in nonScrollingBaseBounds) {
                        nonScrollingBaseBounds[c] = c.nativeWidget.bounds
                    }
                }
                val shiftChanged = !wasNonScrollingInsetShifted ||
                    topShift != lastNonScrollingShiftTop ||
                    leftShift != lastNonScrollingShiftLeft
                if (layoutController == null || shiftChanged || overlayChanged || hadActiveUnderlap) {
                    clearOverlayFromChildren(logical)
                    for (c in logical) {
                        val base = nonScrollingBaseBounds[c] ?: c.nativeWidget.bounds
                        val shifted = Rect(base.x + leftShift, base.y + topShift, base.width, base.height)
                        if (c.nativeWidget.bounds != shifted) {
                            c.setBounds(shifted)
                            if (c is DesktopBaseContainerNativeImpl<*>) {
                                c.layoutChildrenInBounds(shifted.width.toFloat(), shifted.height.toFloat())
                            }
                        } else if (overlayChanged && c is DesktopBaseContainerNativeImpl<*>) {
                            c.layoutChildrenInBounds(shifted.width.toFloat(), shifted.height.toFloat())
                        }
                    }
                    wasNonScrollingInsetShifted = true
                    lastNonScrollingShiftTop = topShift
                    lastNonScrollingShiftLeft = leftShift
                    return true
                }
            }
            return didLayout || overlayChanged || hadActiveUnderlap
        }

        // 4. Plain container without inherited overlay or glass chrome underlap.
        lastPropagatedAnyOverlay = false
        val didLayout = layoutController?.layoutInBounds(width, height) ?: true
        val wasShifted = wasNonScrollingInsetShifted
        if (wasShifted) {
            wasNonScrollingInsetShifted = false
            lastNonScrollingShiftTop = 0
            lastNonScrollingShiftLeft = 0
            nonScrollingBaseBounds.clear()
        }
        if (overlayChanged || wasShifted || hadActiveUnderlap) {
            clearOverlayFromChildren(logical)
            if (!didLayout) {
                for (c in logical) {
                    if (c is DesktopBaseContainerNativeImpl<*>) {
                        val cb = c.nativeWidget.bounds
                        c.layoutChildrenInBounds(cb.width.toFloat(), cb.height.toFloat())
                    }
                }
            }
        }
        return didLayout || overlayChanged || wasShifted || hadActiveUnderlap
    }

    private fun clearUnderlapStateIfNeeded(
        logical: List<DesktopBaseNativeImpl<*>>,
        resetBounds: Boolean
    ): Boolean {
        val hadActive = underlapScrollChild != null || underlapFloatingSiblings.isNotEmpty()
        if (!hadActive) return false
        if (resetBounds) {
            for (c in logical) {
                val base = baseFlexBounds[c]
                if (base != null && c.nativeWidget.bounds != base) {
                    c.setBounds(base)
                    if (c is DesktopBaseContainerNativeImpl<*>) {
                        c.layoutChildrenInBounds(base.width.toFloat(), base.height.toFloat())
                    }
                }
            }
        }
        clearOverlayFromChildren(logical)
        underlapScrollChild = null
        underlapFloatingSiblings = emptyList()
        return true
    }

    private fun clearOverlayFromChildren(logical: List<DesktopBaseNativeImpl<*>>) {
        for (c in logical) {
            if (isScrollableChild(c)) {
                setChildScrollAutoInsets(c, 0f, 0f, 0f, 0f)
            } else if (c is DesktopBaseContainerNativeImpl<*> || c is MacosTabContainerNativeImpl) {
                writeGlassOverlayAttributes(c, 0f, 0f, 0f, 0f)
            }
        }
    }

    private fun propagateToLayeredFillLayers(
        visChildren: List<DesktopBaseNativeImpl<*>>,
        top: Float,
        bottom: Float,
        left: Float,
        right: Float
    ) {
        for (layer in visChildren) {
            if (!isFillLayerInLayered(layer)) continue
            propagateOverlayToTarget(layer, top, bottom, left, right)
        }
    }

    private fun propagateOverlayToTarget(
        target: DesktopBaseNativeImpl<*>,
        top: Float,
        bottom: Float,
        left: Float,
        right: Float
    ) {
        if (isScrollableChild(target)) {
            setChildScrollAutoInsets(target, top, bottom, left, right)
        } else if (target is DesktopBaseContainerNativeImpl<*> || target is MacosTabContainerNativeImpl) {
            writeGlassOverlayAttributes(target, top, bottom, left, right)
        }
    }

    internal companion object {
        fun setChildScrollAutoInsets(
            scrollImpl: DesktopBaseNativeImpl<*>,
            autoTop: Float,
            autoBottom: Float,
            autoLeft: Float = 0f,
            autoRight: Float = 0f
        ) {
            val w = scrollImpl.nativeWidget
            val newTop = autoTop.coerceAtLeast(0f)
            val newBottom = autoBottom.coerceAtLeast(0f)
            val newLeft = autoLeft.coerceAtLeast(0f)
            val newRight = autoRight.coerceAtLeast(0f)
            val curTop = w.cachedAutoGlassInsetTop.let { if (it.isNaN()) 0f else it }
            val curBottom = w.cachedAutoGlassInsetBottom.let { if (it.isNaN()) 0f else it }
            val curLeft = w.cachedAutoGlassInsetLeft.let { if (it.isNaN()) 0f else it }
            val curRight = w.cachedAutoGlassInsetRight.let { if (it.isNaN()) 0f else it }
            if (curTop == newTop && curBottom == newBottom && curLeft == newLeft && curRight == newRight) {
                return
            }
            val attrs = w.attributes
            if (newTop != curTop) {
                if (newTop > 0f) attrs["appleAutoGlassInsetTop"] = newTop else attrs.remove("appleAutoGlassInsetTop")
            }
            if (newBottom != curBottom) {
                if (newBottom > 0f) attrs["appleAutoGlassInsetBottom"] = newBottom else attrs.remove("appleAutoGlassInsetBottom")
            }
            if (newLeft != curLeft) {
                if (newLeft > 0f) attrs["appleAutoGlassInsetLeft"] = newLeft else attrs.remove("appleAutoGlassInsetLeft")
            }
            if (newRight != curRight) {
                if (newRight > 0f) attrs["appleAutoGlassInsetRight"] = newRight else attrs.remove("appleAutoGlassInsetRight")
            }
            scrollImpl.onAutoGlassContentInsetsChanged(newTop, newBottom, newLeft, newRight)
        }

        fun writeGlassOverlayAttributes(
            target: DesktopBaseNativeImpl<*>,
            top: Float,
            bottom: Float,
            left: Float,
            right: Float
        ) {
            val w = target.nativeWidget
            val newTop = top.coerceAtLeast(0f)
            val newBottom = bottom.coerceAtLeast(0f)
            val newLeft = left.coerceAtLeast(0f)
            val newRight = right.coerceAtLeast(0f)
            val curTop = w.cachedGlassOverlayTop
            val curBottom = w.cachedGlassOverlayBottom
            val curLeft = w.cachedGlassOverlayLeft
            val curRight = w.cachedGlassOverlayRight
            if (curTop == newTop && curBottom == newBottom && curLeft == newLeft && curRight == newRight) {
                return
            }
            val attrs = w.attributes
            if (newTop != curTop) {
                if (newTop > 0f) attrs["appleGlassOverlayTop"] = newTop else attrs.remove("appleGlassOverlayTop")
            }
            if (newBottom != curBottom) {
                if (newBottom > 0f) attrs["appleGlassOverlayBottom"] = newBottom else attrs.remove("appleGlassOverlayBottom")
            }
            if (newLeft != curLeft) {
                if (newLeft > 0f) attrs["appleGlassOverlayLeft"] = newLeft else attrs.remove("appleGlassOverlayLeft")
            }
            if (newRight != curRight) {
                if (newRight > 0f) attrs["appleGlassOverlayRight"] = newRight else attrs.remove("appleGlassOverlayRight")
            }
        }

        fun isLayeredContainer(c: DesktopBaseNativeImpl<*>, tagHint: String = ""): Boolean {
            val tag = tagHint.ifEmpty { c.nativeWidget.attributes["tagName"] as? String ?: "" }
            if (tag.contains("layered", ignoreCase = true) ||
                c.componentClassPrefix.contains("layered", ignoreCase = true)
            ) {
                return true
            }
            return "gui-layered-container" in c.nativeWidget.cachedAllClassTokens || c.nativeWidget.cachedIsLayeredAttr
        }

        fun isFillLayerInLayered(c: DesktopBaseNativeImpl<*>): Boolean {
            val mode = (c.nativeWidget.attributes["layerSizingMode"] as? String)?.trim()
            if (mode != null && mode.equals("FLOAT", ignoreCase = true)) return false
            return "gui-layer-float" !in c.nativeWidget.cachedAllClassTokens
        }

        fun isScrollableChild(c: DesktopBaseNativeImpl<*>): Boolean =
            c.participatesInGlassUnderscroll ||
                c is MacosScrollViewNativeImpl ||
                c is MacosLazyListNativeImpl ||
                c is MacosLazyGridNativeImpl

        fun hasOpaqueOrCardSurface(c: DesktopBaseNativeImpl<*>): Boolean = when (c) {
            is MacosCardNativeImpl -> true
            is MacosContainerNativeImpl -> c.hasSemanticOrCustomSurface()
            is MacosStyledContainerNativeImpl -> c.hasOpaqueSurfaceForGlass()
            else -> false
        }

        fun resolveEffectiveFlexDirection(c: DesktopBaseNativeImpl<*>, tagHint: String = ""): FlexDirection {
            val attrDir = when (val raw = c.nativeWidget.attributes["flexDirection"]) {
                is FlexDirection -> raw
                is String -> when {
                    raw.trim().equals("column", ignoreCase = true) -> FlexDirection.COLUMN
                    raw.trim().equals("column-reverse", ignoreCase = true) ||
                        raw.trim().equals("column_reverse", ignoreCase = true) -> FlexDirection.COLUMN_REVERSE
                    raw.trim().equals("row", ignoreCase = true) -> FlexDirection.ROW
                    raw.trim().equals("row-reverse", ignoreCase = true) ||
                        raw.trim().equals("row_reverse", ignoreCase = true) -> FlexDirection.ROW_REVERSE
                    else -> null
                }
                else -> null
            }
            attrDir?.let { return it }
            c.getComponentStyle()?.flexDirection?.let { return it }
            c.resolveEffectiveStyle()?.flexDirection?.let { return it }
            c.getComputedStyle()?.flexDirection?.let { return it }
            c.getStyleSnapshot().flexDirection?.let { return it }
            val tag = tagHint.ifEmpty { c.nativeWidget.attributes["tagName"] as? String ?: "" }
            val prefix = c.componentClassPrefix
            return when {
                tag.contains("vstack", ignoreCase = true) || prefix.contains("vstack", ignoreCase = true) -> FlexDirection.COLUMN
                tag.contains("hstack", ignoreCase = true) || prefix.contains("hstack", ignoreCase = true) -> FlexDirection.ROW
                "flex-column" in c.nativeWidget.cachedAllClassTokens -> FlexDirection.COLUMN
                else -> FlexDirection.ROW
            }
        }

        private fun resolveEffectiveFlexWrap(c: DesktopBaseNativeImpl<*>): FlexWrap =
            c.getComponentStyle()?.flexWrap
                ?: c.resolveEffectiveStyle()?.flexWrap
                ?: c.getComputedStyle()?.flexWrap
                ?: c.getStyleSnapshot().flexWrap
                ?: FlexWrap.NOWRAP

        fun isNonWrappingColumnContainer(c: DesktopBaseNativeImpl<*>, tagHint: String = ""): Boolean {
            val dir = resolveEffectiveFlexDirection(c, tagHint)
            if (dir != FlexDirection.COLUMN && dir != FlexDirection.COLUMN_REVERSE) return false
            return resolveEffectiveFlexWrap(c) == FlexWrap.NOWRAP
        }

        fun isNonWrappingRowContainer(c: DesktopBaseNativeImpl<*>, tagHint: String = ""): Boolean {
            val dir = resolveEffectiveFlexDirection(c, tagHint)
            if (dir != FlexDirection.ROW && dir != FlexDirection.ROW_REVERSE) return false
            return resolveEffectiveFlexWrap(c) == FlexWrap.NOWRAP
        }

        fun isFloatingNativeGlassControl(c: DesktopBaseNativeImpl<*>): Boolean {
            if (c.isFloatingGlassChrome) return true
            if (c is MacosButtonNativeImpl) {
                return c.usesGlassBezel()
            }
            if (c is MacosSelectNativeImpl) {
                return !c.isHostedInCustomStyleEngine() && MacosCardNativeImpl.isMacos26GlassSupported()
            }
            if (c is DesktopBaseContainerNativeImpl<*> &&
                !hasOpaqueOrCardSurface(c)
            ) {
                var visibleCount = 0
                for (raw in c.rawChildImplsSnapshot()) {
                    val kid = raw as? DesktopBaseNativeImpl<*> ?: continue
                    if (!kid.isVisible() || !kid.nativeWidget.visible) continue
                    visibleCount++
                    if (!isFloatingNativeGlassControl(kid)) return false
                }
                return visibleCount > 0
            }
            return false
        }

        fun isFlexibleScrollableOrWrapper(c: DesktopBaseNativeImpl<*>): Boolean {
            if (isScrollableChild(c)) {
                val comp = c.getComponentStyle()
                val eff = c.resolveEffectiveStyle()
                val snap = c.getStyleSnapshot()
                val explicitGrow = comp?.flexGrow ?: eff?.flexGrow ?: 0f
                if (explicitGrow > 0f || (snap.flexGrow?.factor ?: 0) > 0 || snap.flexFill) return true
                val hLen = comp?.height ?: eff?.height
                if (hLen != null) {
                    return hLen.unit == CssUnit.PERCENT || hLen.unit == CssUnit.VH
                }
                return (snap.flexShrink?.factor ?: 1) > 0
            }
            if (c is MacosTabContainerNativeImpl) {
                return c.activeTabContentImpl()?.let { isFlexibleScrollableOrWrapper(it) } == true
            }
            if (c is DesktopBaseContainerNativeImpl<*> && !hasOpaqueOrCardSurface(c)) {
                val rawKids = c.rawChildImplsSnapshot()
                if (isLayeredContainer(c)) {
                    for (raw in rawKids) {
                        val kid = raw as? DesktopBaseNativeImpl<*> ?: continue
                        if (!kid.isVisible() || !kid.nativeWidget.visible) continue
                        if (isFillLayerInLayered(kid) && isFlexibleScrollableOrWrapper(kid)) return true
                    }
                    return false
                }
                if (isNonWrappingColumnContainer(c) || isNonWrappingRowContainer(c)) {
                    for (raw in rawKids) {
                        val kid = raw as? DesktopBaseNativeImpl<*> ?: continue
                        if (!kid.isVisible() || !kid.nativeWidget.visible) continue
                        if (isFlexibleScrollableOrWrapper(kid)) return true
                    }
                    return false
                }
                var singleVisible: DesktopBaseNativeImpl<*>? = null
                for (raw in rawKids) {
                    val kid = raw as? DesktopBaseNativeImpl<*> ?: continue
                    if (!kid.isVisible() || !kid.nativeWidget.visible) continue
                    if (singleVisible != null) return false
                    singleVisible = kid
                }
                return singleVisible != null && isFlexibleScrollableOrWrapper(singleVisible)
            }
            return false
        }
    }
}
