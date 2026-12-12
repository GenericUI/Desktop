@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.gtk.GtkWindowNativeImpl
import com.nexustools.genericui.kde.KdeDynamicBindings
import com.nexustools.genericui.kde.KdeWindowNativeImpl
import com.nexustools.genericui.window.WindowAspectRatioHelper
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val linuxWindowAspectRatioAndX11HintsSuite: JestSuiteNode = jestSuite("LinuxWindowAspectRatioAndX11HintsTest") {

    it("x11HintsBridgeSetsAndClearsPAspectAndPopulatesNetWmStateClientMessage") {
        memScoped {
                val (num, den) = LinuxX11WindowHintsBridge.aspectFraction(16.0 / 9.0)
                expect(num).toEqual(17778)
                expect(den).toEqual(10000)

                val hintsBuf = allocArray<LongVar>(18)
                for (i in 0 until 18) {
                    hintsBuf[i] = 0L
                }
                val hintsInts = hintsBuf.reinterpret<IntVar>()

                LinuxX11WindowHintsBridge.applySizeHintsAspectRatioBuffer(hintsBuf, 16.0 / 9.0)
                expect((hintsBuf[0] and LinuxX11WindowHintsBridge.P_ASPECT) != 0L).toBe(true)
                expect(hintsInts[12]).toEqual(17778)
                expect(hintsInts[13]).toEqual(10000)
                expect(hintsInts[14]).toEqual(17778)
                expect(hintsInts[15]).toEqual(10000)

                LinuxX11WindowHintsBridge.applySizeHintsAspectRatioBuffer(hintsBuf, null)
                expect(hintsBuf[0] and LinuxX11WindowHintsBridge.P_ASPECT).toEqual(0L)
                expect(hintsInts[12]).toEqual(0)
                expect(hintsInts[13]).toEqual(0)
                expect(hintsInts[14]).toEqual(0)
                expect(hintsInts[15]).toEqual(0)

                // If libX11.so.6 is present in this Linux host environment, also verify real XAllocSizeHints/XFree round-trip
                if (LinuxX11WindowHintsBridge.ensureLoaded()) {
                    val nativeHints = LinuxX11WindowHintsBridge.allocSizeHints()
                    if (nativeHints != null) {
                        try {
                            LinuxX11WindowHintsBridge.applySizeHintsAspectRatioBuffer(nativeHints, 16.0 / 9.0)
                            expect((nativeHints.reinterpret<LongVar>()[0] and LinuxX11WindowHintsBridge.P_ASPECT) != 0L).toBe(true)
                            LinuxX11WindowHintsBridge.applySizeHintsAspectRatioBuffer(nativeHints, null)
                            expect(nativeHints.reinterpret<LongVar>()[0] and LinuxX11WindowHintsBridge.P_ASPECT).toEqual(0L)
                        } finally {
                            LinuxX11WindowHintsBridge.freeX11Object(nativeHints)
                        }
                    }
                }

                val eventBuf = allocArray<LongVar>(24)
                val eventInts = eventBuf.reinterpret<IntVar>()
                LinuxX11WindowHintsBridge.populateNetWmStateEventBuffer(
                    eventBuf = eventBuf,
                    display = null,
                    windowXid = 0x123456uL,
                    netWmStateAtom = 300uL,
                    stateAtom = 400uL,
                    add = true
                )
                expect(eventInts[0]).toEqual(LinuxX11WindowHintsBridge.CLIENT_MESSAGE)
                expect(eventInts[4]).toEqual(1)
                expect(eventInts[12]).toEqual(32)
                expect(eventBuf[4]).toEqual(0x123456L)
                expect(eventBuf[5]).toEqual(300L)
                expect(eventBuf[7]).toEqual(LinuxX11WindowHintsBridge.NET_WM_STATE_ADD)
                expect(eventBuf[8]).toEqual(400L)
                expect(eventBuf[10]).toEqual(1L)

                LinuxX11WindowHintsBridge.populateNetWmStateEventBuffer(
                    eventBuf = eventBuf,
                    display = null,
                    windowXid = 0x123456uL,
                    netWmStateAtom = 300uL,
                    stateAtom = 400uL,
                    add = false
                )
                expect(eventBuf[7]).toEqual(LinuxX11WindowHintsBridge.NET_WM_STATE_REMOVE)
            }
    }


    it("gtkWindowAlwaysOnTopAndAspectRatioClampInNormalVsUnconstrainedStates") {

        val impl = GtkWindowNativeImpl()
        val sixteenByNine = 16.0 / 9.0

        expect(impl.isAlwaysOnTop()).toBe(false)
        impl.setAlwaysOnTop(true)
        expect(impl.isAlwaysOnTop()).toBe(true)
        expect(impl.nativeWidget.attributes["alwaysOnTop"]).toEqual(true)
        impl.setAlwaysOnTop(false)
        expect(impl.isAlwaysOnTop()).toBe(false)
        expect(impl.nativeWidget.attributes["alwaysOnTop"]).toEqual(false)

        expect(impl.getAspectRatio()).toBeNull()
        impl.setAspectRatio(sixteenByNine)
        expect(impl.getAspectRatio()).toEqual(sixteenByNine)

        impl.setWindowSize(Size(1600, 1000))
        expect(impl.getWindowSize()).toEqual(Size(1600, 900))

        // Simulate interactive GTK Configure resize in NORMAL state
        impl.syncHostClientSize(widthPx = 1600, heightPx = 1100, fullscreenNow = false, maximizedNow = false)
        expect(impl.getWindowState()).toEqual(WindowState.NORMAL)
        expect(WindowAspectRatioHelper.matchesAspectRatio(impl.getWindowSize(), sixteenByNine, tolerancePx = 2)).toBe(true)

        // Maximized fills work area unconstrained
        impl.syncHostClientSize(widthPx = 1920, heightPx = 1200, fullscreenNow = false, maximizedNow = true)
        expect(impl.getWindowState()).toEqual(WindowState.MAXIMIZED)
        expect(impl.getWindowSize()).toEqual(Size(1920, 1200))

        // Fullscreen fills display unconstrained
        impl.syncHostClientSize(widthPx = 2560, heightPx = 1600, fullscreenNow = true, maximizedNow = false)
        expect(impl.getWindowState()).toEqual(WindowState.FULLSCREEN)
        expect(impl.isFullscreen()).toBe(true)
        expect(impl.getWindowSize()).toEqual(Size(2560, 1600))

        // Restore to NORMAL re-enforces aspect ratio
        impl.syncHostClientSize(widthPx = 1280, heightPx = 850, fullscreenNow = false, maximizedNow = false)
        expect(impl.getWindowState()).toEqual(WindowState.NORMAL)
        expect(WindowAspectRatioHelper.matchesAspectRatio(impl.getWindowSize(), sixteenByNine, tolerancePx = 2)).toBe(true)

        impl.setAspectRatio(null)
        var caughtFailure1: Throwable? = null
        try {
            impl.setAspectRatio(0.0)
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is IllegalArgumentException).toBe(true)

    }


    it("kdeWindowAlwaysOnTopFlagAndAspectRatioClampInNormalVsUnconstrainedStates") {

        val impl = KdeWindowNativeImpl()
        val sixteenByNine = 16.0 / 9.0

        expect(impl.isAlwaysOnTop()).toBe(false)
        expect(impl.nativeWidget.kdeWindowFlags and KdeDynamicBindings.WINDOW_STAYS_ON_TOP_HINT).toEqual(0)

        impl.setAlwaysOnTop(true)
        expect(impl.isAlwaysOnTop()).toBe(true)
        expect((impl.nativeWidget.kdeWindowFlags and KdeDynamicBindings.WINDOW_STAYS_ON_TOP_HINT) != 0).toBe(true)
        expect(impl.nativeWidget.attributes["kdeWindowFlags"]).toEqual(impl.nativeWidget.kdeWindowFlags)

        impl.setAlwaysOnTop(false)
        expect(impl.isAlwaysOnTop()).toBe(false)
        expect(impl.nativeWidget.kdeWindowFlags and KdeDynamicBindings.WINDOW_STAYS_ON_TOP_HINT).toEqual(0)

        // Tool-modal owned window with alwaysOnTopOfOwner retains WINDOW_STAYS_ON_TOP_HINT
        val owner = KdeWindowNativeImpl()
        impl.configureAsToolModalWindow(
            ownerWindow = owner,
            showInTaskbar = false,
            minimizable = false,
            alwaysOnTopOfOwner = true
        )
        expect((impl.nativeWidget.kdeWindowFlags and KdeDynamicBindings.WINDOW_STAYS_ON_TOP_HINT) != 0).toBe(true)
        impl.setAlwaysOnTop(false)
        expect((impl.nativeWidget.kdeWindowFlags and KdeDynamicBindings.WINDOW_STAYS_ON_TOP_HINT) != 0).toBe(true)

        val main = KdeWindowNativeImpl()
        main.setAspectRatio(sixteenByNine)
        main.setWindowSize(Size(1600, 1000))
        expect(main.getWindowSize()).toEqual(Size(1600, 900))

        main.syncHostClientSize(widthPx = 1600, heightPx = 1100, fullscreenNow = false, maximizedNow = false)
        expect(main.getWindowState()).toEqual(WindowState.NORMAL)
        expect(WindowAspectRatioHelper.matchesAspectRatio(main.getWindowSize(), sixteenByNine, tolerancePx = 2)).toBe(true)

        main.syncHostClientSize(widthPx = 1920, heightPx = 1200, fullscreenNow = false, maximizedNow = true)
        expect(main.getWindowState()).toEqual(WindowState.MAXIMIZED)
        expect(main.getWindowSize()).toEqual(Size(1920, 1200))

        main.syncHostClientSize(widthPx = 2560, heightPx = 1600, fullscreenNow = true, maximizedNow = false)
        expect(main.getWindowState()).toEqual(WindowState.FULLSCREEN)
        expect(main.isFullscreen()).toBe(true)
        expect(main.getWindowSize()).toEqual(Size(2560, 1600))

        main.syncHostClientSize(widthPx = 1280, heightPx = 850, fullscreenNow = false, maximizedNow = false)
        expect(main.getWindowState()).toEqual(WindowState.NORMAL)
        expect(WindowAspectRatioHelper.matchesAspectRatio(main.getWindowSize(), sixteenByNine, tolerancePx = 2)).toBe(true)

        main.setAspectRatio(null)
        var caughtFailure2: Throwable? = null
        try {
            main.setAspectRatio(-16.0 / 9.0)
        } catch (t: Throwable) {
            caughtFailure2 = t
        }
        expect(caughtFailure2 is IllegalArgumentException).toBe(true)

    }


    it("x11HintsPMinSizeAndUndecoratedGtkKdeMinWindowSizeEnforcement") {
        memScoped {
                val hintsBuf = allocArray<LongVar>(18)
                for (i in 0 until 18) hintsBuf[i] = 0L
                val hintsInts = hintsBuf.reinterpret<IntVar>()

                LinuxX11WindowHintsBridge.applySizeHintsMinSizeBuffer(hintsBuf, 360, 220)
                expect((hintsBuf[0] and LinuxX11WindowHintsBridge.P_MIN_SIZE) != 0L).toBe(true)
                expect(hintsInts[6]).toEqual(360)
                expect(hintsInts[7]).toEqual(220)

                LinuxX11WindowHintsBridge.applySizeHintsMinSizeBuffer(hintsBuf, null, null)
                expect(hintsBuf[0] and LinuxX11WindowHintsBridge.P_MIN_SIZE).toEqual(0L)
                expect(hintsInts[6]).toEqual(0)
                expect(hintsInts[7]).toEqual(0)

                // Verify GTK4 and KDE undecorated windows enforce minWindowSize on host resize events
                // both with and without an aspectRatio lock.
                val gtkWin = GtkWindowNativeImpl()
                gtkWin.setUndecorated(true)
                gtkWin.setMinWindowSize(Size(360, 220))
                gtkWin.syncHostClientSize(widthPx = 200, heightPx = 140, fullscreenNow = false, maximizedNow = false)
                expect(gtkWin.getWindowSize()).toEqual(Size(360, 220))

                gtkWin.setAspectRatio(16.0 / 9.0)
                gtkWin.syncHostClientSize(widthPx = 240, heightPx = 150, fullscreenNow = false, maximizedNow = false)
                expect(gtkWin.getWindowSize().width >= 360).toBe(true)
                expect(gtkWin.getWindowSize().height >= 220).toBe(true)
                expect(WindowAspectRatioHelper.matchesAspectRatio(gtkWin.getWindowSize(), 16.0 / 9.0, tolerancePx = 2)).toBe(true)

                val kdeWin = KdeWindowNativeImpl()
                kdeWin.setUndecorated(true)
                kdeWin.setMinWindowSize(Size(360, 220))
                kdeWin.syncHostClientSize(widthPx = 200, heightPx = 140, fullscreenNow = false, maximizedNow = false)
                expect(kdeWin.getWindowSize()).toEqual(Size(360, 220))

                kdeWin.setAspectRatio(16.0 / 9.0)
                kdeWin.syncHostClientSize(widthPx = 240, heightPx = 150, fullscreenNow = false, maximizedNow = false)
                expect(kdeWin.getWindowSize().width >= 360).toBe(true)
                expect(kdeWin.getWindowSize().height >= 220).toBe(true)
                expect(WindowAspectRatioHelper.matchesAspectRatio(kdeWin.getWindowSize(), 16.0 / 9.0, tolerancePx = 2)).toBe(true)
            }
    }
}
