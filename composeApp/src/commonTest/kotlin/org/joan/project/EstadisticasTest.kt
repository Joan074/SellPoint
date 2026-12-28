package org.joan.project

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.joan.project.db.entidades.*
import org.joan.project.pantallas.reportes.*
import org.joan.project.viewmodel.porMeses
import kotlin.test.*

class EstadisticasTest {
    // Viernes
    private val ahora = LocalDateTime(2026, 12, 25, 12, 30)
    private var id = 0

    private fun item(producto: Int, precio: Double, cantidad: Int, iva: Double? = 21.0, devueltas: Int = 0) =
        ItemVentaResponse(producto, "", "P$producto", cantidad, precio, 0.0, precio * cantidad,
            ivaPorcentaje = iva, cantidadDevuelta = devueltas)

    private fun venta(
        fecha: String, vararg items: ItemVentaResponse, descuento: Double = 0.0, devuelto: Double = 0.0,
        estado: String = "COMPLETADA", pago: String = "EFECTIVO"
    ) = VentaResponse(
        ++id, null, EmpleadoSimpleResponse(1, "Ana"), fecha, 0.0, 0.0, items.sumOf { it.subtotal } - descuento,
        estado, pago, items.toList(), descuento = descuento, devuelto = devuelto
    )

    @Test
    fun `cada clasificacion suma exactamente el total`() {
        val e = Estadisticas(listOf(
            venta("2026-12-24T10:00", item(1, 1.0, 1), item(2, 1.0, 1, 10.0), item(3, 1.0, 1, 4.0), descuento = 1.0),
            venta("2026-12-24T18:15:00", item(1, 2.35, 4, devueltas = 1), devuelto = 2.35, pago = "TARJETA"),
            venta("2026-12-25T09:00:00.123456", item(2, 50.0, 1), estado = "ANULADA")
        ), mapOf(1 to "Bebidas"))

        assertEquals(9.05, e.total)
        assertEquals(2, e.numVentas)
        assertEquals(6, e.unidades)
        for (grupos in listOf(e.productos, e.categorias, e.formasDePago, e.empleados))
            assertEquals(905L, grupos.sumOf { CalculoVenta.aCentimos(it.total) })
        assertEquals(905L, e.iva.sumOf { CalculoVenta.aCentimos(it.base) + CalculoVenta.aCentimos(it.cuota) })
        assertEquals(905L, e.porHora.sumOf { CalculoVenta.aCentimos(it) })
        assertEquals(setOf("Bebidas", "Sin categoría"), e.categorias.map { it.nombre }.toSet())
        assertEquals(50.0, e.anulado)
        assertEquals(1.0, e.descuentos)
        assertEquals(10..18, e.horario)
    }

    @Test
    fun `lo devuelto entero no cuenta como vendido`() {
        val e = Estadisticas(listOf(venta("2026-12-24T10:00", item(1, 3.0, 2, devueltas = 2), item(2, 1.0, 1), devuelto = 6.0)))
        assertEquals(listOf(2), e.productos.map { it.id })
        assertEquals(1.0, e.productos.single().total)
    }

    @Test
    fun `las ventas sin IVA guardado se separan`() {
        val e = Estadisticas(listOf(venta("2026-12-24T10:00", item(1, 5.0, 1, iva = null)), venta("2026-12-24T11:00", item(1, 1.21, 1))))
        assertEquals(5.0, e.sinDesgloseIva)
        assertEquals(listOf(DesgloseIva(21.0, 1.0, 0.21)), e.iva)
    }

    @Test
    fun `sin ventas todo queda a cero`() {
        val e = Estadisticas(emptyList())
        assertEquals(0.0, e.ticketMedio)
        assertEquals(0.0, e.mediaPorDia)
        assertNull(e.mejorDia)
        assertNull(e.horario)
        val hoy = Periodo.de(TipoPeriodo.DIA, ahora.date, ahora)
        assertTrue(evolucion(hoy, e, e).all { it.total == 0.0 })
    }

    @Test
    fun `la media por dia de la semana ignora los dias cerrados`() {
        val e = Estadisticas(listOf(
            venta("2026-12-11T10:00", item(1, 10.0, 1)), venta("2026-12-25T10:00", item(1, 20.0, 1))
        ))
        assertEquals(15.0, e.mediaPorDiaSemana[4])
        assertNull(e.mediaPorDiaSemana[0])
        assertEquals(15.0, e.mapaSemana[4][10])
        assertEquals(15.0, e.mediaPorDia)
    }

