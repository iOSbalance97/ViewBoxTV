package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * ViewBox: el panel de la varita, como el del iPhone. Escalador (Desactivado, Rápido, Suave y claro, Nítido y
 * detallado) y suavizado de movimiento. Cada cambio se aplica al momento y se guarda en los ajustes.
 */
@Composable
internal fun AnimeEnhancementDialog(
    preset: Int,
    motion: Boolean,
    onPreset: (Int) -> Unit,
    onToggleMotion: () -> Unit,
    onDismiss: () -> Unit,
    brightness: Float = 1f,
) {
    val requesters = remember { List(5) { FocusRequester() } }
    LaunchedEffect(Unit) { runCatching { requesters[preset.coerceIn(0, 3)].requestFocus() } }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .playerControlsBrightness(brightness)
                .width(420.dp)
                .clip(RoundedCornerShape(NuvioTheme.radii.xl))
                .background(NuvioTheme.colors.BackgroundElevated)
                .padding(NuvioTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            Text(
                text = stringResource(R.string.viewbox_anime_menu_title),
                style = MaterialTheme.typography.headlineSmall,
                color = NuvioTheme.colors.TextPrimary,
                modifier = Modifier.padding(bottom = NuvioTheme.spacing.sm)
            )
            val opciones = listOf(
                R.string.viewbox_anime_preset_off to R.string.viewbox_anime_preset_off_desc,
                R.string.viewbox_anime_preset_fast to R.string.viewbox_anime_preset_fast_desc,
                R.string.viewbox_anime_preset_soft to R.string.viewbox_anime_preset_soft_desc,
                R.string.viewbox_anime_preset_sharp to R.string.viewbox_anime_preset_sharp_desc,
            )
            opciones.forEachIndexed { index, (titulo, descripcion) ->
                AnimeOptionItem(
                    modifier = Modifier.focusRequester(requesters[index]),
                    title = stringResource(titulo),
                    description = stringResource(descripcion),
                    selected = preset == index,
                    onClick = { onPreset(index) }
                )
            }
            AnimeOptionItem(
                modifier = Modifier
                    .focusRequester(requesters[4])
                    .padding(top = NuvioTheme.spacing.sm),
                title = stringResource(R.string.viewbox_anime_motion_title),
                description = stringResource(R.string.viewbox_anime_motion_subtitle),
                selected = motion,
                onClick = onToggleMotion
            )
        }
    }
}

@Composable
private fun AnimeOptionItem(
    modifier: Modifier = Modifier,
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.colors(
            containerColor = if (selected) NuvioTheme.colors.Secondary.copy(alpha = 0.2f) else NuvioTheme.colors.BackgroundCard,
            focusedContainerColor = NuvioTheme.colors.FocusBackground
        ),
        shape = CardDefaults.shape(shape = RoundedCornerShape(NuvioTheme.radii.sm))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = NuvioTheme.spacing.lg, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (selected) NuvioTheme.colors.Primary else NuvioTheme.colors.TextPrimary
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 2
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = NuvioTheme.colors.Secondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
