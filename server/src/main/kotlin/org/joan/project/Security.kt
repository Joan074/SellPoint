package org.joan.project

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.typesafe.config.ConfigFactory
import io.ktor.http.*
import io.ktor.http.auth.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import org.joan.project.db.EmpleadoPrincipal
import org.joan.project.db.entidades.EmpleadoResponse
import org.joan.project.db.entidades.ErrorResponse
import org.joan.project.db.repositories.ProhibidoException
import org.joan.project.db.repositories.TokenRepository
import java.time.Duration
import java.time.Instant
import java.util.*

const val AUTH = "jwt-auth"
val DURACION_SESION: Duration = Duration.ofDays(14)

class JwtConfig(secret: String, val issuer: String, val audience: String, val realm: String) {
    val algoritmo: Algorithm = Algorithm.HMAC256(secret)

    /** El jti hace único cada token aunque se inicien dos sesiones en el mismo segundo. */
    fun crearToken(empleado: EmpleadoResponse, expira: Instant): String = JWT.create()
        .withJWTId(UUID.randomUUID().toString())
        .withAudience(audience)
        .withIssuer(issuer)
        .withClaim("username", empleado.usuario)
        .withExpiresAt(expira)
        .sign(algoritmo)

    companion object {
        fun cargar(): JwtConfig {
            val config = ConfigFactory.load().getConfig("ktor.jwt")
            return JwtConfig(
                secret = config.getString("secret"),
                issuer = config.getString("issuer"),
                audience = config.getString("audience"),
                realm = config.getString("realm")
            )
        }
    }
}

fun ApplicationCall.tokenBearer(): String? =
    (request.parseAuthorizationHeader() as? HttpAuthHeader.Single)?.blob

fun Application.configureSecurity(jwt: JwtConfig, tokenRepo: TokenRepository) {
    install(Authentication) {
        jwt(AUTH) {
            realm = jwt.realm
            verifier(
                JWT.require(jwt.algoritmo)
                    .withAudience(jwt.audience)
                    .withIssuer(jwt.issuer)
                    .build()
            )
            // La firma no basta: la sesión tiene que seguir abierta, y el rol es el actual
            validate { tokenBearer()?.let { tokenRepo.empleadoDe(it) } }
            challenge { _, _ ->
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse(401, "Sesión no válida o caducada"))
            }
        }
    }
}

fun ApplicationCall.empleado(): EmpleadoPrincipal = principal<EmpleadoPrincipal>()!!

fun ApplicationCall.exigirAdmin() {
    if (!empleado().esAdmin) throw ProhibidoException("Esta acción requiere permisos de administrador")
}
