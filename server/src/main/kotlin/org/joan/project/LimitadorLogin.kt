package org.joan.project

import java.util.concurrent.ConcurrentHashMap

/**
 * Frena la prueba masiva de contraseñas: tras [maxFallos] fallos seguidos con un usuario desde la
 * misma dirección, hay que esperar a que pase la ventana. Vive en memoria (una sola instancia).
 */
class LimitadorLogin(
    private val maxFallos: Int = 5,
    private val ventanaMs: Long = 60_000,
    private val ahora: () -> Long = System::currentTimeMillis
) {
    private data class Fallos(val cantidad: Int, val ultimo: Long)

    private val fallos = ConcurrentHashMap<String, Fallos>()

    fun bloqueado(clave: String): Boolean {
        val f = fallos[clave] ?: return false
        return f.cantidad >= maxFallos && ahora() - f.ultimo < ventanaMs
    }

    fun registrarFallo(clave: String) {
        val t = ahora()
        if (fallos.size > 10_000) fallos.values.removeIf { t - it.ultimo >= ventanaMs }
        fallos.compute(clave) { _, previo ->
            if (previo == null || t - previo.ultimo >= ventanaMs) Fallos(1, t)
            else Fallos(previo.cantidad + 1, t)
        }
    }

    fun registrarExito(clave: String) {
        fallos.remove(clave)
    }
}
