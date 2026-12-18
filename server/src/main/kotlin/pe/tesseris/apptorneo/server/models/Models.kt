package pe.tesseris.apptorneo.server.models

import kotlinx.serialization.Serializable

enum class Role { ORGANIZADOR, JUEZ }

enum class ScoringMode { NUMERICO, GANADOR_DIRECTO }

enum class FilterAdvanceMode { PUNTAJE, DECISION_POR_FILTRO }

enum class SelectionType { PUNTAJE, SELECCION_DIRECTA }

@Serializable
data class PhaseConfig(
    val type: PhaseType,
    val enabled: Boolean = true,
    val groupSize: Int = 2,
    val advanceCount: Int = 1,
    val replicaCount: Int = 3,
    val selectionType: SelectionType = SelectionType.PUNTAJE,
)

enum class TournamentStatus {
    BORRADOR,
    INSCRIPCION,
    INSCRIPCION_CERRADA,
    EN_CURSO,
    CERRADO,
}

enum class PhaseType {
    FILTROS,
    LLAVE_32,
    OCTAVOS,
    CUARTOS,
    SEMIS,
    FINAL,
}

enum class ParticipantStatus { INSCRITO, SEED, ELIMINADO, CAMPEON }

enum class BattleStatus { PENDIENTE, ABIERTA, CERRADA, ANULADA }

enum class DecisionType { UNANIME, SPLIT, DESEMPATE_ORGANIZADOR, WALKOVER, FILTRO_PUNTAJE, FILTRO_DECISION }

enum class DirectVote { A, B, REPLICA }

enum class AdvanceSlot { A, B }

@Serializable
data class Organizer(
    val id: String,
    val phoneE164: String,
    val name: String,
    val createdAt: Long,
)

@Serializable
data class OtpChallenge(
    val phoneE164: String,
    val otp: String,
    val nameHint: String,
    val expiresAt: Long,
)

@Serializable
data class Session(
    val token: String,
    val role: Role,
    val organizerId: String? = null,
    val judgeSessionId: String? = null,
    val tournamentId: String? = null,
    val createdAt: Long,
)

