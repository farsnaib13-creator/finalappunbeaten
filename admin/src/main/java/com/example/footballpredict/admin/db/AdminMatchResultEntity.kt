package com.example.footballpredict.admin.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "admin_match_results",
    indices = [
        Index(value = ["matchweek"], name = "idx_admin_match_results_mw")
    ]
)
data class AdminMatchResultEntity(
    @PrimaryKey val fixtureId: Int,
    val matchweek: Int,
    val homeScore: Int,
    val awayScore: Int,
    val isCanceled: Boolean = false,
    val isPending: Boolean = false
)
