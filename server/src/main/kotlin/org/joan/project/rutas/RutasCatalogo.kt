package org.joan.project.rutas

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.joan.project.db.entidades.*
import org.joan.project.db.repositories.*
import org.joan.project.exigirAdmin

fun Route.rutasProductos(productoRepo: ProductoRepository) = route("/producto") {
    get { call.respond(productoRepo.getAll()) }
    get("/buscar") {
        call.respond(productoRepo.buscarProductosPorNombre(call.request.queryParameters["term"] ?: ""))
    }
    get("/{id}") { call.respond(productoRepo.getById(call.idParam()).oNoEncontrado("Producto")) }

    post {
        call.exigirAdmin()
        call.respond(HttpStatusCode.Created, productoRepo.create(call.receive()))
    }
    put("/{id}") {
        call.exigirAdmin()
        val id = call.idParam()
        productoRepo.update(id, call.receive()).oNoEncontrado("Producto")
        call.respond(productoRepo.getById(id).oNoEncontrado("Producto"))
    }
    put("/cambios") {
        call.exigirAdmin()
        call.respond(productoRepo.cambiar(call.receive()))
    }
    put("/{id}/precio") {
        call.exigirAdmin()
        productoRepo.actualizarPrecio(call.idParam(), call.receive<PrecioUpdateRequest>().precio)
            .oNoEncontrado("Producto")
        call.respond(mapOf("mensaje" to "Precio actualizado"))
    }
    put("/{id}/stock") {
        call.exigirAdmin()
        val stock = call.receive<Map<String, Int>>()["stock"]
        require(stock != null && stock >= 0) { "Stock inválido" }
        productoRepo.actualizarStock(call.idParam(), stock).oNoEncontrado("Producto")
        call.respond(mapOf("mensaje" to "Stock actualizado"))
    }
    delete("/{id}") {
        call.exigirAdmin()
        productoRepo.delete(call.idParam()).oNoEncontrado("Producto")
        call.respond(mapOf("mensaje" to "Producto eliminado"))
    }
}

fun Route.rutasCategorias(categoriaRepo: CategoriaRepository) = route("/categorias") {
    get { call.respond(categoriaRepo.getAll()) }
    get("/{id}") { call.respond(categoriaRepo.getById(call.idParam()).oNoEncontrado("Categoría")) }

    post {
        call.exigirAdmin()
        val request = call.receive<CategoriaRequest>()
        call.respond(HttpStatusCode.Created, categoriaRepo.crearCategoria(request.nombre, request.imagenUrl))
    }
    put("/{id}") {
        call.exigirAdmin()
        val request = call.receive<CategoriaRequest>()
        categoriaRepo.actualizarCategoria(call.idParam(), request.nombre, request.imagenUrl).oNoEncontrado("Categoría")
        call.respond(mapOf("mensaje" to "Categoría actualizada"))
    }
    delete("/{id}") {
        call.exigirAdmin()
        if (!categoriaRepo.eliminarCategoria(call.idParam())) {
            throw ConflictoException("No se puede eliminar la categoría: no existe o tiene productos asignados")
        }
        call.respond(mapOf("mensaje" to "Categoría eliminada"))
    }
}

fun Route.rutasProveedores(proveedorRepo: ProveedorRepository) = route("/proveedores") {
    get { call.respond(proveedorRepo.getAll()) }
    get("/{id}") { call.respond(proveedorRepo.getById(call.idParam()).oNoEncontrado("Proveedor")) }
    get("/{id}/nota") {
        call.respond(mapOf("nota" to proveedorRepo.getById(call.idParam()).oNoEncontrado("Proveedor").nota))
    }

    post {
        call.exigirAdmin()
        call.respond(HttpStatusCode.Created, proveedorRepo.crearProveedor(call.receive()))
    }
    put("/{id}") {
        call.exigirAdmin()
        val id = call.idParam()
        proveedorRepo.actualizarProveedor(id, call.receive()).oNoEncontrado("Proveedor")
        call.respond(proveedorRepo.getById(id).oNoEncontrado("Proveedor"))
    }
    put("/{id}/nota") {
        call.exigirAdmin()
        val id = call.idParam()
        proveedorRepo.actualizarNota(id, call.receive<ProveedorNotaRequest>().nota).oNoEncontrado("Proveedor")
        call.respond(proveedorRepo.getById(id).oNoEncontrado("Proveedor"))
    }
    delete("/{id}/nota") {
        call.exigirAdmin()
        val id = call.idParam()
        proveedorRepo.actualizarNota(id, null).oNoEncontrado("Proveedor")
        call.respond(proveedorRepo.getById(id).oNoEncontrado("Proveedor"))
    }
    delete("/{id}") {
        call.exigirAdmin()
        proveedorRepo.eliminarProveedor(call.idParam()).oNoEncontrado("Proveedor")
        call.respond(mapOf("mensaje" to "Proveedor desactivado"))
    }
}
