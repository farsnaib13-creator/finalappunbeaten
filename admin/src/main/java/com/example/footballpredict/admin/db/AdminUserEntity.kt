package com.example.footballpredict.admin.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.security.MessageDigest

@Entity(
    tableName = "admin_users",
    indices = [
        Index(value = ["registeredAtTimestamp"], name = "idx_admin_users_registered_at")
    ]
)
data class AdminUserEntity(
    @PrimaryKey val deviceId: String,
    val username: String,
    val age: Int,
    val password: String,
    val activationKey: String,
    val registeredAtTimestamp: Long = System.currentTimeMillis()
) {
    companion object {
        fun generateExpectedKey(deviceId: String): String {
            val raw = "FOOTBALL_PREDICT_SECRET:$deviceId"
            val digest = MessageDigest.getInstance("SHA-256")
            val hash = digest.digest(raw.toByteArray())
            return "FP-ACT-" + hash.joinToString("") { "%02x".format(it) }.take(16).uppercase()
        }
    }
}
