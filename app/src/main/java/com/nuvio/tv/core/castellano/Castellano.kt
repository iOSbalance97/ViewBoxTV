package com.nuvio.tv.core.castellano

import app.balootv.cerebro.addons.Enlace
import app.balootv.cerebro.fuentes.AudioAnime
import app.balootv.cerebro.fuentes.Candidato
import app.balootv.cerebro.fuentes.ClasificadorAnime
import app.balootv.cerebro.fuentes.Eleccion
import app.balootv.cerebro.fuentes.Idioma
import app.balootv.cerebro.fuentes.Peticion
import app.balootv.cerebro.fuentes.Preferencias
import app.balootv.cerebro.fuentes.Puntuado
import app.balootv.cerebro.fuentes.SelectorBalooTV
import app.balootv.cerebro.fuentes.TitulosTmdb
import app.balootv.cerebro.reproduccion.EleccionPistas
import app.balootv.cerebro.reproduccion.Pista
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge

/**
 * La prioridad de ViewBox TV: castellano de España y, dentro, la máxima calidad. Es el motor de BalooTV
 * (`app.balootv.cerebro`), el mismo de ViewBox para iPhone, puesto sobre las fuentes de Nuvio TV.
 */
object Castellano {

    /** Lo que se está buscando: temporada, episodio, año y si es anime. Lo fija la pantalla de fuentes. */
    data class Contexto(val temporada: Int? = null, val episodio: Int? = null, val anio: Int? = null, val esAnime: Boolean = false) {
        /** Anime que se ve en japonés: sin la opción «Anime en castellano». */
        val anime: Boolean get() = esAnime && !Castellano.animeEnCastellano
    }

    @Volatile
    var contexto: Contexto = Contexto()
        private set

    /** Si el modo de reproducción automática es «Castellano». Lo actualizan los ajustes del reproductor. */
    @Volatile
    var activo: Boolean = true

    /** El último enlace al que ya se le puso la pista de audio: no se repite si el usuario la cambia. */
    @Volatile
    var urlAudioElegido: String? = null

    /** «Anime en castellano»: si hay castellano, ese con la máxima calidad; si no, japonés con subtítulos. */
    @Volatile
    var animeEnCastellano: Boolean = true

    /** Lo que dicen los ajustes del reproductor. */
    fun configurar(settings: com.nuvio.tv.data.local.PlayerSettings) {
        activo = settings.streamAutoPlayMode == com.nuvio.tv.data.local.StreamAutoPlayMode.CASTELLANO
        animeEnCastellano = settings.animeEnCastellano
    }

    private val ANIO = Regex("""(19|20)\d{2}""")

    fun preparar(season: Int?, episode: Int?, year: String?, anime: Boolean) {
        val anio = year?.let { ANIO.find(it)?.value?.toIntOrNull() }
        contexto = Contexto(season, episode, if (season == null) anio else null, anime)
    }

    /** Si cada título (por id de contenido) es anime, para que el reproductor active Anime4K desde el principio. */
    val animePorId: MutableMap<String, Boolean> = java.util.concurrent.ConcurrentHashMap()

    /** El siguiente episodio desde el reproductor: mismo título (anime o no), otro episodio. */
    fun siguiente(season: Int?, episode: Int?) {
        contexto = contexto.copy(temporada = season, episodio = episode, anio = if (season == null) contexto.anio else null)
    }

    private fun peticion(anime: Boolean = contexto.anime) = Peticion(
        titulos = TitulosTmdb(),
        anio = contexto.anio,
        temporada = contexto.temporada,
        episodio = contexto.episodio,
        anime = anime,
    )

    private val preferencias = Preferencias()
    private val JAPONES_O_DUAL = setOf(AudioAnime.JAPONES, AudioAnime.DUAL)
    private val CASTELLANO_SET = setOf(Idioma.CASTELLANO_SEGURO, Idioma.CASTELLANO_PROBABLE)

    private fun texto(s: Stream): String = listOfNotNull(
        s.name, s.title, s.description, s.behaviorHints?.filename, s.addonName,
    ).joinToString("\n")

    private fun candidato(s: Stream): Candidato {
        val hints = s.behaviorHints
        val enlace = Enlace(
            addon = s.addonName,
            name = s.name,
            title = s.title,
            description = s.description,
            url = s.getStreamUrl() ?: s.url,
            infoHash = s.getEffectiveInfoHash(),
            fileIdx = s.getEffectiveFileIdx(),
            filename = hints?.filename,
            videoSize = hints?.videoSize,
            bingeGroup = hints?.bingeGroup,
            enCache = true,
        )
        return Candidato(texto(s), s.addonName, true, hints?.videoSize, s.getEffectiveInfoHash(), hints?.bingeGroup, enlace)
    }

    /**
     * Para reproducir solo: las fuentes que el motor elegiría (castellano, del título pedido, 1080p o más), la mejor
     * primero. Vacío si no hay nada que valga: entonces se abre la lista para elegir a mano.
     */
    fun elegibles(streams: List<Stream>, grupo: String? = null): List<Stream> {
        if (streams.isEmpty()) return emptyList()
        // Anime en castellano: primero como cualquier título (castellano y máxima calidad); si no hay, en japonés.
        if (contexto.esAnime && animeEnCastellano) {
            elegiblesCon(streams, grupo, anime = false).takeIf { it.isNotEmpty() }?.let { return it }
            return elegiblesCon(streams, grupo, anime = true)
        }
        return elegiblesCon(streams, grupo, anime = contexto.anime)
    }

