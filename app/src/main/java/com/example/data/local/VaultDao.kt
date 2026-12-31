package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_items ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<VaultEntity>>

    @Query("SELECT syncStatus FROM vault_items")
    fun observeSyncStatuses(): Flow<List<String>>

    @Query("SELECT * FROM vault_items ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<VaultEntity>

    @Query("SELECT * FROM vault_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VaultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: VaultEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<VaultEntity>)

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun hardDeleteById(id: String)

    @Query("DELETE FROM vault_items")
    suspend fun clearAll()
}
