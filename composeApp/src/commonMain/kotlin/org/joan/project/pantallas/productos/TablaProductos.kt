package org.joan.project.pantallas.productos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.ui.ProductoImagen

/** Cómo se reparte cada fila según el ancho disponible. */
internal enum class Formato { MOVIL, MEDIO, ANCHO }

private val ANCHO_IVA = 84.dp
private val ANCHO_STOCK = 96.dp
private val ANCHO_PRECIO = 116.dp
private val HUECO = 12.dp

/** Lo que se puede hacer desde una fila. */
internal class AccionesFila(
    val abrir: (ProductoResponse) -> Unit,
    val eliminar: (ProductoResponse) -> Unit,
    val marcar: (ProductoResponse) -> Unit,
    val cambiarIva: (ProductoResponse, Double) -> Unit,
    val empezar: (ProductoResponse, Columna) -> Unit,
    val escribir: (TextFieldValue) -> Unit,
    val siguiente: () -> Unit,
    val salir: (Int, Columna) -> Unit
)

@Composable
internal fun CabeceraTabla(estado: EstadoProductos, formato: Formato, editable: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(end = 12.dp).heightIn(min = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(HUECO),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.width(40.dp))
        TituloColumna(Orden.NOMBRE, estado, Modifier.weight(3f))
        if (formato == Formato.ANCHO) {
            TituloFijo("Categoría", Modifier.weight(1.3f))
            TituloFijo("Proveedor", Modifier.weight(1.5f))
        }
        TituloFijo("IVA", Modifier.width(ANCHO_IVA), TextAlign.Center)
        TituloColumna(Orden.STOCK, estado, Modifier.width(ANCHO_STOCK), alFinal = true)
        TituloColumna(Orden.PRECIO, estado, Modifier.width(ANCHO_PRECIO), alFinal = true)
        if (editable) Spacer(Modifier.width(40.dp))
    }
}

@Composable
private fun TituloFijo(texto: String, modifier: Modifier, alineacion: TextAlign = TextAlign.Start) = Text(
    texto,
    modifier,
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = alineacion
)

@Composable
private fun TituloColumna(orden: Orden, estado: EstadoProductos, modifier: Modifier, alFinal: Boolean = false) {
    val activo = estado.orden == orden
    Row(
        modifier.clip(MaterialTheme.shapes.small).clickable { estado.ordenarPor(orden) }.padding(vertical = 8.dp),
        horizontalArrangement = if (alFinal) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            orden.titulo,
            style = MaterialTheme.typography.labelLarge,
            color = if (activo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (activo) Icon(
            if (estado.ascendente) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward,
            contentDescription = if (estado.ascendente) "De menor a mayor" else "De mayor a menor",
            modifier = Modifier.padding(start = 4.dp).size(16.dp)
        )
    }
}

@Composable
internal fun FilaProducto(
    producto: ProductoResponse,
    formato: Formato,
    editable: Boolean,
    marcado: Boolean,
    edicion: Edicion?,
    acciones: AccionesFila
) {
    val fondo = if (marcado) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent
    Surface(color = fondo) {
        if (formato == Formato.MOVIL) Column(Modifier.fillMaxWidth().padding(end = 12.dp, top = 6.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Marca(producto, editable, marcado, acciones)
                Nombre(producto, conDetalle = true, editable, acciones, Modifier.weight(1f))
                if (editable) MenuFila(producto, acciones)
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 40.dp, top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CasillaIva(producto, editable, acciones, Modifier.width(72.dp))
                Casilla(producto, Columna.STOCK, editable, edicion, acciones, Modifier.weight(1f), "uds.")
                Casilla(producto, Columna.PRECIO, editable, edicion, acciones, Modifier.weight(1f))
            }
        } else Row(
            Modifier.fillMaxWidth().padding(end = 12.dp).heightIn(min = 56.dp).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(HUECO),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Marca(producto, editable, marcado, acciones)
            Nombre(producto, conDetalle = formato == Formato.MEDIO, editable, acciones, Modifier.weight(3f))
            if (formato == Formato.ANCHO) {
                Dato(producto.categoria.nombre, Modifier.weight(1.3f))
                Dato(producto.proveedor.nombre, Modifier.weight(1.5f))
            }
            CasillaIva(producto, editable, acciones, Modifier.width(ANCHO_IVA))
            Casilla(producto, Columna.STOCK, editable, edicion, acciones, Modifier.width(ANCHO_STOCK))
            Casilla(producto, Columna.PRECIO, editable, edicion, acciones, Modifier.width(ANCHO_PRECIO))
            if (editable) MenuFila(producto, acciones)
        }
    }
}

@Composable
private fun Marca(producto: ProductoResponse, editable: Boolean, marcado: Boolean, acciones: AccionesFila) {
    Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
        if (editable) Checkbox(
            marcado,
            onCheckedChange = { acciones.marcar(producto) },
            modifier = Modifier.semantics { contentDescription = "Marcar ${producto.nombre}" }
        )
    }
}

@Composable
private fun Dato(texto: String, modifier: Modifier) = Text(
    texto,
    modifier,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis
)

