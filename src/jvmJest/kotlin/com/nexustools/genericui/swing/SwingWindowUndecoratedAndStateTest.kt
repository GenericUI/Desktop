package com.nexustools.genericui.swing

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.window.TitleBar
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import javax.swing.SwingUtilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun runEdtAware(block: () -> Unit) {
    if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
        block()
    } else {
        SwingUtilities.invokeAndWait { block() }
    }
}

@JestSuite
val swingWindowUndecoratedAndStateSuite: JestSuiteNode = jestSuite("SwingWindowUndecoratedAndStateTest") {

    it("undecoratedTogglesSafelyInHeadlessAndDisplayableModes") {

        runEdtAware {
            val impl = SwingWindowImpl()
            try {
                expect(impl.isUndecorated()).toBe(false)

                impl.setUndecorated(true)
                expect(impl.isUndecorated()).toBe(true)
                expect(impl.nativeWidget.getClientProperty("undecorated")).toEqual(true)

                val frame = impl.jFrame
                if (frame != null) {
                    expect(frame.isUndecorated).toBe(true)
                    frame.pack()
                    expect(frame.isDisplayable).toBe(true)

                    impl.setUndecorated(false)
                    expect(impl.isUndecorated()).toBe(false)
                    expect(frame.isUndecorated).toBe(false)

                    impl.setUndecorated(true)
                    expect(impl.isUndecorated()).toBe(true)
                    expect(frame.isUndecorated).toBe(true)
                }

                impl.setUndecorated(false)
                expect(impl.isUndecorated()).toBe(false)
                expect(impl.nativeWidget.getClientProperty("undecorated")).toEqual(false)
            } finally {
                impl.closeWindow()
            }
        }

    }


    it("setOnWindowStateChangedFiresAndDeduplicatesStateTransitions") {

        runEdtAware {
            val impl = SwingWindowImpl()
            try {
                val observed = mutableListOf<WindowState>()
                impl.setOnWindowStateChanged { observed.add(it) }

                impl.setWindowState(WindowState.MINIMIZED)
                impl.setWindowState(WindowState.MINIMIZED)
                expect(impl.getWindowState()).toEqual(WindowState.MINIMIZED)

                impl.setWindowState(WindowState.MAXIMIZED)
                expect(impl.getWindowState()).toEqual(WindowState.MAXIMIZED)

                impl.setWindowState(WindowState.NORMAL)
                expect(impl.getWindowState()).toEqual(WindowState.NORMAL)

                impl.handleHostFrameResized(
                    outerWidth = 400,
                    outerHeight = 225,
                    insetsLeft = 0,
                    insetsTop = 0,
                    insetsRight = 0,
                    insetsBottom = 0,
                    extendedState = JFrame.ICONIFIED
                )
                impl.handleHostFrameResized(
                    outerWidth = 400,
                    outerHeight = 225,
                    insetsLeft = 0,
                    insetsTop = 0,
                    insetsRight = 0,
                    insetsBottom = 0,
                    extendedState = JFrame.ICONIFIED
                )
                impl.handleHostFrameResized(
                    outerWidth = 800,
                    outerHeight = 600,
                    insetsLeft = 0,
                    insetsTop = 0,
                    insetsRight = 0,
                    insetsBottom = 0,
                    extendedState = JFrame.MAXIMIZED_BOTH
                )
                impl.handleHostFrameResized(
                    outerWidth = 640,
                    outerHeight = 360,
                    insetsLeft = 0,
                    insetsTop = 0,
                    insetsRight = 0,
                    insetsBottom = 0,
                    extendedState = JFrame.NORMAL
                )

                expect(observed).toEqual(listOf(
                        WindowState.MINIMIZED,
                        WindowState.MAXIMIZED,
                        WindowState.NORMAL,
                        WindowState.MINIMIZED,
                        WindowState.MAXIMIZED,
                        WindowState.NORMAL
                    ))
            } finally {
                impl.closeWindow()
            }
        }

    }


    it("startSystemMoveIsSafeWithoutThrowingWhenUndecoratedOrHeadless") {

        runEdtAware {
            val impl = SwingWindowImpl()
            try {
                impl.setWindowSize(Size(320, 180))
                impl.setUndecorated(true)
                impl.startSystemMove()
                expect(impl.isUndecorated()).toBe(true)
            } finally {
                impl.closeWindow()
            }
        }

    }


    it("titleCapabilitiesDisableCustomTitleBarAndComponentEmbedding") {

        runEdtAware {
            val factory = SwingNativeFactory()
            val impl = SwingWindowImpl()
            try {
                expect(impl.supportsCustomTitleBar).toBe(false)
                expect(impl.supportsEmbeddedMenuBarInTitleBar).toBe(false)

                val caps = impl.getTitleCapabilities()
                expect(factory.defaultTitleCapabilities).toEqual(caps)
                expect(caps.isSupported).toBe(true)
                expect(caps.isEmulated).toBe(false)
                expect(caps.supportsCustomTitleBar).toBe(false)
                expect(caps.supportsCustomComponents).toBe(false)
                expect(caps.supportsLeadingComponents).toBe(false)
                expect(caps.supportsCenterComponents).toBe(false)
                expect(caps.supportsTrailingComponents).toBe(false)
                expect(caps.supportsEmbeddedMenuBar).toBe(false)
                expect(caps.supportsControlsPlacement).toBe(false)
                expect(caps.supportsCustomHeight).toBe(false)
                expect(caps.canEmbedComponentsInTitleBar).toBe(false)
                expect(caps.isTitleBarRequired).toBe(true)
                expect(caps.supportsWindowIcon).toBe(true)
                expect(caps.supportsWindowTitle).toBe(true)
                expect(caps.supportsMinimizeButton).toBe(true)
                expect(caps.supportsMaximizeButton).toBe(true)
                expect(caps.supportsCloseButton).toBe(true)

                val leadingBtn = Button("Back")
                val titleBar = TitleBar().apply { addLeading(leadingBtn) }
                titleBar.setHostEmbedsComponents(true)
                expect(leadingBtn.mountedInTitleBar).toBe(true)
                impl.applyTitleBarInstructions(titleBar)
                expect(leadingBtn.mountedInTitleBar).toBe(false)
            } finally {
                impl.closeWindow()
            }
        }

    }


    it("fragmentCustomChromePreferenceKeepsNativeSwingFrameDecorations") {

        runEdtAware {
            val prevFactory = GenericUI.activeFactory
            val factory = SwingNativeFactory()
            GenericUI.initialize(factory)
            val window = Window("Swing Fragment Host", initialSize = Size(800, 450))
            val container = FragmentContainer(hostWindow = window)
            val undecoratedFragment = object : Fragment() {
                override val windowChromePreference = com.nexustools.genericui.window.WindowChromePreference.CUSTOM_OVERLAY_CHROME
            }
            try {
                container.setFragment(undecoratedFragment)
                expect(undecoratedFragment.supportsEmbeddedClientTitleBar).toBe(false)
                expect(window.isUndecorated).toBe(false)

                window.setContent(container)
                window.show(factory)

                val impl = window.ensureNativeImpl() as SwingWindowImpl
                expect(undecoratedFragment.supportsEmbeddedClientTitleBar).toBe(false)
                expect(window.isUndecorated).toBe(false)
                expect(impl.isUndecorated()).toBe(false)
                expect(impl.nativeWidget.getClientProperty("undecorated") == true).toBe(false)
                impl.jFrame?.let { frame ->
                    expect(frame.isUndecorated).toBe(false)
                }
            } finally {
                window.close()
                window.dispose()
                GenericUI.activeFactory = prevFactory
            }
        }

    }
}
