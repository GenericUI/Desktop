@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.desktop.system.DesktopConfigDirectoryHelper
import com.nexustools.knode.codecs.BinaryJson
import platform.posix.getpid
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val windowsPreferenceStoreRecoverySuite: JestSuiteNode = jestSuite("WindowsPreferenceStoreRecoveryTest") {

    it("windowsPreferenceStorePersistsPerKeyBsonAndRecoversFromOldBackup") {

        val appName = "GenericUiWinPrefTest_${getpid()}"
        val store1 = WindowsPreferenceStoreImpl(appName)
        try {
            store1.clear()
            store1.writeValue("theme", BinaryValue.ofString("dark"))
            store1.writeValue("count", BinaryValue.ofInt(42))
            store1.writeValue("enabled", BinaryValue.ofBoolean(true))
            expect(store1.flush()).toBe(true)

            val themePath = store1.filePathForKey("theme")
            val themeOldPath = store1.backupFilePathForKey("theme")
            expect(DesktopConfigDirectoryHelper.fileExists(themePath)).toBe(true)
            expect(DesktopConfigDirectoryHelper.fileExists(themeOldPath)).toBe(false)

            val validThemeBytes = DesktopConfigDirectoryHelper.readBytesFromFile(themePath)
            expect(validThemeBytes).toBeNotNull(); if (validThemeBytes == null) throw AssertionError("Expected validThemeBytes to be non-null")
            expect(BinaryJson.isBinaryJson(validThemeBytes)).toBe(true)

            // Corrupt primary .bson while valid .bson.old exists -> must recover even in same store instance
            expect(DesktopConfigDirectoryHelper.writeBytesToFile(themeOldPath, validThemeBytes)).toBe(true)
            expect(DesktopConfigDirectoryHelper.writeBytesToFile(themePath, "{CORRUPT}".encodeToByteArray())).toBe(true)
            expect(store1.contains("theme")).toBe(true)
            expect(store1.readValue("theme")?.asString()).toEqual("dark")
            expect(DesktopConfigDirectoryHelper.fileExists(themeOldPath)).toBe(false)

            val recoveredDiskBytes = DesktopConfigDirectoryHelper.readBytesFromFile(themePath)
            expect(recoveredDiskBytes).toBeNotNull(); if (recoveredDiskBytes == null) throw AssertionError("Expected recoveredDiskBytes to be non-null")
            expect(BinaryJson.isBinaryJson(recoveredDiskBytes)).toBe(true)

            // Corrupt primary with NO .bson.old must NOT be masked by stale memoryCache
            expect(DesktopConfigDirectoryHelper.writeBytesToFile(themePath, "{CORRUPT}".encodeToByteArray())).toBe(true)
            expect(store1.contains("theme")).toBe(false)
            expect(store1.readValue("theme")).toBeNull()
            expect(store1.keys().contains("theme")).toBe(false)

            // Orphaned .bson.old without primary must appear in keys(), contains(), and recover
            val orphanBytes = BinaryJson.encodeValue(BinaryValue.ofString("orphan-win"))
            expect(DesktopConfigDirectoryHelper.writeBytesToFile(store1.backupFilePathForKey("orphan"), orphanBytes)).toBe(true)
            expect(store1.keys().contains("orphan")).toBe(true)
            expect(store1.keys().any { it.endsWith(".old") }).toBe(false)
            expect(store1.contains("orphan")).toBe(true)
            expect(store1.readValue("orphan")?.asString()).toEqual("orphan-win")
            expect(DesktopConfigDirectoryHelper.fileExists(store1.filePathForKey("orphan"))).toBe(true)
            expect(DesktopConfigDirectoryHelper.fileExists(store1.backupFilePathForKey("orphan"))).toBe(false)

            // Special-character keys must round-trip losslessly via readdir without .preference_keys / .user_dir_manifest
            val specialKeys = listOf(
                "window:pos",
                "path/to/key",
                "100%raw",
                ".hidden",
                "CON",
                "~",
                ""
            )
            val specialExpected = LinkedHashMap<String, String>()
            specialKeys.forEachIndexed { idx, key ->
                val value = "win_val_${idx}_$key"
                specialExpected[key] = value
                store1.writeValue(key, BinaryValue.ofString(value))
                expect(DesktopConfigDirectoryHelper.fileExists(store1.filePathForKey(key))).toBe(true)
            }
            expect(store1.flush()).toBe(true)

            val dirEntries1 = DesktopConfigDirectoryHelper.listDirectoryFiles(store1.configDirectory)
            expect(".preference_keys" in dirEntries1).toBe(false)
            expect(".user_dir_manifest" in dirEntries1).toBe(false)
            expect(DesktopConfigDirectoryHelper.fileExists("${store1.configDirectory}\\.preference_keys")).toBe(false)
            expect(DesktopConfigDirectoryHelper.fileExists("${store1.configDirectory}\\.user_dir_manifest")).toBe(false)

            // .bson.old recovery on special-character keys (including dot-prefixed, colon, and empty keys)
            for (recoverKey in listOf("window:pos", ".hidden", "")) {
                val pPath = store1.filePathForKey(recoverKey)
                val bPath = store1.backupFilePathForKey(recoverKey)
                val validBytes = DesktopConfigDirectoryHelper.readBytesFromFile(pPath)
                expect(validBytes).toBeNotNull(); if (validBytes == null) throw AssertionError("Expected validBytes to be non-null")
                expect(DesktopConfigDirectoryHelper.writeBytesToFile(bPath, validBytes)).toBe(true)
                expect(DesktopConfigDirectoryHelper.writeBytesToFile(pPath, "{CORRUPT}".encodeToByteArray())).toBe(true)
                expect(store1.keys().contains(recoverKey)).toBe(true)
                expect(store1.keys().any { it.endsWith(".old") }).toBe(false)
                expect(store1.contains(recoverKey)).toBe(true)
                expect(store1.readValue(recoverKey)?.asString()).toEqual(specialExpected[recoverKey])
                expect(DesktopConfigDirectoryHelper.fileExists(bPath)).toBe(false)
                expect(DesktopConfigDirectoryHelper.fileExists(pPath)).toBe(true)
            }

            // Reopen fresh instance against disk
            val store2 = WindowsPreferenceStoreImpl(appName)
            try {
                expect(store2.readValue("count")?.asInt()).toEqual(42)
                expect(store2.readValue("enabled")?.asBoolean()).toEqual(true)
                expect(store2.readValue("orphan")?.asString()).toEqual("orphan-win")
                val expectedAllKeys = setOf("count", "enabled", "orphan") + specialKeys
                expect(store2.keys()).toEqual(expectedAllKeys)
                for ((k, expectedVal) in specialExpected) {
                    expect(store2.contains(k)).toBe(true)
                    expect(store2.readValue(k)?.asString()).toEqual(expectedVal)
                }
                val dirEntries2 = DesktopConfigDirectoryHelper.listDirectoryFiles(store2.configDirectory)
                expect(".preference_keys" in dirEntries2).toBe(false)
                expect(".user_dir_manifest" in dirEntries2).toBe(false)
            } finally {
                store2.dispose()
            }

            // Verify clear() removes all keys and any leftover legacy metadata files without recreating them
            DesktopConfigDirectoryHelper.writeBytesToFile("${store1.configDirectory}\\.preference_keys", "legacy".encodeToByteArray())
            DesktopConfigDirectoryHelper.writeBytesToFile("${store1.configDirectory}\\.user_dir_manifest", "legacy".encodeToByteArray())
            store1.clear()
            expect(store1.keys().isEmpty()).toBe(true)
            expect(DesktopConfigDirectoryHelper.fileExists("${store1.configDirectory}\\.preference_keys")).toBe(false)
            expect(DesktopConfigDirectoryHelper.fileExists("${store1.configDirectory}\\.user_dir_manifest")).toBe(false)
        } finally {
            store1.clear()
            store1.dispose()
        }

    }
}
