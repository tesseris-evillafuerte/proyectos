package pe.tesseris.apptorneo.server

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.websocket.WebSockets
import kotlinx.serialization.json.Json
import org.slf4j.event.Level
import pe.tesseris.apptorneo.server.api.api
import pe.tesseris.apptorneo.server.logic.ApiException
import pe.tesseris.apptorneo.server.logic.AppService
import pe.tesseris.apptorneo.server.models.ErrorBody
import pe.tesseris.apptorneo.server.store.PhotoStore
import pe.tesseris.apptorneo.server.store.Store
import java.nio.file.Path

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val data = System.getenv("DATA_FILE") ?: "data/store.json"
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        module(Store(Path.of(data)), PhotoStore(Path.of(data).parent.resolve("photos")))
    }.start(wait = true)
}

fun Application.module(
    store: Store = Store(Path.of(System.getenv("DATA_FILE") ?: "data/store.json")),
    photos: PhotoStore = PhotoStore(Path.of(System.getenv("DATA_FILE") ?: "data/store.json").parent.resolve("photos")),
) {
    val service = AppService(store, photos = photos)
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
                prettyPrint = false
            },
        )
    }
    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Accept)
        allowHeader(HttpHeaders.CacheControl)
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Delete)
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Head)
        allowCredentials = false
        maxAgeInSeconds = 86_400
    }
    install(WebSockets)
    install(CallLogging) { level = Level.INFO }
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            call.respond(HttpStatusCode.fromValue(cause.status), ErrorBody(cause.message ?: "error", cause.code))
        }
        exception<Throwable> { call, cause ->
            cause.printStackTrace()
            call.respond(HttpStatusCode.InternalServerError, ErrorBody(cause.message ?: "error interno", "crash"))
        }
    }
    api(service)
}
