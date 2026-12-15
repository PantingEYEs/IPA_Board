package com.example.ipa_board.lan

import org.junit.Assert.*
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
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

    @Test fun browserCanLoadPageButOnlyAuthenticatedSameOriginRequestsReachTheApi() {
        val requests = mutableListOf<String>()
        LanEditorServer(ipv4("127.0.0.1"), 8, mapOf("/" to LanEditorServer.Response.text(200, "Layout editor"))) { path, data ->
            synchronized(requests) { requests += "$path:${data.decodeToString()}" }
            LanEditorServer.Response.text(200, "Saved")
        }.use { server ->
            val url = URI(server.url)
            val host = url.rawAuthority
            fun exchange(request: String): String = Socket(url.host, url.port).use { socket ->
                socket.soTimeout = 5000
                socket.getOutputStream().write(request.toByteArray())
                socket.getInputStream().readBytes().decodeToString()
            }
            fun post(code: String, origin: String = server.url, authority: String = host) = exchange(
                "POST /api/save HTTP/1.1\r\nHost: $authority\r\nOrigin: $origin\r\n" +
                "X-IPA-Code: $code\r\nContent-Type: application/json\r\nContent-Length: 2\r\n\r\n{}")
            assertTrue(exchange("GET / HTTP/1.1\r\nHost: $host\r\n\r\n").endsWith("Layout editor"))
            assertTrue(post("unknown").startsWith("HTTP/1.1 401"))
            assertTrue(post(server.code, origin = "http://example.test").startsWith("HTTP/1.1 403"))
            assertTrue(post(server.code, authority = "example.test").startsWith("HTTP/1.1 403"))
            assertTrue(exchange("POST /api/save HTTP/1.1\r\nHost: $host\r\nHost: $host\r\n\r\n").startsWith("HTTP/1.1 400"))
            assertTrue(post(server.code).endsWith("Saved"))
            assertEquals(listOf("/api/save:{}"), synchronized(requests) { requests.toList() })
        }
    }
}
