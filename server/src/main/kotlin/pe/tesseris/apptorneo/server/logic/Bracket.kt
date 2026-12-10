package pe.tesseris.apptorneo.server.logic

import pe.tesseris.apptorneo.server.models.AdvanceSlot
import pe.tesseris.apptorneo.server.models.Battle
import pe.tesseris.apptorneo.server.models.BattleStatus
import pe.tesseris.apptorneo.server.models.DecisionType
import pe.tesseris.apptorneo.server.models.Participant
import pe.tesseris.apptorneo.server.models.ParticipantStatus
import pe.tesseris.apptorneo.server.models.Phase
import pe.tesseris.apptorneo.server.models.PhaseType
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
    ): GeneratedBracket {
        if (participants.size < 2) {
            throw ApiException(400, "Se necesitan al menos 2 MCs para armar la llave.", "need_players")
        }
        var seq = Phases.sequence(initial, bracketSize)
        val shuffled = participants.shuffled(rng).map { it.copy(status = ParticipantStatus.SEED) }
        val firstPower = seq.first { it != PhaseType.FILTROS }
        val target = Phases.slotCount(firstPower)
        if (seq.first() != PhaseType.FILTROS && shuffled.size > Phases.slotCount(seq.first())) {
            throw ApiException(
                400,
                "Hay ${shuffled.size} inscritos y ${Phases.label(seq.first())} solo admite ${Phases.slotCount(seq.first())}. Elige Filtros o una llave más grande.",
                "over_capacity",
            )
        }

        val phases = seq.mapIndexed { idx, type ->
            val size = Phases.slotCount(type, target)
            Phase(id = Ids.new("ph"), tournamentId = tournamentId, type = type, order = idx, bracketSize = size)
        }

        val battles = mutableListOf<Battle>()
        for (i in phases.indices.reversed()) {
            val phase = phases[i]
            if (phase.type == PhaseType.FILTROS) continue
            val slots = Phases.slotCount(phase.type)
            val created = (0 until slots / 2).map { slot ->
                Battle(id = Ids.new("bt"), tournamentId = tournamentId, phaseId = phase.id, slot = slot)
            }
            battles += created
            if (i < phases.lastIndex) {
                val next = phases[i + 1]
                val nextBattles = battles.filter { it.phaseId == next.id }.sortedBy { it.slot }
                created.forEach { b ->
                    val parent = nextBattles[b.slot / 2]
                    val adv = if (b.slot % 2 == 0) AdvanceSlot.A else AdvanceSlot.B
                    val idx = battles.indexOfFirst { it.id == b.id }
                    battles[idx] = battles[idx].copy(advanceToBattleId = parent.id, advanceSlot = adv)
                }
            }
        }

        val first = phases.first()
        val filled: List<Battle>
        if (first.type == PhaseType.FILTROS) {
            val chunks = FilterEngine.chunkGroups(shuffled.map { it.id }, filterGroupSize)
            filled = chunks.mapIndexed { i, ids ->
                val a = ids.getOrNull(0)
                val b = ids.getOrNull(1)
                val bye = ids.size == 1
                Battle(
                    id = Ids.new("bt"),
                    tournamentId = tournamentId,
                    phaseId = first.id,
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
            battles += filled
        } else {
            val shells = battles.filter { it.phaseId == first.id }.sortedBy { it.slot }
            filled = pairWithByes(shells, shuffled.map { it.id }, now)
            filled.forEach { b ->
                val i = battles.indexOfFirst { it.id == b.id }
                battles[i] = b
            }
        }

        return GeneratedBracket(phases = phases, battles = battles.sortedWith(compareBy({ it.phaseId }, { it.slot })), participants = shuffled)
    }

    private fun pairWithByes(shells: List<Battle>, playerIds: List<String>, now: Long): List<Battle> {
        val size = shells.size * 2
        val byes = (size - playerIds.size).coerceAtLeast(0)
        val result = mutableListOf<Battle>()
        var p = 0
        shells.forEachIndexed { index, shell ->
            if (index < byes) {
                result += finalizePair(shell, playerIds.getOrNull(p++), null, now)
            } else {
                val a = playerIds.getOrNull(p++)
                val b = playerIds.getOrNull(p++)
                result += finalizePair(shell, a, b, now)
            }
        }
        return result
    }

    private fun finalizePair(shell: Battle, a: String?, b: String?, now: Long): Battle {
        val winner = when {
            a != null && b == null -> a
            b != null && a == null -> b
            else -> null
        }
        return shell.copy(
            mcAId = a,
            mcBId = b,
            status = if (winner != null) BattleStatus.CERRADA else BattleStatus.PENDIENTE,
            winnerId = winner,
            decisionType = if (winner != null) DecisionType.WALKOVER else null,
            closedAt = if (winner != null) now else null,
        )
    }

    fun applyWalkoverAdvances(state: MutableAppState, tournamentId: String) {
        state.battles
            .filter { it.tournamentId == tournamentId && it.status == BattleStatus.CERRADA && it.winnerId != null }
            .forEach { advanceWinner(state, it) }
    }

    fun fillNextPhase(state: MutableAppState, tournamentId: String, advancerIds: List<String>, now: Long = System.currentTimeMillis()) {
        val ph = state.phases.filter { it.tournamentId == tournamentId }.sortedBy { it.order }
        val filter = ph.firstOrNull { it.type == PhaseType.FILTROS } ?: return
        val next = ph.firstOrNull { it.order == filter.order + 1 } ?: return
        val shells = state.battles.filter { it.phaseId == next.id }.sortedBy { it.slot }
        if (shells.isEmpty()) return
        val filled = pairWithByes(shells, advancerIds, now)
        filled.forEach { b ->
            val i = state.battles.indexOfFirst { it.id == b.id }
            if (i >= 0) state.battles[i] = b else state.battles += b
        }
        applyWalkoverAdvances(state, tournamentId)
    }

    fun advanceWinner(state: MutableAppState, battle: Battle) {
        val winnerId = battle.winnerId ?: return
        val nextId = battle.advanceToBattleId ?: return
        val slot = battle.advanceSlot ?: return
        val next = state.battles.firstOrNull { it.id == nextId } ?: return
        var updated = when (slot) {
            AdvanceSlot.A -> next.copy(mcAId = winnerId)
            AdvanceSlot.B -> next.copy(mcBId = winnerId)
        }
        state.replaceBattle(updated)
        val feeders = state.battles.filter { it.advanceToBattleId == updated.id }
        if (feeders.isNotEmpty() && feeders.all { it.status == BattleStatus.CERRADA }) {
            updated = state.battles.first { it.id == updated.id }
            val placed = setOfNotNull(updated.mcAId, updated.mcBId)
            val feederWinners = feeders.mapNotNull { it.winnerId }
            if (feederWinners.any { it !in placed }) return
            val a = updated.mcAId
            val b = updated.mcBId
            val now = System.currentTimeMillis()
            if (a != null && b == null) {
                val closed = updated.copy(
                    status = BattleStatus.CERRADA,
                    winnerId = a,
                    decisionType = DecisionType.WALKOVER,
                    closedAt = now,
                )
                state.replaceBattle(closed)
                advanceWinner(state, closed)
            } else if (b != null && a == null) {
                val closed = updated.copy(
                    status = BattleStatus.CERRADA,
                    winnerId = b,
                    decisionType = DecisionType.WALKOVER,
                    closedAt = now,
                )
                state.replaceBattle(closed)
                advanceWinner(state, closed)
            }
        }
    }
}
