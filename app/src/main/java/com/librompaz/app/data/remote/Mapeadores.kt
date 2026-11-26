package com.librompaz.app.data.remote

import com.librompaz.app.model.Anotacion
import com.librompaz.app.model.Asignatura
import com.librompaz.app.model.Calificacion
import com.librompaz.app.model.CargaDocente
import com.librompaz.app.model.Curso
import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Estudiante
import com.librompaz.app.model.Evaluacion
import com.librompaz.app.model.ObjetivoAprendizaje
import com.librompaz.app.model.Perfil
import com.librompaz.app.model.RegistroAsistencia
import com.librompaz.app.model.RegistroAuditoria
import com.librompaz.app.model.SesionClase
import com.librompaz.app.model.TipoAnotacion
import com.librompaz.app.model.Usuario

// =====================================================================================
// Mapeadores DTO <-> entidad (modelo de la app). Los enums viajan por su nombre ("PRESENTE",
// "DOCENTE"...). Si el servidor enviara un valor que la app no conoce, esa fila se descarta en vez
// de cerrar la app: los mapeadores de enums devuelven null y las listas se convierten con mapNotNull.
//
// Cada par se puede probar con una ida y vuelta: entidad.aDto().aEntidad() == entidad.
// =====================================================================================

/** Convierte el texto de un enum en su valor, o null si no existe (valor desconocido). */
private inline fun <reified E : Enum<E>> enumONull(nombre: String): E? =
    enumValues<E>().firstOrNull { it.name == nombre }

// ---------- Datos de referencia ----------

fun CursoDto.aEntidad() = Curso(id, nombre)
fun Curso.aDto() = CursoDto(id, nombre)

fun AsignaturaDto.aEntidad() = Asignatura(id, nombre)
fun Asignatura.aDto() = AsignaturaDto(id, nombre)


fun EstudianteDto.aEntidad() = Estudiante(id, nombreFicticio, cursoId)
fun Estudiante.aDto() = EstudianteDto(id, nombreFicticio, cursoId)

fun CargaDocenteDto.aEntidad() = CargaDocente(id, docenteId, cursoId, asignaturaId)
fun CargaDocente.aDto() = CargaDocenteDto(id, docenteId, cursoId, asignaturaId)

fun ObjetivoDto.aEntidad() = ObjetivoAprendizaje(id, asignaturaId, codigo, descripcion)
fun ObjetivoAprendizaje.aDto() = ObjetivoDto(id, asignaturaId, codigo, descripcion)

// ---------- Asistencia ----------

/** null si el estado no es uno de los cuatro conocidos: la fila se descarta. */
fun AsistenciaDto.aEntidad(): RegistroAsistencia? {
    val estadoConocido = enumONull<EstadoAsistencia>(estado) ?: return null
    return RegistroAsistencia(id, estudianteId, cursoId, fecha, estadoConocido, registradoPor, fechaHoraRegistro)
}

fun RegistroAsistencia.aDto() =
    AsistenciaDto(id, estudianteId, cursoId, fecha, estado.name, registradoPor, fechaHoraRegistro)

/** Estados del formulario de asistencia (estudiante -> estado) como cuerpo de la petición. */
fun Map<String, EstadoAsistencia>.aRegistrosDto(): List<RegistroEstadoDto> =
    map { (estudianteId, estado) -> RegistroEstadoDto(estudianteId, estado.name) }

// ---------- Clases con OA ----------

fun SesionDto.aEntidad() =
    SesionClase(id, cursoId, asignaturaId, fecha, bloque, oaIds, contenido, registradoPor, fechaHoraRegistro)

fun SesionClase.aDto() =
    SesionDto(id, cursoId, asignaturaId, fecha, bloque, oaIds, contenido, registradoPor, fechaHoraRegistro)

// ---------- Calificaciones ----------

fun EvaluacionDto.aEntidad() = Evaluacion(id, cursoId, asignaturaId, nombreInstrumento, fecha)
fun Evaluacion.aDto() = EvaluacionDto(id, cursoId, asignaturaId, nombreInstrumento, fecha)

fun CalificacionDto.aEntidad() = Calificacion(id, evaluacionId, estudianteId, nota, registradoPor)
fun Calificacion.aDto() = CalificacionDto(id, evaluacionId, estudianteId, nota, registradoPor)

/** Notas ya validadas (estudiante -> nota) y estudiantes cuya nota se elimina, como cuerpo de la petición. */
fun armarNotasDto(notas: Map<String, Double>, sinNota: List<String>): GuardarNotasRequest =
    GuardarNotasRequest(
        notas = notas.map { (estudianteId, nota) -> NotaEntradaDto(estudianteId, nota) },
        sinNota = sinNota
    )

// ---------- Hoja de vida y auditoría ----------

/** null si el tipo de anotación no existe. */
fun AnotacionDto.aEntidad(): Anotacion? {
    val tipoConocido = enumONull<TipoAnotacion>(tipo) ?: return null
    return Anotacion(id, estudianteId, tipoConocido, descripcion, fechaHora, firmadoPor)
}

fun Anotacion.aDto() = AnotacionDto(id, estudianteId, tipo.name, descripcion, fechaHora, firmadoPor)

/** null si el perfil no es uno de los cuatro definidos. */
fun AuditoriaDto.aEntidad(): RegistroAuditoria? {
    val perfilConocido = enumONull<Perfil>(perfil) ?: return null
    return RegistroAuditoria(id, usuario, perfilConocido, accion, detalle, fechaHora)
}

fun RegistroAuditoria.aDto() = AuditoriaDto(id, usuario, perfil.name, accion, detalle, fechaHora)

// ---------- Usuario ----------

/**
 * El servidor nunca envía la clave. [claveHash] es el SHA-256 con sal de la clave que el usuario acaba de
 * escribir (ClaveSegura.hash): permite ingresar sin conexión con las mismas credenciales.
 * Devuelve null si el perfil no es uno de los cuatro definidos (RN-01).
 */
fun UsuarioDto.aEntidad(claveHash: String): Usuario? {
    val perfilConocido = enumONull<Perfil>(perfil) ?: return null
    return Usuario(id, nombre, usuario, claveHash, perfilConocido)
}

/** El DTO no lleva la clave ni su hash: nunca salen del equipo. */
fun Usuario.aDto() = UsuarioDto(id, nombre, usuario, perfil.name)
