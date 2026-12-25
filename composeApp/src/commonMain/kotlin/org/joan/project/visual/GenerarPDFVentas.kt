package org.joan.project.visual

import org.joan.project.db.entidades.VentaResponse
import org.joan.project.pantallas.reportes.Informe

/** Guardar el reporte en PDF solo está hecho para escritorio. */
expect val pdfDisponible: Boolean

internal expect fun generarPdfReporte(rutaArchivo: String, negocio: String, informe: Informe, ventas: List<VentaResponse>)

expect fun seleccionarRutaPdf(): String?
