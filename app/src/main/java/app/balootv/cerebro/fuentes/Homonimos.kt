package app.balootv.cerebro.fuentes

/** Una película de la búsqueda de TMDB por título. */
data class PeliculaBuscada(val id: Int, val titulo: String?, val tituloOriginal: String?, val anio: Int?, val votos: Int)

/**
 * ¿Hay otra película con el mismo título, de otro año y algo conocida? (remakes: «El faro de Brumas» de 1978 y de
 * 2018). Misma regla que la tele; la búsqueda la hace quien llama, con los títulos de [consultas].
 */
object Homonimos {
    /** Una película poco conocida con el mismo título no confunde a los addons: hacen falta votos. */
    const val VOTOS = 100

    /** Los títulos por los que buscar en TMDB: el de España y el inglés. */
    fun consultas(titulos: TitulosTmdb): List<String> = listOfNotNull(titulos.es, titulos.en).distinct()

    fun hay(tmdbId: Int, anio: Int, titulos: TitulosTmdb, resultados: List<PeliculaBuscada>): Boolean {
        val propios = listOfNotNull(titulos.es, titulos.original, titulos.en).map(::comoPalabras).toSet()
        return resultados.any { r ->
            val otroAnio = r.anio
            r.id != tmdbId && otroAnio != null && kotlin.math.abs(otroAnio - anio) > 1 && r.votos >= VOTOS &&
                (comoPalabras(r.titulo.orEmpty()) in propios || comoPalabras(r.tituloOriginal.orEmpty()) in propios)
        }
    }
}
