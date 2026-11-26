package com.librompaz.app.data.repository

import com.librompaz.app.data.MockData
import com.librompaz.app.data.local.InstantaneaServidor
import com.librompaz.app.data.remote.ApiResult
import com.librompaz.app.data.remote.FuenteRemota
import com.librompaz.app.data.remote.LoginResponse
import com.librompaz.app.data.remote.MENSAJE_SIN_CONEXION
import com.librompaz.app.data.remote.OkDto
import com.librompaz.app.data.remote.TokenSesion
import com.librompaz.app.data.remote.UsuarioDto
import com.librompaz.app.domain.ClaveSegura
import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Perfil
import com.librompaz.app.model.TipoAnotacion
import com.librompaz.app.testing.CacheFalsa
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pruebas del repositorio con API + Room como caché, SIN red ni Android: FuenteRemota se simula con
 * MockK y la copia local es CacheFalsa (en memoria).
 */
class LibroMpazApiRepositoryTest {

    private val docente = MockData.usuarios.first()               // U1, docente123
    private val dtoDocente = UsuarioDto(docente.id, docente.nombre, docente.usuario, "DOCENTE")
    private val instantanea = InstantaneaServidor(
        cursos = MockData.cursos,
        estudiantes = MockData.estudiantes,
        asistencias = MockData.asistencias
    )

    private lateinit var cache: CacheFalsa
    private lateinit var remota: FuenteRemota
    private lateinit var sesion: TokenSesion
    private lateinit var repo: LibroMpazApiRepository

    @Before
    fun preparar() {
        cache = CacheFalsa()
        remota = mockk()
        sesion = TokenSesion()
        repo = LibroMpazApiRepository(cache, remota, sesion)
    }

    @Test
    fun `C40 ingresar guarda token y usuario`() = runBlocking {
        coEvery { remota.iniciarSesion(docente.usuario, "docente123") } returns
            ApiResult.Exito(LoginResponse("tk-1", dtoDocente))

        val r = repo.ingresar(docente.usuario, "docente123")

        assertTrue(r is ResultadoLogin.Aceptado)
        assertEquals("tk-1", sesion.token)
        val guardado = cache.buscarUsuario(docente.usuario)!!
        assertEquals(ClaveSegura.hash("docente123"), guardado.claveHash)
        assertTrue("la clave nunca se guarda en claro", guardado.claveHash != "docente123")
    }

    @Test
    fun `C41 ingresar con clave incorrecta`() = runBlocking {
        coEvery { remota.iniciarSesion(any(), any()) } returns ApiResult.Error("Correo o clave incorrectos", 401)

        val r = repo.ingresar(docente.usuario, "mala")

        assertEquals(ResultadoLogin.Rechazado("Correo o clave incorrectos"), r)
        assertNull(sesion.token)
        assertTrue(cache.usuariosGuardados.isEmpty())
    }

    @Test
    fun `C41b ingresar con un perfil desconocido se rechaza`() = runBlocking {
        coEvery { remota.iniciarSesion(any(), any()) } returns
            ApiResult.Exito(LoginResponse("tk", dtoDocente.copy(perfil = "ESTUDIANTE")))

        assertEquals(ResultadoLogin.Rechazado(MENSAJE_CREDENCIALES), repo.ingresar("x@libromp.cl", "x"))
        assertNull(sesion.token)
    }

    @Test
    fun `C42 ingresar sin red con credenciales previas`() = runBlocking {
        cache = CacheFalsa(usuarios = listOf(docente))
        repo = LibroMpazApiRepository(cache, remota, sesion)
        coEvery { remota.iniciarSesion(any(), any()) } returns ApiResult.SinConexion(MENSAJE_SIN_CONEXION)

        val r = repo.ingresar(docente.usuario, "docente123") as ResultadoLogin.SinConexion

        assertEquals(docente, r.usuario)
        assertTrue(r.aviso.startsWith(MENSAJE_SIN_CONEXION))
        assertTrue(r.aviso.endsWith(AVISO_DATOS_SINCRONIZADOS))
    }

