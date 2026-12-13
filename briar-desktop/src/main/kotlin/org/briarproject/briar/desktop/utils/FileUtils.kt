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
import org.briarproject.bramble.util.OsUtils
import org.briarproject.briar.desktop.utils.KLoggerUtils.w
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission

object FileUtils {

    private val LOG = KotlinLogging.logger {}

    private val OWNER_ONLY_RWX = setOf(
        PosixFilePermission.OWNER_READ,
        PosixFilePermission.OWNER_WRITE,
        PosixFilePermission.OWNER_EXECUTE,
    )

    /**
     * Sets read, write and executable flags for the specified file in a platform
     * independent manner.
     *
     * This is best effort on purpose: the permission APIs are not available on every
     * file system (FAT/exFAT, some network mounts and virtual file systems throw
     * [UnsupportedOperationException]), and a failure to tighten permissions must not
     * prevent the app from starting. Problems are logged instead.
     */
    fun setRWX(file: Path) {
        if (OsUtils.isLinux() || OsUtils.isMac()) {
            try {
                Files.setPosixFilePermissions(file, OWNER_ONLY_RWX)
                return
            } catch (e: UnsupportedOperationException) {
                LOG.w { "File system does not support POSIX permissions, falling back" }
            } catch (e: IOException) {
                LOG.w(e) { "Could not set POSIX permissions, falling back" }
            } catch (e: SecurityException) {
                LOG.w(e) { "Not allowed to set POSIX permissions, falling back" }
            }
        }

        val javaFile = file.toFile()
        val restricted = javaFile.setReadable(true, true) and
            javaFile.setWritable(true, true) and
            javaFile.setExecutable(true, true)
        if (!restricted) {
            LOG.w {
                "Could not restrict permissions of the data directory; " +
                    "it may be accessible to other users on this system"
            }
        }
    }
}
