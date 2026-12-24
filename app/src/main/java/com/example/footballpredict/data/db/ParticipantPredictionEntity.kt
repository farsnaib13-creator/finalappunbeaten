package com.example.footballpredict.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "participant_predictions",
    indices = [
        Index(value = ["matchweek", "submittedAtTimestamp", "username"], name = "idx_participant_predictions_mw_time"),
        Index(value = ["matchweek", "deviceId"], name = "idx_participant_predictions_mw_device")
    ]
)
data class ParticipantPredictionEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val matchweek: Int,
    val username: String,
    val deviceId: String,
    val predictionsJson: String,
    val isSharedToAdmin: Boolean = false,
    val submittedAtTimestamp: Long = System.currentTimeMillis()
)
