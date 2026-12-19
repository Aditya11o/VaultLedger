package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.LedgerFormatting
import com.example.data.LendingBalanceEngine
import com.example.data.LendingEntry
import com.example.data.SharedLendingLedger
import com.example.ui.VaultUiState
import com.example.ui.animation.SuccessAnimation
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.components.FittedAmountText
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SecurityPill
import com.example.ui.components.VaultAvatar
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultEmptyStateCard
import com.example.ui.components.VaultFilterChip
import com.example.ui.components.VaultInputShape
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultScreenLoadingSkeleton
import com.example.ui.components.VaultSectionHeader
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.VaultTheme
import kotlin.math.abs

@Composable
fun FriendsLendingScreen(
    state: VaultUiState,
    onSelectLedger: (String?) -> Unit,
    onCreateLedger: (title: String, friendName: String, reminderDays: Int) -> Unit,
    onJoinLedger: (inviteCode: String) -> Unit,
    onRecordActivity: (ledger: SharedLendingLedger, entryType: String, amountCents: Long, note: String) -> Unit,
    onRequestSettle: (ledger: SharedLendingLedger, amountCents: Long, note: String) -> Unit,
    onUpdateReminderCadence: (ledger: SharedLendingLedger, days: Int) -> Unit,
    onArchiveLedger: (SharedLendingLedger) -> Unit,
    onShareText: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.isLoading && state.profile == null && state.sharedLedgers.isEmpty()) {
        VaultScreenLoadingSkeleton(cardCount = 3, modifier = modifier.fillMaxSize())
        return
    }

    val selectedLedger = state.sharedLedgers.firstOrNull { it.id == state.selectedLedgerId }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }

    if (selectedLedger != null) {
        BackHandler { onSelectLedger(null) }
        SharedLedgerDetailView(
            ledger = selectedLedger,
            viewerUid = state.uid,
            entries = state.selectedLedgerEntries,
            isSubmittingEntry = state.isSubmittingLendingEntry,
            onBack = { onSelectLedger(null) },
            onRecordActivity = onRecordActivity,
            onRequestSettle = onRequestSettle,
            onUpdateReminderCadence = onUpdateReminderCadence,
            onArchiveLedger = onArchiveLedger,
            onShareText = onShareText,
            modifier = modifier
        )
    } else {
        FriendsDashboardListView(
            ledgers = state.sharedLedgers,
            viewerUid = state.uid,
            currencyCode = state.profile?.currencyCode ?: "USD",
            onOpenCreate = { showCreateDialog = true },
            onOpenJoin = { showJoinDialog = true },
            onSelectLedger = onSelectLedger,
            onShareInvite = { ledger ->
                onShareText(
                    "Join my VaultLedger shared lending dashboard \"${ledger.title}\" to track our lend/borrow history and reconcile balances. Invite Code: ${ledger.inviteCode}"
                )
            },
            modifier = modifier
        )
    }

    if (showCreateDialog) {
        CreateSharedLedgerDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { title, friend, days ->
                showCreateDialog = false
                onCreateLedger(title, friend, days)
            }
        )
    }

    if (showJoinDialog) {
        JoinSharedLedgerDialog(
            onDismiss = { showJoinDialog = false },
            onJoin = { code ->
                showJoinDialog = false
                onJoinLedger(code)
            }
        )
    }
}

