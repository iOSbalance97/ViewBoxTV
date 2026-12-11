package app.balootv.cerebro.reproduccion

/**
 * Las líneas de subtítulos que no son de la película: la firma de quien ripeó o sincronizó y las webs de descargas
 * («Ripeado y Subido por…», una web de descargas). Algunas copias las meten en los forzados, que se ponen solos.
 */
object PublicidadSubtitulos {

    // La llave de cierre va escapada: en el JVM del PC da igual, pero el motor de Android (ICU) no compila una
    // «}» suelta y la app se cerraba al pintar el primer subtítulo.
    private val ETIQUETAS = Regex("<[^>]+>|\\{[^}]*\\}")
    private val FIRMA = Regex("""ripead|ripped by|\bsubs? ?by\b|\bsync\b|\bresync|corrections by|descargad[oa] de""")
    private val WEB = Regex(
        """\bwww\.|\b[a-z0-9-]{2,}\.(?:com|net|org|wtf|to|tv|info|cc|ws|biz|me|io|xyz|club|site|nu|li|lol|mx|ar)\b""",
    )

    fun es(texto: String): Boolean {
        val t = ETIQUETAS.replace(texto, "").lowercase()
        return FIRMA.containsMatchIn(t) || WEB.containsMatchIn(t)
    }
}
