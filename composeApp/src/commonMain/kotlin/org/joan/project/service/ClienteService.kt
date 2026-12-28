package org.joan.project.service

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import org.joan.project.db.entidades.ClienteRequest
import org.joan.project.db.entidades.ClienteResponse
import org.joan.project.util.ServerConfig

class ClienteService(private val client: HttpClient, private val serverConfig: ServerConfig) {

    suspend fun getAll(token: String): List<ClienteResponse> =
        client.get("${serverConfig.url}/clientes") { bearerAuth(token) }.body()

    suspend fun crear(token: String, request: ClienteRequest): ClienteResponse =
        client.post("${serverConfig.url}/clientes") { bearerAuth(token); setBody(request) }.body()

    suspend fun actualizar(token: String, id: Int, request: ClienteRequest): ClienteResponse =
        client.put("${serverConfig.url}/clientes/$id") { bearerAuth(token); setBody(request) }.body()

    suspend fun eliminar(token: String, id: Int) {
        client.delete("${serverConfig.url}/clientes/$id") { bearerAuth(token) }
    }
}
