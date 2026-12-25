package org.joan.project.db.entidades

import kotlinx.serialization.Serializable

@Serializable
data class ItemDevolucionRequest(val productoId: Int, val cantidad: Int)

@Serializable
data class DevolucionRequest(
    val items: List<ItemDevolucionRequest>,
    val motivo: String? = null,
    val reponerStock: Boolean = true
)

/** Dinero que entra en el cajón o sale de él sin ser una venta. [importe] va siempre en positivo. */
@Serializable
data class MovimientoCajaRequest(
    val entrada: Boolean,
    val importe: Double,
    val motivo: String,
    /** La misma en cada reintento, para que un corte de conexión no lo apunte dos veces. */
    val claveIdempotencia: String? = null
)

@Serializable
data class MovimientoCajaResponse(
    val id: Int,
    val fecha: String,
    val entrada: Boolean,
    val importe: Double,
    val motivo: String,
    val empleado: String
)

/** Lo cobrado desde el último cierre, ya descontadas anulaciones y devoluciones. */
@Serializable
data class ResumenCajaResponse(
    val desde: String,
    val hasta: String,
    val numeroVentas: Int,
    val efectivo: Double,
    val tarjeta: Double,
    val bizum: Double,
    val anulado: Double,
    val devuelto: Double,
    val entradas: Double = 0.0,
    val salidas: Double = 0.0,
    val movimientos: List<MovimientoCajaResponse> = emptyList(),
    /** Lo que se dejó en el cajón en el último cierre; null si no se apuntó. */
    val fondoAnterior: Double? = null,
    /** Identifica estas cifras: se devuelve al cerrar para no guardar otras distintas de las vistas. */
    val marca: String? = null
) {
    val total: Double
        get() = CalculoVenta.aEuros(listOf(efectivo, tarjeta, bizum).sumOf { CalculoVenta.aCentimos(it) })

    /** Lo que tiene que haber en el cajón si se empezó con [fondo]. */
    fun efectivoEsperado(fondo: Double): Double = CalculoVenta.aEuros(
        listOf(fondo, efectivo, entradas).sumOf { CalculoVenta.aCentimos(it) } - CalculoVenta.aCentimos(salidas)
    )
}

@Serializable
data class CierreCajaRequest(
    val fondoInicial: Double,
    val efectivoContado: Double,
    val nota: String? = null,
    /** Lo que se deja en el cajón para el día siguiente; el resto se retira. */
    val fondoSiguiente: Double? = null,
    val marca: String? = null
)

@Serializable
data class CierreCajaResponse(
    val id: Int,
    val empleado: String,
    val resumen: ResumenCajaResponse,
    val fondoInicial: Double,
    val efectivoEsperado: Double,
    val efectivoContado: Double,
    val diferencia: Double,
    val nota: String? = null,
    val fondoSiguiente: Double? = null
) {
    val retirado: Double?
        get() = fondoSiguiente?.let {
            CalculoVenta.aEuros(CalculoVenta.aCentimos(efectivoContado) - CalculoVenta.aCentimos(it))
        }
}
