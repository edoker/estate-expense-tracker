package com.example.data.util

import com.google.firebase.Timestamp

/**
 * Represents a single validated ledger transaction parsed from an Excel (.xlsx) row.
 */
data class ParsedImportExpense(
    val rowNumber: Int,
    val date: Timestamp,
    val type: String, // "GAVE" or "GOT"
    val supplierName: String,
    val paymentMode: String, // "UPI", "Cash", "Cheque", "Netbanking"
    val paidByUid: String,
    val paidByDisplayName: String,
    val note: String?,
    val tags: List<String>,
    val amount: Double,
    val isPotentialDuplicate: Boolean = false
)

/**
 * Represents a file-level, header-level, or row-level validation failure encountered while
 * parsing an imported Excel (.xlsx) file.
 */
data class ImportValidationError(
    val rowNumber: Int? = null,
    val column: String,
    val message: String
) {
    fun formatDisplay(): String {
        return if (rowNumber != null) {
            "Row $rowNumber ($column): $message"
        } else {
            "$column: $message"
        }
    }
}

/**
 * Outcome of parsing and validating an Excel (.xlsx) ledger file.
 */
sealed class ExcelImportParseResult {
    data class Success(
        val rows: List<ParsedImportExpense>,
        val totalGave: Double,
        val totalGot: Double,
        val gaveCount: Int,
        val gotCount: Int,
        val newTagsToCreate: List<String>,
        val duplicateRowNumbers: List<Int>
    ) : ExcelImportParseResult() {
        val netBalance: Double
            get() = totalGot - totalGave
    }

    data class ValidationFailure(
        val errors: List<ImportValidationError>
    ) : ExcelImportParseResult()
}

/**
 * UI state machine for the Import Excel (.xlsx) bottom sheet.
 */
sealed class ExcelImportUiState {
    data object Idle : ExcelImportUiState()

    data class Parsing(
        val fileName: String
    ) : ExcelImportUiState()

    data class ValidationFailed(
        val fileName: String,
        val errors: List<ImportValidationError>
    ) : ExcelImportUiState()

    data class PreviewReady(
        val fileName: String,
        val result: ExcelImportParseResult.Success
    ) : ExcelImportUiState()

    data class Importing(
        val fileName: String,
        val totalRows: Int
    ) : ExcelImportUiState()

    data class Error(
        val fileName: String,
        val message: String,
        val retryResult: ExcelImportParseResult.Success? = null
    ) : ExcelImportUiState()
}
