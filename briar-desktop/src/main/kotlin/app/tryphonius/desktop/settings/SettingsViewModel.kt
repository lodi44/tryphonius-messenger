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

package app.tryphonius.desktop.settings

import androidx.compose.runtime.mutableStateOf
import app.tryphonius.desktop.notification.VisualNotificationProvider
import app.tryphonius.desktop.settings.SettingsViewModel.NotificationProviderState.ERROR
import app.tryphonius.desktop.settings.SettingsViewModel.NotificationProviderState.READY
import app.tryphonius.desktop.threading.BriarExecutors
import app.tryphonius.desktop.viewmodel.DbViewModel
import app.tryphonius.desktop.viewmodel.asState
import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.bramble.api.db.TransactionManager
import org.briarproject.bramble.api.event.Event
import org.briarproject.bramble.api.event.EventBus
import org.briarproject.bramble.api.event.EventListener
import org.briarproject.bramble.api.lifecycle.LifecycleManager
import org.briarproject.bramble.api.mailbox.MailboxConstants
import org.briarproject.bramble.api.plugin.LanTcpConstants
import org.briarproject.bramble.api.plugin.Plugin
import org.briarproject.bramble.api.plugin.PluginManager
import org.briarproject.bramble.api.plugin.TorConstants
import org.briarproject.bramble.api.plugin.TransportId
import org.briarproject.bramble.api.plugin.event.TransportStateEvent
import org.briarproject.bramble.api.settings.Settings
import org.briarproject.bramble.api.settings.SettingsManager
import javax.inject.Inject

enum class SettingCategory {
    GENERAL,
    DISPLAY,
    CONNECTIONS,
    SECURITY,
    NOTIFICATIONS,
    ACTIONS
}

