package com.nexustools.genericui.swing

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import java.awt.Component
import java.awt.Graphics
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Java Swing `JPanel` implementation of [ContainerNativeImpl] backed by [SwingFlexLayoutManager]
 * and [SwingOverflowScrollSupport].
 *
 * Non-styled [SwingContainerImpl] instances keep intermediate panels non-opaque (`isOpaque = false`)
 * so parent imagery/video and `backdrop-filter` blur composite cleanly, while explicitly styled
 * containers (`Card`, `Alert`, `MdiWindow`, `MdiDesktop`) paint native-theme-compatible surface chrome.
 */
open class SwingContainerImpl : SwingBaseContainerNativeImpl, ContainerNativeImpl<JComponent> {

    private val explicitTagName: String

    constructor(
        classPrefix: String = "container",
        panel: JPanel = SwingLayoutPanel()
    ) : super(panel, classPrefix) {
        this.explicitTagName = ""
        initializeContainer()
    }

    constructor(
        classPrefix: String,
        tagName: String
    ) : super(SwingLayoutPanel(), classPrefix) {
        this.explicitTagName = tagName
        initializeContainer()
    }

    protected constructor(
        classPrefix: String,
        tagName: String,
        panel: JPanel
    ) : super(panel, classPrefix) {
        this.explicitTagName = tagName
        initializeContainer()
    }

    override val componentTagName: String
        get() = explicitTagName

    private fun initializeContainer() {
        nativeWidget.putClientProperty("tagName", explicitTagName)
        if (nativeWidget.layout !is SwingFlexLayoutManager) {
            nativeWidget.layout = SwingFlexLayoutManager(hostNativeImpl = this)
        }
        nativeWidget.putClientProperty(SwingFlexLayoutManager.MANAGED_LAYOUT_INSETS_KEY, true)
        if (this !is SwingStyledContainerImpl) {
            nativeWidget.isOpaque = false
        }
        // Touch overflowScrollSupport so wheel listener & initial overflow policy are active.
        overflowScrollSupport.syncOverflowPolicy(defaultOverflowBehavior(), defaultOverflowBehavior())
        syncSwingAppearance()
    }

    override fun syncSwingAppearance() {
        super.syncSwingAppearance()
        if (this !is SwingStyledContainerImpl) {
            nativeWidget.putClientProperty("backdropBlurPx", null)
            nativeWidget.putClientProperty("backdrop-filter", null)
            nativeWidget.putClientProperty("-webkit-backdrop-filter", null)
            nativeWidget.putClientProperty("backgroundGradient", null)
        }
        if (nativeWidget.layout !is SwingFlexLayoutManager) {
            nativeWidget.layout = SwingFlexLayoutManager(hostNativeImpl = this)
            nativeWidget.putClientProperty(SwingFlexLayoutManager.MANAGED_LAYOUT_INSETS_KEY, true)
        }
    }

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {
        super.addChildNative(childImpl, index)
        (childImpl as? SwingBaseNativeImpl)?.let { swingChild ->
            swingChild.refreshThemeAppearance()
            swingChild.refreshDescendantThemeAppearance()
        }
    }

    internal open class SwingLayoutPanel : JPanel() {
        private val panelLogicalChildren = ArrayList<Component>()
        internal var isReorderingZOrder: Boolean = false

        init {
            isOpaque = false
        }

        internal fun getPanelLogicalChildren(): List<Component> {
            val contentCount = components.count { !SwingOverflowScrollSupport.isScrollbarChrome(it) }
            return if (contentCount == 0) {
                panelLogicalChildren.clear()
                emptyList()
            } else if (panelLogicalChildren.isNotEmpty()) {
                panelLogicalChildren.filter { it.parent === this && !SwingOverflowScrollSupport.isScrollbarChrome(it) }
            } else {
                components.filterNot { SwingOverflowScrollSupport.isScrollbarChrome(it) }
            }
        }

        override fun addImpl(comp: Component, constraints: Any?, index: Int) {
            if (!isReorderingZOrder && !SwingOverflowScrollSupport.isScrollbarChrome(comp)) {
                panelLogicalChildren.remove(comp)
                val targetIdx = if (index < 0 || index >= panelLogicalChildren.size) {
                    panelLogicalChildren.size
                } else {
                    index
                }
                panelLogicalChildren.add(targetIdx, comp)
            }
            super.addImpl(comp, constraints, index)
        }

