package app.balootv.cerebro.addons

import app.balootv.cerebro.servicio.Servicio

/**
 * Un enlace de un addon de Stremio (`/stream/…json`), con lo que el motor necesita: el texto visible (`name`,
 * `title`, `description`, `filename`) para clasificarlo y la `url` del addon, que con un servicio es una dirección
 * de resolución que redirige al servidor del servicio (ver [app.balootv.cerebro.servicio.Resolutor]).
 */
data class Enlace(
    /** Nombre corto del addon que lo dio (el que puso el usuario al pegar la fuente). */
    val addon: String,
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val filename: String? = null,
    val videoSize: Long? = null,
    val bingeGroup: String? = null,
    /** Si el addon dice expresamente que está en la caché del servicio; null si no lo dice (se mira el texto). */
    val enCache: Boolean? = null,
    /** El servicio de la fuente que lo dio; null si esa fuente no pide ninguno. */
    val servicio: Servicio? = null,
)
