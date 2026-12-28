package org.joan.project.pantallas

import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.joan.project.db.entidades.*
import org.joan.project.pantallas.cobrar.importeEditable
import org.joan.project.pantallas.productos.*
import org.joan.project.scanner.EscuchaLector
import org.joan.project.scanner.LectorCodigos
import org.joan.project.service.imagenBitmapDeBytes
import org.joan.project.service.prepararFoto
import org.joan.project.service.seleccionarImagenBytes
import org.joan.project.ui.ProductoImagen
import org.joan.project.viewmodel.CategoriaViewModel
import org.joan.project.viewmodel.ProductoViewModel
import org.joan.project.viewmodel.ProveedorViewModel
import org.koin.compose.koinInject

private data class Ficha(
    val nombre: String = "",
    val precio: String = "",
    val stock: String = "",
    val codigo: String = "",
    val iva: Double = CalculoVenta.IVA_POR_DEFECTO,
    val categoria: Opcion? = null,
    val proveedor: Opcion? = null
)

private fun ProductoResponse.aFicha() = Ficha(
    nombre, importeEditable(precio), stock.toString(), codigoBarras.orEmpty(), ivaPorcentaje,
    Opcion(categoria.id, categoria.nombre), Opcion(proveedor.id, proveedor.nombre)
)

/** Lo que se hará con la foto al guardar. */
private sealed interface CambioFoto {
    class Poner(val jpeg: ByteArray, val vista: ImageBitmap) : CambioFoto
    data object Quitar : CambioFoto
}

