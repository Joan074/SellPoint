package org.joan.project.pantallas.productos

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Categoría o proveedor que se elige por su nombre. */
internal data class Opcion(val id: Int, val nombre: String)

/** Lista desplegable en la que también se puede escribir para buscar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectorOpcion(
    titulo: String,
    opciones: List<Opcion>,
    elegida: Opcion?,
    onElegir: (Opcion?) -> Unit,
    modifier: Modifier = Modifier,
    cargando: Boolean = false,
    error: String? = null
) {
    var abierto by remember { mutableStateOf(false) }
    var texto by remember { mutableStateOf(elegida?.nombre.orEmpty()) }
    LaunchedEffect(elegida) { if (elegida != null) texto = elegida.nombre }

    ExposedDropdownMenuBox(abierto, onExpandedChange = { abierto = it }, modifier = modifier) {
        OutlinedTextField(
            value = texto,
            onValueChange = {
                texto = it
                abierto = true
                // Lo escrito ya no es la opción elegida: hay que volver a escoger una
                if (elegida != null && it != elegida.nombre) onElegir(null)
            },
            label = { Text(titulo) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            singleLine = true,
            trailingIcon = {
                when {
                    cargando -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    texto.isNotEmpty() -> IconButton(onClick = { texto = ""; onElegir(null); abierto = true }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Quitar ${titulo.lowercase()}")
                    }
                    else -> ExposedDropdownMenuDefaults.TrailingIcon(abierto)
                }
            },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable).fillMaxWidth()
        )
        // Con una opción ya elegida se enseñan todas, para poder cambiarla sin borrar antes
        val visibles = remember(opciones, texto, elegida) {
            if (elegida != null) opciones
            else opciones.filter { it.nombre.simplificado().contains(texto.trim().simplificado()) }
        }
        ExposedDropdownMenu(abierto, onDismissRequest = { abierto = false }) {
            visibles.forEach { opcion ->
                DropdownMenuItem(
                    text = { Text(opcion.nombre) },
                    onClick = { onElegir(opcion); texto = opcion.nombre; abierto = false }
                )
            }
            if (visibles.isEmpty()) {
                DropdownMenuItem(text = { Text("No hay resultados") }, enabled = false, onClick = {})
            }
        }
    }
}
