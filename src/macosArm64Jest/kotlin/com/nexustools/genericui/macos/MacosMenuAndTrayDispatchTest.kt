@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.macos

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.CheckMenuItem
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.component.shell.Menu
import com.nexustools.genericui.component.shell.MenuBar
import com.nexustools.genericui.component.shell.MenuItem
import com.nexustools.genericui.component.shell.MenuSeparator
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.system.SystemTrayIcon
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import platform.AppKit.NSMenuItem
import platform.darwin.NSObject
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val macosMenuAndTrayDispatchSuite: JestSuiteNode = jestSuite("MacosMenuAndTrayDispatchTest") {

    it("menuActionTargetDispatchesByMonotonicTagAndSurvivesMainMenuRebuild") {

        val prevFactory = GenericUI.activeFactory
        val factory = MacosNativeFactory()
        GenericUI.activeFactory = factory
        val window = Window(title = "Menu Test", initialSize = Size(800, 600))
        val tray = SystemTrayIcon(tooltip = "Menu Test Tray")
        try {
            var openClicks = 0
            var settingsClicks = 0
            var toggleCalls = 0
            var toggleCheckedState = false
            var fileExitClicks = 0

            val contextMenu = ContextMenu()
            val openItem = MenuItem("Open App").apply {
                setOnClick { openClicks++ }
            }
            val settingsItem = MenuItem("Settings").apply {
                setOnClick { settingsClicks++ }
            }
            val subMenu = Menu("Playback")
            val muteItem = CheckMenuItem(
                label = "Mute",
                checked = false,
                onToggled = { checked ->
                    toggleCalls++
                    toggleCheckedState = checked
                }
            )
            subMenu.addChild(muteItem)
            contextMenu.addItem(openItem)
            contextMenu.addItem(MenuSeparator())
            contextMenu.addItem(settingsItem)
            contextMenu.addSubmenu(subMenu)
            tray.contextMenu = contextMenu

            val contextMenuImpl = contextMenu.nativeImpl as? ContextMenuNativeImpl<*>
            expect(contextMenuImpl).toBeNotNull(); if (contextMenuImpl == null) throw AssertionError("Expected contextMenuImpl to be non-null")

            val trayTarget = MacosMenuActionTarget()
            val nsMenu = MacosMenuBarBridge.buildContextMenu(contextMenuImpl, trayTarget)
            expect(nsMenu).toBeNotNull(); if (nsMenu == null) throw AssertionError("Expected nsMenu to be non-null")
            expect(nsMenu.numberOfItems.toInt()).toEqual(4)

            val nsOpen = nsMenu.itemAtIndex(0)!!
            val nsSep = nsMenu.itemAtIndex(1)!!
            val nsSettings = nsMenu.itemAtIndex(2)!!
            val nsSubContainer = nsMenu.itemAtIndex(3)!!
            val nsMute = nsSubContainer.submenu!!.itemAtIndex(0)!!

            expect(nsSep.separatorItem).toBe(true)
            expect(nsOpen.tag > 0L).toBe(true)
            expect(nsSettings.tag > nsOpen.tag).toBe(true)
            expect(nsMute.tag > nsSettings.tag).toBe(true)

            // Rebuilding NSApplication.mainMenu uses mainMenuTarget and must not clear trayTarget.
            val menuBar = MenuBar()
            val fileMenu = Menu("File")
            val exitMenuItem = MenuItem("Exit").apply {
                setOnClick { fileExitClicks++ }
            }
            fileMenu.addChild(exitMenuItem)
            menuBar.addChild(fileMenu)
            window.setMenuBar(menuBar)
            window.setFragment(Fragment().apply { addChild(Container()) })
            window.show(factory)

            MacosMenuBarBridge.installMainMenu(
                "GenericUITest",
                menuBar.nativeImpl as? MenuBarNativeImpl<*>
            )
            MacosMenuBarBridge.installMainMenu("GenericUITestUpdated", null)
            expect(fileExitClicks).toEqual(0)

            // Invoke via NSObject? signature matching AppKit selector dispatch.
            trayTarget.onMenuItemTriggered(nsOpen as NSObject)
            trayTarget.onMenuItemTriggered(nsSettings as NSObject)
            trayTarget.onMenuItemTriggered(nsMute as NSObject)

            expect(openClicks).toEqual(1)
            expect(settingsClicks).toEqual(1)
            expect(toggleCalls).toEqual(1)
            expect(toggleCheckedState).toBe(true)

            // Rebuilding tray menu assigns higher monotonic tags without colliding with earlier ones.
            val prevOpenTag = nsOpen.tag
            val rebuiltMenu = MacosMenuBarBridge.buildContextMenu(contextMenuImpl, trayTarget)!!
            val rebuiltOpen = rebuiltMenu.itemAtIndex(0)!!
            expect(rebuiltOpen.tag > nsMute.tag).toBe(true)

            // Stale item with old tag must not trigger rebuilt callback.
            val staleItem = NSMenuItem(title = "Stale", action = null, keyEquivalent = "").apply {
                setTag(prevOpenTag)
            }
            trayTarget.onMenuItemTriggered(staleItem as NSObject)
            expect(openClicks).toEqual(1)

            trayTarget.onMenuItemTriggered(rebuiltOpen as NSObject)
            expect(openClicks).toEqual(2)
        } finally {
            tray.dispose()
            window.dispose()
            GenericUI.activeFactory = prevFactory
        }

    }


    it("systemTrayPreservesStatusItemMenuAcrossIconTooltipAndBadgeUpdates") {

        val prevFactory = GenericUI.activeFactory
        val prevInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val factory = MacosNativeFactory()
        GenericUI.activeFactory = factory
        val tray = SystemTrayIcon(tooltip = "Player Tray")
        try {
            expect(MacosSystemTrayNativeImpl.hasActiveTrayIconsInProcess()).toBe(true)
            val trayImpl = MacosSystemTrayNativeImpl.activeTraysSnapshotForTesting().lastOrNull()
            expect(trayImpl).toBeNotNull(); if (trayImpl == null) throw AssertionError("Expected trayImpl to be non-null")

            var actionCount = 0
            val contextMenu = ContextMenu()
            contextMenu.addItem(MenuItem("Show Player").apply {
                setOnClick { actionCount++ }
            })
            contextMenu.addItem(MenuItem("Pause").apply {
                setOnClick { actionCount += 10 }
            })
            tray.contextMenu = contextMenu
            trayImpl.syncNativeStatusItem(forceRebuildMenu = false)

            val statusItem = trayImpl.currentStatusItemForTesting
            expect(statusItem).toBeNotNull(); if (statusItem == null) throw AssertionError("Expected statusItem to be non-null")
            val initialMenu = statusItem.menu
            expect(initialMenu).toBeNotNull(); if (initialMenu == null) throw AssertionError("Expected initialMenu to be non-null")
            expect(initialMenu).toEqual(trayImpl.currentAttachedMenuForTesting)
            expect(trayImpl.menuRebuildCountForTesting).toEqual(1)

            // Updating tooltip, icon, and badge text must update NSStatusBarButton in place
            // without clearing or replacing statusItem.menu or tray actions.
            trayImpl.setTooltip("Downloading Episode (42%)")
            trayImpl.syncNativeStatusItem(forceRebuildMenu = false)
            expect(statusItem.menu).toEqual(initialMenu)
            expect(trayImpl.menuRebuildCountForTesting).toEqual(1)
            expect(statusItem.button?.toolTip).toEqual("Downloading Episode (42%)")

            trayImpl.setIcon("custom_tray_icon.png")
            trayImpl.syncNativeStatusItem(forceRebuildMenu = false)
            expect(statusItem.menu).toEqual(initialMenu)
            expect(trayImpl.menuRebuildCountForTesting).toEqual(1)

            trayImpl.setBadgeText("3")
            trayImpl.syncNativeStatusItem(forceRebuildMenu = false)
            expect(statusItem.menu).toEqual(initialMenu)
            expect(trayImpl.menuRebuildCountForTesting).toEqual(1)
            expect(statusItem.button?.title?.contains("3") == true).toBe(true)

            val firstMenuItem = initialMenu.itemAtIndex(0)!!
            trayImpl.menuActionTargetForTesting.onMenuItemTriggered(firstMenuItem as NSObject)
            expect(actionCount).toEqual(1)

            tray.dispose()
            expect(MacosSystemTrayNativeImpl.hasActiveTrayIconsInProcess()).toBe(false)
        } finally {
            tray.dispose()
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = prevInteractive
            GenericUI.activeFactory = prevFactory
        }

    }
}
