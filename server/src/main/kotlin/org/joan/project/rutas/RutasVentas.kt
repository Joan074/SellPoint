package org.joan.project.rutas

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.joan.project.db.entidades.AparatoRequest
import org.joan.project.db.entidades.CierreCajaRequest
import org.joan.project.db.entidades.DevolucionRequest
import org.joan.project.db.entidades.MovimientoCajaRequest
import org.joan.project.db.entidades.VentaRequest
import org.joan.project.db.repositories.CajaRepository
import org.joan.project.db.repositories.VentaRepository
import org.joan.project.empleado
import org.joan.project.exigirAdmin
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

private fun ApplicationCall.fechaHora(nombre: String): LocalDateTime? =
    request.queryParameters[nombre]?.let {
        try {
            LocalDateTime.parse(it)
        } catch (e: DateTimeParseException) {
            throw IllegalArgumentException("Fecha '$nombre' inválida (use YYYY-MM-DDTHH:MM:SS)")
        }
    }

fun Route.rutasVentas(ventaRepo: VentaRepository) = route("/ventas") {
    get {
        val ahora = LocalDateTime.now()
        call.respond(
            ventaRepo.obtenerVentasPorFecha(
                desde = call.fechaHora("desde") ?: ahora.minusMonths(1),
                hasta = call.fechaHora("hasta") ?: ahora,
                estado = call.request.queryParameters["estado"]
            )
        )
    }
    get("/hoy") {
        val inicio = LocalDate.now().atStartOfDay()
        call.respond(ventaRepo.obtenerVentasPorFecha(inicio, inicio.plusDays(1).minusNanos(1000)))
    }
    get("/cliente/{clienteId}") {
        val ahora = LocalDateTime.now()
        call.respond(
            ventaRepo.obtenerVentasPorFecha(ahora.minusYears(1), ahora, clienteId = call.idParam("clienteId"))
        )
    }
    get("/{id}") {
        call.respond(ventaRepo.obtenerVentaPorId(call.idParam()).oNoEncontrado("Venta"))
    }
    post {
        val venta = ventaRepo.crearVenta(call.receive<VentaRequest>(), call.empleado())
        call.respond(HttpStatusCode.Created, venta)
    }
    post("/aparato") {
        call.respond(ventaRepo.registrarAparato(call.receive<AparatoRequest>()))
    }
    put("/{id}/anular") {
        call.respond(ventaRepo.anularVenta(call.idParam(), call.empleado()))
    }
    post("/{id}/devoluciones") {
        call.exigirAdmin()
        val venta = ventaRepo.devolver(call.idParam(), call.receive<DevolucionRequest>(), call.empleado())
        call.respond(HttpStatusCode.Created, venta)
    }
}

fun Route.rutasCaja(cajaRepo: CajaRepository) = route("/caja") {
    get("/actual") { call.respond(cajaRepo.resumenActual()) }
    post("/movimientos") {
        val movimiento = cajaRepo.apuntar(call.receive<MovimientoCajaRequest>(), call.empleado())
        call.respond(HttpStatusCode.Created, movimiento)
    }
    get("/cierres") {
        call.exigirAdmin()
        call.respond(cajaRepo.historial(call.fechaHora("desde"), call.fechaHora("hasta")))
    }
    post("/cierres") {
        val cierre = cajaRepo.cerrar(call.receive<CierreCajaRequest>(), call.empleado())
        call.respond(HttpStatusCode.Created, cierre)
    }
}
