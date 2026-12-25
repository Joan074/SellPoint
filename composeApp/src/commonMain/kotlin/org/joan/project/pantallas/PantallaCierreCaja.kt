package org.joan.project.pantallas

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.CalculoVenta
import org.joan.project.db.entidades.CierreCajaRequest
import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.db.entidades.ResumenCajaResponse
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.CajaViewModel
import org.koin.compose.koinInject

private fun euros(importe: Double) = "%.2f €".format(importe)
private fun fechaCorta(iso: String) = "${iso.substring(8, 10)}/${iso.substring(5, 7)}/${iso.take(4)} ${iso.substring(11, 16)}"
private fun importe(texto: String): Double? = texto.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }

@Composable
fun PantallaCierreCaja(
    authViewModel: AuthViewModel = koinInject(),
    cajaViewModel: CajaViewModel = koinInject(),
    onVolverClick: () -> Unit
) {
    val token = authViewModel.token.value.orEmpty()
    val scope = rememberCoroutineScope()

    var resumen by remember { mutableStateOf<ResumenCajaResponse?>(null) }
    var historial by remember { mutableStateOf<List<CierreCajaResponse>>(emptyList()) }
    var fondo by remember { mutableStateOf("") }
    var contado by remember { mutableStateOf("") }
    var nota by remember { mutableStateOf("") }
    var ocupado by remember { mutableStateOf(false) }
    var confirmar by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun ejecutar(accion: suspend () -> Unit) {
        if (ocupado) return
        ocupado = true
        error = null
        scope.launch {
            try {
                accion()
                resumen = cajaViewModel.resumenActual(token)
                historial = cajaViewModel.historial(token)
            } catch (e: Exception) {
                error = e.message ?: "Error al consultar la caja"
            } finally {
                ocupado = false
            }
        }
    }

    LaunchedEffect(token) { ejecutar {} }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onVolverClick) { Icon(Icons.Default.ArrowBack, contentDescription = "Volver") }
            Text(
                "Cierre de caja",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(enabled = !ocupado, onClick = { ejecutar {} }) {
                Icon(Icons.Default.Refresh, contentDescription = "Actualizar")
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (ocupado) LinearProgressIndicator(Modifier.fillMaxWidth())

        resumen?.let { r ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Desde ${fechaCorta(r.desde)}", style = MaterialTheme.typography.titleMedium)
                    Fila("Ventas", "${r.numeroVentas}")
                    Fila("Efectivo", euros(r.efectivo))
                    Fila("Tarjeta", euros(r.tarjeta))
                    Fila("Bizum", euros(r.bizum))
                    if (r.anulado > 0) Fila("Anulado (ya descontado)", euros(r.anulado))
                    if (r.devuelto > 0) Fila("Devuelto (ya descontado)", euros(r.devuelto))
                    HorizontalDivider()
                    Fila("Total", euros(r.total), negrita = true)
                }
            }

            val teclado = KeyboardOptions(keyboardType = KeyboardType.Number)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    fondo, { fondo = it }, Modifier.weight(1f),
                    label = { Text("Fondo inicial (€)") }, singleLine = true, keyboardOptions = teclado
                )
                OutlinedTextField(
                    contado, { contado = it }, Modifier.weight(1f),
                    label = { Text("Efectivo contado (€)") }, singleLine = true, keyboardOptions = teclado
                )
            }
            val fondoNum = importe(fondo)
            val contadoNum = importe(contado)
            if (fondoNum != null && contadoNum != null) {
                val esperado = CalculoVenta.aCentimos(fondoNum) + CalculoVenta.aCentimos(r.efectivo)
                val diferencia = CalculoVenta.aCentimos(contadoNum) - esperado
                Fila("Debería haber", euros(CalculoVenta.aEuros(esperado)))
                Text(
                    when {
                        diferencia == 0L -> "La caja cuadra"
                        diferencia > 0 -> "Sobran ${euros(CalculoVenta.aEuros(diferencia))}"
                        else -> "Faltan ${euros(CalculoVenta.aEuros(-diferencia))}"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (diferencia == 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
            OutlinedTextField(
                nota, { nota = it.take(500) }, Modifier.fillMaxWidth(),
                label = { Text("Nota (opcional)") }, singleLine = true
            )
            Button(
                enabled = !ocupado && fondoNum != null && contadoNum != null,
                onClick = { confirmar = true },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Cerrar caja") }

            if (confirmar && fondoNum != null && contadoNum != null) {
                AlertDialog(
                    onDismissRequest = { confirmar = false },
                    title = { Text("Cerrar caja") },
                    text = { Text("El cierre queda registrado y no se puede modificar. Empezará un periodo nuevo.") },
                    confirmButton = {
                        Button(onClick = {
                            confirmar = false
                            ejecutar {
                                cajaViewModel.cerrar(token, CierreCajaRequest(fondoNum, contadoNum, nota.ifBlank { null }))
                                fondo = ""; contado = ""; nota = ""
                            }
                        }) { Text("Cerrar caja") }
                    },
                    dismissButton = { OutlinedButton(onClick = { confirmar = false }) { Text("Cancelar") } }
                )
            }
        }

        if (historial.isNotEmpty()) {
            Text("Cierres anteriores", style = MaterialTheme.typography.titleMedium)
            historial.forEach { c ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${fechaCorta(c.resumen.hasta)} · ${c.empleado}", fontWeight = FontWeight.Medium)
                        Fila("Total vendido", euros(c.resumen.total))
                        Fila("Efectivo esperado / contado", "${euros(c.efectivoEsperado)} / ${euros(c.efectivoContado)}")
                        if (c.diferencia != 0.0) Fila("Diferencia", euros(c.diferencia))
                        c.nota?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Fila(etiqueta: String, valor: String, negrita: Boolean = false) {
    val peso = if (negrita) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(etiqueta, fontWeight = peso)
        Text(valor, fontWeight = peso)
    }
}
