package org.joan.project.scanner

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.KeyEvent

actual fun KeyEvent.instanteMs(): Long? = awtEventOrNull?.`when`
