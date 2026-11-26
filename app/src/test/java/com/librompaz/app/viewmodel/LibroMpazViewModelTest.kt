package com.librompaz.app.viewmodel

import android.app.Application
import com.librompaz.app.data.remote.ApiResult
import com.librompaz.app.data.remote.ConfigServidor
import com.librompaz.app.data.remote.MENSAJE_SESION_EXPIRADA
import com.librompaz.app.data.remote.MENSAJE_SIN_CONEXION
import com.librompaz.app.data.remote.SaludDto
import com.librompaz.app.data.repository.MENSAJE_CREDENCIALES
import com.librompaz.app.data.repository.PreferenciaModoPersistente
import com.librompaz.app.data.repository.ResultadoLogin
import com.librompaz.app.domain.MENSAJE_EVALUACION_INEXISTENTE
import com.librompaz.app.domain.MENSAJE_LISTA_ASISTENCIA
import com.librompaz.app.domain.PoliticaAcceso
import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Perfil
import com.librompaz.app.model.TipoAnotacion
import com.librompaz.app.testing.AlmacenModoFalso
import com.librompaz.app.testing.AlmacenServidorFalso
import com.librompaz.app.testing.RepositorioEnMemoria
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pruebas unitarias del ViewModel (MVVM). Se ejecutan en la JVM, sin emulador:
 *  - Los repositorios son dobles en memoria ([RepositorioEnMemoria]) con los datos de MockData.
 *  - La preferencia de modo y la dirección del servidor se guardan en memoria.
 *  - "Probar conexión" es una función simulada: no hay red.
 *  - Application es un mock de MockK y Dispatchers.Main se reemplaza por un dispatcher de prueba,
 *    así viewModelScope ejecuta las corrutinas de inmediato.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibroMpazViewModelTest {

    private lateinit var local: RepositorioEnMemoria
    private lateinit var remoto: RepositorioEnMemoria
    private lateinit var almacenModo: AlmacenModoFalso
    private lateinit var almacenServidor: AlmacenServidorFalso
    private var respuestaSalud: ApiResult<SaludDto> = ApiResult.Exito(SaludDto("ok", "librompaz-api", "1.0", "x", true))
    private val urlsProbadas = mutableListOf<String>()
    private var hayRed = true

    @Before
    fun preparar() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        local = RepositorioEnMemoria()
        remoto = RepositorioEnMemoria()
        almacenModo = AlmacenModoFalso()
        almacenServidor = AlmacenServidorFalso()
    }

    @After
    fun limpiar() {
        Dispatchers.resetMain()
    }

    /** ViewModel en modo local ([modoLocal] = true) o en modo servidor. */
    private fun crear(modoLocal: Boolean = true): LibroMpazViewModel {
        almacenModo.valor = modoLocal
        val dependencias = DependenciasViewModel(
            modo = PreferenciaModoPersistente(almacenModo, valorInicial = true),
            repositorioLocal = local,
            repositorioServidor = remoto,
            servidor = lazy { almacenServidor },
            probarUrl = { url ->
                urlsProbadas += url
                respuestaSalud
            },
            hayRed = { hayRed }
        )
        return LibroMpazViewModel(mockk<Application>(relaxed = true), dependencias)
    }

    private fun LibroMpazViewModel.entrarComo(correo: String, clave: String): Perfil? {
        var perfil: Perfil? = null
        onUsuarioChange(correo)
        onClaveChange(clave)
        ingresar { perfil = it }
        return perfil
    }

    private fun LibroMpazViewModel.entrarDocenteMat() = entrarComo("docente.mat@libromp.cl", "docente123")

    // =====================================================================
    // Arranque y login (RF-01)
    // =====================================================================

    @Test
    fun `al arrancar puebla las bases y queda listo`() {
        val vm = crear()
        assertTrue(vm.datosListos.value)
        assertEquals(listOf("poblarSiVacia"), local.llamadas)
        assertEquals(listOf("poblarSiVacia"), remoto.llamadas)
        assertEquals(2, vm.cursos.value.size)
        assertEquals("", vm.servidorVigente.value)
    }

    @Test
    fun `si la base falla al arrancar avisa en el login`() {
        local.lanzar = IllegalStateException("disco lleno")
        val vm = crear()
        assertTrue(vm.datosListos.value)
        assertEquals("No se pudo preparar la base de datos.", vm.login.value.errores.general)
    }

    @Test
    fun `una base incompatible en modo servidor no cierra la app`() {
        // Caso real: el equipo tenía la EP2 instalada con otra libro_mpaz.db y Room lanzaba
        // IllegalStateException al leer; sin el catch, viewModelScope cerraba la app al abrir.
        remoto.fallarLecturas = true
        val vm = crear(modoLocal = false)
        assertTrue(vm.cursos.value.isEmpty())
        assertEquals(MENSAJE_ERROR_LECTURA, vm.login.value.errores.general)
        assertEquals(MENSAJE_ERROR_LECTURA, vm.aviso.value?.texto)

        // Volver a modo local sigue funcionando: la lectura se reconecta a la base local.
        vm.usarModoLocal()
        assertEquals(2, vm.cursos.value.size)
    }

    @Test
    fun `en modo servidor muestra la direccion vigente al arrancar`() {
        almacenServidor.guardada = "http://192.168.1.10:3000/"
        val vm = crear(modoLocal = false)
        assertEquals("http://192.168.1.10:3000/", vm.servidorVigente.value)
    }

    @Test
    fun `login con campos vacios valida sin llamar al repositorio`() {
        val vm = crear()
        assertNull(vm.entrarComo("", ""))
        assertNotNull(vm.login.value.errores.usuario)
        assertNotNull(vm.login.value.errores.clave)
        assertFalse(local.llamadas.contains("ingresar"))

        vm.onUsuarioChange("no-es-correo")
        assertNull(vm.login.value.errores.usuario)   // al escribir se limpia el error del campo
        vm.ingresar { }
        assertEquals("El correo no tiene un formato válido", vm.login.value.errores.usuario)
    }

    @Test
    fun `login local correcto deja la sesion y limpia el formulario`() {
        val vm = crear()
        assertEquals(Perfil.DOCENTE, vm.entrarDocenteMat())
        assertEquals("U1", vm.usuarioActivo.value?.id)
        assertEquals(LoginUiState(), vm.login.value)
        assertFalse("en modo local no se sincroniza", local.llamadas.contains("sincronizar"))
        assertEquals(2, vm.misCargas.value.size)
    }

    @Test
    fun `login con clave incorrecta muestra un mensaje generico`() {
        val vm = crear()
        assertNull(vm.entrarComo("docente.mat@libromp.cl", "mala"))
        assertNull(vm.usuarioActivo.value)
        assertEquals(MENSAJE_CREDENCIALES, vm.login.value.errores.general)
        assertFalse(vm.login.value.ingresando)
        vm.onClaveChange("otra")
        assertNull(vm.login.value.errores.general)
    }

    @Test
    fun `login que lanza una excepcion no cierra la app`() {
        val vm = crear()
        local.lanzar = IllegalStateException("x")
        vm.entrarDocenteMat()
        assertEquals("No se pudo ingresar. Intenta nuevamente.", vm.login.value.errores.general)
    }

    @Test
    fun `login en modo servidor sincroniza los datos del perfil`() {
        val vm = crear(modoLocal = false)
        assertEquals(Perfil.DOCENTE, vm.entrarDocenteMat())
        assertTrue(remoto.llamadas.contains("sincronizar"))
        assertFalse(local.llamadas.contains("ingresar"))
        assertEquals(EstadoSincronizacion.AlDia, vm.estadoSync.value)
    }

    @Test
    fun `login en modo servidor con sincronizacion sin red informa el banner`() {
        hayRed = false
        remoto.resultadoSincronizar = ApiResult.SinConexion(MENSAJE_SIN_CONEXION)
        val vm = crear(modoLocal = false)
        vm.entrarDocenteMat()
        val estado = vm.estadoSync.value as EstadoSincronizacion.SinConexion
        assertTrue(estado.mensaje.startsWith(MENSAJE_SIN_CONEXION))
        assertTrue(estado.mensaje.contains("no tiene una red activa"))
    }

    @Test
    fun `sincronizacion con 401 cierra la sesion`() {
        remoto.resultadoSincronizar = ApiResult.Error("vencida", 401)
        val vm = crear(modoLocal = false)
        vm.entrarDocenteMat()
        assertNull(vm.usuarioActivo.value)
        assertEquals(MENSAJE_SESION_EXPIRADA, vm.login.value.errores.general)
    }

    @Test
    fun `sincronizacion con otro error muestra el fallo y se puede reintentar`() {
        remoto.resultadoSincronizar = ApiResult.Error("Falla del servidor", 500)
        val vm = crear(modoLocal = false)
        vm.entrarDocenteMat()
        assertEquals(EstadoSincronizacion.Fallo("Falla del servidor"), vm.estadoSync.value)

        remoto.resultadoSincronizar = ApiResult.Exito(Unit)
        vm.sincronizar()
        assertEquals(EstadoSincronizacion.AlDia, vm.estadoSync.value)

        remoto.lanzar = IllegalStateException("x")
        vm.sincronizar()
        assertEquals(EstadoSincronizacion.Fallo("No se pudo sincronizar. Intenta nuevamente."), vm.estadoSync.value)
    }

    @Test
    fun `reintentar sin sesion no hace nada`() {
        val vm = crear(modoLocal = false)
        vm.sincronizar()
        assertFalse(remoto.llamadas.contains("sincronizar"))
    }

    @Test
    fun `login sin conexion con credenciales previas entra con aviso`() {
        val usuario = com.librompaz.app.data.MockData.usuarios.first()
        remoto.resultadoIngreso = ResultadoLogin.SinConexion(usuario, "Sin servidor.")
        val vm = crear(modoLocal = false)
        assertEquals(Perfil.DOCENTE, vm.entrarDocenteMat())
        assertEquals(EstadoSincronizacion.SinConexion("Sin servidor."), vm.estadoSync.value)
    }

    @Test
    fun `login sin conexion y sin credenciales previas sugiere el modo local`() {
        remoto.resultadoIngreso = ResultadoLogin.NoDisponible(MENSAJE_SIN_CONEXION)
        val vm = crear(modoLocal = false)
        assertNull(vm.entrarDocenteMat())
        assertTrue(vm.login.value.errores.general!!.contains("modo local"))
    }

    @Test
    fun `logout cierra la sesion local y avisa al servidor`() {
        val vm = crear(modoLocal = false)
        vm.entrarDocenteMat()
        remoto.token = "tk-1"
        vm.seleccionarCurso("C3A", "MAT")
        vm.logout()
        assertNull(vm.usuarioActivo.value)
        assertNull(vm.cursoSeleccionadoId.value)
        assertTrue(remoto.llamadas.contains("cerrarSesionRemota:tk-1"))
        assertTrue(vm.misCargas.value.isEmpty())
    }

    // =====================================================================
    // Cuadro "Servidor" y cambio de modo
    // =====================================================================

    @Test
    fun `probar conexion con una direccion publica no hace ninguna peticion`() {
        val vm = crear(modoLocal = false)
        vm.abrirServidor()
        vm.onUrlServidorChange("https://api.ejemplo.com")
        vm.probarConexion()
        assertEquals(ConfigServidor.MENSAJE_NO_LOCAL, vm.servidorUi.value.error)
        assertTrue(urlsProbadas.isEmpty())
    }

    @Test
    fun `probar conexion correcta no guarda la direccion`() {
        val vm = crear(modoLocal = false)
        vm.onUrlServidorChange("192.168.1.10:3000")
        vm.probarConexion()
        assertEquals(listOf("http://192.168.1.10:3000/"), urlsProbadas)
        assertEquals("Conexión correcta con http://192.168.1.10:3000/", vm.servidorUi.value.resultado)
        assertFalse(vm.servidorUi.value.resultadoEsError)
        assertFalse(vm.servidorUi.value.probando)
        assertNull(almacenServidor.guardada)
    }

    @Test
    fun `probar conexion fallida muestra el error`() {
        respuestaSalud = ApiResult.SinConexion(MENSAJE_SIN_CONEXION)
        val vm = crear(modoLocal = false)
        vm.onUrlServidorChange("10.0.2.2:3000")
        vm.probarConexion()
        assertEquals(MENSAJE_SIN_CONEXION, vm.servidorUi.value.resultado)
        assertTrue(vm.servidorUi.value.resultadoEsError)
    }

    @Test
    fun `guardar servidor solo acepta direcciones locales`() {
        val vm = crear(modoLocal = false)
        vm.onUrlServidorChange("8.8.8.8:3000")
        assertFalse(vm.guardarServidor())
        assertNull(almacenServidor.guardada)
        assertEquals(ConfigServidor.MENSAJE_NO_LOCAL, vm.servidorUi.value.error)

        vm.onUrlServidorChange("aula-pc:3000")
        assertTrue(vm.guardarServidor())
        assertEquals("http://aula-pc:3000/", almacenServidor.guardada)
        assertEquals("http://aula-pc:3000/", vm.servidorVigente.value)

        vm.restablecerServidor()
        assertNull(almacenServidor.guardada)
        assertEquals(ConfigServidor.URL_EMULADOR, vm.servidorVigente.value)
    }

    @Test
    fun `cambiar de modo cierra la sesion abierta`() {
        val vm = crear(modoLocal = true)
        vm.entrarDocenteMat()
        vm.abrirServidor()
        assertEquals("", vm.servidorUi.value.url)

        vm.cambiarModoLocal(false)
        assertFalse(vm.modoLocal.value)
        assertNull(vm.usuarioActivo.value)
        assertEquals("Modo servidor activado.", vm.servidorUi.value.resultado)
        assertEquals(ConfigServidor.URL_EMULADOR, vm.servidorVigente.value)

        vm.cambiarModoLocal(false)   // mismo modo: no hace nada
        vm.usarModoLocal()
        assertTrue(vm.modoLocal.value)
        assertEquals("", vm.servidorVigente.value)
        assertTrue(vm.servidorUi.value.resultado!!.startsWith("Modo local activado"))
    }

    @Test
    fun `restablecer datos locales informa el resultado`() {
        val vm = crear()
        vm.restablecerDatosLocales()
        assertEquals("Datos locales restablecidos a los de ejemplo.", vm.servidorUi.value.resultado)

        local.lanzar = IllegalStateException("x")
        vm.restablecerDatosLocales()
        assertEquals("No se pudieron restablecer los datos locales.", vm.servidorUi.value.resultado)
        assertTrue(vm.servidorUi.value.resultadoEsError)
    }

    // =====================================================================
    // Asistencia (RF-03, RF-04, RF-05)
    // =====================================================================

    private val todosPresentes = (1..6).associate { "E3A-$it" to EstadoAsistencia.PRESENTE }

    @Test
    fun `guardar asistencia sin sesion avisa`() {
        val vm = crear()
        vm.guardarAsistencia("C3A", "2026-10-02", todosPresentes) { }
        assertEquals(PoliticaAcceso.MENSAJE_SIN_SESION, vm.aviso.value?.texto)
        assertTrue(vm.aviso.value!!.esError)
    }

    @Test
    fun `docente guarda la asistencia de su curso`() {
        val vm = crear()
        vm.entrarDocenteMat()
        var termino = false
        vm.guardarAsistencia("C3A", "2026-10-02", todosPresentes) { termino = true }
        assertTrue(termino)
        assertEquals("Asistencia del 2026-10-02 guardada.", vm.aviso.value?.texto)
        assertFalse(vm.guardando.value)
        assertEquals(9, local._asistencias.value.size)
        assertEquals(89, vm.porcentajesAsistencia.value["C3A"])   // 8 de 9 presentes o atrasados
        vm.descartarAviso()
        assertNull(vm.aviso.value)
    }

    @Test
    fun `asistencia guardada se puede leer para corregirla`() = runBlocking {
        val vm = crear()
        vm.entrarDocenteMat()
        val guardada = vm.asistenciaGuardada("C3A", "2026-10-01")
        assertEquals(EstadoAsistencia.AUSENTE, guardada["E3A-2"])
        // Docente de Lenguaje (solo 4°A) no puede ver la asistencia de 3°A.
        vm.logout()
        vm.entrarComo("docente.len@libromp.cl", "docente123")
        assertTrue(vm.asistenciaGuardada("C3A", "2026-10-01").isEmpty())
    }

    @Test
    fun `asistencia rechaza perfil sin permiso fecha futura y lista ajena`() {
        val vm = crear()
        vm.entrarComo("utp@libromp.cl", "utp123")
        vm.guardarAsistencia("C3A", "2026-10-02", todosPresentes) { }
        assertTrue(vm.aviso.value!!.esError)
        vm.logout()

        vm.entrarComo("inspectoria@libromp.cl", "inspectoria123")
        vm.guardarAsistencia("NO-EXISTE", "2026-10-02", todosPresentes) { }
        assertEquals("El curso no existe.", vm.aviso.value?.texto)

        vm.guardarAsistencia("C3A", "2999-01-01", todosPresentes) { }
        assertEquals("La fecha no puede ser futura", vm.aviso.value?.texto)
        assertEquals("La fecha no puede ser futura", vm.validarFechaAsistencia("2999-01-01"))

        vm.guardarAsistencia("C3A", "2026-10-02", mapOf("E4A-1" to EstadoAsistencia.PRESENTE)) { }
        assertEquals(MENSAJE_LISTA_ASISTENCIA, vm.aviso.value?.texto)
        assertFalse(local.llamadas.contains("guardarAsistencia"))
    }

    @Test
    fun `escritura rechazada por el servidor muestra su mensaje`() {
        val vm = crear(modoLocal = false)
        vm.entrarDocenteMat()
        remoto.resultadoEscritura = ApiResult.Error("Ya existe", 409)
        vm.guardarAsistencia("C3A", "2026-10-02", todosPresentes) { }
        assertEquals("Ya existe", vm.aviso.value?.texto)
        assertTrue(vm.aviso.value!!.esError)
    }

    @Test
    fun `escritura sin red actualiza el banner`() {
        val vm = crear(modoLocal = false)
        vm.entrarDocenteMat()
        remoto.resultadoEscritura = ApiResult.SinConexion("Sin red. No se guardó nada.")
        vm.guardarAsistencia("C3A", "2026-10-02", todosPresentes) { }
        assertEquals("Sin red. No se guardó nada.", vm.aviso.value?.texto)
        assertEquals(EstadoSincronizacion.SinConexion("Sin red. No se guardó nada."), vm.estadoSync.value)
    }

    @Test
    fun `escritura con sesion vencida vuelve al login`() {
        val vm = crear(modoLocal = false)
        vm.entrarDocenteMat()
        remoto.resultadoEscritura = ApiResult.Error("vencida", 401)
        vm.guardarAsistencia("C3A", "2026-10-02", todosPresentes) { }
        assertNull(vm.usuarioActivo.value)
        assertEquals(MENSAJE_SESION_EXPIRADA, vm.login.value.errores.general)
    }

    @Test
    fun `escritura que lanza una excepcion avisa sin cerrar la app`() {
        val vm = crear()
        vm.entrarDocenteMat()
        local.lanzar = IllegalStateException("Room")
        vm.guardarAsistencia("C3A", "2026-10-02", todosPresentes) { }
        assertEquals("No se pudo guardar. Intenta nuevamente.", vm.aviso.value?.texto)
        assertFalse(vm.guardando.value)
    }

    // =====================================================================
    // Clases con OA y cobertura (RF-06, RF-07)
    // =====================================================================

    @Test
    fun `docente registra una clase con sus OA`() {
        val vm = crear()
        vm.entrarDocenteMat()
        val errores = vm.guardarSesion("C3A", "MAT", "2026-10-02", " Bloque 2 ", listOf("OA-MAT-2"), "Lectura de números") { }
        assertFalse(errores.hayErrores)
        assertEquals("Clase del 2026-10-02 registrada.", vm.aviso.value?.texto)
        assertEquals(2, vm.sesionesDe("C3A", "MAT").size)
        assertEquals(setOf("OA-MAT-1", "OA-MAT-2"), vm.oasTrabajados("C3A", "MAT"))
        assertEquals("2026-10-02", vm.ultimaFechaOa("C3A", "MAT")["OA-MAT-2"])
        assertEquals("Bloque 2", local._sesiones.value.last().bloque)
    }

    @Test
    fun `registrar clase valida campos duplicados y cargas`() {
        val vm = crear()
        assertFalse(vm.guardarSesion("C3A", "MAT", "2026-10-02", "B", listOf("OA-MAT-1"), "x") { }.hayErrores)
        assertEquals(PoliticaAcceso.MENSAJE_SIN_SESION, vm.aviso.value?.texto)

        vm.entrarDocenteMat()
        val vacios = vm.guardarSesion("C3A", "MAT", "", "", emptyList(), "") { }
        assertTrue(vacios.hayErrores)
        assertNotNull(vacios.fecha)
        assertNotNull(vacios.objetivos)

        val repetida = vm.guardarSesion("C3A", "MAT", "2026-10-01", "Bloque 1", listOf("OA-MAT-1"), "Repaso") { }
        assertTrue(repetida.hayErrores)

        vm.guardarSesion("C4A", "LEN", "2026-10-02", "Bloque 1", listOf("OA-LEN-1"), "Lectura") { }
        assertEquals(PoliticaAcceso.MENSAJE_SIN_CARGA, vm.aviso.value?.texto)
        assertFalse(local.llamadas.contains("guardarSesion"))
    }

    // =====================================================================
    // Calificaciones (RF-08, RF-09): crear, leer, actualizar y eliminar
    // =====================================================================

    @Test
    fun `crear evaluacion y ponerle notas`() {
        val vm = crear()
        vm.entrarDocenteMat()
        val errores = vm.crearEvaluacion("C3A", "MAT", " Control 2 ", "2026-10-05") { }
        assertFalse(errores.hayErrores)
        assertTrue(vm.aviso.value!!.texto.startsWith("Evaluación \"Control 2\" creada"))
        val nueva = vm.evaluacionesDe("C3A", "MAT").first { it.nombreInstrumento == "Control 2" }

        vm.guardarCalificaciones(nueva.id, mapOf("E3A-1" to "5,8", "E3A-2" to "7.0", "E3A-3" to "")) { }
        assertEquals("Notas guardadas correctamente.", vm.aviso.value?.texto)
        assertEquals(setOf(5.8, 7.0), vm.calificacionesDe(nueva.id).map { it.nota }.toSet())
    }

    @Test
    fun `actualizar notas elimina la que se dejo en blanco`() {
        val vm = crear()
        vm.entrarDocenteMat()
        vm.guardarCalificaciones("EV1", mapOf("E3A-1" to "6,5", "E3A-2" to "")) { }
        val notas = vm.calificacionesDe("EV1")
        assertEquals(1, notas.size)
        assertEquals(6.5, notas.first().nota, 0.0)
    }

    @Test
    fun `notas invalidas o vacias no se guardan`() {
        val vm = crear()
        vm.guardarCalificaciones("EV1", mapOf("E3A-1" to "5,0")) { }
        assertEquals(PoliticaAcceso.MENSAJE_SIN_SESION, vm.aviso.value?.texto)

        vm.entrarDocenteMat()
        vm.guardarCalificaciones("NO-EXISTE", mapOf("E3A-1" to "5,0")) { }
        assertEquals(MENSAJE_EVALUACION_INEXISTENTE, vm.aviso.value?.texto)

        vm.guardarCalificaciones("EV1", mapOf("E3A-1" to "9,0")) { }
        assertTrue(vm.aviso.value!!.esError)

        vm.crearEvaluacion("C3A", "MAT", "Sin notas", "2026-10-05") { }
        val vacia = vm.evaluacionesDe("C3A", "MAT").first { it.nombreInstrumento == "Sin notas" }
        vm.guardarCalificaciones(vacia.id, mapOf("E3A-1" to "")) { }
        assertEquals("Escribe al menos una nota.", vm.aviso.value?.texto)

        assertEquals("La nota debe estar entre 1,0 y 7,0", vm.validarNota("0,5"))
        assertNull(vm.validarNota("6,0"))
        assertFalse(local.llamadas.contains("guardarCalificaciones"))
    }

    @Test
    fun `crear evaluacion duplicada o sin permiso no se guarda`() {
        val vm = crear()
        assertFalse(vm.crearEvaluacion("C3A", "MAT", "X", "2026-10-05") { }.hayErrores)
        vm.entrarDocenteMat()
        val duplicada = vm.crearEvaluacion("C3A", "MAT", "Prueba unidad 1 (ejemplo)", "2026-09-25") { }
        assertTrue(duplicada.hayErrores)
        vm.crearEvaluacion("C4A", "LEN", "Otra", "2026-10-05") { }
        assertEquals(PoliticaAcceso.MENSAJE_SIN_CARGA, vm.aviso.value?.texto)
        assertFalse(local.llamadas.contains("crearEvaluacion"))
    }

    @Test
    fun `eliminar evaluacion borra tambien sus notas`() {
        val vm = crear()
        vm.eliminarEvaluacion("EV1") { }
        assertEquals(PoliticaAcceso.MENSAJE_SIN_SESION, vm.aviso.value?.texto)

        vm.entrarDocenteMat()
        vm.eliminarEvaluacion("NO-EXISTE") { }
        assertEquals(MENSAJE_EVALUACION_INEXISTENTE, vm.aviso.value?.texto)

        var termino = false
        vm.eliminarEvaluacion("EV1") { termino = true }
        assertTrue(termino)
        assertEquals("Evaluación eliminada.", vm.aviso.value?.texto)
        assertTrue(vm.evaluacionesDe("C3A", "MAT").isEmpty())
        assertTrue(vm.calificacionesDe("EV1").isEmpty())
    }

    @Test
    fun `UTP ve los desfases de notas`() {
        val vm = crear()
        vm.entrarComo("utp@libromp.cl", "utp123")
        assertTrue("EV1 tiene notas faltantes y hay cargas sin evaluaciones", vm.desfases.value.isNotEmpty())
        assertTrue(vm.misCargas.value.isEmpty())
    }

    // =====================================================================
    // Hoja de vida (RF-10, RF-11)
    // =====================================================================

    @Test
    fun `docente registra una anotacion firmada`() {
        val vm = crear()
        vm.entrarDocenteMat()
        var termino = false
        vm.registrarAnotacion("E3A-4", TipoAnotacion.OBSERVACION, "  Trabaja concentrado en clase.  ", { termino = true })
        assertTrue(termino)
        assertEquals("Anotación registrada y firmada.", vm.aviso.value?.texto)
        val nueva = vm.anotacionesDe("E3A-4").single()
        assertEquals("Trabaja concentrado en clase.", nueva.descripcion)
        assertEquals("Docente Matemática (demo)", nueva.firmadoPor)
        assertEquals(1, vm.anotacionesPorTipo(TipoAnotacion.OBSERVACION).size)
        assertEquals(3, vm.anotacionesPorTipo(null).size)
    }

    @Test
    fun `anotacion valida estudiante permiso y descripcion`() {
        val vm = crear()
        vm.registrarAnotacion("E3A-1", TipoAnotacion.POSITIVA, "Descripción válida.") { }
        assertEquals(PoliticaAcceso.MENSAJE_SIN_SESION, vm.aviso.value?.texto)

        vm.entrarComo("docente.len@libromp.cl", "docente123")
        vm.registrarAnotacion("NO-EXISTE", TipoAnotacion.POSITIVA, "Descripción válida.") { }
        assertEquals("El estudiante no existe.", vm.aviso.value?.texto)

        vm.registrarAnotacion("E3A-1", TipoAnotacion.POSITIVA, "Descripción válida.") { }
        assertTrue(vm.aviso.value!!.esError)   // 3°A no es curso de la docente de Lenguaje

        vm.registrarAnotacion("E4A-1", TipoAnotacion.POSITIVA, "corta") { }
        assertEquals("Revisa la descripción de la anotación.", vm.aviso.value?.texto)

        assertTrue(vm.validarNuevaAnotacion(null, null, "").hayErrores)
        assertFalse(local.llamadas.contains("registrarAnotacion"))
    }

    // =====================================================================
    // Paneles: Inspectoría, Dirección y selección compartida (RF-05, RF-11, RF-12, RF-13)
    // =====================================================================

    @Test
    fun `paneles de inspectoria y direccion calculan sus metricas`() {
        val vm = crear()
        vm.entrarComo("direccion@libromp.cl", "direccion123")
        assertEquals(67, vm.porcentajesAsistencia.value["C3A"])
        assertEquals(2, vm.resumenCursos.value.size)
        assertEquals(2, vm.auditoria.value.size)
        assertTrue(vm.alertasInasistencia.value.isEmpty())   // nadie tiene 3 ausencias
        assertTrue(vm.alertasAnotaciones.value.isEmpty())    // nadie tiene 2 negativas

        // RN-07: con una segunda anotación negativa aparece la alerta.
        local._anotaciones.value = local._anotaciones.value +
            local._anotaciones.value.last().copy(id = "AN3", fechaHora = "2026-10-02 10:00:00")
        assertEquals(2, vm.alertasAnotaciones.value.size)
    }

    @Test
    fun `la seleccion de curso y asignatura se comparte entre pantallas`() {
        val vm = crear()
        vm.seleccionarCurso("C3A", "MAT")
        assertEquals("C3A", vm.cursoSeleccionadoId.value)
        assertEquals("MAT", vm.asignaturaSeleccionadaId.value)
        assertEquals("3° Básico A", vm.cursoPorId("C3A")?.nombre)
        assertEquals("Matemática", vm.asignaturaPorId("MAT")?.nombre)
        assertEquals("Estudiante 3A-01", vm.estudiantePorId("E3A-1")?.nombreFicticio)
        assertEquals(6, vm.estudiantesDelCurso("C3A").size)
        assertEquals(3, vm.objetivosDe("MAT").size)
        assertEquals(6, vm.objetivos.value.size)
        assertEquals(3, vm.asignaturas.value.size)
        assertEquals(12, vm.estudiantes.value.size)
        assertNull(vm.cursoPorId(null))
    }
}
