package org.joan.project.pantallas.caja

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlin.time.Clock
import kotlinx.datetime.*
import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.items.AvisoCarga
import org.joan.project.pantallas.cobrar.money
import org.joan.project.pantallas.reportes.*
import org.joan.project.viewmodel.CajaViewModel
import org.joan.project.visual.pdfDisponible
import kotlin.math.abs
import kotlin.math.ceil

/** Los cierres de un mes: cuánto se ha descuadrado, qué días y el detalle de cada uno. */
@Composable
internal fun HistorialCaja(
    token: String, caja: CajaViewModel, intento: Int, ancha: Boolean, margen: Dp,
    onReintentar: () -> Unit, onPdf: (CierreCajaResponse) -> Unit, onPdfMes: (String, List<CierreCajaResponse>) -> Unit
) {
    var mes by remember {
        val ahora = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        mutableStateOf(Periodo.de(TipoPeriodo.MES, ahora.date, ahora))
    }
    var cargados by remember { mutableStateOf<Pair<Periodo, List<CierreCajaResponse>>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var abierto by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(token, mes, intento) {
        error = null
        try {
            cargados = mes to caja.historial(token, "${mes.completo.desde}T00:00:00", "${mes.completo.hasta}T23:59:59.999999")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "No se han podido cargar los cierres. ${e.message.orEmpty()}".trim()
        }
    }
    val cierres = cargados?.takeIf { it.first == mes }?.second

    Column(Modifier.fillMaxSize().padding(horizontal = margen)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { mes = mes.mover(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior") }
            Text(
                mes.titulo, Modifier.widthIn(min = 170.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
            )
            IconButton(onClick = { mes = mes.mover(1) }, enabled = mes.haySiguiente) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente")
            }
            Spacer(Modifier.weight(1f))
            if (pdfDisponible) OutlinedButton(
                onClick = { cierres?.let { onPdfMes(mes.titulo, it) } }, enabled = !cierres.isNullOrEmpty(), shape = MaterialTheme.shapes.small
            ) { Text("PDF del mes") }
        }
        when {
            error != null -> AvisoCarga(error!!, onReintentar)
            cierres == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            cierres.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("No hay cierres en ${mes.titulo.lowercase()}", style = MaterialTheme.typography.titleMedium)
            }
            else -> {
                val balance = remember(cierres) { BalanceCierres(cierres) }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                    item {
                        if (ancha) Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            ResumenMes(balance, cierres.size, Modifier.weight(1f).fillMaxHeight())
                            Descuadres(balance, mes.rango, Modifier.weight(2f).fillMaxHeight())
                        } else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            ResumenMes(balance, cierres.size)
                            Descuadres(balance, mes.rango)
                        }
                        Text(
                            "Cierres del mes", Modifier.padding(top = 20.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
                        )
                    }
                    items(cierres, key = { it.id }) { c ->
                        Surface(
                            shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, COLOR_REJILLA), modifier = Modifier.fillMaxWidth()
                        ) { Cierre(c, abierto == c.id, ancha, { abierto = if (abierto == c.id) null else c.id }, { onPdf(c) }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResumenMes(balance: BalanceCierres, cierres: Int, modifier: Modifier = Modifier) =
    Tarjeta("Balance del mes", modifier, explicacion = "Lo que ha sobrado menos lo que ha faltado") {
        Text(
            textoDiferencia(balance.descuadre).replace("La caja cuadra", "Sin descuadre"),
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = colorDiferencia(balance.descuadre)
        )
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fila("Total que ha sobrado", money(balance.sobras))
            Fila("Total que ha faltado", money(balance.faltas))
            Fila("Cierres que cuadran", "${balance.cuadrados} de $cierres")
        }
    }

/** Una columna por día: hacia arriba si sobró dinero y hacia abajo si faltó. */
@Composable
private fun Descuadres(balance: BalanceCierres, rango: Rango, modifier: Modifier = Modifier) =
    Tarjeta("Sobras y faltas por día", modifier) {
        val dias = remember(rango) { (0 until rango.dias).map { rango.desde.mas(it) } }
        var elegido by remember(balance) { mutableStateOf<Int?>(null) }
        val colorFalta = MaterialTheme.colorScheme.error
        val medidor = rememberTextMeasurer()
        val estilo = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        val tope = remember(balance) { marcasEje(balance.porDia.values.maxOf { abs(it) }).last() }
        val eje = remember(tope, estilo) { listOf(tope, 0.0, -tope).map { it to medidor.measure(money(it).removeSuffix(",00"), estilo) } }
        val etiquetas = remember(dias, estilo) { dias.map { medidor.measure("${it.day}", estilo) } }
        val margen = (eje.maxOf { it.second.size.width } + 24).toFloat()

        fun descripcion(dia: LocalDate) = balance.porDia[dia]?.let(::textoDiferencia) ?: "No se cerró la caja"
        Detalle(
            elegido?.let { dias.getOrNull(it) }?.let { "${it.larga().replaceFirstChar { c -> c.uppercase() }}: ${descripcion(it)}" },
            "Señala o toca un día para ver el detalle."
        )
        Canvas(
            Modifier.fillMaxWidth().height(200.dp)
                .semantics {
                    contentDescription = "Gráfico de descuadres. " + balance.porDia.toSortedMap().map { (d, v) -> "${d.corta()}: ${textoDiferencia(v)}" }.joinToString()
                }
                .senalar(dias) { punto, tamano ->
                    val hueco = (tamano.width - margen) / dias.size
                    elegido = punto?.takeIf { it.x >= margen }?.let { ((it.x - margen) / hueco).toInt() }?.takeIf { it in dias.indices }
                }
        ) {
            val techo = eje.first().second.size.height / 2f
            val suelo = size.height - etiquetas.maxOf { it.size.height } - 8.dp.toPx() - techo
            val centro = (techo + suelo) / 2
            val escala = (centro - techo) / tope.toFloat()
            eje.forEach { (valor, texto) ->
                val y = centro - valor.toFloat() * escala
                drawLine(if (valor == 0.0) COLOR_ANTERIOR else COLOR_REJILLA, Offset(margen, y), Offset(size.width, y), 1.dp.toPx())
                drawText(texto, topLeft = Offset(margen - 12 - texto.size.width, y - texto.size.height / 2f))
            }
            val hueco = (size.width - margen) / dias.size
            val ancho = (hueco * 0.72f).coerceIn(1f, 24.dp.toPx())
            val cada = ceil((etiquetas.maxOf { it.size.width } + 8.dp.toPx()) / hueco).toInt().coerceAtLeast(1)
            dias.forEachIndexed { i, dia ->
                val x = margen + hueco * (i + 0.5f)
                if (i == elegido) drawRect(COLOR_REJILLA.copy(alpha = 0.6f), Offset(margen + hueco * i, techo), Size(hueco, suelo - techo))
                balance.porDia[dia]?.let { valor ->
                    val alto = abs(valor).toFloat() * escala
                    if (valor == 0.0) drawCircle(COLOR_ACTUAL, 3.dp.toPx(), Offset(x, centro))
                    else drawRoundRect(
                        if (valor > 0) COLOR_ACTUAL else colorFalta,
                        Offset(x - ancho / 2, if (valor > 0) centro - alto else centro), Size(ancho, alto),
                        CornerRadius(minOf(3.dp.toPx(), ancho / 2, alto / 2))
                    )
                }
                if (i % cada == 0) drawText(etiquetas[i], topLeft = Offset(x - etiquetas[i].size.width / 2f, suelo + techo + 8.dp.toPx()))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Leyenda(COLOR_ACTUAL, "Sobra (punto: cuadra)")
            Leyenda(colorFalta, "Falta")
        }
    }

@Composable
private fun Cierre(c: CierreCajaResponse, abierto: Boolean, ancha: Boolean, onAbrir: () -> Unit, onPdf: () -> Unit) = Column {
    Row(Modifier.fillMaxWidth().clickable(onClick = onAbrir).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(fechaHora(c.resumen.hasta), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            TextoSuave("${c.empleado}, ${money(c.resumen.total)} en ${plural(c.resumen.numeroVentas, "venta", "ventas")}")
            c.nota?.let { TextoSuave("Nota: $it") }
        }
        Text(
            if (c.diferencia == 0.0) "Cuadra" else textoDiferencia(c.diferencia), color = colorDiferencia(c.diferencia),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.width(8.dp))
        Icon(if (abierto) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (abierto) "Cerrar detalle" else "Ver detalle")
    }
    if (abierto) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider(color = COLOR_REJILLA)
        TextoSuave("Desde el ${fechaHora(c.resumen.desde)} hasta el ${fechaHora(c.resumen.hasta)}")
        val cajon: @Composable (Modifier) -> Unit = { m ->
            Bloque("El cajón", m) { cuentas(c).forEach { (n, v) -> Fila(n, v, destacada = n == "Debería haber" || n == "Efectivo contado") } }
        }
        val cobrado: @Composable (Modifier) -> Unit = { m -> Bloque("Todo lo cobrado", m) { Cobrado(c.resumen) } }
        if (ancha) Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) { cajon(Modifier.weight(1f)); cobrado(Modifier.weight(1f)) }
        else { cajon(Modifier); cobrado(Modifier) }
        if (c.resumen.movimientos.isNotEmpty()) Bloque("Entradas y salidas") { c.resumen.movimientos.forEach { MovimientoCaja(it) } }
        if (pdfDisponible) OutlinedButton(onClick = onPdf) { Text("Guardar PDF") }
    }
}

@Composable
private fun Bloque(titulo: String, modifier: Modifier = Modifier, contenido: @Composable ColumnScope.() -> Unit) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(titulo, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        contenido()
    }
