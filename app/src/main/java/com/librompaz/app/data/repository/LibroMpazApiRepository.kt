package com.librompaz.app.data.repository

import com.librompaz.app.data.local.CacheLocal
import com.librompaz.app.data.remote.ApiResult
import com.librompaz.app.data.remote.MENSAJE_NO_SE_GUARDO
import com.librompaz.app.data.remote.aEntidad
import com.librompaz.app.data.remote.obtenerOSalir
import com.librompaz.app.data.remote.FuenteRemota
import com.librompaz.app.data.remote.TokenSesion
import com.librompaz.app.domain.ClaveSegura
import com.librompaz.app.model.CargaDocente
import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Evaluacion
import com.librompaz.app.model.RegistroAsistencia
import com.librompaz.app.model.TipoAnotacion
import com.librompaz.app.model.Usuario
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * REPOSITORY CON API (modo servidor).
 *
 *  - La API (servidor local del aula) es la FUENTE DE VERDAD. Room es la caché y el respaldo sin conexión.
 *  - Lectura: API -> reemplaza la copia local en Room ([sincronizar]) -> la interfaz observa los Flow de Room.
 *  - Escritura: API primero; si el servidor la acepta, se vuelve a leer y se actualiza Room. Si no hay red,
 *    NO se guarda nada y se avisa con un mensaje claro: no hay cola de pendientes porque cada registro debe
 *    llevar la firma, la hora y la auditoría que pone el servidor (RN-02, RNF-04).
 *  - Las reglas de negocio las valida primero el ViewModel y luego el servidor; los mensajes del servidor
 *    llegan tal cual al usuario.
 *
 * [cache] es la copia local (Room en la app; una versión en memoria en las pruebas). [remota] habla con la
 * API. [sesion] guarda el token en memoria.
 */
