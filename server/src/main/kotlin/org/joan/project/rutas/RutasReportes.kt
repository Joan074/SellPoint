package org.joan.project.rutas

import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.joan.project.db.repositories.ReporteRepository
import org.joan.project.exigirAdmin
import java.time.LocalDate
import java.time.format.DateTimeParseException

private fun ApplicationCall.fecha(nombre: String): LocalDate {
    val texto = requireNotNull(request.queryParameters[nombre]) { "Falta el parámetro '$nombre'" }
    return try {
        LocalDate.parse(texto)
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException("Fecha '$nombre' inválida (use YYYY-MM-DD)")
    }
}

fun Route.rutasReportes(reporteRepo: ReporteRepository) = route("/reporte") {
    get("/hoy") {
        call.exigirAdmin()
        call.respond(reporteRepo.generarReporteHoy())
    }
    get("/diario") {
        call.exigirAdmin()
        call.respond(reporteRepo.generarReporteDiario(call.fecha("fecha")))
    }
    get("/rango") {
        call.exigirAdmin()
        call.respond(reporteRepo.generarReportePorRango(call.fecha("inicio"), call.fecha("fin")))
    }
    get("/metodos-pago") {
        call.exigirAdmin()
        call.respond(reporteRepo.obtenerTotalesPorMetodoPago())
    }
}
