package org.joan.project.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.CambioProductosRequest
import org.joan.project.db.entidades.ProductoRequest
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.service.ProductoService

private const val SIN_DEMO = "Esta función no está disponible en el modo demo."

class ProductoViewModel(private val productoService: ProductoService) {
    private val scope = CoroutineScope(Dispatchers.Default)

    private val _productos = MutableStateFlow<List<ProductoResponse>>(emptyList())
    val productos: StateFlow<List<ProductoResponse>> = _productos

    private val _cargando = MutableStateFlow(false)
    val cargando: StateFlow<Boolean> = _cargando

    /** Fallo de la última carga; la lista anterior se conserva. */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    fun cargarProductos(token: String) {
        if (token == DEMO_TOKEN) {
            _productos.value = PRODUCTOS_DEMO
            _error.value = null
            return
        }
        _cargando.value = true
        scope.launch {
            try {
                _productos.value = productoService.getAllProductos(token)
                _error.value = null
            } catch (e: Exception) {
                _error.value = "No se han podido cargar los productos. ${e.message.orEmpty()}".trim()
            } finally {
                _cargando.value = false
            }
        }
    }

    /** Resta aquí lo vendido sin conexión; al volver, el stock bueno es el del servidor. */
    fun descontarVendido(venta: VentaResponse) {
        val vendido = venta.items.associate { it.productoId to it.cantidad }
        _productos.update { lista -> lista.map { p -> vendido[p.id]?.let { p.copy(stock = p.stock - it) } ?: p } }
    }

    /** Los cambios rápidos se envían de uno en uno y en orden, para que el último escrito sea el que quede. */
    private val cola = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val enCola = MutableStateFlow<Map<Int, Int>>(emptyMap())

    init {
        scope.launch { for (envio in cola) envio() }
    }

    /**
     * Cambia uno o varios productos. Con [alMomento] se ve ya en la lista, sin esperar al servidor;
     * si luego falla, se vuelve a lo que haya guardado.
     */
    fun cambiar(
        cambio: CambioProductosRequest,
        token: String,
        alMomento: Boolean = false,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit
    ) {
        val ids = cambio.ids.toSet()
        val antes = _productos.value.filter { it.id in ids }.associateBy { it.id }
        if (alMomento || token == DEMO_TOKEN) {
            _productos.update { lista ->
                lista.map { if (it.id in ids) cambio.aplicadoA(it, lista) else it }
            }
        }
        if (token == DEMO_TOKEN) return onSuccess()

        enCola.update { it + ids.associateWith { id -> (it[id] ?: 0) + 1 } }
        cola.trySend {
            val resultado = runCatching { productoService.cambiar(token, cambio).associateBy { it.id } }
            enCola.update { it + ids.associateWith { id -> (it[id] ?: 1) - 1 } }
            resultado
                .onSuccess { nuevos ->
                    // Si hay otro cambio esperando, su respuesta traerá el dato definitivo
                    val listos = nuevos.filterKeys { (enCola.value[it] ?: 0) == 0 }
                    _productos.update { lista -> lista.map { listos[it.id] ?: it } }
                    onSuccess()
                }
                .onFailure { e ->
                    // Puede haberse guardado aunque no llegara la respuesta: manda lo que diga el servidor
                    val reales = runCatching { productoService.getAllProductos(token) }.getOrNull()
                    if (reales != null) _productos.value = reales
                    else _productos.update { lista -> lista.map { antes[it.id] ?: it } }
                    onError(e.message ?: "No se ha podido guardar el cambio")
                }
        }
    }

    fun crearProducto(request: ProductoRequest, token: String, onSuccess: (ProductoResponse) -> Unit, onError: (String) -> Unit) {
        if (token == DEMO_TOKEN) return onError(SIN_DEMO)
        scope.launch {
            try {
                val creado = productoService.crearProducto(token, request)
                _productos.update { it + creado }
                onSuccess(creado)
            } catch (e: Exception) {
                onError(e.message ?: "Error al crear el producto")
            }
        }
    }

    fun actualizarProducto(
        id: Int,
        request: ProductoRequest,
        token: String,
        onSuccess: (ProductoResponse) -> Unit,
        onError: (String) -> Unit
    ) {
        if (token == DEMO_TOKEN) return onError(SIN_DEMO)
        scope.launch {
            try {
                val actualizado = productoService.actualizarProducto(id, token, request)
                _productos.update { lista -> lista.map { if (it.id == id) actualizado else it } }
                onSuccess(actualizado)
            } catch (e: Exception) {
                onError(e.message ?: "Error al actualizar el producto")
            }
        }
    }

    /** Pone la foto [jpeg], o quita la que haya si es null. */
    suspend fun cambiarFoto(id: Int, jpeg: ByteArray?, token: String) {
        val actualizado = if (jpeg == null) productoService.quitarFoto(id, token) else productoService.ponerFoto(id, token, jpeg)
        _productos.update { lista -> lista.map { if (it.id == id) actualizado else it } }
    }

    fun eliminarProducto(
        id: Int,
        token: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (token == DEMO_TOKEN) return onError(SIN_DEMO)
        scope.launch {
            try {
                productoService.eliminarProducto(id, token)
                _productos.update { lista -> lista.filterNot { it.id == id } }
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Error al eliminar el producto")
            }
        }
    }
}

/** El mismo cálculo que hace el servidor, para enseñar el resultado sin esperarlo. */
private fun CambioProductosRequest.aplicadoA(p: ProductoResponse, lista: List<ProductoResponse>): ProductoResponse {
    val base = precio ?: p.precio
    return p.copy(
        precio = variacionPrecio?.let { CalculoVenta.precioConVariacion(base, it) } ?: base,
        stock = p.stock + (sumarStock ?: 0),
        ivaPorcentaje = ivaPorcentaje ?: p.ivaPorcentaje,
        categoria = lista.find { it.categoria.id == categoriaId }?.categoria ?: p.categoria,
        proveedor = lista.find { it.proveedor.id == proveedorId }?.proveedor ?: p.proveedor
    )
}
