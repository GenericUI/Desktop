package com.nexustools.genericui.swing

import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import java.awt.AWTError
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.WindowEvent
import java.net.NetworkInterface
import java.net.SocketException

/**
 * Java `java.net.NetworkInterface` implementation of [NetworkMonitorNativeImpl] using
 * on-demand reachability checks and AWT window activation/focus events to dispatch
 * [setOnConnectivityChanged] listeners without background timer polling.
 */
internal class SwingNetworkMonitorImpl(
    private val onlineProbe: () -> Boolean = ::probeNetworkInterfaces
) : NetworkMonitorNativeImpl {

    @Volatile
    override var isDisposed: Boolean = false
        private set

    @Volatile
    private var connectivityListener: ((Boolean) -> Unit)? = null

    @Volatile
    private var lastKnownOnline: Boolean? = null

    private val lock = Any()
    private var awtWindowListener: AWTEventListener? = null

    override fun isOnline(): Boolean {
        if (isDisposed) return false
        return checkConnectivityNow(notifyIfInitialized = true)
    }

    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {
        val registerEvents: Boolean
        synchronized(lock) {
            connectivityListener = listener
            registerEvents = listener != null && !isDisposed
            if (registerEvents) {
                installAwtListenerLocked()
            } else {
                removeAwtListenerLocked()
            }
        }
        if (registerEvents && lastKnownOnline == null) {
            checkConnectivityNow(notifyIfInitialized = false)
        }
    }

    /**
     * Executes an on-demand connectivity check and notifies any registered listener if the state changed.
     */
    fun pollConnectivityOnce(): Boolean {
        if (isDisposed) return false
        return checkConnectivityNow(notifyIfInitialized = true)
    }

    private fun checkConnectivityNow(notifyIfInitialized: Boolean): Boolean {
        if (isDisposed) return false
        val current = try {
            onlineProbe()
        } catch (ex: SocketException) {
            System.err.println("SwingNetworkMonitorImpl: reachability probe failed: ${ex.message}")
            false
        } catch (ex: SecurityException) {
            System.err.println("SwingNetworkMonitorImpl: reachability probe denied: ${ex.message}")
            false
        }
        val listenerToNotify: ((Boolean) -> Unit)?
        synchronized(lock) {
            if (isDisposed) return false
            val previous = lastKnownOnline
            lastKnownOnline = current
            listenerToNotify = if (notifyIfInitialized && previous != null && previous != current) {
                connectivityListener
            } else {
                null
            }
        }
        listenerToNotify?.invoke(current)
        return current
    }

    private fun installAwtListenerLocked() {
        if (awtWindowListener != null) return
        val listener = AWTEventListener { event ->
            if (!isDisposed && event.id == WindowEvent.WINDOW_ACTIVATED) {
                checkConnectivityNow(notifyIfInitialized = true)
            }
        }
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK)
            awtWindowListener = listener
        } catch (ex: SecurityException) {
            System.err.println("SwingNetworkMonitorImpl: failed to register AWT event listener: ${ex.message}")
        } catch (err: AWTError) {
            System.err.println("SwingNetworkMonitorImpl: AWT toolkit unavailable for event listener: ${err.message}")
        }
    }

    private fun removeAwtListenerLocked() {
        val listener = awtWindowListener ?: return
        awtWindowListener = null
        try {
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener)
        } catch (ex: SecurityException) {
            System.err.println("SwingNetworkMonitorImpl: failed to remove AWT event listener: ${ex.message}")
        } catch (err: AWTError) {
            System.err.println("SwingNetworkMonitorImpl: AWT toolkit unavailable removing event listener: ${err.message}")
        }
    }

    override fun dispose() {
        synchronized(lock) {
            if (isDisposed) return
            isDisposed = true
            connectivityListener = null
            lastKnownOnline = null
            removeAwtListenerLocked()
        }
    }

    companion object {
        fun probeNetworkInterfaces(): Boolean = try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            interfaces != null && interfaces.asSequence().any { it.isUp && !it.isLoopback }
        } catch (ex: SocketException) {
            System.err.println("SwingNetworkMonitorImpl: failed to enumerate network interfaces: ${ex.message}")
            false
        } catch (ex: SecurityException) {
            System.err.println("SwingNetworkMonitorImpl: network interface enumeration denied: ${ex.message}")
            false
        }
    }
}
