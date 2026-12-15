package com.example.ipa_board.lan

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import com.example.ipa_board.R
import com.example.ipa_board.bluetooth.HidTextEncoder
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress

/** Owns the browser configuration session for the foreground Remote screen. */
internal class RemoteSettingsSharing(private val activity: Activity, private val onSharingChanged: () -> Unit) {
    private val connection = activity.findViewById<TextView>(R.id.remote_settings_connection)
    private val copyAddress = activity.findViewById<Button>(R.id.remote_settings_copy_address)
    private val toggle = activity.findViewById<Button>(R.id.remote_settings_toggle)
    private var server: LanEditorServer? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val manager get() = activity.getSystemService(ConnectivityManager::class.java)
    val browsers get() = server?.browsers.orEmpty()

    init {
        toggle.setOnClickListener { if (server == null) startSharing() else stopSharing() }
        copyAddress.setOnClickListener {
            val url = server?.url ?: return@setOnClickListener
            val clipboard = activity.getSystemService(ClipboardManager::class.java) ?: return@setOnClickListener
            clipboard.setPrimaryClip(ClipData.newPlainText(activity.getText(R.string.remote_settings_title), url))
        }
    }

    private fun startSharing() {
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val address = wifiAddress()
        if (address == null) {
            connection.setText(R.string.remote_settings_no_wifi)
            return
        }
        try {
            val assets = listOf(
                Triple("/", "index.html", "text/html; charset=utf-8"),
                Triple("/editor.css", "editor.css", "text/css; charset=utf-8"),
                Triple("/keyboard.js", "keyboard.js", "text/javascript; charset=utf-8"),
                Triple("/editor.js", "editor.js", "text/javascript; charset=utf-8")
            ).associate { (path, file, type) ->
                path to LanEditorServer.Response(200, type, activity.assets.open("lan-editor/$file").use { it.readBytes() })
            }
            val editor = PopupWebEditor(activity.applicationContext)
            val running = LanEditorServer(address.second.address as Inet4Address, address.second.prefixLength,
                assets, editor.routes, onReceiversChanged = ::notifyReceiversChanged)
            server = running
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    if (network == address.first) closeIfNetworkChanged(running)
                }

                override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                    if (network == address.first && address.second !in properties.linkAddresses) closeIfNetworkChanged(running)
                }
            }
            manager.registerNetworkCallback(request, callback)
            networkCallback = callback
            if (manager.getLinkProperties(address.first)?.linkAddresses?.contains(address.second) != true) {
                stopSharing(R.string.remote_settings_wifi_changed)
                return
            }
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            connection.text = running.url
            copyAddress.visibility = View.VISIBLE
            toggle.setText(R.string.remote_settings_stop)
            onSharingChanged()
        } catch (_: IOException) {
            stopSharing(R.string.remote_settings_start_error)
        } catch (_: RuntimeException) {
            stopSharing(R.string.remote_settings_start_error)
        }
    }

    fun sendText(browserId: String, text: String): Boolean = server?.sendText(browserId, text) == true

    fun sendKey(browserId: String, stroke: HidTextEncoder.Stroke): Boolean = server?.sendKey(browserId, stroke) == true

    /** Exercise the real browser transport on an isolated device without requiring a Wi-Fi network. */
    internal fun startLoopbackForTest(): String {
        check(server == null)
        val address = InetAddress.getByName("127.0.0.1") as Inet4Address
        return LanEditorServer(address, 8, emptyMap(), emptyMap(), preferredPort = 0,
            onReceiversChanged = ::notifyReceiversChanged).also { server = it }.url
    }

    private fun notifyReceiversChanged() {
        activity.window.decorView.post {
            val running = server ?: return@post
            val count = running.browsers.size
            connection.text = if (count == 0) running.url else
                activity.resources.getQuantityString(R.plurals.remote_settings_connected, count, running.url, count)
            onSharingChanged()
        }
    }

    private fun closeIfNetworkChanged(running: LanEditorServer) = activity.runOnUiThread {
        if (server === running) stopSharing(R.string.remote_settings_wifi_changed)
    }

    @Suppress("DEPRECATION") // Enumerate Wi-Fi links even when a VPN is the default network.
    private fun wifiAddress(): Pair<Network, LinkAddress>? = manager.allNetworks.firstNotNullOfOrNull { network ->
        val capabilities = manager.getNetworkCapabilities(network)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@firstNotNullOfOrNull null
        manager.getLinkProperties(network)?.linkAddresses?.firstOrNull {
            it.address is Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 1..32
        }?.let { network to it }
    }

    fun stopSharing(message: Int = R.string.remote_settings_stopped) {
        networkCallback?.let { runCatching { manager.unregisterNetworkCallback(it) } }
        networkCallback = null
        server?.close()
        server = null
        copyAddress.visibility = View.GONE
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        connection.setText(message)
        toggle.setText(R.string.remote_settings_start)
        onSharingChanged()
    }
}
