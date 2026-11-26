package com.librompaz.app.data.remote

import android.content.Context
import com.librompaz.app.BuildConfig

/**
 * Dónde se guarda la dirección del servidor elegida en el cuadro "Servidor". El ViewModel depende de
 * esta interfaz (y no de SharedPreferences) para poder probarse con JUnit sin Android.
 */
interface AlmacenServidor {
    /** URL vigente: la guardada si sigue siendo válida; si no, la del build. */
    fun urlActual(): String

    /** Guarda una URL ya validada (ConfigServidor.validarUrl). */
    fun guardar(urlValida: String)

    /** Vuelve a la dirección del build. */
    fun restablecer()
}

/**
 * URL vigente a partir de lo guardado: si [guardada] existe y sigue siendo una dirección local válida se
 * devuelve normalizada; si no (nada guardado, o un archivo manipulado con una dirección pública), [porDefecto].
 * Función pura, probada con JUnit.
 */
fun resolverUrlGuardada(guardada: String?, porDefecto: String): String {
    if (guardada.isNullOrBlank()) return porDefecto
    val r = ConfigServidor.validarUrl(guardada)
    return if (r is ConfigServidor.ResultadoUrl.Valida) r.url else porDefecto
}

/**
 * Dirección del servidor elegida por el usuario en el cuadro "Servidor", guardada en SharedPreferences
 * (solo en este equipo). Si no hay una guardada, o si la guardada ya no es válida, se usa la que trae el
 * build (BuildConfig.API_BASE_URL, definida en gradle.properties).
 *
 * Solo se usa en modo servidor.
 */
class ServidorPreferencias(contexto: Context) : AlmacenServidor {

    private val preferencias = contexto.applicationContext.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)

    override fun urlActual(): String = resolverUrlGuardada(preferencias.getString(CLAVE_URL, null), urlPorDefecto())

    /** La del build, o la del emulador si alguien dejó en gradle.properties una dirección no válida. */
    fun urlPorDefecto(): String = resolverUrlGuardada(BuildConfig.API_BASE_URL, ConfigServidor.URL_EMULADOR)

    override fun guardar(urlValida: String) {
        preferencias.edit().putString(CLAVE_URL, urlValida).apply()
    }

    override fun restablecer() {
        preferencias.edit().remove(CLAVE_URL).apply()
    }

    private companion object {
        const val ARCHIVO = "servidor"
        const val CLAVE_URL = "url_base"
    }
}
