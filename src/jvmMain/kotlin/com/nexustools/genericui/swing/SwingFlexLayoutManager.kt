package com.nexustools.genericui.swing

import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssResolveContext
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.layout.BrowserLayoutEngine
import com.nexustools.genericui.style.layout.ComputedLayoutBox
import com.nexustools.genericui.style.layout.IntrinsicSizeMeasurer
import com.nexustools.genericui.style.layout.LayoutNodeAdapter
import com.nexustools.genericui.style.layout.LayoutStyleSnapshot
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.Insets
import java.awt.LayoutManager2
import javax.swing.AbstractButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.JLabel
import javax.swing.JScrollPane
import javax.swing.JTable
import javax.swing.JTextField
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Full CSS Flexbox, Bootstrap 12-column grid, Block/Inline flow, Absolute/Fixed positioning,
 * and `LayeredContainer` Z-order stacking [LayoutManager2] for Swing containers.
 *
 * Delegates box-model & flexbox math to [BrowserLayoutEngine] while measuring Swing leaf controls
 * accurately (including multi-line wrapped typography/markdown and width-constrained nested layouts)
 * and preventing single-axis `0px` collapse when only one dimension is specified.
 */
internal class SwingFlexLayoutManager(
    private val hostNativeImpl: SwingBaseNativeImpl? = null,
    private val defaultDisplay: CssDisplay? = null,
    private val defaultFlexDirection: com.nexustools.genericui.enums.bootstrap.FlexDirection? = null,
    private val defaultGapPx: Int = 0,
    private val defaultPadding: EdgeInsets = EdgeInsets.ZERO,
    private val isLayeredHost: Boolean = false
) : LayoutManager2 {

    private var activeRootContainer: Container? = null
    private var reorderedDuringPass: Boolean = false
    private var measureIndefiniteColumnHeight: Boolean = false
    private val activeMeasuringNodes = HashSet<Component>()

    override fun addLayoutComponent(name: String?, comp: Component?) {}

    override fun addLayoutComponent(comp: Component?, constraints: Any?) {}

    override fun removeLayoutComponent(comp: Component?) {}

    override fun invalidateLayout(target: Container?) {}

    override fun getLayoutAlignmentX(target: Container?): Float = 0.5f

    override fun getLayoutAlignmentY(target: Container?): Float = 0.0f

    override fun minimumLayoutSize(parent: Container): Dimension {
        val style = buildSnapshotFor(parent, viewportW = 800, viewportH = 600, isLayoutRoot = true)
        val insets = resolveEffectiveInsets(parent, style)
        val ctx = CssResolveContext(viewportWidthPx = 800f, viewportHeightPx = 600f)
        val minW = style.minWidth?.resolvePx(ctx)?.roundToInt() ?: 0
        val minH = style.minHeight?.resolvePx(ctx)?.roundToInt() ?: 0
        return Dimension(max(minW, insets.left + insets.right), max(minH, insets.top + insets.bottom))
    }

    override fun maximumLayoutSize(target: Container): Dimension = Dimension(Int.MAX_VALUE, Int.MAX_VALUE)

    override fun preferredLayoutSize(parent: Container): Dimension {
        val availW = resolveReferenceWidth(parent)
        val availH = resolveReferenceHeight(parent)
        return measurePreferredSize(parent, availW, availH, shrinkWrapWidth = true)
    }

    internal fun isActivelyMeasuring(node: Component): Boolean = node in activeMeasuringNodes

    fun measurePreferredSize(
        parent: Container,
        availableWidthPx: Int,
        availableHeightPx: Int,
        shrinkWrapWidth: Boolean = false
    ): Dimension {
        if (!activeMeasuringNodes.add(parent)) {
            val expW = resolveExplicitWidth(parent) ?: parent.width.takeIf { it > 0 } ?: 1
            val expH = resolveExplicitHeight(parent) ?: parent.height.takeIf { it > 0 } ?: 1
            return Dimension(expW.coerceAtLeast(1), expH.coerceAtLeast(1))
        }
        return try {
            val safeAvailW = availableWidthPx.coerceAtLeast(1)
            val safeAvailH = availableHeightPx.coerceAtLeast(0)
            val cacheKey = (safeAvailW.toLong() shl 32) or
                ((safeAvailH.toLong() and 0x7FFFFFFFL) shl 1) or
                (if (shrinkWrapWidth) 1L else 0L)
            activeLayoutPassCache.get()?.preferredSizeCache?.get(parent)?.get(cacheKey)?.let { cached ->
                return Dimension(cached.width, cached.height)
            }
            withLayoutPassCache {
                val engine = createEngine(parent, measureMode = true)
                // Use viewport height 0 when container height is auto so BrowserLayoutEngine computes tight maxBottom
                val rootSnapshot = buildSnapshotFor(parent, safeAvailW, safeAvailH.coerceAtLeast(1), isLayoutRoot = true, measureMode = true)
                val explicitRootW = resolveRootExplicitWidth(parent, rootSnapshot, safeAvailW)
                val explicitRootH = resolveRootExplicitHeight(parent, rootSnapshot, safeAvailH)

                val computeW = explicitRootW ?: safeAvailW
                val computeH = explicitRootH ?: 0

                val isColumnFlexRoot = (rootSnapshot.display == CssDisplay.FLEX || rootSnapshot.display == CssDisplay.INLINE_FLEX) &&
                    (rootSnapshot.flexDirection == com.nexustools.genericui.enums.bootstrap.FlexDirection.COLUMN ||
                        rootSnapshot.flexDirection == com.nexustools.genericui.enums.bootstrap.FlexDirection.COLUMN_REVERSE)
                val prevIndefiniteCol = measureIndefiniteColumnHeight
                measureIndefiniteColumnHeight = (explicitRootH == null && isColumnFlexRoot)
                val layoutBox = try {
                    engine.computeLayout(parent, Rect(0, 0, computeW, computeH))
                } finally {
                    measureIndefiniteColumnHeight = prevIndefiniteCol
                }
                val children = logicalChildrenOf(parent)
                val childResults = layoutBox.children

                var maxChildRight = layoutBox.contentBox.x
                var maxChildBottom = layoutBox.contentBox.y
                var visibleCount = 0
                for (i in children.indices) {
                    val box = childResults.getOrNull(i) ?: continue
                    if (!box.isVisibleInLayout) continue
                    visibleCount++
                    maxChildRight = max(maxChildRight, box.borderBox.right + box.margin.right)
                    maxChildBottom = max(maxChildBottom, box.borderBox.bottom + box.margin.bottom)
                }

                val insets = resolveEffectiveInsets(parent, rootSnapshot)
                val contentUsedW = if (visibleCount > 0) (maxChildRight - layoutBox.contentBox.x).coerceAtLeast(0) else 0
                val contentUsedH = if (visibleCount > 0) (maxChildBottom - layoutBox.contentBox.y).coerceAtLeast(0) else 0

                val outW = when {
                    explicitRootW != null -> explicitRootW
                    !shrinkWrapWidth -> computeW
                    else -> {
                        // For vertical/block containers inside shrink-wrap contexts, ask each visible flow child its natural width
                        val isColumnOrBlock = rootSnapshot.display == CssDisplay.BLOCK ||
                            rootSnapshot.flexDirection == com.nexustools.genericui.enums.bootstrap.FlexDirection.COLUMN ||
                            rootSnapshot.flexDirection == com.nexustools.genericui.enums.bootstrap.FlexDirection.COLUMN_REVERSE
                        if (isColumnOrBlock && !isEffectivelyLayered(parent, rootSnapshot)) {
                            var widest = contentUsedW
                            val innerAvailW = (computeW - insets.left - insets.right).coerceAtLeast(1)
                            for (child in children) {
                                if (!child.isVisible) continue
                                val cSnap = buildSnapshotFor(child, innerAvailW, safeAvailH.coerceAtLeast(1), isLayoutRoot = false)
                                if (cSnap.display == CssDisplay.NONE) continue
                                val intrinsic = SwingIntrinsicSizeMeasurer.measureIntrinsicSize(child, innerAvailW, safeAvailH.coerceAtLeast(1))
                                val wSpec = cSnap.width?.resolvePx(referencePx = innerAvailW.toFloat(), viewportWidthPx = computeW.toFloat(), viewportHeightPx = safeAvailH.coerceAtLeast(1).toFloat())?.roundToInt()
                                val mL = cSnap.marginLeft?.resolvePx(referencePx = innerAvailW.toFloat())?.roundToInt() ?: 0
                                val mR = cSnap.marginRight?.resolvePx(referencePx = innerAvailW.toFloat())?.roundToInt() ?: 0
                                val cW = max(wSpec ?: intrinsic.width, 0) + mL + mR
                                if (cW > widest) widest = cW
                            }
                            widest + insets.left + insets.right
                        } else if (
                            (rootSnapshot.display == CssDisplay.FLEX || rootSnapshot.display == CssDisplay.INLINE_FLEX) &&
                            !isEffectivelyLayered(parent, rootSnapshot)
                        ) {
                            val innerAvailW = (computeW - insets.left - insets.right).coerceAtLeast(1)
                            var hasFlexGrowChild = false
                            var flowChildCount = 0
                            var naturalRowW = insets.left + insets.right
                            for (child in children) {
                                if (!child.isVisible) continue
                                val cSnap = buildSnapshotFor(child, innerAvailW, safeAvailH.coerceAtLeast(1), isLayoutRoot = false)
                                if (cSnap.display == CssDisplay.NONE) continue
                                if (cSnap.position == CssPosition.ABSOLUTE || cSnap.position == CssPosition.FIXED) continue
                                flowChildCount++
                                if (cSnap.flexGrow > 0f) hasFlexGrowChild = true
                                val intrinsic = SwingIntrinsicSizeMeasurer.measureIntrinsicSize(
                                    child,
                                    innerAvailW,
                                    safeAvailH.coerceAtLeast(1)
                                )
                                val wSpec = cSnap.width?.resolvePx(
                                    referencePx = innerAvailW.toFloat(),
                                    viewportWidthPx = computeW.toFloat(),
                                    viewportHeightPx = safeAvailH.coerceAtLeast(1).toFloat()
                                )?.roundToInt()
                                val minW = cSnap.minWidth?.resolvePx(
                                    referencePx = innerAvailW.toFloat(),
                                    viewportWidthPx = computeW.toFloat(),
                                    viewportHeightPx = safeAvailH.coerceAtLeast(1).toFloat()
                                )?.roundToInt() ?: 0
                                val mL = cSnap.marginLeft?.resolvePx(referencePx = innerAvailW.toFloat())?.roundToInt() ?: 0
                                val mR = cSnap.marginRight?.resolvePx(referencePx = innerAvailW.toFloat())?.roundToInt() ?: 0
                                naturalRowW += max(wSpec ?: intrinsic.width, minW).coerceAtLeast(0) + mL + mR
                            }
                            if (flowChildCount > 1) {
                                naturalRowW += (flowChildCount - 1) * rootSnapshot.columnGapPx
                            }
                            val measuredUsedW = max(contentUsedW + insets.left + insets.right, insets.left + insets.right)
                            if (hasFlexGrowChild) {
                                max(minOf(measuredUsedW, naturalRowW), insets.left + insets.right)
                            } else {
                                measuredUsedW
                            }
                        } else {
                            max(contentUsedW + insets.left + insets.right, insets.left + insets.right)
                        }
                    }
                }.coerceAtLeast(1)

                val outH = (explicitRootH ?: (contentUsedH + insets.top + insets.bottom)).coerceAtLeast(1)
                activeLayoutPassCache.get()?.preferredSizeCache
                    ?.getOrPut(parent) { HashMap(4) }
                    ?.set(cacheKey, Dimension(outW, outH))
                Dimension(outW, outH)
            }
        } finally {
            activeMeasuringNodes.remove(parent)
        }
    }

    override fun layoutContainer(parent: Container) {
        withLayoutPassCache {
            val w = parent.width.takeIf { it > 0 } ?: resolveExplicitWidth(parent) ?: parent.preferredSize?.width ?: 0
            val h = parent.height.takeIf { it > 0 } ?: resolveExplicitHeight(parent) ?: parent.preferredSize?.height ?: 0
            if (w <= 0 && h <= 0) return@withLayoutPassCache
            val safeW = w.coerceAtLeast(1)
            val safeH = h.coerceAtLeast(1)

            val hostContainer = (parent as? JComponent)
                ?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseContainerNativeImpl
            val engine = createEngine(parent, measureMode = false)
            var result = engine.computeLayout(parent, Rect(0, 0, safeW, safeH))
            val children = logicalChildrenOf(parent)
            var rootSnapshot = buildSnapshotFor(parent, safeW, safeH, isLayoutRoot = true)

            fun computeContentExtents(box: ComputedLayoutBox, pad: EdgeInsets): Pair<Int, Int> {
                var maxRight = box.paddingBox.x
                var maxBottom = box.paddingBox.y
                for (cb in box.children) {
                    if (!cb.isVisibleInLayout) continue
                    maxRight = max(maxRight, cb.borderBox.right + cb.margin.right)
                    maxBottom = max(maxBottom, cb.borderBox.bottom + cb.margin.bottom)
                }
                val extW = (maxRight - box.paddingBox.x + pad.right).coerceAtLeast(0)
                val extH = (maxBottom - box.paddingBox.y + pad.bottom).coerceAtLeast(0)
                return extW to extH
            }

            var layoutAvailW = safeW
            var layoutAvailH = safeH
            var (contentExtentW, contentExtentH) = computeContentExtents(result, rootSnapshot.padding)
            if (hostContainer != null) {
                val (vGutter, hGutter) = hostContainer.overflowScrollSupport.computeScrollbarGutter(
                    availWidth = result.paddingBox.width,
                    availHeight = result.paddingBox.height,
                    contentWidth = contentExtentW,
                    contentHeight = contentExtentH
                )
                if ((vGutter > 0 || hGutter > 0) && safeW - vGutter > 0 && safeH - hGutter > 0) {
                    layoutAvailW = (safeW - vGutter).coerceAtLeast(1)
                    layoutAvailH = (safeH - hGutter).coerceAtLeast(1)
                    result = engine.computeLayout(parent, Rect(0, 0, layoutAvailW, layoutAvailH))
                    rootSnapshot = buildSnapshotFor(parent, layoutAvailW, layoutAvailH, isLayoutRoot = true)
                    val updatedExt = computeContentExtents(result, rootSnapshot.padding)
                    contentExtentW = updatedExt.first
                    contentExtentH = updatedExt.second
                }
            }

            val childBoxes = result.children
            val zEntries = ArrayList<Triple<Component, Int, Int>>(children.size)
            val logicalRects = LinkedHashMap<Component, Rect>(children.size)
            val changedContainers = ArrayList<Container>(children.size)

            for (i in children.indices) {
                val child = children[i]
                val snap = buildSnapshotFor(child, layoutAvailW, layoutAvailH, isLayoutRoot = false)
                val rawBox = childBoxes.getOrNull(i)
                var targetRect = rawBox?.borderBox
                var effectiveZ = rawBox?.effectiveZIndex ?: snap.zIndex
                if (snap.display != CssDisplay.NONE &&
                    child.isVisible &&
                    (snap.position == CssPosition.ABSOLUTE || snap.position == CssPosition.FIXED)
                ) {
                    val cb = resolveContainingBlockForPositionedChild(parent, rootSnapshot, snap.position)
                    if (cb != null) {
                        val (anc, offset) = cb
                        val ancBox = computePositionedChildBox(anc, child, anc.width, anc.height)
                        if (ancBox != null) {
                            targetRect = Rect(
                                ancBox.borderBox.x - offset.x,
                                ancBox.borderBox.y - offset.y,
                                ancBox.borderBox.width,
                                ancBox.borderBox.height
                            )
                            effectiveZ = ancBox.effectiveZIndex
                        }
                    }
                }
                if (targetRect != null && snap.display != CssDisplay.NONE && child.isVisible) {
                    val targetX = targetRect.x
                    val targetY = targetRect.y
                    val targetW = targetRect.width.coerceAtLeast(0)
                    val targetH = targetRect.height.coerceAtLeast(0)
                    logicalRects[child] = Rect(targetX, targetY, targetW, targetH)
                    if (hostContainer == null) {
                        val boundsChanged =
                            child.x != targetX || child.y != targetY || child.width != targetW || child.height != targetH
                        if (boundsChanged) {
                            child.setBounds(targetX, targetY, targetW, targetH)
                        }
                        if (child is Container && (boundsChanged || !child.isValid)) {
                            changedContainers.add(child)
                        }
                        (child as? JComponent)?.let { jc ->
                            (jc.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl)
                                ?.updateLogicalBoundsFromAwt(targetX, targetY, targetW, targetH)
                        }
                    } else {
                        val scrollX = hostContainer.overflowScrollSupport.scrollX
                        val scrollY = hostContainer.overflowScrollSupport.scrollY
                        val boundsChanged =
                            child.x != (targetX - scrollX) || child.y != (targetY - scrollY) ||
                                child.width != targetW || child.height != targetH
                        if (child is Container && (boundsChanged || !child.isValid)) {
                            changedContainers.add(child)
                        }
                    }
                }
                zEntries.add(Triple(child, effectiveZ, i))
            }

            if (hostContainer != null) {
                hostContainer.overflowScrollSupport.updateLayoutResult(
                    hostWidth = safeW,
                    hostHeight = safeH,
                    paddingBox = result.paddingBox,
                    contentExtentWidth = contentExtentW,
                    contentExtentHeight = contentExtentH,
                    logicalBounds = logicalRects
                )
            }
            if (!isInsideLayoutTreeNow()) {
                for (c in changedContainers) {
                    c.invalidate()
                    c.doLayout()
                }
            }

            applySwingZOrderIfNeeded(parent, zEntries)
        }
    }

    private fun isWindowViewportHost(comp: Component): Boolean =
        (comp as? JComponent)?.getClientProperty("genericuiWindowRootHost") == true

    private fun resolveRawCssPosition(comp: Component): CssPosition {
        val impl = (comp as? JComponent)?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl
            ?: return CssPosition.STATIC
        val input = impl.buildLayoutStyleInput()
        input.componentStyle?.position?.let { return it }
        input.computedStyle?.position?.let { return it }
        return when (input.styleSnapshot.position) {
            PositionMode.RELATIVE -> CssPosition.RELATIVE
            PositionMode.ABSOLUTE -> CssPosition.ABSOLUTE
            PositionMode.FIXED -> CssPosition.FIXED
            PositionMode.STICKY -> CssPosition.STICKY
            else -> CssPosition.STATIC
        }
    }

    private fun isPositionedOrLayeredContainingBlock(container: Container): Boolean {
        if (isWindowViewportHost(container)) return true
        val lm = container.layout as? SwingFlexLayoutManager
        val snap = lm?.let { buildSnapshotFor(container, container.width.coerceAtLeast(1), container.height.coerceAtLeast(1), isLayoutRoot = true) }
        if (lm != null && snap != null && lm.isEffectivelyLayered(container, snap)) return true
        return resolveRawCssPosition(container) != CssPosition.STATIC
    }

    private fun resolveContainingBlockForPositionedChild(
        parent: Container,
        parentRootSnapshot: LayoutStyleSnapshot,
        childPosition: CssPosition
    ): Pair<Container, java.awt.Point>? {
        if (childPosition == CssPosition.FIXED) {
            if (isWindowViewportHost(parent)) return null
        } else {
            if (isWindowViewportHost(parent) || isEffectivelyLayered(parent, parentRootSnapshot)) return null
            if (resolveRawCssPosition(parent) != CssPosition.STATIC) return null
        }

        var offsetX = parent.x
        var offsetY = parent.y
        var anc: Container? = parent.parent as? Container
        while (anc != null) {
            if (anc is javax.swing.JRootPane || anc is javax.swing.JLayeredPane) break
            if (isWindowViewportHost(anc) ||
                (childPosition != CssPosition.FIXED && isPositionedOrLayeredContainingBlock(anc))
            ) {
                return anc to java.awt.Point(offsetX, offsetY)
            }
            val ancParent = anc.parent as? Container
            if (ancParent == null || ancParent is javax.swing.JRootPane || ancParent is javax.swing.JLayeredPane) {
                return anc to java.awt.Point(offsetX, offsetY)
            }
            offsetX += anc.x
            offsetY += anc.y
            anc = ancParent
        }
        return null
    }

    private fun applySwingZOrderIfNeeded(parent: Container, entries: List<Triple<Component, Int, Int>>) {
        if (entries.size <= 1) return
        // In Swing Container, index 0 is painted LAST (on TOP) and hit-tested FIRST.
        // Scrollbar chrome always sits ahead of content children; higher zIndex comes first among content.
        val desiredOrder = entries.sortedWith(
            Comparator { a, b ->
                val zCmp = b.second.compareTo(a.second)
                if (zCmp != 0) zCmp else b.third.compareTo(a.third)
            }
        ).map { it.first }

        val chromeOffset = parent.components.count { SwingOverflowScrollSupport.isScrollbarChrome(it) }
        val currentCount = parent.componentCount
        var alreadySorted = (desiredOrder.size + chromeOffset) == currentCount
        if (alreadySorted) {
            for (idx in desiredOrder.indices) {
                if (parent.getComponent(chromeOffset + idx) !== desiredOrder[idx]) {
                    alreadySorted = false
                    break
                }
            }
        }
        if (alreadySorted) return

        reorderedDuringPass = true
        (parent as? SwingContainerImpl.SwingLayoutPanel)?.isReorderingZOrder = true
        try {
            for (idx in desiredOrder.indices) {
                val comp = desiredOrder[idx]
                val targetIndex = chromeOffset + idx
                if (comp.parent === parent && targetIndex < parent.componentCount && parent.getComponent(targetIndex) !== comp) {
                    parent.setComponentZOrder(comp, targetIndex)
                }
            }
        } finally {
            (parent as? SwingContainerImpl.SwingLayoutPanel)?.isReorderingZOrder = false
            reorderedDuringPass = false
        }
    }

    private fun createEngine(root: Container, measureMode: Boolean, childSubset: List<Component>? = null): BrowserLayoutEngine<Component> {
        activeRootContainer = root
        val adapter = object : LayoutNodeAdapter<Component> {
            override fun childrenOf(node: Component): List<Component> =
                if (node === root) (childSubset ?: logicalChildrenOf(root)) else emptyList()

            override fun layoutStyleOf(
                node: Component,
                viewportWidthPx: Int,
                viewportHeightPx: Int
            ): LayoutStyleSnapshot = buildSnapshotFor(
                comp = node,
                viewportW = viewportWidthPx,
                viewportH = viewportHeightPx,
                isLayoutRoot = (node === root),
                measureMode = measureMode
            )

            override fun tagNameOf(node: Component): String {
                val impl = (node as? JComponent)?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl
                return impl?.componentTagName?.takeIf { it.isNotBlank() }
                    ?: impl?.componentClassPrefix
                    ?: "div"
            }
        }
        return BrowserLayoutEngine(adapter, SwingIntrinsicSizeMeasurer)
    }

    private fun logicalChildrenOf(parent: Container): List<Component> {
        val baseContainer = (parent as? JComponent)
            ?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseContainerNativeImpl
        if (baseContainer != null) {
            return baseContainer.getLogicalChildComponents()
        }
        if (parent is SwingContainerImpl.SwingLayoutPanel) {
            return parent.getPanelLogicalChildren()
        }
        return parent.components.toList()
    }

    private fun isEffectivelyLayered(parent: Container, snapshot: LayoutStyleSnapshot): Boolean {
        if (isLayeredHost) return true
        val impl = (parent as? JComponent)?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl
        val tag = impl?.componentTagName?.trim()?.lowercase()?.removePrefix("genericui:").orEmpty()
        if (tag == "layeredcontainer" || tag == "layered-container") return true
        val classes = impl?.getClasses().orEmpty()
        return SwingSurfacePaintUtil.hasClassToken(impl?.componentClassPrefix.orEmpty(), classes, "gui-layered-container")
    }

    private fun buildSnapshotFor(
        comp: Component,
        viewportW: Int,
        viewportH: Int,
        isLayoutRoot: Boolean,
        measureMode: Boolean = false
    ): LayoutStyleSnapshot {
        val jc = comp as? JComponent
        val impl = jc?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl
        if (!comp.isVisible) {
            return LayoutStyleSnapshot(display = CssDisplay.NONE)
        }
        if (impl == null) {
            val pref = if (!isLayoutRoot && comp !in activeMeasuringNodes) {
                try {
                    comp.preferredSize
                } catch (ex: RuntimeException) {
                    System.err.println("SwingFlexLayoutManager: failed querying preferredSize for ${comp.javaClass.name}: ${ex.message}")
                    null
                }
            } else null
            val w = if (!isLayoutRoot) (pref?.width?.takeIf { it > 0 } ?: comp.width.takeIf { it > 0 } ?: 0) else 0
            val h = if (!isLayoutRoot) (pref?.height?.takeIf { it > 0 } ?: comp.height.takeIf { it > 0 } ?: 0) else 0
            val styleProps = linkedMapOf<String, String>()
            if (isLayoutRoot) {
                if (defaultDisplay != null) {
                    styleProps["display"] = defaultDisplay.name.lowercase().replace('_', '-')
                }
                if (defaultFlexDirection != null) {
                    styleProps["flex-direction"] = defaultFlexDirection.name.lowercase().replace('_', '-')
                }
                if (defaultGapPx > 0) {
                    styleProps["gap"] = "${defaultGapPx}px"
                }
                if (!measureMode) {
                    styleProps["width"] = "${viewportW}px"
                    styleProps["height"] = "${viewportH}px"
                }
            }
            if (measureMode && !isLayoutRoot && measureIndefiniteColumnHeight) {
                styleProps["flex-shrink"] = "0"
                styleProps["flex-grow"] = "0"
            }
            val insets = (comp as? Container)?.insets
            val pad = if (isLayoutRoot && defaultPadding != EdgeInsets.ZERO) {
                defaultPadding
            } else if (insets != null) {
                EdgeInsets(insets.top, insets.right, insets.bottom, insets.left)
            } else {
                EdgeInsets.ZERO
            }
            return LayoutStyleSnapshot.fromAttributesAndStyles(
                tagName = "div",
                classes = emptySet(),
                attributes = emptyMap(),
                styleProps = styleProps,
                explicitBounds = Rect(0, 0, w, h),
                padding = pad,
                visible = comp.isVisible,
                viewportWidthPx = viewportW,
                viewportHeightPx = viewportH
            )
        }

        val isLayeredRoot = !isLayoutRoot &&
            activeRootContainer != null &&
            (isLayeredHost || isRootTagLayered(activeRootContainer))
        val snapFlags = (if (isLayoutRoot) 1L else 0L) or
            (if (measureMode) 2L else 0L) or
            (if (measureMode && !isLayoutRoot && measureIndefiniteColumnHeight) 4L else 0L) or
            (if (isLayeredRoot) 8L else 0L)
        val snapKey = (viewportW.toLong() shl 32) or
            ((viewportH.toLong() and 0x0FFFFFFFL) shl 4) or
            snapFlags
        activeLayoutPassCache.get()?.snapshotCache?.get(comp)?.get(snapKey)?.let { cached ->
            return cached
        }

        val input = impl.buildLayoutStyleInput()
        val styleProps = linkedMapOf<String, String>()
        val classes = LinkedHashSet(input.classes)
        val attrs = input.attributes
        val compStyle = input.componentStyle
        val computed = input.computedStyle

        fun hasTypedProp(prop: CssProperty, getterHas: Boolean): Boolean =
            (compStyle?.hasProperty(prop) == true) ||
                (computed?.hasProperty(prop) == true) ||
                getterHas

        val hasWidthSpec = hasTypedProp(CssProperty.WIDTH, (compStyle?.width ?: computed?.width) != null)
        val hasHeightSpec = hasTypedProp(CssProperty.HEIGHT, (compStyle?.height ?: computed?.height) != null)
        val hasDisplaySpec = hasTypedProp(CssProperty.DISPLAY, (compStyle?.display ?: computed?.display) != null) ||
            input.styleSnapshot.display != null
        val hasFlexDirSpec = hasTypedProp(CssProperty.FLEX_DIRECTION, (compStyle?.flexDirection ?: computed?.flexDirection) != null) ||
            input.styleSnapshot.flexDirection != null
        val hasGapSpec = hasTypedProp(CssProperty.GAP, (compStyle?.gap ?: computed?.gap) != null)
        val hasRowGapSpec = hasTypedProp(CssProperty.ROW_GAP, (compStyle?.rowGap ?: computed?.rowGap) != null)
        val hasColGapSpec = hasTypedProp(CssProperty.COLUMN_GAP, (compStyle?.columnGap ?: computed?.columnGap) != null)
        val hasPosSpec = hasTypedProp(CssProperty.POSITION, (compStyle?.position ?: computed?.position) != null) ||
            input.styleSnapshot.position != null

        // Apply layout-manager container defaults if parent uses defaults (ScrollView, Dialog body, Stack)
        if (isLayoutRoot) {
            if (defaultDisplay != null && !hasDisplaySpec && classes.none { it.startsWith("d-") }) {
                styleProps["display"] = defaultDisplay.name.lowercase().replace('_', '-')
            }
            if (defaultFlexDirection != null && !hasFlexDirSpec &&
                classes.none { it.startsWith("flex-row") || it.startsWith("flex-column") }
            ) {
                styleProps["flex-direction"] = defaultFlexDirection.name.lowercase().replace('_', '-')
            }
            if (defaultGapPx > 0 && !hasGapSpec && !hasRowGapSpec && !hasColGapSpec) {
                styleProps["gap"] = "${defaultGapPx}px"
            }
        }

        val explicitHeightPx = input.explicitHeightPx
            ?: (compStyle?.height ?: computed?.height)?.takeIf { it.unit != CssUnit.PERCENT && !it.isAuto }?.resolvePx()?.roundToInt()

        // Card / Alert default internal spacing when not overridden
        if (SwingSurfacePaintUtil.isCardComponent(input.tagName, input.classPrefix, classes)) {
            if (!hasDisplaySpec && classes.none { it.startsWith("d-") }) {
                styleProps["display"] = "flex"
                styleProps.putIfAbsent("flex-direction", "column")
            }
            if (!hasGapSpec && !hasRowGapSpec) {
                styleProps["row-gap"] = if (explicitHeightPx != null && explicitHeightPx < 130) "4px" else "8px"
            }
        } else if (SwingSurfacePaintUtil.isAlertComponent(input.tagName, input.classPrefix, classes)) {
            if (!hasDisplaySpec && classes.none { it.startsWith("d-") }) {
                styleProps["display"] = "flex"
                styleProps.putIfAbsent("flex-direction", "row")
                styleProps.putIfAbsent("align-items", "center")
            }
        } else if (SwingSurfacePaintUtil.isMdiWindowComponent(input.tagName, input.classPrefix, classes)) {
            if (!hasDisplaySpec && classes.none { it.startsWith("d-") }) {
                styleProps["display"] = "flex"
                styleProps.putIfAbsent("flex-direction", "column")
            }
        }

        val normalizedTag = SwingSurfacePaintUtil.normalizeTag(input.tagName)
        val isFragmentContainer = normalizedTag == "fragment-container" ||
            normalizedTag == "fragmentcontainer" ||
            SwingSurfacePaintUtil.hasClassToken(input.classPrefix, classes, "fragment-container")
        val isFragment = normalizedTag == "fragment" ||
            SwingSurfacePaintUtil.hasClassToken(input.classPrefix, classes, "fragment")
        val isDockWorkspace = impl is SwingDockWorkspaceImpl ||
            SwingSurfacePaintUtil.hasClassToken(input.classPrefix, classes, "dock-workspace")
        if (isFragmentContainer || isFragment) {
            if (!hasDisplaySpec && classes.none { it.startsWith("d-") }) {
                styleProps["display"] = "flex"
                styleProps.putIfAbsent("flex-direction", "column")
            }
            if (!isLayoutRoot) {
                if (!hasWidthSpec) styleProps.putIfAbsent("width", "100%")
                styleProps.putIfAbsent("flex-grow", "1")
                styleProps.putIfAbsent("min-height", "0px")
                if (!measureMode && !hasHeightSpec) {
                    styleProps.putIfAbsent("height", "100%")
                }
            }
        } else if (!isLayoutRoot && isDockWorkspace) {
            if (!hasWidthSpec) styleProps.putIfAbsent("width", "100%")
            styleProps.putIfAbsent("flex-grow", "1")
            styleProps.putIfAbsent("min-height", "240px")
        }

        // Map HStack/VStack/Spacer attributes cleanly into CSS flex properties
        val spacerFill = attrs["spacerFill"]?.equals("true", ignoreCase = true) == true
        val spacerWeight = attrs["spacerWeight"]?.toFloatOrNull()
        if (spacerFill || (spacerWeight != null && spacerWeight > 0f)) {
            styleProps.putIfAbsent("flex-grow", (spacerWeight ?: 1f).toString())
            styleProps.putIfAbsent("flex-basis", "0px")
        }
        attrs["spacerWidthPx"]?.toIntOrNull()?.takeIf { it > 0 }?.let {
            if (!hasWidthSpec) styleProps.putIfAbsent("width", "${it}px")
        }
        attrs["spacerHeightPx"]?.toIntOrNull()?.takeIf { it > 0 }?.let {
            if (!hasHeightSpec) styleProps.putIfAbsent("height", "${it}px")
        }
        attrs["data-stack-weight"]?.toFloatOrNull()?.takeIf { it > 0f }?.let { weight ->
            styleProps.putIfAbsent("flex-grow", weight.toString())
            styleProps.putIfAbsent("flex-basis", "0px")
        }
        attrs["data-stack-aspect-ratio"]?.toFloatOrNull()?.takeIf { it > 0f }?.let { ar ->
            styleProps.putIfAbsent("aspect-ratio", ar.toString())
        }
        if (attrs["data-stack-shrink-cross"]?.equals("true", ignoreCase = true) == true) {
            styleProps.putIfAbsent("flex-shrink", "1")
        }

        // Single-axis explicit size preservation: only apply explicit width/height > 0, never collapse auto axis to 0
        val expW = input.explicitWidthPx?.takeIf { it > 0 }
        val expH = input.explicitHeightPx?.takeIf { it > 0 }
        if (expW != null && !hasWidthSpec && !hasWidthUtilityClass(classes)) {
            styleProps["width"] = "${expW}px"
        }
        if (expH != null && !hasHeightSpec && !hasHeightUtilityClass(classes)) {
            styleProps["height"] = "${expH}px"
        }

        if (measureMode && !isLayoutRoot) {
            if (measureIndefiniteColumnHeight) {
                styleProps["flex-shrink"] = "0"
                styleProps["flex-grow"] = "0"
            }
            if (viewportH <= 1) {
                stripPercentConstraintsAndClasses(
                    styleProps = styleProps,
                    classes = classes,
                    props = INDEFINITE_HEIGHT_PERCENT_PROPS,
                    classNames = INDEFINITE_HEIGHT_UTILITY_CLASSES
                )
            }
        }

        // LayeredContainer children without explicit float/position default to full-bounds fill
        if (!isLayoutRoot && activeRootContainer != null) {
            val rootLayered = isLayeredHost || isRootTagLayered(activeRootContainer)
            if (rootLayered) {
                val hasLayerClass = "gui-layer-fill" in classes || "gui-layer-float" in classes
                val hasLayerSizing = !attrs["layerSizingMode"].isNullOrBlank() || !attrs["layerRole"].isNullOrBlank()
                val explicitPos = (compStyle?.position ?: computed?.position)
                if (!hasLayerClass && !hasLayerSizing && !hasPosSpec &&
                    explicitPos != CssPosition.ABSOLUTE && explicitPos != CssPosition.FIXED
                ) {
                    classes.add("gui-layer-fill")
                }
            }
        }

        // Root inside layoutContainer / measureMode already has its outer box assigned; do not offset by own margin/pos
        var margin = input.margin
        if (isLayoutRoot) {
            styleProps.remove("position")
            styleProps.remove("top")
            styleProps.remove("right")
            styleProps.remove("bottom")
            styleProps.remove("left")
            styleProps.remove("transform")
            styleProps.remove("margin")
            styleProps.remove("margin-top")
            styleProps.remove("margin-right")
            styleProps.remove("margin-bottom")
            styleProps.remove("margin-left")
            margin = EdgeInsets.ZERO
            if (!measureMode) {
                styleProps["width"] = "${viewportW}px"
                styleProps["height"] = "${viewportH}px"
                for (prop in ROOT_CONSTRAINT_PROPS) {
                    styleProps.remove(prop)
                }
                classes.removeAll { it.lowercase() in ROOT_CONSTRAINT_UTILITY_CLASSES }
            } else {
                stripPercentConstraintsAndClasses(
                    styleProps = styleProps,
                    classes = classes,
                    props = ROOT_CONSTRAINT_PROPS,
                    classNames = ROOT_CONSTRAINT_UTILITY_CLASSES
                )
            }
        }

        // Combine default padding / card/alert default padding when none explicitly configured
        var padding = input.padding
        val hasAnyTypedPadding = (compStyle?.padding ?: computed?.padding ?: compStyle?.paddingTop ?: computed?.paddingTop) != null
        if (padding == EdgeInsets.ZERO && defaultPadding != EdgeInsets.ZERO && !hasAnyTypedPadding) {
            padding = defaultPadding
        }
        if (padding == EdgeInsets.ZERO && !hasAnyTypedPadding &&
            classes.none { it.startsWith("p-") || it.startsWith("px-") || it.startsWith("py-") || it.startsWith("pt-") || it.startsWith("pl-") }
        ) {
            padding = when {
                SwingSurfacePaintUtil.isCardComponent(input.tagName, input.classPrefix, classes) -> {
                    val p = if (explicitHeightPx != null && explicitHeightPx < 130) 6 else 12
                    EdgeInsets(p, p, p, p)
                }
                SwingSurfacePaintUtil.isAlertComponent(input.tagName, input.classPrefix, classes) -> {
                    val vp = if (explicitHeightPx != null && explicitHeightPx < 40) ((explicitHeightPx - 20).coerceAtLeast(4) / 2) else 10
                    EdgeInsets(vp, 14, vp, 14)
                }
                else -> EdgeInsets.ZERO
            }
        }

        // Incorporate external Swing border insets only if they aren't suppressed and border width wasn't provided by CSS
        val swingInsets = (comp as? JComponent)?.let {
            if (it.getClientProperty(MANAGED_LAYOUT_INSETS_KEY) == true) Insets(0, 0, 0, 0) else it.insets
        }
        val hasTypedBorder = (compStyle?.borderWidth ?: computed?.borderWidth ?: compStyle?.borderTopWidth ?: computed?.borderTopWidth) != null
        if (isLayoutRoot && swingInsets != null && (swingInsets.top > 0 || swingInsets.left > 0 || swingInsets.right > 0 || swingInsets.bottom > 0)) {
            if (!hasTypedBorder && input.cssBorderWidthPx <= 0) {
                styleProps["border-top-width"] = "${swingInsets.top}px"
                styleProps["border-right-width"] = "${swingInsets.right}px"
                styleProps["border-bottom-width"] = "${swingInsets.bottom}px"
                styleProps["border-left-width"] = "${swingInsets.left}px"
            }
        } else if (input.cssBorderWidthPx > 0 && !hasTypedBorder) {
            styleProps["border-width"] = "${input.cssBorderWidthPx}px"
        }

        val baseSnap = LayoutStyleSnapshot.fromAttributesAndStyles(
            tagName = input.tagName,
            classes = classes,
            attributes = attrs,
            styleProps = styleProps,
            explicitBounds = Rect(0, 0, expW ?: 0, expH ?: 0),
            padding = padding,
            margin = margin,
            visible = comp.isVisible && input.visible,
            viewportWidthPx = viewportW,
            viewportHeightPx = viewportH
        )
        val computedSnapshot = overlayTypedStylesOntoSnapshot(
            base = baseSnap,
            input = input,
            viewportW = viewportW,
            viewportH = viewportH,
            isLayoutRoot = isLayoutRoot,
            measureMode = measureMode,
            defaultPadding = padding
        )
        activeLayoutPassCache.get()?.snapshotCache
            ?.getOrPut(comp) { HashMap(4) }
            ?.set(snapKey, computedSnapshot)
        return computedSnapshot
    }

    private fun overlayTypedStylesOntoSnapshot(
        base: LayoutStyleSnapshot,
        input: SwingLayoutStyleInput,
        viewportW: Int,
        viewportH: Int,
        isLayoutRoot: Boolean,
        measureMode: Boolean,
        defaultPadding: EdgeInsets
    ): LayoutStyleSnapshot {
        val comp = input.componentStyle
        val sheet = input.computedStyle
        val snap = input.styleSnapshot
        val ctx = CssResolveContext(
            viewportWidthPx = viewportW.toFloat(),
            viewportHeightPx = viewportH.toFloat()
        )
        fun pickLen(
            prop: CssProperty,
            compVal: CssLength?,
            sheetVal: CssLength?,
            fallback: CssLength?
        ): CssLength? {
            val impSheet = sheet?.isImportant(prop) == true
            val impComp = comp?.isImportant(prop) == true
            val chosen = if (impSheet && !impComp && sheetVal != null) sheetVal else (compVal ?: sheetVal ?: fallback)
            return if (measureMode && !isLayoutRoot && viewportH <= 1 && chosen?.unit == CssUnit.PERCENT &&
                (prop == CssProperty.HEIGHT || prop == CssProperty.MIN_HEIGHT || prop == CssProperty.MAX_HEIGHT)
            ) {
                null
            } else if (isLayoutRoot && measureMode && chosen?.unit == CssUnit.PERCENT &&
                (prop == CssProperty.MIN_WIDTH || prop == CssProperty.MAX_WIDTH || prop == CssProperty.MIN_HEIGHT || prop == CssProperty.MAX_HEIGHT)
            ) {
                null
            } else {
                chosen
            }
        }

        val effDisplay = comp?.display ?: sheet?.display ?: when (snap.display) {
            DisplayMode.FLEX -> CssDisplay.FLEX
            DisplayMode.INLINE_FLEX -> CssDisplay.INLINE_FLEX
            DisplayMode.BLOCK -> CssDisplay.BLOCK
            DisplayMode.INLINE -> CssDisplay.INLINE
            DisplayMode.INLINE_BLOCK -> CssDisplay.INLINE_BLOCK
            DisplayMode.GRID -> CssDisplay.GRID
            DisplayMode.NONE -> CssDisplay.NONE
            null -> base.display
        }
        val effVis = comp?.visibility ?: sheet?.visibility ?: base.visibility
        val effPos = if (isLayoutRoot) {
            CssPosition.STATIC
        } else {
            comp?.position ?: sheet?.position ?: when (snap.position) {
                PositionMode.STATIC -> CssPosition.STATIC
                PositionMode.RELATIVE -> CssPosition.RELATIVE
                PositionMode.ABSOLUTE -> CssPosition.ABSOLUTE
                PositionMode.FIXED -> CssPosition.FIXED
                PositionMode.STICKY -> CssPosition.STICKY
                null -> base.position
            }
        }
        val effBoxSizing = comp?.boxSizing ?: sheet?.boxSizing ?: base.boxSizing

        val effW = if (isLayoutRoot && !measureMode) {
            CssLength.px(viewportW.toFloat())
        } else {
            pickLen(CssProperty.WIDTH, comp?.width, sheet?.width, base.width)
        }
        val effH = if (isLayoutRoot && !measureMode) {
            CssLength.px(viewportH.toFloat())
        } else {
            pickLen(CssProperty.HEIGHT, comp?.height, sheet?.height, base.height)
        }
        val effMinW = if (isLayoutRoot && !measureMode) null else pickLen(CssProperty.MIN_WIDTH, comp?.minWidth, sheet?.minWidth, base.minWidth)
        val effMinH = if (isLayoutRoot && !measureMode) null else pickLen(CssProperty.MIN_HEIGHT, comp?.minHeight, sheet?.minHeight, base.minHeight)
        val effMaxW = if (isLayoutRoot && !measureMode) null else pickLen(CssProperty.MAX_WIDTH, comp?.maxWidth, sheet?.maxWidth, base.maxWidth)
        val effMaxH = if (isLayoutRoot && !measureMode) null else pickLen(CssProperty.MAX_HEIGHT, comp?.maxHeight, sheet?.maxHeight, base.maxHeight)

        val effTop = if (isLayoutRoot) null else pickLen(CssProperty.TOP, comp?.top, sheet?.top, base.top)
        val effRight = if (isLayoutRoot) null else pickLen(CssProperty.RIGHT, comp?.right, sheet?.right, base.right)
        val effBottom = if (isLayoutRoot) null else pickLen(CssProperty.BOTTOM, comp?.bottom, sheet?.bottom, base.bottom)
        val effLeft = if (isLayoutRoot) null else pickLen(CssProperty.LEFT, comp?.left, sheet?.left, base.left)

        val effPad = run {
            val compEdges = comp?.padding?.toEdgeInsets(viewportW.toFloat(), viewportH.toFloat())
            val sheetEdges = sheet?.padding?.toEdgeInsets(viewportW.toFloat(), viewportH.toFloat())
            val t = comp?.paddingTop?.resolvePx(ctx.copy(referenceBasisPx = viewportH.toFloat()))?.roundToInt()
                ?: compEdges?.top
                ?: sheet?.paddingTop?.resolvePx(ctx.copy(referenceBasisPx = viewportH.toFloat()))?.roundToInt()
                ?: sheetEdges?.top
                ?: defaultPadding.top
            val r = comp?.paddingRight?.resolvePx(ctx.copy(referenceBasisPx = viewportW.toFloat()))?.roundToInt()
                ?: compEdges?.right
                ?: sheet?.paddingRight?.resolvePx(ctx.copy(referenceBasisPx = viewportW.toFloat()))?.roundToInt()
                ?: sheetEdges?.right
                ?: defaultPadding.right
            val b = comp?.paddingBottom?.resolvePx(ctx.copy(referenceBasisPx = viewportH.toFloat()))?.roundToInt()
                ?: compEdges?.bottom
                ?: sheet?.paddingBottom?.resolvePx(ctx.copy(referenceBasisPx = viewportH.toFloat()))?.roundToInt()
                ?: sheetEdges?.bottom
                ?: defaultPadding.bottom
            val l = comp?.paddingLeft?.resolvePx(ctx.copy(referenceBasisPx = viewportW.toFloat()))?.roundToInt()
                ?: compEdges?.left
                ?: sheet?.paddingLeft?.resolvePx(ctx.copy(referenceBasisPx = viewportW.toFloat()))?.roundToInt()
                ?: sheetEdges?.left
                ?: defaultPadding.left
            EdgeInsets(t, r, b, l)
        }
        val effBorder = run {
            val compEdges = comp?.borderWidth?.toEdgeInsets(viewportW.toFloat(), viewportH.toFloat())
            val sheetEdges = sheet?.borderWidth?.toEdgeInsets(viewportW.toFloat(), viewportH.toFloat())
            val t = comp?.borderTopWidth?.resolvePx(ctx)?.roundToInt()
                ?: compEdges?.top
                ?: sheet?.borderTopWidth?.resolvePx(ctx)?.roundToInt()
                ?: sheetEdges?.top
                ?: base.border.top
            val r = comp?.borderRightWidth?.resolvePx(ctx)?.roundToInt()
                ?: compEdges?.right
                ?: sheet?.borderRightWidth?.resolvePx(ctx)?.roundToInt()
                ?: sheetEdges?.right
                ?: base.border.right
            val b = comp?.borderBottomWidth?.resolvePx(ctx)?.roundToInt()
                ?: compEdges?.bottom
                ?: sheet?.borderBottomWidth?.resolvePx(ctx)?.roundToInt()
                ?: sheetEdges?.bottom
                ?: base.border.bottom
            val l = comp?.borderLeftWidth?.resolvePx(ctx)?.roundToInt()
                ?: compEdges?.left
                ?: sheet?.borderLeftWidth?.resolvePx(ctx)?.roundToInt()
                ?: sheetEdges?.left
                ?: base.border.left
            EdgeInsets(t, r, b, l)
        }

        val effMarTop = if (isLayoutRoot) null else (comp?.marginTop ?: comp?.margin?.top ?: sheet?.marginTop ?: sheet?.margin?.top ?: base.marginTop)
        val effMarRight = if (isLayoutRoot) null else (comp?.marginRight ?: comp?.margin?.right ?: sheet?.marginRight ?: sheet?.margin?.right ?: base.marginRight)
        val effMarBottom = if (isLayoutRoot) null else (comp?.marginBottom ?: comp?.margin?.bottom ?: sheet?.marginBottom ?: sheet?.margin?.bottom ?: base.marginBottom)
        val effMarLeft = if (isLayoutRoot) null else (comp?.marginLeft ?: comp?.margin?.left ?: sheet?.marginLeft ?: sheet?.margin?.left ?: base.marginLeft)

        val effRowGap = comp?.rowGap?.resolvePx(ctx)?.roundToInt()
            ?: comp?.gap?.resolvePx(ctx)?.roundToInt()
            ?: sheet?.rowGap?.resolvePx(ctx)?.roundToInt()
            ?: sheet?.gap?.resolvePx(ctx)?.roundToInt()
            ?: base.rowGapPx
        val effColGap = comp?.columnGap?.resolvePx(ctx)?.roundToInt()
            ?: comp?.gap?.resolvePx(ctx)?.roundToInt()
            ?: sheet?.columnGap?.resolvePx(ctx)?.roundToInt()
            ?: sheet?.gap?.resolvePx(ctx)?.roundToInt()
            ?: base.columnGapPx

        val rawOx = comp?.overflowX ?: comp?.overflow ?: sheet?.overflowX ?: sheet?.overflow ?: snap.overflow ?: base.overflowX
        val rawOy = comp?.overflowY ?: comp?.overflow ?: sheet?.overflowY ?: sheet?.overflow ?: snap.overflow ?: base.overflowY
        val (effOx, effOy) = ComputedStyle.EMPTY.copy(overflow = null, overflowX = rawOx, overflowY = rawOy)
            .resolveEffectiveOverflowAxes(base.overflowX)

        val tf = if (isLayoutRoot) null else (comp?.transform ?: sheet?.transform)
        var txPct = base.translateXPercent
        var tyPct = base.translateYPercent
        var txPx = base.translateXPx
        var tyPx = base.translateYPx
        if (tf != null && !tf.isIdentity) {
            txPct = 0f; tyPct = 0f; txPx = 0f; tyPx = 0f
            for (op in tf.operations) {
                if (op is CssTransformOp.Translate) {
                    if (op.x.unit == CssUnit.PERCENT) txPct += op.x.value else txPx += op.x.resolvePx(ctx) ?: 0f
                    if (op.y.unit == CssUnit.PERCENT) tyPct += op.y.value else tyPx += op.y.resolvePx(ctx) ?: 0f
                }
            }
        }

        val effFlexGrow = if (measureMode && !isLayoutRoot && measureIndefiniteColumnHeight) 0f else (comp?.flexGrow ?: sheet?.flexGrow ?: base.flexGrow)
        val effFlexShrink = if (measureMode && !isLayoutRoot && measureIndefiniteColumnHeight) 0f else (comp?.flexShrink ?: sheet?.flexShrink ?: base.flexShrink)

        return base.copy(
            display = effDisplay,
            visibility = effVis,
            position = effPos,
            top = effTop,
            right = effRight,
            bottom = effBottom,
            left = effLeft,
            boxSizing = effBoxSizing,
            width = effW,
            height = effH,
            minWidth = effMinW,
            minHeight = effMinH,
            maxWidth = effMaxW,
            maxHeight = effMaxH,
            aspectRatio = comp?.aspectRatio?.numericRatio ?: sheet?.aspectRatio?.numericRatio ?: base.aspectRatio,
            marginTop = effMarTop,
            marginRight = effMarRight,
            marginBottom = effMarBottom,
            marginLeft = effMarLeft,
            padding = effPad,
            border = effBorder,
            flexDirection = comp?.flexDirection ?: sheet?.flexDirection ?: snap.flexDirection ?: base.flexDirection,
            flexWrap = comp?.flexWrap ?: sheet?.flexWrap ?: snap.flexWrap ?: base.flexWrap,
            justifyContent = comp?.justifyContent ?: sheet?.justifyContent ?: snap.justifyContent ?: base.justifyContent,
            alignItems = comp?.alignItems ?: sheet?.alignItems ?: snap.alignItems ?: base.alignItems,
            alignSelf = comp?.alignSelf ?: sheet?.alignSelf ?: snap.alignSelf ?: base.alignSelf,
            alignContent = comp?.alignContent ?: sheet?.alignContent ?: base.alignContent,
            flexGrow = effFlexGrow,
            flexShrink = effFlexShrink,
            flexBasis = comp?.flexBasis ?: sheet?.flexBasis ?: base.flexBasis,
            rowGapPx = effRowGap,
            columnGapPx = effColGap,
            overflowX = effOx,
            overflowY = effOy,
            zIndex = comp?.zIndex ?: sheet?.zIndex ?: base.zIndex,
            translateXPercent = txPct,
            translateYPercent = tyPct,
            translateXPx = txPx,
            translateYPx = tyPx
        )
    }

    private fun isRootTagLayered(root: Container?): Boolean {
        val impl = (root as? JComponent)?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl
            ?: return false
        val tag = impl.componentTagName.trim().lowercase().removePrefix("genericui:")
        return tag == "layeredcontainer" ||
            tag == "layered-container" ||
            SwingSurfacePaintUtil.hasClassToken(impl.componentClassPrefix, impl.getClasses(), "gui-layered-container")
    }

    private fun resolveEffectiveInsets(parent: Container, snapshot: LayoutStyleSnapshot): Insets = Insets(
        snapshot.padding.top + snapshot.border.top,
        snapshot.padding.left + snapshot.border.left,
        snapshot.padding.bottom + snapshot.border.bottom,
        snapshot.padding.right + snapshot.border.right
    )

    private fun resolveReferenceWidth(parent: Container): Int {
        if (parent.width > 0) return parent.width
        val explicit = resolveExplicitWidth(parent)
        if (explicit != null && explicit > 0) return explicit
        var cur: Container? = parent.parent
        while (cur != null) {
            if (cur.width > 0) return cur.width
            cur = cur.parent
        }
        return 800
    }

    private fun resolveReferenceHeight(parent: Container): Int {
        if (parent.height > 0) return parent.height
        val explicit = resolveExplicitHeight(parent)
        if (explicit != null && explicit > 0) return explicit
        return 0
    }

    private fun resolveExplicitWidth(comp: Component): Int? {
        val impl = (comp as? JComponent)?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl
            ?: return null
        return impl.getExplicitWidthPx()
    }

    private fun resolveExplicitHeight(comp: Component): Int? {
        val impl = (comp as? JComponent)?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl
            ?: return null
        return impl.getExplicitHeightPx()
    }

    private fun resolveRootExplicitWidth(parent: Container, snap: LayoutStyleSnapshot, availW: Int): Int? =
        snap.width?.resolvePx(referencePx = availW.toFloat(), viewportWidthPx = availW.toFloat(), viewportHeightPx = availW.toFloat())?.roundToInt()
            ?: resolveExplicitWidth(parent)

    private fun resolveRootExplicitHeight(parent: Container, snap: LayoutStyleSnapshot, availH: Int): Int? =
        if (availH > 0) {
            snap.height?.resolvePx(referencePx = availH.toFloat(), viewportWidthPx = availH.toFloat(), viewportHeightPx = availH.toFloat())?.roundToInt()
                ?: resolveExplicitHeight(parent)
        } else {
            snap.height?.takeIf { it.unit != CssUnit.PERCENT }?.resolvePx(referencePx = 0f, viewportWidthPx = 800f, viewportHeightPx = 600f)?.roundToInt()
                ?: resolveExplicitHeight(parent)
        }

    private fun hasWidthUtilityClass(classes: Collection<String>): Boolean =
        classes.any { cls ->
            val lower = cls.lowercase()
            lower == "w-100" || lower == "w-75" || lower == "w-50" || lower == "w-25" || lower == "w-auto"
        }

    private fun hasHeightUtilityClass(classes: Collection<String>): Boolean =
        classes.any { cls ->
            val lower = cls.lowercase()
            lower == "h-100" || lower == "h-75" || lower == "h-50" || lower == "h-25" || lower == "h-auto"
        }

    private fun stripPercentConstraintsAndClasses(
        styleProps: MutableMap<String, String>,
        classes: MutableSet<String>,
        props: List<String>,
        classNames: Set<String>
    ) {
        for (prop in props) {
            if (styleProps[prop]?.trim()?.endsWith("%") == true) {
                styleProps.remove(prop)
            }
        }
        classes.removeAll { it.lowercase() in classNames }
    }

    companion object {
        const val MANAGED_LAYOUT_INSETS_KEY: String = "genericui.managedLayoutInsets"

        private val INDEFINITE_HEIGHT_PERCENT_PROPS = listOf("height", "min-height", "max-height")
        private val INDEFINITE_HEIGHT_UTILITY_CLASSES = setOf("h-100", "h-75", "h-50", "h-25", "mh-100")
        private val ROOT_CONSTRAINT_PROPS = listOf("min-width", "max-width", "min-height", "max-height")
        private val ROOT_CONSTRAINT_UTILITY_CLASSES = setOf("mw-100", "mh-100")

        private class LayoutPassCache {
            val preferredSizeCache = java.util.IdentityHashMap<Component, HashMap<Long, Dimension>>()
            val intrinsicSizeCache = java.util.IdentityHashMap<Component, HashMap<Long, Size>>()
            val snapshotCache = java.util.IdentityHashMap<Component, HashMap<Long, LayoutStyleSnapshot>>()
        }

        private val activeLayoutPassCache = ThreadLocal<LayoutPassCache?>()
        private val layoutTreeNowDepth = ThreadLocal<Int>()

        internal fun isInsideLayoutTreeNow(): Boolean = (layoutTreeNowDepth.get() ?: 0) > 0

        internal fun <T> withLayoutPassCache(block: () -> T): T {
            val existing = activeLayoutPassCache.get()
            if (existing != null) return block()
            val created = LayoutPassCache()
            activeLayoutPassCache.set(created)
            return try {
                block()
            } finally {
                activeLayoutPassCache.remove()
            }
        }

        internal fun getCachedIntrinsicSize(node: Component, availW: Int, availH: Int): Size? {
            val key = (availW.toLong() shl 32) or (availH.toLong() and 0xFFFFFFFFL)
            return activeLayoutPassCache.get()?.intrinsicSizeCache?.get(node)?.get(key)
        }

        internal fun putCachedIntrinsicSize(node: Component, availW: Int, availH: Int, size: Size) {
            val key = (availW.toLong() shl 32) or (availH.toLong() and 0xFFFFFFFFL)
            activeLayoutPassCache.get()?.intrinsicSizeCache
                ?.getOrPut(node) { HashMap(4) }
                ?.set(key, size)
        }

        /**
         * Synchronously lays out [root] and all nested containers/widgets, even when [root]
         * is non-displayable (e.g. headless mode where `jFrame == null` or offscreen renders).
         */
        fun layoutTreeNow(root: Component, forceRootLayout: Boolean = true) {
            withLayoutPassCache {
                val prevDepth = layoutTreeNowDepth.get() ?: 0
                layoutTreeNowDepth.set(prevDepth + 1)
                try {
                    layoutTreeNowInternal(root, forceRootLayout)
                } finally {
                    if (prevDepth == 0) {
                        layoutTreeNowDepth.remove()
                    } else {
                        layoutTreeNowDepth.set(prevDepth)
                    }
                }
            }
        }

        private fun layoutTreeNowInternal(root: Component, forceRootLayout: Boolean) {
            if (!forceRootLayout && !root.isVisible) return
            if (root is Container) {
                root.invalidate()
                root.doLayout()
                val snapshot = root.components.copyOf()
                for (child in snapshot) {
                    layoutTreeNowInternal(child, forceRootLayout = false)
                }
            }
        }

        internal fun computePositionedChildBox(
            containingBlock: Container,
            child: Component,
            viewportWidthPx: Int,
            viewportHeightPx: Int
        ): ComputedLayoutBox? {
            val safeW = viewportWidthPx.coerceAtLeast(1)
            val safeH = viewportHeightPx.coerceAtLeast(1)
            val helper = (containingBlock.layout as? SwingFlexLayoutManager) ?: SwingFlexLayoutManager()
            val engine = helper.createEngine(containingBlock, measureMode = false, childSubset = listOf(child))
            return engine.computeLayout(containingBlock, Rect(0, 0, safeW, safeH)).children.firstOrNull()
        }
    }
}

