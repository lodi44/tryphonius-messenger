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

package org.briarproject.briar.desktop.utils

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Suppress("HardCodedStringLiteral")
class UrlPolicyTest {

    @Test
    fun allowsWebLinks() {
        assertTrue(UrlPolicy.isSafeToOpen("https://briarproject.org"))
        assertTrue(UrlPolicy.isSafeToOpen("http://example.com/path?query=1#fragment"))
        assertTrue(UrlPolicy.isSafeToOpen("HTTPS://EXAMPLE.COM"))
        assertTrue(UrlPolicy.isSafeToOpen("https://briarproject.org/a%20b"))
    }

    @Test
    fun allowsMailto() {
        assertTrue(UrlPolicy.isSafeToOpen("mailto:desktop@briarproject.org"))
    }

    @Test
    fun rejectsDangerousSchemes() {
        val dangerous = listOf(
            "javascript:alert(1)",
            "JavaScript:alert(1)",
            "data:text/html;base64,PHNjcmlwdD4=",
            "file:///etc/passwd",
            "file://attacker.example/share",
            "FILE:///C:/Windows/System32/calc.exe",
            "smb://attacker.example/share",
            "ftp://example.com/file",
            "tel:+123456",
            "briar://handshake",
            "about:blank",
            "chrome://settings",
        )
        for (link in dangerous) {
            assertFalse(UrlPolicy.isSafeToOpen(link), "should have rejected '$link'")
        }
    }

    @Test
    fun rejectsRelativeAndEmptyLinks() {
        assertFalse(UrlPolicy.isSafeToOpen(""))
        assertFalse(UrlPolicy.isSafeToOpen("   "))
        assertFalse(UrlPolicy.isSafeToOpen("/path/to/file"))
        assertFalse(UrlPolicy.isSafeToOpen("example.com")) // no scheme
        assertFalse(UrlPolicy.isSafeToOpen("#anchor"))
        assertFalse(UrlPolicy.isSafeToOpen("//example.com"))
    }

    @Test
    fun rejectsUserInfo() {
        assertFalse(UrlPolicy.isSafeToOpen("https://user:password@example.com"))
        assertFalse(UrlPolicy.isSafeToOpen("https://briarproject.org@attacker.example"))
    }

    @Test
    fun rejectsMalformedLinks() {
        assertFalse(UrlPolicy.isSafeToOpen("http://"))
        assertFalse(UrlPolicy.isSafeToOpen("https://exa mple.com"))
        assertFalse(UrlPolicy.isSafeToOpen("https://example.com/\nhttp://attacker.example"))
        assertFalse(UrlPolicy.isSafeToOpen("https://example.com/" + "a".repeat(UrlPolicy.MAX_URL_LENGTH)))
    }

    @Test
    fun detectsPunycodeHosts() {
        assertTrue(UrlPolicy.hasSuspiciousHost("https://xn--80ak6aa92e.com/login"))
        assertTrue(UrlPolicy.hasSuspiciousHost("https://mail.xn--briar-0ta.org"))
        assertFalse(UrlPolicy.hasSuspiciousHost("https://briarproject.org"))
        assertFalse(UrlPolicy.hasSuspiciousHost("mailto:desktop@briarproject.org"))
    }

    @Test
    fun constantMatchesExpectation() {
        assertEquals(2048, UrlPolicy.MAX_URL_LENGTH)
    }
}
