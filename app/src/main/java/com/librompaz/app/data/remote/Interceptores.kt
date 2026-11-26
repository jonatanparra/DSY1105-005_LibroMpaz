package com.librompaz.app.data.remote

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

/** Agrega `Authorization: Bearer <token>` a cada petición si hay sesión y la petición no lo trae ya. */
class TokenInterceptor(private val sesion: TokenSesion) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val peticion = chain.request()
        val token = sesion.token
        if (token.isNullOrEmpty() || peticion.header(ENCABEZADO) != null) return chain.proceed(peticion)
        return chain.proceed(peticion.newBuilder().header(ENCABEZADO, "Bearer $token").build())
    }

    private companion object {
        const val ENCABEZADO = "Authorization"
    }
}

/**
 * RN-01 y RNF-07 (flujo aislado): corta cualquier petición cuyo destino no sea la red local, aunque
 * la URL guardada se haya manipulado. Se lanza la excepción ANTES de abrir la conexión.
 */
class RedLocalInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val peticion = chain.request()
        if (!ConfigServidor.esHostLocal(peticion.url.host)) throw IOException(MENSAJE_BLOQUEO)
        return chain.proceed(peticion)
    }

    companion object {
        const val MENSAJE_BLOQUEO = "Destino fuera de la red local bloqueado: los datos no pueden salir del aula"
    }
}
