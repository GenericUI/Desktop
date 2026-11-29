package com.nexustools.genericui.desktop

import com.nexustools.genericui.desktop.system.DesktopSystemTraySilhouetteTransformer
import com.nexustools.genericui.desktop.system.DesktopSystemTrayTemplateAnalysis
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val desktopSystemTraySilhouetteTransformerSuite: JestSuiteNode = jestSuite("DesktopSystemTraySilhouetteTransformerTest") {

    it("preserves monochrome alpha mask pixels as template black silhouette") {

        val mono = ImageBuffer(16, 16, PixelFormat.RGBA_8888)
        mono.fill(RgbaColor.TRANSPARENT)
        for (y in 4 until 12) {
            for (x in 4 until 12) {
                mono.setPixel(x, y, RgbaColor(255, 255, 255, 220))
            }
        }

        val transformed = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(mono)
        expect(DesktopSystemTrayTemplateAnalysis.shouldTreatAsTemplateImage(transformed)).toBe(true)

        val inside = transformed.getPixel(8, 8)
        val outside = transformed.getPixel(1, 1)
        expect(inside.r).toEqual(0)
        expect(inside.g).toEqual(0)
        expect(inside.b).toEqual(0)
        expect(inside.a).toEqual(220)
        expect(outside.a).toEqual(0)

    }


    it("punches out bright interior details from multicolor icon with dark strokes") {

        val tv = ImageBuffer(24, 24, PixelFormat.RGBA_8888)
        tv.fill(RgbaColor.TRANSPARENT)
        for (y in 3 until 21) {
            for (x in 3 until 21) {
                val isBorder = x < 6 || x >= 18 || y < 6 || y >= 18
                tv.setPixel(
                    x,
                    y,
                    if (isBorder) RgbaColor(0, 0, 0, 255) else RgbaColor(190, 218, 255, 255)
                )
            }
        }
        // Bright play triangle center
        for (y in 10 until 14) {
            for (x in 10 until 14) {
                tv.setPixel(x, y, RgbaColor(255, 193, 53, 255))
            }
        }

        val transformed = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(tv)
        expect(DesktopSystemTrayTemplateAnalysis.shouldTreatAsTemplateImage(transformed)).toBe(true)

        // Structural frame preserved as opaque black silhouette
        val framePixel = transformed.getPixel(4, 12)
        expect(framePixel.a).toEqual(255)
        expect(framePixel.r).toEqual(0)

        // Bright screen and interior detail punched out cleanly
        val screenPixel = transformed.getPixel(8, 8)
        expect(screenPixel.a).toEqual(0)

        // Exterior remains transparent
        val exteriorPixel = transformed.getPixel(0, 0)
        expect(exteriorPixel.a).toEqual(0)

    }


    it("removes opaque light outer background while keeping dark foreground") {

        val badge = ImageBuffer(16, 16, PixelFormat.RGBA_8888)
        badge.fill(RgbaColor(245, 245, 245, 255))
        for (y in 5 until 11) {
            for (x in 5 until 11) {
                badge.setPixel(x, y, RgbaColor(24, 24, 28, 255))
            }
        }

        val transformed = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(badge)
        expect(DesktopSystemTrayTemplateAnalysis.shouldTreatAsTemplateImage(transformed)).toBe(true)
        expect(transformed.getPixel(1, 1).a).toEqual(0)
        expect(transformed.getPixel(8, 8).a).toEqual(255)

    }


    it("removes opaque dark outer background while keeping light foreground") {

        val badge = ImageBuffer(16, 16, PixelFormat.RGBA_8888)
        badge.fill(RgbaColor(16, 18, 24, 255))
        for (y in 5 until 11) {
            for (x in 5 until 11) {
                badge.setPixel(x, y, RgbaColor(240, 244, 255, 255))
            }
        }

        val transformed = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(badge)
        expect(DesktopSystemTrayTemplateAnalysis.shouldTreatAsTemplateImage(transformed)).toBe(true)
        expect(transformed.getPixel(1, 1).a).toEqual(0)
        expect(transformed.getPixel(8, 8).a).toEqual(255)

    }


    it("preserves soft outer antialiased alpha pixels instead of clipping to zero") {

        val mono = ImageBuffer(8, 8, PixelFormat.RGBA_8888)
        mono.fill(RgbaColor.TRANSPARENT)
        mono.setPixel(3, 3, RgbaColor(0, 0, 0, 255))
        mono.setPixel(2, 3, RgbaColor(0, 0, 0, 10))

        val monoTransformed = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(mono)
        expect(monoTransformed.getPixel(2, 3).a).toEqual(10)
        expect(monoTransformed.getPixel(3, 3).a).toEqual(255)

        // Bimodal icon with dark frame, bright center, and faint outer fringe pixel (a = 10)
        val bimodal = ImageBuffer(16, 16, PixelFormat.RGBA_8888)
        bimodal.fill(RgbaColor.TRANSPARENT)
        for (y in 2 until 14) {
            for (x in 2 until 14) {
                val isBorder = x < 5 || x >= 11 || y < 5 || y >= 11
                bimodal.setPixel(
                    x,
                    y,
                    if (isBorder) RgbaColor(0, 0, 0, 255) else RgbaColor(210, 225, 255, 255)
                )
            }
        }
        bimodal.setPixel(1, 5, RgbaColor(0, 0, 0, 10))

        val bimodalTransformed = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(bimodal)
        expect(bimodalTransformed.getPixel(1, 5).a).toEqual(10)
        expect(bimodalTransformed.getPixel(7, 7).a).toEqual(0)

    }


    it("preserves smooth intermediate alphas across antialiased luminance edges") {

        val icon = ImageBuffer(24, 24, PixelFormat.RGBA_8888)
        icon.fill(RgbaColor.TRANSPARENT)
        for (y in 2 until 22) {
            for (x in 2 until 22) {
                val isBorder = x < 6 || x >= 18 || y < 6 || y >= 18
                icon.setPixel(
                    x,
                    y,
                    if (isBorder) RgbaColor(0, 0, 0, 255) else RgbaColor(205, 215, 225, 255)
                )
            }
        }
        // Intermediate antialiased pixels at inner edge between lum=0 and lum=213
        icon.setPixel(6, 12, RgbaColor(82, 86, 90, 255))
        icon.setPixel(7, 12, RgbaColor(124, 130, 136, 255))

        val transformed = DesktopSystemTraySilhouetteTransformer.toMacosTemplateSilhouette(icon)
        val edgeA1 = transformed.getPixel(6, 12).a
        val edgeA2 = transformed.getPixel(7, 12).a
        expect(edgeA1 in 1..254).toBe(true)
        expect(edgeA2 in 1..254).toBe(true)
        expect(edgeA1 > edgeA2).toBe(true)

    }


    it("downsampleAreaBox produces smooth antialiased 36x36 and 18x18 silhouettes from 144x144") {

        val srcSize = 144
        val hiRes = ImageBuffer(srcSize, srcSize, PixelFormat.RGBA_8888)
        hiRes.fill(RgbaColor.TRANSPARENT)
        val center = (srcSize - 1) / 2.0
        val outerR2 = 56.0 * 56.0
        val innerR2 = 36.0 * 36.0
        for (y in 0 until srcSize) {
            for (x in 0 until srcSize) {
                val dx = x - center
                val dy = y - center
                val d2 = dx * dx + dy * dy
                if (d2 <= outerR2 && d2 >= innerR2) {
                    hiRes.setPixel(x, y, RgbaColor(0, 0, 0, 255))
                }
            }
        }

        val out36 = DesktopSystemTraySilhouetteTransformer.downsampleAreaBox(hiRes, 36, 36)
        expect(out36.width).toEqual(36)
        expect(out36.height).toEqual(36)
        expect(out36.getPixel(0, 0).a).toEqual(0)
        expect(out36.getPixel(18, 18).a).toEqual(0)
        expect(out36.getPixel(18, 6).a).toEqual(255)
        var semi36 = 0
        for (y in 0 until 36) {
            for (x in 0 until 36) {
                val a = out36.getPixel(x, y).a
                if (a in 1..254) semi36++
            }
        }
        expect(semi36 > 16).toBe(true)

        val out18 = DesktopSystemTraySilhouetteTransformer.downsampleAreaBox(hiRes, 18, 18)
        expect(out18.width).toEqual(18)
        expect(out18.height).toEqual(18)
        expect(out18.getPixel(0, 0).a).toEqual(0)
        expect(out18.getPixel(9, 9).a).toEqual(0)
        expect(out18.getPixel(9, 3).a).toEqual(255)
        var semi18 = 0
        for (y in 0 until 18) {
            for (x in 0 until 18) {
                val a = out18.getPixel(x, y).a
                if (a in 1..254) semi18++
            }
        }
        expect(semi18 > 8).toBe(true)

    }
}
