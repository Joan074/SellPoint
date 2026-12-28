package org.joan.project

import com.russhwolf.settings.PreferencesSettings
import com.russhwolf.settings.Settings
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.joan.project.db.entidades.*
import org.joan.project.service.ApiException
import org.joan.project.service.VentaService
import org.joan.project.sinconexion.AlmacenVentas
import org.joan.project.sinconexion.VentasSinConexion
import org.joan.project.sinconexion.porEnviar
import org.joan.project.util.ServerConfig
import org.joan.project.viewmodel.PRODUCTOS_DEMO
import org.joan.project.viewmodel.VENTAS_DEMO
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** Cortes de conexión contra un servidor de mentira que registra por clave, como el de verdad. */
class SinConexionTest {
    private val carpeta: File = createTempDirectory("sellpoint").toFile()
    private val almacen get() = AlmacenVentas(carpeta, "C", ::reemplazarArchivo)
    private val koin = koinApplication {
        modules(module {
            single<Settings> { PreferencesSettings(PreferenciasEnMemoria()) }
            single { almacen }
        }, appModule)
    }.koin
    private val config: ServerConfig = koin.get()

    private val registradas = java.util.Collections.synchronizedList(mutableListOf<VentaRequest>())
    private var fallo: ((VentaRequest) -> Pair<Int, String>?)? = null
    private var alGuardar: () -> Unit = {}
    private val hilos = Executors.newCachedThreadPool()
    private var servidor: HttpServer? = null

