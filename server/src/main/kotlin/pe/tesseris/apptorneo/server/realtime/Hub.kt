package pe.tesseris.apptorneo.server.realtime

import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import pe.tesseris.apptorneo.server.models.WsEvent
import java.util.concurrent.ConcurrentHashMap

class Hub {
    private val json = Json { encodeDefaults = true }
    private val flows = ConcurrentHashMap<String, MutableSharedFlow<String>>()

    fun flow(tournamentId: String) = flows.getOrPut(tournamentId) {
        MutableSharedFlow(replay = 0, extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }.asSharedFlow()

    fun broadcast(tournamentId: String, type: String, battleId: String?) {
        val event = WsEvent(
            type = type,
            tournamentId = tournamentId,
            battleId = battleId,
            at = System.currentTimeMillis(),
        )
        val payload = json.encodeToString(WsEvent.serializer(), event)
        flows[tournamentId]?.tryEmit(payload)
    }

    suspend fun send(session: WebSocketSession, type: String, tournamentId: String) {
        val event = WsEvent(type = type, tournamentId = tournamentId, at = System.currentTimeMillis())
        session.send(Frame.Text(json.encodeToString(WsEvent.serializer(), event)))
    }
}
