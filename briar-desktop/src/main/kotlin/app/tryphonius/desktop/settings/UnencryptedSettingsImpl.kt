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

import app.tryphonius.desktop.settings.UnencryptedSettings.Language
import app.tryphonius.desktop.settings.UnencryptedSettings.Language.DEFAULT
import app.tryphonius.desktop.settings.UnencryptedSettings.Theme
import app.tryphonius.desktop.settings.UnencryptedSettings.Theme.AUTO
import app.tryphonius.desktop.utils.InternationalizationUtils
import app.tryphonius.desktop.utils.KLoggerUtils.e
import app.tryphonius.desktop.utils.KLoggerUtils.i
import app.tryphonius.desktop.utils.KLoggerUtils.w
import app.tryphonius.desktop.viewmodel.SingleStateEvent
import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.bramble.api.lifecycle.IoExecutor
import java.util.prefs.Preferences
import kotlin.reflect.KProperty

/**
 * Keys stored in the [java.util.prefs.Preferences] node of this class.
 *
 * This store is **not encrypted** (it cannot be: it is read before the database is
 * unlocked), so it must never contain message content, contact names, onion addresses,
 * passwords or anything else that identifies a person or a conversation. The full
 * contract is: theme, language, UI scale, the main window geometry and the two update
 * check preferences.
 * If a new key is needed, add it here and to
 * [app.tryphonius.desktop.settings.UnencryptedSettingsImplTest].
 */
const val PREF_THEME = "theme" // NON-NLS
const val PREF_LANG = "language" // NON-NLS
const val PREF_UI_SCALE = "uiScale" // NON-NLS
const val PREF_WINDOW_WIDTH = "windowWidth" // NON-NLS
const val PREF_WINDOW_HEIGHT = "windowHeight" // NON-NLS
const val PREF_WINDOW_MAXIMIZED = "windowMaximized" // NON-NLS
const val PREF_CHECK_FOR_UPDATES = "checkForUpdates" // NON-NLS
const val PREF_SKIPPED_UPDATE_VERSION = "skippedUpdateVersion" // NON-NLS
const val PREF_CLOSE_TO_TRAY = "closeToTray" // NON-NLS

/** Preference node of the previous branding, read once to migrate the UI settings. */
private const val LEGACY_PREFS_NODE = "org/briarproject/briar/desktop/settings" // NON-NLS