/** Alta de un producto, o edición si se indica [productoInicial]. */
@Composable
fun PantallaFichaProducto(
    productoInicial: ProductoResponse? = null,
    codigoInicial: String? = null,
    productoViewModel: ProductoViewModel = koinInject(),
    categoriaViewModel: CategoriaViewModel = koinInject(),
    proveedorViewModel: ProveedorViewModel = koinInject(),
    lector: LectorCodigos = remember { LectorCodigos() },
    elegirFoto: suspend () -> ByteArray? = ::seleccionarImagenBytes,
    token: String,
    onGuardado: () -> Unit,
    onVolverClick: () -> Unit
) {
    // Al crear uno pasa a ser el recién creado, para que reintentar la foto no lo cree dos veces
    var producto by remember { mutableStateOf(productoInicial) }
    var ficha by remember { mutableStateOf(producto?.aFicha() ?: Ficha(codigo = codigoInicial.orEmpty())) }
    var foto by remember { mutableStateOf<CambioFoto?>(null) }
    var preparandoFoto by remember { mutableStateOf(false) }

    val productos by productoViewModel.productos.collectAsState()
    val categorias by categoriaViewModel.categorias.collectAsState()
    val cargandoCategorias by categoriaViewModel.cargando.collectAsState()
    val errorCategorias by categoriaViewModel.error.collectAsState()
    val proveedores by proveedorViewModel.proveedores.collectAsState()
    val cargandoProveedores by proveedorViewModel.cargando.collectAsState()
    val errorProveedores by proveedorViewModel.error.collectAsState()

    var nuevaCategoria by remember { mutableStateOf(false) }
    var nuevoProveedor by remember { mutableStateOf(false) }
    var creandoProveedor by remember { mutableStateOf(false) }
    var guardando by remember { mutableStateOf(false) }
    var intentado by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val escucha = remember(lector) { EscuchaLector(lector) }
    val foco = remember { FocusRequester() }
    var conFoco by remember { mutableStateOf(false) }
    var fichaAntes by remember { mutableStateOf(ficha) }

    LaunchedEffect(token) {
        categoriaViewModel.cargarCategorias(token)
        proveedorViewModel.cargarProveedores(token)
    }
    // El lector solo se oye si algo de la pantalla tiene el foco
    val hayDialogo = nuevaCategoria || nuevoProveedor
    LaunchedEffect(conFoco, hayDialogo) { if (!conFoco && !hayDialogo) foco.requestFocus() }

    val precio = leerPrecio(ficha.precio)
    val stock = leerStock(ficha.stock)
    val codigo = ficha.codigo.trim()
    val otroConEseCodigo = productos.find {
        codigo.isNotEmpty() && it.id != producto?.id && it.codigoBarras?.trim().equals(codigo, ignoreCase = true)
    }

    fun guardar() {
        intentado = true
        error = null
        val categoria = ficha.categoria
        val proveedor = ficha.proveedor
        if (guardando || preparandoFoto) return
        if (ficha.nombre.isBlank() || precio == null || stock == null || categoria == null || proveedor == null ||
            otroConEseCodigo != null
        ) {
            error = "Revisa los datos marcados en rojo."
            return
        }
        val peticion = ProductoRequest(
            nombre = ficha.nombre.trim(),
            precio = precio,
            stock = stock,
            codigoBarras = codigo.ifEmpty { null },
            categoriaId = categoria.id,
            proveedorId = proveedor.id,
            ivaPorcentaje = ficha.iva,
            stockAnterior = producto?.stock
        )
        guardando = true
        val alGuardar: (ProductoResponse) -> Unit = { guardado ->
            scope.launch {
                producto = guardado
                ficha = ficha.copy(stock = guardado.stock.toString())
                val fallo = foto?.let { cambio ->
                    runCatching { productoViewModel.cambiarFoto(guardado.id, (cambio as? CambioFoto.Poner)?.jpeg, token) }.exceptionOrNull()
                }
                guardando = false
                if (fallo == null) onGuardado()
                else error = "El producto está guardado, pero la foto no se ha podido cambiar. ${fallo.message.orEmpty()}".trim()
            }
        }
        val alFallar: (String) -> Unit = { scope.launch { guardando = false; error = it } }
        val actual = producto
        if (actual == null) productoViewModel.crearProducto(peticion, token, alGuardar, alFallar)
        else productoViewModel.actualizarProducto(actual.id, peticion, token, alGuardar, alFallar)
    }

    fun elegirImagen() {
        scope.launch {
            val bytes = elegirFoto() ?: return@launch
            preparandoFoto = true
            error = null
            val nueva = withContext(Dispatchers.Default) {
                prepararFoto(bytes)?.let { jpeg -> imagenBitmapDeBytes(jpeg)?.let { CambioFoto.Poner(jpeg, it) } }
            }
            if (nueva != null) foto = nueva else error = "No se puede leer esa imagen. Prueba con una JPG o PNG."
            preparandoFoto = false
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .focusRequester(foco)
            .onFocusChanged { conFoco = it.hasFocus }
            .onPreviewKeyEvent { tecla ->
                escucha.atender(tecla, alEmpezar = { fichaAntes = ficha }, alLeer = { ficha = fichaAntes.copy(codigo = it) })
            }
            .focusable()
    ) {
        val ancho = maxWidth >= 840.dp
        val margen = if (maxWidth < 600.dp) 12.dp else 24.dp
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(margen),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(Modifier.widthIn(max = 1000.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onVolverClick) { Icon(Icons.Outlined.ArrowBack, contentDescription = "Volver") }
                    Text(
                        if (producto == null) "Nuevo producto" else "Editar producto",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }

                val datos: @Composable (Modifier) -> Unit = { modifier ->
                    Bloque(modifier) {
                        Campo(
                            "Nombre", ficha.nombre, { ficha = ficha.copy(nombre = it) },
                            error = "Escribe el nombre".takeIf { intentado && ficha.nombre.isBlank() }
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Campo(
                                "Precio con IVA", ficha.precio, { ficha = ficha.copy(precio = it) },
                                Modifier.weight(1f),
                                error = "Precio no válido".takeIf { precio == null && (intentado || ficha.precio.isNotBlank()) },
                                ayuda = "Se cobrará a 0 €".takeIf { precio == 0.0 },
                                sufijo = "€", teclado = KeyboardType.Decimal
                            )
                            Campo(
                                "Stock", ficha.stock, { ficha = ficha.copy(stock = it) },
                                Modifier.weight(1f),
                                error = "Stock no válido".takeIf { stock == null && (intentado || ficha.stock.isNotBlank()) },
                                sufijo = "uds.", teclado = KeyboardType.Number
                            )
                        }
                        Column {
                            Text("IVA incluido en el precio", style = MaterialTheme.typography.labelLarge)
                            SelectorIva(ficha.iva) { ficha = ficha.copy(iva = it) }
                        }
                        Campo(
                            "Código de barras", ficha.codigo, { ficha = ficha.copy(codigo = it) },
                            error = otroConEseCodigo?.let { "Ya lo tiene \"${it.nombre}\"" },
                            ayuda = "Opcional. Puedes pasarlo con el lector."
                        )
                    }
                }
                val clasificacion: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Bloque {
                            SelectorOpcion(
                                "Categoría", categorias.map { Opcion(it.id, it.nombre) }, ficha.categoria,
                                { ficha = ficha.copy(categoria = it) },
                                cargando = cargandoCategorias,
                                error = errorCategorias ?: "Elige una categoría".takeIf { intentado && ficha.categoria == null }
                            )
                            TextButton(onClick = { nuevaCategoria = true }) { Text("Crear otra categoría") }
                            SelectorOpcion(
                                "Proveedor", proveedores.map { Opcion(it.id, it.nombre) }, ficha.proveedor,
                                { ficha = ficha.copy(proveedor = it) },
                                cargando = cargandoProveedores,
                                error = errorProveedores ?: "Elige un proveedor".takeIf { intentado && ficha.proveedor == null }
                            )
                            TextButton(onClick = { nuevoProveedor = true }) { Text("Crear otro proveedor") }
                        }
                        Bloque {
                            val url = producto?.imagenUrl?.ifBlank { null }
                            Foto(
                                foto, url, ocupada = preparandoFoto || guardando, onElegir = ::elegirImagen,
                                // Si aún no hay ninguna guardada basta con olvidar la elegida
                                onQuitar = { foto = if (url == null) null else CambioFoto.Quitar }
                            )
                        }
                    }
                }

                if (ancho) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    datos(Modifier.weight(1.2f))
                    clasificacion(Modifier.weight(1f))
                } else {
                    datos(Modifier)
                    clasificacion(Modifier)
                }

                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    OutlinedButton(onClick = onVolverClick, enabled = !guardando, modifier = Modifier.height(48.dp)) {
                        Text("Cancelar")
                    }
                    Button(onClick = ::guardar, enabled = !guardando && !preparandoFoto, modifier = Modifier.height(48.dp)) {
                        Text(
                            when {
                                guardando -> "Guardando…"
                                producto == null -> "Crear producto"
                                else -> "Guardar cambios"
                            }
                        )
                    }
                }
            }
        }
    }

    if (nuevaCategoria) DialogNuevaCategoria(
        onDismiss = { nuevaCategoria = false },
        onCrear = { nombre ->
            scope.launch {
                try {
                    val creada = categoriaViewModel.crearCategoria(token, CategoriaRequest(nombre.trim()))
                    ficha = ficha.copy(categoria = Opcion(creada.id, creada.nombre))
                } catch (e: Exception) {
                    error = "No se pudo crear la categoría: ${e.message}"
                }
                nuevaCategoria = false
            }
        }
    )

    if (nuevoProveedor) DialogNuevoProveedor(
        creando = creandoProveedor,
        onDismiss = { nuevoProveedor = false },
        onCrear = { nombre, contacto, email, telefono, direccion ->
            creandoProveedor = true
            scope.launch {
                try {
                    val creado = proveedorViewModel.crearProveedor(
                        token,
                        ProveedorRequest(
                            nombre = nombre.trim(),
                            contactoNombre = contacto.orEmpty().trim(),
                            contactoEmail = email.orEmpty().trim(),
                            contactoTelefono = telefono.orEmpty().trim(),
                            direccion = direccion.orEmpty().trim()
                        )
                    )
                    ficha = ficha.copy(proveedor = Opcion(creado.id, creado.nombre))
                } catch (e: Exception) {
                    error = "No se pudo crear el proveedor: ${e.message}"
                }
                creandoProveedor = false
                nuevoProveedor = false
            }
        }
    )
}

