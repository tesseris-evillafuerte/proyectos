package pe.tesseris.apptorneo.data

import kotlinx.serialization.Serializable

@Serializable
data class ErrorBody(val error: String, val code: String? = null)

@Serializable
data class EmptyBody(val ping: Boolean = false)

@Serializable
data class RequestOtpIn(val phone: String, val name: String = "")

@Serializable
data class RequestOtpOut(val ok: Boolean, val phoneE164: String, val demoOtp: String, val expiresInS: Int)

@Serializable
data class VerifyOtpIn(val phone: String, val otp: String)

@Serializable
data class Organizer(val id: String, val phoneE164: String, val name: String, val createdAt: Long)

@Serializable
data class JudgeSession(val id: String, val tournamentId: String, val alias: String, val joinedAt: Long)

@Serializable
data class AuthOut(
    val token: String,
    val role: String,
    val organizer: Organizer? = null,
    val judge: JudgeSession? = null,
)

@Serializable
data class JoinIn(val organizerPhone: String, val pin: String, val alias: String)

@Serializable
data class PhaseConfig(
    val type: String,
    val enabled: Boolean = true,
    val groupSize: Int = 2,
    val advanceCount: Int = 1,
    val replicaCount: Int = 3,
    val selectionType: String = "PUNTAJE",
)

