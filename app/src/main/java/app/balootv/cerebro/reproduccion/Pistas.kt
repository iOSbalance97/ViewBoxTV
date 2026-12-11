package app.balootv.cerebro.reproduccion

import app.balootv.cerebro.fuentes.AudioCastellano
import app.balootv.cerebro.fuentes.Idioma
import app.balootv.cerebro.nombreIdioma
import app.balootv.cerebro.sinAcentos

/** Una pista de audio o de subtítulos del vídeo, sin nada de Media3: [grupo] y [indice] la sitúan en el reproductor. */
data class Pista(
    val grupo: Int,
    val indice: Int,
    val idioma: String?,
    val nombre: String?,
    val codec: String? = null,
    val canales: Int? = null,
    val forzada: Boolean = false,
    /** La que el vídeo marca para ponerse sola. */
    val porDefecto: Boolean = false,
)

/** Subtítulos de fuera del vídeo (OpenSubtitles). */
data class SubtituloExterno(val id: String, val url: String, val idioma: String)

/** Lo que ofrece la hoja de subtítulos: solo castellano de España. */
data class OpcionesSubtitulos(
    val forzados: Pista?,
    val completoInterno: Pista?,
    val completoExterno: SubtituloExterno?,
    /** Las demás pistas en castellano sin marca de forzados: por si la primera no es la completa. */
    val otrosInternos: List<Pista> = emptyList(),
) {
    val hayCastellano: Boolean get() = forzados != null || completoInterno != null || completoExterno != null
}

/**
 * Subtítulos en castellano y nada más (tele, `SubtitulosCastellano.kt`, 67ccf83). Muchas pistas latinas van como
 * «spa»/«es» a secas: decide el nombre («Latino», «LAT», «Latinoamérica», «México») o la región (es-419, es-MX…).
 */
object SubtitulosCastellano {

    private val CODIGOS = setOf("es", "spa", "spn", "esp", "es-es", "spa-es", "castellano", "spanish")
    // "Latin American", "Spanish (Latin America)": así llaman a la pista latina los discos y las plataformas.
    private val LATINO = Regex("""\blat(?:ino|inoamerica(?:no)?|am|am\.|in)?\b|latinoamerica|mexic|\b419\b""")
    private val FORZADOS = Regex("forzad|forced")
    private val COMPLETOS = Regex("complet|full|sdh|sordos|\\bcc\\b")

    fun esCastellano(idioma: String?, nombre: String?): Boolean {
        val codigo = idioma?.trim()?.lowercase()?.replace('_', '-') ?: return false
        if (codigo !in CODIGOS) return false
        return !LATINO.containsMatchIn(normalizar(nombre.orEmpty()))
    }

    fun opciones(internas: List<Pista>, externos: List<SubtituloExterno>): OpcionesSubtitulos {
        val castellanas = internas.filter { esCastellano(it.idioma, it.nombre) }
        val sinMarca = castellanas.filterNot(::esForzada)
        // Muchas copias traen dos pistas en castellano sin nombre ni marca: la primera, la
        // que se pone sola, son los forzados, y la otra los completos. Visto en una tablet:
        // «Castellano» ponía la de forzados y no salía nada.
        val forzadosSinMarca = sinMarca.takeIf { castellanas.none(::esForzada) && it.size >= 2 }
            ?.let { varias -> varias.firstOrNull { it.porDefecto } ?: varias.first() }
            ?.takeIf { !COMPLETOS.containsMatchIn(normalizar(it.nombre.orEmpty())) }
        val completas = sinMarca.filter { it != forzadosSinMarca }
        // Si el nombre no las distingue (todas iguales o sin nombre), la completa suele ser la última (se ha visto
        // una segunda de tres sin una línea en los diálogos). Si los nombres
        // difieren («Completos», «SDH»), la primera, como siempre. Las demás quedan a mano en la hoja.
        val indistinguibles = completas.size >= 2 && completas.map { normalizar(it.nombre.orEmpty()) }.distinct().size == 1
        val completa = if (indistinguibles) completas.last() else completas.firstOrNull()
        return OpcionesSubtitulos(
            forzados = castellanas.firstOrNull(::esForzada) ?: forzadosSinMarca,
            completoInterno = completa,
            completoExterno = externos.firstOrNull { esCastellano(it.idioma, it.id) },
            otrosInternos = completas.filter { it != completa },
        )
    }

    fun esForzada(p: Pista): Boolean = p.forzada || FORZADOS.containsMatchIn(normalizar(p.nombre.orEmpty()))
}

/** La pista de audio que se pone al empezar (null: la que traiga el vídeo) y si es castellano. */
data class AudioInicial(val pista: Pista?, val castellano: Boolean)

/** Qué subtítulos se ponen al empezar. */
enum class Subtitulos { NINGUNO, FORZADOS, CASTELLANO_INTERNO, CASTELLANO_EXTERNO }

/**
 * Lo que se pone solo al empezar: el audio en castellano de España si lo hay (aunque el vídeo diga «und», lo dicen su
 * nombre o el de la fuente); con él, los forzados en castellano si existen. Si no hay audio en castellano (versión
 * original, anime), subtítulos completos en castellano: los del vídeo y, si no, los de OpenSubtitles.
 */
object EleccionPistas {

