package id.optmobileku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Palet soft neobrutalism Opt Mobileku (sama dengan MikroKu & RuangKlon). */
val Paper = Color(0xFFFFFDF7)
val Ink = Color(0xFF161616)
val OptYellow = Color(0xFFFFD02E)
val OptGreen = Color(0xFF2FBF71)
val OptRed = Color(0xFFFF5A5A)
val OptBlue = Color(0xFFDCEEFF)
val Muted = Color(0xFF666660)

// Token permukaan/teks turunan. Pasangan teks di atasnya terverifikasi
// kontras >= 4,5:1 untuk teks normal (dihitung rumus WCAG dari hex):
// Ink di OptRed 5,91; DisabledText di DisabledFill 5,49; Muted di
// Paper 5,68 / WarnFill 5,19 / SuccessFill 5,12; ErrorText di putih 5,62.
val WarnFill = Color(0xFFFFF3C4)
val SuccessFill = Color(0xFFDFF7E9)
val ErrorFill = Color(0xFFFFE9E9)
val ErrorFillStrong = Color(0xFFFFE0E0)
val DisabledFill = Color(0xFFDDDDD5)
val DisabledFillSoft = Color(0xFFEFEEE8)
val DisabledText = Color(0xFF55554F)
val ErrorText = Color(0xFFC62828)
val ConsoleBg = Color(0xFF14181D)
val ConsoleFg = Color(0xFFE8ECF1)
val ConsoleDim = Color(0xFF9AA5B1)
val ConsoleError = Color(0xFFFFB3B3)
val NeutralFill = Color(0xFFEEEEEE)
val SleepFill = Color(0xFFE3E8FF)

// Skema Material3 lengkap dengan token neobrutal. primary TIDAK boleh
// OptYellow: Material3 memakainya sebagai warna teks TextButton dan
// label/border fokus OutlinedTextField — kuning di atas putih hanya
// 1,47:1. Kuning tetap hidup lewat NeoButton/primaryContainer.
private val OptScheme = lightColorScheme(
    primary = Ink,
    onPrimary = OptYellow,
    primaryContainer = OptYellow,
    onPrimaryContainer = Ink,
    secondary = Color(0xFF147A44),
    onSecondary = Color.White,
    secondaryContainer = SuccessFill,
    onSecondaryContainer = Ink,
    tertiary = Color(0xFF7A5C00),
    onTertiary = Color.White,
    tertiaryContainer = WarnFill,
    onTertiaryContainer = Ink,
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF3F1E7),
    onSurfaceVariant = Muted,
    surfaceTint = Color.Transparent,
    inverseSurface = Ink,
    inverseOnSurface = Paper,
    inversePrimary = OptYellow,
    outline = Ink,
    outlineVariant = Muted,
    scrim = Ink,
    error = ErrorText,
    onError = Color.White,
    errorContainer = ErrorFill,
    onErrorContainer = Ink,
)

@Composable
fun OptMobilekuTheme(content: @Composable () -> Unit) {
    // Terang dikunci sadar: identitas kertas neobrutal belum punya
    // varian gelap yang dirancang utuh; dialog dan isi konsisten terang.
    MaterialTheme(colorScheme = OptScheme, content = content)
}

/**
 * Label yang dibacakan TalkBack: emoji/glyph dekoratif di label visual
 * tidak ikut dibacakan sebagai nama emoji. Mengembalikan null bila
 * label sudah bersih (teks visual dipakai apa adanya).
 */
fun spokenLabel(text: String): String? {
    val cleaned = text
        .filter { it.isLetterOrDigit() || it in " /()-—.,:+" }
        .replace(Regex("\\s+"), " ")
        .trim()
    return cleaned.takeIf { it.isNotEmpty() && it != text.trim() }
}

/** Judul seksi: satu gaya + peran heading untuk TalkBack. */
@Composable
fun NeoSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontWeight = FontWeight.Black,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        modifier = modifier.semantics { heading() },
    )
}

/** Kartu khas neobrutal: border tebal + bayangan offset keras. */
@Composable
fun NeoCard(
    modifier: Modifier = Modifier,
    fill: Color = Color.White,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(modifier = modifier.padding(end = 4.dp, bottom = 4.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .offset(x = 4.dp, y = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Ink)
                .clearAndSetSemantics { }
        )
        var inner = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(fill)
            .border(2.5.dp, Ink, RoundedCornerShape(14.dp))
        if (onClick != null) {
            inner = inner
                .heightIn(min = 48.dp)
                .then(
                    if (contentDescription != null) {
                        Modifier.semantics(mergeDescendants = true) {
                            this.contentDescription = contentDescription
                        }
                    } else {
                        Modifier
                    }
                )
                .clickable(role = Role.Button) { onClick() }
        }
        Column(inner.padding(12.dp), content = content)
    }
}

