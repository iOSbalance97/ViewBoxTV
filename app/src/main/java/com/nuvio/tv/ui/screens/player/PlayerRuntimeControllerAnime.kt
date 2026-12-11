package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.R
import com.nuvio.tv.core.castellano.AnimeShaders
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.PlayerSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewBox: al empezar cada enlace, el escalador y el suavizado que digan los ajustes si el título es anime (o
 * siempre, con «Para todo el contenido»). Devuelve si hace falta MPV, el único reproductor que los admite.
 */
internal fun PlayerRuntimeController.prepararAnimeAlEmpezar(settings: PlayerSettings, esAnime: Boolean): Boolean {
    val aplica = (esAnime || settings.animeScopeAllMedia) && !clearKeysNeedExoPlayer
    animeAplica = aplica
    // Lo elegido con la varita en esta sesión manda (los ajustes se guardan aparte y pueden llegar tarde).
    val deseado = animePresetElegido ?: settings.animePreset
    val preset = if (aplica && AnimeShaders.gpuCompatible(context)) deseado else AnimeShaders.PRESET_OFF
    animePresetActual = preset
    animeMotionActual = aplica && (animeMotionElegido ?: settings.animeMotionSmoothing)
    animeShaderPaths = AnimeShaders.mpvShaderPaths(context, preset)
    _uiState.update {
        it.copy(esAnime = aplica, animePreset = preset, animeMotionSmoothing = animeMotionActual)
    }
    mpvView?.applyAnimeShaders(animeShaderPaths)
    mpvView?.applyMotionSmoothing(animeMotionActual)
    return animeShaderPaths.isNotEmpty() || animeMotionActual
}

/** La varita: cambia el escalador en caliente y lo guarda. Con ExoPlayer pasa a MPV. */
internal fun PlayerRuntimeController.cambiarPresetAnime(preset: Int) {
    if (preset != AnimeShaders.PRESET_OFF && !AnimeShaders.gpuCompatible(context)) {
        mostrarAvisoAnime(context.getString(R.string.viewbox_anime_gpu))
        return
    }
    animePresetElegido = preset
    animePresetActual = preset
    animeShaderPaths = AnimeShaders.mpvShaderPaths(context, preset)
    _uiState.update { it.copy(animePreset = preset) }
    scope.launch { playerSettingsDataStore.setAnimePreset(preset) }
    aplicarAnimeEnCaliente(necesitaMpv = preset != AnimeShaders.PRESET_OFF)
}

internal fun PlayerRuntimeController.cambiarSuavizadoAnime() {
    animeMotionActual = !animeMotionActual
    animeMotionElegido = animeMotionActual
    _uiState.update { it.copy(animeMotionSmoothing = animeMotionActual) }
    val valor = animeMotionActual
    scope.launch { playerSettingsDataStore.setAnimeMotionSmoothing(valor) }
    aplicarAnimeEnCaliente(necesitaMpv = valor)
}

private fun PlayerRuntimeController.aplicarAnimeEnCaliente(necesitaMpv: Boolean) {
    val view = mpvView
    if (view != null && currentInternalPlayerEngine == InternalPlayerEngine.MVP_PLAYER) {
        view.applyAnimeShaders(animeShaderPaths)
        view.applyMotionSmoothing(animeMotionActual)
    } else if (necesitaMpv) {
        mostrarAvisoAnime(context.getString(R.string.viewbox_anime_mpv))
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
