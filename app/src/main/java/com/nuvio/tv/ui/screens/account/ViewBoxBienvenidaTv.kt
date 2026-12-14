package com.nuvio.tv.ui.screens.account

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.addon.AddonManagerViewModel
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * ViewBox: la bienvenida de la primera vez en la tele, en lugar del inicio de sesión de Nuvio. Muestra el QR de la
 * página del móvil: ahí se pega el código de configuración copiado en el iPhone y la tele crea los perfiles con sus
 * fuentes, claves y ajustes. «Continuar» sigue sin pegar nada.
 */
@Composable
fun ViewBoxBienvenidaTv(
    onBackPress: () -> Unit,
    onContinue: () -> Unit,
    viewModel: AddonManagerViewModel = hiltViewModel(),
) {
    val estado by viewModel.uiState.collectAsStateWithLifecycle()
    val focoContinuar = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        viewModel.startQrMode()
        runCatching { focoContinuar.requestFocus() }
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.stopQrMode() }
    }
    BackHandler(onBack = onBackPress)

    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF06080C)),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(64.dp),
        ) {
            Column(modifier = Modifier.widthIn(max = 560.dp)) {
                Image(
                    painter = painterResource(R.drawable.viewbox_cubo),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(120.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Bienvenido a ViewBox",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NuvioTheme.colors.TextPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "¿Ya tienes ViewBox configurado en el iPhone? Allí, en Ajustes, pulsa «Copiar mi configuración». " +
                        "Después escanea este código con el iPhone, pega lo copiado y pulsa «Aplicar en la tele»: se " +
                        "crean tus perfiles con sus fuentes, claves y ajustes. Luego conecta Trakt en cada perfil.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = NuvioTheme.colors.TextSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "ViewBox viene con la máxima calidad y el reproductor ExoPlayer. Si un vídeo no arranca, prueba " +
                        "solo con MPV. Si alguno da tirones o se para mientras lo ves, hay varias cosas que probar hasta " +
                        "que vaya bien en esta tele: cambiar de reproductor dentro del vídeo (el botón de las flechas), " +
                        "elegir otro enlace, o bajar la calidad a «Equilibrada» en Ajustes › Reproducción › Calidad en " +
                        "castellano.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary,
                )
                Spacer(modifier = Modifier.height(28.dp))
                Button(onClick = onContinue, modifier = Modifier.focusRequester(focoContinuar)) {
                    Text("Continuar")
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Si no tienes otro aparato, pulsa Continuar y configúralo aquí.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextTertiary,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val qr = estado.qrCodeBitmap
                Box(
                    modifier = Modifier
                        .size(300.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (qr != null) {
                        Image(
                            bitmap = qr.asImageBitmap(),
                            contentDescription = "Código QR",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(text = "Preparando…", color = Color.Black)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = estado.serverUrl ?: estado.error.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(300.dp),
                )
            }
        }
    }
}
