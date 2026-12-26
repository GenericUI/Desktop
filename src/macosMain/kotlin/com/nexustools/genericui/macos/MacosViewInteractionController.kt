@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopEventBubbler
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.PopupMouseCaptureManager
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.style.css.CssCursorValue
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.AppKit.NSCursor
import platform.AppKit.NSEvent
import platform.AppKit.NSEventModifierFlagCommand
import platform.AppKit.NSEventModifierFlagControl
import platform.AppKit.NSEventModifierFlagOption
import platform.AppKit.NSEventModifierFlagShift
import platform.AppKit.NSEventTypeLeftMouseDown
import platform.AppKit.NSEventTypeLeftMouseDragged
import platform.AppKit.NSEventTypeOtherMouseDown
import platform.AppKit.NSEventTypeOtherMouseDragged
import platform.AppKit.NSEventTypeRightMouseDown
import platform.AppKit.NSEventTypeRightMouseDragged
import platform.AppKit.NSGestureRecognizerStateBegan
import platform.AppKit.NSGestureRecognizerStateChanged
import platform.AppKit.NSMagnificationGestureRecognizer
import platform.AppKit.NSTrackingActiveAlways
import platform.AppKit.NSTrackingArea
import platform.AppKit.NSTrackingAssumeInside
import platform.AppKit.NSTrackingCursorUpdate
import platform.AppKit.NSTrackingInVisibleRect
import platform.AppKit.NSTrackingMouseEnteredAndExited
import platform.AppKit.NSTrackingMouseMoved
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowStyleMaskFullScreen
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSSelectorFromString
import platform.darwin.NSObject
import kotlin.math.hypot

private class MacosMagnifyGestureTarget(
    private val onMagnify: (NSMagnificationGestureRecognizer?) -> Unit
) : NSObject() {
    val actionSelector = NSSelectorFromString("handleMagnify:")

    @ObjCAction
    fun handleMagnify(sender: NSMagnificationGestureRecognizer?) {
        onMagnify(sender)
    }
}

internal fun resolveHoverInteractionController(view: NSView): MacosViewInteractionController? = when (view) {
    is MacosStyledButtonControl -> view.hoverInteractionController
    is MacosStyledContainerView -> view.hoverInteractionController
    is MacosContainerView -> view.hoverInteractionController
    is MacosStyledComponentView -> view.hoverInteractionController
    is MacosInteractiveSurfaceView -> view.hoverInteractionController
    is com.nexustools.genericui.macos.impl.MacosBadgeView -> view.hoverInteractionController
    is com.nexustools.genericui.macos.impl.MacosInteractiveLabelField -> view.hoverInteractionController
    is com.nexustools.genericui.macos.impl.MacosImageView -> view.hoverInteractionController
    is com.nexustools.genericui.macos.impl.MacosStyledTextInputHostView -> view.hoverInteractionController
    else -> null
}

