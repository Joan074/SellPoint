package org.joan.project.db

import io.ktor.server.auth.Principal

const val ROL_ADMIN = "ADMIN"
const val ROL_CAJERO = "CAJERO"

data class EmpleadoPrincipal(
    val id: Int,
    val usuario: String,
    val rol: String
) : Principal {
    val esAdmin: Boolean get() = rol.equals(ROL_ADMIN, ignoreCase = true)
}
