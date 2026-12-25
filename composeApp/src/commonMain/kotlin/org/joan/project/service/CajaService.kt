package org.joan.project.service

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import org.joan.project.db.entidades.CierreCajaRequest
import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.db.entidades.MovimientoCajaRequest
import org.joan.project.db.entidades.MovimientoCajaResponse
import org.joan.project.db.entidades.ResumenCajaResponse
import org.joan.project.util.ServerConfig

class CajaService(private val client: HttpClient, private val serverConfig: ServerConfig) {

    suspend fun resumenActual(token: String): ResumenCajaResponse =
        client.get("${serverConfig.url}/caja/actual") { bearerAuth(token) }.body()

    suspend fun historial(token: String, desde: String, hasta: String): List<CierreCajaResponse> =
        client.get("${serverConfig.url}/caja/cierres") {
            bearerAuth(token); parameter("desde", desde); parameter("hasta", hasta)
        }.body()

    suspend fun apuntar(token: String, request: MovimientoCajaRequest): MovimientoCajaResponse =
        client.post("${serverConfig.url}/caja/movimientos") { bearerAuth(token); setBody(request) }.body()

    suspend fun cerrar(token: String, request: CierreCajaRequest): CierreCajaResponse =
        client.post("${serverConfig.url}/caja/cierres") { bearerAuth(token); setBody(request) }.body()
}
