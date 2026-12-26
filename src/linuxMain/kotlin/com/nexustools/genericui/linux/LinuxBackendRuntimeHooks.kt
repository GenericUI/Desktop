package com.nexustools.genericui.linux

import com.nexustools.genericui.desktop.core.DesktopNativeWidget

/**
 * Toolkit-agnostic runtime hooks installed by the active Linux desktop backend (`:gtk` or `:kde`)
 * so extensions can query device pixel ratio and interactive GUI loop state without directly
 * linking sibling toolkit symbols.
 */
object LinuxBackendRuntimeHooks {
    var resolveDevicePixelRatio: ((widget: DesktopNativeWidget) -> Float)? = null
    var isInteractiveGuiActive: (() -> Boolean)? = null
}