/**
 * Width-constrained Swing widget measurer used by [SwingFlexLayoutManager].
 */
internal object SwingIntrinsicSizeMeasurer : IntrinsicSizeMeasurer<Component> {

    override fun measureIntrinsicSize(node: Component, availableWidthPx: Int, availableHeightPx: Int): Size {
        val availW = availableWidthPx.coerceAtLeast(1)
        val availH = availableHeightPx.coerceAtLeast(1)
        val cacheH = availableHeightPx.coerceAtLeast(0)
        val flexLm = (node as? Container)?.layout as? SwingFlexLayoutManager
        val isCycle = flexLm?.isActivelyMeasuring(node) == true
        if (!isCycle) {
            SwingFlexLayoutManager.getCachedIntrinsicSize(node, availW, cacheH)?.let { return it }
        }
        val jc = node as? JComponent
        val impl = jc?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl

        val expW = impl?.getExplicitWidthPx()?.takeIf { it > 0 }
        val expH = impl?.getExplicitHeightPx()?.takeIf { it > 0 }

        val measured: Size = when {
            impl is SwingScrollViewImpl -> impl.measurePreferredScrollSize(expW ?: availW, expH ?: availH)
            node is Container && flexLm != null -> {
                val targetW = expW ?: availW
                val dim = flexLm.measurePreferredSize(
                    parent = node,
                    availableWidthPx = targetW,
                    availableHeightPx = cacheH,
                    shrinkWrapWidth = (expW == null)
                )
                Size(dim.width.coerceAtLeast(1), dim.height.coerceAtLeast(1))
            }
            impl is SwingTextImpl -> impl.measureWrappedSize(expW ?: availW)
            impl is SwingMarkdownViewImpl -> impl.measureWrappedSize(expW ?: availW)
            impl is SwingTableImpl -> impl.measurePreferredTableSize(expW ?: availW, expH ?: availH)
            impl is SwingImageImpl -> impl.measureNaturalOrScaledSize(expW ?: availW, expH)
            node is JScrollPane -> {
                val view = node.viewport?.view
                val viewSize = if (view != null) {
                    measureIntrinsicSize(view, expW ?: availW, availH)
                } else {
                    val p = node.preferredSize
                    Size(p?.width?.takeIf { it > 0 } ?: 120, p?.height?.takeIf { it > 0 } ?: 80)
                }
                Size(viewSize.width.coerceAtLeast(1), viewSize.height.coerceAtLeast(1))
            }
            node is JEditorPane -> measureEditorPane(node, expW ?: availW)
            node is JLabel -> measureLabelFallback(node, expW ?: availW)
            node is AbstractButton || node is JComboBox<*> || node is JTextField -> {
                val pref = node.uiPreferredSizeFallback()
                Size(pref.width.coerceAtLeast(1), pref.height.coerceAtLeast(1))
            }
            else -> {
                val pref = node.uiPreferredSizeFallback()
                Size(pref.width.coerceAtLeast(1), pref.height.coerceAtLeast(1))
            }
        }

        val finalW = expW ?: measured.width.coerceAtLeast(1)
        val finalH = expH ?: measured.height.coerceAtLeast(1)
        val finalSize = Size(finalW, finalH)
        if (!isCycle) {
            SwingFlexLayoutManager.putCachedIntrinsicSize(node, availW, cacheH, finalSize)
        }
        return finalSize
    }

