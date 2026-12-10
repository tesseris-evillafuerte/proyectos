package pe.tesseris.apptorneo.server.logic

import pe.tesseris.apptorneo.server.models.Battle
import pe.tesseris.apptorneo.server.models.DirectVote
import pe.tesseris.apptorneo.server.models.FilterRankRow
import pe.tesseris.apptorneo.server.models.Participant
import pe.tesseris.apptorneo.server.models.Phase
import pe.tesseris.apptorneo.server.models.Score
import pe.tesseris.apptorneo.server.models.SelectionType
import pe.tesseris.apptorneo.server.models.memberIds

data class FilterGroupOutcome(
    val suggestedPassIds: List<String>,
    val totalsByMc: Map<String, Double>,
    val needsOrganizerTiebreak: Boolean,
    val allJudgesLocked: Boolean,
)

object FilterEngine {
    fun chunkGroups(playerIds: List<String>, groupSize: Int): List<List<String>> {
        val size = groupSize.coerceAtLeast(2)
        if (playerIds.isEmpty()) return emptyList()
        return playerIds.chunked(size)
    }

    fun passTarget(phase: Phase, memberCount: Int): Int {
        if (memberCount <= 1) return memberCount
        return phase.advanceCount.coerceIn(1, memberCount - 1)
    }

    fun validateFilterVote(
        phase: Phase,
        battle: Battle,
        scoresByMc: Map<String, Double>,
        passIds: List<String>,
        replicaN: Int,
        vote: DirectVote? = null,
    ) {
        val members = battle.memberIds()
        if (replicaN !in 1..phase.replicaCount) {
            throw ApiException(400, "Réplica fuera de rango (1..${phase.replicaCount}).", "bad_replica")
        }
        val last = replicaN == phase.replicaCount
        when (phase.selectionType) {
            SelectionType.PUNTAJE -> {
                if (passIds.isNotEmpty()) {
                    throw ApiException(400, "En puntaje no se elige quién pasa: se puntúa a todos.", "wrong_filter")
                }
                if (members.any { it !in scoresByMc }) {
                    throw ApiException(400, "Puntúa a todos los MCs de ${if (Phases.isFiltros(phase.type)) "este grupo" else "esta llave"} (0 a 10).", "need_scores")
                }
                if (scoresByMc.values.any { it !in 0.0..10.0 }) {
                    throw ApiException(400, "El puntaje va de 0 a 10.", "bad_score")
                }
            }
            SelectionType.SELECCION_DIRECTA -> {
                if (!last && vote == DirectVote.REPLICA) {
                    if (passIds.isNotEmpty()) {
                        throw ApiException(400, "Si pides réplica no marques quién pasa.", "wrong_filter")
                    }
                    return
                }
                if (last && vote == DirectVote.REPLICA) {
                    throw ApiException(400, "En la última réplica no se vota réplica extra.", "no_extra_last")
                }
                val n = passTarget(phase, members.size)
                if (passIds.isEmpty()) {
                    throw ApiException(400, "Marca quién pasa de ${if (Phases.isFiltros(phase.type)) "este grupo" else "esta llave"}.", "need_pass")
                }
                if (passIds.any { it !in members }) {
                    throw ApiException(400, "Elegiste un MC que no está en ${if (Phases.isFiltros(phase.type)) "este grupo" else "esta llave"}.", "bad_pass")
                }
                if (passIds.size != n && members.size > n) {
                    throw ApiException(400, "En esta fase pasan $n por ${Phases.unitSingular(phase.type)}.", "pass_count")
                }
                if (passIds.size >= members.size && members.size > 1) {
                    throw ApiException(400, "Tiene que quedar al menos uno fuera.", "all_pass")
                }
            }
        }
    }

    fun totals(battle: Battle, scores: List<Score>): Map<String, Double> {
        val members = battle.memberIds()
        return members.associateWith { id ->
            scores.sumOf { s ->
                s.scoresByMc[id] ?: when (id) {
                    battle.mcAId -> s.scoreA ?: 0.0
                    battle.mcBId -> s.scoreB ?: 0.0
                    else -> 0.0
                }
            }
        }
    }

    fun groupOutcome(
        phase: Phase,
        battle: Battle,
        scores: List<Score>,
        judgeIds: List<String>,
    ): FilterGroupOutcome {
        val members = battle.memberIds()
        val last = phase.replicaCount.coerceAtLeast(1)
        val locked = judgeIds.isNotEmpty() && judgeIds.all { jid ->
            (1..last).all { n -> scores.any { it.judgeId == jid && it.replicaN == n } }
        }
        val totals = totals(battle, scores)
        if (!locked) {
            return FilterGroupOutcome(emptyList(), totals, false, false)
        }
        val n = passTarget(phase, members.size)
        return when (phase.selectionType) {
            SelectionType.PUNTAJE -> rankPass(members, totals, n)
            SelectionType.SELECCION_DIRECTA -> {
                val votes = members.associateWith { id -> scores.count { id in it.passIds } }
                val ordered = members.sortedWith(compareByDescending<String> { votes[it] ?: 0 }.thenBy { it })
                val cutoff = votes[ordered.getOrNull(n - 1)] ?: 0
                val tied = ordered.filter { (votes[it] ?: 0) == cutoff }
                val clear = ordered.filter { (votes[it] ?: 0) > cutoff }
                val need = n - clear.size
                val tie = tied.size > need && need > 0
                val suggested = if (tie) clear else ordered.take(n)
                FilterGroupOutcome(suggested, totals, tie, true)
            }
        }
    }

    private fun rankPass(members: List<String>, totals: Map<String, Double>, n: Int): FilterGroupOutcome {
        val ordered = members.sortedWith(compareByDescending<String> { totals[it] ?: 0.0 }.thenBy { it })
        val cutoff = totals[ordered.getOrNull(n - 1)] ?: 0.0
        val tied = ordered.filter { (totals[it] ?: 0.0) == cutoff }
        val clear = ordered.filter { (totals[it] ?: 0.0) > cutoff }
        val need = n - clear.size
        val tie = tied.size > need && need > 0
        val suggested = if (tie) clear else ordered.take(n)
        return FilterGroupOutcome(suggested, totals, tie, true)
    }

    fun ranking(
        groups: List<Battle>,
        scores: List<Score>,
        participants: List<Participant>,
        take: Int,
    ): List<FilterRankRow> {
        val rows = groups.flatMap { g ->
            val members = g.memberIds()
            val tot = totals(g, scores.filter { it.battleId == g.id })
            members.map { id ->
                val auto = g.memberIds().size == 1 && g.passedIds.contains(id)
                id to ((tot[id] ?: 0.0) + if (auto) 1000.0 else 0.0)
            }
        }
        val sorted = rows.sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
        return sorted.mapIndexed { idx, (id, total) ->
            val p = participants.firstOrNull { it.id == id }
            FilterRankRow(
                participantId = id,
                artisticName = p?.artisticName ?: id,
                total = if (total >= 1000) total - 1000 else total,
                rank = idx + 1,
                advances = idx < take,
            )
        }
    }
}