@Composable
fun NeoButton(
    text: String,
    modifier: Modifier = Modifier,
    fill: Color = OptYellow,
    textColor: Color = Ink,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onClick: () -> Unit
) {
    Box(modifier = modifier.padding(end = 4.dp, bottom = 4.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .offset(x = 4.dp, y = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Ink)
                .clearAndSetSemantics { }
        )
        val spoken = contentDescription ?: spokenLabel(text)
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (enabled) fill else DisabledFill)
                .border(2.5.dp, Ink, RoundedCornerShape(12.dp))
                .then(
                    if (spoken != null) {
                        Modifier.semantics(mergeDescendants = true) {
                            this.contentDescription = spoken
                        }
                    } else {
                        Modifier
                    }
                )
                // Disabled tetap clickable(enabled=false): kontrol tetap
                // ada di pohon semantics dan terumumkan nonaktif.
                .clickable(enabled = enabled, role = Role.Button) { onClick() }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                fontWeight = FontWeight.Black,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
                color = if (enabled) textColor else DisabledText,
            )
        }
    }
}

/**
 * Chip pilihan/aksi tunggal untuk semua permukaan (filter, segmen,
 * bucket, perintah cepat): target sentuh >= 48dp, status terpilih
 * terumumkan, teks terpilih tetap Ink walau nonaktif.
 * [selected] null = chip aksi biasa (peran Button), bukan pilihan.
 */
@Composable
fun NeoChip(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val fill = when {
        selected == true -> OptYellow
        !enabled -> DisabledFillSoft
        else -> Color.White
    }
    val fg = when {
        selected == true -> Ink
        enabled -> Ink
        else -> DisabledText
    }
    var m = modifier
        .heightIn(min = 48.dp)
        .clip(RoundedCornerShape(99.dp))
        .background(fill)
        .border(2.5.dp, Ink, RoundedCornerShape(99.dp))
    m = if (selected != null) {
        m.selectable(selected = selected, enabled = enabled, role = Role.RadioButton) { onClick() }
    } else {
        m.clickable(enabled = enabled, role = Role.Button) { onClick() }
    }
    Box(
        m.padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            textAlign = TextAlign.Center,
            color = fg,
            maxLines = 2,
        )
    }
}

/**
 * Saklar ON/OFF neobrutal: target >= 48dp, peran Switch, label gabungan
 * "judul, aktif/nonaktif/belum terbaca" untuk TalkBack.
 */
@Composable
fun NeoSwitchPill(
    title: String,
    on: Boolean?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    val stateText = when (on) {
        true -> "aktif"
        false -> "nonaktif"
        null -> "belum terbaca"
    }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(if (on == true) OptGreen else Color.White)
            .border(2.5.dp, Ink, RoundedCornerShape(99.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = "$title, $stateText"
            }
            .toggleable(
                value = on == true,
                enabled = enabled,
                role = Role.Switch,
            ) { onChange(!(on ?: false)) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (on == true) "ON" else "OFF",
            fontWeight = FontWeight.Black,
            fontSize = 12.5.sp,
            color = if (enabled) Ink else DisabledText,
        )
    }
}

@Composable
fun StatusDot(online: Boolean?, modifier: Modifier = Modifier) {
    val color = when (online) {
        true -> OptGreen
        false -> OptRed
        null -> Color(0xFFCCCCCC)
    }
    // Dekoratif: status yang sama sudah tertulis di teks di sebelahnya.
    Box(
        modifier
            .padding(1.dp)
            .clip(RoundedCornerShape(50))
            .background(color)
            .border(2.dp, Ink, RoundedCornerShape(50))
            .padding(4.5.dp)
            .clearAndSetSemantics { }
    )
}

/** Penanda hasil/busy diumumkan TalkBack tanpa memindah fokus. */
fun Modifier.liveResults(): Modifier = semantics { liveRegion = LiveRegionMode.Polite }

fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "-"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    return if (i == 0) "$bytes B" else String.format("%.1f %s", v, units[i])
}
