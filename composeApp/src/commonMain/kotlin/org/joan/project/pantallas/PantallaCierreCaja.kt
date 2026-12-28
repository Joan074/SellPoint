package org.joan.project.pantallas

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.joan.project.db.entidades.CierreCajaResponse
import org.joan.project.pantallas.caja.CerrarCaja
import org.joan.project.pantallas.caja.HistorialCaja
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.CajaViewModel
import org.joan.project.viewmodel.NegocioViewModel
import org.joan.project.visual.abrirArchivoConViewer
import org.joan.project.visual.generarPdfCierre
import org.joan.project.visual.generarPdfCierres
import org.joan.project.visual.seleccionarRutaPdf
import org.koin.compose.koinInject
import java.io.File

/** Cerrar la caja y, para el administrador, consultar los cierres anteriores. */
@Composable
fun PantallaCierreCaja(
    authViewModel: AuthViewModel = koinInject(),
    cajaViewModel: CajaViewModel = koinInject(),
    negocioViewModel: NegocioViewModel = koinInject(),
    onVolverClick: () -> Unit
) {
    val sesion by authViewModel.token.collectAsState()
    val token = sesion.orEmpty()
    val negocio by negocioViewModel.datos.collectAsState()
    var historial by remember { mutableStateOf(false) }
    var intento by remember { mutableStateOf(0) }
    var errorPdf by remember { mutableStateOf<String?>(null) }

    fun guardarPdf(generar: (ruta: String) -> Unit) {
        errorPdf = null
        val ruta = seleccionarRutaPdf() ?: return
        try {
            generar(ruta)
            abrirArchivoConViewer(File(ruta))
        } catch (e: Exception) {
            errorPdf = "No se ha podido guardar el PDF. Si lo tienes abierto, ciérralo y prueba otra vez."
        }
    }
    val pdfDeUno = { cierre: CierreCajaResponse -> guardarPdf { generarPdfCierre(it, negocio.nombre, cierre) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val ancha = maxWidth >= 900.dp
        val margen = if (maxWidth < 600.dp) 12.dp else 24.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = 8.dp, end = margen, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onVolverClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                Text(
                    "Cierre de caja", Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold
                )
                IconButton(onClick = { intento++ }) { Icon(Icons.Default.Refresh, "Actualizar") }
            }
            if (authViewModel.esAdmin) TabRow(
                selectedTabIndex = if (historial) 1 else 0, divider = {}, modifier = Modifier.padding(horizontal = margen).widthIn(max = 360.dp),
                containerColor = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground
            ) {
                Tab(!historial, { historial = false }, text = { Text("Cerrar caja") })
                Tab(historial, { historial = true }, text = { Text("Historial") })
            }
            HorizontalDivider()
            errorPdf?.let { Text(it, Modifier.padding(horizontal = margen, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }

            if (historial) HistorialCaja(
                token, cajaViewModel, intento, ancha, margen,
                onReintentar = { intento++ },
                onPdf = pdfDeUno,
                onPdfMes = { mes, cierres -> guardarPdf { generarPdfCierres(it, negocio.nombre, mes, cierres) } }
            ) else CerrarCaja(token, cajaViewModel, intento, ancha, margen, onReintentar = { intento++ }, onPdf = pdfDeUno)
        }
    }
}
