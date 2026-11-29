@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.gtk.widget

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopContainerLayoutController
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.gtk.Gtk4DynamicBindings
import com.nexustools.genericui.gtk.GtkApplicationNativeImpl
import com.nexustools.genericui.gtk.GtkWidgetHandle
import com.nexustools.genericui.linux.LinuxGlibGioBindings
import com.nexustools.genericui.style.theme.SystemThemeDetector
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Shared retained GTK4 container materializer & child lifecycle helper supporting plain transparent
 * containers (`GtkBox + GtkCustomLayout`), `LayeredContainer` (`GtkOverlay + GtkCustomLayout`),
 * styled/semantic overlay surfaces, and HTML-like overflow / `GtkScrolledWindow` wrapping without
 * duplicating container plumbing.
 */
object GtkRetainedContainerSupport {

    private class OverflowScrollBinding(
        val host: DesktopBaseContainerNativeImpl<GtkWidgetHandle>,
        var innerRootPtr: COpaquePointer,
        var vAdjPtr: COpaquePointer? = null,
        var hAdjPtr: COpaquePointer? = null,
        var syncingScroll: Boolean = false
    ) {
        var signalRef: StableRef<OverflowScrollBinding>? = null

        fun disposeSignals() {
            signalRef?.dispose()
            signalRef = null
            vAdjPtr = null
            hAdjPtr = null
        }
    }

    private val adjValueChangedCb = staticCFunction<COpaquePointer?, COpaquePointer?, Unit> { _, userData ->
        val binding = userData?.asStableRef<OverflowScrollBinding>()?.get() ?: return@staticCFunction
        if (binding.syncingScroll) return@staticCFunction
        val sx = binding.hAdjPtr?.let { Gtk4DynamicBindings.gtkAdjustmentGetValue(it).roundToInt() }
            ?: binding.host.getScrollX()
        val sy = binding.vAdjPtr?.let { Gtk4DynamicBindings.gtkAdjustmentGetValue(it).roundToInt() }
            ?: binding.host.getScrollY()
        val ox = binding.host.nativeWidget.attributes["overflowXEnum"] as? OverflowBehavior ?: OverflowBehavior.HIDDEN
        val oy = binding.host.nativeWidget.attributes["overflowYEnum"] as? OverflowBehavior ?: OverflowBehavior.HIDDEN
        val clampedX = if (ox == OverflowBehavior.CLIP || ox == OverflowBehavior.VISIBLE) 0 else sx.coerceAtLeast(0)
        val clampedY = if (oy == OverflowBehavior.CLIP || oy == OverflowBehavior.VISIBLE) 0 else sy.coerceAtLeast(0)
        binding.host.setStoredScrollPosition(clampedX, clampedY, fireListener = true)
    }

    fun isDarkTheme(): Boolean =
        (Application.current?.getResolvedTheme() ?: GtkApplicationNativeImpl.detectGtkSystemTheme()) == ThemeMode.DARK

    fun resolveDarkTheme(): Boolean =
        (Application.current?.getResolvedTheme() ?: SystemThemeDetector.detectSystemTheme()) == ThemeMode.DARK

    fun isLayeredHostTagOrClass(classPrefix: String, tagName: String, classes: Set<String>): Boolean {
        val tagLower = tagName.lowercase()
        val prefixLower = classPrefix.lowercase()
        if (tagLower == "layeredcontainer" ||
            tagLower == "layered-container" ||
            tagLower == "genericui:layered-container" ||
            tagLower == "gui-layered-container" ||
            prefixLower.contains("layered-container")
        ) {
            return true
        }
        return "gui-layered-container" in classes || "layered-container" in classes
    }

    fun initializeContainer(
        host: DesktopBaseContainerNativeImpl<GtkWidgetHandle>,
        defaultDisplay: CssDisplay? = null,
        defaultFlexDirection: FlexDirection? = null,
        defaultGapPx: Int = 0,
        defaultPadding: EdgeInsets = EdgeInsets.ZERO,
        isLayeredHost: Boolean = false,
        useSurfaceOverlay: Boolean = false,
        surfacePainter: ((cr: COpaquePointer, width: Int, height: Int) -> Unit)? = null
    ): DesktopContainerLayoutController {
        val handle = host.nativeWidget
        handle.ownerImpl = host
        val controller = DesktopContainerLayoutController(
            host = host,
            defaultDisplay = defaultDisplay,
            defaultFlexDirection = defaultFlexDirection,
            defaultGapPx = defaultGapPx,
            defaultPadding = defaultPadding,
            isLayeredHost = isLayeredHost,
            applyScaleToBounds = false
        )
        handle.customLayoutController = controller
        if (surfacePainter != null) {
            handle.onDrawSurfaceCairo = surfacePainter
        }
        handle.widgetMaterializer = {
            materializeContainer(
                host = host,
                controller = controller,
                isLayeredHost = isLayeredHost,
                useSurfaceOverlay = useSurfaceOverlay,
                surfacePainter = surfacePainter
            )
        }
        return controller
    }

