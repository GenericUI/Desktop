package com.nexustools.genericui.desktop

import com.nexustools.genericui.component.dialog.FileBrowserCallback
import com.nexustools.genericui.component.dialog.FileBrowserRequest
import com.nexustools.genericui.component.dialog.FileTypeFilter
import com.nexustools.genericui.component.dialog.SelectedFile
import com.nexustools.genericui.component.layout.AdaptiveCardLayout
import com.nexustools.genericui.component.layout.AdaptiveCardMode
import com.nexustools.genericui.component.layout.AdaptiveNavigationScaffoldLayout
import com.nexustools.genericui.component.layout.CollapsibleBottomDockLayout
import com.nexustools.genericui.component.layout.HybridColumnLayout
import com.nexustools.genericui.component.layout.HybridSplitNavigationLayout
import com.nexustools.genericui.component.layout.ResponsiveBentoGridLayout
import com.nexustools.genericui.component.layout.ResponsiveMasterDetailLayout
import com.nexustools.genericui.desktop.dialog.DesktopFileBrowserDialogNativeImpl
import com.nexustools.genericui.desktop.dialog.DesktopFileBrowserHelper
import com.nexustools.genericui.desktop.dialog.DesktopStandardDialogsNativeImpl
import com.nexustools.genericui.desktop.layout.DesktopAdaptiveCardLayoutImpl
import com.nexustools.genericui.desktop.layout.DesktopAdaptiveNavigationScaffoldLayoutImpl
import com.nexustools.genericui.desktop.layout.DesktopCollapsibleBottomDockLayoutImpl
import com.nexustools.genericui.desktop.layout.DesktopHybridColumnLayoutImpl
import com.nexustools.genericui.desktop.layout.DesktopHybridSplitNavigationLayoutImpl
import com.nexustools.genericui.desktop.layout.DesktopLayoutFactory
import com.nexustools.genericui.desktop.layout.DesktopResponsiveBentoGridLayoutImpl
import com.nexustools.genericui.desktop.layout.DesktopResponsiveMasterDetailLayoutImpl
import com.nexustools.genericui.desktop.lazy.DesktopLazyViewportEngine
import com.nexustools.genericui.desktop.system.DesktopNetworkMonitorNativeImpl
import com.nexustools.genericui.desktop.system.DesktopPermissionManagerNativeImpl
import com.nexustools.genericui.desktop.system.DesktopSystemTrayNativeImpl
import com.nexustools.genericui.desktop.system.DesktopUiTimerNativeImpl
import com.nexustools.genericui.enums.dialog.FileBrowserMode
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val desktopCommonLayoutsHelperAndLazyDeepSuite: JestSuiteNode = jestSuite("DesktopCommonLayoutsHelperAndLazyDeepTest") {

    it("desktopLayoutFactoryCreatesAllDesktopLayoutImplsAndEvaluatesModes") {
        val cardLayout = AdaptiveCardLayout(cardMode = AdaptiveCardMode.CARD_ON_LARGE_SCREENS)
        val cardImpl = DesktopLayoutFactory.createAdaptiveCardLayout(cardLayout)
        expect(cardImpl is DesktopAdaptiveCardLayoutImpl).toBe(true)
        expect(cardImpl.supportsDynamicViewportSwitching).toBe(false)
        expect(cardImpl.minRequiredWindowSize).toEqual(Size(width = maxOf(720, cardLayout.cardMaxWidthPx + 120), height = 520))
        expect(cardImpl.evaluateIsCardActive(400f, 700f, 360)).toBe(true)
        cardLayout.cardMode = AdaptiveCardMode.ALWAYS_CARD
        expect(cardImpl.evaluateIsCardActive(400f, 700f, 360)).toBe(true)
        cardLayout.cardMode = AdaptiveCardMode.CARD_ON_SMALL_SCREENS
        expect(cardImpl.evaluateIsCardActive(1280f, 800f, 1280)).toBe(false)

        val colImpl = DesktopLayoutFactory.createHybridColumnLayout(HybridColumnLayout())
        expect(colImpl is DesktopHybridColumnLayoutImpl).toBe(true)
        expect(colImpl.supportsDynamicViewportSwitching).toBe(false)
        expect(colImpl.minRequiredWindowSize?.height).toEqual(560)

        val splitImpl = DesktopLayoutFactory.createHybridSplitNavigationLayout(HybridSplitNavigationLayout())
        expect(splitImpl is DesktopHybridSplitNavigationLayoutImpl).toBe(true)
        expect((splitImpl as DesktopHybridSplitNavigationLayoutImpl).supportsDynamicViewportSwitching).toBe(false)
        expect(splitImpl.minRequiredWindowSize).toEqual(Size(800, 560))
        expect(splitImpl.inColumnMode).toBe(true)
        splitImpl.syncNavigationChrome(false)

        val dockImpl = DesktopLayoutFactory.createCollapsibleBottomDockLayout(CollapsibleBottomDockLayout())
        expect(dockImpl is DesktopCollapsibleBottomDockLayoutImpl).toBe(true)
        expect(dockImpl.supportsDynamicViewportSwitching).toBe(false)
        expect(dockImpl.minRequiredWindowSize).toEqual(Size(800, 560))

        val mdImpl = DesktopLayoutFactory.createResponsiveMasterDetailLayout(ResponsiveMasterDetailLayout())
        expect(mdImpl is DesktopResponsiveMasterDetailLayoutImpl).toBe(true)
        expect((mdImpl as DesktopResponsiveMasterDetailLayoutImpl).supportsDynamicViewportSwitching).toBe(false)
        expect(mdImpl.minRequiredWindowSize).toEqual(Size(840, 560))
        mdImpl.syncPanes(400f, 600f)

        val bentoImpl = DesktopLayoutFactory.createResponsiveBentoGridLayout(ResponsiveBentoGridLayout())
        expect(bentoImpl is DesktopResponsiveBentoGridLayoutImpl).toBe(true)
        expect((bentoImpl as DesktopResponsiveBentoGridLayoutImpl).supportsDynamicViewportSwitching).toBe(false)
        expect(bentoImpl.minRequiredWindowSize).toEqual(Size(840, 560))
        bentoImpl.syncGrid(400f, 600f)

        val navScaffoldImpl = DesktopLayoutFactory.createAdaptiveNavigationScaffoldLayout(AdaptiveNavigationScaffoldLayout())
        expect(navScaffoldImpl is DesktopAdaptiveNavigationScaffoldLayoutImpl).toBe(true)
        expect((navScaffoldImpl as DesktopAdaptiveNavigationScaffoldLayoutImpl).supportsDynamicViewportSwitching).toBe(false)
        expect(navScaffoldImpl.minRequiredWindowSize).toEqual(Size(840, 560))
        navScaffoldImpl.syncScaffold(400f, 600f)
    }

    it("desktopFileBrowserHelperFormatsFiltersAcrossToolkitsAndDispatchesResults") {
        val imgFilter = FileTypeFilter(
            description = "Images",
            extensions = listOf("png", "jpg"),
            macOsUniformTypeIdentifiers = listOf("public.png", "public.jpeg")
        )
        val folderReq = FileBrowserRequest(title = "Folder", mode = FileBrowserMode.SELECT_FOLDER, filters = listOf(imgFilter))
        val saveReq = FileBrowserRequest(title = "Save", mode = FileBrowserMode.SAVE_FILE, filters = listOf(imgFilter))
        val multiReq = FileBrowserRequest(title = "Multi", mode = FileBrowserMode.OPEN_MULTIPLE_FILES, filters = emptyList())

        expect(DesktopFileBrowserHelper.isFolderSelection(folderReq)).toBe(true)
        expect(DesktopFileBrowserHelper.isFolderSelection(saveReq)).toBe(false)
        expect(DesktopFileBrowserHelper.isSaveDialog(saveReq)).toBe(true)
        expect(DesktopFileBrowserHelper.isMultipleSelection(multiReq)).toBe(true)
        expect(DesktopFileBrowserHelper.effectiveFilters(folderReq).isEmpty()).toBe(true)
        expect(DesktopFileBrowserHelper.effectiveFilters(multiReq)).toEqual(listOf(FileTypeFilter.ALL_FILES))

        expect(DesktopFileBrowserHelper.buildWin32FilterSpecs(emptyList()).size).toEqual(1)
        expect(DesktopFileBrowserHelper.buildWin32FilterSpecs(listOf(imgFilter)).first().first).toEqual("Images")
        expect("*.png *.jpg" in DesktopFileBrowserHelper.buildKdeFilterString(listOf(imgFilter))).toBe(true)
        expect("(*)" in DesktopFileBrowserHelper.buildKdeFilterString(emptyList())).toBe(true)
        expect(DesktopFileBrowserHelper.buildGtkFilterPatterns(listOf(imgFilter)).first().second).toEqual(listOf("*.png", "*.jpg"))
        expect(DesktopFileBrowserHelper.buildGtkFilterPatterns(emptyList()).first().second).toEqual(listOf("*"))
        expect(DesktopFileBrowserHelper.extractMacosAllowedExtensions(emptyList()).isEmpty()).toBe(true)
        expect("public.png" in DesktopFileBrowserHelper.extractMacosAllowedExtensions(listOf(imgFilter))).toBe(true)

        expect(DesktopFileBrowserHelper.toWin32FilterSpecs(saveReq).size).toEqual(1)
        expect("*.png *.jpg" in DesktopFileBrowserHelper.toKdeFilterString(saveReq)).toBe(true)
        expect(DesktopFileBrowserHelper.toGtkFilterPatterns(saveReq).first().second).toEqual(listOf("*.png", "*.jpg"))
        expect("png" in DesktopFileBrowserHelper.toMacOsAllowedTypes(saveReq)).toBe(true)
        expect(DesktopFileBrowserHelper.toMacOsAllowedTypes(multiReq).isEmpty()).toBe(true)

        var cancelled = false
        var selectedFiles = emptyList<SelectedFile>()
        var chosenFilter: FileTypeFilter? = null
        val cb = object : FileBrowserCallback {
            override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {
                selectedFiles = files
                chosenFilter = selectedFilter
            }

            override fun onCancelled() {
                cancelled = true
            }
        }
        DesktopFileBrowserHelper.dispatchSelectionResult(saveReq, emptyList(), callback = cb)
        expect(cancelled).toBe(true)

        DesktopFileBrowserHelper.dispatchSelectionResult(folderReq, listOf("C:\\work\\assets\\"), callback = cb)
        expect(selectedFiles.size).toEqual(1)
        expect(selectedFiles[0].isDirectory).toBe(true)
        expect(selectedFiles[0].mimeType).toEqual("inode/directory")
        expect(selectedFiles[0].name).toEqual("assets")

        DesktopFileBrowserHelper.dispatchSelectionResult(saveReq, listOf("/tmp/photo.png"), activeFilterIndex = 0, callback = cb)
        expect(selectedFiles[0].isDirectory).toBe(false)
        expect(selectedFiles[0].name).toEqual("photo.png")
        expect(chosenFilter).toEqual(imgFilter)
    }

    it("desktopLazyViewportEngineAndServiceBasesCoverAllBranchesAndDisposal") {
        val engine = DesktopLazyViewportEngine(estimatedItemExtentPx = 40f, overscanItems = 2, columns = 1, defaultItemExtentPx = 50f)
        expect(engine.estimatedItemExtentPx).toEqual(50f)
        expect(engine.columns).toEqual(1)
        engine.totalItemCount = -5
        expect(engine.totalItemCount).toEqual(0)
        engine.viewportExtentPx = 0f
        expect(engine.viewportExtentPx).toEqual(1f)
        engine.scrollOffsetPx = -10f
        expect(engine.scrollOffsetPx).toEqual(0f)
        expect(engine.computeScrollOffsetForIndex(6)).toEqual(250f)
        engine.notifyRangeChanged(0, 2) // no factory -> early return

        // DesktopSystemTrayNativeImpl supported=true + supported=false failures
        val supportedTray = DesktopSystemTrayNativeImpl(isSupported = true, defaultIconPath = "app.png")
        expect(supportedTray.iconPath).toEqual("app.png")
        supportedTray.setIcon("new.png")
        supportedTray.setTooltip("Tip")
        supportedTray.setBadgeText("3")
        supportedTray.setContextMenu(null)
        supportedTray.setOnTrayIconClicked {}
        expect(supportedTray.iconPath).toEqual("new.png")
        expect(supportedTray.tooltipText).toEqual("Tip")
        expect(supportedTray.badgeText).toEqual("3")
        supportedTray.dispose()
        expect(supportedTray.isDisposed).toBe(true)

        val unsupportedTray = DesktopSystemTrayNativeImpl(isSupported = false)
        var trayErrors = 0
        for (op in listOf(
            { unsupportedTray.setIcon("a.png") },
            { unsupportedTray.setTooltip("t") },
            { unsupportedTray.setBadgeText("1") },
            { unsupportedTray.setContextMenu(null) },
            { unsupportedTray.setOnTrayIconClicked {} }
        )) {
            try { op() } catch (_: SystemTrayUnsupportedException) { trayErrors++ }
        }
        expect(trayErrors).toEqual(5)

        // DesktopPermissionManagerNativeImpl
        val perms = DesktopPermissionManagerNativeImpl("DesktopTest")
        val mic = PermissionId("mic")
        perms.setPermissionOverride(mic, PermissionStatus.GRANTED)
        var requestedStatus: PermissionStatus? = null
        perms.requestPermission(mic) { requestedStatus = it }
        expect(requestedStatus).toEqual(PermissionStatus.GRANTED)
        perms.setPermissionOverride(mic, null)
        var permErr = false
        try {
            perms.requestPermission(mic) {}
        } catch (_: UnsupportedBackendCapabilityException) {
            permErr = true
        }
        expect(permErr).toBe(true)
        perms.dispose()
        expect(perms.isDisposed).toBe(true)

        // DesktopStandardDialogsNativeImpl prompt, choice, dispose
        val dialogs = DesktopStandardDialogsNativeImpl("DesktopTest")
        var promptErr = false
        try {
            dialogs.showPrompt(null, "T", "M", "", "", "OK", "Cancel") {}
        } catch (_: UnsupportedBackendCapabilityException) {
            promptErr = true
        }
        expect(promptErr).toBe(true)
        var choiceErr = false
        try {
            dialogs.showChoice(null, "T", "M", listOf("A"), 0) {}
        } catch (_: UnsupportedBackendCapabilityException) {
            choiceErr = true
        }
        expect(choiceErr).toBe(true)
        dialogs.dispose()
        expect(dialogs.isDisposed).toBe(true)

        // DesktopFileBrowserDialogNativeImpl, DesktopNetworkMonitorNativeImpl, DesktopUiTimerNativeImpl
        val browser = DesktopFileBrowserDialogNativeImpl("TestBrowser")
        val req = FileBrowserRequest(title = "Pick")
        browser.simulatedSelectedPaths = emptyList()
        browser.showFileBrowser(null, req, object : FileBrowserCallback {
            override fun onFilesSelected(files: List<SelectedFile>, selectedFilter: FileTypeFilter?) {}
            override fun onCancelled() {}
        })
        expect(browser.lastRequest).toEqual(req)
        browser.dispose()
        expect(browser.isDisposed).toBe(true)

        val net = DesktopNetworkMonitorNativeImpl("TestNet")
        net.setSimulatedOnlineState(null)
        net.dispose()
        expect(net.isDisposed).toBe(true)

        val timer = DesktopUiTimerNativeImpl("TestTimer")
        expect(timer.backendToolkit).toEqual("TestTimer")
        timer.dispose()
    }
}
