/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui.tray

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8

/**
 * The subset of the D-Bus wire format this application needs.
 *
 * Plasma does not hand the events of a legacy XEmbed tray icon to the application, so the
 * status area icon has to be a StatusNotifierItem, and that lives on D-Bus. Pulling a D-Bus
 * library in for that one conversation would add a dependency tree (jnr, native unix sockets)
 * to the packaged app; the conversation needs four field types, one array, one struct and one
 * variant, so it is done here instead.
 *
 * Alignment rules and lengths follow the specification literally, because the receiver is
 * kded and it does not forgive. Offsets are always relative to the start of the block being
 * written; message bodies start on an eight-byte boundary, which is what makes that
 * equivalent to the absolute offset the specification asks for.
 */

internal const val TYPE_METHOD_CALL: Byte = 1
internal const val TYPE_METHOD_RETURN: Byte = 2
internal const val TYPE_ERROR: Byte = 3
internal const val TYPE_SIGNAL: Byte = 4

private const val FIELD_PATH: Byte = 1
private const val FIELD_INTERFACE: Byte = 2
private const val FIELD_MEMBER: Byte = 3
private const val FIELD_ERROR_NAME: Byte = 4
private const val FIELD_REPLY_SERIAL: Byte = 5
private const val FIELD_DESTINATION: Byte = 6
private const val FIELD_SENDER: Byte = 7
private const val FIELD_SIGNATURE: Byte = 8

/** A decoded message. [body] is the raw marshalled argument block. */
internal class DBusMessage(
    val type: Byte,
    val serial: Long,
    val replySerial: Long?,
    val path: String?,
    val interfaceName: String?,
    val member: String?,
    val destination: String?,
    val sender: String?,
    val errorName: String?,
    val signature: String,
    val body: ByteArray,
) {
    fun reader(): DBusReader = DBusReader(body)
}

/** Grows on demand and allows patching a length in after the fact. */
internal class DBusWriter {

    private var data = ByteArray(128)
    var size = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra > data.size) {
            var next = data.size * 2
            while (next < size + extra) next *= 2
            data = data.copyOf(next)
        }
    }

    fun toByteArray(): ByteArray = data.copyOf(size)

    fun align(boundary: Int) {
        while (size % boundary != 0) {
            ensure(1)
            data[size++] = 0
        }
    }

    fun u8(value: Int) {
        ensure(1)
        data[size++] = value.toByte()
    }

    fun i32(value: Int) {
        align(4)
        ensure(4)
        data[size++] = (value and 0xff).toByte()
        data[size++] = (value ushr 8 and 0xff).toByte()
        data[size++] = (value ushr 16 and 0xff).toByte()
        data[size++] = (value ushr 24 and 0xff).toByte()
    }

    fun u32(value: Long) = i32(value.toInt())

    fun i64(value: Long) {
        align(8)
        ensure(8)
        for (shift in 0 until 64 step 8) data[size++] = (value ushr shift and 0xff).toByte()
    }

    fun bool(value: Boolean) = i32(if (value) 1 else 0)

    fun str(value: String) {
        align(4)
        val bytes = value.toByteArray(UTF_8)
        i32(bytes.size)
        ensure(bytes.size + 1)
        bytes.copyInto(data, size)
        size += bytes.size
        data[size++] = 0
    }

    fun objectPath(value: String) = str(value)

    fun signature(value: String) {
        // 'g' is a one-byte length followed by the signature and a NUL, alignment 1.
        val bytes = value.toByteArray(UTF_8)
        u8(bytes.size)
        ensure(bytes.size + 1)
        bytes.copyInto(data, size)
        size += bytes.size
        data[size++] = 0
    }

    fun raw(bytes: ByteArray) {
        ensure(bytes.size)
        bytes.copyInto(data, size)
        size += bytes.size
    }

    /** Writes an array whose length field is filled in once the elements are written. */
    fun array(elementAlignment: Int, elements: DBusWriter.() -> Unit) {
        align(4)
        val lengthPosition = size
        i32(0)
        align(elementAlignment)
        val start = size
        elements.invoke(this)
        patchU32(lengthPosition, size - start)
    }

    /** Writes a variant: the value's own signature, then the value at its natural alignment. */
    fun variant(signature: String, value: DBusWriter.() -> Unit) {
        signature(signature)
        value.invoke(this)
    }

    fun patchU32(position: Int, value: Int) {
        data[position] = (value and 0xff).toByte()
        data[position + 1] = (value ushr 8 and 0xff).toByte()
        data[position + 2] = (value ushr 16 and 0xff).toByte()
        data[position + 3] = (value ushr 24 and 0xff).toByte()
    }
}

/** Reads what [DBusWriter] writes, with the same alignment rules. */
internal class DBusReader(private val data: ByteArray, var position: Int = 0) {

