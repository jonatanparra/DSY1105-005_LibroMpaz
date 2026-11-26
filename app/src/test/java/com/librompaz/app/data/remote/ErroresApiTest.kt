package com.librompaz.app.data.remote

import com.google.gson.JsonParseException
import io.mockk.coEvery
import io.mockk.mockk
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

/**
 * Pruebas del manejo de errores (ErroresApi.kt) y de ApiResult, sin red: las excepciones se simulan
 * lanzándolas dentro del bloque que recibe llamarApi.
 */
class ErroresApiTest {

    private fun httpException(codigo: Int, cuerpo: String = ""): HttpException =
        HttpException(Response.error<Any>(codigo, cuerpo.toResponseBody("application/json".toMediaType())))

    private val salud = SaludDto("ok", "librompaz-api", "1.0.0", "2026-11-25T10:00:00", true)

    @Test
    fun `C07 parsearCuerpoDeError lee el JSON de error`() {
        assertEquals(ErrorDto("Ya existe", "bloque"), parsearCuerpoDeError("""{"error":"Ya existe","campo":"bloque"}"""))
        assertEquals(ErrorDto("Sin campo", null), parsearCuerpoDeError("""{"error":"Sin campo"}"""))
        assertNull(parsearCuerpoDeError("<html>"))
        assertNull(parsearCuerpoDeError("""{"error": """))
        assertNull(parsearCuerpoDeError(null))
        assertNull(parsearCuerpoDeError(""))
        assertNull(parsearCuerpoDeError("   "))
    }

    @Test
    fun `C08 mensajePorCodigo entrega un texto por codigo`() {
        assertEquals(MENSAJE_SESION_EXPIRADA, mensajePorCodigo(401))
        val textos = listOf(400, 403, 404, 405, 409, 413, 422, 500).map { mensajePorCodigo(it) }
        assertEquals("cada código debe tener su propio texto", textos.size, textos.toSet().size)
        assertNotEquals(mensajePorCodigo(403), mensajePorCodigo(404))
        assertNotEquals(mensajePorCodigo(404), mensajePorCodigo(409))
        assertTrue(mensajePorCodigo(503).contains("servidor"))
        assertTrue(mensajePorCodigo(418).contains("418"))
    }

    @Test
    fun `C09 traducirRespuestaHttp usa el mensaje del servidor`() {
        val r = traducirRespuestaHttp(409, """{"error":"Ya existe una clase en ese bloque","campo":"bloque"}""")
        assertEquals(ApiResult.Error("Ya existe una clase en ese bloque", 409, "bloque"), r)
    }

    @Test
    fun `C10 traducirRespuestaHttp sin cuerpo usa el mensaje por codigo`() {
        assertEquals(ApiResult.Error(mensajePorCodigo(404), 404, null), traducirRespuestaHttp(404, null))
        // Mensaje y campo vacíos se tratan como ausentes.
        assertEquals(ApiResult.Error(mensajePorCodigo(422), 422, null), traducirRespuestaHttp(422, """{"error":"","campo":""}"""))
    }

    @Test
    fun `C11 llamarApi devuelve Exito`() = runBlocking {
        assertEquals(ApiResult.Exito(42), llamarApi { 42 })
    }

    @Test
    fun `C12 llamarApi traduce los codigos 400 401 403 404 y 409`() = runBlocking {
        for (codigo in listOf(400, 401, 403, 404, 409)) {
            val r = llamarApi<Unit> { throw httpException(codigo, """{"error":"mensaje $codigo"}""") }
            assertTrue(r is ApiResult.Error)
            r as ApiResult.Error
            assertEquals(codigo, r.codigo)
            assertEquals("mensaje $codigo", r.mensaje)
            assertEquals(codigo == 401, r.sesionExpirada)
        }
    }

    @Test
    fun `C13 llamarApi distingue sin conexion y tiempo agotado`() = runBlocking {
        assertEquals(ApiResult.SinConexion(MENSAJE_SIN_CONEXION), llamarApi<Unit> { throw IOException("sin red") })
        assertEquals(ApiResult.SinConexion(MENSAJE_TIEMPO_AGOTADO), llamarApi<Unit> { throw SocketTimeoutException() })
    }

    @Test
    fun `C14 llamarApi detecta un cuerpo mal formado`() = runBlocking {
        assertEquals(ApiResult.Error(MENSAJE_RESPUESTA_INVALIDA), llamarApi<Unit> { throw JsonParseException("x") })
        assertEquals(
            ApiResult.Error(MENSAJE_RESPUESTA_INVALIDA),
            llamarApi<Unit> { throw com.google.gson.stream.MalformedJsonException("x") }
        )
        assertEquals(ApiResult.Error(MENSAJE_ERROR_INESPERADO), llamarApi<Unit> { throw IllegalStateException("x") })
    }

    @Test
    fun `C15 llamarApi no se traga la cancelacion`() {
        try {
            runBlocking { llamarApi<Unit> { throw CancellationException("cancelada") } }
            fail("la CancellationException debía propagarse")
        } catch (e: CancellationException) {
            assertEquals("cancelada", e.message)
        }
    }

    @Test
    fun `C16 probarServidor consulta health`() = runBlocking {
        val servicio = mockk<ApiService>()

        coEvery { servicio.salud() } returns salud
        assertEquals(ApiResult.Exito(salud), probarServidor(servicio))

        coEvery { servicio.salud() } returns salud.copy(estado = "iniciando")
        val noListo = probarServidor(servicio) as ApiResult.Error
        assertTrue(noListo.mensaje.contains("iniciando"))

        coEvery { servicio.salud() } throws httpException(404)
        val otro = probarServidor(servicio) as ApiResult.Error
        assertTrue(otro.mensaje.contains("no es el servidor de LibroMpaz"))
        assertEquals(404, otro.codigo)

        coEvery { servicio.salud() } throws IOException()
        assertEquals(ApiResult.SinConexion(MENSAJE_SIN_CONEXION), probarServidor(servicio))

        coEvery { servicio.salud() } throws JsonParseException("x")
        assertEquals(ApiResult.Error(MENSAJE_RESPUESTA_INVALIDA), probarServidor(servicio))
    }

    @Test
    fun `C17 ApiResult mapear mensajeDeFallo y obtenerOSalir`() {
        assertEquals(ApiResult.Exito(6), ApiResult.Exito(2).mapear { it * 3 })
        val error: ApiResult<Int> = ApiResult.Error("x", 409)
        assertSame(error, error.mapear { it * 3 })
        val sinRed: ApiResult<Int> = ApiResult.SinConexion("sin red")
        assertSame(sinRed, sinRed.mapear { it * 3 })

        assertNull(ApiResult.Exito(1).mensajeDeFallo)
        assertEquals("x", error.mensajeDeFallo)
        assertEquals("sin red", sinRed.mensajeDeFallo)

        fun sumarUno(r: ApiResult<Int>): ApiResult<Int> {
            val valor = r.obtenerOSalir { return it }
            return ApiResult.Exito(valor + 1)
        }
        assertEquals(ApiResult.Exito(3), sumarUno(ApiResult.Exito(2)))
        assertEquals(error, sumarUno(error))
        assertEquals(sinRed, sumarUno(sinRed))
        assertFalse(ApiResult.Error("x", 500).sesionExpirada)
    }
}
