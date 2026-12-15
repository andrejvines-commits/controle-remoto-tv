package br.com.controleremototv.remote

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

class RemoteClient(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "remote_secure",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun address(): String? = prefs.getString("address", null)
    fun tvName(): String? = prefs.getString("tvName", null)
    fun token(): String? = prefs.getString("token", null)

    fun save(address: String, tvName: String, token: String) {
        prefs.edit().putString("address", address).putString("tvName", tvName).putString("token", token).apply()
    }

    fun clear() = prefs.edit().clear().apply()

    suspend fun status(address: String): JSONObject =
        request(address, "GET", "/status", null)

    suspend fun pairStart(address: String): JSONObject =
        request(address, "POST", "/pair/start", JSONObject())

    suspend fun pairConfirm(address: String, pairingId: String, pin: String): JSONObject =
        request(address, "POST", "/pair/confirm", JSONObject().apply {
            put("pairingId", pairingId)
            put("pin", pin)
            put("deviceName", android.os.Build.MODEL)
        })

    suspend fun send(address: String, command: RemoteCommand): JSONObject = withContext(Dispatchers.IO) {
        val token = token() ?: throw IllegalStateException("Pareamento necessário")
        val nonceBytes = ByteArray(24)
        SecureRandom().nextBytes(nonceBytes)
        val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes)
        request(address, "POST", "/command", RemoteProtocol.envelope(command, token, nonce, System.currentTimeMillis()))
    }

    private suspend fun request(address: String, method: String, path: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            val connection = (URL("http://${address.trim().trimEnd('/')}:8765$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 4_000
                readTimeout = 4_000
                doInput = true
                if (body != null) doOutput = true
            }
            if (body != null) {
                val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText().take(RemoteProtocol.MAX_MESSAGE_BYTES) }.orEmpty()
            connection.disconnect()
            if (text.isBlank()) throw IllegalStateException("TV não respondeu")
            val json = JSONObject(text)
            if (code !in 200..299 || json.optBoolean("ok", true).not()) {
                throw IllegalStateException(json.optString("error").ifBlank { "Falha na conexão" })
            }
            json
        }
}
