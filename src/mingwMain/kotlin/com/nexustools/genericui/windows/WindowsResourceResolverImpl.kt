@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.windows

import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.DefaultResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.modules.stream.KNodeStream
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.wcstr
import platform.windows.FindResourceW
import platform.windows.GetModuleHandleW
import platform.windows.HMODULE
import platform.windows.LoadResource
import platform.windows.LockResource
import platform.windows.SizeofResource

/**
 * Windows (`:desktop:windows`) implementation of [com.nexustools.genericui.resources.ResourceResolverNativeImpl]
 * that resolves embedded Win32 `RT_RCDATA` resources by prefix-free [ResourceID.nativeResourceKey]
 * from either the owning module DLL (`GetModuleHandleW("<nativeLibraryGroupId>.dll")`) or the host
 * executable (`GetModuleHandleW(null)`), falling back to legacy numeric [ResourceID.win32ResourceId]
 * and [DefaultResourceResolverNativeImpl].
 */
open class WindowsResourceResolverImpl : DefaultResourceResolverNativeImpl() {

    override fun resolveBytes(resId: ResourceID): ByteArray? {
        loadEmbeddedResourceBytes(resId)?.let { return it }
        return super.resolveBytes(resId)
    }

    override fun resolveUrl(resId: ResourceID): String {
        val resolvedModuleName = resId.nativeLibraryGroupId.trim().ifEmpty { "app" }
        val key = resId.nativeResourceKey.trim()
        if (key.isNotEmpty() && findStringResourceHandle(resId, key) != null) {
            return "$resolvedModuleName:$key"
        }
        if (findNumericResourceHandle(resId) != null) {
            return "rc://${resId.win32ResourceId}/${resId.name}"
        }
        return super.resolveUrl(resId)
    }

    override suspend fun openResourceStream(resId: ResourceID): KNodeReadable? {
        val rawBytes = resolveBytes(resId)
        if (rawBytes != null) {
            return KNodeStream.readableFromBytes(rawBytes)
        }
        val rawText = Resources.activeTable.getStringOrNull(resId)
        if (rawText != null) {
            return KNodeStream.readableFromBuffer(KNodeBuffer.from(rawText))
        }
        return null
    }

    private fun candidateModules(resId: ResourceID): List<HMODULE?> =
        candidateModulesForGroup(resId.nativeLibraryGroupId)

    private fun candidateModulesForGroup(groupIdRaw: String): List<HMODULE?> {
        val groupId = groupIdRaw.trim()
        if (groupId.isEmpty() || groupId.equals("app", ignoreCase = true)) {
            return listOf(GetModuleHandleW(null))
        }
        val dllHandle = memScoped {
            GetModuleHandleW("$groupId.dll")
        }
        val exeHandle = GetModuleHandleW(null)
        return if (dllHandle != null && dllHandle != exeHandle) {
            listOf(dllHandle, exeHandle)
        } else {
            listOf(exeHandle)
        }
    }

    internal fun parseEmbeddedResourceKey(raw: String): Pair<String, String>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("res://", ignoreCase = true)) {
            val key = trimmed.substring(6).trim().trimStart('/')
            return if (key.isNotEmpty()) "app" to key else null
        }
        val colon = trimmed.indexOf(':')
        if (colon <= 0) return null
        val group = trimmed.substring(0, colon)
        val key = trimmed.substring(colon + 1).trim()
        if (group.length < 2 || '/' in group || '\\' in group) return null
        if (group.lowercase() in setOf("file", "http", "https", "data", "blob")) return null
        if (key.isEmpty() || key.startsWith("//")) return null
        return group to key
    }

    internal open fun lookupEmbeddedResourceBytes(group: String, key: String): ByteArray? =
        lookupEmbeddedBytes(key, group)

    internal open fun lookupEmbeddedBytes(key: String, group: String = "app"): ByteArray? {
        val normalizedKey = key.trim()
        if (normalizedKey.isEmpty()) return null
        val typePtr = WIN32_RT_RCDATA.toCPointer<UShortVar>()
        val candidateKeys = if (normalizedKey != normalizedKey.uppercase()) {
            listOf(normalizedKey, normalizedKey.uppercase())
        } else {
            listOf(normalizedKey)
        }
        for (hModule in candidateModulesForGroup(group)) {
            for (k in candidateKeys) {
                val found = memScoped {
                    FindResourceW(hModule, k.wcstr.ptr, typePtr)
                }
                if (found != null) {
                    val size = SizeofResource(hModule, found).toInt()
                    if (size <= 0) return null
                    val hResData = LoadResource(hModule, found) ?: return null
                    val lockedPtr = LockResource(hResData)?.reinterpret<ByteVar>() ?: return null
                    return lockedPtr.readBytes(size)
                }
            }
        }
        return null
    }

    private fun findStringResourceHandle(resId: ResourceID, key: String): Pair<HMODULE?, platform.windows.HRSRC>? {
        val typePtr = WIN32_RT_RCDATA.toCPointer<UShortVar>()
        val candidateKeys = if (key != key.uppercase()) listOf(key, key.uppercase()) else listOf(key)
        for (hModule in candidateModules(resId)) {
            for (k in candidateKeys) {
                val found = memScoped {
                    FindResourceW(hModule, k.wcstr.ptr, typePtr)
                }
                if (found != null) return hModule to found
            }
        }
        return null
    }

    private fun findNumericResourceHandle(resId: ResourceID): Pair<HMODULE?, platform.windows.HRSRC>? {
        val namePtr = (resId.win32ResourceId.toLong() and 0xFFFFL).toCPointer<UShortVar>()
        val typePtr = WIN32_RT_RCDATA.toCPointer<UShortVar>()
        for (hModule in candidateModules(resId)) {
            val found = FindResourceW(hModule, namePtr, typePtr)
            if (found != null) return hModule to found
        }
        return null
    }

    private fun loadEmbeddedResourceBytes(resId: ResourceID): ByteArray? {
        val key = resId.nativeResourceKey.trim()
        val match = (if (key.isNotEmpty()) findStringResourceHandle(resId, key) else null)
            ?: findNumericResourceHandle(resId)
            ?: return null
        val (hModule, hResInfo) = match
        val size = SizeofResource(hModule, hResInfo).toInt()
        if (size <= 0) return null
        val hResData = LoadResource(hModule, hResInfo) ?: return null
        val lockedPtr = LockResource(hResData)?.reinterpret<ByteVar>() ?: return null
        return lockedPtr.readBytes(size)
    }

    companion object {
        private const val WIN32_RT_RCDATA: Long = 10L
    }
}
