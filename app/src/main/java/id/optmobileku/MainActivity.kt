package id.optmobileku

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import id.optmobileku.data.ThemeStore
import id.optmobileku.ui.OptMobilekuApp
import id.optmobileku.ui.paletteFor

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge eksplisit (targetSdk 35 memaksakannya di
        // Android 15+): bar sistem transparan mengikuti latar tema
        // tersimpan, ikon gelap di tema terang dan terang di tema
        // gelap. Pergantian tema saat aplikasi jalan ditangani
        // SideEffect di App.kt; inset ditangani sekali di root.
        val palette = paletteFor(ThemeStore.get(this))
        val paper = palette.paper.toArgb()
        val barStyle = if (palette.dark) {
            SystemBarStyle.dark(paper)
        } else {
            SystemBarStyle.light(paper, paper)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        setContent { OptMobilekuApp() }
    }
}
