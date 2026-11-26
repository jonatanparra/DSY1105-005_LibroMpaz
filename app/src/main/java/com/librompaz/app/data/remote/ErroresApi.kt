package com.librompaz.app.data.remote

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.stream.MalformedJsonException
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException

// =====================================================================================
// Traducción de los fallos de red y de servidor a mensajes en español para el usuario.
// Nada de trazas ni de texto técnico debe llegar a la pantalla.
// =====================================================================================

const val MENSAJE_SIN_CONEXION =
    "No hay conexión con el servidor. Revisa que esté encendido y que estés en la misma red."
const val MENSAJE_NO_SE_GUARDO = " No se guardó nada."
const val MENSAJE_TIEMPO_AGOTADO = "El servidor tardó demasiado en responder. Intenta nuevamente."
const val MENSAJE_RESPUESTA_INVALIDA = "El servidor respondió algo que la app no entiende. Revisa la dirección del servidor."
const val MENSAJE_ERROR_INESPERADO = "Ocurrió un error inesperado al comunicarse con el servidor."
const val MENSAJE_SESION_EXPIRADA = "Tu sesión venció. Vuelve a iniciar sesión."

private val gson = Gson()

/** Lee {"error": "...", "campo": "..."}; null si el texto es null, está en blanco o no es JSON válido. */
fun parsearCuerpoDeError(cuerpo: String?): ErrorDto? {
    if (cuerpo.isNullOrBlank()) return null
    return try {
        gson.fromJson(cuerpo, ErrorDto::class.java)
    } catch (e: JsonParseException) {
        null
    } catch (e: IllegalStateException) {
        null
    }
}

/** Mensaje por defecto (en español) de un código HTTP, para cuando el servidor no manda uno. */
fun mensajePorCodigo(codigo: Int): String = when (codigo) {
    400 -> "Los datos enviados no son válidos. Revisa el formulario."
    401 -> MENSAJE_SESION_EXPIRADA
    403 -> "Tu perfil no tiene permiso para realizar esta acción."
    404 -> "El registro solicitado no existe en el servidor."
    405 -> "El servidor no permite esta operación."
    409 -> "Ya existe un registro con esos datos."
    413 -> "Los datos enviados son demasiado grandes."
    422 -> "Los datos no cumplen las reglas del libro de clases."
    in 500..599 -> "El servidor tuvo un problema interno. Intenta más tarde."
    else -> "El servidor respondió con un error inesperado (código $codigo)."
}

/** Respuesta HTTP de error -> Error con el mensaje del servidor (si viene) o el del código; conserva código y campo. */
fun traducirRespuestaHttp(codigo: Int, cuerpo: String?): ApiResult.Error {
    val error = parsearCuerpoDeError(cuerpo)
    val mensaje = error?.error?.takeIf { it.isNotBlank() } ?: mensajePorCodigo(codigo)
    val campo = error?.campo?.takeIf { it.isNotBlank() }
    return ApiResult.Error(mensaje, codigo, campo)
}

/**
 * Ejecuta una llamada de Retrofit y la convierte en [ApiResult]; nunca lanza excepciones, salvo la
 * CancellationException de las corrutinas (cancelar no es un fallo y se debe propagar).
 * El orden de los catch importa: SocketTimeoutException es una IOException.
 */
suspend fun <T> llamarApi(bloque: suspend () -> T): ApiResult<T> =
    try {
        ApiResult.Exito(bloque())
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        traducirRespuestaHttp(e.code(), e.response()?.errorBody()?.string())
    } catch (e: SocketTimeoutException) {
        ApiResult.SinConexion(MENSAJE_TIEMPO_AGOTADO)
    } catch (e: MalformedJsonException) {
        // Gson la lanza como IOException, pero no es un problema de red: el cuerpo no es JSON.
        ApiResult.Error(MENSAJE_RESPUESTA_INVALIDA)
    } catch (e: IOException) {
        ApiResult.SinConexion(MENSAJE_SIN_CONEXION)
    } catch (e: JsonParseException) {
        ApiResult.Error(MENSAJE_RESPUESTA_INVALIDA)
    } catch (e: Exception) {
        ApiResult.Error(MENSAJE_ERROR_INESPERADO)
    }

/** "Probar conexión": GET /health. Solo es Exito si responde el servidor de LibroMpaz y está listo. */
suspend fun probarServidor(servicio: ApiService): ApiResult<SaludDto> =
    when (val r = llamarApi { servicio.salud() }) {
        is ApiResult.Exito ->
            if (r.dato.estado == "ok") r
            else ApiResult.Error("El servidor respondió, pero no está listo (estado: ${r.dato.estado}).")
        is ApiResult.Error ->
            if (r.codigo != null) ApiResult.Error("La dirección responde, pero no es el servidor de LibroMpaz.", r.codigo)
            else r
        is ApiResult.SinConexion -> r
    }
