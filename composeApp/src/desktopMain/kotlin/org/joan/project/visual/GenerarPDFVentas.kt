package org.joan.project.visual

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color as ColorPantalla
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import com.lowagie.text.Chunk
import com.lowagie.text.Document
import com.lowagie.text.Element
import com.lowagie.text.Font
import com.lowagie.text.Image
import com.lowagie.text.PageSize
import com.lowagie.text.Paragraph
import com.lowagie.text.Phrase
import com.lowagie.text.Rectangle
import com.lowagie.text.pdf.BaseFont
import com.lowagie.text.pdf.ColumnText
import com.lowagie.text.pdf.PdfPCell
import com.lowagie.text.pdf.PdfPCellEvent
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
import kotlin.math.abs
import kotlin.math.ceil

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

private fun ColorPantalla.awt() = Color(toArgb())

// Los mismos colores que la pantalla de Reportes
private val VERDE = COLOR_ACTUAL.awt()
private val GRIS = Color(90, 96, 104)
private val LINEA = Color(222, 226, 230)
private val CARRIL = Color(237, 240, 243)
private val EJE = COLOR_EJE.awt()
private val ROJO = Color(186, 26, 26)
private val LETRA = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, false)
private val LETRA_GRUESA = BaseFont.createFont(BaseFont.HELVETICA_BOLD, BaseFont.WINANSI, false)
private fun fuente(cuerpo: Float, estilo: Int = Font.NORMAL, color: Color = Color.BLACK) =
    Font(if (estilo == Font.BOLD) LETRA_GRUESA else LETRA, cuerpo, Font.NORMAL, color)
private val NORMAL = fuente(10f)
private val NEGRITA = fuente(10f, Font.BOLD)
private val SUAVE = fuente(9f, color = GRIS)
private val CABECERA = fuente(8.5f, Font.BOLD, GRIS)

/** El documento mientras se escribe; sabe cuánto queda de hoja para no dejar un título solo al final. */
private class Hoja(private val documento: Document, val writer: PdfWriter) {
    val ancho get() = documento.right() - documento.left()
    fun add(elemento: Element) { documento.add(elemento) }
    fun asegurar(alto: Float) {
        if (writer.getVerticalPosition(true) - documento.bottom() < alto) documento.newPage()
    }
}

/** Una hoja A4 con el nombre del negocio y el número de página al pie. */
private fun crearPdf(ruta: String, negocio: String, contenido: Hoja.() -> Unit) = FileOutputStream(ruta).use { salida ->
    val documento = Document(PageSize.A4, 40f, 40f, 40f, 50f)
    val writer = PdfWriter.getInstance(documento, salida)
    writer.pageEvent = object : PdfPageEventHelper() {
        override fun onEndPage(writer: PdfWriter, document: Document) = ColumnText.showTextAligned(
            writer.directContent, Element.ALIGN_CENTER, Phrase("$negocio. Página ${writer.pageNumber}", SUAVE),
            document.pageSize.width / 2, 28f, 0f
        )
    }
    documento.open()
    documento.add(Paragraph(negocio, SUAVE))
    Hoja(documento, writer).contenido()
    documento.close()
}

private fun Hoja.titulo(texto: String) = add(Paragraph(texto, fuente(20f, Font.BOLD)))
private fun Hoja.cifra(texto: String) = add(Paragraph(texto, fuente(26f, Font.BOLD)).apply { spacingBefore = 14f; leading = 30f })

/** Un importe con el símbolo y los céntimos más pequeños, como en pantalla. */
private fun importe(texto: String, cuerpo: Float) = Phrase().apply {
    val menor = fuente(cuerpo * 0.6f, Font.BOLD, GRIS)
    val inicio = if (texto.startsWith("€ ")) 2 else 0
    val coma = texto.indexOf(',').takeIf { it >= 0 } ?: texto.length
    if (inicio > 0) add(Chunk(texto.take(inicio), menor))
    add(Chunk(texto.substring(inicio, coma), fuente(cuerpo, Font.BOLD)))
    if (coma < texto.length) add(Chunk(texto.substring(coma), menor))
}

