package com.nexustools.genericui.macos

import com.nexustools.genericui.component.feedback.ProgressBar
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.lazy.LazyList
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.lazy.DesktopLazyListNativeImpl
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CardRefs(
    val card: Container,
    val title: Text,
    val progress: ProgressBar,
    val badge: Badge
)

@JestSuite
val macosLazyListSetItemsReconciliationSuite: JestSuiteNode = jestSuite("MacosLazyListSetItemsReconciliationTest") {

    it("lazyListSetItemsReconcilesAcrossEmptyCardsUpdatesShrinkAndGrow") {

        val prevFactory = GenericUI.activeFactory
        val factory = MacosNativeFactory()
        val window = Window(title = "LazyList Reconciliation", initialSize = Size(1280, 720))
        try {
            val rootContainer = Container()
            val lazyList = LazyList(estimatedItemExtentPx = 120f, overscanItems = 2)
            rootContainer.addChild(lazyList)

            val fragment = Fragment().apply { addChild(rootContainer) }
            window.setFragment(fragment)
            window.show(factory)

            val lazyImpl = lazyList.ensureNativeImpl() as? DesktopLazyListNativeImpl<*>
            expect(lazyImpl).toBeNotNull(); if (lazyImpl == null) throw AssertionError("Expected lazyImpl to be non-null")
            val lazyWidget = lazyImpl.nativeWidget
            val rootWidget = rootContainer.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget

            fun assertReconciledWindow(expectedCount: Int, forbiddenWidgets: Set<DesktopNativeWidget> = emptySet()) {
                val childImpls = lazyImpl.attachedChildImplsSnapshot()
                val childWidgets = lazyWidget.children
                val firstIdx = lazyImpl.firstActiveIndex
                val lastIdx = lazyImpl.lastActiveIndex
                val expectedIndices = if (expectedCount > 0 && lastIdx >= firstIdx) {
                    (firstIdx..lastIdx).toList()
                } else {
                    emptyList()
                }
                expect(childImpls.size).toEqual(expectedIndices.size)
                expect(childWidgets.size).toEqual(expectedIndices.size)

                // Zero duplicates (identity-based) and zero disposed/stale items
                val seenImpls = mutableListOf<Any>()
                val seenWidgets = mutableListOf<DesktopNativeWidget>()
                for (i in childImpls.indices) {
                    val cImpl = childImpls[i]
                    val cWidget = childWidgets[i]
                    expect(cImpl.isDisposed).toBe(false)
                    expect(cWidget.disposed).toBe(false)
                    expect(cImpl.nativeWidget === cWidget).toBe(true)
                    expect(seenImpls.any { it === cImpl }).toBe(false)
                    expect(seenWidgets.any { it === cWidget }).toBe(false)
                    expect(forbiddenWidgets.any { it === cWidget }).toBe(false)
                    expect(cWidget.attributes["data-lazy-index"]).toEqual(expectedIndices[i].toString())
                    seenImpls.add(cImpl)
                    seenWidgets.add(cWidget)
                }

                val mat = lazyImpl.materializedItemsSnapshot()
                expect(mat.keys).toEqual(expectedIndices.toSet())
                for (idx in expectedIndices) {
                    val mImpl = mat[idx]
                    expect(mImpl).toBeNotNull(); if (mImpl == null) throw AssertionError("Expected mImpl to be non-null")
                    expect(mImpl.isDisposed).toBe(false)
                }
            }

            // 1. 4 empty-state items
            val emptyContainers = mutableListOf<Container>()
            lazyList.setItems(4, onLoadItem = { idx ->
                Container().apply {
                    addChild(Text("Empty row $idx"))
                    emptyContainers.add(this)
                }
            })
            assertReconciledWindow(4)
            val emptyWidgets = emptyContainers.mapNotNull { it.nativeImpl?.nativeWidget as? DesktopNativeWidget }.toSet()
            expect(emptyWidgets.size).toEqual(4)

            // 2. Transition to 35 card items; verify none of the 4 empty-state widgets remain
            val activeCards = LinkedHashMap<Int, CardRefs>()
            val cardContainers35 = mutableListOf<Container>()
            lazyList.setItems(35, onLoadItem = { idx ->
                val title = Text("Episode $idx")
                val progress = ProgressBar(progress = 0.1f).apply { bootstrap.type = BootstrapType.PRIMARY }
                val badge = Badge("Queued", type = BootstrapType.SECONDARY)
                val card = Container().apply {
                    addChild(title)
                    addChild(progress)
                    addChild(badge)
                }
                activeCards[idx] = CardRefs(card, title, progress, badge)
                cardContainers35.add(card)
                card
            })
            val cardWidgets35 = cardContainers35.mapNotNull { it.nativeImpl?.nativeWidget as? DesktopNativeWidget }.toSet()
            assertReconciledWindow(35, forbiddenWidgets = emptyWidgets)

            // 3. Live leaf & style updates on a visible card propagate subtreeMutationVersion up ancestors
            val targetIdx = lazyImpl.firstActiveIndex
            val targetRefs = activeCards[targetIdx]!!
            val cardWidget = targetRefs.card.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget
            val titleWidget = targetRefs.title.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget
            val progressWidget = targetRefs.progress.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget
            val badgeWidget = targetRefs.badge.ensureNativeImpl()?.nativeWidget as DesktopNativeWidget

            fun assertBumpsAncestors(actionName: String, block: () -> Unit) {
                val prevCard = cardWidget.subtreeMutationVersion
                val prevLazy = lazyWidget.subtreeMutationVersion
                val prevRoot = rootWidget.subtreeMutationVersion
                block()
                expect(cardWidget.subtreeMutationVersion > prevCard).toBe(true)
                expect(lazyWidget.subtreeMutationVersion > prevLazy).toBe(true)
                expect(rootWidget.subtreeMutationVersion > prevRoot).toBe(true)
            }

            fun assertBumpsVisualState(actionName: String, targetWidget: DesktopNativeWidget, block: () -> Unit) {
                val prevVisual = targetWidget.selfVisualAttrVersion
                val prevListener = DesktopNativeWidget.onNativeTreeInvalidatedWidget
                var invalidatedWidget: DesktopNativeWidget? = null
                DesktopNativeWidget.onNativeTreeInvalidatedWidget = { w ->
                    invalidatedWidget = w
                    prevListener?.invoke(w)
                }
                try {
                    block()
                } finally {
                    DesktopNativeWidget.onNativeTreeInvalidatedWidget = prevListener
                }
                expect(targetWidget.selfVisualAttrVersion > prevVisual).toBe(true)
                expect(invalidatedWidget === targetWidget).toBe(true)
            }

            assertBumpsAncestors("Text.setText") {
                targetRefs.title.text = "Episode $targetIdx (Playing)"
                expect(titleWidget.subtreeMutationVersion > 0L).toBe(true)
            }
            assertBumpsAncestors("ProgressBar.setProgress") {
                targetRefs.progress.progress = 0.72f
                expect(progressWidget.subtreeMutationVersion > 0L).toBe(true)
            }
            assertBumpsAncestors("ProgressBar.setIndeterminate") {
                targetRefs.progress.isIndeterminate = true
            }
            assertBumpsAncestors("ProgressBar.setType") {
                targetRefs.progress.bootstrap.type = BootstrapType.SUCCESS
            }
            assertBumpsAncestors("Badge.setType") {
                targetRefs.badge.bootstrap.type = BootstrapType.SUCCESS
                expect(badgeWidget.subtreeMutationVersion > 0L).toBe(true)
            }
            assertBumpsAncestors("Badge.setBackgroundType") {
                targetRefs.badge.bootstrap.backgroundType = BootstrapType.INFO
            }
            assertBumpsAncestors("Badge.setTextColorType") {
                targetRefs.badge.bootstrap.textColorType = BootstrapType.LIGHT
            }
            assertBumpsAncestors("Badge.setBorderType") {
                targetRefs.badge.bootstrap.borderType = BootstrapType.WARNING
            }
            assertBumpsAncestors("Badge.setPadding") {
                targetRefs.badge.style.padding = com.nexustools.genericui.style.css.CssEdgeLengths.px(2, 6, 2, 6)
            }
            assertBumpsVisualState("Badge.setComponentStyle", badgeWidget) {
                targetRefs.badge.setAttribute("data-style-engine", "custom")
                targetRefs.badge.style.backgroundColor = RgbaColor(20, 120, 220)
            }
            assertBumpsVisualState("Container.addClass", cardWidget) {
                targetRefs.card.addClass("active")
            }
            assertBumpsVisualState("Container.removeClass", cardWidget) {
                targetRefs.card.removeClass("active")
            }

            // Scroll downward inside 35 items, verify version bump and clean reconciliation
            val preScrollLazyVer = lazyWidget.subtreeMutationVersion
            val preScrollRootVer = rootWidget.subtreeMutationVersion
            lazyList.onViewportChanged(scrollOffsetPx = 1440f, viewportExtentPx = 840f)
            expect(lazyWidget.subtreeMutationVersion > preScrollLazyVer).toBe(true)
            expect(rootWidget.subtreeMutationVersion > preScrollRootVer).toBe(true)
            assertReconciledWindow(35, forbiddenWidgets = emptyWidgets)

            // 4. Shrink from 35 items -> 2 items
            val containers2 = mutableListOf<Container>()
            lazyList.setItems(2, onLoadItem = { idx ->
                Container().apply {
                    addChild(Text("Compact $idx"))
                    containers2.add(this)
                }
            })
            val widgets2 = containers2.mapNotNull { it.nativeImpl?.nativeWidget as? DesktopNativeWidget }.toSet()
            assertReconciledWindow(2, forbiddenWidgets = emptyWidgets + cardWidgets35)

            // 5. Grow from 2 items -> 25 items
            lazyList.setItems(25, onLoadItem = { idx ->
                Container().apply {
                    addChild(Text("Grown $idx"))
                }
            })
            assertReconciledWindow(25, forbiddenWidgets = emptyWidgets + cardWidgets35 + widgets2)
        } finally {
            window.dispose()
            GenericUI.activeFactory = prevFactory
        }

    }
}