    private fun Component.uiPreferredSizeFallback(): Dimension {
        val prevPref = if (this is JComponent && isPreferredSizeSet) preferredSize else null
        if (prevPref != null && prevPref.width > 0 && prevPref.height > 0) {
            return prevPref
        }
        val d = preferredSize
        val w = d?.width?.takeIf { it > 0 } ?: prevPref?.width?.takeIf { it > 0 } ?: width.takeIf { it > 0 } ?: 1
        val h = d?.height?.takeIf { it > 0 } ?: prevPref?.height?.takeIf { it > 0 } ?: height.takeIf { it > 0 } ?: 1
        return Dimension(w, h)
    }

    private fun measureEditorPane(pane: JEditorPane, maxWidthPx: Int): Size {
        val safeW = maxWidthPx.coerceAtLeast(24)
        val prevSize = pane.size
        pane.setSize(safeW, Short.MAX_VALUE.toInt())
        val pref = pane.preferredSize
        if (prevSize.width > 0 || prevSize.height > 0) {
            pane.size = prevSize
        }
        return Size(
            width = pref.width.coerceAtMost(safeW).coerceAtLeast(1),
            height = pref.height.coerceAtLeast(20)
        )
    }

    private fun measureLabelFallback(label: JLabel, maxWidthPx: Int): Size {
        val pref = label.preferredSize
        val text = label.text.orEmpty()
        if (text.isEmpty() && label.icon == null) {
            return Size(pref.width.coerceAtLeast(1), pref.height.coerceAtLeast(16))
        }
        val fm = label.getFontMetrics(label.font)
        val lineHeight = (fm?.height ?: 16).coerceAtLeast(14)
        val insets = label.insets
        val padW = insets.left + insets.right
        val padH = insets.top + insets.bottom
        if (pref.width <= maxWidthPx && !text.contains('\n')) {
            return Size(pref.width.coerceAtLeast(1), max(pref.height, lineHeight + padH))
        }
        val textAvail = (maxWidthPx - padW - (label.icon?.let { it.iconWidth + label.iconTextGap } ?: 0)).coerceAtLeast(24)
        val wrappedLines = countWrappedLines(text, fm, textAvail)
        return Size(
            width = pref.width.coerceAtMost(maxWidthPx).coerceAtLeast(1),
            height = max(pref.height, wrappedLines * lineHeight + padH)
        )
    }

