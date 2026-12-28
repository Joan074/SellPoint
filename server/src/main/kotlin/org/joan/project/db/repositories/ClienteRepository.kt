package org.joan.project.db.repositories

import org.joan.project.db.DatabaseFactory.dbQuery
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.joan.project.db.Clientes
import org.joan.project.db.Ventas
import org.joan.project.db.entidades.ClienteRequest
import org.joan.project.db.entidades.ClienteResponse

class ClienteRepository {
    suspend fun getAll(): List<ClienteResponse> = dbQuery {
        Clientes.selectAll().orderBy(Clientes.nombre).map { toClienteResponse(it) }
    }

    suspend fun getById(id: Int): ClienteResponse? = dbQuery {
        Clientes.selectAll().where { Clientes.id eq id }
            .map { toClienteResponse(it) }
            .singleOrNull()
    }

    suspend fun create(clienteRequest: ClienteRequest): ClienteResponse = dbQuery {
        validar(clienteRequest)
        val insertStatement = Clientes.insert {
            it[nombre] = clienteRequest.nombre.trim()
            it[telefono] = clienteRequest.telefono?.trim()?.ifBlank { null }
        }

        // Obtener el cliente recién creado para construir la respuesta
        Clientes.selectAll().where { Clientes.id eq insertStatement[Clientes.id] }
            .map { toClienteResponse(it) }
            .single()
    }

    suspend fun update(id: Int, clienteRequest: ClienteRequest): Boolean = dbQuery {
        validar(clienteRequest)
        Clientes.update({ Clientes.id eq id }) {
            it[nombre] = clienteRequest.nombre.trim()
            it[telefono] = clienteRequest.telefono?.trim()?.ifBlank { null }
        } > 0
    }

    suspend fun delete(id: Int): Boolean = dbQuery {
        if (Ventas.selectAll().where { Ventas.clienteId eq id }.any()) {
            throw ConflictoException("El cliente tiene ventas asociadas y no se puede eliminar")
        }
        Clientes.deleteWhere { Clientes.id eq id } > 0
    }

    private fun validar(request: ClienteRequest) {
        require(request.nombre.isNotBlank()) { "El nombre es obligatorio" }
        require(request.nombre.length <= 255) { "El nombre es demasiado largo" }
        require((request.telefono?.trim()?.length ?: 0) <= 20) { "El teléfono es demasiado largo" }
    }

    private fun toClienteResponse(row: ResultRow): ClienteResponse {
        return ClienteResponse(
            id = row[Clientes.id].value,
            nombre = row[Clientes.nombre],
            telefono = row[Clientes.telefono]
        )
    }
}