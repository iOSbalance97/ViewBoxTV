package app.balootv.cerebro.fuentes

import app.balootv.cerebro.addons.Enlace

enum class EtiquetaFuente { REPRODUCIENDO, LISTA, DUDOSA, PREPARAR }

/**
 * Una fila de "Cambiar fuente": lo que se ve y se oye arriba ([formato]; [principal] es lo mismo en texto), abajo el
 * [tipo] de copia en su insignia y de dónde sale ([detalle]), y su estado.
 */
data class LineaFuente(
    val enlace: Enlace?,
    val principal: String,
    val detalle: String,
    val etiqueta: EtiquetaFuente,
    val formato: Formato,
    val tipo: String? = null,
)

object LineasFuente {

    fun de(p: Puntuado, actual: Boolean = false): LineaFuente {
        val q = p.calidad
        val detalle = listOfNotNull(q.bytes?.let(SelectorBalooTV::tamano), SelectorBalooTV.origen(p.candidato)).joinToString(" · ")
        val etiqueta = when {
            actual -> EtiquetaFuente.REPRODUCIENDO
            p.idioma == Idioma.DUDOSO -> EtiquetaFuente.DUDOSA
            !p.candidato.enCache -> EtiquetaFuente.PREPARAR
            else -> EtiquetaFuente.LISTA
        }
        val formato = SelectorBalooTV.formato(p.idioma, q).let { f ->
            if (p.idioma == Idioma.JAPONES && traeCastellano(p.candidato)) f.copy(idioma = JAPONES_Y_CASTELLANO) else f
        }
        return LineaFuente(p.candidato.enlace, formato.texto, detalle, etiqueta, formato, tipo(q))
    }

    /**
     * La lista del motor (o la versión original si no hay castellano), marcando la que suena. La misma publicación
     * llega a veces de dos addons (o dos configuraciones del mismo): sale una vez, en el sitio de la primera.
     */
    fun de(e: Eleccion, urlActual: String?): List<LineaFuente> {
        val mostrados = e.lista.ifEmpty { (e as? Eleccion.SinEleccion)?.vose.orEmpty() }
        return sinRepetir(mostrados, urlActual).map { de(it, actual = urlActual != null && it.candidato.enlace?.url == urlActual) }
    }

    /**
     * Una por publicación, en el sitio de la primera: la misma llega a veces de dos addons con URL distinta (algunos
     * addons por TorBox no dan infohash). De las repetidas queda la que suena, si es una de ellas. La misma en dos
     * servicios no es repetida: sale una vez por servicio.
     */
    fun sinRepetir(lista: List<Puntuado>, urlActual: String?): List<Puntuado> =
        lista
            .groupBy { p -> p.candidato.servicio to (p.candidato.infoHash?.lowercase()?.let { "$it#${p.candidato.enlace?.fileIdx}" } ?: de(p).let { "${it.principal}|${it.tipo}|${it.detalle}" }) }
            .values
            .map { grupo -> grupo.firstOrNull { urlActual != null && it.candidato.enlace?.url == urlActual } ?: grupo.first() }

    /**
     * En anime suena el japonés; las publicaciones que además dicen traer audio en castellano lo avisan en su línea,
     * para quien quiera verlo doblado (se elige luego en el selector de audio).
     */
    const val JAPONES_Y_CASTELLANO = "Japonés y castellano"

    fun traeCastellano(c: Candidato): Boolean = ClasificadorIdioma.audioCastellanoExplicito(c)

    private val IDIOMAS = listOf("Castellano", JAPONES_Y_CASTELLANO, "Japonés", "Versión original", "Idioma por confirmar")

    /**
     * La línea de la fuente con el audio de la pista que suena ([audio], «Castellano AC-3») en lugar del que dice el
     * nombre de la publicación: «Castellano DTS» a veces es AC-3 en castellano y DTS solo en inglés.
     */
    fun conAudio(linea: String, audio: String?): String {
        if (audio.isNullOrBlank()) return linea
        val partes = linea.split(" · ")
        val i = partes.indexOfFirst { parte -> IDIOMAS.any { parte == it || parte.startsWith("$it ") } }
        if (i < 0) return linea
        return partes.toMutableList().also { it[i] = audio }.joinToString(" · ")
    }

    /**
     * Lo que se ve y se oye de la fuente que suena, a partir de su texto (para la capa del reproductor). El idioma, el
     * que el motor anotó para esa URL si lo hay; si no, el clasificador.
     */
    fun formatoDe(texto: String?, url: String?): Formato? {
        if (texto.isNullOrBlank()) return null
        val c = Candidato(texto = texto, addon = "", enCache = true, bytes = null, infoHash = null, bingeGroup = null, enlace = null)
        val idioma = RegistroIdioma.idioma(url) ?: ClasificadorIdioma.clasificar(c)
        return SelectorBalooTV.formato(idioma, ClasificadorCalidad.clasificar(c))
    }

    /** El tipo de copia, corto: la resolución ya va en su insignia, así que UHDmicro y MicroHD son los dos «Micro». */
    private fun tipo(q: Calidad): String? = when (q.tipo) {
        Tipo.MICRO -> "Micro"
        Tipo.REMUX -> "Remux"
        Tipo.WEBDL -> "WEB"
        Tipo.BLURAY -> "Blu-ray"
        Tipo.RIP -> "Rip"
        Tipo.HDTV -> "HDTV"
        Tipo.DESCONOCIDO -> null
    }
}
