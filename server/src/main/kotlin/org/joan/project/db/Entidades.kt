package org.joan.project.db

import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.javatime.timestamp
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.javatime.CurrentTimestamp
import org.jetbrains.exposed.v1.javatime.datetime
import java.math.BigDecimal
import org.jetbrains.exposed.v1.core.Table

object Clientes : IntIdTable() {
    val nombre = varchar("nombre", 255)
    val telefono = varchar("telefono", 20).nullable() // Para notificaciones
}

object Empleados : IntIdTable() {
    val nombre = varchar("nombre", 255)
    val usuario = varchar("usuario", 255).uniqueIndex()
    val contraseña = varchar("contraseña", 255)
    val rol = varchar("rol", 255)
}

object Categorias : IntIdTable() {
    val nombre = varchar("nombre", 255).uniqueIndex()
    val imagenUrl = varchar("imagen_url", 500).nullable()
}

object Proveedores : IntIdTable("proveedores") {
    val nombre = varchar("nombre", 200)
    val contactoNombre = varchar("contacto_nombre", 200)
    val contactoEmail = varchar("contacto_email", 200)
    val contactoTelefono = varchar("contacto_telefono", 50)
    val direccion = varchar("direccion", 300)
    val activo = bool("activo").default(true)
    val nota = text("nota").nullable()          // <- NUEVO
}


object Productos : IntIdTable() {
    val nombre = varchar("nombre", 255)
    val precio = decimal("precio", 10, 2)
    val stock = integer("stock")
    val categoriaId = reference("categoria_id", Categorias)
    val proveedorId = reference("proveedor_id", Proveedores)
    val codigoBarras = varchar("codigo_barras", 50).nullable().uniqueIndex()
    val imagenUrl = varchar("imagen_url", 500).nullable() // 👈 Añadido
    val activo = bool("activo").default(true)
    val ivaPorcentaje = decimal("iva_porcentaje", 5, 2).default(BigDecimal("21.00"))
    val fechaCreacion = timestamp("fecha_creacion").defaultExpression(CurrentTimestamp)
}


object Ventas : IntIdTable("ventas") {
    val clienteId = integer("cliente_id").references(Clientes.id).nullable()
    val empleadoId = integer("empleado_id").references(Empleados.id)
    val fecha = datetime("fecha")
    val subtotal = decimal("subtotal", 12, 2).default(BigDecimal.ZERO)
    val iva = decimal("iva", 12, 2).default(BigDecimal.ZERO)
    val total = decimal("total", 12, 2).default(BigDecimal.ZERO)
    val estado = varchar("estado", 20).default("PENDIENTE")
    val metodoPago = varchar("metodo_pago", 20).default("EFECTIVO")
    val descuento = decimal("descuento", 12, 2).default(BigDecimal.ZERO)
    val numeroTicket = varchar("numero_ticket", 50).nullable()
    val fechaAnulacion = datetime("fecha_anulacion").nullable()
    val claveIdempotencia = varchar("clave_idempotencia", 64).nullable().uniqueIndex()
    /** Cuándo cuenta para la caja, si no es en [fecha]: la venta sin conexión que llegó con su caja ya cerrada. */
    val fechaCaja = datetime("fecha_caja").nullable()
}

/** Ordenadores y móviles que venden, cada uno con su serie de tickets para cuando no hay conexión. */
object Aparatos : IntIdTable("aparatos") {
    val clave = varchar("clave", 64).uniqueIndex()
    val tipo = varchar("tipo", 1)
    val numero = integer("numero")

    init { uniqueIndex(tipo, numero) }
}

object DetalleVenta : Table() {
    val ventaId = reference("venta_id", Ventas)
    val productoId = reference("producto_id", Productos)
    val cantidad = integer("cantidad")
    val precioUnitario = decimal("precio_unitario", 10, 2)
    val subtotal = decimal("subtotal", 10, 2)
    val iva = decimal("iva", 10, 2) // ← AÑADIDO AQUÍ
    val descuento = decimal("descuento", 10, 2).default(0.0.toBigDecimal())
    val promocionId = reference("promocion_id", Promociones).nullable()
    val ivaPorcentaje = decimal("iva_porcentaje", 5, 2).nullable() // null en ventas antiguas

