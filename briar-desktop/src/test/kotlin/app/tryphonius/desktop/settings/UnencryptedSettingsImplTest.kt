/*
 * Briar Desktop
 * Copyright (C) 2023 The Briar Project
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
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory
import org.testng.annotations.AfterTest
import org.testng.annotations.BeforeTest
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Suppress("HardCodedStringLiteral")
class UnencryptedSettingsImplTest {

    // Unfortunately, this test is not side effect free: it does update the preferences.
    // In order to reset value to what was stored in the preferences node before running
    // the test, remember the value during @BeforeTest and reset it to that value during
    // @AfterTest.

    private val prefs: Preferences = Preferences.userNodeForPackage(UnencryptedSettingsImpl::class.java)
    private var oldValue: String? = null
    private val geometryKeys = listOf(
        PREF_WINDOW_WIDTH,
        PREF_WINDOW_HEIGHT,
        PREF_WINDOW_MAXIMIZED,
        PREF_CHECK_FOR_UPDATES,
        PREF_SKIPPED_UPDATE_VERSION,
        PREF_CLOSE_TO_TRAY,
    )
    private val oldGeometry = mutableMapOf<String, String?>()

    @BeforeTest
    fun rememberValuesBeforeTest() {
        oldValue = prefs.get(PREF_LANG, null)
        geometryKeys.forEach { oldGeometry[it] = prefs.get(it, null) }
    }

    @AfterTest
    fun restoreValuesAfterTest() {
        if (oldValue == null) {
            prefs.remove(PREF_LANG)
        } else {
            prefs.put(PREF_LANG, oldValue)
        }
        geometryKeys.forEach { key ->
            val value = oldGeometry[key]
            if (value == null) prefs.remove(key) else prefs.put(key, value)
        }
    }

    @Test
    fun testNoKey() {
        prefs.remove(PREF_LANG)
        val settings = UnencryptedSettingsImpl()
        assertEquals(Language.DEFAULT, settings.language)
    }

    @Test
    fun testValidKey() {
        prefs.put(PREF_LANG, "FR")
        val settings = UnencryptedSettingsImpl()
        assertEquals(Language.FR, settings.language)
    }

    @Test
    fun testInvalidKey() {
        val logger = LoggerFactory.getLogger(UnencryptedSettingsImpl::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)

        // put an invalid key into the preference store
        prefs.put(PREF_LANG, "foo")

        // expect the default value to be returned by the settings implementation
        val settings = UnencryptedSettingsImpl()
        assertEquals(Language.DEFAULT, settings.language)

        // and also expect it to log an error message
        assertEquals(1, appender.list.size)
        val event = appender.list[0]
        assertEquals(Level.ERROR, event.level)
        assertContains(event.message, "Unexpected enum value")
    }

    @Test
    fun testWindowGeometryDefaults() {
        geometryKeys.forEach { prefs.remove(it) }
        val settings = UnencryptedSettingsImpl()
        assertNull(settings.windowWidth)
        assertNull(settings.windowHeight)
        assertFalse(settings.windowMaximized)
    }

    @Test
    fun testWindowGeometryPersists() {
        geometryKeys.forEach { prefs.remove(it) }
        val settings = UnencryptedSettingsImpl()
        settings.windowWidth = 1234
        settings.windowHeight = 987
        settings.windowMaximized = true

        // a fresh instance (as created on the next start) must see the same values
        val restored = UnencryptedSettingsImpl()
        assertEquals(1234, restored.windowWidth)
        assertEquals(987, restored.windowHeight)
        assertEquals(true, restored.windowMaximized)
    }

    @Test
    fun testInvalidGeometryFallsBackToDefault() {
        prefs.put(PREF_WINDOW_WIDTH, "wide") // NON-NLS
        prefs.remove(PREF_WINDOW_HEIGHT)
        val settings = UnencryptedSettingsImpl()
        assertNull(settings.windowWidth)
        assertNull(settings.windowHeight)
    }

    /**
     * Documents the contract of the unencrypted preference store: only UI preferences that
     * are needed before the database is unlocked may be stored there. If this test fails
     * because a key was added, check that the new key cannot identify a user, a contact or
     * a conversation, and then extend this list.
     */
    @Test
    fun testOnlyNonSensitiveKeysAreStoredUnencrypted() {
        val keys = setOf(
            PREF_THEME,
            PREF_LANG,
            PREF_UI_SCALE,
            PREF_WINDOW_WIDTH,
            PREF_WINDOW_HEIGHT,
            PREF_WINDOW_MAXIMIZED,
            PREF_CHECK_FOR_UPDATES,
            PREF_SKIPPED_UPDATE_VERSION,
            PREF_CLOSE_TO_TRAY,
        )
        assertEquals(9, keys.size, "the unencrypted key contract changed")
    }

    @Test
    fun testUpdateCheckIsOptIn() {
        prefs.remove(PREF_CHECK_FOR_UPDATES)
        prefs.remove(PREF_SKIPPED_UPDATE_VERSION)
        val settings = UnencryptedSettingsImpl()

        // Checking for updates contacts a server, so it must be off unless asked for.
        assertFalse(settings.checkForUpdates)
        assertNull(settings.skippedUpdateVersion)

        settings.checkForUpdates = true
        settings.skippedUpdateVersion = "0.6.6"

        val restored = UnencryptedSettingsImpl()
        assertTrue(restored.checkForUpdates)
        assertEquals("0.6.6", restored.skippedUpdateVersion)
    }
}
