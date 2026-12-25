package org.joan.project.pantallas.reportes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.pantallas.cobrar.money

private const val CORREGIDAS = "Devueltas o anuladas"

/** Todas las ventas del periodo, la última primero. Al pulsar una se ve lo que llevaba y lo que se puede hacer. */
@Composable
internal fun ListaVentas(
    ventas: List<VentaResponse>,
    esAdmin: Boolean,
    onDevolver: (VentaResponse) -> Unit,
    onAnular: (VentaResponse) -> Unit,
    onReimprimir: (VentaResponse) -> Unit,
    modifier: Modifier = Modifier
) {
    var busqueda by remember { mutableStateOf("") }
    var filtro by remember { mutableStateOf<String?>(null) }
    var abierta by remember { mutableStateOf<Int?>(null) }
    val filtros = remember(ventas) {
        ventas.map { it.metodoPago }.distinct().sorted() + if (ventas.any { it.anulada || it.devuelto > 0 }) listOf(CORREGIDAS) else emptyList()
    }
    val visibles = remember(ventas, busqueda, filtro) {
        val texto = busqueda.trim()
        ventas.filter { v ->
            (filtro == null || v.metodoPago == filtro || (filtro == CORREGIDAS && (v.anulada || v.devuelto > 0))) &&
                (texto.isEmpty() || listOfNotNull(v.numeroTicket, v.cliente?.nombre, v.empleado.nombre).any { it.contains(texto, true) } ||
                    v.items.any { it.nombre.contains(texto, true) })
        }.sortedByDescending { it.fecha }
    }

    Column(modifier) {
        OutlinedTextField(
            busqueda, { busqueda = it }, Modifier.fillMaxWidth(), singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            placeholder = { Text("Buscar por ticket, producto, cliente o empleado") }
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(filtro == null, { filtro = null }, { Text("Todas") })
            filtros.forEach { f -> FilterChip(filtro == f, { filtro = f }, { Text(if (f == CORREGIDAS) f else nombrePago(f)) }) }
        }
        TextoSuave("${plural(visibles.size, "venta", "ventas")}, ${money(visibles.sumOf { it.importeNeto })}", Modifier.padding(bottom = 8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            items(visibles, key = { it.id }) { venta ->
                Surface(
                    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, COLOR_REJILLA), modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        CabeceraVenta(venta, abierta == venta.id) { abierta = if (abierta == venta.id) null else venta.id }
                        if (abierta == venta.id) DetalleVenta(venta, esAdmin, onDevolver, onAnular, onReimprimir)
                    }
                }
            }
        }
    }
}

@Composable
private fun CabeceraVenta(venta: VentaResponse, abierta: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val hora = "${venta.momento.hour}:${"${venta.momento.minute}".padStart(2, '0')}"
            Text("${venta.momento.date.corta()}, $hora", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            TextoSuave(listOfNotNull(
                nombrePago(venta.metodoPago), plural(venta.items.sumOf { it.cantidad }, "artículo", "artículos"),
                venta.empleado.nombre, venta.cliente?.nombre
            ).joinToString(", "))
            if (venta.anulada) Text("ANULADA", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
            else if (venta.devuelto > 0) Text("Devuelto: ${money(venta.devuelto)}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
        }
        Text(money(venta.total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Icon(if (abierta) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (abierta) "Cerrar detalle" else "Ver detalle")
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetalleVenta(
    venta: VentaResponse, esAdmin: Boolean,
    onDevolver: (VentaResponse) -> Unit, onAnular: (VentaResponse) -> Unit, onReimprimir: (VentaResponse) -> Unit
) = Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
    HorizontalDivider(color = COLOR_REJILLA)
    Spacer(Modifier.height(8.dp))
    venta.numeroTicket?.let { TextoSuave("Ticket $it", Modifier.padding(bottom = 6.dp)) }
    venta.items.forEach {
        Row(Modifier.padding(vertical = 3.dp)) {
            Text("${it.cantidad} × ${it.nombre}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(money(it.precioUnitario * it.cantidad), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (venta.descuento > 0) Row(Modifier.padding(vertical = 3.dp)) {
        TextoSuave("Descuento", Modifier.weight(1f))
        TextoSuave("-${money(venta.descuento)}")
    }
    FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onReimprimir(venta) }) { Text("Reimprimir ticket") }
        if (esAdmin && !venta.anulada) {
            if (venta.items.any { it.cantidadDevuelta < it.cantidad }) OutlinedButton(onClick = { onDevolver(venta) }) { Text("Devolver") }
            if (venta.devuelto == 0.0) OutlinedButton(
                onClick = { onAnular(venta) },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("Anular") }
        }
    }
}
