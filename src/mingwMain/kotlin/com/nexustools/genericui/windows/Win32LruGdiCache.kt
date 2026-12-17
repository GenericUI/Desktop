package com.nexustools.genericui.windows

/**
 * Bounded LRU cache for native Win32 GDI/USER handles (`HBRUSH`, `HPEN`, `HFONT`, `HCURSOR`)
 * that deterministically invokes [onEvict] when entries are evicted or cleared.
 */
internal class Win32LruGdiCache<K : Any, V : Any>(
    private val maxEntries: Int,
    private val onEvict: (V) -> Unit
) {
    private val map = LinkedHashMap<K, V>()

    val size: Int
        get() = map.size

    fun get(key: K): V? {
        val value = map.remove(key) ?: return null
        map[key] = value
        return value
    }

    fun put(key: K, value: V, canEvict: (V) -> Boolean = { true }) {
        val prev = map.remove(key)
        if (prev != null && prev != value) {
            onEvict(prev)
        }
        map[key] = value
        if (map.size > maxEntries) {
            val iter = map.entries.iterator()
            while (iter.hasNext() && map.size > maxEntries) {
                val entry = iter.next()
                val entryValue = entry.value
                if (entry.key != key && canEvict(entryValue)) {
                    iter.remove()
                    onEvict(entryValue)
                }
            }
        }
    }

    fun clear() {
        val values = map.values.toList()
        map.clear()
        for (value in values) {
            onEvict(value)
        }
    }
}
