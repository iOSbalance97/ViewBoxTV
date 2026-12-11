package app.balootv.cerebro.fuentes

import app.balootv.cerebro.addons.Enlace
import app.balootv.cerebro.servicio.Servicio
import app.balootv.cerebro.sinAcentos

/** Lo que el motor sabe de un enlace: su texto visible unido, de dónde viene y si está en la caché del servicio. */
data class Candidato(
    val texto: String,
    val addon: String,
    val enCache: Boolean,
    val bytes: Long?,
    val infoHash: String?,
    val bingeGroup: String?,
    val enlace: Enlace?,
    /** El servicio que lo sirve (el de la variante de la fuente que lo trajo); null si ninguno. */
    val servicio: Servicio? = null,
) {
    /** Texto en minúsculas y sin acentos, para buscar marcas. */
    val normalizado: String by lazy { normalizar(texto) }

    companion object {
        private val MARCA_CACHE = Regex("""\[(TB|RD|PM|AD)\+]|⚡""")

        fun desde(enlace: Enlace): Candidato {
            val texto = listOfNotNull(enlace.name, enlace.title, enlace.description, enlace.filename)
                .joinToString("\n")
            return Candidato(
                texto = texto,
                addon = enlace.addon,
                enCache = enlace.enCache == true || MARCA_CACHE.containsMatchIn(texto),
                bytes = enlace.videoSize,
                infoHash = enlace.infoHash,
                bingeGroup = enlace.bingeGroup,
                enlace = enlace,
                servicio = enlace.servicio,
            )
        }
    }
}

/** Títulos de TMDB para el clasificador y el validador: España, México, original y el de TMDB en inglés. */
data class TitulosTmdb(val es: String? = null, val mx: String? = null, val original: String? = null, val en: String? = null)

private val NO_ALFANUMERICO = Regex("[^a-z0-9]+")

internal fun normalizar(texto: String): String =
    sinAcentos(texto)

/** Texto normalizado con separadores (., _, -, :, paréntesis…) convertidos en espacios simples, para comparar títulos. */
internal fun comoPalabras(texto: String): String =
    normalizar(texto).replace(NO_ALFANUMERICO, " ").trim()
