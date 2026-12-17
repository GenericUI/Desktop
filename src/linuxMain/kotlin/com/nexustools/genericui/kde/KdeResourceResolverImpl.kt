package com.nexustools.genericui.kde

import com.nexustools.genericui.linux.LinuxResourceResolverImpl
import com.nexustools.genericui.resources.ResourceID

/**
 * KDE / Qt 6 [LinuxResourceResolverImpl] resolving compiled [ResourceID] handles via ELF
 * `.rodata` tables, `file://` URIs when present on disk, and active resource table entries
 * without synthesizing virtual `qrc:/` URLs.
 */
internal class KdeResourceResolverImpl : LinuxResourceResolverImpl() {

    override fun resolveUrl(resId: ResourceID): String {
        if (isDisposed) return ""
        return super.resolveUrl(resId)
    }
}
