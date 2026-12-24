package com.example.footballpredict.admin.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "admin_predictions",
    indices = [
        Index(value = ["matchweek", "submittedAtTimestamp"], name = "idx_admin_predictions_mw_time"),
        Index(value = ["matchweek", "deviceId"], name = "idx_admin_predictions_mw_device"),
        Index(value = ["matchweek", "baseUsername"], name = "idx_admin_predictions_mw_base_user"),
        Index(value = ["matchweek", "isPaid"], name = "idx_admin_predictions_mw_paid")
    ]
)
data class AdminPredictionEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val deviceId: String,
    val username: String,
    val matchweek: Int,
    val predictionsJson: String,
    val submittedAtTimestamp: Long = System.currentTimeMillis(),
    val baseUsername: String = username,
    val isDuplicateUsername: Boolean = false,
    val isPaid: Boolean = false,
    val paidAtTimestamp: Long = 0L
)
