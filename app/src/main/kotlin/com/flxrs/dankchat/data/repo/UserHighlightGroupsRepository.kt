package com.flxrs.dankchat.data.repo

import androidx.room.withTransaction
import com.flxrs.dankchat.data.database.DankChatDatabase
import com.flxrs.dankchat.data.database.dao.UserHighlightDao
import com.flxrs.dankchat.data.database.dao.UserHighlightGroupDao
import com.flxrs.dankchat.data.database.entity.UserHighlightEntity
import com.flxrs.dankchat.data.database.entity.UserHighlightGroupEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import org.koin.core.annotation.Single

/**
 * Highlighted users and their groups (ported from the owner's Xtra5 build).
 * - Ungrouped users have their own color; group members use the group's color.
 * - A user is in exactly one place: ungrouped or one group.
 * - One group can be the default group, which long-pressing a chatter toggles them in and out of.
 */
@Single
class UserHighlightGroupsRepository(
    private val database: DankChatDatabase,
    private val userDao: UserHighlightDao,
    private val groupDao: UserHighlightGroupDao,
) {

    data class State(
        val users: List<UserHighlightEntity> = emptyList(),
        val groups: List<UserHighlightGroupEntity> = emptyList(),
    ) {
        val defaultGroup: UserHighlightGroupEntity? get() = groups.firstOrNull { it.isDefault }
        fun members(group: UserHighlightGroupEntity) = users.filter { it.groupId == group.id }
        val ungrouped: List<UserHighlightEntity> get() = users.filter { user -> user.groupId == null || groups.none { it.id == user.groupId } }
    }

    val state: Flow<State> = combine(userDao.getUserHighlightsFlow(), groupDao.getGroupsFlow()) { users, groups ->
        State(users.filter { it.username.isNotBlank() }.sortedBy { it.username.lowercase() }, groups.sortedBy { it.name.lowercase() })
    }

    // Users

    /** Adds [rawName] to [groupId] (or ungrouped with [color]), taking them out of wherever they were. Returns the cleaned name. */
    suspend fun addUser(rawName: String, groupId: Long?, color: Int?): String? {
        val name = cleanUserName(rawName) ?: return null
        database.withTransaction {
            removeUserEverywhere(name)
            userDao.addHighlight(newUser(name, groupId = groupId, color = if (groupId == null) color else null))
        }
        return name
    }

    /** Same place and color; another entry that already had the new name is dropped. */
    suspend fun renameUser(user: UserHighlightEntity, rawName: String) {
        val name = cleanUserName(rawName) ?: return
        database.withTransaction {
            userDao.getUserHighlights()
                .filter { it.id != user.id && it.username.equals(name, ignoreCase = true) }
                .forEach { userDao.deleteHighlight(it) }
            userDao.addHighlight(user.copy(username = name))
        }
    }

    /** Moves to [groupId], or to ungrouped keeping the color they currently show. */
    suspend fun moveUser(user: UserHighlightEntity, groupId: Long?) {
        val currentColor = colorOf(user)
        userDao.addHighlight(
            when (groupId) {
                null -> user.copy(groupId = null, customColor = currentColor)
                else -> user.copy(groupId = groupId, customColor = null)
            }
        )
    }

    /** A user's own color; a grouped user is moved to ungrouped (the caller confirms this first). */
    suspend fun setUserColor(user: UserHighlightEntity, color: Int) {
        userDao.addHighlight(user.copy(groupId = null, customColor = color))
    }

    suspend fun removeUser(user: UserHighlightEntity) = userDao.deleteHighlight(user)

    // Groups

    suspend fun createGroup(name: String, color: Int): Long {
        val cleaned = name.trim().ifEmpty { return -1 }
        return groupDao.upsert(UserHighlightGroupEntity(id = 0, name = cleaned, color = color))
    }

    /** Recolors every member at once (members have no color of their own). */
    suspend fun setGroupColor(group: UserHighlightGroupEntity, color: Int) {
        groupDao.upsert(group.copy(color = color))
    }

    /** A default group stays the default under its new name. */
    suspend fun renameGroup(group: UserHighlightGroupEntity, name: String) {
        val cleaned = name.trim().ifEmpty { return }
        groupDao.upsert(group.copy(name = cleaned))
    }

    suspend fun setDefaultGroup(group: UserHighlightGroupEntity?) {
        database.withTransaction {
            groupDao.getGroups().forEach { existing ->
                val shouldBeDefault = existing.id == group?.id
                if (existing.isDefault != shouldBeDefault) {
                    groupDao.upsert(existing.copy(isDefault = shouldBeDefault))
                }
            }
        }
    }

    /** [keepUsers]: members become ungrouped with the group's color; otherwise they are removed too. */
    suspend fun deleteGroup(group: UserHighlightGroupEntity, keepUsers: Boolean) {
        database.withTransaction {
            userDao.getUserHighlights().filter { it.groupId == group.id }.forEach { member ->
                when {
                    keepUsers -> userDao.addHighlight(member.copy(groupId = null, customColor = group.color))
                    else      -> userDao.deleteHighlight(member)
                }
            }
            groupDao.delete(group)
        }
    }

    // Long-press in chat

    sealed interface ToggleResult {
        data class Added(val user: String, val group: String) : ToggleResult
        data class Removed(val user: String, val group: String) : ToggleResult
        data object NoDefaultGroup : ToggleResult
    }

    /** Moves [rawName] into the default group, or takes them out of it if already in it. */
    suspend fun toggleInDefaultGroup(rawName: String): ToggleResult {
        val name = cleanUserName(rawName) ?: return ToggleResult.NoDefaultGroup
        return database.withTransaction {
            val group = groupDao.getGroups().firstOrNull { it.isDefault } ?: return@withTransaction ToggleResult.NoDefaultGroup
            val wasMember = userDao.getUserHighlights().any { it.groupId == group.id && it.username.equals(name, ignoreCase = true) }
            removeUserEverywhere(name)
            when {
                wasMember -> ToggleResult.Removed(name, group.name)
                else      -> {
                    userDao.addHighlight(newUser(name, groupId = group.id, color = null))
                    ToggleResult.Added(name, group.name)
                }
            }
        }
    }

    private suspend fun colorOf(user: UserHighlightEntity): Int? {
        val group = user.groupId?.let { id -> groupDao.getGroups().firstOrNull { it.id == id } }
        return group?.color ?: user.customColor
    }

    private suspend fun removeUserEverywhere(name: String) {
        userDao.getUserHighlights()
            .filter { it.username.equals(name, ignoreCase = true) }
            .forEach { userDao.deleteHighlight(it) }
    }

    private fun newUser(name: String, groupId: Long?, color: Int?) = UserHighlightEntity(
        id = 0,
        enabled = true,
        username = name,
        createNotification = false,
        customColor = color,
        groupId = groupId,
    )

    companion object {
        /** Strips a leading "@" and spaces, commas, semicolons, "#" and "|". */
        fun cleanUserName(raw: String): String? = raw.trim()
            .removePrefix("@")
            .filterNot { it.isWhitespace() || it in ",;#|" }
            .ifEmpty { null }
    }
}
