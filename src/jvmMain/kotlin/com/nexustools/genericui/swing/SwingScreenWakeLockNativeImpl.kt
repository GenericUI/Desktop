package com.nexustools.genericui.swing

import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.system.WakeLockKind

/**
 * JVM/Swing [ScreenWakeLockNativeImpl] backed by JNA runtime reflection against native OS
 * power/screensaver libraries (`IOKit` on macOS, `kernel32` `SetThreadExecutionState` on Windows,
 * `libgio-2.0` + `libX11`/`libXss` on Linux), with lock-safe held tracking when JNA or headless
 * OS power APIs are unavailable.
 */
internal class SwingScreenWakeLockNativeImpl internal constructor(
    private val osNameProvider: () -> String = { System.getProperty("os.name").orEmpty() },
    private val jnaClassLoader: (String) -> Class<*>? = { name -> Class.forName(name) }
) : ScreenWakeLockNativeImpl {

    private val lock = Any()

    @Volatile
    override var isDisposed: Boolean = false
        private set

    @Volatile
    private var heldState: Boolean = false

    override val isHeld: Boolean
        get() = !isDisposed && heldState

    private var activeKind: WakeLockKind? = null

    // macOS state (IOKit via JNA)
    private var macDisplayAssertionId: Int = 0
    private var macSystemAssertionId: Int = 0

    // Windows keeper thread (SetThreadExecutionState is per OS thread)
    private var winThread: Thread? = null
    private val winThreadLock = Object()
    private var winDesiredFlags: Int = 0
    private var winAppliedFlags: Int = 0
    private var winShutdownThread: Boolean = false

    // Linux GIO DBus cookie & X11 XScreenSaverSuspend state
    private var linuxFdoBus: Any? = null
    private var linuxFdoCookie: Int = 0
    private var linuxHasFdoCookie: Boolean = false
    private var linuxXDisplay: Any? = null
    private var linuxXssActive: Boolean = false

    override fun acquire(reason: String, kind: WakeLockKind) {
        synchronized(lock) {
            if (isDisposed) return
            val safeReason = reason.ifBlank { "GenericUI Active Session" }
            if (heldState && activeKind == kind) return
            if (heldState) {
                releaseInternalLocked()
            }
            activeKind = kind
            val osName = osNameProvider().lowercase()
            when {
                osName.contains("mac") || osName.contains("darwin") -> acquireMac(safeReason, kind)
                osName.contains("win") -> acquireWindows(kind)
                osName.contains("linux") -> acquireLinux(safeReason, kind)
            }
            heldState = true
        }
    }

    override fun release() {
        synchronized(lock) {
            if (!heldState) return
            releaseInternalLocked()
            activeKind = null
            heldState = false
        }
    }

    override fun dispose() {
        synchronized(lock) {
            if (isDisposed) return
            isDisposed = true
            releaseInternalLocked()
            stopWindowsKeeperThread()
            closeLinuxDisplayIfNeeded()
            activeKind = null
            heldState = false
        }
    }

    private fun releaseInternalLocked() {
        val osName = osNameProvider().lowercase()
        when {
            osName.contains("mac") || osName.contains("darwin") -> releaseMac()
            osName.contains("win") -> releaseWindows()
            osName.contains("linux") -> releaseLinux()
        }
    }

    private fun acquireMac(reason: String, kind: WakeLockKind) {
        val requireDisplay = kind != WakeLockKind.PARTIAL_CPU
        if (requireDisplay && macDisplayAssertionId == 0) {
            macDisplayAssertionId = createMacIoPmAssertion("PreventUserIdleDisplaySleep", reason)
        }
        if (macSystemAssertionId == 0) {
            macSystemAssertionId = createMacIoPmAssertion("PreventUserIdleSystemSleep", reason)
        }
    }

    private fun releaseMac() {
        val disp = macDisplayAssertionId
        macDisplayAssertionId = 0
        if (disp != 0) releaseMacIoPmAssertion(disp)

        val sys = macSystemAssertionId
        macSystemAssertionId = 0
        if (sys != 0) releaseMacIoPmAssertion(sys)
    }

    private fun acquireWindows(kind: WakeLockKind) {
        val esContinuous = 0x80000000L.toInt()
        val esDisplayRequired = 0x00000002
        val esSystemRequired = 0x00000001
        val flags = when (kind) {
            WakeLockKind.PARTIAL_CPU -> esContinuous or esSystemRequired
            WakeLockKind.SCREEN_DIM, WakeLockKind.SCREEN_BRIGHT ->
                esContinuous or esDisplayRequired or esSystemRequired
        }
        ensureWindowsKeeperThread()
        if (winThread != null) {
            synchronized(winThreadLock) {
                winDesiredFlags = flags
                winThreadLock.notifyAll()
                var spins = 0
                while (winAppliedFlags != flags && spins < 20) {
                    try {
                        winThreadLock.wait(15L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                    spins++
                }
            }
        }
    }

    private fun releaseWindows() {
        val esContinuous = 0x80000000L.toInt()
        if (winThread != null) {
            synchronized(winThreadLock) {
                winDesiredFlags = esContinuous
                winThreadLock.notifyAll()
                var spins = 0
                while (winAppliedFlags != esContinuous && spins < 20) {
                    try {
                        winThreadLock.wait(15L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                    spins++
                }
            }
        }
    }

    private fun ensureWindowsKeeperThread() {
        if (winThread != null && winThread!!.isAlive) return
        if (findJnaClass("com.sun.jna.NativeLibrary") == null) return
        winShutdownThread = false
        val esContinuous = 0x80000000L.toInt()
        winDesiredFlags = esContinuous
        winAppliedFlags = esContinuous
        val thread = Thread({
            val setExecState = try {
                val libClass = requireJnaClass("com.sun.jna.NativeLibrary")
                val k32 = libClass.getMethod("getInstance", String::class.java).invoke(null, "kernel32")
                libClass.getMethod("getFunction", String::class.java).invoke(k32, "SetThreadExecutionState")
            } catch (ex: ReflectiveOperationException) {
                System.err.println("SwingScreenWakeLockNativeImpl: failed to bind SetThreadExecutionState: ${ex.message}")
                null
            } catch (err: LinkageError) {
                System.err.println("SwingScreenWakeLockNativeImpl: kernel32 link failed: ${err.message}")
                null
            }
            val invokeInt = setExecState?.javaClass?.getMethod("invokeInt", Array<Any>::class.java)
            while (true) {
                val targetFlags: Int
                val shouldExit: Boolean
                synchronized(winThreadLock) {
                    while (!winShutdownThread && winDesiredFlags == winAppliedFlags) {
                        try {
                            winThreadLock.wait(25_000L)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            winShutdownThread = true
                            break
                        }
                        if (!winShutdownThread && winDesiredFlags != esContinuous && winAppliedFlags == winDesiredFlags) {
                            break
                        }
                    }
                    targetFlags = if (winShutdownThread) esContinuous else winDesiredFlags
                    shouldExit = winShutdownThread
                }
                if (setExecState != null && invokeInt != null) {
                    try {
                        invokeInt.invoke(setExecState, arrayOf(targetFlags))
                    } catch (ex: ReflectiveOperationException) {
                        System.err.println("SwingScreenWakeLockNativeImpl: SetThreadExecutionState invoke failed: ${ex.message}")
                    } catch (err: LinkageError) {
                        System.err.println("SwingScreenWakeLockNativeImpl: SetThreadExecutionState link error: ${err.message}")
                    }
                }
                synchronized(winThreadLock) {
                    winAppliedFlags = targetFlags
                    winThreadLock.notifyAll()
                }
                if (shouldExit) break
            }
        }, "GenericUI-Swing-ScreenWakeLock").apply {
            isDaemon = true
            start()
        }
        winThread = thread
    }

    private fun stopWindowsKeeperThread() {
        val t = winThread ?: return
        synchronized(winThreadLock) {
            winDesiredFlags = 0x80000000L.toInt()
            winShutdownThread = true
            winThreadLock.notifyAll()
        }
        try {
            t.join(500L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        winThread = null
    }

    private fun acquireLinux(reason: String, kind: WakeLockKind) {
        if (findJnaClass("com.sun.jna.NativeLibrary") == null) return
        if (!linuxHasFdoCookie) {
            try {
                val libClass = requireJnaClass("com.sun.jna.NativeLibrary")
                val ptrClass = requireJnaClass("com.sun.jna.Pointer")
                val ptrSize = requireJnaClass("com.sun.jna.Native").getField("POINTER_SIZE").getInt(null)
                val memClass = requireJnaClass("com.sun.jna.Memory")
                val nullPtr = ptrClass.getField("NULL").get(null)

                val getInstance = libClass.getMethod("getInstance", String::class.java)
                val getFunction = libClass.getMethod("getFunction", String::class.java)
                val glib = getInstance.invoke(null, "glib-2.0")
                val gio = getInstance.invoke(null, "gio-2.0")
                val invokePtr = requireJnaClass("com.sun.jna.Function")
                    .getMethod("invokePointer", Array<Any>::class.java)
                val invokeInt = requireJnaClass("com.sun.jna.Function")
                    .getMethod("invokeInt", Array<Any>::class.java)
                val invokeVoid = requireJnaClass("com.sun.jna.Function")
                    .getMethod("invokeVoid", Array<Any>::class.java)

                val bus = linuxFdoBus ?: invokePtr.invoke(
                    getFunction.invoke(gio, "g_bus_get_sync"),
                    arrayOf(2, nullPtr, nullPtr)
                )?.takeIf { it != nullPtr }?.also { linuxFdoBus = it }

                if (bus != null) {
                    val fnNewStr = getFunction.invoke(glib, "g_variant_new_string")
                    val appVar = invokePtr.invoke(fnNewStr, arrayOf("GenericUI"))
                    val reasonVar = invokePtr.invoke(fnNewStr, arrayOf(reason))
                    val children = memClass.getConstructor(Long::class.javaPrimitiveType)
                        .newInstance((ptrSize * 2).toLong())
                    val setPtr = memClass.getMethod("setPointer", Long::class.javaPrimitiveType, ptrClass)
                    setPtr.invoke(children, 0L, appVar)
                    setPtr.invoke(children, ptrSize.toLong(), reasonVar)
                    val paramsTuple = invokePtr.invoke(
                        getFunction.invoke(glib, "g_variant_new_tuple"),
                        arrayOf(children, 2L)
                    )
                    val reply = invokePtr.invoke(
                        getFunction.invoke(gio, "g_dbus_connection_call_sync"),
                        arrayOf(
                            bus,
                            "org.freedesktop.ScreenSaver",
                            "/org/freedesktop/ScreenSaver",
                            "org.freedesktop.ScreenSaver",
                            "Inhibit",
                            paramsTuple,
                            nullPtr,
                            0,
                            1500,
                            nullPtr,
                            nullPtr
                        )
                    )
                    if (reply != null && reply != nullPtr) {
                        val child0 = invokePtr.invoke(
                            getFunction.invoke(glib, "g_variant_get_child_value"),
                            arrayOf(reply, 0L)
                        )
                        if (child0 != null && child0 != nullPtr) {
                            linuxFdoCookie = invokeInt.invoke(
                                getFunction.invoke(glib, "g_variant_get_uint32"),
                                arrayOf(child0)
                            ) as Int
                            linuxHasFdoCookie = true
                            invokeVoid.invoke(getFunction.invoke(glib, "g_variant_unref"), arrayOf(child0))
                        }
                        invokeVoid.invoke(getFunction.invoke(glib, "g_variant_unref"), arrayOf(reply))
                    }
                }
            } catch (ex: ReflectiveOperationException) {
                System.err.println("SwingScreenWakeLockNativeImpl: Linux DBus inhibit failed: ${ex.message}")
            } catch (err: LinkageError) {
                System.err.println("SwingScreenWakeLockNativeImpl: Linux DBus link failed: ${err.message}")
            }
        }
        if (kind != WakeLockKind.PARTIAL_CPU && !linuxXssActive) {
            try {
                val libClass = requireJnaClass("com.sun.jna.NativeLibrary")
                val ptrClass = requireJnaClass("com.sun.jna.Pointer")
                val nullPtr = ptrClass.getField("NULL").get(null)
                val intByRefClass = requireJnaClass("com.sun.jna.ptr.IntByReference")
                val getInstance = libClass.getMethod("getInstance", String::class.java)
                val getFunction = libClass.getMethod("getFunction", String::class.java)
                val fnClass = requireJnaClass("com.sun.jna.Function")
                val invokePtr = fnClass.getMethod("invokePointer", Array<Any>::class.java)
                val invokeInt = fnClass.getMethod("invokeInt", Array<Any>::class.java)
                val invokeVoid = fnClass.getMethod("invokeVoid", Array<Any>::class.java)

                val x11 = getInstance.invoke(null, "X11")
                val xss = getInstance.invoke(null, "Xss")
                val dpy = linuxXDisplay ?: invokePtr.invoke(
                    getFunction.invoke(x11, "XOpenDisplay"),
                    arrayOf(nullPtr)
                )?.takeIf { it != nullPtr }?.also { linuxXDisplay = it }
                if (dpy != null) {
                    val evBase = intByRefClass.getConstructor(Int::class.javaPrimitiveType).newInstance(0)
                    val errBase = intByRefClass.getConstructor(Int::class.javaPrimitiveType).newInstance(0)
                    val hasExt = invokeInt.invoke(
                        getFunction.invoke(xss, "XScreenSaverQueryExtension"),
                        arrayOf(dpy, evBase, errBase)
                    ) as Int
                    if (hasExt != 0) {
                        invokeVoid.invoke(getFunction.invoke(xss, "XScreenSaverSuspend"), arrayOf(dpy, 1))
                        invokeInt.invoke(getFunction.invoke(x11, "XFlush"), arrayOf(dpy))
                        linuxXssActive = true
                    }
                }
            } catch (ex: ReflectiveOperationException) {
                System.err.println("SwingScreenWakeLockNativeImpl: X11 XScreenSaverSuspend failed: ${ex.message}")
            } catch (err: LinkageError) {
                System.err.println("SwingScreenWakeLockNativeImpl: X11/Xss link failed: ${err.message}")
            }
        }
    }

    private fun releaseLinux() {
        if (linuxHasFdoCookie && linuxFdoBus != null) {
            try {
                val libClass = requireJnaClass("com.sun.jna.NativeLibrary")
                val ptrClass = requireJnaClass("com.sun.jna.Pointer")
                val ptrSize = requireJnaClass("com.sun.jna.Native").getField("POINTER_SIZE").getInt(null)
                val memClass = requireJnaClass("com.sun.jna.Memory")
                val nullPtr = ptrClass.getField("NULL").get(null)
                val getInstance = libClass.getMethod("getInstance", String::class.java)
                val getFunction = libClass.getMethod("getFunction", String::class.java)
                val fnClass = requireJnaClass("com.sun.jna.Function")
                val invokePtr = fnClass.getMethod("invokePointer", Array<Any>::class.java)
                val invokeVoid = fnClass.getMethod("invokeVoid", Array<Any>::class.java)

                val glib = getInstance.invoke(null, "glib-2.0")
                val gio = getInstance.invoke(null, "gio-2.0")
                val cookieVar = invokePtr.invoke(getFunction.invoke(glib, "g_variant_new_uint32"), arrayOf(linuxFdoCookie))
                val children = memClass.getConstructor(Long::class.javaPrimitiveType).newInstance(ptrSize.toLong())
                memClass.getMethod("setPointer", Long::class.javaPrimitiveType, ptrClass)
                    .invoke(children, 0L, cookieVar)
                val paramsTuple = invokePtr.invoke(
                    getFunction.invoke(glib, "g_variant_new_tuple"),
                    arrayOf(children, 1L)
                )
                val reply = invokePtr.invoke(
                    getFunction.invoke(gio, "g_dbus_connection_call_sync"),
                    arrayOf(
                        linuxFdoBus!!,
                        "org.freedesktop.ScreenSaver",
                        "/org/freedesktop/ScreenSaver",
                        "org.freedesktop.ScreenSaver",
                        "UnInhibit",
                        paramsTuple,
                        nullPtr,
                        0,
                        1500,
                        nullPtr,
                        nullPtr
                    )
                )
                if (reply != null && reply != nullPtr) {
                    invokeVoid.invoke(getFunction.invoke(glib, "g_variant_unref"), arrayOf(reply))
                }
            } catch (ex: ReflectiveOperationException) {
                System.err.println("SwingScreenWakeLockNativeImpl: Linux DBus UnInhibit failed: ${ex.message}")
            } catch (err: LinkageError) {
                System.err.println("SwingScreenWakeLockNativeImpl: Linux DBus UnInhibit link failed: ${err.message}")
            }
            linuxFdoCookie = 0
            linuxHasFdoCookie = false
        }
        if (linuxXssActive && linuxXDisplay != null) {
            try {
                val libClass = requireJnaClass("com.sun.jna.NativeLibrary")
                val getInstance = libClass.getMethod("getInstance", String::class.java)
                val getFunction = libClass.getMethod("getFunction", String::class.java)
                val fnClass = requireJnaClass("com.sun.jna.Function")
                val invokeInt = fnClass.getMethod("invokeInt", Array<Any>::class.java)
                val invokeVoid = fnClass.getMethod("invokeVoid", Array<Any>::class.java)
                val x11 = getInstance.invoke(null, "X11")
                val xss = getInstance.invoke(null, "Xss")
                invokeVoid.invoke(getFunction.invoke(xss, "XScreenSaverSuspend"), arrayOf(linuxXDisplay!!, 0))
                invokeInt.invoke(getFunction.invoke(x11, "XFlush"), arrayOf(linuxXDisplay!!))
            } catch (ex: ReflectiveOperationException) {
                System.err.println("SwingScreenWakeLockNativeImpl: X11 XScreenSaverSuspend restore failed: ${ex.message}")
            } catch (err: LinkageError) {
                System.err.println("SwingScreenWakeLockNativeImpl: X11/Xss restore link failed: ${err.message}")
            }
            linuxXssActive = false
        }
    }

    private fun closeLinuxDisplayIfNeeded() {
        val dpy = linuxXDisplay ?: return
        linuxXDisplay = null
        try {
            val libClass = requireJnaClass("com.sun.jna.NativeLibrary")
            val x11 = libClass.getMethod("getInstance", String::class.java).invoke(null, "X11")
            val closeFn = libClass.getMethod("getFunction", String::class.java).invoke(x11, "XCloseDisplay")
            requireJnaClass("com.sun.jna.Function")
                .getMethod("invokeInt", Array<Any>::class.java)
                .invoke(closeFn, arrayOf(dpy))
        } catch (ex: ReflectiveOperationException) {
            System.err.println("SwingScreenWakeLockNativeImpl: XCloseDisplay failed: ${ex.message}")
        } catch (err: LinkageError) {
            System.err.println("SwingScreenWakeLockNativeImpl: XCloseDisplay link failed: ${err.message}")
        }
    }

    private fun createMacIoPmAssertion(assertionType: String, reason: String): Int {
        if (findJnaClass("com.sun.jna.NativeLibrary") == null) return 0
        return try {
            val libClass = requireJnaClass("com.sun.jna.NativeLibrary")
            val memClass = requireJnaClass("com.sun.jna.Memory")
            val ptrClass = requireJnaClass("com.sun.jna.Pointer")
            val nullPtr = ptrClass.getField("NULL").get(null)
            val fnClass = requireJnaClass("com.sun.jna.Function")
            val invokePtr = fnClass.getMethod("invokePointer", Array<Any>::class.java)
            val invokeInt = fnClass.getMethod("invokeInt", Array<Any>::class.java)
            val invokeVoid = fnClass.getMethod("invokeVoid", Array<Any>::class.java)
            val cf = libClass.getMethod("getInstance", String::class.java).invoke(null, "CoreFoundation")
            val fnCreateCf = libClass.getMethod("getFunction", String::class.java).invoke(cf, "CFStringCreateWithCString")
            val fnReleaseCf = libClass.getMethod("getFunction", String::class.java).invoke(cf, "CFRelease")

            fun toCfString(text: String): Any? {
                val utf8 = text.toByteArray(Charsets.UTF_8)
                val cMem = memClass.getConstructor(Long::class.javaPrimitiveType).newInstance((utf8.size + 1).toLong())
                memClass.getMethod(
                    "write",
                    Long::class.javaPrimitiveType,
                    ByteArray::class.java,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                ).invoke(cMem, 0L, utf8, 0, utf8.size)
                memClass.getMethod("setByte", Long::class.javaPrimitiveType, Byte::class.javaPrimitiveType)
                    .invoke(cMem, utf8.size.toLong(), 0.toByte())
                return invokePtr.invoke(fnCreateCf, arrayOf(nullPtr, cMem, 0x08000100))
            }

            val typeCf = toCfString(assertionType) ?: return 0
            val reasonCf = toCfString(reason) ?: run {
                invokeVoid.invoke(fnReleaseCf, arrayOf(typeCf))
                return 0
            }
            try {
                val ioKit = libClass.getMethod("getInstance", String::class.java).invoke(null, "IOKit")
                val createAssertion = libClass.getMethod("getFunction", String::class.java)
                    .invoke(ioKit, "IOPMAssertionCreateWithName")
                val intByRefClass = requireJnaClass("com.sun.jna.ptr.IntByReference")
                val idRef = intByRefClass.getConstructor(Int::class.javaPrimitiveType).newInstance(0)
                val kr = invokeInt.invoke(createAssertion, arrayOf(typeCf, 255, reasonCf, idRef)) as Int
                if (kr == 0) intByRefClass.getMethod("getValue").invoke(idRef) as Int else 0
            } finally {
                invokeVoid.invoke(fnReleaseCf, arrayOf(reasonCf))
                invokeVoid.invoke(fnReleaseCf, arrayOf(typeCf))
            }
        } catch (ex: ReflectiveOperationException) {
            System.err.println("SwingScreenWakeLockNativeImpl: IOKit IOPMAssertionCreateWithName failed: ${ex.message}")
            0
        } catch (err: LinkageError) {
            System.err.println("SwingScreenWakeLockNativeImpl: IOKit link failed: ${err.message}")
            0
        }
    }

    private fun releaseMacIoPmAssertion(assertionId: Int) {
        if (assertionId == 0 || findJnaClass("com.sun.jna.NativeLibrary") == null) return
        try {
            val libClass = requireJnaClass("com.sun.jna.NativeLibrary")
            val ioKit = libClass.getMethod("getInstance", String::class.java).invoke(null, "IOKit")
            val fn = libClass.getMethod("getFunction", String::class.java).invoke(ioKit, "IOPMAssertionRelease")
            requireJnaClass("com.sun.jna.Function")
                .getMethod("invokeInt", Array<Any>::class.java)
                .invoke(fn, arrayOf(assertionId))
        } catch (ex: ReflectiveOperationException) {
            System.err.println("SwingScreenWakeLockNativeImpl: IOKit IOPMAssertionRelease failed: ${ex.message}")
        } catch (err: LinkageError) {
            System.err.println("SwingScreenWakeLockNativeImpl: IOKit release link failed: ${err.message}")
        }
    }

    private fun requireJnaClass(name: String): Class<*> =
        jnaClassLoader(name) ?: throw ClassNotFoundException(name)

    private fun findJnaClass(name: String): Class<*>? = try {
        jnaClassLoader(name)
    } catch (_: ClassNotFoundException) {
        null
    } catch (_: LinkageError) {
        null
    }
}
