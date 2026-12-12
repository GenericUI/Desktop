package com.nexustools.genericui.swing

import com.nexustools.genericui.component.system.PreferenceChangeListener
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.system.WakeLockKind
import com.nexustools.genericui.util.db.DatabaseColumnSpec
import com.nexustools.genericui.util.db.DatabaseColumnType
import com.nexustools.genericui.util.db.DatabaseQuery
import com.nexustools.genericui.util.db.DatabaseRecord
import com.nexustools.genericui.util.db.DatabaseTableSchema
import com.nexustools.genericui.util.db.DatabaseValue
import com.nexustools.knode.codecs.BinaryPlist
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.GraphicsEnvironment
import java.io.File
import java.nio.file.Files

@JestSuite
val swingWave4ServicesAndWakeLockSuite: JestSuiteNode = jestSuite("SwingWave4ServicesAndWakeLockTest") {

    test("SwingScreenWakeLockNativeImpl acquire, kind switch, release, and dispose across OS profiles") {
        val origOs = System.getProperty("os.name")
        try {
            // 1. Current host OS profile
            val hostLock = SwingScreenWakeLockNativeImpl()
            expect(hostLock.isHeld).toBe(false)
            expect(hostLock.isDisposed).toBe(false)
            hostLock.acquire("Video Export", WakeLockKind.SCREEN_BRIGHT)
            expect(hostLock.isHeld).toBe(true)
            // Idempotent re-acquire of same kind
            hostLock.acquire("Video Export", WakeLockKind.SCREEN_BRIGHT)
            expect(hostLock.isHeld).toBe(true)
            // Switch kind triggers releaseInternalLocked + re-acquire
            hostLock.acquire("Background Sync", WakeLockKind.PARTIAL_CPU)
            expect(hostLock.isHeld).toBe(true)
            hostLock.release()
            expect(hostLock.isHeld).toBe(false)
            hostLock.release() // no-op when not held
            hostLock.dispose()
            expect(hostLock.isDisposed).toBe(true)
            hostLock.acquire("After Dispose", WakeLockKind.SCREEN_DIM)
            expect(hostLock.isHeld).toBe(false)
            hostLock.dispose()

            // 2. Windows profile
            System.setProperty("os.name", "Windows 11")
            val winLock = SwingScreenWakeLockNativeImpl()
            winLock.acquire("Win Bright", WakeLockKind.SCREEN_BRIGHT)
            expect(winLock.isHeld).toBe(true)
            winLock.acquire("Win Partial", WakeLockKind.PARTIAL_CPU)
            expect(winLock.isHeld).toBe(true)
            winLock.release()
            winLock.dispose()

            // 3. Linux profile
            System.setProperty("os.name", "Linux")
            val linuxLock = SwingScreenWakeLockNativeImpl()
            linuxLock.acquire("Linux Screen", WakeLockKind.SCREEN_DIM)
            expect(linuxLock.isHeld).toBe(true)
            linuxLock.release()
            linuxLock.dispose()

            // 4. macOS profile
            System.setProperty("os.name", "Mac OS X")
            val macLock = SwingScreenWakeLockNativeImpl()
            macLock.acquire("", WakeLockKind.SCREEN_BRIGHT)
            expect(macLock.isHeld).toBe(true)
            macLock.acquire("Mac CPU", WakeLockKind.PARTIAL_CPU)
            macLock.release()
            macLock.dispose()
        } finally {
            if (origOs != null) System.setProperty("os.name", origOs)
        }
    }

    test("SwingPermissionManagerImpl and SwingSystemTrayImpl headless/unsupported branches") {
        val perms = SwingPermissionManagerImpl()
        try {
            expect(perms.checkPermission(PermissionId.STORAGE_READ)).toEqual(PermissionStatus.GRANTED)
            expect(perms.checkPermission(PermissionId.STORAGE_WRITE)).toEqual(PermissionStatus.GRANTED)
            val trayStatus = perms.checkPermission(PermissionId.SYSTEM_TRAY)
            expect(trayStatus == PermissionStatus.GRANTED || trayStatus == PermissionStatus.NOT_APPLICABLE).toBe(true)
            val notifStatus = perms.checkPermission(PermissionId("notifications"))
            expect(notifStatus == PermissionStatus.GRANTED || notifStatus == PermissionStatus.NOT_APPLICABLE).toBe(true)

            if (GraphicsEnvironment.isHeadless()) {
                expect(perms.checkPermission(PermissionId("camera"))).toEqual(PermissionStatus.NOT_APPLICABLE)
                var reqResult: PermissionStatus? = null
                perms.requestPermission(PermissionId("microphone")) { reqResult = it }
                expect(reqResult).toEqual(PermissionStatus.NOT_APPLICABLE)
            } else {
                expect(perms.checkPermission(PermissionId("camera"))).toEqual(PermissionStatus.PROMPT_REQUIRED)
            }

            perms.runtimePermissionHandler = { _, cb -> cb(PermissionStatus.DENIED) }
            var deniedOut: PermissionStatus? = null
            perms.requestPermission(PermissionId("location")) { deniedOut = it }
            expect(deniedOut).toEqual(PermissionStatus.DENIED)
            expect(perms.checkPermission(PermissionId("location"))).toEqual(PermissionStatus.DENIED)

            var unsupported = false
            try {
                perms.checkPermission(PermissionId("nfc_unsupported"))
            } catch (_: UnsupportedBackendCapabilityException) {
                unsupported = true
            }
            expect(unsupported).toBe(true)
        } finally {
            perms.dispose()
            expect(perms.isDisposed).toBe(true)
        }

        val tray = SwingSystemTrayImpl()
        try {
            tray.setMacosIcon("tray_mac.png")
            if (!tray.isSupported) {
                var throwsCount = 0
                try { tray.setIcon("icon.png") } catch (_: SystemTrayUnsupportedException) { throwsCount++ }
                try { tray.setTooltip("Tip") } catch (_: SystemTrayUnsupportedException) { throwsCount++ }
                try { tray.setBadgeText("3") } catch (_: SystemTrayUnsupportedException) { throwsCount++ }
                try { tray.setContextMenu(null) } catch (_: SystemTrayUnsupportedException) { throwsCount++ }
                try { tray.setOnTrayIconClicked {} } catch (_: SystemTrayUnsupportedException) { throwsCount++ }
                expect(throwsCount).toBe(5)
            } else {
                tray.setTooltip("W4 Tray")
                tray.setBadgeText("2")
                tray.setOnTrayIconClicked {}
                expect(SwingSystemTrayImpl.currentPrimaryTrayIcon() != null).toBe(true)
            }
            expect(SwingSystemTrayImpl.hasActiveTray()).toBe(true)
        } finally {
            SwingSystemTrayImpl.disposeAll()
        }
    }

    test("SwingPreferenceStoreImpl macOS legacy migration, listener removal, and SwingDatabaseNativeImpl reopened schema lookup") {
        val prefDir = Files.createTempDirectory("w4_swing_pref_legacy").toFile()
        val dbDir = Files.createTempDirectory("w4_swing_db_reopen").toFile()
        try {
            // Seed legacy macOS preferences.plist containing both "preferences" self-key and "theme"
            val legacyMap = BinaryValue.ofMap(
                mapOf(
                    "preferences" to BinaryValue.ofString("legacySelf"),
                    "theme" to BinaryValue.ofString("dark")
                )
            )
            File(prefDir, "preferences.plist").writeBytes(BinaryPlist.encodeValue(legacyMap))

            val macStore = SwingPreferenceStoreImpl(
                appName = "W4LegacyMac",
                customDirectory = prefDir,
                osNameOverride = "Mac OS X"
            )
            try {
                val keys = macStore.keys()
                expect("theme" in keys).toBe(true)
                expect("preferences" in keys).toBe(true)
                expect(macStore.readValue("theme")?.asString()).toBe("dark")
                expect(macStore.readValue("preferences")?.asString()).toBe("legacySelf")

                var listenerCalls = 0
                val listener = PreferenceChangeListener { _, _, _ -> listenerCalls++ }
                macStore.addChangeListener(listener)
                macStore.writeValue("k1", BinaryValue.ofInt(10))
                expect(listenerCalls).toBe(1)
                macStore.removeChangeListener(listener)
                macStore.writeValue("k1", BinaryValue.ofInt(20))
                expect(listenerCalls).toBe(1)
                expect(macStore.flush()).toBe(true)
            } finally {
                macStore.dispose()
            }

            // SwingDatabaseNativeImpl reopened file-backed DB exercises loadExistingSqliteColumns + readResultSetRecords
            val dbFile = File(dbDir, "w4_reopen.sqlite")
            val db1 = SwingDatabaseNativeImpl(databaseName = "W4ReopenDb", filePath = dbFile.absolutePath, version = 2)
            try {
                val schema = DatabaseTableSchema(
                    tableName = "metrics",
                    primaryKeyColumn = "key",
                    columns = listOf(
                        DatabaseColumnSpec("key", DatabaseColumnType.STRING, primaryKey = true, nullable = false),
                        DatabaseColumnSpec("score", DatabaseColumnType.FLOAT64, nullable = true),
                        DatabaseColumnSpec("count", DatabaseColumnType.INT64, nullable = true),
                        DatabaseColumnSpec("flag", DatabaseColumnType.BOOLEAN, nullable = true),
                        DatabaseColumnSpec("raw", DatabaseColumnType.BLOB, nullable = true)
                    )
                )
                expect(db1.defineTable(schema)).toBe(true)
                expect(
                    db1.putRecord(
                        "metrics",
                        DatabaseRecord(
                            key = "m1",
                            values = mapOf(
                                "key" to DatabaseValue.of("m1"),
                                "score" to DatabaseValue.of(98.5),
                                "count" to DatabaseValue.of(42L),
                                "flag" to DatabaseValue.of(true),
                                "raw" to DatabaseValue.of(byteArrayOf(7, 8))
                            )
                        )
                    )
                ).toBe(true)
            } finally {
                db1.dispose()
            }

            val db2 = SwingDatabaseNativeImpl(databaseName = "W4ReopenDb", filePath = dbFile.absolutePath, version = 2)
            try {
                // Query WITHOUT defineTable so knownTableColumns is empty and loadExistingSqliteColumns runs
                val rows = db2.query(DatabaseQuery("metrics", selectedColumns = listOf("key", "score", "count")))
                expect(rows.size).toBe(1)
                expect(rows[0].key).toBe("m1")
                expect(rows[0]["score"]?.doubleValue).toBe(98.5)
                expect(rows[0]["count"]?.longValue).toBe(42L)
            } finally {
                db2.dispose()
            }
        } finally {
            prefDir.deleteRecursively()
            dbDir.deleteRecursively()
        }
    }
}
