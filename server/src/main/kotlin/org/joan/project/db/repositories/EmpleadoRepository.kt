package org.joan.project.db.repositories

import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.joan.project.db.*
import org.joan.project.db.DatabaseFactory.dbQuery
import org.joan.project.db.entidades.EmpleadoLoginRequest
import org.joan.project.db.entidades.EmpleadoRequest
import org.joan.project.db.entidades.EmpleadoResponse
import org.joan.project.db.entidades.LONGITUD_MINIMA_CONTRASENA
import org.joan.project.db.seguridad.Password

class EmpleadoRepository {

    suspend fun autenticar(loginRequest: EmpleadoLoginRequest): EmpleadoResponse? = dbQuery {
        Empleados.selectAll().where { Empleados.usuario eq loginRequest.usuario }
            .singleOrNull()
            ?.takeIf { Password.verify(loginRequest.contraseña, it[Empleados.contraseña]) }
            ?.aRespuesta()
    }

    suspend fun getById(id: Int): EmpleadoResponse? = dbQuery {
        Empleados.selectAll().where { Empleados.id eq id }.singleOrNull()?.aRespuesta()
    }

    suspend fun getAll(): List<EmpleadoResponse> = dbQuery {
        Empleados.selectAll().orderBy(Empleados.id).map { it.aRespuesta() }
    }

    suspend fun crearEmpleado(request: EmpleadoRequest): EmpleadoResponse = dbQuery {
        val nuevoRol = validar(request)
        val clave = requireNotNull(request.contraseña) { "La contraseña es obligatoria" }
        validarContrasena(clave)
        comprobarUsuarioLibre(request.usuario, null)

        val id = Empleados.insertAndGetId {
            it[nombre] = request.nombre
            it[usuario] = request.usuario
            it[contraseña] = Password.hash(clave)
            it[rol] = nuevoRol
        }.value
        EmpleadoResponse(id, request.nombre, request.usuario, nuevoRol)
    }

    /** Sin contraseña en la petición se conserva la actual. Al cambiarla se cierran sus sesiones. */
    suspend fun actualizarEmpleado(id: Int, request: EmpleadoRequest): Boolean = dbQuery {
        val nuevoRol = validar(request)
        request.contraseña?.let(::validarContrasena)
        comprobarUsuarioLibre(request.usuario, id)
        if (nuevoRol != ROL_ADMIN) comprobarQuedaOtroAdmin(id)

        val actualizados = Empleados.update({ Empleados.id eq id }) {
            it[nombre] = request.nombre
            it[usuario] = request.usuario
            it[rol] = nuevoRol
            request.contraseña?.let { clave -> it[contraseña] = Password.hash(clave) }
        }
        if (request.contraseña != null) Tokens.deleteWhere { empleadoId eq id }
        actualizados > 0
    }

    suspend fun eliminarEmpleado(id: Int): Boolean = dbQuery {
        comprobarQuedaOtroAdmin(id)
        val tieneActividad = Ventas.selectAll().where { Ventas.empleadoId eq id }.any() ||
            Devoluciones.selectAll().where { Devoluciones.empleadoId eq id }.any() ||
            CierresCaja.selectAll().where { CierresCaja.empleadoId eq id }.any() ||
            MovimientosCaja.selectAll().where { MovimientosCaja.empleadoId eq id }.any()
        if (tieneActividad) {
            throw ConflictoException("El empleado tiene ventas o movimientos de caja registrados; cámbiale la contraseña para retirarle el acceso")
        }
        Tokens.deleteWhere { empleadoId eq id }
        Empleados.deleteWhere { Empleados.id eq id } > 0
    }

    private fun validar(request: EmpleadoRequest): String {
        require(request.nombre.isNotBlank() && request.usuario.isNotBlank()) { "Nombre y usuario son obligatorios" }
        return request.rol.trim().uppercase().also {
            require(it == ROL_ADMIN || it == ROL_CAJERO) { "El rol debe ser $ROL_ADMIN o $ROL_CAJERO" }
        }
    }

    private fun validarContrasena(clave: String) =
        require(clave.length >= LONGITUD_MINIMA_CONTRASENA) {
            "La contraseña debe tener al menos $LONGITUD_MINIMA_CONTRASENA caracteres"
        }

    private fun comprobarUsuarioLibre(usuario: String, idPropio: Int?) {
        val ocupado = Empleados.selectAll().where { Empleados.usuario eq usuario }.any { it[Empleados.id].value != idPropio }
        if (ocupado) throw ConflictoException("El usuario '$usuario' ya está en uso")
    }

    private fun comprobarQuedaOtroAdmin(id: Int) {
        val admins = Empleados.selectAll()
            .filter { it[Empleados.rol].equals(ROL_ADMIN, ignoreCase = true) }
            .map { it[Empleados.id].value }
        if (admins == listOf(id)) throw ConflictoException("Debe quedar al menos un administrador")
    }

    private fun ResultRow.aRespuesta() = EmpleadoResponse(
        id = this[Empleados.id].value,
        nombre = this[Empleados.nombre],
        usuario = this[Empleados.usuario],
        rol = this[Empleados.rol]
    )
}
