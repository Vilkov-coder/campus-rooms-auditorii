package com.example.data.local

import androidx.room.Entity

/**
 * Локальный снимок карточки аудитории и её связанных бронирований.
 * Составной первичный ключ (accountId, roomId) гарантирует строгую изоляцию снимков между аккаунтами.
 */
@Entity(
    tableName = "room_snapshots",
    primaryKeys = ["accountId", "roomId"]
)
data class RoomSnapshotEntity(
    val accountId: Int,
    val roomId: Int,
    val payloadJson: String,
    val syncedAtEpochMs: Long
)
