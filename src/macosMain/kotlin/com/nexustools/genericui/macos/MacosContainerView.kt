@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import kotlinx.cinterop.CValue
import platform.AppKit.NSEvent
import platform.AppKit.NSView
import platform.CoreGraphics.CGPoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSRect

internal class MacosContainerView(
    private val owner: MacosContainerNativeImpl,
    frameRect: CValue<NSRect> = NSMakeRect(0.0, 0.0, 0.0, 0.0)
) : NSView(frameRect) {

    val surfaceSupport = MacosSurfaceLayerSupport(this)
    private val interactionController = MacosViewInteractionController(owner, this) { owner.hasWheelListener() }
    val hoverInteractionController: MacosViewInteractionController
        get() = interactionController
    var interactiveSurfaceView: MacosInteractiveSurfaceView? = null
    internal var isClippingOverflow: Boolean = false

    init {
        setWantsLayer(true)
        setAutoresizesSubviews(false)
        setPostsFrameChangedNotifications(false)
    }

    override fun isFlipped(): Boolean = true

    override fun wantsUpdateLayer(): Boolean = true

    override fun updateLayer() {
        // Surface layers are updated eagerly on visual/state/window-attach passes.
    }

    internal fun resyncChildZOrderIfAttached() {
        owner.resyncChildZOrderOnWindowAttach()
    }

    override fun acceptsFirstMouse(event: NSEvent?): Boolean = true

    override fun mouseDownCanMoveWindow(): Boolean = isWithinOverlayTitleBarNonControlArea(this)

    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        val win = window
        if (win != null && surfaceSupport.activeBackdropFilter != null) {
            surfaceSupport.refreshBackdropUnderlayIfNeeded(force = false)
        }
        if (win != null) {
            owner.syncSurfaceVisualsOnWindowAttach()
            owner.resyncChildZOrderOnWindowAttach()
        }
        if (owner.nativeWidget.hasCursorAttr) {
            win?.invalidateCursorRectsForView(this)
        }
    }

    override fun layout() {
        super.layout()
        owner.syncGlassBackdropFrameOnLayout()
        surfaceSupport.refreshBackdropUnderlayFromLayout()
    }

    override fun hitTest(point: CValue<CGPoint>): NSView? {
        if (isHidden() || alphaValue <= 0.004) return null
        val hit = super.hitTest(point)
        if (hit == null) {
            return if (!isClippingOverflow) {
                MacosAppKitDispatch.hitTestOverflowChildren(this, point)
            } else {
                null
            }
        }
        if (hit === this && !isClippingOverflow) {
            MacosAppKitDispatch.hitTestOverflowChildren(this, point)?.let { return it }
        }
        if (owner.nativeWidget.isSelfPointerEventsNone()) {
            if (hit == this || MacosFocusSupport.shouldPassThroughPointerHit(hit, this)) {
                return null
            }
        } else if (
            owner.nativeWidget.attributes["hitTestEmptySpace"]?.toString()?.equals("pass-through", ignoreCase = true) == true &&
            hit == this
        ) {
            return null
        }
        return hit
    }

    override fun updateTrackingAreas() {
        super.updateTrackingAreas()
        interactionController.refreshTrackingAreas()
    }

    override fun resetCursorRects() {
        interactionController.applyCursorRects()
    }

    override fun cursorUpdate(event: NSEvent) {
        interactionController.handleCursorUpdate(event)
    }

    override fun mouseDown(event: NSEvent) {
        if (handleOverlayTitleBarMouseDown(this, event)) {
            return
        }
        interactionController.handleMouseDown(event, buttonIndex = 0)
    }

    override fun mouseDragged(event: NSEvent) {
        interactionController.handleMouseDragged(event, buttonIndex = 0)
    }

    override fun mouseUp(event: NSEvent) {
        interactionController.handleMouseUp(event, buttonIndex = 0)
    }

    override fun rightMouseDown(event: NSEvent) {
        interactionController.handleRightMouseDown(event)
    }

    override fun mouseEntered(event: NSEvent) {
        interactionController.handleMouseEntered(event)
    }

    override fun mouseExited(event: NSEvent) {
        interactionController.handleMouseExited(event)
    }

    override fun mouseMoved(event: NSEvent) {
        interactionController.handleMouseMoved(event)
    }

    override fun scrollWheel(event: NSEvent) {
        if (!interactionController.handleScrollWheel(event)) {
            super.scrollWheel(event)
        }
    }
}
