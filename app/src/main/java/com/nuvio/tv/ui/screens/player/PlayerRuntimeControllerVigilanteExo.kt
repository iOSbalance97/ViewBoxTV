package com.nuvio.tv.ui.screens.player

import android.util.Log
import com.nuvio.tv.data.local.InternalPlayerEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * ViewBox: ExoPlayer es el reproductor de serie, pero algún enlace muy pesado se queda cargando sin llegar a
 * empezar y con MPV sí se ve. Si con ExoPlayer no sale imagen en unos segundos, se prueba el mismo enlace con MPV.
 * Va antes de que el cambio de fuente por tiempo salte al siguiente enlace, para no perder el mejor por el
 * reproductor. Solo una vez por enlace y solo al empezar.
 */
internal fun PlayerRuntimeController.vigilarArranqueExo(allowEngineFailover: Boolean) {
    vigilanteArranqueExoJob?.cancel()
    if (!allowEngineFailover || currentInternalPlayerEngine != InternalPlayerEngine.EXOPLAYER) return
    val url = currentStreamUrl
    // Unos segundos antes que el límite del cambio de fuente (15 s de serie), y nunca menos de 10.
    val esperaMs = ((streamAutoPlayFallbackStartupTimeoutSeconds - 3).coerceAtLeast(10)) * 1_000L
    vigilanteArranqueExoJob = scope.launch {
        delay(esperaMs)
        if (hasRenderedFirstFrame || currentStreamUrl != url || isInBackground) return@launch
        if (currentInternalPlayerEngine != InternalPlayerEngine.EXOPLAYER || _uiState.value.error != null) return@launch
        Log.w(PlayerRuntimeController.TAG, "ViewBox: ExoPlayer sin imagen en ${esperaMs / 1000} s, se prueba con MPV")
        maybeAutoSwitchInternalPlayerOnStartupError(
            detailedError = "ExoPlayer no ha empezado en ${esperaMs / 1000} s",
            allowEngineFailover = true,
        )
    }
}
