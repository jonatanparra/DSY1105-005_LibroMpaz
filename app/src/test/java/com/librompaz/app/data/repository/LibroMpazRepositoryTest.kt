package com.librompaz.app.data.repository

import androidx.room.withTransaction
import com.librompaz.app.data.MockData
import com.librompaz.app.data.local.AcademicoDao
import com.librompaz.app.data.local.AnotacionDao
import com.librompaz.app.data.local.AppDatabase
import com.librompaz.app.data.local.AsistenciaDao
import com.librompaz.app.data.local.AuditoriaDao
import com.librompaz.app.data.local.CalificacionDao
import com.librompaz.app.data.local.SesionDao
import com.librompaz.app.data.local.UsuarioDao
import com.librompaz.app.data.remote.ApiResult
import com.librompaz.app.model.Anotacion
import com.librompaz.app.model.Calificacion
import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Evaluacion
import com.librompaz.app.model.Perfil
import com.librompaz.app.model.RegistroAsistencia
import com.librompaz.app.model.RegistroAuditoria
import com.librompaz.app.model.SesionClase
import com.librompaz.app.model.TipoAnotacion
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pruebas del repositorio LOCAL (modo local, Room). La base de datos y los DAO se simulan con MockK:
 * se verifica QUÉ le pide el repositorio a cada DAO (crear, leer, actualizar, eliminar) y que cada
 * escritura quede auditada dentro de la misma transacción (RN-02).
 *
 * db.withTransaction { } es una función de extensión de Room: con mockkStatic se reemplaza por una que
 * simplemente ejecuta el bloque.
 */
class LibroMpazRepositoryTest {

    private val docente = MockData.usuarios.first()

    private lateinit var db: AppDatabase
    private lateinit var usuarioDao: UsuarioDao
    private lateinit var academicoDao: AcademicoDao
    private lateinit var asistenciaDao: AsistenciaDao
    private lateinit var sesionDao: SesionDao
    private lateinit var calificacionDao: CalificacionDao
    private lateinit var anotacionDao: AnotacionDao
    private lateinit var auditoriaDao: AuditoriaDao
    private lateinit var repo: LibroMpazRepository

    private val auditorias = mutableListOf<RegistroAuditoria>()

    @Before
    fun preparar() {
        usuarioDao = mockk(relaxed = true)
        academicoDao = mockk(relaxed = true)
        asistenciaDao = mockk(relaxed = true)
        sesionDao = mockk(relaxed = true)
        calificacionDao = mockk(relaxed = true)
        anotacionDao = mockk(relaxed = true)
        auditoriaDao = mockk(relaxed = true)
        db = mockk(relaxed = true)
        every { db.usuarioDao() } returns usuarioDao
        every { db.academicoDao() } returns academicoDao
        every { db.asistenciaDao() } returns asistenciaDao
        every { db.sesionDao() } returns sesionDao
        every { db.calificacionDao() } returns calificacionDao
        every { db.anotacionDao() } returns anotacionDao
        every { db.auditoriaDao() } returns auditoriaDao

        // Lecturas observables.
        every { academicoDao.cursos() } returns flowOf(MockData.cursos)
        every { academicoDao.cargasDe("U1") } returns flowOf(MockData.cargas.filter { it.docenteId == "U1" })
        every { asistenciaDao.todas() } returns flowOf(MockData.asistencias)
        every { anotacionDao.todas() } returns flowOf(MockData.anotaciones)

        // Cada auditoría insertada se guarda en la lista para revisarla.
        coEvery { auditoriaDao.insertar(any()) } answers { auditorias += firstArg<RegistroAuditoria>() }

        mockkStatic("androidx.room.RoomDatabaseKt")
        coEvery { db.withTransaction(any<suspend () -> Any?>()) } coAnswers {
            secondArg<suspend () -> Any?>().invoke()
        }

        repo = LibroMpazRepository(db)
    }

