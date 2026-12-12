package com.nexustools.genericui.swing

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.system.DesktopSystemTraySilhouetteTransformer
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.jvm.JvmImageSourceResolver
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.net.GenericUiHttpClient
import com.nexustools.genericui.style.color.RgbaColor
import kotlinx.coroutines.Job
import javax.swing.SwingUtilities
import java.awt.CheckboxMenuItem
import java.awt.Color
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Menu
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * Java AWT `java.awt.SystemTray` + `java.awt.TrayIcon` implementation of [SystemTrayNativeImpl].
 *
 * When headless or when `SystemTray.isSupported()` is `false`, [isSupported] returns `false` and
 * tray mutation methods throw [SystemTrayUnsupportedException] rather than no-oping silently.
 */
class SwingSystemTrayImpl : SystemTrayNativeImpl {

    override val isSupported: Boolean
        get() = checkSystemTraySupported()

    override var isDisposed: Boolean = false
        private set

    private var trayIcon: TrayIcon? = null
    private var iconPath: String? = null
    private var explicitMacosIconPath: String? = null
    private var baseImage: Image = resolveTrayBaseImage(iconPath = null, explicitMacosIconPath = null)
    private var tooltipText: String? = null
    private var badgeTextVal: String? = null
    private var contextMenuImpl: ContextMenuNativeImpl<*>? = null
    private var clickedListener: (() -> Unit)? = null
    private var iconLoadJob: Job? = null

    init {
        activeImpls.add(this)
    }

