package org.joan.project.pantallas.reportes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.pantallas.cobrar.money

/** Datos ya calculados del periodo que se está viendo y del que sirve de comparación. */
internal class Informe(
    val periodo: Periodo,
    val actual: Estadisticas,
    val previas: Estadisticas?,
    val catalogo: List<ProductoResponse>
) {
    val tramos = evolucion(periodo, actual, previas)
    val hayComparacion = previas != null && previas.numVentas > 0
    /** Qué abarca cada columna del gráfico de evolución. */
    val cadaCuanto = when {
        periodo.rango.dias == 1 -> "hora"
        tramos.size == periodo.rango.dias -> "día"
        periodo.tipo == TipoPeriodo.FECHAS && periodo.rango.dias <= 200 -> "semana"
        else -> "mes"
    }
    val media = mediaDe(tramos.map { it.total }, "Media por $cadaCuanto")
    val leyendaAnterior = if (hayComparacion) periodo.nombreAnterior else null

    fun cambio(dato: (Estadisticas) -> Double): Int? = variacion(dato(actual), previas?.let(dato))
}

/** Dos columnas si caben; si no, una debajo de otra. */
@Composable
private fun DosColumnas(ancha: Boolean, izquierda: @Composable ColumnScope.() -> Unit, derecha: @Composable ColumnScope.() -> Unit) {
    val hueco = Arrangement.spacedBy(16.dp)
    if (ancha) Row(horizontalArrangement = hueco) {
        Column(Modifier.weight(1f), hueco, content = izquierda)
        Column(Modifier.weight(1f), hueco, content = derecha)
    } else Column(verticalArrangement = hueco) { izquierda(); derecha() }
}

/* ---------- Resumen ---------- */

@Composable
internal fun PestanaResumen(informe: Informe, ancha: Boolean) {
    val e = informe.actual
    Tarjeta(titulo = "Has vendido", explicacion = informe.periodo.fechas.replaceFirstChar { it.uppercase() }, icono = Icons.Default.Euro, tono = Tono.DINERO) {
        val cambio = informe.cambio { it.total }
        val cifra = @Composable {
            Cifra(money(e.total), MaterialTheme.typography.displayLarge.copy(letterSpacing = (-1.5).sp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cambio == null) TextoSuave("No hay ventas anteriores con las que comparar.")
                else {
                    Variacion(cambio)
                    TextoSuave((if (cambio > 0) "más que " else if (cambio < 0) "menos que " else "que ") + informe.periodo.comparadoCon)
                }
            }
        }
        val previas = informe.previas
        if (cambio == null || previas == null) cifra()
        else if (ancha) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.weight(1f)) { cifra() }
            Comparacion(informe, previas, Modifier.weight(1f))
        } else {
            cifra()
            Spacer(Modifier.height(18.dp))
            Comparacion(informe, previas)
        }
    }

    val fichas = listOf<@Composable (Modifier) -> Unit>(
        { Ficha(Icons.Default.Receipt, "Ventas", entero(e.numVentas), informe.cambio { it.numVentas.toDouble() }, "clientes atendidos", it) },
        { Ficha(Icons.Default.ShoppingBasket, "Gasto medio", money(e.ticketMedio), informe.cambio { it.ticketMedio }, "por cada venta", it) },
        { Ficha(Icons.Default.Inventory2, "Artículos", entero(e.unidades), informe.cambio { it.unidades.toDouble() }, "${numero(e.articulosPorVenta)} por venta", it) },
        if (informe.periodo.rango.dias == 1) { m -> Ficha(Icons.Default.EmojiEvents, "Venta más alta", money(e.ventaMayor), informe.cambio { it.ventaMayor }, "en un solo ticket", m) }
        else { m -> Ficha(Icons.Default.CalendarMonth, "Media por día", money(e.mediaPorDia), informe.cambio { it.mediaPorDia }, plural(e.diasConVentas, "día con ventas", "días con ventas"), m) }
    )
    fichas.chunked(if (ancha) 4 else 2).forEach { fila ->
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            fila.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
        }
    }

    var enTabla by remember { mutableStateOf(false) }
    Tarjeta(
        titulo = "Cómo han ido las ventas",
        explicacion = "Euros vendidos ${if (informe.cadaCuanto == "hora") "en " else ""}cada ${informe.cadaCuanto}",
        icono = Icons.Default.BarChart, tono = Tono.DINERO,
        accion = { TextButton(onClick = { enTabla = !enTabla }) { Text(if (enTabla) "Ver gráfico" else "Ver tabla") } }
    ) {
        if (enTabla) Tabla(
            listOf("Cuándo", "Ventas", "Total") + if (informe.hayComparacion) listOf("Antes") else emptyList(),
            informe.tramos.map { t ->
                listOf(t.largo, "${t.ventas}", money(t.total)) +
                    if (informe.hayComparacion) listOf(t.anterior?.let(::money) ?: "") else emptyList()
            },
            listOf(2f, 0.8f, 1f, 1f)
        )
        else GraficoColumnas(informe.tramos, informe.periodo.titulo, informe.leyendaAnterior, referencia = informe.media)
    }

    DosColumnas(ancha, {
        Tarjeta("Lo más destacado", icono = Icons.Default.Star) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                destacados(informe).forEachIndexed { i, dato ->
                    if (i > 0) HorizontalDivider(color = COLOR_REJILLA)
                    Destacado(dato)
                }
            }
        }
        Tarjeta("Descuentos, devoluciones y anulaciones", explicacion = "Dinero que no se ha llegado a ingresar", icono = Icons.Default.RemoveCircleOutline, tono = Tono.AVISO) {
            Tabla(
                listOf("", "Ventas", "Importe"),
                listOf(
                    listOf("Descuentos", "${e.numDescuentos}", money(e.descuentos)),
                    listOf("Devoluciones", "${e.numDevoluciones}", money(e.devuelto)),
                    listOf("Ventas anuladas", "${e.numAnuladas}", money(e.anulado))
                ),
                listOf(2f, 1f, 1.2f)
            )
        }
    }, {
        Tarjeta("Cómo te han pagado", icono = Icons.Default.Payments, tono = Tono.DINERO) {
            BarraRepartida(e.formasDePago.map {
                Parte(nombrePago(it.nombre), it.total, plural(it.ventas, "venta", "ventas"), colorPago(it.nombre), iconoPago(it.nombre))
            })
        }
        Tarjeta("IVA de lo vendido", explicacion = "Incluido en los precios. Orientativo: confírmalo con tu gestoría", icono = Icons.Default.Percent) {
            Tabla(
                listOf("Tipo", "Sin IVA", "IVA"),
                e.iva.map { listOf("${numero(it.porcentaje, if (it.porcentaje % 1.0 == 0.0) 0 else 1)} %", money(it.base), money(it.cuota)) } +
                    listOf(listOf("Total", money(e.iva.sumOf { it.base }), money(e.iva.sumOf { it.cuota }))),
                listOf(1f, 1.2f, 1.2f), conTotal = true
            )
            if (e.sinDesgloseIva > 0) TextoSuave(
                "Además hay ${money(e.sinDesgloseIva)} de ventas antiguas que no guardaron su tipo de IVA.", Modifier.padding(top = 8.dp)
            )
        }
    })
}

