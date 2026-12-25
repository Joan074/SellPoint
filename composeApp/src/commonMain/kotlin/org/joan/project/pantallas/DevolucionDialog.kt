package org.joan.project.pantallas

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.DevolucionRequest
import org.joan.project.db.entidades.ItemDevolucionRequest
import org.joan.project.db.entidades.VentaResponse

/** Devolución total o parcial. El importe exacto lo calcula el servidor, con el descuento repartido. */
@Composable
internal fun DevolucionDialog(
    venta: VentaResponse,
    onCerrar: () -> Unit,
    onConfirmar: suspend (DevolucionRequest) -> Unit,
    scope: CoroutineScope
) {
    val cantidades = remember(venta.id) { mutableStateMapOf<Int, Int>() }
    var motivo by remember { mutableStateOf("") }
    var reponer by remember { mutableStateOf(true) }
    var ocupado by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!ocupado) onCerrar() },
        title = { Text("Devolución de ${venta.numeroTicket ?: "venta ${venta.id}"}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                venta.items.filter { it.cantidadDevuelta < it.cantidad }.forEach { item ->
                    val maximo = item.cantidad - item.cantidadDevuelta
                    val n = cantidades[item.productoId] ?: 0
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${item.nombre} (máx. $maximo)", Modifier.weight(1f))
                        IconButton(enabled = n > 0, onClick = { cantidades[item.productoId] = n - 1 }) {
                            Icon(Icons.Default.Remove, contentDescription = "Quitar unidad")
                        }
                        Text("$n")
                        IconButton(enabled = n < maximo, onClick = { cantidades[item.productoId] = n + 1 }) {
                            Icon(Icons.Default.Add, contentDescription = "Añadir unidad")
                        }
                    }
                }
                OutlinedTextField(motivo, { motivo = it.take(300) }, label = { Text("Motivo (opcional)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = reponer, onCheckedChange = { reponer = it })
                    Text("Volver a poner en stock")
                }
                Text("El dinero se devuelve por ${venta.metodoPago.lowercase()}.", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = !ocupado && cantidades.values.any { it > 0 },
                onClick = {
                    ocupado = true
                    error = null
                    val request = DevolucionRequest(
                        items = cantidades.filterValues { it > 0 }.map { (id, n) -> ItemDevolucionRequest(id, n) },
                        motivo = motivo.ifBlank { null },
                        reponerStock = reponer
                    )
                    scope.launch {
                        try {
                            onConfirmar(request)
                        } catch (e: Exception) {
                            error = e.message ?: "No se pudo registrar la devolución"
                        } finally {
                            ocupado = false
                        }
                    }
                }
            ) { Text("Devolver") }
        },
        dismissButton = { OutlinedButton(enabled = !ocupado, onClick = onCerrar) { Text("Cancelar") } }
    )
}
