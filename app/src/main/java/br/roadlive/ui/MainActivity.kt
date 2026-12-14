package br.roadlive.ui

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import br.roadlive.diagnostics.AppLog
import br.roadlive.hud.HudEditorScreen
import br.roadlive.hud.HudLayout
import br.roadlive.location.TelemetryBus
import br.roadlive.location.TelemetryService
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { RoadLiveRoot() } }
    }
}

@Composable
fun RoadLiveRoot() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var layout by remember { mutableStateOf(HudLayout.default("Layout Live Completa")) }
    val tabs = listOf("Ao vivo", "Editor HUD", "Offline", "Diagnóstico", "Ajuda")

    // Permissões: somente localização, notificações e (opcional) microfone. NUNCA câmera.
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it[Manifest.permission.ACCESS_FINE_LOCATION] == true) TelemetryService.start(ctx)
    }
    LaunchedEffect(Unit) {
        perms.launch(arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_MEDIA_VIDEO,
        ))
    }

    Scaffold(bottomBar = {
        NavigationBar { tabs.forEachIndexed { i, t -> NavigationBarItem(tab == i, { tab = i }, { }, label = { Text(t) }) } }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> LiveTab()
                1 -> HudEditorScreen(layout) { layout = it }
                2 -> OfflineTab()
                3 -> DiagnosticsScreen()
                4 -> ManualScreen()
            }
        }
    }
}

@Composable
fun LiveTab() {
    val t by TelemetryBus.flow.collectAsState()
    Column(Modifier.padding(16.dp)) {
        Text(if (t.hasFix) "%.0f km/h".format(t.speedKmh) else "Sinal GPS Fraco/Perdido",
            style = MaterialTheme.typography.displaySmall)
        if (t.hasFix) Text(listOf(t.street, t.district, t.city).filter { it.isNotBlank() }.joinToString(" • "))
        Spacer(Modifier.height(12.dp))
        Text("Player RTSP, botão Iniciar Live e login OAuth entram aqui (ver README → o que falta).")
    }
}

@Composable
fun OfflineTab() {
    Column(Modifier.padding(16.dp)) {
        Text("Modo Offline", style = MaterialTheme.typography.titleLarge)
        Text("1) Inicie a viagem  2) Ao chegar, escolha a pasta dos clipes  3) Compilar.")
        // Tela completa: SAF OpenDocumentTree + OfflineCompiler.compile(...) com barra de progresso.
    }
}

@Composable
fun DiagnosticsScreen() {
    val ctx = LocalContext.current
    var lines by remember { mutableStateOf(AppLog.readFriendly()) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ lines = AppLog.readFriendly() }) { Text("Atualizar") }
            listOf(false to "Exportar .txt", true to "Exportar .zip").forEach { (zip, label) ->
                OutlinedButton({
                    val f = AppLog.export(zip)
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                        .setType(if (zip) "application/zip" else "text/plain")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Enviar log"))
                }) { Text(label) }
            }
        }
        LazyColumn { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall); HorizontalDivider() } }
    }
}

/** Manual offline: HTML local em assets/manual/index.html, sem internet. */
@Composable
fun ManualScreen() {
    AndroidView(factory = { c ->
        android.webkit.WebView(c).apply {
            settings.javaScriptEnabled = false
            settings.allowFileAccess = false
            loadUrl("file:///android_asset/manual/index.html")
        }
    }, modifier = Modifier.fillMaxSize())
}
