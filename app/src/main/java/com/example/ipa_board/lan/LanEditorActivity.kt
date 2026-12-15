package com.example.ipa_board.lan

import android.app.Activity
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.ipa_board.R
import java.io.IOException
import java.net.Inet4Address

class LanEditorActivity : Activity() {
    private lateinit var connection: TextView
    private lateinit var toggle: Button
    private var server: LanEditorServer? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val manager get() = getSystemService(ConnectivityManager::class.java)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = ScrollView(this)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        root.addView(content)
        content.addView(TextView(this).apply { setText(R.string.lan_editor_title); textSize = 24f })
        content.addView(TextView(this).apply { setText(R.string.lan_editor_help); textSize = 16f })
        connection = TextView(this).apply {
            setTextIsSelectable(true)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            textSize = 17f
        }
        content.addView(connection)
        toggle = Button(this).apply {
            setOnClickListener { if (server == null) startSharing() else stopSharing() }
        }
        content.addView(toggle)
        content.addView(Button(this).apply {
            setText(R.string.lan_editor_back)
            setOnClickListener { finish() }
        })
        setContentView(root)
        stopSharing()
    }

    private fun startSharing() {
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val address = wifiAddress()
        if (address == null) {
            connection.setText(R.string.lan_editor_no_wifi)
            return
        }
        try {
            val assets = listOf(
                Triple("/", "index.html", "text/html; charset=utf-8"),
                Triple("/editor.css", "editor.css", "text/css; charset=utf-8"),
                Triple("/editor.js", "editor.js", "text/javascript; charset=utf-8")
            ).associate { (path, file, type) ->
                path to LanEditorServer.Response(200, type, this.assets.open("lan-editor/$file").use { it.readBytes() })
            }
            val editor = PopupWebEditor(applicationContext)
            val running = LanEditorServer(address.second.address as Inet4Address, address.second.prefixLength, assets, editor::request)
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
                stopSharing(R.string.lan_editor_wifi_changed)
                return
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            connection.text = getString(R.string.lan_editor_connection, running.url, running.code)
            toggle.setText(R.string.lan_editor_stop)
        } catch (_: IOException) {
            stopSharing(R.string.lan_editor_start_error)
        } catch (_: RuntimeException) {
            stopSharing(R.string.lan_editor_start_error)
        }
    }

    private fun closeIfNetworkChanged(running: LanEditorServer) = runOnUiThread {
        if (server === running) stopSharing(R.string.lan_editor_wifi_changed)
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

    private fun stopSharing(message: Int = R.string.lan_editor_stopped) {
        networkCallback?.let { runCatching { manager.unregisterNetworkCallback(it) } }
        networkCallback = null
        server?.close()
        server = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        connection.setText(message)
        toggle.setText(R.string.lan_editor_start)
    }

    override fun onStop() {
        stopSharing()
        super.onStop()
    }
}