class LibroMpazApiRepository(
    private val cache: CacheLocal,
    private val remota: FuenteRemota,
    private val sesion: TokenSesion
) : LibroMpazDatos {

    // ---------- Lecturas observables: salen de la copia local (ya resueltas) ----------

    override val cursos get() = cache.cursos
    override val asignaturas get() = cache.asignaturas
    override val estudiantes get() = cache.estudiantes
    override val objetivos get() = cache.objetivos
    override val cargas get() = cache.cargas
    override val asistencias get() = cache.asistencias
    override val sesiones get() = cache.sesiones
    override val evaluaciones get() = cache.evaluaciones
    override val calificaciones get() = cache.calificaciones
    override val anotaciones get() = cache.anotaciones
    override val auditoria get() = cache.auditoria

    /** RBAC (RF-01): SOLO las cargas del docente indicado. */
    override fun cargasDe(docenteId: String): Flow<List<CargaDocente>> = cache.cargasDe(docenteId)

    override suspend fun poblarSiVacia() = cache.poblarSiVacia()

    // ---------- Sesión (ya resuelto) ----------

    override fun retirarToken(): String? {
        val token = sesion.token
        sesion.token = null
        return token
    }

    /** Cierra la sesión en el servidor (mejor esfuerzo: si no hay red, el token vence solo). */
    override suspend fun cerrarSesionRemota(token: String?) {
        if (token.isNullOrEmpty()) return
        remota.cerrarSesion(token)
    }

    // ---------- Ingreso, sincronización y lecturas puntuales ----------

    /**
     * RF-01, RN-01 y RNF-08: ingresa contra POST /auth/login.
     *  - Exito: guarda el token en memoria y el usuario en la caché con el HASH de la clave (nunca la clave).
     *  - Error: el servidor respondió (por ejemplo 401): se muestra su mensaje, sin revelar si el correo existe.
     *  - SinConexion: solo entra quien ya ingresó antes en este equipo con la misma clave.
     */
    override suspend fun ingresar(correo: String, clave: String): ResultadoLogin =
        when (val r = remota.iniciarSesion(correo, clave)) {
            is ApiResult.Exito -> {
                val usuario = r.dato.usuario.aEntidad(ClaveSegura.hash(clave))
                if (usuario == null) {
                    ResultadoLogin.Rechazado(MENSAJE_CREDENCIALES)
                } else {
                    sesion.token = r.dato.token
                    cache.guardarUsuario(usuario)
                    ResultadoLogin.Aceptado(usuario)
                }
            }
            is ApiResult.Error -> ResultadoLogin.Rechazado(r.mensaje)
            is ApiResult.SinConexion -> {
                val guardado = cache.buscarUsuario(correo)
                when {
                    guardado == null -> ResultadoLogin.NoDisponible(r.mensaje)
                    ClaveSegura.coincide(clave, guardado.claveHash) ->
                        ResultadoLogin.SinConexion(guardado, "${r.mensaje} $AVISO_DATOS_SINCRONIZADOS")
                    else -> ResultadoLogin.Rechazado(MENSAJE_CREDENCIALES)
                }
            }
        }

    /**
     * API -> Room: la API es la fuente de verdad. Si la API falla, la copia local queda como estaba; si
     * falla Room, se avisa con un mensaje claro. La copia se reemplaza una sola vez, de forma atómica.
     */
    override suspend fun sincronizar(usuario: Usuario): ApiResult<Unit> {
        val datos = remota.descargarTodo(usuario.perfil).obtenerOSalir { return it }
        return try {
            cache.reemplazar(datos)
            ApiResult.Exito(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Error(MENSAJE_FALLO_CACHE)
        }
    }

    /**
     * Escritura "API primero, luego Room". Nunca se escribe en Room directamente: si el servidor acepta se
     * vuelve a leer todo (si esa lectura falla, el guardado igual cuenta como hecho); si rechaza se devuelve su
     * mensaje; sin red no se guarda nada y se avisa.
     */
    private suspend fun <T> tras(escritura: ApiResult<T>, usuario: Usuario): ApiResult<Unit> =
        when (escritura) {
            is ApiResult.Exito -> {
                sincronizar(usuario)
                ApiResult.Exito(Unit)
            }
            is ApiResult.Error -> escritura
            is ApiResult.SinConexion -> ApiResult.SinConexion(escritura.mensaje + MENSAJE_NO_SE_GUARDO)
        }

    /** Asistencia de un día desde la API; si falla, la última copia conocida (la pantalla sigue funcionando sin red). */
    override suspend fun asistenciaDe(cursoId: String, fecha: String): List<RegistroAsistencia> =
        when (val r = remota.asistenciaDe(cursoId, fecha)) {
            is ApiResult.Exito -> r.dato
            else -> cache.asistenciaDe(cursoId, fecha)
        }

    // ---------- Escrituras: FuenteRemota envía a la API y tras() sincroniza si el servidor acepta ----------

    override suspend fun guardarAsistencia(
        usuario: Usuario,
        cursoId: String,
        fecha: String,
        estados: Map<String, EstadoAsistencia>,
        detalle: String
    ): ApiResult<Unit> = tras(remota.guardarAsistencia(cursoId, fecha, estados), usuario)

    override suspend fun guardarSesion(
        usuario: Usuario,
        cursoId: String,
        asignaturaId: String,
        fecha: String,
        bloque: String,
        oaIds: List<String>,
        contenido: String,
        detalle: String
    ): ApiResult<Unit> = tras(remota.crearSesion(cursoId, asignaturaId, fecha, bloque, oaIds, contenido), usuario)

    override suspend fun crearEvaluacion(
        usuario: Usuario,
        cursoId: String,
        asignaturaId: String,
        nombreInstrumento: String,
        fecha: String,
        detalle: String
    ): ApiResult<Unit> = tras(remota.crearEvaluacion(cursoId, asignaturaId, nombreInstrumento, fecha), usuario)

    override suspend fun eliminarEvaluacion(usuario: Usuario, evaluacion: Evaluacion, detalle: String): ApiResult<Unit> =
        tras(remota.eliminarEvaluacion(evaluacion.id), usuario)

    override suspend fun guardarCalificaciones(
        usuario: Usuario,
        evaluacionId: String,
        notas: Map<String, Double>,
        sinNota: List<String>,
        detalle: String
    ): ApiResult<Unit> = tras(remota.guardarCalificaciones(evaluacionId, notas, sinNota), usuario)

    override suspend fun registrarAnotacion(
        usuario: Usuario,
        estudianteId: String,
        tipo: TipoAnotacion,
        descripcion: String,
        detalle: String
    ): ApiResult<Unit> = tras(remota.crearAnotacion(estudianteId, tipo, descripcion), usuario)
}

/** Se agrega al mensaje de "sin conexión" cuando se ingresa con las credenciales ya usadas en el equipo. */
const val AVISO_DATOS_SINCRONIZADOS = "Trabajas con los datos de la última sincronización."

/** Room no pudo reemplazar la copia local. */
const val MENSAJE_FALLO_CACHE = "No se pudo actualizar la copia local de los datos."
