package org.joan.project.pantallas.cobrar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.joan.project.db.entidades.ClienteResponse

/* ---------- Diálogo de descuento ---------- */

@Composable
internal fun DescuentoDialog(
    pctInicial: Double,
    eurInicial: Double,
    subtotal: Double,
    onCerrar: () -> Unit,
    onAplicar: (Double, Double) -> Unit,
    onQuitarTodo: () -> Unit
) {
    var pctText by remember { mutableStateOf(if (pctInicial == 0.0) "" else pctInicial.toString().removeSuffix(".0")) }
    var eurText by remember { mutableStateOf(if (eurInicial == 0.0) "" else importeEditable(eurInicial)) }

    val pct = pctText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
    val eur = eurText.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val descuento = (subtotal * (pct / 100.0) + eur).coerceAtMost(subtotal)

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Descuento") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pctText,
                    onValueChange = { pctText = it },
                    label = { Text("Porcentaje (%)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
                )
                OutlinedTextField(
                    value = eurText,
                    onValueChange = { eurText = it },
                    label = { Text("Importe (€)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Divider()
                Text("Aplicado: -${money(descuento)}")
                Text("Total provisional: ${money((subtotal - descuento).coerceAtLeast(0.0))}")
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onQuitarTodo) { Text("Quitar") }
                TextButton(onClick = { onAplicar(pct, eur) }) { Text("Aplicar") }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onCerrar) { Text("Cancelar") }
        }
    )
}

/* ---------- Diálogo selector de cliente ---------- */

@Composable
internal fun ClienteSelectorDialog(
    clientes: List<ClienteResponse>,
    seleccionado: ClienteResponse?,
    onDismiss: () -> Unit,
    onSeleccionar: (ClienteResponse?) -> Unit
) {
    var query by remember { mutableStateOf("") }

    val listaFiltrada = remember(query, clientes) {
        if (query.isBlank()) clientes
        else clientes.filter {
            it.nombre.contains(query, ignoreCase = true) ||
            it.telefono?.contains(query, ignoreCase = true) == true
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Person, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Seleccionar cliente")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Buscador
                OutlinedTextField(
                    value         = query,
                    onValueChange = { query = it },
                    leadingIcon   = { Icon(Icons.Default.Search, null) },
                    trailingIcon  = {
                        if (query.isNotBlank()) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Default.Clear, null) }
                        }
                    },
                    placeholder   = { Text("Buscar cliente…") },
                    singleLine    = true,
                    modifier      = Modifier.fillMaxWidth()
                )

                // Opción "Cliente básico" siempre visible
                ClienteOpcion(
                    nombre      = "Cliente básico",
                    telefono    = null,
                    seleccionado = seleccionado == null,
                    onClick     = { onSeleccionar(null) }
                )

                HorizontalDivider()

                // Lista de clientes
                if (listaFiltrada.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Sin resultados",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.heightIn(max = 300.dp)
                    ) {
                        items(listaFiltrada, key = { it.id }) { c ->
                            ClienteOpcion(
                                nombre       = c.nombre,
                                telefono     = c.telefono,
                                seleccionado = seleccionado?.id == c.id,
                                onClick      = { onSeleccionar(c) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun ClienteOpcion(
    nombre: String,
    telefono: String?,
    seleccionado: Boolean,
    onClick: () -> Unit
) {
    val bg = if (seleccionado)
        MaterialTheme.colorScheme.primaryContainer
    else
        MaterialTheme.colorScheme.surface

    Surface(
        onClick  = onClick,
        shape    = MaterialTheme.shapes.medium,
        color    = bg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier          = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Avatar
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(
                        if (seleccionado)
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                        else
                            MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (nombre == "Cliente básico") {
                    Icon(
                        Icons.Default.PersonOutline,
                        null,
                        modifier = Modifier.size(18.dp),
                        tint     = if (seleccionado) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        nombre.firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (seleccionado) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    nombre,
                    style      = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (seleccionado) FontWeight.SemiBold else FontWeight.Normal
                )
                if (telefono != null) {
                    Text(
                        telefono,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (seleccionado) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint     = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
