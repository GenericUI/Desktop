@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.macos.impl.MacosTextNativeImpl
import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock
import com.nexustools.genericui.window.WindowChromeRole
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.toLong
import kotlinx.cinterop.useContents
import platform.AppKit.NSButton
import platform.AppKit.NSControl
import platform.AppKit.NSEvent
import platform.AppKit.NSResponder
import platform.AppKit.NSScrollView
import platform.AppKit.NSTextField
import platform.AppKit.NSTextView
import platform.AppKit.NSView

/**
 * Internal macOS AppKit focusability, first-responder suppression, and view-to-handle lookup helper.
 */
internal object MacosFocusSupport {

    private val focusMapLock = PlatformReentrantLock()
    private val viewToHandle = HashMap<Long, MacosViewHandle>()
    private val savedRefusesFirstResponder = HashMap<Long, Boolean>()
    private var responderTransitionDepth: Int = 0

    fun isInResponderTransition(): Boolean = responderTransitionDepth > 0

    fun <T> withResponderTransition(block: () -> T): T {
        responderTransitionDepth++
        return try {
            block()
        } finally {
            responderTransitionDepth--
        }
    }

    fun registerView(view: NSView, handle: MacosViewHandle) {
        val key = view.objcPtr().toLong()
        focusMapLock.withLock {
            val prevKey = handle.registeredFocusViewKey
            if (prevKey != 0L && prevKey != key && viewToHandle[prevKey] === handle) {
                viewToHandle.remove(prevKey)
            }
            handle.registeredFocusViewKey = key
            viewToHandle[key] = handle
        }
    }

    fun directHandleForView(view: NSView): MacosViewHandle? {
        val key = view.objcPtr().toLong()
        return focusMapLock.withLock {
            viewToHandle[key]
        }
    }

    fun unregisterView(view: NSView, handle: MacosViewHandle) {
        val key = view.objcPtr().toLong()
        focusMapLock.withLock {
            if (viewToHandle[key] === handle) {
                viewToHandle.remove(key)
            }
            if (handle.registeredFocusViewKey == key) {
                handle.registeredFocusViewKey = 0L
            }
            savedRefusesFirstResponder.remove(key)
        }
        if (MacosAppKitDispatch.isMainThread()) {
            cleanupSavedFlagsRecursive(view)
        } else {
            MacosAppKitDispatch.onMainOrDefer {
                cleanupSavedFlagsRecursive(view)
            }
        }
    }

    fun onWidgetDisposed(handle: MacosViewHandle, view: NSView?) {
        if (view != null) {
            unregisterView(view, handle)
        }
        focusMapLock.withLock {
            val key = handle.registeredFocusViewKey
            if (key != 0L) {
                if (viewToHandle[key] === handle) {
                    viewToHandle.remove(key)
                }
                savedRefusesFirstResponder.remove(key)
                handle.registeredFocusViewKey = 0L
            }
        }
    }

    private fun cleanupSavedFlagsRecursive(v: NSView) {
        val key = v.objcPtr().toLong()
        focusMapLock.withLock {
            savedRefusesFirstResponder.remove(key)
        }
        for (sub in v.subviews) {
            if (sub is NSView) {
                cleanupSavedFlagsRecursive(sub)
            }
        }
        if (v is NSScrollView) {
            val doc = v.documentView as? NSView
            if (doc != null && doc.superview != v) {
                cleanupSavedFlagsRecursive(doc)
            }
        }
    }

    fun findOwningHandle(responder: NSResponder?): MacosViewHandle? {
        if (responder == null) return null
        (responder as? NSView)?.let { directView ->
            findHandleWalkingUp(directView)?.let { return it }
        }
        if (responder is NSTextView) {
            (responder.delegate() as? NSView)?.let { delegateView ->
                findHandleWalkingUp(delegateView)?.let { return it }
            }
        }
        return null
    }

    private fun findHandleWalkingUp(view: NSView): MacosViewHandle? {
        var cur: NSView? = view
        while (cur != null) {
            val key = cur.objcPtr().toLong()
            val handle = focusMapLock.withLock { viewToHandle[key] }
            if (handle != null && !handle.disposed) {
                return handle
            }
            cur = cur.superview
        }
        return null
    }

