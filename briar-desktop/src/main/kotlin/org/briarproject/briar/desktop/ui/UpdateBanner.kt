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

package org.briarproject.briar.desktop.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.briarproject.briar.desktop.theme.surfaceVariant
import org.briarproject.briar.desktop.utils.InternationalizationUtils.i18n
import org.briarproject.briar.desktop.utils.InternationalizationUtils.i18nF

/**
 * Non-blocking notice that a newer release exists. It never downloads or installs
 * anything: the button only opens the download page (through the usual link warning).
 */
@Composable
fun UpdateBanner(
    version: String,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) = Surface(
    color = MaterialTheme.colors.surfaceVariant,
    contentColor = MaterialTheme.colors.onSurface,
    modifier = Modifier.fillMaxWidth(),
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Icon(
            Icons.Filled.SystemUpdate,
            contentDescription = null,
            modifier = Modifier.size(40.dp).padding(vertical = 4.dp),
        )
        Text(
            text = i18nF("update.banner.text", version),
            style = MaterialTheme.typography.body2,
            modifier = Modifier.weight(1f, true).padding(vertical = 12.dp),
        )
        Button(onClick = onDownload) {
            Text(i18n("update.banner.download"))
        }
        IconButton(
            icon = Icons.Filled.Close,
            contentDescription = i18n("hide"),
            onClick = onDismiss,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
}
