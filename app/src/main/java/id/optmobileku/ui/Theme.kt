package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Palet semantik tema tunggal Kuning Dirapikan. Seluruh permukaan UI
 * hanya merujuk token ini (lewat getter di bawah), tidak ada hex lepas
 * di komponen.
 *
 * Kontras dihitung rumus WCAG dari hex persis: semua pasangan teks
 * normal >= 4,5:1, garis kontrol (lineStrong) >= 3:1. Contoh kunci:
 * ink/paper 17,26, muted/paper 6,55, onAccent/kuning 12,20,
 * onRed/merah 5,85. Konsol tetap gelap (fg 15,0+, dim 7,1+,
 * error 10,5+).
 */
data class OptPalette(
    val paper: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val accentText: Color,
    val onAccentText: Color,
    val green: Color,
    val onGreen: Color,
    val successText: Color,
    val onSuccessText: Color,
    val red: Color,
    val onRed: Color,
    val errorText: Color,
    val onErrorText: Color,
    val blue: Color,
    val warnFill: Color,
    val successFill: Color,
    val errorFill: Color,
    val errorFillStrong: Color,
    val neutralFill: Color,
    val sleepFill: Color,
    val selectedFill: Color,
    val disabledFill: Color,
    val disabledFillSoft: Color,
    val disabledText: Color,
    val line: Color,
    val lineStrong: Color,
    val navSurface: Color,
    val navInactive: Color,
    val navPill: Color,
    val navPillInk: Color,
    val navLine: Color,
    val consoleBg: Color,
    val consoleFg: Color,
    val consoleDim: Color,
    val consoleError: Color,
    val consoleAccent: Color,
    /** Lebar garis kartu/kontrol yang tegas khas tema kuning. */
    val borderWidth: Dp,
    /** Bayangan offset keras tanda tangan tema kuning (tombol utama/preset). */
    val hardShadow: Boolean,
)

/** Palet satu-satunya: Kuning Dirapikan. */
val KuningDirapikan = OptPalette(
    paper = Color(0xFFFFFBEB),
    card = Color(0xFFFFFFFF),
    ink = Color(0xFF191713),
    muted = Color(0xFF5F5B4E),
    accent = Color(0xFFFFD02E),
    onAccent = Color(0xFF191713),
    accentText = Color(0xFF7A5C00),
    onAccentText = Color(0xFFFFFFFF),
    green = Color(0xFF2FBF71),
    onGreen = Color(0xFF191713),
    successText = Color(0xFF147A44),
    onSuccessText = Color(0xFFFFFFFF),
    red = Color(0xFFFF5A5A),
    onRed = Color(0xFF191713),
    errorText = Color(0xFFC62828),
    onErrorText = Color(0xFFFFFFFF),
    blue = Color(0xFFDCEEFF),
    warnFill = Color(0xFFFFE3A3),
    successFill = Color(0xFFDFF7E9),
    errorFill = Color(0xFFFFE9E9),
    errorFillStrong = Color(0xFFFFE0E0),
    neutralFill = Color(0xFFF3EFE0),
    sleepFill = Color(0xFFE3E8FF),
    selectedFill = Color(0xFFFFF3C4),
    disabledFill = Color(0xFFE3DFD2),
    disabledFillSoft = Color(0xFFF1EEE2),
    disabledText = Color(0xFF403F38),
    line = Color(0xFF191713),
    lineStrong = Color(0xFF191713),
    navSurface = Color(0xFFFFFFFF),
    navInactive = Color(0xFF5F5B4E),
    navPill = Color(0xFFFFD02E),
    navPillInk = Color(0xFF191713),
    navLine = Color(0xFF191713),
    consoleBg = Color(0xFF14181D),
    consoleFg = Color(0xFFE8ECF1),
    consoleDim = Color(0xFF9AA5B1),
    consoleError = Color(0xFFFFB3B3),
    consoleAccent = Color(0xFFFFD02E),
    borderWidth = 1.5.dp,
    hardShadow = true,
)

/** Skala radius resmi: kartu 24, kontrol 16, field 14, chip 99, sheet 28, kotak ikon 12. */
object OptRadius {
    val card = 24.dp
    val control = 16.dp
    val field = 14.dp
    val chip = 99.dp
    val sheet = 28.dp
    val iconBox = 12.dp
}

/** Skala spacing resmi kelipatan 4: antar seksi 28, antar kartu 16, dalam kartu 12/16, gutter layar 16. */
object OptSpace {
    val section = 28.dp
    val cardGap = 16.dp
    val inner = 12.dp
    val innerLarge = 16.dp
    val screen = 16.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 28.dp
}

/**
 * Skala ukuran teks yang benar-benar dipakai layar (bukan dokumen
 * mati): caption untuk label kecil, secondary untuk deskripsi,
 * body untuk isi utama. Semua literal fontSize di ui/ merujuk sini
 * agar menyetel hierarki cukup di satu tempat.
 */
