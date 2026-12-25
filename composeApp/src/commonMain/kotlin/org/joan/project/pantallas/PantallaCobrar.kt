package org.joan.project.pantallas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.ClienteResponse
import org.joan.project.db.entidades.LineaVenta
import org.joan.project.db.entidades.VentaRequest
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.ClienteViewModel
import org.joan.project.viewmodel.NegocioViewModel
import org.joan.project.viewmodel.ProductoViewModel
import org.joan.project.viewmodel.VentaViewModel
import org.joan.project.visual.abrirArchivoConViewer
import org.joan.project.items.AvisoCarga
import org.joan.project.visual.generarTicketPDF
import org.joan.project.visual.nuevoArchivoTicket
import coil3.compose.SubcomposeAsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.scanner.platformSupportsCameraScanner
import org.koin.compose.koinInject

/** Cada ticket abierto lleva su propio cliente, descuento y efectivo. */
private class TicketAbierto {
    val lineas = mutableStateListOf<LineaVenta>()
    var descuentoPct by mutableStateOf(0.0)
    var descuentoEur by mutableStateOf(0.0)
    var efectivo by mutableStateOf<Double?>(null)
    var cliente by mutableStateOf<ClienteResponse?>(null)

    /** Último intento de cobro: si se reintenta igual, se reutiliza su clave y no se duplica la venta. */
    var intento: VentaRequest? = null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaCobrar(
    productoViewModel: ProductoViewModel = koinInject(),
    authViewModel: AuthViewModel = koinInject(),
    ventaViewModel: VentaViewModel = koinInject(),
    negocioViewModel: NegocioViewModel = koinInject(),
    clienteViewModel: ClienteViewModel = koinInject(),
    onVolverClick: () -> Unit
) {
    val productos  by productoViewModel.productos.collectAsState()
    val ventas     by ventaViewModel.ventas.collectAsState()
    val errorProductos by productoViewModel.error.collectAsState()
    val errorVentas    by ventaViewModel.error.collectAsState()
    val clientes   by clienteViewModel.clientes.collectAsState()
    val token      = authViewModel.token.value
    val currentUser = authViewModel.currentUser.collectAsState().value
    val negocio    by negocioViewModel.datos.collectAsState()

    // --- Sistema multi-ticket ---
    // Siempre hay al menos un ticket abierto
    val tickets = remember { mutableStateListOf(TicketAbierto()) }
    var ticketActivo by remember { mutableStateOf(0) }
    val ticket = tickets[ticketActivo]
    val carrito = ticket.lineas
    val scope = rememberCoroutineScope()

    var categoria by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    // descuentos & pagos
    var descuentoGlobalPct by ticket::descuentoPct   // % 0..100
    var descuentoGlobalEur by ticket::descuentoEur   // €
    var metodoPago by remember { mutableStateOf("EFECTIVO") }
    var efectivoEntregado by ticket::efectivo

    // Cliente
    var clienteSeleccionado by ticket::cliente
    var mostrarSelectorCliente by remember { mutableStateOf(false) }

    // UI
    val snackbar = remember { SnackbarHostState() }
    var error by remember { mutableStateOf<String?>(null) }
    var procesando by remember { mutableStateOf(false) }  // hay un cobro o una anulación en curso
    var ventaResumen by remember { mutableStateOf<VentaResponse?>(null) }
    var cambioResumen by remember { mutableStateOf<Double?>(null) }
    var abrirDialogoDescuento by remember { mutableStateOf(false) }
    var ultimaVentaCompletada by remember { mutableStateOf<VentaResponse?>(null) }
    var mostrarBotonReabrir by remember { mutableStateOf(false) }
    var idsReabiertos by remember { mutableStateOf(emptySet<Int>()) }

    // carga inicial
    LaunchedEffect(Unit) {
        if (token != null) {
            if (productos.isEmpty()) productoViewModel.cargarProductos(token)
            if (clientes.isEmpty()) clienteViewModel.cargarClientes(token)
            val hoy = Clock.System.todayIn(TimeZone.currentSystemDefault())
            ventaViewModel.cargarVentasEntreFechas(token, hoy, hoy)
        }
    }

    LaunchedEffect(ultimaVentaCompletada) {
        if (ultimaVentaCompletada != null) {
            mostrarBotonReabrir = true
            delay(5 * 60 * 1000L)
            mostrarBotonReabrir = false
        }
    }

    // --- Derivados ---
    val categorias = remember(productos) { productos.map { it.categoria.nombre }.distinct().sorted() }

    val catCounts = remember(productos) {
        productos.groupBy { it.categoria.nombre }
            .mapValues { it.value.size }
    }

    val catImages = remember(productos) {
        productos.associate { it.categoria.nombre to it.categoria.imagenUrl }
    }

    val productosFiltrados = remember(productos, categoria, query) {
        productos.filter {
            (categoria == null || it.categoria.nombre == categoria) &&
                    (query.isBlank() || it.nombre.contains(query, true) || (it.codigoBarras ?: "").contains(query, true))
        }
    }

    fun subtotalCarrito() = carrito.sumOf { it.subtotal } // PVP (IVA incluido)
    fun descuentoImporte(base: Double): Double {
        val porPct = base * (descuentoGlobalPct.coerceIn(0.0, 100.0) / 100.0)
        val centimos = CalculoVenta.aCentimos((porPct + descuentoGlobalEur).coerceIn(0.0, base.coerceAtLeast(0.0)))
        return CalculoVenta.aEuros(centimos)
    }
    fun totalConDescuento(): Double {
        val base = subtotalCarrito()
        return CalculoVenta.aEuros(CalculoVenta.aCentimos(base) - CalculoVenta.aCentimos(descuentoImporte(base)))
    }
    fun totalAPagar() = totalConDescuento()

    /** Null si no se paga en efectivo o no se ha indicado lo entregado (se entiende importe exacto). */
    fun cambio(): Double? = efectivoEntregado?.takeIf { metodoPago == "EFECTIVO" }
        ?.let { CalculoVenta.cambio(it, totalAPagar()) }

    // --- UI ---
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val isSmall = maxWidth < 600.dp
    var tabIndex by remember { mutableStateOf(0) }  // 0=Carrito, 1=Productos
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Punto de Venta") },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onVolverClick,
                        modifier = Modifier.padding(start = 4.dp).size(48.dp)
                    ) { Icon(Icons.Default.ArrowBack, contentDescription = "Volver") }
                }
            )
        },
        bottomBar = {
            key(ticket) { BarraCobro(
                subtotal = subtotalCarrito(),
                descuentoPct = descuentoGlobalPct,
                descuentoEur = descuentoGlobalEur,
                descuentoCalculado = descuentoImporte(subtotalCarrito()),
                total = totalAPagar(),
                metodoPago = metodoPago,
                onMetodo = { metodoPago = it },
                efectivoEntregado = efectivoEntregado,
                onEfectivo = { efectivoEntregado = it },
                onAbrirDescuento = { abrirDialogoDescuento = true },
                onCobrar = {
                    val tk = token ?: return@BarraCobro
                    val emp = currentUser ?: return@BarraCobro
                    if (procesando || carrito.isEmpty()) return@BarraCobro
                    val cobrado = ticket
                    val cambioCobrado = cambio()

                    val datos = VentaRequest(
                        clienteId = clienteSeleccionado?.id,
                        empleadoId = emp.id,
                        metodoPago = metodoPago,
                        descuento = descuentoImporte(subtotalCarrito()), // importe total de descuento aplicado
                        items = carrito.map {
                            org.joan.project.db.entidades.ItemVentaRequest(
                                productoId = it.producto.id,
                                cantidad = it.cantidad,
                                precioEspecial = null,
                                descuento = 0.0,
                                promocionId = null
                            )
                        }
                    )
                    val req = cobrado.intento?.takeIf { it.copy(claveIdempotencia = null) == datos }
                        ?: datos.copy(claveIdempotencia = java.util.UUID.randomUUID().toString())
                    cobrado.intento = req
                    procesando = true
                    ventaViewModel.crearVenta(
                        tk, req,
                        onSuccess = { ventaResponse -> scope.launch {
                            procesando = false
                            ultimaVentaCompletada = ventaResponse
                            idsReabiertos = emptySet()
                            token?.let { t ->
                                val hoy = Clock.System.todayIn(TimeZone.currentSystemDefault())
                                ventaViewModel.cargarVentasEntreFechas(t, hoy, hoy)
                                productoViewModel.cargarProductos(t) // refresca el stock
                            }
                            // Cierra el ticket cobrado y deja siempre al menos uno abierto
                            val idx = tickets.indexOf(cobrado)
                            tickets.remove(cobrado)
                            if (tickets.isEmpty()) tickets.add(TicketAbierto())
                            if (idx in 0..ticketActivo) ticketActivo = (ticketActivo - 1).coerceAtLeast(0)
                            categoria = null
                            cambioResumen = cambioCobrado
                            ventaResumen = ventaResponse
                        } },
                        onError = { msg -> scope.launch { procesando = false; error = msg } }
                    )
                },
                cobrarHabilitado = carrito.isNotEmpty() && !procesando && (cambio() ?: 0.0) >= 0.0,
                isSmall = isSmall
            ) }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (isSmall) {
                TabRow(selectedTabIndex = tabIndex) {
                    Tab(
                        selected = tabIndex == 0,
                        onClick = { tabIndex = 0 },
                        text = { Text("Carrito") },
                        icon = { Icon(Icons.Default.ShoppingCart, contentDescription = null) }
                    )
                    Tab(
                        selected = tabIndex == 1,
                        onClick = { tabIndex = 1 },
                        text = { Text("Productos") },
                        icon = { Icon(Icons.Default.GridView, contentDescription = null) }
                    )
                }
            }
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            // --------- COLUMNA IZQ: CARRITO ---------
            if (!isSmall || tabIndex == 0) Column(
                modifier = if (isSmall) Modifier.fillMaxSize() else Modifier.weight(0.45f).fillMaxHeight()
            ) {
                // ---- Franja de pestañas de tickets ----
                val tealColor = MaterialTheme.colorScheme.tertiary
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    tickets.forEachIndexed { idx, _ ->
                        FilterChip(
                            selected = idx == ticketActivo,
                            onClick = { ticketActivo = idx },
                            label = { Text("Ticket ${idx + 1}") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = tealColor,
                                selectedLabelColor = MaterialTheme.colorScheme.onTertiary
                            )
                        )
                    }
                    // Botón "+" para nuevo ticket (máx 5)
                    if (tickets.size < 5) {
                        FilledTonalIconButton(
                            onClick = {
                                tickets.add(TicketAbierto())
                                ticketActivo = tickets.lastIndex
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Nuevo ticket", modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))

                // ── Selector de cliente ───────────────────────────────────────
                OutlinedButton(
                    onClick  = { mostrarSelectorCliente = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape    = MaterialTheme.shapes.medium
                ) {
                    Icon(Icons.Default.Person, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        clienteSeleccionado?.nombre ?: "Cliente básico",
                        modifier = Modifier.weight(1f),
                        style    = MaterialTheme.typography.bodyMedium
                    )
                    if (clienteSeleccionado != null) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Default.Cancel,
                            contentDescription = "Quitar cliente",
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { clienteSeleccionado = null },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(6.dp))

                // weight(1f) hace que la card ocupe todo el espacio vertical restante
                ElevatedCard(Modifier.fillMaxWidth().weight(1f)) {
                    if (carrito.isEmpty()) {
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
                                if (mostrarBotonReabrir && ultimaVentaCompletada != null) {
                                    val venta = ultimaVentaCompletada!!
                                    OutlinedButton(
                                        onClick = {
                                            val tk = token ?: return@OutlinedButton
                                            if (procesando) return@OutlinedButton
                                            procesando = true
                                            val destino = ticket
                                            // El carrito solo se recupera si la venta se ha anulado de verdad
                                            ventaViewModel.anularVenta(
                                                tk, venta.id,
                                                onSuccess = { scope.launch {
                                                    procesando = false
                                                    mostrarBotonReabrir = false
                                                    ultimaVentaCompletada = null
                                                    venta.items.forEach { item ->
                                                        val prod = productos.find { it.id == item.productoId } ?: return@forEach
                                                        destino.lineas += LineaVenta(producto = prod, cantidad = item.cantidad)
                                                    }
                                                    destino.descuentoEur = venta.descuento
                                                    destino.cliente = clientes.find { it.id == venta.cliente?.id }
                                                    idsReabiertos = venta.items.map { it.productoId }.toSet()
                                                } },
                                                onError = { msg -> scope.launch { procesando = false; error = msg } }
                                            )
                                        }
                                    ) {
                                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Reabrir último ticket")
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(carrito.size) { idx ->
                                val l = carrito[idx]
                                LineaCarrito(
                                    nombre = l.producto.nombre,
                                    precio = l.producto.precio,
                                    cantidad = l.cantidad,
                                    stock = l.producto.stock,
                                    esReabierto = l.producto.id in idsReabiertos,
                                    onMas = {
                                        carrito[idx] = l.copy(cantidad = l.cantidad + 1)
                                    },
                                    onMenos = {
                                        if (l.cantidad > 1) carrito[idx] = l.copy(cantidad = l.cantidad - 1)
                                        else carrito.removeAt(idx)
                                    },
                                    onEliminar = { carrito.removeAt(idx) }
                                )
                            }
                        }
                    }
                }
            }

            // --------- COLUMNA DCHA: PRODUCTOS ---------
            if (!isSmall || tabIndex == 1) Column(
                modifier = if (isSmall) Modifier.fillMaxSize() else Modifier.weight(0.55f).fillMaxHeight()
            ) {
                // --- BUSCADOR (fijo arriba) ---
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Buscar o escanear código") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Search
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledTonalIconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Clear, null)
                    }
                    // Camera button — only visible on Android (ML Kit); desktop uses keyboard scanner
                    if (platformSupportsCameraScanner()) {
                        Spacer(Modifier.width(4.dp))
                        FilledTonalIconButton(onClick = { /* launch ML Kit scanner from androidMain */ }) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Escanear con cámara")
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                (errorProductos ?: errorVentas)?.let { mensaje ->
                    AvisoCarga(mensaje, onReintentar = {
                        token?.let { t ->
                            val hoy = Clock.System.todayIn(TimeZone.currentSystemDefault())
                            productoViewModel.cargarProductos(t)
                            ventaViewModel.cargarVentasEntreFechas(t, hoy, hoy)
                        }
                    })
                    Spacer(Modifier.height(6.dp))
                }

                // --- VENTAS TOTALES DEL DÍA ---
                val totalHoy = ventas.sumOf { it.importeNeto }
                val numHoy = ventas.count { !it.anulada }
                Surface(
                    tonalElevation = 3.dp,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.TrendingUp, null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Ventas hoy",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                "$numHoy ${if (numHoy == 1) "venta" else "ventas"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                money(totalHoy),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // --- PRODUCTOS (ocupa todo el espacio disponible) ---
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (isSmall) 120.dp else 160.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    items(productosFiltrados, key = { it.id }) { p ->
                        ProductoCard(
                            nombre = p.nombre,
                            precio = p.precio,
                            stock = p.stock,
                            imagenUrl = p.imagenUrl,
                            isSmall = isSmall,
                            onClick = {
                                val idx = carrito.indexOfFirst { it.producto.id == p.id }
                                if (idx >= 0) {
                                    carrito[idx] = carrito[idx].copy(cantidad = carrito[idx].cantidad + 1)
                                } else {
                                    carrito += org.joan.project.db.entidades.LineaVenta(producto = p, cantidad = 1)
                                }
                            }
                        )
                    }
                }

                // --- BOTONES DE CATEGORÍA fijos en la parte inferior ---
                Spacer(Modifier.height(8.dp))
                Surface(
                    tonalElevation = 2.dp,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val esAndroid = remember { platformSupportsCameraScanner() }
                    if (esAndroid) {
                        // Android: scroll horizontal táctil
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item {
                                CategoriaBoton(
                                    nombre = "Todas",
                                    count = productos.size,
                                    imagenUrl = null,
                                    selected = categoria == null,
                                    isSmall = isSmall,
                                    onClick = { categoria = null }
                                )
                            }
                            items(categorias, key = { it }) { cat ->
                                CategoriaBoton(
                                    nombre = cat,
                                    count = catCounts[cat] ?: 0,
                                    imagenUrl = catImages[cat],
                                    selected = categoria == cat,
                                    isSmall = isSmall,
                                    onClick = { categoria = cat }
                                )
                            }
                        }
                    } else {
                        // Desktop: wrap en múltiples filas
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            CategoriaBoton(
                                nombre = "Todas",
                                count = productos.size,
                                imagenUrl = null,
                                selected = categoria == null,
                                isSmall = isSmall,
                                onClick = { categoria = null }
                            )
                            categorias.forEach { cat ->
                                CategoriaBoton(
                                    nombre = cat,
                                    count = catCounts[cat] ?: 0,
                                    imagenUrl = catImages[cat],
                                    selected = categoria == cat,
                                    isSmall = isSmall,
                                    onClick = { categoria = cat }
                                )
                            }
                        }
                    }
                }
            }


        }

        // errores & snack
        error?.let {
            LaunchedEffect(it) { snackbar.showSnackbar(it); error = null }
        }

        // Selector de cliente
        if (mostrarSelectorCliente) {
            ClienteSelectorDialog(
                clientes          = clientes,
                seleccionado      = clienteSeleccionado,
                onDismiss         = { mostrarSelectorCliente = false },
                onSeleccionar     = { clienteSeleccionado = it; mostrarSelectorCliente = false }
            )
        }

        // Diálogo de descuento
        if (abrirDialogoDescuento) {
            DescuentoDialog(
                pctInicial = descuentoGlobalPct,
                eurInicial = descuentoGlobalEur,
                subtotal = subtotalCarrito(),
                onCerrar = { abrirDialogoDescuento = false },
                onAplicar = { pct, eur ->
                    descuentoGlobalPct = pct
                    descuentoGlobalEur = eur
                    abrirDialogoDescuento = false
                },
                onQuitarTodo = {
                    descuentoGlobalPct = 0.0
                    descuentoGlobalEur = 0.0
                    abrirDialogoDescuento = false
                }
            )
        }

        // Resumen post-cobro + ticket
        ventaResumen?.let { venta ->
            AnimatedVisibility(true, enter = fadeIn(), exit = fadeOut()) {
                AlertDialog(
                    onDismissRequest = { ventaResumen = null },
                    title = { Text("Venta completada") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Cliente: ${venta.cliente?.nombre ?: "Cliente básico"}")
                            Text("Método: ${venta.metodoPago}")
                            Divider()
                            venta.items.forEach { item ->
                                Text("${item.nombre}  ·  ${item.cantidad} x ${money(item.precioUnitario)}")
                            }
                            Divider()
                            if (venta.descuento > 0.0) Text("Descuento: -${money(venta.descuento)}")
                            Text(
                                "Total: ${money(venta.total)}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            cambioResumen?.let {
                                Text("Cambio: ${money(it)}", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                val archivo = nuevoArchivoTicket()
                                generarTicketPDF(venta, archivo, negocio)
                                archivo.deleteOnExit()
                                abrirArchivoConViewer(archivo)
                                ventaResumen = null
                            }) { Text("Imprimir ticket") }
                            TextButton(onClick = { ventaResumen = null }) { Text("Cerrar") }
                        }
                    }
                )
            }
        }
    }
    // Bloquea la pantalla mientras se guarda, para que no se pueda tocar el ticket que se está cobrando
    if (procesando) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.25f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }
    }
    } // BoxWithConstraints
} // PantallaCobrar end
}

