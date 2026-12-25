package org.joan.project

import io.ktor.client.call.*
import io.ktor.http.*
import org.joan.project.db.entidades.*
import org.junit.Test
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
    fun `rechaza importes negativos`() = conServidor {
        assertEquals(HttpStatusCode.BadRequest, admin.post("/caja/cierres", CierreCajaRequest(-1.0, 0.0)).status)
    }
}
