package org.joan.project.db.entidades

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.floor

/** Base y cuota de un tipo de IVA dentro de una venta. */
@Serializable
data class DesgloseIva(
    val porcentaje: Double,
    val base: Double,
    val cuota: Double
)

/**
 * Único lugar donde se calculan los importes de una venta. Lo usan el servidor y el cliente,
 * así que lo que se ve en pantalla, lo que se imprime y lo que se guarda siempre coincide.
 *
 * Los precios son PVP (IVA incluido) y las cuentas se hacen en céntimos enteros.
 */
object CalculoVenta {

    const val IVA_POR_DEFECTO = 21.0
    val TIPOS_IVA = listOf(21.0, 10.0, 4.0, 0.0)

    data class Linea(val precio: Double, val cantidad: Int, val ivaPorcentaje: Double)

    data class LineaCalculada(val bruto: Long, val descuento: Long, val iva: Long) {
        val neto: Long get() = bruto - descuento
    }

    /** Importes en céntimos. Siempre se cumple: total = bruto - descuento = base + iva. */
    data class Resultado(
        val lineas: List<LineaCalculada>,
        val bruto: Long,
        val descuento: Long,
        val base: Long,
        val iva: Long,
        val desglose: List<DesgloseIva>
    ) {
        val total: Long get() = bruto - descuento
    }

    /** Cambio a devolver; negativo si lo entregado no llega. */
    fun cambio(entregado: Double, total: Double): Double = aEuros(aCentimos(entregado) - aCentimos(total))

    fun aCentimos(euros: Double): Long {
        val c = floor(abs(euros) * 100 + 0.5 + 1e-7).toLong()
        return if (euros < 0) -c else c
    }

    fun aEuros(centimos: Long): Double = centimos / 100.0

    val VARIACION_PRECIO = -90.0..500.0

    /** Precio tras subirlo un [porcentaje] (o bajarlo, si es negativo), redondeado al céntimo. */
    fun precioConVariacion(precio: Double, porcentaje: Double): Double =
        aEuros(aCentimos(aCentimos(precio) * (100 + porcentaje) / 10_000))

    /** El descuento global se reparte entre las líneas en proporción a su importe. */
    fun calcular(lineas: List<Linea>, descuento: Double = 0.0): Resultado {
        val brutos = lineas.map { aCentimos(it.precio) * it.cantidad }
        val bruto = brutos.sum()
        val desc = aCentimos(descuento).coerceIn(0L, bruto.coerceAtLeast(0L))

        var acumulado = 0L
        var repartido = 0L
        val calculadas = lineas.mapIndexed { i, linea ->
            acumulado += brutos[i]
            val hasta = if (bruto == 0L) 0L else desc * acumulado / bruto
            val descLinea = hasta - repartido
            repartido = hasta
            val neto = brutos[i] - descLinea
            LineaCalculada(brutos[i], descLinea, neto - baseDe(neto, linea.ivaPorcentaje))
        }

        val desglose = lineas.indices
            .groupBy { lineas[it].ivaPorcentaje }
            .entries
            .sortedByDescending { it.key }
            .map { (tipo, indices) ->
                val neto = indices.sumOf { calculadas[it].neto }
                Triple(tipo, baseDe(neto, tipo), neto)
            }

        val base = desglose.sumOf { it.second }
        return Resultado(
            lineas = calculadas,
            bruto = bruto,
            descuento = desc,
            base = base,
            iva = bruto - desc - base,
            desglose = desglose.map { (tipo, b, neto) -> DesgloseIva(tipo, aEuros(b), aEuros(neto - b)) }
        )
    }

    /**
     * Céntimos a devolver por [aDevolver] unidades de una línea. Devolver una línea por partes
     * suma exactamente lo que se cobró por ella.
     */
    fun importeDevolucion(netoLinea: Long, cantidad: Int, yaDevueltas: Int, aDevolver: Int): Long =
        netoLinea * (yaDevueltas + aDevolver) / cantidad - netoLinea * yaDevueltas / cantidad

    private fun baseDe(neto: Long, ivaPorcentaje: Double): Long {
        val divisor = 10_000L + aCentimos(ivaPorcentaje)
        return (neto * 20_000L + divisor) / (2 * divisor)
    }
}
