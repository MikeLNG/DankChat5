package com.flxrs.dankchat.data.database.entity

import kotlinx.serialization.Serializable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Serializable
@Entity(tableName = "user_highlight")
data class UserHighlightEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long,
    val enabled: Boolean,
    val username: String,

    @ColumnInfo(name = "create_notification")
    val createNotification: Boolean = true,

    @ColumnInfo(name = "custom_color")
    val customColor: Int? = null,

    /** Group this user belongs to; null means ungrouped (uses its own color) */
    @ColumnInfo(name = "group_id", defaultValue = "NULL")
    val groupId: Long? = null,
)
