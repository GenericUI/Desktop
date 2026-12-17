package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.css.CssCornerRadii
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Rectangle
import java.awt.Shape
import java.awt.event.AdjustmentEvent
import java.awt.event.AdjustmentListener
import java.awt.event.MouseWheelEvent
import java.awt.event.MouseWheelListener
import java.awt.geom.Area
import java.awt.geom.Rectangle2D
import java.util.IdentityHashMap
import javax.swing.JComponent
import javax.swing.JScrollBar
import javax.swing.JScrollPane
import javax.swing.SwingUtilities
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared HTML-like dynamic overflow clipping and scrollbar controller for Swing containers
 * (`Container`, `Box`, `HStack`, `VStack`, `FlexBox`, `StyledContainer`, `ScrollView`).
 *
 * Implements W3C CSS Overflow Level 3 axis pairing (`VISIBLE`, `HIDDEN`, `CLIP`, `SCROLL`, `AUTO`),
 * lazy `JScrollBar` attachment, scrollbar gutter reservation, padding-box + rounded-corner clipping,
 * unclipped `VISIBLE` child painting & hit-testing, and `MouseWheelEvent` parent chaining.
 */
internal class SwingOverflowScrollSupport(
    private val owner: SwingBaseContainerNativeImpl,
    private val hostPanel: JComponent,
    initialOverflowX: OverflowBehavior = OverflowBehavior.HIDDEN,
    initialOverflowY: OverflowBehavior = OverflowBehavior.HIDDEN
) {
    var overflowX: OverflowBehavior = initialOverflowX
        private set
    var overflowY: OverflowBehavior = initialOverflowY
        private set

    var scrollX: Int = 0
        private set
    var scrollY: Int = 0
        private set

    var scrollWidth: Int = 0
        private set
    var scrollHeight: Int = 0
        private set

    var viewportWidth: Int = 0
        private set
    var viewportHeight: Int = 0
        private set

    private var effectiveViewportWidth: Int = 0
    private var effectiveViewportHeight: Int = 0
    private var paddingBox: Rect = Rect.ZERO
    private var onScrollListener: ((scrollX: Int, scrollY: Int) -> Unit)? = null

    private var verticalBar: JScrollBar? = null
    private var horizontalBar: JScrollBar? = null
    private var verticalBarVisible: Boolean = false
    private var horizontalBarVisible: Boolean = false
    private var isUpdatingScrollBars: Boolean = false
    private var isRepositioningChildren: Boolean = false
    private val boundsLock = Any()
    private val childLogicalBounds = IdentityHashMap<Component, Rect>()

    private val wheelListener = MouseWheelListener { e: MouseWheelEvent ->
        handleMouseWheel(e)
    }

    init {
        syncEffectiveOverflow(initialOverflowX, initialOverflowY)
        hostPanel.addMouseWheelListener(wheelListener)
    }

    fun setOnScrollListener(listener: ((scrollX: Int, scrollY: Int) -> Unit)?) {
        onScrollListener = listener
    }

    fun syncOverflowPolicy(rawX: OverflowBehavior, rawY: OverflowBehavior) {
        val prevX = overflowX
        val prevY = overflowY
        syncEffectiveOverflow(rawX, rawY)
        if (prevX == overflowX && prevY == overflowY) {
            return
        }
        val maxX = maxScrollX()
        val maxY = maxScrollY()
        val nextX = if (canAxisScrollProgrammatically(overflowX)) scrollX.coerceIn(0, maxX) else 0
        val nextY = if (canAxisScrollProgrammatically(overflowY)) scrollY.coerceIn(0, maxY) else 0
        val scrollChanged = nextX != scrollX || nextY != scrollY
        scrollX = nextX
        scrollY = nextY
        updateScrollBarChrome()
        applyChildScrollOffsets()
        if (scrollChanged) {
            onScrollListener?.invoke(scrollX, scrollY)
        }
        hostPanel.invalidate()
        (hostPanel.parent as? JComponent)?.let { parent ->
            if (prevX == OverflowBehavior.VISIBLE || prevY == OverflowBehavior.VISIBLE ||
                overflowX == OverflowBehavior.VISIBLE || overflowY == OverflowBehavior.VISIBLE
            ) {
                parent.repaint()
            }
        }
        hostPanel.repaint()
    }

    private fun syncEffectiveOverflow(rawX: OverflowBehavior, rawY: OverflowBehavior) {
        overflowX = coercePairedAxis(rawX, rawY)
        overflowY = coercePairedAxis(rawY, rawX)
    }

    private fun coercePairedAxis(axis: OverflowBehavior, other: OverflowBehavior): OverflowBehavior {
        if (axis != OverflowBehavior.VISIBLE) return axis
        return when (other) {
            OverflowBehavior.CLIP -> OverflowBehavior.CLIP
            OverflowBehavior.AUTO, OverflowBehavior.SCROLL, OverflowBehavior.HIDDEN -> OverflowBehavior.AUTO
            OverflowBehavior.VISIBLE -> OverflowBehavior.VISIBLE
        }
    }

    fun isVerticalBarVisible(): Boolean = verticalBarVisible
    fun isHorizontalBarVisible(): Boolean = horizontalBarVisible

    fun allowsUnclippedOverflow(): Boolean =
        overflowX == OverflowBehavior.VISIBLE && overflowY == OverflowBehavior.VISIBLE

    fun computeScrollbarGutter(
        availWidth: Int,
        availHeight: Int,
        contentWidth: Int,
        contentHeight: Int
    ): Pair<Int, Int> {
        val barThickness = resolveBarThickness()
        var needV = overflowY == OverflowBehavior.SCROLL ||
            (overflowY == OverflowBehavior.AUTO && availHeight > 0 && contentHeight > availHeight)
        var needH = overflowX == OverflowBehavior.SCROLL ||
            (overflowX == OverflowBehavior.AUTO && availWidth > 0 && contentWidth > availWidth)
        if (needV && !needH && overflowX == OverflowBehavior.AUTO && availWidth > barThickness) {
            if (contentWidth > availWidth - barThickness) {
                needH = true
            }
        }
        if (needH && !needV && overflowY == OverflowBehavior.AUTO && availHeight > barThickness) {
            if (contentHeight > availHeight - barThickness) {
                needV = true
            }
        }
        val vGutter = if (needV) barThickness else 0
        val hGutter = if (needH) barThickness else 0
        return vGutter to hGutter
    }

    fun updateLayoutResult(
        hostWidth: Int,
        hostHeight: Int,
        paddingBox: Rect,
        contentExtentWidth: Int,
        contentExtentHeight: Int,
        logicalBounds: Map<Component, Rect>
    ) {
        this.viewportWidth = hostWidth.coerceAtLeast(0)
        this.viewportHeight = hostHeight.coerceAtLeast(0)
        this.paddingBox = paddingBox

        val barThickness = resolveBarThickness()
        val rawScrollW = max(paddingBox.width, contentExtentWidth)
        val rawScrollH = max(paddingBox.height, contentExtentHeight)
        val needV = overflowY == OverflowBehavior.SCROLL ||
            (overflowY == OverflowBehavior.AUTO && paddingBox.height > 0 && rawScrollH > paddingBox.height)
        val needH = overflowX == OverflowBehavior.SCROLL ||
            (overflowX == OverflowBehavior.AUTO && paddingBox.width > 0 && rawScrollW > paddingBox.width)

        val vGutter = if (needV) barThickness else 0
        val hGutter = if (needH) barThickness else 0
        this.effectiveViewportWidth = (paddingBox.width - vGutter).coerceAtLeast(0)
        this.effectiveViewportHeight = (paddingBox.height - hGutter).coerceAtLeast(0)
        this.scrollWidth = max(effectiveViewportWidth, contentExtentWidth)
        this.scrollHeight = max(effectiveViewportHeight, contentExtentHeight)

        synchronized(boundsLock) {
            childLogicalBounds.clear()
            childLogicalBounds.putAll(logicalBounds)
        }

        val maxX = maxScrollX()
        val maxY = maxScrollY()
        val clampedX = if (canAxisScrollProgrammatically(overflowX)) scrollX.coerceIn(0, maxX) else 0
        val clampedY = if (canAxisScrollProgrammatically(overflowY)) scrollY.coerceIn(0, maxY) else 0
        val changed = clampedX != scrollX || clampedY != scrollY
        scrollX = clampedX
        scrollY = clampedY

        updateScrollBarChrome()
        applyChildScrollOffsets()
        if (changed) {
            onScrollListener?.invoke(scrollX, scrollY)
        }
    }

    fun setScrollPosition(x: Int, y: Int, smooth: Boolean = false) {
        val nextX = if (canAxisScrollProgrammatically(overflowX)) x.coerceIn(0, maxScrollX()) else scrollX
        val nextY = if (canAxisScrollProgrammatically(overflowY)) y.coerceIn(0, maxScrollY()) else scrollY
        if (nextX == scrollX && nextY == scrollY) return
        scrollX = nextX
        scrollY = nextY
        syncScrollBarValuesOnly()
        applyChildScrollOffsets()
        onScrollListener?.invoke(scrollX, scrollY)
        hostPanel.repaint()
    }

    fun scrollToBottom() {
        setScrollPosition(scrollX, maxScrollY(), smooth = false)
    }

    fun hitTestContains(x: Int, y: Int, superContains: Boolean): Boolean {
        if (superContains) return true
        if (!allowsUnclippedOverflow()) return false
        for (i in 0 until hostPanel.componentCount) {
            val child = hostPanel.getComponent(i)
            if (isScrollbarChrome(child) || !child.isVisible) continue
            if (child.contains(x - child.x, y - child.y)) {
                return true
            }
        }
        return false
    }

    fun paintChildrenWithOverflow(
        g: Graphics,
        componentOpacity: Float,
        paintSingleChild: (Graphics, Component) -> Unit
    ) {
        if (componentOpacity <= SwingSurfacePaintUtil.OPACITY_SKIP_THRESHOLD) return
        val contentChildren = ArrayList<Component>(hostPanel.componentCount)
        val chromeChildren = ArrayList<Component>(2)
        for (i in hostPanel.componentCount - 1 downTo 0) {
            val comp = hostPanel.getComponent(i)
            if (!comp.isVisible) continue
            if (isScrollbarChrome(comp)) {
                chromeChildren.add(comp)
            } else {
                contentChildren.add(comp)
            }
        }

        val clipShape = if (!allowsUnclippedOverflow()) buildPaddingClipShape() else null
        val contentGraphics = g.create() as? Graphics2D
        if (contentGraphics != null) {
            try {
                if (clipShape != null) {
                    val existingClip = contentGraphics.clip
                    if (existingClip != null) {
                        val area = Area(existingClip)
                        area.intersect(Area(clipShape))
                        contentGraphics.clip = area
                    } else {
                        contentGraphics.clip = clipShape
                    }
                }
                for (child in contentChildren) {
                    paintChildComponent(contentGraphics, child, paintSingleChild)
                }
            } finally {
                contentGraphics.dispose()
            }
        } else {
            for (child in contentChildren) {
                paintChildComponent(g, child, paintSingleChild)
            }
        }

        for (bar in chromeChildren) {
            val barG = g.create(bar.x, bar.y, bar.width, bar.height)
            try {
                bar.paint(barG)
            } finally {
                barG.dispose()
            }
        }
    }

    private fun paintChildComponent(
        g: Graphics,
        child: Component,
        paintSingleChild: (Graphics, Component) -> Unit
    ) {
        val childImpl = (child as? JComponent)?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY)
            as? SwingBaseContainerNativeImpl
        val childUnclipped = childImpl?.overflowScrollSupport?.allowsUnclippedOverflow() == true
        val cg = if (childUnclipped) {
            g.create()?.also { it.translate(child.x, child.y) }
        } else {
            g.create(child.x, child.y, child.width, child.height)
        }
        if (cg != null) {
            try {
                paintSingleChild(cg, child)
            } finally {
                cg.dispose()
            }
        }
    }

    private fun buildPaddingClipShape(): Shape? {
        val w = hostPanel.width
        val h = hostPanel.height
        if (w <= 0 || h <= 0) return Rectangle(0, 0, 0, 0)
        val box = if (paddingBox.width > 0 || paddingBox.height > 0) {
            paddingBox
        } else {
            Rect(0, 0, w, h)
        }
        val bx = box.x.coerceIn(0, w).toFloat()
        val by = box.y.coerceIn(0, h).toFloat()
        val bw = box.width.coerceIn(0, (w - box.x).coerceAtLeast(0)).toFloat()
        val bh = box.height.coerceIn(0, (h - box.y).coerceAtLeast(0)).toFloat()
        if (bw <= 0f || bh <= 0f) return Rectangle2D.Float(bx, by, 0f, 0f)

        val cornerRadii = owner.currentComputedStyleForSurface()?.borderRadius
            ?: owner.currentComponentStyleForSurface()?.borderRadius
        val fallbackRadius = (hostPanel.getClientProperty("borderRadiusPx") as? Float) ?: 0f
        if (cornerRadii == null && fallbackRadius <= 0f) {
            return Rectangle2D.Float(bx, by, bw, bh)
        }
        val radii = SwingSurfacePaintUtil.resolveClampedCornerRadii(
            radii = cornerRadii,
            fallbackRadiusPx = fallbackRadius,
            widthPx = w.toFloat(),
            heightPx = h.toFloat()
        )
        val inset = max(bx, by)
        val innerRadii = FloatArray(4) { idx -> max(0f, radii[idx] - inset) }
        if (innerRadii.all { it <= 0f }) {
            return Rectangle2D.Float(bx, by, bw, bh)
        }
        return SwingSurfacePaintUtil.buildRoundedRectShape(bx, by, bw, bh, innerRadii)
    }

    private fun handleMouseWheel(e: MouseWheelEvent) {
        if (e.isConsumed || !hostPanel.isEnabled) return
        val canWheelY = canAxisScrollByWheel(overflowY) && maxScrollY() > 0
        val canWheelX = canAxisScrollByWheel(overflowX) && maxScrollX() > 0

        if (canWheelY || canWheelX) {
            val rawDelta = (e.preciseWheelRotation * 40.0).roundToInt().let {
                if (it != 0) it else e.wheelRotation * 40
            }
            if (rawDelta != 0) {
                val horizontalAttempt = e.isShiftDown && canWheelX
                if (horizontalAttempt) {
                    val prev = scrollX
                    val next = (prev + rawDelta).coerceIn(0, maxScrollX())
                    if (next != prev) {
                        setScrollPosition(next, scrollY, smooth = false)
                        e.consume()
                        return
                    }
                } else if (canWheelY) {
                    val prev = scrollY
                    val next = (prev + rawDelta).coerceIn(0, maxScrollY())
                    if (next != prev) {
                        setScrollPosition(scrollX, next, smooth = false)
                        e.consume()
                        return
                    }
                } else if (canWheelX) {
                    val prev = scrollX
                    val next = (prev + rawDelta).coerceIn(0, maxScrollX())
                    if (next != prev) {
                        setScrollPosition(next, scrollY, smooth = false)
                        e.consume()
                        return
                    }
                }
            }
        }
        forwardWheelEventToAncestor(e)
    }

    private fun forwardWheelEventToAncestor(e: MouseWheelEvent) {
        var cur: Container? = hostPanel.parent
        while (cur != null) {
            val hasContainerOverflow = (cur as? JComponent)
                ?.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) is SwingBaseContainerNativeImpl
            if (hasContainerOverflow || cur is JScrollPane) {
                val converted = SwingUtilities.convertMouseEvent(hostPanel, e, cur) as MouseWheelEvent
                cur.dispatchEvent(converted)
                if (converted.isConsumed) {
                    e.consume()
                }
                return
            }
            cur = cur.parent
        }
    }

    private fun updateScrollBarChrome() {
        val w = viewportWidth
        val h = viewportHeight
        val showV = (overflowY == OverflowBehavior.SCROLL) ||
            (overflowY == OverflowBehavior.AUTO && effectiveViewportHeight > 0 && scrollHeight > effectiveViewportHeight)
        val showH = (overflowX == OverflowBehavior.SCROLL) ||
            (overflowX == OverflowBehavior.AUTO && effectiveViewportWidth > 0 && scrollWidth > effectiveViewportWidth)
        verticalBarVisible = showV
        horizontalBarVisible = showH

        val barThickness = resolveBarThickness()
        if (showV) {
            val vBar = ensureVerticalBar()
            val barH = max(0, h - (if (showH) barThickness else 0))
            vBar.isVisible = true
            vBar.isEnabled = scrollHeight > effectiveViewportHeight
            vBar.setBounds((w - barThickness).coerceAtLeast(0), 0, barThickness, barH)
            if (hostPanel.getComponentZOrder(vBar) != 0) {
                setChromeZOrder(vBar, 0)
            }
        } else {
            verticalBar?.isVisible = false
        }

        if (showH) {
            val hBar = ensureHorizontalBar()
            val barW = max(0, w - (if (showV) barThickness else 0))
            hBar.isVisible = true
            hBar.isEnabled = scrollWidth > effectiveViewportWidth
            hBar.setBounds(0, (h - barThickness).coerceAtLeast(0), barW, barThickness)
            val targetZ = if (showV && hostPanel.componentCount > 1) 1 else 0
            if (hostPanel.getComponentZOrder(hBar) != targetZ) {
                setChromeZOrder(hBar, targetZ)
            }
        } else {
            horizontalBar?.isVisible = false
        }

        syncScrollBarValuesOnly()
    }

    private fun setChromeZOrder(bar: JScrollBar, index: Int) {
        val panel = hostPanel as? SwingContainerImpl.SwingLayoutPanel
        if (panel != null) {
            panel.isReorderingZOrder = true
            try {
                hostPanel.setComponentZOrder(bar, min(index, (hostPanel.componentCount - 1).coerceAtLeast(0)))
            } finally {
                panel.isReorderingZOrder = false
            }
        } else {
            hostPanel.setComponentZOrder(bar, min(index, (hostPanel.componentCount - 1).coerceAtLeast(0)))
        }
    }

    private fun syncScrollBarValuesOnly() {
        isUpdatingScrollBars = true
        try {
            verticalBar?.let { vBar ->
                val extent = effectiveViewportHeight.coerceAtLeast(1)
                val maxVal = max(extent, scrollHeight)
                vBar.setValues(scrollY.coerceIn(0, (maxVal - extent).coerceAtLeast(0)), extent, 0, maxVal)
                vBar.unitIncrement = 16
                vBar.blockIncrement = (extent - 16).coerceAtLeast(32)
            }
            horizontalBar?.let { hBar ->
                val extent = effectiveViewportWidth.coerceAtLeast(1)
                val maxVal = max(extent, scrollWidth)
                hBar.setValues(scrollX.coerceIn(0, (maxVal - extent).coerceAtLeast(0)), extent, 0, maxVal)
                hBar.unitIncrement = 16
                hBar.blockIncrement = (extent - 16).coerceAtLeast(32)
            }
        } finally {
            isUpdatingScrollBars = false
        }
    }

    private fun ensureVerticalBar(): JScrollBar {
        verticalBar?.let { existing ->
            if (existing.parent !== hostPanel) {
                addChromeBar(existing)
            }
            return existing
        }
        val bar = JScrollBar(JScrollBar.VERTICAL).apply {
            putClientProperty(SCROLLBAR_CHROME_KEY, true)
            isFocusable = false
            unitIncrement = 16
            addAdjustmentListener(AdjustmentListener { _: AdjustmentEvent ->
                if (isUpdatingScrollBars) return@AdjustmentListener
                if (canAxisScrollProgrammatically(overflowY)) {
                    setScrollPosition(scrollX, value, smooth = false)
                }
            })
        }
        verticalBar = bar
        addChromeBar(bar)
        return bar
    }

    private fun ensureHorizontalBar(): JScrollBar {
        horizontalBar?.let { existing ->
            if (existing.parent !== hostPanel) {
                addChromeBar(existing)
            }
            return existing
        }
        val bar = JScrollBar(JScrollBar.HORIZONTAL).apply {
            putClientProperty(SCROLLBAR_CHROME_KEY, true)
            isFocusable = false
            unitIncrement = 16
            addAdjustmentListener(AdjustmentListener { _: AdjustmentEvent ->
                if (isUpdatingScrollBars) return@AdjustmentListener
                if (canAxisScrollProgrammatically(overflowX)) {
                    setScrollPosition(value, scrollY, smooth = false)
                }
            })
        }
        horizontalBar = bar
        addChromeBar(bar)
        return bar
    }

    private fun addChromeBar(bar: JScrollBar) {
        val panel = hostPanel as? SwingContainerImpl.SwingLayoutPanel
        if (panel != null) {
            panel.isReorderingZOrder = true
            try {
                hostPanel.add(bar, 0)
            } finally {
                panel.isReorderingZOrder = false
            }
        } else {
            hostPanel.add(bar, 0)
        }
    }

    private fun applyChildScrollOffsets() {
        if (isRepositioningChildren) return
        isRepositioningChildren = true
        try {
            val snapshot = synchronized(boundsLock) {
                childLogicalBounds.entries.map { it.key to it.value }
            }
            for ((child, baseRect) in snapshot) {
                if (child.parent !== hostPanel || isScrollbarChrome(child)) continue
                val targetX = baseRect.x - scrollX
                val targetY = baseRect.y - scrollY
                if (child.x != targetX || child.y != targetY || child.width != baseRect.width || child.height != baseRect.height) {
                    child.setBounds(targetX, targetY, baseRect.width, baseRect.height)
                }
                (child as? JComponent)?.let { jc ->
                    (jc.getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl)
                        ?.updateLogicalBoundsFromAwt(targetX, targetY, baseRect.width, baseRect.height)
                }
            }
        } finally {
            isRepositioningChildren = false
        }
    }

    private fun resolveBarThickness(): Int {
        val pref = verticalBar?.preferredSize?.width ?: horizontalBar?.preferredSize?.height ?: 14
        return pref.coerceIn(10, 18)
    }

    private fun maxScrollX(): Int = max(0, scrollWidth - effectiveViewportWidth)
    private fun maxScrollY(): Int = max(0, scrollHeight - effectiveViewportHeight)

    private fun canAxisScrollProgrammatically(axis: OverflowBehavior): Boolean =
        axis == OverflowBehavior.AUTO || axis == OverflowBehavior.SCROLL || axis == OverflowBehavior.HIDDEN

    private fun canAxisScrollByWheel(axis: OverflowBehavior): Boolean =
        axis == OverflowBehavior.AUTO || axis == OverflowBehavior.SCROLL

    companion object {
        const val SCROLLBAR_CHROME_KEY: String = "genericui.overflowScrollbarChrome"

        fun isScrollbarChrome(component: Component?): Boolean =
            (component as? JComponent)?.getClientProperty(SCROLLBAR_CHROME_KEY) == true
    }
}
