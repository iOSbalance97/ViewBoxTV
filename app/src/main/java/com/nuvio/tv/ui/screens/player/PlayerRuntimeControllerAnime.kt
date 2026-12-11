package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.R
import com.nuvio.tv.core.castellano.AnimeShaders
import com.nuvio.tv.data.local.InternalPlayerEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewBox: el botón de la varita del reproductor. Enciende o apaga Anime4K en caliente: con MPV cambia los
 * shaders sin cortar; con ExoPlayer pasa a MPV, que es el que admite shaders. Apagarlo devuelve la
 * decodificación normal sin salir de MPV.
 */
internal fun PlayerRuntimeController.toggleAnimeUpscale() {
    val encender = !_uiState.value.animeUpscaleActive
    if (encender && !AnimeShaders.gpuCompatible(context)) {
        mostrarAvisoAnime(context.getString(R.string.viewbox_anime_gpu))
        return
    }
    animeUpscaleUserChoice = encender
    animeShaderPaths = if (encender) {
        AnimeShaders.mpvShaderPaths(context, upscaleEnabled = true, lineSharpenEnabled = animeLineSharpenSetting)
    } else {
        emptyList()
    }
    _uiState.update { it.copy(animeUpscaleActive = animeShaderPaths.isNotEmpty()) }
    mostrarAvisoAnime(context.getString(if (encender) R.string.viewbox_anime_on else R.string.viewbox_anime_off))

    val view = mpvView
    if (view != null && currentInternalPlayerEngine == InternalPlayerEngine.MVP_PLAYER) {
        view.applyAnimeShaders(animeShaderPaths)
    } else if (encender) {
        switchToInternalPlayerEngine(InternalPlayerEngine.MVP_PLAYER, reason = "viewbox-anime")
    }
}

private fun PlayerRuntimeController.mostrarAvisoAnime(texto: String) {
    hidePlayerEngineSwitchInfoJob?.cancel()
    _uiState.update { it.copy(showPlayerEngineSwitchInfo = true, playerEngineSwitchInfoText = texto) }
    hidePlayerEngineSwitchInfoJob = scope.launch {
        delay(2200)
        _uiState.update { it.copy(showPlayerEngineSwitchInfo = false) }
    }
}
