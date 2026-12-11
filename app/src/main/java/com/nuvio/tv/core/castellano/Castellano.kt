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
    data class Contexto(val temporada: Int? = null, val episodio: Int? = null, val anio: Int? = null, val anime: Boolean = false)

    @Volatile
    var contexto: Contexto = Contexto()
        private set

    /** Si el modo de reproducción automática es «Castellano». Lo actualizan los ajustes del reproductor. */
    @Volatile
    var activo: Boolean = true

    /** El último enlace al que ya se le puso la pista de audio: no se repite si el usuario la cambia. */
    @Volatile
    var urlAudioElegido: String? = null

    /** El anime va en japonés con subtítulos, salvo que se pida en castellano. */
    @Volatile
    var animeEnCastellano: Boolean = false

    private val ANIO = Regex("""(19|20)\d{2}""")
    private val JAPON = Regex("(?i)japan|japón|japon|\\bjp\\b|\\bja\\b|\\bjpn\\b")
    private val ANIMACION = Regex("(?i)anim")

    fun preparar(
        season: Int?,
        episode: Int?,
        year: String?,
        genres: String?,
        language: String?,
        country: String? = null,
    ) {
        val anio = year?.let { ANIO.find(it)?.value?.toIntOrNull() }
        val anime = genres != null && ANIMACION.containsMatchIn(genres) &&
            (JAPON.containsMatchIn(language.orEmpty()) || JAPON.containsMatchIn(country.orEmpty()))
        contexto = Contexto(season, episode, if (season == null) anio else null, anime && !animeEnCastellano)
    }

    /** El siguiente episodio desde el reproductor: mismo título (anime o no), otro episodio. */
    fun siguiente(season: Int?, episode: Int?) {
        contexto = contexto.copy(temporada = season, episodio = episode, anio = if (season == null) contexto.anio else null)
    }

    private fun peticion() = Peticion(
        titulos = TitulosTmdb(),
        anio = contexto.anio,
        temporada = contexto.temporada,
        episodio = contexto.episodio,
        anime = contexto.anime,
    )

    private val preferencias = Preferencias()
    private val JAPONES_O_DUAL = setOf(AudioAnime.JAPONES, AudioAnime.DUAL)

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
        val porCandidato = LinkedHashMap<Candidato, Stream>()
        streams.forEach { s -> runCatching { candidato(s) }.getOrNull()?.let { porCandidato.putIfAbsent(it, s) } }
        val eleccion = runCatching {
            SelectorBalooTV.elegir(porCandidato.keys.toList(), peticion(), preferencias, grupo)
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
        Idioma.JAPONES -> if (contexto.anime) 0 else 3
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

    /** La pista de audio que toca: castellano de España (o japonés en anime). [pistas]: (índice, nombre, idioma). */
    fun indicePistaAudio(pistas: List<Triple<Int, String, String?>>): Int? {
        if (!activo || pistas.size < 2) return null
        val lista = pistas.map { (i, nombre, idioma) -> Pista(grupo = 0, indice = i, idioma = idioma, nombre = nombre) }
        return runCatching { EleccionPistas.alEmpezar(lista, null, contexto.anime).pista?.indice }.getOrNull()
    }
}
