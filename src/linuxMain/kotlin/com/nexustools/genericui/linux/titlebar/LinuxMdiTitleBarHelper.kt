package com.nexustools.genericui.linux.titlebar

import com.nexustools.genericui.component.shell.MdiWindow
import com.nexustools.genericui.component.shell.MdiWindowState
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.window.TitleBar
import kotlin.math.roundToInt

/**
 * Orchestrates Linux native-style headerbar layout, rendering, and pointer/button action dispatch
 * for in-viewport [MdiWindow] sub-windows using [LinuxTitleBarLayoutEngine] and [LinuxTitleBarRenderer].
 */
object LinuxMdiTitleBarHelper {

    private class MdiTitleWindowState(
        var keepAbove: Boolean = false,
        var keepBelow: Boolean = false,
        var shaded: Boolean = false,
        var unshadedHeightPx: Int? = null,
        var savedZIndex: Int? = null
    )

    private val windowStates = linkedMapOf<String, MdiTitleWindowState>()

    private const val MDI_KEEP_ABOVE_Z_INDEX = 10_000
    private const val MDI_KEEP_BELOW_Z_INDEX = 1

    data class DispatchOutcome(
        val handled: Boolean,
        val clickedButton: LinuxTitleButtonKind? = null,
        val startedDrag: Boolean = false,
        val toggledMaximizeByDoubleClick: Boolean = false
    )

    fun activeButtonStates(mdiWindow: MdiWindow): Set<LinuxTitleButtonKind> {
        val st = windowStates[mdiWindow.windowId] ?: return emptySet()
        val out = linkedSetOf<LinuxTitleButtonKind>()
        if (st.keepAbove) out.add(LinuxTitleButtonKind.KEEP_ABOVE)
        if (st.keepBelow) out.add(LinuxTitleButtonKind.KEEP_BELOW)
        if (st.shaded) out.add(LinuxTitleButtonKind.SHADE)
        return out
    }

    fun resolveEffectiveMdiProfile(
        profile: LinuxTitleBarProfile? = null,
        titleBar: TitleBar? = null,
        preferKdeStyle: Boolean = false,
        isDarkFallback: Boolean = false
    ): LinuxTitleBarProfile {
        val base = if (profile != null && profile.isReplicable) {
            profile
        } else {
            LinuxTitleBarProfileManager.resolveEmulatedMdiProfile(preferKdeStyle, isDarkFallback)
        }
        val placed = applyPlacementOverride(base, titleBar)
        val filteredLeft = placed.leftButtons.filter { it != LinuxTitleButtonKind.ON_ALL_DESKTOPS }
        val filteredRight = placed.rightButtons.filter { it != LinuxTitleButtonKind.ON_ALL_DESKTOPS }
        return if (filteredLeft.size == placed.leftButtons.size && filteredRight.size == placed.rightButtons.size) {
            placed
        } else {
            placed.copy(leftButtons = filteredLeft, rightButtons = filteredRight)
        }
    }

    fun computeMdiLayout(
        mdiWindow: MdiWindow,
        headerBarBounds: Rect,
        profile: LinuxTitleBarProfile? = null,
        preferKdeStyle: Boolean = false,
        isDarkFallback: Boolean = false,
        leadingWidthPx: Int? = null,
        centerWidthPx: Int? = null,
        trailingWidthPx: Int? = null
    ): LinuxTitleBarLayoutResult {
        val tb = mdiWindow.getTitleBar()
        val effectiveProfile = resolveEffectiveMdiProfile(profile, tb, preferKdeStyle, isDarkFallback)

        val resolvedHeight = when {
            headerBarBounds.height > 0 -> headerBarBounds.height
            tb?.heightPx != null -> tb.heightPx!!
            else -> effectiveProfile.metrics.compactHeightPx
        }
        val effectiveBounds = Rect(headerBarBounds.x, headerBarBounds.y, headerBarBounds.width, resolvedHeight)

        val showMin = mdiWindow.isMinimizable && (tb?.showMinimizeButton ?: true)
        val showMax = mdiWindow.isMaximizable && (tb?.showMaximizeButton ?: true)
        val showClose = mdiWindow.isClosable && (tb?.showCloseButton ?: true)

        val resolvedLeadingW = leadingWidthPx ?: estimateSlotWidth(tb?.leadingComponents)
        val resolvedCenterW = centerWidthPx ?: estimateSlotWidth(tb?.centerComponents)
        val resolvedTrailingW = trailingWidthPx ?: estimateSlotWidth(tb?.trailingComponents)

        return LinuxTitleBarLayoutEngine.computeLayout(
            profile = effectiveProfile,
            barBounds = effectiveBounds,
            isCompact = true,
            showMinimize = showMin,
            showMaximize = showMax,
            showClose = showClose,
            leadingWidthPx = resolvedLeadingW,
            centerWidthPx = resolvedCenterW,
            trailingWidthPx = resolvedTrailingW,
            showWindowIcon = tb?.showWindowIcon ?: true
        )
    }

