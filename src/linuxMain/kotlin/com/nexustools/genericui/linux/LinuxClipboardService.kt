@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.linux

import com.nexustools.genericui.system.ClipboardService
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.EINTR
import platform.posix.STDIN_FILENO
import platform.posix.STDOUT_FILENO
import platform.posix._exit
import platform.posix.close
import platform.posix.dup2
import platform.posix.errno
import platform.posix.execvp
import platform.posix.fork
import platform.posix.getenv
import platform.posix.pipe
import platform.posix.read
import platform.posix.waitpid
import platform.posix.write

/**
 * Linux Wayland/X11 [ClipboardService] supporting `wl-copy`/`wl-paste`, `xclip`, `xsel`,
 * optional toolkit-native clipboard sync, and an in-memory buffer when running headless without
 * an active Wayland or X11 display server.
 */
internal class LinuxClipboardService(
    private val onToolkitSetText: ((String) -> Unit)? = null
) : ClipboardService {

    private val lock = LinuxReentrantLock()
    private var cachedText: String? = null
    private var disposedState: Boolean = false

    override val isDisposed: Boolean
        get() = lock.withLock { disposedState }

    override fun getText(): String? {
        lock.withLock {
            check(!disposedState) { "LinuxClipboardService has been disposed." }
        }
        if (!hasDisplayServer()) {
            return lock.withLock { cachedText }
        }
        val candidates = if (isWaylandSession()) {
            listOf(
                listOf("wl-paste", "--no-newline"),
                listOf("xclip", "-selection", "clipboard", "-o"),
                listOf("xsel", "--clipboard", "--output")
            )
        } else {
            listOf(
                listOf("xclip", "-selection", "clipboard", "-o"),
                listOf("xsel", "--clipboard", "--output"),
                listOf("wl-paste", "--no-newline")
            )
        }
        for (cmd in candidates) {
            val out = runReadCommand(cmd)
            if (out != null) return out
        }
        return lock.withLock { cachedText }
    }

    override fun setText(text: String) {
        lock.withLock {
            check(!disposedState) { "LinuxClipboardService has been disposed." }
            cachedText = text
        }
        onToolkitSetText?.invoke(text)
        if (!hasDisplayServer()) {
            return
        }
        val candidates = if (isWaylandSession()) {
            listOf(
                listOf("wl-copy"),
                listOf("xclip", "-selection", "clipboard", "-i"),
                listOf("xsel", "--clipboard", "--input")
            )
        } else {
            listOf(
                listOf("xclip", "-selection", "clipboard", "-i"),
                listOf("xsel", "--clipboard", "--input"),
                listOf("wl-copy")
            )
        }
        for (cmd in candidates) {
            if (runWriteCommand(cmd, text)) return
        }
    }

    override fun clear() {
        lock.withLock {
            check(!disposedState) { "LinuxClipboardService has been disposed." }
            cachedText = null
        }
        onToolkitSetText?.invoke("")
        if (!hasDisplayServer()) {
            return
        }
        if (isWaylandSession()) {
            runWriteCommand(listOf("wl-copy", "--clear"), "") ||
                runWriteCommand(listOf("xclip", "-selection", "clipboard", "-i"), "")
        } else {
            runWriteCommand(listOf("xclip", "-selection", "clipboard", "-i"), "")
        }
    }

    override fun dispose() {
        lock.withLock {
            disposedState = true
            cachedText = null
        }
    }

    private fun hasDisplayServer(): Boolean =
        !getenv("WAYLAND_DISPLAY")?.toKString().isNullOrBlank() ||
            !getenv("DISPLAY")?.toKString().isNullOrBlank()

    private fun isWaylandSession(): Boolean =
        !getenv("WAYLAND_DISPLAY")?.toKString().isNullOrBlank()

    private fun runReadCommand(args: List<String>): String? = memScoped {
        val fds = allocArray<IntVar>(2)
        if (pipe(fds) != 0) return@memScoped null
        val readFd = fds[0]
        val writeFd = fds[1]
        val argv = allocArray<CPointerVar<ByteVar>>(args.size + 1)
        for (i in args.indices) {
            argv[i] = args[i].cstr.ptr
        }
        argv[args.size] = null
        val exeC = args[0].cstr.ptr
        val pid = fork()
        if (pid < 0) {
            close(readFd)
            close(writeFd)
            return@memScoped null
        }
        if (pid == 0) {
            close(readFd)
            dup2(writeFd, STDOUT_FILENO)
            close(writeFd)
            execvp(exeC, argv)
            _exit(127)
        }
        close(writeFd)
        val out = ArrayList<Byte>()
        val buf = ByteArray(4096)
        buf.usePinned { pinned ->
            while (true) {
                val n = read(readFd, pinned.addressOf(0), buf.size.convert()).toInt()
                if (n > 0) {
                    for (i in 0 until n) out.add(buf[i])
                } else if (n < 0 && errno == EINTR) {
                    continue
                } else {
                    break
                }
            }
        }
        close(readFd)
        val status = alloc<IntVar>()
        while (waitpid(pid, status.ptr, 0) < 0 && errno == EINTR) {
            // retry interrupted waitpid
        }
        val s = status.value
        val exitedOk = (s and 0x7F) == 0 && ((s shr 8) and 0xFF) == 0
        if (!exitedOk) null else out.toByteArray().decodeToString()
    }

    private fun runWriteCommand(args: List<String>, text: String): Boolean = memScoped {
        val fds = allocArray<IntVar>(2)
        if (pipe(fds) != 0) return@memScoped false
        val readFd = fds[0]
        val writeFd = fds[1]
        val argv = allocArray<CPointerVar<ByteVar>>(args.size + 1)
        for (i in args.indices) {
            argv[i] = args[i].cstr.ptr
        }
        argv[args.size] = null
        val exeC = args[0].cstr.ptr
        val pid = fork()
        if (pid < 0) {
            close(readFd)
            close(writeFd)
            return@memScoped false
        }
        if (pid == 0) {
            close(writeFd)
            dup2(readFd, STDIN_FILENO)
            close(readFd)
            execvp(exeC, argv)
            _exit(127)
        }
        close(readFd)
        val bytes = text.encodeToByteArray()
        var offset = 0
        bytes.usePinned { pinned ->
            while (offset < bytes.size) {
                val written = write(writeFd, pinned.addressOf(offset), (bytes.size - offset).convert()).toInt()
                if (written > 0) {
                    offset += written
                } else if (written < 0 && errno == EINTR) {
                    continue
                } else {
                    break
                }
            }
        }
        close(writeFd)
        val status = alloc<IntVar>()
        while (waitpid(pid, status.ptr, 0) < 0 && errno == EINTR) {
            // retry interrupted waitpid
        }
        val s = status.value
        (s and 0x7F) == 0 && ((s shr 8) and 0xFF) == 0
    }
}
