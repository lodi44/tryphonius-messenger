/*
 * Briar Desktop
 * Copyright (C) 2021-2025 The Briar Project
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.briarproject.briar.desktop.updates

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Suppress("HardCodedStringLiteral")
class VersionTest {

    @Test
    fun parsesPlainAndSuffixedVersions() {
        assertEquals(listOf(0, 6, 5), Version.parse("0.6.5"))
        assertEquals(listOf(0, 6, 5), Version.parse("0.6.5-snapshot"))
        assertEquals(listOf(1, 2, 10), Version.parse("1.2.10-beta2"))
        assertEquals(listOf(2), Version.parse("2"))
        assertEquals(listOf(0, 6, 5), Version.parse("  0.6.5  "))
    }

    @Test
    fun rejectsNonVersions() {
        assertNull(Version.parse(""))
        assertNull(Version.parse("   "))
        assertNull(Version.parse("latest"))
        assertNull(Version.parse("0.6.x"))
        assertNull(Version.parse("0.6.5.1.2"))
        assertNull(Version.parse("v0.6.5"))
    }

    @Test
    fun comparesNumerically() {
        assertTrue(Version.isNewer("0.6.6", "0.6.5"))
        assertTrue(Version.isNewer("0.10.0", "0.9.9"))
        assertTrue(Version.isNewer("1.0", "0.99.99"))
        assertTrue(Version.isNewer("0.6.5.1", "0.6.5"))
        assertFalse(Version.isNewer("0.6.5", "0.6.5"))
        assertFalse(Version.isNewer("0.6.5", "0.6.6"))
    }

    @Test
    fun preReleaseIsNotNewerThanItsRelease() {
        assertFalse(Version.isNewer("0.6.6-beta1", "0.6.6"))
        assertFalse(Version.isNewer("0.6.5-snapshot", "0.6.5"))
        // ... but it is newer than the previous release
        assertTrue(Version.isNewer("0.6.6-beta1", "0.6.5"))
    }

    @Test
    fun unparseableInputIsNeverNewer() {
        assertFalse(Version.isNewer("not a version", "0.6.5"))
        assertFalse(Version.isNewer("0.6.6", "not a version"))
        assertFalse(Version.isNewer("", "0.6.5"))
    }
}