object OptType {
    val caption = 12.sp
    val secondary = 13.sp
    val body = 14.5.sp
    val bodyLarge = 15.sp
    val title = 16.sp
    val titleLarge = 18.sp
    val headline = 21.sp
    val display = 26.sp
}

val LocalOptPalette = staticCompositionLocalOf { KuningDirapikan }

// Token dipertahankan sebagai getter dari palet tunggal agar
// seluruh permukaan konsisten tanpa hex lepas di komponen.
val Paper: Color
    @Composable get() = LocalOptPalette.current.paper
val CardSurface: Color
    @Composable get() = LocalOptPalette.current.card
val Ink: Color
    @Composable get() = LocalOptPalette.current.ink
val OptYellow: Color
    @Composable get() = LocalOptPalette.current.accent
val OnAccent: Color
    @Composable get() = LocalOptPalette.current.onAccent
val OptGreen: Color
    @Composable get() = LocalOptPalette.current.green
val OptRed: Color
    @Composable get() = LocalOptPalette.current.red
val OnRed: Color
    @Composable get() = LocalOptPalette.current.onRed
val OptBlue: Color
    @Composable get() = LocalOptPalette.current.blue
val Muted: Color
    @Composable get() = LocalOptPalette.current.muted
val WarnFill: Color
    @Composable get() = LocalOptPalette.current.warnFill
val SuccessFill: Color
    @Composable get() = LocalOptPalette.current.successFill
val ErrorFill: Color
    @Composable get() = LocalOptPalette.current.errorFill
val ErrorFillStrong: Color
    @Composable get() = LocalOptPalette.current.errorFillStrong
val DisabledFill: Color
    @Composable get() = LocalOptPalette.current.disabledFill
val DisabledFillSoft: Color
    @Composable get() = LocalOptPalette.current.disabledFillSoft
val DisabledText: Color
    @Composable get() = LocalOptPalette.current.disabledText
val ErrorText: Color
    @Composable get() = LocalOptPalette.current.errorText
val ConsoleBg: Color
    @Composable get() = LocalOptPalette.current.consoleBg
val ConsoleFg: Color
    @Composable get() = LocalOptPalette.current.consoleFg
val ConsoleDim: Color
    @Composable get() = LocalOptPalette.current.consoleDim
val ConsoleError: Color
    @Composable get() = LocalOptPalette.current.consoleError
val ConsoleAccent: Color
    @Composable get() = LocalOptPalette.current.consoleAccent
val NeutralFill: Color
    @Composable get() = LocalOptPalette.current.neutralFill
val SleepFill: Color
    @Composable get() = LocalOptPalette.current.sleepFill
val SelectedFill: Color
    @Composable get() = LocalOptPalette.current.selectedFill
val Line: Color
    @Composable get() = LocalOptPalette.current.line
val LineStrong: Color
    @Composable get() = LocalOptPalette.current.lineStrong

// Skema Material3 lengkap tema kuning. primary TIDAK boleh warna aksen
// isian: Material3 memakainya sebagai warna teks TextButton dan
// label/border fokus OutlinedTextField, jadi primary = accentText
// yang lolos kontras teks; aksen isian hidup lewat komponen sendiri
// dan primaryContainer.
private fun schemeFor(p: OptPalette) = lightColorScheme(
    primary = p.accentText,
    onPrimary = p.onAccentText,
    primaryContainer = p.accent,
    onPrimaryContainer = p.onAccent,
    secondary = p.successText,
    onSecondary = p.onSuccessText,
    secondaryContainer = p.successFill,
    onSecondaryContainer = p.ink,
    tertiary = p.accentText,
    onTertiary = p.onAccentText,
    tertiaryContainer = p.blue,
    onTertiaryContainer = p.ink,
    background = p.paper,
    onBackground = p.ink,
    surface = p.card,
    onSurface = p.ink,
    surfaceVariant = p.neutralFill,
    onSurfaceVariant = p.muted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = p.paper,
    surfaceContainerLow = p.card,
    surfaceContainer = p.neutralFill,
    surfaceContainerHigh = p.card,
    surfaceContainerHighest = p.card,
    inverseSurface = p.ink,
    inverseOnSurface = p.paper,
    inversePrimary = p.accent,
    outline = p.lineStrong,
    outlineVariant = p.line,
    scrim = p.ink,
    error = p.errorText,
    onError = p.onErrorText,
    errorContainer = p.errorFill,
    onErrorContainer = p.ink,
)

// Skala tipografi sistem: font bawaan HP (tanpa bundel font agar APK
// ramping dan tidak ada izin INTERNET untuk unduh font), hierarki
// dari ukuran + bobot + tracking. Semua sp: hormati font-scale user.
private val OptTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 28.sp, lineHeight = 34.sp,
        fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp, lineHeight = 28.sp,
        fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontSize = OptType.headline, lineHeight = 27.sp,
        fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontSize = OptType.titleLarge, lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontSize = OptType.title, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(fontSize = OptType.bodyLarge, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = OptType.body, lineHeight = 21.sp),
    bodySmall = TextStyle(
        fontSize = OptType.secondary, lineHeight = 18.sp, letterSpacing = 0.1.sp,
    ),
    labelLarge = TextStyle(
        fontSize = OptType.bodyLarge, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = OptType.secondary, lineHeight = 18.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontSize = OptType.caption, lineHeight = 18.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
    ),
)

