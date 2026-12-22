package id.optmobileku

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import id.optmobileku.ui.OptMobilekuApp
import id.optmobileku.ui.Paper

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge eksplisit (targetSdk 35 memaksakannya di
        // Android 15+): bar sistem transparan, ikon gelap di atas
        // latar krem; inset ditangani sekali di root App.kt.
        val barStyle = SystemBarStyle.light(Paper.toArgb(), Paper.toArgb())
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        setContent { OptMobilekuApp() }
    }
}
