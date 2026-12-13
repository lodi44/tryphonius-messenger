/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Based on Briar Desktop, Copyright (C) 2018-2024 The Briar Project.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.utils

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@Suppress("HardCodedStringLiteral")
class LruCacheTest {

    @Test
    fun `keeps at most the configured number of entries`() {
        val cache = LruCache<Int, String>(3)
        (1..10).forEach { cache[it] = "value-$it" }

        assertEquals(3, cache.size)
        assertNull(cache[1])
        assertEquals("value-10", cache[10])
    }

    @Test
    fun `evicts the least recently used entry, not the oldest`() {
        val cache = LruCache<Int, String>(2)
        cache[1] = "one"
        cache[2] = "two"
        // touching 1 makes 2 the least recently used entry
        assertEquals("one", cache[1])

        cache[3] = "three"

        assertEquals(2, cache.size)
        assertEquals("one", cache[1])
        assertNull(cache[2])
        assertEquals("three", cache[3])
    }

    @Test
    fun `replacing an entry does not grow the cache`() {
        val cache = LruCache<Int, String>(2)
        cache[1] = "old"
        cache[1] = "new"

        assertEquals(1, cache.size)
        assertEquals("new", cache[1])
    }

    @Test
    fun `clear empties the cache`() {
        val cache = LruCache<Int, String>(2)
        cache[1] = "one"
        cache.clear()

        assertEquals(0, cache.size)
        assertNull(cache[1])
    }

    @Test
    fun `rejects a meaningless bound`() {
        var threw = false
        try {
            LruCache<Int, String>(0)
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertEquals(true, threw)
    }
}