/** El cambio en una etiqueta verde o roja. Lleva signo en vez de flecha: la letra del PDF no tiene flechas. */
private fun etiqueta(cambio: Int?): Chunk {
    val color = when { cambio == null || cambio == 0 -> GRIS; cambio > 0 -> COLOR_SUBE.awt(); else -> ROJO }
    val texto = when {
        cambio == null -> "Sin datos antes"
        cambio == 0 -> "Igual"
        abs(cambio) > 999 -> textoCambio(cambio)
        else -> "${if (cambio > 0) "+" else "-"}${textoCambio(cambio)}"
    }
    fun claro(tono: Int) = 255 - (255 - tono) / 10
    return Chunk(texto, fuente(9f, Font.BOLD, color)).setBackground(Color(claro(color.red), claro(color.green), claro(color.blue)), 4f, 2.5f, 4f, 3.5f)
}

/** Dibuja el icono de la pantalla, a tamaño de sobra para que imprima nítido. */
private fun dibujo(icono: ImageVector, color: ColorPantalla, lado: Float): Image {
    val pixeles = 144
    val mapa = ImageBitmap(pixeles, pixeles)
    val lienzo = Canvas(mapa)
    lienzo.scale(pixeles / icono.viewportWidth, pixeles / icono.viewportHeight)
    val pintura = Paint().apply { this.color = color; isAntiAlias = true }
    fun pintar(grupo: VectorGroup): Unit = grupo.forEach { nodo ->
        when (nodo) {
            is VectorGroup -> pintar(nodo)
            is VectorPath -> lienzo.drawPath(PathParser().addPathNodes(nodo.pathData).toPath().apply { fillType = nodo.pathFillType }, pintura)
        }
    }
    pintar(icono.root)
    return Image.getInstance(mapa.toAwtImage(), null).apply { scaleAbsolute(lado, lado) }
}

/** Rellena la celda con las esquinas redondeadas; con [borde] dibuja solo el contorno. */
private fun redondeada(color: Color, radio: Float, borde: Boolean = false) = PdfPCellEvent { _, r, capas ->
    capas[PdfPTable.BACKGROUNDCANVAS].apply {
        saveState()
        roundRectangle(r.left, r.bottom, r.width, r.height, radio)
        if (borde) { setColorStroke(color); setLineWidth(0.8f); stroke() } else { setColorFill(color); fill() }
        restoreState()
    }
}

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

