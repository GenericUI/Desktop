@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.window.OverlayTitleBarChromeState
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.AppKit.NSAnimationContext
import platform.AppKit.NSApplication
import platform.AppKit.NSButton
import platform.AppKit.NSColor
import platform.AppKit.NSEvent
import platform.AppKit.NSEventMaskFlagsChanged
import platform.AppKit.NSEventModifierFlagOption
import platform.AppKit.NSFontWeightBold
import platform.AppKit.NSImage
import platform.AppKit.NSImageSymbolConfiguration
import platform.AppKit.NSImageView
import platform.AppKit.NSTrackingActiveAlways
import platform.AppKit.NSTrackingArea
import platform.AppKit.NSTrackingAssumeInside
import platform.AppKit.NSTrackingInVisibleRect
import platform.AppKit.NSTrackingMouseEnteredAndExited
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowDidBecomeKeyNotification
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowStyleMaskClosable
import platform.AppKit.NSWindowStyleMaskMiniaturizable
import platform.AppKit.NSWindowStyleMaskResizable
import platform.AppKit.NSWindowStyleMaskTitled
import platform.AppKit.NSWindowWillCloseNotification
import platform.AppKit.NSWindowZoomButton
import platform.Foundation.NSMakeRect
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSPoint
import platform.Foundation.NSRect
import platform.Foundation.NSSelectorFromString
import platform.darwin.NSObject
import kotlin.math.abs

/**
 * Custom AppKit view hosting genuine public `NSWindow.standardWindowButton(_:forStyleMask:)`
 * traffic light buttons for borderless square-cornered overlay and PiP windows on macOS.
 *
 * Uses zero private/undocumented AppKit APIs and preserves `zoomButton`'s native AppKit
 * tracking areas and system zoom expansion popover completely untouched.
 */
private const val DEFAULT_WIDTH_PT: Double = 78.0
private const val DEFAULT_HEIGHT_PT: Double = 28.0
private const val BUTTON_SIZE_PT: Double = 14.0
private const val LEADING_INSET_PT: Double = 9.0
private const val BUTTON_SPACING_PT: Double = 9.0
private const val GLYPH_POINT_SIZE_PT: Double = 8.0
private const val GLYPH_TINT_ALPHA: Double = 0.62
private const val FRAME_EPSILON_PT: Double = 0.5

private fun rectMatches(a: CValue<NSRect>, x: Double, y: Double, w: Double, h: Double): Boolean =
    a.useContents {
        abs(origin.x - x) < FRAME_EPSILON_PT &&
            abs(origin.y - y) < FRAME_EPSILON_PT &&
            abs(size.width - w) < FRAME_EPSILON_PT &&
            abs(size.height - h) < FRAME_EPSILON_PT
    }

private fun isScreenPointInsideRect(pt: CValue<NSPoint>, rect: CValue<NSRect>): Boolean {
    val (px, py) = pt.useContents { x to y }
    return rect.useContents {
        px >= origin.x && px <= origin.x + size.width &&
            py >= origin.y && py <= origin.y + size.height
    }
}

/**
 * Returns `true` when [hostWindow] has an active visible child/auxiliary popover window
 * (such as the macOS system green zoom button tiling/fullscreen expansion popover).
 */
internal fun hasActiveAuxiliaryPopoverWindow(hostWindow: NSWindow): Boolean {
    val children = hostWindow.childWindows
    if (children != null) {
        for (child in children) {
            val cw = child as? NSWindow ?: continue
            if (!isSameNsWindow(cw, hostWindow) && cw.isVisible()) {
                return true
            }
        }
    }
    val mouseLoc = NSEvent.mouseLocation
    val hostLevel = hostWindow.level
    for (winObj in NSApplication.sharedApplication.windows) {
        val w = winObj as? NSWindow ?: continue
        if (!isSameNsWindow(w, hostWindow) && w.isVisible() && isSameNsWindow(w.parentWindow, hostWindow)) {
            return true
        }
        if (!isSameNsWindow(w, hostWindow) &&
            w.isVisible() &&
            w.level > hostLevel &&
            isScreenPointInsideRect(mouseLoc, w.frame)
        ) {
            return true
        }
    }
    return false
}

