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

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/**
 * Decides which links Briar Desktop is willing to hand to the operating system.
 *
 * Blog posts (and anything else rendered from remote content) can contain arbitrary
 * `href` attributes, and those values eventually reach `Desktop.browse(URI)`.
 * Handing an unrestricted URI to the OS is dangerous: `file:` URIs open local files or
 * directories via the desktop environment, `data:`/`javascript:` and OS-registered custom
 * schemes launch arbitrary handlers, and `file://host/share` paths can leak credentials
 * on Windows. Only a small set of schemes is therefore accepted.
 *
 * Keep this class dependency-free: it is security-relevant and must be unit-testable
 * without a UI or a database.
 */
object UrlPolicy {

    /** Links longer than this are not opened (and not rendered as clickable). */
    const val MAX_URL_LENGTH = 2048

    private val ALLOWED_SCHEMES = setOf("http", "https", "mailto")

    /**
     * Returns true if the given link may be opened in an external application.
     *
     * The link is accepted only if it
     *  - is non-empty, not longer than [MAX_URL_LENGTH] and free of whitespace and
     *    control characters (which can be used to smuggle a second URI past naïve checks),
     *  - uses one of [ALLOWED_SCHEMES],
     *  - has an absolute form with a host (for `http`/`https`) and carries no user info
     *    (`user:password@host` is a classic disguise for phishing links).
     */
    fun isSafeToOpen(link: String): Boolean {
        val trimmed = link.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return false
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return false

        val uri = try {
            URI(trimmed)
        } catch (e: URISyntaxException) {
            return false
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme !in ALLOWED_SCHEMES) return false

        if (scheme == "mailto") {
            return !uri.schemeSpecificPart.isNullOrBlank()
        }

        // http, https
        if (uri.isOpaque) return false
        if (uri.userInfo != null) return false
        return !uri.host.isNullOrBlank()
    }

    /**
     * Returns true if the link *looks* legitimate but has a host we want to warn about,
     * namely a punycode host (`xn--…`), which can render as a look-alike of a known
     * domain. The link is still opened after confirmation, but the user is told about it.
     */
    fun hasSuspiciousHost(link: String): Boolean {
        val host = try {
            URI(link.trim()).host
        } catch (e: URISyntaxException) {
            null
        } ?: return false
        return host.lowercase(Locale.ROOT).split('.').any { it.startsWith("xn--") }
    }
}
