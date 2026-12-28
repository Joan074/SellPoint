package org.joan.project.pantallas.cobrar

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.sinconexion.porEnviar
import org.joan.project.viewmodel.DatosNegocio
import org.joan.project.visual.abrirArchivoConViewer
import org.joan.project.visual.generarTicketPDF
import org.joan.project.visual.nuevoArchivoTicket

/**
 * Resumen tras cobrar: primero lo que hay que devolver al cliente y debajo el detalle.
 * [cambio] es null si no se indicó efectivo entregado. [onTecla] permite seguir escaneando sin cerrarlo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VentaCompletadaDialog(
    venta: VentaResponse,
    cambio: Double?,
    negocio: DatosNegocio,
    onTecla: (KeyEvent) -> Boolean,
    onCerrar: () -> Unit
) {
    val colores = MaterialTheme.colorScheme
    val foco = remember { FocusRequester() }
    val hayCambio = cambio != null && cambio > 0.0

    BasicAlertDialog(
        onDismissRequest = onCerrar,
        modifier = Modifier.width(440.dp).onPreviewKeyEvent(onTecla)
    ) {
        Surface(shape = MaterialTheme.shapes.large, color = colores.surface, contentColor = colores.onSurface) {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null, Modifier.size(20.dp), tint = colores.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Venta completada",
                        style = MaterialTheme.typography.titleMedium,
                        color = colores.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                    venta.numeroTicket?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = colores.onSurfaceVariant)
                    }
                }

                Spacer(Modifier.height(20.dp))

                Text(
                    if (hayCambio) "Cambio a devolver" else "Total cobrado",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colores.onSurfaceVariant
                )
                Text(
                    money(if (hayCambio) cambio!! else venta.total),
                    style = MaterialTheme.typography.displayLarge.copy(letterSpacing = (-1.5).sp),
                    maxLines = 1
                )
                if (hayCambio) {
                    Text(
                        desgloseCambio(cambio!!),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colores.onSurfaceVariant
                    )
                }

                if (venta.porEnviar) {
                    Text(
                        "Guardada en este aparato. Se enviará sola al volver la conexión.",
                        Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colores.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(20.dp))
                HorizontalDivider()

                // Si la venta es larga se desplaza el detalle; el cambio y los botones siempre se ven
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    venta.items.forEach { item ->
                        Fila("${item.cantidad} × ${item.nombre}", money(item.precioUnitario * item.cantidad))
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    if (venta.descuento > 0.0) Fila("Descuento", "-${money(venta.descuento)}", secundaria = true)
                    Fila("Total", money(venta.total), destacada = true)
                    if (cambio != null) {
                        Fila("Entregado en efectivo", money(venta.total + cambio), secundaria = true)
                    } else {
                        Fila("Forma de pago", venta.metodoPago.lowercase().replaceFirstChar { it.uppercase() }, secundaria = true)
                    }
                    venta.cliente?.let { Fila("Cliente", it.nombre, secundaria = true) }
                }

                Spacer(Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            val archivo = nuevoArchivoTicket()
                            generarTicketPDF(venta, archivo, negocio)
                            archivo.deleteOnExit()
                            abrirArchivoConViewer(archivo)
                        },
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { Text("Imprimir ticket") }
                    Button(
                        onClick = onCerrar,
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(colores.tertiary, colores.onTertiary),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f).height(52.dp).focusRequester(foco)
                    ) { Text("Siguiente venta") }
                }
            }
        }
    }
    LaunchedEffect(Unit) { foco.requestFocus() }
}

@Composable
private fun Fila(concepto: String, valor: String, destacada: Boolean = false, secundaria: Boolean = false) {
    val color = if (secundaria) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val peso = if (destacada) FontWeight.SemiBold else FontWeight.Normal
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            concepto,
            Modifier.weight(1f),
            color = color,
            fontWeight = peso,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium
        )
        Text(valor, color = color, fontWeight = peso, style = MaterialTheme.typography.bodyMedium)
    }
}
