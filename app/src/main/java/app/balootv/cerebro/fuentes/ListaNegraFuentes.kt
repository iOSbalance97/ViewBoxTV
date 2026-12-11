package app.balootv.cerebro.fuentes

/**
 * Fuentes que el usuario ha marcado con "Esta no está en castellano": el selector no las vuelve a elegir ni a
 * enseñar. La clave es el infohash y el fichero (o la URL si no hay hash), para reconocerla venga del addon
 * que venga.
 */
object ListaNegraFuentes {

    private val claves = LinkedHashSet<String>()

    fun clave(c: Candidato): String =
        c.infoHash?.lowercase()?.let { "$it#${c.enlace?.fileIdx ?: ""}" } ?: c.enlace?.url ?: c.texto

    fun marcar(c: Candidato) = run {
        claves.remove(clave(c))
        claves += clave(c)
        while (claves.size > MAXIMO) claves.remove(claves.first())
    }

    fun contiene(c: Candidato): Boolean = run { claves.isNotEmpty() && clave(c) in claves }

    fun cargar(guardadas: Collection<String>) = run { claves += guardadas.filter { it.isNotBlank() } }

    fun claves(): Set<String> = run { claves.toSet() }

    fun limpiar() = run { claves.clear() }

    const val MAXIMO = 500
}
