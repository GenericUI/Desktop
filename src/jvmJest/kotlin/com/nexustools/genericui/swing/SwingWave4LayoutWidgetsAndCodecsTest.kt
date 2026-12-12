package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.bootstrap.BootstrapFontSize
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageDecodeOptions
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.ImageSource
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.net.GenericUiHttpClient
import com.nexustools.genericui.res.DrawableResource
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.ImageTintMode
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.knode.api.KNodeFetchHeaders
import com.nexustools.knode.api.KNodeFetchModule
import com.nexustools.knode.api.KNodeFetchResponse
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeFetchRequestInit
import com.nexustools.knode.modules.fetch.FetchHeaders
import com.nexustools.knode.modules.stream.PassThrough
import com.nexustools.knode.promise.KNodePromise
import java.awt.Cursor
import java.awt.Dimension
import java.awt.event.InputEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import javax.swing.JPanel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

@JestSuite
val swingWave4LayoutWidgetsAndCodecsSuite: JestSuiteNode = jestSuite("SwingWave4LayoutWidgetsAndCodecsTest") {

    test("SwingFlexLayoutManager position modes, display modes, utility classes, and !important ComputedStyle") {
        val root = SwingContainerImpl("root-box")
        try {
            root.nativeWidget.setBounds(0, 0, 400, 300)
            val lm = root.nativeWidget.layout as SwingFlexLayoutManager
            expect(lm.getLayoutAlignmentX(root.nativeWidget)).toBe(0.5f)
            expect(lm.getLayoutAlignmentY(root.nativeWidget)).toBe(0f)
            expect(lm.maximumLayoutSize(root.nativeWidget).width > 0).toBe(true)

            val staticParent = SwingContainerImpl("static-wrap")
            staticParent.applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.STATIC
                display = DisplayMode.BLOCK
            })
            val absChild = SwingContainerImpl("abs-child")
            absChild.applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.ABSOLUTE
                display = DisplayMode.INLINE_FLEX
            })
            absChild.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(120)
                height = CssLength.px(40)
            })
            val fixedChild = SwingContainerImpl("fixed-child")
            fixedChild.applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.FIXED
                display = DisplayMode.INLINE_BLOCK
            })
            fixedChild.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(80)
                height = CssLength.px(30)
            })
            val stickyChild = SwingContainerImpl("sticky-child")
            stickyChild.applyComponentBootstrap(ComponentBootstrap().apply {
                position = PositionMode.STICKY
                display = DisplayMode.GRID
            })
            val utilChild = SwingContainerImpl("util-child")
            utilChild.setClass("w-100 h-50")
            val importantComputed = ComponentStyle().apply {
                important {
                    width = CssLength.px(150)
                }
            }.toComputedStyle()
            utilChild.applyComponentStyle(ComponentStyle().apply { width = CssLength.px(90) })
            utilChild.applyComputedStyle(importantComputed)

            val hiddenChild = SwingContainerImpl("hidden-child")
            hiddenChild.applyComponentBootstrap(ComponentBootstrap().apply { display = DisplayMode.NONE })

            staticParent.addChildNative(absChild, 0)
            staticParent.addChildNative(fixedChild, 1)
            staticParent.addChildNative(stickyChild, 2)
            staticParent.addChildNative(utilChild, 3)
            staticParent.addChildNative(hiddenChild, 4)
            root.addChildNative(staticParent, 0)

            val pref = lm.preferredLayoutSize(root.nativeWidget)
            expect(pref.width >= 0).toBe(true)
            SwingFlexLayoutManager.layoutTreeNow(root.nativeWidget)
            expect(utilChild.nativeWidget.width).toBe(150)

            // Raw JPanel (impl == null) under indefinite-column flex must keep flex-shrink: 0
            val colPanel = JPanel(
                SwingFlexLayoutManager(
                    defaultDisplay = CssDisplay.FLEX,
                    defaultFlexDirection = FlexDirection.COLUMN
                )
            )
            val rawChild = JPanel().apply {
                preferredSize = Dimension(180, 64)
            }
            colPanel.add(rawChild)
            val colPref = (colPanel.layout as SwingFlexLayoutManager).measurePreferredSize(
                parent = colPanel,
                availableWidthPx = 300,
                availableHeightPx = 0
            )
            expect(colPref.height >= 64).toBe(true)

            hiddenChild.dispose()
            utilChild.dispose()
            stickyChild.dispose()
            fixedChild.dispose()
            absChild.dispose()
            staticParent.dispose()
        } finally {
            root.dispose()
        }
    }

    test("SwingOverflowScrollSupport wheel scrolling, ancestor forwarding, scrollbar chrome, and rounded padding clip") {
        val outer = SwingContainerImpl("outer-scroll")
        val inner = SwingContainerImpl("inner-scroll")
        val content = SwingTextImpl("div", "tall-content").apply { setText("Line1\nLine2\nLine3\nLine4") }
        try {
            outer.syncOverflowPolicy(OverflowBehavior.SCROLL, OverflowBehavior.SCROLL)
            outer.nativeWidget.setBounds(0, 0, 220, 180)
            inner.applyComponentStyle(ComponentStyle().apply {
                overflow = OverflowBehavior.AUTO
                width = CssLength.px(180)
                height = CssLength.px(120)
                padding = CssEdgeLengths.all(CssLength.px(8))
                borderRadius = CssCornerRadii.all(CssLength.px(10))
            })
            inner.syncOverflowPolicy(OverflowBehavior.AUTO, OverflowBehavior.AUTO)
            content.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(320)
                height = CssLength.px(360)
            })
            inner.addChildNative(content, 0)
            outer.addChildNative(inner, 0)
            SwingFlexLayoutManager.layoutTreeNow(outer.nativeWidget)

            // Vertical mouse wheel scroll on inner
            val wheelDown = MouseWheelEvent(
                inner.nativeWidget,
                MouseWheelEvent.MOUSE_WHEEL,
                System.currentTimeMillis(),
                0,
                20,
                20,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                1,
                2
            )
            inner.nativeWidget.dispatchEvent(wheelDown)
            expect(inner.getScrollY() > 0).toBe(true)

            // Shift + wheel scrolls horizontally on inner
            val wheelShift = MouseWheelEvent(
                inner.nativeWidget,
                MouseWheelEvent.MOUSE_WHEEL,
                System.currentTimeMillis(),
                InputEvent.SHIFT_DOWN_MASK,
                20,
                20,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                1,
                2
            )
            inner.nativeWidget.dispatchEvent(wheelShift)
            expect(inner.getScrollX() > 0).toBe(true)

            // Overflow policy change to VISIBLE -> paired axis updates + child forwarding when at scroll max
            inner.setScrollPosition(100_000, 100_000, false)
            val forwardWheel = MouseWheelEvent(
                inner.nativeWidget,
                MouseWheelEvent.MOUSE_WHEEL,
                System.currentTimeMillis(),
                0,
                20,
                20,
                0,
                false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL,
                1,
                1
            )
            inner.nativeWidget.dispatchEvent(forwardWheel)

            // Paint outer/inner into offscreen BufferedImage to exercise buildPaddingClipShape & paintChildrenWithOverflow
            val img = BufferedImage(220, 180, BufferedImage.TYPE_INT_ARGB)
            val g2 = img.createGraphics()
            try {
                outer.nativeWidget.paint(g2)
            } finally {
                g2.dispose()
            }

            inner.syncOverflowPolicy(OverflowBehavior.VISIBLE, OverflowBehavior.CLIP)
            inner.syncOverflowPolicy(OverflowBehavior.HIDDEN, OverflowBehavior.HIDDEN)
        } finally {
            content.dispose()
            inner.dispose()
            outer.dispose()
        }
    }

    test("SwingBaseNativeImpl typography weights/headings/glyph fallback, SwingDropdownImpl, SwingImageImpl, SwingBookContainerImpl, and SwingImageIoCodecImpl") {
        try {
            // 1. SwingBaseNativeImpl typography + focusability + cursor
            val parent = SwingContainerImpl("typo-parent")
            val textImpl = SwingTextImpl("h2", "heading-lbl")
            textImpl.setText("Heading ★ ✓")
            textImpl.applyComponentBootstrap(ComponentBootstrap().apply {
                fontSize = BootstrapFontSize.FS_3
                fontWeight = FontWeight.SEMIBOLD
            })
            textImpl.applyComponentStyle(ComponentStyle().apply {
                fontStyle = CssFontStyle.ITALIC
                fontWeight = FontWeight.BOLDER
                fontFamily = CssFontFamily(familyName = "Tahoma")
            })
            parent.addChildNative(textImpl, 0)
            textImpl.setFocusable(false)
            expect(textImpl.nativeWidget.isFocusable).toBe(false)
            textImpl.setFocusable(true)
            expect(textImpl.resolveAwtCursor(CssCursor.POINTER).type).toBe(Cursor.HAND_CURSOR)
            textImpl.onSystemThemeUpdated()
            textImpl.setVisible(false)
            textImpl.setVisible(true)

            // Exercise all FontWeight & BootstrapFontSize branches
            for (fw in listOf(FontWeight.LIGHTER, FontWeight.LIGHT, FontWeight.NORMAL, FontWeight.MEDIUM, FontWeight.BOLD)) {
                textImpl.applyComponentStyle(ComponentStyle().apply { fontWeight = fw })
            }
            for (fs in BootstrapFontSize.entries) {
                textImpl.applyComponentBootstrap(ComponentBootstrap().apply { fontSize = fs })
            }

            // 2. SwingDropdownImpl
            val dropdown = SwingDropdownImpl()
            dropdown.setLabel("Actions")
            var selectedId: String? = null
            dropdown.setOnItemSelected { selectedId = it }
            dropdown.setItems(listOf("cut" to "Cut", "copy" to "Copy"))
            var primaryCount = 0
            dropdown.setOnPrimaryAction { primaryCount++ }
            dropdown.nativeWidget.setSize(120, 32)
            dropdown.nativeWidget.doClick()
            expect(primaryCount).toBe(1)
            val sprite = dropdown.renderOffscreenButtonSprite(100, 30, includeTextOverlay = true)
            expect(sprite.width).toBe(100)
            dropdown.setFocusedState(true)
            dropdown.setFocusedState(false)
            expect(dropdown.isFocusedState()).toBe(false)

            // 3. SwingImageImpl async load + placeholder + error + tinting
            val imgImpl = SwingImageImpl()
            val tinyBuf = ImageBuffer(6, 6, PixelFormat.RGBA_8888).apply {
                setPixel(2, 2, RgbaColor(20, 180, 90, 255))
            }
            val tinyPng = SwingImageIoCodecImpl().encode(tinyBuf, ImageEncodeOptions(ImageFormat.PNG))!!
            val memPlaceholder = "memory://w4_img_placeholder"
            ImageLoader.registerMemoryBuffer(memPlaceholder, ImageBuffer(4, 4, PixelFormat.RGBA_8888))
            imgImpl.setPlaceholderUrl(memPlaceholder)
            imgImpl.setFallbackText("Broken")
            imgImpl.setObjectFit(ObjectFit.COVER)
            imgImpl.setAntialiasing(false)
            imgImpl.setCssFilter(CssFilter(blur = CssLength.px(2)))

            val okDef = CompletableDeferred<Boolean>()
            imgImpl.setOnLoad { okDef.complete(true) }
            GenericUiHttpClient.upstream = object : KNodeFetchModule {
                override fun fetch(url: String, init: KNodeFetchRequestInit): KNodePromise<KNodeFetchResponse> {
                    val loop = KNodeEventLoop.currentOrNull() ?: KNodeEventLoop.default
                    return if (url == "https://w4.swing.test/ok.png") {
                        val headers = FetchHeaders(mapOf("Content-Type" to "image/png", "Cache-Control" to "max-age=60"))
                        val bodyStream = PassThrough().apply { end(KNodeBuffer.wrap(tinyPng)) }
                        KNodePromise.resolve(
                            object : KNodeFetchResponse {
                                override val status: Int = 200
                                override val statusText: String = "OK"
                                override val ok: Boolean = true
                                override val url: String = url
                                override val redirected: Boolean = false
                                override val headers: KNodeFetchHeaders = headers
                                override val body: KNodeReadable = bodyStream
                                override val bodyUsed: Boolean get() = false
                                override fun arrayBuffer(): KNodePromise<KNodeBuffer> = KNodePromise.resolve(KNodeBuffer.wrap(tinyPng), loop)
                                override fun bytes(): KNodePromise<KNodeBuffer> = KNodePromise.resolve(KNodeBuffer.wrap(tinyPng), loop)
                                override fun text(): KNodePromise<String> = KNodePromise.resolve("", loop)
                                override fun clone(): KNodeFetchResponse = this
                            },
                            loop
                        )
                    } else {
                        val headers = FetchHeaders()
                        KNodePromise.resolve(
                            object : KNodeFetchResponse {
                                override val status: Int = 404
                                override val statusText: String = "Not Found"
                                override val ok: Boolean = false
                                override val url: String = url
                                override val redirected: Boolean = false
                                override val headers: KNodeFetchHeaders = headers
                                override val body: KNodeReadable? = null
                                override val bodyUsed: Boolean get() = false
                                override fun arrayBuffer(): KNodePromise<KNodeBuffer> = KNodePromise.resolve(KNodeBuffer.EMPTY, loop)
                                override fun bytes(): KNodePromise<KNodeBuffer> = KNodePromise.resolve(KNodeBuffer.EMPTY, loop)
                                override fun text(): KNodePromise<String> = KNodePromise.resolve("", loop)
                                override fun clone(): KNodeFetchResponse = this
                            },
                            loop
                        )
                    }
                }

                override fun createHeaders(init: Map<String, String>): KNodeFetchHeaders = FetchHeaders(init)
            }
            imgImpl.setSourceUrl("https://w4.swing.test/ok.png")
            expect(withTimeout(3000) { okDef.await() }).toBe(true)
            expect(imgImpl.isLoading()).toBe(false)

            imgImpl.setTintColor(RgbaColor(255, 0, 0, 255))
            imgImpl.setTintMode(ImageTintMode.SRC_IN)
            expect(imgImpl.getTintMode()).toEqual(ImageTintMode.SRC_IN)

            val errDef = CompletableDeferred<Boolean>()
            imgImpl.setOnError { errDef.complete(true) }
            imgImpl.setSourceUrl("https://w4.swing.test/missing.png")
            expect(withTimeout(3000) { errDef.await() }).toBe(true)
            imgImpl.setImageBuffer(null)

            // 4. SwingBookContainerImpl printBook in headless/non-showing mode
            val book = SwingBookContainerImpl()
            book.setPageSize(PrintPageSize.LETTER, PrintPageOrientation.LANDSCAPE, 10f)
            book.setDocumentTitle("Wave4 Book")
            expect(book.printBook("Wave4 Book", PrintPageSize.LETTER, PrintPageOrientation.LANDSCAPE, 10f)).toBe(true)

            // 5. SwingImageIoCodecImpl missing drawable + SVG viewport & named colors
            val codec = SwingImageIoCodecImpl()
            val svgNamed = "<svg xmlns='http://www.w3.org/2000/svg' width='18' height='18'><rect x='1' y='1' width='16' height='16' fill='navy' stroke='orange'/></svg>"
            val svgBuf = codec.decode(ImageSource.fromBytes(svgNamed.encodeToByteArray(), ImageFormat.SVG), ImageDecodeOptions())
            expect(svgBuf?.width).toBe(18)

            val missingDrawId = ResourceID(0x7f080055, ResourceType.DRAWABLE, "w4_missing_draw", "drawable/w4_missing_draw.png")
            Resources.activeTable.registerDrawable(DrawableResource(missingDrawId, format = "png"))
            expect(codec.decode(ImageSource.fromResource(missingDrawId), ImageDecodeOptions())).toBeNull()

            book.dispose()
            imgImpl.dispose()
            dropdown.dispose()
            textImpl.dispose()
            parent.dispose()
        } finally {
            GenericUiHttpClient.resetUpstream()
            ImageLoader.evictFromCache("memory://w4_img_placeholder")
            ImageLoader.evictFromCache("https://w4.swing.test/ok.png")
            ImageLoader.evictFromCache("https://w4.swing.test/missing.png")
        }
    }
}
