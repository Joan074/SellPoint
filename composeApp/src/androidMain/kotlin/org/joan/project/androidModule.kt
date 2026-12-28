package org.joan.project

import android.content.Context
import android.system.Os
import com.russhwolf.settings.SharedPreferencesSettings
import com.russhwolf.settings.Settings
import org.koin.android.ext.koin.androidContext
import org.joan.project.sinconexion.AlmacenVentas
import org.koin.dsl.module
import java.io.File

val androidModule = module {
    single<Settings> {
        SharedPreferencesSettings(
            androidContext().getSharedPreferences("sellpoint_prefs", Context.MODE_PRIVATE)
        )
    }
    // Fuera de la copia de seguridad: restaurada en otro móvil, los dos usarían la misma serie de tickets
    single {
        AlmacenVentas(File(androidContext().noBackupFilesDir, "ventas"), "M") { origen, destino ->
            Os.rename(origen.path, destino.path)
        }
    }
}
