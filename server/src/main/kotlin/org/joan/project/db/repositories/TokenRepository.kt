package org.joan.project.db.repositories

import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.joan.project.db.DatabaseFactory.dbQuery
import org.joan.project.db.EmpleadoPrincipal
import org.joan.project.db.Empleados
import org.joan.project.db.Tokens
import java.security.MessageDigest
import java.time.LocalDateTime

/**
 * Sesiones abiertas. Se guarda el hash del token: con una copia de la base de datos no se puede
 * entrar en la API.
 */
class TokenRepository {

    private fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
            .joinToString("") { "%02x".format(it) }

    suspend fun guardarToken(empleadoId: Int, token: String, expiracion: LocalDateTime) = dbQuery {
        Tokens.insert {
            it[Tokens.empleadoId] = empleadoId
            it[Tokens.token] = hash(token)
            it[Tokens.creadoEn] = LocalDateTime.now()
            it[Tokens.expiracion] = expiracion
        }
        Unit
    }

    /** Empleado con esa sesión abierta y su rol actual, o null si se cerró, caducó o ya no existe. */
    suspend fun empleadoDe(token: String): EmpleadoPrincipal? = dbQuery {
        Tokens.join(Empleados, JoinType.INNER, Tokens.empleadoId, Empleados.id)
            .select { (Tokens.token eq hash(token)) and (Tokens.expiracion greaterEq LocalDateTime.now()) }
            .singleOrNull()
            ?.let { EmpleadoPrincipal(it[Empleados.id].value, it[Empleados.usuario], it[Empleados.rol]) }
    }

    suspend fun eliminarToken(token: String) = dbQuery {
        Tokens.deleteWhere { Tokens.token eq hash(token) }
    }

    suspend fun limpiarTokensExpirados() = dbQuery {
        Tokens.deleteWhere { expiracion less LocalDateTime.now() }
    }
}
