@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.kde

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.shell.MdiContainer
import com.nexustools.genericui.component.shell.MdiWindow
import com.nexustools.genericui.component.shell.MdiWindowState
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.tabs.Tab
import com.nexustools.genericui.component.tabs.TabContainer
import com.nexustools.genericui.component.tabs.TabIconPlacement
import com.nexustools.genericui.component.tabs.TabPosition
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopBaseContainerNativeImpl
import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.desktop.widget.DesktopContainerNativeImpl
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.linux.LinuxTabIconHelper
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarProfileManager
import com.nexustools.genericui.linux.titlebar.LinuxTitleBarThemeFamily
import com.nexustools.genericui.linux.titlebar.LinuxTitleButtonKind
import com.nexustools.genericui.linux.titlebar.LinuxWmDetector
import com.nexustools.genericui.linux.titlebar.LinuxWmEnvironmentSnapshot
import com.nexustools.genericui.linux.titlebar.LinuxWmType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowChromePreference
import com.nexustools.genericui.window.WindowChromeRole
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun screenshotRegionHash(shot: ImageBuffer, x: Int, y: Int, w: Int, h: Int): Long {
    var acc = 1469598103934665603L
    val xEnd = (x + w).coerceAtMost(shot.width)
    val yEnd = (y + h).coerceAtMost(shot.height)
    for (py in y until yEnd) {
        for (px in x until xEnd) {
            val i = (py * shot.width + px) * 4
            val word = ((shot.bytes[i].toInt() and 0xFF) shl 24) or
                ((shot.bytes[i + 1].toInt() and 0xFF) shl 16) or
                ((shot.bytes[i + 2].toInt() and 0xFF) shl 8) or
                (shot.bytes[i + 3].toInt() and 0xFF)
            acc = (acc xor word.toLong()) * 1099511628211L
        }
    }
    return acc
}
private fun widgetOf(component: AbstractComponent): DesktopNativeWidget =
    component.ensureNativeImpl()!!.nativeWidget as DesktopNativeWidget
private fun findWidgetByClass(root: DesktopNativeWidget, token: String): DesktopNativeWidget? {
    if (token in root.cachedAllClassTokens) return root
    for (child in root.children) {
        findWidgetByClass(child, token)?.let { return it }
    }
    return null
}
private inline fun <reified T> findWidgetNativeImpl(root: DesktopNativeWidget): T? {
    val queue = ArrayDeque<DesktopNativeWidget>()
    queue.addLast(root)
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        val impl = cur.attributes["nativeImpl"]
        if (impl is T) return impl
        for (child in cur.children) {
            queue.addLast(child)
        }
    }
    return null
}

