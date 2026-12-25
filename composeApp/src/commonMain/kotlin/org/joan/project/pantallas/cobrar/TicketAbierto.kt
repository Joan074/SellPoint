package org.joan.project.pantallas.cobrar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.ClienteResponse
import org.joan.project.db.entidades.LineaVenta
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.db.entidades.VentaRequest

/** Cada ticket abierto lleva sus líneas, cliente, descuento y efectivo. */
internal class TicketAbierto {
    val lineas = mutableStateListOf<LineaVenta>()
    var descuentoPct by mutableStateOf(0.0)   // % 0..100
    var descuentoEur by mutableStateOf(0.0)
    var efectivo by mutableStateOf<Double?>(null)
    var cliente by mutableStateOf<ClienteResponse?>(null)

    /** Línea sobre la que actúan las teclas + − y Supr. */
    var seleccion by mutableStateOf(0)
        private set

    /** Último intento de cobro: si se reintenta igual, se reutiliza su clave y no se duplica la venta. */
    var intento: VentaRequest? = null

    /** Suma el producto a su línea, o la crea, y la deja seleccionada. */
    fun agregar(producto: ProductoResponse, unidades: Int = 1) {
        val i = lineas.indexOfFirst { it.producto.id == producto.id }
        if (i >= 0) {
            cambiarCantidad(i, unidades)
        } else {
            lineas += LineaVenta(producto = producto, cantidad = unidades)
            seleccion = lineas.lastIndex
        }
    }

    /** Suma o resta unidades; al llegar a cero la línea desaparece. */
    fun cambiarCantidad(indice: Int, diferencia: Int) {
        val linea = lineas.getOrNull(indice) ?: return
        val cantidad = linea.cantidad + diferencia
        if (cantidad <= 0) return quitar(indice)
        lineas[indice] = linea.copy(cantidad = cantidad)
        seleccion = indice
    }

    fun quitar(indice: Int) {
        if (indice !in lineas.indices) return
        lineas.removeAt(indice)
        if (indice < seleccion) seleccion--
        seleccionar(seleccion)
    }

    fun seleccionar(indice: Int) {
        seleccion = indice.coerceIn(0, lineas.lastIndex.coerceAtLeast(0))
    }

    /** PVP, con el IVA incluido. */
    val subtotal: Double get() = lineas.sumOf { it.subtotal }

    val descuento: Double get() {
        val base = subtotal
        val porPct = base * (descuentoPct.coerceIn(0.0, 100.0) / 100.0)
        return CalculoVenta.aEuros(
            CalculoVenta.aCentimos((porPct + descuentoEur).coerceIn(0.0, base.coerceAtLeast(0.0)))
        )
    }

    val total: Double get() =
        CalculoVenta.aEuros(CalculoVenta.aCentimos(subtotal) - CalculoVenta.aCentimos(descuento))
}
