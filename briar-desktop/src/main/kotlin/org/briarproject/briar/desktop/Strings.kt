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

package org.briarproject.briar.desktop

import org.jetbrains.annotations.NonNls

@NonNls
object Strings {
    /**
     * User visible product name. Tryphonius is a rebranded build of Briar Desktop;
     * the technical identifiers (package names, data directory, protocol) are unchanged
     * so that it interoperates with, and can be installed next to, Briar.
     */
    const val APP_NAME = "Tryphonius"

    // Upstream authors: this app is derived from Briar Desktop, which is licensed under
    // the AGPLv3. The attribution must stay visible in the about screen.
    const val APP_AUTHORS = "The Briar Project"
    const val LICENSE = "GNU Affero General Public License v3"
    const val WEBSITE = "https://briarproject.org"
    const val EMAIL = "noone@nowhere.com"
    const val LIBERAPAY = "https://liberapay.com/Briar/"
}
