package com.nexustools.genericui.swing

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.surface.styled.StyledComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.style.css.CompiledStyleRule
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import java.awt.Cursor
import java.awt.GraphicsEnvironment
import javax.swing.SwingUtilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingCursorHideAndRestoreSuite: JestSuiteNode = jestSuite("SwingCursorHideAndRestoreTest") {

    it("cssCursorNoneClassHidesCursorAndRemovingClassRestoresDefaultCursor") {

        fun runOnEdt(block: () -> Unit) {
            if (GraphicsEnvironment.isHeadless() || SwingUtilities.isEventDispatchThread()) {
                block()
                return
            }
            var failure: Throwable? = null
            SwingUtilities.invokeAndWait {
                try {
                    block()
                } catch (t: Throwable) {
                    failure = t
                }
            }
            failure?.let { throw it }
        }

        runOnEdt {
            Application.current?.dispose()
            val prevFactory = GenericUI.activeFactory
            val factory = SwingNativeFactory()
            GenericUI.initialize(factory)

            val sheet = CssStyleSheet.parse(
                """
                .cursor-hidden {
                    cursor: none;
                }
                """.trimIndent()
            )
            val precompiled = object : PrecompiledStyleSheet {
                override val name: String = "CursorHideTest"
                override val sourcePath: String = "test/cursor.css"
                override val rawCss: String = ""
                override val compiledRules: List<CompiledStyleRule> = emptyList()
                override val styleSheet: CssStyleSheet = sheet
            }

            val target = StyledComponent()
            val root = Container().apply { addChild(target) }
            val app = object : Application(initialContent = root) {}
            try {
                app.addStyleSheet(precompiled)
                app.mainWindow.show(factory)
                app.applyActiveStyleSheetsToRootContent()
                val impl = target.ensureNativeImpl() as SwingBaseNativeImpl
                expect(impl.nativeWidget.cursor === Cursor.getDefaultCursor()).toBe(true)

                target.addClass("cursor-hidden")
                app.applyActiveStyleSheetsToRootContent()
                if (!GraphicsEnvironment.isHeadless()) {
                    expect(impl.nativeWidget.cursor.type).toEqual(Cursor.CUSTOM_CURSOR)
                    expect(impl.nativeWidget.cursor.name).toEqual("none")
                    expect(impl.nativeWidget.cursor).not.toEqual(Cursor.getDefaultCursor())
                } else {
                    expect(impl.nativeWidget.cursor).toBeNotNull()
                }

                target.removeClass("cursor-hidden")
                app.applyActiveStyleSheetsToRootContent()
                expect(impl.nativeWidget.cursor === Cursor.getDefaultCursor()).toBe(true)
            } finally {
                app.dispose()
                prevFactory?.let { GenericUI.initialize(it) }
            }
        }

    }


    it("applyComputedStyleAndComponentStyleRestoreDefaultCursorWhenCleared") {

        val impl = SwingStyledComponentImpl()

        // Directly applying ComputedStyle(cursor = CssCursor.NONE) then clearing it with ComputedStyle()
        impl.applyComputedStyle(ComputedStyle(cursor = CssCursor.NONE))
        if (!GraphicsEnvironment.isHeadless()) {
            expect(impl.nativeWidget.cursor.type).toEqual(Cursor.CUSTOM_CURSOR)
            expect(impl.nativeWidget.cursor.name).toEqual("none")
        }

        impl.applyComputedStyle(ComputedStyle())
        expect(impl.nativeWidget.cursor === Cursor.getDefaultCursor()).toBe(true)

        // Reverting via explicit CssCursor.DEFAULT
        impl.applyComputedStyle(ComputedStyle(cursor = CssCursor.NONE))
        if (!GraphicsEnvironment.isHeadless()) {
            expect(impl.nativeWidget.cursor.type).toEqual(Cursor.CUSTOM_CURSOR)
        }
        impl.applyComputedStyle(ComputedStyle(cursor = CssCursor.DEFAULT))
        expect(impl.nativeWidget.cursor === Cursor.getDefaultCursor()).toBe(true)

        // Programmatic setCustomCursorInternal is preserved across unrelated ComputedStyle updates without prior style cursor
        impl.setCustomCursorInternal(CssCursor.POINTER)
        expect(impl.nativeWidget.cursor.type).toEqual(Cursor.HAND_CURSOR)
        impl.applyComputedStyle(ComputedStyle())
        expect(impl.nativeWidget.cursor.type).toEqual(Cursor.HAND_CURSOR)

        // Clearing programmatic cursor restores default cursor
        impl.setCustomCursorInternal(null)
        expect(impl.nativeWidget.cursor === Cursor.getDefaultCursor()).toBe(true)

        // Inline ComponentStyle cursor cleared back to null restores default cursor
        impl.applyComponentStyle(ComponentStyle().apply { cursor = CssCursor.NONE })
        if (!GraphicsEnvironment.isHeadless()) {
            expect(impl.nativeWidget.cursor.type).toEqual(Cursor.CUSTOM_CURSOR)
        }
        impl.applyComponentStyle(ComponentStyle())
        expect(impl.nativeWidget.cursor === Cursor.getDefaultCursor()).toBe(true)

    }
}
