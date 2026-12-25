package org.joan.project.scanner

/**
 * Distingue un lector de códigos de barras de una persona tecleando: el lector escribe como un
 * teclado, pero encadena los caracteres en pocos milisegundos y termina con Intro.
 *
 * Los instantes son los de cada tecla; si no se conocen se usa [ahoraMs].
 */
class LectorCodigos(private val ahoraMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val leido = StringBuilder()
    private var ultima = 0L

    /** Anota un carácter. Devuelve true si empieza una ráfaga y false si continúa la anterior. */
    fun pulsar(caracter: Char, instante: Long? = null): Boolean {
        val ahora = instante ?: ahoraMs()
        val empieza = leido.isEmpty() || ahora - ultima > PAUSA_MAXIMA_MS
        if (empieza) leido.clear()
        leido.append(caracter)
        ultima = ahora
        return empieza
    }

    /** Se ha pulsado Intro: devuelve el código si lo ha escrito un lector, o null. */
    fun terminar(instante: Long? = null): String? {
        val codigo = leido.toString()
        val esLector = codigo.length >= LONGITUD_MINIMA && (instante ?: ahoraMs()) - ultima <= PAUSA_MAXIMA_MS
        leido.clear()
        return codigo.takeIf { esLector }
    }

    private companion object {
        const val PAUSA_MAXIMA_MS = 100L
        const val LONGITUD_MINIMA = 6
    }
}
