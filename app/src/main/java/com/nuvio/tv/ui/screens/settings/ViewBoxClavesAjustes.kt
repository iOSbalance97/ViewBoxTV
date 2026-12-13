package com.nuvio.tv.ui.screens.settings

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.castellano.ViewBoxClaves
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * ViewBox: tus claves propias de TMDB y de Trakt (Client ID). En la versión sin claves (PUBLIC) hacen falta; en la tuya
 * (PRIV) son opcionales. Un código de configuración pegado también las pone.
 */
@Composable
internal fun ViewBoxClavesFilas(enabled: Boolean) {
    var tmdb by remember { mutableStateOf(ViewBoxClaves.tmdbPropia()) }
    var trakt by remember { mutableStateOf(ViewBoxClaves.traktPropio()) }
    var editando by remember { mutableStateOf<String?>(null) }

    SettingsSectionLabel(text = "Claves propias (ViewBox)")
    SettingsActionRow(
        title = "Clave de TMDB",
        subtitle = "Para las fichas en castellano y para reconocer otras series con el mismo nombre. " +
            "Se consigue gratis en themoviedb.org → Ajustes → API.",
        value = oculta(tmdb, vieneConLaApp = ViewBoxClaves.tmdb().isNotBlank()),
        enabled = enabled,
        onClick = { editando = "tmdb" },
    )
    SettingsActionRow(
        title = "Client ID de Trakt",
        subtitle = "El de tu aplicación de Trakt (trakt.tv/oauth/applications). Al cambiarlo, vuelve a conectar Trakt.",
        value = oculta(trakt, vieneConLaApp = ViewBoxClaves.traktClientId().isNotBlank()),
        enabled = enabled,
        onClick = { editando = "trakt" },
    )

    when (editando) {
        "tmdb" -> ViewBoxClaveDialogo(
            titulo = "Clave de TMDB",
            actual = tmdb,
            onGuardar = { ViewBoxClaves.guardarTmdb(it); tmdb = it.trim(); editando = null },
            onCerrar = { editando = null },
        )
        "trakt" -> ViewBoxClaveDialogo(
            titulo = "Client ID de Trakt",
            actual = trakt,
            onGuardar = { ViewBoxClaves.guardarTrakt(it); trakt = it.trim(); editando = null },
            onCerrar = { editando = null },
        )
    }
}

private fun oculta(propia: String, vieneConLaApp: Boolean): String = when {
    propia.isNotBlank() -> if (propia.length <= 4) "••••" else "••••••${propia.takeLast(4)}"
    vieneConLaApp -> "La de la app"
    else -> "Sin poner"
}

@Composable
private fun ViewBoxClaveDialogo(
    titulo: String,
    actual: String,
    onGuardar: (String) -> Unit,
    onCerrar: () -> Unit,
) {
    var valor by remember(actual) { mutableStateOf(actual) }
    var enfocado by remember { mutableStateOf(false) }
    val foco = remember { FocusRequester() }
    val teclado = LocalSoftwareKeyboardController.current

    NuvioDialog(
        onDismiss = onCerrar,
        title = titulo,
        subtitle = "Escríbela con el teclado de la tele o con el del móvil (Google TV). Vacía = usar la de la app.",
        width = 700.dp,
    ) {
        Card(
            onClick = { foco.requestFocus() },
            modifier = Modifier.fillMaxWidth().onFocusChanged { enfocado = it.isFocused || it.hasFocus },
            colors = CardDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundElevated,
                focusedContainerColor = NuvioTheme.colors.BackgroundElevated,
            ),
            border = CardDefaults.border(
                border = Border(
                    border = androidx.compose.foundation.BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border),
                    shape = RoundedCornerShape(10.dp),
                ),
                focusedBorder = Border(
                    border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs),
                    shape = RoundedCornerShape(10.dp),
                ),
            ),
            shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
            scale = CardDefaults.scale(focusedScale = 1f),
        ) {
            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = NuvioTheme.spacing.md)) {
                BasicTextField(
                    value = valor,
                    onValueChange = { valor = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(foco)
                        .onKeyEvent { event ->
                            event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER &&
                                event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                        },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { teclado?.hide() }),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = NuvioTheme.colors.TextPrimary),
                    cursorBrush = SolidColor(if (enfocado) NuvioTheme.colors.Primary else Color.Transparent),
                    decorationBox = { campo ->
                        if (valor.isBlank()) {
                            Text(
                                text = "Pega o escribe la clave",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NuvioTheme.colors.TextTertiary,
                            )
                        }
                        campo()
                    },
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(
                onClick = onCerrar,
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundElevated,
                    contentColor = NuvioTheme.colors.TextPrimary,
                ),
            ) { Text("Cancelar") }
            Spacer(modifier = Modifier.width(NuvioTheme.spacing.sm))
            Button(
                onClick = { onGuardar("") },
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundElevated,
                    contentColor = NuvioTheme.colors.TextPrimary,
                ),
            ) { Text("Borrar") }
            Spacer(modifier = Modifier.width(NuvioTheme.spacing.sm))
            Button(
                onClick = { onGuardar(valor) },
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundCard,
                    contentColor = NuvioTheme.colors.TextPrimary,
                ),
            ) { Text("Guardar") }
        }
    }
}