    @Test
    fun `un periodo a medias se compara con el mismo tramo del anterior`() {
        val semana = Periodo.de(TipoPeriodo.SEMANA, ahora.date, ahora)
        assertEquals(Rango(LocalDate(2026, 12, 21), LocalDate(2026, 12, 25)), semana.rango)
        assertEquals(Rango(LocalDate(2026, 12, 14), LocalDate(2026, 12, 18)), semana.anterior)
        assertEquals(LocalDateTime(2026, 12, 18, 12, 30), semana.corteAnterior)
        assertFalse(semana.haySiguiente)

        val pasada = semana.mover(-1)
        assertEquals(7, pasada.rango.dias)
        assertEquals(LocalDate(2026, 12, 13), pasada.corteAnterior?.date)
        assertEquals(23, pasada.corteAnterior?.hour)
        assertTrue(pasada.haySiguiente)
        assertEquals(semana, pasada.mover(1))
    }

    @Test
    fun `los meses y anios de distinta duracion se comparan bien`() {
        val marzo = Periodo.de(TipoPeriodo.MES, LocalDate(2026, 3, 10), ahora)
        assertEquals(Rango(LocalDate(2026, 2, 1), LocalDate(2026, 2, 28)), marzo.anterior)
        // A 31 de marzo, febrero cuenta entero y no se corta a la hora de ahora
        val a31 = Periodo.de(TipoPeriodo.MES, LocalDate(2026, 3, 31), LocalDateTime(2026, 3, 31, 10, 0))
        assertEquals(LocalDate(2026, 2, 28), a31.anterior?.hasta)
        assertEquals(23, a31.corteAnterior?.hour)
        val bisiesto = Periodo.de(TipoPeriodo.ANIO, LocalDate(2028, 2, 29), LocalDateTime(2028, 2, 29, 10, 0))
        assertEquals(Rango(LocalDate(2027, 1, 1), LocalDate(2027, 2, 28)), bisiesto.anterior)
        assertNull(Periodo.entre(LocalDate(2024, 1, 1), LocalDate(2026, 1, 1), ahora).anterior)
    }

    @Test
    fun `la evolucion no pierde ventas sea cual sea el periodo`() {
        val ventas = (1..12).flatMap { mes ->
            listOf(venta("2026-${"$mes".padStart(2, '0')}-01T00:00", item(1, 1.0, 1)), venta("2026-${"$mes".padStart(2, '0')}-24T23:59:59", item(1, 2.0, 1)))
        }
        val periodos = TipoPeriodo.entries.filter { it != TipoPeriodo.FECHAS }.map { Periodo.de(it, LocalDate(2026, 12, 24), ahora) } +
            Periodo.entre(LocalDate(2026, 5, 7), LocalDate(2026, 8, 30), ahora) +
            Periodo.entre(LocalDate(2026, 1, 15), LocalDate(2026, 12, 24), ahora)
        for (p in periodos) {
            val e = Estadisticas(ventas.filter { it.momento.date in p.rango })
            val tramos = evolucion(p, e, null)
            assertEquals(e.total, tramos.sumOf { it.total }, "${p.tipo} ${p.rango}")
            assertTrue(tramos.size <= 62)
        }
        val anio = Periodo.de(TipoPeriodo.ANIO, ahora.date, ahora)
        assertEquals(List(12) { 3.0 }, evolucion(anio, Estadisticas(ventas), Estadisticas(emptyList())).map { it.total })
    }

    @Test
    fun `las consultas por meses cubren todos los dias una sola vez`() {
        for ((desde, hasta) in listOf(
            LocalDate(2026, 1, 31) to LocalDate(2026, 12, 25), LocalDate(2028, 1, 1) to LocalDate(2028, 12, 31),
            LocalDate(2026, 3, 5) to LocalDate(2026, 3, 5)
        )) {
            val dias = porMeses(desde, hasta).flatMap { (a, b) -> (0 until Rango(a, b).dias).map { a.mas(it) } }
            assertEquals((0 until Rango(desde, hasta).dias).map { desde.mas(it) }, dias)
        }
    }

    @Test
    fun `la variacion no inventa porcentajes sin datos anteriores`() {
        assertEquals(25, variacion(125.0, 100.0))
        assertEquals(-50, variacion(50.0, 100.0))
        assertNull(variacion(50.0, 0.0))
        assertNull(variacion(50.0, null))
    }

    @Test
    fun `avisa de lo que se acaba y de lo que no se vende`() {
        fun producto(id: Int, stock: Int, activo: Boolean? = true) = ProductoResponse(
            id, "P$id", 1.0, stock, null, CategoriaSimpleResponse(1, "C"), ProveedorSimpleResponse(1, "V"), activo = activo
        )
        val catalogo = listOf(producto(1, 10), producto(2, 100), producto(3, 0), producto(4, 5), producto(5, 9), producto(6, 9, false))
        val e = Estadisticas(listOf(venta("2026-12-24T10:00", item(1, 1.0, 20), item(2, 1.0, 20), item(3, 1.0, 1))))
        assertEquals(listOf(3 to 0, 1 to 5), porReponer(catalogo, e, dias = 10).map { it.producto.id to it.diasRestantes })
        assertEquals(listOf(5, 4), sinVender(catalogo, e).map { it.id })
    }
}