    fun align(boundary: Int) {
        while (position % boundary != 0) position++
    }

    fun remaining(): Int = data.size - position

    fun u8(): Int = data[position++].toInt() and 0xff

    fun i32(): Int {
        align(4)
        val v = (data[position].toInt() and 0xff) or
            ((data[position + 1].toInt() and 0xff) shl 8) or
            ((data[position + 2].toInt() and 0xff) shl 16) or
            ((data[position + 3].toInt() and 0xff) shl 24)
        position += 4
        return v
    }

    fun u32(): Long = i32().toLong() and 0xffffffffL

    fun i64(): Long {
        align(8)
        var v = 0L
        for (shift in 0 until 64 step 8) v = v or ((data[position++].toLong() and 0xff) shl shift)
        return v
    }

    fun bool(): Boolean = i32() != 0

    fun str(): String {
        align(4)
        val length = i32()
        val s = String(data, position, length, UTF_8)
        position += length + 1
        return s
    }

    fun objectPath(): String = str()

    fun signature(): String {
        val length = u8()
        val s = String(data, position, length, UTF_8)
        position += length + 1
        return s
    }

    fun skip(bytes: Int) {
        position += bytes
    }
}

/**
 * Reads one complete value of the type at the head of [signature], returning it as the natural
 * Kotlin counterpart and leaving [reader] after it. Only the types this app sends or receives
 * are handled; anything else throws, which is caught by the connection and logged rather than
 * taking the app down.
 */
internal fun readValue(reader: DBusReader, signature: String): Any? {
    val (type, _) = splitFirstType(signature)
    return readOne(reader, type)
}

private fun readOne(reader: DBusReader, type: String): Any? = when (type[0]) {
    'y' -> reader.u8()
    'b' -> reader.bool()
    'n', 'q' -> {
        reader.align(2)
        val v = (reader.u8() or (reader.u8() shl 8)).toShort()
        v
    }
    'i' -> reader.i32()
    'u' -> reader.u32()
    'x', 't' -> reader.i64()
    'd' -> {
        reader.align(8)
        java.lang.Double.longBitsToDouble(reader.i64())
    }
    's' -> reader.str()
    'o' -> reader.objectPath()
    'g' -> reader.signature()
    'v' -> {
        val variantSignature = reader.signature()
        readValue(reader, variantSignature)
    }
    'a' -> {
        val elementType = type.substring(1)
        reader.align(4)
        val byteLength = reader.i32()
        reader.align(alignmentOf(elementType))
        val end = reader.position + byteLength
        if (elementType[0] == '{') {
            val map = LinkedHashMap<Any?, Any?>()
            val inner = elementType.substring(1, elementType.length - 1)
            val (keyType, valueType) = splitDictEntry(inner)
            while (reader.position < end) {
                reader.align(8)
                val key = readValue(reader, keyType)
                val value = readValue(reader, valueType)
                map[key] = value
            }
            map
        } else {
            val list = ArrayList<Any?>()
            while (reader.position < end) {
                list.add(readValue(reader, elementType))
            }
            list
        }
    }
    '(' -> {
        val inner = type.substring(1, type.length - 1)
        reader.align(8)
        val values = ArrayList<Any?>()
        var remaining = inner
        while (remaining.isNotEmpty()) {
            val (head, tail) = splitFirstType(remaining)
            values.add(readValue(reader, head))
            remaining = tail
        }
        values
    }
    else -> throw IllegalArgumentException("Unsupported D-Bus type '$type'")
}

private fun splitDictEntry(inner: String): Pair<String, String> {
    val (key, rest) = splitFirstType(inner)
    return key to rest
}

/** Splits a signature into its first complete type and the remainder. */
internal fun splitFirstType(signature: String): Pair<String, String> {
    require(signature.isNotEmpty()) { "Empty signature" }
    return when (signature[0]) {
        'a' -> {
            val (inner, rest) = splitFirstType(signature.substring(1))
            "a$inner" to rest
        }
        '(', '{' -> {
            val open = signature[0]
            val close = if (open == '(') ')' else '}'
            var depth = 0
            var end = 0
            for (i in signature.indices) {
                when (signature[i]) {
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) {
                            end = i
                            break
                        }
                    }
                }
            }
            require(end > 0) { "Unbalanced container in '$signature'" }
            signature.substring(0, end + 1) to signature.substring(end + 1)
        }
        else -> signature.substring(0, 1) to signature.substring(1)
    }
}

/** The alignment a value of [type] needs, which is also the alignment of an array of it. */
internal fun alignmentOf(type: String): Int = when (type[0]) {
    'y', 'g' -> 1
    'n', 'q' -> 2
    'b', 'i', 'u', 's', 'o', 'a' -> 4
    'x', 't', 'd', '(', '{' -> 8
    'v' -> 1
    else -> 4
}

