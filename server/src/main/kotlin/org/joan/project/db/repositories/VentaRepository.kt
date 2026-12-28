package org.joan.project.db.repositories

import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.joan.project.db.*
import org.joan.project.db.DatabaseFactory.dbQuery
import org.joan.project.db.entidades.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import org.slf4j.LoggerFactory

const val ESTADO_COMPLETADA = "COMPLETADA"
const val ESTADO_ANULADA = "ANULADA"
val METODOS_PAGO = setOf("EFECTIVO", "TARJETA", "BIZUM")

internal fun Long.aDecimal(): BigDecimal = BigDecimal.valueOf(this, 2)
internal fun BigDecimal.aCentimos(): Long = movePointRight(2).toLong()

private val log = LoggerFactory.getLogger(VentaRepository::class.java)

class VentaRepository(
    private val productoRepository: ProductoRepository,
    private val clienteRepository: ClienteRepository
) {

    suspend fun crearVenta(request: VentaRequest, empleado: EmpleadoPrincipal): VentaResponse = dbQuery {
        esperarCierreEnCurso()
        // Reintento de una venta que ya se guardó (p. ej. la respuesta se perdió por la red)
        request.claveIdempotencia?.let { clave ->
            require(clave.length <= 64) { "Clave de idempotencia demasiado larga" }
            Ventas.selectAll().where { Ventas.claveIdempotencia eq clave }.singleOrNull()
                ?.let { previa ->
                    // Se guardó, pero la respuesta no llegó y el cliente se fue con el ticket del aparato
                    request.sinConexion?.let { ponerNumeroDelAparato(previa, it) }
                    return@dbQuery buscar(previa[Ventas.id].value)!!
                }
        }
        val diferida = request.sinConexion
        diferida?.let {
            requireNotNull(request.claveIdempotencia) { "Falta la clave de la venta" }
            comprobarNumero(it)
        }

        val items = validarItems(request, empleado)
        val metodo = request.metodoPago.uppercase()
        require(metodo in METODOS_PAGO) { "Método de pago no válido: ${request.metodoPago}" }
        // Una venta diferida ya está cobrada: lo que se haya borrado mientras tanto no puede impedir registrarla
        val cliente = request.clienteId?.let { clienteRepository.getById(it) }
        require(cliente != null || request.clienteId == null || diferida != null) { "Cliente no encontrado" }
        val vendedor = request.empleadoId?.takeIf { id ->
            diferida != null && Empleados.selectAll().where { Empleados.id eq id }.any()
        } ?: empleado.id

        val productos = items.associate { item ->
            item.productoId to requireNotNull(productoRepository.getById(item.productoId, tambienRetirados = diferida != null)) {
                "Producto ${item.productoId} no encontrado"
            }
        }
        val cobrados = diferida?.precios?.associateBy { it.productoId }
        val lineas = items.map { item ->
            val producto = productos.getValue(item.productoId)
            if (cobrados != null) lineaCobrada(cobrados[item.productoId], item, producto, vendedor)
            else CalculoVenta.Linea(item.precioEspecial ?: producto.precio, item.cantidad, producto.ivaPorcentaje)
        }

        require(request.descuento.isFinite() && request.descuento >= 0) { "El descuento no puede ser negativo" }
        val calculo = CalculoVenta.calcular(lineas, request.descuento)
        require(CalculoVenta.aCentimos(request.descuento) <= calculo.bruto) {
            "El descuento no puede superar el importe de la venta"
        }

        val ahora = LocalDateTime.now()
        val hecha = diferida?.let { momento(it.fecha, ahora) } ?: ahora
        val cajaCerradaHasta = if (diferida == null) null else CierresCaja.selectAll()
            .orderBy(CierresCaja.id, SortOrder.DESC).limit(1).firstOrNull()?.get(CierresCaja.hasta)
        // Sin ningún cierre todavía, la caja abierta empieza hoy
        val fueraDeCaja = diferida != null && hecha <= (cajaCerradaHasta ?: ahora.toLocalDate().atStartOfDay())
        val ventaId = Ventas.insertAndGetId {
            it[clienteId] = cliente?.id
            it[empleadoId] = vendedor
            it[fecha] = hecha
            if (fueraDeCaja) it[fechaCaja] = ahora
            it[subtotal] = calculo.base.aDecimal()
            it[iva] = calculo.iva.aDecimal()
            it[total] = calculo.total.aDecimal()
            it[descuento] = calculo.descuento.aDecimal()
            it[estado] = ESTADO_COMPLETADA
            it[metodoPago] = metodo
            it[claveIdempotencia] = request.claveIdempotencia
        }.value
        Ventas.update({ Ventas.id eq ventaId }) {
            it[numeroTicket] = diferida?.numeroTicket ?: "T-$ventaId-${ahora.year}"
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

    /** La serie de tickets del aparato; siempre la misma para la misma clave. */
    suspend fun registrarAparato(request: AparatoRequest): AparatoResponse = dbQuery {
        require(request.clave.length in 16..64) { "Clave de aparato no válida" }
        require(request.tipo in setOf("C", "M")) { "Tipo de aparato no válido" }
        val previo = Aparatos.selectAll().where { Aparatos.clave eq request.clave }.singleOrNull()
        if (previo != null) return@dbQuery AparatoResponse(previo.serie())
        val siguiente = (Aparatos.selectAll().where { Aparatos.tipo eq request.tipo }.maxOfOrNull { it[Aparatos.numero] } ?: 0) + 1
        Aparatos.insert {
            it[clave] = request.clave
            it[tipo] = request.tipo
            it[numero] = siguiente
        }
        AparatoResponse("${request.tipo}$siguiente")
    }

    private fun ResultRow.serie() = "${this[Aparatos.tipo]}${this[Aparatos.numero]}"

    /** El número tiene que ser de la serie de ese aparato y no estar ya usado en otra venta. */
    private fun comprobarNumero(diferida: VentaSinConexion) {
        val serie = Aparatos.selectAll().where { Aparatos.clave eq diferida.aparato }.singleOrNull()?.serie()
            ?: throw ConflictoException("Este aparato no está registrado en el servidor")
        val numero = diferida.numeroTicket
        require(numero.startsWith("$serie-") && numero.removePrefix("$serie-").matches(Regex("\\d{6,9}"))) {
            "El número de ticket $numero no es de la serie $serie"
        }
        if (Ventas.selectAll().where { Ventas.numeroTicket eq numero }.any()) {
            throw ConflictoException("Ya hay otra venta con el ticket $numero")
        }
    }

    private fun ponerNumeroDelAparato(venta: ResultRow, diferida: VentaSinConexion) {
        if (venta[Ventas.numeroTicket] == diferida.numeroTicket) return
        comprobarNumero(diferida)
        Ventas.update({ Ventas.id eq venta[Ventas.id] }) { it[numeroTicket] = diferida.numeroTicket }
    }

    /** Vale el precio que pagó el cliente, aunque haya cambiado después; si difiere queda en el registro del servidor. */
    private fun lineaCobrada(
        cobrado: PrecioCobrado?, item: ItemVentaRequest, producto: ProductoResponse, vendedor: Int
    ): CalculoVenta.Linea {
        requireNotNull(cobrado) { "Falta el precio cobrado de ${producto.nombre}" }
        require(cobrado.precio.isFinite() && cobrado.precio in 0.0..1_000_000.0) { "Precio cobrado no válido" }
        require(cobrado.ivaPorcentaje in 0.0..100.0) { "Tipo de IVA inválido" }
        if (cobrado.precio != producto.precio) {
            log.warn("Venta sin conexión del empleado {}: producto {} cobrado a {} y ahora vale {}",
                vendedor, producto.id, cobrado.precio, producto.precio)
        }
        return CalculoVenta.Linea(cobrado.precio, item.cantidad, cobrado.ivaPorcentaje)
    }

    /** La hora del aparato, salvo que su reloj esté claramente mal: entonces cuenta la de llegada. */
    private fun momento(fecha: String, ahora: LocalDateTime): LocalDateTime {
        val hecha = try {
            LocalDateTime.parse(fecha)
        } catch (e: DateTimeParseException) {
            throw IllegalArgumentException("Fecha de la venta no válida")
        }
        return if (hecha > ahora || hecha < ahora.minusDays(60)) ahora else hecha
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
        val query = Ventas.selectAll().where { Ventas.fecha.between(desde, hasta) }
        estado?.let { query.andWhere { Ventas.estado eq it.uppercase() } }
        clienteId?.let { query.andWhere { Ventas.clienteId eq it } }
        construirVentas(query.orderBy(Ventas.id).toList())
    }

    suspend fun obtenerVentaPorId(id: Int): VentaResponse? = dbQuery { buscar(id) }

    private fun buscar(id: Int): VentaResponse? =
        construirVentas(Ventas.selectAll().where { Ventas.id eq id }.toList()).singleOrNull()

    /** Carga líneas, clientes y empleados de todas las ventas de una vez, no venta a venta. */
    private fun construirVentas(filas: List<ResultRow>): List<VentaResponse> {
        if (filas.isEmpty()) return emptyList()
        val ids = filas.map { it[Ventas.id] }

        val detalles = DetalleVenta.innerJoin(Productos)
            .selectAll().where { DetalleVenta.ventaId inList ids }
            .orderBy(DetalleVenta.productoId)
            .groupBy { it[DetalleVenta.ventaId].value }
        val devueltas = DetalleDevolucion.innerJoin(Devoluciones)
            .selectAll().where { Devoluciones.ventaId inList ids }
            .groupBy { it[Devoluciones.ventaId].value }
        val empleados = Empleados
            .selectAll().where { Empleados.id inList filas.map { it[Ventas.empleadoId] }.distinct() }
            .associate { it[Empleados.id].value to it[Empleados.nombre] }
        val clientes = Clientes
            .selectAll().where { Clientes.id inList filas.mapNotNull { it[Ventas.clienteId] }.distinct() }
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
        Ventas.selectAll().where { Ventas.id eq id }.forUpdate().singleOrNull()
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
        if (Devoluciones.selectAll().where { Devoluciones.ventaId eq id }.any()) {
            throw ConflictoException("La venta ya tiene devoluciones; devuelve el resto en lugar de anularla")
        }

        Ventas.update({ Ventas.id eq id }) {
            it[estado] = ESTADO_ANULADA
            it[fechaAnulacion] = LocalDateTime.now()
        }
        DetalleVenta.selectAll().where { DetalleVenta.ventaId eq id }.orderBy(DetalleVenta.productoId).toList().forEach {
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
