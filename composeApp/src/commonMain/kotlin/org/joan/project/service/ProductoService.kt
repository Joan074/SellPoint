package org.joan.project.service

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.http.content.*
import org.joan.project.db.entidades.CambioProductosRequest
import org.joan.project.db.entidades.ProductoRequest
import org.joan.project.db.entidades.ProductoResponse
import org.joan.project.util.ServerConfig


class ProductoService(private val client: HttpClient, private val serverConfig: ServerConfig) {
    suspend fun getAllProductos(token: String): List<ProductoResponse> =
        client.get("${serverConfig.url}/producto") { bearerAuth(token) }.body()

    suspend fun crearProducto(token: String, request: ProductoRequest): ProductoResponse {
        return client.post("${serverConfig.url}/producto") {
            header("Authorization", "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body()
    }

    suspend fun actualizarProducto(id: Int, token: String, request: ProductoRequest): ProductoResponse {
        return client.put("${serverConfig.url}/producto/$id") {
            header("Authorization", "Bearer $token")
            contentType(io.ktor.http.ContentType.Application.Json)
            setBody(request)
        }.body()
    }

    suspend fun cambiar(token: String, cambio: CambioProductosRequest): List<ProductoResponse> =
        client.put("${serverConfig.url}/producto/cambios") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(cambio)
        }.body()

    suspend fun ponerFoto(id: Int, token: String, jpeg: ByteArray): ProductoResponse =
        client.put("${serverConfig.url}/producto/$id/imagen") {
            bearerAuth(token)
            headers.remove(HttpHeaders.ContentType) // el cliente pone JSON por defecto
            setBody(ByteArrayContent(jpeg, ContentType.Image.JPEG))
        }.body()

    suspend fun quitarFoto(id: Int, token: String): ProductoResponse =
        client.delete("${serverConfig.url}/producto/$id/imagen") { bearerAuth(token) }.body()

    suspend fun eliminarProducto(id: Int, token: String) {
        client.delete("${serverConfig.url}/producto/$id") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
    }


}
