package com.librompaz.app.testing

import com.librompaz.app.data.MockData
import com.librompaz.app.data.remote.AlmacenServidor
import com.librompaz.app.data.remote.ApiResult
import com.librompaz.app.data.remote.ConfigServidor
import com.librompaz.app.data.repository.LibroMpazDatos
import com.librompaz.app.data.repository.ResultadoLogin
import com.librompaz.app.data.repository.verificarCredenciales
import com.librompaz.app.domain.construirRegistrosAsistencia
import com.librompaz.app.domain.idCalificacion
import com.librompaz.app.model.Anotacion
import com.librompaz.app.model.Calificacion
import com.librompaz.app.model.Curso
import com.librompaz.app.model.CargaDocente
import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Evaluacion
import com.librompaz.app.model.RegistroAsistencia
import com.librompaz.app.model.SesionClase
import com.librompaz.app.model.TipoAnotacion
import com.librompaz.app.model.Usuario
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * [LibroMpazDatos] en memoria con los datos de MockData, para probar el ViewModel sin Room ni red.
 * Se comporta como el repositorio local (las escrituras cambian los Flow), anota cada operación en
 * [llamadas] y permite forzar el resultado de las escrituras ([resultadoEscritura]), el del ingreso
 * ([resultadoIngreso]) y el de la sincronización ([resultadoSincronizar]), o hacer que fallen ([lanzar]).
 */
class RepositorioEnMemoria : LibroMpazDatos {

    val llamadas = mutableListOf<String>()
    var resultadoEscritura: ApiResult<Unit> = ApiResult.Exito(Unit)
    var resultadoIngreso: ResultadoLogin? = null
    var resultadoSincronizar: ApiResult<Unit> = ApiResult.Exito(Unit)
    var lanzar: Exception? = null
    var token: String? = null

    val _cursos = MutableStateFlow(MockData.cursos)
    val _asignaturas = MutableStateFlow(MockData.asignaturas)
    val _estudiantes = MutableStateFlow(MockData.estudiantes)
    val _objetivos = MutableStateFlow(MockData.objetivos)
    val _cargas = MutableStateFlow(MockData.cargas)
    val _asistencias = MutableStateFlow(MockData.asistencias)
    val _sesiones = MutableStateFlow(MockData.sesiones)
    val _evaluaciones = MutableStateFlow(MockData.evaluaciones)
    val _calificaciones = MutableStateFlow(MockData.calificaciones)
    val _anotaciones = MutableStateFlow(MockData.anotaciones)
    val _auditoria = MutableStateFlow(MockData.auditoria)

    /** true: la lectura de cursos lanza una excepción, como Room con una base de esquema incompatible. */
    var fallarLecturas = false

    override val cursos: Flow<List<Curso>>
        get() = if (fallarLecturas) flow { throw IllegalStateException("Room cannot verify the data integrity") } else _cursos
    override val asignaturas = _asignaturas
    override val estudiantes = _estudiantes
    override val objetivos = _objetivos
    override val cargas = _cargas
    override val asistencias = _asistencias
    override val sesiones = _sesiones
    override val evaluaciones = _evaluaciones
    override val calificaciones = _calificaciones
    override val anotaciones = _anotaciones
    override val auditoria = _auditoria

    override fun cargasDe(docenteId: String): Flow<List<CargaDocente>> =
        _cargas.map { lista -> lista.filter { it.docenteId == docenteId } }

    private fun anotar(operacion: String) {
        llamadas += operacion
        lanzar?.let { throw it }
    }

    private fun escribir(operacion: String, cambio: () -> Unit): ApiResult<Unit> {
        anotar(operacion)
        if (resultadoEscritura is ApiResult.Exito) cambio()
        return resultadoEscritura
    }

    override suspend fun poblarSiVacia() = anotar("poblarSiVacia")

    override suspend fun ingresar(correo: String, clave: String): ResultadoLogin {
        anotar("ingresar")
        return resultadoIngreso ?: verificarCredenciales(MockData.usuarios.firstOrNull { it.usuario == correo }, clave)
    }

