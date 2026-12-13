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

package app.tryphonius.desktop

import androidx.compose.ui.window.application
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.options.counted
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.bramble.BrambleCoreEagerSingletons
import org.briarproject.bramble.api.plugin.TorConstants.DEFAULT_CONTROL_PORT
import org.briarproject.bramble.api.plugin.TorConstants.DEFAULT_SOCKS_PORT
import org.briarproject.briar.BriarCoreEagerSingletons
import app.tryphonius.desktop.utils.CrashHandler
import app.tryphonius.desktop.utils.FileUtils
import app.tryphonius.desktop.utils.InternationalizationUtils.i18n
import app.tryphonius.desktop.utils.InternationalizationUtils.i18nF
import app.tryphonius.desktop.utils.KLoggerUtils.i
import app.tryphonius.desktop.utils.KLoggerUtils.w
import app.tryphonius.desktop.utils.LogUtils
import org.jetbrains.annotations.NonNls
import java.io.File.separator
import java.io.IOException
import java.lang.System.getProperty
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.Paths
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.logging.Level.ALL
import java.util.logging.Level.INFO
import java.util.logging.Level.WARNING
import kotlin.system.exitProcess

@NonNls
private val DEFAULT_DATA_DIR = getProperty("user.home") + separator + ".tryphonius" + separator + "desktop"

/**
 * Where the previous branding kept its data. It is moved to [DEFAULT_DATA_DIR] on the
 * first start of this build, so that existing accounts keep working.
 */
@NonNls
private val LEGACY_DATA_DIR = getProperty("user.home") + separator + ".briar" + separator + "desktop"

private class Main : CliktCommand(
    name = "tryphonius", // NON-NLS
) {

    companion object {
        private val LOG = KotlinLogging.logger {}
    }

    override fun help(context: Context): String = i18n("main.help.title")

    private val version by option(
        "--version", // NON-NLS
        help = i18n("main.help.version")
    ).flag(default = false)
    private val debug by option(
        "--debug", "-d", // NON-NLS
        help = i18n("main.help.debug")
    ).flag(default = false)
    private val verbosity by option(
        "--verbose", // NON-NLS
        "-v", // NON-NLS
        help = i18n("main.help.verbose")
    ).counted()
    private val dataDir by option(
        "--data-dir", // NON-NLS
        help = i18nF("main.help.data", DEFAULT_DATA_DIR),
        metavar = "PATH",
        envvar = "TRYPHONIUS_DATA_DIR" // NON-NLS
    ).default(DEFAULT_DATA_DIR)
    private val socksPort by option(
        "--socks-port", // NON-NLS
        help = i18n("main.help.tor.port.socks")
    ).int().default(DEFAULT_SOCKS_PORT)
    private val controlPort by option(
        "--control-port", // NON-NLS
        help = i18n("main.help.tor.port.control")
    ).int().default(DEFAULT_CONTROL_PORT)

    override fun run() {
        val level = if (debug) ALL else when (verbosity) {
            0 -> WARNING
            1 -> INFO
            else -> ALL
        }

        // Resolve the data directory first, so that file logging can be set up before
        // anything else logs (and so that a broken directory is reported early).
        val dataDir = getDataDir()
        LogUtils.setupLogging(level, dataDir)

        val buildTime = Instant.ofEpochMilli(BuildData.GIT_TIME).atZone(ZoneId.systemDefault()).toLocalDateTime()
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss") // NON-NLS
        LOG.i { "This is ${Strings.APP_NAME} version ${BuildData.VERSION}" }
        LOG.i { "Build info:" }
        LOG.i { "  Git hash ${BuildData.GIT_HASH}" }
        LOG.i { "  Commit time ${formatter.format(buildTime)}" }
        if (BuildData.GIT_BRANCH != null)
            LOG.i { "  Branch ${BuildData.GIT_BRANCH}" }
        if (BuildData.GIT_TAG != null)
            LOG.i { "  Tag ${BuildData.GIT_TAG}" }
        if (BuildData.GIT_BRANCH == null && BuildData.GIT_TAG == null)
            LOG.i { "  Neither branch nor tag detected" }

        if (version) exitProcess(0)

        val app =
            DaggerBriarDesktopApp.builder().desktopCoreModule(
                DesktopCoreModule(dataDir, socksPort, controlPort)
            ).build()

        // We need to load the eager singletons directly after making the
        // dependency graphs
        BrambleCoreEagerSingletons.Helper.injectEagerSingletons(app)
        BriarCoreEagerSingletons.Helper.injectEagerSingletons(app)

        // Logs, writes a crash report into the data directory and (if possible) shows a
        // dialog, instead of only writing to a console nobody sees.
        CrashHandler.install(dataDir.resolve(LogUtils.LOG_DIR_NAME))

        application {
            app.getBriarUi().start {
                app.getBriarUi().stop()
                exitApplication()
            }
        }
    }

    private fun getDataDir(): Path {
        var file = Paths.get(dataDir)
        if (file.toString() == DEFAULT_DATA_DIR) file = migrateLegacyDataDir(file)
        if (!Files.exists(file)) {
            Files.createDirectories(file)
            if (!Files.exists(file)) {
                throw IOException("Could not create directory: ${file.toAbsolutePath()}")
            }
        }
        if (!Files.isDirectory(file)) {
            throw IOException("Data dir is not a directory: ${file.toAbsolutePath()}")
        }
        FileUtils.setRWX(file)
        return file
    }

    /**
     * Moves the data directory of the previous branding to [target] if it exists and
     * [target] does not, so that users keep their account, contacts and messages.
     *
     * Returns the directory that should actually be used. Moving can fail (read-only
     * home, permissions, exotic file systems); in that case the old directory keeps being
     * used, because starting a fresh empty account would look like data loss.
     */
    private fun migrateLegacyDataDir(target: Path): Path {
        val legacy = Paths.get(LEGACY_DATA_DIR)
        if (!Files.isDirectory(legacy) || Files.exists(target)) return target
        try {
            target.parent?.let { Files.createDirectories(it) }
            try {
                Files.move(legacy, target, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(legacy, target)
            }
            LOG.i { "Moved the data directory to ${target.parent.fileName}" }
            return target
        } catch (e: Exception) {
            LOG.w(e) { "Could not move the old data directory, continuing to use it" }
            return legacy
        }
    }
}

fun main(args: Array<String>) = Main().main(args)