@Composable
private fun Bloque(modifier: Modifier = Modifier, contenido: @Composable ColumnScope.() -> Unit) = Surface(
    shape = MaterialTheme.shapes.medium,
    modifier = modifier.fillMaxWidth()
) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = contenido)
}

@Composable
private fun Campo(
    titulo: String,
    valor: String,
    onValor: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    ayuda: String? = null,
    sufijo: String? = null,
    teclado: KeyboardType = KeyboardType.Text
) = OutlinedTextField(
    value = valor,
    onValueChange = onValor,
    label = { Text(titulo) },
    isError = error != null,
    supportingText = (error ?: ayuda)?.let { { Text(it) } },
    suffix = sufijo?.let { { Text(it) } },
    keyboardOptions = KeyboardOptions(keyboardType = teclado),
    singleLine = true,
    modifier = modifier.fillMaxWidth()
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Foto(cambio: CambioFoto?, url: String?, ocupada: Boolean, onElegir: () -> Unit, onQuitar: () -> Unit) {
    val tamano = Modifier.fillMaxWidth().height(160.dp).clip(MaterialTheme.shapes.small)
    val guardada = url.takeIf { cambio == null }
    when {
        cambio is CambioFoto.Poner -> Image(cambio.vista, "Foto del producto", tamano, contentScale = ContentScale.Fit)
        guardada != null -> ProductoImagen(guardada, "Foto del producto", tamano, ContentScale.Fit)
    }
    val hayFoto = cambio is CambioFoto.Poner || guardada != null
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onElegir, enabled = !ocupada) { Text(if (hayFoto) "Cambiar la foto" else "Añadir una foto") }
        if (hayFoto) TextButton(onClick = onQuitar, enabled = !ocupada) { Text("Quitar la foto") }
    }
    if (cambio != null) Text(
        if (cambio is CambioFoto.Quitar) "La foto se quitará al guardar." else "La foto se subirá al guardar.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun DialogNuevaCategoria(
    onDismiss: () -> Unit,
    onCrear: (String) -> Unit
) {
    var nombre by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nueva categoría") },
        text = {
            OutlinedTextField(
                value = nombre,
                onValueChange = { nombre = it },
                label = { Text("Nombre de la categoría") },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { if (nombre.isNotBlank()) onCrear(nombre) }, enabled = nombre.isNotBlank()) {
                Text("Crear")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun DialogNuevoProveedor(
    creando: Boolean,
    onDismiss: () -> Unit,
    onCrear: (nombre: String, contacto: String?, email: String?, tel: String?, dir: String?) -> Unit
) {
    var nombre by remember { mutableStateOf("") }
    var contacto by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var tel by remember { mutableStateOf("") }
    var dir by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo proveedor") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre*") }, singleLine = true)
                OutlinedTextField(contacto, { contacto = it }, label = { Text("Persona de contacto") }, singleLine = true)
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true)
                OutlinedTextField(tel, { tel = it }, label = { Text("Teléfono") }, singleLine = true)
                OutlinedTextField(dir, { dir = it }, label = { Text("Dirección") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                onClick = { onCrear(nombre, contacto.ifBlank { null }, email.ifBlank { null }, tel.ifBlank { null }, dir.ifBlank { null }) },
                enabled = nombre.isNotBlank() && !creando
            ) {
                if (creando) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text("Crear")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !creando) { Text("Cancelar") }
        }
    )
}
