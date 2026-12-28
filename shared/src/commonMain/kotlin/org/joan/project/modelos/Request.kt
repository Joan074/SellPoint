package org.joan.project.db.entidades

import kotlinx.serialization.Serializable

// ClienteRequest.kt
@Serializable
data class ClienteRequest(
    val nombre: String,
    val telefono: String?
)

// EmpleadoLoginRequest.kt
@Serializable
data class EmpleadoLoginRequest(
    val usuario: String,
    val contraseña: String
)

// EmpleadoCreateRequest.kt (Nuevo)
@Serializable
data class EmpleadoCreateRequest(
    val nombre: String,
    val usuario: String,
    val contraseña: String,
    val rol: String
)

const val LONGITUD_MINIMA_CONTRASENA = 8

@Serializable
data class EmpleadoRequest(
    val nombre: String,
    val usuario: String,
    val contraseña: String? = null,  // Puede ser null en actualización si no se quiere cambiar
    val rol: String                  // Ej: "ADMIN" o "CAJERO"
)

@Serializable
data class ProductoRequest(
    val nombre: String,
    val precio: Double,
    val stock: Int,
    val categoriaId: Int,
    val proveedorId: Int,
    val codigoBarras: String? = null,
    val imagenUrl: String? = null, // ← AÑADIDO
    val ivaPorcentaje: Double? = null, // null = no cambiarlo (o el tipo general al crear)
    /** Al editar, el stock que se veía al abrir el formulario: solo se aplica la diferencia. */
    val stockAnterior: Int? = null
)

/**
 * Cambia solo los datos indicados (los null se dejan igual) en todos los productos de [ids]:
 * o se cambian todos o ninguno.
 */
@Serializable
data class CambioProductosRequest(
    val ids: List<Int>,
    val precio: Double? = null,
    /** Unidades que entran (o salen, en negativo): así no se pisan las ventas hechas mientras tanto. */
    val sumarStock: Int? = null,
    val ivaPorcentaje: Double? = null,
    val categoriaId: Int? = null,
    val proveedorId: Int? = null,
    /** 5.0 sube el precio un 5 %; en negativo lo baja. */
    val variacionPrecio: Double? = null
)


@Serializable
data class VentaRequest(
    val clienteId: Int? = null, // Hacerlo opcional
    val empleadoId: Int? = null, // Informativo: el servidor usa el empleado de la sesión
    val items: List<ItemVentaRequest>,
    val metodoPago: String,
    val descuento: Double = 0.0,
    val claveIdempotencia: String? = null, // Reintentar con la misma clave no duplica la venta
    val sinConexion: VentaSinConexion? = null
)

/** Lo que ya se le dio al cliente en una venta hecha sin servidor: al registrarla después no puede cambiar. */
@Serializable
data class VentaSinConexion(
    val aparato: String,
    val numeroTicket: String,
    /** Hora local de la tienda, en formato ISO. */
    val fecha: String,
    val precios: List<PrecioCobrado>
)

@Serializable
data class PrecioCobrado(val productoId: Int, val precio: Double, val ivaPorcentaje: Double)

/** Pide la serie de tickets de este aparato. [clave] lo identifica siempre; [tipo] es C (ordenador) o M (móvil). */
@Serializable
data class AparatoRequest(val clave: String, val tipo: String)

@Serializable
data class AparatoResponse(val serie: String)

@Serializable
data class ItemVentaRequest(
    val productoId: Int,
    val cantidad: Int,
    val precioEspecial: Double? = null,
    val descuento: Double = 0.0,
    val promocionId: Int? = null
)


// CategoriaRequest.kt (Nuevo)
@Serializable
data class CategoriaRequest(
    val nombre: String,
    val imagenUrl: String? = null
)

// ProveedorRequest.kt (Nuevo)
@Serializable
data class ProveedorRequest(
    val nombre: String,
    val contactoNombre: String,
    val contactoEmail: String,
    val contactoTelefono: String,
    val direccion: String,
    val nota: String? = null          // <- NUEVO
)

@Serializable
data class ProveedorNotaRequest(
    val nota: String?
) // <- para /proveedores/{id}/nota

@Serializable
data class PrecioUpdateRequest(
    val precio: Double
)
