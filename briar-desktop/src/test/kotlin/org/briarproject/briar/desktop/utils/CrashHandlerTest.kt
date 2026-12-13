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

import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Suppress("HardCodedStringLiteral")
class CrashHandlerTest {

    private companion object {
        // LocalDateTime's last argument is nanos, the file name pattern uses millis.
        const val MILLIS_6 = 6_000_000
        const val MILLIS_7 = 7_000_000
    }

    // Note: only the report generating parts are tested. CrashHandler.handle() would open
    // a Swing dialog, which must not happen in a test run.

    @Test
    fun describeContainsExceptionAndBuildInfo() {
        val throwable = IllegalStateException("boom", RuntimeException("cause"))
        val report = CrashHandler.describe(Thread.currentThread(), throwable)

        assertContains(report, "IllegalStateException")
        assertContains(report, "boom")
        assertContains(report, "Caused by: java.lang.RuntimeException: cause")
        assertContains(report, "Thread:")
        assertContains(report, "Versions:")
    }

    @Test
    fun writeReportCreatesOwnerOnlyFile() {
        val dir = Files.createTempDirectory("briar-crash-test")
        val report = CrashHandler.describe(Thread.currentThread(), IllegalStateException("boom"))

        val file = CrashHandler.writeReport(dir, report)

        assertTrue(Files.exists(file), "crash report was not written")
        assertTrue(
            file.fileName.toString().startsWith("crash-"),
            "unexpected file name ${file.fileName}",
        )
        assertEquals(report, Files.readString(file))

        val permissions = Files.getPosixFilePermissions(file)
        assertEquals(
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            permissions,
            "crash report must not be readable by other users",
        )
    }

    @Test
    fun writeReportThatCollidesIsAppended() {
        val dir = Files.createTempDirectory("briar-crash-test")
        val report = CrashHandler.describe(Thread.currentThread(), IllegalStateException("boom"))
        val timestamp = LocalDateTime.of(2025, 1, 2, 3, 4, 5, MILLIS_6)

        val first = CrashHandler.writeReport(dir, report, timestamp)
        // A crash in the same millisecond must not overwrite the previous report.
        val second = CrashHandler.writeReport(dir, report, timestamp)

        assertEquals(first, second, "expected both reports in a single file")
        assertEquals(1, Files.list(dir).use { it.count() }.toInt())
        assertTrue(
            Files.readString(second).length >= report.length * 2,
            "second report was not appended to the first one",
        )
    }

    @Test
    fun writeReportKeepsSeparateFilesForSeparateCrashes() {
        val dir = Files.createTempDirectory("briar-crash-test")
        val report = CrashHandler.describe(Thread.currentThread(), IllegalStateException("boom"))

        val first = CrashHandler.writeReport(dir, report, LocalDateTime.of(2025, 1, 2, 3, 4, 5, MILLIS_6))
        val second = CrashHandler.writeReport(dir, report, LocalDateTime.of(2025, 1, 2, 3, 4, 5, MILLIS_7))

        // A second crash must not silently overwrite the first report.
        assertEquals(2, Files.list(dir).use { it.count() }.toInt())
        assertTrue(first != second, "both reports ended up in the same file")
    }
}