        override fun remove(index: Int) {
            if (!isReorderingZOrder && index in 0 until componentCount) {
                val comp = getComponent(index)
                if (!SwingOverflowScrollSupport.isScrollbarChrome(comp)) {
                    panelLogicalChildren.remove(comp)
                }
            }
            super.remove(index)
        }

        override fun removeAll() {
            if (!isReorderingZOrder) {
                panelLogicalChildren.clear()
            }
            super.removeAll()
        }

        override fun isOptimizedDrawingEnabled(): Boolean {
            val impl = getClientProperty(CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl ?: return true
            val containerImpl = impl as? SwingBaseContainerNativeImpl
            if (containerImpl != null && (
                    containerImpl.overflowScrollSupport.isVerticalBarVisible() ||
                        containerImpl.overflowScrollSupport.isHorizontalBarVisible()
                    )
            ) {
                return false
            }
            val tag = SwingSurfacePaintUtil.normalizeTag(impl.componentTagName)
            if (tag == "layeredcontainer" || tag == "layered-container" ||
                tag == "mdidesktop" || tag == "mdi-desktop" ||
                SwingSurfacePaintUtil.hasClassToken(impl.componentClassPrefix, impl.getClasses(), "gui-layered-container") ||
                SwingSurfacePaintUtil.hasClassToken(impl.componentClassPrefix, impl.getClasses(), "mdi-desktop-surface")
            ) {
                return false
            }
            return componentCount <= 1
        }

        override fun contains(x: Int, y: Int): Boolean {
            val impl = getClientProperty(CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl ?: return super.contains(x, y)
            val baseContains = if (impl is SwingBaseContainerNativeImpl) {
                impl.overflowScrollSupport.hitTestContains(x, y, super.contains(x, y))
            } else {
                super.contains(x, y)
            }
            return impl.hitTestContains(this, x, y, baseContains)
        }

        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            val impl = getClientProperty(CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl ?: return
            if (impl is SwingStyledContainerImpl) return
            if (!SwingSurfacePaintUtil.shouldPaintSystemSurfaceChrome(
                    nativeImpl = impl,
                    tagName = impl.componentTagName,
                    classPrefix = impl.componentClassPrefix,
                    classes = impl.getClasses()
                )
            ) {
                return
            }
            val isDark = SwingSurfacePaintUtil.isDarkThemeForComponent(this)
            val spec = SwingSurfacePaintUtil.resolveEffectiveSurfaceSpec(
                nativeImpl = impl,
                tagName = impl.componentTagName,
                classPrefix = impl.componentClassPrefix,
                classes = impl.getClasses(),
                explicitSpec = null,
                isDark = isDark
            ) ?: return
            val rawOpacity = getClientProperty("opacity") as? Float
            val op = (rawOpacity ?: spec.opacity ?: 1f).coerceIn(0f, 1f)
            SwingSurfacePaintUtil.withComponentTransform(this, g) { tg ->
                SwingSurfacePaintUtil.paintStyledSurface(
                    g = tg,
                    width = width,
                    height = height,
                    spec = spec.copy(opacity = null),
                    isFocused = hasFocus(),
                    componentOpacity = op
                )
            }
        }

        override fun paintChildren(g: Graphics) {
            SwingSurfacePaintUtil.withComponentTransform(this, g) { tg ->
                val componentOpacity = ((getClientProperty("opacity") as? Float) ?: 1f).coerceIn(0f, 1f)
                if (componentOpacity <= SwingSurfacePaintUtil.OPACITY_SKIP_THRESHOLD) return@withComponentTransform
                val containerImpl = getClientProperty(CLIENT_PROPERTY_KEY) as? SwingBaseContainerNativeImpl
                if (containerImpl != null) {
                    if (componentOpacity >= 0.999f || componentCount == 0) {
                        containerImpl.overflowScrollSupport.paintChildrenWithOverflow(tg, componentOpacity) { cg, child ->
                            child.paint(cg)
                        }
                        return@withComponentTransform
                    }
                    SwingSurfacePaintUtil.paintChildrenWithOpacity(this, tg, componentOpacity) { childG ->
                        containerImpl.overflowScrollSupport.paintChildrenWithOverflow(childG, 1f) { cg, child ->
                            child.paint(cg)
                        }
                    }
                } else {
                    if (componentOpacity >= 0.999f || componentCount == 0) {
                        super.paintChildren(tg)
                        return@withComponentTransform
                    }
                    SwingSurfacePaintUtil.paintChildrenWithOpacity(this, tg, componentOpacity) { childG ->
                        super.paintChildren(childG)
                    }
                }
            }
        }
    }
}