@Composable
fun OptMobilekuTheme(content: @Composable () -> Unit) {
    val palette = KuningDirapikan
    CompositionLocalProvider(LocalOptPalette provides palette) {
        MaterialTheme(
            colorScheme = schemeFor(palette),
            typography = OptTypography,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(OptRadius.iconBox),
                small = RoundedCornerShape(OptRadius.field),
                medium = RoundedCornerShape(OptRadius.control),
                large = RoundedCornerShape(OptRadius.card),
                extraLarge = RoundedCornerShape(OptRadius.sheet),
            ),
            content = content,
        )
    }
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

/**
 * Kotak ikon SATU ukuran untuk semua baris/judul sejenis (v1.2.1):
 * 36dp, ikon 20dp, radius 12, isian kuning muda. Aturan konsistensi:
 * kelompok sejenis SEMUA berikon kotak ini atau semua tanpa ikon —
 * tidak ada lagi sebagian ada sebagian tidak.
 */
@Composable
fun NeoIconBox(
    icon: String,
    modifier: Modifier = Modifier,
    boxSize: Dp = 36.dp,
    iconSize: Dp = OptIconSize.md,
    fill: Color = WarnFill,
    tint: Color = Ink,
) {
    Box(
        modifier
            .size(boxSize)
            .clip(RoundedCornerShape(OptRadius.iconBox))
            .background(fill)
            .border(1.dp, Ink.copy(alpha = 0.14f), RoundedCornerShape(OptRadius.iconBox))
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        FaIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize), size = iconSize)
    }
}

