/*
 * Briar Desktop
 * Copyright (C) 2021-2023 The Briar Project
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

package app.tryphonius.desktop.expiration

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.Button
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryphonius.desktop.expiration.ExpirationUtils.periodicallyCheckIfExpired
import app.tryphonius.desktop.theme.warningBackground
import app.tryphonius.desktop.theme.warningForeground
import app.tryphonius.desktop.updates.UpdateChecker
import app.tryphonius.desktop.utils.DesktopUtils.browseLinkIfSupported
import app.tryphonius.desktop.utils.InternationalizationUtils.i18n
import app.tryphonius.desktop.utils.InternationalizationUtils.i18nP
import app.tryphonius.desktop.utils.PreviewUtils.preview

@Suppress("HardCodedStringLiteral")
fun main() = preview {
    Column {
        ExpirationBanner()
    }
}

@Composable
// [ColumnScope] needed for proper [AnimatedVisibility] implementation
fun ColumnScope.ExpirationBanner() {

    var daysLeft by remember { mutableStateOf(0) }
    var expired by remember { mutableStateOf(false) }

    var hideTimestamp by remember { mutableStateOf(0L) }

    var showExpirationBanner by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        periodicallyCheckIfExpired(
            reportDaysLeft = { daysLeft = it },
            reportHideThreshold = { showExpirationBanner = hideTimestamp <= it },
            // An expired build is a hint, not a lock: the banner stays, the app keeps
            // working and the user decides when to update.
            onExpiry = { showExpirationBanner = false; expired = true },
        )
    }

    AnimatedVisibility(expired) {
        ExpiredBuildBanner()
    }

    AnimatedVisibility(showExpirationBanner && !expired) {
        ExpirationBanner(daysLeft) {
            hideTimestamp = System.currentTimeMillis()
            showExpirationBanner = false
        }
    }
}

/** Permanent, non-blocking hint for release builds that left their support window. */
@Composable
private fun ExpiredBuildBanner() = Surface(
    color = MaterialTheme.colors.warningBackground,
    contentColor = MaterialTheme.colors.warningForeground,
    modifier = Modifier.fillMaxWidth(),
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Icon(Icons.Filled.Warning, i18n("warning"), Modifier.size(40.dp).padding(vertical = 4.dp))
        Text(
            text = i18n("expiration.banner.expired"),
            style = MaterialTheme.typography.body2,
            modifier = Modifier.weight(1f, true).padding(vertical = 12.dp),
        )
        Button(onClick = { browseLinkIfSupported(UpdateChecker.DOWNLOAD_URL) }) {
            Text(i18n("update.banner.download"))
        }
    }
}

@Composable
fun ExpirationBanner(
    daysLeft: Int,
    hide: () -> Unit,
) = Surface(
    color = MaterialTheme.colors.warningBackground,
    contentColor = MaterialTheme.colors.warningForeground,
    modifier = Modifier.fillMaxWidth()
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 16.dp)
    ) {
        Icon(Icons.Filled.Warning, i18n("warning"), Modifier.size(40.dp).padding(vertical = 4.dp))
        val text = if (daysLeft == 0)
            "${i18n("expiration.banner.part1.zero")} ${i18n("expiration.banner.part2")}"
        else
            "${i18nP("expiration.banner.part1.nozero", daysLeft)} ${i18n("expiration.banner.part2")}"
        Text(
            text = text,
            style = MaterialTheme.typography.body2,
            modifier = Modifier.weight(1f, true).padding(vertical = 12.dp)
        )
        IconButton(
            icon = Icons.Filled.Close,
            contentDescription = i18n("hide"),
            onClick = hide,
            modifier = Modifier.padding(vertical = 4.dp)
        )
    }
}
