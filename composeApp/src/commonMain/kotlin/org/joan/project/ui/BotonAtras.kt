package org.joan.project.ui

import androidx.compose.runtime.Composable

/** Qué hacer con el botón o el gesto «atrás» del móvil. En el ordenador no existe y no hace nada. */
@Composable
expect fun BotonAtras(activo: Boolean = true, alPulsar: () -> Unit)
