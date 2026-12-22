package id.optmobileku.ui

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Ikon Font Awesome Free Solid 6.5.2 — font dibundel lokal di
 * assets/fonts/fa-solid-900.ttf (offline, tanpa izin INTERNET).
 * Lisensi Font Awesome Free: ikon CC BY 4.0, font SIL OFL 1.1;
 * atribusi ada di layar Info dan README. Semua codepoint PUA di
 * bawah diverifikasi dari cmap font itu sendiri; varian "Filled"
 * runtuh ke glif yang sama karena FA Solid memang terisi —
 * keadaan aktif dibedakan warna/pill, bukan glif.
 */
object OptIcons {
    const val Home = "\uF015" // house
    const val HomeFilled = Home
    const val Bolt = "\uF0E7" // bolt
    const val BoltFilled = Bolt
    const val Grid = "\uF009" // table-cells-large
    const val GridFilled = Grid
    const val More = "\uF141" // ellipsis
    const val EyeOff = "\uF070" // eye-slash
    const val Eye = "\uF06E" // eye
    const val Terminal = "\uF120" // terminal
    const val Log = "\uF15C" // file-lines
    const val Info = "\uF05A" // circle-info
    const val Sliders = "\uF1DE" // sliders
    const val Check = "\uF00C" // check
    const val ChevronRight = "\uF054" // chevron-right
    const val ChevronLeft = "\uF053" // chevron-left
    const val ChevronUp = "\uF077" // chevron-up
    const val ChevronDown = "\uF078" // chevron-down
    const val Battery = "\uF242" // battery-half
    const val Lock = "\uF023" // lock
    const val LockOpen = "\uF3C1" // lock-open
    const val Warning = "\uF071" // triangle-exclamation
    const val Search = "\uF002" // magnifying-glass
    const val Xmark = "\uF00D" // xmark
    const val Refresh = "\uF021" // arrows-rotate
    const val Shield = "\uF3ED" // shield-halved
    const val Trash = "\uF2ED" // trash-can
    const val Globe = "\uF0AC" // globe
    const val Wifi = "\uF1EB" // wifi
    const val Display = "\uE163" // display
    const val Sun = "\uF185" // sun
    const val Moon = "\uF186" // moon
    const val Clock = "\uF017" // clock
    const val Bell = "\uF0F3" // bell
    const val Rotate = "\uF2F1" // rotate
    const val Activity = "\uF83E" // wave-square
    const val HeartPulse = "\uF21E" // heart-pulse
    const val Gear = "\uF013" // gear
    const val Database = "\uF1C0" // database
    const val Gamepad = "\uF11B" // gamepad
    const val Snow = "\uF2DC" // snowflake
    const val Stop = "\uF04D" // stop
    const val Play = "\uF04B" // play
    const val Rocket = "\uF135" // rocket (membuka aplikasi lain)
    const val Book = "\uF02D" // book (panduan)
    const val TextHeight = "\uF034" // text-height (skala font)
    const val Copy = "\uF0C5" // copy
    const val Share = "\uF1E0" // share-nodes
    const val Save = "\uF0C7" // floppy-disk
    const val Download = "\uF019" // download
    const val Undo = "\uF0E2" // arrow-rotate-left
    const val Wrench = "\uF7D9" // screwdriver-wrench
    const val Key = "\uF084" // key
    const val Gauge = "\uF625" // gauge-high
    const val Layers = "\uF5FD" // layer-group
    const val Language = "\uF1AB" // language
    const val History = "\uF1DA" // clock-rotate-left
}

/** Satu token ukuran ikon: judul seksi/chip sm, tombol/navbar md, kosong/hero lg. */
object OptIconSize {
    val sm = 16.dp
    val md = 20.dp
    val lg = 24.dp
}

private object FaTypeface {
    @Volatile
    private var cached: Typeface? = null

    fun get(context: Context): Typeface =
        cached ?: synchronized(this) {
            // Gagal muat font tidak boleh menjatuhkan aplikasi:
            // jatuh ke font bawaan (glif PUA tampil kosong).
            cached ?: runCatching {
                Typeface.createFromAsset(
                    context.applicationContext.assets, "fonts/fa-solid-900.ttf",
                )
            }.getOrDefault(Typeface.DEFAULT).also { cached = it }
        }
}

/**
 * Satu glif Font Awesome di kotak berukuran tetap [size]: lebar
 * advance glif FA tidak seragam, jadi kotak + center menjaga
 * kolom ikon tetap sejajar. Ukuran glif = [size] dan tidak ikut
 * membesar bersama fontScale pengguna — ikon dekoratif, label
 * dari teks pemanggil. Pemanggil yang dulu memakai
 * Modifier.size(x) kini mengoper size = x.
 */
@Composable
fun FaIcon(
    glyph: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = Ink,
    size: Dp = OptIconSize.md,
) {
    val context = LocalContext.current
    val typeface = remember { FaTypeface.get(context) }
    val density = LocalDensity.current
    val glyphSp = with(density) { size.toSp() }
    // TANPA BoxWithConstraints/SubcomposeLayout: FaIcon hidup di
    // dalam baris height(IntrinsicSize.Min) (preset, chip, tombol
    // sejajar) dan Compose melempar IllegalStateException saat
    // mengukur intrinsik SubcomposeLayout — itu akar crash v1.3.0.
    Box(
        modifier
            .size(size)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier.clearAndSetSemantics { }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            glyph,
            fontFamily = FontFamily(typeface),
            fontSize = glyphSp,
            lineHeight = glyphSp,
            color = tint,
            textAlign = TextAlign.Center,
            style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}
