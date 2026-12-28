package org.joan.project.pantallas.reportes

import kotlinx.datetime.*

internal enum class TipoPeriodo(val nombre: String) {
    DIA("Día"), SEMANA("Semana"), MES("Mes"), ANIO("Año"), FECHAS("Elegir fechas")
}

internal data class Rango(val desde: LocalDate, val hasta: LocalDate) {
    val dias: Int get() = desde.daysUntil(hasta) + 1
    operator fun contains(fecha: LocalDate) = fecha in desde..hasta
}

/**
 * Lo que se está consultando. Si el periodo está a medias solo cuenta hasta [ahora], y se compara con
 * el anterior también a medias: tres días de esta semana contra los tres primeros de la pasada.
 */
internal data class Periodo(val tipo: TipoPeriodo, val completo: Rango, val ahora: LocalDateTime) {
    private val hoy get() = ahora.date
    val enCurso: Boolean get() = hoy in completo
    val rango: Rango get() = if (enCurso) Rango(completo.desde, hoy) else completo

    /** Null si no hay con qué comparar: más de un año se solaparía consigo mismo. */
    val anterior: Rango?
        get() {
            val r = rango
            return when (tipo) {
                TipoPeriodo.DIA, TipoPeriodo.SEMANA -> Rango(r.desde.mas(-7), r.hasta.mas(-7))
                TipoPeriodo.MES -> {
                    val inicio = r.desde.minus(1, DateTimeUnit.MONTH)
                    val fin = r.desde.mas(-1)
                    Rango(inicio, if (enCurso) minOf(inicio.mas(r.dias - 1), fin) else fin)
                }
                TipoPeriodo.ANIO -> Rango(r.desde.menosUnAnio(), r.hasta.menosUnAnio())
                TipoPeriodo.FECHAS -> when {
                    r.dias > 365 -> null
                    r.dias > DIAS_POR_SEMANAS -> Rango(r.desde.menosUnAnio(), r.hasta.menosUnAnio())
                    else -> Rango(r.desde.mas(-r.dias), r.desde.mas(-1))
                }
            }
        }

    /** Hasta qué momento cuenta el periodo anterior, para que la comparación sea justa. */
    val corteAnterior: LocalDateTime?
        get() {
            val previo = anterior ?: return null
            val mismoTramo = enCurso && previo.dias == rango.dias
            return LocalDateTime(previo.hasta, if (mismoTramo) ahora.time else LocalTime(23, 59, 59, 999_999_999))
        }

    val titulo: String
        get() = when (tipo) {
            TipoPeriodo.DIA -> when (completo.desde) {
                hoy -> "Hoy"
                hoy.mas(-1) -> "Ayer"
                else -> completo.desde.larga().replaceFirstChar { it.uppercase() }
            }
            TipoPeriodo.SEMANA -> if (enCurso) "Esta semana" else "Semana del ${completo.desde.corta()}"
            TipoPeriodo.MES -> "${MESES[completo.desde.monthNumber - 1].replaceFirstChar { it.uppercase() }} de ${completo.desde.year}"
            TipoPeriodo.ANIO -> "Año ${completo.desde.year}"
            TipoPeriodo.FECHAS -> "Fechas elegidas"
        }

    val fechas: String
        get() = if (rango.dias == 1) "${rango.desde.larga()} de ${rango.desde.year}"
                else "Del ${rango.desde.corta()} ${rango.desde.year} al ${rango.hasta.corta()} ${rango.hasta.year}"

    /** Con qué se compara, para seguir a "más que" o "menos que". */
    val comparadoCon: String
        get() {
            val base = when (tipo) {
                TipoPeriodo.DIA -> "el ${DIAS[completo.desde.dayOfWeek.isoDayNumber - 1]} anterior"
                TipoPeriodo.SEMANA -> "la semana anterior"
                TipoPeriodo.MES -> "el mes anterior"
                TipoPeriodo.ANIO -> "el año anterior"
                TipoPeriodo.FECHAS -> when {
                    rango.dias > DIAS_POR_SEMANAS -> "las mismas fechas del año anterior"
                    rango.dias == 1 -> "el día anterior"
                    else -> "los ${rango.dias} días anteriores"
                }
            }
            return if (enCurso && tipo != TipoPeriodo.FECHAS) "$base a estas alturas" else base
        }

    /** Nombre breve del periodo comparado, para la leyenda del gráfico. */
    val nombreAnterior: String
        get() = when (tipo) {
            TipoPeriodo.DIA -> "${DIAS[completo.desde.dayOfWeek.isoDayNumber - 1].replaceFirstChar { it.uppercase() }} anterior"
            TipoPeriodo.SEMANA -> "Semana anterior"
            TipoPeriodo.MES -> "Mes anterior"
            TipoPeriodo.ANIO -> "Año anterior"
            TipoPeriodo.FECHAS -> "Fechas anteriores"
        }

    val haySiguiente: Boolean get() = tipo != TipoPeriodo.FECHAS && completo.hasta < hoy

    /** El periodo de al lado: [pasos] = -1 el anterior, 1 el siguiente. */
    fun mover(pasos: Int): Periodo {
        val fecha = when (tipo) {
            TipoPeriodo.DIA -> completo.desde.mas(pasos)
            TipoPeriodo.SEMANA -> completo.desde.mas(7 * pasos)
            TipoPeriodo.MES -> completo.desde.plus(pasos, DateTimeUnit.MONTH)
            TipoPeriodo.ANIO -> completo.desde.plus(pasos, DateTimeUnit.YEAR)
            TipoPeriodo.FECHAS -> return this
        }
        return de(tipo, fecha, ahora)
    }

    companion object {
        /** A partir de aquí el gráfico va por semanas o meses en vez de por días. */
        const val DIAS_POR_SEMANAS = 62

        fun de(tipo: TipoPeriodo, fecha: LocalDate, ahora: LocalDateTime): Periodo {
            val desde = when (tipo) {
                TipoPeriodo.DIA, TipoPeriodo.FECHAS -> fecha
                TipoPeriodo.SEMANA -> fecha.mas(1 - fecha.dayOfWeek.isoDayNumber)
                TipoPeriodo.MES -> LocalDate(fecha.year, fecha.monthNumber, 1)
                TipoPeriodo.ANIO -> LocalDate(fecha.year, 1, 1)
            }
            val hasta = when (tipo) {
                TipoPeriodo.DIA, TipoPeriodo.FECHAS -> fecha
                TipoPeriodo.SEMANA -> desde.mas(6)
                TipoPeriodo.MES -> desde.plus(1, DateTimeUnit.MONTH).mas(-1)
                TipoPeriodo.ANIO -> LocalDate(fecha.year, 12, 31)
            }
            return Periodo(tipo, Rango(desde, hasta), ahora)
        }

        fun entre(desde: LocalDate, hasta: LocalDate, ahora: LocalDateTime) =
            Periodo(TipoPeriodo.FECHAS, Rango(desde, hasta), ahora)
    }
}

internal val DIAS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
internal val MESES = listOf(
    "enero", "febrero", "marzo", "abril", "mayo", "junio",
    "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"
)

internal fun LocalDate.mas(dias: Int) = plus(dias, DateTimeUnit.DAY)
private fun LocalDate.menosUnAnio() = minus(1, DateTimeUnit.YEAR)

/** "24 dic" */
internal fun LocalDate.corta() = "$dayOfMonth ${MESES[monthNumber - 1].take(3)}"

/** "jueves 24 de diciembre" */
internal fun LocalDate.larga() = "${DIAS[dayOfWeek.isoDayNumber - 1]} $dayOfMonth de ${MESES[monthNumber - 1]}"
