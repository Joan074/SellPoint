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
    val devuelto: Double
) {
    val total: Double
        get() = CalculoVenta.aEuros(listOf(efectivo, tarjeta, bizum).sumOf { CalculoVenta.aCentimos(it) })
}

@Serializable
data class CierreCajaRequest(
    val fondoInicial: Double,
    val efectivoContado: Double,
    val nota: String? = null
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
    val nota: String? = null
)
