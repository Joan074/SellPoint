package org.joan.project.pantallas.reportes

import kotlinx.datetime.*
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.DesgloseIva
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.db.entidades.VentaResponse
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Una fila de cualquier clasificación: producto, categoría, forma de pago, empleado o cliente. */
internal data class Grupo(val id: Int, val nombre: String, val total: Double, val ventas: Int, val unidades: Int)

/** Una columna del gráfico de evolución. [anterior] es null si ese tramo no existe en el periodo comparado. */
internal data class Tramo(val corto: String, val largo: String, val total: Double, val ventas: Int, val anterior: Double?)

/** Producto que se agota pronto al ritmo de venta actual. */
internal data class Reposicion(val producto: ProductoResponse, val diasRestantes: Int)

/**
 * Todo lo que se cuenta en Reportes. Las ventas anuladas no suman, las devoluciones se restan y los
 * descuentos se reparten entre los productos, así que cualquier clasificación suma lo mismo que [total].
 */
internal class Estadisticas(todas: List<VentaResponse>, categorias: Map<Int, String> = emptyMap()) {

    private class Linea(val productoId: Int, val nombre: String, val unidades: Int, val centimos: Long, val iva: Double?)
    private class Venta(val dato: VentaResponse, val momento: LocalDateTime, val centimos: Long, val lineas: List<Linea>)

    private val ventas = todas.filterNot { it.anulada }.map { v ->
        val centimos = CalculoVenta.aCentimos(v.importeNeto)
        val pesos = v.items.map {
            val neto = CalculoVenta.aCentimos(it.subtotal) - CalculoVenta.aCentimos(it.descuento)
            if (it.cantidad == 0) 0.0 else neto.toDouble() * (it.cantidad - it.cantidadDevuelta) / it.cantidad
        }
        val partes = repartir(centimos, pesos)
        Venta(v, v.momento, centimos, v.items.mapIndexed { i, it ->
            Linea(it.productoId, it.nombre, it.cantidad - it.cantidadDevuelta, partes[i], it.ivaPorcentaje)
        })
    }

    val total = CalculoVenta.aEuros(ventas.sumOf { it.centimos })
    val numVentas = ventas.size
    val ticketMedio = if (ventas.isEmpty()) 0.0 else total / numVentas
    val unidades = ventas.sumOf { v -> v.lineas.sumOf { it.unidades } }
    val articulosPorVenta = if (ventas.isEmpty()) 0.0 else unidades.toDouble() / numVentas

    val descuentos = euros(ventas.map { it.dato.descuento })
    val numDescuentos = ventas.count { it.dato.descuento > 0 }
    val devuelto = euros(ventas.map { it.dato.devuelto })
    val numDevoluciones = ventas.count { it.dato.devuelto > 0 }
    val anulado = euros(todas.filter { it.anulada }.map { it.total })
    val numAnuladas = todas.count { it.anulada }

    val ventaMayor = CalculoVenta.aEuros(ventas.maxOfOrNull { it.centimos } ?: 0L)

    /** Días en que se ha vendido algo: los de cierre no bajan las medias. */
    val diasConVentas = ventas.map { it.momento.date }.distinct().size
    val mediaPorDia = if (diasConVentas == 0) 0.0 else total / diasConVentas

    val formasDePago = agrupar({ it.dato.metodoPago.hashCode() }, { it.dato.metodoPago })
    val empleados = agrupar({ it.dato.empleado.id }, { it.dato.empleado.nombre })
    val clientes = agrupar({ it.dato.cliente?.id }, { it.dato.cliente?.nombre.orEmpty() })
    val productos = agruparLineas({ it.productoId }, { it.nombre })
    val categorias = agruparLineas(
        { (categorias[it.productoId] ?: SIN_CATEGORIA).hashCode() }, { categorias[it.productoId] ?: SIN_CATEGORIA }
    )

    val porDia: Map<LocalDate, Double> =
        ventas.groupBy { it.momento.date }.mapValues { (_, v) -> CalculoVenta.aEuros(v.sumOf { it.centimos }) }
    val mejorDia = porDia.maxByOrNull { it.value }

    private val diasAbiertos = porDia.keys.groupingBy { it.dayOfWeek.isoDayNumber }.eachCount()

    /** Venta media de cada día de la semana (lunes primero); null si ese día no se ha vendido nunca. */
    val mediaPorDiaSemana: List<Double?> = (1..7).map { dia ->
        diasAbiertos[dia]?.let { n -> porDia.filterKeys { it.dayOfWeek.isoDayNumber == dia }.values.sum() / n }
    }

