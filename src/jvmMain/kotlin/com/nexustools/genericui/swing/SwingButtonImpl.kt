package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.RgbaColor
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.image.BufferedImage
import javax.swing.JButton
import javax.swing.JComponent
import kotlinx.coroutines.Job

/**
 * Java Swing `JButton` implementation of [ButtonNativeImpl].
 *
 * - When [BootstrapType] is [BootstrapType.NONE] (or `null`) and not a [SwingStyledButtonImpl],
 *   renders the 100% unmodified Swing system Look-And-Feel `JButton` (`isContentAreaFilled = true`,
 *   `isBorderPainted = true`, default UI delegate).
 * - When [BootstrapType] is non-`NONE` and not a [SwingStyledButtonImpl], renders the native Swing
 *   `JButton` with empty text (`""`) and no icon into an offscreen [BufferedImage], color-tints the
 *   offscreen ARGB pixels using [BootstrapColorPalette.resolveColor] from the active `ThemeConfig`
 *   while preserving native button bevels, borders, and hover/pressed/disabled shading, draws the
 *   tinted [BufferedImage] onto `Graphics2D`, and draws contrasting text and icon on top afterward.
 */
internal open class SwingButtonImpl(
    classPrefix: String = "btn",
    button: JButton = SwingControlTintRenderUtil.createNativeOrTintedButton()
) : SwingBaseNativeImpl(button, classPrefix), ButtonNativeImpl<JComponent> {
    override val nativeWidget: JButton get() = super.nativeWidget as JButton
    private var iconVal: String? = null
    private var iconResIdVal: ResourceID? = null
    private var tintImageToThemeVal: Boolean = true
    private var activeIconLoadJob: Job? = null
    private var iconLoadGeneration: Int = 0
    private var focusedStateVal: Boolean = false

    init {
        nativeWidget.addActionListener {
            onClickListener?.invoke()
        }
        if (this !is SwingStyledButtonImpl) {
            nativeWidget.addFocusListener(object : FocusAdapter() {
                override fun focusGained(e: FocusEvent?) {
                    val effective = isEnabled() && isEffectivelyFocusableInSwing()
                    focusedStateVal = effective
                    if (!effective) {
                        clearAwtFocusOnEdtIfOwner(nativeWidget)
                    }
                }

                override fun focusLost(e: FocusEvent?) {
                    focusedStateVal = false
                }
            })
        }
        syncSwingAppearance()
    }

    override fun setFocusedState(focused: Boolean) {
        val effective = focused && isEnabled() && isEffectivelyFocusableInSwing()
        focusedStateVal = effective
        if (effective) {
            requestAwtFocusOnEdt(nativeWidget)
        } else {
            clearAwtFocusOnEdtIfOwner(nativeWidget)
        }
    }

    override fun isFocusedState(): Boolean = focusedStateVal || nativeWidget.isFocusOwner

    override fun syncSwingAppearance() {
        super.syncSwingAppearance()
        if (this !is SwingStyledButtonImpl) {
            nativeWidget.putClientProperty("backdropBlurPx", null)
            nativeWidget.putClientProperty("backdrop-filter", null)
            nativeWidget.putClientProperty("-webkit-backdrop-filter", null)
            nativeWidget.putClientProperty("backgroundGradient", null)
            val bType = getBootstrapTypeInternal() ?: BootstrapType.NONE
            nativeWidget.isContentAreaFilled = true
            nativeWidget.isBorderPainted = true
            nativeWidget.putClientProperty("bootstrapType", bType)
            nativeWidget.putClientProperty("bootstrapOutline", isBootstrapOutlineInternal())
            nativeWidget.putClientProperty("activeThemeConfig", BootstrapColorPalette.activeThemeConfig)
            if (iconResIdVal != null || (!iconVal.isNullOrBlank() && SwingControlTintRenderUtil.looksLikeImageOrVectorSpec(iconVal!!))) {
                reloadSwingButtonIcon()
            }
            nativeWidget.repaint()
        }
    }

    /**
     * Renders the empty-text tinted offscreen [BufferedImage] sprite for this button when
     * [getBootstrapTypeInternal] is non-`NONE`, or the unmodified native `JButton` surface when `NONE`.
     */
    fun renderOffscreenButtonSprite(
        width: Int = nativeWidget.width.takeIf { it > 0 } ?: 120,
        height: Int = nativeWidget.height.takeIf { it > 0 } ?: 36,
        includeTextOverlay: Boolean = true
    ): BufferedImage = SwingControlTintRenderUtil.renderButtonOffscreenSprite(
        button = nativeWidget,
        width = width,
        height = height,
        type = getBootstrapTypeInternal() ?: BootstrapType.NONE,
        outline = isBootstrapOutlineInternal(),
        allowTinted = this !is SwingStyledButtonImpl,
        includeTextOverlay = includeTextOverlay
    )

    override fun setText(text: String) {
        nativeWidget.text = text
        applyResolvedTypographyFont()
        nativeWidget.repaint()
    }

    override fun getText(): String = nativeWidget.text ?: ""

    override fun setIcon(icon: String?) {
        iconResIdVal = null
        iconVal = icon
        nativeWidget.putClientProperty("iconResourceId", null)
        nativeWidget.putClientProperty("icon", icon)
        reloadSwingButtonIcon()
        nativeWidget.repaint()
    }

    override fun setIconResource(resId: ResourceID?) {
        iconResIdVal = resId
        val resolved = resId?.let { ResourceResolver.getUrl(it).takeIf { u -> u.isNotBlank() } }
        iconVal = resolved
        nativeWidget.putClientProperty("iconResourceId", resId)
        nativeWidget.putClientProperty("icon", resolved)
        reloadSwingButtonIcon()
        nativeWidget.repaint()
    }

    override fun setTintImageToTheme(tintToTheme: Boolean) {
        tintImageToThemeVal = tintToTheme
        reloadSwingButtonIcon()
        nativeWidget.repaint()
    }

    override fun getIcon(): String? = iconVal

    override fun isIconOnly(): Boolean =
        (iconResIdVal != null || !iconVal.isNullOrBlank()) && getText().isBlank()

    private fun resolveButtonIconTintRgba(isDark: Boolean): RgbaColor? {
        if (!tintImageToThemeVal) return null
        val bType = getBootstrapTypeInternal()?.takeIf { it != BootstrapType.NONE }
        if (bType != null) {
            return SwingControlTintRenderUtil.resolveButtonForeground(
                type = bType,
                outline = isBootstrapOutlineInternal(),
                isDark = isDark
            )
        }
        val fg = nativeWidget.foreground
        return if (fg != null) RgbaColor(fg.red, fg.green, fg.blue, fg.alpha) else null
    }

    private fun reloadSwingButtonIcon() {
        activeIconLoadJob?.cancel()
        activeIconLoadJob = null
        val gen = ++iconLoadGeneration
        val resId = iconResIdVal
        val rawIcon = iconVal?.trim().orEmpty()
        if (resId == null && (rawIcon.isEmpty() || !SwingControlTintRenderUtil.looksLikeImageOrVectorSpec(rawIcon))) {
            nativeWidget.icon = null
            return
        }
        val isDark = SwingControlTintRenderUtil.resolveIsDark(nativeWidget)
        val tintRgba = resolveButtonIconTintRgba(isDark)
        val onLoaded: (javax.swing.ImageIcon) -> Unit = { icon ->
            if (gen == iconLoadGeneration && !isDisposed) {
                nativeWidget.icon = icon
                nativeWidget.revalidate()
                nativeWidget.repaint()
            }
        }
        activeIconLoadJob = if (resId != null) {
            SwingControlTintRenderUtil.loadScaledIconResourceAsync(
                resId = resId,
                targetSizePx = 16,
                tintToTheme = tintImageToThemeVal,
                tintColor = tintRgba,
                isDarkTheme = isDark,
                onLoaded = onLoaded
            )
        } else {
            SwingControlTintRenderUtil.loadScaledIconAsync(
                iconSpec = rawIcon,
                targetSizePx = 16,
                tintToTheme = tintImageToThemeVal,
                tintColor = tintRgba,
                isDarkTheme = isDark,
                onLoaded = onLoaded
            )
        }
    }

    override fun dispose() {
        activeIconLoadJob?.cancel()
        activeIconLoadJob = null
        super.dispose()
    }
}