@Composable
private fun FriendsDashboardListView(
    ledgers: List<SharedLendingLedger>,
    viewerUid: String,
    currencyCode: String,
    onOpenCreate: () -> Unit,
    onOpenJoin: () -> Unit,
    onSelectLedger: (String) -> Unit,
    onShareInvite: (SharedLendingLedger) -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    val perspectives = ledgers.map { LendingBalanceEngine.viewerPerspective(it, viewerUid) }
    val totalLendTimes = perspectives.sumOf { it.viewerLendCount }
    val totalBorrowTimes = perspectives.sumOf { it.viewerBorrowCount }
    val netTotalCents = perspectives.sumOf { it.viewerNetBalanceCents }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = metrics.screenHorizontalPadding,
            vertical = metrics.screenVerticalPadding
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
    ) {
        // Obsidian Lending Net Position Hero Card
        item(key = "lending_hero_card") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = vaultColors.heroStart,
                border = BorderStroke(1.dp, vaultColors.heroBorder)
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(vaultColors.heroStart, vaultColors.heroMid, vaultColors.heroEnd),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height)
                            )
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(vaultColors.heroAccent.copy(alpha = 0.18f), Color.Transparent),
                                center = Offset(size.width * 0.88f, size.height * 0.14f),
                                radius = size.width * 0.6f
                            ),
                            center = Offset(size.width * 0.88f, size.height * 0.14f),
                            radius = size.width * 0.6f
                        )
                    }

                    Column(
                        modifier = Modifier.padding(metrics.heroPadding),
                        verticalArrangement = Arrangement.spacedBy(if (metrics.isShortHeight) 12.dp else 16.dp)
                    ) {
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val stackHeader = maxWidth < 292.dp || metrics.fontScale > 1.25f
                            if (stackHeader) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SecurityPill(
                                        label = "${ledgers.size} Shared",
                                        icon = Icons.Filled.Group,
                                        tint = Color(0xFF36C98F)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = "LENDING NET POSITION",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = vaultColors.heroTextSecondary,
                                            letterSpacing = 1.0.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        FittedAmountText(
                                            text = LedgerFormatting.formatSignedCents(netTotalCents, currencyCode),
                                            baseFontSize = 30.sp,
                                            minFontSize = 19.sp,
                                            color = when {
                                                netTotalCents > 0 -> Color(0xFF36C98F)
                                                netTotalCents < 0 -> Color(0xFFF16B70)
                                                else -> vaultColors.heroTextPrimary
                                            }
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "LENDING NET POSITION",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = vaultColors.heroTextSecondary,
                                            letterSpacing = 1.0.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        FittedAmountText(
                                            text = LedgerFormatting.formatSignedCents(netTotalCents, currencyCode),
                                            baseFontSize = 32.sp,
                                            minFontSize = 20.sp,
                                            color = when {
                                                netTotalCents > 0 -> Color(0xFF36C98F)
                                                netTotalCents < 0 -> Color(0xFFF16B70)
                                                else -> vaultColors.heroTextPrimary
                                            }
                                        )
                                    }
                                    SecurityPill(
                                        label = "${ledgers.size} Shared",
                                        icon = Icons.Filled.Group,
                                        tint = Color(0xFF36C98F)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
                        ) {
                            HeroCountTile(
                                label = "Times Lent",
                                countText = "${totalLendTimes}x",
                                accent = Color(0xFF36C98F),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            HeroCountTile(
                                label = "Times Borrowed",
                                countText = "${totalBorrowTimes}x",
                                accent = Color(0xFFF2B94B),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }

                        ResponsiveButtonPair(
                            first = { btnModifier ->
                                VaultPrimaryButton(
                                    text = "New Board",
                                    icon = Icons.Filled.Add,
                                    onClick = onOpenCreate,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF36C98F),
                                        contentColor = Color(0xFF042619)
                                    ),
                                    modifier = btnModifier.testTag("create_shared_ledger_button")
                                )
                            },
                            second = { btnModifier ->
                                VaultOutlinedButton(
                                    text = "Join Invite",
                                    icon = Icons.Filled.GroupAdd,
                                    onClick = onOpenJoin,
                                    borderColor = Color.White.copy(alpha = 0.24f),
                                    contentColor = vaultColors.heroTextPrimary,
                                    modifier = btnModifier.testTag("join_shared_ledger_button")
                                )
                            }
                        )
                    }
                }
            }
        }

        if (ledgers.isEmpty()) {
            item(key = "empty_lending_boards") {
                VaultEmptyStateCard(
                    icon = Icons.Filled.Group,
                    title = "Collaborate With Friends",
                    subtitle = "Create a shared lending dashboard to track lend/borrow history, share an invite code, and receive automatic settlement reminders.",
                    actionLabel = "Create Lending Board",
                    onActionClick = onOpenCreate,
                    lottieAsset = VaultLottieAsset.EMPTY_LEDGER
                )
            }
        } else {
            item(key = "lending_boards_header") {
                VaultSectionHeader(
                    title = "Shared Lending Boards",
                    subtitle = "Tap any board to record activity or settle"
                )
            }
            items(ledgers, key = { it.id }) { ledger ->
                SharedLedgerCard(
                    ledger = ledger,
                    viewerUid = viewerUid,
                    onClick = { onSelectLedger(ledger.id) },
                    onShareInvite = { onShareInvite(ledger) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(VaultSpacing.BottomClearance)) }
    }
}

