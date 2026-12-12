package com.nexustools.genericui.desktop

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.desktop.lazy.DesktopLazyViewportEngine
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val desktopLazyViewportEngineSuite: JestSuiteNode = jestSuite("DesktopLazyViewportEngineTest") {

    it("lazyViewportEngineMountsEvictsScrollsAndNotifiesRangeChanges") {
        val engine = DesktopLazyViewportEngine(
            estimatedItemExtentPx = 50f,
            overscanItems = 1,
            columns = 2
        )
        expect(engine.totalContentExtentPx).toBe(0f)
        expect(engine.computeVisibleRange()).toEqual(IntRange.EMPTY)
        expect(engine.computeScrollOffsetForIndex(0)).toBe(0f)

        val mounted = mutableListOf<Int>()
        val unmounted = mutableListOf<Int>()
        val disposedIndices = mutableListOf<Int>()
        fun makeItem(idx: Int): NativeImpl<*> = object : NativeImpl<String> {
            override val nativeWidget: String = "item-$idx"
            override val componentClassPrefix: String = "item"
            private var disposed = false
            private var className = ""
            private var visible = true
            private var enabled = true
            private var tooltip: String? = null
            override val isDisposed: Boolean get() = disposed
            override fun dispose() {
                disposed = true
                disposedIndices.add(idx)
            }
            override fun setClass(className: String) { this.className = className }
            override fun getClass(): String = className
            override fun addClass(className: String) {}
            override fun removeClass(className: String) {}
            override fun hasClass(className: String): Boolean = false
            override fun setVisible(visible: Boolean) { this.visible = visible }
            override fun isVisible(): Boolean = visible
            override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
            override fun isEnabled(): Boolean = enabled
            override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
            override fun getTooltipText(): String? = tooltip
            override fun getBounds(): Rect = Rect.ZERO
            override fun applyComputedStyle(style: ComputedStyle) {}
            override fun setOnClick(listener: (() -> Unit)?) {}
            override fun setOnDoubleClick(listener: (() -> Unit)?) {}
            override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
            override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
            override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
            override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
            override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
            override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
            override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
        }

        engine.itemCount = 40
        expect(engine.totalContentExtentPx).toBe(20 * 50f)

        engine.configureItems(
            count = 40,
            factory = { idx -> makeItem(idx) },
            onMountItem = { idx, _ -> mounted.add(idx) },
            onUnmountItem = { idx, _ -> unmounted.add(idx) }
        )
        val initialMounted = engine.mountedIndices
        expect(initialMounted.isNotEmpty()).toBe(true)
        expect(initialMounted.size < 40).toBe(true)
        expect(engine.getMountedItem(0)).toBeNotNull()

        // Scroll far down -> old items unmount + dispose, new slice mounts
        engine.updateScrollAndViewport(
            newScrollOffsetPx = 600f,
            newViewportExtentPx = 200f,
            onMountItem = { idx, _ -> mounted.add(idx) },
            onUnmountItem = { idx, _ -> unmounted.add(idx) }
        )
        expect(unmounted.isNotEmpty()).toBe(true)
        expect(disposedIndices.isNotEmpty()).toBe(true)
        expect(engine.getMountedItem(0)).toBeNull()

        // notifyRangeChanged recreates visible item inside visibleRange
        val visibleIdx = engine.visibleRange.first
        val beforeNotify = engine.getMountedItem(visibleIdx)
        engine.notifyRangeChanged(
            startIndex = visibleIdx,
            count = 1,
            onMountItem = { idx, _ -> mounted.add(idx) },
            onUnmountItem = { idx, _ -> unmounted.add(idx) }
        )
        val afterNotify = engine.getMountedItem(visibleIdx)
        expect(afterNotify).toBeNotNull()
        expect(afterNotify !== beforeNotify).toBe(true)

        // scrollToIndex brings target index into mounted window
        engine.scrollToIndex(
            index = 36,
            onMountItem = { idx, _ -> mounted.add(idx) },
            onUnmountItem = { idx, _ -> unmounted.add(idx) }
        )
        expect(36 in engine.mountedIndices).toBe(true)

        engine.unmountAll { idx, _ -> unmounted.add(idx) }
        expect(engine.mountedIndices.isEmpty()).toBe(true)
    }
}
