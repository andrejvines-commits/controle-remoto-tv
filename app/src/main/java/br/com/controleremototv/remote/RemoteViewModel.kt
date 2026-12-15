package br.com.controleremototv.remote

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class ConnectionState(
    val tvName: String? = null,
    val address: String? = null,
    val connected: Boolean = false,
    val status: String = "Desconectado",
    val mode: String = "Wi-Fi",
)

class RemoteViewModel(application: Application) : AndroidViewModel(application) {
    private val client = RemoteClient(application)
    private val discovery = RemoteDiscovery(application)
    val devices: StateFlow<List<RemoteTv>> = discovery.devices
    val scanning: StateFlow<Boolean> = discovery.scanning
    private val _connection = MutableStateFlow(
        ConnectionState(client.tvName(), client.address(), false, "Desconectado"),
    )
    val connection: StateFlow<ConnectionState> = _connection

    fun startDiscovery() = discovery.start()
    fun stopDiscovery() = discovery.stop()
    fun addManual(address: String) = discovery.addManual(address)

    fun scanNetwork() {
        viewModelScope.launch {
            discovery.scanNetwork()
        }
    }

    fun pair(address: String, pin: String, onDone: (String) -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val started = client.pairStart(address)
                val confirmed = client.pairConfirm(address, started.optString("pairingId"), pin)
                val token = confirmed.optString("token")
                val name = confirmed.optString("name").ifBlank { "TV" }
                if (token.isBlank()) throw IllegalStateException("Token não recebido")
                client.save(address, name, token)
                _connection.value = ConnectionState(name, address, true, "Conectado")
                onDone(name)
                monitor(address)
            } catch (error: Exception) {
                onError(error.message ?: "Falha no pareamento")
            }
        }
    }

    fun send(command: RemoteCommand) {
        val address = _connection.value.address ?: return
        if (_connection.value.mode == "Bluetooth") {
            val token = client.token() ?: return
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val result = BluetoothRemoteTransport.send(address, token, command)
                _connection.value = _connection.value.copy(
                    connected = result.isSuccess,
                    status = if (result.isSuccess) "Conectado" else "Bluetooth desconectado",
                )
            }
            return
        }
        viewModelScope.launch {
            try {
                client.send(address, command)
                _connection.value = _connection.value.copy(connected = true, status = "Conectado")
            } catch (_: Exception) {
                _connection.value = _connection.value.copy(connected = false, status = "Reconectando")
            }
        }
    }

    fun connectBluetooth(address: String, name: String) {
        if (client.token().isNullOrBlank()) {
            _connection.value = ConnectionState(name, address, false, "Pareie primeiro por Wi-Fi", "Bluetooth")
            return
        }
        _connection.value = ConnectionState(name, address, true, "Bluetooth selecionado", "Bluetooth")
    }

    fun reconnect() {
        val address = client.address() ?: return
        val name = client.tvName()
        viewModelScope.launch {
            try {
                val status = client.status(address)
                _connection.value = ConnectionState(status.optString("name").ifBlank { name }, address, true, "Conectado")
                monitor(address)
            } catch (_: Exception) {
                _connection.value = ConnectionState(name, address, false, "Reconectando")
            }
        }
    }

    fun disconnect() {
        client.clear()
        _connection.value = ConnectionState(status = "Desconectado")
    }

    private fun monitor(address: String) {
        viewModelScope.launch {
            while (true) {
                delay(5_000)
                try {
                    client.status(address)
                    _connection.value = _connection.value.copy(connected = true, status = "Conectado")
                } catch (_: Exception) {
                    _connection.value = _connection.value.copy(connected = false, status = "Reconectando")
                }
            }
        }
    }
}
