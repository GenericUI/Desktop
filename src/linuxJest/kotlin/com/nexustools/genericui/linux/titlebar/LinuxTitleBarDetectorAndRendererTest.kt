@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux.titlebar

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.shell.MdiContainer
import com.nexustools.genericui.component.shell.MdiWindow
import com.nexustools.genericui.component.shell.MdiWindowState
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.codec.LibPngCodec
import com.nexustools.genericui.linux.LinuxGlibGioBindings
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.window.TitleBar
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class FakeWindowActions : LinuxTitleBarWindowActions {
    var closeCount = 0
    var minimizeCount = 0
    var maximizeCount = 0
    var menuCount = 0
    var keepAboveCount = 0
    var keepBelowCount = 0
    var allDesktopsCount = 0
    var shadeCount = 0
    var moveCount = 0
    var dblMaxCount = 0

    override fun onClose() { closeCount++ }
    override fun onMinimize() { minimizeCount++ }
    override fun onMaximizeOrRestore() { maximizeCount++ }
    override fun onShowWindowMenu(screenX: Int, screenY: Int) { menuCount++ }
    override fun onToggleKeepAbove() { keepAboveCount++ }
    override fun onToggleKeepBelow() { keepBelowCount++ }
    override fun onToggleAllDesktops() { allDesktopsCount++ }
    override fun onToggleShade() { shadeCount++ }
    override fun onStartSystemMove() { moveCount++ }
    override fun onDoubleClickMaximize() { dblMaxCount++ }
}
private class RecordingTitleBarCanvas : LinuxTitleBarCanvas {
    data class CircleCall(val cx: Float, val cy: Float, val radius: Float, val color: RgbaColor)
    data class LineCall(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val color: RgbaColor)
    data class TextCall(val text: String, val bounds: Rect, val color: RgbaColor, val centered: Boolean)
    data class ArgbBlitCall(val firstPixel: Int, val width: Int, val height: Int, val dstRect: Rect)

    var gradientTopRoundedCount = 0
    val circleFills = ArrayList<CircleCall>()
    val circleStrokes = ArrayList<CircleCall>()
    val lines = ArrayList<LineCall>()
    val drawnTexts = ArrayList<TextCall>()
    val argbBlits = ArrayList<ArgbBlitCall>()

    override fun save() {}
    override fun restore() {}
    override fun clipRect(rect: Rect) {}
    override fun fillRect(rect: Rect, color: RgbaColor) {}
    override fun fillTopRoundedRect(rect: Rect, topRadiusPx: Float, color: RgbaColor) {}
    override fun fillLinearGradientTopRounded(rect: Rect, topRadiusPx: Float, topColor: RgbaColor, bottomColor: RgbaColor) {
        gradientTopRoundedCount++
    }
    override fun fillRoundedRect(rect: Rect, radiusPx: Float, color: RgbaColor) {}
    override fun strokeRoundedRect(rect: Rect, radiusPx: Float, color: RgbaColor, strokeWidthPx: Float) {}
    override fun fillCircle(cx: Float, cy: Float, radius: Float, color: RgbaColor) {
        circleFills.add(CircleCall(cx, cy, radius, color))
    }
    override fun strokeCircle(cx: Float, cy: Float, radius: Float, color: RgbaColor, strokeWidthPx: Float) {
        circleStrokes.add(CircleCall(cx, cy, radius, color))
    }
    override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, color: RgbaColor, strokeWidthPx: Float) {
        lines.add(LineCall(x1, y1, x2, y2, color))
    }
    override fun drawText(text: String, bounds: Rect, color: RgbaColor, fontSizePx: Float, bold: Boolean, centered: Boolean) {
        drawnTexts.add(TextCall(text, bounds, color, centered))
    }
    override fun measureTextWidth(text: String, fontSizePx: Float, bold: Boolean): Int =
        text.length * 7
    override fun drawArgbPixels(pixels: IntArray, srcWidth: Int, srcHeight: Int, dstRect: Rect, opacity: Float) {
        argbBlits.add(ArgbBlitCall(pixels.firstOrNull() ?: 0, srcWidth, srcHeight, dstRect))
    }
}

