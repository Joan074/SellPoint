package org.joan.project.db.repositories

import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import org.joan.project.db.*
import org.joan.project.db.DatabaseFactory.dbQuery
import org.joan.project.db.entidades.*
import java.time.LocalDate
import java.time.LocalDateTime

private val TABLA_CIERRES get() = CierresCaja.nameInDatabaseCase()

/**
 * Todo lo que mueve dinero lo llama antes de nada: si se está cerrando la caja, espera, y su hora queda
 * después del cierre. Sin esto, una venta guardada justo entonces no entraría en ningún cierre.
 * Tiene que ser la primera orden de la transacción, para que todo lo que se lea sea posterior al cierre.
 */
internal fun esperarCierreEnCurso() {
    TransactionManager.current().exec("LOCK TABLE $TABLA_CIERRES IN ROW SHARE MODE")
}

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
        val devuelto: Long,
        val apuntes: List<MovimientoCajaResponse>,
        val ultimoCierre: ResultRow?
    ) {
        val entradas = apuntes.filter { it.entrada }.sumOf { CalculoVenta.aCentimos(it.importe) }
        val salidas = apuntes.filterNot { it.entrada }.sumOf { CalculoVenta.aCentimos(it.importe) }

        /** Cambia en cuanto cambia cualquier cifra o se cierra la caja. */
        val marca: String get() = (listOf(numeroCierre, numeroVentas, anulado, devuelto) + porMetodo.values + apuntes.map { it.id })
            .joinToString("-")
        val numeroCierre: Int get() = ultimoCierre?.get(CierresCaja.id)?.value ?: 0
    }

    suspend fun resumenActual(): ResumenCajaResponse = dbQuery { calcular().aRespuesta() }

    private fun calcular(): Movimientos {
        val ultimo = CierresCaja.selectAll().orderBy(CierresCaja.id, SortOrder.DESC).limit(1).firstOrNull()
        val desde = ultimo?.get(CierresCaja.hasta)
            ?: LocalDate.now().atStartOfDay()
        val hasta = LocalDateTime.now()

        // Una venta anulada entró en caja y luego salió. Las anuladas antes de guardar la fecha
        // de anulación no se pueden situar, así que se dejan fuera.
        val ventas = Ventas.selectAll().where {
            (((Ventas.fechaCaja.isNull()) and (Ventas.fecha greater desde) and (Ventas.fecha lessEq hasta)) or
                ((Ventas.fechaCaja greater desde) and (Ventas.fechaCaja lessEq hasta))) and
                ((Ventas.estado neq ESTADO_ANULADA) or Ventas.fechaAnulacion.isNotNull())
        }.toList()
        val anuladas = Ventas.selectAll().where {
            (Ventas.fechaAnulacion greater desde) and (Ventas.fechaAnulacion lessEq hasta)
        }.toList()
        val devoluciones = Devoluciones.selectAll().where {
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
            devuelto = devoluciones.sumOf { it[Devoluciones.total].aCentimos() },
            apuntes = apuntes(desde, hasta),
            ultimoCierre = ultimo
        )
    }

    private fun apuntes(desde: LocalDateTime, hasta: LocalDateTime): List<MovimientoCajaResponse> =
        consultaApuntes().andWhere { (MovimientosCaja.fecha greater desde) and (MovimientosCaja.fecha lessEq hasta) }
            .orderBy(MovimientosCaja.id).map { it.aApunte() }

    private fun consultaApuntes(): Query =
        MovimientosCaja.join(Empleados, JoinType.INNER, MovimientosCaja.empleadoId, Empleados.id).selectAll()

    private fun ResultRow.aApunte() = MovimientoCajaResponse(
        id = this[MovimientosCaja.id].value,
        fecha = this[MovimientosCaja.fecha].toString(),
        entrada = this[MovimientosCaja.importe].signum() > 0,
        importe = this[MovimientosCaja.importe].abs().toDouble(),
        motivo = this[MovimientosCaja.motivo],
        empleado = this[Empleados.nombre]
    )

    suspend fun apuntar(request: MovimientoCajaRequest, empleado: EmpleadoPrincipal): MovimientoCajaResponse = dbQuery {
        esperarCierreEnCurso()
        val centimos = importe(request.importe, "El importe")
        require(centimos > 0) { "El importe tiene que ser mayor que cero" }
        val motivoLimpio = request.motivo.trim()
        require(motivoLimpio.isNotEmpty()) { "Escribe el motivo" }
        require(motivoLimpio.length <= 200) { "El motivo es demasiado largo" }

        val clave = request.claveIdempotencia
        clave?.let {
            require(it.length <= 64) { "Clave de idempotencia demasiado larga" }
            consultaApuntes().andWhere { MovimientosCaja.claveIdempotencia eq it }.singleOrNull()
                ?.aApunte()?.let { previo ->
                    val igual = previo.entrada == request.entrada && CalculoVenta.aCentimos(previo.importe) == centimos
                    if (!igual) throw ConflictoException("Este movimiento ya se había apuntado con otro importe. Cancela y revisa la lista.")
                    return@dbQuery previo
                }
        }
        val id = MovimientosCaja.insertAndGetId {
            it[empleadoId] = empleado.id
            it[fecha] = LocalDateTime.now()
            it[MovimientosCaja.importe] = (if (request.entrada) centimos else -centimos).aDecimal()
            it[motivo] = motivoLimpio
            it[claveIdempotencia] = clave
        }
        consultaApuntes().andWhere { MovimientosCaja.id eq id }.single().aApunte()
    }

    private fun importe(euros: Double, nombre: String): Long {
        require(euros.isFinite() && euros >= 0) { "$nombre no puede ser negativo" }
        require(euros <= 1_000_000) { "$nombre es demasiado alto" }
        return CalculoVenta.aCentimos(euros)
    }

    suspend fun cerrar(request: CierreCajaRequest, empleado: EmpleadoPrincipal): CierreCajaResponse = dbQuery {
        // Deja leer, pero espera a las ventas a medias y hace esperar a las nuevas y a otro cierre
        TransactionManager.current().exec("LOCK TABLE $TABLA_CIERRES IN EXCLUSIVE MODE")
        val fondo = importe(request.fondoInicial, "El fondo inicial")
        val contado = importe(request.efectivoContado, "El efectivo contado")
        val siguiente = request.fondoSiguiente?.let { importe(it, "El fondo para mañana") }
        require(siguiente == null || siguiente <= contado) { "No puedes dejar en el cajón más dinero del que has contado" }

        val m = calcular()
        val vista = request.marca
        if (vista != null && vista != m.marca) throw ConflictoException(
            if (vista.substringBefore('-') != "${m.numeroCierre}") "La caja ya estaba cerrada. No se ha guardado otro cierre."
            else "Ha habido ventas o movimientos mientras contabas. Las cifras ya están al día: revísalas y vuelve a cerrar."
        )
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
            it[fondoInicial] = fondo.aDecimal()
            it[efectivoContado] = contado.aDecimal()
            it[fondoSiguiente] = siguiente?.aDecimal()
            it[entradas] = m.entradas.aDecimal()
            it[salidas] = m.salidas.aDecimal()
            it[nota] = request.nota?.trim()?.take(500)?.ifBlank { null }
        }
        consulta().andWhere { CierresCaja.id eq id }.single().aCierre(m.apuntes)
    }

    /** Los cierres hechos entre dos fechas, el último primero; sin fechas, los 50 últimos. */
    suspend fun historial(desde: LocalDateTime? = null, hasta: LocalDateTime? = null): List<CierreCajaResponse> = dbQuery {
        val query = consulta().orderBy(CierresCaja.id, SortOrder.DESC)
        desde?.let { query.andWhere { CierresCaja.hasta greaterEq it } }
        hasta?.let { query.andWhere { CierresCaja.hasta lessEq it } }
        if (desde == null && hasta == null) query.limit(50)
        val filas = query.toList()
        if (filas.isEmpty()) return@dbQuery emptyList()
        val apuntes = apuntes(filas.minOf { it[CierresCaja.desde] }, filas.maxOf { it[CierresCaja.hasta] })
        filas.map { fila ->
            fila.aCierre(apuntes.filter {
                val fecha = LocalDateTime.parse(it.fecha)
                fecha > fila[CierresCaja.desde] && fecha <= fila[CierresCaja.hasta]
            })
        }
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
        devuelto = CalculoVenta.aEuros(devuelto),
        entradas = CalculoVenta.aEuros(entradas),
        salidas = CalculoVenta.aEuros(salidas),
        movimientos = apuntes,
        fondoAnterior = ultimoCierre?.get(CierresCaja.fondoSiguiente)?.toDouble(),
        marca = marca
    )

    private fun ResultRow.aCierre(apuntes: List<MovimientoCajaResponse>): CierreCajaResponse {
        val esperado = this[CierresCaja.fondoInicial] + this[CierresCaja.efectivo] +
            this[CierresCaja.entradas] - this[CierresCaja.salidas]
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
                devuelto = this[CierresCaja.devuelto].toDouble(),
                entradas = this[CierresCaja.entradas].toDouble(),
                salidas = this[CierresCaja.salidas].toDouble(),
                movimientos = apuntes
            ),
            fondoInicial = this[CierresCaja.fondoInicial].toDouble(),
            efectivoEsperado = esperado.toDouble(),
            efectivoContado = this[CierresCaja.efectivoContado].toDouble(),
            diferencia = (this[CierresCaja.efectivoContado] - esperado).toDouble(),
            nota = this[CierresCaja.nota],
            fondoSiguiente = this[CierresCaja.fondoSiguiente]?.toDouble()
        )
    }
}
