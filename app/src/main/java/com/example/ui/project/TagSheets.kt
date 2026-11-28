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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Expense
import com.example.data.util.TagMatchMode
import com.example.data.util.TagUtils
import com.example.ui.components.PartnerBottomSheet
import com.example.ui.components.PartnerIcon
import com.example.ui.components.PartnerIconType
import com.example.ui.components.PartnerOutlinedButton
import com.example.ui.components.PartnerPrimaryButton
import com.example.ui.components.PartnerSearchBar
import com.example.ui.theme.PartnerTheme

/**
 * Draws a crisp dashed rounded rectangle border matching the "+ ADD TAG" and "+ CREATE NEW TAG" mockups.
 */
fun Modifier.dashedRoundedBorder(
    strokeWidth: Dp,
    color: Color,
    cornerRadius: Dp,
    dashLength: Dp = 6.dp,
    gapLength: Dp = 4.dp
): Modifier = this.drawBehind {
    val strokePx = strokeWidth.toPx()
    val cornerPx = cornerRadius.toPx()
    val dashPx = dashLength.toPx()
    val gapPx = gapLength.toPx()
    drawRoundRect(
        color = color,
        cornerRadius = CornerRadius(cornerPx, cornerPx),
        style = Stroke(
            width = strokePx,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, gapPx), 0f)
        )
    )
}

/**
 * Compact uppercase "# TAG" badge displayed on ledger cards and entry details.
 */
@Composable
fun EntryTagBadge(
    tag: String,
    modifier: Modifier = Modifier
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(colors.accentSoft)
            .border(1.2.dp, colors.accent, RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .testTag("entry_tag_badge_$tag")
    ) {
        Text(
            text = "# ${tag.uppercase()}",
            style = typography.smallLabel.copy(fontSize = 10.sp, letterSpacing = 0.4.sp),
            color = colors.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Removable blue-outlined tag pill shown inside the New/Edit Entry form ("# cement ×").
 */
@Composable
fun RemovableTagPill(
    tag: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val shape = RoundedCornerShape(10.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.accentSoft)
            .border(1.5.dp, colors.accent, shape)
            .clickable(onClick = onRemove)
            .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
            .testTag("remove_tag_pill_$tag"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "# $tag",
            style = typography.bodyBold.copy(fontSize = 13.5.sp),
            color = colors.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        PartnerIcon(
            type = PartnerIconType.CLOSE,
            tint = colors.accent,
            size = 13.dp
        )
    }
}

/**
 * Shared selectable checkbox row used in TagPickerBottomSheet and TagFilterBottomSheet.
 */
@Composable
private fun SelectableTagRow(
    tag: String,
    entryCount: Int,
    selected: Boolean,
    isHistoricalOnly: Boolean = false,
    onToggle: () -> Unit,
    testTag: String
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val dimens = PartnerTheme.dimens
    val shape = RoundedCornerShape(12.dp)

    val bg = if (selected) colors.accentSoft else colors.surface
    val borderCol = if (selected) colors.accent else colors.border
    val borderW = if (selected) dimens.emphasizedBorder else dimens.standardBorder

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(borderW, borderCol, shape)
            .clickable(onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 13.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Custom rounded checkbox
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) colors.accentButtonFill else colors.surface)
                .border(
                    width = 1.8.dp,
                    color = if (selected) colors.accent else colors.textMuted.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(6.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                PartnerIcon(
                    type = PartnerIconType.CHECK,
                    tint = colors.accentButtonText,
                    size = 15.dp
                )
            }
        }

        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "# $tag",
                style = typography.bodyBold.copy(fontSize = 15.sp),
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isHistoricalOnly) {
                Text(
                    text = "(past)",
                    style = typography.secondary,
                    color = colors.textMuted
                )
            }
        }

        val countLabel = if (entryCount == 1) "1 entry" else "$entryCount entries"
        Text(
            text = countLabel,
            style = typography.secondary.copy(fontSize = 12.5.sp),
            color = colors.textMuted
        )
    }
}

