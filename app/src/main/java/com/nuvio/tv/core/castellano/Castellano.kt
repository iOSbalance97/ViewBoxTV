package com.nuvio.tv.core.castellano

import app.balootv.cerebro.addons.Enlace
import app.balootv.cerebro.fuentes.AudioAnime
import app.balootv.cerebro.fuentes.Candidato
import app.balootv.cerebro.fuentes.ClasificadorAnime
import app.balootv.cerebro.fuentes.ClasificadorCalidad
import app.balootv.cerebro.fuentes.Confirmacion
import app.balootv.cerebro.fuentes.Eleccion
import app.balootv.cerebro.fuentes.Idioma
import app.balootv.cerebro.fuentes.Peticion
import app.balootv.cerebro.fuentes.Preferencias
import app.balootv.cerebro.fuentes.Puntuado
import app.balootv.cerebro.fuentes.SelectorBalooTV
import app.balootv.cerebro.fuentes.Tipo
import app.balootv.cerebro.fuentes.TitulosTmdb
import app.balootv.cerebro.fuentes.ValidadorTitulo
import app.balootv.cerebro.reproduccion.EleccionPistas
import app.balootv.cerebro.reproduccion.Pista
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.domain.model.StreamDebridCacheState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * La prioridad de ViewBox TV: castellano de España y, dentro, la máxima calidad. Es el motor de BalooTV
 * (`app.balootv.cerebro`), el mismo de ViewBox para iPhone, puesto sobre las fuentes de Nuvio TV.
 */
object Castellano {

    /**
     * Lo que se está buscando: temporada, episodio, año, si es anime y, de TMDB, los títulos, el año de la serie y lo
     * que dura (la película o el episodio). Lo fija la pantalla de fuentes; el reproductor, al pasar de episodio.
     */
    data class Contexto(
        val temporada: Int? = null,
        val episodio: Int? = null,
        val anio: Int? = null,
        val esAnime: Boolean = false,
        val anioSerie: Int? = null,
        val titulos: TitulosTmdb = TitulosTmdb(),
        val duracionMin: Int? = null,
    ) {
        /** Anime que se ve en japonés: sin la opción «Anime en castellano». */
        val anime: Boolean get() = esAnime && !Castellano.animeEnCastellano
    }

    @Volatile
    var contexto: Contexto = Contexto()
        private set

    /** El vídeo que se está buscando («tt0388629:1:1»), para no mezclar datos de otro. */
    @Volatile
    var videoId: String? = null
        private set

    /** TMDB (títulos, año, duración). Lo pone [CastellanoTmdb] al crearse. */
    @Volatile
    internal var tmdb: CastellanoTmdb? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Si el modo de reproducción automática es «Castellano». Lo actualizan los ajustes del reproductor. */
    @Volatile
    var activo: Boolean = true

    /** El último enlace al que ya se le puso la pista de audio: no se repite si el usuario la cambia. */
    @Volatile
    var urlAudioElegido: String? = null

    /** «Anime en castellano»: si hay castellano, ese con la máxima calidad; si no, japonés con subtítulos. */
    @Volatile
    var animeEnCastellano: Boolean = true

    /** Nivel de calidad: 0 máxima, 1 equilibrada (por defecto en la tele), 2 ligera. */
    @Volatile
    var nivelCalidad: Int = 0

    /** Lo que dicen los ajustes del reproductor. */
    fun configurar(settings: com.nuvio.tv.data.local.PlayerSettings) {
        activo = settings.streamAutoPlayMode == com.nuvio.tv.data.local.StreamAutoPlayMode.CASTELLANO
        animeEnCastellano = settings.animeEnCastellano
        nivelCalidad = settings.calidadCastellano
    }

    private val ANIO = Regex("""(19|20)\d{2}""")

