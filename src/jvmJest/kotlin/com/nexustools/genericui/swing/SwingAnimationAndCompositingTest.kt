package com.nexustools.genericui.swing

import com.nexustools.genericui.animation.AnimationSpec
import com.nexustools.genericui.animation.Animator
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.genericui.style.css.StyledVisualSpec
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.genericui.threading.GenericUiThreading
import java.awt.Color
import java.awt.DisplayMode
import java.awt.Graphics
import java.awt.GraphicsConfiguration
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.event.WindowEvent
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.image.ColorModel
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JPanel
import javax.swing.SwingUtilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class MockDisplayDevice(
    initialRefreshRate: Int
) : GraphicsDevice() {
    @Volatile
    var mode: DisplayMode = DisplayMode(1920, 1080, 32, initialRefreshRate)

    val config: GraphicsConfiguration = object : GraphicsConfiguration() {
        override fun getDevice(): GraphicsDevice = this@MockDisplayDevice
        override fun getColorModel(): ColorModel = ColorModel.getRGBdefault()
        override fun getColorModel(transparency: Int): ColorModel = ColorModel.getRGBdefault()
        override fun getDefaultTransform(): AffineTransform = AffineTransform()
        override fun getNormalizingTransform(): AffineTransform = AffineTransform()
        override fun getBounds(): Rectangle = Rectangle(0, 0, mode.width, mode.height)
    }

    override fun getType(): Int = TYPE_RASTER_SCREEN
    override fun getIDstring(): String = "MockMonitor"
    override fun getConfigurations(): Array<GraphicsConfiguration> = arrayOf(config)
    override fun getDefaultConfiguration(): GraphicsConfiguration = config
    override fun getDisplayMode(): DisplayMode = mode
}
private class MockMonitorPanel(
    initialGc: GraphicsConfiguration?
) : JPanel() {
    @Volatile
    var currentGc: GraphicsConfiguration? = initialGc

    override fun getGraphicsConfiguration(): GraphicsConfiguration? = currentGc

    fun moveToDisplay(newGc: GraphicsConfiguration?) {
        val old = currentGc
        currentGc = newGc
        firePropertyChange("graphicsConfiguration", old, newGc)
    }
}
private fun runEdtAware(block: () -> Unit) {
    if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
        block()
    } else {
        SwingUtilities.invokeAndWait { block() }
    }
}
private fun awaitCondition(timeoutMs: Long = 1_500L, predicate: () -> Boolean): Boolean {
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    while (System.nanoTime() < deadline) {
        if (predicate()) return true
        Thread.sleep(10L)
    }
    return predicate()
}

