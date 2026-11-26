package com.librompaz.app.data.remote

import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Perfil
import com.librompaz.app.model.TipoAnotacion
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pruebas de la capa remota contra un servidor simulado (MockWebServer): ApiClient real (interceptores y
 * timeouts), ApiService (Retrofit + Gson), llamarApi y FuenteRemota. No necesitan el backend ni internet.
 */
class ApiServiceMockWebServerTest {

    private lateinit var servidor: MockWebServer
    private lateinit var sesion: TokenSesion
    private lateinit var cliente: ApiClient
    private lateinit var api: ApiService
    private lateinit var fuente: FuenteRemota

    @Before
    fun preparar() {
        servidor = MockWebServer().apply { start() }
        sesion = TokenSesion()
        cliente = ApiClient(sesion)
        api = cliente.servicio(servidor.url("/").toString())
        fuente = FuenteRemota { api }
    }

    @After
    fun cerrar() {
        servidor.shutdown()
    }

    private fun responder(codigo: Int, cuerpo: String = "") =
        servidor.enqueue(MockResponse().setResponseCode(codigo).setHeader("Content-Type", "application/json").setBody(cuerpo))

    @Test
    fun `C25 health responde ok`() = runBlocking {
        responder(200, """{"estado":"ok","servicio":"librompaz-api","version":"1.0.0","hora":"10:00","aislado":true}""")
        val r = probarServidor(api)
        assertTrue(r is ApiResult.Exito)
        assertEquals("ok", (r as ApiResult.Exito).dato.estado)
        assertEquals("/health", servidor.takeRequest().path)
    }

    @Test
    fun `C26 login correcto entrega token y usuario`() = runBlocking {
        responder(200, """{"token":"tk-1","usuario":{"id":"U1","nombre":"Docente","usuario":"docente.mat@libromp.cl","perfil":"DOCENTE"}}""")
        val r = fuente.iniciarSesion("docente.mat@libromp.cl", "docente123") as ApiResult.Exito
        assertEquals("tk-1", r.dato.token)
        assertEquals("U1", r.dato.usuario.id)
        val peticion = servidor.takeRequest()
        assertEquals("POST", peticion.method)
        assertEquals("/auth/login", peticion.path)
        val cuerpo = peticion.body.readUtf8()
        assertTrue(cuerpo.contains("\"usuario\":\"docente.mat@libromp.cl\""))
        assertTrue(cuerpo.contains("\"clave\":\"docente123\""))
    }

    @Test
    fun `C27 login 401 es sesion expirada`() = runBlocking {
        responder(401, """{"error":"Correo o clave incorrectos"}""")
        val r = fuente.iniciarSesion("x@libromp.cl", "mala") as ApiResult.Error
        assertEquals("Correo o clave incorrectos", r.mensaje)
        assertTrue(r.sesionExpirada)
    }

    @Test
    fun `C28 400 trae el campo con el problema`() = runBlocking {
        responder(400, """{"error":"El nombre es obligatorio","campo":"nombreInstrumento"}""")
        val r = fuente.crearEvaluacion("C3A", "MAT", "", "2026-10-10") as ApiResult.Error
        assertEquals(400, r.codigo)
        assertEquals("nombreInstrumento", r.campo)
        assertEquals("El nombre es obligatorio", r.mensaje)
    }

    @Test
    fun `C29 403 sin permiso`() = runBlocking {
        responder(403, """{"error":"Tu perfil no puede registrar anotaciones"}""")
        val r = fuente.crearAnotacion("E3A-1", TipoAnotacion.POSITIVA, "Texto") as ApiResult.Error
        assertEquals(403, r.codigo)
        assertEquals("Tu perfil no puede registrar anotaciones", r.mensaje)
    }

    @Test
    fun `C30 404 no encontrado`() = runBlocking {
        responder(404)
        val r = fuente.eliminarEvaluacion("NO-EXISTE") as ApiResult.Error
        assertEquals(404, r.codigo)
        assertEquals(mensajePorCodigo(404), r.mensaje)
        val peticion = servidor.takeRequest()
        assertEquals("DELETE", peticion.method)
        assertEquals("/evaluaciones/NO-EXISTE", peticion.path)
    }

    @Test
    fun `C31 409 registro repetido`() = runBlocking {
        responder(409, """{"error":"Ya existe una clase en ese bloque","campo":"bloque"}""")
        val r = fuente.crearSesion("C3A", "MAT", "2026-10-01", "Bloque 1", listOf("OA-MAT-1"), "Conteo") as ApiResult.Error
        assertEquals(ApiResult.Error("Ya existe una clase en ese bloque", 409, "bloque"), r)
        val cuerpo = servidor.takeRequest().body.readUtf8()
        assertTrue(cuerpo.contains("\"oaIds\":[\"OA-MAT-1\"]"))
        // El servidor firma, pone la hora y audita: la app no los envía.
        assertFalse(cuerpo.contains("registradoPor"))
        assertFalse(cuerpo.contains("fechaHora"))
    }