/** Encodes a complete message. Header fields are written first, then the body. */
internal fun encodeMessage(message: DBusMessage): ByteArray {
    val fields = DBusWriter()
    message.path?.let { writeField(fields, FIELD_PATH, "o", it) }
    message.interfaceName?.let { writeField(fields, FIELD_INTERFACE, "s", it) }
    message.member?.let { writeField(fields, FIELD_MEMBER, "s", it) }
    message.errorName?.let { writeField(fields, FIELD_ERROR_NAME, "s", it) }
    message.replySerial?.let { serial -> writeField(fields, FIELD_REPLY_SERIAL, "u", serial) }
    message.destination?.let { writeField(fields, FIELD_DESTINATION, "s", it) }
    message.sender?.let { writeField(fields, FIELD_SENDER, "s", it) }
    if (message.signature.isNotEmpty()) writeField(fields, FIELD_SIGNATURE, "g", message.signature)
    val fieldsBytes = fields.toByteArray()

    val out = ByteArrayOutputStream()
    out.write('l'.code) // little endian
    out.write(message.type.toInt())
    out.write(0) // flags
    out.write(1) // protocol version
    out.writeLittleEndian32(message.body.size)
    out.writeLittleEndian32(message.serial.toInt())
    out.writeLittleEndian32(fieldsBytes.size)
    out.write(fieldsBytes)
    // the body starts on an eight-byte boundary, which is also what makes body-relative
    // alignment equal to absolute alignment for everything inside it
    while (out.size() % 8 != 0) out.write(0)
    out.write(message.body)
    return out.toByteArray()
}

private fun writeField(fields: DBusWriter, code: Byte, type: String, value: Any) {
    fields.align(8) // struct (yv)
    fields.u8(code.toInt())
    fields.signature(type)
    when (type) {
        "o" -> fields.objectPath(value as String)
        "s" -> fields.str(value as String)
        "g" -> fields.signature(value as String)
        "u" -> fields.i32((value as Number).toInt())
        else -> throw IllegalArgumentException("Unsupported header field type $type")
    }
}

/** The total length of the message whose first sixteen bytes are [head]. */
internal fun messageLength(head: ByteArray): Int {
    val reader = DBusReader(head)
    reader.skip(4)
    // body length is the first uint after the four fixed single-byte fields
    val bodyLength = reader.i32()
    reader.skip(4) // serial
    val fieldsLength = reader.i32()
    val fieldsStart = 16
    val afterFields = fieldsStart + fieldsLength
    val bodyStart = afterFields + (8 - afterFields % 8) % 8
    return bodyStart + bodyLength
}

/** Decodes a message from a byte array of exactly its length. */
internal fun decodeMessage(bytes: ByteArray): DBusMessage {
    val reader = DBusReader(bytes)
    val endianness = reader.u8()
    require(endianness == 'l'.code || endianness == 'B'.code) { "Unsupported byte order" }
    val type = reader.u8().toByte()
    reader.u8() // flags
    reader.u8() // protocol version
    val bodyLength = reader.i32()
    val serial = reader.u32()
    val fieldsLength = reader.i32()
    val fieldsEnd = reader.position + fieldsLength

    var path: String? = null
    var interfaceName: String? = null
    var member: String? = null
    var destination: String? = null
    var sender: String? = null
    var errorName: String? = null
    var replySerial: Long? = null
    var signature = ""
    while (reader.position < fieldsEnd) {
        reader.align(8)
        val code = reader.u8().toByte()
        val fieldType = reader.signature()
        when (code) {
            FIELD_PATH -> path = readValue(reader, fieldType) as String
            FIELD_INTERFACE -> interfaceName = readValue(reader, fieldType) as String
            FIELD_MEMBER -> member = readValue(reader, fieldType) as String
            FIELD_DESTINATION -> destination = readValue(reader, fieldType) as String
            FIELD_SENDER -> sender = readValue(reader, fieldType) as String
            FIELD_ERROR_NAME -> errorName = readValue(reader, fieldType) as String
            FIELD_REPLY_SERIAL -> replySerial = (readValue(reader, fieldType) as Long)
            FIELD_SIGNATURE -> signature = readValue(reader, fieldType) as String
            else -> readValue(reader, fieldType)
        }
    }
    reader.align(8)
    val body = if (bodyLength > 0) bytes.copyOfRange(reader.position, reader.position + bodyLength)
    else ByteArray(0)
    return DBusMessage(
        type = type,
        serial = serial,
        replySerial = replySerial,
        path = path,
        interfaceName = interfaceName,
        member = member,
        destination = destination,
        sender = sender,
        errorName = errorName,
        signature = signature,
        body = body,
    )
}

private fun ByteArrayOutputStream.writeLittleEndian32(value: Int) {
    write(value and 0xff)
    write(value ushr 8 and 0xff)
    write(value ushr 16 and 0xff)
    write(value ushr 24 and 0xff)
}
