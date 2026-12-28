package org.joan.project.pantallas.caja

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.*
import org.joan.project.items.AvisoCarga
import org.joan.project.items.cuantasVentas
import org.joan.project.pantallas.cobrar.importeEditable
import org.joan.project.pantallas.cobrar.money
import org.joan.project.pantallas.productos.leerPrecio
import org.joan.project.pantallas.reportes.*
import org.joan.project.sinconexion.VentasSinConexion
import org.joan.project.viewmodel.CajaViewModel
import org.joan.project.visual.pdfDisponible
import org.koin.compose.koinInject
import java.util.UUID

/** A la izquierda lo que debería haber en el cajón y a la derecha lo que hay. */
@Composable
internal fun CerrarCaja(
    token: String, caja: CajaViewModel, intento: Int, ancha: Boolean, margen: Dp,
    onReintentar: () -> Unit, onPdf: (CierreCajaResponse) -> Unit, cola: VentasSinConexion = koinInject()
) {
    val scope = rememberCoroutineScope()
    val pendientes by cola.pendientes.collectAsState()
    val enviadas by cola.enviadas.collectAsState()
    val porEnviar = pendientes.count { it.rechazo == null }
    val porRevisar = pendientes.filter { it.rechazo != null }
    var resumen by remember { mutableStateOf<ResumenCajaResponse?>(null) }
    var errorCarga by remember { mutableStateOf<String?>(null) }
    var errorCierre by remember { mutableStateOf<String?>(null) }
    var ocupado by remember { mutableStateOf(false) }
    var confirmando by remember { mutableStateOf(false) }
    var apuntando by remember { mutableStateOf<Boolean?>(null) } // true si entra dinero, false si sale
    var cerrado by remember { mutableStateOf<CierreCajaResponse?>(null) }

    // Null mientras nadie los toca: el fondo viene del cierre anterior y para mañana se propone el mismo
    var fondoEscrito by remember { mutableStateOf<String?>(null) }
    var siguienteEscrito by remember { mutableStateOf<String?>(null) }
    var contado by remember { mutableStateOf("") }
    var nota by remember { mutableStateOf("") }

    suspend fun cargar() {
        errorCarga = null
        try {
            val nuevo = caja.resumenActual(token)
            // Si alguien ha cerrado mientras tanto, lo escrito era para la caja anterior
            if (resumen != null && resumen?.desde != nuevo.desde) {
                fondoEscrito = null; siguienteEscrito = null; contado = ""; nota = ""
            }
            resumen = nuevo
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorCarga = "No se ha podido consultar la caja. ${e.message.orEmpty()}".trim()
        }
    }
    LaunchedEffect(token, intento, enviadas) { cargar() }

    val r = resumen
    if (r == null) {
        if (errorCarga != null) AvisoCarga(errorCarga!!, onReintentar, Modifier.padding(margen))
        else Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }

    val fondoTexto = fondoEscrito ?: r.fondoAnterior?.let(::importeEditable).orEmpty()
    val siguienteTexto = siguienteEscrito ?: fondoTexto
    val fondo = leerPrecio(fondoTexto)
    val hay = leerPrecio(contado)
    val siguiente = leerPrecio(siguienteTexto)
    val dejaDeMas = hay != null && siguiente != null && siguiente > hay

    fun cerrar() {
        if (ocupado || porEnviar > 0 || fondo == null || hay == null || siguiente == null) return
        val request = CierreCajaRequest(fondo, hay, nota.ifBlank { null }, siguiente, r.marca)
        ocupado = true
        errorCierre = null
        scope.launch {
            try {
                cerrado = caja.cerrar(token, request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorCierre = e.message ?: "No se ha podido cerrar la caja"
            }
            // También si falla: puede haber cifras nuevas, o haberse guardado sin que llegara la respuesta
            cargar()
            ocupado = false
        }
    }

    apuntando?.let { entrada ->
        DialogoMovimiento(
            entrada, onCerrar = { apuntando = null },
            onGuardar = { request ->
                try { caja.apuntar(token, request) } finally { cargar() }
            }
        )
    }
    if (confirmando && fondo != null && hay != null && siguiente != null) AlertDialog(
        onDismissRequest = { confirmando = false },
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("¿Cerrar la caja?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(textoDiferencia(diferencia(r, fondo, hay)), fontWeight = FontWeight.SemiBold)
                Text("Retiras ${money(restar(hay, siguiente))} y dejas ${money(siguiente)} en el cajón.")
                TextoSuave("El cierre queda guardado y ya no se puede cambiar.")
            }
        },
        confirmButton = { Button(onClick = { confirmando = false; cerrar() }) { Text("Sí, cerrar") } },
        dismissButton = { OutlinedButton(onClick = { confirmando = false }) { Text("Cancelar") } }
    )
    cerrado?.let { c ->
        AlertDialog(
            onDismissRequest = { cerrado = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Caja cerrada") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(textoDiferencia(c.diferencia), color = colorDiferencia(c.diferencia), fontWeight = FontWeight.SemiBold)
                    c.retirado?.let { Fila("Retira", money(it), destacada = true) }
                    c.fondoSiguiente?.let { Fila("Deja en el cajón", money(it)) }
                }
            },
            confirmButton = { Button(onClick = { cerrado = null }) { Text("Hecho") } },
            dismissButton = if (pdfDisponible) ({ OutlinedButton(onClick = { onPdf(c) }) { Text("Guardar PDF") } }) else null
        )
    }

    val izquierda: @Composable ColumnScope.() -> Unit = {
        Tarjeta("Lo que debería haber en el cajón", explicacion = "Desde el ${fechaHora(r.desde)}") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (fondoEscrito == null && r.fondoAnterior != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Fondo inicial")
                    TextButton(onClick = { fondoEscrito = fondoTexto }) { Text("Cambiar") }
                    Spacer(Modifier.weight(1f))
                    Text(money(r.fondoAnterior!!))
                } else CampoImporte("Fondo inicial", fondoTexto, { fondoEscrito = it })
                Fila("Cobrado en efectivo", money(r.efectivo))
                if (r.entradas > 0) Fila("Entradas", money(r.entradas))
                if (r.salidas > 0) Fila("Salidas", money(-r.salidas))
                HorizontalDivider(color = COLOR_REJILLA)
                Fila("Debería haber", fondo?.let { money(r.efectivoEsperado(it)) } ?: "Falta el fondo", destacada = true)
            }
        }
        Tarjeta("Entradas y salidas", explicacion = "Dinero que se mete o se saca del cajón sin ser una venta") {
            r.movimientos.forEach { MovimientoCaja(it) }
            if (r.movimientos.isNotEmpty()) Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { apuntando = false }, enabled = !ocupado) { Text("Sacar dinero") }
                OutlinedButton(onClick = { apuntando = true }, enabled = !ocupado) { Text("Meter dinero") }
            }
        }
        Tarjeta("Todo lo cobrado", explicacion = plural(r.numeroVentas, "venta", "ventas")) { Cobrado(r) }
    }
    val derecha: @Composable ColumnScope.() -> Unit = {
        Tarjeta("Lo que hay", explicacion = "Cuenta todo el dinero del cajón, con el fondo incluido") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                CampoImporte("Efectivo contado", contado, { contado = it })
                val dif = if (fondo != null && hay != null) diferencia(r, fondo, hay) else null
                Text(
                    dif?.let(::textoDiferencia) ?: "Al escribirlo verás aquí si cuadra",
                    style = if (dif == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.headlineSmall,
                    fontWeight = if (dif == null) FontWeight.Normal else FontWeight.SemiBold,
                    color = dif?.let { colorDiferencia(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(color = COLOR_REJILLA)
                CampoImporte(
                    "Dejar en el cajón para mañana", siguienteTexto, { siguienteEscrito = it },
                    error = "No puede ser más de lo que has contado".takeIf { dejaDeMas }
                )
                if (hay != null && siguiente != null && !dejaDeMas) Fila("A retirar", money(restar(hay, siguiente)), destacada = true)
                OutlinedTextField(nota, { nota = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("Nota (opcional)") }, singleLine = true)
                errorCierre?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (porEnviar > 0) Text(
                    "Hay ${cuantasVentas(porEnviar)} por enviar. Podrás cerrar la caja en cuanto se envíen, para que cuadre.",
                    color = MaterialTheme.colorScheme.error
                )
                if (porRevisar.isNotEmpty()) Text(
                    "Hay ${cuantasVentas(porRevisar.size)} por revisar (${money(porRevisar.sumOf { it.venta.total })}) que no entran en este cierre.",
                    color = MaterialTheme.colorScheme.error
                )
                Button(
                    onClick = { confirmando = true }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.small,
                    enabled = !ocupado && porEnviar == 0 && fondo != null && hay != null && siguiente != null && !dejaDeMas
                ) { Text(if (ocupado) "Cerrando…" else "Cerrar caja") }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = margen, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        errorCarga?.let { AvisoCarga(it, onReintentar) }
        if (ancha) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp), content = izquierda)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp), content = derecha)
        } else {
            izquierda()
            derecha()
        }
    }
}

