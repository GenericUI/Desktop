package com.nexustools.genericui.windows

import com.nexustools.genericui.desktop.system.DesktopConfigDirectoryHelper
import com.nexustools.genericui.desktop.system.DesktopUserDirectoryNativeImpl

/**
 * Windows (`:desktop:windows`) implementation of [com.nexustools.genericui.nativeimpl.system.UserDirectoryNativeImpl]
 * for [com.nexustools.genericui.util.CacheDirectory], resolving to `%LOCALAPPDATA%\<appName>\Cache[\<subdirectory>]`.
 */
class WindowsCacheDirectoryImpl(
    appName: String = "GenericUI",
    subdirectory: String = ""
) : DesktopUserDirectoryNativeImpl(
    appName = appName,
    subdirectory = subdirectory,
    baseDirectoryPath = DesktopConfigDirectoryHelper.resolveWindowsAppCacheDir(appName),
    fileSeparator = '\\'
) {
    override val usesFileSystemBasePath: Boolean = true
}
