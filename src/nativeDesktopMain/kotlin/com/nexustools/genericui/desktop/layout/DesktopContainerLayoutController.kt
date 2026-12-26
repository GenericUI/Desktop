package com.nexustools.genericui.desktop.layout

import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.desktop.dock.DesktopDockWindowNativeImpl
import com.nexustools.genericui.desktop.shell.DesktopWindowNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopContainerNativeImpl
import com.nexustools.genericui.desktop.widget.DesktopTextNativeImpl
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
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssResolveContext
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.layout.BrowserLayoutEngine
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.genericui.style.layout.ComputedLayoutBox
import com.nexustools.genericui.style.layout.IntrinsicSizeMeasurer
import com.nexustools.genericui.style.layout.LayoutNodeAdapter
import com.nexustools.genericui.style.layout.LayoutStyleSnapshot
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared retained-widget layout controller for native desktop containers (`:windows`, `:macos`,
 * `:gtk`, `:kde`).
 *
 * Maintains DOM-ordered [logicalChildren] independently of native Z-order sorting, delegates
 * box-model, flexbox, grid, aspect-ratio, and layered sizing to `:system`'s [BrowserLayoutEngine],
 * resolves `CssPosition.ABSOLUTE` / `FIXED` against the proximal positioned ancestor (or root
 * window viewport for `FIXED`), resolves 2D [CssTransform] (`translate` px/`%`, `scaleX`/`scaleY`,
 * `rotateDeg`), and applies child `setBounds(...)` cleanly.
 */
