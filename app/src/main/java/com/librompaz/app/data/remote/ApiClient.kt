package com.librompaz.app.data.remote

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/**
 * Construye el cliente HTTP (OkHttp) y los servicios Retrofit.
 *
 * La URL del servidor se puede cambiar en el cuadro "Servidor" sin recompilar, así que no hay un
 * único Retrofit: [servicio] crea (y recuerda) uno por cada URL base. El cliente OkHttp, con sus
 * interceptores, se comparte entre todos.
 *
 * Solo se usa en modo servidor; en modo local nunca se construye.
 */
class ApiClient(private val tokenSesion: TokenSesion) {

    /**
     * Orden de los interceptores: primero se bloquea cualquier destino no local (sin abrir conexión),
     * después se agrega el token y al final se registra la petición (solo en el build debug).
     */
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(RedLocalInterceptor())
            .addInterceptor(TokenInterceptor(tokenSesion))
            .apply { interceptoresDeDepuracion().forEach { addInterceptor(it) } }
            .build()
    }

    private val servicios = ConcurrentHashMap<String, ApiService>()

    /** ApiService de [urlBase] (ya validada por ConfigServidor.validarUrl); la misma URL devuelve la misma instancia. */
    fun servicio(urlBase: String): ApiService = servicios.getOrPut(urlBase) {
        Retrofit.Builder()
            .baseUrl(urlBase)
            .client(http)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }
}
