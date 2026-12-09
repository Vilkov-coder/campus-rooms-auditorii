package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RoomSnapshotDao {
    @Query("SELECT * FROM room_snapshots WHERE accountId = :accountId AND roomId = :roomId LIMIT 1")
    fun observeSnapshot(accountId: Int, roomId: Int): Flow<RoomSnapshotEntity?>

    @Query("SELECT * FROM room_snapshots WHERE accountId = :accountId AND roomId = :roomId LIMIT 1")
    suspend fun getSnapshot(accountId: Int, roomId: Int): RoomSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: RoomSnapshotEntity)

    @Query("DELETE FROM room_snapshots WHERE accountId = :accountId AND roomId = :roomId")
    suspend fun deleteSnapshot(accountId: Int, roomId: Int)

    @Query("DELETE FROM room_snapshots WHERE accountId = :accountId")
    suspend fun clearForAccount(accountId: Int)
}
