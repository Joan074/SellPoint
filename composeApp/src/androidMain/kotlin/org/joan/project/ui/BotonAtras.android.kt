package org.joan.project.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

@Composable
actual fun BotonAtras(activo: Boolean, alPulsar: () -> Unit) = BackHandler(activo, alPulsar)