    fun materializeContainer(
        host: DesktopBaseContainerNativeImpl<GtkWidgetHandle>,
        controller: DesktopContainerLayoutController,
        isLayeredHost: Boolean,
        useSurfaceOverlay: Boolean,
        surfacePainter: ((cr: COpaquePointer, width: Int, height: Int) -> Unit)?
    ): COpaquePointer? {
        val handle = host.nativeWidget
        handle.realGtkWidgetPtr?.let { return it }
        if (!Gtk4DynamicBindings.ensureGtkInitialized()) return null

        val rootPtr: COpaquePointer
        val layoutChildHostPtr: COpaquePointer
        var fixedBgPtr: COpaquePointer? = null

        if (isLayeredHost) {
            val overlay = Gtk4DynamicBindings.gtkOverlayNew() ?: return null
            if (useSurfaceOverlay && surfacePainter != null) {
                val bgDa = GtkWidgetLifecycleBridge.createDrawingSurfaceForPainter(handle, surfacePainter)
                if (bgDa != null) {
                    Gtk4DynamicBindings.gtkWidgetSetCanTarget(bgDa, false)
                    Gtk4DynamicBindings.gtkOverlaySetChild(overlay, bgDa)
                    handle.backgroundSurfacePtr = bgDa
                    fixedBgPtr = bgDa
                }
            }
            GtkCustomLayoutManager.attachToContainer(host, overlay, controller, fixedBgPtr)
            rootPtr = overlay
            layoutChildHostPtr = overlay
            handle.updateActiveGtkClassName("GtkOverlay")
        } else if (useSurfaceOverlay && surfacePainter != null) {
            val overlay = Gtk4DynamicBindings.gtkOverlayNew() ?: return null
            val bgDa = GtkWidgetLifecycleBridge.createDrawingSurfaceForPainter(handle, surfacePainter)
            if (bgDa != null) {
                Gtk4DynamicBindings.gtkWidgetSetCanTarget(bgDa, false)
                Gtk4DynamicBindings.gtkOverlaySetChild(overlay, bgDa)
                handle.backgroundSurfacePtr = bgDa
            }
            val contentBox = Gtk4DynamicBindings.gtkBoxNew(Gtk4DynamicBindings.GTK_ORIENTATION_VERTICAL, 0)
            if (contentBox == null) {
                GtkCustomLayoutManager.attachToContainer(host, overlay, controller, bgDa)
                rootPtr = overlay
                layoutChildHostPtr = overlay
            } else {
                Gtk4DynamicBindings.gtkOverlayAddOverlay(overlay, contentBox)
                GtkCustomLayoutManager.attachToContainer(host, contentBox, controller, null)
                rootPtr = overlay
                layoutChildHostPtr = contentBox
            }
        } else {
            val box = Gtk4DynamicBindings.gtkBoxNew(Gtk4DynamicBindings.GTK_ORIENTATION_VERTICAL, 0) ?: return null
            GtkCustomLayoutManager.attachToContainer(host, box, controller, null)
            rootPtr = box
            layoutChildHostPtr = box
        }

        handle.containerLayoutBoxPtr = layoutChildHostPtr
        GtkWidgetLifecycleBridge.attachControllersAndState(
            impl = host,
            rootPtr = rootPtr,
            focusTargetPtr = rootPtr,
            isTextInput = false,
            dispatchClickOnPrimaryRelease = true,
            attachClickGesture = true
        )
        syncOverflowPolicy(host)

        for (child in host.getLogicalChildren()) {
            attachChildWidgetIfRealized(host, child)
        }
        GtkCustomLayoutManager.syncChildrenZOrder(
            parentPtr = layoutChildHostPtr,
            orderedChildren = host.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>(),
            fixedFirstChildPtr = fixedBgPtr
        )
        return rootPtr
    }

