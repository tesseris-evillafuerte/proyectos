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
import pe.tesseris.apptorneo.server.models.FormFilterGroupsIn
import pe.tesseris.apptorneo.server.models.JoinIn
import pe.tesseris.apptorneo.server.models.JudgeSession
import pe.tesseris.apptorneo.server.models.MeOut
import pe.tesseris.apptorneo.server.models.Organizer
import pe.tesseris.apptorneo.server.models.OtpChallenge
import pe.tesseris.apptorneo.server.models.Participant
import pe.tesseris.apptorneo.server.models.ParticipantIn
import pe.tesseris.apptorneo.server.models.ParticipantStatus
import pe.tesseris.apptorneo.server.models.PatchTournamentIn
import pe.tesseris.apptorneo.server.models.Phase
import pe.tesseris.apptorneo.server.models.PinOut
import pe.tesseris.apptorneo.server.models.RequestOtpOut
import pe.tesseris.apptorneo.server.models.Role
import pe.tesseris.apptorneo.server.models.Score
import pe.tesseris.apptorneo.server.models.ScoreIn
import pe.tesseris.apptorneo.server.models.Session
import pe.tesseris.apptorneo.server.models.Tournament
import pe.tesseris.apptorneo.server.models.TournamentPublic
import pe.tesseris.apptorneo.server.models.TournamentStatus
import pe.tesseris.apptorneo.server.models.DecisionType
import pe.tesseris.apptorneo.server.models.FilterAdvanceMode
import pe.tesseris.apptorneo.server.models.PhaseType
import pe.tesseris.apptorneo.server.models.memberIds
import pe.tesseris.apptorneo.server.models.toPublic
import pe.tesseris.apptorneo.server.realtime.Hub
import pe.tesseris.apptorneo.server.store.MutableAppState
import pe.tesseris.apptorneo.server.store.PhotoStore
import pe.tesseris.apptorneo.server.store.Store
import java.nio.file.Path
import java.security.SecureRandom
import kotlin.random.Random

