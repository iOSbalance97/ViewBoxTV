package app.balootv.cerebro

/** Lo que en la JVM hacían Normalizer, Locale y String.format, en Kotlin común (Android e iOS). */

private val ACENTOS: Map<Char, Char> = buildMap {
    fun pon(de: String, a: Char) = de.forEach { put(it, a) }
    pon("áàäâãåā", 'a'); pon("éèëêē", 'e'); pon("íìïîī", 'i'); pon("óòöôõøō", 'o'); pon("úùüûū", 'u')
    pon("ñ", 'n'); pon("ç", 'c'); pon("ýÿ", 'y')
}

/** Minúsculas y sin acentos (á → a, ñ → n). */
fun sinAcentos(texto: String): String {
    val t = texto.lowercase()
    if (t.all { it.code < 128 }) return t
    val b = StringBuilder(t.length)
    for (c in t) {
        // Las marcas combinables sueltas (U+0300–U+036F) se quitan.
        if (c.code in 0x300..0x36F) continue
        b.append(ACENTOS[c] ?: c)
    }
    return b.toString()
}

private val IDIOMAS = mapOf(
    "en" to "Inglés", "eng" to "Inglés", "ja" to "Japonés", "jpn" to "Japonés", "fr" to "Francés", "fre" to "Francés", "fra" to "Francés",
    "de" to "Alemán", "ger" to "Alemán", "deu" to "Alemán", "it" to "Italiano", "ita" to "Italiano", "pt" to "Portugués", "por" to "Portugués",
    "ru" to "Ruso", "rus" to "Ruso", "ko" to "Coreano", "kor" to "Coreano", "zh" to "Chino", "chi" to "Chino", "zho" to "Chino",
    "ca" to "Catalán", "cat" to "Catalán", "eu" to "Euskera", "baq" to "Euskera", "eus" to "Euskera", "gl" to "Gallego", "glg" to "Gallego",
    "hi" to "Hindi", "hin" to "Hindi", "ar" to "Árabe", "ara" to "Árabe", "pl" to "Polaco", "pol" to "Polaco", "tr" to "Turco", "tur" to "Turco",
    "nl" to "Neerlandés", "dut" to "Neerlandés", "nld" to "Neerlandés", "sv" to "Sueco", "swe" to "Sueco", "da" to "Danés", "dan" to "Danés",
    "no" to "Noruego", "nor" to "Noruego", "fi" to "Finés", "fin" to "Finés", "th" to "Tailandés", "tha" to "Tailandés", "uk" to "Ucraniano", "ukr" to "Ucraniano",
)

/** El nombre del idioma en castellano («Inglés»); null si no se conoce. */
fun nombreIdioma(codigo: String): String? = IDIOMAS[codigo.trim().lowercase().substringBefore('-')]

/** «3,4»: un decimal con coma. */
fun unDecimal(x: Double): String {
    val n = kotlin.math.round(x * 10).toLong()
    return "${n / 10},${kotlin.math.abs(n % 10)}"
}

/** Días desde 1970 de una fecha «AAAA-MM-DD»; null si no lo es. */
fun diasIso(texto: String): Long? {
    val p = texto.trim().take(10).split('-')
    if (p.size != 3) return null
    val y0 = p[0].toLongOrNull() ?: return null
    val m = p[1].toLongOrNull() ?: return null
    val d = p[2].toLongOrNull() ?: return null
    if (m !in 1..12 || d !in 1..31) return null
    val y = if (m <= 2) y0 - 1 else y0
    val era = (if (y >= 0) y else y - 399) / 400
    val yoe = y - era * 400
    val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097 + doe - 719468
}
