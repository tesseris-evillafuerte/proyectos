package pe.tesseris.apptorneo.server

import pe.tesseris.apptorneo.server.logic.ApiException
import pe.tesseris.apptorneo.server.logic.AppService
import pe.tesseris.apptorneo.server.logic.BracketEngine
import pe.tesseris.apptorneo.server.logic.JudgingEngine
import pe.tesseris.apptorneo.server.logic.Phones
import pe.tesseris.apptorneo.server.models.Battle
import pe.tesseris.apptorneo.server.models.CreateTournamentIn
import pe.tesseris.apptorneo.server.models.DirectVote
import pe.tesseris.apptorneo.server.models.JoinIn
import pe.tesseris.apptorneo.server.models.Participant
import pe.tesseris.apptorneo.server.models.ParticipantIn
import pe.tesseris.apptorneo.server.models.PhaseType
import pe.tesseris.apptorneo.server.models.Score
import pe.tesseris.apptorneo.server.models.ScoreIn
import pe.tesseris.apptorneo.server.models.ScoringMode
import pe.tesseris.apptorneo.server.store.Store
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhonesTest {
    @Test
    fun normalizaCelularPeruano() {
        assertEquals("+51987654321", Phones.normalize("987654321"))
        assertEquals("+51987654321", Phones.normalize("51 987 654 321"))
        assertEquals("+51987654321", Phones.normalize("+51 987 654 321"))
    }
}

class BracketTest {
    @Test
    fun treceEnOctavosDaTresByes() {
        val players = (1..13).map {
            Participant("p$it", "tn", "MC $it", createdAt = 0)
        }
        val g = BracketEngine.generate("tn", PhaseType.OCTAVOS, 16, players, Random(1), now = 1)
        val first = g.phases.first()
        val firstBattles = g.battles.filter { it.phaseId == first.id }
        val byes = firstBattles.count { it.decisionType?.name == "WALKOVER" }
        assertEquals(3, byes)
        assertEquals(8, firstBattles.size)
    }

    @Test
    fun cuartosConOchoArmaCuatroBatallas() {
        val players = (1..8).map { Participant("p$it", "tn", "MC $it", createdAt = 0) }
        val g = BracketEngine.generate("tn", PhaseType.CUARTOS, 8, players, Random(2), now = 1)
        assertEquals(listOf(PhaseType.CUARTOS, PhaseType.SEMIS, PhaseType.FINAL), g.phases.map { it.type })
        val cuartos = g.battles.filter { it.phaseId == g.phases[0].id }
        assertEquals(4, cuartos.size)
        assertTrue(cuartos.all { it.mcAId != null && it.mcBId != null })
        assertTrue(cuartos.none { it.decisionType != null })
    }
}

class JudgingTest {
    private val battle = Battle(id = "b", tournamentId = "t", phaseId = "p", slot = 0, mcAId = "a", mcBId = "b")

    @Test
    fun ultimaReplicaNoAceptaVotoExtra() {
        val t = fakeTournament(ScoringMode.GANADOR_DIRECTO, 3)
        val ex = assertFailsWith<ApiException> {
            JudgingEngine.validateScore(t, 3, null, null, DirectVote.REPLICA)
        }
        assertEquals("no_extra_last", ex.code)
    }

    @Test
    fun replicaAnteriorSiAceptaExtra() {
        val t = fakeTournament(ScoringMode.GANADOR_DIRECTO, 3)
        JudgingEngine.validateScore(t, 1, null, null, DirectVote.REPLICA)
    }

    @Test
    fun numericoEmpatePideDesempate() {
        val t = fakeTournament(ScoringMode.NUMERICO, 2)
        val scores = listOf(
            Score("1", "b", "j1", 1, 8.0, 8.0, lockedAt = 1),
            Score("2", "b", "j1", 2, 7.0, 7.0, lockedAt = 1),
            Score("3", "b", "j2", 1, 6.0, 6.0, lockedAt = 1),
            Score("4", "b", "j2", 2, 5.0, 5.0, lockedAt = 1),
            Score("5", "b", "j3", 1, 9.0, 9.0, lockedAt = 1),
            Score("6", "b", "j3", 2, 4.0, 4.0, lockedAt = 1),
        )
        val out = JudgingEngine.outcome(t, battle, scores, listOf("j1", "j2", "j3"))
        assertTrue(out.needsOrganizerTiebreak)
        assertNull(out.suggestedWinnerId)
    }
}

