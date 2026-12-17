package com.nexustools.genericui.swing

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyGridNativeImpl
import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.ScrollPaneConstants
import javax.swing.Scrollable
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Java Swing virtualized grid `JScrollPane` implementation of [LazyGridNativeImpl] with dynamic
 * column widths stretched across the actual viewport width, row-height measurement, and gaps.
 */
internal class SwingLazyGridImpl : SwingBaseContainerNativeImpl(JScrollPane(), "d-grid overflow-auto"), LazyGridNativeImpl<JComponent> {
    override val nativeWidget: JScrollPane get() = super.nativeWidget as JScrollPane
    private val canvasPanel: LazyGridCanvasPanel = LazyGridCanvasPanel()

    private var columnCount: Int = 3
    private var minColumnWidthPx: Int = 0
    private var totalItems: Int = 0
    private var estimatedRowHeightPx: Int = 120
    private var overscanRows: Int = 2
    private var gapPx: Int = 8
    private var scrollOffsetYPx: Int = 0
    private var itemFactory: ((Int) -> NativeImpl<*>)? = null
    private val viewportLock = Any()
    private val mountedCells = linkedMapOf<Int, JComponent>()
    private val measuredRowHeights = HashMap<Int, Int>()
    private var scrollListener: ((Float, Float) -> Unit)? = null
    private var isRecomputingViewport = false
    private var lastReportedScrollYPx: Int = -1
    private var lastReportedViewportHPx: Int = -1
    private var hasExplicitViewportMetrics: Boolean = false
    private var explicitFirstActiveIndex: Int = 0
    private var explicitLastActiveIndex: Int = -1
    private var explicitLeadingSpacerPx: Int = 0
    private var explicitTotalContentExtentPx: Int = 0
    private var pendingProgrammaticScrollPx: Int? = null