internal class MacosNativeOverlayTrafficLightsView(
    private val hostWindow: NSWindow
) : NSView(NSMakeRect(0.0, 0.0, DEFAULT_WIDTH_PT, DEFAULT_HEIGHT_PT)) {

    internal val closeButton: NSButton?
    internal val minimizeButton: NSButton?
    internal val zoomButton: NSButton?

    private val closeGlyphView: NSImageView?
    private val minimizeGlyphView: NSImageView?
    private val zoomGlyphView: NSImageView?

    private val actionTarget = TrafficLightActionTarget(this)

    private var groupTrackingArea: NSTrackingArea? = null
    internal val currentGroupTrackingArea: NSTrackingArea?
        get() = groupTrackingArea
    private var lastTrackingWindow: NSWindow? = null
    private var flagsMonitor: Any? = null

    private var popoverPinned: Boolean = false
    private val popoverObserverTokens = mutableListOf<Any>()

    private var isGroupHovered: Boolean = false
    internal val isGroupHoveredForTest: Boolean
        get() = isGroupHovered
    private var isOptionHeld: Boolean = false
    private var currentIsFullscreen: Boolean = false
    private var currentBarHeightPt: Double = DEFAULT_HEIGHT_PT
    private var currentShowClose: Boolean = true
    private var currentShowMinimize: Boolean = true
    private var currentShowMaximize: Boolean = true
    private var currentTargetAlpha: Double = 1.0
    private var currentWindowWidthPt: Double = DEFAULT_WIDTH_PT
    private var currentIsRtl: Boolean = false

    private var hasAppliedChromeState: Boolean = false
    private var appliedIsFullscreen: Boolean = false
    private var appliedShouldShow: Boolean = false
    private var appliedTargetAlpha: Double = 1.0
    private var isFadeInFlight: Boolean = false
    private var inFlightShouldShow: Boolean = false
    private var inFlightTargetAlpha: Double = 1.0
    private var fadeGeneration: Long = 0L
    internal val currentFadeGeneration: Long
        get() = fadeGeneration
    private var disposed: Boolean = false

    var onHoverChanged: ((Boolean) -> Unit)? = null
    var onAuxiliaryPopoverDismissedOutside: (() -> Unit)? = null

    init {
        wantsLayer = true
        val styleMask = NSWindowStyleMaskTitled or
            NSWindowStyleMaskClosable or
            NSWindowStyleMaskMiniaturizable or
            NSWindowStyleMaskResizable
        closeButton = NSWindow.standardWindowButton(NSWindowCloseButton, forStyleMask = styleMask)
        minimizeButton = NSWindow.standardWindowButton(NSWindowMiniaturizeButton, forStyleMask = styleMask)
        zoomButton = NSWindow.standardWindowButton(NSWindowZoomButton, forStyleMask = styleMask)

        closeButton?.let { btn ->
            btn.setTarget(actionTarget)
            btn.setAction(NSSelectorFromString("handleClose:"))
            addSubview(btn)
        }
        minimizeButton?.let { btn ->
            btn.setTarget(actionTarget)
            btn.setAction(NSSelectorFromString("handleMinimize:"))
            addSubview(btn)
        }
        zoomButton?.let { btn ->
            btn.setTarget(actionTarget)
            btn.setAction(NSSelectorFromString("handleZoom:"))
            addSubview(btn)
        }

        closeGlyphView = closeButton?.let { attachGlyphView(it, "xmark") }
        minimizeGlyphView = minimizeButton?.let { attachGlyphView(it, "minus") }
        zoomGlyphView = zoomButton?.let { attachGlyphView(it, "arrow.up.left.and.arrow.down.right") }

        updateButtonLayout()
        updateGlyphVisibility()
        installGroupTrackingArea()
        installFlagsMonitor()
    }

    override fun isFlipped(): Boolean = true

    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        if (window != null && !disposed) {
            installGroupTrackingArea()
            installFlagsMonitor()
        } else {
            removeFlagsMonitor()
            removePopoverObservers()
        }
    }

    override fun updateTrackingAreas() {
        super.updateTrackingAreas()
        installGroupTrackingArea()
    }

    private fun installGroupTrackingArea() {
        val win = window
        val existing = groupTrackingArea
        if (existing != null && isSameNsWindow(win, lastTrackingWindow)) {
            return
        }
        existing?.let { removeTrackingArea(it) }
        var options = (NSTrackingMouseEnteredAndExited or
            NSTrackingActiveAlways or
            NSTrackingInVisibleRect)
        val alreadyInside = win != null && MacosViewInteractionController.isCurrentPointerInsideVisibleRect(this, win)
        if (alreadyInside) {
            options = options or NSTrackingAssumeInside
            if (!isGroupHovered && !isHidden() && currentTargetAlpha > 0.01) {
                isGroupHovered = true
                updateZoomGlyphSymbol()
                updateGlyphVisibility()
                onHoverChanged?.invoke(true)
            }
        }
        val area = NSTrackingArea(
            rect = bounds,
            options = options,
            owner = this,
            userInfo = null
        )
        addTrackingArea(area)
        groupTrackingArea = area
        lastTrackingWindow = win
    }

    private fun installFlagsMonitor() {
        if (flagsMonitor != null || disposed) return
        flagsMonitor = NSEvent.addLocalMonitorForEventsMatchingMask(NSEventMaskFlagsChanged) { event ->
            if (!disposed && event != null) {
                val optionNow = (event.modifierFlags and NSEventModifierFlagOption) != 0uL
                if (optionNow != isOptionHeld) {
                    isOptionHeld = optionNow
                    updateZoomGlyphSymbol()
                }
            }
            event
        }
    }

    private fun removeFlagsMonitor() {
        flagsMonitor?.let {
            NSEvent.removeMonitor(it)
            flagsMonitor = null
        }
    }

    private fun installPopoverDismissObservers() {
        removePopoverObservers()
        val nc = NSNotificationCenter.defaultCenter
        val mainQueue = NSOperationQueue.mainQueue
        val children = hostWindow.childWindows
        if (children != null) {
            for (child in children) {
                val cw = child as? NSWindow ?: continue
                if (!isSameNsWindow(cw, hostWindow) && cw.isVisible()) {
                    val token = nc.addObserverForName(
                        name = NSWindowWillCloseNotification,
                        `object` = cw,
                        queue = mainQueue
                    ) { _ ->
                        onAuxiliaryPopoverStateChanged()
                    }
                    popoverObserverTokens.add(token)
                }
            }
        }
        val keyToken = nc.addObserverForName(
            name = NSWindowDidBecomeKeyNotification,
            `object` = hostWindow,
            queue = mainQueue
        ) { _ ->
            onAuxiliaryPopoverStateChanged()
        }
        popoverObserverTokens.add(keyToken)
    }

    private fun removePopoverObservers() {
        if (popoverObserverTokens.isEmpty()) return
        val nc = NSNotificationCenter.defaultCenter
        for (token in popoverObserverTokens) {
            nc.removeObserver(token)
        }
        popoverObserverTokens.clear()
    }

    private fun onAuxiliaryPopoverStateChanged() {
        if (disposed || !popoverPinned) return
        if (hasActiveAuxiliaryPopoverWindow(hostWindow)) return
        popoverPinned = false
        removePopoverObservers()
        val win = window
        val stillInsideTrafficLights = win != null &&
            MacosViewInteractionController.isCurrentPointerInsideVisibleRect(this, win)
        if (!stillInsideTrafficLights) {
            onHoverChanged?.invoke(false)
            if (!isScreenPointInsideRect(NSEvent.mouseLocation, hostWindow.frame)) {
                onAuxiliaryPopoverDismissedOutside?.invoke()
            }
        }
    }

    private fun attachGlyphView(button: NSButton, symbolName: String): NSImageView {
        val imgView = object : NSImageView(NSMakeRect(0.0, 0.0, BUTTON_SIZE_PT, BUTTON_SIZE_PT)) {
            override fun hitTest(point: CValue<NSPoint>): NSView? = null
        }
        imgView.setImage(createSymbolImage(symbolName))
        imgView.contentTintColor = NSColor.blackColor.colorWithAlphaComponent(GLYPH_TINT_ALPHA)
        imgView.setHidden(true)
        button.addSubview(imgView)
        return imgView
    }

    private fun createSymbolImage(symbolName: String): NSImage? {
        val base = NSImage.imageWithSystemSymbolName(symbolName, accessibilityDescription = null) ?: return null
        val config = NSImageSymbolConfiguration.configurationWithPointSize(
            pointSize = GLYPH_POINT_SIZE_PT,
            weight = NSFontWeightBold
        )
        val configured = base.imageWithSymbolConfiguration(config) ?: base
        configured.setTemplate(true)
        return configured
    }

    private fun updateZoomGlyphSymbol() {
        val symbol = if (isOptionHeld) "plus" else "arrow.up.left.and.arrow.down.right"
        zoomGlyphView?.setImage(createSymbolImage(symbol))
    }

    private fun updateGlyphVisibility() {
        val showGroup = isGroupHovered && currentTargetAlpha > 0.01 && !currentIsFullscreen
        updateSingleGlyph(closeButton, closeGlyphView, showGroup)
        updateSingleGlyph(minimizeButton, minimizeGlyphView, showGroup)
        updateSingleGlyph(zoomButton, zoomGlyphView, showGroup)
    }

    private fun updateSingleGlyph(button: NSButton?, glyph: NSImageView?, showGroup: Boolean) {
        val visible = showGroup && button != null && button.isEnabled() && !button.isHidden()
        if (glyph != null && glyph.isHidden() == visible) {
            glyph.setHidden(!visible)
        }
    }

    override fun mouseEntered(event: NSEvent) {
        if (disposed) return
        if (popoverPinned) {
            popoverPinned = false
            removePopoverObservers()
        }
        isGroupHovered = true
        isOptionHeld = (event.modifierFlags and NSEventModifierFlagOption) != 0uL
        updateZoomGlyphSymbol()
        updateGlyphVisibility()
        onHoverChanged?.invoke(true)
    }

    override fun mouseExited(event: NSEvent) {
        if (disposed) return
        isGroupHovered = false
        updateGlyphVisibility()
        if (hasActiveAuxiliaryPopoverWindow(hostWindow)) {
            popoverPinned = true
            installPopoverDismissObservers()
            return
        }
        popoverPinned = false
        removePopoverObservers()
        onHoverChanged?.invoke(false)
    }

    internal fun onCloseClicked() {
        hostWindow.performClose(null)
    }

    internal fun onMinimizeClicked() {
        hostWindow.miniaturize(null)
    }

    internal fun onZoomClicked() {
        val optionDown = (NSEvent.modifierFlags and NSEventModifierFlagOption) != 0uL
        if (optionDown) {
            (hostWindow as? MacosHostWindow)?.toggleMaximizeOrRestore() ?: hostWindow.zoom(null)
        } else {
            hostWindow.toggleFullScreen(null)
        }
    }

    fun applyChromeState(
        state: OverlayTitleBarChromeState,
        windowWidth: Double,
        isRtl: Boolean
    ) {
        if (disposed) return
        currentIsFullscreen = state.isFullscreen
        currentBarHeightPt = state.heightPx.coerceAtLeast(24).toDouble()
        currentShowClose = state.showClose
        currentShowMinimize = state.showMinimize
        currentShowMaximize = state.showMaximize
        currentWindowWidthPt = windowWidth
        currentIsRtl = isRtl

        val targetAlpha = if (state.isFullscreen) {
            0.0
        } else if (state.visible) {
            state.alpha.coerceIn(0f, 1f).toDouble()
        } else {
            0.0
        }
        currentTargetAlpha = targetAlpha
        val shouldShow = !state.isFullscreen && state.visible && targetAlpha > 0.001

        updateButtonLayout()
        updateGlyphVisibility()

        val durationSec = if (state.transitionDurationMs <= 0) 0.0 else state.transitionDurationMs / 1000.0
        if (hasAppliedChromeState &&
            appliedIsFullscreen == state.isFullscreen &&
            appliedShouldShow == shouldShow &&
            abs(appliedTargetAlpha - targetAlpha) < 0.002 &&
            isHidden() == !shouldShow &&
            !isFadeInFlight
        ) {
            return
        }

        if (state.isFullscreen) {
            hasAppliedChromeState = true
            appliedIsFullscreen = true
            appliedShouldShow = false
            appliedTargetAlpha = 0.0
            isFadeInFlight = false
            popoverPinned = false
            removePopoverObservers()
            fadeGeneration++
            setAlphaValue(0.0)
            setHidden(true)
            return
        }

        if (isFadeInFlight &&
            inFlightShouldShow == shouldShow &&
            abs(inFlightTargetAlpha - targetAlpha) < 0.002
        ) {
            return
        }

        hasAppliedChromeState = true
        appliedIsFullscreen = false
        appliedShouldShow = shouldShow
        appliedTargetAlpha = targetAlpha

        if (shouldShow && isHidden()) {
            setHidden(false)
        }

        val myGen = ++fadeGeneration
        if (durationSec <= 0.0) {
            isFadeInFlight = false
            setAlphaValue(targetAlpha)
            if (!shouldShow && !isHidden()) {
                setHidden(true)
            }
        } else {
            isFadeInFlight = true
            inFlightShouldShow = shouldShow
            inFlightTargetAlpha = targetAlpha
            NSAnimationContext.runAnimationGroup({ ctx ->
                ctx?.duration = durationSec
                animator().setAlphaValue(targetAlpha)
            }, completionHandler = {
                if (!disposed && fadeGeneration == myGen) {
                    isFadeInFlight = false
                    if (!shouldShow && !isHidden()) {
                        setHidden(true)
                    }
                }
            })
        }
    }

    fun updateLayoutForWindowWidth(windowWidth: Double, isRtl: Boolean) {
        if (disposed) return
        currentWindowWidthPt = windowWidth
        currentIsRtl = isRtl
        updateButtonLayout()
    }

    private fun updateButtonLayout() {
        val visibleButtons = ArrayList<NSButton>(3)
        closeButton?.let { btn ->
            val hidden = !currentShowClose
            if (btn.isHidden() != hidden) btn.setHidden(hidden)
            if (currentShowClose) visibleButtons.add(btn)
        }
        minimizeButton?.let { btn ->
            val hidden = !currentShowMinimize
            if (btn.isHidden() != hidden) btn.setHidden(hidden)
            if (currentShowMinimize) visibleButtons.add(btn)
        }
        zoomButton?.let { btn ->
            val hidden = !currentShowMaximize
            if (btn.isHidden() != hidden) btn.setHidden(hidden)
            if (currentShowMaximize) visibleButtons.add(btn)
        }

        val ordered = if (currentIsRtl) visibleButtons.asReversed() else visibleButtons
        val count = ordered.size
        val barH = currentBarHeightPt
        val btnY = ((barH - BUTTON_SIZE_PT) * 0.5).coerceAtLeast(0.0)
        val groupW = if (count == 0) {
            0.0
        } else {
            LEADING_INSET_PT + count * BUTTON_SIZE_PT + (count - 1) * BUTTON_SPACING_PT + LEADING_INSET_PT
        }
        val frameX = if (currentIsRtl) (currentWindowWidthPt - groupW).coerceAtLeast(0.0) else 0.0
        if (!rectMatches(frame, frameX, 0.0, groupW, barH)) {
            setFrame(NSMakeRect(frameX, 0.0, groupW, barH))
        }

        var x = LEADING_INSET_PT
        for (btn in ordered) {
            if (!rectMatches(btn.frame, x, btnY, BUTTON_SIZE_PT, BUTTON_SIZE_PT)) {
                btn.setFrame(NSMakeRect(x, btnY, BUTTON_SIZE_PT, BUTTON_SIZE_PT))
            }
            x += BUTTON_SIZE_PT + BUTTON_SPACING_PT
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        removeFlagsMonitor()
        removePopoverObservers()
        groupTrackingArea?.let {
            removeTrackingArea(it)
            groupTrackingArea = null
        }
        lastTrackingWindow = null
        onHoverChanged = null
        onAuxiliaryPopoverDismissedOutside = null
        closeButton?.setTarget(null)
        minimizeButton?.setTarget(null)
        zoomButton?.setTarget(null)
        removeFromSuperview()
    }

    private class TrafficLightActionTarget(
        private val owner: MacosNativeOverlayTrafficLightsView
    ) : NSObject() {
        @ObjCAction
        fun handleClose(sender: NSObject?) {
            owner.onCloseClicked()
        }

        @ObjCAction
        fun handleMinimize(sender: NSObject?) {
            owner.onMinimizeClicked()
        }

        @ObjCAction
        fun handleZoom(sender: NSObject?) {
            owner.onZoomClicked()
        }
    }
}
