package com.nuvio.tv.core.castellano

import android.content.Context
import android.util.Log
import java.io.File

/**
 * El escalador de anime de ViewBox (Anime4K) para el reproductor MPV de la tele, con los mismos ajustes que en el
 * iPhone: Desactivado, Rápido, Suave y claro, Nítido y detallado. Los shaders van en `assets/anime4k` y se copian a
 * la memoria de la app porque libmpv los lee por ruta.
 */
object AnimeShaders {
    private const val TAG = "ViewBoxAnime"
    private const val ASSET_DIR = "anime4k"
    private const val CLAMP_SHADER = "Anime4K_Clamp_Highlights.glsl"
    private const val RESTORE_S_SHADER = "Anime4K_Restore_CNN_S.glsl"
    private const val RESTORE_M_SHADER = "Anime4K_Restore_CNN_M.glsl"
    private const val DARKEN_SHADER = "Anime4K_Darken_HQ.glsl"
    private const val THIN_SHADER = "Anime4K_Thin_HQ.glsl"
    private const val UPSCALE_S_SHADER = "Anime4K_Upscale_CNN_x2_S.glsl"
    private const val UPSCALE_M_SHADER = "Anime4K_Upscale_CNN_x2_M.glsl"
    private const val DOWNSCALE_X2_SHADER = "Anime4K_AutoDownscalePre_x2.glsl"
    private const val DOWNSCALE_X4_SHADER = "Anime4K_AutoDownscalePre_x4.glsl"
    private const val FINAL_SHARPEN_SHADER = "Nuvio_Line_Sharpen.glsl"
    private const val UPSCALE_CONDITION = "//!WHEN OUTPUT.w MAIN.w / 1.200 > OUTPUT.h MAIN.h / 1.200 > *"

    const val PRESET_OFF = 0
    const val PRESET_FAST = 1
    const val PRESET_SOFT = 2
    const val PRESET_SHARP = 3
    val PRESETS = listOf(PRESET_OFF, PRESET_FAST, PRESET_SOFT, PRESET_SHARP)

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
            genres.any { it.equals("anime", ignoreCase = true) } ||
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

    /** Por encima de 1080p, Suave y Nítido pasan a Rápido, como en el iPhone: los otros no dan abasto. */
    fun presetParaFuente(preset: Int, ancho: Int, alto: Int): Int =
        if ((alto >= 1081 || ancho >= 1921) && preset > PRESET_FAST) PRESET_FAST else preset

    fun shaderNames(preset: Int): List<String> = when (preset) {
        PRESET_FAST -> listOf(RESTORE_S_SHADER, DARKEN_SHADER, THIN_SHADER, UPSCALE_S_SHADER, FINAL_SHARPEN_SHADER)
        PRESET_SOFT -> listOf(
            CLAMP_SHADER, RESTORE_M_SHADER, UPSCALE_M_SHADER, DOWNSCALE_X2_SHADER, DOWNSCALE_X4_SHADER, UPSCALE_S_SHADER,
        )
        PRESET_SHARP -> listOf(
            CLAMP_SHADER, RESTORE_M_SHADER, UPSCALE_M_SHADER, DOWNSCALE_X2_SHADER, DOWNSCALE_X4_SHADER,
            RESTORE_S_SHADER, UPSCALE_S_SHADER, FINAL_SHARPEN_SHADER,
        )
        else -> emptyList()
    }

    fun mpvShaderPaths(context: Context, preset: Int): List<String> {
        val names = shaderNames(preset)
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
        return if (name == UPSCALE_S_SHADER || name == UPSCALE_M_SHADER) withMinimumUpscaleTarget(source) else source
    }

    /** Reescala también hacia 1440p aunque la salida sea 1080p (la tele de Android suele dibujar a 1080p). */
    private fun withMinimumUpscaleTarget(source: String): String {
        val condition = "$UPSCALE_CONDITION " +
            "2560 MAIN.w / 1.200 > 1440 MAIN.h / 1.200 > * + " +
            "1440 MAIN.w / 1.200 > 2560 MAIN.h / 1.200 > * + 0 >"
        return source.replace(UPSCALE_CONDITION + "\n", condition + "\n")
    }
}
