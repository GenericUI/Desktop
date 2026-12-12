package com.nexustools.genericui.kde

import com.nexustools.genericui.linux.LinuxResourceResolverImpl
import com.nexustools.genericui.resources.ResourceID

/**
 * KDE / Qt 6 [LinuxResourceResolverImpl] resolving compiled [ResourceID] handles to Qt resource
 * URLs (`qrc:/<canonicalRelativePath>`) when embedded in ELF `.rodata`, `file://` URIs when
 * present on disk, or [LinuxResourceResolverImpl] fallbacks, while streaming raw bytes natively
 * from ELF `.rodata` / filesystem without intermediate URI roundtrips.
 */
class KdeResourceResolverImpl : LinuxResourceResolverImpl() {

    override fun resolveUrl(resId: ResourceID): String {
        if (isDisposed) return ""
        if (hasEmbeddedResource(resId)) {
            return "qrc:/${resId.canonicalRelativePath.trimStart('/')}"
        }
        findResourceDiskPath(resId)?.let { return "file://$it" }
        return super.resolveUrl(resId)
    }
}
