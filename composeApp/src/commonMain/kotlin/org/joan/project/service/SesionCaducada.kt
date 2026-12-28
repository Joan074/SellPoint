package org.joan.project.service

/** Une el cliente HTTP, que detecta el 401, con quien gestiona la sesión. Recibe el token rechazado. */
class SesionCaducada {
    var alRechazar: (token: String) -> Unit = {}
}