/* ---------- Componentes ---------- */

@Composable
private fun CategoriaBoton(
    nombre: String,
    count: Int,
    imagenUrl: String?,
    selected: Boolean,
    isSmall: Boolean,
    onClick: () -> Unit
) {
    val cardH = if (isSmall) 64.dp else 80.dp
    val imgH  = if (isSmall) 32.dp else 44.dp
    val cardW = if (isSmall) 80.dp else 100.dp
    val teal  = MaterialTheme.colorScheme.tertiary

    Card(
        modifier = Modifier.width(cardW).height(cardH).clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) teal.copy(alpha = 0.18f)
                             else MaterialTheme.colorScheme.surface
        ),
        border = if (selected)
            androidx.compose.foundation.BorderStroke(2.dp, teal)
        else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (imagenUrl != null) {
                SubcomposeAsyncImage(
                    model = imagenUrl,
                    contentDescription = nombre,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .height(imgH)
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small),
                    loading = {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
                    },
                    error = {
                        Box(
                            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Category, null, modifier = Modifier.size(20.dp)) }
                    }
                )
                Spacer(Modifier.height(2.dp))
            } else {
                Icon(
                    Icons.Default.Category,
                    contentDescription = null,
                    modifier = Modifier.size(if (isSmall) 22.dp else 28.dp),
                    tint = if (selected) teal else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(
                nombre,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) teal else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
            Text(
                "($count)",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) teal.copy(alpha = 0.8f)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LineaCarrito(
    nombre: String,
    precio: Double,
    cantidad: Int,
    stock: Int,
    esReabierto: Boolean = false,
    onMas: () -> Unit,
    onMenos: () -> Unit,
    onEliminar: () -> Unit
) {
    ElevatedCard {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(10.dp),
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
                    Text(nombre, fontWeight = FontWeight.SemiBold)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(money(precio))
                    Spacer(Modifier.width(10.dp))
                    AssistChip(onClick = {}, label = { Text("Stock $stock") })
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onMenos) { Icon(Icons.Default.Remove, null) }
                Text(cantidad.toString(), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onMas) { Icon(Icons.Default.Add, null) }
                IconButton(onClick = onEliminar) {
                    Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun ProductoCard(
    nombre: String,
    precio: Double,
    stock: Int,
    imagenUrl: String?,
    isSmall: Boolean = false,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (isSmall) 110.dp else 150.dp)
            .clickable { onClick() },
        elevation = CardDefaults.elevatedCardElevation(if (isSmall) 2.dp else 4.dp)
    ) {
        Column(
            Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SubcomposeAsyncImage(
                model = when {
                    imagenUrl == null -> null
                    else -> imagenUrl
                },
                contentDescription = nombre,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .height(if (isSmall) 45.dp else 75.dp)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium),
                loading = {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(modifier = Modifier.size(20.dp)) }
                },
                error = {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.ImageNotSupported, null) }
                }
            )
            Spacer(Modifier.height(4.dp))
            Text(nombre, maxLines = 1, style = MaterialTheme.typography.bodySmall)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(money(precio), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                if (stock <= 3) {
                    AssistChip(
                        onClick = {},
                        label = { Text(if (stock <= 0) "Sin stock" else "Quedan $stock", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BarraCobro(
    subtotal: Double,
    descuentoPct: Double,
    descuentoEur: Double,
    descuentoCalculado: Double,
    total: Double,
    metodoPago: String,
    onMetodo: (String) -> Unit,
    efectivoEntregado: Double?,
    onEfectivo: (Double?) -> Unit,
    onAbrirDescuento: () -> Unit,
    onCobrar: () -> Unit,
    cobrarHabilitado: Boolean,
    isSmall: Boolean = false
) {
    var efectivoText by remember { mutableStateOf(efectivoEntregado?.let { "%.2f".format(it) } ?: "") }
    LaunchedEffect(efectivoEntregado) {
        if (efectivoEntregado == null && efectivoText.isNotEmpty()) efectivoText = ""
    }

    val teal   = MaterialTheme.colorScheme.tertiary
    val onTeal = MaterialTheme.colorScheme.onTertiary

    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(if (isSmall) 8.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isSmall) 8.dp else 14.dp)
        ) {

            // ── ZONA IZQUIERDA: descuento + efectivo entregado ──
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Subtotal
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Subtotal", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(money(subtotal), style = MaterialTheme.typography.bodySmall)
                }
                if (descuentoCalculado > 0.0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Descuento", style = MaterialTheme.typography.bodySmall, color = teal)
                        Text("-${money(descuentoCalculado)}", style = MaterialTheme.typography.bodySmall, color = teal)
                    }
                }

                // Botón descuento
                FilledTonalButton(
                    onClick = onAbrirDescuento,
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Default.LocalOffer, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    val resumen = when {
                        descuentoPct > 0 && descuentoEur > 0 -> "${"%.0f".format(descuentoPct)}% + ${money(descuentoEur)}"
                        descuentoPct > 0 -> "${"%.0f".format(descuentoPct)}%"
                        descuentoEur > 0 -> money(descuentoEur)
                        else -> "Aplicar descuento"
                    }
                    Text(resumen)
                }

                // Efectivo entregado (visible solo si método = EFECTIVO)
                AnimatedVisibility(metodoPago == "EFECTIVO") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = efectivoText,
                            onValueChange = { newText ->
                                val clean = newText.filter { it.isDigit() || it == '.' || it == ',' }
                                efectivoText = clean
                                onEfectivo(clean.replace(',', '.').toDoubleOrNull())
                            },
                            label = { Text(if (isSmall) "Entregado (€)" else "Efectivo entregado (€)") },
                            leadingIcon = { Icon(Icons.Default.Payments, null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        if (isSmall) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(listOf(5, 10), listOf(20, 50)).forEach { fila ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        fila.forEach { b ->
                                            AssistChip(
                                                onClick = {
                                                    val nuevo = (efectivoEntregado ?: 0.0) + b
                                                    onEfectivo(nuevo)
                                                    efectivoText = "%.2f".format(nuevo)
                                                },
                                                label = { Text("+$b€") },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                listOf(5, 10, 20, 50).forEach { b ->
                                    AssistChip(
                                        onClick = {
                                            val nuevo = (efectivoEntregado ?: 0.0) + b
                                            onEfectivo(nuevo)
                                            efectivoText = "%.2f".format(nuevo)
                                        },
                                        label = { Text("+$b€") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        val diff = (efectivoEntregado ?: 0.0) - total
                        if (efectivoEntregado != null) {
                            val (textoCambio, colorCambio) =
                                if (diff >= 0) "Cambio: ${money(diff)}" to Color(0xFF2E7D32)
                                else "Faltan: ${money(-diff)}" to MaterialTheme.colorScheme.error
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    textoCambio,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colorCambio
                                )
                            }
                        }
                    }
                }
            }

            // Separador vertical
            Box(
                Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )

            // ── ZONA DERECHA: total + métodos de pago + finalizar ──
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // TOTAL prominente en teal
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = teal.copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "TOTAL",
                            style = MaterialTheme.typography.labelMedium,
                            color = teal
                        )
                        Text(
                            money(total),
                            style = (if (isSmall) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall).copy(fontWeight = FontWeight.ExtraBold),
                            color = teal
                        )
                    }
                }

                // Métodos de pago — botones compactos
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        Triple("EFECTIVO", Icons.Default.Payments,    "Efectivo"),
                        Triple("TARJETA",  Icons.Default.CreditCard,  "Tarjeta"),
                        Triple("BIZUM",    Icons.Default.PhoneAndroid, "Bizum"),
                    ).forEach { (nombre, icono, label) ->
                        val selected = metodoPago == nombre
                        ElevatedButton(
                            onClick = { onMetodo(nombre) },
                            modifier = Modifier.weight(1f).height(if (isSmall) 52.dp else 44.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            colors = if (selected)
                                ButtonDefaults.elevatedButtonColors(containerColor = teal, contentColor = onTeal)
                            else
                                ButtonDefaults.elevatedButtonColors()
                        ) {
                            if (isSmall) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(icono, null, Modifier.size(16.dp))
                                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            } else {
                                Icon(icono, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // Botón finalizar — teal sólido
                Button(
                    onClick = onCobrar,
                    enabled = cobrarHabilitado,
                    modifier = Modifier.fillMaxWidth().height(if (isSmall) 36.dp else 44.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = teal, contentColor = onTeal)
                ) {
                    Icon(Icons.Default.Check, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Finalizar venta", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}


/* ---------- Diálogo de descuento ---------- */

@Composable
private fun DescuentoDialog(
    pctInicial: Double,
    eurInicial: Double,
    subtotal: Double,
    onCerrar: () -> Unit,
    onAplicar: (Double, Double) -> Unit,
    onQuitarTodo: () -> Unit
) {
    var pctText by remember { mutableStateOf(if (pctInicial == 0.0) "" else pctInicial.toString().removeSuffix(".0")) }
    var eurText by remember { mutableStateOf(if (eurInicial == 0.0) "" else "%.2f".format(eurInicial)) }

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
private fun ClienteSelectorDialog(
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

/* ---------- Helpers de dinero ---------- */

private fun money(amount: Double): String =
    formatMoneyCommon(amount = amount, symbol = "€", thousandSep = '.', decimalSep = ',', decimals = 2)

private fun formatMoneyCommon(
    amount: Double,
    symbol: String = "€",
    thousandSep: Char = '.',
    decimalSep: Char = ',',
    decimals: Int = 2
): String {
    val neg = amount < 0
    val absVal = kotlin.math.abs(amount)

    // Escala como entero: 10^decimals (evita Double.pow)
    val scale = pow10L(decimals)

    // Redondeo a "decimals" sin usar formateadores de Java
    val scaled = kotlin.math.floor(absVal * scale + 0.5).toLong()

    val intPart = scaled / scale
    val fracPart = (scaled % scale).toInt()

    val intStr = intPart
        .toString()
        .reversed()
        .chunked(3)
        .joinToString(thousandSep.toString())
        .reversed()

    val fracStr = fracPart.toString().padStart(decimals, '0')
    val sign = if (neg) "-" else ""
    return "$sign$symbol $intStr$decimalSep$fracStr"
}

private fun pow10L(n: Int): Long {
    var s = 1L
    repeat(n) { s *= 10L }
    return s
}
