/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui.tray

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * The D-Bus codec is hand written, so the round trip is checked here: a message that kded
 * would send has to come out of [decodeMessage] the way [encodeMessage] put it in, including
 * the lengths that decide where the body starts.
 */
class DBusWireTest {

    @Test
    fun testMethodCallRoundTrip() {
        val body = DBusWriter().apply {
            str("org.example")
            str("Do")
        }.toByteArray()
        val message = DBusMessage(
            type = TYPE_METHOD_CALL,
            serial = 7,
            replySerial = null,
            path = "/nodes/1",
            interfaceName = "org.example.Interface",
            member = "Do",
            destination = "org.example.Service",
            sender = null,
            errorName = null,
            signature = "ss",
            body = body,
        )
        val encoded = encodeMessage(message)
        assertEquals(encoded.size, messageLength(encoded.copyOfRange(0, 16)))

        val decoded = decodeMessage(encoded)
        assertEquals(TYPE_METHOD_CALL, decoded.type)
        assertEquals(7L, decoded.serial)
        assertEquals("/nodes/1", decoded.path)
        assertEquals("org.example.Interface", decoded.interfaceName)
        assertEquals("Do", decoded.member)
        assertEquals("org.example.Service", decoded.destination)
        assertEquals("ss", decoded.signature)
        assertContentEquals(body, decoded.body)
        val reader = decoded.reader()
        assertEquals("org.example", reader.str())
        assertEquals("Do", reader.str())
    }

    @Test
    fun testReplySerialSurvives() {
        val message = DBusMessage(
            type = TYPE_METHOD_RETURN,
            serial = 9,
            replySerial = 42,
            path = null,
            interfaceName = null,
            member = null,
            destination = ":1.2",
            sender = null,
            errorName = null,
            signature = "u",
            body = DBusWriter().apply { i32(3) }.toByteArray(),
        )
        val decoded = decodeMessage(encodeMessage(message))
        assertEquals(42L, decoded.replySerial)
        assertEquals(3L, DBusReader(decoded.body).u32())
    }

    @Test
    fun testDictionaryOfVariantsRoundTrip() {
        // a{sv} with one string property, the shape every Properties.GetAll answer uses.
        val writer = DBusWriter()
        writer.array(8) {
            align(8)
            str("label")
            variant("s") { str("Show Tryphonius") }
        }
        val decoded = readValue(DBusReader(writer.toByteArray()), "a{sv}") as Map<*, *>
        assertEquals(1, decoded.size)
        assertEquals("Show Tryphonius", decoded["label"])
    }

    @Test
    fun testIconPixmapArrayRoundTrip() {
        // a(iiay): width, height, then the ARGB32 bytes.
        val pixels = Argb32(2, 1, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val writer = DBusWriter().apply { iconPixmaps(pixels) }
        val decoded = readValue(DBusReader(writer.toByteArray()), "a(iiay)") as List<*>
        assertEquals(1, decoded.size)
        val entry = decoded[0] as List<*>
        assertEquals(2, entry[0])
        assertEquals(1, entry[1])
        val bytes = entry[2] as List<*>
        assertEquals(8, bytes.size)
        assertEquals(1, bytes[0])
    }

    @Test
    fun testTextDirectionArrayIsEmptyButValid() {
        val writer = DBusWriter().apply { array(4) { } }
        assertContentEquals(byteArrayOf(0, 0, 0, 0), writer.toByteArray())
    }
}
