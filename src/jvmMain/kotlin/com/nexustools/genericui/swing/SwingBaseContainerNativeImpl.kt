package com.nexustools.genericui.swing

import com.nexustools.genericui.core.AbstractContainerNativeImpl
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.transition.ContainerAnimationFrameState
import java.awt.Component
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Base [AbstractContainerNativeImpl] for the `:swing` backend.
 */
open class SwingBaseContainerNativeImpl(
    component: JComponent = JPanel(),
    componentClassPrefix: String = ""
) : SwingBaseNativeImpl(component, componentClassPrefix), AbstractContainerNativeImpl<JComponent> {

    private val logicalChildrenList = ArrayList<Component>()

    internal val overflowScrollSupport: SwingOverflowScrollSupport by lazy {
        SwingOverflowScrollSupport(
            owner = this,
            hostPanel = nativeWidget,
            initialOverflowX = defaultOverflowBehavior(),
            initialOverflowY = defaultOverflowBehavior()
        )
    }

    var animatedBuffer: ImageBuffer? = null
        private set
    var animatedFrameState: ContainerAnimationFrameState? = null
        private set

    protected open fun defaultOverflowBehavior(): OverflowBehavior = OverflowBehavior.HIDDEN

    private fun syncOverflowPolicyFromStyles() {
        val defaultOv = defaultOverflowBehavior()
        val comp = rawLayoutComponentStyle
        val compX = comp?.overflowX ?: comp?.overflow
        val compY = comp?.overflowY ?: comp?.overflow
        val bootOv = lastBootstrap?.overflow ?: styleSnapshot.overflow
        val sheet = rawLayoutComputedStyle
        val sheetX = sheet?.overflowX ?: sheet?.overflow
        val sheetY = sheet?.overflowY ?: sheet?.overflow
        val rawX = compX ?: bootOv ?: sheetX ?: defaultOv
        val rawY = compY ?: bootOv ?: sheetY ?: defaultOv
        val paired = (sheet ?: ComputedStyle.EMPTY)
            .copy(overflow = null, overflowX = rawX, overflowY = rawY)
            .resolveEffectiveOverflowAxes(defaultOv)
        overflowScrollSupport.syncOverflowPolicy(paired.first, paired.second)
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super<SwingBaseNativeImpl>.applyComponentStyle(style)
        syncOverflowPolicyFromStyles()
    }

    override fun applyComponentBootstrap(bootstrap: ComponentBootstrap) {
        super<SwingBaseNativeImpl>.applyComponentBootstrap(bootstrap)
        syncOverflowPolicyFromStyles()
    }

    override fun applyComputedStyle(style: ComputedStyle) {
        super.applyComputedStyle(style)
        syncOverflowPolicyFromStyles()
    }

    internal fun getLogicalChildComponents(): List<Component> =
        if (logicalChildrenList.isNotEmpty() || nativeWidget.componentCount == 0) {
            logicalChildrenList.toList()
        } else {
            nativeWidget.components.filterNot { SwingOverflowScrollSupport.isScrollbarChrome(it) }
        }

    override fun syncOverflowPolicy(overflowX: OverflowBehavior, overflowY: OverflowBehavior) {
        overflowScrollSupport.syncOverflowPolicy(overflowX, overflowY)
    }

    override fun setScrollPosition(x: Int, y: Int, smooth: Boolean) {
        overflowScrollSupport.setScrollPosition(x, y, smooth)
    }

    override fun getScrollX(): Int = overflowScrollSupport.scrollX

    override fun getScrollY(): Int = overflowScrollSupport.scrollY

    override fun getScrollWidth(): Int = overflowScrollSupport.scrollWidth

    override fun getScrollHeight(): Int = overflowScrollSupport.scrollHeight

    override fun setOnScroll(listener: ((scrollX: Int, scrollY: Int) -> Unit)?) {
        overflowScrollSupport.setOnScrollListener(listener)
    }

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {
        val childComp = childImpl.nativeWidget as? JComponent ?: return
        logicalChildrenList.remove(childComp)
        val insertIdx = if (index < 0 || index >= logicalChildrenList.size) {
            logicalChildrenList.size
        } else {
            index
        }
        logicalChildrenList.add(insertIdx, childComp)

        if (childComp.parent === nativeWidget) {
            nativeWidget.remove(childComp)
        }
        val chromeCount = nativeWidget.components.count { SwingOverflowScrollSupport.isScrollbarChrome(it) }
        val nonChromeCount = (nativeWidget.componentCount - chromeCount).coerceAtLeast(0)
        if (index < 0 || index >= nonChromeCount) {
            nativeWidget.add(childComp, chromeCount + nonChromeCount)
        } else {
            nativeWidget.add(childComp, chromeCount + index)
        }
        (childImpl as? SwingBaseNativeImpl)?.refreshThemeAppearance()
        if (!isEffectivelyFocusableInSwing()) {
            applyAwtFocusableRecursive(childComp, false)
        }
        invalidateLayoutHierarchy()
        nativeWidget.repaint()
    }

    override fun removeChildNative(childImpl: NativeImpl<*>) {
        val childComp = childImpl.nativeWidget as? JComponent ?: return
        logicalChildrenList.remove(childComp)
        nativeWidget.remove(childComp)
        invalidateLayoutHierarchy()
        nativeWidget.repaint()
    }

    override fun clearChildrenNative() {
        logicalChildrenList.clear()
        val toRemove = nativeWidget.components.filterNot { SwingOverflowScrollSupport.isScrollbarChrome(it) }
        for (c in toRemove) {
            nativeWidget.remove(c)
        }
        invalidateLayoutHierarchy()
        nativeWidget.repaint()
    }

    override fun enableHardwareLayerCache(enabled: Boolean) {
        nativeWidget.isDoubleBuffered = true
    }

    override fun presentAnimatedBuffer(buffer: ImageBuffer, frameState: ContainerAnimationFrameState) {
        animatedBuffer = buffer
        animatedFrameState = frameState
        setOpacityInternal(frameState.opacity)
        nativeWidget.repaint()
    }

    override fun releaseAnimatedBuffer() {
        animatedBuffer = null
        animatedFrameState = null
        nativeWidget.repaint()
    }
}
