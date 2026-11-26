package com.librompaz.app.data.remote

import com.google.gson.Gson
import com.librompaz.app.data.MockData
import com.librompaz.app.domain.ClaveSegura
import com.librompaz.app.model.EstadoAsistencia
import com.librompaz.app.model.Perfil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pruebas de los mapeadores DTO <-> entidad, con los datos de ejemplo de MockData como entradas. */
class MapeadoresTest {

    private val gson = Gson()

    @Test
    fun `C18 ida y vuelta de las entidades de referencia`() {
        MockData.cursos.forEach { assertEquals(it, it.aDto().aEntidad()) }
        MockData.asignaturas.forEach { assertEquals(it, it.aDto().aEntidad()) }
        MockData.estudiantes.forEach { assertEquals(it, it.aDto().aEntidad()) }
        MockData.cargas.forEach { assertEquals(it, it.aDto().aEntidad()) }
        MockData.objetivos.forEach { assertEquals(it, it.aDto().aEntidad()) }
    }

    @Test
    fun `C19 ida y vuelta de las entidades con datos`() {
        MockData.asistencias.forEach { assertEquals(it, it.aDto().aEntidad()) }
        MockData.sesiones.forEach { assertEquals(it, it.aDto().aEntidad()) }
        MockData.evaluaciones.forEach { assertEquals(it, it.aDto().aEntidad()) }
        MockData.calificaciones.forEach {
            val dto = it.aDto()
            assertEquals(it.nota, dto.nota, 0.0)
            assertEquals(it, dto.aEntidad())
        }
        MockData.anotaciones.forEach { assertEquals(it, it.aDto().aEntidad()) }
        MockData.auditoria.forEach { assertEquals(it, it.aDto().aEntidad()) }
        assertEquals("PRESENTE", MockData.asistencias.first().aDto().estado)
        assertEquals(listOf("OA-MAT-1"), MockData.sesiones.first().aDto().oaIds)
    }

    @Test
    fun `C20 un enum desconocido descarta la fila`() {
        assertNull(MockData.asistencias.first().aDto().copy(estado = "XYZ").aEntidad())
        assertNull(MockData.anotaciones.first().aDto().copy(tipo = "XYZ").aEntidad())
        assertNull(MockData.auditoria.first().aDto().copy(perfil = "XYZ").aEntidad())
        assertNull(UsuarioDto("U9", "Estudiante", "est@libromp.cl", "ESTUDIANTE").aEntidad("hash"))
    }

    @Test
    fun `C21 aRegistrosDto envia el nombre del estado`() {
        val estados = mapOf("E3A-1" to EstadoAsistencia.PRESENTE, "E3A-2" to EstadoAsistencia.AUSENTE)
        assertEquals(
            listOf(RegistroEstadoDto("E3A-1", "PRESENTE"), RegistroEstadoDto("E3A-2", "AUSENTE")),
            estados.aRegistrosDto()
        )
        assertTrue(emptyMap<String, EstadoAsistencia>().aRegistrosDto().isEmpty())
    }

    @Test
    fun `C22 armarNotasDto separa notas y sinNota`() {
        val cuerpo = armarNotasDto(mapOf("E3A-1" to 5.8, "E3A-2" to 7.0), listOf("E3A-3"))
        assertEquals(listOf(NotaEntradaDto("E3A-1", 5.8), NotaEntradaDto("E3A-2", 7.0)), cuerpo.notas)
        assertEquals(listOf("E3A-3"), cuerpo.sinNota)
        // La nota viaja como número en el JSON, no como texto.
        assertTrue(gson.toJson(cuerpo).contains("\"nota\":5.8"))
    }

    @Test
    fun `C23 el usuario guarda el hash de la clave`() {
        val hash = ClaveSegura.hash("docente123")
        val usuario = UsuarioDto("U1", "Docente", "docente.mat@libromp.cl", "DOCENTE").aEntidad(hash)
        assertNotNull(usuario)
        assertEquals(hash, usuario!!.claveHash)
        assertEquals(Perfil.DOCENTE, usuario.perfil)
        // Ida y vuelta: el DTO no trae la clave ni el hash.
        val dto = usuario.aDto()
        assertEquals(UsuarioDto("U1", "Docente", "docente.mat@libromp.cl", "DOCENTE"), dto)
        assertTrue(!gson.toJson(dto).contains(hash))
    }

    @Test
    fun `C24 los DTO coinciden con el JSON de la API`() {
        val asistencia = gson.fromJson(
            """{"id":"E3A-1_2026-10-01","estudianteId":"E3A-1","cursoId":"C3A","fecha":"2026-10-01",
               "estado":"PRESENTE","registradoPor":"Docente","fechaHoraRegistro":"2026-10-01 08:05:00"}""",
            AsistenciaDto::class.java
        )
        assertEquals(MockData.asistencias.first().copy(registradoPor = "Docente"), asistencia.aEntidad())

        val sesion = gson.fromJson(
            """{"id":"S1","cursoId":"C3A","asignaturaId":"MAT","fecha":"2026-10-01","bloque":"Bloque 1",
               "oaIds":["OA-MAT-1","OA-MAT-2"],"contenido":"Conteo","registradoPor":"Docente",
               "fechaHoraRegistro":"2026-10-01 09:30:00"}""",
            SesionDto::class.java
        )
        assertEquals(listOf("OA-MAT-1", "OA-MAT-2"), sesion.aEntidad().oaIds)

        val calificacion = gson.fromJson(
            """{"id":"EV1_E3A-1","evaluacionId":"EV1","estudianteId":"E3A-1","nota":6.2,"registradoPor":"Docente"}""",
            CalificacionDto::class.java
        )
        assertEquals(6.2, calificacion.nota, 0.0)

        val login = gson.fromJson(
            """{"token":"abc","usuario":{"id":"U1","nombre":"Docente","usuario":"docente.mat@libromp.cl","perfil":"DOCENTE"}}""",
            LoginResponse::class.java
        )
        assertEquals("abc", login.token)
        assertEquals("DOCENTE", login.usuario.perfil)

        val salud = gson.fromJson(
            """{"estado":"ok","servicio":"librompaz-api","version":"1.0.0","hora":"2026-11-25T10:00:00","aislado":true}""",
            SaludDto::class.java
        )
        assertEquals("ok", salud.estado)
        assertTrue(salud.aislado)

        // Ningún campo obligatorio quedó nulo: los nombres de @SerializedName coinciden con el JSON.
        listOf(asistencia, sesion, calificacion, login, salud).forEach { dto ->
            dto.javaClass.declaredFields
                .filterNot { it.isSynthetic || java.lang.reflect.Modifier.isStatic(it.modifiers) }
                .forEach { campo ->
                campo.isAccessible = true
                assertNotNull("${dto.javaClass.simpleName}.${campo.name} quedó nulo", campo.get(dto))
            }
        }
    }
}
