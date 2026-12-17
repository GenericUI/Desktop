@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows.impl

import com.nexustools.genericui.desktop.system.DesktopConfigDirectoryHelper
import com.nexustools.genericui.desktop.widget.DesktopButtonNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.MonocolorImageRecolorProcessor
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.style.color.BootstrapColorPalette
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.windows.Win32ControlMessageRouter
import com.nexustools.genericui.windows.Win32HwndHandle
import com.nexustools.genericui.windows.Win32NativeWindowHost
import com.nexustools.genericui.windows.Win32RetainedControlPaintCache
import com.nexustools.genericui.windows.Win32RetainedControlSupport
import com.nexustools.genericui.windows.Win32StyledWidgetHelper
import com.nexustools.genericui.windows.WindowsCurCodec
import com.nexustools.genericui.windows.WindowsResourceResolverImpl
import com.nexustools.genericui.windows.WindowsWicImageCodecNativeImpl
import kotlinx.cinterop.toLong
import platform.windows.BN_CLICKED
import platform.windows.BS_PUSHBUTTON
import platform.windows.DestroyIcon
import platform.windows.HICON
import platform.windows.IMAGE_ICON
import platform.windows.InvalidateRect
import platform.windows.SendMessageW
import platform.windows.WS_CHILD
import platform.windows.WS_CLIPSIBLINGS
import platform.windows.WS_TABSTOP
import platform.windows.WS_VISIBLE

/**
 * Retained Win32 implementation for `Button` always mounting the genuine ComCtl32 `"Button"`
 * (`WC_BUTTON`, `BS_PUSHBUTTON`) child `HWND`.
 *
 * - Default mode (`BootstrapType.NONE` and `!outline`) returns `CDRF_DODEFAULT` in `NM_CUSTOMDRAW`
 *   so UxTheme (`"Explorer"` / `"DarkMode_Explorer"`) paints the unmodified system push button.
 * - Semantic modes handle `NM_CUSTOMDRAW` (`CDDS_PREPAINT` -> `CDRF_SKIPDEFAULT`) because UxTheme
 *   `BP_PUSHBUTTON` lacks a native color-tint API while preserving genuine `WC_BUTTON` focus,
 *   input, and UIA semantics.
 */
