package org.joan.project

import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.calllogging.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.joan.project.db.initDatabase
import org.joan.project.db.repositories.*
import org.slf4j.event.Level
import kotlin.time.Duration.Companion.hours

fun main() {
    val puerto = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = puerto, host = "0.0.0.0", module = Application::module)
        .start(wait = true)
}

fun Application.module() {
    val jwt = JwtConfig.cargar()
    val tokenRepo = TokenRepository()

    install(CallLogging) { level = Level.INFO }
    configureErrores()
    configureSerialization()
    configureSecurity(jwt, tokenRepo)
    initDatabase(this)

    val productoRepo = ProductoRepository()
    val clienteRepo = ClienteRepository()
    val ventaRepo = VentaRepository(productoRepo, clienteRepo)
    configureRouting(
        jwt = jwt,
        empleadoRepo = EmpleadoRepository(),
        ventaRepo = ventaRepo,
        productoRepo = productoRepo,
        clienteRepo = clienteRepo,
        categoriaRepo = CategoriaRepository(),
        proveedorRepo = ProveedorRepository(),
        reporteRepo = ReporteRepository(ventaRepo),
        cajaRepo = CajaRepository(),
        tokenRepo = tokenRepo,
        fotos = FotosStorage.cargar()
    )

    launch {
        while (true) {
            try {
                tokenRepo.limpiarTokensExpirados()
            } catch (e: Exception) {
                log.warn("Error al limpiar tokens expirados", e)
            }
            delay(1.hours)
        }
    }
}
