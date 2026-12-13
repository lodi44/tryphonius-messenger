/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Based on Briar Desktop, Copyright (C) 2018-2024 The Briar Project.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.Icon
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryphonius.desktop.theme.warningBackground
import app.tryphonius.desktop.theme.warningForeground
import app.tryphonius.desktop.utils.InternationalizationUtils.i18n
import org.briarproject.bramble.api.plugin.Plugin

/**
 * A slim, non-blocking hint above the content area when the internet transport has not
 * come up. It stays out of the way while Tor is still connecting (the sidebar shows that)
 * and while the user has switched the transport off on purpose.
 */
@Composable
fun TransportStatusBanner(state: Plugin.State) {
    if (state != Plugin.State.INACTIVE) return
    Surface(
        color = MaterialTheme.colors.warningBackground,
        contentColor = MaterialTheme.colors.warningForeground,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Icon(Icons.Filled.Warning, i18n("warning"), Modifier.size(20.dp))
            Text(
                text = i18n("banner.connection.inactive"),
                style = MaterialTheme.typography.body2,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