/** Judul seksi: kotak ikon 28dp + overline; semua seksi berikon sama. */
@Composable
fun NeoSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    color: Color? = null,
    icon: String? = null,
) {
    Row(
        modifier.semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) NeoIconBox(icon, boxSize = 28.dp, iconSize = OptIconSize.sm)
        Text(
            text,
            color = color ?: Muted,
            fontWeight = FontWeight.ExtraBold,
            fontSize = OptType.caption,
            lineHeight = 16.sp,
            letterSpacing = 0.4.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** Subjudul di dalam kartu: kotak ikon 36 + judul + deskripsi sejajar. */
@Composable
fun NeoSubTitle(
    icon: String,
    title: String,
    desc: String? = null,
) {
    Row(verticalAlignment = Alignment.Top) {
        NeoIconBox(icon)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = OptType.title, lineHeight = 20.sp)
            if (desc != null) {
                Text(
                    desc, color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * Permukaan kartu bersama radius 20dp, dua jenjang berat visual:
 * kartu biasa bergaris tipis tembus pandang tanpa bayangan agar layar
 * panjang tidak ramai; [emphasis] (hero, hasil, peringatan penting)
 * bergaris tegas 1,5dp + bayangan lembut. Kuning tetap identitas
 * lewat isian, bukan lewat garis di semua kartu.
 */
@Composable
fun Modifier.optCardSurface(
    fill: Color,
    radius: Dp = OptRadius.card,
    emphasis: Boolean = false,
): Modifier {
    val p = LocalOptPalette.current
    val shape = RoundedCornerShape(radius)
    val base = if (emphasis) {
        this.shadow(
            elevation = 3.dp,
            shape = shape,
            clip = false,
            ambientColor = p.ink.copy(alpha = 0.10f),
            spotColor = p.ink.copy(alpha = 0.16f),
        )
    } else {
        this
    }
    return base
        .clip(shape)
        .background(fill)
        .border(
            if (emphasis) p.borderWidth else 1.dp,
            if (emphasis) p.line else p.ink.copy(alpha = 0.14f),
            shape,
        )
}

/** Skala tekan halus 0,98 selama ditekan (120ms), tanpa lompat layout. */
@Composable
private fun Modifier.pressScale(interactionSource: MutableInteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "pressScale",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Cincin fokus keyboard/D-pad: terlihat tanpa mengubah layout. */
@Composable
private fun Modifier.optFocusRing(
    interactionSource: MutableInteractionSource,
    radius: Dp = OptRadius.control,
): Modifier {
    val focused by interactionSource.collectIsFocusedAsState()
    val p = LocalOptPalette.current
    return if (focused) {
        this.border(2.5.dp, p.accentText, RoundedCornerShape(radius))
    } else {
        this
    }
}

/** Kartu premium: radius 20dp, garis halus, bayangan lembut. */
@Composable
fun NeoCard(
    modifier: Modifier = Modifier,
    fill: Color = CardSurface,
    emphasis: Boolean = false,
    compact: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    var inner = modifier
        .fillMaxWidth()
        .optCardSurface(fill, emphasis = emphasis)
    if (onClick != null) {
        inner = inner
            .heightIn(min = 48.dp)
            .pressScale(interactionSource)
            .optFocusRing(interactionSource, OptRadius.card)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        this.contentDescription = contentDescription
                    }
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
            ) { onClick() }
    }
    Column(
        inner.padding(
            horizontal = if (compact) 14.dp else 16.dp,
            vertical = if (compact) 12.dp else 16.dp,
        ),
        content = content,
    )
}

/**
 * Tombol 52dp radius 16dp. Warna teks otomatis mengikuti isian
 * (aksen/merah/hijau punya pasangan teksnya sendiri);
 * [textColor] eksplisit tetap dihormati. Offset keras hanya tombol
 * utama (isian aksen); tombol lain bayangan lembut.
 */
@Composable
fun NeoButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    fill: Color = OptYellow,
    textColor: Color? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    fillWidth: Boolean = true,
    contentDescription: String? = null,
    onClick: () -> Unit
) {
    val p = LocalOptPalette.current
    val effectiveEnabled = enabled && !busy
    val hard = false // offset keras khusus preset aktif & navbar
    val resolvedText = textColor ?: when (fill) {
        p.accent -> p.onAccent
        p.red -> p.onRed
        p.green -> p.onGreen
        else -> p.ink
    }
    val interactionSource = remember { MutableInteractionSource() }
    val spoken = contentDescription ?: spokenLabel(text)
    Box(
        modifier = modifier.padding(
            end = if (hard) 3.dp else 0.dp,
            bottom = if (hard) 3.dp else 0.dp,
        )
    ) {
        if (hard) {
            Box(
                Modifier
                    .matchParentSize()
                    .offset(x = 3.dp, y = 3.dp)
                    .clip(RoundedCornerShape(OptRadius.control))
                    .background(p.ink)
                    .clearAndSetSemantics { }
            )
        }
        Box(
            Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = 48.dp)
                .pressScale(interactionSource)
                .then(
                    if (hard) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            elevation = if (effectiveEnabled && fill == p.accent) 4.dp else 1.dp,
                            shape = RoundedCornerShape(OptRadius.control),
                            clip = false,
                            ambientColor = p.ink.copy(alpha = 0.10f),
                            spotColor = p.ink.copy(alpha = 0.16f),
                        )
                    }
                )
                .clip(RoundedCornerShape(OptRadius.control))
                .background(if (effectiveEnabled || busy) fill else p.disabledFill)
                .border(
                    if (effectiveEnabled || busy) p.borderWidth else 1.dp,
                    if (effectiveEnabled || busy) p.lineStrong else p.line,
                    RoundedCornerShape(OptRadius.control),
                )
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
                .optFocusRing(interactionSource)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = effectiveEnabled,
                    role = Role.Button,
                ) { onClick() }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (busy) NeoSpinner(size = 18.dp)
                else if (icon != null) FaIcon(
                    icon, contentDescription = null,
                    tint = if (effectiveEnabled || busy) resolvedText else p.disabledText,
                    modifier = Modifier.size(OptIconSize.md).clearAndSetSemantics { },
                )
                Text(
                    text,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = OptType.bodyLarge,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    color = if (effectiveEnabled || busy) resolvedText else p.disabledText,
                )
            }
        }
    }
}

/**
 * Chip pilihan/aksi tunggal untuk semua permukaan (filter, segmen,
 * bucket, perintah cepat): visual pill 35dp terpisah dari target
 * sentuh 48dp, label satu baris (dua baris saat font besar agar
 * tidak terpotong ellipsis), tanpa slot
 * centang yang memakan lebar label (terpilih = isian + garis +
 * semantics RadioButton). [selected] null = chip aksi (Button).
 */