@Composable
private fun Nombre(
    producto: ProductoResponse,
    conDetalle: Boolean,
    editable: Boolean,
    acciones: AccionesFila,
    modifier: Modifier
) {
    Row(
        modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = editable, onClickLabel = "Abrir la ficha") { acciones.abrir(producto) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!producto.imagenUrl.isNullOrBlank()) {
            ProductoImagen(
                urlOrPath = producto.imagenUrl,
                contentDescription = null,
                modifier = Modifier.size(40.dp).clip(MaterialTheme.shapes.small)
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.padding(vertical = 2.dp)) {
            Text(
                producto.nombre,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                maxLines = if (conDetalle) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
            val detalle = listOfNotNull(
                producto.categoria.nombre.takeIf { conDetalle },
                producto.codigoBarras?.ifBlank { null } ?: "Sin código de barras"
            )
            Text(
                detalle.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MenuFila(producto: ProductoResponse, acciones: AccionesFila) {
    var abierto by remember { mutableStateOf(false) }
    Box(Modifier.width(40.dp)) {
        IconButton(onClick = { abierto = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = "Opciones de ${producto.nombre}")
        }
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            DropdownMenuItem(text = { Text("Editar") }, onClick = { abierto = false; acciones.abrir(producto) })
            DropdownMenuItem(text = { Text("Eliminar") }, onClick = { abierto = false; acciones.eliminar(producto) })
        }
    }
}

@Composable
private fun CasillaIva(
    producto: ProductoResponse,
    editable: Boolean,
    acciones: AccionesFila,
    modifier: Modifier
) {
    var abierto by remember { mutableStateOf(false) }
    Box(modifier) {
        Marco(
            Modifier.fillMaxWidth().then(
                if (editable) Modifier.clickable(onClickLabel = "Cambiar el IVA") { abierto = true } else Modifier
            ),
            conBorde = editable
        ) {
            Text(
                textoIva(producto.ivaPorcentaje),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
        DropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            CalculoVenta.TIPOS_IVA.forEach { tipo ->
                DropdownMenuItem(
                    text = { Text(textoIva(tipo)) },
                    onClick = { abierto = false; if (tipo != producto.ivaPorcentaje) acciones.cambiarIva(producto, tipo) }
                )
            }
        }
    }
}

@Composable
private fun Marco(
    modifier: Modifier,
    conBorde: Boolean,
    color: Color = MaterialTheme.colorScheme.outline.copy(alpha = .35f),
    grosor: Int = 1,
    contenido: @Composable RowScope.() -> Unit
) = Surface(
    shape = MaterialTheme.shapes.small,
    color = if (conBorde) MaterialTheme.colorScheme.surface else Color.Transparent,
    border = if (conBorde) BorderStroke(grosor.dp, color) else null,
    modifier = Modifier.clip(MaterialTheme.shapes.small).then(modifier)
) {
    Row(
        Modifier.heightIn(min = 40.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = contenido
    )
}

/** Muestra el dato y, al pulsarla, deja escribir encima. */
@Composable
private fun Casilla(
    producto: ProductoResponse,
    columna: Columna,
    editable: Boolean,
    edicion: Edicion?,
    acciones: AccionesFila,
    modifier: Modifier,
    unidadStock: String? = null
) {
    val unidad = if (columna == Columna.PRECIO) "€" else unidadStock
    val nombre = (if (columna == Columna.PRECIO) "Precio de " else "Stock de ") + producto.nombre
    val activa = edicion?.takeIf { it.columna == columna }
    val aviso = if (columna == Columna.PRECIO) producto.precio <= 0 else producto.stock <= 0
    val estilo = MaterialTheme.typography.bodyLarge.copy(
        textAlign = TextAlign.End,
        fontWeight = if (columna == Columna.PRECIO) FontWeight.SemiBold else FontWeight.Normal,
        color = if (aviso && activa == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    )
    Marco(
        modifier.then(
            if (editable && activa == null) Modifier.clickable { acciones.empezar(producto, columna) } else Modifier
        ),
        conBorde = editable,
        color = when {
            activa?.error == true -> MaterialTheme.colorScheme.error
            activa != null -> MaterialTheme.colorScheme.tertiary
            aviso -> MaterialTheme.colorScheme.error.copy(alpha = .5f)
            else -> MaterialTheme.colorScheme.outline.copy(alpha = .35f)
        },
        grosor = if (activa != null) 2 else 1
    ) {
        if (activa == null) {
            Text(
                producto.textoDe(columna),
                Modifier.weight(1f).semantics { contentDescription = nombre },
                style = estilo,
                maxLines = 1
            )
        } else {
            val foco = remember { FocusRequester() }
            var teniaFoco by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { foco.requestFocus() }
            BasicTextField(
                value = activa.texto,
                onValueChange = acciones.escribir,
                textStyle = estilo,
                singleLine = true,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.tertiary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (columna == Columna.PRECIO) KeyboardType.Decimal else KeyboardType.Number,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = KeyboardActions(onNext = { acciones.siguiente() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(foco)
                    .onFocusChanged {
                        if (teniaFoco && !it.isFocused) acciones.salir(producto.id, columna)
                        teniaFoco = it.isFocused
                    }
                    .semantics { contentDescription = nombre }
            )
        }
        if (unidad != null) Text(
            unidad,
            Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
