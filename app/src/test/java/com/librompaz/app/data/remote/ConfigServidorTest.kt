package com.librompaz.app.data.remote

import com.librompaz.app.data.remote.ConfigServidor.ResultadoUrl.Invalida
import com.librompaz.app.data.remote.ConfigServidor.ResultadoUrl.Valida
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de ConfigServidor: la regla de aislamiento RN-01 / RNF-07 (la app solo habla con la red local).
 * Son funciones puras: no necesitan Android ni red.
 */
class ConfigServidorTest {

    @Test
    fun `C01 acepta hosts de la red local`() {
        listOf(
            "localhost", "127.0.0.1", "10.0.2.2", "172.16.0.1", "172.31.255.255", "192.168.1.10",
            "aula-pc", "169.254.10.1", "servidor.local", "pc.lan", "app.localhost", "nas.home.arpa",
            "api.internal", "  LOCALHOST  "
        ).forEach { host -> assertTrue("debía ser local: $host", ConfigServidor.esHostLocal(host)) }
    }

    @Test
    fun `C02 rechaza hosts publicos o mal formados`() {
        listOf(
            "8.8.8.8", "172.32.0.1", "172.15.0.1", "192.169.0.1", "300.1.1.1", "192.168.1", "www.google.com",
            "api.ejemplo.com", "", "   ", "192.168.1.1.1", "aula_pc", ".local", "1234.1.1.1"
        ).forEach { host -> assertFalse("no debía ser local: '$host'", ConfigServidor.esHostLocal(host)) }
    }

    @Test
    fun `C03 reconoce direcciones IPv6 locales`() {
        assertTrue(ConfigServidor.esHostLocal("::1"))
        assertTrue(ConfigServidor.esHostLocal("[::1]"))
        assertTrue(ConfigServidor.esHostLocal("fe80::1"))
        assertTrue(ConfigServidor.esHostLocal("fd12:3456::1"))
        assertFalse(ConfigServidor.esHostLocal("2001:db8::1"))
        assertFalse(ConfigServidor.esHostLocal("::"))
        assertFalse(ConfigServidor.esHostLocal("fe80::zz"))
    }

    @Test
    fun `C04 validarUrl normaliza la direccion`() {
        assertEquals(Valida("http://10.0.2.2:3000/"), ConfigServidor.validarUrl("10.0.2.2:3000"))
        assertEquals(Valida("http://aula-pc/"), ConfigServidor.validarUrl("HTTP://Aula-PC"))
        assertEquals(Valida("https://192.168.1.10:8443/"), ConfigServidor.validarUrl("  https://192.168.1.10:8443/  "))
        assertEquals(Valida("http://[::1]:3000/"), ConfigServidor.validarUrl("http://[::1]:3000"))
        assertEquals(Valida("http://localhost:3000/"), ConfigServidor.validarUrl("localhost:03000"))
    }

    @Test
    fun `C05 validarUrl rechaza una direccion publica`() {
        assertEquals(Invalida(ConfigServidor.MENSAJE_NO_LOCAL), ConfigServidor.validarUrl("https://api.ejemplo.com"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_NO_LOCAL), ConfigServidor.validarUrl("http://8.8.8.8:3000"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_NO_LOCAL), ConfigServidor.validarUrl("[2001:db8::1]:3000"))
    }

    @Test
    fun `C06 validarUrl informa cada error de formato`() {
        assertEquals(Invalida(ConfigServidor.MENSAJE_VACIA), ConfigServidor.validarUrl(""))
        assertEquals(Invalida(ConfigServidor.MENSAJE_VACIA), ConfigServidor.validarUrl("   "))
        assertEquals(Invalida(ConfigServidor.MENSAJE_ESQUEMA), ConfigServidor.validarUrl("ftp://192.168.1.10"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_PUERTO), ConfigServidor.validarUrl("192.168.1.10:99999"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_PUERTO), ConfigServidor.validarUrl("192.168.1.10:0"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_PUERTO), ConfigServidor.validarUrl("192.168.1.10:1234567"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_RUTA), ConfigServidor.validarUrl("192.168.1.10:3000/api"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_FORMATO), ConfigServidor.validarUrl("192.168.1.10:abc"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_FORMATO), ConfigServidor.validarUrl("192.168.1.10:"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_FORMATO), ConfigServidor.validarUrl("http://"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_FORMATO), ConfigServidor.validarUrl("http://aula pc"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_FORMATO), ConfigServidor.validarUrl("192.168.1.10?x=1"))
        assertEquals(Invalida(ConfigServidor.MENSAJE_FORMATO), ConfigServidor.validarUrl("://192.168.1.10"))
    }

    @Test
    fun `resolverUrlGuardada ignora lo invalido y usa la direccion por defecto`() {
        val porDefecto = ConfigServidor.URL_EMULADOR
        assertEquals(porDefecto, resolverUrlGuardada(null, porDefecto))
        assertEquals(porDefecto, resolverUrlGuardada("", porDefecto))
        assertEquals("http://192.168.1.10:3000/", resolverUrlGuardada("http://192.168.1.10:3000/", porDefecto))
        // Un archivo de preferencias manipulado con una dirección pública se ignora (RN-01).
        assertEquals(porDefecto, resolverUrlGuardada("https://api.ejemplo.com/", porDefecto))
    }
}