@Composable
fun NeoChip(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    enabled: Boolean = true,
    icon: String? = null,
    onClick: () -> Unit,
) {
    val p = LocalOptPalette.current
    val targetFill = when {
        !enabled && selected == true -> p.disabledFill
        !enabled -> p.disabledFillSoft
        selected == true -> p.accent
        else -> p.card
    }
    val fill by animateColorAsState(
        targetValue = targetFill,
        animationSpec = tween(durationMillis = 150),
        label = "chipFill",
    )
    val fg = when {
        !enabled -> p.disabledText
        selected == true -> p.onAccent
        else -> p.ink
    }
    val interactionSource = remember { MutableInteractionSource() }
    var m = modifier
        .heightIn(min = 48.dp)
        .pressScale(interactionSource)
        .optFocusRing(interactionSource, OptRadius.chip)
    m = if (selected != null) {
        m.selectable(
            selected = selected, enabled = enabled,
            interactionSource = interactionSource, indication = null,
            role = Role.RadioButton,
        ) { onClick() }
    } else {
        m.clickable(
            interactionSource = interactionSource, indication = null,
            enabled = enabled, role = Role.Button,
        ) { onClick() }
    }
    // Kolom weight memaksa minWidth = lebar kolom: pill mengisi
    // kolom. FlowRow/baris gulir minWidth 0: pill selebar label.
    // TANPA BoxWithConstraints: chip hidup di baris
    // height(IntrinsicSize.Min) dan intrinsik SubcomposeLayout
    // melempar IllegalStateException (akar crash v1.3.0).
    Box(m, contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .layout { measurable, constraints ->
                    val fillColumn = constraints.minWidth > 0 && constraints.hasBoundedWidth
                    val c = if (fillColumn) {
                        constraints.copy(minWidth = constraints.maxWidth)
                    } else {
                        constraints
                    }
                    val placeable = measurable.measure(c)
                    layout(placeable.width, placeable.height) {
                        placeable.place(0, 0)
                    }
                }
                .heightIn(min = 35.dp)
                .clip(RoundedCornerShape(OptRadius.chip))
                .background(fill)
                .border(
                    if (selected == true || selected == null) p.borderWidth else 1.dp,
                    if (enabled) p.lineStrong else p.line,
                    RoundedCornerShape(OptRadius.chip),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                FaIcon(
                    icon, contentDescription = null, tint = fg,
                    modifier = Modifier.size(OptIconSize.sm).clearAndSetSemantics { },
                    size = OptIconSize.sm,
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label,
                fontWeight = FontWeight.SemiBold,
                fontSize = OptType.secondary,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center,
                color = fg,
                maxLines = if (optWideFont()) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Saklar ON/OFF: target >= 48dp, peran Switch, label gabungan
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
    val p = LocalOptPalette.current
    val stateText = when (on) {
        true -> L10n.s(R.string.theme_aktif_6d4412)
        false -> L10n.s(R.string.theme_nonaktif)
        null -> L10n.s(R.string.app_belum_terbaca_475067)
    }
    val interactionSource = remember { MutableInteractionSource() }
    val trackFill by animateColorAsState(
        targetValue = when {
            !enabled -> p.disabledFill
            on == true -> p.green
            on == false -> p.neutralFill
            else -> p.disabledFillSoft
        },
        animationSpec = tween(durationMillis = 150),
        label = "switchTrack",
    )
    // Lebar tetap di kedua bahasa/state: kolom kanan tidak bergeser.
    // Thumb bergeser memberi penanda posisi, bukan warna saja.
    val thumbOffset by animateDpAsState(
        targetValue = when (on) {
            true -> 22.dp
            false -> 2.dp
            null -> 12.dp
        },
        animationSpec = tween(durationMillis = 180),
        label = "switchThumb",
    )
    Row(
        modifier
            .heightIn(min = 48.dp)
            .optFocusRing(interactionSource, OptRadius.chip)
            .semantics(mergeDescendants = true) {
                contentDescription = "$title, $stateText"
            }
            .toggleable(
                value = on == true,
                enabled = enabled && on != null,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
            ) { on?.let { onChange(!it) } }
            .padding(horizontal = 2.dp, vertical = 0.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            when (on) {
                true -> L10n.s(R.string.appmgr_aktif_81c335)
                false -> L10n.s(R.string.app_mati_8dfba9)
                null -> "?"
            },
            fontWeight = FontWeight.ExtraBold,
            fontSize = OptType.caption,
            lineHeight = 15.sp,
            color = if (enabled && on != null) p.ink else p.disabledText,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(36.dp).height(28.dp).wrapContentHeight(Alignment.CenterVertically),
        )
        Box(
            Modifier
                .size(width = 48.dp, height = 28.dp)
                .clip(RoundedCornerShape(OptRadius.chip))
                .background(trackFill)
                .border(
                    if (enabled && on != null) p.borderWidth else 1.dp,
                    if (enabled && on != null) p.lineStrong else p.line,
                    RoundedCornerShape(OptRadius.chip),
                )
                .clearAndSetSemantics { },
        ) {
            Box(
                Modifier
                    .offset(x = thumbOffset, y = 2.dp)
                    .size(24.dp)
                    .clip(RoundedCornerShape(OptRadius.chip))
                    .background(if (enabled && on != null) p.card else p.disabledFillSoft)
                    .border(1.5.dp, if (enabled && on != null) p.lineStrong else p.line, RoundedCornerShape(OptRadius.chip)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when (on) { true -> "✓"; false -> "×"; null -> "?" },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = OptType.secondary,
                    color = if (enabled && on != null) p.ink else p.disabledText,
                )
            }
        }
    }
}

@Composable
fun StatusDot(online: Boolean?, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    val p = LocalOptPalette.current
    val color = when (online) {
        true -> p.green
        false -> p.red
        null -> p.disabledText
    }
    // Dekoratif: status yang sama sudah tertulis di teks di sebelahnya.
    // Garis tinta 1,5dp menjaga titik terbaca di atas isian apa pun,
    // bukan mengandalkan beda merah/hijau saja.
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(50))
            .background(color)
            .border(1.5.dp, p.lineStrong, RoundedCornerShape(50))
            .clearAndSetSemantics { }
    )
}

/** Penanda hasil/busy diumumkan TalkBack tanpa memindah fokus. */
fun Modifier.liveResults(): Modifier = semantics { liveRegion = LiveRegionMode.Polite }

fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "-"
    val units = arrayOf(L10n.s(R.string.theme_b_9d5ed6), L10n.s(R.string.theme_kb_ab57fd), L10n.s(R.string.theme_mb_8d8fcc), L10n.s(R.string.theme_gb_79cba1), L10n.s(R.string.theme_tb_ff8844))
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    return if (i == 0) L10n.s(R.string.appmgr_b_6bce04, bytes) else String.format(L10n.locale(), "%.1f %s", v, units[i])
}

