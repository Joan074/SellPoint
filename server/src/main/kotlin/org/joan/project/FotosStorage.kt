package org.joan.project

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID

class FotosNoDisponiblesException(mensaje: String) : RuntimeException(mensaje)

/**
 * Las fotos de los productos, guardadas en Supabase Storage. Solo el servidor tiene la clave que
 * permite escribir; verlas es público. Sin [clave] todo funciona menos subir y borrar fotos.
 */
class FotosStorage(private val url: String?, private val clave: String?) {
    private val log = LoggerFactory.getLogger(FotosStorage::class.java)
    private val http by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build() }
    private val publica = "$url/storage/v1/object/public/$CARPETA/"

    /** Guarda la foto con un nombre nuevo y devuelve su dirección pública. */
    suspend fun subir(jpeg: ByteArray): String {
        if (url == null || clave == null) {
            throw FotosNoDisponiblesException("El servidor aún no puede guardar fotos: falta configurar SUPABASE_SERVICE_KEY.")
        }
        val nombre = "${UUID.randomUUID()}.jpg"
        val estado = try {
            enviar(nombre) {
                header("Content-Type", "image/jpeg").header("Cache-Control", "max-age=31536000")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(jpeg))
            }
        } catch (e: java.io.IOException) {
            log.error("No se ha podido contactar con Supabase Storage", e)
            0
        }
        if (estado !in 200..299) {
            log.error("Supabase Storage ha rechazado una foto con el estado $estado")
            throw FotosNoDisponiblesException("No se ha podido guardar la foto. Inténtalo otra vez.")
        }
        return publica + nombre
    }

    /** Borra la foto si es de las nuestras. Si falla solo sobra un archivo, así que no se interrumpe nada. */
    suspend fun borrar(direccion: String) {
        val nombre = direccion.removePrefix(publica)
        if (url == null || nombre == direccion || !NOMBRE.matches(nombre)) return
        if (clave == null) return log.warn("Queda una foto sin usar porque falta SUPABASE_SERVICE_KEY: $nombre")
        try {
            val estado = enviar(nombre) { DELETE() }
            if (estado !in 200..299) log.warn("No se ha podido borrar la foto $nombre: estado $estado")
        } catch (e: java.io.IOException) {
            log.warn("No se ha podido borrar la foto $nombre", e)
        }
    }

    private suspend fun enviar(nombre: String, peticion: HttpRequest.Builder.() -> HttpRequest.Builder): Int =
        withContext(Dispatchers.IO) {
            val request = HttpRequest.newBuilder(URI.create("$url/storage/v1/object/$CARPETA/$nombre"))
                .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer $clave").header("apikey", clave).peticion().build()
            http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
        }

    companion object {
        private const val CARPETA = "productos"
        private val NOMBRE = Regex("[A-Za-z0-9_-]+\\.[A-Za-z0-9]+")
        private val PROYECTO = Regex("//db\\.([a-z0-9]+)\\.supabase\\.co|^postgres\\.([a-z0-9]+)$")

        fun cargar(): FotosStorage {
            fun leer(nombre: String) = (System.getenv(nombre) ?: System.getProperty(nombre))?.trim()?.ifEmpty { null }
            // El proyecto ya figura en los datos de conexión, tanto directa como por el pooler
            val proyecto = listOf("DB_URL", "DB_USER").firstNotNullOfOrNull { leer(it)?.let(PROYECTO::find) }
                ?.groupValues?.drop(1)?.first { it.isNotEmpty() }
            val url = leer("SUPABASE_URL")?.trimEnd('/') ?: proyecto?.let { "https://$it.supabase.co" }
            return FotosStorage(url, leer("SUPABASE_SERVICE_KEY"))
        }
    }
}