@JestSuite
val linuxTitleBarDetectorAndRendererSuite: JestSuiteNode = jestSuite("LinuxTitleBarDetectorAndRendererTest") {
    afterEach {

        LinuxTitleBarProfileManager.setTestProfileOverride(null)

    }


    it("detectsAllElevenYaruVariantsLightDarkAndButtonLayouts") {

        val variants = listOf(
            "Yaru",
            "Yaru-purple",
            "Yaru-bark",
            "Yaru-sage",
            "Yaru-olive",
            "Yaru-viridian",
            "Yaru-prussianblue",
            "Yaru-blue",
            "Yaru-red",
            "Yaru-magenta",
            "Yaru-yellow"
        )
        val seenAccents = HashSet<RgbaColor>()
        for (variant in variants) {
            val lightProfile = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "ubuntu:GNOME",
                    ewmhWmName = "GNOME Shell",
                    gnomeGtkTheme = variant,
                    gnomeWmButtonLayout = ":minimize,maximize,close"
                )
            )
            expect(lightProfile.wmType).toEqual(LinuxWmType.MUTTER_YARU)
            expect(lightProfile.themeFamily).toEqual(LinuxTitleBarThemeFamily.YARU)
            expect(lightProfile.isReplicable).toBe(true)
            expect(lightProfile.fallbackReason).toBeNull()
            expect(lightProfile.palette.isDark).toBe(false)
            expect(lightProfile.metrics.buttonCircular).toBe(true)
            expect(lightProfile.leftButtons).toEqual(emptyList<LinuxTitleButtonKind>())
            expect(lightProfile.rightButtons).toEqual(listOf(
                    LinuxTitleButtonKind.MINIMIZE,
                    LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE,
                    LinuxTitleButtonKind.CLOSE
                ))
            seenAccents.add(lightProfile.palette.accentColor)

            val darkProfile = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "ubuntu:GNOME",
                    ewmhWmName = "GNOME Shell",
                    gnomeGtkTheme = "$variant-dark",
                    gnomeWmButtonLayout = "close,minimize,maximize:"
                )
            )
            expect(darkProfile.wmType).toEqual(LinuxWmType.MUTTER_YARU)
            expect(darkProfile.isReplicable).toBe(true)
            expect(darkProfile.palette.isDark).toBe(true)
            expect(darkProfile.palette.accentColor).toEqual(lightProfile.palette.accentColor)
            expect(darkProfile.leftButtons).toEqual(listOf(
                    LinuxTitleButtonKind.CLOSE,
                    LinuxTitleButtonKind.MINIMIZE,
                    LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE
                ))
            expect(darkProfile.rightButtons).toEqual(emptyList<LinuxTitleButtonKind>())
        }
        expect(seenAccents.size).toEqual(11)

    }


    it("detectsLibadwaitaNineGnomeAccentsAndPortalFallbacks") {

        val gnomeAccents = listOf("blue", "teal", "green", "yellow", "orange", "red", "pink", "purple", "slate")
        val seenAccents = HashSet<RgbaColor>()
        for (accent in gnomeAccents) {
            val profile = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "GNOME",
                    ewmhWmName = "GNOME Shell",
                    gnomeGtkTheme = "Adwaita",
                    gnomeColorScheme = "prefer-dark",
                    gnomeAccentColor = accent,
                    gnomeWmButtonLayout = ":close"
                )
            )
            expect(profile.wmType).toEqual(LinuxWmType.MUTTER_LIBADWAITA)
            expect(profile.themeFamily).toEqual(LinuxTitleBarThemeFamily.LIBADWAITA)
            expect(profile.isReplicable).toBe(true)
            expect(profile.palette.isDark).toBe(true)
            expect(profile.rightButtons).toEqual(listOf(LinuxTitleButtonKind.CLOSE))
            seenAccents.add(profile.palette.accentColor)
        }
        expect(seenAccents.size).toEqual(9)

        val customPortalAccent = RgbaColor(42, 180, 200)
        val portalProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "GNOME",
                ewmhWmName = "Mutter",
                portalColorScheme = 1,
                portalAccentColor = customPortalAccent
            )
        )
        expect(portalProfile.wmType).toEqual(LinuxWmType.MUTTER_LIBADWAITA)
        expect(portalProfile.isReplicable).toBe(true)
        expect(portalProfile.palette.isDark).toBe(true)
        expect(portalProfile.palette.accentColor).toEqual(customPortalAccent)

    }


    it("detectsKwinBreezeParsesAllButtonNamesBreezeRcAndKdeGlobals") {

        val kwinRc = """
            [org.kde.kdecoration2]
            library=org.kde.breeze
            theme=BreezeDark
            ButtonsOnLeft=MNSH_
            ButtonsOnRight=FBIAX
        """.trimIndent()
        val breezeRc = """
            [Windeco]
            ButtonSize=ButtonLarge
            DrawBackgroundGradient=true
            DrawBorderOnMaximizedWindows=true
            OutlineCloseButton=true
        """.trimIndent()
        val kdeGlobals = """
            [General]
            AccentColor=120,200,80
            ColorScheme=BreezeDark

            [Colors:Header]
            BackgroundNormal=44,48,54
            ForegroundNormal=245,246,247
            ForegroundInactive=140,145,150

            [Colors:Header][Inactive]
            BackgroundNormal=36,40,44
            ForegroundNormal=135,140,145
        """.trimIndent()

        val profile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = kwinRc,
                breezeRcContent = breezeRc,
                kdeGlobalsContent = kdeGlobals
            )
        )

        expect(profile.wmType).toEqual(LinuxWmType.KWIN_BREEZE)
        expect(profile.themeFamily).toEqual(LinuxTitleBarThemeFamily.BREEZE)
        expect(profile.isReplicable).toBe(true)
        expect(profile.fallbackReason).toBeNull()
        expect(profile.palette.isDark).toBe(true)
        expect(profile.palette.outlineCloseButton).toBe(true)
        expect(profile.metrics.drawMaximizedBorder).toBe(true)
        expect(profile.metrics.buttonWidthPx).toEqual(24)
        expect(profile.palette.accentColor).toEqual(RgbaColor(120, 200, 80))
        expect(profile.palette.activeTitleText).toEqual(RgbaColor(245, 246, 247))
        expect(profile.palette.inactiveTitleText).toEqual(RgbaColor(135, 140, 145))
        expect(profile.palette.activeBgBottom).not.toEqual(profile.palette.activeBgTop)

        expect(profile.leftButtons).toEqual(listOf(
                LinuxTitleButtonKind.MENU,
                LinuxTitleButtonKind.MENU,
                LinuxTitleButtonKind.ON_ALL_DESKTOPS,
                LinuxTitleButtonKind.CONTEXT_HELP,
                LinuxTitleButtonKind.SPACER
            ))
        expect(profile.rightButtons).toEqual(listOf(
                LinuxTitleButtonKind.KEEP_ABOVE,
                LinuxTitleButtonKind.KEEP_BELOW,
                LinuxTitleButtonKind.MINIMIZE,
                LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE,
                LinuxTitleButtonKind.CLOSE
            ))

        // Default KWin button layout when ButtonsOnLeft/ButtonsOnRight keys are absent, plus explicit empty left override
        val defaultButtons = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = "KDE", ewmhWmName = "KWin")
        )
        expect(defaultButtons.leftButtons).toEqual(listOf(LinuxTitleButtonKind.MENU))
        expect(defaultButtons.rightButtons).toEqual(listOf(LinuxTitleButtonKind.MINIMIZE, LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE, LinuxTitleButtonKind.CLOSE))

        val emptyLeft = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = "[org.kde.kdecoration2]\nButtonsOnLeft=\nButtonsOnRight=IX\n"
            )
        )
        expect(emptyLeft.leftButtons).toEqual(emptyList<LinuxTitleButtonKind>())
        expect(emptyLeft.rightButtons).toEqual(listOf(LinuxTitleButtonKind.MINIMIZE, LinuxTitleButtonKind.CLOSE))

    }


    it("detectsMuffinMintYTenAccentsAndRejectsCustomMetacity") {

        val accents = listOf("Aqua", "Blue", "Brown", "Grey", "Orange", "Pink", "Purple", "Red", "Sand", "Teal")
        val seenAccents = HashSet<RgbaColor>()
        for (accent in accents) {
            val light = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "X-Cinnamon",
                    ewmhWmName = "Mutter (Muffin)",
                    cinnamonWmTheme = "Mint-Y-$accent",
                    cinnamonWmButtonLayout = ":minimize,maximize,close"
                )
            )
            expect(light.wmType).toEqual(LinuxWmType.MUFFIN_MINT_Y)
            expect(light.themeFamily).toEqual(LinuxTitleBarThemeFamily.MINT_Y)
            expect(light.isReplicable).toBe(true)
            expect(light.palette.isDark).toBe(false)
            seenAccents.add(light.palette.accentColor)

            val dark = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "X-Cinnamon",
                    ewmhWmName = "Mutter (Muffin)",
                    cinnamonWmTheme = "Mint-Y-Dark-$accent"
                )
            )
            expect(dark.isReplicable).toBe(true)
            expect(dark.palette.isDark).toBe(true)
            expect(dark.palette.accentColor).toEqual(light.palette.accentColor)
        }
        expect(seenAccents.size).toEqual(10)

        val rejected = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "X-Cinnamon",
                ewmhWmName = "Mutter (Muffin)",
                cinnamonWmTheme = "Mint-X"
            )
        )
        expect(rejected.isReplicable).toBe(false)
        expect(rejected.themeFamily).toEqual(LinuxTitleBarThemeFamily.NONE)
        expect(rejected.fallbackReason).toBeNotNull()

    }


    it("detectsXfwm4DecodesXpmAndPngSpritesAndRejectsMissingAssets") {

        val sampleXpm = """
            /* XPM */
            static char * close_active_xpm[] = {
            "4 4 3 1",
            " 	c None",
            ".	c #FF0000 s active_color_1",
            "+	c #FFFFFFFFFFFF",
            " .++",
            ".++.",
            ".++.",
            "++ ."
            };
        """.trimIndent()
        val tileXpm = """
            /* XPM */
            static char * title_3_active_xpm[] = {
            "2 2 2 2",
            "aa c #224466",
            "bb c #335577",
            "aabb",
            "bbaa"
            };
        """.trimIndent()

        val pngBuffer = ImageBuffer(4, 4, PixelFormat.RGBA_8888, ImageColorSpace.SRGB)
        for (y in 0 until 4) {
            for (x in 0 until 4) {
                pngBuffer.setPixel(x, y, RgbaColor(10 + x * 20, 40 + y * 20, 220, 255))
            }
        }
        val pngBytes = LibPngCodec.encode(pngBuffer)

        val themeFiles = linkedMapOf(
            "themerc" to """
                active_color_1=#306090
                active_text_color=#FFFFFF
                inactive_text_color=#AAAAAA
                title_alignment=center
                button_spacing=3
            """.trimIndent().encodeToByteArray(),
            "top-left-active.png" to pngBytes,
            "top-right-active.png" to pngBytes,
            "title-3-active.xpm" to tileXpm.encodeToByteArray(),
            "close-active.xpm" to sampleXpm.encodeToByteArray(),
            "close-prelight.png" to pngBytes,
            "hide-active.xpm" to sampleXpm.encodeToByteArray(),
            "maximize-active.xpm" to sampleXpm.encodeToByteArray()
        )

        val xfwm4Xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <channel name="xfwm4" version="1.0">
              <property name="general" type="empty">
                <property name="theme" type="string" value="TestXfwmTheme"/>
                <property name="button_layout" type="string" value="OT|HSMC"/>
              </property>
            </channel>
        """.trimIndent()

        val profile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "XFCE",
                ewmhWmName = "Xfwm4",
                xfwm4XmlContent = xfwm4Xml,
                xfwm4ThemeFiles = themeFiles
            )
        )
        expect(profile.wmType).toEqual(LinuxWmType.XFWM4)
        expect(profile.themeFamily).toEqual(LinuxTitleBarThemeFamily.XFWM4_THEME)
        expect(profile.isReplicable).toBe(true)
        expect(profile.xfwm4Assets).toBeNotNull()
        expect(profile.leftButtons).toEqual(listOf(LinuxTitleButtonKind.MENU, LinuxTitleButtonKind.ON_ALL_DESKTOPS))
        expect(profile.rightButtons).toEqual(listOf(
                LinuxTitleButtonKind.MINIMIZE,
                LinuxTitleButtonKind.SHADE,
                LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE,
                LinuxTitleButtonKind.CLOSE
            ))

        val assets = profile.xfwm4Assets!!
        val closeActive = assets.buttonActive[LinuxTitleButtonKind.CLOSE]
        expect(closeActive).toBeNotNull(); if (closeActive == null) throw AssertionError("Expected closeActive to be non-null")
        expect(closeActive.width).toEqual(4)
        expect(closeActive.height).toEqual(4)
        expect(closeActive.pixels[0]).toEqual(0x00000000) // ' ' -> None
        // '.' had symbolic s active_color_1 = #306090
        expect(closeActive.pixels[1]).toEqual(RgbaColor(0x30, 0x60, 0x90).toArgbInt())
        // '+' had 12-digit hex #FFFFFFFFFFFF
        expect(closeActive.pixels[2]).toEqual(RgbaColor(255, 255, 255).toArgbInt())

        val closePrelight = assets.buttonPrelight[LinuxTitleButtonKind.CLOSE]
        expect(closePrelight).toBeNotNull(); if (closePrelight == null) throw AssertionError("Expected closePrelight to be non-null")
        expect(closePrelight.width).toEqual(4)
        expect(closePrelight.pixels[0]).toEqual(RgbaColor(10, 40, 220, 255).toArgbInt())

        // 2-cpp XPM check
        expect(assets.titleActiveSlices.size).toEqual(1)
        expect(assets.titleActiveSlices[0].pixels[0]).toEqual(RgbaColor(0x22, 0x44, 0x66).toArgbInt())
        expect(assets.titleActiveSlices[0].pixels[1]).toEqual(RgbaColor(0x33, 0x55, 0x77).toArgbInt())

        // Missing Xfwm4 assets must fail cleanly with isReplicable = false
        val missingAssetsProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "XFCE",
                ewmhWmName = "Xfwm4",
                xfwm4XmlContent = xfwm4Xml,
                xfwm4ThemeFiles = emptyMap()
            )
        )
        expect(missingAssetsProfile.isReplicable).toBe(false)
        expect(missingAssetsProfile.themeFamily).toEqual(LinuxTitleBarThemeFamily.NONE)
        expect(missingAssetsProfile.fallbackReason).toBeNotNull()

        // Malformed XPM throws cleanly without silent failure
        var caughtFailure1: Throwable? = null
        try {
            LinuxXpmPixmapDecoder.decode("not valid xpm")
        } catch (t: Throwable) {
            caughtFailure1 = t
        }
        expect(caughtFailure1 is IllegalArgumentException).toBe(true)

    }


    it("detectsMarcoStockThemesAndRejectsUnknownMetacityThemes") {

        val stockThemes = listOf("Menta", "BlackMATE", "TraditionalOk", "TraditionalGreen", "Yaru-MATE", "Yaru-MATE-dark")
        for (theme in stockThemes) {
            val profile = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "MATE",
                    ewmhWmName = "Metacity (Marco)",
                    marcoTheme = theme,
                    marcoButtonLayout = "menu:minimize,maximize,close"
                )
            )
            expect(profile.wmType).toEqual(LinuxWmType.MARCO)
            expect(profile.themeFamily).toEqual(LinuxTitleBarThemeFamily.MARCO_THEME)
            expect(profile.isReplicable).toBe(true)
        }

        val unknownMarco = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "MATE",
                ewmhWmName = "Marco",
                marcoTheme = "CustomThirdPartyMetacity"
            )
        )
        expect(unknownMarco.isReplicable).toBe(false)
        expect(unknownMarco.themeFamily).toEqual(LinuxTitleBarThemeFamily.NONE)
        expect(unknownMarco.fallbackReason).toBeNotNull()

    }


    it("rejectsTilingMinimalWmsUnsupportedCompositorsPluginsThemesAndGtkCssOverrides") {

        val tilingWms = listOf(
            "Sway", "Hyprland", "i3", "bspwm", "dwm", "Awesome",
            "Qtile", "XMonad", "Niri", "River", "dwl", "Herbstluftwm", "Spectrwm"
        )
        for (wm in tilingWms) {
            val res = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = wm, ewmhWmName = wm)
            )
            expect(res.isReplicable).toBe(false)
            expect(res.wmType).toEqual(LinuxWmType.UNKNOWN_OR_UNSUPPORTED)
            expect(res.fallbackReason).toBeNotNull()
        }

        // Socket-based Sway / Hyprland / i3 rejections
        expect(LinuxWmDetector.detectFromSnapshot(LinuxWmEnvironmentSnapshot(swaySock = "/run/user/1000/sway-ipc.sock")).isReplicable).toBe(false)
        expect(LinuxWmDetector.detectFromSnapshot(LinuxWmEnvironmentSnapshot(hyprlandInstanceSignature = "abc123")).isReplicable).toBe(false)
        expect(LinuxWmDetector.detectFromSnapshot(LinuxWmEnvironmentSnapshot(i3Sock = "/run/user/1000/i3/ipc-socket")).isReplicable).toBe(false)

        val unsupportedCompositors = listOf(
            "Openbox", "Labwc", "Wayfire", "Fluxbox", "IceWM", "COSMIC", "Enlightenment", "UnknownWM"
        )
        for (wm in unsupportedCompositors) {
            val res = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = wm, ewmhWmName = wm)
            )
            expect(res.isReplicable).toBe(false)
            expect(res.fallbackReason).toBeNotNull()
        }

        // Custom kdecoration2 plugins rejected
        val aurorae = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = "[org.kde.kdecoration2]\nlibrary=org.kde.kwin.aurorae\ntheme=__aurorae__svg__Sweet\n"
            )
        )
        expect(aurorae.isReplicable).toBe(false)
        expect(aurorae.fallbackReason!!.contains("aurorae", ignoreCase = true)).toBe(true)

        val klassy = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = "[org.kde.kdecoration2]\nlibrary=org.kde.klassy\ntheme=Klassy\n"
            )
        )
        expect(klassy.isReplicable).toBe(false)

        // Unrecognized GTK theme rejected
        val customGtk = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "GNOME",
                ewmhWmName = "GNOME Shell",
                gnomeGtkTheme = "Catppuccin-Mocha"
            )
        )
        expect(customGtk.isReplicable).toBe(false)

        // Structural GTK CSS overrides rejected across headerbar / windowcontrols / .titlebar / decoration
        for (cssRule in listOf(
            "headerbar { min-height: 24px; }",
            "windowcontrols > button { margin: 0; }",
            "window.csd .titlebar { padding: 2px; }",
            "decoration { border-radius: 0px; }"
        )) {
            val cssRejected4 = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "GNOME",
                    ewmhWmName = "GNOME Shell",
                    gtk4UserCssContent = cssRule
                )
            )
            expect(cssRejected4.isReplicable).toBe(false)

            val cssRejected3 = LinuxWmDetector.detectFromSnapshot(
                LinuxWmEnvironmentSnapshot(
                    xdgCurrentDesktop = "ubuntu:GNOME",
                    ewmhWmName = "GNOME Shell",
                    gnomeGtkTheme = "Yaru",
                    gtk3UserCssContent = cssRule
                )
            )
            expect(cssRejected3.isReplicable).toBe(false)
        }

        // Harmless @define-color or unrelated CSS comments must NOT falsely reject
        val safeCss = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "GNOME",
                ewmhWmName = "GNOME Shell",
                gtk4UserCssContent = """
                    /* headerbar comment only */
                    @define-color accent_bg_color #3584e4;
                    .my-sidebar-card { padding: 8px; }
                """.trimIndent()
            )
        )
        expect(safeCss.isReplicable).toBe(true)

    }


    it("layoutEngineHitTestsDragBoundsAndActionDispatcher") {

        val profile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = "[org.kde.kdecoration2]\nButtonsOnLeft=M_\nButtonsOnRight=FIAX\n"
            )
        )
        val layout = LinuxTitleBarLayoutEngine.computeLayout(
            profile = profile,
            barBounds = Rect(0, 0, 800, 32),
            leadingWidthPx = 48,
            centerWidthPx = 120,
            trailingWidthPx = 64
        )

        // Left has MENU (SPACER skipped from clickable hits, adds horizontal gap)
        expect(layout.leftButtons.size).toEqual(1)
        expect(layout.leftButtons[0].kind).toEqual(LinuxTitleButtonKind.MENU)
        // Right has KEEP_ABOVE, MINIMIZE, MAXIMIZE_OR_RESTORE, CLOSE
        expect(layout.rightButtons.size).toEqual(4)
        val closeHit = layout.rightButtons.last()
        expect(closeHit.kind).toEqual(LinuxTitleButtonKind.CLOSE)

        expect(layout.leadingSlotBounds.x >= layout.contentSlotBounds.x).toBe(true)
        expect(layout.leadingSlotBounds.width).toEqual(48)
        expect(layout.centerSlotBounds.width).toEqual(120)
        expect(layout.trailingSlotBounds.width).toEqual(64)
        expect(layout.trailingSlotBounds.right <= layout.contentSlotBounds.right).toBe(true)

        val closeCenterX = closeHit.bounds.x + closeHit.bounds.width / 2
        val closeCenterY = closeHit.bounds.y + closeHit.bounds.height / 2
        expect(LinuxTitleBarLayoutEngine.hitTestButton(layout, closeCenterX, closeCenterY)?.kind).toEqual(LinuxTitleButtonKind.CLOSE)
        expect(LinuxTitleBarLayoutEngine.isDraggableBackground(layout, closeCenterX, closeCenterY)).toBe(false)

        val spacerAreaX = layout.leftButtons[0].bounds.right + 4
        expect(LinuxTitleBarLayoutEngine.hitTestButton(layout, spacerAreaX, closeCenterY)).toBeNull()
        expect(LinuxTitleBarLayoutEngine.isDraggableBackground(layout, spacerAreaX, closeCenterY)).toBe(true)

        val widgetRect = Rect(layout.leadingSlotBounds.x + 2, 4, 40, 24)
        expect(LinuxTitleBarLayoutEngine.isDraggableBackground(layout, widgetRect.x + 5, 10, listOf(widgetRect))).toBe(false)
        expect(LinuxTitleBarLayoutEngine.isDraggableBackground(layout, 400, 16, listOf(widgetRect))).toBe(true)

        val actions = FakeWindowActions()
        for (kind in listOf(
            LinuxTitleButtonKind.CLOSE,
            LinuxTitleButtonKind.MINIMIZE,
            LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE,
            LinuxTitleButtonKind.MENU,
            LinuxTitleButtonKind.KEEP_ABOVE,
            LinuxTitleButtonKind.KEEP_BELOW,
            LinuxTitleButtonKind.ON_ALL_DESKTOPS,
            LinuxTitleButtonKind.SHADE
        )) {
            expect(LinuxTitleBarLayoutEngine.dispatchButtonAction(kind, actions, 10, 20)).toBe(true)
        }
        expect(actions.closeCount).toEqual(1)
        expect(actions.minimizeCount).toEqual(1)
        expect(actions.maximizeCount).toEqual(1)
        expect(actions.menuCount).toEqual(1)
        expect(actions.keepAboveCount).toEqual(1)
        expect(actions.keepBelowCount).toEqual(1)
        expect(actions.allDesktopsCount).toEqual(1)
        expect(actions.shadeCount).toEqual(1)

    }


    it("rendererDrawsDistinctVectorAndPixmapStatesAcrossAllSixFamilies") {

        val bar = Rect(0, 0, 640, 38)

        // 1. Yaru active vs backdrop vs close hover
        val yaru = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = "ubuntu:GNOME", ewmhWmName = "GNOME Shell", gnomeGtkTheme = "Yaru")
        )
        val yaruLayout = LinuxTitleBarLayoutEngine.computeLayout(yaru, bar)
        val yaruActiveCanvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(yaruActiveCanvas, yaru, yaruLayout, "GenericUI", isActiveWindow = true, isMaximized = false, hoveredButton = LinuxTitleButtonKind.CLOSE)
        expect(yaruActiveCanvas.circleFills.any { it.color == yaru.palette.closeBgHover }).toBe(true)
        expect(yaruActiveCanvas.drawnTexts.any { it.text == "GenericUI" && it.color == yaru.palette.activeTitleText }).toBe(true)

        val yaruBackdropCanvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(yaruBackdropCanvas, yaru, yaruLayout, "GenericUI", isActiveWindow = false, isMaximized = false)
        expect(yaruBackdropCanvas.drawnTexts.any { it.color == yaru.palette.inactiveTitleText }).toBe(true)

        // 2. Libadwaita translucent disc hover
        val adw = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = "GNOME", ewmhWmName = "GNOME Shell", gnomeAccentColor = "purple")
        )
        val adwLayout = LinuxTitleBarLayoutEngine.computeLayout(adw, bar)
        val adwCanvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(adwCanvas, adw, adwLayout, "Adwaita App", isActiveWindow = true, isMaximized = false, hoveredButton = LinuxTitleButtonKind.CLOSE)
        expect(adwCanvas.circleFills.any { it.color == adw.palette.closeBgHover }).toBe(true)

        // 3. KWin Breeze outlineCloseButton ring + crimson hover + top highlight + separator + maximized border
        val breeze = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = "[org.kde.kdecoration2]\nButtonsOnLeft=MNSH\nButtonsOnRight=FBIAX\n",
                breezeRcContent = "[Windeco]\nOutlineCloseButton=true\nDrawBorderOnMaximizedWindows=true\nDrawBackgroundGradient=true\n"
            )
        )
        val breezeLayout = LinuxTitleBarLayoutEngine.computeLayout(breeze, Rect(0, 0, 640, 30))
        val breezeNormalCanvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(breezeNormalCanvas, breeze, breezeLayout, "KDE Window", isActiveWindow = true, isMaximized = false)
        expect(breezeNormalCanvas.circleStrokes.isNotEmpty()).toBe(true)
        expect(breezeNormalCanvas.gradientTopRoundedCount > 0).toBe(true)
        expect(breezeNormalCanvas.lines.size >= 4).toBe(true)

        val breezeHoverMaxCanvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(
            breezeHoverMaxCanvas, breeze, breezeLayout, "KDE Window",
            isActiveWindow = true, isMaximized = true,
            hoveredButton = LinuxTitleButtonKind.CLOSE,
            buttonStates = setOf(LinuxTitleButtonKind.KEEP_ABOVE)
        )
        expect(breezeHoverMaxCanvas.circleFills.any { it.color == breeze.palette.closeBgHover }).toBe(true)

        // 4. Mint-Y accent close disc
        val mintY = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = "X-Cinnamon", ewmhWmName = "Mutter (Muffin)", cinnamonWmTheme = "Mint-Y-Teal")
        )
        val mintLayout = LinuxTitleBarLayoutEngine.computeLayout(mintY, bar)
        val mintCanvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(mintCanvas, mintY, mintLayout, "Mint Window", isActiveWindow = true, isMaximized = false)
        expect(mintCanvas.circleFills.any { it.color == mintY.palette.accentColor }).toBe(true)

        // 5. Marco
        val marco = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = "MATE", ewmhWmName = "Marco", marcoTheme = "TraditionalGreen")
        )
        val marcoLayout = LinuxTitleBarLayoutEngine.computeLayout(marco, bar)
        val marcoCanvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(marcoCanvas, marco, marcoLayout, "MATE Window", isActiveWindow = true, isMaximized = false)
        expect(marcoCanvas.drawnTexts.any { it.text == "MATE Window" }).toBe(true)

        // 6. Xfwm4 pixmap blits
        val sprite = LinuxXfwm4SpriteSet(IntArray(16) { 0xFF336699.toInt() }, 4, 4)
        val xfwmAssets = LinuxXfwm4ThemeAssets(
            themeName = "PixmapTest",
            topLeftActive = sprite,
            topRightActive = sprite,
            titleActiveSlices = listOf(sprite),
            buttonActive = mapOf(LinuxTitleButtonKind.CLOSE to sprite),
            buttonPrelight = mapOf(LinuxTitleButtonKind.CLOSE to LinuxXfwm4SpriteSet(IntArray(16) { 0xFFFF0000.toInt() }, 4, 4))
        )
        val xfwm = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(xdgCurrentDesktop = "XFCE", ewmhWmName = "Xfwm4", xfwm4Assets = xfwmAssets)
        )
        val xfwmLayout = LinuxTitleBarLayoutEngine.computeLayout(xfwm, Rect(0, 0, 400, 28))
        val xfwmCanvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(xfwmCanvas, xfwm, xfwmLayout, "Xfce Window", isActiveWindow = true, isMaximized = false, hoveredButton = LinuxTitleButtonKind.CLOSE)
        expect(xfwmCanvas.argbBlits.size >= 4).toBe(true)
        expect(xfwmCanvas.argbBlits.any { it.firstPixel == 0xFFFF0000.toInt() }).toBe(true)

    }


    it("profileManagerCapabilitiesSafeGSettingsLookupAndMdiTitleBarHelper") {

        // Safe GSettings check must NEVER abort on missing schema
        expect(LinuxGlibGioBindings.gsettingsHasSchema("org.nexustools.nonexistent.schema.check")).toBe(false)
        expect(LinuxGlibGioBindings.gsettingsReadString("org.nexustools.nonexistent.schema.check", "missing-key")).toBeNull()

        // Live probe executes safely in any host/container environment
        val live = LinuxWmDetector.probeLiveEnvironment()
        expect(live).toBeNotNull(); if (live == null) throw AssertionError("Expected live to be non-null")

        // Leading controls placement (Ubuntu left controls)
        val leftYaru = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "ubuntu:GNOME",
                ewmhWmName = "GNOME Shell",
                gnomeGtkTheme = "Yaru",
                gnomeWmButtonLayout = "close,minimize,maximize:"
            )
        )
        LinuxTitleBarProfileManager.setTestProfileOverride(leftYaru)
        val capsLeading = LinuxTitleBarProfileManager.resolveTitleCapabilities()
        expect(capsLeading.supportsCustomTitleBar).toBe(true)
        expect(capsLeading.canEmbedComponentsInTitleBar).toBe(true)
        expect(capsLeading.defaultControlsPlacement).toEqual(TitleBarControlsPlacement.LEADING)

        val toolCaps = LinuxTitleBarProfileManager.resolveTitleCapabilities(isToolModalWindow = true, minimizable = false)
        expect(toolCaps.isToolWindowTitleBar).toBe(true)
        expect(toolCaps.supportsMinimizeButton).toBe(false)
        expect(toolCaps.supportsMaximizeButton).toBe(false)

        // Non-replicable WM falls back cleanly in TitleCapabilities, while emulated MDI falls back to Breeze/Libadwaita
        val swayRejected = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(swaySock = "/tmp/sway.sock")
        )
        LinuxTitleBarProfileManager.setTestProfileOverride(swayRejected)
        val unsupportedCaps = LinuxTitleBarProfileManager.resolveTitleCapabilities()
        expect(unsupportedCaps.supportsCustomTitleBar).toBe(false)
        expect(unsupportedCaps.canEmbedComponentsInTitleBar).toBe(false)
        expect(unsupportedCaps.supportsEmbeddedMenuBar).toBe(false)

        val mdiQtDark = LinuxTitleBarProfileManager.resolveEmulatedMdiProfile(preferKdeStyle = true, isDarkFallback = true)
        expect(mdiQtDark.isReplicable).toBe(true)
        expect(mdiQtDark.themeFamily).toEqual(LinuxTitleBarThemeFamily.BREEZE)
        expect(mdiQtDark.palette.isDark).toBe(true)

        val mdiGtkLight = LinuxTitleBarProfileManager.resolveEmulatedMdiProfile(preferKdeStyle = false, isDarkFallback = false)
        expect(mdiGtkLight.isReplicable).toBe(true)
        expect(mdiGtkLight.themeFamily).toEqual(LinuxTitleBarThemeFamily.LIBADWAITA)
        expect(mdiGtkLight.palette.isDark).toBe(false)

        // MDI helper orchestration with MdiContainer + MdiWindow
        val container = MdiContainer()
        val win1 = container.createWindow("w1", "Doc One", bounds = Rect(10, 10, 420, 300))
        win1.setTitleBar(TitleBar(controlsPlacement = TitleBarControlsPlacement.TRAILING).apply {
            addLeading(Button("New").apply { style.width = com.nexustools.genericui.style.css.CssLength.px(44) })
        })

        val headerBounds = Rect(0, 0, 420, 30)
        val mdiLayout = LinuxMdiTitleBarHelper.computeMdiLayout(
            mdiWindow = win1,
            headerBarBounds = headerBounds,
            preferKdeStyle = true,
            isDarkFallback = false
        )
        expect(mdiLayout.leadingSlotBounds.width).toEqual(44)
        expect(mdiLayout.rightButtons.size).toEqual(3)

        val mdiCanvas = RecordingTitleBarCanvas()
        LinuxMdiTitleBarHelper.renderMdiHeaderBar(mdiCanvas, win1, mdiLayout, preferKdeStyle = true)
        expect(mdiCanvas.drawnTexts.any { it.text == "Doc One" }).toBe(true)

        // Double-click background maximizes MDI window
        val bgOutcome = LinuxMdiTitleBarHelper.dispatchMdiHeaderAction(win1, mdiLayout, 200, 15, isDoubleClick = true)
        expect(bgOutcome.handled).toBe(true)
        expect(bgOutcome.toggledMaximizeByDoubleClick).toBe(true)
        expect(win1.windowState).toEqual(MdiWindowState.MAXIMIZED)

        // Restore via double-click again, then drag on normal background
        LinuxMdiTitleBarHelper.dispatchMdiHeaderAction(win1, mdiLayout, 200, 15, isDoubleClick = true)
        expect(win1.windowState).toEqual(MdiWindowState.NORMAL)

        val dragOutcome = LinuxMdiTitleBarHelper.dispatchMdiHeaderAction(win1, mdiLayout, 200, 15, isDoubleClick = false)
        expect(dragOutcome.handled).toBe(true)
        expect(dragOutcome.startedDrag).toBe(true)

        // Click close button closes win1 inside container
        val closeBtn = mdiLayout.rightButtons.last()
        val closeOutcome = LinuxMdiTitleBarHelper.dispatchMdiHeaderAction(
            win1,
            mdiLayout,
            closeBtn.bounds.x + closeBtn.bounds.width / 2,
            closeBtn.bounds.y + closeBtn.bounds.height / 2
        )
        expect(closeOutcome.handled).toBe(true)
        expect(closeOutcome.clickedButton).toEqual(LinuxTitleButtonKind.CLOSE)
        expect(container.findWindow("w1")).toBeNull()

    }


    it("showWindowIconFalseExcludesMenuButtonAndExpandsLeadingSlot") {

        val breezeWithMenu = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = "[org.kde.kdecoration2]\nButtonsOnLeft=M_\nButtonsOnRight=FIAX\n"
            )
        )
        val bar = Rect(0, 0, 800, 32)
        val withIcon = LinuxTitleBarLayoutEngine.computeLayout(
            profile = breezeWithMenu,
            barBounds = bar,
            leadingWidthPx = 120,
            expandLeadingToFill = true,
            showWindowIcon = true
        )
        val withoutIcon = LinuxTitleBarLayoutEngine.computeLayout(
            profile = breezeWithMenu,
            barBounds = bar,
            leadingWidthPx = 120,
            expandLeadingToFill = true,
            showWindowIcon = false
        )

        expect(withIcon.leftButtons.any { it.kind == LinuxTitleButtonKind.MENU }).toBe(true)
        expect(withoutIcon.leftButtons.none { it.kind == LinuxTitleButtonKind.MENU }).toBe(true)
        expect(withoutIcon.rightButtons.size).toEqual(4)
        expect(withoutIcon.leadingSlotBounds.x < withIcon.leadingSlotBounds.x).toBe(true)
        expect(withoutIcon.leadingSlotBounds.width > withIcon.leadingSlotBounds.width).toBe(true)

        val topLeftX = breezeWithMenu.metrics.horizontalPaddingPx + 4
        val topLeftY = bar.height / 2
        expect(LinuxTitleBarLayoutEngine.hitTestButton(withIcon, topLeftX, topLeftY)?.kind).toEqual(LinuxTitleButtonKind.MENU)
        expect(LinuxTitleBarLayoutEngine.hitTestButton(withoutIcon, topLeftX, topLeftY)).toBeNull()

        val canvas = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(canvas, breezeWithMenu, withoutIcon, title = "No Icon", isActiveWindow = true, isMaximized = false)
        // Verify Breeze MENU draws 3 lines on withIcon vs none on withoutIcon
        val canvasWithIcon = RecordingTitleBarCanvas()
        LinuxTitleBarRenderer.render(canvasWithIcon, breezeWithMenu, withIcon, title = "With Icon", isActiveWindow = true, isMaximized = false)
        expect(canvasWithIcon.lines.size >= canvas.lines.size + 3).toBe(true)

        // Marco style (`menu:minimize,maximize,close`) also omits MENU button cleanly
        val marco = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "MATE",
                ewmhWmName = "Marco",
                marcoButtonLayout = "menu:minimize,maximize,close"
            )
        )
        val marcoNoIcon = LinuxTitleBarLayoutEngine.computeLayout(marco, bar, showWindowIcon = false)
        expect(marcoNoIcon.leftButtons.none { it.kind == LinuxTitleButtonKind.MENU }).toBe(true)
        expect(marcoNoIcon.rightButtons.size).toEqual(3)

    }

    it("detects ubuntu-wayland and ubuntu-xorg session tokens as Mutter Yaru") {
        val waylandProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "ubuntu-wayland",
                gnomeColorScheme = "prefer-dark"
            )
        )
        expect(waylandProfile.wmType).toEqual(LinuxWmType.MUTTER_YARU)
        expect(waylandProfile.isReplicable).toBe(true)
        expect(waylandProfile.palette.isDark).toBe(true)

        val xorgProfile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "ubuntu-xorg",
                gnomeColorScheme = "prefer-light"
            )
        )
        expect(xorgProfile.wmType).toEqual(LinuxWmType.MUTTER_YARU)
        expect(xorgProfile.isReplicable).toBe(true)
        expect(xorgProfile.palette.isDark).toBe(false)
    }

    it("distinguishes KDE APP_MENU (N) from MENU (M) and formats button layouts") {
        val parsed = LinuxThemePaletteCatalog.parseKwinButtonChars("MNIAX")
        expect(parsed).toEqual(
            listOf(
                LinuxTitleButtonKind.MENU,
                LinuxTitleButtonKind.APP_MENU,
                LinuxTitleButtonKind.MINIMIZE,
                LinuxTitleButtonKind.MAXIMIZE_OR_RESTORE,
                LinuxTitleButtonKind.CLOSE
            )
        )
        val profile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin",
                kwinRcContent = "[org.kde.kdecoration2]\nButtonsOnLeft=MN\nButtonsOnRight=IAX\n"
            )
        )
        expect(LinuxTitleBarProfileManager.formatKdeButtonsLayout(profile)).toEqual("MN" to "IAX")
        expect(LinuxTitleBarProfileManager.formatGtkButtonsLayout(profile)).toEqual("menu,menu:minimize,maximize,close")
    }

    it("exposes native client titlebar capabilities when profile is replicable") {
        val profile = LinuxWmDetector.detectFromSnapshot(
            LinuxWmEnvironmentSnapshot(
                xdgCurrentDesktop = "KDE",
                ewmhWmName = "KWin"
            )
        )
        LinuxTitleBarProfileManager.setTestProfileOverride(profile)
        try {
            val caps = LinuxTitleBarProfileManager.resolveTitleCapabilities()
            expect(caps.usesNativeClientTitleBarControls).toBe(true)
            expect(caps.usesNativeClientTitleBarTitle).toBe(true)
            expect(caps.preferredOverlayTitleBarHeightPx).toEqual(profile.metrics.compactHeightPx)
        } finally {
            LinuxTitleBarProfileManager.setTestProfileOverride(null)
        }
    }
}
