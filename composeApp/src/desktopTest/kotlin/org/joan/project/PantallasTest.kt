package org.joan.project

import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import com.russhwolf.settings.PreferencesSettings
import com.russhwolf.settings.Settings
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlin.time.Clock
import kotlinx.datetime.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.joan.project.db.entidades.*
import org.joan.project.items.AvisoVentasPendientes
import org.joan.project.pantallas.*
import org.joan.project.pantallas.Pantalla
import org.joan.project.pantallas.productos.*
import org.joan.project.pantallas.reportes.*
import org.joan.project.scanner.LectorCodigos
import org.joan.project.service.prepararFoto
import org.joan.project.util.ServerConfig
import org.joan.project.viewmodel.*
import org.joan.project.visual.SellPointTheme
import org.joan.project.visual.generarPdfCierre
import org.joan.project.visual.generarPdfCierres
import org.joan.project.visual.generarPdfReporte
import org.joan.project.visual.generarPdfVentas
import org.joan.project.sinconexion.AlmacenVentas
import org.joan.project.sinconexion.VentasSinConexion
import kotlin.io.path.createTempDirectory
import org.koin.core.context.startKoin
import org.koin.dsl.module
import java.net.InetSocketAddress
import java.util.prefs.AbstractPreferences
import kotlin.test.*

