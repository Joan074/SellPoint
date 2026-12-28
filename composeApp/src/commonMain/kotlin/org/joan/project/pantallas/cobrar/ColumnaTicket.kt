package org.joan.project.pantallas.cobrar

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Tickets abiertos, cliente y líneas del ticket activo. [onReabrir] es null si no hay venta que reabrir. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColumnScope.ColumnaTicket(
    ticket: TicketAbierto,
    numTickets: Int,
    ticketActivo: Int,
    idsReabiertos: Set<Int>,
    onTicket: (Int) -> Unit,
    onNuevoTicket: () -> Unit,
    onElegirCliente: () -> Unit,
    onReabrir: (() -> Unit)?
) {
    // ---- Franja de pestañas de tickets ----
    val tealColor = MaterialTheme.colorScheme.tertiary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        repeat(numTickets) { idx ->
            FilterChip(
                selected = idx == ticketActivo,
                onClick = { onTicket(idx) },
                label = { Text("Ticket ${idx + 1}") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = tealColor,
                    selectedLabelColor = MaterialTheme.colorScheme.onTertiary
                )
            )
        }
        // Botón "+" para nuevo ticket (máx 5)
        if (numTickets < 5) {
            FilledTonalIconButton(
                onClick = onNuevoTicket,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Nuevo ticket", modifier = Modifier.size(18.dp))
            }
        }
    }
    Spacer(Modifier.height(6.dp))

    // ── Selector de cliente ───────────────────────────────────────
    OutlinedButton(
        onClick  = onElegirCliente,
        modifier = Modifier.fillMaxWidth(),
        shape    = MaterialTheme.shapes.medium
    ) {
        Icon(Icons.Default.Person, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            ticket.cliente?.nombre ?: "Cliente básico",
            modifier = Modifier.weight(1f),
            style    = MaterialTheme.typography.bodyMedium
        )
        if (ticket.cliente != null) {
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Default.Cancel,
                contentDescription = "Quitar cliente",
                modifier = Modifier
                    .size(18.dp)
                    .clickable { ticket.cliente = null },
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp))
        }
    }

    Spacer(Modifier.height(6.dp))

    // weight(1f) hace que la card ocupe todo el espacio vertical restante
    ElevatedCard(Modifier.fillMaxWidth().weight(1f)) {
        if (ticket.lineas.isEmpty()) {
            // Estado vacío: icono + texto centrados, ocupa toda la card
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.ShoppingCart,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    )
                    Text(
                        "Carrito vacío",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Añade productos o escanea un código",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                    if (onReabrir != null) {
                        OutlinedButton(
                            onClick = onReabrir
                        ) {
                            Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reabrir último ticket")
                        }
                    }
                }
            }
        } else {
            val lista = rememberLazyListState()
            // Al escanear o moverse con las flechas, la línea activa queda a la vista
            LaunchedEffect(ticket, ticket.seleccion, ticket.lineas.size) {
                lista.animateScrollToItem(ticket.seleccion.coerceIn(ticket.lineas.indices))
            }
            LazyColumn(
                state = lista,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(ticket.lineas) { idx, l ->
                    LineaCarrito(
                        nombre = l.producto.nombre,
                        precio = l.producto.precio,
                        cantidad = l.cantidad,
                        stock = l.producto.stock,
                        seleccionada = idx == ticket.seleccion,
                        esReabierto = l.producto.id in idsReabiertos,
                        onSeleccionar = { ticket.seleccionar(idx) },
                        onMas = { ticket.cambiarCantidad(idx, 1) },
                        onMenos = { ticket.cambiarCantidad(idx, -1) },
                        onEliminar = { ticket.quitar(idx) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LineaCarrito(
    nombre: String,
    precio: Double,
    cantidad: Int,
    stock: Int,
    seleccionada: Boolean,
    esReabierto: Boolean,
    onSeleccionar: () -> Unit,
    onMas: () -> Unit,
    onMenos: () -> Unit,
    onEliminar: () -> Unit
) {
    ElevatedCard(
        Modifier
            .semantics { selected = seleccionada }
            .then(
                if (seleccionada) Modifier.border(1.5.dp, MaterialTheme.colorScheme.tertiary, CardDefaults.elevatedShape)
                else Modifier
            )
            .clickable(onClick = onSeleccionar)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (esReabierto) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "Del ticket anterior",
                            tint = Color(0xFF2E7D32),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(nombre, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(money(precio), style = MaterialTheme.typography.bodySmall)
                    Text("Stock $stock", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val boton = Modifier.size(40.dp)
                IconButton(onClick = onMenos, modifier = boton) { Icon(Icons.Default.Remove, null) }
                Text(cantidad.toString(), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onMas, modifier = boton) { Icon(Icons.Default.Add, null) }
                IconButton(onClick = onEliminar, modifier = boton) {
                    Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
