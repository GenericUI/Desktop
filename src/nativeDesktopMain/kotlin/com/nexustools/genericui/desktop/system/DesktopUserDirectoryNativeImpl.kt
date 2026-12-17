package com.nexustools.genericui.desktop.system

import com.nexustools.genericui.nativeimpl.system.UserDirectoryNativeImpl
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.genericui.util.UserDirectory
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Shared Desktop (`:desktop:windows`, `:desktop:macos`, `:desktop:gtk`, `:desktop:kde`) implementation
 * of [UserDirectoryNativeImpl] backed by POSIX file I/O ([DesktopConfigDirectoryHelper]), [com.nexustools.knode.KNode.fs]
 * async stream delegation (`usesFileSystemBasePath == true`), and direct POSIX `readdir` directory enumeration.
 */
open class DesktopUserDirectoryNativeImpl(
    override val appName: String,
    override val subdirectory: String = "",
    baseDirectoryPath: String,
    override val fileSeparator: Char
) : UserDirectoryNativeImpl {

    override val usesFileSystemBasePath: Boolean = true

    override val directoryPath: String =
        DesktopConfigDirectoryHelper.appendSubdirectory(baseDirectoryPath, subdirectory, fileSeparator)

    override var isDisposed: Boolean = false
        protected set

    private val lock = KNodePlatformLock()

    init {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        ensureDirectoryExists()
    }

    override fun ensureDirectoryExists(): Boolean = lock.withLock {
        if (isDisposed) return@withLock false
        DesktopConfigDirectoryHelper.ensureDirectoryExists(directoryPath)
    }

    override fun resolveFilePath(fileName: String): String {
        val cleanName = sanitizeFileName(fileName)
        val baseDir = directoryPath.trimEnd('\\', '/')
        return "$baseDir$fileSeparator$cleanName"
    }

    override fun writeBytes(fileName: String, bytes: ByteArray): Boolean {
        if (isDisposed) return false
        val cleanName = sanitizeFileName(fileName)
        val copy = bytes.copyOf()
        return lock.withLock {
            if (isDisposed) return@withLock false
            if (!DesktopConfigDirectoryHelper.ensureDirectoryExists(directoryPath)) {
                return@withLock false
            }
            DesktopConfigDirectoryHelper.writeBytesToFile(resolveFilePath(cleanName), copy)
        }
    }

    override fun readBytes(fileName: String): ByteArray? {
        if (isDisposed) return null
        val cleanName = sanitizeFileName(fileName)
        return lock.withLock {
            if (isDisposed) return@withLock null
            DesktopConfigDirectoryHelper.readBytesFromFile(resolveFilePath(cleanName))
        }
    }

    override fun exists(fileName: String): Boolean {
        if (isDisposed) return false
        val cleanName = sanitizeFileName(fileName)
        return lock.withLock {
            !isDisposed && DesktopConfigDirectoryHelper.fileExists(resolveFilePath(cleanName))
        }
    }

    override fun fileSize(fileName: String): Long {
        if (isDisposed) return 0L
        val cleanName = sanitizeFileName(fileName)
        return lock.withLock {
            if (isDisposed) return@withLock 0L
            val fullPath = resolveFilePath(cleanName)
            if (DesktopConfigDirectoryHelper.fileExists(fullPath)) {
                DesktopConfigDirectoryHelper.fileSize(fullPath)
            } else {
                0L
            }
        }
    }

    override fun delete(fileName: String): Boolean {
        if (isDisposed) return false
        val cleanName = sanitizeFileName(fileName)
        return lock.withLock {
            !isDisposed && DesktopConfigDirectoryHelper.deleteFile(resolveFilePath(cleanName))
        }
    }

    fun rename(fromFileName: String, toFileName: String): Boolean {
        if (isDisposed) return false
        val fromClean = sanitizeFileName(fromFileName)
        val toClean = sanitizeFileName(toFileName)
        return lock.withLock {
            if (isDisposed) return@withLock false
            if (fromClean == toClean) {
                return@withLock DesktopConfigDirectoryHelper.fileExists(resolveFilePath(fromClean))
            }
            if (!DesktopConfigDirectoryHelper.ensureDirectoryExists(directoryPath)) {
                return@withLock false
            }
            DesktopConfigDirectoryHelper.renameFile(
                resolveFilePath(fromClean),
                resolveFilePath(toClean)
            )
        }
    }

    override fun listFiles(): List<String> = lock.withLock {
        if (isDisposed) return@withLock emptyList()
        DesktopConfigDirectoryHelper.listDirectoryFiles(directoryPath)
            .filter { !it.startsWith(".") }
            .sorted()
    }

    override fun clearAll(): Int {
        if (isDisposed) return 0
        return lock.withLock {
            if (isDisposed) return@withLock 0
            val diskEntries = DesktopConfigDirectoryHelper.listDirectoryFiles(directoryPath)
            var removedCount = 0
            for (name in diskEntries) {
                if (name.startsWith(".")) continue
                if (DesktopConfigDirectoryHelper.deleteFile(resolveFilePath(name))) {
                    removedCount++
                }
            }
            val baseDir = directoryPath.trimEnd('\\', '/')
            DesktopConfigDirectoryHelper.deleteFile("$baseDir$fileSeparator.user_dir_manifest")
            removedCount
        }
    }

    override fun totalByteSize(): Long = lock.withLock {
        if (isDisposed) return@withLock 0L
        var total = 0L
        for (name in listFiles()) {
            total += fileSize(name)
        }
        total
    }

    override fun dispose() = lock.withLock {
        isDisposed = true
    }

    private fun sanitizeFileName(raw: String): String =
        UserDirectory.sanitizeFileName(raw).replace("..", "_").ifEmpty { "unnamed" }
}
