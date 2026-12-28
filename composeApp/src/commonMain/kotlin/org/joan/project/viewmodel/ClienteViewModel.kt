package org.joan.project.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.ClienteRequest
import org.joan.project.db.entidades.ClienteResponse
import org.joan.project.service.ClienteService

class ClienteViewModel(private val service: ClienteService) {
    private val scope = CoroutineScope(Dispatchers.Default)

    private val _clientes = MutableStateFlow<List<ClienteResponse>>(emptyList())
    val clientes: StateFlow<List<ClienteResponse>> = _clientes

    private val _cargando = MutableStateFlow(false)
    val cargando: StateFlow<Boolean> = _cargando

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    fun cargarClientes(token: String) {
        if (token == DEMO_TOKEN) {
            _clientes.value = CLIENTES_DEMO
            return
        }
        _cargando.value = true
        _error.value = null
        scope.launch {
            try {
                _clientes.value = service.getAll(token)
            } catch (e: Exception) {
                _error.value = e.message ?: "Error al cargar los clientes"
            } finally {
                _cargando.value = false
            }
        }
    }

    /** Crea el cliente, o lo actualiza si se indica [id]. */
    suspend fun guardar(token: String, id: Int?, request: ClienteRequest) {
        exigirServidor(token)
        val guardado = if (id == null) service.crear(token, request) else service.actualizar(token, id, request)
        _clientes.value = _clientes.value.filterNot { it.id == guardado.id } + guardado
    }

    suspend fun eliminar(token: String, id: Int) {
        exigirServidor(token)
        service.eliminar(token, id)
        _clientes.value = _clientes.value.filterNot { it.id == id }
    }
}