    fun isResponderInNonFocusableSubtree(responder: NSResponder?): Boolean {
        val handle = findOwningHandle(responder) ?: return false
        return !handle.isEffectivelyFocusable()
    }

    fun shouldPassThroughPointerHit(hitView: NSView, containerView: NSView): Boolean {
        var cur: NSView? = hitView
        while (cur != null && cur != containerView) {
            val key = cur.objcPtr().toLong()
            val handle = focusMapLock.withLock { viewToHandle[key] }
            if (handle != null && !handle.disposed) {
                val pe = handle.attributes["pointerEvents"] as? String
                return pe == "none"
            }
            cur = cur.superview
        }
        return true
    }

    fun syncHandleFocusableOnAttach(view: NSView) {
        val key = view.objcPtr().toLong()
        val (handle, hasSaved) = focusMapLock.withLock {
            viewToHandle[key] to savedRefusesFirstResponder.containsKey(key)
        }
        if (handle == null || handle.disposed) return
        if (!handle.isEffectivelyFocusable() || hasSaved) {
            applyFocusable(view, handle.isEffectivelyFocusable())
        }
    }

    fun applyFocusable(view: NSView, focusable: Boolean) {
        applyControlsRecursive(view, focusable)
        if (!focusable) {
            resignIfInside(view)
            view.window?.recalculateKeyViewLoop()
        } else {
            view.window?.recalculateKeyViewLoop()
        }
    }

    fun resignIfInside(rootView: NSView?) {
        if (isInResponderTransition()) return
        val root = rootView ?: return
        val win = root.window ?: return
        val fr = win.firstResponder ?: return
        val isInside = when {
            fr is NSView && isViewInSubtree(fr, root) -> true
            fr is NSTextView -> (fr.delegate() as? NSView)?.let { isViewInSubtree(it, root) } == true
            else -> false
        }
        if (isInside) {
            withResponderTransition {
                win.makeFirstResponder(null)
            }
        }
    }

    private fun applyControlsRecursive(v: NSView, inheritedFocusable: Boolean) {
        val key = v.objcPtr().toLong()
        val ownHandle = focusMapLock.withLock { viewToHandle[key] }?.takeIf { !it.disposed }
        val effective = if (ownHandle != null) {
            inheritedFocusable && ownHandle.isEffectivelyFocusable()
        } else {
            inheritedFocusable
        }
        if (v is NSControl) {
            if (!effective) {
                focusMapLock.withLock {
                    if (!savedRefusesFirstResponder.containsKey(key)) {
                        savedRefusesFirstResponder[key] = v.refusesFirstResponder
                    }
                }
                v.refusesFirstResponder = true
            } else {
                val restored = focusMapLock.withLock { savedRefusesFirstResponder.remove(key) } ?: false
                v.refusesFirstResponder = restored
            }
        }
        for (sub in v.subviews) {
            if (sub is NSView) {
                applyControlsRecursive(sub, effective)
            }
        }
        if (v is NSScrollView) {
            val doc = v.documentView as? NSView
            if (doc != null && doc.superview != v) {
                applyControlsRecursive(doc, effective)
            }
        }
    }

    fun isResponderMatchingView(responder: NSResponder?, targetView: NSView): Boolean {
        if (responder == null) return false
        if (isSameObjcObject(responder, targetView)) return true
        if (responder is NSTextView) {
            val del = responder.delegate() as? NSView
            if (isSameObjcObject(del, targetView)) return true
        }
        return false
    }

    fun syncViewFirstResponder(
        targetView: NSView?,
        focused: Boolean,
        effectivelyFocusable: Boolean,
        enabled: Boolean
    ) {
        val effective = focused && enabled && effectivelyFocusable
        MacosAppKitDispatch.onMainOrDefer {
            if (isInResponderTransition()) return@onMainOrDefer
            val view = targetView ?: return@onMainOrDefer
            val win = view.window ?: return@onMainOrDefer
            val currentFr = win.firstResponder
            if (effective) {
                if (!isResponderMatchingView(currentFr, view) && view.acceptsFirstResponder()) {
                    withResponderTransition {
                        win.makeFirstResponder(view)
                    }
                }
            } else if (isResponderMatchingView(currentFr, view)) {
                withResponderTransition {
                    win.makeFirstResponder(null)
                }
            }
        }
    }

