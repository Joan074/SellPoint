package org.joan.project.service

import androidx.compose.ui.graphics.ImageBitmap

expect suspend fun seleccionarImagenBytes(): ByteArray?
expect fun imagenBitmapDeBytes(bytes: ByteArray): ImageBitmap?
/** La foto derecha, en JPG y con un lado máximo de 800 píxeles; null si no se puede leer. */
expect fun prepararFoto(bytes: ByteArray): ByteArray?
expect fun seleccionarRutaImagenLogo(): String?
expect fun cargarImagenLocalBitmap(path: String): ImageBitmap?
expect fun cargarLogoBitmapDesdeRecursos(): ImageBitmap?
