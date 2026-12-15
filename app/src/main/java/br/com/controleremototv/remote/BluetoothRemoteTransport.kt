package br.com.controleremototv.remote

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

object BluetoothRemoteTransport {
    val serviceUuid: UUID = UUID.fromString("aef3e34d-2bb9-4c21-b770-e0d663ea14fe")

    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADMIN) == PackageManager.PERMISSION_GRANTED
        }
        return ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }

    fun bondedDevices(context: Context): List<Pair<String, String>> {
        if (!hasPermission(context)) return emptyList()
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter ?: return emptyList()
        return adapter.bondedDevices.orEmpty()
            .map { it.name.orEmpty().ifBlank { "Dispositivo Bluetooth" } to it.address }
    }

    fun send(address: String, token: String, command: RemoteCommand): Result<Unit> {
        if (address.isBlank()) return Result.failure(IllegalStateException("Bluetooth não selecionado"))
        val adapter = BluetoothAdapter.getDefaultAdapter()
            ?: return Result.failure(IllegalStateException("Bluetooth indisponível"))
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrElse { return Result.failure(it) }
        return runCatching {
            val socket: BluetoothSocket = device.createRfcommSocketToServiceRecord(serviceUuid)
            socket.use {
                it.connect()
                val nonceBytes = ByteArray(24)
                SecureRandom().nextBytes(nonceBytes)
                val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes)
                val envelope = RemoteProtocol.envelope(command, token, nonce, System.currentTimeMillis()).toString()
                it.outputStream.write((envelope + "\n").toByteArray(StandardCharsets.UTF_8))
                it.outputStream.flush()
            }
        }
    }

    fun startServer(
        context: Context,
        authorized: (String) -> Boolean,
        onCommand: (RemoteCommand) -> Unit,
    ): (() -> Unit)? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter ?: return null
        val server = runCatching {
            adapter.listenUsingRfcommWithServiceRecord("Controle Remoto TV", serviceUuid)
        }.getOrNull() ?: return null
        val running = AtomicBoolean(true)
        Executors.newSingleThreadExecutor().execute {
            while (running.get()) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                Executors.newCachedThreadPool().execute {
                    socket.use {
                        val line = BufferedReader(InputStreamReader(it.inputStream, StandardCharsets.UTF_8))
                            .readLine()?.take(RemoteProtocol.MAX_MESSAGE_BYTES) ?: return@use
                        val envelope = runCatching { JSONObject(line) }.getOrNull() ?: return@use
                        val parsed = RemoteProtocol.parseEnvelope(envelope, System.currentTimeMillis()) ?: return@use
                        val (token, command) = parsed
                        if (authorized(token)) onCommand(command)
                    }
                }
            }
        }
        return {
            running.set(false)
            runCatching { server.close() }
        }
    }
}
