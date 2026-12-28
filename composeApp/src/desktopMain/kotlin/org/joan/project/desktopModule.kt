package org.joan.project

import com.russhwolf.settings.PreferencesSettings
import com.russhwolf.settings.Settings
import org.joan.project.sinconexion.AlmacenVentas
import org.koin.dsl.module
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.prefs.Preferences

/** Provides platform-specific Koin bindings for JVM desktop. */
val desktopModule = module {
    single<Settings> {
        PreferencesSettings(Preferences.userRoot().node("sellpoint-tpv"))
    }
    single {
        val datos = System.getenv("LOCALAPPDATA")?.let { File(it, "SellPoint") }
            ?: File(System.getProperty("user.home"), ".sellpoint")
        AlmacenVentas(datos, "C", ::reemplazarArchivo)
    }
}

internal fun reemplazarArchivo(origen: File, destino: File) {
    Files.move(origen.toPath(), destino.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}
