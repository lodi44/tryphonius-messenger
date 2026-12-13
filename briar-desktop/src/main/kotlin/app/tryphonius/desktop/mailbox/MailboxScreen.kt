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

package app.tryphonius.desktop.mailbox

import androidx.compose.runtime.Composable
import app.tryphonius.desktop.mailbox.MailboxPairingUiState.IsPaired
import app.tryphonius.desktop.mailbox.MailboxPairingUiState.NotSetup
import app.tryphonius.desktop.mailbox.MailboxPairingUiState.OfflineWhenPairing
import app.tryphonius.desktop.mailbox.MailboxPairingUiState.Pairing
import app.tryphonius.desktop.mailbox.MailboxPairingUiState.Unknown
import app.tryphonius.desktop.mailbox.MailboxPairingUiState.WasUnpaired
import app.tryphonius.desktop.ui.Loader
import app.tryphonius.desktop.viewmodel.viewModel
import org.briarproject.bramble.api.mailbox.MailboxPairingState.ConnectionError
import org.briarproject.bramble.api.mailbox.MailboxPairingState.InvalidQrCode
import org.briarproject.bramble.api.mailbox.MailboxPairingState.MailboxAlreadyPaired
import org.briarproject.bramble.api.mailbox.MailboxPairingState.Paired
import org.briarproject.bramble.api.mailbox.MailboxPairingState.Pending
import org.briarproject.bramble.api.mailbox.MailboxPairingState.UnexpectedError

@Composable
fun MailboxScreen(viewModel: MailboxViewModel = viewModel()) {
    when (val state = viewModel.pairingUiState.value) {
        Unknown -> Loader()
        NotSetup -> MailboxSetupScreen(viewModel, false)
        is Pairing -> when (state.pairingState) {
            is Pending -> MailboxSetupScreen(viewModel, false)
            is InvalidQrCode, is MailboxAlreadyPaired, is ConnectionError, is UnexpectedError -> {
                MailboxSetupScreen(viewModel, true)
            }
            is Paired -> MailboxStatusScreen(
                status = viewModel.status.value,
                isCheckingConnection = false, // we just paired, there was no time to trigger a connection check
                onCheckConnection = viewModel::checkConnection,
                onWipe = viewModel::unlink,
                isWiping = false, // same as above, just paired
            )
        }
        OfflineWhenPairing -> MailboxSetupScreen(viewModel, true)
        is IsPaired -> MailboxStatusScreen(
            status = viewModel.status.value,
            isCheckingConnection = state.connectionCheckRunning,
            onCheckConnection = viewModel::checkConnection,
            onWipe = viewModel::unlink,
            isWiping = state.isWiping,
        )
        // the unpairing success message will be shown like an error dialog
        is WasUnpaired -> MailboxSetupScreen(viewModel, true)
    }
}
