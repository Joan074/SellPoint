package org.joan.project.service

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import org.joan.project.db.entidades.EmpleadoRequest
import org.joan.project.db.entidades.EmpleadoResponse
import org.joan.project.util.ServerConfig

class EmpleadoService(private val client: HttpClient, private val serverConfig: ServerConfig) {

    suspend fun getAll(token: String): List<EmpleadoResponse> =
        client.get("${serverConfig.url}/empleados") { bearerAuth(token) }.body()

    suspend fun crear(token: String, request: EmpleadoRequest) {
        client.post("${serverConfig.url}/empleados") { bearerAuth(token); setBody(request) }
    }

    suspend fun actualizar(token: String, id: Int, request: EmpleadoRequest) {
        client.put("${serverConfig.url}/empleados/$id") { bearerAuth(token); setBody(request) }
    }

    suspend fun eliminar(token: String, id: Int) {
        client.delete("${serverConfig.url}/empleados/$id") { bearerAuth(token) }
    }
}
