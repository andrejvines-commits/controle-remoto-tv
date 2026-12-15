package br.com.controleremototv.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

data class RemoteTv(val name: String, val address: String)

class RemoteDiscovery(context: Context) {
    private val appContext = context.applicationContext
    private val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val _devices = MutableStateFlow<List<RemoteTv>>(emptyList())
    val devices: StateFlow<List<RemoteTv>> = _devices
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onServiceFound(info: NsdServiceInfo) {
            if (info.serviceType == "_controleremototv._tcp.") {
                manager.resolveService(info, resolver)
            }
        }
        override fun onServiceLost(info: NsdServiceInfo) {}
    }

    private val resolver = object : NsdManager.ResolveListener {
        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
        override fun onServiceResolved(info: NsdServiceInfo) {
            val address = info.host?.hostAddress ?: return
            val device = RemoteTv(info.serviceName, address)
            _devices.value = (_devices.value + device).distinctBy { it.address }
        }
    }

    fun start() = runCatching {
        manager.discoverServices("_controleremototv._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stop() = runCatching { manager.stopServiceDiscovery(listener) }

    fun addManual(address: String) {
        val clean = address.trim().substringBefore(':')
        if (clean.isNotBlank()) {
            _devices.value = (_devices.value + RemoteTv("TV manual", clean)).distinctBy { it.address }
        }
    }

    suspend fun scanNetwork() = withContext(Dispatchers.IO) {
        if (_scanning.value) return@withContext
        _scanning.value = true
        try {
            val wifi = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val ip = wifi.dhcpInfo.ipAddress
            val prefix = intToIp(wifi.dhcpInfo.gateway)
                .substringBeforeLast('.')
                .takeIf { it.matches(Regex("""\d+\.\d+\.\d+""")) }
                ?: intToIp(ip).substringBeforeLast('.')

            val found = coroutineScope {
                (1..254).map { last ->
                    async(Dispatchers.IO) { probe("$prefix.$last") }
                }.awaitAll().filterNotNull()
            }

            _devices.value = (_devices.value + found)
                .distinctBy { it.address }
        } finally {
            _scanning.value = false
        }
    }

    private fun probe(address: String): RemoteTv? {
        val connection = (runCatching {
            URL("http://$address:8765/status").openConnection() as HttpURLConnection
        }.getOrNull()) ?: return null

        return try {
            connection.connectTimeout = 180
            connection.readTimeout = 180
            val code = connection.responseCode
            if (code != 200) null else {
                val json = JSONObject(
                    connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() },
                )
                if (json.optInt("protocol") == 1) {
                    RemoteTv(json.optString("name").ifBlank { "TV na rede" }, address)
                } else null
            }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun intToIp(value: Int): String =
        "${value and 255}.${(value ushr 8) and 255}.${(value ushr 16) and 255}.${(value ushr 24) and 255}"
}