    @Test
    fun `C32 422 regla de negocio`() = runBlocking {
        responder(422, """{"error":"La fecha no puede ser futura","campo":"fecha"}""")
        val r = fuente.crearEvaluacion("C3A", "MAT", "Prueba", "2099-01-01") as ApiResult.Error
        assertEquals(ApiResult.Error("La fecha no puede ser futura", 422, "fecha"), r)
    }

    @Test
    fun `C33 cuerpo mal formado`() = runBlocking {
        responder(200, "<html>no es json</html>")
        assertEquals(ApiResult.Error(MENSAJE_RESPUESTA_INVALIDA), llamarApi { api.salud() })
    }

    @Test
    fun `C34 servidor apagado es sin conexion`() = runBlocking {
        servidor.shutdown()
        assertEquals(ApiResult.SinConexion(MENSAJE_SIN_CONEXION), fuente.iniciarSesion("a@libromp.cl", "x"))
    }

    @Test
    fun `C35 respuesta lenta es tiempo agotado`() = runBlocking {
        servidor.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertEquals(ApiResult.SinConexion(MENSAJE_TIEMPO_AGOTADO), llamarApi { api.salud() })
    }

    @Test
    fun `C36 el token viaja como Bearer`() = runBlocking {
        responder(200, "[]")
        responder(200, "[]")
        responder(200, """{"ok":true}""")

        sesion.token = "abc"
        llamarApi { api.cursos() }
        assertEquals("Bearer abc", servidor.takeRequest().getHeader("Authorization"))

        sesion.token = null
        llamarApi { api.cursos() }
        assertNull(servidor.takeRequest().getHeader("Authorization"))

        // El logout lleva el encabezado a mano: el interceptor no lo duplica.
        sesion.token = "abc"
        fuente.cerrarSesion("abc")
        val logout = servidor.takeRequest()
        assertEquals(listOf("Bearer abc"), logout.headers.values("Authorization"))
    }

    @Test
    fun `C37 un host no local se bloquea sin abrir conexion`() = runBlocking {
        val publico = cliente.servicio("https://api.ejemplo.com/")
        val r = llamarApi { publico.salud() }
        assertEquals(ApiResult.SinConexion(MENSAJE_SIN_CONEXION), r)
        assertEquals(0, servidor.requestCount)
    }

    @Test
    fun `C38 guardar asistencia envia ruta y cuerpo correctos`() = runBlocking {
        responder(200, """{"accion":"CREAR","total":2,"registros":[]}""")
        val r = fuente.guardarAsistencia(
            "C3A", "2026-10-02",
            linkedMapOf("E3A-1" to EstadoAsistencia.PRESENTE, "E3A-2" to EstadoAsistencia.AUSENTE)
        )
        assertEquals(ApiResult.Exito(Unit), r)
        val peticion = servidor.takeRequest()
        assertEquals("PUT", peticion.method)
        assertEquals("/cursos/C3A/asistencia/2026-10-02", peticion.path)
        assertEquals(
            """{"registros":[{"estudianteId":"E3A-1","estado":"PRESENTE"},{"estudianteId":"E3A-2","estado":"AUSENTE"}]}""",
            peticion.body.readUtf8()
        )
    }

    @Test
    fun `C39 guardar calificaciones envia la nota como numero`() = runBlocking {
        responder(200, """{"guardadas":1,"eliminadas":1,"calificaciones":[]}""")
        val r = fuente.guardarCalificaciones("EV1", mapOf("E3A-1" to 5.8), listOf("E3A-2"))
        assertEquals(ApiResult.Exito(Unit), r)
        val peticion = servidor.takeRequest()
        assertEquals("PUT", peticion.method)
        assertEquals("/evaluaciones/EV1/calificaciones", peticion.path)
        assertEquals("""{"notas":[{"estudianteId":"E3A-1","nota":5.8}],"sinNota":["E3A-2"]}""", peticion.body.readUtf8())
    }

    // ---------- ApiClient y FuenteRemota.descargarTodo ----------

    @Test
    fun `ApiClient reutiliza el servicio de la misma URL`() {
        val url = servidor.url("/").toString()
        assertSame(cliente.servicio(url), cliente.servicio(url))
        assertNotSame(cliente.servicio(url), cliente.servicio("http://10.0.2.2:3000/"))
    }

