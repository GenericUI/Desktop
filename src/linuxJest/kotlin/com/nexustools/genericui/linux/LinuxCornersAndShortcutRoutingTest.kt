@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.event.KeyShortcutBinding
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.gtk.Gtk4DynamicBindings
import com.nexustools.genericui.gtk.GtkApplicationNativeImpl
import com.nexustools.genericui.gtk.GtkKeyTranslator
import com.nexustools.genericui.gtk.GtkNativeFactory
import com.nexustools.genericui.gtk.GtkNativeWindowHost
import com.nexustools.genericui.gtk.GtkWindowNativeImpl
import com.nexustools.genericui.gtk.impl.GtkStyledTextInputNativeImpl
import com.nexustools.genericui.gtk.impl.GtkTextInputNativeImpl
import com.nexustools.genericui.kde.KdeDynamicBindings
import com.nexustools.genericui.kde.KdeNativeFactory
import com.nexustools.genericui.kde.KdePainterSupport
import com.nexustools.genericui.kde.KdeStyledTextInputNativeImpl
import com.nexustools.genericui.kde.KdeTextInputNativeImpl
import com.nexustools.genericui.kde.KdeVTableBridge
import com.nexustools.genericui.kde.KdeWindowNativeImpl
import com.nexustools.genericui.linux.titlebar.LinuxThemePaletteCatalog
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfileManager
import com.nexustools.genericui.linux.titlebar.LinuxTitleButtonKind
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun replicableBreezeProfile() = LinuxThemePaletteCatalog.resolveBreezeProfile(
    themeName = "BreezeDark",
    leftButtons = listOf(LinuxTitleButtonKind.MENU),
    rightButtons = listOf(
        LinuxTitleButtonKind.MINIMIZE,
        LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE,
        LinuxTitleButtonKind.CLOSE
    ),
    kdeGlobalsSections = emptyMap(),
    breezeRcSections = emptyMap(),
    portalColorScheme = 1,
    portalAccent = null,
    isDarkHint = true
)

