package id.optmobileku.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.data.AppTheme

/**
 * Palet semantik satu tema. Seluruh permukaan UI hanya merujuk token
 * ini (lewat getter di bawah), tidak ada hex lepas di komponen.
 *
 * Kontras dihitung rumus WCAG dari hex persis. Semua pasangan teks
 * normal >= 4,5:1 di ketiga tema; garis kontrol (lineStrong) >= 3:1.
 * Contoh kunci — Terang Elegan: ink/paper 15,40, muted/paper 6,07,
 * putih/emerald 5,29, accentText/paper 7,32. Gelap Premium:
 * ink/paper 16,70, muted/paper 9,41, onAccent/emas 11,55,
 * navInact/nav 6,29. Kuning Dirapikan: ink/paper 17,26,
 * muted/paper 6,55, onAccent/kuning 12,20, onRed/merah 5,85.
 * Konsol tetap gelap di semua tema (fg 15,0+, dim 7,1+, error 10,5+).
 */
data class OptPalette(
    val dark: Boolean,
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
    /** Lebar garis kartu/kontrol: halus di tema elegan/gelap, tegas di kuning. */
    val borderWidth: Dp,
    /** Bayangan offset keras hanya tanda tangan tema kuning (tombol utama/preset). */
    val hardShadow: Boolean,
)

private val TerangElegan = OptPalette(
    dark = false,
    paper = Color(0xFFF7F5F0),
    card = Color(0xFFFFFFFF),
    ink = Color(0xFF14201A),
    muted = Color(0xFF4F6156),
    accent = Color(0xFF0E7A5F),
    onAccent = Color(0xFFFFFFFF),
    accentText = Color(0xFF0A5C47),
    onAccentText = Color(0xFFFFFFFF),
    green = Color(0xFF0E7A5F),
    onGreen = Color(0xFFFFFFFF),
    successText = Color(0xFF0E6B4F),
    onSuccessText = Color(0xFFFFFFFF),
    red = Color(0xFFB3261E),
    onRed = Color(0xFFFFFFFF),
    errorText = Color(0xFFB3261E),
    onErrorText = Color(0xFFFFFFFF),
    blue = Color(0xFFDDEBF7),
    warnFill = Color(0xFFFFF0D6),
    successFill = Color(0xFFDFF2E4),
    errorFill = Color(0xFFF9DEDC),
    errorFillStrong = Color(0xFFF3D2CE),
    neutralFill = Color(0xFFF1EFE7),
    sleepFill = Color(0xFFE3E8FF),
    selectedFill = Color(0xFFE3F2EA),
    disabledFill = Color(0xFFE8E4DA),
    disabledFillSoft = Color(0xFFF1EEE6),
    disabledText = Color(0xFF5C5A52),
    line = Color(0xFFDCD8CC),
    lineStrong = Color(0xFF7C8A80),
    navSurface = Color(0xFF14201A),
    navInactive = Color(0xFFA9BFB2),
    navPill = Color(0xFF0E7A5F),
    navPillInk = Color(0xFFFFFFFF),
    navLine = Color(0xFF14201A),
    consoleBg = Color(0xFF14181D),
    consoleFg = Color(0xFFE8ECF1),
    consoleDim = Color(0xFF9AA5B1),
    consoleError = Color(0xFFFFB3B3),
    consoleAccent = Color(0xFF6EE7B7),
    borderWidth = 1.dp,
    hardShadow = false,
)

private val GelapPremium = OptPalette(
    dark = true,
    paper = Color(0xFF0D0F14),
    card = Color(0xFF171B24),
    ink = Color(0xFFF2EFE9),
    muted = Color(0xFFAEB6C6),
    accent = Color(0xFFE7C987),
    onAccent = Color(0xFF17130A),
    accentText = Color(0xFFE7C987),
    onAccentText = Color(0xFF17130A),
    green = Color(0xFF2FBF71),
    onGreen = Color(0xFF0A1F14),
    successText = Color(0xFF5FD08A),
    onSuccessText = Color(0xFF0A1F14),
    red = Color(0xFFD93A3E),
    onRed = Color(0xFFFFFFFF),
    errorText = Color(0xFFFF9D94),
    onErrorText = Color(0xFF4A1712),
    blue = Color(0xFF16294D),
    warnFill = Color(0xFF3D2E08),
    successFill = Color(0xFF123524),
    errorFill = Color(0xFF4A1712),
    errorFillStrong = Color(0xFF5C1F18),
    neutralFill = Color(0xFF202635),
    sleepFill = Color(0xFF232A4A),
    selectedFill = Color(0xFF3A3220),
    disabledFill = Color(0xFF262C3A),
    disabledFillSoft = Color(0xFF1E2534),
    disabledText = Color(0xFF9AA3B5),
    line = Color(0xFF262C3A),
    lineStrong = Color(0xFF5E6E8C),
    navSurface = Color(0xFF1B212E),
    navInactive = Color(0xFF98A2B8),
    navPill = Color(0xFF3A3220),
    navPillInk = Color(0xFFE7C987),
    navLine = Color(0xFF2C3446),
    consoleBg = Color(0xFF0A0C10),
    consoleFg = Color(0xFFE8ECF1),
    consoleDim = Color(0xFF9AA5B1),
    consoleError = Color(0xFFFFB3B3),
    consoleAccent = Color(0xFFE7C987),
    borderWidth = 1.dp,
    hardShadow = false,
)

