package com.nexustools.genericui.desktop.widget

import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.style.DesktopStyledWidgetDelegate
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.policy.AestheticStylePolicy

/**
 * Shared desktop base implementation of [StyledContainerNativeImpl] across `:windows`, `:macos`, `:gtk`, and `:kde`.
 */
open class DesktopStyledContainerNativeImpl<out W : DesktopNativeWidget>(
    nativeWidget: W,
    classPrefix: String = "styled-container",
    tagName: String = "div"
) : DesktopContainerNativeImpl<W>(nativeWidget, classPrefix, tagName), StyledContainerNativeImpl<W> {

    private var delegateInitialized: Boolean = false

    private val isBootstrapSpecificNonControl: Boolean =
        AestheticStylePolicy.isBootstrapSpecificNonControlTagOrPrefix(tagName, classPrefix)

    override fun defaultOverflowBehavior(): OverflowBehavior =
        if (tagName.equals("genericui:styled-slider", ignoreCase = true) ||
            componentClassPrefix.equals("styled-slider", ignoreCase = true)
        ) {
            OverflowBehavior.VISIBLE
        } else {
            super.defaultOverflowBehavior()
        }

    private val styledDelegate = DesktopStyledWidgetDelegate(
        owner = this,
        visualsAttributeKey = "styledContainerVisuals",
        allowsBootstrapTypeTint = isBootstrapSpecificNonControl,
        onOpacitySynced = { op -> applyResolvedOpacity(op, notifyTree = false) },
        onStyleSynced = { notifyStyleSyncedIfReady() }
    )

    init {
        nativeWidget.attributes["componentRole"] = "styled-container"
        nativeWidget.attributes["useSystemControlAppearance"] = "false"
        delegateInitialized = true
    }

    override fun onSyncStyledDelegateAfterBaseStyleUpdate() {
        if (delegateInitialized) {
            styledDelegate.invalidate()
            styledDelegate.syncToWidget(notifyHost = false)
        }
    }

    protected fun syncResolvedVisualsToWidget(visualOnly: Boolean = false) {
        styledDelegate.syncToWidget(visualOnly = visualOnly)
    }

    override fun setStyledVisuals(visuals: StyledVisualSpec) {
        if (styledDelegate.getBaseVisuals() == visuals && nativeWidget.attributes["styledVisuals"] == visuals) return
        styledDelegate.setBaseVisuals(visuals)
    }

    override fun acceptsAestheticSkinStyles(): Boolean = true

    override fun acceptsTypographyStyles(): Boolean = true

    override fun acceptsBootstrapSemanticColors(): Boolean =
        isHostedInCustomStyleEngine() || isBootstrapSpecificNonControl

    override fun getStyledVisuals(): StyledVisualSpec = styledDelegate.resolveBaseVisuals()

    override fun setAttribute(name: String, value: String?) {
        super<DesktopContainerNativeImpl>.setAttribute(name, value)
        applyDesktopStyledFilterAttribute(
            name = name,
            value = value,
            getBase = { styledDelegate.getBaseVisuals() },
            setBase = { setStyledVisuals(it) }
        )
    }
}
