package org.joan.project

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*
import org.joan.project.db.entidades.ErrorResponse
import org.joan.project.db.repositories.ConflictoException
import org.joan.project.db.repositories.NoEncontradoException
import org.joan.project.db.repositories.ProhibidoException

/** Traduce las excepciones a respuestas JSON en un solo sitio, sin filtrar detalles internos. */
fun Application.configureErrores() {
    install(StatusPages) {
        suspend fun ApplicationCall.error(estado: HttpStatusCode, mensaje: String?) =
            respond(estado, ErrorResponse(estado.value, mensaje ?: estado.description))

        exception<BadRequestException> { call, _ -> call.error(HttpStatusCode.BadRequest, "Petición con formato inválido") }
        exception<IllegalArgumentException> { call, e -> call.error(HttpStatusCode.BadRequest, e.message) }
        exception<ProhibidoException> { call, e -> call.error(HttpStatusCode.Forbidden, e.message) }
        exception<NoEncontradoException> { call, e -> call.error(HttpStatusCode.NotFound, e.message) }
        exception<ConflictoException> { call, e -> call.error(HttpStatusCode.Conflict, e.message) }
        exception<FotosNoDisponiblesException> { call, e -> call.error(HttpStatusCode.ServiceUnavailable, e.message) }
        exception<Throwable> { call, e ->
            call.application.log.error("Error no controlado en ${call.request.local.uri}", e)
            call.error(HttpStatusCode.InternalServerError, "Error interno del servidor")
        }
    }
}
