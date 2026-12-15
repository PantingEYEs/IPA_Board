package com.example.ipa_board.lan

import com.example.ipa_board.bluetooth.HidTextEncoder
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.BindException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/** Short-lived HTTP server for explicitly shared pages on the same Wi-Fi subnet. */
internal class LanEditorServer(
    address: Inet4Address,
    prefixLength: Int,
    private val assets: Map<String, Response>,
    private val routes: Map<String, (ByteArray) -> Response>,
    preferredPort: Int = PREFERRED_PORT,
    private val onReceiversChanged: () -> Unit = {},
    private val clockNanos: () -> Long = System::nanoTime
) : Closeable {
    data class Response(val status: Int, val type: String, val body: ByteArray) {
        companion object {
            fun text(status: Int, message: String) =
                Response(status, "text/plain; charset=utf-8", message.toByteArray())

            fun json(body: String) = Response(200, "application/json; charset=utf-8", body.toByteArray())
        }
    }

    private data class Input(val id: Long, val payload: String)
    data class Browser(val id: String, val number: Int)
    private data class Receiver(
        val browser: Browser,
        var seenAt: Long,
        var focus: Int = 0,
        val input: ArrayDeque<Input> = ArrayDeque()
    )

    private val listener = try {
        bindListener(address, preferredPort)
    } catch (_: BindException) {
        bindListener(address, 0)
    }
    private val host = "${address.hostAddress}:${listener.localPort}"
    val url = "http://$host"
    private val receivers = mutableMapOf<String, Receiver>()
    private var nextBrowser = 1
    private var inputRevision = 0L
    val browsers get() = synchronized(this) { receivers.values.map { it.browser } }
    private val workers = ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(8))
    private val sockets = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    private var accepting = true

    init {
        thread(name = "ipa-remote-settings", isDaemon = true) {
            while (!listener.isClosed) {
                val client = try {
                    listener.accept()
                } catch (_: SocketTimeoutException) {
                    synchronized(this) { removeExpiredReceivers(clockNanos()) }
                    continue
                } catch (_: IOException) {
                    break
                }
                if (!sameSubnet(address, client.inetAddress as? Inet4Address, prefixLength)) {
                    client.close()
                    continue
                }
                sockets.add(client)
                try {
                    workers.execute {
                        try {
                            client.use { serve(it) }
                        } catch (_: IOException) {
                        } finally {
                            sockets.remove(client)
                        }
                    }
                } catch (_: RejectedExecutionException) {
                    sockets.remove(client)
                    client.close()
                }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 2_000
        val input = BufferedInputStream(socket.getInputStream())
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        val response = try {
            val request = readLine(input, deadline).split(' ')
            require(request.size == 3 && request[2] == "HTTP/1.1")
            val headers = mutableMapOf<String, String>()
            var total = 0
            while (true) {
                val line = readLine(input, deadline)
                if (line.isEmpty()) break
                total += line.length
                require(total <= 16_384)
                val separator = line.indexOf(':')
                require(separator > 0)
                val name = line.substring(0, separator).lowercase()
                val value = line.substring(separator + 1).trim()
                require(name.matches(Regex("[a-z0-9-]+")) && headers.put(name, value) == null)
            }

            when {
                headers["host"] != host || "transfer-encoding" in headers ||
                    (headers["origin"] != null && headers["origin"] != url) ->
                    Response.text(403, "Request rejected.")
                request[0] == "GET" -> assets[request[1]] ?: Response.text(404, "Not found.")
                request[0] != "POST" || (request[1] !in SESSION_PATHS && request[1] !in routes) ->
                    Response.text(404, "Not found.")
                headers["content-type"] != "application/json" ->
                    Response.text(400, "Expected JSON.")
                else -> {
                    val size = headers["content-length"]?.toIntOrNull() ?: -1
                    require(size in 2..65_536)
                    val content = ByteArray(size)
                    var offset = 0
                    while (offset < size) {
                        require(System.nanoTime() <= deadline)
                        val count = input.read(content, offset, size - offset)
                        require(count > 0)
                        offset += count
                    }
                    handlePost(request[1], headers["x-ipa-session"].orEmpty(),
                        headers["x-ipa-after"]?.toLongOrNull() ?: 0,
                        headers["x-ipa-focus"]?.toIntOrNull() ?: 0, content)
                }
            }
        } catch (_: IllegalArgumentException) {
            Response.text(400, "Invalid request.")
        }
        val status = when (response.status) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            503 -> "Service Unavailable"
            else -> "Internal Server Error"
        }
        val header = "HTTP/1.1 ${response.status} $status\r\n" +
            "Content-Type: ${response.type}\r\nContent-Length: ${response.body.size}\r\nConnection: close\r\n" +
            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n" +
            "Content-Security-Policy: default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\n\r\n"
        socket.getOutputStream().apply {
            write(header.toByteArray(Charsets.US_ASCII))
            write(response.body)
            flush()
        }
    }

    @Synchronized
    private fun handlePost(path: String, session: String, after: Long, focus: Int, content: ByteArray): Response {
        if (!accepting) return Response.text(503, "Session ended.")
        val now = clockNanos()
        removeExpiredReceivers(now)
        return when (path) {
            SESSION_PATH -> startSession(session, now)
            INPUT_PATH -> readInput(session, after, focus, now)
            DISCONNECT_PATH -> {
                if (receivers.remove(session) != null) onReceiversChanged()
                Response.json("{}")
            }
            else -> routes.getValue(path)(content)
        }
    }

    private fun startSession(session: String, now: Long): Response {
        receivers[session]?.let { receiver ->
            receiver.seenAt = now
            receiver.input.clear()
            return sessionResponse(receiver.browser)
        }
        if (receivers.size >= MAX_RECEIVERS) return Response.text(503, "Too many connected browsers.")
        val id = session.takeIf { runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false) }
            ?: UUID.randomUUID().toString()
        val browser = Browser(id, nextBrowser++)
        receivers[browser.id] = Receiver(browser, now)
        onReceiversChanged()
        return sessionResponse(browser)
    }

    private fun sessionResponse(browser: Browser) = Response.json("""{"session":"${browser.id}","browser":${browser.number}}""")

    fun sendText(browserId: String, text: String): Boolean =
        enqueueInput(browserId, """"text":${jsonString(text)}""")

    fun sendKey(browserId: String, stroke: HidTextEncoder.Stroke): Boolean {
        val key = HidTextEncoder.browserKey(stroke) ?: return false
        return enqueueInput(browserId, """"key":${jsonString(key)},"modifiers":${stroke.modifiers}""")
    }

    @Synchronized
    private fun enqueueInput(browserId: String, payload: String): Boolean {
        val now = clockNanos()
        removeExpiredReceivers(now)
        val receiver = receivers[browserId] ?: return false
        if (!accepting || receiver.focus <= 0 || receiver.input.size >= MAX_PENDING_INPUT) return false
        receiver.input.addLast(Input(++inputRevision, payload))
        return true
    }

    private fun readInput(session: String, after: Long, focus: Int, now: Long): Response {
        val receiver = receivers[session] ?: return Response.json("""{"receiving":false,"events":[]}""")
        receiver.seenAt = now
        // A signed revision describes one focused field, or a period with no editable field.
        // Discard the preceding field's queue and ignore polls that arrive after a newer focus.
        if (abs(focus.toLong()) > abs(receiver.focus.toLong())) {
            receiver.focus = focus
            receiver.input.clear()
        }
        if (focus <= 0 || focus != receiver.focus) return Response.json("""{"receiving":true,"events":[]}""")
        val input = receiver.input
        while (input.firstOrNull()?.let { it.id <= after } == true) input.removeFirst()
        val events = input.joinToString(",") { event ->
            """{"id":${event.id},${event.payload}}"""
        }
        return Response.json("""{"receiving":true,"events":[$events]}""")
    }

    private fun removeExpiredReceivers(now: Long) {
        if (receivers.values.removeAll { now - it.seenAt >= INPUT_TIMEOUT }) onReceiversChanged()
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        value.forEach { character ->
            when (character) {
                '"', '\\' -> append('\\').append(character)
                in '\u0000'..'\u001f', in '\ud800'..'\udfff' -> append("\\u").append(character.code.toString(16).padStart(4, '0'))
                else -> append(character)
            }
        }
        append('"')
    }

    private fun readLine(input: BufferedInputStream, deadline: Long): String {
        val result = ByteArrayOutputStream()
        repeat(8192) {
            require(System.nanoTime() <= deadline)
            val value = input.read()
            if (value == '\r'.code) {
                require(input.read() == '\n'.code)
                return result.toString("US-ASCII")
            }
            require(value in 32..126)
            result.write(value)
        }
        throw IllegalArgumentException("HTTP line too long")
    }

    override fun close() {
        synchronized(this) {
            accepting = false
            receivers.clear()
        }
        listener.close()
        workers.shutdownNow()
        sockets.forEach { runCatching { it.close() } }
    }

    companion object {
        private const val PREFERRED_PORT = 54753
        private const val SESSION_PATH = "/api/session"
        private const val INPUT_PATH = "/api/input"
        private const val DISCONNECT_PATH = "/api/disconnect"
        private val SESSION_PATHS = setOf(SESSION_PATH, INPUT_PATH, DISCONNECT_PATH)
        private const val MAX_RECEIVERS = 16
        private const val MAX_PENDING_INPUT = 64
        private val INPUT_TIMEOUT = TimeUnit.MINUTES.toNanos(2)

        private fun bindListener(address: Inet4Address, port: Int): ServerSocket = ServerSocket().apply {
            try {
                reuseAddress = true
                soTimeout = 1_000
                bind(InetSocketAddress(address, port), 8)
            } catch (failure: Exception) {
                runCatching { close() }
                throw failure
            }
        }

        internal fun sameSubnet(local: Inet4Address, peer: Inet4Address?, prefix: Int): Boolean {
            if (peer == null || prefix !in 1..32) return false
            val fullBytes = prefix / 8
            val remaining = prefix % 8
            val left = local.address
            val right = peer.address
            if ((0 until fullBytes).any { left[it] != right[it] }) return false
            if (remaining == 0) return true
            return ((left[fullBytes].toInt() xor right[fullBytes].toInt()) and (0xff shl (8 - remaining))) == 0
        }
    }
}
