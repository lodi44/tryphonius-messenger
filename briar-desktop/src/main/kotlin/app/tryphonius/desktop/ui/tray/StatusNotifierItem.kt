/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui.tray

import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.Image
import java.awt.image.BufferedImage

/**
 * The status area icon as Plasma understands it: a StatusNotifierItem on the session bus.
 *
 * A legacy XEmbed icon (what [java.awt.SystemTray] produces) is drawn by Plasma but its
 * clicks and menu do not reach the application, which is why the window could only be
 * minimised on Plasma before. The StatusNotifierItem is the protocol Plasma actually
 * implements, and it carries the icon, the tooltip, the unread badge and the menu.
 */
internal class StatusNotifierItem(
    private val connection: DBusConnection,
    private val title: String,
    private val tooltip: String,
    normalIcon: Image,
    badgeIcon: Image,
    private val showLabel: String,
    private val quitLabel: String,
    private val onShow: () -> Unit,
    private val onQuit: () -> Unit,
) {

    private val LOG = KotlinLogging.logger {}

    internal val serviceName = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-1"

    @Volatile
    private var normalPixels = toArgb32(normalIcon)

    @Volatile
    private var badgePixels = toArgb32(badgeIcon)

    @Volatile
    private var unread = false

    private val menu = DbusMenu(showLabel, quitLabel, onShow, onQuit)

    /** Registers the item with the watcher. Returns false if Plasma does not pick it up. */
    fun start(): Boolean {
        if (!connection.requestName(serviceName)) {
            LOG.warn { "Could not own $serviceName" }
            return false
        }
        connection.addHandler(ItemHandler())
        connection.addHandler(menu)
        return try {
            val body = DBusWriter().apply { str(serviceName) }.toByteArray()
            connection.callSync(
                destination = "org.kde.StatusNotifierWatcher",
                path = "/StatusNotifierWatcher",
                interfaceName = "org.kde.StatusNotifierWatcher",
                member = "RegisterStatusNotifierItem",
                signature = "s",
                body = body,
            )
            LOG.info { "Registered $serviceName with the StatusNotifierWatcher" }
            true
        } catch (e: Exception) {
            LOG.warn(e) { "The StatusNotifierWatcher did not accept the item" }
            connection.removeHandler(menu)
            false
        }
    }

    /** Swaps the plain icon for the badged one and tells the host to redraw. */
    fun setUnread(hasUnread: Boolean) {
        if (unread == hasUnread) return
        unread = hasUnread
        // NewIcon carries no arguments: the host re-reads the IconPixmap property.
        connection.emit(PATH, IFACE, "NewIcon", "", ByteArray(0))
    }

    fun dispose() {
        connection.removeHandler(menu)
        connection.releaseName(serviceName)
    }

    private fun status(): String = "Active"

    private inner class ItemHandler : DBusHandler {
        override val path = PATH
        override fun handle(message: DBusMessage): DBusReply? {
            when (message.interfaceName) {
                "org.freedesktop.DBus.Properties" -> return properties(message)
                "org.freedesktop.DBus.Introspectable" -> return DBusReply(
                    "s",
                    DBusWriter().apply { str(INTROSPECT) }.toByteArray(),
                )
                "org.kde.StatusNotifierItem" -> return when (message.member) {
                    "Activate", "SecondaryActivate" -> {
                        LOG.info { "Status area icon activated (${message.member})" }
                        onShow()
                        DBusReply.EMPTY
                    }
                    "ContextMenu" -> DBusReply.EMPTY
                    "Scroll" -> DBusReply.EMPTY
                    else -> throw DBusCallError(
                        "org.freedesktop.DBus.Error.UnknownMethod",
                        "unknown method ${message.member}",
                    )
                }
                // A few hosts probe with no interface; answer as if it were the item.
                null -> {
                    onShow()
                    return DBusReply.EMPTY
                }
            }
            throw DBusCallError("org.freedesktop.DBus.Error.UnknownMethod", "unknown interface")
        }

        private fun properties(message: DBusMessage): DBusReply {
            val reader = message.reader()
            return when (message.member) {
                "Get" -> {
                    reader.str() // interface
                    val name = reader.str()
                    if (name !in PROPERTY_NAMES) {
                        throw DBusCallError("org.freedesktop.DBus.Error.UnknownProperty", "no $name")
                    }
                    val body = DBusWriter().apply {
                        variant(signatureOf(name)) { writeProperty(this, name) }
                    }.toByteArray()
                    DBusReply("v", body)
                }
                "GetAll" -> {
                    reader.str() // interface
                    val body = DBusWriter().apply {
                        array(8) {
                            for (name in PROPERTY_NAMES) {
                                align(8)
                                str(name)
                                variant(signatureOf(name)) { writeProperty(this, name) }
                            }
                        }
                    }.toByteArray()
                    DBusReply("a{sv}", body)
                }
                "Set" -> throw DBusCallError(
                    "org.freedesktop.DBus.Error.PropertyReadOnly",
                    "properties are read-only",
                )
                else -> throw DBusCallError(
                    "org.freedesktop.DBus.Error.UnknownMethod",
                    "unknown method ${message.member}",
                )
            }
        }
    }

    private fun signatureOf(name: String): String = when (name) {
        "IconPixmap", "AttentionIconPixmap" -> "a(iiay)"
        "ToolTip" -> "(sa(iiay)ss)"
        "Menu" -> "o"
        "ItemIsMenu" -> "b"
        "WindowId" -> "u"
        else -> "s"
    }

    private fun writeProperty(writer: DBusWriter, name: String) {
        when (name) {
            "Category" -> writer.str("ApplicationStatus")
            "Id" -> writer.str("tryphonius")
            "Title" -> writer.str(title)
            "Status" -> writer.str(status())
            "IconName" -> writer.str("")
            "IconThemePath" -> writer.str("")
            "Menu" -> writer.objectPath(DbusMenu.PATH)
            // false: a left click must reach Activate and show the window. With this true
            // Plasma opens the context menu instead and Activate never arrives, which is
            // exactly how the icon ended up doing nothing on a click.
            "ItemIsMenu" -> writer.bool(false)
            "WindowId" -> writer.i32(0)
            "AttentionIconName" -> writer.str("")
            "IconPixmap" -> writer.iconPixmaps(if (unread) badgePixels else normalPixels)
            "AttentionIconPixmap" -> writer.iconPixmaps(badgePixels)
            "ToolTip" -> {
                writer.align(8)
                writer.str("")
                writer.iconPixmaps(normalPixels)
                writer.str(tooltip)
                writer.str("")
            }
            else -> throw IllegalArgumentException("no property $name")
        }
    }

    companion object {
        const val PATH = "/StatusNotifierItem"
        const val IFACE = "org.kde.StatusNotifierItem"

        private val PROPERTY_NAMES = listOf(
            "Category",
            "Id",
            "Title",
            "Status",
            "IconName",
            "IconPixmap",
            "AttentionIconName",
            "AttentionIconPixmap",
            "Menu",
            "ItemIsMenu",
            "WindowId",
            "ToolTip",
        )

        private val INTROSPECT = """
            <!DOCTYPE node PUBLIC "-//freedesktop//DTD D-BUS Object Introspection 1.0//EN"
             "http://www.freedesktop.org/standards/dbus/1.0/introspect.dtd">
            <node>
              <interface name="org.kde.StatusNotifierItem">
                <property name="Category" type="s" access="read"/>
                <property name="Id" type="s" access="read"/>
                <property name="Title" type="s" access="read"/>
                <property name="Status" type="s" access="read"/>
                <property name="IconName" type="s" access="read"/>
                <property name="IconPixmap" type="a(iiay)" access="read"/>
                <property name="AttentionIconPixmap" type="a(iiay)" access="read"/>
                <property name="Menu" type="o" access="read"/>
                <property name="ItemIsMenu" type="b" access="read"/>
                <property name="ToolTip" type="(sa(iiay)ss)" access="read"/>
                <property name="WindowId" type="u" access="read"/>
                <method name="Activate"><arg name="x" type="i" direction="in"/>
                  <arg name="y" type="i" direction="in"/></method>
                <method name="SecondaryActivate"><arg name="x" type="i" direction="in"/>
                  <arg name="y" type="i" direction="in"/></method>
                <method name="ContextMenu"><arg name="x" type="i" direction="in"/>
                  <arg name="y" type="i" direction="in"/></method>
                <method name="Scroll"><arg name="delta" type="i" direction="in"/>
                  <arg name="orientation" type="s" direction="in"/></method>
                <signal name="NewIcon"/>
                <signal name="NewStatus"><arg type="s"/></signal>
                <signal name="NewToolTip"/>
                <signal name="NewTitle"/>
              </interface>
              <interface name="org.freedesktop.DBus.Properties">
                <method name="Get"><arg type="s" direction="in"/><arg type="s" direction="in"/>
                  <arg type="v" direction="out"/></method>
                <method name="GetAll"><arg type="s" direction="in"/>
                  <arg type="a{sv}" direction="out"/></method>
                <method name="Set"><arg type="s" direction="in"/><arg type="s" direction="in"/>
                  <arg type="v" direction="in"/></method>
              </interface>
              <node name="MenuBar"/>
            </node>
        """.trimIndent()

        /** Converts an AWT image to the ARGB32 network-byte-order pixels SNI carries. */
        fun toArgb32(image: Image): Argb32 {
            val width = image.getWidth(null).coerceAtLeast(1)
            val height = image.getHeight(null).coerceAtLeast(1)
            val buffered = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            val graphics = buffered.createGraphics()
            graphics.drawImage(image, 0, 0, null)
            graphics.dispose()
            val bytes = ByteArray(width * height * 4)
            var index = 0
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val argb = buffered.getRGB(x, y)
                    bytes[index++] = (argb ushr 24 and 0xff).toByte()
                    bytes[index++] = (argb ushr 16 and 0xff).toByte()
                    bytes[index++] = (argb ushr 8 and 0xff).toByte()
                    bytes[index++] = (argb and 0xff).toByte()
                }
            }
            return Argb32(width, height, bytes)
        }
    }
}

/** Plain ARGB32 pixels ready to be written as an SNI `(iiay)` pixmap. */
internal class Argb32(val width: Int, val height: Int, val bytes: ByteArray)

/** Writes an `a(iiay)` icon pixmap array. */
internal fun DBusWriter.iconPixmaps(pixels: Argb32?) {
    array(8) {
        if (pixels == null) return@array
        align(8)
        i32(pixels.width)
        i32(pixels.height)
        array(1) { raw(pixels.bytes) }
    }
}
