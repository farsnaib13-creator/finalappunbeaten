package com.example.footballpredict.admin.api

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ApiMatch(
    val matchweek: Int,
    val homeTeam: String,
    val awayTeam: String,
    val date: String,
    val time: String,
    val homeLogo: String,
    val awayLogo: String,
    val league: String
)

data class UpcomingMatch(
    val matchweek: Int,
    val match: ApiMatch,
    val kickoffTimestamp: Long
)

object PremierLeagueApiRepository {

    fun getLogoDrawableName(teamName: String, league: String = "Premier League"): String {
        return teamName
    }

    fun getAssetLogoPath(context: Context, teamName: String, league: String): String? {
        if (league.equals("Other", ignoreCase = true)) return null
        val leagueSubfolders = mapOf(
            "Premier League" to "Premier League",
            "Champions League" to "Champions League",
            "UEFA Nations League" to "UEFA Nations League",
            "La Liga" to "La Liga",
            "LaLiga" to "La Liga",
            "Serie A" to "Serie A",
            "SerieA" to "Serie A",
            "Ligue 1" to "Ligue 1",
            "Ligue1" to "Ligue 1",
            "Bundesliga" to "Bundesliga"
        )
        val primary = leagueSubfolders[league]
        val distinctFolders = listOf(
            "Premier League",
            "Champions League",
            "UEFA Nations League",
            "La Liga",
            "Serie A",
            "Ligue 1",
            "Bundesliga"
        )
        val foldersToSearch = if (primary != null) {
            listOf(primary) + distinctFolders.filter { it != primary }
        } else {
            distinctFolders
        }

        val cleanTeam = teamName.trim().lowercase()
            .replace(" & ", " ")
            .replace("-", " ")
            .replace(".", "")
            .replace(Regex("\\s+"), " ")

        for (subfolder in foldersToSearch) {
            val assetDir = "logos/$subfolder"
            try {
                val list = (context.assets.list(assetDir) ?: emptyArray()).filter {
                    it.endsWith(".png", ignoreCase = true) ||
                        it.endsWith(".jpg", ignoreCase = true) ||
                        it.endsWith(".webp", ignoreCase = true)
                }
                val cleanName: (String) -> String = { fname ->
                    fname.lowercase()
                        .replace("-logo-footylogos.png", "")
                        .replace(".png", "")
                        .replace(".jpg", "")
                        .replace(".webp", "")
                        .replace("-", " ")
                }
                val matchedFile = list.firstOrNull { fname ->
                    cleanName(fname) == cleanTeam
                } ?: list.firstOrNull { fname ->
                    val fClean = cleanName(fname)
                    cleanTeam.contains(fClean) || fClean.contains(cleanTeam)
                } ?: list.firstOrNull { fname ->
                    val fLower = fname.lowercase()
                    cleanTeam.split(" ").any { token -> token.length > 2 && fLower.contains(token) }
                }

                if (matchedFile != null) {
                    return "file:///android_asset/logos/$subfolder/$matchedFile"
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return null
    }

    val leagueTeams = mapOf(
        "Premier League" to listOf(
            "Arsenal", "Aston Villa", "AFC Bournemouth", "Brentford", "Brighton & Hove Albion",
            "Chelsea", "Coventry City", "Crystal Palace", "Everton", "Fulham",
            "Hull City", "Ipswich Town", "Leeds United", "Liverpool", "Manchester City",
            "Manchester United", "Newcastle United", "Nottingham Forest", "Sunderland", "Tottenham Hotspur"
        ),
        "Champions League" to listOf(
            "Real Madrid", "LASK", "Sporting CP", "Sabah FK", "PSV Eindhoven", "Borussia Dortmund",
            "Club Brugge", "Atletico Madrid", "Arsenal", "Slavia Praha", "FC Barcelona", "Shakhtar Donetsk",
            "RC Lens", "Roma", "Inter Milan", "Como 1907", "Paris Saint Germain", "Galatasaray",
            "Liverpool FC", "Napoli", "Villarreal CF", "Bayern Munich", "Real Betis Balompie",
            "Aston Villa", "AEK Athens", "SK Slovan Bratislava", "VfB Stuttgart", "Viking FK",
            "Feyenoord", "LOSC Lille", "Fenerbahce", "Manchester United", "FK Bodo Glimt",
            "Manchester City", "RB Leipzig", "FC Porto"
        ),
        "La Liga" to listOf(
            "Real Madrid", "Deportivo Alaves", "Levante UD", "Atletico Madrid", "Athletic Club Bilbao",
            "FC Barcelona", "Elche CF", "Valencia CF", "Deportivo La Coruna", "Sevilla FC",
            "Villarreal CF", "Rayo Vallecano", "Real Betis Balompie", "RCD Espanyol Barcelona",
            "Real Sociedad", "Malaga CF", "Celta Vigo", "Racing Santander", "Getafe CF", "Osasuna"
        ),
        "Serie A" to listOf(
            "AC Milan", "AC Monza", "AS Roma", "Atalanta", "Bologna",
            "Cagliari", "Como 1907", "Fiorentina", "Frosinone Calcio", "Genoa",
            "Inter Milan", "Juventus", "Lazio", "Lecce", "Napoli",
            "Parma", "Sassuolo", "Torino", "Udinese", "Venezia FC"
        ),
        "Ligue 1" to listOf(
            "Olympique Lyonnais", "Le Havre AC", "Troyes", "Stade Brestois 29", "FC Lorient",
            "AJ Auxerre", "RC Lens", "Paris Saint Germain", "Toulouse FC", "Stade Rennais",
            "AS Monaco", "Olympique De Marseille", "Paris FC", "LOSC Lille", "RC Strasbourg Alsace",
            "OGC Nice", "Angers SCO", "Le Mans FC"
        ),
        "Bundesliga" to listOf(
            "SC Freiburg", "Borussia Dortmund", "Bayer Leverkusen", "Hamburger SV", "Union Berlin",
            "Bayern Munich", "Borussia Monchengladbach", "FC Augsburg", "1. FC Koln", "SC Paderborn 07",
            "VfB Stuttgart", "TSG Hoffenheim", "Eintracht Frankfurt", "Schalke 04", "Werder Bremen",
            "Mainz 05", "SV Elversberg", "RB Leipzig"
        ),
        "UEFA Nations League" to listOf(
            "Albania National Team", "Andorra National Team", "Armenia National Team", "Austria National Team",
            "Azerbaijan National Team", "Belarus National Team", "Belgium National Team", "Bosnia and Herzegovina National Team",
            "Bulgaria National Team", "Croatia National Team", "Cyprus National Team", "Czechia National Team",
            "Denmark National Team", "England National Team", "Estonia National Team", "Faroe Islands National Team",
            "Finland National Team", "France National Team", "Georgia National Team", "Germany National Team",
            "Gibraltar National Team", "Greece National Team", "Hungary National Team", "Iceland National Team",
            "Israel National Team", "Italy National Team", "Kazakhstan National Team", "Kosovo National Team",
            "Latvia National Team", "Liechtenstein National Team", "Lithuania National Team", "Luxembourg National Team",
            "Malta National Team", "Moldova National Team", "Montenegro National Team", "Netherlands National Team",
            "North Macedonia National Team", "Northern Ireland National Team", "Norway National Team", "Poland National Team",
            "Portugal National Team", "Republic of Ireland National Team", "Romania National Team", "San Marino National Team",
            "Scotland National Team", "Serbia National Team", "Slovakia National Team", "Slovenia National Team",
            "Spain National Team", "Sweden National Team", "Switzerland National Team", "Turkey National Team",
            "Ukraine National Team", "Wales National Team"
        )
    )

    fun findCurrentOrNextMatchweekBySystemTime(): Int {
        return PremierLeagueSchedule2026_27.getRecommendedNextMatchweek(System.currentTimeMillis())
    }

    suspend fun fetchMatchweekFixtures(matchweek: Int, league: String = "Premier League"): List<ApiMatch> {
        return withContext(Dispatchers.IO) {
            val list = PremierLeagueSchedule2026_27.allFixturesByMatchweek[matchweek] ?: emptyList()
            list.map { m ->
                ApiMatch(
                    matchweek = m.matchweek,
                    homeTeam = m.homeTeam,
                    awayTeam = m.awayTeam,
                    date = m.date,
                    time = m.timeGmtPlus3,
                    homeLogo = m.homeTeam,
                    awayLogo = m.awayTeam,
                    league = "Premier League"
                )
            }
        }
    }
}