/** Garis pemisah antar-baris di dalam satu kartu kelompok. */
@Composable
fun NeoDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalOptPalette.current.ink.copy(alpha = 0.12f))
            .clearAndSetSemantics { }
    )
}

/**
 * Banner tipis satu pola untuk keadaan "mode lihat saja"/peringatan
 * ringan: tidak memakan kartu besar, isi layar tetap bisa ditelusuri.
 */
@Composable
fun NeoBanner(text: String, fill: Color = WarnFill, dot: Boolean? = false, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OptRadius.control))
            .background(fill)
            .border(
                LocalOptPalette.current.borderWidth, Line,
                RoundedCornerShape(OptRadius.control),
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            StatusDot(dot)
            Spacer(Modifier.width(10.dp))
        }
        Text(text, fontSize = OptType.body, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Badge label non-interaktif satu pola (tier risiko, status shell,
 * fallback): tinggi 23dp, jelas lebih kecil dari chip tombol agar
 * tidak terbaca bisa diketuk.
 */
@Composable
fun NeoBadge(text: String, fill: Color = NeutralFill) {
    val spoken = spokenLabel(text)
    Box(
        Modifier
            .clip(RoundedCornerShape(OptRadius.chip))
            .background(fill)
            .border(1.dp, LineStrong, RoundedCornerShape(OptRadius.chip))
            .then(
                if (spoken != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        contentDescription = spoken
                    }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text, fontSize = OptType.caption, lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Nama lama badge status; satu implementasi dengan [NeoBadge]. */
@Composable
fun NeoStatusChip(text: String, fill: Color = NeutralFill) = NeoBadge(text, fill)

/**
 * Baris saklar tunggal semua seksi: ikon sejajar baris judul
 * (Alignment.Top), bukan melayang di tengah kolom deskripsi.
 */
@Composable
fun NeoToggleRow(
    icon: String?,
    title: String,
    desc: String,
    on: Boolean?,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.Top) {
        if (icon != null) {
            NeoIconBox(icon)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = OptType.title, lineHeight = 20.sp)
            Text(
                desc, color = Muted, fontSize = OptType.secondary, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (on == null) {
                Text(
                    L10n.s(R.string.app_status_belum_terbaca_8df63f),
                    fontSize = OptType.secondary, lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        NeoSwitchPill(
            title = title, on = on, enabled = enabled, onChange = onChange,
            modifier = Modifier.align(Alignment.Top),
        )
    }
}

/** Penjaga reflow seragam: font pengguna besar -> grup kolom disusun ulang. */
@Composable
fun optWideFont(): Boolean = LocalConfiguration.current.fontScale >= 1.3f

/** Ellipsis tengah untuk nama teknis panjang: ekor pembeda tetap terbaca. */
fun middleEllipsis(text: String, maxChars: Int = 33): String {
    if (text.length <= maxChars) return text
    val head = (maxChars - 1) * 19 / 32
    val tail = maxChars - 1 - head
    return text.take(head) + "…" + text.takeLast(tail)
}

/**
 * Keadaan kosong satu pola: judul, satu kalimat penjelas, dan satu
 * aksi berikutnya bila ada — bukan teks redup telanjang.
 */
@Composable
fun NeoEmptyState(
    title: String,
    desc: String,
    icon: String = OptIcons.Info,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
) {
    NeoCard(fill = NeutralFill) {
        NeoIconBox(icon)
        Spacer(Modifier.height(OptSpace.sm))
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = OptType.title, lineHeight = 21.sp)
        Text(
            desc, color = Muted, fontSize = OptType.body, lineHeight = 20.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(OptSpace.md))
            NeoButton(actionLabel, fill = CardSurface, enabled = actionEnabled) { onAction() }
        }
    }
}

/**
 * Pemilih segmen satu pola (Rahasia, Log): segmen sama lebar,
 * status terpilih selalu fill aksen; label boleh dua baris saat
 * font-scale besar, tidak terpotong.
 */
@Composable
fun NeoSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    if (optWideFont() && options.size >= 3) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.chunked(2).forEachIndexed { row, chunk ->
                Row(
                    Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    chunk.forEachIndexed { col, label ->
                        val i = row * 2 + col
                        NeoChip(
                            label = label,
                            selected = selected == i,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) { onSelect(i) }
                    }
                    if (chunk.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        return
    }
    Row(
        Modifier.height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEachIndexed { i, label ->
            NeoChip(
                label = label,
                selected = selected == i,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) { onSelect(i) }
        }
    }
}

/**
 * Lipatan satu pola untuk Info/Lanjutan: kepala kartu 56dp yang bisa
 * diketuk (peran Button, status terbuka terumumkan), isi di bawahnya
 * di luar kartu agar tidak ada kartu bersarang.
 */
@Composable
fun NeoAccordion(
    title: String,
    expanded: Boolean,
    icon: String? = null,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .pressScale(interactionSource)
                .optCardSurface(CardSurface)
                .optFocusRing(interactionSource, OptRadius.card)
                .semantics(mergeDescendants = true) {
                    contentDescription = title +
                        if (expanded) L10n.s(R.string.theme_terbuka_ketuk_untuk_menutup_18ad17)
                        else L10n.s(R.string.theme_tertutup_ketuk_untuk_membuka_07846c)
                }
                .clickable(interactionSource = interactionSource, indication = null, role = Role.Button) { onToggle() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (icon != null) NeoIconBox(icon)
            Text(
                title,
                fontWeight = FontWeight.SemiBold,
                fontSize = OptType.title,
                lineHeight = 20.sp,
                modifier = Modifier.weight(1f).padding(top = 8.dp),
            )
            val chevronRotation by animateFloatAsState(
                targetValue = if (expanded) 90f else 0f,
                animationSpec = tween(durationMillis = 180),
                label = "accordionChevron",
            )
            FaIcon(
                OptIcons.ChevronRight,
                contentDescription = null,
                tint = Muted,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .size(OptIconSize.md)
                    .graphicsLayer { rotationZ = chevronRotation }
                    .clearAndSetSemantics { },
            )
        }
        if (expanded) {
            Column(
                Modifier.padding(top = 12.dp),
                content = content,
            )
        }
    }
}

/** Spinner busy satu pola: tinta di atas isian apa pun, bukan ungu bawaan. */
@Composable
fun NeoSpinner(modifier: Modifier = Modifier, size: Dp = 18.dp) {
    CircularProgressIndicator(
        modifier = modifier.size(size).clearAndSetSemantics { },
        color = Ink,
        strokeWidth = 2.5.dp,
    )
}

/**
 * Dialog satu pola tema kuning pengganti AlertDialog polos di semua
 * permukaan: isian kartu, garis tinta 1,5dp, radius 20dp, judul
 * titleMedium, isi bodyMedium yang bisa digulir (tinggi maks 60%
 * layar, tombol selalu terlihat walau font-scale besar/landscape).
 * Tombol Batal (dismiss) di kiri, aksi di kanan, keduanya >= 52dp;
 * fokus awal TalkBack ke Batal agar aksi destruktif tidak terketuk
 * refleks. Slot tombol diisi [NeoDialogButton].
 */
@Composable
fun NeoDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val p = LocalOptPalette.current
    val dismissFocus = remember { FocusRequester() }
    val config = LocalConfiguration.current
    val maxDialogHeight = (config.screenHeightDp * 0.92f).dp
    val stackButtons = config.screenWidthDp < 340 || config.fontScale >= 1.3f
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .heightIn(max = maxDialogHeight)
                .clip(RoundedCornerShape(OptRadius.card))
                .background(p.card)
                .border(p.borderWidth, p.lineStrong, RoundedCornerShape(OptRadius.card))
                .padding(16.dp),
        ) {
            CompositionLocalProvider(
                LocalTextStyle provides MaterialTheme.typography.titleMedium,
            ) {
                Box(Modifier.semantics { heading() }) { title() }
            }
            Spacer(Modifier.height(OptSpace.md))
            CompositionLocalProvider(
                LocalTextStyle provides MaterialTheme.typography.bodyMedium,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) { text() }
            }
            Spacer(Modifier.height(OptSpace.lg))
            if (dismissButton != null) {
                LaunchedEffect(Unit) {
                    runCatching { dismissFocus.requestFocus() }
                }
            }
            if (stackButtons && dismissButton != null) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.fillMaxWidth()) { confirmButton() }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(dismissFocus),
                    ) { dismissButton() }
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dismissButton != null) {
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .focusRequester(dismissFocus),
                            contentAlignment = Alignment.Center,
                        ) { dismissButton() }
                    }
                    Box(
                        Modifier.weight(1f).fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) { confirmButton() }
                }
            }
        }
    }
}

