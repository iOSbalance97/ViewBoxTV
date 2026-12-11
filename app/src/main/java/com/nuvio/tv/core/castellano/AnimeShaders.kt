package com.nuvio.tv.core.castellano

import android.content.Context
import android.util.Log
import java.io.File

/**
 * El reescalado de anime de ViewBox (Anime4K) para el reproductor MPV de la tele. Los shaders van en
 * `assets/anime4k`; se copian a la memoria de la app porque libmpv los lee por ruta.
 *
 * - Reescalado: Anime4K Upscale CNN x2 (S), solo cuando la pantalla es al menos 1,2 veces el vídeo
 *   (en una tele 4K, el anime en 1080p o 720p sube a 4K; en una tele 1080p no se toca un 1080p).
 * - Líneas nítidas: Restore + Darken + Thin y un afilado final.
 */
object AnimeShaders {
    private const val TAG = "ViewBoxAnime"
    private const val ASSET_DIR = "anime4k"
    private const val RESTORE_SHADER = "Anime4K_Restore_CNN_S.glsl"
    private const val DARKEN_SHADER = "Anime4K_Darken_HQ.glsl"
    private const val THIN_SHADER = "Anime4K_Thin_HQ.glsl"
    private const val UPSCALE_SHADER = "Anime4K_Upscale_CNN_x2_S.glsl"
    private const val FINAL_SHARPEN_SHADER = "Nuvio_Line_Sharpen.glsl"
    private const val UPSCALE_CONDITION = "//!WHEN OUTPUT.w MAIN.w / 1.200 > OUTPUT.h MAIN.h / 1.200 > *"
    private const val MINIMUM_UPSCALE_LONG_SIDE = 2560
    private const val MINIMUM_UPSCALE_SHORT_SIDE = 1440

    private val ANIMACION = Regex("(?i)anim")
    private val JAPON = Regex("(?i)japan|japón|japon|\\bjp\\b|\\bja\\b|\\bjpn\\b")

    private val ID_ANIME = Regex("(?i)^(kitsu|mal|anilist|anidb)[:_]")

    /** Si el título es anime: id de un catálogo de anime, tipo «anime», o animación japonesa por idioma o país. */
    fun esAnime(
        genres: Collection<String>,
        language: String?,
        country: String?,
        id: String? = null,
        type: String? = null,
    ): Boolean =
        (id != null && ID_ANIME.containsMatchIn(id)) ||
            type.equals("anime", ignoreCase = true) ||
            (genres.any { ANIMACION.containsMatchIn(it) } &&
                (JAPON.containsMatchIn(language.orEmpty()) || JAPON.containsMatchIn(country.orEmpty())))

    /**
     * Anime4K necesita OpenGL ES 3.0. Las GPU de solo OpenGL ES 2 (como la Mali-450 de la primera Mi Box S)
     * dejan la imagen en negro con los shaders puestos.
     */
    fun gpuCompatible(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return false
        return (am.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000
    }

    fun shaderNames(upscaleEnabled: Boolean, lineSharpenEnabled: Boolean): List<String> = buildList {
        if (lineSharpenEnabled) addAll(listOf(RESTORE_SHADER, DARKEN_SHADER, THIN_SHADER))
        if (upscaleEnabled) add(UPSCALE_SHADER)
        if (lineSharpenEnabled) add(FINAL_SHARPEN_SHADER)
    }

    fun mpvShaderPaths(context: Context, upscaleEnabled: Boolean, lineSharpenEnabled: Boolean): List<String> {
        val names = shaderNames(upscaleEnabled, lineSharpenEnabled)
        if (names.isEmpty()) return emptyList()
        val directory = File(context.filesDir, ASSET_DIR)
        return names.mapNotNull { name ->
            runCatching {
                val bytes = shaderSource(context, name).toByteArray()
                directory.mkdirs()
                val file = File(directory, name)
                if (!file.exists() || !file.readBytes().contentEquals(bytes)) file.writeBytes(bytes)
                file.absolutePath
            }.onFailure { error ->
                Log.w(TAG, "No se pudo preparar $name para libmpv", error)
            }.getOrNull()
        }
    }

    private fun shaderSource(context: Context, name: String): String {
        val source = context.assets.open("$ASSET_DIR/$name").bufferedReader().use { it.readText() }
        return if (name == UPSCALE_SHADER) withMinimumUpscaleTarget(source) else source
    }

    private fun withMinimumUpscaleTarget(source: String): String {
        val long = MINIMUM_UPSCALE_LONG_SIDE
        val short = MINIMUM_UPSCALE_SHORT_SIDE
        val condition = "$UPSCALE_CONDITION " +
            "$long MAIN.w / 1.200 > $short MAIN.h / 1.200 > * + " +
            "$short MAIN.w / 1.200 > $long MAIN.h / 1.200 > * + 0 >"
        return source.replace(UPSCALE_CONDITION + "\n", condition + "\n")
    }
}