/** El mismo reporte que se ve en pantalla, listo para imprimir. La lista de ventas va aparte: un año serían cientos de hojas. */
internal actual fun generarPdfReporte(rutaArchivo: String, negocio: String, informe: Informe) = crearPdf(rutaArchivo, negocio) {
    val e = informe.actual
    val periodo = informe.periodo
    titulo("Reporte de ventas: ${periodo.titulo}")
    add(Paragraph(periodo.fechas.replaceFirstChar { it.uppercase() }, SUAVE))
    add(portada(informe))
    add(fichas(informe))

    seccion("Cómo han ido las ventas", Icons.Default.BarChart, Tono.DINERO, "Euros vendidos ${if (informe.cadaCuanto == "hora") "en " else ""}cada ${informe.cadaCuanto}", 230f)
    add(grafico(informe))
    val conAntes = informe.hayComparacion
    add(tabla(
        listOf("Cuándo", "Ventas", "Total") + if (conAntes) listOf(periodo.nombreAnterior) else emptyList(),
        informe.tramos.filter { it.total > 0 || conAntes && (it.anterior ?: 0.0) > 0 }.map { t ->
            listOf(t.largo, entero(t.ventas), money(t.total)) + if (conAntes) listOf(t.anterior?.let(::money).orEmpty()) else emptyList()
        },
        if (conAntes) floatArrayOf(2f, 0.8f, 1f, 1.1f) else floatArrayOf(2f, 0.8f, 1f)
    ).apply { setSpacingBefore(10f) })

    seccion("Lo más destacado", Icons.Default.Star, tabla = destacadosPdf(destacados(informe)))
    seccion("Cómo te han pagado", Icons.Default.Payments, Tono.DINERO, tabla = barras(
        e.formasDePago.map { Barra(nombrePago(it.nombre), it.total, money(it.total), entero(it.ventas)) }, "Ventas",
        colores = e.formasDePago.map { colorPago(it.nombre) }, iconos = e.formasDePago.map { iconoPago(it.nombre) }
    ))
    seccion("Productos que más ingresan", Icons.Default.EmojiEvents, Tono.DINERO, tabla = barras(
        e.productos.take(20).map { Barra(it.nombre, it.total, money(it.total), entero(it.unidades)) }, "Unidades", numerada = true
    ))
    seccion("Ventas por categoría", Icons.Default.Category, Tono.DINERO, tabla = barras(
        e.categorias.map { Barra(it.nombre, it.total, money(it.total), entero(it.unidades)) }, "Unidades"
    ))
    seccion("Ventas por empleado", Icons.Default.Badge, tabla = barras(
        e.empleados.map { Barra(it.nombre.ifBlank { "Sin nombre" }, it.total, money(it.total), entero(it.ventas)) }, "Ventas"
    ))
    seccion("IVA de lo vendido", Icons.Default.Percent, explicacion = "Incluido en los precios. Orientativo: confírmalo con tu gestoría", tabla = tabla(
        listOf("Tipo", "Sin IVA", "IVA"),
        e.iva.map { listOf("${numero(it.porcentaje, if (it.porcentaje % 1.0 == 0.0) 0 else 1)} %", money(it.base), money(it.cuota)) } +
            listOf(listOf("Total", money(e.iva.sumOf { it.base }), money(e.iva.sumOf { it.cuota }))),
        floatArrayOf(1f, 1f, 1f), conTotal = true
    ))
    if (e.sinDesgloseIva > 0) add(Paragraph("Además hay ${money(e.sinDesgloseIva)} de ventas antiguas que no guardaron su tipo de IVA.", SUAVE))
    seccion("Descuentos, devoluciones y anulaciones", Icons.Default.RemoveCircleOutline, Tono.AVISO, "Dinero que no se ha llegado a ingresar", tabla = tabla(
        listOf("", "Ventas", "Importe"),
        listOf(
            listOf("Descuentos", "${e.numDescuentos}", money(e.descuentos)),
            listOf("Devoluciones", "${e.numDevoluciones}", money(e.devuelto)),
            listOf("Ventas anuladas", "${e.numAnuladas}", money(e.anulado))
        ),
        floatArrayOf(2f, 1f, 1f)
    ))
}

internal actual fun generarPdfVentas(rutaArchivo: String, negocio: String, fechas: String, ventas: List<VentaResponse>) = crearPdf(rutaArchivo, negocio) {
    val validas = ventas.filterNot { it.anulada }.sortedBy { it.fecha }
    val anuladas = ventas.size - validas.size
    titulo("Lista de ventas")
    add(Paragraph(fechas.replaceFirstChar { it.uppercase() }, SUAVE))
    add(Paragraph(importe(money(validas.sumOf { it.importeNeto }), 26f)).apply { spacingBefore = 12f; leading = 28f })
    add(Paragraph(
        plural(validas.size, "venta", "ventas") +
            if (anuladas > 0) ". No se ${if (anuladas == 1) "incluye 1 anulada" else "incluyen ${entero(anuladas)} anuladas"}." else ".", SUAVE
    ).apply { spacingAfter = 10f })
    // Una tabla por día: así la memoria no crece con el número de ventas
    val anchos = floatArrayOf(0.7f, 2f, 1.5f, 1f, 1.1f)
    validas.groupBy { it.momento.date }.forEach { (dia, delDia) ->
        asegurar(50f)
        add(PdfPTable(anchos.size).apply {
            widthPercentage = 100f
            setWidths(anchos)
            headerRows = 1
            setSpacingBefore(6f)
            fun titular(texto: String, lado: Int, columnas: Int) = addCell(celda(texto, NEGRITA, lado, 4f).apply { colspan = columnas; borderColor = EJE })
            titular("${dia.larga().replaceFirstChar { it.uppercase() }} de ${dia.year}", Element.ALIGN_LEFT, 3)
            titular(plural(delDia.size, "venta", "ventas"), Element.ALIGN_RIGHT, 1)
            titular(money(delDia.sumOf { it.importeNeto }), Element.ALIGN_RIGHT, 1)
            delDia.forEach { v ->
                val hora = "${v.momento.hour}:${"${v.momento.minute}".padStart(2, '0')}"
                listOf(hora, v.numeroTicket.orEmpty(), v.empleado.nombre, nombrePago(v.metodoPago)).forEach { addCell(celda(it, LISTA, Element.ALIGN_LEFT, 3f)) }
                addCell(celda(money(v.importeNeto), LISTA, Element.ALIGN_RIGHT, 3f))
            }
        })
    }
}

