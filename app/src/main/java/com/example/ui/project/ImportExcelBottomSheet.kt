package com.example.ui.project

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ProjectMember
import com.example.data.util.ExcelImportParser
import com.example.data.util.ExcelImportUiState
import com.example.data.util.ExcelReportGenerator
import com.example.data.util.ExcelTemplateGenerator
import com.example.data.util.ImportValidationError
import com.example.data.util.ParsedImportExpense
import com.example.data.util.formatDate
import com.example.data.util.formatIndianCurrency
import com.example.ui.components.PartnerBottomSheet
import com.example.ui.components.PartnerCard
import com.example.ui.components.PartnerIcon
import com.example.ui.components.PartnerIconType
import com.example.ui.components.PartnerOutlinedButton
import com.example.ui.components.PartnerPrimaryButton
import com.example.ui.theme.PartnerTheme
import java.util.Locale
import kotlin.math.abs

private const val MAX_DISPLAYED_ERRORS = 40
private const val MAX_PREVIEW_ROWS = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportExcelBottomSheet(
    projectName: String,
    members: Map<String, ProjectMember>,
    currentUserName: String,
    importState: ExcelImportUiState,
    onFileSelected: (Uri) -> Unit,
    onConfirmImport: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val isImporting = importState is ExcelImportUiState.Importing

    val validMemberNames = remember(members) {
        members.values
            .map { ExcelImportParser.resolveMemberDisplayName(it) }
            .filter { it.isNotBlank() }
            .distinct()
            .sortedBy { it.lowercase(Locale.ENGLISH) }
    }

    val xlsxPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            onFileSelected(uri)
        }
    }

    val launchFilePicker = {
        xlsxPickerLauncher.launch(
            arrayOf(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/octet-stream"
            )
        )
    }

    val downloadTemplate = {
        try {
            val file = ExcelTemplateGenerator.generateTemplate(
                context = context,
                projectName = projectName,
                members = members,
                currentUserName = currentUserName
            )
            ExcelReportGenerator.shareExcel(context, file)
        } catch (e: Exception) {
            Toast.makeText(
                context,
                e.localizedMessage ?: "Failed to generate sample template",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    PartnerBottomSheet(
        onDismissRequest = {
            if (!isImporting) onDismiss()
        },
        sheetState = sheetState,
        testTag = "import_excel_sheet"
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 36.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PartnerIcon(
                        type = PartnerIconType.IMPORT_TRAY,
                        tint = colors.accent,
                        size = 22.dp
                    )
                    Text(
                        text = "Import Excel (.xlsx)",
                        style = typography.screenTitle,
                        color = colors.text
                    )
                }

                if (!isImporting) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 8.dp)
                            .testTag("cancel_import_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "CANCEL",
                            style = typography.smallLabel,
                            color = colors.textMuted
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = importState,
                label = "excel_import_state_transition"
            ) { state ->
                when (state) {
                    is ExcelImportUiState.Idle -> {
                        ImportIdleContent(
                            validMemberNames = validMemberNames,
                            onSelectFile = launchFilePicker,
                            onDownloadTemplate = downloadTemplate
                        )
                    }

                    is ExcelImportUiState.Parsing -> {
                        ImportProgressContent(
                            title = "Validating spreadsheet...",
                            subtitle = "Checking headers, dates, amounts, and project members in ${state.fileName}"
                        )
                    }

                    is ExcelImportUiState.ValidationFailed -> {
                        ImportValidationFailedContent(
                            fileName = state.fileName,
                            errors = state.errors,
                            onChooseAnotherFile = launchFilePicker,
                            onDownloadTemplate = downloadTemplate
                        )
                    }

                    is ExcelImportUiState.PreviewReady -> {
                        ImportPreviewContent(
                            fileName = state.fileName,
                            state = state,
                            onConfirmImport = onConfirmImport,
                            onChooseDifferentFile = launchFilePicker
                        )
                    }

                    is ExcelImportUiState.Importing -> {
                        val word = if (state.totalRows == 1) "entry" else "entries"
                        ImportProgressContent(
                            title = "Importing ${state.totalRows} $word...",
                            subtitle = "Saving transactions atomically to $projectName. Please keep this screen open."
                        )
                    }

                    is ExcelImportUiState.Error -> {
                        ImportErrorContent(
                            fileName = state.fileName,
                            message = state.message,
                            canRetry = state.retryResult != null,
                            onRetry = onConfirmImport,
                            onChooseDifferentFile = launchFilePicker
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportIdleContent(
    validMemberNames: List<String>,
    onSelectFile: () -> Unit,
    onDownloadTemplate: () -> Unit
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val dimens = PartnerTheme.dimens

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Format Guide Card
        PartnerCard(testTag = "import_format_guide_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "EXPECTED FORMAT (.XLSX ONLY)",
                    style = typography.smallLabel,
                    color = colors.accent
                )
                Text(
                    text = "Columns: Date, Type, Party / Description, Mode, Paid By, Notes / Memo, Tags, Received (₹), Paid (₹).",
                    style = typography.notes,
                    color = colors.text
                )
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                FormatRuleRow(label = "Date", value = "28 Nov 2026 (or Excel Date / dd/MM/yyyy)")
                FormatRuleRow(label = "Type", value = "YOU GAVE (Paid ₹) or YOU GOT (Received ₹)")
                FormatRuleRow(label = "Mode", value = "UPI, Cash, Cheque, Netbanking (blank = UPI)")
                FormatRuleRow(label = "Tags", value = "Optional (e.g. #labour, #materials) — auto-created")
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                Text(
                    text = "Tip: You can edit and re-import an Excel report exported from this app, or download a pre-filled template below.",
                    style = typography.secondary,
                    color = colors.textMuted
                )
            }
        }

        // Valid Project Members Reference Card
        if (validMemberNames.isNotEmpty()) {
            PartnerCard(testTag = "import_valid_members_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "VALID 'PAID BY' MEMBER NAMES",
                        style = typography.smallLabel,
                        color = colors.textMuted
                    )
                    Text(
                        text = "Paid By must exactly match one of these project members (case-insensitive):",
                        style = typography.secondary,
                        color = colors.textMuted
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        validMemberNames.forEach { name ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(dimens.chipRadius))
                                    .background(colors.accentSoft)
                                    .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(dimens.chipRadius))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = name,
                                    style = typography.chip,
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        PartnerPrimaryButton(
            text = "SELECT .XLSX FILE",
            onClick = onSelectFile,
            testTag = "select_xlsx_file_button"
        )

        PartnerOutlinedButton(
            text = "Download Sample Template (.xlsx)",
            onClick = onDownloadTemplate,
            modifier = Modifier.fillMaxWidth(),
            borderColor = colors.accent,
            textColor = colors.accent,
            testTag = "download_xlsx_template_button"
        )
    }
}

@Composable
private fun FormatRuleRow(label: String, value: String) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label.uppercase(Locale.ENGLISH),
            style = typography.smallLabel,
            color = colors.textMuted,
            modifier = Modifier.width(56.dp)
        )
        Text(
            text = value,
            style = typography.secondary,
            color = colors.textSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ImportProgressContent(
    title: String,
    subtitle: String
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography

    PartnerCard(testTag = "import_progress_card") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(
                color = colors.accent,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = title,
                style = typography.cardName,
                color = colors.text
            )
            Text(
                text = subtitle,
                style = typography.notes,
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun ImportValidationFailedContent(
    fileName: String,
    errors: List<ImportValidationError>,
    onChooseAnotherFile: () -> Unit,
    onDownloadTemplate: () -> Unit
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val dimens = PartnerTheme.dimens

    val displayedErrors = errors.take(MAX_DISPLAYED_ERRORS)
    val hiddenCount = (errors.size - displayedErrors.size).coerceAtLeast(0)
    val issueWord = if (errors.size == 1) "issue" else "issues"

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Error summary banner
        PartnerCard(
            borderColor = colors.gaveRed,
            backgroundColor = colors.gaveSoft,
            testTag = "import_validation_error_banner"
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "VALIDATION FAILED — ${errors.size} ${issueWord.uppercase(Locale.ENGLISH)} FOUND",
                    style = typography.smallLabel,
                    color = colors.gaveRed
                )
                Text(
                    text = fileName,
                    style = typography.bodyBold,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "No entries were created. Fix the issue(s) below in your spreadsheet and upload again.",
                    style = typography.notes,
                    color = colors.textSecondary
                )
            }
        }

        // Row-by-row error details
        PartnerCard(testTag = "import_error_list_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                displayedErrors.forEachIndexed { index, err ->
                    if (index > 0) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        val headerText = if (err.rowNumber != null) {
                            "ROW ${err.rowNumber} · ${err.column.uppercase(Locale.ENGLISH)}"
                        } else {
                            err.column.uppercase(Locale.ENGLISH)
                        }
                        Text(
                            text = headerText,
                            style = typography.smallLabel,
                            color = colors.gaveRed
                        )
                        Text(
                            text = err.message,
                            style = typography.notes,
                            color = colors.text
                        )
                    }
                }

                if (hiddenCount > 0) {
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                    Text(
                        text = "+ $hiddenCount more error(s) found in this file.",
                        style = typography.secondary,
                        color = colors.textMuted
                    )
                }
            }
        }

        // Format guidance tip box
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(dimens.cardRadius))
                .background(colors.accentSoft)
                .border(1.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(dimens.cardRadius))
                .padding(14.dp)
        ) {
            Text(
                text = "Need a reference? Check an Exported Excel Report from this project or download the Sample Template below to see the exact column headers, date format, and member names.",
                style = typography.secondary,
                color = colors.text
            )
        }

        PartnerPrimaryButton(
            text = "CHOOSE ANOTHER FILE",
            onClick = onChooseAnotherFile,
            testTag = "retry_pick_xlsx_button"
        )

        PartnerOutlinedButton(
            text = "Download Sample Template (.xlsx)",
            onClick = onDownloadTemplate,
            modifier = Modifier.fillMaxWidth(),
            borderColor = colors.accent,
            textColor = colors.accent,
            testTag = "error_download_template_button"
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportPreviewContent(
    fileName: String,
    state: ExcelImportUiState.PreviewReady,
    onConfirmImport: () -> Unit,
    onChooseDifferentFile: () -> Unit
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val dimens = PartnerTheme.dimens
    val result = state.result
    val hasDuplicates = result.duplicateRowNumbers.isNotEmpty()
    val netBalance = result.netBalance

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // File verified banner
        PartnerCard(
            borderColor = colors.gotGreen,
            backgroundColor = colors.gotSoft,
            testTag = "import_validation_passed_banner"
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PartnerIcon(
                    type = PartnerIconType.CHECK,
                    tint = colors.gotGreen,
                    size = 20.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "READY TO IMPORT",
                        style = typography.smallLabel,
                        color = colors.gotGreen
                    )
                    Text(
                        text = fileName,
                        style = typography.bodyBold,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Potential duplicate warning banner (non-blocking — user decides)
        if (hasDuplicates) {
            val dupCount = result.duplicateRowNumbers.size
            val rowPreview = result.duplicateRowNumbers.take(8).joinToString(", ")
            val extraSuffix = if (dupCount > 8) " (+${dupCount - 8} more)" else ""
            PartnerCard(
                borderColor = colors.gaveRed,
                backgroundColor = colors.gaveSoft,
                testTag = "import_duplicate_warning_banner"
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "POTENTIAL DUPLICATES DETECTED ($dupCount)",
                        style = typography.smallLabel,
                        color = colors.gaveRed
                    )
                    Text(
                        text = "Row(s) $rowPreview$extraSuffix match existing entries (or earlier rows in this sheet) with the same date, type, party, amount, and payer. You can still proceed or cancel to review.",
                        style = typography.notes,
                        color = colors.text
                    )
                }
            }
        }

        // Summary Totals Card (mirrors ExportReportDialog)
        PartnerCard(testTag = "import_summary_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("ENTRIES TO IMPORT", style = typography.smallLabel, color = colors.textMuted)
                    Text(
                        text = "${result.rows.size} (${result.gaveCount} Gave · ${result.gotCount} Got)",
                        style = typography.bodyBold,
                        color = colors.text
                    )
                }
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("TOTAL PAID (YOU GAVE)", style = typography.smallLabel, color = colors.textMuted)
                    Text(formatIndianCurrency(result.totalGave), style = typography.bodyBold, color = colors.gaveRed)
                }
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("TOTAL RECEIVED (YOU GOT)", style = typography.smallLabel, color = colors.textMuted)
                    Text(formatIndianCurrency(result.totalGot), style = typography.bodyBold, color = colors.gotGreen)
                }
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("NET IMPACT", style = typography.smallLabel, color = colors.textMuted)
                    val netColor = when {
                        netBalance > 0 -> colors.gotGreen
                        netBalance < 0 -> colors.gaveRed
                        else -> colors.text
                    }
                    val prefix = when {
                        netBalance > 0 -> "+ "
                        netBalance < 0 -> "− "
                        else -> ""
                    }
                    Text(
                        text = "$prefix${formatIndianCurrency(abs(netBalance))}",
                        style = typography.bodyBold,
                        color = netColor
                    )
                }
            }
        }

        // Auto-created tags notice
        if (result.newTagsToCreate.isNotEmpty()) {
            PartnerCard(testTag = "import_new_tags_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "NEW TAGS TO AUTO-CREATE (${result.newTagsToCreate.size})",
                        style = typography.smallLabel,
                        color = colors.accent
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        result.newTagsToCreate.forEach { tag ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(dimens.chipRadius))
                                    .background(colors.accentSoft)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = typography.chip,
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }
            }
        }

        // Compact Preview of First Few Parsed Rows
        PartnerCard(testTag = "import_rows_preview_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "PREVIEW (FIRST ${minOf(result.rows.size, MAX_PREVIEW_ROWS)} OF ${result.rows.size})",
                    style = typography.smallLabel,
                    color = colors.textMuted
                )

                result.rows.take(MAX_PREVIEW_ROWS).forEachIndexed { idx, row ->
                    if (idx > 0) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                    }
                    PreviewRowItem(row = row)
                }

                if (result.rows.size > MAX_PREVIEW_ROWS) {
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
                    Text(
                        text = "+ ${result.rows.size - MAX_PREVIEW_ROWS} more validated entries",
                        style = typography.secondary,
                        color = colors.textMuted
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        val entryWord = if (result.rows.size == 1) "ENTRY" else "ENTRIES"
        val ctaLabel = if (hasDuplicates) {
            "IMPORT ANYWAY (${result.rows.size} $entryWord)"
        } else {
            "IMPORT ${result.rows.size} $entryWord"
        }

        PartnerPrimaryButton(
            text = ctaLabel,
            onClick = onConfirmImport,
            testTag = "confirm_import_xlsx_button"
        )

        PartnerOutlinedButton(
            text = "Choose Different File",
            onClick = onChooseDifferentFile,
            modifier = Modifier.fillMaxWidth(),
            testTag = "change_xlsx_file_button"
        )
    }
}