class UnencryptedSettingsImpl(
    unencryptedSettingsPostfix: String? = null,
) : UnencryptedSettings {

    companion object {
        private val LOG = KotlinLogging.logger {}
    }

    // used for unencrypted settings, namely theme, language and UI scale factor
    private val prefs = Preferences.userNodeForPackage(this::class.java).let { node ->
        if (unencryptedSettingsPostfix != null) {
            node.node(unencryptedSettingsPostfix)
        } else {
            node.also { it.migrateFromLegacyNode() }
        }
    }

    /**
     * Copies the settings of the previous branding (theme, language, UI scale) over once,
     * so that the app does not suddenly start in the wrong language or with the default
     * window size. Only runs while this node is still empty.
     */
    private fun Preferences.migrateFromLegacyNode() {
        try {
            if (keys().isNotEmpty()) return
            val root = Preferences.userRoot()
            if (!root.nodeExists(LEGACY_PREFS_NODE)) return
            val legacy = root.node(LEGACY_PREFS_NODE)
            val names = legacy.keys()
            if (names.isEmpty()) return
            names.forEach { key -> legacy.get(key, null)?.let { put(key, it) } }
            flush()
            LOG.i { "Copied ${names.size} setting(s) from the previous preference node" }
        } catch (e: Exception) {
            LOG.w(e) { "Could not migrate the old settings" }
        }
    }

    override val invalidateScreen = SingleStateEvent<Unit>()

    override var theme by EnumEntry(PREF_THEME, AUTO, Theme::class.java)

    override var language by EnumEntry(
        PREF_LANG,
        DEFAULT,
        Language::class.java,
        onChange = ::updateLocale,
    )

    override var uiScale by NullableFloatEntry(
        PREF_UI_SCALE,
        null,
    )

    override var windowWidth by NullableEntry<Int>(
        PREF_WINDOW_WIDTH,
        null,
        deserialize = { it?.toIntOrNull() },
        serialize = { it?.toString() },
    )

    override var windowHeight by NullableEntry<Int>(
        PREF_WINDOW_HEIGHT,
        null,
        deserialize = { it?.toIntOrNull() },
        serialize = { it?.toString() },
    )

    override var windowMaximized by Entry(
        PREF_WINDOW_MAXIMIZED,
        false,
        deserialize = { it.toBoolean() },
    )

    override var checkForUpdates by Entry(
        PREF_CHECK_FOR_UPDATES,
        false,
        deserialize = { it.toBoolean() },
    )

    override var closeToTray by Entry(
        PREF_CLOSE_TO_TRAY,
        true,
        deserialize = { it.toBoolean() },
    )

    override var skippedUpdateVersion by NullableEntry<String>(
        PREF_SKIPPED_UPDATE_VERSION,
        null,
        deserialize = { it?.takeIf { v -> v.isNotBlank() } },
        serialize = { it },
    )

    init {
        updateLocale(language)
    }

    private fun updateLocale(language: Language) {
        InternationalizationUtils.locale = language.locale
    }

    private open class Entry<T : Any>(
        private val key: String,
        private val default: T,
        private val deserialize: (string: String) -> T?,
        private val serialize: (value: T) -> String = { it.toString() },
        private val onChange: (value: T) -> Unit = {},
    ) {
        private lateinit var current: T

        operator fun getValue(thisRef: UnencryptedSettingsImpl, property: KProperty<*>): T {
            if (!::current.isInitialized) {
                current = deserialize(thisRef.prefs.get(key, serialize(default)))
                    ?: throw IllegalArgumentException()
            }
            return current
        }

        @IoExecutor
        operator fun setValue(thisRef: UnencryptedSettingsImpl, property: KProperty<*>, value: T) {
            // Note: the first write to a property may happen before its first read
            // (for example the window geometry, which is only written when the window is
            // closed). Comparing against `current` in that case would throw, so the
            // comparison is skipped until the value has been read or written once.
            if (::current.isInitialized && current == value) return

            current = value
            thisRef.prefs.put(key, serialize(value))
            thisRef.prefs.flush() // write preferences to disk
            onChange(value)
            thisRef.invalidateScreen.emit(Unit)
        }
    }

    private open class NullableEntry<T : Any>(
        private val key: String,
        private val default: T?,
        private val deserialize: (string: String?) -> T?,
        private val serialize: (value: T?) -> String? = { it.toString() },
        private val onChange: (value: T?) -> Unit = {},
    ) {
        private var read = false
        private var current: T? = null

        operator fun getValue(thisRef: UnencryptedSettingsImpl, property: KProperty<*>): T? {
            if (!read) {
                read = true
                current = deserialize(thisRef.prefs.get(key, serialize(default)))
            }
            return current
        }

        @IoExecutor
        operator fun setValue(thisRef: UnencryptedSettingsImpl, property: KProperty<*>, value: T?) {
            // See the comment in Entry.setValue above.
            if (read && current == value) return

            read = true
            current = value
            if (current == default || serialize(value) == null) {
                thisRef.prefs.remove(key)
            } else {
                thisRef.prefs.put(key, serialize(value))
            }
            thisRef.prefs.flush() // write preferences to disk
            onChange(value)
            thisRef.invalidateScreen.emit(Unit)
        }
    }

    private class EnumEntry<T : Enum<*>>(
        key: String,
        default: T,
        private val enumClass: Class<T>,
        serialize: (value: T) -> String = { it.toString() },
        deserialize: (string: String) -> T? = { string ->
            enumClass.enumConstants.find {
                serialize(it) == string
            } ?: run {
                LOG.e { "Unexpected enum value for ${enumClass.simpleName}: $string" }
                default
            }
        },
        onChange: (value: T) -> Unit = {},
    ) : Entry<T>(
        key, default, deserialize, serialize, onChange
    )

    private class NullableFloatEntry(
        key: String,
        default: Float?,
        deserialize: (string: String?) -> Float? = { it?.toFloatOrNull() },
        serialize: (value: Float?) -> String? = { it?.toString() },
        onChange: (value: Float?) -> Unit = {},
    ) : NullableEntry<Float>(
        key, default, deserialize, serialize, onChange
    )
}