/**
 * Tombol dialog >= 52dp berisian: aksi utama kuning, destruktif
 * merah, Batal isian putih — target besar dan beda warna dari
 * tetangganya, tidak lagi TextButton kecil.
 */
@Composable
fun NeoDialogButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    danger: Boolean = false,
    content: @Composable () -> Unit,
) {
    val p = LocalOptPalette.current
    val fill = when {
        !enabled -> p.disabledFill
        danger -> p.red
        primary -> p.accent
        else -> p.card
    }
    val fg = when {
        !enabled -> p.disabledText
        danger -> p.onRed
        primary -> p.onAccent
        else -> p.ink
    }
    val interactionSource = remember { MutableInteractionSource() }
    // Tanpa fillMaxHeight: di susunan bertumpuk (layar sempit/font
    // besar) fillMaxHeight mengambil tinggi maks dialog dan tombol
    // mengembang raksasa; tinggi cukup heightIn(min = 52dp).
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .pressScale(interactionSource)
            .optFocusRing(interactionSource)
            .clip(RoundedCornerShape(OptRadius.control))
            .background(fill)
            .border(
                if (enabled) p.borderWidth else 1.dp,
                if (enabled) p.lineStrong else p.line,
                RoundedCornerShape(OptRadius.control),
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
            ) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides TextStyle(
                fontSize = OptType.bodyLarge,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                textAlign = TextAlign.Center,
            ),
        ) { content() }
    }
}

