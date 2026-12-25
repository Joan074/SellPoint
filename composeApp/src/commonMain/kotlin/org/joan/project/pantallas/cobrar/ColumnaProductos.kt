package org.joan.project.pantallas.cobrar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.db.entidades.VentaResponse
import org.joan.project.items.AvisoCarga
import org.joan.project.scanner.platformSupportsCameraScanner

/** Productos que se ven con esa categoría y ese texto (nombre o código de barras). */
internal fun filtrarProductos(productos: List<ProductoResponse>, categoria: String?, query: String) =
    productos.filter {
        (categoria == null || it.categoria.nombre == categoria) &&
                (query.isBlank() || it.nombre.contains(query, true) || (it.codigoBarras ?: "").contains(query, true))
    }

/** Buscador, categorías y productos. */
@Composable
internal fun ColumnScope.ColumnaProductos(
    productos: List<ProductoResponse>,
    productosFiltrados: List<ProductoResponse>,
    ventas: List<VentaResponse>,
    query: String,
    onQuery: (String) -> Unit,
    focoBuscador: FocusRequester,
    onFocoBuscador: (Boolean) -> Unit,
    categoria: String?,
    onCategoria: (String?) -> Unit,
    errorCarga: String?,
    onReintentar: () -> Unit,
    onProducto: (ProductoResponse) -> Unit,
    isSmall: Boolean
) {
    val categorias = remember(productos) { productos.map { it.categoria.nombre }.distinct().sorted() }
    val catCounts = remember(productos) { productos.groupingBy { it.categoria.nombre }.eachCount() }
    val catImages = remember(productos) { productos.associate { it.categoria.nombre to it.categoria.imagenUrl } }

    // --- BUSCADOR (fijo arriba) ---
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            label = { Text("Buscar o escanear código") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Search
            ),
            modifier = Modifier.weight(1f).focusRequester(focoBuscador).onFocusChanged { onFocoBuscador(it.hasFocus) }
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton(onClick = { onQuery("") }) {
            Icon(Icons.Default.Clear, null)
        }
        // Camera button — only visible on Android (ML Kit); desktop uses keyboard scanner
        if (platformSupportsCameraScanner()) {
            Spacer(Modifier.width(4.dp))
            FilledTonalIconButton(onClick = { /* launch ML Kit scanner from androidMain */ }) {
                Icon(Icons.Default.CameraAlt, contentDescription = "Escanear con cámara")
            }
        }
    }

    Spacer(Modifier.height(6.dp))

    errorCarga?.let {
        AvisoCarga(it, onReintentar = onReintentar)
        Spacer(Modifier.height(6.dp))
    }

    // --- CATEGORÍAS ---
    Surface(
        tonalElevation = 2.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        val esAndroid = remember { platformSupportsCameraScanner() }
        if (esAndroid) {
            // Android: scroll horizontal táctil
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    CategoriaBoton(
                        nombre = "Todas",
                        count = productos.size,
                        imagenUrl = null,
                        selected = categoria == null,
                        isSmall = isSmall,
                        onClick = { onCategoria(null) }
                    )
                }
                items(categorias, key = { it }) { cat ->
                    CategoriaBoton(
                        nombre = cat,
                        count = catCounts[cat] ?: 0,
                        imagenUrl = catImages[cat],
                        selected = categoria == cat,
                        isSmall = isSmall,
                        onClick = { onCategoria(cat) }
                    )
                }
            }
        } else {
            // Desktop: wrap en múltiples filas
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                CategoriaBoton(
                    nombre = "Todas",
                    count = productos.size,
                    imagenUrl = null,
                    selected = categoria == null,
                    isSmall = isSmall,
                    onClick = { onCategoria(null) }
                )
                categorias.forEach { cat ->
                    CategoriaBoton(
                        nombre = cat,
                        count = catCounts[cat] ?: 0,
                        imagenUrl = catImages[cat],
                        selected = categoria == cat,
                        isSmall = isSmall,
                        onClick = { onCategoria(cat) }
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(6.dp))

    // --- VENTAS TOTALES DEL DÍA ---
    val totalHoy = ventas.sumOf { it.importeNeto }
    val numHoy = ventas.count { !it.anulada }
    Surface(
        tonalElevation = 3.dp,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Default.TrendingUp, null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Ventas hoy",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    "$numHoy ${if (numHoy == 1) "venta" else "ventas"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    money(totalHoy),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    Spacer(Modifier.height(6.dp))

    // --- PRODUCTOS (ocupa todo el espacio disponible) ---
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (isSmall) 120.dp else 160.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.weight(1f).fillMaxWidth()
    ) {
        items(productosFiltrados, key = { it.id }) { p ->
            ProductoCard(
                nombre = p.nombre,
                precio = p.precio,
                stock = p.stock,
                imagenUrl = p.imagenUrl,
                isSmall = isSmall,
                onClick = { onProducto(p) }
            )
        }
    }
}

@Composable
private fun CategoriaBoton(
    nombre: String,
    count: Int,
    imagenUrl: String?,
    selected: Boolean,
    isSmall: Boolean,
    onClick: () -> Unit
) {
    val cardH = if (isSmall) 64.dp else 80.dp
    val imgH  = if (isSmall) 32.dp else 44.dp
    val cardW = if (isSmall) 80.dp else 100.dp
    val teal  = MaterialTheme.colorScheme.tertiary

    Card(
        modifier = Modifier.width(cardW).height(cardH).clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) teal.copy(alpha = 0.18f)
                             else MaterialTheme.colorScheme.surface
        ),
        border = if (selected)
            androidx.compose.foundation.BorderStroke(2.dp, teal)
        else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (imagenUrl != null) {
                SubcomposeAsyncImage(
                    model = imagenUrl,
                    contentDescription = nombre,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .height(imgH)
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small),
                    loading = {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
                    },
                    error = {
                        Box(
                            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Category, null, modifier = Modifier.size(20.dp)) }
                    }
                )
                Spacer(Modifier.height(2.dp))
            } else {
                Icon(
                    Icons.Default.Category,
                    contentDescription = null,
                    modifier = Modifier.size(if (isSmall) 22.dp else 28.dp),
                    tint = if (selected) teal else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(
                nombre,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) teal else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
            Text(
                "($count)",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) teal.copy(alpha = 0.8f)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ProductoCard(
    nombre: String,
    precio: Double,
    stock: Int,
    imagenUrl: String?,
    isSmall: Boolean = false,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (isSmall) 110.dp else 150.dp)
            .clickable { onClick() },
        elevation = CardDefaults.elevatedCardElevation(if (isSmall) 2.dp else 4.dp)
    ) {
        Column(
            Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SubcomposeAsyncImage(
                model = when {
                    imagenUrl == null -> null
                    else -> imagenUrl
                },
                contentDescription = nombre,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .height(if (isSmall) 45.dp else 75.dp)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium),
                loading = {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(modifier = Modifier.size(20.dp)) }
                },
                error = {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.ImageNotSupported, null) }
                }
            )
            Spacer(Modifier.height(4.dp))
            Text(nombre, maxLines = 1, style = MaterialTheme.typography.bodySmall)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(money(precio), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                if (stock <= 3) {
                    AssistChip(
                        onClick = {},
                        label = { Text(if (stock <= 0) "Sin stock" else "Quedan $stock", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }
    }
}