@Serializable
data class Tournament(
    val id: String,
    val organizerId: String,
    val organizerPhone: String,
    val pinHash: String,
    val pinSalt: String,
    val pinPlainDemo: String,
    val name: String,
    val venue: String,
    val dateIso: String,
    val status: TournamentStatus,
    val scoringMode: ScoringMode,
    val replicaCount: Int,
    val judgeCount: Int,
    val initialPhase: PhaseType,
    val bracketSize: Int,
    val filterGroupSize: Int = 2,
    val filterAdvanceMode: FilterAdvanceMode = FilterAdvanceMode.PUNTAJE,
    val filterPassCount: Int = 1,
    val phasesConfig: List<PhaseConfig> = emptyList(),
    val filtersLocked: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class Participant(
    val id: String,
    val tournamentId: String,
    val artisticName: String,
    val contact: String? = null,
    val photoUrl: String? = null,
    val status: ParticipantStatus = ParticipantStatus.INSCRITO,
    val createdAt: Long,
)

@Serializable
data class Phase(
    val id: String,
    val tournamentId: String,
    val type: PhaseType,
    val order: Int,
    val bracketSize: Int,
    val groupSize: Int = 2,
    val advanceCount: Int = 1,
    val replicaCount: Int = 3,
    val selectionType: SelectionType = SelectionType.PUNTAJE,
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
    val status: BattleStatus = BattleStatus.PENDIENTE,
    val winnerId: String? = null,
    val decisionType: DecisionType? = null,
    val currentReplica: Int = 1,
    val advanceToBattleId: String? = null,
    val advanceSlot: AdvanceSlot? = null,
    val openedAt: Long? = null,
    val closedAt: Long? = null,
    val annulledBy: String? = null,
    val annulReason: String? = null,
    val paperOrigin: Boolean = false,
    val replicaWinsA: Int = 0,
    val replicaWinsB: Int = 0,
)

@Serializable
data class ClockState(
    val battleId: String,
    val replicaN: Int,
    val durationS: Int = 60,
    val startedAt: Long? = null,
    val pausedAt: Long? = null,
    val remainingS: Int = 60,
    val running: Boolean = false,
)

@Serializable
data class JudgeSession(
    val id: String,
    val tournamentId: String,
    val alias: String,
    val joinedAt: Long,
)

@Serializable
data class Score(
    val id: String,
    val battleId: String,
    val judgeId: String,
    val replicaN: Int,
    val scoreA: Double? = null,
    val scoreB: Double? = null,
    val vote: DirectVote? = null,
    val scoresByMc: Map<String, Double> = emptyMap(),
    val passIds: List<String> = emptyList(),
    val lockedAt: Long,
)

@Serializable
data class AppState(
    val organizers: List<Organizer> = emptyList(),
    val tournaments: List<Tournament> = emptyList(),
    val participants: List<Participant> = emptyList(),
    val phases: List<Phase> = emptyList(),
    val battles: List<Battle> = emptyList(),
    val judges: List<JudgeSession> = emptyList(),
    val scores: List<Score> = emptyList(),
    val clocks: List<ClockState> = emptyList(),
    val sessions: List<Session> = emptyList(),
    val otps: List<OtpChallenge> = emptyList(),
)

@Serializable
data class ErrorBody(val error: String, val code: String? = null)

@Serializable
data class OkOut(val ok: Boolean = true, val app: String? = null)

@Serializable
data class RequestOtpIn(val phone: String, val name: String = "")

@Serializable
data class RequestOtpOut(val ok: Boolean, val phoneE164: String, val demoOtp: String, val expiresInS: Int)

@Serializable
data class VerifyOtpIn(val phone: String, val otp: String)

@Serializable
data class AuthOut(val token: String, val role: Role, val organizer: Organizer? = null, val judge: JudgeSession? = null)

@Serializable
data class JoinIn(val organizerPhone: String, val pin: String, val alias: String)

@Serializable
data class CreateTournamentIn(
    val name: String,
    val venue: String = "Por definir",
    val dateIso: String = "",
    val scoringMode: ScoringMode = ScoringMode.GANADOR_DIRECTO,
    val replicaCount: Int = 3,
    val judgeCount: Int = 3,
    val initialPhase: PhaseType = PhaseType.FILTROS,
    val bracketSize: Int = 16,
    val pin: String? = null,
    val filterGroupSize: Int = 2,
    val filterAdvanceMode: FilterAdvanceMode = FilterAdvanceMode.PUNTAJE,
    val filterPassCount: Int = 1,
    val phases: List<PhaseConfig> = emptyList(),
)

@Serializable
data class PatchTournamentIn(
    val name: String? = null,
    val venue: String? = null,
    val dateIso: String? = null,
    val scoringMode: ScoringMode? = null,
    val replicaCount: Int? = null,
    val judgeCount: Int? = null,
    val initialPhase: PhaseType? = null,
    val bracketSize: Int? = null,
    val filterGroupSize: Int? = null,
    val filterAdvanceMode: FilterAdvanceMode? = null,
    val filterPassCount: Int? = null,
    val phases: List<PhaseConfig>? = null,
)

@Serializable
data class ParticipantIn(val artisticName: String, val contact: String? = null, val photoBase64: String? = null)

@Serializable
data class DuplicateWarning(val warning: String, val existingId: String)

@Serializable
data class AddParticipantOut(val participant: Participant, val warning: DuplicateWarning? = null)

@Serializable
data class ScoreIn(
    val replicaN: Int,
    val scoreA: Double? = null,
    val scoreB: Double? = null,
    val vote: DirectVote? = null,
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

@Serializable
data class PinOut(val pin: String)

@Serializable
data class ServerUrlOut(val demo: Boolean = true, val note: String)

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
    val mcA: Participant?,
    val mcB: Participant?,
    val mcs: List<Participant> = emptyList(),
    val isFilterGroup: Boolean = false,
    val filterAdvanceMode: FilterAdvanceMode? = null,
    val suggestedPassIds: List<String> = emptyList(),
    val totalsByMc: Map<String, Double> = emptyMap(),
    val filterRanking: List<FilterRankRow> = emptyList(),
    val judges: List<JudgeSession>,
    val scores: List<Score>,
    val clock: ClockState?,
    val missingJudgeIds: List<String>,
    val replicaTallies: List<ReplicaTally>,
    val suggestedWinnerId: String?,
    val needsOrganizerTiebreak: Boolean,
    val canOpen: Boolean,
    val decisionPreview: DecisionType?,
    val replicaCount: Int,
    val scoringMode: ScoringMode,
    val tournamentStatus: TournamentStatus,
    val selectionType: SelectionType? = null,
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
data class TournamentPublic(
    val id: String,
    val organizerId: String,
    val organizerPhone: String,
    val name: String,
    val venue: String,
    val dateIso: String,
    val status: TournamentStatus,
    val scoringMode: ScoringMode,
    val replicaCount: Int,
    val judgeCount: Int,
    val initialPhase: PhaseType,
    val bracketSize: Int,
    val filterGroupSize: Int = 2,
    val filterAdvanceMode: FilterAdvanceMode = FilterAdvanceMode.PUNTAJE,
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
data class MeOut(
    val role: Role,
    val organizer: Organizer? = null,
    val judge: JudgeSession? = null,
    val tournament: TournamentPublic? = null,
)

@Serializable
data class WsEvent(
    val type: String,
    val tournamentId: String,
    val battleId: String? = null,
    val payload: String? = null,
    val at: Long,
)

@Serializable
data class FilterRankRow(
    val participantId: String,
    val artisticName: String,
    val total: Double,
    val rank: Int,
    val advances: Boolean,
)

fun Battle.memberIds(): List<String> =
    if (mcIds.isNotEmpty()) mcIds else listOfNotNull(mcAId, mcBId)

fun Tournament.toPublic(participantCount: Int, judgeConnected: Int, includePin: Boolean): TournamentPublic =
    TournamentPublic(
        id = id,
        organizerId = organizerId,
        organizerPhone = organizerPhone,
        name = name,
        venue = venue,
        dateIso = dateIso,
        status = status,
        scoringMode = scoringMode,
        replicaCount = replicaCount,
        judgeCount = judgeCount,
        initialPhase = initialPhase,
        bracketSize = bracketSize,
        filterGroupSize = filterGroupSize,
        filterAdvanceMode = filterAdvanceMode,
        filterPassCount = filterPassCount,
        phasesConfig = phasesConfig,
        filtersLocked = filtersLocked,
        pinDemo = if (includePin) pinPlainDemo else null,
        participantCount = participantCount,
        judgeConnected = judgeConnected,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