class AppService(
    private val store: Store,
    val hub: Hub = Hub(),
    private val photos: PhotoStore = PhotoStore(Path.of("data/photos")),
) {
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
            val t = active.firstOrNull { Pins.matches(body.pin, it.pinSalt, it.pinHash) }
                ?: throw ApiException(401, "PIN incorrecto.", "bad_pin")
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
        val configs = PhaseConfigs.resolve(body)
        val first = configs.first()
        val filtros = configs.firstOrNull { it.type == PhaseType.FILTROS }
        val t = Tournament(
            id = Ids.new("tn"),
            organizerId = org.id,
            organizerPhone = org.phoneE164,
            pinHash = Pins.hash(pin, salt),
            pinSalt = salt,
            pinPlainDemo = pin,
            name = body.name.trim(),
            venue = body.venue.trim().ifBlank { "Por definir" },
            dateIso = body.dateIso.trim().ifBlank { "2026-12-20" },
            status = TournamentStatus.BORRADOR,
            scoringMode = PhaseConfigs.toScoring(first.selectionType),
            replicaCount = first.replicaCount,
            judgeCount = body.judgeCount,
            initialPhase = first.type,
            bracketSize = body.bracketSize,
            filterGroupSize = filtros?.groupSize ?: body.filterGroupSize,
            filterAdvanceMode = filtros?.let { PhaseConfigs.toFilterMode(it.selectionType) } ?: body.filterAdvanceMode,
            filterPassCount = filtros?.advanceCount ?: body.filterPassCount,
            phasesConfig = configs,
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
            val configs = body.phases?.filter { it.enabled } ?: t.phasesConfig
            val first = configs.firstOrNull()
            val filtros = configs.firstOrNull { it.type == PhaseType.FILTROS }
            val updated = t.copy(
                name = body.name?.trim() ?: t.name,
                venue = body.venue?.trim() ?: t.venue,
                dateIso = body.dateIso?.trim() ?: t.dateIso,
                scoringMode = body.scoringMode ?: first?.let { PhaseConfigs.toScoring(it.selectionType) } ?: t.scoringMode,
                replicaCount = body.replicaCount ?: first?.replicaCount ?: t.replicaCount,
                judgeCount = body.judgeCount ?: t.judgeCount,
                initialPhase = body.initialPhase ?: first?.type ?: t.initialPhase,
                bracketSize = body.bracketSize ?: t.bracketSize,
                filterGroupSize = body.filterGroupSize ?: filtros?.groupSize ?: t.filterGroupSize,
                filterAdvanceMode = body.filterAdvanceMode ?: filtros?.let { PhaseConfigs.toFilterMode(it.selectionType) } ?: t.filterAdvanceMode,
                filterPassCount = body.filterPassCount ?: filtros?.advanceCount ?: t.filterPassCount,
                phasesConfig = configs.ifEmpty { t.phasesConfig },
                updatedAt = System.currentTimeMillis(),
            )
            validateCreate(
                CreateTournamentIn(
                    name = updated.name,
                    venue = updated.venue,
                    dateIso = updated.dateIso,
                    scoringMode = updated.scoringMode,
                    replicaCount = updated.replicaCount,
                    judgeCount = updated.judgeCount,
                    initialPhase = updated.initialPhase,
                    bracketSize = updated.bracketSize,
                    filterGroupSize = updated.filterGroupSize,
                    filterAdvanceMode = updated.filterAdvanceMode,
                    filterPassCount = updated.filterPassCount,
                    phases = updated.phasesConfig,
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
            ensureFiltrosPhases(updated)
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
            if (!inscriptionOpen(t)) {
                throw ApiException(409, "La inscripción no está abierta.", "not_inscription")
            }
            val now = System.currentTimeMillis()
            val dup = participants.filter { it.tournamentId == tournamentId }.firstOrNull { p ->
                Names.normalize(p.artisticName) == Names.normalize(name) ||
                    (contactE164 != null && p.contact != null && p.contact == contactE164)
            }
            val pid = Ids.new("mc")
            val photoUrl = photos.save(pid, body.photoBase64)
            val p = Participant(
                id = pid,
                tournamentId = tournamentId,
                artisticName = name,
                contact = contactE164,
                photoUrl = photoUrl,
                createdAt = now,
            )
            participants += p
            replaceTournament(t.copy(updatedAt = now))
            placeMcInFilterGroups(t, pid, now)
            hub.broadcast(tournamentId, "bracket", null)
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
            if (!inscriptionOpen(t)) {
                throw ApiException(409, "Ya no se puede borrar inscritos.", "not_inscription")
            }
            dropMcFromFilterGroups(t, participantId)
            participants.removeAll { it.id == participantId && it.tournamentId == tournamentId }
            photos.delete(participantId)
            hub.broadcast(tournamentId, "bracket", null)
        }
    }

    fun photoBytes(id: String): ByteArray =
        photos.load(id) ?: throw ApiException(404, "No hay foto.", "no_photo")

    fun closeInscription(session: Session, tournamentId: String, seed: Int? = null): BracketView {
        requireOrganizerOwner(session, tournamentId)
        store.write {
            val t = tournaments.first { it.id == tournamentId }
            if (t.status != TournamentStatus.INSCRIPCION) {
                throw ApiException(409, "La inscripción no está abierta.", "not_inscription")
            }
            if (isFiltrosFirst(t)) {
                throw ApiException(400, "En filtros no se cierra la inscripción: usa Cerrar filtros.", "use_close_filters")
            }
            val players = participants.filter { it.tournamentId == tournamentId }
            val rng = if (seed != null) Random(seed) else Random.Default
            val configs = PhaseConfigs.resolve(t)
            val generated = BracketEngine.generate(
                t.id,
                configs,
                players,
                rng,
                formFirstGroups = configs.firstOrNull()?.type != PhaseType.FILTROS,
            )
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

    fun formFilterGroups(session: Session, tournamentId: String, body: FormFilterGroupsIn, seed: Int? = null): BracketView {
        requireOrganizerOwner(session, tournamentId)
        store.write {
            val t = tournaments.first { it.id == tournamentId }
            if (t.status != TournamentStatus.INSCRIPCION && t.status != TournamentStatus.INSCRIPCION_CERRADA && t.status != TournamentStatus.EN_CURSO) {
                throw ApiException(409, "Publica el torneo antes de armar los grupos.", "bad_status")
            }
            ensureFiltrosPhases(t)
            val phase = phases.filter { it.tournamentId == tournamentId }.minByOrNull { it.order }
                ?: throw ApiException(409, "Todavía no hay fase de filtros.", "no_phase")
            if (phase.type != PhaseType.FILTROS) {
                throw ApiException(400, "Esto solo arma grupos de filtros.", "not_filtros")
            }
            if (t.filtersLocked) {
                throw ApiException(409, "Los filtros ya están cerrados.", "filters_locked")
            }
            val players = participants.filter { it.tournamentId == tournamentId }.sortedBy { it.createdAt }
            if (players.size < 2) throw ApiException(400, "Se necesitan al menos 2 MCs.", "need_players")
            val size = phase.groupSize.coerceAtLeast(2)
            val chunks = when (body.mode) {
                "CHOCOLATEAR" -> {
                    val rng = if (seed != null) Random(seed) else Random.Default
                    FilterEngine.chunkGroups(players.map { it.id }.shuffled(rng), size)
                }
                "ESCOGE_POR_NUMERO", "RETA_O_MUERE" -> {
                    val groups = body.groups.map { it.filter { id -> id.isNotBlank() } }.filter { it.isNotEmpty() }
                    validateManualGroups(players.map { it.id }, groups, size)
                    groups
                }
                else -> throw ApiException(400, "Elige Chocolatear, Escoge por número o Reta o muere.", "bad_mode")
            }
            val oldIds = battles.filter { it.phaseId == phase.id }.map { it.id }.toSet()
            scores.removeAll { it.battleId in oldIds }
            clocks.removeAll { it.battleId in oldIds }
            battles.removeAll { it.phaseId == phase.id }
            battles += BracketEngine.groupsOfChunks(tournamentId, phase, chunks, System.currentTimeMillis())
            hub.broadcast(tournamentId, "bracket", null)
        }
        return bracket(session, tournamentId)
    }

    fun closeFilters(session: Session, tournamentId: String): BracketView {
        requireOrganizerOwner(session, tournamentId)
        store.write {
            val t = tournaments.first { it.id == tournamentId }
            if (t.filtersLocked) {
                throw ApiException(409, "Los filtros ya están cerrados.", "filters_locked")
            }
            val phase = phases.filter { it.tournamentId == tournamentId }.minByOrNull { it.order }
                ?: throw ApiException(409, "Todavía no hay fase de filtros.", "no_phase")
            if (phase.type != PhaseType.FILTROS) {
                throw ApiException(400, "Esto solo cierra la fase de filtros.", "not_filtros")
            }
            val groups = battles.filter { it.phaseId == phase.id }
            if (groups.isEmpty()) throw ApiException(400, "Arma los grupos antes de cerrar filtros.", "no_groups")
            val nextStatus = if (t.status == TournamentStatus.INSCRIPCION) TournamentStatus.INSCRIPCION_CERRADA else t.status
            replaceTournament(t.copy(filtersLocked = true, status = nextStatus, updatedAt = System.currentTimeMillis()))
            hub.broadcast(tournamentId, "bracket", null)
        }
        return bracket(session, tournamentId)
    }

    private fun isFiltrosFirst(t: Tournament): Boolean =
        PhaseConfigs.resolve(t).firstOrNull { it.enabled }?.type == PhaseType.FILTROS

    private fun inscriptionOpen(t: Tournament): Boolean {
        if (t.status == TournamentStatus.BORRADOR || t.status == TournamentStatus.CERRADO) return false
        if (isFiltrosFirst(t)) return !t.filtersLocked
        return t.status == TournamentStatus.INSCRIPCION
    }

    private fun MutableAppState.absorbUngroupedIntoFilters(t: Tournament, now: Long) {
        if (t.filtersLocked || !isFiltrosFirst(t)) return
        val phase = phases.filter { it.tournamentId == t.id }.minByOrNull { it.order } ?: return
        if (phase.type != PhaseType.FILTROS) return
        if (battles.none { it.phaseId == phase.id }) return
        val grouped = battles.filter { it.phaseId == phase.id }.flatMap { it.memberIds() }.toSet()
        participants.filter { it.tournamentId == t.id }.sortedBy { it.createdAt }
            .filter { it.id !in grouped }
            .forEach { placeMcInFilterGroups(t, it.id, now) }
    }

    private fun MutableAppState.placeMcInFilterGroups(t: Tournament, mcId: String, now: Long) {
        if (t.filtersLocked || !isFiltrosFirst(t)) return
        val phase = phases.filter { it.tournamentId == t.id }.minByOrNull { it.order } ?: return
        if (phase.type != PhaseType.FILTROS) return
        val groups = battles.filter { it.phaseId == phase.id }.sortedBy { it.slot }
        if (groups.isEmpty()) return
        if (groups.any { mcId in it.memberIds() }) return
        val size = phase.groupSize.coerceAtLeast(2)
        val open = groups.lastOrNull { it.status != BattleStatus.ABIERTA && it.memberIds().size < size }
        if (open != null) {
            setFilterGroupMembers(open, open.memberIds() + mcId, now)
            return
        }
        val slot = (groups.maxOfOrNull { it.slot } ?: -1) + 1
        val created = BracketEngine.groupsOfChunks(t.id, phase, listOf(listOf(mcId)), now)
        battles += created.map { it.copy(slot = slot) }
    }

    private fun MutableAppState.dropMcFromFilterGroups(t: Tournament, mcId: String) {
        if (t.filtersLocked || !isFiltrosFirst(t)) return
        val phase = phases.filter { it.tournamentId == t.id }.minByOrNull { it.order } ?: return
        if (phase.type != PhaseType.FILTROS) return
        val now = System.currentTimeMillis()
        battles.filter { it.phaseId == phase.id && mcId in it.memberIds() }.forEach { b ->
            val ids = b.memberIds() - mcId
            if (ids.isEmpty()) battles.removeAll { it.id == b.id }
            else setFilterGroupMembers(b, ids, now)
        }
    }

    private fun MutableAppState.setFilterGroupMembers(b: Battle, ids: List<String>, now: Long) {
        val bye = ids.size == 1
        replaceBattle(
            b.copy(
                mcAId = ids.getOrNull(0),
                mcBId = ids.getOrNull(1),
                mcIds = ids,
                passedIds = if (bye) ids else emptyList(),
                status = if (bye) BattleStatus.CERRADA else BattleStatus.PENDIENTE,
                winnerId = if (bye) ids.firstOrNull() else null,
                decisionType = if (bye) DecisionType.WALKOVER else null,
                closedAt = if (bye) now else null,
            ),
        )
    }

    private fun MutableAppState.ensureFiltrosPhases(t: Tournament) {
        if (phases.any { it.tournamentId == t.id }) return
        if (!isFiltrosFirst(t)) return
        val configs = PhaseConfigs.resolve(t).filter { it.enabled }
        phases += configs.mapIndexed { idx, cfg ->
            Phase(
                id = Ids.new("ph"),
                tournamentId = t.id,
                type = cfg.type,
                order = idx,
                bracketSize = cfg.groupSize,
                groupSize = cfg.groupSize,
                advanceCount = cfg.advanceCount,
                replicaCount = cfg.replicaCount,
                selectionType = cfg.selectionType,
            )
        }
    }

    private fun validateManualGroups(playerIds: List<String>, groups: List<List<String>>, size: Int) {
        if (groups.isEmpty()) throw ApiException(400, "Arma al menos un grupo.", "no_groups")
        val flat = groups.flatten()
        if (flat.size != flat.toSet().size) throw ApiException(400, "Un MC no puede estar en dos grupos.", "dup_mc")
        if (flat.toSet() != playerIds.toSet()) {
            throw ApiException(400, "Tienen que entrar todos los inscritos, sin agregar a nadie de más.", "bad_set")
        }
        groups.dropLast(1).forEach { g ->
            if (g.size != size) throw ApiException(400, "Cada grupo va de $size MCs (el último puede quedar corto).", "bad_size")
        }
        val last = groups.last()
        if (last.isEmpty() || last.size > size) {
            throw ApiException(400, "El último grupo no cuadra (máx. $size).", "bad_last")
        }
    }

    fun startTournament(session: Session, tournamentId: String): TournamentPublic {
        requireOrganizerOwner(session, tournamentId)
        return store.write {
            val t = tournaments.first { it.id == tournamentId }
            if (t.status != TournamentStatus.INSCRIPCION_CERRADA && t.status != TournamentStatus.EN_CURSO) {
                val msg = if (isFiltrosFirst(t)) "Cierra los filtros antes de arrancar." else "Cierra la inscripción antes de arrancar."
                throw ApiException(409, msg, "bad_status")
            }
            if (isFiltrosFirst(t) && !t.filtersLocked) {
                throw ApiException(409, "Cierra los filtros antes de arrancar.", "filters_open")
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
        store.write {
            val cur = tournaments.first { it.id == tournamentId }
            ensureFiltrosPhases(cur)
            absorbUngroupedIntoFilters(cur, System.currentTimeMillis())
        }
        return store.read {
            val ph = phases.filter { it.tournamentId == tournamentId }.sortedBy { it.order }
            val ps = participants.filter { it.tournamentId == tournamentId }
            val bs = battles.filter { it.tournamentId == tournamentId }.sortedWith(compareBy({ it.phaseId }, { it.slot }))
            BracketView(
                tournament = t.toPublic(ps.size, countJudges(t.id), session.role == Role.ORGANIZADOR),
                phases = ph,
                battles = bs.map { toBattleView(this, t, it) },
                participants = ps,
                filterRanking = filterRankingOf(this, t),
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
            val phase = phases.first { it.id == b.phaseId }
            if (phase.type == PhaseType.FILTROS && !t.filtersLocked) {
                throw ApiException(409, "Cierra los filtros antes de abrir un grupo.", "filters_open")
            }
            if (b.status != BattleStatus.PENDIENTE) {
                throw ApiException(409, "Esta batalla no está pendiente.", "bad_battle")
            }
            val members = b.memberIds()
            if (members.size < 2) {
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
            val phase = phases.first { it.id == b.phaseId }
            val scoresByMc = body.scoresByMc.ifEmpty {
                buildMap {
                    b.mcAId?.let { id -> body.scoreA?.let { put(id, it) } }
                    b.mcBId?.let { id -> body.scoreB?.let { put(id, it) } }
                }
            }
            if (b.isFilterGroup) {
                FilterEngine.validateFilterVote(phase, b, scoresByMc, body.passIds, body.replicaN, body.vote)
            } else {
                JudgingEngine.validateScore(t.copy(replicaCount = phase.replicaCount, scoringMode = PhaseConfigs.toScoring(phase.selectionType)), body.replicaN, body.scoreA, body.scoreB, body.vote)
            }
            scores.removeAll { it.battleId == battleId && it.judgeId == judge.id && it.replicaN == body.replicaN }
            scores += Score(
                id = Ids.new("sc"),
                battleId = battleId,
                judgeId = judge.id,
                replicaN = body.replicaN,
                scoreA = body.scoreA,
                scoreB = body.scoreB,
                vote = body.vote,
                scoresByMc = scoresByMc,
                passIds = body.passIds,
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
            val now = System.currentTimeMillis()
            if (b.isFilterGroup) {
                confirmFilterGroup(this, t, b, view, body, now)
            } else {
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
                val decision = if (view.needsOrganizerTiebreak) {
                    DecisionType.DESEMPATE_ORGANIZADOR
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
                        val isFinal = phases.first { it.id == b.phaseId }.type == PhaseType.FINAL
                        replaceParticipant(p.copy(status = if (isFinal) ParticipantStatus.CAMPEON else ParticipantStatus.SEED))
                    } else {
                        replaceParticipant(p.copy(status = ParticipantStatus.ELIMINADO))
                    }
                }
                val isFinal = phases.first { it.id == b.phaseId }.type == PhaseType.FINAL
                if (isFinal) {
                    replaceTournament(t.copy(status = TournamentStatus.CERRADO, updatedAt = now))
                }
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
                judgeCount = 3,
                phases = PhaseConfigs.defaults(),
            ),
        )
        publish(session, created.id)
        names.forEach { addParticipant(session, created.id, ParticipantIn(it, null)) }
        return getTournament(session, created.id)
    }

    private fun confirmFilterGroup(
        state: MutableAppState,
        t: Tournament,
        b: Battle,
        view: BattleView,
        body: ConfirmWinnerIn,
        now: Long,
    ) {
        if (!view.scores.let { sc ->
                val panel = view.judges.take(t.judgeCount)
                panel.all { j -> sc.any { it.judgeId == j.id } }
            }
        ) {
            throw ApiException(409, "Todavía faltan votos de los jueces en ${if (Phases.isFiltros(view.phase.type)) "este grupo" else "esta llave"}.", "need_votes")
        }
        val passed = when {
            view.needsOrganizerTiebreak -> {
                val pick = body.passIds ?: throw ApiException(400, "Empate en ${if (Phases.isFiltros(view.phase.type)) "el grupo" else "la llave"}: elige tú quién pasa.", "need_tiebreak")
                if (pick.any { it !in b.memberIds() }) throw ApiException(400, "MC inválido.", "bad_pass")
                pick
            }
            body.passIds != null && body.passIds.isNotEmpty() -> {
                if (view.suggestedPassIds.isNotEmpty() && body.passIds.toSet() != view.suggestedPassIds.toSet()) {
                    throw ApiException(400, "El acta ya tiene quién pasa. Confirma o anula ${if (Phases.isFiltros(view.phase.type)) "el grupo" else "la llave"}.", "locked_pass")
                }
                body.passIds
            }
            view.suggestedPassIds.isNotEmpty() -> view.suggestedPassIds
            else -> throw ApiException(409, "Todavía faltan votos.", "need_votes")
        }
        val phase = state.phases.first { it.id == b.phaseId }
        val decision = when {
            phase.selectionType.name == "PUNTAJE" -> DecisionType.FILTRO_PUNTAJE
            view.needsOrganizerTiebreak -> DecisionType.DESEMPATE_ORGANIZADOR
            else -> DecisionType.FILTRO_DECISION
        }
        val winnerId = if (passed.size == 1) passed.first() else null
        state.replaceBattle(
            b.copy(
                status = BattleStatus.CERRADA,
                passedIds = passed,
                winnerId = winnerId,
                decisionType = decision,
                closedAt = now,
            ),
        )
        b.memberIds().forEach { id ->
            val p = state.participants.firstOrNull { it.id == id } ?: return@forEach
            val champ = phase.type == PhaseType.FINAL && id in passed && passed.size == 1
            state.replaceParticipant(
                p.copy(
                    status = when {
                        champ -> ParticipantStatus.CAMPEON
                        id in passed -> ParticipantStatus.SEED
                        else -> ParticipantStatus.ELIMINADO
                    },
                ),
            )
        }
        if (phase.type == PhaseType.FINAL && passed.size == 1) {
            state.replaceTournament(t.copy(status = TournamentStatus.CERRADO, updatedAt = now))
        }
        maybePlacePhaseAdvancers(state, t, phase, now)
    }

    private fun maybePlacePhaseAdvancers(state: MutableAppState, t: Tournament, phase: pe.tesseris.apptorneo.server.models.Phase, now: Long) {
        val groups = state.battles.filter { it.phaseId == phase.id }
        if (groups.isEmpty() || groups.any { it.status != BattleStatus.CERRADA && it.status != BattleStatus.ANULADA }) return
        val advancers = groups.flatMap { it.passedIds }.distinct()
        if (advancers.isEmpty()) return
        val next = state.phases.filter { it.tournamentId == t.id }.sortedBy { it.order }.firstOrNull { it.order == phase.order + 1 }
        if (next == null) {
            if (advancers.size == 1) {
                state.participants.firstOrNull { it.id == advancers.first() }?.let {
                    state.replaceParticipant(it.copy(status = ParticipantStatus.CAMPEON))
                }
                state.replaceTournament(t.copy(status = TournamentStatus.CERRADO, updatedAt = now))
            }
            return
        }
        BracketEngine.fillNextPhase(state, t.id, phase.id, advancers, now)
    }

    private fun maybeAdvanceReplica(state: MutableAppState, t: Tournament, b: Battle) {
        val phase = state.phases.first { it.id == b.phaseId }
        if (phase.replicaCount <= 1) return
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
        val last = b.currentReplica >= phase.replicaCount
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
        val members = b.memberIds().mapNotNull { id -> state.participants.firstOrNull { it.id == id } }
        val mcA = members.getOrNull(0) ?: state.participants.firstOrNull { it.id == b.mcAId }
        val mcB = members.getOrNull(1) ?: state.participants.firstOrNull { it.id == b.mcBId }
        val judges = state.judges.filter { it.tournamentId == t.id }.sortedBy { it.joinedAt }
        val panel = judges.take(t.judgeCount)
        val scores = state.scores.filter { it.battleId == b.id }
        val clock = state.clocks.firstOrNull { it.battleId == b.id }?.let { refreshClock(it) }
        val missing = panel.filter { j ->
            scores.none { it.judgeId == j.id && it.replicaN == b.currentReplica }
        }.map { it.id }
        val filterOut = if (b.isFilterGroup) FilterEngine.groupOutcome(phase, b, scores, panel.map { it.id }) else null
        val outcome = if (b.isFilterGroup) {
            BattleOutcome(
                filterOut?.suggestedPassIds?.singleOrNull(),
                filterOut?.needsOrganizerTiebreak == true,
                null,
                0,
                0,
                emptyList(),
            )
        } else {
            JudgingEngine.outcome(t.copy(replicaCount = phase.replicaCount), b, scores, panel.map { it.id })
        }
        val canOpen = t.status == TournamentStatus.EN_CURSO &&
            b.status == BattleStatus.PENDIENTE &&
            b.memberIds().size >= 2 &&
            judges.size >= t.judgeCount &&
            state.battles.none { it.tournamentId == t.id && it.status == BattleStatus.ABIERTA }
        return BattleView(
            battle = b.copy(replicaWinsA = outcome.replicaWinsA, replicaWinsB = outcome.replicaWinsB),
            phase = phase,
            mcA = mcA,
            mcB = mcB,
            mcs = members,
            isFilterGroup = b.isFilterGroup,
            filterAdvanceMode = if (b.isFilterGroup) PhaseConfigs.toFilterMode(phase.selectionType) else null,
            suggestedPassIds = filterOut?.suggestedPassIds ?: emptyList(),
            totalsByMc = filterOut?.totalsByMc ?: emptyMap(),
            filterRanking = if (b.isFilterGroup) filterRankingOf(state, t, phase) else emptyList(),
            judges = judges,
            scores = scores,
            clock = clock,
            missingJudgeIds = missing,
            replicaTallies = outcome.tallies,
            suggestedWinnerId = outcome.suggestedWinnerId,
            needsOrganizerTiebreak = outcome.needsOrganizerTiebreak,
            canOpen = canOpen,
            decisionPreview = outcome.decision,
            replicaCount = phase.replicaCount,
            scoringMode = PhaseConfigs.toScoring(phase.selectionType),
            tournamentStatus = t.status,
            selectionType = phase.selectionType,
            advanceCount = phase.advanceCount,
        )
    }

    private fun filterRankingOf(
        state: pe.tesseris.apptorneo.server.models.AppState,
        t: Tournament,
        phase: pe.tesseris.apptorneo.server.models.Phase? = null,
    ): List<pe.tesseris.apptorneo.server.models.FilterRankRow> {
        val target = phase ?: state.phases.firstOrNull { it.tournamentId == t.id } ?: return emptyList()
        val groups = state.battles.filter { it.phaseId == target.id }
        val take = groups.sumOf { FilterEngine.passTarget(target, it.memberIds().size.coerceAtLeast(1)) }
        return FilterEngine.ranking(groups, state.scores, state.participants, take)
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
        if (body.judgeCount !in listOf(1, 3, 5)) throw ApiException(400, "El panel de jueces debe ser impar (1, 3 o 5).", "bad_judges")
        val configs = PhaseConfigs.resolve(body)
        if (configs.isEmpty()) throw ApiException(400, "Elige al menos una fase.", "no_phases")
        configs.forEach { cfg ->
            if (cfg.groupSize !in 2..8) throw ApiException(400, "El tamaño de ${Phases.unitSingular(cfg.type)} va de 2 a 8 MCs.", "bad_group")
            if (cfg.advanceCount < 1 || cfg.advanceCount >= cfg.groupSize) {
                throw ApiException(400, "Cuántos pasan debe ser al menos 1 y menor que el tamaño de ${if (Phases.isFiltros(cfg.type)) "el grupo" else "la llave"}.", "bad_pass_count")
            }
            if (cfg.replicaCount !in 1..6) throw ApiException(400, "Las réplicas van de 1 a 6.", "bad_replicas")
        }
    }
}
