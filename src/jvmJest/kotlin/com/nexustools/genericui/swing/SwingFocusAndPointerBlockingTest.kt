package com.nexustools.genericui.swing

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BootstrapPointerEvents
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingFocusAndPointerBlockingSuite: JestSuiteNode = jestSuite("SwingFocusAndPointerBlockingTest") {

    it("containerDisableChildSelfDisableAndContainerReenablePreservesChildFocusability") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        try {
            val container = VStack()
            val btnEnabled = Button("Enabled")
            val btnSelfDisabled = Button("SelfDisabled")
            val nestedHStack = HStack()
            val nestedBtn = Button("Nested")

            nestedHStack.addChild(nestedBtn)
            container.addChild(btnEnabled)
            container.addChild(btnSelfDisabled)
            container.addChild(nestedHStack)

            Window().apply { setContent(container) }.show(factory)

            val containerImpl = container.nativeImpl as SwingBaseNativeImpl
            val btnEnabledImpl = btnEnabled.nativeImpl as SwingBaseNativeImpl
            val btnSelfDisabledImpl = btnSelfDisabled.nativeImpl as SwingBaseNativeImpl
            val nestedHStackImpl = nestedHStack.nativeImpl as SwingBaseNativeImpl
            val nestedBtnImpl = nestedBtn.nativeImpl as SwingBaseNativeImpl

            expect(containerImpl.nativeWidget.isFocusable).toBe(true)
            expect(btnEnabledImpl.nativeWidget.isFocusable).toBe(true)
            expect(btnSelfDisabledImpl.nativeWidget.isFocusable).toBe(true)
            expect(nestedHStackImpl.nativeWidget.isFocusable).toBe(true)
            expect(nestedBtnImpl.nativeWidget.isFocusable).toBe(true)

            container.setFocusable(false)
            expect(containerImpl.nativeWidget.isFocusable).toBe(false)
            expect(nestedHStackImpl.nativeWidget.isFocusable).toBe(false)
            expect(btnEnabledImpl.nativeWidget.isFocusable).toBe(false)
            expect(nestedBtnImpl.nativeWidget.isFocusable).toBe(false)
            expect(btnSelfDisabledImpl.nativeWidget.isFocusable).toBe(false)

            // Disabling btnSelfDisabled while container is already non-focusable must not overwrite saved state
            btnSelfDisabled.setFocusable(false)
            expect(btnSelfDisabledImpl.nativeWidget.isFocusable).toBe(false)

            // Dynamically adding a child while container is non-focusable inherits non-focusability
            val dynamicBtn = Button("Dynamic")
            container.addChild(dynamicBtn)
            val dynamicBtnImpl = dynamicBtn.nativeImpl as SwingBaseNativeImpl
            expect(dynamicBtnImpl.nativeWidget.isFocusable).toBe(false)

            // Re-enabling a child while ancestor container is still non-focusable keeps it non-focusable in AWT
            dynamicBtn.setFocusable(false)
            dynamicBtn.setFocusable(true)
            expect(dynamicBtnImpl.nativeWidget.isFocusable).toBe(false)

            container.setFocusable(true)
            expect(containerImpl.nativeWidget.isFocusable).toBe(true)
            expect(nestedHStackImpl.nativeWidget.isFocusable).toBe(true)
            expect(btnEnabledImpl.nativeWidget.isFocusable).toBe(true)
            expect(nestedBtnImpl.nativeWidget.isFocusable).toBe(true)
            expect(dynamicBtnImpl.nativeWidget.isFocusable).toBe(true)
            expect(btnSelfDisabledImpl.nativeWidget.isFocusable).toBe(false)
        } finally {
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("styledContainerPointerEventsAutoAttachesListenersAndNoneRemovesThemAndDisablesHitTest") {
        val prevFactory = GenericUI.activeFactory
        val factory = SwingNativeFactory()
        GenericUI.initialize(factory)
        try {
            val plainContainer = VStack().apply {
                style.width = CssLength.px(200)
                style.height = CssLength.px(120)
            }
            val overlay = StyledContainer().apply {
                style.width = CssLength.px(200)
                style.height = CssLength.px(120)
            }
            val root = VStack().apply {
                addChild(plainContainer)
                addChild(overlay)
            }
            Window().apply { setContent(root) }.show(factory)

            val plainImpl = plainContainer.nativeImpl as SwingBaseNativeImpl
            plainImpl.nativeWidget.setBounds(0, 0, 200, 120)
            val plainBaselineWheel = plainImpl.nativeWidget.mouseWheelListeners.size

            plainContainer.style.pointerEvents = CssPointerEvents.NONE
            val plainDisabledMouse = plainImpl.nativeWidget.mouseListeners.size
            expect(plainImpl.isExplicitPointerEventsAuto()).toBe(false)
            expect(plainImpl.isPointerEventsDisabledForHitTest()).toBe(true)
            expect(plainImpl.nativeWidget.mouseWheelListeners.size).toEqual(plainBaselineWheel)
            expect(plainImpl.hitTestContains(plainImpl.nativeWidget, 50, 50, true)).toBe(false)
            expect(plainImpl.nativeWidget.contains(50, 50)).toBe(false)

            plainContainer.style.pointerEvents = CssPointerEvents.AUTO
            expect(plainImpl.isExplicitPointerEventsAuto()).toBe(true)
            expect(plainImpl.isPointerEventsDisabledForHitTest()).toBe(false)
            expect(plainImpl.nativeWidget.mouseListeners.size).toEqual(plainDisabledMouse + 1)
            expect(plainImpl.nativeWidget.mouseWheelListeners.size).toEqual(plainBaselineWheel + 1)
            expect(plainImpl.hitTestContains(plainImpl.nativeWidget, 50, 50, true)).toBe(true)
            expect(plainImpl.nativeWidget.contains(50, 50)).toBe(true)

            plainContainer.style.pointerEvents = CssPointerEvents.NONE
            expect(plainImpl.nativeWidget.mouseListeners.size).toEqual(plainDisabledMouse)
            expect(plainImpl.nativeWidget.mouseWheelListeners.size).toEqual(plainBaselineWheel)

            val impl = overlay.nativeImpl as SwingStyledContainerImpl
            impl.nativeWidget.setBounds(0, 0, 200, 120)
            val baselineWheelListeners = impl.nativeWidget.mouseWheelListeners.size

            overlay.style.pointerEvents = CssPointerEvents.AUTO
            expect(impl.isExplicitPointerEventsAuto()).toBe(true)
            expect(impl.isPointerEventsDisabledForHitTest()).toBe(false)
            expect(impl.nativeWidget.mouseWheelListeners.size).toEqual(baselineWheelListeners + 1)
            expect(impl.hitTestContains(impl.nativeWidget, 50, 50, true)).toBe(true)
            expect(impl.nativeWidget.contains(50, 50)).toBe(true)

            overlay.style.pointerEvents = CssPointerEvents.NONE
            expect(impl.isExplicitPointerEventsAuto()).toBe(false)
            expect(impl.isPointerEventsDisabledForHitTest()).toBe(true)
            expect(impl.nativeWidget.mouseWheelListeners.size).toEqual(baselineWheelListeners)
            expect(impl.hitTestContains(impl.nativeWidget, 50, 50, true)).toBe(false)
            expect(impl.nativeWidget.contains(50, 50)).toBe(false)
        } finally {
            GenericUI.resetForTests()
            GenericUI.activeFactory = prevFactory
        }
    }

    it("swingPointerEventsFollowsFullW3CCascadeOrder") {
        val impl = SwingStyledContainerImpl()
        val baselineMouseListeners = impl.nativeWidget.mouseListeners.size
        val baselineWheelListeners = impl.nativeWidget.mouseWheelListeners.size

        // Attribute layer
        impl.setAttribute("pointer-events", "none")
        expect(impl.resolveEffectivePointerEvents()).toEqual("none")
        expect(impl.isPointerEventsDisabledForHitTest()).toBe(true)

        // Bootstrap overrides attribute
        impl.applyComponentBootstrap(ComponentBootstrap().apply { pointerEvents = BootstrapPointerEvents.AUTO })
        expect(impl.resolveEffectivePointerEvents()).toEqual("auto")
        expect(impl.isExplicitPointerEventsAuto()).toBe(true)
        expect(impl.nativeWidget.mouseListeners.size).toEqual(baselineMouseListeners + 1)
        expect(impl.nativeWidget.mouseWheelListeners.size).toEqual(baselineWheelListeners + 1)

        // ComputedStyle overrides bootstrap
        impl.applyComputedStyle(ComputedStyle(pointerEvents = CssPointerEvents.NONE))
        expect(impl.resolveEffectivePointerEvents()).toEqual("none")
        expect(impl.isPointerEventsDisabledForHitTest()).toBe(true)
        expect(impl.nativeWidget.mouseListeners.size).toEqual(baselineMouseListeners)
        expect(impl.nativeWidget.mouseWheelListeners.size).toEqual(baselineWheelListeners)

        // ComponentStyle overrides non-important ComputedStyle
        impl.applyComponentStyle(ComponentStyle().apply { pointerEvents = CssPointerEvents.AUTO })
        expect(impl.resolveEffectivePointerEvents()).toEqual("auto")
        expect(impl.isExplicitPointerEventsAuto()).toBe(true)

        // Sheet !important overrides non-important ComponentStyle
        val sheetImportantNone = ComponentStyle().apply {
            important { pointerEvents = CssPointerEvents.NONE }
        }.toComputedStyle()
        impl.applyComputedStyle(sheetImportantNone)
        expect(impl.resolveEffectivePointerEvents()).toEqual("none")
        expect(impl.isPointerEventsDisabledForHitTest()).toBe(true)

        // Inline !important ComponentStyle overrides sheet !important
        impl.applyComponentStyle(ComponentStyle().apply {
            important { pointerEvents = CssPointerEvents.AUTO }
        })
        expect(impl.resolveEffectivePointerEvents()).toEqual("auto")
        expect(impl.isExplicitPointerEventsAuto()).toBe(true)
    }
}
