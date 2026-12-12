package com.nexustools.genericui.swing

import com.nexustools.genericui.component.system.PreferenceChangeListener
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.genericui.component.system.PreferenceStore
import com.nexustools.knode.codecs.BinaryJson
import com.nexustools.knode.codecs.BinaryPlist
import com.nexustools.genericui.util.UserDirectory
import java.io.File
import java.nio.file.Files
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private data class AudioRoutingConfig(
    val outputDevice: String,
    val sampleRateHz: Int,
    val bufferFrames: Int,
    val exclusiveMode: Boolean,
    val channelGains: List<Double>
)

@JestSuite
val swingPreferenceStoreSuite: JestSuiteNode = jestSuite("SwingPreferenceStoreTest") {

    it("SwingPreferenceStoreImpl writes per-key binary files and reconstructs arbitrary Kotlin data classes") {

        val tempDir = Files.createTempDirectory("genericui_swing_prefs_test").toFile()
        val uniqueApp = "SampleDesktopApp_${System.nanoTime()}"
        val defaultHostAppDir = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(uniqueApp)
        try {
            val impl = SwingPreferenceStoreImpl(appName = uniqueApp, customDirectory = tempDir)
            val store = PreferenceStore(appName = uniqueApp, factory = SwingNativeFactory())

            val config = AudioRoutingConfig(
                outputDevice = "WASAPI Low-Latency Output",
                sampleRateHz = 48000,
                bufferFrames = 256,
                exclusiveMode = true,
                channelGains = listOf(1.0, 1.0, 0.85, 0.85)
            )

            impl.writeValue("audio_routing", BinaryObjectCodec.toValue(config))
            val keyFile = impl.fileForKey("audio_routing")
            expect(keyFile.exists()).toBe(true)
            if (impl.isMacOsHost) {
                expect(keyFile.name.endsWith(".plist")).toBe(true)
                expect(BinaryPlist.isBinaryPlist(keyFile.readBytes())).toBe(true)
            } else {
                expect(keyFile.name.endsWith(".bson")).toBe(true)
                expect(keyFile.readBytes()[0]).toEqual(BinaryJson.TYPE_OBJECT)
            }

            // Verify PreferenceStore facade + SwingNativeFactory end-to-end persistence
            store.put("routing_facade", config)
            expect(store.get<AudioRoutingConfig>("routing_facade")).toEqual(config)

            // Re-open from the same directory to verify disk persistence and reflection reconstruction
            val reopenedImpl = SwingPreferenceStoreImpl(appName = uniqueApp, customDirectory = tempDir)
            val elem = reopenedImpl.readValue("audio_routing")
            val restored = BinaryObjectCodec.fromValue(elem, AudioRoutingConfig::class)
            expect(restored).toEqual(config)
            expect(reopenedImpl.keys().contains("audio_routing")).toBe(true)

            reopenedImpl.remove("audio_routing")
            expect(keyFile.exists()).toBe(false)
            reopenedImpl.dispose()
            impl.dispose()
            store.clear()
            store.dispose()
        } finally {
            tempDir.deleteRecursively()
            defaultHostAppDir.deleteRecursively()
        }

    }


    it("detects all 3 OS profiles, defaults unrecognized OSes to Linux XDG, and resolves host config directories") {

        val tempRoot = Files.createTempDirectory("genericui_os_profiles").toFile()
        try {
            val winAppData = File(tempRoot, "win_appdata").apply { mkdirs() }
            val winUserProfile = File(tempRoot, "win_profile").apply { mkdirs() }
            val xdgDir = File(tempRoot, "xdg_config").apply { mkdirs() }
            val homeDir = File(tempRoot, "unix_home").apply { mkdirs() }
            val fallbackHome = File(tempRoot, "fallback_home").apply { mkdirs() }

            // 1. Windows 11 profile
            val winResolvedFromAppData = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(
                appName = "Studio:App/1",
                osNameOverride = "Windows 11",
                envProvider = { key -> if (key == "APPDATA") winAppData.absolutePath else null },
                userHomeProvider = { fallbackHome.absolutePath }
            )
            expect(winResolvedFromAppData.absolutePath).toEqual(File(winAppData, "Studio_App_1").absolutePath)

            val winResolvedFromUserProfile = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(
                appName = "StudioApp",
                osNameOverride = "Windows 10",
                envProvider = { key -> if (key == "USERPROFILE") winUserProfile.absolutePath else null },
                userHomeProvider = { fallbackHome.absolutePath }
            )
            expect(winResolvedFromUserProfile.absolutePath).toEqual(File(File(winUserProfile, "AppData/Roaming"), "StudioApp").absolutePath)

            val winStore = SwingPreferenceStoreImpl(
                appName = "StudioApp",
                osNameOverride = "Windows 11",
                envProvider = { key -> if (key == "APPDATA") winAppData.absolutePath else null },
                userHomeProvider = { fallbackHome.absolutePath }
            )
            try {
                expect(winStore.isWindowsHost).toBe(true)
                expect(winStore.isMacOsHost).toBe(false)
                expect(winStore.useBinaryPlist).toBe(false)
                expect(winStore.fileExtension).toEqual(".bson")
                expect(winStore.storageDirectory.absolutePath).toEqual(File(winAppData, "StudioApp").absolutePath)

                winStore.writeValue("theme", BinaryValue.ofString("dark"))
                expect(File(winStore.storageDirectory, "theme.bson").isFile).toBe(true)
                expect(BinaryJson.isBinaryJson(File(winStore.storageDirectory, "theme.bson").readBytes())).toBe(true)
                expect(File(winStore.storageDirectory, ".preference_keys").exists()).toBe(false)
                expect(File(winStore.storageDirectory, ".user_dir_manifest").exists()).toBe(false)
            } finally {
                winStore.dispose()
            }

            // 2. macOS profile ("Mac OS X" and "Darwin" - ensure Darwin is never misdetected as Windows)
            val macResolvedXdg = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(
                appName = "/Mac:Studio/",
                osNameOverride = "Mac OS X",
                envProvider = { key -> if (key == "XDG_CONFIG_HOME") xdgDir.absolutePath else null },
                userHomeProvider = { fallbackHome.absolutePath }
            )
            expect(macResolvedXdg.absolutePath).toEqual(File(xdgDir, "Mac_Studio").absolutePath)

            val darwinResolvedHome = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(
                appName = "DarwinApp",
                osNameOverride = "Darwin",
                envProvider = { key -> if (key == "HOME") homeDir.absolutePath else null },
                userHomeProvider = { fallbackHome.absolutePath }
            )
            expect(darwinResolvedHome.absolutePath).toEqual(File(File(homeDir, ".config"), "DarwinApp").absolutePath)

            val macStore = SwingPreferenceStoreImpl(
                appName = "DarwinApp",
                osNameOverride = "Mac OS X",
                envProvider = { key -> if (key == "HOME") homeDir.absolutePath else null },
                userHomeProvider = { fallbackHome.absolutePath }
            )
            try {
                expect(macStore.isWindowsHost).toBe(false)
                expect(macStore.isMacOsHost).toBe(true)
                expect(macStore.useBinaryPlist).toBe(true)
                expect(macStore.fileExtension).toEqual(".plist")
                expect(macStore.storageDirectory.absolutePath).toEqual(File(File(homeDir, ".config"), "DarwinApp").absolutePath)

                macStore.writeValue("theme", BinaryValue.ofString("dark"))
                val plistFile = File(macStore.storageDirectory, "theme.plist")
                expect(plistFile.isFile).toBe(true)
                expect(BinaryPlist.isBinaryPlist(plistFile.readBytes())).toBe(true)
                expect(File(macStore.storageDirectory, ".preference_keys").exists()).toBe(false)
                expect(File(macStore.storageDirectory, ".user_dir_manifest").exists()).toBe(false)
            } finally {
                macStore.dispose()
            }

            // Also verify "Darwin" osNameOverride produces MACOS store profile
            val darwinStore = SwingPreferenceStoreImpl(
                appName = "DarwinProbe",
                customDirectory = File(tempRoot, "darwin_custom"),
                osNameOverride = "Darwin"
            )
            try {
                expect(darwinStore.isMacOsHost).toBe(true)
                expect(darwinStore.isWindowsHost).toBe(false)
                expect(darwinStore.fileExtension).toEqual(".plist")
                expect(File(darwinStore.storageDirectory, ".preference_keys").exists()).toBe(false)
                expect(File(darwinStore.storageDirectory, ".user_dir_manifest").exists()).toBe(false)
            } finally {
                darwinStore.dispose()
            }

            // 3. Linux and unrecognized OSes ("FreeBSD", "Solaris", "") -> default to Linux XDG method
            for (osName in listOf("Linux", "FreeBSD", "Solaris", "")) {
                val safeTag = if (osName.isEmpty()) "BlankOs" else osName
                val resolvedXdg = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(
                    appName = "UnixApp_$safeTag",
                    osNameOverride = osName,
                    envProvider = { key -> if (key == "XDG_CONFIG_HOME") xdgDir.absolutePath else null },
                    userHomeProvider = { fallbackHome.absolutePath }
                )
                expect(resolvedXdg.absolutePath).toEqual(File(xdgDir, "UnixApp_$safeTag").absolutePath)

                val resolvedFallbackHome = SwingPreferenceStoreImpl.resolveHostAppConfigDirectory(
                    appName = "UnixApp_$safeTag",
                    osNameOverride = osName,
                    envProvider = { null },
                    userHomeProvider = { fallbackHome.absolutePath }
                )
                expect(resolvedFallbackHome.absolutePath).toEqual(File(File(fallbackHome, ".config"), "UnixApp_$safeTag").absolutePath)

                val unixStore = SwingPreferenceStoreImpl(
                    appName = "UnixApp_$safeTag",
                    osNameOverride = osName,
                    envProvider = { key -> if (key == "XDG_CONFIG_HOME") xdgDir.absolutePath else null },
                    userHomeProvider = { fallbackHome.absolutePath }
                )
                try {
                    expect(unixStore.isWindowsHost).toBe(false)
                    expect(unixStore.isMacOsHost).toBe(false)
                    expect(unixStore.useBinaryPlist).toBe(false)
                    expect(unixStore.fileExtension).toEqual(".bson")

                    unixStore.writeValue("mode", BinaryValue.ofString("xdg-$safeTag"))
                    val bsonFile = File(unixStore.storageDirectory, "mode.bson")
                    expect(bsonFile.isFile).toBe(true)
                    expect(BinaryJson.isBinaryJson(bsonFile.readBytes())).toBe(true)
                    expect(File(unixStore.storageDirectory, ".preference_keys").exists()).toBe(false)
                    expect(File(unixStore.storageDirectory, ".user_dir_manifest").exists()).toBe(false)
                } finally {
                    unixStore.dispose()
                }
            }

            // Verify SwingUserDirectoryNativeImpl delegates sanitizeName & resolveHostAppConfigDirectory cleanly
            expect(SwingUserDirectoryNativeImpl.sanitizeName("My/App:Name")).toEqual(SwingPreferenceStoreImpl.sanitizeName("My/App:Name"))
            expect(SwingUserDirectoryNativeImpl.resolveHostAppConfigDirectory("DelegatedApp").absolutePath).toEqual(SwingPreferenceStoreImpl.resolveHostAppConfigDirectory("DelegatedApp").absolutePath)
            val cacheDir = SwingUserDirectoryNativeImpl.resolveHostAppCacheDirectory("DelegatedApp")
            expect(cacheDir.name == "Cache" || cacheDir.name == "DelegatedApp").toBe(true)
        } finally {
            tempRoot.deleteRecursively()
        }

    }


    it("interoperates 1 to 1 with native Windows, Linux XDG, and Apple macOS preference stores") {

        val tempRoot = Files.createTempDirectory("genericui_native_interop").toFile()
        try {
            // 1. Native Windows / Linux BSON readdir + bijective stem interoperability (no .preference_keys)
            for (osProfile in listOf("Windows 11", "Linux", "FreeBSD")) {
                val dir = File(tempRoot, "bson_${osProfile.replace(" ", "_")}").apply { mkdirs() }
                // Simulate native WindowsPreferenceStoreImpl / LinuxXdgPreferenceStoreImpl files on disk
                File(dir, "theme.bson").writeBytes(BinaryJson.encodeValue(BinaryValue.ofString("dark")))
                File(dir, "window%3Apos.bson").writeBytes(BinaryJson.encodeValue(BinaryValue.ofInt(1080)))
                File(dir, "unindexed.bson").writeBytes(BinaryJson.encodeValue(BinaryValue.ofBoolean(true)))
                File(dir, "legacy_colon.bson").writeBytes(BinaryJson.encodeValue(BinaryValue.ofString("legacy-ok")))

                val swingStore = SwingPreferenceStoreImpl(
                    appName = "NativeInteropBson",
                    customDirectory = dir,
                    osNameOverride = osProfile
                )
                try {
                    expect(swingStore.readValue("theme")?.asString()).toEqual("dark")
                    expect(swingStore.readValue("window:pos")?.asInt()).toEqual(1080)
                    expect(swingStore.readValue("unindexed")?.asBoolean()).toEqual(true)
                    expect(swingStore.keys()).toEqual(setOf("legacy_colon", "theme", "unindexed", "window:pos"))
                    expect(swingStore.contains("deleted_missing")).toBe(false)

                    // Legacy unencoded file fallback on read/contains/remove without emitting .preference_keys
                    expect(swingStore.contains("legacy:colon")).toBe(true)
                    expect(swingStore.readValue("legacy:colon")?.asString()).toEqual("legacy-ok")
                    swingStore.remove("legacy:colon")
                    expect(File(dir, "legacy_colon.bson").exists()).toBe(false)
                    expect(swingStore.contains("legacy:colon")).toBe(false)

                    swingStore.writeValue("fps_cap", BinaryValue.ofInt(144))
                    val fpsBytes = File(dir, "fps_cap.bson").readBytes()
                    expect(BinaryJson.decodeValueOrNull(fpsBytes)?.asInt()).toEqual(144)
                    expect(swingStore.keys()).toEqual(setOf("fps_cap", "theme", "unindexed", "window:pos"))

                    swingStore.remove("theme")
                    expect(swingStore.keys()).toEqual(setOf("fps_cap", "unindexed", "window:pos"))
                    expect(File(dir, ".preference_keys").exists()).toBe(false)
                    expect(File(dir, ".user_dir_manifest").exists()).toBe(false)
                } finally {
                    swingStore.dispose()
                }
            }

            // 2. Native Apple macOS per-key bplist00 + legacy monolithic bundle migration
            val macPerKeyDir = File(tempRoot, "mac_per_key").apply { mkdirs() }
            File(macPerKeyDir, "sidebar_width.plist").writeBytes(BinaryPlist.encodeValue(BinaryValue.ofInt(260)))
            val macPerKeyStore = SwingPreferenceStoreImpl(
                appName = "MacInterop",
                customDirectory = macPerKeyDir,
                osNameOverride = "Mac OS X"
            )
            try {
                expect(macPerKeyStore.readValue("sidebar_width")?.asInt()).toEqual(260)
                macPerKeyStore.writeValue("zoom_level", BinaryValue.ofDouble(1.25))
                val zoomBytes = File(macPerKeyDir, "zoom_level.plist").readBytes()
                expect(BinaryPlist.isBinaryPlist(zoomBytes)).toBe(true)
                expect(BinaryPlist.decodeValueOrNull(zoomBytes)?.asDouble()).toEqual(1.25)
                expect(File(macPerKeyDir, ".preference_keys").exists()).toBe(false)
                expect(File(macPerKeyDir, ".user_dir_manifest").exists()).toBe(false)
            } finally {
                macPerKeyStore.dispose()
            }

            // Legacy monolithic preferences.plist + settings.plist migration
            val macLegacyDir = File(tempRoot, "mac_legacy").apply { mkdirs() }
            val legacyPrefsPayload = BinaryValue.ofMap(
                mapOf(
                    "theme" to BinaryValue.ofString("solarized"),
                    "font_size" to BinaryValue.ofInt(15),
                    "skip_null" to BinaryValue.Null
                )
            )
            val legacySettingsPayload = BinaryValue.ofObject(
                mapOf(
                    "theme" to BinaryValue.ofString("should_not_overwrite"),
                    "tab:width" to BinaryValue.ofInt(4)
                )
            )
            File(macLegacyDir, "preferences.plist").writeBytes(BinaryPlist.encodeValue(legacyPrefsPayload))
            File(macLegacyDir, "settings.plist").writeBytes(BinaryPlist.encodeValue(legacySettingsPayload))

            val migratedMacStore = SwingPreferenceStoreImpl(
                appName = "MacLegacyMigration",
                customDirectory = macLegacyDir,
                osNameOverride = "Mac OS X"
            )
            try {
                expect(File(macLegacyDir, "preferences.plist").exists()).toBe(false)
                expect(File(macLegacyDir, "settings.plist").exists()).toBe(false)
                expect(migratedMacStore.readValue("theme")?.asString()).toEqual("solarized")
                expect(migratedMacStore.readValue("font_size")?.asInt()).toEqual(15)
                expect(migratedMacStore.readValue("tab:width")?.asInt()).toEqual(4)
                expect(migratedMacStore.contains("skip_null")).toBe(false)
                expect(File(macLegacyDir, "theme.plist").isFile).toBe(true)
                expect(File(macLegacyDir, "font_size.plist").isFile).toBe(true)
                expect(File(macLegacyDir, "tab%3Awidth.plist").isFile).toBe(true)
                expect(migratedMacStore.keys()).toEqual(setOf("font_size", "tab:width", "theme"))
                expect(File(macLegacyDir, ".preference_keys").exists()).toBe(false)
                expect(File(macLegacyDir, ".user_dir_manifest").exists()).toBe(false)
            } finally {
                migratedMacStore.dispose()
            }

            // Cross-format read fallback: .plist on Windows/Linux and .bson on macOS
            val crossBsonDir = File(tempRoot, "cross_to_bson").apply { mkdirs() }
            File(crossBsonDir, "from_mac.plist").writeBytes(BinaryPlist.encodeValue(BinaryValue.ofString("mac-origin")))
            File(crossBsonDir, "from_mac_backup.plist.old").writeBytes(BinaryPlist.encodeValue(BinaryValue.ofInt(99)))
            val crossWinStore = SwingPreferenceStoreImpl(
                appName = "CrossWin",
                customDirectory = crossBsonDir,
                osNameOverride = "Windows 11"
            )
            try {
                expect(crossWinStore.keys().contains("from_mac")).toBe(true)
                expect(crossWinStore.keys().contains("from_mac_backup")).toBe(true)
                expect(crossWinStore.keys().any { it.endsWith(".old") }).toBe(false)
                expect(crossWinStore.contains("from_mac")).toBe(true)
                expect(crossWinStore.contains("from_mac_backup")).toBe(true)
                expect(crossWinStore.readValue("from_mac")?.asString()).toEqual("mac-origin")
                expect(crossWinStore.readValue("from_mac_backup")?.asInt()).toEqual(99)
                expect(File(crossBsonDir, "from_mac_backup.plist.old").exists()).toBe(false)
                expect(File(crossBsonDir, "from_mac_backup.plist").isFile).toBe(true)

                crossWinStore.remove("from_mac")
                expect(File(crossBsonDir, "from_mac.plist").exists()).toBe(false)
                expect(crossWinStore.contains("from_mac")).toBe(false)
            } finally {
                crossWinStore.dispose()
            }

            val crossMacDir = File(tempRoot, "cross_to_mac").apply { mkdirs() }
            File(crossMacDir, "from_linux.bson").writeBytes(BinaryJson.encodeValue(BinaryValue.ofString("linux-origin")))
            val crossMacStore = SwingPreferenceStoreImpl(
                appName = "CrossMac",
                customDirectory = crossMacDir,
                osNameOverride = "Mac OS X"
            )
            try {
                expect(crossMacStore.keys().contains("from_linux")).toBe(true)
                expect(crossMacStore.contains("from_linux")).toBe(true)
                expect(crossMacStore.readValue("from_linux")?.asString()).toEqual("linux-origin")
            } finally {
                crossMacStore.dispose()
            }
        } finally {
            tempRoot.deleteRecursively()
        }

    }


    it("atomic old backup and corruption recovery work across Windows, Linux, FreeBSD, and macOS") {

        val tempRoot = Files.createTempDirectory("genericui_old_recovery").toFile()
        try {
            for (osProfile in listOf("Windows 11", "Linux", "FreeBSD", "Mac OS X")) {
                val dir = File(tempRoot, osProfile.replace(" ", "_")).apply { mkdirs() }
                val store = SwingPreferenceStoreImpl(
                    appName = "RecoveryTest_$osProfile",
                    customDirectory = dir,
                    osNameOverride = osProfile
                )
                try {
                    // Clean writes leave zero .old files
                    store.writeValue("theme", BinaryValue.ofString("dark"))
                    store.writeValue("count", BinaryValue.ofInt(42))
                    store.writeValue("theme", BinaryValue.ofString("midnight"))
                    expect(store.readValue("theme")?.asString()).toEqual("midnight")
                    expect(dir.listFiles().orEmpty().any { it.name.endsWith(".old") }).toBe(false)

                    val primaryFile = store.fileForKey("theme")
                    val backupFile = store.backupFileForKey("theme")
                    val validBytes = primaryFile.readBytes()

                    // Corrupt primary while .old holds valid previous bytes -> recover + restore primary + delete .old
                    backupFile.writeBytes(validBytes)
                    primaryFile.writeBytes("{CORRUPT}".encodeToByteArray())
                    expect(store.contains("theme")).toBe(true)
                    expect(store.readValue("theme")?.asString()).toEqual("midnight")
                    expect(backupFile.exists()).toBe(false)
                    expect(primaryFile.isFile).toBe(true)
                    if (store.useBinaryPlist) {
                        expect(BinaryPlist.decodeValueOrNull(primaryFile.readBytes())).toBeNotNull()
                    } else {
                        expect(BinaryJson.decodeValueOrNull(primaryFile.readBytes())).toBeNotNull()
                    }

                    // Corrupt primary when .old is valid and a new write arrives -> preserve valid .old until new write verifies
                    backupFile.writeBytes(validBytes)
                    primaryFile.writeBytes("{CORRUPT}".encodeToByteArray())
                    store.writeValue("theme", BinaryValue.ofString("daylight"))
                    expect(store.readValue("theme")?.asString()).toEqual("daylight")
                    expect(backupFile.exists()).toBe(false)

                    // Corrupt primary with NO .old -> must NOT pretend key exists
                    primaryFile.writeBytes("{CORRUPT}".encodeToByteArray())
                    expect(store.contains("theme")).toBe(false)
                    expect(store.readValue("theme")).toBeNull()
                    expect(store.keys().contains("theme")).toBe(false)

                    // Orphaned .old without primary -> appears in keys() without .old, contains() = true, readElement() restores
                    val orphanBytes = if (store.useBinaryPlist) {
                        BinaryPlist.encodeValue(BinaryValue.ofString("orphan-restored"))
                    } else {
                        BinaryJson.encodeValue(BinaryValue.ofString("orphan-restored"))
                    }
                    val orphanPrimary = store.fileForKey("orphan")
                    val orphanBackup = store.backupFileForKey("orphan")
                    expect(orphanPrimary.exists()).toBe(false)
                    orphanBackup.writeBytes(orphanBytes)

                    expect(store.keys().contains("orphan")).toBe(true)
                    expect(store.keys().any { it.endsWith(".old") }).toBe(false)
                    expect(store.contains("orphan")).toBe(true)
                    expect(store.readValue("orphan")?.asString()).toEqual("orphan-restored")
                    expect(orphanPrimary.isFile).toBe(true)
                    expect(orphanBackup.exists()).toBe(false)

                    // Removing key deletes both primary and .old; writing Null also removes
                    orphanBackup.writeBytes(orphanBytes)
                    store.remove("orphan")
                    expect(orphanPrimary.exists()).toBe(false)
                    expect(orphanBackup.exists()).toBe(false)
                    expect(store.contains("orphan")).toBe(false)

                    store.writeValue("count", BinaryValue.Null)
                    expect(store.fileForKey("count").exists()).toBe(false)
                    expect(store.contains("count")).toBe(false)

                    // clear() cleans everything including leftover .old files and legacy index/manifest dotfiles
                    store.backupFileForKey("stray").writeBytes(orphanBytes)
                    File(dir, ".preference_keys").writeText("legacy")
                    File(dir, ".user_dir_manifest").writeText("legacy")
                    store.writeValue("keep_before_clear", BinaryValue.ofBoolean(true))
                    store.clear()
                    expect(store.keys().isEmpty()).toBe(true)
                    expect(dir.listFiles().orEmpty().any {
                        it.name.endsWith(".bson") || it.name.endsWith(".plist") || it.name.endsWith(".old")
                    }).toBe(false)
                    expect(File(dir, ".preference_keys").exists()).toBe(false)
                    expect(File(dir, ".user_dir_manifest").exists()).toBe(false)
                } finally {
                    store.dispose()
                }
            }
        } finally {
            tempRoot.deleteRecursively()
        }

    }


    it("special character keys round-trip via readdir without preference_keys or user_dir_manifest across Windows, Linux, FreeBSD, and macOS") {

        val tempRoot = Files.createTempDirectory("genericui_special_keys").toFile()
        val specialKeys = listOf(
            "window:pos",
            "window/pos",
            "window_pos",
            ".hidden",
            "..",
            "100%done",
            "CON",
            "nul.cfg",
            "",
            "~",
            "café🎵"
        )
        try {
            for (osProfile in listOf("Windows 11", "Linux", "FreeBSD", "Mac OS X")) {
                val dir = File(tempRoot, osProfile.replace(" ", "_")).apply { mkdirs() }
                val expectedValues = LinkedHashMap<String, String>()
                val store = SwingPreferenceStoreImpl(
                    appName = "SpecialKeys_$osProfile",
                    customDirectory = dir,
                    osNameOverride = osProfile
                )
                try {
                    specialKeys.forEachIndexed { idx, key ->
                        val value = "val_${idx}_${key}_$osProfile"
                        expectedValues[key] = value
                        store.writeValue(key, BinaryValue.ofString(value))
                        val file = store.fileForKey(key)
                        expect(file.isFile).toBe(true)
                        expect(file.name.startsWith(".")).toBe(false)
                        expect(file.name).toEqual(UserDirectory.encodePreferenceKeyToFileName(key) + store.fileExtension)
                    }
                    expect(store.flush()).toBe(true)
                    expect(File(dir, ".preference_keys").exists()).toBe(false)
                    expect(File(dir, ".user_dir_manifest").exists()).toBe(false)
                } finally {
                    store.dispose()
                }

                // Reopen a brand new store instance and verify all keys are discovered purely via readdir
                val reopened = SwingPreferenceStoreImpl(
                    appName = "SpecialKeys_$osProfile",
                    customDirectory = dir,
                    osNameOverride = osProfile
                )
                try {
                    expect(reopened.keys()).toEqual(specialKeys.toSet())
                    for ((key, expected) in expectedValues) {
                        expect(reopened.contains(key)).toBe(true)
                        expect(reopened.readValue(key)?.asString()).toEqual(expected)
                    }

                    // Removing "window:pos" must not disturb "window/pos" or "window_pos"
                    reopened.remove("window:pos")
                    expect(reopened.fileForKey("window:pos").exists()).toBe(false)
                    expect(reopened.contains("window:pos")).toBe(false)
                    expect(reopened.readValue("window:pos")).toBeNull()
                    expect("window:pos" in reopened.keys()).toBe(false)
                    expect(reopened.contains("window/pos")).toBe(true)
                    expect(reopened.readValue("window/pos")?.asString()).toEqual(expectedValues["window/pos"])
                    expect(reopened.contains("window_pos")).toBe(true)
                    expect(reopened.readValue("window_pos")?.asString()).toEqual(expectedValues["window_pos"])

                    for (key in specialKeys) {
                        if (key == "window:pos") continue
                        reopened.remove(key)
                        expect(reopened.fileForKey(key).exists()).toBe(false)
                        expect(reopened.contains(key)).toBe(false)
                        expect(reopened.readValue(key)).toBeNull()
                    }
                    expect(reopened.keys().isEmpty()).toBe(true)
                    expect(File(dir, ".preference_keys").exists()).toBe(false)
                    expect(File(dir, ".user_dir_manifest").exists()).toBe(false)
                } finally {
                    reopened.dispose()
                }
            }
        } finally {
            tempRoot.deleteRecursively()
        }

    }


    it("WatchService detects external create, modify, and delete events while ignoring old and dotfiles") {

        val tempRoot = Files.createTempDirectory("genericui_watch_service").toFile()
        try {
            for (osProfile in listOf("Windows 11", "Mac OS X")) {
                val dir = File(tempRoot, osProfile.replace(" ", "_")).apply { mkdirs() }
                val store = SwingPreferenceStoreImpl(
                    appName = "WatchTest_$osProfile",
                    customDirectory = dir,
                    osNameOverride = osProfile
                )
                try {
                    val events = mutableListOf<Pair<String?, Any?>>()
                    val listener = PreferenceChangeListener { _, key, newValue ->
                        events.add(key to newValue)
                    }
                    store.addChangeListener(listener)

                    // Direct write & remove notifications
                    store.writeValue("direct", BinaryValue.ofInt(10))
                    store.remove("direct")
                    store.remove("never_existed")
                    expect(events).toEqual(listOf<Pair<String?, Any?>>("direct" to 10, "direct" to null))
                    events.clear()

                    // Drain any self-write WatchService events before testing external filesystem modifications
                    Thread.sleep(60)
                    store.pollWatchServiceEvents()
                    events.clear()

                    // External write of hidden dotfiles, .old backup, and real preference files (including encoded stems)
                    File(dir, ".hidden_state").writeText("ignored")
                    File(dir, ".preference_keys").writeText("ignored")
                    File(dir, ".user_dir_manifest").writeText("ignored")
                    val ext = store.fileExtension
                    val externalPayload = if (store.useBinaryPlist) {
                        BinaryPlist.encodeValue(BinaryValue.ofString("external-value"))
                    } else {
                        BinaryJson.encodeValue(BinaryValue.ofString("external-value"))
                    }
                    val encodedColonPayload = if (store.useBinaryPlist) {
                        BinaryPlist.encodeValue(BinaryValue.ofString("external-colon"))
                    } else {
                        BinaryJson.encodeValue(BinaryValue.ofString("external-colon"))
                    }
                    File(dir, "ignored_backup$ext.old").writeBytes(externalPayload)
                    val externalFile = File(dir, "external_key$ext")
                    externalFile.writeBytes(externalPayload)
                    val encodedColonFile = File(dir, "window%3Apos$ext")
                    encodedColonFile.writeBytes(encodedColonPayload)

                    val deadlineMs = System.currentTimeMillis() + 2500L
                    while (System.currentTimeMillis() < deadlineMs &&
                        (events.none { it.first == "external_key" && it.second == "external-value" } ||
                            events.none { it.first == "window:pos" && it.second == "external-colon" })
                    ) {
                        store.flush()
                        Thread.sleep(40)
                    }
                    expect(events.any { it.first == "external_key" && it.second == "external-value" }).toBe(true)
                    expect(events.any { it.first == "window:pos" && it.second == "external-colon" }).toBe(true)
                    expect(events.any { it.first?.startsWith(".") == true || it.first?.contains("ignored_backup") == true }).toBe(false)

                    events.clear()
                    expect(externalFile.delete()).toBe(true)
                    expect(encodedColonFile.delete()).toBe(true)
                    val deleteDeadlineMs = System.currentTimeMillis() + 2500L
                    while (System.currentTimeMillis() < deleteDeadlineMs &&
                        (events.none { it.first == "external_key" && it.second == null } ||
                            events.none { it.first == "window:pos" && it.second == null })
                    ) {
                        store.pollWatchServiceEvents()
                        Thread.sleep(40)
                    }
                    expect(events.any { it.first == "external_key" && it.second == null }).toBe(true)
                    expect(events.any { it.first == "window:pos" && it.second == null }).toBe(true)
                } finally {
                    store.dispose()
                }
            }
        } finally {
            tempRoot.deleteRecursively()
        }

    }
}
