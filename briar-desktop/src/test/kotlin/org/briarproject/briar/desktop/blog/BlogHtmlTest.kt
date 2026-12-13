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

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Suppress("HardCodedStringLiteral")
class BlogHtmlTest {

    @Test
    fun keepsSupportedMarkup() {
        val sanitized = BlogHtml.sanitize("<h2>Title</h2><p><b>bold</b> and <i>italic</i></p><ul><li>one</li></ul>")
        assertTrue(sanitized.contains("<h2>Title</h2>"))
        assertTrue(sanitized.contains("<b>bold</b>"))
        assertTrue(sanitized.contains("<i>italic</i>"))
        assertTrue(sanitized.contains("<li>one</li>"))
    }

    @Test
    fun keepsSafeLinks() {
        val sanitized = BlogHtml.sanitize("<a href=\"https://briarproject.org\">Briar</a>")
        assertTrue(sanitized.contains("href=\"https://briarproject.org\""))
    }

    @Test
    fun dropsDangerousLinksAndSchemes() {
        val sanitized = BlogHtml.sanitize(
            "<a href=\"javascript:alert(1)\">js</a>" +
                "<a href=\"file:///etc/passwd\">file</a>" +
                "<a href=\"data:text/html,x\">data</a>",
        )
        assertFalse(sanitized.contains("javascript", ignoreCase = true))
        assertFalse(sanitized.contains("file://", ignoreCase = true))
        assertFalse(sanitized.contains("data:", ignoreCase = true))
        // the link text survives, only the dangerous attribute is dropped
        assertTrue(sanitized.contains("js"))
    }

    @Test
    fun dropsScriptsStylesAndImages() {
        val sanitized = BlogHtml.sanitize(
            "<script>alert(1)</script><style>p{}</style>" +
                "<img src=\"https://tracker.example/pixel.gif\">" +
                "<iframe src=\"https://tracker.example\"></iframe>" +
                "<p onclick=\"alert(1)\">text</p>",
        )
        assertFalse(sanitized.contains("<script", ignoreCase = true))
        assertFalse(sanitized.contains("<style", ignoreCase = true))
        assertFalse(sanitized.contains("<img", ignoreCase = true))
        assertFalse(sanitized.contains("<iframe", ignoreCase = true))
        assertFalse(sanitized.contains("onclick", ignoreCase = true))
        assertTrue(sanitized.contains("text"))
    }

    @Test
    fun truncatesOversizedPosts() {
        val html = "<p>" + "a".repeat(BlogHtml.MAX_LENGTH * 2) + "</p>"
        val sanitized = BlogHtml.sanitize(html)
        assertTrue(
            sanitized.length <= BlogHtml.MAX_LENGTH + 32,
            "sanitised post should be bounded, was ${sanitized.length}",
        )
        assertTrue(sanitized.endsWith(" […]</p>") || sanitized.contains(" […]"))
    }

    @Test
    fun handlesEmptyInput() {
        assertTrue(BlogHtml.sanitize("").isEmpty())
    }
}
