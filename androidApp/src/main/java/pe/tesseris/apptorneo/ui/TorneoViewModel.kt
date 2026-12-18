package pe.tesseris.apptorneo.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import pe.tesseris.apptorneo.data.ApiClient
import pe.tesseris.apptorneo.data.ApiException
import pe.tesseris.apptorneo.data.BattleView
import pe.tesseris.apptorneo.data.BracketView
import pe.tesseris.apptorneo.data.CreateTournamentIn
import pe.tesseris.apptorneo.data.MeOut
import pe.tesseris.apptorneo.data.PatchTournamentIn
import pe.tesseris.apptorneo.data.Participant
import pe.tesseris.apptorneo.data.ScoreIn
import pe.tesseris.apptorneo.data.SessionStore
import pe.tesseris.apptorneo.data.TournamentPublic
import pe.tesseris.apptorneo.data.unitPendingOpen

enum class Dest {
    Welcome, OrgLogin, JudgeJoin, OrgHub, Create, Tournaments, Home, Inscriptions, AddMc, Bracket, EscogeNumero, RetaOMuere, Battle, JudgeGroups, Judge
}

data class UiState(
    val dest: Dest = Dest.Welcome,
    val loading: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val me: MeOut? = null,
    val tournaments: List<TournamentPublic> = emptyList(),
    val tournament: TournamentPublic? = null,
    val participants: List<Participant> = emptyList(),
    val bracket: BracketView? = null,
    val battle: BattleView? = null,
    val selectedPhaseId: String? = null,
    val demoOtp: String? = null,
    val baseUrl: String,
)

