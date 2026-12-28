package org.joan.project.db

import io.ktor.server.application.*
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.joan.project.db.entidades.LONGITUD_MINIMA_CONTRASENA
import org.joan.project.db.seguridad.Password
import java.math.BigDecimal

private const val CONTRASENA_INSEGURA = "admin"

private val CATEGORIAS_SEED = listOf(
    "Salado", "Pan", "Dulce", "Frío", "Bolsas", "Varios",
    "Quino y Ana", "La Abuela", "Ilipast", "Cafes", "Lozano"
)

private val PRODUCTOS_PAN_SEED = listOf(
    "Gallega", "Bocadillo Normal", "Campesina", "Bocadillo Cereal",
    "Barra Maíz", "Bocadillo Integral", "Bocadillo Centeno", "Rústica",
    "Integral", "Barra Cereales", "Candeal", "Paris", "Bocata Espelta Centeno"
)

fun initDatabase(app: Application) {
    try {
        DatabaseFactory.init()

        // Mensaje de éxito en el log
        app.log.info("""
            
            🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉
            🎉                                           🎉
            🎉   🚀 ¡BASE DE DATOS INICIALIZADA! 🚀      🎉
            🎉                                           🎉
            🎉   ✅ Conexión exitosa                     🎉
            🎉   ✅ Configuración correcta               🎉
            🎉   ✅ Todo listo para usar                 🎉
            🎉                                           🎉
            🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉🎉
            
        """.trimIndent())

        asegurarAdmin(app, System.getenv("ADMIN_PASSWORD") ?: System.getProperty("ADMIN_PASSWORD"))

        seedDatosIniciales(app)

    } catch (e: Exception) {
        app.log.error("""
            
            ❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌
            ❌                                                    ❌
            ❌   💥 ERROR EN LA BASE DE DATOS 💥                 ❌
            ❌                                                    ❌
            ❌   🚫 ${e.message?.take(50)?.padEnd(50)}  ❌
            ❌                                                    ❌
            ❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌❌
            
        """.trimIndent())
        throw e
    }
}

/**
 * Crea el primer administrador con [contrasena] (variable ADMIN_PASSWORD). Si el usuario 'admin' ya
 * existe solo se toca cuando conserva la contraseña de fábrica 'admin'; cualquier otra se respeta.
 */
internal fun asegurarAdmin(app: Application, contrasena: String?) {
    val nueva = contrasena?.takeIf { it.isNotBlank() }
    if (nueva != null) require(nueva.length >= LONGITUD_MINIMA_CONTRASENA) {
        "ADMIN_PASSWORD debe tener al menos $LONGITUD_MINIMA_CONTRASENA caracteres"
    }
    transaction {
        val admin = Empleados.selectAll().where { Empleados.usuario eq "admin" }.singleOrNull()
        when {
            admin == null -> {
                val hayOtroAdmin = Empleados.selectAll().any { it[Empleados.rol].equals(ROL_ADMIN, ignoreCase = true) }
                if (hayOtroAdmin) return@transaction
                val clave = nueva
                    ?: error("No hay ningún administrador: define ADMIN_PASSWORD para crear el usuario 'admin'")
                Empleados.insert {
                    it[nombre] = "Administrador"
                    it[usuario] = "admin"
                    it[contraseña] = Password.hash(clave)
                    it[rol] = ROL_ADMIN
                }
                app.log.info("Usuario 'admin' creado con la contraseña de ADMIN_PASSWORD")
            }
            Password.verify(CONTRASENA_INSEGURA, admin[Empleados.contraseña]) -> {
                if (nueva == null) {
                    app.log.warn("INSEGURO: el usuario 'admin' conserva la contraseña de fábrica. Define ADMIN_PASSWORD y reinicia.")
                } else {
                    Empleados.update({ Empleados.id eq admin[Empleados.id] }) { it[contraseña] = Password.hash(nueva) }
                    Tokens.deleteWhere { empleadoId eq admin[Empleados.id].value }
                    app.log.info("La contraseña de fábrica de 'admin' se ha sustituido por la de ADMIN_PASSWORD")
                }
            }
        }
    }
}

private fun seedDatosIniciales(app: Application) {
    transaction {
        // ── Categorías ──────────────────────────────────────────────────
        var nuevasCategorias = 0
        for (nombre in CATEGORIAS_SEED) {
            val existe = Categorias.selectAll().where { Categorias.nombre eq nombre }.any()
            if (!existe) {
                Categorias.insert { it[Categorias.nombre] = nombre }
                nuevasCategorias++
            }
        }
        if (nuevasCategorias > 0)
            app.log.info("📂 $nuevasCategorias categorías creadas")

        // ── Proveedor por defecto ────────────────────────────────────────
        val proveedorId = Proveedores.selectAll()
            .firstOrNull()?.get(Proveedores.id)?.value
            ?: Proveedores.insert {
                it[nombre] = "Sin proveedor"
                it[contactoNombre] = ""
                it[contactoEmail] = ""
                it[contactoTelefono] = ""
                it[direccion] = ""
            }[Proveedores.id].value

        // ── Productos de Pan ─────────────────────────────────────────────
        val panId = Categorias.selectAll().where { Categorias.nombre eq "Pan" }
            .firstOrNull()?.get(Categorias.id)?.value

        if (panId != null) {
            var nuevosProductos = 0
            for (nombreProducto in PRODUCTOS_PAN_SEED) {
                val existe = Productos.selectAll().where {
                    (Productos.nombre eq nombreProducto) and
                    (Productos.categoriaId eq panId)
                }.any()
                if (!existe) {
                    Productos.insert {
                        it[nombre] = nombreProducto
                        it[precio] = BigDecimal.ZERO
                        it[stock] = 0
                        it[categoriaId] = panId
                        it[Productos.proveedorId] = proveedorId
                        it[activo] = true
                    }
                    nuevosProductos++
                }
            }
            if (nuevosProductos > 0)
                app.log.info("🍞 $nuevosProductos productos de Pan creados")
        }
    }
}
