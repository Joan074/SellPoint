package org.joan.project.pantallas

import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.CambioProductosRequest
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.items.AvisoCarga
import org.joan.project.pantallas.cobrar.money
import org.joan.project.pantallas.productos.*
import org.joan.project.scanner.EscuchaLector
import org.joan.project.scanner.LectorCodigos
import org.joan.project.scanner.esIntro
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.CategoriaViewModel
import org.joan.project.viewmodel.ProductoViewModel
import org.joan.project.viewmodel.ProveedorViewModel
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaProductos(
    authViewModel: AuthViewModel = koinInject(),
    productoViewModel: ProductoViewModel = koinInject(),
    categoriaViewModel: CategoriaViewModel = koinInject(),
    proveedorViewModel: ProveedorViewModel = koinInject(),
    estado: EstadoProductos = remember { EstadoProductos() },
    lector: LectorCodigos = remember { LectorCodigos() },
    /** Recibe el código de barras ya leído, si se crea a partir de uno. */
    onCrearProductoClick: (String?) -> Unit,
    onVolverClick: () -> Unit,
    onEditarProductoClick: (ProductoResponse) -> Unit
) {
    val productos by productoViewModel.productos.collectAsState()
    val cargando by productoViewModel.cargando.collectAsState()
    val errorCarga by productoViewModel.error.collectAsState()
    val categorias by categoriaViewModel.categorias.collectAsState()
    val proveedores by proveedorViewModel.proveedores.collectAsState()
    val token = authViewModel.token.value
    val esAdmin = authViewModel.esAdmin

    var aEliminar by remember { mutableStateOf<ProductoResponse?>(null) }
    var codigoNuevo by remember { mutableStateOf<String?>(null) }
    var cambioEnGrupo by remember { mutableStateOf<CambioEnGrupo?>(null) }
    var guardandoGrupo by remember { mutableStateOf(false) }
    var errorGrupo by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val lista = rememberLazyListState()
    val escucha = remember(lector) { EscuchaLector(lector) }
    val focoPantalla = remember { FocusRequester() }
    val focoBuscador = remember { FocusRequester() }
    var pantallaConFoco by remember { mutableStateOf(false) }
    var enBuscador by remember { mutableStateOf(false) }
    // Lo que había escrito antes de que el lector empezara a teclear
    var busquedaAntes by remember { mutableStateOf("") }
    var edicionAntes by remember { mutableStateOf<Edicion?>(null) }

    fun avisar(mensaje: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(mensaje)
        }
    }

    fun recargar() { if (token != null) productoViewModel.cargarProductos(token) }

    LaunchedEffect(token) {
        if (token == null) return@LaunchedEffect
        if (productos.isEmpty()) productoViewModel.cargarProductos(token)
        if (esAdmin) {
            categoriaViewModel.cargarCategorias(token)
            proveedorViewModel.cargarProveedores(token)
        }
    }

    // Un producto que se acaba de corregir no salta de sitio ni desaparece hasta que se cambie el filtro
    val idsVisibles = remember(estado.filtro, productos.map { it.id }, cargando) {
        estado.filtrar(productos).map { it.id }
    }
    val porId = remember(productos) { productos.associateBy { it.id } }
    val visibles = remember(idsVisibles, porId) { idsVisibles.mapNotNull(porId::get) }
    val marcados = remember(visibles, estado.seleccion) { visibles.filter { it.id in estado.seleccion } }

    // ---------- Escribir en la tabla ----------

    fun cambiar(cambio: CambioProductosRequest) {
        val nombre = porId[cambio.ids.single()]?.nombre.orEmpty()
        productoViewModel.cambiar(cambio, token ?: return, alMomento = true) { avisar("No se ha guardado \"$nombre\". $it") }
    }

    /** Guarda lo escrito, si ha cambiado. Devuelve false si no se entiende. */
    fun guardar(edicion: Edicion): Boolean {
        val texto = edicion.texto.text
        if (texto.trim() == edicion.inicial) return true
        when (edicion.columna) {
            Columna.PRECIO -> {
                val precio = leerPrecio(texto) ?: return false
                cambiar(CambioProductosRequest(listOf(edicion.id), precio = precio))
            }
            Columna.STOCK -> {
                val entran = (leerStock(texto) ?: return false) - edicion.inicial.toInt()
                if (entran != 0) cambiar(CambioProductosRequest(listOf(edicion.id), sumarStock = entran))
            }
        }
        return true
    }

    fun terminarEdicion() {
        val edicion = estado.edicion ?: return
        estado.edicion = null
        if (!guardar(edicion)) avisar("\"${edicion.texto.text}\" no es un número válido. Se ha dejado ${edicion.inicial}.")
    }

    fun empezar(producto: ProductoResponse, columna: Columna) {
        terminarEdicion()
        // Se busca otra vez: puede que se acabe de cambiar
        estado.edicion = (productoViewModel.productos.value.find { it.id == producto.id } ?: producto).editar(columna)
    }

    /** Guarda y pasa a otra fila. */
    fun mover(filas: Int, columna: Columna? = null) {
        val edicion = estado.edicion ?: return
        if (!guardar(edicion)) {
            estado.edicion = edicion.copy(error = true)
            return
        }
        estado.edicion = null
        val fila = visibles.indexOfFirst { it.id == edicion.id }
        if (fila < 0) return
        val destino = visibles.getOrNull(fila + filas) ?: return
        empezar(destino, columna ?: edicion.columna)
    }

    fun abrir(producto: ProductoResponse) {
        terminarEdicion()
        onEditarProductoClick(productoViewModel.productos.value.find { it.id == producto.id } ?: producto)
    }

    fun alEscanear(codigo: String) {
        estado.busqueda = busquedaAntes
        estado.edicion = edicionAntes
        terminarEdicion()
        val producto = productos.find { it.codigoBarras?.trim().equals(codigo, ignoreCase = true) }
        when {
            producto != null && esAdmin -> abrir(producto)
            producto != null -> { estado.quitarFiltros(); estado.busqueda = codigo }
            esAdmin -> codigoNuevo = codigo
            else -> avisar("No hay ningún producto con el código $codigo")
        }
    }

    fun alPulsarTecla(tecla: KeyEvent): Boolean {
        val leida = escucha.atender(
            tecla,
            alEmpezar = { busquedaAntes = estado.busqueda; edicionAntes = estado.edicion },
            alLeer = ::alEscanear
        )
        if (leida) return true
        if (tecla.type != KeyEventType.KeyDown) return false
        if (tecla.key == Key.F2) { focoBuscador.requestFocus(); return true }
        val edicion = estado.edicion
        when {
            edicion != null -> when {
                tecla.esIntro || tecla.key == Key.DirectionDown -> mover(1)
                tecla.key == Key.DirectionUp -> mover(-1)
                tecla.key == Key.Escape -> estado.edicion = null
                tecla.key == Key.Tab -> {
                    val enPrecio = edicion.columna == Columna.PRECIO
                    val otra = if (enPrecio) Columna.STOCK else Columna.PRECIO
                    mover(if (tecla.isShiftPressed) (if (enPrecio) 0 else -1) else (if (enPrecio) 1 else 0), otra)
                }
                else -> return false
            }
            enBuscador && tecla.key == Key.Escape -> { estado.busqueda = ""; focoPantalla.requestFocus() }
            // Con un solo resultado, Intro lleva directamente a su precio
            enBuscador && tecla.esIntro -> if (esAdmin) visibles.singleOrNull()?.let { empezar(it, Columna.PRECIO) }
            else -> return false
        }
        return true
    }

    // El lector solo se oye si algo de la pantalla tiene el foco
    val hayDialogo = aEliminar != null || codigoNuevo != null || cambioEnGrupo != null
    LaunchedEffect(pantallaConFoco, hayDialogo, estado.edicion == null) {
        if (!pantallaConFoco && !hayDialogo && estado.edicion == null) focoPantalla.requestFocus()
    }

    val filaEditada = estado.edicion?.id
    LaunchedEffect(filaEditada) {
        val indice = idsVisibles.indexOf(filaEditada ?: return@LaunchedEffect)
        val info = lista.layoutInfo
        val fila = info.visibleItemsInfo.find { it.index == indice }
        val seVe = fila != null && fila.offset >= 0 && fila.offset + fila.size <= info.viewportEndOffset
        if (indice >= 0 && !seVe) lista.scrollToItem((indice - 2).coerceAtLeast(0))
    }

    val filtro = estado.filtro
    LaunchedEffect(filtro) { if (filaEditada != null && filaEditada !in idsVisibles) terminarEdicion() }
    val alSalir by rememberUpdatedState(::terminarEdicion)
    DisposableEffect(Unit) { onDispose { alSalir() } }

    val acciones = AccionesFila(
        abrir = ::abrir,
        eliminar = { aEliminar = it },
        marcar = { p -> estado.seleccion = if (p.id in estado.seleccion) estado.seleccion - p.id else estado.seleccion + p.id },
        cambiarIva = { p, iva -> cambiar(CambioProductosRequest(listOf(p.id), ivaPorcentaje = iva)) },
        empezar = ::empezar,
        escribir = { texto ->
            estado.edicion = estado.edicion?.let { it.copy(texto = texto, error = it.error && texto.text == it.texto.text) }
        },
        siguiente = { mover(1) },
        salir = { id, columna -> if (estado.edicion?.let { it.id == id && it.columna == columna } == true) terminarEdicion() }
    )

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = {
                    IconButton(onClick = onVolverClick) { Icon(Icons.Outlined.ArrowBack, contentDescription = "Volver") }
                },
                title = { Text("Productos") },
                actions = {
                    IconButton(onClick = ::recargar) { Icon(Icons.Outlined.Refresh, contentDescription = "Recargar") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = Modifier
            .focusRequester(focoPantalla)
            .onFocusChanged { pantallaConFoco = it.hasFocus }
            .onPreviewKeyEvent(::alPulsarTecla)
            .focusable()
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val formato = when {
                maxWidth < 600.dp -> Formato.MOVIL
                maxWidth < 1000.dp -> Formato.MEDIO
                else -> Formato.ANCHO
            }
            val movil = formato == Formato.MOVIL
            Column(Modifier.fillMaxSize().padding(horizontal = if (movil) 12.dp else 24.dp)) {
                if (cargando) LinearProgressIndicator(Modifier.fillMaxWidth())
                errorCarga?.let {
                    AvisoCarga(it, onReintentar = ::recargar)
                    Spacer(Modifier.height(8.dp))
                }

                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = estado.busqueda,
                        onValueChange = { estado.busqueda = it },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (estado.busqueda.isNotEmpty()) IconButton(onClick = { estado.busqueda = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Limpiar búsqueda")
                            }
                        },
                        placeholder = {
                            Text(
                                if (movil) "Buscar" else "Buscar por nombre o escanear el código",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f).focusRequester(focoBuscador).onFocusChanged { enBuscador = it.isFocused }
                    )
                    if (esAdmin) {
                        Spacer(Modifier.width(12.dp))
                        Button(
                            onClick = { terminarEdicion(); onCrearProductoClick(null) },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.height(56.dp)
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (movil) "Nuevo" else "Nuevo producto")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Filtros(estado, productos, movil)

                if (productos.isEmpty()) {
                    if (!cargando && errorCarga == null) SinProductos(::recargar)
                    return@Column
                }

                val sinPrecio = productos.count(Aviso.SIN_PRECIO.cumple)
                if (sinPrecio > 0 && esAdmin && estado.aviso == null) AvisoSinPrecio(sinPrecio) {
                    estado.quitarFiltros()
                    estado.aviso = Aviso.SIN_PRECIO
                    estado.filtrar(productos).firstOrNull()?.let { empezar(it, Columna.PRECIO) }
                }

                if (marcados.isNotEmpty()) BarraSeleccion(
                    marcados.size,
                    onCambio = { terminarEdicion(); errorGrupo = null; cambioEnGrupo = it },
                    onQuitar = { estado.seleccion = emptySet() }
                )

                Resumen(visibles, productos.size, marcados.size, esAdmin) { todos ->
                    estado.seleccion = if (todos) idsVisibles.toSet() else emptySet()
                }

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f).padding(bottom = 12.dp)
                ) {
                    Column {
                        if (!movil) {
                            CabeceraTabla(estado, formato, esAdmin)
                            HorizontalDivider()
                        }
                        if (visibles.isEmpty()) NadaCoincide(estado::quitarFiltros)
                        LazyColumn(state = lista) {
                            items(visibles, key = { it.id }) { producto ->
                                FilaProducto(
                                    producto, formato, esAdmin,
                                    marcado = producto.id in estado.seleccion,
                                    edicion = estado.edicion?.takeIf { it.id == producto.id },
                                    acciones = acciones
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------- Diálogos ----------

    cambioEnGrupo?.let { cambio ->
        DialogoCambioEnGrupo(
            cambio, marcados,
            categorias.map { Opcion(it.id, it.nombre) },
            proveedores.map { Opcion(it.id, it.nombre) },
            guardandoGrupo, errorGrupo,
            onAplicar = { peticion ->
                val tk = token ?: return@DialogoCambioEnGrupo
                guardandoGrupo = true
                errorGrupo = null
                productoViewModel.cambiar(
                    peticion, tk,
                    onSuccess = {
                        scope.launch {
                            guardandoGrupo = false
                            cambioEnGrupo = null
                            estado.seleccion = emptySet()
                            avisar(if (peticion.ids.size == 1) "1 producto cambiado" else "${peticion.ids.size} productos cambiados")
                        }
                    },
                    onError = { scope.launch { guardandoGrupo = false; errorGrupo = it } }
                )
            },
            onCerrar = { cambioEnGrupo = null }
        )
    }

    codigoNuevo?.let { codigo ->
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = { codigoNuevo = null },
            title = { Text("Este código no está en la tienda") },
            text = { Text("No hay ningún producto con el código $codigo. ¿Quieres crearlo ahora?") },
            confirmButton = {
                Button(onClick = { codigoNuevo = null; onCrearProductoClick(codigo) }) { Text("Crear producto") }
            },
            dismissButton = { OutlinedButton(onClick = { codigoNuevo = null }) { Text("Cancelar") } }
        )
    }

    aEliminar?.let { producto ->
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = { aEliminar = null },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
            title = { Text("Eliminar producto") },
            text = { Text("¿Seguro que quieres eliminar \"${producto.nombre}\"?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        aEliminar = null
                        if (token != null) productoViewModel.eliminarProducto(
                            producto.id, token,
                            onSuccess = { avisar("Producto \"${producto.nombre}\" eliminado") },
                            onError = ::avisar
                        )
                    }
                ) { Text("Eliminar") }
            },
            dismissButton = { OutlinedButton(onClick = { aEliminar = null }) { Text("Cancelar") } }
        )
    }
}

/** Avisos (solo los que tienen algún producto), categoría, proveedor y orden, en una sola línea. */
@Composable
private fun Filtros(estado: EstadoProductos, productos: List<ProductoResponse>, movil: Boolean) {
    val categorias = remember(productos) { productos.map { it.categoria.nombre }.distinct().sortedBy { it.simplificado() } }
    val proveedores = remember(productos) { productos.map { it.proveedor.nombre }.distinct().sortedBy { it.simplificado() } }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Aviso.entries.forEach { aviso ->
            val cuantos = productos.count(aviso.cumple)
            val elegido = estado.aviso == aviso
            if (cuantos > 0 || elegido) FilterChip(
                selected = elegido,
                onClick = { estado.aviso = if (elegido) null else aviso },
                label = { Text("${aviso.titulo}  $cuantos") }
            )
        }
        FiltroDesplegable("Categoría", categorias, estado.categoria) { estado.categoria = it }
        FiltroDesplegable("Proveedor", proveedores, estado.proveedor) { estado.proveedor = it }
        if (movil) MenuOrden(estado)
        if (estado.hayFiltros) TextButton(onClick = estado::quitarFiltros) { Text("Quitar filtros") }
    }
}

@Composable
private fun FiltroDesplegable(titulo: String, opciones: List<String>, elegida: String?, onElegir: (String?) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = elegida != null,
            onClick = { abierto = true },
            label = { Text(elegida ?: titulo, maxLines = 1) },
            trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) }
        )
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            DropdownMenuItem(text = { Text("Todos") }, onClick = { onElegir(null); abierto = false })
            opciones.forEach { opcion ->
                DropdownMenuItem(text = { Text(opcion) }, onClick = { onElegir(opcion); abierto = false })
            }
        }
    }
}

