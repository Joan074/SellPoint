package org.joan.project.pantallas

import org.joan.project.db.entidades.ProductoResponse

sealed class Pantalla {
    object Login : Pantalla()
    object Inicio : Pantalla()
    object Listado : Pantalla()
    data class Crear(val codigoBarras: String? = null) : Pantalla()
    data class Editar(val producto: ProductoResponse) : Pantalla()
    object Cobrar : Pantalla()
    object Proveedores : Pantalla()
    object Clientes : Pantalla()
    object ReporteVentas : Pantalla()
    object AjustesNegocio : Pantalla()
    object CierreCaja : Pantalla()
    object Empleados : Pantalla()
}