    /**
     * Fija lo que se busca. El mismo vídeo otra vez (el reproductor al arrancar, o buscando el siguiente enlace)
     * conserva lo que ya se sabe. Otro episodio de la misma serie conserva los títulos y el año de la serie mientras
     * llega lo de TMDB.
     */
    fun preparar(videoId: String?, season: Int?, episode: Int?, year: String?, anime: Boolean) {
        val anio = year?.let { ANIO.find(it)?.value?.toIntOrNull() }
        val anterior = contexto
        if (videoId != null && videoId == this.videoId && season == anterior.temporada && episode == anterior.episodio) {
            if (anime && !anterior.esAnime) contexto = anterior.copy(esAnime = true)
            if (anio != null && season == null && anterior.anio == null) contexto = contexto.copy(anio = anio)
            return
        }
        val mismaSerie = season != null && videoId != null && this.videoId != null && anterior.temporada != null &&
            serieDe(videoId) == serieDe(this.videoId!!)
        contexto = Contexto(
            temporada = season,
            episodio = episode,
            anio = if (season == null) anio else null,
            esAnime = anime || (mismaSerie && anterior.esAnime),
            anioSerie = if (season != null) (anio ?: anterior.anioSerie.takeIf { mismaSerie }) else null,
            titulos = if (mismaSerie) anterior.titulos else TitulosTmdb(),
        )
        this.videoId = videoId
        cargarTmdb(videoId ?: return, season, episode)
    }

    /** Si cada título (por id de contenido) es anime, para que el reproductor active Anime4K desde el principio. */
    val animePorId: MutableMap<String, Boolean> = java.util.concurrent.ConcurrentHashMap()

    /** El siguiente episodio desde el reproductor: mismo título (anime o no), otro episodio. */
    fun siguiente(videoId: String?, season: Int?, episode: Int?) {
        preparar(videoId, season, episode, null, contexto.esAnime)
    }

    private fun serieDe(id: String): String =
        if (id.startsWith("tt")) id.substringBefore(':') else id.split(':').take(2).joinToString(":")

    /** Títulos, año y duración de TMDB. Tarda menos que las fuentes; si aún no han llegado, se sigue con lo que hay. */
    private fun cargarTmdb(videoId: String, season: Int?, episode: Int?) {
        val fuente = tmdb ?: return
        val serie = season != null
        scope.launch {
            val datos = fuente.buscar(videoId, serie)
            if (datos != null && this@Castellano.videoId == videoId) {
                contexto = contexto.copy(
                    titulos = datos.titulos,
                    anio = if (serie) null else (datos.anio ?: contexto.anio),
                    anioSerie = if (serie) (datos.anio ?: contexto.anioSerie) else null,
                    duracionMin = datos.duracionMin,
                )
            }
            if (season != null && episode != null) {
                val delEpisodio = fuente.duracionEpisodio(videoId, season, episode) ?: return@launch
                if (this@Castellano.videoId == videoId) contexto = contexto.copy(duracionMin = delEpisodio)
            }
        }
    }

    /** Lo que debería durar [id] (TMDB), o null si no se sabe o el motor está con otro vídeo. */
    fun duracionEsperadaMin(id: String?): Int? = contexto.duracionMin.takeIf { id != null && id == videoId }

    private fun peticion(anime: Boolean = contexto.anime) = Peticion(
        titulos = contexto.titulos,
        anio = contexto.anio,
        temporada = contexto.temporada,
        episodio = contexto.episodio,
        duracionMin = contexto.duracionMin,
        anime = anime,
    )

    private val PREF_MAXIMA = Preferencias(mbpsMaximo = 1000.0)
    private val PREF_EQUILIBRADA = Preferencias(mbpsMaximo = 40.0)
    private val PREF_LIGERA = Preferencias(altoMaximo = 1080, mbpsMaximo = 15.0, dolbyVision = false)

    private val preferencias: Preferencias
        get() = when (nivelCalidad) {
            0 -> PREF_MAXIMA
            2 -> PREF_LIGERA
            else -> PREF_EQUILIBRADA
        }
    private val JAPONES_O_DUAL = setOf(AudioAnime.JAPONES, AudioAnime.DUAL)
    private val CASTELLANO_SET = setOf(Idioma.CASTELLANO_SEGURO, Idioma.CASTELLANO_PROBABLE)

    private fun texto(s: Stream): String = listOfNotNull(
        s.name, s.title, s.description, s.behaviorHints?.filename, s.addonName,
    ).joinToString("\n")

    // ── Lo que es otra cosa con el mismo nombre (como en ViewBox para iPhone) ──

    /** Enlaces que, al reproducirse, duraban lo que no era: por vídeo, para no volver a elegirlos. */
    private val descartados = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    private fun huellas(s: Stream): List<String> = buildList {
        s.getEffectiveInfoHash()?.lowercase()?.let { add("hash:${s.addonName}:$it") }
        s.getStreamUrl()?.takeIf { it.isNotBlank() }?.let { add("url:$it") }
        s.url?.takeIf { it.isNotBlank() }?.let { add("url:$it") }
        listOfNotNull(s.description, s.title).filter { it.isNotBlank() }.forEach { add("texto:${s.addonName}|$it") }
    }

