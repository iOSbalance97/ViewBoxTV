package app.balootv.cerebro.fuentes

/** Idioma del audio en castellano, de más a menos fiable. Solo los dos primeros entran en la elección automática. */
/** JAPONES: solo lo pone el selector en anime (audio japonés en versión original). */
enum class Idioma { CASTELLANO_SEGURO, CASTELLANO_PROBABLE, DUDOSO, LATINO, SIN_ESPANOL, JAPONES }

/**
 * Clasifica el idioma de un enlace con estas señales:
 * marcas de latino (ganan salvo que también haya marca castellana), título hispanoamericano de TMDB,
 * origen español, marcas de castellano, remux multiidioma con "Spa" y "Dual" sin contexto.
 */
object ClasificadorIdioma {

    private val LATINO = Regex("""\b(lat|latino|latam|latinoamerica|es-419)\b|🇲🇽""")
    // Palabras que solo usan las publicaciones de España. "Dream Cast" es un estudio de doblaje ruso.
    private val CASTELLANO = Regex("""castellano|(?<!dream )\bcast\b|\[esp]|\besp\b""")
    // "Spanish"/"Spa": en discos europeos suele ser castellano; en ripeos de plataformas y anime, a menudo latino.
    private val ESPANOL = Regex("""\bspanish\b|\bespanol\b|\bspa\b""")
    private val CASTELLANO_EXPLICITO = Regex("""castellano|\bcast\b""")
    private val LENGUAS_EN_INGLES = Regex("""\b(english|french|german|italian|portuguese|russian|japanese|hindi|polish|czech|hungarian|turkish|ukrainian)\b""")
    private val OTRAS_LENGUAS = Regex("""\b(english|eng|french|fre|fra|german|ger|deu|italian|ita|portuguese|por|russian|rus|japanese|jpn|hindi|multi|dubs?)\b""")
    private val PLATAFORMA = Regex("""\bweb\b|web-?dl|webrip|webmux|dlmux|\b(amzn|nf|dsnp|hmax|atvp|cr)\b""")
    // Listas de subtítulos ("Sub (Rus Eng Esp)", "💬 🇪🇸 🇬🇧"): sus idiomas no son los del audio.
    // También "[Multi Sub] [EN|FR|ESP]": la lista puede ir en otro corchete justo después.
    // Y "[Multiple Subtitle] [ENG][POR-BR][SPA-LA][SPA]" (Erai-raws): todos los códigos de idioma seguidos son subtítulos.
    private val SUBTITULOS = Regex("""\b(multi(?:ple)? ?)?(subs?|subtitles?|subtitulos|subtitulado)\b[)\]]?\s*[(\[][^)\]]*[)\]](?:\s*[(\[][a-z]{2,3}(?:-[a-z]{2})?[)\]])*|💬[^/\n|]*|$SUB_SIN_CORCHETES""")
    // "Sub Rus Eng Spa Fra" (sitios rusos), sin paréntesis: la lista de lenguas que sigue a "Sub" es de subtítulos.
    private const val SUB_SIN_CORCHETES =
        """\bsubs?\b(?:[ ,/+]+(?:rus|eng|spa|esp|fra|fre|ger|deu|ita|por|ukr|pol|chi|jpn|kor|ara|heb|tur|dut|nld|cze|hun|swe|nor|dan|fin|gre|rum|bul|hrv|srp|tha|vie|ind|hin)\b)+"""
    // "Sub Castellano", "[Sub-Castellano]", "Subs: castellano", "Subtitulos en castellano", "subtitulado al castellano".
    private val SUB_CASTELLANO = Regex("""\b(subs?|subtitulos|subtitulado|subtitulada)\b[^a-z0-9]{0,3}(?:(?:en|al|in)\s+)?(?:castellano|cast)\b""")
    private val DUAL = Regex("""\bdual\b""")
    // Algún addon lista las pistas de audio reales tras 🎙 (sin el selector de variación, que quita la normalización).
    private val AUDIO_PISTAS = Regex("""🎙([^/
💬]*)""")
    private const val BANDERA_ESPANA = "🇪🇸"
    // Otro addon pone el audio en una línea propia tras 🔊, con los idiomas en castellano («🔊 Japonés - Español») y
    // el latino como «Latino»: ahí «Español» es una pista de audio de España, no un subtítulo.
    private val AUDIO_ALTAVOZ = Regex("""🔊([^\n]*)""")
    // «Español (México)» o «Español latino» no es de España; lo que va tras «Subs» son subtítulos.
    private val ESPANOL_EN_AUDIO = Regex("""\bespanol\b(?!\s*\(?\s*(mexic|latin))|castellano""")
    private val TRAS_SUBTITULOS = Regex("""\bsub""")
    // Los orígenes en castellano y la etiqueta de proveedor salen de [Origenes]. La etiqueta de proveedor ("⚙️ Sitio",
    // "🌐 Sitio") no basta: ese proveedor también tiene publicaciones sin castellano. Solo cuenta como origen español si
    // el nombre lleva además alguna marca de las publicaciones de España.
    private val MARCA_ESPANA = Regex("""castellano|\bcast\b|\besp\b|\bspa\b|spanish|espanol|\bdual\b|\bcap\.?\s?\d{3,4}\b""")

    // Cualquier pista de español (o de latino, para que el latino se clasifique como tal). Sin ninguna, el
    // resultado es SIN_ESPANOL y se puede saltar todo lo demás: la mayoría de enlaces globales están en inglés.
    private val PISTA = Regex("""castellano|\bcast\b|\besp|\bspa|espanol|\bdual\b|\blat|es-419|🇲🇽""")