internal class MacosViewInteractionController(
    private val owner: DesktopBaseNativeImpl<*>,
    private val view: NSView,
    private val hasWheelListener: () -> Boolean = { false }
) {
    private var trackingArea: NSTrackingArea? = null
    private var magnifyRecognizer: NSMagnificationGestureRecognizer? = null
    private var magnifyTarget: MacosMagnifyGestureTarget? = null
    private var lastTrackingWindow: NSWindow? = null
    private var lastTrackingInFullscreen: Boolean? = null
    private var lastTrackingWindowVisible: Boolean? = null
    var isPressed: Boolean = false
        private set
    private var pressWindowX: Double = 0.0
    private var pressWindowY: Double = 0.0
    private var draggedBeyondSlop: Boolean = false
    var isHovered: Boolean = false
        private set

    var onVisualStateChanged: (() -> Unit)? = null

    fun refreshTrackingAreas(force: Boolean = false) {
        val win = view.window
        val winVisible = win?.isVisible() == true
        val inFullscreen = ((win?.styleMask ?: 0uL) and NSWindowStyleMaskFullScreen) != 0uL
        val existing = trackingArea
        if (!force &&
            existing != null &&
            isSameNsWindow(win, lastTrackingWindow) &&
            inFullscreen == lastTrackingInFullscreen &&
            winVisible == lastTrackingWindowVisible
        ) {
            return
        }
        existing?.let { view.removeTrackingArea(it) }
        var options = NSTrackingMouseEnteredAndExited or
            NSTrackingMouseMoved or
            NSTrackingCursorUpdate or
            NSTrackingActiveAlways or
            NSTrackingInVisibleRect
        if (win != null && isCurrentPointerInsideVisibleRect(view, win)) {
            options = options or NSTrackingAssumeInside
        }
        val area = NSTrackingArea(
            rect = view.bounds,
            options = options,
            owner = view,
            userInfo = null
        )
        view.addTrackingArea(area)
        trackingArea = area
        lastTrackingWindow = win
        lastTrackingInFullscreen = inFullscreen
        lastTrackingWindowVisible = winVisible
        syncMagnificationGestureRecognizer()
    }

    fun clearTrackingArea() {
        trackingArea?.let { view.removeTrackingArea(it) }
        trackingArea = null
        magnifyRecognizer?.let { view.removeGestureRecognizer(it) }
        magnifyRecognizer = null
        lastTrackingWindow = null
        lastTrackingInFullscreen = null
        lastTrackingWindowVisible = null
    }

    private fun syncMagnificationGestureRecognizer() {
        if (hasAnyWheelListenerInChain()) {
            if (magnifyRecognizer == null) {
                val target = magnifyTarget ?: MacosMagnifyGestureTarget { recognizer ->
                    handleMagnifyGesture(recognizer)
                }.also { magnifyTarget = it }
                val recognizer = NSMagnificationGestureRecognizer(
                    target = target,
                    action = target.actionSelector
                )
                view.addGestureRecognizer(recognizer)
                magnifyRecognizer = recognizer
            }
        } else {
            magnifyRecognizer?.let {
                view.removeGestureRecognizer(it)
                magnifyRecognizer = null
            }
        }
    }

    private fun enclosingRootView(): MacosWindowRootView? =
        view.window?.contentView as? MacosWindowRootView

    private fun isCursorLocked(rootView: MacosWindowRootView?): Boolean =
        rootView?.isCursorLockedNow() == true || PointerDragManager.isCursorLocked

    fun applyCursorRects() {
        val rootView = enclosingRootView()
        if (isCursorLocked(rootView)) return
        val ownCursor = resolveDirectCursorForWidget(owner.nativeWidget) ?: return
        if (rootView != null && rootView.isUndecoratedChrome && !rootView.isWindowInFullscreen()) {
            val inset = MacosNativeWindowHost.UNDECORATED_RESIZE_EDGE_PT
            val (rx, ry, rw, rh) = rootView.bounds.useContents {
                listOf(origin.x, origin.y, size.width, size.height)
            }
            val interiorW = rw - 2.0 * inset
            val interiorH = rh - 2.0 * inset
            if (interiorW <= 0.0 || interiorH <= 0.0) return
            val interiorInRoot = NSMakeRect(rx + inset, ry + inset, interiorW, interiorH)
            val interiorInView = view.convertRect(interiorInRoot, fromView = rootView)
            val (vx1, vy1, vx2, vy2) = view.bounds.useContents {
                val x1 = minOf(origin.x, origin.x + size.width)
                val y1 = minOf(origin.y, origin.y + size.height)
                val x2 = maxOf(origin.x, origin.x + size.width)
                val y2 = maxOf(origin.y, origin.y + size.height)
                listOf(x1, y1, x2, y2)
            }
            val (ix1, iy1, ix2, iy2) = interiorInView.useContents {
                val x1 = minOf(origin.x, origin.x + size.width)
                val y1 = minOf(origin.y, origin.y + size.height)
                val x2 = maxOf(origin.x, origin.x + size.width)
                val y2 = maxOf(origin.y, origin.y + size.height)
                listOf(x1, y1, x2, y2)
            }
            val cx1 = maxOf(vx1, ix1)
            val cy1 = maxOf(vy1, iy1)
            val cx2 = minOf(vx2, ix2)
            val cy2 = minOf(vy2, iy2)
            val cw = cx2 - cx1
            val ch = cy2 - cy1
            if (cw > 0.0 && ch > 0.0) {
                view.addCursorRect(NSMakeRect(cx1, cy1, cw, ch), cursor = ownCursor.second)
            }
            return
        }
        view.addCursorRect(view.bounds, cursor = ownCursor.second)
    }

    fun handleCursorUpdate(event: NSEvent) {
        if (MacosNativeWindowHost.shouldIgnoreOsHoverEventInVisualTest(event)) return
        if (isCursorLocked(enclosingRootView())) return
        syncCursorForEvent(event, owner.nativeWidget, forceCheckCurrent = true)
    }

    private fun syncCursorForEvent(
        event: NSEvent,
        fallbackWidget: DesktopNativeWidget?,
        forceCheckCurrent: Boolean = false
    ) {
        val rootView = enclosingRootView()
        if (isCursorLocked(rootView)) return
        if (rootView != null) {
            if (!rootView.suppressCursorSync) {
                rootView.updateEffectiveCursorForWindowLocation(
                    locationInWindow = event.locationInWindow,
                    event = event,
                    forceCheckCurrent = forceCheckCurrent
                )
            }
            return
        }
        val winContent = view.window?.contentView
        if (winContent != null) {
            val ptInContent = winContent.convertPoint(event.locationInWindow, fromView = null)
            val sv = winContent.superview
            val ptInSuper = if (sv != null) winContent.convertPoint(ptInContent, toView = sv) else ptInContent
            val topmost = winContent.hitTest(ptInSuper)
            if (topmost != null && !isSameObjcObject(topmost, view)) {
                return
            }
        }
        val cursor = resolveEffectiveCursorForWidget(fallbackWidget)?.second ?: NSCursor.arrowCursor
        if (view.window?.isKeyWindow() == false && MacosCursorTranslator.isHiddenCursor(cursor)) {
            return
        }
        if (!MacosCursorTranslator.isSameCursor(NSCursor.currentCursor, cursor)) {
            cursor.set()
        }
    }

    private fun resolveDirectCursorForWidget(widget: DesktopNativeWidget): Pair<String, NSCursor>? {
        val customCursor = widget.attributes["customCursor"] as? CssCustomCursor
        val rawCss = widget.attributes["cursor"] as? String
        if (customCursor != null || !rawCss.isNullOrBlank()) {
            return MacosCursorTranslator.resolveCursor(
                rawCss = rawCss,
                customCursor = customCursor,
                isTextInput = false
            )
        }
        return null
    }

    private fun resolveEffectiveCursorForWidget(startWidget: DesktopNativeWidget?): Pair<String, NSCursor>? {
        var cur = startWidget
        while (cur != null) {
            resolveDirectCursorForWidget(cur)?.let { return it }
            cur = cur.parentWidget
        }
        return null
    }

    fun resolveCssCursor(): CssCursorValue? {
        val custom = owner.nativeWidget.attributes["customCursor"] as? CssCustomCursor
        if (custom != null) return custom
        val raw = owner.nativeWidget.attributes["cursor"] as? String ?: return null
        return CssCursor.fromCss(raw)
    }

    fun handleMouseDown(event: NSEvent, buttonIndex: Int = 0) {
        if (!owner.nativeWidget.enabled || owner.isPointerInteractionDisabled()) return
        val pe = toPointerEvent(event, button = buttonIndex, clickCount = event.clickCount.toInt())
        if (PopupMouseCaptureManager.interceptPointerDown(pe.screenX, pe.screenY, owner.nativeWidget)) {
            isPressed = false
            return
        }
        if (buttonIndex == 0 && event.type == NSEventTypeLeftMouseDown) {
            MacosNativeWindowHost.recordLeftMouseDownEvent(view.window, event)
        }
        isPressed = true
        draggedBeyondSlop = false
        pressWindowX = pe.screenX.toDouble()
        pressWindowY = pe.screenY.toDouble()
        DesktopEventBubbler.dispatchPointerDown(owner, pe)
        onVisualStateChanged?.invoke()
    }

    fun handleMouseDragged(event: NSEvent, buttonIndex: Int = 0) {
        val pe = toPointerEvent(event, button = buttonIndex, clickCount = event.clickCount.toInt())
        val wasPressed = isPressed
        if (wasPressed) {
            val dist = hypot(pe.screenX.toDouble() - pressWindowX, pe.screenY.toDouble() - pressWindowY)
            if (dist >= 5.0) {
                draggedBeyondSlop = true
            }
        }
        GenericUiThreading.runOnLogic {
            if (PointerDragManager.isDragging) {
                PointerDragManager.notifyGlobalPointerMove(pe, coordinatesAreTargetLocal = false)
            } else if (wasPressed) {
                DesktopEventBubbler.dispatchPointerMove(owner, pe)
            }
        }
    }

    fun handleMouseUp(event: NSEvent, buttonIndex: Int = 0) {
        if (buttonIndex == 0) {
            MacosNativeWindowHost.clearLeftMouseDownEvent(view.window)
        }
        val pe = toPointerEvent(event, button = buttonIndex, clickCount = event.clickCount.toInt())
        val wasPressed = isPressed
        val hadDrag = draggedBeyondSlop
        isPressed = false
        draggedBeyondSlop = false
        var wasDragging = PointerDragManager.isDragging

        GenericUiThreading.runOnLogic {
            if (PointerDragManager.isDragging) {
                wasDragging = true
                PointerDragManager.notifyGlobalPointerUp(pe, coordinatesAreTargetLocal = false)
            }
        }

        if (PopupMouseCaptureManager.interceptPointerUp(pe.screenX, pe.screenY, owner.nativeWidget)) {
            onVisualStateChanged?.invoke()
            return
        }

        if (wasPressed) {
            DesktopEventBubbler.dispatchPointerUp(owner, pe)
            val inside = isPointInsideView(pe.x.toDouble(), pe.y.toDouble())
            if (inside && !hadDrag && !wasDragging && buttonIndex == 0 && !owner.isPointerInteractionDisabled() && owner.nativeWidget.enabled) {
                if (event.clickCount >= 2L) {
                    DesktopEventBubbler.dispatchDoubleClick(owner)
                } else {
                    DesktopEventBubbler.dispatchClick(owner)
                }
            }
            onVisualStateChanged?.invoke()
        }
    }

    fun handleRightMouseDown(event: NSEvent) {
        if (!owner.nativeWidget.enabled || owner.isPointerInteractionDisabled()) return
        val pe = toPointerEvent(event, button = 2, clickCount = event.clickCount.toInt())
        DesktopEventBubbler.dispatchContextMenu(owner, pe)
    }

    private fun shouldIgnoreStaleHoverEvent(event: NSEvent): Boolean {
        val win = view.window ?: return false
        val hostWin = win as? MacosHostWindow
        if (win.inLiveResize ||
            hostWin?.isPerformingNativeZoom == true ||
            hostWin?.isTransitioningFullscreen == true ||
            hostWin?.isAnimatingMaximize == true
        ) {
            return true
        }
        if (MacosNativeWindowHost.visualTestMode) return false
        if (NSEvent.pressedMouseButtons != 0uL) return false
        if (!isSameNsWindow(event.window, win) || !win.isVisible()) return false
        val mousePt = NSEvent.mouseLocation
        val (mx, my) = mousePt.useContents { x to y }
        val insideWin = win.frame.useContents {
            mx >= origin.x - 1.0 && mx <= origin.x + size.width + 1.0 &&
                my >= origin.y - 1.0 && my <= origin.y + size.height + 1.0
        }
        if (!insideWin) return true
        if (hasActiveAuxiliaryPopoverWindow(win)) return false
        val topWinNumber = NSWindow.windowNumberAtPoint(mousePt, belowWindowWithWindowNumber = 0L)
        if (MacosNativeWindowHost.isWindowOccludedAtScreenPoint(win, topWinNumber, mousePt)) {
            return true
        }
        return false
    }

    fun handleMouseEntered(event: NSEvent) {
        if (MacosNativeWindowHost.shouldIgnoreOsHoverEventInVisualTest(event)) return
        if (shouldIgnoreStaleHoverEvent(event)) return
        enclosingRootView()?.reconcileExitedHoverViewsBeforeEnter(view, event = event)
        applyReconciledHover(hovered = true, event = event)
    }

    fun handleMouseExited(event: NSEvent) {
        if (MacosNativeWindowHost.shouldIgnoreOsHoverEventInVisualTest(event)) return
        enclosingRootView()?.removeHoveredViewFromChain(view)
        applyReconciledHover(hovered = false, event = event)
    }

    internal fun applyReconciledHover(hovered: Boolean, event: NSEvent? = null) {
        val effectiveHovered = hovered && !owner.isDisposed && !owner.isPointerInteractionDisabled()
        val expectedOwnerHovered = effectiveHovered && owner.nativeWidget.enabled
        if (isHovered == effectiveHovered && owner.isHoveredState() == expectedOwnerHovered) {
            return
        }
        val hoverChanged = isHovered != effectiveHovered
        isHovered = effectiveHovered
        val pe = if (event != null) {
            toPointerEvent(event, button = 0)
        } else {
            val rootView = enclosingRootView()
            val hasKnown = rootView != null &&
                rootView.lastKnownClientX.isFinite() &&
                rootView.lastKnownClientY.isFinite()
            val (lx, ly) = if (hasKnown) {
                view.convertPoint(
                    NSMakePoint(rootView!!.lastKnownClientX, rootView.lastKnownClientY),
                    fromView = rootView
                ).useContents { x.toFloat() to y.toFloat() }
            } else {
                0f to 0f
            }
            val sx = if (hasKnown) rootView!!.lastKnownClientX.toFloat() else lx
            val sy = if (hasKnown) rootView!!.lastKnownClientY.toFloat() else ly
            PointerEvent(
                x = lx,
                y = ly,
                screenX = sx,
                screenY = sy,
                button = 0,
                isLayoutReconciled = true
            )
        }
        if (hoverChanged) {
            if (effectiveHovered) {
                if (event != null) {
                    syncCursorForEvent(event, owner.nativeWidget)
                }
                owner.dispatchPointerEnter(pe)
            } else {
                val rootView = enclosingRootView()
                if (event != null && !isCursorLocked(rootView) && !PointerDragManager.isDragging && rootView == null) {
                    syncCursorForEvent(event, owner.nativeWidget.parentWidget)
                }
                owner.dispatchPointerLeave(pe)
            }
        }
        if (onVisualStateChanged != null) {
            onVisualStateChanged?.invoke()
        } else {
            owner.setHoveredState(effectiveHovered)
        }
    }

    fun handleMouseMoved(event: NSEvent) {
        if (MacosNativeWindowHost.shouldIgnoreOsHoverEventInVisualTest(event)) return
        val rootView = enclosingRootView()
        if (!MacosNativeWindowHost.visualTestMode &&
            PointerDragManager.isDragging &&
            NSEvent.pressedMouseButtons == 0uL
        ) {
            if (!shouldIgnoreStaleHoverEvent(event)) {
                rootView?.reconcileHoverForWindowLocation(event.locationInWindow, event = event)
                val pe = toPointerEvent(event, button = 0)
                GenericUiThreading.runOnLogic {
                    if (PointerDragManager.isDragging) {
                        PointerDragManager.notifyGlobalPointerUp(pe, coordinatesAreTargetLocal = false)
                    }
                    owner.dispatchPointerMove(pe)
                }
                if (rootView != null && !rootView.suppressCursorSync && !isCursorLocked(rootView)) {
                    rootView.updateEffectiveCursorForWindowLocation(event.locationInWindow, event = event)
                }
            }
            return
        }
        if (!PointerDragManager.isDragging && shouldIgnoreStaleHoverEvent(event)) return
        if (rootView != null && !PointerDragManager.isDragging) {
            rootView.reconcileHoverForWindowLocation(event.locationInWindow, event = event)
        }
        if (rootView != null && !rootView.suppressCursorSync && !isCursorLocked(rootView)) {
            rootView.updateEffectiveCursorForWindowLocation(event.locationInWindow, event = event)
        }
        val pe = toPointerEvent(event, button = 0)
        if (PointerDragManager.isDragging) {
            GenericUiThreading.runOnLogic {
                if (PointerDragManager.isDragging) {
                    PointerDragManager.notifyGlobalPointerMove(pe, coordinatesAreTargetLocal = false)
                } else {
                    owner.dispatchPointerMove(pe)
                }
            }
            return
        }
        owner.dispatchPointerMove(pe)
    }

    private fun implHasWheelListener(impl: DesktopBaseNativeImpl<*>): Boolean =
        impl.hasWheelListenerAttached()

    private fun hasAnyWheelListenerInChain(): Boolean {
        if (hasWheelListener()) return true
        var cur: DesktopNativeWidget? = owner.nativeWidget.parentWidget
        while (cur != null) {
            val impl = cur.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
            if (impl != null &&
                impl.nativeWidget.enabled &&
                !impl.isPointerInteractionDisabled() &&
                implHasWheelListener(impl)
            ) {
                return true
            }
            cur = cur.parentWidget
        }
        return false
    }

    fun handleScrollWheel(event: NSEvent): Boolean {
        if (!owner.nativeWidget.enabled || owner.isPointerInteractionDisabled() || !hasAnyWheelListenerInChain()) {
            return false
        }
        val (lx, ly) = view.convertPoint(event.locationInWindow, fromView = null).useContents { x.toFloat() to y.toFloat() }
        val mod = event.modifierFlags
        val mode = if (event.hasPreciseScrollingDeltas) WheelEvent.DeltaMode.PIXEL else WheelEvent.DeltaMode.LINE
        val rawDx = (-event.scrollingDeltaX).toFloat()
        val rawDy = (-event.scrollingDeltaY).toFloat()
        val wheel = WheelEvent(
            x = lx,
            y = ly,
            deltaX = WheelEvent.normalizeDelta(rawDx, mode),
            deltaY = WheelEvent.normalizeDelta(rawDy, mode),
            shiftKey = (mod and NSEventModifierFlagShift) != 0uL,
            ctrlKey = (mod and NSEventModifierFlagControl) != 0uL,
            altKey = (mod and NSEventModifierFlagOption) != 0uL,
            metaKey = (mod and NSEventModifierFlagCommand) != 0uL,
            deltaMode = WheelEvent.DeltaMode.PIXEL
        )
        DesktopEventBubbler.dispatchWheel(owner, wheel)
        return true
    }

    fun magnifyWithEvent(event: NSEvent): Boolean = handleMagnifyWithEvent(event)

    fun handleMagnifyWithEvent(event: NSEvent): Boolean {
        if (!owner.nativeWidget.enabled || owner.isPointerInteractionDisabled() || !hasAnyWheelListenerInChain()) {
            return false
        }
        val mag = event.magnification
        if (!mag.isFinite() || mag == 0.0) return false
        val (lx, ly) = view.convertPoint(event.locationInWindow, fromView = null).useContents { x.toFloat() to y.toFloat() }
        dispatchMagnification(lx, ly, mag, event.modifierFlags)
        return true
    }

    private fun handleMagnifyGesture(recognizer: NSMagnificationGestureRecognizer?) {
        val r = recognizer ?: return
        if (!owner.nativeWidget.enabled || owner.isPointerInteractionDisabled() || !hasAnyWheelListenerInChain()) {
            return
        }
        val state = r.state
        if (state != NSGestureRecognizerStateBegan && state != NSGestureRecognizerStateChanged) {
            return
        }
        val mag = r.magnification
        if (!mag.isFinite() || mag == 0.0) return
        r.magnification = 0.0
        val (lx, ly) = r.locationInView(view).useContents { x.toFloat() to y.toFloat() }
        dispatchMagnification(lx, ly, mag, NSEvent.modifierFlags)
    }

    private fun dispatchMagnification(lx: Float, ly: Float, magnificationDelta: Double, mod: ULong) {
        val wheel = WheelEvent(
            x = lx,
            y = ly,
            deltaX = 0f,
            deltaY = (-magnificationDelta * 120.0).toFloat(),
            shiftKey = (mod and NSEventModifierFlagShift) != 0uL,
            ctrlKey = true,
            altKey = (mod and NSEventModifierFlagOption) != 0uL,
            metaKey = (mod and NSEventModifierFlagCommand) != 0uL,
            deltaMode = WheelEvent.DeltaMode.PIXEL,
            isPinchGesture = true,
            magnification = magnificationDelta.toFloat()
        )
        DesktopEventBubbler.dispatchWheel(owner, wheel)
    }

    private fun toPointerEvent(event: NSEvent, button: Int, clickCount: Int = 1): PointerEvent {
        val locInWindow = event.locationInWindow
        val (lx, ly) = view.convertPoint(locInWindow, fromView = null).useContents { x.toFloat() to y.toFloat() }
        val rootView = view.window?.contentView
        val (wx, wy) = if (rootView != null) {
            rootView.convertPoint(locInWindow, fromView = null).useContents { x.toFloat() to y.toFloat() }
        } else {
            lx to ly
        }
        val mod = event.modifierFlags
        val pressure = when (event.type) {
            NSEventTypeLeftMouseDown,
            NSEventTypeLeftMouseDragged,
            NSEventTypeRightMouseDown,
            NSEventTypeRightMouseDragged,
            NSEventTypeOtherMouseDown,
            NSEventTypeOtherMouseDragged -> event.pressure
            else -> if (isPressed) 0.5f else 0f
        }
        return PointerEvent(
            x = lx,
            y = ly,
            screenX = wx,
            screenY = wy,
            button = button,
            buttonsMask = if (isPressed) (1 shl button) else 0,
            pressure = pressure,
            shiftKey = (mod and NSEventModifierFlagShift) != 0uL,
            ctrlKey = (mod and NSEventModifierFlagControl) != 0uL,
            altKey = (mod and NSEventModifierFlagOption) != 0uL,
            metaKey = (mod and NSEventModifierFlagCommand) != 0uL,
            clickCount = clickCount.coerceAtLeast(1)
        )
    }

    private fun isPointInsideView(x: Double, y: Double): Boolean =
        view.bounds.useContents {
            x >= origin.x && y >= origin.y &&
                x <= origin.x + size.width && y <= origin.y + size.height
        }

    companion object {
        internal fun isCurrentPointerInsideVisibleRect(view: NSView, win: NSWindow?): Boolean {
            if (MacosNativeWindowHost.visualTestMode) return false
            if (win == null || !win.isVisible()) return false
            val visible = view.visibleRect
            val (vx, vy, vw, vh) = visible.useContents {
                listOf(origin.x, origin.y, size.width, size.height)
            }
            if (vw <= 0.0 || vh <= 0.0) return false
            val winPt = win.convertPointFromScreen(NSEvent.mouseLocation)
            val viewPt = view.convertPoint(winPt, fromView = null)
            return viewPt.useContents {
                x >= vx && y >= vy && x <= vx + vw && y <= vy + vh
            }
        }

        internal fun toRootWindowPointerEvent(rootView: NSView, event: NSEvent, button: Int = 0): PointerEvent {
            val (wx, wy) = rootView.convertPoint(event.locationInWindow, fromView = null).useContents { x.toFloat() to y.toFloat() }
            val mod = event.modifierFlags
            return PointerEvent(
                x = wx,
                y = wy,
                screenX = wx,
                screenY = wy,
                button = button,
                buttonsMask = 1 shl button,
                pressure = event.pressure,
                shiftKey = (mod and NSEventModifierFlagShift) != 0uL,
                ctrlKey = (mod and NSEventModifierFlagControl) != 0uL,
                altKey = (mod and NSEventModifierFlagOption) != 0uL,
                metaKey = (mod and NSEventModifierFlagCommand) != 0uL,
                clickCount = event.clickCount.toInt().coerceAtLeast(1)
            )
        }
    }
}