    /** Lo vendido en cada hora del día, de 0 a 23. */
    val porHora: List<Double> = (0..23).map { h ->
        CalculoVenta.aEuros(ventas.filter { it.momento.hour == h }.sumOf { it.centimos })
    }

    /** Venta media por día de la semana (lunes primero) y hora. */
    val mapaSemana: List<List<Double>> = ventas.groupBy { it.momento.date.dayOfWeek.isoDayNumber to it.momento.hour }
        .mapValues { (_, v) -> CalculoVenta.aEuros(v.sumOf { it.centimos }) }
        .let { suma -> (1..7).map { d -> (0..23).map { h -> (suma[d to h] ?: 0.0) / (diasAbiertos[d] ?: 1) } } }

    /** Horas entre la primera y la última con ventas. */
    val horario: IntRange? = ventas.takeIf { it.isNotEmpty() }
        ?.let { v -> v.minOf { it.momento.hour }..v.maxOf { it.momento.hour } }

    /** Ventas guardadas antes de que cada producto tuviera su IVA: no se pueden desglosar. */
    val sinDesgloseIva = CalculoVenta.aEuros(ventas.filter { !it.conIva }.sumOf { it.centimos })

    val iva: List<DesgloseIva> = ventas.filter { it.conIva }
        .flatMap { v ->
            CalculoVenta.calcular(v.lineas.map { CalculoVenta.Linea(CalculoVenta.aEuros(it.centimos), 1, it.iva!!) }).desglose
        }
        .groupBy { it.porcentaje }
        .map { (tipo, d) -> DesgloseIva(tipo, euros(d.map { it.base }), euros(d.map { it.cuota })) }
        .filter { it.base != 0.0 }
        .sortedByDescending { it.porcentaje }

    private val Venta.conIva get() = lineas.all { it.iva != null }

    /** Suma y número de ventas entre dos momentos, ambos incluidos. */
    fun entre(desde: LocalDateTime, hasta: LocalDateTime): Pair<Double, Int> {
        val v = ventas.filter { it.momento in desde..hasta }
        return CalculoVenta.aEuros(v.sumOf { it.centimos }) to v.size
    }

    private fun agrupar(id: (Venta) -> Int?, nombre: (Venta) -> String): List<Grupo> =
        ventas.filter { id(it) != null }.groupBy { id(it)!! }.map { (clave, v) ->
            Grupo(clave, nombre(v.last()), CalculoVenta.aEuros(v.sumOf { it.centimos }), v.size,
                v.sumOf { venta -> venta.lineas.sumOf { it.unidades } })
        }.sortedByDescending { it.total }

    private fun agruparLineas(id: (Linea) -> Int, nombre: (Linea) -> String): List<Grupo> =
        ventas.flatMap { v -> v.lineas.filter { it.unidades > 0 }.map { v.dato.id to it } }
            .groupBy { (_, linea) -> id(linea) }
            .map { (clave, l) ->
                Grupo(clave, nombre(l.last().second), CalculoVenta.aEuros(l.sumOf { it.second.centimos }),
                    l.distinctBy { it.first }.size, l.sumOf { it.second.unidades })
            }.sortedByDescending { it.total }

    private companion object {
        const val SIN_CATEGORIA = "Sin categoría"

        fun euros(importes: List<Double>) = CalculoVenta.aEuros(importes.sumOf { CalculoVenta.aCentimos(it) })

        /** Reparte [total] en proporción a [pesos] sin perder ni un céntimo. */
        fun repartir(total: Long, pesos: List<Double>): List<Long> {
            val suma = pesos.sum()
            if (suma <= 0.0) return pesos.indices.map { if (it == 0) total else 0L }
            var acumulado = 0.0
            var repartido = 0L
            return pesos.mapIndexed { i, peso ->
                acumulado += peso
                val hasta = if (i == pesos.lastIndex) total else CalculoVenta.aCentimos(total * acumulado / suma / 100)
                (hasta - repartido).also { repartido = hasta }
            }
        }
    }
}

internal val VentaResponse.momento: LocalDateTime get() = LocalDateTime.parse(fecha.take(19))

/** Tanto por ciento de cambio; null si no había nada con lo que comparar. */
internal fun variacion(actual: Double, anterior: Double?): Int? =
    if (anterior == null || anterior <= 0.0) null else ((actual - anterior) / anterior * 100).roundToInt()

