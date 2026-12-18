package pe.tesseris.apptorneo.server.api

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.http.content.staticResources
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import kotlinx.coroutines.flow.collect
import pe.tesseris.apptorneo.server.logic.ApiException
import pe.tesseris.apptorneo.server.logic.AppService
import pe.tesseris.apptorneo.server.models.AddParticipantOut
import pe.tesseris.apptorneo.server.models.AnnulIn
import pe.tesseris.apptorneo.server.models.ConfirmWinnerIn
import pe.tesseris.apptorneo.server.models.CreateTournamentIn
import pe.tesseris.apptorneo.server.models.JoinIn
import pe.tesseris.apptorneo.server.models.ParticipantIn
import pe.tesseris.apptorneo.server.models.PatchTournamentIn
import pe.tesseris.apptorneo.server.models.RequestOtpIn
import pe.tesseris.apptorneo.server.models.ScoreIn
import pe.tesseris.apptorneo.server.models.ServerUrlOut
import pe.tesseris.apptorneo.server.models.VerifyOtpIn

fun Application.api(service: AppService) {
    routing {
        get("/") {
            serveIndex(call)
        }
        head("/") { call.respond(HttpStatusCode.OK) }
        get("/web/index.html") { serveIndex(call) }
        head("/web/index.html") { call.respond(HttpStatusCode.OK) }
        staticResources("/web", "web")
        get("/health") {
            call.respond(pe.tesseris.apptorneo.server.models.OkOut(true, "torneo-freestyle"))
        }
        get("/api/meta") {
            call.respond(
                ServerUrlOut(
                    demo = true,
                    note = "Modo demo: el OTP llega en la respuesta (sin SMS/Firebase). La nube de este proceso es la fuente de verdad.",
                ),
            )
        }

        route("/api") {
            post("/auth/request-otp") {
                val body = call.receive<RequestOtpIn>()
                call.respond(service.requestOtp(body.phone, body.name))
            }
            post("/auth/verify-otp") {
                val body = call.receive<VerifyOtpIn>()
                call.respond(service.verifyOtp(body.phone, body.otp))
            }
            post("/join") {
                val body = call.receive<JoinIn>()
                call.respond(service.joinJudge(body))
            }

            get("/me") {
                val s = service.session(call.bearer())
                call.respond(service.me(s))
            }
            get("/tournaments") {
                val s = service.session(call.bearer())
                call.respond(service.listTournaments(s))
            }
            post("/tournaments") {
                val s = service.session(call.bearer())
                call.respond(HttpStatusCode.Created, service.createTournament(s, call.receive<CreateTournamentIn>()))
            }
            post("/tournaments/demo") {
                val s = service.session(call.bearer())
                call.respond(service.seedDemo(s))
            }
            get("/tournaments/{id}") {
                val s = service.session(call.bearer())
                call.respond(service.getTournament(s, call.parameters["id"]!!))
            }
            patch("/tournaments/{id}") {
                val s = service.session(call.bearer())
                call.respond(service.patchTournament(s, call.parameters["id"]!!, call.receive<PatchTournamentIn>()))
            }
            post("/tournaments/{id}/publish") {
                val s = service.session(call.bearer())
                call.respond(service.publish(s, call.parameters["id"]!!))
            }
            post("/tournaments/{id}/pin") {
                val s = service.session(call.bearer())
                call.respond(service.regeneratePin(s, call.parameters["id"]!!))
            }
            post("/tournaments/{id}/close-inscription") {
                val s = service.session(call.bearer())
                call.respond(service.closeInscription(s, call.parameters["id"]!!))
            }
            post("/tournaments/{id}/filter-groups") {
                val s = service.session(call.bearer())
                call.respond(service.formFilterGroups(s, call.parameters["id"]!!, call.receive<pe.tesseris.apptorneo.server.models.FormFilterGroupsIn>()))
            }
            post("/tournaments/{id}/close-filters") {
                val s = service.session(call.bearer())
                call.respond(service.closeFilters(s, call.parameters["id"]!!))
            }
            post("/tournaments/{id}/start") {
                val s = service.session(call.bearer())
                call.respond(service.startTournament(s, call.parameters["id"]!!))
            }
            post("/tournaments/{id}/close") {
                val s = service.session(call.bearer())
                call.respond(service.closeTournament(s, call.parameters["id"]!!))
            }
            get("/tournaments/{id}/participants") {
                val s = service.session(call.bearer())
                call.respond(service.listParticipants(s, call.parameters["id"]!!))
            }
            post("/tournaments/{id}/participants") {
                val s = service.session(call.bearer())
                val result = service.addParticipant(s, call.parameters["id"]!!, call.receive<ParticipantIn>())
                call.respond(AddParticipantOut(result.first, result.second))
            }
            delete("/tournaments/{id}/participants/{pid}") {
                val s = service.session(call.bearer())
                service.removeParticipant(s, call.parameters["id"]!!, call.parameters["pid"]!!)
                call.respond(pe.tesseris.apptorneo.server.models.OkOut())
            }
            get("/tournaments/{id}/bracket") {
                val s = service.session(call.bearer())
                call.respond(service.bracket(s, call.parameters["id"]!!))
            }
            get("/battles/{id}") {
                val s = service.session(call.bearer())
                call.respond(service.battle(s, call.parameters["id"]!!))
            }
            post("/battles/{id}/open") {
                val s = service.session(call.bearer())
                call.respond(service.openBattle(s, call.parameters["id"]!!))
            }
            post("/battles/{id}/clock/start") {
                val s = service.session(call.bearer())
                call.respond(service.startClock(s, call.parameters["id"]!!))
            }
            post("/battles/{id}/clock/pause") {
                val s = service.session(call.bearer())
                call.respond(service.pauseClock(s, call.parameters["id"]!!))
            }
            post("/battles/{id}/scores") {
                val s = service.session(call.bearer())
                call.respond(service.submitScore(s, call.parameters["id"]!!, call.receive<ScoreIn>()))
            }
            post("/battles/{id}/confirm") {
                val s = service.session(call.bearer())
                val body = runCatching { call.receive<ConfirmWinnerIn>() }.getOrElse { ConfirmWinnerIn() }
                call.respond(service.confirmWinner(s, call.parameters["id"]!!, body))
            }
            post("/battles/{id}/annul") {
                val s = service.session(call.bearer())
                call.respond(service.annulBattle(s, call.parameters["id"]!!, call.receive<AnnulIn>().reason))
            }
            get("/photos/{id}") {
                val bytes = service.photoBytes(call.parameters["id"]!!)
                call.respondBytes(bytes, ContentType.Image.JPEG)
            }
            get("/live") {
                val s = service.session(call.bearer())
                val live = service.liveBattleForJudge(s)
                if (live == null) call.respond(HttpStatusCode.NoContent)
                else call.respond(live)
            }

            webSocket("/ws") {
                val token = call.request.queryParameters["token"] ?: call.bearer()
                val session = try {
                    service.session(token)
                } catch (e: ApiException) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, e.message ?: "auth"))
                    return@webSocket
                }
                val tournamentId = session.tournamentId ?: call.request.queryParameters["tournamentId"]
                if (tournamentId.isNullOrBlank()) {
                    close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "tournament"))
                    return@webSocket
                }
                try {
                    service.getTournament(session, tournamentId)
                } catch (e: ApiException) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, e.message ?: "forbidden"))
                    return@webSocket
                }
                service.hub.send(this, "hello", tournamentId)
                service.hub.flow(tournamentId).collect { payload ->
                    send(Frame.Text(payload))
                }
            }
        }
    }
}

private suspend fun serveIndex(call: ApplicationCall) {
    val html = (Thread.currentThread().contextClassLoader ?: AppService::class.java.classLoader)
        .getResource("web/index.html")?.readText()
        ?: AppService::class.java.classLoader.getResource("web/index.html")?.readText()
        ?: error("Falta web/index.html")
    call.response.headers.append(HttpHeaders.CacheControl, "no-store, no-cache, must-revalidate")
    call.respondText(html, ContentType.Text.Html)
}

private fun io.ktor.server.application.ApplicationCall.bearer(): String? {
    val header = request.header("Authorization") ?: return request.queryParameters["token"]
    return header.removePrefix("Bearer ").trim()
}
