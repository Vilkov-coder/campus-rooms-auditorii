package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [RoomSnapshotEntity::class],
    version = 1,
    exportSchema = false
)
abstract class CampusDatabase : RoomDatabase() {
    abstract fun roomSnapshotDao(): RoomSnapshotDao

    companion object {
        @Volatile
        private var instance: CampusDatabase? = null

        fun getInstance(context: Context): CampusDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CampusDatabase::class.java,
                    "campus_room_snapshots.db"
                ).build().also { instance = it }
            }
        }
    }
}
