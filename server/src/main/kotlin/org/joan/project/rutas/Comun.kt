package org.joan.project.rutas

import io.ktor.server.application.*
import org.joan.project.db.repositories.NoEncontradoException

internal fun ApplicationCall.idParam(nombre: String = "id"): Int =
    requireNotNull(parameters[nombre]?.toIntOrNull()) { "ID inválido" }

internal fun <T : Any> T?.oNoEncontrado(que: String): T = this ?: throw NoEncontradoException("$que no encontrado")

internal fun Boolean.oNoEncontrado(que: String) {
    if (!this) throw NoEncontradoException("$que no encontrado")
}
