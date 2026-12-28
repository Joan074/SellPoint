package org.joan.project.scanner

import androidx.compose.ui.input.key.KeyEvent

/**
 * Momento en que se pulsó la tecla según el sistema, en milisegundos, o null si no se conoce.
 * No depende de lo que tarde la pantalla en atenderla, así que sirve también en equipos lentos.
 */
expect fun KeyEvent.instanteMs(): Long?
