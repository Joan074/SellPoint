package org.joan.project

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.russhwolf.settings.PreferencesSettings
import com.russhwolf.settings.Settings
import com.sun.net.httpserver.HttpServer
import org.joan.project.pantallas.*
import org.joan.project.pantallas.Pantalla
import org.joan.project.util.ServerConfig
import org.joan.project.viewmodel.*
import org.joan.project.visual.SellPointTheme
import org.koin.core.context.startKoin
import org.koin.dsl.module
import java.net.InetSocketAddress
import java.util.prefs.AbstractPreferences
import kotlin.test.*

/** Preferencias en memoria: las pruebas no tocan la sesión ni los ajustes guardados en el equipo. */
private class PreferenciasEnMemoria : AbstractPreferences(null, "") {
    private val datos = mutableMapOf<String, String>()
    override fun putSpi(key: String, value: String) { datos[key] = value }
    override fun getSpi(key: String): String? = datos[key]
    override fun removeSpi(key: String) { datos.remove(key) }
    override fun keysSpi(): Array<String> = datos.keys.toTypedArray()
    override fun childrenNamesSpi(): Array<String> = emptyArray()
    override fun childSpi(name: String) = error("sin nodos hijos")
    override fun removeNodeSpi() {}
    override fun syncSpi() {}
    override fun flushSpi() {}
}

@OptIn(ExperimentalTestApi::class)
class PantallasTest {
    private val auth: AuthViewModel = koin.get()
    private val ventas: VentaViewModel = koin.get()

    @BeforeTest
    fun iniciar() = auth.login("demo", "demo")

    private companion object {
        // Uno para todas las pruebas: Compose recuerda el primer Koin que encuentra
        val koin = startKoin {
            modules(module { single<Settings> { PreferencesSettings(PreferenciasEnMemoria()) } }, appModule)
        }.koin
    }

    private fun pantalla(contenido: @Composable () -> Unit, prueba: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = 1300, height = 900) {
            // Con un diálogo abierto el entorno de pruebas no llega nunca a reposo: el reloj se lleva a mano
            mainClock.autoAdvance = false
            setContent { SellPointTheme { contenido() } }
            prueba()
        }

    private fun ComposeUiTest.esperar(condicion: SemanticsMatcher) {
        repeat(100) {
            mainClock.advanceTimeBy(100)
            if (onAllNodes(condicion).fetchSemanticsNodes().isNotEmpty()) return
            Thread.sleep(20)
        }
        fail("No ha aparecido: ${condicion.description}")
    }

    /** Pulsa y deja que la pantalla se actualice. */
    private fun ComposeUiTest.pulsar(nodo: SemanticsNodeInteraction) {
        nodo.performClick()
        mainClock.advanceTimeBy(300)
    }

    @Test
    fun `cobrar en efectivo guarda el PVP y muestra el cambio`() = pantalla({ PantallaCobrar(onVolverClick = {}) }) {
        val producto = PRODUCTOS_DEMO.first()
        esperar(hasText(producto.nombre))
        pulsar(onAllNodesWithText(producto.nombre).onFirst())
        pulsar(onAllNodesWithText("+50€").onFirst())
        onNodeWithText("Finalizar venta").performClick()
        esperar(hasText("Venta completada"))

        onAllNodesWithText("Total: ", substring = true).onFirst().assertExists()
        onNode(hasText("Cambio: ", substring = true)).assertExists()
        val venta = ventas.ventas.value.single { v -> VENTAS_DEMO.none { it.id == v.id } }
        assertEquals(producto.precio, venta.total)

        onNodeWithText("Cerrar").performClick()
        onNodeWithText("Finalizar venta").assertIsNotEnabled()
    }

    @Test
    fun `el reporte ofrece anular al administrador y lo descuenta`() =
        pantalla({ PantallaReporteVentas(onVolverClick = {}, onGraficosClick = {}) }) {
            esperar(hasText("Anular"))
            val antes = ventas.ventas.value.count { it.anulada }
            pulsar(onAllNodesWithText("Anular").onFirst())
            pulsar(onAllNodesWithText("Anular venta").onLast())
            esperar(hasText("ANULADA"))
            assertEquals(antes + 1, ventas.ventas.value.count { it.anulada })
        }

