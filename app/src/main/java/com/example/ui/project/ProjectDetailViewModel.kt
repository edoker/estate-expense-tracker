package com.example.ui.project

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.Audit
import com.example.data.model.Expense
import com.example.data.model.ExpenseAttachment
import com.example.data.model.Invite
import com.example.data.model.Project
import com.example.data.model.User
import com.example.data.repository.AuditRepository
import com.example.data.repository.ExpenseRepository
import com.example.data.repository.ProjectRepository
import com.example.data.util.ExcelImportParseResult
import com.example.data.util.ExcelImportParser
import com.example.data.util.ExcelImportUiState
import com.example.data.util.ImportValidationError
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class ProjectDetailViewModel(
    val projectId: String,
    private val projectRepository: ProjectRepository,
    private val expenseRepository: ExpenseRepository,
    private val auditRepository: AuditRepository,
    initialUser: User
) : ViewModel() {

    var currentUser: User = initialUser
        private set

    fun updateCurrentUser(user: User) {
        currentUser = user
    }

    fun generateExpenseId(): String {
        return expenseRepository.generateExpenseId(projectId)
    }

    val project: StateFlow<Project?> = projectRepository
        .observeProject(projectId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val pendingInvites: StateFlow<List<Invite>> = projectRepository
        .observePendingInvitesForProject(projectId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val expenses: StateFlow<List<Expense>> = expenseRepository
        .observeProjectExpenses(projectId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val auditTrail: StateFlow<List<Audit>> = auditRepository
        .observeProjectAudit(projectId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    private val _selectedTab = MutableStateFlow(0) // 0: Expenses, 1: Audit Trail, 2: Members
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _operationMessage = MutableStateFlow<String?>(null)
    val operationMessage: StateFlow<String?> = _operationMessage.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _excelImportState = MutableStateFlow<ExcelImportUiState>(ExcelImportUiState.Idle)
    val excelImportState: StateFlow<ExcelImportUiState> = _excelImportState.asStateFlow()

    fun selectTab(tabIndex: Int) {
        _selectedTab.value = tabIndex
    }

    fun invitePartner(email: String, onSuccess: () -> Unit) {
        val currentProj = project.value ?: return
        _isProcessing.value = true
        viewModelScope.launch {
            val result = projectRepository.invitePartner(
                projectId = currentProj.id,
                projectName = currentProj.name,
                invitedEmail = email,
                inviter = currentUser,
                currentMembers = currentProj.members
            )
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = "Invitation sent to $email"
                onSuccess()
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to send invitation"
            }
        }
    }

    fun cancelInvite(inviteId: String) {
        _isProcessing.value = true
        viewModelScope.launch {
            val result = projectRepository.cancelInvite(inviteId)
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = "Invitation cancelled"
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to cancel invitation"
            }
        }
    }

    fun createExpense(
        supplierName: String,
        supplierPhone: String?,
        amount: Double,
        date: Timestamp,
        paidByUid: String,
        note: String?,
        type: String = "GAVE",
        paymentMode: String = "UPI",
        tags: List<String> = emptyList(),
        attachments: List<ExpenseAttachment> = emptyList(),
        expenseId: String? = null,
        onSuccess: () -> Unit
    ) {
        val rawMembers = project.value?.members ?: emptyMap()
        val members = if (currentUser.displayName.isNotBlank()) {
            rawMembers.mapValues { (uid, member) ->
                if (uid == currentUser.uid) member.copy(name = currentUser.displayName) else member
            }
        } else {
            rawMembers
        }
        val actorName = currentUser.displayName.ifBlank { "Partner" }

        _isProcessing.value = true
        viewModelScope.launch {
            val result = expenseRepository.createExpense(
                projectId = projectId,
                supplierName = supplierName,
                supplierPhone = supplierPhone,
                amount = amount,
                date = date,
                paidByUid = paidByUid,
                note = note,
                type = type,
                paymentMode = paymentMode,
                tags = tags,
                attachments = attachments,
                expenseId = expenseId,
                currentUserId = currentUser.uid,
                currentUserName = actorName,
                members = members
            )
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = if (type == "GOT") "Income recorded successfully" else "Payment logged successfully"
                onSuccess()
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to log transaction"
            }
        }
    }

    fun updateExpense(
        oldExpense: Expense,
        supplierName: String,
        supplierPhone: String?,
        amount: Double,
        date: Timestamp,
        paidByUid: String,
        note: String?,
        type: String = oldExpense.type,
        paymentMode: String = oldExpense.paymentMode,
        tags: List<String> = oldExpense.tags,
        attachments: List<ExpenseAttachment> = oldExpense.attachments,
        onSuccess: () -> Unit
    ) {
        val rawMembers = project.value?.members ?: emptyMap()
        val members = if (currentUser.displayName.isNotBlank()) {
            rawMembers.mapValues { (uid, member) ->
                if (uid == currentUser.uid) member.copy(name = currentUser.displayName) else member
            }
        } else {
            rawMembers
        }
        val actorName = currentUser.displayName.ifBlank { "Partner" }

        _isProcessing.value = true
        viewModelScope.launch {
            val result = expenseRepository.updateExpense(
                projectId = projectId,
                oldExpense = oldExpense,
                supplierName = supplierName,
                supplierPhone = supplierPhone,
                amount = amount,
                date = date,
                paidByUid = paidByUid,
                note = note,
                type = type,
                paymentMode = paymentMode,
                tags = tags,
                attachments = attachments,
                currentUserId = currentUser.uid,
                currentUserName = actorName,
                members = members
            )
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = "Transaction updated successfully"
                onSuccess()
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to update transaction"
            }
        }
    }

    fun removeAttachment(
        expense: Expense,
        attachment: ExpenseAttachment,
        onSuccess: () -> Unit
    ) {
        val actorName = currentUser.displayName.ifBlank { "Partner" }

        _isProcessing.value = true
        viewModelScope.launch {
            val result = expenseRepository.removeAttachment(
                projectId = projectId,
                expense = expense,
                attachmentToRemove = attachment,
                currentUserId = currentUser.uid,
                currentUserName = actorName
            )
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = "Attachment removed"
                onSuccess()
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to remove attachment"
            }
        }
    }

    fun softDeleteExpense(
        expense: Expense,
        onSuccess: () -> Unit
    ) {
        val actorName = currentUser.displayName.ifBlank { "Partner" }

        _isProcessing.value = true
        viewModelScope.launch {
            val result = expenseRepository.softDeleteExpense(
                projectId = projectId,
                expense = expense,
                currentUserId = currentUser.uid,
                currentUserName = actorName
            )
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = "Transaction deleted"
                onSuccess()
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to delete transaction"
            }
        }
    }

    fun deleteProject(onSuccess: () -> Unit) {
        ProjectRepository.deletedProjectIds.add(projectId)
        _isProcessing.value = true
        viewModelScope.launch {
            val result = projectRepository.deleteProject(projectId)
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = "Project deleted successfully"
                onSuccess()
            }.onFailure { error ->
                ProjectRepository.deletedProjectIds.remove(projectId)
                _operationMessage.value = error.localizedMessage ?: "Failed to delete project"
            }
        }
    }

    fun removeMember(targetUid: String, memberName: String) {
        _isProcessing.value = true
        viewModelScope.launch {
            val result = projectRepository.removeMember(projectId, targetUid)
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = "$memberName removed from project"
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to remove member"
            }
        }
    }

    fun createTag(
        rawTagName: String,
        onResult: (Result<String>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = projectRepository.createTag(projectId, rawTagName)
            result.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to create tag"
            }
            onResult(result)
        }
    }

    fun renameTag(
        oldTag: String,
        rawNewTag: String,
        onResult: (Result<Pair<String, Int>>) -> Unit = {}
    ) {
        val actorName = currentUser.displayName.ifBlank { "Partner" }
        _isProcessing.value = true
        viewModelScope.launch {
            val result = projectRepository.renameTag(
                projectId = projectId,
                oldTag = oldTag,
                rawNewTag = rawNewTag,
                actorName = actorName
            )
            _isProcessing.value = false
            result.onSuccess { (newName, affectedCount) ->
                _operationMessage.value = if (affectedCount > 0) {
                    val word = if (affectedCount == 1) "entry" else "entries"
                    "Renamed #$oldTag to #$newName ($affectedCount $word updated)"
                } else {
                    "Renamed #$oldTag to #$newName"
                }
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to rename tag"
            }
            onResult(result)
        }
    }

    fun deleteTag(
        tagName: String,
        usageCount: Int,
        onResult: (Result<Unit>) -> Unit = {}
    ) {
        val actorName = currentUser.displayName.ifBlank { "Partner" }
        _isProcessing.value = true
        viewModelScope.launch {
            val result = projectRepository.deleteTag(
                projectId = projectId,
                tagName = tagName,
                actorName = actorName,
                usageCount = usageCount
            )
            _isProcessing.value = false
            result.onSuccess {
                _operationMessage.value = "Removed #$tagName from project tags"
            }.onFailure { error ->
                _operationMessage.value = error.localizedMessage ?: "Failed to delete tag"
            }
            onResult(result)
        }
    }

    fun clearOperationMessage() {
        _operationMessage.value = null
    }

    fun resetExcelImportState() {
        if (_excelImportState.value !is ExcelImportUiState.Importing) {
            _excelImportState.value = ExcelImportUiState.Idle
        }
    }

    fun parseExcelImport(context: Context, uri: Uri) {
        val currentProj = project.value ?: return
        val fileName = resolveFileName(context, uri)
        _excelImportState.value = ExcelImportUiState.Parsing(fileName)

        // Ensure current user's latest display name is reflected in member matching
        val resolvedMembers = if (currentUser.displayName.isNotBlank()) {
            currentProj.members.mapValues { (uid, member) ->
                if (uid == currentUser.uid) member.copy(name = currentUser.displayName) else member
            }
        } else {
            currentProj.members
        }
        val existingTags = currentProj.tags
        val existingExpenses = expenses.value

        viewModelScope.launch {
            val parseResult = withContext(Dispatchers.IO) {
                // Reject obvious non-.xlsx file extensions early with a clear message
                val lowerName = fileName.lowercase(Locale.ENGLISH)
                val hasDotExtension = lowerName.contains('.')
                if (hasDotExtension && !lowerName.endsWith(".xlsx")) {
                    return@withContext ExcelImportParseResult.ValidationFailure(
                        listOf(
                            ImportValidationError(
                                rowNumber = null,
                                column = "File Format",
                                message = "Only Excel (.xlsx) files are supported. Selected file '$fileName' is not an .xlsx file."
                            )
                        )
                    )
                }

                try {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: return@withContext ExcelImportParseResult.ValidationFailure(
                            listOf(
                                ImportValidationError(
                                    rowNumber = null,
                                    column = "File",
                                    message = "Unable to open the selected file. Please choose an .xlsx file from your device."
                                )
                            )
                        )
                    stream.use { input ->
                        ExcelImportParser.parseAndValidate(
                            inputStream = input,
                            members = resolvedMembers,
                            existingProjectTags = existingTags,
                            existingExpenses = existingExpenses
                        )
                    }
                } catch (e: Exception) {
                    ExcelImportParseResult.ValidationFailure(
                        listOf(
                            ImportValidationError(
                                rowNumber = null,
                                column = "File",
                                message = e.localizedMessage ?: "Failed to read the selected .xlsx file."
                            )
                        )
                    )
                }
            }

            _excelImportState.value = when (parseResult) {
                is ExcelImportParseResult.Success -> ExcelImportUiState.PreviewReady(fileName, parseResult)
                is ExcelImportParseResult.ValidationFailure -> ExcelImportUiState.ValidationFailed(fileName, parseResult.errors)
            }
        }
    }

    fun confirmExcelImport(onSuccess: () -> Unit) {
        val currentState = _excelImportState.value
        val (fileName, parsedResult) = when (currentState) {
            is ExcelImportUiState.PreviewReady -> currentState.fileName to currentState.result
            is ExcelImportUiState.Error -> {
                val retry = currentState.retryResult ?: return
                currentState.fileName to retry
            }
            else -> return
        }

        _excelImportState.value = ExcelImportUiState.Importing(
            fileName = fileName,
            totalRows = parsedResult.rows.size
        )

        viewModelScope.launch {
            val result = expenseRepository.importExpensesBatch(
                projectId = projectId,
                rows = parsedResult.rows,
                newTagsToCreate = parsedResult.newTagsToCreate,
                currentUserId = currentUser.uid
            )

            result.onSuccess { (importedCount, newTagsCount) ->
                _excelImportState.value = ExcelImportUiState.Idle
                val entryWord = if (importedCount == 1) "entry" else "entries"
                val tagSuffix = if (newTagsCount > 0) {
                    val tagWord = if (newTagsCount == 1) "new tag" else "new tags"
                    " ($newTagsCount $tagWord added)"
                } else {
                    ""
                }
                _operationMessage.value = "Imported $importedCount $entryWord$tagSuffix"
                onSuccess()
            }.onFailure { error ->
                _excelImportState.value = ExcelImportUiState.Error(
                    fileName = fileName,
                    message = error.localizedMessage ?: "Failed to import entries. Please try again.",
                    retryResult = parsedResult
                )
            }
        }
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx != -1) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (_: Exception) {
            // Fall back to URI segment
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Selected file.xlsx"
    }
}
