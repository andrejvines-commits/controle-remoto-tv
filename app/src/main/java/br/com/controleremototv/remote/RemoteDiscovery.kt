package br.com.controleremototv.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class RemoteTv(val name: String, val address: String)

class RemoteDiscovery(context: Context) {
    private val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val _devices = MutableStateFlow<List<RemoteTv>>(emptyList())
    val devices: StateFlow<List<RemoteTv>> = _devices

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
}