    override fun retirarToken(): String? {
        llamadas += "retirarToken"
        return token.also { token = null }
    }

    override suspend fun cerrarSesionRemota(token: String?) = anotar("cerrarSesionRemota:$token")

    override suspend fun sincronizar(usuario: Usuario): ApiResult<Unit> {
        anotar("sincronizar")
        return resultadoSincronizar
    }

    override suspend fun asistenciaDe(cursoId: String, fecha: String): List<RegistroAsistencia> {
        anotar("asistenciaDe")
        return _asistencias.value.filter { it.cursoId == cursoId && it.fecha == fecha }
    }

    override suspend fun guardarAsistencia(
        usuario: Usuario,
        cursoId: String,
        fecha: String,
        estados: Map<String, EstadoAsistencia>,
        detalle: String
    ): ApiResult<Unit> = escribir("guardarAsistencia") {
        val nuevos = construirRegistrosAsistencia(cursoId, fecha, estados, usuario.nombre, "2026-11-25 10:00:00")
        _asistencias.value = _asistencias.value.filterNot { r -> nuevos.any { it.id == r.id } } + nuevos
    }

    override suspend fun guardarSesion(
        usuario: Usuario,
        cursoId: String,
        asignaturaId: String,
        fecha: String,
        bloque: String,
        oaIds: List<String>,
        contenido: String,
        detalle: String
    ): ApiResult<Unit> = escribir("guardarSesion") {
        _sesiones.value = _sesiones.value +
            SesionClase("S${_sesiones.value.size + 1}", cursoId, asignaturaId, fecha, bloque, oaIds, contenido, usuario.nombre, "x")
    }

    override suspend fun crearEvaluacion(
        usuario: Usuario,
        cursoId: String,
        asignaturaId: String,
        nombreInstrumento: String,
        fecha: String,
        detalle: String
    ): ApiResult<Unit> = escribir("crearEvaluacion") {
        _evaluaciones.value = _evaluaciones.value +
            Evaluacion("EV${_evaluaciones.value.size + 1}", cursoId, asignaturaId, nombreInstrumento, fecha)
    }

    override suspend fun eliminarEvaluacion(usuario: Usuario, evaluacion: Evaluacion, detalle: String): ApiResult<Unit> =
        escribir("eliminarEvaluacion") {
            _evaluaciones.value = _evaluaciones.value.filterNot { it.id == evaluacion.id }
            _calificaciones.value = _calificaciones.value.filterNot { it.evaluacionId == evaluacion.id }
        }

    override suspend fun guardarCalificaciones(
        usuario: Usuario,
        evaluacionId: String,
        notas: Map<String, Double>,
        sinNota: List<String>,
        detalle: String
    ): ApiResult<Unit> = escribir("guardarCalificaciones") {
        val otras = _calificaciones.value.filterNot { it.evaluacionId == evaluacionId && (it.estudianteId in notas || it.estudianteId in sinNota) }
        _calificaciones.value = otras + notas.map { (est, nota) ->
            Calificacion(idCalificacion(evaluacionId, est), evaluacionId, est, nota, usuario.nombre)
        }
    }

    override suspend fun registrarAnotacion(
        usuario: Usuario,
        estudianteId: String,
        tipo: TipoAnotacion,
        descripcion: String,
        detalle: String
    ): ApiResult<Unit> = escribir("registrarAnotacion") {
        _anotaciones.value = _anotaciones.value + Anotacion("AN-nueva", estudianteId, tipo, descripcion, "x", usuario.nombre)
    }

    override suspend fun restablecerDatosLocales() = anotar("restablecerDatosLocales")
}

/** [AlmacenServidor] en memoria (hace de SharedPreferences en las pruebas). */
class AlmacenServidorFalso(var guardada: String? = null) : AlmacenServidor {
    override fun urlActual(): String = guardada ?: ConfigServidor.URL_EMULADOR
    override fun guardar(urlValida: String) {
        guardada = urlValida
    }

    override fun restablecer() {
        guardada = null
    }
}