    fun audio(pistas: List<Pista>, textoFuente: String?, idiomaFuente: Idioma? = null): Pista? {
        val castellanas = pistas.filter { AudioCastellano.esCastellano(it.idioma, it.nombre, textoFuente, idiomaFuente) }
        // Entre varias en castellano, la de más canales (la 5.1 antes que la estéreo de comentarios).
        return castellanas.maxByOrNull { it.canales ?: 0 }
    }

    /**
     * El audio con el que se empieza. En anime, el japonés aunque el vídeo traiga castellano (que queda a mano en el
     * selector de audio), y por eso subtítulos completos; si no hay pista japonesa reconocible, la que ponga el vídeo.
     * Fuera del anime, [audio]. [castellano] dice si lo que suena es castellano (decide los subtítulos).
     */
    fun alEmpezar(pistas: List<Pista>, textoFuente: String?, anime: Boolean, idiomaFuente: Idioma? = null): AudioInicial {
        if (anime) return AudioInicial(pistas.filter(::esJapones).maxByOrNull { it.canales ?: 0 }, castellano = false)
        val c = audio(pistas, textoFuente, idiomaFuente)
        return AudioInicial(c, castellano = c != null)
    }

    private val JAPONES = Regex("japon|japanese|\\bjpn?\\b", RegexOption.IGNORE_CASE)

    fun esJapones(p: Pista): Boolean {
        val codigo = p.idioma?.trim()?.lowercase()?.substringBefore('-')
        return codigo == "ja" || codigo == "jpn" || codigo == "jp" || JAPONES.containsMatchIn(p.nombre.orEmpty())
    }

    fun subtitulos(audioCastellano: Boolean, opciones: OpcionesSubtitulos): Subtitulos = when {
        audioCastellano -> if (opciones.forzados != null) Subtitulos.FORZADOS else Subtitulos.NINGUNO
        opciones.completoInterno != null -> Subtitulos.CASTELLANO_INTERNO
        opciones.completoExterno != null -> Subtitulos.CASTELLANO_EXTERNO
        opciones.forzados != null -> Subtitulos.FORZADOS
        else -> Subtitulos.NINGUNO
    }
}

/** «Castellano · DTS 5.1»: cómo se nombra una pista de audio en la hoja (tele, `EtiquetaPista.kt`, 67ccf83). */
object EtiquetaPista {

    private val LATINO = Regex("latin|\\blat\\b|mexic|419", RegexOption.IGNORE_CASE)
    private val CANALES = Regex("""\b[1-7]\.[01]\b""")
    private const val JAPONES = "Japonés"

    /**
     * [japonesSiNoSeSabe]: en anime con una sola pista de audio, la que no dice idioma ni es castellano es el japonés
     * que dice la línea de la fuente (en vez de «Pista 1», que no casa con lo que pone arriba).
     */
    fun audio(p: Pista, textoFuente: String? = null, japonesSiNoSeSabe: Boolean = false): String {
        val nombre = p.nombre.orEmpty()
        val idioma = idioma(p.idioma, nombre)
            ?: if (AudioCastellano.esCastellano(p.idioma, p.nombre, textoFuente)) "Castellano"
            else if (japonesSiNoSeSabe && nombre.isBlank()) JAPONES
            else return nombre.ifBlank { "Pista ${p.indice + 1}" }
        val formato = listOfNotNull(
            codec(p.codec) ?: codec(nombre.lowercase()),
            canales(p.canales) ?: CANALES.find(nombre)?.value?.let { if (it == "2.0") "estéreo" else it },
        ).joinToString(" ")
        return if (formato.isEmpty()) idioma else "$idioma · $formato"
    }

    /** «Castellano AC-3»: idioma y códec, para la línea de la fuente que suena. Null si no se sabe el idioma. */
    fun corta(p: Pista, textoFuente: String? = null, japonesSiNoSeSabe: Boolean = false): String? {
        val nombre = p.nombre.orEmpty()
        val idioma = idioma(p.idioma, nombre)
            ?: if (AudioCastellano.esCastellano(p.idioma, p.nombre, textoFuente)) "Castellano"
            else if (japonesSiNoSeSabe && nombre.isBlank()) JAPONES else return null
        return listOfNotNull(idioma, codec(p.codec) ?: codec(nombre.lowercase())).joinToString(" ")
    }

    private fun idioma(codigo: String?, nombre: String): String? {
        val c = codigo?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "und" } ?: return null
        if (c.startsWith("es") || c == "spa") return if (LATINO.containsMatchIn(nombre) || c.length > 3 && c != "es-es") "Latino" else "Castellano"
        return nombreIdioma(c)
    }

    private fun codec(mime: String?): String? {
        val m = mime?.lowercase() ?: return null
        return when {
            "eac3" in m || "e-ac-3" in m -> "E-AC-3"
            "ac3" in m || "ac-3" in m -> "AC-3"
            "true-hd" in m || "truehd" in m -> "TrueHD"
            "dts-hd" in m || "dts.hd" in m -> "DTS-HD"
            "dts" in m -> "DTS"
            "mp4a" in m || "aac" in m -> "AAC"
            "opus" in m -> "Opus"
            "flac" in m -> "FLAC"
            else -> null
        }
    }

    private fun canales(n: Int?): String? = when (n) {
        null, 0, -1 -> null
        1 -> "mono"
        2 -> "estéreo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "$n canales"
    }
}

private fun normalizar(texto: String): String =
    sinAcentos(texto)
