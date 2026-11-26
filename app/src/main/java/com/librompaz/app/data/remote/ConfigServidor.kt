package com.librompaz.app.data.remote

/**
 * Dirección del servidor (URL base) y su validación. Son funciones puras: se prueban con JUnit sin Android.
 *
 * Regla del caso (RN-01 y RNF-07, flujo aislado): la app solo puede hablar con un servidor de la red
 * del aula. Por eso se aceptan únicamente direcciones locales:
 *  - localhost y cualquier nombre que termine en ".localhost";
 *  - IPv4 de loopback (127.x.x.x), del alias del emulador (10.0.2.2, dentro de 10.x.x.x), privadas
 *    (10.0.0.0/8, 172.16.0.0 a 172.31.255.255, 192.168.0.0/16) y de enlace local (169.254.x.x);
 *  - IPv6 local (::1, fe80:..., fc00::/7);
 *  - nombres internos: sin punto ("aula-pc") o que terminen en .local, .lan, .home.arpa o .internal.
 * Cualquier otra dirección (por ejemplo una IP pública o un dominio de internet) se rechaza.
 */
object ConfigServidor {

    /** Dirección del computador visto desde el emulador de Android Studio. */
    const val URL_EMULADOR = "http://10.0.2.2:3000/"

    const val MENSAJE_VACIA = "Escribe la dirección del servidor"
    const val MENSAJE_FORMATO = "Usa el formato http://192.168.1.10:3000"
    const val MENSAJE_ESQUEMA = "La dirección debe empezar con http:// o https://"
    const val MENSAJE_PUERTO = "El puerto debe estar entre 1 y 65535"
    const val MENSAJE_RUTA = "Escribe solo el servidor y el puerto, sin rutas"
    const val MENSAJE_NO_LOCAL =
        "Solo se admiten servidores de la red local (localhost, 10.0.2.2, 192.168.x.x, 10.x.x.x o 172.16 a 172.31). " +
            "Los datos no pueden salir de la red del aula."

    sealed class ResultadoUrl {
        /** [url] ya normalizada: esquema y host en minúsculas, con puerto si se indicó y "/" final. */
        data class Valida(val url: String) : ResultadoUrl()
        data class Invalida(val mensaje: String) : ResultadoUrl()
    }

    /** Sufijos de nombres internos: no existen en internet, solo en la red local. */
    private val SUFIJOS_INTERNOS = listOf(".localhost", ".local", ".lan", ".home.arpa", ".internal")

    /**
     * Esquema, host (IPv6 entre corchetes o nombre/IPv4), puerto opcional y lo que sobra (ruta, consulta...).
     * El puerto se captura con cualquier cantidad de dígitos para poder informar "fuera de rango".
     */
    private val PATRON_URL = Regex("""^([a-zA-Z][a-zA-Z0-9+.\-]*)://(\[[^\]]*\]|[^:/?#\[\]]*)(:[^/?#]*)?(.*)$""")

    /**
     * RN-01 y RNF-07: true solo si [host] pertenece a la red local (reglas en la documentación de la clase).
     * Ignora mayúsculas, espacios y los corchetes de IPv6.
     */
    fun esHostLocal(host: String): Boolean {
        val h = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (h.isEmpty()) return false
        if (h == "localhost") return true
        if (h.contains(':')) return esIpv6Local(h)

        val octetos = octetosIpv4(h)
        if (octetos != null) return esIpv4Local(octetos)
        // Solo dígitos y puntos pero no es una IPv4 válida: "192.168.1", "300.1.1.1".
        if (h.all { it.isDigit() || it == '.' }) return false
        // Nombre: solo letras, dígitos, guiones y puntos.
        if (!h.all { it in 'a'..'z' || it.isDigit() || it == '-' || it == '.' }) return false
        if (h.startsWith('.') || h.endsWith('.')) return false
        return !h.contains('.') || SUFIJOS_INTERNOS.any { h.endsWith(it) }
    }