    init {
        canvasPanel.layout = null
        canvasPanel.isOpaque = false
        nativeWidget.setViewportView(canvasPanel)
        nativeWidget.isOpaque = false
        nativeWidget.viewport?.isOpaque = false
        nativeWidget.border = BorderFactory.createEmptyBorder()
        nativeWidget.viewportBorder = null
        nativeWidget.horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        nativeWidget.verticalScrollBarPolicy = ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED
        nativeWidget.verticalScrollBar.unitIncrement = 16

        nativeWidget.viewport.addChangeListener {
            if (isRecomputingViewport) return@addChangeListener
            val rawH = nativeWidget.viewport.height
            if (rawH <= 0) return@addChangeListener
            val nextScrollY = nativeWidget.viewport.viewPosition.y
            val vBar = nativeWidget.verticalScrollBar
            val pending = pendingProgrammaticScrollPx
            if (pending != null) {
                if (pending > 0 && nextScrollY == 0 && !vBar.valueIsAdjusting) {
                    isRecomputingViewport = true
                    try {
                        vBar.maximum = max(vBar.maximum, pending + rawH)
                        vBar.value = pending
                        nativeWidget.viewport.viewPosition = Point(0, pending)
                    } finally {
                        isRecomputingViewport = false
                    }
                    return@addChangeListener
                }
                if (kotlin.math.abs(nextScrollY - pending) <= 2 || vBar.valueIsAdjusting) {
                    pendingProgrammaticScrollPx = null
                }
            }
            scrollOffsetYPx = nextScrollY
            recomputeVisibleViewport()
            if (hasExplicitViewportMetrics && nextScrollY == 0 && rawH < estimatedRowHeightPx * 2) {
                return@addChangeListener
            }
            if (nextScrollY != lastReportedScrollYPx || rawH != lastReportedViewportHPx) {
                lastReportedScrollYPx = nextScrollY
                lastReportedViewportHPx = rawH
                scrollListener?.invoke(nextScrollY.toFloat(), rawH.toFloat())
            }
        }
        nativeWidget.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent?) {
                recomputeVisibleViewport()
            }
        })
        nativeWidget.viewport.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent?) {
                recomputeVisibleViewport()
            }
        })
        syncSwingAppearance()
    }

    override fun syncSwingAppearance() {
        super.syncSwingAppearance()
        nativeWidget.isOpaque = false
        nativeWidget.viewport?.isOpaque = false
    }

    override fun setColumns(columns: Int) {
        synchronized(viewportLock) {
            columnCount = columns.coerceAtLeast(1)
            nativeWidget.putClientProperty("columns", columnCount)
            measuredRowHeights.clear()
            if (!hasExplicitViewportMetrics) {
                recomputeVisibleViewportLocked()
            }
        }
    }

    override fun setMinColumnWidthPx(minWidthPx: Int) {
        synchronized(viewportLock) {
            minColumnWidthPx = minWidthPx.coerceAtLeast(0)
            nativeWidget.putClientProperty("minColumnWidthPx", minColumnWidthPx)
            measuredRowHeights.clear()
            if (!hasExplicitViewportMetrics) {
                recomputeVisibleViewportLocked()
            }
        }
    }

    override fun setEstimatedRowExtent(rowHeightPx: Float, overscanRows: Int) {
        synchronized(viewportLock) {
            estimatedRowHeightPx = rowHeightPx.toInt().coerceAtLeast(24)
            this.overscanRows = overscanRows.coerceAtLeast(1)
            if (!hasExplicitViewportMetrics) {
                recomputeVisibleViewportLocked()
            }
        }
    }

    override fun setOnViewportScrollChanged(listener: ((Float, Float) -> Unit)?) {
        scrollListener = listener
    }

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {
        // Items are mounted exclusively inside canvasPanel via recomputeVisibleViewportLocked().
    }

    override fun removeChildNative(childImpl: NativeImpl<*>) {
        val childComp = childImpl.nativeWidget as? JComponent ?: return
        synchronized(viewportLock) {
            val keysToRemove = mountedCells.entries.filter { it.value === childComp }.map { it.key }
            if (keysToRemove.isEmpty() && childComp.parent !== canvasPanel) return
            for (k in keysToRemove) {
                mountedCells.remove(k)
            }
            canvasPanel.remove(childComp)
            canvasPanel.revalidate()
            canvasPanel.repaint()
        }
    }

    override fun clearChildrenNative() {
        synchronized(viewportLock) {
            mountedCells.clear()
            measuredRowHeights.clear()
            canvasPanel.removeAll()
            canvasPanel.revalidate()
            canvasPanel.repaint()
        }
    }

    override fun updateViewportMetrics(
        scrollOffsetPx: Float,
        viewportExtentPx: Float,
        firstActiveIndex: Int,
        lastActiveIndex: Int,
        leadingSpacerPx: Float,
        trailingSpacerPx: Float,
        totalContentExtentPx: Float
    ) {
        hasExplicitViewportMetrics = true
        explicitFirstActiveIndex = firstActiveIndex
        explicitLastActiveIndex = lastActiveIndex
        explicitLeadingSpacerPx = leadingSpacerPx.roundToInt().coerceAtLeast(0)
        explicitTotalContentExtentPx = totalContentExtentPx.roundToInt().coerceAtLeast(0)
        val targetScroll = scrollOffsetPx.roundToInt().coerceAtLeast(0)
        scrollOffsetYPx = targetScroll
        pendingProgrammaticScrollPx = targetScroll
        lastReportedScrollYPx = targetScroll
        lastReportedViewportHPx = viewportExtentPx.roundToInt().coerceAtLeast(estimatedRowHeightPx)
    }

    fun getMinColumnWidthPx(): Int = minColumnWidthPx

    fun resolveEffectiveColumns(
        availableWidthPx: Int = nativeWidget.viewport?.width?.takeIf { it > 0 }
            ?: nativeWidget.width.takeIf { it > 0 }
            ?: getBounds().width.coerceAtLeast(360)
    ): Int {
        if (minColumnWidthPx <= 0) return columnCount
        val fitCols = ((availableWidthPx + gapPx) / (minColumnWidthPx + gapPx)).coerceAtLeast(1)
        return fitCols.coerceAtMost(columnCount)
    }

    override fun setItemCount(count: Int, itemFactory: (index: Int) -> NativeImpl<*>) {
        synchronized(viewportLock) {
            totalItems = count.coerceAtLeast(0)
            this.itemFactory = itemFactory
            mountedCells.clear()
            measuredRowHeights.clear()
            canvasPanel.removeAll()
            recomputeVisibleViewportLocked()
        }
    }

    override fun scrollToIndex(index: Int) {
        synchronized(viewportLock) {
            if (totalItems <= 0) return
            val yPos = if (hasExplicitViewportMetrics) {
                scrollOffsetYPx.coerceAtLeast(0)
            } else {
                val effectiveCols = resolveEffectiveColumns()
                val row = index.coerceAtLeast(0) / effectiveCols
                var pos = 0
                for (r in 0 until row) {
                    pos += (measuredRowHeights[r] ?: estimatedRowHeightPx) + gapPx
                }
                pos
            }
            scrollOffsetYPx = yPos
            pendingProgrammaticScrollPx = yPos
            lastReportedScrollYPx = yPos
            isRecomputingViewport = true
            try {
                recomputeVisibleViewportLocked()
                val vBar = nativeWidget.verticalScrollBar
                vBar.maximum = max(vBar.maximum, yPos + nativeWidget.viewport.height.coerceAtLeast(estimatedRowHeightPx))
                vBar.value = yPos
                nativeWidget.viewport.viewPosition = Point(0, scrollOffsetYPx)
            } finally {
                isRecomputingViewport = false
            }
        }
    }

    private fun resolveEffectiveGap(): Int {
        val gapLen = rawLayoutComponentStyle?.gap ?: rawLayoutComputedStyle?.gap
        val parsed = gapLen?.resolvePx()?.toInt()
        return parsed ?: (attributesMap["gapPx"]?.toIntOrNull()) ?: gapPx
    }

    private fun recomputeVisibleViewport() {
        synchronized(viewportLock) {
            if (isRecomputingViewport) return
            isRecomputingViewport = true
            try {
                recomputeVisibleViewportLocked()
            } finally {
                isRecomputingViewport = false
            }
        }
    }

    private fun recomputeVisibleViewportLocked() {
        val factory = itemFactory ?: return
        val effectiveGap = resolveEffectiveGap()
        val availWidth = (nativeWidget.viewport?.width?.takeIf { it > 0 }
            ?: nativeWidget.width.takeIf { it > 0 }
            ?: getBounds().width.takeIf { it > 0 }
            ?: 360)
        val availHeight = (nativeWidget.viewport?.height?.takeIf { it > 0 }
            ?: nativeWidget.height.takeIf { it > 0 }
            ?: getBounds().height.takeIf { it > 0 }
            ?: 360)

        val effectiveCols = resolveEffectiveColumns(availWidth)
        val totalGapsW = (effectiveCols - 1).coerceAtLeast(0) * effectiveGap
        val cellWidth = ((availWidth - totalGapsW) / effectiveCols.coerceAtLeast(1)).coerceAtLeast(
            minColumnWidthPx.takeIf { it > 0 } ?: 40
        )
        val contentTotalW = max(availWidth, effectiveCols * cellWidth + totalGapsW)

        if (totalItems == 0) {
            mountedCells.clear()
            canvasPanel.removeAll()
            canvasPanel.preferredSize = Dimension(contentTotalW, 1)
            canvasPanel.setSize(contentTotalW, 1)
            canvasPanel.revalidate()
            return
        }

        val totalRows = (totalItems + effectiveCols - 1) / effectiveCols
        val hasExplicitWindow = hasExplicitViewportMetrics && explicitLastActiveIndex >= explicitFirstActiveIndex
        val firstVisible: Int
        val lastVisible: Int
        val firstRow: Int
        val lastRow: Int
        if (hasExplicitWindow) {
            firstVisible = explicitFirstActiveIndex.coerceIn(0, totalItems - 1)
            lastVisible = explicitLastActiveIndex.coerceIn(firstVisible, totalItems - 1)
            firstRow = (firstVisible / effectiveCols).coerceIn(0, (totalRows - 1).coerceAtLeast(0))
            lastRow = (lastVisible / effectiveCols).coerceIn(firstRow, (totalRows - 1).coerceAtLeast(0))
        } else {
            val estPitch = (estimatedRowHeightPx + effectiveGap).coerceAtLeast(1)
            firstRow = ((scrollOffsetYPx / estPitch) - overscanRows).coerceAtLeast(0)
            lastRow = (((scrollOffsetYPx + availHeight) / estPitch) + overscanRows).coerceAtMost((totalRows - 1).coerceAtLeast(0))
            firstVisible = (firstRow * effectiveCols).coerceIn(0, totalItems - 1)
            lastVisible = (((lastRow + 1) * effectiveCols) - 1).coerceIn(firstVisible, totalItems - 1)
        }

        val toEvict = mountedCells.keys.filter { it < firstVisible || it > lastVisible }
        for (idx in toEvict) {
            mountedCells.remove(idx)?.let { canvasPanel.remove(it) }
        }

        for (r in firstRow..lastRow) {
            var maxRowH = estimatedRowHeightPx.coerceAtMost(24)
            val startIdx = max(firstVisible, r * effectiveCols)
            val endIdx = minOf(lastVisible, ((r + 1) * effectiveCols) - 1, totalItems - 1)
            for (idx in startIdx..endIdx) {
                val comp = mountedCells.getOrPut(idx) {
                    val impl = factory(idx)
                    val created = (impl.nativeWidget as? JComponent) ?: JPanel()
                    (impl as? SwingBaseNativeImpl)?.refreshThemeAppearance()
                    canvasPanel.add(created)
                    created
                }
                val measured = SwingIntrinsicSizeMeasurer.measureIntrinsicSize(comp, cellWidth, estimatedRowHeightPx * 2)
                maxRowH = max(maxRowH, measured.height.coerceAtLeast(28))
            }
            measuredRowHeights[r] = maxRowH
        }

        var yCursor = if (hasExplicitWindow) {
            explicitLeadingSpacerPx
        } else {
            var pos = 0
            for (r in 0 until firstRow) {
                pos += (measuredRowHeights[r] ?: estimatedRowHeightPx) + effectiveGap
            }
            pos
        }
        for (r in firstRow..lastRow) {
            val rowH = measuredRowHeights[r] ?: estimatedRowHeightPx
            val startIdx = max(firstVisible, r * effectiveCols)
            val endIdx = minOf(lastVisible, ((r + 1) * effectiveCols) - 1, totalItems - 1)
            for (idx in startIdx..endIdx) {
                val comp = mountedCells[idx] ?: continue
                val colIdx = idx % effectiveCols
                val x = colIdx * (cellWidth + effectiveGap)
                comp.setBounds(x, yCursor, cellWidth, rowH)
                SwingFlexLayoutManager.layoutTreeNow(comp)
            }
            yCursor += rowH + effectiveGap
        }

        var computedTotalH = 0
        for (r in 0 until totalRows) {
            computedTotalH += measuredRowHeights[r] ?: estimatedRowHeightPx
            if (r < totalRows - 1) computedTotalH += effectiveGap
        }
        val totalH = if (hasExplicitWindow) {
            max(explicitTotalContentExtentPx, max(computedTotalH, yCursor)).coerceAtLeast(1)
        } else {
            computedTotalH.coerceAtLeast(1)
        }
        canvasPanel.preferredSize = Dimension(contentTotalW, totalH)
        canvasPanel.setSize(contentTotalW, totalH)
        val maxScroll = (totalH - availHeight).coerceAtLeast(0)
        val clampedScrollY = scrollOffsetYPx.coerceIn(0, maxScroll)
        scrollOffsetYPx = clampedScrollY
        val vBar = nativeWidget.verticalScrollBar
        vBar.minimum = 0
        vBar.maximum = totalH
        vBar.visibleAmount = availHeight
        vBar.value = clampedScrollY
        val desiredPos = Point(0, clampedScrollY)
        if (nativeWidget.viewport.viewPosition != desiredPos) {
            nativeWidget.viewport.viewPosition = desiredPos
        }
        canvasPanel.revalidate()
        canvasPanel.repaint()
    }

    private inner class LazyGridCanvasPanel : JPanel(null), Scrollable {
        override fun getPreferredScrollableViewportSize(): Dimension = Dimension(
            preferredSize.width.coerceIn(120, 1200),
            preferredSize.height.coerceIn(120, 600)
        )
        override fun getScrollableUnitIncrement(visibleRect: Rectangle?, orientation: Int, direction: Int): Int = 16
        override fun getScrollableBlockIncrement(visibleRect: Rectangle?, orientation: Int, direction: Int): Int = 64
        override fun getScrollableTracksViewportWidth(): Boolean = minColumnWidthPx <= 0
        override fun getScrollableTracksViewportHeight(): Boolean = false
    }
}