private val KuningDirapikan = OptPalette(
    dark = false,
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
    warnFill = Color(0xFFFFF3C4),
    successFill = Color(0xFFDFF7E9),
    errorFill = Color(0xFFFFE9E9),
    errorFillStrong = Color(0xFFFFE0E0),
    neutralFill = Color(0xFFF3EFE0),
    sleepFill = Color(0xFFE3E8FF),
    selectedFill = Color(0xFFFFF3C4),
    disabledFill = Color(0xFFE3DFD2),
    disabledFillSoft = Color(0xFFF1EEE2),
    disabledText = Color(0xFF55554F),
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

/** Isian dasar path ikon vektor; warna tampil selalu dari tint pemanggil. */
val IconVectorInk: Color = Color.Black

fun paletteFor(theme: AppTheme): OptPalette = when (theme) {
    AppTheme.TERANG_ELEGAN -> TerangElegan
    AppTheme.GELAP_PREMIUM -> GelapPremium
    AppTheme.KUNING_DIRAPIKAN -> KuningDirapikan
}

val LocalOptPalette = staticCompositionLocalOf { KuningDirapikan }

// Token lama dipertahankan sebagai getter dinamis agar seluruh
// permukaan ikut tema tanpa mengubah perilaku fitur.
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

// Skema Material3 lengkap per tema. primary TIDAK boleh warna aksen
// isian: Material3 memakainya sebagai warna teks TextButton dan
// label/border fokus OutlinedTextField, jadi primary = accentText
// yang lolos kontras teks; aksen isian hidup lewat komponen sendiri
// dan primaryContainer.
private fun schemeFor(p: OptPalette) = if (p.dark) {
    darkColorScheme(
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
        scrim = Color.Black,
        error = p.errorText,
        onError = p.onErrorText,
        errorContainer = p.errorFill,
        onErrorContainer = p.ink,
    )
} else {
    lightColorScheme(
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
}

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
        fontSize = 20.sp, lineHeight = 26.sp,
        fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp, lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.5.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(
        fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.1.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.5.sp, lineHeight = 16.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp, lineHeight = 14.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
    ),
)

@Composable
fun OptMobilekuTheme(theme: AppTheme, content: @Composable () -> Unit) {
    val palette = paletteFor(theme)
    CompositionLocalProvider(LocalOptPalette provides palette) {
        MaterialTheme(
            colorScheme = schemeFor(palette),
            typography = OptTypography,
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

/** Judul seksi: overline kecil berjarak + peran heading untuk TalkBack. */
@Composable
fun NeoSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    color: Color? = null,
) {
    Text(
        text,
        color = color ?: Muted,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        letterSpacing = 1.1.sp,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * Permukaan kartu bersama: radius 20dp, garis halus, bayangan lembut.
 * Di tema gelap hierarki datang dari kecerahan permukaan + garis,
 * bukan bayangan yang diperbesar.
 */
@Composable
fun Modifier.optCardSurface(fill: Color, radius: Dp = 20.dp): Modifier {
    val p = LocalOptPalette.current
    val shape = RoundedCornerShape(radius)
    return this
        .shadow(
            elevation = if (p.dark) 1.dp else 3.dp,
            shape = shape,
            clip = false,
            ambientColor = p.ink.copy(alpha = 0.10f),
            spotColor = p.ink.copy(alpha = 0.16f),
        )
        .clip(shape)
        .background(fill)
        .border(p.borderWidth, p.line, shape)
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

/** Kartu premium: radius 20dp, garis halus, bayangan lembut. */
@Composable
fun NeoCard(
    modifier: Modifier = Modifier,
    fill: Color = CardSurface,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    var inner = modifier
        .fillMaxWidth()
        .optCardSurface(fill)
    if (onClick != null) {
        inner = inner
            .heightIn(min = 48.dp)
            .pressScale(interactionSource)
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
    Column(inner.padding(16.dp), content = content)
}

/**
 * Tombol 52dp radius 16dp. Warna teks otomatis mengikuti isian
 * (aksen/merah/hijau punya pasangan teksnya sendiri per tema);
 * [textColor] eksplisit tetap dihormati. Offset keras hanya tombol
 * utama (isian aksen) di tema kuning; tema lain bayangan lembut.
 */
@Composable
fun NeoButton(
    text: String,
    modifier: Modifier = Modifier,
    fill: Color = OptYellow,
    textColor: Color? = null,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onClick: () -> Unit
) {
    val p = LocalOptPalette.current
    val hard = p.hardShadow && enabled && fill == p.accent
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
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.ink)
                    .clearAndSetSemantics { }
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .pressScale(interactionSource)
                .then(
                    if (hard) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            elevation = if (enabled && fill == p.accent) 4.dp else 1.dp,
                            shape = RoundedCornerShape(16.dp),
                            clip = false,
                            ambientColor = p.ink.copy(alpha = 0.10f),
                            spotColor = p.ink.copy(alpha = 0.16f),
                        )
                    }
                )
                .clip(RoundedCornerShape(16.dp))
                .background(if (enabled) fill else p.disabledFill)
                .border(
                    if (enabled) p.borderWidth else 1.dp,
                    if (enabled) p.lineStrong else p.line,
                    RoundedCornerShape(16.dp),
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
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                ) { onClick() }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                color = if (enabled) resolvedText else p.disabledText,
            )
        }
    }
}

/**
 * Chip pilihan/aksi tunggal untuk semua permukaan (filter, segmen,
 * bucket, perintah cepat): target sentuh >= 48dp, status terpilih
 * terumumkan, teks terpilih memakai pasangan aksen per tema.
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
    val p = LocalOptPalette.current
    val targetFill = when {
        selected == true -> p.accent
        !enabled -> p.disabledFillSoft
        else -> p.card
    }
    val fill by animateColorAsState(
        targetValue = targetFill,
        animationSpec = tween(durationMillis = 150),
        label = "chipFill",
    )
    val fg = when {
        selected == true -> p.onAccent
        enabled -> p.ink
        else -> p.disabledText
    }
    var m = modifier
        .heightIn(min = 48.dp)
        .clip(RoundedCornerShape(99.dp))
        .background(fill)
        .border(p.borderWidth, if (enabled) p.lineStrong else p.line, RoundedCornerShape(99.dp))
    m = if (selected != null) {
        m.selectable(selected = selected, enabled = enabled, role = Role.RadioButton) { onClick() }
    } else {
        m.clickable(enabled = enabled, role = Role.Button) { onClick() }
    }
    Box(
        m.padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center,
            color = fg,
            maxLines = 2,
        )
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
        true -> "aktif"
        false -> "nonaktif"
        null -> "belum terbaca"
    }
    val fill by animateColorAsState(
        targetValue = if (on == true) p.green else p.card,
        animationSpec = tween(durationMillis = 150),
        label = "switchFill",
    )
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(fill)
            .border(p.borderWidth, p.lineStrong, RoundedCornerShape(99.dp))
            .semantics(mergeDescendants = true) {
                contentDescription = "$title, $stateText"
            }
            .toggleable(
                value = on == true,
                enabled = enabled,
                role = Role.Switch,
            ) { onChange(!(on ?: false)) }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (on == true) "ON" else "OFF",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            color = when {
                !enabled -> p.disabledText
                on == true -> p.onGreen
                else -> p.ink
            },
        )
    }
}

@Composable
fun StatusDot(online: Boolean?, modifier: Modifier = Modifier) {
    val p = LocalOptPalette.current
    val color = when (online) {
        true -> p.green
        false -> p.red
        null -> p.disabledText
    }
    // Dekoratif: status yang sama sudah tertulis di teks di sebelahnya.
    Box(
        modifier
            .padding(1.dp)
            .clip(RoundedCornerShape(50))
            .background(color)
            .border(1.5.dp, p.lineStrong, RoundedCornerShape(50))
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

/** Garis pemisah antar-baris di dalam satu kartu kelompok. */
@Composable
fun NeoDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Line)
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
            .clip(RoundedCornerShape(14.dp))
            .background(fill)
            .border(LocalOptPalette.current.borderWidth, Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(dot)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
    }
}