/** Preferencias en memoria: las pruebas no tocan la sesión ni los ajustes guardados en el equipo. */
internal class PreferenciasEnMemoria : AbstractPreferences(null, "") {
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
            modules(module {
                single<Settings> { PreferencesSettings(PreferenciasEnMemoria()) }
                single { AlmacenVentas(createTempDirectory("sellpoint").toFile(), "C", ::reemplazarArchivo) }
            }, appModule)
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
        pantalla({}) {} // Los dibujos del PDF necesitan Compose iniciado, como en la app con su ventana
        val ahora = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        val mes = Periodo.de(TipoPeriodo.MES, ahora.date, ahora)
        for (lista in listOf(VENTAS_DEMO, emptyList())) {
            val archivo = java.io.File.createTempFile("reporte", ".pdf")
            try {
                val e = Estadisticas(lista)
                generarPdfReporte(archivo.path, "Tienda", Informe(mes, e, e, PRODUCTOS_DEMO))
                assertEquals("%PDF", archivo.readBytes().decodeToString(0, 4))
            } finally {
                archivo.delete()
            }
        }
    }

    /** Un año de ventas inventadas: [porDia] cada día. */
    private fun ventasDeUnAnio(porDia: Int): List<VentaResponse> {
        val base = VENTAS_DEMO.first { !it.anulada }
        return (0 until 365).flatMap { d ->
            val dia = LocalDate(2026, 1, 1).plus(d, DateTimeUnit.DAY)
            (0 until porDia).map { base.copy(id = d * 100 + it, fecha = "${dia}T10:${"$it".padStart(2, '0')}:00") }
        }
    }

    @Test
    fun `la lista de ventas avisa de las paginas que ocupara`() {
        val archivo = java.io.File.createTempFile("lista", ".pdf")
        try {
            for (lista in listOf(ventasDeUnAnio(20), ventasDeUnAnio(1), ventasDeUnAnio(20).take(300), ventasDeUnAnio(5).take(5))) {
                generarPdfVentas(archivo.path, "Tienda", "Del 1 ene 2026 al 31 dic 2026", lista)
                val reales = com.lowagie.text.pdf.PdfReader(archivo.readBytes()).run { numberOfPages.also { close() } }
                val avisadas = paginasLista(lista)
                assertTrue(kotlin.math.abs(reales - avisadas) <= maxOf(1, reales / 7), "avisa de $avisadas y salen $reales")
            }
        } finally {
            archivo.delete()
        }
        assertEquals("No hay ventas en estas fechas.", resumenLista(emptyList()))
    }

    @Test
    fun `la lista en PDF se saca de las fechas elegidas en su propia ventana`() {
        val ahora = LocalDateTime(2026, 12, 28, 19, 30)
        val archivo = java.io.File.createTempFile("lista", ".pdf")
        val pedidos = mutableListOf<Rango>()
        var abierto: java.io.File? = null
        var cerrada = false
        try {
            pantalla({
                DialogoListaPdf(
                    Periodo.de(TipoPeriodo.SEMANA, ahora.date, ahora), { ahora },
                    consultar = { pedidos += it; if (pedidos.size == 1) emptyList() else ventasDeUnAnio(2) },
                    negocio = "Tienda", onCerrar = { cerrada = true }, elegirRuta = { archivo.path }, abrir = { abierto = it }
                )
            }) {
                esperar(hasText("No hay ventas en estas fechas."))
                onNodeWithText("Guardar lista").assertIsNotEnabled()
                pulsar(onNodeWithText("Año"))
                esperar(hasText("730 ventas", substring = true))
                pulsar(onNodeWithText("Guardar lista"))
                repeat(200) { if (!cerrada) { mainClock.advanceTimeBy(100); Thread.sleep(20) } }
                assertTrue(cerrada)
            }
            assertEquals(Rango(LocalDate(2026, 1, 1), LocalDate(2026, 12, 28)), pedidos.last())
            assertEquals(archivo.path, abierto?.path)
            assertEquals("%PDF", archivo.readBytes().decodeToString(0, 4))
        } finally {
            archivo.delete()
        }
    }

    /** Un móvil; con el teclado abierto queda poco [alto]. */
    private fun movil(alto: Int, contenido: @Composable () -> Unit, prueba: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = 400, height = alto) {
            mainClock.autoAdvance = false
            setContent { SellPointTheme { contenido() } }
            prueba()
        }

    /** Que se vea entero: ni aplastado por falta de sitio ni recortado por lo que lo contiene. */
    private fun SemanticsNodeInteraction.assertEntero() = fetchSemanticsNode().let {
        assertTrue(it.size.height >= 12, "solo mide ${it.size.height} de alto")
        assertEquals(it.size.height.toFloat(), it.boundsInRoot.height, 1f)
    }

    @Test
    fun `en el movil las cifras de Inicio se ven enteras`() =
        movil(850, { PantallaInicioRoute(onSeleccion = {}, onCerrarSesion = {}, onAjustesClick = {}) }) {
            esperar(hasText("Inventario"))
            mainClock.advanceTimeBy(500)
            onNodeWithText("Inventario", useUnmergedTree = true).assertEntero()
            onAllNodes(hasText("€ ", substring = true), useUnmergedTree = true)[0].assertEntero()
        }

    @Test
    fun `con el teclado del movil abierto se puede pulsar Iniciar sesion`() =
        movil(430, { PantallaLogin(onLoginSuccess = {}) }) {
            esperar(hasText("Contraseña"))
            onNodeWithText("Contraseña").performClick()
            mainClock.advanceTimeBy(2000)
            onNodeWithText("Iniciar sesión").assertEntero()
            onNodeWithText("Contraseña").assertEntero()
        }

    @Test
    fun `al buscar en el movil el teclado deja ver los productos`() {
        var alto by mutableStateOf(800.dp)
        movil(800, { Box(Modifier.height(alto)) { PantallaCobrar(onVolverClick = {}) } }) {
            esperar(hasText("Finalizar venta"))
            pulsar(onNodeWithText("Productos"))
            esperar(hasText("Buscar o escanear código"))
            pulsar(onNodeWithText("Buscar o escanear código"))
            alto = 430.dp
            mainClock.advanceTimeBy(500)
            onNodeWithText("Finalizar venta").assertDoesNotExist()
            onNodeWithText("Coca-Cola 33cl").assertIsDisplayed()
            alto = 800.dp
            mainClock.advanceTimeBy(500)
            onNodeWithText("Finalizar venta").assertIsDisplayed()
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

    private val productos: ProductoViewModel = koin.get()
    private fun producto(id: Int) = productos.productos.value.single { it.id == id }

    /** La casilla de la tabla de productos, se esté escribiendo en ella o no. */
    private fun ComposeUiTest.casilla(columna: String, id: Int) =
        onNode(hasContentDescription("$columna de ${producto(id).nombre}"), useUnmergedTree = true)

    private fun ComposeUiTest.escribirEn(columna: String, id: Int, texto: String) {
        pulsar(casilla(columna, id))
        casilla(columna, id).assertIsFocused()
        onNode(isFocused() and hasSetTextAction()).performTextReplacement(texto)
        mainClock.advanceTimeBy(100)
    }

    private fun conProductos(
        lista: List<ProductoResponse> = PRODUCTOS_DEMO,
        alAbrir: (ProductoResponse) -> Unit = {},
        alCrear: (String?) -> Unit = {},
        prueba: ComposeUiTest.() -> Unit
    ) {
        productos.cargarProductos(DEMO_TOKEN)
        try {
            pantalla({
                PantallaProductos(
                    lector = remember { LectorCodigos { relojLector } },
                    onCrearProductoClick = alCrear, onVolverClick = {}, onEditarProductoClick = alAbrir
                )
            }) {
                esperar(hasText(lista.first().nombre))
                mainClock.advanceTimeBy(300)
                prueba()
            }
        } finally {
            productos.cargarProductos(DEMO_TOKEN)
        }
    }

    @Test
    fun `los precios se cambian en la tabla pasando de fila con Intro`() = conProductos {
        val orden = EstadoProductos().filtrar(PRODUCTOS_DEMO).map { it.id }
        escribirEn("Precio", orden[0], "9,95")
        tecla(Key.Enter)
        assertEquals(9.95, producto(orden[0]).precio)
        casilla("Precio", orden[1]).assertIsFocused()

        // Lo que no es un precio no se guarda ni deja avanzar; Escape lo descarta
        onNode(isFocused() and hasSetTextAction()).performTextReplacement("1.250,00")
        tecla(Key.Enter)
        casilla("Precio", orden[1]).assertIsFocused()
        tecla(Key.Escape)
        assertEquals(PRODUCTOS_DEMO.single { it.id == orden[1] }.precio, producto(orden[1]).precio)

        // Con Tab se pasa del stock al precio del mismo producto
        escribirEn("Stock", orden[2], "77")
        tecla(Key.Tab)
        assertEquals(77, producto(orden[2]).stock)
        casilla("Precio", orden[2]).assertIsFocused()

        // Pulsar en otro sitio también guarda
        escribirEn("Precio", orden[3], "3")
        pulsar(onNode(hasSetTextAction() and hasText("Buscar por nombre", substring = true)))
        assertEquals(3.0, producto(orden[3]).precio)
    }

    @Test
    fun `se avisa de los productos sin precio y se completan seguidos`() = conProductos {
        val (a, b) = EstadoProductos().filtrar(PRODUCTOS_DEMO).take(2).map { it.id }
        onNodeWithText("Poner precios").assertDoesNotExist()
        escribirEn("Precio", a, "0"); tecla(Key.Enter)
        escribirEn("Precio", b, "0"); tecla(Key.Enter); tecla(Key.Escape)
        esperar(hasText("Hay 2 productos sin precio", substring = true))
        pulsar(onNodeWithText("Poner precios"))
        casilla("Precio", a).assertIsFocused()
        onNodeWithText("2 de ${PRODUCTOS_DEMO.size} productos", substring = true).assertExists()
        for (precio in listOf("1,10", "2,20")) {
            onNode(isFocused() and hasSetTextAction()).performTextReplacement(precio)
            tecla(Key.Enter)
        }
        assertEquals(listOf(1.10, 2.20), listOf(producto(a).precio, producto(b).precio))
    }

    @Test
    fun `se cambian varios productos a la vez`() = conProductos {
        val buscador = onNode(hasSetTextAction() and hasText("Buscar por nombre", substring = true))
        buscador.performTextInput("33CL")
        mainClock.advanceTimeBy(300)
        val latas = PRODUCTOS_DEMO.filter { "33cl" in it.nombre }
        pulsar(onNodeWithContentDescription("Marcar todos"))
        pulsar(onNodeWithText("Precio %"))
        onNode(hasSetTextAction() and hasText("Porcentaje")).performTextInput("10")
        mainClock.advanceTimeBy(300)
        onNodeWithText("€ 1,50 → € 1,65").assertExists()
        pulsar(onNodeWithText("Cambiar 3 productos"))
        esperar(hasText("3 productos cambiados"))
        assertEquals(listOf(1.32, 1.65, 1.32), latas.map { producto(it.id).precio })
        assertEquals(PRODUCTOS_DEMO.filter { it !in latas }, productos.productos.value.filter { p -> latas.none { it.id == p.id } })
        onNodeWithText("Precio %").assertDoesNotExist()
    }

    @Test
    fun `el lector abre el producto o ofrece crearlo sin ensuciar lo escrito`() {
        var abierto: ProductoResponse? = null
        var nuevo: String? = null
        conProductos(alAbrir = { abierto = it }, alCrear = { nuevo = it }) {
            val a = PRODUCTOS_DEMO.first()
            escanear(a.codigoBarras!!)
            assertEquals(a.id, abierto?.id)
            abierto = null
            pulsar(casilla("Precio", a.id))
            escanear("9999999999999")
            esperar(hasText("9999999999999", substring = true))
            assertNull(abierto)
            assertEquals(a.precio, producto(a.id).precio)
            pulsar(onNodeWithText("Crear producto"))
            assertEquals("9999999999999", nuevo)
        }
    }

    private val respuestaProductos get() =
        kotlinx.serialization.json.Json.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(ProductoResponse.serializer()), PRODUCTOS_DEMO.take(3)
        )

    @Test
    fun `la ficha rellena el codigo con el lector y elige por nombre`() = conServidorFalso({ ruta ->
        when (ruta) {
            "/auth/login" -> loginDeAna
            "/producto" -> 201 to respuestaProductos.substringAfter("[").substringBefore(",{\"id\":2") // el primero
            else -> 200 to "[]"
        }
    }) {
        var guardado = false
        pantalla({
            PantallaFichaProducto(
                PRODUCTOS_DEMO.first(), lector = remember { LectorCodigos { relojLector } },
                token = "token-ana", onGuardado = { guardado = true }, onVolverClick = {}
            )
        }) {
            esperar(hasText("Editar producto"))
            mainClock.advanceTimeBy(300)
            onNode(hasSetTextAction() and hasText("Categoría")).assert(hasText("Bebidas"))
            val nombre = onNode(hasSetTextAction() and hasText("Nombre"))
            pulsar(nombre)
            escanear("8400000000017")
            nombre.assert(hasText(PRODUCTOS_DEMO.first().nombre))
            onNode(hasSetTextAction() and hasText("Código de barras")).assert(hasText("8400000000017"))
            onNode(hasSetTextAction() and hasText("Precio con IVA")).performTextReplacement("1,3")
            mainClock.advanceTimeBy(300)
            pulsar(onNodeWithText("Guardar cambios"))
            hasta { recibido.any { it.first == "/producto/1" } }
            val enviado = recibido.last { it.first == "/producto/1" }.second
            for (dato in listOf("\"precio\":1.3,", "\"codigoBarras\":\"8400000000017\"", "\"stockAnterior\":50")) {
                assertTrue(dato in enviado, "$dato en $enviado")
            }
        }
    }

    @Test
    fun `si no se puede guardar un cambio rapido se avisa y vuelve el dato anterior`() {
        val lista = PRODUCTOS_DEMO.take(3)
        var averiado = false
        conServidorFalso({ ruta ->
            when {
                ruta == "/auth/login" -> 200 to loginDeAna.second.replace("CAJERO", "ADMIN")
                ruta == "/producto" -> 200 to respuestaProductos
                ruta == "/producto/cambios" && averiado -> 500 to """{"codigo":500,"mensaje":"Error interno del servidor"}"""
                ruta == "/producto/cambios" -> 200 to respuestaProductos.replace("\"stock\":50", "\"stock\":52")
                else -> 200 to "[]"
            }
        }) {
            productos.cargarProductos("token-ana")
            hasta { productos.productos.value.size == 3 }
            pantalla({ PantallaProductos(onCrearProductoClick = {}, onVolverClick = {}, onEditarProductoClick = {}) }) {
                val id = lista.first().id
                esperar(hasText(lista.first().nombre))
                mainClock.advanceTimeBy(300)
                escribirEn("Stock", id, "55")
                tecla(Key.Enter)
                // Se envían las unidades que entran, y queda lo que diga el servidor (se han vendido 3)
                hasta { producto(id).stock == 52 }
                assertTrue("\"sumarStock\":5" in recibido.last().second, recibido.last().second)
                tecla(Key.Escape)

                averiado = true
                escribirEn("Precio", id, "8")
                tecla(Key.Enter)
                esperar(hasText("No se ha guardado", substring = true))
                assertEquals(lista.first().precio, producto(id).precio)
            }
        }
        productos.cargarProductos(DEMO_TOKEN)
    }

    /** Lo que han enviado las pantallas al servidor de mentira: ruta y cuerpo. */
    private val recibido = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()

    /** Servidor mínimo para provocar fallos: [responder] da el estado y el cuerpo de cada ruta. */
    /** Lo que contesta el servidor al registrar una venta de [producto]. */
    private fun ventaRegistrada(id: Int, producto: ProductoResponse) = Json.encodeToString(
        VENTAS_DEMO.first { !it.anulada }.copy(id = id, total = producto.precio)
    )

    @Test
    fun `sin conexion se cobra, se guarda y se envia sola al volver`() {
        var caido = false
        val cola: VentasSinConexion = koin.get()
        conServidorFalso({ ruta ->
            when {
                ruta == "/auth/login" -> loginDeAna
                ruta == "/ventas/aparato" -> 200 to """{"serie":"C1"}"""
                caido -> 502 to "Bad Gateway"
                ruta == "/producto" -> 200 to Json.encodeToString(PRODUCTOS_DEMO)
                ruta == "/caja/actual" -> 200 to """{"desde":"2026-01-01T08:00","hasta":"2026-01-01T09:00","numeroVentas":0,"efectivo":0.0,"tarjeta":0.0,"bizum":0.0,"anulado":0.0,"devuelto":0.0,"fondoAnterior":50.0}"""
                else -> 200 to "[]"
            }
        }) {
            runBlocking { cola.enviar("token-ana") }
            val p = PRODUCTOS_DEMO.first()
            pantalla({ Column { AvisoVentasPendientes(cola, "token-ana"); PantallaCobrar(onVolverClick = {}) } }) {
                koin.get<ProductoViewModel>().cargarProductos("token-ana")
                esperar(hasText(p.nombre))
                Thread.sleep(200)
                caido = true
                pulsar(onAllNodesWithText(p.nombre).onFirst())
                onNodeWithText("Finalizar venta").performClick()
                esperar(hasText("Venta completada"))
                onNodeWithText("C1-000001").assertExists()
                onNodeWithText("Guardada en este aparato", substring = true).assertExists()
                captura("sin-conexion-completada")
                pulsar(onNodeWithText("Siguiente venta"))
                esperar(hasText("Sin conexión · 1 venta por enviar"))
                assertEquals(p.stock - 1, koin.get<ProductoViewModel>().productos.value.first { it.id == p.id }.stock)
                captura("sin-conexion-aviso")
                pulsar(onNodeWithText("Ver"))
                esperar(hasText("Ventas por enviar"))
                captura("sin-conexion-lista")
            }
            caido = false
            pantalla({ PantallaCierreCaja(onVolverClick = {}) }) {
                esperar(hasText("Hay 1 venta por enviar", substring = true))
                onNode(hasSetTextAction() and hasText("Efectivo contado")).performTextReplacement("50")
                mainClock.advanceTimeBy(300)
                onAllNodesWithText("Cerrar caja").filterToOne(hasClickAction() and !isSelectable()).assertIsNotEnabled()
                captura("sin-conexion-cierre")
            }
            // El servidor contesta algo que no es una venta: no se puede dar por enviada
            runBlocking { cola.enviar("token-ana") }
            assertEquals(1, cola.pendientes.value.size)
            assertEquals(true, recibido.last { it.first == "/ventas" }.second.contains("\"numeroTicket\":\"C1-000001\""))
        }
        var vuelve = false
        conServidorFalso({ ruta ->
            when {
                ruta == "/auth/login" -> loginDeAna
                ruta == "/ventas" && vuelve -> 201 to ventaRegistrada(9, PRODUCTOS_DEMO.first())
                ruta == "/ventas" -> 502 to "Bad Gateway"
                else -> 200 to "[]"
            }
        }) {
            // Con la app abierta en cualquier pantalla y sin tocar nada
            pantalla({ AppPrincipal(auth.currentUser.value!!, onLogout = {}) }) {
                esperar(hasText("Sin conexión · 1 venta por enviar"))
                vuelve = true
                repeat(100) {
                    if (cola.pendientes.value.isNotEmpty()) { mainClock.advanceTimeBy(1000); Thread.sleep(20) }
                }
                mainClock.advanceTimeBy(300)
                onNodeWithText("por enviar", substring = true).assertDoesNotExist()
            }
            assertEquals(emptyList(), cola.pendientes.value)
            assertEquals(false, cola.sinConexion.value)
        }
    }

    private fun ComposeUiTest.captura(nombre: String) {
        val carpeta = System.getenv("CAPTURAS") ?: return
        onAllNodes(isRoot()).fetchSemanticsNodes().indices.forEach { i ->
            val imagen = org.jetbrains.skia.Image.makeFromBitmap(onAllNodes(isRoot())[i].captureToImage().asSkiaBitmap())
            java.io.File(carpeta, "$nombre-$i.png").writeBytes(imagen.encodeToData()!!.bytes)
        }
    }

    private fun conServidorFalso(responder: (String) -> Pair<Int, String>, prueba: () -> Unit) {
        val servidor = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        servidor.createContext("/") { peticion ->
            val enviado = peticion.requestBody.readBytes().decodeToString()
            if (enviado.isNotEmpty()) recibido += peticion.requestURI.path to enviado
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

    /** Una foto de 1200 × 600 con la mitad izquierda roja y la derecha azul, girada como las de un móvil si se pide. */
    private fun fotoDePrueba(formato: org.jetbrains.skia.EncodedImageFormat, orientacion: Int? = null): ByteArray {
        val lienzo = org.jetbrains.skia.Surface.makeRasterN32Premul(1200, 600)
        fun mitad(x: Float, tinta: Int) = lienzo.canvas.drawRect(
            org.jetbrains.skia.Rect.makeXYWH(x, 0f, 600f, 600f), org.jetbrains.skia.Paint().apply { color = tinta }
        )
        mitad(0f, org.jetbrains.skia.Color.RED)
        mitad(600f, org.jetbrains.skia.Color.BLUE)
        val bytes = lienzo.makeImageSnapshot().encodeToData(formato, 90)!!.bytes
        if (orientacion == null) return bytes
        val exif = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, 34) + "Exif".toByteArray() + byteArrayOf(0, 0) + "MM".toByteArray() +
            byteArrayOf(0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, orientacion.toByte(), 0, 0, 0, 0, 0, 0)
        return bytes.copyOfRange(0, 2) + exif + bytes.copyOfRange(2, bytes.size)
    }

    @Test
    fun `las fotos se reducen, se enderezan y salen en JPG`() {
        fun preparada(bytes: ByteArray) = javax.imageio.ImageIO.read(prepararFoto(bytes)!!.inputStream())
        fun esRojo(rgb: Int) = (rgb shr 16 and 0xFF) > 200 && (rgb and 0xFF) < 60
        for (formato in listOf("JPEG", "PNG", "WEBP")) {
            val foto = preparada(fotoDePrueba(org.jetbrains.skia.EncodedImageFormat.valueOf(formato)))
            assertEquals(800 to 400, foto.width to foto.height, formato)
            assertTrue(esRojo(foto.getRGB(100, 200)), formato)
        }
        // 6: hecha con el móvil en vertical, hay que girarla a la derecha y lo de la izquierda queda arriba
        val girada = preparada(fotoDePrueba(org.jetbrains.skia.EncodedImageFormat.JPEG, orientacion = 6))
        assertEquals(400 to 800, girada.width to girada.height)
        assertTrue(esRojo(girada.getRGB(200, 100)))
        assertFalse(esRojo(girada.getRGB(200, 700)))
        assertNull(prepararFoto("no es una foto".toByteArray()))
    }

    @Test
    fun `si la foto falla el producto no se crea dos veces y se puede reintentar`() {
        val nuevo = PRODUCTOS_DEMO.first().copy(id = 900, stock = 5)
        val json = Json.encodeToString(ProductoResponse.serializer(), nuevo)
        var averiado = true
        conServidorFalso({ ruta ->
            when {
                ruta == "/auth/login" -> loginDeAdmin
                ruta == "/producto/900/imagen" && averiado -> 503 to """{"codigo":503,"mensaje":"Falta la clave"}"""
                ruta.startsWith("/producto") -> 200 to json
                else -> 200 to "[]"
            }
        }) {
            recibido.clear()
            var guardado = false
            pantalla({
                PantallaFichaProducto(
                    PRODUCTOS_DEMO.first().copy(imagenUrl = null), token = "token-ana", onGuardado = { guardado = true }, onVolverClick = {},
                    elegirFoto = { fotoDePrueba(org.jetbrains.skia.EncodedImageFormat.PNG) }
                )
            }) {
                esperar(hasText("Añadir una foto"))
                pulsar(onNodeWithText("Añadir una foto"))
                esperar(hasText("La foto se subirá al guardar."))
                assertTrue(recibido.isEmpty(), "no se sube nada hasta guardar")
                pulsar(onNodeWithText("Quitar la foto"))
                onNodeWithText("Añadir una foto").assertExists()
                pulsar(onNodeWithText("Añadir una foto"))
                esperar(hasText("La foto se subirá al guardar."))
                pulsar(onNodeWithText("Guardar cambios"))
                esperar(hasText("El producto está guardado, pero la foto no", substring = true))
                assertFalse(guardado)
                averiado = false
                pulsar(onNodeWithText("Guardar cambios"))
                repeat(100) { if (!guardado) { mainClock.advanceTimeBy(100); Thread.sleep(20) } }
                assertTrue(guardado)
            }
            assertEquals(listOf("/producto/1", "/producto/900/imagen", "/producto/900", "/producto/900/imagen"), recibido.map { it.first })
            assertTrue("\"stockAnterior\":5" in recibido[2].second && "\"stock\":5" in recibido[2].second, recibido[2].second)
        }
    }

    private val loginDeAdmin get() = 200 to loginDeAna.second.replace("CAJERO", "ADMIN")

    private val hoy = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    private val apunte = MovimientoCajaResponse(1, "${hoy}T11:30:00", false, 40.0, "Panadero", "Ana")
    private val resumenCaja = ResumenCajaResponse(
        "${hoy}T09:00:00", "${hoy}T20:00:00", 12, efectivo = 210.5, tarjeta = 180.0, bizum = 35.0, anulado = 0.0, devuelto = 8.0,
        fondoAnterior = 100.0, marca = "4-12"
    )

    private fun cierre(id: Int, dia: LocalDate, diferencia: Double) = CierreCajaResponse(
        id, "Ana", resumenCaja.copy(desde = "${dia}T09:00:00", hasta = "${dia}T20:15:00", salidas = 40.0, movimientos = listOf(apunte)),
        100.0, 270.5, 270.5 + diferencia, diferencia, "Turno de tarde", 100.0
    )

    @Test
    fun `la caja parte del fondo anterior, cuenta las salidas y avisa si las cifras han cambiado`() {
        var resumen = resumenCaja
        var intentos = 0
        conServidorFalso({ ruta ->
            when (ruta) {
                "/auth/login" -> loginDeAna
                "/caja/actual" -> 200 to Json.encodeToString(ResumenCajaResponse.serializer(), resumen)
                "/caja/movimientos" -> {
                    resumen = resumen.copy(salidas = 40.0, movimientos = listOf(apunte), marca = "4-12-1")
                    201 to Json.encodeToString(MovimientoCajaResponse.serializer(), apunte)
                }
                "/caja/cierres" -> if (intentos++ == 0) {
                    resumen = resumen.copy(numeroVentas = 13, efectivo = 220.5, marca = "4-13-1")
                    409 to """{"codigo":409,"mensaje":"Ha habido ventas mientras contabas"}"""
                } else {
                    val hecho = cierre(5, hoy, 0.0)
                    resumen = ResumenCajaResponse("${hoy}T20:15:00", "${hoy}T20:15:01", 0, 0.0, 0.0, 0.0, 0.0, 0.0, fondoAnterior = 100.0, marca = "5-0")
                    201 to Json.encodeToString(CierreCajaResponse.serializer(), hecho)
                }
                else -> 200 to "[]"
            }
        }) {
            recibido.clear()
            pantalla({ PantallaCierreCaja(onVolverClick = {}) }) {
                esperar(hasText("Fondo inicial"))
                onNodeWithText("€ 310,50").assertExists()
                onNodeWithText("Historial").assertDoesNotExist()
                onNodeWithText("Cerrar caja").assertIsNotEnabled()

                pulsar(onNodeWithText("Sacar dinero"))
                esperar(hasText("Sacar dinero de la caja"))
                onNodeWithText("Apuntar").assertIsNotEnabled()
                onNode(hasSetTextAction() and hasText("Importe")).performTextInput("40")
                onNode(hasSetTextAction() and hasText("Motivo")).performTextInput("Panadero")
                mainClock.advanceTimeBy(300)
                pulsar(onNodeWithText("Apuntar"))
                esperar(hasText("€ 270,50"))
                onNodeWithText("Panadero").assertExists()

                fun campo(nombre: String) = onNode(hasSetTextAction() and hasText(nombre))
                campo("Efectivo contado").performTextInput("90")
                mainClock.advanceTimeBy(300)
                onNodeWithText("No puede ser más de lo que has contado").assertExists()
                campo("Efectivo contado").performTextReplacement("280,50")
                mainClock.advanceTimeBy(300)
                onNodeWithText("Sobran € 10,00").assertExists()
                onNodeWithText("€ 180,50").assertExists()

                pulsar(onNodeWithText("Cerrar caja"))
                pulsar(onNodeWithText("Sí, cerrar"))
                esperar(hasText("Ha habido ventas mientras contabas"))
                esperar(hasText("La caja cuadra"))
                campo("Efectivo contado").assert(hasText("280,50"))

                pulsar(onNodeWithText("Cerrar caja"))
                pulsar(onNodeWithText("Sí, cerrar"))
                esperar(hasText("Caja cerrada"))
                pulsar(onNodeWithText("Hecho"))
                esperar(hasText("Al escribirlo verás aquí si cuadra"))
            }
            val cierres = recibido.filter { it.first == "/caja/cierres" }.map { Json.decodeFromString(CierreCajaRequest.serializer(), it.second) }
            assertEquals(listOf("4-12-1", "4-13-1"), cierres.map { it.marca })
            assertEquals(CierreCajaRequest(100.0, 280.5, null, 100.0, "4-13-1"), cierres.last())
            assertFalse(recibido.any { it.first == "/caja/movimientos" && "claveIdempotencia" !in it.second })
        }
    }

    @Test
    fun `el historial suma el mes y ensenia cada cierre`() = conServidorFalso({ ruta ->
        when (ruta) {
            "/auth/login" -> loginDeAdmin
            "/caja/actual" -> 200 to Json.encodeToString(ResumenCajaResponse.serializer(), resumenCaja)
            "/caja/cierres" -> 200 to Json.encodeToString(
                ListSerializer(CierreCajaResponse.serializer()), listOf(cierre(3, hoy, -5.5), cierre(2, hoy, 2.0), cierre(1, hoy, 0.0))
            )
            else -> 200 to "[]"
        }
    }) {
        pantalla({ PantallaCierreCaja(onVolverClick = {}) }) {
            esperar(hasText("Historial"))
            pulsar(onNodeWithText("Historial"))
            esperar(hasText("Faltan € 3,50"))
            onNodeWithText("1 de 3").assertExists()
            pulsar(onAllNodesWithContentDescription("Ver detalle").onFirst())
            onNodeWithText("Panadero").assertExists()
            onNodeWithText("€ 265,00").assertExists()
        }
    }

    @Test
    fun `los cierres se guardan en PDF`() {
        val lista = listOf(cierre(2, hoy, -5.5), cierre(1, hoy, 0.0))
        val archivo = java.io.File.createTempFile("cierre", ".pdf")
        try {
            generarPdfCierre(archivo.path, "Tienda", lista.first())
            assertEquals("%PDF", archivo.readBytes().decodeToString(0, 4))
            generarPdfCierres(archivo.path, "Tienda", "Diciembre", lista)
            assertEquals("%PDF", archivo.readBytes().decodeToString(0, 4))
        } finally {
            archivo.delete()
        }
    }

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
