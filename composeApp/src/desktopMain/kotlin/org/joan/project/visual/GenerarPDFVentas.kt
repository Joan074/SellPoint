package org.joan.project.visual

import com.lowagie.text.Document
import com.lowagie.text.Element
import com.lowagie.text.Font
import com.lowagie.text.PageSize
import com.lowagie.text.Paragraph
import com.lowagie.text.Phrase
import com.lowagie.text.Rectangle
import com.lowagie.text.pdf.ColumnText
import com.lowagie.text.pdf.PdfPCell
import com.lowagie.text.pdf.PdfPTable
import com.lowagie.text.pdf.PdfPageEventHelper
import com.lowagie.text.pdf.PdfWriter
import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.pantallas.caja.*
import org.joan.project.pantallas.cobrar.money
import org.joan.project.pantallas.reportes.*
import java.awt.Color
import java.io.FileOutputStream
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

actual val pdfDisponible: Boolean = true

actual fun seleccionarRutaPdf(): String? {
    val chooser = JFileChooser()
    chooser.dialogTitle = "Guardar PDF como"
    chooser.fileFilter = FileNameExtensionFilter("Archivos PDF", "pdf")
    val result = chooser.showSaveDialog(null)
    return if (result == JFileChooser.APPROVE_OPTION) {
        var path = chooser.selectedFile.absolutePath
        if (!path.endsWith(".pdf", ignoreCase = true)) path += ".pdf"
        path
    } else null
}

private val VERDE = Color(0, 137, 123)
private val GRIS = Color(90, 96, 104)
private val LINEA = Color(222, 226, 230)
private val NORMAL = Font(Font.HELVETICA, 10f, Font.NORMAL, Color.BLACK)
private val NEGRITA = Font(Font.HELVETICA, 10f, Font.BOLD, Color.BLACK)
private val SUAVE = Font(Font.HELVETICA, 9f, Font.NORMAL, GRIS)

/** Una hoja A4 con el nombre del negocio y el número de página al pie. */
private fun crearPdf(ruta: String, negocio: String, contenido: Document.() -> Unit) = FileOutputStream(ruta).use { salida ->
    val documento = Document(PageSize.A4, 40f, 40f, 40f, 50f)
    PdfWriter.getInstance(documento, salida).pageEvent = object : PdfPageEventHelper() {
        override fun onEndPage(writer: PdfWriter, document: Document) = ColumnText.showTextAligned(
            writer.directContent, Element.ALIGN_CENTER, Phrase("$negocio. Página ${writer.pageNumber}", SUAVE),
            document.pageSize.width / 2, 28f, 0f
        )
    }
    documento.open()
    documento.add(Paragraph(negocio, SUAVE))
    documento.contenido()
    documento.close()
}

private fun Document.titulo(texto: String) = add(Paragraph(texto, Font(Font.HELVETICA, 20f, Font.BOLD, Color.BLACK)))
private fun Document.cifra(texto: String) =
    add(Paragraph(texto, Font(Font.HELVETICA, 26f, Font.BOLD, Color.BLACK)).apply { spacingBefore = 14f; leading = 30f })

private fun parejas(filas: List<Pair<String, String>>) =
    tabla(listOf("Concepto", "Importe"), filas.map { it.toList() }, floatArrayOf(2f, 1f))

internal actual fun generarPdfCierre(rutaArchivo: String, negocio: String, cierre: CierreCajaResponse) = crearPdf(rutaArchivo, negocio) {
    val r = cierre.resumen
    titulo("Cierre de caja")
    add(Paragraph("Del ${fechaHora(r.desde)} al ${fechaHora(r.hasta)} de ${cierre.dia.year}. Cerrada por ${cierre.empleado}.", SUAVE))
    cifra(textoDiferencia(cierre.diferencia))
    cierre.nota?.let { add(Paragraph("Nota: $it", NORMAL)) }
    seccion("El cajón")
    add(parejas(cuentas(cierre)))
    seccion("Todo lo cobrado (${plural(r.numeroVentas, "venta", "ventas")})")
    add(parejas(cobros(r)))
    if (r.movimientos.isNotEmpty()) {
        seccion("Entradas y salidas")
        add(tabla(
            listOf("Fecha", "Motivo", "Empleado", "Importe"),
            r.movimientos.map { listOf(fechaHora(it.fecha), it.motivo, it.empleado, money(if (it.entrada) it.importe else -it.importe)) },
            floatArrayOf(1f, 2.4f, 1.3f, 1f), textos = 3
        ))
    }
}

