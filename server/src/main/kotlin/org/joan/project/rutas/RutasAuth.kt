package org.joan.project.rutas

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.joan.project.*
import org.joan.project.db.entidades.EmpleadoLoginRequest
import org.joan.project.db.entidades.ErrorResponse
import org.joan.project.db.entidades.TokenResponse
import org.joan.project.db.repositories.EmpleadoRepository
import org.joan.project.db.repositories.TokenRepository
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

fun Route.rutasAuth(jwt: JwtConfig, empleadoRepo: EmpleadoRepository, tokenRepo: TokenRepository) {
    val limitador = LimitadorLogin()

    post("/auth/login") {
        val request = call.receive<EmpleadoLoginRequest>()
        val clave = "${request.usuario.lowercase()}|${call.request.origin.remoteHost}"
        if (limitador.bloqueado(clave)) {
            call.respond(
                HttpStatusCode.TooManyRequests,
                ErrorResponse(429, "Demasiados intentos fallidos. Espera un minuto.")
            )
            return@post
        }

        val empleado = empleadoRepo.autenticar(request)
        if (empleado == null) {
            limitador.registrarFallo(clave)
            call.respond(HttpStatusCode.Unauthorized, ErrorResponse(401, "Usuario o contraseña incorrectos"))
            return@post
        }
        limitador.registrarExito(clave)

        val expira = Instant.now().plus(DURACION_SESION)
        val token = jwt.crearToken(empleado, expira)
        tokenRepo.guardarToken(empleado.id, token, LocalDateTime.ofInstant(expira, ZoneId.systemDefault()))
        call.respond(TokenResponse(token = token, expiracion = expira.toString(), empleado = empleado))
    }

    authenticate(AUTH) {
        post("/auth/logout") {
            tokenRepo.eliminarToken(call.tokenBearer()!!)
            call.respond(mapOf("mensaje" to "Sesión cerrada"))
        }
    }
}
