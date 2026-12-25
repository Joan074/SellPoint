package org.joan.project

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.logging.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.Json
import org.joan.project.db.entidades.ErrorResponse
import org.joan.project.service.*
import org.joan.project.util.ServerConfig
import org.joan.project.viewmodel.*
import org.joan.project.viewmodel.NegocioViewModel
import org.koin.dsl.module
import org.koin.core.scope.get


// AppModule.kt en commonMain
val appModule = module {
    single {
        HttpClient {
            install(ContentNegotiation) {
                json(Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                    encodeDefaults = true
                })
            }

            install(Logging) {
                level = LogLevel.INFO
                sanitizeHeader { it == HttpHeaders.Authorization }
                logger = object : Logger {
                    override fun log(message: String) {
                        println("HTTP Client: $message")
                    }
                }
            }

            install(DefaultRequest) {
                header(HttpHeaders.ContentType, ContentType.Application.Json)
            }

            // El plan gratuito de Render tarda en despertar: hay que dar margen a la primera petición
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                requestTimeoutMillis = 75_000
                socketTimeoutMillis = 75_000
            }

            expectSuccess = true
            HttpResponseValidator {
                handleResponseExceptionWithRequest { causa, _ ->
                    val respuesta = (causa as? ResponseException)?.response ?: return@handleResponseExceptionWithRequest
                    val mensaje = runCatching { respuesta.body<ErrorResponse>().mensaje }.getOrNull()
                    throw ApiException(respuesta.status.value, mensaje ?: "Error del servidor (${respuesta.status.value})")
                }
            }
        }
    }

    // Configuración del servidor (URL dinámica)
    single { ServerConfig(get()) }

    // Servicios y ViewModels
    single { AuthService(get(), get()) }
    single { AuthViewModel(get(), get()) }  // get() = AuthService, get() = Settings

    single { ProductoService(get(), get()) }
    single { ProductoViewModel(get()) }
    single { SupabaseStorageService(get()) }

    single { VentaService(get(), get()) }
    single { VentaViewModel(get()) }

    single { ProveedorService(get(), get()) }
    single { ProveedorViewModel(get()) }

    single { CategoriaService(get(), get()) }
    single { CategoriaViewModel(get()) }

    single { NegocioViewModel(get()) }
    single { ClienteService(get(), get()) }
    single { ClienteViewModel(get()) }

    single { CajaService(get(), get()) }
    single { CajaViewModel(get()) }

    single { EmpleadoService(get(), get()) }
    single { EmpleadoViewModel(get()) }



}

