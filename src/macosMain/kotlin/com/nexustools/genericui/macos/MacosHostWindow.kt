@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import kotlinx.cinterop.CValue
import kotlinx.cinterop.interpretObjCPointerOrNull
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.useContents
import platform.AppKit.NSAnimationContext
import platform.AppKit.NSApplication
import platform.AppKit.NSBackingStoreType
import platform.AppKit.NSEvent
import platform.AppKit.NSEventModifierFlagFunction
import platform.AppKit.NSEventTypeCursorUpdate
import platform.AppKit.NSEventTypeKeyDown
import platform.AppKit.NSEventTypeMouseEntered
import platform.AppKit.NSEventTypeMouseExited
import platform.AppKit.NSEventTypeMouseMoved
import platform.AppKit.NSFloatingWindowLevel
import platform.AppKit.NSNormalWindowLevel
import platform.AppKit.NSResponder
import platform.AppKit.NSScreen
import platform.AppKit.NSTitlebarSeparatorStyle
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowCloseButton
import platform.AppKit.NSWindowDelegateProtocol
import platform.AppKit.NSWindowCollectionBehaviorFullScreenAuxiliary
import platform.AppKit.NSWindowCollectionBehaviorFullScreenNone
import platform.AppKit.NSWindowCollectionBehaviorFullScreenPrimary
import platform.AppKit.NSWindowDocumentIconButton
import platform.AppKit.NSWindowMiniaturizeButton
import platform.AppKit.NSWindowOrderingMode
import platform.AppKit.NSWindowOut
import platform.AppKit.NSWindowStyleMask
import platform.AppKit.NSWindowStyleMaskBorderless
import platform.AppKit.NSWindowStyleMaskClosable
import platform.AppKit.NSWindowStyleMaskFullScreen
import platform.AppKit.NSWindowStyleMaskFullSizeContentView
import platform.AppKit.NSWindowStyleMaskMiniaturizable
import platform.AppKit.NSWindowStyleMaskResizable
import platform.AppKit.NSWindowStyleMaskTitled
import platform.AppKit.NSWindowTitleHidden
import platform.AppKit.NSWindowTitleVisible
import platform.AppKit.NSWindowZoomButton
import platform.AppKit.NSWorkspace
import platform.AppKit.accessibilityDisplayShouldReduceMotion
import platform.Foundation.NSMakePoint
import platform.Foundation.NSMakeRect
import platform.Foundation.NSMakeSize
import platform.Foundation.NSRect
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSSize
import platform.Foundation.NSUserDefaults
import platform.QuartzCore.CAMediaTimingFunction
import platform.QuartzCore.kCAMediaTimingFunctionEaseInEaseOut
import platform.darwin.NSInteger
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

internal val UNDECORATED_WINDOWED_STYLE_MASK: NSWindowStyleMask =
    NSWindowStyleMaskBorderless or
        NSWindowStyleMaskClosable or
        NSWindowStyleMaskMiniaturizable or
        NSWindowStyleMaskResizable

internal val UNDECORATED_TRANSITION_STYLE_MASK: NSWindowStyleMask =
    NSWindowStyleMaskTitled or
        NSWindowStyleMaskClosable or
        NSWindowStyleMaskMiniaturizable or
        NSWindowStyleMaskResizable or
        NSWindowStyleMaskFullSizeContentView

/**
 * Custom AppKit [NSWindow] subclass enabling key/main activation, native 8-edge resize, miniaturize,
 * and smooth macOS Spaces fullscreen transitions for undecorated full-size-content-view windows
 * with hidden standard traffic-light buttons.
 */