    @Test
    fun `C43 ingresar sin red sin credenciales previas`() = runBlocking {
        coEvery { remota.iniciarSesion(any(), any()) } returns ApiResult.SinConexion(MENSAJE_SIN_CONEXION)
        assertEquals(ResultadoLogin.NoDisponible(MENSAJE_SIN_CONEXION), repo.ingresar(docente.usuario, "docente123"))

        cache.guardarUsuario(docente)
        assertEquals(ResultadoLogin.Rechazado(MENSAJE_CREDENCIALES), repo.ingresar(docente.usuario, "otra"))
    }

    @Test
    fun `C44 sincronizar reemplaza la cache una vez`() = runBlocking {
        coEvery { remota.descargarTodo(Perfil.DOCENTE) } returns ApiResult.Exito(instantanea)

        assertEquals(ApiResult.Exito(Unit), repo.sincronizar(docente))

        assertEquals(1, cache.reemplazos)
        assertEquals(MockData.cursos, repo.cursos.first())
        assertEquals(MockData.estudiantes, repo.estudiantes.first())
        assertEquals(MockData.asistencias, repo.asistencias.first())
    }

    @Test
    fun `C45 sincronizar con la API caida deja la cache intacta`() = runBlocking {
        coEvery { remota.descargarTodo(any()) } returns ApiResult.SinConexion(MENSAJE_SIN_CONEXION)
        assertEquals(ApiResult.SinConexion(MENSAJE_SIN_CONEXION), repo.sincronizar(docente))

        coEvery { remota.descargarTodo(any()) } returns ApiResult.Error("Falla", 500)
        assertEquals(ApiResult.Error("Falla", 500), repo.sincronizar(docente))

        assertEquals(0, cache.reemplazos)
    }

    @Test
    fun `C46 sincronizar cuando Room falla`() = runBlocking {
        cache.fallarAlReemplazar = true
        coEvery { remota.descargarTodo(any()) } returns ApiResult.Exito(instantanea)

        assertEquals(ApiResult.Error(MENSAJE_FALLO_CACHE), repo.sincronizar(docente))
    }

    @Test
    fun `C47 escribir correctamente sincroniza una vez`() = runBlocking {
        val estados = mapOf("E3A-1" to EstadoAsistencia.PRESENTE)
        coEvery { remota.guardarAsistencia("C3A", "2026-10-02", estados) } returns ApiResult.Exito(Unit)
        coEvery { remota.descargarTodo(Perfil.DOCENTE) } returns ApiResult.Exito(instantanea)

        val r = repo.guardarAsistencia(docente, "C3A", "2026-10-02", estados, "detalle")

        assertEquals(ApiResult.Exito(Unit), r)
        coVerify(exactly = 1) { remota.guardarAsistencia("C3A", "2026-10-02", estados) }
        coVerify(exactly = 1) { remota.descargarTodo(Perfil.DOCENTE) }
        assertEquals(1, cache.reemplazos)
    }

    @Test
    fun `C47b si la lectura posterior falla el guardado igual cuenta`() = runBlocking {
        coEvery { remota.crearEvaluacion(any(), any(), any(), any()) } returns ApiResult.Exito(Unit)
        coEvery { remota.descargarTodo(any()) } returns ApiResult.SinConexion(MENSAJE_SIN_CONEXION)

        assertEquals(ApiResult.Exito(Unit), repo.crearEvaluacion(docente, "C3A", "MAT", "Prueba", "2026-10-10", "d"))
        assertEquals(0, cache.reemplazos)
    }

    @Test
    fun `C48 escribir con error del servidor no cambia la cache`() = runBlocking {
        val conflicto = ApiResult.Error("Ya existe una clase en ese bloque", 409, "bloque")
        coEvery { remota.crearSesion(any(), any(), any(), any(), any(), any()) } returns conflicto
        val regla = ApiResult.Error("Nota fuera de rango", 422, "nota")
        coEvery { remota.guardarCalificaciones(any(), any(), any()) } returns regla

        assertEquals(conflicto, repo.guardarSesion(docente, "C3A", "MAT", "2026-10-01", "Bloque 1", listOf("OA-MAT-1"), "c", "d"))
        assertEquals(regla, repo.guardarCalificaciones(docente, "EV1", mapOf("E3A-1" to 8.0), emptyList(), "d"))

        assertEquals(0, cache.reemplazos)
        coVerify(exactly = 0) { remota.descargarTodo(any()) }
    }

