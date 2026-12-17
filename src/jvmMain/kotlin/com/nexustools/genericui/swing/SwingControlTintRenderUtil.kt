package com.nexustools.genericui.swing

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.MonocolorImageRecolorProcessor
import com.nexustools.genericui.jvm.JvmControlTintPixelUtil
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.style.theme.ThemeConfig
import java.io.File
import kotlinx.coroutines.Job
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.swing.Icon
import javax.swing.ImageIcon
import javax.swing.JButton
import javax.swing.SwingUtilities

/**
 * Utility for rendering native Swing Look-And-Feel controls (`JButton`) and applying
 * empty-text offscreen native sprite capture + [JvmControlTintPixelUtil] pixel tinting
 * + contrasting text/icon overlay when `BootstrapType != BootstrapType.NONE`.
 */
internal object SwingControlTintRenderUtil {

    fun createNativeOrTintedButton(): JButton = object : JButton() {
        private var paintingOffscreenNativeSprite: Boolean = false

        override fun getText(): String =
            if (paintingOffscreenNativeSprite) "" else super.getText()

        override fun getIcon(): Icon? =
            if (paintingOffscreenNativeSprite) null else super.getIcon()

        override fun isContentAreaFilled(): Boolean =
            if (paintingOffscreenNativeSprite) true else super.isContentAreaFilled()

        override fun isBorderPainted(): Boolean =
            if (paintingOffscreenNativeSprite) true else super.isBorderPainted()

        override fun contains(x: Int, y: Int): Boolean {
            val impl = getClientProperty(SwingBaseNativeImpl.CLIENT_PROPERTY_KEY) as? SwingBaseNativeImpl ?: return super.contains(x, y)
            return impl.hitTestContains(this, x, y, super.contains(x, y))
        }

        override fun paintComponent(g: Graphics) {
            if (paintingOffscreenNativeSprite) {
                super.paintComponent(g)
                return
            }

            val componentOpacity = ((getClientProperty("opacity") as? Float) ?: 1f).coerceIn(0f, 1f)
            if (componentOpacity <= SwingSurfacePaintUtil.OPACITY_SKIP_THRESHOLD) return

            val type = (getClientProperty("bootstrapType") as? BootstrapType)
                ?.takeIf { it != BootstrapType.NONE }

            if (type == null) {
                if (!isContentAreaFilled) isContentAreaFilled = true
                if (!isBorderPainted) isBorderPainted = true
                if (componentOpacity < 0.999f) {
                    val alphaG2 = g.create() as? Graphics2D
                    if (alphaG2 != null) {
                        try {
                            alphaG2.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, componentOpacity)
                            super.paintComponent(alphaG2)
                        } finally {
                            alphaG2.dispose()
                        }
                        return
                    }
                }
                super.paintComponent(g)
                return
            }

            val w = width.coerceAtLeast(1)
            val h = height.coerceAtLeast(1)
            val isDark = resolveIsDark(this)
            val outline = (getClientProperty("bootstrapOutline") as? Boolean) ?: false
            val hovered = model?.isRollover == true
            val pressed = (model?.isArmed == true && model?.isPressed == true) || model?.isSelected == true
            val disabled = !isEnabled

            val offscreen = renderEmptyTextTintedButtonSprite(
                button = this,
                width = w,
                height = h,
                type = type,
                outline = outline,
                isDark = isDark,
                hovered = hovered,
                pressed = pressed,
                disabled = disabled,
                paintEmptyNativeDelegate = { emptyG2 ->
                    paintingOffscreenNativeSprite = true
                    try {
                        super.paintComponent(emptyG2)
                    } finally {
                        paintingOffscreenNativeSprite = false
                    }
                }
            )
            putClientProperty("lastTintedSprite", offscreen)

            val g2 = g.create() as Graphics2D
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                if (componentOpacity < 0.999f) {
                    g2.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, componentOpacity)
                }

                g2.drawImage(offscreen, 0, 0, null)