/** Media de los tramos en que se ha vendido algo; con uno solo no diría nada. */
private fun mediaDe(valores: List<Double>, nombre: String): Referencia? =
    valores.filter { it > 0 }.takeIf { it.size > 1 }?.let { Referencia(nombre, it.average()) }

internal fun iconoPago(metodo: String) = when (metodo) {
    "EFECTIVO" -> Icons.Default.Payments
    "TARJETA" -> Icons.Default.CreditCard
    "BIZUM" -> Icons.Default.PhoneAndroid
    else -> Icons.Default.MoreHoriz
}

/** Lo vendido ahora y antes, en dos barras a la misma escala. */
@Composable
private fun Comparacion(informe: Informe, previas: Estadisticas, modifier: Modifier = Modifier) {
    val mayor = maxOf(informe.actual.total, previas.total)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(
            Triple(informe.periodo.titulo, informe.actual.total, COLOR_ACTUAL),
            Triple(informe.periodo.nombreAnterior ?: "Antes", previas.total, COLOR_ANTERIOR)
        ).forEach { (nombre, total, color) ->
            Column {
                Row {
                    TextoSuave(nombre, Modifier.weight(1f))
                    Text(money(total), style = MaterialTheme.typography.bodyMedium.cifras(), fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.fillMaxWidth((total / mayor).toFloat().coerceIn(0.004f, 1f)).height(10.dp)
                        .background(color, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                )
            }
        }
    }
}

@Composable
private fun Ficha(icono: ImageVector, titulo: String, valor: String, cambio: Int?, detalle: String, modifier: Modifier) = Surface(
    modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, COLOR_REJILLA)
) {
    Column(Modifier.padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icono, null, Modifier.size(20.dp), tint = Tono.NEUTRO.tinta)
            Spacer(Modifier.width(8.dp))
            Text(titulo, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        Cifra(valor, MaterialTheme.typography.headlineMedium)
        TextoSuave(detalle)
        Spacer(Modifier.height(10.dp))
        Variacion(cambio)
    }
}

internal class Dato(val icono: ImageVector, val titulo: String, val valor: String, val detalle: String)

