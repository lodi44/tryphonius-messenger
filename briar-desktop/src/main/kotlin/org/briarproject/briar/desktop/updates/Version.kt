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

/**
 * Parsing and comparison of version strings such as `0.6.5` or `1.2.10-beta2`.
 *
 * Only the leading numeric components are compared, so a pre-release of the same
 * version (`0.6.6-beta1`) is *not* reported as newer than its release (`0.6.6`).
 * Anything unparseable is treated as "not newer", which means a broken or unexpected
 * upstream file can never trigger a bogus update prompt.
 */
object Version {

    private const val MAX_COMPONENTS = 4

    /** Returns the numeric components of [raw], or null if [raw] is not a version. */
    fun parse(raw: String): List<Int>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        // Strip a pre-release/build suffix: everything from the first '-' or '+'.
        val numeric = trimmed.takeWhile { it != '-' && it != '+' }
        val parts = numeric.split('.')
        if (parts.isEmpty() || parts.size > MAX_COMPONENTS) return null
        val numbers = parts.map { part ->
            if (part.isEmpty() || part.any { !it.isDigit() }) return null
            part.toIntOrNull() ?: return null
        }
        return numbers
    }

    /** Returns true if [candidate] is a strictly newer version than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parse(candidate) ?: return false
        val b = parse(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val left = a.getOrElse(i) { 0 }
            val right = b.getOrElse(i) { 0 }
            if (left != right) return left > right
        }
        return false
    }
}
