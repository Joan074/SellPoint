package org.joan.project.pantallas.cobrar

import org.joan.project.db.entidades.CalculoVenta

internal fun money(amount: Double): String =
    formatMoneyCommon(amount = amount, symbol = "€", thousandSep = '.', decimalSep = ',', decimals = 2)

/** "20,00", para los campos donde se escribe; siempre con coma, sea cual sea el idioma del equipo. */
internal fun importeEditable(importe: Double): String = "%.2f".format(importe).replace('.', ',')

private fun formatMoneyCommon(
    amount: Double,
    symbol: String = "€",
    thousandSep: Char = '.',
    decimalSep: Char = ',',
    decimals: Int = 2
): String {
    val neg = amount < 0
    val absVal = kotlin.math.abs(amount)

    // Escala como entero: 10^decimals (evita Double.pow)
    val scale = pow10L(decimals)

    // Redondeo a "decimals" sin usar formateadores de Java
    val scaled = kotlin.math.floor(absVal * scale + 0.5).toLong()

    val intPart = scaled / scale
    val fracPart = (scaled % scale).toInt()

    val intStr = intPart
        .toString()
        .reversed()
        .chunked(3)
        .joinToString(thousandSep.toString())
        .reversed()

    val fracStr = fracPart.toString().padStart(decimals, '0')
    val sign = if (neg) "-" else ""
    return "$sign$symbol $intStr$decimalSep$fracStr"
}

private fun pow10L(n: Int): Long {
    var s = 1L
    repeat(n) { s *= 10L }
    return s
}

private val BILLETES_Y_MONEDAS = listOf(5000L, 2000L, 1000L, 500L, 200L, 100L, 50L, 20L, 10L, 5L, 2L, 1L)

/** Billetes y monedas con los que devolver [importe], usando los menos posibles: "10 € + 2 × 2 € + 50 cts". */
internal fun desgloseCambio(importe: Double): String {
    var resto = CalculoVenta.aCentimos(importe)
    return BILLETES_Y_MONEDAS.mapNotNull { valor ->
        val piezas = resto / valor
        resto %= valor
        val nombre = if (valor >= 100) "${valor / 100} €" else "$valor cts"
        when (piezas) {
            0L -> null
            1L -> nombre
            else -> "$piezas × $nombre"
        }
    }.joinToString(" + ")
}