class TorneoViewModel(
    private val api: ApiClient,
    private val session: SessionStore,
) : ViewModel() {
    private val _state = MutableStateFlow(UiState(baseUrl = session.baseUrl))
    val state: StateFlow<UiState> = _state
    private var ws: WebSocket? = null
    private var listeningId: String? = null

    init {
        // La entrada siempre es Organizador / Juez. El token del organizador se reusa al tocar Organizador.
    }

    fun setBaseUrl(url: String) {
        session.baseUrl = url
        _state.update { it.copy(baseUrl = session.baseUrl) }
    }

    fun clearMessage() = _state.update { it.copy(error = null, notice = null) }

    fun logout() {
        ws?.cancel(); ws = null
        session.backToWelcome()
        _state.value = UiState(baseUrl = session.baseUrl, dest = Dest.Welcome)
    }

    fun enterOrganizer() {
        if (session.useOrganizer()) loadOrgHub() else go(Dest.OrgLogin)
    }

    fun go(dest: Dest) = _state.update { it.copy(dest = dest) }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                block()
            } catch (e: ApiException) {
                _state.update { it.copy(error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "No hay red con el servidor.") }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun refreshMe() = run {
        val me = api.me()
        if (me.role == "JUEZ") {
            enterJudge(me)
        } else {
            showOrgHub(me)
        }
    }

    private suspend fun showOrgHub(me: MeOut? = null) {
        val who = me ?: api.me()
        _state.update { it.copy(me = who, dest = Dest.OrgHub, tournament = null, bracket = null, battle = null) }
    }

    fun loadOrgHub() = run { showOrgHub(null) }

    private suspend fun enterJudge(me: MeOut) {
        val tid = me.tournament?.id
        val br = tid?.let { runCatching { api.bracket(it) }.getOrNull() }
        val live = runCatching { api.live() }.getOrNull()
        _state.update {
            it.copy(
                me = me,
                tournament = me.tournament ?: br?.tournament,
                bracket = br,
                battle = live,
                dest = Dest.JudgeGroups,
            )
        }
        tid?.let { listen(it) }
    }

    fun requestOtp(phone: String, name: String) = run {
        val r = api.requestOtp(phone, name)
        _state.update { it.copy(demoOtp = r.demoOtp, notice = "Código demo: ${r.demoOtp}") }
    }

    fun verifyOtp(phone: String, otp: String) = run {
        val auth = api.verifyOtp(phone, otp)
        session.saveOrganizer(auth.token)
        showOrgHub(api.me())
    }

    fun joinJudge(phone: String, pin: String, alias: String) = run {
        val auth = api.join(phone, pin, alias)
        session.saveJudge(auth.token)
        refreshMe()
    }

    fun create(body: CreateTournamentIn) = run {
        val t = api.create(body)
        _state.update { it.copy(tournament = t, participants = emptyList(), dest = Dest.Home, bracket = null) }
        listen(t.id)
    }

    fun loadTournaments() = run {
        val list = api.tournaments()
        _state.update { it.copy(tournaments = list, dest = Dest.Tournaments, me = it.me ?: api.me()) }
    }

    fun seedDemo() = run {
        api.seedDemo()
        val list = api.tournaments()
        _state.update { it.copy(tournaments = list, notice = "Torneo de ejemplo listo en Callao.", dest = Dest.Tournaments) }
    }

    fun openTournament(id: String) = run {
        val t = api.tournament(id)
        val ps = api.participants(id)
        val br = runCatching { api.bracket(id) }.getOrNull()
        _state.update { it.copy(tournament = t, participants = ps, bracket = br, dest = Dest.Home, selectedPhaseId = null) }
        listen(id)
    }

    fun openInscriptions() = run {
        val id = _state.value.tournament!!.id
        val ps = api.participants(id)
        val br = runCatching { api.bracket(id) }.getOrNull()
        _state.update {
            it.copy(
                participants = ps,
                bracket = br,
                tournament = br?.tournament ?: it.tournament,
                dest = Dest.Inscriptions,
            )
        }
    }

    fun openAddMc() = _state.update { it.copy(dest = Dest.AddMc) }

    fun formFiltros(mode: String, groups: List<List<String>> = emptyList()) = run {
        val id = _state.value.tournament!!.id
        val br = api.formFilterGroups(id, mode, groups)
        _state.update { it.copy(bracket = br, tournament = br.tournament, dest = Dest.Bracket) }
        listen(id)
    }

    fun closeFilters() = run {
        val id = _state.value.tournament!!.id
        val br = api.closeFilters(id)
        _state.update { it.copy(bracket = br, tournament = br.tournament, dest = Dest.Bracket) }
        listen(id)
    }

    fun openEscogeNumero() = run {
        val id = _state.value.tournament!!.id
        val ps = api.participants(id)
        _state.update { it.copy(participants = ps, dest = Dest.EscogeNumero) }
    }

    fun openRetaOMuere() = run {
        val id = _state.value.tournament!!.id
        val ps = api.participants(id)
        _state.update { it.copy(participants = ps, dest = Dest.RetaOMuere) }
    }

    fun openPhase(phaseId: String) = run {
        val id = _state.value.tournament!!.id
        val br = api.bracket(id)
        _state.update { it.copy(bracket = br, tournament = br.tournament, selectedPhaseId = phaseId, dest = Dest.Bracket) }
        listen(id)
    }

    fun publish() = run {
        val id = _state.value.tournament!!.id
        val t = api.publish(id)
        val br = runCatching { api.bracket(id) }.getOrNull()
        _state.update { it.copy(tournament = t, bracket = br, notice = "Mesa abierta. Dicta tu número y el PIN.") }
    }

    fun regenPin() = run {
        val id = _state.value.tournament!!.id
        val pin = api.regenPin(id)
        _state.update { it.copy(tournament = it.tournament?.copy(pinDemo = pin.pin), notice = "Nuevo PIN: ${pin.pin}") }
    }

    fun saveConfig(body: PatchTournamentIn) = run {
        val id = _state.value.tournament!!.id
        val t = api.patch(id, body)
        _state.update { it.copy(tournament = t, notice = "Configuración guardada.") }
    }

    fun addMc(name: String, contact: String?, photoBase64: String? = null) = run {
        val id = _state.value.tournament!!.id
        val r = api.addParticipant(id, name, contact, photoBase64)
        val ps = api.participants(id)
        val br = runCatching { api.bracket(id) }.getOrNull()
        _state.update {
            it.copy(
                participants = ps,
                bracket = br,
                tournament = br?.tournament ?: it.tournament,
                dest = Dest.Inscriptions,
                notice = r.warning?.warning ?: if (photoBase64 != null) "Inscrito con foto." else "Inscrito.",
            )
        }
    }

    fun removeMc(pid: String) = run {
        val id = _state.value.tournament!!.id
        api.removeParticipant(id, pid)
        val br = runCatching { api.bracket(id) }.getOrNull()
        _state.update {
            it.copy(
                participants = api.participants(id),
                bracket = br,
                tournament = br?.tournament ?: it.tournament,
            )
        }
    }

    fun closeInscription() = run {
        val id = _state.value.tournament!!.id
        val br = api.closeInscription(id)
        _state.update { it.copy(bracket = br, tournament = br.tournament, dest = Dest.Home) }
        listen(id)
    }

    fun startTournament() = run {
        val id = _state.value.tournament!!.id
        api.start(id)
        loadBracket(id)
    }

    fun closeTournament() = run {
        val id = _state.value.tournament!!.id
        _state.update { it.copy(tournament = api.close(id)) }
    }

    fun loadBracket(id: String = _state.value.tournament!!.id) = run {
        val br = api.bracket(id)
        val dest = when {
            _state.value.me?.role == "JUEZ" -> Dest.JudgeGroups
            _state.value.dest == Dest.Battle || _state.value.dest == Dest.Bracket -> Dest.Bracket
            else -> Dest.Home
        }
        _state.update { it.copy(bracket = br, tournament = br.tournament, dest = dest) }
        listen(id)
    }

    fun loadJudgeGroups() = run {
        val me = _state.value.me ?: api.me()
        enterJudge(me)
    }

    fun openJudgeGroup(id: String) = run {
        val b = api.battle(id)
        if (b.battle.status == "ABIERTA") {
            _state.update { it.copy(battle = b, dest = Dest.Judge) }
        } else {
            _state.update { it.copy(battle = b, dest = Dest.JudgeGroups, notice = if (b.battle.status == "PENDIENTE") unitPendingOpen(b.phase.type) else null) }
        }
    }

    fun openBattle(id: String) = run {
        val b = api.openBattle(id)
        _state.update { it.copy(battle = b, dest = Dest.Battle) }
    }

    fun showBattle(id: String) = run {
        _state.update { it.copy(battle = api.battle(id), dest = Dest.Battle) }
    }

    fun clock(start: Boolean) = run {
        val id = _state.value.battle!!.battle.id
        _state.update { it.copy(battle = if (start) api.clockStart(id) else api.clockPause(id)) }
    }

    fun confirm(winnerId: String? = null, passIds: List<String>? = null) = run {
        val b = api.confirm(_state.value.battle!!.battle.id, winnerId, passIds)
        _state.update { it.copy(battle = b, notice = "Acta cerrada.") }
        loadBracket(b.battle.tournamentId)
    }

    fun annul(reason: String) = run {
        val b = api.annul(_state.value.battle!!.battle.id, reason)
        loadBracket(b.battle.tournamentId)
    }

    fun voteNumeric(a: Double, b: Double) = run {
        val battle = _state.value.battle!!
        val r = api.score(battle.battle.id, ScoreIn(battle.battle.currentReplica, a, b, null))
        _state.update { it.copy(battle = r, notice = "Voto cerrado.") }
    }

    fun voteDirect(vote: String) = run {
        val battle = _state.value.battle!!
        val r = api.score(battle.battle.id, ScoreIn(battle.battle.currentReplica, vote = vote))
        _state.update { it.copy(battle = r, notice = "Voto cerrado.") }
    }

    fun voteFilterScores(scores: Map<String, Double>) = run {
        val battle = _state.value.battle!!
        val r = api.score(battle.battle.id, ScoreIn(battle.battle.currentReplica, scoresByMc = scores))
        _state.update { it.copy(battle = r, notice = "Puntaje cerrado.") }
    }

    fun voteFilterPass(ids: List<String>) = run {
        val battle = _state.value.battle!!
        val r = api.score(battle.battle.id, ScoreIn(battle.battle.currentReplica, passIds = ids))
        _state.update { it.copy(battle = r, notice = "Decisión cerrada.") }
    }

    fun refreshLive() = run {
        if (_state.value.me?.role == "JUEZ") {
            when (_state.value.dest) {
                Dest.Judge -> _state.update { it.copy(battle = api.live()) }
                else -> enterJudge(_state.value.me ?: api.me())
            }
        } else {
            val b = _state.value.battle ?: return@run
            _state.update { it.copy(battle = api.battle(b.battle.id)) }
        }
    }

    private fun listen(tournamentId: String) {
        if (listeningId == tournamentId && ws != null) return
        ws?.cancel()
        listeningId = tournamentId
        ws = api.newWs(
            tournamentId,
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("\"type\":\"hello\"")) return
                    val dest = _state.value.dest
                    when (dest) {
                        Dest.Judge -> refreshLive()
                        Dest.JudgeGroups, Dest.Bracket -> loadBracket(tournamentId)
                        else -> Unit
                    }
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = Unit
            },
        )
    }

    companion object {
        fun factory(api: ApiClient, session: SessionStore) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = TorneoViewModel(api, session) as T
        }
    }
}
