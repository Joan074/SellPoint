package org.joan.project

import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.pantallas.productos.*
import org.joan.project.viewmodel.PRODUCTOS_DEMO
import kotlin.test.*

class EstadoProductosTest {
    private fun nombres(preparar: EstadoProductos.() -> Unit) =
        EstadoProductos().apply(preparar).filtrar(PRODUCTOS_DEMO).map { it.nombre }

    @Test
    fun seBuscaSinAcentosYPorCodigo() {
        assertEquals(listOf("Jamón Serrano 100g"), nombres { busqueda = " JAMON " })
        assertEquals(listOf("Coca-Cola 33cl"), nombres { busqueda = "8410076470014" })
        assertEquals(PRODUCTOS_DEMO.size, nombres { }.size)
    }

    @Test
    fun losAvisosFiltranYSeCombinanConLaCategoria() {
        assertEquals(PRODUCTOS_DEMO.count { it.codigoBarras == null }, nombres { aviso = Aviso.SIN_CODIGO }.size)
        assertEquals(listOf("Fanta Limón 33cl"), nombres { aviso = Aviso.POCO_STOCK; categoria = "Bebidas" })
        assertEquals(emptyList(), nombres { aviso = Aviso.SIN_PRECIO })
    }

    @Test
    fun ordenarDosVecesInvierteElOrden() {
        val estado = EstadoProductos().apply { ordenarPor(Orden.PRECIO) }
        val precios = estado.filtrar(PRODUCTOS_DEMO).map { it.precio }
        assertEquals(precios.sorted(), precios)
        estado.ordenarPor(Orden.PRECIO)
        assertEquals(precios.sortedDescending(), estado.filtrar(PRODUCTOS_DEMO).map { it.precio })
    }

    @Test
    fun soloSeAceptanNumerosClaros() {
        assertEquals(listOf(1.5, 1.5, 2.0, 0.75), listOf("1,50", " 1.5 ", "2", ",75").map(::leerPrecio))
        for (malo in listOf("", "-1", "1.250", "1.250,00", "1e3", "NaN", "abc", "1,2,3")) assertNull(leerPrecio(malo), malo)
        assertEquals(listOf(12, -3, null, null), listOf("12", "-3", "1,5", "").map(::leerStock))
        assertEquals(listOf(-5.0, 2.5, null), listOf("-5", "2,5", "-").map(::leerPorcentaje))
    }

    @Test
    fun laVariacionDePrecioRedondeaAlCentimo() {
        assertEquals(1.05, CalculoVenta.precioConVariacion(1.0, 5.0))
        assertEquals(2.47, CalculoVenta.precioConVariacion(2.35, 5.0))
        assertEquals(0.90, CalculoVenta.precioConVariacion(1.0, -10.0))
        assertEquals(0.0, CalculoVenta.precioConVariacion(0.0, 50.0))
    }
}
