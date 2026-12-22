package id.optmobileku

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import id.optmobileku.ui.KuningDirapikan
import id.optmobileku.ui.OptMobilekuApp

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        // Locale pilihan user membungkus activity (dialog sistem dan
        // resources ikut); ganti bahasa = recreate(), tanpa reinstall.
        val wrapped = LanguagePref.wrap(newBase)
        L10n.init(wrapped)
        super.attachBaseContext(wrapped)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge eksplisit (targetSdk 35 memaksakannya di
        // Android 15+): bar sistem transparan mengikuti kertas tema
        // kuning, ikon gelap. Inset ditangani sekali di root App.kt.
        val paper = KuningDirapikan.paper.toArgb()
        val barStyle = SystemBarStyle.light(paper, paper)
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        setContent { OptMobilekuApp() }
    }
}
