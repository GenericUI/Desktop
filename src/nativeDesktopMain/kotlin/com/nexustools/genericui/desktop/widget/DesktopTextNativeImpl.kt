package com.nexustools.genericui.desktop.widget

import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl

/**
 * Shared desktop base implementation of [TextNativeImpl].
 */
open class DesktopTextNativeImpl<out W : DesktopNativeWidget>(
    nativeWidget: W,
    val tagName: String = "span",
    classPrefix: String = ""
) : DesktopBaseNativeImpl<W>(nativeWidget, classPrefix), TextNativeImpl<W> {

    @kotlin.concurrent.Volatile
    protected var textContent: String = ""
    @kotlin.concurrent.Volatile
    protected var maxLinesLimit: Int? = null
    private var cachedBadgePrefix: Byte = -1
    private var cachedIsBadgeRoleAttrVer: Long = -1L
    private var cachedIsBadgeRoleTokensVer: Long = -1L
    private var cachedIsBadgeRoleVal: Boolean = false

    init {
        if ("tagName" !in nativeWidget.attributes) {
            nativeWidget.attributes["tagName"] = tagName
        }
    }

    private fun hasBadgeClassPrefix(): Boolean {
        val cached = cachedBadgePrefix
        if (cached >= 0) return cached == 1.toByte()
        val matched = hasBadgePrefixToken(componentClassPrefix)
        cachedBadgePrefix = if (matched) 1 else 0
        return matched
    }

    private fun hasBadgePrefixToken(prefix: String): Boolean {
        if (prefix.isEmpty()) return false
        var idx = 0
        val len = prefix.length
        while (idx < len) {
            while (idx < len && prefix[idx] == ' ') idx++
            if (idx >= len) break
            var end = idx
            while (end < len && prefix[end] != ' ') end++
            if (end - idx == 5 && prefix.regionMatches(idx, "badge", 0, 5, ignoreCase = true)) {
                return true
            }
            idx = end + 1
        }
        return false
    }

    fun isBadgeRole(): Boolean {
        if (tagName.equals("badge", ignoreCase = true) || hasBadgeClassPrefix()) {
            return true
        }
        val attrVer = nativeWidget.attrWriteVersion
        val tokVer = nativeWidget.classTokensVersion
        if (cachedIsBadgeRoleAttrVer == attrVer && cachedIsBadgeRoleTokensVer == tokVer) {
            return cachedIsBadgeRoleVal
        }
        val role = (nativeWidget.attributes["componentRole"] as? String)?.trim()?.lowercase()
        val computed = if (role == "badge") {
            true
        } else {
            val attrTag = (nativeWidget.attributes["tagName"] as? String)?.trim()?.lowercase()
            attrTag == "badge" || ("badge" in nativeWidget.cachedAllClassTokens)
        }
        cachedIsBadgeRoleAttrVer = attrVer
        cachedIsBadgeRoleTokensVer = tokVer
        cachedIsBadgeRoleVal = computed
        return computed
    }

    private fun normalizedSemanticTag(): String =
        ((nativeWidget.attributes["tagName"] as? String)?.takeIf { it.isNotBlank() } ?: tagName)
            .trim()
            .lowercase()

    fun defaultSemanticFontSizePx(): Float? = when (normalizedSemanticTag()) {
        "h1" -> 32f
        "h2" -> 26f
        "h3" -> 22f
        "h4" -> 18f
        "h5" -> 16f
        "h6" -> 14f
        "small" -> 11f
        else -> null
    }

    fun defaultSemanticFontWeight(): Int? = when (normalizedSemanticTag()) {
        "h1", "h2", "h3", "h4", "h5", "h6", "strong", "b" -> 700
        else -> null
    }

    override fun acceptsTypographyStyles(): Boolean = acceptsAestheticSkinStyles() || !isBadgeRole()

    override fun setText(text: String) {
        if (textContent != text) {
            textContent = text
            nativeWidget.attributes["text"] = text
            nativeWidget.notifyTreeInvalidated()
        }
    }

    override fun getText(): String = textContent

    override fun setMaxLines(maxLines: Int?) {
        if (maxLinesLimit != maxLines) {
            maxLinesLimit = maxLines
            nativeWidget.attributes["maxLines"] = maxLines
            nativeWidget.notifyTreeInvalidated()
        }
    }

    override fun getMaxLines(): Int? = maxLinesLimit
}
