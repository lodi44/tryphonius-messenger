/*
 * Briar Desktop
 * Copyright (C) 2021-2022 The Briar Project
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

import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.briar.desktop.utils.KLoggerUtils.w
import java.awt.Desktop
import java.awt.Desktop.getDesktop
import java.awt.Desktop.isDesktopSupported
import java.net.URI
import java.nio.file.Path

object DesktopUtils {

    private val LOG = KotlinLogging.logger {}

    /**
     * Hands the given [link] to the operating system, but only if
     * [UrlPolicy.isSafeToOpen] accepts it.
     *
     * This is the single choke point for opening external links, so the policy is
     * enforced here even if a caller forgets to check it.
     */
    fun browseLinkIfSupported(link: String) {
        if (!UrlPolicy.isSafeToOpen(link)) {
            // Don't log the link itself: it may contain tracking parameters or
            // personally identifying information.
            LOG.w { "Refusing to open a link with a disallowed scheme or malformed URL" }
            return
        }
        if (isDesktopSupported() && getDesktop().isSupported(Desktop.Action.BROWSE)) {
            try {
                getDesktop().browse(URI(link.trim()))
            } catch (e: Exception) {
                LOG.w(e) { "Could not open link in external application" }
            }
        } else {
            LOG.w { "Browsing is not supported on this platform" }
        }
    }

    /**
     * Opens a local directory in the platform's file manager (used for the log folder).
     * Unlike [browseLinkIfSupported] this intentionally does not go through
     * [UrlPolicy], because the path is chosen by the app itself and not by remote content.
     */
    fun openDirectoryIfSupported(directory: Path) {
        if (!isDesktopSupported() || !getDesktop().isSupported(Desktop.Action.OPEN)) {
            LOG.w { "Opening a directory is not supported on this platform" }
            return
        }
        try {
            getDesktop().open(directory.toFile())
        } catch (e: Exception) {
            LOG.w(e) { "Could not open directory in file manager" }
        }
    }
}