@Composable
private fun MenuOrden(estado: EstadoProductos) {
    var abierto by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = { abierto = true },
            label = { Text("Ordenar: ${estado.orden.titulo.lowercase()}") },
            trailingIcon = {
                Icon(
                    if (estado.ascendente) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        )
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            Orden.entries.forEach { orden ->
                DropdownMenuItem(text = { Text(orden.titulo) }, onClick = { estado.ordenarPor(orden); abierto = false })
            }
        }
    }
}

@Composable
private fun AvisoSinPrecio(cuantos: Int, onCompletar: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (cuantos == 1) "Hay 1 producto sin precio: si se vende, se cobra a 0 €."
                else "Hay $cuantos productos sin precio: si se venden, se cobran a 0 €.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = 10.dp)
            )
            TextButton(onClick = onCompletar) { Text("Poner precios") }
        }
    }
}

@Composable
private fun Resumen(
    visibles: List<ProductoResponse>,
    total: Int,
    marcados: Int,
    editable: Boolean,
    onMarcarTodos: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
        if (editable && visibles.isNotEmpty()) TriStateCheckbox(
            state = when (marcados) {
                0 -> ToggleableState.Off
                visibles.size -> ToggleableState.On
                else -> ToggleableState.Indeterminate
            },
            onClick = { onMarcarTodos(marcados != visibles.size) },
            modifier = Modifier.width(40.dp).semantics { contentDescription = "Marcar todos" }
        )
        val valor = CalculoVenta.aEuros(visibles.sumOf { CalculoVenta.aCentimos(it.precio) * it.stock.coerceAtLeast(0) })
        Text(
            (if (visibles.size == total) cuantos(total) else "${visibles.size} de ${cuantos(total)}") +
                " · Valor en venta ${money(valor)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NadaCoincide(onQuitarFiltros: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Ningún producto coincide", style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onQuitarFiltros) { Text("Ver todos los productos") }
    }
}

@Composable
private fun SinProductos(onRecargar: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No hay productos para mostrar", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        FilledTonalButton(onClick = onRecargar) { Text("Recargar") }
    }
}