    /** Apunta que lo que se reproducía (por su enlace, su torrent o su texto) no es lo que se pidió en [id]. */
    fun descartar(id: String, url: String?, addon: String?, infoHash: String?, texto: String?) {
        val apuntados = descartados.getOrPut(id) { java.util.concurrent.ConcurrentHashMap.newKeySet() }
        url?.takeIf { it.isNotBlank() }?.let { apuntados += "url:$it" }
        if (addon != null) {
            infoHash?.lowercase()?.let { apuntados += "hash:$addon:$it" }
            texto?.takeIf { it.isNotBlank() }?.let { apuntados += "texto:$addon|$it" }
        }
    }

    private fun descartado(s: Stream): Boolean {
        val apuntados = descartados[videoId ?: return false] ?: return false
        return huellas(s).any { it in apuntados }
    }

    /** «One.Piece.2023.S01E01», «One Piece (2023) - S02E05»: el año justo antes del episodio. */
    private val ANIO_ANTES_DEL_EPISODIO = Regex(
        """(?<![0-9])((?:19|20)[0-9]{2})(?![0-9p])\)?[\s._\-\]]*S[0-9]{1,2}(?:E[0-9]{1,4}|\b)""",
        RegexOption.IGNORE_CASE,
    )

    /** «Specials/[Erai-raws] Barto no Himitsu no Heya! - 01.mkv»: dentro del paquete, una carpeta de especiales o extras. */
    private val CARPETA_DE_EXTRAS = Regex(
        """(?:^|[/\\])(?:specials?|extras?|featurettes?|bonus|sp|ova|ovas|ncop|nced|especiales)[/\\]""",
        RegexOption.IGNORE_CASE,
    )

    private val EXTENSION_VIDEO = Regex("""\.(mkv|mp4|avi|m2ts|ts|mov|webm)\b""", RegexOption.IGNORE_CASE)

    private val EPISODIO_SUELTO = Regex(
        """\bS[0-9]{1,2}\s?E[0-9]{1,4}\b|\b[0-9]{1,2}x[0-9]{2,3}\b|\bcap\.?\s?[0-9]{3,4}\b""",
        RegexOption.IGNORE_CASE,
    )

    /** El nombre del archivo que se reproduce de verdad (en un pack, el de dentro), si se sabe. */
    private fun archivo(s: Stream): String? =
        s.behaviorHints?.filename?.takeIf { it.isNotBlank() }
            ?: listOfNotNull(s.title, s.description).flatMap { it.lines() }.map { it.trim() }
                .firstOrNull { EXTENSION_VIDEO.containsMatchIn(it) }

    /** El pack nombra lo pedido, pero el archivo es otra cosa («Spider-Man.3.2007.mkv» cuando se pide la de 2002). */
    private fun archivoDeOtroTitulo(s: Stream): Boolean {
        val nombre = archivo(s) ?: return false
        val soloArchivo = Candidato(nombre, s.addonName, true, null, null, null, null)
        return runCatching { ValidadorTitulo.comprobar(soloArchivo, peticion()) == Confirmacion.DESCARTADO }.getOrDefault(false)
    }

    /** Series: el archivo es un especial o un extra del paquete, no un episodio de la temporada. */
    private fun esUnEspecial(s: Stream): Boolean {
        val temporada = contexto.temporada ?: return false
        if (temporada == 0) return false
        val nombre = archivo(s) ?: return false
        return CARPETA_DE_EXTRAS.containsMatchIn(nombre)
    }

    /** Megabits por segundo normales para cada tipo de copia y resolución (lo habitual, no el máximo). */
    private fun mbpsHabitual(alto: Int?, tipo: Tipo): Double {
        val a = alto ?: 1080
        return when (tipo) {
            Tipo.REMUX -> if (a >= 2160) 70.0 else if (a >= 1080) 32.0 else 20.0
            Tipo.BLURAY -> if (a >= 2160) 45.0 else if (a >= 1080) 14.0 else 7.0
            Tipo.WEBDL -> if (a >= 2160) 22.0 else if (a >= 1080) 8.0 else 4.0
            Tipo.HDTV -> if (a >= 1080) 6.0 else if (a >= 720) 4.0 else 3.0
            Tipo.RIP, Tipo.MICRO -> if (a >= 2160) 15.0 else if (a >= 1080) 5.0 else 2.5
            Tipo.DESCONOCIDO -> if (a >= 2160) 40.0 else if (a >= 1080) 12.0 else 6.0
        }
    }

