package com.example.footballpredict.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "fixtures",
    indices = [
        Index(value = ["matchweek", "sortOrder", "id"], name = "idx_fixtures_matchweek_order")
    ]
)
data class FixtureEntity(
    @PrimaryKey val id: Int,
    val matchweek: Int,
    val homeTeamId: Int,
    val awayTeamId: Int,
    val kickoffTimestamp: Long, // Monotonic kickoff time
    val homeScore: Int? = null,
    val awayScore: Int? = null,
    val isFinished: Boolean = false,
    val isCanceled: Boolean = false,
    val league: String = "Premier League",
    val sortOrder: Int = 0
)
