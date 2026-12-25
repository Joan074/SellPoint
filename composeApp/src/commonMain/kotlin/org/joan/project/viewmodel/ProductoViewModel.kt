package org.joan.project.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.ProductoRequest
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.service.ProductoService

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

    fun crearProducto(request: ProductoRequest, token: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        scope.launch {
            try {
                val creado = productoService.crearProducto(token, request)
                _productos.value = _productos.value + creado
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Error al crear el producto")
            }
        }
    }

    fun actualizarProducto(
        id: Int,
        request: ProductoRequest,
        token: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        scope.launch {
            try {
                val actualizado = productoService.actualizarProducto(id, token, request)
                _productos.value = _productos.value.map { if (it.id == id) actualizado else it }
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Error al actualizar el producto")
            }
        }
    }

    fun eliminarProducto(
        id: Int,
        token: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        scope.launch {
            try {
                productoService.eliminarProducto(id, token)
                _productos.value = _productos.value.filterNot { it.id == id }
                onSuccess()
            } catch (e: Exception) {
                onError(e.message ?: "Error al eliminar el producto")
            }
        }
    }
}
