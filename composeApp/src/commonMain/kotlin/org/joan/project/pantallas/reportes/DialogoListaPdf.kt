package org.joan.project.pantallas.reportes

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.pantallas.DialogoFechas
import org.joan.project.pantallas.SelectorPeriodo
import org.joan.project.pantallas.cobrar.money
import org.joan.project.visual.abrirArchivoConViewer
import org.joan.project.visual.generarPdfVentas
import org.joan.project.visual.seleccionarRutaPdf
import java.io.File
import kotlin.math.ceil

/** Ventas que caben en una hoja de la lista. */
private const val LINEAS_POR_PAGINA = 48.0

/** Lo que ocupa la cabecera de cada día, en líneas de venta. */
private const val LINEAS_POR_DIA = 1.6

/** Elige de qué fechas se saca la lista de ventas y avisa de lo larga que será antes de guardarla. */
@Composable
internal fun DialogoListaPdf(
    inicial: Periodo,
    ahora: () -> LocalDateTime,
    consultar: suspend (Rango) -> List<VentaResponse>,
    negocio: String,
    onCerrar: () -> Unit,
    elegirRuta: () -> String? = ::seleccionarRutaPdf,
    abrir: (File) -> Unit = ::abrirArchivoConViewer
) {
    var periodo by remember { mutableStateOf(inicial) }
    var eligiendoFechas by remember { mutableStateOf(false) }
    var ventas by remember { mutableStateOf<List<VentaResponse>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var fallo by remember { mutableStateOf(false) }
    var intento by remember { mutableStateOf(0) }
    var guardando by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(periodo, intento) {
        ventas = null
        error = null
        fallo = false
        try {
            ventas = consultar(periodo.rango)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fallo = true
            error = "No se han podido cargar las ventas. ${e.message.orEmpty()}".trim()
        }
    }

    if (eligiendoFechas) return DialogoFechas(
        hoy = periodo.ahora.date,
        onCerrar = { eligiendoFechas = false },
        onElegir = { desde, hasta -> eligiendoFechas = false; periodo = Periodo.entre(desde, hasta, ahora()) }
    )

    fun guardar(lista: List<VentaResponse>) {
        val ruta = elegirRuta() ?: return
        guardando = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { generarPdfVentas(ruta, negocio, periodo.fechas, lista) }
                abrir(File(ruta))
                onCerrar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                guardando = false
                error = "No se ha podido guardar el PDF. Si lo tienes abierto, ciérralo y prueba otra vez."
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!guardando) onCerrar() },
        title = { Text("Lista de ventas en PDF") },
        text = {
            Column {
                TextoSuave("Elige de qué fechas quieres la lista.")
                SelectorPeriodo(
                    periodo, Modifier,
                    onTipo = {
                        if (it == TipoPeriodo.FECHAS) eligiendoFechas = true
                        else periodo = ahora().let { t -> Periodo.de(it, t.date, t) }
                    },
                    onMover = { periodo = periodo.mover(it) }
                )
                Spacer(Modifier.height(8.dp))
                val lista = ventas
                when {
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    lista == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> Text(resumenLista(lista), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            if (fallo) Button(onClick = { intento++ }) { Text("Reintentar") }
            else Button(
                onClick = { ventas?.let(::guardar) },
                enabled = !guardando && ventas.orEmpty().any { !it.anulada }
            ) { Text(if (guardando) "Guardando…" else "Guardar lista") }
        },
        dismissButton = { OutlinedButton(onClick = onCerrar, enabled = !guardando) { Text("Cancelar") } }
    )
}

/** "494 ventas, € 2.544,60. Unas 13 páginas." */
internal fun resumenLista(ventas: List<VentaResponse>): String {
    val validas = ventas.filterNot { it.anulada }
    if (validas.isEmpty()) return "No hay ventas en estas fechas."
    val paginas = paginasLista(ventas)
    return "${plural(validas.size, "venta", "ventas")}, ${money(validas.sumOf { it.importeNeto })}. " +
        if (paginas == 1) "Cabe en una página." else "Unas ${entero(paginas)} páginas."
}

/** Páginas aproximadas que ocupará la lista; la primera lleva además el título y el total. */
internal fun paginasLista(ventas: List<VentaResponse>): Int {
    val validas = ventas.filterNot { it.anulada }
    val lineas = validas.size + validas.distinctBy { it.momento.date }.size * LINEAS_POR_DIA + 7
    return ceil(lineas / LINEAS_POR_PAGINA).toInt()
}