@Composable
private fun HeroCountTile(
    label: String,
    countText: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.11f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FittedAmountText(
                text = countText,
                baseFontSize = 20.sp,
                minFontSize = 15.sp,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF9BA7B8),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SharedLedgerCard(
    ledger: SharedLendingLedger,
    viewerUid: String,
    onClick: () -> Unit,
    onShareInvite: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    val perspective = LendingBalanceEngine.viewerPerspective(ledger, viewerUid)
    val isReminderDue = !ledger.isArchived &&
        ledger.netBalanceCents != 0L &&
        ledger.nextReminderAtMs > 0L &&
        ledger.nextReminderAtMs <= System.currentTimeMillis()
    val fontScale = LocalDensity.current.fontScale

    VaultCard(
        accentBorder = if (isReminderDue) vaultColors.warning.copy(alpha = 0.55f) else null,
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag("shared_ledger_card_${ledger.id}")
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VaultAvatar(
                        name = perspective.counterpartyName,
                        size = 42.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = ledger.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "With ${perspective.counterpartyName} · ${ledger.memberUids.size} collaborator${if (ledger.memberUids.size > 1) "s" else ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onShareInvite,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share invite code ${ledger.inviteCode}",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackSummary = maxWidth < 316.dp || fontScale > 1.2f
                val balanceColor = when {
                    perspective.viewerNetBalanceCents > 0L -> MaterialTheme.colorScheme.primary
                    perspective.viewerNetBalanceCents < 0L -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val statusLabel = perspective.directionLabel

                if (stackSummary) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            FittedAmountText(
                                text = LedgerFormatting.formatCents(abs(perspective.viewerNetBalanceCents), ledger.currencyCode),
                                baseFontSize = 21.sp,
                                minFontSize = 16.sp,
                                color = balanceColor
                            )
                        }
                        LedgerCountBadge(
                            lendCount = perspective.viewerLendCount,
                            borrowCount = perspective.viewerBorrowCount,
                            inviteCode = ledger.inviteCode,
                            horizontalAlignment = Alignment.Start,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            FittedAmountText(
                                text = LedgerFormatting.formatCents(abs(perspective.viewerNetBalanceCents), ledger.currencyCode),
                                baseFontSize = 21.sp,
                                minFontSize = 15.sp,
                                color = balanceColor
                            )
                        }

                        LedgerCountBadge(
                            lendCount = perspective.viewerLendCount,
                            borrowCount = perspective.viewerBorrowCount,
                            inviteCode = ledger.inviteCode,
                            horizontalAlignment = Alignment.End
                        )
                    }
                }
            }

            if (isReminderDue) {
                VaultStatusBadge(
                    label = "Settlement reminder due · Tap to reconcile",
                    icon = Icons.Filled.NotificationsActive,
                    tint = vaultColors.warning,
                    containerColor = vaultColors.warningContainer
                )
            }
        }
    }
}

