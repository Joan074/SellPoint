package org.joan.project.service

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.util.concurrent.CompletableFuture
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.math.roundToInt

actual suspend fun seleccionarImagenBytes(): ByteArray? {
    val future = CompletableFuture<File?>()
    javax.swing.SwingUtilities.invokeLater {
        val chooser = JFileChooser()
        chooser.dialogTitle = "Seleccionar imagen del producto"
        chooser.fileFilter = FileNameExtensionFilter(
            "Imágenes (JPG, PNG, WEBP)", "jpg", "jpeg", "png", "webp"
        )
        val result = chooser.showOpenDialog(null)
        future.complete(if (result == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null)
    }
    val archivo = withContext(Dispatchers.IO) { future.get() } ?: return null
    return withContext(Dispatchers.IO) { archivo.readBytes() }
}

actual fun imagenBitmapDeBytes(bytes: ByteArray): ImageBitmap? =
    runCatching { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

private const val MAX_DIM = 800

// Skia entiende JPG, PNG y WEBP, y endereza las fotos según la orientación que guarda el móvil
actual fun prepararFoto(bytes: ByteArray): ByteArray? = runCatching {
    val original = SkiaImage.makeFromEncoded(bytes)
    val escala = minOf(1f, MAX_DIM.toFloat() / maxOf(original.width, original.height))
    val ancho = (original.width * escala).roundToInt().coerceAtLeast(1)
    val alto = (original.height * escala).roundToInt().coerceAtLeast(1)
    val lienzo = Surface.makeRasterN32Premul(ancho, alto)
    lienzo.canvas.clear(Color.WHITE)
    lienzo.canvas.drawImageRect(
        original, Rect.makeWH(original.width.toFloat(), original.height.toFloat()), Rect.makeWH(ancho.toFloat(), alto.toFloat()),
        FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true
    )
    lienzo.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 80)?.bytes
}.getOrNull()

actual fun cargarImagenLocalBitmap(path: String): ImageBitmap? =
    runCatching {
        java.io.File(path).inputStream().buffered().use {
            androidx.compose.ui.res.loadImageBitmap(it)
        }
    }.getOrNull()

actual fun cargarLogoBitmapDesdeRecursos(): ImageBitmap? =
    runCatching {
        androidx.compose.ui.res.useResource("logo.png") { input ->
            androidx.compose.ui.res.loadImageBitmap(input)
        }
    }.getOrNull()

actual fun seleccionarRutaImagenLogo(): String? {
    val chooser = JFileChooser()
    chooser.dialogTitle = "Seleccionar logo"
    chooser.fileFilter = FileNameExtensionFilter("Imágenes (PNG, JPG)", "png", "jpg", "jpeg")
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile.absolutePath
    } else null
}
