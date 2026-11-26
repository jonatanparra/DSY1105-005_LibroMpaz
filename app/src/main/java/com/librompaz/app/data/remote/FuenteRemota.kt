package com.librompaz.app.data.remote

import com.librompaz.app.data.local.InstantaneaServidor
import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Perfil
import com.librompaz.app.model.RegistroAsistencia
import com.librompaz.app.model.TipoAnotacion

/**
 * FUENTE DE DATOS REMOTA: la única clase que conoce a [ApiService]. Cada función hace UNA operación
 * contra la API, la envuelve con [llamarApi] (nunca lanza excepciones) y devuelve [ApiResult] con
 * entidades de la app ya mapeadas (Mapeadores.kt), no con DTO. No decide qué hacer con el resultado
 * (guardar en Room, avisar al usuario): eso es trabajo del repositorio (LibroMpazApiRepository).
 *
 * [apiProvider] entrega el servicio de la URL configurada en ese momento: la URL puede cambiar sin
 * recompilar, por eso no se guarda un único ApiService.
 *
 * Solo se usa en modo servidor.
 */
class FuenteRemota(private val apiProvider: () -> ApiService) {

    // ---------- Sesión y lecturas ----------

    /** POST /auth/login: el servidor devuelve el token y el usuario (sin clave). */
    suspend fun iniciarSesion(correo: String, clave: String): ApiResult<LoginResponse> =
        llamarApi { apiProvider().login(LoginRequest(correo, clave)) }

    /** POST /auth/logout: aquí el encabezado va a mano (el interceptor no lo duplica). */
    suspend fun cerrarSesion(token: String): ApiResult<OkDto> =
        llamarApi { apiProvider().logout("Bearer $token") }

    /**
     * Descarga todo lo que [perfil] puede leer (RF-02, AlcanceLectura). Si CUALQUIER colección falla se
     * devuelve ese fallo: nunca una instantánea parcial, que dejaría la copia local a medias.
     */
    suspend fun descargarTodo(perfil: Perfil): ApiResult<InstantaneaServidor> {
        val api = llamarApi { apiProvider() }.obtenerOSalir { return it }
        fun puede(coleccion: Coleccion) = AlcanceLectura.puedeLeer(perfil, coleccion)

        val cursos = llamarApi { api.cursos() }.obtenerOSalir { return it }
        val asignaturas = llamarApi { api.asignaturas() }.obtenerOSalir { return it }
        val objetivos = llamarApi { api.objetivos(null) }.obtenerOSalir { return it }

        val estudiantes =
            if (puede(Coleccion.ESTUDIANTES)) llamarApi { api.estudiantes(null) }.obtenerOSalir { return it } else emptyList()
        val cargas =
            if (puede(Coleccion.CARGAS)) llamarApi { api.cargas(null) }.obtenerOSalir { return it } else emptyList()
        val asistencias =
            if (puede(Coleccion.ASISTENCIAS)) llamarApi { api.asistencias(null, null) }.obtenerOSalir { return it } else emptyList()
        val sesiones =
            if (puede(Coleccion.SESIONES)) llamarApi { api.sesiones(null, null) }.obtenerOSalir { return it } else emptyList()
        val evaluaciones =
            if (puede(Coleccion.EVALUACIONES)) llamarApi { api.evaluaciones(null, null) }.obtenerOSalir { return it } else emptyList()
        val calificaciones =
            if (puede(Coleccion.CALIFICACIONES)) llamarApi { api.calificaciones(null) }.obtenerOSalir { return it } else emptyList()
        val anotaciones =
            if (puede(Coleccion.ANOTACIONES)) llamarApi { api.anotaciones(null, null) }.obtenerOSalir { return it } else emptyList()
        val auditoria =
            if (puede(Coleccion.AUDITORIA)) llamarApi { api.auditoria(null, null, null) }.obtenerOSalir { return it } else emptyList()

        return ApiResult.Exito(
            InstantaneaServidor(
                cursos = cursos.map { it.aEntidad() },
                asignaturas = asignaturas.map { it.aEntidad() },
                estudiantes = estudiantes.map { it.aEntidad() },
                objetivos = objetivos.map { it.aEntidad() },
                cargas = cargas.map { it.aEntidad() },
                asistencias = asistencias.mapNotNull { it.aEntidad() },
                sesiones = sesiones.map { it.aEntidad() },
                evaluaciones = evaluaciones.map { it.aEntidad() },
                calificaciones = calificaciones.map { it.aEntidad() },
                anotaciones = anotaciones.mapNotNull { it.aEntidad() },
                auditoria = auditoria.mapNotNull { it.aEntidad() }
            )
        )
    }

