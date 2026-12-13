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

import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.encoder.PatternLayoutEncoder
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.rolling.FixedWindowRollingPolicy
import ch.qos.logback.core.rolling.RollingFileAppender
import ch.qos.logback.core.rolling.SizeBasedTriggeringPolicy
import ch.qos.logback.core.util.FileSize
import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.briar.desktop.utils.KLoggerUtils.w
import org.slf4j.LoggerFactory
import org.slf4j.bridge.SLF4JBridgeHandler
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.logging.Level
import java.util.logging.LogManager

object LogUtils {

    private val LOG = KotlinLogging.logger {}

    internal const val LOG_DIR_NAME = "logs" // NON-NLS
    private const val LOG_FILE_NAME = "briar.log" // NON-NLS
    private const val MAX_LOG_FILES = 5
    private val MAX_LOG_FILE_SIZE = FileSize.valueOf("2MB") // NON-NLS

    /**
     * Directory the rotating log files are written to, or null if file logging could not
     * be set up. Used by the settings screen, so that a user can find (and share) logs
     * without knowing anything about the layout of the data directory.
     */
    @Volatile
    var logDir: Path? = null
        private set

    fun setupLogging(level: Level, dataDir: Path? = null) {
        SLF4JBridgeHandler.removeHandlersForRootLogger()
        SLF4JBridgeHandler.install()

        LogManager.getLogManager().getLogger("").level = level

        if (dataDir != null) setupFileLogging(dataDir)
    }

    /**
     * Adds a size-limited, rotating file appender next to the data directory, so that a
     * user can report a problem with actual log output instead of just a description.
     *
     * Logging to a file must never prevent the app from starting, therefore all
     * [Exception]s are swallowed and only logged to the console.
     */
    private fun setupFileLogging(dataDir: Path) {
        try {
            val dir = dataDir.resolve(LOG_DIR_NAME)
            Files.createDirectories(dir)
            // Logs contain peer addresses and timing information: keep them private to
            // the owner of the data directory.
            FileUtils.setRWX(dir)
            logDir = dir

            val context = LoggerFactory.getILoggerFactory() as LoggerContext

            // Wiring a logback appender by hand is fiddly and every step below matters:
            //  - the encoder must be started by hand, otherwise the pattern layout is not
            //    initialised and the appender silently writes nothing,
            //  - the rolling policy needs the appender as its parent, otherwise it cannot
            //    resolve the active file name (NullPointerException on start),
            //  - the triggering policy must be started before the appender, because the
            //    appender refuses to start while its triggering policy is not started.
            // LogUtilsTest guards all of this.
            val encoder = PatternLayoutEncoder().apply {
                this.context = context
                pattern = "%d{ISO8601} [%thread] %-5level %logger{36} - %msg%n" // NON-NLS
                charset = StandardCharsets.UTF_8
                start()
            }

            val rollingPolicy = FixedWindowRollingPolicy().apply {
                this.context = context
                minIndex = 1
                maxIndex = MAX_LOG_FILES
                fileNamePattern = dir.resolve("briar.%i.log").toAbsolutePath().toString() // NON-NLS
            }

            val triggeringPolicy = SizeBasedTriggeringPolicy<ILoggingEvent>().apply {
                this.context = context
                maxFileSize = MAX_LOG_FILE_SIZE
            }

            val appender = RollingFileAppender<ILoggingEvent>().apply {
                this.context = context
                file = dir.resolve(LOG_FILE_NAME).toAbsolutePath().toString()
                isAppend = true
                this.encoder = encoder
                // The rolling policy needs the appender as its parent before it starts,
                // otherwise it cannot resolve the active file name.
                rollingPolicy.setParent(this)
                this.rollingPolicy = rollingPolicy
                this.triggeringPolicy = triggeringPolicy
                // The appender refuses to start while its triggering policy is not
                // started, and it does not start that policy itself.
                triggeringPolicy.start()
                start()
            }

            val rootLogger = context.getLogger(ch.qos.logback.classic.Logger.ROOT_LOGGER_NAME)
            rootLogger.addAppender(appender)
        } catch (e: Exception) {
            LOG.w(e) { "Could not set up file logging, continuing with console logging only" }
        }
    }
}
