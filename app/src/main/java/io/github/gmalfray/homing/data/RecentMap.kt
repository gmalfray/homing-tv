package io.github.gmalfray.homing.data

/** Petite mémoire bornée : au-delà de [max] entrées, la moins récemment utilisée est oubliée. */
class RecentMap<K : Any, V : Any>(private val max: Int) {
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean = size > max
    }

    @Synchronized operator fun get(key: K): V? = map[key]

    @Synchronized operator fun set(key: K, value: V) { map[key] = value }

    @Synchronized fun getOrPut(key: K, create: () -> V): V = map[key] ?: create().also { map[key] = it }
}
