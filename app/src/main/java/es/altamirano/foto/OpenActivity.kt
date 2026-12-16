package es.altamirano.foto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import coil.Coil
import es.altamirano.foto.data.Category
import es.altamirano.foto.data.ConfigStore
import es.altamirano.foto.data.Entry
import es.altamirano.foto.data.OpenTarget
import es.altamirano.foto.ui.FotoTheme
import es.altamirano.foto.ui.MediaViewer
import es.altamirano.foto.ui.buildImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * «Abrir con FotoDroid» desde otra app: el visor de la galería con la foto o el vídeo pedido y, si se
 * sabe su carpeta, el resto de ella para pasar con el dedo. Sin borrar (no es la galería) y, si la app
 * va con bloqueo o la carpeta está oculta con bloqueo, sólo lo pedido: eso ya lo podías ver en la otra app.
 */
class OpenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Coil.setImageLoader { buildImageLoader(applicationContext) }
        val uri = intent?.data ?: run { finish(); return }
        val mime = intent?.type
        setContent {
            FotoTheme {
                var opened by remember { mutableStateOf<OpenTarget.Opened?>(null) }
                var failed by remember { mutableStateOf(false) }
                LaunchedEffect(uri) {
                    opened = withContext(Dispatchers.IO) {
                        val config = ConfigStore(filesDir).load()
                        OpenTarget.open(this@OpenActivity, uri, mime) { folder ->
                            val group = config.groups.entries.firstOrNull { folder in it.value.folders }?.let { Entry.GROUP_PREFIX + it.key }
                            val hidden = config.categoryOf(group ?: folder) == Category.HIDDEN
                            !config.settings.lockApp && !(config.settings.lockHidden && hidden)
                        }
                    }
                    failed = opened == null
                }
                val o = opened
                if (o != null) {
                    val settings = remember { ConfigStore(filesDir).load().settings }
                    // El encaje que se cambie aquí no se guarda: la galería puede estar abierta y pisaría la configuración.
                    var fit by remember { mutableStateOf(settings.videoFit) }
                    MediaViewer(o.items, o.index, loop = settings.loopVideos, placeholderPx = 320, onClose = { finish() },
                        fit = fit, onFit = { fit = it })
                } else Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    if (failed) Text("No se puede abrir este archivo", color = Color.White) else CircularProgressIndicator()
                }
            }
        }
    }
}
