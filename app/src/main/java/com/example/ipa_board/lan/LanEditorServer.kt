package com.example.ipa_board.lan

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.BindException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Short-lived HTTP server for explicitly shared pages on the same Wi-Fi subnet. */
internal class LanEditorServer(
    address: Inet4Address,
    prefixLength: Int,
    private val assets: Map<String, Response>,
    private val routes: Map<String, (ByteArray) -> Response>,
    preferredPort: Int = PREFERRED_PORT
) : Closeable {
    data class Response(val status: Int, val type: String, val body: ByteArray) {
        companion object {
            fun text(status: Int, message: String) =
                Response(status, "text/plain; charset=utf-8", message.toByteArray())

            fun json(body: String) = Response(200, "application/json; charset=utf-8", body.toByteArray())
        }
    }

    private data class Pairing(val code: Char, val expiresAt: Long, var confirmed: Boolean = false)

    private val listener = try {
        bindListener(address, preferredPort)
    } catch (_: BindException) {
        bindListener(address, 0)
    }
    private val host = "${address.hostAddress}:${listener.localPort}"
    val url = "http://$host"
    private val random = SecureRandom()
    private val pairings = mutableMapOf<String, Pairing>()
    private val workers = ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(8))
    private val sockets = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    private var accepting = true

    init {
        thread(name = "ipa-remote-settings", isDaemon = true) {
            while (!listener.isClosed) {
                val client = try { listener.accept() } catch (_: IOException) { break }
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
                request[0] != "POST" || (request[1] !in PAIRING_PATHS && request[1] !in routes) ->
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
                    handlePost(request[1], headers["x-ipa-session"].orEmpty(), content)
                }
            }
        } catch (_: IllegalArgumentException) {
            Response.text(400, "Invalid request.")
        }
        val status = when (response.status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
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
    private fun handlePost(path: String, session: String, content: ByteArray): Response {
        if (!accepting) return Response.text(503, "Session ended.")
        val now = System.nanoTime()
        removeExpiredPairings(now)
        return when (path) {
            PAIRING_PATH -> startPairing(now)
            SESSION_PATH -> {
                val pairing = pairings[session] ?: return Response.text(404, "Code expired. Get a new code to pair.")
                val received = if (pairing.confirmed) "\"${pairing.code}\"" else "null"
                Response.json("""{"received":$received}""")
            }
            else -> if (pairings[session]?.confirmed == true) routes.getValue(path)(content)
                else Response.text(401, "Confirm the pairing code on your phone first.")
        }
    }

    private fun startPairing(now: Long): Response {
        val pending = pairings.values.filterNot { it.confirmed }.map { it.code }.toSet()
        val available = PAIRING_ALPHABET.filterNot { it in pending }
        if (available.isEmpty() || pairings.size >= MAX_SESSIONS) {
            return Response.text(503, "Too many browser sessions. Wait or restart sharing on your phone.")
        }
        val code = available[random.nextInt(available.length)]
        val id = UUID.randomUUID().toString()
        pairings[id] = Pairing(code, now + TimeUnit.MINUTES.toNanos(2))
        return Response.json("""{"session":"$id","code":"$code"}""")
    }

    /** Only the phone's Remote screen can confirm a character. */
    @Synchronized
    fun confirmPairing(input: String): Boolean {
        if (!accepting) return false
        val code = input.trim().uppercase(Locale.ROOT).singleOrNull() ?: return false
        removeExpiredPairings(System.nanoTime())
        val pairing = pairings.values.firstOrNull { !it.confirmed && it.code == code } ?: return false
        pairing.confirmed = true
        return true
    }

    private fun removeExpiredPairings(now: Long) {
        pairings.values.removeAll { !it.confirmed && now - it.expiresAt >= 0 }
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
            pairings.clear()
        }
        listener.close()
        workers.shutdownNow()
        sockets.forEach { runCatching { it.close() } }
    }

    companion object {
        private const val PREFERRED_PORT = 54753
        private const val PAIRING_PATH = "/api/pairing"
        private const val SESSION_PATH = "/api/session"
        private val PAIRING_PATHS = setOf(PAIRING_PATH, SESSION_PATH)
        private const val PAIRING_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private const val MAX_SESSIONS = 64

        private fun bindListener(address: Inet4Address, port: Int): ServerSocket = ServerSocket().apply {
            try {
                reuseAddress = true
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
