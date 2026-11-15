package com.flxrs.dankchat.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** A named group of highlighted users; every member uses the group's color (the group color is master). */
@Serializable
@Entity(tableName = "user_highlight_group")
data class UserHighlightGroupEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long,
    val name: String,
    val color: Int,
    @ColumnInfo(name = "is_default", defaultValue = "0")
    val isDefault: Boolean = false,
)
