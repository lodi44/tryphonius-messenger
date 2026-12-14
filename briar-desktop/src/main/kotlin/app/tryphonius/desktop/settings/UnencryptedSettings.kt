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

import app.tryphonius.desktop.utils.InternationalizationUtils.i18n
import app.tryphonius.desktop.viewmodel.SingleStateEvent
import java.util.Locale

interface UnencryptedSettingsReadOnly {
    val theme: UnencryptedSettings.Theme
    val language: UnencryptedSettings.Language
    val uiScale: Float?

    /** Width of the main window in dp, or null if it has never been saved. */
    val windowWidth: Int?

    /** Height of the main window in dp, or null if it has never been saved. */
    val windowHeight: Int?

    val windowMaximized: Boolean

    /** Whether the user allowed Briar to check for new releases on start. */
    val checkForUpdates: Boolean

    /**
     * Whether closing the window keeps the app running in the status area instead of
     * quitting. A messenger that stops receiving once its window is closed is not one.
     */
    val closeToTray: Boolean

    /** Version the user dismissed the update banner for, or null. */
    val skippedUpdateVersion: String?

    val invalidateScreen: SingleStateEvent<Unit>
}

interface UnencryptedSettings : UnencryptedSettingsReadOnly {

    enum class Theme { AUTO, LIGHT, DARK }

    enum class Language {
        // special handling
        DEFAULT, EN,

        // languages as present in resources
        AR, BG, BN, CA, CS, DE, ES, ES_CU, FA, FR, GL, HE, HU, IS, IT, JA, KA, KO, LT,
        MY, NB, NL, PL, PT_PT, PT_BR, RO, RU, SK, SQ, SV, TR, UK, ZH_CN, ZH_TW;

        val locale: Locale by lazy {
            if (this == DEFAULT)
                Locale.getDefault()
            else Locale.forLanguageTag(name.replace('_', '-'))
        }

        private val _displayName: String by lazy { locale.getDisplayName(locale) }

        val displayName: String
            get() = if (this == DEFAULT)
                i18n("settings.display.language.auto")
            else _displayName
    }

    override var theme: Theme
    override var language: Language
    override var uiScale: Float?
    override var windowWidth: Int?
    override var windowHeight: Int?
    override var windowMaximized: Boolean
    override var checkForUpdates: Boolean
    override var closeToTray: Boolean
    override var skippedUpdateVersion: String?

    override val invalidateScreen: SingleStateEvent<Unit>
}
