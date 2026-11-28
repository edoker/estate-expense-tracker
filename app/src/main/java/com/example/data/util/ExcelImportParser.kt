package com.example.data.util

import com.example.data.model.Expense
import com.example.data.model.ProjectMember
import com.google.firebase.Timestamp
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure-Kotlin OpenXML (.xlsx) parser and validator for PartnerLedger transactions.
 * Reads worksheets, shared strings, and date styles directly from the .xlsx ZIP archive
 * without third-party dependencies, auto-detects the ledger table header row (supporting
 * both clean templates and re-exported PartnerLedger reports), and performs strict
 * all-or-nothing validation before any Firestore writes occur.
 */
object ExcelImportParser {

    const val MAX_IMPORT_ROWS = 450
    private const val MAX_ENTRY_BYTES = 15 * 1024 * 1024 // 15 MB safety cap per XML entry
    private const val MAX_PARTY_LENGTH = 200
    private const val MAX_NOTE_LENGTH = 500
    private const val PLACEHOLDER_EMPTY_EXPORT_TEXT = "no transactions recorded for the selected filter."

    val ALLOWED_PAYMENT_MODES = listOf("UPI", "Cash", "Cheque", "Netbanking")
    private val ALLOWED_MODE_LOOKUP = ALLOWED_PAYMENT_MODES.associateBy { it.lowercase(Locale.ENGLISH) }

    private val TEXT_DATE_PATTERNS = listOf(
        "dd MMM yyyy",
        "d MMM yyyy",
        "dd-MMM-yyyy",
        "d-MMM-yyyy",
        "dd MMM, yyyy",
        "d MMM, yyyy",
        "dd/MM/yyyy",
        "d/M/yyyy",
        "dd-MM-yyyy",
        "d-MM-yyyy",
        "yyyy-MM-dd",
        "yyyy/MM/dd"
    )

    private val BUILTIN_DATE_NUM_FMT_IDS = setOf(
        14, 15, 16, 17, 18, 19, 20, 21, 22,
        27, 28, 29, 30, 31, 32, 33, 34, 35, 36,
        45, 46, 47,
        50, 51, 52, 53, 54, 55, 56, 57, 58
    )

    private data class RawCell(
        val colIndex: Int,
        val value: String,
        val isNumeric: Boolean,
        val numericValue: Double?,
        val isDateStyle: Boolean
    )

    private data class RawRow(
        val excelRowNumber: Int,
        val cells: Map<Int, RawCell>
    ) {
        fun textAt(colIndex: Int?): String {
            if (colIndex == null) return ""
            return cells[colIndex]?.value?.trim() ?: ""
        }

        fun cellAt(colIndex: Int?): RawCell? {
            if (colIndex == null) return null
            return cells[colIndex]
        }

        fun isCompletelyBlank(): Boolean {
            return cells.values.all { it.value.trim().isEmpty() }
        }
    }

    private data class ColumnMapping(
        val dateCol: Int? = null,
        val typeCol: Int? = null,
        val partyCol: Int? = null,
        val modeCol: Int? = null,
        val paidByCol: Int? = null,
        val noteCol: Int? = null,
        val tagsCol: Int? = null,
        val receivedCol: Int? = null,
        val paidCol: Int? = null
    ) {
        fun matchedCount(): Int {
            return listOf(dateCol, typeCol, partyCol, modeCol, paidByCol, noteCol, tagsCol, receivedCol, paidCol)
                .count { it != null }
        }

        fun missingRequiredHeaders(): List<String> {
            val missing = mutableListOf<String>()
            if (dateCol == null) missing.add("Date")
            if (typeCol == null) missing.add("Type")
            if (partyCol == null) missing.add("Party / Description")
            if (paidByCol == null) missing.add("Paid By")
            if (receivedCol == null) missing.add("Received (₹)")
            if (paidCol == null) missing.add("Paid (₹)")
            return missing
        }
    }

