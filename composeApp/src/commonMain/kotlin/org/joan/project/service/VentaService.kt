package org.joan.project.service

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import org.joan.project.db.entidades.AparatoRequest
import org.joan.project.db.entidades.AparatoResponse
import org.joan.project.db.entidades.DevolucionRequest
import org.joan.project.db.entidades.VentaRequest
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.util.ServerConfig

class VentaService(private val client: HttpClient, private val serverConfig: ServerConfig) {

    suspend fun getVentasEntreFechas(token: String, desde: String, hasta: String): List<VentaResponse> =
        client.get("${serverConfig.url}/ventas") {
            bearerAuth(token)
            parameter("desde", desde)
            parameter("hasta", hasta)
        }.body()

    /** [esperaMs] corta antes de lo normal cuando hay un cliente esperando. */
    suspend fun crearVenta(token: String, request: VentaRequest, esperaMs: Long? = null): VentaResponse =
        client.post("${serverConfig.url}/ventas") {
            if (esperaMs != null) timeout {
                requestTimeoutMillis = esperaMs
                connectTimeoutMillis = esperaMs
                socketTimeoutMillis = esperaMs
            }
            bearerAuth(token)
            setBody(request)
        }.body()

    suspend fun registrarAparato(token: String, request: AparatoRequest): AparatoResponse =
        client.post("${serverConfig.url}/ventas/aparato") { bearerAuth(token); setBody(request) }.body()

    suspend fun anularVenta(token: String, ventaId: Int): VentaResponse =
        client.put("${serverConfig.url}/ventas/$ventaId/anular") { bearerAuth(token) }.body()

    suspend fun devolver(token: String, ventaId: Int, request: DevolucionRequest): VentaResponse =
        client.post("${serverConfig.url}/ventas/$ventaId/devoluciones") { bearerAuth(token); setBody(request) }.body()
}
