package pe.tesseris.apptorneo.server.logic

import pe.tesseris.apptorneo.server.models.AuthOut
import pe.tesseris.apptorneo.server.models.Battle
import pe.tesseris.apptorneo.server.models.BattleStatus
import pe.tesseris.apptorneo.server.models.BattleView
import pe.tesseris.apptorneo.server.models.BracketView
import pe.tesseris.apptorneo.server.models.ClockState
import pe.tesseris.apptorneo.server.models.ConfirmWinnerIn
import pe.tesseris.apptorneo.server.models.CreateTournamentIn
import pe.tesseris.apptorneo.server.models.DuplicateWarning
import pe.tesseris.apptorneo.server.models.JoinIn
import pe.tesseris.apptorneo.server.models.JudgeSession
import pe.tesseris.apptorneo.server.models.MeOut
import pe.tesseris.apptorneo.server.models.Organizer
import pe.tesseris.apptorneo.server.models.OtpChallenge
import pe.tesseris.apptorneo.server.models.Participant
import pe.tesseris.apptorneo.server.models.ParticipantIn
import pe.tesseris.apptorneo.server.models.ParticipantStatus
import pe.tesseris.apptorneo.server.models.PatchTournamentIn
import pe.tesseris.apptorneo.server.models.PinOut
import pe.tesseris.apptorneo.server.models.RequestOtpOut
import pe.tesseris.apptorneo.server.models.Role
import pe.tesseris.apptorneo.server.models.Score
import pe.tesseris.apptorneo.server.models.ScoreIn
import pe.tesseris.apptorneo.server.models.Session
import pe.tesseris.apptorneo.server.models.Tournament
import pe.tesseris.apptorneo.server.models.TournamentPublic
import pe.tesseris.apptorneo.server.models.TournamentStatus
import pe.tesseris.apptorneo.server.models.toPublic
import pe.tesseris.apptorneo.server.realtime.Hub
import pe.tesseris.apptorneo.server.store.MutableAppState
import pe.tesseris.apptorneo.server.store.Store
import java.security.SecureRandom
import kotlin.random.Random

class AppService(private val store: Store, val hub: Hub = Hub()) {
    private val rng = SecureRandom()

    fun requestOtp(phoneRaw: String, name: String): RequestOtpOut {
        val phone = Phones.normalize(phoneRaw)
        val otp = (100000 + rng.nextInt(900000)).toString()
        val now = System.currentTimeMillis()
        store.write {
            otps.removeAll { it.phoneE164 == phone }
            otps += OtpChallenge(phone, otp, name.trim(), now + 10 * 60_000)
        }
        return RequestOtpOut(true, phone, otp, 600)
    }

    fun verifyOtp(phoneRaw: String, otp: String): AuthOut {
        val phone = Phones.normalize(phoneRaw)
        val now = System.currentTimeMillis()
        return store.write {
            val challenge = otps.firstOrNull { it.phoneE164 == phone }
                ?: throw ApiException(401, "Pide un código primero.", "no_otp")
            if (challenge.expiresAt < now) throw ApiException(401, "El código ya venció. Pide otro.", "otp_expired")
            if (challenge.otp != otp.trim()) throw ApiException(401, "Código incorrecto.", "bad_otp")
            otps.removeAll { it.phoneE164 == phone }
            val existing = organizers.firstOrNull { it.phoneE164 == phone }
            val organizer = existing ?: Organizer(
                id = Ids.new("org"),
                phoneE164 = phone,
                name = challenge.nameHint.ifBlank { "Organizador ${phone.takeLast(4)}" },
                createdAt = now,
            ).also { organizers += it }
            if (existing != null && challenge.nameHint.isNotBlank() && existing.name != challenge.nameHint) {
                replaceOrganizer(existing.copy(name = challenge.nameHint))
            }
            val session = Session(
                token = Ids.new("tok") + Ids.new(),
                role = Role.ORGANIZADOR,
                organizerId = organizer.id,
                createdAt = now,
            )
            sessions += session
            AuthOut(session.token, Role.ORGANIZADOR, organizer = organizers.first { it.id == organizer.id })
        }
    }

