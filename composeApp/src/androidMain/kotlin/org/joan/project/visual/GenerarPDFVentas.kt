package org.joan.project.visual

import org.joan.project.db.entidades.VentaResponse
import org.joan.project.pantallas.reportes.Informe

actual val pdfDisponible: Boolean = false

actual fun seleccionarRutaPdf(): String? = null

internal actual fun generarPdfReporte(rutaArchivo: String, negocio: String, informe: Informe, ventas: List<VentaResponse>) {
    /* PDF export not supported on Android in this version */
}