    /**
     * Parses and validates an .xlsx InputStream against the current project's members,
     * existing tags, and existing expenses (for non-blocking duplicate detection).
     */
    fun parseAndValidate(
        inputStream: InputStream,
        members: Map<String, ProjectMember>,
        existingProjectTags: List<String>,
        existingExpenses: List<Expense>
    ): ExcelImportParseResult {
        val rawRows = try {
            readFirstWorksheetRows(inputStream)
        } catch (e: InvalidXlsxException) {
            return ExcelImportParseResult.ValidationFailure(
                listOf(
                    ImportValidationError(
                        rowNumber = null,
                        column = "File",
                        message = e.message
                            ?: "Could not read file as an Excel (.xlsx) spreadsheet. Check the Export Report format or download the Sample Template."
                    )
                )
            )
        } catch (e: Exception) {
            return ExcelImportParseResult.ValidationFailure(
                listOf(
                    ImportValidationError(
                        rowNumber = null,
                        column = "File",
                        message = "Could not read file as a valid Excel (.xlsx) spreadsheet. Please upload an .xlsx file matching the Export Report or Sample Template format."
                    )
                )
            )
        }

        if (rawRows.isEmpty()) {
            return ExcelImportParseResult.ValidationFailure(
                listOf(
                    ImportValidationError(
                        rowNumber = null,
                        column = "File",
                        message = "The spreadsheet is empty. Download the Sample Template or check an Exported Report to see the expected format."
                    )
                )
            )
        }

        // 1. Locate header row (supports Row 1 templates AND exported reports with top summary rows)
        val headerMatch = findHeaderRow(rawRows)
        if (headerMatch == null) {
            return ExcelImportParseResult.ValidationFailure(
                listOf(
                    ImportValidationError(
                        rowNumber = null,
                        column = "Headers",
                        message = "Could not find the expected ledger column headers (Date, Type, Party / Description, Mode, Paid By, Received (₹), Paid (₹)). Check an Export Report or download the Sample Template."
                    )
                )
            )
        }

        val (headerListIndex, columns) = headerMatch
        val missingRequired = columns.missingRequiredHeaders()
        if (missingRequired.isNotEmpty()) {
            return ExcelImportParseResult.ValidationFailure(
                listOf(
                    ImportValidationError(
                        rowNumber = rawRows[headerListIndex].excelRowNumber,
                        column = "Headers",
                        message = "Missing required column(s): ${missingRequired.joinToString(", ")}. Check an Export Report or download the Sample Template."
                    )
                )
            )
        }

        // 2. Extract non-blank data rows below the header row
        val dataRows = rawRows.drop(headerListIndex + 1).filter { row ->
            if (row.isCompletelyBlank()) return@filter false
            val firstText = row.textAt(columns.dateCol).lowercase(Locale.ENGLISH)
            if (firstText == PLACEHOLDER_EMPTY_EXPORT_TEXT) return@filter false
            true
        }

        if (dataRows.isEmpty()) {
            return ExcelImportParseResult.ValidationFailure(
                listOf(
                    ImportValidationError(
                        rowNumber = null,
                        column = "Rows",
                        message = "No transaction rows found below the header row."
                    )
                )
            )
        }

        if (dataRows.size > MAX_IMPORT_ROWS) {
            return ExcelImportParseResult.ValidationFailure(
                listOf(
                    ImportValidationError(
                        rowNumber = null,
                        column = "Rows",
                        message = "File has ${dataRows.size} rows, which exceeds the maximum of $MAX_IMPORT_ROWS entries per import. Please split it into smaller files."
                    )
                )
            )
        }

        // 3. Build case-insensitive exact member lookup map
        val membersByLowerName = mutableMapOf<String, MutableList<Pair<String, String>>>()
        val displayMemberNames = mutableListOf<String>()
        for ((uid, member) in members) {
            val resolvedName = resolveMemberDisplayName(member)
            if (resolvedName.isNotBlank()) {
                displayMemberNames.add(resolvedName)
                val key = resolvedName.lowercase(Locale.ENGLISH)
                membersByLowerName.getOrPut(key) { mutableListOf() }.add(uid to resolvedName)
            }
        }
        val sortedValidMemberList = displayMemberNames.distinct().sortedBy { it.lowercase(Locale.ENGLISH) }
        val validMembersHint = if (sortedValidMemberList.isNotEmpty()) {
            "Valid members: ${sortedValidMemberList.joinToString(", ")}"
        } else {
            "No members found in this project."
        }

        // 4. Build existing expense signature set for non-blocking duplicate detection
        val existingSignatures = existingExpenses
            .filter { !it.isDeleted }
            .mapNotNull { exp ->
                val ts = exp.date ?: return@mapNotNull null
                buildDuplicateSignature(
                    date = ts.toDate(),
                    type = if (exp.isIncome) "GOT" else "GAVE",
                    supplierName = exp.supplierName,
                    amount = exp.amount,
                    paidByUid = exp.paidByUid
                )
            }
            .toSet()

        val errors = mutableListOf<ImportValidationError>()
        val parsedRows = mutableListOf<ParsedImportExpense>()
        val seenImportSignatures = mutableSetOf<String>()
        val allImportedNormalizedTags = linkedSetOf<String>()

        // 5. Validate every row completely before committing anything
        for (row in dataRows) {
            val rowNum = row.excelRowNumber

            // 5a. Date
            val dateCell = row.cellAt(columns.dateCol)
            val rawDateText = dateCell?.value?.trim().orEmpty()
            val parsedDate: Date? = parseDateCell(dateCell)
            if (rawDateText.isEmpty()) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Date",
                        message = "Date is required. Use format like 28 Nov 2026."
                    )
                )
            } else if (parsedDate == null) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Date",
                        message = "'$rawDateText' is not a valid date. Use format like 28 Nov 2026 (or an Excel Date cell)."
                    )
                )
            }

            // 5b. Type
            val rawType = row.textAt(columns.typeCol)
            val normalizedType: String? = parseTransactionType(rawType)
            if (rawType.isEmpty()) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Type",
                        message = "Type is required. Use YOU GAVE or YOU GOT."
                    )
                )
            } else if (normalizedType == null) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Type",
                        message = "'$rawType' is invalid. Use YOU GAVE or YOU GOT."
                    )
                )
            }

            // 5c. Party / Description
            val rawParty = row.textAt(columns.partyCol)
            if (rawParty.isEmpty()) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Party / Description",
                        message = "Party / Description cannot be empty."
                    )
                )
            } else if (rawParty.length > MAX_PARTY_LENGTH) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Party / Description",
                        message = "Exceeds maximum length of $MAX_PARTY_LENGTH characters."
                    )
                )
            }

            // 5d. Mode (blank defaults to UPI; non-blank validated against allowed modes)
            val rawMode = row.textAt(columns.modeCol)
            val normalizedMode: String? = if (rawMode.isEmpty()) {
                "UPI"
            } else {
                ALLOWED_MODE_LOOKUP[rawMode.lowercase(Locale.ENGLISH)]
            }
            if (normalizedMode == null) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Mode",
                        message = "'$rawMode' is invalid. Allowed modes: ${ALLOWED_PAYMENT_MODES.joinToString(", ")}."
                    )
                )
            }

            // 5e. Paid By (case-insensitive exact match against current project members)
            val rawPaidBy = row.textAt(columns.paidByCol)
            var matchedMember: Pair<String, String>? = null
            if (rawPaidBy.isEmpty()) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Paid By",
                        message = "Paid By is required. $validMembersHint"
                    )
                )
            } else {
                val matches = membersByLowerName[rawPaidBy.lowercase(Locale.ENGLISH)]
                when {
                    matches.isNullOrEmpty() -> {
                        errors.add(
                            ImportValidationError(
                                rowNumber = rowNum,
                                column = "Paid By",
                                message = "'$rawPaidBy' does not exist in this project. $validMembersHint"
                            )
                        )
                    }
                    matches.size > 1 -> {
                        errors.add(
                            ImportValidationError(
                                rowNumber = rowNum,
                                column = "Paid By",
                                message = "'$rawPaidBy' matches multiple members in this project. Ask a member to update their display name so it is unique."
                            )
                        )
                    }
                    else -> {
                        matchedMember = matches.first()
                    }
                }
            }

            // 5f. Notes / Memo (optional)
            val rawNote = row.textAt(columns.noteCol).ifBlank { null }
            if (rawNote != null && rawNote.length > MAX_NOTE_LENGTH) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Notes / Memo",
                        message = "Note exceeds maximum length of $MAX_NOTE_LENGTH characters."
                    )
                )
            }

            // 5g. Tags (optional; auto-created in project if new; enforce length & count limits)
            val rawTagsText = row.textAt(columns.tagsCol)
            val rowTags = parseAndValidateTags(rawTagsText, rowNum, errors)
            allImportedNormalizedTags.addAll(rowTags)

            // 5h. Received (₹) and Paid (₹) cross-validated with Type
            val receivedCell = row.cellAt(columns.receivedCol)
            val paidCell = row.cellAt(columns.paidCol)
            val receivedParsed = parseAmountCell(receivedCell)
            val paidParsed = parseAmountCell(paidCell)

            if (receivedParsed is AmountParse.Invalid) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Received (₹)",
                        message = "'${receivedParsed.raw}' is not a valid positive amount."
                    )
                )
            }
            if (paidParsed is AmountParse.Invalid) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Paid (₹)",
                        message = "'${paidParsed.raw}' is not a valid positive amount."
                    )
                )
            }

            var resolvedAmount: Double? = null
            if (receivedParsed !is AmountParse.Invalid && paidParsed !is AmountParse.Invalid) {
                val receivedVal = (receivedParsed as? AmountParse.Valid)?.amount ?: 0.0
                val paidVal = (paidParsed as? AmountParse.Valid)?.amount ?: 0.0
                val hasReceived = receivedVal > 0.0
                val hasPaid = paidVal > 0.0

                when (normalizedType) {
                    "GAVE" -> {
                        when {
                            hasPaid && hasReceived -> {
                                errors.add(
                                    ImportValidationError(
                                        rowNumber = rowNum,
                                        column = "Amount",
                                        message = "Both Received (₹) and Paid (₹) have amounts. YOU GAVE rows must only fill Paid (₹)."
                                    )
                                )
                            }
                            !hasPaid && hasReceived -> {
                                errors.add(
                                    ImportValidationError(
                                        rowNumber = rowNum,
                                        column = "Paid (₹)",
                                        message = "YOU GAVE row has an amount in Received (₹) instead of Paid (₹)."
                                    )
                                )
                            }
                            !hasPaid -> {
                                errors.add(
                                    ImportValidationError(
                                        rowNumber = rowNum,
                                        column = "Paid (₹)",
                                        message = "YOU GAVE row must have a Paid (₹) amount greater than 0."
                                    )
                                )
                            }
                            else -> resolvedAmount = roundCurrency(paidVal)
                        }
                    }
                    "GOT" -> {
                        when {
                            hasReceived && hasPaid -> {
                                errors.add(
                                    ImportValidationError(
                                        rowNumber = rowNum,
                                        column = "Amount",
                                        message = "Both Received (₹) and Paid (₹) have amounts. YOU GOT rows must only fill Received (₹)."
                                    )
                                )
                            }
                            !hasReceived && hasPaid -> {
                                errors.add(
                                    ImportValidationError(
                                        rowNumber = rowNum,
                                        column = "Received (₹)",
                                        message = "YOU GOT row has an amount in Paid (₹) instead of Received (₹)."
                                    )
                                )
                            }
                            !hasReceived -> {
                                errors.add(
                                    ImportValidationError(
                                        rowNumber = rowNum,
                                        column = "Received (₹)",
                                        message = "YOU GOT row must have a Received (₹) amount greater than 0."
                                    )
                                )
                            }
                            else -> resolvedAmount = roundCurrency(receivedVal)
                        }
                    }
                    else -> {
                        if (!hasPaid && !hasReceived) {
                            errors.add(
                                ImportValidationError(
                                    rowNumber = rowNum,
                                    column = "Amount",
                                    message = "Provide a positive amount in either Received (₹) or Paid (₹)."
                                )
                            )
                        }
                    }
                }
            }

            // Assemble valid row if every field succeeded
            if (
                parsedDate != null &&
                normalizedType != null &&
                rawParty.isNotEmpty() &&
                rawParty.length <= MAX_PARTY_LENGTH &&
                normalizedMode != null &&
                matchedMember != null &&
                resolvedAmount != null &&
                resolvedAmount > 0.0
            ) {
                val sig = buildDuplicateSignature(
                    date = parsedDate,
                    type = normalizedType,
                    supplierName = rawParty,
                    amount = resolvedAmount,
                    paidByUid = matchedMember.first
                )
                val isDuplicate = sig in existingSignatures || !seenImportSignatures.add(sig)

                parsedRows.add(
                    ParsedImportExpense(
                        rowNumber = rowNum,
                        date = Timestamp(parsedDate),
                        type = normalizedType,
                        supplierName = rawParty,
                        paymentMode = normalizedMode,
                        paidByUid = matchedMember.first,
                        paidByDisplayName = matchedMember.second,
                        note = rawNote,
                        tags = rowTags,
                        amount = resolvedAmount,
                        isPotentialDuplicate = isDuplicate
                    )
                )
            }
        }

        // 6. Check project-level tag limit (100 tags max)
        val existingNormalizedTags = existingProjectTags
            .map { TagUtils.normalizeTagName(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        val newTagsToCreate = allImportedNormalizedTags
            .filter { it !in existingNormalizedTags }
            .sorted()

        if (existingNormalizedTags.size + newTagsToCreate.size > TagUtils.MAX_PROJECT_TAGS) {
            val remaining = (TagUtils.MAX_PROJECT_TAGS - existingNormalizedTags.size).coerceAtLeast(0)
            errors.add(
                ImportValidationError(
                    rowNumber = null,
                    column = "Tags",
                    message = "Import introduces ${newTagsToCreate.size} new tag(s), exceeding the project limit of ${TagUtils.MAX_PROJECT_TAGS} tags ($remaining slot(s) available)."
                )
            )
        }

        if (errors.isNotEmpty()) {
            return ExcelImportParseResult.ValidationFailure(errors)
        }

        val totalGave = parsedRows.filter { it.type == "GAVE" }.sumOf { it.amount }
        val totalGot = parsedRows.filter { it.type == "GOT" }.sumOf { it.amount }
        val gaveCount = parsedRows.count { it.type == "GAVE" }
        val gotCount = parsedRows.count { it.type == "GOT" }
        val duplicateRows = parsedRows.filter { it.isPotentialDuplicate }.map { it.rowNumber }

        return ExcelImportParseResult.Success(
            rows = parsedRows,
            totalGave = roundCurrency(totalGave),
            totalGot = roundCurrency(totalGot),
            gaveCount = gaveCount,
            gotCount = gotCount,
            newTagsToCreate = newTagsToCreate,
            duplicateRowNumbers = duplicateRows
        )
    }

    fun resolveMemberDisplayName(member: ProjectMember): String {
        val trimmedName = member.name.trim()
        if (trimmedName.isNotEmpty()) return trimmedName
        val emailLocal = member.email.trim().substringBefore("@").trim()
        return emailLocal
    }

    // -------------------------------------------------------------------------
    // Header Detection
    // -------------------------------------------------------------------------

    private fun findHeaderRow(rows: List<RawRow>): Pair<Int, ColumnMapping>? {
        var bestMatch: Pair<Int, ColumnMapping>? = null
        var bestScore = 0

        for ((idx, row) in rows.withIndex()) {
            var mapping = ColumnMapping()
            for ((colIndex, cell) in row.cells) {
                val normalized = normalizeHeaderLabel(cell.value)
                if (normalized.isEmpty()) continue
                mapping = when (normalized) {
                    "date" -> mapping.copy(dateCol = mapping.dateCol ?: colIndex)
                    "type" -> mapping.copy(typeCol = mapping.typeCol ?: colIndex)
                    "party / description", "party/description", "party", "description", "supplier", "party name" ->
                        mapping.copy(partyCol = mapping.partyCol ?: colIndex)
                    "mode", "payment mode" ->
                        mapping.copy(modeCol = mapping.modeCol ?: colIndex)
                    "paid by", "handled by", "member" ->
                        mapping.copy(paidByCol = mapping.paidByCol ?: colIndex)
                    "notes / memo", "notes/memo", "notes", "note", "memo" ->
                        mapping.copy(noteCol = mapping.noteCol ?: colIndex)
                    "tags", "tag" ->
                        mapping.copy(tagsCol = mapping.tagsCol ?: colIndex)
                    "received (₹)", "received", "received (rs)", "received (inr)", "amount received", "you got" ->
                        mapping.copy(receivedCol = mapping.receivedCol ?: colIndex)
                    "paid (₹)", "paid", "paid (rs)", "paid (inr)", "amount paid", "you gave" ->
                        mapping.copy(paidCol = mapping.paidCol ?: colIndex)
                    else -> mapping
                }
            }

            val score = mapping.matchedCount()
            if (score >= 4 && mapping.missingRequiredHeaders().isEmpty()) {
                return idx to mapping
            }
            if (score >= 3 && score > bestScore) {
                bestScore = score
                bestMatch = idx to mapping
            }
        }
        return bestMatch
    }

    private fun normalizeHeaderLabel(raw: String): String {
        return raw.trim()
            .replace("\u00A0", " ")
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ENGLISH)
    }

    // -------------------------------------------------------------------------
    // Field Parsers & Validators
    // -------------------------------------------------------------------------

    private fun parseDateCell(cell: RawCell?): Date? {
        if (cell == null) return null
        val rawText = cell.value.trim()
        if (rawText.isEmpty()) return null

        // 1. Native Excel numeric date cell (when formatted with a date style in styles.xml)
        if (cell.isNumeric && cell.numericValue != null) {
            if (!cell.isDateStyle) {
                return null
            }
            return excelSerialToDate(cell.numericValue)
        }

        // 2. Text date formats (strict calendar parsing)
        val cleaned = rawText.replace(Regex("\\s+"), " ")
        for (pattern in TEXT_DATE_PATTERNS) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ENGLISH).apply {
                    isLenient = false
                }
                val parsed = sdf.parse(cleaned) ?: continue
                // Verify the entire string was consumed (avoid partial parses like "28 Nov 2026 xyz")
                val cal = Calendar.getInstance().apply { time = parsed }
                val year = cal.get(Calendar.YEAR)
                if (year !in 1990..2100) continue

                // Re-verify strict match via ParsePosition so trailing garbage is rejected
                val pos = java.text.ParsePosition(0)
                val exactParsed = sdf.parse(cleaned, pos)
                if (exactParsed == null || pos.index != cleaned.length) continue

                return normalizeDateToNoon(exactParsed)
            } catch (_: Exception) {
                // Try next pattern
            }
        }
        return null
    }

    private fun excelSerialToDate(serial: Double): Date? {
        if (serial.isNaN() || serial.isInfinite()) return null
        val wholeDays = serial.toInt()
        if (wholeDays < 1 || wholeDays > 100000) return null

        // Excel 1900 date system: serial 1 = 1900-01-01; Excel erroneously treats 1900 as a leap year (serial 60 = 1900-02-29)
        val cal = Calendar.getInstance().apply {
            clear()
            if (wholeDays >= 60) {
                set(1899, Calendar.DECEMBER, 30, 12, 0, 0)
            } else {
                set(1899, Calendar.DECEMBER, 31, 12, 0, 0)
            }
            add(Calendar.DAY_OF_YEAR, wholeDays)
        }
        val year = cal.get(Calendar.YEAR)
        if (year !in 1990..2100) return null
        return cal.time
    }

    private fun normalizeDateToNoon(date: Date): Date {
        val cal = Calendar.getInstance().apply {
            time = date
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.time
    }

    private fun parseTransactionType(raw: String): String? {
        return when (raw.trim().replace(Regex("\\s+"), " ").uppercase(Locale.ENGLISH)) {
            "YOU GAVE", "GAVE" -> "GAVE"
            "YOU GOT", "GOT" -> "GOT"
            else -> null
        }
    }

    private sealed class AmountParse {
        data object Empty : AmountParse()
        data class Valid(val amount: Double) : AmountParse()
        data class Invalid(val raw: String) : AmountParse()
    }

    private fun parseAmountCell(cell: RawCell?): AmountParse {
        if (cell == null) return AmountParse.Empty
        val raw = cell.value.trim()
        if (raw.isEmpty() || raw == "-" || raw == "—") return AmountParse.Empty

        if (cell.isNumeric && cell.numericValue != null) {
            val v = cell.numericValue
            return if (v.isNaN() || v.isInfinite() || v < 0.0) {
                AmountParse.Invalid(raw)
            } else {
                AmountParse.Valid(v)
            }
        }

        // Strip currency symbols (₹, Rs., Rs, INR), commas, and whitespace
        val cleaned = raw
            .replace("₹", "")
            .replace(Regex("(?i)\\b(rs\\.?|inr)\\b"), "")
            .replace(",", "")
            .replace("\u00A0", "")
            .replace(" ", "")
            .trim()

        if (cleaned.isEmpty()) return AmountParse.Empty
        val parsed = cleaned.toDoubleOrNull()
        return if (parsed == null || parsed.isNaN() || parsed.isInfinite() || parsed < 0.0) {
            AmountParse.Invalid(raw)
        } else {
            AmountParse.Valid(parsed)
        }
    }

    private fun parseAndValidateTags(
        rawTagsText: String,
        rowNum: Int,
        errors: MutableList<ImportValidationError>
    ): List<String> {
        if (rawTagsText.isBlank()) return emptyList()

        // Split by commas/semicolons first; if a chunk has multiple '#tag' tokens separated by whitespace, split those too
        val rawTokens = mutableListOf<String>()
        for (segment in rawTagsText.split(',', ';')) {
            val trimmed = segment.trim()
            if (trimmed.isEmpty()) continue
            val hashCount = trimmed.count { it == '#' }
            if (hashCount > 1) {
                trimmed.split(Regex("(?=\\#)")).forEach { token ->
                    if (token.isNotBlank()) rawTokens.add(token.trim())
                }
            } else {
                rawTokens.add(trimmed)
            }
        }

        val normalized = linkedSetOf<String>()
        for (token in rawTokens) {
            val stripped = token.trim().trimStart('#').trim().replace(Regex("\\s+"), " ")
            if (stripped.isEmpty()) continue
            if (stripped.length > TagUtils.MAX_TAG_LENGTH) {
                errors.add(
                    ImportValidationError(
                        rowNumber = rowNum,
                        column = "Tags",
                        message = "Tag '#${stripped.take(20)}...' exceeds the ${TagUtils.MAX_TAG_LENGTH}-character limit."
                    )
                )
                continue
            }
            val cleanTag = TagUtils.normalizeTagName(stripped)
            if (cleanTag.isNotEmpty()) {
                normalized.add(cleanTag)
            }
        }

        if (normalized.size > TagUtils.MAX_EXPENSE_TAGS) {
            errors.add(
                ImportValidationError(
                    rowNumber = rowNum,
                    column = "Tags",
                    message = "Row has ${normalized.size} tags, exceeding the limit of ${TagUtils.MAX_EXPENSE_TAGS} tags per entry."
                )
            )
        }

        return normalized.take(TagUtils.MAX_EXPENSE_TAGS)
    }

    private fun buildDuplicateSignature(
        date: Date,
        type: String,
        supplierName: String,
        amount: Double,
        paidByUid: String
    ): String {
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(date)
        val cleanParty = supplierName.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ENGLISH)
        val paise = (abs(amount) * 100.0).roundToLong()
        return "$dayKey|$type|$cleanParty|$paise|$paidByUid"
    }

    private fun roundCurrency(value: Double): Double {
        return (value * 100.0).roundToLong() / 100.0
    }

    // -------------------------------------------------------------------------
    // OpenXML (.xlsx) ZIP + XML Reader
    // -------------------------------------------------------------------------

    private class InvalidXlsxException(message: String) : Exception(message)

    private fun readFirstWorksheetRows(inputStream: InputStream): List<RawRow> {
        val entries = mutableMapOf<String, ByteArray>()

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            var entryCount = 0
            while (entry != null) {
                entryCount++
                if (entryCount > 500) {
                    throw InvalidXlsxException("Spreadsheet archive contains too many entries.")
                }
                if (!entry.isDirectory) {
                    val normalizedName = entry.name.trimStart('/').replace('\\', '/')
                    if (isNeededXlsxEntry(normalizedName)) {
                        entries[normalizedName] = readBoundedBytes(zis, MAX_ENTRY_BYTES)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        if (entries.isEmpty()) {
            throw InvalidXlsxException("Selected file is not a valid Excel (.xlsx) workbook.")
        }

        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val dateStyleIndices = entries["xl/styles.xml"]?.let { parseDateStyleIndices(it) } ?: emptySet()

        val firstSheetPath = resolveFirstWorksheetPath(entries)
            ?: throw InvalidXlsxException("No worksheet found in this Excel (.xlsx) file.")
        val sheetBytes = entries[firstSheetPath]
            ?: throw InvalidXlsxException("Could not read worksheet data from this Excel (.xlsx) file.")

        return parseWorksheetXml(sheetBytes, sharedStrings, dateStyleIndices)
    }

    private fun isNeededXlsxEntry(path: String): Boolean {
        return path == "xl/workbook.xml" ||
            path == "xl/_rels/workbook.xml.rels" ||
            path == "xl/sharedStrings.xml" ||
            path == "xl/styles.xml" ||
            (path.startsWith("xl/worksheets/") && path.endsWith(".xml"))
    }

    private fun readBoundedBytes(zis: ZipInputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = zis.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw InvalidXlsxException("Spreadsheet file is too large to import.")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun resolveFirstWorksheetPath(entries: Map<String, ByteArray>): String? {
        val workbookBytes = entries["xl/workbook.xml"]
        val relsBytes = entries["xl/_rels/workbook.xml.rels"]

        if (workbookBytes != null && relsBytes != null) {
            try {
                val wbDoc = parseXml(workbookBytes)
                val sheets = wbDoc.getElementsByTagNameNS("*", "sheet")
                if (sheets.length > 0) {
                    val firstSheet = sheets.item(0) as? Element
                    val relId = firstSheet?.getAttributeNS(
                        "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                        "id"
                    )?.ifBlank { null }
                        ?: firstSheet?.getAttribute("r:id")?.ifBlank { null }

                    if (relId != null) {
                        val relsDoc = parseXml(relsBytes)
                        val relNodes = relsDoc.getElementsByTagNameNS("*", "Relationship")
                        for (i in 0 until relNodes.length) {
                            val relEl = relNodes.item(i) as? Element ?: continue
                            if (relEl.getAttribute("Id") == relId) {
                                val target = relEl.getAttribute("Target").trimStart('/')
                                val fullPath = if (target.startsWith("xl/")) target else "xl/$target"
                                if (entries.containsKey(fullPath)) return fullPath
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Fall back to sheet1.xml below
            }
        }

        if (entries.containsKey("xl/worksheets/sheet1.xml")) {
            return "xl/worksheets/sheet1.xml"
        }
        return entries.keys.filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
            .minOrNull()
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val result = mutableListOf<String>()
        val doc = parseXml(bytes)
        val siNodes = doc.getElementsByTagNameNS("*", "si")
        for (i in 0 until siNodes.length) {
            val si = siNodes.item(i) as? Element ?: continue
            result.add(extractTextFromContainer(si))
        }
        return result
    }

    private fun parseDateStyleIndices(bytes: ByteArray): Set<Int> {
        val dateStyleIndices = mutableSetOf<Int>()
        try {
            val doc = parseXml(bytes)

            // 1. Custom numFmts
            val customDateFmtIds = mutableSetOf<Int>()
            val numFmtNodes = doc.getElementsByTagNameNS("*", "numFmt")
            for (i in 0 until numFmtNodes.length) {
                val el = numFmtNodes.item(i) as? Element ?: continue
                val id = el.getAttribute("numFmtId").toIntOrNull() ?: continue
                val formatCode = el.getAttribute("formatCode")
                if (isDateFormatCode(formatCode)) {
                    customDateFmtIds.add(id)
                }
            }

            // 2. cellXfs (xf index corresponds to cell attribute s="...")
            val cellXfsContainers = doc.getElementsByTagNameNS("*", "cellXfs")
            if (cellXfsContainers.length > 0) {
                val cellXfs = cellXfsContainers.item(0)
                var xfIndex = 0
                val children = cellXfs.childNodes
                for (i in 0 until children.length) {
                    val child = children.item(i)
                    if (child.nodeType == Node.ELEMENT_NODE && child.localName == "xf") {
                        val el = child as Element
                        val numFmtId = el.getAttribute("numFmtId").toIntOrNull() ?: 0
                        if (numFmtId in BUILTIN_DATE_NUM_FMT_IDS || numFmtId in customDateFmtIds) {
                            dateStyleIndices.add(xfIndex)
                        }
                        xfIndex++
                    }
                }
            }
        } catch (_: Exception) {
            // Non-fatal: continue without custom date styles
        }
        return dateStyleIndices
    }

    private fun isDateFormatCode(formatCode: String): Boolean {
        if (formatCode.isBlank()) return false
        // Strip quoted literals ("₹") and bracketed tokens ([Red], [$-409]) before inspecting format tokens
        val cleaned = formatCode
            .replace(Regex("\"[^\"]*\""), "")
            .replace(Regex("\\[[^\\]]*\\]"), "")
            .replace(Regex("\\\\."), "")
            .lowercase(Locale.ENGLISH)
        // Exclude pure currency/number formats containing # or 0 without date tokens
        val hasYearOrDay = cleaned.contains('y') || cleaned.contains('d')
        val hasMonth = cleaned.contains('m')
        return hasYearOrDay && (hasMonth || cleaned.contains("yy"))
    }

    private fun parseWorksheetXml(
        bytes: ByteArray,
        sharedStrings: List<String>,
        dateStyleIndices: Set<Int>
    ): List<RawRow> {
        val doc = parseXml(bytes)
        val rows = mutableListOf<RawRow>()
        val rowNodes = doc.getElementsByTagNameNS("*", "row")

        for (i in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(i) as? Element ?: continue
            val rowNum = rowEl.getAttribute("r").toIntOrNull() ?: (i + 1)
            val cellMap = mutableMapOf<Int, RawCell>()
            var fallbackColIndex = 0

            val children = rowEl.childNodes
            for (j in 0 until children.length) {
                val child = children.item(j)
                if (child.nodeType != Node.ELEMENT_NODE || child.localName != "c") continue
                val cEl = child as Element

                val ref = cEl.getAttribute("r")
                val colIndex = parseColumnIndexFromRef(ref) ?: fallbackColIndex
                fallbackColIndex = colIndex + 1

                val cellType = cEl.getAttribute("t")
                val styleIdx = cEl.getAttribute("s").toIntOrNull()
                val isDateStyle = styleIdx != null && styleIdx in dateStyleIndices

                val rawCell = when (cellType) {
                    "s" -> {
                        val idx = getChildElementText(cEl, "v")?.trim()?.toIntOrNull()
                        val str = if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                        RawCell(colIndex, str, isNumeric = false, numericValue = null, isDateStyle = false)
                    }
                    "inlineStr" -> {
                        val isEl = getFirstChildElement(cEl, "is")
                        val str = if (isEl != null) extractTextFromContainer(isEl) else ""
                        RawCell(colIndex, str, isNumeric = false, numericValue = null, isDateStyle = false)
                    }
                    "str", "e" -> {
                        val str = getChildElementText(cEl, "v") ?: ""
                        RawCell(colIndex, str, isNumeric = false, numericValue = null, isDateStyle = false)
                    }
                    "b" -> {
                        val v = getChildElementText(cEl, "v")?.trim()
                        val str = if (v == "1") "TRUE" else "FALSE"
                        RawCell(colIndex, str, isNumeric = false, numericValue = null, isDateStyle = false)
                    }
                    else -> {
                        // Default OpenXML numeric cell (or blank)
                        val vText = getChildElementText(cEl, "v")?.trim() ?: ""
                        val numVal = vText.toDoubleOrNull()
                        RawCell(
                            colIndex = colIndex,
                            value = vText,
                            isNumeric = numVal != null,
                            numericValue = numVal,
                            isDateStyle = isDateStyle
                        )
                    }
                }
                cellMap[colIndex] = rawCell
            }

            rows.add(RawRow(excelRowNumber = rowNum, cells = cellMap))
        }

        return rows
    }

    private fun parseXml(bytes: ByteArray): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            try {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            } catch (_: Exception) {
            }
            try {
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            } catch (_: Exception) {
            }
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun extractTextFromContainer(container: Element): String {
        val sb = StringBuilder()
        val tNodes = container.getElementsByTagNameNS("*", "t")
        for (i in 0 until tNodes.length) {
            val text = tNodes.item(i)?.textContent ?: ""
            sb.append(text)
        }
        return sb.toString()
    }

    private fun getFirstChildElement(parent: Element, localName: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE && child.localName == localName) {
                return child as Element
            }
        }
        return null
    }

    private fun getChildElementText(parent: Element, localName: String): String? {
        return getFirstChildElement(parent, localName)?.textContent
    }

    private fun parseColumnIndexFromRef(ref: String): Int? {
        if (ref.isBlank()) return null
        var col = 0
        var foundLetter = false
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
                foundLetter = true
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
                foundLetter = true
            } else {
                break
            }
        }
        return if (foundLetter) col - 1 else null
    }
}
