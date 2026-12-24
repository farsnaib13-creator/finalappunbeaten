package com.example.footballpredict.admin.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "admin_fixtures",
    indices = [
        Index(value = ["matchweek", "sortOrder", "id"], name = "idx_admin_fixtures_mw_order")
    ]
)
data class AdminFixtureEntity(
    @PrimaryKey val id: Int,
    val matchweek: Int,
    val homeTeamId: Int,
    val homeTeamName: String,
    val homeTeamShort: String,
    val awayTeamId: Int,
    val awayTeamName: String,
    val awayTeamShort: String,
    val kickoffTimestamp: Long,
    val date: String,
    val time: String,
    val league: String,
    val sortOrder: Int = 0
) {
    fun toFixtureMap(): Map<String, Any> = mapOf(
        "id" to id,
        "matchweek" to matchweek,
        "homeTeamId" to homeTeamId,
        "homeTeamName" to homeTeamName,
        "homeTeamShort" to homeTeamShort,
        "awayTeamId" to awayTeamId,
        "awayTeamName" to awayTeamName,
        "awayTeamShort" to awayTeamShort,
        "kickoffTimestamp" to kickoffTimestamp,
        "date" to date,
        "time" to time,
        "league" to league,
        "sortOrder" to sortOrder
    )

    companion object {
        fun deterministicTeamId(league: String, teamName: String): Int {
            val normalized = "${league.trim().lowercase()}:${teamName.trim().lowercase()}"
            var hash = 0
            for (ch in normalized) {
                hash = hash * 31 + ch.code
            }
            val positive = hash and 0x7FFFFFFF
            return 10_000 + (positive % 900_000)
        }

        fun fromFixtureMap(matchweek: Int, index: Int, f: Map<String, Any>): AdminFixtureEntity {
            val hName = (f["homeTeamName"] as? String) ?: "Arsenal"
            val aName = (f["awayTeamName"] as? String) ?: "Chelsea"
            val leagueName = (f["league"] as? String) ?: "Premier League"
            val fId = (f["id"] as? Int) ?: (matchweek * 100 + index + 1)
            return AdminFixtureEntity(
                id = fId,
                matchweek = (f["matchweek"] as? Int) ?: matchweek,
                homeTeamId = (f["homeTeamId"] as? Int) ?: deterministicTeamId(leagueName, hName),
                homeTeamName = hName,
                homeTeamShort = (f["homeTeamShort"] as? String) ?: hName.take(3).uppercase(),
                awayTeamId = (f["awayTeamId"] as? Int) ?: deterministicTeamId(leagueName, aName),
                awayTeamName = aName,
                awayTeamShort = (f["awayTeamShort"] as? String) ?: aName.take(3).uppercase(),
                kickoffTimestamp = (f["kickoffTimestamp"] as? Long) ?: (System.currentTimeMillis() + 86_400_000L),
                date = (f["date"] as? String) ?: "21 Nov 2026",
                time = (f["time"] as? String) ?: "15:00",
                league = leagueName,
                sortOrder = (f["sortOrder"] as? Int) ?: index
            )
        }
    }
}
