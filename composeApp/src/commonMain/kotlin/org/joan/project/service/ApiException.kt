package org.joan.project.service

/** Error devuelto por la API con el mensaje que ya viene listo para mostrar al usuario. */
class ApiException(val estado: Int, mensaje: String) : RuntimeException(mensaje)
