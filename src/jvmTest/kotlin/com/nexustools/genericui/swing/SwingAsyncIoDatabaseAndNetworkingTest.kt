package com.nexustools.genericui.swing

import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.io.KNodeWritable
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val swingAsyncIoDatabaseAndNetworkingSuite: JestSuiteNode = jestSuite("SwingAsyncIoDatabaseAndNetworkingTest") {

    it("testSwingStreamsDatabaseResourcesAndUserDirectories") {

        val factory = SwingNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.activeFactory = factory

            val rawResId = ResourceID(0x7f070115, ResourceType.RAW, "swing_props", "raw/swing_theme.properties")
            Resources.activeTable.registerRawText(rawResId, "laf=system")
            val resStream = Resources.openStream(rawResId)
            expect(resStream).toBeNotNull(); if (resStream == null) throw AssertionError("Expected resStream to be non-null")
            expect(resStream is KNodeReadable).toBe(true)
            expect(resStream.readAll().await().toString(KNodeBufferEncoding.UTF8)).toEqual("laf=system")
            resStream.close().await()

            val db = factory.createDatabase("SwingCatalog", ":memory:", 1)
            expect(db is SwingDatabaseNativeImpl).toBe(true)
            val dbWritable: KNodeWritable = db.openWritable("blobs", "icon")
            dbWritable.write(byteArrayOf(5, 6, 7))
            dbWritable.end().await()
            val dbReadable: KNodeReadable? = db.openReadable("blobs", "icon")
            expect(dbReadable).toBeNotNull(); if (dbReadable == null) throw AssertionError("Expected dbReadable to be non-null")
            expect(dbReadable.readAll().await().toByteArray().toList()).toEqual(listOf<Byte>(5, 6, 7))
            dbReadable.close().await()
            db.dispose()
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }


    it("testSwingAttachedNativeDialogWindowLifecycleAndZOrder") {

        val factory = SwingNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(factory)
            val mainWindow = Window(title = "Swing Main Window")
            val dialog = DialogWindow(title = "Swing Settings", modal = true)
            try {
                mainWindow.setContent(com.nexustools.genericui.component.layout.Container())
                mainWindow.show(factory)
                val mainImpl = mainWindow.ensureNativeImpl() as SwingWindowImpl

                dialog.setWindowSize(com.nexustools.genericui.geometry.Size(420, 280))
                dialog.open(mainWindow)

                expect(dialog.isWindowShown).toBe(true)
                expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(true)
                val dialogImpl = dialog.ensureNativeImpl() as SwingDialogWindowImpl
                expect(dialogImpl.nativeWidget.rootPane.getClientProperty("isSeparateNativeWindow")).toEqual(true)
                expect(dialogImpl.nativeWidget.rootPane.getClientProperty("inWindowOverlay")).toEqual(false)
                expect(dialogImpl.nativeWidget.rootPane.getClientProperty("attachedToMainWindow")).toEqual(true)

                mainWindow.bringToFront()
                expect(dialogImpl.zOrderLayer > mainImpl.zOrderLayer).toBe(true)

                dialog.close()
                expect(dialog.isWindowShown).toBe(false)
                expect(mainWindow.attachedDialogWindows.contains(dialog)).toBe(false)
            } finally {
                if (dialog.isWindowShown) dialog.close()
                dialog.dispose()
                if (mainWindow.isWindowShown) mainWindow.close()
                mainWindow.dispose()
            }
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }
}