    @Test
    fun `todas las pantallas se abren`() {
        var actual by mutableStateOf<Pantalla>(Pantalla.Inicio)
        pantalla({
            when (actual) {
                Pantalla.Inicio -> PantallaInicioRoute(onSeleccion = {}, onCerrarSesion = {}, onAjustesClick = {})
                Pantalla.Clientes -> PantallaClientes(onVolverClick = {})
                Pantalla.Empleados -> PantallaEmpleados(onSesionCerrada = {}, onVolverClick = {})
                else -> PantallaCierreCaja(onVolverClick = {})
            }
        }) {
            esperar(hasText("Cierre de caja"))
            actual = Pantalla.Clientes
            esperar(hasText(CLIENTES_DEMO.first().nombre))
            onNodeWithContentDescription("Nuevo cliente").performClick()
            esperar(hasText("Guardar"))
            onNodeWithText("Cancelar").performClick()
            actual = Pantalla.CierreCaja
            esperar(hasText("no está disponible en el modo demo", substring = true))
            actual = Pantalla.Empleados
            esperar(hasContentDescription("Nuevo empleado"))
            esperar(hasText("no está disponible en el modo demo", substring = true))
        }
    }

    /** Servidor mínimo para provocar fallos: [responder] da el estado y el cuerpo de cada ruta. */
    private fun conServidorFalso(responder: (String) -> Pair<Int, String>, prueba: () -> Unit) {
        val servidor = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        servidor.createContext("/") { peticion ->
            val (estado, cuerpo) = responder(peticion.requestURI.path)
            val bytes = cuerpo.toByteArray()
            peticion.responseHeaders.add("Content-Type", "application/json")
            peticion.sendResponseHeaders(estado, bytes.size.toLong())
            peticion.responseBody.use { it.write(bytes) }
        }
        servidor.start()
        val config: ServerConfig = koin.get()
        config.setUrl("http://127.0.0.1:${servidor.address.port}")
        try {
            auth.login("ana", "clave")
            hasta { auth.token.value == "token-ana" }
            prueba()
        } finally {
            servidor.stop(0)
            config.reset()
        }
    }

    private fun hasta(condicion: () -> Boolean) {
        repeat(200) { if (condicion()) return; Thread.sleep(25) }
        fail("La condición no se ha cumplido a tiempo")
    }

    private val loginDeAna = 200 to
        """{"token":"token-ana","expiracion":"","empleado":{"id":7,"nombre":"Ana","usuario":"ana","rol":"CAJERO"}}"""

    @Test
    fun `si el servidor rechaza la sesion se vuelve al login`() = conServidorFalso({ ruta ->
        if (ruta == "/auth/login") loginDeAna else 401 to """{"codigo":401,"mensaje":"Sesión no válida o caducada"}"""
    }) {
        val productos: ProductoViewModel = koin.get()
        productos.cargarProductos("token-antiguo")
        hasta { productos.error.value != null }
        assertEquals("token-ana", auth.token.value, "un token anterior no cierra la sesión actual")

        productos.cargarProductos("token-ana")
        hasta { auth.token.value == null }
        assertNull(auth.currentUser.value)
        assertEquals(LoginState.Caducada, auth.loginState.value)
    }

    @Test
    fun `un fallo al cargar productos se avisa y se puede reintentar`() {
        var averiado = true
        conServidorFalso({ ruta ->
            when {
                ruta == "/auth/login" -> loginDeAna
                averiado -> 500 to """{"codigo":500,"mensaje":"Error interno del servidor"}"""
                else -> 200 to "[]"
            }
        }) {
            val productos: ProductoViewModel = koin.get()
            productos.cargarProductos("token-ana")
            hasta { productos.error.value != null }
            pantalla({ PantallaProductos(onCrearProductoClick = {}, onVolverClick = {}, onEditarProductoClick = {}) }) {
                esperar(hasText("No se han podido cargar los productos", substring = true))
                averiado = false
                pulsar(onNodeWithText("Reintentar"))
                hasta { productos.error.value == null }
                esperar(hasText("No hay productos para mostrar"))
            }
        }
        // Con el servidor ya parado
        val productos: ProductoViewModel = koin.get()
        koin.get<ServerConfig>().setUrl("http://127.0.0.1:1")
        productos.cargarProductos("token-ana")
        hasta { productos.error.value?.contains("No hay conexión con el servidor") == true }
        koin.get<ServerConfig>().reset()
    }
}
