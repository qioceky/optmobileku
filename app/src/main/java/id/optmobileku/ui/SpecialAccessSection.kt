package id.optmobileku.ui

import id.optmobileku.L10n
import id.optmobileku.R

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.optmobileku.core.AppManager
import id.optmobileku.core.FeatureLogic
import id.optmobileku.core.Optimizer
import id.optmobileku.core.SpecialAccess
import kotlinx.coroutines.launch

/**
 * Bagian Audit Izin Khusus di tab Aplikasi (v1.4.0). Ditaruh di
 * daftar aplikasi, bukan detail satu aplikasi, karena pertanyaannya
 * lintas-aplikasi: "siapa saja yang memegang izin X". Tertutup
 * bawaan (satu baris akordeon); audit shell hanya jalan saat dibuka.
 * Isi bergulir di kotak terbatas agar daftar aplikasi di bawahnya
 * tidak terdorong keluar layar sempit/landscape.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpecialAccessSection(
    ready: Boolean,
    busy: Boolean,
    onAction: (String, suspend () -> Optimizer.TweakResult) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var audit by remember { mutableStateOf<SpecialAccess.Audit?>(null) }
    var loading by remember { mutableStateOf(false) }
    var selectedOp by remember { mutableStateOf(0) }
    var pending by remember {
        mutableStateOf<Pair<SpecialAccess.Holder, String>?>(null)
    }
    var typedRisk by remember { mutableStateOf("") }
    var settingsFailed by remember { mutableStateOf(false) }

    fun load() {
        if (loading) return
        loading = true
        scope.launch {
            audit = runCatching { SpecialAccess.loadAudit(context) }.getOrNull()
            loading = false
        }
    }

    // Audit pertama saat dibuka; sesudah aksi selesai (busy turun)
    // muat ulang agar mode yang tampil bukan keadaan sebelum aksi.
    var wasBusy by remember { mutableStateOf(false) }
    LaunchedEffect(expanded, ready) {
        if (expanded && ready && audit == null && !loading) load()
    }
    LaunchedEffect(busy) {
        if (wasBusy && !busy && expanded && ready && audit != null) load()
        wasBusy = busy
    }

    NeoAccordion(
        title = L10n.s(R.string.f3_title),
        expanded = expanded,
        icon = OptIcons.Shield,
        onToggle = { expanded = !expanded },
    ) {
        NeoCard {
            Text(
                L10n.s(R.string.f3_desc),
                color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(OptSpace.md))
            if (!ready) {
                NeoBanner(L10n.s(R.string.f3_not_ready), fill = WarnFill, dot = null)
            } else if (loading && audit == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NeoSpinner()
                    Spacer(Modifier.width(OptSpace.sm))
                    Text(
                        L10n.s(R.string.f3_loading),
                        fontSize = OptType.body, modifier = Modifier.liveResults(),
                    )
                }
            } else {
                NeoButton(
                    if (audit == null) L10n.s(R.string.f3_load)
                    else L10n.s(R.string.f3_reload),
                    icon = OptIcons.Refresh,
                    fill = if (audit == null) OptYellow else CardSurface,
                    enabled = !loading && !busy,
                    busy = loading,
                ) { load() }
            }

            val current = audit
            if (current != null) {
                Spacer(Modifier.height(OptSpace.md))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    current.ops.forEachIndexed { i, opAudit ->
                        NeoChip(
                            label = opAudit.def.label,
                            selected = selectedOp == i,
                            icon = opIcon(opAudit.def.op),
                        ) { selectedOp = i }
                    }
                }
                val opAudit = current.ops.getOrNull(selectedOp) ?: current.ops.first()
                Spacer(Modifier.height(OptSpace.md))
                NeoSubTitle(
                    opIcon(opAudit.def.op), opAudit.def.label, opAudit.def.desc,
                )
                Text(
                    opAudit.def.warn,
                    color = Muted, fontSize = OptType.secondary, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    L10n.s(R.string.f3_candidates_count, opAudit.holders.size) +
                        if (opAudit.unknownCount > 0) {
                            " • " + L10n.s(
                                R.string.f3_unknown_count, opAudit.unknownCount,
                            )
                        } else {
                            ""
                        },
                    color = Muted, fontSize = OptType.secondary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp).liveResults(),
                )
                if (!opAudit.opKnown) {
                    Spacer(Modifier.height(OptSpace.sm))
                    NeoBanner(
                        L10n.s(R.string.f3_op_unknown),
                        fill = WarnFill, dot = null,
                    )
                }
                if (opAudit.def.op == "READ_CLIPBOARD") {
                    Text(
                        L10n.s(R.string.f3_clipboard_note),
                        color = Muted, fontSize = OptType.secondary,
                        lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (opAudit.holders.any { it.mode == "default" }) {
                    Text(
                        L10n.s(R.string.f3_default_note),
                        color = Muted, fontSize = OptType.secondary,
                        lineHeight = 18.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                }

                val maxListHeight =
                    if (LocalConfiguration.current.screenHeightDp < 480) 200.dp
                    else 380.dp
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxListHeight)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (opAudit.holders.isEmpty()) {
                        Text(
                            L10n.s(R.string.f3_no_candidates),
                            color = Muted, fontSize = OptType.secondary,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = OptSpace.md),
                        )
                    }
                    opAudit.holders.forEach { holder ->
                        Spacer(Modifier.height(OptSpace.md))
                        NeoDivider()
                        Spacer(Modifier.height(OptSpace.md))
                        HolderRow(
                            holder = holder,
                            enabled = ready && !busy && !loading,
                            onRevoke = {
                                typedRisk = ""
                                pending = holder to "ignore"
                            },
                            onAllow = { target ->
                                typedRisk = ""
                                pending = holder to target
                            },
                        )
                    }

                    // Baca-saja: daftar secure tidak pernah ditulis
                    // dari sini, hanya ditampilkan + jalan ke Settings.
                    Spacer(Modifier.height(OptSpace.lg))
                    NeoDivider()
                    Spacer(Modifier.height(OptSpace.md))
                    ActiveList(
                        title = L10n.s(R.string.f3_notif_title),
                        desc = L10n.s(R.string.f3_notif_desc),
                        icon = OptIcons.Bell,
                        items = current.notificationListeners,
                        onOpenSettings = {
                            settingsFailed = !openSettings(
                                context,
                                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
                            )
                        },
                    )
                    Spacer(Modifier.height(OptSpace.lg))
                    ActiveList(
                        title = L10n.s(R.string.f3_access_title),
                        desc = L10n.s(R.string.f3_access_desc),
                        icon = OptIcons.Eye,
                        items = current.accessibilityServices,
                        onOpenSettings = {
                            settingsFailed = !openSettings(
                                context,
                                Settings.ACTION_ACCESSIBILITY_SETTINGS,
                            )
                        },
                    )
                    if (settingsFailed) {
                        Text(
                            L10n.s(R.string.f3_settings_failed),
                            color = ErrorText, fontSize = OptType.secondary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }

    val confirm = pending
    if (confirm != null) {
        val (holder, target) = confirm
        val opAudit = audit?.ops?.getOrNull(selectedOp)
        val def = opAudit?.def
        val restricting = SpecialAccess.isRestricting(target)
        val needsTyped = restricting &&
            holder.riskTier == AppManager.RiskTier.TINGGI
        NeoDialog(
            onDismissRequest = { pending = null },
            title = {
                Text(
                    L10n.s(
                        if (restricting) R.string.f3_confirm_revoke_title
                        else R.string.f3_confirm_allow_title,
                        def?.label ?: "",
                    ),
                )
            },
            text = {
                Column {
                    Text(
                        L10n.s(
                            R.string.f3_confirm_body,
                            holder.label, holder.pkg, def?.warn ?: "",
                        ),
                        fontSize = OptType.body, lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(OptSpace.sm))
                    Text(
                        L10n.s(R.string.f3_confirm_original),
                        color = Muted, fontSize = OptType.secondary,
                        lineHeight = 18.sp,
                    )
                    if (needsTyped) {
                        Spacer(Modifier.height(OptSpace.md))
                        NeoTextField(
                            value = typedRisk,
                            onValueChange = { typedRisk = it },
                            label = { Text(L10n.s(R.string.f3_typed_risk)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                NeoDialogButton(
                    primary = true,
                    danger = restricting,
                    enabled = def != null &&
                        (!needsTyped || typedRisk.trim() == "RISIKO"),
                    onClick = {
                        pending = null
                        if (def != null) {
                            onAction(
                                L10n.s(
                                    if (restricting) R.string.f3_name_revoke
                                    else R.string.f3_name_allow,
                                    holder.pkg, def.label,
                                ),
                            ) {
                                SpecialAccess.setMode(
                                    context, holder.pkg, def.op, target,
                                    confirmedHighRisk = needsTyped,
                                )
                            }
                        }
                    },
                ) {
                    Text(
                        L10n.s(
                            if (restricting) R.string.f3_revoke
                            else R.string.f3_allow_again,
                        ),
                    )
                }
            },
            dismissButton = {
                NeoDialogButton(onClick = { pending = null }) {
                    Text(L10n.s(R.string.app_batal_fa7c8f))
                }
            },
        )
    }
}

private fun opIcon(op: String): String = when (op) {
    "SYSTEM_ALERT_WINDOW" -> OptIcons.Layers
    "SCHEDULE_EXACT_ALARM" -> OptIcons.Clock
    "REQUEST_INSTALL_PACKAGES" -> OptIcons.Download
    "USE_FULL_SCREEN_INTENT" -> OptIcons.Bell
    "READ_CLIPBOARD" -> OptIcons.Copy
    else -> OptIcons.Shield
}

private fun openSettings(context: android.content.Context, action: String): Boolean =
    runCatching {
        context.startActivity(
            Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HolderRow(
    holder: SpecialAccess.Holder,
    enabled: Boolean,
    onRevoke: () -> Unit,
    onAllow: (String) -> Unit,
) {
    val allowTarget = SpecialAccess.allowTarget(
        holder.mode, holder.recordedOriginal,
    )
    val showRevoke = SpecialAccess.canRevoke(holder.mode)
    @Composable
    fun actionButton(modifier: Modifier) {
        when {
            showRevoke -> NeoButton(
                L10n.s(R.string.f3_revoke),
                fill = OptRed, textColor = OnRed, icon = OptIcons.Lock,
                enabled = enabled && !holder.revokeBlocked,
                modifier = modifier, fillWidth = false,
                contentDescription = L10n.s(R.string.f3_revoke) + " " + holder.label,
            ) { onRevoke() }
            allowTarget != null -> NeoButton(
                L10n.s(R.string.f3_allow_again),
                fill = OptYellow, icon = OptIcons.LockOpen,
                enabled = enabled,
                modifier = modifier, fillWidth = false,
                contentDescription = L10n.s(R.string.f3_allow_again) +
                    " " + holder.label,
            ) { onAllow(allowTarget) }
        }
    }
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    holder.label,
                    fontWeight = FontWeight.Bold, fontSize = OptType.bodyLarge,
                    lineHeight = 20.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    middleEllipsis(holder.pkg, 36),
                    color = Muted, fontSize = OptType.caption, lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NeoBadge(
                        statusLabel(holder.mode),
                        when (holder.mode) {
                            "allow", "foreground" -> SuccessFill
                            "ignore", "deny" -> ErrorFillStrong
                            "default" -> WarnFill
                            else -> NeutralFill
                        },
                    )
                    if (holder.revokeBlocked) {
                        NeoBadge(L10n.s(R.string.f3_protected), NeutralFill)
                    }
                }
                holder.criticalReason?.let { reason ->
                    Text(
                        L10n.s(R.string.f3_critical_role, reason),
                        color = Muted, fontSize = OptType.secondary,
                        lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                } ?: holder.protectedReason?.let { reason ->
                    Text(
                        reason,
                        color = Muted, fontSize = OptType.secondary,
                        lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                holder.recordedOriginal?.let { original ->
                    Text(
                        L10n.s(
                            R.string.f3_recorded_original,
                            FeatureLogic.appOpModeLabel(original),
                        ),
                        color = Muted, fontSize = OptType.secondary,
                        lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            // Layar sempit/font besar: tombol turun ke bawah teks,
            // tidak memeras kolom label jadi satu huruf per baris.
            if (LocalConfiguration.current.screenWidthDp >= 340 &&
                LocalDensity.current.fontScale < 1.3f
            ) {
                Spacer(Modifier.width(OptSpace.md))
                actionButton(Modifier.widthIn(min = 112.dp))
            }
        }
        if (LocalConfiguration.current.screenWidthDp < 340 ||
            LocalDensity.current.fontScale >= 1.3f
        ) {
            Spacer(Modifier.height(OptSpace.sm))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                actionButton(Modifier.fillMaxWidth())
            }
        }
    }
}

private fun statusLabel(mode: String?): String = when (mode) {
    "allow", "foreground" -> L10n.s(R.string.f3_status_holds)
    "default" -> L10n.s(R.string.f3_status_default)
    "ignore", "deny" -> L10n.s(R.string.f3_status_revoked)
    else -> L10n.s(R.string.f3_status_unknown)
}

@Composable
private fun ActiveList(
    title: String,
    desc: String,
    icon: String,
    items: List<SpecialAccess.ActiveComponent>,
    onOpenSettings: () -> Unit,
) {
    Column {
        NeoSubTitle(icon, title, desc)
        if (items.isEmpty()) {
            Text(
                L10n.s(R.string.f3_none_active),
                color = Muted, fontSize = OptType.secondary,
                modifier = Modifier.padding(top = 6.dp),
            )
        } else {
            items.forEach { item ->
                Text(
                    item.label,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = OptType.body, lineHeight = 19.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    middleEllipsis(item.pkg, 36),
                    color = Muted, fontSize = OptType.caption, lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(OptSpace.sm))
        NeoButton(
            L10n.s(R.string.f3_open_settings),
            icon = OptIcons.Gear, fill = CardSurface,
            modifier = Modifier.widthIn(min = 160.dp), fillWidth = false,
        ) { onOpenSettings() }
    }
}
