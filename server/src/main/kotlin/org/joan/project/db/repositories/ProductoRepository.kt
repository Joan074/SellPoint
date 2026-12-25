package org.joan.project.db.repositories

import org.joan.project.db.DatabaseFactory.dbQuery
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.joan.project.db.Categorias
import org.joan.project.db.Productos
import org.joan.project.db.Proveedores
import org.joan.project.db.entidades.*

class ProductoRepository {
    suspend fun getAll(): List<ProductoResponse> = dbQuery {
        (Productos innerJoin Categorias innerJoin Proveedores)
            .select { Productos.activo eq true }  // Filtrar solo activos
            .map { toProductoResponse(it) }
    }

    suspend fun getById(id: Int): ProductoResponse? = dbQuery {
        (Productos.innerJoin(Categorias).innerJoin(Proveedores))
            .select { (Productos.id eq id) and (Productos.activo eq true) } // También filtrar activo
            .map { toProductoResponse(it) }
            .singleOrNull()
    }


    private fun validar(request: ProductoRequest) {
        require(request.nombre.isNotBlank()) { "El nombre es obligatorio" }
        require(request.precio.isFinite() && request.precio >= 0) { "El precio no puede ser negativo" }
        require(request.ivaPorcentaje == null || request.ivaPorcentaje!! in 0.0..100.0) { "Tipo de IVA inválido" }
    }

    private fun comprobarCodigoLibre(codigo: String?, idPropio: Int?) {
        if (codigo == null) return
        val ocupado = Productos.select { Productos.codigoBarras eq codigo }
            .any { it[Productos.id].value != idPropio }
        if (ocupado) throw ConflictoException("Ese código de barras ya está en uso por otro producto.")
    }

    suspend fun create(productoRequest: ProductoRequest): ProductoResponse = dbQuery {
        validar(productoRequest)
        val codigo = productoRequest.codigoBarras?.trim()?.ifBlank { null }
        comprobarCodigoLibre(codigo, null)
        val insert = Productos.insert {
            it[nombre] = productoRequest.nombre
            it[precio] = productoRequest.precio.toBigDecimal()
            it[stock] = productoRequest.stock
            it[categoriaId] = productoRequest.categoriaId
            it[proveedorId] = productoRequest.proveedorId
            it[codigoBarras] = codigo
            productoRequest.imagenUrl?.let { url -> it[Productos.imagenUrl] = url } // ← AÑADIDO
            productoRequest.ivaPorcentaje?.let { iva -> it[ivaPorcentaje] = iva.toBigDecimal() }
        }


        // Necesitamos hacer join para obtener nombres de categoría/proveedor
        (Productos.innerJoin(Categorias).innerJoin(Proveedores))
            .select { Productos.id eq insert[Productos.id] }
            .map { toProductoResponse(it) }
            .single()
    }

    suspend fun update(id: Int, productoRequest: ProductoRequest): Boolean = dbQuery {
        validar(productoRequest)
        val codigo = productoRequest.codigoBarras?.trim()?.ifBlank { null }
        comprobarCodigoLibre(codigo, id)

        // Actualización del producto
        val updatedRows = Productos.update({ Productos.id eq id }) {
            it[nombre] = productoRequest.nombre
            it[precio] = productoRequest.precio.toBigDecimal()
            // Sumar la diferencia conserva las ventas hechas mientras el formulario estaba abierto
            val visto = productoRequest.stockAnterior
            if (visto == null) it[stock] = productoRequest.stock
            else it.update(stock, SqlExpressionBuilder.run { stock + (productoRequest.stock - visto) })
            it[categoriaId] = productoRequest.categoriaId
            it[proveedorId] = productoRequest.proveedorId
            it[codigoBarras] = codigo
            productoRequest.imagenUrl?.let { url -> it[imagenUrl] = url } // ← AÑADIDO
            productoRequest.ivaPorcentaje?.let { iva -> it[ivaPorcentaje] = iva.toBigDecimal() }
        }


        updatedRows > 0
    }


    suspend fun sumarStock(id: Int, cantidad: Int): Boolean = dbQuery {
        Productos.update({ Productos.id eq id }) {
            with(SqlExpressionBuilder) {
                it.update(stock, stock + cantidad)
            }
        } > 0
    }


    /**
     * El stock puede quedar en negativo: significa que se ha vendido más de lo que constaba.
     * Recortarlo a cero hacía que al anular la venta aparecieran unidades inexistentes.
     */
    suspend fun restarStock(id: Int, cantidad: Int): Boolean = dbQuery {
        Productos.update({ Productos.id eq id }) {
            with(SqlExpressionBuilder) {
                it.update(stock, stock - cantidad)
            }
        } > 0
    }




    suspend fun actualizarStock(id: Int, nuevoStock: Int): Boolean = dbQuery {
        Productos.update({ Productos.id eq id }) {
            it[stock] = nuevoStock
        } > 0
    }


    suspend fun buscarProductosPorNombre(term: String): List<ProductoResponse> = dbQuery {
        (Productos.innerJoin(Categorias).innerJoin(Proveedores))
            .select { (Productos.nombre like "%${term}%") and (Productos.activo eq true) }
            .map { toProductoResponse(it) }
    }

    suspend fun actualizarPrecio(id: Int, nuevoPrecio: Double): Boolean = dbQuery {
        require(nuevoPrecio.isFinite() && nuevoPrecio >= 0) { "El precio no puede ser negativo" }
        Productos.update({ Productos.id eq id }) {
            it[precio] = nuevoPrecio.toBigDecimal()
        } > 0
    }

    suspend fun delete(id: Int): Boolean = dbQuery {
        Productos.update({ Productos.id eq id }) {
            it[activo] = false
        } > 0
    }


    private fun toProductoResponse(row: ResultRow): ProductoResponse {
        return ProductoResponse(
            id = row[Productos.id].value,
            nombre = row[Productos.nombre],
            precio = row[Productos.precio].toDouble(),
            stock = row[Productos.stock],
            codigoBarras = row[Productos.codigoBarras],
            imagenUrl = row[Productos.imagenUrl],
            categoria = CategoriaSimpleResponse(
                id = row[Categorias.id].value,
                nombre = row[Categorias.nombre],
                imagenUrl = row[Categorias.imagenUrl]
            ),
            proveedor = ProveedorSimpleResponse(
                row[Proveedores.id].value,
                row[Proveedores.nombre]
            ),
            activo = row[Productos.activo],
            ivaPorcentaje = row[Productos.ivaPorcentaje].toDouble()
        )
    }


    suspend fun activar(id: Int): Boolean = dbQuery {
        Productos.update({ Productos.id eq id }) {
            it[activo] = true
        } > 0
    }




}