package com.example.data.repository

import android.content.Context
import android.util.Patterns
import com.example.R
import com.example.data.model.Invite
import com.example.data.model.Project
import com.example.data.model.ProjectMember
import com.example.data.model.User
import com.example.data.util.OperationType
import com.example.data.util.TagUtils
import com.example.data.util.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ProjectRepository(
    private val db: FirebaseFirestore
) {
    companion object {
        val deletedProjectIds: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    }

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing projects.")
    }

    fun observeUserProjects(userId: String): Flow<List<Project>> = flow {
        if (auth.currentUser == null || userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "projects"
        db.collection(path)
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    try {
                        val name = doc.getString("name") ?: ""
                        val adminUid = doc.getString("adminUid") ?: ""
                        val memberUids = (doc.get("memberUids") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                        val rawMembers = doc.get("members") as? Map<*, *> ?: emptyMap<Any, Any>()
                        val membersMap = rawMembers.mapNotNull { (key, value) ->
                            val uid = key as? String ?: return@mapNotNull null
                            val memberData = value as? Map<*, *> ?: return@mapNotNull null
                            val memName = memberData["name"] as? String ?: ""
                            val memEmail = memberData["email"] as? String ?: ""
                            val memRole = memberData["role"] as? String ?: "member"
                            uid to ProjectMember(name = memName, email = memEmail, role = memRole)
                        }.toMap()
                        val tags = (doc.get("tags") as? List<*>)
                            ?.filterIsInstance<String>()
                            ?.let { TagUtils.normalizeTagList(it, TagUtils.MAX_PROJECT_TAGS) }
                            ?: emptyList()
                        val createdAt = doc.getTimestamp("createdAt")

                        Project(
                            id = doc.id,
                            name = name,
                            adminUid = adminUid,
                            memberUids = memberUids,
                            members = membersMap,
                            tags = tags,
                            createdAt = createdAt
                        )
                    } catch (e: Exception) {
                        null
                    }
                }
            }
            .catch { error ->
                if (auth.currentUser != null && error is Exception) {
                    handleFirestoreError(error, OperationType.LIST, path)
                }
                emit(emptyList())
            }
            .collect { emit(it) }
    }

    fun observeProject(projectId: String): Flow<Project?> = flow {
        if (auth.currentUser == null || projectId.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "projects/$projectId"
        db.collection("projects").document(projectId)
            .snapshots()
            .map { doc ->
                if (!doc.exists()) return@map null
                try {
                    val name = doc.getString("name") ?: ""
                    val adminUid = doc.getString("adminUid") ?: ""
                    val memberUids = (doc.get("memberUids") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    val rawMembers = doc.get("members") as? Map<*, *> ?: emptyMap<Any, Any>()
                    val membersMap = rawMembers.mapNotNull { (key, value) ->
                        val uid = key as? String ?: return@mapNotNull null
                        val memberData = value as? Map<*, *> ?: return@mapNotNull null
                        val memName = memberData["name"] as? String ?: ""
                        val memEmail = memberData["email"] as? String ?: ""
                        val memRole = memberData["role"] as? String ?: "member"
                        uid to ProjectMember(name = memName, email = memEmail, role = memRole)
                    }.toMap()
                    val tags = (doc.get("tags") as? List<*>)
                        ?.filterIsInstance<String>()
                        ?.let { TagUtils.normalizeTagList(it, TagUtils.MAX_PROJECT_TAGS) }
                        ?: emptyList()
                    val createdAt = doc.getTimestamp("createdAt")

                    Project(
                        id = doc.id,
                        name = name,
                        adminUid = adminUid,
                        memberUids = memberUids,
                        members = membersMap,
                        tags = tags,
                        createdAt = createdAt
                    )
                } catch (e: Exception) {
                    null
                }
            }
            .catch { error ->
                if (!deletedProjectIds.contains(projectId) && auth.currentUser != null && error is Exception) {
                    val msg = error.message.orEmpty()
                    if (!msg.contains("PERMISSION_DENIED", ignoreCase = true) && !msg.contains("snapshot", ignoreCase = true)) {
                        handleFirestoreError(error, OperationType.GET, path)
                    }
                }
                emit(null)
            }
            .collect { emit(it) }
    }

    suspend fun createProject(name: String, user: User): Result<String> {
        val uid = requireUserId()
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) {
            return Result.failure(IllegalArgumentException("Project name cannot be empty"))
        }

        val projectsRef = db.collection("projects")
        val newDoc = projectsRef.document()
        val data = hashMapOf<String, Any?>(
            "name" to trimmedName,
            "adminUid" to uid,
            "memberUids" to listOf(uid),
            "members" to mapOf(
                uid to mapOf(
                    "name" to user.displayName.ifBlank { "Partner" },
                    "email" to user.email.lowercase().trim(),
                    "role" to "admin"
                )
            ),
            "tags" to emptyList<String>(),
            "createdAt" to FieldValue.serverTimestamp()
        )

        return try {
            newDoc.set(data).await()
            Result.success(newDoc.id)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, newDoc.path)
            Result.failure(e)
        }
    }

    fun observePendingInvitesForEmail(email: String): Flow<List<Invite>> = flow {
        val cleanEmail = email.lowercase().trim()
        if (auth.currentUser == null || cleanEmail.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "invites"
        db.collection(path)
            .whereEqualTo("invitedEmail", cleanEmail)
            .whereEqualTo("status", "pending")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(Invite::class.java)
            }
            .catch { error ->
                if (auth.currentUser != null && error is Exception) {
                    handleFirestoreError(error, OperationType.LIST, path)
                }
                emit(emptyList())
            }
            .collect { emit(it) }
    }

    fun observePendingInvitesForProject(projectId: String): Flow<List<Invite>> = flow {
        if (auth.currentUser == null || projectId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "invites"
        db.collection(path)
            .whereEqualTo("projectId", projectId)
            .whereEqualTo("status", "pending")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(Invite::class.java)
            }
            .catch { error ->
                if (!deletedProjectIds.contains(projectId) && auth.currentUser != null && error is Exception) {
                    val msg = error.message.orEmpty()
                    if (!msg.contains("PERMISSION_DENIED", ignoreCase = true) && !msg.contains("snapshot", ignoreCase = true)) {
                        handleFirestoreError(error, OperationType.LIST, path)
                    }
                }
                emit(emptyList())
            }
            .collect { emit(it) }
    }

    suspend fun invitePartner(
        projectId: String,
        projectName: String,
        invitedEmail: String,
        inviter: User,
        currentMembers: Map<String, ProjectMember>
    ): Result<Unit> {
        val uid = requireUserId()
        val cleanEmail = invitedEmail.lowercase().trim()

        if (!Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            return Result.failure(IllegalArgumentException("Please enter a valid email address"))
        }

        // Check if already a member
        val isAlreadyMember = currentMembers.values.any { it.email.lowercase().trim() == cleanEmail }
        if (isAlreadyMember) {
            return Result.failure(IllegalStateException("User is already a member of this project"))
        }

        val inviteDocId = "${projectId}_${cleanEmail}"
        val inviteRef = db.collection("invites").document(inviteDocId)

        return try {
            val inviteData = hashMapOf<String, Any?>(
                "projectId" to projectId,
                "projectName" to projectName,
                "invitedEmail" to cleanEmail,
                "invitedByUid" to uid,
                "invitedByName" to inviter.displayName.ifBlank { "Partner" },
                "status" to "pending",
                "createdAt" to FieldValue.serverTimestamp()
            )

            inviteRef.set(inviteData).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, inviteRef.path)
            Result.failure(e)
        }
    }

    suspend fun acceptInvite(invite: Invite, user: User): Result<Unit> {
        val uid = requireUserId()
        val projectRef = db.collection("projects").document(invite.projectId)
        val inviteRef = db.collection("invites").document(invite.id)

        return try {
            // Update project with new member
            val memberData = mapOf(
                "name" to user.displayName.ifBlank { "Partner" },
                "email" to user.email.lowercase().trim(),
                "role" to "member"
            )

            val batch = db.batch()
            batch.update(
                projectRef,
                "memberUids", FieldValue.arrayUnion(uid),
                "members.$uid", memberData
            )
            batch.update(inviteRef, "status", "accepted")
            batch.commit().await()

            Result.success(Unit)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, projectRef.path)
            Result.failure(e)
        }
    }

    suspend fun declineInvite(inviteId: String): Result<Unit> {
        requireUserId()
        val inviteRef = db.collection("invites").document(inviteId)
        return try {
            inviteRef.update("status", "declined").await()
            Result.success(Unit)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, inviteRef.path)
            Result.failure(e)
        }
    }

    suspend fun cancelInvite(inviteId: String): Result<Unit> {
        requireUserId()
        val inviteRef = db.collection("invites").document(inviteId)
        return try {
            inviteRef.delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, inviteRef.path)
            Result.failure(e)
        }
    }

    suspend fun removeMember(projectId: String, targetUid: String): Result<Unit> {
        val uid = requireUserId()
        if (targetUid == uid) {
            return Result.failure(IllegalStateException("Admins cannot remove themselves."))
        }
        val projectRef = db.collection("projects").document(projectId)
        return try {
            val snapshot = projectRef.get().await()
            val adminUid = snapshot.getString("adminUid")
            if (adminUid != uid) {
                return Result.failure(IllegalStateException("Only the project admin can remove members."))
            }
            if (targetUid == adminUid) {
                return Result.failure(IllegalStateException("Cannot remove the project admin."))
            }

            val rawMembers = snapshot.get("members") as? Map<*, *>
            val targetMemberData = rawMembers?.get(targetUid) as? Map<*, *>
            val targetEmail = (targetMemberData?.get("email") as? String)?.lowercase()?.trim().orEmpty()

            projectRef.update(
                "memberUids", FieldValue.arrayRemove(targetUid),
                "members.$targetUid", FieldValue.delete()
            ).await()

            // Best-effort cleanup of any prior invite doc for this member so future re-invites start fresh
            if (targetEmail.isNotBlank()) {
                try {
                    db.collection("invites").document("${projectId}_${targetEmail}").delete().await()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Non-fatal if no prior invite document exists
                }
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, projectRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        val uid = requireUserId()
        val projectRef = db.collection("projects").document(projectId)
        return try {
            val snapshot = projectRef.get().await()
            val adminUid = snapshot.getString("adminUid") ?: ""
            val memberUids = (snapshot.get("memberUids") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            if (adminUid.isNotBlank() && adminUid != uid && !memberUids.contains(uid)) {
                return Result.failure(IllegalStateException("Only project members can delete this project."))
            }
            deletedProjectIds.add(projectId)

            // Clean up any pending invites for this project
            try {
                val invitesSnap = db.collection("invites")
                    .whereEqualTo("projectId", projectId)
                    .get()
                    .await()
                for (doc in invitesSnap.documents) {
                    doc.reference.delete().await()
                }
            } catch (_: Exception) {
                // Non-fatal if invites cleanup encounters an issue
            }

            projectRef.delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            deletedProjectIds.remove(projectId)
            handleFirestoreError(e, OperationType.DELETE, projectRef.path)
            Result.failure(e)
        }
    }

    suspend fun updateMemberNameAcrossProjects(uid: String, newName: String): Result<Unit> {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) return Result.success(Unit)

        return try {
            val snapshot = db.collection("projects")
                .whereArrayContains("memberUids", uid)
                .get()
                .await()

            for (doc in snapshot.documents) {
                try {
                    doc.reference.update("members.$uid.name", cleanName).await()
                } catch (e: Exception) {
                    // Continue with other projects even if one fails
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "projects")
            Result.failure(e)
        }
    }

    /**
     * Creates a new shared project tag (available to all members of this project).
     */
    suspend fun createTag(projectId: String, rawTagName: String): Result<String> {
        return try {
            requireUserId()
            val normalized = TagUtils.normalizeTagName(rawTagName)
            if (normalized.isEmpty()) {
                return Result.failure(IllegalArgumentException("Tag name cannot be empty"))
            }

            val projectRef = db.collection("projects").document(projectId)
            val snapshot = projectRef.get().await()
            val existingTags = (snapshot.get("tags") as? List<*>)
                ?.filterIsInstance<String>()
                ?.let { TagUtils.normalizeTagList(it, TagUtils.MAX_PROJECT_TAGS) }
                ?: emptyList()

            if (existingTags.any { it.equals(normalized, ignoreCase = true) }) {
                return Result.success(normalized)
            }
            if (existingTags.size >= TagUtils.MAX_PROJECT_TAGS) {
                return Result.failure(IllegalStateException("Maximum of ${TagUtils.MAX_PROJECT_TAGS} tags reached for this project"))
            }

            val updatedTags = existingTags + normalized
            projectRef.update("tags", updatedTags).await()
            Result.success(normalized)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "projects/$projectId")
            Result.failure(e)
        }
    }

    /**
     * Renames a project tag in the shared tag list AND propagates the rename
     * to every non-deleted expense that carries the old tag, plus logs an audit record.
     */
    suspend fun renameTag(
        projectId: String,
        oldTag: String,
        rawNewTag: String,
        actorName: String
    ): Result<Pair<String, Int>> {
        return try {
            val uid = requireUserId()
            val normalizedOld = TagUtils.normalizeTagName(oldTag)
            val normalizedNew = TagUtils.normalizeTagName(rawNewTag)

            if (normalizedOld.isEmpty() || normalizedNew.isEmpty()) {
                return Result.failure(IllegalArgumentException("Tag name cannot be empty"))
            }
            if (normalizedOld == normalizedNew) {
                return Result.failure(IllegalArgumentException("New tag name must be different"))
            }

            val projectRef = db.collection("projects").document(projectId)
            val projectSnap = projectRef.get().await()
            val existingTags = (projectSnap.get("tags") as? List<*>)
                ?.filterIsInstance<String>()
                ?.let { TagUtils.normalizeTagList(it, TagUtils.MAX_PROJECT_TAGS) }
                ?: emptyList()

            if (existingTags.any { it.equals(normalizedNew, ignoreCase = true) }) {
                return Result.failure(IllegalArgumentException("Tag #$normalizedNew already exists"))
            }

            val updatedProjectTags = existingTags.map { tag ->
                if (tag.equals(normalizedOld, ignoreCase = true)) normalizedNew else tag
            }.distinct()

            // Find all non-deleted expenses carrying the old tag
            val matchingExpensesSnap = projectRef.collection("expenses")
                .whereArrayContains("tags", normalizedOld)
                .get()
                .await()

            val expensesToUpdate = matchingExpensesSnap.documents.filter { doc ->
                doc.getBoolean("isDeleted") != true
            }

            val affectedCount = expensesToUpdate.size
            val cleanActorName = actorName.trim().ifBlank { "Partner" }
            val entryWord = if (affectedCount == 1) "entry" else "entries"
            val summary = if (affectedCount > 0) {
                "$cleanActorName renamed tag #$normalizedOld to #$normalizedNew across $affectedCount $entryWord"
            } else {
                "$cleanActorName renamed tag #$normalizedOld to #$normalizedNew"
            }

            val auditRef = projectRef.collection("audit").document()
            val auditData = hashMapOf<String, Any>(
                "action" to "updated",
                "entityType" to "tag",
                "entityId" to normalizedNew,
                "actorUid" to uid,
                "actorName" to cleanActorName,
                "timestamp" to FieldValue.serverTimestamp(),
                "summary" to summary,
                "changes" to mapOf(
                    "tag" to mapOf("from" to normalizedOld, "to" to normalizedNew)
                ),
                "snapshot" to mapOf(
                    "oldName" to normalizedOld,
                    "newName" to normalizedNew,
                    "affectedEntries" to affectedCount
                )
            )

            // Commit in chunks of <= 450 operations to stay well under Firestore's 500-op batch limit
            val firstBatch = db.batch()
            firstBatch.update(projectRef, "tags", updatedProjectTags)
            firstBatch.set(auditRef, auditData)

            val firstChunkCount = minOf(expensesToUpdate.size, 448)
            for (i in 0 until firstChunkCount) {
                val doc = expensesToUpdate[i]
                val currentTags = (doc.get("tags") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                val newTags = currentTags.map { tag ->
                    if (TagUtils.normalizeTagName(tag) == normalizedOld) normalizedNew else TagUtils.normalizeTagName(tag)
                }.filter { it.isNotEmpty() }.distinct().take(TagUtils.MAX_EXPENSE_TAGS)

                firstBatch.update(
                    doc.reference,
                    mapOf(
                        "tags" to newTags,
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "updatedByUid" to uid
                    )
                )
            }
            firstBatch.commit().await()

            // Any remaining expenses in subsequent batches
            var offset = firstChunkCount
            while (offset < expensesToUpdate.size) {
                val batch = db.batch()
                val end = minOf(offset + 450, expensesToUpdate.size)
                for (i in offset until end) {
                    val doc = expensesToUpdate[i]
                    val currentTags = (doc.get("tags") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                    val newTags = currentTags.map { tag ->
                        if (TagUtils.normalizeTagName(tag) == normalizedOld) normalizedNew else TagUtils.normalizeTagName(tag)
                    }.filter { it.isNotEmpty() }.distinct().take(TagUtils.MAX_EXPENSE_TAGS)

                    batch.update(
                        doc.reference,
                        mapOf(
                            "tags" to newTags,
                            "updatedAt" to FieldValue.serverTimestamp(),
                            "updatedByUid" to uid
                        )
                    )
                }
                batch.commit().await()
                offset = end
            }

            Result.success(normalizedNew to affectedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "projects/$projectId")
            Result.failure(e)
        }
    }

    /**
     * Deletes a tag from the project's reusable tags list ONLY.
     * Existing entries that already carry this tag remain untouched.
     * Logs a read-only audit record in the project Audit Trail.
     */
    suspend fun deleteTag(
        projectId: String,
        tagName: String,
        actorName: String,
        usageCount: Int
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val normalized = TagUtils.normalizeTagName(tagName)
            if (normalized.isEmpty()) {
                return Result.failure(IllegalArgumentException("Tag name cannot be empty"))
            }

            val projectRef = db.collection("projects").document(projectId)
            val projectSnap = projectRef.get().await()
            val existingTags = (projectSnap.get("tags") as? List<*>)
                ?.filterIsInstance<String>()
                ?.let { TagUtils.normalizeTagList(it, TagUtils.MAX_PROJECT_TAGS) }
                ?: emptyList()

            val updatedProjectTags = existingTags.filterNot { it.equals(normalized, ignoreCase = true) }

            val cleanActorName = actorName.trim().ifBlank { "Partner" }
            val entryWord = if (usageCount == 1) "entry" else "entries"
            val summary = if (usageCount > 0) {
                "$cleanActorName deleted tag #$normalized from project tags (kept on $usageCount existing $entryWord)"
            } else {
                "$cleanActorName deleted tag #$normalized from project tags"
            }

            val auditRef = projectRef.collection("audit").document()
            val auditData = hashMapOf<String, Any>(
                "action" to "deleted",
                "entityType" to "tag",
                "entityId" to normalized,
                "actorUid" to uid,
                "actorName" to cleanActorName,
                "timestamp" to FieldValue.serverTimestamp(),
                "summary" to summary,
                "changes" to mapOf(
                    "tag" to mapOf("from" to normalized, "to" to null)
                ),
                "snapshot" to mapOf(
                    "tagName" to normalized,
                    "keptOnExistingEntries" to true,
                    "affectedEntries" to usageCount
                )
            )

            val batch = db.batch()
            batch.update(projectRef, "tags", updatedProjectTags)
            batch.set(auditRef, auditData)
            batch.commit().await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "projects/$projectId")
            Result.failure(e)
        }
    }
}