internal class MacosHostWindow(
    contentRect: CValue<NSRect>,
    styleMask: NSWindowStyleMask,
    backing: NSBackingStoreType,
    defer: Boolean,
    var isToolModal: Boolean = false,
    var isUndecoratedHostWindow: Boolean = false
) : NSWindow(
    contentRect = contentRect,
    styleMask = styleMask,
    backing = backing,
    defer = defer
) {
    private var preFullscreenFrame: CValue<NSRect>? = null
    private var preFullscreenAlwaysOnTop: Boolean = false
    private var preFullscreenWindowLevel: Long = NSNormalWindowLevel
    private var preFullscreenAspectRatio: CValue<NSSize>? = null
    internal var isTransitioningFullscreen: Boolean = false
        private set
    internal var isExitingFullscreen: Boolean = false
        private set
    internal var isClosingWindow: Boolean = false
    private var didReceiveWillFullscreenCallback: Boolean = false
    internal var isUndecoratedMaximized: Boolean = false
        private set
    internal var isAnimatingMaximize: Boolean = false
        private set
    private var maximizeAnimationGeneration: Long = 0L
    private var preZoomFrame: CValue<NSRect>? = null
    private var preZoomAspectRatio: CValue<NSSize>? = null
    internal var onMaximizedStateChanged: ((Boolean) -> Unit)? = null
    internal var onFullscreenTransitionFailed: (() -> Unit)? = null
    internal var onPerformKeyEquivalent: ((NSEvent) -> Boolean)? = null
    internal var onHostKeyDown: ((NSEvent) -> Boolean)? = null
    internal var onHostKeyUp: ((NSEvent) -> Boolean)? = null
    internal var forceActiveKeyAppearanceForCapture: Boolean = false
    internal var isPerformingNativeZoom: Boolean = false
    internal var usesSquareWindowCorners: Boolean = false

    private fun isPureBorderlessHostWindow(): Boolean =
        isUndecoratedHostWindow && !isToolModal

    init {
        if (isPureBorderlessHostWindow()) {
            applyUndecoratedChromeAttributes()
            hideStandardWindowButtons()
        }
    }

    override fun isKeyWindow(): Boolean =
        if (forceActiveKeyAppearanceForCapture) true else super.isKeyWindow()

    override fun isMainWindow(): Boolean =
        if (forceActiveKeyAppearanceForCapture) true else super.isMainWindow()

    override fun canBecomeKeyWindow(): Boolean = true

    override fun canBecomeMainWindow(): Boolean = !isToolModal

    override fun isZoomed(): Boolean =
        if (isPureBorderlessHostWindow()) isUndecoratedMaximized else super.isZoomed()

    internal fun suspendAspectRatioForNativeZoom() {
        val curAspect = contentAspectRatio
        val nonZero = curAspect.useContents {
            if (width > 0.0 && height > 0.0) curAspect else null
        }
        if (nonZero != null) {
            preZoomAspectRatio = nonZero
        }
        setContentAspectRatio(NSMakeSize(0.0, 0.0))
        setResizeIncrements(NSMakeSize(1.0, 1.0))
    }

    private fun restorePreZoomAspectRatioAfterNativeZoom() {
        val restoreAspect = preZoomAspectRatio
        preZoomAspectRatio = null
        if (restoreAspect != null &&
            !isClosingWindow &&
            (styleMask and NSWindowStyleMaskFullScreen) == 0UL &&
            !super.isZoomed()
        ) {
            contentAspectRatio = restoreAspect
        }
    }

    override fun performZoom(sender: Any?) {
        if (isPureBorderlessHostWindow()) {
            toggleMaximizeOrRestore()
            return
        }
        super.performZoom(sender)
    }

    override fun performKeyEquivalent(event: NSEvent): Boolean {
        if (event.type == NSEventTypeKeyDown && onPerformKeyEquivalent?.invoke(event) == true) {
            return true
        }
        return super.performKeyEquivalent(event)
    }

    override fun keyDown(event: NSEvent) {
        if (onHostKeyDown?.invoke(event) == true) {
            return
        }
        super.keyDown(event)
    }

    override fun keyUp(event: NSEvent) {
        if (onHostKeyUp?.invoke(event) == true) {
            return
        }
        super.keyUp(event)
    }

    override fun sendEvent(event: NSEvent) {
        if (MacosNativeWindowHost.visualTestMode) {
            val evType = event.type
            if (evType == NSEventTypeMouseMoved ||
                evType == NSEventTypeMouseEntered ||
                evType == NSEventTypeMouseExited ||
                evType == NSEventTypeCursorUpdate
            ) {
                return
            }
        }
        if (event.type == NSEventTypeKeyDown &&
            (event.modifierFlags and NSEventModifierFlagFunction) != 0uL &&
            MacosKeyTranslator.isEditableTextResponder(firstResponder) &&
            onPerformKeyEquivalent?.invoke(event) == true
        ) {
            return
        }
        super.sendEvent(event)
    }

    override fun close() {
        isClosingWindow = true
        isTransitioningFullscreen = false
        isExitingFullscreen = false
        isAnimatingMaximize = false
        maximizeAnimationGeneration++
        onMaximizedStateChanged = null
        onFullscreenTransitionFailed = null
        onPerformKeyEquivalent = null
        onHostKeyDown = null
        onHostKeyUp = null
        super.close()
    }

    override fun makeFirstResponder(aResponder: NSResponder?): Boolean {
        if (aResponder != null && MacosFocusSupport.isResponderInNonFocusableSubtree(aResponder)) {
            return false
        }
        return MacosFocusSupport.withResponderTransition {
            super.makeFirstResponder(aResponder)
        }
    }

    override fun miniaturize(sender: Any?) {
        if (isClosingWindow) return
        isAnimatingMaximize = false
        maximizeAnimationGeneration++
        if (isPureBorderlessHostWindow()) {
            val desiredMask = UNDECORATED_TRANSITION_STYLE_MASK or (styleMask and NSWindowStyleMaskFullScreen)
            if (styleMask != desiredMask) {
                val savedFrame = frame
                styleMask = desiredMask
                setFrame(savedFrame, display = false)
                syncContentViewFillsWindowFrame()
            }
            applyUndecoratedChromeAttributes()
            hideStandardWindowButtons()
        }
        if (level > NSNormalWindowLevel && level <= NSFloatingWindowLevel) {
            level = NSNormalWindowLevel
        }
        super.miniaturize(sender)
    }

    override fun deminiaturize(sender: Any?) {
        super.deminiaturize(sender)
        restoreUndecoratedStyleMaskIfNeeded()
    }

    override fun toggleFullScreen(sender: Any?) {
        if (isClosingWindow || isTransitioningFullscreen) return
        val entering = (styleMask and NSWindowStyleMaskFullScreen) == 0UL
        if (!visible || miniaturized) {
            // Never call super.toggleFullScreen on an un-ordered / hidden window;
            // SkyLight SLSWindowServerClientSpaceAddWindowsAndRemoveFromSpaces crashes on invalid windows.
            onFullscreenTransitionFailed?.invoke()
            return
        }
        isAnimatingMaximize = false
        maximizeAnimationGeneration++
        if (entering) {
            val wasFloating = level > NSNormalWindowLevel
            val needsActivationFirst = !NSApplication.sharedApplication.isActive() &&
                !MacosNativeWindowHost.shouldSuppressDockIconForTestProcess()
            isTransitioningFullscreen = true
            preFullscreenFrame = frame
            preFullscreenAlwaysOnTop = wasFloating
            preFullscreenWindowLevel = level
            val curAspect = contentAspectRatio
            preFullscreenAspectRatio = curAspect.useContents {
                if (width > 0.0 && height > 0.0) curAspect else null
            }

            if (wasFloating) {
                level = NSNormalWindowLevel
            }
            setContentAspectRatio(NSMakeSize(0.0, 0.0))
            setResizeIncrements(NSMakeSize(1.0, 1.0))

            var behavior = collectionBehavior
            behavior = behavior and NSWindowCollectionBehaviorFullScreenAuxiliary.inv()
            behavior = behavior and NSWindowCollectionBehaviorFullScreenNone.inv()
            behavior = behavior or NSWindowCollectionBehaviorFullScreenPrimary
            collectionBehavior = behavior

            val isBorderless = (styleMask and NSWindowStyleMaskTitled) == 0UL
            if (isPureBorderlessHostWindow() && (isBorderless || styleMask != UNDECORATED_TRANSITION_STYLE_MASK)) {
                val savedFrame = frame
                styleMask = UNDECORATED_TRANSITION_STYLE_MASK
                setFrame(savedFrame, display = false)
                applyUndecoratedChromeAttributes()
                hideStandardWindowButtons()
                syncContentViewFillsWindowFrame()
                dispatch_async(dispatch_get_main_queue()) {
                    if (isClosingWindow || miniaturized || !visible) {
                        onFullscreenTransitionFinished(
                            succeeded = false,
                            inFullscreenNow = (styleMask and NSWindowStyleMaskFullScreen) != 0UL
                        )
                        onFullscreenTransitionFailed?.invoke()
                        return@dispatch_async
                    }
                    if ((styleMask and NSWindowStyleMaskFullScreen) != 0UL) {
                        isTransitioningFullscreen = false
                        return@dispatch_async
                    }
                    didReceiveWillFullscreenCallback = false
                    super.toggleFullScreen(sender)
                    if (isTransitioningFullscreen && !didReceiveWillFullscreenCallback && (styleMask and NSWindowStyleMaskFullScreen) == 0UL) {
                        onFullscreenTransitionFinished(succeeded = false, inFullscreenNow = false)
                        onFullscreenTransitionFailed?.invoke()
                    }
                }
                return
            }

            if (isPureBorderlessHostWindow()) {
                applyUndecoratedChromeAttributes()
                hideStandardWindowButtons()
                syncContentViewFillsWindowFrame()
            }
            if (needsActivationFirst) {
                NSApplication.sharedApplication.activateIgnoringOtherApps(true)
                makeKeyAndOrderFront(null)
                dispatch_async(dispatch_get_main_queue()) {
                    if (isClosingWindow || miniaturized || !visible) {
                        onFullscreenTransitionFinished(
                            succeeded = false,
                            inFullscreenNow = (styleMask and NSWindowStyleMaskFullScreen) != 0UL
                        )
                        onFullscreenTransitionFailed?.invoke()
                        return@dispatch_async
                    }
                    if ((styleMask and NSWindowStyleMaskFullScreen) != 0UL) {
                        isTransitioningFullscreen = false
                        return@dispatch_async
                    }
                    didReceiveWillFullscreenCallback = false
                    super.toggleFullScreen(sender)
                    if (isTransitioningFullscreen && !didReceiveWillFullscreenCallback && (styleMask and NSWindowStyleMaskFullScreen) == 0UL) {
                        onFullscreenTransitionFinished(succeeded = false, inFullscreenNow = false)
                        onFullscreenTransitionFailed?.invoke()
                    }
                }
                return
            }
            didReceiveWillFullscreenCallback = false
            super.toggleFullScreen(sender)
            if (isTransitioningFullscreen && !didReceiveWillFullscreenCallback && (styleMask and NSWindowStyleMaskFullScreen) == 0UL) {
                if (wasFloating && !MacosNativeWindowHost.shouldSuppressDockIconForTestProcess()) {
                    dispatch_async(dispatch_get_main_queue()) {
                        if (isClosingWindow || miniaturized || !visible) {
                            onFullscreenTransitionFinished(
                                succeeded = false,
                                inFullscreenNow = (styleMask and NSWindowStyleMaskFullScreen) != 0UL
                            )
                            onFullscreenTransitionFailed?.invoke()
                            return@dispatch_async
                        }
                        if ((styleMask and NSWindowStyleMaskFullScreen) != 0UL) {
                            isTransitioningFullscreen = false
                            return@dispatch_async
                        }
                        didReceiveWillFullscreenCallback = false
                        super.toggleFullScreen(sender)
                        if (isTransitioningFullscreen && !didReceiveWillFullscreenCallback && (styleMask and NSWindowStyleMaskFullScreen) == 0UL) {
                            onFullscreenTransitionFinished(succeeded = false, inFullscreenNow = false)
                            onFullscreenTransitionFailed?.invoke()
                        }
                    }
                } else {
                    onFullscreenTransitionFinished(succeeded = false, inFullscreenNow = false)
                    onFullscreenTransitionFailed?.invoke()
                }
            }
        } else {
            isTransitioningFullscreen = true
            setContentAspectRatio(NSMakeSize(0.0, 0.0))
            setResizeIncrements(NSMakeSize(1.0, 1.0))
            if (isPureBorderlessHostWindow()) {
                applyUndecoratedChromeAttributes()
                hideStandardWindowButtons()
                syncContentViewFillsWindowFrame()
            }
            didReceiveWillFullscreenCallback = false
            super.toggleFullScreen(sender)
            if (isTransitioningFullscreen && !didReceiveWillFullscreenCallback && (styleMask and NSWindowStyleMaskFullScreen) != 0UL) {
                onFullscreenTransitionFinished(succeeded = false, inFullscreenNow = true)
                onFullscreenTransitionFailed?.invoke()
            }
        }
    }

    fun markFullscreenTransitionWillChange(enteringFullscreen: Boolean = true) {
        didReceiveWillFullscreenCallback = true
        isTransitioningFullscreen = true
        isExitingFullscreen = !enteringFullscreen
    }

    fun onFullscreenTransitionFinished(succeeded: Boolean, inFullscreenNow: Boolean) {
        isTransitioningFullscreen = false
        isExitingFullscreen = false
        if (!inFullscreenNow && !miniaturized) {
            val savedAlwaysOnTop = preFullscreenAlwaysOnTop
            val savedLevel = preFullscreenWindowLevel
            val savedAspect = preFullscreenAspectRatio
            preFullscreenAlwaysOnTop = false
            preFullscreenWindowLevel = NSNormalWindowLevel
            preFullscreenAspectRatio = null

            restoreUndecoratedStyleMaskIfNeeded()
            if (savedAlwaysOnTop && savedLevel > NSNormalWindowLevel) {
                level = savedLevel
            }
            if (savedAspect != null && !isZoomed()) {
                contentAspectRatio = savedAspect
            }
        }
    }

    fun toggleMaximizeOrRestore() {
        setMaximized(!isZoomed())
    }

    fun setMaximized(maximized: Boolean) {
        if (isClosingWindow || isTransitioningFullscreen || miniaturized) return
        if ((styleMask and NSWindowStyleMaskFullScreen) != 0UL) return
        if (!isPureBorderlessHostWindow()) {
            if (maximized != super.isZoomed()) {
                super.zoom(null)
            }
            return
        }
        if (maximized == isUndecoratedMaximized) return
        val generation = ++maximizeAnimationGeneration
        if (maximized) {
            if (!isAnimatingMaximize) {
                preZoomFrame = frame
                val curAspect = contentAspectRatio
                preZoomAspectRatio = curAspect.useContents {
                    if (width > 0.0 && height > 0.0) curAspect else null
                }
            }
            setContentAspectRatio(NSMakeSize(0.0, 0.0))
            setResizeIncrements(NSMakeSize(1.0, 1.0))
            val targetScreen = screen ?: NSScreen.mainScreen ?: (NSScreen.screens.firstOrNull() as? NSScreen)
            isUndecoratedMaximized = true
            val targetFrame = targetScreen?.visibleFrame
            if (targetFrame == null) {
                isAnimatingMaximize = false
                syncContentViewFillsWindowFrame()
                onMaximizedStateChanged?.invoke(true)
                return
            }
            if (NSWorkspace.sharedWorkspace.accessibilityDisplayShouldReduceMotion) {
                isAnimatingMaximize = false
                setFrame(targetFrame, display = true)
                syncContentViewFillsWindowFrame()
                onMaximizedStateChanged?.invoke(true)
                return
            }
            val duration = animationResizeTime(targetFrame).coerceIn(0.20, 0.30)
            isAnimatingMaximize = true
            NSAnimationContext.runAnimationGroup(
                changes = { context ->
                    context?.duration = duration
                    context?.allowsImplicitAnimation = true
                    context?.timingFunction =
                        CAMediaTimingFunction.functionWithName(kCAMediaTimingFunctionEaseInEaseOut)
                            ?.let { interpretObjCPointerOrNull(it.objcPtr()) }
                    animator().setFrame(targetFrame, display = true)
                },
                completionHandler = {
                    if (generation != maximizeAnimationGeneration) return@runAnimationGroup
                    isAnimatingMaximize = false
                    if (!isClosingWindow && isUndecoratedMaximized) {
                        val settledFrame = (screen ?: NSScreen.mainScreen ?: (NSScreen.screens.firstOrNull() as? NSScreen))?.visibleFrame ?: targetFrame
                        setFrame(settledFrame, display = true)
                        syncContentViewFillsWindowFrame()
                        onMaximizedStateChanged?.invoke(true)
                    }
                }
            )
        } else {
            val restoreFrame = preZoomFrame
            val restoreAspect = preZoomAspectRatio
            isUndecoratedMaximized = false
            if (restoreFrame == null) {
                preZoomFrame = null
                preZoomAspectRatio = null
                isAnimatingMaximize = false
                if (restoreAspect != null && !isClosingWindow && !isUndecoratedMaximized &&
                    (styleMask and NSWindowStyleMaskFullScreen) == 0UL
                ) {
                    contentAspectRatio = restoreAspect
                }
                syncContentViewFillsWindowFrame()
                onMaximizedStateChanged?.invoke(false)
                return
            }
            if (NSWorkspace.sharedWorkspace.accessibilityDisplayShouldReduceMotion) {
                preZoomFrame = null
                preZoomAspectRatio = null
                isAnimatingMaximize = false
                setFrame(restoreFrame, display = true)
                if (restoreAspect != null && !isClosingWindow && !isUndecoratedMaximized &&
                    (styleMask and NSWindowStyleMaskFullScreen) == 0UL
                ) {
                    contentAspectRatio = restoreAspect
                }
                syncContentViewFillsWindowFrame()
                onMaximizedStateChanged?.invoke(false)
                return
            }
            val duration = animationResizeTime(restoreFrame).coerceIn(0.20, 0.30)
            isAnimatingMaximize = true
            NSAnimationContext.runAnimationGroup(
                changes = { context ->
                    context?.duration = duration
                    context?.allowsImplicitAnimation = true
                    context?.timingFunction =
                        CAMediaTimingFunction.functionWithName(kCAMediaTimingFunctionEaseInEaseOut)
                            ?.let { interpretObjCPointerOrNull(it.objcPtr()) }
                    animator().setFrame(restoreFrame, display = true)
                },
                completionHandler = {
                    if (generation != maximizeAnimationGeneration) return@runAnimationGroup
                    isAnimatingMaximize = false
                    preZoomFrame = null
                    preZoomAspectRatio = null
                    if (!isClosingWindow && !isUndecoratedMaximized &&
                        (styleMask and NSWindowStyleMaskFullScreen) == 0UL
                    ) {
                        setFrame(restoreFrame, display = true)
                        if (restoreAspect != null) {
                            contentAspectRatio = restoreAspect
                        }
                        syncContentViewFillsWindowFrame()
                        onMaximizedStateChanged?.invoke(false)
                    }
                }
            )
        }
    }

    fun clearMaximizedStateOnManualResize() {
        isAnimatingMaximize = false
        maximizeAnimationGeneration++
        if (isUndecoratedMaximized) {
            isUndecoratedMaximized = false
            preZoomFrame = null
            preZoomAspectRatio = null
        }
    }

    override fun performClose(sender: Any?) {
        if (isClosingWindow) return
        if (isPureBorderlessHostWindow() || (styleMask and NSWindowStyleMaskTitled) == 0UL) {
            if ((styleMask and NSWindowStyleMaskClosable) == 0UL) return
            val d = delegate
            val shouldClose = when (d) {
                is MacosWindowDelegate -> d.windowShouldClose(this)
                is NSWindowDelegateProtocol -> {
                    if (d is NSObject && d.respondsToSelector(NSSelectorFromString("windowShouldClose:"))) {
                        d.windowShouldClose(this)
                    } else {
                        true
                    }
                }
                else -> true
            }
            if (shouldClose) {
                close()
            }
            return
        }
        super.performClose(sender)
    }

    fun handleTitleBarDoubleClick() {
        if (isClosingWindow) return
        val action = NSUserDefaults.standardUserDefaults
            .stringForKey("AppleActionOnDoubleClick")
            ?.trim()
        when {
            action.equals("Minimize", ignoreCase = true) -> {
                if ((styleMask and NSWindowStyleMaskMiniaturizable) != 0UL || isUndecoratedHostWindow) {
                    miniaturize(null)
                }
            }
            action.equals("None", ignoreCase = true) -> Unit
            else -> toggleMaximizeOrRestore()
        }
    }

    fun applyUndecoratedChromeAttributes() {
        titlebarAppearsTransparent = true
        titleVisibility = NSWindowTitleHidden
        titlebarSeparatorStyle = NSTitlebarSeparatorStyle.NSTitlebarSeparatorStyleNone
        movableByWindowBackground = false
        hasShadow = true
    }

    fun applyFullscreenMenuBarHoverChrome(title: String, showWindowIcon: Boolean = true) {
        if (this.title != title) {
            this.title = title
        }
        titlebarAppearsTransparent = false
        titleVisibility = NSWindowTitleVisible
        titlebarSeparatorStyle = NSTitlebarSeparatorStyle.NSTitlebarSeparatorStyleAutomatic
        movableByWindowBackground = false
        showStandardWindowButtons(showMinimize = true, enableMinimize = false, showWindowIcon = showWindowIcon)
    }

    fun hideStandardWindowButtons() {
        standardWindowButton(NSWindowCloseButton)?.let {
            it.hidden = true
            it.alphaValue = 1.0
            it.enabled = true
        }
        standardWindowButton(NSWindowMiniaturizeButton)?.let {
            it.hidden = true
            it.alphaValue = 1.0
            it.enabled = true
        }
        standardWindowButton(NSWindowZoomButton)?.let {
            it.hidden = true
            it.alphaValue = 1.0
            it.enabled = true
        }
        syncWindowDocumentIconVisibility(showWindowIcon = false)
    }

    fun showStandardWindowButtons(
        showMinimize: Boolean = true,
        enableMinimize: Boolean = true,
        showWindowIcon: Boolean = true
    ) {
        standardWindowButton(NSWindowCloseButton)?.let {
            it.hidden = false
            it.alphaValue = 1.0
            it.enabled = true
        }
        standardWindowButton(NSWindowMiniaturizeButton)?.let {
            it.hidden = !showMinimize
            it.alphaValue = 1.0
            it.enabled = showMinimize && enableMinimize
        }
        standardWindowButton(NSWindowZoomButton)?.let {
            it.hidden = false
            it.alphaValue = 1.0
            it.enabled = true
        }
        syncWindowDocumentIconVisibility(showWindowIcon = showWindowIcon)
    }

    /**
     * Shows or hides the NSWindow titlebar document icon (`NSWindowDocumentIconButton`) without
     * affecting the application's Dock icon (`NSApplication.sharedApplication.applicationIconImage`).
     */
    fun syncWindowDocumentIconVisibility(showWindowIcon: Boolean, alpha: Double = if (showWindowIcon) 1.0 else 0.0) {
        standardWindowButton(NSWindowDocumentIconButton)?.let { docBtn ->
            val targetHidden = !showWindowIcon
            if (docBtn.isHidden() != targetHidden) docBtn.hidden = targetHidden
            val targetAlpha = if (showWindowIcon) alpha.coerceIn(0.0, 1.0) else 0.0
            if (kotlin.math.abs(docBtn.alphaValue - targetAlpha) >= 0.002) {
                docBtn.alphaValue = targetAlpha
            }
            if (docBtn.isEnabled() != showWindowIcon) docBtn.enabled = showWindowIcon
        }
    }

    fun syncContentViewFillsWindowFrame() {
        val cv = contentView ?: return
        var fullW = 0.0
        var fullH = 0.0
        contentRectForFrameRect(frame).useContents {
            fullW = size.width
            fullH = size.height
        }
        if (!fullW.isFinite() || !fullH.isFinite() || fullW <= 0.0 || fullH <= 0.0) return
        var needsFrameSync = false
        cv.frame.useContents {
            if (kotlin.math.abs(origin.x) > 0.5 ||
                kotlin.math.abs(origin.y) > 0.5 ||
                kotlin.math.abs(size.width - fullW) > 0.5 ||
                kotlin.math.abs(size.height - fullH) > 0.5
            ) {
                needsFrameSync = true
            }
        }
        if (needsFrameSync) {
            cv.setFrame(NSMakeRect(0.0, 0.0, fullW, fullH))
        }
        cv.bounds.useContents {
            if (origin.x != 0.0 || origin.y != 0.0) {
                cv.setBoundsOrigin(NSMakePoint(0.0, 0.0))
            }
        }
    }

    fun restoreUndecoratedStyleMaskIfNeeded() {
        val inFullscreen = (styleMask and NSWindowStyleMaskFullScreen) != 0UL
        if (inFullscreen || miniaturized) return
        if (!isPureBorderlessHostWindow()) {
            preFullscreenFrame = null
            return
        }
        val targetMask = UNDECORATED_WINDOWED_STYLE_MASK
        val savedFrame = preFullscreenFrame
        preFullscreenFrame = null
        val frameBeforeStrip = frame
        if (styleMask != targetMask) {
            styleMask = targetMask
            setFrame(savedFrame ?: frameBeforeStrip, display = true)
        } else if (savedFrame != null) {
            setFrame(savedFrame, display = true)
        }
        applyUndecoratedChromeAttributes()
        hideStandardWindowButtons()
        syncContentViewFillsWindowFrame()
        contentView?.layer?.cornerRadius = 0.0
    }

    override fun orderWindow(place: NSWindowOrderingMode, relativeTo: NSInteger) {
        super.orderWindow(place, relativeTo)
        if (place != NSWindowOut &&
            usesSquareWindowCorners &&
            !isTransitioningFullscreen &&
            (styleMask and NSWindowStyleMaskFullScreen) == 0UL
        ) {
            syncSquareWindowCorners(enabled = true, forceRefresh = true)
        }
    }

    override fun invalidateCursorRectsForView(view: NSView) {
        if (MacosNativeWindowHost.visualTestMode) return
        super.invalidateCursorRectsForView(view)
    }

    internal fun syncSquareWindowCorners(enabled: Boolean, forceRefresh: Boolean = false) {
        val changed = usesSquareWindowCorners != enabled
        usesSquareWindowCorners = enabled
        if (enabled) {
            contentView?.layer?.cornerRadius = 0.0
            if (changed || forceRefresh) {
                invalidateShadow()
            }
        }
    }
}
