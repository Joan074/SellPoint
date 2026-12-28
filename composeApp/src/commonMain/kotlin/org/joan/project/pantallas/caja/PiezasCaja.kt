package org.joan.project.pantallas.caja

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.joan.project.db.entidades.*
import org.joan.project.pantallas.cobrar.money
import org.joan.project.pantallas.reportes.*

internal fun restar(a: Double, b: Double) = CalculoVenta.aEuros(CalculoVenta.aCentimos(a) - CalculoVenta.aCentimos(b))
internal fun diferencia(r: ResumenCajaResponse, fondo: Double, contado: Double) = restar(contado, r.efectivoEsperado(fondo))

internal fun textoDiferencia(diferencia: Double) = when {
    diferencia > 0 -> "Sobran ${money(diferencia)}"
    diferencia < 0 -> "Faltan ${money(-diferencia)}"
    else -> "La caja cuadra"
}

@Composable
internal fun colorDiferencia(diferencia: Double): Color =
    if (diferencia < 0) MaterialTheme.colorScheme.error else COLOR_SUBE

private fun momento(iso: String) = LocalDateTime.parse(iso.take(19))
internal fun hora(iso: String) = momento(iso).let { "${it.hour}:${"${it.minute}".padStart(2, '0')}" }
internal fun fechaHora(iso: String) = "${momento(iso).date.corta()}, ${hora(iso)}"
internal val CierreCajaResponse.dia: LocalDate get() = momento(resumen.hasta).date

/** Los cierres de un periodo en cifras. */
internal class BalanceCierres(cierres: List<CierreCajaResponse>) {
    private val centimos = cierres.map { CalculoVenta.aCentimos(it.diferencia) }
    val descuadre = CalculoVenta.aEuros(centimos.sum())
    val sobras = CalculoVenta.aEuros(centimos.filter { it > 0 }.sum())
    val faltas = CalculoVenta.aEuros(-centimos.filter { it < 0 }.sum())
    val cuadrados = centimos.count { it == 0L }
    val porDia: Map<LocalDate, Double> = cierres.groupBy { it.dia }
        .mapValues { (_, c) -> CalculoVenta.aEuros(c.sumOf { CalculoVenta.aCentimos(it.diferencia) }) }
}

/** Cómo se llega al descuadre de un cierre, paso a paso. Lo comparten la pantalla y el PDF. */
internal fun cuentas(c: CierreCajaResponse): List<Pair<String, String>> = buildList {
    add("Fondo inicial" to money(c.fondoInicial))
    add("Cobrado en efectivo" to money(c.resumen.efectivo))
    if (c.resumen.entradas > 0) add("Entradas" to money(c.resumen.entradas))
    if (c.resumen.salidas > 0) add("Salidas" to money(-c.resumen.salidas))
    add("Debería haber" to money(c.efectivoEsperado))
    add("Efectivo contado" to money(c.efectivoContado))
    c.retirado?.let { add("Retirado" to money(it)) }
    c.fondoSiguiente?.let { add("Dejado para el día siguiente" to money(it)) }
}

internal fun cobros(r: ResumenCajaResponse): List<Pair<String, String>> = buildList {
    add("Efectivo" to money(r.efectivo))
    add("Tarjeta" to money(r.tarjeta))
    add("Bizum" to money(r.bizum))
    add("Total" to money(r.total))
    if (r.anulado > 0) add("Anulado (ya descontado)" to money(r.anulado))
    if (r.devuelto > 0) add("Devuelto (ya descontado)" to money(r.devuelto))
}

@Composable
internal fun Cobrado(r: ResumenCajaResponse) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    cobros(r).forEach { (nombre, valor) -> Fila(nombre, valor, destacada = nombre == "Total") }
}

@Composable
internal fun Fila(nombre: String, valor: String, destacada: Boolean = false) = Row(verticalAlignment = Alignment.CenterVertically) {
    val estilo = if (destacada) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge
    val peso = if (destacada) FontWeight.SemiBold else FontWeight.Normal
    Text(nombre, Modifier.weight(1f), style = estilo, fontWeight = peso)
    Text(valor, style = estilo, fontWeight = peso)
}

@Composable
internal fun MovimientoCaja(m: MovimientoCajaResponse) = Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(m.motivo)
        TextoSuave("${fechaHora(m.fecha)}, ${m.empleado}")
    }
    Text(money(if (m.entrada) m.importe else -m.importe))
}
