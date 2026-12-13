package com.nuvio.tv.core.castellano

import app.balootv.cerebro.fuentes.TitulosTmdb
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.remote.api.TmdbApi
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * Lo que el motor del castellano necesita de TMDB, como en ViewBox para iPhone: los títulos (España, original e
 * inglés), el año y la duración (de la película, de un episodio de la serie o de un episodio concreto). Sirve para
 * apartar lo que es otra cosa con el mismo nombre: otra entrega, otra serie (el anime de One Piece y la de imagen
 * real) o un archivo que dura lo que no es.
 */
@Singleton
class CastellanoTmdb @Inject constructor(
    private val tmdbService: TmdbService,
    private val tmdbApi: TmdbApi,
) {
    data class Datos(val titulos: TitulosTmdb, val anio: Int?, val duracionMin: Int?)

    init {
        Castellano.tmdb = this
    }

    private val datos = ConcurrentHashMap<String, Datos>()
    private val duraciones = ConcurrentHashMap<String, Int>()

    private val ANIO = Regex("""(19|20)\d{2}""")

    /** «tt0388629:1:5» → «tt0388629»; «kitsu:12:5» → «kitsu:12». */
    fun serieDe(videoId: String): String =
        if (videoId.startsWith("tt")) videoId.substringBefore(':') else videoId.split(':').take(2).joinToString(":")

    private suspend fun idTmdb(videoId: String, serie: Boolean): Int? =
        tmdbService.ensureTmdbId(serieDe(videoId), if (serie) "tv" else "movie")?.toIntOrNull()

    suspend fun buscar(videoId: String, serie: Boolean): Datos? {
        val clave = (if (serie) "tv|" else "movie|") + serieDe(videoId)
        datos[clave]?.let { return it }
        return try {
            val apiKey = tmdbService.apiKey().takeIf { it.isNotBlank() } ?: return null
            val id = idTmdb(videoId, serie) ?: return null
            val es = (if (serie) tmdbApi.getTvDetails(id, apiKey, "es-ES") else tmdbApi.getMovieDetails(id, apiKey, "es-ES"))
                .body() ?: return null
            val en = runCatching {
                (if (serie) tmdbApi.getTvDetails(id, apiKey, "en-US") else tmdbApi.getMovieDetails(id, apiKey, "en-US")).body()
            }.getOrNull()
            val fecha = if (serie) es.firstAirDate else es.releaseDate
            val duracion = if (serie) es.episodeRunTime?.filter { it > 0 }?.minOrNull() else es.runtime?.takeIf { it > 0 }
            val resultado = Datos(
                titulos = TitulosTmdb(
                    es = (es.title ?: es.name)?.takeIf { it.isNotBlank() },
                    original = (es.originalTitle ?: es.originalName)?.takeIf { it.isNotBlank() },
                    en = (en?.title ?: en?.name)?.takeIf { it.isNotBlank() },
                ),
                anio = fecha?.let { ANIO.find(it)?.value?.toIntOrNull() },
                duracionMin = duracion,
            )
            if (datos.size > 300) datos.clear()
            datos[clave] = resultado
            resultado
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /** Lo que dura un episodio concreto según TMDB, o null si no lo sabe (o numera las temporadas de otra forma). */
    suspend fun duracionEpisodio(videoId: String, temporada: Int, episodio: Int): Int? {
        val clave = "${serieDe(videoId)}|$temporada|$episodio"
        duraciones[clave]?.let { return it.takeIf { m -> m > 0 } }
        return try {
            val apiKey = tmdbService.apiKey().takeIf { it.isNotBlank() } ?: return null
            val id = idTmdb(videoId, serie = true) ?: return null
            val minutos = tmdbApi.getTvSeasonDetails(id, temporada, apiKey).body()
                ?.episodes?.firstOrNull { it.episodeNumber == episodio }?.runtime?.takeIf { it > 0 }
            if (duraciones.size > 1000) duraciones.clear()
            duraciones[clave] = minutos ?: 0
            minutos
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
}