/**
 * Kolom teks satu pola: radius field 14dp, garis diam tinta 1,5dp,
 * garis fokus accentText, isian kartu — menyatu dengan bahasa kartu
 * kuning, bukan bentuk bawaan Material.
 */
@Composable
fun NeoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    errorText: String? = null,
    supportingText: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    textStyle: TextStyle = LocalTextStyle.current,
) {
    val p = LocalOptPalette.current
    OutlinedTextField(
        textStyle = textStyle,
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.heightIn(min = 52.dp),
        label = label,
        placeholder = placeholder,
        singleLine = singleLine,
        enabled = enabled,
        readOnly = readOnly,
        isError = errorText != null,
        supportingText = when {
            errorText != null -> ({ Text(errorText, modifier = Modifier.liveResults()) })
            supportingText != null -> ({ Text(supportingText) })
            else -> null
        },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        shape = RoundedCornerShape(OptRadius.field),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = p.accentText,
            unfocusedBorderColor = p.lineStrong,
            disabledBorderColor = p.ink.copy(alpha = 0.3f),
            focusedContainerColor = p.card,
            unfocusedContainerColor = p.card,
            disabledContainerColor = p.disabledFillSoft,
            focusedLabelColor = p.accentText,
            unfocusedLabelColor = p.muted,
            disabledLabelColor = p.disabledText,
            focusedTextColor = p.ink,
            unfocusedTextColor = p.ink,
            disabledTextColor = p.disabledText,
            focusedPlaceholderColor = p.muted,
            unfocusedPlaceholderColor = p.muted,
            disabledPlaceholderColor = p.disabledText,
            errorBorderColor = p.errorText,
            errorLabelColor = p.errorText,
            errorSupportingTextColor = p.errorText,
            errorCursorColor = p.errorText,
            errorContainerColor = p.errorFill,
            cursorColor = p.accentText,
        ),
    )
}

/**
 * Baris chip gulir mendatar full-bleed: menembus gutter layar 16dp
 * sampai tepi, padding tepi 16dp di dalam guliran, gradasi pudar
 * dua sisi mengikuti arah gulir — chip terpotong di tepi layar
 * terbaca sebagai isyarat gulir, bukan cacat.
 */
@Composable
fun NeoChipScrollRow(
    fadeColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scrollState = rememberScrollState()
    Box(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .layout { measurable, constraints ->
                val gutter = 16.dp.roundToPx()
                val placeable = measurable.measure(
                    constraints.copy(
                        minWidth = 0,
                        maxWidth = constraints.maxWidth + gutter * 2,
                    ),
                )
                layout(constraints.maxWidth, placeable.height) {
                    placeable.place(-gutter, 0)
                }
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
        if (scrollState.canScrollBackward) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(24.dp)
                    .fillMaxHeight()
                    .background(
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            listOf(fadeColor, fadeColor.copy(alpha = 0f)),
                        ),
                    )
                    .clearAndSetSemantics { },
            )
        }
        if (scrollState.canScrollForward) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .width(24.dp)
                    .fillMaxHeight()
                    .background(
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            listOf(fadeColor.copy(alpha = 0f), fadeColor),
                        ),
                    )
                    .clearAndSetSemantics { },
            )
        }
    }
}

/** Tombol ikon 52dp satu pola (riwayat Terminal): ikon vektor, bukan glyph. */
@Composable
fun NeoIconButton(
    icon: String,
    contentDescription: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalOptPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(48.dp)
            .pressScale(interactionSource)
            .optFocusRing(interactionSource)
            .clip(RoundedCornerShape(OptRadius.control))
            .background(if (enabled) p.card else p.disabledFillSoft)
            .border(
                if (enabled) p.borderWidth else 1.dp,
                if (enabled) p.lineStrong else p.line,
                RoundedCornerShape(OptRadius.control),
            )
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
            ) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        FaIcon(
            icon,
            contentDescription = null,
            tint = if (enabled) p.ink else p.disabledText,
            modifier = Modifier.size(OptIconSize.md).clearAndSetSemantics { },
        )
    }
}
