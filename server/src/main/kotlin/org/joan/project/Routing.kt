package org.joan.project

import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.joan.project.db.repositories.*
import org.joan.project.rutas.*

fun Application.configureRouting(
    jwt: JwtConfig,
    empleadoRepo: EmpleadoRepository,
    ventaRepo: VentaRepository,
    productoRepo: ProductoRepository,
    clienteRepo: ClienteRepository,
    categoriaRepo: CategoriaRepository,
    proveedorRepo: ProveedorRepository,
    reporteRepo: ReporteRepository,
    cajaRepo: CajaRepository,
    tokenRepo: TokenRepository,
    fotos: FotosStorage
) {
    routing {
        get("/") { call.respondText("SellPoint API v1.0") }
        get("/health") { call.respond(mapOf("status" to "OK", "version" to "1.0.0")) }

        rutasAuth(jwt, empleadoRepo, tokenRepo)

        authenticate(AUTH) {
            rutasVentas(ventaRepo)
            rutasCaja(cajaRepo)
            rutasClientes(clienteRepo)
            rutasProductos(productoRepo, fotos)
            rutasCategorias(categoriaRepo)
            rutasProveedores(proveedorRepo)
            rutasEmpleados(empleadoRepo)
            rutasReportes(reporteRepo)
        }
    }
}
