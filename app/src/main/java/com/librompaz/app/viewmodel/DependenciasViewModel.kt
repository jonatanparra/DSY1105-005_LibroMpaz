package com.librompaz.app.viewmodel

import android.app.Application
import com.librompaz.app.BuildConfig
import com.librompaz.app.data.local.AlmacenModoPreferencias
import com.librompaz.app.data.local.AppDatabase
import com.librompaz.app.data.local.CacheRoom
import com.librompaz.app.data.remote.AlmacenServidor
import com.librompaz.app.data.remote.ApiClient
import com.librompaz.app.data.remote.ApiResult
import com.librompaz.app.data.remote.FuenteRemota
import com.librompaz.app.data.remote.SaludDto
import com.librompaz.app.data.remote.ServidorPreferencias
import com.librompaz.app.data.remote.TokenSesion
import com.librompaz.app.data.remote.probarServidor
import com.librompaz.app.data.repository.LibroMpazApiRepository
import com.librompaz.app.data.repository.LibroMpazDatos
import com.librompaz.app.data.repository.LibroMpazRepository
import com.librompaz.app.data.repository.PreferenciaModo
import com.librompaz.app.data.repository.PreferenciaModoPersistente
import com.librompaz.app.data.repository.modoLocalInicial
import com.librompaz.app.util.hayRedActiva

/**
 * Todo lo que el ViewModel necesita desde afuera (inyección de dependencias por constructor).
 *
 * En la app se arma con [dependenciasReales] (Room, SharedPreferences, Retrofit). En las pruebas
 * unitarias se arma con dobles de prueba (repositorios falsos, almacén en memoria, una función de
 * "probar conexión" simulada), así el ViewModel se prueba con JUnit sin emulador ni red.
 *
 * @property modo preferencia "modo local" (se lee en cada operación).
 * @property repositorioLocal modo local: Room, sin red.
 * @property repositorioServidor modo servidor: API + Room como caché.
 * @property servidor dirección del servidor; es lazy para que en modo local nunca se toque.
 * @property probarUrl "Probar conexión": GET /health contra la URL indicada (ya validada).
 * @property hayRed true si el equipo tiene una red activa (solo para dar una pista en los mensajes).
 */
class DependenciasViewModel(
    val modo: PreferenciaModo,
    val repositorioLocal: LibroMpazDatos,
    val repositorioServidor: LibroMpazDatos,
    val servidor: Lazy<AlmacenServidor>,
    val probarUrl: suspend (String) -> ApiResult<SaludDto>,
    val hayRed: () -> Boolean
)

/**
 * Las dependencias de la app. El cliente HTTP y la dirección del servidor son lazy: en modo local nunca
 * se construyen, así que no hay cliente HTTP ni tráfico de red (RN-01, RNF-07).
 */
fun dependenciasReales(application: Application): DependenciasViewModel {
    val servidor = lazy { ServidorPreferencias(application) }
    val tokenSesion = TokenSesion()
    val apiClient = lazy { ApiClient(tokenSesion) }
    return DependenciasViewModel(
        modo = PreferenciaModoPersistente(
            almacen = AlmacenModoPreferencias(application),
            valorInicial = modoLocalInicial(BuildConfig.USAR_API)
        ),
        // MODO LOCAL: solo Room, su propia base (independiente de la copia del servidor), sin red.
        repositorioLocal = LibroMpazRepository(AppDatabase.getInstance(application, AppDatabase.NOMBRE_LOCAL)),
        // MODO SERVIDOR: la API es la fuente de verdad y Room (otra base) la caché. Construirlo no abre conexiones.
        repositorioServidor = LibroMpazApiRepository(
            cache = CacheRoom(AppDatabase.getInstance(application)),
            remota = FuenteRemota { apiClient.value.servicio(servidor.value.urlActual()) },
            sesion = tokenSesion
        ),
        servidor = servidor,
        probarUrl = { url -> probarServidor(apiClient.value.servicio(url)) },
        hayRed = { hayRedActiva(application) }
    )
}