@Composable
private fun CampoImporte(etiqueta: String, valor: String, onCambio: (String) -> Unit, modifier: Modifier = Modifier, error: String? = null) {
    val ilegible = valor.isNotBlank() && leerPrecio(valor) == null
    val aviso = if (ilegible) "Escribe un importe, por ejemplo 120,50" else error
    OutlinedTextField(
        valor, onCambio, modifier.fillMaxWidth(), label = { Text(etiqueta) }, suffix = { Text("€") }, singleLine = true,
        isError = aviso != null, supportingText = aviso?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogoMovimiento(entrada: Boolean, onCerrar: () -> Unit, onGuardar: suspend (MovimientoCajaRequest) -> Unit) {
    val scope = rememberCoroutineScope()
    val clave = remember { UUID.randomUUID().toString() }
    var importe by remember { mutableStateOf("") }
    var motivo by remember { mutableStateOf("") }
    var guardando by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val valor = leerPrecio(importe)?.takeIf { it > 0 }

    AlertDialog(
        onDismissRequest = { if (!guardando) onCerrar() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (entrada) "Meter dinero en la caja" else "Sacar dinero de la caja") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CampoImporte("Importe", importe, { importe = it })
                OutlinedTextField(motivo, { motivo = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Motivo") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (if (entrada) listOf("Cambio", "Aportación") else listOf("Pago a proveedor", "Compra para la tienda", "Retirada")).forEach {
                        FilterChip(motivo == it, { motivo = it }, { Text(it) })
                    }
                }
                TextoSuave("Queda apuntado con tu nombre y no se puede borrar. Si te equivocas, apunta lo contrario.")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = !guardando && valor != null && motivo.isNotBlank(),
                onClick = {
                    guardando = true
                    error = null
                    scope.launch {
                        try {
                            onGuardar(MovimientoCajaRequest(entrada, valor!!, motivo.trim(), clave))
                            onCerrar()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: "No se ha podido apuntar"
                        } finally {
                            guardando = false
                        }
                    }
                }
            ) { Text("Apuntar") }
        },
        dismissButton = { OutlinedButton(onClick = onCerrar, enabled = !guardando) { Text("Cancelar") } }
    )
}
