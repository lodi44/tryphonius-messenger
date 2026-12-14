/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui.tray

import org.testng.SkipException
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Talks to the real session bus when there is one. On a machine without a
 * `StatusNotifierWatcher` the test is skipped instead of failing, so CI stays green while a
 * developer desktop still exercises registration, the properties and the menu tree end to end.
 */
class StatusNotifierItemTest {

    @Test
    fun testRegistersAndAnswersOnTheBus() {
        val connection = DBusConnection.connectSessionBus()
            ?: throw SkipException("no session bus")
        try {
            if (connection.getNameOwner("org.kde.StatusNotifierWatcher") == null) {
                throw SkipException("no StatusNotifierWatcher on this session bus")
            }
            val image = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)
            var shown = 0
            var quit = 0
            val item = StatusNotifierItem(
                connection = connection,
                title = "Tryphonius",
                tooltip = "Tryphonius",
                normalIcon = image,
                badgeIcon = image,
                showLabel = "Show Tryphonius",
                quitLabel = "Quit",
                onShow = { shown++ },
                onQuit = { quit++ },
            )
            try {
                assertTrue(item.start(), "the watcher should accept the item")

                val registered = registeredItems(connection)
                assertTrue(
                    registered.any { it.contains("StatusNotifierItem-") },
                    "the item should be in the watcher's registry, got $registered",
                )

                assertEquals("tryphonius", itemProperty(connection, item.serviceName, "Id"))
                assertEquals("ApplicationStatus", itemProperty(connection, item.serviceName, "Category"))

                val revision = menuRevision(connection, item.serviceName)
                assertEquals(1L, revision, "the menu tree should report its revision")
            } finally {
                item.dispose()
            }
        } finally {
            connection.close()
        }
    }

    private fun registeredItems(connection: DBusConnection): List<String> {
        val body = DBusWriter().apply {
            str("org.kde.StatusNotifierWatcher")
            str("RegisteredStatusNotifierItems")
        }.toByteArray()
        val reply = connection.callSync(
            destination = "org.kde.StatusNotifierWatcher",
            path = "/StatusNotifierWatcher",
            interfaceName = "org.freedesktop.DBus.Properties",
            member = "Get",
            signature = "ss",
            body = body,
        )
        val value = readValue(DBusReader(reply.body), "v")
        require(value is List<*>) { "expected a list of registered items, got $value" }
        return value.map { it.toString() }
    }

    private fun itemProperty(connection: DBusConnection, service: String, name: String): Any? {
        val body = DBusWriter().apply {
            str("org.kde.StatusNotifierItem")
            str(name)
        }.toByteArray()
        val reply = connection.callSync(
            destination = service,
            path = StatusNotifierItem.PATH,
            interfaceName = "org.freedesktop.DBus.Properties",
            member = "Get",
            signature = "ss",
            body = body,
        )
        return readValue(DBusReader(reply.body), "v")
    }

    private fun menuRevision(connection: DBusConnection, service: String): Long {
        val body = DBusWriter().apply {
            i32(0) // parent id: the root
            i32(-1) // recursion depth: everything
            array(4) { } // requested property names: all
        }.toByteArray()
        val reply = connection.callSync(
            destination = service,
            path = DbusMenu.PATH,
            interfaceName = "com.canonical.dbusmenu",
            member = "GetLayout",
            signature = "iias",
            body = body,
        )
        return DBusReader(reply.body).u32()
    }
}
