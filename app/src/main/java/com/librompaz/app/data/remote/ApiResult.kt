package com.librompaz.app.data.remote

/**
 * Resultado de una llamada a la API. [Exito] trae el dato; [Error] es una respuesta del servidor
 * (regla de negocio, permiso, sesión vencida...) con un mensaje listo para el usuario; [SinConexion]
 * es un problema de red (servidor apagado, otra red, tiempo agotado).
 *
 * Es covariante (out T) y los fallos son ApiResult<Nothing>: un fallo se puede devolver tal cual
 * desde una función que devuelve cualquier otro ApiResult.
 */
sealed class ApiResult<out T> {

    data class Exito<out T>(val dato: T) : ApiResult<T>()

    /** [codigo] es el código HTTP; [campo] el campo del formulario con el problema, si el servidor lo indica. */
    data class Error(val mensaje: String, val codigo: Int? = null, val campo: String? = null) : ApiResult<Nothing>() {
        /** 401: la sesión venció o el servidor se reinició; hay que volver a ingresar. */
        val sesionExpirada: Boolean get() = codigo == 401
    }

    data class SinConexion(val mensaje: String) : ApiResult<Nothing>()

    /** Transforma el dato de un éxito; un Error o un SinConexion se devuelven sin cambios. */
    fun <R> mapear(transformar: (T) -> R): ApiResult<R> = when (this) {
        is Exito -> Exito(transformar(dato))
        is Error -> this
        is SinConexion -> this
    }
}

/**
 * Devuelve el dato si es Exito; si es un fallo llama a [alFallar] con él, que normalmente hace
 * "return it" desde la función que lo invoca (por eso es inline).
 */
inline fun <T> ApiResult<T>.obtenerOSalir(alFallar: (ApiResult<Nothing>) -> Nothing): T = when (this) {
    is ApiResult.Exito -> dato
    is ApiResult.Error -> alFallar(this)
    is ApiResult.SinConexion -> alFallar(this)
}

/** null si es Exito; el mensaje para el usuario si es Error o SinConexion. */
val ApiResult<*>.mensajeDeFallo: String?
    get() = when (this) {
        is ApiResult.Exito -> null
        is ApiResult.Error -> mensaje
        is ApiResult.SinConexion -> mensaje
    }
