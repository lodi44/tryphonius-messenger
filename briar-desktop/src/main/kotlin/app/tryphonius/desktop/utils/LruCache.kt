/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Based on Briar Desktop, Copyright (C) 2018-2024 The Briar Project.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.utils

/**
 * A cache with a hard upper bound, evicting the least recently used entry.
 *
 * Used for things that are cheap to reload but expensive to keep around - decoded
 * avatars, for example. Without the bound the map grows with every contact the user
 * ever scrolls past, and nothing ever releases those bitmaps again.
 *
 * Not thread safe: every user of this class documents the thread it lives on.
 */
class LruCache<K, V>(private val maxEntries: Int) {

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val entries = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
            size > maxEntries
    }

    operator fun get(key: K): V? = entries[key]

    operator fun set(key: K, value: V) {
        entries[key] = value
    }

    val size: Int
        get() = entries.size

    fun clear() = entries.clear()
}
