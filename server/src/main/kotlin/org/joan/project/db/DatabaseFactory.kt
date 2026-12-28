package org.joan.project.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

object DatabaseFactory {
    @Volatile private var initialized = false

    fun init() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return

        val dbUrl = (System.getenv("DB_URL") ?: System.getProperty("DB_URL"))
            ?: error("Falta la variable de entorno DB_URL")
        val dbUser = (System.getenv("DB_USER") ?: System.getProperty("DB_USER"))
            ?: error("Falta la variable de entorno DB_USER")
        val dbPassword = (System.getenv("DB_PASSWORD") ?: System.getProperty("DB_PASSWORD"))
            ?: error("Falta la variable de entorno DB_PASSWORD")

        val config = HikariConfig().apply {
            jdbcUrl = dbUrl
            driverClassName = "org.postgresql.Driver"
            username = dbUser
            password = dbPassword
            maximumPoolSize = 5
            isAutoCommit = false
            // Con REPEATABLE_READ, dos cajas que venden a la vez el mismo producto chocan y una falla
            transactionIsolation = "TRANSACTION_READ_COMMITTED"
            poolName = "SellPointPool"
        }

        val dataSource = HikariDataSource(config)
        Database.connect(dataSource)

        crearEsquema()
        initialized = true
        } // end synchronized
    }


    private val TABLAS = arrayOf(
        Clientes,
        Empleados,
        Categorias,
        Proveedores,
        Productos,
        Promociones,
        Ventas,
        DetalleVenta,
        FormasPago,
        Pagos,
        ProductoPromocion,
        Tokens,
        Devoluciones,
        DetalleDevolucion,
        CierresCaja,
        MovimientosCaja,
        Aparatos
    )

    /** Crea las tablas y columnas que falten sin tocar los datos que ya haya. */
    internal fun crearEsquema() = transaction {
        SchemaUtils.createMissingTablesAndColumns(*TABLAS)
        cerrarAccesoPublico()
    }

    /**
     * Supabase publica por internet las tablas sin RLS para quien tenga la clave pública, que va
     * dentro de la app. Con RLS y sin políticas solo entra este servidor, que es el propietario.
     */
    private fun JdbcTransaction.cerrarAccesoPublico() {
        val abiertas = exec(
            "SELECT relname FROM pg_class WHERE relnamespace = current_schema()::regnamespace AND relkind = 'r' AND NOT relrowsecurity"
        ) { rs -> buildSet { while (rs.next()) add(rs.getString(1)) } }.orEmpty()
        TABLAS.map { it.nameInDatabaseCase() }.filter { it in abiertas }
            .forEach { exec("ALTER TABLE $it ENABLE ROW LEVEL SECURITY") }
    }

    /** Marca que ya hay una transacción abierta en esta corrutina. */
    private object EnTransaccion : AbstractCoroutineContextElement(Clave)
    private object Clave : CoroutineContext.Key<EnTransaccion>

    /**
     * Ejecuta [block] en una transacción. Las llamadas anidadas se unen a la que ya está abierta;
     * si no, cada una iría por su cuenta y un fallo a mitad de venta dejaría el stock descontado.
     */
    suspend fun <T> dbQuery(block: suspend () -> T): T =
        if (coroutineContext[Clave] != null) block()
        else withContext(Dispatchers.IO + EnTransaccion) { suspendTransaction { block() } }
}