    /** Series: el archivo pesa lo que un episodio de más del doble de lo que dura este (otra serie con el mismo nombre). */
    private fun tamanoNoCuadra(s: Stream): Boolean {
        if (contexto.temporada == null) return false
        val minutos = contexto.duracionMin?.takeIf { it > 0 } ?: return false
        val calidad = runCatching { ClasificadorCalidad.clasificar(candidato(s)) }.getOrNull() ?: return false
        val bytes = s.behaviorHints?.videoSize?.takeIf { it > 0 }
            ?: calidad.bytes?.takeIf { EPISODIO_SUELTO.containsMatchIn(texto(s)) }
            ?: return false
        val minutosQueDaria = bytes * 8.0 / (mbpsHabitual(calidad.alto, calidad.tipo) * 1e6) / 60.0
        return minutosQueDaria > minutos * 2.2
    }

    /** Otra serie u otro título con el mismo nombre: no se elige solo y va al final de la lista con su insignia. */
    private fun deOtraSerie(s: Stream): Boolean {
        if (descartado(s) || archivoDeOtroTitulo(s) || tamanoNoCuadra(s) || esUnEspecial(s)) return true
        val anio = contexto.anioSerie ?: return false
        return ANIO_ANTES_DEL_EPISODIO.findAll(texto(s)).any { m ->
            val otro = m.groupValues[1].toIntOrNull() ?: return@any false
            kotlin.math.abs(otro - anio) > 1
        }
    }

    private val NO_LISTO = Regex("""⬇|⏳|\b(download|uncached|not cached)\b""", RegexOption.IGNORE_CASE)

    /** Ya listo para ver (⚡) o sin saber; no lo está si hay que descargarlo (⏳, «download»). */
    private fun listo(s: Stream): Boolean = when (s.debridCacheStatus?.state) {
        StreamDebridCacheState.CACHED -> true
        StreamDebridCacheState.NOT_CACHED -> false
        else -> !NO_LISTO.containsMatchIn(listOfNotNull(s.name, s.title).joinToString(" "))
    }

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
            enCache = listo(s),
        )
        return Candidato(texto(s), s.addonName, listo(s), hints?.videoSize, s.getEffectiveInfoHash(), hints?.bingeGroup, enlace)
    }

    /**
     * Para reproducir solo: las fuentes que el motor elegiría (castellano, del título pedido, 1080p o más), la mejor
     * primero. Vacío si no hay nada que valga: entonces se abre la lista para elegir a mano.
     */
    fun elegibles(todos: List<Stream>, grupo: String? = null): List<Stream> {
        val streams = todos.filterNot { runCatching { deOtraSerie(it) }.getOrDefault(false) }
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
    fun ordenar(streams: List<Stream>): List<Stream> {
        val fuera = streams.associateWith { runCatching { deOtraSerie(it) }.getOrDefault(false) }
        return streams.map { s -> s to runCatching { puntuado(s) }.getOrNull() }
            .sortedWith(
                compareBy<Pair<Stream, Puntuado?>> { fuera[it.first] == true }
                    .thenBy { it.second?.let { p -> rango(p.idioma) } ?: 9 }
                    .thenByDescending { it.second?.puntos ?: 0 }
            )
            .map { it.first }
    }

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

    private val OTRA_SERIE = StreamBadge(name = "Otra serie", tagColor = "#3A3A40", textColor = "#D0D0D0")
    private val OTRO_TITULO = StreamBadge(name = "Otro título", tagColor = "#3A3A40", textColor = "#D0D0D0")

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
            // Lo de otra serie u otro título va al final y se marca, para que se vea por qué no se eligió.
            val fuera = g.streams.associateWith { runCatching { deOtraSerie(it) }.getOrDefault(false) }
            val ordenados = puntuados.sortedWith(
                compareBy<Triple<Stream, Idioma, Int>> { fuera[it.first] == true }
                    .thenBy { rango(it.second) }
                    .thenByDescending { it.third }
            )
            g.copy(streams = ordenados.map { (s, idioma, _) ->
                val b = if (fuera[s] == true) (if (contexto.temporada != null) OTRA_SERIE else OTRO_TITULO) else insignia(idioma)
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
