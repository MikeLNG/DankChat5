package com.flxrs.dankchat.data.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import com.flxrs.dankchat.data.database.entity.UserHighlightGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserHighlightGroupDao {

    @Query("SELECT * FROM user_highlight_group")
    suspend fun getGroups(): List<UserHighlightGroupEntity>

    @Query("SELECT * FROM user_highlight_group")
    fun getGroupsFlow(): Flow<List<UserHighlightGroupEntity>>

    @Upsert
    suspend fun upsert(group: UserHighlightGroupEntity): Long

    @Upsert
    suspend fun upsertAll(groups: List<UserHighlightGroupEntity>)

    @Delete
    suspend fun delete(group: UserHighlightGroupEntity)

    @Query("DELETE FROM user_highlight_group")
    suspend fun deleteAll()
}