/** Las conclusiones del periodo en frases cortas, para no tener que interpretar los gráficos. */
internal fun destacados(informe: Informe): List<Dato> = buildList {
    val e = informe.actual
    if (e.diasConVentas > 1) e.mejorDia?.let { (dia, total) ->
        add(Dato(Icons.Default.EmojiEvents, "Mejor día", dia.larga().replaceFirstChar { it.uppercase() }, "${money(total)} vendidos"))
    }
    // Con menos de dos semanas, el mejor día de la semana solo repetiría el dato anterior
    if (informe.periodo.rango.dias >= 14) e.mediaPorDiaSemana.withIndex().filter { it.value != null }.maxByOrNull { it.value!! }?.let {
        add(Dato(Icons.Default.CalendarMonth, "Día de la semana más fuerte", DIAS[it.index].replaceFirstChar { c -> c.uppercase() }, "${money(it.value!!)} de media"))
    }
    val hora = e.porHora.withIndex().maxBy { it.value }
    if (hora.value > 0) add(Dato(Icons.Default.Schedule, "Mejor hora", "De ${hora.index} a ${hora.index + 1} h", "${porcentaje(hora.value, e.total)} % de lo vendido"))
    e.productos.maxByOrNull { it.unidades }?.let {
        add(Dato(Icons.Default.Star, "Producto más vendido", it.nombre, "${plural(it.unidades, "unidad", "unidades")}, ${money(it.total)}"))
    }
    e.categorias.firstOrNull()?.let {
        add(Dato(Icons.Default.Category, "Categoría que más ingresa", it.nombre, "${porcentaje(it.total, e.total)} % de lo vendido"))
    }
}

@Composable
private fun Destacado(dato: Dato) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(dato.icono, null, Modifier.size(22.dp), tint = Tono.NEUTRO.tinta)
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
        TextoSuave(dato.titulo)
        Text(dato.valor, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        TextoSuave(dato.detalle)
    }
}

/* ---------- Productos ---------- */

@Composable
internal fun PestanaProductos(informe: Informe, ancha: Boolean) {
    val e = informe.actual
    var porUnidades by remember { mutableStateOf(false) }
    var todos by remember { mutableStateOf(false) }
    val orden = if (porUnidades) e.productos.sortedByDescending { it.unidades } else e.productos

    DosColumnas(ancha, {
        Tarjeta("Productos más vendidos", explicacion = "${plural(e.productos.size, "producto distinto", "productos distintos")} en este periodo", icono = Icons.Default.EmojiEvents, tono = Tono.DINERO) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!porUnidades, { porUnidades = false }, { Text("Por dinero") })
                FilterChip(porUnidades, { porUnidades = true }, { Text("Por unidades") })
            }
            Spacer(Modifier.height(12.dp))
            ListaBarras(orden.take(if (todos) 50 else 10).map {
                if (porUnidades) Barra(it.nombre, it.unidades.toDouble(), "${it.unidades} uds", money(it.total))
                else Barra(it.nombre, it.total, money(it.total), "${it.unidades} uds")
            }, numerada = true)
            if (orden.size > 10) TextButton(onClick = { todos = !todos }) {
                Text(if (todos) "Ver solo los 10 primeros" else if (orden.size > 50) "Ver los 50 primeros" else "Ver los ${orden.size}")
            }
        }
    }, {
        Tarjeta("Ventas por categoría", icono = Icons.Default.Category, tono = Tono.DINERO) {
            ListaBarras(e.categorias.take(12).map { Barra(it.nombre, it.total, money(it.total), "${porcentaje(it.total, e.total)} %") })
        }
        if (informe.hayComparacion) CambiosProductos(informe)
    })

    DosColumnas(ancha, {
        val dias = informe.periodo.rango.dias
        // Un ritmo de venta solo se puede fiar con una semana de datos, y solo sirve si llega hasta hoy
        if (informe.periodo.enCurso && dias >= 7) {
            val reponer = remember(informe) { porReponer(informe.catalogo, e, dias) }
            Tarjeta("Conviene reponer", explicacion = "Se acaban en una semana o menos si se sigue vendiendo así", icono = Icons.Default.LocalShipping, tono = Tono.AVISO) {
                if (reponer.isEmpty()) TextoSuave("Nada urgente: hay existencias para más de una semana.")
                else Tabla(
                    listOf("Producto", "Quedan", "Para"),
                    reponer.take(12).map {
                        listOf(it.producto.nombre, "${it.producto.stock} uds", if (it.diasRestantes == 0) "Agotado" else plural(it.diasRestantes, "día", "días"))
                    },
                    listOf(2f, 1f, 1f), urgente = { reponer[it].diasRestantes <= 2 }
                )
                if (reponer.size > 12) TextoSuave("Y ${reponer.size - 12} más.", Modifier.padding(top = 8.dp))
            }
        }
    }, {
        if (informe.catalogo.isNotEmpty()) {
            val parados = remember(informe) { sinVender(informe.catalogo, e) }
            Tarjeta("No se han vendido", explicacion = "Hay existencias, pero ni una venta en este periodo", icono = Icons.Default.HourglassEmpty, tono = Tono.AVISO) {
                if (parados.isEmpty()) TextoSuave("Se ha vendido algo de todos los productos.")
                else Tabla(
                    listOf("Producto", "Quedan", "Valor"),
                    parados.take(12).map { listOf(it.nombre, "${it.stock} uds", money(it.precio * it.stock)) },
                    listOf(2f, 1f, 1.2f)
                )
                if (parados.size > 12) TextoSuave("Y ${parados.size - 12} más.", Modifier.padding(top = 8.dp))
            }
        }
    })
}