internal actual fun generarPdfCierres(rutaArchivo: String, negocio: String, mes: String, cierres: List<CierreCajaResponse>) = crearPdf(rutaArchivo, negocio) {
    val balance = BalanceCierres(cierres)
    titulo("Cierres de caja: $mes")
    cifra(if (balance.descuadre == 0.0) "Sin descuadre" else textoDiferencia(balance.descuadre))
    seccion("Balance del mes")
    add(parejas(listOf(
        "Total que ha sobrado" to money(balance.sobras), "Total que ha faltado" to money(balance.faltas),
        "Cierres que cuadran" to "${balance.cuadrados} de ${cierres.size}"
    )))
    seccion("Cierres")
    add(tabla(
        listOf("Fecha", "Empleado", "Vendido", "Debería haber", "Contado", "Resultado"),
        cierres.sortedBy { it.id }.map {
            listOf(
                fechaHora(it.resumen.hasta), it.empleado, money(it.resumen.total), money(it.efectivoEsperado), money(it.efectivoContado),
                if (it.diferencia == 0.0) "Cuadra" else textoDiferencia(it.diferencia)
            )
        },
        floatArrayOf(1.1f, 1.2f, 1.1f, 1.2f, 1.1f, 1.5f), textos = 2
    ))
}

/** El mismo reporte que se ve en pantalla, listo para imprimir: resumen, clasificaciones y la lista de ventas. */
internal actual fun generarPdfReporte(rutaArchivo: String, negocio: String, informe: Informe, ventas: List<VentaResponse>) {
    val e = informe.actual
    val periodo = informe.periodo
    crearPdf(rutaArchivo, negocio) {
        val documento = this
        documento.titulo("Reporte de ventas: ${periodo.titulo}")
        documento.add(Paragraph(periodo.fechas.replaceFirstChar { it.uppercase() }, SUAVE))
        documento.add(Paragraph(money(e.total), Font(Font.HELVETICA, 34f, Font.BOLD, Color.BLACK)).apply { spacingBefore = 14f; leading = 38f })
        val cambio = informe.cambio { it.total }
        documento.add(Paragraph(
            when {
                cambio == null -> "No hay ventas anteriores con las que comparar."
                cambio == 0 -> "Igual que ${periodo.comparadoCon}."
                else -> "${textoCambio(cambio)} ${if (cambio > 0) "más" else "menos"} que ${periodo.comparadoCon} (${money(informe.previas!!.total)})."
            }, NORMAL
        ))

        documento.seccion("En resumen")
        documento.add(tabla(
            listOf("Ventas", "Gasto medio", "Artículos", "Media por día"),
            listOf(listOf("${e.numVentas}", money(e.ticketMedio), "${e.unidades}", money(e.mediaPorDia))),
            floatArrayOf(1f, 1f, 1f, 1f)
        ))
        documento.seccion("Lo más destacado")
        documento.add(tabla(null, destacados(informe).map { listOf(it.titulo, it.valor, it.detalle) }, floatArrayOf(1.3f, 1.6f, 1.3f)))

        documento.seccion("Cómo han ido las ventas")
        documento.add(barras(informe.tramos.map { Barra(it.largo, it.total, money(it.total), "${it.ventas}") }, "Ventas"))
        documento.seccion("Formas de pago")
        documento.add(barras(e.formasDePago.map { Barra(nombrePago(it.nombre), it.total, money(it.total), "${it.ventas}") }, "Ventas"))
        documento.seccion("Productos que más ingresan")
        documento.add(barras(e.productos.take(20).map { Barra(it.nombre, it.total, money(it.total), "${it.unidades}") }, "Unidades"))
        documento.seccion("Ventas por categoría")
        documento.add(barras(e.categorias.map { Barra(it.nombre, it.total, money(it.total), "${it.unidades}") }, "Unidades"))
        documento.seccion("Ventas por empleado")
        documento.add(barras(e.empleados.map { Barra(it.nombre, it.total, money(it.total), "${it.ventas}") }, "Ventas"))

        documento.seccion("IVA de lo vendido (orientativo)")
        documento.add(tabla(
            listOf("Tipo", "Sin IVA", "IVA"),
            e.iva.map { listOf("${numero(it.porcentaje, if (it.porcentaje % 1.0 == 0.0) 0 else 1)} %", money(it.base), money(it.cuota)) } +
                listOf(listOf("Total", money(e.iva.sumOf { it.base }), money(e.iva.sumOf { it.cuota }))),
            floatArrayOf(1f, 1f, 1f)
        ))
        if (e.sinDesgloseIva > 0) documento.add(Paragraph("Además hay ${money(e.sinDesgloseIva)} de ventas antiguas que no guardaron su tipo de IVA.", SUAVE))
        documento.seccion("Descuentos, devoluciones y anulaciones")
        documento.add(tabla(
            listOf("", "Ventas", "Importe"),
            listOf(
                listOf("Descuentos", "${e.numDescuentos}", money(e.descuentos)),
                listOf("Devoluciones", "${e.numDevoluciones}", money(e.devuelto)),
                listOf("Ventas anuladas", "${e.numAnuladas}", money(e.anulado))
            ),
            floatArrayOf(2f, 1f, 1f)
        ))

        documento.seccion("Lista de ventas")
        documento.add(tabla(
            listOf("Fecha", "Ticket", "Empleado", "Pago", "Total"),
            ventas.filterNot { it.anulada }.sortedBy { it.fecha }.map {
                val hora = "${it.momento.hour}:${"${it.momento.minute}".padStart(2, '0')}"
                listOf("${it.momento.date.corta()}, $hora", it.numeroTicket.orEmpty(), it.empleado.nombre, nombrePago(it.metodoPago), money(it.importeNeto))
            },
            floatArrayOf(1.3f, 1.7f, 1.4f, 1f, 1f), textos = 4
        ))
    }
}