    override val primaryKey = PrimaryKey(ventaId, productoId)
}


object FormasPago : IntIdTable() {
    val nombre = varchar("nombre", 50).uniqueIndex()
    val descripcion = text("descripcion").nullable()
    val activa = bool("activa").default(true)
}

object Pagos : IntIdTable() {
    val ventaId = reference("venta_id", Ventas)
    val formaPagoId = reference("forma_pago_id", FormasPago)
    val monto = decimal("monto", 10, 2)
    val referencia = varchar("referencia", 100).nullable() // Nº transacción, etc.
}

object Promociones : IntIdTable() {
    val nombre = varchar("nombre", 100)
    val tipo = varchar("tipo", 20) // DESCUENTO, 2x1, etc.
    val valor = decimal("valor", 10, 2)
    val fechaInicio = timestamp("fecha_inicio")
    val fechaFin = timestamp("fecha_fin")
    val activa = bool("activa").default(true)
}

object ProductoPromocion : Table() {
    val productoId = reference("producto_id", Productos)
    val promocionId = reference("promocion_id", Promociones)
    override val primaryKey = PrimaryKey(productoId, promocionId)
}

object Tokens : Table() {
    val empleadoId = integer("empleado_id").references(Empleados.id)
    val token = varchar("token", 255).uniqueIndex() // Hash SHA-256, nunca el token en claro
    val creadoEn = datetime("creado_en") // Usa datetime si vas a trabajar con LocalDateTime
    val expiracion = datetime("expiracion")
}

object Devoluciones : IntIdTable("devoluciones") {
    val ventaId = reference("venta_id", Ventas)
    val empleadoId = integer("empleado_id").references(Empleados.id)
    val fecha = datetime("fecha")
    val total = decimal("total", 12, 2)
    val metodoPago = varchar("metodo_pago", 20)
    val motivo = varchar("motivo", 300).nullable()
}

object DetalleDevolucion : Table("detalle_devolucion") {
    val devolucionId = reference("devolucion_id", Devoluciones)
    val productoId = reference("producto_id", Productos)
    val cantidad = integer("cantidad")
    val importe = decimal("importe", 12, 2)
    override val primaryKey = PrimaryKey(devolucionId, productoId)
}

object CierresCaja : IntIdTable("cierres_caja") {
    val empleadoId = integer("empleado_id").references(Empleados.id)
    val desde = datetime("desde")
    val hasta = datetime("hasta")
    val numeroVentas = integer("numero_ventas")
    val efectivo = decimal("efectivo", 12, 2)
    val tarjeta = decimal("tarjeta", 12, 2)
    val bizum = decimal("bizum", 12, 2)
    val anulado = decimal("anulado", 12, 2)
    val devuelto = decimal("devuelto", 12, 2)
    val fondoInicial = decimal("fondo_inicial", 12, 2)
    val efectivoContado = decimal("efectivo_contado", 12, 2)
    val nota = varchar("nota", 500).nullable()
    val entradas = decimal("entradas", 12, 2).default(BigDecimal.ZERO)
    val salidas = decimal("salidas", 12, 2).default(BigDecimal.ZERO)
    val fondoSiguiente = decimal("fondo_siguiente", 12, 2).nullable()
}

/** Dinero que entra o sale del cajón sin ser una venta: pagos a proveedores, cambio, retiradas. */
object MovimientosCaja : IntIdTable("movimientos_caja") {
    val empleadoId = integer("empleado_id").references(Empleados.id)
    val fecha = datetime("fecha").index()
    val importe = decimal("importe", 12, 2) // negativo si sale
    val motivo = varchar("motivo", 200)
    val claveIdempotencia = varchar("clave_idempotencia", 64).nullable().uniqueIndex()
}
