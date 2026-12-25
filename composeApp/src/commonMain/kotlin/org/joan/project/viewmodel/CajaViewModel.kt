package org.joan.project.viewmodel

import org.joan.project.db.entidades.CierreCajaRequest
import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.db.entidades.MovimientoCajaRequest
import org.joan.project.db.entidades.MovimientoCajaResponse
import org.joan.project.db.entidades.ResumenCajaResponse
import org.joan.project.service.CajaService

class CajaViewModel(private val service: CajaService) {

    suspend fun resumenActual(token: String): ResumenCajaResponse {
        exigirServidor(token)
        return service.resumenActual(token)
    }

    /** Los cierres hechos entre dos momentos, el último primero. Solo para administradores. */
    suspend fun historial(token: String, desde: String, hasta: String): List<CierreCajaResponse> {
        exigirServidor(token)
        return service.historial(token, desde, hasta)
    }

    suspend fun apuntar(token: String, request: MovimientoCajaRequest): MovimientoCajaResponse {
        exigirServidor(token)
        return service.apuntar(token, request)
    }

    suspend fun cerrar(token: String, request: CierreCajaRequest): CierreCajaResponse {
        exigirServidor(token)
        return service.cerrar(token, request)
    }
}

internal fun exigirServidor(token: String) {
    check(token != DEMO_TOKEN) { "Esta función no está disponible en el modo demo" }
}
