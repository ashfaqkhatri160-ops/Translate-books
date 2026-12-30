package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ApkForgeDao {

    @Query("SELECT * FROM keystores ORDER BY isDefault DESC, createdAt DESC")
    fun observeKeystores(): Flow<List<KeystoreEntity>>

    @Query("SELECT * FROM keystores")
    suspend fun getAllKeystores(): List<KeystoreEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKeystore(entity: KeystoreEntity): Long

    @Query("UPDATE keystores SET isDefault = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setDefaultKeystore(id: Long)

    @Query("DELETE FROM keystores WHERE id = :id")
    suspend fun deleteKeystore(id: Long)

    @Query("SELECT * FROM build_history ORDER BY builtAt DESC")
    fun observeBuildHistory(): Flow<List<BuildHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBuild(entity: BuildHistoryEntity): Long

    @Query("DELETE FROM build_history WHERE id = :id")
    suspend fun deleteBuild(id: Long)

    @Query("DELETE FROM build_history")
    suspend fun clearHistory()
}
