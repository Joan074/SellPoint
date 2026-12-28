package org.joan.project.pantallas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.ClienteRequest
import org.joan.project.db.entidades.ClienteResponse
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.ClienteViewModel
import org.koin.compose.koinInject

@Composable
fun PantallaClientes(
    authViewModel: AuthViewModel = koinInject(),
    clienteViewModel: ClienteViewModel = koinInject(),
    onVolverClick: () -> Unit
) {
    val token    = authViewModel.token.value
    val clientes by clienteViewModel.clientes.collectAsState()

    val cargando by clienteViewModel.cargando.collectAsState()
    val error    by clienteViewModel.error.collectAsState()
    val scope    = rememberCoroutineScope()

    var mostrarForm by remember { mutableStateOf(false) }
    var editando    by remember { mutableStateOf<ClienteResponse?>(null) }

    if (mostrarForm) {
        ClienteFormDialog(
            cliente          = editando,
            puedeEliminar    = editando != null && authViewModel.esAdmin,
            onCerrar         = { mostrarForm = false },
            onGuardar        = { clienteViewModel.guardar(token.orEmpty(), editando?.id, it) },
            onEliminar       = { clienteViewModel.eliminar(token.orEmpty(), editando!!.id) },
            ejecutar         = { accion -> scope.launch { accion() } }
        )
    }

    var query   by remember { mutableStateOf("") }
    var sortAsc by remember { mutableStateOf(true) }

    LaunchedEffect(token) {
        token?.let { clienteViewModel.cargarClientes(it) }
    }

    val listaFiltrada by remember(query, sortAsc, clientes) {
        derivedStateOf {
            clientes
                .filter { c ->
                    query.isBlank() ||
                    c.nombre.contains(query, ignoreCase = true) ||
                    c.telefono?.contains(query, ignoreCase = true) == true
                }
                .sortedBy { it.nombre.lowercase() }
                .let { if (sortAsc) it else it.reversed() }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isSmall = maxWidth < 1024.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (isSmall) 10.dp else 18.dp)
        ) {

            // ── Header ────────────────────────────────────────────────────────
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(onClick = onVolverClick) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "Volver")
                }
                Text(
                    "Clientes",
                    style    = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
                // Badge con total
                if (clientes.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            "${clientes.size}",
                            style    = MaterialTheme.typography.labelMedium,
                            color    = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalIconButton(onClick = { editando = null; mostrarForm = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = "Nuevo cliente")
                }
            }

            Spacer(Modifier.height(12.dp))

            // ── Búsqueda + orden ─────────────────────────────────────────────
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value         = query,
                    onValueChange = { query = it },
                    leadingIcon   = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon  = {
                        if (query.isNotBlank()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Cancel, null)
                            }
                        }
                    },
                    placeholder = { Text("Buscar por nombre o teléfono…") },
                    singleLine  = true,
                    modifier    = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                FilledTonalIconButton(onClick = { sortAsc = !sortAsc }) {
                    Icon(
                        if (sortAsc) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
                        contentDescription = "Orden"
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // ── Lista ─────────────────────────────────────────────────────────
            when {
                cargando && clientes.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                clientes.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            error ?: "Todavía no hay clientes. Pulsa + para añadir el primero.",
                            color = if (error != null) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                listaFiltrada.isEmpty() -> {
                    Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.SearchOff,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint     = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "Sin resultados para \"$query\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier            = Modifier.weight(1f)
                    ) {
                        items(listaFiltrada, key = { it.id }) { cliente ->
                            ClienteCard(cliente, onClick = { editando = cliente; mostrarForm = true })
                        }
                    }
                }
            }
        }
    }
}

// ── Tarjeta de cliente ────────────────────────────────────────────────────────

@Composable
private fun ClienteCard(cliente: ClienteResponse, onClick: () -> Unit) {
    // Color de avatar basado en la inicial (paleta fija de 6 colores)
    val avatarColors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.tertiary,
        androidx.compose.ui.graphics.Color(0xFF00796B),
        androidx.compose.ui.graphics.Color(0xFF1565C0),
        androidx.compose.ui.graphics.Color(0xFF4527A0)
    )
    val color = remember(cliente.nombre) {
        avatarColors[cliente.nombre.first().uppercaseChar().code % avatarColors.size]
    }

    ElevatedCard(
        onClick   = onClick,
        shape     = RoundedCornerShape(14.dp),
        elevation = CardDefaults.elevatedCardElevation(3.dp),
        modifier  = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier          = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Avatar con inicial
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    cliente.nombre.firstOrNull()?.uppercase() ?: "?",
                    style      = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color      = color
                )
            }

            Spacer(Modifier.width(12.dp))

            // Nombre + teléfono
            Column(Modifier.weight(1f)) {
                Text(
                    cliente.nombre,
                    style     = MaterialTheme.typography.titleSmall,
                    maxLines  = 1,
                    overflow  = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val telefono = cliente.telefono
                if (telefono != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Phone,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint     = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            telefono,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        "Sin teléfono",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }
            }

            // ID badge
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    "#${cliente.id}",
                    style    = MaterialTheme.typography.labelSmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

// ── Alta y edición ────────────────────────────────────────────────────────────

@Composable
private fun ClienteFormDialog(
    cliente: ClienteResponse?,
    puedeEliminar: Boolean,
    onCerrar: () -> Unit,
    onGuardar: suspend (ClienteRequest) -> Unit,
    onEliminar: suspend () -> Unit,
    ejecutar: (suspend () -> Unit) -> Unit
) {
    var nombre   by remember { mutableStateOf(cliente?.nombre.orEmpty()) }
    var telefono by remember { mutableStateOf(cliente?.telefono.orEmpty()) }
    var error    by remember { mutableStateOf<String?>(null) }
    var ocupado  by remember { mutableStateOf(false) }

    fun lanzar(accion: suspend () -> Unit) {
        if (ocupado) return
        ocupado = true
        error = null
        ejecutar {
            try {
                accion()
                onCerrar()
            } catch (e: Exception) {
                error = e.message ?: "No se pudo guardar"
            } finally {
                ocupado = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (cliente == null) "Nuevo cliente" else "Editar cliente") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre*") }, singleLine = true)
                OutlinedTextField(telefono, { telefono = it }, label = { Text("Teléfono") }, singleLine = true)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = nombre.isNotBlank() && !ocupado,
                onClick = { lanzar { onGuardar(ClienteRequest(nombre.trim(), telefono.trim().ifBlank { null })) } }
            ) { Text("Guardar") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (puedeEliminar) TextButton(enabled = !ocupado, onClick = { lanzar(onEliminar) }) {
                    Text("Eliminar", color = MaterialTheme.colorScheme.error)
                }
                OutlinedButton(onClick = onCerrar) { Text("Cancelar") }
            }
        }
    )
}
