package org.joan.project

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.joan.project.db.entidades.EmpleadoResponse
import org.joan.project.items.AvisoVentasPendientes
import org.joan.project.pantallas.*
import org.joan.project.pantallas.productos.EstadoProductos
import org.joan.project.sinconexion.VentasSinConexion
import org.joan.project.ui.BotonAtras
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.CategoriaViewModel
import org.joan.project.viewmodel.ClienteViewModel
import org.joan.project.viewmodel.NegocioViewModel
import org.joan.project.viewmodel.ProductoViewModel
import org.joan.project.viewmodel.ProveedorViewModel
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPrincipal(
    currentUser: EmpleadoResponse,
    onLogout: () -> Unit
) {
    val authViewModel: AuthViewModel = koinInject()
    val productoViewModel: ProductoViewModel = koinInject()
    val proveedorViewModel: ProveedorViewModel = koinInject()
    val categoriaViewModel: CategoriaViewModel = koinInject()
    val negocioViewModel: NegocioViewModel = koinInject()
    val clienteViewModel: ClienteViewModel = koinInject()

    val cola: VentasSinConexion = koinInject()
    val token by authViewModel.token.collectAsState()

    // Mientras haya sesión, lo pendiente se va enviando solo esté en la pantalla que esté
    LaunchedEffect(token) {
        val sesion = token ?: return@LaunchedEffect
        while (true) {
            try {
                cola.enviar(sesion)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace() // p. ej. el disco; lo guardado sigue ahí para el próximo intento
            }
            delay(15_000)
        }
    }

    var pantalla by remember { mutableStateOf<Pantalla>(Pantalla.Inicio) }
    val estadoProductos = remember { EstadoProductos() }

    // En Inicio no se toca: ahí «atrás» sale de la app, como en cualquier otra
    BotonAtras(activo = pantalla != Pantalla.Inicio && pantalla != Pantalla.Login) {
        pantalla = if (pantalla is Pantalla.Crear || pantalla is Pantalla.Editar) Pantalla.Listado else Pantalla.Inicio
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
    val isMobile = maxWidth < 600.dp
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "SellPoint TPV",
                        style = if (isMobile) MaterialTheme.typography.titleSmall
                                else MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    Text(currentUser.nombre, modifier = Modifier.padding(end = 16.dp))
                    IconButton(onClick = onLogout) {
                        Icon(Icons.Default.Logout, contentDescription = "Cerrar sesión")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {

            Column(Modifier.fillMaxSize()) {
            AvisoVentasPendientes(cola, token)
            Crossfade(targetState = pantalla, modifier = Modifier.weight(1f), label = "PantallaTransition") { actual ->
                when (actual) {
                    Pantalla.Login -> PantallaLogin(
                        onLoginSuccess = { pantalla = Pantalla.Inicio }
                    )

                    Pantalla.Inicio -> PantallaInicioRoute(
                        onSeleccion = { pantalla = it },
                        onCerrarSesion = {
                            authViewModel.logout()
                            pantalla = Pantalla.Login
                        },
                        onAjustesClick = { pantalla = Pantalla.AjustesNegocio }
                    )


                    Pantalla.Listado -> PantallaProductos(
                        authViewModel = authViewModel,
                        productoViewModel = productoViewModel,
                        estado = estadoProductos,
                        onCrearProductoClick = { pantalla = Pantalla.Crear(it) },
                        onVolverClick = { pantalla = Pantalla.Inicio },
                        onEditarProductoClick = { pantalla = Pantalla.Editar(it) }
                    )
                    is Pantalla.Crear, is Pantalla.Editar -> PantallaFichaProducto(
                        productoInicial = (actual as? Pantalla.Editar)?.producto,
                        codigoInicial = (actual as? Pantalla.Crear)?.codigoBarras,
                        token = authViewModel.token.value ?: "",
                        productoViewModel = productoViewModel,
                        categoriaViewModel = categoriaViewModel,
                        proveedorViewModel = proveedorViewModel,
                        onGuardado = {
                            productoViewModel.cargarProductos(authViewModel.token.value ?: "")
                            pantalla = Pantalla.Listado
                        },
                        onVolverClick = { pantalla = Pantalla.Listado }
                    )
                    Pantalla.Cobrar -> PantallaCobrar(
                        authViewModel = authViewModel,
                        productoViewModel = productoViewModel,
                        onVolverClick = { pantalla = Pantalla.Inicio }
                    )
                    Pantalla.Proveedores -> PantallaProveedores(
                        proveedorViewModel = proveedorViewModel,
                        onVolverClick = { pantalla = Pantalla.Inicio }
                    )


                    Pantalla.AjustesNegocio -> PantallaAjustesNegocio(
                        negocioViewModel = negocioViewModel,
                        onVolverClick = { pantalla = Pantalla.Inicio }
                    )

                    Pantalla.CierreCaja -> PantallaCierreCaja(onVolverClick = { pantalla = Pantalla.Inicio })

                    Pantalla.Empleados -> PantallaEmpleados(
                        onSesionCerrada = onLogout,
                        onVolverClick = { pantalla = Pantalla.Inicio }
                    )

                    Pantalla.Clientes -> PantallaClientes(
                        authViewModel   = authViewModel,
                        clienteViewModel = clienteViewModel,
                        onVolverClick   = { pantalla = Pantalla.Inicio }
                    )
                    Pantalla.ReporteVentas -> PantallaReporteVentas(
                        onVolverClick = { pantalla = Pantalla.Inicio }
                    )
                }
            }
            }
        }
    }
    } // BoxWithConstraints
}
