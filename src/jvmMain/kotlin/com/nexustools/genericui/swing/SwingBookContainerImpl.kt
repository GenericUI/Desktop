package com.nexustools.genericui.swing

import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.nativeimpl.document.BookContainerNativeImpl
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.genericui.style.css.StyleSheetRegistry
import java.awt.Color
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Graphics2D
import java.awt.HeadlessException
import java.awt.print.PageFormat
import java.awt.print.Paper
import java.awt.print.Printable
import java.awt.print.PrinterException
import java.awt.print.PrinterJob
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JPanel

internal interface SwingBookPrintHost {
    fun canPrint(component: JComponent): Boolean = !GraphicsEnvironment.isHeadless() && component.isShowing
    fun createPrinterJob(): PrinterJob = PrinterJob.getPrinterJob()
    fun setPrintable(job: PrinterJob, printable: Printable, pageFormat: PageFormat) =
        job.setPrintable(printable, pageFormat)
    fun showPrintDialog(job: PrinterJob): Boolean = job.printDialog()
    fun executePrint(job: PrinterJob) = job.print()
}

private object DefaultSwingBookPrintHost : SwingBookPrintHost

/**
 * Java Swing (`javax.swing.JPanel` + `java.awt.print.PrinterJob`) implementation of [BookContainerNativeImpl].
 *
 * Uses the system's native print dialog (`PrinterJob.printDialog()`), which supports printing to physical
 * printers or saving to PDF via the operating system's native print dialog.
 */
internal class SwingBookContainerImpl internal constructor(
    private val printHost: SwingBookPrintHost
) : SwingBaseContainerNativeImpl(
    JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        background = Color.WHITE
        isOpaque = true
    },
    "book-container"
), BookContainerNativeImpl<JComponent> {

    constructor() : this(DefaultSwingBookPrintHost)

    private var currentPageSize: PrintPageSize = PrintPageSize.A4
    private var currentOrientation: PrintPageOrientation = PrintPageOrientation.PORTRAIT
    private var currentMarginMm: Float = 12f
    private var currentTitle: String = "Document"
    private var printCount: Int = 0
    private val bookStyleSheets = mutableListOf<PrecompiledStyleSheet>()

    init {
        syncStyleSheetProperties()
    }

    override fun setPageSize(
        pageSize: PrintPageSize,
        orientation: PrintPageOrientation,
        marginMm: Float
    ) {
        currentPageSize = pageSize
        currentOrientation = orientation
        currentMarginMm = marginMm
        nativeWidget.putClientProperty("genericui.pageSize", pageSize.cssSize)
        nativeWidget.putClientProperty("genericui.pageOrientation", orientation.cssOrientation)
        nativeWidget.putClientProperty("genericui.marginMm", marginMm)
        nativeWidget.preferredSize = Dimension(
            pageSize.widthPx(96, orientation),
            pageSize.heightPx(96, orientation)
        )
        nativeWidget.revalidate()
    }

    override fun setDocumentTitle(title: String) {
        currentTitle = title
        nativeWidget.putClientProperty("genericui.documentTitle", title)
    }

    override fun addStyleSheet(styleSheet: PrecompiledStyleSheet) {
        val normSource = StyleSheetRegistry.normalizePath(styleSheet.sourcePath)
        val existingIdx = bookStyleSheets.indexOfFirst {
            it === styleSheet ||
                (normSource.isNotEmpty() && StyleSheetRegistry.normalizePath(it.sourcePath) == normSource)
        }
        if (existingIdx >= 0) {
            bookStyleSheets[existingIdx] = styleSheet
        } else {
            bookStyleSheets.add(styleSheet)
        }
        syncStyleSheetProperties()
    }

    override fun removeStyleSheet(styleSheet: PrecompiledStyleSheet) {
        val normSource = StyleSheetRegistry.normalizePath(styleSheet.sourcePath)
        val removed = bookStyleSheets.remove(styleSheet) ||
            bookStyleSheets.removeAll {
                normSource.isNotEmpty() && StyleSheetRegistry.normalizePath(it.sourcePath) == normSource
            }
        if (removed) {
            syncStyleSheetProperties()
        }
    }

    override fun clearStyleSheets() {
        bookStyleSheets.clear()
        syncStyleSheetProperties()
    }

    fun getBookStyleSheets(): List<PrecompiledStyleSheet> = bookStyleSheets.toList()

    private fun syncStyleSheetProperties() {
        val joined = bookStyleSheets.joinToString("\n") { it.sourcePath }
        nativeWidget.putClientProperty("genericui.bookStyleSheets", joined)
    }

    override fun printBook(
        documentTitle: String,
        pageSize: PrintPageSize,
        orientation: PrintPageOrientation,
        marginMm: Float
    ): Boolean {
        currentTitle = documentTitle
        currentPageSize = pageSize
        currentOrientation = orientation
        currentMarginMm = marginMm
        printCount++
        nativeWidget.putClientProperty("genericui.printCount", printCount)
        nativeWidget.putClientProperty("genericui.lastPrintedTitle", documentTitle)

        if (!printHost.canPrint(nativeWidget)) {
            return true
        }

        return try {
            val job = printHost.createPrinterJob()
            job.jobName = documentTitle.ifBlank { "Document" }
            val pageFormat = job.defaultPage()
            pageFormat.orientation = if (orientation == PrintPageOrientation.LANDSCAPE) {
                PageFormat.LANDSCAPE
            } else {
                PageFormat.PORTRAIT
            }
            val paper = Paper()
            val wPt = pageSize.widthPt(false).toDouble()
            val hPt = pageSize.heightPt(false).toDouble()
            val marginPt = ((marginMm / 25.4) * 72.0).coerceAtLeast(0.0)
            paper.setSize(wPt, hPt)
            paper.setImageableArea(
                marginPt,
                marginPt,
                (wPt - marginPt * 2.0).coerceAtLeast(1.0),
                (hPt - marginPt * 2.0).coerceAtLeast(1.0)
            )
            pageFormat.paper = paper

            printHost.setPrintable(
                job,
                Printable { graphics, pf, pageIndex ->
                    val pageComponents = nativeWidget.components
                    val totalPages = pageComponents.size.coerceAtLeast(1)
                    if (pageIndex >= totalPages) {
                        return@Printable Printable.NO_SUCH_PAGE
                    }
                    val g2d = graphics as Graphics2D
                    g2d.translate(pf.imageableX, pf.imageableY)
                    val targetComp = if (pageComponents.isNotEmpty()) pageComponents[pageIndex] else nativeWidget
                    val compW = targetComp.width.coerceAtLeast(1).toDouble()
                    val compH = targetComp.height.coerceAtLeast(1).toDouble()
                    val scaleX = pf.imageableWidth / compW
                    val scaleY = pf.imageableHeight / compH
                    val scale = minOf(scaleX, scaleY)
                    g2d.scale(scale, scale)
                    targetComp.printAll(g2d)
                    Printable.PAGE_EXISTS
                },
                pageFormat
            )

            if (printHost.showPrintDialog(job)) {
                printHost.executePrint(job)
                true
            } else {
                false
            }
        } catch (ex: PrinterException) {
            System.err.println("SwingBookContainerImpl: printing failed: ${ex.message}")
            false
        } catch (ex: HeadlessException) {
            System.err.println("SwingBookContainerImpl: printing unavailable in headless environment: ${ex.message}")
            false
        } catch (ex: SecurityException) {
            System.err.println("SwingBookContainerImpl: printing denied: ${ex.message}")
            false
        }
    }
}
