package org.joan.project.pantallas.productos

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.CambioProductosRequest
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.pantallas.cobrar.money

internal enum class CambioEnGrupo(val boton: String, val titulo: String) {
    PRECIO("Precio %", "Subir o bajar el precio"),
    IVA("IVA", "Cambiar el IVA"),
    CATEGORIA("Categoría", "Cambiar la categoría"),
    PROVEEDOR("Proveedor", "Cambiar el proveedor")
}

internal fun cuantos(n: Int) = if (n == 1) "1 producto" else "$n productos"

@Composable
internal fun BarraSeleccion(marcados: Int, onCambio: (CambioEnGrupo) -> Unit, onQuitar: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primary,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onQuitar) { Icon(Icons.Outlined.Close, contentDescription = "Quitar la selección") }
            Text(if (marcados == 1) "1 marcado" else "$marcados marcados", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(16.dp))
            Text("Cambiar:", style = MaterialTheme.typography.bodyMedium)
            CambioEnGrupo.entries.forEach { cambio ->
                TextButton(
                    onClick = { onCambio(cambio) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary)
                ) { Text(cambio.boton) }
            }
        }
    }
}

@Composable
internal fun DialogoCambioEnGrupo(
    cambio: CambioEnGrupo,
    productos: List<ProductoResponse>,
    categorias: List<Opcion>,
    proveedores: List<Opcion>,
    guardando: Boolean,
    error: String?,
    onAplicar: (CambioProductosRequest) -> Unit,
    onCerrar: () -> Unit
) {
    var porcentaje by remember { mutableStateOf("") }
    var iva by remember { mutableStateOf<Double?>(null) }
    var opcion by remember { mutableStateOf<Opcion?>(null) }

    val variacion = leerPorcentaje(porcentaje)?.takeIf { it != 0.0 && it in CalculoVenta.VARIACION_PRECIO }
    val ids = productos.map { it.id }
    val peticion = when (cambio) {
        CambioEnGrupo.PRECIO -> variacion?.let { CambioProductosRequest(ids, variacionPrecio = it) }
        CambioEnGrupo.IVA -> iva?.let { CambioProductosRequest(ids, ivaPorcentaje = it) }
        CambioEnGrupo.CATEGORIA -> opcion?.let { CambioProductosRequest(ids, categoriaId = it.id) }
        CambioEnGrupo.PROVEEDOR -> opcion?.let { CambioProductosRequest(ids, proveedorId = it.id) }
    }

    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surface,
        onDismissRequest = { if (!guardando) onCerrar() },
        title = { Text(cambio.titulo) },
        text = {
            Column(Modifier.widthIn(min = 320.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Se aplicará a ${cuantos(productos.size)}.")
                when (cambio) {
                    CambioEnGrupo.PRECIO -> CampoPorcentaje(porcentaje, { porcentaje = it }, variacion, productos)
                    CambioEnGrupo.IVA -> {
                        SelectorIva(iva) { iva = it }
                        Text(
                            "El precio de venta no cambia: solo la parte que es IVA.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CambioEnGrupo.CATEGORIA -> SelectorOpcion("Categoría", categorias, opcion, { opcion = it })
                    CambioEnGrupo.PROVEEDOR -> SelectorOpcion("Proveedor", proveedores, opcion, { opcion = it })
                }
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = { peticion?.let(onAplicar) }, enabled = peticion != null && !guardando) {
                Text(if (guardando) "Guardando…" else "Cambiar ${cuantos(productos.size)}")
            }
        },
        dismissButton = { OutlinedButton(onClick = onCerrar, enabled = !guardando) { Text("Cancelar") } }
    )
}

@Composable
private fun CampoPorcentaje(
    texto: String,
    onTexto: (String) -> Unit,
    variacion: Double?,
    productos: List<ProductoResponse>
) {
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { foco.requestFocus() }
    OutlinedTextField(
        value = texto,
        onValueChange = onTexto,
        label = { Text("Porcentaje") },
        suffix = { Text("%") },
        singleLine = true,
        isError = texto.isNotBlank() && texto != "-" && variacion == null,
        supportingText = { Text("5 sube un 5 %. Con un menos delante, -5, baja.") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        modifier = Modifier.fillMaxWidth().focusRequester(foco)
    )
    val conPrecio = productos.filter { it.precio > 0 }
    if (variacion != null) conPrecio.take(3).forEach { p ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(p.nombre, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${money(p.precio)} → ${money(CalculoVenta.precioConVariacion(p.precio, variacion))}")
        }
    }
    val sinPrecio = productos.size - conPrecio.size
    if (sinPrecio > 0) Text(
        if (sinPrecio == 1) "Hay 1 sin precio, que seguirá a 0 €." else "Hay $sinPrecio sin precio, que seguirán a 0 €.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SelectorIva(elegido: Double?, onElegir: (Double) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Se añade el tipo actual por si el producto tiene uno fuera de la lista
        (CalculoVenta.TIPOS_IVA + listOfNotNull(elegido)).distinct().forEach { tipo ->
            FilterChip(selected = tipo == elegido, onClick = { onElegir(tipo) }, label = { Text(textoIva(tipo)) })
        }
    }
}
