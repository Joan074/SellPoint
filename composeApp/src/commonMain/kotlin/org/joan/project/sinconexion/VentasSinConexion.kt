package org.joan.project.sinconexion

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.joan.project.db.entidades.*
import org.joan.project.service.ApiException
import org.joan.project.service.VentaService
import org.joan.project.viewmodel.DEMO_TOKEN
import org.joan.project.viewmodel.calcularVenta

/** Las ventas guardadas en este aparato llevan id negativo hasta que el servidor las registra. */
val VentaResponse.porEnviar: Boolean get() = id < 0

/** El ticket tal como se ha cobrado, calculado aquí igual que lo hace el servidor. */
fun ventaLocal(
    id: Int, numeroTicket: String, request: VentaRequest, lineas: List<LineaVenta>,
    cliente: ClienteResponse?, empleado: EmpleadoResponse
): VentaResponse {
    val items = lineas.map {
        ItemVentaResponse(
            productoId = it.producto.id,
            codigoBarras = it.producto.codigoBarras ?: "",
            nombre = it.producto.nombre,
            cantidad = it.cantidad,
            precioUnitario = it.producto.precio,
            descuento = 0.0,
            subtotal = it.subtotal,
            ivaPorcentaje = it.producto.ivaPorcentaje
        )
    }
    val calculo = calcularVenta(items, request.descuento)
    return VentaResponse(
        id = id,
        cliente = cliente?.let { ClienteSimpleResponse(it.id, it.nombre) },
        empleado = EmpleadoSimpleResponse(empleado.id, empleado.nombre),
        fecha = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).toString(),
        subtotal = CalculoVenta.aEuros(calculo.base),
        iva = CalculoVenta.aEuros(calculo.iva),
        total = CalculoVenta.aEuros(calculo.total),
        estado = "COMPLETADA",
        metodoPago = request.metodoPago,
        items = items,
        numeroTicket = numeroTicket,
        descuento = CalculoVenta.aEuros(calculo.descuento),
        desgloseIva = calculo.desglose
    )
}

/** Registra las ventas en el servidor y, si no responde, las guarda en el aparato para enviarlas después. */
class VentasSinConexion(private val ventas: VentaService, private val almacen: AlmacenVentas) {
    private val _pendientes = MutableStateFlow(
        try { almacen.leer().pendientes } catch (e: Exception) { e.printStackTrace(); emptyList() }
    )
    val pendientes: StateFlow<List<VentaPendiente>> = _pendientes

    /** Mientras es true se cobra directamente en el aparato, sin hacer esperar al cliente. */
    private val _sinConexion = MutableStateFlow(false)
    val sinConexion: StateFlow<Boolean> = _sinConexion

    /** Sube cada vez que el servidor registra una pendiente: hay que volver a pedirle los datos. */
    private val _enviadas = MutableStateFlow(0)
    val enviadas: StateFlow<Int> = _enviadas

    internal var esperaMs = 8_000L
    private val enviando = Mutex()
    private var sesionRegistrada: String? = null

    suspend fun vender(
        token: String, request: VentaRequest, lineas: List<LineaVenta>,
        cliente: ClienteResponse?, empleado: EmpleadoResponse
    ): VentaResponse {
        if (!_sinConexion.value) try {
            return ventas.crearVenta(token, request, esperaMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.esRechazo()) throw e
            // Puede que haya llegado a guardarse: la clave evita que al reenviarla se duplique
        }
        return guardar(request, lineas, cliente, empleado).also { _sinConexion.value = true }
    }

    private fun guardar(
        request: VentaRequest, lineas: List<LineaVenta>, cliente: ClienteResponse?, empleado: EmpleadoResponse
    ): VentaResponse {
        val estado = almacen.cambiar { e ->
            if (e.pendientes.any { it.peticion.claveIdempotencia == request.claveIdempotencia }) return@cambiar e
            val serie = e.serie
                ?: throw ApiException(0, "No hay conexión con el servidor. Para poder vender sin ella, este aparato tiene que haberse conectado antes.")
            val numero = e.ultimoNumero + 1
            val venta = ventaLocal(-numero, "$serie-${"$numero".padStart(6, '0')}", request, lineas, cliente, empleado)
            val diferida = request.copy(
                empleadoId = empleado.id,
                sinConexion = VentaSinConexion(
                    e.clave, venta.numeroTicket!!, venta.fecha,
                    lineas.map { PrecioCobrado(it.producto.id, it.producto.precio, it.producto.ivaPorcentaje) }
                )
            )
            e.copy(ultimoNumero = numero, pendientes = e.pendientes + VentaPendiente(diferida, venta))
        }
        _pendientes.value = estado.pendientes
        return estado.pendientes.first { it.peticion.claveIdempotencia == request.claveIdempotencia }.venta
    }

    /** Un intento de enviar todo lo pendiente, en orden. Si ya hay otro en marcha, espera a que acabe. */
    suspend fun enviar(token: String) {
        if (token == DEMO_TOKEN) return
        withContext(Dispatchers.Default) {
            enviando.withLock {
                registrarAparato(token)
                val cola = almacen.leer().pendientes
                _pendientes.value = cola
                var fallo = false
                for (pendiente in cola.filter { it.rechazo == null }) {
                    try {
                        ventas.crearVenta(token, pendiente.peticion)
                        cambiarPendientes { lista -> lista.filterNot { it.clave == pendiente.clave } }
                        _enviadas.update { it + 1 }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (!e.esRechazo()) {
                            fallo = true
                            // Un fallo del servidor puede ser solo de esta venta; sin línea no tiene sentido seguir
                            if (e is ApiException && e.estado >= 500) continue else break
                        }
                        if ((e as ApiException).estado == 401) break // la sesión ya no vale; se enviará con la siguiente
                        cambiarPendientes { lista ->
                            lista.map { if (it.clave == pendiente.clave) it.copy(rechazo = e.message ?: "Rechazada") else it }
                        }
                    }
                }
                _sinConexion.value = fallo && _pendientes.value.any { it.rechazo == null }
            }
        }
    }

    suspend fun reintentarRechazadas(token: String) {
        withContext(Dispatchers.Default) { cambiarPendientes { lista -> lista.map { it.copy(rechazo = null) } } }
        enviar(token)
    }

    /** Pide la serie de tickets una vez por sesión, por si se ha cambiado de servidor. */
    private suspend fun registrarAparato(token: String) {
        if (sesionRegistrada == token) return
        try {
            val clave = almacen.cambiar { it }.clave
            val serie = ventas.registrarAparato(token, AparatoRequest(clave, almacen.tipo)).serie
            almacen.cambiar { it.copy(serie = serie) }
            sesionRegistrada = token
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("No se ha podido registrar el aparato: ${e.message}")
        }
    }

    private fun cambiarPendientes(cambio: (List<VentaPendiente>) -> List<VentaPendiente>) {
        _pendientes.value = almacen.cambiar { it.copy(pendientes = cambio(it.pendientes)) }.pendientes
    }

    private val VentaPendiente.clave get() = peticion.claveIdempotencia

    /** El servidor ha contestado que no, y repetirla igual no lo cambiaría. */
    private fun Exception.esRechazo() =
        this is ApiException && (estado == 401 || (delServidor && estado in 400..499))
}
