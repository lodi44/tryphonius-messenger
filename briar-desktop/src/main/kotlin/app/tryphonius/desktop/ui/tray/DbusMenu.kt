/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui.tray

import io.github.oshai.kotlinlogging.KotlinLogging

/**
 * The context menu of the status area icon, exposed as a `com.canonical.dbusmenu`.
 *
 * Plasma does not use the AWT popup menu of a tray icon (it never sees it), so the
 * "show" and "quit" entries have to be published as a menu tree on the bus. The tree is
 * static here: a root with [show], a separator and [quit].
 */
internal class DbusMenu(
    private val showLabel: String,
    private val quitLabel: String,
    private val onShow: () -> Unit,
    private val onQuit: () -> Unit,
) : DBusHandler {

    private val LOG = KotlinLogging.logger {}

    override val path = PATH

    private data class Entry(val id: Int, val properties: List<Pair<String, Any?>>, val children: List<Int>)

    private val entries = listOf(
        Entry(ROOT_ID, emptyList(), listOf(SHOW_ID, SEPARATOR_ID, QUIT_ID)),
        Entry(
            SHOW_ID,
            listOf("label" to showLabel, "enabled" to true, "visible" to true),
            emptyList(),
        ),
        Entry(SEPARATOR_ID, listOf("type" to "separator"), emptyList()),
        Entry(
            QUIT_ID,
            listOf("label" to quitLabel, "enabled" to true, "visible" to true),
            emptyList(),
        ),
    )

    private fun entry(id: Int): Entry? = entries.firstOrNull { it.id == id }

    override fun handle(message: DBusMessage): DBusReply? {
        when (message.interfaceName) {
            "org.freedesktop.DBus.Introspectable" -> return DBusReply(
                "s",
                DBusWriter().apply { str(INTROSPECT) }.toByteArray(),
            )
            "org.freedesktop.DBus.Properties" -> return menuProperties(message)
            "com.canonical.dbusmenu" -> return when (message.member) {
                "GetLayout" -> {
                    LOG.info { "Status area menu: layout requested" }
                    getLayout(message)
                }
                "GetGroupProperties" -> getGroupProperties(message)
                "GetProperty" -> getProperty(message)
                "Event" -> event(message)
                "EventGroup" -> DBusReply.EMPTY
                "AboutToShow" -> aboutToShow()
                "AboutToShowGroup" -> aboutToShowGroup()
                else -> throw DBusCallError(
                    "org.freedesktop.DBus.Error.UnknownMethod",
                    "unknown method ${message.member}",
                )
            }
        }
        throw DBusCallError("org.freedesktop.DBus.Error.UnknownMethod", "unknown interface")
    }

    private fun aboutToShow(): DBusReply {
        val body = DBusWriter().apply { bool(false) }.toByteArray()
        return DBusReply("b", body)
    }

    private fun aboutToShowGroup(): DBusReply {
        val body = DBusWriter().apply {
            align(8)
            array(4) { } // ids about to show
            array(4) { } // ids updated
        }.toByteArray()
        return DBusReply("(aiai)", body)
    }

    private fun getLayout(message: DBusMessage): DBusReply {
        val reader = message.reader()
        val parentId = reader.i32()
        val depth = reader.i32()
        val parent = entry(parentId) ?: throw DBusCallError(
            "org.freedesktop.DBus.Error.InvalidArgs",
            "no menu item $parentId",
        )
        val body = DBusWriter().apply {
            i32(REVISION)
            array(8) { writeItem(this, parent, depth) }
        }.toByteArray()
        return DBusReply("ua(ia{sv}av)", body)
    }

    private fun getGroupProperties(message: DBusMessage): DBusReply {
        val reader = message.reader()
        // 'ai' is an array, so its length is in bytes, not in elements.
        reader.align(4)
        val byteLength = reader.i32()
        reader.align(4)
        val ids = IntArray(byteLength / 4) { reader.i32() }
        val body = DBusWriter().apply {
            array(8) {
                for (id in ids) {
                    val item = entry(id) ?: continue
                    align(8)
                    i32(item.id)
                    writeProperties(this, item.properties)
                }
            }
        }.toByteArray()
        return DBusReply("a(ia{sv})", body)
    }

    private fun getProperty(message: DBusMessage): DBusReply {
        val reader = message.reader()
        val id = reader.i32()
        val name = reader.str()
        val item = entry(id) ?: throw DBusCallError(
            "org.freedesktop.DBus.Error.InvalidArgs",
            "no menu item $id",
        )
        val pair = item.properties.firstOrNull { it.first == name }
            ?: throw DBusCallError(
                "org.freedesktop.DBus.Error.InvalidArgs",
                "no property $name on $id",
            )
        val body = DBusWriter().apply {
            variant(signatureOf(pair.second)) { writePropertyValue(this, pair.second) }
        }.toByteArray()
        return DBusReply("v", body)
    }

    private fun event(message: DBusMessage): DBusReply? {
        val reader = message.reader()
        val id = reader.i32()
        val eventId = reader.str()
        LOG.info { "Status area menu: item $id, event $eventId" }
        if (eventId == "clicked") {
            LOG.info { "Status area menu: entry $id clicked" }
            when (id) {
                SHOW_ID -> onShow()
                QUIT_ID -> onQuit()
            }
        }
        return DBusReply.EMPTY
    }

    private fun menuProperties(message: DBusMessage): DBusReply {
        val reader = message.reader()
        return when (message.member) {
            "Get" -> {
                reader.str()
                val name = reader.str()
                val body = DBusWriter().apply {
                    variant(signatureOfMenuProperty(name)) { writeMenuProperty(this, name) }
                }.toByteArray()
                DBusReply("v", body)
            }
            "GetAll" -> {
                reader.str()
                val body = DBusWriter().apply {
                    array(8) {
                        for (name in MENU_PROPERTIES) {
                            align(8)
                            str(name)
                            variant(signatureOfMenuProperty(name)) { writeMenuProperty(this, name) }
                        }
                    }
                }.toByteArray()
                DBusReply("a{sv}", body)
            }
            else -> throw DBusCallError(
                "org.freedesktop.DBus.Error.UnknownMethod",
                "unknown method ${message.member}",
            )
        }
    }

    private fun writeItem(writer: DBusWriter, item: Entry, depth: Int) {
        writer.align(8)
        writer.i32(item.id)
        writeProperties(writer, item.properties)
        writer.array(1) {
            if (depth == 0) return@array
            for (childId in item.children) {
                val child = entry(childId) ?: continue
                variant("(ia{sv}av)") { writeItem(this, child, if (depth < 0) depth else depth - 1) }
            }
        }
    }

    private fun writeProperties(writer: DBusWriter, properties: List<Pair<String, Any?>>) {
        writer.array(8) {
            for ((name, value) in properties) {
                align(8)
                str(name)
                variant(signatureOf(value)) { writePropertyValue(this, value) }
            }
        }
    }

    private fun signatureOf(value: Any?): String = when (value) {
        is Boolean -> "b"
        else -> "s"
    }

    private fun writePropertyValue(writer: DBusWriter, value: Any?) {
        when (value) {
            is Boolean -> writer.bool(value)
            null -> writer.str("")
            else -> writer.str(value.toString())
        }
    }

    private fun signatureOfMenuProperty(name: String): String = when (name) {
        "Version" -> "u"
        "IconThemePath" -> "as"
        else -> "s"
    }

    private fun writeMenuProperty(writer: DBusWriter, name: String) {
        when (name) {
            "Version" -> writer.i32(VERSION)
            "TextDirection" -> writer.str("ltr")
            "Status" -> writer.str("normal")
            "IconThemePath" -> writer.array(4) { }
            else -> throw IllegalArgumentException("no menu property $name")
        }
    }

    companion object {
        const val PATH = "/MenuBar"
        private const val ROOT_ID = 0
        private const val SHOW_ID = 1
        private const val SEPARATOR_ID = 2
        private const val QUIT_ID = 3
        private const val REVISION = 1
        private const val VERSION = 3

        private val MENU_PROPERTIES = listOf("Version", "TextDirection", "Status", "IconThemePath")

        private val INTROSPECT = """
            <!DOCTYPE node PUBLIC "-//freedesktop//DTD D-BUS Object Introspection 1.0//EN"
             "http://www.freedesktop.org/standards/dbus/1.0/introspect.dtd">
            <node>
              <interface name="com.canonical.dbusmenu">
                <property name="Version" type="u" access="read"/>
                <property name="TextDirection" type="s" access="read"/>
                <property name="Status" type="s" access="read"/>
                <property name="IconThemePath" type="as" access="read"/>
                <method name="GetLayout">
                  <arg name="parentId" type="i" direction="in"/>
                  <arg name="recursionDepth" type="i" direction="in"/>
                  <arg name="propertyNames" type="as" direction="in"/>
                  <arg name="revision" type="u" direction="out"/>
                  <arg name="layout" type="a(ia{sv}av)" direction="out"/>
                </method>
                <method name="GetGroupProperties">
                  <arg name="ids" type="ai" direction="in"/>
                  <arg name="propertyNames" type="as" direction="in"/>
                  <arg name="properties" type="a(ia{sv})" direction="out"/>
                </method>
                <method name="GetProperty">
                  <arg name="id" type="i" direction="in"/>
                  <arg name="name" type="s" direction="in"/>
                  <arg name="value" type="v" direction="out"/>
                </method>
                <method name="Event">
                  <arg name="id" type="i" direction="in"/>
                  <arg name="eventId" type="s" direction="in"/>
                  <arg name="data" type="v" direction="in"/>
                  <arg name="timestamp" type="u" direction="in"/>
                </method>
                <method name="EventGroup">
                  <arg name="events" type="a(isvu)" direction="in"/>
                </method>
                <method name="AboutToShow">
                  <arg name="id" type="i" direction="in"/>
                  <arg name="needUpdate" type="b" direction="out"/>
                </method>
                <method name="AboutToShowGroup">
                  <arg name="ids" type="ai" direction="in"/>
                  <arg name="updatesNeeded" type="ai" direction="out"/>
                  <arg name="idErrors" type="ai" direction="out"/>
                </method>
                <signal name="LayoutUpdated"><arg type="u"/><arg type="i"/></signal>
              </interface>
            </node>
        """.trimIndent()
    }
}
