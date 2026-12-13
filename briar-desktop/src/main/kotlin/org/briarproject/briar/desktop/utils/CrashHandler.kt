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

import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.briar.desktop.BuildData
import org.briarproject.briar.desktop.utils.InternationalizationUtils.i18n
import org.briarproject.briar.desktop.utils.InternationalizationUtils.i18nF
import org.briarproject.briar.desktop.utils.KLoggerUtils.e
import org.briarproject.briar.desktop.utils.KLoggerUtils.i
import org.briarproject.briar.desktop.utils.KLoggerUtils.w
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermission
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JButton
import javax.swing.JDialog
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.SwingUtilities.invokeLater
import javax.swing.WindowConstants

/**
 * Last line of defence: turns an otherwise invisible uncaught exception into something
 * the user (and the person supporting them) can act on.
 *
 * For every uncaught exception the handler
 *  1. logs the full stack trace,
 *  2. writes a crash report next to the logs in the data directory (owner-only), and
 *  3. offers a plain Swing dialog (not Compose, which may be the broken part) with the
 *     technical details, a "copy details" button and the option to quit.
 *
 * Anything happening here must itself never throw, and it must not flood the user with
 * dialogs when a component fails repeatedly: dialogs are rate limited and capped.
 */
object CrashHandler {

    private val LOG = KotlinLogging.logger {}

    private val FILE_NAME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS") // NON-NLS

    private const val MAX_DIALOGS_PER_SESSION = 3
    private const val DIALOG_COOLDOWN_MS = 30_000L

    private val dialogsShown = AtomicInteger()
    private var lastDialogAt = 0L
    private var dialogVisible = false

    /**
     * Installs the handler for all threads that do not have their own handler (including
     * the AWT event dispatch thread). [crashDir] is where crash reports are written; pass
     * null to log only (used by tests and headless runs).
     */
    fun install(crashDir: Path?) {
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            handle(thread, throwable, crashDir)
        }
    }

    internal fun handle(thread: Thread, throwable: Throwable, crashDir: Path?) {
        LOG.e(throwable) { "Uncaught exception in thread '${thread.name}'" }

        val report = describe(thread, throwable)
        val file = crashDir?.let { dir ->
            try {
                writeReport(dir, report)
            } catch (e: Exception) {
                LOG.w(e) { "Could not write crash report" }
                null
            }
        }
        showDialog(report, file)
    }

    /** Renders the report that is shown to the user and written to disk. */
    internal fun describe(thread: Thread, throwable: Throwable): String = buildString {
        appendLine("Briar Desktop crash report") // NON-NLS
        appendLine("Versions: ${BuildData.VERSION} (${BuildData.GIT_HASH})") // NON-NLS
        appendLine(
            "System: ${System.getProperty("os.name")} ${System.getProperty("os.version")} " + // NON-NLS
                "${System.getProperty("os.arch")}, Java ${System.getProperty("java.version")}" // NON-NLS
        )
        appendLine("Time: ${LocalDateTime.now()}") // NON-NLS
        appendLine("Thread: ${thread.name}") // NON-NLS
        appendLine()
        val writer = StringWriter()
        PrintWriter(writer).use { throwable.printStackTrace(it) }
        append(writer.toString())
    }

    /**
     * Writes [report] into [dir] and returns the file that was created. [timestamp] is
     * only overridden by tests, which need to force the name collision case.
     */
    internal fun writeReport(
        dir: Path,
        report: String,
        timestamp: LocalDateTime = LocalDateTime.now(),
    ): Path {
        Files.createDirectories(dir)
        val name = "crash-" + timestamp.format(FILE_NAME_FORMAT) + ".log" // NON-NLS
        val file = dir.resolve(name)
        try {
            Files.writeString(file, report, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        } catch (e: FileAlreadyExistsException) {
            // Two crashes within the same millisecond: just extend the existing report.
            Files.writeString(file, "\n\n$report", StandardOpenOption.APPEND) // NON-NLS
        }
        restrictToOwner(file)
        return file
    }

    private fun restrictToOwner(file: Path) {
        try {
            Files.setPosixFilePermissions(
                file,
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
        } catch (e: UnsupportedOperationException) {
            // Not a POSIX file system; the containing directory is already owner-only.
        } catch (e: Exception) {
            LOG.w(e) { "Could not restrict permissions of the crash report" }
        }
    }

    private fun showDialog(report: String, file: Path?) {
        if (GraphicsEnvironment.isHeadless()) return

        val now = System.currentTimeMillis()
        synchronized(this) {
            if (dialogVisible) return
            if (dialogsShown.get() >= MAX_DIALOGS_PER_SESSION) return
            if (now - lastDialogAt < DIALOG_COOLDOWN_MS) return
            lastDialogAt = now
            dialogsShown.incrementAndGet()
            dialogVisible = true
        }

        try {
            invokeLater { buildDialog(report, file) }
        } catch (e: Exception) {
            synchronized(this) { dialogVisible = false }
            LOG.w(e) { "Could not schedule the crash dialog" }
        }
    }

    private fun buildDialog(report: String, file: Path?) {
        try {
            val text = JTextArea().apply {
                font = Font(Font.MONOSPACED, Font.PLAIN, 12)
                isEditable = false
                lineWrap = true
                wrapStyleWord = true
                text = buildString {
                    appendLine(i18n("crash.dialog.message"))
                    if (file != null) {
                        appendLine()
                        appendLine(i18nF("crash.dialog.report_saved", file.toAbsolutePath().toString()))
                    }
                    appendLine()
                    appendLine(i18n("crash.dialog.details"))
                    append(report)
                }
                caretPosition = 0
            }

            val buttons = JPanel(FlowLayout(FlowLayout.RIGHT)).apply {
                add(
                    JButton(i18n("crash.dialog.copy")).apply {
                        addActionListener {
                            try {
                                Toolkit.getDefaultToolkit().systemClipboard
                                    .setContents(StringSelection(report), null)
                                this.text = i18n("crash.dialog.copied")
                            } catch (e: Exception) {
                                LOG.w(e) { "Could not copy crash report to the clipboard" }
                            }
                        }
                    }
                )
                add(
                    JButton(i18n("crash.dialog.quit")).apply {
                        addActionListener { System.exit(1) }
                    }
                )
            }

            val dialog = JDialog().apply {
                title = i18n("crash.dialog.title")
                defaultCloseOperation = WindowConstants.DISPOSE_ON_CLOSE
                layout = BorderLayout(0, 8)
                add(JScrollPane(text).apply { preferredSize = Dimension(700, 320) }, BorderLayout.CENTER)
                add(buttons, BorderLayout.SOUTH)
                addWindowListener(
                    object : WindowAdapter() {
                        override fun windowClosed(e: WindowEvent?) {
                            synchronized(CrashHandler) { dialogVisible = false }
                        }
                    }
                )
                pack()
                setLocationRelativeTo(null)
                isVisible = true
                toFront()
            }
            LOG.i { "Showed crash dialog for report at ${file?.fileName}" }
        } catch (e: Exception) {
            synchronized(this) { dialogVisible = false }
            LOG.w(e) { "Could not show the crash dialog" }
        }
    }
}