private val LISTA = fuente(9f)

/** Título de un apartado con su icono. Si no cabe junto a su [tabla], o a [alto] puntos de contenido, empieza en otra hoja. */
private fun Hoja.seccion(
    titulo: String, icono: ImageVector? = null, tono: Tono = Tono.NEUTRO, explicacion: String? = null, alto: Float = 90f, tabla: PdfPTable? = null
) {
    val contenido = tabla?.let { it.totalWidth = ancho; it.calculateHeights(true) } ?: alto
    // Una tabla larga puede partirse; una corta va entera con su título
    asegurar((if (contenido > 330f) 150f else contenido) + 60f)
    if (icono == null) add(Paragraph(titulo, fuente(13f, Font.BOLD)).apply { spacingBefore = 18f; spacingAfter = 6f })
    else add(PdfPTable(2).apply {
        widthPercentage = 100f
        setWidths(floatArrayOf(24f, ancho - 24f))
        setSpacingBefore(22f)
        setSpacingAfter(6f)
        addCell(PdfPCell(dibujo(icono, tono.tinta, 13f), false).apply {
            border = Rectangle.NO_BORDER
            fixedHeight = 24f
            horizontalAlignment = Element.ALIGN_CENTER
            verticalAlignment = Element.ALIGN_MIDDLE
            cellEvent = redondeada(tono.fondo.awt(), 5f)
        })
        addCell(PdfPCell().apply {
            border = Rectangle.NO_BORDER
            setPadding(0f)
            paddingLeft = 9f
            if (explicacion == null) paddingBottom = 5f
            verticalAlignment = Element.ALIGN_MIDDLE
            addElement(Paragraph(titulo, fuente(13f, Font.BOLD)).apply { leading = 14f })
            explicacion?.let { addElement(Paragraph(it, SUAVE).apply { leading = 11f }) }
        })
    })
    tabla?.let(::add)
}

private fun sinBorde(configurar: PdfPCell.() -> Unit) = PdfPCell().apply { border = Rectangle.NO_BORDER; setPadding(0f); configurar() }

/** Una barra sobre su carril: [parte] va de 0 a 1. */
private fun barra(parte: Float, color: Color, alto: Float, carril: Color? = CARRIL) = PdfPTable(1).apply {
    widthPercentage = 100f
    addCell(sinBorde {
        fixedHeight = alto
        cellEvent = PdfPCellEvent { _, r, capas ->
            capas[PdfPTable.BACKGROUNDCANVAS].apply {
                saveState()
                carril?.let { setColorFill(it); roundRectangle(r.left, r.bottom, r.width, r.height, alto / 3); fill() }
                val largo = r.width * parte.coerceIn(0f, 1f)
                if (largo > 0f) { setColorFill(color); roundRectangle(r.left, r.bottom, maxOf(largo, 1f), r.height, minOf(alto / 3, largo / 2)); fill() }
                restoreState()
            }
        }
    })
}

