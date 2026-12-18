package pe.tesseris.apptorneo.server.logic

import pe.tesseris.apptorneo.server.models.Battle
import pe.tesseris.apptorneo.server.models.BattleStatus
import pe.tesseris.apptorneo.server.models.DecisionType
import pe.tesseris.apptorneo.server.models.FilterAdvanceMode
import pe.tesseris.apptorneo.server.models.Participant
import pe.tesseris.apptorneo.server.models.ParticipantStatus
import pe.tesseris.apptorneo.server.models.Phase
import pe.tesseris.apptorneo.server.models.PhaseConfig
import pe.tesseris.apptorneo.server.models.PhaseType
import pe.tesseris.apptorneo.server.models.ScoringMode
import pe.tesseris.apptorneo.server.store.MutableAppState
import kotlin.random.Random

data class GeneratedBracket(
    val phases: List<Phase>,
    val battles: List<Battle>,
    val participants: List<Participant>,
)

object BracketEngine {
    fun generate(
        tournamentId: String,
        initial: PhaseType,
        bracketSize: Int,
        participants: List<Participant>,
        rng: Random = Random.Default,
        now: Long = System.currentTimeMillis(),
        filterGroupSize: Int = 2,
        filterAdvanceMode: FilterAdvanceMode = FilterAdvanceMode.PUNTAJE,
        filterPassCount: Int = 1,
        replicaCount: Int = 3,
        scoringMode: ScoringMode = ScoringMode.GANADOR_DIRECTO,
    ): GeneratedBracket = generate(
        tournamentId,
        PhaseConfigs.fromLegacy(
            initial, bracketSize, filterGroupSize, filterAdvanceMode,
            filterPassCount, replicaCount, scoringMode,
        ),
        participants,
        rng,
        now,
    )

    fun generate(
        tournamentId: String,
        configs: List<PhaseConfig>,
        participants: List<Participant>,
        rng: Random = Random.Default,
        now: Long = System.currentTimeMillis(),
        formFirstGroups: Boolean = true,
    ): GeneratedBracket {
        if (participants.size < 2) {
            throw ApiException(400, "Se necesitan al menos 2 MCs para armar la llave.", "need_players")
        }
        val enabled = configs.filter { it.enabled }
        if (enabled.isEmpty()) {
            throw ApiException(400, "Elige al menos una fase.", "no_phases")
        }
        val shuffled = participants.shuffled(rng).map { it.copy(status = ParticipantStatus.SEED) }
        val phases = enabled.mapIndexed { idx, cfg ->
            Phase(
                id = Ids.new("ph"),
                tournamentId = tournamentId,
                type = cfg.type,
                order = idx,
                bracketSize = cfg.groupSize,
                groupSize = cfg.groupSize,
                advanceCount = cfg.advanceCount,
                replicaCount = cfg.replicaCount,
                selectionType = cfg.selectionType,
            )
        }
        val first = phases.first()
        val skipFiltros = !formFirstGroups && first.type == PhaseType.FILTROS
        val battles = if (skipFiltros) emptyList() else groupsOf(tournamentId, first, shuffled.map { it.id }, now)
        return GeneratedBracket(
            phases = phases,
            battles = battles,
            participants = shuffled,
        )
    }

    fun groupsOf(tournamentId: String, phase: Phase, playerIds: List<String>, now: Long): List<Battle> {
        val chunks = FilterEngine.chunkGroups(playerIds, phase.groupSize.coerceAtLeast(2))
        return groupsOfChunks(tournamentId, phase, chunks, now)
    }

    fun groupsOfChunks(tournamentId: String, phase: Phase, chunks: List<List<String>>, now: Long): List<Battle> {
        return chunks.mapIndexed { i, ids ->
            val a = ids.getOrNull(0)
            val b = ids.getOrNull(1)
            val bye = ids.size == 1
            Battle(
                id = Ids.new("bt"),
                tournamentId = tournamentId,
                phaseId = phase.id,
                slot = i,
                mcAId = a,
                mcBId = b,
                mcIds = ids,
                isFilterGroup = true,
                passedIds = if (bye) ids else emptyList(),
                status = if (bye) BattleStatus.CERRADA else BattleStatus.PENDIENTE,
                winnerId = if (bye) a else null,
                decisionType = if (bye) DecisionType.WALKOVER else null,
                closedAt = if (bye) now else null,
            )
        }
    }

    fun fillNextPhase(state: MutableAppState, tournamentId: String, fromPhaseId: String, advancerIds: List<String>, now: Long = System.currentTimeMillis()) {
        val ph = state.phases.filter { it.tournamentId == tournamentId }.sortedBy { it.order }
        val current = ph.firstOrNull { it.id == fromPhaseId } ?: return
        val next = ph.firstOrNull { it.order == current.order + 1 } ?: return
        state.battles.removeAll { it.phaseId == next.id }
        val shuffled = advancerIds.shuffled()
        state.battles += groupsOf(tournamentId, next, shuffled, now)
    }

    fun applyWalkoverAdvances(state: MutableAppState, tournamentId: String) {
        // Group-based phases no longer chain 1v1 walkovers. Byes already carry passedIds.
    }
}
