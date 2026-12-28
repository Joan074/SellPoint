package org.joan.project

import com.sun.net.httpserver.HttpServer
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.joan.project.db.Productos
import org.joan.project.db.entidades.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.*

class FotosTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)

    /** Imita a Supabase Storage: guarda los archivos en memoria y exige la clave. */
    private fun conAlmacen(clave: String? = "clave-secreta", bloque: suspend Entorno.(MutableMap<String, ByteArray>) -> Unit) {
        val archivos = ConcurrentHashMap<String, ByteArray>()
        val almacen = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        almacen.createContext("/storage/v1/object/productos/") { p ->
            val nombre = p.requestURI.path.substringAfterLast('/')
            val cuerpo = p.requestBody.readBytes()
            val autorizado = p.requestHeaders.getFirst("Authorization") == "Bearer clave-secreta" &&
                p.requestHeaders.getFirst("apikey") == "clave-secreta"
            if (autorizado) if (p.requestMethod == "DELETE") archivos.remove(nombre) else archivos[nombre] = cuerpo
            p.sendResponseHeaders(if (autorizado) 200 else 403, -1)
            p.close()
        }
        almacen.start()
        System.setProperty("SUPABASE_URL", "http://127.0.0.1:${almacen.address.port}")
        if (clave != null) System.setProperty("SUPABASE_SERVICE_KEY", clave)
        try {
            conServidor { bloque(archivos) }
        } finally {
            System.clearProperty("SUPABASE_URL")
            System.clearProperty("SUPABASE_SERVICE_KEY")
            almacen.stop(0)
        }
    }

    private suspend fun Entorno.ponerFoto(id: Int, sesion: Sesion = admin, bytes: ByteArray = jpeg) =
        http.put("/producto/$id/imagen") { bearerAuth(sesion.token); contentType(ContentType.Image.JPEG); setBody(bytes) }

    private val String.archivo get() = substringAfterLast('/')

    @Test
    fun `cambiar, quitar o eliminar no deja fotos sueltas`() = conAlmacen { archivos ->
        val p = admin.crearProducto(1.0)
        val primera = ponerFoto(p.id).body<ProductoResponse>().imagenUrl!!
        assertContentEquals(jpeg, archivos[primera.archivo])
        assertContains(primera, "/storage/v1/object/public/productos/")

        val segunda = ponerFoto(p.id).body<ProductoResponse>().imagenUrl!!
        assertEquals(setOf(segunda.archivo), archivos.keys)

        // Guardar la ficha no toca la foto
        val datos = ProductoRequest(p.nombre, 2.0, p.stock, p.categoria.id, p.proveedor.id)
        assertEquals(segunda, admin.put("/producto/${p.id}", datos).body<ProductoResponse>().imagenUrl)

        assertNull(admin.delete("/producto/${p.id}/imagen").body<ProductoResponse>().imagenUrl)
        assertTrue(archivos.isEmpty())

        ponerFoto(p.id)
        assertEquals(1, archivos.size)
        admin.delete("/producto/${p.id}")
        assertTrue(archivos.isEmpty())
        assertEquals(HttpStatusCode.NotFound, ponerFoto(p.id).status)
        assertTrue(archivos.isEmpty())
    }

    @Test
    fun `no se borra una foto compartida ni una de otro sitio`() = conAlmacen { archivos ->
        val a = admin.crearProducto(1.0)
        val b = admin.crearProducto(1.0)
        val foto = ponerFoto(a.id).body<ProductoResponse>().imagenUrl!!
        fun poner(id: Int, url: String) = transaction { Productos.update({ Productos.id eq id }) { it[imagenUrl] = url } }
        poner(b.id, foto)
        admin.delete("/producto/${a.id}/imagen")
        assertEquals(setOf(foto.archivo), archivos.keys)

        for (ajena in listOf("C:/fotos/${foto.archivo}", "https://otro.sitio/${foto.archivo}", foto.replace(foto.archivo, "../${foto.archivo}"))) {
            poner(a.id, ajena)
            assertEquals(HttpStatusCode.OK, admin.delete("/producto/${a.id}/imagen").status)
            assertEquals(setOf(foto.archivo), archivos.keys)
        }
    }

    @Test
    fun `solo el administrador sube fotos y tienen que ser JPG`() = conAlmacen { archivos ->
        val p = admin.crearProducto(1.0)
        val cajero = nuevoCajero()
        assertEquals(HttpStatusCode.Forbidden, ponerFoto(p.id, cajero).status)
        assertEquals(HttpStatusCode.Forbidden, cajero.delete("/producto/${p.id}/imagen").status)
        assertEquals(HttpStatusCode.BadRequest, ponerFoto(p.id, bytes = "<html>".toByteArray()).status)
        assertEquals(HttpStatusCode.BadRequest, ponerFoto(p.id, bytes = ByteArray(0)).status)
        assertEquals(HttpStatusCode.BadRequest, ponerFoto(p.id, bytes = jpeg + ByteArray(3 * 1024 * 1024)).status)
        assertTrue(archivos.isEmpty())
    }

    @Test
    fun `si falta la clave o Supabase la rechaza el producto conserva su foto`() {
        for (clave in listOf(null, "clave-mala")) conAlmacen(clave) {
            val p = admin.crearProducto(1.0)
            transaction { Productos.update({ Productos.id eq p.id }) { it[imagenUrl] = "https://foto.antigua/1.jpg" } }
            val r = ponerFoto(p.id)
            assertEquals(HttpStatusCode.ServiceUnavailable, r.status)
            assertContains(r.body<ErrorResponse>().mensaje, "foto")
            assertEquals("https://foto.antigua/1.jpg", admin.get("/producto/${p.id}").body<ProductoResponse>().imagenUrl)
        }
    }
}
