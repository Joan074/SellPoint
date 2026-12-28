package org.joan.project.pantallas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.ItemVentaRequest
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.db.entidades.VentaRequest
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.pantallas.cobrar.*
import org.joan.project.scanner.LectorCodigos
import org.joan.project.scanner.instanteMs
import org.joan.project.sinconexion.VentasSinConexion
import org.joan.project.sinconexion.porEnviar
import org.joan.project.ui.BotonAtras
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.ClienteViewModel
import org.joan.project.viewmodel.NegocioViewModel
import org.joan.project.viewmodel.ProductoViewModel
import org.joan.project.viewmodel.VentaViewModel
import org.koin.compose.koinInject
import java.util.UUID

/**
 * Punto de venta: ticket y cobro a la izquierda, productos a la derecha.
 *
 * Teclado: F2 buscar, F3 cliente, F4 descuento, F6 efectivo, F7 tarjeta, F8 bizum, F9 cobrar,
 * ↑ ↓ cambiar de línea, + − cantidad, Supr quitar, Esc limpiar la búsqueda.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaCobrar(
    productoViewModel: ProductoViewModel = koinInject(),
    authViewModel: AuthViewModel = koinInject(),
    ventaViewModel: VentaViewModel = koinInject(),
    negocioViewModel: NegocioViewModel = koinInject(),
    clienteViewModel: ClienteViewModel = koinInject(),
    cola: VentasSinConexion = koinInject(),
    lector: LectorCodigos = remember { LectorCodigos() },
    onVolverClick: () -> Unit
) {
    val productos  by productoViewModel.productos.collectAsState()
    val ventas     by ventaViewModel.ventas.collectAsState()
    val errorProductos by productoViewModel.error.collectAsState()
    val errorVentas    by ventaViewModel.error.collectAsState()
    val clientes   by clienteViewModel.clientes.collectAsState()
    val token      = authViewModel.token.value
    val negocio    by negocioViewModel.datos.collectAsState()

    val sinConexion by cola.sinConexion.collectAsState()
    val enviadas   by cola.enviadas.collectAsState()

    // Siempre hay al menos un ticket abierto
    val tickets = remember { mutableStateListOf(TicketAbierto()) }
    var ticketActivo by remember { mutableStateOf(0) }
    // Derivado, y no una copia: los atajos y el lector tienen que ver siempre el ticket del momento
    val ticket by remember { derivedStateOf { tickets[ticketActivo.coerceIn(tickets.indices)] } }
    val scope = rememberCoroutineScope()

    var categoria by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var metodoPago by remember { mutableStateOf("EFECTIVO") }

    // UI
    val snackbar = remember { SnackbarHostState() }
    var error by remember { mutableStateOf<String?>(null) }
    var procesando by remember { mutableStateOf(false) }  // hay un cobro o una anulación en curso
    var mostrarSelectorCliente by remember { mutableStateOf(false) }
    var abrirDialogoDescuento by remember { mutableStateOf(false) }
    var confirmarSalida by remember { mutableStateOf(false) }
    var ventaResumen by remember { mutableStateOf<VentaResponse?>(null) }
    var cambioResumen by remember { mutableStateOf<Double?>(null) }
    var ultimaVentaCompletada by remember { mutableStateOf<VentaResponse?>(null) }
    var mostrarBotonReabrir by remember { mutableStateOf(false) }
    var idsReabiertos by remember { mutableStateOf(emptySet<Int>()) }

    // Teclado y lector
    val focoPantalla = remember { FocusRequester() }
    val focoBuscador = remember { FocusRequester() }
    var pantallaConFoco by remember { mutableStateOf(false) }
    var enBuscador by remember { mutableStateOf(false) }
    var enEfectivo by remember { mutableStateOf(false) }
    var efectivoAntesDeLeer by remember { mutableStateOf<Double?>(null) }
    var ignorarSoltarIntro by remember { mutableStateOf(false) }

    fun cargarVentasDeHoy(tk: String) {
        val hoy = Clock.System.todayIn(TimeZone.currentSystemDefault())
        ventaViewModel.cargarVentasEntreFechas(tk, hoy, hoy)
    }

    // carga inicial
    LaunchedEffect(Unit) {
        if (token != null) {
            if (productos.isEmpty()) productoViewModel.cargarProductos(token)
            if (clientes.isEmpty()) clienteViewModel.cargarClientes(token)
            cargarVentasDeHoy(token)
        }
    }

    // Al registrarse ventas pendientes, el stock y las ventas buenos vuelven a ser los del servidor
    LaunchedEffect(enviadas) {
        if (enviadas > 0) authViewModel.token.value?.let {
            productoViewModel.cargarProductos(it)
            cargarVentasDeHoy(it)
        }
    }

    LaunchedEffect(ultimaVentaCompletada) {
        if (ultimaVentaCompletada != null) {
            mostrarBotonReabrir = true
            delay(5 * 60 * 1000L)
            mostrarBotonReabrir = false
        }
    }

    // Sin foco en la pantalla no llegarían ni los atajos ni el lector
    val hayDialogo = mostrarSelectorCliente || abrirDialogoDescuento || ventaResumen != null || confirmarSalida
    LaunchedEffect(pantallaConFoco, hayDialogo) {
        if (!pantallaConFoco && !hayDialogo) focoPantalla.requestFocus()
    }

    // Un «atrás» sin querer no puede llevarse los productos ya pasados ni cortar un cobro
    val hayTicketAMedias by remember { derivedStateOf { tickets.any { it.lineas.isNotEmpty() } } }
    BotonAtras(activo = procesando || hayTicketAMedias) { if (!procesando) confirmarSalida = true }
    if (confirmarSalida) AlertDialog(
        onDismissRequest = { confirmarSalida = false },
        title = { Text("¿Salir sin cobrar?") },
        text = { Text("Se perderán los productos que has añadido.") },
        confirmButton = { Button(onClick = { confirmarSalida = false }) { Text("Seguir cobrando") } },
        dismissButton = { TextButton(onClick = onVolverClick) { Text("Salir") } }
    )

    val productosFiltrados by remember { derivedStateOf { filtrarProductos(productos, categoria, query) } }

    /** Null si no se paga en efectivo o no se ha indicado lo entregado (se entiende importe exacto). */
    fun cambio(): Double? = ticket.efectivo?.takeIf { metodoPago == "EFECTIVO" }
        ?.let { CalculoVenta.cambio(it, ticket.total) }

    fun cobrar() {
        val tk = authViewModel.token.value ?: return
        val emp = authViewModel.currentUser.value ?: return
        if (procesando) return
        if (ticket.lineas.isEmpty()) { error = "Añade algún producto antes de cobrar"; return }
        val cambioCobrado = cambio()
        if ((cambioCobrado ?: 0.0) < 0.0) { error = "Falta dinero por entregar"; return }
        val cobrado = ticket

        val datos = VentaRequest(
            clienteId = cobrado.cliente?.id,
            empleadoId = emp.id,
            metodoPago = metodoPago,
            descuento = cobrado.descuento, // importe total de descuento aplicado
            items = cobrado.lineas.map {
                ItemVentaRequest(
                    productoId = it.producto.id,
                    cantidad = it.cantidad,
                    precioEspecial = null,
                    descuento = 0.0,
                    promocionId = null
                )
            }
        )
        val req = cobrado.intento?.takeIf { it.copy(claveIdempotencia = null) == datos }
            ?: datos.copy(claveIdempotencia = UUID.randomUUID().toString())
        cobrado.intento = req
        procesando = true
        ventaViewModel.crearVenta(
            tk, req, cobrado.lineas.toList(), cobrado.cliente, emp,
            onSuccess = { ventaResponse -> scope.launch {
                procesando = false
                // Reabrir la anula en el servidor, y una venta por enviar todavía no está allí
                ultimaVentaCompletada = ventaResponse.takeIf { !it.porEnviar }
                idsReabiertos = emptySet()
                if (ventaResponse.porEnviar) {
                    productoViewModel.descontarVendido(ventaResponse)
                } else {
                    cargarVentasDeHoy(tk)
                    productoViewModel.cargarProductos(tk) // refresca el stock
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
    }

    fun reabrir(venta: VentaResponse) {
        val tk = authViewModel.token.value ?: return
        if (procesando) return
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
                    productos.find { it.id == item.productoId }?.let { destino.agregar(it, item.cantidad) }
                }
                destino.descuentoEur = venta.descuento
                destino.cliente = clientes.find { it.id == venta.cliente?.id }
                idsReabiertos = venta.items.map { it.productoId }.toSet()
            } },
            onError = { msg -> scope.launch { procesando = false; error = msg } }
        )
    }

    fun productoConCodigo(codigo: String): ProductoResponse? =
        productos.find { it.codigoBarras?.trim().equals(codigo, ignoreCase = true) }

    fun alEscanear(codigo: String) {
        // Lo que ha tecleado el lector no debe quedarse escrito en el campo que tuviera el foco
        if (enBuscador) query = ""
        if (enEfectivo) ticket.efectivo = efectivoAntesDeLeer
        ventaResumen = null
        val producto = productoConCodigo(codigo)
        if (producto != null) ticket.agregar(producto) else error = "No hay ningún producto con el código $codigo"
    }

    /** Intro en el buscador: añade el producto si lo escrito solo puede ser uno. */
    fun agregarBuscado() {
        val texto = query.trim()
        if (texto.isEmpty()) return
        val producto = productoConCodigo(texto) ?: productosFiltrados.singleOrNull()
        if (producto != null) {
            ticket.agregar(producto)
            query = ""
        } else if (productosFiltrados.isEmpty()) {
            error = "Ningún producto coincide con \"$texto\""
        }
    }

    fun alPulsarTecla(tecla: KeyEvent): Boolean {
        val esIntro = tecla.key == Key.Enter || tecla.key == Key.NumPadEnter
        if (tecla.type == KeyEventType.KeyUp) {
            // Al soltar Intro se pulsaría el botón que tuviera el foco
            return (esIntro && ignorarSoltarIntro).also { if (esIntro) ignorarSoltarIntro = false }
        }
        if (tecla.type != KeyEventType.KeyDown) return false
        if (tecla.isCtrlPressed || tecla.isAltPressed || tecla.isMetaPressed) return false
        if (procesando) return true

        if (esIntro) {
            val codigo = lector.terminar(tecla.instanteMs())
            when {
                codigo != null -> alEscanear(codigo)
                ventaResumen != null -> return false
                enBuscador -> agregarBuscado()
                else -> return false
            }
            ignorarSoltarIntro = true
            return true
        }

        val caracter = tecla.utf16CodePoint.takeIf { it in 33..126 }?.toChar()
        val suelto = caracter != null && lector.pulsar(caracter, tecla.instanteMs())
        if (suelto) efectivoAntesDeLeer = ticket.efectivo
        if (ventaResumen != null) return false

        when (tecla.key) {
            Key.F2 -> { focoBuscador.requestFocus(); return true }
            Key.F3 -> { mostrarSelectorCliente = true; return true }
            Key.F4 -> { abrirDialogoDescuento = true; return true }
            Key.F6 -> { metodoPago = "EFECTIVO"; return true }
            Key.F7 -> { metodoPago = "TARJETA"; return true }
            Key.F8 -> { metodoPago = "BIZUM"; return true }
            Key.F9 -> { cobrar(); return true }
            Key.Escape -> { query = ""; focoPantalla.requestFocus(); return true }
        }
        val escribiendo = enBuscador || (enEfectivo && metodoPago == "EFECTIVO")
        if (escribiendo || ticket.lineas.isEmpty()) return false
        when {
            tecla.key == Key.DirectionUp -> ticket.seleccionar(ticket.seleccion - 1)
            tecla.key == Key.DirectionDown -> ticket.seleccionar(ticket.seleccion + 1)
            tecla.key == Key.Delete -> ticket.quitar(ticket.seleccion)
            tecla.key == Key.NumPadAdd || (suelto && caracter == '+') -> ticket.cambiarCantidad(ticket.seleccion, 1)
            tecla.key == Key.NumPadSubtract || (suelto && caracter == '-') -> ticket.cambiarCantidad(ticket.seleccion, -1)
            else -> return false
        }
        return true
    }

    // --- UI ---
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .focusRequester(focoPantalla)
            .onFocusChanged { pantallaConFoco = it.hasFocus }
            .onPreviewKeyEvent { alPulsarTecla(it) }
            .focusable()
    ) {
        val isSmall = maxWidth < 600.dp
        val cobroBajoElTicket = maxWidth >= 1000.dp  // en pantallas estrechas ocupa todo el ancho, abajo
        val cobroCompacto = isSmall || (cobroBajoElTicket && maxWidth < 1350.dp)
        var tabIndex by remember { mutableStateOf(0) }  // 0=Carrito, 1=Productos

        // El teclado del móvil encoge la pantalla: al buscar, ese hueco es para los productos y no para el cobro
        var altoSinTeclado by remember(maxWidth) { mutableStateOf(maxHeight) }
        if (maxHeight > altoSinTeclado) altoSinTeclado = maxHeight
        val buscandoConTeclado = isSmall && enBuscador && maxHeight < altoSinTeclado * 0.8f

        val barraCobro: @Composable () -> Unit = {
            key(ticket) {
                BarraCobro(
                    subtotal = ticket.subtotal,
                    descuentoPct = ticket.descuentoPct,
                    descuentoEur = ticket.descuentoEur,
                    descuentoCalculado = ticket.descuento,
                    total = ticket.total,
                    metodoPago = metodoPago,
                    onMetodo = { metodoPago = it },
                    efectivoEntregado = ticket.efectivo,
                    onEfectivo = { ticket.efectivo = it },
                    onAbrirDescuento = { abrirDialogoDescuento = true },
                    onCobrar = { cobrar() },
                    cobrarHabilitado = ticket.lineas.isNotEmpty() && !procesando && (cambio() ?: 0.0) >= 0.0,
                    isSmall = cobroCompacto,
                    pesoEfectivo = if (cobroBajoElTicket) 1.25f else 1f,
                    onFocoEfectivo = { enEfectivo = it }
                )
            }
        }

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
            bottomBar = { if (!cobroBajoElTicket && !buscandoConTeclado) barraCobro() },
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
                    if (!isSmall || tabIndex == 0) Column(
                        if (isSmall) Modifier.fillMaxSize() else Modifier.weight(0.45f).fillMaxHeight()
                    ) {
                        ColumnaTicket(
                            ticket = ticket,
                            numTickets = tickets.size,
                            ticketActivo = ticketActivo,
                            idsReabiertos = idsReabiertos,
                            onTicket = { ticketActivo = it },
                            onNuevoTicket = {
                                tickets.add(TicketAbierto())
                                ticketActivo = tickets.lastIndex
                            },
                            onElegirCliente = { mostrarSelectorCliente = true },
                            onReabrir = ultimaVentaCompletada?.takeIf { mostrarBotonReabrir }?.let { { reabrir(it) } }
                        )
                        if (cobroBajoElTicket) {
                            Spacer(Modifier.height(8.dp))
                            barraCobro()
                        }
                    }

                    if (!isSmall || tabIndex == 1) Column(
                        if (isSmall) Modifier.fillMaxSize() else Modifier.weight(0.55f).fillMaxHeight()
                    ) {
                        ColumnaProductos(
                            productos = productos,
                            productosFiltrados = productosFiltrados,
                            ventas = ventas,
                            query = query,
                            onQuery = { query = it },
                            focoBuscador = focoBuscador,
                            onFocoBuscador = { enBuscador = it },
                            categoria = categoria,
                            onCategoria = { categoria = it },
                            // Sin conexión ya lo dice el aviso de arriba, y se puede seguir vendiendo
                            errorCarga = (errorProductos ?: errorVentas).takeUnless { sinConexion && productos.isNotEmpty() },
                            onReintentar = {
                                token?.let {
                                    productoViewModel.cargarProductos(it)
                                    cargarVentasDeHoy(it)
                                }
                            },
                            onProducto = { ticket.agregar(it) },
                            isSmall = isSmall
                        )
                    }
                }
            }

            error?.let {
                LaunchedEffect(it) { snackbar.showSnackbar(it); error = null }
            }

            if (mostrarSelectorCliente) {
                ClienteSelectorDialog(
                    clientes          = clientes,
                    seleccionado      = ticket.cliente,
                    onDismiss         = { mostrarSelectorCliente = false },
                    onSeleccionar     = { ticket.cliente = it; mostrarSelectorCliente = false }
                )
            }

            if (abrirDialogoDescuento) {
                DescuentoDialog(
                    pctInicial = ticket.descuentoPct,
                    eurInicial = ticket.descuentoEur,
                    subtotal = ticket.subtotal,
                    onCerrar = { abrirDialogoDescuento = false },
                    onAplicar = { pct, eur ->
                        ticket.descuentoPct = pct
                        ticket.descuentoEur = eur
                        abrirDialogoDescuento = false
                    },
                    onQuitarTodo = {
                        ticket.descuentoPct = 0.0
                        ticket.descuentoEur = 0.0
                        abrirDialogoDescuento = false
                    }
                )
            }

            ventaResumen?.let { venta ->
                VentaCompletadaDialog(
                    venta = venta,
                    cambio = cambioResumen,
                    negocio = negocio,
                    onTecla = { alPulsarTecla(it) },
                    onCerrar = { ventaResumen = null }
                )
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
    }
}
