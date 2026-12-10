package pe.tesseris.apptorneo.server.logic

import pe.tesseris.apptorneo.server.models.Battle
import pe.tesseris.apptorneo.server.models.DecisionType
import pe.tesseris.apptorneo.server.models.DirectVote
import pe.tesseris.apptorneo.server.models.ReplicaTally
import pe.tesseris.apptorneo.server.models.Score
import pe.tesseris.apptorneo.server.models.ScoringMode
import pe.tesseris.apptorneo.server.models.Tournament

data class BattleOutcome(
    val suggestedWinnerId: String?,
    val needsOrganizerTiebreak: Boolean,
    val decision: DecisionType?,
    val replicaWinsA: Int,
    val replicaWinsB: Int,
    val tallies: List<ReplicaTally>,
)

object JudgingEngine {
    fun validateScore(
        tournament: Tournament,
        replicaN: Int,
        scoreA: Double?,
        scoreB: Double?,
        vote: DirectVote?,
    ) {
        if (replicaN !in 1..tournament.replicaCount) {
            throw ApiException(400, "Réplica fuera de rango (1..${tournament.replicaCount}).", "bad_replica")
        }
        val last = replicaN == tournament.replicaCount
        when (tournament.scoringMode) {
            ScoringMode.NUMERICO -> {
                if (scoreA == null || scoreB == null) {
                    throw ApiException(400, "En modo numérico debes puntuar a ambos MCs (0 a 10).", "need_scores")
                }
                if (scoreA !in 0.0..10.0 || scoreB !in 0.0..10.0) {
                    throw ApiException(400, "El puntaje va de 0 a 10.", "bad_score")
                }
                if (vote != null) {
                    throw ApiException(400, "Este torneo es de puntaje numérico, no de ganador directo.", "wrong_mode")
                }
            }
            ScoringMode.GANADOR_DIRECTO -> {
                if (vote == null) {
                    throw ApiException(400, "Elige ganador de la réplica (A o B).", "need_vote")
                }
                if (last && vote == DirectVote.REPLICA) {
                    throw ApiException(400, "En la última réplica no se vota réplica extra.", "no_extra_last")
                }
                if (scoreA != null || scoreB != null) {
                    throw ApiException(400, "Este torneo es de ganador directo, no numérico.", "wrong_mode")
                }
            }
        }
    }

    fun tallyReplica(battle: Battle, scores: List<Score>, replicaN: Int): ReplicaTally {
        val ofReplica = scores.filter { it.replicaN == replicaN }
        var votesA = 0
        var votesB = 0
        var votesR = 0
        var sumA = 0.0
        var sumB = 0.0
        for (s in ofReplica) {
            when (s.vote) {
                DirectVote.A -> votesA++
                DirectVote.B -> votesB++
                DirectVote.REPLICA -> votesR++
                null -> {}
            }
            sumA += s.scoreA ?: 0.0
            sumB += s.scoreB ?: 0.0
        }
        val winner = when {
            ofReplica.any { it.vote != null } -> when {
                votesR > votesA && votesR > votesB -> null
                votesA > votesB -> battle.mcAId
                votesB > votesA -> battle.mcBId
                else -> null
            }
            ofReplica.any { it.scoreA != null } -> when {
                sumA > sumB -> battle.mcAId
                sumB > sumA -> battle.mcBId
                else -> null
            }
            else -> null
        }
        return ReplicaTally(
            replicaN = replicaN,
            votesA = votesA,
            votesB = votesB,
            votesReplica = votesR,
            sumA = sumA,
            sumB = sumB,
            lockedCount = ofReplica.size,
            winnerMcId = winner,
        )
    }

    fun outcome(
        tournament: Tournament,
        battle: Battle,
        scores: List<Score>,
        judgeIds: List<String>,
    ): BattleOutcome {
        val tallies = (1..tournament.replicaCount).map { tallyReplica(battle, scores, it) }
        var winsA = 0
        var winsB = 0
        when (tournament.scoringMode) {
            ScoringMode.GANADOR_DIRECTO -> {
                for (t in tallies) {
                    when (t.winnerMcId) {
                        battle.mcAId -> winsA++
                        battle.mcBId -> winsB++
                    }
                }
            }
            ScoringMode.NUMERICO -> {
                // Replica "wins" are informational; the battle winner is the grand total.
                for (t in tallies) {
                    when (t.winnerMcId) {
                        battle.mcAId -> winsA++
                        battle.mcBId -> winsB++
                    }
                }
            }
        }

        val allLocked = judgeIds.isNotEmpty() && judgeIds.all { jid ->
            (1..tournament.replicaCount).all { n -> scores.any { it.judgeId == jid && it.replicaN == n } }
        }

        if (!allLocked) {
            return BattleOutcome(null, false, null, winsA, winsB, tallies)
        }

        val suggested: String?
        val tie: Boolean
        if (tournament.scoringMode == ScoringMode.NUMERICO) {
            val totalA = tallies.sumOf { it.sumA }
            val totalB = tallies.sumOf { it.sumB }
            suggested = when {
                totalA > totalB -> battle.mcAId
                totalB > totalA -> battle.mcBId
                else -> null
            }
            tie = suggested == null
        } else {
            suggested = when {
                winsA > winsB -> battle.mcAId
                winsB > winsA -> battle.mcBId
                else -> null
            }
            tie = suggested == null
        }

        val implied = impliedJudgeWinners(tournament, battle, scores, judgeIds)
        val decision = when {
            tie -> DecisionType.DESEMPATE_ORGANIZADOR
            implied.size >= 2 && implied.values.toSet().size == 1 -> DecisionType.UNANIME
            else -> DecisionType.SPLIT
        }
        return BattleOutcome(suggested, tie, decision, winsA, winsB, tallies)
    }

    private fun impliedJudgeWinners(
        tournament: Tournament,
        battle: Battle,
        scores: List<Score>,
        judgeIds: List<String>,
    ): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (jid in judgeIds) {
            val mine = scores.filter { it.judgeId == jid }
            val winner = if (tournament.scoringMode == ScoringMode.NUMERICO) {
                val a = mine.sumOf { it.scoreA ?: 0.0 }
                val b = mine.sumOf { it.scoreB ?: 0.0 }
                when {
                    a > b -> battle.mcAId
                    b > a -> battle.mcBId
                    else -> null
                }
            } else {
                var a = 0
                var b = 0
                mine.forEach {
                    when (it.vote) {
                        DirectVote.A -> a++
                        DirectVote.B -> b++
                        else -> {}
                    }
                }
                when {
                    a > b -> battle.mcAId
                    b > a -> battle.mcBId
                    else -> null
                }
            }
            if (winner != null) out[jid] = winner
        }
        return out
    }
}
