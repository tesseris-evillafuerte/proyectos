package pe.tesseris.apptorneo.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

class ApiException(message: String) : RuntimeException(message)

class ApiClient(private val session: SessionStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val media = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun newWs(tournamentId: String, listener: WebSocketListener): WebSocket {
        val root = session.baseUrl.removePrefix("http://").removePrefix("https://")
        val proto = if (session.baseUrl.startsWith("https")) "wss" else "ws"
        val url = "$proto://$root/api/ws?token=${session.token}&tournamentId=$tournamentId"
        return http.newWebSocket(Request.Builder().url(url).build(), listener)
    }

    suspend fun requestOtp(phone: String, name: String): RequestOtpOut =
        post("/api/auth/request-otp", json.encodeToString(RequestOtpIn(phone, name)), auth = false)

    suspend fun verifyOtp(phone: String, otp: String): AuthOut =
        post("/api/auth/verify-otp", json.encodeToString(VerifyOtpIn(phone, otp)), auth = false)

    suspend fun join(phone: String, pin: String, alias: String): AuthOut =
        post("/api/join", json.encodeToString(JoinIn(phone, pin, alias)), auth = false)

    suspend fun me(): MeOut = get("/api/me")
    suspend fun tournaments(): List<TournamentPublic> = get("/api/tournaments")
    suspend fun create(body: CreateTournamentIn): TournamentPublic = post("/api/tournaments", json.encodeToString(body))
    suspend fun patch(id: String, body: PatchTournamentIn): TournamentPublic =
        withContext(Dispatchers.IO) {
            parse(execute(request("/api/tournaments/$id", "PATCH", json.encodeToString(body))))
        }
    suspend fun seedDemo(): TournamentPublic = post("/api/tournaments/demo", json.encodeToString(EmptyBody()))
    suspend fun tournament(id: String): TournamentPublic = get("/api/tournaments/$id")
    suspend fun publish(id: String): TournamentPublic = post("/api/tournaments/$id/publish", json.encodeToString(EmptyBody()))
    suspend fun regenPin(id: String): PinOut = post("/api/tournaments/$id/pin", json.encodeToString(EmptyBody()))
    suspend fun closeInscription(id: String): BracketView = post("/api/tournaments/$id/close-inscription", json.encodeToString(EmptyBody()))
    suspend fun formFilterGroups(id: String, mode: String, groups: List<List<String>> = emptyList()): BracketView =
        post("/api/tournaments/$id/filter-groups", json.encodeToString(FormFilterGroupsIn(mode, groups)))
    suspend fun closeFilters(id: String): BracketView = post("/api/tournaments/$id/close-filters", json.encodeToString(EmptyBody()))
    suspend fun start(id: String): TournamentPublic = post("/api/tournaments/$id/start", json.encodeToString(EmptyBody()))
    suspend fun close(id: String): TournamentPublic = post("/api/tournaments/$id/close", json.encodeToString(EmptyBody()))
    suspend fun participants(id: String): List<Participant> = get("/api/tournaments/$id/participants")
    suspend fun addParticipant(id: String, name: String, contact: String?, photoBase64: String? = null): AddParticipantOut =
        post("/api/tournaments/$id/participants", json.encodeToString(ParticipantIn(name, contact, photoBase64)))
    suspend fun removeParticipant(tid: String, pid: String) = delete("/api/tournaments/$tid/participants/$pid")
    suspend fun bracket(id: String): BracketView = get("/api/tournaments/$id/bracket")
    suspend fun battle(id: String): BattleView = get("/api/battles/$id")
    suspend fun openBattle(id: String): BattleView = post("/api/battles/$id/open", json.encodeToString(EmptyBody()))
    suspend fun clockStart(id: String): BattleView = post("/api/battles/$id/clock/start", json.encodeToString(EmptyBody()))
    suspend fun clockPause(id: String): BattleView = post("/api/battles/$id/clock/pause", json.encodeToString(EmptyBody()))
    suspend fun score(id: String, body: ScoreIn): BattleView = post("/api/battles/$id/scores", json.encodeToString(body))
    suspend fun confirm(id: String, winnerId: String? = null, passIds: List<String>? = null): BattleView =
        post("/api/battles/$id/confirm", json.encodeToString(ConfirmWinnerIn(winnerId, passIds)))
    suspend fun annul(id: String, reason: String): BattleView =
        post("/api/battles/$id/annul", json.encodeToString(AnnulIn(reason)))
    suspend fun live(): BattleView? = getOrNull("/api/live")

    private suspend inline fun <reified T> get(path: String): T = withContext(Dispatchers.IO) {
        parse(execute(request(path, "GET")))
    }

    private suspend inline fun <reified T> getOrNull(path: String): T? = withContext(Dispatchers.IO) {
        val res = execute(request(path, "GET"))
        if (res.code == 204) return@withContext null
        parse(res)
    }

    private suspend inline fun <reified T> post(path: String, payload: String, auth: Boolean = true): T =
        withContext(Dispatchers.IO) {
            parse(execute(request(path, "POST", payload, auth)))
        }

    private suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        execute(request(path, "DELETE")).close()
        Unit
    }

    private fun request(path: String, method: String, body: String? = null, auth: Boolean = true): Request {
        val b = Request.Builder().url(session.baseUrl + path)
        if (auth) session.token?.let { b.header("Authorization", "Bearer $it") }
        val rb = body?.toRequestBody(media)
        when (method) {
            "POST" -> b.post(rb ?: ByteArray(0).toRequestBody(null))
            "PATCH" -> b.patch(rb ?: ByteArray(0).toRequestBody(null))
            "DELETE" -> b.delete()
            else -> b.get()
        }
        return b.build()
    }

    private fun execute(req: Request) = http.newCall(req).execute()

    private inline fun <reified T> parse(res: okhttp3.Response): T {
        val text = res.body?.string().orEmpty()
        if (!res.isSuccessful) {
            val err = runCatching { json.decodeFromString<ErrorBody>(text) }.getOrNull()
            throw ApiException(err?.error ?: "Error ${res.code}")
        }
        return json.decodeFromString(text)
    }
}