@JestSuite
val linuxCornersAndShortcutRoutingSuite: JestSuiteNode = jestSuite("LinuxCornersAndShortcutRoutingTest") {

    afterEach {
        InputFocusManager.reset()
        LinuxTitleBarProfileManager.setTestProfileOverride(null)
    }

    it("gtkUndecoratedRectCssCoversBackgroundAndDecorationAndRestoresAcrossFullscreen") {
        expect(Gtk4DynamicBindings.UNDECORATED_RECT_CSS.contains("window.genericui-undecorated-rect")).toBe(true)
        expect(Gtk4DynamicBindings.UNDECORATED_RECT_CSS.contains("window.genericui-undecorated-rect.background")).toBe(true)
        expect(Gtk4DynamicBindings.UNDECORATED_RECT_CSS.contains("window.genericui-undecorated-rect decoration")).toBe(true)
        expect(Gtk4DynamicBindings.UNDECORATED_RECT_CSS.contains("border-radius: 0px")).toBe(true)

        if (Gtk4DynamicBindings.ensureGtkInitialized()) {
            val prevInteractive = GtkApplicationNativeImpl.interactiveGtkGuiEnabled
            val prevVisualTest = GtkNativeWindowHost.visualTestMode
            val prevFactory = GenericUI.activeFactory
            GtkApplicationNativeImpl.interactiveGtkGuiEnabled = true
            GtkNativeWindowHost.visualTestMode = true
            val gtkFactory = GtkNativeFactory()
            try {
                GenericUI.initialize(gtkFactory)
                val win = Window(title = "GTK Square Fullscreen", initialSize = Size(480, 320)).apply {
                    setUndecorated(true)
                    setContent(Container("div"))
                }
                win.show(gtkFactory)
                val winImpl = win.nativeImpl as GtkWindowNativeImpl
                expect(winImpl.isUndecorated()).toBe(true)
                win.setFullscreen(true)
                expect(winImpl.isFullscreen()).toBe(true)
                win.setFullscreen(false)
                expect(winImpl.isFullscreen()).toBe(false)
                expect(winImpl.isUndecorated()).toBe(true)
                win.close()
            } finally {
                GtkNativeWindowHost.visualTestMode = prevVisualTest
                GtkApplicationNativeImpl.interactiveGtkGuiEnabled = prevInteractive
                GenericUI.activeFactory = prevFactory
            }
        }
    }

    it("kdeReEnforcesFramelessHintAndOpaqueBackingAfterExitingFullscreenWhenReplicable") {
        LinuxTitleBarProfileManager.setTestProfileOverride(replicableBreezeProfile())
        val prevFactory = GenericUI.activeFactory
        val kdeFactory = KdeNativeFactory()
        GenericUI.initialize(kdeFactory)
        val win = Window(title = "KDE Square PiP", initialSize = Size(480, 320)).apply {
            setUndecorated(true)
            setContent(Container("div"))
        }
        try {
            win.show(kdeFactory)
            val winImpl = win.nativeImpl as KdeWindowNativeImpl
            expect(winImpl.getTitleCapabilities().supportsCustomTitleBar).toBe(true)
            expect((winImpl.nativeWidget.kdeWindowFlags and KdeDynamicBindings.WINDOW_FRAMELESS_HINT) != 0).toBe(true)
            expect(winImpl.nativeWidget.attributes["windowTranslucent"]).toBeNull()

            winImpl.setFullscreen(true)
            expect(winImpl.isFullscreen()).toBe(true)
            expect((winImpl.nativeWidget.kdeWindowFlags and KdeDynamicBindings.WINDOW_FRAMELESS_HINT) == 0).toBe(true)

            winImpl.setFullscreen(false)
            expect(winImpl.isFullscreen()).toBe(false)
            expect((winImpl.nativeWidget.kdeWindowFlags and KdeDynamicBindings.WINDOW_FRAMELESS_HINT) != 0).toBe(true)
        } finally {
            win.close()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("gtkKeyTranslatorMapsFunctionNavigationAndModifiersCleanly") {
        expect(GtkKeyTranslator.keyvalToName(0xFFBEu, rawNameOverride = "F1")).toEqual("F1")
        expect(GtkKeyTranslator.keyvalToName(0xFFC8u, rawNameOverride = "F11")).toEqual("F11")
        expect(GtkKeyTranslator.keyvalToName(0xFFC9u, rawNameOverride = "F12")).toEqual("F12")
        expect(GtkKeyTranslator.keyvalToName(0xFF51u, rawNameOverride = "Left")).toEqual("ArrowLeft")
        expect(GtkKeyTranslator.keyvalToName(0xFF53u, rawNameOverride = "Right")).toEqual("ArrowRight")
        expect(GtkKeyTranslator.keyvalToName(0xFF52u, rawNameOverride = "Up")).toEqual("ArrowUp")
        expect(GtkKeyTranslator.keyvalToName(0xFF54u, rawNameOverride = "Down")).toEqual("ArrowDown")
        expect(GtkKeyTranslator.keyvalToName(0xFF0Du, rawNameOverride = "Return")).toEqual("Enter")
        expect(GtkKeyTranslator.keyvalToName(0xFF1Bu, rawNameOverride = "Escape")).toEqual("Escape")
        expect(GtkKeyTranslator.keyvalToName(0xFF08u, rawNameOverride = "BackSpace")).toEqual("Backspace")
        expect(GtkKeyTranslator.keyvalToName(0xFFFFu, rawNameOverride = "Delete")).toEqual("Delete")
        expect(GtkKeyTranslator.keyvalToName(0xFF50u, rawNameOverride = "Home")).toEqual("Home")
        expect(GtkKeyTranslator.keyvalToName(0xFF57u, rawNameOverride = "End")).toEqual("End")
        expect(GtkKeyTranslator.keyvalToName(0xFF55u, rawNameOverride = "Page_Up")).toEqual("PageUp")
        expect(GtkKeyTranslator.keyvalToName(0xFF56u, rawNameOverride = "Page_Down")).toEqual("PageDown")
        expect(GtkKeyTranslator.keyvalToName(0xFF09u, rawNameOverride = "Tab")).toEqual("Tab")
        expect(GtkKeyTranslator.keyvalToName(0x0020u, rawNameOverride = "space")).toEqual(" ")

        // Numeric fallback when GDK display is unavailable
        expect(GtkKeyTranslator.keyvalToName(0xFFC8u, rawNameOverride = "", unicodeOverride = 0u)).toEqual("F11")

        val altEnter = GtkKeyTranslator.translate(
            keyval = 0xFF0Du,
            keycode = 36u,
            state = Gtk4DynamicBindings.GDK_ALT_MASK,
            isTargetTextInput = false,
            rawNameOverride = "Return"
        )
        expect(altEnter.key).toEqual("Enter")
        expect(altEnter.altKey).toBe(true)
        expect(altEnter.ctrlKey).toBe(false)
        expect(altEnter.isTargetTextInput).toBe(false)
    }

    it("kdeKeyMappingSupportsF1ThroughF12AndIgnoresControlCharsWhenModifiersActive") {
        expect(KdePainterSupport.mapQtKeyToName(0x01000030, "")).toEqual("F1")
        expect(KdePainterSupport.mapQtKeyToName(0x0100003A, "")).toEqual("F11")
        expect(KdePainterSupport.mapQtKeyToName(0x0100003B, "")).toEqual("F12")
        expect(KdePainterSupport.mapQtKeyToName(0x01000012, "")).toEqual("ArrowLeft")
        expect(KdePainterSupport.mapQtKeyToName(0x01000014, "")).toEqual("ArrowRight")
        expect(KdePainterSupport.mapQtKeyToName(0x01000013, "")).toEqual("ArrowUp")
        expect(KdePainterSupport.mapQtKeyToName(0x01000015, "")).toEqual("ArrowDown")
        expect(KdePainterSupport.mapQtKeyToName(0x20, " ")).toEqual(" ")

        // Ctrl+F arrives from Qt with text="\u0006" (ACK) and qtKey='F' (0x46)
        val ctrlF = KdePainterSupport.toKeyEvent(
            KdeVTableBridge.KeyEventInfo(
                qtKey = 0x46,
                text = "\u0006",
                modifiers = 0x04000000 // Qt::ControlModifier
            ),
            impl = null
        )
        expect(ctrlF.key).toEqual("f")
        expect(ctrlF.ctrlKey).toBe(true)

        // Alt+Enter arrives with text="\r" and qtKey=Qt::Key_Return (0x01000004)
        val altEnter = KdePainterSupport.toKeyEvent(
            KdeVTableBridge.KeyEventInfo(
                qtKey = 0x01000004,
                text = "\r",
                modifiers = 0x08000000 // Qt::AltModifier
            ),
            impl = null
        )
        expect(altEnter.key).toEqual("Enter")
        expect(altEnter.altKey).toBe(true)
    }

    it("dispatchesGtkAndKdeShortcutsAndSuppressesWhenTextInputFocused") {
        val prevFactory = GenericUI.activeFactory
        val gtkFactory = GtkNativeFactory()
        val kdeFactory = KdeNativeFactory()

        // 1. GTK window shortcut + text input suppression
        GenericUI.initialize(gtkFactory)
        val gtkWin = Window(title = "GTK Shortcuts", initialSize = Size(640, 400)).apply {
            setContent(Container("div"))
        }
        var gtkPlayCount = 0
        gtkWin.shortcuts.register(
            KeyShortcutBinding(id = "play", shortcut = KeyShortcut.bare(" "), allowInTextInput = false) {
                gtkPlayCount++
                true
            }
        )
        gtkWin.show(gtkFactory)
        val gtkWinImpl = gtkWin.nativeImpl as GtkWindowNativeImpl
        try {
            expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = "F11"))).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(gtkWin.isFullscreen()).toBe(true)

            expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = "Escape"))).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(gtkWin.isFullscreen()).toBe(false)

            expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = "Enter", altKey = true))).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(gtkWin.isFullscreen()).toBe(true)

            expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = "Enter", altKey = true))).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(gtkWin.isFullscreen()).toBe(false)

            expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = " "))).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(gtkPlayCount).toEqual(1)

            val gtkInput = GtkTextInputNativeImpl()
            val gtkStyledInput = GtkStyledTextInputNativeImpl()
            try {
                gtkInput.setFocusedState(true)
                expect(InputFocusManager.isTypingInTextInput).toBe(true)
                expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = " "))).toBe(false)
                expect(gtkPlayCount).toEqual(1)
                expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = "F11"))).toBe(true)
                GenericUiThreading.flushAllQueues()
                expect(gtkWin.isFullscreen()).toBe(true)

                // Token isolation: focus styled input, blur plain input -> typing lock remains
                gtkStyledInput.setFocusedState(true)
                gtkInput.setFocusedState(false)
                expect(InputFocusManager.isTypingInTextInput).toBe(true)
                expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = " "))).toBe(false)

                gtkStyledInput.setFocusedState(false)
                expect(InputFocusManager.isTypingInTextInput).toBe(false)
                expect(gtkWinImpl.dispatchWindowKeyDown(KeyEvent(key = "Escape"))).toBe(true)
                GenericUiThreading.flushAllQueues()
                expect(gtkWin.isFullscreen()).toBe(false)
            } finally {
                gtkInput.dispose()
                gtkStyledInput.dispose()
            }
        } finally {
            gtkWin.close()
        }

        // 2. KDE window shortcut + text input suppression
        GenericUI.initialize(kdeFactory)
        val kdeWin = Window(title = "KDE Shortcuts", initialSize = Size(640, 400)).apply {
            setContent(Container("div"))
        }
        var kdePlayCount = 0
        kdeWin.shortcuts.register(
            KeyShortcutBinding(id = "play", shortcut = KeyShortcut.bare(" "), allowInTextInput = false) {
                kdePlayCount++
                true
            }
        )
        kdeWin.show(kdeFactory)
        val kdeWinImpl = kdeWin.nativeImpl as KdeWindowNativeImpl
        try {
            expect(kdeWinImpl.dispatchWindowKeyDown(KeyEvent(key = "F11"))).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(kdeWin.isFullscreen()).toBe(true)

            expect(kdeWinImpl.dispatchWindowKeyDown(KeyEvent(key = "Enter", altKey = true))).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(kdeWin.isFullscreen()).toBe(false)

            expect(kdeWinImpl.dispatchWindowKeyDown(KeyEvent(key = " "))).toBe(true)
            GenericUiThreading.flushAllQueues()
            expect(kdePlayCount).toEqual(1)

            val kdeInput = KdeTextInputNativeImpl()
            val kdeStyledInput = KdeStyledTextInputNativeImpl()
            try {
                kdeInput.setFocusedState(true)
                expect(InputFocusManager.isTypingInTextInput).toBe(true)
                expect(kdeWinImpl.dispatchWindowKeyDown(KeyEvent(key = " "))).toBe(false)
                expect(kdePlayCount).toEqual(1)

                kdeStyledInput.setFocusedState(true)
                kdeInput.setFocusedState(false)
                expect(InputFocusManager.isTypingInTextInput).toBe(true)

                kdeStyledInput.setFocusedState(false)
                expect(InputFocusManager.isTypingInTextInput).toBe(false)
                expect(kdeWinImpl.dispatchWindowKeyDown(KeyEvent(key = " "))).toBe(true)
                GenericUiThreading.flushAllQueues()
                expect(kdePlayCount).toEqual(2)
            } finally {
                kdeInput.dispose()
                kdeStyledInput.dispose()
            }
        } finally {
            kdeWin.close()
            GenericUI.activeFactory = prevFactory
        }
    }
}