@Serializable
data class TournamentPublic(
    val id: String,
    val organizerId: String,
    val organizerPhone: String,
    val name: String,
    val venue: String,
    val dateIso: String,
    val status: String,
    val scoringMode: String,
    val replicaCount: Int,
    val judgeCount: Int,
    val initialPhase: String,
    val bracketSize: Int,
    val filterGroupSize: Int = 2,
    val filterAdvanceMode: String = "PUNTAJE",
    val filterPassCount: Int = 1,
    val phasesConfig: List<PhaseConfig> = emptyList(),
    val filtersLocked: Boolean = false,
    val pinDemo: String? = null,
    val participantCount: Int = 0,
    val judgeConnected: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class CreateTournamentIn(
    val name: String,
    val venue: String = "Por definir",
    val dateIso: String = "",
    val scoringMode: String = "GANADOR_DIRECTO",
    val replicaCount: Int = 3,
    val judgeCount: Int = 3,
    val initialPhase: String = "FILTROS",
    val bracketSize: Int = 16,
    val pin: String? = null,
    val filterGroupSize: Int = 2,
    val filterAdvanceMode: String = "PUNTAJE",
    val filterPassCount: Int = 1,
    val phases: List<PhaseConfig> = emptyList(),
)

@Serializable
data class PatchTournamentIn(
    val name: String? = null,
    val venue: String? = null,
    val dateIso: String? = null,
    val scoringMode: String? = null,
    val replicaCount: Int? = null,
    val judgeCount: Int? = null,
    val initialPhase: String? = null,
    val bracketSize: Int? = null,
    val filterGroupSize: Int? = null,
    val filterAdvanceMode: String? = null,
    val filterPassCount: Int? = null,
)

@Serializable
data class Participant(
    val id: String,
    val tournamentId: String,
    val artisticName: String,
    val contact: String? = null,
    val photoUrl: String? = null,
    val status: String,
    val createdAt: Long,
)

@Serializable
data class ParticipantIn(val artisticName: String, val contact: String? = null, val photoBase64: String? = null)

@Serializable
data class DuplicateWarning(val warning: String, val existingId: String)

@Serializable
data class AddParticipantOut(val participant: Participant, val warning: DuplicateWarning? = null)

@Serializable
data class Phase(
    val id: String,
    val tournamentId: String,
    val type: String,
    val order: Int,
    val bracketSize: Int,
    val groupSize: Int = 2,
    val advanceCount: Int = 1,
    val replicaCount: Int = 3,
    val selectionType: String = "PUNTAJE",
)

@Serializable
data class Battle(
    val id: String,
    val tournamentId: String,
    val phaseId: String,
    val slot: Int,
    val mcAId: String? = null,
    val mcBId: String? = null,
    val mcIds: List<String> = emptyList(),
    val isFilterGroup: Boolean = false,
    val passedIds: List<String> = emptyList(),
    val status: String,
    val winnerId: String? = null,
    val decisionType: String? = null,
    val currentReplica: Int = 1,
    val replicaWinsA: Int = 0,
    val replicaWinsB: Int = 0,
)

@Serializable
data class ClockState(
    val battleId: String,
    val replicaN: Int,
    val durationS: Int = 60,
    val remainingS: Int = 60,
    val running: Boolean = false,
)

@Serializable
data class Score(
    val id: String,
    val battleId: String,
    val judgeId: String,
    val replicaN: Int,
    val scoreA: Double? = null,
    val scoreB: Double? = null,
    val vote: String? = null,
    val scoresByMc: Map<String, Double> = emptyMap(),
    val passIds: List<String> = emptyList(),
    val lockedAt: Long,
)

@Serializable
data class FilterRankRow(
    val participantId: String,
    val artisticName: String,
    val total: Double,
    val rank: Int,
    val advances: Boolean,
)

@Serializable
data class ReplicaTally(
    val replicaN: Int,
    val votesA: Int = 0,
    val votesB: Int = 0,
    val votesReplica: Int = 0,
    val sumA: Double = 0.0,
    val sumB: Double = 0.0,
    val lockedCount: Int = 0,
    val winnerMcId: String? = null,
)

@Serializable
data class BattleView(
    val battle: Battle,
    val phase: Phase,
    val mcA: Participant? = null,
    val mcB: Participant? = null,
    val mcs: List<Participant> = emptyList(),
    val isFilterGroup: Boolean = false,
    val filterAdvanceMode: String? = null,
    val suggestedPassIds: List<String> = emptyList(),
    val totalsByMc: Map<String, Double> = emptyMap(),
    val filterRanking: List<FilterRankRow> = emptyList(),
    val judges: List<JudgeSession> = emptyList(),
    val scores: List<Score> = emptyList(),
    val clock: ClockState? = null,
    val missingJudgeIds: List<String> = emptyList(),
    val replicaTallies: List<ReplicaTally> = emptyList(),
    val suggestedWinnerId: String? = null,
    val needsOrganizerTiebreak: Boolean = false,
    val canOpen: Boolean = false,
    val decisionPreview: String? = null,
    val replicaCount: Int = 3,
    val scoringMode: String = "GANADOR_DIRECTO",
    val tournamentStatus: String = "EN_CURSO",
    val selectionType: String? = null,
    val advanceCount: Int = 1,
)

@Serializable
data class BracketView(
    val tournament: TournamentPublic,
    val phases: List<Phase>,
    val battles: List<BattleView>,
    val participants: List<Participant>,
    val filterRanking: List<FilterRankRow> = emptyList(),
)

@Serializable
data class MeOut(
    val role: String,
    val organizer: Organizer? = null,
    val judge: JudgeSession? = null,
    val tournament: TournamentPublic? = null,
)

@Serializable
data class PinOut(val pin: String)

@Serializable
data class ScoreIn(
    val replicaN: Int,
    val scoreA: Double? = null,
    val scoreB: Double? = null,
    val vote: String? = null,
    val scoresByMc: Map<String, Double> = emptyMap(),
    val passIds: List<String> = emptyList(),
)

@Serializable
data class ConfirmWinnerIn(val winnerId: String? = null, val passIds: List<String>? = null, val reason: String? = null)

@Serializable
data class AnnulIn(val reason: String)

@Serializable
data class FormFilterGroupsIn(
    val mode: String,
    val groups: List<List<String>> = emptyList(),
)

fun statusEs(status: String) = when (status) {
    "BORRADOR" -> "Borrador"
    "INSCRIPCION" -> "Inscripción en mesa"
    "INSCRIPCION_CERRADA" -> "Inscripción cerrada"
    "EN_CURSO" -> "En curso"
    "CERRADO" -> "Cerrado"
    else -> status
}

fun phaseEs(type: String) = when (type) {
    "FILTROS" -> "Filtros"
    "LLAVE_32" -> "Llave de 32"
    "OCTAVOS" -> "Octavos"
    "CUARTOS" -> "Cuartos"
    "SEMIS" -> "Semis"
    "FINAL" -> "Final"
    else -> type
}

fun isFiltros(type: String) = type.equals("FILTROS", ignoreCase = true)

fun TournamentPublic.startsWithFiltros(): Boolean =
    (phasesConfig.firstOrNull { it.enabled }?.type ?: initialPhase) == "FILTROS"

fun unitSingular(type: String) = if (isFiltros(type)) "grupo" else "llave"

fun unitPlural(type: String) = if (isFiltros(type)) "grupos" else "llaves"

fun unitTitle(type: String, index: Int) = if (isFiltros(type)) "Grupo $index" else "Llave $index"

fun sizeLine(type: String, size: Int, advance: Int, selection: String) =
    "${if (isFiltros(type)) "Grupos" else "Llaves"} de $size · pasan $advance · ${selectionEs(selection)}"

fun unitNotOpen(type: String) =
    if (isFiltros(type)) "Este grupo no está abierto." else "Esta llave no está abierta."

fun unitPendingOpen(type: String) =
    if (isFiltros(type)) "El organizador todavía no abre este grupo." else "El organizador todavía no abre esta llave."

fun modeEs(mode: String) = if (mode == "NUMERICO") "Puntaje 0–10" else "Ganador directo"

fun filterAdvanceEs(mode: String) = if (mode == "DECISION_POR_FILTRO" || mode == "SELECCION_DIRECTA") "Selección directa" else "Puntaje"

fun selectionEs(mode: String) = if (mode == "SELECCION_DIRECTA" || mode == "DECISION_POR_FILTRO") "Selección directa" else "Puntaje"
