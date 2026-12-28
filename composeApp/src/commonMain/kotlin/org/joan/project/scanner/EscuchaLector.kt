package org.joan.project.scanner

import androidx.compose.ui.input.key.*

/** Atiende al lector de códigos en una pantalla con campos de texto. */
class EscuchaLector(private val lector: LectorCodigos) {
    private var ignorarSoltarIntro = false

    /**
     * Para llamar desde `onPreviewKeyEvent`. [alEmpezar] avisa antes de cada tecla suelta, que puede ser
     * la primera de un código: es el momento de recordar lo escrito para poder dejarlo como estaba.
     * Devuelve true si la tecla ya está atendida.
     */
    fun atender(tecla: KeyEvent, alEmpezar: () -> Unit, alLeer: (String) -> Unit): Boolean {
        val esIntro = tecla.esIntro
        if (tecla.type == KeyEventType.KeyUp) {
            // Al soltar Intro se pulsaría el botón que tuviera el foco
            return (esIntro && ignorarSoltarIntro).also { if (esIntro) ignorarSoltarIntro = false }
        }
        if (tecla.type != KeyEventType.KeyDown) return false
        if (tecla.isCtrlPressed || tecla.isAltPressed || tecla.isMetaPressed) return false
        if (esIntro) {
            val codigo = lector.terminar(tecla.instanteMs()) ?: return false
            alLeer(codigo)
            ignorarSoltarIntro = true
            return true
        }
        val caracter = tecla.utf16CodePoint.takeIf { it in 33..126 }?.toChar() ?: return false
        if (lector.pulsar(caracter, tecla.instanteMs())) alEmpezar()
        return false
    }
}

val KeyEvent.esIntro: Boolean get() = key == Key.Enter || key == Key.NumPadEnter
