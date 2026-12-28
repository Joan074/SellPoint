package org.joan.project.pantallas

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.*
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.items.AvisoCarga
import org.joan.project.pantallas.reportes.*
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.NegocioViewModel
import org.joan.project.viewmodel.ProductoViewModel
import org.joan.project.viewmodel.VentaViewModel
import org.joan.project.visual.*
import org.koin.compose.koinInject
import java.io.File

private enum class Pestana(val titulo: String) {
    RESUMEN("Resumen"), PRODUCTOS("Productos"), HORARIOS("Horarios"), PERSONAS("Personas"), VENTAS("Ventas")
}

/** Ventas del periodo de comparación y a qué periodo corresponden las que hay cargadas. */
private class Cargado(val periodo: Periodo, val anteriores: List<VentaResponse>)

@Composable
fun PantallaReporteVentas(
    ventaViewModel: VentaViewModel = koinInject(),
    authViewModel: AuthViewModel = koinInject(),
    negocioViewModel: NegocioViewModel = koinInject(),
    productoViewModel: ProductoViewModel = koinInject(),
    onVolverClick: () -> Unit
) {
    fun ahora() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    var periodo by remember { mutableStateOf(ahora().let { Periodo.de(TipoPeriodo.SEMANA, it.date, it) }) }
    var pestana by remember { mutableStateOf(Pestana.RESUMEN) }
    var sacandoLista by remember { mutableStateOf(false) }
    var eligiendoFechas by remember { mutableStateOf(false) }
    var intento by remember { mutableStateOf(0) }
    var cargado by remember { mutableStateOf<Cargado?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorAccion by remember { mutableStateOf<String?>(null) }
    var ventaAAnular by remember { mutableStateOf<VentaResponse?>(null) }
    var ventaADevolver by remember { mutableStateOf<VentaResponse?>(null) }

    val token by authViewModel.token.collectAsState()
    val todas by ventaViewModel.ventas.collectAsState()
    val catalogo by productoViewModel.productos.collectAsState()
    val negocio by negocioViewModel.datos.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(token) { token?.let { if (productoViewModel.productos.value.isEmpty()) productoViewModel.cargarProductos(it) } }
    LaunchedEffect(token, periodo, intento) {
        val sesion = token ?: return@LaunchedEffect
        error = null
        try {
            val anteriores = ventaViewModel.consultarParaReporte(
                sesion, periodo.rango.let { it.desde..it.hasta }, periodo.anterior?.let { it.desde..it.hasta }
            )
            cargado = Cargado(periodo, anteriores)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "No se han podido cargar las ventas. ${e.message.orEmpty()}".trim()
        }
    }

    val datos = cargado?.takeIf { it.periodo == periodo }
    val ventas = remember(todas, datos) { if (datos == null) emptyList() else todas.filter { it.momento.date in periodo.rango } }
    val informe = remember(ventas, datos, catalogo) {
        datos?.let { d ->
            val categorias = catalogo.associate { it.id to it.categoria.nombre }
            val corte = periodo.corteAnterior
            Informe(
                periodo, Estadisticas(ventas, categorias),
                corte?.let { Estadisticas(d.anteriores.filter { v -> v.momento <= it }, categorias) }, catalogo
            )
        }
    }

    ventaAAnular?.let { venta ->
        AlertDialog(
            onDismissRequest = { ventaAAnular = null },
            title = { Text("Anular venta") },
            text = { Text("Se anulará ${venta.numeroTicket ?: "la venta"} (%.2f €) y se repondrá el stock.".format(venta.total)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        ventaAAnular = null
                        errorAccion = null
                        ventaViewModel.anularVenta(token.orEmpty(), venta.id, onSuccess = {}, onError = { errorAccion = it })
                    }
                ) { Text("Anular venta") }
            },
            dismissButton = { OutlinedButton(onClick = { ventaAAnular = null }) { Text("Cancelar") } }
        )
    }
    ventaADevolver?.let { venta ->
        DevolucionDialog(
            venta = venta,
            onCerrar = { ventaADevolver = null },
            onConfirmar = { request ->
                ventaViewModel.devolver(token.orEmpty(), venta.id, request)
                ventaADevolver = null
            },
            scope = scope
        )
    }
    if (eligiendoFechas) DialogoFechas(
        hoy = periodo.ahora.date,
        onCerrar = { eligiendoFechas = false },
        onElegir = { desde, hasta -> eligiendoFechas = false; periodo = Periodo.entre(desde, hasta, ahora()) }
    )

    if (sacandoLista) DialogoListaPdf(
        inicial = periodo, ahora = ::ahora,
        consultar = { ventaViewModel.consultar(token.orEmpty(), it.desde, it.hasta) },
        negocio = negocio.nombre, onCerrar = { sacandoLista = false }
    )

    fun exportar(informe: Informe) {
        errorAccion = null
        val ruta = seleccionarRutaPdf() ?: return
        try {
            generarPdfReporte(ruta, negocio.nombre, informe)
            abrirArchivoConViewer(File(ruta))
        } catch (e: Exception) {
            errorAccion = "No se ha podido guardar el PDF. Si lo tienes abierto, ciérralo y prueba otra vez."
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val ancha = maxWidth >= 900.dp
        val margen = if (maxWidth < 600.dp) 12.dp else 24.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = 8.dp, end = margen, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onVolverClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                Text("Reportes", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                // En Ventas se saca la lista, con sus propias fechas; en las demás, el informe que se está viendo
                val lista = pestana == Pestana.VENTAS
                if (pdfDisponible) OutlinedButton(
                    onClick = { if (lista) sacandoLista = true else informe?.let(::exportar) },
                    enabled = lista || ventas.isNotEmpty(), shape = MaterialTheme.shapes.small
                ) {
                    Icon(Icons.Default.PictureAsPdf, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (lista) "Lista en PDF" else "Guardar PDF")
                }
            }

            SelectorPeriodo(
                periodo, Modifier.padding(horizontal = margen),
                onTipo = {
                    if (it == TipoPeriodo.FECHAS) eligiendoFechas = true
                    else periodo = ahora().let { t -> Periodo.de(it, t.date, t) }
                },
                onMover = { periodo = periodo.mover(it) }
            )

            ScrollableTabRow(
                selectedTabIndex = pestana.ordinal, edgePadding = margen, divider = {},
                containerColor = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground
            ) {
                Pestana.entries.forEach { p -> Tab(pestana == p, { pestana = p }, text = { Text(p.titulo) }) }
            }
            HorizontalDivider()

            errorAccion?.let { Text(it, Modifier.padding(horizontal = margen, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }

            when {
                error != null -> AvisoCarga(error!!, onReintentar = { intento++ }, Modifier.padding(margen))
                informe == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                ventas.isEmpty() -> Box(Modifier.fillMaxSize().padding(margen), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No hay ventas en estas fechas", style = MaterialTheme.typography.titleMedium)
                        TextoSuave("Prueba con otro periodo o con las flechas de arriba.")
                    }
                }
                pestana == Pestana.VENTAS -> ListaVentas(
                    ventas, authViewModel.esAdmin,
                    onDevolver = { ventaADevolver = it },
                    onAnular = { ventaAAnular = it },
                    onReimprimir = {
                        val archivo = nuevoArchivoTicket()
                        generarTicketPDF(it, archivo, negocio)
                        archivo.deleteOnExit()
                        abrirArchivoConViewer(archivo)
                    },
                    modifier = Modifier.padding(start = margen, end = margen, top = 16.dp)
                )
                else -> key(pestana) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = margen, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        when (pestana) {
                            Pestana.PRODUCTOS -> PestanaProductos(informe, ancha)
                            Pestana.HORARIOS -> PestanaHorarios(informe, ancha)
                            Pestana.PERSONAS -> PestanaPersonas(informe, ancha)
                            else -> PestanaResumen(informe, ancha)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SelectorPeriodo(periodo: Periodo, modifier: Modifier, onTipo: (TipoPeriodo) -> Unit, onMover: (Int) -> Unit) =
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.Center) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TipoPeriodo.entries.forEach { FilterChip(periodo.tipo == it, { onTipo(it) }, { Text(it.nombre) }) }
        }
        Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            val conFlechas = periodo.tipo != TipoPeriodo.FECHAS
            if (conFlechas) IconButton(onClick = { onMover(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Periodo anterior") }
            Column(Modifier.widthIn(min = 230.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(periodo.titulo, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                if (periodo.tipo != TipoPeriodo.DIA || periodo.titulo.length < 6) Text(
                    periodo.fechas, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (conFlechas) IconButton(onClick = { onMover(1) }, enabled = periodo.haySiguiente) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Periodo siguiente")
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DialogoFechas(hoy: LocalDate, onCerrar: () -> Unit, onElegir: (LocalDate, LocalDate) -> Unit) {
    // El calendario trabaja con días en UTC
    fun Long.fecha() = Instant.fromEpochMilliseconds(this).toLocalDateTime(TimeZone.UTC).date
    val estado = rememberDateRangePickerState(
        yearRange = 2020..hoy.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.fecha() <= hoy
        }
    )
    val colores = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface)
    fun Long?.texto(vacio: String) = this?.fecha()?.corta() ?: vacio
    DatePickerDialog(
        colors = colores,
        onDismissRequest = onCerrar,
        confirmButton = {
            TextButton(
                enabled = estado.selectedStartDateMillis != null,
                onClick = {
                    val desde = estado.selectedStartDateMillis!!.fecha()
                    onElegir(desde, estado.selectedEndDateMillis?.fecha() ?: desde)
                }
            ) { Text("Ver estas fechas") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } }
    ) {
        DateRangePicker(
            estado, Modifier.height(460.dp), colors = colores,
            title = { Text("Elige el primer día y el último", Modifier.padding(start = 24.dp, top = 16.dp)) },
            headline = {
                Text(
                    "Del ${estado.selectedStartDateMillis.texto("…")} al ${estado.selectedEndDateMillis.texto("…")}",
                    Modifier.padding(start = 24.dp, bottom = 12.dp), style = MaterialTheme.typography.titleLarge
                )
            },
            showModeToggle = false
        )
    }
}
