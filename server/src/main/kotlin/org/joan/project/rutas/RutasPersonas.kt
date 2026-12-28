package org.joan.project.rutas

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.joan.project.db.repositories.ClienteRepository
import org.joan.project.db.repositories.EmpleadoRepository
import org.joan.project.empleado
import org.joan.project.exigirAdmin

fun Route.rutasClientes(clienteRepo: ClienteRepository) = route("/clientes") {
    get { call.respond(clienteRepo.getAll()) }
    get("/{id}") { call.respond(clienteRepo.getById(call.idParam()).oNoEncontrado("Cliente")) }
    post { call.respond(HttpStatusCode.Created, clienteRepo.create(call.receive())) }
    put("/{id}") {
        val id = call.idParam()
        clienteRepo.update(id, call.receive()).oNoEncontrado("Cliente")
        call.respond(clienteRepo.getById(id).oNoEncontrado("Cliente"))
    }
    delete("/{id}") {
        call.exigirAdmin()
        clienteRepo.delete(call.idParam()).oNoEncontrado("Cliente")
        call.respond(mapOf("mensaje" to "Cliente eliminado"))
    }
}

fun Route.rutasEmpleados(empleadoRepo: EmpleadoRepository) = route("/empleados") {
    get("/yo") { call.respond(empleadoRepo.getById(call.empleado().id).oNoEncontrado("Empleado")) }

    get {
        call.exigirAdmin()
        call.respond(empleadoRepo.getAll())
    }
    get("/{id}") {
        call.exigirAdmin()
        call.respond(empleadoRepo.getById(call.idParam()).oNoEncontrado("Empleado"))
    }
    post {
        call.exigirAdmin()
        call.respond(HttpStatusCode.Created, empleadoRepo.crearEmpleado(call.receive()))
    }
    put("/{id}") {
        call.exigirAdmin()
        empleadoRepo.actualizarEmpleado(call.idParam(), call.receive()).oNoEncontrado("Empleado")
        call.respond(mapOf("mensaje" to "Empleado actualizado"))
    }
    delete("/{id}") {
        call.exigirAdmin()
        empleadoRepo.eliminarEmpleado(call.idParam()).oNoEncontrado("Empleado")
        call.respond(mapOf("mensaje" to "Empleado eliminado"))
    }
}