class SettingsViewModel
@Inject
constructor(
    val changePasswordSubViewModel: ChangePasswordSubViewModel,
    private val briarExecutors: BriarExecutors,
    lifecycleManager: LifecycleManager,
    db: TransactionManager,
    private val unencryptedSettings: UnencryptedSettings,
    private val encryptedSettings: EncryptedSettings,
    private val visualNotificationProvider: VisualNotificationProvider,
    private val pluginManager: PluginManager,
    private val eventBus: EventBus,
    private val settingsManager: SettingsManager,
) : DbViewModel(briarExecutors, lifecycleManager, db), EventListener {

    companion object {
        private val LOG = KotlinLogging.logger {}
    }

    private val _selectedSetting = mutableStateOf(SettingCategory.DISPLAY)
    val selectedSetting = _selectedSetting.asState()

    val themesList = UnencryptedSettings.Theme.values()
    val languageList = UnencryptedSettings.Language.values()

    private val _selectedTheme = mutableStateOf(unencryptedSettings.theme)
    val selectedTheme = _selectedTheme.asState()

    private val _selectedLanguage = mutableStateOf(unencryptedSettings.language)
    val selectedLanguage = _selectedLanguage.asState()

    private val _selectedUiScale = mutableStateOf(unencryptedSettings.uiScale)
    val selectedUiScale = _selectedUiScale.asState()

    private val _checkForUpdates = mutableStateOf(unencryptedSettings.checkForUpdates)
    val checkForUpdates = _checkForUpdates.asState()

    private val _closeToTray = mutableStateOf(unencryptedSettings.closeToTray)
    val closeToTray = _closeToTray.asState()

    private val _changePasswordDialogVisible = mutableStateOf(false)
    val changePasswordDialogVisible = _changePasswordDialogVisible.asState()

    private val _visualNotifications = mutableStateOf(encryptedSettings.visualNotifications)
    val visualNotifications = _visualNotifications.asState()

    private val _soundNotifications = mutableStateOf(encryptedSettings.soundNotifications)
    val soundNotifications = _soundNotifications.asState()

    sealed class NotificationProviderState {
        object READY : NotificationProviderState()
        class ERROR(val message: String) : NotificationProviderState()
    }

    val visualNotificationProviderState =
        if (visualNotificationProvider.available) READY else ERROR(visualNotificationProvider.errorMessage)

    /** The transports whose state is worth showing to the user. */
    enum class Connection(val transportId: TransportId) {
        TOR(TorConstants.ID),
        LAN(LanTcpConstants.ID),
        MAILBOX(MailboxConstants.ID),
    }

    private val _connectionStates =
        mutableStateOf(Connection.values().associateWith { getTransportState(it.transportId) })
    val connectionStates = _connectionStates.asState()

    private val _restartingTor = mutableStateOf(false)
    val restartingTor = _restartingTor.asState()

    /**
     * Mirrors [org.briarproject.bramble.api.plugin.TorConstants]'s network preference, the
     * same one the Android app exposes: Tor may connect directly, always through bridges, or
     * let Briar decide by country ("automatic").
     */
    enum class TorNetworkMode(val value: Int) {
        AUTOMATIC(TorConstants.PREF_TOR_NETWORK_AUTOMATIC),
        DIRECT(TorConstants.PREF_TOR_NETWORK_WITHOUT_BRIDGES),
        BRIDGES(TorConstants.PREF_TOR_NETWORK_WITH_BRIDGES),
        ;

        companion object {
            fun fromValue(value: Int): TorNetworkMode =
                values().firstOrNull { it.value == value } ?: AUTOMATIC
        }
    }

    private val _torNetworkMode = mutableStateOf(TorNetworkMode.AUTOMATIC)
    val torNetworkMode = _torNetworkMode.asState()

    override fun onInit() {
        super.onInit()
        eventBus.addListener(this)
        refreshConnectionStates()
        briarExecutors.onIoThread {
            val mode = readTorNetworkMode()
            briarExecutors.onUiThread { _torNetworkMode.value = mode }
        }
    }

    /**
     * Writes the preference into the settings namespace the Tor plugin reads from and then
     * restarts Tor, because the plugin only applies it the next time it enables the network.
     */
    fun selectTorNetworkMode(mode: TorNetworkMode) {
        if (_torNetworkMode.value == mode) return
        _torNetworkMode.value = mode
        briarExecutors.onIoThread {
            try {
                val settings = Settings()
                settings.putInt(TorConstants.PREF_TOR_NETWORK, mode.value)
                settingsManager.mergeSettings(settings, TorConstants.ID.string)
            } catch (e: Exception) {
                LOG.warn { "Could not store the Tor network preference" }
                return@onIoThread
            }
            briarExecutors.onUiThread { restartTor() }
        }
    }

    private fun readTorNetworkMode(): TorNetworkMode = try {
        val settings = settingsManager.getSettings(TorConstants.ID.string)
        TorNetworkMode.fromValue(
            settings.getInt(TorConstants.PREF_TOR_NETWORK, TorConstants.DEFAULT_PREF_TOR_NETWORK),
        )
    } catch (e: Exception) {
        TorNetworkMode.AUTOMATIC
    }

    override fun onCleared() {
        super.onCleared()
        eventBus.removeListener(this)
    }

    override fun eventOccurred(e: Event) {
        if (e is TransportStateEvent) refreshConnectionStates()
    }

    fun refreshConnectionStates() {
        briarExecutors.onUiThread {
            _connectionStates.value =
                Connection.values().associateWith { getTransportState(it.transportId) }
        }
    }

    /**
     * Turns the Tor plugin off and on again. There is no "reconnect" call in the plugin
     * API, so a disable/enable cycle is the closest equivalent; it is safe because the
     * plugin stops its network threads before it is started again.
     */
    fun restartTor() {
        if (_restartingTor.value) return
        _restartingTor.value = true
        briarExecutors.onIoThread {
            try {
                pluginManager.setPluginEnabled(TorConstants.ID, false)
                Thread.sleep(1_000)
                pluginManager.setPluginEnabled(TorConstants.ID, true)
            } finally {
                briarExecutors.onUiThread { _restartingTor.value = false }
            }
        }
    }

    private fun getTransportState(id: TransportId): Plugin.State =
        pluginManager.getPlugin(id)?.state ?: Plugin.State.STARTING_STOPPING

    fun selectSetting(selectedOption: SettingCategory) {
        _selectedSetting.value = selectedOption
    }

    fun selectTheme(theme: UnencryptedSettings.Theme) {
        _selectedTheme.value = theme
        briarExecutors.onIoThread { unencryptedSettings.theme = theme }
    }

    fun selectLanguage(language: UnencryptedSettings.Language) {
        _selectedLanguage.value = language
        briarExecutors.onIoThread { unencryptedSettings.language = language }
    }

    fun selectUiScale(uiScale: Float) {
        _selectedUiScale.value = uiScale
        briarExecutors.onIoThread { unencryptedSettings.uiScale = uiScale }
    }

    fun toggleCheckForUpdates() {
        val newValue = !_checkForUpdates.value
        _checkForUpdates.value = newValue
        briarExecutors.onIoThread { unencryptedSettings.checkForUpdates = newValue }
    }

    fun toggleCloseToTray() {
        val newValue = !_closeToTray.value
        _closeToTray.value = newValue
        briarExecutors.onIoThread { unencryptedSettings.closeToTray = newValue }
    }

    fun showChangePasswordDialog() {
        _changePasswordDialogVisible.value = true
    }

    fun dismissChangePasswordDialog() {
        _changePasswordDialogVisible.value = false
    }

    fun toggleVisualNotifications() {
        val newValue = !_visualNotifications.value
        _visualNotifications.value = newValue
        runOnDbThread { encryptedSettings.visualNotifications = newValue }
    }

    fun toggleSoundNotifications() {
        val newValue = !_soundNotifications.value
        _soundNotifications.value = newValue
        runOnDbThread { encryptedSettings.soundNotifications = newValue }
    }
}