/** Los productos que más han subido y bajado en dinero respecto al periodo anterior. */
@Composable
private fun CambiosProductos(informe: Informe) {
    val cambios = remember(informe) {
        val antes = informe.previas!!.productos.associateBy { it.id }
        val ahora = informe.actual.productos.associateBy { it.id }
        (antes.keys + ahora.keys).map { id ->
            (ahora[id] ?: antes.getValue(id)).nombre to (ahora[id]?.total ?: 0.0) - (antes[id]?.total ?: 0.0)
        }.filter { it.second <= -0.01 || it.second >= 0.01 }.sortedByDescending { it.second }
    }
    val suben = cambios.filter { it.second > 0 }.take(4)
    val bajan = cambios.filter { it.second < 0 }.takeLast(4).reversed()
    Tarjeta("Qué sube y qué baja", explicacion = "Diferencia en euros con ${informe.periodo.comparadoCon}", icono = Icons.Default.SwapVert) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            (suben + bajan).forEach { (nombre, diferencia) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (diferencia > 0) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                        if (diferencia > 0) "Sube" else "Baja", Modifier.size(18.dp),
                        tint = if (diferencia > 0) COLOR_SUBE else MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(nombre, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text((if (diferencia > 0) "+" else "") + money(diferencia), style = MaterialTheme.typography.bodyLarge.cifras(), fontWeight = FontWeight.SemiBold)
                }
            }
            if (cambios.isEmpty()) TextoSuave("Todo se ha vendido igual.")
        }
    }
}

/* ---------- Horarios ---------- */

@Composable
internal fun PestanaHorarios(informe: Informe, ancha: Boolean) {
    val e = informe.actual
    val horas = e.horario ?: return
    if (informe.periodo.rango.dias > 1) Tarjeta(
        "Cuándo se vende más", explicacion = "Media de cada día de la semana y hora. Cuanto más oscuro, más ventas",
        icono = Icons.Default.GridOn
    ) { MapaCalor(e.mapaSemana, horas) }

    DosColumnas(ancha && informe.periodo.rango.dias > 1, {
        Tarjeta("Por horas", explicacion = "Todo lo vendido en cada hora del día", icono = Icons.Default.Schedule) {
            val ventasPorHora = remember(e) { e.porHora }
            GraficoColumnas(
                horas.map { h -> Tramo("$h h", "De $h a ${h + 1} h", ventasPorHora[h], 0, null) },
                "", null, media = true, referencia = mediaDe(horas.map { ventasPorHora[it] }, "Media por hora")
            )
        }
    }, {
        if (informe.periodo.rango.dias > 1) Tarjeta("Por días de la semana", explicacion = "Media de los días en que has abierto", icono = Icons.Default.CalendarMonth) {
            GraficoColumnas(
                e.mediaPorDiaSemana.mapIndexed { i, m ->
                    Tramo(DIAS[i].take(3), DIAS[i].replaceFirstChar { it.uppercase() }, m ?: 0.0, 0, null)
                },
                "", null, media = true, referencia = Referencia("Media por día", e.mediaPorDia)
            )
        }
    })
}

/* ---------- Personas ---------- */

@Composable
internal fun PestanaPersonas(informe: Informe, ancha: Boolean) {
    val e = informe.actual
    DosColumnas(ancha, {
        Tarjeta("Ventas por empleado", icono = Icons.Default.Badge) {
            ListaBarras(e.empleados.map {
                Barra(it.nombre.ifBlank { "Sin nombre" }, it.total, money(it.total), plural(it.ventas, "venta", "ventas"))
            })
        }
    }, {
        val identificadas = e.clientes.sumOf { it.ventas }
        Tarjeta(
            "Mejores clientes",
            explicacion = "$identificadas de ${plural(e.numVentas, "venta", "ventas")} con cliente elegido al cobrar",
            icono = Icons.Default.Groups
        ) {
            if (e.clientes.isEmpty()) TextoSuave("Elige el cliente al cobrar para ver aquí quién compra más.")
            else ListaBarras(e.clientes.take(10).map { Barra(it.nombre, it.total, money(it.total), plural(it.ventas, "compra", "compras")) }, numerada = true)
        }
    })
}
