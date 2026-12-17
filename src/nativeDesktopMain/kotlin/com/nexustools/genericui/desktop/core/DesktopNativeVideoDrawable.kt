package com.nexustools.genericui.desktop.core

/**
 * Platform-native window/view handle into which a native media backend (such as LibVLC's
 * `caopengllayer` on macOS, `HWND` on Win32, or `Window` XID on X11) can embed its own
 * hardware-accelerated video surface.
 */
sealed class DesktopNativeVideoDrawable {
    data class MacosNsView(val nsViewPtr: Long) : DesktopNativeVideoDrawable()
    data class Win32Hwnd(val hwndPtr: Long) : DesktopNativeVideoDrawable()
    data class X11Window(val xid: ULong) : DesktopNativeVideoDrawable()
}

/**
 * Generic host contract exposed by a desktop surface widget/view (e.g. `MacosInteractiveSurfaceView`)
 * so native media players can bind their platform drawable directly to the OS compositor without
 * intermediate CPU/memory frame copies.
 */
interface DesktopNativeVideoHost {
    fun currentDrawable(): DesktopNativeVideoDrawable?
    fun currentDrawableSizePx(): Pair<Int, Int>
    fun setOnDrawableChanged(listener: ((DesktopNativeVideoDrawable?) -> Unit)?)
    fun setOnDrawableResized(listener: ((widthPx: Int, heightPx: Int) -> Unit)?)
    fun setOnBeforeDispose(listener: (() -> Unit)?)
    fun setNativeVideoActive(active: Boolean)
    fun setNativeSnapshotProvider(provider: ((outputPngPath: String) -> Boolean)?)
    val hasNativeEmbeddedSurface: Boolean
}