class FlowTest {
    private fun service(): AppService {
        val dir = Files.createTempDirectory("torneo-test")
        return AppService(Store(dir.resolve("store.json")))
    }

    @Test
    fun organizadorCreaPublicaInscribeYJuezEntraConPin() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val auth = svc.verifyOtp("999111222", otp.demoOtp)
        val created = svc.createTournament(
            svc.session(auth.token),
            CreateTournamentIn(
                name = "Punto Final",
                venue = "Callao",
                dateIso = "2026-12-20",
                scoringMode = ScoringMode.GANADOR_DIRECTO,
                replicaCount = 2,
                judgeCount = 3,
                initialPhase = PhaseType.CUARTOS,
                bracketSize = 8,
            ),
        )
        assertEquals("BORRADOR", created.status.name)
        val published = svc.publish(svc.session(auth.token), created.id)
        assertEquals("INSCRIPCION", published.status.name)
        assertNotNull(published.pinDemo)
        listOf("Aczino", "Chuty", "Skone", "Rapder", "Jaze", "Stick", "Nekroos", "Jota").forEach {
            svc.addParticipant(svc.session(auth.token), created.id, ParticipantIn(it))
        }
        val dup = svc.addParticipant(svc.session(auth.token), created.id, ParticipantIn("aczino"))
        assertNotNull(dup.second)
        val join = svc.joinJudge(JoinIn(published.organizerPhone, published.pinDemo!!, "Cesar"))
        assertEquals("JUEZ", join.role.name)
        assertFailsWith<ApiException> {
            svc.createTournament(
                svc.session(join.token),
                CreateTournamentIn("x", "y", "2026-01-01", ScoringMode.NUMERICO, 2, 3, PhaseType.FINAL, 8),
            )
        }
    }

    @Test
    fun batallaNumericaYConfirmacion() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val org = svc.verifyOtp("999111222", otp.demoOtp)
        val s = svc.session(org.token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "Batalla test", "Lima", "2026-12-20",
                ScoringMode.NUMERICO, 1, 3, PhaseType.FINAL, 8,
            ),
        )
        svc.publish(s, t.id)
        svc.addParticipant(s, t.id, ParticipantIn("MC A"))
        svc.addParticipant(s, t.id, ParticipantIn("MC B"))
        val pin = svc.getTournament(s, t.id).pinDemo!!
        val j1 = svc.joinJudge(JoinIn(t.organizerPhone, pin, "J1"))
        val j2 = svc.joinJudge(JoinIn(t.organizerPhone, pin, "J2"))
        val j3 = svc.joinJudge(JoinIn(t.organizerPhone, pin, "J3"))
        svc.closeInscription(s, t.id, seed = 7)
        svc.startTournament(s, t.id)
        val br = svc.bracket(s, t.id)
        val battle = br.battles.first { it.battle.mcAId != null && it.battle.mcBId != null && it.battle.status.name == "PENDIENTE" }
        svc.openBattle(s, battle.battle.id)
        svc.submitScore(svc.session(j1.token), battle.battle.id, ScoreIn(1, scoreA = 8.0, scoreB = 6.0))
        svc.submitScore(svc.session(j2.token), battle.battle.id, ScoreIn(1, scoreA = 7.0, scoreB = 7.5))
        svc.submitScore(svc.session(j3.token), battle.battle.id, ScoreIn(1, scoreA = 9.0, scoreB = 5.0))
        val closed = svc.confirmWinner(s, battle.battle.id, pe.tesseris.apptorneo.server.models.ConfirmWinnerIn())
        assertEquals("CERRADA", closed.battle.status.name)
        assertEquals(battle.mcA?.id, closed.battle.winnerId)
    }
}

private fun fakeTournament(mode: ScoringMode, replicas: Int) = pe.tesseris.apptorneo.server.models.Tournament(
    id = "t",
    organizerId = "o",
    organizerPhone = "+51999111222",
    pinHash = "h",
    pinSalt = "s",
    pinPlainDemo = "1234",
    name = "x",
    venue = "y",
    dateIso = "2026-01-01",
    status = pe.tesseris.apptorneo.server.models.TournamentStatus.EN_CURSO,
    scoringMode = mode,
    replicaCount = replicas,
    judgeCount = 3,
    initialPhase = PhaseType.FINAL,
    bracketSize = 8,
    createdAt = 0,
    updatedAt = 0,
)
