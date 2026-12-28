package org.joan.project.db.repositories

import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.joan.project.db.*
import org.joan.project.db.DatabaseFactory.dbQuery
import org.joan.project.db.entidades.*
import java.time.LocalDate

/** Las ventas anuladas no cuentan y las devoluciones se restan de la venta a la que pertenecen. */
class ReporteRepository(private val ventaRepository: VentaRepository) {

    suspend fun generarReporteDiario(fecha: LocalDate): ReporteDiarioResponse =
        generarReportePorRango(fecha, fecha)

    suspend fun generarReporteHoy(): ReporteDiarioResponse = generarReporteDiario(LocalDate.now())

    suspend fun generarReportePorRango(fechaInicio: LocalDate, fechaFin: LocalDate): ReporteDiarioResponse {
        val ventas = ventaRepository.obtenerVentasPorFecha(
            desde = fechaInicio.atStartOfDay(),
            hasta = fechaFin.plusDays(1).atStartOfDay().minusNanos(1000),
            estado = ESTADO_COMPLETADA
        )

        val masVendidos = ventas.flatMap { it.items }
            .groupBy { it.productoId }
            .map { (id, items) ->
                ProductoVendidoResponse(
                    productoId = id,
                    nombre = items.first().nombre,
                    cantidadVendida = items.sumOf { it.cantidad - it.cantidadDevuelta },
                    totalVendido = sumar(items.map { it.precioUnitario * (it.cantidad - it.cantidadDevuelta) })
                )
            }
            .filter { it.cantidadVendida > 0 }
            .sortedByDescending { it.cantidadVendida }
            .take(5)

        return ReporteDiarioResponse(
            fecha = fechaInicio.toString(),
            totalVentas = sumar(ventas.map { it.importeNeto }),
            cantidadVentas = ventas.size,
            ventas = ventas.map { VentaSimpleResponse(it.id, it.importeNeto, it.fecha, it.metodoPago) },
            productosMasVendidos = masVendidos,
            metodoPagos = ventas.groupBy { it.metodoPago }
                .mapValues { (_, grupo) -> sumar(grupo.map { it.importeNeto }) }
        )
    }

    suspend fun obtenerTotalesPorMetodoPago(): Map<String, Double> = dbQuery {
        val sumaVentas = Ventas.total.sum()
        val cobrado = Ventas.select(Ventas.metodoPago, sumaVentas)
            .where { Ventas.estado neq ESTADO_ANULADA }
            .groupBy(Ventas.metodoPago)
            .associate { it[Ventas.metodoPago] to (it[sumaVentas]?.aCentimos() ?: 0L) }
        val sumaDevoluciones = Devoluciones.total.sum()
        val devuelto = Devoluciones.select(Devoluciones.metodoPago, sumaDevoluciones)
            .groupBy(Devoluciones.metodoPago)
            .associate { it[Devoluciones.metodoPago] to (it[sumaDevoluciones]?.aCentimos() ?: 0L) }
        cobrado.mapValues { (metodo, importe) -> CalculoVenta.aEuros(importe - (devuelto[metodo] ?: 0L)) }
    }

    private fun sumar(importes: List<Double>): Double =
        CalculoVenta.aEuros(importes.sumOf { CalculoVenta.aCentimos(it) })
}
