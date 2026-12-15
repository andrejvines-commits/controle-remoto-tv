package br.com.controleremototv.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class ReceiverState(
    val running: Boolean = false,
    val pin: String? = null,
    val expiresAt: Long = 0L,
    val devices: List<String> = emptyList(),
)

class RemoteReceiver(
    private val context: Context,
    private val onCommand: (RemoteCommand) -> Unit,
) {
    companion object {
        const val PORT = 8765
    }

    private val prefs = context.getSharedPreferences("paired_remotes", Context.MODE_PRIVATE)
    private val executor = Executors.newCachedThreadPool()
    private val running = AtomicBoolean(false)
    private val random = SecureRandom()
    private var serverSocket: ServerSocket? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private val pairing = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    private var bluetoothStop: (() -> Unit)? = null
    private val _state = MutableStateFlow(ReceiverState(devices = pairedNames()))
    val state: StateFlow<ReceiverState> = _state

    fun start() {
        if (!running.compareAndSet(false, true)) return
        bluetoothStop = BluetoothRemoteTransport.startServer(context, ::isAuthorized, onCommand)
        executor.execute {
            try {
                val socket = ServerSocket(PORT)
                serverSocket = socket
                registerNsd()
                _state.value = _state.value.copy(running = true)
                while (running.get()) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    executor.execute { handle(client) }
                }
            } catch (_: Exception) {
                _state.value = _state.value.copy(running = false)
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        bluetoothStop?.invoke()
        bluetoothStop = null
        registrationListener?.let {
            runCatching {
                (context.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(it)
            }
        }
        _state.value = _state.value.copy(running = false)
    }

    fun cancelPairing() {
        pairing.clear()
        _state.value = _state.value.copy(pin = null, expiresAt = 0L)
    }

    fun revokeAll() {
        prefs.edit().clear().apply()
        refreshDevices()
    }

    private fun isAuthorized(token: String): Boolean =
        prefs.all.values.any { it is String && it.substringAfter('|') == token }

    private fun pairedNames(): List<String> =
        prefs.all.keys.mapNotNull { key ->
            prefs.getString(key, null)?.substringBefore('|')
        }

    private fun refreshDevices() {
        _state.value = _state.value.copy(devices = pairedNames())
    }

    private fun registerNsd() {
        val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val service = NsdServiceInfo().apply {
            serviceName = "ControleRemoto-${android.os.Build.MODEL}"
            serviceType = "_controleremototv._tcp."
            port = PORT
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching { manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    private fun handle(socket: Socket) {
        socket.use { client ->
            if (client.inetAddress !is Inet4Address || !isPrivate(client.inetAddress.hostAddress.orEmpty())) return
            val request = readRequest(client) ?: return
            val response = when {
                request.first == "GET" && request.second == "/status" ->
                    JSONObject().apply {
                        put("name", android.os.Build.MODEL)
                        put("protocol", RemoteProtocol.VERSION)
                    }.toString()
                request.first == "POST" && request.second == "/pair/start" -> pairStart()
                request.first == "POST" && request.second == "/pair/confirm" -> pairConfirm(request.third)
                request.first == "POST" && request.second == "/command" -> command(request.third)
                else -> errorJson(404, "não encontrado")
            }
            val bytes = response.toByteArray(StandardCharsets.UTF_8)
            val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            client.getOutputStream().write(headers.toByteArray(StandardCharsets.UTF_8))
            client.getOutputStream().write(bytes)
            client.getOutputStream().flush()
        }
    }

    private fun readRequest(socket: Socket): Triple<String, String, String>? {
        val reader = socket.getInputStream().bufferedReader(StandardCharsets.UTF_8)
        val requestLine = reader.readLine() ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        var length = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0 && line.substring(0, colon).equals("Content-Length", ignoreCase = true)) {
                length = line.substring(colon + 1).trim().toIntOrNull()?.coerceAtMost(RemoteProtocol.MAX_MESSAGE_BYTES) ?: 0
            }
        }
        val body = if (length == 0) "" else CharArray(length).let { chars ->
            var read = 0
            while (read < length) {
                val count = reader.read(chars, read, length - read)
                if (count < 0) break
                read += count
            }
            String(chars, 0, read)
        }
        return Triple(parts[0], parts[1].substringBefore('?'), body)
    }

    private fun pairStart(): String {
        val pin = (100000 + random.nextInt(900000)).toString()
        val pairingId = randomToken(24)
        val expires = System.currentTimeMillis() + 120_000L
        pairing[pairingId] = pin to expires
        _state.value = _state.value.copy(pin = pin, expiresAt = expires)
        return JSONObject().apply {
            put("pairingId", pairingId)
            put("expiresInSeconds", 120)
        }.toString()
    }

    private fun pairConfirm(body: String): String {
        val request = runCatching { JSONObject(body) }.getOrNull() ?: return errorJson(400, "JSON inválido")
        val pairingId = request.optString("pairingId")
        val pin = request.optString("pin")
        val name = request.optString("deviceName").take(64).ifBlank { "Celular" }
        val pair = pairing[pairingId] ?: return errorJson(400, "pareamento inválido")
        if (pair.second < System.currentTimeMillis() || pair.first != pin) return errorJson(403, "PIN inválido")
        pairing.remove(pairingId)
        val id = randomToken(24)
        val token = randomToken(64)
        prefs.edit().putString("device_$id", "$name|$token").apply()
        refreshDevices()
        cancelPairing()
        return JSONObject().apply {
            put("token", token)
            put("deviceId", id)
            put("name", android.os.Build.MODEL)
        }.toString()
    }

    private fun command(body: String): String {
        if (body.toByteArray(StandardCharsets.UTF_8).size > RemoteProtocol.MAX_MESSAGE_BYTES) {
            return errorJson(413, "mensagem grande demais")
        }
        val envelope = runCatching { JSONObject(body) }.getOrNull() ?: return errorJson(400, "JSON inválido")
        val parsed = RemoteProtocol.parseEnvelope(envelope, System.currentTimeMillis()) ?: return errorJson(400, "comando inválido")
        val (token, command) = parsed
        val authorized = prefs.all.values.any { it is String && it.substringAfter('|') == token }
        if (!authorized) return errorJson(403, "celular não autorizado")
        onCommand(command)
        return JSONObject().apply { put("ok", true) }.toString()
    }

    private fun isPrivate(address: String): Boolean {
        val parts = address.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return parts[0] == 10 ||
            (parts[0] == 172 && parts[1] in 16..31) ||
            (parts[0] == 192 && parts[1] == 168) ||
            parts[0] == 127
    }

    private fun randomToken(bytes: Int): String {
        val value = ByteArray(bytes)
        random.nextBytes(value)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value)
    }

    private fun errorJson(code: Int, message: String): String =
        JSONObject().apply {
            put("ok", false)
            put("code", code)
            put("error", message)
        }.toString()
}
