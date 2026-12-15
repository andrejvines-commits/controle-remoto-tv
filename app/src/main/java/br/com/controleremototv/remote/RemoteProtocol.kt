package br.com.controleremototv.remote

import org.json.JSONObject
import kotlin.math.abs

enum class RemoteCommandType {
    UP, DOWN, LEFT, RIGHT, CENTER, BACK, HOME, MENU,
    PLAY_PAUSE, REWIND, FAST_FORWARD, NEXT, PREVIOUS,
    VOLUME_UP, VOLUME_DOWN, MUTE,
    MOUSE_MOVE, MOUSE_DOWN, MOUSE_UP, MOUSE_CLICK, MOUSE_SCROLL,
    TEXT, KEY_BACKSPACE, KEY_ENTER
}

data class RemoteCommand(
    val type: RemoteCommandType,
    val dx: Int = 0,
    val dy: Int = 0,
    val scroll: Int = 0,
    val text: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        if (dx != 0) put("dx", dx)
        if (dy != 0) put("dy", dy)
        if (scroll != 0) put("scroll", scroll)
        if (!text.isNullOrBlank()) put("text", text.take(RemoteProtocol.MAX_TEXT_LENGTH))
    }
}

object RemoteProtocol {
    const val VERSION = 1
    const val MAX_MESSAGE_BYTES = 16 * 1024
    const val MAX_TEXT_LENGTH = 512
    const val MAX_RATE_PER_SECOND = 60

    fun parseCommand(json: JSONObject): RemoteCommand? {
        val type = runCatching { RemoteCommandType.valueOf(json.optString("type")) }.getOrNull() ?: return null
        return RemoteCommand(
            type,
            json.optInt("dx").coerceIn(-2_000, 2_000),
            json.optInt("dy").coerceIn(-2_000, 2_000),
            json.optInt("scroll").coerceIn(-2_000, 2_000),
            json.optString("text").take(MAX_TEXT_LENGTH).ifBlank { null },
        )
    }

    fun envelope(command: RemoteCommand, token: String, nonce: String, timestamp: Long): JSONObject =
        JSONObject().apply {
            put("protocol", VERSION)
            put("token", token)
            put("nonce", nonce)
            put("timestamp", timestamp)
            put("command", command.toJson())
        }

    fun parseEnvelope(json: JSONObject, now: Long): Pair<String, RemoteCommand>? {
        if (json.optInt("protocol") != VERSION) return null
        val timestamp = json.optLong("timestamp")
        if (abs(now - timestamp) > 30_000L) return null
        val token = json.optString("token")
        val nonce = json.optString("nonce")
        val command = json.optJSONObject("command")?.let(::parseCommand) ?: return null
        if (nonce.length !in 8..128 || token.length !in 16..128) return null
        return token to command
    }
}