/** Lo vendido en grande y, si hay con qué comparar, las dos barras de ahora y antes. */
private fun portada(informe: Informe) = PdfPTable(2).apply {
    widthPercentage = 100f
    setWidths(floatArrayOf(1.15f, 1f))
    setSpacingBefore(12f)
    setSpacingAfter(16f)
    val total = informe.actual.total
    val previas = informe.previas
    val cambio = informe.cambio { it.total }
    val comparable = cambio != null && previas != null
    addCell(sinBorde {
        if (!comparable) colspan = 2
        addElement(Paragraph(importe(money(total), 36f)).apply { leading = 38f })
        addElement(Paragraph().apply {
            leading = 20f
            if (cambio != null) indentationLeft = 4f
            if (cambio == null) add(Chunk("No hay ventas anteriores con las que comparar.", SUAVE))
            else {
                add(etiqueta(cambio))
                add(Chunk("    ${if (cambio > 0) "más que" else if (cambio < 0) "menos que" else "que"} ${informe.periodo.comparadoCon}", SUAVE))
            }
        })
    })
    if (comparable) addCell(sinBorde {
        verticalAlignment = Element.ALIGN_MIDDLE
        val mayor = maxOf(total, previas!!.total)
        listOf(
            Triple(informe.periodo.titulo, total, VERDE), Triple(informe.periodo.nombreAnterior, previas.total, COLOR_ANTERIOR.awt())
        ).forEach { (nombre, valor, color) ->
            addElement(PdfPTable(2).apply {
                widthPercentage = 100f
                setSpacingBefore(4f)
                addCell(sinBorde { phrase = Phrase(nombre, SUAVE); paddingBottom = 4f })
                addCell(sinBorde { phrase = Phrase(money(valor), fuente(9f, Font.BOLD)); horizontalAlignment = Element.ALIGN_RIGHT; paddingBottom = 4f })
            })
            addElement(barra((valor / mayor).toFloat(), color, 8f, carril = null))
        }
    })
}

/** Las cuatro cifras del resumen, cada una en su recuadro. */
private fun fichas(informe: Informe): PdfPTable {
    val e = informe.actual
    class Ficha(val icono: ImageVector, val titulo: String, val valor: String, val cambio: Int?, val detalle: String)
    val datos = listOf(
        Ficha(Icons.Default.Receipt, "Ventas", entero(e.numVentas), informe.cambio { it.numVentas.toDouble() }, "clientes atendidos"),
        Ficha(Icons.Default.ShoppingBasket, "Gasto medio", money(e.ticketMedio), informe.cambio { it.ticketMedio }, "por cada venta"),
        Ficha(Icons.Default.Inventory2, "Artículos", entero(e.unidades), informe.cambio { it.unidades.toDouble() }, "${numero(e.articulosPorVenta)} por venta"),
        if (informe.periodo.rango.dias == 1) Ficha(Icons.Default.EmojiEvents, "Venta más alta", money(e.ventaMayor), informe.cambio { it.ventaMayor }, "en un solo ticket")
        else Ficha(Icons.Default.CalendarMonth, "Media por día", money(e.mediaPorDia), informe.cambio { it.mediaPorDia }, plural(e.diasConVentas, "día con ventas", "días con ventas"))
    )
    return PdfPTable(7).apply {
        widthPercentage = 100f
        setWidths(floatArrayOf(1f, 0.07f, 1f, 0.07f, 1f, 0.07f, 1f))
        datos.forEachIndexed { i, f ->
            if (i > 0) addCell(sinBorde { })
            addCell(sinBorde {
                setPadding(10f)
                cellEvent = redondeada(LINEA, 6f, borde = true)
                addElement(Paragraph().apply {
                    leading = 13f
                    add(Chunk(dibujo(f.icono, Tono.NEUTRO.tinta, 11f), 0f, -2f))
                    add(Chunk("  ${f.titulo}", SUAVE))
                })
                addElement(Paragraph(importe(f.valor, 18f)).apply { leading = 24f })
                addElement(Paragraph(f.detalle, SUAVE).apply { leading = 12f })
                addElement(Paragraph(etiqueta(f.cambio)).apply { leading = 19f; indentationLeft = 4f; spacingAfter = 3f })
            })
        }
    }
}