@JestSuite
val kdeLinuxTitleBarAndMdiSuite: JestSuiteNode = jestSuite("KdeLinuxTitleBarAndMdiTest") {
    afterEach {

        LinuxTitleBarProfileManager.setTestProfileOverride(null)

    }


    it("breezeCustomTitleBarCapabilitiesSlotsEmbeddedMenuBarAndActiveVsBackdropCapture") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val breezeProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin"
            )
        )
        expect(breezeProfile.wmType).toEqual(LinuxWmType.KWIN_BREEZE)
        expect(breezeProfile.themeFamily).toEqual(LinuxTitleBarThemeFamily.BREEZE)
        expect(breezeProfile.isReplicable).toBe(true)

        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(breezeProfile)
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            val defaultCaps = factory.defaultTitleCapabilities
            expect(defaultCaps.supportsCustomTitleBar).toBe(true)
            expect(defaultCaps.canEmbedComponentsInTitleBar).toBe(true)
            expect(defaultCaps.supportsEmbeddedMenuBar).toBe(true)

            val leadingBtn = Button("Tabs").apply { id = "kde-slot-leading-btn" }
            val centerLabel = Text("Workspace Title").apply { id = "kde-slot-center-label" }
            val trailingBtn = Button("Prefs").apply { id = "kde-slot-trailing-btn" }
            val titleBar = TitleBar(embedMenuBar = true, controlsPlacement = TitleBarControlsPlacement.LEADING)
                .addLeading(leadingBtn)
                .addCenter(centerLabel)
                .addTrailing(trailingBtn)

            val menuBar = MenuBar().addMenu(
                Menu("File").apply {
                    addItem(MenuItem("New"))
                    addItem(MenuItem("Exit"))
                }
            )

            val bodyLabel = Text("Main Body").apply { id = "kde-main-body-label" }
            val root = VStack().apply {
                addChild(leadingBtn)
                addChild(centerLabel)
                addChild(trailingBtn)
                addChild(bodyLabel)
            }

            val window = Window(title = "KDE Breeze Window").apply {
                setWindowSize(Size(760, 420))
                setTitleBar(titleBar)
                setMenuBar(menuBar)
                setContent(root)
            }
            window.show(factory)

            val windowImpl = KdeWindowNativeImpl.activeWindows.lastOrNull()
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            expect(window.titleCapabilities.supportsCustomTitleBar).toBe(true)
            expect(window.titleCapabilities.canEmbedComponentsInTitleBar).toBe(true)
            expect(windowImpl.kdeCustomTitleBarActive).toBe(true)
            expect(windowImpl.nativeWidget.attributes["kdeCustomTitleBarActive"]).toEqual(true)
            expect(windowImpl.nativeWidget.attributes["embedMenuBarInTitleBar"]).toEqual(true)
            expect(leadingBtn.mountedInTitleBar).toEqual(true)
            expect(centerLabel.mountedInTitleBar).toEqual(true)
            expect(trailingBtn.mountedInTitleBar).toEqual(true)

            val menuBarPtr = (menuBar.nativeImpl?.nativeWidget as? KdeWidgetHandle)?.qWidgetPtr
            expect(menuBarPtr).toBeNotNull()
            val titleBarWidget = (windowImpl.customTitleBarWidget).also { expect(it).toBeNotNull() }!!
            val barH = breezeProfile.metrics.heightPx
            try {
                windowImpl.notifyHostFocusChanged(true)
                val activeShot = KdeNativeWindowHost.captureWindowScreenshot(windowImpl, 760, 420)
                expect(activeShot).toBeNotNull(); if (activeShot == null) throw AssertionError("Expected activeShot to be non-null")
                expect(activeShot.width).toEqual(760)
                expect(activeShot.height).toEqual(420)
                expect(activeShot.pixelFormat).toEqual(PixelFormat.RGBA_8888)

                windowImpl.notifyHostFocusChanged(false)
                val inactiveShot = KdeNativeWindowHost.captureWindowScreenshot(windowImpl, 760, 420)
                expect(inactiveShot).toBeNotNull(); if (inactiveShot == null) throw AssertionError("Expected inactiveShot to be non-null")

                val activeHdrHash = screenshotRegionHash(activeShot, 0, 0, 760, barH)
                val inactiveHdrHash = screenshotRegionHash(inactiveShot, 0, 0, 760, barH)
                expect(activeHdrHash).not.toEqual(0L)
                expect(inactiveHdrHash).not.toEqual(activeHdrHash)

                val leadingWidget = widgetOf(leadingBtn)
                val trailingWidget = widgetOf(trailingBtn)
                expect(leadingWidget.bounds.height > 0).toBe(true)
                expect(leadingWidget.bounds.bottom <= barH).toBe(true)
                expect(trailingWidget.bounds.bottom <= barH).toBe(true)

                val leftCloseX = breezeProfile.metrics.horizontalPaddingPx + 8
                val hovered = titleBarWidget.updateHoverAt(leftCloseX, barH / 2)
                expect(hovered).toEqual(LinuxTitleButtonKind.CLOSE)
                expect(titleBarWidget.hoveredButtonKind()).toEqual(LinuxTitleButtonKind.CLOSE)
            } finally {
                window.close()
            }
            expect(menuBar.nativeImpl).toBeNull()
            expect(KdeVTableBridge.isPeerAlive(menuBarPtr)).toBe(false)
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("nonReplicableWmsAndGtkCssFallbackDisableCustomTitleBarInKde") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory

        val nonReplicableProfiles = listOf(
            LinuxWmDetector.detectFromSnapshot(LinuxWmEnvironmentSnapshot(swaySock = "/tmp/sway.sock")),
            LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "KDE",
                    ewmhWmName = "KWin",
                    kwinRcContent = "[org.kde.kdecoration2]\nlibrary=org.kde.kwin.aurorae\n"
                )
            ),
            LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "ubuntu:GNOME",
                    ewmhWmName = "GNOME Shell",
                    gnomeGtkTheme = "Yaru",
                    gtk4UserCssContent = "headerbar { min-height: 24px; background: #123456; }"
                )
            )
        )

        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            for (profile in nonReplicableProfiles) {
                expect(profile.isReplicable).toBe(false)
                LinuxTitleBarProfileManager.setTestProfileOverride(profile)

                val factory = KdeNativeFactory()
                GenericUI.initialize(factory)
                val caps = factory.defaultTitleCapabilities
                expect(caps.supportsCustomTitleBar).toBe(false)

                val embedded = Button("ShouldStayInContent").apply { id = "fallback-embedded-btn" }
                val window = Window(title = "Fallback").apply {
                    setWindowSize(Size(600, 320))
                    setTitleBar(TitleBar(embedMenuBar = true).addLeading(embedded))
                    setContent(Container().apply { addChild(embedded) })
                }
                window.show(factory)
                val windowImpl = KdeWindowNativeImpl.activeWindows.lastOrNull()
                expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
                expect(windowImpl.kdeCustomTitleBarActive).toBe(false)
                expect(embedded.mountedInTitleBar).toEqual(false)
                expect(windowImpl.customTitleBarWidget?.syncAndLayout(600)).toEqual(0)
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("overlayWindowTitleBarAndPipAccessoryRenderViaRetainedSemanticSurfaceInKde") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val breezeProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = "KDE", ewmhWmName = "KWin")
        )

        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(breezeProfile)
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            var closeClicked = 0
            val restoreBtn = Button("Restore Window").apply { id = "pip-restore-btn" }
            val trailingAcc = HStack().apply {
                id = "window-trailing-accessories"
                addClass("gui-window-trailing-accessories")
                setAttribute("data-window-chrome-role", WindowChromeRole.TRAILING_SLOT.attributeValue)
                addChild(restoreBtn)
            }
            val minBtn = Button("—").apply {
                setAttribute("data-window-control", "minimize")
                setAttribute("data-window-chrome-role", WindowChromeRole.MINIMIZE_BUTTON.attributeValue)
            }
            val maxBtn = Button("□").apply {
                setAttribute("data-window-control", "maximize")
                setAttribute("data-window-chrome-role", WindowChromeRole.MAXIMIZE_BUTTON.attributeValue)
            }
            val closeBtn = Button("×").apply {
                setAttribute("data-window-control", "close")
                setAttribute("data-window-chrome-role", WindowChromeRole.CLOSE_BUTTON.attributeValue)
                setOnClick { closeClicked++ }
            }
            val controlsContainer = HStack().apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.CONTROLS_GROUP.attributeValue)
                addChild(minBtn)
                addChild(maxBtn)
                addChild(closeBtn)
            }
            val overlayTitleBar = Container(
                tagName = "genericui:window-title-bar",
                classPrefix = "gui-window-title-bar"
            ).apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-active", "true")
                setAttribute("windowTitle", "PiP Player")
                setAttribute("data-controls-placement", TitleBarControlsPlacement.PLATFORM_DEFAULT.name)
                addChild(trailingAcc)
                addChild(controlsContainer)
            }
            val controlsLayer = Container().apply {
                setAttribute("layerSizingMode", "FILL")
                setAttribute("layerZIndex", "2")
                addChild(Text("Playback Controls"))
            }
            val overlayStage = VStack().apply {
                addChild(overlayTitleBar)
                addChild(controlsLayer)
            }

            val window = Window(title = "Video").apply {
                setUndecorated(true)
                setWindowSize(Size(560, 320))
                setContent(overlayStage)
            }
            window.show(factory)
            val windowImpl = KdeWindowNativeImpl.activeWindows.lastOrNull()
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")

            val titleBarImpl = overlayTitleBar.ensureNativeImpl() as DesktopContainerNativeImpl<KdeWidgetHandle>
            val titleBarWidget = widgetOf(overlayTitleBar)
            val restoreWidget = widgetOf(restoreBtn)
            val closeWidget = widgetOf(closeBtn)

            try {
                val shot = KdeNativeWindowHost.captureWindowScreenshot(windowImpl, 560, 320)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                val expectedH = breezeProfile.metrics.compactHeightPx
                expect(titleBarWidget.bounds.height).toEqual(expectedH)
                expect(titleBarImpl.nativeWidget.activeKdeWidgetType).toEqual("KdeSemanticContainerWidget")
                expect(screenshotRegionHash(shot, 0, 0, 560, expectedH)).not.toEqual(0L)

                expect(restoreWidget.bounds.width > 0).toBe(true)
                expect(restoreWidget.bounds.bottom <= expectedH).toBe(true)
                expect(closeWidget.bounds.width > 0).toBe(true)

                (closeWidget.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>)?.dispatchClick()
                expect(closeClicked).toEqual(1)
            } finally {
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("mdiContainerZOrderActiveVsBackdropRenderingAndCaptionActionsInKde") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val breezeProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = "KDE", ewmhWmName = "KWin")
        )

        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(breezeProfile)
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            val mdi = MdiContainer()
            val winA = MdiWindow(
                windowId = "mdi-a",
                title = "Back Window",
                initialBounds = Rect(20, 20, 320, 200)
            ).apply {
                setTitleBar(TitleBar().addLeading(Button("A-Tool")))
                setContent(Container().apply { addChild(Text("Body A")) })
            }
            val winB = MdiWindow(
                windowId = "mdi-b",
                title = "Front Window",
                initialBounds = Rect(120, 20, 320, 200)
            ).apply {
                setContent(Container().apply { addChild(Text("Body B")) })
            }
            mdi.addWindow(winA)
            mdi.addWindow(winB)
            mdi.activateWindow(winB)

            expect(winA.isActiveWindow).toBe(false)
            expect(winB.isActiveWindow).toBe(true)
            expect((winB.style.zIndex ?: 0) > (winA.style.zIndex ?: 0)).toBe(true)

            val hostWin = Window(title = "MDI Host").apply {
                setWindowSize(Size(760, 480))
                setContent(mdi)
            }
            hostWin.show(factory)
            val winImpl = KdeWindowNativeImpl.activeWindows.lastOrNull()
            expect(winImpl).toBeNotNull(); if (winImpl == null) throw AssertionError("Expected winImpl to be non-null")

            val desktopSurfaceWidget = findWidgetByClass(winImpl.nativeWidget, "mdi-desktop-surface")
            val winAWidget = widgetOf(winA)
            val winBWidget = widgetOf(winB)
            expect(desktopSurfaceWidget).toBeNotNull(); if (desktopSurfaceWidget == null) throw AssertionError("Expected desktopSurfaceWidget to be non-null")
            val winAHdrWidget = findWidgetByClass(winAWidget, "mdi-window-header")
            val winBHdrWidget = findWidgetByClass(winBWidget, "mdi-window-header")
            val winBCloseWidget = findWidgetByClass(winBWidget, "mdi-btn-close")
            expect(winAHdrWidget).toBeNotNull(); if (winAHdrWidget == null) throw AssertionError("Expected winAHdrWidget to be non-null")
            expect(winBHdrWidget).toBeNotNull(); if (winBHdrWidget == null) throw AssertionError("Expected winBHdrWidget to be non-null")
            expect(winBCloseWidget).toBeNotNull(); if (winBCloseWidget == null) throw AssertionError("Expected winBCloseWidget to be non-null")

            try {
                val shot = KdeNativeWindowHost.captureWindowScreenshot(winImpl, 760, 480)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                val hdrH = breezeProfile.metrics.compactHeightPx

                val winAHdr = winAHdrWidget.bounds
                val winBHdr = winBHdrWidget.bounds
                expect(winAHdr.height >= 24).toBe(true)
                expect(winBHdr.height).toEqual(winAHdr.height)

                val backSliceHash = screenshotRegionHash(shot, winAHdr.x + 8, winAHdr.y + 4, 60, (hdrH - 8).coerceAtLeast(8))
                val frontSliceHash = screenshotRegionHash(shot, winBHdr.right - 140, winBHdr.y + 4, 60, (hdrH - 8).coerceAtLeast(8))
                expect(backSliceHash).not.toEqual(0L)
                expect(frontSliceHash).not.toEqual(0L)

                val surfaceImpl = desktopSurfaceWidget.attributes["nativeImpl"] as? DesktopBaseContainerNativeImpl<*>
                val sortedWidgets = surfaceImpl?.getLogicalChildren()
                    ?.mapNotNull { it.nativeWidget as? DesktopNativeWidget }
                    ?.sortedBy { it.effectiveZIndex() }
                expect(sortedWidgets).toBeNotNull(); if (sortedWidgets == null) throw AssertionError("Expected sortedWidgets to be non-null")
                val idxA = sortedWidgets.indexOfFirst { it === winAWidget }
                val idxB = sortedWidgets.indexOfFirst { it === winBWidget }
                expect(idxA >= 0 && idxB > idxA).toBe(true)

                (winBCloseWidget.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>)?.dispatchClick()
                expect(winB in mdi.windows).toBe(false)

                winA.maximize()
                expect(winA.windowState).toEqual(MdiWindowState.MAXIMIZED)
                winImpl.layoutWindowChromeAndChildren(760, 480)
                expect(winAWidget.bounds).toEqual(Rect(0, 0, desktopSurfaceWidget.bounds.width, desktopSurfaceWidget.bounds.height))
            } finally {
                hostWin.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("nativeTabBarTopBottomAndScrollViewScrollbarRenderCleanlyInKde") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory

        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            val scroll = ScrollView().apply {
                for (i in 1..20) {
                    addChild(Text("Scroll Row $i"))
                }
            }
            val tabs = TabContainer(tabPosition = TabPosition.BOTTOM).apply {
                addTab(Tab("Overview"), scroll)
                addTab(Tab("Logs"), Text("Log View"))
            }
            val win = Window(title = "Controls").apply {
                setWindowSize(Size(480, 320))
                setContent(Container().apply { addChild(tabs) })
            }
            win.show(factory)
            val winImpl = KdeWindowNativeImpl.activeWindows.lastOrNull()
            expect(winImpl).toBeNotNull(); if (winImpl == null) throw AssertionError("Expected winImpl to be non-null")

            val tabContainerImpl = findWidgetNativeImpl<KdeTabContainerNativeImpl>(winImpl.nativeWidget)
            expect(tabContainerImpl).toBeNotNull(); if (tabContainerImpl == null) throw AssertionError("Expected tabContainerImpl to be non-null")
            val scrollImpl = findWidgetNativeImpl<KdeScrollViewNativeImpl>(winImpl.nativeWidget)
            expect(scrollImpl).toBeNotNull(); if (scrollImpl == null) throw AssertionError("Expected scrollImpl to be non-null")

            try {
                val shot = KdeNativeWindowHost.captureWindowScreenshot(winImpl, 480, 320)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                expect(shot.width).toEqual(480)
                expect(shot.height).toEqual(320)

                tabContainerImpl.requestSelectTab(1)
                expect(tabs.selectedIndex).toEqual(1)

                scrollImpl.scrollTo(0, 48)
                expect(scrollImpl.currentScrollY()).toEqual(48)
            } finally {
                win.close()
            }
        } finally {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("nonReplicableUnknownWmDisablesOverlayTitleBarAndPreventsFragmentUndecoratedOnKde") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val unknownProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(ewmhWmName = "UnknownCustomWM")
        )
        expect(unknownProfile.isReplicable).toBe(false)

        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(unknownProfile)
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            val defaultCaps = factory.defaultTitleCapabilities
            expect(defaultCaps.supportsCustomTitleBar).toBe(false)
            expect(defaultCaps.canEmbedComponentsInTitleBar).toBe(false)
            expect(defaultCaps.prefersTranslucentCustomTitleBarBackdrop).toBe(false)

            val overlayBar = Container(
                tagName = "genericui:window-title-bar",
                classPrefix = "gui-window-title-bar"
            ).apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-active", "false")
                setAttribute("data-blurred-vibrancy", "false")
                addChild(Text("Title"))
            }
            val fragment = object : Fragment() {
                override val windowChromePreference: WindowChromePreference = WindowChromePreference.CUSTOM_OVERLAY_CHROME
                init {
                    addChild(overlayBar)
                }
            }
            val window = Window(title = "Unknown WM KDE Window").apply {
                setWindowSize(Size(640, 360))
                setFragment(fragment)
            }
            window.show(factory)

            val windowImpl = window.nativeImpl as? KdeWindowNativeImpl
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            val winCaps = windowImpl.getTitleCapabilities()
            expect(winCaps.supportsCustomTitleBar).toBe(false)
            expect(winCaps.canEmbedComponentsInTitleBar).toBe(false)
            expect(winCaps.prefersTranslucentCustomTitleBarBackdrop).toBe(false)
            expect(fragment.supportsEmbeddedClientTitleBar).toBe(false)
            expect(window.isUndecorated).toBe(false)
            expect(windowImpl.isUndecorated()).toBe(false)

            try {
                val shot = KdeNativeWindowHost.captureWindowScreenshot(windowImpl, 640, 360)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                val barImpl = overlayBar.ensureNativeImpl() as DesktopContainerNativeImpl<*>
                expect(barImpl.measureIntrinsicSize(640f, 360f).height).toEqual(0)
                expect(widgetOf(overlayBar).bounds.height).toEqual(0)
            } finally {
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("replicableKdeLeadingButtonsAndFocusForwardingWorkCleanly") {

        expect(KdeDynamicBindings.ensureLoaded()).toBe(true)
        val prevInteractive = KdeApplicationNativeImpl.interactiveKdeGuiEnabled
        val prevFactory = GenericUI.activeFactory
        val leadingKdeProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = "[org.kde.kdecoration2]\nlibrary=org.kde.breeze\nButtonsOnLeft=XIA\nButtonsOnRight=\n"
            )
        )
        expect(leadingKdeProfile.isReplicable).toBe(true)

        try {
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = false
            LinuxTitleBarProfileManager.setTestProfileOverride(leadingKdeProfile)
            val factory = KdeNativeFactory()
            GenericUI.initialize(factory)

            val caps = factory.defaultTitleCapabilities
            expect(caps.supportsCustomTitleBar).toBe(true)
            expect(caps.canEmbedComponentsInTitleBar).toBe(true)
            expect(caps.prefersTranslucentCustomTitleBarBackdrop).toBe(false)
            expect(caps.defaultControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)

            val focusEvents = mutableListOf<Boolean>()
            val closeBtn = Button("×").apply {
                setAttribute("data-window-control", "close")
                setAttribute("data-window-chrome-role", WindowChromeRole.CLOSE_BUTTON.attributeValue)
            }
            val minBtn = Button("—").apply {
                setAttribute("data-window-control", "minimize")
                setAttribute("data-window-chrome-role", WindowChromeRole.MINIMIZE_BUTTON.attributeValue)
            }
            val maxBtn = Button("□").apply {
                setAttribute("data-window-control", "maximize")
                setAttribute("data-window-chrome-role", WindowChromeRole.MAXIMIZE_BUTTON.attributeValue)
            }
            val controls = HStack().apply {
                id = "window-controls"
                setAttribute("data-window-chrome-role", WindowChromeRole.CONTROLS_GROUP.attributeValue)
                addChild(closeBtn)
                addChild(minBtn)
                addChild(maxBtn)
            }
            val titleText = Text("KDE Leading Controls").apply {
                id = "window-title-text"
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_TEXT.attributeValue)
            }
            val overlayBar = Container(
                tagName = "genericui:window-title-bar",
                classPrefix = "gui-window-title-bar"
            ).apply {
                setAttribute("data-window-chrome-role", WindowChromeRole.TITLE_BAR.attributeValue)
                setAttribute("data-titlebar-active", "true")
                setAttribute("data-blurred-vibrancy", "false")
                setAttribute("data-controls-placement", TitleBarControlsPlacement.PLATFORM_DEFAULT.name)
                addChild(controls)
                addChild(titleText)
            }
            val fragment = object : Fragment() {
                override val windowChromePreference: WindowChromePreference = WindowChromePreference.CUSTOM_OVERLAY_CHROME
                init {
                    addChild(overlayBar)
                }
                override fun onWindowFocusChanged(hasFocus: Boolean) {
                    focusEvents.add(hasFocus)
                }
            }
            val window = Window(title = "Leading KDE Window").apply {
                setWindowSize(Size(640, 360))
                setFragment(fragment)
            }
            window.show(factory)

            val windowImpl = window.nativeImpl as? KdeWindowNativeImpl
            expect(windowImpl).toBeNotNull(); if (windowImpl == null) throw AssertionError("Expected windowImpl to be non-null")
            expect(fragment.supportsEmbeddedClientTitleBar).toBe(true)
            expect(window.isUndecorated).toBe(true)
            expect(windowImpl.isUndecorated()).toBe(true)

            try {
                val shot = KdeNativeWindowHost.captureWindowScreenshot(windowImpl, 640, 360)
                expect(shot).toBeNotNull(); if (shot == null) throw AssertionError("Expected shot to be non-null")
                val controlsWidget = widgetOf(controls)
                val titleWidget = widgetOf(titleText)
                expect(controlsWidget.bounds.x <= 24).toBe(true)
                expect(titleWidget.bounds.x >= controlsWidget.bounds.right).toBe(true)

                windowImpl.notifyHostFocusChanged(false)
                expect(window.isWindowFocused).toBe(false)
                windowImpl.notifyHostFocusChanged(true)
                expect(window.isWindowFocused).toBe(true)
                expect(false in focusEvents && true in focusEvents).toBe(true)
            } finally {
                window.close()
            }
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
            KdeApplicationNativeImpl.interactiveKdeGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }


    it("kdeTabNativeImplTracksIconTintClosableAndPinnedMetadata") {

        val tab = KdeTabNativeImpl(closable = false)
        expect(tab.closableVal).toBe(false)
        tab.setTitleNative("Docs")
        tab.setIconNative("https://kotlinlang.org/favicon.ico")
        tab.setIconSizePxNative(18)
        tab.setIconPlacementNative(TabIconPlacement.START)
        tab.setTintImageToThemeNative(false)
        tab.setClosableNative(true)

        expect(tab.closableVal).toBe(true)
        expect(tab.tintImageToThemeVal).toBe(false)
        expect(tab.iconSizePxVal).toEqual(18)
        expect(LinuxTabIconHelper.looksLikeImageOrVectorSpec(tab.iconVal!!)).toBe(true)

        tab.setPinnedNative(true)
        expect(tab.pinnedVal).toBe(true)
        tab.dispose()

    }
}
