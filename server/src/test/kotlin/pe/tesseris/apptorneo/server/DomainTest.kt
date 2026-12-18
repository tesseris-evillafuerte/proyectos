package pe.tesseris.apptorneo.server

import pe.tesseris.apptorneo.server.logic.ApiException
import pe.tesseris.apptorneo.server.logic.AppService
import pe.tesseris.apptorneo.server.logic.BracketEngine
import pe.tesseris.apptorneo.server.logic.FilterEngine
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
import pe.tesseris.apptorneo.server.models.FilterAdvanceMode
import pe.tesseris.apptorneo.server.models.FormFilterGroupsIn
import pe.tesseris.apptorneo.server.store.PhotoStore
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
    fun treceEnOctavosDaGruposDeDos() {
        val players = (1..13).map {
            Participant("p$it", "tn", "MC $it", createdAt = 0)
        }
        val g = BracketEngine.generate("tn", PhaseType.OCTAVOS, 16, players, Random(1), now = 1)
        val first = g.phases.first()
        val firstBattles = g.battles.filter { it.phaseId == first.id }
        val byes = firstBattles.count { it.decisionType?.name == "WALKOVER" }
        assertEquals(1, byes)
        assertEquals(7, firstBattles.size)
        assertTrue(firstBattles.all { it.isFilterGroup })
    }

    @Test
    fun cuartosConOchoArmaCuatroGrupos() {
        val players = (1..8).map { Participant("p$it", "tn", "MC $it", createdAt = 0) }
        val g = BracketEngine.generate("tn", PhaseType.CUARTOS, 8, players, Random(2), now = 1)
        assertEquals(listOf(PhaseType.CUARTOS, PhaseType.SEMIS, PhaseType.FINAL), g.phases.map { it.type })
        val cuartos = g.battles.filter { it.phaseId == g.phases[0].id }
        assertEquals(4, cuartos.size)
        assertTrue(cuartos.all { it.mcIds.size == 2 })
        assertTrue(cuartos.none { it.decisionType != null })
    }

    @Test
    fun filtrosEnGruposDeTres() {
        val players = (1..9).map { Participant("p$it", "tn", "MC $it", createdAt = 0) }
        val g = BracketEngine.generate("tn", PhaseType.FILTROS, 8, players, Random(3), now = 1, filterGroupSize = 3)
        val filtros = g.battles.filter { it.isFilterGroup }
        assertEquals(3, filtros.size)
        assertTrue(filtros.all { it.mcIds.size == 3 })
        assertEquals(PhaseType.FILTROS, g.phases.first().type)
    }

    @Test
    fun restoDeUnoEsBye() {
        val chunks = FilterEngine.chunkGroups((1..7).map { "p$it" }, 3)
        assertEquals(3, chunks.size)
        assertEquals(1, chunks.last().size)
    }

    @Test
    fun filtrosDeCuatroPasanDos() {
        val players = (1..8).map { Participant("p$it", "tn", "MC $it", createdAt = 0) }
        val configs = listOf(
            pe.tesseris.apptorneo.server.models.PhaseConfig(PhaseType.FILTROS, true, 4, 2, 1, pe.tesseris.apptorneo.server.models.SelectionType.PUNTAJE),
            pe.tesseris.apptorneo.server.models.PhaseConfig(PhaseType.CUARTOS, true, 2, 1, 1, pe.tesseris.apptorneo.server.models.SelectionType.SELECCION_DIRECTA),
        )
        val g = BracketEngine.generate("tn", configs, players, Random(4), now = 1)
        val grupos = g.battles.filter { it.phaseId == g.phases.first().id }
        assertEquals(2, grupos.size)
        assertTrue(grupos.all { it.mcIds.size == 4 })
        assertEquals(4, g.phases.first().groupSize)
        assertEquals(2, g.phases.first().advanceCount)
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
        return AppService(Store(dir.resolve("store.json")), photos = PhotoStore(dir.resolve("photos")))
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
        val segundo = svc.createTournament(
            svc.session(auth.token),
            CreateTournamentIn(
                name = "Otro", venue = "Lima", dateIso = "2026-12-21",
                scoringMode = ScoringMode.NUMERICO, replicaCount = 2, judgeCount = 1,
                initialPhase = PhaseType.CUARTOS, bracketSize = 8, pin = "9999",
            ),
        )
        svc.publish(svc.session(auth.token), segundo.id)
        val joinViejo = svc.joinJudge(JoinIn(published.organizerPhone, published.pinDemo!!, "Ana"))
        assertEquals("JUEZ", joinViejo.role.name)
        assertFailsWith<ApiException> {
            svc.createTournament(
                svc.session(join.token),
                CreateTournamentIn("x", "y", "2026-01-01", ScoringMode.NUMERICO, 2, 3, PhaseType.FINAL, 8),
            )
        }
        val list = svc.listTournaments(svc.session(auth.token))
        assertEquals(listOf("Otro", "Punto Final"), list.map { it.name })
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

    @Test
    fun fotoOpcionalEnMesa() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn("Fotos", "Lima", "2026-12-20", ScoringMode.NUMERICO, 2, 3, PhaseType.CUARTOS, 8),
        )
        svc.publish(s, t.id)
        val sin = svc.addParticipant(s, t.id, ParticipantIn("Sin foto"))
        assertNull(sin.first.photoUrl)
        val jpeg = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
        val con = svc.addParticipant(s, t.id, ParticipantIn("Con foto", photoBase64 = jpeg))
        assertNotNull(con.first.photoUrl)
        assertTrue(svc.photoBytes(con.first.id).isNotEmpty())
    }

    @Test
    fun filtrosPuntajeArmaRanking() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "Filtros puntaje", "Callao", "2026-12-20",                 ScoringMode.NUMERICO, 1, 1,
                PhaseType.FILTROS, 8,
                filterGroupSize = 2,
                filterAdvanceMode = FilterAdvanceMode.PUNTAJE,
                filterPassCount = 1,
            ),
        )
        svc.publish(s, t.id)
        listOf("A1", "A2", "B1", "B2").forEach { svc.addParticipant(s, t.id, ParticipantIn(it)) }
        val pin = svc.getTournament(s, t.id).pinDemo!!
        val j1 = svc.joinJudge(JoinIn(t.organizerPhone, pin, "J1"))
        assertTrue(svc.bracket(s, t.id).battles.none { it.isFilterGroup })
        svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 1)
        svc.closeFilters(s, t.id)
        svc.startTournament(s, t.id)
        val groups = svc.bracket(s, t.id).battles.filter { it.isFilterGroup && it.battle.status.name == "PENDIENTE" }
        assertEquals(2, groups.size)
        groups.forEach { g ->
            val ids = g.mcs.map { it.id }
            svc.openBattle(s, g.battle.id)
            svc.submitScore(
                svc.session(j1.token),
                g.battle.id,
                ScoreIn(1, scoresByMc = ids.associateWith { id -> if (id == ids.first()) 9.0 else 3.0 }),
            )
            svc.confirmWinner(s, g.battle.id, pe.tesseris.apptorneo.server.models.ConfirmWinnerIn())
        }
        val br = svc.bracket(s, t.id)
        assertTrue(br.filterRanking.any { it.advances })
        val next = br.battles.filter { it.phase.type.name != "FILTROS" }
        assertTrue(next.any { it.mcs.size >= 2 })
    }

    @Test
    fun filtrosDecisionPorGrupo() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "Filtros decision", "Callao", "2026-12-20",                 ScoringMode.GANADOR_DIRECTO, 1, 1,
                PhaseType.FILTROS, 8,
                filterGroupSize = 3,
                filterAdvanceMode = FilterAdvanceMode.DECISION_POR_FILTRO,
                filterPassCount = 1,
            ),
        )
        svc.publish(s, t.id)
        listOf("Uno", "Dos", "Tres", "Cuatro", "Cinco", "Seis").forEach { svc.addParticipant(s, t.id, ParticipantIn(it)) }
        val pin = svc.getTournament(s, t.id).pinDemo!!
        val j1 = svc.joinJudge(JoinIn(t.organizerPhone, pin, "J1"))
        assertTrue(svc.bracket(s, t.id).battles.none { it.isFilterGroup })
        svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 2)
        svc.closeFilters(s, t.id)
        svc.startTournament(s, t.id)
        val groups = svc.bracket(s, t.id).battles.filter { it.isFilterGroup && it.battle.status.name == "PENDIENTE" }
        assertEquals(2, groups.size)
        assertTrue(groups.all { it.mcs.size == 3 })
        groups.forEach { g ->
            val pass = g.mcs.first().id
            svc.openBattle(s, g.battle.id)
            svc.submitScore(svc.session(j1.token), g.battle.id, ScoreIn(1, passIds = listOf(pass)))
            val closed = svc.confirmWinner(s, g.battle.id, pe.tesseris.apptorneo.server.models.ConfirmWinnerIn())
            assertEquals(listOf(pass), closed.battle.passedIds)
        }
        val br = svc.bracket(s, t.id)
        val live = br.battles.filter { it.phase.type.name != "FILTROS" && it.mcs.size == 2 && it.battle.status.name == "PENDIENTE" }
        assertTrue(live.isNotEmpty(), "Los que pasan del filtro deben verse en la siguiente fase")
    }

    @Test
    fun chocolatearArmaGruposDelTamanoConfigurado() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "Chocolatear", "Lima", "2026-12-20",
                ScoringMode.NUMERICO, 1, 1, PhaseType.FILTROS, 8,
                filterGroupSize = 3,
                filterAdvanceMode = FilterAdvanceMode.PUNTAJE,
                filterPassCount = 1,
            ),
        )
        svc.publish(s, t.id)
        listOf("Uno", "Dos", "Tres", "Cuatro", "Cinco", "Seis", "Siete").forEach {
            svc.addParticipant(s, t.id, ParticipantIn(it))
        }
        val br = svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 4)
        val groups = br.battles.filter { it.isFilterGroup }
        assertEquals(3, groups.size)
        assertEquals(listOf(3, 3, 1), groups.map { it.mcs.size })
        assertEquals("WALKOVER", groups.last().battle.decisionType?.name)
        val again = svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 9)
        val againGroups = again.battles.filter { it.isFilterGroup }
        assertEquals(3, againGroups.size)
        assertTrue(againGroups.map { it.battle.id } != groups.map { it.battle.id })
    }

    @Test
    fun escogePorNumeroRespetaLosGruposEnviados() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "Escoge", "Lima", "2026-12-20",
                ScoringMode.NUMERICO, 1, 1, PhaseType.FILTROS, 8,
                filterGroupSize = 2,
                filterAdvanceMode = FilterAdvanceMode.PUNTAJE,
                filterPassCount = 1,
            ),
        )
        svc.publish(s, t.id)
        val ids = listOf("MC A", "MC B", "MC C", "MC D").map { svc.addParticipant(s, t.id, ParticipantIn(it)).first.id }
        val br = svc.formFilterGroups(
            s,
            t.id,
            FormFilterGroupsIn("ESCOGE_POR_NUMERO", listOf(listOf(ids[0], ids[2]), listOf(ids[1], ids[3]))),
        )
        val groups = br.battles.filter { it.isFilterGroup }
        assertEquals(listOf(ids[0], ids[2]), groups[0].mcs.map { it.id })
        assertEquals(listOf(ids[1], ids[3]), groups[1].mcs.map { it.id })
    }

    @Test
    fun retaOMuereRechazaSiFaltaUnMc() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "Reta", "Lima", "2026-12-20",
                ScoringMode.NUMERICO, 1, 1, PhaseType.FILTROS, 8,
                filterGroupSize = 2,
                filterAdvanceMode = FilterAdvanceMode.PUNTAJE,
                filterPassCount = 1,
            ),
        )
        svc.publish(s, t.id)
        val ids = listOf("MC A", "MC B", "MC C", "MC D").map { svc.addParticipant(s, t.id, ParticipantIn(it)).first.id }
        val ex = assertFailsWith<ApiException> {
            svc.formFilterGroups(
                s,
                t.id,
                FormFilterGroupsIn("RETA_O_MUERE", listOf(listOf(ids[0], ids[1]))),
            )
        }
        assertEquals("bad_set", ex.code)
    }

    @Test
    fun cerrarFiltrosTrabaElArmado() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "Cerrar filtros", "Lima", "2026-12-20",
                ScoringMode.NUMERICO, 1, 1, PhaseType.FILTROS, 8,
                filterGroupSize = 2,
                filterAdvanceMode = FilterAdvanceMode.PUNTAJE,
                filterPassCount = 1,
            ),
        )
        svc.publish(s, t.id)
        listOf("MC A", "MC B", "MC C", "MC D").forEach { svc.addParticipant(s, t.id, ParticipantIn(it)) }
        svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 3)
        svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 8)
        val locked = svc.closeFilters(s, t.id)
        assertTrue(locked.tournament.filtersLocked)
        val ex = assertFailsWith<ApiException> {
            svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 1)
        }
        assertEquals("filters_locked", ex.code)
    }

    @Test
    fun sePuedeInscribirHastaCerrarFiltros() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "Inscribe tarde", "Lima", "2026-12-20",
                ScoringMode.NUMERICO, 1, 1, PhaseType.FILTROS, 8,
                filterGroupSize = 2,
                filterAdvanceMode = FilterAdvanceMode.PUNTAJE,
                filterPassCount = 1,
            ),
        )
        svc.publish(s, t.id)
        listOf("MC A", "MC B", "MC C", "MC D").forEach { svc.addParticipant(s, t.id, ParticipantIn(it)) }
        svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 1)
        svc.addParticipant(s, t.id, ParticipantIn("MC Extra"))
        val br = svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 2)
        assertEquals(5, br.participants.size)
        svc.closeFilters(s, t.id)
        val ex = assertFailsWith<ApiException> {
            svc.addParticipant(s, t.id, ParticipantIn("MC Tarde"))
        }
        assertEquals("not_inscription", ex.code)
        val closed = assertFailsWith<ApiException> { svc.closeInscription(s, t.id) }
        assertEquals("not_inscription", closed.code)
    }

    @Test
    fun mcsNuevosEntranAlGrupoDeFiltros() {
        val svc = service()
        val otp = svc.requestOtp("999111222", "Eduardo")
        val s = svc.session(svc.verifyOtp("999111222", otp.demoOtp).token)
        val t = svc.createTournament(
            s,
            CreateTournamentIn(
                "MCs tarde", "Lima", "2026-12-20",
                ScoringMode.NUMERICO, 1, 1, PhaseType.FILTROS, 8,
                filterGroupSize = 4,
                filterAdvanceMode = FilterAdvanceMode.PUNTAJE,
                filterPassCount = 1,
            ),
        )
        svc.publish(s, t.id)
        listOf("MC A", "MC B", "MC C", "MC D", "MC E", "MC F").forEach {
            svc.addParticipant(s, t.id, ParticipantIn(it))
        }
        svc.formFilterGroups(s, t.id, FormFilterGroupsIn("CHOCOLATEAR"), seed = 1)
        val extra1 = svc.addParticipant(s, t.id, ParticipantIn("MC Extra 1")).first
        val extra2 = svc.addParticipant(s, t.id, ParticipantIn("MC Extra 2")).first
        val br = svc.bracket(s, t.id)
        val grouped = br.battles.filter { it.phase.type == PhaseType.FILTROS }.flatMap { it.mcs.map { mc -> mc.id } }
        assertEquals(8, grouped.size)
        assertTrue(extra1.id in grouped)
        assertTrue(extra2.id in grouped)
        assertEquals(2, br.battles.count { it.phase.type == PhaseType.FILTROS })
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