/** Chip status kecil non-interaktif (nilai saat ini, label keadaan). */
@Composable
fun NeoStatusChip(text: String, fill: Color = NeutralFill) {
    val spoken = spokenLabel(text)
    Box(
        Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(fill)
            .border(LocalOptPalette.current.borderWidth, LineStrong, RoundedCornerShape(99.dp))
            .then(
                if (spoken != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        contentDescription = spoken
                    }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Keadaan kosong satu pola: judul, satu kalimat penjelas, dan satu
 * aksi berikutnya bila ada — bukan teks redup telanjang.
 */
@Composable
fun NeoEmptyState(
    title: String,
    desc: String,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
) {
    NeoCard(fill = NeutralFill) {
        Text(title, fontWeight = FontWeight.Black, fontSize = 15.sp)
        Text(
            desc, color = Muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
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
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            NeoChip(
                label = label,
                selected = selected == i,
                modifier = Modifier.weight(1f),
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
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .optCardSurface(CardSurface)
                .semantics(mergeDescendants = true) {
                    contentDescription = title +
                        if (expanded) ", terbuka. Ketuk untuk menutup"
                        else ", tertutup. Ketuk untuk membuka"
                }
                .clickable(role = Role.Button) { onToggle() }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                modifier = Modifier.weight(1f),
            )
            Icon(
                OptIcons.ChevronRight,
                contentDescription = null,
                tint = Muted,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = if (expanded) 90f else 0f }
                    .clearAndSetSemantics { },
            )
        }
        if (expanded) {
            Column(
                Modifier.padding(top = 8.dp),
                content = content,
            )
        }
    }
}
