package com.example.ipa_board.lan

import org.junit.Assert.*
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI

class LanEditorServerTest {
    private fun ipv4(address: String) = InetAddress.getByName(address) as Inet4Address

    @Test fun onlyTheBoundWifiSubnetIsAllowed() {
        val local = ipv4("192.168.1.9")
        assertTrue(LanEditorServer.sameSubnet(local, ipv4("192.168.1.10"), 24))
        assertFalse(LanEditorServer.sameSubnet(local, ipv4("192.168.2.10"), 24))
        assertTrue(LanEditorServer.sameSubnet(local, ipv4("192.168.1.15"), 28))
        assertFalse(LanEditorServer.sameSubnet(local, ipv4("192.168.1.16"), 28))
        assertFalse(LanEditorServer.sameSubnet(local, null, 24))
    }

    @Test fun prefersTheSamePortAfterRestart() {
        val address = ipv4("127.0.0.1")
        val preferred = ServerSocket(0, 1, address).use { it.localPort }
        repeat(2) {
            LanEditorServer(address, 8, emptyMap(), emptyMap(), preferred).use { server ->
                val uri = URI(server.url)
                assertEquals(preferred, uri.port)
                Socket(uri.host, uri.port).use { socket ->
                    socket.soTimeout = 5000
                    socket.getOutputStream().write("GET / HTTP/1.1\r\nHost: ${uri.rawAuthority}\r\n\r\n".toByteArray())
                    assertTrue(socket.getInputStream().readBytes().decodeToString().startsWith("HTTP/1.1 404"))
                }
            }
        }
    }

    @Test fun usesAnAvailablePortWhenThePreferredOneIsOccupied() {
        val address = ipv4("127.0.0.1")
        ServerSocket(0, 1, address).use { occupied ->
            LanEditorServer(address, 8, emptyMap(), emptyMap(), occupied.localPort).use { server ->
                val uri = URI(server.url)
                assertNotEquals(occupied.localPort, uri.port)
                Socket(uri.host, uri.port).use { assertTrue(it.isConnected) }
            }
        }
    }

    @Test fun aBrowserCanConnectDirectlyAndEditWithTheExistingOriginRules() {
        val requests = mutableListOf<String>()
        val assets = mapOf("/" to LanEditorServer.Response.text(200, "Remote Settings"))
        val routes = mapOf("/api/popup/save" to { data: ByteArray ->
            synchronized(requests) { requests += data.decodeToString() }
            LanEditorServer.Response.text(200, "Saved")
        })
        LanEditorServer(ipv4("127.0.0.1"), 8, assets, routes).use { server ->
            val url = URI(server.url)
            val host = url.rawAuthority
            fun exchange(request: String): String = Socket(url.host, url.port).use { socket ->
                socket.soTimeout = 5000
                socket.getOutputStream().write(request.toByteArray())
                socket.getInputStream().readBytes().decodeToString()
            }
            fun post(path: String, session: String = "", after: Long = 0, origin: String = server.url, authority: String = host) = exchange(
                "POST $path HTTP/1.1\r\nHost: $authority\r\nOrigin: $origin\r\n" +
                "X-IPA-Session: $session\r\nX-IPA-After: $after\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}")
            fun connect(): String {
                val response = post("/api/session")
                assertTrue(response.startsWith("HTTP/1.1 200"))
                val body = response.substringAfter("\r\n\r\n")
                val match = requireNotNull(Regex("""\{"session":"([a-f0-9-]+)","browser":\d+\}""").matchEntire(body))
                return match.groupValues[1]
            }
            assertTrue(exchange("GET / HTTP/1.1\r\nHost: $host\r\n\r\n").endsWith("Remote Settings"))
            assertTrue(post("/api/session", origin = "http://example.test").startsWith("HTTP/1.1 403"))
            assertTrue(post("/api/popup/save", origin = "http://example.test").startsWith("HTTP/1.1 403"))
            assertTrue(post("/api/popup/save", authority = "example.test").startsWith("HTTP/1.1 403"))
            assertTrue(exchange("POST /api/popup/save HTTP/1.1\r\nHost: $host\r\nHost: $host\r\n\r\n").startsWith("HTTP/1.1 400"))
            assertTrue(post("/api/popup/save").endsWith("Saved"))
            assertEquals(listOf("{}"), synchronized(requests) { requests.toList() })

            assertFalse(server.sendText("missing", "Disconnected"))
            val first = connect()
            assertTrue(server.sendText(first, "你好😀\n"))
            val pending = post("/api/input", first)
            assertTrue(pending.endsWith("""{"receiving":true,"events":[{"id":1,"text":"你好😀\u000a"}]}"""))
            assertEquals(pending, post("/api/input", first))
            assertTrue(post("/api/input", first, 1).endsWith("""{"receiving":true,"events":[]}"""))
            val second = connect()
            assertNotEquals(first, second)
            assertEquals(listOf(first, second), server.browsers.map { it.id })
            assertTrue(post("/api/input", second).endsWith("""{"receiving":true,"events":[]}"""))
            assertTrue(server.sendText(second, "Second browser only"))
            assertTrue(post("/api/input", second).contains("Second browser only"))
            assertTrue(post("/api/input", first).endsWith("""{"receiving":true,"events":[]}"""))
            assertTrue(server.sendText(first, "First browser only"))
            assertTrue(post("/api/input", first).contains("First browser only"))
            assertFalse(post("/api/input", second).contains("First browser only"))
            assertTrue(post("/api/disconnect", first).startsWith("HTTP/1.1 200"))
            assertFalse(server.sendText(first, "Disconnected"))
            assertEquals(listOf(second), server.browsers.map { it.id })
        }
    }
}
