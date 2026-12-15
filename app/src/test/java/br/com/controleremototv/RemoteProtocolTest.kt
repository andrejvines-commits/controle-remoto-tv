package br.com.controleremototv

import br.com.controleremototv.remote.RemoteCommand
import br.com.controleremototv.remote.RemoteCommandType
import br.com.controleremototv.remote.RemoteProtocol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteProtocolTest {
    @Test
    fun serializesCommand() {
        val command = RemoteCommand(RemoteCommandType.MOUSE_MOVE, dx = 10, dy = -4)
        val parsed = RemoteProtocol.parseCommand(command.toJson())
        assertEquals(RemoteCommandType.MOUSE_MOVE, parsed?.type)
        assertEquals(10, parsed?.dx)
        assertEquals(-4, parsed?.dy)
    }

    @Test
    fun rejectsUnknownCommand() {
        assertNull(RemoteProtocol.parseCommand(JSONObject().put("type", "EXECUTE_SHELL")))
    }

    @Test
    fun validatesEnvelope() {
        val command = RemoteCommand(RemoteCommandType.CENTER)
        val valid = RemoteProtocol.envelope(command, "A".repeat(64), "N".repeat(24), 1_000L)
        assertNotNull(RemoteProtocol.parseEnvelope(valid, 1_000L))
        assertNull(RemoteProtocol.parseEnvelope(valid, 32_000L))
    }
}