    /** Servidor simulado que responde cada colección y anota las rutas pedidas. */
    private fun servidorConDatos(fallarEn: String? = null): MutableList<String> {
        val pedidas = mutableListOf<String>()
        servidor.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val ruta = request.path!!.substringBefore('?').removePrefix("/")
                synchronized(pedidas) { pedidas += ruta }
                if (ruta == fallarEn) return MockResponse().setResponseCode(500)
                val cuerpo = when (ruta) {
                    "cursos" -> """[{"id":"C3A","nombre":"3° Básico A"}]"""
                    "asignaturas" -> """[{"id":"MAT","nombre":"Matemática"}]"""
                    "objetivos" -> """[{"id":"OA-MAT-1","asignaturaId":"MAT","codigo":"OA 1","descripcion":"Contar"}]"""
                    "estudiantes" -> """[{"id":"E3A-1","nombreFicticio":"Estudiante 3A-01","cursoId":"C3A"}]"""
                    "cargas" -> """[{"id":"CD1","docenteId":"U1","cursoId":"C3A","asignaturaId":"MAT"}]"""
                    "asistencias" -> """[{"id":"A1","estudianteId":"E3A-1","cursoId":"C3A","fecha":"2026-10-01","estado":"PRESENTE","registradoPor":"D","fechaHoraRegistro":"x"},
                                        {"id":"A2","estudianteId":"E3A-2","cursoId":"C3A","fecha":"2026-10-01","estado":"XYZ","registradoPor":"D","fechaHoraRegistro":"x"}]"""
                    "sesiones" -> """[{"id":"S1","cursoId":"C3A","asignaturaId":"MAT","fecha":"2026-10-01","bloque":"Bloque 1","oaIds":["OA-MAT-1"],"contenido":"c","registradoPor":"D","fechaHoraRegistro":"x"}]"""
                    "evaluaciones" -> """[{"id":"EV1","cursoId":"C3A","asignaturaId":"MAT","nombreInstrumento":"Prueba","fecha":"2026-09-25"}]"""
                    "calificaciones" -> """[{"id":"EV1_E3A-1","evaluacionId":"EV1","estudianteId":"E3A-1","nota":6.2,"registradoPor":"D"}]"""
                    "anotaciones" -> """[{"id":"AN1","estudianteId":"E3A-1","tipo":"POSITIVA","descripcion":"d","fechaHora":"x","firmadoPor":"D"}]"""
                    "auditoria" -> """[{"id":"AU1","usuario":"D","perfil":"DOCENTE","accion":"CREAR","detalle":"d","fechaHora":"x"}]"""
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody(cuerpo)
            }
        }
        return pedidas
    }

    @Test
    fun `descargarTodo para UTP no pide asistencias anotaciones ni auditoria`() = runBlocking {
        val pedidas = servidorConDatos()
        val r = fuente.descargarTodo(Perfil.UTP) as ApiResult.Exito
        assertFalse(pedidas.contains("asistencias"))
        assertFalse(pedidas.contains("anotaciones"))
        assertFalse(pedidas.contains("auditoria"))
        assertTrue(r.dato.asistencias.isEmpty())
        assertEquals(1, r.dato.sesiones.size)
        assertEquals(1, r.dato.calificaciones.size)
    }

    @Test
    fun `descargarTodo para Direccion pide la auditoria y descarta enums desconocidos`() = runBlocking {
        val pedidas = servidorConDatos()
        val r = fuente.descargarTodo(Perfil.DIRECCION) as ApiResult.Exito
        assertTrue(pedidas.contains("auditoria"))
        assertEquals(1, r.dato.auditoria.size)
        assertEquals("la fila con estado XYZ se descarta", 1, r.dato.asistencias.size)
        assertEquals(1, r.dato.anotaciones.size)
        assertEquals(1, r.dato.cursos.size)
        assertEquals(1, r.dato.objetivos.size)
    }

    @Test
    fun `descargarTodo con un 500 devuelve el fallo y no una descarga parcial`() = runBlocking {
        servidorConDatos(fallarEn = "sesiones")
        val r = fuente.descargarTodo(Perfil.DOCENTE)
        assertTrue(r is ApiResult.Error)
        assertEquals(500, (r as ApiResult.Error).codigo)
    }

    @Test
    fun `descargarTodo falla limpio si no se puede armar el servicio`() = runBlocking {
        val rota = FuenteRemota { throw IllegalArgumentException("URL inválida") }
        assertEquals(ApiResult.Error(MENSAJE_ERROR_INESPERADO), rota.descargarTodo(Perfil.DOCENTE))
    }

    @Test
    fun `asistenciaDe envia curso y fecha y descarta estados desconocidos`() = runBlocking {
        val pedidas = servidorConDatos()
        val r = fuente.asistenciaDe("C3A", "2026-10-01") as ApiResult.Exito
        assertEquals(1, r.dato.size)
        assertEquals(listOf("asistencias"), pedidas)
        // (el dispatcher quita la consulta; se revisa la petición registrada)
        val peticion = servidor.takeRequest()
        assertEquals("/asistencias?cursoId=C3A&fecha=2026-10-01", peticion.path)
    }
}