    fun attachChildWidgetIfRealized(host: DesktopBaseContainerNativeImpl<GtkWidgetHandle>, childImpl: NativeImpl<*>) {
        val childHandle = childImpl.nativeWidget as? GtkWidgetHandle ?: return
        if (childHandle.attributes["mountedInTitleBar"] == true &&
            host !is com.nexustools.genericui.gtk.GtkTabContainerNativeImpl
        ) {
            return
        }
        val parentPtr = host.nativeWidget.containerLayoutBoxPtr ?: host.nativeWidget.realGtkWidgetPtr ?: return
        val childPtr = childHandle.ensureLiveWidgetPtr() ?: childHandle.realGtkWidgetPtr ?: return
        GtkCustomLayoutManager.attachChildWidget(parentPtr, childPtr, null)
        GtkCustomLayoutManager.syncChildrenZOrder(
            parentPtr = parentPtr,
            orderedChildren = host.getLogicalChildren().filterIsInstance<DesktopBaseNativeImpl<*>>(),
            fixedFirstChildPtr = if (parentPtr == host.nativeWidget.realGtkWidgetPtr) host.nativeWidget.backgroundSurfacePtr else null
        )
        GtkCustomLayoutManager.requestRelayout(parentPtr)
    }

    fun detachChildWidget(host: DesktopBaseContainerNativeImpl<GtkWidgetHandle>, childImpl: NativeImpl<*>) {
        val childHandle = childImpl.nativeWidget as? GtkWidgetHandle ?: return
        val childPtr = childHandle.realGtkWidgetPtr ?: return
        GtkCustomLayoutManager.detachChildWidget(childPtr)
        val parentPtr = host.nativeWidget.containerLayoutBoxPtr ?: host.nativeWidget.realGtkWidgetPtr
        GtkCustomLayoutManager.requestRelayout(parentPtr)
    }

    fun clearChildWidgets(host: DesktopBaseContainerNativeImpl<GtkWidgetHandle>) {
        val parentPtr = host.nativeWidget.containerLayoutBoxPtr ?: host.nativeWidget.realGtkWidgetPtr ?: return
        var cur = Gtk4DynamicBindings.gtkWidgetGetFirstChild(parentPtr)
        val bgPtr = host.nativeWidget.backgroundSurfacePtr
        while (cur != null) {
            val next = Gtk4DynamicBindings.gtkWidgetGetNextSibling(cur)
            if (cur != bgPtr) {
                Gtk4DynamicBindings.gtkWidgetUnparent(cur)
            }
            cur = next
        }
        GtkCustomLayoutManager.requestRelayout(parentPtr)
    }

    fun syncOverflowPolicy(
        host: DesktopBaseContainerNativeImpl<GtkWidgetHandle>,
        overflowX: OverflowBehavior = (host.nativeWidget.attributes["overflowXEnum"] as? OverflowBehavior) ?: OverflowBehavior.HIDDEN,
        overflowY: OverflowBehavior = (host.nativeWidget.attributes["overflowYEnum"] as? OverflowBehavior) ?: OverflowBehavior.HIDDEN
    ) {
        val handle = host.nativeWidget
        handle.attributes["overflowXEnum"] = overflowX
        handle.attributes["overflowYEnum"] = overflowY

        val ptr = handle.realGtkWidgetPtr ?: return
        val needsScrolled = overflowX == OverflowBehavior.AUTO ||
            overflowX == OverflowBehavior.SCROLL ||
            overflowY == OverflowBehavior.AUTO ||
            overflowY == OverflowBehavior.SCROLL

        if (needsScrolled) {
            var binding = handle.attributes["gtkOverflowBinding"] as? OverflowScrollBinding
            val sw = if (handle.scrolledWindowPtr != null) {
                handle.scrolledWindowPtr!!
            } else {
                val createdSw = Gtk4DynamicBindings.gtkScrolledWindowNew() ?: return
                val innerRoot = ptr
                binding?.disposeSignals()
                val newBinding = OverflowScrollBinding(host = host, innerRootPtr = innerRoot)
                binding = newBinding
                handle.attributes["gtkOverflowBinding"] = newBinding
                handle.scrolledWindowPtr = createdSw
                GtkWidgetLifecycleBridge.swapLiveWidgetInParent(host, innerRoot, createdSw)
                Gtk4DynamicBindings.gtkScrolledWindowSetChild(createdSw, innerRoot)

                val ref = StableRef.create(newBinding)
                newBinding.signalRef = ref
                newBinding.vAdjPtr = Gtk4DynamicBindings.gtkScrolledWindowGetVadjustment(createdSw)?.also { vAdj ->
                    LinuxGlibGioBindings.signalConnect(vAdj, "value-changed", adjValueChangedCb.reinterpret(), ref.asCPointer())
                }
                newBinding.hAdjPtr = Gtk4DynamicBindings.gtkScrolledWindowGetHadjustment(createdSw)?.also { hAdj ->
                    LinuxGlibGioBindings.signalConnect(hAdj, "value-changed", adjValueChangedCb.reinterpret(), ref.asCPointer())
                }
                createdSw
            }
            Gtk4DynamicBindings.gtkScrolledWindowSetPolicy(
                sw,
                mapGtkPolicy(overflowX),
                mapGtkPolicy(overflowY)
            )
            Gtk4DynamicBindings.gtkWidgetSetOverflow(sw, Gtk4DynamicBindings.GTK_OVERFLOW_HIDDEN)
            binding?.innerRootPtr?.let { inner ->
                Gtk4DynamicBindings.gtkWidgetSetOverflow(inner, Gtk4DynamicBindings.GTK_OVERFLOW_VISIBLE)
            }
            if (binding != null) {
                applyScrollPositionToAdjustments(binding, host.getScrollX(), host.getScrollY())
            }
        } else {
            val existingSw = handle.scrolledWindowPtr
            val binding = handle.attributes["gtkOverflowBinding"] as? OverflowScrollBinding
            if (existingSw != null && binding != null) {
                val innerRoot = binding.innerRootPtr
                binding.disposeSignals()
                handle.attributes.remove("gtkOverflowBinding")
                handle.scrolledWindowPtr = null
                Gtk4DynamicBindings.gtkScrolledWindowSetChild(existingSw, null)
                GtkWidgetLifecycleBridge.swapLiveWidgetInParent(host, existingSw, innerRoot)
            }
            val livePtr = handle.realGtkWidgetPtr ?: return
            val shouldClip = overflowX != OverflowBehavior.VISIBLE || overflowY != OverflowBehavior.VISIBLE
            Gtk4DynamicBindings.gtkWidgetSetOverflow(
                livePtr,
                if (shouldClip) Gtk4DynamicBindings.GTK_OVERFLOW_HIDDEN else Gtk4DynamicBindings.GTK_OVERFLOW_VISIBLE
            )
            val layoutPtr = handle.containerLayoutBoxPtr ?: livePtr
            GtkCustomLayoutManager.requestRelayout(layoutPtr)
        }
    }