private fun Document.seccion(titulo: String) =
    add(Paragraph(titulo, Font(Font.HELVETICA, 13f, Font.BOLD, Color.BLACK)).apply { spacingBefore = 18f; spacingAfter = 6f })

private fun celda(texto: String, fuente: Font, alineacion: Int) = PdfPCell(Phrase(texto, fuente)).apply {
    border = Rectangle.BOTTOM
    borderColor = LINEA
    horizontalAlignment = alineacion
    verticalAlignment = Element.ALIGN_MIDDLE
    setPadding(5f)
}

/** Las primeras [textos] columnas van a la izquierda y las demás, que son cifras, a la derecha. */
private fun tabla(cabecera: List<String>?, filas: List<List<String>>, anchos: FloatArray, textos: Int = 1) = PdfPTable(anchos.size).apply {
    widthPercentage = 100f
    setWidths(anchos)
    fun lado(i: Int) = if (i < textos || cabecera == null) Element.ALIGN_LEFT else Element.ALIGN_RIGHT
    cabecera?.let {
        headerRows = 1
        it.forEachIndexed { i, texto -> addCell(celda(texto, NEGRITA, lado(i))) }
    }
    filas.forEach { fila -> fila.forEachIndexed { i, texto -> addCell(celda(texto, NORMAL, lado(i))) } }
}

/** Nombre, barra proporcional, cantidad e importe. */
private fun barras(filas: List<Barra>, cantidad: String) = PdfPTable(4).apply {
    widthPercentage = 100f
    setWidths(floatArrayOf(2.4f, 2.6f, 0.9f, 1.1f))
    headerRows = 1
    addCell(celda("", NEGRITA, Element.ALIGN_LEFT))
    addCell(celda("", NEGRITA, Element.ALIGN_LEFT))
    addCell(celda(cantidad, NEGRITA, Element.ALIGN_RIGHT))
    addCell(celda("Total", NEGRITA, Element.ALIGN_RIGHT))
    val maximo = filas.maxOfOrNull { it.valor } ?: 0.0
    filas.forEach { f ->
        addCell(celda(f.nombre, NORMAL, Element.ALIGN_LEFT))
        val parte = if (maximo <= 0) 0f else (f.valor / maximo).toFloat().coerceIn(0f, 1f)
        val barra = PdfPTable(2).apply {
            widthPercentage = 100f
            setWidths(floatArrayOf(maxOf(parte, 0.001f), maxOf(1f - parte, 0.001f)))
            addCell(PdfPCell().apply { border = Rectangle.NO_BORDER; fixedHeight = 7f; if (parte > 0f) backgroundColor = VERDE })
            addCell(PdfPCell().apply { border = Rectangle.NO_BORDER; fixedHeight = 7f })
        }
        addCell(PdfPCell(barra).apply { border = Rectangle.BOTTOM; borderColor = LINEA; setPadding(6f); verticalAlignment = Element.ALIGN_MIDDLE })
        addCell(celda(f.detalle, NORMAL, Element.ALIGN_RIGHT))
        addCell(celda(f.texto, NORMAL, Element.ALIGN_RIGHT))
    }
}
