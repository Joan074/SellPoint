package org.joan.project

import io.ktor.client.call.*
import io.ktor.http.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.joan.project.db.Ventas
import org.joan.project.db.entidades.*
import org.junit.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class VentaTest {

    @Test
    fun `se guarda exactamente el PVP cobrado, con el IVA incluido`() = conServidor {
        val r = admin.vender(admin.crearProducto(10.0) to 1)
        assertEquals(HttpStatusCode.Created, r.status)
        val venta = r.body<VentaResponse>()
        assertEquals(10.0, venta.total)
        assertEquals(8.26, venta.subtotal)
        assertEquals(1.74, venta.iva)
        assertEquals("COMPLETADA", venta.estado)
        assertEquals(venta, admin.get("/ventas/${venta.id}").body())
    }

    @Test
    fun `cada producto aplica su tipo de IVA y el descuento se reparte`() = conServidor {
        val pan = admin.crearProducto(1.04, iva = 4.0)
        val refresco = admin.crearProducto(12.10, iva = 21.0)
        val sinDescuento = admin.vender(pan to 1, refresco to 1).body<VentaResponse>()
        assertEquals(
            listOf(DesgloseIva(21.0, 10.0, 2.10), DesgloseIva(4.0, 1.0, 0.04)),
            sinDescuento.desgloseIva
        )
        val conDescuento = admin.vender(pan to 1, refresco to 1, descuento = 3.14).body<VentaResponse>()
        assertEquals(10.0, conDescuento.total)
        assertEquals(3.14, conDescuento.descuento)
        assertEquals(1000, CalculoVenta.aCentimos(conDescuento.subtotal) + CalculoVenta.aCentimos(conDescuento.iva))
    }

    @Test
    fun `una venta anulada no suma y repone justo lo vendido, aunque faltara stock`() = conServidor {
        val p = admin.crearProducto(5.0, stock = 2)
        val antes = admin.get("/reporte/hoy").body<ReporteDiarioResponse>()
        val venta = admin.vender(p to 5).body<VentaResponse>()
        assertEquals(-3, admin.stock(p.id))
        assertEquals(antes.totalVentas + 25.0, admin.get("/reporte/hoy").body<ReporteDiarioResponse>().totalVentas, 0.001)

        val anulada = admin.put("/ventas/${venta.id}/anular").body<VentaResponse>()
        assertEquals("ANULADA", anulada.estado)
        assertEquals(0.0, anulada.importeNeto)
        assertEquals(2, admin.stock(p.id))
        admin.put("/ventas/${venta.id}/anular")
        assertEquals(2, admin.stock(p.id), "anular dos veces no repone dos veces")

        val despues = admin.get("/reporte/hoy").body<ReporteDiarioResponse>()
        assertEquals(antes.totalVentas, despues.totalVentas, 0.001)
        assertEquals(antes.cantidadVentas, despues.cantidadVentas)
    }

    @Test
    fun `reintentar con la misma clave no duplica la venta`() = conServidor {
        val p = admin.crearProducto(3.0, stock = 10)
        val primera = admin.vender(p to 1, clave = "clave-unica").body<VentaResponse>()
        val segunda = admin.vender(p to 1, clave = "clave-unica").body<VentaResponse>()
        assertEquals(primera.id, segunda.id)
        assertEquals(9, admin.stock(p.id))
        assertNotEquals(primera.id, admin.vender(p to 1, clave = "otra").body<VentaResponse>().id)
    }

    private suspend fun Sesion.serie(clave: String, tipo: String = "C") =
        post("/ventas/aparato", AparatoRequest(clave, tipo)).body<AparatoResponse>().serie

    private fun diferida(
        p: ProductoResponse, aparato: String, ticket: String, clave: String,
        fecha: LocalDateTime = LocalDateTime.now(), empleadoId: Int? = null, clienteId: Int? = null
    ) = VentaRequest(
        clienteId = clienteId, empleadoId = empleadoId, items = listOf(ItemVentaRequest(p.id, 2)), metodoPago = "EFECTIVO",
        claveIdempotencia = clave,
        sinConexion = VentaSinConexion(aparato, ticket, fecha.toString(), listOf(PrecioCobrado(p.id, p.precio, p.ivaPorcentaje)))
    )

    @Test
    fun `cada aparato tiene su serie y no cambia`() = conServidor {
        val (a, b) = List(2) { unico("aparato-de-prueba-largo") }
        val serie = admin.serie(a)
        assertEquals(serie, admin.serie(a))
        assertNotEquals(serie, admin.serie(b))
        assertEquals('M', admin.serie(unico("movil-de-prueba-largo"), "M").first())
    }

    @Test
    fun `una venta sin conexion conserva precio, hora, ticket y empleado`() = conServidor {
        val aparato = unico("aparato-de-prueba-largo")
        val serie = admin.serie(aparato)
        val p = admin.crearProducto(3.0, stock = 1)
        val cajero = nuevoCajero()
        val yo = cajero.get("/empleados/yo").body<EmpleadoResponse>()
        val hora = LocalDateTime.now().minusHours(1).withNano(0)
        admin.put("/producto/${p.id}", ProductoRequest(p.nombre, 9.0, 1, p.categoria.id, p.proveedor.id))
        admin.delete("/producto/${p.id}")

        val peticion = diferida(p, aparato, "$serie-000001", unico("k"), hora, yo.id, clienteId = 999_999)
        val r = admin.post("/ventas", peticion)
        assertEquals(HttpStatusCode.Created, r.status)
        val venta = r.body<VentaResponse>()
        assertEquals(6.0, venta.total)
        assertEquals("$serie-000001", venta.numeroTicket)
        assertEquals(hora, LocalDateTime.parse(venta.fecha))
        assertEquals(yo.id, venta.empleado.id)
        assertEquals(null, venta.cliente)
        assertEquals(venta.id, admin.post("/ventas", peticion).body<VentaResponse>().id, "reenviarla no la duplica")
    }

    @Test
    fun `si la primera respuesta se perdio, la venta se queda con el ticket del cliente`() = conServidor {
        val aparato = unico("aparato-de-prueba-largo")
        val serie = admin.serie(aparato)
        val p = admin.crearProducto(3.0, stock = 10)
        val clave = unico("k")
        val primera = admin.vender(p to 2, clave = clave).body<VentaResponse>()
        val segunda = admin.post("/ventas", diferida(p, aparato, "$serie-000001", clave)).body<VentaResponse>()
        assertEquals(primera.id, segunda.id)
        assertEquals("$serie-000001", segunda.numeroTicket)
        assertEquals(8, admin.stock(p.id))
    }

    @Test
    fun `no acepta tickets repetidos ni de otra serie`() = conServidor {
        val aparato = unico("aparato-de-prueba-largo")
        val serie = admin.serie(aparato)
        val p = admin.crearProducto(3.0, stock = 10)
        assertEquals(HttpStatusCode.Created, admin.post("/ventas", diferida(p, aparato, "$serie-000001", unico("k"))).status)
        assertEquals(HttpStatusCode.Conflict, admin.post("/ventas", diferida(p, aparato, "$serie-000001", unico("k"))).status)
        assertEquals(HttpStatusCode.BadRequest, admin.post("/ventas", diferida(p, aparato, "Z9-000002", unico("k"))).status)
        assertEquals(HttpStatusCode.Conflict, admin.post("/ventas", diferida(p, "desconocido-largo", "$serie-000002", unico("k"))).status)
        assertEquals(8, admin.stock(p.id))
    }

    @Test
    fun `la venta que llega con su caja ya cerrada cuenta en la siguiente, una sola vez`() = conServidor {
        suspend fun caja() = admin.get("/caja/actual").body<ResumenCajaResponse>()
        suspend fun cerrar() = assertEquals(HttpStatusCode.Created, admin.post("/caja/cierres", CierreCajaRequest(0.0, 0.0)).status)
        val aparato = unico("aparato-de-prueba-largo")
        val serie = admin.serie(aparato)
        val p = admin.crearProducto(3.0)
        val antes = LocalDateTime.now()
        cerrar()
        admin.post("/ventas", diferida(p, aparato, "$serie-000001", unico("k"), antes))
        assertEquals(6.0, caja().efectivo)
        admin.post("/ventas", diferida(p, aparato, "$serie-000002", unico("k")))
        assertEquals(12.0, caja().efectivo)
        cerrar()
        assertEquals(0.0, caja().efectivo)
    }

    @Test
    fun `rechaza cantidades, descuentos y metodos invalidos sin tocar nada`() = conServidor {
        val p = admin.crearProducto(10.0, stock = 10)
        val ventasAntes = transaction { Ventas.selectAll().count() }
        val casos = listOf(
            admin.vender(p to -5), admin.vender(p to 0), admin.vender(),
            admin.vender(p to 1, descuento = 10.01), admin.vender(p to 1, descuento = -1.0),
            admin.vender(p to 1, metodo = "CHEQUE"), admin.vender(p to 1, clienteId = 999_999)
        )
        casos.forEach { assertEquals(HttpStatusCode.BadRequest, it.status) }
        assertEquals(10, admin.stock(p.id))
        assertEquals(ventasAntes, transaction { Ventas.selectAll().count() })
    }

    @Test
    fun `si la venta falla a mitad no queda ni la venta ni el stock descontado`() = conServidor {
        val a = admin.crearProducto(1.0, stock = 10)
        val b = admin.crearProducto(1.0, stock = 10)
        val ventasAntes = transaction { Ventas.selectAll().count() }
        // La segunda línea viola la clave ajena de la promoción cuando la primera ya descontó stock
        val r = admin.post(
            "/ventas",
            VentaRequest(
                items = listOf(ItemVentaRequest(a.id, 1), ItemVentaRequest(b.id, 1, promocionId = 987654)),
                metodoPago = "EFECTIVO"
            )
        )
        assertEquals(HttpStatusCode.InternalServerError, r.status)
        assertEquals(10, admin.stock(a.id))
        assertEquals(ventasAntes, transaction { Ventas.selectAll().count() })
    }

    @Test
    fun `lineas repetidas del mismo producto se juntan`() = conServidor {
        val p = admin.crearProducto(2.0)
        val venta = admin.vender(p to 1, p to 2).body<VentaResponse>()
        assertEquals(3, venta.items.single().cantidad)
        assertEquals(6.0, venta.total)
    }

    @Test
    fun `devolver por partes suma lo cobrado y no permite devolver de mas`() = conServidor {
        val p = admin.crearProducto(3.33, stock = 10)
        val venta = admin.vender(p to 3, descuento = 1.0).body<VentaResponse>()
        assertEquals(8.99, venta.total)
        suspend fun devolver(n: Int) =
            admin.post("/ventas/${venta.id}/devoluciones", DevolucionRequest(listOf(ItemDevolucionRequest(p.id, n))))

        val parcial = devolver(1).body<VentaResponse>()
        assertEquals(1, parcial.items.single().cantidadDevuelta)
        assertEquals(HttpStatusCode.BadRequest, devolver(3).status)
        assertEquals(HttpStatusCode.Conflict, admin.put("/ventas/${venta.id}/anular").status)
        val completa = devolver(2).body<VentaResponse>()
        assertEquals(8.99, completa.devuelto)
        assertEquals(0.0, completa.importeNeto)
        assertEquals(10, admin.stock(p.id))
    }

    @Test
    fun `varias cajas vendiendo a la vez no pierden stock ni repiten ticket`() = conServidor {
        val p = admin.crearProducto(1.0, stock = 100)
        val respuestas = coroutineScope { List(8) { async { admin.vender(p to 1) } }.awaitAll() }
        assertEquals(List(8) { HttpStatusCode.Created }, respuestas.map { it.status })
        assertEquals(8, respuestas.map { it.body<VentaResponse>().numeroTicket }.toSet().size)
        assertEquals(92, admin.stock(p.id))
    }

    @Test
    fun `dos envios simultaneos con la misma clave crean una sola venta`() = conServidor {
        val p = admin.crearProducto(1.0, stock = 100)
        val clave = unico("simultanea")
        val respuestas = coroutineScope { List(4) { async { admin.vender(p to 1, clave = clave) } }.awaitAll() }
        assertEquals(1, respuestas.map { it.body<VentaResponse>().id }.toSet().size)
        assertEquals(99, admin.stock(p.id))
    }
}
