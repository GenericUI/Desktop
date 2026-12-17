package com.nexustools.genericui.swing

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.system.DesktopSystemTraySilhouetteTransformer
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.jvm.JvmImageSourceResolver
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.net.GenericUiHttpClient
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.style.color.RgbaColor
import kotlinx.coroutines.Job
import javax.swing.SwingUtilities
import java.awt.AWTError
import java.awt.CheckboxMenuItem
import java.awt.Color
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.HeadlessException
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
import java.io.IOException
import javax.imageio.ImageIO

/**
 * Java AWT `java.awt.SystemTray` + `java.awt.TrayIcon` implementation of [SystemTrayNativeImpl].
 *
 * When headless or when `SystemTray.isSupported()` is `false`, [isSupported] returns `false` and
 * tray mutation methods throw [SystemTrayUnsupportedException] rather than no-oping silently.
 */
internal class SwingSystemTrayImpl : SystemTrayNativeImpl {

    override val isSupported: Boolean
        get() = checkSystemTraySupported()

    private val stateLock = Any()

    @Volatile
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
        synchronized(registryLock) {
            activeImpls.add(this)
        }
    }

    private fun requireTrayLocked(): TrayIcon {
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
            addActionListener { dispatchTrayClick() }
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    if (e.button == MouseEvent.BUTTON1 && e.clickCount == 1) {
                        dispatchTrayClick()
                    }
                }
            })
        }
        SystemTray.getSystemTray().add(icon)
        trayIcon = icon
        synchronized(registryLock) {
            activeTrayIcons.add(icon)
        }
        contextMenuImpl?.let { icon.popupMenu = buildAwtPopupMenu(it) }
        return icon
    }

    private fun dispatchTrayClick() {
        val listener = synchronized(stateLock) {
            if (isDisposed) null else clickedListener
        }
        listener?.invoke()
    }

    override fun setIcon(iconPathOrUrl: String?) {
        synchronized(stateLock) {
            iconPath = iconPathOrUrl
            val icon = requireTrayLocked()
            refreshTrayIconLocked(icon)
        }
    }

    override fun setMacosIcon(iconPathOrUrl: String?) {
        synchronized(stateLock) {
            explicitMacosIconPath = iconPathOrUrl?.trim()?.takeIf { it.isNotEmpty() }
            if (!isMacosHost()) return
            val icon = requireTrayLocked()
            refreshTrayIconLocked(icon)
        }
    }

    private fun refreshTrayIconLocked(icon: TrayIcon) {
        iconLoadJob?.cancel()
        iconLoadJob = null
        val useMacosFlow = isMacosHost()
        val capturedExplicitMacos = explicitMacosIconPath
        val effectivePath = (if (useMacosFlow) (capturedExplicitMacos ?: iconPath) else iconPath)?.trim()
        val syncLoaded = loadTrayImage(effectivePath)
        if (syncLoaded != null) {
            baseImage = if (useMacosFlow && capturedExplicitMacos == null) {
                convertImageToMacosSilhouette(syncLoaded)
            } else {
                syncLoaded
            }
            icon.image = renderImageWithBadge(baseImage, badgeTextVal)
            return
        }
        baseImage = resolveTrayBaseImage(iconPath = iconPath, explicitMacosIconPath = capturedExplicitMacos)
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
                    val resolvedBase = if (useMacosFlow && capturedExplicitMacos == null) {
                        convertImageToMacosSilhouette(rawImg)
                    } else {
                        rawImg
                    }
                    SwingUtilities.invokeLater {
                        synchronized(stateLock) {
                            if (!isDisposed) {
                                baseImage = resolvedBase
                                trayIcon?.image = renderImageWithBadge(resolvedBase, badgeTextVal)
                            }
                        }
                    }
                },
                onError = { err ->
                    System.err.println("SwingSystemTrayImpl: async tray icon load failed for '$effectivePath': ${err.message}")
                }
            )
        }
    }

    override fun setTooltip(tooltip: String?) {
        synchronized(stateLock) {
            tooltipText = tooltip
            val icon = requireTrayLocked()
            icon.toolTip = tooltip
        }
    }

    override fun setBadgeText(badge: String?) {
        synchronized(stateLock) {
            badgeTextVal = badge
            val icon = requireTrayLocked()
            icon.image = renderImageWithBadge(baseImage, badge)
        }
    }

    override fun setContextMenu(menuImpl: ContextMenuNativeImpl<*>?) {
        synchronized(stateLock) {
            contextMenuImpl = menuImpl
            val icon = requireTrayLocked()
            icon.popupMenu = buildAwtPopupMenu(menuImpl)
        }
    }

    override fun setOnTrayIconClicked(listener: (() -> Unit)?) {
        synchronized(stateLock) {
            clickedListener = listener
            requireTrayLocked()
        }
    }

    override fun dispose() {
        val iconToRemove: TrayIcon?
        synchronized(stateLock) {
            if (isDisposed) return
            isDisposed = true
            iconLoadJob?.cancel()
            iconLoadJob = null
            iconToRemove = trayIcon
            trayIcon = null
            contextMenuImpl = null
            clickedListener = null
            synchronized(registryLock) {
                activeImpls.remove(this)
                if (iconToRemove != null) {
                    activeTrayIcons.remove(iconToRemove)
                }
            }
        }
        if (iconToRemove != null) {
            try {
                SystemTray.getSystemTray().remove(iconToRemove)
            } catch (ex: SecurityException) {
                System.err.println("SwingSystemTrayImpl: denied removing tray icon on dispose: ${ex.message}")
            } catch (err: AWTError) {
                System.err.println("SwingSystemTrayImpl: toolkit error removing tray icon on dispose: ${err.message}")
            }
        }
        SwingApplicationImpl.wakeHeadlessWaiters()
    }

    companion object {
        private val registryLock = Any()
        private val activeTrayIcons = mutableListOf<TrayIcon>()
        private val activeImpls = mutableListOf<SwingSystemTrayImpl>()

        internal fun hasActiveTray(): Boolean = synchronized(registryLock) {
            activeTrayIcons.isNotEmpty() || activeImpls.any { !it.isDisposed }
        }

        internal fun disposeAll() {
            val snapshot = synchronized(registryLock) { activeImpls.toList() }
            for (impl in snapshot) {
                impl.dispose()
            }
        }

        internal fun checkSystemTraySupported(): Boolean {
            if (GraphicsEnvironment.isHeadless()) return false
            return try {
                SystemTray.isSupported()
            } catch (err: AWTError) {
                System.err.println("SwingSystemTrayImpl: toolkit error probing SystemTray support: ${err.message}")
                false
            } catch (ex: SecurityException) {
                System.err.println("SwingSystemTrayImpl: denied probing SystemTray support: ${ex.message}")
                false
            }
        }

        internal fun currentPrimaryTrayIcon(): TrayIcon? = synchronized(registryLock) {
            activeTrayIcons.lastOrNull()
        }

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

        private const val TRAY_SVG_DECODE_SIZE_PX = 144

        internal fun parseEmbeddedResourceKey(raw: String): Pair<String, String>? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("res://", ignoreCase = true)) {
                val key = trimmed.substring(6).trim().trimStart('/')
                return if (key.isNotEmpty()) "app" to key else null
            }
            val colon = trimmed.indexOf(':')
            if (colon <= 0) return null
            val group = trimmed.substring(0, colon)
            val key = trimmed.substring(colon + 1).trim()
            if (group.length < 2 || '/' in group || '\\' in group) return null
            if (group.lowercase() in setOf("file", "http", "https", "data", "blob")) return null
            if (key.isEmpty() || key.startsWith("//")) return null
            return group to key
        }

        private fun decodeBytesToTrayBufferedImage(
            bytes: ByteArray,
            formatHint: ImageFormat = ImageFormat.UNKNOWN
        ): BufferedImage? {
            if (bytes.isEmpty()) return null
            val detected = if (formatHint != ImageFormat.UNKNOWN) formatHint else ImageFormat.detectFromHeader(bytes)
            val codec = ImageLoader.activeNativeCodec ?: SwingImageIoCodecImpl().also {
                ImageLoader.activeNativeCodec = it
            }
            val opts = ImageDecodeOptions(
                targetWidth = TRAY_SVG_DECODE_SIZE_PX,
                targetHeight = TRAY_SVG_DECODE_SIZE_PX,
                antialiasing = true
            )
            val decoded = try {
                codec.decode(ImageSource.fromBytes(bytes, detected), opts)
            } catch (ex: IOException) {
                System.err.println("SwingSystemTrayImpl: codec failed reading tray image bytes: ${ex.message}")
                null
            } catch (ex: IllegalArgumentException) {
                System.err.println("SwingSystemTrayImpl: invalid tray image bytes: ${ex.message}")
                null
            } catch (ex: SecurityException) {
                System.err.println("SwingSystemTrayImpl: rejected unsafe tray image bytes: ${ex.message}")
                null
            }
            if (decoded != null && decoded.width > 0 && decoded.height > 0) {
                return SwingControlTintRenderUtil.imageBufferToBufferedImage(decoded, BufferedImage.TYPE_INT_ARGB)
            }
            return try {
                ImageIO.read(ByteArrayInputStream(bytes))
            } catch (ex: IOException) {
                System.err.println("SwingSystemTrayImpl: ImageIO failed reading tray image bytes: ${ex.message}")
                null
            }
        }

        private fun resolveEmbeddedResourceBytes(
            raw: String,
            group: String,
            key: String,
            classLoader: ClassLoader?
        ): ByteArray? {
            val table = Resources.activeTable
            val matchedId = table.findResourceId(raw)
                ?: table.findResourceId(key)
                ?: table.allDrawables().firstOrNull { d ->
                    val id = d.resId
                    id.nativeResourceKey.equals(key, ignoreCase = true) ||
                        id.flatName.equals(key, ignoreCase = true) ||
                        id.canonicalStem.equals(key, ignoreCase = true)
                }?.resId
            if (matchedId != null) {
                ResourceResolver.getBytes(matchedId)?.takeIf { it.isNotEmpty() }?.let { return it }
            }
            val loaders = listOfNotNull(
                classLoader,
                Thread.currentThread().contextClassLoader
            ).distinct()
            val isSvgKey = key.endsWith("_svg", ignoreCase = true) || key.endsWith(".svg", ignoreCase = true)
            val stem = if (key.endsWith("_svg", ignoreCase = true)) {
                key.dropLast(4)
            } else if (key.endsWith(".svg", ignoreCase = true)) {
                key.dropLast(4)
            } else {
                key
            }
            val leaf = stem.removePrefix("drawable_")
            val candidates = buildList {
                add(key)
                add("$group/$key")
                if (isSvgKey) {
                    add("$group/drawable/$leaf.svg")
                    add("drawable/$leaf.svg")
                    add("app/drawable/$leaf.svg")
                    add("gui/drawable/$leaf.svg")
                    add("$group/$stem.svg")
                    add("$stem.svg")
                    add("$leaf.svg")
                }
            }.distinct()
            for (loader in loaders) {
                for (path in candidates) {
                    val bytes = try {
                        loader.getResourceAsStream(path)?.use { it.readBytes() }
                    } catch (ex: IOException) {
                        System.err.println("SwingSystemTrayImpl: failed reading embedded resource '$path': ${ex.message}")
                        null
                    } catch (ex: SecurityException) {
                        System.err.println("SwingSystemTrayImpl: denied reading embedded resource '$path': ${ex.message}")
                        null
                    }
                    if (bytes != null && bytes.isNotEmpty()) return bytes
                }
            }
            return null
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
                return decodeBytesToTrayBufferedImage(freshBytes)
            }
            val trimmedStart = trimmed.trimStart()
            if (trimmedStart.startsWith("<svg", ignoreCase = true) ||
                (trimmedStart.startsWith("<?xml", ignoreCase = true) && trimmedStart.contains("<svg", ignoreCase = true))
            ) {
                decodeBytesToTrayBufferedImage(trimmedStart.encodeToByteArray(), ImageFormat.SVG)?.let { return it }
            }
            val cl = SwingSystemTrayImpl::class.java.classLoader
            val parsedEmbedded = parseEmbeddedResourceKey(trimmed)
            if (parsedEmbedded != null) {
                val (group, key) = parsedEmbedded
                val embeddedBytes = resolveEmbeddedResourceBytes(trimmed, group, key, cl)
                if (embeddedBytes != null && embeddedBytes.isNotEmpty()) {
                    val hint = if (key.endsWith("_svg", ignoreCase = true) || key.endsWith(".svg", ignoreCase = true)) {
                        ImageFormat.SVG
                    } else {
                        ImageFormat.UNKNOWN
                    }
                    decodeBytesToTrayBufferedImage(embeddedBytes, hint)?.let { return it }
                }
            }
            val bytes = JvmImageSourceResolver.fetchUrlOrLocalBytes(trimmed)
            if (bytes != null && bytes.isNotEmpty()) {
                val hint = ImageFormat.fromExtension(trimmed.substringBefore('?').substringBefore('#'))
                decodeBytesToTrayBufferedImage(bytes, hint)?.let { return it }
            }
            val directFile = File(trimmed)
            if (directFile.isFile && directFile.exists()) {
                val fileBytes = try {
                    directFile.readBytes()
                } catch (ex: IOException) {
                    System.err.println("SwingSystemTrayImpl: failed reading tray icon file '${directFile.path}': ${ex.message}")
                    null
                } catch (ex: SecurityException) {
                    System.err.println("SwingSystemTrayImpl: denied reading tray icon file '${directFile.path}': ${ex.message}")
                    null
                }
                if (fileBytes != null && fileBytes.isNotEmpty()) {
                    decodeBytesToTrayBufferedImage(fileBytes, ImageFormat.fromExtension(directFile.name))?.let { return it }
                }
                if (!GraphicsEnvironment.isHeadless()) {
                    return try {
                        Toolkit.getDefaultToolkit().getImage(directFile.absolutePath)
                    } catch (err: AWTError) {
                        System.err.println("SwingSystemTrayImpl: toolkit error loading '${directFile.path}': ${err.message}")
                        null
                    } catch (ex: SecurityException) {
                        System.err.println("SwingSystemTrayImpl: denied loading '${directFile.path}': ${ex.message}")
                        null
                    }
                }
            }
            val clean = trimmed.trimStart('/')
            val strippedSourceSet = clean.replaceFirst(Regex("^src/[^/]+/resources/"), "").trimStart('/')
            val candidateResources = listOf(
                clean,
                "app/$clean",
                "gui/$clean",
                "app/drawable/$clean",
                "gui/drawable/$clean",
                strippedSourceSet,
                "app/$strippedSourceSet",
                "gui/$strippedSourceSet",
                "app/drawable/$strippedSourceSet",
                "gui/drawable/$strippedSourceSet"
            ).distinct()
            for (candidate in candidateResources) {
                val resourceUrl = cl?.getResource(candidate) ?: continue
                val streamBytes = try {
                    resourceUrl.openStream().use { it.readBytes() }
                } catch (ex: IOException) {
                    System.err.println("SwingSystemTrayImpl: failed opening tray resource '$candidate': ${ex.message}")
                    null
                } catch (ex: SecurityException) {
                    System.err.println("SwingSystemTrayImpl: denied opening tray resource '$candidate': ${ex.message}")
                    null
                }
                if (streamBytes != null && streamBytes.isNotEmpty()) {
                    decodeBytesToTrayBufferedImage(
                        streamBytes,
                        ImageFormat.fromExtension(candidate)
                    )?.let { return it }
                }
                if (!GraphicsEnvironment.isHeadless()) {
                    try {
                        Toolkit.getDefaultToolkit().getImage(resourceUrl)
                    } catch (err: AWTError) {
                        System.err.println("SwingSystemTrayImpl: toolkit error loading resource '$candidate': ${err.message}")
                        null
                    } catch (ex: SecurityException) {
                        System.err.println("SwingSystemTrayImpl: denied loading resource '$candidate': ${ex.message}")
                        null
                    }?.let { return it }
                }
            }
            val activeCodec = ImageLoader.activeNativeCodec
            if (activeCodec != null) {
                val decoded = try {
                    activeCodec.decode(
                        ImageSource.fromUrl(trimmed),
                        ImageDecodeOptions(
                            targetWidth = TRAY_SVG_DECODE_SIZE_PX,
                            targetHeight = TRAY_SVG_DECODE_SIZE_PX,
                            antialiasing = true
                        )
                    )
                } catch (ex: IOException) {
                    System.err.println("SwingSystemTrayImpl: active codec failed loading '$trimmed': ${ex.message}")
                    null
                } catch (ex: IllegalArgumentException) {
                    System.err.println("SwingSystemTrayImpl: invalid tray icon '$trimmed': ${ex.message}")
                    null
                } catch (ex: SecurityException) {
                    System.err.println("SwingSystemTrayImpl: rejected unsafe tray icon '$trimmed': ${ex.message}")
                    null
                }
                if (decoded != null && decoded.width > 0 && decoded.height > 0) {
                    return SwingControlTintRenderUtil.imageBufferToBufferedImage(decoded, BufferedImage.TYPE_INT_ARGB)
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
            if (useMacosFlow) {
                if (explicitMacosIconPath != null) {
                    return loadTrayImage(explicitMacosIconPath)
                        ?: loadTrayImage("macos_tray_icon.svg")
                        ?: loadTrayImage("macos_tray_icon.png")
                        ?: loadTrayImage(iconPath)
                        ?: createDefaultTrayImage()
                }
                val explicitEmbeddedMacos = loadTrayImage("macos_tray_icon.svg")
                    ?: loadTrayImage("macos_tray_icon.png")
                if (explicitEmbeddedMacos != null) {
                    return explicitEmbeddedMacos
                }
                val loaded = loadTrayImage(iconPath) ?: createDefaultTrayImage()
                return convertImageToMacosSilhouette(loaded)
            }
            return loadTrayImage(iconPath) ?: createDefaultTrayImage()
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
