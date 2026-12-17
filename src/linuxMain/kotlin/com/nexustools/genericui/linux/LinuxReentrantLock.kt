package com.nexustools.genericui.linux

import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

/**
 * Reentrant mutual-exclusion lock for Linux native bindings backed by [KNodePlatformLock].
 */
internal class LinuxReentrantLock {
    @PublishedApi
    internal val delegate: KNodePlatformLock = KNodePlatformLock()

    @OptIn(ExperimentalContracts::class)
    inline fun <T> withLock(block: () -> T): T {
        contract {
            callsInPlace(block, InvocationKind.EXACTLY_ONCE)
        }
        return delegate.withLock(block)
    }
}
