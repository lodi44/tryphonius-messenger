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

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.util.logging.Level
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Suppress("HardCodedStringLiteral")
class LogUtilsTest {

    /**
     * Users need logs to report a problem; a silently broken appender would only be
     * noticed in the field, so this test checks that the file appender is really
     * installed and really writes.
     */
    @Test
    fun setupLoggingWritesLogFile() {
        val dataDir = Files.createTempDirectory("briar-log-test")
        LogUtils.setupLogging(Level.ALL, dataDir)

        val logDir = assertNotNull(LogUtils.logDir, "log directory was not set up")
        assertTrue(Files.isDirectory(logDir))

        val message = "log file test message"
        LoggerFactory.getLogger(javaClass).info(message)

        val logFile = dataDir.resolve("logs").resolve("briar.log")
        assertTrue(Files.exists(logFile), "log file was not created at $logFile")
        assertTrue(
            Files.readAllLines(logFile).any { it.contains(message) },
            "log message was not written to $logFile",
        )
    }
}