    fun renderMdiHeaderBar(
        canvas: LinuxTitleBarCanvas,
        mdiWindow: MdiWindow,
        layout: LinuxTitleBarLayoutResult,
        profile: LinuxTitleBarProfile? = null,
        preferKdeStyle: Boolean = false,
        isDarkFallback: Boolean = false,
        hoveredButton: LinuxTitleButtonKind? = null,
        pressedButton: LinuxTitleButtonKind? = null,
        buttonStates: Set<LinuxTitleButtonKind> = emptySet(),
        opacity: Float = 1f
    ) {
        val tb = mdiWindow.getTitleBar()
        val effectiveProfile = resolveEffectiveMdiProfile(profile, tb, preferKdeStyle, isDarkFallback)
        val showTitle = tb?.showWindowTitle ?: true
        val titleText = if (showTitle) mdiWindow.title else ""
        val isMaximized = (mdiWindow.windowState == MdiWindowState.MAXIMIZED)

        val mergedStates = if (buttonStates.isEmpty()) {
            activeButtonStates(mdiWindow)
        } else {
            buttonStates + activeButtonStates(mdiWindow)
        }

        LinuxTitleBarRenderer.render(
            canvas = canvas,
            profile = effectiveProfile,
            layout = layout,
            title = titleText,
            isActiveWindow = mdiWindow.isActiveWindow,
            isMaximized = isMaximized,
            hoveredButton = hoveredButton,
            pressedButton = pressedButton,
            buttonStates = mergedStates,
            opacity = opacity
        )
    }

    fun dispatchMdiHeaderAction(
        mdiWindow: MdiWindow,
        layout: LinuxTitleBarLayoutResult,
        x: Int,
        y: Int,
        isDoubleClick: Boolean = false,
        occupiedWidgetRects: List<Rect> = emptyList(),
        onShowWindowMenu: ((Int, Int) -> Unit)? = null
    ): DispatchOutcome {
        if (!layout.barBounds.contains(x, y)) {
            return DispatchOutcome(handled = false)
        }

        mdiWindow.activate()

        var startedDrag = false
        var toggledMaximizeByDoubleClick = false

        val actions = object : LinuxTitleBarWindowActions {
            override fun onClose() {
                windowStates.remove(mdiWindow.windowId)
                mdiWindow.close()
            }

            override fun onMinimize() {
                mdiWindow.minimize()
            }

            override fun onMaximizeOrRestore() {
                if (!mdiWindow.isMaximizable) return
                val st = windowStates[mdiWindow.windowId]
                if (st?.shaded == true) {
                    st.shaded = false
                    mdiWindow.contentScroll.isVisible = true
                    mdiWindow.removeClass("mdi-shaded")
                }
                if (mdiWindow.windowState == MdiWindowState.MAXIMIZED) {
                    mdiWindow.restore()
                } else {
                    mdiWindow.maximize()
                }
            }

            override fun onShowWindowMenu(screenX: Int, screenY: Int) {
                onShowWindowMenu?.invoke(screenX, screenY)
            }

            override fun onToggleKeepAbove() {
                val st = windowStates.getOrPut(mdiWindow.windowId) { MdiTitleWindowState() }
                st.keepAbove = !st.keepAbove
                if (st.keepAbove) {
                    st.keepBelow = false
                    if (st.savedZIndex == null) {
                        st.savedZIndex = mdiWindow.style.zIndex ?: 100
                    }
                    mdiWindow.style.zIndex = MDI_KEEP_ABOVE_Z_INDEX
                    mdiWindow.addClass("mdi-keep-above")
                    mdiWindow.removeClass("mdi-keep-below")
                } else {
                    mdiWindow.style.zIndex = st.savedZIndex ?: 100
                    st.savedZIndex = null
                    mdiWindow.removeClass("mdi-keep-above")
                }
            }

            override fun onToggleKeepBelow() {
                val st = windowStates.getOrPut(mdiWindow.windowId) { MdiTitleWindowState() }
                st.keepBelow = !st.keepBelow
                if (st.keepBelow) {
                    st.keepAbove = false
                    if (st.savedZIndex == null) {
                        st.savedZIndex = mdiWindow.style.zIndex ?: 100
                    }
                    mdiWindow.style.zIndex = MDI_KEEP_BELOW_Z_INDEX
                    mdiWindow.addClass("mdi-keep-below")
                    mdiWindow.removeClass("mdi-keep-above")
                } else {
                    mdiWindow.style.zIndex = st.savedZIndex ?: 100
                    st.savedZIndex = null
                    mdiWindow.removeClass("mdi-keep-below")
                }
            }

            override fun onToggleAllDesktops() {
                throw UnsupportedBackendCapabilityException(
                    capability = "allDesktops",
                    backendName = "MDI",
                    message = "In-viewport MDI sub-windows do not span OS virtual desktops."
                )
            }

            override fun onToggleShade() {
                val st = windowStates.getOrPut(mdiWindow.windowId) { MdiTitleWindowState() }
                st.shaded = !st.shaded
                val cur = mdiWindow.windowBounds
                val headerH = layout.barBounds.height.coerceAtLeast(28)
                if (st.shaded) {
                    if (st.unshadedHeightPx == null && cur.height > headerH) {
                        st.unshadedHeightPx = cur.height
                    }
                    mdiWindow.contentScroll.isVisible = false
                    mdiWindow.windowBounds = Rect(cur.x, cur.y, cur.width, headerH)
                    mdiWindow.addClass("mdi-shaded")
                } else {
                    mdiWindow.contentScroll.isVisible = true
                    val restoredH = (st.unshadedHeightPx ?: mdiWindow.normalBounds.height).coerceAtLeast(headerH)
                    st.unshadedHeightPx = null
                    mdiWindow.windowBounds = Rect(cur.x, cur.y, cur.width, restoredH)
                    mdiWindow.removeClass("mdi-shaded")
                }
            }

            override fun onStartSystemMove() {
                if (mdiWindow.isDraggable && mdiWindow.windowState == MdiWindowState.NORMAL) {
                    startedDrag = true
                }
            }

            override fun onDoubleClickMaximize() {
                if (mdiWindow.isMaximizable) {
                    onMaximizeOrRestore()
                    toggledMaximizeByDoubleClick = true
                }
            }
        }

        val hit = LinuxTitleBarLayoutEngine.hitTestButton(layout, x, y)
        if (hit != null) {
            val handled = if (!isDoubleClick) {
                LinuxTitleBarLayoutEngine.dispatchButtonAction(hit.kind, actions, x, y)
            } else {
                false
            }
            return DispatchOutcome(
                handled = handled,
                clickedButton = if (handled) hit.kind else null
            )
        }

        if (LinuxTitleBarLayoutEngine.isDraggableBackground(layout, x, y, occupiedWidgetRects)) {
            if (isDoubleClick) {
                actions.onDoubleClickMaximize()
            } else {
                actions.onStartSystemMove()
            }
            return DispatchOutcome(
                handled = startedDrag || toggledMaximizeByDoubleClick,
                startedDrag = startedDrag,
                toggledMaximizeByDoubleClick = toggledMaximizeByDoubleClick
            )
        }

        return DispatchOutcome(handled = false)
    }

