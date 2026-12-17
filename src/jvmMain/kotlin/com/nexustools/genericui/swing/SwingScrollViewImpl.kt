package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import javax.swing.JComponent

/**
 * Java Swing [ScrollViewNativeImpl] delegating layout and dynamic scrollbars to
 * [SwingContainerImpl] and [SwingOverflowScrollSupport] with default `OverflowBehavior.AUTO`.
 */
internal class SwingScrollViewImpl : SwingContainerImpl(
    classPrefix = "overflow-auto",
    tagName = "genericui:scrollview"
), ScrollViewNativeImpl<JComponent> {

    private val scrollContentLayout = SwingFlexLayoutManager(
        hostNativeImpl = this,
        defaultDisplay = CssDisplay.BLOCK
    )

    init {
        nativeWidget.layout = scrollContentLayout
        nativeWidget.putClientProperty(SwingFlexLayoutManager.MANAGED_LAYOUT_INSETS_KEY, true)
        overflowScrollSupport.syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.AUTO)
        syncSwingAppearance()
    }

    override fun defaultOverflowBehavior(): OverflowBehavior = OverflowBehavior.AUTO

    override fun syncSwingAppearance() {
        super.syncSwingAppearance()
        if (nativeWidget.layout !is SwingFlexLayoutManager) {
            nativeWidget.layout = scrollContentLayout
            nativeWidget.putClientProperty(SwingFlexLayoutManager.MANAGED_LAYOUT_INSETS_KEY, true)
        }
    }

    internal fun measurePreferredScrollSize(availableWidthPx: Int, availableHeightPx: Int): Size {
        val explicitW = getExplicitWidthPx()?.takeIf { it > 0 }
        val explicitH = getExplicitHeightPx()?.takeIf { it > 0 }
        val w = explicitW ?: availableWidthPx.coerceAtLeast(1)
        val ox = overflowScrollSupport.overflowX
        val horizontalAllowed = ox == OverflowBehavior.AUTO || ox == OverflowBehavior.SCROLL
        val pref = scrollContentLayout.measurePreferredSize(
            parent = nativeWidget,
            availableWidthPx = w,
            availableHeightPx = availableHeightPx,
            shrinkWrapWidth = (explicitW == null && horizontalAllowed)
        )
        return Size(
            width = explicitW ?: pref.width.coerceAtLeast(1),
            height = explicitH ?: pref.height.coerceAtLeast(1)
        )
    }

    override fun scrollTo(x: Int, y: Int) {
        overflowScrollSupport.setScrollPosition(x, y, smooth = false)
    }

    override fun scrollToBottom() {
        overflowScrollSupport.scrollToBottom()
    }
}