@Composable
private fun LedgerCountBadge(
    lendCount: Int,
    borrowCount: Int,
    inviteCode: String,
    horizontalAlignment: Alignment.Horizontal,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = vaultColors.surfaceElevated,
        border = BorderStroke(1.dp, vaultColors.borderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalAlignment = horizontalAlignment,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "Lent ${lendCount}x · Borrowed ${borrowCount}x",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Code: $inviteCode",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SharedLedgerDetailView(
    ledger: SharedLendingLedger,
    viewerUid: String,
    entries: List<LendingEntry>,
    isSubmittingEntry: Boolean,
    onBack: () -> Unit,
    onRecordActivity: (SharedLendingLedger, String, Long, String) -> Unit,
    onRequestSettle: (SharedLendingLedger, Long, String) -> Unit,
    onUpdateReminderCadence: (SharedLendingLedger, Int) -> Unit,
    onArchiveLedger: (SharedLendingLedger) -> Unit,
    onShareText: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    val perspective = LendingBalanceEngine.viewerPerspective(ledger, viewerUid)
    var activeEntryModal by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = metrics.screenHorizontalPadding,
            vertical = metrics.screenVerticalPadding
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
    ) {
        item(key = "ledger_detail_topbar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, vaultColors.borderSubtle)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("ledger_detail_back")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to dashboards"
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ledger.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Invite ${ledger.inviteCode} · ${if (ledger.isArchived) "Archived" else "Live Sync"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, vaultColors.borderSubtle)
                ) {
                    IconButton(
                        onClick = {
                            onShareText(
                                "VaultLedger Reminder (${ledger.title}): ${perspective.directionLabel} (${LedgerFormatting.formatCents(abs(perspective.viewerNetBalanceCents), ledger.currencyCode)}). Lent ${perspective.viewerLendCount}x, Borrowed ${perspective.viewerBorrowCount}x. Join code: ${ledger.inviteCode}"
                            )
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = "Share settlement reminder",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Balance + Frequency Counter Card
        item(key = "ledger_detail_hero") {
            VaultCard(accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)) {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPaddingHero),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (entries.isNotEmpty() && perspective.viewerNetBalanceCents == 0L) {
                                SuccessAnimation(
                                    size = 18.dp,
                                    tintOverride = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = perspective.detailDirectionLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (entries.isNotEmpty() && perspective.viewerNetBalanceCents == 0L) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FittedAmountText(
                            text = LedgerFormatting.formatCents(abs(perspective.viewerNetBalanceCents), ledger.currencyCode),
                            baseFontSize = 34.sp,
                            minFontSize = 22.sp,
                            color = when {
                                perspective.viewerNetBalanceCents > 0L -> MaterialTheme.colorScheme.primary
                                perspective.viewerNetBalanceCents < 0L -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(VaultSpacing.CompactGap)
                    ) {
                        CountStatChip(
                            label = "Lent",
                            countText = "${perspective.viewerLendCount}x",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        CountStatChip(
                            label = "Borrowed",
                            countText = "${perspective.viewerBorrowCount}x",
                            accent = vaultColors.warning,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        CountStatChip(
                            label = "Settled",
                            countText = "${perspective.settledCount}x",
                            accent = vaultColors.info,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    if (!ledger.isArchived) {
                        ResponsiveButtonPair(
                            stackBelowWidth = 260.dp,
                            first = { btnModifier ->
                                VaultPrimaryButton(
                                    text = "Lend",
                                    icon = Icons.Filled.ArrowUpward,
                                    onClick = { activeEntryModal = "lend" },
                                    modifier = btnModifier.testTag("record_lend_button")
                                )
                            },
                            second = { btnModifier ->
                                VaultOutlinedButton(
                                    text = "Borrow",
                                    icon = Icons.Filled.ArrowDownward,
                                    onClick = { activeEntryModal = "borrow" },
                                    modifier = btnModifier.testTag("record_borrow_button")
                                )
                            }
                        )

                        if (ledger.netBalanceCents != 0L) {
                            VaultPrimaryButton(
                                text = "Settle Debt",
                                icon = Icons.Filled.CheckCircle,
                                onClick = { activeEntryModal = "settlement" },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = vaultColors.info,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("reconcile_debt_button")
                            )
                        }
                    }
                }
            }
        }

        // Automatic Settlement Reminder Cadence Card
        item(key = "ledger_reminder_cadence") {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(30.dp),
                            shape = RoundedCornerShape(9.dp),
                            color = vaultColors.warningContainer
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.NotificationsActive,
                                    contentDescription = null,
                                    tint = vaultColors.warning,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text(
                            text = "Automatic Settlement Reminders",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = if (ledger.nextReminderAtMs > 0L) {
                            "Next reminder scheduled: ${LedgerFormatting.formatShortDate(ledger.nextReminderAtMs)}"
                        } else {
                            "No balance outstanding — reminders paused until next lend or borrow."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!ledger.isArchived) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(3, 7, 14, 30).forEach { days ->
                                VaultFilterChip(
                                    selected = ledger.reminderIntervalDays == days,
                                    onClick = { onUpdateReminderCadence(ledger, days) },
                                    label = "Every ${days}d"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Audit Trail Header
        item(key = "ledger_activity_header") {
            VaultSectionHeader(
                title = "Activity Log (${entries.size})",
                trailing = if (!ledger.isArchived) {
                    {
                        TextButton(onClick = { onArchiveLedger(ledger) }) {
                            Icon(
                                imageVector = Icons.Filled.Archive,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Archive",
                                maxLines = 1,
                                softWrap = false,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else null
            )
        }

        if (entries.isEmpty()) {
            item(key = "empty_ledger_entries") {
                VaultEmptyStateCard(
                    icon = Icons.Filled.CheckCircle,
                    title = "No Lending Activity Yet",
                    subtitle = "Record your first lend, borrow, or settlement entry above to start tracking balances.",
                    lottieAsset = VaultLottieAsset.EMPTY_LEDGER
                )
            }
        } else {
            items(entries, key = { it.id }) { entry ->
                val (badgeLabel, badgeColor) = when (entry.entryType) {
                    "lend" -> "LENT" to MaterialTheme.colorScheme.primary
                    "borrow" -> "BORROWED" to vaultColors.warning
                    "reversal" -> "REVERSED" to MaterialTheme.colorScheme.error
                    else -> "SETTLED" to vaultColors.info
                }
                val actorAttribution = LendingBalanceEngine.entryActorLabel(entry, viewerUid)
                VaultCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = VaultSpacing.CardPadding, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                VaultStatusBadge(
                                    label = badgeLabel,
                                    tint = badgeColor
                                )
                                Text(
                                    text = actorAttribution,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (entry.note.isNotBlank()) {
                                Text(
                                    text = entry.note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = LedgerFormatting.formatShortDateTime(entry.occurredAtMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FittedAmountText(
                            text = LedgerFormatting.formatCents(entry.amountCents, ledger.currencyCode),
                            baseFontSize = 16.sp,
                            minFontSize = 13.sp,
                            textAlign = TextAlign.End
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(VaultSpacing.BottomClearance)) }
    }

    activeEntryModal?.let { entryType ->
        LendingEntryDialog(
            entryType = entryType,
            currencyCode = ledger.currencyCode,
            defaultAmountCents = if (entryType == "settlement") abs(perspective.viewerNetBalanceCents) else 0L,
            friendName = perspective.counterpartyName,
            isSubmitting = isSubmittingEntry,
            onDismiss = { activeEntryModal = null },
            onConfirm = { cents, note ->
                activeEntryModal = null
                if (entryType == "settlement") {
                    onRequestSettle(ledger, cents, note)
                } else {
                    onRecordActivity(ledger, entryType, cents, note)
                }
            }
        )
    }
}

@Composable
private fun CountStatChip(
    label: String,
    countText: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val metrics = VaultTheme.metrics
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (metrics.isSmallWidth) 8.dp else 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FittedAmountText(
                text = countText,
                baseFontSize = 19.sp,
                minFontSize = 14.sp,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateSharedLedgerDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, friendName: String, reminderDays: Int) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var friendName by remember { mutableStateOf("") }
    var reminderDays by remember { mutableIntStateOf(7) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = "New Lending Dashboard",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(60) },
                    label = { Text("Dashboard Title") },
                    placeholder = { Text("e.g. Weekend Trip, Coffee Tab") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ledger_title_input")
                )
                OutlinedTextField(
                    value = friendName,
                    onValueChange = { friendName = it.take(50) },
                    label = { Text("Friend's Name") },
                    placeholder = { Text("e.g. Maya Patel") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ledger_friend_input")
                )
                Text(
                    text = "Settlement Reminder Cadence",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(3, 7, 14, 30).forEach { days ->
                        VaultFilterChip(
                            selected = reminderDays == days,
                            onClick = { reminderDays = days },
                            label = "${days}d"
                        )
                    }
                }
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Create",
                onClick = { onCreate(title, friendName, reminderDays) },
                enabled = title.isNotBlank() && friendName.isNotBlank(),
                minHeight = 44.dp,
                modifier = Modifier.testTag("confirm_create_ledger_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}

@Composable
private fun JoinSharedLedgerDialog(
    onDismiss: () -> Unit,
    onJoin: (inviteCode: String) -> Unit
) {
    var code by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = "Join Shared Dashboard",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Enter the invite code shared by your friend (format: VL-XXXXXXXXXX).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().take(15) },
                    label = { Text("Invite Code") },
                    placeholder = { Text("VL-7K9M2P4X8Q") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("join_invite_code_input")
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Join",
                onClick = { onJoin(code) },
                enabled = code.trim().matches(Regex("^VL-[A-Z0-9]{6,12}$")),
                minHeight = 44.dp,
                modifier = Modifier.testTag("confirm_join_ledger_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}

@Composable
private fun LendingEntryDialog(
    entryType: String,
    currencyCode: String,
    defaultAmountCents: Long,
    friendName: String,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (amountCents: Long, note: String) -> Unit
) {
    val fractionDigits = LedgerFormatting.fractionDigitsFor(currencyCode)
    var amountText by remember {
        mutableStateOf(
            if (defaultAmountCents > 0L) {
                LedgerFormatting.formatMinorUnitsForInput(defaultAmountCents, currencyCode)
            } else ""
        )
    }
    var note by remember { mutableStateOf("") }
    var hasSubmitted by remember { mutableStateOf(false) }

    val title = when (entryType) {
        "lend" -> "Lend to $friendName"
        "borrow" -> "Borrow from $friendName"
        else -> "Settle Debt"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { input ->
                        amountText = if (fractionDigits == 0) {
                            input.filter { ch -> ch.isDigit() }
                        } else {
                            input.filter { ch -> ch.isDigit() || ch == '.' }
                        }
                    },
                    label = { Text("Amount ($currencyCode)") },
                    placeholder = { Text(if (fractionDigits == 0) "0" else "0.00") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    isError = entryType == "settlement" &&
                        defaultAmountCents > 0L &&
                        (LedgerFormatting.parseAmountToMinorUnits(amountText, currencyCode) ?: 0L) > defaultAmountCents,
                    supportingText = if (entryType == "settlement" && defaultAmountCents > 0L) {
                        val parsed = LedgerFormatting.parseAmountToMinorUnits(amountText, currencyCode)
                        if (parsed != null && parsed > defaultAmountCents) {
                            {
                                Text(
                                    text = "Exceeds outstanding balance (${LedgerFormatting.formatCents(defaultAmountCents, currencyCode)}). Settle in full, then add a separate lend/borrow entry for the remainder.",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        } else {
                            {
                                Text(
                                    text = "Up to ${LedgerFormatting.formatCents(defaultAmountCents, currencyCode)} outstanding."
                                )
                            }
                        }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lending_amount_input")
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Memo / Reason") },
                    placeholder = { Text("e.g. Concert tickets, Dinner split") },
                    maxLines = 2,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lending_note_input")
                )
            }
        },
        confirmButton = {
            val parsedMinorUnits = LedgerFormatting.parseAmountToMinorUnits(amountText, currencyCode)
            val exceedsSettlementLimit = entryType == "settlement" &&
                (defaultAmountCents <= 0L || (parsedMinorUnits != null && parsedMinorUnits > defaultAmountCents))
            val busy = isSubmitting || hasSubmitted
            VaultPrimaryButton(
                text = if (busy) "Saving..." else "Confirm",
                onClick = {
                    val minorUnits = parsedMinorUnits ?: return@VaultPrimaryButton
                    if (busy || exceedsSettlementLimit) return@VaultPrimaryButton
                    hasSubmitted = true
                    onConfirm(minorUnits, note)
                },
                enabled = parsedMinorUnits != null && !exceedsSettlementLimit && !busy,
                minHeight = 44.dp,
                modifier = Modifier.testTag("confirm_lending_entry_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}
