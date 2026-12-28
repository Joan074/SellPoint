package org.joan.project.visual

import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.pantallas.reportes.Informe

actual val pdfDisponible: Boolean = false

actual fun seleccionarRutaPdf(): String? = null

internal actual fun generarPdfReporte(rutaArchivo: String, negocio: String, informe: Informe) = Unit

internal actual fun generarPdfVentas(rutaArchivo: String, negocio: String, fechas: String, ventas: List<VentaResponse>) = Unit

internal actual fun generarPdfCierre(rutaArchivo: String, negocio: String, cierre: CierreCajaResponse) = Unit

internal actual fun generarPdfCierres(rutaArchivo: String, negocio: String, mes: String, cierres: List<CierreCajaResponse>) = Unit
