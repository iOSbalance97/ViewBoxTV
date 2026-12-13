package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class AddonPreferences @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    companion object {
        private const val FEATURE = "addon_preferences"
    }

    private fun effectiveProfileId(): Int {
        val active = profileManager.activeProfile
        return if (active != null && active.usesPrimaryAddons) 1 else profileManager.activeProfileId.value
    }

    private fun store(profileId: Int = effectiveProfileId()) =
        factory.get(profileId, FEATURE)

    private val effectiveProfileIdFlow: Flow<Int> = combine(
        profileManager.activeProfileId,
        profileManager.profiles
    ) { activeProfileId, profiles ->
        val activeProfile = profiles.firstOrNull { it.id == activeProfileId }
        if (activeProfile?.usesPrimaryAddons == true) 1 else activeProfileId
    }.distinctUntilChanged()

    private val gson = Gson()
    private val orderedUrlsKey = stringPreferencesKey("installed_addon_urls_ordered")
    private val legacyUrlsKey = stringSetPreferencesKey("installed_addon_urls")
    private val userSetNamesKey = stringPreferencesKey("addon_user_set_names")
    private val addonEnabledStatesKey = stringPreferencesKey("installed_addon_enabled_states")
    private val viewboxFuentesKey = androidx.datastore.preferences.core.booleanPreferencesKey("viewbox_fuentes_v2")
    private val manifestSuffix = "/manifest.json"

    private fun canonicalizeUrl(url: String): String {
        val trimmed = url.trim().trimEnd('/')
        val queryStart = trimmed.indexOf('?')
        val path = if (queryStart >= 0) trimmed.substring(0, queryStart) else trimmed
        val query = if (queryStart >= 0) trimmed.substring(queryStart) else ""
        val cleanPath = if (path.endsWith(manifestSuffix, ignoreCase = true)) {
            path.dropLast(manifestSuffix.length).trimEnd('/')
        } else {
            path.trimEnd('/')
        }
        return cleanPath + query
    }

    val installedAddonUrls: Flow<List<String>> = effectiveProfileIdFlow.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { preferences ->
            val json = preferences[orderedUrlsKey]
            if (json != null) {
                parseUrlList(json)
            } else {
                val legacySet = preferences[legacyUrlsKey] ?: getDefaultAddons()
                legacySet.toList()
            }
        }
    }

    val addonEnabledStates: Flow<Map<String, Boolean>> = effectiveProfileIdFlow.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { preferences ->
            preferences[addonEnabledStatesKey]
                ?.let(::parseEnabledStateMap)
                .orEmpty()
        }
    }

    suspend fun ensureMigrated() {
        val ds = store()
        val prefs = ds.data.first()
        if (prefs[orderedUrlsKey] == null) {
            val legacySet = prefs[legacyUrlsKey] ?: getDefaultAddons()
            ds.edit { preferences ->
                preferences[orderedUrlsKey] = gson.toJson(legacySet.toList())
                preferences.remove(legacyUrlsKey)
            }
        }
    }

    suspend fun addAddon(url: String): Boolean {
           val active = profileManager.activeProfile
           if (active != null && !active.isPrimary && active.usesPrimaryAddons) return false
        var changed = false
        store().edit { preferences ->
            val current = getCurrentList(preferences)
            val normalizedUrl = canonicalizeUrl(url)
            if (current.any { canonicalizeUrl(it).equals(normalizedUrl, ignoreCase = true) }) return@edit
            // ViewBox: la misma fuente de serie ya configurada (con tu cuenta) ocupa el sitio de la vacía.
            val host = normalizedUrl.substringAfter("://").substringBefore('/').lowercase()
            val sitio = current.indexOfFirst { instalada ->
                getDefaultAddons().any { it.equals(canonicalizeUrl(instalada), ignoreCase = true) } &&
                    canonicalizeUrl(instalada).substringAfter("://").substringBefore('/').lowercase() == host
            }
            val states = getCurrentEnabledStates(preferences).toMutableMap()
            if (sitio >= 0) {
                val vacia = canonicalizeUrl(current[sitio])
                preferences[orderedUrlsKey] = gson.toJson(current.toMutableList().also { it[sitio] = normalizedUrl })
                states.remove(vacia)
            } else {
                preferences[orderedUrlsKey] = gson.toJson(current + normalizedUrl)
            }
            states[normalizedUrl] = true
            preferences[addonEnabledStatesKey] = gson.toJson(states)
            changed = true
        }
        return changed
    }

    suspend fun removeAddon(url: String): Boolean {
           val active = profileManager.activeProfile
           if (active != null && !active.isPrimary && active.usesPrimaryAddons) return false
        var changed = false
        store().edit { preferences ->
            val current = getCurrentList(preferences).toMutableList()
            val normalizedUrl = canonicalizeUrl(url)

            val indexToRemove = current.indexOfFirst {
                canonicalizeUrl(it).equals(normalizedUrl, ignoreCase = true)
            }
            if (indexToRemove != -1) {
                current.removeAt(indexToRemove)
            }
            if (indexToRemove == -1) return@edit
            preferences[orderedUrlsKey] = gson.toJson(current)
            val states = getCurrentEnabledStates(preferences).toMutableMap()
            states.remove(normalizedUrl)
            preferences[addonEnabledStatesKey] = gson.toJson(states)
            changed = true
        }
        return changed
    }

    suspend fun setAddonOrder(urls: List<String>): Boolean {
            val active = profileManager.activeProfile
            if (active != null && !active.isPrimary && active.usesPrimaryAddons) return false
        var changed = false
        store().edit { preferences ->
            val orderedUrls = sinVaciasDuplicadas(urls.map(::canonicalizeUrl))
            val currentUrls = getCurrentList(preferences).map(::canonicalizeUrl)
            if (orderedUrls == currentUrls) return@edit
            preferences[orderedUrlsKey] = gson.toJson(orderedUrls)
            val currentStates = getCurrentEnabledStates(preferences)
            preferences[addonEnabledStatesKey] = gson.toJson(
                orderedUrls.associateWith { url -> currentStates[url] ?: true }
            )
            changed = true
        }
        return changed
    }

    /**
     * ViewBox: si la lista trae una fuente de serie sin configurar y la misma fuente configurada (mismo servidor), la
     * configurada ocupa el sitio de la vacía y la vacía se quita. Pasa al añadir fuentes desde el móvil con el QR.
     */
    private fun sinVaciasDuplicadas(urls: List<String>): List<String> {
        fun host(url: String) = url.substringAfter("://").substringBefore('/').lowercase()
        val defaults = getDefaultAddons()
        val resultado = urls.toMutableList()
        urls.filter { url -> defaults.any { it.equals(url, ignoreCase = true) } }.forEach { vacia ->
            val configurada = resultado.firstOrNull { !it.equals(vacia, ignoreCase = true) && host(it) == host(vacia) }
                ?: return@forEach
            val sitio = resultado.indexOfFirst { it.equals(vacia, ignoreCase = true) }
            resultado.remove(configurada)
            resultado[resultado.indexOfFirst { it.equals(vacia, ignoreCase = true) }.takeIf { it >= 0 } ?: sitio] = configurada
        }
        return resultado.distinct()
    }

    suspend fun setAddonEnabled(url: String, enabled: Boolean): Boolean {
        val active = profileManager.activeProfile
        if (active != null && !active.isPrimary && active.usesPrimaryAddons) return false
        var changed = false
        store().edit { preferences ->
            val states = getCurrentEnabledStates(preferences).toMutableMap()
            val normalizedUrl = canonicalizeUrl(url)
            if ((states[normalizedUrl] ?: true) == enabled) return@edit
            states[normalizedUrl] = enabled
            preferences[addonEnabledStatesKey] = gson.toJson(states)
            changed = true
        }
        return changed
    }

    suspend fun setAddonEnabledStates(states: Map<String, Boolean>) {
        val active = profileManager.activeProfile
        if (active != null && !active.isPrimary && active.usesPrimaryAddons) return
        store().edit { preferences ->
            preferences[addonEnabledStatesKey] = gson.toJson(
                states.mapKeys { (url, _) -> canonicalizeUrl(url) }
            )
        }
    }

    // ── ViewBox: código de configuración (pasar fuentes entre aparatos) ──

    /** Las fuentes de un perfil (sin las de serie sin configurar). */
    suspend fun viewboxFuentesDelPerfil(profileId: Int): List<String> {
        val defaults = getDefaultAddons()
        return getCurrentList(store(profileId).data.first())
            .map(::canonicalizeUrl)
            .filterNot { url -> defaults.any { it.equals(url, ignoreCase = true) } }
            .distinctBy { it.lowercase() }
    }

    /** Añade fuentes a un perfil: cada configurada ocupa el sitio de la vacía de serie del mismo servidor. */
    suspend fun viewboxAnadirFuentes(profileId: Int, urls: List<String>): Int {
        fun host(url: String) = url.substringAfter("://").substringBefore('/').lowercase()
        val defaults = getDefaultAddons()
        fun deSerie(url: String) = defaults.any { it.equals(url, ignoreCase = true) }
        var anadidas = 0
        store(profileId).edit { preferences ->
            val lista = getCurrentList(preferences).map(::canonicalizeUrl).toMutableList()
            val states = getCurrentEnabledStates(preferences).toMutableMap()
            for (nueva in urls.map(::canonicalizeUrl).filterNot(::deSerie)) {
                if (lista.any { it.equals(nueva, ignoreCase = true) }) continue
                val vacia = lista.indexOfFirst { deSerie(it) && host(it) == host(nueva) }
                if (vacia >= 0) {
                    states.remove(lista[vacia])
                    lista[vacia] = nueva
                } else {
                    lista += nueva
                }
                states[nueva] = true
                anadidas++
            }
            if (anadidas > 0) {
                preferences[orderedUrlsKey] = gson.toJson(lista)
                preferences[addonEnabledStatesKey] = gson.toJson(states)
            }
        }
        return anadidas
    }

    private fun getCurrentList(preferences: Preferences): List<String> {
        val json = preferences[orderedUrlsKey]
        return if (json != null) {
            parseUrlList(json)
        } else {
            val legacySet = preferences[legacyUrlsKey] ?: getDefaultAddons()
            legacySet.toList()
        }
    }

    private fun parseUrlList(json: String): List<String> {
        return try {
            val type = object : TypeToken<List<String>>() {}.type
            gson.fromJson(json, type) ?: getDefaultAddons().toList()
        } catch (e: Exception) {
            getDefaultAddons().toList()
        }
    }

    val userSetNames: Flow<Map<String, String>> = effectiveProfileIdFlow.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { preferences ->
            val json = preferences[userSetNamesKey]
            if (json != null) parseNameMap(json) else emptyMap()
        }
    }

    suspend fun setUserSetNames(names: Map<String, String>) {
        store().edit { preferences ->
            preferences[userSetNamesKey] = gson.toJson(
                names.mapKeys { (url, _) -> canonicalizeUrl(url) }
            )
        }
    }

    private fun parseNameMap(json: String): Map<String, String> {
        return try {
            val type = object : TypeToken<Map<String, String>>() {}.type
            val parsed: Map<String, String> = gson.fromJson(json, type) ?: emptyMap()
            parsed.mapKeys { (url, _) -> canonicalizeUrl(url) }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun getCurrentEnabledStates(preferences: Preferences): Map<String, Boolean> {
        val json = preferences[addonEnabledStatesKey] ?: return emptyMap()
        return parseEnabledStateMap(json)
    }

    private fun parseEnabledStateMap(json: String): Map<String, Boolean> {
        return try {
            val type = object : TypeToken<Map<String, Boolean>>() {}.type
            val parsed: Map<String, Boolean> = gson.fromJson(json, type) ?: emptyMap()
            parsed.mapKeys { (url, _) -> canonicalizeUrl(url) }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    // ViewBox: las mismas fuentes de serie que ViewBox para iPhone, sin claves (cada uno pone su cuenta de debrid en
    // Torrentio, PeLis y AIOStreams con «Configurar»).
    private fun getDefaultAddons(): Set<String> = linkedSetOf(
        "https://catalog.nuvio.tv",
        "https://pelis-addon.com",
        "https://torrentio.strem.fun",
        VIEWBOX_AIOSTREAMS,
        "https://animesub.duckdns.org",
        "https://opensubtitles-v3.strem.io"
    )

    /**
     * ViewBox: a una lista que ya existía (de antes de que vinieran de serie) se le añaden una vez AIOStreams y
     * AnimeSub+, salvo que ya tenga una de esas fuentes. Si después se quitan, no vuelven.
     */
    suspend fun anadirFuentesViewBox() {
        val active = profileManager.activeProfile
        if (active != null && !active.isPrimary && active.usesPrimaryAddons) return
        store().edit { preferences ->
            if (preferences[viewboxFuentesKey] == true) return@edit
            preferences[viewboxFuentesKey] = true
            val json = preferences[orderedUrlsKey] ?: return@edit
            val current = parseUrlList(json)
            val nuevas = listOf(
                "aiostreams" to VIEWBOX_AIOSTREAMS,
                "animesub" to "https://animesub.duckdns.org",
            ).filter { (marca, _) -> current.none { it.contains(marca, ignoreCase = true) } }.map { it.second }
            if (nuevas.isEmpty()) return@edit
            preferences[orderedUrlsKey] = gson.toJson(current + nuevas)
            val states = getCurrentEnabledStates(preferences).toMutableMap()
            nuevas.forEach { states[it] = true }
            preferences[addonEnabledStatesKey] = gson.toJson(states)
        }
    }
}

/** AIOStreams en la instancia gratuita de ElfHosted, sin configurar: «Configurar» abre su web y cada uno pone su cuenta. */
internal const val VIEWBOX_AIOSTREAMS = "https://aiostreams.elfhosted.com/stremio"
