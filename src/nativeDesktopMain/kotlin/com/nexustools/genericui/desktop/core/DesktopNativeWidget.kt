package com.nexustools.genericui.desktop.core

import com.nexustools.genericui.component.layout.ContainerStackingMode
import com.nexustools.genericui.desktop.dialog.DesktopDialogWindowNativeImpl
import com.nexustools.genericui.desktop.dock.DesktopDockWindowNativeImpl
import com.nexustools.genericui.desktop.shell.DesktopWindowNativeImpl
import com.nexustools.genericui.enums.ui.GlassSurfaceStyle
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.system.surface.SystemInteractiveSurfaceSpec
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Base desktop native widget handle model encapsulating a platform-specific native pointer/handle
 * (`HWND` on Win32, `NSView*`/`NSWindow*` on macOS AppKit, `GtkWidget*` on GTK4, `QWidget*` on KDE),
 * native toolkit widget class name, property map, and child widget hierarchy.
 */
open class DesktopNativeWidget(
    val backendToolkit: String,
    val nativeClassName: String,
    val nativePointer: Long = nextPointerId()
) {
    var visible: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                selfStructuralLayoutAttrVersion++
                selfInteriorLayoutAttrVersion++
                bumpAttrMutationVersion()
            }
        }
    var enabled: Boolean = true
    var focusable: Boolean = true
    var opacity: Float = 1.0f
    var tooltipText: String? = null
    var preferredSize: Size? = null
        set(value) {
            if (field != value) {
                field = value
                selfStructuralLayoutAttrVersion++
                selfInteriorLayoutAttrVersion++
                bumpAttrMutationVersion()
            }
        }
    var bounds: Rect = Rect(0f, 0f, 0f, 0f)
    var padding: EdgeInsets = EdgeInsets.ZERO
        set(value) {
            if (field != value) {
                field = value
                selfStructuralLayoutAttrVersion++
                selfInteriorLayoutAttrVersion++
                bumpAttrMutationVersion()
            }
        }
    var glassSurfaceStyle: GlassSurfaceStyle = GlassSurfaceStyle.NONE
    var glassSurfaceCornerRadiusPx: Float? = null
    var isFloatingGlassChrome: Boolean = false
    var margin: EdgeInsets = EdgeInsets.ZERO
        set(value) {
            if (field != value) {
                field = value
                selfStructuralLayoutAttrVersion++
                selfInteriorLayoutAttrVersion++
                bumpAttrMutationVersion()
            }
        }
    var disposed: Boolean = false
        set(value) {
            field = value
            if (value) {
                removeActiveVBlankWidget(this)
                onDisposed()
            }
        }

    private val attrLock = KNodePlatformLock()

    private inline fun <T> withAttrLock(block: () -> T): T = attrLock.withLock(block)

    private val backingAttributes: LinkedHashMap<String, Any?> = linkedMapOf("antialiasing" to true)
    private var rawAttrWriteVersion: Long = 0L
    internal val attrWriteVersion: Long
        get() = rawAttrWriteVersion
    internal var classTokensVersion: Long = 0L
    private var cachedAttrSnapshotVer: Long = -1L
    private var cachedAttrSnapshot: Map<String, Any?> = emptyMap()
    private var cachedStringAttrVer: Long = -1L
    private var cachedStringAttrs: Map<String, String> = emptyMap()
    internal var cachedNormalizedTagName: String? = null
    internal var cachedNormalizedTagVer: Long = -1L

    fun resolveNormalizedTagName(computeRaw: () -> String): String {
        val ver = rawAttrWriteVersion
        val cached = cachedNormalizedTagName
        if (cached != null && cachedNormalizedTagVer == ver) {
            return cached
        }
        val normalized = computeRaw().trim().lowercase().removePrefix("genericui:")
        cachedNormalizedTagName = normalized
        cachedNormalizedTagVer = ver
        return normalized
    }

    internal fun putQuietVisualAttr(key: String, value: Any?) {
        withAttrLock {
            val existed = backingAttributes.containsKey(key)
            val old = backingAttributes.put(key, value)
            if (!existed || old != value) {
                rawAttrWriteVersion++
            }
            updateFastAttrFlagsLocked(key)
        }
    }

    private fun updateFastAttrFlagsLocked(key: String) {
        when (key) {
            "nativeImpl", "genericuiWindowRootHost" -> {
                val impl = backingAttributes["nativeImpl"]
                cachedNativeImpl = impl
                isWindowRootHostFlag = backingAttributes["genericuiWindowRootHost"] == true ||
                    impl is DesktopWindowNativeImpl<*> ||
                    impl is DesktopDialogWindowNativeImpl<*> ||
                    impl is DesktopDockWindowNativeImpl<*>
            }
            "data-style-engine" -> {
                cachedStyleEngineMode = when (backingAttributes["data-style-engine"]?.toString()?.trim()?.lowercase()) {
                    "custom" -> 1
                    "native" -> 2
                    else -> 0
                }
            }
            "mountedInTitleBar" -> {
                isMountedInTitleBar = backingAttributes["mountedInTitleBar"] == true
            }
            "contentOffsetY" -> {
                contentOffsetY = (backingAttributes["contentOffsetY"] as? Int) ?: 0
            }
            "appleGlassOverlayTop" -> {
                cachedGlassOverlayTop = ((backingAttributes["appleGlassOverlayTop"] as? Number)?.toFloat() ?: 0f).coerceAtLeast(0f)
            }
            "appleGlassOverlayBottom" -> {
                cachedGlassOverlayBottom = ((backingAttributes["appleGlassOverlayBottom"] as? Number)?.toFloat() ?: 0f).coerceAtLeast(0f)
            }
            "appleGlassOverlayLeft" -> {
                cachedGlassOverlayLeft = ((backingAttributes["appleGlassOverlayLeft"] as? Number)?.toFloat() ?: 0f).coerceAtLeast(0f)
            }
            "appleGlassOverlayRight" -> {
                cachedGlassOverlayRight = ((backingAttributes["appleGlassOverlayRight"] as? Number)?.toFloat() ?: 0f).coerceAtLeast(0f)
            }
            "appleAutoGlassInsetTop" -> {
                cachedAutoGlassInsetTop = (backingAttributes["appleAutoGlassInsetTop"] as? Number)?.toFloat() ?: Float.NaN
            }
            "appleAutoGlassInsetBottom" -> {
                cachedAutoGlassInsetBottom = (backingAttributes["appleAutoGlassInsetBottom"] as? Number)?.toFloat() ?: Float.NaN
            }
            "appleAutoGlassInsetLeft" -> {
                cachedAutoGlassInsetLeft = (backingAttributes["appleAutoGlassInsetLeft"] as? Number)?.toFloat() ?: Float.NaN
            }
            "appleAutoGlassInsetRight" -> {
                cachedAutoGlassInsetRight = (backingAttributes["appleAutoGlassInsetRight"] as? Number)?.toFloat() ?: Float.NaN
            }
            "darkTheme", "data-bs-theme" -> {
                val attrTheme = backingAttributes["darkTheme"] as? Boolean
                cachedThemeOverride = when {
                    attrTheme == true -> 1
                    attrTheme == false -> 2
                    else -> when ((backingAttributes["data-bs-theme"] as? String)?.trim()?.lowercase()) {
                        "dark" -> 1
                        "light" -> 2
                        else -> 0
                    }
                }
            }
            "cursor", "customCursor" -> {
                hasCursorAttr = backingAttributes["cursor"] != null || backingAttributes["customCursor"] != null
            }
            "transform", "transform2D" -> {
                hasTransformAttribute = backingAttributes["transform"] != null || backingAttributes["transform2D"] != null
            }
            "backdrop-filter", "-webkit-backdrop-filter", "backdropFilter", "backdropBlurPx" -> {
                hasBackdropOverrideAttr = backingAttributes["backdrop-filter"] != null ||
                    backingAttributes["-webkit-backdrop-filter"] != null ||
                    backingAttributes["backdropFilter"] != null ||
                    backingAttributes["backdropBlurPx"] != null
            }
            "chromiumTabFillet" -> {
                hasChromiumTabFilletAttr = backingAttributes["chromiumTabFillet"] == true
            }
            "styledVisuals" -> {
                cachedStyledVisuals = backingAttributes["styledVisuals"]
            }
            else -> if (isLayoutStringAttrKey(key)) {
                hasAnyLayoutStringAttr = if (backingAttributes[key] != null) {
                    true
                } else {
                    backingAttributes.entries.any { it.value != null && isLayoutStringAttrKey(it.key) }
                }
            }
        }
        if (key == "flexDirection") {
            cachedFlexDirectionAttr = when (val raw = backingAttributes["flexDirection"]) {
                is com.nexustools.genericui.enums.bootstrap.FlexDirection -> raw
                is String -> when {
                    raw.trim().equals("column", ignoreCase = true) -> com.nexustools.genericui.enums.bootstrap.FlexDirection.COLUMN
                    raw.trim().equals("column-reverse", ignoreCase = true) ||
                        raw.trim().equals("column_reverse", ignoreCase = true) -> com.nexustools.genericui.enums.bootstrap.FlexDirection.COLUMN_REVERSE
                    raw.trim().equals("row", ignoreCase = true) -> com.nexustools.genericui.enums.bootstrap.FlexDirection.ROW
                    raw.trim().equals("row-reverse", ignoreCase = true) ||
                        raw.trim().equals("row_reverse", ignoreCase = true) -> com.nexustools.genericui.enums.bootstrap.FlexDirection.ROW_REVERSE
                    else -> null
                }
                else -> null
            }
        }
        if (key == "data-stacking-mode" || key == "isLayeredHost") {
            val mode = backingAttributes["data-stacking-mode"]?.toString()?.trim()
            val layered = backingAttributes["isLayeredHost"]
            cachedIsLayeredAttr = (mode != null && mode.equals("layered", ignoreCase = true)) ||
                layered == true ||
                (layered != null && layered.toString().equals("true", ignoreCase = true))
        }
    }

    private fun isLayoutStringAttrKey(key: String): Boolean = when (key) {
        "display", "flexDirection", "flexWrap", "justifyContent", "alignItems",
        "position", "zIndex", "aspectRatio",
        "styleWidth", "styleHeight", "styleMinWidth", "styleMinHeight", "styleMaxWidth", "styleMaxHeight",
        "styleTop", "styleRight", "styleBottom", "styleLeft",
        "flexGrow", "flexShrink", "flexBasis", "gapPx", "rowGapPx", "columnGapPx",
        "data-genericui-tag", "tagName", "htmlTag",
        "spacerFill", "spacerWeight", "spacerWidthPx", "spacerHeightPx",
        "data-stack-weight", "data-stack-aspect-ratio", "data-stack-shrink-cross",
        "borderWidthPx", "isLayeredHost", "layerSizingMode", "layerRole", "layerAlignment",
        "layerOffsetXPx", "offsetXPx", "layerOffsetYPx", "offsetYPx",
        "layerLeftPercent", "leftPercent", "layerTopPercent", "topPercent",
        "layerRightPx", "rightPx", "layerBottomPx", "bottomPx", "layerZIndex" -> true
        else -> false
    }

    fun snapshotAttributesMap(): Map<String, Any?> = withAttrLock {
        if (cachedAttrSnapshotVer == rawAttrWriteVersion) {
            cachedAttrSnapshot
        } else {
            val copy = LinkedHashMap(backingAttributes)
            cachedAttrSnapshot = copy
            cachedAttrSnapshotVer = rawAttrWriteVersion
            copy
        }
    }

    fun snapshotStringAttributesMap(): Map<String, String> = withAttrLock {
        if (cachedStringAttrVer == rawAttrWriteVersion) {
            cachedStringAttrs
        } else {
            val out = LinkedHashMap<String, String>()
            for ((k, v) in backingAttributes.entries) {
                when (v) {
                    is String -> out[k] = v
                    is Number -> out[k] = v.toString()
                    is Boolean -> out[k] = v.toString()
                    is com.nexustools.genericui.style.css.CssLength -> out[k] = when {
                        v.isAuto -> "auto"
                        v.isNone -> "none"
                        else -> "${v.value}${v.unit.symbol}"
                    }
                    is com.nexustools.genericui.style.css.CssAspectRatio -> out[k] = v.numericRatio.toString()
                }
            }
            cachedStringAttrs = out
            cachedStringAttrVer = rawAttrWriteVersion
            out
        }
    }

    val attributes: MutableMap<String, Any?> = object : MutableMap<String, Any?> {
        override val size: Int
            get() = withAttrLock { backingAttributes.size }

        override fun isEmpty(): Boolean =
            withAttrLock { backingAttributes.isEmpty() }

        override fun containsKey(key: String): Boolean =
            withAttrLock { backingAttributes.containsKey(key) }

        override fun containsValue(value: Any?): Boolean =
            withAttrLock { backingAttributes.containsValue(value) }

        override fun get(key: String): Any? =
            withAttrLock { backingAttributes[key] }

        override val keys: MutableSet<String>
            get() = withAttrLock { LinkedHashSet(backingAttributes.keys) }

        override val values: MutableCollection<Any?>
            get() = withAttrLock { ArrayList(backingAttributes.values) }

        override val entries: MutableSet<MutableMap.MutableEntry<String, Any?>>
            get() = withAttrLock { LinkedHashMap(backingAttributes).entries }

        override fun putAll(from: Map<out String, Any?>) {
            for ((k, v) in from) {
                put(k, v)
            }
        }

        override fun put(key: String, value: Any?): Any? {
            var changed = false
            var ownerForViewportSync: DesktopBaseNativeImpl<*>? = null
            val prev = withAttrLock {
                val existed = backingAttributes.containsKey(key)
                val old = backingAttributes.put(key, value)
                if (!existed || old != value) {
                    rawAttrWriteVersion++
                    changed = true
                }
                if (changed && (key == "computedStyle" || key == "componentStyle")) {
                    ownerForViewportSync = backingAttributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
                }
                updateFastAttrFlagsLocked(key)
                old
            }
            if (changed && key == "data-style-engine") {
                ++globalStyleEngineMutationVersion
            }
            if (changed) {
                if (!isLayoutOutputOnlyKey(key) && !isBoxOffsetOnlyLayoutKey(key)) {
                    selfVisualAttrVersion++
                }
                if (!isLayoutOutputOnlyKey(key) && !isVisualOnlyAttrKey(key)) {
                    if (!isBoxOffsetOnlyLayoutKey(key)) {
                        selfStructuralLayoutAttrVersion++
                    }
                    if (!isPositionOffsetOnlyLayoutKey(key)) {
                        selfInteriorLayoutAttrVersion++
                    }
                    bumpAttrMutationVersion()
                }
            }
            ownerForViewportSync?.syncViewportDependencyRegistration()
            if (key == "vblankDispatch") {
                syncVBlankRegistration(value)
            }
            if (key == "systemInteractiveSurfaceSpec" && !suppressSystemSpecAutoSync) {
                if (value is SystemInteractiveSurfaceSpec) {
                    interactiveSurfaceSpec = DesktopInteractiveSurfaceSpec.fromSystemSpec(value)
                } else if (value == null) {
                    interactiveSurfaceSpec = null
                }
            }
            if (
                key == "data-stacking-mode" ||
                key == "isIsolatedStageSubtreeRoot" ||
                key == "systemInteractiveSurfaceSpec"
            ) {
                resetOverlaySubtreeFlagRecursive()
            }
            return prev
        }

        override fun remove(key: String): Any? {
            var hadKey = false
            var ownerForViewportSync: DesktopBaseNativeImpl<*>? = null
            val prev = withAttrLock {
                hadKey = backingAttributes.containsKey(key)
                val old = backingAttributes.remove(key)
                if (hadKey) {
                    rawAttrWriteVersion++
                }
                if (hadKey && (key == "computedStyle" || key == "componentStyle")) {
                    ownerForViewportSync = backingAttributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
                }
                updateFastAttrFlagsLocked(key)
                old
            }
            if (hadKey && key == "data-style-engine") {
                ++globalStyleEngineMutationVersion
            }
            if (hadKey) {
                if (!isLayoutOutputOnlyKey(key) && !isBoxOffsetOnlyLayoutKey(key)) {
                    selfVisualAttrVersion++
                }
                if (prev != null && !isLayoutOutputOnlyKey(key) && !isVisualOnlyAttrKey(key)) {
                    if (!isBoxOffsetOnlyLayoutKey(key)) {
                        selfStructuralLayoutAttrVersion++
                    }
                    if (!isPositionOffsetOnlyLayoutKey(key)) {
                        selfInteriorLayoutAttrVersion++
                    }
                    bumpAttrMutationVersion()
                }
            }
            ownerForViewportSync?.syncViewportDependencyRegistration()
            if (key == "vblankDispatch") {
                syncVBlankRegistration(null)
            }
            if (key == "systemInteractiveSurfaceSpec" && !suppressSystemSpecAutoSync) {
                interactiveSurfaceSpec = null
            }
            if (
                key == "data-stacking-mode" ||
                key == "isIsolatedStageSubtreeRoot" ||
                key == "systemInteractiveSurfaceSpec"
            ) {
                resetOverlaySubtreeFlagRecursive()
            }
            return prev
        }

        override fun clear() {
            var hadStyleEngine = false
            var ownerForViewportSync: DesktopBaseNativeImpl<*>? = null
            withAttrLock {
                if (backingAttributes.isNotEmpty()) {
                    rawAttrWriteVersion++
                }
                hadStyleEngine = backingAttributes.containsKey("data-style-engine")
                if (backingAttributes.containsKey("computedStyle") || backingAttributes.containsKey("componentStyle")) {
                    ownerForViewportSync = backingAttributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
                }
                hasTransformAttribute = false
                hasBackdropOverrideAttr = false
                hasChromiumTabFilletAttr = false
                cachedStyledVisuals = null
                hasAnyLayoutStringAttr = false
                cachedNativeImpl = null
                isWindowRootHostFlag = false
                cachedStyleEngineMode = 0
                isMountedInTitleBar = false
                contentOffsetY = 0
                cachedGlassOverlayTop = 0f
                cachedGlassOverlayBottom = 0f
                cachedGlassOverlayLeft = 0f
                cachedGlassOverlayRight = 0f
                cachedAutoGlassInsetTop = Float.NaN
                cachedAutoGlassInsetBottom = Float.NaN
                cachedAutoGlassInsetLeft = Float.NaN
                cachedAutoGlassInsetRight = Float.NaN
                cachedIsLayeredAttr = false
                cachedFlexDirectionAttr = null
                cachedThemeOverride = 0
                hasCursorAttr = false
                backingAttributes.clear()
            }
            if (hadStyleEngine) {
                ++globalStyleEngineMutationVersion
            }
            selfVisualAttrVersion++
            selfStructuralLayoutAttrVersion++
            selfInteriorLayoutAttrVersion++
            bumpAttrMutationVersion()
            ownerForViewportSync?.syncViewportDependencyRegistration()
            syncVBlankRegistration(null)
            resetOverlaySubtreeFlagRecursive()
        }
    }

    private fun isBoxOffsetOnlyLayoutKey(key: String): Boolean =
        key == "styleWidth" || key == "styleHeight" ||
            key == "styleTop" || key == "styleRight" ||
            key == "styleBottom" || key == "styleLeft" ||
            key == "top" || key == "left" ||
            key == "layerLeftPercent" || key == "layerTopPercent"

    private fun isPositionOffsetOnlyLayoutKey(key: String): Boolean =
        key == "styleTop" || key == "styleRight" ||
            key == "styleBottom" || key == "styleLeft" ||
            key == "top" || key == "left" ||
            key == "layerLeftPercent" || key == "layerTopPercent"

    private fun isLayoutOutputOnlyKey(key: String): Boolean =
        key == "scrollX" ||
            key == "scrollY" ||
            key == "scrollWidth" ||
            key == "scrollHeight" ||
            key == "hovered" ||
            key == "focused" ||
            key == "activePressed" ||
            key == "vblankDispatch" ||
            key == "contentOffsetX" ||
            key == "contentOffsetY" ||
            key == "tabContentOffsetX" ||
            key == "tabContentOffsetY" ||
            key == "resolvedTransform" ||
            key == "layoutBackendTarget" ||
            key == "firstActiveIndex" ||
            key == "lastActiveIndex" ||
            key == "leadingSpacerPx" ||
            key == "trailingSpacerPx" ||
            key == "totalContentExtentPx" ||
            key == "hostSyncedScrollOffsetPx" ||
            key == "hostSyncedScrollVer" ||
            key == "appleAutoGlassInsetTop" ||
            key == "appleAutoGlassInsetBottom" ||
            key == "appleAutoGlassInsetLeft" ||
            key == "appleAutoGlassInsetRight" ||
            key == "appleGlassOverlayTop" ||
            key == "appleGlassOverlayBottom" ||
            key == "appleGlassOverlayLeft" ||
            key == "appleGlassOverlayRight" ||
            key == "usesAppKitAlignmentRect" ||
            isPureMetadataAttribute(key)

    private fun isVisualOnlyAttrKey(key: String): Boolean =
        key == "computedStyle" ||
            key == "componentStyle" ||
            key == "styleSnapshot" ||
            key == "styledVisuals" ||
            key == "styledContainerVisuals" ||
            key == "styledButtonVisuals" ||
            key == "styledComponentVisuals" ||
            key == "styledTextInputVisuals" ||
            key == "baseVisuals" ||
            key == "hoverVisuals" ||
            key == "focusVisuals" ||
            key == "activeVisuals" ||
            key == "disabledVisuals" ||
            key == "backgroundColor" ||
            key == "backgroundGradient" ||
            key == "backgroundImageUrl" ||
            key == "textColor" ||
            key == "accentColor" ||
            key == "borderColor" ||
            key == "borderRadiusPx" ||
            key == "borderStyle" ||
            key == "boxShadow" ||
            key == "boxShadowColor" ||
            key == "boxShadowBlurPx" ||
            key == "focusRingColor" ||
            key == "focusRingWidthPx" ||
            key == "textShadow" ||
            key == "backdropFilter" ||
            key == "backdropBlurPx" ||
            key == "cssFilter" ||
            key == "opacity" ||
            key == "cursor" ||
            key == "customCursor" ||
            key == "pointerEvents" ||
            key == "transition" ||
            key == "hardwareLayerCached" ||
            key == "animatedBuffer" ||
            key == "animatedFrameState" ||
            key == "useSystemControlAppearance" ||
            key == "iconBuffer" ||
            key == "antialiasing" ||
            isPureMetadataAttribute(key)

    @Suppress("UNCHECKED_CAST")
    var vblankDispatch: ((Double?) -> Unit)?
        get() = withAttrLock { backingAttributes["vblankDispatch"] } as? ((Double?) -> Unit)
        set(value) {
            if (value != null) {
                attributes["vblankDispatch"] = value
            } else {
                attributes.remove("vblankDispatch")
            }
        }

    var cachedAllClassTokens: Set<String> = emptySet()
    var hasResponsiveLayoutClass: Boolean = false
    var hasFragmentClassToken: Boolean = false
    var hasHeightUtilityClass: Boolean = false
    var hasWidthUtilityClass: Boolean = false
    var hasRootConstraintUtilityClass: Boolean = false
    var hasTransformAttribute: Boolean = false
    var hasBackdropOverrideAttr: Boolean = false
    var hasChromiumTabFilletAttr: Boolean = false
    var cachedStyledVisuals: Any? = null
    var hasAnyLayoutStringAttr: Boolean = false
    @kotlin.concurrent.Volatile
    internal var cachedNativeImpl: Any? = null
    @kotlin.concurrent.Volatile
    internal var isWindowRootHostFlag: Boolean = false
    @kotlin.concurrent.Volatile
    internal var cachedStyleEngineMode: Byte = 0
    @kotlin.concurrent.Volatile
    internal var isMountedInTitleBar: Boolean = false
    @kotlin.concurrent.Volatile
    internal var contentOffsetY: Int = 0
    @kotlin.concurrent.Volatile
    internal var cachedGlassOverlayTop: Float = 0f
    @kotlin.concurrent.Volatile
    internal var cachedGlassOverlayBottom: Float = 0f
    @kotlin.concurrent.Volatile
    internal var cachedGlassOverlayLeft: Float = 0f
    @kotlin.concurrent.Volatile
    internal var cachedGlassOverlayRight: Float = 0f
    @kotlin.concurrent.Volatile
    internal var cachedAutoGlassInsetTop: Float = Float.NaN
    @kotlin.concurrent.Volatile
    internal var cachedAutoGlassInsetBottom: Float = Float.NaN
    @kotlin.concurrent.Volatile
    internal var cachedAutoGlassInsetLeft: Float = Float.NaN
    @kotlin.concurrent.Volatile
    internal var cachedAutoGlassInsetRight: Float = Float.NaN
    @kotlin.concurrent.Volatile
    internal var cachedIsLayeredAttr: Boolean = false
    @kotlin.concurrent.Volatile
    internal var cachedFlexDirectionAttr: com.nexustools.genericui.enums.bootstrap.FlexDirection? = null
    @kotlin.concurrent.Volatile
    internal var cachedThemeOverride: Byte = 0
    @kotlin.concurrent.Volatile
    internal var hasCursorAttr: Boolean = false
    var subtreeMutationVersion: Long = 1L
    var selfAttrMutationVersion: Long = 0L
    var selfStructuralLayoutAttrVersion: Long = 0L
    var selfInteriorLayoutAttrVersion: Long = 0L
    var selfVisualAttrVersion: Long = 0L
    var subtreeAttrMutationVersion: Long = 0L
    var childSubtreeAttrMutationVersion: Long = 0L
    var childSubtreeMutationVersion: Long = 0L
    internal var cachedOverlaySubtreeFlag: Int = -1
    internal var suppressSystemSpecAutoSync: Boolean = false
    var interactiveSurfaceSpec: DesktopInteractiveSurfaceSpec? = null
        set(value) {
            field = value
            if (value != null) {
                isIsolatedStageSubtreeRoot = true
            }
            resetOverlaySubtreeFlagRecursive()
            val ver = ++globalTreeMutationVersion
            ++globalLayoutMutationVersion
            ++globalNonOverlayMutationVersion
            var cur: DesktopNativeWidget? = this
            while (cur != null) {
                cur.subtreeMutationVersion = ver
                cur = cur.parentWidget
            }
        }
    var isIsolatedStageSubtreeRoot: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                resetOverlaySubtreeFlagRecursive()
            }
        }
    private val videoHostLock = KNodePlatformLock()
    private var nativeVideoHostBacking: DesktopNativeVideoHost? = null
    private var onNativeVideoHostChangedBacking: ((DesktopNativeVideoHost?) -> Unit)? = null

    var nativeVideoHost: DesktopNativeVideoHost?
        get() = videoHostLock.withLock { nativeVideoHostBacking }
        set(value) {
            val callback = videoHostLock.withLock {
                if (nativeVideoHostBacking === value) return
                nativeVideoHostBacking = value
                onNativeVideoHostChangedBacking
            }
            callback?.invoke(value)
        }
    var onNativeVideoHostChanged: ((DesktopNativeVideoHost?) -> Unit)?
        get() = videoHostLock.withLock { onNativeVideoHostChangedBacking }
        set(value) {
            val currentHost = videoHostLock.withLock {
                onNativeVideoHostChangedBacking = value
                if (value != null) nativeVideoHostBacking else null
            }
            if (value != null && currentHost != null) {
                value.invoke(currentHost)
            }
        }
    var parentWidget: DesktopNativeWidget? = null
        internal set

    var onViewportRedisplayRequested: (() -> Unit)? = null
    var onSurfaceFrameReady: (() -> Unit)? = null

    @kotlin.concurrent.Volatile
    var children: List<DesktopNativeWidget> = emptyList()
        private set

    private val childrenLock = KNodePlatformLock()

    private inline fun <T> withChildrenLock(block: () -> T): T = childrenLock.withLock(block)

    private fun resetOverlaySubtreeFlagRecursive() {
        cachedOverlaySubtreeFlag = -1
        for (child in children) {
            child.resetOverlaySubtreeFlagRecursive()
        }
    }

    private fun syncVBlankRegistration(value: Any?) {
        if (value != null && !disposed) {
            addActiveVBlankWidget(this)
        } else {
            removeActiveVBlankWidget(this)
        }
    }

    private fun addSpaceTokens(raw: String, out: MutableSet<String>) {
        val len = raw.length
        if (len == 0) return
        var start = -1
        for (i in 0..len) {
            val ch = if (i < len) raw[i] else ' '
            if (ch.isWhitespace()) {
                if (start >= 0) {
                    out.add(if (start == 0 && i == len) raw else raw.substring(start, i))
                    start = -1
                }
            } else if (start < 0) {
                start = i
            }
        }
    }

    fun rebuildClassTokensCache(classPrefix: String = "", bumpLayoutVersion: Boolean = true) {
        val out = LinkedHashSet<String>()
        if (classPrefix.isNotEmpty()) {
            addSpaceTokens(classPrefix, out)
        }
        val implTokens = (cachedNativeImpl as? DesktopBaseNativeImpl<*>)?.getClassTokensSet()
        if (implTokens != null) {
            out.addAll(implTokens)
        }
        val enumSet = attributes["enumClasses"] as? Iterable<*>
        if (enumSet != null) {
            for (item in enumSet) {
                val s = item as? String
                if (!s.isNullOrEmpty()) out.add(s)
            }
        }
        val bootstrapCls = attributes["bootstrapClass"] as? String
        if (!bootstrapCls.isNullOrEmpty()) {
            addSpaceTokens(bootstrapCls, out)
        }
        val attrCls = attributes["class"] as? String
        if (!attrCls.isNullOrEmpty()) {
            addSpaceTokens(attrCls, out)
        }
        val nextTokens: Set<String> = if (out.isEmpty()) emptySet() else out
        if (nextTokens == cachedAllClassTokens) return
        cachedAllClassTokens = nextTokens
        classTokensVersion++
        var hasResponsive = false
        var hasFragment = false
        var hasHeightUtil = false
        var hasWidthUtil = false
        var hasRootConstraint = false
        for (tok in out) {
            if (!hasResponsive) {
                val isResponsiveLayoutPrefix = tok.startsWith("d-", ignoreCase = true) ||
                    tok.startsWith("col-", ignoreCase = true) ||
                    tok.startsWith("flex-", ignoreCase = true) ||
                    tok.startsWith("order-", ignoreCase = true) ||
                    tok.startsWith("justify-content-", ignoreCase = true) ||
                    tok.startsWith("align-items-", ignoreCase = true) ||
                    tok.startsWith("align-self-", ignoreCase = true) ||
                    tok.startsWith("g-", ignoreCase = true) ||
                    tok.startsWith("gx-", ignoreCase = true) ||
                    tok.startsWith("gy-", ignoreCase = true) ||
                    tok.startsWith("gap-", ignoreCase = true) ||
                    tok.startsWith("row-cols-", ignoreCase = true)
                if (isResponsiveLayoutPrefix && (
                        tok.contains("-sm-", ignoreCase = true) ||
                            tok.contains("-md-", ignoreCase = true) ||
                            tok.contains("-lg-", ignoreCase = true) ||
                            tok.contains("-xl-", ignoreCase = true) ||
                            tok.contains("-xxl-", ignoreCase = true) ||
                            (tok.startsWith("col-", ignoreCase = true) && (
                                tok.endsWith("-sm", ignoreCase = true) ||
                                    tok.endsWith("-md", ignoreCase = true) ||
                                    tok.endsWith("-lg", ignoreCase = true) ||
                                    tok.endsWith("-xl", ignoreCase = true) ||
                                    tok.endsWith("-xxl", ignoreCase = true)
                                ))
                        )
                ) {
                    hasResponsive = true
                }
            }
            if (!hasFragment && tok.contains("fragment", ignoreCase = true)) {
                hasFragment = true
            }
            if (!hasHeightUtil && (
                    tok.equals("h-100", ignoreCase = true) ||
                        tok.equals("h-75", ignoreCase = true) ||
                        tok.equals("h-50", ignoreCase = true) ||
                        tok.equals("h-25", ignoreCase = true) ||
                        tok.equals("h-auto", ignoreCase = true)
                    )
            ) {
                hasHeightUtil = true
            }
            if (!hasWidthUtil && (
                    tok.equals("w-100", ignoreCase = true) ||
                        tok.equals("w-75", ignoreCase = true) ||
                        tok.equals("w-50", ignoreCase = true) ||
                        tok.equals("w-25", ignoreCase = true) ||
                        tok.equals("w-auto", ignoreCase = true)
                    )
            ) {
                hasWidthUtil = true
            }
            if (!hasRootConstraint && (
                    tok.equals("mw-100", ignoreCase = true) ||
                        tok.equals("mh-100", ignoreCase = true)
                    )
            ) {
                hasRootConstraint = true
            }
        }
        val layoutFlagsChanged = hasResponsiveLayoutClass != hasResponsive ||
            hasFragmentClassToken != hasFragment ||
            hasHeightUtilityClass != hasHeightUtil ||
            hasWidthUtilityClass != hasWidthUtil ||
            hasRootConstraintUtilityClass != hasRootConstraint
        hasResponsiveLayoutClass = hasResponsive
        hasFragmentClassToken = hasFragment
        hasHeightUtilityClass = hasHeightUtil
        hasWidthUtilityClass = hasWidthUtil
        hasRootConstraintUtilityClass = hasRootConstraint
        selfVisualAttrVersion++
        if (bumpLayoutVersion || layoutFlagsChanged) {
            selfStructuralLayoutAttrVersion++
            selfInteriorLayoutAttrVersion++
            bumpAttrMutationVersion()
        }
    }

    fun isSelfPointerEventsNone(): Boolean {
        val attr = attributes["pointerEvents"] as? String
        if (attr == "auto") return false
        if (attr == "none") return true
        return "pe-none" in cachedAllClassTokens
    }

    fun isSubtreeHitTestBlocked(): Boolean =
        !visible || disposed || (isSelfPointerEventsNone() && opacity <= 0.001f)

    fun effectiveZIndex(): Int =
        (attributes["zIndex"] as? Number)?.toInt()
            ?: (attributes["zIndex"] as? String)?.toIntOrNull()
            ?: 0

    fun effectivePosition(): String = when (val raw = attributes["position"] as? String) {
        "absolute", "relative", "fixed", "sticky" -> raw
        "static" -> "static"
        else -> when {
            "position-absolute" in cachedAllClassTokens -> "absolute"
            "position-relative" in cachedAllClassTokens -> "relative"
            "position-fixed" in cachedAllClassTokens -> "fixed"
            "position-sticky" in cachedAllClassTokens -> "sticky"
            else -> "static"
        }
    }

    fun isInsideIsolatedStageSubtree(): Boolean {
        val cached = cachedOverlaySubtreeFlag
        if (cached != -1) return cached == 1
        var cur: DesktopNativeWidget? = this
        var topRoot: DesktopNativeWidget = this
        var found = false
        while (cur != null) {
            topRoot = cur
            if (cur.isIsolatedStageSubtreeRoot ||
                cur.interactiveSurfaceSpec != null ||
                cur.attributes["data-stacking-mode"] == ContainerStackingMode.LAYERED.name.lowercase()
            ) {
                found = true
                break
            }
            cur = cur.parentWidget
        }
        val isWindowRootHost = topRoot.isWindowRootHostFlag
        if (found) {
            cachedOverlaySubtreeFlag = 1
        } else if (isWindowRootHost) {
            cachedOverlaySubtreeFlag = 0
        }
        return found
    }

    private fun canFastAssignNonOverlayChild(child: DesktopNativeWidget): Boolean =
        this.attributes["isLazyList"] == true &&
            !child.isIsolatedStageSubtreeRoot &&
            child.interactiveSurfaceSpec == null &&
            child.children.isEmpty()

    fun addChildWidget(child: DesktopNativeWidget, index: Int = -1) {
        val oldParent = child.parentWidget
        if (oldParent != null && oldParent !== this) {
            oldParent.removeChildWidget(child)
        }
        val alreadyAtTarget = withChildrenLock {
            val current = children
            if (child.parentWidget === this) {
                val targetIdx = if (index < 0 || index >= current.size) current.size - 1 else index
                if (targetIdx in current.indices && current[targetIdx] === child) {
                    return@withChildrenLock true
                }
            }
            val next = ArrayList<DesktopNativeWidget>(current.size + 1)
            for (item in current) {
                if (item !== child) {
                    next.add(item)
                }
            }
            if (index < 0 || index >= next.size) {
                next.add(child)
            } else {
                next.add(index, child)
            }
            child.parentWidget = this
            children = next
            false
        }
        if (alreadyAtTarget) return
        if (canFastAssignNonOverlayChild(child)) {
            child.cachedOverlaySubtreeFlag = 0
        } else {
            child.resetOverlaySubtreeFlagRecursive()
        }
        notifyTreeInvalidated()
    }

    fun removeChildWidget(child: DesktopNativeWidget) {
        val (wasPresent, detachedFromSelf) = withChildrenLock {
            val current = children
            if (!current.contains(child)) {
                return@withChildrenLock false to false
            }
            val next = ArrayList<DesktopNativeWidget>(current.size)
            for (item in current) {
                if (item !== child) {
                    next.add(item)
                }
            }
            var detached = false
            if (child.parentWidget === this) {
                child.parentWidget = null
                detached = true
            }
            children = next
            true to detached
        }
        if (!wasPresent) return
        if (detachedFromSelf) {
            if (canFastAssignNonOverlayChild(child)) {
                child.cachedOverlaySubtreeFlag = 0
            } else {
                child.resetOverlaySubtreeFlagRecursive()
            }
        }
        notifyTreeInvalidated()
    }

    fun clearChildWidgets() {
        val previous = withChildrenLock {
            val prev = children
            for (item in prev) {
                if (item.parentWidget === this) {
                    item.parentWidget = null
                }
            }
            children = emptyList()
            prev
        }
        for (item in previous) {
            if (canFastAssignNonOverlayChild(item)) {
                item.cachedOverlaySubtreeFlag = 0
            } else {
                item.resetOverlaySubtreeFlagRecursive()
            }
        }
        notifyTreeInvalidated()
    }

    fun containsNativeWidget(candidate: Any?): Boolean {
        val w = when (candidate) {
            is DesktopNativeWidget -> candidate
            is DesktopBaseNativeImpl<*> -> candidate.nativeWidget
            is com.nexustools.genericui.core.NativeImpl<*> -> candidate.nativeWidget as? DesktopNativeWidget
            is com.nexustools.genericui.core.AbstractComponent -> (candidate.nativeImpl as? DesktopBaseNativeImpl<*>)?.nativeWidget
            else -> null
        } ?: return false
        var cur: DesktopNativeWidget? = w
        while (cur != null) {
            if (cur === this) return true
            cur = cur.parentWidget
        }
        return false
    }

    fun isEffectivelyFocusable(): Boolean {
        var cur: DesktopNativeWidget? = this
        while (cur != null) {
            if (!cur.focusable) return false
            cur = cur.parentWidget
        }
        return true
    }

    internal open fun onEffectiveFocusableChanged(focusable: Boolean) {}

    internal open fun onUnhandledBoundsChanged(rect: Rect) {}

    internal open fun onUnhandledVisibilityChanged(visible: Boolean) {}

    internal open fun onUnhandledOpacityChanged(opacity: Float) {}

    internal open fun onUnhandledTransformChanged(transform: CssTransform?) {}

    internal open fun onDisposed() {
        setViewportDependentWidget(this, false)
        onNativeVideoHostChanged = null
        nativeVideoHost = null
    }

    fun bumpAttrMutationVersion(): Long {
        val ver = ++globalAttrMutationVersion
        selfAttrMutationVersion = ver
        val inOverlay = isInsideIsolatedStageSubtree()
        var cur: DesktopNativeWidget? = this
        while (cur != null) {
            if (cur !== this && inOverlay && !cur.isInsideIsolatedStageSubtree()) {
                break
            }
            cur.subtreeAttrMutationVersion = ver
            if (cur !== this) {
                cur.childSubtreeAttrMutationVersion = ver
            }
            cur = cur.parentWidget
        }
        return ver
    }

    fun bumpSubtreeMutationVersion(): Long {
        if (suppressTreeVersionBumpCount.value > 0) {
            return subtreeMutationVersion
        }
        val ver = ++globalTreeMutationVersion
        val inOverlay = isInsideIsolatedStageSubtree()
        if (activeViewportScrollScopeCount.value <= 0 && !inOverlay) {
            ++globalLayoutMutationVersion
        }
        var cur: DesktopNativeWidget? = this
        while (cur != null) {
            if (inOverlay && !cur.isInsideIsolatedStageSubtree()) {
                break
            }
            cur.subtreeMutationVersion = ver
            if (cur !== this) {
                cur.childSubtreeMutationVersion = ver
            }
            cur = cur.parentWidget
        }
        return ver
    }

    fun notifyTreeInvalidated(visualOnly: Boolean = false) {
        if (activeViewportScrollScopeCount.value > 0) {
            if (!visualOnly && suppressTreeVersionBumpCount.value <= 0) {
                bumpSubtreeMutationVersion()
            }
            var ancestorCheck: DesktopNativeWidget? = this.parentWidget
            while (ancestorCheck != null) {
                if (!ancestorCheck.visible) {
                    return
                }
                ancestorCheck = ancestorCheck.parentWidget
            }
            val directHook = activeViewportScrollHost?.onViewportRedisplayRequested
            if (directHook != null) {
                directHook.invoke()
            } else {
                var cur: DesktopNativeWidget? = this
                while (cur != null) {
                    val hook = cur.onViewportRedisplayRequested
                    if (hook != null) {
                        hook.invoke()
                        break
                    }
                    cur = cur.parentWidget
                }
            }
            return
        }
        val inOverlay = isInsideIsolatedStageSubtree()
        if (!visualOnly) {
            bumpSubtreeMutationVersion()
        }
        var ancestorCheck: DesktopNativeWidget? = this.parentWidget
        while (ancestorCheck != null) {
            if (!ancestorCheck.visible) {
                return
            }
            ancestorCheck = ancestorCheck.parentWidget
        }
        if (inOverlay && (overlayLayoutInvalidationListener != null || overlayInvalidationListener != null)) {
            if (!visualOnly && overlayLayoutInvalidationListener != null) {
                overlayLayoutInvalidationListener?.invoke(this)
            } else {
                overlayInvalidationListener?.invoke(this)
            }
        } else {
            if (!visualOnly) {
                ++globalNonOverlayMutationVersion
                onNativeTreeInvalidated?.invoke()
            }
            onNativeTreeInvalidatedWidget?.invoke(this)
        }
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        @OptIn(ExperimentalAtomicApi::class)
        private val pointerCounter = AtomicLong(0x1000_0000L)
        var globalTreeMutationVersion: Long = 1L
        var globalAttrMutationVersion: Long = 1L
        var globalLayoutMutationVersion: Long = 1L
        var globalNonOverlayMutationVersion: Long = 1L
        var globalViewportMutationVersion: Long = 1_000_000_000L
        var globalStyleEngineMutationVersion: Long = 0L
        val activeViewportScrollScopeCount: kotlin.concurrent.AtomicInt = kotlin.concurrent.AtomicInt(0)
        val suppressTreeVersionBumpCount: kotlin.concurrent.AtomicInt = kotlin.concurrent.AtomicInt(0)
        var activeViewportScrollHost: DesktopNativeWidget? = null
        var onNativeTreeInvalidated: (() -> Unit)? = null
        var onNativeTreeInvalidatedWidget: ((DesktopNativeWidget) -> Unit)? = null
        var onCursorUpdated: (() -> Unit)? = null
        var overlayInvalidationListener: ((DesktopNativeWidget) -> Unit)? = null
        var overlayLayoutInvalidationListener: ((DesktopNativeWidget) -> Unit)? = null
        var hasPendingOverlayLayout: Boolean = false
        var onFlushPendingOverlayLayout: (() -> Unit)? = null
        @kotlin.concurrent.Volatile
        var onVBlankWidgetsChanged: (() -> Unit)? = null
        @kotlin.concurrent.Volatile
        var onSurfaceFrameReadyGlobal: ((DesktopNativeWidget) -> Unit)? = null
        @kotlin.concurrent.Volatile
        var onInteractiveSurfaceResetGlobal: ((DesktopNativeWidget) -> Unit)? = null
        val activeVBlankWidgets: MutableSet<DesktopNativeWidget> = linkedSetOf()
        private val vblankLock = KNodePlatformLock()
        private val viewportDepLock = KNodePlatformLock()
        private val activeViewportDependentWidgets: MutableSet<DesktopNativeWidget> = linkedSetOf()
        internal var activePopupHitTestWidget: DesktopNativeWidget? = null
        internal var activePopupHitTestX: Int = 0
        internal var activePopupHitTestY: Int = 0

        private inline fun <T> withVBlankLock(block: () -> T): T = vblankLock.withLock(block)

        internal fun setViewportDependentWidget(widget: DesktopNativeWidget, dependent: Boolean) {
            viewportDepLock.withLock {
                if (dependent) {
                    activeViewportDependentWidgets.add(widget)
                } else {
                    activeViewportDependentWidgets.remove(widget)
                }
            }
        }

        internal fun snapshotViewportDependentWidgets(): List<DesktopNativeWidget> =
            viewportDepLock.withLock {
                if (activeViewportDependentWidgets.isEmpty()) emptyList() else activeViewportDependentWidgets.toList()
            }

        internal fun pruneDisposedRegistries() {
            viewportDepLock.withLock {
                if (activeViewportDependentWidgets.isNotEmpty()) {
                    activeViewportDependentWidgets.removeAll { it.disposed }
                }
            }
            var removedVBlank = false
            withVBlankLock {
                if (activeVBlankWidgets.isNotEmpty()) {
                    removedVBlank = activeVBlankWidgets.removeAll { it.disposed }
                }
            }
            if (removedVBlank) {
                onVBlankWidgetsChanged?.invoke()
            }
        }

        internal fun addActiveVBlankWidget(widget: DesktopNativeWidget) {
            withVBlankLock { activeVBlankWidgets.add(widget) }
            onVBlankWidgetsChanged?.invoke()
        }

        internal fun removeActiveVBlankWidget(widget: DesktopNativeWidget) {
            withVBlankLock { activeVBlankWidgets.remove(widget) }
            onVBlankWidgetsChanged?.invoke()
        }

        fun notifyVBlankWidgetsChanged() {
            onVBlankWidgetsChanged?.invoke()
        }

        fun notifySurfaceFrameReady(widget: DesktopNativeWidget) {
            widget.onSurfaceFrameReady?.invoke()
            onSurfaceFrameReadyGlobal?.invoke(widget)
        }

        fun notifyInteractiveSurfaceReset(widget: DesktopNativeWidget) {
            onInteractiveSurfaceResetGlobal?.invoke(widget)
        }

        fun resolvePreferredVBlankRateHz(): Double? {
            val snapshot = withVBlankLock {
                if (activeVBlankWidgets.isEmpty()) emptyList() else activeVBlankWidgets.toList()
            }
            if (snapshot.isEmpty()) return null
            var maxPositiveRate = 0.0
            var sawZeroOrNegative = false
            for (widget in snapshot) {
                val provider = widget.interactiveSurfaceSpec?.preferredFrameRateHz ?: return null
                val rate = provider.invoke() ?: return null
                if (!rate.isFinite()) return null
                if (rate > 0.0) {
                    if (rate > maxPositiveRate) {
                        maxPositiveRate = rate
                    }
                } else {
                    sawZeroOrNegative = true
                }
            }
            return when {
                maxPositiveRate > 0.0 -> maxPositiveRate
                sawZeroOrNegative -> 0.0
                else -> null
            }
        }

        private fun resolveOwnerOrSelf(targetWidget: DesktopNativeWidget?): Any? {
            var cur: DesktopNativeWidget? = targetWidget
            while (cur != null) {
                val owner = cur.attributes["nativeImpl"] as? DesktopBaseNativeImpl<*>
                if (owner != null) return owner
                cur = cur.parentWidget
            }
            return targetWidget
        }

        fun interceptPopupPointerDown(x: Float, y: Float, targetWidget: DesktopNativeWidget?): Boolean {
            val checkX = if (x.isNaN()) 0f else x
            val checkY = if (y.isNaN()) 0f else y
            activePopupHitTestWidget = targetWidget
            activePopupHitTestX = checkX.toInt()
            activePopupHitTestY = checkY.toInt()
            val targetObj = resolveOwnerOrSelf(targetWidget)
            return try {
                com.nexustools.genericui.event.PopupMouseCaptureManager.interceptPointerDown(x, y, targetObj)
            } finally {
                activePopupHitTestWidget = null
            }
        }

        fun interceptPopupPointerUp(x: Float, y: Float, targetWidget: DesktopNativeWidget?): Boolean {
            val checkX = if (x.isNaN()) 0f else x
            val checkY = if (y.isNaN()) 0f else y
            activePopupHitTestWidget = targetWidget
            activePopupHitTestX = checkX.toInt()
            activePopupHitTestY = checkY.toInt()
            val targetObj = resolveOwnerOrSelf(targetWidget)
            return try {
                com.nexustools.genericui.event.PopupMouseCaptureManager.interceptPointerUp(x, y, targetObj)
            } finally {
                activePopupHitTestWidget = null
            }
        }

        fun interceptPopupClick(x: Float, y: Float, targetWidget: DesktopNativeWidget?): Boolean {
            val checkX = if (x.isNaN()) 0f else x
            val checkY = if (y.isNaN()) 0f else y
            activePopupHitTestWidget = targetWidget
            activePopupHitTestX = checkX.toInt()
            activePopupHitTestY = checkY.toInt()
            val targetObj = resolveOwnerOrSelf(targetWidget)
            return try {
                com.nexustools.genericui.event.PopupMouseCaptureManager.interceptClick(x, y, targetObj)
            } finally {
                activePopupHitTestWidget = null
            }
        }

        fun activeVBlankWidgetsSnapshot(): List<DesktopNativeWidget> =
            withVBlankLock {
                if (activeVBlankWidgets.isEmpty()) emptyList() else activeVBlankWidgets.toList()
            }

        @OptIn(ExperimentalAtomicApi::class)
        fun nextPointerId(): Long = pointerCounter.fetchAndAdd(0x10L) + 0x10L

        internal fun isPureMetadataAttribute(key: String): Boolean =
            key.startsWith("aria-") ||
                key == "title" ||
                key == "data-value" ||
                key == "data-min" ||
                key == "data-max" ||
                key == "data-step" ||
                key == "data-played-fraction" ||
                key == "data-buffered-fraction" ||
                key == "data-buffered-end" ||
                key == "data-buffered-ranges" ||
                key == "data-playing" ||
                key == "data-fullscreen" ||
                key == "data-hud-opacity" ||
                key == "hudVisible" ||
                key == "subtitleText" ||
                key == "popupOpen"
    }
}