    private fun elegiblesCon(streams: List<Stream>, grupo: String?, anime: Boolean): List<Stream> {
        val porCandidato = LinkedHashMap<Candidato, Stream>()
        streams.forEach { s -> runCatching { candidato(s) }.getOrNull()?.let { porCandidato.putIfAbsent(it, s) } }
        val eleccion = runCatching {
            SelectorBalooTV.elegir(porCandidato.keys.toList(), peticion(anime), preferencias, grupo)
        }.getOrNull()
        if (eleccion !is Eleccion.Elegido) return emptyList()
        val buenos = eleccion.lista.filter {
            it.idioma != Idioma.DUDOSO &&
                (it.calidad.alto ?: 0) >= (eleccion.mejor.calidad.alto ?: 0).coerceAtMost(preferencias.altoMinimo)
        }
        val orden = listOf(eleccion.mejor) + buenos.filter { it != eleccion.mejor }
        return orden.mapNotNull { porCandidato[it.candidato] }.distinct()
    }

    /** Todas, castellano primero y por calidad: para preparar enlaces en ese orden. */
    fun ordenar(streams: List<Stream>): List<Stream> =
        streams.map { s -> s to runCatching { puntuado(s) }.getOrNull() }
            .sortedWith(
                compareBy<Pair<Stream, Puntuado?>> { it.second?.let { p -> rango(p.idioma) } ?: 9 }
                    .thenByDescending { it.second?.puntos ?: 0 }
            )
            .map { it.first }

    private fun puntuado(s: Stream): Puntuado = SelectorBalooTV.puntuar(candidato(s), peticion(), preferencias)

    private fun rango(i: Idioma): Int = when (i) {
        Idioma.CASTELLANO_SEGURO, Idioma.CASTELLANO_PROBABLE -> 0
        Idioma.JAPONES -> when {
            contexto.anime -> 0
            contexto.esAnime -> 1
            else -> 3
        }
        Idioma.DUDOSO -> 1
        Idioma.SIN_ESPANOL -> 2
        Idioma.LATINO -> 4
    }

    private fun insignia(i: Idioma): StreamBadge? = when (i) {
        Idioma.CASTELLANO_SEGURO, Idioma.CASTELLANO_PROBABLE -> StreamBadge(name = "Castellano", tagColor = "#C8762E", textColor = "#FFFFFF")
        Idioma.LATINO -> StreamBadge(name = "Latino", tagColor = "#3A3A40", textColor = "#D0D0D0")
        Idioma.DUDOSO -> StreamBadge(name = "¿Castellano?", tagColor = "#3A3A40", textColor = "#D0D0D0")
        Idioma.JAPONES -> StreamBadge(name = "Japonés", tagColor = "#3A3A40", textColor = "#D0D0D0")
        Idioma.SIN_ESPANOL -> null
    }

    /** La lista de fuentes: castellano primero y, dentro, por calidad, con la insignia del idioma. */
    fun presentar(groups: List<AddonStreams>): List<AddonStreams> {
        if (!activo) return groups
        return groups.map { g ->
            val puntuados = g.streams.map { s ->
                val p = runCatching { puntuado(s) }.getOrNull()
                val idioma = when {
                    p == null -> Idioma.SIN_ESPANOL
                    contexto.anime && ClasificadorAnime.audio(p.candidato) in JAPONES_O_DUAL -> Idioma.JAPONES
                    contexto.esAnime && p.idioma !in CASTELLANO_SET &&
                        ClasificadorAnime.audio(p.candidato) in JAPONES_O_DUAL -> Idioma.JAPONES
                    else -> p.idioma
                }
                Triple(s, idioma, p?.puntos ?: 0)
            }
            val ordenados = puntuados.sortedWith(
                compareBy<Triple<Stream, Idioma, Int>> { rango(it.second) }.thenByDescending { it.third }
            )
            g.copy(streams = ordenados.map { (s, idioma, _) ->
                val b = insignia(idioma)
                if (b == null || s.badges.any { it.name == b.name }) s else s.copy(badges = listOf(b) + s.badges)
            })
        }
    }

    /**
     * La pista de audio que toca: castellano de España; en anime, castellano con «Anime en castellano» y si no hay,
     * japonés. [pistas]: (índice, nombre, idioma).
     */
    fun indicePistaAudio(pistas: List<Triple<Int, String, String?>>): Int? {
        if (!activo || pistas.size < 2) return null
        val lista = pistas.map { (i, nombre, idioma) -> Pista(grupo = 0, indice = i, idioma = idioma, nombre = nombre) }
        return runCatching {
            if (contexto.esAnime && animeEnCastellano) {
                EleccionPistas.alEmpezar(lista, null, anime = false).pista?.indice
                    ?: EleccionPistas.alEmpezar(lista, null, anime = true).pista?.indice
            } else {
                EleccionPistas.alEmpezar(lista, null, contexto.anime).pista?.indice
            }
        }.getOrNull()
    }

    /** Si la pista de audio que suena es castellano de España (decide los subtítulos). */
    fun audioEsCastellano(idioma: String?, nombre: String?): Boolean =
        runCatching { app.balootv.cerebro.fuentes.AudioCastellano.esCastellano(idioma, nombre, null) }.getOrDefault(false)

    /** Si una pista de subtítulos es castellano de España (no latino). */
    fun subtituloEsCastellano(idioma: String?, nombre: String?): Boolean =
        app.balootv.cerebro.reproduccion.SubtitulosCastellano.esCastellano(idioma, nombre)
}
