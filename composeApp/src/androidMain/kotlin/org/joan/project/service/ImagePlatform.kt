package org.joan.project.service

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.koin.core.context.GlobalContext
import java.io.ByteArrayOutputStream

actual suspend fun seleccionarImagenBytes(): ByteArray? {
    val uri = ImagePickerRegistry.launch("image/*").await() ?: return null
    val ctx = GlobalContext.get().get<android.app.Application>()
    return ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
}

actual fun imagenBitmapDeBytes(bytes: ByteArray): ImageBitmap? =
    runCatching {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()

private const val MAX_DIM = 800

actual fun prepararFoto(bytes: ByteArray): ByteArray? = runCatching {
    // Primero solo las medidas: una foto del móvil entera en memoria puede no caber
    val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medidas)
    var reduccion = 1
    while (maxOf(medidas.outWidth, medidas.outHeight) / (reduccion * 2) >= MAX_DIM) reduccion *= 2
    val original = BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = reduccion }
    ) ?: return@runCatching null

    val escala = minOf(1f, MAX_DIM.toFloat() / maxOf(original.width, original.height))
    val matriz = Matrix().apply { setScale(escala, escala); enderezar(bytes) }
    val derecha = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matriz, true)
    // Sobre blanco: el JPG no tiene transparencia y la dejaría en negro
    val final = Bitmap.createBitmap(derecha.width, derecha.height, Bitmap.Config.ARGB_8888)
    Canvas(final).apply { drawColor(Color.WHITE); drawBitmap(derecha, 0f, 0f, null) }
    ByteArrayOutputStream().also { final.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
}.getOrNull()

/** El móvil guarda la foto tumbada y apunta aparte cómo hay que girarla. */
private fun Matrix.enderezar(bytes: ByteArray) {
    val orientacion = runCatching {
        ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    when (orientacion) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(-90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
    }
}

// Logo selection requires async activity result — not supported as a sync call on Android.
actual fun seleccionarRutaImagenLogo(): String? = null

actual fun cargarImagenLocalBitmap(path: String): ImageBitmap? =
    runCatching {
        if (path.startsWith("content://")) {
            val ctx = GlobalContext.get().get<android.app.Application>()
            ctx.contentResolver.openInputStream(Uri.parse(path))?.use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        } else {
            BitmapFactory.decodeFile(path)?.asImageBitmap()
        }
    }.getOrNull()

// No logo asset bundled in the Android target.
actual fun cargarLogoBitmapDesdeRecursos(): ImageBitmap? = null