internal class WindowsButtonNativeImpl(
    widget: Win32HwndHandle = Win32HwndHandle("Button"),
    classPrefix: String = "btn"
) : DesktopButtonNativeImpl<Win32HwndHandle>(widget, classPrefix) {

    companion object {
        private const val BM_SETIMAGE_MSG: UInt = 0x00F7u

        private val fallbackCodec: WindowsWicImageCodecNativeImpl by lazy {
            WindowsWicImageCodecNativeImpl()
        }

        internal fun decodeButtonIconBuffer(
            resId: ResourceID?,
            iconSpec: String?,
            targetSizePx: Int,
            tintToTheme: Boolean,
            tintColor: RgbaColor? = null
        ): ImageBuffer? {
            val options = ImageDecodeOptions(
                preferredPixelFormat = PixelFormat.RGBA_8888,
                targetWidth = targetSizePx,
                targetHeight = targetSizePx,
                antialiasing = true
            )
            val active = ImageLoader.activeNativeCodec
            val raw: ImageBuffer? = when {
                resId != null -> {
                    val bytes = ResourceResolver.getBytes(resId)?.takeIf { it.isNotEmpty() }
                        ?: WindowsResourceResolverImpl().resolveBytes(resId)?.takeIf { it.isNotEmpty() }
                        ?: iconSpec?.let {
                            DesktopConfigDirectoryHelper.readResourceOrLocalFile(it)
                                ?: Win32NativeWindowHost.resolveGenericUiIconBytes(it)
                        }
                    val source = if (bytes != null && bytes.isNotEmpty()) {
                        ImageSource.fromBytes(bytes, ImageFormat.detectFromHeader(bytes))
                    } else {
                        ImageSource.fromResource(resId)
                    }
                    active?.decode(source, options)
                        ?: if (active !is WindowsWicImageCodecNativeImpl) fallbackCodec.decode(source, options) else null
                }
                !iconSpec.isNullOrBlank() && iconSpec.trim().length > 2 -> {
                    WindowsTabNativeImpl.tryDecodeTabIconSynchronously(iconSpec, targetSizePx)
                }
                else -> null
            }
            val decoded = raw ?: return null
            val resized = if (decoded.width != targetSizePx || decoded.height != targetSizePx) {
                ImageLoader.resize(decoded, targetSizePx, targetSizePx, antialiasing = true)
            } else {
                decoded
            }
            if (!tintToTheme && tintColor == null) {
                return resized
            }
            val isDark = Win32NativeWindowHost.isEffectivelyDarkTheme()
            val effectiveTint = tintColor ?: if (isDark) RgbaColor(232, 236, 242) else RgbaColor(32, 36, 44)
            return MonocolorImageRecolorProcessor.processImageBuffer(
                buffer = resized,
                mode = ImageTintMode.SRC_IN,
                tintColor = effectiveTint,
                isDarkTheme = isDark
            )
        }
    }

    private var tintImageToThemeVal: Boolean = true
    private var ownedButtonHIcon: HICON? = null

    init {
        nativeWidget.attributes["nativeImpl"] = this
        Win32ControlMessageRouter.createChildHwnd(
            handle = nativeWidget,
            owner = this,
            win32ClassName = "Button",
            dwStyle = WS_CHILD or WS_VISIBLE or WS_TABSTOP or WS_CLIPSIBLINGS or BS_PUSHBUTTON,
            initialText = computeDisplayLabel(),
            initialWidth = 96,
            initialHeight = 32,
            installSubclass = true
        )
        wireCallbacks()
        syncButtonWindowState()
    }

    private fun resolveIconSizePx(): Int = when (styleSnapshot.size) {
        BootstrapSize.SMALL -> 14
        BootstrapSize.LARGE -> 18
        else -> 16
    }

    private fun computeDisplayLabel(): String =
        Win32StyledWidgetHelper.computeButtonDisplayLabel(this)

    private fun releaseOwnedButtonHIcon() {
        val hwnd = nativeWidget.hwnd
        if (hwnd != null && ownedButtonHIcon != null) {
            SendMessageW(hwnd, BM_SETIMAGE_MSG, IMAGE_ICON.toULong(), 0L)
        }
        ownedButtonHIcon?.let {
            DestroyIcon(it)
            ownedButtonHIcon = null
        }
    }

    private fun syncButtonIconState() {
        val sz = resolveIconSizePx()
        val isDark = Win32NativeWindowHost.isEffectivelyDarkTheme()
        val bType = styleSnapshot.type?.takeIf { it != BootstrapType.NONE }
            ?: styleSnapshot.backgroundType?.takeIf { it != BootstrapType.NONE }
        val fgTint = if (tintImageToThemeVal && bType != null) {
            if (!isOutline && bType != BootstrapType.LINK) {
                BootstrapColorPalette.resolveForegroundOn(bType, isDark)
            } else {
                BootstrapColorPalette.resolveColor(bType, isDark)
            }
        } else if (tintImageToThemeVal && isOutline) {
            BootstrapColorPalette.resolveColor(BootstrapType.SECONDARY, isDark)
        } else {
            null
        }
        val buf = decodeButtonIconBuffer(
            resId = getIconResource(),
            iconSpec = getIcon(),
            targetSizePx = sz,
            tintToTheme = tintImageToThemeVal,
            tintColor = fgTint
        )
        if (buf != null) {
            nativeWidget.attributes["iconBuffer"] = buf
        } else {
            nativeWidget.attributes.remove("iconBuffer")
        }

        val hwnd = nativeWidget.hwnd
        if (hwnd == null) {
            releaseOwnedButtonHIcon()
            return
        }
        if (isNativeDefaultButtonMode() && buf != null) {
            val newHIcon = WindowsCurCodec.createHIconFromImage(buf)
            val prev = ownedButtonHIcon
            ownedButtonHIcon = newHIcon
            SendMessageW(hwnd, BM_SETIMAGE_MSG, IMAGE_ICON.toULong(), newHIcon?.rawValue?.toLong() ?: 0L)
            if (prev != null && prev !== newHIcon) {
                DestroyIcon(prev)
            }
        } else {
            releaseOwnedButtonHIcon()
        }
    }

    private fun wireCallbacks() {
        nativeWidget.onCommandCallback = { notifyCode, _, _ ->
            if (notifyCode == BN_CLICKED && nativeWidget.actualWin32ClassName == "Button") {
                dispatchClick()
            }
        }
    }

    private fun syncButtonWindowState() {
        nativeWidget.attributes["useSystemControlAppearance"] = isNativeDefaultButtonMode().toString()
        if (nativeWidget.hwnd == null) return
        Win32RetainedControlSupport.setWindowTextIfChanged(nativeWidget.hwnd, computeDisplayLabel())
        syncButtonIconState()
        Win32RetainedControlSupport.onStyleSynced(this, nativeWidget, defaultTransparentBg = false)
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun onButtonModeChanged() {
        syncButtonWindowState()
    }

    override fun setText(text: String) {
        super.setText(text)
        Win32RetainedControlSupport.setWindowTextIfChanged(nativeWidget.hwnd, computeDisplayLabel())
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setIcon(icon: String?) {
        super.setIcon(icon)
        Win32RetainedControlSupport.setWindowTextIfChanged(nativeWidget.hwnd, computeDisplayLabel())
        syncButtonIconState()
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setIconResource(resId: ResourceID?) {
        super.setIconResource(resId)
        Win32RetainedControlSupport.setWindowTextIfChanged(nativeWidget.hwnd, computeDisplayLabel())
        syncButtonIconState()
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setTintImageToTheme(tintToTheme: Boolean) {
        tintImageToThemeVal = tintToTheme
        syncButtonIconState()
        nativeWidget.hwnd?.let { InvalidateRect(it, null, 0) }
    }

    override fun setFocusedState(focused: Boolean) {
        super.setFocusedState(focused)
        Win32RetainedControlSupport.syncOsFocusIfNeeded(this, nativeWidget.hwnd, focused)
        nativeWidget.hwnd?.let { Win32RetainedControlPaintCache.invalidate(it) }
    }

    override fun measureIntrinsicSize(maxWidth: Float?, maxHeight: Float?): Size {
        val label = computeDisplayLabel()
        val hasIcon = getIconResource() != null || nativeWidget.attributes["iconBuffer"] != null
        val iconExtra = if (hasIcon) resolveIconSizePx() + (if (label.isNotEmpty()) 6 else 0) else 0
        return Win32RetainedControlSupport.measureTextSize(
            text = label,
            fontHandle = nativeWidget.fontHandle,
            maxWidthPx = maxWidth,
            extraW = 28 + iconExtra,
            extraH = 14,
            minW = if (label.isEmpty() && hasIcon) 36 else 64,
            minH = 30
        )
    }

    override fun onNativeBoundsChanged(rect: Rect) {
        Win32RetainedControlSupport.onLeafBoundsChanged(nativeWidget, rect)
    }

    override fun onNativeVisibilityChanged(visible: Boolean) {
        Win32RetainedControlSupport.onVisibilityChanged(nativeWidget, visible)
    }

    override fun onNativeEnabledChanged(enabled: Boolean) {
        Win32RetainedControlSupport.onEnabledChanged(nativeWidget, enabled)
    }

    override fun onNativeOpacityChanged(opacity: Float) {
        Win32RetainedControlSupport.onOpacityChanged(nativeWidget, opacity)
    }

    override fun onNativeTooltipChanged(tooltip: String?) {
        Win32RetainedControlSupport.onTooltipChanged(nativeWidget, tooltip)
    }

    override fun onNativeCursorChanged(cursor: CssCursorValue?) {
        Win32RetainedControlSupport.onCursorChanged(nativeWidget, cursor)
    }

    override fun onNativePointerEventsChanged(pointerEventsNone: Boolean) {
        Win32RetainedControlSupport.onPointerEventsChanged(nativeWidget, pointerEventsNone)
    }

    override fun onNativeZIndexChanged(zIndex: Int) {
        Win32RetainedControlSupport.onZIndexChanged(nativeWidget, zIndex)
    }

    override fun onNativeStyleSynced() {
        syncButtonWindowState()
    }

    override fun dispose() {
        releaseOwnedButtonHIcon()
        nativeWidget.attributes.remove("iconBuffer")
        Win32RetainedControlSupport.onDispose(nativeWidget)
        super.dispose()
    }
}
