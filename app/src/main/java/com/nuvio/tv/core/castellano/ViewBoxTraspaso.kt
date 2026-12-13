package com.nuvio.tv.core.castellano

import android.util.Base64
import com.google.gson.Gson
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.AddonPreferences
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.domain.model.UserProfile
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ViewBox: el «código de configuración» para pasar todo entre aparatos, igual que en ViewBox para iPhone.
 *
 * Lleva los perfiles (nombre, color, avatar y fondo), las fuentes configuradas de cada perfil, las claves de TMDB y de
 * Trakt y los ajustes de anime. No lleva Trakt conectado (cada aparato inicia sesión) ni la calidad (es de cada
 * aparato). Formato: una línea «VBX1:» con el JSON en Base64. La tele lo recibe desde la página del QR de
 * «Administrar desde teléfono».
 */
@Singleton
class ViewBoxTraspaso @Inject constructor(
    private val profileManager: ProfileManager,
    private val addonPreferences: AddonPreferences,
    private val playerSettingsDataStore: PlayerSettingsDataStore,
) {
    // Todo opcional: lo que no venga en el código (o venga de otra versión) se deja como está.
    data class Configuracion(
        val v: Int? = 1,
        val origen: String? = "tv",
        val perfiles: List<Perfil>? = null,
        val claves: Claves? = null,
        val ajustes: Ajustes? = null,
    )

    data class Perfil(
        val nombre: String? = null,
        val color: String? = null,
        val avatarId: String? = null,
        val avatarUrl: String? = null,
        val fondoId: String? = null,
        val fondoUrl: String? = null,
        val fuentes: List<String>? = null,
    )

    data class Claves(
        val tmdb: String? = null,
        val trakt: String? = null,
        val tmdbActivado: Boolean? = null,
        val tmdbIdioma: String? = null,
    )

    data class Ajustes(
        val escaladorAnime: Int? = null,
        val escaladorTodo: Boolean? = null,
    )

    init {
        instancia = this
    }

    private val gson = Gson()

    /** El código con todo lo de esta tele. Sin fuentes, vale para dárselo a otra persona. */
    suspend fun codigo(conFuentes: Boolean): String {
        val ajustes = playerSettingsDataStore.playerSettings.first()
        val configuracion = Configuracion(
            perfiles = profileManager.profiles.value.sortedBy { it.id }.map { p ->
                Perfil(
                    nombre = p.name,
                    color = p.avatarColorHex,
                    avatarId = p.avatarId,
                    avatarUrl = p.avatarUrl,
                    fondoId = p.profileBackgroundId,
                    fondoUrl = p.profileBackgroundUrl,
                    fuentes = if (conFuentes && !p.usesPrimaryAddons) addonPreferences.viewboxFuentesDelPerfil(p.id) else emptyList(),
                )
            },
            claves = Claves(
                tmdb = ViewBoxClaves.tmdb().takeIf { it.isNotBlank() },
                trakt = ViewBoxClaves.traktClientId().takeIf { it.isNotBlank() },
            ),
            ajustes = Ajustes(
                escaladorAnime = ajustes.animePreset,
                escaladorTodo = ajustes.animeScopeAllMedia,
            ),
        )
        val datos = Base64.encodeToString(gson.toJson(configuracion).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "ViewBox · configuración\n$PREFIJO$datos"
    }

    /** Aplica un código pegado. Devuelve un resumen para mostrar en la página y en la tele. */
    suspend fun importar(texto: String): String {
        val datos = texto.substringAfter(PREFIJO, "").trim().takeWhile { !it.isWhitespace() }
        if (datos.isEmpty()) return "No es un código de configuración de ViewBox."
        val configuracion = runCatching {
            gson.fromJson(String(Base64.decode(datos, Base64.DEFAULT), Charsets.UTF_8), Configuracion::class.java)
        }.getOrNull() ?: return "El código está incompleto. Vuelve a copiarlo entero."

        val perfilesCodigo = configuracion.perfiles.orEmpty().filter { !it.nombre.isNullOrBlank() }
        var nuevos = 0
        var fuentes = 0
        val existentesAlEmpezar = profileManager.profiles.value
        // Tele recién instalada (un solo perfil que no se llama como ninguno del código): el primero del código lo ocupa.
        val ocuparElUnico = existentesAlEmpezar.size == 1 &&
            perfilesCodigo.none { p -> existentesAlEmpezar.any { it.name.equals(p.nombre, ignoreCase = true) } }

        perfilesCodigo.forEachIndexed { i, p ->
            val nombre = p.nombre!!.trim()
            val existentes = profileManager.profiles.value
            var perfil: UserProfile? = existentes.firstOrNull { it.name.equals(nombre, ignoreCase = true) }
            if (perfil == null && i == 0 && ocuparElUnico) perfil = existentes.first()
            if (perfil == null) {
                perfil = profileManager.createProfile(
                    name = nombre,
                    avatarColorHex = p.color ?: "#1E88E5",
                    avatarId = p.avatarId,
                ) ?: return@forEachIndexed
                nuevos++
            }
            val actualizado = perfil.copy(
                name = nombre,
                avatarColorHex = p.color ?: perfil.avatarColorHex,
                avatarId = p.avatarId ?: perfil.avatarId,
                avatarUrl = p.avatarUrl ?: perfil.avatarUrl,
                profileBackgroundId = p.fondoId ?: perfil.profileBackgroundId,
                profileBackgroundUrl = p.fondoUrl ?: perfil.profileBackgroundUrl,
            )
            if (actualizado != perfil) profileManager.updateProfile(actualizado)
            if (!perfil.usesPrimaryAddons && !p.fuentes.isNullOrEmpty()) {
                fuentes += addonPreferences.viewboxAnadirFuentes(perfil.id, p.fuentes)
            }
        }

        val claves = configuracion.claves
        claves?.tmdb?.takeIf { it.isNotBlank() }?.let { ViewBoxClaves.guardarTmdb(it) }
        claves?.trakt?.takeIf { it.isNotBlank() && it != ViewBoxClaves.traktClientId() }?.let { ViewBoxClaves.guardarTrakt(it) }
        configuracion.ajustes?.escaladorAnime?.let { playerSettingsDataStore.setAnimePreset(it) }
        configuracion.ajustes?.escaladorTodo?.let { playerSettingsDataStore.setAnimeScopeAllMedia(it) }

        val partes = buildList {
            if (nuevos > 0) add("$nuevos ${if (nuevos == 1) "perfil creado" else "perfiles creados"}")
            if (perfilesCodigo.size - nuevos > 0) add("${perfilesCodigo.size - nuevos} actualizado${if (perfilesCodigo.size - nuevos == 1) "" else "s"}")
            if (fuentes > 0) add("$fuentes ${if (fuentes == 1) "fuente añadida" else "fuentes añadidas"}")
            if (!claves?.tmdb.isNullOrBlank() || !claves?.trakt.isNullOrBlank()) add("claves puestas")
        }
        return if (partes.isEmpty()) "No había nada nuevo que añadir."
        else partes.joinToString(" · ") + ". Ahora conecta Trakt en cada perfil desde Ajustes."
    }

    companion object {
        const val PREFIJO = "VBX1:"

        /** Para la página del QR, que no se crea con Hilt. */
        @Volatile
        var instancia: ViewBoxTraspaso? = null
            private set
    }
}
