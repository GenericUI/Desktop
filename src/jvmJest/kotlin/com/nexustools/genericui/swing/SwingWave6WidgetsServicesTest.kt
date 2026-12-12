package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.bootstrap.BootstrapFontSize
import com.nexustools.genericui.enums.bootstrap.BootstrapOpacity
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.event.PointerDragManager
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.knode.codecs.BinaryJson
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.IllegalComponentStateException
import java.awt.event.FocusEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.swing.JPanel
import javax.swing.JScrollBar

@JestSuite
val swingWave6WidgetsServicesSuite: JestSuiteNode = jestSuite("SwingWave6WidgetsServicesTest") {

    test("SwingBaseNativeImpl context menu, wheel, global drag, font weights, bootstrap sizes, and opacity") {
        val box = SwingContainerImpl("w6-base")
        val label = SwingTextImpl("p", "w6-lbl")
        try {
            box.nativeWidget.setBounds(0, 0, 200, 120)
            var clicks = 0
            var contextCount = 0
            var wheelCount = 0
            var lastButton = -1

            box.setOnClick { clicks++ }
            box.setOnContextMenu {
                contextCount++
                lastButton = it.button
            }
            box.setOnPointerDown { lastButton = it.button }
            box.setOnPointerMove { }
            box.setOnWheel { wheelCount++ }

            expect(box.performContextMenu(12f, 18f)).toBe(true)
            expect(contextCount).toBe(1)

            // Middle & right button mapping + popup trigger on press & release
            val midPress = MouseEvent(box.nativeWidget, MouseEvent.MOUSE_PRESSED, 100L, 0, 20, 20, 1, false, MouseEvent.BUTTON2)
            val rightPress = MouseEvent(box.nativeWidget, MouseEvent.MOUSE_PRESSED, 101L, 0, 20, 20, 1, true, MouseEvent.BUTTON3)
            val rightRelease = MouseEvent(box.nativeWidget, MouseEvent.MOUSE_RELEASED, 102L, 0, 20, 20, 1, true, MouseEvent.BUTTON3)
            for (l in box.nativeWidget.mouseListeners) {
                l.mousePressed(midPress)
                expect(lastButton).toBe(1)
                l.mousePressed(rightPress)
                expect(lastButton).toBe(2)
                l.mouseReleased(rightRelease)
            }
            expect(contextCount).toBe(3)

            // Primary press + release dispatches click once, duplicate mouseClicked is ignored
            val tNow = 1000L
            val p1 = MouseEvent(box.nativeWidget, MouseEvent.MOUSE_PRESSED, tNow, 0, 30, 30, 1, false, MouseEvent.BUTTON1)
            val r1 = MouseEvent(box.nativeWidget, MouseEvent.MOUSE_RELEASED, tNow + 1, 0, 30, 30, 1, false, MouseEvent.BUTTON1)
            val c1 = MouseEvent(box.nativeWidget, MouseEvent.MOUSE_CLICKED, tNow + 2, 0, 31, 30, 1, false, MouseEvent.BUTTON1)
            for (l in box.nativeWidget.mouseListeners) {
                l.mousePressed(p1)
                l.mouseReleased(r1)
                l.mouseClicked(c1)
            }
            expect(clicks).toBe(1)

            // Global pointer drag move + up notifications via mouseDragged & mouseReleased
            val dummyComp = com.nexustools.genericui.component.layout.Container()
            var dragMoves = 0
            var dragEnded = false
            val sess = PointerDragManager.startDrag(
                target = dummyComp,
                initialEvent = PointerEvent(0f, 0f),
                onDragMove = { dragMoves++ },
                onDragEnd = { _, _ -> dragEnded = true }
            )
            val dragEv = MouseEvent(box.nativeWidget, MouseEvent.MOUSE_DRAGGED, tNow + 10, 0, 40, 40, 1, false, MouseEvent.BUTTON1)
            val relEv = MouseEvent(box.nativeWidget, MouseEvent.MOUSE_RELEASED, tNow + 11, 0, 40, 40, 1, false, MouseEvent.BUTTON1)
            for (l in box.nativeWidget.mouseMotionListeners) l.mouseDragged(dragEv)
            for (l in box.nativeWidget.mouseListeners) l.mouseReleased(relEv)
            expect(dragMoves > 0).toBe(true)
            expect(dragEnded).toBe(true)
            sess.dispose()

            // Wheel listener
            val wheelEv = MouseWheelEvent(box.nativeWidget, MouseWheelEvent.MOUSE_WHEEL, tNow + 20, 0, 10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1)
            for (l in box.nativeWidget.mouseWheelListeners) l.mouseWheelMoved(wheelEv)
            expect(wheelCount).toBe(1)

            // Typography weights, Bootstrap font sizes, opacity, overflow, gradient, custom cursor reset
            label.setText("Sample")
            for (w in listOf(
                FontWeight.LIGHTER, FontWeight.LIGHT, FontWeight.NORMAL,
                FontWeight.MEDIUM, FontWeight.SEMIBOLD, FontWeight.BOLD, FontWeight.BOLDER
            )) {
                label.applyComponentStyle(ComponentStyle().apply {
                    fontWeight = w
                    opacity = 0.75f
                    color = RgbaColor(20, 40, 60, 220)
                    backgroundColor = RgbaColor(240, 240, 245, 255)
                })
            }
            for (fs in BootstrapFontSize.entries) {
                label.applyComponentBootstrap(ComponentBootstrap().apply {
                    fontSize = fs
                    type = BootstrapType.INFO
                    overflow = OverflowBehavior.AUTO
                    opacity = BootstrapOpacity.OPACITY_75
                })
            }
            expect(label.getBootstrapOverflowInternal()).toBe(OverflowBehavior.AUTO)

            val grad = LinearGradient(90f, RgbaColor(255, 0, 0, 255), RgbaColor(0, 0, 255, 255))
            box.setAttribute("data-style-engine", "custom")
            box.setBackgroundGradientInternal(null)
            box.applyComponentStyle(ComponentStyle().apply {
                backgroundImage = CssBackgroundImage.fromGradient(grad)
            })
            expect(box.getBackgroundGradientInternal()).toBeNotNull()

            box.setCustomCursorInternal(null)
            expect(box.resolveAwtCursor(CssCursor.DEFAULT)).toBeNotNull()
        } finally {
            PointerDragManager.activeSession?.dispose()
            label.dispose()
            box.dispose()
        }
    }

    test("SwingDropdownImpl focus listeners, offscreen sprite defaults, and split action handling") {
        val dd = SwingDropdownImpl()
        try {
            dd.setLabel("Actions")
            dd.setItems(listOf("open" to "Open", "save" to "Save"))
            dd.nativeWidget.setBounds(0, 0, 120, 32)
            expect(dd.renderOffscreenButtonSprite().width).toBe(120)

            for (fl in dd.nativeWidget.focusListeners) {
                fl.focusGained(FocusEvent(dd.nativeWidget, FocusEvent.FOCUS_GAINED))
                fl.focusLost(FocusEvent(dd.nativeWidget, FocusEvent.FOCUS_LOST))
            }

            dd.setFocusable(false)
            for (fl in dd.nativeWidget.focusListeners) {
                fl.focusGained(FocusEvent(dd.nativeWidget, FocusEvent.FOCUS_GAINED))
            }
            dd.setFocusable(true)

            var primaryClicks = 0
            dd.setOnPrimaryAction { primaryClicks++ }
            // Non-caret press invokes primary action
            val bodyPress = MouseEvent(dd.nativeWidget, MouseEvent.MOUSE_PRESSED, 100L, 0, 20, 16, 1, false, MouseEvent.BUTTON1)
            for (ml in dd.nativeWidget.mouseListeners) ml.mousePressed(bodyPress)
            dd.nativeWidget.doClick()
            expect(primaryClicks).toBe(1)

            // Caret press invokes showAnchoredPopup (offscreen component throws IllegalComponentStateException on JPopupMenu.show)
            val caretPress = MouseEvent(dd.nativeWidget, MouseEvent.MOUSE_PRESSED, 101L, 0, 112, 16, 1, false, MouseEvent.BUTTON1)
            for (ml in dd.nativeWidget.mouseListeners) ml.mousePressed(caretPress)
            try {
                dd.nativeWidget.doClick()
            } catch (_: IllegalComponentStateException) {
            }
        } finally {
            dd.dispose()
        }
    }

    test("SwingOverflowScrollSupport horizontal wheel, scrollbar adjustments, ancestor forward, and clip paint") {
        val outer = SwingContainerImpl("w6-scroll-outer")
        val wrapper = JPanel()
        val inner = SwingContainerImpl("w6-scroll-inner")
        val child = SwingContainerImpl("w6-scroll-child")
        val unclippedChild = SwingContainerImpl("w6-unclipped")
        try {
            outer.nativeWidget.setBounds(0, 0, 200, 160)
            wrapper.setBounds(0, 0, 200, 160)
            inner.nativeWidget.setBounds(0, 0, 140, 100)
            child.nativeWidget.setBounds(0, 0, 320, 260)
            unclippedChild.nativeWidget.setBounds(10, 10, 40, 40)

            outer.nativeWidget.add(wrapper)
            wrapper.add(inner.nativeWidget)
            inner.addChildNative(child, -1)
            inner.addChildNative(unclippedChild, -1)

            outer.syncOverflowPolicy(OverflowBehavior.SCROLL, OverflowBehavior.SCROLL)
            outer.overflowScrollSupport.updateLayoutResult(
                hostWidth = 200,
                hostHeight = 160,
                paddingBox = Rect(0, 0, 200, 160),
                contentExtentWidth = 400,
                contentExtentHeight = 320,
                logicalBounds = mapOf(wrapper to Rect(0, 0, 400, 320))
            )

            // Horizontal-only overflow on inner
            inner.syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.HIDDEN)
            inner.overflowScrollSupport.updateLayoutResult(
                hostWidth = 140,
                hostHeight = 100,
                paddingBox = Rect(4, 4, 132, 92),
                contentExtentWidth = 360,
                contentExtentHeight = 100,
                logicalBounds = mapOf(child.nativeWidget to Rect(0, 0, 360, 100))
            )
            unclippedChild.syncOverflowPolicy(OverflowBehavior.VISIBLE, OverflowBehavior.VISIBLE)

            var scrolledTo = 0 to 0
            inner.overflowScrollSupport.setOnScrollListener { sx, sy -> scrolledTo = sx to sy }
            val hWheel = MouseWheelEvent(
                inner.nativeWidget,
                MouseWheelEvent.MOUSE_WHEEL,
                100L,
                0,
                20,
                20,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                2,
                1
            )
            for (wl in inner.nativeWidget.mouseWheelListeners) wl.mouseWheelMoved(hWheel)
            expect(scrolledTo.first > 0).toBe(true)

            // Default smooth parameter
            outer.overflowScrollSupport.setScrollPosition(12, 24)
            expect(outer.overflowScrollSupport.scrollX).toBe(12)
            expect(outer.overflowScrollSupport.scrollY).toBe(24)

            // Programmatic adjustment on JScrollBar chrome triggers AdjustmentListener
            for (c in outer.nativeWidget.components) {
                if (c is JScrollBar) {
                    c.value = 35
                }
            }

            // Unconsumed wheel on inner forwards through wrapper JPanel up to outer
            inner.syncOverflowPolicy(OverflowBehavior.HIDDEN, OverflowBehavior.HIDDEN)
            val fwdWheel = MouseWheelEvent(
                inner.nativeWidget,
                MouseWheelEvent.MOUSE_WHEEL,
                105L,
                0,
                20,
                20,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                1,
                1
            )
            for (wl in inner.nativeWidget.mouseWheelListeners) wl.mouseWheelMoved(fwdWheel)

            // Paint children with rounded border radius clip & unclipped child branch
            inner.applyComponentStyle(ComponentStyle().apply {
                borderRadius = CssCornerRadii.px(12)
            })
            val img = BufferedImage(140, 100, BufferedImage.TYPE_INT_ARGB)
            val g2 = img.createGraphics()
            try {
                inner.overflowScrollSupport.paintChildrenWithOverflow(g2, 1f) { cg, comp ->
                    comp.paint(cg)
                }
            } finally {
                g2.dispose()
                img.flush()
            }
        } finally {
            unclippedChild.dispose()
            child.dispose()
            inner.dispose()
            outer.dispose()
        }
    }

    test("SwingPermissionManagerImpl early return on GRANTED, SwingPreferenceStoreImpl storage description & external watcher, and SwingFlexLayoutManager") {
        val perms = SwingPermissionManagerImpl()
        try {
            var readRes: PermissionStatus? = null
            perms.requestPermission(PermissionId.STORAGE_READ) { readRes = it }
            expect(readRes).toBe(PermissionStatus.GRANTED)
        } finally {
            perms.dispose()
        }

        val prefDir = Files.createTempDirectory("w6_pref_watch").toFile()
        val store = SwingPreferenceStoreImpl(appName = "W6Watch", customDirectory = prefDir, osNameOverride = "Linux")
        try {
            expect(store.storageLocationDescription.contains(".bson")).toBe(true)
            store.writeValue("k1", BinaryValue.ofString("v1"))
            expect(store.contains("k1")).toBe(true)
            // Null value removes key
            store.writeValue("k1", BinaryValue.Null)
            expect(store.contains("k1")).toBe(false)

            // External .bson and .plist files trigger WatchService paths
            File(prefDir, "ext_key.bson").writeBytes(BinaryJson.encodeValue(BinaryValue.ofInt(7)))
            File(prefDir, "ignored.txt").writeText("skip")
            store.pollWatchServiceEvents()
        } finally {
            store.dispose()
            prefDir.deleteRecursively()
        }

        val layoutHost = SwingContainerImpl("w6-flex-host")
        val relChild = SwingContainerImpl("w6-rel")
        val absChild = SwingContainerImpl("w6-abs")
        val fixedChild = SwingContainerImpl("w6-fixed")
        val stickyChild = SwingContainerImpl("w6-sticky")
        val hiddenChild = SwingContainerImpl("w6-hidden")
        try {
            relChild.applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.RELATIVE
                display = DisplayMode.INLINE
            })
            absChild.applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.ABSOLUTE
            })
            fixedChild.applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.FIXED
            })
            stickyChild.applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.STICKY
            })
            hiddenChild.applyComponentBootstrap(ComponentBootstrap().apply {
                display = DisplayMode.NONE
            })
            relChild.setClass("w-100 h-50")
            absChild.setAttribute("layerSizingMode", "FILL")
            absChild.applyComponentStyle(ComponentStyle().apply {
                position = CssPosition.ABSOLUTE
                borderWidth = CssEdgeLengths.px(2)
            })

            layoutHost.addChildNative(relChild, -1)
            layoutHost.addChildNative(absChild, -1)
            layoutHost.addChildNative(fixedChild, -1)
            layoutHost.addChildNative(stickyChild, -1)
            layoutHost.addChildNative(hiddenChild, -1)

            val lm = layoutHost.nativeWidget.layout as SwingFlexLayoutManager
            lm.addLayoutComponent("alias", relChild.nativeWidget)
            layoutHost.nativeWidget.setBounds(0, 0, 400, 300)
            SwingFlexLayoutManager.layoutTreeNow(layoutHost.nativeWidget)
            expect(hiddenChild.nativeWidget.isVisible).toBe(false)
        } finally {
            hiddenChild.dispose()
            stickyChild.dispose()
            fixedChild.dispose()
            absChild.dispose()
            relChild.dispose()
            layoutHost.dispose()
        }
    }
}
