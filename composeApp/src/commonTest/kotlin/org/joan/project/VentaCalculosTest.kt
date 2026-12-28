package org.joan.project

import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.CalculoVenta.Linea
import org.joan.project.db.entidades.CalculoVenta.aEuros
import org.joan.project.db.entidades.DesgloseIva
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Prueban el cálculo real que usan el servidor, la pantalla de cobro y el ticket. */
class VentaCalculosTest {

    @Test
    fun `el IVA va incluido en el precio y no se suma encima`() {
        val r = CalculoVenta.calcular(listOf(Linea(5.0, 1, 21.0)), 0.0)
        assertEquals(5.0, aEuros(r.total))
        assertEquals(4.13, aEuros(r.base))
        assertEquals(0.87, aEuros(r.iva))
    }

    @Test
    fun `desglosa cada tipo de IVA por separado`() {
        val r = CalculoVenta.calcular(listOf(Linea(1.04, 1, 4.0), Linea(12.10, 1, 21.0)), 0.0)
        assertEquals(listOf(DesgloseIva(21.0, 10.0, 2.10), DesgloseIva(4.0, 1.0, 0.04)), r.desglose)
    }

    @Test
    fun `los importes cuadran al centimo con cualquier descuento`() {
        val azar = Random(7)
        repeat(2_000) {
            val lineas = List(azar.nextInt(1, 8)) {
                Linea(azar.nextInt(1, 5_000) / 100.0, azar.nextInt(1, 6), CalculoVenta.TIPOS_IVA.random(azar))
            }
            val bruto = lineas.sumOf { CalculoVenta.aCentimos(it.precio) * it.cantidad }
            val descuento = azar.nextLong(0, bruto + 1)
            val r = CalculoVenta.calcular(lineas, aEuros(descuento))

            assertEquals(bruto - descuento, r.total)
            assertEquals(r.total, r.base + r.iva)
            assertEquals(r.total, r.lineas.sumOf { it.neto })
            assertTrue(r.lineas.all { it.neto >= 0 })
            assertEquals(r.base, r.desglose.sumOf { CalculoVenta.aCentimos(it.base) })
            assertEquals(r.iva, r.desglose.sumOf { CalculoVenta.aCentimos(it.cuota) })
        }
    }

    @Test
    fun `devolver una linea por partes suma exactamente lo cobrado`() {
        for (neto in listOf(0L, 1L, 100L, 899L, 1000L)) for (cantidad in 1..7) {
            val partes = (0 until cantidad).sumOf { CalculoVenta.importeDevolucion(neto, cantidad, it, 1) }
            assertEquals(neto, partes)
        }
    }

    @Test
    fun `cambio en efectivo`() {
        assertEquals(1.50, CalculoVenta.cambio(10.0, 8.50))
        assertEquals(0.0, CalculoVenta.cambio(5.0, 5.0))
        assertEquals(0.1, CalculoVenta.cambio(0.3, 0.2))
        assertEquals(-5.0, CalculoVenta.cambio(5.0, 10.0))
    }
}
