package com.example.ipa_board.lan

import com.example.ipa_board.bluetooth.HidTextEncoder
import org.junit.Assert.*
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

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
        val clock = AtomicLong()
        LanEditorServer(ipv4("127.0.0.1"), 8, assets, routes, clockNanos = clock::get).use { server ->
            val url = URI(server.url)
            val host = url.rawAuthority
            fun exchange(request: String): String = Socket(url.host, url.port).use { socket ->
                socket.soTimeout = 5000
                socket.getOutputStream().write(request.toByteArray())
                socket.getInputStream().readBytes().decodeToString()
            }
            fun post(path: String, session: String = "", after: Long = 0, origin: String = server.url,
                     authority: String = host, focus: Int = 1) = exchange(
                "POST $path HTTP/1.1\r\nHost: $authority\r\nOrigin: $origin\r\n" +
                "X-IPA-Session: $session\r\nX-IPA-After: $after\r\nX-IPA-Focus: $focus\r\n" +
                "Content-Type: application/json\r\nContent-Length: 2\r\n\r\n{}")
            fun connect(previous: String = ""): String {
                val response = post("/api/session", previous)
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

            val empty = """{"receiving":true,"events":[]}"""
            assertFalse(server.sendText("missing", "x"))
            val first = connect()
            assertFalse(server.sendText(first, "click a field first"))
            assertTrue(post("/api/input", first).endsWith(empty))
            assertTrue(server.sendText(first, "A中文😀\n"))
            assertTrue(server.sendKey(first, HidTextEncoder.Stroke(0x50)))
            assertTrue(server.sendKey(first, HidTextEncoder.Stroke(0x2a)))
            val pending = post("/api/input", first)
            assertTrue(pending.endsWith("""{"receiving":true,"events":[{"id":1,"text":"A中文\ud83d\ude00\u000a"},{"id":2,"key":"ArrowLeft","modifiers":0},{"id":3,"key":"Backspace","modifiers":0}]}"""))
            assertEquals(pending, post("/api/input", first))
            assertTrue(post("/api/input", first, 3).endsWith(empty))
            val second = connect()
            assertNotEquals(first, second)
            assertEquals(listOf(first, second), server.browsers.map { it.id })
            assertTrue(post("/api/input", second).endsWith(empty))
            assertTrue(server.sendText(second, "B"))
            assertTrue(post("/api/input", second).contains("\"text\":\"B\""))
            assertTrue(post("/api/input", first).endsWith(empty))
            assertTrue(server.sendText(first, "C"))
            assertTrue(post("/api/input", first).contains("\"text\":\"C\""))
            assertFalse(post("/api/input", second).contains("\"text\":\"C\""))
            assertTrue(post("/api/disconnect", first).startsWith("HTTP/1.1 200"))
            assertFalse(server.sendText(first, "x"))
            assertEquals(listOf(second), server.browsers.map { it.id })

            clock.set(TimeUnit.SECONDS.toNanos(15))
            assertTrue(server.sendText(second, "after fifteen seconds"))
            assertTrue(post("/api/input", second).contains("\"text\":\"after fifteen seconds\""))
            assertTrue(post("/api/input", second, focus = 2).endsWith(empty))
            assertTrue(server.sendText(second, "second field"))
            assertTrue(post("/api/input", second, focus = 1).endsWith(empty))
            assertTrue(post("/api/input", second, focus = 2).contains("\"text\":\"second field\""))
            assertTrue(post("/api/input", second, focus = -3).endsWith(empty))
            assertFalse(server.sendKey(second, HidTextEncoder.Stroke(0x2a)))
            assertTrue(post("/api/input", second, focus = 4).endsWith(empty))
            assertEquals(listOf(second), server.browsers.map { it.id })

            clock.addAndGet(TimeUnit.MINUTES.toNanos(3))
            assertTrue(post("/api/input", second).endsWith("""{"receiving":false,"events":[]}"""))
            assertEquals(second, connect(second))
            assertTrue(post("/api/input", second, focus = 4).endsWith(empty))
            assertTrue(server.sendText(second, "y"))
            assertTrue(post("/api/input", second, focus = 4).contains("\"text\":\"y\""))
        }
    }
}
