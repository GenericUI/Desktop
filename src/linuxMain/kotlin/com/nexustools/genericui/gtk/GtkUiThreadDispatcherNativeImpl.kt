@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.nexustools.genericui.gtk

import com.nexustools.genericui.linux.LinuxConditionSignal
import com.nexustools.genericui.linux.LinuxGlibGioBindings
import com.nexustools.genericui.linux.LinuxReentrantLock
import com.nexustools.genericui.threading.UiThreadDispatcherNativeImpl
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.staticCFunction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.posix.pthread_equal
import platform.posix.pthread_self
import platform.posix.pthread_t
import kotlin.coroutines.CoroutineContext

class GtkUiThreadDispatcherNativeImpl(
    private val isSplitDispatchActive: () -> Boolean = { true },
    private val onUiDrainComplete: (() -> Unit)? = null
) : UiThreadDispatcherNativeImpl {
    private val lock = LinuxReentrantLock()
    private val queueSignal = LinuxConditionSignal()
    private val uiPendingTasks = ArrayDeque<() -> Unit>()
    private val serialLogicDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var inFlightLogicCount = 0
    private var drainedLogicCounter = 0
    private var uiMainThreadId: pthread_t = pthread_self()
    private var logicThreadId: pthread_t? = null
    private var uiIdleScheduled = false
    private var uiDrainActive = false

    init {
        activeInstance = this
    }

    companion object {
        internal var activeInstance: GtkUiThreadDispatcherNativeImpl? = null
    }

    override val isSplitThreadingEnabled: Boolean
        get() = isSplitDispatchActive()

    override val uiDispatcher: CoroutineDispatcher = object : CoroutineDispatcher() {
        override fun isDispatchNeeded(context: CoroutineContext): Boolean = !isOnUiThread()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatchToUi { block.run() }
        }
    }

    override val logicDispatcher: CoroutineDispatcher = object : CoroutineDispatcher() {
        override fun isDispatchNeeded(context: CoroutineContext): Boolean = !isOnLogicThread()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatchToLogic { block.run() }
        }
    }

    override val logicScope: CoroutineScope = CoroutineScope(SupervisorJob() + logicDispatcher)

    internal fun bindCurrentThreadAsUiThread() {
        lock.withLock {
            uiMainThreadId = pthread_self()
        }
    }

    override fun isOnUiThread(): Boolean {
        if (!isSplitThreadingEnabled) return true
        val uiTid = lock.withLock { uiMainThreadId }
        return pthread_equal(pthread_self(), uiTid) != 0
    }

    override fun isOnLogicThread(): Boolean {
        if (!isSplitThreadingEnabled) return true
        val logicTid = lock.withLock { logicThreadId } ?: return false
        return pthread_equal(pthread_self(), logicTid) != 0
    }

    override fun dispatchToUi(block: () -> Unit) {
        if (!isSplitThreadingEnabled || (!isOnLogicThread() && isOnUiThread())) {
            if (!isSplitThreadingEnabled) {
                block()
                onUiDrainComplete?.invoke()
                return
            }
        }
        val needIdle = lock.withLock {
            uiPendingTasks.addLast(block)
            if (GtkApplicationNativeImpl.interactiveGtkGuiEnabled && !uiIdleScheduled) {
                uiIdleScheduled = true
                true
            } else {
                false
            }
        }
        queueSignal.signalAll()
        if (needIdle) {
            scheduleIdleWakeup()
        }
    }

    private fun scheduleIdleWakeup() {
        if (!LinuxGlibGioBindings.ensureLoaded()) {
            lock.withLock { uiIdleScheduled = false }
            return
        }
        val cb = staticCFunction { userData: COpaquePointer? ->
            if (userData != null) {
                val dispatcher = userData.asStableRef<GtkUiThreadDispatcherNativeImpl>().get()
                dispatcher.drainUiQueueFromIdle()
            }
            LinuxGlibGioBindings.G_SOURCE_REMOVE
        }
        val destroyNotify = staticCFunction { userData: COpaquePointer? ->
            if (userData != null) {
                userData.asStableRef<GtkUiThreadDispatcherNativeImpl>().dispose()
            }
        }
        val ref = StableRef.create(this)
        val sourceId = LinuxGlibGioBindings.idleAddFull(
            callback = cb,
            userData = ref.asCPointer(),
            destroyNotify = destroyNotify
        )
        if (sourceId != 0u) {
            LinuxGlibGioBindings.mainContextWakeup(LinuxGlibGioBindings.mainContextDefault())
        } else {
            ref.dispose()
            lock.withLock { uiIdleScheduled = false }
        }
    }

    override fun <T> runOnUiBlocking(block: () -> T): T {
        if (!isSplitThreadingEnabled || isOnUiThread()) {
            drainUiQueueOnMain()
            return block()
        }
        var value: Any? = null
        var failure: Throwable? = null
        val doneLock = LinuxReentrantLock()
        val doneSignal = LinuxConditionSignal()
        var completed = false
        dispatchToUi {
            try {
                value = block()
            } catch (t: Throwable) {
                failure = t
            } finally {
                doneLock.withLock { completed = true }
                doneSignal.signalAll()
            }
        }
        doneSignal.awaitUntil { doneLock.withLock { completed } }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    override fun dispatchToLogic(block: () -> Unit) {
        if (!isSplitThreadingEnabled) {
            block()
            return
        }
        lock.withLock { inFlightLogicCount++ }
        serialLogicDispatcher.dispatch(logicScope.coroutineContext) {
            lock.withLock { logicThreadId = pthread_self() }
            try {
                block()
            } finally {
                lock.withLock {
                    if (inFlightLogicCount > 0) inFlightLogicCount--
                    drainedLogicCounter++
                }
                queueSignal.signalAll()
            }
        }
    }

    override fun dispatchToLogicAsync(block: suspend CoroutineScope.() -> Unit) {
        lock.withLock { inFlightLogicCount++ }
        logicScope.launch {
            lock.withLock { logicThreadId = pthread_self() }
            try {
                block()
            } finally {
                lock.withLock {
                    if (inFlightLogicCount > 0) inFlightLogicCount--
                    drainedLogicCounter++
                }
                queueSignal.signalAll()
            }
        }
    }

    override fun drainUiQueue(): Int {
        if (!isOnUiThread() && isSplitThreadingEnabled) {
            return runOnUiBlocking { drainUiQueueOnMain() }
        }
        return drainUiQueueOnMain()
    }

    private fun drainUiQueueOnMain(): Int {
        val acquired = lock.withLock {
            if (uiDrainActive) {
                false
            } else {
                uiDrainActive = true
                true
            }
        }
        if (!acquired) return 0
        var executed = 0
        var completedNormally = false
        try {
            while (true) {
                val next = lock.withLock {
                    uiPendingTasks.removeFirstOrNull() ?: run {
                        uiDrainActive = false
                        null
                    }
                } ?: break
                try {
                    next.invoke()
                } finally {
                    executed++
                }
            }
            completedNormally = true
        } finally {
            val needIdle = lock.withLock {
                uiDrainActive = false
                if (!completedNormally &&
                    uiPendingTasks.isNotEmpty() &&
                    GtkApplicationNativeImpl.interactiveGtkGuiEnabled &&
                    !uiIdleScheduled
                ) {
                    uiIdleScheduled = true
                    true
                } else {
                    false
                }
            }
            if (needIdle) {
                scheduleIdleWakeup()
            }
            if (executed > 0) {
                onUiDrainComplete?.invoke()
                queueSignal.signalAll()
            }
        }
        return executed
    }

    override fun drainLogicQueue(): Int {
        if (isOnLogicThread()) {
            return 0
        }
        val startCount = lock.withLock { drainedLogicCounter }
        val onUi = isOnUiThread()
        val ctx = if (onUi && GtkApplicationNativeImpl.interactiveGtkGuiEnabled) {
            LinuxGlibGioBindings.mainContextDefault()
        } else null
        while (true) {
            if (onUi) {
                drainUiQueueOnMain()
            }
            val remaining = lock.withLock { inFlightLogicCount }
            if (remaining <= 0) break
            if (ctx != null) {
                while (LinuxGlibGioBindings.mainContextIteration(ctx, false)) {
                    // drain pending GLib events
                }
                drainUiQueueOnMain()
                if (lock.withLock { inFlightLogicCount } <= 0) break
            }
            queueSignal.awaitUntilOrTimeoutMs(if (ctx != null) 25L else 250L) {
                lock.withLock { inFlightLogicCount <= 0 || (onUi && uiPendingTasks.isNotEmpty()) }
            }
        }
        val endCount = lock.withLock { drainedLogicCounter }
        return (endCount - startCount).coerceAtLeast(0)
    }

    override fun flushAllQueues() {
        val onUi = isOnUiThread()
        if (onUi && lock.withLock { uiDrainActive }) {
            return
        }
        val ctx = if (onUi && GtkApplicationNativeImpl.interactiveGtkGuiEnabled) {
            LinuxGlibGioBindings.mainContextDefault()
        } else null
        while (true) {
            val drainedUi = if (onUi) drainUiQueueOnMain() else 0
            val pending = lock.withLock { uiPendingTasks.size + inFlightLogicCount }
            if (pending == 0) {
                if (drainedUi == 0) break
                continue
            }
            if (ctx != null) {
                while (LinuxGlibGioBindings.mainContextIteration(ctx, false)) {
                    // drain pending GLib events
                }
            }
            if (onUi && lock.withLock { uiPendingTasks.isNotEmpty() }) continue
            queueSignal.awaitUntilOrTimeoutMs(if (ctx != null || !onUi) 25L else 250L) {
                lock.withLock { (uiPendingTasks.isEmpty() && inFlightLogicCount <= 0) || (onUi && uiPendingTasks.isNotEmpty()) }
            }
        }
    }

    private fun drainUiQueueFromIdle() {
        lock.withLock { uiIdleScheduled = false }
        drainUiQueueOnMain()
    }
}
