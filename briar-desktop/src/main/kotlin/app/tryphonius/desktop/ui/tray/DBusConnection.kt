/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui.tray

import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.EOFException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets.US_ASCII
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** What a handler returns for a method call: a signature and an already marshalled body. */
internal class DBusReply(val signature: String, val body: ByteArray) {
    companion object {
        val EMPTY = DBusReply("", ByteArray(0))
    }
}

/** An error reply, raised by a handler to answer with a D-Bus error instead of a value. */
internal class DBusCallError(val errorName: String, message: String) : Exception(message)

/** Handles method calls addressed to one object path. */
internal interface DBusHandler {
    val path: String
    fun handle(message: DBusMessage): DBusReply?
}

/**
 * A private connection to the session bus, enough for one StatusNotifierItem.
 *
 * It authenticates with `EXTERNAL` (the kernel already vouched for the peer) and then runs a
 * single non-blocking I/O thread over a selector. A single thread is not a detail: a blocking
 * unix [SocketChannel] holds its lock for the whole duration of a read, so a write from another
 * thread while the reader waits deadlocks. Handlers still run off the I/O thread so a slow one
 * cannot stall the socket.
 */
internal class DBusConnection private constructor(private val channel: SocketChannel) {

    private val LOG = KotlinLogging.logger {}

