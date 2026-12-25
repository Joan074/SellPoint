package org.joan.project.db.repositories

import org.jetbrains.exposed.sql.*
import org.joan.project.db.*
import org.joan.project.db.DatabaseFactory.dbQuery
import org.joan.project.db.entidades.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

const val ESTADO_COMPLETADA = "COMPLETADA"
const val ESTADO_ANULADA = "ANULADA"
val METODOS_PAGO = setOf("EFECTIVO", "TARJETA", "BIZUM")

internal fun Long.aDecimal(): BigDecimal = BigDecimal.valueOf(this, 2)
internal fun BigDecimal.aCentimos(): Long = movePointRight(2).toLong()

class VentaRepository(
    private val productoRepository: ProductoRepository,
    private val clienteRepository: ClienteRepository
) {

    suspend fun crearVenta(request: VentaRequest, empleado: EmpleadoPrincipal): VentaResponse = dbQuery {
        esperarCierreEnCurso()
        // Reintento de una venta que ya se guardó (p. ej. la respuesta se perdió por la red)
        request.claveIdempotencia?.let { clave ->
            require(clave.length <= 64) { "Clave de idempotencia demasiado larga" }
            Ventas.select { Ventas.claveIdempotencia eq clave }.singleOrNull()
                ?.let { return@dbQuery construirVentas(listOf(it)).single() }
        }

        val items = validarItems(request, empleado)
        val metodo = request.metodoPago.uppercase()
        require(metodo in METODOS_PAGO) { "Método de pago no válido: ${request.metodoPago}" }
        request.clienteId?.let {
            requireNotNull(clienteRepository.getById(it)) { "Cliente no encontrado" }
        }

        val productos = items.associate { item ->
            item.productoId to requireNotNull(productoRepository.getById(item.productoId)) {
                "Producto ${item.productoId} no encontrado"
            }
        }
        val lineas = items.map { item ->
            val producto = productos.getValue(item.productoId)
            CalculoVenta.Linea(item.precioEspecial ?: producto.precio, item.cantidad, producto.ivaPorcentaje)
        }

        require(request.descuento.isFinite() && request.descuento >= 0) { "El descuento no puede ser negativo" }
        val calculo = CalculoVenta.calcular(lineas, request.descuento)
        require(CalculoVenta.aCentimos(request.descuento) <= calculo.bruto) {
            "El descuento no puede superar el importe de la venta"
        }

        val ahora = LocalDateTime.now()
        val ventaId = Ventas.insertAndGetId {
            it[clienteId] = request.clienteId
            it[empleadoId] = empleado.id
            it[fecha] = ahora
            it[subtotal] = calculo.base.aDecimal()
            it[iva] = calculo.iva.aDecimal()
            it[total] = calculo.total.aDecimal()
            it[descuento] = calculo.descuento.aDecimal()
            it[estado] = ESTADO_COMPLETADA
            it[metodoPago] = metodo
            it[claveIdempotencia] = request.claveIdempotencia
        }.value
        Ventas.update({ Ventas.id eq ventaId }) {
            it[numeroTicket] = "T-$ventaId-${ahora.year}"
        }

        items.forEachIndexed { i, item ->
            val linea = calculo.lineas[i]
            DetalleVenta.insert {
                it[DetalleVenta.ventaId] = ventaId
                it[productoId] = item.productoId
                it[cantidad] = item.cantidad
                it[precioUnitario] = CalculoVenta.aCentimos(lineas[i].precio).aDecimal()
                it[subtotal] = linea.bruto.aDecimal()
                it[descuento] = linea.descuento.aDecimal()
                it[iva] = linea.iva.aDecimal()
                it[ivaPorcentaje] = lineas[i].ivaPorcentaje.toBigDecimal()
                it[promocionId] = item.promocionId
            }
            productoRepository.restarStock(item.productoId, item.cantidad)
        }

        buscar(ventaId)!!
    }

    /** Junta las líneas repetidas y las ordena, para bloquear los productos siempre en el mismo orden. */
    private fun validarItems(request: VentaRequest, empleado: EmpleadoPrincipal): List<ItemVentaRequest> {
        require(request.items.isNotEmpty()) { "La venta no tiene productos" }
        request.items.forEach { item ->
            require(item.cantidad in 1..10_000) { "Cantidad no válida" }
            require(item.descuento == 0.0) { "Los descuentos por línea no están soportados; usa el descuento global" }
            item.precioEspecial?.let {
                if (!empleado.esAdmin) throw ProhibidoException("Solo un administrador puede cambiar el precio de venta")
                require(it.isFinite() && it >= 0) { "Precio especial no válido" }
            }
        }
        return request.items.groupBy { it.productoId }.map { (_, repetidos) ->
            require(repetidos.distinctBy { it.precioEspecial }.size == 1) {
                "El mismo producto aparece con precios distintos"
            }
            repetidos.first().copy(cantidad = repetidos.sumOf { it.cantidad })
        }.sortedBy { it.productoId }
    }

    suspend fun obtenerVentasPorFecha(
        desde: LocalDateTime,
        hasta: LocalDateTime,
        estado: String? = null,
        clienteId: Int? = null
    ): List<VentaResponse> = dbQuery {
        val query = Ventas.select { Ventas.fecha.between(desde, hasta) }
        estado?.let { query.andWhere { Ventas.estado eq it.uppercase() } }
        clienteId?.let { query.andWhere { Ventas.clienteId eq it } }
        construirVentas(query.orderBy(Ventas.id).toList())
    }

    suspend fun obtenerVentaPorId(id: Int): VentaResponse? = dbQuery { buscar(id) }

    private fun buscar(id: Int): VentaResponse? =
        construirVentas(Ventas.select { Ventas.id eq id }.toList()).singleOrNull()

    /** Carga líneas, clientes y empleados de todas las ventas de una vez, no venta a venta. */
    private fun construirVentas(filas: List<ResultRow>): List<VentaResponse> {
        if (filas.isEmpty()) return emptyList()
        val ids = filas.map { it[Ventas.id] }

        val detalles = DetalleVenta.innerJoin(Productos)
            .select { DetalleVenta.ventaId inList ids }
            .orderBy(DetalleVenta.productoId)
            .groupBy { it[DetalleVenta.ventaId].value }
        val devueltas = DetalleDevolucion.innerJoin(Devoluciones)
            .select { Devoluciones.ventaId inList ids }
            .groupBy { it[Devoluciones.ventaId].value }
        val empleados = Empleados
            .select { Empleados.id inList filas.map { it[Ventas.empleadoId] }.distinct() }
            .associate { it[Empleados.id].value to it[Empleados.nombre] }
        val clientes = Clientes
            .select { Clientes.id inList filas.mapNotNull { it[Ventas.clienteId] }.distinct() }
            .associate { it[Clientes.id].value to it[Clientes.nombre] }

        return filas.map { fila ->
            val id = fila[Ventas.id].value
            val lineas = detalles[id].orEmpty()
            val devoluciones = devueltas[id].orEmpty()
            val descuento = fila[Ventas.descuento].toDouble()

            // Las ventas anteriores al IVA por producto no guardaban el tipo de cada línea
            val desglose = if (lineas.any { it[DetalleVenta.ivaPorcentaje] == null }) emptyList()
            else CalculoVenta.calcular(
                lineas.map {
                    CalculoVenta.Linea(
                        it[DetalleVenta.precioUnitario].toDouble(),
                        it[DetalleVenta.cantidad],
                        it[DetalleVenta.ivaPorcentaje]!!.toDouble()
                    )
                },
                descuento
            ).desglose

            VentaResponse(
                id = id,
                cliente = fila[Ventas.clienteId]?.let { ClienteSimpleResponse(it, clientes[it].orEmpty()) },
                empleado = EmpleadoSimpleResponse(
                    fila[Ventas.empleadoId], empleados[fila[Ventas.empleadoId]].orEmpty()
                ),
                fecha = fila[Ventas.fecha].toString(),
                subtotal = fila[Ventas.subtotal].toDouble(),
                iva = fila[Ventas.iva].toDouble(),
                total = fila[Ventas.total].toDouble(),
                estado = fila[Ventas.estado],
                metodoPago = fila[Ventas.metodoPago],
                items = lineas.map { linea ->
                    val productoId = linea[DetalleVenta.productoId]
                    ItemVentaResponse(
                        productoId = productoId.value,
                        codigoBarras = linea[Productos.codigoBarras] ?: "",
                        nombre = linea[Productos.nombre],
                        cantidad = linea[DetalleVenta.cantidad],
                        precioUnitario = linea[DetalleVenta.precioUnitario].toDouble(),
                        descuento = linea[DetalleVenta.descuento].toDouble(),
                        subtotal = linea[DetalleVenta.subtotal].toDouble(),
                        promocionId = linea[DetalleVenta.promocionId]?.value,
                        ivaPorcentaje = linea[DetalleVenta.ivaPorcentaje]?.toDouble(),
                        cantidadDevuelta = devoluciones
                            .filter { it[DetalleDevolucion.productoId] == productoId }
                            .sumOf { it[DetalleDevolucion.cantidad] }
                    )
                },
                numeroTicket = fila[Ventas.numeroTicket],
                descuento = descuento,
                desgloseIva = desglose,
                devuelto = CalculoVenta.aEuros(devoluciones.sumOf { it[DetalleDevolucion.importe].aCentimos() })
            )
        }
    }

    /** Bloquea la venta hasta el final de la transacción, para no anular o devolver dos veces a la vez. */
    private fun bloquear(id: Int): ResultRow =
        Ventas.select { Ventas.id eq id }.forUpdate().singleOrNull()
            ?: throw NoEncontradoException("Venta no encontrada")

    suspend fun anularVenta(id: Int, empleado: EmpleadoPrincipal): VentaResponse = dbQuery {
        esperarCierreEnCurso()
        val fila = bloquear(id)
        if (fila[Ventas.estado] == ESTADO_ANULADA) return@dbQuery buscar(id)!!

        val propiaDeHoy = fila[Ventas.empleadoId] == empleado.id &&
            fila[Ventas.fecha].toLocalDate() == LocalDate.now()
        if (!empleado.esAdmin && !propiaDeHoy) {
            throw ProhibidoException("Solo un administrador puede anular ventas de otros días o de otro empleado")
        }
        if (Devoluciones.select { Devoluciones.ventaId eq id }.any()) {
            throw ConflictoException("La venta ya tiene devoluciones; devuelve el resto en lugar de anularla")
        }

        Ventas.update({ Ventas.id eq id }) {
            it[estado] = ESTADO_ANULADA
            it[fechaAnulacion] = LocalDateTime.now()
        }
        DetalleVenta.select { DetalleVenta.ventaId eq id }.orderBy(DetalleVenta.productoId).toList().forEach {
            productoRepository.sumarStock(it[DetalleVenta.productoId].value, it[DetalleVenta.cantidad])
        }
        buscar(id)!!
    }

    suspend fun devolver(id: Int, request: DevolucionRequest, empleado: EmpleadoPrincipal): VentaResponse = dbQuery {
        if (!empleado.esAdmin) throw ProhibidoException("Solo un administrador puede registrar devoluciones")
        esperarCierreEnCurso()
        val fila = bloquear(id)
        if (fila[Ventas.estado] == ESTADO_ANULADA) throw ConflictoException("La venta está anulada")
        require(request.items.isNotEmpty()) { "Indica qué productos se devuelven" }
        require(request.items.distinctBy { it.productoId }.size == request.items.size) { "Hay productos repetidos" }

        val venta = buscar(id)!!
        // Las ventas antiguas sumaban el IVA aparte y no repartían el descuento entre las líneas,
        // así que se prorratea lo realmente cobrado para no devolver nunca de más ni de menos.
        val total = CalculoVenta.aCentimos(venta.total)
        val pesos = venta.items.map { CalculoVenta.aCentimos(it.subtotal) - CalculoVenta.aCentimos(it.descuento) }
        val netos = repartir(total, pesos)

        val importes = request.items.sortedBy { it.productoId }.map { pedido ->
            val i = venta.items.indexOfFirst { it.productoId == pedido.productoId }
            require(i >= 0) { "El producto ${pedido.productoId} no está en la venta" }
            val linea = venta.items[i]
            require(pedido.cantidad in 1..(linea.cantidad - linea.cantidadDevuelta)) {
                "Solo quedan ${linea.cantidad - linea.cantidadDevuelta} unidades de ${linea.nombre} por devolver"
            }
            pedido to CalculoVenta.importeDevolucion(
                netos[i], linea.cantidad, linea.cantidadDevuelta, pedido.cantidad
            )
        }

        val devolucionId = Devoluciones.insertAndGetId {
            it[ventaId] = id
            it[empleadoId] = empleado.id
            it[fecha] = LocalDateTime.now()
            it[Devoluciones.total] = importes.sumOf { (_, importe) -> importe }.aDecimal()
            it[metodoPago] = fila[Ventas.metodoPago]
            it[motivo] = request.motivo?.trim()?.take(300)?.ifBlank { null }
        }
        importes.forEach { (pedido, importeLinea) ->
            DetalleDevolucion.insert {
                it[DetalleDevolucion.devolucionId] = devolucionId
                it[productoId] = pedido.productoId
                it[cantidad] = pedido.cantidad
                it[importe] = importeLinea.aDecimal()
            }
            if (request.reponerStock) productoRepository.sumarStock(pedido.productoId, pedido.cantidad)
        }
        buscar(id)!!
    }

    private fun repartir(total: Long, pesos: List<Long>): List<Long> {
        val suma = pesos.sum()
        if (suma <= 0L) return pesos.map { 0L }
        var acumulado = 0L
        var repartido = 0L
        return pesos.map { peso ->
            acumulado += peso
            val hasta = total * acumulado / suma
            (hasta - repartido).also { repartido = hasta }
        }
    }
}