    fun session(token: String?): Session {
        if (token.isNullOrBlank()) throw ApiException(401, "Falta la sesión.", "no_auth")
        return store.read { sessions.firstOrNull { it.token == token } }
            ?: throw ApiException(401, "Sesión inválida o vencida.", "bad_auth")
    }

    fun me(session: Session): MeOut = store.read {
        when (session.role) {
            Role.ORGANIZADOR -> {
                val org = organizers.first { it.id == session.organizerId }
                MeOut(Role.ORGANIZADOR, organizer = org)
            }
            Role.JUEZ -> {
                val judge = judges.first { it.id == session.judgeSessionId }
                val t = tournaments.first { it.id == judge.tournamentId }
                MeOut(Role.JUEZ, judge = judge, tournament = t.toPublic(countParticipants(t.id), countJudges(t.id), false))
            }
        }
    }

    fun joinJudge(body: JoinIn): AuthOut {
        val phone = Phones.normalize(body.organizerPhone)
        Pins.validatePlain(body.pin)
        val alias = body.alias.trim().ifBlank { "Juez" }
        val now = System.currentTimeMillis()
        return store.write {
            val active = tournaments.filter {
                it.organizerPhone == phone &&
                    it.status != TournamentStatus.BORRADOR &&
                    it.status != TournamentStatus.CERRADO
            }
            if (active.isEmpty()) {
                throw ApiException(404, "No hay un torneo activo para ese número. Revisa el celular o que el organizador ya haya publicado.", "no_tournament")
            }
            val t = active.maxBy { it.updatedAt }
            if (!Pins.matches(body.pin, t.pinSalt, t.pinHash)) {
                throw ApiException(401, "PIN incorrecto.", "bad_pin")
            }
            val judge = JudgeSession(id = Ids.new("jz"), tournamentId = t.id, alias = alias, joinedAt = now)
            judges += judge
            val session = Session(
                token = Ids.new("tok") + Ids.new(),
                role = Role.JUEZ,
                judgeSessionId = judge.id,
                tournamentId = t.id,
                createdAt = now,
            )
            sessions += session
            hub.broadcast(t.id, "judge_joined", null)
            AuthOut(session.token, Role.JUEZ, judge = judge)
        }
    }

    fun listTournaments(session: Session): List<TournamentPublic> {
        requireOrganizer(session)
        return store.read {
            tournaments.filter { it.organizerId == session.organizerId }
                .sortedByDescending { it.updatedAt }
                .map { it.toPublic(countParticipants(it.id), countJudges(it.id), includePin = true) }
        }
    }

    fun getTournament(session: Session, id: String): TournamentPublic {
        val t = visibleTournament(session, id)
        return store.read {
            t.toPublic(countParticipants(t.id), countJudges(t.id), includePin = session.role == Role.ORGANIZADOR)
        }
    }

    fun createTournament(session: Session, body: CreateTournamentIn): TournamentPublic {
        val org = requireOrganizer(session)
        validateCreate(body)
        val pin = body.pin?.trim()?.ifBlank { null } ?: Pins.generate(4)
        Pins.validatePlain(pin)
        val salt = Pins.salt()
        val now = System.currentTimeMillis()
        val t = Tournament(
            id = Ids.new("tn"),
            organizerId = org.id,
            organizerPhone = org.phoneE164,
            pinHash = Pins.hash(pin, salt),
            pinSalt = salt,
            pinPlainDemo = pin,
            name = body.name.trim(),
            venue = body.venue.trim(),
            dateIso = body.dateIso.trim(),
            status = TournamentStatus.BORRADOR,
            scoringMode = body.scoringMode,
            replicaCount = body.replicaCount,
            judgeCount = body.judgeCount,
            initialPhase = body.initialPhase,
            bracketSize = body.bracketSize,
            createdAt = now,
            updatedAt = now,
        )
        store.write { tournaments += t }
        return t.toPublic(0, 0, true)
    }

