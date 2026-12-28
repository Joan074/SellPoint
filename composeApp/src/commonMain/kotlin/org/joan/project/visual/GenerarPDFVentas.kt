package org.joan.project.visual

import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.pantallas.reportes.Informe

/** Guardar el reporte en PDF solo está hecho para escritorio. */
expect val pdfDisponible: Boolean

internal expect fun generarPdfReporte(rutaArchivo: String, negocio: String, informe: Informe)

/** Todas las ventas de unas fechas, agrupadas por días. */
internal expect fun generarPdfVentas(rutaArchivo: String, negocio: String, fechas: String, ventas: List<VentaResponse>)

internal expect fun generarPdfCierre(rutaArchivo: String, negocio: String, cierre: CierreCajaResponse)

/** Todos los cierres de un mes en una tabla. */
internal expect fun generarPdfCierres(rutaArchivo: String, negocio: String, mes: String, cierres: List<CierreCajaResponse>)

expect fun seleccionarRutaPdf(): String?
