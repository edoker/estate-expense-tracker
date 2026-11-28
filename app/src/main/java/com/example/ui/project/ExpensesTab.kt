package com.example.ui.project

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Expense
import com.example.data.model.ExpenseAttachment
import com.example.data.model.ProjectMember
import com.example.data.util.TagMatchMode
import com.example.data.util.TagUtils
import com.example.data.util.formatDate
import com.example.data.util.formatIndianCurrency
import com.example.data.util.matchesExpenseSearch
import com.example.ui.components.PartnerCard
import com.example.ui.components.PartnerChip
import com.example.ui.components.PartnerChipVariant
import com.example.ui.components.PartnerDateDivider
import com.example.ui.components.PartnerIcon
import com.example.ui.components.PartnerIconType
import com.example.ui.components.PartnerOutlinedButton
import com.example.ui.components.PartnerSearchBar
import com.example.ui.theme.PartnerTheme
import com.google.firebase.Timestamp

enum class LedgerFilter {
    ALL,
    GAVE,
    GOT
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpensesTab(
    projectId: String,
    expenses: List<Expense>,
    projectTags: List<String>,
    members: Map<String, ProjectMember>,
    currentUserId: String,
    currentUserName: String,
    onGenerateExpenseId: () -> String,
    onCreateExpense: (
        supplierName: String,
        supplierPhone: String?,
        amount: Double,
        date: Timestamp,
        paidByUid: String,
        note: String?,
        type: String,
        paymentMode: String,
        tags: List<String>,
        attachments: List<ExpenseAttachment>,
        expenseId: String
    ) -> Unit,
    onUpdateExpense: (
        oldExpense: Expense,
        supplierName: String,
        supplierPhone: String?,
        amount: Double,
        date: Timestamp,
        paidByUid: String,
        note: String?,
        type: String,
        paymentMode: String,
        tags: List<String>,
        attachments: List<ExpenseAttachment>
    ) -> Unit,
    onCreateTag: (rawTagName: String, onResult: (Result<String>) -> Unit) -> Unit,
    onRenameTag: (oldTag: String, newTag: String, onResult: (Result<Pair<String, Int>>) -> Unit) -> Unit,
    onDeleteTag: (tagName: String, usageCount: Int, onResult: (Result<Unit>) -> Unit) -> Unit,
    onDeleteExpense: (expense: Expense) -> Unit,
    onRemoveAttachment: (expense: Expense, attachment: ExpenseAttachment) -> Unit,
    onExpenseClick: (Expense) -> Unit = {}
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val dimens = PartnerTheme.dimens

    var showAddSheet by remember { mutableStateOf(false) }
    var showTagFilterSheet by remember { mutableStateOf(false) }
    var showManageTagsSheet by remember { mutableStateOf(false) }

    var activeFilter by remember { mutableStateOf(LedgerFilter.ALL) }
    var selectedMemberUid by remember { mutableStateOf<String?>(null) }
    var selectedFilterTags by remember { mutableStateOf<Set<String>>(emptySet()) }
    var tagMatchMode by remember { mutableStateOf(TagMatchMode.ANY) }
    var memberFilterMenuExpanded by remember { mutableStateOf(false) }
    var partnerBreakdownExpanded by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }

    val totalGave = remember(expenses) {
        expenses.filter { !it.isIncome }.sumOf { it.amount }
    }
    val totalGot = remember(expenses) {
        expenses.filter { it.isIncome }.sumOf { it.amount }
    }
    val netBalance = totalGot - totalGave

    val filteredExpenses = remember(expenses, activeFilter, selectedMemberUid, selectedFilterTags, tagMatchMode, searchQuery) {
        expenses.filter { txn ->
            val matchesType = when (activeFilter) {
                LedgerFilter.ALL -> true
                LedgerFilter.GAVE -> !txn.isIncome
                LedgerFilter.GOT -> txn.isIncome
            }
            val matchesMember = selectedMemberUid == null || txn.paidByUid == selectedMemberUid
            val matchesTags = TagUtils.matchesTagFilter(txn.tags, selectedFilterTags, tagMatchMode)
            val matchesSearch = matchesExpenseSearch(txn, searchQuery, members)
            matchesType && matchesMember && matchesTags && matchesSearch
        }
    }

