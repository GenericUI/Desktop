package com.nexustools.genericui.swing

import com.nexustools.genericui.jvm.JvmResourceResolverBase
import javax.swing.SwingUtilities

/**
 * Java Swing implementation of [com.nexustools.genericui.resources.ResourceResolverNativeImpl]
 * backed by [JvmResourceResolverBase].
 */
class SwingResourceResolverImpl : JvmResourceResolverBase(
    isOnMainThread = { SwingUtilities.isEventDispatchThread() }
)