class DesktopContainerLayoutController(
    private val host: DesktopBaseContainerNativeImpl<*>,
    private val defaultDisplay: CssDisplay? = null,
    private val defaultFlexDirection: FlexDirection? = null,
    private val defaultGapPx: Int = 0,
    private val defaultPadding: EdgeInsets = EdgeInsets.ZERO,
    private val isLayeredHost: Boolean = false,
    private val applyScaleToBounds: Boolean = false
) {
    private class MeasureCacheEntry(
        val availW: Int,
        val availH: Int,
        val vpW: Int,
        val vpH: Int,
        val dependsOnViewport: Boolean,
        val hasMaxWidth: Boolean,
        val hasMaxHeight: Boolean,
        val ignoreRootExplicitHeight: Boolean,
        val heightIndependent: Boolean,
        val widthIndependentAbove: Boolean,
        val treeVer: Long,
        val selfInteriorAttrVer: Long,
        val childSubAttrVer: Long,
        val size: Size
    )

    private class SnapshotCacheEntry(
        val viewportW: Int,
        val viewportH: Int,
        val winVpW: Int,
        val winVpH: Int,
        val dependsOnViewport: Boolean,
        val isLayoutRoot: Boolean,
        val indefiniteCol: Boolean,
        val layeredHost: Boolean,
        val singleContainerFill: Boolean,
        val measureMode: Boolean,
        var attrVer: Long,
        val structuralAttrVer: Long,
        val structuralCompStyleVer: Long,
        var layoutComputedVer: Long,
        val structuralLayoutComputedVer: Long,
        val stateBits: Int,
        var srcBoxW: CssLength?,
        var srcBoxH: CssLength?,
        var srcBoxT: CssLength?,
        var srcBoxR: CssLength?,
        var srcBoxB: CssLength?,
        var srcBoxL: CssLength?,
        var snapshot: LayoutStyleSnapshot
    )

    private class AbsChildLayoutCache(
        val snap: LayoutStyleSnapshot,
        val structAttrVer: Long,
        val structCompVer: Long,
        val structCompStyleVer: Long,
        val attrVer: Long,
        val stateBits: Int,
        val childSubtreeVer: Long,
        val childSubAttrVer: Long,
        val cbW: Int,
        val cbH: Int,
        val cbBoxX: Int,
        val cbBoxY: Int,
        val cbBoxW: Int,
        val cbBoxH: Int,
        val intrinsicW: Int,
        val intrinsicH: Int,
        val marTop: Int,
        val marRight: Int,
        val marBottom: Int,
        val marLeft: Int,
        val srcBoxW: CssLength?,
        val srcBoxH: CssLength?,
        val srcBoxT: CssLength?,
        val srcBoxR: CssLength?,
        val srcBoxB: CssLength?,
        val srcBoxL: CssLength?
    )

    private class PositionedChildLayoutResult(
        val box: ComputedLayoutBox,
        val childSnap: LayoutStyleSnapshot?,
        val cbW: Int,
        val cbH: Int,
        val cbBox: Rect
    )

    @kotlin.concurrent.Volatile
    private var logicalChildrenList: List<NativeImpl<*>> = emptyList()
    private val logicalChildrenLock = KNodePlatformLock()
    private val activeMeasuringHosts: HashSet<DesktopBaseNativeImpl<*>> = HashSet()
    private var isLayingOut: Boolean = false
    private var measureIndefiniteColumnHeight: Boolean = false
    @kotlin.concurrent.Volatile
    private var lastSortedByZOrder: List<DesktopBaseNativeImpl<*>> = emptyList()
    @kotlin.concurrent.Volatile
    private var lastNotifiedZOrder: List<DesktopBaseNativeImpl<*>> = emptyList()
    @kotlin.concurrent.Volatile
    private var lastSortedZAttrVer: Long = -1L
    private val measureCache = arrayOfNulls<MeasureCacheEntry>(16)
    private var measureCacheCursor: Int = 0
    private val snapshotCache = HashMap<DesktopBaseNativeImpl<*>, Array<SnapshotCacheEntry?>>()
    private var snapshotSlotCursor: Int = 0
    @kotlin.concurrent.Volatile
    private var lastLayoutW: Int = -1
    @kotlin.concurrent.Volatile
    private var lastLayoutH: Int = -1
    @kotlin.concurrent.Volatile
    private var lastLayoutVpW: Int = -1
    @kotlin.concurrent.Volatile
    private var lastLayoutVpH: Int = -1
    @kotlin.concurrent.Volatile
    private var lastLayoutDependsOnViewport: Boolean = false
    private var lastHeightForWidthW: Int = -1
    private var lastHeightForWidthH: Int = -1
    private var lastHeightForWidthTreeVer: Long = -1L
    private var lastHeightForWidthSelfInteriorVer: Long = -1L
    private var lastHeightForWidthChildSubAttrVer: Long = -1L
    @kotlin.concurrent.Volatile
    private var lastLayoutSubtreeVer: Long = -1L
    @kotlin.concurrent.Volatile
    private var lastLayoutSelfInteriorAttrVer: Long = -1L
    @kotlin.concurrent.Volatile
    private var lastLayoutChildSubAttrVer: Long = -1L
    private var lastChildCount: Int = -1
    private var lastLogicalCount: Int = -1
    private var lastChildRefs: Array<DesktopBaseNativeImpl<*>?> = emptyArray()
    private var lastChildSubtreeVers: LongArray = LongArray(0)
    private var lastChildSubtreeAttrVers: LongArray = LongArray(0)
    private var lastChildSelfAttrVers: LongArray = LongArray(0)
    private var lastChildWasVisible: BooleanArray = BooleanArray(0)
    private var lastChildWasAbsolute: BooleanArray = BooleanArray(0)
    private var lastChildZIndices: IntArray = IntArray(0)
    private var lastChildAbsCache: Array<AbsChildLayoutCache?> = emptyArray()
    @kotlin.concurrent.Volatile
    private var fullLayoutEpoch: Long = 0L
    private var lastChildFullLayoutEpochs: LongArray = LongArray(0)

    internal fun currentFullLayoutEpoch(): Long = fullLayoutEpoch
    private var cachedHostLayeredFlag: Boolean = false
    private var cachedHostLayeredVer: Long = -1L

    var onZOrderUpdated: ((List<DesktopBaseNativeImpl<*>>) -> Unit)? = null
    var onLayoutCompleted: ((List<DesktopBaseNativeImpl<*>>) -> Unit)? = null

    private inline fun <T> withLogicalChildrenLock(block: () -> T): T =
        logicalChildrenLock.withLock(block)

    init {
        logicalChildrenList = host.rawChildImplsSnapshot()
    }

    fun addLogicalChild(childImpl: NativeImpl<*>, index: Int = -1) {
        withLogicalChildrenLock {
            val current = logicalChildrenList
            val next = ArrayList<NativeImpl<*>>(current.size + 1)
            for (item in current) {
                if (item !== childImpl) {
                    next.add(item)
                }
            }
            if (index < 0 || index >= next.size) {
                next.add(childImpl)
            } else {
                next.add(index, childImpl)
            }
            logicalChildrenList = next
        }
        invalidateZOrder()
    }

    fun removeLogicalChild(childImpl: NativeImpl<*>) {
        withLogicalChildrenLock {
            val current = logicalChildrenList
            if (current.any { it === childImpl }) {
                val next = ArrayList<NativeImpl<*>>(current.size)
                for (item in current) {
                    if (item !== childImpl) {
                        next.add(item)
                    }
                }
                logicalChildrenList = next
            }
        }
        invalidateZOrder()
        if (childImpl is DesktopBaseNativeImpl<*>) {
            snapshotCache.remove(childImpl)
        }
    }

    fun clearLogicalChildren() {
        withLogicalChildrenLock {
            logicalChildrenList = emptyList()
        }
        invalidateZOrder()
        snapshotCache.clear()
    }

    fun getLogicalChildren(): List<NativeImpl<*>> = logicalChildrenList

    private fun clearLastChildTracking() {
        lastChildCount = -1
        lastLogicalCount = -1
        lastChildRefs.fill(null)
        lastChildAbsCache.fill(null)
    }

    fun invalidateZOrder() {
        fullLayoutEpoch++
        withLogicalChildrenLock {
            lastSortedByZOrder = emptyList()
            lastNotifiedZOrder = emptyList()
            lastSortedZAttrVer = -1L
            lastLayoutW = -1
            lastHeightForWidthW = -1
        }
        measureCache.fill(null)
        clearLastChildTracking()
    }

    fun resolveChildrenSortedByZIndex(): List<DesktopBaseNativeImpl<*>> {
        val snapshotChildren = logicalChildrenList
        if (snapshotChildren.isEmpty()) return emptyList()
        val curZAttrVer = host.nativeWidget.subtreeAttrMutationVersion
        val cachedOrder = lastSortedByZOrder
        if (cachedOrder.isNotEmpty() &&
            lastSortedZAttrVer == curZAttrVer &&
            cachedOrder.size == snapshotChildren.size
        ) {
            return cachedOrder
        }
        val children = snapshotChildren.filterIsInstance<DesktopBaseNativeImpl<*>>()
        val sorted = if (children.size <= 1) {
            children
        } else {
            val firstZ = children[0].nativeWidget.effectiveZIndex()
            var needsSort = false
            for (i in 1 until children.size) {
                if (children[i].nativeWidget.effectiveZIndex() != firstZ) {
                    needsSort = true
                    break
                }
            }
            if (!needsSort) {
                children
            } else {
                children.withIndex()
                    .sortedWith(compareBy({ it.value.nativeWidget.effectiveZIndex() }, { it.index }))
                    .map { it.value }
            }
        }
        withLogicalChildrenLock {
            lastSortedByZOrder = sorted
            lastSortedZAttrVer = curZAttrVer
        }
        return sorted
    }

    fun measurePreferredSize(maxWidth: Float?, maxHeight: Float?): Size =
        measurePreferredSizeInternal(maxWidth, maxHeight, ignoreRootExplicitHeight = false)

    internal fun measureScrollableContentSize(maxWidth: Float?): Size =
        measurePreferredSizeInternal(maxWidth, maxHeight = null, ignoreRootExplicitHeight = true)

    fun measureHeightAndLayoutForWidth(width: Int, minHeight: Int): Int {
        val safeW = width.coerceAtLeast(1)
        val safeMinH = minHeight.coerceAtLeast(1)
        val subTreeVer = host.nativeWidget.subtreeMutationVersion
        val selfInteriorVer = host.nativeWidget.selfInteriorLayoutAttrVersion
        val childSubAttrVer = host.nativeWidget.childSubtreeAttrMutationVersion
        if (lastHeightForWidthW == safeW &&
            lastHeightForWidthTreeVer == subTreeVer &&
            lastHeightForWidthSelfInteriorVer == selfInteriorVer &&
            lastHeightForWidthChildSubAttrVer == childSubAttrVer
        ) {
            val h = lastHeightForWidthH.coerceAtLeast(safeMinH)
            layoutInBounds(safeW.toFloat(), h.toFloat())
            return h
        }
        for (i in measureCache.indices) {
            val entry = measureCache[i] ?: continue
            if (entry.availW == safeW &&
                entry.hasMaxWidth &&
                !entry.ignoreRootExplicitHeight &&
                entry.treeVer == subTreeVer &&
                entry.selfInteriorAttrVer == selfInteriorVer &&
                entry.childSubAttrVer == childSubAttrVer &&
                entry.heightIndependent
            ) {
                val h = entry.size.height.coerceAtLeast(safeMinH)
                layoutInBounds(safeW.toFloat(), h.toFloat())
                return h
            }
        }
        val packedVp = host.resolveViewportSizePacked()
        val curWinVpW = (packedVp ushr 32).toInt().coerceAtLeast(1)
        val curWinVpH = (packedVp and 0xFFFFFFFFL).toInt().coerceAtLeast(1)
        val rootSnapshot = buildSnapshotFor(
            impl = host,
            viewportW = safeW,
            viewportH = 1,
            isLayoutRoot = true,
            measureMode = true,
            knownWinVpW = curWinVpW,
            knownWinVpH = curWinVpH
        )
        val explicitRootH = resolveRootExplicitHeight(host, rootSnapshot, 0)
        if (explicitRootH != null) {
            val clampedExplicit = explicitRootH.coerceAtLeast(0)
            if (host.nativeWidget.subtreeMutationVersion == subTreeVer &&
                host.nativeWidget.selfInteriorLayoutAttrVersion == selfInteriorVer &&
                host.nativeWidget.childSubtreeAttrMutationVersion == childSubAttrVer
            ) {
                lastHeightForWidthW = safeW
                lastHeightForWidthH = clampedExplicit
                lastHeightForWidthTreeVer = subTreeVer
                lastHeightForWidthSelfInteriorVer = selfInteriorVer
                lastHeightForWidthChildSubAttrVer = childSubAttrVer
            }
            val finalH = clampedExplicit.coerceAtLeast(safeMinH)
            layoutInBounds(safeW.toFloat(), finalH.toFloat())
            return finalH
        }
        val isColumnFlexRoot = (rootSnapshot.display == CssDisplay.FLEX || rootSnapshot.display == CssDisplay.INLINE_FLEX) &&
            (rootSnapshot.flexDirection == FlexDirection.COLUMN ||
                rootSnapshot.flexDirection == FlexDirection.COLUMN_REVERSE)
        val insetTop = rootSnapshot.padding.top + rootSnapshot.border.top
        val insetBottom = rootSnapshot.padding.bottom + rootSnapshot.border.bottom

        if (rootSnapshot.flexWrap == FlexWrap.NOWRAP &&
            !isColumnFlexRoot &&
            !isEffectivelyLayered(host.nativeWidget) &&
            !isLayingOut &&
            logicalChildrenList.isNotEmpty() &&
            activeMeasuringHosts.add(host)
        ) {
            var spMeasuredH = -1
            var spCanSinglePass = true
            var handledSinglePass = false
            isLayingOut = true
            try {
                val capturedSnapshots = HashMap<DesktopBaseNativeImpl<*>, LayoutStyleSnapshot>()
                val engine = createEngine(
                    root = host,
                    measureMode = false,
                    capturedSnapshots = capturedSnapshots,
                    knownWinVpW = curWinVpW,
                    knownWinVpH = curWinVpH
                )
                val computeW = resolveRootExplicitWidth(host, rootSnapshot, safeW) ?: safeW
                val layoutBox = engine.computeLayout(host, Rect(0, 0, computeW, safeMinH))
                val children = logicalDesktopChildrenOf(host)
                val childResults = layoutBox.children
                var maxChildBottom = layoutBox.contentBox.y
                var maxChildOuterH = 0
                var visibleCount = 0
                for (i in children.indices) {
                    val child = children[i]
                    if (!child.isVisible()) continue
                    val cSnap = capturedSnapshots[child]
                    if (cSnap == null) {
                        spCanSinglePass = false
                        break
                    }
                    if (cSnap.display == CssDisplay.NONE) continue
                    if (cSnap.position == CssPosition.ABSOLUTE ||
                        cSnap.position == CssPosition.FIXED ||
                        cSnap.layerRole != null ||
                        child.nativeWidget.hasHeightUtilityClass ||
                        cSnap.height?.unit.let { it == CssUnit.PERCENT || it == CssUnit.VH } ||
                        cSnap.minHeight?.unit.let { it == CssUnit.PERCENT || it == CssUnit.VH } ||
                        cSnap.maxHeight?.unit.let { it == CssUnit.PERCENT || it == CssUnit.VH }
                    ) {
                        spCanSinglePass = false
                        break
                    }
                    val box = childResults.getOrNull(i) ?: continue
                    if (!box.isVisibleInLayout) continue
                    visibleCount++
                    maxChildBottom = max(maxChildBottom, box.borderBox.bottom + box.margin.bottom)
                    maxChildOuterH = max(maxChildOuterH, box.borderBox.height + box.margin.top + box.margin.bottom)
                }
                if (spCanSinglePass) {
                    val contentUsedH = if (visibleCount > 0) {
                        max(maxChildBottom - layoutBox.contentBox.y, maxChildOuterH).coerceAtLeast(0)
                    } else {
                        0
                    }
                    spMeasuredH = (contentUsedH + insetTop + insetBottom).coerceAtLeast(1)
                    if (spMeasuredH <= safeMinH && computeW == safeW) {
                        if (host.nativeWidget.subtreeMutationVersion == subTreeVer &&
                            host.nativeWidget.selfInteriorLayoutAttrVersion == selfInteriorVer &&
                            host.nativeWidget.childSubtreeAttrMutationVersion == childSubAttrVer
                        ) {
                            lastHeightForWidthW = safeW
                            lastHeightForWidthH = spMeasuredH
                            lastHeightForWidthTreeVer = subTreeVer
                            lastHeightForWidthSelfInteriorVer = selfInteriorVer
                            lastHeightForWidthChildSubAttrVer = childSubAttrVer
                        }
                        applyComputedLayoutResult(
                            safeW = safeW,
                            safeH = safeMinH,
                            curWinVpW = curWinVpW,
                            curWinVpH = curWinVpH,
                            result = layoutBox,
                            capturedSnapshots = capturedSnapshots,
                            subVer = subTreeVer,
                            selfInteriorVer = selfInteriorVer,
                            childSubAttrVer = childSubAttrVer
                        )
                        handledSinglePass = true
                    }
                }
            } finally {
                isLayingOut = false
                activeMeasuringHosts.remove(host)
            }
            if (handledSinglePass) {
                return safeMinH
            }
            if (spCanSinglePass && spMeasuredH > safeMinH) {
                if (host.nativeWidget.subtreeMutationVersion == subTreeVer &&
                    host.nativeWidget.selfInteriorLayoutAttrVersion == selfInteriorVer &&
                    host.nativeWidget.childSubtreeAttrMutationVersion == childSubAttrVer
                ) {
                    lastHeightForWidthW = safeW
                    lastHeightForWidthH = spMeasuredH
                    lastHeightForWidthTreeVer = subTreeVer
                    lastHeightForWidthSelfInteriorVer = selfInteriorVer
                    lastHeightForWidthChildSubAttrVer = childSubAttrVer
                }
                layoutInBounds(safeW.toFloat(), spMeasuredH.toFloat())
                return spMeasuredH
            }
        }

        val measuredH = if (!activeMeasuringHosts.add(host)) {
            (resolveExplicitHeightPx(host) ?: host.nativeWidget.bounds.height.takeIf { it > 0 } ?: 1).coerceAtLeast(1)
        } else {
            try {
                val capturedSnapshots = HashMap<DesktopBaseNativeImpl<*>, LayoutStyleSnapshot>()
                val engine = createEngine(
                    root = host,
                    measureMode = true,
                    capturedSnapshots = capturedSnapshots,
                    knownWinVpW = curWinVpW,
                    knownWinVpH = curWinVpH
                )
                val computeW = resolveRootExplicitWidth(host, rootSnapshot, safeW) ?: safeW
                val prevIndefiniteCol = measureIndefiniteColumnHeight
                measureIndefiniteColumnHeight = isColumnFlexRoot
                val layoutBox = try {
                    engine.computeLayout(host, Rect(0, 0, computeW, 0))
                } finally {
                    measureIndefiniteColumnHeight = prevIndefiniteCol
                }
                val childResults = layoutBox.children
                var maxChildBottom = layoutBox.contentBox.y
                var visibleCount = 0
                for (box in childResults) {
                    if (!box.isVisibleInLayout) continue
                    visibleCount++
                    maxChildBottom = max(maxChildBottom, box.borderBox.bottom + box.margin.bottom)
                }
                val contentUsedH = if (visibleCount > 0) (maxChildBottom - layoutBox.contentBox.y).coerceAtLeast(0) else 0
                (contentUsedH + insetTop + insetBottom).coerceAtLeast(1)
            } finally {
                activeMeasuringHosts.remove(host)
            }
        }
        if (host.nativeWidget.subtreeMutationVersion == subTreeVer &&
            host.nativeWidget.selfInteriorLayoutAttrVersion == selfInteriorVer &&
            host.nativeWidget.childSubtreeAttrMutationVersion == childSubAttrVer
        ) {
            lastHeightForWidthW = safeW
            lastHeightForWidthH = measuredH
            lastHeightForWidthTreeVer = subTreeVer
            lastHeightForWidthSelfInteriorVer = selfInteriorVer
            lastHeightForWidthChildSubAttrVer = childSubAttrVer
        }
        val finalH = measuredH.coerceAtLeast(safeMinH)
        layoutInBounds(safeW.toFloat(), finalH.toFloat())
        return finalH
    }

    private fun measurePreferredSizeInternal(
        maxWidth: Float?,
        maxHeight: Float?,
        ignoreRootExplicitHeight: Boolean
    ): Size {
        if (!activeMeasuringHosts.add(host)) {
            val expW = resolveExplicitWidthPx(host) ?: host.nativeWidget.bounds.width.takeIf { it > 0 } ?: 1
            val expH = if (ignoreRootExplicitHeight) {
                1
            } else {
                resolveExplicitHeightPx(host) ?: host.nativeWidget.bounds.height.takeIf { it > 0 } ?: 1
            }
            return Size(expW.coerceAtLeast(1), expH.coerceAtLeast(1))
        }
        return try {
            val safeAvailW = (maxWidth?.roundToInt() ?: resolveReferenceWidthPx(host)).coerceAtLeast(1)
            val safeAvailH = (maxHeight?.roundToInt() ?: 0).coerceAtLeast(0)
            val packedVp = host.resolveViewportSizePacked()
            val curWinVpW = (packedVp ushr 32).toInt().coerceAtLeast(1)
            val curWinVpH = (packedVp and 0xFFFFFFFFL).toInt().coerceAtLeast(1)
            val curWinVpWF = curWinVpW.toFloat()
            val curWinVpHF = curWinVpH.toFloat()
            val hasMaxW = (maxWidth != null)
            val hasMaxH = (maxHeight != null)
            val subTreeVer = host.nativeWidget.subtreeMutationVersion
            val selfInteriorVer = host.nativeWidget.selfInteriorLayoutAttrVersion
            val childSubAttrVer = host.nativeWidget.childSubtreeAttrMutationVersion
            for (i in measureCache.indices) {
                val entry = measureCache[i] ?: continue
                if ((!entry.dependsOnViewport || (entry.vpW == curWinVpW && entry.vpH == curWinVpH)) &&
                    (entry.availW == safeAvailW || (entry.widthIndependentAbove && safeAvailW >= entry.size.width)) &&
                    entry.hasMaxWidth == hasMaxW &&
                    entry.ignoreRootExplicitHeight == ignoreRootExplicitHeight &&
                    entry.treeVer == subTreeVer &&
                    entry.selfInteriorAttrVer == selfInteriorVer &&
                    entry.childSubAttrVer == childSubAttrVer &&
                    (entry.heightIndependent || (entry.hasMaxHeight == hasMaxH && entry.availH == safeAvailH))
                ) {
                    return entry.size
                }
            }
            val capturedSnapshots = HashMap<DesktopBaseNativeImpl<*>, LayoutStyleSnapshot>()
            val capturedMeasured = HashMap<DesktopBaseNativeImpl<*>, Size>()
            val engine = createEngine(
                root = host,
                measureMode = true,
                capturedSnapshots = capturedSnapshots,
                capturedMeasured = capturedMeasured,
                knownWinVpW = curWinVpW,
                knownWinVpH = curWinVpH
            )
            val rootSnapshot = buildSnapshotFor(
                impl = host,
                viewportW = safeAvailW,
                viewportH = safeAvailH.coerceAtLeast(1),
                isLayoutRoot = true,
                measureMode = true,
                knownWinVpW = curWinVpW,
                knownWinVpH = curWinVpH
            )
            val explicitRootW = resolveRootExplicitWidth(host, rootSnapshot, safeAvailW)
            val explicitRootH = if (ignoreRootExplicitHeight) {
                null
            } else {
                resolveRootExplicitHeight(host, rootSnapshot, safeAvailH)
            }
            if (explicitRootW != null && explicitRootH != null) {
                val resultSize = Size(explicitRootW.coerceAtLeast(0), explicitRootH.coerceAtLeast(0))
                val rootVpDep = hasAnyViewportDependency(host) ||
                    rootSnapshot.width?.dependsOnViewport() == true ||
                    rootSnapshot.height?.dependsOnViewport() == true
                val hUnit = rootSnapshot.height?.unit
                val isHIndep = hUnit != CssUnit.PERCENT && !rootVpDep
                val isWIndepAbove = rootSnapshot.width?.unit != CssUnit.PERCENT &&
                    !rootVpDep &&
                    !host.nativeWidget.hasWidthUtilityClass &&
                    !host.nativeWidget.hasResponsiveLayoutClass
                if (host.nativeWidget.subtreeMutationVersion == subTreeVer &&
                    host.nativeWidget.selfInteriorLayoutAttrVersion == selfInteriorVer &&
                    host.nativeWidget.childSubtreeAttrMutationVersion == childSubAttrVer
                ) {
                    measureCache[measureCacheCursor] = MeasureCacheEntry(
                        availW = safeAvailW,
                        availH = safeAvailH,
                        vpW = curWinVpW,
                        vpH = curWinVpH,
                        dependsOnViewport = rootVpDep,
                        hasMaxWidth = hasMaxW,
                        hasMaxHeight = hasMaxH,
                        ignoreRootExplicitHeight = ignoreRootExplicitHeight,
                        heightIndependent = isHIndep,
                        widthIndependentAbove = isWIndepAbove,
                        treeVer = subTreeVer,
                        selfInteriorAttrVer = selfInteriorVer,
                        childSubAttrVer = childSubAttrVer,
                        size = resultSize
                    )
                    measureCacheCursor = (measureCacheCursor + 1) % measureCache.size
                }
                return resultSize
            }

            val computeW = explicitRootW ?: safeAvailW
            val computeH = explicitRootH ?: 0

            val isColumnFlexRoot = (rootSnapshot.display == CssDisplay.FLEX || rootSnapshot.display == CssDisplay.INLINE_FLEX) &&
                (rootSnapshot.flexDirection == FlexDirection.COLUMN ||
                    rootSnapshot.flexDirection == FlexDirection.COLUMN_REVERSE)
            val prevIndefiniteCol = measureIndefiniteColumnHeight
            measureIndefiniteColumnHeight = (explicitRootH == null && isColumnFlexRoot)
            val layoutBox = try {
                engine.computeLayout(host, Rect(0, 0, computeW, computeH))
            } finally {
                measureIndefiniteColumnHeight = prevIndefiniteCol
            }

            val children = logicalDesktopChildrenOf(host)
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

            val insetLeft = rootSnapshot.padding.left + rootSnapshot.border.left
            val insetRight = rootSnapshot.padding.right + rootSnapshot.border.right
            val insetTop = rootSnapshot.padding.top + rootSnapshot.border.top
            val insetBottom = rootSnapshot.padding.bottom + rootSnapshot.border.bottom
            val contentUsedW = if (visibleCount > 0) (maxChildRight - layoutBox.contentBox.x).coerceAtLeast(0) else 0
            val contentUsedH = if (visibleCount > 0) (maxChildBottom - layoutBox.contentBox.y).coerceAtLeast(0) else 0

            val outW = if (explicitRootW != null) {
                explicitRootW
            } else {
                val naturalContentW = if (!isEffectivelyLayered(host.nativeWidget)) {
                    val isFlexRow = (rootSnapshot.display == CssDisplay.FLEX ||
                        rootSnapshot.display == CssDisplay.INLINE_FLEX ||
                        rootSnapshot.display == CssDisplay.GRID ||
                        rootSnapshot.isGridRow) &&
                        (rootSnapshot.flexDirection == FlexDirection.ROW ||
                            rootSnapshot.flexDirection == FlexDirection.ROW_REVERSE)
                    val innerAvailW = (computeW - insetLeft - insetRight).coerceAtLeast(1)
                    val refH = safeAvailH.coerceAtLeast(1)
                    var sumOuterW = 0
                    var maxOuterW = 0
                    var flowCount = 0
                    for (i in children.indices) {
                        val child = children[i]
                        if (!child.isVisible()) continue
                        val cSnap = capturedSnapshots[child]
                            ?: buildSnapshotFor(
                                child,
                                innerAvailW,
                                refH,
                                isLayoutRoot = false,
                                measureMode = true,
                                knownWinVpW = curWinVpW,
                                knownWinVpH = curWinVpH
                            )
                        if (cSnap.display == CssDisplay.NONE) continue
                        if (cSnap.position == CssPosition.ABSOLUTE || cSnap.position == CssPosition.FIXED || cSnap.layerRole != null) continue
                        val box = childResults.getOrNull(i)
                        val explicitChildW = cSnap.width
                            ?.takeIf { !it.isAuto && !it.isNone && it.unit != CssUnit.PERCENT }
                            ?.resolvePx(
                                referencePx = innerAvailW.toFloat(),
                                viewportWidthPx = curWinVpWF,
                                viewportHeightPx = curWinVpHF
                            )?.roundToInt()
                        val intrinsicW = explicitChildW
                            ?: capturedMeasured[child]?.width
                            ?: cSnap.flexBasis?.takeIf { !it.isAuto && it.unit != CssUnit.PERCENT }
                                ?.resolvePx(referencePx = innerAvailW.toFloat())?.roundToInt()
                            ?: box?.borderBox?.width
                            ?: 0
                        val mL = box?.margin?.left
                            ?: cSnap.marginLeft?.takeIf { !it.isAuto && it.unit != CssUnit.PERCENT }
                                ?.resolvePx(referencePx = innerAvailW.toFloat())?.roundToInt()
                            ?: 0
                        val mR = box?.margin?.right
                            ?: cSnap.marginRight?.takeIf { !it.isAuto && it.unit != CssUnit.PERCENT }
                                ?.resolvePx(referencePx = innerAvailW.toFloat())?.roundToInt()
                            ?: 0
                        val outerW = intrinsicW + mL + mR
                        sumOuterW += outerW
                        if (outerW > maxOuterW) maxOuterW = outerW
                        flowCount++
                    }
                    when {
                        flowCount == 0 -> contentUsedW
                        isFlexRow -> {
                            val rowW = sumOuterW + (flowCount - 1) * rootSnapshot.columnGapPx
                            if (maxWidth != null && rootSnapshot.flexWrap != FlexWrap.NOWRAP) {
                                rowW.coerceAtMost(innerAvailW)
                            } else {
                                rowW
                            }
                        }
                        else -> if (maxWidth != null) maxOuterW.coerceAtMost(innerAvailW) else maxOuterW
                    }
                } else {
                    contentUsedW
                }
                var unclampedW = naturalContentW + insetLeft + insetRight
                rootSnapshot.minWidth?.takeIf { !it.isAuto && !it.isNone && it.unit != CssUnit.PERCENT }
                    ?.resolvePx(referencePx = safeAvailW.toFloat(), viewportWidthPx = curWinVpWF, viewportHeightPx = curWinVpHF)
                    ?.roundToInt()?.let { minW -> if (unclampedW < minW) unclampedW = minW }
                rootSnapshot.maxWidth?.takeIf { !it.isAuto && !it.isNone && (it.unit != CssUnit.PERCENT || safeAvailW > 0) }
                    ?.resolvePx(referencePx = safeAvailW.toFloat(), viewportWidthPx = curWinVpWF, viewportHeightPx = curWinVpHF)
                    ?.roundToInt()?.let { maxW -> if (unclampedW > maxW) unclampedW = maxW }
                unclampedW
            }.coerceAtLeast(if (explicitRootW == 0) 0 else 1)

            val outH = (explicitRootH ?: (contentUsedH + insetTop + insetBottom)).coerceAtLeast(if (explicitRootH == 0) 0 else 1)
            val resultSize = Size(outW, outH)
            val subtreeVpDependent = hasAnyViewportDependency(host) ||
                children.any { child -> child.isVisible() && hasAnyViewportDependency(child) }
            val isHeightIndependent = explicitRootH == null &&
                !subtreeVpDependent &&
                !isViewportRelativeLen(rootSnapshot.height) &&
                !isViewportRelativeLen(rootSnapshot.minHeight) &&
                !isViewportRelativeLen(rootSnapshot.maxHeight) &&
                !host.nativeWidget.hasHeightUtilityClass &&
                children.all { child ->
                    if (!child.isVisible()) return@all true
                    val cSnap = capturedSnapshots[child]
                    if (cSnap == null || cSnap.display == CssDisplay.NONE) return@all cSnap != null
                    !child.nativeWidget.hasHeightUtilityClass &&
                        !isViewportRelativeLen(cSnap.height) &&
                        !isViewportRelativeLen(cSnap.minHeight) &&
                        !isViewportRelativeLen(cSnap.maxHeight)
                }
            val isWidthIndependentAbove = outW < safeAvailW &&
                !subtreeVpDependent &&
                (explicitRootW == null || !isViewportRelativeLen(rootSnapshot.width)) &&
                !host.nativeWidget.hasResponsiveLayoutClass &&
                !host.nativeWidget.hasWidthUtilityClass &&
                !isEffectivelyLayered(host.nativeWidget) &&
                rootSnapshot.display != CssDisplay.GRID &&
                !rootSnapshot.isGridRow &&
                !isViewportRelativeLen(rootSnapshot.width) &&
                !isViewportRelativeLen(rootSnapshot.minWidth) &&
                !isViewportRelativeLen(rootSnapshot.maxWidth) &&
                !hasViewportRelativeSpacing(host.getComponentStyle(), host.resolveEffectiveStyle()) &&
                children.all { child ->
                    if (!child.isVisible()) return@all true
                    val cSnap = capturedSnapshots[child]
                    if (cSnap == null || cSnap.display == CssDisplay.NONE) return@all cSnap != null
                    !isViewportRelativeLen(cSnap.width) &&
                        !isViewportRelativeLen(cSnap.minWidth) &&
                        !isViewportRelativeLen(cSnap.maxWidth) &&
                        !isViewportRelativeLen(cSnap.flexBasis) &&
                        cSnap.gridColSpan == null &&
                        cSnap.aspectRatio == null &&
                        !child.nativeWidget.hasResponsiveLayoutClass &&
                        !child.nativeWidget.hasWidthUtilityClass &&
                        !hasViewportRelativeSpacing(child.getComponentStyle(), child.resolveEffectiveStyle())
                }
            if (host.nativeWidget.subtreeMutationVersion == subTreeVer &&
                host.nativeWidget.selfInteriorLayoutAttrVersion == selfInteriorVer &&
                host.nativeWidget.childSubtreeAttrMutationVersion == childSubAttrVer
            ) {
                measureCache[measureCacheCursor] = MeasureCacheEntry(
                    availW = safeAvailW,
                    availH = safeAvailH,
                    vpW = curWinVpW,
                    vpH = curWinVpH,
                    dependsOnViewport = subtreeVpDependent,
                    hasMaxWidth = hasMaxW,
                    hasMaxHeight = hasMaxH,
                    ignoreRootExplicitHeight = ignoreRootExplicitHeight,
                    heightIndependent = isHeightIndependent,
                    widthIndependentAbove = isWidthIndependentAbove,
                    treeVer = subTreeVer,
                    selfInteriorAttrVer = selfInteriorVer,
                    childSubAttrVer = childSubAttrVer,
                    size = resultSize
                )
                measureCacheCursor = (measureCacheCursor + 1) % measureCache.size
            }
            resultSize
        } finally {
            activeMeasuringHosts.remove(host)
        }
    }

    internal fun canRelayoutAbsoluteDescendantsOnly(): Boolean {
        if (lastLayoutW <= 0 || lastLayoutH <= 0 || isLayingOut) return false
        if (host.nativeWidget.selfInteriorLayoutAttrVersion != lastLayoutSelfInteriorAttrVer) return false
        val logical = logicalChildrenList
        val count = lastChildCount
        if (count <= 0 || logical.size != count || lastLogicalCount != count) return false
        val refs = lastChildRefs
        val subVers = lastChildSubtreeVers
        val subAttrVers = lastChildSubtreeAttrVers
        val selfAttrVers = lastChildSelfAttrVers
        val wasVis = lastChildWasVisible
        val wasAbs = lastChildWasAbsolute
        val zArr = lastChildZIndices
        val fullEpochs = lastChildFullLayoutEpochs
        if (fullEpochs.size < count) return false
        for (i in 0 until count) {
            val prevChild = refs[i] ?: return false
            val curRaw = logical[i]
            if (curRaw !== prevChild) return false
            val curVis = prevChild.isVisible() && prevChild.nativeWidget.visible
            val cw = prevChild.nativeWidget
            val isSameAbsChild = wasAbs[i] &&
                resolveRawCssPosition(cw) == CssPosition.ABSOLUTE &&
                cw.effectiveZIndex() == zArr[i]
            if (curVis != wasVis[i]) {
                if (!isSameAbsChild) return false
                continue
            }
            val childFullEpochMatches = prevChild !is DesktopBaseContainerNativeImpl<*> ||
                prevChild.currentFullLayoutEpoch() == fullEpochs[i]
            if (cw.subtreeMutationVersion == subVers[i] &&
                cw.subtreeAttrMutationVersion == subAttrVers[i] &&
                childFullEpochMatches
            ) {
                continue
            }
            if (isSameAbsChild) {
                continue
            }
            if (!wasAbs[i] &&
                prevChild is DesktopBaseContainerNativeImpl<*> &&
                childFullEpochMatches &&
                cw.selfAttrMutationVersion == selfAttrVers[i] &&
                cw.bounds.width > 0 &&
                cw.bounds.height > 0 &&
                prevChild.canRelayoutAbsoluteDescendantsOnly()
            ) {
                continue
            }
            return false
        }
        return true
    }

    private fun tryIncrementalAbsoluteRelayout(safeW: Int, safeH: Int): Boolean {
        if (safeW != lastLayoutW || safeH != lastLayoutH || !canRelayoutAbsoluteDescendantsOnly()) {
            return false
        }
        val count = lastChildCount
        val refs = lastChildRefs
        val subVers = lastChildSubtreeVers
        val subAttrVers = lastChildSubtreeAttrVers
        val selfAttrVers = lastChildSelfAttrVers
        val wasAbs = lastChildWasAbsolute
        val cb = resolveContainingBlockForPositionedChild(CssPosition.ABSOLUTE)
        isLayingOut = true
        return try {
            val packedVp = host.resolveViewportSizePacked()
            val curWinVpW = (packedVp ushr 32).toInt().coerceAtLeast(1)
            val curWinVpH = (packedVp and 0xFFFFFFFFL).toInt().coerceAtLeast(1)
            val curWinVpWF = curWinVpW.toFloat()
            val curWinVpHF = curWinVpH.toFloat()
            val wasVis = lastChildWasVisible
            for (i in 0 until count) {
                val child = refs[i] ?: continue
                val cw = child.nativeWidget
                val curVis = child.isVisible() && cw.visible
                if (curVis == wasVis[i] &&
                    cw.subtreeMutationVersion == subVers[i] &&
                    cw.subtreeAttrMutationVersion == subAttrVers[i]
                ) {
                    continue
                }
                if (wasAbs[i]) {
                    if (curVis) {
                        var targetRect: Rect? = null
                        val cbTarget: DesktopBaseNativeImpl<*>
                        val targetW: Int
                        val targetH: Int
                        val offsetX: Int
                        val offsetY: Int
                        if (cb != null) {
                            cbTarget = cb.first
                            offsetX = cb.second
                            offsetY = cb.third
                            targetW = cbTarget.nativeWidget.bounds.width.takeIf { it > 0 }
                                ?: resolveExplicitWidthPx(cbTarget)
                                ?: safeW
                            targetH = cbTarget.nativeWidget.bounds.height.takeIf { it > 0 }
                                ?: resolveExplicitHeightPx(cbTarget)
                                ?: safeH
                        } else {
                            cbTarget = host
                            offsetX = 0
                            offsetY = 0
                            targetW = safeW
                            targetH = safeH
                        }
                        targetRect = tryFastComputePositionedChildRect(
                            index = i,
                            child = child,
                            cbW = targetW,
                            cbH = targetH,
                            offsetX = offsetX,
                            offsetY = offsetY
                        )
                        if (targetRect == null) {
                            val posRes = computePositionedChildResult(
                                cbTarget,
                                child,
                                targetW,
                                targetH,
                                knownWinVpW = curWinVpW,
                                knownWinVpH = curWinVpH
                            )
                            if (posRes != null) {
                                val rawRect = posRes.box.borderBox
                                targetRect = if (offsetX != 0 || offsetY != 0) {
                                    Rect(
                                        x = rawRect.x - offsetX,
                                        y = rawRect.y - offsetY,
                                        width = rawRect.width,
                                        height = rawRect.height
                                    )
                                } else {
                                    rawRect
                                }
                                if (i in lastChildAbsCache.indices) {
                                    lastChildAbsCache[i] = posRes.childSnap?.let { cs ->
                                        buildAbsChildCache(
                                            child = child,
                                            childSnap = cs,
                                            childBox = posRes.box,
                                            cbW = posRes.cbW,
                                            cbH = posRes.cbH,
                                            cbBox = posRes.cbBox
                                        )
                                    }
                                }
                            }
                        }
                        val resolvedTransform = resolveEffectiveTransform(child)
                        if (targetRect != null) {
                            val finalRect = if (applyScaleToBounds && resolvedTransform != null) {
                                applyScaleAroundCenter(targetRect, resolvedTransform)
                            } else {
                                targetRect
                            }
                            child.setResolvedTransform(resolvedTransform)
                            child.setBounds(finalRect)
                            if (child is DesktopBaseContainerNativeImpl<*>) {
                                child.layoutChildrenInBounds(finalRect.width.toFloat(), finalRect.height.toFloat())
                            }
                        } else {
                            child.setResolvedTransform(resolvedTransform)
                        }
                    }
                    wasVis[i] = curVis
                } else if (child is DesktopBaseContainerNativeImpl<*>) {
                    child.layoutChildrenInBounds(cw.bounds.width.toFloat(), cw.bounds.height.toFloat())
                }
                subVers[i] = cw.subtreeMutationVersion
                subAttrVers[i] = cw.subtreeAttrMutationVersion
                selfAttrVers[i] = cw.selfAttrMutationVersion
            }
            val newSubVer = host.nativeWidget.subtreeMutationVersion
            lastLayoutSubtreeVer = newSubVer
            lastLayoutSelfInteriorAttrVer = host.nativeWidget.selfInteriorLayoutAttrVersion
            lastLayoutChildSubAttrVer = host.nativeWidget.childSubtreeAttrMutationVersion
            lastSortedZAttrVer = host.nativeWidget.subtreeAttrMutationVersion
            onLayoutCompleted?.invoke(lastSortedByZOrder)
            true
        } finally {
            isLayingOut = false
        }
    }

    fun layoutInBounds(
        width: Float,
        height: Float,
        beforeApplyChildren: ((children: List<DesktopBaseNativeImpl<*>>, rects: Array<Rect?>) -> Unit)? = null
    ): Boolean {
        if (isLayingOut) return false
        val w = if (width > 0f) {
            width.roundToInt().takeIf { it > 0 }
        } else {
            val explicitCssW = resolveExplicitCssWidthPx(host)
            if (explicitCssW == 0) return false
            explicitCssW
                ?: resolveExplicitWidthPx(host)
                ?: host.nativeWidget.preferredSize?.width
                ?: host.nativeWidget.bounds.width
        }
        val h = if (height > 0f) {
            height.roundToInt().takeIf { it > 0 }
        } else {
            val explicitCssH = resolveExplicitCssHeightPx(host)
            if (explicitCssH == 0) return false
            explicitCssH
                ?: resolveExplicitHeightPx(host)
                ?: host.nativeWidget.preferredSize?.height
                ?: host.nativeWidget.bounds.height
        }
        if ((w ?: 0) <= 0 && (h ?: 0) <= 0) return false

        val safeW = (w ?: 1).coerceAtLeast(1)
        val safeH = (h ?: 1).coerceAtLeast(1)

        val packedVp = host.resolveViewportSizePacked()
        val curWinVpW = (packedVp ushr 32).toInt().coerceAtLeast(1)
        val curWinVpH = (packedVp and 0xFFFFFFFFL).toInt().coerceAtLeast(1)
        val subVer = host.nativeWidget.subtreeMutationVersion
        val selfInteriorVer = host.nativeWidget.selfInteriorLayoutAttrVersion
        val childSubAttrVer = host.nativeWidget.childSubtreeAttrMutationVersion
        if (safeW == lastLayoutW &&
            safeH == lastLayoutH &&
            (!lastLayoutDependsOnViewport || (curWinVpW == lastLayoutVpW && curWinVpH == lastLayoutVpH)) &&
            subVer == lastLayoutSubtreeVer &&
            selfInteriorVer == lastLayoutSelfInteriorAttrVer &&
            childSubAttrVer == lastLayoutChildSubAttrVer
        ) {
            return false
        }
        if (beforeApplyChildren == null &&
            (!lastLayoutDependsOnViewport || (curWinVpW == lastLayoutVpW && curWinVpH == lastLayoutVpH)) &&
            tryIncrementalAbsoluteRelayout(safeW, safeH)
        ) {
            return true
        }
        if (logicalChildrenList.isEmpty()) {
            if (lastSortedByZOrder.isNotEmpty()) {
                withLogicalChildrenLock {
                    lastSortedByZOrder = emptyList()
                }
                onZOrderUpdated?.invoke(emptyList())
            }
            lastLayoutW = safeW
            lastLayoutH = safeH
            lastLayoutVpW = curWinVpW
            lastLayoutVpH = curWinVpH
            lastLayoutDependsOnViewport = hasAnyViewportDependency(host)
            lastLayoutSubtreeVer = subVer
            lastLayoutSelfInteriorAttrVer = selfInteriorVer
            lastLayoutChildSubAttrVer = childSubAttrVer
            fullLayoutEpoch++
            clearLastChildTracking()
            onLayoutCompleted?.invoke(emptyList())
            return false
        }

        isLayingOut = true
        return try {
            val capturedSnapshots = HashMap<DesktopBaseNativeImpl<*>, LayoutStyleSnapshot>()
            val engine = createEngine(
                host,
                measureMode = false,
                capturedSnapshots = capturedSnapshots,
                knownWinVpW = curWinVpW,
                knownWinVpH = curWinVpH
            )
            val result = engine.computeLayout(host, Rect(0, 0, safeW, safeH))
            applyComputedLayoutResult(
                safeW = safeW,
                safeH = safeH,
                curWinVpW = curWinVpW,
                curWinVpH = curWinVpH,
                result = result,
                capturedSnapshots = capturedSnapshots,
                subVer = subVer,
                selfInteriorVer = selfInteriorVer,
                childSubAttrVer = childSubAttrVer,
                beforeApplyChildren = beforeApplyChildren
            )
            true
        } finally {
            isLayingOut = false
        }
    }

    private fun applyComputedLayoutResult(
        safeW: Int,
        safeH: Int,
        curWinVpW: Int,
        curWinVpH: Int,
        result: ComputedLayoutBox,
        capturedSnapshots: Map<DesktopBaseNativeImpl<*>, LayoutStyleSnapshot>,
        subVer: Long,
        selfInteriorVer: Long,
        childSubAttrVer: Long,
        beforeApplyChildren: ((children: List<DesktopBaseNativeImpl<*>>, rects: Array<Rect?>) -> Unit)? = null
    ) {
        fullLayoutEpoch++
        val rootSnap = capturedSnapshots[host]
            ?: buildSnapshotFor(host, safeW, safeH, isLayoutRoot = true, knownWinVpW = curWinVpW, knownWinVpH = curWinVpH)
        var maxContentRight = result.paddingBox.x
        var maxContentBottom = result.paddingBox.y
        for (cb in result.children) {
            if (!cb.isVisibleInLayout) continue
            maxContentRight = max(maxContentRight, cb.borderBox.right + cb.margin.right)
            maxContentBottom = max(maxContentBottom, cb.borderBox.bottom + cb.margin.bottom)
        }
        val contentExtentW = (maxContentRight - result.paddingBox.x + rootSnap.padding.right)
            .coerceAtLeast(result.paddingBox.width)
        val contentExtentH = (maxContentBottom - result.paddingBox.y + rootSnap.padding.bottom)
            .coerceAtLeast(result.paddingBox.height)
        host.updateOverflowLayoutMetrics(
            viewportWidth = result.paddingBox.width,
            viewportHeight = result.paddingBox.height,
            contentWidth = contentExtentW,
            contentHeight = contentExtentH
        )
        val children = logicalDesktopChildrenOf(host)
        val childBoxes = result.children
        var zArr: IntArray? = null
        var firstZ = 0
        var needsZSort = false
        var positionedResultsByIdx: HashMap<Int, PositionedChildLayoutResult>? = null

        val finalRects = arrayOfNulls<Rect>(children.size)
        val resolvedTransforms = arrayOfNulls<CssTransform>(children.size)

        for (i in children.indices) {
            val child = children[i]
            val snap = capturedSnapshots[child]
                ?: buildSnapshotFor(child, safeW, safeH, isLayoutRoot = false, knownWinVpW = curWinVpW, knownWinVpH = curWinVpH)
            val rawBox = childBoxes.getOrNull(i)
            var targetRect = rawBox?.borderBox
            var effectiveZ = rawBox?.effectiveZIndex ?: snap.zIndex
            if (effectiveZ == 0) {
                val widgetZ = child.nativeWidget.effectiveZIndex()
                if (widgetZ != 0) {
                    effectiveZ = widgetZ
                }
            }

            if (snap.display != CssDisplay.NONE &&
                child.isVisible() &&
                (snap.position == CssPosition.ABSOLUTE || snap.position == CssPosition.FIXED)
            ) {
                val cb = resolveContainingBlockForPositionedChild(snap.position)
                if (cb != null) {
                    val (ancImpl, offsetX, offsetY) = cb
                    val ancW = ancImpl.nativeWidget.bounds.width.takeIf { it > 0 }
                        ?: resolveExplicitWidthPx(ancImpl)
                        ?: safeW
                    val ancH = ancImpl.nativeWidget.bounds.height.takeIf { it > 0 }
                        ?: resolveExplicitHeightPx(ancImpl)
                        ?: safeH
                    val posRes = computePositionedChildResult(
                        ancImpl,
                        child,
                        ancW,
                        ancH,
                        knownWinVpW = curWinVpW,
                        knownWinVpH = curWinVpH
                    )
                    val ancBox = posRes?.box
                    if (ancBox != null) {
                        (positionedResultsByIdx ?: HashMap<Int, PositionedChildLayoutResult>().also {
                            positionedResultsByIdx = it
                        })[i] = posRes
                        targetRect = Rect(
                            x = ancBox.borderBox.x - offsetX,
                            y = ancBox.borderBox.y - offsetY,
                            width = ancBox.borderBox.width,
                            height = ancBox.borderBox.height
                        )
                        effectiveZ = ancBox.effectiveZIndex
                    }
                }
            }

            val resolvedTransform = resolveEffectiveTransform(child)
            resolvedTransforms[i] = resolvedTransform
            if (targetRect != null && snap.display != CssDisplay.NONE && child.isVisible()) {
                finalRects[i] = if (applyScaleToBounds && resolvedTransform != null) {
                    applyScaleAroundCenter(targetRect, resolvedTransform)
                } else {
                    targetRect
                }
            }

            if (i == 0) {
                firstZ = effectiveZ
            } else if (!needsZSort && effectiveZ != firstZ) {
                needsZSort = true
                val arr = IntArray(children.size) { firstZ }
                arr[i] = effectiveZ
                zArr = arr
            } else if (needsZSort) {
                zArr!![i] = effectiveZ
            }
        }

        val expectedChildSubAttrVer = if (beforeApplyChildren != null) {
            beforeApplyChildren.invoke(children, finalRects)
            host.nativeWidget.childSubtreeAttrMutationVersion
        } else {
            childSubAttrVer
        }

        for (i in children.indices) {
            val child = children[i]
            child.setResolvedTransform(resolvedTransforms[i])
            val finalRect = finalRects[i] ?: continue
            child.setBounds(finalRect)
            if (child is DesktopBaseContainerNativeImpl<*>) {
                child.layoutChildrenInBounds(finalRect.width.toFloat(), finalRect.height.toFloat())
            }
        }

        val nextSorted = if (!needsZSort || children.size <= 1) {
            children
        } else {
            val arr = zArr!!
            children.indices
                .sortedWith(compareBy({ arr[it] }, { it }))
                .map { children[it] }
        }
        val prevNotified = lastNotifiedZOrder
        val orderChanged = prevNotified.size != nextSorted.size ||
            prevNotified.indices.any { prevNotified[it] !== nextSorted[it] }
        withLogicalChildrenLock {
            lastSortedByZOrder = nextSorted
            if (orderChanged) {
                lastNotifiedZOrder = nextSorted
            }
        }
        if (orderChanged) {
            onZOrderUpdated?.invoke(nextSorted)
        }
        onLayoutCompleted?.invoke(nextSorted)
        if (host.nativeWidget.subtreeMutationVersion == subVer &&
            host.nativeWidget.selfInteriorLayoutAttrVersion == selfInteriorVer &&
            host.nativeWidget.childSubtreeAttrMutationVersion == expectedChildSubAttrVer
        ) {
            val subtreeVpDependent = hasAnyViewportDependency(host) ||
                children.any { child -> child.isVisible() && hasAnyViewportDependency(child) }
            lastLayoutW = safeW
            lastLayoutH = safeH
            lastLayoutVpW = curWinVpW
            lastLayoutVpH = curWinVpH
            lastLayoutDependsOnViewport = subtreeVpDependent
            lastLayoutSubtreeVer = subVer
            lastLayoutSelfInteriorAttrVer = selfInteriorVer
            lastLayoutChildSubAttrVer = expectedChildSubAttrVer
            withLogicalChildrenLock {
                lastSortedZAttrVer = host.nativeWidget.subtreeAttrMutationVersion
            }
            val cSize = children.size
            lastChildCount = cSize
            lastLogicalCount = logicalChildrenList.size
            if (lastChildRefs.size < cSize) {
                lastChildRefs = arrayOfNulls(cSize)
                lastChildSubtreeVers = LongArray(cSize)
                lastChildSubtreeAttrVers = LongArray(cSize)
                lastChildSelfAttrVers = LongArray(cSize)
                lastChildWasVisible = BooleanArray(cSize)
                lastChildWasAbsolute = BooleanArray(cSize)
                lastChildZIndices = IntArray(cSize)
                lastChildAbsCache = arrayOfNulls(cSize)
                lastChildFullLayoutEpochs = LongArray(cSize)
            } else {
                for (j in cSize until lastChildAbsCache.size) {
                    lastChildAbsCache[j] = null
                }
            }
            val layeredContainerHost = isEffectivelyLayered(host.nativeWidget)
            for (i in 0 until cSize) {
                val c = children[i]
                val cw = c.nativeWidget
                val snap = capturedSnapshots[c]
                lastChildRefs[i] = c
                lastChildSubtreeVers[i] = cw.subtreeMutationVersion
                lastChildSubtreeAttrVers[i] = cw.subtreeAttrMutationVersion
                lastChildSelfAttrVers[i] = cw.selfAttrMutationVersion
                lastChildFullLayoutEpochs[i] = (c as? DesktopBaseContainerNativeImpl<*>)?.currentFullLayoutEpoch() ?: 0L
                val vis = c.isVisible() && cw.visible
                lastChildWasVisible[i] = vis
                val explicitAbsInsets = if (snap != null && vis) {
                    layeredContainerHost ||
                        ((snap.left != null || snap.right != null || snap.layerLeftPercent != null) &&
                            (snap.top != null || snap.bottom != null || snap.layerTopPercent != null))
                } else {
                    val compS = c.getComponentStyle()
                    val compC = c.resolveEffectiveStyle()
                    var hasX = compS?.left != null || compS?.right != null || compC?.left != null || compC?.right != null
                    var hasY = compS?.top != null || compS?.bottom != null || compC?.top != null || compC?.bottom != null
                    if (cw.hasAnyLayoutStringAttr) {
                        if (!hasX) {
                            hasX = cw.attributes.containsKey("styleLeft") || cw.attributes.containsKey("styleRight") ||
                                cw.attributes.containsKey("left") || cw.attributes.containsKey("layerLeftPercent")
                        }
                        if (!hasY) {
                            hasY = cw.attributes.containsKey("styleTop") || cw.attributes.containsKey("styleBottom") ||
                                cw.attributes.containsKey("top") || cw.attributes.containsKey("layerTopPercent")
                        }
                    }
                    layeredContainerHost || (hasX && hasY)
                }
                val isNotDisplayNone = if (snap != null && vis) {
                    snap.display != CssDisplay.NONE && snap.position == CssPosition.ABSOLUTE
                } else {
                    c.getComponentStyle()?.display != CssDisplay.NONE &&
                        c.resolveEffectiveStyle()?.display != CssDisplay.NONE &&
                        (!cw.hasAnyLayoutStringAttr || cw.attributes["display"] != "none") &&
                        resolveRawCssPosition(cw) == CssPosition.ABSOLUTE
                }
                lastChildWasAbsolute[i] = isNotDisplayNone && explicitAbsInsets
                lastChildZIndices[i] = cw.effectiveZIndex()
                if (vis && lastChildWasAbsolute[i] && snap != null) {
                    val posRes = positionedResultsByIdx?.get(i)
                    if (posRes != null) {
                        lastChildAbsCache[i] = buildAbsChildCache(
                            child = c,
                            childSnap = posRes.childSnap ?: snap,
                            childBox = posRes.box,
                            cbW = posRes.cbW,
                            cbH = posRes.cbH,
                            cbBox = posRes.cbBox
                        )
                    } else {
                        val cBox = childBoxes.getOrNull(i)
                        if (cBox != null && snap.position == CssPosition.ABSOLUTE) {
                            val cbBox = if (snap.layerRole != null) result.paddingBox else Rect(0, 0, safeW, safeH)
                            lastChildAbsCache[i] = buildAbsChildCache(
                                child = c,
                                childSnap = snap,
                                childBox = cBox,
                                cbW = safeW,
                                cbH = safeH,
                                cbBox = cbBox
                            )
                        } else {
                            lastChildAbsCache[i] = null
                        }
                    }
                } else {
                    lastChildAbsCache[i] = null
                }
            }
        } else {
            lastLayoutW = -1
            lastSortedZAttrVer = -1L
            clearLastChildTracking()
        }
    }

    private fun computePositionedChildBox(
        containingBlock: DesktopBaseNativeImpl<*>,
        child: DesktopBaseNativeImpl<*>,
        viewportWidthPx: Int,
        viewportHeightPx: Int
    ): ComputedLayoutBox? =
        computePositionedChildResult(containingBlock, child, viewportWidthPx, viewportHeightPx)?.box

    private fun computePositionedChildResult(
        containingBlock: DesktopBaseNativeImpl<*>,
        child: DesktopBaseNativeImpl<*>,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
        knownWinVpW: Int = -1,
        knownWinVpH: Int = -1
    ): PositionedChildLayoutResult? {
        val safeW = viewportWidthPx.coerceAtLeast(1)
        val safeH = viewportHeightPx.coerceAtLeast(1)
        val captured = HashMap<DesktopBaseNativeImpl<*>, LayoutStyleSnapshot>()
        val engine = createEngine(
            containingBlock,
            measureMode = false,
            childSubset = listOf(child),
            capturedSnapshots = captured,
            knownWinVpW = knownWinVpW,
            knownWinVpH = knownWinVpH
        )
        val rootResult = engine.computeLayout(containingBlock, Rect(0, 0, safeW, safeH))
        val childBox = rootResult.children.firstOrNull() ?: return null
        val childSnap = captured[child]
        val cbBox = if (childSnap?.layerRole != null && childSnap.position != CssPosition.FIXED) {
            rootResult.paddingBox
        } else {
            Rect(0, 0, safeW, safeH)
        }
        return PositionedChildLayoutResult(
            box = childBox,
            childSnap = childSnap,
            cbW = safeW,
            cbH = safeH,
            cbBox = cbBox
        )
    }

    private fun resolveAbsLengthFloatPx(
        length: CssLength?,
        parentSizePx: Int,
        viewportW: Int,
        viewportH: Int
    ): Float? {
        if (length == null || length.isAuto || length.isNone) return null
        return length.resolvePx(
            referencePx = parentSizePx.toFloat(),
            viewportWidthPx = viewportW.toFloat(),
            viewportHeightPx = viewportH.toFloat()
        )
    }

    private fun clampAbsDimension(
        value: Int,
        minLen: CssLength?,
        maxLen: CssLength?,
        parentSizePx: Int,
        viewportW: Int,
        viewportH: Int
    ): Int {
        var result = value.coerceAtLeast(0)
        val maxPx = resolveAbsLengthFloatPx(maxLen, parentSizePx, viewportW, viewportH)?.roundToInt()
        if (maxPx != null) {
            result = min(result, maxPx.coerceAtLeast(0))
        }
        val minPx = resolveAbsLengthFloatPx(minLen, parentSizePx, viewportW, viewportH)?.roundToInt()
        if (minPx != null) {
            result = max(result, minPx.coerceAtLeast(0))
        }
        return result
    }

    private fun buildAbsChildCache(
        child: DesktopBaseNativeImpl<*>,
        childSnap: LayoutStyleSnapshot,
        childBox: ComputedLayoutBox,
        cbW: Int,
        cbH: Int,
        cbBox: Rect
    ): AbsChildLayoutCache? {
        if (childSnap.position != CssPosition.ABSOLUTE || childSnap.display == CssDisplay.NONE || childSnap.layerRole == "fill") {
            return null
        }
        val compStyle = child.getComponentStyle()
        val computed = child.resolveEffectiveStyle()
        if (hasViewportRelativeSpacing(compStyle, computed)) return null
        val marTop = resolveAbsLengthFloatPx(childSnap.marginTop, cbBox.height, cbW, cbH)?.roundToInt() ?: 0
        val marRight = resolveAbsLengthFloatPx(childSnap.marginRight, cbBox.width, cbW, cbH)?.roundToInt() ?: 0
        val marBottom = resolveAbsLengthFloatPx(childSnap.marginBottom, cbBox.height, cbW, cbH)?.roundToInt() ?: 0
        val marLeft = resolveAbsLengthFloatPx(childSnap.marginLeft, cbBox.width, cbW, cbH)?.roundToInt() ?: 0
        val cw = child.nativeWidget
        val intrinsicW = if (childSnap.width == null && !(childSnap.left != null && childSnap.right != null)) {
            childBox.borderBox.width
        } else {
            -1
        }
        val intrinsicH = if (childSnap.height == null && childSnap.aspectRatio == null && !(childSnap.top != null && childSnap.bottom != null)) {
            childBox.borderBox.height
        } else {
            -1
        }
        val stateBits = (if (child.isHoveredState()) 1 else 0) or
            (if (child.isFocusedState()) 2 else 0) or
            (if (child.isActivePressedState()) 4 else 0) or
            (if (child.isEnabled()) 8 else 0)
        return AbsChildLayoutCache(
            snap = childSnap,
            structAttrVer = cw.selfStructuralLayoutAttrVersion,
            structCompVer = child.structuralLayoutComputedStyleVersion,
            structCompStyleVer = child.structuralCompStyleVersion,
            attrVer = cw.selfAttrMutationVersion,
            stateBits = stateBits,
            childSubtreeVer = cw.childSubtreeMutationVersion,
            childSubAttrVer = cw.childSubtreeAttrMutationVersion,
            cbW = cbW,
            cbH = cbH,
            cbBoxX = cbBox.x,
            cbBoxY = cbBox.y,
            cbBoxW = cbBox.width,
            cbBoxH = cbBox.height,
            intrinsicW = intrinsicW,
            intrinsicH = intrinsicH,
            marTop = marTop,
            marRight = marRight,
            marBottom = marBottom,
            marLeft = marLeft,
            srcBoxW = pickFastBoxLen(CssProperty.WIDTH, compStyle?.width, computed?.width, compStyle, computed),
            srcBoxH = pickFastBoxLen(CssProperty.HEIGHT, compStyle?.height, computed?.height, compStyle, computed),
            srcBoxT = pickFastBoxLen(CssProperty.TOP, compStyle?.top, computed?.top, compStyle, computed),
            srcBoxR = pickFastBoxLen(CssProperty.RIGHT, compStyle?.right, computed?.right, compStyle, computed),
            srcBoxB = pickFastBoxLen(CssProperty.BOTTOM, compStyle?.bottom, computed?.bottom, compStyle, computed),
            srcBoxL = pickFastBoxLen(CssProperty.LEFT, compStyle?.left, computed?.left, compStyle, computed)
        )
    }

    private fun tryFastComputePositionedChildRect(
        index: Int,
        child: DesktopBaseNativeImpl<*>,
        cbW: Int,
        cbH: Int,
        offsetX: Int,
        offsetY: Int
    ): Rect? {
        val cache = if (index in lastChildAbsCache.indices) lastChildAbsCache[index] else null
        cache ?: return null
        if (cache.cbW != cbW || cache.cbH != cbH) return null
        val cw = child.nativeWidget
        if (cw.selfStructuralLayoutAttrVersion != cache.structAttrVer ||
            child.structuralLayoutComputedStyleVersion != cache.structCompVer ||
            child.structuralCompStyleVersion != cache.structCompStyleVer ||
            cw.childSubtreeMutationVersion != cache.childSubtreeVer ||
            cw.childSubtreeAttrMutationVersion != cache.childSubAttrVer
        ) {
            return null
        }
        val compStyle = child.getComponentStyle()
        val stateBits = (if (child.isHoveredState()) 1 else 0) or
            (if (child.isFocusedState()) 2 else 0) or
            (if (child.isActivePressedState()) 4 else 0) or
            (if (child.isEnabled()) 8 else 0)
        if (stateBits != cache.stateBits) return null

        val computed = child.resolveEffectiveStyle()
        val newW = pickFastBoxLen(CssProperty.WIDTH, compStyle?.width, computed?.width, compStyle, computed)
        val newH = pickFastBoxLen(CssProperty.HEIGHT, compStyle?.height, computed?.height, compStyle, computed)
        val newT = pickFastBoxLen(CssProperty.TOP, compStyle?.top, computed?.top, compStyle, computed)
        val newR = pickFastBoxLen(CssProperty.RIGHT, compStyle?.right, computed?.right, compStyle, computed)
        val newB = pickFastBoxLen(CssProperty.BOTTOM, compStyle?.bottom, computed?.bottom, compStyle, computed)
        val newL = pickFastBoxLen(CssProperty.LEFT, compStyle?.left, computed?.left, compStyle, computed)
        if ((newW == null && cache.srcBoxW != null) ||
            (newH == null && cache.srcBoxH != null) ||
            (newT == null && cache.srcBoxT != null) ||
            (newR == null && cache.srcBoxR != null) ||
            (newB == null && cache.srcBoxB != null) ||
            (newL == null && cache.srcBoxL != null)
        ) {
            return null
        }
        if (compStyle == null && computed == null && cw.selfAttrMutationVersion != cache.attrVer) {
            return null
        }

        val snap = cache.snap
        val effW = newW ?: snap.width
        val effH = newH ?: snap.height
        val effT = newT ?: snap.top
        val effR = newR ?: snap.right
        val effB = newB ?: snap.bottom
        val effL = newL ?: snap.left

        val isFillLayer = snap.layerRole == "fill" ||
            (effW?.unit == CssUnit.PERCENT && effW.value == 100f &&
                effH?.unit == CssUnit.PERCENT && effH.value == 100f &&
                (effT == null || effT.value == 0f) &&
                (effL == null || effL.value == 0f) &&
                effR == null && effB == null)
        if (isFillLayer) return null

        val leftPx = resolveAbsLengthFloatPx(effL, cache.cbBoxW, cbW, cbH)
        val rightPx = resolveAbsLengthFloatPx(effR, cache.cbBoxW, cbW, cbH)
        val topPx = resolveAbsLengthFloatPx(effT, cache.cbBoxH, cbW, cbH)
        val bottomPx = resolveAbsLengthFloatPx(effB, cache.cbBoxH, cbW, cbH)
        val explicitW = resolveAbsLengthFloatPx(effW, cache.cbBoxW, cbW, cbH)?.roundToInt()
        val explicitH = resolveAbsLengthFloatPx(effH, cache.cbBoxH, cbW, cbH)?.roundToInt()

        val rawW = when {
            explicitW != null -> explicitW
            leftPx != null && rightPx != null -> (cache.cbBoxW - leftPx - rightPx - cache.marLeft - cache.marRight).roundToInt().coerceAtLeast(0)
            cache.intrinsicW >= 0 -> cache.intrinsicW
            else -> return null
        }
        val childW = clampAbsDimension(rawW, snap.minWidth, snap.maxWidth, cache.cbBoxW, cbW, cbH)

        val aspectRatio = snap.aspectRatio
        val rawH = when {
            explicitH != null -> explicitH
            aspectRatio != null && aspectRatio > 0f -> (childW / aspectRatio).roundToInt()
            topPx != null && bottomPx != null -> (cache.cbBoxH - topPx - bottomPx - cache.marTop - cache.marBottom).roundToInt().coerceAtLeast(0)
            cache.intrinsicH >= 0 -> cache.intrinsicH
            else -> return null
        }
        val childH = clampAbsDimension(rawH, snap.minHeight, snap.maxHeight, cache.cbBoxH, cbW, cbH)

        var extraTranslateXPercent = snap.translateXPercent
        var extraTranslateYPercent = snap.translateYPercent
        val baseX: Float = when {
            leftPx != null -> cache.cbBoxX + leftPx + cache.marLeft
            rightPx != null -> cache.cbBoxX + cache.cbBoxW - childW - rightPx - cache.marRight
            else -> {
                val rawLp = cw.attributes["layerLeftPercent"]
                val layerLeftPct = (rawLp as? Number)?.toFloat() ?: (rawLp as? String)?.toFloatOrNull()
                when {
                    layerLeftPct != null -> cache.cbBoxX + (cache.cbBoxW * (layerLeftPct / 100f)) + snap.layerOffsetXPx
                    snap.layerRightPx != null -> cache.cbBoxX + cache.cbBoxW - childW - snap.layerRightPx + snap.layerOffsetXPx.toFloat()
                    snap.layerAlignment != null -> when (snap.layerAlignment) {
                        LayerAlignment.TOP_CENTER,
                        LayerAlignment.CENTER,
                        LayerAlignment.BOTTOM_CENTER -> {
                            if (extraTranslateXPercent == 0f) extraTranslateXPercent = -50f
                            cache.cbBoxX + (cache.cbBoxW * 0.5f) + snap.layerOffsetXPx
                        }
                        LayerAlignment.TOP_END,
                        LayerAlignment.CENTER_END,
                        LayerAlignment.BOTTOM_END -> {
                            cache.cbBoxX + cache.cbBoxW - childW + snap.layerOffsetXPx.toFloat()
                        }
                        else -> cache.cbBoxX + snap.layerOffsetXPx.toFloat()
                    }
                    else -> (cache.cbBoxX + cache.marLeft).toFloat()
                }
            }
        }
        val baseY: Float = when {
            topPx != null -> cache.cbBoxY + topPx + cache.marTop
            bottomPx != null -> cache.cbBoxY + cache.cbBoxH - childH - bottomPx - cache.marBottom
            else -> {
                val rawTp = cw.attributes["layerTopPercent"]
                val layerTopPct = (rawTp as? Number)?.toFloat() ?: (rawTp as? String)?.toFloatOrNull()
                when {
                    layerTopPct != null -> cache.cbBoxY + (cache.cbBoxH * (layerTopPct / 100f)) + snap.layerOffsetYPx
                    snap.layerBottomPx != null -> cache.cbBoxY + cache.cbBoxH - childH - snap.layerBottomPx + snap.layerOffsetYPx.toFloat()
                    snap.layerAlignment != null -> when (snap.layerAlignment) {
                        LayerAlignment.CENTER_START,
                        LayerAlignment.CENTER,
                        LayerAlignment.CENTER_END -> {
                            if (extraTranslateYPercent == 0f) extraTranslateYPercent = -50f
                            cache.cbBoxY + (cache.cbBoxH * 0.5f) + snap.layerOffsetYPx
                        }
                        LayerAlignment.BOTTOM_START,
                        LayerAlignment.BOTTOM_CENTER,
                        LayerAlignment.BOTTOM_END -> {
                            cache.cbBoxY + cache.cbBoxH - childH + snap.layerOffsetYPx.toFloat()
                        }
                        else -> cache.cbBoxY + snap.layerOffsetYPx.toFloat()
                    }
                    else -> (cache.cbBoxY + cache.marTop).toFloat()
                }
            }
        }

        val finalX = (baseX + (extraTranslateXPercent / 100f) * childW + snap.translateXPx).roundToInt()
        val finalY = (baseY + (extraTranslateYPercent / 100f) * childH + snap.translateYPx).roundToInt()
        return Rect(finalX - offsetX, finalY - offsetY, childW, childH)
    }

    private fun resolveContainingBlockForPositionedChild(
        childPosition: CssPosition
    ): Triple<DesktopBaseNativeImpl<*>, Int, Int>? {
        val hostWidget = host.nativeWidget
        if (childPosition == CssPosition.FIXED) {
            if (isWindowViewportHost(hostWidget)) return null
        } else {
            if (isWindowViewportHost(hostWidget) || isEffectivelyLayered(hostWidget)) return null
            if (resolveRawCssPosition(hostWidget) != CssPosition.STATIC) return null
        }

        var offsetX = hostWidget.bounds.x
        var offsetY = hostWidget.bounds.y
        var anc: DesktopNativeWidget? = hostWidget.parentWidget
        while (anc != null) {
            val ancImpl = anc.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
            if (ancImpl != null && (isWindowViewportHost(anc) ||
                    (childPosition != CssPosition.FIXED && isPositionedOrLayeredContainingBlock(anc)))
            ) {
                return Triple(ancImpl, offsetX, offsetY)
            }
            val ancParent = anc.parentWidget
            if (ancParent == null && ancImpl != null) {
                return Triple(ancImpl, offsetX, offsetY)
            }
            offsetX += anc.bounds.x
            offsetY += anc.bounds.y
            anc = ancParent
        }
        return null
    }

    private fun isWindowViewportHost(widget: DesktopNativeWidget): Boolean =
        widget.isWindowRootHostFlag

    private fun resolveRawCssPosition(widget: DesktopNativeWidget): CssPosition = when (widget.effectivePosition()) {
        "relative" -> CssPosition.RELATIVE
        "absolute" -> CssPosition.ABSOLUTE
        "fixed" -> CssPosition.FIXED
        "sticky" -> CssPosition.STICKY
        else -> CssPosition.STATIC
    }

    private fun isPositionedOrLayeredContainingBlock(widget: DesktopNativeWidget): Boolean {
        if (isWindowViewportHost(widget)) return true
        if (isEffectivelyLayered(widget)) return true
        return resolveRawCssPosition(widget) != CssPosition.STATIC
    }

    private fun isEffectivelyLayered(widget: DesktopNativeWidget): Boolean {
        if (widget === host.nativeWidget) {
            if (isLayeredHost) return true
            val ver = widget.selfAttrMutationVersion
            if (cachedHostLayeredVer == ver) return cachedHostLayeredFlag
            val resolved = computeIsEffectivelyLayered(widget)
            cachedHostLayeredFlag = resolved
            cachedHostLayeredVer = ver
            return resolved
        }
        return computeIsEffectivelyLayered(widget)
    }

    private fun computeIsEffectivelyLayered(widget: DesktopNativeWidget): Boolean {
        val impl = widget.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
        val tag = resolveNormalizedTag(impl, widget)
        if (tag == "layeredcontainer" || tag == "layered-container" ||
            tag == "aspectratiocontainer" || tag == "aspect-ratio-container"
        ) {
            return true
        }
        if ((widget.attributes["isLayeredHost"] as? String)?.equals("true", ignoreCase = true) == true ||
            widget.attributes["isLayeredHost"] == true
        ) return true
        return "gui-layered-container" in widget.cachedAllClassTokens
    }

    private fun createEngine(
        root: DesktopBaseNativeImpl<*>,
        measureMode: Boolean,
        childSubset: List<DesktopBaseNativeImpl<*>>? = null,
        capturedSnapshots: MutableMap<DesktopBaseNativeImpl<*>, LayoutStyleSnapshot>? = null,
        capturedMeasured: MutableMap<DesktopBaseNativeImpl<*>, Size>? = null,
        knownWinVpW: Int = -1,
        knownWinVpH: Int = -1
    ): BrowserLayoutEngine<DesktopBaseNativeImpl<*>> {
        val adapter = object : LayoutNodeAdapter<DesktopBaseNativeImpl<*>> {
            override fun childrenOf(node: DesktopBaseNativeImpl<*>): List<DesktopBaseNativeImpl<*>> =
                if (node === root) (childSubset ?: logicalDesktopChildrenOf(root)) else emptyList()

            override fun layoutStyleOf(
                node: DesktopBaseNativeImpl<*>,
                viewportWidthPx: Int,
                viewportHeightPx: Int
            ): LayoutStyleSnapshot = buildSnapshotFor(
                impl = node,
                viewportW = viewportWidthPx,
                viewportH = viewportHeightPx,
                isLayoutRoot = (node === root),
                measureMode = measureMode,
                knownWinVpW = knownWinVpW,
                knownWinVpH = knownWinVpH
            ).also { snap ->
                if (capturedSnapshots != null) {
                    capturedSnapshots[node] = snap
                }
            }

            override fun tagNameOf(node: DesktopBaseNativeImpl<*>): String =
                resolveTagName(node)
        }

        val measurer = IntrinsicSizeMeasurer<DesktopBaseNativeImpl<*>> { node, availableWidthPx, availableHeightPx ->
            val cachedSnap = capturedSnapshots?.get(node)
            val normalizedTag = resolveNormalizedTag(node, node.nativeWidget)
            val subtractsChrome = node is DesktopBaseContainerNativeImpl<*> &&
                node.hasLayoutController() &&
                normalizedTag !in BORDER_BOX_MEASURED_TAGS
            val chromeSnap = if (subtractsChrome) {
                cachedSnap ?: buildSnapshotFor(
                    impl = node,
                    viewportW = availableWidthPx.coerceAtLeast(1),
                    viewportH = availableHeightPx.coerceAtLeast(1),
                    isLayoutRoot = false,
                    measureMode = true,
                    knownWinVpW = knownWinVpW,
                    knownWinVpH = knownWinVpH
                )
            } else {
                null
            }
            val horizChrome = chromeSnap?.let {
                it.padding.left + it.padding.right + it.border.left + it.border.right
            } ?: 0
            val vertChrome = chromeSnap?.let {
                it.padding.top + it.padding.bottom + it.border.top + it.border.bottom
            } ?: 0
            val explicitCssW = if (cachedSnap != null) {
                val widthLen = cachedSnap.width
                if (widthLen == null || widthLen.isAuto || widthLen.isNone || widthLen.unit == CssUnit.PERCENT) {
                    null
                } else if (!widthLen.dependsOnViewport()) {
                    resolveNonPercentPx(widthLen)?.coerceAtLeast(0)
                } else if (knownWinVpW > 0 && knownWinVpH > 0) {
                    resolveNonPercentPx(widthLen, knownWinVpW.toFloat(), knownWinVpH.toFloat())?.coerceAtLeast(0)
                } else {
                    val packedVp = node.resolveViewportSizePacked()
                    resolveNonPercentPx(
                        widthLen,
                        (packedVp ushr 32).toInt().toFloat(),
                        (packedVp and 0xFFFFFFFFL).toInt().toFloat()
                    )?.coerceAtLeast(0)
                }
            } else {
                resolveExplicitCssWidthPx(node)
            }
            val explicitCssH = if (cachedSnap != null) {
                val heightLen = cachedSnap.height
                if (heightLen == null || heightLen.isAuto || heightLen.isNone || heightLen.unit == CssUnit.PERCENT) {
                    null
                } else if (!heightLen.dependsOnViewport()) {
                    resolveNonPercentPx(heightLen)?.coerceAtLeast(0)
                } else if (knownWinVpW > 0 && knownWinVpH > 0) {
                    resolveNonPercentPx(heightLen, knownWinVpW.toFloat(), knownWinVpH.toFloat())?.coerceAtLeast(0)
                } else {
                    val packedVp = node.resolveViewportSizePacked()
                    resolveNonPercentPx(
                        heightLen,
                        (packedVp ushr 32).toInt().toFloat(),
                        (packedVp and 0xFFFFFFFFL).toInt().toFloat()
                    )?.coerceAtLeast(0)
                }
            } else {
                resolveExplicitCssHeightPx(node)
            }
            val expW = explicitCssW ?: node.nativeWidget.preferredSize?.width?.takeIf { it > 0 }
            val expH = explicitCssH ?: node.nativeWidget.preferredSize?.height?.takeIf { it > 0 }
            if (expW != null && expH != null) {
                val sz = Size(expW.coerceAtLeast(0), expH.coerceAtLeast(0))
                if (node !== root && capturedMeasured != null) {
                    capturedMeasured[node] = sz
                }
                return@IntrinsicSizeMeasurer if (horizChrome > 0 || vertChrome > 0) {
                    Size((sz.width - horizChrome).coerceAtLeast(0), (sz.height - vertChrome).coerceAtLeast(0))
                } else {
                    sz
                }
            }
            val measured = node.measureIntrinsicSize(
                maxWidth = (expW ?: (availableWidthPx + horizChrome)).coerceAtLeast(0).toFloat(),
                maxHeight = if (expH != null) {
                    expH.coerceAtLeast(0).toFloat()
                } else if (availableHeightPx > 0) {
                    (availableHeightPx + vertChrome).toFloat()
                } else {
                    null
                }
            )
            val borderSize = Size(
                width = expW ?: measured.width.coerceAtLeast(0),
                height = expH ?: measured.height.coerceAtLeast(0)
            )
            if (node !== root && capturedMeasured != null) {
                capturedMeasured[node] = borderSize
            }
            if (horizChrome > 0 || vertChrome > 0) {
                Size(
                    (borderSize.width - horizChrome).coerceAtLeast(0),
                    (borderSize.height - vertChrome).coerceAtLeast(0)
                )
            } else {
                borderSize
            }
        }

        return BrowserLayoutEngine(adapter, measurer)
    }

    private fun logicalDesktopChildrenOf(node: DesktopBaseNativeImpl<*>): List<DesktopBaseNativeImpl<*>> {
        val raw: List<NativeImpl<*>> = when {
            node === host -> logicalChildrenList
            node is DesktopBaseContainerNativeImpl<*> -> node.getLogicalChildren()
            else -> emptyList()
        }
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<DesktopBaseNativeImpl<*>>(raw.size)
        for (item in raw) {
            if (item is DesktopBaseNativeImpl<*>) {
                out.add(item)
            }
        }
        return out
    }

    private fun responsiveBreakpointTier(viewportW: Int): Int = when {
        viewportW < 576 -> 0
        viewportW < 768 -> 1
        viewportW < 992 -> 2
        viewportW < 1200 -> 3
        viewportW < 1400 -> 4
        else -> 5
    }

    private fun isViewportRelativeLen(len: CssLength?): Boolean =
        len != null && (len.dependsOnViewport() || len.unit == CssUnit.PERCENT)

    private fun isViewportRelativeEdges(edges: CssEdgeLengths?): Boolean =
        edges != null && (
            isViewportRelativeLen(edges.top) ||
                isViewportRelativeLen(edges.right) ||
                isViewportRelativeLen(edges.bottom) ||
                isViewportRelativeLen(edges.left)
            )

    private fun hasAnyViewportDependency(impl: DesktopBaseNativeImpl<*>): Boolean =
        impl.hasViewportDependencyCached()

    private fun hasViewportRelativeSpacing(compStyle: ComponentStyle?, computed: ComputedStyle?): Boolean {
        if (compStyle != null && (
                isViewportRelativeEdges(compStyle.margin) ||
                    isViewportRelativeLen(compStyle.marginTop) ||
                    isViewportRelativeLen(compStyle.marginRight) ||
                    isViewportRelativeLen(compStyle.marginBottom) ||
                    isViewportRelativeLen(compStyle.marginLeft) ||
                    isViewportRelativeEdges(compStyle.padding) ||
                    isViewportRelativeLen(compStyle.paddingTop) ||
                    isViewportRelativeLen(compStyle.paddingRight) ||
                    isViewportRelativeLen(compStyle.paddingBottom) ||
                    isViewportRelativeLen(compStyle.paddingLeft) ||
                    isViewportRelativeLen(compStyle.gap) ||
                    isViewportRelativeLen(compStyle.rowGap) ||
                    isViewportRelativeLen(compStyle.columnGap)
                )
        ) {
            return true
        }
        if (computed != null && (
                isViewportRelativeEdges(computed.margin) ||
                    isViewportRelativeLen(computed.marginTop) ||
                    isViewportRelativeLen(computed.marginRight) ||
                    isViewportRelativeLen(computed.marginBottom) ||
                    isViewportRelativeLen(computed.marginLeft) ||
                    isViewportRelativeEdges(computed.padding) ||
                    isViewportRelativeLen(computed.paddingTop) ||
                    isViewportRelativeLen(computed.paddingRight) ||
                    isViewportRelativeLen(computed.paddingBottom) ||
                    isViewportRelativeLen(computed.paddingLeft) ||
                    isViewportRelativeLen(computed.gap) ||
                    isViewportRelativeLen(computed.rowGap) ||
                    isViewportRelativeLen(computed.columnGap)
                )
        ) {
            return true
        }
        return false
    }

    private fun buildSnapshotFor(
        impl: DesktopBaseNativeImpl<*>,
        viewportW: Int,
        viewportH: Int,
        isLayoutRoot: Boolean,
        measureMode: Boolean = false,
        knownWinVpW: Int = -1,
        knownWinVpH: Int = -1
    ): LayoutStyleSnapshot {
        val widget = impl.nativeWidget
        if ((!isLayoutRoot && (!impl.isVisible() || !widget.visible || widget.isMountedInTitleBar)) ||
            (isLayoutRoot && !isWindowViewportHost(widget) && (!impl.isVisible() || !widget.visible))
        ) {
            return LayoutStyleSnapshot(display = CssDisplay.NONE)
        }
        val nodeAttrVer = widget.selfAttrMutationVersion
        val compStyle = impl.getComponentStyle()
        val computed = impl.resolveEffectiveStyle()
        val nodeDependsOnViewport = hasAnyViewportDependency(impl)
        val viewportIndependent = !nodeDependsOnViewport
        val winVpWF: Float
        val winVpHF: Float
        val winVpWInt: Int
        val winVpHInt: Int
        if (nodeDependsOnViewport) {
            if (knownWinVpW > 0 && knownWinVpH > 0) {
                winVpWInt = knownWinVpW
                winVpHInt = knownWinVpH
                winVpWF = knownWinVpW.toFloat()
                winVpHF = knownWinVpH.toFloat()
            } else {
                val packedVp = impl.resolveViewportSizePacked()
                winVpWInt = (packedVp ushr 32).toInt().coerceAtLeast(1)
                winVpHInt = (packedVp and 0xFFFFFFFFL).toInt().coerceAtLeast(1)
                winVpWF = winVpWInt.toFloat()
                winVpHF = winVpHInt.toFloat()
            }
        } else {
            winVpWInt = -1
            winVpHInt = -1
            winVpWF = 1280f
            winVpHF = 800f
        }
        val hasHeightConstraint = measureMode && !isLayoutRoot && viewportH <= 1 && (
            compStyle?.height?.unit == CssUnit.PERCENT ||
                compStyle?.minHeight?.unit == CssUnit.PERCENT ||
                compStyle?.maxHeight?.unit == CssUnit.PERCENT ||
                computed?.height?.unit == CssUnit.PERCENT ||
                computed?.minHeight?.unit == CssUnit.PERCENT ||
                computed?.maxHeight?.unit == CssUnit.PERCENT ||
                widget.hasHeightUtilityClass ||
                (widget.attributes["style"] as? String)?.contains('%') == true ||
                (widget.attributes["styleHeight"] as? String)?.contains('%') == true ||
                (widget.attributes["styleMinHeight"] as? String)?.contains('%') == true ||
                (widget.attributes["styleMaxHeight"] as? String)?.contains('%') == true ||
                (widget.attributes["height"] as? String)?.contains('%') == true
            )
        val cacheKeyW: Int
        val cacheKeyH: Int
        if (viewportIndependent) {
            cacheKeyW = if (widget.hasResponsiveLayoutClass) {
                responsiveBreakpointTier(viewportW)
            } else {
                -1
            }
            cacheKeyH = if (hasHeightConstraint) 0 else 1
        } else {
            cacheKeyW = viewportW
            cacheKeyH = viewportH
        }
        val flagIndefiniteCol = measureMode && !isLayoutRoot && measureIndefiniteColumnHeight
        val flagLayeredHost = !isLayoutRoot && isEffectivelyLayered(host.nativeWidget)
        val isStyledHost = !isLayoutRoot && isStyledContainerHost()
        val singleContainerFill = !isLayoutRoot &&
            !measureMode &&
            impl is DesktopBaseContainerNativeImpl<*> &&
            isStyledHost &&
            logicalChildrenList.size == 1 &&
            logicalChildrenList[0] is DesktopBaseNativeImpl<*> &&
            !hasExplicitHostAlignment(host)
        val cacheMeasureMode = measureMode && (
            isLayoutRoot ||
                flagIndefiniteCol ||
                hasHeightConstraint ||
                (!viewportIndependent && viewportH <= 1) ||
                isLikelyFragmentWidget(impl, widget) ||
                isLikelyAppWidget(impl, widget)
            )
        val layoutCompVer = impl.layoutComputedStyleVersion
        val structLayoutCompVer = impl.structuralLayoutComputedStyleVersion
        val structCompStyleVer = impl.structuralCompStyleVersion
        val structAttrVer = widget.selfStructuralLayoutAttrVersion
        val stateBits = (if (impl.isHoveredState()) 1 else 0) or
            (if (impl.isFocusedState()) 2 else 0) or
            (if (impl.isActivePressedState()) 4 else 0) or
            (if (impl.isEnabled()) 8 else 0)
        val slots = snapshotCache[impl]
        if (slots != null) {
            for (entry in slots) {
                if (entry != null &&
                    entry.viewportW == cacheKeyW &&
                    entry.viewportH == cacheKeyH &&
                    (!nodeDependsOnViewport || (entry.winVpW == winVpWInt && entry.winVpH == winVpHInt)) &&
                    entry.dependsOnViewport == nodeDependsOnViewport &&
                    entry.isLayoutRoot == isLayoutRoot &&
                    entry.indefiniteCol == flagIndefiniteCol &&
                    entry.layeredHost == flagLayeredHost &&
                    entry.singleContainerFill == singleContainerFill &&
                    entry.measureMode == cacheMeasureMode &&
                    entry.structuralLayoutComputedVer == structLayoutCompVer &&
                    entry.structuralCompStyleVer == structCompStyleVer &&
                    entry.stateBits == stateBits
                ) {
                    if (entry.layoutComputedVer == layoutCompVer && entry.attrVer == nodeAttrVer) {
                        if (isLayoutRoot && !measureMode && viewportIndependent) {
                            val wLen = CssLength.px(viewportW.toFloat())
                            val hLen = CssLength.px(viewportH.toFloat())
                            if (entry.snapshot.width == wLen && entry.snapshot.height == hLen) {
                                return entry.snapshot
                            }
                            return entry.snapshot.copy(width = wLen, height = hLen)
                        }
                        return entry.snapshot
                    }
                    if (isLayoutRoot &&
                        !measureMode &&
                        viewportIndependent &&
                        entry.structuralAttrVer == structAttrVer
                    ) {
                        entry.attrVer = nodeAttrVer
                        entry.layoutComputedVer = layoutCompVer
                        val wLen = CssLength.px(viewportW.toFloat())
                        val hLen = CssLength.px(viewportH.toFloat())
                        if (entry.snapshot.width == wLen && entry.snapshot.height == hLen) {
                            return entry.snapshot
                        }
                        return entry.snapshot.copy(width = wLen, height = hLen)
                    }
                    if (!isLayoutRoot &&
                        viewportIndependent &&
                        entry.structuralAttrVer == structAttrVer &&
                        (!measureMode || viewportH > 1)
                    ) {
                        val newW = pickFastBoxLen(CssProperty.WIDTH, compStyle?.width, computed?.width, compStyle, computed)
                        val newH = pickFastBoxLen(CssProperty.HEIGHT, compStyle?.height, computed?.height, compStyle, computed)
                        val newT = pickFastBoxLen(CssProperty.TOP, compStyle?.top, computed?.top, compStyle, computed)
                        val newR = pickFastBoxLen(CssProperty.RIGHT, compStyle?.right, computed?.right, compStyle, computed)
                        val newB = pickFastBoxLen(CssProperty.BOTTOM, compStyle?.bottom, computed?.bottom, compStyle, computed)
                        val newL = pickFastBoxLen(CssProperty.LEFT, compStyle?.left, computed?.left, compStyle, computed)
                        val noLengthCleared = (newW != null || entry.srcBoxW == null) &&
                            (newH != null || entry.srcBoxH == null) &&
                            (newT != null || entry.srcBoxT == null) &&
                            (newR != null || entry.srcBoxR == null) &&
                            (newB != null || entry.srcBoxB == null) &&
                            (newL != null || entry.srcBoxL == null)
                        if (noLengthCleared) {
                            val rawLp = widget.attributes["layerLeftPercent"]
                            val nextLayerLeft = (rawLp as? Number)?.toFloat() ?: (rawLp as? String)?.toFloatOrNull()
                            val rawTp = widget.attributes["layerTopPercent"]
                            val nextLayerTop = (rawTp as? Number)?.toFloat() ?: (rawTp as? String)?.toFloatOrNull()
                            val updated = entry.snapshot.copy(
                                width = newW ?: entry.snapshot.width,
                                height = newH ?: entry.snapshot.height,
                                top = newT ?: entry.snapshot.top,
                                right = newR ?: entry.snapshot.right,
                                bottom = newB ?: entry.snapshot.bottom,
                                left = newL ?: entry.snapshot.left,
                                layerLeftPercent = nextLayerLeft,
                                layerTopPercent = nextLayerTop
                            )
                            entry.srcBoxW = newW
                            entry.srcBoxH = newH
                            entry.srcBoxT = newT
                            entry.srcBoxR = newR
                            entry.srcBoxB = newB
                            entry.srcBoxL = newL
                            entry.attrVer = nodeAttrVer
                            entry.layoutComputedVer = layoutCompVer
                            entry.snapshot = updated
                            return updated
                        }
                    }
                }
            }
            if (isLayoutRoot && !measureMode && viewportIndependent) {
                for (entry in slots) {
                    if (entry != null &&
                        entry.isLayoutRoot &&
                        entry.measureMode &&
                        entry.viewportW == cacheKeyW &&
                        entry.structuralLayoutComputedVer == structLayoutCompVer &&
                        entry.structuralCompStyleVer == structCompStyleVer &&
                        entry.structuralAttrVer == structAttrVer &&
                        entry.stateBits == stateBits
                    ) {
                        val derived = entry.snapshot.copy(
                            width = CssLength.px(viewportW.toFloat()),
                            height = CssLength.px(viewportH.toFloat()),
                            minWidth = null,
                            minHeight = null,
                            maxWidth = null,
                            maxHeight = null
                        )
                        if (widget.selfAttrMutationVersion == nodeAttrVer) {
                            var targetIdx = slots.indexOfFirst { it == null }
                            if (targetIdx < 0) {
                                targetIdx = snapshotSlotCursor % slots.size
                                snapshotSlotCursor++
                            }
                            slots[targetIdx] = SnapshotCacheEntry(
                                viewportW = cacheKeyW,
                                viewportH = cacheKeyH,
                                winVpW = winVpWInt,
                                winVpH = winVpHInt,
                                dependsOnViewport = nodeDependsOnViewport,
                                isLayoutRoot = true,
                                indefiniteCol = false,
                                layeredHost = false,
                                singleContainerFill = false,
                                measureMode = false,
                                attrVer = nodeAttrVer,
                                structuralAttrVer = structAttrVer,
                                structuralCompStyleVer = structCompStyleVer,
                                layoutComputedVer = layoutCompVer,
                                structuralLayoutComputedVer = structLayoutCompVer,
                                stateBits = stateBits,
                                srcBoxW = pickFastBoxLen(CssProperty.WIDTH, compStyle?.width, computed?.width, compStyle, computed),
                                srcBoxH = pickFastBoxLen(CssProperty.HEIGHT, compStyle?.height, computed?.height, compStyle, computed),
                                srcBoxT = pickFastBoxLen(CssProperty.TOP, compStyle?.top, computed?.top, compStyle, computed),
                                srcBoxR = pickFastBoxLen(CssProperty.RIGHT, compStyle?.right, computed?.right, compStyle, computed),
                                srcBoxB = pickFastBoxLen(CssProperty.BOTTOM, compStyle?.bottom, computed?.bottom, compStyle, computed),
                                srcBoxL = pickFastBoxLen(CssProperty.LEFT, compStyle?.left, computed?.left, compStyle, computed),
                                snapshot = derived
                            )
                        }
                        return derived
                    }
                }
            }
        }

        val attrs: Map<String, String> = if (widget.hasAnyLayoutStringAttr) {
            widget.snapshotStringAttributesMap()
        } else {
            emptyMap()
        }
        val normalizedTag = resolveNormalizedTag(impl, widget, attrs)
        val classes = LinkedHashSet<String>()
        addSpaceSeparatedTokens(impl.componentClassPrefix, classes)
        classes.addAll(impl.getClassTokensSet())
        classes.addAll(widget.cachedAllClassTokens)
        var stylePropsMut: LinkedHashMap<String, String>? = null
        fun ensureStyleProps(): LinkedHashMap<String, String> =
            stylePropsMut ?: linkedMapOf<String, String>().also { stylePropsMut = it }
        fun hasStyleProp(k: String): Boolean = stylePropsMut?.containsKey(k) == true
        fun putStyleIfMissing(k: String, v: String) {
            ensureStyleProps().putIfMissing(k, v)
        }
        val snapCompStyle = impl.getComponentStyle()

        // Sync attributes written via NativeImpl.setAttribute or Bootstrap/layout sync
        if (attrs.isNotEmpty()) {
            attrs["display"]?.let { putStyleIfMissing("display", it) }
            attrs["flexDirection"]?.let { putStyleIfMissing("flex-direction", it) }
            attrs["flexWrap"]?.let { putStyleIfMissing("flex-wrap", it) }
            attrs["justifyContent"]?.let { putStyleIfMissing("justify-content", it) }
            attrs["alignItems"]?.let { putStyleIfMissing("align-items", it) }
            attrs["position"]?.let { putStyleIfMissing("position", it) }
            attrs["zIndex"]?.takeIf { safeToIntOrNull(it) != null }?.let { putStyleIfMissing("z-index", it) }
            attrs["aspectRatio"]?.takeIf { it.isNotBlank() }?.let { putStyleIfMissing("aspect-ratio", it) }
            fun putLengthAttrIfMissing(attrKey: String, cssProp: String) {
                attrs[attrKey]?.takeIf { it.isNotBlank() }?.let { putStyleIfMissing(cssProp, it) }
            }
            putLengthAttrIfMissing("styleWidth", "width")
            putLengthAttrIfMissing("styleHeight", "height")
            putLengthAttrIfMissing("styleMinWidth", "min-width")
            putLengthAttrIfMissing("styleMinHeight", "min-height")
            putLengthAttrIfMissing("styleMaxWidth", "max-width")
            putLengthAttrIfMissing("styleMaxHeight", "max-height")
            putLengthAttrIfMissing("styleTop", "top")
            putLengthAttrIfMissing("styleRight", "right")
            putLengthAttrIfMissing("styleBottom", "bottom")
            putLengthAttrIfMissing("styleLeft", "left")
            attrs["flexGrow"]?.takeIf { safeToFloatOrNull(it) != null }?.let { putStyleIfMissing("flex-grow", it) }
            attrs["flexShrink"]?.takeIf { safeToFloatOrNull(it) != null }?.let { putStyleIfMissing("flex-shrink", it) }
            putLengthAttrIfMissing("flexBasis", "flex-basis")
            safeToFloatOrNull(attrs["gapPx"])?.roundToInt()?.let { putStyleIfMissing("gap", pxStr(it)) }
            safeToFloatOrNull(attrs["rowGapPx"])?.roundToInt()?.let { putStyleIfMissing("row-gap", pxStr(it)) }
            safeToFloatOrNull(attrs["columnGapPx"])?.roundToInt()?.let { putStyleIfMissing("column-gap", pxStr(it)) }
        }

        val hasDisplaySpec = (snapCompStyle?.display ?: computed?.display) != null ||
            impl.getStyleSnapshot().display != null
        val hasFlexDirSpec = (snapCompStyle?.flexDirection ?: computed?.flexDirection) != null ||
            impl.getStyleSnapshot().flexDirection != null
        val hasGapSpec = (snapCompStyle?.gap ?: computed?.gap) != null
        val hasRowGapSpec = (snapCompStyle?.rowGap ?: computed?.rowGap) != null
        val hasColGapSpec = (snapCompStyle?.columnGap ?: computed?.columnGap) != null

        if (isLayoutRoot) {
            if (defaultDisplay != null && !hasDisplaySpec && !hasStyleProp("display") && classes.none { it.startsWith("d-") }) {
                ensureStyleProps()["display"] = defaultDisplay.name.lowercase().replace('_', '-')
            }
            if (defaultFlexDirection != null && !hasFlexDirSpec && !hasStyleProp("flex-direction") &&
                classes.none { it.startsWith("flex-row") || it.startsWith("flex-column") }
            ) {
                ensureStyleProps()["flex-direction"] = defaultFlexDirection.name.lowercase().replace('_', '-')
            }
            if (defaultGapPx > 0 && !hasGapSpec && !hasRowGapSpec && !hasColGapSpec &&
                !hasStyleProp("gap") && !hasStyleProp("row-gap") && !hasStyleProp("column-gap")
            ) {
                ensureStyleProps()["gap"] = pxStr(defaultGapPx)
            }
        }

        val dataGenericUiTag = if (attrs.isNotEmpty()) {
            attrs["data-genericui-tag"]?.trim()?.lowercase()?.removePrefix("genericui:")
        } else {
            null
        }
        if (normalizedTag == "card" || "card" in classes) {
            if (!hasStyleProp("display") && classes.none { it.startsWith("d-") }) {
                ensureStyleProps()["display"] = "flex"
                putStyleIfMissing("flex-direction", "column")
            }
        } else if (normalizedTag == "alert" || "alert" in classes) {
            if (!hasStyleProp("display") && classes.none { it.startsWith("d-") }) {
                ensureStyleProps()["display"] = "flex"
                putStyleIfMissing("flex-direction", "row")
                putStyleIfMissing("align-items", "center")
            }
        } else if (
            normalizedTag == "input-group" ||
            normalizedTag == "inputgroup" ||
            "input-group" in classes ||
            "inputgroup" in classes
        ) {
            if (!hasStyleProp("display") && classes.none { it.startsWith("d-") }) {
                ensureStyleProps()["display"] = "flex"
                putStyleIfMissing("flex-direction", "row")
                putStyleIfMissing("align-items", "stretch")
            }
        } else if (
            normalizedTag == "fragment-container" ||
            normalizedTag == "fragmentcontainer" ||
            normalizedTag == "fragment" ||
            "fragment-container" in classes ||
            "fragment-host" in classes ||
            "fragment-stage" in classes ||
            "fragment" in classes
        ) {
            if (!hasStyleProp("display") && classes.none { it.startsWith("d-") }) {
                ensureStyleProps()["display"] = "flex"
                putStyleIfMissing("flex-direction", "column")
            }
            if (!isLayoutRoot) {
                putStyleIfMissing("width", "100%")
                putStyleIfMissing("flex-grow", "1")
                putStyleIfMissing("min-height", "0px")
                if (!measureMode) {
                    putStyleIfMissing("height", "100%")
                }
            }
        } else if (normalizedTag == "app" || dataGenericUiTag == "app") {
            if (!isLayoutRoot) {
                if (!hasWidthUtilityClass(classes) && resolveExplicitWidthPx(impl) == null) {
                    putStyleIfMissing("width", "100%")
                }
                putStyleIfMissing("flex-grow", "1")
                putStyleIfMissing("min-height", "0px")
                if (!measureMode &&
                    !hasStyleProp("max-height") &&
                    !hasStyleProp("aspect-ratio") &&
                    !hasHeightUtilityClass(classes) &&
                    resolveExplicitHeightPx(impl) == null
                ) {
                    putStyleIfMissing("height", "100%")
                }
            }
        }
        if (singleContainerFill &&
            !hasStyleProp("height") &&
            !hasStyleProp("max-height") &&
            !hasStyleProp("aspect-ratio") &&
            !hasHeightUtilityClass(classes) &&
            resolveExplicitHeightPx(impl) == null
        ) {
            putStyleIfMissing("min-height", "0px")
            putStyleIfMissing("height", "100%")
        }

        if (attrs.isNotEmpty()) {
            val spacerFill = attrs["spacerFill"]?.equals("true", ignoreCase = true) == true
            val spacerWeight = safeToFloatOrNull(attrs["spacerWeight"])
            if (spacerFill || (spacerWeight != null && spacerWeight > 0f)) {
                putStyleIfMissing("flex-grow", (spacerWeight ?: 1f).toString())
                putStyleIfMissing("flex-basis", "0px")
            }
            safeToIntOrNull(attrs["spacerWidthPx"])?.takeIf { it > 0 }?.let {
                putStyleIfMissing("width", pxStr(it))
            }
            safeToIntOrNull(attrs["spacerHeightPx"])?.takeIf { it > 0 }?.let {
                putStyleIfMissing("height", pxStr(it))
            }
            safeToFloatOrNull(attrs["data-stack-weight"])?.takeIf { it > 0f }?.let { weight ->
                putStyleIfMissing("flex-grow", weight.toString())
                putStyleIfMissing("flex-basis", "0px")
            }
            safeToFloatOrNull(attrs["data-stack-aspect-ratio"])?.takeIf { it > 0f }?.let { ar ->
                putStyleIfMissing("aspect-ratio", ar.toString())
            }
            if (attrs["data-stack-shrink-cross"]?.equals("true", ignoreCase = true) == true) {
                putStyleIfMissing("flex-shrink", "1")
            }
        }

        val expW = resolveExplicitWidthPx(impl)?.takeIf { it > 0 }
        val expH = resolveExplicitHeightPx(impl)?.takeIf { it > 0 }
        if (expW != null && !hasStyleProp("width") && !hasWidthUtilityClass(classes)) {
            ensureStyleProps()["width"] = pxStr(expW)
        }
        if (expH != null && !hasStyleProp("height") && !hasHeightUtilityClass(classes)) {
            ensureStyleProps()["height"] = pxStr(expH)
        }

        if (measureMode && !isLayoutRoot) {
            if (measureIndefiniteColumnHeight) {
                val sp = ensureStyleProps()
                sp["flex-shrink"] = "0"
                sp["flex-grow"] = "0"
            }
            if (viewportH <= 1 && (stylePropsMut != null || widget.hasHeightUtilityClass)) {
                stripPercentConstraintsAndClasses(
                    styleProps = stylePropsMut,
                    classes = classes,
                    props = INDEFINITE_HEIGHT_PERCENT_PROPS,
                    classNames = INDEFINITE_HEIGHT_UTILITY_CLASSES,
                    stripClasses = widget.hasHeightUtilityClass
                )
            }
        }

        if (!isLayoutRoot && isEffectivelyLayered(widget) && !hasStyleProp("position")) {
            ensureStyleProps()["position"] = "relative"
        }

        if (!isLayoutRoot && isEffectivelyLayered(host.nativeWidget)) {
            val hasLayerClass = "gui-layer-fill" in classes || "gui-layer-float" in classes
            val hasLayerSizing = attrs.isNotEmpty() && (!attrs["layerSizingMode"].isNullOrBlank() || !attrs["layerRole"].isNullOrBlank())
            val explicitPos = stylePropsMut?.get("position")?.lowercase()
            if (!hasLayerClass && !hasLayerSizing && explicitPos != "absolute" && explicitPos != "fixed") {
                classes.add("gui-layer-fill")
            }
        }

        var margin = impl.getEffectiveMarginInsets(viewportW.toFloat(), viewportH.toFloat())
        if (isLayoutRoot) {
            stylePropsMut?.let { sp ->
                sp.remove("position")
                sp.remove("top")
                sp.remove("right")
                sp.remove("bottom")
                sp.remove("left")
                sp.remove("transform")
                sp.remove("margin")
                sp.remove("margin-top")
                sp.remove("margin-right")
                sp.remove("margin-bottom")
                sp.remove("margin-left")
            }
            margin = EdgeInsets.ZERO
            if (!measureMode) {
                val sp = ensureStyleProps()
                sp["width"] = pxStr(viewportW)
                sp["height"] = pxStr(viewportH)
                for (prop in ROOT_CONSTRAINT_PROPS) {
                    sp.remove(prop)
                }
                if (widget.hasRootConstraintUtilityClass) {
                    classes.removeAll { cls ->
                        cls.equals("mw-100", ignoreCase = true) || cls.equals("mh-100", ignoreCase = true)
                    }
                }
            } else {
                if (stylePropsMut != null || widget.hasRootConstraintUtilityClass) {
                    stripPercentConstraintsAndClasses(
                        styleProps = stylePropsMut,
                        classes = classes,
                        props = ROOT_CONSTRAINT_PROPS,
                        classNames = ROOT_CONSTRAINT_UTILITY_CLASSES,
                        stripClasses = widget.hasRootConstraintUtilityClass
                    )
                }
                if (viewportH <= 1 && (stylePropsMut != null || widget.hasHeightUtilityClass)) {
                    stripPercentConstraintsAndClasses(
                        styleProps = stylePropsMut,
                        classes = classes,
                        props = INDEFINITE_HEIGHT_PERCENT_PROPS,
                        classNames = INDEFINITE_HEIGHT_UTILITY_CLASSES,
                        stripClasses = widget.hasHeightUtilityClass
                    )
                }
            }
        }

        var padding = impl.getEffectivePaddingInsets(viewportW.toFloat(), viewportH.toFloat())
        if (isLayoutRoot && padding == EdgeInsets.ZERO && defaultPadding != EdgeInsets.ZERO && !hasStyleProp("padding")) {
            padding = defaultPadding
        }

        val winVpCtx = CssResolveContext(viewportWidthPx = winVpWF, viewportHeightPx = winVpHF)
        val borderPx = (if (attrs.isNotEmpty()) safeToFloatOrNull(attrs["borderWidthPx"])?.roundToInt() else null)
            ?: snapCompStyle?.borderWidth?.top?.resolvePx(winVpCtx)?.roundToInt()
            ?: computed?.borderWidth?.top?.resolvePx(winVpCtx)?.roundToInt()
            ?: 0
        if (borderPx > 0 && !hasStyleProp("border-width") && !hasStyleProp("border")) {
            ensureStyleProps()["border-width"] = pxStr(borderPx)
        }

        var hasVpDepStyle = false
        val spValues = stylePropsMut?.values
        if (spValues != null) {
            for (v in spValues) {
                if (v.length >= 2 && (v.indexOf('v') >= 0 || v.indexOf('V') >= 0)) {
                    if (v.contains("vw", ignoreCase = true) ||
                        v.contains("vh", ignoreCase = true) ||
                        v.contains("vmin", ignoreCase = true) ||
                        v.contains("vmax", ignoreCase = true)
                    ) {
                        hasVpDepStyle = true
                        break
                    }
                }
            }
        }
        var packedBaseVp = -1L
        if (hasVpDepStyle && (winVpWInt <= 0 || winVpHInt <= 0)) {
            packedBaseVp = impl.resolveViewportSizePacked()
        }
        val resolvedWinVpW = if (hasVpDepStyle) {
            if (winVpWInt > 0) winVpWInt else (packedBaseVp ushr 32).toInt().coerceAtLeast(1)
        } else {
            -1
        }
        val resolvedWinVpH = if (hasVpDepStyle) {
            if (winVpHInt > 0) winVpHInt else (packedBaseVp and 0xFFFFFFFFL).toInt().coerceAtLeast(1)
        } else {
            -1
        }
        val baseVpWKey = if (hasVpDepStyle) resolvedWinVpW else if (widget.hasResponsiveLayoutClass) responsiveBreakpointTier(viewportW) else -1
        val baseVpHKey = if (hasVpDepStyle) resolvedWinVpH else -1
        val extraAttrs: List<String?>? = if (attrs.isNotEmpty()) {
            val aLayered = attrs["isLayeredHost"]?.equals("true", ignoreCase = true) == true
            val a0 = attrs["layerSizingMode"]
            val a1 = attrs["layerRole"]
            val a2 = attrs["layerAlignment"]
            val a3 = attrs["layerOffsetXPx"]
            val a4 = attrs["offsetXPx"]
            val a5 = attrs["layerOffsetYPx"]
            val a6 = attrs["offsetYPx"]
            val a7 = attrs["layerLeftPercent"]
            val a8 = attrs["leftPercent"]
            val a9 = attrs["layerTopPercent"]
            val a10 = attrs["topPercent"]
            val a11 = attrs["layerRightPx"]
            val a12 = attrs["rightPx"]
            val a13 = attrs["layerBottomPx"]
            val a14 = attrs["bottomPx"]
            val a15 = attrs["flexGrow"]
            val a16 = attrs["flexShrink"]
            val a17 = attrs["flexBasis"]
            val a18 = attrs["gapPx"]
            val a19 = attrs["aspectRatio"]
            val a20 = attrs["layerZIndex"]
            val a21 = attrs["zIndex"]
            if (aLayered || a0 != null || a1 != null || a2 != null || a3 != null ||
                a4 != null || a5 != null || a6 != null || a7 != null || a8 != null || a9 != null || a10 != null ||
                a11 != null || a12 != null || a13 != null || a14 != null || a15 != null || a16 != null ||
                a17 != null || a18 != null || a19 != null || a20 != null || a21 != null
            ) {
                listOf(
                    if (aLayered) "1" else null, a0, a1, a2, a3, a4, a5, a6, a7, a8, a9, a10,
                    a11, a12, a13, a14, a15, a16, a17, a18, a19, a20, a21
                )
            } else {
                null
            }
        } else {
            null
        }
        val finalStyleProps: Map<String, String> = stylePropsMut ?: emptyMap()
        val baseKey = BaseSnapCacheKey(
            tag = normalizedTag,
            classes = classes,
            styleProps = finalStyleProps,
            expW = expW ?: 0,
            expH = expH ?: 0,
            padding = padding,
            margin = margin,
            vpW = baseVpWKey,
            vpH = baseVpHKey,
            extraAttrs = extraAttrs
        )
        val cachedBaseSnap = baseSnapSharedCacheLock.withLock { baseSnapSharedCache[baseKey] }
        val baseSnap = cachedBaseSnap ?: LayoutStyleSnapshot.fromAttributesAndStyles(
            tagName = normalizedTag,
            classes = classes,
            attributes = attrs,
            styleProps = finalStyleProps,
            explicitBounds = Rect(0, 0, expW ?: 0, expH ?: 0),
            padding = padding,
            margin = margin,
            visible = true,
            viewportWidthPx = if (hasVpDepStyle) resolvedWinVpW else viewportW,
            viewportHeightPx = if (hasVpDepStyle) resolvedWinVpH else viewportH
        ).also { computedSnap ->
            baseSnapSharedCacheLock.withLock {
                if (baseSnapSharedCache.size >= 2048) {
                    baseSnapSharedCache.clear()
                }
                baseSnapSharedCache[baseKey] = computedSnap
            }
        }
        val snapResult = overlayTypedStylesOntoSnapshot(
            base = baseSnap,
            impl = impl,
            comp = snapCompStyle,
            sheet = computed,
            viewportW = viewportW,
            viewportH = viewportH,
            winVpWF = winVpWF,
            winVpHF = winVpHF,
            isLayoutRoot = isLayoutRoot,
            measureMode = measureMode,
            defaultPadding = padding
        )
        if (widget.selfAttrMutationVersion == nodeAttrVer) {
            val cacheSlots = snapshotCache.getOrPut(impl) { arrayOfNulls(4) }
            var targetIdx = cacheSlots.indexOfFirst { it == null }
            if (targetIdx < 0) {
                targetIdx = snapshotSlotCursor % cacheSlots.size
                snapshotSlotCursor++
            }
            cacheSlots[targetIdx] = SnapshotCacheEntry(
                viewportW = cacheKeyW,
                viewportH = cacheKeyH,
                winVpW = winVpWInt,
                winVpH = winVpHInt,
                dependsOnViewport = nodeDependsOnViewport,
                isLayoutRoot = isLayoutRoot,
                indefiniteCol = flagIndefiniteCol,
                layeredHost = flagLayeredHost,
                singleContainerFill = singleContainerFill,
                measureMode = cacheMeasureMode,
                attrVer = nodeAttrVer,
                structuralAttrVer = structAttrVer,
                structuralCompStyleVer = structCompStyleVer,
                layoutComputedVer = layoutCompVer,
                structuralLayoutComputedVer = structLayoutCompVer,
                stateBits = stateBits,
                srcBoxW = pickFastBoxLen(CssProperty.WIDTH, compStyle?.width, computed?.width, compStyle, computed),
                srcBoxH = pickFastBoxLen(CssProperty.HEIGHT, compStyle?.height, computed?.height, compStyle, computed),
                srcBoxT = pickFastBoxLen(CssProperty.TOP, compStyle?.top, computed?.top, compStyle, computed),
                srcBoxR = pickFastBoxLen(CssProperty.RIGHT, compStyle?.right, computed?.right, compStyle, computed),
                srcBoxB = pickFastBoxLen(CssProperty.BOTTOM, compStyle?.bottom, computed?.bottom, compStyle, computed),
                srcBoxL = pickFastBoxLen(CssProperty.LEFT, compStyle?.left, computed?.left, compStyle, computed),
                snapshot = snapResult
            )
        }
        return snapResult
    }

    private fun pickFastBoxLen(
        prop: CssProperty,
        compVal: CssLength?,
        sheetVal: CssLength?,
        compStyle: ComponentStyle?,
        computed: ComputedStyle?
    ): CssLength? = if (sheetVal != null && computed?.isImportant(prop) == true && compStyle?.isImportant(prop) != true) {
        sheetVal
    } else {
        compVal ?: sheetVal
    }

    private fun resolveTagNameFromStringAttrs(
        impl: DesktopBaseNativeImpl<*>,
        widget: DesktopNativeWidget,
        attrs: Map<String, String>
    ): String {
        val attrTag = attrs["tagName"]
            ?: attrs["htmlTag"]
            ?: attrs["data-genericui-tag"]
        if (!attrTag.isNullOrBlank()) return attrTag
        if (impl is DesktopContainerNativeImpl<*> && impl.tagName.isNotBlank()) return impl.tagName
        if (impl is DesktopTextNativeImpl<*> && impl.tagName.isNotBlank()) return impl.tagName
        if (impl.componentClassPrefix.isNotBlank()) return impl.componentClassPrefix
        return widget.nativeClassName.ifBlank { "div" }
    }

    private fun resolveTagName(impl: DesktopBaseNativeImpl<*>): String =
        resolveNormalizedTag(impl, impl.nativeWidget)

    private fun resolveNormalizedTag(
        impl: DesktopBaseNativeImpl<*>?,
        widget: DesktopNativeWidget,
        attrs: Map<String, String>? = null
    ): String = widget.resolveNormalizedTagName {
        if (impl != null) {
            if (attrs != null) {
                resolveTagNameFromStringAttrs(impl, widget, attrs)
            } else {
                val attrTag = (widget.attributes["tagName"] as? String)
                    ?: (widget.attributes["htmlTag"] as? String)
                    ?: (widget.attributes["data-genericui-tag"] as? String)
                when {
                    !attrTag.isNullOrBlank() -> attrTag
                    impl is DesktopContainerNativeImpl<*> && impl.tagName.isNotBlank() -> impl.tagName
                    impl is DesktopTextNativeImpl<*> && impl.tagName.isNotBlank() -> impl.tagName
                    impl.componentClassPrefix.isNotBlank() -> impl.componentClassPrefix
                    else -> widget.nativeClassName.ifBlank { "div" }
                }
            }
        } else {
            (attrs?.get("tagName") ?: widget.attributes["tagName"] as? String)
                ?: (attrs?.get("htmlTag") ?: widget.attributes["htmlTag"] as? String)
                ?: widget.nativeClassName
        }
    }

    private fun extractStringAttributes(attrSnapshot: Map<String, Any?>): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for ((k, v) in attrSnapshot.entries) {
            when (v) {
                is String -> out[k] = v
                is Number -> out[k] = v.toString()
                is Boolean -> out[k] = v.toString()
            }
        }
        return out
    }

    private fun resolveEffectiveTransformFromAttrs(
        impl: DesktopBaseNativeImpl<*>,
        attrSnapshot: Map<String, Any?>
    ): CssTransform? {
        val comp = impl.getComponentStyle()
        val computed = impl.resolveEffectiveStyle()
        return comp?.transform
            ?: computed?.transform
            ?: (attrSnapshot["transform"] as? CssTransform)
            ?: (attrSnapshot["transform"] as? String)?.let { CssTransform.parse(it) }
    }

    private fun resolveEffectiveTransform(impl: DesktopBaseNativeImpl<*>): CssTransform? {
        val comp = impl.getComponentStyle()
        val computed = impl.resolveEffectiveStyle()
        comp?.transform?.let { return it }
        computed?.transform?.let { return it }
        if (impl.nativeWidget.hasTransformAttribute) {
            val raw = impl.nativeWidget.attributes["transform"]
            if (raw is CssTransform) return raw
            if (raw is String) return CssTransform.parse(raw)
        }
        return null
    }

    private fun applyScaleAroundCenter(bounds: Rect, transform: CssTransform): Rect {
        val (sx, sy) = transform.resolveScale()
        if (sx == 1f && sy == 1f) return bounds
        val scaledW = if (bounds.width <= 0) 0 else max(1, (bounds.width * abs(sx)).roundToInt())
        val scaledH = if (bounds.height <= 0) 0 else max(1, (bounds.height * abs(sy)).roundToInt())
        val cx = bounds.x + bounds.width * 0.5f
        val cy = bounds.y + bounds.height * 0.5f
        return Rect(
            x = (cx - scaledW * 0.5f).roundToInt(),
            y = (cy - scaledH * 0.5f).roundToInt(),
            width = scaledW,
            height = scaledH
        )
    }

    private fun parseCssLengthAttr(raw: Any?): CssLength? = when (raw) {
        is CssLength -> raw
        is String -> CssLength.parse(raw)
        else -> null
    }

    private fun resolveNonPercentPx(
        len: CssLength?,
        viewportWidthPx: Float = 1280f,
        viewportHeightPx: Float = 800f
    ): Int? {
        if (len == null || len.isAuto || len.isNone || len.unit == CssUnit.PERCENT) return null
        val ctx = CssResolveContext(viewportWidthPx = viewportWidthPx, viewportHeightPx = viewportHeightPx)
        return len.resolvePx(ctx)?.roundToInt()
    }

    private fun resolveExplicitCssWidthPx(impl: DesktopBaseNativeImpl<*>): Int? {
        val len = parseCssLengthAttr(impl.nativeWidget.attributes["styleWidth"])
            ?: impl.getComponentStyle()?.width
            ?: impl.resolveEffectiveStyle()?.width
            ?: return null
        if (!len.dependsOnViewport()) {
            return resolveNonPercentPx(len, 1280f, 800f)?.coerceAtLeast(0)
        }
        val packedVp = impl.resolveViewportSizePacked()
        return resolveNonPercentPx(
            len,
            (packedVp ushr 32).toInt().toFloat(),
            (packedVp and 0xFFFFFFFFL).toInt().toFloat()
        )?.coerceAtLeast(0)
    }

    private fun resolveExplicitCssHeightPx(impl: DesktopBaseNativeImpl<*>): Int? {
        val len = parseCssLengthAttr(impl.nativeWidget.attributes["styleHeight"])
            ?: impl.getComponentStyle()?.height
            ?: impl.resolveEffectiveStyle()?.height
            ?: return null
        if (!len.dependsOnViewport()) {
            return resolveNonPercentPx(len, 1280f, 800f)?.coerceAtLeast(0)
        }
        val packedVp = impl.resolveViewportSizePacked()
        return resolveNonPercentPx(
            len,
            (packedVp ushr 32).toInt().toFloat(),
            (packedVp and 0xFFFFFFFFL).toInt().toFloat()
        )?.coerceAtLeast(0)
    }

    private fun resolveExplicitWidthPx(impl: DesktopBaseNativeImpl<*>): Int? {
        resolveExplicitCssWidthPx(impl)?.takeIf { it > 0 }?.let { return it }
        return impl.nativeWidget.preferredSize?.width?.takeIf { it > 0 }
    }

    private fun resolveExplicitHeightPx(impl: DesktopBaseNativeImpl<*>): Int? {
        resolveExplicitCssHeightPx(impl)?.takeIf { it > 0 }?.let { return it }
        return impl.nativeWidget.preferredSize?.height?.takeIf { it > 0 }
    }

    private fun resolveReferenceWidthPx(impl: DesktopBaseNativeImpl<*>): Int {
        if (impl.nativeWidget.bounds.width > 0) return impl.nativeWidget.bounds.width
        resolveExplicitWidthPx(impl)?.let { if (it > 0) return it }
        var cur: DesktopNativeWidget? = impl.nativeWidget.parentWidget
        while (cur != null) {
            if (cur.bounds.width > 0) return cur.bounds.width
            cur = cur.parentWidget
        }
        return 800
    }

    private fun resolveReferenceHeightPx(impl: DesktopBaseNativeImpl<*>): Int {
        if (impl.nativeWidget.bounds.height > 0) return impl.nativeWidget.bounds.height
        resolveExplicitHeightPx(impl)?.let { if (it > 0) return it }
        return 0
    }

    private fun resolveRootExplicitWidth(
        impl: DesktopBaseNativeImpl<*>,
        snap: LayoutStyleSnapshot,
        availW: Int
    ): Int? = snap.width?.resolvePx(
        referencePx = availW.toFloat(),
        viewportWidthPx = availW.toFloat(),
        viewportHeightPx = availW.toFloat()
    )?.roundToInt() ?: resolveExplicitWidthPx(impl)

    private fun resolveRootExplicitHeight(
        impl: DesktopBaseNativeImpl<*>,
        snap: LayoutStyleSnapshot,
        availH: Int
    ): Int? = if (availH > 0) {
        snap.height?.resolvePx(
            referencePx = availH.toFloat(),
            viewportWidthPx = availH.toFloat(),
            viewportHeightPx = availH.toFloat()
        )?.roundToInt() ?: resolveExplicitHeightPx(impl)
    } else {
        snap.height?.takeIf { it.unit != CssUnit.PERCENT && it.unit != CssUnit.VH }?.resolvePx(
            referencePx = 0f,
            viewportWidthPx = 800f,
            viewportHeightPx = 600f
        )?.roundToInt() ?: resolveExplicitHeightPx(impl)
    }

    private fun hasWidthUtilityClass(classes: Collection<String>): Boolean =
        classes.any { cls ->
            cls.equals("w-100", ignoreCase = true) ||
                cls.equals("w-75", ignoreCase = true) ||
                cls.equals("w-50", ignoreCase = true) ||
                cls.equals("w-25", ignoreCase = true) ||
                cls.equals("w-auto", ignoreCase = true)
        }

    private fun hasHeightUtilityClass(classes: Collection<String>): Boolean =
        classes.any { cls ->
            cls.equals("h-100", ignoreCase = true) ||
                cls.equals("h-75", ignoreCase = true) ||
                cls.equals("h-50", ignoreCase = true) ||
                cls.equals("h-25", ignoreCase = true) ||
                cls.equals("h-auto", ignoreCase = true)
        }

    private fun MutableMap<String, String>.putIfMissing(key: String, value: String) {
        if (!containsKey(key)) {
            put(key, value)
        }
    }

    private fun stripPercentConstraintsAndClasses(
        styleProps: MutableMap<String, String>?,
        classes: MutableSet<String>,
        props: List<String>,
        classNames: Set<String>,
        stripClasses: Boolean = true
    ) {
        if (styleProps != null && styleProps.isNotEmpty()) {
            for (prop in props) {
                if (styleProps[prop]?.trim()?.endsWith("%") == true) {
                    styleProps.remove(prop)
                }
            }
        }
        if (stripClasses && classes.isNotEmpty()) {
            val it = classes.iterator()
            while (it.hasNext()) {
                val cls = it.next()
                if (cls in classNames || cls.lowercase() in classNames) {
                    it.remove()
                }
            }
        }
    }

    private fun isLikelyFragmentWidget(impl: DesktopBaseNativeImpl<*>, widget: DesktopNativeWidget): Boolean {
        if (widget.hasFragmentClassToken) return true
        if (impl.componentClassPrefix.contains("fragment", ignoreCase = true)) return true
        val rawTag = (widget.attributes["tagName"] as? String)
            ?: (widget.attributes["htmlTag"] as? String)
            ?: (widget.attributes["data-genericui-tag"] as? String)
            ?: widget.nativeClassName
        return rawTag.contains("fragment", ignoreCase = true)
    }

    private fun isLikelyAppWidget(impl: DesktopBaseNativeImpl<*>, widget: DesktopNativeWidget): Boolean {
        val rawTagAttr = (widget.attributes["data-genericui-tag"] as? String)
            ?.trim()
            ?.lowercase()
            ?.removePrefix("genericui:")
        return rawTagAttr == "app" || resolveNormalizedTag(impl, widget) == "app"
    }

    private fun isStyledContainerHost(): Boolean {
        val hostTag = resolveNormalizedTag(host, host.nativeWidget)
        return hostTag == "styled-container" ||
            hostTag == "styledcontainer" ||
            host is com.nexustools.genericui.desktop.widget.DesktopStyledContainerNativeImpl<*>
    }

    private fun hasExplicitHostAlignment(hostImpl: DesktopBaseNativeImpl<*>): Boolean {
        val cs = hostImpl.getComponentStyle()
        val jc = cs?.justifyContent
        val ai = cs?.alignItems
        if (jc != null && jc != JustifyContent.START) return true
        if (ai != null && ai != AlignItems.STRETCH) return true
        val comp = hostImpl.resolveEffectiveStyle()
        val compJc = comp?.justifyContent
        val compAi = comp?.alignItems
        if (compJc != null && compJc != JustifyContent.START) return true
        if (compAi != null && compAi != AlignItems.STRETCH) return true
        val attrs = hostImpl.nativeWidget.attributes
        val attrJc = (attrs["justifyContent"] as? String)?.trim()?.lowercase()
        if (!attrJc.isNullOrBlank() && attrJc != "flex-start" && attrJc != "start" && attrJc != "normal") return true
        val attrAi = (attrs["alignItems"] as? String)?.trim()?.lowercase()
        if (!attrAi.isNullOrBlank() && attrAi != "stretch" && attrAi != "normal") return true
        for (cls in hostImpl.nativeWidget.cachedAllClassTokens) {
            if ((cls.startsWith("justify-content-", ignoreCase = true) && !cls.equals("justify-content-start", ignoreCase = true)) ||
                (cls.startsWith("align-items-", ignoreCase = true) && !cls.equals("align-items-stretch", ignoreCase = true))
            ) {
                return true
            }
        }
        return false
    }

    private fun addSpaceSeparatedTokens(raw: String, out: MutableSet<String>) {
        val len = raw.length
        if (len == 0) return
        var start = -1
        for (i in 0..len) {
            val ch = if (i < len) raw[i] else ' '
            if (ch.isWhitespace()) {
                if (start >= 0) {
                    out.add(if (start == 0 && i == len) raw else raw.substring(start, i))
                    start = -1
                }
            } else if (start < 0) {
                start = i
            }
        }
    }

    private fun overlayTypedStylesOntoSnapshot(
        base: LayoutStyleSnapshot,
        impl: DesktopBaseNativeImpl<*>,
        comp: ComponentStyle?,
        sheet: ComputedStyle?,
        viewportW: Int,
        viewportH: Int,
        winVpWF: Float,
        winVpHF: Float,
        isLayoutRoot: Boolean,
        measureMode: Boolean,
        defaultPadding: EdgeInsets
    ): LayoutStyleSnapshot {
        val snap = impl.getStyleSnapshot()
        val ctx = CssResolveContext(
            viewportWidthPx = winVpWF,
            viewportHeightPx = winVpHF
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

        val effBorder = run {
            val compEdges = comp?.borderWidth?.toEdgeInsets(ctx, viewportW.toFloat(), viewportH.toFloat())
            val sheetEdges = sheet?.borderWidth?.toEdgeInsets(ctx, viewportW.toFloat(), viewportH.toFloat())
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
        val effOx = coerceOverflowAxis(rawOx, rawOy)
        val effOy = coerceOverflowAxis(rawOy, rawOx)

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
            padding = defaultPadding,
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

    private fun safeToFloatOrNull(raw: String?): Float? {
        val s = raw?.trim() ?: return null
        val len = s.length
        if (len == 0) return null
        var i = 0
        if (s[0] == '+' || s[0] == '-') {
            if (len == 1) return null
            i = 1
        }
        var digits = false
        var dot = false
        while (i < len) {
            val c = s[i]
            when {
                c in '0'..'9' -> digits = true
                c == '.' && !dot -> dot = true
                else -> return null
            }
            i++
        }
        return if (digits) s.toFloatOrNull() else null
    }

    private fun safeToIntOrNull(raw: String?): Int? {
        val s = raw?.trim() ?: return null
        val len = s.length
        if (len == 0) return null
        var i = if (s[0] == '+' || s[0] == '-') 1 else 0
        if (i >= len) return null
        while (i < len) {
            if (s[i] !in '0'..'9') return null
            i++
        }
        return s.toIntOrNull()
    }

    private fun coerceOverflowAxis(axis: OverflowBehavior, other: OverflowBehavior): OverflowBehavior {
        if (axis != OverflowBehavior.VISIBLE) return axis
        return when (other) {
            OverflowBehavior.CLIP -> OverflowBehavior.CLIP
            OverflowBehavior.AUTO, OverflowBehavior.SCROLL, OverflowBehavior.HIDDEN -> OverflowBehavior.AUTO
            OverflowBehavior.VISIBLE -> OverflowBehavior.VISIBLE
        }
    }

    companion object {
        private class BaseSnapCacheKey(
            val tag: String,
            val classes: Set<String>,
            val styleProps: Map<String, String>,
            val expW: Int,
            val expH: Int,
            val padding: EdgeInsets,
            val margin: EdgeInsets,
            val vpW: Int,
            val vpH: Int,
            val extraAttrs: List<String?>?
        ) {
            private val cachedHash: Int = run {
                var h = tag.hashCode()
                h = 31 * h + expW
                h = 31 * h + expH
                h = 31 * h + vpW
                h = 31 * h + vpH
                h = 31 * h + padding.hashCode()
                h = 31 * h + margin.hashCode()
                h = 31 * h + classes.hashCode()
                h = 31 * h + styleProps.hashCode()
                h = 31 * h + (extraAttrs?.hashCode() ?: 0)
                h
            }

            override fun hashCode(): Int = cachedHash

            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is BaseSnapCacheKey) return false
                if (cachedHash != other.cachedHash) return false
                return expW == other.expW &&
                    expH == other.expH &&
                    vpW == other.vpW &&
                    vpH == other.vpH &&
                    tag == other.tag &&
                    padding == other.padding &&
                    margin == other.margin &&
                    classes == other.classes &&
                    styleProps == other.styleProps &&
                    extraAttrs == other.extraAttrs
            }
        }

        private val PX_STRINGS = Array(129) { "${it}px" }
        private fun pxStr(px: Int): String = if (px in 0..128) PX_STRINGS[px] else "${px}px"

        private val baseSnapSharedCacheLock = KNodePlatformLock()
        private val baseSnapSharedCache = HashMap<BaseSnapCacheKey, LayoutStyleSnapshot>(512)
        private val INDEFINITE_HEIGHT_PERCENT_PROPS = listOf("height", "min-height", "max-height")
        private val INDEFINITE_HEIGHT_UTILITY_CLASSES = setOf("h-100", "h-75", "h-50", "h-25", "mh-100")
        private val ROOT_CONSTRAINT_PROPS = listOf("min-width", "max-width", "min-height", "max-height")
        private val ROOT_CONSTRAINT_UTILITY_CLASSES = setOf("mw-100", "mh-100")
        private val BORDER_BOX_MEASURED_TAGS = setOf(
            "tabcontainer",
            "tab-container",
            "navbar",
            "bottomnavigationbar",
            "bottom-navigation-bar",
            "tab",
            "badgetab"
        )
    }
}
