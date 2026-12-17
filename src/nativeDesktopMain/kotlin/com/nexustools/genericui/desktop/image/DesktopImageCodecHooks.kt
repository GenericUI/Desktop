package com.nexustools.genericui.desktop.image

import com.nexustools.genericui.desktop.system.DesktopConfigDirectoryHelper
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.cache.ImageCacheManager

/**
 * Shared desktop codec registration wiring [DesktopLibJpegImageCodecImpl] into
 * [ImageLoader.activeNativeCodec] and registering OS file and resource readers on
 * [ImageCacheManager] for `:windows`, `:macos`, `:gtk`, and `:kde`.
 */
object DesktopImageCodecHooks {

    var activeDesktopBackend: String = "Desktop"
        private set

    var activeCodec: DesktopLibJpegImageCodecImpl? = null
        private set

    fun installLocalResourceReader() {
        if (ImageCacheManager.localResourceReaderHook == null) {
            ImageCacheManager.localResourceReaderHook = { uriOrPath ->
                DesktopConfigDirectoryHelper.readResourceOrLocalFile(uriOrPath)
            }
        }
    }

    fun install(backendName: String): DesktopLibJpegImageCodecImpl {
        activeDesktopBackend = backendName
        installLocalResourceReader()
        val codec = DesktopLibJpegImageCodecImpl("$backendName Native Image Loader + libjpeg-turbo/libpng/libwebp")
        activeCodec = codec
        ImageLoader.activeNativeCodec = codec
        return codec
    }
}
