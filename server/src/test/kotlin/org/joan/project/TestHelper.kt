package org.joan.project

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.joan.project.db.Categorias
import org.joan.project.db.Proveedores
import org.joan.project.db.entidades.*
import java.util.concurrent.atomic.AtomicInteger

const val CLAVE_ADMIN = "clave-de-prueba-admin"
const val CLAVE_CAJERO = "clave-de-prueba-cajero"

/** PostgreSQL real embebido: no necesita Docker ni una base de datos instalada. */
object BaseDatosTest {
    private val postgres: EmbeddedPostgres by lazy { EmbeddedPostgres.builder().start() }

    fun preparar() {
        System.setProperty("DB_URL", postgres.getJdbcUrl("postgres", "postgres"))
        System.setProperty("DB_USER", "postgres")
        System.setProperty("DB_PASSWORD", "postgres")
        System.setProperty("ADMIN_PASSWORD", CLAVE_ADMIN)
    }
}

private val contador = AtomicInteger()
fun unico(prefijo: String) = "$prefijo-${contador.incrementAndGet()}"

/** Cliente HTTP con la sesión de un empleado. */
class Sesion(private val http: HttpClient, val token: String) {
    suspend fun get(ruta: String): HttpResponse = http.get(ruta) { bearerAuth(token) }
    suspend fun delete(ruta: String): HttpResponse = http.delete(ruta) { bearerAuth(token) }
    suspend fun put(ruta: String, cuerpo: Any? = null): HttpResponse = http.put(ruta) { enviar(cuerpo) }
    suspend fun post(ruta: String, cuerpo: Any? = null): HttpResponse = http.post(ruta) { enviar(cuerpo) }

    private fun HttpRequestBuilder.enviar(cuerpo: Any?) {
        bearerAuth(token)
        if (cuerpo != null) {
            contentType(ContentType.Application.Json)
            setBody(cuerpo)
        }
    }

    suspend fun crearProducto(precio: Double, stock: Int = 100, iva: Double? = null): ProductoResponse {
        val (categoria, proveedor) = transaction {
            Categorias.selectAll().first()[Categorias.id].value to Proveedores.selectAll().first()[Proveedores.id].value
        }
        return post(
            "/producto",
            ProductoRequest(unico("Producto"), precio, stock, categoria, proveedor, ivaPorcentaje = iva)
        ).body()
    }

    suspend fun stock(productoId: Int): Int = get("/producto/$productoId").body<ProductoResponse>().stock

    suspend fun vender(
        vararg items: Pair<ProductoResponse, Int>,
        descuento: Double = 0.0,
        metodo: String = "EFECTIVO",
        clave: String? = null,
        clienteId: Int? = null
    ): HttpResponse = post(
        "/ventas",
        VentaRequest(
            clienteId = clienteId,
            items = items.map { (p, n) -> ItemVentaRequest(p.id, n) },
            metodoPago = metodo,
            descuento = descuento,
            claveIdempotencia = clave
        )
    )
}

suspend fun HttpClient.login(usuario: String, clave: String): HttpResponse = post("/auth/login") {
    contentType(ContentType.Application.Json)
    setBody(EmpleadoLoginRequest(usuario, clave))
}

suspend fun HttpClient.sesion(usuario: String, clave: String) =
    Sesion(this, login(usuario, clave).body<TokenResponse>().token)

class Entorno(val http: HttpClient, val admin: Sesion) {
    suspend fun nuevoCajero(): Sesion {
        val usuario = unico("cajero")
        val r = admin.post("/empleados", EmpleadoRequest(usuario, usuario, CLAVE_CAJERO, "CAJERO"))
        check(r.status == HttpStatusCode.Created) { r.bodyAsText() }
        return http.sesion(usuario, CLAVE_CAJERO)
    }
}

fun conServidor(bloque: suspend Entorno.() -> Unit) {
    BaseDatosTest.preparar()
    testApplication {
        application { module() }
        val http = createClient {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        Entorno(http, http.sesion("admin", CLAVE_ADMIN)).bloque()
    }
}
