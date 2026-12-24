package com.example.footballpredict.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "participant_leaderboard",
    indices = [
        Index(value = ["matchweek", "points"], name = "idx_participant_leaderboard_mw_pts"),
        Index(value = ["username", "deviceId"], name = "idx_participant_leaderboard_user_device")
    ]
)
data class LeaderboardEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val matchweek: Int,
    val username: String,
    val deviceId: String,
    val points: Int,
    val exactScores: Int,
    val marginScores: Int = 0,
    val outcomeScores: Int = 0,
    val prizeText: String = "",
    val prizeAmount: Int = 0
)
