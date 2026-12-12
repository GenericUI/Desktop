package com.nexustools.genericui.swing

import com.nexustools.genericui.system.ClipboardService
import java.awt.AWTError
import java.awt.GraphicsEnvironment
import java.awt.HeadlessException
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.util.concurrent.atomic.AtomicReference

/**
 * JVM Swing/AWT [ClipboardService] delegating to [Toolkit.getDefaultToolkit().systemClipboard]
 * with a deterministic in-memory buffer when running in headless AWT environments.
 */
internal class SwingClipboardService : ClipboardService {
    private val headlessBuffer = AtomicReference<String?>(null)

    @Volatile
    override var isDisposed: Boolean = false
        private set

    override fun getText(): String? {
        check(!isDisposed) { "SwingClipboardService has been disposed." }
        if (GraphicsEnvironment.isHeadless()) {
            return headlessBuffer.get()
        }
        return try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            val contents = clipboard.getContents(null)
            if (contents != null && contents.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                contents.getTransferData(DataFlavor.stringFlavor) as? String
            } else {
                headlessBuffer.get()
            }
        } catch (_: HeadlessException) {
            headlessBuffer.get()
        } catch (_: AWTError) {
            headlessBuffer.get()
        } catch (_: IllegalStateException) {
            headlessBuffer.get()
        } catch (_: SecurityException) {
            headlessBuffer.get()
        }
    }

    override fun setText(text: String) {
        check(!isDisposed) { "SwingClipboardService has been disposed." }
        headlessBuffer.set(text)
        if (GraphicsEnvironment.isHeadless()) {
            return
        }
        try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
        } catch (_: HeadlessException) {
            // Headless environments fall back to headlessBuffer stored above.
        } catch (_: AWTError) {
            // Unavailable AWT toolkit falls back to headlessBuffer stored above.
        } catch (_: IllegalStateException) {
            // Clipboard temporarily locked by another process; headlessBuffer holds last written value.
        } catch (_: SecurityException) {
            // Security manager restriction falls back to headlessBuffer stored above.
        }
    }

    override fun clear() {
        check(!isDisposed) { "SwingClipboardService has been disposed." }
        headlessBuffer.set(null)
        if (GraphicsEnvironment.isHeadless()) {
            return
        }
        try {
            val emptyTransferable = object : Transferable {
                override fun getTransferDataFlavors(): Array<DataFlavor> = emptyArray()
                override fun isDataFlavorSupported(flavor: DataFlavor?): Boolean = false
                override fun getTransferData(flavor: DataFlavor?): Any =
                    throw UnsupportedFlavorException(flavor)
            }
            Toolkit.getDefaultToolkit().systemClipboard.setContents(emptyTransferable, null)
        } catch (_: HeadlessException) {
        } catch (_: AWTError) {
        } catch (_: IllegalStateException) {
        } catch (_: SecurityException) {
        }
    }

    override fun dispose() {
        isDisposed = true
        headlessBuffer.set(null)
    }
}