    internal fun countWrappedLines(text: String, fm: java.awt.FontMetrics?, maxLineWidthPx: Int): Int {
        if (text.isEmpty()) return 1
        if (fm == null || maxLineWidthPx <= 0) return text.lines().size.coerceAtLeast(1)
        var totalLines = 0
        for (rawLine in text.split('\n')) {
            if (rawLine.isEmpty()) {
                totalLines++
                continue
            }
            if (fm.stringWidth(rawLine) <= maxLineWidthPx) {
                totalLines++
                continue
            }
            var curLineWidth = 0
            var linesForPara = 1
            val words = rawLine.split(' ')
            val spaceW = fm.charWidth(' ')
            for (wIdx in words.indices) {
                val word = words[wIdx]
                val wordW = fm.stringWidth(word)
                if (curLineWidth == 0) {
                    if (wordW > maxLineWidthPx) {
                        linesForPara += ((wordW - 1) / maxLineWidthPx)
                        curLineWidth = wordW % maxLineWidthPx
                        if (curLineWidth == 0) curLineWidth = maxLineWidthPx
                    } else {
                        curLineWidth = wordW
                    }
                } else if (curLineWidth + spaceW + wordW <= maxLineWidthPx) {
                    curLineWidth += spaceW + wordW
                } else {
                    linesForPara++
                    curLineWidth = wordW.coerceAtMost(maxLineWidthPx)
                }
            }
            totalLines += linesForPara
        }
        return totalLines.coerceAtLeast(1)
    }
}
