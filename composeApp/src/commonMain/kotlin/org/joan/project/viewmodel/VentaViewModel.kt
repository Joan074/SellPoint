package org.joan.project.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.*
import org.joan.project.db.entidades.*
import org.joan.project.service.VentaService

class VentaViewModel(
    private val ventaService: VentaService
) {
    private val scope = CoroutineScope(Dispatchers.Default)

    private val _ventas = MutableStateFlow<List<VentaResponse>>(emptyList())
    val ventas: StateFlow<List<VentaResponse>> = _ventas

    /** Fallo de la última carga; la lista anterior se conserva. */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /** Ventas del modo demo, incluidas las hechas en esta sesión. */
    private val ventasDemo by lazy { MutableStateFlow(VENTAS_DEMO) }

    fun cargarVentasEntreFechas(
        token: String,
        desde: LocalDate,
        hasta: LocalDate,
        onError: (String) -> Unit = {},
        onSuccess: () -> Unit = {}
    ) {
        if (token == DEMO_TOKEN) {
            val desdeStr = LocalDateTime(desde, LocalTime(0, 0, 0)).toString()
            val hastaStr = LocalDateTime(hasta, LocalTime(23, 59, 59, 999_999_000)).toString()
            _ventas.value = ventasDemo.value.filter { it.fecha >= desdeStr && it.fecha <= hastaStr }
            _error.value = null
            onSuccess()
            return
        }
        scope.launch {
            try {
                val desdeStr = LocalDateTime(desde, LocalTime(0, 0, 0)).toString()
                val hastaStr = LocalDateTime(hasta, LocalTime(23, 59, 59, 999_999_000)).toString()
                _ventas.value = ventaService.getVentasEntreFechas(token, desdeStr, hastaStr)
                _error.value = null
                onSuccess()
            } catch (e: Exception) {
                _error.value = "No se han podido cargar las ventas. ${e.message.orEmpty()}".trim()
                onError(e.message ?: "Error al cargar ventas")
            }
        }
    }

    fun crearVenta(
        token: String,
        ventaRequest: VentaRequest,
        onSuccess: (VentaResponse) -> Unit,
        onError: (String) -> Unit
    ) {
        if (token == DEMO_TOKEN) {
            val items = ventaRequest.items.mapNotNull { req ->
                val prod = PRODUCTOS_DEMO.find { it.id == req.productoId } ?: return@mapNotNull null
                val precio = req.precioEspecial ?: prod.precio
                ItemVentaResponse(
                    productoId     = prod.id,
                    codigoBarras   = prod.codigoBarras ?: "",
                    nombre         = prod.nombre,
                    cantidad       = req.cantidad,
                    precioUnitario = precio,
                    descuento      = 0.0,
                    subtotal       = precio * req.cantidad,
                    ivaPorcentaje  = prod.ivaPorcentaje
                )
            }
            val calculo  = calcularVenta(items, ventaRequest.descuento)
            val now      = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
            val dateTag  = now.date.toString().replace("-", "")
            val demo = VentaResponse(
                id           = (System.currentTimeMillis() % 100000).toInt(),
                cliente      = CLIENTES_DEMO.find { it.id == ventaRequest.clienteId }
                    ?.let { ClienteSimpleResponse(it.id, it.nombre) },
                empleado     = EmpleadoSimpleResponse(0, "Demo"),
                fecha        = now.toString(),
                subtotal     = CalculoVenta.aEuros(calculo.base),
                iva          = CalculoVenta.aEuros(calculo.iva),
                total        = CalculoVenta.aEuros(calculo.total),
                estado       = "COMPLETADA",
                metodoPago   = ventaRequest.metodoPago,
                items        = items,
                numeroTicket = "T-$dateTag-${(System.currentTimeMillis() % 9000 + 1000).toInt()}",
                descuento    = CalculoVenta.aEuros(calculo.descuento),
                desgloseIva  = calculo.desglose
            )
            ventasDemo.value += demo
            onSuccess(demo)
            return
        }
        scope.launch {
            try {
                val nuevaVenta = ventaService.crearVenta(token, ventaRequest)
                _ventas.value = _ventas.value + listOf(nuevaVenta)
                onSuccess(nuevaVenta)
            } catch (e: Exception) {
                onError(e.message ?: "Error al crear la venta")
            }
        }
    }

    fun anularVenta(
        token: String,
        ventaId: Int,
        onSuccess: (VentaResponse) -> Unit,
        onError: (String) -> Unit
    ) {
        if (token == DEMO_TOKEN) {
            val anulada = ventasDemo.value.find { it.id == ventaId }?.copy(estado = "ANULADA")
                ?: return onError("Venta no encontrada")
            ventasDemo.value = ventasDemo.value.map { if (it.id == ventaId) anulada else it }
            _ventas.value = _ventas.value.map { if (it.id == ventaId) anulada else it }
            onSuccess(anulada)
            return
        }
        scope.launch {
            try {
                val anulada = ventaService.anularVenta(token, ventaId)
                _ventas.value = _ventas.value.map { if (it.id == ventaId) anulada else it }
                onSuccess(anulada)
            } catch (e: Exception) {
                onError(e.message ?: "Error al anular la venta")
            }
        }
    }

    suspend fun devolver(token: String, ventaId: Int, request: DevolucionRequest) {
        exigirServidor(token)
        val venta = ventaService.devolver(token, ventaId, request)
        _ventas.value = _ventas.value.map { if (it.id == ventaId) venta else it }
    }

    fun limpiarVentas() { _ventas.value = emptyList() }
}
