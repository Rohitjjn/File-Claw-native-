package com.example.domain.filemanager

/**
 * Bounded access-order LRU map invoking [onEvict] whenever an entry is displaced by capacity
 * or explicitly dropped. Keeps memory footprint tightly capped on 4GB-RAM devices.
 */
class BoundedLruCache<K, V>(
    val maxEntries: Int,
    private val onEvict: (K, V) -> Unit = { _, _ -> }
) {
    init {
        require(maxEntries >= 1) { "maxEntries must be >= 1" }
    }

    private val map = object : LinkedHashMap<K, V>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean {
            if (size > maxEntries && eldest != null) {
                onEvict(eldest.key, eldest.value)
                return true
            }
            return false
        }
    }

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun peek(key: K): V? {
        if (!map.containsKey(key)) return null
        return map.entries.firstOrNull { it.key == key }?.value
    }

    @Synchronized
    fun put(key: K, value: V): V? = map.put(key, value)

    @Synchronized
    fun getOrPut(key: K, factory: () -> V): V {
        val existing = map[key]
        if (existing != null) return existing
        val created = factory()
        map[key] = created
        return created
    }

    @Synchronized
    fun remove(key: K): V? {
        val removed = map.remove(key)
        if (removed != null) {
            onEvict(key, removed)
        }
        return removed
    }

    @Synchronized
    fun clear() {
        val snapshot = map.entries.toList()
        map.clear()
        snapshot.forEach { onEvict(it.key, it.value) }
    }

    @Synchronized
    fun keysSnapshot(): List<K> = map.keys.toList()

    @Synchronized
    fun size(): Int = map.size
}
