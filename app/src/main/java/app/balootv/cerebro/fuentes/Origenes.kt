package app.balootv.cerebro.fuentes

/**
 * Lista de orígenes configurable al compilar (`origenes.local.txt`, opcional): orígenes en castellano (pista del idioma;
 * los marcados, de confianza en el selector) y grupos con subtítulos chinos grabados. La app la fija al arrancar con
 * [fijar]. Vacía, el idioma sale de las marcas del nombre («castellano», «esp», «dual»…).
 */
class Origenes(
    /** Con mayúsculas, como aparecen en los enlaces. */
    val castellano: List<String> = emptyList(),
    confianza: Collection<String> = emptyList(),
    gruposChinos: Collection<String> = emptyList(),
) {
    /** En minúsculas, para buscarlos en el texto normalizado. */
    val castellanoMinusculas: List<String> = castellano.map { it.lowercase() }

    /** Los de confianza, en minúsculas. */
    val confianza: Set<String> = confianza.map { it.lowercase() }.toSet()

    /** En minúsculas, como palabras sueltas. */
    val gruposChinos: List<String> = gruposChinos.map { it.lowercase() }

    /** Alguno de [castellano] en el texto normalizado; null sin lista (un patrón vacío casaría con todo). */
    internal val patronCastellano: Regex? = alternativas(castellanoMinusculas)?.let(::Regex)

    /** La etiqueta de proveedor de algunos addons («⚙️ Sitio», «🌐 Sitio») con un sitio de confianza; sin el selector
     * de variación, que quita la normalización. */
    internal val etiquetaProveedor: Regex? =
        alternativas(this.confianza.toList())?.let { Regex("""(?:⚙|🌐)\uFE0F?\s*(?:$it)""") }

    internal val patronGruposChinos: Regex? = alternativas(this.gruposChinos)?.let { Regex("""\b(?:$it)\b""") }

    companion object {
        /** Los de la app que está corriendo; vacíos hasta que la app llama a [fijar]. */
        var actual: Origenes = Origenes()
            private set

        fun fijar(origenes: Origenes) {
            actual = origenes
        }

        /**
         * Lee el texto de `origenes.local.txt`: un nombre por línea, con «*» al final los de confianza; «#» empieza un
         * comentario. La sección `[castellano]` (la de por defecto) y `[grupos chinos]` dicen a qué lista va cada uno.
         * Las secciones que no conoce se saltan.
         */
        fun leer(texto: String): Origenes {
            val castellano = mutableListOf<String>()
            val confianza = mutableListOf<String>()
            val chinos = mutableListOf<String>()
            var seccion = "castellano"
            for (bruta in texto.lineSequence()) {
                val linea = bruta.substringBefore('#').trim()
                if (linea.isEmpty()) continue
                if (linea.startsWith("[") && linea.endsWith("]")) {
                    seccion = linea.drop(1).dropLast(1).trim().lowercase()
                    continue
                }
                val deConfianza = linea.endsWith("*")
                val nombre = linea.removeSuffix("*").trim()
                if (nombre.isEmpty()) continue
                when (seccion) {
                    "castellano" -> {
                        castellano += nombre
                        if (deConfianza) confianza += nombre
                    }
                    "grupos chinos" -> chinos += nombre
                }
            }
            return Origenes(castellano, confianza, chinos)
        }

        private fun alternativas(nombres: List<String>): String? =
            nombres.takeIf { it.isNotEmpty() }?.joinToString("|") { Regex.escape(it) }
    }
}