    private fun applyPlacementOverride(
        profile: LinuxTitleBarProfile,
        titleBar: TitleBar?
    ): LinuxTitleBarProfile {
        val placement = titleBar?.controlsPlacement ?: TitleBarControlsPlacement.PLATFORM_DEFAULT
        if (placement == TitleBarControlsPlacement.PLATFORM_DEFAULT) return profile

        val captionKinds = setOf(
            LinuxTitleButtonKind.MINIMIZE,
            LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE,
            LinuxTitleButtonKind.CLOSE
        )
        val leftCaptions = profile.leftButtons.filter { it in captionKinds }
        val rightCaptions = profile.rightButtons.filter { it in captionKinds }
        val leftOthers = profile.leftButtons.filter { it !in captionKinds }
        val rightOthers = profile.rightButtons.filter { it !in captionKinds }

        return when (placement) {
            TitleBarControlsPlacement.LEADING -> {
                if (leftCaptions.isNotEmpty() && rightCaptions.isEmpty()) {
                    profile
                } else {
                    val moved = (leftCaptions + rightCaptions).ifEmpty {
                        listOf(LinuxTitleButtonKind.CLOSE, LinuxTitleButtonKind.MINIMIZE, LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE)
                    }
                    profile.copy(
                        leftButtons = moved + leftOthers,
                        rightButtons = rightOthers
                    )
                }
            }
            TitleBarControlsPlacement.TRAILING -> {
                if (rightCaptions.isNotEmpty() && leftCaptions.isEmpty()) {
                    profile
                } else {
                    val moved = (leftCaptions + rightCaptions).ifEmpty {
                        listOf(LinuxTitleButtonKind.MINIMIZE, LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE, LinuxTitleButtonKind.CLOSE)
                    }
                    profile.copy(
                        leftButtons = leftOthers,
                        rightButtons = rightOthers + moved
                    )
                }
            }
            TitleBarControlsPlacement.PLATFORM_DEFAULT -> profile
        }
    }

    private fun estimateSlotWidth(components: List<com.nexustools.genericui.core.AbstractComponent>?): Int {
        if (components.isNullOrEmpty()) return 0
        var total = 0
        var visibleCount = 0
        for (c in components) {
            if (!c.isVisible) continue
            if (visibleCount > 0) total += 4
            total += (c.style.width?.resolvePx()?.roundToInt() ?: c.getBounds().width.takeIf { it > 0 } ?: 28).coerceAtLeast(0)
            visibleCount++
        }
        return total
    }
}
