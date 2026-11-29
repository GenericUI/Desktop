package com.nexustools.genericui.windows

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.util.CacheDirectory
import com.nexustools.genericui.util.ConfigDirectory
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.io.KNodeWritable
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val windowsAsyncIoDatabaseAndNetworkingSuite: JestSuiteNode = jestSuite("WindowsAsyncIoDatabaseAndNetworkingTest") {

    it("testWindowsStreamsDatabaseResourcesAndDirectories") {

        val factory = WindowsNativeFactory()
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.activeFactory = factory

            val configDir = ConfigDirectory(appName = "WinTestSuiteApp", subdirectory = "ui", factory = factory)
            val cacheDir = CacheDirectory(appName = "WinTestSuiteApp", subdirectory = "thumbnails", factory = factory)
            expect(configDir.ensureExists()).toBe(true)
            expect(cacheDir.ensureExists()).toBe(true)
            expect(configDir.write("layout.json", KNodeBuffer.from("{\"dock\":true}"))).toBe(true)
            expect(configDir.readTextAsync("layout.json")).toEqual("{\"dock\":true}")

            val rawResId = ResourceID(0x7f070113, ResourceType.RAW, "win_rc", "raw/win_manifest.xml")
            Resources.activeTable.registerRawText(rawResId, "<assembly/>")
            val resStream = Resources.openStream(rawResId)
            expect(resStream).toBeNotNull(); if (resStream == null) throw AssertionError("Expected resStream to be non-null")
            expect(resStream is KNodeReadable).toBe(true)
            expect(resStream.readAll().await().toString(KNodeBufferEncoding.UTF8)).toEqual("<assembly/>")
            resStream.close().await()

            val db = factory.createDatabase("WinCatalog", ":memory:", 1)
            expect(db is WindowsDatabaseNativeImpl).toBe(true)
            val dbWritable: KNodeWritable = db.openWritable("blobs", "icon")
            dbWritable.write(byteArrayOf(1, 2, 3))
            dbWritable.end().await()
            val dbReadable: KNodeReadable? = db.openReadable("blobs", "icon")
            expect(dbReadable).toBeNotNull(); if (dbReadable == null) throw AssertionError("Expected dbReadable to be non-null")
            expect(dbReadable.readAll().await().toByteArray().toList()).toEqual(listOf<Byte>(1, 2, 3))
            dbReadable.close().await()
            db.dispose()

            configDir.clear()
            cacheDir.clear()
            configDir.dispose()
            cacheDir.dispose()
        } finally {
            GenericUI.activeFactory = prevFactory
        }

    }
}
