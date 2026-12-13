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

package org.briarproject.briar.desktop.updates

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.briarproject.briar.desktop.settings.UnencryptedSettings
import org.briarproject.briar.desktop.utils.KLoggerUtils.w
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Checks whether a newer release of Briar Desktop exists.
 *
 * Design constraints, in order of importance:
 *  - **Off by default.** Contacting briarproject.org directly reveals the user's IP
 *    address, which is exactly what a Briar user is trying to avoid. The check only
 *    happens if the user opts in (Settings → Actions).
 *  - **Never fails loudly.** Any network error, non-200 response, unparseable body or
 *    timeout simply means "no update information", never an error dialog.
 *  - **No automatic download or installation**, ever. The banner only links to the
 *    download page, which the user opens through the regular link warning.
 *
 * The server side needs to publish a plain text file containing one version per line
 * (the first non-empty line wins), e.g. `0.6.6`. Until it exists this feature is inert.
 */
@Singleton
class UpdateChecker
@Inject
constructor(
    private val settings: UnencryptedSettings,
) {

    companion object {
        private val LOG = KotlinLogging.logger {}

        /** One version per file, e.g. "0.6.6". Must be served over HTTPS. */
        internal const val LATEST_VERSION_URL =
            "https://briarproject.org/briar-desktop/latest-version.txt" // NON-NLS

        /** Where the banner sends the user; opened with the usual link warning. */
        const val DOWNLOAD_URL = "https://briarproject.org/download-briar-desktop/" // NON-NLS

        private val CONNECT_TIMEOUT = Duration.ofSeconds(10)
        private val REQUEST_TIMEOUT = Duration.ofSeconds(15)
        private const val MAX_BODY_LENGTH = 4 * 1024
    }

    /**
     * Returns the newer version that should be advertised to the user, or null if there
     * is nothing to say (check disabled, no newer version, version already skipped, or
     * the request failed).
     *
     * Everything that touches `java.net.http` happens inside this function and inside the
     * try block on purpose: the packaged app runs on a jlink'd runtime image, and if the
     * `java.net.http` module is missing the resulting [LinkageError] is caught here
     * instead of failing the whole dependency graph during startup.
     */
    suspend fun findUpdate(currentVersion: String): String? = withContext(Dispatchers.IO) {
        if (!settings.checkForUpdates) return@withContext null
        try {
            val client = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()
            val request = HttpRequest.newBuilder(URI(LATEST_VERSION_URL))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "text/plain") // NON-NLS
                .GET()
                .build()
            val response = client.send(request, BodyHandlers.ofString())
            if (response.statusCode() != 200) {
                LOG.w { "Update check returned HTTP ${response.statusCode()}" }
                return@withContext null
            }
            val body = response.body().take(MAX_BODY_LENGTH)
            val latest = body.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
                ?: return@withContext null

            when {
                latest == settings.skippedUpdateVersion -> null
                Version.isNewer(latest, currentVersion) -> latest
                else -> null
            }
        } catch (t: Throwable) {
            // Offline, blocked, DNS failure, timeout, unparseable URI or a runtime image
            // without java.net.http: all the same to us, the feature simply stays quiet.
            LOG.w { "Update check failed: ${t.javaClass.simpleName}" }
            null
        }
    }
}