@JestSuite
val swingAnimationAndCompositingSuite: JestSuiteNode = jestSuite("SwingAnimationAndCompositingTest") {

    it("swingAnimationNativeImplTracksMonitorRefreshRatesAcrossDisplaysAndUnknownFallback") {

        val factory = SwingNativeFactory()
        val created = factory.createAnimationScheduler()
        expect(created is SwingAnimationNativeImpl).toBe(true)
        val scheduler = created as SwingAnimationNativeImpl

        try {
            val defaultFallback = scheduler.getRefreshRateHz()
            expect(defaultFallback >= 1.0).toBe(true)
            if (GraphicsEnvironment.isHeadless()) {
                expect(defaultFallback).toEqual(60.0)
            }

            val dev60 = MockDisplayDevice(60)
            val dev120 = MockDisplayDevice(120)
            val dev144 = MockDisplayDevice(144)
            val dev240 = MockDisplayDevice(240)
            val devUnknown = MockDisplayDevice(DisplayMode.REFRESH_RATE_UNKNOWN)

            val win1 = MockMonitorPanel(dev60.config)
            scheduler.registerWindow(win1)
            expect(scheduler.getRefreshRateHz()).toEqual(60.0)

            // Simulate moving win1 onto 120Hz ProMotion monitor
            win1.moveToDisplay(dev120.config)
            expect(scheduler.getRefreshRateHz()).toEqual(120.0)

            // Simulate moving win1 onto 144Hz monitor, then 240Hz monitor
            win1.moveToDisplay(dev144.config)
            expect(scheduler.getRefreshRateHz()).toEqual(144.0)

            win1.moveToDisplay(dev240.config)
            expect(scheduler.getRefreshRateHz()).toEqual(240.0)

            // Second window on 120Hz becomes most-recently registered; unregistering falls back to win1 (240Hz)
            val win2 = MockMonitorPanel(dev120.config)
            scheduler.registerWindow(win2)
            expect(scheduler.getRefreshRateHz()).toEqual(120.0)

            scheduler.unregisterWindow(win2)
            expect(scheduler.getRefreshRateHz()).toEqual(240.0)

            // REFRESH_RATE_UNKNOWN falls back cleanly to default screen device or 60.0
            win1.moveToDisplay(devUnknown.config)
            expect(scheduler.getRefreshRateHz()).toEqual(defaultFallback)
        } finally {
            scheduler.dispose()
        }

    }


    it("swingAnimationNativeImplDrivesVBlankTicksParksWhenIdleAndDisposesCleanly") {

        val scheduler = SwingAnimationNativeImpl()
        try {
            val dev120 = MockDisplayDevice(120)
            scheduler.registerWindow(MockMonitorPanel(dev120.config))

            // Idle before any consumer is registered: pacer has not started or is parked
            expect(scheduler.hasActiveVBlankWork).toBe(false)
            expect(scheduler.isPacerThreadAlive).toBe(false)

            val tickLatch = CountDownLatch(3)
            val frameNumbers = Collections.synchronizedList(mutableListOf<Long>())
            val deltas = Collections.synchronizedList(mutableListOf<Double>())
            val ranOnEdt = AtomicBoolean(true)

            val watcherId = scheduler.watchVBlank { deltaMs, _, frameNumber ->
                if (!SwingUtilities.isEventDispatchThread()) {
                    ranOnEdt.set(false)
                }
                deltas.add(deltaMs)
                frameNumbers.add(frameNumber)
                tickLatch.countDown()
            }

            expect(scheduler.hasActiveVBlankWork).toBe(true)
            expect(scheduler.isPacerThreadAlive).toBe(true)
            expect(tickLatch.await(3, TimeUnit.SECONDS)).toBe(true)
            expect(ranOnEdt.get()).toBe(true)
            expect(frameNumbers.size >= 3 && frameNumbers[0] < frameNumbers[1]).toBe(true)
            expect(deltas.all { it > 0.0 }).toBe(true)

            // Unwatching VBlank returns hasActiveVBlankWork to false and parks pacer thread at 0% CPU
            scheduler.unwatchVBlank(watcherId)
            expect(scheduler.hasActiveVBlankWork).toBe(false)
            expect(awaitCondition(1_500L) { scheduler.pacerThreadState == Thread.State.WAITING }).toBe(true)

            // Timed animation wakes pacer, completes via live ticks, then returns pacer to WAITING
            val updates = AtomicInteger(0)
            val animDone = CountDownLatch(1)
            val handle = scheduler.startAnimation(
                spec = AnimationSpec(durationMs = 45, timingFunction = CssTimingFunction.LINEAR),
                onUpdate = { updates.incrementAndGet() },
                onComplete = { cancelled ->
                    if (!cancelled) animDone.countDown()
                }
            )
            expect(animDone.await(3, TimeUnit.SECONDS)).toBe(true)
            expect(handle.isRunning).toBe(false)
            expect(updates.get() >= 1).toBe(true)
            expect(awaitCondition(1_500L) { scheduler.pacerThreadState == Thread.State.WAITING }).toBe(true)

            scheduler.dispose()
            expect(scheduler.isPacerThreadAlive).toBe(false)
        } finally {
            scheduler.dispose()
        }

        // Switching GenericUI.activeFactory = null / resetForTests disposes Animator's cached SwingAnimationNativeImpl
        val prevFactory = GenericUI.activeFactory
        var capturedScheduler: SwingAnimationNativeImpl? = null
        val customFactory = object : NativeFactory by SwingNativeFactory() {
            override fun createAnimationScheduler() = SwingAnimationNativeImpl().also {
                capturedScheduler = it
            }
        }
        try {
            GenericUI.initialize(customFactory)
            val tickLatch = CountDownLatch(1)
            Animator.watchVBlank { _, _, _ -> tickLatch.countDown() }
            expect(tickLatch.await(3, TimeUnit.SECONDS)).toBe(true)
            val liveScheduler = capturedScheduler
            expect(liveScheduler).toBeNotNull()
            expect(liveScheduler!!.hasActiveVBlankWork).toBe(true)
            expect(liveScheduler.isPacerThreadAlive).toBe(true)

            GenericUI.activeFactory = null
            expect(liveScheduler.isDisposed).toBe(true)
            expect(awaitCondition(1_500L) { !liveScheduler.isPacerThreadAlive }).toBe(true)

            // Same disposal guarantee through GenericUI.resetForTests()
            capturedScheduler = null
            GenericUI.initialize(customFactory)
            val tickLatch2 = CountDownLatch(1)
            Animator.watchVBlank { _, _, _ -> tickLatch2.countDown() }
            expect(tickLatch2.await(3, TimeUnit.SECONDS)).toBe(true)
            val resetScheduler = capturedScheduler
            expect(resetScheduler).toBeNotNull()
            GenericUI.resetForTests()
            expect(resetScheduler!!.isDisposed).toBe(true)
            expect(awaitCondition(1_500L) { !resetScheduler.isPacerThreadAlive }).toBe(true)
        } finally {
            GenericUI.resetForTests()
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            }
        }

    }


    it("swingBaseNativeImplDisablesNativeTransitionStubsAndCssTransitionStepsSmoothly") {

        val baseImpl = SwingBaseNativeImpl()
        expect(baseImpl.supportsNativeTransitions()).toBe(false)
        expect(baseImpl.runNativeTransition(
                property = "opacity",
                fromValue = "1.0",
                toValue = "0.0",
                spec = CssTransitionSpec(CssTransitionProperty.Property(CssProperty.OPACITY), CssLength.ms(200f)),
                onComplete = {}
            )).toBe(false)
        expect(SwingTabContainerImpl().supportsNativeFadeTransition).toBe(false)
        baseImpl.dispose()

        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        val win = Window("SwingTransitionTest").apply {
            setWindowSize(Size(320, 200))
        }
        try {
            val hud = StyledContainer().apply {
                style.width = CssLength.px(200)
                style.height = CssLength.px(80)
            }
            win.setContent(hud)
            win.show(factory)

            val nativeHud = hud.ensureNativeImpl() as SwingStyledContainerImpl
            val baseStyle = ComputedStyle(
                opacity = 1.0f,
                transitions = listOf(CssTransitionSpec(CssTransitionProperty.Property(CssProperty.OPACITY), CssLength.ms(400f), CssTimingFunction.LINEAR))
            )
            val hiddenStyle = ComputedStyle(
                opacity = 0.0f,
                transitions = listOf(CssTransitionSpec(CssTransitionProperty.Property(CssProperty.OPACITY), CssLength.ms(400f), CssTimingFunction.LINEAR))
            )

            hud.applyComputedStyle(baseStyle)
            GenericUiThreading.flushAllQueues()
            runEdtAware {}
            expect(kotlin.math.abs((nativeHud.getOpacityInternal()) - (1.0f)) <= (0.001f)).toBe(true)

            // Transitioning opacity via ComputedStyle must NOT snap to 0.0f on frame 0
            hud.applyComputedStyle(hiddenStyle)
            GenericUiThreading.flushAllQueues()
            runEdtAware {}
            expect(hud.transitionController.hasActiveSoftwareTransition("opacity")).toBe(true)
            expect(nativeHud.getOpacityInternal() >= 0.85f).toBe(true)

            Animator.advanceTimeBy(200.0)
            GenericUiThreading.flushAllQueues()
            runEdtAware {}
            val midOpacity = nativeHud.getOpacityInternal()
            expect(midOpacity in 0.25f..0.75f).toBe(true)

            Animator.flushAll()
            GenericUiThreading.flushAllQueues()
            runEdtAware {}
            expect(kotlin.math.abs((nativeHud.getOpacityInternal()) - (0.0f)) <= (0.001f)).toBe(true)
            expect(hud.transitionController.hasActiveSoftwareTransition("opacity")).toBe(false)
        } finally {
            Animator.cancelAllAnimations()
            win.close()
            win.dispose()
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }

    }


    it("swingStyledContainerSkipsBackdropBlurWhenTransparentAndAlphaCompositesMidFade") {

        val parent = JPanel(null).apply {
            setBounds(0, 0, 200, 100)
            isOpaque = false
        }

        val splitBackdrop = object : JPanel() {
            override fun paintComponent(g: Graphics) {
                g.color = Color.RED
                g.fillRect(0, 0, width / 2, height)
                g.color = Color.BLUE
                g.fillRect(width / 2, 0, width - width / 2, height)
            }
        }.apply {
            setBounds(0, 0, 200, 100)
        }

        val hudGlass = SwingStyledContainerImpl().apply {
            setStyledVisuals(
                StyledVisualSpec(
                    backgroundColor = RgbaColor(0, 0, 0, 0),
                    backdropBlurPx = 8f,
                    backdropFilter = CssFilter.blur(CssLength.px(8))
                )
            )
            nativeWidget.setBounds(0, 0, 200, 100)
        }
        val hudLabel = SwingTextImpl("span", "").apply {
            setText("HUD")
            nativeWidget.foreground = Color.GREEN
            nativeWidget.setBounds(10, 10, 80, 24)
        }
        hudGlass.addChildNative(hudLabel, -1)

        // Swing paints children in reverse order (index 1 before index 0)
        parent.add(hudGlass.nativeWidget)
        parent.add(splitBackdrop)

        fun renderAtOpacity(alpha: Float): BufferedImage {
            hudGlass.setOpacityInternal(alpha)
            val bmp = BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB)
            val g2 = bmp.createGraphics()
            try {
                parent.paint(g2)
            } finally {
                g2.dispose()
            }
            return bmp
        }

        try {
            // 1. At opacity <= 0.004f, backdrop blur and children are skipped completely
            for (hiddenAlpha in listOf(0.0f, 0.004f)) {
                val hiddenBmp = renderAtOpacity(hiddenAlpha)
                val seamPixel = hiddenBmp.getRGB(99, 50)
                val redCh = (seamPixel ushr 16) and 0xFF
                val blueCh = seamPixel and 0xFF
                expect(redCh).toEqual(255)
                expect(blueCh).toEqual(0)
            }

            // 2. At opacity = 0.5f, backdrop blur composites smoothly at half strength compared to 1.0f
            val midBmp = renderAtOpacity(0.5f)
            val fullBmp = renderAtOpacity(1.0f)

            val midBlue = midBmp.getRGB(99, 50) and 0xFF
            val fullBlue = fullBmp.getRGB(99, 50) and 0xFF
            expect(fullBlue > 30).toBe(true)
            expect(midBlue in 10 until fullBlue).toBe(true)
        } finally {
            hudLabel.dispose()
            hudGlass.dispose()
        }

    }


    it("swingWindowFullscreenBeforeShowAndAlwaysOnTopDeiconifyRestoreBehaveCleanly") {

        val scheduler = SwingAnimationNativeImpl()
        try {
            val baseTracked = scheduler.getTrackedWindowCount()
            runEdtAware {
                val win = SwingWindowImpl()
                try {
                    win.setFullscreen(true)
                    win.setAlwaysOnTop(true)
                    win.showWindow()

                    expect(scheduler.getTrackedWindowCount() >= baseTracked + 1).toBe(true)

                    val frame = win.jFrame
                    if (frame != null) {
                        expect(frame.isUndecorated).toBe(true)
                        // Verify windowDeiconified restores isAlwaysOnTop when alwaysOnTopFlag is true
                        frame.isAlwaysOnTop = false
                        val deiconifiedEvent = WindowEvent(frame, WindowEvent.WINDOW_DEICONIFIED)
                        frame.windowListeners.forEach { it.windowDeiconified(deiconifiedEvent) }
                        expect(frame.isAlwaysOnTop).toBe(true)
                    } else {
                        expect(win.isFullscreen()).toBe(true)
                        expect(win.isAlwaysOnTop()).toBe(true)
                    }
                } finally {
                    win.closeWindow()
                    win.dispose()
                }
            }
            expect(scheduler.getTrackedWindowCount()).toEqual(baseTracked)
        } finally {
            scheduler.dispose()
        }

    }
}
