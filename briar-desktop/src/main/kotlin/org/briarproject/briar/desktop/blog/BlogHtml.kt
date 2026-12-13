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

package org.briarproject.briar.desktop.blog

import org.jsoup.Jsoup
import org.jsoup.safety.Safelist

/**
 * Prepares untrusted HTML (for example a contact's blog post) for rendering.
 *
 * [HtmlText] walks whatever DOM it is given, so the input is sanitised here, at the
 * boundary, against the exact list of elements the renderer supports. Anything else
 * (scripts, images, iframes, styles, event handler attributes …) is dropped. Links are
 * additionally restricted to the schemes understood by
 * [org.briarproject.briar.desktop.utils.UrlPolicy]; the click path checks that policy
 * again, so this is defence in depth rather than the only gate.
 *
 * Oversized posts are truncated so that a single malicious or broken post cannot make
 * the UI allocate and lay out an unbounded amount of text.
 */
object BlogHtml {

    /** Maximum number of characters taken from a post before sanitising. */
    const val MAX_LENGTH = 64 * 1024

    /** Marker appended when a post had to be truncated. */
    private const val TRUNCATION_MARKER = " […]"

    private val SAFELIST: Safelist = Safelist.none().apply {
        addTags(
            // headers
            "h1", "h2", "h3", "h4", "h5", "h6",
            // inline formatting
            "a", "b", "strong", "i", "em", "cite", "u", "strike", "sub", "sup",
            "q", "small", "code",
            // lists
            "ul", "ol", "li",
            // blocks
            "br", "p", "blockquote", "pre", "dd", "dl", "dt",
        )
        addAttributes("a", "href")
        addProtocols("a", "href", "http", "https", "mailto")
    }

    /**
     * Returns a sanitised version of [html] that only contains elements and attributes
     * from [SAFELIST] and is at most [MAX_LENGTH] characters long.
     */
    fun sanitize(html: String): String {
        val bounded = truncate(html)
        return Jsoup.clean(bounded, SAFELIST)
    }

    private fun truncate(html: String): String {
        if (html.length <= MAX_LENGTH) return html
        // Prefer breaking at a whitespace so we do not cut an entity or tag in half.
        // Jsoup closes any tag left open, so a hard cut is safe as well.
        val candidate = html.substring(0, MAX_LENGTH)
        val lastWhitespace = candidate.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
        val cut = if (lastWhitespace > MAX_LENGTH / 2) candidate.substring(0, lastWhitespace) else candidate
        return cut + TRUNCATION_MARKER
    }
}
