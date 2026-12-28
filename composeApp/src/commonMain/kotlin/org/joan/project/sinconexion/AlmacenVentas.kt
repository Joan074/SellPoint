package org.joan.project.sinconexion

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.joan.project.db.entidades.VentaRequest
import org.joan.project.db.entidades.VentaResponse
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.UUID

/** Venta cobrada que el servidor aún no tiene. [rechazo] es el motivo si no la ha querido registrar. */
@Serializable
data class VentaPendiente(val peticion: VentaRequest, val venta: VentaResponse, val rechazo: String? = null)

@Serializable
data class EstadoAparato(
    val clave: String,
    /** Serie de tickets que dio el servidor; null hasta que se conecta por primera vez. */
    val serie: String? = null,
    val ultimoNumero: Int = 0,
    val pendientes: List<VentaPendiente> = emptyList()
)

/**
 * Guarda en disco las ventas por enviar y la numeración de este aparato. Cada cambio relee el archivo con
 * un bloqueo, porque la app puede estar abierta dos veces, y lo sustituye entero, para que un apagón a
 * mitad no lo deje a medias.
 *
 * [tipo] es C en ordenadores y M en móviles. [reemplazar] mueve un archivo encima de otro de una vez.
 */
class AlmacenVentas(private val carpeta: File, val tipo: String, private val reemplazar: (File, File) -> Unit) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val archivo = File(carpeta, "ventas.json")

    fun leer(): EstadoAparato = conBloqueo { cargar() }

    fun cambiar(cambio: (EstadoAparato) -> EstadoAparato): EstadoAparato = conBloqueo {
        val nuevo = cambio(cargar())
        val temporal = File(carpeta, "ventas.tmp")
        FileOutputStream(temporal).use {
            it.write(json.encodeToString(nuevo).toByteArray())
            it.fd.sync()
        }
        reemplazar(temporal, archivo)
        nuevo
    }

    private fun cargar(): EstadoAparato {
        if (!archivo.exists()) return EstadoAparato(UUID.randomUUID().toString())
        val texto = archivo.readText()
        return try {
            json.decodeFromString(texto)
        } catch (e: IllegalArgumentException) {
            // Se aparta sin borrarlo. La clave nueva trae otra serie, así que no se repiten números
            check(archivo.renameTo(File(carpeta, "ventas-ilegible-${System.currentTimeMillis()}.json"))) {
                "No se puede leer el archivo de ventas pendientes"
            }
            EstadoAparato(UUID.randomUUID().toString())
        }
    }

    private fun <T> conBloqueo(bloque: () -> T): T = synchronized(CERROJO) {
        carpeta.mkdirs()
        RandomAccessFile(File(carpeta, "ventas.lock"), "rw").use { fichero ->
            val bloqueo = fichero.channel.lock()
            try { bloque() } finally { bloqueo.release() }
        }
    }

    private companion object { val CERROJO = Any() }
}