private fun LocalDate.inicio() = LocalDateTime(this, LocalTime(0, 0))
private fun LocalDate.final() = LocalDateTime(this, LocalTime(23, 59, 59, 999_999_999))

/** Columnas de la evolución: por horas si es un día, y por días, semanas o meses según lo largo que sea. */
internal fun evolucion(periodo: Periodo, actual: Estadisticas, previas: Estadisticas?): List<Tramo> {
    val rango = periodo.rango
    val anterior = periodo.anterior

    fun tramo(corto: String, largo: String, desde: LocalDateTime, hasta: LocalDateTime, previo: Pair<LocalDateTime, LocalDateTime>?): Tramo {
        val (total, n) = actual.entre(desde, hasta)
        return Tramo(corto, largo, total, n, previo?.let { (d, h) -> previas?.entre(d, h)?.first })
    }

    if (rango.dias == 1) {
        val horas = listOfNotNull(actual.horario, previas?.horario)
        val desde = horas.minOfOrNull { it.first } ?: 9
        val hasta = horas.maxOfOrNull { it.last } ?: 21
        fun hora(dia: LocalDate, h: Int) = LocalDateTime(dia, LocalTime(h, 0)) to LocalDateTime(dia, LocalTime(h, 59, 59, 999_999_999))
        return (desde..hasta).map { h ->
            val (d, f) = hora(rango.desde, h)
            tramo("$h h", "De $h a ${h + 1} h", d, f, anterior?.let { hora(it.desde, h) })
        }
    }

    if (rango.dias <= Periodo.DIAS_POR_SEMANAS) return (0 until rango.dias).map { i ->
        val dia = rango.desde.mas(i)
        val previo = anterior?.desde?.mas(i)?.takeIf { it in anterior }
        val corto = if (rango.dias <= 7) "${DIAS[dia.dayOfWeek.isoDayNumber - 1].take(3)} ${dia.dayOfMonth}"
                    else if (periodo.tipo == TipoPeriodo.MES) "${dia.dayOfMonth}" else dia.corta()
        tramo(corto, dia.larga().replaceFirstChar { it.uppercase() }, dia.inicio(), dia.final(), previo?.let { it.inicio() to it.final() })
    }

    val porSemanas = periodo.tipo == TipoPeriodo.FECHAS && rango.dias <= 200
    val cortes = generateSequence(rango.desde) { d ->
        if (porSemanas) d.mas(7) else LocalDate(d.year, d.monthNumber, 1).plus(1, DateTimeUnit.MONTH)
    }.takeWhile { it <= rango.hasta }.toList()
    return cortes.mapIndexed { i, desde ->
        val hasta = cortes.getOrNull(i + 1)?.mas(-1) ?: rango.hasta
        val previo = anterior?.let {
            desde.minus(1, DateTimeUnit.YEAR).inicio() to
                (cortes.getOrNull(i + 1)?.minus(1, DateTimeUnit.YEAR)?.mas(-1) ?: it.hasta).final()
        }
        val mes = MESES[desde.monthNumber - 1]
        if (porSemanas) tramo(desde.corta(), "Del ${desde.corta()} al ${hasta.corta()}", desde.inicio(), hasta.final(), previo)
        else tramo(mes.take(3), "${mes.replaceFirstChar { it.uppercase() }} de ${desde.year}", desde.inicio(), hasta.final(), previo)
    }
}

/** Lo que se acaba en [margen] días o menos si se sigue vendiendo como en este periodo. Lo más urgente, primero. */
internal fun porReponer(catalogo: List<ProductoResponse>, actual: Estadisticas, dias: Int, margen: Int = 7): List<Reposicion> {
    val vendidas = actual.productos.associate { it.id to it.unidades }
    return catalogo.filter { it.activo != false }.mapNotNull { p ->
        val ritmo = (vendidas[p.id] ?: return@mapNotNull null).toDouble() / dias
        val quedan = ceil(p.stock.coerceAtLeast(0) / ritmo).toInt()
        if (quedan <= margen) Reposicion(p, quedan) else null
    }.sortedBy { it.diasRestantes }
}

/** Productos con existencias que no se han vendido ni una vez; primero los que más dinero tienen parado. */
internal fun sinVender(catalogo: List<ProductoResponse>, actual: Estadisticas): List<ProductoResponse> {
    val vendidos = actual.productos.map { it.id }.toSet()
    return catalogo.filter { it.activo != false && it.stock > 0 && it.id !in vendidos }
        .sortedByDescending { it.precio * it.stock }
}
