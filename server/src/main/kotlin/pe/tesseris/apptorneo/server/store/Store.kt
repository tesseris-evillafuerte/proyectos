package pe.tesseris.apptorneo.server.store

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import pe.tesseris.apptorneo.server.models.AppState
import pe.tesseris.apptorneo.server.models.Battle
import pe.tesseris.apptorneo.server.models.ClockState
import pe.tesseris.apptorneo.server.models.JudgeSession
import pe.tesseris.apptorneo.server.models.Organizer
import pe.tesseris.apptorneo.server.models.OtpChallenge
import pe.tesseris.apptorneo.server.models.Participant
import pe.tesseris.apptorneo.server.models.Phase
import pe.tesseris.apptorneo.server.models.Score
import pe.tesseris.apptorneo.server.models.Session
import pe.tesseris.apptorneo.server.models.Tournament
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

class Store(private val path: Path) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = ReentrantReadWriteLock()
    private var state = AppState()

    init {
        if (Files.exists(path)) {
            val text = Files.readString(path)
            if (text.isNotBlank()) {
                state = json.decodeFromString(AppState.serializer(), text)
            }
        } else {
            Files.createDirectories(path.parent)
            persistLocked()
        }
    }

    fun <T> read(block: AppState.() -> T): T = lock.read { state.block() }

    fun <T> write(block: MutableAppState.() -> T): T = lock.write {
        val m = MutableAppState(state)
        val result = m.block()
        state = m.snapshot()
        persistLocked()
        result
    }

    private fun persistLocked() {
        Files.createDirectories(path.parent)
        val tmp = path.resolveSibling(path.fileName.toString() + ".tmp")
        Files.writeString(tmp, json.encodeToString(AppState.serializer(), state))
        Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }
}

class MutableAppState(src: AppState) {
    val organizers = src.organizers.toMutableList()
    val tournaments = src.tournaments.toMutableList()
    val participants = src.participants.toMutableList()
    val phases = src.phases.toMutableList()
    val battles = src.battles.toMutableList()
    val judges = src.judges.toMutableList()
    val scores = src.scores.toMutableList()
    val clocks = src.clocks.toMutableList()
    val sessions = src.sessions.toMutableList()
    val otps = src.otps.toMutableList()

    fun snapshot() = AppState(
        organizers = organizers.toList(),
        tournaments = tournaments.toList(),
        participants = participants.toList(),
        phases = phases.toList(),
        battles = battles.toList(),
        judges = judges.toList(),
        scores = scores.toList(),
        clocks = clocks.toList(),
        sessions = sessions.toList(),
        otps = otps.toList(),
    )

    fun replaceTournament(t: Tournament) {
        val i = tournaments.indexOfFirst { it.id == t.id }
        if (i >= 0) tournaments[i] = t else tournaments += t
    }

    fun replaceBattle(b: Battle) {
        val i = battles.indexOfFirst { it.id == b.id }
        if (i >= 0) battles[i] = b else battles += b
    }

    fun replaceParticipant(p: Participant) {
        val i = participants.indexOfFirst { it.id == p.id }
        if (i >= 0) participants[i] = p else participants += p
    }

    fun replaceClock(c: ClockState) {
        val i = clocks.indexOfFirst { it.battleId == c.battleId }
        if (i >= 0) clocks[i] = c else clocks += c
    }

    fun replaceOrganizer(o: Organizer) {
        val i = organizers.indexOfFirst { it.id == o.id }
        if (i >= 0) organizers[i] = o else organizers += o
    }
}
