package org.joan.project.viewmodel

import org.joan.project.db.entidades.EmpleadoRequest
import org.joan.project.db.entidades.EmpleadoResponse
import org.joan.project.service.EmpleadoService

class EmpleadoViewModel(private val service: EmpleadoService) {

    suspend fun listar(token: String): List<EmpleadoResponse> {
        exigirServidor(token)
        return service.getAll(token)
    }

    /** Crea el empleado, o lo actualiza si se indica [id]. Sin contraseña se conserva la que tenga. */
    suspend fun guardar(token: String, id: Int?, request: EmpleadoRequest) {
        exigirServidor(token)
        if (id == null) service.crear(token, request) else service.actualizar(token, id, request)
    }

    suspend fun eliminar(token: String, id: Int) {
        exigirServidor(token)
        service.eliminar(token, id)
    }
}
