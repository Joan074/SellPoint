package org.joan.project.pantallas.reportes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.joan.project.pantallas.cobrar.money
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

// Comprobados para que se distingan también con daltonismo; cada color va siempre con su nombre al lado
internal val COLOR_ACTUAL = Color(0xFF00897B)
internal val COLOR_ANTERIOR = Color(0xFFBCC4CC)
internal val COLOR_REJILLA = Color(0xFFE6E9ED)
internal val COLOR_SUBE = Color(0xFF006C10)
internal val COLOR_MEJOR = Color(0xFF00574B)
internal val COLOR_GUIA = Color(0xFFD3D9DF)
internal val COLOR_EJE = Color(0xFF8E9399)
internal val COLOR_MEDIA = Color(0xFF1C2B3A)

/** Qué tipo de información lleva una tarjeta; solo tiñe el recuadro de su icono. */
internal enum class Tono(val fondo: Color, val tinta: Color) {
    DINERO(Color(0xFFDDF0ED), Color(0xFF00695C)),
    NEUTRO(Color(0xFFE8ECF0), Color(0xFF42525F)),
    AVISO(Color(0xFFFBEBD3), Color(0xFF8A5200))
}

/** Cifras de ancho fijo, para que las columnas de números queden alineadas. */
internal fun TextStyle.cifras() = copy(fontFeatureSettings = "tnum")

/** "1.403" */
internal fun entero(n: Int) = n.toString().reversed().chunked(3).joinToString(".").reversed()

/** Un importe con el símbolo y los céntimos más pequeños, para que se lean primero los euros. */
@Composable
internal fun Cifra(texto: String, estilo: TextStyle) {
    val menor = SpanStyle(fontSize = estilo.fontSize * 0.6f, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(buildAnnotatedString {
        append(texto)
        if (texto.startsWith("€ ")) addStyle(menor, 0, 2)
        texto.indexOf(',').takeIf { it >= 0 }?.let { addStyle(menor, it, texto.length) }
    }, style = estilo, maxLines = 1)
}

internal fun colorPago(metodo: String): Color = when (metodo) {
    "EFECTIVO" -> COLOR_ACTUAL
    "TARJETA" -> Color(0xFF257DE0)
    "BIZUM" -> Color(0xFFF47230)
    else -> Color(0xFF8E9399)
}

internal fun nombrePago(metodo: String) = metodo.lowercase().replaceFirstChar { it.uppercase() }

/** "12,5" con [decimales] fijos. */
internal fun numero(valor: Double, decimales: Int = 1): String = "%.${decimales}f".format(valor).replace('.', ',')

internal fun porcentaje(parte: Double, total: Double): Int = if (total <= 0.0) 0 else (parte / total * 100).roundToInt()

internal fun plural(n: Int, uno: String, varios: String) = "${entero(n)} ${if (n == 1) uno else varios}"

/** Recuadro con título y una línea que explica qué se está viendo. */
@Composable
internal fun Tarjeta(
    titulo: String,
    modifier: Modifier = Modifier,
    explicacion: String? = null,
    accion: (@Composable () -> Unit)? = null,
    icono: ImageVector? = null,
    tono: Tono = Tono.NEUTRO,
    contenido: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, COLOR_REJILLA)
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icono?.let {
                    Box(Modifier.size(38.dp).background(tono.fondo, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
                        Icon(it, null, Modifier.size(20.dp), tint = tono.tinta)
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(titulo, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    explicacion?.let { TextoSuave(it) }
                }
                accion?.invoke()
            }
            Spacer(Modifier.height(16.dp))
            contenido()
        }
    }
}