/** Las columnas de la pantalla: rejilla, media, periodo anterior en gris y la mejor con su importe. */
private fun Hoja.grafico(informe: Informe): Image {
    val alto = 165f
    val ancho = ancho
    val lienzo = writer.directContent.createTemplate(ancho, alto)
    val letra = LETRA
    val gruesa = LETRA_GRUESA
    fun texto(t: String, x: Float, y: Float, lado: Int, fuente: BaseFont = letra, color: Color = GRIS) = lienzo.apply {
        beginText(); setFontAndSize(fuente, 8f); setColorFill(color); showTextAligned(lado, t, x, y, 0f); endText()
    }
    fun linea(y: Float, desde: Float, hasta: Float, color: Color, grosor: Float, trazo: Float) = lienzo.apply {
        saveState()
        setColorStroke(color); setLineWidth(grosor)
        if (trazo > 0) setLineDash(trazo, trazo, 0f)
        moveTo(desde, y); lineTo(hasta, y); stroke()
        restoreState()
    }

    val tramos = informe.tramos
    val comparar = informe.hayComparacion && tramos.any { (it.anterior ?: 0.0) > 0 }
    val marcas = marcasEje(tramos.maxOfOrNull { maxOf(it.total, if (comparar) it.anterior ?: 0.0 else 0.0) } ?: 0.0)
    val nombres = marcas.map { money(it).removeSuffix(",00") }
    val margen = nombres.maxOf { letra.getWidthPoint(it, 8f) } + 8f
    val base = 36f
    val escala = (alto - 14f - base) / marcas.last().toFloat()
    marcas.forEachIndexed { i, marca ->
        val y = base + marca.toFloat() * escala
        if (i == 0) linea(y, margen, ancho, EJE, 0.8f, 0f) else linea(y, margen, ancho, COLOR_GUIA.awt(), 0.6f, 2f)
        texto(nombres[i], margen - 6f, y - 3f, Element.ALIGN_RIGHT)
    }
    if (tramos.isNotEmpty()) {
        val hueco = (ancho - margen) / tramos.size
        val partes = if (comparar) 2 else 1
        val grueso = ((hueco * 0.72f - (partes - 1)) / partes).coerceIn(0.8f, 18f)
        val mejor = tramos.indices.maxByOrNull { tramos[it].total }?.takeIf { tramos[it].total > 0 }
        val cada = ceil((tramos.maxOf { letra.getWidthPoint(it.corto, 8f) } + 5f) / hueco).toInt().coerceAtLeast(1)
        fun columna(x: Float, valor: Double, color: Color) {
            if (valor > 0) lienzo.apply { setColorFill(color); rectangle(x, base, grueso, valor.toFloat() * escala); fill() }
        }
        fun izquierda(i: Int) = margen + hueco * (i + 0.5f) - (grueso * partes + (partes - 1)) / 2
        tramos.forEachIndexed { i, t ->
            if (comparar) columna(izquierda(i), t.anterior ?: 0.0, COLOR_ANTERIOR.awt())
            columna(izquierda(i) + if (comparar) grueso + 1f else 0f, t.total, if (i == mejor) COLOR_MEJOR.awt() else VERDE)
            if (i % cada == 0) texto(t.corto, margen + hueco * (i + 0.5f), base - 11f, Element.ALIGN_CENTER)
        }
        informe.media?.let { linea(base + it.valor.toFloat() * escala, margen, ancho, COLOR_MEDIA.awt(), 1f, 4f) }
        mejor?.let { i ->
            val rotulo = money(tramos[i].total)
            val medio = gruesa.getWidthPoint(rotulo, 8f) / 2
            val x = (izquierda(i) + (if (comparar) grueso + 1f else 0f) + grueso / 2).coerceIn(margen + medio + 2f, ancho - medio - 2f)
            val y = base + tramos[i].total.toFloat() * escala + 4f
            lienzo.apply { setColorFill(Color.WHITE); rectangle(x - medio - 2f, y - 2f, medio * 2 + 4f, 10f); fill() }
            texto(rotulo, x, y, Element.ALIGN_CENTER, gruesa, COLOR_MEDIA.awt())
        }
    }
    // Leyenda
    var x = margen
    fun leyenda(nombre: String, color: Color?) {
        if (color == null) linea(8f, x, x + 16f, COLOR_MEDIA.awt(), 1f, 3f)
        else lienzo.apply { setColorFill(color); rectangle(x, 4.5f, 8f, 8f); fill() }
        x += if (color == null) 20f else 12f
        texto(nombre, x, 5.5f, Element.ALIGN_LEFT)
        x += letra.getWidthPoint(nombre, 8f) + 16f
    }
    if (comparar) { leyenda(informe.periodo.nombreAnterior, COLOR_ANTERIOR.awt()); leyenda(informe.periodo.titulo, VERDE) }
    informe.media?.let { leyenda("${it.nombre}: ${money(it.valor)}", null) }
    return Image.getInstance(lienzo)
}

