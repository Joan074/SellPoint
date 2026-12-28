package org.joan.project.pantallas.productos

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.pantallas.cobrar.importeEditable
import java.text.Normalizer

/** Lo que conviene completar o revisar de un producto. */
internal enum class Aviso(val titulo: String, val cumple: (ProductoResponse) -> Boolean) {
    SIN_PRECIO("Sin precio", { it.precio <= 0 }),
    AGOTADOS("Agotados", { it.stock <= 0 }),
    POCO_STOCK("Poco stock", { it.stock in 1..9 }),
    SIN_CODIGO("Sin código", { it.codigoBarras.isNullOrBlank() }),
    CON_STOCK("Con stock", { it.stock > 0 })
}

internal enum class Orden(val titulo: String, val comparador: Comparator<ProductoResponse>) {
    NOMBRE("Producto", compareBy { it.nombre.simplificado() }),
    STOCK("Stock", compareBy({ it.stock }, { it.nombre.simplificado() })),
    PRECIO("Precio", compareBy({ it.precio }, { it.nombre.simplificado() }))
}

internal enum class Columna { STOCK, PRECIO }

/** La casilla de la tabla en la que se está escribiendo. */
internal data class Edicion(
    val id: Int,
    val columna: Columna,
    val inicial: String,
    val texto: TextFieldValue = TextFieldValue(inicial, TextRange(0, inicial.length)),
    val error: Boolean = false
)

internal fun ProductoResponse.editar(columna: Columna) = Edicion(id, columna, textoDe(columna))

internal fun ProductoResponse.textoDe(columna: Columna) =
    if (columna == Columna.PRECIO) importeEditable(precio) else stock.toString()

/** Lo elegido en la lista. Se conserva al entrar en un producto y volver. */
@Stable
class EstadoProductos {
    var busqueda by mutableStateOf("")
    var categoria by mutableStateOf<String?>(null)
    var proveedor by mutableStateOf<String?>(null)
    internal var aviso by mutableStateOf<Aviso?>(null)
    internal var orden by mutableStateOf(Orden.NOMBRE)
    var ascendente by mutableStateOf(true)
    var seleccion by mutableStateOf(emptySet<Int>())
    internal var edicion by mutableStateOf<Edicion?>(null)

    val hayFiltros: Boolean
        get() = busqueda.isNotBlank() || categoria != null || proveedor != null || aviso != null

    /** Todo lo que decide qué productos se ven y en qué orden. */
    internal val filtro: List<Any?> get() = listOf(busqueda, categoria, proveedor, aviso, orden, ascendente)

    fun quitarFiltros() {
        busqueda = ""; categoria = null; proveedor = null; aviso = null
    }

    internal fun ordenarPor(nuevo: Orden) {
        ascendente = if (orden == nuevo) !ascendente else true
        orden = nuevo
    }

    fun filtrar(productos: List<ProductoResponse>): List<ProductoResponse> {
        val texto = busqueda.trim().simplificado()
        return productos
            .filter { p ->
                (p.nombre.simplificado().contains(texto) || p.codigoBarras.orEmpty().contains(texto, ignoreCase = true)) &&
                    (categoria == null || p.categoria.nombre == categoria) &&
                    (proveedor == null || p.proveedor.nombre == proveedor) &&
                    aviso?.cumple?.invoke(p) != false
            }
            .sortedWith(if (ascendente) orden.comparador else orden.comparador.reversed())
    }
}

private val ACENTOS = Regex("\\p{Mn}+")

/** Minúsculas y sin acentos, para que "jamon" encuentre "Jamón". */
internal fun String.simplificado(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(ACENTOS, "").lowercase()

private val PRECIO = Regex("\\d{1,6}([.,]\\d{0,2})?|[.,]\\d{1,2}")
private val STOCK = Regex("-?\\d{1,6}")
private val PORCENTAJE = Regex("-?\\d{1,3}([.,]\\d{1,2})?")

/** Precio escrito con coma o con punto, o null si no se entiende. */
internal fun leerPrecio(texto: String): Double? =
    texto.trim().takeIf(PRECIO::matches)?.replace(',', '.')?.toDouble()

internal fun leerStock(texto: String): Int? = texto.trim().takeIf(STOCK::matches)?.toInt()

internal fun leerPorcentaje(texto: String): Double? =
    texto.trim().takeIf(PORCENTAJE::matches)?.replace(',', '.')?.toDouble()

internal fun textoIva(tipo: Double): String =
    (if (tipo % 1.0 == 0.0) "${tipo.toInt()}" else "$tipo".replace('.', ',')) + " %"
