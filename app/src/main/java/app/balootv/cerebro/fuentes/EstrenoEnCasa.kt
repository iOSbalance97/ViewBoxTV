package app.balootv.cerebro.fuentes

import app.balootv.cerebro.diasIso

/** ¿Ha salido ya una película en casa (digital, físico o tele en algún país)? Misma lógica que la tele. */
object EstrenoEnCasa {
    /**
     * Las fichas de TMDB de muchas películas solo traen la fecha de cines (cine español sobre todo): sin ninguna fecha
     * de salida en casa, pasados [DIAS_CINES] días desde el estreno en cines se da por salida. Sin fechas, null.
     */
    const val DIAS_CINES = 120L
    const val DIAS_REEDICION = 730L

    /** [hoy] en «AAAA-MM-DD». */
    fun yaSalio(casa: List<String>, cines: String?, hoy: String): Boolean? {
        val h = diasIso(hoy) ?: return null
        val dias = casa.mapNotNull { diasIso(it) }
        if (dias.any { it <= h }) return true
        val estreno = cines?.let { diasIso(it) }
        // Con fecha de salida en casa y aún por llegar, no ha salido, salvo que lleve años en cines (una reedición).
        if (dias.isNotEmpty()) return estreno != null && estreno + DIAS_REEDICION <= h
        if (estreno == null) return null
        return estreno + DIAS_CINES <= h
    }
}