private fun celda(texto: String, fuente: Font, alineacion: Int, aire: Float = 5f) = PdfPCell(Phrase(texto, fuente)).apply {
    border = Rectangle.BOTTOM
    borderColor = LINEA
    horizontalAlignment = alineacion
    verticalAlignment = Element.ALIGN_MIDDLE
    setPadding(aire)
}

private fun celdaIcono(icono: ImageVector, color: ColorPantalla) = PdfPCell(dibujo(icono, color, 12f), false).apply {
    border = Rectangle.BOTTOM
    borderColor = LINEA
    setPadding(5f)
    paddingTop = 6.5f
    paddingBottom = 3f
    verticalAlignment = Element.ALIGN_MIDDLE
}

private fun destacadosPdf(datos: List<Dato>) = PdfPTable(4).apply {
    widthPercentage = 100f
    setWidths(floatArrayOf(0.22f, 1.3f, 1.6f, 1.3f))
    datos.forEach {
        addCell(celdaIcono(it.icono, Tono.NEUTRO.tinta))
        addCell(celda(it.titulo, SUAVE, Element.ALIGN_LEFT))
        addCell(celda(it.valor, NEGRITA, Element.ALIGN_LEFT))
        addCell(celda(it.detalle, NORMAL, Element.ALIGN_RIGHT))
    }
}

/** Las primeras [textos] columnas van a la izquierda y las demás, que son cifras, a la derecha. [conTotal] destaca la última fila. */
private fun tabla(cabecera: List<String>, filas: List<List<String>>, anchos: FloatArray, textos: Int = 1, conTotal: Boolean = false) = PdfPTable(anchos.size).apply {
    widthPercentage = 100f
    setWidths(anchos)
    fun lado(i: Int) = if (i < textos) Element.ALIGN_LEFT else Element.ALIGN_RIGHT
    headerRows = 1
    cabecera.forEachIndexed { i, texto -> addCell(celda(texto, CABECERA, lado(i)).apply { borderColor = EJE }) }
    filas.forEachIndexed { n, fila ->
        val total = conTotal && n == filas.lastIndex
        fila.forEachIndexed { i, texto ->
            addCell(celda(texto, if (total) NEGRITA else NORMAL, lado(i)).apply { if (conTotal && n == filas.lastIndex - 1) borderColor = EJE })
        }
    }
}

/** Puesto o icono si los hay, nombre, barra proporcional, cantidad e importe. */
private fun barras(
    filas: List<Barra>, cantidad: String, numerada: Boolean = false, colores: List<ColorPantalla>? = null, iconos: List<ImageVector>? = null
): PdfPTable {
    val primera = numerada || iconos != null
    val anchos = floatArrayOf(2.4f, 2.6f, 0.9f, 1.1f)
    return PdfPTable(if (primera) 5 else 4).apply {
        widthPercentage = 100f
        setWidths(if (primera) floatArrayOf(0.33f) + anchos else anchos)
        headerRows = 1
        listOf("", "", cantidad, "Total").let { if (primera) listOf("") + it else it }
            .forEach { addCell(celda(it, CABECERA, Element.ALIGN_RIGHT).apply { borderColor = EJE }) }
        val maximo = filas.maxOfOrNull { it.valor } ?: 0.0
        filas.forEachIndexed { i, f ->
            if (iconos != null) addCell(celdaIcono(iconos[i], colores?.get(i) ?: COLOR_ACTUAL))
            else if (numerada) addCell(celda("${i + 1}", if (i < 3) fuente(10f, Font.BOLD, COLOR_MEJOR.awt()) else SUAVE, Element.ALIGN_LEFT))
            addCell(celda(f.nombre, NORMAL, Element.ALIGN_LEFT))
            val parte = if (maximo <= 0) 0f else (f.valor / maximo).toFloat()
            addCell(PdfPCell(barra(parte, colores?.get(i)?.awt() ?: VERDE, 6f)).apply {
                border = Rectangle.BOTTOM; borderColor = LINEA; setPadding(6f); paddingTop = 8f; verticalAlignment = Element.ALIGN_MIDDLE
            })
            addCell(celda(f.detalle, NORMAL, Element.ALIGN_RIGHT))
            addCell(celda(f.texto, NEGRITA, Element.ALIGN_RIGHT))
        }
    }
}
