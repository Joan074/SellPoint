package org.joan.project

import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.joan.project.db.Tokens
import org.joan.project.db.entidades.*
import org.junit.Test
import kotlin.test.*

class SeguridadTest {

    @Test
    fun `login correcto, incorrecto y usuario inexistente`() = conServidor {
        assertEquals(HttpStatusCode.OK, http.login("admin", CLAVE_ADMIN).status)
        assertEquals(HttpStatusCode.Unauthorized, http.login("admin", "mala").status)
        assertEquals(HttpStatusCode.Unauthorized, http.login("noexiste", "mala").status)
        assertEquals(HttpStatusCode.Unauthorized, http.login("admin", "admin").status)
    }

    @Test
    fun `sin sesion solo responde el health check`() = conServidor {
        assertEquals(HttpStatusCode.OK, http.get("/health").status)
        listOf("/producto", "/ventas", "/clientes", "/empleados", "/caja/actual", "/reporte/hoy").forEach {
            assertEquals(HttpStatusCode.Unauthorized, http.get(it).status, it)
        }
        assertEquals(HttpStatusCode.NotFound, http.get("/debug/productos").status)
    }

    @Test
    fun `cerrar sesion invalida el token`() = conServidor {
        val s = http.sesion("admin", CLAVE_ADMIN)
        val yo = s.get("/empleados/yo")
        assertEquals(HttpStatusCode.OK, yo.status)
        assertEquals("admin", yo.body<EmpleadoResponse>().usuario)
        assertEquals(HttpStatusCode.OK, s.post("/auth/logout").status)
        assertEquals(HttpStatusCode.Unauthorized, s.get("/empleados/yo").status)
    }

    @Test
    fun `el token no se guarda en claro`() = conServidor {
        val guardados = transaction { Tokens.selectAll().map { it[Tokens.token] } }
        assertTrue(guardados.isNotEmpty())
        assertFalse(admin.token in guardados)
    }

    @Test
    fun `un cajero puede vender pero no administrar`() = conServidor {
        val p = admin.crearProducto(2.0)
        val cajero = nuevoCajero()
        assertEquals(HttpStatusCode.Created, cajero.vender(p to 1).status)
        assertEquals(HttpStatusCode.OK, cajero.get("/producto").status)
        val prohibidas = mapOf(
            "crear empleado" to cajero.post("/empleados", EmpleadoRequest("x", "x", "12345678", "ADMIN")),
            "listar empleados" to cajero.get("/empleados"),
            "cambiar precio" to cajero.put("/producto/${p.id}/precio", PrecioUpdateRequest(0.01)),
            "borrar producto" to cajero.delete("/producto/${p.id}"),
            "crear categoría" to cajero.post("/categorias", CategoriaRequest("x")),
            "reportes" to cajero.get("/reporte/hoy"),
            "precio especial" to cajero.post(
                "/ventas",
                VentaRequest(items = listOf(ItemVentaRequest(p.id, 1, precioEspecial = 0.01)), metodoPago = "EFECTIVO")
            )
        )
        prohibidas.forEach { (accion, r) -> assertEquals(HttpStatusCode.Forbidden, r.status, accion) }
    }

    @Test
    fun `la venta se asigna al empleado de la sesion y solo el puede anularla`() = conServidor {
        val p = admin.crearProducto(2.0)
        val (ana, luis) = nuevoCajero() to nuevoCajero()
        val idLuis = luis.get("/empleados/yo").body<EmpleadoResponse>().id
        val venta = ana.post(
            "/ventas",
            VentaRequest(empleadoId = idLuis, items = listOf(ItemVentaRequest(p.id, 1)), metodoPago = "BIZUM")
        ).body<VentaResponse>()
        assertEquals(ana.get("/empleados/yo").body<EmpleadoResponse>().id, venta.empleado.id)

        assertEquals(HttpStatusCode.Forbidden, luis.put("/ventas/${venta.id}/anular").status)
        val devolucion = DevolucionRequest(listOf(ItemDevolucionRequest(p.id, 1)))
        assertEquals(HttpStatusCode.Forbidden, ana.post("/ventas/${venta.id}/devoluciones", devolucion).status)
        assertEquals(HttpStatusCode.OK, ana.put("/ventas/${venta.id}/anular").status)
    }

    @Test
    fun `cambiar la contrasena o el rol surte efecto en las sesiones abiertas`() = conServidor {
        val cajero = nuevoCajero()
        val yo = cajero.get("/empleados/yo").body<EmpleadoResponse>()
        admin.put("/empleados/${yo.id}", EmpleadoRequest(yo.nombre, yo.usuario, null, "ADMIN"))
        assertEquals(HttpStatusCode.OK, cajero.get("/empleados").status)
        admin.put("/empleados/${yo.id}", EmpleadoRequest(yo.nombre, yo.usuario, "otra-clave-larga", "CAJERO"))
        assertEquals(HttpStatusCode.Unauthorized, cajero.get("/empleados/yo").status)
        assertEquals(HttpStatusCode.OK, http.login(yo.usuario, "otra-clave-larga").status)
    }

    @Test
    fun `no se borra al ultimo admin ni a un empleado con ventas`() = conServidor {
        val yo = admin.get("/empleados/yo").body<EmpleadoResponse>()
        assertEquals(HttpStatusCode.Conflict, admin.delete("/empleados/${yo.id}").status)
        val cajero = nuevoCajero()
        val id = cajero.get("/empleados/yo").body<EmpleadoResponse>().id
        cajero.vender(admin.crearProducto(1.0) to 1)
        assertEquals(HttpStatusCode.Conflict, admin.delete("/empleados/$id").status)
        val nuevo = nuevoCajero()
        val idNuevo = nuevo.get("/empleados/yo").body<EmpleadoResponse>().id
        assertEquals(HttpStatusCode.OK, admin.delete("/empleados/$idNuevo").status)
        assertEquals(HttpStatusCode.Unauthorized, nuevo.get("/empleados/yo").status)
    }

    @Test
    fun `tras cinco fallos se bloquea el login un minuto`() = conServidor {
        repeat(5) { assertEquals(HttpStatusCode.Unauthorized, http.login("victima", "mala").status) }
        assertEquals(HttpStatusCode.TooManyRequests, http.login("victima", "mala").status)
        assertEquals(HttpStatusCode.OK, http.login("admin", CLAVE_ADMIN).status)

        var reloj = 0L
        val limitador = LimitadorLogin(maxFallos = 2, ventanaMs = 1000) { reloj }
        repeat(2) { limitador.registrarFallo("a") }
        assertTrue(limitador.bloqueado("a"))
        reloj = 1000
        assertFalse(limitador.bloqueado("a"))
    }

    @Test
    fun `un usuario largo puede iniciar sesion`() = conServidor {
        val usuario = "u".repeat(60)
        admin.post("/empleados", EmpleadoRequest("Largo", usuario, CLAVE_CAJERO, "CAJERO"))
        assertEquals(HttpStatusCode.OK, http.login(usuario, CLAVE_CAJERO).status)
    }

    @Test
    fun `los errores van en JSON y no filtran detalles`() = conServidor {
        val r = admin.get("/producto/abc")
        assertEquals(HttpStatusCode.BadRequest, r.status)
        assertEquals("ID inválido", r.body<ErrorResponse>().mensaje)
        val malformado = http.post("/auth/login") {
            contentType(ContentType.Application.Json); setBody("{")
        }
        assertEquals(HttpStatusCode.BadRequest, malformado.status, malformado.bodyAsText())
    }
}