@Composable
internal fun TextoSuave(texto: String, modifier: Modifier = Modifier) =
    Text(texto, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Por encima de mil el porcentaje exacto ya no dice nada: pasa cuando antes casi no había ventas. */
internal fun textoCambio(cambio: Int) = if (abs(cambio) > 999) "Más de 999 %" else "${abs(cambio)} %"

/** Flecha y porcentaje de cambio. Sin nada con lo que comparar lo dice en vez de inventar un número. */
@Composable
internal fun Variacion(cambio: Int?, modifier: Modifier = Modifier) {
    val color = when {
        cambio == null || cambio == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
        cambio > 0 -> COLOR_SUBE
        else -> MaterialTheme.colorScheme.error
    }
    Row(
        modifier.background(color.copy(alpha = 0.09f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (cambio != null && cambio != 0) Icon(
            if (cambio > 0) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
            contentDescription = if (cambio > 0) "Sube" else "Baja",
            modifier = Modifier.size(16.dp), tint = color
        )
        Text(
            when (cambio) { null -> "Sin datos antes"; 0 -> "Igual"; else -> textoCambio(cambio) },
            color = color, style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
internal fun Leyenda(color: Color, texto: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(12.dp).background(color, RoundedCornerShape(3.dp)))
    Spacer(Modifier.width(6.dp))
    Text(texto, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Línea fija bajo el título con el detalle de lo que se señala; con el dedo funciona igual que con el ratón. */
@Composable
internal fun Detalle(texto: String?, ayuda: String) = Text(
    texto ?: ayuda,
    modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
    style = MaterialTheme.typography.bodyMedium,
    fontWeight = if (texto == null) FontWeight.Normal else FontWeight.SemiBold,
    color = if (texto == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
)

/** Avisa de la posición señalada, o null cuando el ratón sale. */
internal fun Modifier.senalar(clave: Any?, alSenalar: (Offset?, IntSize) -> Unit) = pointerInput(clave) {
    awaitPointerEventScope {
        while (true) {
            val evento = awaitPointerEvent()
            if (evento.type == PointerEventType.Exit) alSenalar(null, size)
            else evento.changes.firstOrNull()?.let { alSenalar(it.position, size) }
        }
    }
}

/** Marcas redondas del eje: 0, 50, 100, 150… La última siempre llega a [maximo]. */
internal fun marcasEje(maximo: Double): List<Double> {
    if (maximo <= 0.0) return listOf(0.0, 1.0)
    val bruto = maximo / 4
    val base = 10.0.pow(floor(log10(bruto)))
    val paso = maxOf(1.0, listOf(1.0, 2.0, 5.0, 10.0).first { it * base >= bruto * 0.999 } * base)
    return (0..ceil(maximo / paso).toInt()).map { it * paso }
}

private fun DrawScope.columna(color: Color, x: Float, ancho: Float, alto: Float, base: Float) {
    if (alto <= 0f) return
    val r = CornerRadius(minOf(4.dp.toPx(), ancho / 2, alto))
    drawPath(Path().apply { addRoundRect(RoundRect(x, base - alto, x + ancho, base, topLeftCornerRadius = r, topRightCornerRadius = r)) }, color)
}

/** Línea de referencia de un gráfico, con el nombre que lleva en la leyenda. */
internal data class Referencia(val nombre: String, val valor: Double)

private fun DrawScope.discontinua(color: Color, y: Float, desde: Float, grosor: Dp, trazo: Dp) = drawLine(
    color, Offset(desde, y), Offset(size.width, y), grosor.toPx(),
    pathEffect = PathEffect.dashPathEffect(floatArrayOf(trazo.toPx(), trazo.toPx()))
)

/**
 * Columnas en euros. Con [leyendaAnterior] pinta al lado, en gris, las del periodo comparado.
 * La columna más alta, o la señalada, lleva su importe encima.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GraficoColumnas(
    tramos: List<Tramo>,
    leyendaActual: String,
    leyendaAnterior: String?,
    modifier: Modifier = Modifier,
    alto: Dp = 260.dp,
    media: Boolean = false,
    referencia: Referencia? = null
) {
    var elegido by remember(tramos) { mutableStateOf<Int?>(null) }
    val comparar = leyendaAnterior != null && tramos.any { (it.anterior ?: 0.0) > 0.0 }
    val medidor = rememberTextMeasurer()
    val estilo = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val marcas = remember(tramos, comparar) {
        marcasEje(tramos.maxOfOrNull { maxOf(it.total, if (comparar) it.anterior ?: 0.0 else 0.0) } ?: 0.0)
    }
    val ejeY = remember(marcas, estilo) { marcas.map { medidor.measure(money(it).removeSuffix(",00"), estilo) } }
    val ejeX = remember(tramos, estilo) { tramos.map { medidor.measure(it.corto, estilo) } }
    val margen = (ejeY.maxOf { it.size.width } + 24).toFloat()
    val mejor = tramos.indices.maxByOrNull { tramos[it].total }?.takeIf { tramos[it].total > 0 }
    val rotulado = elegido?.takeIf { tramos[it].total > 0 } ?: mejor
    val estiloRotulo = MaterialTheme.typography.labelMedium.copy(color = COLOR_MEDIA, fontWeight = FontWeight.SemiBold)
    val rotulo = remember(tramos, rotulado, estiloRotulo) { rotulado?.let { medidor.measure(money(tramos[it].total), estiloRotulo) } }
    val fondo = MaterialTheme.colorScheme.surface

    val detalle = elegido?.let { tramos.getOrNull(it) }?.let { t ->
        buildString {
            append(t.largo).append(": ").append(money(t.total))
            if (!media) append(" en ").append(plural(t.ventas, "venta", "ventas"))
            if (comparar && t.anterior != null) append(". Antes: ").append(money(t.anterior))
        }
    }
    Column(modifier) {
        Detalle(detalle, "Señala o toca una columna para ver el detalle.")
        Canvas(
            Modifier.fillMaxWidth().height(alto)
                .semantics { contentDescription = "Gráfico de columnas. " + tramos.joinToString { "${it.largo}: ${money(it.total)}" } }
                .senalar(tramos) { punto, tamano ->
                    val hueco = (tamano.width - margen) / tramos.size
                    elegido = punto?.let { ((it.x - margen) / hueco).toInt() }?.takeIf { punto.x >= margen && it in tramos.indices }
                }
        ) {
            val altoEtiqueta = ejeX.maxOf { it.size.height } + 8.dp.toPx()
            val base = size.height - altoEtiqueta
            // Arriba queda sitio para el importe aunque la columna llegue a la última marca
            val techo = estiloRotulo.lineHeight.toPx() + 8.dp.toPx()
            val escala = (base - techo) / marcas.last().toFloat()
            marcas.forEachIndexed { i, marca ->
                val y = base - marca.toFloat() * escala
                if (i == 0) drawLine(COLOR_EJE, Offset(margen, y), Offset(size.width, y), 1.dp.toPx())
                else discontinua(COLOR_GUIA, y, margen, 1.dp, 3.dp)
                drawText(ejeY[i], topLeft = Offset(margen - 12 - ejeY[i].size.width, y - ejeY[i].size.height / 2f))
            }

            val hueco = (size.width - margen) / tramos.size
            val separacion = 2.dp.toPx()
            val partes = if (comparar) 2 else 1
            val ancho = ((hueco * 0.72f - separacion * (partes - 1)) / partes).coerceIn(1f, 24.dp.toPx())
            // Solo las etiquetas que caben sin pisarse
            val cada = ceil((ejeX.maxOf { it.size.width } + 8.dp.toPx()) / hueco).toInt().coerceAtLeast(1)
            tramos.forEachIndexed { i, t ->
                val centro = margen + hueco * (i + 0.5f)
                if (i == elegido) drawRect(COLOR_REJILLA.copy(alpha = 0.6f), Offset(margen + hueco * i, techo), Size(hueco, base - techo))
                val x = centro - (ancho * partes + separacion * (partes - 1)) / 2
                if (comparar) columna(COLOR_ANTERIOR, x, ancho, (t.anterior ?: 0.0).toFloat() * escala, base)
                columna(if (i == mejor) COLOR_MEJOR else COLOR_ACTUAL, x + if (comparar) ancho + separacion else 0f, ancho, t.total.toFloat() * escala, base)
                if (i % cada == 0) {
                    val izq = (centro - ejeX[i].size.width / 2f).coerceAtMost(size.width - ejeX[i].size.width)
                    drawText(ejeX[i], topLeft = Offset(izq, base + 8.dp.toPx()))
                }
            }
            referencia?.let { discontinua(COLOR_MEDIA, base - it.valor.toFloat() * escala, margen, 1.5.dp, 6.dp) }
            if (rotulado != null && rotulo != null) {
                val aire = 4.dp.toPx()
                // Centrado en su propia columna, que con comparación es la de la derecha
                val centro = margen + hueco * (rotulado + 0.5f) + if (comparar) (ancho + separacion) / 2 else 0f
                val izq = (centro - rotulo.size.width / 2f).coerceIn(margen + aire, size.width - rotulo.size.width - aire)
                val arriba = base - tramos[rotulado].total.toFloat() * escala - rotulo.size.height - aire
                drawRoundRect(
                    fondo, Offset(izq - aire, arriba - 1.dp.toPx()),
                    Size(rotulo.size.width + aire * 2, rotulo.size.height + 2.dp.toPx()), CornerRadius(aire)
                )
                drawText(rotulo, topLeft = Offset(izq, arriba))
            }
        }
        if (comparar || referencia != null) {
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (comparar) {
                    Leyenda(COLOR_ANTERIOR, leyendaAnterior!!)
                    Leyenda(COLOR_ACTUAL, leyendaActual)
                }
                referencia?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(22.dp, 12.dp)) { discontinua(COLOR_MEDIA, size.height / 2, 0f, 1.5.dp, 4.dp) }
                        Spacer(Modifier.width(6.dp))
                        TextoSuave("${it.nombre}: ${money(it.valor)}")
                    }
                }
            }
        }
    }
}

internal data class Parte(val nombre: String, val total: Double, val detalle: String, val color: Color, val icono: ImageVector? = null)

/** Un todo repartido en trozos, con su porcentaje dentro y el importe debajo. */
@Composable
internal fun BarraRepartida(partes: List<Parte>) {
    val visibles = partes.filter { it.total > 0 }
    val total = visibles.sumOf { it.total }
    if (total > 0) Row(Modifier.fillMaxWidth().height(28.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        visibles.forEach { p ->
            Box(
                Modifier.weight((p.total / total).toFloat()).fillMaxHeight().background(p.color, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.CenterStart
            ) {
                if (p.total / total >= 0.15) Text(
                    "${porcentaje(p.total, total)} %",
                    modifier = Modifier.padding(start = 8.dp),
                    color = if (p.color == colorPago("BIZUM")) Color(0xFF191919) else Color.White,
                    style = MaterialTheme.typography.labelLarge, maxLines = 1
                )
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        partes.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.icono != null) Icon(p.icono, null, Modifier.size(22.dp), tint = p.color)
                else Box(Modifier.size(12.dp).background(p.color, RoundedCornerShape(3.dp)))
                Spacer(Modifier.width(if (p.icono != null) 12.dp else 8.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.nombre, style = MaterialTheme.typography.bodyLarge)
                    TextoSuave("${p.detalle}, ${porcentaje(p.total, total)} %")
                }
                Text(money(p.total), style = MaterialTheme.typography.bodyLarge.cifras(), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

internal data class Barra(val nombre: String, val valor: Double, val texto: String, val detalle: String)

/** Clasificación de mayor a menor: nombre y cifra arriba, barra proporcional debajo. */
@Composable
internal fun ListaBarras(barras: List<Barra>, numerada: Boolean = false) {
    val maximo = barras.maxOfOrNull { it.valor } ?: 0.0
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        barras.forEachIndexed { i, b ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (numerada) Text(
                        "${i + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.labelLarge.cifras(),
                        fontWeight = if (i < 3) FontWeight.Bold else FontWeight.Normal,
                        color = if (i < 3) COLOR_MEJOR else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        b.nombre,
                        Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(Modifier.width(12.dp))
                    TextoSuave(b.detalle)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        b.texto, Modifier.widthIn(min = 96.dp), textAlign = TextAlign.End,
                        style = MaterialTheme.typography.bodyLarge.cifras(), fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(5.dp))
                val parte = if (maximo <= 0) 0f else (b.valor / maximo).toFloat().coerceIn(0f, 1f)
                val forma = RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)
                // El carril llega hasta el primero, para ver de un vistazo cuánto le falta a cada uno
                Box(Modifier.padding(start = if (numerada) 28.dp else 0.dp).fillMaxWidth().height(6.dp).clip(forma).background(Color(0xFFEDF0F3))) {
                    Box(Modifier.fillMaxWidth(parte.coerceAtLeast(0.004f)).fillMaxHeight().clip(forma).background(COLOR_ACTUAL))
                }
            }
        }
    }
}

private val CALOR_MIN = Color(0xFFD5ECE8)
private val CALOR_MAX = Color(0xFF004D43)

/** Semana × horas: cuanto más oscuro, más se vende de media en ese momento. */
@Composable
internal fun MapaCalor(mapa: List<List<Double>>, horas: IntRange) {
    var elegido by remember(mapa) { mutableStateOf<Pair<Int, Int>?>(null) }
    val maximo = mapa.maxOf { it.max() }
    val medidor = rememberTextMeasurer()
    val estilo = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val dias = remember(estilo) { DIAS.map { medidor.measure(it.take(3).replaceFirstChar { c -> c.uppercase() }, estilo) } }
    val rotulos = remember(horas, estilo) { horas.map { medidor.measure("$it h", estilo) } }
    val margen = (dias.maxOf { it.size.width } + 20).toFloat()
    val columnas = horas.count()
    val altoRotulo = rotulos.first().size.height + 12f
    val estiloTope = MaterialTheme.typography.labelMedium.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
    val tope = remember(maximo, estiloTope) { medidor.measure(money(maximo), estiloTope) }

    Detalle(
        elegido?.let { (d, h) -> "${DIAS[d].replaceFirstChar { it.uppercase() }} de ${horas.first + h} a ${horas.first + h + 1} h: ${money(mapa[d][horas.first + h])} de media" },
        "Señala o toca un cuadro para ver la media."
    )
    Canvas(
        Modifier.fillMaxWidth().height(260.dp)
            .semantics { contentDescription = "Mapa de ventas por día de la semana y hora" }
            .senalar(mapa) { punto, tamano ->
                elegido = punto?.takeIf { it.x >= margen && it.y >= altoRotulo }?.let {
                    val d = ((it.y - altoRotulo) / ((tamano.height - altoRotulo) / 7)).toInt()
                    val h = ((it.x - margen) / ((tamano.width - margen) / columnas)).toInt()
                    if (d in 0..6 && h in 0 until columnas) d to h else null
                }
            }
    ) {
        val ancho = (size.width - margen) / columnas
        val alto = (size.height - altoRotulo) / 7
        val hueco = 2.dp.toPx()
        val cada = ceil((rotulos.maxOf { it.size.width } + 6.dp.toPx()) / ancho).toInt().coerceAtLeast(1)
        rotulos.forEachIndexed { i, r ->
            if (i % cada == 0) drawText(r, topLeft = Offset(margen + ancho * i + (ancho - r.size.width) / 2, 0f))
        }
        for (d in 0..6) {
            drawText(dias[d], topLeft = Offset(0f, altoRotulo + alto * d + (alto - dias[d].size.height) / 2))
            horas.forEachIndexed { h, hora ->
                val valor = mapa[d][hora]
                val color = if (valor <= 0.0) Color(0xFFF1F3F5) else lerp(CALOR_MIN, CALOR_MAX, (valor / maximo).toFloat())
                val esquina = Offset(margen + ancho * h + hueco / 2, altoRotulo + alto * d + hueco / 2)
                val tamano = Size(ancho - hueco, alto - hueco)
                drawRoundRect(color, esquina, tamano, CornerRadius(3.dp.toPx()))
                // El momento más fuerte lleva su importe, si cabe
                if (maximo > 0 && valor == maximo && tope.size.width + 6.dp.toPx() <= tamano.width) drawText(
                    tope, topLeft = esquina + Offset((tamano.width - tope.size.width) / 2, (tamano.height - tope.size.height) / 2)
                )
                if (elegido == d to h) drawRoundRect(
                    Color(0xFF191919), esquina, tamano, CornerRadius(3.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        TextoSuave("Menos ventas", Modifier.padding(end = 5.dp))
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach {
            Box(Modifier.size(18.dp, 12.dp).background(lerp(CALOR_MIN, CALOR_MAX, it), RoundedCornerShape(3.dp)))
        }
        TextoSuave("Más ventas", Modifier.padding(start = 5.dp))
    }
}

/** Filas de texto con las cifras a la derecha. [pesos] reparte el ancho, [conTotal] destaca la última fila y [urgente] la cifra final de una. */
@Composable
internal fun Tabla(cabecera: List<String>, filas: List<List<String>>, pesos: List<Float>, conTotal: Boolean = false, urgente: (Int) -> Boolean = { false }) {
    @Composable
    fun fila(celdas: List<String>, titulo: Boolean, fuerte: Boolean = false, aviso: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        celdas.forEachIndexed { i, texto ->
            Text(
                texto, Modifier.weight(pesos[i]),
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                style = if (titulo) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium.cifras(),
                fontWeight = if (fuerte || aviso && i == celdas.lastIndex) FontWeight.SemiBold else null,
                color = when {
                    titulo -> MaterialTheme.colorScheme.onSurfaceVariant
                    aviso && i == celdas.lastIndex -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
        }
    }
    fila(cabecera, true)
    filas.forEachIndexed { i, celdas ->
        val total = conTotal && i == filas.lastIndex
        HorizontalDivider(color = if (i == 0 || total) COLOR_EJE else COLOR_REJILLA)
        fila(celdas, titulo = false, fuerte = total, aviso = urgente(i))
    }
}
