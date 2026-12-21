package com.nexustools.genericui.desktop.core

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.threading.GenericUiThreading

private data class BubbleTargetNode(
    val impl: DesktopBaseNativeImpl<*>,
    val dx: Float,
    val dy: Float
)

/**
 * Shared DOM-style upward event bubbler for desktop [DesktopBaseNativeImpl] widget trees.
 *
 * Translates local pointer/wheel coordinates into each ancestor's local coordinate frame using
 * cumulative `bounds.x` / `bounds.y` offsets, executes ancestor dispatch atomically on the
 * Logic thread so `stopPropagation()` halts remaining ancestors immediately, runs popup capture
 * interception once at the hit target, and naturally skips `pointer-events: none` pass-through
 * ancestors while continuing up to enabled parents.
 */
object DesktopEventBubbler {

    private inline fun runOnLogicThread(crossinline block: () -> Unit) {
        if (GenericUiThreading.isOnLogicThread()) {
            block()
        } else {
            GenericUiThreading.runOnLogic { block() }
        }
    }

    private fun snapshotTargets(target: DesktopBaseNativeImpl<*>): List<BubbleTargetNode> {
        val list = ArrayList<BubbleTargetNode>(4)
        var dx = 0f
        var dy = 0f
        var curWidget: DesktopNativeWidget? = target.nativeWidget
        while (curWidget != null) {
            val curImpl = resolveImpl(curWidget, target)
            if (curImpl != null) {
                list.add(BubbleTargetNode(curImpl, dx, dy))
            }
            dx += curWidget.bounds.x.toFloat()
            dy += curWidget.bounds.y.toFloat()
            curWidget = curWidget.parentWidget
        }
        return list
    }

    fun dispatchPointerDown(target: DesktopBaseNativeImpl<*>, event: PointerEvent): Boolean {
        if (!target.nativeWidget.enabled || target.isPointerInteractionDisabled()) {
            return event.isPropagationStopped
        }
        if (DesktopNativeWidget.interceptPopupPointerDown(event.x, event.y, target.nativeWidget)) {
            return event.isPropagationStopped
        }
        return bubblePointerEvent(target, event) { impl, localEvent ->
            impl.invokeDirectPointerDown(localEvent)
        }
    }

    fun dispatchPointerMove(target: DesktopBaseNativeImpl<*>, event: PointerEvent): Boolean {
        if (!target.nativeWidget.enabled || target.isPointerInteractionDisabled()) {
            return event.isPropagationStopped
        }
        return bubblePointerEvent(target, event) { impl, localEvent ->
            impl.invokeDirectPointerMove(localEvent)
        }
    }

    fun dispatchPointerUp(target: DesktopBaseNativeImpl<*>, event: PointerEvent): Boolean {
        if (!target.nativeWidget.enabled || target.isPointerInteractionDisabled()) {
            return event.isPropagationStopped
        }
        if (DesktopNativeWidget.interceptPopupPointerUp(event.x, event.y, target.nativeWidget)) {
            return event.isPropagationStopped
        }
        return bubblePointerEvent(target, event) { impl, localEvent ->
            impl.invokeDirectPointerUp(localEvent)
        }
    }

    fun dispatchClick(target: DesktopBaseNativeImpl<*>) {
        if (!target.nativeWidget.enabled || target.isPointerInteractionDisabled()) return
        if (DesktopNativeWidget.interceptPopupClick(Float.NaN, Float.NaN, target.nativeWidget)) return
        val nodes = snapshotTargets(target)
        if (nodes.isEmpty()) return
        runOnLogicThread {
            for (node in nodes) {
                node.impl.invokeDirectClick()
                if (!node.impl.bubblesClickEventsState) break
            }
        }
    }

    fun dispatchDoubleClick(target: DesktopBaseNativeImpl<*>) {
        if (!target.nativeWidget.enabled || target.isPointerInteractionDisabled()) return
        bubbleSimpleEvent(target) { impl ->
            impl.invokeDirectDoubleClick()
        }
    }

    fun dispatchContextMenu(target: DesktopBaseNativeImpl<*>, event: PointerEvent): Boolean {
        if (!target.nativeWidget.enabled || target.isPointerInteractionDisabled()) {
            return event.isPropagationStopped
        }
        return bubblePointerEvent(target, event) { impl, localEvent ->
            impl.invokeDirectContextMenu(localEvent)
        }
    }