                val fgRgba = resolveButtonForeground(
                    type = type,
                    outline = outline,
                    isDark = isDark,
                    hovered = hovered,
                    pressed = pressed
                )
                drawContrastingTextAndIconOverlay(
                    g2 = g2,
                    button = this,
                    width = w,
                    height = h,
                    fgColor = toAwtColor(fgRgba, disabled),
                    pressed = pressed
                )
            } finally {
                g2.dispose()
            }
        }
    }

    fun renderEmptyTextTintedButtonSprite(
        button: JButton,
        width: Int,
        height: Int,
        type: BootstrapType,
        outline: Boolean,
        isDark: Boolean,
        hovered: Boolean = button.model?.isRollover == true,
        pressed: Boolean = (button.model?.isArmed == true && button.model?.isPressed == true),
        disabled: Boolean = !button.isEnabled,
        themeConfig: ThemeConfig = BootstrapColorPalette.activeThemeConfig,
        paintEmptyNativeDelegate: ((Graphics2D) -> Unit)? = null
    ): BufferedImage {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val offscreen = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)

        val offG2 = offscreen.createGraphics()
        try {
            offG2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            if (paintEmptyNativeDelegate != null) {
                paintEmptyNativeDelegate(offG2)
            } else {
                val proxy = JButton().apply {
                    isEnabled = button.isEnabled
                    font = button.font
                    margin = button.margin
                    isContentAreaFilled = true
                    isBorderPainted = true
                    model.isRollover = hovered
                    model.isArmed = pressed
                    model.isPressed = pressed
                    model.isSelected = button.model?.isSelected == true
                    setSize(w, h)
                }
                proxy.ui?.update(offG2, proxy)
            }
        } finally {
            offG2.dispose()
        }

        val pixels = IntArray(w * h)
        offscreen.getRGB(0, 0, w, h, pixels, 0, w)

        val tintColor = BootstrapColorPalette.resolveColor(type, isDark, themeConfig)
        tintNativeControlPixels(
            pixels = pixels,
            width = w,
            height = h,
            tint = tintColor,
            outlineMode = outline,
            hovered = hovered,
            pressed = pressed,
            disabled = disabled,
            isLink = (type == BootstrapType.LINK),
            darkMode = isDark
        )
        offscreen.setRGB(0, 0, w, h, pixels, 0, w)
        return offscreen
    }

    fun resolveButtonForeground(
        type: BootstrapType,
        outline: Boolean,
        isDark: Boolean,
        hovered: Boolean = false,
        pressed: Boolean = false,
        themeConfig: ThemeConfig = BootstrapColorPalette.activeThemeConfig
    ): RgbaColor = JvmControlTintPixelUtil.resolveContrastingForeground(
        type = type,
        darkMode = isDark,
        outline = outline,
        hovered = hovered,
        pressed = pressed,
        themeConfig = themeConfig
    )

    fun tintNativeControlPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        tint: RgbaColor,
        outlineMode: Boolean = false,
        hovered: Boolean = false,
        pressed: Boolean = false,
        disabled: Boolean = false,
        isLink: Boolean = false,
        darkMode: Boolean = false
    ) {
        JvmControlTintPixelUtil.tintNativeControlPixels(
            pixels = pixels,
            width = width,
            height = height,
            tint = tint,
            outline = outlineMode,
            hovered = hovered,
            pressed = pressed,
            disabled = disabled,
            isLink = isLink,
            darkMode = darkMode
        )
    }

    internal fun looksLikeImageOrVectorSpec(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.contains("://") || trimmed.contains('/') || trimmed.contains('\\') || trimmed.startsWith("jar:", ignoreCase = true)) {
            return true
        }
        if (trimmed.startsWith("<svg", ignoreCase = true) || trimmed.startsWith("data:", ignoreCase = true)) return true
        val lower = trimmed.substringBefore('?').substringBefore('#').lowercase()
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".gif") || lower.endsWith(".webp") || lower.endsWith(".bmp") ||
            lower.endsWith(".ico") || lower.endsWith(".svg")
        ) {
            return true
        }
        if (Resources.getDrawable(trimmed) != null) return true
        return File(trimmed).isFile
    }

    internal fun drawContrastingTextAndIconOverlay(
        g2: Graphics2D,
        button: JButton,
        width: Int,
        height: Int,
        fgColor: Color,
        pressed: Boolean
    ) {
        val rawText = button.text.orEmpty()
        val hasResId = button.getClientProperty("iconResourceId") != null
        val iconStr = (button.getClientProperty("icon") as? String)?.takeIf { it.isNotBlank() }
        val displayLabel = when {
            !hasResId && iconStr != null && !looksLikeImageOrVectorSpec(iconStr) -> {
                if (rawText.isNotEmpty()) "$iconStr $rawText" else iconStr
            }
            else -> rawText
        }

        if (displayLabel.isEmpty() && button.icon == null) return

        g2.font = button.font
        g2.color = fgColor
        val fm = g2.fontMetrics
        val textW = fm.stringWidth(displayLabel)
        val iconObj = button.icon
        val iconW = iconObj?.iconWidth ?: 0
        val gap = if (iconObj != null && displayLabel.isNotEmpty()) button.iconTextGap else 0
        val totalW = iconW + gap + textW
        var startX = ((width - totalW) / 2).coerceAtLeast(2)
        val shiftY = if (pressed) 1 else 0

        if (iconObj != null) {
            val iconY = ((height - iconObj.iconHeight) / 2) + shiftY
            iconObj.paintIcon(button, g2, startX, iconY)
            startX += iconW + gap
        }

        if (displayLabel.isNotEmpty()) {
            val baselineY = ((height - fm.height) / 2) + fm.ascent + shiftY
            g2.drawString(displayLabel, startX, baselineY)
        }
    }

    internal fun toAwtColor(c: RgbaColor, disabled: Boolean): Color {
        val alpha = if (disabled) (c.a * 165 / 255).coerceIn(0, 255) else c.a.coerceIn(0, 255)
        return Color(c.r.coerceIn(0, 255), c.g.coerceIn(0, 255), c.b.coerceIn(0, 255), alpha)
    }

    internal fun resolveIsDark(component: JButton): Boolean {
        val prop = component.getClientProperty("effectiveThemeMode") as? ThemeMode
        if (prop != null) return prop == ThemeMode.DARK
        val effective = Application.current?.getResolvedTheme() ?: SystemThemeDetector.detectSystemTheme()
        return effective == ThemeMode.DARK
    }

    internal fun imageBufferToBufferedImage(
        buffer: ImageBuffer,
        imageType: Int = BufferedImage.TYPE_INT_ARGB
    ): BufferedImage {
        val w = buffer.width.coerceAtLeast(1)
        val h = buffer.height.coerceAtLeast(1)
        val out = BufferedImage(w, h, imageType)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = buffer.getPixel(x, y)
                val argb = ((c.a and 0xFF) shl 24) or
                    ((c.r and 0xFF) shl 16) or
                    ((c.g and 0xFF) shl 8) or
                    (c.b and 0xFF)
                out.setRGB(x, y, argb)
            }
        }
        return out
    }

    internal fun loadScaledIconAsync(
        iconSpec: String,
        targetSizePx: Int,
        onLoaded: (ImageIcon) -> Unit
    ): Job? = loadScaledIconAsync(
        iconSpec = iconSpec,
        targetSizePx = targetSizePx,
        tintToTheme = false,
        tintColor = null,
        isDarkTheme = false,
        onLoaded = onLoaded
    )

    internal fun loadScaledIconAsync(
        iconSpec: String,
        targetSizePx: Int,
        tintToTheme: Boolean,
        tintColor: RgbaColor?,
        isDarkTheme: Boolean,
        onLoaded: (ImageIcon) -> Unit
    ): Job? {
        val trimmed = iconSpec.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("memory://", ignoreCase = true)) {
            ImageLoader.resolveMemoryBuffer(trimmed)?.let { buf ->
                onLoaded(finalizeBufferToIcon(buf, targetSizePx, tintToTheme, tintColor, isDarkTheme))
                return null
            }
        }
        return launchScaledIconLoad(
            source = ImageSource.fromUrl(trimmed),
            targetSizePx = targetSizePx,
            tintToTheme = tintToTheme,
            tintColor = tintColor,
            isDarkTheme = isDarkTheme,
            onLoaded = onLoaded
        )
    }

    internal fun loadScaledIconResourceAsync(
        resId: ResourceID,
        targetSizePx: Int,
        tintToTheme: Boolean,
        tintColor: RgbaColor?,
        isDarkTheme: Boolean,
        onLoaded: (ImageIcon) -> Unit
    ): Job? = launchScaledIconLoad(
        source = ImageSource.fromResource(resId),
        targetSizePx = targetSizePx,
        tintToTheme = tintToTheme,
        tintColor = tintColor,
        isDarkTheme = isDarkTheme,
        onLoaded = onLoaded
    )

    private fun finalizeBufferToIcon(
        buf: ImageBuffer,
        targetSizePx: Int,
        tintToTheme: Boolean,
        tintColor: RgbaColor?,
        isDarkTheme: Boolean
    ): ImageIcon {
        val size = targetSizePx.coerceAtLeast(1)
        var scaled = if (buf.width != size || buf.height != size) {
            ImageLoader.resize(buf, size, size, antialiasing = true)
        } else {
            buf
        }
        if (tintToTheme) {
            val effectiveTint = tintColor ?: if (isDarkTheme) {
                MonocolorImageRecolorProcessor.DEFAULT_DARK_THEME_ICON_COLOR
            } else {
                MonocolorImageRecolorProcessor.DEFAULT_LIGHT_THEME_ICON_COLOR
            }
            scaled = MonocolorImageRecolorProcessor.processImageBuffer(
                buffer = scaled,
                mode = ImageTintMode.SRC_IN,
                tintColor = effectiveTint,
                isDarkTheme = isDarkTheme
            )
        }
        return ImageIcon(imageBufferToBufferedImage(scaled))
    }

    private fun launchScaledIconLoad(
        source: ImageSource,
        targetSizePx: Int,
        tintToTheme: Boolean,
        tintColor: RgbaColor?,
        isDarkTheme: Boolean,
        onLoaded: (ImageIcon) -> Unit
    ): Job? {
        if (ImageLoader.activeNativeCodec == null) {
            ImageLoader.activeNativeCodec = SwingImageIoCodecImpl()
        }
        val size = targetSizePx.coerceAtLeast(1)
        return ImageLoader.launchLoad(
            source = source,
            options = ImageDecodeOptions(targetWidth = size, targetHeight = size, antialiasing = true),
            onLoaded = { buf ->
                val icon = finalizeBufferToIcon(buf, size, tintToTheme, tintColor, isDarkTheme)
                if (SwingUtilities.isEventDispatchThread()) {
                    onLoaded(icon)
                } else {
                    SwingUtilities.invokeLater { onLoaded(icon) }
                }
            },
            onError = { err ->
                System.err.println("SwingControlTintRenderUtil: failed loading icon '$source': ${err.message}")
            }
        )
    }

    fun renderButtonOffscreenSprite(
        button: JButton,
        width: Int = button.width.takeIf { it > 0 } ?: 120,
        height: Int = button.height.takeIf { it > 0 } ?: 36,
        type: BootstrapType = BootstrapType.NONE,
        outline: Boolean = false,
        allowTinted: Boolean = true,
        includeTextOverlay: Boolean = true
    ): BufferedImage {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val isDark = resolveIsDark(button)
        val themeConfig = BootstrapColorPalette.activeThemeConfig
        if (allowTinted && type != BootstrapType.NONE) {
            val sprite = renderEmptyTextTintedButtonSprite(
                button = button,
                width = w,
                height = h,
                type = type,
                outline = outline,
                isDark = isDark,
                themeConfig = themeConfig
            )
            if (includeTextOverlay) {
                val g2 = sprite.createGraphics()
                try {
                    val fgRgba = resolveButtonForeground(
                        type = type,
                        outline = outline,
                        isDark = isDark,
                        themeConfig = themeConfig
                    )
                    drawContrastingTextAndIconOverlay(
                        g2 = g2,
                        button = button,
                        width = w,
                        height = h,
                        fgColor = toAwtColor(fgRgba, !button.isEnabled),
                        pressed = false
                    )
                } finally {
                    g2.dispose()
                }
            }
            return sprite
        }
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g2 = image.createGraphics()
        try {
            if (button.width <= 0 || button.height <= 0) {
                button.setSize(w, h)
            }
            button.paint(g2)
        } finally {
            g2.dispose()
        }
        return image
    }
}