    /** Los cuatro octetos de una IPv4 bien formada (cada uno de 0 a 255), o null si no lo es. */
    private fun octetosIpv4(h: String): List<Int>? {
        val partes = h.split('.')
        if (partes.size != 4) return null
        val numeros = partes.map { parte ->
            if (parte.isEmpty() || parte.length > 3 || !parte.all { it.isDigit() }) return null
            parte.toInt()
        }
        return if (numeros.all { it in 0..255 }) numeros else null
    }

    private fun esIpv4Local(o: List<Int>): Boolean = when {
        o[0] == 127 -> true                      // loopback
        o[0] == 10 -> true                       // privada 10.0.0.0/8 (incluye 10.0.2.2 del emulador)
        o[0] == 172 && o[1] in 16..31 -> true    // privada 172.16.0.0/12
        o[0] == 192 && o[1] == 168 -> true       // privada 192.168.0.0/16
        o[0] == 169 && o[1] == 254 -> true       // enlace local
        else -> false
    }

    private fun esIpv6Local(h: String): Boolean {
        if (!h.all { it.isDigit() || it in 'a'..'f' || it == ':' || it == '.' }) return false
        if (h == "::1") return true
        val primerGrupo = h.substringBefore(':')
        if (primerGrupo.isEmpty() || primerGrupo.length > 4) return false
        val valor = primerGrupo.toIntOrNull(16) ?: return false
        return (valor and 0xffc0) == 0xfe80 ||   // fe80::/10, enlace local
            (valor and 0xfe00) == 0xfc00         // fc00::/7, única local
    }

    /**
     * Valida y normaliza la URL escrita por el usuario. Si es válida la devuelve como
     * "esquema://host[:puerto]/" (esquema y host en minúsculas); si no, el mensaje para mostrar bajo el campo.
     */
    fun validarUrl(texto: String): ResultadoUrl {
        val limpio = texto.trim()
        if (limpio.isEmpty()) return ResultadoUrl.Invalida(MENSAJE_VACIA)
        val conEsquema = if (limpio.contains("://")) limpio else "http://$limpio"

        val partes = PATRON_URL.matchEntire(conEsquema) ?: return ResultadoUrl.Invalida(MENSAJE_FORMATO)
        val (esquemaOriginal, hostOriginal, puertoConDosPuntos, resto) = partes.destructured

        val esquema = esquemaOriginal.lowercase()
        if (esquema != "http" && esquema != "https") return ResultadoUrl.Invalida(MENSAJE_ESQUEMA)

        if (resto.isNotEmpty() && resto != "/") {
            return ResultadoUrl.Invalida(if (resto.startsWith("/")) MENSAJE_RUTA else MENSAJE_FORMATO)
        }

        val host = hostOriginal.lowercase()
        if (host.isBlank() || host == "[]") return ResultadoUrl.Invalida(MENSAJE_FORMATO)

        var sufijoPuerto = ""
        if (puertoConDosPuntos.isNotEmpty()) {
            val digitos = puertoConDosPuntos.removePrefix(":")
            if (digitos.isEmpty() || !digitos.all { it.isDigit() }) return ResultadoUrl.Invalida(MENSAJE_FORMATO)
            val puerto = digitos.trimStart('0').ifEmpty { "0" }
            if (puerto.length > 5 || puerto.toInt() !in 1..65535) return ResultadoUrl.Invalida(MENSAJE_PUERTO)
            sufijoPuerto = ":$puerto"
        }

        // Un nombre con caracteres raros (espacios, "_", "@"...) es un error de formato, no un host público.
        val sinCorchetes = host.removePrefix("[").removeSuffix("]")
        val esIpv6 = host.startsWith("[")
        if (!esIpv6 && !sinCorchetes.all { it in 'a'..'z' || it.isDigit() || it == '-' || it == '.' }) {
            return ResultadoUrl.Invalida(MENSAJE_FORMATO)
        }
        if (!esHostLocal(sinCorchetes)) return ResultadoUrl.Invalida(MENSAJE_NO_LOCAL)

        return ResultadoUrl.Valida("$esquema://$host$sufijoPuerto/")
    }
}