/**
 * Bottom sheet for selecting existing project tags or creating a new tag inline.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagPickerBottomSheet(
    projectTags: List<String>,
    allExpenses: List<Expense>,
    initialSelectedTags: List<String>,
    onCreateTag: (rawTagName: String, onResult: (Result<String>) -> Unit) -> Unit,
    onOpenManageTags: () -> Unit,
    onDismiss: () -> Unit,
    onConfirmSelection: (List<String>) -> Unit
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val searchFocusRequester = remember { FocusRequester() }

    var searchQuery by remember { mutableStateOf("") }
    var draftSelected by remember(initialSelectedTags) {
        mutableStateOf(TagUtils.normalizeTagList(initialSelectedTags))
    }
    var isCreating by remember { mutableStateOf(false) }
    var inlineError by remember { mutableStateOf<String?>(null) }

    val usageCounts = remember(allExpenses) {
        val counts = mutableMapOf<String, Int>()
        allExpenses.forEach { expense ->
            expense.tags.map { TagUtils.normalizeTagName(it) }.distinct().forEach { tag ->
                if (tag.isNotEmpty()) counts[tag] = (counts[tag] ?: 0) + 1
            }
        }
        counts
    }

    val normalizedQuery = TagUtils.normalizeTagName(searchQuery)
    val projectTagSet = remember(projectTags) { projectTags.map { TagUtils.normalizeTagName(it) }.toSet() }
    val allDisplayTags = remember(projectTags, draftSelected, usageCounts) {
        val activeSorted = projectTags
            .map { TagUtils.normalizeTagName(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedWith(compareByDescending<String> { usageCounts[it] ?: 0 }.thenBy { it })
        val extraSelected = draftSelected.filter { it !in projectTagSet }
        activeSorted + extraSelected
    }

    val filteredTags = remember(allDisplayTags, normalizedQuery) {
        if (normalizedQuery.isEmpty()) allDisplayTags
        else allDisplayTags.filter { it.contains(normalizedQuery, ignoreCase = true) }
    }

    val exactMatchExists = normalizedQuery.isNotEmpty() && projectTagSet.contains(normalizedQuery)
    val canCreate = normalizedQuery.isNotEmpty() && !exactMatchExists && !isCreating

    PartnerBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        testTag = "tag_picker_sheet"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Add tags | MANAGE
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Add tags",
                    style = typography.screenTitle.copy(fontSize = 20.sp),
                    color = colors.text
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenManageTags() }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("open_manage_tags_button")
                ) {
                    Text(
                        text = "MANAGE",
                        style = typography.smallLabel.copy(fontSize = 12.sp),
                        color = colors.accent
                    )
                }
            }

            // Search or create input
            PartnerSearchBar(
                query = searchQuery,
                onQueryChange = {
                    searchQuery = it
                    inlineError = null
                },
                placeholder = "Search or create a tag",
                modifier = Modifier
                    .focusRequester(searchFocusRequester)
                    .testTag("tag_picker_search_bar")
            )

            // Dashed "+ CREATE NEW TAG" action banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (canCreate) colors.accentSoft else colors.surface)
                    .dashedRoundedBorder(
                        strokeWidth = 1.5.dp,
                        color = if (exactMatchExists) colors.border else colors.accent,
                        cornerRadius = 12.dp
                    )
                    .clickable(enabled = !isCreating) {
                        if (normalizedQuery.isEmpty()) {
                            runCatching { searchFocusRequester.requestFocus() }
                        } else if (exactMatchExists) {
                            if (normalizedQuery !in draftSelected && draftSelected.size < TagUtils.MAX_EXPENSE_TAGS) {
                                draftSelected = draftSelected + normalizedQuery
                            }
                            searchQuery = ""
                        } else {
                            isCreating = true
                            inlineError = null
                            onCreateTag(normalizedQuery) { result ->
                                isCreating = false
                                result.onSuccess { createdTag ->
                                    if (createdTag !in draftSelected && draftSelected.size < TagUtils.MAX_EXPENSE_TAGS) {
                                        draftSelected = draftSelected + createdTag
                                    }
                                    searchQuery = ""
                                }.onFailure { err ->
                                    inlineError = err.localizedMessage ?: "Failed to create tag"
                                }
                            }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("create_new_tag_banner"),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isCreating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.accent
                        )
                    } else {
                        PartnerIcon(
                            type = PartnerIconType.PLUS,
                            tint = if (exactMatchExists) colors.textMuted else colors.accent,
                            size = 18.dp
                        )
                    }
                    val bannerText = when {
                        isCreating -> "CREATING \"# $normalizedQuery\"..."
                        normalizedQuery.isEmpty() -> "CREATE NEW TAG · type a name above"
                        exactMatchExists -> "TAG \"# $normalizedQuery\" ALREADY EXISTS · tap to select"
                        else -> "CREATE NEW TAG · \"# $normalizedQuery\""
                    }
                    Text(
                        text = bannerText,
                        style = typography.bodyBold.copy(fontSize = 13.5.sp),
                        color = if (exactMatchExists) colors.textMuted else colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (inlineError != null) {
                Text(
                    text = inlineError!!,
                    style = typography.notes,
                    color = colors.dangerRed,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            // Selectable tag list
            if (filteredTags.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (allDisplayTags.isEmpty()) {
                            "No project tags yet. Type a name above to create your first tag."
                        } else {
                            "No matching tags. Tap above to create \"# $normalizedQuery\"."
                        },
                        style = typography.notes,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredTags, key = { it }) { tag ->
                        val isSelected = tag in draftSelected
                        SelectableTagRow(
                            tag = tag,
                            entryCount = usageCounts[tag] ?: 0,
                            selected = isSelected,
                            isHistoricalOnly = tag !in projectTagSet,
                            onToggle = {
                                draftSelected = if (isSelected) {
                                    draftSelected - tag
                                } else if (draftSelected.size < TagUtils.MAX_EXPENSE_TAGS) {
                                    draftSelected + tag
                                } else {
                                    inlineError = "Up to ${TagUtils.MAX_EXPENSE_TAGS} tags per entry"
                                    draftSelected
                                }
                            },
                            testTag = "tag_picker_row_$tag"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            val doneText = if (draftSelected.isEmpty()) {
                "DONE"
            } else {
                "DONE · ${draftSelected.size} SELECTED"
            }
            PartnerPrimaryButton(
                text = doneText,
                onClick = { onConfirmSelection(draftSelected) },
                testTag = "tag_picker_done_button"
            )

            Text(
                text = "TAGS ARE SHARED WITH EVERY PARTNER ON THIS PROJECT",
                style = typography.smallLabel.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                color = colors.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Bottom sheet for creating, renaming (updating across all entries), and deleting (keeping on existing entries) project tags.
 * Accessible to any project member.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageTagsBottomSheet(
    projectTags: List<String>,
    allExpenses: List<Expense>,
    onCreateTag: (rawTagName: String, onResult: (Result<String>) -> Unit) -> Unit,
    onRenameTag: (oldTag: String, newTag: String, onResult: (Result<Pair<String, Int>>) -> Unit) -> Unit,
    onDeleteTag: (tagName: String, usageCount: Int, onResult: (Result<Unit>) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val dimens = PartnerTheme.dimens
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var newTagInput by remember { mutableStateOf("") }
    var newTagError by remember { mutableStateOf<String?>(null) }
    var isCreating by remember { mutableStateOf(false) }

    var pendingDeleteTag by remember { mutableStateOf<String?>(null) }
    var pendingRenameTag by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf<String?>(null) }
    var isMutating by remember { mutableStateOf(false) }

    val usageCounts = remember(allExpenses) {
        val counts = mutableMapOf<String, Int>()
        allExpenses.forEach { expense ->
            expense.tags.map { TagUtils.normalizeTagName(it) }.distinct().forEach { tag ->
                if (tag.isNotEmpty()) counts[tag] = (counts[tag] ?: 0) + 1
            }
        }
        counts
    }

    val sortedTags = remember(projectTags, usageCounts) {
        projectTags
            .map { TagUtils.normalizeTagName(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedWith(compareByDescending<String> { usageCounts[it] ?: 0 }.thenBy { it })
    }

    PartnerBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        testTag = "manage_tags_sheet"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Manage tags | DONE
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Manage tags",
                    style = typography.screenTitle.copy(fontSize = 20.sp),
                    color = colors.text
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("manage_tags_done_button")
                ) {
                    Text(
                        text = "DONE",
                        style = typography.smallLabel.copy(fontSize = 12.sp),
                        color = colors.accent
                    )
                }
            }

            Text(
                text = "All project members can create, rename, and delete tags.",
                style = typography.notes,
                color = colors.textMuted
            )

            // Quick-add tag bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val normalizedNew = TagUtils.normalizeTagName(newTagInput)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surface)
                        .border(dimens.standardBorder, colors.border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (newTagInput.isEmpty()) {
                        Text(
                            text = "New tag name",
                            style = typography.body,
                            color = colors.textMuted.copy(alpha = 0.65f)
                        )
                    }
                    BasicTextField(
                        value = newTagInput,
                        onValueChange = {
                            newTagInput = it
                            newTagError = null
                        },
                        singleLine = true,
                        textStyle = typography.bodyBold.copy(color = colors.text),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (normalizedNew.isNotEmpty() && !isCreating) {
                                isCreating = true
                                onCreateTag(normalizedNew) { res ->
                                    isCreating = false
                                    res.onSuccess {
                                        newTagInput = ""
                                        newTagError = null
                                    }.onFailure { err ->
                                        newTagError = err.localizedMessage ?: "Failed to create tag"
                                    }
                                }
                            }
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manage_tags_create_input")
                    )
                }

                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (normalizedNew.isNotEmpty() && !isCreating) colors.accentButtonFill else colors.border)
                        .clickable(enabled = normalizedNew.isNotEmpty() && !isCreating) {
                            if (sortedTags.any { it.equals(normalizedNew, ignoreCase = true) }) {
                                newTagError = "Tag #$normalizedNew already exists"
                                return@clickable
                            }
                            isCreating = true
                            newTagError = null
                            onCreateTag(normalizedNew) { res ->
                                isCreating = false
                                res.onSuccess {
                                    newTagInput = ""
                                }.onFailure { err ->
                                    newTagError = err.localizedMessage ?: "Failed to create tag"
                                }
                            }
                        }
                        .padding(horizontal = 16.dp)
                        .testTag("manage_tags_add_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isCreating) "..." else "+ ADD",
                        style = typography.smallLabel.copy(fontSize = 12.sp),
                        color = if (normalizedNew.isNotEmpty() && !isCreating) colors.accentButtonText else colors.textMuted
                    )
                }
            }

            if (newTagError != null) {
                Text(
                    text = newTagError!!,
                    style = typography.notes,
                    color = colors.dangerRed
                )
            }

            if (sortedTags.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No project tags yet. Add one above so everyone in this project can reuse it.",
                        style = typography.notes,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(sortedTags, key = { it }) { tag ->
                        val count = usageCounts[tag] ?: 0
                        val entryWord = if (count == 1) "entry" else "entries"
                        val isConfirmingDelete = pendingDeleteTag == tag
                        val isRenaming = pendingRenameTag == tag

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Standard tag row (hidden when inline delete confirmation replaces it)
                            if (!isConfirmingDelete && !isRenaming) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.surface)
                                        .border(dimens.standardBorder, colors.border, RoundedCornerShape(14.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("manage_tag_row_$tag"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Red-outlined delete icon square
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(colors.surface)
                                            .border(1.5.dp, colors.gaveRed, RoundedCornerShape(11.dp))
                                            .clickable(enabled = !isMutating) {
                                                pendingRenameTag = null
                                                pendingDeleteTag = tag
                                                actionError = null
                                            }
                                            .testTag("manage_tag_delete_btn_$tag"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        PartnerIcon(
                                            type = PartnerIconType.AUDIT_DELETED,
                                            tint = colors.gaveRed,
                                            size = 19.dp
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "# $tag",
                                            style = typography.bodyBold.copy(fontSize = 15.sp),
                                            color = colors.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$count $entryWord",
                                            style = typography.secondary,
                                            color = colors.textMuted
                                        )
                                    }

                                    // Accent-outlined rename icon square
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(colors.accentSoft)
                                            .border(1.5.dp, colors.accent, RoundedCornerShape(11.dp))
                                            .clickable(enabled = !isMutating) {
                                                pendingDeleteTag = null
                                                pendingRenameTag = tag
                                                renameInput = tag
                                                actionError = null
                                            }
                                            .testTag("manage_tag_rename_btn_$tag"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        PartnerIcon(
                                            type = PartnerIconType.AUDIT_EDITED,
                                            tint = colors.accent,
                                            size = 18.dp
                                        )
                                    }
                                }
                            }

                            // Inline Delete Confirmation Card (matches Manage_tags mockup + confirmed keep-on-entries copy)
                            AnimatedVisibility(
                                visible = isConfirmingDelete,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.gaveSoft)
                                        .border(dimens.emphasizedBorder, colors.gaveRed, RoundedCornerShape(14.dp))
                                        .padding(16.dp)
                                        .testTag("delete_tag_confirm_card_$tag"),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Delete # $tag?",
                                        style = typography.cardName.copy(fontSize = 17.sp),
                                        color = colors.gaveRed
                                    )
                                    Text(
                                        text = if (count > 0) {
                                            "Used on $count $entryWord. Existing entries keep this tag; it is removed only from the picker for future entries. The change is recorded in the audit trail."
                                        } else {
                                            "Not used on any entries yet. It will be removed from the project tag list and recorded in the audit trail."
                                        },
                                        style = typography.notes.copy(fontSize = 13.sp, lineHeight = 19.sp),
                                        color = colors.textSecondary
                                    )

                                    if (actionError != null) {
                                        Text(
                                            text = actionError!!,
                                            style = typography.notes,
                                            color = colors.dangerRed
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        PartnerOutlinedButton(
                                            text = "CANCEL",
                                            onClick = {
                                                pendingDeleteTag = null
                                                actionError = null
                                            },
                                            height = 48.dp,
                                            modifier = Modifier.weight(1f),
                                            testTag = "cancel_delete_tag_$tag"
                                        )

                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(dimens.buttonRadius))
                                                .background(if (isMutating) colors.border else colors.gaveRed)
                                                .clickable(enabled = !isMutating) {
                                                    isMutating = true
                                                    actionError = null
                                                    onDeleteTag(tag, count) { res ->
                                                        isMutating = false
                                                        res.onSuccess {
                                                            pendingDeleteTag = null
                                                        }.onFailure { err ->
                                                            actionError = err.localizedMessage ?: "Failed to delete tag"
                                                        }
                                                    }
                                                }
                                                .testTag("confirm_delete_tag_$tag"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (isMutating) "DELETING..." else "DELETE TAG",
                                                style = typography.primaryButton.copy(fontSize = 13.sp),
                                                color = if (colors.isDark) colors.background else Color.White
                                            )
                                        }
                                    }
                                }
                            }

                            // Inline Rename Card
                            AnimatedVisibility(
                                visible = isRenaming,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                val normalizedRename = TagUtils.normalizeTagName(renameInput)
                                val isDuplicate = normalizedRename.isNotEmpty() &&
                                    normalizedRename != tag &&
                                    sortedTags.any { it.equals(normalizedRename, ignoreCase = true) }
                                val canSaveRename = normalizedRename.isNotEmpty() &&
                                    normalizedRename != tag &&
                                    !isDuplicate &&
                                    !isMutating

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.accentSoft)
                                        .border(dimens.emphasizedBorder, colors.accent, RoundedCornerShape(14.dp))
                                        .padding(16.dp)
                                        .testTag("rename_tag_card_$tag"),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Rename # $tag",
                                        style = typography.cardName.copy(fontSize = 17.sp),
                                        color = colors.accent
                                    )
                                    Text(
                                        text = if (count > 0) {
                                            "Updates # $tag on all $count $entryWord and records the change in the audit trail."
                                        } else {
                                            "Updates this tag for everyone in the project and records the change in the audit trail."
                                        },
                                        style = typography.notes.copy(fontSize = 13.sp, lineHeight = 19.sp),
                                        color = colors.textSecondary
                                    )

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.surface)
                                            .border(
                                                width = dimens.standardBorder,
                                                color = if (isDuplicate) colors.dangerRed else colors.accent,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "# ",
                                                style = typography.bodyBold,
                                                color = colors.accent
                                            )
                                            BasicTextField(
                                                value = renameInput,
                                                onValueChange = {
                                                    renameInput = it
                                                    actionError = null
                                                },
                                                singleLine = true,
                                                textStyle = typography.bodyBold.copy(color = colors.text),
                                                cursorBrush = SolidColor(colors.accent),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("rename_tag_input_$tag")
                                            )
                                        }
                                    }

                                    if (isDuplicate) {
                                        Text(
                                            text = "Tag # $normalizedRename already exists.",
                                            style = typography.notes,
                                            color = colors.dangerRed
                                        )
                                    } else if (actionError != null) {
                                        Text(
                                            text = actionError!!,
                                            style = typography.notes,
                                            color = colors.dangerRed
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        PartnerOutlinedButton(
                                            text = "CANCEL",
                                            onClick = {
                                                pendingRenameTag = null
                                                actionError = null
                                            },
                                            height = 48.dp,
                                            modifier = Modifier.weight(1f),
                                            testTag = "cancel_rename_tag_$tag"
                                        )

                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(dimens.buttonRadius))
                                                .background(if (canSaveRename) colors.accentButtonFill else colors.border)
                                                .clickable(enabled = canSaveRename) {
                                                    isMutating = true
                                                    actionError = null
                                                    onRenameTag(tag, normalizedRename) { res ->
                                                        isMutating = false
                                                        res.onSuccess {
                                                            pendingRenameTag = null
                                                        }.onFailure { err ->
                                                            actionError = err.localizedMessage ?: "Failed to rename tag"
                                                        }
                                                    }
                                                }
                                                .testTag("confirm_rename_tag_$tag"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (isMutating) "SAVING..." else "SAVE NAME",
                                                style = typography.primaryButton.copy(fontSize = 13.sp),
                                                color = if (canSaveRename) colors.accentButtonText else colors.textMuted
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bottom sheet for multi-tag ledger filtering with MATCH ANY / MATCH ALL toggle and live result count.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagFilterBottomSheet(
    projectTags: List<String>,
    allExpenses: List<Expense>,
    initialSelectedTags: Set<String>,
    initialMatchMode: TagMatchMode,
    computePreviewCount: (selectedTags: Set<String>, matchMode: TagMatchMode) -> Int,
    onOpenManageTags: () -> Unit,
    onDismiss: () -> Unit,
    onApplyFilter: (selectedTags: Set<String>, matchMode: TagMatchMode) -> Unit
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val dimens = PartnerTheme.dimens
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var draftSelected by remember(initialSelectedTags) { mutableStateOf(initialSelectedTags) }
    var draftMatchMode by remember(initialMatchMode) { mutableStateOf(initialMatchMode) }
    var searchQuery by remember { mutableStateOf("") }

    val usageCounts = remember(allExpenses) {
        val counts = mutableMapOf<String, Int>()
        allExpenses.forEach { expense ->
            expense.tags.map { TagUtils.normalizeTagName(it) }.distinct().forEach { tag ->
                if (tag.isNotEmpty()) counts[tag] = (counts[tag] ?: 0) + 1
            }
        }
        counts
    }

    val projectTagSet = remember(projectTags) {
        projectTags.map { TagUtils.normalizeTagName(it) }.filter { it.isNotEmpty() }.toSet()
    }

    // Union of active project tags and any historical tags still present on existing entries
    val filterableTags = remember(projectTags, usageCounts) {
        val active = projectTags
            .map { TagUtils.normalizeTagName(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedWith(compareByDescending<String> { usageCounts[it] ?: 0 }.thenBy { it })
        val historicalOnly = usageCounts.keys
            .filter { it !in projectTagSet }
            .sortedWith(compareByDescending<String> { usageCounts[it] ?: 0 }.thenBy { it })
        active + historicalOnly
    }

    val normalizedQuery = TagUtils.normalizeTagName(searchQuery)
    val visibleTags = remember(filterableTags, normalizedQuery) {
        if (normalizedQuery.isEmpty()) filterableTags
        else filterableTags.filter { it.contains(normalizedQuery, ignoreCase = true) }
    }

    val previewCount = remember(draftSelected, draftMatchMode, allExpenses) {
        computePreviewCount(draftSelected, draftMatchMode)
    }

    PartnerBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        testTag = "tag_filter_sheet"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Filter by tags | MANAGE · CLEAR
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Filter by tags",
                    style = typography.screenTitle.copy(fontSize = 20.sp),
                    color = colors.text
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenManageTags() }
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                            .testTag("filter_sheet_manage_tags_button")
                    ) {
                        Text(
                            text = "MANAGE",
                            style = typography.smallLabel.copy(fontSize = 12.sp),
                            color = colors.textMuted
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { draftSelected = emptySet() }
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                            .testTag("tag_filter_clear_button")
                    ) {
                        Text(
                            text = "CLEAR",
                            style = typography.smallLabel.copy(fontSize = 12.sp),
                            color = colors.accent
                        )
                    }
                }
            }

            // MATCH ANY / MATCH ALL Segmented Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surface)
                    .border(dimens.standardBorder, colors.border, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val anySelected = draftMatchMode == TagMatchMode.ANY
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (anySelected) colors.accentSoft else Color.Transparent)
                        .then(
                            if (anySelected) Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(10.dp))
                            else Modifier
                        )
                        .clickable { draftMatchMode = TagMatchMode.ANY }
                        .testTag("match_any_toggle"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "MATCH ANY",
                        style = typography.primaryButton.copy(fontSize = 13.sp),
                        color = if (anySelected) colors.accent else colors.text
                    )
                }

                val allSelected = draftMatchMode == TagMatchMode.ALL
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (allSelected) colors.accentSoft else Color.Transparent)
                        .then(
                            if (allSelected) Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(10.dp))
                            else Modifier
                        )
                        .clickable { draftMatchMode = TagMatchMode.ALL }
                        .testTag("match_all_toggle"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "MATCH ALL",
                        style = typography.primaryButton.copy(fontSize = 13.sp),
                        color = if (allSelected) colors.accent else colors.text
                    )
                }
            }

            Text(
                text = if (draftMatchMode == TagMatchMode.ANY) {
                    "Match any: entries with at least one selected tag."
                } else {
                    "Match all: entries that have every selected tag."
                },
                style = typography.notes,
                color = colors.textMuted
            )

            // Search tags input
            PartnerSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "Search tags",
                modifier = Modifier.testTag("tag_filter_search_bar")
            )

            if (visibleTags.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (filterableTags.isEmpty()) {
                            "No tags in this project yet. Add tags when creating or editing entries."
                        } else {
                            "No tags match \"$searchQuery\"."
                        },
                        style = typography.notes,
                        color = colors.textMuted,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visibleTags, key = { it }) { tag ->
                        val isSelected = tag in draftSelected
                        SelectableTagRow(
                            tag = tag,
                            entryCount = usageCounts[tag] ?: 0,
                            selected = isSelected,
                            isHistoricalOnly = tag !in projectTagSet,
                            onToggle = {
                                draftSelected = if (isSelected) draftSelected - tag else draftSelected + tag
                            },
                            testTag = "tag_filter_row_$tag"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            val ctaLabel = if (previewCount == 1) "SHOW 1 ENTRY" else "SHOW $previewCount ENTRIES"
            PartnerPrimaryButton(
                text = ctaLabel,
                onClick = { onApplyFilter(draftSelected, draftMatchMode) },
                testTag = "tag_filter_apply_button"
            )
        }
    }
}