    // Group filtered expenses by formatted date string
    val groupedExpenses = remember(filteredExpenses) {
        filteredExpenses.groupBy {
            (it.date ?: it.createdAt ?: Timestamp.now()).formatDate()
        }
    }

    val partnerTotals = remember(expenses, members) {
        members.mapValues { (uid, _) ->
            val memberGave = expenses.filter { it.paidByUid == uid && !it.isIncome }.sumOf { it.amount }
            val memberGot = expenses.filter { it.paidByUid == uid && it.isIncome }.sumOf { it.amount }
            memberGave to memberGot
        }
    }

    Scaffold(
        floatingActionButton = {
            // Single "+" button bottom right that opens Add sheet directly
            FloatingActionButton(
                onClick = { showAddSheet = true },
                containerColor = colors.accentButtonFill,
                contentColor = colors.accentButtonText,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .size(56.dp)
                    .testTag("add_transaction_fab")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add Entry",
                    modifier = Modifier.size(28.dp)
                )
            }
        },
        containerColor = colors.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = dimens.screenPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // -----------------------------------------------------------------
            // Summary Dashboard Card: Net balance large, Got/Gave, collapsible partner breakdown
            // -----------------------------------------------------------------
            item {
                PartnerCard(
                    modifier = Modifier.testTag("transaction_summary_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "NET BALANCE",
                            style = typography.smallLabel,
                            color = colors.textMuted
                        )

                        // Net Balance large (30px/700)
                        val netSign = when {
                            netBalance > 0 -> "+ "
                            netBalance < 0 -> "− "
                            else -> ""
                        }
                        val netColor = when {
                            netBalance > 0 -> colors.gotGreen
                            netBalance < 0 -> colors.gaveRed
                            else -> colors.text
                        }
                        Text(
                            text = "$netSign${formatIndianCurrency(kotlin.math.abs(netBalance))}",
                            style = typography.netBalance,
                            color = netColor,
                            modifier = Modifier.testTag("net_balance_text")
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        // Got, Gave, and Expandable Partners row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "GOT",
                                    style = typography.smallLabel,
                                    color = colors.textMuted
                                )
                                Text(
                                    text = formatIndianCurrency(totalGot),
                                    style = typography.cardName,
                                    color = colors.gotGreen
                                )
                            }

                            Column {
                                Text(
                                    text = "GAVE",
                                    style = typography.smallLabel,
                                    color = colors.textMuted
                                )
                                Text(
                                    text = formatIndianCurrency(totalGave),
                                    style = typography.cardName,
                                    color = colors.gaveRed
                                )
                            }

                            // Collapsible "X PARTNERS ›" row
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { partnerBreakdownExpanded = !partnerBreakdownExpanded }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                    .testTag("toggle_partner_breakdown")
                            ) {
                                Text(
                                    text = "${members.size} PARTNERS ${if (partnerBreakdownExpanded) "⌵" else "›"}",
                                    style = typography.smallLabel,
                                    color = colors.textMuted
                                )
                            }
                        }

                        // Collapsed partner breakdown expanded view
                        AnimatedVisibility(
                            visible = partnerBreakdownExpanded,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(colors.divider)
                                )

                                members.forEach { (uid, member) ->
                                    val isMe = uid == currentUserId
                                    val (memberGave, memberGot) = partnerTotals[uid] ?: (0.0 to 0.0)
                                    val displayName = member.name.ifBlank { member.email }
                                    val labelName = if (isMe) "$displayName (Me)" else displayName

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = labelName,
                                            style = typography.body,
                                            color = colors.text
                                        )
                                        Text(
                                            text = "Gave ${formatIndianCurrency(memberGave)} · Got ${formatIndianCurrency(memberGot)}",
                                            style = typography.notes,
                                            color = colors.textMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // -----------------------------------------------------------------
            // Search Bar: Search across amount paid/received, paid to, and note
            // -----------------------------------------------------------------
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PartnerSearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = "Search amount, paid to, note, tag...",
                        modifier = Modifier.testTag("expenses_search_bar"),
                        onClear = { searchQuery = "" }
                    )

                    if (searchQuery.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${filteredExpenses.size} result${if (filteredExpenses.size == 1) "" else "s"} for \"$searchQuery\"",
                                style = typography.notes.copy(fontWeight = FontWeight.Medium),
                                color = colors.accent,
                                modifier = Modifier.testTag("search_results_count")
                            )

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { searchQuery = "" }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .testTag("clear_search_text_button")
                            ) {
                                Text(
                                    text = "CLEAR SEARCH",
                                    style = typography.smallLabel.copy(fontSize = 11.sp),
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }
            }

            // -----------------------------------------------------------------
            // Two-Row Filter Layout:
            // Row 1: All N | Gave N | Got N
            // Row 2: Member: All ▾ | # Tags [N] ▾
            // Plus active tag filter summary bar when tags are selected
            // -----------------------------------------------------------------
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val baseMatchesWithoutType = remember(expenses, selectedMemberUid, selectedFilterTags, tagMatchMode, searchQuery) {
                        expenses.filter { txn ->
                            (selectedMemberUid == null || txn.paidByUid == selectedMemberUid) &&
                                TagUtils.matchesTagFilter(txn.tags, selectedFilterTags, tagMatchMode) &&
                                matchesExpenseSearch(txn, searchQuery, members)
                        }
                    }
                    val countAll = baseMatchesWithoutType.size
                    val countGave = baseMatchesWithoutType.count { !it.isIncome }
                    val countGot = baseMatchesWithoutType.count { it.isIncome }

                    // Row 1: All | Gave | Got
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PartnerChip(
                            label = "All $countAll",
                            selected = activeFilter == LedgerFilter.ALL,
                            onClick = { activeFilter = LedgerFilter.ALL },
                            variant = PartnerChipVariant.DEFAULT,
                            modifier = Modifier.weight(1f),
                            testTag = "filter_chip_all"
                        )

                        PartnerChip(
                            label = "Gave $countGave",
                            selected = activeFilter == LedgerFilter.GAVE,
                            onClick = { activeFilter = LedgerFilter.GAVE },
                            variant = PartnerChipVariant.GAVE,
                            modifier = Modifier.weight(1f),
                            testTag = "filter_chip_gave"
                        )

                        PartnerChip(
                            label = "Got $countGot",
                            selected = activeFilter == LedgerFilter.GOT,
                            onClick = { activeFilter = LedgerFilter.GOT },
                            variant = PartnerChipVariant.GOT,
                            modifier = Modifier.weight(1f),
                            testTag = "filter_chip_got"
                        )
                    }

                    // Row 2: Member dropdown | # Tags filter
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Member Dropdown Chip
                        Box(modifier = Modifier.weight(1f)) {
                            val memberLabel = if (selectedMemberUid == null) {
                                "Member: All ▾"
                            } else {
                                val name = members[selectedMemberUid]?.name?.ifBlank { members[selectedMemberUid]?.email } ?: "Partner"
                                "${name.take(10)} ▾"
                            }

                            PartnerChip(
                                label = memberLabel,
                                selected = selectedMemberUid != null,
                                onClick = { memberFilterMenuExpanded = true },
                                variant = PartnerChipVariant.DEFAULT,
                                modifier = Modifier.fillMaxWidth(),
                                testTag = "filter_chip_member"
                            )

                            DropdownMenu(
                                expanded = memberFilterMenuExpanded,
                                onDismissRequest = { memberFilterMenuExpanded = false },
                                modifier = Modifier.background(colors.surface)
                            ) {
                                val allMemberBaseCount = expenses.count { txn ->
                                    TagUtils.matchesTagFilter(txn.tags, selectedFilterTags, tagMatchMode) &&
                                        matchesExpenseSearch(txn, searchQuery, members)
                                }
                                DropdownMenuItem(
                                    text = { Text("Member: All ($allMemberBaseCount)", style = typography.body, color = colors.text) },
                                    onClick = {
                                        selectedMemberUid = null
                                        memberFilterMenuExpanded = false
                                    }
                                )

                                members.forEach { (uid, member) ->
                                    val name = member.name.ifBlank { member.email }
                                    val count = expenses.count { txn ->
                                        txn.paidByUid == uid &&
                                            TagUtils.matchesTagFilter(txn.tags, selectedFilterTags, tagMatchMode) &&
                                            matchesExpenseSearch(txn, searchQuery, members)
                                    }
                                    DropdownMenuItem(
                                        text = { Text("$name ($count)", style = typography.body, color = colors.text) },
                                        onClick = {
                                            selectedMemberUid = uid
                                            memberFilterMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        // Tags Filter Chip ("# Tags [2] ▾")
                        val hasSelectedTags = selectedFilterTags.isNotEmpty()
                        PartnerChip(
                            label = "# Tags",
                            selected = hasSelectedTags,
                            onClick = { showTagFilterSheet = true },
                            variant = PartnerChipVariant.DEFAULT,
                            trailingIcon = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (hasSelectedTags) {
                                        Box(
                                            modifier = Modifier
                                                .size(21.dp)
                                                .clip(CircleShape)
                                                .background(colors.accentButtonFill),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "${selectedFilterTags.size}",
                                                style = typography.smallLabel.copy(fontSize = 11.sp),
                                                color = colors.accentButtonText
                                            )
                                        }
                                    }
                                    Text(
                                        text = "▾",
                                        style = typography.chip,
                                        color = if (hasSelectedTags) colors.accent else colors.text
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "filter_chip_tags"
                        )
                    }

                    // Active tag filter summary bar
                    if (selectedFilterTags.isNotEmpty()) {
                        val tagCount = selectedFilterTags.size
                        val tagWord = if (tagCount == 1) "tag" else "tags"
                        val modeHint = if (tagMatchMode == TagMatchMode.ALL && tagCount > 1) " (all)" else ""
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 2.dp)
                                .testTag("tag_filter_summary_bar"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "Showing ",
                                    style = typography.notes,
                                    color = colors.textSecondary
                                )
                                Text(
                                    text = "${filteredExpenses.size} of ${expenses.size}",
                                    style = typography.notes.copy(fontWeight = FontWeight.Bold),
                                    color = colors.text
                                )
                                Text(
                                    text = " · filtered by $tagCount $tagWord$modeHint",
                                    style = typography.notes,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { selectedFilterTags = emptySet() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("clear_tag_filter_button")
                            ) {
                                Text(
                                    text = "CLEAR",
                                    style = typography.smallLabel.copy(fontSize = 11.5.sp),
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }
            }

            // -----------------------------------------------------------------
            // Grouped Transaction Cards with Date Dividers
            // -----------------------------------------------------------------
            if (filteredExpenses.isEmpty()) {
                item {
                    val hasSearch = searchQuery.isNotBlank()
                    val hasTagFilter = selectedFilterTags.isNotEmpty()
                    PartnerCard(
                        modifier = Modifier.testTag("empty_expenses_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(dimens.iconSquareRadius))
                                    .background(colors.accentSoft),
                                contentAlignment = Alignment.Center
                            ) {
                                PartnerIcon(
                                    type = if (hasSearch || hasTagFilter) PartnerIconType.SEARCH else PartnerIconType.TAB_EXPENSES,
                                    tint = colors.accent,
                                    size = 24.dp
                                )
                            }

                            Text(
                                text = if (hasSearch || hasTagFilter) "No matching entries" else "No transactions found",
                                style = typography.cardName,
                                color = colors.text,
                                modifier = Modifier.testTag("empty_expenses_title")
                            )

                            Text(
                                text = when {
                                    hasSearch && hasTagFilter -> "No entries matched \"$searchQuery\" with the selected tags."
                                    hasTagFilter -> "No entries matched the selected tag filter."
                                    hasSearch -> "No entries matched \"$searchQuery\" in amount, paid to, notes, or tags."
                                    else -> "Tap the + button to record payments or receipts."
                                },
                                style = typography.body,
                                color = colors.textMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.testTag("empty_expenses_subtitle")
                            )

                            if (hasSearch || hasTagFilter) {
                                Spacer(modifier = Modifier.height(4.dp))
                                PartnerOutlinedButton(
                                    text = when {
                                        hasSearch && hasTagFilter -> "Clear filters"
                                        hasTagFilter -> "Clear tag filters"
                                        else -> "Clear search"
                                    },
                                    onClick = {
                                        searchQuery = ""
                                        selectedFilterTags = emptySet()
                                    },
                                    height = 42.dp,
                                    testTag = "clear_search_button_empty_state"
                                )
                            }
                        }
                    }
                }
            } else {
                groupedExpenses.forEach { (dateStr, txnsOnDate) ->
                    item(key = "divider_$dateStr") {
                        PartnerDateDivider(dateText = dateStr)
                    }

                    items(txnsOnDate.size, key = { txnsOnDate[it].id }) { index ->
                        val expense = txnsOnDate[index]
                        val isIncome = expense.isIncome
                        val partnerName = members[expense.paidByUid]?.name?.ifBlank { members[expense.paidByUid]?.email } ?: "Partner"
                        val actionLabel = if (isIncome) "Received by $partnerName" else "Paid by $partnerName"

                        PartnerCard(
                            onClick = { onExpenseClick(expense) },
                            modifier = Modifier.testTag("expense_item_${expense.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 48px rounded square with tinted fill and bold direction arrow
                                val iconBoxBg = if (isIncome) colors.gotSoft else colors.gaveSoft
                                val iconBoxBorder = if (isIncome) colors.gotGreen else colors.gaveRed
                                val iconTint = if (isIncome) colors.gotGreen else colors.gaveRed

                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(dimens.iconSquareRadius))
                                        .background(iconBoxBg)
                                        .border(dimens.emphasizedBorder, iconBoxBorder, RoundedCornerShape(dimens.iconSquareRadius)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    PartnerIcon(
                                        type = if (isIncome) PartnerIconType.ARROW_IN else PartnerIconType.ARROW_OUT,
                                        tint = iconTint,
                                        size = 24.dp
                                    )
                                }

                                Spacer(modifier = Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = expense.supplierName,
                                            style = typography.cardName,
                                            color = colors.text,
                                            maxLines = 1,
                                            modifier = Modifier.weight(1f)
                                        )

                                        // Signed amount: "− ₹1,25,000" in gaveRed, "+ ₹10,004" in gotGreen
                                        val prefix = if (isIncome) "+ " else "− "
                                        val amountColor = if (isIncome) colors.gotGreen else colors.gaveRed
                                        Text(
                                            text = "$prefix${formatIndianCurrency(expense.amount)}",
                                            style = typography.amountList,
                                            color = amountColor,
                                            modifier = Modifier.testTag("expense_amount_${expense.id}")
                                        )
                                    }

                                    if (!expense.note.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = expense.note,
                                            style = typography.notes,
                                            color = colors.textMuted,
                                            maxLines = 1
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    // Chips row: "PAID BY <MEMBER>" and payment mode
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        // Paid/Received by chip
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(colors.surface)
                                                .border(dimens.standardBorder, colors.border, RoundedCornerShape(6.dp))
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = actionLabel.uppercase(),
                                                style = typography.smallLabel.copy(fontSize = 10.sp),
                                                color = colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        // Payment mode chip
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(colors.surface)
                                                .border(dimens.standardBorder, colors.border, RoundedCornerShape(6.dp))
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = expense.paymentMode.ifBlank { "UPI" }.uppercase(),
                                                style = typography.smallLabel.copy(fontSize = 10.sp),
                                                color = colors.textMuted,
                                                maxLines = 1
                                            )
                                        }

                                        if (expense.attachments.isNotEmpty()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier
                                                    .padding(start = 2.dp)
                                                    .testTag("expense_attachment_indicator_${expense.id}")
                                            ) {
                                                PartnerIcon(
                                                    type = PartnerIconType.PAPERCLIP,
                                                    tint = colors.textMuted,
                                                    size = 13.dp
                                                )
                                                Text(
                                                    text = "${expense.attachments.size}",
                                                    style = typography.smallLabel.copy(
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    color = colors.textMuted
                                                )
                                            }
                                        }
                                    }

                                    // Tags row: "# CEMENT" "# LABOUR" pills below PAID BY / MODE
                                    if (expense.tags.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            expense.tags.forEach { tag ->
                                                EntryTagBadge(tag = tag)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(80.dp)) // padding for FAB
            }
        }
    }

    // Add entry bottom sheet
    if (showAddSheet) {
        ExpenseFormDialog(
            projectId = projectId,
            initialExpense = null,
            targetExpenseId = onGenerateExpenseId(),
            initialType = "GAVE",
            members = members,
            projectTags = projectTags,
            allExpenses = expenses,
            currentUserId = currentUserId,
            currentUserName = currentUserName,
            onCreateTag = onCreateTag,
            onRenameTag = onRenameTag,
            onDeleteTag = onDeleteTag,
            onDismiss = { showAddSheet = false },
            onSave = { supplier, phone, amount, date, paidBy, note, type, mode, tags, attachments, expenseId ->
                showAddSheet = false
                onCreateExpense(supplier, phone, amount, date, paidBy, note, type, mode, tags, attachments, expenseId)
            }
        )
    }

    // Filter by tags bottom sheet
    if (showTagFilterSheet) {
        TagFilterBottomSheet(
            projectTags = projectTags,
            allExpenses = expenses,
            initialSelectedTags = selectedFilterTags,
            initialMatchMode = tagMatchMode,
            computePreviewCount = { draftTags, draftMode ->
                expenses.count { txn ->
                    val matchesType = when (activeFilter) {
                        LedgerFilter.ALL -> true
                        LedgerFilter.GAVE -> !txn.isIncome
                        LedgerFilter.GOT -> txn.isIncome
                    }
                    val matchesMember = selectedMemberUid == null || txn.paidByUid == selectedMemberUid
                    val matchesTags = TagUtils.matchesTagFilter(txn.tags, draftTags, draftMode)
                    val matchesSearch = matchesExpenseSearch(txn, searchQuery, members)
                    matchesType && matchesMember && matchesTags && matchesSearch
                }
            },
            onOpenManageTags = {
                showTagFilterSheet = false
                showManageTagsSheet = true
            },
            onDismiss = { showTagFilterSheet = false },
            onApplyFilter = { tags, mode ->
                selectedFilterTags = tags
                tagMatchMode = mode
                showTagFilterSheet = false
            }
        )
    }

    // Manage tags bottom sheet opened from filter sheet
    if (showManageTagsSheet) {
        ManageTagsBottomSheet(
            projectTags = projectTags,
            allExpenses = expenses,
            onCreateTag = onCreateTag,
            onRenameTag = { oldTag, newTag, onResult ->
                onRenameTag(oldTag, newTag) { result ->
                    result.onSuccess { (normalizedNew, _) ->
                        if (selectedFilterTags.any { it.equals(oldTag, ignoreCase = true) }) {
                            selectedFilterTags = selectedFilterTags.map {
                                if (it.equals(oldTag, ignoreCase = true)) normalizedNew else it
                            }.toSet()
                        }
                    }
                    onResult(result)
                }
            },
            onDeleteTag = onDeleteTag,
            onDismiss = { showManageTagsSheet = false }
        )
    }
}
