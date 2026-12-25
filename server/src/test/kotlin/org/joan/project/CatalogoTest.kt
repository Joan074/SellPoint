package org.joan.project

import io.ktor.client.call.*
import io.ktor.http.*
import org.joan.project.db.entidades.*
import org.junit.Test
import kotlin.test.*

class CatalogoTest {

    private fun ProductoResponse.aRequest(codigo: String? = codigoBarras, iva: Double? = null) =
        ProductoRequest(nombre, precio, stock, categoria.id, proveedor.id, codigo, imagenUrl, iva)

    @Test
    fun `alta, edicion y baja de producto conservando el IVA`() = conServidor {
        val p = admin.crearProducto(1.20, stock = 10, iva = 4.0)
        assertEquals(4.0, p.ivaPorcentaje)
        assertEquals(21.0, admin.crearProducto(1.0).ivaPorcentaje)
        val editado = admin.put("/producto/${p.id}", p.copy(nombre = "Otro", precio = 3.5).aRequest())
        assertEquals(HttpStatusCode.OK, editado.status)
        editado.body<ProductoResponse>().let {
            assertEquals("Otro", it.nombre); assertEquals(3.5, it.precio); assertEquals(4.0, it.ivaPorcentaje)
        }
        assertEquals(10.0, admin.put("/producto/${p.id}", p.aRequest(iva = 10.0)).body<ProductoResponse>().ivaPorcentaje)
        assertEquals(HttpStatusCode.OK, admin.delete("/producto/${p.id}").status)
        assertEquals(HttpStatusCode.NotFound, admin.get("/producto/${p.id}").status)
    }

    @Test
    fun `codigo de barras duplicado da 409 y se puede borrar el codigo`() = conServidor {
        val a = admin.crearProducto(1.0)
        val b = admin.crearProducto(1.0)
        assertEquals(HttpStatusCode.OK, admin.put("/producto/${a.id}", a.aRequest("840001")).status)
        assertEquals(HttpStatusCode.Conflict, admin.put("/producto/${b.id}", b.aRequest("840001")).status)
        assertEquals(HttpStatusCode.Conflict, admin.post("/producto", b.aRequest("840001")).status)
        assertNull(admin.put("/producto/${a.id}", a.aRequest(null)).body<ProductoResponse>().codigoBarras)
        assertEquals(HttpStatusCode.BadRequest, admin.post("/producto", b.copy(precio = -1.0).aRequest()).status)
    }

    @Test
    fun `gestion de clientes`() = conServidor {
        val cajero = nuevoCajero()
        val creado = cajero.post("/clientes", ClienteRequest(" Ana ", " ")).body<ClienteResponse>()
        assertEquals("Ana", creado.nombre)
        assertNull(creado.telefono)
        val editado = cajero.put("/clientes/${creado.id}", ClienteRequest("Ana", "600111222")).body<ClienteResponse>()
        assertTrue(editado in cajero.get("/clientes").body<List<ClienteResponse>>())
        assertEquals(HttpStatusCode.BadRequest, cajero.post("/clientes", ClienteRequest(" ", null)).status)
        assertEquals(HttpStatusCode.Forbidden, cajero.delete("/clientes/${creado.id}").status)

        val venta = cajero.vender(admin.crearProducto(1.0) to 1, clienteId = creado.id).body<VentaResponse>()
        assertEquals("Ana", venta.cliente?.nombre)
        assertEquals(listOf(venta), admin.get("/ventas/cliente/${creado.id}").body<List<VentaResponse>>())
        assertEquals(HttpStatusCode.Conflict, admin.delete("/clientes/${creado.id}").status)
        val otro = admin.post("/clientes", ClienteRequest("Luis", null)).body<ClienteResponse>()
        assertEquals(HttpStatusCode.OK, admin.delete("/clientes/${otro.id}").status)
        assertEquals(HttpStatusCode.NotFound, admin.get("/clientes/${otro.id}").status)
    }

    @Test
    fun `editar un producto no pisa las ventas hechas mientras tanto`() = conServidor {
        val p = admin.crearProducto(1.0, stock = 10)
        admin.vender(p to 3)
        val soloNombre = p.aRequest().copy(nombre = "Renombrado", stockAnterior = 10)
        assertEquals(7, admin.put("/producto/${p.id}", soloNombre).body<ProductoResponse>().stock)
        // Entran 5 unidades: quien edita vio 10 y escribe 15
        val reposicion = p.aRequest().copy(stock = 15, stockAnterior = 10)
        assertEquals(12, admin.put("/producto/${p.id}", reposicion).body<ProductoResponse>().stock)
    }

    @Test
    fun `los cambios en grupo se aplican a todos o a ninguno`() = conServidor {
        val a = admin.crearProducto(1.0, stock = 10, iva = 21.0)
        val b = admin.crearProducto(2.35, stock = 5, iva = 21.0)
        val otro = admin.crearProducto(9.0)
        suspend fun cambiar(cambio: CambioProductosRequest) = admin.put("/producto/cambios", cambio)
        val ids = listOf(a.id, b.id)

        val subidos = cambiar(CambioProductosRequest(ids, ivaPorcentaje = 10.0, variacionPrecio = 5.0))
            .body<List<ProductoResponse>>().associateBy { it.id }
        assertEquals(1.05, subidos[a.id]?.precio)
        assertEquals(2.47, subidos[b.id]?.precio) // 2,4675 redondeado
        assertEquals(setOf(10.0), subidos.values.map { it.ivaPorcentaje }.toSet())
        assertEquals(a.stock to a.nombre, subidos[a.id]?.let { it.stock to it.nombre })
        assertEquals(otro, admin.get("/producto/${otro.id}").body<ProductoResponse>())

        // El stock se suma a lo que haya ahora, no a lo que se veía
        admin.vender(a to 3)
        assertEquals(12, cambiar(CambioProductosRequest(listOf(a.id), sumarStock = 5)).body<List<ProductoResponse>>().single().stock)

        val conInexistente = CambioProductosRequest(listOf(a.id, 999_999), precio = 50.0)
        assertEquals(HttpStatusCode.Conflict, cambiar(conInexistente).status)
        for (malo in listOf(
            CambioProductosRequest(emptyList(), precio = 1.0), CambioProductosRequest(ids, precio = -1.0),
            CambioProductosRequest(ids, ivaPorcentaje = 101.0), CambioProductosRequest(ids, variacionPrecio = -95.0),
            CambioProductosRequest(ids, categoriaId = 999_999), CambioProductosRequest(ids, proveedorId = 999_999)
        )) assertEquals(HttpStatusCode.BadRequest, cambiar(malo).status, "$malo")
        assertEquals(1.05, admin.get("/producto/${a.id}").body<ProductoResponse>().precio)
        assertEquals(HttpStatusCode.Forbidden, nuevoCajero().put("/producto/cambios", CambioProductosRequest(ids, precio = 0.01)).status)
    }
}
