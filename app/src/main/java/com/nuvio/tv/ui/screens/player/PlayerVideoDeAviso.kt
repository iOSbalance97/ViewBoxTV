package com.nuvio.tv.ui.screens.player

import android.util.Log
import android.widget.Toast
import com.nuvio.tv.core.castellano.Castellano

/** Cuánto puede durar de más o de menos un enlace respecto a lo que dice TMDB antes de tomarlo por otra cosa. */
internal const val DURACION_MAXIMA_RELATIVA = 1.7
internal const val DURACION_MINIMA_RELATIVA = 0.5

/** Si [realMs] no cuadra con los [esperadoMin] minutos que debería durar (cuando se sabe y no es algo muy corto). */
internal fun duracionNoCuadra(realMs: Long, esperadoMin: Int?): Boolean {
    if (esperadoMin == null || esperadoMin < 5 || realMs <= 0 || isShortPlaceholderDuration(realMs)) return false
    val realMin = realMs / 60_000.0
    return realMin > esperadoMin * DURACION_MAXIMA_RELATIVA || realMin < esperadoMin * DURACION_MINIMA_RELATIVA
}

/**
 * ViewBox: comprueba el enlace elegido solo en cuanto se sabe lo que dura, como en ViewBox para iPhone.
 *
 * - Un vídeo de menos de 2 minutos cuando se esperaba un episodio o una película es un aviso de la fuente (el vídeo de
 *   «este enlace no está disponible»): se salta al siguiente enlace.
 * - Si dura mucho más o mucho menos de lo que dice TMDB es otra cosa con el mismo nombre (One Piece: el episodio del
 *   anime dura 24 minutos y se ponía la serie de imagen real, de una hora): se aparta para no volver a elegirlo y se
 *   salta al siguiente.
 *
 * Lo elegido a mano no se toca: el salto solo vale para lo que eligió la reproducción automática.
 */
internal fun PlayerRuntimeController.comprobarEnlaceCastellano(durationMs: Long) {
    if (!Castellano.activo || durationMs <= 0) return
    val url = currentStreamUrl
    if (url.isBlank() || url == enlaceCastellanoComprobado) return
    if (url != autoSelectedSourceUrl) return
    val videoId = currentVideoId ?: contentId
    val esperado = Castellano.duracionEsperadaMin(videoId)

    if (isShortPlaceholderDuration(durationMs)) {
        // Si se sabe que lo pedido también es corto (menos de 5 minutos), no es un aviso.
        if (esperado != null && esperado < 5) {
            enlaceCastellanoComprobado = url
            return
        }
        enlaceCastellanoComprobado = url
        Log.i(PlayerRuntimeController.TAG, "ViewBox: el enlace dura ${durationMs / 1000}s, es un aviso de la fuente")
        if (tryFallbackToNextSourceAfterError(errorMessage = "", aunqueYaHayaEmpezado = true)) {
            Toast.makeText(context, "Este enlace era un aviso de la fuente. Probando el siguiente…", Toast.LENGTH_LONG).show()
        }
        return
    }

    // Aún no ha llegado lo de TMDB: se vuelve a mirar en la siguiente actualización.
    if (esperado == null) return
    enlaceCastellanoComprobado = url
    if (!duracionNoCuadra(durationMs, esperado)) return
    Castellano.descartar(
        id = videoId ?: return,
        url = url,
        addon = currentAddonName,
        infoHash = _uiState.value.currentStreamInfoHash ?: navigationArgs.infoHash,
        texto = currentStreamDescription,
    )
    Log.i(PlayerRuntimeController.TAG, "ViewBox: el enlace dura ${durationMs / 60_000} min y debería durar $esperado min")
    if (tryFallbackToNextSourceAfterError(errorMessage = "", aunqueYaHayaEmpezado = true)) {
        Toast.makeText(
            context,
            "Este enlace dura ${durationMs / 60_000} min y debería durar $esperado min. Probando el siguiente…",
            Toast.LENGTH_LONG,
        ).show()
    }
}
