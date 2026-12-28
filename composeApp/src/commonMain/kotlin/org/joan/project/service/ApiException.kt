package org.joan.project.service

/** Error devuelto por la API con el mensaje que ya viene listo para mostrar al usuario. */
class ApiException(
    val estado: Int,
    mensaje: String,
    /** False si no contestó nuestro servidor, sino algo por el camino (el alojamiento, un wifi con portal…). */
    val delServidor: Boolean = true
) : RuntimeException(mensaje)