    /** GET /asistencias?cursoId=&fecha=; una fila con estado desconocido se descarta. */
    suspend fun asistenciaDe(cursoId: String, fecha: String): ApiResult<List<RegistroAsistencia>> =
        llamarApi { apiProvider().asistencias(cursoId, fecha) }.mapear { lista -> lista.mapNotNull { it.aEntidad() } }

    // ---------- Escrituras ----------
    // Todas devuelven ApiResult<Unit>: lo que importa es si el servidor las aceptó. El servidor firma, pone la
    // hora y audita (RN-02, RNF-04): la app NO envía firma, hora ni auditoría.

    /** PUT /cursos/{cursoId}/asistencia/{fecha} con {"registros":[{"estudianteId","estado"}]}. */
    suspend fun guardarAsistencia(cursoId: String, fecha: String, estados: Map<String, EstadoAsistencia>): ApiResult<Unit> =
        llamarApi { apiProvider().guardarAsistencia(cursoId, fecha, GuardarAsistenciaRequest(estados.aRegistrosDto())) }
            .mapear { }

    /** POST /sesiones. Un 409 (mismo curso, asignatura, fecha y bloque) llega como Error con el mensaje del servidor. */
    suspend fun crearSesion(
        cursoId: String,
        asignaturaId: String,
        fecha: String,
        bloque: String,
        oaIds: List<String>,
        contenido: String
    ): ApiResult<Unit> =
        llamarApi { apiProvider().crearSesion(CrearSesionRequest(cursoId, asignaturaId, fecha, bloque, oaIds, contenido)) }
            .mapear { }

    /** POST /evaluaciones. Un 422 llega como Error con el "campo" que indica el servidor. */
    suspend fun crearEvaluacion(cursoId: String, asignaturaId: String, nombreInstrumento: String, fecha: String): ApiResult<Unit> =
        llamarApi { apiProvider().crearEvaluacion(CrearEvaluacionRequest(cursoId, asignaturaId, nombreInstrumento, fecha)) }
            .mapear { }

    /** DELETE /evaluaciones/{id}: el servidor borra también sus notas. */
    suspend fun eliminarEvaluacion(evaluacionId: String): ApiResult<Unit> =
        llamarApi { apiProvider().eliminarEvaluacion(evaluacionId) }.mapear { }

    /** PUT /evaluaciones/{id}/calificaciones: la nota viaja como número y los estudiantes sin nota en "sinNota". */
    suspend fun guardarCalificaciones(evaluacionId: String, notas: Map<String, Double>, sinNota: List<String>): ApiResult<Unit> =
        llamarApi { apiProvider().guardarCalificaciones(evaluacionId, armarNotasDto(notas, sinNota)) }.mapear { }

    /** POST /anotaciones. No existe función para editar ni borrar anotaciones (RN-06). */
    suspend fun crearAnotacion(estudianteId: String, tipo: TipoAnotacion, descripcion: String): ApiResult<Unit> =
        llamarApi { apiProvider().crearAnotacion(CrearAnotacionRequest(estudianteId, tipo.name, descripcion)) }.mapear { }
}