    fun setScrollPosition(
        host: DesktopBaseContainerNativeImpl<GtkWidgetHandle>,
        x: Int,
        y: Int
    ): Boolean {
        val handle = host.nativeWidget
        val ox = (handle.attributes["overflowXEnum"] as? OverflowBehavior) ?: OverflowBehavior.HIDDEN
        val oy = (handle.attributes["overflowYEnum"] as? OverflowBehavior) ?: OverflowBehavior.HIDDEN
        val maxX = max(0, host.getScrollWidth() - handle.bounds.width.coerceAtLeast(0))
        val maxY = max(0, host.getScrollHeight() - handle.bounds.height.coerceAtLeast(0))
        val targetX = if (ox == OverflowBehavior.CLIP || ox == OverflowBehavior.VISIBLE) 0 else x.coerceIn(0, maxX)
        val targetY = if (oy == OverflowBehavior.CLIP || oy == OverflowBehavior.VISIBLE) 0 else y.coerceIn(0, maxY)
        host.setStoredScrollPosition(targetX, targetY, fireListener = true)

        val binding = handle.attributes["gtkOverflowBinding"] as? OverflowScrollBinding
        if (binding != null && handle.scrolledWindowPtr != null) {
            applyScrollPositionToAdjustments(binding, targetX, targetY)
        } else {
            val layoutPtr = handle.containerLayoutBoxPtr ?: handle.realGtkWidgetPtr
            GtkCustomLayoutManager.requestRelayout(layoutPtr)
        }
        return true
    }

    fun releaseOverflowBinding(handle: GtkWidgetHandle) {
        (handle.attributes.remove("gtkOverflowBinding") as? OverflowScrollBinding)?.disposeSignals()
        handle.scrolledWindowPtr = null
    }

    private fun applyScrollPositionToAdjustments(binding: OverflowScrollBinding, x: Int, y: Int) {
        binding.syncingScroll = true
        try {
            binding.hAdjPtr?.let { Gtk4DynamicBindings.gtkAdjustmentSetValue(it, x.toDouble()) }
            binding.vAdjPtr?.let { Gtk4DynamicBindings.gtkAdjustmentSetValue(it, y.toDouble()) }
        } finally {
            binding.syncingScroll = false
        }
    }

    private fun mapGtkPolicy(policy: OverflowBehavior): Int = when (policy) {
        OverflowBehavior.SCROLL -> Gtk4DynamicBindings.GTK_POLICY_ALWAYS
        OverflowBehavior.AUTO -> Gtk4DynamicBindings.GTK_POLICY_AUTOMATIC
        OverflowBehavior.HIDDEN, OverflowBehavior.CLIP, OverflowBehavior.VISIBLE -> Gtk4DynamicBindings.GTK_POLICY_NEVER
    }
}