    fun patchTournament(session: Session, id: String, body: PatchTournamentIn): TournamentPublic {
        requireOrganizerOwner(session, id)
        return store.write {
            val t = tournaments.first { it.id == id }
            if (t.status != TournamentStatus.BORRADOR) {
                throw ApiException(409, "Solo se edita un torneo en borrador. Publícalo de nuevo no se puede: crea otro o sigue el flujo.", "not_draft")
            }
            val updated = t.copy(
                name = body.name?.trim() ?: t.name,
                venue = body.venue?.trim() ?: t.venue,
                dateIso = body.dateIso?.trim() ?: t.dateIso,
                scoringMode = body.scoringMode ?: t.scoringMode,
                replicaCount = body.replicaCount ?: t.replicaCount,
                judgeCount = body.judgeCount ?: t.judgeCount,
                initialPhase = body.initialPhase ?: t.initialPhase,
                bracketSize = body.bracketSize ?: t.bracketSize,
                updatedAt = System.currentTimeMillis(),
            )
            validateCreate(
                CreateTournamentIn(
                    updated.name, updated.venue, updated.dateIso, updated.scoringMode,
                    updated.replicaCount, updated.judgeCount, updated.initialPhase, updated.bracketSize,
                ),
            )
            replaceTournament(updated)
            updated.toPublic(countParticipants(id), countJudges(id), true)
        }
    }

    fun publish(session: Session, id: String): TournamentPublic {
        requireOrganizerOwner(session, id)
        return store.write {
            val t = tournaments.first { it.id == id }
            if (t.status != TournamentStatus.BORRADOR) {
                throw ApiException(409, "Este torneo ya no está en borrador.", "not_draft")
            }
            val updated = t.copy(status = TournamentStatus.INSCRIPCION, updatedAt = System.currentTimeMillis())
            replaceTournament(updated)
            hub.broadcast(id, "tournament", null)
            updated.toPublic(countParticipants(id), countJudges(id), true)
        }
    }

