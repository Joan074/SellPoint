package org.joan.project.viewmodel

import com.russhwolf.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.joan.project.db.entidades.EmpleadoResponse
import org.joan.project.service.AuthService
import org.joan.project.service.SesionCaducada

private const val KEY_TOKEN    = "auth_token"
private const val KEY_USER_ID  = "auth_user_id"
private const val KEY_USER_NOM = "auth_user_nombre"
private const val KEY_USER_USR = "auth_user_usuario"
private const val KEY_USER_ROL = "auth_user_rol"

class AuthViewModel(
    private val authService: AuthService,
    private val settings: Settings,
    sesionCaducada: SesionCaducada
) {
    private val _loginState  = MutableStateFlow<LoginState>(LoginState.Idle)
    val loginState: StateFlow<LoginState> = _loginState

    private val _currentUser = MutableStateFlow<EmpleadoResponse?>(null)
    val currentUser: StateFlow<EmpleadoResponse?> = _currentUser

    private val _token = MutableStateFlow<String?>(null)
    val token: StateFlow<String?> = _token

    /** Solo decide qué se muestra; quien aplica los permisos es el servidor. */
    val esAdmin: Boolean get() = _currentUser.value?.rol.equals("ADMIN", ignoreCase = true)

    private val scope = CoroutineScope(Dispatchers.Default)

    init {
        // Un 401 de una petición antigua no debe cerrar la sesión que se haya abierto después
        sesionCaducada.alRechazar = { rechazado ->
            if (rechazado == _token.value) {
                olvidarSesion()
                _loginState.value = LoginState.Caducada
            }
        }

        // Restore persisted session so validateSession() can run without login
        val savedToken = settings.getStringOrNull(KEY_TOKEN)
        if (savedToken != null) {
            _token.value = savedToken
            _currentUser.value = EmpleadoResponse(
                id      = settings.getIntOrNull(KEY_USER_ID)      ?: 0,
                nombre  = settings.getStringOrNull(KEY_USER_NOM)  ?: "",
                usuario = settings.getStringOrNull(KEY_USER_USR)  ?: "",
                rol     = settings.getStringOrNull(KEY_USER_ROL)  ?: ""
            )
        }
    }

    fun login(usuario: String, contrasena: String) {
        _loginState.value = LoginState.Loading

        // ── MODO OFFLINE ──────────────────────────────────────────────────────
        if (usuario == "demo" && contrasena == "demo") {
            val demo = EmpleadoResponse(id = 0, nombre = "Demo", usuario = "demo", rol = "ADMIN")
            _token.value = "token-demo-offline"
            _currentUser.value = demo
            _loginState.value = LoginState.Success(demo)
            // Demo session is intentionally NOT persisted
            return
        }
        // ─────────────────────────────────────────────────────────────────────

        scope.launch {
            try {
                val response = authService.login(usuario, contrasena)
                _token.value      = response.token
                _currentUser.value = response.empleado
                _loginState.value = LoginState.Success(response.empleado)
                persistSession(response.token, response.empleado)
            } catch (e: Exception) {
                _loginState.value = LoginState.Error(e.message ?: "Error desconocido durante el login")
            }
        }
    }

    fun logout() {
        val tokenToRevoke = _token.value
        olvidarSesion()
        _loginState.value  = LoginState.Idle

        scope.launch {
            try { tokenToRevoke?.let { authService.logout(it) } } catch (_: Exception) {}
        }
    }

    private fun olvidarSesion() {
        clearPersistedSession()
        _token.value       = null
        _currentUser.value = null
    }

    suspend fun validateSession(): Boolean =
        _token.value?.let { authService.validateToken(it) } ?: false

    private fun persistSession(token: String, emp: EmpleadoResponse) {
        settings.putString(KEY_TOKEN,    token)
        settings.putInt   (KEY_USER_ID,  emp.id)
        settings.putString(KEY_USER_NOM, emp.nombre)
        settings.putString(KEY_USER_USR, emp.usuario)
        settings.putString(KEY_USER_ROL, emp.rol)
    }

    private fun clearPersistedSession() {
        settings.remove(KEY_TOKEN)
        settings.remove(KEY_USER_ID)
        settings.remove(KEY_USER_NOM)
        settings.remove(KEY_USER_USR)
        settings.remove(KEY_USER_ROL)
    }
}

sealed class LoginState {
    object Idle    : LoginState()
    object Loading : LoginState()
    /** El servidor ha dejado de aceptar la sesión. */
    object Caducada : LoginState()
    data class Success(val empleado: EmpleadoResponse) : LoginState()
    data class Error(val message: String)              : LoginState()
}