    private fun isViewInSubtree(candidate: NSView, root: NSView): Boolean {
        var cur: NSView? = candidate
        while (cur != null) {
            if (cur == root) return true
            cur = cur.superview
        }
        return false
    }
}

internal fun handleOverlayTitleBarMouseDown(view: NSView, event: NSEvent): Boolean {
    val rootView = view.window?.contentView as? MacosWindowRootView
    if (rootView != null && rootView.isUndecoratedChrome && !rootView.isWindowInFullscreen()) {
        val (rx, ry) = rootView.convertPoint(event.locationInWindow, fromView = null).useContents { x to y }
        val (bw, bh) = rootView.bounds.useContents { size.width to size.height }
        val hit = rootView.hitTestClientPoint(rx, ry)
        val isControlHit = hit != null && !isSameObjcObject(hit, rootView) && rootView.isWindowControlHitViewInternal(hit)
        if (MacosNativeWindowHost.detectUndecoratedResizeEdge(rx, ry, bw, bh, isControlHit) !=
            MacosNativeWindowHost.UndecoratedResizeEdge.NONE
        ) {
            return false
        }
    }
    val localPt = view.convertPoint(event.locationInWindow, fromView = null)
    val ptInSuper = view.superview?.convertPoint(localPt, fromView = view) ?: localPt
    val hitTarget = view.hitTest(ptInSuper) ?: view
    if (!isWithinOverlayTitleBarNonControlArea(hitTarget)) {
        return false
    }
    if (event.clickCount >= 2L) {
        (view.window as? MacosHostWindow)?.handleTitleBarDoubleClick() ?: view.window?.performZoom(null)
        return true
    }
    val win = view.window ?: return false
    MacosNativeWindowHost.performWindowDragWithCursorLock(win, event)
    return true
}

internal fun isWithinOverlayTitleBarNonControlArea(view: NSView): Boolean {
    var cur: NSView? = view
    while (cur != null) {
        if (cur is NSButton || cur is MacosStyledButtonControl) {
            return false
        }
        if (cur is NSControl && !(cur is NSTextField && !cur.isEditable())) {
            return false
        }
        if (cur is NSTextView && cur.isEditable()) {
            return false
        }
        val handle = MacosFocusSupport.directHandleForView(cur)
        if (handle != null) {
            if (handle.attributes["data-window-control"] != null) {
                return false
            }
            val chromeRole = (handle.attributes["data-window-chrome-role"] as? String)
                ?.trim()
                ?.lowercase()
            val isDragRegion = handle.attributes["data-window-drag-region"]
                ?.toString()
                ?.equals("true", ignoreCase = true) == true ||
                chromeRole == WindowChromeRole.DRAG_REGION.attributeValue
            if (chromeRole == WindowChromeRole.TITLE_BAR.attributeValue || isDragRegion) {
                val activeAttr = (handle.attributes["data-titlebar-active"] as? String)
                    ?.trim()
                    ?.lowercase()
                if (activeAttr == "false") return false
                if (!handle.visible || cur.isHidden() || cur.alphaValue <= 0.004) return false
                return true
            }
            if (chromeRole == WindowChromeRole.CLOSE_BUTTON.attributeValue ||
                chromeRole == WindowChromeRole.MINIMIZE_BUTTON.attributeValue ||
                chromeRole == WindowChromeRole.MAXIMIZE_BUTTON.attributeValue
            ) {
                return false
            }
            val impl = handle.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
            if (impl != null && (impl.hasClickListener() || (impl is MacosTextNativeImpl && impl.isLinkTag()))) {
                return false
            }
        }
        if (cur is MacosTitleBarView) {
            return !cur.isHidden() && cur.alphaValue > 0.004
        }
        cur = cur.superview
    }
    return false
}
