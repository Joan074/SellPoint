package org.joan.project.pantallas.cobrar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun BarraCobro(
    subtotal: Double,
    descuentoPct: Double,
    descuentoEur: Double,
    descuentoCalculado: Double,
    total: Double,
    metodoPago: String,
    onMetodo: (String) -> Unit,
    efectivoEntregado: Double?,
    onEfectivo: (Double?) -> Unit,
    onAbrirDescuento: () -> Unit,
    onCobrar: () -> Unit,
    cobrarHabilitado: Boolean,
    isSmall: Boolean = false,
    pesoEfectivo: Float = 1f,  // ancho de la zona de efectivo respecto a la del total
    onFocoEfectivo: (Boolean) -> Unit = {}
) {
    var efectivoText by remember { mutableStateOf(efectivoEntregado?.let { importeEditable(it) } ?: "") }
    // Si el importe cambia desde fuera (otro ticket, un escaneo), el campo lo refleja
    LaunchedEffect(efectivoEntregado, efectivoText) {
        if (efectivoText.replace(',', '.').toDoubleOrNull() != efectivoEntregado) {
            efectivoText = efectivoEntregado?.let { importeEditable(it) } ?: ""
        }
    }

    val teal   = MaterialTheme.colorScheme.tertiary
    val onTeal = MaterialTheme.colorScheme.onTertiary

    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(if (isSmall) 8.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isSmall) 8.dp else 14.dp)
        ) {

            // ── ZONA IZQUIERDA: descuento + efectivo entregado ──
            Column(
                Modifier.weight(pesoEfectivo),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Subtotal
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Subtotal", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(money(subtotal), style = MaterialTheme.typography.bodySmall)
                }
                if (descuentoCalculado > 0.0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Descuento", style = MaterialTheme.typography.bodySmall, color = teal)
                        Text("-${money(descuentoCalculado)}", style = MaterialTheme.typography.bodySmall, color = teal)
                    }
                }

                // Botón descuento
                FilledTonalButton(
                    onClick = onAbrirDescuento,
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Default.LocalOffer, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    val resumen = when {
                        descuentoPct > 0 && descuentoEur > 0 -> "${"%.0f".format(descuentoPct)}% + ${money(descuentoEur)}"
                        descuentoPct > 0 -> "${"%.0f".format(descuentoPct)}%"
                        descuentoEur > 0 -> money(descuentoEur)
                        else -> "Aplicar descuento"
                    }
                    Text(resumen)
                }

                // Efectivo entregado (visible solo si método = EFECTIVO)
                AnimatedVisibility(metodoPago == "EFECTIVO") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = efectivoText,
                            onValueChange = { newText ->
                                val clean = newText.filter { it.isDigit() || it == '.' || it == ',' }
                                efectivoText = clean
                                onEfectivo(clean.replace(',', '.').toDoubleOrNull())
                            },
                            label = { Text(if (isSmall) "Entregado (€)" else "Efectivo entregado (€)") },
                            leadingIcon = { Icon(Icons.Default.Payments, null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().onFocusChanged { onFocoEfectivo(it.hasFocus) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        if (isSmall) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(listOf(5, 10), listOf(20, 50)).forEach { fila ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        fila.forEach { b ->
                                            AssistChip(
                                                onClick = {
                                                    val nuevo = (efectivoEntregado ?: 0.0) + b
                                                    onEfectivo(nuevo)
                                                    efectivoText = importeEditable(nuevo)
                                                },
                                                label = { Text("+$b€") },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                listOf(5, 10, 20, 50).forEach { b ->
                                    AssistChip(
                                        onClick = {
                                            val nuevo = (efectivoEntregado ?: 0.0) + b
                                            onEfectivo(nuevo)
                                            efectivoText = importeEditable(nuevo)
                                        },
                                        label = { Text("+$b€") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        val diff = (efectivoEntregado ?: 0.0) - total
                        if (efectivoEntregado != null) {
                            val (textoCambio, colorCambio) =
                                if (diff >= 0) "Cambio: ${money(diff)}" to Color(0xFF2E7D32)
                                else "Faltan: ${money(-diff)}" to MaterialTheme.colorScheme.error
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    textoCambio,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colorCambio
                                )
                            }
                        }
                    }
                }
            }

            // Separador vertical
            Box(
                Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )

            // ── ZONA DERECHA: total + métodos de pago + finalizar ──
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // TOTAL prominente en teal
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = teal.copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "TOTAL",
                            style = MaterialTheme.typography.labelMedium,
                            color = teal
                        )
                        Text(
                            money(total),
                            style = (if (isSmall) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall).copy(fontWeight = FontWeight.ExtraBold),
                            color = teal
                        )
                    }
                }

                // Métodos de pago — botones compactos
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        Triple("EFECTIVO", Icons.Default.Payments,    "Efectivo"),
                        Triple("TARJETA",  Icons.Default.CreditCard,  "Tarjeta"),
                        Triple("BIZUM",    Icons.Default.PhoneAndroid, "Bizum"),
                    ).forEach { (nombre, icono, label) ->
                        val selected = metodoPago == nombre
                        ElevatedButton(
                            onClick = { onMetodo(nombre) },
                            modifier = Modifier.weight(1f).height(if (isSmall) 52.dp else 44.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            colors = if (selected)
                                ButtonDefaults.elevatedButtonColors(containerColor = teal, contentColor = onTeal)
                            else
                                ButtonDefaults.elevatedButtonColors()
                        ) {
                            if (isSmall) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(icono, null, Modifier.size(16.dp))
                                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            } else {
                                Icon(icono, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // Botón finalizar — teal sólido
                Button(
                    onClick = onCobrar,
                    enabled = cobrarHabilitado,
                    modifier = Modifier.fillMaxWidth().height(if (isSmall) 36.dp else 44.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = teal, contentColor = onTeal)
                ) {
                    Icon(Icons.Default.Check, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Finalizar venta", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
