package org.joan.project

import org.joan.project.scanner.LectorCodigos
import kotlin.test.*

class LectorCodigosTest {
    private var reloj = 0L
    private val lector = LectorCodigos { reloj }

    private fun teclear(texto: String, pausaMs: Long) = texto.forEach { reloj += pausaMs; lector.pulsar(it) }

    @Test
    fun `reconoce una rafaga terminada en Intro`() {
        teclear("8410076470014", 5)
        assertEquals("8410076470014", lector.terminar())
        assertNull(lector.terminar(), "un segundo Intro no repite el código")
    }

    @Test
    fun `una persona tecleando no es un lector`() {
        teclear("8410076470014", 180)
        assertNull(lector.terminar())
    }

    @Test
    fun `lo tecleado antes a mano no se mezcla con el codigo`() {
        teclear("20", 180)
        reloj += 500
        teclear("84100764", 5)
        assertEquals("84100764", lector.terminar())
    }

    @Test
    fun `una cantidad corta escrita deprisa no es un codigo`() {
        teclear("1250", 40)
        assertNull(lector.terminar())
    }
}
