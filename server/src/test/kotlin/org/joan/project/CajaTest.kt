package org.joan.project

import io.ktor.client.call.*
import io.ktor.http.*
import kotlinx.coroutines.*
import org.joan.project.db.entidades.*
import org.junit.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class CajaTest {

    @Test
    fun `el cierre cuadra ventas, anulaciones y devoluciones en su periodo`() = conServidor {
        val p = admin.crearProducto(10.0)
        suspend fun cerrar(fondo: Double, contado: Double) =
            admin.post("/caja/cierres", CierreCajaRequest(fondo, contado)).body<CierreCajaResponse>()
        suspend fun actual() = admin.get("/caja/actual").body<ResumenCajaResponse>()
        cerrar(0.0, 0.0)

        val vieja = admin.vender(p to 1).body<VentaResponse>()
        admin.vender(p to 2, metodo = "TARJETA")
        val anulada = admin.vender(p to 1).body<VentaResponse>()
        admin.put("/ventas/${anulada.id}/anular")
        val dosUds = admin.vender(p to 3).body<VentaResponse>()
        admin.post("/ventas/${dosUds.id}/devoluciones", DevolucionRequest(listOf(ItemDevolucionRequest(p.id, 1))))

        val r = actual()
        assertEquals(30.0, r.efectivo)   // 10 + (30 - 10 devueltos); la anulada queda en 0
        assertEquals(20.0, r.tarjeta)
        assertEquals(50.0, r.total)
        assertEquals(10.0, r.anulado)
        assertEquals(10.0, r.devuelto)
        assertEquals(3, r.numeroVentas)

        val cierre = cerrar(fondo = 100.0, contado = 129.5)
        assertEquals(130.0, cierre.efectivoEsperado)
        assertEquals(-0.5, cierre.diferencia)
        assertEquals(0.0, actual().total)

        // Anular después una venta ya cerrada saca el dinero de la caja actual
        admin.put("/ventas/${vieja.id}/anular")
        assertEquals(-10.0, actual().efectivo)
        assertEquals(cierre, admin.get("/caja/cierres").body<List<CierreCajaResponse>>().first())
    }

    @Test
    fun `entradas, salidas y fondo cuentan en el cierre siguiente`() = conServidor {
        val p = admin.crearProducto(10.0)
        val cajero = nuevoCajero()
        suspend fun actual() = cajero.get("/caja/actual").body<ResumenCajaResponse>()
        val primero = admin.post("/caja/cierres", CierreCajaRequest(0.0, 150.0, fondoSiguiente = 100.0)).body<CierreCajaResponse>()
        assertEquals(50.0, primero.retirado)
        assertEquals(100.0, actual().fondoAnterior)

        admin.vender(p to 5)
        val pago = MovimientoCajaRequest(false, 40.25, " Panadero ", "clave-pago-${primero.id}")
        val apunte = cajero.post("/caja/movimientos", pago).body<MovimientoCajaResponse>()
        assertEquals("Panadero", apunte.motivo)
        assertEquals(apunte, cajero.post("/caja/movimientos", pago).body<MovimientoCajaResponse>(), "un reintento no se apunta dos veces")
        assertEquals(HttpStatusCode.Conflict, cajero.post("/caja/movimientos", pago.copy(importe = 30.0)).status)
        cajero.post("/caja/movimientos", MovimientoCajaRequest(true, 20.0, "Cambio"))

        val r = actual()
        assertEquals(20.0, r.entradas)
        assertEquals(40.25, r.salidas)
        assertEquals(50.0, r.total, "los movimientos no son ventas")
        assertEquals(129.75, r.efectivoEsperado(100.0))

        val cierre = cajero.post("/caja/cierres", CierreCajaRequest(100.0, 129.75, null, 100.0, r.marca)).body<CierreCajaResponse>()
        assertEquals(0.0, cierre.diferencia)
        assertEquals(listOf("Panadero", "Cambio"), cierre.resumen.movimientos.map { it.motivo })
        assertEquals(emptyList(), actual().movimientos)

        val desde = java.time.LocalDate.now().atStartOfDay()
        val hoy = admin.get("/caja/cierres?desde=$desde&hasta=${desde.plusDays(2)}").body<List<CierreCajaResponse>>()
        assertEquals(cierre, hoy.first())
        assertEquals(primero, hoy.single { it.id == primero.id })
        assertEquals(0, admin.get("/caja/cierres?hasta=2000-01-01T00:00:00").body<List<CierreCajaResponse>>().size)
        assertEquals(HttpStatusCode.Forbidden, cajero.get("/caja/cierres").status)
    }

    @Test
    fun `no se cierra con cifras viejas ni dos veces`() = conServidor {
        val p = admin.crearProducto(10.0)
        suspend fun marca() = admin.get("/caja/actual").body<ResumenCajaResponse>().marca
        suspend fun cerrar(marca: String?) = admin.post("/caja/cierres", CierreCajaRequest(0.0, 0.0, marca = marca))
        cerrar(null)

        val vieja = marca()
        admin.vender(p to 1, metodo = "TARJETA")
        val rechazo = cerrar(vieja)
        assertEquals(HttpStatusCode.Conflict, rechazo.status)
        assertContains(rechazo.body<ErrorResponse>().mensaje, "mientras contabas")

        val buena = marca()
        val estados = coroutineScope { List(4) { async(Dispatchers.IO) { cerrar(buena) } }.awaitAll() }
        assertEquals(1, estados.count { it.status == HttpStatusCode.Created })
        estados.filter { it.status != HttpStatusCode.Created }.forEach {
            assertEquals(HttpStatusCode.Conflict, it.status)
            assertContains(it.body<ErrorResponse>().mensaje, "ya estaba cerrada")
        }
    }

    @Test
    fun `ninguna venta se pierde entre dos cierres`() = conServidor {
        val p = admin.crearProducto(1.0, stock = 1000)
        val inicio = admin.post("/caja/cierres", CierreCajaRequest(0.0, 0.0)).body<CierreCajaResponse>()
        coroutineScope {
            repeat(3) { launch(Dispatchers.IO) { repeat(15) { assertEquals(HttpStatusCode.Created, admin.vender(p to 1).status) } } }
            launch(Dispatchers.IO) { repeat(12) { assertEquals(HttpStatusCode.Created, admin.post("/caja/cierres", CierreCajaRequest(0.0, 0.0)).status) } }
        }
        admin.post("/caja/cierres", CierreCajaRequest(0.0, 0.0))
        val cierres = admin.get("/caja/cierres").body<List<CierreCajaResponse>>().filter { it.id > inicio.id }
        assertEquals(45, cierres.sumOf { it.resumen.numeroVentas })
    }

    @Test
    fun `rechaza importes negativos`() = conServidor {
        assertEquals(HttpStatusCode.BadRequest, admin.post("/caja/cierres", CierreCajaRequest(-1.0, 0.0)).status)
        assertEquals(HttpStatusCode.BadRequest, admin.post("/caja/cierres", CierreCajaRequest(0.0, 50.0, fondoSiguiente = 60.0)).status)
        for (malo in listOf(MovimientoCajaRequest(true, 0.0, "x"), MovimientoCajaRequest(true, -5.0, "x"), MovimientoCajaRequest(false, 5.0, " "))) {
            assertEquals(HttpStatusCode.BadRequest, admin.post("/caja/movimientos", malo).status)
        }
    }
}
