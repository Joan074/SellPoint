package org.joan.project.items

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.joan.project.pantallas.cobrar.money
import org.joan.project.sinconexion.VentaPendiente
import org.joan.project.sinconexion.VentasSinConexion

internal fun cuantasVentas(n: Int) = if (n == 1) "1 venta" else "$n ventas"

/** Franja con las ventas que el servidor aún no tiene. Sin ninguna, no ocupa sitio. */
@Composable
fun AvisoVentasPendientes(cola: VentasSinConexion, token: String?) {
    val pendientes by cola.pendientes.collectAsState()
    val sinConexion by cola.sinConexion.collectAsState()
    var verLista by remember { mutableStateOf(false) }
    if (pendientes.isEmpty()) return

    val rechazadas = pendientes.count { it.rechazo != null }
    val porEnviar = pendientes.size - rechazadas
    val texto = listOfNotNull(
        when {
            porEnviar == 0 -> null
            sinConexion -> "Sin conexión · ${cuantasVentas(porEnviar)} por enviar"
            else -> "Enviando ${cuantasVentas(porEnviar)}"
        },
        if (rechazadas > 0) "${cuantasVentas(rechazadas)} por revisar" else null
    ).joinToString(" · ")

    Surface(color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val icono = when {
                rechazadas > 0 -> Icons.Outlined.ErrorOutline
                sinConexion -> Icons.Outlined.CloudOff
                else -> Icons.Outlined.CloudUpload
            }
            Icon(
                icono, null, Modifier.size(18.dp),
                tint = if (rechazadas > 0) MaterialTheme.colorScheme.error else LocalContentColor.current
            )
            Text(texto, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { verLista = true }) { Text("Ver") }
        }
    }
    if (verLista) ListaPendientes(pendientes, cola, token) { verLista = false }
}

@Composable
private fun ListaPendientes(pendientes: List<VentaPendiente>, cola: VentasSinConexion, token: String?, onCerrar: () -> Unit) {
    val scope = rememberCoroutineScope()
    var enviando by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Ventas por enviar") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Están guardadas en este aparato y se envían solas al volver la conexión.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(pendientes, key = { it.venta.numeroTicket.orEmpty() }) { FilaPendiente(it) }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !enviando && token != null,
                onClick = {
                    enviando = true
                    scope.launch { try { cola.reintentarRechazadas(token!!) } finally { enviando = false } }
                }
            ) { Text(if (enviando) "Enviando…" else "Enviar ahora") }
        },
        dismissButton = { OutlinedButton(onClick = onCerrar) { Text("Cerrar") } }
    )
}

@Composable
private fun FilaPendiente(pendiente: VentaPendiente) {
    val venta = pendiente.venta
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(venta.numeroTicket.orEmpty(), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(money(venta.total), fontWeight = FontWeight.SemiBold)
        }
        val dia = venta.fecha.take(10).split("-").reversed().take(2).joinToString("/")
        Text(
            "$dia ${venta.fecha.drop(11).take(5)} · ${venta.metodoPago.lowercase().replaceFirstChar { it.uppercase() }} · ${venta.empleado.nombre}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        pendiente.rechazo?.let {
            Text("No se ha podido registrar: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}
