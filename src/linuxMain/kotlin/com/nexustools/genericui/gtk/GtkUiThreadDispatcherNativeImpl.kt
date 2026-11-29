@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.nexustools.genericui.gtk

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
import platform.posix.usleep
import kotlin.coroutines.CoroutineContext

class GtkUiThreadDispatcherNativeImpl(
    private val isSplitDispatchActive: () -> Boolean = { true },
    private val onUiDrainComplete: (() -> Unit)? = null
) : UiThreadDispatcherNativeImpl {
    private val lock = LinuxReentrantLock()
    private val uiPendingTasks = ArrayDeque<() -> Unit>()
    private val serialLogicDispatcher = Dispatchers.IO.limitedParallelism(1)
    private var inFlightLogicCount = 0
    private var drainedLogicCounter = 0
    private var uiMainThreadId: pthread_t = pthread_self()
    private var logicThreadId: pthread_t? = null
    private var uiIdleScheduled = false
    private val selfRef = StableRef.create(this)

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
        if (needIdle && LinuxGlibGioBindings.ensureLoaded()) {
            val cb = staticCFunction { userData: COpaquePointer? ->
                if (userData != null) {
                    val dispatcher = userData.asStableRef<GtkUiThreadDispatcherNativeImpl>().get()
                    dispatcher.drainUiQueueFromIdle()
                }
                LinuxGlibGioBindings.G_SOURCE_REMOVE
            }
            val sourceId = LinuxGlibGioBindings.idleAdd(cb, selfRef.asCPointer())
            if (sourceId != 0u) {
                LinuxGlibGioBindings.mainContextWakeup(LinuxGlibGioBindings.mainContextDefault())
            } else {
                lock.withLock { uiIdleScheduled = false }
            }
        }
    }

    override fun <T> runOnUiBlocking(block: () -> T): T {
        if (!isSplitThreadingEnabled || isOnUiThread()) {
            return block()
        }
        var value: Any? = null
        var failure: Throwable? = null
        val doneLock = LinuxReentrantLock()
        var completed = false
        dispatchToUi {
            try {
                value = block()
            } catch (t: Throwable) {
                failure = t
            } finally {
                doneLock.withLock { completed = true }
            }
        }
        while (true) {
            val done = doneLock.withLock { completed }
            if (done) {
                failure?.let { throw it }
                @Suppress("UNCHECKED_CAST")
                return value as T
            }
            usleep(1000u)
        }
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
        var executed = 0
        while (true) {
            val next = lock.withLock { uiPendingTasks.removeFirstOrNull() } ?: break
            next.invoke()
            executed++
        }
        if (executed > 0) {
            onUiDrainComplete?.invoke()
        }
        return executed
    }

    override fun drainLogicQueue(): Int {
        if (isOnLogicThread()) {
            return 0
        }
        val startCount = lock.withLock { drainedLogicCounter }
        val ctx = if (GtkApplicationNativeImpl.interactiveGtkGuiEnabled) LinuxGlibGioBindings.mainContextDefault() else null
        while (true) {
            if (isOnUiThread()) {
                drainUiQueueOnMain()
            }
            val remaining = lock.withLock { inFlightLogicCount }
            if (remaining <= 0) break
            if (ctx != null && isOnUiThread()) {
                LinuxGlibGioBindings.mainContextIteration(ctx, false)
            }
            usleep(1000u)
        }
        val endCount = lock.withLock { drainedLogicCounter }
        return (endCount - startCount).coerceAtLeast(0)
    }

    override fun flushAllQueues() {
        val ctx = if (GtkApplicationNativeImpl.interactiveGtkGuiEnabled) LinuxGlibGioBindings.mainContextDefault() else null
        while (true) {
            val drainedUi = if (isOnUiThread()) drainUiQueueOnMain() else 0
            val pending = lock.withLock { uiPendingTasks.size + inFlightLogicCount }
            if (pending == 0) {
                if (drainedUi == 0) break
                continue
            }
            if (ctx != null && isOnUiThread()) {
                LinuxGlibGioBindings.mainContextIteration(ctx, false)
            }
            usleep(1000u)
        }
    }

    private fun drainUiQueueFromIdle() {
        lock.withLock { uiIdleScheduled = false }
        drainUiQueueOnMain()
    }
}
