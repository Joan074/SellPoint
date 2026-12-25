package org.joan.project.pantallas

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.EmpleadoRequest
import org.joan.project.db.entidades.EmpleadoResponse
import org.joan.project.db.entidades.LONGITUD_MINIMA_CONTRASENA
import org.joan.project.viewmodel.AuthViewModel
import org.joan.project.viewmodel.EmpleadoViewModel
import org.koin.compose.koinInject

private val ROLES = listOf("CAJERO" to "Cajero", "ADMIN" to "Administrador")

/** Solo para administradores. [onSesionCerrada] se llama si cambian su propia contraseña. */
@Composable
fun PantallaEmpleados(
    authViewModel: AuthViewModel = koinInject(),
    empleadoViewModel: EmpleadoViewModel = koinInject(),
    onSesionCerrada: () -> Unit,
    onVolverClick: () -> Unit
) {
    val token = authViewModel.token.collectAsState().value.orEmpty()
    val yo = authViewModel.currentUser.collectAsState().value?.id
    val scope = rememberCoroutineScope()

    var empleados by remember { mutableStateOf<List<EmpleadoResponse>>(emptyList()) }
    var cargando by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var mostrarForm by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<EmpleadoResponse?>(null) }

    suspend fun cargar() {
        cargando = true
        error = null
        try {
            empleados = empleadoViewModel.listar(token)
        } catch (e: Exception) {
            error = e.message ?: "Error al cargar los empleados"
        } finally {
            cargando = false
        }
    }

    LaunchedEffect(token) { cargar() }

    if (mostrarForm) {
        val empleado = editando
        EmpleadoFormDialog(
            empleado = empleado,
            esPropio = empleado != null && empleado.id == yo,
            onCerrar = { mostrarForm = false },
            onGuardar = { request ->
                empleadoViewModel.guardar(token, empleado?.id, request)
                mostrarForm = false
                // El servidor cierra las sesiones de quien cambia de contraseña
                if (empleado != null && empleado.id == yo && request.contraseña != null) onSesionCerrada()
                else scope.launch { cargar() }
            },
            onEliminar = {
                empleadoViewModel.eliminar(token, empleado!!.id)
                mostrarForm = false
                scope.launch { cargar() }
            }
        )
    }

    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onVolverClick) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Volver")
            }
            Text(
                "Empleados",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f).padding(start = 4.dp)
            )
            FilledTonalIconButton(onClick = { editando = null; mostrarForm = true }) {
                Icon(Icons.Outlined.PersonAdd, contentDescription = "Nuevo empleado")
            }
        }
        Spacer(Modifier.height(12.dp))
        if (cargando) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { scope.launch { cargar() } }) { Text("Reintentar") }
        }

        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            empleados.forEach { empleado ->
                ElevatedCard(
                    onClick = { editando = empleado; mostrarForm = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (empleado.id == yo) "${empleado.nombre} (tú)" else empleado.nombre,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Usuario: ${empleado.usuario}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            ROLES.toMap()[empleado.rol.uppercase()] ?: empleado.rol,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmpleadoFormDialog(
    empleado: EmpleadoResponse?,
    esPropio: Boolean,
    onCerrar: () -> Unit,
    onGuardar: suspend (EmpleadoRequest) -> Unit,
    onEliminar: suspend () -> Unit
) {
    val scope = rememberCoroutineScope()
    var nombre by remember { mutableStateOf(empleado?.nombre.orEmpty()) }
    var usuario by remember { mutableStateOf(empleado?.usuario.orEmpty()) }
    var rol by remember { mutableStateOf(empleado?.rol?.uppercase() ?: "CAJERO") }
    var clave by remember { mutableStateOf("") }
    var repetida by remember { mutableStateOf("") }
    var verClave by remember { mutableStateOf(false) }
    var confirmarBaja by remember { mutableStateOf(false) }
    var ocupado by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun lanzar(accion: suspend () -> Unit) {
        if (ocupado) return
        ocupado = true
        error = null
        scope.launch {
            try {
                accion()
            } catch (e: Exception) {
                error = e.message ?: "No se pudo guardar"
            } finally {
                ocupado = false
            }
        }
    }

    // Al editar, dejar la contraseña vacía significa conservar la actual
    val problemaClave = when {
        clave.isEmpty() && repetida.isEmpty() -> null
        clave.length < LONGITUD_MINIMA_CONTRASENA -> "Mínimo $LONGITUD_MINIMA_CONTRASENA caracteres"
        clave != repetida -> "Las contraseñas no coinciden"
        else -> null
    }
    val valido = nombre.isNotBlank() && usuario.isNotBlank() && problemaClave == null &&
        (empleado != null || clave.isNotEmpty())

    AlertDialog(
        onDismissRequest = { if (!ocupado) onCerrar() },
        title = { Text(if (empleado == null) "Nuevo empleado" else "Editar empleado") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(nombre, { nombre = it.take(255) }, label = { Text("Nombre*") }, singleLine = true)
                OutlinedTextField(usuario, { usuario = it.take(255) }, label = { Text("Usuario*") }, singleLine = true)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ROLES.forEach { (valor, etiqueta) ->
                        FilterChip(
                            selected = rol == valor,
                            enabled = !esPropio,
                            onClick = { rol = valor },
                            label = { Text(etiqueta) }
                        )
                    }
                }
                if (esPropio) Text("No puedes cambiar tu propio rol.", style = MaterialTheme.typography.bodySmall)

                val oculta = if (verClave) VisualTransformation.None else PasswordVisualTransformation()
                val teclado = KeyboardOptions(keyboardType = KeyboardType.Password)
                OutlinedTextField(
                    clave, { clave = it },
                    label = { Text(if (empleado == null) "Contraseña*" else "Nueva contraseña") },
                    singleLine = true,
                    visualTransformation = oculta,
                    keyboardOptions = teclado,
                    trailingIcon = {
                        IconButton(onClick = { verClave = !verClave }) {
                            Icon(
                                if (verClave) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (verClave) "Ocultar contraseña" else "Mostrar contraseña"
                            )
                        }
                    }
                )
                OutlinedTextField(
                    repetida, { repetida = it },
                    label = { Text("Repetir contraseña") },
                    singleLine = true,
                    visualTransformation = oculta,
                    keyboardOptions = teclado
                )
                when {
                    problemaClave != null -> Text(problemaClave, color = MaterialTheme.colorScheme.error)
                    empleado == null -> {}
                    clave.isEmpty() -> Text(
                        "Déjala vacía para conservar la actual.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    else -> Text(
                        if (esPropio) "Al guardar tendrás que volver a iniciar sesión."
                        else "Al guardar se cerrarán sus sesiones abiertas.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = valido && !ocupado,
                onClick = {
                    lanzar { onGuardar(EmpleadoRequest(nombre.trim(), usuario.trim(), clave.ifEmpty { null }, rol)) }
                }
            ) { Text("Guardar") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (empleado != null && !esPropio) TextButton(
                    enabled = !ocupado,
                    onClick = { if (confirmarBaja) lanzar(onEliminar) else confirmarBaja = true }
                ) {
                    Text(
                        if (confirmarBaja) "Confirmar eliminación" else "Eliminar",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedButton(enabled = !ocupado, onClick = onCerrar) { Text("Cancelar") }
            }
        }
    )
}
