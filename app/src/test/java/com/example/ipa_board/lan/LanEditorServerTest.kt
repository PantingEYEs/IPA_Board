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

    @Test fun onlyTheBrowserConfirmedOnThePhoneCanEditSettings() {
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
            fun post(path: String, session: String = "", origin: String = server.url, authority: String = host) = exchange(
                "POST $path HTTP/1.1\r\nHost: $authority\r\nOrigin: $origin\r\n" +
                "X-IPA-Session: $session\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}")
            fun challenge(): Pair<String, String> {
                val response = post("/api/pairing")
                assertTrue(response.startsWith("HTTP/1.1 200"))
                val match = requireNotNull(Regex("""\{"session":"([a-f0-9-]+)","code":"([A-Z2-9])"\}""").find(response))
                return match.groupValues[1] to match.groupValues[2]
            }
            assertTrue(exchange("GET / HTTP/1.1\r\nHost: $host\r\n\r\n").endsWith("Remote Settings"))
            assertTrue(post("/api/pairing", origin = "http://example.test").startsWith("HTTP/1.1 403"))
            val (session, code) = challenge()
            val (otherSession, otherCode) = challenge()
            assertNotEquals(code, otherCode)
            assertTrue(post("/api/session", "unknown").startsWith("HTTP/1.1 404"))
            assertTrue(post("/api/session", session).endsWith("""{"received":null}"""))
            assertTrue(post("/api/popup/save", session).startsWith("HTTP/1.1 401"))
            assertTrue(post("/api/pairing/confirm", session).startsWith("HTTP/1.1 404"))
            assertFalse(server.confirmPairing("!"))
            assertFalse(server.confirmPairing(code + code))
            assertTrue(server.confirmPairing(code.lowercase()))
            assertFalse(server.confirmPairing(code))
            assertTrue(post("/api/session", session).endsWith("""{"received":"$code"}"""))
            assertTrue(post("/api/session", otherSession).endsWith("""{"received":null}"""))
            assertTrue(post("/api/popup/save", otherSession).startsWith("HTTP/1.1 401"))
            assertTrue(post("/api/popup/save", code).startsWith("HTTP/1.1 401"))
            assertTrue(post("/api/popup/save", session, origin = "http://example.test").startsWith("HTTP/1.1 403"))
            assertTrue(post("/api/popup/save", session, authority = "example.test").startsWith("HTTP/1.1 403"))
            assertTrue(exchange("POST /api/popup/save HTTP/1.1\r\nHost: $host\r\nHost: $host\r\n\r\n").startsWith("HTTP/1.1 400"))
            assertTrue(post("/api/popup/save", session).endsWith("Saved"))
            assertEquals(listOf("{}"), synchronized(requests) { requests.toList() })
        }
    }
}
