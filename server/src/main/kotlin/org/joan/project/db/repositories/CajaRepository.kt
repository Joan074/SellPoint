package org.joan.project.db.repositories

import org.jetbrains.exposed.sql.*
import org.joan.project.db.*
import org.joan.project.db.DatabaseFactory.dbQuery
import org.joan.project.db.entidades.*
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Cierre de caja. Cada importe cuenta en el momento en que el dinero entra o sale del cajón: si hoy
 * se anula o devuelve una venta de un periodo ya cerrado, resta en el cierre de hoy.
 */
class CajaRepository {

    private data class Movimientos(
        val desde: LocalDateTime,
        val hasta: LocalDateTime,
        val numeroVentas: Int,
        val porMetodo: Map<String, Long>,
        val anulado: Long,
        val devuelto: Long
    )

    suspend fun resumenActual(): ResumenCajaResponse = dbQuery { calcular().aRespuesta() }

    private fun calcular(): Movimientos {
        val desde = CierresCaja.slice(CierresCaja.hasta).selectAll()
            .orderBy(CierresCaja.id, SortOrder.DESC).limit(1)
            .firstOrNull()?.get(CierresCaja.hasta)
            ?: LocalDate.now().atStartOfDay()
        val hasta = LocalDateTime.now()

        // Una venta anulada entró en caja y luego salió. Las anuladas antes de guardar la fecha
        // de anulación no se pueden situar, así que se dejan fuera.
        val ventas = Ventas.select {
            (Ventas.fecha greater desde) and (Ventas.fecha lessEq hasta) and
                ((Ventas.estado neq ESTADO_ANULADA) or Ventas.fechaAnulacion.isNotNull())
        }.toList()
        val anuladas = Ventas.select {
            (Ventas.fechaAnulacion greater desde) and (Ventas.fechaAnulacion lessEq hasta)
        }.toList()
        val devoluciones = Devoluciones.select {
            (Devoluciones.fecha greater desde) and (Devoluciones.fecha lessEq hasta)
        }.toList()

        val porMetodo = METODOS_PAGO.associateWith { metodo ->
            ventas.filter { it[Ventas.metodoPago] == metodo }.sumOf { it[Ventas.total].aCentimos() } -
                anuladas.filter { it[Ventas.metodoPago] == metodo }.sumOf { it[Ventas.total].aCentimos() } -
                devoluciones.filter { it[Devoluciones.metodoPago] == metodo }
                    .sumOf { it[Devoluciones.total].aCentimos() }
        }
        return Movimientos(
            desde = desde,
            hasta = hasta,
            numeroVentas = ventas.count { it[Ventas.estado] != ESTADO_ANULADA },
            porMetodo = porMetodo,
            anulado = anuladas.sumOf { it[Ventas.total].aCentimos() },
            devuelto = devoluciones.sumOf { it[Devoluciones.total].aCentimos() }
        )
    }

    suspend fun cerrar(request: CierreCajaRequest, empleado: EmpleadoPrincipal): CierreCajaResponse = dbQuery {
        require(request.fondoInicial.isFinite() && request.fondoInicial >= 0) { "El fondo inicial no puede ser negativo" }
        require(request.efectivoContado.isFinite() && request.efectivoContado >= 0) { "El efectivo contado no puede ser negativo" }

        val m = calcular()
        val id = CierresCaja.insertAndGetId {
            it[empleadoId] = empleado.id
            it[desde] = m.desde
            it[hasta] = m.hasta
            it[numeroVentas] = m.numeroVentas
            it[efectivo] = m.porMetodo.getValue("EFECTIVO").aDecimal()
            it[tarjeta] = m.porMetodo.getValue("TARJETA").aDecimal()
            it[bizum] = m.porMetodo.getValue("BIZUM").aDecimal()
            it[anulado] = m.anulado.aDecimal()
            it[devuelto] = m.devuelto.aDecimal()
            it[fondoInicial] = CalculoVenta.aCentimos(request.fondoInicial).aDecimal()
            it[efectivoContado] = CalculoVenta.aCentimos(request.efectivoContado).aDecimal()
            it[nota] = request.nota?.trim()?.take(500)?.ifBlank { null }
        }
        consulta().andWhere { CierresCaja.id eq id }.single().aCierre()
    }

    suspend fun historial(limite: Int = 50): List<CierreCajaResponse> = dbQuery {
        consulta().orderBy(CierresCaja.id, SortOrder.DESC).limit(limite).map { it.aCierre() }
    }

    private fun consulta(): Query =
        CierresCaja.join(Empleados, JoinType.INNER, CierresCaja.empleadoId, Empleados.id).selectAll()

    private fun Movimientos.aRespuesta() = ResumenCajaResponse(
        desde = desde.toString(),
        hasta = hasta.toString(),
        numeroVentas = numeroVentas,
        efectivo = CalculoVenta.aEuros(porMetodo.getValue("EFECTIVO")),
        tarjeta = CalculoVenta.aEuros(porMetodo.getValue("TARJETA")),
        bizum = CalculoVenta.aEuros(porMetodo.getValue("BIZUM")),
        anulado = CalculoVenta.aEuros(anulado),
        devuelto = CalculoVenta.aEuros(devuelto)
    )

    private fun ResultRow.aCierre(): CierreCajaResponse {
        val esperado = this[CierresCaja.fondoInicial] + this[CierresCaja.efectivo]
        return CierreCajaResponse(
            id = this[CierresCaja.id].value,
            empleado = this[Empleados.nombre],
            resumen = ResumenCajaResponse(
                desde = this[CierresCaja.desde].toString(),
                hasta = this[CierresCaja.hasta].toString(),
                numeroVentas = this[CierresCaja.numeroVentas],
                efectivo = this[CierresCaja.efectivo].toDouble(),
                tarjeta = this[CierresCaja.tarjeta].toDouble(),
                bizum = this[CierresCaja.bizum].toDouble(),
                anulado = this[CierresCaja.anulado].toDouble(),
                devuelto = this[CierresCaja.devuelto].toDouble()
            ),
            fondoInicial = this[CierresCaja.fondoInicial].toDouble(),
            efectivoEsperado = esperado.toDouble(),
            efectivoContado = this[CierresCaja.efectivoContado].toDouble(),
            diferencia = (this[CierresCaja.efectivoContado] - esperado).toDouble(),
            nota = this[CierresCaja.nota]
        )
    }
}