    private val serials = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableFuture<DBusMessage>>()
    private val handlers = CopyOnWriteArrayList<DBusHandler>()
    private val outgoing = LinkedBlockingQueue<ByteBuffer>()
    private val closed = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "dbus-handler").apply { isDaemon = true }
    }

    private lateinit var selector: Selector
    private lateinit var ioThread: Thread
    private var inbox = ByteArray(0)

    /** The unique name the bus gave us. */
    lateinit var uniqueName: String
        private set

    fun addHandler(handler: DBusHandler) = handlers.add(handler)

    fun removeHandler(handler: DBusHandler) = handlers.remove(handler)

    private fun startIo() {
        channel.configureBlocking(false)
        selector = Selector.open()
        channel.register(selector, SelectionKey.OP_READ)
        ioThread = Thread(this::ioLoop, "dbus-io").apply {
            isDaemon = true
            start()
        }
        // Hello makes the bus tell us our unique name.
        uniqueName = DBusReader(
            callSync(
                destination = "org.freedesktop.DBus",
                path = "/org/freedesktop/DBus",
                interfaceName = "org.freedesktop.DBus",
                member = "Hello",
                signature = "",
                body = ByteArray(0),
            ).body,
        ).str()
    }

    private fun ioLoop() {
        try {
            val key = channel.keyFor(selector)
            while (!closed.get()) {
                val wantWrite = outgoing.isNotEmpty()
                key.interestOps(SelectionKey.OP_READ or (if (wantWrite) SelectionKey.OP_WRITE else 0))
                selector.select()
                if (!key.isValid) break
                if (key.isReadable) readAvailable()
                if (key.isWritable) flushOutgoing()
            }
        } catch (e: Exception) {
            if (!closed.get()) LOG.warn(e) { "D-Bus I/O thread stopped" }
        } finally {
            closed.set(true)
            pending.values.forEach { it.completeExceptionally(IllegalStateException("connection closed")) }
            pending.clear()
        }
    }

    private fun readAvailable() {
        val buffer = ByteBuffer.allocate(16 * 1024)
        val read = channel.read(buffer)
        if (read < 0) {
            close()
            return
        }
        if (read == 0) return
        buffer.flip()
        val chunk = ByteArray(buffer.remaining())
        buffer.get(chunk)
        inbox += chunk
        var offset = 0
        while (inbox.size - offset >= 16) {
            val head = inbox.copyOfRange(offset, offset + 16)
            val length = messageLength(head)
            if (inbox.size - offset < length) break
            val whole = inbox.copyOfRange(offset, offset + length)
            offset += length
            try {
                dispatch(decodeMessage(whole))
            } catch (e: Exception) {
                LOG.warn(e) { "Could not handle a D-Bus message" }
            }
        }
        if (offset > 0) inbox = inbox.copyOfRange(offset, inbox.size)
    }

    private fun flushOutgoing() {
        while (true) {
            val buffer = outgoing.peek() ?: return
            channel.write(buffer)
            if (buffer.hasRemaining()) return
            outgoing.poll()
        }
    }

    private fun dispatch(message: DBusMessage) {
        when (message.type) {
            TYPE_METHOD_RETURN, TYPE_ERROR -> {
                val future = pending.remove(message.replySerial) ?: return
                future.complete(message)
            }
            TYPE_METHOD_CALL -> {
                val handler = handlers.firstOrNull { it.path == message.path }
                if (handler == null) {
                    send(
                        errorReply(
                            message,
                            "org.freedesktop.DBus.Error.UnknownObject",
                            "no handler for ${message.path}",
                        ),
                    )
                    return
                }
                worker.execute { answer(handler, message) }
            }
            else -> Unit // signals from other services are not our business
        }
    }

    private fun answer(handler: DBusHandler, message: DBusMessage) {
        val reply = try {
            handler.handle(message)
        } catch (e: DBusCallError) {
            send(errorReply(message, e.errorName, e.message ?: e.errorName))
            return
        } catch (e: Exception) {
            LOG.warn(e) { "D-Bus handler failed for ${message.interfaceName}.${message.member}" }
            send(errorReply(message, "org.freedesktop.DBus.Error.Failed", e.message ?: "failed"))
            return
        }
        if (reply != null) {
            send(
                DBusMessage(
                    type = TYPE_METHOD_RETURN,
                    serial = serials.getAndIncrement(),
                    replySerial = message.serial,
                    path = null,
                    interfaceName = null,
                    member = null,
                    destination = message.sender,
                    sender = null,
                    errorName = null,
                    signature = reply.signature,
                    body = reply.body,
                ),
            )
        }
    }

    private fun errorReply(message: DBusMessage, name: String, text: String) = DBusMessage(
        type = TYPE_ERROR,
        serial = serials.getAndIncrement(),
        replySerial = message.serial,
        path = null,
        interfaceName = null,
        member = null,
        destination = message.sender,
        sender = null,
        errorName = name,
        signature = "s",
        body = DBusWriter().apply { str(text) }.toByteArray(),
    )

    private fun send(message: DBusMessage) {
        if (closed.get()) return
        outgoing.add(ByteBuffer.wrap(encodeMessage(message)))
        if (this::selector.isInitialized) selector.wakeup()
    }

    /** Sends a call and waits for its reply, throwing if the bus answers with an error. */
    fun callSync(
        destination: String,
        path: String,
        interfaceName: String,
        member: String,
        signature: String,
        body: ByteArray,
        timeoutMillis: Long = 5_000,
    ): DBusMessage {
        val messageSerial = serials.getAndIncrement()
        val future = CompletableFuture<DBusMessage>()
        pending[messageSerial] = future
        send(
            DBusMessage(
                type = TYPE_METHOD_CALL,
                serial = messageSerial,
                replySerial = null,
                path = path,
                interfaceName = interfaceName,
                member = member,
                destination = destination,
                sender = null,
                errorName = null,
                signature = signature,
                body = body,
            ),
        )
        val reply = try {
            future.get(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            pending.remove(messageSerial)
            throw e
        }
        if (reply.type == TYPE_ERROR) {
            throw DBusCallError(
                reply.errorName ?: "org.freedesktop.DBus.Error.Failed",
                "error from $destination",
            )
        }
        return reply
    }

    fun emit(path: String, interfaceName: String, member: String, signature: String, body: ByteArray) {
        send(
            DBusMessage(
                type = TYPE_SIGNAL,
                serial = serials.getAndIncrement(),
                replySerial = null,
                path = path,
                interfaceName = interfaceName,
                member = member,
                destination = null,
                sender = null,
                errorName = null,
                signature = signature,
                body = body,
            ),
        )
    }

    /** Asks the bus for a well-known name; true when we own it afterwards. */
    fun requestName(name: String): Boolean {
        val body = DBusWriter().apply {
            str(name)
            i32(0) // flags: no replacement, no queue
        }.toByteArray()
        val reply = callSync(
            "org.freedesktop.DBus",
            "/org/freedesktop/DBus",
            "org.freedesktop.DBus",
            "RequestName",
            "su",
            body,
        )
        val result = DBusReader(reply.body).u32()
        return result == 1L || result == 4L // primary owner or already owner
    }

    fun releaseName(name: String) {
        try {
            val body = DBusWriter().apply { str(name) }.toByteArray()
            callSync(
                "org.freedesktop.DBus",
                "/org/freedesktop/DBus",
                "org.freedesktop.DBus",
                "ReleaseName",
                "s",
                body,
            )
        } catch (e: Exception) {
            LOG.warn(e) { "Could not release $name" }
        }
    }

    fun getNameOwner(name: String): String? = try {
        val body = DBusWriter().apply { str(name) }.toByteArray()
        val reply = callSync(
            "org.freedesktop.DBus",
            "/org/freedesktop/DBus",
            "org.freedesktop.DBus",
            "GetNameOwner",
            "s",
            body,
        )
        DBusReader(reply.body).str()
    } catch (e: Exception) {
        null
    }

    fun close() {
        if (!closed.getAndSet(true)) {
            if (this::selector.isInitialized) selector.wakeup()
            try {
                channel.close()
            } catch (e: Exception) {
                LOG.warn(e) { "Could not close the D-Bus socket" }
            }
            if (this::selector.isInitialized) {
                try {
                    selector.close()
                } catch (e: Exception) {
                    LOG.warn(e) { "Could not close the selector" }
                }
            }
        }
        worker.shutdownNow()
        if (this::ioThread.isInitialized) {
            try {
                ioThread.join(1_000)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    companion object {
        /**
         * Connects to the session bus named by `DBUS_SESSION_BUS_ADDRESS`, or returns null
         * when there is none or it cannot be reached. Only `unix:path=` addresses are handled;
         * that is what every desktop session stores, and the abstract-namespace variant cannot
         * be opened with the plain JDK.
         */
        fun connectSessionBus(): DBusConnection? {
            val address = System.getenv("DBUS_SESSION_BUS_ADDRESS") ?: return null
            val path = address.split(",")
                .map { it.trim() }
                .firstOrNull { it.startsWith("unix:path=") }
                ?.removePrefix("unix:path=")
                ?: return null
            return try {
                val channel = SocketChannel.open(StandardProtocolFamily.UNIX)
                channel.connect(UnixDomainSocketAddress.of(Paths.get(path)))
                val connection = DBusConnection(channel)
                connection.authenticate()
                connection.startIo()
                connection
            } catch (e: Exception) {
                KotlinLogging.logger {}.info(e) { "No usable session bus at $path" }
                null
            }
        }

        private fun hexAscii(value: String): String =
            value.toByteArray(US_ASCII).joinToString("") { "%02x".format(it) }

        private fun currentUid(): String? = try {
            Files.readAllLines(Paths.get("/proc/self/status"))
                .firstOrNull { it.startsWith("Uid:") }
                ?.split(Regex("\\s+"))
                ?.getOrNull(1)
        } catch (e: Exception) {
            null
        }
    }

    private fun authenticate() {
        val uid = currentUid() ?: throw IllegalStateException("cannot determine the user id")
        writeRaw(byteArrayOf(0) + "AUTH EXTERNAL ${hexAscii(uid)}\r\n".toByteArray(US_ASCII))
        val response = readLine()
        if (!response.startsWith("OK")) {
            throw IllegalStateException("D-Bus authentication refused: $response")
        }
        writeRaw("BEGIN\r\n".toByteArray(US_ASCII))
    }

    private fun writeRaw(bytes: ByteArray) {
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) channel.write(buffer)
    }

    private fun readLine(): String {
        val builder = StringBuilder()
        val one = ByteBuffer.allocate(1)
        while (true) {
            one.clear()
            if (channel.read(one) < 0) throw EOFException()
            one.flip()
            val c = one.get().toInt()
            if (c == '\r'.code) {
                one.clear()
                channel.read(one)
                return builder.toString()
            }
            builder.append(c.toChar())
        }
    }
}
