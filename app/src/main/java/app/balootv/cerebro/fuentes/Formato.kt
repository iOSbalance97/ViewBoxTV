package app.balootv.cerebro.fuentes


/**
 * Lo que se ve y se oye de una fuente, por partes, para dibujarlo con insignias:
 * [resolucion] «4K» o «1080p», [hdr] el que tenga, [idioma] siempre en palabra y [audio] el códec, que solo se enseña en
 * «Cambiar fuente», donde sirve para elegir.
 */
data class Formato(val resolucion: String?, val hdr: Hdr, val idioma: String, val audio: String?) {

    /** En texto, para los avisos: «4K Dolby Vision · Castellano TrueHD». */
    val texto: String
        get() = listOfNotNull(
            listOfNotNull(resolucion, hdrLargo).joinToString(" ").ifEmpty { null },
            listOfNotNull(idioma, audio).joinToString(" "),
        ).joinToString(" · ")


    val hdrLargo: String?
        get() = when (hdr) { Hdr.DV -> "Dolby Vision"; Hdr.HDR10_PLUS -> "HDR10+"; Hdr.HDR10 -> "HDR10"; Hdr.SDR -> null }

    /** «DV», «HDR10+», «HDR10» o nada: lo corto, para una insignia. */
    val hdrCorto: String?
        get() = if (hdr == Hdr.DV) "DV" else hdrLargo
}