    private fun encender() {
        servidor = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = hilos
            createContext("/") { p ->
                val cuerpo = p.requestBody.readBytes().decodeToString()
                val (estado, texto) = if (p.requestURI.path == "/ventas/aparato") 200 to """{"serie":"C3"}""" else {
                    val venta = Json.decodeFromString<VentaRequest>(cuerpo)
                    fallo?.invoke(venta) ?: run {
                        synchronized(registradas) {
                            if (registradas.none { it.claveIdempotencia == venta.claveIdempotencia }) registradas += venta
                        }
                        alGuardar()
                        201 to Json.encodeToString(VENTAS_DEMO.first().copy(id = registradas.size))
                    }
                }
                val bytes = texto.toByteArray()
                try {
                    p.responseHeaders.add("Content-Type", "application/json")
                    p.sendResponseHeaders(estado, bytes.size.toLong())
                    p.responseBody.use { it.write(bytes) }
                } catch (_: java.io.IOException) { /* el cliente ya no esperaba */ }
            }
            start()
        }
        config.setUrl("http://127.0.0.1:${servidor!!.address.port}")
    }

    private fun apagar() { servidor?.stop(0); servidor = null }

    @AfterTest
    fun limpiar() { apagar(); hilos.shutdownNow(); carpeta.deleteRecursively() }

    private fun cola() = VentasSinConexion(koin.get<VentaService>(), almacen).apply { esperaMs = 700 }
    private val ana = EmpleadoResponse(7, "Ana", "ana", "CAJERO")
    private val lineas = listOf(LineaVenta(PRODUCTOS_DEMO.first(), 2))
    private fun peticion(clave: String) =
        VentaRequest(items = lineas.map { ItemVentaRequest(it.producto.id, it.cantidad) }, metodoPago = "EFECTIVO", claveIdempotencia = clave)
    private suspend fun VentasSinConexion.cobrar(clave: String) = vender("t", peticion(clave), lineas, null, ana)

    @Test
    fun `lo guardado sobrevive a cerrar la app y se envia en orden`() = runBlocking {
        encender()
        val antes = cola()
        antes.enviar("t")
        apagar()
        val ventas = listOf("a", "b", "c").map { antes.cobrar(it) }
        assertEquals(listOf("C3-000001", "C3-000002", "C3-000003"), ventas.map { it.numeroTicket })
        assertTrue(ventas.all { it.porEnviar && it.total == CalculoVenta.aEuros(CalculoVenta.aCentimos(lineas[0].subtotal)) })
        assertEquals("C3-000001", antes.cobrar("a").numeroTicket, "repetir el cobro no crea otra")

        val despues = cola() // como si se hubiera ido la luz
        assertEquals(3, despues.pendientes.value.size)
        despues.enviar("t")
        assertTrue(despues.sinConexion.value)
        encender()
        despues.enviar("t")
        assertEquals(listOf("a", "b", "c"), registradas.map { it.claveIdempotencia })
        assertEquals(PRODUCTOS_DEMO.first().precio, registradas[0].sinConexion!!.precios.single().precio)
        assertEquals(7, registradas[0].empleadoId)
        assertTrue(despues.pendientes.value.isEmpty() && almacen.leer().pendientes.isEmpty())
        assertFalse(despues.cobrar("d").porEnviar)
        assertEquals(3, almacen.leer().ultimoNumero)
    }

    @Test
    fun `si se guarda pero la respuesta no llega, no se duplica`() = runBlocking {
        encender()
        val cola = cola()
        cola.enviar("t")
        alGuardar = { Thread.sleep(1500) }
        assertTrue(cola.cobrar("a").porEnviar)
        alGuardar = {}
        cola.enviar("t")
        assertEquals(listOf("a"), registradas.map { it.claveIdempotencia })
        assertTrue(cola.pendientes.value.isEmpty())
    }

    @Test
    fun `una rechazada se conserva, deja pasar a las demas y se puede reintentar`() = runBlocking {
        encender()
        val cola = cola()
        cola.enviar("t")
        apagar()
        listOf("a", "b").forEach { cola.cobrar(it) }
        encender()
        fallo = { if (it.claveIdempotencia == "a") 409 to """{"codigo":409,"mensaje":"No cuadra"}""" else null }
        cola.enviar("t")
        assertEquals(listOf("b"), registradas.map { it.claveIdempotencia })
        assertEquals("No cuadra", almacen.leer().pendientes.single().rechazo)
        assertFalse(cola.sinConexion.value)
        fallo = null
        cola.reintentarRechazadas("t")
        assertEquals(listOf("b", "a"), registradas.map { it.claveIdempotencia })
        assertTrue(cola.pendientes.value.isEmpty())
    }

    @Test
    fun `un no del servidor se muestra, pero un error del alojamiento o la sesion caducada no pierden ventas`() = runBlocking {
        encender()
        val cola = cola()
        cola.enviar("t")
        fallo = { 400 to """{"codigo":400,"mensaje":"Cliente no encontrado"}""" }
        assertEquals("Cliente no encontrado", assertFailsWith<ApiException> { cola.cobrar("a") }.message)
        assertTrue(cola.pendientes.value.isEmpty())
        fallo = { 404 to "Not Found" }
        assertTrue(cola.cobrar("b").porEnviar)
        cola.enviar("t")
        assertNull(cola.pendientes.value.single().rechazo)
        fallo = { 401 to """{"codigo":401,"mensaje":"Sesión no válida"}""" }
        cola.enviar("t")
        assertNull(cola.pendientes.value.single().rechazo)
    }

    @Test
    fun `sin haberse conectado nunca avisa en lugar de inventar un numero`() = runBlocking {
        config.setUrl("http://127.0.0.1:1")
        val cola = cola()
        assertFailsWith<ApiException> { cola.cobrar("a") }
        assertTrue(cola.pendientes.value.isEmpty())
        assertFalse(cola.sinConexion.value)
    }

    @Test
    fun `la app abierta dos veces no pisa ventas ni repite numeros`() = runBlocking {
        encender()
        val dos = List(2) { cola().also { c -> c.enviar("t") } }
        apagar()
        dos.mapIndexed { i, cola -> thread { runBlocking { repeat(10) { cola.cobrar("$i-$it") } } } }.forEach { it.join() }
        assertEquals(20, almacen.leer().pendientes.map { it.venta.numeroTicket }.toSet().size)
    }

    @Test
    fun `un archivo ilegible se aparta sin borrarlo`() {
        almacen.cambiar { it.copy(serie = "C3") }
        val clave = almacen.leer().clave
        File(carpeta, "ventas.json").writeText("{roto")
        assertNull(almacen.cambiar { it }.serie)
        assertNotEquals(clave, almacen.leer().clave)
        assertEquals("{roto", carpeta.listFiles()!!.single { "ilegible" in it.name }.readText())
    }
}
