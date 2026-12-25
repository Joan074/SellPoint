package org.joan.project

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.russhwolf.settings.PreferencesSettings
import com.russhwolf.settings.Settings
import org.joan.project.pantallas.*
import org.joan.project.pantallas.Pantalla
import org.joan.project.viewmodel.*
import org.joan.project.visual.SellPointTheme
import org.koin.core.context.startKoin
import org.koin.dsl.module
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
}