    @After
    fun limpiar() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
    }

    // ---------- Leer ----------

    @Test
    fun `las lecturas observables vienen de los DAO`() = runBlocking {
        assertEquals(MockData.cursos, repo.cursos.first())
        assertEquals(2, repo.cargasDe("U1").first().size)
        assertEquals(MockData.asistencias, repo.asistencias.first())
        assertEquals(MockData.anotaciones, repo.anotaciones.first())
    }

    @Test
    fun `ingresar compara el hash de la clave`() = runBlocking {
        coEvery { usuarioDao.buscarPorUsuario("docente.mat@libromp.cl") } returns docente
        coEvery { usuarioDao.buscarPorUsuario("nadie@libromp.cl") } returns null

        assertEquals(ResultadoLogin.Aceptado(docente), repo.ingresar("  docente.mat@libromp.cl ", "docente123"))
        assertEquals(ResultadoLogin.Rechazado(MENSAJE_CREDENCIALES), repo.ingresar("docente.mat@libromp.cl", "mala"))
        assertEquals(ResultadoLogin.Rechazado(MENSAJE_CREDENCIALES), repo.ingresar("nadie@libromp.cl", "docente123"))
    }

    @Test
    fun `en modo local no hay token ni sincronizacion`() = runBlocking {
        assertNull(repo.retirarToken())
        repo.cerrarSesionRemota("tk")
        assertEquals(ApiResult.Exito(Unit), repo.sincronizar(docente))
    }

    @Test
    fun `asistenciaDe consulta el curso en la fecha`() = runBlocking {
        coEvery { asistenciaDao.delCursoEnFecha("C3A", "2026-10-01") } returns MockData.asistencias
        assertEquals(MockData.asistencias, repo.asistenciaDe("C3A", "2026-10-01"))
    }

    // ---------- Poblar y restablecer ----------

    @Test
    fun `poblarSiVacia inserta los datos de ejemplo solo una vez`() = runBlocking {
        coEvery { usuarioDao.contar() } returns 0
        repo.poblarSiVacia()
        coVerify(exactly = 1) { usuarioDao.insertarTodos(MockData.usuarios) }
        coVerify(exactly = 1) { academicoDao.insertarCursos(MockData.cursos) }
        coVerify(exactly = 1) { calificacionDao.guardarNotas(MockData.calificaciones) }
        coVerify(exactly = 1) { auditoriaDao.insertarTodos(MockData.auditoria) }

        coEvery { usuarioDao.contar() } returns 5
        repo.poblarSiVacia()
        coVerify(exactly = 1) { usuarioDao.insertarTodos(any()) }
    }

    @Test
    fun `restablecer borra la base local y vuelve a poblarla`() = runBlocking {
        coEvery { usuarioDao.contar() } returns 0
        repo.restablecerDatosLocales()
        verify(exactly = 1) { db.clearAllTables() }
        coVerify(exactly = 1) { usuarioDao.insertarTodos(MockData.usuarios) }
    }

    // ---------- Crear y actualizar (con auditoría) ----------

    @Test
    fun `guardar asistencia nueva se audita como CREAR`() = runBlocking {
        coEvery { asistenciaDao.delCursoEnFecha("C3A", "2026-10-02") } returns emptyList()
        val guardados = slot<List<RegistroAsistencia>>()
        coEvery { asistenciaDao.guardar(capture(guardados)) } returns Unit

        val r = repo.guardarAsistencia(
            docente, "C3A", "2026-10-02",
            mapOf("E3A-1" to EstadoAsistencia.PRESENTE, "E3A-2" to EstadoAsistencia.AUSENTE), "Asistencia 3°A"
        )

        assertEquals(ApiResult.Exito(Unit), r)
        assertEquals(2, guardados.captured.size)
        assertEquals("E3A-1_2026-10-02", guardados.captured.first().id)   // id determinista (RN-05)
        assertEquals(docente.nombre, guardados.captured.first().registradoPor)
        assertEquals("CREAR", auditorias.single().accion)
        assertEquals(Perfil.DOCENTE, auditorias.single().perfil)
    }

    @Test
    fun `corregir asistencia del mismo dia se audita como MODIFICAR`() = runBlocking {
        coEvery { asistenciaDao.delCursoEnFecha("C3A", "2026-10-01") } returns MockData.asistencias
        repo.guardarAsistencia(docente, "C3A", "2026-10-01", mapOf("E3A-2" to EstadoAsistencia.JUSTIFICADO), "d")
        assertEquals("MODIFICAR", auditorias.single().accion)
    }

    @Test
    fun `guardar sesion inserta la clase y la audita`() = runBlocking {
        val sesion = slot<SesionClase>()
        coEvery { sesionDao.insertar(capture(sesion)) } returns Unit

        repo.guardarSesion(docente, "C3A", "MAT", "2026-10-02", "Bloque 2", listOf("OA-MAT-2"), "Contenido", "d")

        assertEquals(listOf("OA-MAT-2"), sesion.captured.oaIds)
        assertEquals(docente.nombre, sesion.captured.registradoPor)
        assertEquals("CREAR", auditorias.single().accion)
    }

    @Test
    fun `crear evaluacion la inserta y la audita`() = runBlocking {
        val evaluacion = slot<Evaluacion>()
        coEvery { calificacionDao.insertarEvaluacion(capture(evaluacion)) } returns Unit

        repo.crearEvaluacion(docente, "C3A", "MAT", "Control 2", "2026-10-05", "d")

        assertEquals("Control 2", evaluacion.captured.nombreInstrumento)
        assertEquals("CREAR", auditorias.single().accion)
    }

    @Test
    fun `guardar notas crea actualiza y elimina las dejadas en blanco`() = runBlocking {
        coEvery { calificacionDao.notasDe("EV1") } returns MockData.calificaciones
        val notas = slot<List<Calificacion>>()
        coEvery { calificacionDao.guardarNotas(capture(notas)) } returns Unit

        repo.guardarCalificaciones(docente, "EV1", mapOf("E3A-1" to 6.5), listOf("E3A-2"), "d")

        assertEquals(listOf(Calificacion("EV1_E3A-1", "EV1", "E3A-1", 6.5, docente.nombre)), notas.captured)
        coVerify(exactly = 1) { calificacionDao.eliminarNotas("EV1", listOf("E3A-2")) }
        assertEquals("MODIFICAR", auditorias.single().accion)
    }

    @Test
    fun `primeras notas sin eliminar ninguna se auditan como CREAR`() = runBlocking {
        coEvery { calificacionDao.notasDe("EV2") } returns emptyList()
        repo.guardarCalificaciones(docente, "EV2", mapOf("E3A-1" to 5.0), emptyList(), "d")
        coVerify(exactly = 0) { calificacionDao.eliminarNotas(any(), any()) }
        assertEquals("CREAR", auditorias.single().accion)
    }

    @Test
    fun `registrar anotacion la firma con el usuario`() = runBlocking {
        val anotacion = slot<Anotacion>()
        coEvery { anotacionDao.insertar(capture(anotacion)) } returns Unit

        repo.registrarAnotacion(docente, "E3A-1", TipoAnotacion.POSITIVA, "Ayuda a sus compañeros.", "d")

        assertEquals(docente.nombre, anotacion.captured.firmadoPor)
        assertTrue(anotacion.captured.fechaHora.isNotBlank())
        assertEquals("CREAR", auditorias.single().accion)
    }

    // ---------- Eliminar ----------

    @Test
    fun `eliminar evaluacion la borra y lo audita`() = runBlocking {
        val evaluacion = MockData.evaluaciones.first()
        val r = repo.eliminarEvaluacion(docente, evaluacion, "Evaluación y sus notas")
        assertEquals(ApiResult.Exito(Unit), r)
        coVerify(exactly = 1) { calificacionDao.eliminarEvaluacion(evaluacion) }
        assertEquals("ELIMINAR", auditorias.single().accion)
        assertEquals("Evaluación y sus notas", auditorias.single().detalle)
    }
}