    fun puedeSerEspanol(c: Candidato): Boolean =
        PISTA.containsMatchIn(c.normalizado) || Origenes.actual.patronCastellano?.containsMatchIn(c.normalizado) == true

    /**
     * Para el anime: ¿dice la publicación que trae audio en castellano? Más estricto que [clasificar], porque en anime
     * «SPA», «ESP» y las banderas sueltas casi siempre son subtítulos. Vale la bandera de España entre las pistas de
     * audio (🎙) o «castellano»/«cast» en el nombre; nunca si es latina sin decir castellano.
     */
    fun audioCastellanoExplicito(c: Candidato): Boolean {
        val t = c.normalizado.replace(SUBTITULOS, " ").replace(SUB_CASTELLANO, " ")
        if (LATINO.containsMatchIn(t) && !CASTELLANO_EXPLICITO.containsMatchIn(t)) return false
        AUDIO_PISTAS.find(t)?.let { return BANDERA_ESPANA in it.groupValues[1] }
        AUDIO_ALTAVOZ.find(t)?.let {
            val pistas = it.groupValues[1].split(TRAS_SUBTITULOS, limit = 2).first()
            if (ESPANOL_EN_AUDIO.containsMatchIn(pistas)) return true
        }
        return CASTELLANO_EXPLICITO.containsMatchIn(t)
    }

    fun clasificar(c: Candidato, titulos: TitulosTmdb = TitulosTmdb()): Idioma {
        val t = c.normalizado.replace(SUBTITULOS, " ")
        val castellano = CASTELLANO.containsMatchIn(t)
        val spa = ESPANOL.containsMatchIn(t)

        if (LATINO.containsMatchIn(t)) {
            // "Castellano-Ingles-Español Latinoamericano", "Lat-Cast-Ing": trae las dos pistas y el reproductor pone la
            // castellana. Con solo "Spa" o "Esp" junto al latino no se sabe.
            if (CASTELLANO_EXPLICITO.containsMatchIn(t)) return Idioma.CASTELLANO_PROBABLE
            return if (castellano || spa) Idioma.DUDOSO else Idioma.LATINO
        }
        val palabras = comoPalabras(c.texto)
        val (tituloEspana, tituloMexico) = titulosDistintos(titulos)
        if (tituloMexico != null && contiene(palabras, tituloMexico) && (tituloEspana == null || !contiene(palabras, tituloEspana))) {
            return Idioma.LATINO
        }
        if (origenEspanol(t)) return Idioma.CASTELLANO_SEGURO
        // Si el addon dice qué pistas lleva y ninguna es de España, el "Esp" del nombre son subtítulos.
        AUDIO_PISTAS.find(t)?.let { if (BANDERA_ESPANA !in it.groupValues[1]) return Idioma.SIN_ESPANOL }
        if (castellano) {
            return if (tituloEspana != null && contiene(palabras, tituloEspana)) Idioma.CASTELLANO_SEGURO else Idioma.CASTELLANO_PROBABLE
        }
        if (spa) {
            if (OTRAS_LENGUAS.containsMatchIn(t) && PLATAFORMA.containsMatchIn(t)) return Idioma.DUDOSO
            // "English French German Italian Spanish": el "Spanish" de los discos de fuera suele ser latino o
            // no estar en el fichero (una película así solo traía inglés).
            if (LENGUAS_EN_INGLES.findAll(t).map { it.value }.toSet().size >= 2) return Idioma.DUDOSO
            return if (tituloEspana != null && contiene(palabras, tituloEspana)) Idioma.CASTELLANO_SEGURO else Idioma.CASTELLANO_PROBABLE
        }
        if (DUAL.containsMatchIn(t)) return Idioma.DUDOSO
        return Idioma.SIN_ESPANOL
    }

    /**
     * Títulos de España y México en palabras, solo si son distintos entre sí (si coinciden no distinguen nada).
     * Se comparan sin palabras de una letra, para que "UNO x DOS" y "UNO×DOS" cuenten como el mismo.
     */
    private fun titulosDistintos(titulos: TitulosTmdb): Pair<String?, String?> {
        // Sin traducción de España, TMDB usa el título original (cine español); si no se
        // tomara, el título mexicano igual al original delataría un falso latino.
        val es = (titulos.es ?: titulos.original)?.let(::comoPalabras)?.takeIf { it.isNotBlank() }
        val mx = titulos.mx?.let(::comoPalabras)?.takeIf { it.isNotBlank() }
        val sinLetrasSueltas = { s: String -> s.split(' ').filter { it.length > 1 }.joinToString(" ") }
        return if (es != null && mx != null && sinLetrasSueltas(es) == sinLetrasSueltas(mx)) null to null else es to mx
    }

    /** Origen español fiable: el dominio o el grupo en el nombre, o la etiqueta del proveedor con una marca de España. */
    private fun origenEspanol(t: String): Boolean {
        val origenes = Origenes.actual
        val origenEs = origenes.patronCastellano ?: return false
        if (!origenEs.containsMatchIn(t)) return false
        val sinEtiqueta = origenes.etiquetaProveedor?.let { t.replace(it, " ") } ?: t
        if (origenEs.containsMatchIn(sinEtiqueta)) return true
        return MARCA_ESPANA.containsMatchIn(t)
    }

    private fun contiene(palabras: String, titulo: String): Boolean = " $palabras ".contains(" $titulo ")
}
