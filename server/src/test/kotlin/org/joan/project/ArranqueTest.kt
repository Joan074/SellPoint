package org.joan.project

import io.ktor.client.call.*
import io.ktor.http.*
import io.ktor.server.application.*
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.joan.project.db.*
import org.joan.project.db.entidades.CierreCajaRequest
import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.db.entidades.ResumenCajaResponse
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.db.seguridad.Password
import org.junit.Test
import kotlin.test.*

class ArranqueTest {
    private fun ponerClave(clave: String) = transaction {
        Empleados.update({ Empleados.usuario eq "admin" }) { it[contraseña] = Password.hash(clave) }
    }

    private fun claveActualEs(clave: String) = transaction {
        Password.verify(clave, Empleados.selectAll().where { Empleados.usuario eq "admin" }.single()[Empleados.contraseña])
    }

    @Test
    fun `ADMIN_PASSWORD sustituye la clave de fabrica pero respeta una propia`() = conServidor {
        lateinit var app: Application
        io.ktor.server.testing.testApplication { application { app = this }; startApplication() }

        ponerClave("admin")
        asegurarAdmin(app, null)
        assertTrue(claveActualEs("admin"), "sin ADMIN_PASSWORD solo avisa")
        asegurarAdmin(app, "nueva-clave-larga")
        assertEquals(HttpStatusCode.Unauthorized, admin.get("/empleados/yo").status)
        assertTrue(claveActualEs("nueva-clave-larga"))
        asegurarAdmin(app, "otra-distinta-larga")
        assertTrue(claveActualEs("nueva-clave-larga"), "no pisa una contraseña ya cambiada")
        assertFailsWith<IllegalArgumentException> { asegurarAdmin(app, "corta") }
        ponerClave(CLAVE_ADMIN)
    }

    @Test
    fun `una base de datos anterior se actualiza conservando productos y ventas`() = conServidor {
        val p = admin.crearProducto(5.0)
        val venta = admin.vender(p to 1).body<VentaResponse>()
        val cierre = admin.post("/caja/cierres", CierreCajaRequest(20.0, 25.0)).body<CierreCajaResponse>()
        transaction {
            exec("DROP TABLE ${DetalleDevolucion.tableName}, ${Devoluciones.tableName}, ${MovimientosCaja.tableName}")
            listOf(
                Productos.ivaPorcentaje, DetalleVenta.ivaPorcentaje, Ventas.fechaAnulacion, Ventas.claveIdempotencia,
                CierresCaja.entradas, CierresCaja.salidas, CierresCaja.fondoSiguiente
            ).forEach { exec("ALTER TABLE ${it.table.nameInDatabaseCase()} DROP COLUMN ${it.name}") }
        }

        DatabaseFactory.crearEsquema()
        DatabaseFactory.crearEsquema() // un segundo arranque no debe fallar

        assertEquals(21.0, admin.get("/producto/${p.id}").body<ProductoResponse>().ivaPorcentaje)
        val antigua = admin.get("/ventas/${venta.id}").body<VentaResponse>()
        assertEquals(5.0, antigua.total)
        assertNull(antigua.items.single().ivaPorcentaje)
        assertEquals(cierre, admin.get("/caja/cierres").body<List<CierreCajaResponse>>().first())
        assertNull(admin.get("/caja/actual").body<ResumenCajaResponse>().fondoAnterior)
        assertEquals(HttpStatusCode.Created, admin.vender(p to 1).status)
    }

    @Test
    fun `ninguna tabla queda abierta a la API publica de Supabase`() = conServidor {
        val abiertas = transaction {
            exec("SELECT count(*) FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND NOT relrowsecurity") {
                it.next(); it.getInt(1)
            }
        }
        assertEquals(0, abiertas)
    }
}
