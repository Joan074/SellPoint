package org.joan.project.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.*
import org.joan.project.db.entidades.*
import org.joan.project.service.VentaService

/** Trozos seguidos de un mes como mucho que cubren de [desde] a [hasta], sin huecos ni días repetidos. */
internal fun porMeses(desde: LocalDate, hasta: LocalDate): List<Pair<LocalDate, LocalDate>> =
    generateSequence(0) { it + 1 }
        .map { desde.plus(it, DateTimeUnit.MONTH) to desde.plus(it + 1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY) }
        .takeWhile { (inicio, _) -> inicio <= hasta }
        .map { (inicio, fin) -> inicio to minOf(fin, hasta) }
        .toList()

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
            _ventas.value = demoEntre(desde, hasta)
            _error.value = null
            onSuccess()
            return
        }
        scope.launch {
            try {
                _ventas.value = ventaService.getVentasEntreFechas(token, desde.inicio(), hasta.final())
                _error.value = null
                onSuccess()
            } catch (e: Exception) {
                _error.value = "No se han podido cargar las ventas. ${e.message.orEmpty()}".trim()
                onError(e.message ?: "Error al cargar ventas")
            }
        }
    }

    /** Deja en [ventas] las del [periodo] y devuelve las de [anterior], para compararlas. */
    suspend fun consultarParaReporte(
        token: String,
        periodo: ClosedRange<LocalDate>,
        anterior: ClosedRange<LocalDate>?
    ): List<VentaResponse> = coroutineScope {
        val previas = async { anterior?.let { consultar(token, it.start, it.endInclusive) }.orEmpty() }
        val actuales = consultar(token, periodo.start, periodo.endInclusive)
        previas.await().also {
            _ventas.value = actuales
            _error.value = null
        }
    }

    /** Las ventas entre dos días, sin tocar las que se están viendo. Se piden mes a mes: un año entero de una vez es demasiado para el servidor. */
    suspend fun consultar(token: String, desde: LocalDate, hasta: LocalDate): List<VentaResponse> {
        if (token == DEMO_TOKEN) return demoEntre(desde, hasta)
        val turno = Semaphore(2)
        return coroutineScope {
            porMeses(desde, hasta).map { (inicio, fin) ->
                async { turno.withPermit { ventaService.getVentasEntreFechas(token, inicio.inicio(), fin.final()) } }
            }.awaitAll().flatten()
        }
    }

    private fun demoEntre(desde: LocalDate, hasta: LocalDate): List<VentaResponse> =
        ventasDemo.value.filter { it.fecha >= desde.inicio() && it.fecha <= hasta.final() }

    private fun LocalDate.inicio() = LocalDateTime(this, LocalTime(0, 0, 0)).toString()
    private fun LocalDate.final() = LocalDateTime(this, LocalTime(23, 59, 59, 999_999_000)).toString()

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
