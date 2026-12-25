package org.joan.project

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import com.russhwolf.settings.PreferencesSettings
import com.russhwolf.settings.Settings
import com.sun.net.httpserver.HttpServer
import kotlinx.datetime.*
import org.joan.project.pantallas.*
import org.joan.project.pantallas.Pantalla
import org.joan.project.pantallas.reportes.*
import org.joan.project.scanner.LectorCodigos
import org.joan.project.util.ServerConfig
import org.joan.project.viewmodel.*
import org.joan.project.visual.SellPointTheme
import org.joan.project.visual.generarPdfReporte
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
        val antes = ventas.ventas.value.map { it.id }.toSet()
        esperar(hasText(producto.nombre))
        pulsar(onAllNodesWithText(producto.nombre).onFirst())
        pulsar(onAllNodesWithText("+50€").onFirst())
        onNodeWithText("Finalizar venta").performClick()
        esperar(hasText("Venta completada"))

        onNodeWithText("Cambio a devolver").assertExists()
        onNodeWithText("2 × 20 € + 5 € + 2 € + 1 € + 50 cts + 20 cts + 10 cts").assertExists()
        onNodeWithText("Entregado en efectivo").assertExists()
        val venta = ventas.ventas.value.single { it.id !in antes }
        assertEquals(producto.precio, venta.total)

        onNodeWithText("Siguiente venta").performClick()
        onNodeWithText("Finalizar venta").assertIsNotEnabled()
    }

    /** Reloj del lector: solo avanza entre una acción y otra, así el resultado no depende de la velocidad del equipo. */
    private var relojLector = 0L

    /** Teclea como un lector: los dígitos seguidos y al final Intro. */
    private fun ComposeUiTest.escanear(codigo: String) {
        relojLector += 1000
        val nodo = onAllNodes(isRoot()).onLast()
        nodo.performKeyInput {
            codigo.forEach { pressKey(Key(java.awt.event.KeyEvent.VK_0 + it.digitToInt()), 1) }
            pressKey(Key.Enter, 1)
        }
        mainClock.advanceTimeBy(300)
    }

    private fun ComposeUiTest.tecla(tecla: Key) {
        relojLector += 1000
        onAllNodes(isRoot()).onLast().performKeyInput { pressKey(tecla) }
        mainClock.advanceTimeBy(300)
    }

    private fun ComposeUiTest.linea(nombre: String, cantidad: Int, elegida: Boolean = true) =
        onNode(hasText(nombre) and hasText("$cantidad") and (if (elegida) isSelected() else isNotSelected()))
            .assertExists()

    @Test
    fun `se vende solo con el lector y el teclado`() = pantalla({ PantallaCobrar(lector = LectorCodigos { relojLector }, onVolverClick = {}) }) {
        val (a, b) = PRODUCTOS_DEMO
        esperar(hasText(a.nombre))
        mainClock.advanceTimeBy(300)
        escanear(a.codigoBarras!!)
        escanear(b.codigoBarras!!)
        escanear(b.codigoBarras!!)
        linea(a.nombre, 1, elegida = false)
        linea(b.nombre, 2)

        tecla(Key.DirectionUp)
        tecla(Key.NumPadAdd)
        linea(a.nombre, 2)
        tecla(Key.DirectionDown)
        tecla(Key.Delete)
        onAllNodes(hasText(b.nombre) and isSelectable()).assertCountEquals(0)

        // Un código desconocido se avisa y no cambia nada
        escanear("9999999999999")
        esperar(hasText("No hay ningún producto con el código 9999999999999"))
        linea(a.nombre, 2)

        val antes = ventas.ventas.value.map { it.id }.toSet()
        tecla(Key.F7)
        tecla(Key.F9)
        esperar(hasText("Venta completada"))
        onNodeWithText("Total cobrado").assertExists()
        val venta = ventas.ventas.value.single { it.id !in antes }
        assertEquals("TARJETA", venta.metodoPago)
        assertEquals(2, venta.items.single().cantidad)

        // Escanear al siguiente cliente cierra el resumen
        escanear(b.codigoBarras!!)
        onNodeWithText("Venta completada").assertDoesNotExist()
        linea(b.nombre, 1)
    }

    @Test
    fun `escanear no ensucia el efectivo ni la busqueda`() = pantalla({ PantallaCobrar(lector = LectorCodigos { relojLector }, onVolverClick = {}) }) {
        val a = PRODUCTOS_DEMO.first()
        esperar(hasText(a.nombre))
        mainClock.advanceTimeBy(300)
        escanear(a.codigoBarras!!)
        pulsar(onNodeWithText("+20€"))
        val efectivo = onNode(hasSetTextAction() and hasText("ntregado", substring = true))
        pulsar(efectivo)
        escanear(a.codigoBarras!!)
        linea(a.nombre, 2)
        efectivo.assert(hasText("20,00"))

        tecla(Key.F2)
        val buscador = onNode(hasSetTextAction() and hasText("Buscar o escanear", substring = true))
        buscador.assertIsFocused()
        escanear(a.codigoBarras!!)
        linea(a.nombre, 3)
        buscador.performTextInput("croquetas")
        mainClock.advanceTimeBy(300)
        tecla(Key.Enter)
        linea("Croquetas 500g", 1)
        buscador.assert(hasText("").or(hasText("Buscar o escanear código")))
    }

    @Test
    fun `el reporte ofrece anular al administrador y lo descuenta`() =
        pantalla({ PantallaReporteVentas(onVolverClick = {}) }) {
            esperar(hasText("Has vendido"))
            pulsar(onNodeWithText("Mes"))
            esperar(hasText("Has vendido"))
            pulsar(onAllNodes(hasText("Ventas") and hasClickAction()).onFirst())
            esperar(hasContentDescription("Ver detalle"))
            pulsar(onAllNodesWithContentDescription("Ver detalle").onFirst())
            val antes = ventas.ventas.value.count { it.anulada }
            pulsar(onAllNodesWithText("Anular").onFirst())
            pulsar(onAllNodesWithText("Anular venta").onLast())
            esperar(hasText("ANULADA"))
            assertEquals(antes + 1, ventas.ventas.value.count { it.anulada })
        }

    @Test
    fun `el reporte se abre en todas sus pestanias y periodos`() = pantalla({ PantallaReporteVentas(onVolverClick = {}) }) {
        val contenido = mapOf(
            "Productos" to "Productos más vendidos", "Horarios" to "Por horas", "Personas" to "Mejores clientes", "Resumen" to "Has vendido"
        )
        esperar(hasText("Has vendido"))
        // El año primero: hoy puede no haber ventas de demostración a primera hora
        for (periodo in listOf("Año", "Mes", "Semana", "Día")) {
            pulsar(onNodeWithText(periodo))
            esperar(hasText("Has vendido"))
            for ((pestana, titulo) in contenido) {
                pulsar(onAllNodes(hasText(pestana) and hasClickAction()).onFirst())
                esperar(hasText(titulo))
            }
        }
        pulsar(onNodeWithText("Ver tabla"))
        esperar(hasText("Cuándo"))
        pulsar(onNodeWithContentDescription("Periodo anterior"))
        esperar(hasText("Ayer"))
        pulsar(onNodeWithText("Elegir fechas"))
        esperar(hasText("Ver estas fechas"))
    }

    @Test
    fun `el reporte avisa si no puede cargar y deja reintentar`() {
        var averiado = true
        conServidorFalso({ ruta ->
            when {
                ruta == "/auth/login" -> loginDeAna
                averiado && ruta == "/ventas" -> 500 to """{"codigo":500,"mensaje":"Error interno del servidor"}"""
                else -> 200 to "[]"
            }
        }) {
            pantalla({ PantallaReporteVentas(onVolverClick = {}) }) {
                esperar(hasText("No se han podido cargar las ventas", substring = true))
                averiado = false
                pulsar(onNodeWithText("Reintentar"))
                esperar(hasText("No hay ventas en estas fechas"))
                onNodeWithText("Guardar PDF").assertIsNotEnabled()
            }
        }
    }

    @Test
    fun `el reporte se guarda en PDF con y sin ventas`() {
        val ahora = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        val mes = Periodo.de(TipoPeriodo.MES, ahora.date, ahora)
        for (lista in listOf(VENTAS_DEMO, emptyList())) {
            val archivo = java.io.File.createTempFile("reporte", ".pdf")
            try {
                val e = Estadisticas(lista)
                generarPdfReporte(archivo.path, "Tienda", Informe(mes, e, e, PRODUCTOS_DEMO), lista)
                assertEquals("%PDF", archivo.readBytes().decodeToString(0, 4))
            } finally {
                archivo.delete()
            }
        }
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
