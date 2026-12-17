@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.shell.DesktopContextMenuNativeImpl
import com.nexustools.genericui.desktop.shell.DesktopMenuItemNativeImpl
import com.nexustools.genericui.desktop.shell.DesktopMenuNativeImpl
import com.nexustools.genericui.desktop.system.DesktopSystemTrayNativeImpl
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.linux.LinuxReentrantLock
import com.nexustools.genericui.linux.LinuxResourceResolverImpl
import com.nexustools.genericui.linux.LinuxTabIconHelper
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.net.GenericUiHttpClient
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.COpaquePointer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import platform.posix.fprintf
import platform.posix.stderr

/**
 * KDE Plasma / Qt6 system tray implementation using native KF6 **`KStatusNotifierItem`**
 * (`libKF6StatusNotifierItem.so.6` via D-Bus SNI protocol with zero mouse polling) and
 * automatic graceful fallback to **`QSystemTrayIcon`** when `KStatusNotifierItem` is absent.
 */
internal class KdeSystemTrayNativeImpl : DesktopSystemTrayNativeImpl(
    isSupported = true
) {

    private val lock = LinuxReentrantLock()
    private var sniPtr: COpaquePointer? = null
    private var qTrayPtr: COpaquePointer? = null
    private var qMenuPtr: COpaquePointer? = null
    private var lastIconPathOrUrl: String? = null
    private var usesKStatusNotifier: Boolean = false
    private var iconLoadJob: Job? = null

    init {
        companionLock.withLock { activeTrayInstances.add(this) }
    }

    val isUsingKStatusNotifierItem: Boolean
        get() = usesKStatusNotifier

    override fun setIcon(iconPathOrUrl: String?) {
        iconLoadJob?.cancel()
        iconLoadJob = null
        super.setIcon(iconPathOrUrl)
        lastIconPathOrUrl = iconPathOrUrl
        syncTrayOnUi()
        val trimmed = iconPathOrUrl?.trim()
        if (!trimmed.isNullOrEmpty() &&
            (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) &&
            GenericUiHttpClient.peekFreshBytes(trimmed) == null
        ) {
            iconLoadJob = ImageLoader.launchLoad(
                source = ImageSource.fromUrl(trimmed),
                options = ImageDecodeOptions(targetWidth = 32, targetHeight = 32, antialiasing = true),
                onLoaded = {
                    if (!isDisposed && lastIconPathOrUrl?.trim() == trimmed) {
                        syncTrayOnUi()
                    }
                },
                onError = { err ->
                    fprintf(stderr, "KdeSystemTrayNativeImpl: async icon load failed for '%s': %s\n", trimmed, err.message ?: err.toString())
                }
            )
        }
    }

    override fun setTooltip(tooltip: String?) {
        super.setTooltip(tooltip)
        syncTrayOnUi()
    }

    override fun setBadgeText(badge: String?) {
        super.setBadgeText(badge)
        syncTrayOnUi()
    }

    override fun setContextMenu(menuImpl: ContextMenuNativeImpl<*>?) {
        super.setContextMenu(menuImpl)
        syncTrayOnUi()
    }

    override fun setOnTrayIconClicked(listener: (() -> Unit)?) {
        super.setOnTrayIconClicked(listener)
        syncTrayOnUi()
    }

    private fun syncTrayOnUi() {
        if (isDisposed || !KdeApplicationNativeImpl.interactiveKdeGuiEnabled) return
        val runSync = {
            if (!isDisposed) {
                ensureNativeTrayCreatedLocked()
                applyStateToNativeTrayLocked()
            }
        }
        if (GenericUiThreading.isOnUiThread()) {
            runSync()
        } else {
            GenericUiThreading.runOnUi(runSync)
        }
    }

    private fun ensureNativeTrayCreatedLocked() {
        lock.withLock {
            if (sniPtr != null || qTrayPtr != null) return
            KdeDynamicBindings.ensureQApplication()
            val appName = GenericUI.applicationName.ifBlank { "genericui-kde" }
            val createdSni = KdeDynamicBindings.createKStatusNotifierItem(appName, null)
            if (createdSni != null) {
                sniPtr = createdSni
                usesKStatusNotifier = true
                KdeVTableBridge.connectFirstSignal(
                    createdSni,
                    "activateRequested(bool,QPoint)",
                    "secondaryActivateRequested(QPoint)"
                ) {
                    GenericUiThreading.runOnLogic {
                        onClickedListener?.invoke()
                    }
                }
            } else {
                val createdTray = KdeDynamicBindings.createQSystemTrayIcon(null)
                qTrayPtr = createdTray
                usesKStatusNotifier = false
                KdeVTableBridge.connectSignal(createdTray, "activated(QSystemTrayIcon::ActivationReason)") { args ->
                    val reason = KdeVTableBridge.readSignalArgInt(args, 1) ?: 0
                    // QSystemTrayIcon::Trigger = 3, DoubleClick = 2, MiddleClick = 4
                    if (reason == 3 || reason == 2 || reason == 4) {
                        GenericUiThreading.runOnLogic {
                            onClickedListener?.invoke()
                        }
                    }
                }
                KdeDynamicBindings.setQSystemTrayIconVisible(createdTray, true)
            }
        }
    }

    private fun applyStateToNativeTrayLocked() {
        val menuHandle = rebuildQMenuLocked()
        val tip = buildString {
            val base = tooltipText?.takeIf { it.isNotBlank() } ?: GenericUI.applicationName
            append(base)
            badgeText?.takeIf { it.isNotBlank() }?.let { b ->
                append(" ($b)")
            }
        }
        val iconSource = lastIconPathOrUrl
        val pngBytes = resolveTrayIconPngBytes(iconSource)

        val sni = lock.withLock { sniPtr }
        if (sni != null && KdeVTableBridge.isPeerAlive(sni)) {
            KdeDynamicBindings.updateKStatusNotifierItem(
                sni = sni,
                title = badgeText?.takeIf { it.isNotBlank() } ?: GenericUI.applicationName,
                tooltip = tip,
                iconName = if (pngBytes == null && !iconSource.isNullOrBlank() && !iconSource.contains('/') && !iconSource.contains(':')) iconSource else null,
                menu = menuHandle,
                visible = true
            )
            if (pngBytes != null) {
                KdeDynamicBindings.setKStatusNotifierIconBytes(sni, pngBytes)
            }
            return
        }

        val qTray = lock.withLock { qTrayPtr }
        if (qTray != null && KdeVTableBridge.isPeerAlive(qTray)) {
            KdeDynamicBindings.setQSystemTrayIconTooltip(qTray, tip)
            KdeDynamicBindings.setQSystemTrayIconMenu(qTray, menuHandle)
            if (pngBytes != null || !iconSource.isNullOrBlank()) {
                KdeDynamicBindings.setQSystemTrayIconFileOrBytes(qTray, iconSource, pngBytes)
            }
            KdeDynamicBindings.setQSystemTrayIconVisible(qTray, true)
        }
    }

    private fun rebuildQMenuLocked(): COpaquePointer? {
        val menuImpl = contextMenu
        val existing = lock.withLock { qMenuPtr }
        if (menuImpl == null) return existing
        val menu = existing ?: KdeDynamicBindings.createQMenu(null).also { created ->
            KdeVTableBridge.attachWidgetHooks(created, KdeVTableBridge.HOOK_LIFECYCLE) {}
            lock.withLock { qMenuPtr = created }
        }
        KdeDynamicBindings.clearMenu(menu)
        populateMenuFromChildren(menu, (menuImpl as? DesktopContextMenuNativeImpl<*>)?.items.orEmpty())
        return menu
    }

    private fun populateMenuFromChildren(targetMenu: COpaquePointer, children: List<NativeImpl<*>>) {
        for (child in children) {
            when (child) {
                is DividerNativeImpl<*> -> KdeDynamicBindings.addMenuSeparator(targetMenu)
                is DesktopMenuNativeImpl<*> -> {
                    val sub = KdeDynamicBindings.createQMenu(targetMenu)
                    KdeDynamicBindings.setMenuTitle(sub, child.getLabel())
                    populateMenuFromChildren(sub, child.items)
                    KdeDynamicBindings.addSubmenu(targetMenu, sub)
                }
                is DesktopMenuItemNativeImpl<*> -> {
                    val action = KdeDynamicBindings.addMenuAction(
                        menu = targetMenu,
                        text = child.getLabel(),
                        checkable = child.checkable || child.radio,
                        checked = child.isChecked(),
                        enabled = child.isEnabled()
                    )
                    if (action != null) {
                        KdeVTableBridge.connectSignal(action, "triggered(bool)") {
                            GenericUiThreading.runOnLogic {
                                if (child is DesktopBaseNativeImpl<*> && child.isEnabled()) {
                                    child.dispatchClick()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun resolveTrayIconPngBytes(pathOrUrl: String?): ByteArray? {
        if (pathOrUrl.isNullOrBlank()) return null
        val trimmed = pathOrUrl.trim()
        val createdFactoryResolver = GenericUI.activeFactory?.createResourceResolver()
        val resolver = (createdFactoryResolver as? LinuxResourceResolverImpl) ?: LinuxResourceResolverImpl()
        val embeddedPair = try {
            resolver.parseEmbeddedResourceKey(trimmed)?.let { (group, key) ->
                resolver.lookupEmbeddedResourceBytes(group, key)?.takeIf { it.isNotEmpty() }?.let { bytes ->
                    key to bytes
                }
            }
        } finally {
            if (createdFactoryResolver != null && createdFactoryResolver !== resolver) {
                createdFactoryResolver.dispose()
            }
            resolver.dispose()
        }
        val src = when {
            embeddedPair != null -> {
                val (key, bytes) = embeddedPair
                val fmt = if (key.endsWith("_svg", ignoreCase = true) || key.endsWith(".svg", ignoreCase = true)) {
                    ImageFormat.SVG
                } else {
                    ImageFormat.detectFromHeader(bytes)
                }
                ImageSource.fromBytes(bytes, fmt)
            }
            trimmed.startsWith("data:", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("file://", ignoreCase = true) -> ImageSource.fromUrl(trimmed)
            trimmed.startsWith("/") -> ImageSource.fromFile(trimmed)
            else -> ImageSource.fromResource(trimmed)
        }
        val codec = ImageLoader.activeNativeCodec ?: LinuxTabIconHelper.ensureLinuxImageCodec()
        val decoded = try {
            codec.decode(src, ImageDecodeOptions(targetWidth = 32, targetHeight = 32, antialiasing = true))
                ?: ImageLoader.load(src, ImageDecodeOptions(targetWidth = 32, targetHeight = 32, antialiasing = true))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            fprintf(stderr, "KdeSystemTrayNativeImpl: failed to decode tray icon '%s': %s\n", trimmed, t.message ?: t.toString())
            null
        } ?: return null
        return try {
            ImageLoader.encode(decoded, ImageEncodeOptions(format = ImageFormat.PNG))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            fprintf(stderr, "KdeSystemTrayNativeImpl: failed to encode tray icon '%s': %s\n", trimmed, t.message ?: t.toString())
            null
        }
    }

    override fun dispose() {
        iconLoadJob?.cancel()
        iconLoadJob = null
        companionLock.withLock { activeTrayInstances.remove(this) }
        val (sni, tray, menu) = lock.withLock {
            val s = sniPtr
            val t = qTrayPtr
            val m = qMenuPtr
            sniPtr = null
            qTrayPtr = null
            qMenuPtr = null
            Triple(s, t, m)
        }
        val cleanup = {
            if (sni != null && KdeVTableBridge.isPeerAlive(sni)) {
                KdeVTableBridge.destroyObject(sni)
            }
            if (tray != null && KdeVTableBridge.isPeerAlive(tray)) {
                KdeDynamicBindings.setQSystemTrayIconVisible(tray, false)
                KdeVTableBridge.destroyObject(tray)
            }
            if (menu != null && KdeVTableBridge.isPeerAlive(menu)) {
                KdeVTableBridge.destroyObject(menu)
            }
        }
        if (GenericUiThreading.isOnUiThread()) {
            cleanup()
        } else if (KdeApplicationNativeImpl.interactiveKdeGuiEnabled) {
            GenericUiThreading.runOnUi(cleanup)
        }
        super.dispose()
    }

    companion object {
        private val companionLock = LinuxReentrantLock()
        private val activeTrayInstances = LinkedHashSet<KdeSystemTrayNativeImpl>()

        fun disposeAll() {
            val copy = companionLock.withLock { activeTrayInstances.toList() }
            for (tray in copy) {
                tray.dispose()
            }
        }
    }
}