    fun regeneratePin(session: Session, id: String): PinOut {
        requireOrganizerOwner(session, id)
        val pin = Pins.generate(4)
        val salt = Pins.salt()
        store.write {
            val t = tournaments.first { it.id == id }
            replaceTournament(
                t.copy(
                    pinHash = Pins.hash(pin, salt),
                    pinSalt = salt,
                    pinPlainDemo = pin,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
        return PinOut(pin)
    }

    fun addParticipant(session: Session, tournamentId: String, body: ParticipantIn): Pair<Participant, DuplicateWarning?> {
        requireOrganizerOwner(session, tournamentId)
        val name = body.artisticName.trim()
        if (name.length < 2) throw ApiException(400, "El nombre artístico es muy corto.", "bad_name")
        val contact = body.contact?.trim()?.ifBlank { null }
        val contactE164 = contact?.let { Phones.normalize(it) }
        return store.write {
            val t = tournaments.first { it.id == tournamentId }
            if (t.status != TournamentStatus.INSCRIPCION) {
                throw ApiException(409, "La inscripción no está abierta.", "not_inscription")
            }
            val now = System.currentTimeMillis()
            val dup = participants.filter { it.tournamentId == tournamentId }.firstOrNull { p ->
                Names.normalize(p.artisticName) == Names.normalize(name) ||
                    (contactE164 != null && p.contact != null && p.contact == contactE164)
            }
            val p = Participant(
                id = Ids.new("mc"),
                tournamentId = tournamentId,
                artisticName = name,
                contact = contactE164,
                createdAt = now,
            )
            participants += p
            replaceTournament(t.copy(updatedAt = now))
            val warning = dup?.let {
                DuplicateWarning(
                    "Ya hay un inscrito parecido: ${it.artisticName}. Revisa que no sea el mismo MC.",
                    it.id,
                )
            }
            p to warning
        }
    }

    fun listParticipants(session: Session, tournamentId: String): List<Participant> {
        visibleTournament(session, tournamentId)
        return store.read { participants.filter { it.tournamentId == tournamentId }.sortedBy { it.createdAt } }
    }

    fun removeParticipant(session: Session, tournamentId: String, participantId: String) {
        requireOrganizerOwner(session, tournamentId)
        store.write {
            val t = tournaments.first { it.id == tournamentId }
            if (t.status != TournamentStatus.INSCRIPCION) {
                throw ApiException(409, "Ya no se puede borrar inscritos.", "not_inscription")
            }
            participants.removeAll { it.id == participantId && it.tournamentId == tournamentId }
        }
    }

    fun closeInscription(session: Session, tournamentId: String, seed: Int? = null): BracketView {
        requireOrganizerOwner(session, tournamentId)
        store.write {
            val t = tournaments.first { it.id == tournamentId }
            if (t.status != TournamentStatus.INSCRIPCION) {
                throw ApiException(409, "La inscripción no está abierta.", "not_inscription")
            }
            val players = participants.filter { it.tournamentId == tournamentId }
            val rng = if (seed != null) Random(seed) else Random.Default
            val generated = BracketEngine.generate(t.id, t.initialPhase, t.bracketSize, players, rng)
            phases.removeAll { it.tournamentId == tournamentId }
            battles.removeAll { it.tournamentId == tournamentId }
            phases += generated.phases
            battles += generated.battles
            generated.participants.forEach { replaceParticipant(it) }
            BracketEngine.applyWalkoverAdvances(this, tournamentId)
            replaceTournament(
                t.copy(
                    status = TournamentStatus.INSCRIPCION_CERRADA,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            hub.broadcast(tournamentId, "bracket", null)
        }
        return bracket(session, tournamentId)
    }

    fun startTournament(session: Session, tournamentId: String): TournamentPublic {
        requireOrganizerOwner(session, tournamentId)
        return store.write {
            val t = tournaments.first { it.id == tournamentId }
            if (t.status != TournamentStatus.INSCRIPCION_CERRADA && t.status != TournamentStatus.EN_CURSO) {
                throw ApiException(409, "Cierra la inscripción antes de arrancar.", "bad_status")
            }
            val updated = t.copy(status = TournamentStatus.EN_CURSO, updatedAt = System.currentTimeMillis())
            replaceTournament(updated)
            hub.broadcast(tournamentId, "tournament", null)
            updated.toPublic(countParticipants(tournamentId), countJudges(tournamentId), true)
        }
    }

    fun closeTournament(session: Session, tournamentId: String): TournamentPublic {
        requireOrganizerOwner(session, tournamentId)
        return store.write {
            val t = tournaments.first { it.id == tournamentId }
            val updated = t.copy(status = TournamentStatus.CERRADO, updatedAt = System.currentTimeMillis())
            replaceTournament(updated)
            hub.broadcast(tournamentId, "tournament", null)
            updated.toPublic(countParticipants(tournamentId), countJudges(tournamentId), true)
        }
    }

    fun bracket(session: Session, tournamentId: String): BracketView {
        val t = visibleTournament(session, tournamentId)
        return store.read {
            val ph = phases.filter { it.tournamentId == tournamentId }.sortedBy { it.order }
            val ps = participants.filter { it.tournamentId == tournamentId }
            val bs = battles.filter { it.tournamentId == tournamentId }.sortedWith(compareBy({ it.phaseId }, { it.slot }))
            BracketView(
                tournament = t.toPublic(ps.size, countJudges(t.id), session.role == Role.ORGANIZADOR),
                phases = ph,
                battles = bs.map { toBattleView(this, t, it) },
                participants = ps,
            )
        }
    }

    fun battle(session: Session, battleId: String): BattleView {
        val b = store.read { battles.firstOrNull { it.id == battleId } }
            ?: throw ApiException(404, "Batalla no encontrada.", "no_battle")
        visibleTournament(session, b.tournamentId)
        return store.read {
            val t = tournaments.first { it.id == b.tournamentId }
            toBattleView(this, t, battles.first { it.id == battleId })
        }
    }

    fun openBattle(session: Session, battleId: String): BattleView {
        requireOrganizer(session)
        store.write {
            val b = battles.firstOrNull { it.id == battleId } ?: throw ApiException(404, "Batalla no encontrada.", "no_battle")
            requireOrganizerOwner(session, b.tournamentId)
            val t = tournaments.first { it.id == b.tournamentId }
            if (t.status != TournamentStatus.EN_CURSO) {
                throw ApiException(409, "El torneo todavía no está en curso.", "not_live")
            }
            if (b.status != BattleStatus.PENDIENTE) {
                throw ApiException(409, "Esta batalla no está pendiente.", "bad_battle")
            }
            if (b.mcAId == null || b.mcBId == null) {
                throw ApiException(409, "Falta un MC (bye o llave incompleta).", "incomplete")
            }
            val connected = judges.filter { it.tournamentId == t.id }
            if (connected.size < t.judgeCount) {
                throw ApiException(
                    409,
                    "Faltan jueces: ${connected.size}/${t.judgeCount}. Que entren con tu número y el PIN.",
                    "need_judges",
                )
            }
            val open = battles.any { it.tournamentId == t.id && it.status == BattleStatus.ABIERTA }
            if (open) throw ApiException(409, "Ya hay una batalla abierta. Ciérrala primero.", "battle_open")
            val now = System.currentTimeMillis()
            replaceBattle(b.copy(status = BattleStatus.ABIERTA, openedAt = now, currentReplica = 1))
            replaceClock(ClockState(battleId = b.id, replicaN = 1, durationS = 60, remainingS = 60, running = false))
            if (t.status == TournamentStatus.INSCRIPCION_CERRADA) {
                replaceTournament(t.copy(status = TournamentStatus.EN_CURSO, updatedAt = now))
            }
            hub.broadcast(t.id, "battle_opened", b.id)
        }
        return battle(session, battleId)
    }

    fun startClock(session: Session, battleId: String): BattleView {
        requireOrganizer(session)
        store.write {
            val b = liveOrganizerBattle(session, battleId)
            val clock = clocks.firstOrNull { it.battleId == battleId } ?: ClockState(battleId, b.currentReplica)
            val now = System.currentTimeMillis()
            val remaining = if (clock.pausedAt != null) clock.remainingS else clock.durationS
            replaceClock(
                clock.copy(
                    replicaN = b.currentReplica,
                    startedAt = now,
                    pausedAt = null,
                    remainingS = remaining,
                    running = true,
                ),
            )
            hub.broadcast(b.tournamentId, "clock", battleId)
        }
        return battle(session, battleId)
    }

    fun pauseClock(session: Session, battleId: String): BattleView {
        requireOrganizer(session)
        store.write {
            val b = liveOrganizerBattle(session, battleId)
            val clock = clocks.firstOrNull { it.battleId == battleId } ?: return@write
            val now = System.currentTimeMillis()
            val remaining = if (clock.running && clock.startedAt != null) {
                val elapsed = ((now - clock.startedAt) / 1000).toInt()
                (clock.remainingS - elapsed).coerceAtLeast(0)
            } else clock.remainingS
            replaceClock(clock.copy(running = false, pausedAt = now, remainingS = remaining))
            hub.broadcast(b.tournamentId, "clock", battleId)
        }
        return battle(session, battleId)
    }

    fun submitScore(session: Session, battleId: String, body: ScoreIn): BattleView {
        val sess = session
        if (sess.role != Role.JUEZ) throw ApiException(403, "Solo un juez puntúa.", "not_judge")
        store.write {
            val judge = judges.first { it.id == sess.judgeSessionId }
            val b = battles.firstOrNull { it.id == battleId } ?: throw ApiException(404, "Batalla no encontrada.", "no_battle")
            if (judge.tournamentId != b.tournamentId) throw ApiException(403, "Esta batalla no es de tu torneo.", "wrong_tournament")
            val t = tournaments.first { it.id == b.tournamentId }
            if (b.status != BattleStatus.ABIERTA) throw ApiException(409, "La batalla no está abierta.", "not_open")
            if (body.replicaN != b.currentReplica) {
                throw ApiException(409, "Estamos en la réplica ${b.currentReplica}.", "wrong_replica")
            }
            JudgingEngine.validateScore(t, body.replicaN, body.scoreA, body.scoreB, body.vote)
            scores.removeAll { it.battleId == battleId && it.judgeId == judge.id && it.replicaN == body.replicaN }
            scores += Score(
                id = Ids.new("sc"),
                battleId = battleId,
                judgeId = judge.id,
                replicaN = body.replicaN,
                scoreA = body.scoreA,
                scoreB = body.scoreB,
                vote = body.vote,
                lockedAt = System.currentTimeMillis(),
            )
            maybeAdvanceReplica(this, t, b)
            hub.broadcast(t.id, "score", battleId)
        }
        return battle(session, battleId)
    }

    fun confirmWinner(session: Session, battleId: String, body: ConfirmWinnerIn): BattleView {
        requireOrganizer(session)
        store.write {
            val b = liveOrganizerBattle(session, battleId)
            val t = tournaments.first { it.id == b.tournamentId }
            val view = toBattleView(this, t, b)
            val winnerId = when {
                view.needsOrganizerTiebreak -> {
                    val pick = body.winnerId ?: throw ApiException(400, "Empate: elige tú al ganador (queda en el acta).", "need_tiebreak")
                    if (pick != b.mcAId && pick != b.mcBId) throw ApiException(400, "Ganador inválido.", "bad_winner")
                    pick
                }
                body.winnerId != null -> {
                    if (body.winnerId != view.suggestedWinnerId) {
                        throw ApiException(400, "El acta ya tiene ganador por votos. Confirma sin cambiarlo, o anula la batalla.", "locked_winner")
                    }
                    body.winnerId
                }
                view.suggestedWinnerId != null -> view.suggestedWinnerId
                else -> throw ApiException(409, "Todavía faltan votos de los jueces.", "need_votes")
            }
            val now = System.currentTimeMillis()
            val decision = if (view.needsOrganizerTiebreak) {
                pe.tesseris.apptorneo.server.models.DecisionType.DESEMPATE_ORGANIZADOR
            } else view.decisionPreview
            val closed = b.copy(
                status = BattleStatus.CERRADA,
                winnerId = winnerId,
                decisionType = decision,
                closedAt = now,
                replicaWinsA = view.battle.replicaWinsA,
                replicaWinsB = view.battle.replicaWinsB,
            )
            replaceBattle(closed)
            participants.filter { it.id == b.mcAId || it.id == b.mcBId }.forEach { p ->
                if (p.id == winnerId) {
                    val isFinal = phases.first { it.id == b.phaseId }.type == pe.tesseris.apptorneo.server.models.PhaseType.FINAL
                    replaceParticipant(p.copy(status = if (isFinal) ParticipantStatus.CAMPEON else ParticipantStatus.SEED))
                } else {
                    replaceParticipant(p.copy(status = ParticipantStatus.ELIMINADO))
                }
            }
            BracketEngine.advanceWinner(this, closed)
            val isFinal = phases.first { it.id == b.phaseId }.type == pe.tesseris.apptorneo.server.models.PhaseType.FINAL
            if (isFinal) {
                replaceTournament(t.copy(status = TournamentStatus.CERRADO, updatedAt = now))
            }
            hub.broadcast(t.id, "battle_closed", battleId)
        }
        return battle(session, battleId)
    }

    fun annulBattle(session: Session, battleId: String, reason: String): BattleView {
        requireOrganizer(session)
        if (reason.trim().length < 4) throw ApiException(400, "Indica el motivo de la anulación.", "need_reason")
        store.write {
            val b = battles.firstOrNull { it.id == battleId } ?: throw ApiException(404, "Batalla no encontrada.", "no_battle")
            requireOrganizerOwner(session, b.tournamentId)
            if (b.status == BattleStatus.ANULADA) throw ApiException(409, "Ya está anulada.", "already")
            val org = session.organizerId
            replaceBattle(
                b.copy(
                    status = BattleStatus.ANULADA,
                    annulledBy = org,
                    annulReason = reason.trim(),
                    closedAt = System.currentTimeMillis(),
                ),
            )
            hub.broadcast(b.tournamentId, "battle_annulled", battleId)
        }
        return battle(session, battleId)
    }

    fun liveBattleForJudge(session: Session): BattleView? {
        if (session.role != Role.JUEZ) throw ApiException(403, "Solo jueces.", "not_judge")
        return store.read {
            val tid = session.tournamentId ?: return@read null
            val t = tournaments.first { it.id == tid }
            val open = battles.firstOrNull { it.tournamentId == tid && it.status == BattleStatus.ABIERTA }
                ?: return@read null
            toBattleView(this, t, open)
        }
    }

    fun seedDemo(session: Session): TournamentPublic {
        val org = requireOrganizer(session)
        val names = listOf("Aczino", "Chuty", "Skone", "Rapder", "Jaze", "Stick", "Nekroos", "Jota")
        val created = createTournament(
            session,
            CreateTournamentIn(
                name = "Punto Final Callao",
                venue = "Plaza Grau, Callao",
                dateIso = "2026-12-20",
                scoringMode = pe.tesseris.apptorneo.server.models.ScoringMode.GANADOR_DIRECTO,
                replicaCount = 3,
                judgeCount = 3,
                initialPhase = pe.tesseris.apptorneo.server.models.PhaseType.CUARTOS,
                bracketSize = 8,
            ),
        )
        publish(session, created.id)
        names.forEach { addParticipant(session, created.id, ParticipantIn(it, null)) }
        return getTournament(session, created.id)
    }

    private fun maybeAdvanceReplica(state: MutableAppState, t: Tournament, b: Battle) {
        val judgeIds = state.judges.filter { it.tournamentId == t.id }.take(t.judgeCount).map { it.id }
        // All currently connected judges for this replica, capped at judgeCount (first N joined).
        val panel = state.judges.filter { it.tournamentId == t.id }.sortedBy { it.joinedAt }.take(t.judgeCount)
        val panelIds = panel.map { it.id }
        val locked = panelIds.all { jid ->
            state.scores.any { it.battleId == b.id && it.judgeId == jid && it.replicaN == b.currentReplica }
        }
        if (!locked) return
        val tally = JudgingEngine.tallyReplica(b, state.scores.filter { it.battleId == b.id }, b.currentReplica)
        var winsA = b.replicaWinsA
        var winsB = b.replicaWinsB
        when (tally.winnerMcId) {
            b.mcAId -> winsA++
            b.mcBId -> winsB++
        }
        val last = b.currentReplica >= t.replicaCount
        val nextReplica = if (last) b.currentReplica else b.currentReplica + 1
        state.replaceBattle(
            b.copy(
                currentReplica = nextReplica,
                replicaWinsA = winsA,
                replicaWinsB = winsB,
            ),
        )
        if (!last) {
            state.replaceClock(
                ClockState(battleId = b.id, replicaN = nextReplica, durationS = 60, remainingS = 60, running = false),
            )
        }
        hub.broadcast(t.id, "replica_closed", b.id)
    }

    private fun toBattleView(state: pe.tesseris.apptorneo.server.store.MutableAppState, t: Tournament, b: Battle): BattleView {
        val snapshot = state.snapshot()
        return toBattleViewState(snapshot, t, b)
    }

    private fun toBattleView(state: pe.tesseris.apptorneo.server.models.AppState, t: Tournament, b: Battle): BattleView =
        toBattleViewState(state, t, b)

    private fun toBattleViewState(state: pe.tesseris.apptorneo.server.models.AppState, t: Tournament, b: Battle): BattleView {
        val phase = state.phases.first { it.id == b.phaseId }
        val mcA = state.participants.firstOrNull { it.id == b.mcAId }
        val mcB = state.participants.firstOrNull { it.id == b.mcBId }
        val judges = state.judges.filter { it.tournamentId == t.id }.sortedBy { it.joinedAt }
        val panel = judges.take(t.judgeCount)
        val scores = state.scores.filter { it.battleId == b.id }
        val clock = state.clocks.firstOrNull { it.battleId == b.id }?.let { refreshClock(it) }
        val missing = panel.filter { j ->
            scores.none { it.judgeId == j.id && it.replicaN == b.currentReplica }
        }.map { it.id }
        val outcome = JudgingEngine.outcome(t, b, scores, panel.map { it.id })
        val canOpen = t.status == TournamentStatus.EN_CURSO &&
            b.status == BattleStatus.PENDIENTE &&
            b.mcAId != null && b.mcBId != null &&
            judges.size >= t.judgeCount &&
            state.battles.none { it.tournamentId == t.id && it.status == BattleStatus.ABIERTA }
        return BattleView(
            battle = b.copy(replicaWinsA = outcome.replicaWinsA, replicaWinsB = outcome.replicaWinsB),
            phase = phase,
            mcA = mcA,
            mcB = mcB,
            judges = judges,
            scores = scores,
            clock = clock,
            missingJudgeIds = missing,
            replicaTallies = outcome.tallies,
            suggestedWinnerId = outcome.suggestedWinnerId,
            needsOrganizerTiebreak = outcome.needsOrganizerTiebreak,
            canOpen = canOpen,
            decisionPreview = outcome.decision,
            replicaCount = t.replicaCount,
            scoringMode = t.scoringMode,
            tournamentStatus = t.status,
        )
    }

    private fun refreshClock(clock: ClockState): ClockState {
        if (!clock.running || clock.startedAt == null) return clock
        val elapsed = ((System.currentTimeMillis() - clock.startedAt) / 1000).toInt()
        val remaining = (clock.remainingS - elapsed).coerceAtLeast(0)
        return clock.copy(remainingS = remaining, running = remaining > 0 && clock.running)
    }

    private fun MutableAppState.countParticipants(id: String) = participants.count { it.tournamentId == id }
    private fun MutableAppState.countJudges(id: String) = judges.count { it.tournamentId == id }
    private fun pe.tesseris.apptorneo.server.models.AppState.countParticipants(id: String) = participants.count { it.tournamentId == id }
    private fun pe.tesseris.apptorneo.server.models.AppState.countJudges(id: String) = judges.count { it.tournamentId == id }

    private fun requireOrganizer(session: Session): Organizer {
        if (session.role != Role.ORGANIZADOR || session.organizerId == null) {
            throw ApiException(403, "Solo el organizador puede hacer esto.", "not_organizer")
        }
        return store.read { organizers.first { it.id == session.organizerId } }
    }

    private fun requireOrganizerOwner(session: Session, tournamentId: String): Tournament {
        val org = requireOrganizer(session)
        val t = store.read { tournaments.firstOrNull { it.id == tournamentId } }
            ?: throw ApiException(404, "Torneo no encontrado.", "no_tournament")
        if (t.organizerId != org.id) throw ApiException(403, "Este torneo no es tuyo.", "not_owner")
        return t
    }

    private fun visibleTournament(session: Session, tournamentId: String): Tournament {
        val t = store.read { tournaments.firstOrNull { it.id == tournamentId } }
            ?: throw ApiException(404, "Torneo no encontrado.", "no_tournament")
        when (session.role) {
            Role.ORGANIZADOR -> if (t.organizerId != session.organizerId) {
                throw ApiException(403, "Este torneo no es tuyo.", "not_owner")
            }
            Role.JUEZ -> if (session.tournamentId != t.id) {
                throw ApiException(403, "No estás unido a este torneo.", "not_member")
            }
        }
        return t
    }

    private fun MutableAppState.liveOrganizerBattle(session: Session, battleId: String): Battle {
        val b = battles.firstOrNull { it.id == battleId } ?: throw ApiException(404, "Batalla no encontrada.", "no_battle")
        if (b.status != BattleStatus.ABIERTA) throw ApiException(409, "La batalla no está abierta.", "not_open")
        val t = tournaments.first { it.id == b.tournamentId }
        if (t.organizerId != session.organizerId) throw ApiException(403, "Este torneo no es tuyo.", "not_owner")
        return b
    }

    private fun validateCreate(body: CreateTournamentIn) {
        if (body.name.trim().length < 3) throw ApiException(400, "Ponle un nombre al torneo.", "bad_name")
        if (body.venue.trim().isEmpty()) throw ApiException(400, "Falta la sede.", "bad_venue")
        if (body.replicaCount !in 1..6) throw ApiException(400, "Las réplicas van de 1 a 6.", "bad_replicas")
        if (body.judgeCount !in listOf(1, 3, 5)) throw ApiException(400, "El panel de jueces debe ser impar (1, 3 o 5).", "bad_judges")
        if (body.bracketSize !in listOf(8, 16, 32)) throw ApiException(400, "La llave debe ser 8, 16 o 32.", "bad_bracket")
        if (body.initialPhase == pe.tesseris.apptorneo.server.models.PhaseType.CUARTOS && body.bracketSize != 8) {
            // allow mismatch: bracketSize used only for filtros / octavos
        }
    }
}
