package app.balootv.cerebro.fuentes

/**
 * Idioma que el motor asignó a cada enlace, por URL y por nombre de fichero, para que el reproductor lo
 * consulte: el nombre del fichero no siempre dice "Castellano" (lo decía el título del enlace).
 */
object RegistroIdioma {

    private val idiomas = HashMap<String, Idioma>()

    fun recordar(claves: List<String?>, idioma: Idioma) {
        if (idiomas.size > 4000) idiomas.clear()
        claves.filterNotNull().filter { it.isNotBlank() }.forEach { idiomas[it.trim()] = idioma }
    }

    fun idioma(vararg claves: String?): Idioma? = run {
        claves.filterNotNull().firstNotNullOfOrNull { idiomas[it.trim()] }
    }
}