    fun dispatchWheel(target: DesktopBaseNativeImpl<*>, event: WheelEvent): Boolean {
        if (!target.nativeWidget.enabled || target.isPointerInteractionDisabled()) {
            return event.isPropagationStopped
        }
        return bubbleLocalCoordinateEvent(
            target = target,
            event = event,
            isStopped = { it.isPropagationStopped },
            markStopped = { it.stopPropagation() },
            translate = { ev, dx, dy -> ev.copy(x = ev.x + dx, y = ev.y + dy) },
            invoke = { impl, localEvent -> impl.invokeDirectWheel(localEvent) }
        )
    }

    fun dispatchKeyDown(target: DesktopBaseNativeImpl<*>, event: KeyEvent): Boolean {
        if (!target.nativeWidget.enabled) return event.isPropagationStopped
        return bubbleKeyEvent(target, event) { impl, keyEvent ->
            impl.invokeDirectKeyDown(keyEvent)
        }
    }

    fun dispatchKeyUp(target: DesktopBaseNativeImpl<*>, event: KeyEvent): Boolean {
        if (!target.nativeWidget.enabled) return event.isPropagationStopped
        return bubbleKeyEvent(target, event) { impl, keyEvent ->
            impl.invokeDirectKeyUp(keyEvent)
        }
    }

    private fun resolveImpl(
        curWidget: DesktopNativeWidget,
        target: DesktopBaseNativeImpl<*>
    ): DesktopBaseNativeImpl<*>? =
        (curWidget.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>)
            ?: if (curWidget === target.nativeWidget) target else null

    private inline fun bubblePointerEvent(
        target: DesktopBaseNativeImpl<*>,
        event: PointerEvent,
        crossinline invoke: (DesktopBaseNativeImpl<*>, PointerEvent) -> Unit
    ): Boolean = bubbleLocalCoordinateEvent(
        target = target,
        event = event,
        isStopped = { it.isPropagationStopped },
        markStopped = { it.stopPropagation() },
        translate = { ev, dx, dy -> ev.copy(x = ev.x + dx, y = ev.y + dy) },
        invoke = invoke
    )

    private inline fun <E> bubbleLocalCoordinateEvent(
        target: DesktopBaseNativeImpl<*>,
        event: E,
        crossinline isStopped: (E) -> Boolean,
        crossinline markStopped: (E) -> Unit,
        crossinline translate: (E, Float, Float) -> E,
        crossinline invoke: (DesktopBaseNativeImpl<*>, E) -> Unit
    ): Boolean {
        if (isStopped(event)) return true
        val nodes = snapshotTargets(target)
        if (nodes.isEmpty()) return isStopped(event)
        runOnLogicThread {
            for (i in 0 until nodes.size) {
                val node = nodes[i]
                val localEvent = if (i == 0 || (node.dx == 0f && node.dy == 0f)) {
                    event
                } else {
                    translate(event, node.dx, node.dy)
                }
                invoke(node.impl, localEvent)
                if (isStopped(localEvent) || isStopped(event)) {
                    markStopped(event)
                    break
                }
            }
        }
        return isStopped(event)
    }

    private inline fun bubbleKeyEvent(
        target: DesktopBaseNativeImpl<*>,
        event: KeyEvent,
        crossinline invoke: (DesktopBaseNativeImpl<*>, KeyEvent) -> Unit
    ): Boolean {
        if (event.isPropagationStopped) return true
        val nodes = snapshotTargets(target)
        if (nodes.isEmpty()) return event.isPropagationStopped
        runOnLogicThread {
            for (node in nodes) {
                invoke(node.impl, event)
                if (event.isPropagationStopped) break
            }
        }
        return event.isPropagationStopped
    }

    private inline fun bubbleSimpleEvent(
        target: DesktopBaseNativeImpl<*>,
        crossinline invoke: (DesktopBaseNativeImpl<*>) -> Unit
    ) {
        val nodes = snapshotTargets(target)
        if (nodes.isEmpty()) return
        runOnLogicThread {
            for (node in nodes) {
                invoke(node.impl)
            }
        }
    }
}
