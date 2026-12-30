package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [KeystoreEntity::class, BuildHistoryEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class ApkForgeDatabase : RoomDatabase() {
    abstract fun dao(): ApkForgeDao

    companion object {
        @Volatile
        private var instance: ApkForgeDatabase? = null

        fun getInstance(context: Context): ApkForgeDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ApkForgeDatabase::class.java,
                    "apkforge_local.db",
                ).fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
