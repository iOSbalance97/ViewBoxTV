package com.nuvio.tv.core.castellano

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.BuildConfig

/**
 * ViewBox: tus claves propias de TMDB y de Trakt (Client ID), para la versión sin claves dentro (PUBLIC) o para usar
 * las tuyas en vez de las que trae la app. Si no hay propia, se usa la de la app. Son del aparato (todos los perfiles).
 */
object ViewBoxClaves {
    private const val ARCHIVO = "viewbox_claves"
    private const val TMDB = "tmdb_api_key"
    private const val TRAKT = "trakt_client_id"

    @Volatile
    private var preferencias: SharedPreferences? = null

    fun init(context: Context) {
        if (preferencias == null) {
            preferencias = context.applicationContext.getSharedPreferences(ARCHIVO, Context.MODE_PRIVATE)
        }
    }

    fun tmdbPropia(): String = preferencias?.getString(TMDB, null)?.trim().orEmpty()
    fun traktPropio(): String = preferencias?.getString(TRAKT, null)?.trim().orEmpty()

    /** La clave de TMDB que se usa: la tuya o, si no hay, la de la app. */
    fun tmdb(): String = tmdbPropia().ifBlank { BuildConfig.TMDB_API_KEY }

    /** El Client ID de Trakt que se usa: el tuyo o, si no hay, el de la app. */
    fun traktClientId(): String = traktPropio().ifBlank { BuildConfig.TRAKT_CLIENT_ID }

    /** Con un Client ID propio, el secreto de la app no vale (es de otra aplicación de Trakt). */
    fun traktSecreto(): String = if (traktPropio().isNotBlank()) "" else BuildConfig.TRAKT_CLIENT_SECRET

    fun guardarTmdb(valor: String) {
        preferencias?.edit()?.putString(TMDB, valor.trim())?.apply()
    }

    fun guardarTrakt(valor: String) {
        preferencias?.edit()?.putString(TRAKT, valor.trim())?.apply()
    }
}
