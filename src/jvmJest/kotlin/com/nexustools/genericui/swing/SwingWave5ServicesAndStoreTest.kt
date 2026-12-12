package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.genericui.util.db.DatabaseColumnSpec
import com.nexustools.genericui.util.db.DatabaseColumnType
import com.nexustools.genericui.util.db.DatabaseQuery
import com.nexustools.genericui.util.db.DatabaseRecord
import com.nexustools.genericui.util.db.DatabaseTableSchema
import com.nexustools.genericui.util.db.DatabaseValue
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.File
import java.nio.file.Files
import javax.swing.JFrame

@JestSuite
val swingWave5ServicesAndStoreSuite: JestSuiteNode = jestSuite("SwingWave5ServicesAndStoreTest") {

    test("SwingPreferenceStoreImpl backup recovery, removal, WatchService poll, and disposal guards") {
        val dir = Files.createTempDirectory("w5_swing_pref").toFile()
        val store = SwingPreferenceStoreImpl(
            appName = "W5PrefApp",
            customDirectory = dir,
            osNameOverride = "Linux"
        )
        try {
            expect(store.usesNativeChangeListener).toBe(true)
            store.writeValue("alpha", BinaryValue.ofString("hello"))
            val backupBytes = store.fileForKey("alpha").readBytes()
            store.writeValue("alpha", BinaryValue.ofString("world"))
            expect(store.readValue("alpha")?.asString()).toBe("world")
            expect(store.contains("alpha")).toBe(true)

            // Corrupt primary file with intact .old backup -> recovery from .old backup
            val primary = store.fileForKey("alpha")
            store.backupFileForKey("alpha").writeBytes(backupBytes)
            primary.writeBytes(byteArrayOf(0x01, 0x02, 0x03))
            expect(store.readValue("alpha")?.asString()).toBe("hello")

            store.pollWatchServiceEvents()
            store.remove("alpha")
            expect(store.contains("alpha")).toBe(false)
        } finally {
            store.dispose()
            expect(store.readValue("alpha")).toBeNull()
            expect(store.contains("alpha")).toBe(false)
            expect(store.keys().isEmpty()).toBe(true)
            expect(store.flush()).toBe(false)
            dir.deleteRecursively()
        }
    }

    test("SwingDatabaseNativeImpl INT64, FLOAT64, BOOLEAN, BLOB, NULL, ALTER TABLE, and dropTable") {
        val dbDir = Files.createTempDirectory("w5_swing_db").toFile()
        val dbFile = File(dbDir, "w5.sqlite")
        val db = SwingDatabaseNativeImpl("W5Db", dbFile.absolutePath, 1)
        try {
            val schema = DatabaseTableSchema(
                tableName = "items",
                primaryKeyColumn = "id",
                columns = listOf(
                    DatabaseColumnSpec("id", DatabaseColumnType.INT64, primaryKey = true, nullable = false),
                    DatabaseColumnSpec("score", DatabaseColumnType.FLOAT64, nullable = true),
                    DatabaseColumnSpec("active", DatabaseColumnType.BOOLEAN, nullable = true),
                    DatabaseColumnSpec("payload", DatabaseColumnType.BLOB, nullable = true),
                    DatabaseColumnSpec("note", DatabaseColumnType.STRING, nullable = true)
                )
            )
            expect(db.defineTable(schema)).toBe(true)
            expect(
                db.putRecord(
                    "items",
                    DatabaseRecord(
                        key = "42",
                        values = mapOf(
                            "id" to DatabaseValue.of(42L),
                            "score" to DatabaseValue.of(9.5),
                            "active" to DatabaseValue.of(true),
                            "payload" to DatabaseValue.of(byteArrayOf(1, 2, 3, 4)),
                            "note" to DatabaseValue.Null
                        )
                    )
                )
            ).toBe(true)
            // Dynamic column expansion
            expect(
                db.putRecord(
                    "items",
                    DatabaseRecord(
                        key = "43",
                        values = mapOf(
                            "id" to DatabaseValue.of(43L),
                            "extra_col" to DatabaseValue.of("added")
                        )
                    )
                )
            ).toBe(true)

            val rows = db.query(DatabaseQuery(table = "items"))
            expect(rows.size).toBe(2)
            expect(db.count(DatabaseQuery(table = "items"))).toBe(2L)
            expect(db.tables().contains("items")).toBe(true)
            expect(db.deleteWhere(DatabaseQuery(table = "items")) >= 2).toBe(true)
            expect(db.dropTable("items")).toBe(true)
        } finally {
            db.dispose()
            dbDir.deleteRecursively()
        }
    }

    test("SwingAnimationNativeImpl window registration/disposal and SwingPermissionManagerImpl & SwingApplicationImpl helpers") {
        val frame = JFrame("W5AnimFrame")
        try {
            SwingAnimationNativeImpl.registerWindow(frame)
            SwingAnimationNativeImpl.registerWindow(frame)
            SwingAnimationNativeImpl.unregisterWindow(frame)
        } finally {
            frame.dispose()
        }

        val perms = SwingPermissionManagerImpl()
        try {
            perms.runtimePermissionHandler = { _, cb -> cb(PermissionStatus.GRANTED) }
            var res: PermissionStatus? = null
            perms.requestPermission(PermissionId("camera")) { res = it }
            expect(res).toEqual(PermissionStatus.GRANTED)
            // Cached granted check
            expect(perms.checkPermission(PermissionId("camera"))).toEqual(PermissionStatus.GRANTED)
        } finally {
            perms.dispose()
        }

        expect(SwingApplicationImpl.parseWindowsAppsUseLightThemeOutput("invalid")).toBeNull()
        expect(SwingApplicationImpl.parseWindowsAppsUseLightThemeOutput("AppsUseLightTheme REG_DWORD 0x0")).toEqual(ThemeMode.DARK)
        expect(SwingApplicationImpl.parseWindowsAppsUseLightThemeOutput("AppsUseLightTheme REG_DWORD 0x1")).toEqual(ThemeMode.LIGHT)
        expect(SwingApplicationImpl.parseKdeGlobalsTheme("ColorScheme=BreezeLight")).toEqual(ThemeMode.LIGHT)
    }
}