    @Test
    fun `C49 escribir sin red no guarda nada`() = runBlocking {
        coEvery { remota.crearAnotacion(any(), any(), any()) } returns ApiResult.SinConexion(MENSAJE_SIN_CONEXION)
        coEvery { remota.eliminarEvaluacion(any()) } returns ApiResult.SinConexion(MENSAJE_SIN_CONEXION)

        val r = repo.registrarAnotacion(docente, "E3A-1", TipoAnotacion.POSITIVA, "Texto", "d") as ApiResult.SinConexion
        assertTrue(r.mensaje.endsWith("No se guardó nada."))
        val e = repo.eliminarEvaluacion(docente, MockData.evaluaciones.first(), "d") as ApiResult.SinConexion
        assertTrue(e.mensaje.endsWith("No se guardó nada."))

        assertEquals(0, cache.reemplazos)
    }

    @Test
    fun `C50 asistenciaDe usa la cache sin red`() = runBlocking {
        cache = CacheFalsa(asistenciasLocales = MockData.asistencias)
        repo = LibroMpazApiRepository(cache, remota, sesion)
        val delServidor = listOf(MockData.asistencias.first().copy(estado = EstadoAsistencia.JUSTIFICADO))

        coEvery { remota.asistenciaDe("C3A", "2026-10-01") } returns ApiResult.Exito(delServidor)
        assertEquals(delServidor, repo.asistenciaDe("C3A", "2026-10-01"))

        coEvery { remota.asistenciaDe("C3A", "2026-10-01") } returns ApiResult.SinConexion(MENSAJE_SIN_CONEXION)
        assertEquals(MockData.asistencias, repo.asistenciaDe("C3A", "2026-10-01"))
    }

    @Test
    fun `C51 retirarToken y cerrarSesionRemota`() = runBlocking {
        coEvery { remota.cerrarSesion("tk-1") } returns ApiResult.Exito(OkDto(true))
        sesion.token = "tk-1"

        val token = repo.retirarToken()
        assertEquals("tk-1", token)
        assertNull(sesion.token)
        repo.cerrarSesionRemota(token)
        coVerify(exactly = 1) { remota.cerrarSesion("tk-1") }

        assertNull(repo.retirarToken())
        repo.cerrarSesionRemota(null)
        repo.cerrarSesionRemota("")
        coVerify(exactly = 1) { remota.cerrarSesion(any()) }
    }

    @Test
    fun `lecturas observables y restablecer salen de la cache`() = runBlocking {
        cache.reemplazar(
            InstantaneaServidor(
                asignaturas = MockData.asignaturas, objetivos = MockData.objetivos, cargas = MockData.cargas,
                sesiones = MockData.sesiones, evaluaciones = MockData.evaluaciones,
                calificaciones = MockData.calificaciones, anotaciones = MockData.anotaciones, auditoria = MockData.auditoria
            )
        )
        assertEquals(MockData.asignaturas, repo.asignaturas.first())
        assertEquals(MockData.objetivos, repo.objetivos.first())
        assertEquals(MockData.cargas, repo.cargas.first())
        assertEquals(MockData.cargas.filter { it.docenteId == "U1" }, repo.cargasDe("U1").first())
        assertEquals(MockData.sesiones, repo.sesiones.first())
        assertEquals(MockData.evaluaciones, repo.evaluaciones.first())
        assertEquals(MockData.calificaciones, repo.calificaciones.first())
        assertEquals(MockData.anotaciones, repo.anotaciones.first())
        assertEquals(MockData.auditoria, repo.auditoria.first())
        repo.poblarSiVacia()
        repo.restablecerDatosLocales()   // en modo servidor no hace nada
    }
}