@Composable
private fun PreviewRowItem(row: ParsedImportExpense) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography
    val isGot = row.type == "GOT"
    val amountColor = if (isGot) colors.gotGreen else colors.gaveRed
    val sign = if (isGot) "+" else "−"

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = row.supplierName,
                    style = typography.bodyBold,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (row.isPotentialDuplicate) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.gaveSoft)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "DUP?",
                            style = typography.smallLabel,
                            color = colors.gaveRed
                        )
                    }
                }
            }
            Text(
                text = "Row ${row.rowNumber} · ${row.date.formatDate()} · ${row.paymentMode} · ${row.paidByDisplayName}",
                style = typography.secondary,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (row.tags.isNotEmpty()) {
                Text(
                    text = row.tags.joinToString(" ") { "#$it" },
                    style = typography.secondary,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Text(
            text = "$sign${formatIndianCurrency(row.amount)}",
            style = typography.bodyBold,
            color = amountColor
        )
    }
}

@Composable
private fun ImportErrorContent(
    fileName: String,
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onChooseDifferentFile: () -> Unit
) {
    val colors = PartnerTheme.colors
    val typography = PartnerTheme.typography

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PartnerCard(
            borderColor = colors.gaveRed,
            backgroundColor = colors.gaveSoft,
            testTag = "import_commit_error_card"
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "IMPORT FAILED",
                    style = typography.smallLabel,
                    color = colors.gaveRed
                )
                Text(
                    text = fileName,
                    style = typography.bodyBold,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = message,
                    style = typography.notes,
                    color = colors.text
                )
            }
        }

        if (canRetry) {
            PartnerPrimaryButton(
                text = "RETRY IMPORT",
                onClick = onRetry,
                testTag = "retry_commit_import_button"
            )
        }

        PartnerOutlinedButton(
            text = "Choose Different File",
            onClick = onChooseDifferentFile,
            modifier = Modifier.fillMaxWidth(),
            testTag = "error_choose_different_file_button"
        )
    }
}