    private fun requireTray(): TrayIcon {
        check(!isDisposed) { "SwingSystemTrayImpl has been disposed." }
        if (!isSupported) {
            throw SystemTrayUnsupportedException(
                backendName = "Swing",
                message = "java.awt.SystemTray is not supported on this platform or headless environment."
            )
        }
        trayIcon?.let { return it }
        val icon = TrayIcon(renderImageWithBadge(baseImage, badgeTextVal), tooltipText).apply {
            isImageAutoSize = true
            addActionListener { clickedListener?.invoke() }
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    if (e.button == MouseEvent.BUTTON1 && e.clickCount == 1) {
                        clickedListener?.invoke()
                    }
                }
            })
        }
        SystemTray.getSystemTray().add(icon)
        trayIcon = icon
        activeTrayIcons.add(icon)
        contextMenuImpl?.let { icon.popupMenu = buildAwtPopupMenu(it) }
        return icon
    }

    override fun setIcon(iconPathOrUrl: String?) {
        iconPath = iconPathOrUrl
        val icon = requireTray()
        refreshTrayIcon(icon)
    }

    override fun setMacosIcon(iconPathOrUrl: String?) {
        explicitMacosIconPath = iconPathOrUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (!isMacosHost()) return
        val icon = requireTray()
        refreshTrayIcon(icon)
    }

    private fun refreshTrayIcon(icon: TrayIcon) {
        iconLoadJob?.cancel()
        iconLoadJob = null
        val useMacosFlow = isMacosHost()
        val effectivePath = (if (useMacosFlow) (explicitMacosIconPath ?: iconPath) else iconPath)?.trim()
        val syncLoaded = loadTrayImage(effectivePath)
        if (syncLoaded != null) {
            baseImage = if (useMacosFlow && explicitMacosIconPath == null) {
                convertImageToMacosSilhouette(syncLoaded)
            } else {
                syncLoaded
            }
            icon.image = renderImageWithBadge(baseImage, badgeTextVal)
            return
        }
        baseImage = resolveTrayBaseImage(iconPath = iconPath, explicitMacosIconPath = explicitMacosIconPath)
        icon.image = renderImageWithBadge(baseImage, badgeTextVal)
        if (effectivePath != null &&
            (effectivePath.startsWith("http://", ignoreCase = true) || effectivePath.startsWith("https://", ignoreCase = true))
        ) {
            iconLoadJob = ImageLoader.launchLoad(
                source = ImageSource.fromUrl(effectivePath),
                options = ImageDecodeOptions(targetWidth = 64, targetHeight = 64, antialiasing = true),
                onLoaded = { buf ->
                    if (isDisposed) return@launchLoad
                    val rawImg = SwingControlTintRenderUtil.imageBufferToBufferedImage(buf, BufferedImage.TYPE_INT_ARGB)
                    val resolvedBase = if (useMacosFlow && explicitMacosIconPath == null) {
                        convertImageToMacosSilhouette(rawImg)
                    } else {
                        rawImg
                    }
                    SwingUtilities.invokeLater {
                        if (!isDisposed) {
                            baseImage = resolvedBase
                            trayIcon?.image = renderImageWithBadge(resolvedBase, badgeTextVal)
                        }
                    }
                },
                onError = {}
            )
        }
    }

    override fun setTooltip(tooltip: String?) {
        tooltipText = tooltip
        val icon = requireTray()
        icon.toolTip = tooltip
    }

    override fun setBadgeText(badge: String?) {
        badgeTextVal = badge
        val icon = requireTray()
        icon.image = renderImageWithBadge(baseImage, badge)
    }

    override fun setContextMenu(menuImpl: ContextMenuNativeImpl<*>?) {
        contextMenuImpl = menuImpl
        val icon = requireTray()
        icon.popupMenu = buildAwtPopupMenu(menuImpl)
    }

    override fun setOnTrayIconClicked(listener: (() -> Unit)?) {
        clickedListener = listener
        requireTray()
    }

    override fun dispose() {
        isDisposed = true
        iconLoadJob?.cancel()
        iconLoadJob = null
        activeImpls.remove(this)
        val icon = trayIcon
        trayIcon = null
        contextMenuImpl = null
        clickedListener = null
        if (icon != null) {
            activeTrayIcons.remove(icon)
            try { SystemTray.getSystemTray().remove(icon) } catch (_: Throwable) {}
        }
        SwingApplicationImpl.wakeHeadlessWaiters()
    }

    companion object {
        private val activeTrayIcons = mutableListOf<TrayIcon>()
        private val activeImpls = mutableListOf<SwingSystemTrayImpl>()

        internal fun hasActiveTray(): Boolean =
            activeTrayIcons.isNotEmpty() || activeImpls.any { !it.isDisposed }

        internal fun disposeAll() {
            for (impl in activeImpls.toList()) {
                impl.dispose()
            }
        }

        internal fun checkSystemTraySupported(): Boolean {
            if (GraphicsEnvironment.isHeadless()) return false
            return try { SystemTray.isSupported() } catch (_: Throwable) { false }
        }

        internal fun currentPrimaryTrayIcon(): TrayIcon? =
            activeTrayIcons.lastOrNull()

        internal fun buildAwtPopupMenu(menuImpl: ContextMenuNativeImpl<*>?): PopupMenu? {
            if (menuImpl == null) return null
            val swingContext = menuImpl as? SwingContextMenuImpl ?: return PopupMenu()
            val popup = PopupMenu()
            populateAwtMenu(popup, swingContext.items)
            return popup
        }

        private fun populateAwtMenu(target: Menu, children: List<NativeImpl<*>>) {
            for (child in children) {
                when (child) {
                    is SwingDividerImpl, is DividerNativeImpl<*> -> target.addSeparator()
                    is SwingMenuImpl -> {
                        val sub = Menu(child.getLabel())
                        sub.isEnabled = child.isEnabled()
                        populateAwtMenu(sub, child.items)
                        target.add(sub)
                    }
                    is SwingMenuItemImpl -> {
                        if (child.checkable || child.radio) {
                            val item = CheckboxMenuItem(child.getLabel(), child.isChecked())
                            item.isEnabled = child.isEnabled()
                            item.addItemListener {
                                child.setChecked(item.state)
                                child.trigger()
                            }
                            target.add(item)
                        } else {
                            val item = MenuItem(child.getLabel())
                            item.isEnabled = child.isEnabled()
                            item.addActionListener { child.trigger() }
                            target.add(item)
                        }
                    }
                }
            }
        }

        internal fun loadTrayImage(iconPathOrUrl: String?): Image? {
            val trimmed = iconPathOrUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                ImageCacheManager.getMemoryCached(trimmed)?.let { cachedBuf ->
                    return SwingControlTintRenderUtil.imageBufferToBufferedImage(cachedBuf, BufferedImage.TYPE_INT_ARGB)
                }
                val freshBytes = GenericUiHttpClient.peekFreshBytes(trimmed) ?: return null
                return try { ImageIO.read(ByteArrayInputStream(freshBytes)) } catch (_: Throwable) { null }
            }
            val bytes = JvmImageSourceResolver.fetchUrlOrLocalBytes(trimmed)
            if (bytes != null && bytes.isNotEmpty()) {
                try { ImageIO.read(ByteArrayInputStream(bytes)) } catch (_: Throwable) { null }?.let { return it }
            }
            val directFile = File(trimmed)
            if (directFile.isFile && directFile.exists()) {
                try { ImageIO.read(directFile) } catch (_: Throwable) { null }?.let { return it }
                if (!GraphicsEnvironment.isHeadless()) {
                    return try { Toolkit.getDefaultToolkit().getImage(directFile.absolutePath) } catch (_: Throwable) { null }
                }
            }
            val clean = trimmed.trimStart('/')
            val cl = SwingSystemTrayImpl::class.java.classLoader
            val candidateResources = listOf(
                clean,
                "app/$clean",
                "gui/$clean",
                "app/drawable/$clean",
                "gui/drawable/$clean"
            ).distinct()
            for (candidate in candidateResources) {
                val resourceUrl = cl?.getResource(candidate) ?: continue
                try { ImageIO.read(resourceUrl) } catch (_: Throwable) { null }?.let { return it }
                if (!GraphicsEnvironment.isHeadless()) {
                    try { Toolkit.getDefaultToolkit().getImage(resourceUrl) } catch (_: Throwable) { null }?.let { return it }
                }
            }
            return null
        }

        internal fun createDefaultTrayImage(): BufferedImage {
            (loadTrayImage("tray_icon.png") ?: loadTrayImage("icon.png"))?.let { loaded ->
                val img = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
                val g = img.createGraphics()
                try {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                    g.drawImage(loaded, 0, 0, 16, 16, null)
                } finally {
                    g.dispose()
                }
                return img
            }
            val img = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.color = Color(13, 110, 253)
                g.fillRoundRect(1, 1, 14, 14, 4, 4)
            } finally {
                g.dispose()
            }
            return img
        }

        internal fun isMacosHost(): Boolean =
            System.getProperty("os.name").orEmpty().contains("mac", ignoreCase = true)

        internal fun resolveTrayBaseImage(iconPath: String?, explicitMacosIconPath: String?): Image {
            val useMacosFlow = isMacosHost()
            val effectivePath = if (useMacosFlow) (explicitMacosIconPath ?: iconPath) else iconPath
            val loaded = loadTrayImage(effectivePath) ?: createDefaultTrayImage()
            if (useMacosFlow && explicitMacosIconPath == null) {
                return convertImageToMacosSilhouette(loaded)
            }
            return loaded
        }

        internal fun convertImageToMacosSilhouette(image: Image): Image {
            val w = image.getWidth(null).takeIf { it > 0 } ?: 16
            val h = image.getHeight(null).takeIf { it > 0 } ?: 16
            val argbImg = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = argbImg.createGraphics()
            try {
                g.drawImage(image, 0, 0, w, h, null)
            } finally {
                g.dispose()
            }
            val buffer = ImageBuffer(w, h, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val argb = argbImg.getRGB(x, y)
                    buffer.setPixel(
                        x,
                        y,
                        RgbaColor(
                            r = (argb ushr 16) and 0xFF,
                            g = (argb ushr 8) and 0xFF,
                            b = argb and 0xFF,
                            a = (argb ushr 24) and 0xFF
                        )
                    )
                }
            }
            val silhouette = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(buffer)
            return SwingControlTintRenderUtil.imageBufferToBufferedImage(silhouette, BufferedImage.TYPE_INT_ARGB)
        }

        internal fun renderImageWithBadge(base: Image, badge: String?): Image {
            val trimmed = badge?.trim()?.takeIf { it.isNotEmpty() } ?: return base
            val w = base.getWidth(null).takeIf { it > 0 } ?: 16
            val h = base.getHeight(null).takeIf { it > 0 } ?: 16
            val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = out.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.drawImage(base, 0, 0, w, h, null)
                val label = trimmed.take(3)
                val badgeD = (minOf(w, h) * 0.56f).toInt().coerceAtLeast(8)
                val bx = w - badgeD
                val by = h - badgeD
                g.color = Color(220, 53, 69)
                g.fillOval(bx, by, badgeD, badgeD)
                g.color = Color.WHITE
                g.font = Font(Font.SANS_SERIF, Font.BOLD, (badgeD * 0.65f).toInt().coerceAtLeast(7))
                val fm = g.fontMetrics
                val tx = bx + ((badgeD - fm.stringWidth(label)) / 2)
                val ty = by + ((badgeD - fm.height) / 2) + fm.ascent
                g.drawString(label, tx, ty)
            } finally {
                g.dispose()
            }
            return out
        }
    }
}
